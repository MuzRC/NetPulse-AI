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
import com.muzrc.netpulseai.data.PingLogEntity
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.network.LightweightPinger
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
    val lastUpdatedMillis: Long = 0L
)

class PulseForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)

    private lateinit var aiEngine: AdaptiveAiEngine
    private lateinit var pinger: LightweightPinger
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

    // State & accuracy trackers (thermal hysteresis, true incident counting, cycle-normalized learning)
    private var previousEngineState: EngineState = EngineState.STOPPED
    private var lastCycleElapsedSec: Int = 30
    private var quietScreenOffStreak: Int = 0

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
        val app = application as NetPulseApp
        db = app.database
        prefsRepo = app.preferencesRepository
        aiEngine = AdaptiveAiEngine(applicationContext)
        pinger = LightweightPinger(applicationContext)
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
                }
                stopEngineAndSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_UPDATE -> {
                // Stop foreground engine cleanly for APK upgrade without flipping isServiceEnabled
                stopEngineAndSelf()
                return START_NOT_STICKY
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
        if (flushDate.isNotBlank() && (pendingActiveSec > 0 || pendingSleepSec > 0 || pendingMaxTempC > 0f)) {
            val activeMin = (pendingActiveSec / 60).coerceAtLeast(if (pendingActiveSec >= 30) 1 else 0)
            val sleepMin = (pendingSleepSec / 60).coerceAtLeast(if (pendingSleepSec >= 30) 1 else 0)
            val thermalInc = pendingThermalPauses
            val zombieInc = pendingZombieCount
            val maxTemp = pendingMaxTempC
            val lastInterval = _liveStatus.value.nextIntervalSec.coerceAtLeast(15)
            val flushErrFallback = locCtx.getString(R.string.err_flush_snapshot_destroy)
            CoroutineScope(Dispatchers.IO).launch {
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
        _liveStatus.value = _liveStatus.value.copy(
            isRunning = false,
            engineState = EngineState.STOPPED,
            decisionReason = locCtx.getString(R.string.status_engine_stopped)
        )
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startMainEngineLoop() {
        loopJob = serviceScope.launch {
            lastSnapshotFlushMillis = System.currentTimeMillis()

            while (isActive) {
                try {
                    val cycleStartMillis = System.currentTimeMillis()
                    val locCtx = loc()
                    val settings = prefsRepo.getCurrentSettings()
                    val sensor = sensorMonitor.captureSnapshot()
                    val dao = db.appDao()

                    if (currentTrackedDateKey.isBlank()) {
                        currentTrackedDateKey = sensor.dateKey
                    } else if (currentTrackedDateKey != sensor.dateKey) {
                        // Midnight rollover -> flush remaining snapshot for previous day
                        flushPendingSnapshotIfNeeded(currentTrackedDateKey, force = true, latestIntervalSec = settings.peakIntervalSec)
                        currentTrackedDateKey = sensor.dateKey
                        pendingMaxTempC = 0f
                    }

                    // Always record true peak temperature even when pinging is paused by Thermal Guard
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

                        // Record ping log for graph & 24h diagnostics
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
                        // Count true thermal pause incident only on transition into THERMAL_PAUSE
                        if (decision.state == EngineState.THERMAL_PAUSE && !wasThermalPaused) {
                            pendingThermalPauses++
                        }
                        if (decision.state == EngineState.NO_NETWORK) {
                            consecutiveTimeouts = 0
                        }
                    }

                    previousEngineState = decision.state

                    // Update 96-block learned pattern in Room DB with cycle-normalized EMA weight
                    val updatedPattern = aiEngine.computeUpdatedPattern(
                        existing = currentPattern,
                        sensor = sensor,
                        pingLatencyMs = if (didPing) pingLatency else null,
                        pingSucceeded = if (didPing) pingSuccess else null,
                        cycleElapsedSec = safeElapsed
                    )
                    dao.upsertPattern(updatedPattern)

                    // Update daily traffic comparison stats (Total Device vs NetPulse AI Ping)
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
                        lastUpdatedMillis = System.currentTimeMillis()
                    )
                    _liveStatus.value = newStatus
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(newStatus))

                    // Sleep passively (no CPU wakelock), waking early on screen or network change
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
        val netLabel = locCtx.getString(status.networkKind.labelRes)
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
        const val ACTION_START = "com.muzrc.netpulseai.ACTION_START"
        const val ACTION_STOP = "com.muzrc.netpulseai.ACTION_STOP"
        const val ACTION_PING_NOW = "com.muzrc.netpulseai.ACTION_PING_NOW"
        const val ACTION_REFRESH_LOCALE = "com.muzrc.netpulseai.ACTION_REFRESH_LOCALE"
        const val ACTION_PAUSE_FOR_UPDATE = "com.muzrc.netpulseai.ACTION_PAUSE_FOR_UPDATE"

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
