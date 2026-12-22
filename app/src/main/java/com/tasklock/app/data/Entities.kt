package com.tasklock.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.tasklock.app.domain.BreakPolicy
import com.tasklock.app.domain.BreakState
import com.tasklock.app.domain.ClockReading
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.FailureReason
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.PointTotals
import com.tasklock.app.domain.ScheduleSpec
import com.tasklock.app.domain.TimeWindow
import com.tasklock.app.domain.TransactionType
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "tasks")
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val startMinute: Int,
    val endMinute: Int,
    /** Bit mask, Monday is bit 0. Zero means the task happens once, on [onceDay]. */
    val repeatDays: Int,
    val onceDay: Long? = null,
    /** Worked out by RewardPolicy when the task is saved. The user never chooses it. */
    val points: Int,
    val mode: CommitmentMode,
    val confirmCompletion: Boolean = true,
    val restrictApps: Boolean = true,
    val createdAt: Long,
    /** Windows that ended before this moment are never created, so edits cannot cause old penalties. */
    val effectiveFrom: Long,
    /** Deleted tasks are hidden but kept, because history and points refer to them. */
    val deletedAt: Long? = null,
    /** Minutes before the deadline for one reminder, or 0. Only for tasks longer than an hour. */
    val reminderMinutes: Int = 0,
    /** Apps chosen for this task, one package per line. Null means the list in the settings. */
    val customApps: String? = null,
) {
    val schedule: ScheduleSpec get() = ScheduleSpec(startMinute, endMinute, repeatDays, onceDay)
}

/** Stored as one package per line, because package names never contain a line break. */
object AppList {
    fun encode(apps: Set<String>?): String? = apps?.sorted()?.joinToString("\n")

    fun decode(text: String?): Set<String>? = text?.split('\n')?.filter { it.isNotBlank() }?.toSet()
}

/** One task on one day. The id and the unique index both make a second record impossible. */
@Serializable
@Entity(
    tableName = "occurrences",
    foreignKeys = [ForeignKey(entity = Task::class, parentColumns = ["id"], childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["taskId", "epochDay"], unique = true), Index("epochDay"), Index("state")],
)
data class TaskOccurrence(
    @PrimaryKey val id: String,
    val taskId: Long,
    val epochDay: Long,
    val title: String,
    /** The reward, fixed when the record is made. Later rule changes cannot touch it. */
    val points: Int,
    val mode: CommitmentMode,
    val confirmCompletion: Boolean,
    val restrictApps: Boolean,
    /** The deadline as first planned. [effectiveEnd] is the deadline after any postponement. */
    val scheduledStart: Long,
    val scheduledEnd: Long,
    /** Differs from the scheduled time after a postponement, or when an earlier task ran late. */
    val effectiveStart: Long,
    val effectiveEnd: Long,
    val state: OccurrenceState = OccurrenceState.PENDING,
    val postponeCount: Int = 0,
    val activatedAt: Long? = null,
    val activatedBootCount: Int? = null,
    val notifiedAt: Long? = null,
    val finishedAt: Long? = null,
    val note: String = "",
    val failure: FailureReason? = null,
    /** Set by a reset in version 1.0.0. The record stays so the day cannot be scored twice. */
    val archived: Boolean = false,
    /** Planned length in milliseconds. Points and Break Period never follow anything else. */
    val originalDuration: Long = 0,
    /** When this task should have begun but an earlier one was still unfinished. */
    val waitingSince: Long? = null,
    val breakAllowance: Long = 0,
    val breakUsed: Long = 0,
    /** Rest of the running Break Period, counted from the three clock readings below. */
    val breakPlanned: Long = 0,
    val breakWall: Long? = null,
    val breakElapsed: Long? = null,
    val breakBoot: Int? = null,
    val reminderMinutes: Int = 0,
    /** The deadline the last reminder was about. A moved deadline therefore gets its own reminder. */
    val reminderFor: Long? = null,
    /** The start the last upcoming-task notification was about. */
    val upcomingFor: Long? = null,
    /** Time between the deadline and the moment the user resolved the task. Never affects the reward. */
    val overtime: Long = 0,
    /** Copied from the task when the record is made, like [restrictApps]. Null means the settings. */
    val customApps: String? = null,
) {
    val window: TimeWindow get() = TimeWindow(effectiveStart, effectiveEnd)

    val breakState: BreakState
        get() {
            val anchor = if (breakWall != null && breakElapsed != null && breakBoot != null) {
                ClockReading(breakWall, breakElapsed, breakBoot)
            } else {
                null
            }
            return BreakState(breakAllowance, breakUsed, breakPlanned, anchor)
        }

    fun with(state: BreakState) = copy(
        breakUsed = state.used,
        breakPlanned = state.planned,
        breakWall = state.anchor?.wall,
        breakElapsed = state.anchor?.elapsed,
        breakBoot = state.anchor?.boot,
    )

    /** Moment of the pre-deadline reminder, or null when there is none. */
    val reminderAt: Long? get() = if (reminderMinutes > 0) effectiveEnd - reminderMinutes * 60_000L else null

    companion object {
        fun idFor(taskId: Long, epochDay: Long) = "$taskId:$epochDay"

        fun create(task: Task, epochDay: Long, window: TimeWindow) = TaskOccurrence(
            id = idFor(task.id, epochDay),
            taskId = task.id,
            epochDay = epochDay,
            title = task.title,
            points = task.points,
            mode = task.mode,
            confirmCompletion = task.confirmCompletion,
            restrictApps = task.restrictApps,
            scheduledStart = window.start,
            scheduledEnd = window.end,
            effectiveStart = window.start,
            effectiveEnd = window.end,
            originalDuration = task.schedule.durationMillis,
            breakAllowance = BreakPolicy.allowance(task.mode, task.schedule.durationMillis),
            reminderMinutes = task.reminderMinutes,
            customApps = task.customApps,
        )
    }
}

