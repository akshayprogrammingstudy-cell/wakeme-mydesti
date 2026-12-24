package com.wakeme.app.data.preferences

data class UserSettings(
    val use24HourFormat: Boolean = false,
    val defaultSnoozeMinutes: Int = 10,
    val defaultRadiusMeters: Int = 500,
    val gradualFadeSeconds: Int = 20,
    val highPrecisionGps: Boolean = true,
    val lightMode: Boolean = true
)
