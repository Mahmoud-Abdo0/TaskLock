package com.tasklock.app.data

import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.PointsCalculator
import com.tasklock.app.domain.ReminderPolicy
import com.tasklock.app.domain.RewardPolicy
import com.tasklock.app.domain.ScheduleSpec
import com.tasklock.app.system.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupData(
    val format: Int,
    val createdAt: Long,
    val tasks: List<Task>,
    val occurrences: List<TaskOccurrence>,
    val transactions: List<PointTransaction>,
    val streaks: List<TaskStreak>,
    val streakHistory: List<StreakRecord>,
    val achievements: List<UnlockedAchievement>,
    val profile: UserProfile,
    val settings: AppSettings,
    /** Missing in files made by version 1.0.0. */
    val days: List<DailyResult> = emptyList(),
)

class InvalidBackupException(message: String) : Exception(message)

/** A task is running, and replacing all data would be a way around it. */
class TaskRunningException : Exception()

/**
 * Two kinds of file: an encrypted backup with everything, and a readable JSON export that leaves
 * out the password hash. Both are written to a place the user picks and never leave the device.
 */
class BackupRepository(
    private val db: AppDatabase,
    private val engine: TaskEngine,
    private val settings: SettingsStore,
    private val time: TimeSource,
    private val iterations: Int = Pbkdf2.ITERATIONS,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun createEncrypted(password: String): ByteArray {
        val data = snapshot(withAccount = true)
        return withContext(Dispatchers.Default) {
            BackupCipher.encrypt(json.encodeToString(data).encodeToByteArray(), password.toCharArray(), iterations)
        }
    }

    suspend fun createExport(): ByteArray {
        val data = snapshot(withAccount = false)
        return withContext(Dispatchers.Default) { json.encodeToString(data).encodeToByteArray() }
    }

    private suspend fun snapshot(withAccount: Boolean): BackupData {
        val appSettings = settings.current()
        return engine.atomically {
            val profile = db.scores().profile() ?: UserProfile()
            BackupData(
                format = FORMAT,
                createdAt = time.now(),
                tasks = db.tasks().allIncludingDeleted(),
                occurrences = db.occurrences().all(),
                transactions = db.scores().transactions(),
                streaks = db.scores().streaks(),
                streakHistory = db.scores().streakRecords(),
                achievements = db.scores().achievements(),
                profile = if (withAccount) profile else profile.withoutAccount(),
                settings = appSettings,
                days = db.scores().dayResults(),
            )
        }
    }

    /** Reads and fully checks a file without changing anything. */
    suspend fun read(bytes: ByteArray, password: String?): BackupData = withContext(Dispatchers.Default) {
        val plain = if (BackupCipher.isEncrypted(bytes)) {
            BackupCipher.decrypt(bytes, (password ?: throw WrongPasswordException()).toCharArray())
        } else {
            bytes
        }
        val data = try {
            json.decodeFromString<BackupData>(plain.decodeToString())
        } catch (e: SerializationException) {
            throw InvalidBackupException("Not a TaskLock file: ${e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException("Not a TaskLock file: ${e.javaClass.simpleName}")
        }
        check(data)
        data
    }

    /** Replaces all data in one transaction. If anything fails, the current data stays as it was. */
    suspend fun restore(data: BackupData) {
        check(data)
        engine.atomically {
            if (db.occurrences().open().any { it.state.isCurrent }) throw TaskRunningException()
            val now = time.now()
            val currentProfile = db.scores().profile() ?: UserProfile()
            db.scores().deleteTransactions()
            db.scores().deleteStreaks()
            db.scores().deleteStreakRecords()
            db.scores().deleteAchievements()
            db.scores().deleteDays()
            // Occurrences go with their tasks through the foreign key.
            db.tasks().deleteAll()

            // Starting from now means the time since the backup was made cannot cause penalties.
            // The reward always follows the rules, whatever the file says. Finished records are history and stay.
            db.tasks().insertAll(
                data.tasks.map {
                    it.copy(
                        effectiveFrom = now,
                        points = RewardPolicy.reward(it.mode, it.schedule.durationMillis),
                        reminderMinutes = ReminderPolicy.deadlineReminder(it.reminderMinutes, it.schedule.durationMillis),
                    )
                },
            )
            db.occurrences().insertAll(
                data.occurrences.filter { it.state.isFinal || it.state in UNRESOLVED }.map {
                    val item = if (it.state in UNRESOLVED) it.copy(state = OccurrenceState.EXPIRED).with(it.breakState.copy(planned = 0, anchor = null)) else it
                    if (item.originalDuration > 0) item else item.copy(originalDuration = item.scheduledEnd - item.scheduledStart)
                },
            )
            db.scores().insertDays(data.days)
            db.scores().insertTransactions(data.transactions)
            db.scores().insertStreaks(data.streaks)
            db.scores().insertStreakRecords(data.streakHistory)
            db.scores().unlock(data.achievements)
            // An export has no account, so importing one keeps the account on this device.
            val account = if (data.profile.hasAccount) data.profile else currentProfile
            db.scores().saveProfile(account.copy(id = UserProfile.SINGLE_ID).with(data.profile.totals))
        }
        settings.update { data.settings }
    }

    /** Rejects files that would break the rules the app relies on. */
    private fun check(data: BackupData) {
        fun ensure(condition: Boolean, message: () -> String) {
            if (!condition) throw InvalidBackupException(message())
        }
        ensure(data.format in 1..FORMAT) { "Unsupported format ${data.format}" }
        val minutes = 0 until ScheduleSpec.DAY_MINUTES
        val taskIds = data.tasks.map { it.id }.toSet()
        ensure(taskIds.size == data.tasks.size) { "Duplicate tasks" }
        data.tasks.forEach {
            ensure(
                it.id > 0 && it.title.isNotBlank() && it.startMinute in minutes && it.endMinute in minutes &&
                    it.startMinute != it.endMinute && it.repeatDays in 0..ScheduleSpec.EVERY_DAY &&
                    (it.repeatDays != 0 || it.onceDay != null) &&
                    it.points in 1..PointsCalculator.MAX_RECORDED_POINTS,
            ) { "Invalid task" }
        }
        val finished = data.occurrences.filter { it.state.isFinal }.map { it.id }.toSet()
        ensure(data.occurrences.map { it.id }.toSet().size == data.occurrences.size) { "Duplicate occurrences" }
        data.occurrences.forEach {
            ensure(it.taskId in taskIds && it.id == TaskOccurrence.idFor(it.taskId, it.epochDay) && it.effectiveStart < it.effectiveEnd) {
                "Invalid occurrence"
            }
        }
        ensure(data.transactions.map { it.occurrenceId }.toSet().size == data.transactions.size) { "Duplicate transactions" }
        data.transactions.forEach {
            ensure(it.occurrenceId in finished && it.actual in 0..it.intended && it.balanceAfter >= 0) { "Invalid transaction" }
        }
        ensure(data.streaks.all { it.taskId in taskIds && it.current in 0..it.longest }) { "Invalid streak" }
        ensure(data.streakHistory.all { it.taskId in taskIds && it.length > 0 }) { "Invalid streak history" }
        ensure(data.days.map { it.epochDay }.toSet().size == data.days.size) { "Duplicate days" }
        ensure(data.days.all { it.eligible > 0 && it.completed in 0..it.eligible }) { "Invalid day" }
        ensure(data.settings.reviewMinute in minutes && data.settings.upcomingMinutes in ReminderPolicy.CHOICES) { "Invalid settings" }
        with(data.profile) {
            ensure(balance >= 0 && totalDeducted >= 0 && balance == lifetimeEarned - totalDeducted) { "Point totals do not add up" }
            ensure(!hasAccount || (passwordHash != null && passwordSalt != null && passwordIterations in 1..5_000_000)) { "Invalid account" }
        }
    }

    private fun UserProfile.withoutAccount() =
        copy(username = null, passwordHash = null, passwordSalt = null, passwordIterations = 0)

    companion object {
        const val FORMAT = 4

        /** Their time is over but the user has not decided yet. They come back as expired, never as running. */
        private val UNRESOLVED = setOf(OccurrenceState.OVERDUE, OccurrenceState.EXPIRED)
    }
}
