package com.wakeme.app.data.repository

data class LocationTrackingState(
    val isTracking: Boolean = false,
    val currentLatitude: Double? = null,
    val currentLongitude: Double? = null,
    val accuracyMeters: Float? = null,
    val armedCount: Int = 0,
    val nearestAlarmName: String? = null,
    val nearestDistanceMeters: Double? = null,
    val lastUpdatedMillis: Long? = null,
    val statusMessage: String = "GPS Sentinel idle"
)
