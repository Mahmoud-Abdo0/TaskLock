package com.tasklock.app.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tasklock.app.R
import com.tasklock.app.data.AppSettings
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.ui.MainActivity
import com.tasklock.app.ui.Routes

/**
 * Sound always comes from the notification channel, which uses the device's default notification
 * sound, volume and Do Not Disturb rules. TaskLock never plays audio itself.
 *
 * Android does not let an app change the sound of an existing channel. There is therefore one
 * channel per combination of the sound and vibration switches, and only the chosen one exists.
 */
class Notifier(private val app: Context) {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val context: Context get() = AppLocale.wrap(app)

    fun updateChannels(settings: AppSettings) {
        val text = context
        val active = taskChannelId(settings.soundOn, settings.vibrationOn)
        for (sound in listOf(true, false)) for (vibration in listOf(true, false)) {
            val id = taskChannelId(sound, vibration)
            if (id != active) {
                if (manager.getNotificationChannel(id) != null) manager.deleteNotificationChannel(id)
                continue
            }
            val channel = NotificationChannel(id, text.getString(R.string.channel_tasks), NotificationManager.IMPORTANCE_HIGH)
            channel.description = text.getString(R.string.channel_tasks_description)
            // Leaving the sound untouched keeps the system default notification sound.
            if (!sound) channel.setSound(null, null)
            channel.enableVibration(vibration)
            manager.createNotificationChannel(channel)
        }
        val info = NotificationChannel(CHANNEL_INFO, text.getString(R.string.channel_info), NotificationManager.IMPORTANCE_LOW)
        info.description = text.getString(R.string.channel_info_description)
        manager.createNotificationChannel(info)
    }

    /** The current task: started, waiting for the Start button, or past its deadline. */
    fun currentTask(item: TaskOccurrence, settings: AppSettings, silent: Boolean = false) {
        val text = context
        val body = when (item.state) {
            OccurrenceState.AWAITING_START -> text.getString(R.string.notification_awaiting_body)
            OccurrenceState.OVERDUE -> text.getString(R.string.notification_overdue_body)
            else -> text.getString(R.string.notification_started_body, Formats.time(text, item.effectiveEnd))
        }
        post(
            item.id, ID_TASK,
            builder(taskChannelId(settings.soundOn, settings.vibrationOn), item.title, body, Routes.HOME)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setSilent(silent),
        )
    }

    fun deadlineNear(item: TaskOccurrence, settings: AppSettings) {
        val text = context
        val body = text.getString(R.string.notification_deadline_body, Formats.time(text, item.effectiveEnd))
        post(item.id, ID_DEADLINE, reminder(item.title, body, settings))
    }

    fun taskUpcoming(item: TaskOccurrence, settings: AppSettings) {
        val text = context
        val body = text.getString(R.string.notification_upcoming_body, Formats.time(text, item.effectiveStart))
        post(item.id, ID_UPCOMING, reminder(item.title, body, settings))
    }

    private fun reminder(title: String, body: String, settings: AppSettings) =
        builder(taskChannelId(settings.soundOn, settings.vibrationOn), title, body, Routes.HOME)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

    /** Removes reminders whose task has started, ended, moved or been deleted. */
    fun keepOnly(started: Set<String>, upcoming: String?) {
        manager.activeNotifications.forEach {
            val stale = when (it.id) {
                ID_DEADLINE -> it.tag !in started
                ID_UPCOMING -> it.tag != upcoming
                else -> false
            }
            if (stale) manager.cancel(it.tag, it.id)
        }
    }

    fun cancelAll() = manager.cancelAll()

    /** Quiet note about a task whose time ended before it began. */
    fun taskEnded(item: TaskOccurrence) {
        val text = context
        val body = when (item.state) {
            OccurrenceState.EXPIRED -> text.getString(R.string.notification_expired_body)
            OccurrenceState.TECHNICAL_FAILURE -> text.getString(R.string.notification_technical_body)
            else -> return
        }
        post(item.id, ID_TASK, builder(CHANNEL_INFO, item.title, body, Routes.HOME))
    }

    fun endOfDayReview(completed: Int, skipped: Int, missed: Int) {
        val text = context
        post(
            null, ID_REVIEW,
            builder(
                CHANNEL_INFO, text.getString(R.string.review_title),
                text.getString(R.string.notification_review_body, completed, skipped, missed), Routes.REVIEW,
            ),
        )
    }

    fun focusFinished(settings: AppSettings) {
        val text = context
        post(
            null, ID_FOCUS,
            builder(
                taskChannelId(settings.soundOn, settings.vibrationOn), text.getString(R.string.focus_done_title),
                text.getString(R.string.focus_done_body), Routes.FOCUS,
            ),
        )
    }

    fun cancelTask(occurrenceId: String) = manager.cancel(occurrenceId, ID_TASK)

    private fun builder(channel: String, title: String, body: String, route: String): NotificationCompat.Builder {
        val open = Intent(app, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            app, route.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            // Posting the same occurrence again replaces the notification without a second sound.
            .setOnlyAlertOnce(true)
    }

    private fun post(tag: String?, id: Int, builder: NotificationCompat.Builder) {
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        manager.notify(tag, id, builder.build())
    }

    companion object {
        const val CHANNEL_INFO = "info"
        const val ID_TASK = 1
        const val ID_REVIEW = 2
        const val ID_FOCUS = 3
        const val ID_DEADLINE = 4
        const val ID_UPCOMING = 5

        fun taskChannelId(sound: Boolean, vibration: Boolean): String =
            "tasks_" + (if (sound) "sound" else "silent") + (if (vibration) "_vibrate" else "_still")
    }
}
