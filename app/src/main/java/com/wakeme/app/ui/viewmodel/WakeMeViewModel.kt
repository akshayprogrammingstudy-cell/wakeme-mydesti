package com.wakeme.app.ui.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wakeme.app.WakeMeApplication
import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.data.remote.NominatimGeocoder
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.domain.model.PlaceSuggestion
import com.wakeme.app.domain.model.DestinationArrivalPolicy
import com.wakeme.app.service.AlarmRingingService
import com.wakeme.app.service.LocationTrackingService
import com.wakeme.app.ui.state.WakeMeTab
import com.wakeme.app.ui.state.WakeMeUiState
import com.wakeme.app.util.PermissionHelper
import com.wakeme.app.util.PermissionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import java.util.Locale

class WakeMeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as WakeMeApplication
    private val alarmRepo = app.container.alarmRepository
    private val settingsRepo = app.container.settingsRepository
    private val addressSearchGeneration = AtomicInteger(0)

    private val activeTab = MutableStateFlow(WakeMeTab.LOCATION_ALARMS)
    private val permissionSnapshot = MutableStateFlow(PermissionHelper.snapshot(application))
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<WakeMeUiState> = combine(
        alarmRepo.locationAlarms,
        settingsRepo.settings,
        alarmRepo.trackingState,
        permissionSnapshot,
        activeTab,
        statusMessage
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val locationAlarms = values[0] as List<LocationAlarmEntity>
        WakeMeUiState(
            activeTab = values[4] as WakeMeTab,
            locationAlarms = locationAlarms,
            settings = values[1] as com.wakeme.app.data.preferences.UserSettings,
            trackingState = values[2] as com.wakeme.app.data.repository.LocationTrackingState,
            permissions = values[3] as PermissionSnapshot,
            statusBannerMessage = values[5] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = WakeMeUiState(permissions = permissionSnapshot.value)
    )

    fun selectTab(tab: WakeMeTab) {
        activeTab.value = tab
    }

    fun refreshPermissions() {
        permissionSnapshot.value = PermissionHelper.snapshot(app)
        syncLocationTracking()
    }

    fun clearBanner() {
        statusMessage.value = null
    }

    fun saveLocationAlarm(alarm: LocationAlarmEntity) {
        viewModelScope.launch {
            alarmRepo.saveLocationAlarm(alarm)
            syncLocationTracking()
            statusMessage.value = if (alarm.isEnabled) {
                "GPS Sentinel armed for ${alarm.name}"
            } else {
                "Destination saved paused"
            }
        }
    }

    fun toggleLocationAlarm(alarm: LocationAlarmEntity, enabled: Boolean) {
        viewModelScope.launch {
            alarmRepo.setLocationAlarmEnabled(alarm.id, enabled)
            syncLocationTracking()
            statusMessage.value = if (enabled) {
                "GPS Sentinel armed for ${alarm.name}"
            } else {
                "${alarm.name} paused"
            }
        }
    }

    fun deleteLocationAlarm(alarm: LocationAlarmEntity) {
        viewModelScope.launch {
            alarmRepo.deleteLocationAlarm(alarm)
            syncLocationTracking()
            statusMessage.value = "Destination alarm deleted"
        }
    }

    fun syncLocationTracking() {
        viewModelScope.launch {
            val hasArmed = alarmRepo.getEnabledLocationAlarms().isNotEmpty()
            LocationTrackingService.sync(app, hasArmed)
        }
    }

    fun setUse24HourFormat(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setUse24HourFormat(enabled) }
    }

    fun setDefaultSnoozeMinutes(minutes: Int) {
        viewModelScope.launch { settingsRepo.setDefaultSnoozeMinutes(minutes) }
    }

    fun setDefaultRadiusMeters(meters: Int) {
        viewModelScope.launch { settingsRepo.setDefaultRadiusMeters(meters) }
    }

    fun setGradualFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setGradualFadeSeconds(seconds) }
    }

    fun setHighPrecisionGps(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setHighPrecisionGps(enabled)
            syncLocationTracking()
        }
    }

    fun setLightMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLightMode(enabled) }
    }

    fun triggerTestAlarm(challengeType: ChallengeType = ChallengeType.NONE) {
        val intent = Intent(app, AlarmRingingService::class.java).apply {
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, 9999L)
            putExtra(AlarmRingingService.EXTRA_TITLE, "WakeMe Preview")
            putExtra(AlarmRingingService.EXTRA_SUBTITLE, "Testing wake-up audio, vibration & screen")
            putExtra(AlarmRingingService.EXTRA_IS_LOCATION, false)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, 5)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE, challengeType.name)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, true)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, true)
        }
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopActiveAlarm() {
        AlarmRingingService.stop(app)
        statusMessage.value = "Alarm stopped"
    }

    @SuppressLint("MissingPermission")
    fun resolveCurrentCoordinates(onResult: (Pair<Double, Double>?, String?) -> Unit) {
        val perms = PermissionHelper.snapshot(app)
        if (!perms.hasAnyLocationPermission) {
            onResult(null, "Grant Location permission first to read current GPS.")
            return
        }
        val manager = app.getSystemService(LocationManager::class.java)
        if (manager == null) {
            onResult(null, "Location service unavailable on this device.")
            return
        }

        // First check if we have a recent, accurate cached fix for instant response.
        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
        val recentBest: Location? = candidates.filter {
            DestinationArrivalPolicy.isRecent(
                (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000
            ) && it.hasAccuracy()
        }.minByOrNull { it.accuracy }
        if (recentBest != null) {
            onResult(recentBest.latitude to recentBest.longitude, null)
            return
        }

        val enabledProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                LocationManager.FUSED_PROVIDER in manager.allProviders &&
                runCatching { manager.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
            listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).forEach { provider ->
                if (provider in manager.allProviders &&
                    runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
                ) {
                    add(provider)
                }
            }
        }
        if (enabledProviders.isEmpty()) {
            onResult(null, "Turn on device Location / GPS, or tap the map to choose a spot.")
            return
        }

        // Race all enabled providers (fused/network/GPS) so indoors locks fast instead of hanging on GPS only.
        viewModelScope.launch {
            val fresh = withTimeoutOrNull(10_000L) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val finished = java.util.concurrent.atomic.AtomicInteger(0)
                    val total = enabledProviders.size
                    val signals = mutableListOf<CancellationSignal>()
                    val listeners = mutableListOf<LocationListener>()

                    fun report(location: Location?) {
                        if (!continuation.isActive) return
                        if (location != null) {
                            signals.forEach { runCatching { it.cancel() } }
                            listeners.forEach { runCatching { manager.removeUpdates(it) } }
                            continuation.resume(location)
                        } else if (finished.incrementAndGet() >= total) {
                            continuation.resume(null)
                        }
                    }

                    continuation.invokeOnCancellation {
                        signals.forEach { runCatching { it.cancel() } }
                        listeners.forEach { runCatching { manager.removeUpdates(it) } }
                    }

                    enabledProviders.forEach { provider ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val signal = CancellationSignal()
                            signals.add(signal)
                            val started = runCatching {
                                manager.getCurrentLocation(
                                    provider,
                                    signal,
                                    ContextCompat.getMainExecutor(app)
                                ) { location -> report(location) }
                            }.isSuccess
                            if (!started) report(null)
                        } else {
                            val listener = object : LocationListener {
                                override fun onLocationChanged(location: Location) = report(location)

                                @Deprecated("Deprecated in Java")
                                override fun onStatusChanged(p: String?, status: Int, extras: android.os.Bundle?) = Unit
                                override fun onProviderEnabled(p: String) = Unit
                                override fun onProviderDisabled(p: String) = report(null)
                            }
                            listeners.add(listener)
                            val started = runCatching {
                                @Suppress("DEPRECATION")
                                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                            }.isSuccess
                            if (!started) report(null)
                        }
                    }
                }
            }
            val fallback = fresh ?: candidates.maxByOrNull { it.elapsedRealtimeNanos }
            if (fallback != null) {
                onResult(fallback.latitude to fallback.longitude, null)
            } else {
                onResult(null, "Could not acquire GPS fix yet. Enable Location/Wi-Fi or tap the map directly.")
            }
        }
    }

    fun geocodeAddress(query: String, onResult: (Pair<Double, Double>?, String?) -> Unit) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(null, "Enter a place or address first.")
            return
        }
        viewModelScope.launch {
            val result = queryPlaceSuggestions(trimmed, maxResults = 1).firstOrNull()
            if (result != null) {
                onResult(result.latitude to result.longitude, null)
            } else {
                onResult(null, "Could not find that place. Try a clearer name, tap the map, or enter coordinates.")
            }
        }
    }

    fun searchAddressSuggestions(query: String, onResult: (List<PlaceSuggestion>) -> Unit) {
        val generation = addressSearchGeneration.incrementAndGet()
        val trimmed = query.trim()
        if (trimmed.length < 3) {
            onResult(emptyList())
            return
        }
        viewModelScope.launch {
            val suggestions = queryPlaceSuggestions(trimmed, maxResults = 5)
            if (generation == addressSearchGeneration.get()) onResult(suggestions)
        }
    }

    private suspend fun queryPlaceSuggestions(query: String, maxResults: Int): List<PlaceSuggestion> =
        withContext(Dispatchers.IO) {
            val fromDeviceGeocoder = if (Geocoder.isPresent()) {
                runCatching {
                    val geocoder = Geocoder(app, Locale.getDefault())
                    val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        withTimeoutOrNull(4_000L) {
                            suspendCancellableCoroutine { continuation ->
                                geocoder.getFromLocationName(query, maxResults) { results ->
                                    if (continuation.isActive) continuation.resume(results)
                                }
                            }
                        }.orEmpty()
                    } else {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocationName(query, maxResults).orEmpty()
                    }
                    addresses.mapNotNull { item ->
                        val label = item.getAddressLine(0) ?: item.featureName
                        if (label.isNullOrBlank()) null
                        else PlaceSuggestion(label, item.latitude, item.longitude)
                    }.distinctBy { it.label }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            if (fromDeviceGeocoder.isNotEmpty()) {
                fromDeviceGeocoder
            } else {
                NominatimGeocoder.search(query, maxResults)
            }
        }

}
