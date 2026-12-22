package com.tasklock.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.tasklock.app.data.AccountRepository
import com.tasklock.app.data.ActionResult
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.BackupData
import com.tasklock.app.data.BackupRepository
import com.tasklock.app.data.SaveResult
import com.tasklock.app.data.SettingsStore
import com.tasklock.app.data.TaskDraft
import com.tasklock.app.data.TaskEngine
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.restriction.AppCatalog
import com.tasklock.app.restriction.RestrictionController
import com.tasklock.app.system.AlarmScheduler
import com.tasklock.app.system.DevicePresence
import com.tasklock.app.system.DeviceStatusReader
import com.tasklock.app.system.DeviceTime
import com.tasklock.app.system.MaintenanceWorker
import com.tasklock.app.system.Notifier
import com.tasklock.app.system.TimeSource
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate

class TaskLockApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        MaintenanceWorker.enqueue(this)
        container.scope.launch {
            container.notifier.updateChannels(container.settings.current())
            container.coordinator.sync()
        }
    }
}

/** All long-lived objects, created once and wired by hand. */
class AppContainer(
    context: Context,
    val db: AppDatabase = AppDatabase.open(context),
    val settings: SettingsStore = SettingsStore(context),
    val time: TimeSource = DeviceTime(context),
    isUserPresent: () -> Boolean = DevicePresence(context),
) {
    private val onError = CoroutineExceptionHandler { _, e -> Log.e("TaskLock", "Background work failed", e) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + onError)

    val engine = TaskEngine(db, time, isUserPresent)
    val notifier = Notifier(context)
    val scheduler = AlarmScheduler(context)
    val restriction = RestrictionController(context)
    val apps = AppCatalog(context)
    val account = AccountRepository(db, engine)
    val backup = BackupRepository(db, engine, settings, time)
    val status = DeviceStatusReader(context, scheduler)
    val coordinator = Coordinator(db, engine, settings, notifier, scheduler, restriction, backup, time, scope)
}

