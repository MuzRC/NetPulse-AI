package com.muzrc.netpulseai.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muzrc.netpulseai.BuildConfig
import com.muzrc.netpulseai.NetPulseApp
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.ai.AdaptiveAiEngine
import com.muzrc.netpulseai.ai.LearningMilestone
import com.muzrc.netpulseai.ai.LearningReportOutput
import com.muzrc.netpulseai.ai.NetworkKind
import com.muzrc.netpulseai.data.AppThemeMode
import com.muzrc.netpulseai.data.DailyLearningSnapshotEntity
import com.muzrc.netpulseai.data.DailyTrafficEntity
import com.muzrc.netpulseai.data.DiagnosticJsonHelper
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogEntry
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.NetPulseSettings
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.PingProtocol
import com.muzrc.netpulseai.data.UsagePatternEntity
import com.muzrc.netpulseai.network.DnsBenchmarkResult
import com.muzrc.netpulseai.network.LightweightPinger
import com.muzrc.netpulseai.network.PrivateDnsEvent
import com.muzrc.netpulseai.network.PrivateDnsManager
import com.muzrc.netpulseai.network.PrivateDnsSnapshot
import com.muzrc.netpulseai.network.SystemTweaksSnapshot
import com.muzrc.netpulseai.network.UpdateCheckResult
import com.muzrc.netpulseai.network.UpdateInfo
import com.muzrc.netpulseai.service.PulseForegroundService
import com.muzrc.netpulseai.service.PulseLiveStatus
import com.muzrc.netpulseai.service.UpdateDownloadService
import com.muzrc.netpulseai.service.UpdateDownloadState
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.shizuku.ShizukuStatus
import com.muzrc.netpulseai.util.AppLanguage
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

sealed class UpdateCheckUiState {
    data object Idle : UpdateCheckUiState()
    data object Checking : UpdateCheckUiState()
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckUiState()
    data class UpToDate(val versionName: String, val versionCode: Int) : UpdateCheckUiState()
    data class Error(val message: String) : UpdateCheckUiState()
}

data class PermissionHealthState(
    val notificationsGranted: Boolean = true,
    val batteryUnrestricted: Boolean = false,
    val installPackagesGranted: Boolean = false,
    val writeSecureSettingsGranted: Boolean = false,
    val privateDnsSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
) {
    val allEssentialGranted: Boolean
        get() = notificationsGranted && batteryUnrestricted

    val allGranted: Boolean
        get() = notificationsGranted && batteryUnrestricted && installPackagesGranted
}

class NetPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as NetPulseApp
    private val dao = app.database.appDao()
    private val prefsRepo = app.preferencesRepository
    private val updateManager = app.updateManager
    private val systemSettingsManager = app.systemSettingsManager
    private val aiEngine = AdaptiveAiEngine(app)
    private val pinger = LightweightPinger(app)
    private val privateDnsManager = PrivateDnsManager(app)

    val settings: StateFlow<NetPulseSettings> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetPulseSettings())

    val liveStatus: StateFlow<PulseLiveStatus> = PulseForegroundService.liveStatus
    val downloadState: StateFlow<UpdateDownloadState> = UpdateDownloadService.downloadState
    val errorLogs: StateFlow<List<ErrorLogEntry>> = ErrorLogManager.logsFlow
    val shizukuStatus: StateFlow<ShizukuStatus> = ShizukuBridge.status

    val recentLogs: StateFlow<List<PingLogEntity>> = dao.observeRecentLogs(60)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allPatterns: StateFlow<List<UsagePatternEntity>> = dao.observeAllPatterns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trafficHistory: StateFlow<List<DailyTrafficEntity>> = dao.observeTrafficHistory(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val snapshots: StateFlow<List<DailyLearningSnapshotEntity>> = dao.observeSnapshots(35)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _permissionState = MutableStateFlow(readPermissionHealthState())
    val permissionState: StateFlow<PermissionHealthState> = _permissionState.asStateFlow()

    private val _privateDnsState = MutableStateFlow(privateDnsManager.readCurrentState())
    val privateDnsState: StateFlow<PrivateDnsSnapshot> = _privateDnsState.asStateFlow()

    private val _systemTweaksState = MutableStateFlow(systemSettingsManager.readSnapshot())
    val systemTweaksState: StateFlow<SystemTweaksSnapshot> = _systemTweaksState.asStateFlow()

    private val _isSyncingPrivateDns = MutableStateFlow(false)
    val isSyncingPrivateDns: StateFlow<Boolean> = _isSyncingPrivateDns.asStateFlow()

    private val _isShizukuBusy = MutableStateFlow(false)
    val isShizukuBusy: StateFlow<Boolean> = _isShizukuBusy.asStateFlow()

    private val _selectedMilestone = MutableStateFlow(LearningMilestone.HOURS_24)
    val selectedMilestone: StateFlow<LearningMilestone> = _selectedMilestone.asStateFlow()

    val milestoneReport: StateFlow<LearningReportOutput> = combine(
        _selectedMilestone,
        settings,
        allPatterns,
        snapshots,
        recentLogs,
        trafficHistory,
        LocaleManager.languageFlow
    ) { values ->
        val milestone = values[0] as LearningMilestone
        val cfg = values[1] as NetPulseSettings
        @Suppress("UNCHECKED_CAST")
        val patterns = values[2] as List<UsagePatternEntity>
        @Suppress("UNCHECKED_CAST")
        val snaps = values[3] as List<DailyLearningSnapshotEntity>
        @Suppress("UNCHECKED_CAST")
        val logs = values[4] as List<PingLogEntity>
        @Suppress("UNCHECKED_CAST")
        val traffic = values[5] as List<DailyTrafficEntity>

        aiEngine.generateMilestoneOutput(
            milestone = milestone,
            settings = cfg,
            patterns = patterns,
            snapshots = snaps,
            recentLogs24h = logs,
            trafficHistory = traffic
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        aiEngine.generateMilestoneOutput(
            milestone = LearningMilestone.HOURS_24,
            settings = NetPulseSettings(),
            patterns = emptyList(),
            snapshots = emptyList(),
            recentLogs24h = emptyList(),
            trafficHistory = emptyList()
        )
    )

    private val _benchmarkResults = MutableStateFlow<List<DnsBenchmarkResult>>(emptyList())
    val benchmarkResults: StateFlow<List<DnsBenchmarkResult>> = _benchmarkResults.asStateFlow()

    private val _isBenchmarking = MutableStateFlow(false)
    val isBenchmarking: StateFlow<Boolean> = _isBenchmarking.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckUiState>(UpdateCheckUiState.Idle)
    val updateCheckState: StateFlow<UpdateCheckUiState> = _updateCheckState.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    init {
        LocaleManager.init(app)
        ErrorLogManager.init(app)
        ShizukuBridge.init(app)
        if (!liveStatus.value.isRunning) {
            PulseForegroundService.refreshLocale(app)
        }
        viewModelScope.launch {
            UpdateDownloadService.installFeedback.collect { msg ->
                emitMessage(msg)
            }
        }
    }

    private fun loc(): Context = LocaleManager.localizedContext(app)

    private fun locString(@StringRes resId: Int, vararg args: Any): String {
        val ctx = loc()
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    // --- Error Log Management ---

    fun copyErrorLogsToClipboard() {
        val text = ErrorLogManager.formatAllForShare(app)
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NetPulse AI Error Logs", text))
        emitMessage(locString(R.string.msg_error_logs_copied))
    }

    fun clearErrorLogs() {
        ErrorLogManager.clearLogs()
        emitMessage(locString(R.string.msg_error_logs_cleared))
    }

    // --- System Permission Checks & Shortcuts ---

    fun refreshPermissions() {
        ShizukuBridge.refreshStatus()
        _permissionState.value = readPermissionHealthState()
        _privateDnsState.value = privateDnsManager.readCurrentState()
        _systemTweaksState.value = systemSettingsManager.readSnapshot()
    }

    private fun readPermissionHealthState(): PermissionHealthState {
        return PermissionHealthState(
            notificationsGranted = areNotificationsAllowed(),
            batteryUnrestricted = isIgnoringBatteryOptimizations(),
            installPackagesGranted = canInstallPackages(),
            writeSecureSettingsGranted = privateDnsManager.hasWriteSecureSettingsPermission(),
            privateDnsSupported = privateDnsManager.isSupported()
        )
    }

    fun areNotificationsAllowed(): Boolean {
        val systemEnabled = runCatching {
            NotificationManagerCompat.from(app).areNotificationsEnabled()
        }.getOrDefault(true)

        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return systemEnabled && runtimeGranted
    }

    fun createNotificationSettingsIntent(): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
        }
    }

    fun createAppInfoSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${app.packageName}")
        )
    }

    // --- Shizuku Integration & 1-Tap Auto-Grant (UID 2000) ---

    fun requestShizukuPermission() {
        val st = ShizukuBridge.refreshStatus()
        when {
            !st.binderAlive -> emitMessage(locString(R.string.msg_shizuku_not_running))
            st.preV11 -> emitMessage(locString(R.string.msg_shizuku_outdated))
            st.permissionGranted -> {
                ShizukuBridge.requestPermission()
                emitMessage(locString(R.string.msg_shizuku_already_granted))
            }
            else -> {
                val ok = ShizukuBridge.requestPermission()
                if (ok) {
                    emitMessage(locString(R.string.msg_shizuku_perm_requested))
                } else {
                    emitMessage(locString(R.string.msg_shizuku_not_running))
                }
            }
        }
    }

    fun autoGrantPermissionsViaShizuku() {
        if (_isShizukuBusy.value) return
        val st = ShizukuBridge.refreshStatus()
        if (!st.binderAlive) {
            emitMessage(locString(R.string.msg_shizuku_not_running))
            return
        }
        if (st.preV11) {
            emitMessage(locString(R.string.msg_shizuku_outdated))
            return
        }
        if (!st.permissionGranted) {
            ShizukuBridge.requestPermission()
            emitMessage(locString(R.string.msg_shizuku_perm_requested))
            return
        }

        viewModelScope.launch {
            _isShizukuBusy.value = true
            try {
                val report = ShizukuBridge.grantAllRecommendedPermissions(app)
                refreshPermissions()
                if (liveStatus.value.isRunning) {
                    PulseForegroundService.triggerImmediateCycle(app)
                }
                when {
                    report.allSucceeded -> emitMessage(locString(R.string.msg_shizuku_grant_all_ok))
                    report.writeSecureSettingsGranted || report.batteryWhitelistGranted -> {
                        val onLabel = locString(R.string.wss_val_on)
                        val offLabel = locString(R.string.wss_val_off)
                        emitMessage(
                            locString(
                                R.string.msg_shizuku_grant_partial,
                                if (report.writeSecureSettingsGranted) onLabel else offLabel,
                                if (report.batteryWhitelistGranted) onLabel else offLabel
                            )
                        )
                    }
                    else -> emitMessage(locString(R.string.msg_shizuku_grant_failed))
                }
            } finally {
                _isShizukuBusy.value = false
            }
        }
    }

    fun setShizukuZombieRecoveryEnabled(enabled: Boolean) {
        if (enabled && !ShizukuBridge.isReady()) {
            emitMessage(locString(R.string.msg_shizuku_required_feature))
            return
        }
        viewModelScope.launch {
            prefsRepo.setShizukuZombieRecoveryEnabled(enabled)
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setShizukuRecoveryCooldownSec(seconds: Int) {
        viewModelScope.launch {
            prefsRepo.setShizukuRecoveryCooldownSec(seconds)
        }
    }

    fun setShizukuSilentInstallEnabled(enabled: Boolean) {
        if (enabled && !ShizukuBridge.isReady()) {
            emitMessage(locString(R.string.msg_shizuku_required_feature))
            return
        }
        viewModelScope.launch {
            prefsRepo.setShizukuSilentInstallEnabled(enabled)
        }
    }

    fun setShizukuSignalTelemetryEnabled(enabled: Boolean) {
        if (enabled && !ShizukuBridge.isReady()) {
            emitMessage(locString(R.string.msg_shizuku_required_feature))
            return
        }
        viewModelScope.launch {
            prefsRepo.setShizukuSignalTelemetryEnabled(enabled)
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setShizukuDataSaverOnSleepEnabled(enabled: Boolean) {
        if (enabled && !ShizukuBridge.isReady()) {
            emitMessage(locString(R.string.msg_shizuku_required_feature))
            return
        }
        viewModelScope.launch {
            prefsRepo.setShizukuDataSaverOnSleepEnabled(enabled)
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun testRadioRecoveryNow() {
        if (_isShizukuBusy.value) return
        if (!ShizukuBridge.isReady()) {
            emitMessage(locString(R.string.msg_shizuku_required_feature))
            return
        }
        viewModelScope.launch {
            _isShizukuBusy.value = true
            try {
                val activeKind = liveStatus.value.networkKind
                val res = when (activeKind) {
                    NetworkKind.WIFI -> ShizukuBridge.recoverWifi()
                    NetworkKind.MOBILE -> ShizukuBridge.recoverMobileData()
                    else -> {
                        emitMessage(locString(R.string.msg_shizuku_radio_no_net))
                        return@launch
                    }
                }
                if (res.isSuccess) {
                    emitMessage(locString(R.string.msg_shizuku_radio_reset_ok))
                    PulseForegroundService.triggerImmediateCycle(app)
                } else {
                    emitMessage(
                        locString(
                            R.string.msg_shizuku_radio_reset_fail,
                            res.output.ifBlank { "Exit ${res.exitCode}" }
                        )
                    )
                }
            } finally {
                _isShizukuBusy.value = false
            }
        }
    }

    // --- Extended WRITE_SECURE_SETTINGS Controls (Persistent Across Reboots) ---

    fun setWssManageMobileDataAlwaysOn(enabled: Boolean) {
        if (enabled && !systemSettingsManager.hasPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_wss_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setWssManageMobileDataAlwaysOn(enabled)
            if (!enabled && systemSettingsManager.hasPermission()) {
                systemSettingsManager.setMobileDataAlwaysOnManaged(true, prefsRepo)
            }
            _systemTweaksState.value = systemSettingsManager.readSnapshot()
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setWssManageWifiScanAlways(enabled: Boolean) {
        if (enabled && !systemSettingsManager.hasPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_wss_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setWssManageWifiScanAlways(enabled)
            if (!enabled && systemSettingsManager.hasPermission()) {
                systemSettingsManager.setWifiScanAlwaysManaged(true, prefsRepo)
            }
            _systemTweaksState.value = systemSettingsManager.readSnapshot()
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setWssThermalBatterySaverEnabled(enabled: Boolean) {
        if (enabled && !systemSettingsManager.hasPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_wss_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setWssThermalBatterySaverEnabled(enabled)
            if (!enabled && systemSettingsManager.hasPermission()) {
                systemSettingsManager.applyThermalOrBatteryLowPower(
                    shouldEnable = false,
                    isCharging = false,
                    prefsRepo = prefsRepo
                )
            }
            _systemTweaksState.value = systemSettingsManager.readSnapshot()
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun restoreAllSystemTweaks() {
        if (!systemSettingsManager.hasPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_wss_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setWssManageMobileDataAlwaysOn(false)
            prefsRepo.setWssManageWifiScanAlways(false)
            prefsRepo.setWssThermalBatterySaverEnabled(false)
            val ok = systemSettingsManager.restoreAllManagedSettings(prefsRepo)
            _systemTweaksState.value = systemSettingsManager.readSnapshot()
            PulseForegroundService.triggerImmediateCycle(app)
            emitMessage(
                locString(if (ok) R.string.msg_wss_restored_ok else R.string.msg_wss_restored_fail)
            )
        }
    }

    // --- Optional System Private DNS Control (WRITE_SECURE_SETTINGS) ---

    fun getPrivateDnsAdbCommand(): String = privateDnsManager.getAdbGrantCommand()

    fun copyPrivateDnsAdbCommand() {
        val cmd = privateDnsManager.getAdbGrantCommand()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NetPulse AI ADB Command", cmd))
        emitMessage(locString(R.string.msg_adb_cmd_copied))
    }

    fun setAutoPrivateDnsEnabled(enabled: Boolean) {
        if (!privateDnsManager.isSupported()) {
            emitMessage(locString(R.string.msg_pdns_unsupported))
            return
        }
        if (enabled && !privateDnsManager.hasWriteSecureSettingsPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_pdns_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setAutoPrivateDnsEnabled(enabled)
            if (enabled) {
                if (liveStatus.value.isRunning) {
                    PulseForegroundService.triggerPrivateDnsSync(app)
                    emitMessage(locString(R.string.msg_pdns_enabled_syncing))
                } else {
                    performDirectPrivateDnsSync(showAppliedToast = true)
                }
            } else {
                _privateDnsState.value = privateDnsManager.readCurrentState()
                emitMessage(locString(R.string.msg_pdns_disabled))
            }
        }
    }

    fun setWifiDotFallbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setWifiDotFallbackEnabled(enabled)
            if (settings.value.autoPrivateDnsEnabled && liveStatus.value.isRunning) {
                PulseForegroundService.triggerPrivateDnsSync(app)
            }
        }
    }

    fun setPrivateDnsCooldownSec(seconds: Int) {
        viewModelScope.launch {
            prefsRepo.setPrivateDnsCooldownSec(seconds)
        }
    }

    fun saveCustomDotHostname(rawHostname: String): Boolean {
        val trimmed = rawHostname.trim().lowercase()
        if (trimmed.isNotEmpty() && !DnsPresets.isValidDotHostname(trimmed)) {
            emitMessage(locString(R.string.msg_invalid_dot_hostname))
            return false
        }
        viewModelScope.launch {
            prefsRepo.setCustomDotHostname(trimmed)
            if (trimmed.isEmpty()) {
                emitMessage(locString(R.string.msg_custom_dot_cleared))
            } else {
                emitMessage(locString(R.string.msg_custom_dot_saved, trimmed))
            }
            if (settings.value.autoPrivateDnsEnabled && privateDnsManager.hasWriteSecureSettingsPermission()) {
                if (liveStatus.value.isRunning) {
                    PulseForegroundService.triggerPrivateDnsSync(app)
                } else {
                    performDirectPrivateDnsSync(showAppliedToast = false)
                }
            }
        }
        return true
    }

    fun syncPrivateDnsNow() {
        if (_isSyncingPrivateDns.value) return
        if (!privateDnsManager.isSupported()) {
            emitMessage(locString(R.string.msg_pdns_unsupported))
            return
        }
        if (!privateDnsManager.hasWriteSecureSettingsPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_pdns_perm_required))
            return
        }
        viewModelScope.launch {
            if (liveStatus.value.isRunning && settings.value.autoPrivateDnsEnabled) {
                _isSyncingPrivateDns.value = true
                try {
                    PulseForegroundService.triggerPrivateDnsSync(app)
                    emitMessage(locString(R.string.msg_pdns_sync_triggered))
                    delay(1_200L)
                    _privateDnsState.value = privateDnsManager.readCurrentState()
                } finally {
                    _isSyncingPrivateDns.value = false
                }
            } else {
                performDirectPrivateDnsSync(showAppliedToast = true)
            }
        }
    }

    private suspend fun performDirectPrivateDnsSync(showAppliedToast: Boolean) {
        if (_isSyncingPrivateDns.value) return
        _isSyncingPrivateDns.value = true
        try {
            val cfg = prefsRepo.getCurrentSettings()
            val preferredIp = liveStatus.value.activeTargetIp.takeIf { it != "-" }
            val candidates = DnsPresets.resolveDotCandidates(
                selectedId = cfg.selectedDnsId,
                customDotHostname = cfg.customDotHostname,
                preferredIp = preferredIp
            )
            val reachable = privateDnsManager.findFirstReachableHost(candidates)
            if (reachable != null) {
                val res = privateDnsManager.applyHostname(
                    hostname = reachable.hostname,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.SYNCED_HOST
                )
                _privateDnsState.value = privateDnsManager.readCurrentState()
                if (showAppliedToast) {
                    if (res.success) {
                        emitMessage(locString(R.string.msg_pdns_applied, res.appliedHost, reachable.latencyMs))
                    } else {
                        emitMessage(
                            locString(
                                R.string.msg_pdns_apply_failed,
                                res.errorMessage ?: locString(R.string.err_unknown)
                            )
                        )
                    }
                }
            } else {
                _privateDnsState.value = privateDnsManager.readCurrentState()
                if (showAppliedToast) {
                    emitMessage(locString(R.string.msg_pdns_probe_failed))
                }
            }
        } finally {
            _isSyncingPrivateDns.value = false
        }
    }

    fun restoreOriginalPrivateDns() {
        if (!privateDnsManager.isSupported()) {
            emitMessage(locString(R.string.msg_pdns_unsupported))
            return
        }
        if (!privateDnsManager.hasWriteSecureSettingsPermission()) {
            refreshPermissions()
            emitMessage(locString(R.string.msg_pdns_perm_required))
            return
        }
        viewModelScope.launch {
            prefsRepo.setAutoPrivateDnsEnabled(false)
            val res = privateDnsManager.restoreOriginalDns(prefsRepo)
            _privateDnsState.value = privateDnsManager.readCurrentState()
            if (liveStatus.value.isRunning) {
                PulseForegroundService.triggerImmediateCycle(app)
            }
            if (res.success) {
                val modeDesc = if (res.appliedMode == PrivateDnsManager.MODE_HOSTNAME && res.appliedHost.isNotBlank()) {
                    res.appliedHost
                } else {
                    res.appliedMode
                }
                emitMessage(locString(R.string.msg_pdns_restored, modeDesc))
            } else {
                emitMessage(
                    locString(
                        R.string.msg_pdns_restore_failed,
                        res.errorMessage ?: locString(R.string.err_unknown)
                    )
                )
            }
        }
    }

    // --- Ping Engine Control ---

    fun toggleEngine() {
        if (liveStatus.value.isRunning) {
            stopEngine()
        } else {
            startEngine()
        }
    }

    fun startEngine() {
        runCatching {
            PulseForegroundService.start(app)
            emitMessage(locString(R.string.msg_engine_started))
        }.onFailure { err ->
            ErrorLogManager.log(
                ErrorCategory.SERVICE,
                "NetPulseViewModel.startEngine",
                err.localizedMessage ?: locString(R.string.msg_engine_start_failed_log),
                err
            )
            emitMessage(
                locString(
                    R.string.msg_engine_start_failed,
                    err.localizedMessage ?: locString(R.string.msg_check_system_permissions)
                )
            )
        }
    }

    fun stopEngine() {
        PulseForegroundService.stop(app)
        viewModelScope.launch { prefsRepo.setServiceEnabled(false) }
        emitMessage(locString(R.string.msg_engine_stopped))
    }

    fun pingNow() {
        if (liveStatus.value.isRunning) {
            PulseForegroundService.triggerImmediateCycle(app)
            emitMessage(locString(R.string.msg_ping_sending))
        } else {
            viewModelScope.launch {
                val cfg = settings.value
                val ips = DnsPresets.resolveTargetIps(cfg.selectedDnsId, cfg.customDnsIp)
                val res = pinger.pingWithFailover(ips, cfg.pingProtocol)
                if (res.success) {
                    emitMessage(locString(R.string.msg_ping_result, res.targetIp, res.latencyMs))
                } else {
                    val timeoutText = res.errorMessage ?: locString(R.string.dns_timeout)
                    ErrorLogManager.logDetails(
                        ErrorCategory.NETWORK,
                        "NetPulseViewModel.pingNow",
                        locString(R.string.msg_ping_manual_failed_log, res.targetIp),
                        timeoutText
                    )
                    emitMessage(locString(R.string.msg_ping_failed, timeoutText))
                }
            }
        }
    }

    // --- AI Patterns Tab ---

    fun selectMilestone(milestone: LearningMilestone) {
        _selectedMilestone.value = milestone
    }

    // --- User Settings ---

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch {
            prefsRepo.setAppLanguage(language)
            app.refreshNotificationChannels()
            PulseForegroundService.refreshLocale(app)
            emitMessage(locString(R.string.msg_language_updated))
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoStartOnBoot(enabled) }
    }

    fun setAiAdaptiveEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAiAdaptiveEnabled(enabled)
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setSelectedDns(dnsId: String) {
        viewModelScope.launch {
            prefsRepo.setSelectedDns(dnsId)
            if (settings.value.autoPrivateDnsEnabled && liveStatus.value.isRunning) {
                PulseForegroundService.triggerPrivateDnsSync(app)
            } else {
                PulseForegroundService.triggerImmediateCycle(app)
            }
            val display = DnsPresets.displayNameFor(app, dnsId, settings.value.customDnsIp)
            emitMessage(locString(R.string.msg_dns_updated, display))
        }
    }

    fun saveCustomDnsIp(rawIp: String): Boolean {
        val trimmed = rawIp.trim()
        if (!DnsPresets.isValidIpv4(trimmed)) {
            emitMessage(locString(R.string.msg_invalid_ipv4))
            return false
        }
        viewModelScope.launch {
            prefsRepo.setCustomDnsIp(trimmed)
            PulseForegroundService.triggerImmediateCycle(app)
            emitMessage(locString(R.string.msg_custom_dns_saved, trimmed))
        }
        return true
    }

    fun setPingProtocol(protocol: PingProtocol) {
        viewModelScope.launch {
            prefsRepo.setPingProtocol(protocol)
            PulseForegroundService.triggerImmediateCycle(app)
        }
    }

    fun setMaxTempCelsius(tempC: Float) {
        viewModelScope.launch { prefsRepo.setMaxTempCelsius(tempC) }
    }

    fun setMinBatteryPercent(percent: Int) {
        viewModelScope.launch { prefsRepo.setMinBatteryPercent(percent) }
    }

    fun setIntervals(peakSec: Int, normalSec: Int, wifiSec: Int) {
        viewModelScope.launch { prefsRepo.setIntervals(peakSec, normalSec, wifiSec) }
    }

    fun runDnsBenchmark() {
        if (_isBenchmarking.value) return
        viewModelScope.launch {
            _isBenchmarking.value = true
            try {
                val results = pinger.benchmarkAllDns(settings.value.pingProtocol)
                _benchmarkResults.value = results
                val fastest = results.firstOrNull { it.reachable }
                if (fastest != null) {
                    emitMessage(locString(R.string.msg_dns_fastest, fastest.preset.name, fastest.latencyMs))
                } else {
                    ErrorLogManager.logDetails(
                        ErrorCategory.NETWORK,
                        "NetPulseViewModel.runDnsBenchmark",
                        locString(R.string.msg_dns_all_unreachable_log)
                    )
                    emitMessage(locString(R.string.msg_dns_all_unreachable))
                }
            } catch (e: Exception) {
                ErrorLogManager.log(
                    ErrorCategory.NETWORK,
                    "NetPulseViewModel.runDnsBenchmark",
                    e.localizedMessage ?: locString(R.string.msg_dns_benchmark_err_log),
                    e
                )
                emitMessage(
                    locString(
                        R.string.msg_dns_benchmark_err,
                        e.localizedMessage ?: locString(R.string.msg_please_try_again)
                    )
                )
            } finally {
                _isBenchmarking.value = false
            }
        }
    }

    // --- Export & Import AI Report (Two-Way Gemini Tuning Loop) ---

    fun copyDiagnosticReportToClipboard() {
        viewModelScope.launch {
            val json = generateDiagnosticJson()
            val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("NetPulse AI Report", json))
            emitMessage(locString(R.string.msg_report_copied))
        }
    }

    fun shareDiagnosticReportFile(onShareIntentReady: (Intent) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val json = generateDiagnosticJson()
                val file = withContext(Dispatchers.IO) {
                    DiagnosticJsonHelper.saveDiagnosticReportToCache(app, json)
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "NetPulse AI Diagnostic Report v${BuildConfig.VERSION_NAME}")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                onShareIntentReady(
                    Intent.createChooser(shareIntent, locString(R.string.chooser_share_report))
                )
            }.onFailure { err ->
                ErrorLogManager.log(
                    ErrorCategory.JSON,
                    "NetPulseViewModel.shareDiagnosticReportFile",
                    err.localizedMessage ?: locString(R.string.msg_share_report_err_log),
                    err
                )
                emitMessage(
                    locString(
                        R.string.msg_share_report_err,
                        err.localizedMessage ?: locString(R.string.msg_storage_error)
                    )
                )
            }
        }
    }

    fun importTunedProfileJson(rawJson: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val parsed = DiagnosticJsonHelper.parseImportedProfile(rawJson, app)
            parsed.fold(
                onSuccess = { profile ->
                    prefsRepo.applyImportedProfile(profile)
                    if (profile.bucketOverrides.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            profile.bucketOverrides.forEach { ov ->
                                val existing = dao.getPattern(ov.dayType, ov.bucketIndex)
                                    ?: UsagePatternEntity(
                                        id = UsagePatternEntity.createId(ov.dayType, ov.bucketIndex),
                                        dayType = ov.dayType,
                                        bucketIndex = ov.bucketIndex
                                    )
                                dao.upsertPattern(
                                    existing.copy(
                                        activityScore = ov.activityScore,
                                        sampleCount = existing.sampleCount.coerceAtLeast(3),
                                        lastUpdatedMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                    PulseForegroundService.triggerImmediateCycle(app)
                    val label = profile.profileName ?: locString(R.string.default_custom_ai_profile)
                    emitMessage(locString(R.string.msg_import_success, label))
                    onSuccess()
                },
                onFailure = { err ->
                    ErrorLogManager.log(
                        ErrorCategory.JSON,
                        "NetPulseViewModel.importTunedProfileJson",
                        err.localizedMessage ?: locString(R.string.msg_import_failed_log),
                        err
                    )
                    emitMessage(
                        locString(
                            R.string.msg_import_failed,
                            err.localizedMessage ?: locString(R.string.msg_invalid_format)
                        )
                    )
                }
            )
        }
    }

    fun resetAiMemory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.clearPatterns()
                dao.clearLogs()
                dao.clearSnapshots()
                prefsRepo.resetLearningStartTime()
            }
            emitMessage(locString(R.string.msg_ai_memory_reset))
        }
    }

    private suspend fun generateDiagnosticJson(): String = withContext(Dispatchers.IO) {
        val cfg = prefsRepo.getCurrentSettings()
        val patterns = dao.getAllPatternsSync()
        val since24h = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
        val logs24h = dao.getLogsSince(since24h)
        val traffic = dao.getTrafficHistorySync(30)
        val snaps = dao.getSnapshotsSync(35)
        DiagnosticJsonHelper.buildDiagnosticReportJson(
            settings = cfg,
            patterns = patterns,
            recentLogs24h = logs24h,
            trafficHistory = traffic,
            snapshots = snaps,
            recentErrors = ErrorLogManager.getLogs().take(20)
        )
    }

    // --- Manual App Update & APK Installer (Shizuku Silent + PackageInstaller.Session Fallback) ---

    fun checkForAppUpdate() {
        viewModelScope.launch {
            _updateCheckState.value = UpdateCheckUiState.Checking
            when (val res = updateManager.checkForUpdate()) {
                is UpdateCheckResult.Available -> {
                    _updateCheckState.value = UpdateCheckUiState.UpdateAvailable(res.info)
                    emitMessage(locString(R.string.msg_update_available, res.info.versionName))
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateCheckState.value = UpdateCheckUiState.UpToDate(res.currentVersion, res.currentCode)
                    emitMessage(locString(R.string.msg_update_up_to_date, res.currentVersion))
                }
                is UpdateCheckResult.Error -> {
                    _updateCheckState.value = UpdateCheckUiState.Error(res.message)
                    emitMessage(res.message)
                }
            }
        }
    }

    fun startUpdateDownload(info: UpdateInfo) {
        runCatching {
            UpdateDownloadService.startDownload(app, info)
            emitMessage(locString(R.string.msg_update_dl_started))
        }.onFailure { err ->
            ErrorLogManager.log(
                ErrorCategory.UPDATE,
                "NetPulseViewModel.startUpdateDownload",
                err.localizedMessage ?: locString(R.string.msg_update_dl_start_err_log),
                err
            )
            emitMessage(
                locString(
                    R.string.msg_update_dl_start_err,
                    err.localizedMessage ?: locString(R.string.msg_service_error)
                )
            )
        }
    }

    fun canInstallPackages(): Boolean = updateManager.canRequestPackageInstalls()

    fun getUnknownSourcesSettingsIntent(): Intent = updateManager.createUnknownSourcesSettingsIntent()

    fun installVerifiedApk(
        apkFile: File,
        versionName: String = "",
        verifiedSizeBytes: Long = apkFile.length()
    ) {
        if (downloadState.value is UpdateDownloadState.Installing) {
            return
        }
        if (!apkFile.exists()) {
            ErrorLogManager.logDetails(
                ErrorCategory.UPDATE,
                "NetPulseViewModel.installVerifiedApk",
                locString(R.string.msg_apk_not_found_log),
                apkFile.absolutePath
            )
            emitMessage(locString(R.string.msg_apk_not_found))
            UpdateDownloadService.resetState()
            return
        }

        val resolvedVersion = versionName.ifBlank { BuildConfig.VERSION_NAME }
        val resolvedSize = if (verifiedSizeBytes > 0L) verifiedSizeBytes else apkFile.length()
        val useShizukuSilent = settings.value.shizukuSilentInstallEnabled && ShizukuBridge.isReady()

        if (!useShizukuSilent && !updateManager.canRequestPackageInstalls()) {
            emitMessage(locString(R.string.msg_allow_unknown_sources))
            runCatching { app.startActivity(updateManager.createUnknownSourcesSettingsIntent()) }
            return
        }

        viewModelScope.launch {
            UpdateDownloadService.markInstalling(apkFile, resolvedVersion, resolvedSize)
            emitMessage(
                if (useShizukuSilent) {
                    locString(R.string.msg_shizuku_silent_installing, resolvedVersion)
                } else {
                    locString(R.string.msg_install_preparing)
                }
            )

            // Pause engine cleanly (preserving isServiceEnabled) so OS doesn't hang killing the live service
            val wasRunning = liveStatus.value.isRunning
            if (wasRunning) {
                PulseForegroundService.pauseForUpdate(app)
                delay(350L)
            }

            if (useShizukuSilent) {
                val silentResult = updateManager.installApkViaShizuku(apkFile)
                if (silentResult.isSuccess) {
                    UpdateDownloadService.clearAfterSuccess()
                    return@launch
                }
                // Fall back to standard PackageInstaller.Session if silent install fails
                if (!updateManager.canRequestPackageInstalls()) {
                    UpdateDownloadService.restoreReadyToInstall(apkFile, resolvedVersion, resolvedSize)
                    emitMessage(locString(R.string.msg_allow_unknown_sources))
                    runCatching { app.startActivity(updateManager.createUnknownSourcesSettingsIntent()) }
                    if (wasRunning) {
                        runCatching { PulseForegroundService.start(app) }
                    }
                    return@launch
                }
            }

            val sessionResult = updateManager.installApkViaSession(apkFile, resolvedVersion)
            if (sessionResult.isFailure) {
                val fallbackOk = updateManager.launchApkInstaller(apkFile)
                UpdateDownloadService.restoreReadyToInstall(apkFile, resolvedVersion, resolvedSize)
                if (!fallbackOk) {
                    emitMessage(locString(R.string.msg_open_installer_failed))
                    if (wasRunning) {
                        runCatching { PulseForegroundService.start(app) }
                    }
                }
            }
        }
    }

    fun reopenInstallerFromStuckState(apkFile: File, versionName: String, verifiedSizeBytes: Long) {
        UpdateDownloadService.restoreReadyToInstall(apkFile, versionName, verifiedSizeBytes)
        installVerifiedApk(apkFile, versionName, verifiedSizeBytes)
    }

    fun clearDownloadState() {
        UpdateDownloadService.resetState()
    }

    // --- Battery Optimization Exemption Check ---

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(app.packageName)
    }

    fun createBatteryOptimizationIntent(): Intent {
        return Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${app.packageName}")
        )
    }

    private fun emitMessage(msg: String) {
        _uiMessages.tryEmit(msg)
    }
}
