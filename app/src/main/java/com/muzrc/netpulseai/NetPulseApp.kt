package com.muzrc.netpulseai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import com.muzrc.netpulseai.ai.DailyTrainerWorker
import com.muzrc.netpulseai.data.AppDatabase
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.network.AppUpdateManager
import com.muzrc.netpulseai.network.SystemSettingsManager
import com.muzrc.netpulseai.shizuku.ShizukuBridge
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NetPulseApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(this) }
    val updateManager: AppUpdateManager by lazy { AppUpdateManager(this) }
    val systemSettingsManager: SystemSettingsManager by lazy { SystemSettingsManager(this) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        LocaleManager.init(this)
        ErrorLogManager.installCrashHandler(this)
        ShizukuBridge.init(this)
        createNotificationChannels()
        DailyTrainerWorker.schedule(this)
        appScope.launch {
            preferencesRepository.ensureFirstLaunchRecorded()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        createNotificationChannels()
    }

    fun refreshNotificationChannels() {
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val locCtx = LocaleManager.localizedContext(this)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val pulseChannel = NotificationChannel(
            CHANNEL_PULSE_SERVICE,
            locCtx.getString(R.string.channel_pulse_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = locCtx.getString(R.string.channel_pulse_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val updateProgressChannel = NotificationChannel(
            CHANNEL_UPDATE_PROGRESS,
            locCtx.getString(R.string.channel_update_progress_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = locCtx.getString(R.string.channel_update_progress_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val updateDoneChannel = NotificationChannel(
            CHANNEL_UPDATE_COMPLETE,
            locCtx.getString(R.string.channel_update_complete_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = locCtx.getString(R.string.channel_update_complete_desc)
            setShowBadge(true)
        }

        manager.createNotificationChannels(
            listOf(pulseChannel, updateProgressChannel, updateDoneChannel)
        )
    }

    companion object {
        const val CHANNEL_PULSE_SERVICE = "netpulse_engine_channel"
        const val CHANNEL_UPDATE_PROGRESS = "netpulse_update_progress_channel"
        const val CHANNEL_UPDATE_COMPLETE = "netpulse_update_complete_channel"
    }
}
