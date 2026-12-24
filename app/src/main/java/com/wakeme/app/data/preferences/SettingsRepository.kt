package com.wakeme.app.data.preferences

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readFromPrefs())
    val settings: Flow<UserSettings> = _settings.asStateFlow()

    suspend fun setUse24HourFormat(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_24_HOUR, enabled).apply()
        _settings.value = readFromPrefs()
    }

    suspend fun setDefaultSnoozeMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_DEFAULT_SNOOZE_MINUTES, minutes.coerceIn(1, 30)).apply()
        _settings.value = readFromPrefs()
    }

    suspend fun setDefaultRadiusMeters(meters: Int) {
        prefs.edit().putInt(KEY_DEFAULT_RADIUS_METERS, meters.coerceIn(100, 5000)).apply()
        _settings.value = readFromPrefs()
    }

    suspend fun setGradualFadeSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_GRADUAL_FADE_SECONDS, seconds.coerceIn(0, 60)).apply()
        _settings.value = readFromPrefs()
    }

    suspend fun setHighPrecisionGps(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIGH_PRECISION_GPS, enabled).apply()
        _settings.value = readFromPrefs()
    }

    suspend fun setLightMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIGHT_MODE, enabled).apply()
        _settings.value = readFromPrefs()
    }

    private fun readFromPrefs(): UserSettings = UserSettings(
        use24HourFormat = prefs.getBoolean(KEY_USE_24_HOUR, false),
        defaultSnoozeMinutes = prefs.getInt(KEY_DEFAULT_SNOOZE_MINUTES, 10),
        defaultRadiusMeters = prefs.getInt(KEY_DEFAULT_RADIUS_METERS, 500),
        gradualFadeSeconds = prefs.getInt(KEY_GRADUAL_FADE_SECONDS, 20),
        highPrecisionGps = prefs.getBoolean(KEY_HIGH_PRECISION_GPS, true),
        lightMode = prefs.getBoolean(KEY_LIGHT_MODE, true)
    )

    private companion object {
        const val PREFS_NAME = "wakeme_settings"
        const val KEY_USE_24_HOUR = "use_24_hour"
        const val KEY_DEFAULT_SNOOZE_MINUTES = "default_snooze_minutes"
        const val KEY_DEFAULT_RADIUS_METERS = "default_radius_meters"
        const val KEY_GRADUAL_FADE_SECONDS = "gradual_fade_seconds"
        const val KEY_HIGH_PRECISION_GPS = "high_precision_gps"
        const val KEY_LIGHT_MODE = "light_mode"
    }
}
