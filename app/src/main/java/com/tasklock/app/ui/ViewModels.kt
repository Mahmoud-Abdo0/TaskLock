package com.tasklock.app.ui

import android.content.res.Resources
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tasklock.app.AppContainer
import com.tasklock.app.R
import com.tasklock.app.data.ActionResult
import com.tasklock.app.data.AppList
import com.tasklock.app.data.AppSettings
import com.tasklock.app.data.DailyResult
import com.tasklock.app.data.DraftError
import com.tasklock.app.data.PointTransaction
import com.tasklock.app.data.SaveResult
import com.tasklock.app.data.StateCounts
import com.tasklock.app.data.StreakHistoryRow
import com.tasklock.app.data.Task
import com.tasklock.app.data.TaskDraft
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.data.TaskStreakRow
import com.tasklock.app.data.UserProfile
import com.tasklock.app.domain.Achievement
import com.tasklock.app.domain.DailyStreak
import com.tasklock.app.domain.DayTotals
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.ProgressFacts
import com.tasklock.app.domain.StreakValue
import com.tasklock.app.system.DeviceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/** A message for the user, translated when it is shown. */
data class Message(@param:StringRes val text: Int, val args: List<Any> = emptyList())

@Composable
inline fun <reified T : ViewModel> containerViewModel(key: String? = null, crossinline create: (AppContainer) -> T): T {
    val container = LocalContainer.current
    return viewModel(key = key) { create(container) }
}

/** Today's date, which changes while the app stays open past midnight. */
private fun todayFlow(container: AppContainer): Flow<Long> = flow {
    while (true) {
        emit(container.time.today())
        delay(15_000)
    }
}.distinctUntilChanged()

private fun <T> Flow<T>.asState(model: ViewModel, initial: T): StateFlow<T> =
    stateIn(model.viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

/** Follows the phone's region, for example Saturday in Egypt, and not the app language. */
fun firstDayOfWeek(): DayOfWeek = WeekFields.of(Resources.getSystem().configuration.locales[0]).firstDayOfWeek

fun weekStart(epochDay: Long): Long =
    LocalDate.ofEpochDay(epochDay).with(TemporalAdjusters.previousOrSame(firstDayOfWeek())).toEpochDay()

/** App-wide state: settings, permissions, messages and actions on occurrences. */
class AppViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings?> = container.settings.settings.map<AppSettings, AppSettings?> { it }.asState(this, null)

    private val mutableMessages = MutableSharedFlow<Message>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: SharedFlow<Message> = mutableMessages

    private val refresh = MutableStateFlow(0)
    val status: StateFlow<DeviceStatus?> = combine(
        refresh, container.settings.settings, container.settings.device,
        com.tasklock.app.restriction.RestrictionController.serviceConnected,
    ) { _, settings, device, _ -> container.status.read(settings, device) as DeviceStatus? }.asState(this, null)

    fun show(text: Int, vararg args: Any) {
        mutableMessages.tryEmit(Message(text, args.toList()))
    }

    /** Permissions can only change while the user is elsewhere, so they are read again on return. */
    fun onResume() {
        refresh.update { it + 1 }
        container.coordinator.requestSync()
    }

    fun onTick() = container.coordinator.syncIfDue()

    fun updateSettings(change: (AppSettings) -> AppSettings) = run {
        container.settings.update(change)
        container.notifier.updateChannels(container.settings.current())
        container.coordinator.sync()
        refresh.update { it + 1 }
    }

    /** The disclosure covers both the app in front and the list of visible windows. */
    fun setConsent(given: Boolean) =
        run { container.settings.updateDevice { it.copy(accessibilityConsent = given, windowConsent = given) } }

    fun complete(item: TaskOccurrence, note: String) = act { container.coordinator.complete(item.id, note) }
    fun skip(item: TaskOccurrence, waitedMillis: Long) = act { container.coordinator.skip(item.id, waitedMillis) }
    fun postpone(item: TaskOccurrence, minutes: Int) = act { container.coordinator.postpone(item.id, minutes) }
    fun emergency(item: TaskOccurrence) = act { container.coordinator.emergency(item.id) }
    fun startBreak(item: TaskOccurrence, millis: Long) = act { container.coordinator.startBreak(item.id, millis) }
    fun endBreak(item: TaskOccurrence) = act { container.coordinator.endBreak(item.id) }

    fun setNote(item: TaskOccurrence, note: String) = run {
        container.engine.setNote(item.id, note)
        show(R.string.note_saved)
    }

    fun deleteTask(task: Task) = run {
        when (container.coordinator.delete(task.id)) {
            is SaveResult.Saved -> show(R.string.task_deleted)
            SaveResult.InProgress -> show(R.string.error_in_progress)
            else -> show(R.string.error_generic)
        }
    }

    fun resetStatistics() = run {
        container.coordinator.resetEverything()
        show(R.string.reset_done)
    }

    /** The plant of this level was shown. Reaching it again after a restart plays no animation. */
    fun setSeenLevel(level: Int) = run { container.settings.updateDevice { it.copy(seenLevel = level) } }

    fun setFocusTimer(minutes: Int) = run { container.coordinator.setFocusTimer(minutes) }

    fun start(item: TaskOccurrence) = run {
        if (container.coordinator.start(item.id) is ActionResult.Done) show(R.string.msg_started) else show(R.string.msg_not_allowed)
    }

    private fun act(action: suspend () -> ActionResult) = run {
        when (val result = action()) {
            is ActionResult.Done -> announce(result)
            ActionResult.AlreadyProcessed -> show(R.string.msg_already)
            ActionResult.NotAllowed -> show(R.string.msg_not_allowed)

        }
    }

    private fun announce(result: ActionResult.Done) {
        val change = result.change
        when (result.occurrence.state) {
            OccurrenceState.COMPLETED -> show(R.string.msg_completed, change?.actual ?: 0)
            OccurrenceState.SKIPPED -> show(R.string.msg_skipped, change?.actual ?: 0)
            OccurrenceState.POSTPONED -> show(R.string.msg_postponed, EpochTime(result.occurrence.effectiveStart))
            OccurrenceState.EMERGENCY_INTERRUPTED -> show(R.string.msg_emergency)
            OccurrenceState.ACTIVE, OccurrenceState.OVERDUE ->
                show(if (result.occurrence.breakState.isRunning) R.string.msg_break_started else R.string.msg_break_ended)
            else -> Unit
        }
        result.unlocked.forEach { show(R.string.msg_achievement, ResText(it.label)) }
    }

    /** Runs in the application scope: leaving the screen must not stop a change half way through its follow-up. */
    private fun run(block: suspend () -> Unit) {
        container.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TaskLock", "Action failed", e)
                show(R.string.error_generic)
            }
        }
    }
}

