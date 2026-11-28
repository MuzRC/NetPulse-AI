package com.muzrc.netpulseai.ai

import com.muzrc.netpulseai.data.AppDao
import com.muzrc.netpulseai.data.DailyLearningSnapshotEntity
import com.muzrc.netpulseai.data.DailyTrafficEntity
import com.muzrc.netpulseai.data.DiagnosticJsonHelper
import com.muzrc.netpulseai.data.NetPulseSettings
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.UsagePatternEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class EngineState(val label: String, val shortLabel: String) {
    STOPPED("Enjin Dihentikan", "Berhenti"),
    ACTIVE_PEAK("Aktif Puncak (Respons Segera)", "Aktif Puncak"),
    ACTIVE_NORMAL("Aktif Sederhana (Adaptif)", "Aktif Normal"),
    PRE_WAKE("Pre-Wake AI (Sedia Awal 5m)", "Pre-Wake AI"),
    WIFI_RELAXED("Mod Wi-Fi Jimat Tenaga", "Wi-Fi Jimat"),
    ZOMBIE_RECOVERY("Pemulihan Sambungan Beku", "Pulih Talian"),
    AI_SLEEP("Mod Tidur AI (Jimat Bateri)", "AI Sleep"),
    DOZE_SLEEP("Tidur Doze Sistem", "Doze Sleep"),
    THERMAL_PAUSE("Pelindung Haba Aktif", "Thermal Pause"),
    BATTERY_ECO("Mod Jimat Bateri Rendah", "Eco Bateri"),
    NO_NETWORK("Tiada Sambungan Internet", "Tiada Talian")
}

data class AiDecision(
    val state: EngineState,
    val shouldPingNow: Boolean,
    val nextDelaySeconds: Int,
    val reason: String,
    val bucketScore: Float,
    val isZombieTrigger: Boolean = false
)

enum class LearningMilestone(
    val label: String,
    val requiredHours: Double,
    val daysWindow: Int,
    val phaseTitle: String
) {
    HOURS_24("24 Jam", 24.0, 1, "Fasa Pengenalan Asas (24 Jam)"),
    DAYS_3("3 Hari", 72.0, 3, "Fasa Penyesuaian Rutin (3 Hari)"),
    DAYS_7("7 Hari", 168.0, 7, "Fasa Kitaran Mingguan (7 Hari)"),
    DAYS_30("30 Hari", 720.0, 30, "Fasa Profil Matang Sebulan (30 Hari)")
}

data class LearningInsightItem(
    val heading: String,
    val detail: String
)

data class LearningReportOutput(
    val milestone: LearningMilestone,
    val isUnlocked: Boolean,
    val progressFraction: Float,
    val progressSummary: String,
    val headline: String,
    val confidencePercent: Int,
    val insights: List<LearningInsightItem>,
    val aiActionNote: String
)

/**
 * Enjin AI Tempatan (On-Device Statistical & Adaptive Engine):
 * - Membaca 6 sensor ringan
 * - 3 Peraturan Pintar: Pre-Wake Buffer 5m, Zombie Stall Detection, dan Decay Factor
 * - Menjana output rumusan pembelajaran dinamik untuk 24 Jam, 3 Hari, 7 Hari, dan 30 Hari
 */
class AdaptiveAiEngine {

    companion object {
        // Ambang trafik sebenar (> 24 KB dalam satu kitaran) supaya notifikasi kecil tidak menipu AI
        private const val ACTIVE_TRAFFIC_THRESHOLD_BYTES = 24_576L
        private const val BACKGROUND_HOTSPOT_TRAFFIC_BYTES = 65_536L
        private const val ZOMBIE_TX_THRESHOLD_BYTES = 2_048L
        private const val EMA_ALPHA = 0.25f
    }

