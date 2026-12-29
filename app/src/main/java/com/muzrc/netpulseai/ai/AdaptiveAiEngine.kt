package com.muzrc.netpulseai.ai

import android.content.Context
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.NetPulseSettings
import com.muzrc.netpulseai.util.LocaleManager
import java.util.Locale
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
    val isZombieTrigger: Boolean = false
)

/**
 * Pure Real-Time Adaptive Engine:
 * - Reacts directly to live hardware sensors (network kind, signal strength,
 *   screen/Doze state, rate-normalized Rx/Tx traffic, battery level, and temperature).
 * - Thermal Guard with 1.5C cooldown hysteresis + preventive thermal throttling.
 * - Zombie stalled-connection detection with timeout backoff protection.
 * - Immediate screen-off idle sleep with zero historical bucket overhead.
 */
class AdaptiveAiEngine(private val context: Context? = null) {

    companion object {
        private const val ACTIVE_TRAFFIC_BPS = 1_024L
        private const val HOTSPOT_TRAFFIC_BPS = 2_560L

        private const val ACTIVE_TRAFFIC_THRESHOLD_BYTES = 24_576L
        private const val BACKGROUND_HOTSPOT_TRAFFIC_BYTES = 65_536L
        private const val ZOMBIE_TX_THRESHOLD_BYTES = 2_048L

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

    fun evaluateDecision(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        consecutiveTimeouts: Int,
        isCurrentlyThermalPaused: Boolean = false,
        cycleElapsedSec: Int = 30,
        quietScreenOffStreak: Int = 0
    ): AiDecision {
        // 1. Offline -> 0% energy use
        if (!sensor.isNetworkConnected || sensor.networkKind == NetworkKind.NONE) {
            return AiDecision(
                state = EngineState.NO_NETWORK,
                shouldPingNow = false,
                nextDelaySeconds = 20,
                reason = locString(
                    R.string.decision_no_network,
                    "No active network; engine is completely idle."
                )
            )
        }

        // 2. Thermal Guardrail with 1.5C Hysteresis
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
                )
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
                )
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
                )
            )
        }

        // 4. Zombie Stalled-Connection Detection with Backoff Protection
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
                isZombieTrigger = true
            )
        }

        // Manual fixed-interval mode if Adaptive toggle is off
        if (!settings.aiAdaptiveEnabled) {
            val baseInterval = if (sensor.networkKind == NetworkKind.WIFI) {
                settings.wifiRelaxedIntervalSec
            } else {
                settings.peakIntervalSec
            }
            val thermalAdjusted = applyPreventiveThermalThrottling(sensor, settings, baseInterval)
            return AiDecision(
                state = if (sensor.networkKind == NetworkKind.WIFI) EngineState.WIFI_RELAXED else EngineState.ACTIVE_NORMAL,
                shouldPingNow = true,
                nextDelaySeconds = thermalAdjusted,
                reason = locString(
                    R.string.decision_manual_mode,
                    "Manual mode active (Adaptive AI disabled)."
                )
            )
        }

        // Rate-normalized live traffic classification
        val safeElapsed = cycleElapsedSec.coerceAtLeast(5)
        val bytesPerSec = sensor.deltaTotalBytes / safeElapsed
        val hasBackgroundStreamingOrHotspot = bytesPerSec >= HOTSPOT_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= BACKGROUND_HOTSPOT_TRAFFIC_BYTES)
        val hasActiveTraffic = bytesPerSec >= ACTIVE_TRAFFIC_BPS ||
            (safeElapsed <= 35 && sensor.deltaTotalBytes >= ACTIVE_TRAFFIC_THRESHOLD_BYTES)

        // 5. Deep Doze & Idle Screen-Off Sleep
        if (!sensor.isScreenOn && !hasBackgroundStreamingOrHotspot) {
            if (sensor.isDozeMode) {
                return AiDecision(
                    state = EngineState.DOZE_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 90,
                    reason = locString(
                        R.string.decision_doze_sleep,
                        "Device in Deep Doze with no activity. Engine is 100% asleep."
                    )
                )
            }
            if (!sensor.isCharging && quietScreenOffStreak >= QUIET_STREAK_FOR_SLEEP) {
                return AiDecision(
                    state = EngineState.AI_SLEEP,
                    shouldPingNow = false,
                    nextDelaySeconds = 60,
                    reason = locString(
                        R.string.decision_ai_sleep_idle,
                        "Screen off with idle traffic. AI Sleep active to save battery."
                    )
                )
            }
        }

        // 6. Active Wi-Fi vs Mobile Data (4G/5G)
        val isUserActivelyUsing = sensor.isScreenOn ||
            hasBackgroundStreamingOrHotspot ||
            hasActiveTraffic

        if (sensor.networkKind == NetworkKind.WIFI) {
            val wifiBase = if (sensor.isScreenOn && hasActiveTraffic) {
                (settings.wifiRelaxedIntervalSec * 0.7f).roundToInt().coerceAtLeast(25)
            } else {
                settings.wifiRelaxedIntervalSec
            }
            val finalWifi = applyPreventiveThermalThrottling(sensor, settings, wifiBase)
            return AiDecision(
                state = EngineState.WIFI_RELAXED,
                shouldPingNow = true,
                nextDelaySeconds = finalWifi,
                reason = locString(
                    R.string.decision_wifi_relaxed,
                    "Connected to Wi-Fi; interval relaxed to %ds to save battery.",
                    finalWifi
                )
            )
        }

        val isWeakSignal = sensor.signalLevel in 0..1
        val isProlongedOutage = consecutiveTimeouts > 6
        val isPeakState = !isProlongedOutage && sensor.isScreenOn && (
            hasActiveTraffic || sensor.isCharging || isWeakSignal
            )

        val baseMobileInterval = when {
            isProlongedOutage -> settings.normalIntervalSec.coerceAtLeast(45)
            isPeakState && isWeakSignal -> (settings.peakIntervalSec - 3).coerceAtLeast(12)
            isPeakState -> settings.peakIntervalSec
            isUserActivelyUsing -> ((settings.peakIntervalSec + settings.normalIntervalSec) / 2)
            else -> settings.normalIntervalSec
        }

        val finalInterval = applyPreventiveThermalThrottling(sensor, settings, baseMobileInterval)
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
            }
        )
    }

    private fun applyPreventiveThermalThrottling(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        baseIntervalSec: Int
    ): Int {
        val marginToLimit = settings.maxTempCelsius - sensor.batteryTempC
        return when {
            marginToLimit <= 1.5f -> (baseIntervalSec * 1.6f).roundToInt().coerceAtMost(90)
            marginToLimit <= 2.5f -> (baseIntervalSec * 1.25f).roundToInt().coerceAtMost(75)
            else -> baseIntervalSec
        }
    }
}