/** Message arguments that depend on the language or the clock format. */
data class EpochTime(val millis: Long)
data class ResText(@param:StringRes val id: Int)

data class HomeState(
    val profile: UserProfile = UserProfile(),
    val today: Long = 0,
    val items: List<TaskOccurrence> = emptyList(),
    /** The current task, at most one. */
    val running: List<TaskOccurrence> = emptyList(),
    /** Their time ended before they could begin. They need a decision. */
    val expired: List<TaskOccurrence> = emptyList(),
    val seenLevel: Int = -1,
    val next: TaskOccurrence? = null,
    val streaks: List<TaskStreakRow> = emptyList(),
    val hasTasks: Boolean = true,
    val dayStreak: StreakValue = StreakValue(),
) {
    val completed: Int get() = items.count { it.state == OccurrenceState.COMPLETED }
    val remaining: Int get() = items.count { !it.state.isFinal }

    /** Emergencies and technical failures are left out, so they never lower the percentage. */
    val percent: Int
        get() {
            val total = items.count { it.state.isCounted || !it.state.isFinal }
            return if (total == 0) 0 else completed * 100 / total
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(container: AppContainer) : ViewModel() {
    private val occurrences = container.db.occurrences()

    val state: StateFlow<HomeState?> = todayFlow(container).flatMapLatest { today ->
        combine(
            container.db.scores().observeProfile(),
            occurrences.observeBetween(today, today),
            occurrences.observeOpen(),
            container.db.scores().observeStreaks(),
            container.db.tasks().observeTasks(),
        ) { profile, items, open, streaks, tasks ->
            // Records from before a reset in version 1.0.0. The statistics leave them out as well.
            val todayItems = items.filter { !it.archived }
            HomeState(
                profile = profile ?: UserProfile(),
                today = today,
                items = todayItems,
                running = open.filter { it.state.isCurrent },
                expired = open.filter { it.state == OccurrenceState.EXPIRED },
                next = open.firstOrNull { it.state == OccurrenceState.PENDING },
                streaks = streaks.filter { it.current > 0 }.take(3),
                // A deleted task keeps today's history, so "no tasks yet" would contradict today's summary.
                hasTasks = tasks.isNotEmpty() || todayItems.isNotEmpty(),
            )
        }.combine(container.db.scores().observeDayResults()) { state, days ->
            state.copy(dayStreak = DailyStreak.count(days.map { it.reached }))
        }.combine(container.settings.device) { state, device -> state.copy(seenLevel = device.seenLevel) as HomeState? }
    }.asState(this, null)
}

data class ScheduleState(val day: Long, val today: Long, val items: List<TaskOccurrence>, val planned: Boolean)

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleViewModel(private val container: AppContainer) : ViewModel() {
    private val offset = MutableStateFlow(0L)

    val state: StateFlow<ScheduleState?> = combine(todayFlow(container), offset) { today, move -> today to today + move }
        .flatMapLatest { (today, day) ->
            combine(
                container.db.occurrences().observeBetween(day, day), container.db.tasks().observeTasks(),
            ) { stored, tasks ->
                // Records exist up to tomorrow. Later days are worked out from the tasks themselves.
                val planned = day > today + 1
                val items = if (planned) plan(tasks, day) else stored
                ScheduleState(day, today, items, planned) as ScheduleState?
            }
        }.asState(this, null)

    private fun plan(tasks: List<Task>, day: Long): List<TaskOccurrence> = tasks
        .filter { it.schedule.occursOn(day) }
        .map { TaskOccurrence.create(it, day, it.schedule.windowOn(day, container.time.zone())) }
        .sortedBy { it.effectiveStart }

    fun move(days: Long) = offset.update { it + days }
    fun goToToday() = offset.update { 0 }
}

enum class TaskFilter { ALL, UPCOMING, ACTIVE, COMPLETED, SKIPPED, MISSED, NOT_COUNTED }

data class TasksState(
    val tasks: List<Task> = emptyList(),
    val open: List<TaskOccurrence> = emptyList(),
    val finished: List<TaskOccurrence> = emptyList(),
) {
    fun occurrences(filter: TaskFilter): List<TaskOccurrence> = when (filter) {
        TaskFilter.ALL -> emptyList()
        TaskFilter.UPCOMING -> open.filter { it.state == OccurrenceState.PENDING }
        TaskFilter.ACTIVE -> open.filter { it.state != OccurrenceState.PENDING }
        TaskFilter.COMPLETED -> finished.filter { it.state == OccurrenceState.COMPLETED }
        TaskFilter.SKIPPED -> finished.filter { it.state == OccurrenceState.SKIPPED }
        TaskFilter.MISSED -> finished.filter { it.state == OccurrenceState.MISSED }
        TaskFilter.NOT_COUNTED -> finished.filter { !it.state.isCounted }
    }
}

class TasksViewModel(container: AppContainer) : ViewModel() {
    val state: StateFlow<TasksState?> = combine(
        container.db.tasks().observeTasks(),
        container.db.occurrences().observeOpen(),
        container.db.occurrences().observeFinished(MAX_ROWS),
    ) { tasks, open, finished -> TasksState(tasks, open, finished) as TasksState? }.asState(this, null)

    private companion object {
        const val MAX_ROWS = 500
    }
}

data class EditorState(
    val draft: TaskDraft = TaskDraft(),
    val loading: Boolean = true,
    val saving: Boolean = false,
    val errors: Set<DraftError> = emptySet(),
    val conflict: Task? = null,
    val failure: Int? = null,
    val saved: Boolean = false,
    /** The draft as it was loaded, to know whether leaving would lose changes. */
    val original: TaskDraft? = null,
) {
    val changed: Boolean get() = !loading && !saved && original != null && draft != original
}

class EditorViewModel(private val container: AppContainer, taskId: Long) : ViewModel() {
    private val mutable = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = mutable

    init {
        viewModelScope.launch {
            val task = if (taskId == 0L) null else container.db.tasks().byId(taskId)
            val draft = if (task == null) {
                TaskDraft(mode = container.settings.current().defaultMode, onceDay = container.time.today())
            } else {
                TaskDraft(
                    task.id, task.title, task.description, task.startMinute, task.endMinute, task.repeatDays,
                    task.onceDay ?: container.time.today(), task.mode, task.confirmCompletion, task.restrictApps,
                    task.reminderMinutes, AppList.decode(task.customApps),
                )
            }
            mutable.value = EditorState(draft = draft, loading = false, original = draft)
        }
    }

    fun edit(change: (TaskDraft) -> TaskDraft) =
        mutable.update { it.copy(draft = change(it.draft), errors = emptySet(), conflict = null, failure = null) }


    fun save() {
        if (mutable.value.saving) return
        mutable.update { it.copy(saving = true, errors = emptySet(), conflict = null, failure = null) }
        viewModelScope.launch {
            val result = runCatching { container.coordinator.save(mutable.value.draft) }
                .onFailure { if (it is CancellationException) throw it else Log.e("TaskLock", "Saving failed", it) }
                .getOrNull()
            mutable.update { state ->
                when (result) {
                    is SaveResult.Saved -> state.copy(saved = true)
                    is SaveResult.Invalid -> state.copy(saving = false, errors = result.errors)
                    is SaveResult.Conflict -> state.copy(saving = false, conflict = result.with)
                    SaveResult.InProgress -> state.copy(saving = false, failure = R.string.error_in_progress)
                    SaveResult.NotFound -> state.copy(saving = false, failure = R.string.error_not_found)
                    null -> state.copy(saving = false, failure = R.string.error_generic)
                }
            }
        }
    }
}

data class StatsState(
    val profile: UserProfile,
    val counts: StateCounts,
    val longestStreak: Int,
    val streaks: List<TaskStreakRow>,
    val streakHistory: List<StreakHistoryRow>,
    val today: Long,
    /** The last 30 days, today included. */
    val days: List<DayTotals>,
    val transactions: List<PointTransaction>,
    val unlocked: Map<String, Long>,
    val perfectDays: Int,
    val dayResults: List<DailyResult> = emptyList(),
) {
    val dayStreak: StreakValue get() = DailyStreak.count(dayResults.map { it.reached })
    val week: List<DayTotals> get() = days.filter { it.epochDay >= weekStart(today) }
    val facts: ProgressFacts
        get() = ProgressFacts(counts.completed, counts.strictCompleted, longestStreak, profile.lifetimeEarned, perfectDays)

    fun isUnlocked(achievement: Achievement) = achievement.name in unlocked
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(container: AppContainer) : ViewModel() {
    private val scores = container.db.scores()

    val state: StateFlow<StatsState?> = todayFlow(container).flatMapLatest { today ->
        val numbers = combine(
            scores.observeProfile(), scores.observeCounts(), scores.observeLongestStreak(), scores.observeDays(0, today),
        ) { profile, counts, longest, days ->
            StatsState(
                profile = profile ?: UserProfile(), counts = counts, longestStreak = longest, streaks = emptyList(),
                streakHistory = emptyList(), today = today, days = days.filter { it.epochDay > today - 30 },
                transactions = emptyList(), unlocked = emptyMap(), perfectDays = days.count { it.isPerfect },
            )
        }
        combine(
            numbers, scores.observeStreaks(), scores.observeStreakHistory(), scores.observeTransactions(), scores.observeAchievements(),
        ) { base, streaks, history, transactions, unlocked ->
            base.copy(
                streaks = streaks, streakHistory = history, transactions = transactions,
                unlocked = unlocked.associate { it.key to it.unlockedAt },
            )
        }.combine(scores.observeDayResults()) { state, days -> state.copy(dayResults = days) as StatsState? }
    }.asState(this, null)
}

data class CalendarState(
    val month: YearMonth,
    val today: Long,
    val selected: Long,
    val days: Map<Long, DayTotals>,
    val items: List<TaskOccurrence>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(container: AppContainer) : ViewModel() {
    private val today = container.time.today()
    private val month = MutableStateFlow(YearMonth.from(LocalDate.ofEpochDay(today)))
    private val selected = MutableStateFlow(today)

    val state: StateFlow<CalendarState?> = combine(month, selected) { m, s -> m to s }.flatMapLatest { (m, s) ->
        // Whole weeks are loaded, because the first and last week also contain days of other months.
        val from = weekStart(m.atDay(1).toEpochDay())
        val to = weekStart(m.atEndOfMonth().toEpochDay()) + 6
        combine(
            container.db.scores().observeDays(from, to), container.db.occurrences().observeBetween(s, s),
        ) { days, items ->
            CalendarState(m, today, s, days.associateBy { it.epochDay }, items.filter { !it.archived }) as CalendarState?
        }
    }.asState(this, null)

    fun moveMonth(by: Long) = month.update { it.plusMonths(by) }
    fun select(day: Long) = selected.update { day }
}
