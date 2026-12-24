package com.wakeme.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.wakeme.app.WakeMeApplication
import com.wakeme.app.domain.model.AlarmScheduleCalculator
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.service.AlarmRingingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? WakeMeApplication ?: return

        when (action) {
            ACTION_DISMISS_ALARM -> {
                AlarmRingingService.stop(context)
            }

            ACTION_SNOOZE_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L)
                val title = intent.getStringExtra(AlarmRingingService.EXTRA_TITLE) ?: "WakeMe Alarm"
                val snoozeMinutes = intent.getIntExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 10)
                val challengeName = intent.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE)
                    ?: ChallengeType.NONE.name
                val vibrate = intent.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true)
                val gradual = intent.getBooleanExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, true)
                val soundUri = intent.getStringExtra(AlarmRingingService.EXTRA_SOUND_URI)
                val isLocationAlarm = intent.getBooleanExtra(AlarmRingingService.EXTRA_IS_LOCATION, false)

                app.container.alarmScheduler.scheduleSnooze(
                    alarmId = alarmId,
                    title = title,
                    snoozeMinutes = snoozeMinutes,
                    challengeName = challengeName,
                    vibrate = vibrate,
                    gradualVolume = gradual,
                    soundUri = soundUri,
                    isLocationAlarm = isLocationAlarm
                )
                AlarmRingingService.stop(context)
            }

            ACTION_TRIGGER_SNOOZE -> {
                val alarmId = intent.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L)
                val title = intent.getStringExtra(AlarmRingingService.EXTRA_TITLE) ?: "Snoozed Alarm"
                val snoozeMinutes = intent.getIntExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 10)
                val challengeName = intent.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE)
                    ?: ChallengeType.NONE.name
                val vibrate = intent.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true)
                val gradual = intent.getBooleanExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, true)
                val soundUri = intent.getStringExtra(AlarmRingingService.EXTRA_SOUND_URI)
                val isLocationAlarm = intent.getBooleanExtra(AlarmRingingService.EXTRA_IS_LOCATION, false)

                val ringIntent = Intent(context, AlarmRingingService::class.java).apply {
                    putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
                    putExtra(AlarmRingingService.EXTRA_TITLE, title)
                    putExtra(AlarmRingingService.EXTRA_SUBTITLE, "Snooze complete — time to get up!")
                    putExtra(AlarmRingingService.EXTRA_IS_LOCATION, isLocationAlarm)
                    putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                    putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeName)
                    putExtra(AlarmRingingService.EXTRA_VIBRATE, vibrate)
                    putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, gradual)
                    putExtra(AlarmRingingService.EXTRA_SOUND_URI, soundUri)
                }
                ContextCompat.startForegroundService(context, ringIntent)
            }

            ACTION_TRIGGER_TIME_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L)
                if (alarmId <= 0L) return

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = app.container.alarmRepository
                        val alarm = repo.getTimeAlarm(alarmId)
                        if (alarm != null && alarm.isEnabled) {
                            val (formattedTime, period) = AlarmScheduleCalculator.formatClockTime(
                                alarm.hour,
                                alarm.minute,
                                use24Hour = false
                            )
                            val displayTime = if (period.isEmpty()) formattedTime else "$formattedTime $period"
                            val title = alarm.label.ifBlank { "WakeMe • $displayTime" }
                            val subtitle = if (alarm.label.isNotBlank()) displayTime else "Scheduled wake-up alarm"

                            val ringIntent = Intent(context, AlarmRingingService::class.java).apply {
                                putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarm.id)
                                putExtra(AlarmRingingService.EXTRA_TITLE, title)
                                putExtra(AlarmRingingService.EXTRA_SUBTITLE, subtitle)
                                putExtra(AlarmRingingService.EXTRA_IS_LOCATION, false)
                                putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, alarm.snoozeMinutes)
                                putExtra(AlarmRingingService.EXTRA_CHALLENGE, alarm.challengeType.name)
                                putExtra(AlarmRingingService.EXTRA_VIBRATE, alarm.vibrate)
                                putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, alarm.gradualVolume)
                                putExtra(AlarmRingingService.EXTRA_SOUND_URI, alarm.soundUri)
                            }
                            ContextCompat.startForegroundService(context, ringIntent)

                            if (alarm.repeatDaysMask == 0) {
                                repo.setTimeAlarmEnabled(alarm.id, false)
                            } else {
                                app.container.alarmScheduler.scheduleTimeAlarm(alarm)
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_TRIGGER_TIME_ALARM = "com.wakeme.app.action.TRIGGER_TIME_ALARM"
        const val ACTION_TRIGGER_SNOOZE = "com.wakeme.app.action.TRIGGER_SNOOZE"
        const val ACTION_SNOOZE_ALARM = "com.wakeme.app.action.SNOOZE_ALARM"
        const val ACTION_DISMISS_ALARM = "com.wakeme.app.action.DISMISS_ALARM"
    }
}
