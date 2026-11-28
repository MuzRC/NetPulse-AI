package com.muzrc.netpulseai.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 96 blok masa sehari (setiap 15 minit: index 0..95)
 * dayType: 0 = Hari Bekerja (Isnin-Jumaat), 1 = Hujung Minggu (Sabtu-Ahad)
 */
@Entity(
    tableName = "usage_patterns",
    indices = [Index(value = ["dayType", "bucketIndex"], unique = true)]
)
data class UsagePatternEntity(
    @PrimaryKey val id: String,
    val dayType: Int,
    val bucketIndex: Int,
    val activityScore: Float = 0.25f,
    val avgTrafficBytes: Long = 0L,
    val avgTempCelsius: Float = 33.0f,
    val avgLatencyMs: Int = 0,
    val timeoutCount: Int = 0,
    val sampleCount: Int = 0,
    val wifiSampleCount: Int = 0,
    val mobileSampleCount: Int = 0,
    val lastUpdatedMillis: Long = System.currentTimeMillis()
) {
    companion object {
        const val DAY_TYPE_WEEKDAY = 0
        const val DAY_TYPE_WEEKEND = 1

        fun createId(dayType: Int, bucketIndex: Int): String = "${dayType}_${bucketIndex}"
    }
}

/**
 * Rekod log ping terkini untuk paparan graf, pengesanan Zombie Stall, dan diagnostik 24 jam.
 */
@Entity(
    tableName = "ping_logs",
    indices = [Index(value = ["timestamp"])]
)
data class PingLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val targetIp: String,
    val latencyMs: Int,
    val success: Boolean,
    val networkType: String,
    val signalLevel: Int,
    val batteryTempC: Float,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val engineState: String,
    val bytesUsedByPing: Long
)

/**
 * Perbandingan harian: Data Keseluruhan Peranti vs Data Ping NetPulse AI Sendiri.
 * dateKey format: "yyyy-MM-dd"
 */
@Entity(tableName = "daily_traffic")
data class DailyTrafficEntity(
    @PrimaryKey val dateKey: String,
    val deviceRxBytes: Long = 0L,
    val deviceTxBytes: Long = 0L,
    val appPingRxBytes: Long = 0L,
    val appPingTxBytes: Long = 0L,
    val mobileRxBytes: Long = 0L,
    val mobileTxBytes: Long = 0L,
    val wifiRxBytes: Long = 0L,
    val wifiTxBytes: Long = 0L,
    val pingCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val deviceTotalBytes: Long get() = deviceRxBytes + deviceTxBytes
    val appPingTotalBytes: Long get() = appPingRxBytes + appPingTxBytes
}

/**
 * Ringkasan pembelajaran harian (disimpan sehingga 35 hari)
 * bagi menjana output pintar 24 Jam, 3 Hari, 7 Hari, dan 30 Hari.
 */
@Entity(tableName = "daily_learning_snapshots")
data class DailyLearningSnapshotEntity(
    @PrimaryKey val dateKey: String,
    val dayOfWeek: Int,
    val isWeekend: Boolean,
    val activeMinutes: Int = 0,
    val sleepMinutes: Int = 0,
    val thermalPauseCount: Int = 0,
    val zombieRecoveryCount: Int = 0,
    val totalPings: Int = 0,
    val failedPings: Int = 0,
    val avgPingMs: Int = 0,
    val mobileAvgPingMs: Int = 0,
    val wifiAvgPingMs: Int = 0,
    val mobileSamples: Int = 0,
    val wifiSamples: Int = 0,
    val avgTempC: Float = 0f,
    val maxTempC: Float = 0f,
    val peakStartBucket: Int = -1,
    val peakEndBucket: Int = -1,
    val quietStartBucket: Int = -1,
    val quietEndBucket: Int = -1,
    val worstHour: Int = -1,
    val bestHour: Int = -1,
    val avgIntervalSec: Int = 30,
    val appPingBytes: Long = 0L,
    val deviceTotalBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
