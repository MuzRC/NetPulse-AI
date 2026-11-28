package com.muzrc.netpulseai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.muzrc.netpulseai.ai.DailyTrainerWorker
import com.muzrc.netpulseai.data.AppDatabase
import com.muzrc.netpulseai.data.ErrorLogManager
import com.muzrc.netpulseai.data.UserPreferencesRepository
import com.muzrc.netpulseai.network.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NetPulseApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(this) }
    val updateManager: AppUpdateManager by lazy { AppUpdateManager(this) }

    override fun onCreate() {
        super.onCreate()
        ErrorLogManager.installCrashHandler(this)
        createNotificationChannels()
        DailyTrainerWorker.schedule(this)
        appScope.launch {
            preferencesRepository.ensureFirstLaunchRecorded()
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val pulseChannel = NotificationChannel(
            CHANNEL_PULSE_SERVICE,
            "Enjin NetPulse AI",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Status langsung enjin ping adaptif, suhu bateri dan mod tidur AI."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val updateProgressChannel = NotificationChannel(
            CHANNEL_UPDATE_PROGRESS,
            "Muat Turun Kemaskini",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Kemajuan muat turun kemaskini APK NetPulse AI di latar belakang."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val updateDoneChannel = NotificationChannel(
            CHANNEL_UPDATE_COMPLETE,
            "Kemaskini Sedia Dipasang",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifikasi apabila fail APK selesai dimuat turun dan disahkan SHA-256."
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
