package com.wakeme.app.data.local

import android.content.ContentValues
import android.database.Cursor
import com.wakeme.app.domain.model.ChallengeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class TimeAlarmDao(private val dbHelper: WakeMeDatabase) {

    private val alarmsFlow = MutableStateFlow(queryAllSync())

    fun observeAll(): Flow<List<TimeAlarmEntity>> = alarmsFlow.asStateFlow()

    suspend fun getEnabledAlarms(): List<TimeAlarmEntity> = withContext(Dispatchers.IO) {
        queryAllSync().filter { it.isEnabled }
    }

    suspend fun getById(id: Long): TimeAlarmEntity? = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.query(
            WakeMeDatabase.TABLE_TIME_ALARMS,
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

    suspend fun insert(alarm: TimeAlarmEntity): Long = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val id = db.insertOrThrow(WakeMeDatabase.TABLE_TIME_ALARMS, null, toValues(alarm))
        refresh()
        id
    }

    suspend fun update(alarm: TimeAlarmEntity) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.update(
            WakeMeDatabase.TABLE_TIME_ALARMS,
            toValues(alarm),
            "id = ?",
            arrayOf(alarm.id.toString())
        )
        refresh()
    }

    suspend fun delete(alarm: TimeAlarmEntity) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete(
            WakeMeDatabase.TABLE_TIME_ALARMS,
            "id = ?",
            arrayOf(alarm.id.toString())
        )
        refresh()
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("is_enabled", if (enabled) 1 else 0)
        }
        db.update(
            WakeMeDatabase.TABLE_TIME_ALARMS,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
        refresh()
    }

    private fun refresh() {
        alarmsFlow.value = queryAllSync()
    }

    private fun queryAllSync(): List<TimeAlarmEntity> {
        val db = dbHelper.readableDatabase
        val items = mutableListOf<TimeAlarmEntity>()
        db.query(
            WakeMeDatabase.TABLE_TIME_ALARMS,
            null,
            null,
            null,
            null,
            null,
            "hour ASC, minute ASC, id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                items.add(readRow(cursor))
            }
        }
        return items
    }

    private fun toValues(alarm: TimeAlarmEntity): ContentValues = ContentValues().apply {
        put("hour", alarm.hour)
        put("minute", alarm.minute)
        put("label", alarm.label)
        put("repeat_days_mask", alarm.repeatDaysMask)
        put("is_enabled", if (alarm.isEnabled) 1 else 0)
        put("snooze_minutes", alarm.snoozeMinutes)
        put("vibrate", if (alarm.vibrate) 1 else 0)
        put("gradual_volume", if (alarm.gradualVolume) 1 else 0)
        put("challenge_type", alarm.challengeType.name)
        put("sound_uri", alarm.soundUri)
        put("created_at", alarm.createdAt)
    }

    private fun readRow(cursor: Cursor): TimeAlarmEntity {
        val challengeRaw = cursor.getString(cursor.getColumnIndexOrThrow("challenge_type"))
        val challenge = ChallengeType.entries.firstOrNull { it.name == challengeRaw }
            ?: ChallengeType.NONE
        return TimeAlarmEntity(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            hour = cursor.getInt(cursor.getColumnIndexOrThrow("hour")),
            minute = cursor.getInt(cursor.getColumnIndexOrThrow("minute")),
            label = cursor.getString(cursor.getColumnIndexOrThrow("label")),
            repeatDaysMask = cursor.getInt(cursor.getColumnIndexOrThrow("repeat_days_mask")),
            isEnabled = cursor.getInt(cursor.getColumnIndexOrThrow("is_enabled")) == 1,
            snoozeMinutes = cursor.getInt(cursor.getColumnIndexOrThrow("snooze_minutes")),
            vibrate = cursor.getInt(cursor.getColumnIndexOrThrow("vibrate")) == 1,
            gradualVolume = cursor.getInt(cursor.getColumnIndexOrThrow("gradual_volume")) == 1,
            challengeType = challenge,
            soundUri = cursor.getString(cursor.getColumnIndexOrThrow("sound_uri")),
            createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
        )
    }
}