    /**
     * Tentukan tindakan enjin untuk kitaran semasa berdasarkan 6 sensor & corak 96 blok masa.
     */
    fun evaluateDecision(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        currentPattern: UsagePatternEntity?,
        nextPattern: UsagePatternEntity?,
        consecutiveTimeouts: Int
    ): AiDecision {
        // 1. Semak sambungan internet terlebih dahulu (0% guna tenaga jika tiada talian)
        if (!sensor.isNetworkConnected || sensor.networkKind == NetworkKind.NONE) {
            return AiDecision(
                state = EngineState.NO_NETWORK,
                shouldPingNow = false,
                nextDelaySeconds = 20,
                reason = "Tiada rangkaian aktif; enjin berehat sepenuhnya.",
                bucketScore = currentPattern?.activityScore ?: 0.25f
            )
        }

        val currentScore = currentPattern?.activityScore ?: 0.35f
        val nextScore = nextPattern?.activityScore ?: 0.35f

        // 2. Pelindung Suhu Terma (Thermal Guardrail)
        if (sensor.batteryTempC >= settings.maxTempCelsius) {
            return AiDecision(
                state = EngineState.THERMAL_PAUSE,
                shouldPingNow = false,
                nextDelaySeconds = 90,
                reason = String.format(
                    Locale.US,
                    "Suhu bateri %.1f°C melebihi had %.1f°C. Ping dijeda untuk sejukkan telefon.",
                    sensor.batteryTempC,
                    settings.maxTempCelsius
                ),
                bucketScore = currentScore
            )
        }

        // 3. Pelindung Bateri Rendah (kecuali sedang dicas)
        if (!sensor.isCharging && sensor.batteryPercent <= settings.minBatteryPercent) {
            return AiDecision(
                state = EngineState.BATTERY_ECO,
                shouldPingNow = false,
                nextDelaySeconds = 120,
                reason = "Bateri ${sensor.batteryPercent}% (bawah had ${settings.minBatteryPercent}%). Mod Eco aktif.",
                bucketScore = currentScore
            )
        }

        // 4. Peraturan Pintar #2: Kesan Sambungan "Zombi" (Silent Stall)
        val hasStalledTraffic = sensor.deltaTotalTxBytes >= ZOMBIE_TX_THRESHOLD_BYTES &&
            sensor.deltaTotalRxBytes == 0L &&
            (sensor.isScreenOn || sensor.deltaTotalTxBytes >= 8_192L)

        if (hasStalledTraffic || (consecutiveTimeouts >= 2 && sensor.isScreenOn)) {
            return AiDecision(
                state = EngineState.ZOMBIE_RECOVERY,
                shouldPingNow = true,
                nextDelaySeconds = 10,
                reason = "Dikesan laluan data beku (Tx naik tanpa Rx / timeout berturut). Menghantar denyutan pemulihan.",
                bucketScore = currentScore,
                isZombieTrigger = true
            )
        }

        // Jika mod AI adaptif dimatikan oleh pengguna -> guna sela masa manual yang selamat
        if (!settings.aiAdaptiveEnabled) {
            val baseInterval = if (sensor.networkKind == NetworkKind.WIFI) {
                settings.wifiRelaxedIntervalSec
            } else {
                settings.peakIntervalSec
            }
            val thermalAdjusted = applyPreventiveThermalThrottling(sensor, settings, currentPattern, baseInterval)
            return AiDecision(
                state = if (sensor.networkKind == NetworkKind.WIFI) EngineState.WIFI_RELAXED else EngineState.ACTIVE_NORMAL,
                shouldPingNow = true,
                nextDelaySeconds = thermalAdjusted,
                reason = "Mod manual aktif (AI adaptif dinyahaktifkan).",
                bucketScore = currentScore
            )
        }

        // 5. Peraturan Pintar #1: Pre-Wake Buffer (5 minit sebelum blok puncak)
        val minuteInBucket = sensor.minuteOfHour % 15
        val minutesToNextBucket = 15 - minuteInBucket
        val isPreWakeWindow = settings.preWakeMinutes > 0 &&
            minutesToNextBucket <= settings.preWakeMinutes &&
            nextScore >= 0.60f &&
            currentScore < 0.55f

        if (isPreWakeWindow && !sensor.isScreenOn) {
            val interval = applyPreventiveThermalThrottling(sensor, settings, currentPattern, settings.peakIntervalSec)
            return AiDecision(
                state = EngineState.PRE_WAKE,
                shouldPingNow = true,
                nextDelaySeconds = interval,
                reason = "Waktu aktif kau dijangka bermula dalam $minutesToNextBucket minit. Modem dipanaskan awal.",
                bucketScore = nextScore
            )
        }

        // 6. Semak Deep Doze & Mod Tidur AI (bila skrin mati & tiada trafik hotspot/latar belakang)
        val hasBackgroundStreamingOrHotspot = sensor.deltaTotalBytes >= BACKGROUND_HOTSPOT_TRAFFIC_BYTES
        if (!sensor.isScreenOn && !hasBackgroundStreamingOrHotspot) {
            if (sensor.isDozeMode && currentScore < 0.50f) {
                return AiDecision(
                    state = EngineState.DOZE_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 90,
                    reason = "Peranti dalam Deep Doze tanpa pergerakan. Enjin tidur 100%.",
                    bucketScore = currentScore
                )
            }
            if (currentScore < 0.30f && !sensor.isCharging) {
                return AiDecision(
                    state = EngineState.AI_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 60,
                    reason = "Blok masa ini biasanya waktu senyap/tidur. Menunggu skrin dihidupkan.",
                    bucketScore = currentScore
                )
            }
        }

        // 7. Penentuan Sela Masa Aktif Pintar (Puncak vs Sederhana vs Wi-Fi vs Isyarat Lemah)
        val isUserActivelyUsing = sensor.isScreenOn ||
            hasBackgroundStreamingOrHotspot ||
            sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES

        if (sensor.networkKind == NetworkKind.WIFI) {
            val wifiBase = if (isUserActivelyUsing && currentScore >= 0.65f) {
                (settings.wifiRelaxedIntervalSec * 0.7f).roundToInt().coerceAtLeast(25)
            } else {
                settings.wifiRelaxedIntervalSec
            }
            val finalWifi = applyPreventiveThermalThrottling(sensor, settings, currentPattern, wifiBase)
            return AiDecision(
                state = EngineState.WIFI_RELAXED,
                shouldPingNow = true,
                nextDelaySeconds = finalWifi,
                reason = "Tersambung ke Wi-Fi; sela masa dilonggarkan ke ${finalWifi}s untuk jimat bateri.",
                bucketScore = currentScore
            )
        }

        // Rangkaian Data Mudah Alih (4G/5G)
        val isWeakSignal = sensor.signalLevel in 0..1
        val isPeakState = (currentScore >= 0.65f) ||
            (sensor.isScreenOn && sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES) ||
            (sensor.isCharging && sensor.isScreenOn)

        val baseMobileInterval = when {
            isPeakState && isWeakSignal -> (settings.peakIntervalSec - 3).coerceAtLeast(12)
            isPeakState -> settings.peakIntervalSec
            isUserActivelyUsing -> ((settings.peakIntervalSec + settings.normalIntervalSec) / 2)
            else -> settings.normalIntervalSec
        }

        val finalInterval = applyPreventiveThermalThrottling(sensor, settings, currentPattern, baseMobileInterval)
        val state = if (isPeakState) EngineState.ACTIVE_PEAK else EngineState.ACTIVE_NORMAL
        val signalNote = if (isWeakSignal) " (isyarat 4G lemah dikesan)" else ""

        return AiDecision(
            state = state,
            shouldPingNow = true,
            nextDelaySeconds = finalInterval,
            reason = if (isPeakState) {
                "Waktu puncak aktif$signalNote. Denyutan setiap ${finalInterval}s kekalkan modem bersedia."
            } else {
                "Aktiviti sederhana$signalNote. Sela masa adaptif ${finalInterval}s."
            },
            bucketScore = currentScore
        )
    }

