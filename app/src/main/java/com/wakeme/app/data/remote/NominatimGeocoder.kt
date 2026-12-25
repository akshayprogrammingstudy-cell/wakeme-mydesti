package com.wakeme.app.data.remote

import com.wakeme.app.domain.model.PlaceSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fallback geocoder backed by Photon (Komoot/OSM) for fast fuzzy autocomplete,
 * falling back to OpenStreetMap Nominatim if Photon returns no matches.
 */
object NominatimGeocoder {
    private const val PHOTON_ENDPOINT = "https://photon.komoot.io/api/"
    private const val NOMINATIM_ENDPOINT = "https://nominatim.openstreetmap.org/search"
    private const val USER_AGENT = "WakeMeAndroidApp/1.0 (com.wakeme.app)"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 6_000

    suspend fun search(query: String, limit: Int = 5): List<PlaceSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val safeLimit = limit.coerceIn(1, 10)

        val photonResults = searchPhoton(trimmed, safeLimit)
        if (photonResults.isNotEmpty()) return@withContext photonResults

        searchNominatim(trimmed, safeLimit)
    }

    private fun searchPhoton(query: String, limit: Int): List<PlaceSuggestion> {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
            val url = URL("$PHOTON_ENDPOINT?q=$encoded&limit=$limit")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
            val results = mutableListOf<PlaceSuggestion>()
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

                val props = feature.optJSONObject("properties") ?: continue
                val parts = listOfNotNull(
                    props.optString("name").takeIf { it.isNotBlank() },
                    props.optString("street").takeIf { it.isNotBlank() },
                    props.optString("city").takeIf { it.isNotBlank() },
                    props.optString("state").takeIf { it.isNotBlank() },
                    props.optString("country").takeIf { it.isNotBlank() }
                ).distinct()
                val label = parts.joinToString(", ")
                if (label.isNotBlank()) {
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

    private fun searchNominatim(query: String, limit: Int): List<PlaceSuggestion> {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
            val url = URL("$NOMINATIM_ENDPOINT?q=$encoded&format=json&addressdetails=0&limit=$limit")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return emptyList()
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
