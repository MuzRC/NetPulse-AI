package com.muzrc.netpulseai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.muzrc.netpulseai.ai.DailyTrainerWorker
import com.muzrc.netpulseai.data.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DailyTrainerWorker.schedule(context.applicationContext)
                val prefs = UserPreferencesRepository(context.applicationContext)
                val settings = prefs.getCurrentSettings()
                if (settings.autoStartOnBoot && settings.isServiceEnabled) {
                    PulseForegroundService.start(context.applicationContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
