package com.muzrc.netpulseai.ai

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UsagePatternEntity
import com.muzrc.netpulseai.shizuku.SignalTelemetry
import com.muzrc.netpulseai.util.LocaleManager
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class NetworkKind(
    val label: String,
    @StringRes val labelRes: Int
) {
    NONE("No Network", R.string.net_kind_none),
    WIFI("Wi-Fi", R.string.net_kind_wifi),
    MOBILE("Mobile Data", R.string.net_kind_mobile),
    OTHER("Other", R.string.net_kind_other)
}

data class SensorSnapshot(
    val timestampMillis: Long,
    val dateKey: String,
    val dayOfWeek: Int,
    val dayType: Int,
    val bucketIndex: Int,
    val hourOfDay: Int,
    val minuteOfHour: Int,
    val isScreenOn: Boolean,
    val isDozeMode: Boolean,
    val networkKind: NetworkKind,
    val isNetworkConnected: Boolean,
    val signalLevel: Int, // 0..4 (-1 if unknown)
    val batteryTempC: Float,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val deltaTotalRxBytes: Long,
    val deltaTotalTxBytes: Long,
    val deltaMobileRxBytes: Long,
    val deltaMobileTxBytes: Long,
    val deltaWifiRxBytes: Long,
    val deltaWifiTxBytes: Long,
    val networkTechLabel: String = "",
    val signalDbm: Int = Int.MIN_VALUE,
    val wifiLinkSpeedMbps: Int = -1
) {
    val deltaTotalBytes: Long get() = deltaTotalRxBytes + deltaTotalTxBytes
}

/**
 * Monitors 6 ultra-lightweight Android hardware sensors without location/GPS permissions:
 * 1. Network type & signal strength (ConnectivityManager + optional Shizuku telemetry)
 * 2. Time context & weekday/weekend (LocalDateTime)
 * 3. Charging status & battery level (BatteryManager)
 * 4. Screen state & Deep Doze (PowerManager)
 * 5. Real-time Rx/Tx traffic delta (TrafficStats)
 * 6. Real-time battery thermal temperature (BatteryManager)
 */
class SensorMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private var lastTotalRx: Long = -1L
    private var lastTotalTx: Long = -1L
    private var lastMobileRx: Long = -1L
    private var lastMobileTx: Long = -1L
    private var initializedTraffic = false

    fun resetTrafficBaseline() {
        lastTotalRx = safeStat(TrafficStats.getTotalRxBytes())
        lastTotalTx = safeStat(TrafficStats.getTotalTxBytes())
        lastMobileRx = safeStat(TrafficStats.getMobileRxBytes())
        lastMobileTx = safeStat(TrafficStats.getMobileTxBytes())
        initializedTraffic = true
    }

    fun captureSnapshot(shizukuTelemetry: SignalTelemetry? = null): SensorSnapshot {
        val nowMillis = System.currentTimeMillis()
        val now = LocalDateTime.now()
        val dateKey = now.format(dateFormatter)
        val dow = now.dayOfWeek
        val isWeekend = (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY)
        val dayType = if (isWeekend) {
            UsagePatternEntity.DAY_TYPE_WEEKEND
        } else {
            UsagePatternEntity.DAY_TYPE_WEEKDAY
        }
        val bucketIndex = ((now.hour * 60 + now.minute) / 15).coerceIn(0, 95)

        // Sensor 4: Screen & Doze Mode
        val isScreenOn = runCatching { powerManager.isInteractive }.getOrDefault(false)
        val isDozeMode = runCatching { powerManager.isDeviceIdleMode }.getOrDefault(false)

        // Sensor 1: Network & Signal Strength (enriched by optional Shizuku telemetry)
        val (networkKind, isConnected, rawSignalLevel, rawDbm) = readNetworkState()
        val finalSignalLevel = when {
            shizukuTelemetry != null && shizukuTelemetry.signalLevel in 0..4 -> shizukuTelemetry.signalLevel
            else -> rawSignalLevel
        }
        val finalDbm = when {
            shizukuTelemetry != null && shizukuTelemetry.signalDbm != Int.MIN_VALUE -> shizukuTelemetry.signalDbm
            else -> rawDbm
        }
        val finalTechLabel = shizukuTelemetry?.networkTechLabel.orEmpty()
        val finalLinkSpeed = shizukuTelemetry?.wifiLinkSpeedMbps ?: -1

        // Sensor 3 & 6: Battery, Charging & Thermal Temperature
        val (tempC, battPct, isCharging) = readBatteryState()

        // Sensor 5: Actual Traffic Delta (TrafficStats)
        val currentTotalRx = safeStat(TrafficStats.getTotalRxBytes())
        val currentTotalTx = safeStat(TrafficStats.getTotalTxBytes())
        val currentMobileRx = safeStat(TrafficStats.getMobileRxBytes())
        val currentMobileTx = safeStat(TrafficStats.getMobileTxBytes())

        var dTotalRx = 0L
        var dTotalTx = 0L
        var dMobileRx = 0L
        var dMobileTx = 0L

        if (!initializedTraffic) {
            lastTotalRx = currentTotalRx
            lastTotalTx = currentTotalTx
            lastMobileRx = currentMobileRx
            lastMobileTx = currentMobileTx
            initializedTraffic = true
        } else {
            dTotalRx = computePositiveDelta(lastTotalRx, currentTotalRx)
            dTotalTx = computePositiveDelta(lastTotalTx, currentTotalTx)
            dMobileRx = computePositiveDelta(lastMobileRx, currentMobileRx)
            dMobileTx = computePositiveDelta(lastMobileTx, currentMobileTx)

            lastTotalRx = currentTotalRx
            lastTotalTx = currentTotalTx
            lastMobileRx = currentMobileRx
            lastMobileTx = currentMobileTx
        }

        val dWifiRx = (dTotalRx - dMobileRx).coerceAtLeast(0L)
        val dWifiTx = (dTotalTx - dMobileTx).coerceAtLeast(0L)

        return SensorSnapshot(
            timestampMillis = nowMillis,
            dateKey = dateKey,
            dayOfWeek = dow.value,
            dayType = dayType,
            bucketIndex = bucketIndex,
            hourOfDay = now.hour,
            minuteOfHour = now.minute,
            isScreenOn = isScreenOn,
            isDozeMode = isDozeMode,
            networkKind = networkKind,
            isNetworkConnected = isConnected,
            signalLevel = finalSignalLevel,
            batteryTempC = tempC,
            batteryPercent = battPct,
            isCharging = isCharging,
            deltaTotalRxBytes = dTotalRx,
            deltaTotalTxBytes = dTotalTx,
            deltaMobileRxBytes = dMobileRx,
            deltaMobileTxBytes = dMobileTx,
            deltaWifiRxBytes = dWifiRx,
            deltaWifiTxBytes = dWifiTx,
            networkTechLabel = finalTechLabel,
            signalDbm = finalDbm,
            wifiLinkSpeedMbps = finalLinkSpeed
        )
    }

    fun getCurrentAppUidTotalBytes(): Pair<Long, Long> {
        val uid = Process.myUid()
        val rx = safeStat(TrafficStats.getUidRxBytes(uid))
        val tx = safeStat(TrafficStats.getUidTxBytes(uid))
        return rx to tx
    }

    private data class RawNetworkInfo(
        val kind: NetworkKind,
        val connected: Boolean,
        val level: Int,
        val dbm: Int
    )

    private fun readNetworkState(): RawNetworkInfo {
        return try {
            val activeNetwork = connectivityManager.activeNetwork
                ?: return RawNetworkInfo(NetworkKind.NONE, false, -1, Int.MIN_VALUE)
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return RawNetworkInfo(NetworkKind.NONE, false, -1, Int.MIN_VALUE)

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) {
                return RawNetworkInfo(NetworkKind.NONE, false, -1, Int.MIN_VALUE)
            }

            val kind = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.MOBILE
                else -> NetworkKind.OTHER
            }

            var signalLevel = -1
            var rawDbm = Int.MIN_VALUE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val dbm = caps.signalStrength
                if (dbm != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && dbm != Int.MIN_VALUE) {
                    rawDbm = dbm
                    signalLevel = mapDbmToLevel(dbm, kind == NetworkKind.WIFI)
                }
            }

            RawNetworkInfo(kind, true, signalLevel, rawDbm)
        } catch (e: Exception) {
            val loc = LocaleManager.localizedContext(context)
            ErrorLogManager.log(
                category = ErrorCategory.SYSTEM,
                source = "SensorMonitor.readNetworkState",
                message = e.localizedMessage ?: loc.getString(R.string.err_read_network_state),
                throwable = e
            )
            RawNetworkInfo(NetworkKind.NONE, false, -1, Int.MIN_VALUE)
        }
    }

    private fun mapDbmToLevel(dbm: Int, isWifi: Boolean): Int {
        return if (isWifi) {
            when {
                dbm >= -55 -> 4
                dbm >= -67 -> 3
                dbm >= -78 -> 2
                dbm >= -88 -> 1
                else -> 0
            }
        } else {
            when {
                dbm >= -85 -> 4
                dbm >= -98 -> 3
                dbm >= -108 -> 2
                dbm >= -118 -> 1
                else -> 0
            }
        }
    }

    private fun readBatteryState(): Triple<Float, Int, Boolean> {
        return try {
            val intent: Intent? = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            if (intent == null) {
                Triple(32.0f, 100, false)
            } else {
                val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320)
                val tempC = (tempTenths / 10.0f).coerceIn(10.0f, 70.0f)
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val pct = if (level >= 0 && scale > 0) {
                    ((level * 100f) / scale).toInt().coerceIn(0, 100)
                } else 100
                val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                val isCharging = plugged != 0
                Triple(tempC, pct, isCharging)
            }
        } catch (e: Exception) {
            val loc = LocaleManager.localizedContext(context)
            ErrorLogManager.log(
                category = ErrorCategory.SYSTEM,
                source = "SensorMonitor.readBatteryState",
                message = e.localizedMessage ?: loc.getString(R.string.err_read_battery_state),
                throwable = e
            )
            Triple(32.0f, 100, false)
        }
    }

    private fun safeStat(raw: Long): Long {
        return if (raw == TrafficStats.UNSUPPORTED.toLong() || raw < 0L) 0L else raw
    }

    private fun computePositiveDelta(previous: Long, current: Long): Long {
        if (current < previous) return 0L
        val diff = current - previous
        return if (diff > 500_000_000L) 0L else diff
    }
}
