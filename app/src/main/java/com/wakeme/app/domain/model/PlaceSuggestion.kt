package com.wakeme.app.domain.model

data class LocationPollingSettings(val intervalMillis: Long, val minimumDistanceMeters: Float)

object LocationPollingPolicy {
    fun forTransportModes(
        modes: Collection<TransportMode>,
        highPrecision: Boolean
    ): LocationPollingSettings = when {
        modes.any { it == TransportMode.BUS || it == TransportMode.TRAIN } ->
            LocationPollingSettings(3_000L, 5f)
        modes.any { it == TransportMode.WALKING || it == TransportMode.CYCLING } ->
            LocationPollingSettings(5_000L, 10f)
        highPrecision -> LocationPollingSettings(3_000L, 5f)
        else -> LocationPollingSettings(10_000L, 25f)
    }
}

data class PlaceSuggestion(
    val label: String,
    val latitude: Double,
    val longitude: Double
)
