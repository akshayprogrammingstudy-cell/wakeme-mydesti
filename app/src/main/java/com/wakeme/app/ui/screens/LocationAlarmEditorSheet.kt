package com.wakeme.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.domain.model.DistanceCalculator
import com.wakeme.app.domain.model.LocationType
import com.wakeme.app.domain.model.PlaceSuggestion
import com.wakeme.app.domain.model.TransportMode
import com.wakeme.app.domain.model.suggestLocationType
import com.wakeme.app.domain.model.suggestedRadiusMeters
import com.wakeme.app.ui.components.AlarmSoundPicker
import com.wakeme.app.ui.components.DestinationMapPicker
import com.wakeme.app.ui.components.ToggleRow
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Opens coordinates in an installed map app, falling back to OpenStreetMap in the browser.
 */
fun openCoordinatesInMap(context: Context, latitude: Double, longitude: Double, label: String): Boolean {
    val point = "$latitude,$longitude"
    val cleanLabel = label.ifBlank { "WakeMe Destination" }
    val geoUri = Uri.parse("geo:$point?q=$point(${Uri.encode(cleanLabel)})")
    val openedGeo = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
    }.isSuccess
    if (openedGeo) return true

    val webUri = Uri.parse("https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=16/$latitude/$longitude")
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
    }.isSuccess
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LocationAlarmEditorSheet(
    initialAlarm: LocationAlarmEntity?,
    userLocation: Pair<Double, Double>?,
    defaultRadiusMeters: Int,
    defaultSnoozeMinutes: Int,
    onResolveCurrentGps: (onResult: (Pair<Double, Double>?, String?) -> Unit) -> Unit,
    onGeocodeAddress: (String, onResult: (Pair<Double, Double>?, String?) -> Unit) -> Unit,
    onSearchAddressSuggestions: (String, (List<PlaceSuggestion>) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSave: (LocationAlarmEntity) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(initialAlarm?.name ?: "") }
    var address by remember { mutableStateOf(initialAlarm?.address ?: "") }
    var coordinatesText by remember {
        mutableStateOf(
            if (initialAlarm != null) {
                String.format(Locale.US, "%.5f, %.5f", initialAlarm.latitude, initialAlarm.longitude)
            } else {
                ""
            }
        )
    }
    var radiusMeters by remember {
        mutableFloatStateOf((initialAlarm?.radiusMeters ?: defaultRadiusMeters).coerceIn(100, 5000).toFloat())
    }
    var challengeType by remember { mutableStateOf(initialAlarm?.challengeType ?: ChallengeType.NONE) }
    var vibrate by remember { mutableStateOf(initialAlarm?.vibrate ?: true) }
    var gradualVolume by remember { mutableStateOf(initialAlarm?.gradualVolume ?: true) }
    var soundUri by remember { mutableStateOf(initialAlarm?.soundUri) }
    var snoozeMinutes by remember { mutableStateOf(initialAlarm?.snoozeMinutes ?: defaultSnoozeMinutes) }
    var locationType by remember { mutableStateOf(initialAlarm?.locationType ?: LocationType.CUSTOM) }
    var transportMode by remember { mutableStateOf(initialAlarm?.transportMode ?: TransportMode.OTHER) }
    var helperError by remember { mutableStateOf<String?>(null) }
    var placeSuggestions by remember { mutableStateOf(emptyList<PlaceSuggestion>()) }
    var selectedAddress by remember { mutableStateOf(initialAlarm?.address) }
    var isLocatingGps by remember { mutableStateOf(false) }
    var isSearchingPlace by remember { mutableStateOf(false) }
    var showFullscreenMap by remember { mutableStateOf(false) }
    var liveGpsPoint by remember { mutableStateOf(userLocation) }

    val parsedCoordinates = DistanceCalculator.parseCoordinates(coordinatesText)
    val roundedRadius = ((radiusMeters / 50f).roundToInt() * 50).coerceIn(100, 5000)

    LaunchedEffect(userLocation) {
        if (userLocation != null) liveGpsPoint = userLocation
    }

    LaunchedEffect(address) {
        if (address.trim().length < 3 || address == selectedAddress) {
            placeSuggestions = emptyList()
        } else {
            delay(350)
            val searchedAddress = address
            onSearchAddressSuggestions(searchedAddress) {
                if (address == searchedAddress) placeSuggestions = it
            }
        }
    }

    val fetchCurrentGps: () -> Unit = {
        if (!isLocatingGps) {
            helperError = null
            isLocatingGps = true
            onResolveCurrentGps { coords, err ->
                isLocatingGps = false
                if (coords != null) {
                    liveGpsPoint = coords
                    coordinatesText = String.format(
                        Locale.US,
                        "%.5f, %.5f",
                        coords.first,
                        coords.second
                    )
                } else {
                    helperError = err
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (initialAlarm == null) "Set a destination" else "Edit destination",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                "Pick your stop on the map or search an address, then set how early to wake up.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Stop / Destination Name") },
                placeholder = { Text("e.g., Union Station") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            val suggestedType = suggestLocationType("$name $address")
            if (suggestedType != null && suggestedType != locationType) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("Suggested from your text", style = MaterialTheme.typography.labelLarge)
                FilterChip(
                    selected = false,
                    onClick = { locationType = suggestedType },
                    label = { Text(suggestedType.label) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text("Destination type", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LocationType.entries.forEach { type ->
                    FilterChip(
                        selected = locationType == type,
                        onClick = { locationType = type },
                        label = { Text(type.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text("Mode of transport", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TransportMode.entries.forEach { mode ->
                    FilterChip(
                        selected = transportMode == mode,
                        onClick = { transportMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = address,
                onValueChange = {
                    address = it
                    selectedAddress = null
                    placeSuggestions = emptyList()
                },
                label = { Text("Address or Landmark") },
                placeholder = { Text("Type a place or address for suggestions") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            placeSuggestions.take(5).forEach { suggestion ->
                TextButton(
                    onClick = {
                        address = suggestion.label
                        selectedAddress = suggestion.label
                        coordinatesText = String.format(
                            Locale.US,
                            "%.5f, %.5f",
                            suggestion.latitude,
                            suggestion.longitude
                        )
                        placeSuggestions = emptyList()
                        helperError = null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(suggestion.label, modifier = Modifier.fillMaxWidth())
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = fetchCurrentGps,
                    enabled = !isLocatingGps,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLocatingGps) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.MyLocation, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isLocatingGps) "Locating…" else "Current GPS")
                }

                OutlinedButton(
                    onClick = {
                        if (isSearchingPlace) return@OutlinedButton
                        helperError = null
                        val query = address.ifBlank { name }
                        isSearchingPlace = true
                        onGeocodeAddress(query) { coords, err ->
                            isSearchingPlace = false
                            if (coords != null) {
                                coordinatesText = String.format(
                                    Locale.US,
                                    "%.5f, %.5f",
                                    coords.first,
                                    coords.second
                                )
                                placeSuggestions = emptyList()
                            } else {
                                helperError = err
                            }
                        }
                    },
                    enabled = !isSearchingPlace,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSearchingPlace) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSearchingPlace) "Searching…" else "Find Place")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            DestinationMapPicker(
                selectedPoint = parsedCoordinates,
                userLocation = liveGpsPoint,
                radiusMeters = roundedRadius,
                onSelectPoint = { lat, lng ->
                    coordinatesText = String.format(Locale.US, "%.5f, %.5f", lat, lng)
                    helperError = null
                },
                onCenterGps = fetchCurrentGps,
                onExpand = { showFullscreenMap = true },
                onOpenExternal = parsedCoordinates?.let { coords ->
                    {
                        val opened = openCoordinatesInMap(
                            context,
                            coords.first,
                            coords.second,
                            name.ifBlank { address }
                        )
                        if (!opened) helperError = "No map app or browser is available on this device."
                    }
                },
                mapHeight = 240.dp
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = coordinatesText,
                onValueChange = {
                    coordinatesText = it
                    helperError = null
                },
                label = { Text("Coordinates (lat, lng)") },
                placeholder = { Text("e.g., 37.7749, -122.4194") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (parsedCoordinates != null) {
                TextButton(onClick = {
                    val opened = openCoordinatesInMap(
                        context,
                        parsedCoordinates.first,
                        parsedCoordinates.second,
                        name.ifBlank { address }
                    )
                    if (!opened) helperError = "No map app or browser is available on this device."
                }) { Text("Open selected point in map app") }
            }

            if (helperError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = helperError.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Wake-Up Radius: ${DistanceCalculator.formatDistance(roundedRadius.toDouble())}",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "For faster journeys, choose a larger radius to allow time to get ready.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (transportMode != TransportMode.OTHER && roundedRadius != transportMode.suggestedRadiusMeters()) {
                TextButton(onClick = { radiusMeters = transportMode.suggestedRadiusMeters().toFloat() }) {
                    Text("Use suggested ${DistanceCalculator.formatDistance(transportMode.suggestedRadiusMeters().toDouble())} radius")
                }
            }
            Slider(
                value = radiusMeters.coerceIn(100f, 5000f),
                onValueChange = { radiusMeters = it },
                valueRange = 100f..5000f
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text("Dismiss Challenge", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChallengeType.entries.forEach { type ->
                    FilterChip(
                        selected = challengeType == type,
                        onClick = { challengeType = type },
                        label = { Text(type.displayName) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Snooze duration", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15).forEach { minutes ->
                    FilterChip(
                        selected = snoozeMinutes == minutes,
                        onClick = { snoozeMinutes = minutes },
                        label = { Text("$minutes min") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            ToggleRow(
                title = "Vibration",
                subtitle = "Vibrate continuously upon entering destination radius",
                checked = vibrate,
                onCheckedChange = { vibrate = it }
            )
            ToggleRow(
                title = "Gradual volume fade-in",
                subtitle = "Ramp alarm audio smoothly on arrival",
                checked = gradualVolume,
                onCheckedChange = { gradualVolume = it }
            )

            Spacer(modifier = Modifier.height(16.dp))
            AlarmSoundPicker(soundUri = soundUri, onSoundUriChange = { soundUri = it })

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val parsed = DistanceCalculator.parseCoordinates(coordinatesText)
                        if (parsed == null) {
                            helperError = "Tap the map or enter valid latitude, longitude (e.g., 37.7749, -122.4194)."
                            return@Button
                        }
                        val cleanName = name.trim().ifBlank {
                            address.trim().ifBlank { "Destination Stop" }
                        }
                        val entity = LocationAlarmEntity(
                            id = initialAlarm?.id ?: 0L,
                            name = cleanName,
                            address = address.trim(),
                            latitude = parsed.first,
                            longitude = parsed.second,
                            radiusMeters = roundedRadius,
                            isEnabled = initialAlarm?.isEnabled ?: true,
                            vibrate = vibrate,
                            gradualVolume = gradualVolume,
                            challengeType = challengeType,
                            soundUri = soundUri,
                            snoozeMinutes = snoozeMinutes,
                            locationType = locationType,
                            transportMode = transportMode,
                            lastDistanceMeters = if (initialAlarm != null && initialAlarm.latitude == parsed.first &&
                                initialAlarm.longitude == parsed.second
                            ) initialAlarm.lastDistanceMeters else null,
                            triggeredAt = initialAlarm?.triggeredAt,
                            createdAt = initialAlarm?.createdAt ?: System.currentTimeMillis()
                        )
                        onSave(entity)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (initialAlarm == null) "Arm destination" else "Save changes")
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showFullscreenMap) {
        Dialog(
            onDismissRequest = { showFullscreenMap = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Pick destination on map", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Radius: ${DistanceCalculator.formatDistance(roundedRadius.toDouble())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { showFullscreenMap = false }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close fullscreen map")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    DestinationMapPicker(
                        selectedPoint = parsedCoordinates,
                        userLocation = liveGpsPoint,
                        radiusMeters = roundedRadius,
                        onSelectPoint = { lat, lng ->
                            coordinatesText = String.format(Locale.US, "%.5f, %.5f", lat, lng)
                            helperError = null
                        },
                        onCenterGps = fetchCurrentGps,
                        onOpenExternal = parsedCoordinates?.let { coords ->
                            {
                                openCoordinatesInMap(
                                    context,
                                    coords.first,
                                    coords.second,
                                    name.ifBlank { address }
                                )
                            }
                        },
                        mapHeight = 520.dp,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = coordinatesText.ifBlank { "Tap the map to select coordinates" },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { showFullscreenMap = false }) {
                                Text("Done")
                            }
                        }
                    }
                }
            }
        }
    }
}
