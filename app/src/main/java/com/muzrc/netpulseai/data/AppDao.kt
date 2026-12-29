package com.muzrc.netpulseai.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    // --- Ping Logs ---

    @Query("SELECT * FROM ping_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 40): Flow<List<PingLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: PingLogEntity)

    @Query("DELETE FROM ping_logs WHERE timestamp < :olderThanMillis")
    suspend fun pruneOldLogs(olderThanMillis: Long)

    @Query("DELETE FROM ping_logs")
    suspend fun clearLogs()

    // --- Daily Traffic (Keseluruhan Peranti vs NetPulse AI) ---

    @Query("SELECT * FROM daily_traffic ORDER BY dateKey DESC LIMIT :limit")
    fun observeTrafficHistory(limit: Int = 30): Flow<List<DailyTrafficEntity>>

    @Query("SELECT * FROM daily_traffic WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getTrafficByDate(dateKey: String): DailyTrafficEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTraffic(traffic: DailyTrafficEntity)

    @Query("DELETE FROM daily_traffic WHERE dateKey < :olderThanDateKey")
    suspend fun pruneOldTraffic(olderThanDateKey: String)

    @Query("DELETE FROM daily_traffic")
    suspend fun clearTraffic()
}
