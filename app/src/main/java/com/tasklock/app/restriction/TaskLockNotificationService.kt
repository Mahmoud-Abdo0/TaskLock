package com.tasklock.app.restriction

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.tasklock.app.TaskLockApp
import com.tasklock.app.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Hides the notifications of restricted apps while a task restricts them, so nobody can reply from
 * the notification shade. Android brings them back by itself at the end of the snooze.
 */
object NotificationPolicy {
    /** Shortest snooze, so an overdue task does not snooze for nothing. Snoozed again when it comes back. */
    const val MIN_SNOOZE = 60_000L

    /**
     * Longest single snooze. Android cannot undo a snooze, so a task that ends early (completed, emergency,
     * break) would otherwise hide notifications until its planned end. In steps they come back within
     * this time, and are snoozed again while the restriction lasts. Also used while a task runs overdue.
     */
    const val STEP = 10 * 60_000L

    /** How long to snooze, or null to leave the notification alone. */
    fun snoozeFor(
        packageName: String,
        category: String?,
        ongoing: Boolean,
        session: RestrictionSession?,
        settings: AppSettings,
        protectedApps: Set<String>,
        launchableApps: Set<String>,
        now: Long,
        elapsed: Long,
    ): Long? {
        // Calls, alarms and running services are never touched.
        if (ongoing || category in KEEP) return null
        if (!BlockPolicy.shouldBlock(packageName, session, settings, protectedApps, launchableApps, now, elapsed)) return null
        val left = session!!.endsAt - now
        return if (left > 0) left.coerceIn(MIN_SNOOZE, STEP) else STEP
    }

    private val KEEP = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_MISSED_CALL)

    fun hasAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun component(context: Context) = ComponentName(context, TaskLockNotificationService::class.java)
}

/** Needs "Notification access", which only the user can give in Android's settings. */
class TaskLockNotificationService : NotificationListenerService() {
    private var scope: CoroutineScope? = null
    private val container by lazy { (application as TaskLockApp).container }
    private var settings: AppSettings? = null
    private var protectedApps: Set<String> = emptySet()
    private var launchableApps: Set<String> = emptySet()

    override fun onListenerConnected() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { this.scope = it }
        refreshApps()
        scope.launch {
            container.restriction.session.combine(container.settings.settings) { session, current -> session to current }
                .collectLatest { (session, current) ->
                    settings = current
                    if (session != null) refreshApps()
                    hideActive()
                    // Restrictions come back after a break, and so does hiding.
                    val breakUntil = session?.breakUntil ?: return@collectLatest
                    delay((breakUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    hideActive()
                }
        }
    }

    override fun onListenerDisconnected() {
        scope?.cancel()
        scope = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        hide(sbn)
    }

    private fun refreshApps() {
        protectedApps = container.apps.protectedApps()
        launchableApps = container.apps.launchablePackages()
    }

    private fun hideActive() {
        runCatching { activeNotifications }.getOrNull()?.forEach(::hide)
    }

    private fun hide(sbn: StatusBarNotification) {
        val current = settings ?: return
        val duration = NotificationPolicy.snoozeFor(
            sbn.packageName, sbn.notification.category, sbn.isOngoing, container.restriction.session.value, current,
            protectedApps, launchableApps, System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        ) ?: return
        // Fails only when Android has just disconnected the listener. Nothing else can be done then.
        runCatching { snoozeNotification(sbn.key, duration) }
    }
}
