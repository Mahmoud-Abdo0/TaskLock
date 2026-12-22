package com.tasklock.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A concrete time range in epoch milliseconds, start inclusive and end exclusive. */
data class TimeWindow(val start: Long, val end: Long) {
    fun overlaps(other: TimeWindow): Boolean = start < other.end && other.start < end
}

/**
 * When a task happens. A task either repeats on weekdays ([repeatDays] is a bit mask, Monday is
 * bit 0) or happens once on [onceDay]. An end before the start means the task ends the next day.
 */
data class ScheduleSpec(
    val startMinute: Int,
    val endMinute: Int,
    val repeatDays: Int,
    val onceDay: Long?,
) {
    val isRepeating: Boolean get() = repeatDays != 0
    val durationMinutes: Int get() = Math.floorMod(endMinute - startMinute, DAY_MINUTES)

    /** The original scheduled duration. Points and Break Period are worked out from this and nothing else. */
    val durationMillis: Long get() = durationMinutes * 60_000L

    fun occursOn(epochDay: Long): Boolean =
        if (isRepeating) contains(repeatDays, LocalDate.ofEpochDay(epochDay).dayOfWeek) else onceDay == epochDay

    /**
     * Resolves wall clock times for one day. Around daylight saving changes the end is kept after
     * the start, because a skipped hour can otherwise swap them.
     */
    fun windowOn(epochDay: Long, zone: ZoneId): TimeWindow {
        val date = LocalDate.ofEpochDay(epochDay)
        val endDate = if (endMinute <= startMinute) date.plusDays(1) else date
        val start = date.atTime(minuteToTime(startMinute)).atZone(zone).toInstant().toEpochMilli()
        val end = endDate.atTime(minuteToTime(endMinute)).atZone(zone).toInstant().toEpochMilli()
        return TimeWindow(start, if (end > start) end else start + durationMinutes * 60_000L)
    }

    companion object {
        const val DAY_MINUTES = 24 * 60
        const val EVERY_DAY = 0b1111111

        fun bit(day: DayOfWeek): Int = 1 shl (day.value - 1)
        fun contains(mask: Int, day: DayOfWeek): Boolean = mask and bit(day) != 0
        fun minuteToTime(minute: Int): LocalTime = LocalTime.of(minute / 60, minute % 60)
    }
}

object ConflictDetector {
    private const val WEEK = 7 * ScheduleSpec.DAY_MINUTES

    /** True when the two schedules can ever be running at the same time. */
    fun conflicts(a: ScheduleSpec, b: ScheduleSpec): Boolean {
        if (!a.isRepeating && !b.isRepeating) {
            val aStart = (a.onceDay ?: return false) * ScheduleSpec.DAY_MINUTES + a.startMinute
            val bStart = (b.onceDay ?: return false) * ScheduleSpec.DAY_MINUTES + b.startMinute
            return aStart < bStart + b.durationMinutes && bStart < aStart + a.durationMinutes
        }
        return weekStarts(a).any { x -> weekStarts(b).any { y -> circularOverlap(x, a.durationMinutes, y, b.durationMinutes) } }
    }

    private fun weekStarts(spec: ScheduleSpec): List<Int> {
        val days = if (spec.isRepeating) {
            DayOfWeek.entries.filter { ScheduleSpec.contains(spec.repeatDays, it) }
        } else {
            listOfNotNull(spec.onceDay?.let { LocalDate.ofEpochDay(it).dayOfWeek })
        }
        return days.map { (it.value - 1) * ScheduleSpec.DAY_MINUTES + spec.startMinute }
    }

    /** Compares positions on a circular week, so Sunday night can conflict with Monday morning. */
    private fun circularOverlap(aStart: Int, aLength: Int, bStart: Int, bLength: Int): Boolean =
        Math.floorMod(bStart - aStart, WEEK) < aLength || Math.floorMod(aStart - bStart, WEEK) < bLength
}