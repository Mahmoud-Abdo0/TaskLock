package com.tasklock.app

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tasklock.app.data.AppList
import com.tasklock.app.data.ActionResult
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.DraftError
import com.tasklock.app.data.PointTransaction
import com.tasklock.app.data.SaveResult
import com.tasklock.app.data.TaskDraft
import com.tasklock.app.data.TaskEngine
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.FailureReason
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.TransactionType
import com.tasklock.app.system.TimeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** A clock the test moves by hand. */
class FakeTime(start: String) : TimeSource {
    var zoneId: ZoneId = ZoneId.of("Africa/Cairo")
    var millis: Long = at(start)
    var boots = 1
    var bootedAt: Long = millis - 1_000_000

    fun at(text: String): Long = LocalDateTime.parse(text).atZone(zoneId).toInstant().toEpochMilli()
    fun goTo(text: String) {
        millis = at(text)
    }
    fun rebootAt(text: String) {
        goTo(text)
        boots++
        bootedAt = millis
    }

    /** The user changes the date. Time since boot goes on as before. */
    fun changeClockTo(text: String) {
        val before = millis
        goTo(text)
        bootedAt += millis - before
    }

    override fun now() = millis
    override fun elapsed() = millis - bootedAt
    override fun zone() = zoneId
    override fun bootCount() = boots
    override fun bootTime() = bootedAt
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EngineTest {
    private lateinit var db: AppDatabase
    private val time = FakeTime("2026-12-14T08:00")
    private lateinit var engine: TaskEngine

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        engine = TaskEngine(db, time)
    }

    @After
    fun close() = db.close()

    private fun draft(mode: CommitmentMode = CommitmentMode.FLEXIBLE, start: Int = 16 * 60, end: Int = 16 * 60 + 30) =
        TaskDraft(title = "Push-ups", startMinute = start, endMinute = end, mode = mode)

    private suspend fun add(draft: TaskDraft = draft()): Long = (engine.save(draft) as SaveResult.Saved).taskId
    private suspend fun on(taskId: Long, date: String): TaskOccurrence =
        db.occurrences().byId(TaskOccurrence.idFor(taskId, java.time.LocalDate.parse(date).toEpochDay()))!!
    private suspend fun goTo(text: String) {
        time.goTo(text)
        engine.reconcile()
    }
    private suspend fun balance() = db.scores().profile()?.balance ?: 0
    private suspend fun completeOn(taskId: Long, date: String) {
        goTo("${date}T16:05")
        assertTrue(engine.complete(on(taskId, date).id) is ActionResult.Done)
    }

