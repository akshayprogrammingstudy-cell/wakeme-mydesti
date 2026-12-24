package com.wakeme.app

import android.app.Application
import com.wakeme.app.data.local.WakeMeDatabase
import com.wakeme.app.data.preferences.SettingsRepository
import com.wakeme.app.data.repository.AlarmRepository
import com.wakeme.app.service.AlarmScheduler
import com.wakeme.app.service.NotificationHelper
import com.wakeme.app.ui.components.ensureOsmDroidConfigured

class AppContainer(application: Application) {
    private val database: WakeMeDatabase by lazy {
        WakeMeDatabase.getInstance(application)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(application)
    }

    val alarmRepository: AlarmRepository by lazy {
        AlarmRepository(
            timeAlarmDao = database.timeAlarmDao(),
            locationAlarmDao = database.locationAlarmDao()
        )
    }

    val alarmScheduler: AlarmScheduler by lazy {
        AlarmScheduler(application)
    }
}

class WakeMeApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        runCatching { ensureOsmDroidConfigured(this) }
        container = AppContainer(this)
    }
}
