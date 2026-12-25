package com.wakeme.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.service.AlarmRingingService
import com.wakeme.app.ui.state.WakeMeTab
import com.wakeme.app.ui.theme.AmberGlow
import com.wakeme.app.ui.viewmodel.WakeMeViewModel
import com.wakeme.app.util.PermissionHelper

@Composable
fun WakeMeAppRoot(viewModel: WakeMeViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activeAlarm by AlarmRingingService.activeAlarm.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var editingLocationAlarm by remember { mutableStateOf<LocationAlarmEntity?>(null) }
    var showLocationEditor by remember { mutableStateOf(false) }

    var showBackgroundLocationRationale by remember { mutableStateOf(false) }
    var showSos by remember { mutableStateOf(false) }
    var dialerUnavailable by remember { mutableStateOf(false) }

    val addDestination: () -> Unit = {
        editingLocationAlarm = null
        showLocationEditor = true
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val foregroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(state.statusBannerMessage) {
        val msg = state.statusBannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val requestForegroundLocation: () -> Unit = {
        foregroundLocationLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    val requestBackgroundLocation: () -> Unit = {
        if (!state.permissions.hasAnyLocationPermission) {
            requestForegroundLocation()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            showBackgroundLocationRationale = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = state.activeTab == WakeMeTab.LOCATION_ALARMS,
                    onClick = { viewModel.selectTab(WakeMeTab.LOCATION_ALARMS) },
                    icon = { Icon(Icons.Outlined.LocationOn, contentDescription = "Destinations") },
                    label = { Text("Destinations") }
                )
                NavigationBarItem(
                    selected = state.activeTab == WakeMeTab.SETTINGS,
                    onClick = { viewModel.selectTab(WakeMeTab.SETTINGS) },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("WakeMe", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Destination wake-up", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { showSos = true }) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(6.dp))
                    Text("SOS", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }

            activeAlarm?.let { ringing ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Alarm ringing: ${ringing.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = ringing.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { viewModel.stopActiveAlarm() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Outlined.AlarmOff, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }
            }

            val missingCritical = when {
                !state.permissions.postNotificationsGranted ->
                    "Notifications disabled — wake alerts may not appear" to requestNotifications

                state.activeTab == WakeMeTab.LOCATION_ALARMS && !state.permissions.hasAnyLocationPermission ->
                    "Location permission required to monitor GPS stops" to requestForegroundLocation

                else -> null
            }

            if (missingCritical != null) {
                PermissionWarningBanner(
                    message = missingCritical.first,
                    onFixClick = missingCritical.second
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when (state.activeTab) {
                    WakeMeTab.LOCATION_ALARMS -> LocationAlarmsScreen(
                        alarms = state.locationAlarms,
                        trackingState = state.trackingState,
                        onToggleAlarm = { alarm, enabled ->
                            if (enabled && !state.permissions.hasAnyLocationPermission) {
                                requestForegroundLocation()
                            } else {
                                viewModel.toggleLocationAlarm(alarm, enabled)
                            }
                        },
                        onEditAlarm = { alarm ->
                            editingLocationAlarm = alarm
                            showLocationEditor = true
                        },
                        onDeleteAlarm = { alarm ->
                            viewModel.deleteLocationAlarm(alarm)
                        },
                        onAddAlarm = addDestination
                    )

                    WakeMeTab.SETTINGS -> SettingsScreen(
                        settings = state.settings,
                        permissions = state.permissions,
                        onSetDefaultSnooze = viewModel::setDefaultSnoozeMinutes,
                        onSetDefaultRadius = viewModel::setDefaultRadiusMeters,
                        onSetGradualFadeSeconds = viewModel::setGradualFadeSeconds,
                        onSetHighPrecisionGps = viewModel::setHighPrecisionGps,
                        onSetLightMode = viewModel::setLightMode,
                        onRequestNotifications = requestNotifications,
                        onRequestForegroundLocation = requestForegroundLocation,
                        onRequestBackgroundLocation = requestBackgroundLocation,
                        onRequestFullScreenIntent = {
                            runCatching {
                                settingsLauncher.launch(
                                    PermissionHelper.fullScreenIntentSettingsIntent(context)
                                )
                            }
                        },
                        onRequestExactAlarms = {
                            runCatching {
                                settingsLauncher.launch(
                                    PermissionHelper.exactAlarmSettingsIntent(context)
                                )
                            }
                        },
                        onRequestIgnoreBatteryOptimizations = {
                            runCatching {
                                settingsLauncher.launch(
                                    PermissionHelper.batteryOptimizationSettingsIntent(context)
                                )
                            }.onFailure {
                                runCatching {
                                    settingsLauncher.launch(PermissionHelper.appDetailsIntent(context))
                                }
                            }
                        },
                        onOpenAppSettings = {
                            settingsLauncher.launch(PermissionHelper.appDetailsIntent(context))
                        },
                        onTestAlarm = { challenge -> viewModel.triggerTestAlarm(challenge) }
                    )
                }
            }
        }
    }

    if (showLocationEditor) {
        val currentGps = if (state.trackingState.currentLatitude != null && state.trackingState.currentLongitude != null) {
            state.trackingState.currentLatitude!! to state.trackingState.currentLongitude!!
        } else {
            null
        }
        LocationAlarmEditorSheet(
            initialAlarm = editingLocationAlarm,
            userLocation = currentGps,
            defaultRadiusMeters = state.settings.defaultRadiusMeters,
            defaultSnoozeMinutes = state.settings.defaultSnoozeMinutes,
            onResolveCurrentGps = viewModel::resolveCurrentCoordinates,
            onGeocodeAddress = viewModel::geocodeAddress,
            onSearchAddressSuggestions = viewModel::searchAddressSuggestions,
            onDismiss = { showLocationEditor = false },
            onSave = { alarm ->
                if (alarm.isEnabled && !state.permissions.hasAnyLocationPermission) {
                    viewModel.saveLocationAlarm(alarm.copy(isEnabled = false))
                    requestForegroundLocation()
                } else {
                    viewModel.saveLocationAlarm(alarm)
                }
                showLocationEditor = false
            }
        )
    }

    if (showSos) {
        AlertDialog(
            onDismissRequest = { showSos = false },
            title = { Text("Emergency help") },
            text = { Text("Open your phone dialer to choose a number. WakeMe will not place a call or share your location.") },
            confirmButton = {
                TextButton(onClick = {
                    showSos = false
                    dialerUnavailable = runCatching {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")))
                    }.isFailure
                }) { Text("Open dialer") }
            },
            dismissButton = { TextButton(onClick = { showSos = false }) { Text("Cancel") } }
        )
    }
    if (dialerUnavailable) {
        AlertDialog(
            onDismissRequest = { dialerUnavailable = false },
            title = { Text("Dialer unavailable") },
            text = { Text("This device does not have a phone dialer available.") },
            confirmButton = { TextButton(onClick = { dialerUnavailable = false }) { Text("OK") } }
        )
    }

    if (showBackgroundLocationRationale) {
        AlertDialog(
            onDismissRequest = { showBackgroundLocationRationale = false },
            title = { Text("Allow Background Location") },
            text = {
                Text(
                    "To wake you reliably when your screen is locked or WakeMe is minimized during a commute, select \"Allow all the time\" on the next permission screen."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackgroundLocationRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    }
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundLocationRationale = false }) {
                    Text("Not now")
                }
            }
        )
    }
}

@Composable
private fun PermissionWarningBanner(
    message: String,
    onFixClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = AmberGlow.copy(alpha = 0.14f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = AmberGlow
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(onClick = onFixClick) {
                Text("Fix", color = AmberGlow, fontWeight = FontWeight.Bold)
            }
        }
    }
}
