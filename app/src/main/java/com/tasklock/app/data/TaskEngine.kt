package com.tasklock.app.data

import androidx.room.withTransaction
import com.tasklock.app.domain.BreakPolicy
import com.tasklock.app.domain.Achievement
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.ConflictDetector
import com.tasklock.app.domain.DailyStreak
import com.tasklock.app.domain.FailurePolicy
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.PointChange
import com.tasklock.app.domain.PointsCalculator
import com.tasklock.app.domain.ProgressFacts
import com.tasklock.app.domain.ReminderPolicy
import com.tasklock.app.domain.RewardPolicy
import com.tasklock.app.domain.ScheduleSpec
import com.tasklock.app.domain.StateMachine
import com.tasklock.app.domain.StreakCalculator
import com.tasklock.app.domain.StreakValue
import com.tasklock.app.domain.TransactionType
import com.tasklock.app.system.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TaskDraft(
    val id: Long = 0,
    val title: String = "",
    val description: String = "",
    val startMinute: Int = 16 * 60,
    val endMinute: Int = 16 * 60 + 30,
    val repeatDays: Int = ScheduleSpec.EVERY_DAY,
    val onceDay: Long? = null,
    val mode: CommitmentMode = CommitmentMode.FLEXIBLE,
    val confirmCompletion: Boolean = true,
    val restrictApps: Boolean = true,
    val reminderMinutes: Int = 0,
    /** Null: the apps in the settings. Otherwise only these apps, instead of that list. */
    val customApps: Set<String>? = null,
) {
    val schedule: ScheduleSpec get() = ScheduleSpec(startMinute, endMinute, repeatDays, if (repeatDays == 0) onceDay else null)

    /** Shown to the user while editing. Nobody can enter it. */
    val reward: Int get() = RewardPolicy.reward(mode, schedule.durationMillis)
}

enum class DraftError { TITLE_EMPTY, TITLE_TOO_LONG, SAME_TIMES, NO_DAY, IN_THE_PAST, NO_APPS }

sealed interface SaveResult {
    data class Saved(val taskId: Long) : SaveResult
    data class Invalid(val errors: Set<DraftError>) : SaveResult
    data class Conflict(val with: Task) : SaveResult

    /** The task is running or postponed, so changing it now would be a way around the commitment. */
    data object InProgress : SaveResult
    data object NotFound : SaveResult
}

sealed interface ActionResult {
    data class Done(
        val occurrence: TaskOccurrence,
        val change: PointChange? = null,
        val unlocked: List<Achievement> = emptyList(),
    ) : ActionResult

    data object AlreadyProcessed : ActionResult
    data object NotAllowed : ActionResult
}

/** [ended] are tasks whose time ended without ever beginning. */
data class ReconcileResult(val ended: List<TaskOccurrence>, val nextBoundary: Long?)

/**
 * The only place that changes occurrences, points and streaks.
 *
 * Every operation runs in one database transaction behind one lock and re-reads the record first.
 * Repeating a call, after a crash, a duplicate alarm or a double tap, therefore changes nothing.
 *
 * Tasks run one after another. A task that has begun stays the current one, also past its deadline,
 * until the user completes or skips it. No other can start before that, and a task that had to wait
 * keeps its own deadline, so a delay only shortens it.
 *
 * [isUserPresent] tells whether somebody is using the device right now. A task that comes due while
 * nobody is there waits for the Start button.
 */
