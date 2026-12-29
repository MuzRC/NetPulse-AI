package com.muzrc.netpulseai.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.muzrc.netpulseai.MainActivity
import com.muzrc.netpulseai.NetPulseApp
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.ai.AdaptiveAiEngine
import com.muzrc.netpulseai.ai.EngineState
import com.muzrc.netpulseai.ai.NetworkKind
import com.muzrc.netpulseai.ai.SensorMonitor
import com.muzrc.netpulseai.ai.SensorSnapshot
import com.muzrc.netpulseai.data.AppDatabase
import com.muzrc.netpulseai.data.DailyTrafficEntity
import com.muzrc.netpulseai.data.DnsPresets
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.NetPulseSettings
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.network.LightweightPinger
import com.muzrc.netpulseai.network.PrivateDnsEvent
import com.muzrc.netpulseai.network.PrivateDnsManager
import com.muzrc.netpulseai.network.PrivateDnsSnapshot
import com.muzrc.netpulseai.network.SystemSettingsManager
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.shizuku.SignalTelemetry
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PulseLiveStatus(
    val isRunning: Boolean = false,
    val engineState: EngineState = EngineState.STOPPED,
    val lastLatencyMs: Int = -1,
    val lastPingSuccess: Boolean = false,
    val activeTargetIp: String = "-",
    val dnsDisplayName: String = "Auto Multi-DNS Failover",
    val networkKind: NetworkKind = NetworkKind.NONE,
    val signalLevel: Int = -1,
    val batteryTempC: Float = 0f,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val nextIntervalSec: Int = 0,
    val currentBucketScore: Float = 0f,
    val decisionReason: String = "Tap Start to activate NetPulse AI engine.",
    val sessionPingCount: Int = 0,
    val sessionAppBytes: Long = 0L,
    val sessionZombieRecoveries: Int = 0,
    val lastUpdatedMillis: Long = 0L,
    // Private DNS live status (optional WRITE_SECURE_SETTINGS mode)
    val privateDnsSupported: Boolean = false,
    val privateDnsPermGranted: Boolean = false,
    val privateDnsMode: String = "",
    val privateDnsHost: String = "",
    val privateDnsWifiFallbackActive: Boolean = false,
    val privateDnsEvent: PrivateDnsEvent = PrivateDnsEvent.IDLE,
    val lastPrivateDnsSwitchMillis: Long = 0L,
    // Shizuku & Extended WRITE_SECURE_SETTINGS live telemetry (Fasa 3A)
    val shizukuAvailable: Boolean = false,
    val shizukuPermGranted: Boolean = false,
    val shizukuServiceBound: Boolean = false,
    val signalDbm: Int = Int.MIN_VALUE,
    val networkTechLabel: String = "",
    val wifiLinkSpeedMbps: Int = -1,
    val sessionRadioRecoveries: Int = 0,
    val systemPowerTweakActive: Boolean = false,
    val dataSaverAppliedByApp: Boolean = false
)

class PulseForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)

    private lateinit var aiEngine: AdaptiveAiEngine
    private lateinit var pinger: LightweightPinger
    private lateinit var privateDnsManager: PrivateDnsManager
    private lateinit var systemSettingsManager: SystemSettingsManager
    private lateinit var sensorMonitor: SensorMonitor
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var db: AppDatabase
    private lateinit var notificationManager: NotificationManager
    private lateinit var connectivityManager: ConnectivityManager

    private var loopJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var receiverRegistered = false

    private var consecutiveTimeouts = 0
    private var sessionPingCount = 0
    private var sessionAppBytes = 0L
    private var sessionZombieRecoveries = 0
    private var sessionRadioRecoveries = 0

    // State & accuracy trackers (thermal hysteresis, true incident counting, cycle-normalized learning)
    private var previousEngineState: EngineState = EngineState.STOPPED
    private var lastCycleElapsedSec: Int = 30
    private var quietScreenOffStreak: Int = 0

    // Private DNS runtime trackers (anti-flap cooldown & Wi-Fi port 853 fallback state)
    @Volatile
    private var forcePrivateDnsSync = false
    private var lastNetworkKind: NetworkKind = NetworkKind.NONE
    private var lastSelectedDnsId: String = ""
    private var lastCustomDotHost: String = ""
    private var lastAutoPrivateDnsEnabled: Boolean = false
    private var lastWifiDotFallbackEnabled: Boolean = true
    private var lastPrivateDnsSwitchMillis: Long = 0L
    private var lastFallbackToggleMillis: Long = 0L
    private var lastWifiFallbackRecheckMillis: Long = 0L
    private var lastCaptivePortalFlag: Boolean = false
    private var isWifiDotFallbackActive: Boolean = false
    private var hostBeforeWifiFallback: String = ""
    private var lastPrivateDnsEvent: PrivateDnsEvent = PrivateDnsEvent.IDLE

    // Shizuku & Extended WRITE_SECURE_SETTINGS runtime trackers
    private var lastRadioRecoveryMillis: Long = 0L
    private var lastTelemetryFetchMillis: Long = 0L
    private var cachedTelemetry: SignalTelemetry? = null
    private var lastTelemetryNetworkKind: NetworkKind = NetworkKind.NONE
    private var appAppliedDataSaver: Boolean = false
    private var origDataSaverState: Boolean? = null
    private var systemPowerTweakActive: Boolean = false

    // Snapshot time buffer (saves I/O by batching daily snapshot flushes)
    private var pendingActiveSec = 0
    private var pendingSleepSec = 0
    private var pendingThermalPauses = 0
    private var pendingZombieCount = 0
    private var pendingMaxTempC = 0f
    private var lastSnapshotFlushMillis = 0L
    private var currentTrackedDateKey = ""

    private val screenAndDozeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_SCREEN_OFF,
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> {
                    wakeChannel.trySend(Unit)
                }
            }
        }
    }

    private fun loc(): Context = LocaleManager.localizedContext(this)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleManager.wrapContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        LocaleManager.init(this)
        ErrorLogManager.init(this)
        ShizukuBridge.init(applicationContext)
        val app = application as NetPulseApp
        db = app.database
        prefsRepo = app.preferencesRepository
        systemSettingsManager = app.systemSettingsManager
        aiEngine = AdaptiveAiEngine(applicationContext)
        pinger = LightweightPinger(applicationContext)
        privateDnsManager = PrivateDnsManager(applicationContext)
        sensorMonitor = SensorMonitor(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        registerSystemObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    prefsRepo.setServiceEnabled(false)
                    restoreTransientPowerTweaksOnStop()
                }
                stopEngineAndSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_UPDATE -> {
                stopEngineAndSelf()
                return START_NOT_STICKY
            }
            ACTION_SYNC_PRIVATE_DNS -> {
                forcePrivateDnsSync = true
                lastPrivateDnsSwitchMillis = 0L
                return if (loopJob?.isActive == true) {
                    wakeChannel.trySend(Unit)
                    START_STICKY
                } else {
                    START_NOT_STICKY
                }
            }
            ACTION_PING_NOW -> {
                wakeChannel.trySend(Unit)
            }
            ACTION_REFRESH_LOCALE -> {
                notificationManager.notify(NOTIFICATION_ID, buildNotification(_liveStatus.value))
                wakeChannel.trySend(Unit)
                return START_STICKY
            }
        }

        startForegroundSafely(buildNotification(_liveStatus.value))

        if (loopJob?.isActive != true) {
            sensorMonitor.resetTrafficBaseline()
            previousEngineState = EngineState.STOPPED
            lastCycleElapsedSec = 30
            quietScreenOffStreak = 0
            pendingMaxTempC = 0f
            lastNetworkKind = NetworkKind.NONE
            lastCaptivePortalFlag = false
            isWifiDotFallbackActive = false
            hostBeforeWifiFallback = ""
            forcePrivateDnsSync = true
            cachedTelemetry = null
            lastTelemetryFetchMillis = 0L
            serviceScope.launch {
                prefsRepo.ensureFirstLaunchRecorded()
                prefsRepo.setServiceEnabled(true)
            }
            startMainEngineLoop()
        }

        return START_STICKY
    }

    override fun onDestroy() {
        unregisterSystemObservers()
        loopJob?.cancel()
        val locCtx = loc()
        val flushDate = currentTrackedDateKey
        val shouldRestoreDataSaver = appAppliedDataSaver
        val savedOrigDataSaver = origDataSaverState
        appAppliedDataSaver = false
        origDataSaverState = null
        systemPowerTweakActive = false

        CoroutineScope(Dispatchers.IO).launch {
            if (shouldRestoreDataSaver && ShizukuBridge.isReady()) {
                runCatching { ShizukuBridge.setRestrictBackground(savedOrigDataSaver ?: false) }
            }
            runCatching {
                val cfg = prefsRepo.getCurrentSettings()
                if (cfg.appAppliedLowPower) {
                    systemSettingsManager.applyThermalOrBatteryLowPower(
                        shouldEnable = false,
                        isCharging = false,
                        prefsRepo = prefsRepo
                    )
                }
            }
            if (flushDate.isNotBlank() && (pendingActiveSec > 0 || pendingSleepSec > 0 || pendingMaxTempC > 0f)) {
                val activeMin = (pendingActiveSec / 60).coerceAtLeast(if (pendingActiveSec >= 30) 1 else 0)
                val sleepMin = (pendingSleepSec / 60).coerceAtLeast(if (pendingSleepSec >= 30) 1 else 0)
                val thermalInc = pendingThermalPauses
                val zombieInc = pendingZombieCount
                val maxTemp = pendingMaxTempC
                val lastInterval = _liveStatus.value.nextIntervalSec.coerceAtLeast(15)
                val flushErrFallback = locCtx.getString(R.string.err_flush_snapshot_destroy)
                runCatching {
                    flushSnapshotToDb(flushDate, activeMin, sleepMin, thermalInc, zombieInc, lastInterval, maxTemp)
                }.onFailure { err ->
                    ErrorLogManager.log(
                        ErrorCategory.SERVICE,
                        "PulseForegroundService.onDestroyFlush",
                        err.localizedMessage ?: flushErrFallback,
                        err
                    )
                }
            }
        }

        previousEngineState = EngineState.STOPPED
        val pdnsSnap = runCatching { privateDnsManager.readCurrentState() }.getOrNull()
        val shizukuSnap = ShizukuBridge.refreshStatus()
        _liveStatus.value = _liveStatus.value.copy(
            isRunning = false,
            engineState = EngineState.STOPPED,
            decisionReason = locCtx.getString(R.string.status_engine_stopped),
            privateDnsSupported = pdnsSnap?.isSupported ?: _liveStatus.value.privateDnsSupported,
            privateDnsPermGranted = pdnsSnap?.permissionGranted ?: _liveStatus.value.privateDnsPermGranted,
            privateDnsMode = pdnsSnap?.mode ?: _liveStatus.value.privateDnsMode,
            privateDnsHost = pdnsSnap?.specifier ?: _liveStatus.value.privateDnsHost,
            shizukuAvailable = shizukuSnap.binderAlive,
            shizukuPermGranted = shizukuSnap.permissionGranted,
            shizukuServiceBound = shizukuSnap.serviceBound,
            systemPowerTweakActive = false,
            dataSaverAppliedByApp = false
        )
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun restoreTransientPowerTweaksOnStop() {
        runCatching {
            val cfg = prefsRepo.getCurrentSettings()
            if (cfg.wssManageMobileDataAlwaysOn && systemSettingsManager.hasPermission()) {
                systemSettingsManager.setMobileDataAlwaysOnManaged(true, prefsRepo)
            }
            if (cfg.wssManageWifiScanAlways && systemSettingsManager.hasPermission()) {
                systemSettingsManager.setWifiScanAlwaysManaged(true, prefsRepo)
            }
            if (cfg.appAppliedLowPower && systemSettingsManager.hasPermission()) {
                systemSettingsManager.applyThermalOrBatteryLowPower(false, false, prefsRepo)
            }
        }
        if (appAppliedDataSaver && ShizukuBridge.isReady()) {
            runCatching { ShizukuBridge.setRestrictBackground(origDataSaverState ?: false) }
            appAppliedDataSaver = false
            origDataSaverState = null
        }
        systemPowerTweakActive = false
    }

    private fun startMainEngineLoop() {
        loopJob = serviceScope.launch {
            lastSnapshotFlushMillis = System.currentTimeMillis()

            while (isActive) {
                try {
                    val cycleStartMillis = System.currentTimeMillis()
                    val locCtx = loc()
                    val settings = prefsRepo.getCurrentSettings()
                    val shizukuStatus = ShizukuBridge.refreshStatus()

                    // First capture quick base snapshot to detect current network type before optional telemetry
                    val prelimSensor = sensorMonitor.captureSnapshot(shizukuTelemetry = null)
                    val telemetry = fetchThrottledSignalTelemetry(
                        settings = settings,
                        networkKind = prelimSensor.networkKind,
                        isScreenOn = prelimSensor.isScreenOn,
                        shizukuReady = shizukuStatus.isReady,
                        nowMillis = cycleStartMillis
                    )
                    val sensor = if (telemetry != null) {
                        prelimSensor.copy(
                            signalLevel = if (telemetry.signalLevel in 0..4) telemetry.signalLevel else prelimSensor.signalLevel,
                            signalDbm = if (telemetry.signalDbm != Int.MIN_VALUE) telemetry.signalDbm else prelimSensor.signalDbm,
                            networkTechLabel = telemetry.networkTechLabel.ifBlank { prelimSensor.networkTechLabel },
                            wifiLinkSpeedMbps = if (telemetry.wifiLinkSpeedMbps > 0) telemetry.wifiLinkSpeedMbps else prelimSensor.wifiLinkSpeedMbps
                        )
                    } else {
                        prelimSensor
                    }

                    val dao = db.appDao()

                    if (currentTrackedDateKey.isBlank()) {
                        currentTrackedDateKey = sensor.dateKey
                    } else if (currentTrackedDateKey != sensor.dateKey) {
                        flushPendingSnapshotIfNeeded(currentTrackedDateKey, force = true, latestIntervalSec = settings.peakIntervalSec)
                        currentTrackedDateKey = sensor.dateKey
                        pendingMaxTempC = 0f
                    }

                    if (sensor.batteryTempC > pendingMaxTempC) {
                        pendingMaxTempC = sensor.batteryTempC
                    }

                    val safeElapsed = lastCycleElapsedSec.coerceAtLeast(5)
                    val bytesPerSec = sensor.deltaTotalBytes / safeElapsed
                    val isQuietScreenOff = !sensor.isScreenOn && bytesPerSec < 256L
                    quietScreenOffStreak = if (isQuietScreenOff) {
                        (quietScreenOffStreak + 1).coerceAtMost(20)
                    } else {
                        0
                    }

                    val currentPattern = dao.getPattern(sensor.dayType, sensor.bucketIndex)
                    val nextBucket = (sensor.bucketIndex + 1) % 96
                    val nextPattern = dao.getPattern(sensor.dayType, nextBucket)

                    val wasThermalPaused = (previousEngineState == EngineState.THERMAL_PAUSE)
                    val decision = aiEngine.evaluateDecision(
                        sensor = sensor,
                        settings = settings,
                        currentPattern = currentPattern,
                        nextPattern = nextPattern,
                        consecutiveTimeouts = consecutiveTimeouts,
                        isCurrentlyThermalPaused = wasThermalPaused,
                        cycleElapsedSec = safeElapsed,
                        quietScreenOffStreak = quietScreenOffStreak
                    )

                    val prevConsecutiveTimeouts = consecutiveTimeouts
                    var pingLatency = _liveStatus.value.lastLatencyMs
                    var pingSuccess = _liveStatus.value.lastPingSuccess
                    var usedTargetIp = _liveStatus.value.activeTargetIp
                    var pingBytesRx = 0L
                    var pingBytesTx = 0L
                    var didPing = false

                    if (decision.shouldPingNow) {
                        val targetIps = DnsPresets.resolveTargetIps(settings.selectedDnsId, settings.customDnsIp)
                        val result = pinger.pingWithFailover(
                            targetIps = targetIps,
                            protocol = settings.pingProtocol
                        )
                        didPing = true
                        pingSuccess = result.success
                        pingLatency = if (result.success) result.latencyMs else -1
                        usedTargetIp = result.targetIp
                        pingBytesRx = result.bytesReceived
                        pingBytesTx = result.bytesSent

                        sessionPingCount++
                        sessionAppBytes += result.totalBytes

                        if (result.success) {
                            if (decision.isZombieTrigger) {
                                sessionZombieRecoveries++
                                pendingZombieCount++
                            }
                            consecutiveTimeouts = 0
                        } else {
                            consecutiveTimeouts++
                            if (consecutiveTimeouts == 2 || consecutiveTimeouts % 5 == 0) {
                                val netLabel = locCtx.getString(sensor.networkKind.labelRes)
                                val errDetail = result.errorMessage ?: locCtx.getString(R.string.dns_timeout)
                                ErrorLogManager.logDetails(
                                    category = ErrorCategory.NETWORK,
                                    source = "PulseForegroundService.ping",
                                    message = locCtx.getString(
                                        R.string.err_ping_failed_consecutive,
                                        result.targetIp,
                                        consecutiveTimeouts
                                    ),
                                    details = locCtx.getString(
                                        R.string.err_ping_details_fmt,
                                        netLabel,
                                        sensor.signalLevel,
                                        errDetail
                                    )
                                )
                            }
                        }

                        dao.insertLog(
                            PingLogEntity(
                                timestamp = sensor.timestampMillis,
                                targetIp = result.targetIp,
                                latencyMs = pingLatency,
                                success = result.success,
                                networkType = sensor.networkKind.name,
                                signalLevel = sensor.signalLevel,
                                batteryTempC = sensor.batteryTempC,
                                batteryLevel = sensor.batteryPercent,
                                isCharging = sensor.isCharging,
                                engineState = decision.state.name,
                                bytesUsedByPing = result.totalBytes
                            )
                        )
                    } else {
                        if (decision.state == EngineState.THERMAL_PAUSE && !wasThermalPaused) {
                            pendingThermalPauses++
                        }
                        if (decision.state == EngineState.NO_NETWORK) {
                            consecutiveTimeouts = 0
                        }
                    }

                    val nowAfterPing = System.currentTimeMillis()

                    // Optional Shizuku Real Radio Recovery when connection is truly stalled
                    evaluateShizukuRadioRecovery(
                        sensor = sensor,
                        settings = settings,
                        engineState = decision.state,
                        didPing = didPing,
                        pingSuccess = pingSuccess,
                        shizukuReady = shizukuStatus.isReady,
                        nowMillis = nowAfterPing
                    )

                    // Optional extended WRITE_SECURE_SETTINGS & Shizuku Data Saver power controls
                    evaluateExtendedSystemTweaks(
                        sensor = sensor,
                        settings = settings,
                        engineState = decision.state,
                        shizukuReady = shizukuStatus.isReady
                    )

                    // Evaluate optional system Private DNS auto-switch / Wi-Fi port 853 fallback
                    val privateDnsSnapshot = evaluatePrivateDnsController(
                        sensor = sensor,
                        settings = settings,
                        engineState = decision.state,
                        didPing = didPing,
                        pingSuccess = pingSuccess,
                        usedTargetIp = usedTargetIp,
                        prevConsecutiveTimeouts = prevConsecutiveTimeouts,
                        nowMillis = nowAfterPing
                    )

                    previousEngineState = decision.state

                    val updatedPattern = aiEngine.computeUpdatedPattern(
                        existing = currentPattern,
                        sensor = sensor,
                        pingLatencyMs = if (didPing) pingLatency else null,
                        pingSucceeded = if (didPing) pingSuccess else null,
                        cycleElapsedSec = safeElapsed
                    )
                    dao.upsertPattern(updatedPattern)

                    updateDailyTraffic(
                        sensor = sensor,
                        pingRxBytes = pingBytesRx,
                        pingTxBytes = pingBytesTx,
                        pingIncrement = if (didPing) 1 else 0
                    )

                    val dnsName = DnsPresets.displayNameFor(
                        this@PulseForegroundService,
                        settings.selectedDnsId,
                        settings.customDnsIp
                    )
                    val refreshedShizuku = ShizukuBridge.status.value
                    val newStatus = PulseLiveStatus(
                        isRunning = true,
                        engineState = decision.state,
                        lastLatencyMs = pingLatency,
                        lastPingSuccess = pingSuccess,
                        activeTargetIp = usedTargetIp,
                        dnsDisplayName = dnsName,
                        networkKind = sensor.networkKind,
                        signalLevel = sensor.signalLevel,
                        batteryTempC = sensor.batteryTempC,
                        batteryPercent = sensor.batteryPercent,
                        isCharging = sensor.isCharging,
                        nextIntervalSec = decision.nextDelaySeconds,
                        currentBucketScore = decision.bucketScore,
                        decisionReason = decision.reason,
                        sessionPingCount = sessionPingCount,
                        sessionAppBytes = sessionAppBytes,
                        sessionZombieRecoveries = sessionZombieRecoveries,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        privateDnsSupported = privateDnsSnapshot.isSupported,
                        privateDnsPermGranted = privateDnsSnapshot.permissionGranted,
                        privateDnsMode = privateDnsSnapshot.mode,
                        privateDnsHost = privateDnsSnapshot.specifier,
                        privateDnsWifiFallbackActive = isWifiDotFallbackActive,
                        privateDnsEvent = lastPrivateDnsEvent,
                        lastPrivateDnsSwitchMillis = lastPrivateDnsSwitchMillis,
                        shizukuAvailable = refreshedShizuku.binderAlive,
                        shizukuPermGranted = refreshedShizuku.permissionGranted,
                        shizukuServiceBound = refreshedShizuku.serviceBound,
                        signalDbm = sensor.signalDbm,
                        networkTechLabel = sensor.networkTechLabel,
                        wifiLinkSpeedMbps = sensor.wifiLinkSpeedMbps,
                        sessionRadioRecoveries = sessionRadioRecoveries,
                        systemPowerTweakActive = systemPowerTweakActive,
                        dataSaverAppliedByApp = appAppliedDataSaver
                    )
                    _liveStatus.value = newStatus
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(newStatus))

                    val waitMillis = (decision.nextDelaySeconds * 1000L).coerceAtLeast(3_000L)
                    val wokeEarly = withTimeoutOrNull(waitMillis) {
                        wakeChannel.receive()
                        true
                    } ?: false

                    val elapsedSec = ((System.currentTimeMillis() - cycleStartMillis) / 1000L)
                        .toInt()
                        .coerceIn(1, decision.nextDelaySeconds + 5)
                    lastCycleElapsedSec = elapsedSec

                    when (decision.state) {
                        EngineState.AI_SLEEP,
                        EngineState.DOZE_SLEEP,
                        EngineState.BATTERY_ECO,
                        EngineState.THERMAL_PAUSE,
                        EngineState.NO_NETWORK -> pendingSleepSec += elapsedSec
                        else -> pendingActiveSec += elapsedSec
                    }

                    flushPendingSnapshotIfNeeded(
                        dateKey = sensor.dateKey,
                        force = false,
                        latestIntervalSec = decision.nextDelaySeconds
                    )

                    if (wokeEarly) {
                        delay(1_500L)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    ErrorLogManager.log(
                        category = ErrorCategory.SERVICE,
                        source = "PulseForegroundService.loop",
                        message = e.localizedMessage ?: loc().getString(R.string.err_service_loop),
                        throwable = e
                    )
                    delay(10_000L)
                }
            }
        }
    }

    /**
     * Fetches GPS-free 4G/5G RSRP or Wi-Fi RSSI/link-speed via Shizuku with strict throttling
     * (>= 20s when screen on, skipped during deep sleep) to keep CPU & battery overhead near zero.
     */
    private suspend fun fetchThrottledSignalTelemetry(
        settings: NetPulseSettings,
        networkKind: NetworkKind,
        isScreenOn: Boolean,
        shizukuReady: Boolean,
        nowMillis: Long
    ): SignalTelemetry? {
        if (!settings.shizukuSignalTelemetryEnabled || !shizukuReady) {
            cachedTelemetry = null
            return null
        }
        if (networkKind == NetworkKind.NONE || networkKind == NetworkKind.OTHER) {
            cachedTelemetry = null
            lastTelemetryNetworkKind = networkKind
            return null
        }
        val minIntervalMs = if (isScreenOn) TELEMETRY_INTERVAL_ACTIVE_MS else TELEMETRY_INTERVAL_IDLE_MS
        val sameNet = (networkKind == lastTelemetryNetworkKind)
        val existing = cachedTelemetry
        if (sameNet && existing != null && (nowMillis - lastTelemetryFetchMillis) < minIntervalMs) {
            return existing
        }

        val fresh = when (networkKind) {
            NetworkKind.MOBILE -> ShizukuBridge.readCellularTelemetry()
            NetworkKind.WIFI -> ShizukuBridge.readWifiTelemetry()
            else -> null
        }
        lastTelemetryFetchMillis = nowMillis
        lastTelemetryNetworkKind = networkKind
        if (fresh != null) {
            cachedTelemetry = fresh
        }
        return fresh ?: if (sameNet) existing else null
    }

    /**
     * Escalates stalled Zombie Connections to real radio toggle via Shizuku (svc data / svc wifi)
     * only when screen is on, timeouts hit >= 4 consecutive failures, and anti-flap cooldown is met.
     */
    private suspend fun evaluateShizukuRadioRecovery(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        engineState: EngineState,
        didPing: Boolean,
        pingSuccess: Boolean,
        shizukuReady: Boolean,
        nowMillis: Long
    ) {
        if (!settings.shizukuZombieRecoveryEnabled || !shizukuReady) return
        if (!didPing || pingSuccess) return
        if (!sensor.isScreenOn || !sensor.isNetworkConnected) return
        if (engineState == EngineState.THERMAL_PAUSE || engineState == EngineState.BATTERY_ECO) return
        if (consecutiveTimeouts < RADIO_RECOVERY_TIMEOUT_THRESHOLD) return

        val cooldownMs = settings.shizukuRecoveryCooldownSec.coerceIn(120, 900) * 1000L
        if ((nowMillis - lastRadioRecoveryMillis) < cooldownMs) return

        lastRadioRecoveryMillis = nowMillis
        val res = when (sensor.networkKind) {
            NetworkKind.MOBILE -> ShizukuBridge.recoverMobileData()
            NetworkKind.WIFI -> ShizukuBridge.recoverWifi()
            else -> return
        }
        if (res.isSuccess) {
            sessionRadioRecoveries++
            sessionZombieRecoveries++
            pendingZombieCount++
            consecutiveTimeouts = 0
        } else {
            ErrorLogManager.logDetails(
                ErrorCategory.NETWORK,
                "PulseForegroundService.shizukuRadioRecovery",
                "Shizuku radio recovery failed (${sensor.networkKind.name})",
                "Exit=${res.exitCode}, Output=${res.output.take(200)}"
            )
        }
    }

    /**
     * Applies optional WRITE_SECURE_SETTINGS & Shizuku power-saving controls cleanly with automatic restore:
     * 1. mobile_data_always_on = 0 during Wi-Fi / AI Sleep / Doze (reduces standby 4G modem heat).
     * 2. wifi_scan_always_enabled = 0 during AI Sleep / Doze / Battery Eco.
     * 3. low_power = 1 during Thermal Pause or Battery Eco (unplugged only; auto-restored on recovery).
     * 4. cmd netpolicy restrict-background = true during AI Sleep / Doze / Battery Eco (Shizuku).
     */
    private suspend fun evaluateExtendedSystemTweaks(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        engineState: EngineState,
        shizukuReady: Boolean
    ) {
        val isSleepingOrEco = engineState == EngineState.AI_SLEEP ||
            engineState == EngineState.DOZE_SLEEP ||
            engineState == EngineState.BATTERY_ECO
        val isThermalOrEco = engineState == EngineState.THERMAL_PAUSE ||
            engineState == EngineState.BATTERY_ECO

        var anyPowerTweak = false

        if (systemSettingsManager.hasPermission()) {
            if (settings.wssManageMobileDataAlwaysOn) {
                val shouldKeepRadioStandby = !(sensor.networkKind == NetworkKind.WIFI || isSleepingOrEco)
                systemSettingsManager.setMobileDataAlwaysOnManaged(shouldKeepRadioStandby, prefsRepo)
                if (!shouldKeepRadioStandby) anyPowerTweak = true
            }

            if (settings.wssManageWifiScanAlways) {
                val allowScan = !isSleepingOrEco
                systemSettingsManager.setWifiScanAlwaysManaged(allowScan, prefsRepo)
                if (!allowScan) anyPowerTweak = true
            }

            if (settings.wssThermalBatterySaverEnabled) {
                val enableLowPower = isThermalOrEco && !sensor.isCharging
                systemSettingsManager.applyThermalOrBatteryLowPower(
                    shouldEnable = enableLowPower,
                    isCharging = sensor.isCharging,
                    prefsRepo = prefsRepo
                )
                if (enableLowPower) anyPowerTweak = true
            } else if (settings.appAppliedLowPower) {
                systemSettingsManager.applyThermalOrBatteryLowPower(
                    shouldEnable = false,
                    isCharging = sensor.isCharging,
                    prefsRepo = prefsRepo
                )
            }
        }

        if (settings.shizukuDataSaverOnSleepEnabled && shizukuReady) {
            val shouldRestrict = isSleepingOrEco && !sensor.isCharging
            if (shouldRestrict && !appAppliedDataSaver) {
                val current = ShizukuBridge.isRestrictBackgroundEnabled()
                if (current == false) {
                    origDataSaverState = false
                    if (ShizukuBridge.setRestrictBackground(true).isSuccess) {
                        appAppliedDataSaver = true
                    }
                }
            } else if (!shouldRestrict && appAppliedDataSaver) {
                if (ShizukuBridge.setRestrictBackground(origDataSaverState ?: false).isSuccess) {
                    appAppliedDataSaver = false
                    origDataSaverState = null
                }
            }
            if (appAppliedDataSaver) anyPowerTweak = true
        } else if (appAppliedDataSaver && shizukuReady) {
            if (ShizukuBridge.setRestrictBackground(origDataSaverState ?: false).isSuccess) {
                appAppliedDataSaver = false
                origDataSaverState = null
            }
        }

        systemPowerTweakActive = anyPowerTweak
    }

    /**
     * Full Private DNS controller:
     * 1. Handles Wi-Fi captive portals immediately ("off" mode).
     * 2. Detects Wi-Fi networks blocking DoT port 853 and drops to "opportunistic".
     * 3. Restores preferred DoT hostname when leaving fallback Wi-Fi or after recheck passes.
     * 4. Switches DoT hostname on failover timeouts with anti-flap cooldown, respecting
     *    Thermal Pause, Battery Eco, AI Sleep, and Deep Doze.
     */
    private suspend fun evaluatePrivateDnsController(
        sensor: SensorSnapshot,
        settings: NetPulseSettings,
        engineState: EngineState,
        didPing: Boolean,
        pingSuccess: Boolean,
        usedTargetIp: String,
        prevConsecutiveTimeouts: Int,
        nowMillis: Long
    ): PrivateDnsSnapshot {
        val snapshot = privateDnsManager.readCurrentState()
        val settingsChanged = (
            settings.selectedDnsId != lastSelectedDnsId ||
                settings.customDotHostname != lastCustomDotHost ||
                settings.autoPrivateDnsEnabled != lastAutoPrivateDnsEnabled ||
                settings.wifiDotFallbackEnabled != lastWifiDotFallbackEnabled
            )
        val networkChanged = (lastNetworkKind != NetworkKind.NONE && lastNetworkKind != sensor.networkKind)
        val explicitSync = forcePrivateDnsSync
        forcePrivateDnsSync = false

        val cleanCurrentHost = snapshot.specifier.trim().lowercase()
        val currentNetworkKind = sensor.networkKind
        val isCaptivePortal = sensor.networkKind == NetworkKind.WIFI && privateDnsManager.isWifiCaptivePortal()
        val captivePortalCleared = lastCaptivePortalFlag && !isCaptivePortal

        lastSelectedDnsId = settings.selectedDnsId
        lastCustomDotHost = settings.customDotHostname
        lastAutoPrivateDnsEnabled = settings.autoPrivateDnsEnabled
        lastWifiDotFallbackEnabled = settings.wifiDotFallbackEnabled
        lastNetworkKind = currentNetworkKind
        lastCaptivePortalFlag = isCaptivePortal

        if (!snapshot.isSupported) {
            isWifiDotFallbackActive = false
            lastPrivateDnsEvent = PrivateDnsEvent.UNSUPPORTED_API
            return snapshot
        }

        if (!snapshot.permissionGranted) {
            isWifiDotFallbackActive = false
            if (settings.autoPrivateDnsEnabled) {
                lastPrivateDnsEvent = PrivateDnsEvent.PERMISSION_MISSING
            }
            return snapshot
        }

        if (!settings.autoPrivateDnsEnabled) {
            isWifiDotFallbackActive = false
            hostBeforeWifiFallback = ""
            if (lastPrivateDnsEvent == PrivateDnsEvent.PERMISSION_MISSING) {
                lastPrivateDnsEvent = PrivateDnsEvent.IDLE
            }
            return snapshot
        }

        if (!sensor.isNetworkConnected || currentNetworkKind == NetworkKind.NONE) {
            return snapshot
        }

        val isGuardedPause = engineState == EngineState.THERMAL_PAUSE ||
            engineState == EngineState.BATTERY_ECO
        val isDeepSleep = engineState == EngineState.AI_SLEEP ||
            engineState == EngineState.DOZE_SLEEP

        if (!isGuardedPause && currentNetworkKind == NetworkKind.WIFI &&
            settings.wifiDotFallbackEnabled && isCaptivePortal
        ) {
            val fallbackReady = !isWifiDotFallbackActive ||
                (nowMillis - lastFallbackToggleMillis) >= FALLBACK_ANTIFLAP_MS
            if (snapshot.mode != PrivateDnsManager.MODE_OFF && fallbackReady) {
                if (snapshot.mode == PrivateDnsManager.MODE_HOSTNAME && cleanCurrentHost.isNotBlank()) {
                    hostBeforeWifiFallback = cleanCurrentHost
                }
                val applyRes = privateDnsManager.applyFallbackMode(
                    mode = PrivateDnsManager.MODE_OFF,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.WIFI_CAPTIVE_FALLBACK
                )
                lastPrivateDnsEvent = applyRes.event
                if (applyRes.success) {
                    isWifiDotFallbackActive = true
                    lastFallbackToggleMillis = nowMillis
                    lastWifiFallbackRecheckMillis = nowMillis
                    lastPrivateDnsSwitchMillis = nowMillis
                }
                return privateDnsManager.readCurrentState()
            }
            return snapshot
        }

        if (isWifiDotFallbackActive && !settings.wifiDotFallbackEnabled) {
            isWifiDotFallbackActive = false
        }

        if ((isGuardedPause || isDeepSleep) && !explicitSync && !settingsChanged) {
            return snapshot
        }

        val leavingWifiFallbackToMobile = isWifiDotFallbackActive && currentNetworkKind == NetworkKind.MOBILE
        val recheckWifiFallback = isWifiDotFallbackActive &&
            currentNetworkKind == NetworkKind.WIFI &&
            !isCaptivePortal &&
            (captivePortalCleared || networkChanged || explicitSync ||
                (nowMillis - lastWifiFallbackRecheckMillis) >= WIFI_FALLBACK_RECHECK_MS)

        if (leavingWifiFallbackToMobile || recheckWifiFallback) {
            val candidates = buildOrderedDotCandidates(
                settings = settings,
                preferredIp = if (pingSuccess && usedTargetIp != "-") usedTargetIp else null,
                preferredHostOverride = hostBeforeWifiFallback.takeIf { it.isNotBlank() }
            )
            lastWifiFallbackRecheckMillis = nowMillis
            val reachable = privateDnsManager.findFirstReachableHost(candidates)
            if (reachable != null) {
                val applyRes = privateDnsManager.applyHostname(
                    hostname = reachable.hostname,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.RESTORED_FROM_WIFI_FALLBACK
                )
                lastPrivateDnsEvent = applyRes.event
                if (applyRes.success) {
                    isWifiDotFallbackActive = false
                    hostBeforeWifiFallback = ""
                    lastPrivateDnsSwitchMillis = nowMillis
                    lastFallbackToggleMillis = nowMillis
                }
                return privateDnsManager.readCurrentState()
            } else if (currentNetworkKind == NetworkKind.WIFI && settings.wifiDotFallbackEnabled &&
                snapshot.mode != PrivateDnsManager.MODE_OPPORTUNISTIC
            ) {
                val applyRes = privateDnsManager.applyFallbackMode(
                    mode = PrivateDnsManager.MODE_OPPORTUNISTIC,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.WIFI_PORT853_FALLBACK
                )
                lastPrivateDnsEvent = applyRes.event
                if (applyRes.success) {
                    lastFallbackToggleMillis = nowMillis
                    lastPrivateDnsSwitchMillis = nowMillis
                }
                return privateDnsManager.readCurrentState()
            }
            return snapshot
        }

        if (isWifiDotFallbackActive && currentNetworkKind == NetworkKind.WIFI && !settingsChanged) {
            return snapshot
        }

        val cooldownMs = settings.privateDnsCooldownSec.coerceIn(60, 900) * 1000L
        val cooldownReady = (nowMillis - lastPrivateDnsSwitchMillis) >= cooldownMs
        val needsInitialSync = explicitSync || settingsChanged ||
            (snapshot.mode != PrivateDnsManager.MODE_HOSTNAME && !isWifiDotFallbackActive) ||
            (networkChanged && currentNetworkKind == NetworkKind.MOBILE)

        val failoverRecoveredToDifferentIp = didPing && pingSuccess &&
            prevConsecutiveTimeouts >= 2 &&
            usedTargetIp != "-" &&
            settings.selectedDnsId == DnsPresets.AUTO_FAILOVER_ID &&
            DnsPresets.findByIp(usedTargetIp)?.dotHostname?.let { it != cleanCurrentHost } == true

        val needsFailoverProbe = (didPing && !pingSuccess && consecutiveTimeouts >= 2) ||
            failoverRecoveredToDifferentIp

        val needsWifiPort853Check = currentNetworkKind == NetworkKind.WIFI &&
            settings.wifiDotFallbackEnabled &&
            networkChanged

        if (!needsInitialSync && !needsFailoverProbe && !needsWifiPort853Check) {
            return snapshot
        }

        val bypassCooldown = explicitSync || settingsChanged || needsWifiPort853Check
        if (!bypassCooldown && !cooldownReady) {
            return snapshot
        }

        val preferredIp = if (pingSuccess && usedTargetIp != "-") usedTargetIp else null
        val candidates = buildOrderedDotCandidates(
            settings = settings,
            preferredIp = preferredIp,
            preferredHostOverride = null
        )

        if (needsFailoverProbe && didPing && !pingSuccess) {
            val alt = privateDnsManager.findFastestReachableHost(
                candidates = candidates,
                excludeHost = cleanCurrentHost.takeIf { it.isNotBlank() }
            )
            if (alt != null) {
                val applyRes = privateDnsManager.applyHostname(
                    hostname = alt.hostname,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.FAILOVER_SWITCHED
                )
                lastPrivateDnsEvent = applyRes.event
                if (applyRes.success) {
                    lastPrivateDnsSwitchMillis = nowMillis
                }
                return privateDnsManager.readCurrentState()
            }
            if (currentNetworkKind == NetworkKind.WIFI && settings.wifiDotFallbackEnabled) {
                val fallbackReady = (nowMillis - lastFallbackToggleMillis) >= FALLBACK_ANTIFLAP_MS
                if (snapshot.mode == PrivateDnsManager.MODE_HOSTNAME && fallbackReady) {
                    hostBeforeWifiFallback = cleanCurrentHost
                    val applyRes = privateDnsManager.applyFallbackMode(
                        mode = PrivateDnsManager.MODE_OPPORTUNISTIC,
                        prefsRepo = prefsRepo,
                        eventOnSuccess = PrivateDnsEvent.WIFI_PORT853_FALLBACK
                    )
                    lastPrivateDnsEvent = applyRes.event
                    if (applyRes.success) {
                        isWifiDotFallbackActive = true
                        lastFallbackToggleMillis = nowMillis
                        lastWifiFallbackRecheckMillis = nowMillis
                        lastPrivateDnsSwitchMillis = nowMillis
                    }
                    return privateDnsManager.readCurrentState()
                }
            }
            lastPrivateDnsEvent = PrivateDnsEvent.PROBE_FAILED
            return snapshot
        }

        val targetHost = candidates.firstOrNull() ?: return snapshot
        if (snapshot.mode == PrivateDnsManager.MODE_HOSTNAME &&
            cleanCurrentHost == targetHost &&
            !needsWifiPort853Check &&
            !explicitSync
        ) {
            return snapshot
        }

        val reachable = privateDnsManager.findFirstReachableHost(candidates)
        if (reachable != null) {
            if (snapshot.mode == PrivateDnsManager.MODE_HOSTNAME && cleanCurrentHost == reachable.hostname) {
                lastPrivateDnsEvent = PrivateDnsEvent.SYNCED_HOST
                return snapshot
            }
            val eventType = if (failoverRecoveredToDifferentIp) {
                PrivateDnsEvent.FAILOVER_SWITCHED
            } else {
                PrivateDnsEvent.SYNCED_HOST
            }
            val applyRes = privateDnsManager.applyHostname(
                hostname = reachable.hostname,
                prefsRepo = prefsRepo,
                eventOnSuccess = eventType
            )
            lastPrivateDnsEvent = applyRes.event
            if (applyRes.success) {
                isWifiDotFallbackActive = false
                hostBeforeWifiFallback = ""
                lastPrivateDnsSwitchMillis = nowMillis
            }
            return privateDnsManager.readCurrentState()
        }

        if (currentNetworkKind == NetworkKind.WIFI && settings.wifiDotFallbackEnabled) {
            val fallbackReady = !isWifiDotFallbackActive ||
                (nowMillis - lastFallbackToggleMillis) >= FALLBACK_ANTIFLAP_MS
            if (snapshot.mode != PrivateDnsManager.MODE_OPPORTUNISTIC && fallbackReady) {
                if (snapshot.mode == PrivateDnsManager.MODE_HOSTNAME && cleanCurrentHost.isNotBlank()) {
                    hostBeforeWifiFallback = cleanCurrentHost
                }
                val applyRes = privateDnsManager.applyFallbackMode(
                    mode = PrivateDnsManager.MODE_OPPORTUNISTIC,
                    prefsRepo = prefsRepo,
                    eventOnSuccess = PrivateDnsEvent.WIFI_PORT853_FALLBACK
                )
                lastPrivateDnsEvent = applyRes.event
                if (applyRes.success) {
                    isWifiDotFallbackActive = true
                    lastFallbackToggleMillis = nowMillis
                    lastWifiFallbackRecheckMillis = nowMillis
                    lastPrivateDnsSwitchMillis = nowMillis
                }
                return privateDnsManager.readCurrentState()
            }
        } else {
            lastPrivateDnsEvent = PrivateDnsEvent.PROBE_FAILED
        }
        return snapshot
    }

    private fun buildOrderedDotCandidates(
        settings: NetPulseSettings,
        preferredIp: String?,
        preferredHostOverride: String?
    ): List<String> {
        val base = DnsPresets.resolveDotCandidates(
            selectedId = settings.selectedDnsId,
            customDotHostname = settings.customDotHostname,
            preferredIp = preferredIp
        )
        if (preferredHostOverride.isNullOrBlank() || !DnsPresets.isValidDotHostname(preferredHostOverride)) {
            return base
        }
        val cleanOverride = preferredHostOverride.trim().lowercase()
        val ordered = LinkedHashSet<String>()
        ordered.add(cleanOverride)
        ordered.addAll(base)
        return ordered.toList()
    }

    private suspend fun updateDailyTraffic(
        sensor: SensorSnapshot,
        pingRxBytes: Long,
        pingTxBytes: Long,
        pingIncrement: Int
    ) {
        val dao = db.appDao()
        val existing = dao.getTrafficByDate(sensor.dateKey) ?: DailyTrafficEntity(dateKey = sensor.dateKey)
        val updated = existing.copy(
            deviceRxBytes = existing.deviceRxBytes + sensor.deltaTotalRxBytes,
            deviceTxBytes = existing.deviceTxBytes + sensor.deltaTotalTxBytes,
            appPingRxBytes = existing.appPingRxBytes + pingRxBytes,
            appPingTxBytes = existing.appPingTxBytes + pingTxBytes,
            mobileRxBytes = existing.mobileRxBytes + sensor.deltaMobileRxBytes,
            mobileTxBytes = existing.mobileTxBytes + sensor.deltaMobileTxBytes,
            wifiRxBytes = existing.wifiRxBytes + sensor.deltaWifiRxBytes,
            wifiTxBytes = existing.wifiTxBytes + sensor.deltaWifiTxBytes,
            pingCount = existing.pingCount + pingIncrement,
            updatedAt = sensor.timestampMillis
        )
        dao.upsertTraffic(updated)
    }

    private suspend fun flushPendingSnapshotIfNeeded(
        dateKey: String,
        force: Boolean,
        latestIntervalSec: Int
    ) {
        val now = System.currentTimeMillis()
        val fiveMinutesMs = 5 * 60 * 1000L
        if (!force && (now - lastSnapshotFlushMillis) < fiveMinutesMs) {
            return
        }
        val activeMin = pendingActiveSec / 60
        val sleepMin = pendingSleepSec / 60
        pendingActiveSec %= 60
        pendingSleepSec %= 60

        val thermalInc = pendingThermalPauses
        val zombieInc = pendingZombieCount
        val maxTemp = pendingMaxTempC
        pendingThermalPauses = 0
        pendingZombieCount = 0
        pendingMaxTempC = 0f
        lastSnapshotFlushMillis = now

        flushSnapshotToDb(dateKey, activeMin, sleepMin, thermalInc, zombieInc, latestIntervalSec, maxTemp)
    }

    private suspend fun flushSnapshotToDb(
        dateKey: String,
        activeMin: Int,
        sleepMin: Int,
        thermalInc: Int,
        zombieInc: Int,
        latestIntervalSec: Int,
        observedMaxTempC: Float = 0f
    ) {
        val dao = db.appDao()
        val zone = ZoneId.systemDefault()
        val parsed = runCatching {
            LocalDate.parse(dateKey, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        }.getOrElse { LocalDate.now(zone) }
        val startMillis = parsed.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = parsed.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val logs = dao.getLogsSince(startMillis).filter { it.timestamp < endMillis }
        val traffic = dao.getTrafficByDate(dateKey)
        val patterns = dao.getAllPatternsSync()

        aiEngine.refreshDailySnapshot(
            dao = dao,
            dateKey = dateKey,
            logsForDate = logs,
            trafficForDate = traffic,
            patterns = patterns,
            activeMinutesInc = activeMin,
            sleepMinutesInc = sleepMin,
            thermalPauseInc = thermalInc,
            zombieRecoveryInc = zombieInc,
            latestIntervalSec = latestIntervalSec,
            observedMaxTempC = observedMaxTempC
        )
    }

    private fun startForegroundSafely(notification: Notification) {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    }

    private fun buildNotification(status: PulseLiveStatus): Notification {
        val locCtx = loc()
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PulseForegroundService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pingText = if (status.lastLatencyMs >= 0 && status.lastPingSuccess) {
            "${status.lastLatencyMs} ms"
        } else {
            "--"
        }
        val tempText = if (status.batteryTempC > 0f) {
            String.format(Locale.US, "%.1f°C", status.batteryTempC)
        } else {
            "--"
        }

        val stateShort = locCtx.getString(status.engineState.shortLabelRes)
        val netLabel = status.networkTechLabel.ifBlank { locCtx.getString(status.networkKind.labelRes) }
        val title = locCtx.getString(R.string.notif_pulse_title, stateShort)
        val content = locCtx.getString(
            R.string.notif_pulse_content,
            pingText,
            tempText,
            netLabel,
            status.nextIntervalSec
        )

        return NotificationCompat.Builder(this, NetPulseApp.CHANNEL_PULSE_SERVICE)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, locCtx.getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    private fun registerSystemObservers() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            screenAndDozeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                wakeChannel.trySend(Unit)
            }

            override fun onLost(network: Network) {
                wakeChannel.trySend(Unit)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                wakeChannel.trySend(Unit)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, callback)
            networkCallback = callback
        }.onFailure { err ->
            ErrorLogManager.log(
                ErrorCategory.SERVICE,
                "PulseForegroundService.registerNetworkCallback",
                err.localizedMessage ?: loc().getString(R.string.err_register_network_cb),
                err
            )
        }
    }

    private fun unregisterSystemObservers() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenAndDozeReceiver) }
            receiverRegistered = false
        }
        networkCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
            networkCallback = null
        }
    }

    private fun stopEngineAndSelf() {
        loopJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val WIFI_FALLBACK_RECHECK_MS = 5 * 60 * 1000L
        private const val FALLBACK_ANTIFLAP_MS = 30 * 1000L
        private const val TELEMETRY_INTERVAL_ACTIVE_MS = 20_000L
        private const val TELEMETRY_INTERVAL_IDLE_MS = 90_000L
        private const val RADIO_RECOVERY_TIMEOUT_THRESHOLD = 4

        const val ACTION_START = "com.muzrc.netpulseai.ACTION_START"
        const val ACTION_STOP = "com.muzrc.netpulseai.ACTION_STOP"
        const val ACTION_PING_NOW = "com.muzrc.netpulseai.ACTION_PING_NOW"
        const val ACTION_REFRESH_LOCALE = "com.muzrc.netpulseai.ACTION_REFRESH_LOCALE"
        const val ACTION_PAUSE_FOR_UPDATE = "com.muzrc.netpulseai.ACTION_PAUSE_FOR_UPDATE"
        const val ACTION_SYNC_PRIVATE_DNS = "com.muzrc.netpulseai.ACTION_SYNC_PRIVATE_DNS"

        private val _liveStatus = MutableStateFlow(PulseLiveStatus())
        val liveStatus: StateFlow<PulseLiveStatus> = _liveStatus.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, PulseForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, PulseForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun pauseForUpdate(context: Context) {
            if (_liveStatus.value.isRunning) {
                val intent = Intent(context, PulseForegroundService::class.java).apply {
                    action = ACTION_PAUSE_FOR_UPDATE
                }
                runCatching { context.startService(intent) }
            }
        }

        fun triggerImmediateCycle(context: Context) {
            if (_liveStatus.value.isRunning) {
                val intent = Intent(context, PulseForegroundService::class.java).apply {
                    action = ACTION_PING_NOW
                }
                runCatching { context.startService(intent) }
            }
        }

        fun triggerPrivateDnsSync(context: Context) {
            if (_liveStatus.value.isRunning) {
                val intent = Intent(context, PulseForegroundService::class.java).apply {
                    action = ACTION_SYNC_PRIVATE_DNS
                }
                runCatching { context.startService(intent) }
            }
        }

        fun refreshLocale(context: Context) {
            val locCtx = LocaleManager.localizedContext(context)
            if (_liveStatus.value.isRunning) {
                val intent = Intent(context, PulseForegroundService::class.java).apply {
                    action = ACTION_REFRESH_LOCALE
                }
                runCatching { context.startService(intent) }
            } else {
                val current = _liveStatus.value
                _liveStatus.value = current.copy(
                    decisionReason = locCtx.getString(R.string.status_press_start),
                    dnsDisplayName = if (current.dnsDisplayName == "Auto Multi-DNS Failover") {
                        locCtx.getString(R.string.dns_auto_failover)
                    } else {
                        current.dnsDisplayName
                    }
                )
            }
        }
    }
}
