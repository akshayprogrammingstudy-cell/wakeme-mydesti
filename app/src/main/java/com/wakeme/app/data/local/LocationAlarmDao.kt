package com.wakeme.app.data.local

import android.content.ContentValues
import android.database.Cursor
import com.wakeme.app.domain.model.ChallengeType
import com.wakeme.app.domain.model.LocationType
import com.wakeme.app.domain.model.TransportMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class LocationAlarmDao(private val dbHelper: WakeMeDatabase) {

    private val alarmsFlow = MutableStateFlow(queryAllSync())

    fun observeAll(): Flow<List<LocationAlarmEntity>> = alarmsFlow.asStateFlow()

    suspend fun getEnabledAlarms(): List<LocationAlarmEntity> = withContext(Dispatchers.IO) {
        queryAllSync().filter { it.isEnabled }
    }

    suspend fun getById(id: Long): LocationAlarmEntity? = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.query(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            null,
            "id = ?",
            arrayOf(id.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) readRow(cursor) else null
        }
    }

    suspend fun insert(alarm: LocationAlarmEntity): Long = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val id = db.insertOrThrow(WakeMeDatabase.TABLE_LOCATION_ALARMS, null, toValues(alarm))
        refresh()
        id
    }

    suspend fun update(alarm: LocationAlarmEntity) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.update(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            toValues(alarm),
            "id = ?",
            arrayOf(alarm.id.toString())
        )
        refresh()
    }

    suspend fun delete(alarm: LocationAlarmEntity) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            "id = ?",
            arrayOf(alarm.id.toString())
        )
        refresh()
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_enabled", if (enabled) 1 else 0)
            if (enabled) {
                putNull("triggered_at")
                putNull("last_distance_meters")
            }
        }
        db.update(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
        refresh()
    }

    suspend fun updateDistance(id: Long, distanceMeters: Double) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("last_distance_meters", distanceMeters)
        }
        db.update(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
        refresh()
    }

    suspend fun markTriggered(id: Long, triggeredAt: Long) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_enabled", 0)
            put("triggered_at", triggeredAt)
        }
        val changed = db.update(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            values,
            "id = ? AND is_enabled = 1",
            arrayOf(id.toString())
        )
        refresh()
        changed > 0
    }

    private fun refresh() {
        alarmsFlow.value = queryAllSync()
    }

    private fun queryAllSync(): List<LocationAlarmEntity> {
        val db = dbHelper.readableDatabase
        val items = mutableListOf<LocationAlarmEntity>()
        db.query(
            WakeMeDatabase.TABLE_LOCATION_ALARMS,
            null,
            null,
            null,
            null,
            null,
            "is_enabled DESC, created_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                items.add(readRow(cursor))
            }
        }
        return items
    }

    private fun toValues(alarm: LocationAlarmEntity): ContentValues = ContentValues().apply {
        put("name", alarm.name)
        put("address", alarm.address)
        put("latitude", alarm.latitude)
        put("longitude", alarm.longitude)
        put("radius_meters", alarm.radiusMeters)
        put("is_enabled", if (alarm.isEnabled) 1 else 0)
        put("vibrate", if (alarm.vibrate) 1 else 0)
        put("gradual_volume", if (alarm.gradualVolume) 1 else 0)
        put("challenge_type", alarm.challengeType.name)
        put("sound_uri", alarm.soundUri)
        put("snooze_minutes", alarm.snoozeMinutes)
        put("location_type", alarm.locationType.name)
        put("transport_mode", alarm.transportMode.name)
        if (alarm.lastDistanceMeters != null) {
            put("last_distance_meters", alarm.lastDistanceMeters)
        } else {
            putNull("last_distance_meters")
        }
        if (alarm.triggeredAt != null) {
            put("triggered_at", alarm.triggeredAt)
        } else {
            putNull("triggered_at")
        }
        put("created_at", alarm.createdAt)
    }

    private fun readRow(cursor: Cursor): LocationAlarmEntity {
        val challengeRaw = cursor.getString(cursor.getColumnIndexOrThrow("challenge_type"))
        val challenge = ChallengeType.entries.firstOrNull { it.name == challengeRaw }
            ?: ChallengeType.NONE
        val soundIdx = cursor.getColumnIndexOrThrow("sound_uri")
        val distIdx = cursor.getColumnIndexOrThrow("last_distance_meters")
        val trigIdx = cursor.getColumnIndexOrThrow("triggered_at")
        return LocationAlarmEntity(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
            address = cursor.getString(cursor.getColumnIndexOrThrow("address")),
            latitude = cursor.getDouble(cursor.getColumnIndexOrThrow("latitude")),
            longitude = cursor.getDouble(cursor.getColumnIndexOrThrow("longitude")),
            radiusMeters = cursor.getInt(cursor.getColumnIndexOrThrow("radius_meters")),
            isEnabled = cursor.getInt(cursor.getColumnIndexOrThrow("is_enabled")) == 1,
            vibrate = cursor.getInt(cursor.getColumnIndexOrThrow("vibrate")) == 1,
            gradualVolume = cursor.getInt(cursor.getColumnIndexOrThrow("gradual_volume")) == 1,
            challengeType = challenge,
            soundUri = if (cursor.isNull(soundIdx)) null else cursor.getString(soundIdx),
            snoozeMinutes = cursor.getInt(cursor.getColumnIndexOrThrow("snooze_minutes")),
            locationType = LocationType.entries.firstOrNull {
                it.name == cursor.getString(cursor.getColumnIndexOrThrow("location_type"))
            } ?: LocationType.CUSTOM,
            transportMode = TransportMode.entries.firstOrNull {
                it.name == cursor.getString(cursor.getColumnIndexOrThrow("transport_mode"))
            } ?: TransportMode.OTHER,
            lastDistanceMeters = if (cursor.isNull(distIdx)) null else cursor.getDouble(distIdx),
            triggeredAt = if (cursor.isNull(trigIdx)) null else cursor.getLong(trigIdx),
            createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
        )
    }
}
