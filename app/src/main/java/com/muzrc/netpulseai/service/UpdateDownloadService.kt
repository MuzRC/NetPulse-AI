package com.muzrc.netpulseai.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.muzrc.netpulseai.MainActivity
import com.muzrc.netpulseai.NetPulseApp
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.network.AppUpdateManager
import com.muzrc.netpulseai.network.UpdateInfo
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(
        val versionName: String,
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateDownloadState()
    data class Verifying(val versionName: String) : UpdateDownloadState()
    data class ReadyToInstall(
        val apkFile: File,
        val versionName: String,
        val verifiedSizeBytes: Long
    ) : UpdateDownloadState()
    data class Installing(
        val apkFile: File,
        val versionName: String,
        val verifiedSizeBytes: Long
    ) : UpdateDownloadState()
    data class Failed(val message: String) : UpdateDownloadState()
}

/**
 * Dedicated Background Service for APK Update Downloads:
 * - Continues downloading smoothly even with the screen turned off (ForegroundService + PARTIAL_WAKE_LOCK)
 * - Verifies exact byte size & SHA-256 via AppUpdateManager
 * - If optional Shizuku Silent Auto-Install is enabled and ready, installs automatically after
 *   safely pausing PulseForegroundService; otherwise falls back cleanly to ReadyToInstall
 *   (PackageInstaller.Session flow) with zero install freeze.
 */
class UpdateDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var notificationManager: NotificationManager
    private lateinit var updateManager: AppUpdateManager
    private lateinit var prefsRepo: UserPreferencesRepository

    private var downloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun loc(): Context = LocaleManager.localizedContext(this)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleManager.wrapContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        LocaleManager.init(this)
        ErrorLogManager.init(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val app = application as NetPulseApp
        updateManager = app.updateManager
        prefsRepo = app.preferencesRepository
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val versionCode = intent?.getIntExtra(EXTRA_VERSION_CODE, 0) ?: 0
        val versionName = intent?.getStringExtra(EXTRA_VERSION_NAME).orEmpty()
        val fileName = intent?.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        val apkUrl = intent?.getStringExtra(EXTRA_APK_URL).orEmpty()
        val expectedSize = intent?.getLongExtra(EXTRA_EXPECTED_SIZE, -1L) ?: -1L
        val expectedSha256 = intent?.getStringExtra(EXTRA_EXPECTED_SHA256).orEmpty()
        val notes = intent?.getStringExtra(EXTRA_NOTES).orEmpty()
        val updatedAt = intent?.getStringExtra(EXTRA_UPDATED_AT).orEmpty()

        if (apkUrl.isBlank() || versionName.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (downloadJob?.isActive == true) {
            return START_NOT_STICKY
        }

        val info = UpdateInfo(
            versionCode = versionCode,
            versionName = versionName,
            fileName = fileName.ifBlank { "NetPulse-AI-v$versionName-signed.apk" },
            apkUrl = apkUrl,
            expectedSizeBytes = expectedSize,
            expectedSha256 = expectedSha256,
            releaseNotes = notes,
            updatedAt = updatedAt
        )

        startForegroundSafely(buildProgressNotification(info.versionName, 0, 0L, info.expectedSizeBytes))
        beginDownload(info)
        return START_NOT_STICKY
    }

    private fun beginDownload(info: UpdateInfo) {
        downloadJob = serviceScope.launch {
            acquireWakeLock()
            try {
                _downloadState.value = UpdateDownloadState.Downloading(
                    versionName = info.versionName,
                    percent = 0,
                    downloadedBytes = 0L,
                    totalBytes = info.expectedSizeBytes
                )

                var lastNotifTime = 0L
                val result = updateManager.downloadAndVerifyApk(info) { downloaded, total, pct ->
                    if (pct >= 100) {
                        _downloadState.value = UpdateDownloadState.Verifying(info.versionName)
                    } else {
                        _downloadState.value = UpdateDownloadState.Downloading(
                            versionName = info.versionName,
                            percent = pct,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastNotifTime >= 450L || pct == 100) {
                        lastNotifTime = now
                        notificationManager.notify(
                            PROGRESS_NOTIFICATION_ID,
                            buildProgressNotification(info.versionName, pct, downloaded, total)
                        )
                    }
                }

                result.fold(
                    onSuccess = { verifiedFile ->
                        val verifiedSize = verifiedFile.length()
                        val settings = runCatching { prefsRepo.getCurrentSettings() }.getOrNull()
                        val trySilentShizuku = settings?.shizukuSilentInstallEnabled == true &&
                            ShizukuBridge.isReady()

                        if (trySilentShizuku) {
                            markInstalling(verifiedFile, info.versionName, verifiedSize)
                            val wasRunning = PulseForegroundService.liveStatus.value.isRunning
                            if (wasRunning) {
                                PulseForegroundService.pauseForUpdate(this@UpdateDownloadService)
                                delay(350L)
                            }
                            val silentResult = updateManager.installApkViaShizuku(verifiedFile)
                            if (silentResult.isSuccess) {
                                clearAfterSuccess()
                                return@fold
                            } else {
                                ErrorLogManager.logDetails(
                                    ErrorCategory.UPDATE,
                                    "UpdateDownloadService.shizukuSilentInstall",
                                    silentResult.exceptionOrNull()?.localizedMessage ?: "Shizuku silent install fallback",
                                    "Falling back to PackageInstaller.Session prompt"
                                )
                                if (wasRunning && !PulseForegroundService.liveStatus.value.isRunning) {
                                    runCatching { PulseForegroundService.start(this@UpdateDownloadService) }
                                }
                            }
                        }

                        _downloadState.value = UpdateDownloadState.ReadyToInstall(
                            apkFile = verifiedFile,
                            versionName = info.versionName,
                            verifiedSizeBytes = verifiedSize
                        )
                        postInstallReadyNotification(info.versionName, verifiedSize)
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: loc().getString(R.string.update_dl_failed_generic)
                        ErrorLogManager.log(
                            ErrorCategory.UPDATE,
                            "UpdateDownloadService",
                            msg,
                            err
                        )
                        _downloadState.value = UpdateDownloadState.Failed(msg)
                        postFailedNotification(msg)
                    }
                )
            } finally {
                releaseWakeLock()
                ServiceCompat.stopForeground(this@UpdateDownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, PROGRESS_NOTIFICATION_ID, notification, fgType)
    }

    private fun buildProgressNotification(
        versionName: String,
        percent: Int,
        downloadedBytes: Long,
        totalBytes: Long
    ): Notification {
        val locCtx = loc()
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_SETTINGS)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sizeLabel = if (totalBytes > 0L) {
            locCtx.getString(
                R.string.notif_dl_progress_sized,
                formatMb(downloadedBytes),
                formatMb(totalBytes),
                percent
            )
        } else {
            locCtx.getString(R.string.notif_dl_progress_unknown, formatMb(downloadedBytes))
        }

        return NotificationCompat.Builder(this, NetPulseApp.CHANNEL_UPDATE_PROGRESS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(locCtx.getString(R.string.notif_dl_progress_title, versionName))
            .setContentText(sizeLabel)
            .setProgress(100, percent, totalBytes <= 0L)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    private fun postInstallReadyNotification(versionName: String, sizeBytes: Long) {
        val locCtx = loc()
        val openSettingsIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_SETTINGS)
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            20,
            openSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, NetPulseApp.CHANNEL_UPDATE_COMPLETE)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(locCtx.getString(R.string.notif_dl_ready_title, versionName))
            .setContentText(locCtx.getString(R.string.notif_dl_ready_open_text, formatMb(sizeBytes)))
            .setContentIntent(pendingOpen)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificationManager.notify(COMPLETE_NOTIFICATION_ID, notif)
    }

    private fun postFailedNotification(reason: String) {
        val locCtx = loc()
        val notif = NotificationCompat.Builder(this, NetPulseApp.CHANNEL_UPDATE_COMPLETE)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(locCtx.getString(R.string.notif_dl_failed_title))
            .setContentText(reason)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(COMPLETE_NOTIFICATION_ID, notif)
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "NetPulseAI::UpdateDownloadWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(15 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    private fun formatMb(bytes: Long): String {
        return String.format(Locale.US, "%.2f MB", bytes / 1_048_576.0)
    }

    override fun onDestroy() {
        releaseWakeLock()
        downloadJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val PROGRESS_NOTIFICATION_ID = 2001
        private const val COMPLETE_NOTIFICATION_ID = 2002

        private const val EXTRA_VERSION_CODE = "extra_version_code"
        private const val EXTRA_VERSION_NAME = "extra_version_name"
        private const val EXTRA_FILE_NAME = "extra_file_name"
        private const val EXTRA_APK_URL = "extra_apk_url"
        private const val EXTRA_EXPECTED_SIZE = "extra_expected_size"
        private const val EXTRA_EXPECTED_SHA256 = "extra_expected_sha256"
        private const val EXTRA_NOTES = "extra_notes"
        private const val EXTRA_UPDATED_AT = "extra_updated_at"

        private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
        val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

        private val _installFeedback = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val installFeedback: SharedFlow<String> = _installFeedback.asSharedFlow()

        fun markInstalling(apkFile: File, versionName: String, verifiedSizeBytes: Long) {
            _downloadState.value = UpdateDownloadState.Installing(
                apkFile = apkFile,
                versionName = versionName,
                verifiedSizeBytes = verifiedSizeBytes
            )
        }

        fun restoreReadyToInstall(apkFile: File, versionName: String, verifiedSizeBytes: Long) {
            _downloadState.value = UpdateDownloadState.ReadyToInstall(
                apkFile = apkFile,
                versionName = versionName,
                verifiedSizeBytes = verifiedSizeBytes
            )
        }

        fun markInstallFailed(message: String) {
            _downloadState.value = UpdateDownloadState.Failed(message)
        }

        fun clearAfterSuccess() {
            _downloadState.value = UpdateDownloadState.Idle
        }

        fun emitInstallFeedback(message: String) {
            _installFeedback.tryEmit(message)
        }

        fun resetState() {
            if (_downloadState.value !is UpdateDownloadState.Downloading &&
                _downloadState.value !is UpdateDownloadState.Verifying
            ) {
                _downloadState.value = UpdateDownloadState.Idle
            }
        }

        fun startDownload(context: Context, info: UpdateInfo) {
            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_VERSION_CODE, info.versionCode)
                putExtra(EXTRA_VERSION_NAME, info.versionName)
                putExtra(EXTRA_FILE_NAME, info.fileName)
                putExtra(EXTRA_APK_URL, info.apkUrl)
                putExtra(EXTRA_EXPECTED_SIZE, info.expectedSizeBytes)
                putExtra(EXTRA_EXPECTED_SHA256, info.expectedSha256)
                putExtra(EXTRA_NOTES, info.releaseNotes)
                putExtra(EXTRA_UPDATED_AT, info.updatedAt)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
