package com.muzrc.netpulseai.ai

import android.content.Context
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.AppDao
import com.muzrc.netpulseai.data.DailyLearningSnapshotEntity
import com.muzrc.netpulseai.data.DailyTrafficEntity
import com.muzrc.netpulseai.data.DiagnosticJsonHelper
import com.muzrc.netpulseai.data.NetPulseSettings
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.UsagePatternEntity
import com.muzrc.netpulseai.util.LocaleManager
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class EngineState(
    val label: String,
    val shortLabel: String,
    @StringRes val labelRes: Int,
    @StringRes val shortLabelRes: Int
) {
    STOPPED(
        "Engine Stopped",
        "Stopped",
        R.string.engine_state_stopped,
        R.string.engine_state_stopped_short
    ),
    ACTIVE_PEAK(
        "Peak Active (Instant Response)",
        "Peak Active",
        R.string.engine_state_active_peak,
        R.string.engine_state_active_peak_short
    ),
    ACTIVE_NORMAL(
        "Moderate Active (Adaptive)",
        "Active Normal",
        R.string.engine_state_active_normal,
        R.string.engine_state_active_normal_short
    ),
    PRE_WAKE(
        "AI Pre-Wake (5m Early Ready)",
        "AI Pre-Wake",
        R.string.engine_state_pre_wake,
        R.string.engine_state_pre_wake_short
    ),
    WIFI_RELAXED(
        "Wi-Fi Power Saver Mode",
        "Wi-Fi Saver",
        R.string.engine_state_wifi_relaxed,
        R.string.engine_state_wifi_relaxed_short
    ),
    ZOMBIE_RECOVERY(
        "Stalled Connection Recovery",
        "Recovering",
        R.string.engine_state_zombie_recovery,
        R.string.engine_state_zombie_recovery_short
    ),
    AI_SLEEP(
        "AI Sleep Mode (Battery Saver)",
        "AI Sleep",
        R.string.engine_state_ai_sleep,
        R.string.engine_state_ai_sleep_short
    ),
    DOZE_SLEEP(
        "System Doze Sleep",
        "Doze Sleep",
        R.string.engine_state_doze_sleep,
        R.string.engine_state_doze_sleep_short
    ),
    THERMAL_PAUSE(
        "Thermal Guard Active",
        "Thermal Pause",
        R.string.engine_state_thermal_pause,
        R.string.engine_state_thermal_pause_short
    ),
    BATTERY_ECO(
        "Low Battery Eco Mode",
        "Battery Eco",
        R.string.engine_state_battery_eco,
        R.string.engine_state_battery_eco_short
    ),
    NO_NETWORK(
        "No Internet Connection",
        "No Network",
        R.string.engine_state_no_network,
        R.string.engine_state_no_network_short
    )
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
    val phaseTitle: String,
    @StringRes val labelRes: Int,
    @StringRes val phaseTitleRes: Int
) {
    HOURS_24(
        "24 Hours",
        24.0,
        1,
        "Baseline Learning Phase (24 Hours)",
        R.string.milestone_24h,
        R.string.milestone_24h_phase
    ),
    DAYS_3(
        "3 Days",
        72.0,
        3,
        "Routine Adaptation Phase (3 Days)",
        R.string.milestone_3d,
        R.string.milestone_3d_phase
    ),
    DAYS_7(
        "7 Days",
        168.0,
        7,
        "Weekly Cycle Phase (7 Days)",
        R.string.milestone_7d,
        R.string.milestone_7d_phase
    ),
    DAYS_30(
        "30 Days",
        720.0,
        30,
        "Mature Monthly Profile Phase (30 Days)",
        R.string.milestone_30d,
        R.string.milestone_30d_phase
    )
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
 * On-Device Statistical & Adaptive AI Engine:
 * - Reads 6 lightweight hardware sensors
 * - Smart Rules: Thermal Hysteresis (1.5C cooldown), Rate-Normalized Traffic,
 *   5m Pre-Wake Buffer, Backoff Zombie Stall Detection, and Time-Proportional EMA
 * - Generates localized dynamic learning insights for 24h, 3d, 7d, and 30d milestones
 */
class AdaptiveAiEngine(private val context: Context? = null) {

    companion object {
        // Rate-based thresholds (bytes/sec) so sleep cycles (60-90s) don't falsely count as active
        private const val ACTIVE_TRAFFIC_BPS = 1_024L
        private const val HOTSPOT_TRAFFIC_BPS = 2_560L
        private const val MINOR_SYNC_BPS = 512L

        // Short-cycle fallback byte thresholds (for cycles <= 35s)
        private const val ACTIVE_TRAFFIC_THRESHOLD_BYTES = 24_576L
        private const val BACKGROUND_HOTSPOT_TRAFFIC_BYTES = 65_536L
        private const val ZOMBIE_TX_THRESHOLD_BYTES = 2_048L

        // Thermal cooldown hysteresis (prevents 39.9C <-> 40.0C flapping)
        private const val THERMAL_HYSTERESIS_C = 1.5f
        private const val QUIET_STREAK_FOR_SLEEP = 3
    }

    private fun locString(@StringRes resId: Int, fallback: String, vararg args: Any): String {
        val ctx = context?.let { LocaleManager.localizedContext(it) }
        return if (ctx != null) {
            if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
        } else {
            if (args.isEmpty()) fallback else String.format(Locale.US, fallback, *args)
        }
    }

    /**
     * Decide engine action for the current cycle based on 6 sensors & 96 time buckets.
     */
    fun evaluateDecision(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        currentPattern: UsagePatternEntity?,
        nextPattern: UsagePatternEntity?,
        consecutiveTimeouts: Int,
        isCurrentlyThermalPaused: Boolean = false,
        cycleElapsedSec: Int = 30,
        quietScreenOffStreak: Int = 0
    ): AiDecision {
        // 1. Check internet connectivity first (0% energy use if offline)
        if (!sensor.isNetworkConnected || sensor.networkKind == NetworkKind.NONE) {
            return AiDecision(
                state = EngineState.NO_NETWORK,
                shouldPingNow = false,
                nextDelaySeconds = 20,
                reason = locString(
                    R.string.decision_no_network,
                    "No active network; engine is completely idle."
                ),
                bucketScore = currentPattern?.activityScore ?: 0.25f
            )
        }

        val currentScore = currentPattern?.activityScore ?: 0.35f
        val nextScore = nextPattern?.activityScore ?: 0.35f

        // 2. Thermal Guardrail with 1.5C Hysteresis (eliminates boundary flapping)
        val resumeTempC = (settings.maxTempCelsius - THERMAL_HYSTERESIS_C).coerceAtLeast(34.0f)
        if (sensor.batteryTempC >= settings.maxTempCelsius) {
            return AiDecision(
                state = EngineState.THERMAL_PAUSE,
                shouldPingNow = false,
                nextDelaySeconds = 90,
                reason = locString(
                    R.string.decision_thermal_pause,
                    "Battery temp %.1f°C exceeds %.1f°C limit. Pinging paused to cool down.",
                    sensor.batteryTempC,
                    settings.maxTempCelsius
                ),
                bucketScore = currentScore
            )
        }
        if (isCurrentlyThermalPaused && sensor.batteryTempC > resumeTempC) {
            return AiDecision(
                state = EngineState.THERMAL_PAUSE,
                shouldPingNow = false,
                nextDelaySeconds = 60,
                reason = locString(
                    R.string.decision_thermal_cooldown,
                    "Cooling down (%.1f°C). Pinging resumes at %.1f°C to protect battery.",
                    sensor.batteryTempC,
                    resumeTempC
                ),
                bucketScore = currentScore
            )
        }

        // 3. Low Battery Guardrail (unless charging)
        if (!sensor.isCharging && sensor.batteryPercent <= settings.minBatteryPercent) {
            return AiDecision(
                state = EngineState.BATTERY_ECO,
                shouldPingNow = false,
                nextDelaySeconds = 120,
                reason = locString(
                    R.string.decision_battery_eco,
                    "Battery at %d%% (below %d%% limit). Eco Mode active.",
                    sensor.batteryPercent,
                    settings.minBatteryPercent
                ),
                bucketScore = currentScore
            )
        }

        // 4. Smart Rule #2: Detect "Zombie" Stalled Connections with Backoff Protection
        val hasStalledTraffic = sensor.deltaTotalTxBytes >= ZOMBIE_TX_THRESHOLD_BYTES &&
            sensor.deltaTotalRxBytes == 0L &&
            (sensor.isScreenOn || sensor.deltaTotalTxBytes >= 8_192L)

        val shouldAttemptTimeoutRecovery = consecutiveTimeouts in 2..6 && sensor.isScreenOn
        if (hasStalledTraffic || shouldAttemptTimeoutRecovery) {
            val recoveryDelay = if (consecutiveTimeouts >= 4) 25 else 12
            return AiDecision(
                state = EngineState.ZOMBIE_RECOVERY,
                shouldPingNow = true,
                nextDelaySeconds = recoveryDelay,
                reason = locString(
                    R.string.decision_zombie_recovery,
                    "Stalled data path detected (Tx rising without Rx / consecutive timeouts). Sending recovery pulse."
                ),
                bucketScore = currentScore,
                isZombieTrigger = true
            )
        }

        // If adaptive AI mode is disabled by user -> use safe manual intervals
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
                reason = locString(
                    R.string.decision_manual_mode,
                    "Manual mode active (Adaptive AI disabled)."
                ),
                bucketScore = currentScore
            )
        }

        // Rate-normalized traffic classification
        val safeElapsed = cycleElapsedSec.coerceAtLeast(5)
        val bytesPerSec = sensor.deltaTotalBytes / safeElapsed
        val hasBackgroundStreamingOrHotspot = bytesPerSec >= HOTSPOT_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= BACKGROUND_HOTSPOT_TRAFFIC_BYTES)
        val hasActiveTraffic = bytesPerSec >= ACTIVE_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES)

        // 5. Smart Rule #1: Pre-Wake Buffer (5 minutes before predicted peak block)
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
                reason = locString(
                    R.string.decision_pre_wake,
                    "Your active window is predicted in %d min. Pre-warming modem early.",
                    minutesToNextBucket
                ),
                bucketScore = nextScore
            )
        }

        // 6. Check Deep Doze & AI Sleep (screen off & no hotspot/background traffic)
        if (!sensor.isScreenOn && !hasBackgroundStreamingOrHotspot) {
            if (sensor.isDozeMode && currentScore < 0.55f) {
                return AiDecision(
                    state = EngineState.DOZE_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 90,
                    reason = locString(
                        R.string.decision_doze_sleep,
                        "Device in Deep Doze with no activity. Engine is 100% asleep."
                    ),
                    bucketScore = currentScore
                )
            }
            if (!sensor.isCharging && currentScore < 0.35f) {
                return AiDecision(
                    state = EngineState.AI_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 60,
                    reason = locString(
                        R.string.decision_ai_sleep,
                        "This time block is usually quiet/sleep. Waiting for screen wake."
                    ),
                    bucketScore = currentScore
                )
            }
            // Shift-change protection: if screen stays off with idle traffic for 3+ cycles,
            // sleep immediately even if previous week's shift had high historical activity
            if (!sensor.isCharging && quietScreenOffStreak >= QUIET_STREAK_FOR_SLEEP) {
                return AiDecision(
                    state = EngineState.AI_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 60,
                    reason = locString(
                        R.string.decision_ai_sleep_idle,
                        "Screen off with idle traffic. AI Sleep active to save battery."
                    ),
                    bucketScore = currentScore
                )
            }
        }

        // 7. Determine Smart Active Interval (Peak vs Normal vs Wi-Fi vs Weak Signal)
        val isUserActivelyUsing = sensor.isScreenOn ||
            hasBackgroundStreamingOrHotspot ||
            hasActiveTraffic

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
                reason = locString(
                    R.string.decision_wifi_relaxed,
                    "Connected to Wi-Fi; interval relaxed to %ds to save battery.",
                    finalWifi
                ),
                bucketScore = currentScore
            )
        }

        // Mobile Data Network (4G/5G)
        val isWeakSignal = sensor.signalLevel in 0..1
        val isProlongedOutage = consecutiveTimeouts > 6
        val isPeakState = !isProlongedOutage && (
            (currentScore >= 0.65f && sensor.isScreenOn) ||
                (sensor.isScreenOn && hasActiveTraffic) ||
                (sensor.isCharging && sensor.isScreenOn)
            )

        val baseMobileInterval = when {
            isProlongedOutage -> settings.normalIntervalSec.coerceAtLeast(45)
            isPeakState && isWeakSignal -> (settings.peakIntervalSec - 3).coerceAtLeast(12)
            isPeakState -> settings.peakIntervalSec
            isUserActivelyUsing -> ((settings.peakIntervalSec + settings.normalIntervalSec) / 2)
            else -> settings.normalIntervalSec
        }

        val finalInterval = applyPreventiveThermalThrottling(sensor, settings, currentPattern, baseMobileInterval)
        val state = if (isPeakState) EngineState.ACTIVE_PEAK else EngineState.ACTIVE_NORMAL
        val signalNote = if (isWeakSignal) {
            locString(R.string.decision_weak_signal_note, " (weak 4G signal detected)")
        } else ""

        return AiDecision(
            state = state,
            shouldPingNow = true,
            nextDelaySeconds = finalInterval,
            reason = if (isPeakState) {
                locString(
                    R.string.decision_active_peak,
                    "Active peak window%s. Pulsing every %ds to keep modem ready.",
                    signalNote,
                    finalInterval
                )
            } else {
                locString(
                    R.string.decision_active_normal,
                    "Moderate activity%s. Adaptive interval %ds.",
                    signalNote,
                    finalInterval
                )
            },
            bucketScore = currentScore
        )
    }

    /**
     * Preventive Thermal Throttling:
     * If temperature approaches the limit (within ~2.5C) or this time bucket is historically warm,
     * stretch the interval early to prevent overheating.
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
     * Time-proportional EMA learning for 15-minute buckets so fast 18s active loops
     * do not outweigh 60-90s quiet sleep cycles.
     */
    fun computeUpdatedPattern(
        existing: UsagePatternEntity?,
        sensor: SensorSnapshot,
        pingLatencyMs: Int?,
        pingSucceeded: Boolean?,
        cycleElapsedSec: Int = 30
    ): UsagePatternEntity {
        val id = UsagePatternEntity.createId(sensor.dayType, sensor.bucketIndex)
        val current = existing ?: UsagePatternEntity(
            id = id,
            dayType = sensor.dayType,
            bucketIndex = sensor.bucketIndex
        )

        val safeElapsed = cycleElapsedSec.coerceAtLeast(5)
        val bytesPerSec = sensor.deltaTotalBytes / safeElapsed
        val isActiveTraffic = bytesPerSec >= ACTIVE_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES)
        val isHotspotTraffic = bytesPerSec >= HOTSPOT_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= BACKGROUND_HOTSPOT_TRAFFIC_BYTES)

        val observedScore = when {
            sensor.isScreenOn && isActiveTraffic -> 1.0f
            isHotspotTraffic -> 0.85f
            sensor.isScreenOn -> 0.55f
            sensor.isDozeMode -> 0.02f
            bytesPerSec >= MINOR_SYNC_BPS -> 0.28f
            else -> 0.06f
        }

        // Normalize EMA weight by cycle length (18s -> ~0.075, 45s -> ~0.19, 60-90s -> 0.25-0.30)
        val effectiveAlpha = (safeElapsed / 240f).coerceIn(0.06f, 0.30f)

        val blendedScore = if (current.sampleCount == 0) {
            observedScore
        } else {
            ((current.activityScore * (1f - effectiveAlpha)) + (observedScore * effectiveAlpha))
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
     * Create or update daily learning snapshot (for 24h, 3d, 7d, 30d history).
     * Includes observedMaxTempC so real temperatures during THERMAL_PAUSE are recorded accurately.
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
        latestIntervalSec: Int = 30,
        observedMaxTempC: Float = 0f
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
        } else (existing?.avgTempC ?: observedMaxTempC)
        val maxTemp = maxOf(
            logsForDate.maxOfOrNull { it.batteryTempC } ?: 0f,
            observedMaxTempC,
            existing?.maxTempC ?: 0f
        )

        val dayPatterns = patterns.filter { it.dayType == dayType && it.sampleCount > 0 }
        val (peakStart, peakEnd) = findContiguousWindow(dayPatterns, high = true)
        val (quietStart, quietEnd) = findContiguousWindow(dayPatterns, high = false)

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
     * Generates dynamic "What AI Has Learned" summaries for 24h, 3d, 7d, and 30d.
     * Never fabricates insights if elapsed learning time is insufficient.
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
                locString(R.string.unit_hours_fmt, "%.1f hrs", elapsedHours)
            } else {
                locString(R.string.unit_days_fmt, "%.1f days", elapsedHours / 24.0)
            }
            val targetLabel = locString(milestone.labelRes, milestone.label)
            val pct = (progress * 100f).roundToInt()

            return LearningReportOutput(
                milestone = milestone,
                isUnlocked = false,
                progressFraction = progress,
                progressSummary = locString(
                    R.string.report_locked_progress,
                    "Collecting data: %s / %s (%d%% done)",
                    elapsedFormatted,
                    targetLabel,
                    pct
                ),
                headline = locString(
                    R.string.report_locked_headline,
                    "Not Enough Time for %s Analysis",
                    targetLabel
                ),
                confidencePercent = (pct * 0.6f).roundToInt().coerceAtMost(50),
                insights = listOf(
                    LearningInsightItem(
                        heading = locString(R.string.report_locked_heading, "Current Learning Status"),
                        detail = locString(
                            R.string.report_locked_detail,
                            "AI is quietly observing your traffic patterns, screen state, and connection stability. The %s summary unlocks automatically once enough time elapses for accurate, non-guessed insights.",
                            targetLabel
                        )
                    )
                ),
                aiActionNote = locString(
                    R.string.report_locked_action,
                    "Keep the NetPulse AI service running normally to complete the learning cycle."
                )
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
        } else locString(R.string.report_24h_peak_identifying, "Still identifying peak blocks")

        val quietText = if (qStart >= 0) {
            "${DiagnosticJsonHelper.formatBucketTime(qStart)}–${DiagnosticJsonHelper.formatBucketTime(qEnd)}"
        } else locString(R.string.report_24h_quiet_none, "No long quiet periods recorded")

        val items = listOf(
            LearningInsightItem(
                locString(R.string.report_24h_insight_peak_h, "Detected Peak Hours"),
                locString(R.string.report_24h_insight_peak_d, "%s (highest traffic & screen activity).", peakText)
            ),
            LearningInsightItem(
                locString(R.string.report_24h_insight_quiet_h, "Quiet / Sleep Hours"),
                locString(R.string.report_24h_insight_quiet_d, "%s (AI Sleep / Doze mode active).", quietText)
            ),
            LearningInsightItem(
                locString(R.string.report_24h_insight_net_h, "Network Stability"),
                locString(
                    R.string.report_24h_insight_net_d,
                    "Average ping %d ms. %d stalled connection incidents auto-recovered.",
                    avgPing,
                    zombieCount
                )
            ),
            LearningInsightItem(
                locString(R.string.report_24h_insight_temp_h, "Thermal & Battery Status"),
                locString(
                    R.string.report_24h_insight_temp_d,
                    "Avg temp %.1f°C (max %.1f°C). Thermal guard triggered %d times.",
                    avgTemp,
                    maxTemp,
                    thermalCount
                )
            )
        )

        val action = locString(
            R.string.report_24h_action,
            "AI tuned ping interval to %ds during active hours and paused pings during quiet hours (%s).",
            settings.peakIntervalSec,
            quietText
        )

        return LearningReportOutput(
            milestone = LearningMilestone.HOURS_24,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = locString(
                R.string.report_24h_progress,
                "24 Hours Complete • %d network samples",
                logs24h.size
            ),
            headline = locString(R.string.report_24h_headline, "First 24-Hour Summary"),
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
            locString(
                R.string.report_3d_prewake_found,
                "Consistent activity starts around %s. Engine pre-warms at %s (%d min early).",
                DiagnosticJsonHelper.formatBucketTime(pStart),
                wakeStr,
                settings.preWakeMinutes
            )
        } else {
            locString(
                R.string.report_3d_prewake_refining,
                "Consistent wake-up pattern is being refined from the last 3 days."
            )
        }

        val avgInterval = snapshots.map { it.avgIntervalSec }.average().takeIf { !it.isNaN() }?.roundToInt() ?: settings.peakIntervalSec

        val items = listOf(
            LearningInsightItem(
                locString(R.string.report_3d_insight_prewake_h, "Early Wake Schedule (Pre-Wake)"),
                preWakeText
            ),
            LearningInsightItem(
                locString(R.string.report_3d_insight_net_h, "3-Day Network Profile"),
                locString(
                    R.string.report_3d_insight_net_d,
                    "%d%% Mobile Data (avg %d ms) • %d%% Wi-Fi (avg %d ms).",
                    mobilePct,
                    mobileAvgMs,
                    wifiPct,
                    wifiAvgMs
                )
            ),
            LearningInsightItem(
                locString(R.string.report_3d_insight_power_h, "Power Saving Impact"),
                locString(
                    R.string.report_3d_insight_power_d,
                    "AI put the engine to sleep for %.1f hours over 3 days without hurting responsiveness.",
                    totalSleepHours
                )
            )
        )

        val action = locString(
            R.string.report_3d_action,
            "Average interval tuned around %ds on 4G and relaxed to %ds on Wi-Fi.",
            avgInterval,
            settings.wifiRelaxedIntervalSec
        )

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_3,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = locString(
                R.string.report_3d_progress,
                "3 Days Complete • %d days recorded",
                snapshots.size
            ),
            headline = locString(R.string.report_3d_headline, "Last 3-Day Routine Pattern"),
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

        val insufficientLabel = locString(R.string.report_7d_insufficient_samples, "Not enough samples yet")
        val wdLabel = if (wdStart >= 0) "${DiagnosticJsonHelper.formatBucketTime(wdStart)}–${DiagnosticJsonHelper.formatBucketTime(wdEnd)}" else insufficientLabel
        val weLabel = if (weStart >= 0) "${DiagnosticJsonHelper.formatBucketTime(weStart)}–${DiagnosticJsonHelper.formatBucketTime(weEnd)}" else insufficientLabel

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
            locString(
                R.string.report_7d_hotspot_found,
                "Most frequent timeouts around %s (weekly failure rate %.1f%%).",
                DiagnosticJsonHelper.formatBucketTime(worstHotspot.bucketIndex),
                failRate
            )
        } else {
            locString(
                R.string.report_7d_hotspot_stable,
                "Connection stayed very stable all week (failure rate only %.1f%%).",
                failRate
            )
        }

        val items = listOf(
            LearningInsightItem(
                locString(R.string.report_7d_insight_days_h, "Weekdays vs Weekends"),
                locString(
                    R.string.report_7d_insight_days_d,
                    "Weekday peak: %s. Weekend peak: %s.",
                    wdLabel,
                    weLabel
                )
            ),
            LearningInsightItem(
                locString(R.string.report_7d_insight_eff_h, "Power & Data Efficiency"),
                locString(
                    R.string.report_7d_insight_eff_d,
                    "Engine spent %d%% of time in power-saving mode (AI Sleep/Doze), using only %.1f KB of ping data per week.",
                    sleepRatio,
                    pingKb7d
                )
            ),
            LearningInsightItem(
                locString(R.string.report_7d_insight_issue_h, "Connection Disruption Log"),
                hotspotText
            )
        )

        val recommendation = if (failRate >= 5.0) {
            locString(
                R.string.report_7d_rec_high_fail,
                "Timeout rate exceeds 5%. Run 'Test All DNS' in Settings during evening hours to pick the fastest route."
            )
        } else {
            locString(
                R.string.report_7d_rec_optimal,
                "Current thermal limit (%.1f°C) and DNS settings are optimal for your weekly cycle.",
                settings.maxTempCelsius
            )
        }

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_7,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = locString(R.string.report_7d_progress, "7 Days Complete • Weekly Cycle"),
            headline = locString(R.string.report_7d_headline, "Full Weekly Analysis (7 Days)"),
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
        val recent7 = snapshots.take(7).filter { it.peakStartBucket >= 0 }
        val older = snapshots.drop(7).filter { it.peakStartBucket >= 0 }
        val shiftText = if (recent7.isNotEmpty() && older.isNotEmpty()) {
            val recentAvgBucket = recent7.map { it.peakStartBucket }.average()
            val olderAvgBucket = older.map { it.peakStartBucket }.average()
            val diffHours = ((recentAvgBucket - olderAvgBucket) * 15.0) / 60.0
            if (abs(diffHours) >= 1.0) {
                val sign = if (diffHours > 0) "+" else ""
                locString(
                    R.string.report_30d_shift_detected,
                    "Detected an active schedule shift of %s%.1f hours in the past week (possible shift/routine change). AI Decay Factor has adapted.",
                    sign,
                    diffHours
                )
            } else {
                locString(
                    R.string.report_30d_shift_consistent,
                    "Daily routine stayed highly consistent across 30 days with no major shifts."
                )
            }
        } else {
            locString(
                R.string.report_30d_shift_stable,
                "30-day profile is stable and AI weighting prioritizes the latest 7 days."
            )
        }

        val bestHour = snapshots.filter { it.bestHour >= 0 }
            .groupingBy { it.bestHour }.eachCount().maxByOrNull { it.value }?.key
        val worstHour = snapshots.filter { it.worstHour >= 0 }
            .groupingBy { it.worstHour }.eachCount().maxByOrNull { it.value }?.key

        val qualityText = buildString {
            if (bestHour != null) {
                val bestStr = String.format(Locale.US, "%02d:00", bestHour)
                append(
                    locString(
                        R.string.report_30d_best_hour,
                        "Smoothest period around %s.",
                        bestStr
                    ).trimEnd()
                )
                append(" ")
            }
            if (worstHour != null) {
                val worstStr = String.format(Locale.US, "%02d:00", worstHour)
                append(
                    locString(
                        R.string.report_30d_worst_hour,
                        "Most congested period around %s.",
                        worstStr
                    )
                )
            } else {
                append(
                    locString(
                        R.string.report_30d_balanced,
                        "Line quality remained balanced throughout the day."
                    )
                )
            }
        }

        val totalZombies = snapshots.sumOf { it.zombieRecoveryCount }
        val totalThermal = snapshots.sumOf { it.thermalPauseCount }

        val items = listOf(
            LearningInsightItem(
                locString(R.string.report_30d_insight_shift_h, "Schedule / Shift Change Detection"),
                shiftText
            ),
            LearningInsightItem(
                locString(R.string.report_30d_insight_quality_h, "Monthly Connection Quality Map"),
                qualityText
            ),
            LearningInsightItem(
                locString(R.string.report_30d_insight_protect_h, "30-Day Protection Stats"),
                locString(
                    R.string.report_30d_insight_protect_d,
                    "%d stalled connections recovered and thermal guard protected your phone %d times from exceeding %.1f°C.",
                    totalZombies,
                    totalThermal,
                    settings.maxTempCelsius
                )
            )
        )

        return LearningReportOutput(
            milestone = LearningMilestone.DAYS_30,
            isUnlocked = true,
            progressFraction = 1f,
            progressSummary = locString(
                R.string.report_30d_progress,
                "Mature 30-Day Profile • %d days recorded",
                snapshots.size
            ),
            headline = locString(R.string.report_30d_headline, "Mature Monthly Profile (30 Days)"),
            confidencePercent = confidence,
            insights = items,
            aiActionNote = locString(
                R.string.report_30d_action,
                "On-device AI model is fully mature. Tap 'Copy Log' or 'Share .json' in the Home tab for deep tuning with Gemini."
            )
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
     * Find the longest contiguous 15-minute bucket window that is peak (high=true) or quiet (high=false).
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
                p != null && p.activityScore <= 0.30f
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
