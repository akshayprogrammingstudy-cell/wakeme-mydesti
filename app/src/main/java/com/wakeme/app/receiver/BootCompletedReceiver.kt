package com.wakeme.app.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wakeme.app.WakeMeApplication
import com.wakeme.app.service.LocationTrackingService
import com.wakeme.app.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supported = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
        if (action !in supported) return

        val app = context.applicationContext as? WakeMeApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = app.container.alarmRepository
                val scheduler = app.container.alarmScheduler
                // Remove any pending alarms created by earlier app versions.
                repo.getEnabledTimeAlarms().forEach { alarm ->
                    scheduler.cancelTimeAlarm(alarm.id)
                }
                val enabledLocationAlarms = repo.getEnabledLocationAlarms()
                if (enabledLocationAlarms.isNotEmpty()) {
                    val started = LocationTrackingService.sync(context, hasEnabledLocationAlarms = true)
                    if (!started) {
                        val notification = NotificationHelper.buildResumeMonitoringNotification(
                            context = context,
                            armedCount = enabledLocationAlarms.size
                        )
                        context.getSystemService(NotificationManager::class.java)
                            ?.notify(NotificationHelper.NOTIFICATION_ID_RESUME_PROMPT, notification)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