/** Runs the engine and then brings alarms, notifications and restrictions in line with the result. */
class Coordinator(
    private val db: AppDatabase,
    private val engine: TaskEngine,
    private val settings: SettingsStore,
    private val notifier: Notifier,
    private val scheduler: AlarmScheduler,
    private val restriction: RestrictionController,
    private val backup: BackupRepository,
    private val time: TimeSource,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()

    @Volatile
    private var nextEvent: Long? = null

    /** [afterRestart] shows notifications of running tasks again, without sound, because a restart removes them. */
    suspend fun sync(afterRestart: Boolean = false) = lock.withLock {
        // Finish emergency releases that could not be saved, before the tasks are looked at.
        restriction.released.forEach { engine.emergency(it) }

        val result = engine.reconcile()
        val open = db.occurrences().open()
        restriction.update(open)

        val preferences = settings.current()
        val now = time.now()
        // Notifications are checked against what is open now, so none can outlive its task.
        val running = open.firstOrNull { it.state.isCurrent }
        result.ended.forEach { item ->
            notifier.cancelTask(item.id)
            if (now - item.effectiveEnd < RECENT_MS) notifier.taskEnded(item)
        }
        if (running != null && running.state != OccurrenceState.POSTPONED) {
            if (running.notifiedAt == null) {
                // Replacing a notification makes no sound, so the one of the previous state goes first.
                notifier.cancelTask(running.id)
                notifier.currentTask(running, preferences)
                db.occurrences().markNotified(running.id, now)
            } else if (afterRestart) {
                notifier.currentTask(running, preferences, silent = true)
            }
        }
        open.filter { it.state == OccurrenceState.ACTIVE }.forEach { item ->
            val reminderAt = item.reminderAt
            if (reminderAt != null && now >= reminderAt && item.reminderFor != item.effectiveEnd) {
                // A task that began after this moment was just announced together with its deadline.
                if ((item.activatedAt ?: now) < reminderAt) notifier.deadlineNear(item, preferences)
                db.occurrences().markReminded(item.id, item.effectiveEnd)
            }
        }
        val next = open.filter { it.state == OccurrenceState.PENDING }.minByOrNull { it.effectiveStart }
            ?.takeIf { running == null && preferences.upcomingMinutes > 0 }
        val upcomingAt = next?.let { it.effectiveStart - preferences.upcomingMinutes * 60_000L }
        val upcomingDue = next != null && upcomingAt != null && now >= upcomingAt
        if (next != null && upcomingDue && next.upcomingFor != next.effectiveStart) {
            notifier.taskUpcoming(next, preferences)
            db.occurrences().markUpcoming(next.id, next.effectiveStart)
        }
        notifier.keepOnly(
            started = open.filter { it.state == OccurrenceState.ACTIVE }.map { it.id }.toSet(),
            upcoming = next?.id?.takeIf { upcomingDue },
        )

        val device = settings.currentDevice()
        if (device.focusEndsAt in 1..now) {
            if (now - device.focusEndsAt < RECENT_MS) notifier.focusFinished(preferences)
            settings.updateDevice { it.copy(focusEndsAt = 0) }
        }
        val today = time.today()
        val reviewAt = momentToday(preferences.reviewMinute)
        if (preferences.reviewReminder && device.lastReviewDay != today && now >= reviewAt) {
            val day = db.scores().days(today, today).firstOrNull()
            if (day != null && day.counted > 0) {
                notifier.endOfDayReview(day.completed, day.skipped, day.missed)
                settings.updateDevice { it.copy(lastReviewDay = today) }
            }
        }

        // Midnight is included so the next day's occurrences are always prepared. Without any task or
        // result of today there is nothing to wake up for, and no alarm is left behind.
        val hasWork = open.isNotEmpty() || db.tasks().tasks().isNotEmpty() || db.scores().days(today, today).isNotEmpty()
        val at = listOfNotNull(
            result.nextBoundary,
            LocalDate.ofEpochDay(today + 1).atStartOfDay(time.zone()).toInstant().toEpochMilli().takeIf { hasWork },
            reviewAt.takeIf { hasWork && preferences.reviewReminder },
            running?.takeIf { it.state == OccurrenceState.ACTIVE }?.reminderAt,
            upcomingAt,
            device.focusEndsAt,
        ).filter { it > now }.minOrNull()
        nextEvent = at
        scheduler.schedule(at)
    }

    fun requestSync() {
        scope.launch { sync() }
    }

    /** Cheap check for frequent callers. */
    fun syncIfDue() {
        val next = nextEvent ?: return
        if (time.now() >= next) {
            nextEvent = null
            requestSync()
        }
    }

    suspend fun complete(occurrenceId: String, note: String = ""): ActionResult =
        engine.complete(occurrenceId, note).also { afterAction(occurrenceId) }

    /** The Start button of a task that came due while the device was not in use. */
    suspend fun start(occurrenceId: String): ActionResult =
        engine.start(occurrenceId).also {
            notifier.cancelTask(occurrenceId)
            sync()
        }

    suspend fun skip(occurrenceId: String, waitedMillis: Long): ActionResult =
        engine.skip(occurrenceId, waitedMillis).also { afterAction(occurrenceId) }

    suspend fun postpone(occurrenceId: String, minutes: Int): ActionResult =
        engine.postpone(occurrenceId, minutes).also { afterAction(occurrenceId) }

    suspend fun startBreak(occurrenceId: String, millis: Long): ActionResult =
        engine.startBreak(occurrenceId, millis).also { sync() }

    suspend fun endBreak(occurrenceId: String): ActionResult = engine.endBreak(occurrenceId).also { sync() }

    suspend fun emergency(occurrenceId: String): ActionResult {
        // The engine refuses this in strict mode too. Checked first, because releasing comes before saving.
        if (restriction.session.value?.let { it.occurrenceId == occurrenceId && !ModePolicy.hasEmergency(it.mode) } == true) {
            return ActionResult.NotAllowed
        }
        // First and without the database: the phone must be free even if saving fails.
        restriction.release(occurrenceId)
        return engine.emergency(occurrenceId).also { afterAction(occurrenceId) }
    }

    private suspend fun afterAction(occurrenceId: String) {
        val item = db.occurrences().byId(occurrenceId)
        if (item == null || item.state.isFinal || item.state == OccurrenceState.POSTPONED) notifier.cancelTask(occurrenceId)
        sync()
    }

    suspend fun save(draft: TaskDraft): SaveResult = engine.save(draft).also { sync() }

    suspend fun delete(taskId: Long): SaveResult = engine.delete(taskId).also { sync() }

    /**
     * Deletes all tasks and statistics, then removes everything that could still act for them: the
     * restriction, every TaskLock notification, the focus timer and the alarm.
     */
    suspend fun resetEverything() {
        lock.withLock {
            engine.resetEverything()
            restriction.clear()
            notifier.cancelAll()
            settings.updateDevice { it.copy(focusEndsAt = 0, lastReviewDay = 0) }
            nextEvent = null
            scheduler.schedule(null)
        }
        sync()
    }

    suspend fun restore(data: BackupData) {
        backup.restore(data)
        notifier.updateChannels(settings.current())
        sync()
    }

    /** Stops on its own at [minutes]. It never completes a task. Zero cancels the timer. */
    suspend fun setFocusTimer(minutes: Int) {
        settings.updateDevice {
            if (minutes > 0) it.copy(focusEndsAt = time.now() + minutes * 60_000L, focusMinutes = minutes) else it.copy(focusEndsAt = 0)
        }
        sync()
    }

    private fun momentToday(minute: Int): Long = Instant.ofEpochMilli(time.now()).atZone(time.zone()).toLocalDate()
        .atTime(minute / 60, minute % 60).atZone(time.zone()).toInstant().toEpochMilli()

    private companion object {
        const val RECENT_MS = 12 * 60 * 60_000L
    }
}
