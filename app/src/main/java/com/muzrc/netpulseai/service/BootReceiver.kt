package com.muzrc.netpulseai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.muzrc.netpulseai.ai.DailyTrainerWorker
import com.muzrc.netpulseai.data.ErrorCategory
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val isBoot = action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        val isPackageReplaced = action == Intent.ACTION_MY_PACKAGE_REPLACED

        if (!isBoot && !isPackageReplaced) {
            return
        }

        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                LocaleManager.init(appCtx)
                ErrorLogManager.init(appCtx)
                DailyTrainerWorker.schedule(appCtx)

                if (isPackageReplaced) {
                    // Clean up cached update APKs after successful upgrade
                    runCatching {
                        File(appCtx.cacheDir, "updates").listFiles()?.forEach { file ->
                            if (file.isFile) file.delete()
                        }
                    }
                    UpdateDownloadService.resetState()
                }

                val prefs = UserPreferencesRepository(appCtx)
                val settings = prefs.getCurrentSettings()
                val shouldResumeService = if (isPackageReplaced) {
                    settings.isServiceEnabled
                } else {
                    settings.autoStartOnBoot && settings.isServiceEnabled
                }

                if (shouldResumeService) {
                    runCatching {
                        PulseForegroundService.start(appCtx)
                    }.onFailure { err ->
                        ErrorLogManager.log(
                            ErrorCategory.SERVICE,
                            "BootReceiver.$action",
                            err.localizedMessage ?: "Failed to resume engine service",
                            err
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
