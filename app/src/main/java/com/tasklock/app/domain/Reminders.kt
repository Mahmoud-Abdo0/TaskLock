package com.tasklock.app.domain

/** Choices for both reminders, in minutes. Zero is off. */
object ReminderPolicy {
    val CHOICES = listOf(0, 5, 10, 15)

    /** The pre-deadline reminder exists only for tasks planned for longer than an hour. */
    fun hasDeadlineReminder(originalDurationMs: Long): Boolean = originalDurationMs > 60 * 60_000L

    fun deadlineReminder(minutes: Int, originalDurationMs: Long): Int =
        if (minutes in CHOICES && hasDeadlineReminder(originalDurationMs)) minutes else 0
}