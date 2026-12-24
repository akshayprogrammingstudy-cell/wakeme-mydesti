package com.wakeme.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.wakeme.app.MainActivity
import com.wakeme.app.R
import com.wakeme.app.receiver.AlarmReceiver
import com.wakeme.app.ui.screens.AlarmRingingActivity

object NotificationHelper {
    const val CHANNEL_ALARM = "wakeme_alarm_channel"
    const val CHANNEL_TRACKING = "wakeme_tracking_channel"

    const val NOTIFICATION_ID_ALARM = 1001
    const val NOTIFICATION_ID_TRACKING = 1002
    const val NOTIFICATION_ID_RESUME_PROMPT = 1003

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_alarm_desc)
            setBypassDnd(true)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val trackingChannel = NotificationChannel(
            CHANNEL_TRACKING,
            context.getString(R.string.channel_tracking_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_tracking_desc)
            setShowBadge(false)
        }

        manager.createNotificationChannel(alarmChannel)
        manager.createNotificationChannel(trackingChannel)
    }

    fun buildAlarmRingingNotification(
        context: Context,
        alarmId: Long,
        title: String,
        subtitle: String,
        isLocationAlarm: Boolean,
        snoozeMinutes: Int,
        challengeName: String,
        soundUri: String?,
        vibrate: Boolean,
        gradualVolume: Boolean
    ): Notification {
        val fullScreenIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingingService.EXTRA_TITLE, title)
            putExtra(AlarmRingingService.EXTRA_SUBTITLE, subtitle)
            putExtra(AlarmRingingService.EXTRA_IS_LOCATION, isLocationAlarm)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeName)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(AlarmRingingService.EXTRA_SOUND_URI, soundUri)
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            2001,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_DISMISS_ALARM
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            2002,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SNOOZE_ALARM
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingingService.EXTRA_TITLE, title)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeName)
            putExtra(AlarmRingingService.EXTRA_SOUND_URI, soundUri)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(AlarmRingingService.EXTRA_IS_LOCATION, isLocationAlarm)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            2003,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
        if (challengeName == com.wakeme.app.domain.model.ChallengeType.NONE.name) {
            builder.addAction(0, "Dismiss", dismissPendingIntent)
        }

        builder.addAction(0, "Snooze ${snoozeMinutes}m", snoozePendingIntent)

        return builder.build()
    }

    fun buildTrackingNotification(
        context: Context,
        title: String,
        content: String
    ): Notification {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            3001,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(pendingIntent)
            .build()
    }

    fun buildResumeMonitoringNotification(
        context: Context,
        armedCount: Int
    ): Notification {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            3002,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification_alarm)
            .setContentTitle("Tap to resume GPS monitoring")
            .setContentText("$armedCount armed destination(s) need WakeMe opened after restart.")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
    }
}
