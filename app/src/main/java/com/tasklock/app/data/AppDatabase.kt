package com.tasklock.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tasklock.app.domain.DayTotals
import kotlinx.coroutines.flow.Flow

/** Every state that is not final. A test compares it with OccurrenceState. */
internal const val OPEN_STATES = "'PENDING','AWAITING_START','ACTIVE','POSTPONED','OVERDUE','EXPIRED'"

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY startMinute, title")
    fun observeTasks(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY startMinute, title")
    suspend fun tasks(): List<Task>

    @Query("SELECT * FROM tasks")
    suspend fun allIncludingDeleted(): List<Task>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun byId(id: Long): Task?

    @Insert
    suspend fun insert(task: Task): Long

    @Insert
    suspend fun insertAll(tasks: List<Task>)

    @Update
    suspend fun update(task: Task)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()
}

@Dao
interface OccurrenceDao {
    @Query("SELECT * FROM occurrences WHERE id = :id")
    suspend fun byId(id: String): TaskOccurrence?

    @Query("SELECT * FROM occurrences WHERE state IN ($OPEN_STATES) ORDER BY effectiveEnd, id")
    suspend fun open(): List<TaskOccurrence>

    @Query("SELECT * FROM occurrences WHERE state IN ($OPEN_STATES) ORDER BY effectiveStart, id")
    fun observeOpen(): Flow<List<TaskOccurrence>>

    @Query("SELECT * FROM occurrences WHERE epochDay BETWEEN :from AND :to ORDER BY effectiveStart, id")
    fun observeBetween(from: Long, to: Long): Flow<List<TaskOccurrence>>

    @Query("SELECT * FROM occurrences WHERE epochDay BETWEEN :from AND :to")
    suspend fun between(from: Long, to: Long): List<TaskOccurrence>

    @Query("SELECT * FROM occurrences WHERE state NOT IN ($OPEN_STATES) ORDER BY effectiveStart DESC LIMIT :limit")
    fun observeFinished(limit: Int): Flow<List<TaskOccurrence>>

    @Query("SELECT * FROM occurrences")
    suspend fun all(): List<TaskOccurrence>

    @Query("SELECT id FROM occurrences WHERE epochDay BETWEEN :from AND :to")
    suspend fun idsBetween(from: Long, to: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(items: List<TaskOccurrence>)

    @Insert
    suspend fun insertAll(items: List<TaskOccurrence>)

    @Update
    suspend fun update(item: TaskOccurrence)

    @Query("UPDATE occurrences SET notifiedAt = :now WHERE id = :id")
    suspend fun markNotified(id: String, now: Long)

    @Query("UPDATE occurrences SET reminderFor = :deadline WHERE id = :id")
    suspend fun markReminded(id: String, deadline: Long)

    @Query("UPDATE occurrences SET upcomingFor = :start WHERE id = :id")
    suspend fun markUpcoming(id: String, start: Long)

    @Query("UPDATE occurrences SET note = :note WHERE id = :id")
    suspend fun setNote(id: String, note: String)

    @Query("DELETE FROM occurrences WHERE taskId = :taskId AND state = 'PENDING'")
    suspend fun deletePending(taskId: Long)
}

data class StateCounts(
    val completed: Int = 0,
    val skipped: Int = 0,
    val missed: Int = 0,
    val emergency: Int = 0,
    val technical: Int = 0,
    val strictCompleted: Int = 0,
)

data class TaskStreakRow(val taskId: Long, val title: String, val current: Int, val longest: Int)
data class StreakHistoryRow(val id: Long, val title: String, val length: Int, val startDay: Long, val endDay: Long)

private const val COUNTS =
    "SELECT COALESCE(SUM(state = 'COMPLETED'), 0) AS completed, COALESCE(SUM(state = 'SKIPPED'), 0) AS skipped, " +
        "COALESCE(SUM(state = 'MISSED'), 0) AS missed, COALESCE(SUM(state = 'EMERGENCY_INTERRUPTED'), 0) AS emergency, " +
        "COALESCE(SUM(state = 'TECHNICAL_FAILURE'), 0) AS technical, " +
        "COALESCE(SUM(state = 'COMPLETED' AND mode = 'STRICT'), 0) AS strictCompleted " +
        "FROM occurrences WHERE archived = 0"

private const val DAYS =
    "SELECT epochDay, SUM(state = 'COMPLETED') AS completed, SUM(state = 'SKIPPED') AS skipped, " +
        "SUM(state = 'MISSED') AS missed, SUM(state IN ($OPEN_STATES)) AS open " +
        "FROM occurrences WHERE archived = 0 AND epochDay BETWEEN :from AND :to GROUP BY epochDay ORDER BY epochDay"

@Dao
interface ScoreDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun profile(): UserProfile?

    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observeProfile(): Flow<UserProfile?>

