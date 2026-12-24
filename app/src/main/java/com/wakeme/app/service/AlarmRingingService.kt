package com.wakeme.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.wakeme.app.WakeMeApplication
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.ui.screens.AlarmRingingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ActiveAlarmState(
    val alarmId: Long,
    val title: String,
    val subtitle: String,
    val isLocationAlarm: Boolean,
    val snoozeMinutes: Int,
    val challengeType: ChallengeType,
    val vibrate: Boolean,
    val gradualVolume: Boolean
)

class AlarmRingingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var audioJob: Job? = null
    private var fadeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val pendingAlarms = ArrayDeque<Intent>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCurrentAlarm()
            val nextAlarm = pendingAlarms.removeFirstOrNull()
            if (nextAlarm != null) {
                startAlarm(nextAlarm)
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (intent == null) return START_NOT_STICKY
        if (_activeAlarm.value != null) {
            pendingAlarms.addLast(Intent(intent))
            return START_STICKY
        }
        startAlarm(intent)
        return START_STICKY
    }

    private fun startAlarm(intent: Intent) {
        val alarmId = intent?.getLongExtra(EXTRA_ALARM_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "WakeMe Alarm" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "Time to wake up" }
        val isLocation = intent?.getBooleanExtra(EXTRA_IS_LOCATION, false) ?: false
        val snoozeMinutes = intent?.getIntExtra(EXTRA_SNOOZE_MINUTES, 10) ?: 10
        val challengeName = intent?.getStringExtra(EXTRA_CHALLENGE) ?: ChallengeType.NONE.name
        val vibrate = intent?.getBooleanExtra(EXTRA_VIBRATE, true) ?: true
        val gradual = intent?.getBooleanExtra(EXTRA_GRADUAL_VOLUME, true) ?: true
        val soundUri = intent?.getStringExtra(EXTRA_SOUND_URI)

        val challengeType = ChallengeType.entries.firstOrNull { it.name == challengeName }
            ?: ChallengeType.NONE

        val state = ActiveAlarmState(
            alarmId = alarmId,
            title = title,
            subtitle = subtitle,
            isLocationAlarm = isLocation,
            snoozeMinutes = snoozeMinutes,
            challengeType = challengeType,
            vibrate = vibrate,
            gradualVolume = gradual
        )
        _activeAlarm.value = state

        val notification = NotificationHelper.buildAlarmRingingNotification(
            context = this,
            alarmId = alarmId,
            title = title,
            subtitle = subtitle,
            isLocationAlarm = isLocation,
            snoozeMinutes = snoozeMinutes,
            challengeName = challengeType.name,
            soundUri = soundUri,
            vibrate = vibrate,
            gradualVolume = gradual
        )

        val foregroundStarted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID_ALARM,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NotificationHelper.NOTIFICATION_ID_ALARM, notification)
            }
        }.isSuccess
        if (!foregroundStarted) {
            stopCurrentAlarm()
            stopSelf()
            return
        }

        acquireWakeLock()
        startAlarmSound(gradual, soundUri)
        if (vibrate) {
            startVibration()
        }

        val activityIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_SUBTITLE, subtitle)
            putExtra(EXTRA_IS_LOCATION, isLocation)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            putExtra(EXTRA_CHALLENGE, challengeType.name)
            putExtra(EXTRA_VIBRATE, vibrate)
            putExtra(EXTRA_GRADUAL_VOLUME, gradual)
            putExtra(EXTRA_SOUND_URI, soundUri)
        }
        runCatching { startActivity(activityIntent) }

    }

    private fun stopCurrentAlarm() {
        _activeAlarm.value = null
        stopAudioOnly()
        stopVibration()
        wakeLock?.let { lock -> if (lock.isHeld) runCatching { lock.release() } }
        wakeLock = null
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        if (wakeLock?.isHeld == true) return
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "WakeMe:AlarmRingingWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 1000L)
        }
    }

    private fun startAlarmSound(gradual: Boolean, selectedSoundUri: String?) {
        stopAudioOnly()
        val preferredUri = when (selectedSoundUri) {
            "system:ringtone" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            "system:notification" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            else -> selectedSoundUri?.takeIf { it.startsWith("content:") }?.let { Uri.parse(it) }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        }

        val fallbackUris = listOf(
            preferredUri,
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ).filterNotNull().distinct()

        audioJob = serviceScope.launch {
            val preparedPlayer = withContext(Dispatchers.IO) {
                fallbackUris.firstNotNullOfOrNull { uri ->
                    val candidate = MediaPlayer()
                    val initialized = runCatching {
                        candidate.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        candidate.setDataSource(this@AlarmRingingService, uri)
                        candidate.isLooping = true
                        candidate.prepare()
                        val initialVolume = if (gradual) 0.1f else 1.0f
                        candidate.setVolume(initialVolume, initialVolume)
                    }.isSuccess
                    if (initialized) candidate else {
                        runCatching { candidate.release() }
                        null
                    }
                }
            } ?: return@launch

            if (_activeAlarm.value == null) {
                runCatching { preparedPlayer.release() }
                return@launch
            }

            val started = runCatching { preparedPlayer.start() }.isSuccess
            if (!started) {
                runCatching { preparedPlayer.release() }
                return@launch
            }
            mediaPlayer = preparedPlayer

            if (gradual) {
                fadeJob = serviceScope.launch {
                    val app = application as? WakeMeApplication
                    val fadeSeconds = runCatching {
                        app?.container?.settingsRepository?.settings?.first()?.gradualFadeSeconds ?: 20
                    }.getOrDefault(20).coerceAtLeast(1)
                    val steps = 20
                    val stepDelayMs = (fadeSeconds * 1000L) / steps
                    for (step in 1..steps) {
                        val vol = 0.1f + (0.9f * step / steps)
                        runCatching { mediaPlayer?.setVolume(vol, vol) }
                        delay(stepDelayMs)
                    }
                }
            }
        }
    }

    private fun startVibration() {
        val pattern = longArrayOf(0L, 600L, 400L, 600L, 400L)
        val effect = VibrationEffect.createWaveform(pattern, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator?.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Vibrator::class.java)
            vibrator?.vibrate(effect)
        }
    }

    private fun stopVibration() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator?.cancel()
        } else {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Vibrator::class.java)
            vibrator?.cancel()
        }
    }

    private fun stopAudioOnly() {
        audioJob?.cancel()
        audioJob = null
        fadeJob?.cancel()
        fadeJob = null
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.release() }
        }
        mediaPlayer = null
    }

    override fun onDestroy() {
        stopCurrentAlarm()
        serviceScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.wakeme.app.action.STOP_RINGING"
        const val EXTRA_ALARM_ID = "extra_alarm_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_IS_LOCATION = "extra_is_location"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
        const val EXTRA_CHALLENGE = "extra_challenge"
        const val EXTRA_VIBRATE = "extra_vibrate"
        const val EXTRA_GRADUAL_VOLUME = "extra_gradual_volume"
        const val EXTRA_SOUND_URI = "extra_sound_uri"

        private val _activeAlarm = MutableStateFlow<ActiveAlarmState?>(null)
        val activeAlarm: StateFlow<ActiveAlarmState?> = _activeAlarm.asStateFlow()

        fun stop(context: Context) {
            val stopIntent = Intent(context, AlarmRingingService::class.java).apply { action = ACTION_STOP }
            if (_activeAlarm.value != null) {
                val delivered = runCatching { context.startService(stopIntent) }.isSuccess
                if (!delivered) {
                    runCatching { context.stopService(Intent(context, AlarmRingingService::class.java)) }
                    _activeAlarm.value = null
                }
            } else {
                runCatching { context.stopService(Intent(context, AlarmRingingService::class.java)) }
            }
        }
    }
}
