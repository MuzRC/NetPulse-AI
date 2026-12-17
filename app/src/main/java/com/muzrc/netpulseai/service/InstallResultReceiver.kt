package com.muzrc.netpulseai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.muzrc.netpulseai.R
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Receives Android PackageInstaller.Session commit callbacks:
 * - STATUS_PENDING_USER_ACTION: opens the system confirmation prompt cleanly.
 * - STATUS_SUCCESS: clears cached APK & resets updater state.
 * - STATUS_FAILURE_ABORTED / errors: restores ReadyToInstall state and resumes
 *   PulseForegroundService if it was running before the update attempt.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INSTALL_STATUS) return

        val appCtx = context.applicationContext
        LocaleManager.init(appCtx)
        ErrorLogManager.init(appCtx)
        val locCtx = LocaleManager.localizedContext(appCtx)

        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val apkPath = intent.getStringExtra(EXTRA_APK_PATH).orEmpty()
        val versionName = intent.getStringExtra(EXTRA_VERSION_NAME).orEmpty()
        val apkSize = intent.getLongExtra(EXTRA_APK_SIZE, 0L)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }

                if (confirmIntent != null) {
                    runCatching {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        appCtx.startActivity(confirmIntent)
                    }.onFailure { err ->
                        val fallbackMsg = locCtx.getString(R.string.msg_install_confirm_err)
                        ErrorLogManager.log(
                            ErrorCategory.UPDATE,
                            "InstallResultReceiver.confirmIntent",
                            err.localizedMessage ?: fallbackMsg,
                            err
                        )
                        restoreReadyAndResumeEngine(
                            appCtx = appCtx,
                            apkPath = apkPath,
                            versionName = versionName,
                            apkSize = apkSize,
                            userNotice = locCtx.getString(
                                R.string.msg_install_failed_fmt,
                                err.localizedMessage ?: fallbackMsg
                            )
                        )
                    }
                } else {
                    restoreReadyAndResumeEngine(
                        appCtx = appCtx,
                        apkPath = apkPath,
                        versionName = versionName,
                        apkSize = apkSize,
                        userNotice = locCtx.getString(R.string.msg_install_confirm_err)
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                runCatching {
                    if (apkPath.isNotBlank()) File(apkPath).delete()
                }
                UpdateDownloadService.clearAfterSuccess()
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                restoreReadyAndResumeEngine(
                    appCtx = appCtx,
                    apkPath = apkPath,
                    versionName = versionName,
                    apkSize = apkSize,
                    userNotice = locCtx.getString(R.string.msg_install_cancelled)
                )
            }

            else -> {
                val detail = statusMessage.ifBlank { "Status code $status" }
                ErrorLogManager.logDetails(
                    ErrorCategory.UPDATE,
                    "InstallResultReceiver.status_$status",
                    locCtx.getString(R.string.msg_install_failed_fmt, detail),
                    "APK=$apkPath, Version=$versionName"
                )
                restoreReadyAndResumeEngine(
                    appCtx = appCtx,
                    apkPath = apkPath,
                    versionName = versionName,
                    apkSize = apkSize,
                    userNotice = locCtx.getString(R.string.msg_install_failed_fmt, detail)
                )
            }
        }
    }

    private fun restoreReadyAndResumeEngine(
        appCtx: Context,
        apkPath: String,
        versionName: String,
        apkSize: Long,
        userNotice: String
    ) {
        val apkFile = if (apkPath.isNotBlank()) File(apkPath) else null
        if (apkFile != null && apkFile.exists() && versionName.isNotBlank()) {
            val size = if (apkSize > 0L) apkSize else apkFile.length()
            UpdateDownloadService.restoreReadyToInstall(apkFile, versionName, size)
        } else {
            UpdateDownloadService.markInstallFailed(userNotice)
        }
        UpdateDownloadService.emitInstallFeedback(userNotice)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = UserPreferencesRepository(appCtx).getCurrentSettings()
                if (settings.isServiceEnabled && !PulseForegroundService.liveStatus.value.isRunning) {
                    runCatching { PulseForegroundService.start(appCtx) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.muzrc.netpulseai.ACTION_INSTALL_STATUS"
        const val EXTRA_APK_PATH = "extra_apk_path"
        const val EXTRA_VERSION_NAME = "extra_version_name"
        const val EXTRA_APK_SIZE = "extra_apk_size"
    }
}
