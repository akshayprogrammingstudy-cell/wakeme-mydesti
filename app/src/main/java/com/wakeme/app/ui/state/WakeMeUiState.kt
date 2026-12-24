package com.wakeme.app.ui.state

import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.data.preferences.UserSettings
import com.wakeme.app.data.repository.LocationTrackingState
import com.wakeme.app.util.PermissionSnapshot

enum class WakeMeTab {
    LOCATION_ALARMS,
    SETTINGS
}

data class WakeMeUiState(
    val activeTab: WakeMeTab = WakeMeTab.LOCATION_ALARMS,
    val locationAlarms: List<LocationAlarmEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val trackingState: LocationTrackingState = LocationTrackingState(),
    val permissions: PermissionSnapshot = PermissionSnapshot(
        postNotificationsGranted = true,
        fineLocationGranted = false,
        coarseLocationGranted = false,
        backgroundLocationGranted = false,
        fullScreenIntentGranted = true,
        ignoringBatteryOptimizations = true
    ),
    val statusBannerMessage: String? = null
)
