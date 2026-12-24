package com.wakeme.app.data.local

import com.wakeme.app.domain.model.ChallengeType

data class TimeAlarmEntity(
    val id: Long = 0L,
    val hour: Int,
    val minute: Int,
    val label: String,
    val repeatDaysMask: Int,
    val isEnabled: Boolean,
    val snoozeMinutes: Int,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val challengeType: ChallengeType,
    val soundUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
