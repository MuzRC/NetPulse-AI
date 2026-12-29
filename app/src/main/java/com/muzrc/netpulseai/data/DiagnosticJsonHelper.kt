package com.muzrc.netpulseai.data

import android.content.Context
import android.os.Build
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.service.PulseForegroundService
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.util.LocaleManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class BucketScoreOverride(
    val dayType: Int,
    val bucketIndex: Int,
    val activityScore: Float
)

data class ImportedAiProfile(
    val profileName: String?,
    val selectedDnsId: String?,
    val customDnsIp: String?,
    val pingProtocol: PingProtocol?,
    val maxTempCelsius: Float?,
    val minBatteryPercent: Int?,
    val peakIntervalSec: Int?,
    val normalIntervalSec: Int?,
    val wifiRelaxedIntervalSec: Int?,
    val preWakeMinutes: Int?,
    val bucketOverrides: List<BucketScoreOverride> = emptyList()
)

object DiagnosticJsonHelper {

    fun formatBucketTime(bucketIndex: Int): String {
        val clamped = bucketIndex.coerceIn(0, 95)
        val totalMin = clamped * 15
        val hour = totalMin / 60
        val min = totalMin % 60
        return String.format(Locale.US, "%02d:%02d", hour, min)
    }

    fun buildDiagnosticReportJson(
        settings: NetPulseSettings,
        patterns: List<UsagePatternEntity>,
        recentLogs24h: List<PingLogEntity>,
        trafficHistory: List<DailyTrafficEntity>,
        snapshots: List<DailyLearningSnapshotEntity>,
        recentErrors: List<ErrorLogEntry> = emptyList()
    ): String {
        val now = System.currentTimeMillis()
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        val elapsedHours = if (settings.firstLaunchTimestamp > 0L) {
            ((now - settings.firstLaunchTimestamp) / 3_600_000.0).coerceAtLeast(0.0)
        } else 0.0

        val live = PulseForegroundService.liveStatus.value
        val shizuku = ShizukuBridge.status.value

        val root = JSONObject()

        // 1. Metadata
        root.put("meta", JSONObject().apply {
            put("appName", "NetPulse AI")
            put("appVersion", BuildConfig.VERSION_NAME)
            put("versionCode", BuildConfig.VERSION_CODE)
            put("exportedAt", isoFormatter.format(Date(now)))
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidSdk", Build.VERSION.SDK_INT)
            put("learningHoursElapsed", (elapsedHours * 10.0).roundToInt() / 10.0)
            put("activeProfile", settings.activeProfileName)
        })

        // 2. Current Settings
        root.put("currentSettings", JSONObject().apply {
            put("appLanguage", settings.appLanguage.key)
            put("aiAdaptiveEnabled", settings.aiAdaptiveEnabled)
            put("selectedDnsId", settings.selectedDnsId)
            put("dnsDisplay", DnsPresets.displayNameFor(settings.selectedDnsId, settings.customDnsIp))
            put("customDnsIp", settings.customDnsIp)
            put("pingProtocol", settings.pingProtocol.key)
            put("maxTempCelsius", settings.maxTempCelsius.toDouble())
            put("minBatteryPercent", settings.minBatteryPercent)
            put("peakIntervalSec", settings.peakIntervalSec)
            put("normalIntervalSec", settings.normalIntervalSec)
            put("wifiRelaxedIntervalSec", settings.wifiRelaxedIntervalSec)
            put("preWakeMinutes", settings.preWakeMinutes)
            put("autoPrivateDnsEnabled", settings.autoPrivateDnsEnabled)
            put("wifiDotFallbackEnabled", settings.wifiDotFallbackEnabled)
            put("customDotHostname", settings.customDotHostname)
            put("privateDnsCooldownSec", settings.privateDnsCooldownSec)
            put("shizukuZombieRecoveryEnabled", settings.shizukuZombieRecoveryEnabled)
            put("shizukuRecoveryCooldownSec", settings.shizukuRecoveryCooldownSec)
            put("shizukuSilentInstallEnabled", settings.shizukuSilentInstallEnabled)
            put("shizukuSignalTelemetryEnabled", settings.shizukuSignalTelemetryEnabled)
            put("shizukuDataSaverOnSleepEnabled", settings.shizukuDataSaverOnSleepEnabled)
            put("wssManageMobileDataAlwaysOn", settings.wssManageMobileDataAlwaysOn)
            put("wssManageWifiScanAlways", settings.wssManageWifiScanAlways)
            put("wssThermalBatterySaverEnabled", settings.wssThermalBatterySaverEnabled)
        })

        // 2B. Shizuku, Private DNS & System Controls Status
        root.put("systemCapabilities", JSONObject().apply {
            put("shizukuBinderAlive", shizuku.binderAlive)
            put("shizukuPermissionGranted", shizuku.permissionGranted)
            put("shizukuServiceBound", shizuku.serviceBound)
            put("shizukuVersion", shizuku.version)
            put("writeSecureSettingsGranted", live.privateDnsPermGranted)
            put("privateDnsMode", live.privateDnsMode)
            put("privateDnsHost", live.privateDnsHost)
            put("privateDnsWifiFallbackActive", live.privateDnsWifiFallbackActive)
            put("privateDnsLastEvent", live.privateDnsEvent.name)
            put("sessionRadioRecoveries", live.sessionRadioRecoveries)
            put("networkTechLabel", live.networkTechLabel)
            put("signalDbm", if (live.signalDbm != Int.MIN_VALUE) live.signalDbm else JSONObject.NULL)
            put("wifiLinkSpeedMbps", if (live.wifiLinkSpeedMbps > 0) live.wifiLinkSpeedMbps else JSONObject.NULL)
            put("systemPowerTweakActive", live.systemPowerTweakActive)
            put("dataSaverAppliedByApp", live.dataSaverAppliedByApp)
        })

        // 3. Last 24h Ping Statistics
        val validLogs = recentLogs24h.filter { it.success && it.latencyMs >= 0 }
        val failedLogs = recentLogs24h.count { !it.success }
        val avgPing = if (validLogs.isNotEmpty()) validLogs.map { it.latencyMs }.average().roundToInt() else 0
        val minPing = validLogs.minOfOrNull { it.latencyMs } ?: 0
        val maxPing = validLogs.maxOfOrNull { it.latencyMs } ?: 0
        val avgTemp = if (recentLogs24h.isNotEmpty()) {
            (recentLogs24h.map { it.batteryTempC.toDouble() }.average() * 10.0).roundToInt() / 10.0
        } else 0.0
        val maxTemp = recentLogs24h.maxOfOrNull { it.batteryTempC }?.toDouble() ?: 0.0
        val successRate = if (recentLogs24h.isNotEmpty()) {
            ((validLogs.size * 1000.0) / recentLogs24h.size).roundToInt() / 10.0
        } else 0.0

        root.put("pingStats24h", JSONObject().apply {
            put("totalSamples", recentLogs24h.size)
            put("successCount", validLogs.size)
            put("timeoutCount", failedLogs)
            put("successRatePct", successRate)
            put("avgLatencyMs", avgPing)
            put("minLatencyMs", minPing)
            put("maxLatencyMs", maxPing)
            put("avgBatteryTempC", avgTemp)
            put("maxBatteryTempC", maxTemp)
        })

        // 4. Device Total vs NetPulse AI Data Usage (7 Days & 30 Days)
        val last7 = trafficHistory.take(7)
        val totalDevice7d = last7.sumOf { it.deviceTotalBytes }
        val totalApp7d = last7.sumOf { it.appPingTotalBytes }
        val appSharePct = if (totalDevice7d > 0L) {
            ((totalApp7d.toDouble() / totalDevice7d.toDouble()) * 10000.0).roundToInt() / 100.0
        } else 0.0

        val trafficArr = JSONArray()
        last7.forEach { day ->
            trafficArr.put(JSONObject().apply {
                put("date", day.dateKey)
                put("deviceTotalMB", ((day.deviceTotalBytes / 1_048_576.0) * 100.0).roundToInt() / 100.0)
                put("appPingKB", ((day.appPingTotalBytes / 1024.0) * 10.0).roundToInt() / 10.0)
                put("pingCount", day.pingCount)
            })
        }
        root.put("trafficComparison", JSONObject().apply {
            put("last7DaysDeviceTotalMB", ((totalDevice7d / 1_048_576.0) * 100.0).roundToInt() / 100.0)
            put("last7DaysAppPingKB", ((totalApp7d / 1024.0) * 10.0).roundToInt() / 10.0)
            put("appShareOfDeviceTrafficPct", appSharePct)
            put("daily", trafficArr)
        })

        // 5. 96-Block Learned Pattern Summary (Weekdays vs Weekends)
        root.put("learnedPatterns", JSONObject().apply {
            put("weekdayTopActive", buildBucketSummaryArray(
                patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKDAY && it.activityScore >= 0.55f }
                    .sortedByDescending { it.activityScore }
                    .take(12)
            ))
            put("weekdayQuiet", buildBucketSummaryArray(
                patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKDAY && it.activityScore <= 0.25f && it.sampleCount > 0 }
                    .sortedBy { it.activityScore }
                    .take(12)
            ))
            put("weekendTopActive", buildBucketSummaryArray(
                patterns.filter { it.dayType == UsagePatternEntity.DAY_TYPE_WEEKEND && it.activityScore >= 0.55f }
                    .sortedByDescending { it.activityScore }
                    .take(12)
            ))
            put("timeoutHotspots", buildBucketSummaryArray(
                patterns.filter { it.timeoutCount > 0 }
                    .sortedByDescending { it.timeoutCount }
                    .take(8)
            ))
        })

        // 6. Daily Snapshot History (up to 30 days)
        val snapArr = JSONArray()
        snapshots.take(30).forEach { snap ->
            snapArr.put(JSONObject().apply {
                put("date", snap.dateKey)
                put("isWeekend", snap.isWeekend)
                put("activeMin", snap.activeMinutes)
                put("sleepMin", snap.sleepMinutes)
                put("avgPingMs", snap.avgPingMs)
                put("mobileAvgMs", snap.mobileAvgPingMs)
                put("wifiAvgMs", snap.wifiAvgPingMs)
                put("totalPings", snap.totalPings)
                put("failedPings", snap.failedPings)
                put("thermalPauses", snap.thermalPauseCount)
                put("zombieRecoveries", snap.zombieRecoveryCount)
                put("avgTempC", (snap.avgTempC * 10f).roundToInt() / 10.0)
                put("maxTempC", (snap.maxTempC * 10f).roundToInt() / 10.0)
                if (snap.peakStartBucket >= 0) {
                    put("peakWindow", "${formatBucketTime(snap.peakStartBucket)}-${formatBucketTime(snap.peakEndBucket)}")
                }
                if (snap.quietStartBucket >= 0) {
                    put("quietWindow", "${formatBucketTime(snap.quietStartBucket)}-${formatBucketTime(snap.quietEndBucket)}")
                }
            })
        }
        root.put("dailyLearningSnapshots", snapArr)

        // 7. Recent 20 Error Logs
        val errArr = JSONArray()
        recentErrors.take(20).forEach { err ->
            errArr.put(JSONObject().apply {
                put("time", isoFormatter.format(Date(err.timestamp)))
                put("category", err.category.name)
                put("source", err.source)
                put("message", err.message)
                put("occurrences", err.occurrences)
                if (err.details.isNotBlank()) {
                    put("details", err.details.take(400))
                }
            })
        }
        root.put("recentErrors", errArr)

        // 8. Import Schema Hint for Two-Way Gemini Tuning
        root.put("tuningImportSchemaHint", JSONObject().apply {
            put("profileName", "Tuned Sabah 4G Profile")
            put("selectedDnsId", "cloudflare | google | auto_failover | custom_ip")
            put("customDnsIp", "1.1.1.1")
            put("pingProtocol", "udp | tcp")
            put("maxTempCelsius", 39.5)
            put("minBatteryPercent", 20)
            put("peakIntervalSec", 18)
            put("normalIntervalSec", 45)
            put("wifiRelaxedIntervalSec", 60)
            put("preWakeMinutes", 5)
        })

        return root.toString(2)
    }

    private fun buildBucketSummaryArray(items: List<UsagePatternEntity>): JSONArray {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(JSONObject().apply {
                put("bucket", p.bucketIndex)
                put("time", formatBucketTime(p.bucketIndex))
                put("score", (p.activityScore * 100f).roundToInt() / 100.0)
                put("avgPingMs", p.avgLatencyMs)
                put("timeouts", p.timeoutCount)
                put("samples", p.sampleCount)
            })
        }
        return arr
    }

    fun saveDiagnosticReportToCache(context: Context, jsonContent: String): File {
        val exportDir = File(context.cacheDir, "exports").apply {
            if (!exists()) mkdirs()
        }
        exportDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.startsWith("netpulse-ai-report-")) {
                old.delete()
            }
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val outFile = File(exportDir, "netpulse-ai-report-$stamp.json")
        outFile.writeText(jsonContent, Charsets.UTF_8)
        return outFile
    }

    fun parseImportedProfile(rawInput: String, context: Context? = null): Result<ImportedAiProfile> {
        val loc = context?.let { LocaleManager.localizedContext(it) }
        return runCatching {
            val cleaned = extractJsonObject(rawInput, loc)
            val obj = JSONObject(cleaned)

            val profileName = obj.optString("profileName", "").takeIf { it.isNotBlank() }
            val dnsIdRaw = obj.optString("selectedDnsId", "").takeIf { it.isNotBlank() }
            val validDnsId = dnsIdRaw?.takeIf {
                it == DnsPresets.AUTO_FAILOVER_ID ||
                    it == DnsPresets.CUSTOM_DNS_ID ||
                    DnsPresets.findById(it) != null
            }
            val customIp = obj.optString("customDnsIp", "").takeIf { DnsPresets.isValidIpv4(it) }
            val protocol = obj.optString("pingProtocol", "").takeIf { it.isNotBlank() }?.let {
                PingProtocol.fromKey(it)
            }

            val maxTemp = if (obj.has("maxTempCelsius")) {
                obj.getDouble("maxTempCelsius").toFloat().coerceIn(36.0f, 45.0f)
            } else null

            val minBatt = if (obj.has("minBatteryPercent")) {
                obj.getInt("minBatteryPercent").coerceIn(10, 50)
            } else null

            val peakSec = if (obj.has("peakIntervalSec")) {
                obj.getInt("peakIntervalSec").coerceIn(10, 60)
            } else null

            val normalSec = if (obj.has("normalIntervalSec")) {
                obj.getInt("normalIntervalSec").coerceIn(20, 120)
            } else null

            val wifiSec = if (obj.has("wifiRelaxedIntervalSec")) {
                obj.getInt("wifiRelaxedIntervalSec").coerceIn(20, 180)
            } else null

            val preWake = if (obj.has("preWakeMinutes")) {
                obj.getInt("preWakeMinutes").coerceIn(0, 15)
            } else null

            val overrides = mutableListOf<BucketScoreOverride>()
            val overridesArr = obj.optJSONArray("bucketOverrides")
            if (overridesArr != null) {
                for (i in 0 until overridesArr.length()) {
                    val item = overridesArr.optJSONObject(i) ?: continue
                    val dayType = item.optInt("dayType", 0).coerceIn(0, 1)
                    val bucket = item.optInt("bucketIndex", -1)
                    if (bucket in 0..95) {
                        val score = item.optDouble("activityScore", 0.5).toFloat().coerceIn(0.0f, 1.0f)
                        overrides.add(BucketScoreOverride(dayType, bucket, score))
                    }
                }
            }

            val hasAnySetting = listOf(
                profileName, validDnsId, customIp, protocol,
                maxTemp, minBatt, peakSec, normalSec, wifiSec, preWake
            ).any { it != null } || overrides.isNotEmpty()

            require(hasAnySetting) {
                loc?.getString(R.string.err_json_no_valid_params)
                    ?: "JSON file does not contain any valid NetPulse AI settings."
            }

            ImportedAiProfile(
                profileName = profileName,
                selectedDnsId = validDnsId,
                customDnsIp = customIp,
                pingProtocol = protocol,
                maxTempCelsius = maxTemp,
                minBatteryPercent = minBatt,
                peakIntervalSec = peakSec,
                normalIntervalSec = normalSec,
                wifiRelaxedIntervalSec = wifiSec,
                preWakeMinutes = preWake,
                bucketOverrides = overrides
            )
        }
    }

    private fun extractJsonObject(raw: String, loc: Context?): String {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1)
        }
        throw IllegalArgumentException(
            loc?.getString(R.string.err_json_not_found) ?: "JSON format not found."
        )
    }
}
