package com.muzrc.netpulseai.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File

data class ShizukuStatus(
    val binderAlive: Boolean = false,
    val preV11: Boolean = false,
    val permissionGranted: Boolean = false,
    val serviceBound: Boolean = false,
    val version: Int = -1,
    val uid: Int = -1
) {
    val isReady: Boolean get() = binderAlive && !preV11 && permissionGranted
}

data class ShellCommandResult(
    val exitCode: Int,
    val output: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

data class ShizukuGrantReport(
    val writeSecureSettingsGranted: Boolean,
    val batteryWhitelistGranted: Boolean,
    val detail: String
) {
    val allSucceeded: Boolean get() = writeSecureSettingsGranted && batteryWhitelistGranted
}

data class SignalTelemetry(
    val networkTechLabel: String = "",
    val signalDbm: Int = Int.MIN_VALUE,
    val signalLevel: Int = -1,
    val wifiLinkSpeedMbps: Int = -1,
    val capturedAtMillis: Long = 0L
)

/**
 * Central Shizuku bridge for NetPulse-AI:
 * - Tracks binder/permission/UserService lifecycle safely without crashing if Shizuku is absent.
 * - One-tap auto-grant for WRITE_SECURE_SETTINGS & battery whitelist.
 * - Real radio recovery (svc data / svc wifi toggle) for zombie connections.
 * - Background Data Saver toggle (cmd netpolicy).
 * - GPS-free 4G/5G & Wi-Fi signal telemetry via dumpsys/cmd wifi.
 * - Silent APK installation via ParcelFileDescriptor stream to shell UserService.
 */
object ShizukuBridge {

    private const val REQUEST_CODE_PERMISSION = 8051
    private const val SERVICE_BIND_TIMEOUT_MS = 4_000L

    private var appContext: Context? = null
    private var initialized = false

    @Volatile
    private var userService: IShellUserService? = null
    private var bindDeferred: CompletableDeferred<IShellUserService?>? = null
    private val bindMutex = Mutex()
    private val radioRecoveryMutex = Mutex()

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        if (_status.value.isReady) {
            requestBindNonBlocking()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        userService = null
        bindDeferred?.complete(null)
        bindDeferred = null
        refreshStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE_PERMISSION) {
            refreshStatus()
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                requestBindNonBlocking()
            }
        }
    }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = if (binder != null && binder.pingBinder()) {
                IShellUserService.Stub.asInterface(binder)
            } else {
                null
            }
            userService = svc
            bindDeferred?.complete(svc)
            refreshStatus()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            bindDeferred?.complete(null)
            bindDeferred = null
            refreshStatus()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized) {
            refreshStatus()
            return
        }
        initialized = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }.onFailure { err ->
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "ShizukuBridge.init",
                err.localizedMessage ?: "Failed to attach Shizuku listeners",
                err
            )
        }
        refreshStatus()
    }

    fun refreshStatus(): ShizukuStatus {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            userService = null
            val off = ShizukuStatus(binderAlive = false)
            _status.value = off
            return off
        }
        val preV11 = runCatching { Shizuku.isPreV11() }.getOrDefault(true)
        val granted = !preV11 && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val version = runCatching { Shizuku.getVersion() }.getOrDefault(-1)
        val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
        val bound = userService?.asBinder()?.pingBinder() == true
        if (!bound) {
            userService = null
        }

        val updated = ShizukuStatus(
            binderAlive = true,
            preV11 = preV11,
            permissionGranted = granted,
            serviceBound = bound,
            version = version,
            uid = uid
        )
        _status.value = updated
        return updated
    }

    fun isReady(): Boolean = refreshStatus().isReady

    fun requestPermission(): Boolean {
        val st = refreshStatus()
        if (!st.binderAlive || st.preV11) return false
        if (st.permissionGranted) {
            requestBindNonBlocking()
            return true
        }
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            true
        }.getOrDefault(false)
    }

    private fun buildUserServiceArgs(context: Context): Shizuku.UserServiceArgs {
        return Shizuku.UserServiceArgs(ComponentName(context, ShellUserService::class.java))
            .daemon(false)
            .processNameSuffix("shizuku_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private fun requestBindNonBlocking() {
        val ctx = appContext ?: return
        if (userService?.asBinder()?.pingBinder() == true) return
        if (!refreshStatus().isReady) return
        runCatching {
            Shizuku.bindUserService(buildUserServiceArgs(ctx), userServiceConnection)
        }
    }

    private suspend fun ensureService(): IShellUserService? = withContext(Dispatchers.IO) {
        val existing = userService
        if (existing != null && runCatching { existing.asBinder().pingBinder() }.getOrDefault(false)) {
            return@withContext existing
        }

        val ctx = appContext ?: return@withContext null
        if (!refreshStatus().isReady) return@withContext null

        bindMutex.withLock {
            val recheck = userService
            if (recheck != null && runCatching { recheck.asBinder().pingBinder() }.getOrDefault(false)) {
                return@withLock recheck
            }

            val deferred = CompletableDeferred<IShellUserService?>()
            bindDeferred = deferred
            val bindOk = runCatching {
                Shizuku.bindUserService(buildUserServiceArgs(ctx), userServiceConnection)
                true
            }.onFailure { err ->
                ErrorLogManager.log(
                    ErrorCategory.SYSTEM,
                    "ShizukuBridge.bindUserService",
                    err.localizedMessage ?: "Failed to bind Shizuku UserService",
                    err
                )
            }.getOrDefault(false)

            if (!bindOk) {
                bindDeferred = null
                return@withLock null
            }

            val bound = withTimeoutOrNull(SERVICE_BIND_TIMEOUT_MS) { deferred.await() }
            if (bound == null) {
                bindDeferred = null
            }
            refreshStatus()
            bound
        }
    }

    suspend fun runShell(command: String, timeoutSec: Int = 10): ShellCommandResult = withContext(Dispatchers.IO) {
        val svc = ensureService() ?: return@withContext ShellCommandResult(
            exitCode = -10,
            output = "Shizuku service unavailable"
        )
        try {
            val raw = svc.execCommand(command, timeoutSec)
            parseRawResult(raw)
        } catch (e: Exception) {
            userService = null
            refreshStatus()
            ErrorLogManager.log(
                ErrorCategory.SYSTEM,
                "ShizukuBridge.runShell",
                e.localizedMessage ?: "Shizuku command failed",
                e
            )
            ShellCommandResult(-11, e.localizedMessage ?: "Binder error")
        }
    }

    // --- 1-Tap Auto-Grant Permissions ---

    suspend fun grantWriteSecureSettings(context: Context): ShellCommandResult {
        val pkg = context.packageName
        return runShell("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS", timeoutSec = 8)
    }

    suspend fun grantBatteryWhitelist(context: Context): ShellCommandResult {
        val pkg = context.packageName
        return runShell("dumpsys deviceidle whitelist +$pkg", timeoutSec = 8)
    }

    suspend fun grantAllRecommendedPermissions(context: Context): ShizukuGrantReport {
        val wss = grantWriteSecureSettings(context)
        val batt = grantBatteryWhitelist(context)
        val wssOk = wss.isSuccess || runCatching {
            context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val battOk = batt.isSuccess || batt.output.contains("Added", ignoreCase = true) ||
            batt.output.contains("already", ignoreCase = true)
        val detail = "WSS(${wss.exitCode}): ${wss.output.take(120)} | Battery(${batt.exitCode}): ${batt.output.take(120)}"
        return ShizukuGrantReport(
            writeSecureSettingsGranted = wssOk,
            batteryWhitelistGranted = battOk,
            detail = detail
        )
    }

    // --- Real Radio Recovery for Zombie Connections ---

    suspend fun recoverMobileData(): ShellCommandResult = radioRecoveryMutex.withLock {
        val down = runShell("svc data disable", timeoutSec = 6)
        if (!down.isSuccess) return@withLock down
        delay(2_500L)
        runShell("svc data enable", timeoutSec = 6)
    }

    suspend fun recoverWifi(): ShellCommandResult = radioRecoveryMutex.withLock {
        val down = runShell("svc wifi disable", timeoutSec = 6)
        if (!down.isSuccess) return@withLock down
        delay(2_500L)
        runShell("svc wifi enable", timeoutSec = 6)
    }

    // --- System Data Saver (restrict-background) ---

    suspend fun isRestrictBackgroundEnabled(): Boolean? {
        val res = runShell("cmd netpolicy get restrict-background", timeoutSec = 5)
        if (!res.isSuccess) return null
        val lower = res.output.lowercase()
        return when {
            lower.contains("enabled") || lower.contains("true") -> true
            lower.contains("disabled") || lower.contains("false") -> false
            else -> null
        }
    }

    suspend fun setRestrictBackground(enabled: Boolean): ShellCommandResult {
        val flag = if (enabled) "true" else "false"
        return runShell("cmd netpolicy set restrict-background $flag", timeoutSec = 6)
    }

    // --- GPS-Free Signal Telemetry ---

    suspend fun readCellularTelemetry(): SignalTelemetry? = withContext(Dispatchers.IO) {
        val res = runShell(
            "dumpsys telephony.registry | grep -E 'mDataNetworkType=|mSignalStrength=|rsrp=' | head -n 12",
            timeoutSec = 5
        )
        if (!res.isSuccess || res.output.isBlank()) return@withContext null
        val out = res.output

        val tech = parseCellularTech(out)
        val rsrp = parseBestCellularDbm(out)
        val level = if (rsrp != Int.MIN_VALUE) mapCellularDbmToLevel(rsrp) else -1

        if (tech.isBlank() && rsrp == Int.MIN_VALUE) return@withContext null
        SignalTelemetry(
            networkTechLabel = tech,
            signalDbm = rsrp,
            signalLevel = level,
            capturedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun readWifiTelemetry(): SignalTelemetry? = withContext(Dispatchers.IO) {
        val res = runShell("cmd wifi status", timeoutSec = 5)
        if (!res.isSuccess || res.output.isBlank()) return@withContext null
        val out = res.output

        val rssiMatch = Regex("RSSI:\\s*(-?\\d+)", RegexOption.IGNORE_CASE).find(out)
        val speedMatch = Regex("Link speed:\\s*(\\d+)", RegexOption.IGNORE_CASE).find(out)
        val freqMatch = Regex("Frequency:\\s*(\\d+)", RegexOption.IGNORE_CASE).find(out)

        val rssi = rssiMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in -120..-10 } ?: Int.MIN_VALUE
        val speed = speedMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..10_000 } ?: -1
        val freq = freqMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1

        val bandLabel = when {
            freq in 2400..2500 -> "Wi-Fi 2.4G"
            freq in 5000..5900 -> "Wi-Fi 5G"
            freq >= 5925 -> "Wi-Fi 6G"
            else -> "Wi-Fi"
        }
        val level = if (rssi != Int.MIN_VALUE) mapWifiRssiToLevel(rssi) else -1

        if (rssi == Int.MIN_VALUE && speed <= 0) return@withContext null
        SignalTelemetry(
            networkTechLabel = bandLabel,
            signalDbm = rssi,
            signalLevel = level,
            wifiLinkSpeedMbps = speed,
            capturedAtMillis = System.currentTimeMillis()
        )
    }

    // --- Silent APK Installer (UID 2000 Stream via ParcelFileDescriptor) ---

    suspend fun installApkSilently(apkFile: File): ShellCommandResult = withContext(Dispatchers.IO) {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return@withContext ShellCommandResult(-1, "APK file missing or empty")
        }
        val svc = ensureService() ?: return@withContext ShellCommandResult(
            -10,
            "Shizuku service unavailable"
        )
        var pfd: ParcelFileDescriptor? = null
        try {
            pfd = ParcelFileDescriptor.open(apkFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val raw = svc.installApkFd(pfd, apkFile.length())
            val parsed = parseRawResult(raw)
            val success = parsed.isSuccess && parsed.output.contains("Success", ignoreCase = true)
            if (success) {
                ShellCommandResult(0, parsed.output)
            } else {
                ShellCommandResult(
                    exitCode = if (parsed.exitCode == 0) -12 else parsed.exitCode,
                    output = parsed.output.ifBlank { "pm install failed" }
                )
            }
        } catch (e: Exception) {
            ErrorLogManager.log(
                ErrorCategory.UPDATE,
                "ShizukuBridge.installApkSilently",
                e.localizedMessage ?: "Shizuku silent install failed",
                e
            )
            ShellCommandResult(-11, e.localizedMessage ?: "Silent install exception")
        } finally {
            runCatching { pfd?.close() }
        }
    }

    private fun parseRawResult(raw: String?): ShellCommandResult {
        if (raw.isNullOrBlank()) return ShellCommandResult(-9, "Empty shell response")
        val newlineIdx = raw.indexOf('\n')
        val header = if (newlineIdx >= 0) raw.substring(0, newlineIdx) else raw
        val body = if (newlineIdx >= 0) raw.substring(newlineIdx + 1) else ""
        val code = header.removePrefix("EXIT:").trim().toIntOrNull() ?: -9
        return ShellCommandResult(code, body)
    }

    private fun parseCellularTech(dumpsysOut: String): String {
        val codeMatch = Regex("mDataNetworkType=(\\d+)").find(dumpsysOut)
        val typeCode = codeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val fromCode = when (typeCode) {
            20 -> "5G NR"
            19 -> "4G+ LTE-CA"
            13 -> "4G LTE"
            15 -> "3G HSPA+"
            8, 9, 10 -> "3G HSPA"
            3 -> "3G UMTS"
            1, 2 -> "2G EDGE"
            else -> ""
        }
        if (fromCode.isNotBlank()) return fromCode

        val upper = dumpsysOut.uppercase()
        return when {
            upper.contains("NR_SA") || upper.contains("NR_NSA") || upper.contains("CELLSIGNALSTRENGTHNR") && upper.contains("SSRSRP=-") -> "5G NR"
            upper.contains("LTE_CA") -> "4G+ LTE-CA"
            upper.contains("LTE") -> "4G LTE"
            upper.contains("HSPA") || upper.contains("UMTS") -> "3G"
            else -> ""
        }
    }

    private fun parseBestCellularDbm(dumpsysOut: String): Int {
        val patterns = listOf(
            Regex("ssRsrp=(-?\\d+)", RegexOption.IGNORE_CASE),
            Regex("rsrp=(-?\\d+)", RegexOption.IGNORE_CASE),
            Regex("rssi=(-?\\d+)", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val valid = regex.findAll(dumpsysOut)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .firstOrNull { it in -140..-44 }
            if (valid != null) return valid
        }
        return Int.MIN_VALUE
    }

    private fun mapCellularDbmToLevel(dbm: Int): Int = when {
        dbm >= -85 -> 4
        dbm >= -98 -> 3
        dbm >= -108 -> 2
        dbm >= -118 -> 1
        else -> 0
    }

    private fun mapWifiRssiToLevel(rssi: Int): Int = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -78 -> 2
        rssi >= -88 -> 1
        else -> 0
    }
}
