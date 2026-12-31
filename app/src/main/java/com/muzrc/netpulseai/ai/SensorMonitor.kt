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
import com.muzrc.netpulseai.shizuku.SignalTelemetry
import com.muzrc.netpulseai.util.LocaleManager
import java.time.LocalDate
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
 * Monitors real-time lightweight Android hardware sensors without location/GPS permissions:
 * 1. Network type & signal strength (ConnectivityManager + optional Shizuku telemetry)
 * 2. Charging status & battery level (BatteryManager)
 * 3. Screen state & Deep Doze (PowerManager)
 * 4. Real-time Rx/Tx traffic delta (TrafficStats with anti-spike & modem-sleep guards)
 * 5. Real-time battery thermal temperature (BatteryManager)
 */
class SensorMonitor(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private var lastTotalRx: Long = UNSET_COUNTER
    private var lastTotalTx: Long = UNSET_COUNTER
    private var lastMobileRx: Long = UNSET_COUNTER
    private var lastMobileTx: Long = UNSET_COUNTER
    private var initializedTraffic = false

    fun resetTrafficBaseline() {
        val totalRx = readValidCounter(TrafficStats.getTotalRxBytes())
        val totalTx = readValidCounter(TrafficStats.getTotalTxBytes())
        val mobileRx = readValidCounter(TrafficStats.getMobileRxBytes())
        val mobileTx = readValidCounter(TrafficStats.getMobileTxBytes())

        lastTotalRx = if (totalRx > 0L) totalRx else UNSET_COUNTER
        lastTotalTx = if (totalTx > 0L) totalTx else UNSET_COUNTER
        // Keep mobile baseline UNSET if cellular interface is asleep (0) so waking up never creates a boot-counter spike
        lastMobileRx = if (mobileRx > 0L) mobileRx else UNSET_COUNTER
        lastMobileTx = if (mobileTx > 0L) mobileTx else UNSET_COUNTER
        initializedTraffic = true
    }

    fun captureSnapshot(shizukuTelemetry: SignalTelemetry? = null): SensorSnapshot {
        val nowMillis = System.currentTimeMillis()
        val dateKey = LocalDate.now().format(dateFormatter)

        val isScreenOn = runCatching { powerManager.isInteractive }.getOrDefault(false)
        val isDozeMode = runCatching { powerManager.isDeviceIdleMode }.getOrDefault(false)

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

        val (tempC, battPct, isCharging) = readBatteryState()

        val currentTotalRx = readValidCounter(TrafficStats.getTotalRxBytes())
        val currentTotalTx = readValidCounter(TrafficStats.getTotalTxBytes())
        val currentMobileRx = readValidCounter(TrafficStats.getMobileRxBytes())
        val currentMobileTx = readValidCounter(TrafficStats.getMobileTxBytes())

        var dTotalRx = 0L
        var dTotalTx = 0L
        var dMobileRx = 0L
        var dMobileTx = 0L

        if (!initializedTraffic) {
            lastTotalRx = if (currentTotalRx > 0L) currentTotalRx else UNSET_COUNTER
            lastTotalTx = if (currentTotalTx > 0L) currentTotalTx else UNSET_COUNTER
            lastMobileRx = if (currentMobileRx > 0L) currentMobileRx else UNSET_COUNTER
            lastMobileTx = if (currentMobileTx > 0L) currentMobileTx else UNSET_COUNTER
            initializedTraffic = true
        } else {
            val totalRxStep = advanceCounter(lastTotalRx, currentTotalRx)
            lastTotalRx = totalRxStep.first
            dTotalRx = totalRxStep.second

            val totalTxStep = advanceCounter(lastTotalTx, currentTotalTx)
            lastTotalTx = totalTxStep.first
            dTotalTx = totalTxStep.second

            val mobileRxStep = advanceMobileCounter(
                previous = lastMobileRx,
                current = currentMobileRx,
                totalDelta = dTotalRx,
                activeKind = networkKind
            )
            lastMobileRx = mobileRxStep.first
            dMobileRx = mobileRxStep.second

            val mobileTxStep = advanceMobileCounter(
                previous = lastMobileTx,
                current = currentMobileTx,
                totalDelta = dTotalTx,
                activeKind = networkKind
            )
            lastMobileTx = mobileTxStep.first
            dMobileTx = mobileTxStep.second
        }

        // Strict invariant: Mobile + Wi-Fi always equals Total Device delta
        dMobileRx = dMobileRx.coerceIn(0L, dTotalRx)
        dMobileTx = dMobileTx.coerceIn(0L, dTotalTx)
        val dWifiRx = (dTotalRx - dMobileRx).coerceAtLeast(0L)
        val dWifiTx = (dTotalTx - dMobileTx).coerceAtLeast(0L)

        return SensorSnapshot(
            timestampMillis = nowMillis,
            dateKey = dateKey,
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
        val rx = readValidCounter(TrafficStats.getUidRxBytes(uid)).coerceAtLeast(0L)
        val tx = readValidCounter(TrafficStats.getUidTxBytes(uid)).coerceAtLeast(0L)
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

    private fun readValidCounter(raw: Long): Long {
        return if (raw == TrafficStats.UNSUPPORTED.toLong() || raw < 0L) UNSET_COUNTER else raw
    }

    /**
     * Advances a cumulative TrafficStats counter safely without resetting baseline on transient 0/UNSUPPORTED.
     */
    private fun advanceCounter(previous: Long, current: Long): Pair<Long, Long> {
        if (current < 0L) return previous to 0L
        if (current == 0L && previous > 0L) return previous to 0L
        if (previous < 0L) {
            return (if (current > 0L) current else UNSET_COUNTER) to 0L
        }
        if (current < previous) {
            // Real interface reset/reboot: adopt new positive counter without spike
            return current to 0L
        }
        val diff = current - previous
        val safeDiff = if (diff > MAX_CYCLE_DELTA_BYTES) 0L else diff
        return current to safeDiff
    }

    /**
     * Advances mobile counter while guarding against 4G standby sleep/wake jumps
     * (e.g. mobile_data_always_on = 0 or Shizuku radio reset).
     */
    private fun advanceMobileCounter(
        previous: Long,
        current: Long,
        totalDelta: Long,
        activeKind: NetworkKind
    ): Pair<Long, Long> {
        if (current < 0L) {
            // Counter unsupported: if actively on cellular, attribute totalDelta to mobile
            val fallbackDelta = if (activeKind == NetworkKind.MOBILE) totalDelta else 0L
            return previous to fallbackDelta
        }
        if (current == 0L && previous > 0L) {
            // Cellular interface temporarily asleep/paused: preserve last valid baseline
            val fallbackDelta = if (activeKind == NetworkKind.MOBILE) totalDelta else 0L
            return previous to fallbackDelta
        }
        if (previous < 0L) {
            // First non-zero mobile counter reading since service start: adopt as baseline, never count cumulative boot bytes
            val newBaseline = if (current > 0L) current else UNSET_COUNTER
            val initialDelta = if (activeKind == NetworkKind.MOBILE) totalDelta else 0L
            return newBaseline to initialDelta
        }
        if (current < previous) {
            val resetDelta = if (activeKind == NetworkKind.MOBILE) totalDelta else 0L
            return current to resetDelta
        }
        val diff = current - previous
        val safeDiff = when {
            diff > MAX_CYCLE_DELTA_BYTES -> if (activeKind == NetworkKind.MOBILE) totalDelta else 0L
            diff > totalDelta -> totalDelta
            else -> diff
        }
        return current to safeDiff
    }

    companion object {
        private const val UNSET_COUNTER = -1L
        private const val MAX_CYCLE_DELTA_BYTES = 500_000_000L
    }
}