    /**
     * Preventive Thermal Throttling:
     * Jika suhu hampir mencapai had (dalam lingkungan 2°C) atau blok masa ini memang sejarahnya panas,
     * panjangkan sela masa awal-awal supaya telefon tidak sempat panas melampau.
     */
    private fun applyPreventiveThermalThrottling(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        pattern: UsagePatternEntity?,
        baseIntervalSec: Int
    ): Int {
        val marginToLimit = settings.maxTempCelsius - sensor.batteryTempC
        val historicalHotBucket = (pattern != null && pattern.sampleCount >= 5 &&
            pattern.avgTempCelsius >= (settings.maxTempCelsius - 1.8f))

        return when {
            marginToLimit <= 1.5f -> (baseIntervalSec * 1.6f).roundToInt().coerceAtMost(90)
            marginToLimit <= 2.5f || historicalHotBucket -> (baseIntervalSec * 1.25f).roundToInt().coerceAtMost(75)
            else -> baseIntervalSec
        }
    }

    /**
     * Kemas kini skor pembelajaran blok 15 minit (Exponential Moving Average) secara ringan.
     */
    fun computeUpdatedPattern(
        existing: UsagePatternEntity?,
        sensor: SensorSnapshot,
        pingLatencyMs: Int?,
        pingSucceeded: Boolean?
    ): UsagePatternEntity {
        val id = UsagePatternEntity.createId(sensor.dayType, sensor.bucketIndex)
        val current = existing ?: UsagePatternEntity(
            id = id,
            dayType = sensor.dayType,
            bucketIndex = sensor.bucketIndex
        )

        // Kira pemerhatian aktiviti semasa (0.0 .. 1.0)
        val observedScore = when {
            sensor.isScreenOn && sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES -> 1.0f
            sensor.deltaTotalBytes >= BACKGROUND_HOTSPOT_TRAFFIC_BYTES -> 0.85f
            sensor.isScreenOn -> 0.60f
            sensor.isDozeMode -> 0.02f
            sensor.deltaTotalBytes >= 8_192L -> 0.30f
            else -> 0.08f
        }

        val blendedScore = if (current.sampleCount == 0) {
            observedScore
        } else {
            ((current.activityScore * (1f - EMA_ALPHA)) + (observedScore * EMA_ALPHA))
                .coerceIn(0.02f, 1.0f)
        }

        val blendedTraffic = if (current.sampleCount == 0) {
            sensor.deltaTotalBytes
        } else {
            ((current.avgTrafficBytes * 0.75) + (sensor.deltaTotalBytes * 0.25)).toLong()
        }

        val blendedTemp = if (current.sampleCount == 0) {
            sensor.batteryTempC
        } else {
            (current.avgTempCelsius * 0.8f) + (sensor.batteryTempC * 0.2f)
        }

        val updatedLatency = if (pingSucceeded == true && pingLatencyMs != null && pingLatencyMs >= 0) {
            if (current.avgLatencyMs <= 0) pingLatencyMs
            else ((current.avgLatencyMs * 0.75f) + (pingLatencyMs * 0.25f)).roundToInt()
        } else {
            current.avgLatencyMs
        }

        val updatedTimeouts = if (pingSucceeded == false) current.timeoutCount + 1 else current.timeoutCount
        val wifiInc = if (sensor.networkKind == NetworkKind.WIFI) 1 else 0
        val mobileInc = if (sensor.networkKind == NetworkKind.MOBILE) 1 else 0

        return current.copy(
            activityScore = blendedScore,
            avgTrafficBytes = blendedTraffic,
            avgTempCelsius = blendedTemp,
            avgLatencyMs = updatedLatency,
            timeoutCount = updatedTimeouts,
            sampleCount = current.sampleCount + 1,
            wifiSampleCount = current.wifiSampleCount + wifiInc,
            mobileSampleCount = current.mobileSampleCount + mobileInc,
            lastUpdatedMillis = sensor.timestampMillis
        )
    }

