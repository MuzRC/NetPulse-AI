package com.muzrc.netpulseai.data

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.util.AppLanguage
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.netPulseDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "netpulse_ai_preferences"
)

enum class AppThemeMode(
    val key: String,
    val label: String,
    @StringRes val labelRes: Int
) {
    SYSTEM("system", "System", R.string.theme_system),
    DARK("dark", "Dark", R.string.theme_dark),
    LIGHT("light", "Light", R.string.theme_light);

    companion object {
        fun fromKey(key: String?): AppThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class PingProtocol(
    val key: String,
    val label: String,
    @StringRes val labelRes: Int,
    @StringRes val shortLabelRes: Int
) {
    UDP_LIGHTWEIGHT(
        "udp",
        "UDP Zero-Payload (Most Efficient)",
        R.string.protocol_udp_full,
        R.string.protocol_udp_short
    ),
    TCP_SYN(
        "tcp",
        "Lightweight TCP Port 53",
        R.string.protocol_tcp_full,
        R.string.protocol_tcp_short
    );

    companion object {
        fun fromKey(key: String?): PingProtocol = entries.firstOrNull { it.key == key } ?: UDP_LIGHTWEIGHT
    }
}

data class NetPulseSettings(
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val isServiceEnabled: Boolean = false,
    val autoStartOnBoot: Boolean = true,
    val aiAdaptiveEnabled: Boolean = true,
    val selectedDnsId: String = DnsPresets.AUTO_FAILOVER_ID,
    val customDnsIp: String = "1.1.1.1",
    val pingProtocol: PingProtocol = PingProtocol.UDP_LIGHTWEIGHT,
    val maxTempCelsius: Float = 40.0f,
    val minBatteryPercent: Int = 20,
    val peakIntervalSec: Int = 18,
    val normalIntervalSec: Int = 45,
    val wifiRelaxedIntervalSec: Int = 50,
    val preWakeMinutes: Int = 5,
    val firstLaunchTimestamp: Long = 0L,
    val activeProfileName: String = "Default Adaptive AI",
    // System Private DNS Auto-Switch (requires optional WRITE_SECURE_SETTINGS via ADB/Shizuku)
    val autoPrivateDnsEnabled: Boolean = false,
    val wifiDotFallbackEnabled: Boolean = true,
    val customDotHostname: String = "",
    val privateDnsCooldownSec: Int = 180,
    val hasSavedOriginalPrivateDns: Boolean = false,
    val originalPrivateDnsMode: String = "",
    val originalPrivateDnsSpecifier: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SERVICE_ENABLED = booleanPreferencesKey("service_enabled")
        val AUTO_START_BOOT = booleanPreferencesKey("auto_start_boot")
        val AI_ADAPTIVE = booleanPreferencesKey("ai_adaptive_enabled")
        val SELECTED_DNS_ID = stringPreferencesKey("selected_dns_id")
        val CUSTOM_DNS_IP = stringPreferencesKey("custom_dns_ip")
        val PING_PROTOCOL = stringPreferencesKey("ping_protocol")
        val MAX_TEMP_C = floatPreferencesKey("max_temp_c")
        val MIN_BATTERY_PCT = intPreferencesKey("min_battery_pct")
        val PEAK_INTERVAL_SEC = intPreferencesKey("peak_interval_sec")
        val NORMAL_INTERVAL_SEC = intPreferencesKey("normal_interval_sec")
        val WIFI_INTERVAL_SEC = intPreferencesKey("wifi_interval_sec")
        val PRE_WAKE_MINUTES = intPreferencesKey("pre_wake_minutes")
        val FIRST_LAUNCH_TS = longPreferencesKey("first_launch_ts")
        val ACTIVE_PROFILE_NAME = stringPreferencesKey("active_profile_name")

        val AUTO_PRIVATE_DNS = booleanPreferencesKey("auto_private_dns_enabled")
        val WIFI_DOT_FALLBACK = booleanPreferencesKey("wifi_dot_fallback_enabled")
        val CUSTOM_DOT_HOSTNAME = stringPreferencesKey("custom_dot_hostname")
        val PRIVATE_DNS_COOLDOWN_SEC = intPreferencesKey("private_dns_cooldown_sec")
        val HAS_SAVED_ORIG_PDNS = booleanPreferencesKey("has_saved_original_private_dns")
        val ORIG_PDNS_MODE = stringPreferencesKey("original_private_dns_mode")
        val ORIG_PDNS_SPECIFIER = stringPreferencesKey("original_private_dns_specifier")
    }

    val settingsFlow: Flow<NetPulseSettings> = context.netPulseDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val savedLangKey = prefs[Keys.APP_LANGUAGE] ?: LocaleManager.getSavedLanguage(context).key
            NetPulseSettings(
                appLanguage = AppLanguage.fromKey(savedLangKey),
                themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE]),
                isServiceEnabled = prefs[Keys.SERVICE_ENABLED] ?: false,
                autoStartOnBoot = prefs[Keys.AUTO_START_BOOT] ?: true,
                aiAdaptiveEnabled = prefs[Keys.AI_ADAPTIVE] ?: true,
                selectedDnsId = prefs[Keys.SELECTED_DNS_ID] ?: DnsPresets.AUTO_FAILOVER_ID,
                customDnsIp = prefs[Keys.CUSTOM_DNS_IP] ?: "1.1.1.1",
                pingProtocol = PingProtocol.fromKey(prefs[Keys.PING_PROTOCOL]),
                maxTempCelsius = prefs[Keys.MAX_TEMP_C] ?: 40.0f,
                minBatteryPercent = prefs[Keys.MIN_BATTERY_PCT] ?: 20,
                peakIntervalSec = prefs[Keys.PEAK_INTERVAL_SEC] ?: 18,
                normalIntervalSec = prefs[Keys.NORMAL_INTERVAL_SEC] ?: 45,
                wifiRelaxedIntervalSec = prefs[Keys.WIFI_INTERVAL_SEC] ?: 50,
                preWakeMinutes = prefs[Keys.PRE_WAKE_MINUTES] ?: 5,
                firstLaunchTimestamp = prefs[Keys.FIRST_LAUNCH_TS] ?: 0L,
                activeProfileName = prefs[Keys.ACTIVE_PROFILE_NAME] ?: "Default Adaptive AI",
                autoPrivateDnsEnabled = prefs[Keys.AUTO_PRIVATE_DNS] ?: false,
                wifiDotFallbackEnabled = prefs[Keys.WIFI_DOT_FALLBACK] ?: true,
                customDotHostname = prefs[Keys.CUSTOM_DOT_HOSTNAME] ?: "",
                privateDnsCooldownSec = prefs[Keys.PRIVATE_DNS_COOLDOWN_SEC] ?: 180,
                hasSavedOriginalPrivateDns = prefs[Keys.HAS_SAVED_ORIG_PDNS] ?: false,
                originalPrivateDnsMode = prefs[Keys.ORIG_PDNS_MODE] ?: "",
                originalPrivateDnsSpecifier = prefs[Keys.ORIG_PDNS_SPECIFIER] ?: ""
            )
        }

    suspend fun getCurrentSettings(): NetPulseSettings = settingsFlow.first()

    suspend fun ensureFirstLaunchRecorded(nowMillis: Long = System.currentTimeMillis()) {
        context.netPulseDataStore.edit { prefs ->
            val current = prefs[Keys.FIRST_LAUNCH_TS] ?: 0L
            if (current <= 0L) {
                prefs[Keys.FIRST_LAUNCH_TS] = nowMillis
            }
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        LocaleManager.setLanguage(context, language)
        context.netPulseDataStore.edit { it[Keys.APP_LANGUAGE] = language.key }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.netPulseDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setServiceEnabled(enabled: Boolean) {
        context.netPulseDataStore.edit { it[Keys.SERVICE_ENABLED] = enabled }
    }

    suspend fun setAutoStartOnBoot(enabled: Boolean) {
        context.netPulseDataStore.edit { it[Keys.AUTO_START_BOOT] = enabled }
    }

    suspend fun setAiAdaptiveEnabled(enabled: Boolean) {
        context.netPulseDataStore.edit { it[Keys.AI_ADAPTIVE] = enabled }
    }

    suspend fun setSelectedDns(dnsId: String) {
        context.netPulseDataStore.edit { it[Keys.SELECTED_DNS_ID] = dnsId }
    }

    suspend fun setCustomDnsIp(ip: String) {
        context.netPulseDataStore.edit {
            it[Keys.CUSTOM_DNS_IP] = ip.trim()
            it[Keys.SELECTED_DNS_ID] = DnsPresets.CUSTOM_DNS_ID
        }
    }

    suspend fun setPingProtocol(protocol: PingProtocol) {
        context.netPulseDataStore.edit { it[Keys.PING_PROTOCOL] = protocol.key }
    }

    suspend fun setMaxTempCelsius(tempC: Float) {
        val clamped = tempC.coerceIn(36.0f, 45.0f)
        context.netPulseDataStore.edit { it[Keys.MAX_TEMP_C] = clamped }
    }

    suspend fun setMinBatteryPercent(percent: Int) {
        val clamped = percent.coerceIn(10, 50)
        context.netPulseDataStore.edit { it[Keys.MIN_BATTERY_PCT] = clamped }
    }

    suspend fun setIntervals(peakSec: Int, normalSec: Int, wifiSec: Int) {
        context.netPulseDataStore.edit {
            it[Keys.PEAK_INTERVAL_SEC] = peakSec.coerceIn(10, 60)
            it[Keys.NORMAL_INTERVAL_SEC] = normalSec.coerceIn(20, 120)
            it[Keys.WIFI_INTERVAL_SEC] = wifiSec.coerceIn(20, 180)
        }
    }

    suspend fun setAutoPrivateDnsEnabled(enabled: Boolean) {
        context.netPulseDataStore.edit { it[Keys.AUTO_PRIVATE_DNS] = enabled }
    }

    suspend fun setWifiDotFallbackEnabled(enabled: Boolean) {
        context.netPulseDataStore.edit { it[Keys.WIFI_DOT_FALLBACK] = enabled }
    }

    suspend fun setCustomDotHostname(hostname: String) {
        context.netPulseDataStore.edit {
            it[Keys.CUSTOM_DOT_HOSTNAME] = hostname.trim().lowercase()
        }
    }

    suspend fun setPrivateDnsCooldownSec(seconds: Int) {
        context.netPulseDataStore.edit {
            it[Keys.PRIVATE_DNS_COOLDOWN_SEC] = seconds.coerceIn(60, 900)
        }
    }

    suspend fun saveOriginalPrivateDnsIfMissing(mode: String, specifier: String) {
        context.netPulseDataStore.edit { prefs ->
            val alreadySaved = prefs[Keys.HAS_SAVED_ORIG_PDNS] ?: false
            if (!alreadySaved) {
                prefs[Keys.HAS_SAVED_ORIG_PDNS] = true
                prefs[Keys.ORIG_PDNS_MODE] = mode
                prefs[Keys.ORIG_PDNS_SPECIFIER] = specifier
            }
        }
    }

    suspend fun clearOriginalPrivateDnsBackup() {
        context.netPulseDataStore.edit { prefs ->
            prefs[Keys.HAS_SAVED_ORIG_PDNS] = false
            prefs[Keys.ORIG_PDNS_MODE] = ""
            prefs[Keys.ORIG_PDNS_SPECIFIER] = ""
        }
    }

    suspend fun applyImportedProfile(profile: ImportedAiProfile) {
        context.netPulseDataStore.edit { prefs ->
            profile.profileName?.let { prefs[Keys.ACTIVE_PROFILE_NAME] = it }
            profile.selectedDnsId?.let { prefs[Keys.SELECTED_DNS_ID] = it }
            profile.customDnsIp?.takeIf { DnsPresets.isValidIpv4(it) }?.let {
                prefs[Keys.CUSTOM_DNS_IP] = it
            }
            profile.pingProtocol?.let { prefs[Keys.PING_PROTOCOL] = it.key }
            profile.maxTempCelsius?.let { prefs[Keys.MAX_TEMP_C] = it.coerceIn(36.0f, 45.0f) }
            profile.minBatteryPercent?.let { prefs[Keys.MIN_BATTERY_PCT] = it.coerceIn(10, 50) }
            profile.peakIntervalSec?.let { prefs[Keys.PEAK_INTERVAL_SEC] = it.coerceIn(10, 60) }
            profile.normalIntervalSec?.let { prefs[Keys.NORMAL_INTERVAL_SEC] = it.coerceIn(20, 120) }
            profile.wifiRelaxedIntervalSec?.let { prefs[Keys.WIFI_INTERVAL_SEC] = it.coerceIn(20, 180) }
            profile.preWakeMinutes?.let { prefs[Keys.PRE_WAKE_MINUTES] = it.coerceIn(0, 15) }
        }
    }

    suspend fun resetLearningStartTime(nowMillis: Long = System.currentTimeMillis()) {
        context.netPulseDataStore.edit {
            it[Keys.FIRST_LAUNCH_TS] = nowMillis
            it[Keys.ACTIVE_PROFILE_NAME] = "Default Adaptive AI"
        }
    }
}
