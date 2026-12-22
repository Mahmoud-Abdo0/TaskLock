package com.tasklock.app.system

import android.content.Context
import android.text.format.DateFormat
import com.tasklock.app.domain.ScheduleSpec
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Dates and times in the app language, following the device's 12 or 24 hour setting. */
object Formats {
    private fun locale(context: Context): Locale = context.resources.configuration.locales[0]

    private fun time(context: Context, time: LocalTime): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return DateTimeFormatter.ofPattern(pattern, locale(context)).format(time)
    }

    fun time(context: Context, epochMillis: Long): String =
        time(context, Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalTime())

    fun minuteOfDay(context: Context, minute: Int): String = time(context, ScheduleSpec.minuteToTime(minute))

    fun fullDate(context: Context, epochDay: Long): String =
        DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale(context)).format(LocalDate.ofEpochDay(epochDay))

    fun shortDate(context: Context, epochDay: Long): String =
        DateTimeFormatter.ofPattern("EEE d MMM", locale(context)).format(LocalDate.ofEpochDay(epochDay))

    fun dateTime(context: Context, epochMillis: Long): String {
        val moment = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return shortDate(context, moment.toLocalDate().toEpochDay()) + " · " + time(context, moment.toLocalTime())
    }

    fun month(context: Context, month: YearMonth): String =
        DateTimeFormatter.ofPattern("LLLL yyyy", locale(context)).format(month)

    fun dayName(context: Context, day: java.time.DayOfWeek, style: TextStyle = TextStyle.SHORT): String =
        day.getDisplayName(style, locale(context))

    /** mm:ss, or h:mm:ss for an hour and more. */
    fun countdown(millis: Long): String {
        return clock((millis.coerceAtLeast(0) + 999) / 1000)
    }

    /** Time that has passed. Unlike a countdown it only shows full seconds. */
    fun elapsed(millis: Long): String = clock(millis.coerceAtLeast(0) / 1000)

    private fun clock(total: Long): String {
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
        }
    }
}
