package com.wakeme.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wakeme.app.data.preferences.UserSettings
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.ui.components.ToggleRow
import com.wakeme.app.ui.theme.AmberGlow
import com.wakeme.app.ui.theme.EmeraldOnline
import com.wakeme.app.util.PermissionSnapshot

@Composable
fun SettingsScreen(
    settings: UserSettings,
    permissions: PermissionSnapshot,
    onSetDefaultSnooze: (Int) -> Unit,
    onSetDefaultRadius: (Int) -> Unit,
    onSetGradualFadeSeconds: (Int) -> Unit,
    onSetHighPrecisionGps: (Boolean) -> Unit,
    onSetLightMode: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestForegroundLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestFullScreenIntent: () -> Unit,
    onRequestExactAlarms: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onTestAlarm: (ChallengeType) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Permissions & Background Reliability",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Grant these permissions so WakeMe can alert you when you reach a destination, including while the app is in the background.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    PermissionStatusRow(
                        title = "Notifications (POST_NOTIFICATIONS)",
                        granted = permissions.postNotificationsGranted,
                        actionLabel = "Grant",
                        onAction = onRequestNotifications
                    )
                    PermissionStatusRow(
                        title = "Precise GPS Location",
                        granted = permissions.fineLocationGranted,
                        actionLabel = "Grant",
                        onAction = onRequestForegroundLocation
                    )
                    PermissionStatusRow(
                        title = "Background GPS (All the time)",
                        granted = permissions.backgroundLocationGranted,
                        actionLabel = "Allow",
                        onAction = onRequestBackgroundLocation
                    )
                    PermissionStatusRow(
                        title = "Full-Screen Wake Alerts",
                        granted = permissions.fullScreenIntentGranted,
                        actionLabel = "Enable",
                        onAction = onRequestFullScreenIntent
                    )
                    PermissionStatusRow(
                        title = "Exact Alarms (On-time Snooze)",
                        granted = permissions.exactAlarmsGranted,
                        actionLabel = "Allow",
                        onAction = onRequestExactAlarms
                    )
                    PermissionStatusRow(
                        title = "Unrestricted Battery Usage",
                        granted = permissions.ignoringBatteryOptimizations,
                        actionLabel = "Allow",
                        onAction = onRequestIgnoreBatteryOptimizations
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open App System Settings")
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Destination Alert Defaults", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(10.dp))

                    ToggleRow(
                        title = "High-precision GPS polling",
                        subtitle = "Faster 3s updates for trains & buses (uses slightly more battery)",
                        checked = settings.highPrecisionGps,
                        onCheckedChange = onSetHighPrecisionGps
                    )
                    ToggleRow(
                        title = "Day mode",
                        subtitle = "Use a brighter color theme during the day",
                        checked = settings.lightMode,
                        onCheckedChange = onSetLightMode
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Default Snooze", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15).forEach { mins ->
                            FilterChip(
                                selected = settings.defaultSnoozeMinutes == mins,
                                onClick = { onSetDefaultSnooze(mins) },
                                label = { Text("${mins}m") }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Default GPS Trigger Radius", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(250, 500, 1000, 2000).forEach { meters ->
                            FilterChip(
                                selected = settings.defaultRadiusMeters == meters,
                                onClick = { onSetDefaultRadius(meters) },
                                label = { Text(if (meters >= 1000) "${meters / 1000}km" else "${meters}m") }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Gradual Volume Fade-In", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 10, 20, 30).forEach { secs ->
                            FilterChip(
                                selected = settings.gradualFadeSeconds == secs,
                                onClick = { onSetGradualFadeSeconds(secs) },
                                label = { Text(if (secs == 0) "Off" else "${secs}s") }
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Test Wake-Up Experience", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Preview the full-screen wake activity, alarm ringtone, vibration, and dismissal challenges immediately.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onTestAlarm(ChallengeType.NONE) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Standard")
                        }
                        OutlinedButton(
                            onClick = { onTestAlarm(ChallengeType.MATH) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Math")
                        }
                        OutlinedButton(
                            onClick = { onTestAlarm(ChallengeType.SHAKE) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Shake")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (granted) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (granted) EmeraldOnline else AmberGlow
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    text = if (granted) "Granted" else "Action needed",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (granted) EmeraldOnline else AmberGlow
                )
            }
        }

        if (!granted) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