    @Test
    fun completingAddsPointsAndStreakOnce() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:00")
        val item = on(id, "2026-12-14")
        assertEquals(OccurrenceState.ACTIVE, item.state)
        val results = (1..10).map { async { engine.complete(item.id) } }.awaitAll()
        assertEquals(1, results.count { it is ActionResult.Done })
        assertEquals(9, results.count { it == ActionResult.AlreadyProcessed })
        assertEquals(1, balance())
        assertEquals(1, db.scores().transactions().size)
        assertEquals(1, db.scores().streak(id)!!.current)
    }

    @Test
    fun databaseRejectsSecondTransactionForAnOccurrence() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        try {
            db.scores().insert(PointTransaction(0, on(id, "2026-12-14").id, "x", TransactionType.TASK_COMPLETED, 10, 10, 20, 0))
            fail("Duplicate accepted")
        } catch (_: SQLiteConstraintException) {
        }
    }

    @Test
    fun skippingDeductsAtMostTheBalance() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        goTo("2026-12-15T16:00")
        goTo("2026-12-15T16:30")
        assertEquals("The end of the time costs nothing", 1, balance())
        assertTrue(engine.skip(on(id, "2026-12-15").id, 0) is ActionResult.Done)
        val penalty = db.scores().transactions().last()
        assertEquals(2, penalty.intended)
        assertEquals(1, penalty.actual)
        assertEquals(0, balance())
        assertEquals(1, db.scores().profile()!!.lifetimeEarned)
        repeat(5) { engine.reconcile() }
        assertEquals(2, db.scores().transactions().size)
    }

    @Test
    fun taskStaysActiveAfterItsTimeUntilTheUserCompletesIt() = runBlocking {
        for ((index, mode) in CommitmentMode.entries.withIndex()) {
            val id = add(draft(mode, (10 + index * 3) * 60, (10 + index * 3) * 60 + 30))
            goTo("2026-12-14T${10 + index * 3}:00")
            goTo("2026-12-14T${10 + index * 3}:30")
            assertEquals(OccurrenceState.OVERDUE, on(id, "2026-12-14").state)
            goTo("2026-12-14T${12 + index * 3}:15")
            repeat(3) { engine.reconcile() }
            val item = on(id, "2026-12-14")
            assertEquals("$mode", OccurrenceState.OVERDUE, item.state)
            assertEquals("The planned time is kept", time.at("2026-12-14T${10 + index * 3}:30"), item.scheduledEnd)
            val before = balance()
            assertTrue(engine.complete(item.id) is ActionResult.Done)
            val done = on(id, "2026-12-14")
            assertEquals(105 * 60_000L, done.overtime)
            assertEquals(time.millis, done.finishedAt)
            assertEquals("Overtime does not change the reward", before + listOf(1, 2, 7)[index], balance())
        }
        assertEquals(3, db.scores().transactions().size)
    }

    @Test
    fun aDayLaterAndAfterARestartTheTaskIsStillThere() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT).copy(repeatDays = 0, onceDay = time.today()))
        goTo("2026-12-14T16:05")
        time.rebootAt("2026-12-15T12:00")
        val restarted = TaskEngine(db, time)
        restarted.reconcile()
        assertEquals("Even when the device was off at the end", OccurrenceState.OVERDUE, on(id, "2026-12-14").state)
        assertTrue(db.scores().transactions().isEmpty())
        assertTrue("An overdue task keeps its day open", db.scores().dayResults().isEmpty())
        assertTrue(restarted.complete(on(id, "2026-12-14").id) is ActionResult.Done)
        assertEquals(time.today() - 1, db.scores().dayResults().single().epochDay)
        assertEquals(true, db.scores().dayResults().single().reached)
    }

    @Test
    fun skipExistsOnlyAfterTheScheduledEnd() = runBlocking {
        val earned = add(draft(CommitmentMode.STRICT, 10 * 60, 11 * 60))
        goTo("2026-12-14T10:05")
        engine.complete(on(earned, "2026-12-14").id)
        val flexible = add()
        val medium = add(draft(CommitmentMode.MODERATE, 17 * 60, 18 * 60))
        val strict = add(draft(CommitmentMode.STRICT, 19 * 60, 20 * 60))
        for ((id, hours) in listOf(flexible to ("16:29" to "16:30"), medium to ("17:59" to "18:00"))) {
            goTo("2026-12-14T${hours.first}")
            assertEquals(ActionResult.NotAllowed, engine.skip(on(id, "2026-12-14").id, 60_000))
            // The alarm has not arrived, but the time is over.
            time.goTo("2026-12-14T${hours.second}")
            val result = engine.skip(on(id, "2026-12-14").id, 60_000) as ActionResult.Done
            assertEquals(2, result.change!!.actual)
            assertEquals(OccurrenceState.SKIPPED, on(id, "2026-12-14").state)
        }
        assertEquals(6, balance())
        goTo("2026-12-14T19:05")
        goTo("2026-12-14T21:00")
        val item = on(strict, "2026-12-14")
        assertEquals(OccurrenceState.OVERDUE, item.state)
        assertEquals(ActionResult.NotAllowed, engine.skip(item.id, 60_000))
        assertEquals(ActionResult.NotAllowed, engine.emergency(item.id))
        assertEquals(ActionResult.NotAllowed, engine.postpone(item.id))
        assertEquals("No escape by deleting", SaveResult.InProgress, engine.delete(strict))
    }

    @Test
    fun nextTaskWaitsForTheOverdueOneAndKeepsItsDeadline() = runBlocking {
        val study = add(draft(CommitmentMode.STRICT, 8 * 60, 9 * 60).copy(repeatDays = 0, onceDay = time.today() + 1))
        val exercise = add(draft(CommitmentMode.STRICT, 9 * 60, 10 * 60).copy(repeatDays = 0, onceDay = time.today() + 1))
        goTo("2026-12-15T08:00")
        goTo("2026-12-15T09:00")
        assertEquals(OccurrenceState.OVERDUE, on(study, "2026-12-15").state)
        assertEquals(OccurrenceState.PENDING, on(exercise, "2026-12-15").state)
        goTo("2026-12-15T09:15")
        assertTrue(engine.complete(on(study, "2026-12-15").id) is ActionResult.Done)
        engine.reconcile()
        val item = on(exercise, "2026-12-15")
        assertEquals(OccurrenceState.ACTIVE, item.state)
        assertEquals(45 * 60_000L, item.effectiveEnd - item.effectiveStart)
        assertEquals(time.at("2026-12-15T10:00"), item.effectiveEnd)
        assertEquals("Reward follows the original hour", 10, item.points)
    }

    @Test
    fun expiredTasksAreLeftToTheUserAndHoldNothingUp() = runBlocking {
        val first = add(draft(CommitmentMode.FLEXIBLE, 10 * 60, 11 * 60))
        val second = add(draft(CommitmentMode.FLEXIBLE, 11 * 60, 12 * 60))
        val third = add(draft(CommitmentMode.STRICT, 12 * 60, 13 * 60))
        val fourth = add(draft(CommitmentMode.FLEXIBLE, 13 * 60, 14 * 60))
        goTo("2026-12-14T10:00")
        for (hour in 11..13) goTo("2026-12-14T$hour:00")
        goTo("2026-12-14T13:20")
        assertEquals(OccurrenceState.OVERDUE, on(first, "2026-12-14").state)
        for (id in listOf(second, third)) assertEquals(OccurrenceState.EXPIRED, on(id, "2026-12-14").state)
        repeat(5) { engine.reconcile() }
        assertTrue("No chain of failures", db.scores().transactions().isEmpty())
        engine.complete(on(first, "2026-12-14").id)
        engine.reconcile()
        assertEquals("The next task with time left runs", OccurrenceState.ACTIVE, on(fourth, "2026-12-14").state)
        assertEquals("Expired ones never start", OccurrenceState.EXPIRED, on(second, "2026-12-14").state)
        assertEquals(ActionResult.NotAllowed, engine.start(on(second, "2026-12-14").id))
        assertEquals(ActionResult.NotAllowed, engine.skip(on(third, "2026-12-14").id, 60_000))
        engine.complete(on(fourth, "2026-12-14").id)
        assertTrue("Still open, so the day is not decided", db.scores().dayResults().isEmpty())
        assertTrue(engine.delete(second) is SaveResult.Saved)
        assertEquals("Deleting the task does not settle the record", OccurrenceState.EXPIRED, on(second, "2026-12-14").state)
        assertTrue(engine.skip(on(second, "2026-12-14").id, 0) is ActionResult.Done)
        assertTrue(engine.complete(on(third, "2026-12-14").id) is ActionResult.Done)
        assertEquals("It never ran, so it has no overtime", 0, on(third, "2026-12-14").overtime)
        val day = db.scores().dayResults().single()
        assertEquals(3 to 4, day.completed to day.eligible)
    }

    @Test
    fun strictRewardsAtTheHour() = runBlocking {
        for ((index, case) in listOf(59 to 7, 60 to 10, 61 to 10).withIndex()) {
            val start = (10 + index * 3) * 60
            val id = add(draft(CommitmentMode.STRICT, start, start + case.first))
            time.millis = time.at("2026-12-14T00:00") + start * 60_000L
            engine.reconcile()
            time.millis += (case.first + 40) * 60_000L
            engine.reconcile()
            val before = balance()
            engine.complete(on(id, "2026-12-14").id)
            assertEquals("${case.first} minutes", before + case.second, balance())
        }
    }

    @Test
    fun awayFromTheDeviceTheTaskWaitsForTheStartButton() = runBlocking {
        var present = false
        val locked = TaskEngine(db, time) { present }
        val id = (locked.save(draft(CommitmentMode.STRICT, 16 * 60, 17 * 60)) as SaveResult.Saved).taskId
        time.goTo("2026-12-14T16:00")
        assertEquals("The alarm is set for the end", time.at("2026-12-14T17:00"), locked.reconcile().nextBoundary)
        val due = on(id, "2026-12-14")
        assertEquals(OccurrenceState.AWAITING_START, due.state)
        assertTrue("Cannot be completed before it starts", runCatching { locked.complete(due.id) }.getOrNull() !is ActionResult.Done)
        present = true
        time.goTo("2026-12-14T16:20")
        locked.reconcile()
        assertEquals("Coming back is not enough", OccurrenceState.AWAITING_START, on(id, "2026-12-14").state)
        assertEquals(SaveResult.InProgress, locked.delete(id))
        assertTrue(locked.start(due.id) is ActionResult.Done)
        val started = on(id, "2026-12-14")
        assertEquals(OccurrenceState.ACTIVE, started.state)
        assertEquals(time.millis, started.activatedAt)
        assertEquals("The deadline stays", time.at("2026-12-14T17:00"), started.effectiveEnd)
        assertEquals(10, started.points)
        assertEquals(ActionResult.NotAllowed, locked.start(due.id))
    }

    @Test
    fun awayForTheWholeTaskLeavesADecisionAndNoPenalty() = runBlocking {
        val locked = TaskEngine(db, time) { false }
        val id = (locked.save(draft(CommitmentMode.MODERATE)) as SaveResult.Saved).taskId
        time.goTo("2026-12-14T16:00")
        locked.reconcile()
        time.goTo("2026-12-14T16:30")
        assertEquals(listOf(OccurrenceState.EXPIRED), locked.reconcile().ended.map { it.state })
        assertEquals("Announced once", 0, locked.reconcile().ended.size)
        assertTrue(db.scores().transactions().isEmpty())
        assertTrue(locked.complete(on(id, "2026-12-14").id) is ActionResult.Done)
        assertEquals(2, balance())
    }

    @Test
    fun aClockSetBackReopensOverdueAndExpiredTasks() = runBlocking {
        val first = add(draft(start = 10 * 60, end = 11 * 60))
        val second = add(draft(start = 11 * 60, end = 12 * 60))
        goTo("2026-12-14T10:05")
        goTo("2026-12-14T11:05")
        goTo("2026-12-14T12:05")
        assertEquals(OccurrenceState.EXPIRED, on(second, "2026-12-14").state)
        goTo("2026-12-14T10:30")
        assertEquals(OccurrenceState.ACTIVE, on(first, "2026-12-14").state)
        assertEquals(OccurrenceState.PENDING, on(second, "2026-12-14").state)
    }

    @Test
    fun breakContinuesInOvertimeWithinTheSameAllowance() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT, 16 * 60, 17 * 60))
        goTo("2026-12-14T16:58")
        onBreak(id, 4)
        goTo("2026-12-14T17:00")
        assertEquals(OccurrenceState.OVERDUE, on(id, "2026-12-14").state)
        assertEquals(time.at("2026-12-14T17:02"), engine.reconcile().nextBoundary)
        goTo("2026-12-14T17:30")
        assertEquals(4 * 60_000L, on(id, "2026-12-14").breakUsed)
        assertEquals("Overtime adds nothing", 5 * 60_000L, on(id, "2026-12-14").breakAllowance)
        onBreak(id, 60)
        goTo("2026-12-14T17:31")
        assertEquals(ActionResult.NotAllowed, engine.startBreak(on(id, "2026-12-14").id, 60_000))
    }

    @Test
    fun strictBreakStartsAtOneHourAndPlannedTasksFollowTheNewRule() = runBlocking {
        val short = add(draft(CommitmentMode.STRICT, 16 * 60, 16 * 60 + 59))
        val long = add(draft(CommitmentMode.STRICT, 18 * 60, 19 * 60))
        // As version 1.1.2 stored them.
        for (id in listOf(short, long)) db.occurrences().update(on(id, "2026-12-14").copy(breakAllowance = 295_000))
        engine.reconcile()
        assertEquals(0L, on(short, "2026-12-14").breakAllowance)
        assertEquals(5 * 60_000L, on(long, "2026-12-14").breakAllowance)
        goTo("2026-12-14T16:05")
        assertEquals(ActionResult.NotAllowed, engine.startBreak(on(short, "2026-12-14").id, 60_000))
        db.occurrences().update(on(short, "2026-12-14").copy(breakAllowance = 295_000))
        engine.reconcile()
        assertEquals("A running task keeps what it began with", 295_000L, on(short, "2026-12-14").breakAllowance)
    }

    @Test
    fun openStatesInQueriesMatchTheStates() {
        val expected = OccurrenceState.entries.filter { !it.isFinal }.joinToString(",") { "'${it.name}'" }
        assertEquals(expected, com.tasklock.app.data.OPEN_STATES)
    }

    @Test
    fun skippingResetsOnlyItsOwnStreakAndKeepsHistory() = runBlocking {
        val a = add()
        val b = add(draft(start = 18 * 60, end = 19 * 60))
        for (date in listOf("2026-12-14", "2026-12-15")) {
            completeOn(a, date)
            goTo("${date}T18:10")
            engine.complete(on(b, date).id)
        }
        goTo("2026-12-16T16:10")
        goTo("2026-12-16T16:30")
        engine.skip(on(a, "2026-12-16").id, 0)
        assertEquals(0, db.scores().streak(a)!!.current)
        assertEquals(2, db.scores().streak(a)!!.longest)
        assertEquals(2, db.scores().streak(b)!!.current)
        assertEquals(2, db.scores().streakRecords().single().length)
        assertEquals(2, balance())
    }

    @Test
    fun postponingCostsNothingAndMovesTheWindow() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        goTo("2026-12-15T16:10")
        val item = on(id, "2026-12-15")
        assertTrue(engine.postpone(item.id) is ActionResult.Done)
        val moved = on(id, "2026-12-15")
        assertEquals(OccurrenceState.POSTPONED, moved.state)
        assertEquals(time.at("2026-12-15T16:15"), moved.effectiveStart)
        assertEquals(time.at("2026-12-15T16:35"), moved.effectiveEnd)
        assertEquals(1, balance())
        assertEquals(1, db.scores().streak(id)!!.current)
        goTo("2026-12-15T16:15")
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-15").state)
    }

    @Test
    fun delayedTaskShortensTheNextOneWithoutMovingItsDeadline() = runBlocking {
        val first = add(draft(start = 8 * 60 + 30, end = 9 * 60))
        val second = add(draft(CommitmentMode.STRICT, 9 * 60, 10 * 60))
        goTo("2026-12-14T08:50")
        // The first task now runs from 09:05 to 09:15.
        assertTrue(engine.postpone(on(first, "2026-12-14").id, 15) is ActionResult.Done)
        goTo("2026-12-14T09:00")
        assertEquals(OccurrenceState.PENDING, on(second, "2026-12-14").state)
        assertEquals(ActionResult.NotAllowed, engine.complete(on(second, "2026-12-14").id))
        assertEquals("No escape by deleting", SaveResult.InProgress, engine.delete(second))
        goTo("2026-12-14T09:10")
        assertEquals(OccurrenceState.ACTIVE, on(first, "2026-12-14").state)
        assertEquals(OccurrenceState.PENDING, on(second, "2026-12-14").state)
        goTo("2026-12-14T09:15")
        assertEquals(OccurrenceState.OVERDUE, on(first, "2026-12-14").state)
        assertEquals(OccurrenceState.PENDING, on(second, "2026-12-14").state)
        engine.skip(on(first, "2026-12-14").id, 0)
        engine.reconcile()
        val item = on(second, "2026-12-14")
        assertEquals(OccurrenceState.ACTIVE, item.state)
        assertEquals(time.at("2026-12-14T09:15"), item.effectiveStart)
        assertEquals(time.at("2026-12-14T10:00"), item.effectiveEnd)
        assertEquals("Reward follows the original hour", 10, item.points)
        assertEquals("So does the break", 5 * 60_000L, item.breakAllowance)
    }

    @Test
    fun waitingTaskWithoutTimeLeftExpiresForFree() = runBlocking {
        val first = add()
        val second = add(draft(start = 16 * 60 + 30, end = 17 * 60))
        goTo("2026-12-14T16:10")
        engine.postpone(on(first, "2026-12-14").id, 60)
        goTo("2026-12-14T16:30")
        assertEquals(time.at("2026-12-14T17:00"), engine.reconcile().nextBoundary)
        goTo("2026-12-14T17:00")
        assertEquals(OccurrenceState.EXPIRED, on(second, "2026-12-14").state)
        repeat(3) { engine.reconcile() }
        assertTrue(db.scores().transactions().isEmpty())
        goTo("2026-12-14T17:10")
        assertEquals(OccurrenceState.ACTIVE, on(first, "2026-12-14").state)
    }

    @Test
    fun aWaitingTaskCanBePostponedAndExpireWithoutAnError() = runBlocking {
        val first = add()
        val second = add(draft(start = 16 * 60 + 30, end = 17 * 60))
        goTo("2026-12-14T16:10")
        engine.postpone(on(first, "2026-12-14").id, 5)
        goTo("2026-12-14T16:30")
        engine.complete(on(first, "2026-12-14").id)
        goTo("2026-12-14T16:32")
        assertTrue(engine.postpone(on(second, "2026-12-14").id, 5) is ActionResult.Done)
        goTo("2026-12-14T18:00")
        assertEquals("Postponed tasks end up overdue as well", OccurrenceState.OVERDUE, on(second, "2026-12-14").state)
    }

    @Test
    fun neverMoreThanOneActiveTask() = runBlocking {
        repeat(4) { add(draft(start = 600 + it * 20, end = 620 + it * 20)) }
        for (minute in 0..120) {
            time.millis = time.at("2026-12-14T10:00") + minute * 60_000L
            (1..4).map { async { engine.reconcile() } }.awaitAll()
            val open = db.occurrences().open()
            assertTrue(open.count { it.state.isCurrent } <= 1)
            if (minute % 25 == 20) open.firstOrNull { it.state == OccurrenceState.OVERDUE }?.let { engine.complete(it.id) }
            if (minute % 25 == 5) open.firstOrNull { it.state == OccurrenceState.ACTIVE }?.let { engine.postpone(it.id, 15) }
        }
    }

    @Test
    fun rewardsComeFromTheRulesAndStayFixed() = runBlocking {
        val id = add(draft(CommitmentMode.MODERATE, 16 * 60, 17 * 60))
        goTo("2026-12-14T16:30")
        engine.startBreak(on(id, "2026-12-14").id, 60_000)
        assertTrue(engine.complete(on(id, "2026-12-14").id) is ActionResult.Done)
        assertEquals(5, balance())
        assertEquals(5, on(id, "2026-12-14").points)
        assertEquals(60 * 60_000L, on(id, "2026-12-14").originalDuration)
        engine.save(draft(CommitmentMode.STRICT, 16 * 60, 17 * 60).copy(id = id))
        assertEquals("History keeps its reward", 5, on(id, "2026-12-14").points)
        assertEquals(10, on(id, "2026-12-15").points)
    }

    @Test
    fun skippingTwiceDeductsTwoPointsOnce() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT))
        completeOn(id, "2026-12-14")
        val other = add(draft(start = 18 * 60, end = 19 * 60))
        goTo("2026-12-14T18:05")
        goTo("2026-12-14T19:00")
        val results = (1..5).map { async { engine.skip(on(other, "2026-12-14").id, 0) } }.awaitAll()
        assertEquals(1, results.count { it is ActionResult.Done })
        assertEquals(5, balance())
    }

    // Break Period

    private suspend fun onBreak(id: Long, minutes: Int): TaskOccurrence {
        val result = engine.startBreak(on(id, time.todayText()).id, minutes * 60_000L)
        assertTrue("$result", result is ActionResult.Done)
        return on(id, time.todayText())
    }

    @Test
    fun breakSessionsShareOneAllowance() = runBlocking {
        val id = add(draft(CommitmentMode.MODERATE, 16 * 60, 17 * 60))
        goTo("2026-12-14T16:05")
        assertTrue(onBreak(id, 5).breakState.isRunning)
        assertEquals(ActionResult.NotAllowed, engine.startBreak(on(id, "2026-12-14").id, 60_000))
        assertEquals(time.at("2026-12-14T16:10"), engine.reconcile().nextBoundary)
        goTo("2026-12-14T16:07")
        engine.endBreak(on(id, "2026-12-14").id)
        assertEquals(2 * 60_000L, on(id, "2026-12-14").breakUsed)
        onBreak(id, 60)
        goTo("2026-12-14T16:17")
        val item = on(id, "2026-12-14")
        assertEquals(OccurrenceState.ACTIVE, item.state)
        assertEquals("Ends by itself", false, item.breakState.isRunning)
        assertEquals(12 * 60_000L, item.breakUsed)
        assertEquals(ActionResult.NotAllowed, engine.startBreak(item.id, 60_000))
        // A new engine reads the same record, as after an app restart.
        assertEquals(ActionResult.NotAllowed, TaskEngine(db, time).startBreak(item.id, 60_000))
    }

    @Test
    fun breakCannotBeStretchedByClockOrRestart() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT, 16 * 60, 18 * 60))
        goTo("2026-12-14T16:10")
        onBreak(id, 10)
        goTo("2026-12-14T16:14")
        time.changeClockTo("2026-12-14T16:01")
        engine.reconcile()
        assertEquals(4 * 60_000L, on(id, "2026-12-14").breakUsed)
        time.rebootAt("2026-12-14T16:03")
        engine.reconcile()
        assertEquals(6 * 60_000L, on(id, "2026-12-14").breakUsed)
        goTo("2026-12-14T16:07")
        assertEquals(10 * 60_000L, on(id, "2026-12-14").breakUsed)
        assertEquals(ActionResult.NotAllowed, engine.startBreak(on(id, "2026-12-14").id, 60_000))
    }

    @Test
    fun flexibleTasksHaveNoBreakAndFinishedOnesNeither() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:05")
        assertEquals(ActionResult.NotAllowed, engine.startBreak(on(id, "2026-12-14").id, 60_000))
        engine.complete(on(id, "2026-12-14").id)
        assertEquals(ActionResult.AlreadyProcessed, engine.startBreak(on(id, "2026-12-14").id, 60_000))
    }

    // Daily streak

    @Test
    fun dayIsDecidedOnceAfterAllTasksEnded() = runBlocking {
        val ids = (0..3).map { add(draft(start = 600 + it * 60, end = 630 + it * 60)) }
        suspend fun play(date: String, completed: Int) {
            ids.forEachIndexed { index, id ->
                goTo("${date}T${10 + index}:05")
                assertNull("Not before the last task", db.scores().dayResults().firstOrNull { it.epochDay == time.today() })
                if (index < completed) {
                    engine.complete(on(id, date).id)
                } else {
                    goTo("${date}T${10 + index}:30")
                    assertTrue(engine.skip(on(id, date).id, 0) is ActionResult.Done)
                }
            }
            repeat(3) { engine.reconcile() }
        }
        play("2026-12-14", 3)
        play("2026-12-15", 2)
        play("2026-12-16", 4)
        val days = db.scores().dayResults()
        assertEquals(listOf(true, false, true), days.map { it.reached })
        assertEquals(listOf(3, 2, 4), days.map { it.completed })
        assertEquals(listOf(4, 4, 4), days.map { it.eligible })
    }

    @Test
    fun strictestModeDecidesAndDeletedTasksDoNotCount() = runBlocking {
        val skipped = add(draft(start = 13 * 60, end = 13 * 60 + 30))
        val easy = (0..1).map { add(draft(start = 600 + it * 60, end = 630 + it * 60)) }
        val strict = add(draft(CommitmentMode.STRICT, 14 * 60, 15 * 60))
        val deleted = add(draft(start = 20 * 60, end = 21 * 60))
        easy.forEachIndexed { index, id ->
            goTo("2026-12-14T${10 + index}:05")
            engine.complete(on(id, "2026-12-14").id)
        }
        goTo("2026-12-14T13:05")
        goTo("2026-12-14T13:30")
        engine.skip(on(skipped, "2026-12-14").id, 0)
        goTo("2026-12-14T14:05")
        goTo("2026-12-14T15:00")
        engine.delete(deleted)
        assertTrue("The strict task is overdue", db.scores().dayResults().isEmpty())
        engine.complete(on(strict, "2026-12-14").id)
        val day = db.scores().dayResults().single()
        assertEquals(4, day.eligible)
        assertEquals("75 percent is not enough on a strict day", false, day.reached)
        add(draft(start = 22 * 60, end = 23 * 60))
        assertTrue("A new task today opens the day again", db.scores().dayResults().isEmpty())
    }

    @Test
    fun emptyDaysGiveNoStreak() = runBlocking {
        engine.reconcile()
        goTo("2026-12-16T12:00")
        assertTrue(db.scores().dayResults().isEmpty())
    }

    @Test
    fun newTaskCannotOverlapAPostponedOne() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:10")
        engine.postpone(on(id, "2026-12-14").id, 30)
        assertTrue(engine.save(draft(start = 16 * 60 + 45, end = 17 * 60 + 30)) is SaveResult.Conflict)
    }

    @Test
    fun modesAreEnforcedByTheEngine() = runBlocking {
        val moderate = add(draft(CommitmentMode.MODERATE))
        val strict = add(draft(CommitmentMode.STRICT, 18 * 60, 19 * 60))
        goTo("2026-12-14T16:10")
        val first = on(moderate, "2026-12-14").id
        assertEquals(ActionResult.NotAllowed, engine.postpone(first))
        goTo("2026-12-14T16:30")
        assertEquals(ActionResult.NotAllowed, engine.skip(first, 4_000))
        assertTrue(engine.skip(first, 5_000) is ActionResult.Done)
        goTo("2026-12-14T18:10")
        val second = on(strict, "2026-12-14").id
        assertEquals(ActionResult.NotAllowed, engine.postpone(second))
        assertEquals(ActionResult.NotAllowed, engine.skip(second, 60_000))
    }

    @Test
    fun strictHasNoEmergency() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT))
        goTo("2026-12-14T16:10")
        assertEquals(ActionResult.NotAllowed, engine.emergency(on(id, "2026-12-14").id))
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-14").state)
    }

    @Test
    fun emergencyIsFreeAndNeverBecomesMissed() = runBlocking {
        for ((index, mode) in listOf(CommitmentMode.FLEXIBLE, CommitmentMode.MODERATE).withIndex()) {
            val id = add(draft(mode, start = (10 + index) * 60, end = (10 + index) * 60 + 30))
            goTo("2026-12-14T${10 + index}:05")
            assertTrue(engine.emergency(on(id, "2026-12-14").id) is ActionResult.Done)
            goTo("2026-12-14T${10 + index}:45")
            assertEquals(OccurrenceState.EMERGENCY_INTERRUPTED, on(id, "2026-12-14").state)
            assertNull(db.scores().streak(id))
        }
        assertTrue(db.scores().transactions().isEmpty())
    }

    @Test
    fun emergencySavedLateIsStillFree() = runBlocking {
        val id = add(draft(CommitmentMode.MODERATE))
        goTo("2026-12-14T16:10")
        time.goTo("2026-12-14T17:00")
        assertTrue(engine.emergency(on(id, "2026-12-14").id) is ActionResult.Done)
        assertTrue(db.scores().transactions().isEmpty())
    }

    @Test
    fun overlappingTasksAreRejectedAndNamed() = runBlocking {
        add()
        val result = engine.save(draft(start = 16 * 60 + 15, end = 17 * 60).copy(title = "Other"))
        assertEquals("Push-ups", (result as SaveResult.Conflict).with.title)
        assertEquals(1, db.tasks().tasks().size)
    }

    @Test
    fun invalidTasksAreRejected() = runBlocking {
        val bad = TaskDraft(title = " ", startMinute = 600, endMinute = 600, repeatDays = 0, onceDay = null)
        val errors = (engine.save(bad) as SaveResult.Invalid).errors
        assertEquals(setOf(DraftError.TITLE_EMPTY, DraftError.SAME_TIMES, DraftError.NO_DAY), errors)
        val past = draft(start = 60, end = 120).copy(repeatDays = 0, onceDay = time.today())
        assertEquals(setOf(DraftError.IN_THE_PAST), (engine.save(past) as SaveResult.Invalid).errors)
    }

    @Test
    fun taskCreatedAfterItsTimeHasNoPenaltyToday() = runBlocking {
        time.goTo("2026-12-14T20:00")
        val id = add()
        engine.reconcile()
        assertNull(db.occurrences().byId(TaskOccurrence.idFor(id, time.today())))
        assertTrue(db.scores().transactions().isEmpty())
    }

    @Test
    fun editingReschedulesAndCannotScoreADayTwice() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        assertTrue(engine.save(draft(start = 20 * 60, end = 21 * 60).copy(id = id)) is SaveResult.Saved)
        goTo("2026-12-14T20:05")
        assertEquals(OccurrenceState.COMPLETED, on(id, "2026-12-14").state)
        assertEquals(1, balance())
        assertEquals(time.at("2026-12-15T20:00"), on(id, "2026-12-15").effectiveStart)
    }

    @Test
    fun runningTaskCannotBeEditedOrDeleted() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT))
        goTo("2026-12-14T16:10")
        assertEquals(SaveResult.InProgress, engine.delete(id))
        assertEquals(SaveResult.InProgress, engine.save(draft().copy(id = id)))
    }

    @Test
    fun deletingKeepsHistoryAndPoints() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        assertTrue(engine.delete(id) is SaveResult.Saved)
        goTo("2026-12-16T17:00")
        assertTrue(db.tasks().tasks().isEmpty())
        assertEquals(1, db.occurrences().all().size)
        assertEquals(1, balance())
    }

    @Test
    fun phoneOffDuringTheWholeTaskIsATechnicalFailure() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        time.rebootAt("2026-12-15T19:00")
        engine.reconcile()
        val item = on(id, "2026-12-15")
        assertEquals(OccurrenceState.TECHNICAL_FAILURE, item.state)
        assertEquals(FailureReason.DEVICE_OFF, item.failure)
        assertEquals(1, balance())
        assertEquals(1, db.scores().streak(id)!!.current)
    }

    @Test
    fun rebootInsideTheWindowKeepsTheTaskActive() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT))
        goTo("2026-12-14T16:05")
        time.rebootAt("2026-12-14T16:10")
        engine.reconcile()
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-14").state)
        goTo("2026-12-14T16:30")
        assertEquals(OccurrenceState.OVERDUE, on(id, "2026-12-14").state)
    }

    @Test
    fun timezoneChangeMovesPendingTasksWithoutDuplicates() = runBlocking {
        val id = add()
        val before = on(id, "2026-12-14").effectiveStart
        time.zoneId = ZoneId.of("Europe/London")
        engine.reconcile()
        assertEquals(before + 2 * 3_600_000L, on(id, "2026-12-14").effectiveStart)
        assertEquals(1, db.occurrences().all().count { it.epochDay == time.today() })
    }

    @Test
    fun movingTheClockBackReleasesAnActiveTask() = runBlocking {
        val id = add(draft(CommitmentMode.STRICT))
        goTo("2026-12-14T16:05")
        goTo("2026-12-14T09:00")
        assertEquals(OccurrenceState.PENDING, on(id, "2026-12-14").state)
        goTo("2026-12-14T16:05")
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-14").state)
    }

    @Test
    fun tasksSurviveAClockThatWasFarAhead() = runBlocking {
        time.goTo("2030-01-01T08:00")
        val id = add()
        goTo("2026-12-14T08:00")
        goTo("2026-12-14T16:05")
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-14").state)
    }

    @Test
    fun overnightTaskRunsAcrossMidnight() = runBlocking {
        val id = add(draft(start = 23 * 60 + 30, end = 30))
        goTo("2026-12-14T23:45")
        goTo("2026-12-15T00:15")
        assertEquals(OccurrenceState.ACTIVE, on(id, "2026-12-14").state)
        assertTrue(engine.complete(on(id, "2026-12-14").id) is ActionResult.Done)
        assertEquals(OccurrenceState.PENDING, on(id, "2026-12-15").state)
    }

    @Test
    fun nextBoundaryIsWhereTheAlarmBelongs() = runBlocking {
        add()
        assertEquals(time.at("2026-12-14T16:00"), engine.reconcile().nextBoundary)
        time.goTo("2026-12-14T16:00")
        assertEquals(time.at("2026-12-14T16:30"), engine.reconcile().nextBoundary)
    }

    @Test
    fun resetDeletesTasksAndStatisticsForGood() = runBlocking {
        val id = add()
        completeOn(id, "2026-12-14")
        goTo("2026-12-15T16:05")
        goTo("2026-12-15T16:30")
        engine.skip(on(id, "2026-12-15").id, 0)
        add(draft(CommitmentMode.STRICT, 17 * 60, 18 * 60))
        goTo("2026-12-15T17:05")
        db.scores().saveProfile(db.scores().profile()!!.copy(username = "Sara"))
        engine.resetEverything()
        goTo("2026-12-17T17:05")
        assertEquals(0, balance())
        assertEquals("Sara", db.scores().profile()!!.username)
        assertEquals(0, db.scores().counts().completed)
        assertTrue(db.tasks().allIncludingDeleted().isEmpty())
        assertTrue(db.occurrences().all().isEmpty())
        assertTrue(db.scores().transactions().isEmpty())
        assertTrue(db.scores().streaks().isEmpty())
        assertTrue(db.scores().streakRecords().isEmpty())
        assertTrue(db.scores().dayResults().isEmpty())
        assertTrue(db.scores().achievements().isEmpty())
        assertNull(engine.reconcile().nextBoundary)
    }

    /** Creates the empty database of an older version from the schema exported then. */
    private fun createOld(path: String, version: Int, fill: (SQLiteDatabase) -> Unit) {
        val schema = org.json.JSONObject(java.io.File("schemas/com.tasklock.app.data.AppDatabase/$version.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path, null).use { raw ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun run(sql: String) = raw.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
                run(entity.getString("createSql"))
                val indices = entity.optJSONArray("indices") ?: continue
                for (k in 0 until indices.length()) run(indices.getJSONObject(k).getString("createSql"))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
            fill(raw)
            raw.version = version
        }
    }

    /** The update users of 1.1.3 get. Every task keeps using the apps in the settings. */
    @Test
    fun updateFromVersionThreeKeepsTasksOnTheSettingsApps() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val path = context.getDatabasePath("v3.db").apply { parentFile!!.mkdirs() }.path
        val day = time.today()
        val start = time.at("2026-12-14T16:00")
        createOld(path, 3) { raw ->
            raw.execSQL(
                "INSERT INTO tasks (id,title,description,startMinute,endMinute,repeatDays,onceDay,points,mode,confirmCompletion,restrictApps," +
                    "createdAt,effectiveFrom,deletedAt,reminderMinutes) VALUES (1,'Old','',960,1020,127,NULL,10,'STRICT',1,1,1,1,NULL,0)",
            )
            raw.execSQL(
                "INSERT INTO occurrences (id,taskId,epochDay,title,points,mode,confirmCompletion,restrictApps,scheduledStart,scheduledEnd," +
                    "effectiveStart,effectiveEnd,state,postponeCount,note,archived,originalDuration,breakAllowance,breakUsed,breakPlanned," +
                    "reminderMinutes,overtime) VALUES ('1:$day',1,$day,'Old',10,'STRICT',1,1,$start,${start + 3_600_000},$start," +
                    "${start + 3_600_000},'PENDING',0,'',0,3600000,300000,0,0,0,0)",
            )
            raw.execSQL("INSERT INTO user_profile (id,username,balance,lifetimeEarned,totalDeducted,passwordIterations) VALUES (1,NULL,45,45,0,0)")
        }
        val updated = AppDatabase.open(context, "v3.db")
        try {
            assertNull(updated.tasks().byId(1)!!.customApps)
            assertNull(updated.occurrences().byId("1:$day")!!.customApps)
            assertEquals(45L, updated.scores().profile()!!.balance)
            assertEquals("Old", updated.occurrences().byId("1:$day")!!.title)
        } finally {
            updated.close()
        }
    }

    @Test
    fun taskAppsAreSavedCopiedAndChecked() = runBlocking {
        assertEquals(setOf(DraftError.NO_APPS), engine.validate(draft().copy(customApps = emptySet())))
        assertTrue("No list is needed when the task restricts nothing", engine.validate(draft().copy(restrictApps = false, customApps = emptySet())).isEmpty())
        val id = (engine.save(draft().copy(customApps = setOf("video", "chat"))) as SaveResult.Saved).taskId
        assertEquals(setOf("chat", "video"), AppList.decode(db.tasks().byId(id)!!.customApps))
        engine.reconcile()
        assertEquals("chat\nvideo", db.occurrences().byId(TaskOccurrence.idFor(id, time.today()))!!.customApps)
        engine.save(draft().copy(id = id, customApps = null))
        assertNull(db.occurrences().byId(TaskOccurrence.idFor(id, time.today()))!!.customApps)
    }

    /** The update users of 1.1.0 and 1.1.1 get, with a task running at that moment. */
    @Test
    fun updateFromVersionTwoKeepsEverything() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val path = context.getDatabasePath("v2.db").apply { parentFile!!.mkdirs() }.path
        time.goTo("2026-12-14T16:10")
        val today = time.today()
        createOld(path, 2) { raw ->
            raw.execSQL(
                "INSERT INTO tasks (id,title,description,startMinute,endMinute,repeatDays,points,mode,confirmCompletion,restrictApps,createdAt,effectiveFrom,reminderMinutes) " +
                    "VALUES (1,'Old','d',960,1020,127,10,'STRICT',1,1,1,1,0)",
            )
            fun occurrence(day: Long, state: String) {
                val start = time.at(java.time.LocalDate.ofEpochDay(day).toString() + "T16:00")
                raw.execSQL(
                    "INSERT INTO occurrences (id,taskId,epochDay,title,points,mode,confirmCompletion,restrictApps,scheduledStart,scheduledEnd,effectiveStart," +
                        "effectiveEnd,state,postponeCount,note,archived,originalDuration,breakAllowance,breakUsed,breakPlanned,reminderMinutes) VALUES " +
                        "('1:$day',1,$day,'Old',10,'STRICT',1,1,$start,${start + 3_600_000},$start,${start + 3_600_000},'$state',0,'n',0,3600000,300000,60000,0,0)",
                )
            }
            occurrence(today - 2, "COMPLETED")
            occurrence(today - 1, "MISSED")
            occurrence(today, "ACTIVE")
            raw.execSQL("INSERT INTO point_transactions (id,occurrenceId,taskTitle,type,intended,actual,balanceAfter,createdAt) VALUES (1,'1:${today - 2}','Old','TASK_COMPLETED',10,10,10,5)")
            raw.execSQL("INSERT INTO point_transactions (id,occurrenceId,taskTitle,type,intended,actual,balanceAfter,createdAt) VALUES (2,'1:${today - 1}','Old','TASK_MISSED',2,2,8,6)")
            raw.execSQL("INSERT INTO user_profile (id,username,balance,lifetimeEarned,totalDeducted,passwordIterations) VALUES (1,'Sara',8,10,2,0)")
            raw.execSQL("INSERT INTO daily_results (epochDay,completed,eligible,mode,reached,decidedAt) VALUES (${today - 2},1,1,'STRICT',1,5)")
            raw.execSQL("INSERT INTO daily_results (epochDay,completed,eligible,mode,reached,decidedAt) VALUES (${today - 1},0,1,'STRICT',0,6)")
        }
        val updated = AppDatabase.open(context, "v2.db")
        try {
            val after = TaskEngine(updated, time)
            after.reconcile()
            assertEquals(8L, updated.scores().profile()!!.balance)
            assertEquals("Sara", updated.scores().profile()!!.username)
            assertEquals(2, updated.scores().transactions().size)
            assertEquals("Old misses stay history", OccurrenceState.MISSED, updated.occurrences().byId("1:${today - 1}")!!.state)
            assertEquals(setOf(true, false), updated.scores().dayResults().map { it.reached }.toSet())
            val running = updated.occurrences().byId("1:$today")!!
            assertEquals(OccurrenceState.ACTIVE, running.state)
            assertEquals(60_000L, running.breakUsed)
            assertEquals(0L, running.overtime)
            time.goTo("2026-12-14T17:30")
            after.reconcile()
            assertEquals(OccurrenceState.OVERDUE, updated.occurrences().byId("1:$today")!!.state)
            assertTrue(after.complete("1:$today") is ActionResult.Done)
            assertEquals(18L, updated.scores().profile()!!.balance)
            updated.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
                it.moveToFirst()
                assertEquals("ok", it.getString(0))
            }
            updated.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        } finally {
            updated.close()
        }
    }

    /** Builds a database exactly as version 1.0.0 did, from the schema exported then. */
    @Test
    fun updateFromVersionOneKeepsEverything() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val path = context.getDatabasePath("v1.db").apply { parentFile!!.mkdirs() }.path
        createOld(path, 1) { raw ->
            val task = "INSERT INTO tasks (id,title,description,startMinute,endMinute,repeatDays,onceDay,points,mode,confirmCompletion,restrictApps,createdAt,effectiveFrom,deletedAt)"
            raw.execSQL("$task VALUES (1,'Old','',960,1020,127,NULL,250,'STRICT',1,1,1,1,NULL)")
            val today = time.today()
            fun occurrence(day: Long, state: String) {
                val start = time.at(java.time.LocalDate.ofEpochDay(day).toString() + "T16:00")
                raw.execSQL(
                    "INSERT INTO occurrences (id,taskId,epochDay,title,points,mode,confirmCompletion,restrictApps,scheduledStart,scheduledEnd," +
                        "effectiveStart,effectiveEnd,state,postponeCount,note,archived) VALUES " +
                        "('1:$day',1,$day,'Old',250,'STRICT',1,1,$start,${start + 3_600_000},$start,${start + 3_600_000},'$state',0,'n',0)",
                )
            }
            occurrence(today - 1, "COMPLETED")
            occurrence(today, "PENDING")
            raw.execSQL(
                "INSERT INTO point_transactions (id,occurrenceId,taskTitle,type,intended,actual,balanceAfter,createdAt) " +
                    "VALUES (1,'1:${today - 1}','Old','TASK_COMPLETED',250,250,250,5)",
            )
            raw.execSQL("INSERT INTO task_streaks (taskId,current,longest,startedDay) VALUES (1,1,4,${today - 1})")
            raw.execSQL("INSERT INTO user_profile (id,username,balance,lifetimeEarned,totalDeducted,passwordIterations) VALUES (1,'Sara',250,250,0,0)")
        }
        val updated = AppDatabase.open(context, "v1.db")
        try {
            val after = TaskEngine(updated, time)
            after.reconcile()
            assertEquals(250L, updated.scores().profile()!!.balance)
            assertEquals(1, updated.scores().transactions().size)
            assertEquals(4, updated.scores().streak(1)!!.longest)
            assertEquals(10, updated.tasks().byId(1)!!.points)
            val old = updated.occurrences().byId("1:${time.today() - 1}")!!
            assertEquals(250, old.points)
            assertEquals("n", old.note)
            assertEquals(ActionResult.AlreadyProcessed, after.complete(old.id))
            val open = updated.occurrences().byId("1:${time.today()}")!!
            assertEquals(10, open.points)
            assertEquals(3_600_000L, open.originalDuration)
            assertEquals(5 * 60_000L, open.breakAllowance)
            assertEquals(true, updated.scores().dayResults().single().reached)
        } finally {
            updated.close()
        }
    }

    @Test
    fun dataSurvivesReopeningAndNewerSchemaIsNotErased() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val first = AppDatabase.open(context, "file-test.db")
        val id = (TaskEngine(first, time).save(draft()) as SaveResult.Saved).taskId
        first.close()
        val second = AppDatabase.open(context, "file-test.db")
        assertEquals("Push-ups", second.tasks().byId(id)!!.title)
        second.close()

        val path = context.getDatabasePath("file-test.db").path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
        val third = AppDatabase.open(context, "file-test.db")
        try {
            third.tasks().tasks()
            fail("A schema without a migration must not open")
        } catch (_: IllegalStateException) {
        } finally {
            third.close()
        }
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            raw.rawQuery("SELECT COUNT(*) FROM tasks", null).use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
        }
    }
}

private fun FakeTime.todayText(): String = java.time.LocalDate.ofEpochDay(today()).toString()
