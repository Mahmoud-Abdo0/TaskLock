package com.tasklock.app.domain

enum class TransactionType { TASK_COMPLETED, TASK_SKIPPED, TASK_MISSED }

data class PointTotals(val balance: Long = 0, val lifetimeEarned: Long = 0, val totalDeducted: Long = 0)

data class PointChange(val intended: Int, val actual: Int, val totals: PointTotals)

/** The only source of a task's reward. There is no way to choose points by hand. */
object RewardPolicy {
    const val LONG_TASK_MS = 60 * 60_000L

    /** Exactly 60 minutes counts as long. The duration is compared as it is, without rounding. */
    fun reward(mode: CommitmentMode, originalDurationMs: Long): Int {
        val long = originalDurationMs >= LONG_TASK_MS
        return when (mode) {
            CommitmentMode.FLEXIBLE -> 1
            CommitmentMode.MODERATE -> if (long) 5 else 2
            CommitmentMode.STRICT -> if (long) 10 else 7
        }
    }
}

object PointsCalculator {
    const val PENALTY = 2

    /** Highest reward found in records made by version 1.0.0, where points were chosen by hand. */
    const val MAX_RECORDED_POINTS = 1000

    fun earn(totals: PointTotals, points: Int): PointChange {
        require(points >= 0) { "Points must not be negative" }
        return PointChange(
            intended = points,
            actual = points,
            totals = totals.copy(
                balance = totals.balance + points,
                lifetimeEarned = totals.lifetimeEarned + points,
            ),
        )
    }

    /** Deducts at most what the user has, so the balance never goes below zero. */
    fun penalize(totals: PointTotals, penalty: Int = PENALTY): PointChange {
        require(penalty >= 0) { "Penalty must not be negative" }
        val actual = minOf(totals.balance, penalty.toLong()).toInt()
        return PointChange(
            intended = penalty,
            actual = actual,
            totals = totals.copy(
                balance = totals.balance - actual,
                totalDeducted = totals.totalDeducted + actual,
            ),
        )
    }
}

data class StreakValue(val current: Int = 0, val longest: Int = 0)

object StreakCalculator {
    fun apply(streak: StreakValue, result: OccurrenceState): StreakValue = when (result) {
        OccurrenceState.COMPLETED -> {
            val next = streak.current + 1
            StreakValue(current = next, longest = maxOf(streak.longest, next))
        }
        OccurrenceState.SKIPPED, OccurrenceState.MISSED -> streak.copy(current = 0)
        else -> streak
    }
}

/** Based on lifetime points, so penalties never lower a level. */
enum class DisciplineLevel(val threshold: Long) {
    BEGINNER(0),
    CONSISTENT(100),
    DISCIPLINED(500),
    ADVANCED(1500),
    ELITE(4000),
    GARDENER(8000);

    val next: DisciplineLevel? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(lifetimeEarned: Long): DisciplineLevel = entries.last { lifetimeEarned >= it.threshold }

        /** Progress from this level to the next, 0..1. */
        fun progress(lifetimeEarned: Long): Float {
            val level = of(lifetimeEarned)
            val next = level.next ?: return 1f
            return (lifetimeEarned - level.threshold).toFloat() / (next.threshold - level.threshold)
        }
    }
}

/** Facts taken from stored records that achievements and challenges are measured against. */
data class ProgressFacts(
    val completed: Int = 0,
    val strictCompleted: Int = 0,
    val longestStreak: Int = 0,
    val lifetimeEarned: Long = 0,
    val perfectDays: Int = 0,
)

enum class Achievement(val target: Int, private val measure: (ProgressFacts) -> Long) {
    FIRST_TASK(1, { it.completed.toLong() }),
    TEN_TASKS(10, { it.completed.toLong() }),
    FIFTY_TASKS(50, { it.completed.toLong() }),
    HUNDRED_TASKS(100, { it.completed.toLong() }),
    STREAK_3(3, { it.longestStreak.toLong() }),
    STREAK_7(7, { it.longestStreak.toLong() }),
    STREAK_30(30, { it.longestStreak.toLong() }),
    PERFECT_DAY(1, { it.perfectDays.toLong() }),
    PERFECT_WEEK(7, { it.perfectDays.toLong() }),
    STRICT_10(10, { it.strictCompleted.toLong() }),
    POINTS_500(500, { it.lifetimeEarned });

    fun progress(facts: ProgressFacts): Int = measure(facts).coerceAtMost(target.toLong()).toInt()
    fun isReached(facts: ProgressFacts): Boolean = measure(facts) >= target
}

/** Totals for one calendar day, built from finished occurrences. */
data class DayTotals(val epochDay: Long, val completed: Int, val skipped: Int, val missed: Int, val open: Int = 0) {
    val counted: Int get() = completed + skipped + missed
    val percent: Int get() = if (counted == 0) 0 else completed * 100 / counted
    val isPerfect: Boolean get() = completed > 0 && skipped == 0 && missed == 0 && open == 0
}

/**
 * The streak of a whole day. A day succeeds when enough of its counted tasks were completed. When a
 * day mixes modes, the strictest one decides, so an easy task can never soften a hard day.
 */
object DailyStreak {
    fun requiredPercent(mode: CommitmentMode): Int = when (mode) {
        CommitmentMode.FLEXIBLE -> 75
        CommitmentMode.MODERATE -> 90
        CommitmentMode.STRICT -> 100
    }

    /** Compared without rounding: 89.9 percent does not reach 90. */
    fun isReached(mode: CommitmentMode, completed: Int, eligible: Int): Boolean =
        eligible > 0 && completed * 100L >= requiredPercent(mode).toLong() * eligible

    /** [results] in order of days. Days without tasks are not in the list and change nothing. */
    fun count(results: List<Boolean>): StreakValue = results.fold(StreakValue()) { streak, reached ->
        StreakCalculator.apply(streak, if (reached) OccurrenceState.COMPLETED else OccurrenceState.MISSED)
    }
}

enum class WeeklyChallenge(val target: Int) {
    TEN_THIS_WEEK(10),
    THREE_PERFECT_DAYS(3),
    FIVE_WITHOUT_SLIP(5);

    fun progress(week: List<DayTotals>): Int = when (this) {
        TEN_THIS_WEEK -> week.sumOf { it.completed }
        THREE_PERFECT_DAYS -> week.count { it.isPerfect }
        FIVE_WITHOUT_SLIP -> if (week.any { it.skipped + it.missed > 0 }) 0 else week.sumOf { it.completed }
    }.coerceAtMost(target)
}