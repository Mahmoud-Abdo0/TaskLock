package com.tasklock.app

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.media.AudioManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tasklock.app.data.AccountRepository
import com.tasklock.app.data.AccountResult
import com.tasklock.app.data.AppDatabase
import com.tasklock.app.data.AppSettings
import com.tasklock.app.data.BackupCipher
import com.tasklock.app.data.BackupRepository
import com.tasklock.app.data.InvalidBackupException
import com.tasklock.app.data.SaveResult
import com.tasklock.app.data.SettingsStore
import com.tasklock.app.data.TaskDraft
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.data.TaskRunningException
import com.tasklock.app.data.WrongPasswordException
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.restriction.BlockPolicy
import com.tasklock.app.restriction.NotificationPolicy
import com.tasklock.app.restriction.RestrictionController
import com.tasklock.app.restriction.RestrictionSession
import com.tasklock.app.system.AppLanguage
import com.tasklock.app.system.AppLocale
import com.tasklock.app.system.DeviceStatus
import com.tasklock.app.system.NotificationFacts
import com.tasklock.app.system.NotificationHealth
import com.tasklock.app.system.NotificationIssue
import com.tasklock.app.system.Notifier
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Runs the real coordinator against simulated Android services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SystemTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val time = FakeTime("2026-12-14T08:00")
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val manager = context.getSystemService(NotificationManager::class.java)
    private lateinit var container: AppContainer

    private var present = true

    private fun newContainer(database: AppDatabase, file: String = "settings") = AppContainer(
        context, database,
        SettingsStore(PreferenceDataStoreFactory.create { folder.root.resolve("$file.preferences_pb") }), time, { present },
    )

    @Before
    fun open() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        container = newContainer(Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build())
        runBlocking { container.notifier.updateChannels(container.settings.current()) }
    }

    @After
    fun close() = container.db.close()

    private suspend fun add(mode: CommitmentMode = CommitmentMode.STRICT): Long =
        (container.coordinator.save(TaskDraft(title = "Push-ups", mode = mode)) as SaveResult.Saved).taskId
    private suspend fun goTo(text: String) {
        time.goTo(text)
        container.coordinator.sync()
    }
    private fun today(taskId: Long) = TaskOccurrence.idFor(taskId, time.today())
    private fun notifications() = shadowOf(manager).allNotifications

    // Alarms

    @Test
    fun exactlyOneAlarmIsSetForTheNextEvent() = runBlocking {
        add()
        repeat(5) { container.coordinator.sync() }
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(time.at("2026-12-14T16:00"), alarms.scheduledAlarms.single().triggerAtMs)
        goTo("2026-12-14T16:00")
        assertEquals(time.at("2026-12-14T16:30"), alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun withoutExactPermissionAnInexactAlarmIsUsed() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        add()
        assertFalse(container.scheduler.canBeExact())
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun rebootRebuildsTheAlarmAndShowsTheRunningTaskAgain() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:00")
        alarms.scheduledAlarms.clear()
        manager.cancelAll()
        time.rebootAt("2026-12-14T16:10")
        val afterBoot = newContainer(container.db, "after-boot")
        afterBoot.coordinator.sync(afterRestart = true)
        assertEquals(time.at("2026-12-14T16:30"), alarms.scheduledAlarms.single().triggerAtMs)
        assertEquals(1, notifications().size)
        assertEquals(today(id), afterBoot.restriction.session.value?.occurrenceId)
    }

    // Notifications

    @Test
    fun eachOccurrenceNotifiesOnce() = runBlocking {
        add()
        goTo("2026-12-14T16:00")
        assertEquals(1, notifications().size)
        manager.cancelAll()
        repeat(3) { container.coordinator.sync() }
        assertTrue(notifications().isEmpty())
    }

    @Test
    fun soundAndVibrationAreIndependent() {
        for (sound in listOf(true, false)) for (vibration in listOf(true, false)) {
            container.notifier.updateChannels(AppSettings(soundOn = sound, vibrationOn = vibration))
            val channel = manager.getNotificationChannel(Notifier.taskChannelId(sound, vibration))
            assertEquals("sound $sound", sound, channel.sound != null)
            assertEquals("vibration $vibration", vibration, channel.shouldVibrate())
            if (sound) assertEquals(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI, channel.sound)
            assertFalse("Must respect Do Not Disturb", channel.canBypassDnd())
            assertEquals(1, manager.notificationChannels.count { it.id.startsWith("tasks_") })
        }
    }

    @Test
    fun notificationProblemsAreExplained() {
        val ok = NotificationFacts(true, 4, true, NotificationManager.INTERRUPTION_FILTER_ALL, AudioManager.RINGER_MODE_NORMAL, 5)
        fun issues(facts: NotificationFacts, sound: Boolean = true) = NotificationHealth.issues(facts, sound)
        assertTrue(issues(ok).isEmpty())
        assertEquals(listOf(NotificationIssue.BLOCKED), issues(ok.copy(allowed = false)))
        assertEquals(listOf(NotificationIssue.CHANNEL_BLOCKED), issues(ok.copy(channelImportance = 0)))
        assertEquals(
            listOf(NotificationIssue.DO_NOT_DISTURB),
            issues(ok.copy(interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)),
        )
        assertEquals(listOf(NotificationIssue.RINGER_SILENT), issues(ok.copy(ringerMode = AudioManager.RINGER_MODE_SILENT)))
        assertEquals(listOf(NotificationIssue.VOLUME_ZERO), issues(ok.copy(notificationVolume = 0)))
        assertTrue("No sound wanted, so no warning", issues(ok.copy(notificationVolume = 0, channelHasSound = false), false).isEmpty())
    }

    // Restrictions

    private val session = RestrictionSession("1:1", "T", CommitmentMode.STRICT, 0, 1_000)

    @Test
    fun blockPolicy() {
        val settings = AppSettings(restrictedApps = setOf("game", "phone"))
        fun blocks(name: String, s: AppSettings = settings, active: RestrictionSession? = session, now: Long = 500) =
            BlockPolicy.shouldBlock(name, active, s, protectedApps = setOf("phone"), launchableApps = setOf("game", "bank", "phone"), now = now)
        assertTrue(blocks("game"))
        assertFalse("Protected apps win even when selected", blocks("phone"))
        assertFalse(blocks("bank"))
        assertFalse("No task, no blocking", blocks("game", active = null))
        assertTrue("The deadline does not end a restriction", blocks("game", now = 1_000))
        assertTrue("Restricted apps lead to the Start button", blocks("game", active = session.copy(awaitingStart = true)))
        assertFalse("Not once that time is over", blocks("game", active = session.copy(awaitingStart = true), now = 1_000))
        val all = AppSettings(restrictAllApps = true, allowedApps = setOf("bank"))
        assertTrue(blocks("game", all))
        assertFalse(blocks("bank", all))
        assertFalse("Background parts of Android are not launchable", blocks("system.part", all))
    }

    @Test
    fun appInfoIsClosedOnlyDuringATask() {
        assertTrue(BlockPolicy.isAppInfo("com.android.settings", "com.android.settings.applications.InstalledAppDetails"))
        assertTrue(BlockPolicy.isAppInfo("com.android.settings", "com.android.settings.applications.InstalledAppDetailsTop"))
        assertFalse("Other settings stay free", BlockPolicy.isAppInfo("com.android.settings", "com.android.settings.Settings"))
        assertFalse(BlockPolicy.isAppInfo("game", "game.InstalledAppDetails"))
        assertTrue(BlockPolicy.closesAppInfo(session, now = 500, elapsed = 0))
        assertFalse("No task", BlockPolicy.closesAppInfo(null, now = 500, elapsed = 0))
        assertTrue("Overdue", BlockPolicy.closesAppInfo(session, now = 1_000, elapsed = 0))
        assertFalse("Not started", BlockPolicy.closesAppInfo(session.copy(awaitingStart = true), now = 500, elapsed = 0))
        assertFalse("Break", BlockPolicy.closesAppInfo(session.copy(breakUntil = 100), now = 500, elapsed = 50))
        assertTrue("After the break", BlockPolicy.closesAppInfo(session.copy(breakUntil = 100), now = 500, elapsed = 100))
    }

    @Test
    fun protectedAppsIncludeOwnAppSettingsAndHomeScreen() {
        val packages = shadowOf(context.packageManager)
        val home = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        packages.addResolveInfoForIntent(
            home,
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "my.launcher"
                    name = "Home"
                    applicationInfo = ApplicationInfo().apply { packageName = "my.launcher" }
                }
            },
        )
        val protected = container.apps.protectedApps()
        assertTrue(protected.containsAll(listOf(context.packageName, "com.android.settings", "com.android.systemui", "my.launcher")))
    }

    @Test
    fun emergencyReleasesAtOnceAndForGood() = runBlocking {
        val id = add(CommitmentMode.MODERATE)
        goTo("2026-12-14T16:05")
        assertNotNull(container.restriction.session.value)
        container.coordinator.emergency(today(id))
        assertNull(container.restriction.session.value)
        goTo("2026-12-14T16:10")
        assertNull(container.restriction.session.value)
        goTo("2026-12-14T16:40")
        assertEquals(OccurrenceState.EMERGENCY_INTERRUPTED, container.db.occurrences().byId(today(id))!!.state)
        assertTrue(container.db.scores().transactions().isEmpty())
    }

    @Test
    fun strictTaskCannotBeReleased() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:05")
        container.coordinator.emergency(today(id))
        assertNotNull(container.restriction.session.value)
        container.restriction.release(today(id))
        container.coordinator.sync()
        assertNotNull("An old release mark does not count either", container.restriction.session.value)
        assertEquals(OccurrenceState.ACTIVE, container.db.occurrences().byId(today(id))!!.state)
    }

    @Test
    fun breakOpensAppsAndEndsByItself() = runBlocking {
        val id = add(CommitmentMode.MODERATE)
        goTo("2026-12-14T16:05")
        container.coordinator.startBreak(today(id), 5 * 60_000)
        val apps = AppSettings(restrictedApps = setOf("game"))
        fun blocked() = BlockPolicy.shouldBlock("game", container.restriction.session.value, apps, emptySet(), emptySet(), time.now(), time.elapsed())
        assertFalse(blocked())
        assertEquals(time.at("2026-12-14T16:10"), alarms.scheduledAlarms.single().triggerAtMs)
        time.goTo("2026-12-14T16:10")
        assertTrue("Even before the alarm arrives", blocked())
        container.coordinator.sync()
        assertTrue(blocked())
        assertEquals(OccurrenceState.ACTIVE, container.db.occurrences().byId(today(id))!!.state)
    }

    @Test
    fun overdueTaskStaysBlockedAndAnnouncedUntilItIsResolved() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:00")
        manager.cancelAll()
        goTo("2026-12-14T16:30")
        assertEquals("One notification about the end", 1, count(Notifier.ID_TASK))
        manager.cancelAll()
        goTo("2026-12-14T19:00")
        assertEquals("Not again", 0, count(Notifier.ID_TASK))
        assertEquals("Alarm, database and lock agree", today(id), container.restriction.session.value?.occurrenceId)
        assertEquals("No alarm for the task itself, only the review", time.at("2026-12-14T21:00"), alarms.scheduledAlarms.single().triggerAtMs)
        container.coordinator.complete(today(id))
        assertNull(container.restriction.session.value)
        assertEquals(0, count(Notifier.ID_TASK))
    }

    @Test
    fun lockedDeviceGetsAStartButtonInsteadOfARunningTask() = runBlocking {
        present = false
        val id = add()
        goTo("2026-12-14T16:00")
        assertEquals(today(id), container.restriction.awaitingStart.value)
        assertTrue(container.restriction.session.value!!.awaitingStart)
        assertEquals(1, count(Notifier.ID_TASK))
        present = true
        goTo("2026-12-14T16:10")
        assertEquals(today(id), container.restriction.awaitingStart.value)
        container.coordinator.start(today(id))
        assertNull(container.restriction.awaitingStart.value)
        assertFalse(container.restriction.session.value!!.awaitingStart)
        assertEquals("The user is already there", 0, count(Notifier.ID_TASK))
        assertEquals(time.at("2026-12-14T16:30"), alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun realPresenceNeedsAnUnlockedScreen() {
        val presence = com.tasklock.app.system.DevicePresence(context)
        val keyguard = shadowOf(context.getSystemService(android.app.KeyguardManager::class.java))
        val power = shadowOf(context.getSystemService(android.os.PowerManager::class.java))
        power.turnScreenOn(true)
        keyguard.setKeyguardLocked(false)
        assertTrue(presence())
        keyguard.setKeyguardLocked(true)
        assertFalse(presence())
        keyguard.setKeyguardLocked(false)
        power.turnScreenOn(false)
        assertFalse(presence())
    }

    @Test
    fun unresolvedTasksSurviveABackup() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:00")
        goTo("2026-12-14T17:00")
        val file = backups(container).createExport()
        container.coordinator.complete(today(id))
        backups(container).restore(backups(container).read(file, null))
        assertEquals(OccurrenceState.EXPIRED, container.db.occurrences().byId(today(id))!!.state)
        assertEquals(0L, container.db.scores().profile()!!.balance)
        assertTrue("An open decision does not lock the backup page", runCatching { backups(container).restore(backups(container).read(file, null)) }.isSuccess)
        container.coordinator.sync()
        assertNull(container.restriction.session.value)
        container.coordinator.complete(today(id))
        assertTrue(container.db.scores().profile()!!.balance > 0)
    }

    // Reminders

    private fun count(id: Int) = manager.activeNotifications.count { it.id == id }

    @Test
    fun deadlineReminderComesOnceAndFollowsTheDeadline() = runBlocking {
        val long = TaskDraft(title = "Long", startMinute = 16 * 60, endMinute = 17 * 60 + 30, reminderMinutes = 10)
        val id = (container.coordinator.save(long) as SaveResult.Saved).taskId
        goTo("2026-12-14T16:00")
        assertEquals(time.at("2026-12-14T17:20"), alarms.scheduledAlarms.single().triggerAtMs)
        goTo("2026-12-14T17:00")
        container.coordinator.postpone(today(id), 15)
        goTo("2026-12-14T17:20")
        assertEquals("The deadline moved to 17:45", 0, count(Notifier.ID_DEADLINE))
        assertEquals(time.at("2026-12-14T17:35"), alarms.scheduledAlarms.single().triggerAtMs)
        goTo("2026-12-14T17:35")
        assertEquals(1, count(Notifier.ID_DEADLINE))
        manager.cancelAll()
        repeat(3) { container.coordinator.sync() }
        assertEquals("No duplicate", 0, count(Notifier.ID_DEADLINE))
    }

    @Test
    fun deadlineReminderGoesAwayWithTheTask() = runBlocking {
        val long = TaskDraft(title = "Long", startMinute = 16 * 60, endMinute = 17 * 60 + 30, reminderMinutes = 5)
        val id = (container.coordinator.save(long) as SaveResult.Saved).taskId
        goTo("2026-12-14T16:00")
        goTo("2026-12-14T17:25")
        assertEquals(1, count(Notifier.ID_DEADLINE))
        container.coordinator.complete(today(id))
        assertEquals(0, count(Notifier.ID_DEADLINE))
    }

    @Test
    fun hourLongTaskHasNoDeadlineReminder() = runBlocking {
        container.coordinator.save(TaskDraft(title = "Hour", startMinute = 16 * 60, endMinute = 17 * 60, reminderMinutes = 10))
        goTo("2026-12-14T16:00")
        goTo("2026-12-14T16:55")
        assertEquals(0, count(Notifier.ID_DEADLINE))
    }

    @Test
    fun upcomingReminderOnlyWhileNothingRuns() = runBlocking {
        container.settings.update { it.copy(upcomingMinutes = 10) }
        val first = add(CommitmentMode.FLEXIBLE)
        container.coordinator.save(TaskDraft(title = "Next", startMinute = 16 * 60 + 35, endMinute = 17 * 60))
        assertEquals(time.at("2026-12-14T15:50"), alarms.scheduledAlarms.single().triggerAtMs)
        goTo("2026-12-14T15:50")
        assertEquals(1, count(Notifier.ID_UPCOMING))
        manager.cancelAll()
        repeat(3) { container.coordinator.sync() }
        assertEquals("No duplicate", 0, count(Notifier.ID_UPCOMING))
        goTo("2026-12-14T16:27")
        assertEquals("Another task is running", 0, count(Notifier.ID_UPCOMING))
        container.coordinator.complete(today(first))
        assertEquals(1, count(Notifier.ID_UPCOMING))
        goTo("2026-12-14T16:35")
        assertEquals("The task has begun", 0, count(Notifier.ID_UPCOMING))
    }

    @Test
    fun deletedTaskTakesItsReminderAndAlarmAlong() = runBlocking {
        container.settings.update { it.copy(upcomingMinutes = 15) }
        val id = add(CommitmentMode.FLEXIBLE)
        goTo("2026-12-14T15:50")
        assertEquals(1, count(Notifier.ID_UPCOMING))
        container.coordinator.delete(id)
        assertEquals(0, count(Notifier.ID_UPCOMING))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun resetLeavesNothingBehindButTheSettings() = runBlocking {
        container.settings.update { it.copy(restrictedApps = setOf("game"), upcomingMinutes = 5) }
        add()
        goTo("2026-12-14T16:05")
        container.coordinator.setFocusTimer(10)
        assertNotNull(container.restriction.session.value)
        container.coordinator.resetEverything()
        assertNull(container.restriction.session.value)
        assertEquals(0, manager.activeNotifications.size)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        goTo("2026-12-15T16:05")
        assertNull("No old task comes back", container.restriction.session.value)
        assertEquals(0, manager.activeNotifications.size)
        assertEquals(setOf("game"), container.settings.current().restrictedApps)
        assertEquals(5, container.settings.current().upcomingMinutes)
    }

    @Test
    fun releaseSurvivesADeathBeforeTheDatabaseWasWritten() = runBlocking {
        val id = add(CommitmentMode.MODERATE)
        goTo("2026-12-14T16:05")
        // Only the release itself happens, then the process ends and the task's time passes.
        container.restriction.release(today(id))
        time.goTo("2026-12-14T16:40")
        val restarted = newContainer(container.db, "restarted")
        restarted.coordinator.sync()
        assertNull(restarted.restriction.session.value)
        assertEquals(OccurrenceState.EMERGENCY_INTERRUPTED, container.db.occurrences().byId(today(id))!!.state)
        assertTrue(container.db.scores().transactions().isEmpty())
    }

    @Test
    fun completingOrPostponingReleasesRestrictions() = runBlocking {
        val id = add(CommitmentMode.FLEXIBLE)
        goTo("2026-12-14T16:05")
        container.coordinator.postpone(today(id), 5)
        assertNull(container.restriction.session.value)
        goTo("2026-12-14T16:10")
        assertNotNull(container.restriction.session.value)
        container.coordinator.complete(today(id))
        assertNull(container.restriction.session.value)
    }

    @Test
    fun statusIsOnlyReadyWhenBlockingReallyWorks() {
        val ready = DeviceStatus(true, true, accessibilityEnabled = true, accessibilityRunning = true, accessibilityConsent = true, windowConsent = true)
        assertTrue(ready.allRequiredGranted)
        assertTrue("The older consent still blocks", ready.copy(windowConsent = false).canRestrict)
        assertFalse(ready.copy(windowConsent = false).allRequiredGranted)
        assertFalse(ready.copy(accessibilityRunning = false).canRestrict)
        assertFalse(ready.copy(accessibilityConsent = false).canRestrict)
        assertFalse(ready.copy(exactAlarms = false).allRequiredGranted)
        RestrictionController.serviceConnected.value = false
        runBlocking {
            val actual = container.status.read(container.settings.current(), container.settings.currentDevice())
            assertFalse("The accessibility service is off in this test", actual.canRestrict)
        }
    }

    @Test
    fun focusTimerNeverCompletesATask() = runBlocking {
        val id = add()
        goTo("2026-12-14T16:00")
        container.coordinator.setFocusTimer(10)
        assertEquals(time.at("2026-12-14T16:10"), alarms.scheduledAlarms.single().triggerAtMs)
        goTo("2026-12-14T16:10")
        assertEquals(0, container.settings.currentDevice().focusEndsAt)
        assertEquals(OccurrenceState.ACTIVE, container.db.occurrences().byId(today(id))!!.state)
    }

    // Account and backup

    @Test
    fun accountStoresOnlyASaltedHash() = runBlocking {
        val account = AccountRepository(container.db, container.engine, iterations = 1_000)
        assertEquals(AccountResult.WEAK_PASSWORD, account.create("Sara", "short"))
        assertEquals(AccountResult.OK, account.create("Sara", "correct horse"))
        val profile = container.db.scores().profile()!!
        assertNotNull(profile.passwordSalt)
        assertNotEquals("correct horse", profile.passwordHash)
        assertFalse(profile.toString().contains(profile.passwordHash!!))
        assertEquals(AccountResult.WRONG_PASSWORD, account.verify("wrong horse"))
        assertEquals(AccountResult.OK, account.changePassword("correct horse", "battery staple"))
        assertNotEquals(profile.passwordSalt, container.db.scores().profile()!!.passwordSalt)
        assertEquals(AccountResult.WRONG_PASSWORD, account.delete("correct horse"))
        assertEquals(AccountResult.OK, account.delete("battery staple"))
        assertFalse(container.db.scores().profile()!!.hasAccount)
    }

    private fun backups(target: AppContainer) = BackupRepository(target.db, target.engine, target.settings, time, iterations = 1_000)

    @Test
    fun encryptedBackupRestoresEverythingWithoutPenalties() = runBlocking {
        val id = add(CommitmentMode.FLEXIBLE)
        goTo("2026-12-14T16:05")
        container.coordinator.complete(today(id), "Did 12")
        container.settings.update { it.copy(restrictedApps = setOf("game"), soundOn = false) }
        val file = backups(container).createEncrypted("long password")
        assertFalse("Task titles must not be readable", String(file, Charsets.ISO_8859_1).contains("Push-ups"))

        time.goTo("2026-12-20T12:00")
        val other = newContainer(Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build(), "other")
        val repository = backups(other)
        assertThrows(WrongPasswordException::class.java) { runBlocking { repository.read(file, "bad password") } }
        val damaged = file.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertThrows(WrongPasswordException::class.java) { runBlocking { repository.read(damaged, "long password") } }

        repository.restore(repository.read(file, "long password"))
        other.coordinator.sync()
        assertEquals(1, other.db.scores().profile()!!.balance)
        assertEquals("Did 12", other.db.occurrences().all().first { it.state.isFinal }.note)
        assertEquals(1, other.db.scores().transactions().size)
        assertEquals(1, other.db.scores().streak(id)!!.current)
        assertEquals(setOf("game"), other.settings.current().restrictedApps)
        assertFalse(other.settings.current().soundOn)
        other.db.close()
    }

    @Test
    fun exportLeavesOutCredentialsAndImportKeepsTheAccount() = runBlocking {
        add()
        val account = AccountRepository(container.db, container.engine, iterations = 1_000)
        account.create("Sara", "correct horse")
        val hash = container.db.scores().profile()!!.passwordHash!!
        val file = backups(container).createExport()
        assertFalse(BackupCipher.isEncrypted(file))
        assertFalse(String(file).contains(hash))
        backups(container).restore(backups(container).read(file, null))
        assertEquals(AccountResult.OK, account.verify("correct horse"))
    }

    @Test
    fun badFilesAndRunningTasksLeaveDataUntouched() = runBlocking {
        val id = add()
        val repository = backups(container)
        val good = String(repository.createExport())
        for (bad in listOf("hello", "{}", good.replace("\"points\": 7", "\"points\": -5"), good.replace("\"balance\": 0", "\"balance\": 999"))) {
            assertNotEquals(good, bad)
            assertThrows(InvalidBackupException::class.java) { runBlocking { repository.read(bad.toByteArray(), null) } }
        }
        goTo("2026-12-14T16:05")
        assertThrows(TaskRunningException::class.java) { runBlocking { repository.restore(repository.read(good.toByteArray(), null)) } }
        assertEquals(OccurrenceState.ACTIVE, container.db.occurrences().byId(today(id))!!.state)
    }

    @Test
    fun backupFromVersionOneIsAcceptedWithTheNewRewards() = runBlocking {
        val id = add()
        val repository = backups(container)
        val old = String(repository.createExport())
            .replace("\"format\": 4", "\"format\": 1").replace("\"points\": 7", "\"points\": 250")
            .lines().filterNot { line ->
                listOf("days", "reminderMinutes", "originalDuration", "breakAllowance", "upcomingMinutes", "overtime", "customApps").any { line.trim().startsWith("\"$it\"") }
            }.joinToString("\n").replace(Regex(",(\\s*[}\\]])"), "$1")
        assertTrue(old.contains("\"points\": 250") && old.contains("\"format\": 1"))
        repository.restore(repository.read(old.toByteArray(), null))
        assertEquals(7, container.db.tasks().byId(id)!!.points)
    }

    // Language and manifest

    @Test
    fun arabicIsDefaultAndLanguageIsRemembered() {
        val arabic = AppLocale.wrap(context)
        assertEquals("الرئيسية", arabic.getString(R.string.tab_home))
        assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, arabic.resources.configuration.layoutDirection)
        assertEquals("رصيد النقاط: 25", arabic.getString(R.string.home_points, 25))
        AppLocale.set(context, AppLanguage.ENGLISH)
        val english = AppLocale.wrap(context)
        assertEquals("Home", english.getString(R.string.tab_home))
        assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, english.resources.configuration.layoutDirection)
        assertEquals(AppLanguage.ENGLISH, AppLocale.current(context))
    }

    @Test
    fun appHasNoInternetPermission() {
        val requested = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertFalse(requested.contains(android.Manifest.permission.INTERNET))
        assertFalse(requested.contains(android.Manifest.permission.SYSTEM_ALERT_WINDOW))
    }

    // Apps for one task (1.2.1)

    @Test
    fun taskAppsReplaceTheSettingsOnlyForThatTask() {
        val settings = AppSettings(restrictedApps = setOf("game"), restrictAllApps = false)
        val own = session.copy(apps = setOf("video", "phone"))
        fun blocks(name: String, active: RestrictionSession?, s: AppSettings = settings) =
            BlockPolicy.shouldBlock(name, active, s, protectedApps = setOf("phone"), launchableApps = setOf("game", "video", "phone"), now = 500)
        assertTrue(blocks("video", own))
        assertFalse("The settings list does not apply to that task", blocks("game", own))
        assertFalse("Protected apps stay free even when chosen", blocks("phone", own))
        assertFalse("Restrict all apps does not widen a task's own list", blocks("game", own, AppSettings(restrictAllApps = true)))
        assertTrue("Without its own list a task uses the settings", blocks("game", session))
        assertFalse(blocks("video", session))
    }

    @Test
    fun theRunningTaskDecidesWhichAppsAreRestricted() = runBlocking {
        val own = (container.coordinator.save(TaskDraft(title = "Study", mode = CommitmentMode.FLEXIBLE, customApps = setOf("video"))) as SaveResult.Saved).taskId
        val other = (
            container.coordinator.save(TaskDraft(title = "Read", mode = CommitmentMode.FLEXIBLE, startMinute = 17 * 60, endMinute = 17 * 60 + 30))
                as SaveResult.Saved
            ).taskId
        container.settings.update { it.copy(restrictedApps = setOf("game")) }
        goTo("2026-12-14T16:05")
        assertEquals(setOf("video"), container.restriction.session.value?.apps)
        container.coordinator.complete(today(own))
        assertNull(container.restriction.session.value)
        goTo("2026-12-14T17:05")
        val next = container.restriction.session.value!!
        assertEquals(today(other), next.occurrenceId)
        assertNull("The next task is back on the settings", next.apps)
        assertEquals("The settings were never changed", setOf("game"), container.settings.current().restrictedApps)
    }

    @Test
    fun taskAppsSurviveABackupAndOlderFilesStillRead() = runBlocking {
        container.coordinator.save(TaskDraft(title = "Study", customApps = setOf("video", "chat")))
        val file = backups(container).createExport()
        val other = newContainer(Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build(), "other")
        backups(other).restore(backups(other).read(file, null))
        assertEquals("chat\nvideo", other.db.tasks().tasks().single().customApps)

        // A file written by 1.1.3 has format 3 and no customApps field.
        val old = String(file).replace(Regex(",?\\s*\"customApps\":\\s*(null|\"[^\"]*\")"), "").replace("\"format\": 4", "\"format\": 3")
        assertFalse(old.contains("customApps"))
        backups(other).restore(backups(other).read(old.toByteArray(), null))
        assertNull(other.db.tasks().tasks().single().customApps)
        other.db.close()
    }

    @Test
    fun notificationsOfRestrictedAppsAreSnoozedUntilTheEnd() {
        val settings = AppSettings(restrictedApps = setOf("chat"))
        val running = RestrictionSession("1:1", "T", CommitmentMode.STRICT, 0, 30 * 60_000L)
        fun snooze(name: String, category: String? = null, ongoing: Boolean = false, active: RestrictionSession? = running, now: Long = 10 * 60_000L) =
            NotificationPolicy.snoozeFor(name, category, ongoing, active, settings, setOf("sms"), setOf("chat", "sms"), now, 0)
        assertEquals("In steps, so an early end brings them back soon", NotificationPolicy.STEP, snooze("chat"))
        assertEquals("Until the planned end when it is near", 5 * 60_000L, snooze("chat", now = 25 * 60_000L))
        assertNull("Other apps stay", snooze("mail"))
        assertNull("Protected apps stay", snooze("sms"))
        assertNull("Calls stay", snooze("chat", android.app.Notification.CATEGORY_CALL))
        assertNull("Ongoing ones stay", snooze("chat", ongoing = true))
        assertNull("No task, nothing hidden", snooze("chat", active = null))
        assertNull("Not during a break", snooze("chat", active = running.copy(breakUntil = 5)))
        assertEquals("Never a snooze of nothing", NotificationPolicy.MIN_SNOOZE, snooze("chat", now = 30 * 60_000L - 1))
        assertEquals("Overdue: again and again in steps", NotificationPolicy.STEP, snooze("chat", now = 40 * 60_000L))
        assertEquals("Task apps count too", NotificationPolicy.STEP, NotificationPolicy.snoozeFor("video", null, false, running.copy(apps = setOf("video")), settings, emptySet(), emptySet(), 10 * 60_000L, 0))
    }
}
