package com.muzrc.netpulseai.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    // --- Usage Patterns (96 blok masa x 2 jenis hari) ---

    @Query("SELECT * FROM usage_patterns ORDER BY dayType ASC, bucketIndex ASC")
    fun observeAllPatterns(): Flow<List<UsagePatternEntity>>

    @Query("SELECT * FROM usage_patterns WHERE dayType = :dayType ORDER BY bucketIndex ASC")
    fun observePatternsByDayType(dayType: Int): Flow<List<UsagePatternEntity>>

    @Query("SELECT * FROM usage_patterns WHERE dayType = :dayType AND bucketIndex = :bucketIndex LIMIT 1")
    suspend fun getPattern(dayType: Int, bucketIndex: Int): UsagePatternEntity?

    @Query("SELECT * FROM usage_patterns ORDER BY dayType ASC, bucketIndex ASC")
    suspend fun getAllPatternsSync(): List<UsagePatternEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPattern(pattern: UsagePatternEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPatterns(patterns: List<UsagePatternEntity>)

    @Query("DELETE FROM usage_patterns")
    suspend fun clearPatterns()

    // --- Ping Logs ---

    @Query("SELECT * FROM ping_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 40): Flow<List<PingLogEntity>>

    @Query("SELECT * FROM ping_logs WHERE timestamp >= :sinceMillis ORDER BY timestamp ASC")
    suspend fun getLogsSince(sinceMillis: Long): List<PingLogEntity>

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
    fun observeTrafficByDate(dateKey: String): Flow<DailyTrafficEntity?>

    @Query("SELECT * FROM daily_traffic WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getTrafficByDate(dateKey: String): DailyTrafficEntity?

    @Query("SELECT * FROM daily_traffic ORDER BY dateKey DESC LIMIT :limit")
    suspend fun getTrafficHistorySync(limit: Int = 30): List<DailyTrafficEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTraffic(traffic: DailyTrafficEntity)

    @Query("DELETE FROM daily_traffic WHERE dateKey < :olderThanDateKey")
    suspend fun pruneOldTraffic(olderThanDateKey: String)

    @Query("DELETE FROM daily_traffic")
    suspend fun clearTraffic()

    // --- Daily Learning Snapshots (24 Jam, 3 Hari, 7 Hari, 30 Hari) ---

    @Query("SELECT * FROM daily_learning_snapshots ORDER BY dateKey DESC LIMIT :limit")
    fun observeSnapshots(limit: Int = 35): Flow<List<DailyLearningSnapshotEntity>>

    @Query("SELECT * FROM daily_learning_snapshots ORDER BY dateKey DESC LIMIT :limit")
    suspend fun getSnapshotsSync(limit: Int = 35): List<DailyLearningSnapshotEntity>

    @Query("SELECT * FROM daily_learning_snapshots WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getSnapshotByDate(dateKey: String): DailyLearningSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: DailyLearningSnapshotEntity)

    @Query("DELETE FROM daily_learning_snapshots WHERE dateKey < :olderThanDateKey")
    suspend fun pruneOldSnapshots(olderThanDateKey: String)

    @Query("DELETE FROM daily_learning_snapshots")
    suspend fun clearSnapshots()
}
