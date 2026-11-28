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
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UsagePatternEntity
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class NetworkKind(val label: String) {
    NONE("Tiada Rangkaian"),
    WIFI("Wi-Fi"),
    MOBILE("Data Mudah Alih"),
    OTHER("Lain-lain")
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
    val signalLevel: Int, // 0..4 (-1 jika tidak diketahui)
    val batteryTempC: Float,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val deltaTotalRxBytes: Long,
    val deltaTotalTxBytes: Long,
    val deltaMobileRxBytes: Long,
    val deltaMobileTxBytes: Long,
    val deltaWifiRxBytes: Long,
    val deltaWifiTxBytes: Long
) {
    val deltaTotalBytes: Long get() = deltaTotalRxBytes + deltaTotalTxBytes
}

/**
 * Pemantau 6 sensor perkakasan ultra-ringan Android tanpa kebenaran lokasi/GPS:
 * 1. Jenis & kekuatan isyarat rangkaian (ConnectivityManager)
 * 2. Konteks masa & hari bekerja/cuti (LocalDateTime)
 * 3. Status pengecasan & paras bateri (BatteryManager)
 * 4. Status skrin & Deep Doze (PowerManager)
 * 5. Kadar aliran data sebenar Rx/Tx (TrafficStats)
 * 6. Suhu terma bateri masa nyata (BatteryManager)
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

    fun captureSnapshot(): SensorSnapshot {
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

        // Sensor 4: Skrin & Doze Mode
        val isScreenOn = runCatching { powerManager.isInteractive }.getOrDefault(false)
        val isDozeMode = runCatching { powerManager.isDeviceIdleMode }.getOrDefault(false)

        // Sensor 1: Rangkaian & Kekuatan Isyarat
        val (networkKind, isConnected, signalLevel) = readNetworkState()

        // Sensor 3 & 6: Bateri, Pengecasan & Suhu Terma
        val (tempC, battPct, isCharging) = readBatteryState()

        // Sensor 5: Delta Trafik Sebenar (TrafficStats)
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

        // Anggaran Wi-Fi delta daripada jumlah keseluruhan ditolak mudah alih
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
            signalLevel = signalLevel,
            batteryTempC = tempC,
            batteryPercent = battPct,
            isCharging = isCharging,
            deltaTotalRxBytes = dTotalRx,
            deltaTotalTxBytes = dTotalTx,
            deltaMobileRxBytes = dMobileRx,
            deltaMobileTxBytes = dMobileTx,
            deltaWifiRxBytes = dWifiRx,
            deltaWifiTxBytes = dWifiTx
        )
    }

    fun getCurrentAppUidTotalBytes(): Pair<Long, Long> {
        val uid = Process.myUid()
        val rx = safeStat(TrafficStats.getUidRxBytes(uid))
        val tx = safeStat(TrafficStats.getUidTxBytes(uid))
        return rx to tx
    }

    private fun readNetworkState(): Triple<NetworkKind, Boolean, Int> {
        return try {
            val activeNetwork = connectivityManager.activeNetwork
                ?: return Triple(NetworkKind.NONE, false, -1)
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return Triple(NetworkKind.NONE, false, -1)

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) {
                return Triple(NetworkKind.NONE, false, -1)
            }

            val kind = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.MOBILE
                else -> NetworkKind.OTHER
            }

            val signalLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val dbm = caps.signalStrength
                if (dbm == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED || dbm == Int.MIN_VALUE) {
                    -1
                } else {
                    mapDbmToLevel(dbm, kind == NetworkKind.WIFI)
                }
            } else {
                -1
            }

            Triple(kind, true, signalLevel)
        } catch (e: Exception) {
            ErrorLogManager.log(
                category = ErrorCategory.SYSTEM,
                source = "SensorMonitor.readNetworkState",
                message = e.localizedMessage ?: "Gagal membaca status rangkaian",
                throwable = e
            )
            Triple(NetworkKind.NONE, false, -1)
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
            // LTE RSRP / Cellular dBm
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
            ErrorLogManager.log(
                category = ErrorCategory.SYSTEM,
                source = "SensorMonitor.readBatteryState",
                message = e.localizedMessage ?: "Gagal membaca suhu/paras bateri",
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
        // Lindungi daripada lonjakan palsu sekiranya pembilang sistem diset semula
        return if (diff > 500_000_000L) 0L else diff
    }
}
