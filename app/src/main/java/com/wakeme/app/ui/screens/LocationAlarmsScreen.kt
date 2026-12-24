package com.wakeme.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.data.repository.LocationTrackingState
import com.wakeme.app.domain.model.DistanceCalculator

@Composable
fun LocationAlarmsScreen(
    alarms: List<LocationAlarmEntity>,
    trackingState: LocationTrackingState,
    onToggleAlarm: (LocationAlarmEntity, Boolean) -> Unit,
    onEditAlarm: (LocationAlarmEntity) -> Unit,
    onDeleteAlarm: (LocationAlarmEntity) -> Unit,
    onAddAlarm: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by rememberSaveable { mutableStateOf("All") }
    var pendingDelete by remember { mutableStateOf<LocationAlarmEntity?>(null) }
    val context = LocalContext.current
    val armed = alarms.count { it.isEnabled }
    val visible = alarms.filter {
        when (filter) {
            "Armed" -> it.isEnabled
            "Paused" -> !it.isEnabled
            else -> true
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.MyLocation, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (trackingState.isTracking) "GPS monitoring" else "Destination overview",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        when {
                            trackingState.isTracking -> trackingState.statusMessage
                            armed > 0 -> "Monitoring is not active. Check location access and device location."
                            else -> "Set a destination and WakeMe will alert you as you approach."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "$armed armed · ${alarms.size - armed} paused",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Button(onClick = onAddAlarm) { Text("Add destination") }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your destinations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Armed", "Paused").forEach { option ->
                        FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option) })
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (alarms.isEmpty()) "No destinations yet" else "No $filter destinations",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (alarms.isEmpty()) "Try a station, campus, workplace, or a custom stop."
                            else "Choose another filter to see your saved stops.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (alarms.isEmpty()) TextButton(onClick = onAddAlarm) { Text("Set your first destination") }
                    }
                }
            }
        }
        items(visible, key = { it.id }) { alarm ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onEditAlarm(alarm) },
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.LocationOn, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(alarm.name, style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(alarm.address.ifBlank { "Custom coordinates" },
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = alarm.isEnabled, onCheckedChange = { onToggleAlarm(alarm, it) })
                    }
                    Text("${alarm.locationType.label} · ${alarm.transportMode.label}",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Wake radius ${DistanceCalculator.formatDistance(alarm.radiusMeters.toDouble())}" +
                            (if (alarm.isEnabled && alarm.lastDistanceMeters != null)
                                " · ${DistanceCalculator.formatDistance(alarm.lastDistanceMeters)} away" else ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (alarm.isEnabled) "Armed" else "Paused",
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = {
                            openCoordinatesInMap(context, alarm.latitude, alarm.longitude, alarm.name)
                        }) {
                            Icon(Icons.Outlined.Map, contentDescription = "View ${alarm.name} on map")
                        }
                        TextButton(onClick = { onEditAlarm(alarm) }) { Text("Edit") }
                        IconButton(onClick = { pendingDelete = alarm }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete ${alarm.name}")
                        }
                    }
                }
            }
        }
    }
    pendingDelete?.let { alarm ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete destination?") },
            text = { Text("Remove ${alarm.name} from your saved destinations?") },
            confirmButton = { TextButton(onClick = { onDeleteAlarm(alarm); pendingDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}