    /**
     * Jana atau kemas kini snapshot harian (untuk sejarah 24 Jam, 3 Hari, 7 Hari, 30 Hari).
     */
    suspend fun refreshDailySnapshot(
        dao: AppDao,
        dateKey: String,
        logsForDate: List<PingLogEntity>,
        trafficForDate: DailyTrafficEntity?,
        patterns: List<UsagePatternEntity>,
        activeMinutesInc: Int = 0,
        sleepMinutesInc: Int = 0,
        thermalPauseInc: Int = 0,
        zombieRecoveryInc: Int = 0,
        latestIntervalSec: Int = 30
    ) {
        val existing = dao.getSnapshotByDate(dateKey)
        val parsedDate = runCatching {
            LocalDate.parse(dateKey, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        }.getOrElse { LocalDate.now() }

        val dow = parsedDate.dayOfWeek
        val isWeekend = (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY)
        val dayType = if (isWeekend) UsagePatternEntity.DAY_TYPE_WEEKEND else UsagePatternEntity.DAY_TYPE_WEEKDAY

        val validLogs = logsForDate.filter { it.success && it.latencyMs >= 0 }
        val failedLogs = logsForDate.count { !it.success }
        val avgPing = if (validLogs.isNotEmpty()) validLogs.map { it.latencyMs }.average().roundToInt() else (existing?.avgPingMs ?: 0)

        val mobileValid = validLogs.filter { it.networkType == NetworkKind.MOBILE.name }
        val wifiValid = validLogs.filter { it.networkType == NetworkKind.WIFI.name }

        val mobileAvg = if (mobileValid.isNotEmpty()) mobileValid.map { it.latencyMs }.average().roundToInt() else (existing?.mobileAvgPingMs ?: 0)
        val wifiAvg = if (wifiValid.isNotEmpty()) wifiValid.map { it.latencyMs }.average().roundToInt() else (existing?.wifiAvgPingMs ?: 0)

        val avgTemp = if (logsForDate.isNotEmpty()) {
            logsForDate.map { it.batteryTempC.toDouble() }.average().toFloat()
        } else (existing?.avgTempC ?: 0f)
        val maxTemp = maxOf(
            logsForDate.maxOfOrNull { it.batteryTempC } ?: 0f,
            existing?.maxTempC ?: 0f
        )

        val dayPatterns = patterns.filter { it.dayType == dayType && it.sampleCount > 0 }
        val (peakStart, peakEnd) = findContiguousWindow(dayPatterns, high = true)
        val (quietStart, quietEnd) = findContiguousWindow(dayPatterns, high = false)

        // Cari jam terbaik & terburuk daripada log hari ini
        val byHour = validLogs.groupBy {
            java.time.Instant.ofEpochMilli(it.timestamp)
                .atZone(java.time.ZoneId.systemDefault()).hour
        }.filterValues { it.size >= 2 }

        val bestHour = byHour.minByOrNull { (_, list) -> list.map { it.latencyMs }.average() }?.key
            ?: (existing?.bestHour ?: -1)
        val worstHour = byHour.maxByOrNull { (_, list) -> list.map { it.latencyMs }.average() }?.key
            ?: (existing?.worstHour ?: -1)

        val updated = DailyLearningSnapshotEntity(
            dateKey = dateKey,
            dayOfWeek = dow.value,
            isWeekend = isWeekend,
            activeMinutes = (existing?.activeMinutes ?: 0) + activeMinutesInc,
            sleepMinutes = (existing?.sleepMinutes ?: 0) + sleepMinutesInc,
            thermalPauseCount = (existing?.thermalPauseCount ?: 0) + thermalPauseInc,
            zombieRecoveryCount = (existing?.zombieRecoveryCount ?: 0) + zombieRecoveryInc,
            totalPings = maxOf(logsForDate.size, existing?.totalPings ?: 0),
            failedPings = maxOf(failedLogs, existing?.failedPings ?: 0),
            avgPingMs = avgPing,
            mobileAvgPingMs = mobileAvg,
            wifiAvgPingMs = wifiAvg,
            mobileSamples = maxOf(logsForDate.count { it.networkType == NetworkKind.MOBILE.name }, existing?.mobileSamples ?: 0),
            wifiSamples = maxOf(logsForDate.count { it.networkType == NetworkKind.WIFI.name }, existing?.wifiSamples ?: 0),
            avgTempC = avgTemp,
            maxTempC = maxTemp,
            peakStartBucket = if (peakStart >= 0) peakStart else (existing?.peakStartBucket ?: -1),
            peakEndBucket = if (peakEnd >= 0) peakEnd else (existing?.peakEndBucket ?: -1),
            quietStartBucket = if (quietStart >= 0) quietStart else (existing?.quietStartBucket ?: -1),
            quietEndBucket = if (quietEnd >= 0) quietEnd else (existing?.quietEndBucket ?: -1),
            worstHour = worstHour,
            bestHour = bestHour,
            avgIntervalSec = if (existing == null) latestIntervalSec else ((existing.avgIntervalSec + latestIntervalSec) / 2),
            appPingBytes = trafficForDate?.appPingTotalBytes ?: (existing?.appPingBytes ?: 0L),
            deviceTotalBytes = trafficForDate?.deviceTotalBytes ?: (existing?.deviceTotalBytes ?: 0L),
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        dao.upsertSnapshot(updated)
    }

    /**
     * Menjana teks rumusan dinamik "Apa Yang AI Sudah Belajar" bagi 24 Jam, 3 Hari, 7 Hari, dan 30 Hari.
     * Tidak pernah mereka-reka output jika tempoh sebenar belum mencukupi.
     */
    fun generateMilestoneOutput(
        milestone: LearningMilestone,
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        recentLogs24h: List<PingLogEntity>,
        trafficHistory: List<DailyTrafficEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): LearningReportOutput {
        val elapsedHours = if (settings.firstLaunchTimestamp > 0L) {
            ((nowMillis - settings.firstLaunchTimestamp) / 3_600_000.0).coerceAtLeast(0.0)
        } else 0.0

        val progress = (elapsedHours / milestone.requiredHours).toFloat().coerceIn(0f, 1f)
        val hasEnoughData = elapsedHours >= milestone.requiredHours &&
            (snapshots.isNotEmpty() || recentLogs24h.isNotEmpty())

        if (!hasEnoughData) {
            val elapsedFormatted = if (elapsedHours < 24.0) {
                String.format(Locale.US, "%.1f jam", elapsedHours)
            } else {
                String.format(Locale.US, "%.1f hari", elapsedHours / 24.0)
            }
            val targetLabel = milestone.label
            val pct = (progress * 100f).roundToInt()

            return LearningReportOutput(
                milestone = milestone,
                isUnlocked = false,
                progressFraction = progress,
                progressSummary = "Mengumpul data: $elapsedFormatted / $targetLabel ($pct% selesai)",
                headline = "Belum Cukup Tempoh untuk Analisis $targetLabel",
                confidencePercent = (pct * 0.6f).roundToInt().coerceAtMost(50),
                insights = listOf(
                    LearningInsightItem(
                        heading = "Status Pembelajaran Semasa",
                        detail = "AI sedang memerhati corak trafik data, skrin, dan kestabilan talian secara senyap. Rumusan $targetLabel akan terbuka automatik selepas cukup tempoh supaya hasil tepat dan tidak meneka."
                    )
                ),
                aiActionNote = "Biarkan servis NetPulse AI aktif seperti biasa untuk lengkapkan kitaran pembelajaran."
            )
        }

        val windowSnapshots = snapshots.take(milestone.daysWindow)
        val confidence = computeConfidenceScore(patterns, windowSnapshots, elapsedHours, milestone)

        return when (milestone) {
            LearningMilestone.HOURS_24 -> build24HourReport(settings, patterns, windowSnapshots, recentLogs24h, confidence)
            LearningMilestone.DAYS_3 -> build3DayReport(settings, patterns, windowSnapshots, confidence)
            LearningMilestone.DAYS_7 -> build7DayReport(settings, patterns, windowSnapshots, trafficHistory, confidence)
            LearningMilestone.DAYS_30 -> build30DayReport(settings, patterns, windowSnapshots, confidence)
        }
    }

    private fun build24HourReport(
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        logs24h: List<PingLogEntity>,
        confidence: Int
    ): LearningReportOutput {
        val valid = logs24h.filter { it.success && it.latencyMs >= 0 }
        val avgPing = if (valid.isNotEmpty()) valid.map { it.latencyMs }.average().roundToInt()
        else (snapshots.firstOrNull()?.avgPingMs ?: 0)
        val avgTemp = if (logs24h.isNotEmpty()) logs24h.map { it.batteryTempC.toDouble() }.average()
        else (snapshots.firstOrNull()?.avgTempC?.toDouble() ?: 0.0)
        val maxTemp = maxOf(
            logs24h.maxOfOrNull { it.batteryTempC } ?: 0f,
            snapshots.firstOrNull()?.maxTempC ?: 0f
        )
        val zombieCount = snapshots.firstOrNull()?.zombieRecoveryCount ?: 0
        val thermalCount = snapshots.firstOrNull()?.thermalPauseCount ?: 0

        val allPopulated = patterns.filter { it.sampleCount > 0 }
        val (pStart, pEnd) = findContiguousWindow(allPopulated, high = true)
        val (qStart, qEnd) = findContiguousWindow(allPopulated, high = false)

        val peakText = if (pStart >= 0) {
            "${DiagnosticJsonHelper.formatBucketTime(pStart)}–${DiagnosticJsonHelper.formatBucketTime(pEnd)}"
        } else "Masih mengenal pasti blok puncak"
        val quietText = if (qStart >= 0) {
            "${DiagnosticJsonHelper.formatBucketTime(qStart)}–${DiagnosticJsonHelper.formatBucketTime(qEnd)}"
        } else "Tiada tempoh senyap panjang direkodkan"

        val items = listOf(
            LearningInsightItem("Waktu Puncak Dikesan", "$peakText (aliran trafik & skrin paling tinggi)."),
            LearningInsightItem("Waktu Senyap / Tidur", "$quietText (mod AI Sleep / Doze aktif)."),
            LearningInsightItem(
                "Kestabilan Rangkaian",
                "Purata ping ${avgPing} ms. $zombieCount insiden sambungan beku dipulihkan secara automatik."
            ),
            LearningInsightItem(
                "Status Haba & Bateri",
                String.format(
                    Locale.US,
                    "Suhu purata %.1f°C (maksimum %.1f°C). Pelindung haba diaktifkan %d kali.",
                    avgTemp, maxTemp, thermalCount
                )
            )
        )

        val action = "AI melaras sela masa ping kepada ${settings.peakIntervalSec}s pada waktu aktif dan menghentikan ping pada waktu senyap ($quietText)."

        return LearningReportOutput(
            milestone = LearningMilestone.HOURS_24,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = "Lengkap 24 Jam • ${logs24h.size} sampel rangkaian",
            headline = "Ringkasan 24 Jam Pertama",
            confidencePercent = confidence,
            insights = items,
            aiActionNote = action
        )
    }

    private fun build3DayReport(
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        confidence: Int
    ): LearningReportOutput {
        val totalMobile = snapshots.sumOf { it.mobileSamples }
        val totalWifi = snapshots.sumOf { it.wifiSamples }
        val sumNet = (totalMobile + totalWifi).coerceAtLeast(1)
        val mobilePct = ((totalMobile * 100.0) / sumNet).roundToInt()
        val wifiPct = 100 - mobilePct

        val mobileAvgMs = snapshots.filter { it.mobileAvgPingMs > 0 }.map { it.mobileAvgPingMs }.average().takeIf { !it.isNaN() }?.roundToInt() ?: 0
        val wifiAvgMs = snapshots.filter { it.wifiAvgPingMs > 0 }.map { it.wifiAvgPingMs }.average().takeIf { !it.isNaN() }?.roundToInt() ?: 0

        val totalSleepHours = snapshots.sumOf { it.sleepMinutes } / 60.0
        val weekdayPatterns = patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKDAY && it.sampleCount > 0 }
        val (pStart, _) = findContiguousWindow(weekdayPatterns.ifEmpty { patterns.filter { it.sampleCount > 0 } }, high = true)

        val preWakeText = if (pStart >= 0) {
            val startMin = pStart * 15
            val wakeMin = (startMin - settings.preWakeMinutes).coerceAtLeast(0)
            val wakeStr = String.format(Locale.US, "%02d:%02d", wakeMin / 60, wakeMin % 60)
            "Aktiviti konsisten bermula sekitar ${DiagnosticJsonHelper.formatBucketTime(pStart)}. Enjin mula bersedia awal jam $wakeStr (${settings.preWakeMinutes} minit lebih awal)."
        } else {
            "Corak bangun konsisten sedang diperhalusi berdasarkan 3 hari terkini."
        }

        val avgInterval = snapshots.map { it.avgIntervalSec }.average().takeIf { !it.isNaN() }?.roundToInt() ?: settings.peakIntervalSec

        val items = listOf(
            LearningInsightItem("Jadual Bangun Awal (Pre-Wake)", preWakeText),
            LearningInsightItem(
                "Profil Rangkaian 3 Hari",
                "$mobilePct% Data Mudah Alih (purata ${mobileAvgMs} ms) • $wifiPct% Wi-Fi (purata ${wifiAvgMs} ms)."
            ),
            LearningInsightItem(
                "Kesan Penjimatan Tenaga",
                String.format(Locale.US, "AI telah menidurkan enjin selama %.1f jam dalam 3 hari tanpa mengganggu respons internet.", totalSleepHours)
            )
        )

        val action = "Sela masa purata ditala sekitar ${avgInterval}s pada 4G dan dilonggarkan ke ${settings.wifiRelaxedIntervalSec}s apabila bersambung ke Wi-Fi."

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_3,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = "Lengkap 3 Hari • ${snapshots.size} hari direkodkan",
            headline = "Corak Rutin 3 Hari Terkini",
            confidencePercent = confidence,
            insights = items,
            aiActionNote = action
        )
    }