    @Upsert
    suspend fun saveProfile(profile: UserProfile)

    /** Aborts on a duplicate occurrence, which rolls back the surrounding transaction. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(transaction: PointTransaction)

    @Insert
    suspend fun insertTransactions(items: List<PointTransaction>)

    @Query("SELECT * FROM point_transactions ORDER BY createdAt DESC, id DESC")
    fun observeTransactions(): Flow<List<PointTransaction>>

    @Query("SELECT * FROM point_transactions ORDER BY id")
    suspend fun transactions(): List<PointTransaction>

    @Query("DELETE FROM point_transactions")
    suspend fun deleteTransactions()

    @Query("SELECT * FROM task_streaks WHERE taskId = :taskId")
    suspend fun streak(taskId: Long): TaskStreak?

    @Query("SELECT * FROM task_streaks")
    suspend fun streaks(): List<TaskStreak>

    @Upsert
    suspend fun saveStreak(streak: TaskStreak)

    @Insert
    suspend fun insertStreaks(items: List<TaskStreak>)

    @Query("DELETE FROM task_streaks")
    suspend fun deleteStreaks()

    @Insert
    suspend fun insertStreakRecord(record: StreakRecord)

    @Insert
    suspend fun insertStreakRecords(items: List<StreakRecord>)

    @Query("SELECT * FROM streak_history ORDER BY id")
    suspend fun streakRecords(): List<StreakRecord>

    @Query("DELETE FROM streak_history")
    suspend fun deleteStreakRecords()

    @Query(
        "SELECT t.id AS taskId, t.title AS title, s.`current` AS `current`, s.longest AS longest " +
            "FROM task_streaks s JOIN tasks t ON t.id = s.taskId WHERE t.deletedAt IS NULL ORDER BY s.`current` DESC, s.longest DESC",
    )
    fun observeStreaks(): Flow<List<TaskStreakRow>>

    @Query(
        "SELECT h.id AS id, t.title AS title, h.length AS length, h.startDay AS startDay, h.endDay AS endDay " +
            "FROM streak_history h JOIN tasks t ON t.id = h.taskId ORDER BY h.endDay DESC, h.id DESC LIMIT 50",
    )
    fun observeStreakHistory(): Flow<List<StreakHistoryRow>>

    @Query("SELECT COALESCE(MAX(longest), 0) FROM task_streaks")
    suspend fun longestStreak(): Int

    @Query("SELECT COALESCE(MAX(longest), 0) FROM task_streaks")
    fun observeLongestStreak(): Flow<Int>

    @Query(COUNTS)
    fun observeCounts(): Flow<StateCounts>

    @Query(COUNTS)
    suspend fun counts(): StateCounts

    @Query(DAYS)
    fun observeDays(from: Long, to: Long): Flow<List<DayTotals>>

    @Query(DAYS)
    suspend fun days(from: Long, to: Long): List<DayTotals>

    @Query("SELECT * FROM achievements")
    fun observeAchievements(): Flow<List<UnlockedAchievement>>

    @Query("SELECT * FROM achievements")
    suspend fun achievements(): List<UnlockedAchievement>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun unlock(items: List<UnlockedAchievement>)

    @Query("DELETE FROM achievements")
    suspend fun deleteAchievements()

    @Upsert
    suspend fun saveDay(result: DailyResult)

    @Insert
    suspend fun insertDays(items: List<DailyResult>)

    @Query("SELECT * FROM daily_results ORDER BY epochDay")
    suspend fun dayResults(): List<DailyResult>

    @Query("SELECT * FROM daily_results ORDER BY epochDay")
    fun observeDayResults(): Flow<List<DailyResult>>

    @Query("DELETE FROM daily_results WHERE epochDay = :day")
    suspend fun deleteDay(day: Long)

    @Query("DELETE FROM daily_results")
    suspend fun deleteDays()
}

@Database(
    entities = [
        Task::class, TaskOccurrence::class, PointTransaction::class, TaskStreak::class,
        StreakRecord::class, UserProfile::class, UnlockedAchievement::class, DailyResult::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun occurrences(): OccurrenceDao
    abstract fun scores(): ScoreDao

    companion object {
        const val VERSION = 4
        const val NAME = "tasklock.db"

        /**
         * Destructive fallback is intentionally not enabled: if a migration is ever missing, opening
         * fails and the file is left untouched. When VERSION is raised, add the Migration here.
         */
        fun open(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(FROM_1_TO_2, FROM_2_TO_3, FROM_3_TO_4).build()

        /** The open states of version 1. */
        private const val OPEN = "state IN ('PENDING','ACTIVE','POSTPONED')"

        /** Same table as RewardPolicy at the time of this migration. It must not change with later versions. */
        private fun reward(duration: String) =
            "CASE mode WHEN 'FLEXIBLE' THEN 1 " +
                "WHEN 'MODERATE' THEN CASE WHEN $duration >= 3600000 THEN 5 ELSE 2 END " +
                "ELSE CASE WHEN $duration >= 3600000 THEN 10 ELSE 7 END END"

        /**
         * 1.0.0 to 1.1.0. Only adds columns and one table. Finished records, transactions, balances
         * and streaks keep their values, because points were chosen by hand then and cannot be
         * translated to the new rules. Only tasks that have not finished get the new reward.
         */
        val FROM_1_TO_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderMinutes INTEGER NOT NULL DEFAULT 0")
                for (column in listOf("originalDuration", "breakAllowance", "breakUsed", "breakPlanned", "reminderMinutes")) {
                    db.execSQL("ALTER TABLE occurrences ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
                }
                for (column in listOf("waitingSince", "breakWall", "breakElapsed", "breakBoot", "reminderFor", "upcomingFor")) {
                    db.execSQL("ALTER TABLE occurrences ADD COLUMN $column INTEGER")
                }
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS daily_results (epochDay INTEGER NOT NULL, completed INTEGER NOT NULL, " +
                        "eligible INTEGER NOT NULL, mode TEXT NOT NULL, reached INTEGER NOT NULL, decidedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(epochDay))",
                )
                db.execSQL("UPDATE occurrences SET originalDuration = scheduledEnd - scheduledStart")
                db.execSQL(
                    "UPDATE occurrences SET points = ${reward("originalDuration")}, breakAllowance = CASE mode " +
                        "WHEN 'MODERATE' THEN originalDuration / 5 WHEN 'STRICT' THEN originalDuration / 12 ELSE 0 END WHERE $OPEN",
                )
                db.execSQL("UPDATE tasks SET points = ${reward("((endMinute - startMinute + 1440) % 1440) * 60000")} WHERE deletedAt IS NULL")
            }
        }

        /**
         * 1.1.x to 1.1.2. Only adds a column. Old records stay as they are, missed ones included. A task
         * that was running during the update simply goes on under the new rules.
         */
        val FROM_2_TO_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE occurrences ADD COLUMN overtime INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 1.1.3 to 1.2.1. Only adds columns. Null keeps every existing task on the apps in the settings. */
        val FROM_3_TO_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN customApps TEXT")
                db.execSQL("ALTER TABLE occurrences ADD COLUMN customApps TEXT")
            }
        }
    }
}
