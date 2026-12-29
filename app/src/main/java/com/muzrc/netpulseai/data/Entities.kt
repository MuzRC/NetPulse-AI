package com.muzrc.netpulseai.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Rekod log ping terkini untuk paparan graf latency langsung.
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
