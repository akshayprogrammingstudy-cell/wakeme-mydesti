package com.wakeme.app.data.repository

import com.wakeme.app.data.local.LocationAlarmDao
import com.wakeme.app.data.local.LocationAlarmEntity
import com.wakeme.app.data.local.TimeAlarmDao
import com.wakeme.app.data.local.TimeAlarmEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class AlarmRepository(
    private val timeAlarmDao: TimeAlarmDao,
    private val locationAlarmDao: LocationAlarmDao
) {
    val timeAlarms: Flow<List<TimeAlarmEntity>> = timeAlarmDao.observeAll()
    val locationAlarms: Flow<List<LocationAlarmEntity>> = locationAlarmDao.observeAll()

    private val _trackingState = MutableStateFlow(LocationTrackingState())
    val trackingState: StateFlow<LocationTrackingState> = _trackingState.asStateFlow()

    suspend fun getTimeAlarm(id: Long): TimeAlarmEntity? = timeAlarmDao.getById(id)

    suspend fun getEnabledTimeAlarms(): List<TimeAlarmEntity> = timeAlarmDao.getEnabledAlarms()

    suspend fun saveTimeAlarm(alarm: TimeAlarmEntity): Long {
        return if (alarm.id == 0L) {
            timeAlarmDao.insert(alarm)
        } else {
            timeAlarmDao.update(alarm)
            alarm.id
        }
    }

    suspend fun setTimeAlarmEnabled(id: Long, enabled: Boolean) {
        timeAlarmDao.setEnabled(id, enabled)
    }

    suspend fun deleteTimeAlarm(alarm: TimeAlarmEntity) {
        timeAlarmDao.delete(alarm)
    }

    suspend fun getLocationAlarm(id: Long): LocationAlarmEntity? = locationAlarmDao.getById(id)

    suspend fun getEnabledLocationAlarms(): List<LocationAlarmEntity> =
        locationAlarmDao.getEnabledAlarms()

    suspend fun saveLocationAlarm(alarm: LocationAlarmEntity): Long {
        return if (alarm.id == 0L) {
            locationAlarmDao.insert(alarm)
        } else {
            locationAlarmDao.update(alarm)
            alarm.id
        }
    }

    suspend fun setLocationAlarmEnabled(id: Long, enabled: Boolean) {
        locationAlarmDao.setEnabled(id, enabled)
    }

    suspend fun deleteLocationAlarm(alarm: LocationAlarmEntity) {
        locationAlarmDao.delete(alarm)
    }

    suspend fun updateLocationDistance(id: Long, distanceMeters: Double) {
        locationAlarmDao.updateDistance(id, distanceMeters)
    }

    suspend fun markLocationTriggered(id: Long, triggeredAt: Long = System.currentTimeMillis()): Boolean =
        locationAlarmDao.markTriggered(id, triggeredAt)

    fun updateTrackingState(transform: (LocationTrackingState) -> LocationTrackingState) {
        _trackingState.update(transform)
    }
}
