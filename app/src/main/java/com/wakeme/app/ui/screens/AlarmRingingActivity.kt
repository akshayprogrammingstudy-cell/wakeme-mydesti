package com.wakeme.app.ui.screens

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.receiver.AlarmReceiver
import com.wakeme.app.service.AlarmRingingService
import com.wakeme.app.ui.theme.AmberGlow
import com.wakeme.app.ui.theme.CoralAlert
import com.wakeme.app.ui.theme.DeepNight
import com.wakeme.app.ui.theme.SkyPulse
import com.wakeme.app.ui.theme.WakeMeTheme
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.sqrt
import kotlin.random.Random

class AlarmRingingActivity : ComponentActivity() {

    private val currentIntentState = mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentIntentState.value = intent
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWake()
        enableEdgeToEdge()
        currentIntentState.value = intent

        setContent {
            val activeIntent = currentIntentState.value ?: intent
            val activeServiceAlarm by AlarmRingingService.activeAlarm.collectAsState()
            var sawActiveAlarm by remember { mutableStateOf(activeServiceAlarm != null) }

            LaunchedEffect(activeServiceAlarm) {
                if (activeServiceAlarm != null) {
                    sawActiveAlarm = true
                } else if (sawActiveAlarm) {
                    finish()
                }
            }

            val alarmId = activeIntent.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L)
            val title = activeIntent.getStringExtra(AlarmRingingService.EXTRA_TITLE) ?: "WakeMe Alarm"
            val subtitle = activeIntent.getStringExtra(AlarmRingingService.EXTRA_SUBTITLE) ?: "Time to wake up"
            val isLocation = activeIntent.getBooleanExtra(AlarmRingingService.EXTRA_IS_LOCATION, false)
            val snoozeMinutes = activeIntent.getIntExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 10)
            val challengeName = activeIntent.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE)
                ?: ChallengeType.NONE.name
            val vibrate = activeIntent.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true)
            val gradual = activeIntent.getBooleanExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, true)
            val soundUri = activeIntent.getStringExtra(AlarmRingingService.EXTRA_SOUND_URI)
            val challengeType = ChallengeType.entries.firstOrNull { it.name == challengeName }
                ?: ChallengeType.NONE

            WakeMeTheme {
                AlarmRingingScreen(
                    title = title,
                    subtitle = subtitle,
                    isLocationAlarm = isLocation,
                    snoozeMinutes = snoozeMinutes,
                    challengeType = challengeType,
                    onSnooze = {
                        sendBroadcast(
                            Intent(this, AlarmReceiver::class.java).apply {
                                action = AlarmReceiver.ACTION_SNOOZE_ALARM
                                putExtra(AlarmRingingService.EXTRA_ALARM_ID, alarmId)
                                putExtra(AlarmRingingService.EXTRA_TITLE, title)
                                putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                                putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeType.name)
                                putExtra(AlarmRingingService.EXTRA_VIBRATE, vibrate)
                                putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, gradual)
                                putExtra(AlarmRingingService.EXTRA_SOUND_URI, soundUri)
                                putExtra(AlarmRingingService.EXTRA_IS_LOCATION, isLocation)
                            }
                        )
                        finish()
                    },
                    onDismiss = {
                        AlarmRingingService.stop(this)
                        finish()
                    }
                )
            }
        }
    }

    private fun configureLockScreenWake() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        keyguardManager?.requestDismissKeyguard(this, null)
    }
}

@Composable
private fun AlarmRingingScreen(
    title: String,
    subtitle: String,
    isLocationAlarm: Boolean,
    snoozeMinutes: Int,
    challengeType: ChallengeType,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentTime by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = LocalTime.now()
            delay(1000L)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val accentColor = if (isLocationAlarm) AmberGlow else SkyPulse

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(DeepNight, accentColor.copy(alpha = 0.18f), DeepNight)
                )
            )
            .padding(horizontal = 24.dp, vertical = 48.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .scale(pulseScale)
                        .background(accentColor.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isLocationAlarm) Icons.Outlined.LocationOn
                        else Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = currentTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                    style = MaterialTheme.typography.displayLarge
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (challengeType) {
                    ChallengeType.NONE -> {
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CoralAlert)
                        ) {
                            Icon(Icons.Outlined.AlarmOff, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Dismiss Alarm", fontWeight = FontWeight.Bold)
                        }
                    }

                    ChallengeType.MATH -> {
                        MathDismissChallenge(onSolved = onDismiss)
                    }

                    ChallengeType.SHAKE -> {
                        ShakeDismissChallenge(
                            sensorManager = context.getSystemService(SensorManager::class.java),
                            onCompleted = onDismiss
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Outlined.Snooze, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Snooze for $snoozeMinutes min")
                }

                if (challengeType != ChallengeType.NONE) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CoralAlert.copy(alpha = 0.9f))
                    ) {
                        Icon(Icons.Outlined.AlarmOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Alarm", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MathDismissChallenge(onSolved: () -> Unit) {
    val a = remember { Random.nextInt(12, 45) }
    val b = remember { Random.nextInt(11, 39) }
    val expected = a + b
    var answerText by remember { mutableStateOf("") }
    var wrongAttempt by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Solve to Dismiss",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "$a + $b = ?",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = answerText,
            onValueChange = {
                answerText = it.filter { ch -> ch.isDigit() }
                wrongAttempt = false
            },
            label = { Text("Answer") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = wrongAttempt,
            modifier = Modifier.fillMaxWidth()
        )
        if (wrongAttempt) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Not quite — try again!",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = {
                if (answerText.toIntOrNull() == expected) {
                    onSolved()
                } else {
                    wrongAttempt = true
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Verify & Dismiss")
        }
    }
}

@Composable
private fun ShakeDismissChallenge(
    sensorManager: SensorManager?,
    onCompleted: () -> Unit
) {
    val targetShakes = 12
    var shakeCount by remember { mutableIntStateOf(0) }
    var lastShakeMs by remember { mutableLongStateOf(0L) }
    var completed by remember { mutableStateOf(false) }
    val latestOnCompleted by rememberUpdatedState(onCompleted)
    val accelerometer = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    DisposableEffect(sensorManager, accelerometer) {
        if (sensorManager == null || accelerometer == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (completed) return
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val gForce = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
                val now = System.currentTimeMillis()
                if (gForce > 2.1f && now - lastShakeMs > 240L) {
                    lastShakeMs = now
                    val updated = shakeCount + 1
                    shakeCount = updated
                    if (updated >= targetShakes) {
                        completed = true
                        latestOnCompleted()
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Vibration, contentDescription = null, tint = SkyPulse)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Shake Device to Dismiss ($shakeCount / $targetShakes)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { (shakeCount.toFloat() / targetShakes).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
        )
        if (accelerometer == null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No accelerometer sensor detected on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = onCompleted, modifier = Modifier.fillMaxWidth()) {
                Text("Dismiss Alarm")
            }
        }
    }
}
