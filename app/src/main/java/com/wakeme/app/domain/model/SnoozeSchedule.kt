package com.wakeme.app.domain.model

object SnoozeSchedule {
    fun triggerAtMillis(nowMillis: Long, snoozeMinutes: Int): Long =
        nowMillis + snoozeMinutes.coerceAtLeast(1) * 60_000L
}
