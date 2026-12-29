package com.muzrc.netpulseai.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository

data class SystemTweaksSnapshot(
    val permissionGranted: Boolean,
    val mobileDataAlwaysOn: Int,      // 1 = on, 0 = off, -1 = unknown
    val wifiScanAlwaysEnabled: Int,   // 1 = on, 0 = off, -1 = unknown
    val lowPowerMode: Int             // 1 = on, 0 = off, -1 = unknown
)

/**
 * Extended WRITE_SECURE_SETTINGS system controller (persists across reboots without Shizuku):
 * - mobile_data_always_on: turns off standby cellular radio while on stable Wi-Fi or AI Sleep
 *   to lower modem heat and save battery.
 * - wifi_scan_always_enabled: pauses background Wi-Fi scanning during AI Sleep / Battery Eco.
 * - low_power (System Battery Saver): optional guardrail during Thermal Pause or Battery Eco
 *   when unplugged; only turns off if NetPulse AI itself enabled it.
 *
 * Original user values are backed up in DataStore before first modification and cleanly restored.
 */
class SystemSettingsManager(private val context: Context) {

    fun hasPermission(): Boolean {
        return runCatching {
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun readSnapshot(): SystemTweaksSnapshot {
        val cr = context.contentResolver
        val mobileAlways = runCatching { Settings.Global.getInt(cr, KEY_MOBILE_DATA_ALWAYS_ON, -1) }.getOrDefault(-1)
        val wifiScan = runCatching { Settings.Global.getInt(cr, KEY_WIFI_SCAN_ALWAYS_ENABLED, -1) }.getOrDefault(-1)
        val lowPower = runCatching { Settings.Global.getInt(cr, KEY_LOW_POWER, -1) }.getOrDefault(-1)
        return SystemTweaksSnapshot(
            permissionGranted = hasPermission(),
            mobileDataAlwaysOn = mobileAlways,
            wifiScanAlwaysEnabled = wifiScan,
            lowPowerMode = lowPower
        )
    }

    suspend fun setMobileDataAlwaysOnManaged(
        enableRadioStandby: Boolean,
        prefsRepo: UserPreferencesRepository
    ): Boolean {
        if (!hasPermission()) return false
        val cr = context.contentResolver
        val current = runCatching { Settings.Global.getInt(cr, KEY_MOBILE_DATA_ALWAYS_ON, -1) }.getOrDefault(-1)
        if (current in 0..1) {
            prefsRepo.saveOriginalMobileDataAlwaysOnIfMissing(current)
        }
        val target = if (enableRadioStandby) {
            val cfg = prefsRepo.getCurrentSettings()
            if (cfg.hasSavedOrigMobileAlwaysOn && cfg.origMobileAlwaysOn in 0..1) {
                cfg.origMobileAlwaysOn
            } else {
                1
            }
        } else {
            0
        }
        if (current == target) return true
        return putGlobalIntSafe(KEY_MOBILE_DATA_ALWAYS_ON, target, "setMobileDataAlwaysOnManaged")
    }

    suspend fun setWifiScanAlwaysManaged(
        allowScanning: Boolean,
        prefsRepo: UserPreferencesRepository
    ): Boolean {
        if (!hasPermission()) return false
        val cr = context.contentResolver
        val current = runCatching { Settings.Global.getInt(cr, KEY_WIFI_SCAN_ALWAYS_ENABLED, -1) }.getOrDefault(-1)
        if (current in 0..1) {
            prefsRepo.saveOriginalWifiScanAlwaysIfMissing(current)
        }
        val target = if (allowScanning) {
            val cfg = prefsRepo.getCurrentSettings()
            if (cfg.hasSavedOrigWifiScanAlways && cfg.origWifiScanAlways in 0..1) {
                cfg.origWifiScanAlways
            } else {
                1
            }
        } else {
            0
        }
        if (current == target) return true
        return putGlobalIntSafe(KEY_WIFI_SCAN_ALWAYS_ENABLED, target, "setWifiScanAlwaysManaged")
    }

    suspend fun applyThermalOrBatteryLowPower(
        shouldEnable: Boolean,
        isCharging: Boolean,
        prefsRepo: UserPreferencesRepository
    ): Boolean {
        if (!hasPermission()) return false
        val cr = context.contentResolver
        val current = runCatching { Settings.Global.getInt(cr, KEY_LOW_POWER, 0) }.getOrDefault(0)
        val cfg = prefsRepo.getCurrentSettings()

        if (shouldEnable) {
            if (isCharging) return false
            if (current == 1) return true
            val ok = putGlobalIntSafe(KEY_LOW_POWER, 1, "enableLowPower")
            if (ok) {
                prefsRepo.setAppAppliedLowPower(true)
            }
            return ok
        } else {
            // Only turn off Battery Saver if NetPulse AI itself enabled it
            if (!cfg.appAppliedLowPower) return false
            val ok = if (current == 1) {
                putGlobalIntSafe(KEY_LOW_POWER, 0, "disableLowPower")
            } else {
                true
            }
            if (ok) {
                prefsRepo.setAppAppliedLowPower(false)
            }
            return ok
        }
    }

    suspend fun restoreAllManagedSettings(prefsRepo: UserPreferencesRepository): Boolean {
        if (!hasPermission()) return false
        val cfg = prefsRepo.getCurrentSettings()
        var allOk = true

        if (cfg.hasSavedOrigMobileAlwaysOn && cfg.origMobileAlwaysOn in 0..1) {
            if (!putGlobalIntSafe(KEY_MOBILE_DATA_ALWAYS_ON, cfg.origMobileAlwaysOn, "restoreMobileAlwaysOn")) {
                allOk = false
            }
        }
        if (cfg.hasSavedOrigWifiScanAlways && cfg.origWifiScanAlways in 0..1) {
            if (!putGlobalIntSafe(KEY_WIFI_SCAN_ALWAYS_ENABLED, cfg.origWifiScanAlways, "restoreWifiScanAlways")) {
                allOk = false
            }
        }
        if (cfg.appAppliedLowPower) {
            if (!putGlobalIntSafe(KEY_LOW_POWER, 0, "restoreLowPower")) {
                allOk = false
            }
            prefsRepo.setAppAppliedLowPower(false)
        }

        if (allOk) {
            prefsRepo.clearSystemTweaksBackups()
        }
        return allOk
    }

    private fun putGlobalIntSafe(key: String, value: Int, source: String): Boolean {
        return try {
            Settings.Global.putInt(context.contentResolver, key, value)
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "SystemSettingsManager.$source",
                e.localizedMessage ?: "Failed to update Settings.Global.$key=$value",
                e
            )
            false
        }
    }

    companion object {
        const val KEY_MOBILE_DATA_ALWAYS_ON = "mobile_data_always_on"
        const val KEY_WIFI_SCAN_ALWAYS_ENABLED = "wifi_scan_always_enabled"
        const val KEY_LOW_POWER = "low_power"
    }
}
