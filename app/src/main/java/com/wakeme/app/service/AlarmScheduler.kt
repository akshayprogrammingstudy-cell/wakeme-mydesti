package com.wakeme.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.wakeme.app.MainActivity
import com.wakeme.app.data.local.TimeAlarmEntity
import com.wakeme.app.domain.model.AlarmScheduleCalculator
import com.wakeme.app.domain.model.SnoozeSchedule
import com.wakeme.app.receiver.AlarmReceiver

class AlarmScheduler(private val context: Context) {

    private val alarmManager: AlarmManager? =
        context.getSystemService(AlarmManager::class.java)

    fun scheduleTimeAlarm(alarm: TimeAlarmEntity): Long? {
        if (!alarm.isEnabled) {
            cancelTimeAlarm(alarm.id)
            return null
        }

        val triggerAtMillis = AlarmScheduleCalculator.nextTriggerMillis(
            hour = alarm.hour,
            minute = alarm.minute,
            repeatDaysMask = alarm.repeatDaysMask
        )
        val pendingIntent = buildTimeAlarmPendingIntent(alarm.id)
        scheduleExactOrFallback(triggerAtMillis, pendingIntent)
        return triggerAtMillis
    }

    fun scheduleSnooze(
        alarmId: Long,
        title: String,
        snoozeMinutes: Int,
        challengeName: String,
        vibrate: Boolean,
        gradualVolume: Boolean,
        soundUri: String?,
        isLocationAlarm: Boolean = false
    ): Long {
        val triggerAtMillis = SnoozeSchedule.triggerAtMillis(System.currentTimeMillis(), snoozeMinutes)
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER_SNOOZE
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingingService.EXTRA_TITLE, title)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeName)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(AlarmRingingService.EXTRA_SOUND_URI, soundUri)
            putExtra(AlarmRingingService.EXTRA_IS_LOCATION, isLocationAlarm)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            snoozeRequestCode(alarmId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExactOrFallback(triggerAtMillis, pendingIntent)
        return triggerAtMillis
    }

    fun cancelTimeAlarm(alarmId: Long) {
        val manager = alarmManager ?: return
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarmRequestCode(alarmId),
            Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_TRIGGER_TIME_ALARM
            },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            manager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun scheduleExactOrFallback(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val manager = alarmManager ?: return
        val showIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canExact) {
            val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
            manager.setAlarmClock(info, pendingIntent)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildTimeAlarmPendingIntent(alarmId: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER_TIME_ALARM
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            context,
            alarmRequestCode(alarmId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun alarmRequestCode(alarmId: Long): Int = (alarmId and 0x0FFF_FFFFL).toInt() + 10_000

    private fun snoozeRequestCode(alarmId: Long): Int = (alarmId and 0x0FFF_FFFFL).toInt() + 50_000
}
