package com.muzrc.netpulseai.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muzrc.netpulseai.data.AppDatabase
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Pekerja latar belakang harian (WorkManager):
 * 1. Menggunakan Decay Factor supaya corak 3-7 hari terkini diberi pemberat lebih tinggi
 *    berbanding corak lama (pantas menyesuaikan diri jika bertukar jadual/syif).
 * 2. Menjana snapshot harian semalam/hari ini untuk output 24 Jam, 3 Hari, 7 Hari, 30 Hari.
 * 3. Membersihkan rekod lama supaya saiz pangkalan data kekal kecil dan pantas.
 */
class DailyTrainerWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            ErrorLogManager.init(applicationContext)
            val db = AppDatabase.getInstance(applicationContext)
            val dao = db.appDao()
            val aiEngine = AdaptiveAiEngine()
            val now = System.currentTimeMillis()
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")

            // 1. Peraturan Pintar #3: Decay Factor pada blok yang sudah lama tidak aktif (> 3 hari)
            val patterns = dao.getAllPatternsSync()
            val threeDaysMs = TimeUnit.DAYS.toMillis(3)
            val decayed = patterns.map { p ->
                val ageMs = now - p.lastUpdatedMillis
                if (ageMs > threeDaysMs && p.sampleCount > 0) {
                    // Tarik skor lama perlahan-lahan ke arah neutral (0.25) supaya rutin baharu menang
                    val pulledScore = ((p.activityScore * 0.88f) + (0.25f * 0.12f)).coerceIn(0.05f, 1.0f)
                    val decayedTimeouts = (p.timeoutCount * 0.85f).toInt()
                    p.copy(
                        activityScore = pulledScore,
                        timeoutCount = decayedTimeouts
                    )
                } else {
                    p
                }
            }
            if (decayed.isNotEmpty()) {
                dao.upsertPatterns(decayed)
            }

            // 2. Pastikan snapshot untuk hari semalam & hari ini lengkap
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

            // 3. Pembersihan automatik (kekalkan 7 hari log ping, 35 hari trafik & snapshot)
            val pruneLogsBefore = now - TimeUnit.DAYS.toMillis(7)
            dao.pruneOldLogs(pruneLogsBefore)

            val pruneDateKey = today.minusDays(35).format(fmt)
            dao.pruneOldTraffic(pruneDateKey)
            dao.pruneOldSnapshots(pruneDateKey)

            Result.success()
        } catch (e: Exception) {
            ErrorLogManager.log(
                category = ErrorCategory.SERVICE,
                source = "DailyTrainerWorker",
                message = e.localizedMessage ?: "Gagal menjalankan kemaskini model harian",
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