/** Result of one finished day. The day itself is the key, so a day can never count twice. */
@Serializable
@Entity(tableName = "daily_results")
data class DailyResult(
    @PrimaryKey val epochDay: Long,
    val completed: Int,
    val eligible: Int,
    /** The strictest mode of that day, which set the required percentage. */
    val mode: CommitmentMode,
    val reached: Boolean,
    val decidedAt: Long,
)

/** At most one transaction can exist per occurrence. */
@Serializable
@Entity(
    tableName = "point_transactions",
    foreignKeys = [ForeignKey(entity = TaskOccurrence::class, parentColumns = ["id"], childColumns = ["occurrenceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["occurrenceId"], unique = true), Index("createdAt")],
)
data class PointTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val occurrenceId: String,
    val taskTitle: String,
    val type: TransactionType,
    /** Points the rule asked for: the task's points, or the full penalty. */
    val intended: Int,
    /** Points really added or removed. Smaller than [intended] when the balance was too low. */
    val actual: Int,
    val balanceAfter: Long,
    val createdAt: Long,
)

@Serializable
@Entity(
    tableName = "task_streaks",
    foreignKeys = [ForeignKey(entity = Task::class, parentColumns = ["id"], childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
)
data class TaskStreak(
    @PrimaryKey val taskId: Long,
    val current: Int,
    val longest: Int,
    val startedDay: Long? = null,
)

/** A streak that has ended. */
@Serializable
@Entity(
    tableName = "streak_history",
    foreignKeys = [ForeignKey(entity = Task::class, parentColumns = ["id"], childColumns = ["taskId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("taskId")],
)
data class StreakRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val length: Int,
    val startDay: Long,
    val endDay: Long,
    val endedBy: OccurrenceState,
)

/** Single row: point totals plus the optional local account. */
@Serializable
@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val id: Int = SINGLE_ID,
    val balance: Long = 0,
    val lifetimeEarned: Long = 0,
    val totalDeducted: Long = 0,
    val username: String? = null,
    val passwordHash: String? = null,
    val passwordSalt: String? = null,
    val passwordIterations: Int = 0,
) {
    val totals: PointTotals get() = PointTotals(balance, lifetimeEarned, totalDeducted)
    val hasAccount: Boolean get() = username != null

    fun with(totals: PointTotals) =
        copy(balance = totals.balance, lifetimeEarned = totals.lifetimeEarned, totalDeducted = totals.totalDeducted)

    /** Credentials are never printed, not even as a hash. */
    override fun toString() = "UserProfile(balance=$balance, hasAccount=$hasAccount)"

    companion object {
        const val SINGLE_ID = 1
    }
}

@Serializable
@Entity(tableName = "achievements")
data class UnlockedAchievement(@PrimaryKey val key: String, val unlockedAt: Long)
