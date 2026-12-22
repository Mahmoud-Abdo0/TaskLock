package com.tasklock.app

import com.tasklock.app.domain.BreakPolicy
import com.tasklock.app.domain.BreakState
import com.tasklock.app.domain.ClockReading
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.ConflictDetector
import com.tasklock.app.domain.DailyStreak
import com.tasklock.app.domain.DayTotals
import com.tasklock.app.domain.DisciplineLevel
import com.tasklock.app.domain.FailurePolicy
import com.tasklock.app.domain.FailureReason
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.PointTotals
import com.tasklock.app.domain.PointsCalculator
import com.tasklock.app.domain.ReminderPolicy
import com.tasklock.app.domain.RewardPolicy
import com.tasklock.app.domain.ScheduleSpec
import com.tasklock.app.domain.StateMachine
import com.tasklock.app.domain.StreakCalculator
import com.tasklock.app.domain.StreakValue
import com.tasklock.app.domain.WeeklyChallenge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class DomainTest {
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private fun weekly(start: Int, end: Int, vararg days: DayOfWeek) =
        ScheduleSpec(start, end, days.sumOf { ScheduleSpec.bit(it) }, null)
    private fun once(start: Int, end: Int, date: String) = ScheduleSpec(start, end, 0, day(date))

    @Test
    fun `penalty with one point deducts one and records two as intended`() {
        val change = PointsCalculator.penalize(PointTotals(balance = 1, lifetimeEarned = 1))
        assertEquals(2, change.intended)
        assertEquals(1, change.actual)
        assertEquals(PointTotals(0, 1, 1), change.totals)
    }

    @Test
    fun `penalty on empty balance deducts nothing`() {
        val change = PointsCalculator.penalize(PointTotals())
        assertEquals(0, change.actual)
        assertEquals(0L, change.totals.balance)
    }

    @Test
    fun `earning raises balance and lifetime but not deductions`() {
        assertEquals(PointTotals(15, 35, 20), PointsCalculator.earn(PointTotals(5, 25, 20), 10).totals)
    }

    @Test
    fun `streak grows resets and ignores neutral results`() {
        val three = StreakValue(3, 5)
        assertEquals(StreakValue(4, 5), StreakCalculator.apply(three, OccurrenceState.COMPLETED))
        assertEquals(StreakValue(6, 6), StreakCalculator.apply(StreakValue(5, 5), OccurrenceState.COMPLETED))
        assertEquals(StreakValue(0, 5), StreakCalculator.apply(three, OccurrenceState.SKIPPED))
        assertEquals(StreakValue(0, 5), StreakCalculator.apply(three, OccurrenceState.MISSED))
        listOf(OccurrenceState.POSTPONED, OccurrenceState.EMERGENCY_INTERRUPTED, OccurrenceState.TECHNICAL_FAILURE).forEach {
            assertEquals(three, StreakCalculator.apply(three, it))
        }
    }

    @Test
    fun `final states never change`() {
        OccurrenceState.entries.filter { it.isFinal }.forEach { from ->
            OccurrenceState.entries.forEach { to -> assertFalse("$from -> $to", StateMachine.canMove(from, to)) }
        }
    }

    @Test
    fun `nothing becomes missed and nothing is completed before its time`() {
        OccurrenceState.entries.forEach { assertFalse("$it", StateMachine.canMove(it, OccurrenceState.MISSED)) }
        assertFalse(StateMachine.canMove(OccurrenceState.PENDING, OccurrenceState.COMPLETED))
        assertFalse(StateMachine.canMove(OccurrenceState.AWAITING_START, OccurrenceState.COMPLETED))
        assertFalse("Skipping needs the end of the scheduled time", StateMachine.canMove(OccurrenceState.ACTIVE, OccurrenceState.SKIPPED))
        // A task that has begun cannot end as a technical failure either.
        for (state in listOf(OccurrenceState.ACTIVE, OccurrenceState.OVERDUE)) assertFalse(StateMachine.canMove(state, OccurrenceState.TECHNICAL_FAILURE))
        assertTrue(StateMachine.canMove(OccurrenceState.ACTIVE, OccurrenceState.EMERGENCY_INTERRUPTED))
    }

    @Test
    fun `mode rules`() {
        assertTrue(ModePolicy.canPostpone(CommitmentMode.FLEXIBLE))
        assertFalse(ModePolicy.canPostpone(CommitmentMode.MODERATE))
        assertFalse(ModePolicy.canPostpone(CommitmentMode.STRICT))
        val over = OccurrenceState.OVERDUE
        assertTrue(ModePolicy.canSkipNow(CommitmentMode.FLEXIBLE, over, 0))
        assertFalse(ModePolicy.canSkipNow(CommitmentMode.MODERATE, over, 4_999))
        assertTrue(ModePolicy.canSkipNow(CommitmentMode.MODERATE, over, 5_000))
        for (state in OccurrenceState.entries) {
            assertFalse("Strict $state", ModePolicy.canSkipNow(CommitmentMode.STRICT, state, 60_000))
            val allowed = state == OccurrenceState.OVERDUE || state == OccurrenceState.EXPIRED
            assertEquals("$state", allowed, ModePolicy.canSkipNow(CommitmentMode.FLEXIBLE, state, 60_000))
        }
    }

    @Test
    fun `repeat days`() {
        val task = weekly(600, 660, DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        assertTrue(task.occursOn(day("2026-12-14")))
        assertFalse(task.occursOn(day("2026-12-15")))
        assertTrue(task.occursOn(day("2026-12-18")))
    }

    @Test
    fun `touching tasks do not conflict but overlapping ones do`() {
        val a = weekly(960, 990, DayOfWeek.MONDAY)
        assertFalse(ConflictDetector.conflicts(a, weekly(990, 1020, DayOfWeek.MONDAY)))
        assertTrue(ConflictDetector.conflicts(a, weekly(989, 1020, DayOfWeek.MONDAY)))
        assertFalse(ConflictDetector.conflicts(a, weekly(960, 990, DayOfWeek.TUESDAY)))
        assertTrue(ConflictDetector.conflicts(a, weekly(900, 1100, DayOfWeek.MONDAY)))
    }

    @Test
    fun `overnight task conflicts across the end of the week`() {
        val sundayNight = weekly(23 * 60, 60, DayOfWeek.SUNDAY)
        assertTrue(ConflictDetector.conflicts(sundayNight, weekly(30, 90, DayOfWeek.MONDAY)))
        assertTrue(ConflictDetector.conflicts(weekly(30, 90, DayOfWeek.MONDAY), sundayNight))
        assertFalse(ConflictDetector.conflicts(sundayNight, weekly(60, 90, DayOfWeek.MONDAY)))
    }

    @Test
    fun `one time tasks`() {
        val monday = once(960, 990, "2026-12-14")
        assertTrue(ConflictDetector.conflicts(monday, weekly(970, 980, DayOfWeek.MONDAY)))
        assertFalse(ConflictDetector.conflicts(monday, weekly(970, 980, DayOfWeek.TUESDAY)))
        assertFalse(ConflictDetector.conflicts(monday, once(960, 990, "2026-12-21")))
        assertTrue(ConflictDetector.conflicts(once(1430, 20, "2026-12-14"), once(10, 30, "2026-12-15")))
    }

    @Test
    fun `daylight saving keeps the end after the start`() {
        // New York skips 02:00 to 03:00 on this day.
        val zone = ZoneId.of("America/New_York")
        val window = ScheduleSpec(2 * 60 + 30, 3 * 60 + 15, ScheduleSpec.EVERY_DAY, null).windowOn(day("2026-03-08"), zone)
        assertTrue(window.end > window.start)
        val normal = ScheduleSpec(960, 990, ScheduleSpec.EVERY_DAY, null).windowOn(day("2026-03-08"), zone)
        assertEquals(30 * 60_000L, normal.end - normal.start)
    }

    @Test
    fun `technical failure needs proof from the device`() {
        assertEquals(FailureReason.DEVICE_OFF, FailurePolicy.reason(1_000, currentBootTime = 1_500))
        assertEquals(FailureReason.NOT_DELIVERED, FailurePolicy.reason(1_000, currentBootTime = 10))
    }

    private fun minutes(count: Int) = count * 60_000L

    @Test
    fun `rewards follow mode and original length`() {
        fun reward(mode: CommitmentMode) = listOf(1, 59, 60, 61, 240).map { RewardPolicy.reward(mode, minutes(it)) }
        assertEquals(listOf(1, 1, 1, 1, 1), reward(CommitmentMode.FLEXIBLE))
        assertEquals(listOf(2, 2, 5, 5, 5), reward(CommitmentMode.MODERATE))
        assertEquals(listOf(7, 7, 10, 10, 10), reward(CommitmentMode.STRICT))
        assertEquals("No rounding up", 7, RewardPolicy.reward(CommitmentMode.STRICT, minutes(60) - 1))
    }

    @Test
    fun `daily streak thresholds are exact`() {
        val (flexible, moderate, strict) = CommitmentMode.entries
        assertTrue(DailyStreak.isReached(flexible, 75, 100))
        assertFalse(DailyStreak.isReached(flexible, 74, 100))
        assertTrue(DailyStreak.isReached(moderate, 90, 100))
        assertFalse(DailyStreak.isReached(moderate, 899, 1000))
        assertTrue(DailyStreak.isReached(strict, 100, 100))
        assertFalse(DailyStreak.isReached(strict, 99, 100))
        CommitmentMode.entries.forEach { assertFalse("Empty day", DailyStreak.isReached(it, 0, 0)) }
        assertEquals(StreakValue(1, 2), DailyStreak.count(listOf(true, true, false, true)))
    }

    @Test
    fun `break allowance is a fixed share of the original length`() {
        fun allowance(mode: CommitmentMode, length: Int) = BreakPolicy.allowance(mode, minutes(length))
        assertEquals(listOf(6, 12, 24).map(::minutes), listOf(30, 60, 120).map { allowance(CommitmentMode.MODERATE, it) })
        assertEquals(listOf(5, 10, 15).map(::minutes), listOf(60, 120, 180).map { allowance(CommitmentMode.STRICT, it) })
        assertEquals("Strict counts full hours only", listOf(0, 0, 5, 5, 5, 10).map(::minutes), listOf(17, 59, 60, 61, 119, 120).map { allowance(CommitmentMode.STRICT, it) })
        assertEquals(0, allowance(CommitmentMode.FLEXIBLE, 120))
    }

    @Test
    fun `break counts used time and ignores the date`() {
        val begin = ClockReading(wall = 1_000_000, elapsed = 500_000, boot = 1)
        fun later(elapsed: Long, wall: Long = begin.wall + elapsed) = ClockReading(wall, begin.elapsed + elapsed, 1)
        val running = BreakState(minutes(12)).start(minutes(5), begin)!!
        assertNull("One at a time", running.start(minutes(1), begin))
        assertEquals("Stopped early, so only two minutes are gone", minutes(2), running.stop(later(minutes(2))).used)
        assertEquals("Moving the date changes nothing", minutes(2), running.stop(later(minutes(2), wall = 0)).used)
        assertEquals("Settling often counts nothing twice", minutes(3),
            running.settle(later(minutes(1))).settle(later(minutes(2))).settle(later(minutes(3))).used)
        val over = running.settle(later(minutes(60)))
        assertFalse(over.isRunning)
        assertEquals("Never more than the session", minutes(5), over.used)
        val last = over.start(minutes(60), later(minutes(61)))!!
        assertEquals("Never more than the rest", minutes(7), last.planned)
        val empty = last.settle(later(minutes(90)))
        assertEquals(0, empty.left)
        assertNull(empty.start(minutes(1), later(minutes(91))))
    }

    @Test
    fun `break goes on over a restart and cannot be stretched by it`() {
        val begin = ClockReading(wall = 1_000_000, elapsed = 500_000, boot = 1)
        val running = BreakState(minutes(12)).start(minutes(10), begin)!!
        assertEquals(minutes(4), running.settle(ClockReading(begin.wall + minutes(4), minutes(1), 2)).used)
        assertEquals("Clock set back: the session is over", minutes(10), running.settle(ClockReading(0, minutes(1), 2)).used)
        assertEquals("At least the time since boot", minutes(3), running.settle(ClockReading(begin.wall, minutes(3), 2)).used)
    }

    @Test
    fun `deadline reminder only for more than an hour`() {
        assertEquals(0, ReminderPolicy.deadlineReminder(10, minutes(60)))
        assertEquals(10, ReminderPolicy.deadlineReminder(10, minutes(61)))
        assertEquals(0, ReminderPolicy.deadlineReminder(7, minutes(120)))
    }

    @Test
    fun `levels use lifetime points`() {
        assertEquals(DisciplineLevel.BEGINNER, DisciplineLevel.of(99))
        assertEquals(DisciplineLevel.CONSISTENT, DisciplineLevel.of(100))
        assertEquals(DisciplineLevel.ELITE, DisciplineLevel.of(7_999))
        assertEquals(DisciplineLevel.GARDENER, DisciplineLevel.of(8_000))
        assertEquals("Older thresholds did not move", listOf(0L, 100L, 500L, 1500L, 4000L), DisciplineLevel.entries.take(5).map { it.threshold })
        assertEquals(1f, DisciplineLevel.progress(1_000_000), 0f)
        assertEquals(0.5f, DisciplineLevel.progress(50), 0f)
    }

    @Test
    fun `weekly challenges`() {
        val good = listOf(DayTotals(1, 3, 0, 0), DayTotals(2, 2, 0, 0))
        assertEquals(5, WeeklyChallenge.FIVE_WITHOUT_SLIP.progress(good))
        assertEquals(2, WeeklyChallenge.THREE_PERFECT_DAYS.progress(good))
        assertEquals(0, WeeklyChallenge.FIVE_WITHOUT_SLIP.progress(good + DayTotals(3, 1, 0, 1)))
    }
}
