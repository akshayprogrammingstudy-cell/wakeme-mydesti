package com.wakeme.app.domain.model

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Pure time-calculation helpers for exact alarm scheduling and countdown formatting.
 */
object AlarmScheduleCalculator {

    fun nextTriggerMillis(
        hour: Int,
        minute: Int,
        repeatDaysMask: Int,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val todayTarget = now
            .withHour(hour.coerceIn(0, 23))
            .withMinute(minute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)

        if (repeatDaysMask == 0) {
            val trigger = if (todayTarget.toInstant().toEpochMilli() > nowMillis) {
                todayTarget
            } else {
                todayTarget.plusDays(1)
            }
            return trigger.toInstant().toEpochMilli()
        }

        for (offset in 0L..7L) {
            val candidate = todayTarget.plusDays(offset)
            val candidateMillis = candidate.toInstant().toEpochMilli()
            if (DayOfWeekMask.isSelected(repeatDaysMask, candidate.dayOfWeek) && candidateMillis > nowMillis) {
                return candidateMillis
            }
        }
        return todayTarget.plusDays(1).toInstant().toEpochMilli()
    }

    fun formatCountdown(
        targetMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val diffMillis = (targetMillis - nowMillis).coerceAtLeast(0L)
        val totalMinutes = diffMillis / 60_000L
        if (totalMinutes < 1L) return "Rings in < 1m"
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return buildString {
            append("Rings in ")
            if (days > 0) append("${days}d ")
            if (hours > 0) append("${hours}h ")
            if (minutes > 0 || (days == 0L && hours == 0L)) append("${minutes}m")
        }.trim()
    }

    fun formatClockTime(hour: Int, minute: Int, use24Hour: Boolean): Pair<String, String> {
        if (use24Hour) {
            return String.format(Locale.US, "%02d:%02d", hour, minute) to ""
        }
        val isPm = hour >= 12
        val hour12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(Locale.US, "%d:%02d", hour12, minute) to (if (isPm) "PM" else "AM")
    }
}
