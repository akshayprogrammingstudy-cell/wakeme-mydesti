package com.wakeme.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class WakeMeDatabase private constructor(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    private val timeDao by lazy { TimeAlarmDao(this) }
    private val locationDao by lazy { LocationAlarmDao(this) }

    fun timeAlarmDao(): TimeAlarmDao = timeDao
    fun locationAlarmDao(): LocationAlarmDao = locationDao

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_TIME_ALARMS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                hour INTEGER NOT NULL,
                minute INTEGER NOT NULL,
                label TEXT NOT NULL,
                repeat_days_mask INTEGER NOT NULL,
                is_enabled INTEGER NOT NULL,
                snooze_minutes INTEGER NOT NULL,
                vibrate INTEGER NOT NULL,
                gradual_volume INTEGER NOT NULL,
                challenge_type TEXT NOT NULL,
                sound_uri TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_LOCATION_ALARMS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                address TEXT NOT NULL,
                latitude REAL NOT NULL,
                longitude REAL NOT NULL,
                radius_meters INTEGER NOT NULL,
                is_enabled INTEGER NOT NULL,
                vibrate INTEGER NOT NULL,
                gradual_volume INTEGER NOT NULL,
                challenge_type TEXT NOT NULL,
                sound_uri TEXT,
                snooze_minutes INTEGER NOT NULL DEFAULT 5,
                location_type TEXT NOT NULL DEFAULT 'CUSTOM',
                transport_mode TEXT NOT NULL DEFAULT 'OTHER',
                last_distance_meters REAL,
                triggered_at INTEGER,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE $TABLE_TIME_ALARMS ADD COLUMN sound_uri TEXT")
        if (oldVersion < 3) db.execSQL("ALTER TABLE $TABLE_LOCATION_ALARMS ADD COLUMN sound_uri TEXT")
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE $TABLE_LOCATION_ALARMS ADD COLUMN snooze_minutes INTEGER NOT NULL DEFAULT 5")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE $TABLE_LOCATION_ALARMS ADD COLUMN location_type TEXT NOT NULL DEFAULT 'CUSTOM'")
            db.execSQL("ALTER TABLE $TABLE_LOCATION_ALARMS ADD COLUMN transport_mode TEXT NOT NULL DEFAULT 'OTHER'")
        }
    }

    companion object {
        private const val DATABASE_NAME = "wakeme.db"
        private const val DATABASE_VERSION = 5

        const val TABLE_TIME_ALARMS = "time_alarms"
        const val TABLE_LOCATION_ALARMS = "location_alarms"

        @Volatile
        private var INSTANCE: WakeMeDatabase? = null

        fun getInstance(context: Context): WakeMeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WakeMeDatabase(context).also { INSTANCE = it }
            }
        }
    }
}
