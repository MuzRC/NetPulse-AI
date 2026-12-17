package com.muzrc.netpulseai.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.AppDatabase
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.util.LocaleManager
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Daily background trainer worker (WorkManager):
 * 1. Applies true daily Decay Factor across all active buckets so recent 3-7 day routines
 *    dominate older shifts, and timeout hotspots reflect recent days instead of lifetime totals.
 * 2. Ensures yesterday's & today's daily snapshots are up to date for 24h, 3d, 7d, 30d reports.
 * 3. Prunes old logs/snapshots so the local Room DB stays compact and fast.
 */
class DailyTrainerWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            LocaleManager.init(applicationContext)
            ErrorLogManager.init(applicationContext)
            val db = AppDatabase.getInstance(applicationContext)
            val dao = db.appDao()
            val aiEngine = AdaptiveAiEngine(applicationContext)
            val now = System.currentTimeMillis()
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")

            // 1. Smart Rule #3: True daily Decay Factor across all populated buckets
            //    (previously only ran when ageMs > 3 days, which never triggered on 24/7 weekday buckets)
            val patterns = dao.getAllPatternsSync()
            val threeDaysMs = TimeUnit.DAYS.toMillis(3)
            val decayed = patterns.map { p ->
                if (p.sampleCount <= 0) {
                    p
                } else {
                    val ageMs = now - p.lastUpdatedMillis
                    val pulledScore = if (ageMs > threeDaysMs) {
                        // Faster decay for stale buckets (>3 days untouched)
                        ((p.activityScore * 0.85f) + (0.20f * 0.15f)).coerceIn(0.05f, 1.0f)
                    } else {
                        // Gentle 8% daily drift toward quiet-neutral so rotating shifts adapt smoothly
                        ((p.activityScore * 0.92f) + (0.22f * 0.08f)).coerceIn(0.05f, 1.0f)
                    }
                    // Daily 20% timeout decay so timeoutHotspots highlights the latest 5-7 days
                    val decayedTimeouts = (p.timeoutCount * 0.80f).toInt()
                    p.copy(
                        activityScore = pulledScore,
                        timeoutCount = decayedTimeouts
                    )
                }
            }
            if (decayed.isNotEmpty()) {
                dao.upsertPatterns(decayed)
            }

            // 2. Ensure snapshots for yesterday & today are finalized
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val yesterday = today.minusDays(1)

            listOf(yesterday, today).forEach { targetDate ->
                val dateKey = targetDate.format(fmt)
                val startMillis = targetDate.atStartOfDay(zone).toInstant().toEpochMilli()
                val endMillis = targetDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val logs = dao.getLogsSince(startMillis).filter { it.timestamp < endMillis }
                val traffic = dao.getTrafficByDate(dateKey)
                if (logs.isNotEmpty() || traffic != null) {
                    aiEngine.refreshDailySnapshot(
                        dao = dao,
                        dateKey = dateKey,
                        logsForDate = logs,
                        trafficForDate = traffic,
                        patterns = decayed
                    )
                }
            }

            // 3. Automatic retention cleanup (7 days ping logs, 35 days traffic & snapshots)
            val pruneLogsBefore = now - TimeUnit.DAYS.toMillis(7)
            dao.pruneOldLogs(pruneLogsBefore)

            val pruneDateKey = today.minusDays(35).format(fmt)
            dao.pruneOldTraffic(pruneDateKey)
            dao.pruneOldSnapshots(pruneDateKey)

            Result.success()
        } catch (e: Exception) {
            val locCtx = LocaleManager.localizedContext(applicationContext)
            ErrorLogManager.log(
                category = ErrorCategory.SERVICE,
                source = "DailyTrainerWorker",
                message = e.localizedMessage ?: locCtx.getString(R.string.err_daily_trainer_failed),
                throwable = e
            )
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "netpulse_daily_ai_trainer"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<DailyTrainerWorker>(
                24, TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