    private fun build7DayReport(
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        trafficHistory: List<DailyTrafficEntity>,
        confidence: Int
    ): LearningReportOutput {
        val weekdayP = patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKDAY && it.sampleCount > 0 }
        val weekendP = patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKEND && it.sampleCount > 0 }
        val (wdStart, wdEnd) = findContiguousWindow(weekdayP, high = true)
        val (weStart, weEnd) = findContiguousWindow(weekendP, high = true)

        val wdLabel = if (wdStart >= 0) "${DiagnosticJsonHelper.formatBucketTime(wdStart)}–${DiagnosticJsonHelper.formatBucketTime(wdEnd)}" else "Belum cukup sampel"
        val weLabel = if (weStart >= 0) "${DiagnosticJsonHelper.formatBucketTime(weStart)}–${DiagnosticJsonHelper.formatBucketTime(weEnd)}" else "Belum cukup sampel"

        val totalActive = snapshots.sumOf { it.activeMinutes }
        val totalSleep = snapshots.sumOf { it.sleepMinutes }
        val sleepRatio = if (totalActive + totalSleep > 0) {
            ((totalSleep * 100.0) / (totalActive + totalSleep)).roundToInt()
        } else 0

        val totalPings = snapshots.sumOf { it.totalPings }.coerceAtLeast(1)
        val totalFailed = snapshots.sumOf { it.failedPings }
        val failRate = ((totalFailed * 1000.0) / totalPings).roundToInt() / 10.0

        val pingBytes7d = trafficHistory.take(7).sumOf { it.appPingTotalBytes }
        val pingKb7d = ((pingBytes7d / 1024.0) * 10.0).roundToInt() / 10.0

        val worstHotspot = patterns.filter { it.timeoutCount > 0 }.maxByOrNull { it.timeoutCount }
        val hotspotText = if (worstHotspot != null) {
            "Timeout paling kerap sekitar ${DiagnosticJsonHelper.formatBucketTime(worstHotspot.bucketIndex)} (kadar gagal mingguan $failRate%)."
        } else {
            "Talian sangat stabil sepanjang minggu (kadar gagal cuma $failRate%)."
        }

        val items = listOf(
            LearningInsightItem("Hari Bekerja vs Hujung Minggu", "Hari bekerja puncak: $wdLabel. Hujung minggu puncak: $weLabel."),
            LearningInsightItem("Kecekapan Tenaga & Data", "Enjin berada dalam mod jimat (AI Sleep/Doze) sebanyak $sleepRatio% masa, dengan penggunaan data ping cuma $pingKb7d KB seminggu."),
            LearningInsightItem("Rekod Gangguan Talian", hotspotText)
        )

        val recommendation = if (failRate >= 5.0) {
            "Kadar timeout melebihi 5%. Disyorkan jalankan 'Uji Semua DNS' dalam Tetapan pada waktu malam untuk pilih laluan terpantas."
        } else {
            "Tetapan suhu (${settings.maxTempCelsius}°C) dan DNS semasa berada pada tahap optimum untuk kitaran mingguan kau."
        }

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_7,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = "Lengkap 7 Hari • Kitaran Mingguan",
            headline = "Analisis Mingguan Penuh (7 Hari)",
            confidencePercent = confidence,
            insights = items,
            aiActionNote = recommendation
        )
    }

    private fun build30DayReport(
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        confidence: Int
    ): LearningReportOutput {
        // Kesan anjakan jadual/syif: bandingkan puncak 7 hari terkini vs 7-30 hari lepas
        val recent7 = snapshots.take(7).filter { it.peakStartBucket >= 0 }
        val older = snapshots.drop(7).filter { it.peakStartBucket >= 0 }
        val shiftText = if (recent7.isNotEmpty() && older.isNotEmpty()) {
            val recentAvgBucket = recent7.map { it.peakStartBucket }.average()
            val olderAvgBucket = older.map { it.peakStartBucket }.average()
            val diffHours = ((recentAvgBucket - olderAvgBucket) * 15.0) / 60.0
            if (abs(diffHours) >= 1.0) {
                val sign = if (diffHours > 0) "+" else ""
                String.format(
                    Locale.US,
                    "Dikesan anjakan jadual aktif sebanyak %s%.1f jam pada minggu terkini (kemungkinan tukar jadual/syif). Pemberat AI (Decay Factor) telah menyesuaikan diri.",
                    sign, diffHours
                )
            } else {
                "Rutin harian kekal sangat konsisten sepanjang 30 hari tanpa anjakan besar."
            }
        } else {
            "Profil 30 hari stabil dan pemberat AI sentiasa mengutamakan 7 hari terkini."
        }

        val bestHour = snapshots.filter { it.bestHour >= 0 }
            .groupingBy { it.bestHour }.eachCount().maxByOrNull { it.value }?.key
        val worstHour = snapshots.filter { it.worstHour >= 0 }
            .groupingBy { it.worstHour }.eachCount().maxByOrNull { it.value }?.key

        val qualityText = buildString {
            append(if (bestHour != null) "Masa paling lancar sekitar ${String.format(Locale.US, "%02d:00", bestHour)}. " else "")
            append(if (worstHour != null) "Masa paling sesak sekitar ${String.format(Locale.US, "%02d:00", worstHour)}." else "Kualiti talian seimbang sepanjang hari.")
        }

        val totalZombies = snapshots.sumOf { it.zombieRecoveryCount }
        val totalThermal = snapshots.sumOf { it.thermalPauseCount }

        val items = listOf(
            LearningInsightItem("Pengesanan Anjakan Jadual / Syif", shiftText),
            LearningInsightItem("Peta Kualiti Talian Sebulan", qualityText),
            LearningInsightItem(
                "Statistik Perlindungan 30 Hari",
                "$totalZombies sambungan beku berjaya dipulihkan dan $totalThermal kali pelindung haba menyelamatkan telefon daripada melebihi ${settings.maxTempCelsius}°C."
            )
        )

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_30,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = "Profil Matang 30 Hari • ${snapshots.size} hari direkodkan",
            headline = "Profil Matang Sebulan (30 Hari)",
            confidencePercent = confidence,
            insights = items,
            aiActionNote = "Model AI tempatan sudah matang sepenuhnya. Kau boleh tekan 'Export Laporan AI (.json)' di tab Utama untuk analisis mendalam bersama Gemini."
        )
    }

    private fun computeConfidenceScore(
        patterns: List<UsagePatternEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        elapsedHours: Double,
        milestone: LearningMilestone
    ): Int {
        val coveredBuckets = patterns.count { it.sampleCount >= 2 }
        val coverageRatio = (coveredBuckets / 96.0).coerceIn(0.0, 1.0)
        val timeMaturity = (elapsedHours / 720.0).coerceIn(0.15, 1.0)
        val snapBonus = (snapshots.size / milestone.daysWindow.toDouble()).coerceIn(0.2, 1.0)
        return (((coverageRatio * 0.45) + (timeMaturity * 0.35) + (snapBonus * 0.20)) * 100.0)
            .roundToInt()
            .coerceIn(20, 99)
    }

    /**
     * Cari julat blok 15 minit berturut-turut yang paling aktif (high=true) atau paling senyap (high=false).
     */
    private fun findContiguousWindow(
        patterns: List<UsagePatternEntity>,
        high: Boolean
    ): Pair<Int, Int> {
        if (patterns.isEmpty()) return -1 to -1
        val byBucket = patterns.associateBy { it.bucketIndex }
        var bestStart = -1
        var bestEnd = -1
        var bestLen = 0

        var curStart = -1
        for (b in 0..95) {
            val p = byBucket[b]
            val matches = if (high) {
                p != null && p.activityScore >= 0.55f
            } else {
                p != null && p.activityScore <= 0.25f
            }
            if (matches) {
                if (curStart == -1) curStart = b
                val len = b - curStart + 1
                if (len > bestLen) {
                    bestLen = len
                    bestStart = curStart
                    bestEnd = (b + 1).coerceAtMost(95)
                }
            } else {
                curStart = -1
            }
        }
        return bestStart to bestEnd
    }
}
