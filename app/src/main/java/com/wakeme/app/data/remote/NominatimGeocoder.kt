package com.wakeme.app.data.remote

import com.wakeme.app.domain.model.PlaceSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fallback geocoder backed by OpenStreetMap Nominatim so place search works
 * even on devices/emulators without Google Play Services Geocoder.
 */
object NominatimGeocoder {
    private const val ENDPOINT = "https://nominatim.openstreetmap.org/search"
    private const val USER_AGENT = "WakeMeAndroidApp/1.0 (com.wakeme.app)"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 6_000

    suspend fun search(query: String, limit: Int = 5): List<PlaceSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        var connection: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
            val url = URL("$ENDPOINT?q=$encoded&format=json&addressdetails=0&limit=${limit.coerceIn(1, 10)}")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) {
                return@withContext emptyList()
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(body)
            val results = mutableListOf<PlaceSuggestion>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val label = obj.optString("display_name").trim()
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                if (label.isNotEmpty() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    results.add(PlaceSuggestion(label = label, latitude = lat, longitude = lon))
                }
            }
            results.distinctBy { it.label }
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }
}