class TaskEngine(
    private val db: AppDatabase,
    private val time: TimeSource,
    private val isUserPresent: () -> Boolean = { true },
) {
    private val lock = Mutex()
    private val tasks = db.tasks()
    private val occurrences = db.occurrences()
    private val scores = db.scores()

    /** Runs [block] as one transaction with nothing else able to change task data. */
    suspend fun <T> atomically(block: suspend () -> T): T = lock.withLock { db.withTransaction { block() } }

    // region Reconciliation

    /** Brings stored state in line with the clock. Safe to call at any time and as often as needed. */
    suspend fun reconcile(): ReconcileResult = atomically { reconcileLocked() }

    private suspend fun reconcileLocked(): ReconcileResult {
        val now = time.now()
        val zone = time.zone()
        val today = time.today()
        val liveTasks = tasks.tasks().map { task ->
            // The clock was ahead when this task was saved. Without this it would stay dormant.
            if (task.effectiveFrom > now) task.copy(effectiveFrom = now).also { tasks.update(it) } else task
        }
        val byId = liveTasks.associateBy { it.id }

        // Pending windows follow the current timezone and daylight saving rules.
        occurrences.open().filter { it.state == OccurrenceState.PENDING }.forEach { item ->
            val window = byId[item.taskId]?.schedule?.windowOn(item.epochDay, zone) ?: return@forEach
            // Tasks planned before an update get the current break rule. One that has begun keeps its allowance.
            val allowance = BreakPolicy.allowance(item.mode, item.originalDuration)
            if (window == item.window && allowance != item.breakAllowance) {
                occurrences.update(item.copy(breakAllowance = allowance))
            } else if (window != item.window) {
                occurrences.update(
                    item.copy(
                        breakAllowance = allowance,
                        scheduledStart = window.start,
                        scheduledEnd = window.end,
                        effectiveStart = window.start,
                        effectiveEnd = window.end,
                        waitingSince = null,
                    ),
                )
            }
        }

        val firstDay = today - MAX_CATCH_UP_DAYS
        val existing = occurrences.idsBetween(firstDay, today + 1).toHashSet()
        val missing = liveTasks.flatMap { task ->
            (firstDay..today + 1)
                .filter { task.schedule.occursOn(it) && TaskOccurrence.idFor(task.id, it) !in existing }
                .map { day -> TaskOccurrence.create(task, day, task.schedule.windowOn(day, zone)) }
                .filter { it.effectiveEnd > task.effectiveFrom }
        }
        occurrences.insertMissing(missing)

        val ended = mutableListOf<TaskOccurrence>()
        for (stored in occurrences.open()) {
            val item = afterDeadline(stored, now)
            if (item.state != stored.state && !item.state.isCurrent) ended += item
            when {
                item.state.isFinal -> Unit
                wasClockMovedBack(item, now) ->
                    move(item, OccurrenceState.PENDING) {
                        it.copy(
                            effectiveStart = it.scheduledStart, effectiveEnd = it.scheduledEnd, waitingSince = null,
                            activatedAt = null, activatedBootCount = null, notifiedAt = null,
                        ).with(it.breakState.stop(time.reading()))
                    }
                item.state == OccurrenceState.OVERDUE && now < item.effectiveEnd - CLOCK_TOLERANCE_MS ->
                    move(item, OccurrenceState.ACTIVE) { it.copy(notifiedAt = now) }
                // It was waiting, but with the corrected clock its start is still ahead.
                item.state == OccurrenceState.PENDING && item.waitingSince != null && now < item.effectiveStart ->
                    occurrences.update(item.copy(waitingSince = null, activatedBootCount = null))
                item.breakState.isRunning -> occurrences.update(item.with(item.breakState.settle(time.reading())))
            }
        }
        startNext(now)
        settleDays(today)
        return ReconcileResult(ended, occurrences.open().mapNotNull(::nextChange).minOrNull())
    }

    /** Staying active or postponed would lock apps, or hold up every other task, for far too long. */
    private fun wasClockMovedBack(item: TaskOccurrence, now: Long): Boolean = when (item.state) {
        OccurrenceState.ACTIVE, OccurrenceState.AWAITING_START, OccurrenceState.OVERDUE ->
            now < item.effectiveStart - CLOCK_TOLERANCE_MS
        OccurrenceState.EXPIRED -> now < item.effectiveEnd - CLOCK_TOLERANCE_MS
        OccurrenceState.POSTPONED -> now < item.effectiveStart - ModePolicy.MAX_POSTPONE_MINUTES * 60_000L - CLOCK_TOLERANCE_MS
        else -> false
    }

    /** The one place where a task becomes the current one. There is at most one afterwards. */
    private suspend fun startNext(now: Long) {
        // Expired tasks never run, so they hold nothing up.
        val open = occurrences.open().filter { it.state != OccurrenceState.EXPIRED }
            .sortedWith(compareBy({ it.scheduledStart }, { it.id }))
        val current = open.firstOrNull { it.state.isCurrent } ?: open.firstOrNull { now >= it.effectiveStart } ?: return
        when {
            // Whoever postponed the task has seen it already.
            current.state == OccurrenceState.POSTPONED -> if (now >= current.effectiveStart) activate(current, now)
            current.state != OccurrenceState.PENDING -> Unit
            isUserPresent() -> activate(current, now)
            else -> move(current, OccurrenceState.AWAITING_START) { it.copy(notifiedAt = null) }
        }
        open.filter { it.id != current.id && it.state == OccurrenceState.PENDING && it.waitingSince == null && now >= it.effectiveStart }
            .forEach { occurrences.update(it.copy(waitingSince = now, activatedBootCount = time.bootCount())) }
    }

    private suspend fun activate(item: TaskOccurrence, now: Long): TaskOccurrence = move(item, OccurrenceState.ACTIVE) {
        it.copy(
            // After waiting, the task really begins now. Its deadline stays where it was.
            effectiveStart = if (it.waitingSince != null || it.state == OccurrenceState.AWAITING_START) now else it.effectiveStart,
            activatedAt = it.activatedAt ?: now, activatedBootCount = time.bootCount(), notifiedAt = null,
        )
    }

    /** When this occurrence will next change by itself, or null when only the user can change it. */
    private fun nextChange(item: TaskOccurrence): Long? {
        val breakEnd = item.breakWall?.plus(item.breakPlanned)
        return when (item.state) {
            OccurrenceState.ACTIVE -> minOf(item.effectiveEnd, breakEnd ?: Long.MAX_VALUE)
            OccurrenceState.OVERDUE -> breakEnd
            OccurrenceState.AWAITING_START -> item.effectiveEnd
            OccurrenceState.PENDING -> if (item.waitingSince != null) item.effectiveEnd else item.effectiveStart
            OccurrenceState.POSTPONED -> item.effectiveStart
            else -> null
        }
    }

    /**
     * What the end of the scheduled time does. A task that has begun becomes overdue and goes on. One
     * that waited until no time was left expires and is left to the user. Neither costs anything.
     */
    private suspend fun afterDeadline(item: TaskOccurrence, now: Long): TaskOccurrence = when {
        now < item.effectiveEnd -> item
        item.state == OccurrenceState.ACTIVE || item.state == OccurrenceState.POSTPONED ->
            move(item, OccurrenceState.OVERDUE) { it.copy(notifiedAt = null) }
        item.state == OccurrenceState.AWAITING_START || (item.state == OccurrenceState.PENDING && item.waitingSince != null) ->
            move(item, OccurrenceState.EXPIRED)
        item.state == OccurrenceState.PENDING -> finish(item, OccurrenceState.TECHNICAL_FAILURE) {
            it.copy(failure = FailurePolicy.reason(it.effectiveEnd, time.bootTime()))
        }.first
        else -> item
    }

    // endregion

    // region User actions

    suspend fun complete(occurrenceId: String, note: String = ""): ActionResult = act(occurrenceId) { item ->
        if (!StateMachine.canMove(item.state, OccurrenceState.COMPLETED)) return@act ActionResult.NotAllowed
        val (done, change) = finish(item, OccurrenceState.COMPLETED) { old ->
            old.copy(note = note.trim().take(MAX_NOTE).ifEmpty { old.note })
        }
        ActionResult.Done(done, change, unlockAchievements())
    }

    /** The Start button. The deadline stays where it was, so starting late only leaves less time. */
    suspend fun start(occurrenceId: String): ActionResult = act(occurrenceId) { item ->
        if (item.state != OccurrenceState.AWAITING_START) return@act ActionResult.NotAllowed
        // The user is looking at it, so it needs no notification.
        val started = activate(item, time.now()).copy(notifiedAt = time.now())
        occurrences.update(started)
        ActionResult.Done(started)
    }

    /** [waitedMillis] is how long the visible countdown has been running. */
    suspend fun skip(occurrenceId: String, waitedMillis: Long): ActionResult = act(occurrenceId) { item ->
        if (!ModePolicy.canSkipNow(item.mode, item.state, waitedMillis) || !StateMachine.canMove(item.state, OccurrenceState.SKIPPED)) {
            return@act ActionResult.NotAllowed
        }
        val (done, change) = finish(item, OccurrenceState.SKIPPED)
        ActionResult.Done(done, change)
    }

    /**
     * Pauses the task for [minutes], then gives it the same amount of extra time at the end. This may
     * reach into the next task, which then starts later without getting a later deadline.
     */
    suspend fun postpone(occurrenceId: String, minutes: Int = ModePolicy.DEFAULT_POSTPONE_MINUTES): ActionResult =
        act(occurrenceId) { item ->
            if (!ModePolicy.canPostpone(item.mode) ||
                minutes !in 1..ModePolicy.MAX_POSTPONE_MINUTES ||
                !StateMachine.canMove(item.state, OccurrenceState.POSTPONED)
            ) {
                return@act ActionResult.NotAllowed
            }
            val shift = minutes * 60_000L
            val moved = move(item, OccurrenceState.POSTPONED) {
                it.copy(
                    effectiveStart = time.now() + shift,
                    effectiveEnd = it.effectiveEnd + shift,
                    postponeCount = it.postponeCount + 1,
                    notifiedAt = null,
                )
            }
            ActionResult.Done(moved)
        }

    /**
     * Opens the restricted apps for up to [millis]. The task itself goes on and keeps its state. What is
     * left of the allowance also counts in overtime. It never grows.
     */
    suspend fun startBreak(occurrenceId: String, millis: Long): ActionResult = act(occurrenceId) { item ->
        val reading = time.reading()
        val started = item.breakState.settle(reading).start(millis, reading)
        if ((item.state != OccurrenceState.ACTIVE && item.state != OccurrenceState.OVERDUE) || started == null) return@act ActionResult.NotAllowed
        ActionResult.Done(item.with(started).also { occurrences.update(it) })
    }

    /** Ends the running break early. Only the time really used is taken from the allowance. */
    suspend fun endBreak(occurrenceId: String): ActionResult = act(occurrenceId) { item ->
        if (!item.breakState.isRunning) return@act ActionResult.NotAllowed
        ActionResult.Done(item.with(item.breakState.stop(time.reading())).also { occurrences.update(it) })
    }

    /**
     * Not available in strict mode. Otherwise never refused for a running task, on time or overdue.
     * Saving can be retried later.
     */
    suspend fun emergency(occurrenceId: String): ActionResult = atomically {
        val item = occurrences.byId(occurrenceId)
        when {
            item == null -> ActionResult.NotAllowed
            item.state.isFinal -> ActionResult.AlreadyProcessed
            !ModePolicy.hasEmergency(item.mode) -> ActionResult.NotAllowed
            !StateMachine.canMove(item.state, OccurrenceState.EMERGENCY_INTERRUPTED) -> ActionResult.NotAllowed
            else -> ActionResult.Done(finish(item, OccurrenceState.EMERGENCY_INTERRUPTED).first)
        }
    }

    private suspend fun act(id: String, block: suspend (TaskOccurrence) -> ActionResult): ActionResult = atomically {
        val item = occurrences.byId(id)
        when {
            item == null -> ActionResult.NotAllowed
            item.state.isFinal -> ActionResult.AlreadyProcessed
            // The alarm for the deadline may be late. What is allowed depends on the real time.
            item.state.isCurrent -> block(afterDeadline(item, time.now()))
            else -> block(item)
        }
    }

    suspend fun setNote(occurrenceId: String, note: String) =
        atomically { occurrences.setNote(occurrenceId, note.trim().take(MAX_NOTE)) }

    // endregion

    // region Tasks

    fun validate(draft: TaskDraft): Set<DraftError> = buildSet {
        if (draft.title.isBlank()) add(DraftError.TITLE_EMPTY)
        if (draft.title.trim().length > MAX_TITLE) add(DraftError.TITLE_TOO_LONG)
        if (draft.startMinute == draft.endMinute) add(DraftError.SAME_TIMES)
        if (draft.restrictApps && draft.customApps?.isEmpty() == true) add(DraftError.NO_APPS)
        if (draft.repeatDays == 0) {
            val day = draft.onceDay
            if (day == null) {
                add(DraftError.NO_DAY)
            } else if (draft.schedule.windowOn(day, time.zone()).end <= time.now()) {
                add(DraftError.IN_THE_PAST)
            }
        }
    }

    suspend fun save(draft: TaskDraft): SaveResult = atomically { saveLocked(draft) }

    private suspend fun saveLocked(draft: TaskDraft): SaveResult {
        val errors = validate(draft)
        if (errors.isNotEmpty()) return SaveResult.Invalid(errors)
        // Settle anything that is due before deciding whether the task is in progress.
        reconcileLocked()

        val now = time.now()
        var old: Task? = null
        if (draft.id != 0L) {
            old = tasks.byId(draft.id)?.takeIf { it.deletedAt == null } ?: return SaveResult.NotFound
            if (isRunning(old.id)) return SaveResult.InProgress
        }
        conflictFor(draft)?.let { return SaveResult.Conflict(it) }

        val task = Task(
            id = draft.id,
            title = draft.title.trim(),
            description = draft.description.trim().take(MAX_NOTE),
            startMinute = draft.startMinute,
            endMinute = draft.endMinute,
            repeatDays = draft.repeatDays,
            onceDay = draft.schedule.onceDay,
            points = draft.reward,
            mode = draft.mode,
            confirmCompletion = draft.confirmCompletion,
            restrictApps = draft.restrictApps,
            createdAt = old?.createdAt ?: now,
            effectiveFrom = now,
            reminderMinutes = ReminderPolicy.deadlineReminder(draft.reminderMinutes, draft.schedule.durationMillis),
            customApps = AppList.encode(draft.customApps),
        )
        val id = if (old == null) {
            tasks.insert(task)
        } else {
            tasks.update(task)
            occurrences.deletePending(task.id)
            task.id
        }
        reconcileLocked()
        return SaveResult.Saved(id)
    }

    /** Hides the task and removes its upcoming occurrences. Finished history and points are kept. */
    suspend fun delete(taskId: Long): SaveResult = atomically {
        reconcileLocked()
        val task = tasks.byId(taskId)?.takeIf { it.deletedAt == null }
        when {
            task == null -> SaveResult.NotFound
            isRunning(taskId) -> SaveResult.InProgress
            else -> {
                occurrences.deletePending(taskId)
                tasks.update(task.copy(deletedAt = time.now()))
                settleDays(time.today())
                SaveResult.Saved(taskId)
            }
        }
    }

    /**
     * A task waiting for an earlier one has reached its start, so it counts for the day and cannot be
     * removed. An expired record does not lock the task: it stays and still has to be resolved.
     */
    private suspend fun isRunning(taskId: Long): Boolean = occurrences.open().any {
        it.taskId == taskId && (it.state.isCurrent || (it.state == OccurrenceState.PENDING && it.waitingSince != null))
    }

    private suspend fun conflictFor(draft: TaskDraft): Task? {
        val now = time.now()
        val zone = time.zone()
        tasks.tasks().filter { it.id != draft.id }.firstOrNull { other ->
            val isOver = other.onceDay != null && other.schedule.windowOn(other.onceDay, zone).end <= now
            !isOver && ConflictDetector.conflicts(draft.schedule, other.schedule)
        }?.let { return it }
        // A postponed task temporarily occupies time outside its normal schedule.
        val shifted = occurrences.open().filter { it.taskId != draft.id && it.postponeCount > 0 }
        return shifted.firstOrNull { item ->
            (item.epochDay - 1..item.epochDay + 1).any { day ->
                draft.schedule.occursOn(day) &&
                    draft.schedule.windowOn(day, zone).let { it.end > now && it.overlaps(item.window) }
            }
        }?.let { tasks.byId(it.taskId) }
    }

    // endregion

    // region Statistics

    /**
     * Deletes every task with its history, break usage and notification state, and clears points,
     * streaks, achievements and statistics. The local account is kept. A running task ends here too.
     */
    suspend fun resetEverything() = atomically {
        scores.deleteTransactions()
        scores.deleteStreaks()
        scores.deleteStreakRecords()
        scores.deleteAchievements()
        scores.deleteDays()
        // Occurrences go with their tasks through the foreign key.
        tasks.deleteAll()
        scores.saveProfile((scores.profile() ?: UserProfile()).copy(balance = 0, lifetimeEarned = 0, totalDeducted = 0))
    }

    /**
     * Decides days whose counted tasks are all resolved, so never while one is overdue or expired. The
     * row of a past day never changes again. Today's row is worked out anew, because a task added later
     * today makes the day open again. [resolvedDay] may be long ago.
     */
    private suspend fun settleDays(today: Long, resolvedDay: Long = today) {
        val known = scores.dayResults().associateBy { it.epochDay }
        occurrences.between(minOf(today - MAX_CATCH_UP_DAYS, resolvedDay), today).filter { !it.archived }.groupBy { it.epochDay }
            .filter { (day, _) -> day == today || day !in known }
            .forEach { (day, items) ->
                val counted = items.filter { it.state.isCounted }
                if (counted.isEmpty() || items.any { !it.state.isFinal }) {
                    if (day in known) scores.deleteDay(day)
                    return@forEach
                }
                val completed = counted.count { it.state == OccurrenceState.COMPLETED }
                val mode = counted.maxOf { it.mode }
                val result = DailyResult(
                    day, completed, counted.size, mode, DailyStreak.isReached(mode, completed, counted.size),
                    decidedAt = known[day]?.decidedAt ?: time.now(),
                )
                if (result != known[day]) scores.saveDay(result)
            }
        // The last task of today was deleted before it began.
        if (today in known && occurrences.between(today, today).none { !it.archived }) scores.deleteDay(today)
    }

    private suspend fun facts(): ProgressFacts {
        val counts = scores.counts()
        return ProgressFacts(
            completed = counts.completed,
            strictCompleted = counts.strictCompleted,
            longestStreak = scores.longestStreak(),
            lifetimeEarned = scores.profile()?.lifetimeEarned ?: 0,
            perfectDays = scores.days(0, time.today()).count { it.isPerfect },
        )
    }

    private suspend fun unlockAchievements(): List<Achievement> {
        val known = scores.achievements().map { it.key }.toSet()
        val facts = facts()
        val fresh = Achievement.entries.filter { it.name !in known && it.isReached(facts) }
        scores.unlock(fresh.map { UnlockedAchievement(it.name, time.now()) })
        return fresh
    }

    // endregion

    private suspend fun move(
        item: TaskOccurrence,
        to: OccurrenceState,
        edit: (TaskOccurrence) -> TaskOccurrence = { it },
    ): TaskOccurrence {
        check(StateMachine.canMove(item.state, to)) { "Illegal transition ${item.state} -> $to" }
        return edit(item).copy(state = to).also { occurrences.update(it) }
    }

    /** Moves to a final state and applies points and streak in the same transaction. */
    private suspend fun finish(
        item: TaskOccurrence,
        to: OccurrenceState,
        edit: (TaskOccurrence) -> TaskOccurrence = { it },
    ): Pair<TaskOccurrence, PointChange?> {
        val now = time.now()
        val done = move(item, to) {
            edit(it).copy(finishedAt = now, overtime = if (it.activatedAt != null) maxOf(0, now - it.effectiveEnd) else 0)
                .with(it.breakState.stop(time.reading()))
        }
        settleDays(time.today(), item.epochDay)
        val type = when (to) {
            OccurrenceState.COMPLETED -> TransactionType.TASK_COMPLETED
            OccurrenceState.SKIPPED -> TransactionType.TASK_SKIPPED
            else -> return done to null
        }
        val profile = scores.profile() ?: UserProfile()
        val change = if (type == TransactionType.TASK_COMPLETED) {
            PointsCalculator.earn(profile.totals, item.points)
        } else {
            PointsCalculator.penalize(profile.totals)
        }
        scores.insert(
            PointTransaction(
                occurrenceId = item.id,
                taskTitle = item.title,
                type = type,
                intended = change.intended,
                actual = change.actual,
                balanceAfter = change.totals.balance,
                createdAt = now,
            ),
        )
        scores.saveProfile(profile.with(change.totals))
        updateStreak(item, to)
        return done to change
    }

    private suspend fun updateStreak(item: TaskOccurrence, result: OccurrenceState) {
        val old = scores.streak(item.taskId) ?: TaskStreak(item.taskId, 0, 0)
        val new = StreakCalculator.apply(StreakValue(old.current, old.longest), result)
        if (new.current == 0 && old.current > 0) {
            scores.insertStreakRecord(
                StreakRecord(
                    taskId = item.taskId,
                    length = old.current,
                    startDay = old.startedDay ?: item.epochDay,
                    endDay = item.epochDay,
                    endedBy = result,
                ),
            )
        }
        val startedDay = if (new.current == 0) null else old.startedDay ?: item.epochDay
        scores.saveStreak(TaskStreak(item.taskId, new.current, new.longest, startedDay))
    }

    companion object {
        const val MAX_TITLE = 100
        const val MAX_NOTE = 1000
        const val MAX_CATCH_UP_DAYS = 30L
        private const val CLOCK_TOLERANCE_MS = 60_000L
    }
}
