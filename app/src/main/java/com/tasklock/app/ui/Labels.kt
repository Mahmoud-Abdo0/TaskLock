package com.tasklock.app.ui

import androidx.annotation.StringRes
import com.tasklock.app.R
import com.tasklock.app.data.AccountResult
import com.tasklock.app.data.DraftError
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.domain.Achievement
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.DisciplineLevel
import com.tasklock.app.domain.FailureReason
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.TransactionType
import com.tasklock.app.domain.WeeklyChallenge
import com.tasklock.app.system.NotificationIssue

// Translated names for every value shown to the user. The compiler checks that none is missing.

@get:StringRes
val CommitmentMode.label: Int
    get() = when (this) {
        CommitmentMode.FLEXIBLE -> R.string.mode_flexible
        CommitmentMode.MODERATE -> R.string.mode_moderate
        CommitmentMode.STRICT -> R.string.mode_strict
    }

@get:StringRes
val CommitmentMode.explanation: Int
    get() = when (this) {
        CommitmentMode.FLEXIBLE -> R.string.mode_flexible_body
        CommitmentMode.MODERATE -> R.string.mode_moderate_body
        CommitmentMode.STRICT -> R.string.mode_strict_body
    }

@get:StringRes
val OccurrenceState.label: Int
    get() = when (this) {
        OccurrenceState.PENDING -> R.string.state_pending
        OccurrenceState.AWAITING_START -> R.string.state_awaiting
        OccurrenceState.ACTIVE -> R.string.state_active
        OccurrenceState.OVERDUE -> R.string.state_overdue
        OccurrenceState.EXPIRED -> R.string.state_expired
        OccurrenceState.POSTPONED -> R.string.state_postponed
        OccurrenceState.COMPLETED -> R.string.state_completed
        OccurrenceState.SKIPPED -> R.string.state_skipped
        OccurrenceState.MISSED -> R.string.state_missed
        OccurrenceState.EMERGENCY_INTERRUPTED -> R.string.state_emergency
        OccurrenceState.TECHNICAL_FAILURE -> R.string.state_technical
    }

@get:StringRes
val FailureReason.label: Int
    get() = when (this) {
        FailureReason.DEVICE_OFF -> R.string.failure_device_off
        FailureReason.NOT_DELIVERED -> R.string.failure_not_delivered
    }

@get:StringRes
val DisciplineLevel.label: Int
    get() = when (this) {
        DisciplineLevel.BEGINNER -> R.string.level_beginner
        DisciplineLevel.CONSISTENT -> R.string.level_consistent
        DisciplineLevel.DISCIPLINED -> R.string.level_disciplined
        DisciplineLevel.ADVANCED -> R.string.level_advanced
        DisciplineLevel.ELITE -> R.string.level_elite
        DisciplineLevel.GARDENER -> R.string.level_gardener
    }

@get:StringRes
val GardenStage.label: Int
    get() = when (this) {
        GardenStage.SEEDLING -> R.string.garden_seedling
        GardenStage.YOUNG_PLANT -> R.string.garden_young_plant
        GardenStage.STURDY_PLANT -> R.string.garden_sturdy_plant
        GardenStage.YOUNG_TREE -> R.string.garden_young_tree
        GardenStage.LARGE_TREE -> R.string.garden_large_tree
        GardenStage.GARDEN -> R.string.garden_garden
    }

@get:StringRes
val Achievement.label: Int
    get() = when (this) {
        Achievement.FIRST_TASK -> R.string.ach_first_task
        Achievement.TEN_TASKS -> R.string.ach_ten_tasks
        Achievement.FIFTY_TASKS -> R.string.ach_fifty_tasks
        Achievement.HUNDRED_TASKS -> R.string.ach_hundred_tasks
        Achievement.STREAK_3 -> R.string.ach_streak_3
        Achievement.STREAK_7 -> R.string.ach_streak_7
        Achievement.STREAK_30 -> R.string.ach_streak_30
        Achievement.PERFECT_DAY -> R.string.ach_perfect_day
        Achievement.PERFECT_WEEK -> R.string.ach_perfect_week
        Achievement.STRICT_10 -> R.string.ach_strict_10
        Achievement.POINTS_500 -> R.string.ach_points_500
    }

@get:StringRes
val Achievement.explanation: Int
    get() = when (this) {
        Achievement.FIRST_TASK -> R.string.ach_first_task_body
        Achievement.TEN_TASKS -> R.string.ach_ten_tasks_body
        Achievement.FIFTY_TASKS -> R.string.ach_fifty_tasks_body
        Achievement.HUNDRED_TASKS -> R.string.ach_hundred_tasks_body
        Achievement.STREAK_3 -> R.string.ach_streak_3_body
        Achievement.STREAK_7 -> R.string.ach_streak_7_body
        Achievement.STREAK_30 -> R.string.ach_streak_30_body
        Achievement.PERFECT_DAY -> R.string.ach_perfect_day_body
        Achievement.PERFECT_WEEK -> R.string.ach_perfect_week_body
        Achievement.STRICT_10 -> R.string.ach_strict_10_body
        Achievement.POINTS_500 -> R.string.ach_points_500_body
    }

@get:StringRes
val WeeklyChallenge.label: Int
    get() = when (this) {
        WeeklyChallenge.TEN_THIS_WEEK -> R.string.challenge_ten
        WeeklyChallenge.THREE_PERFECT_DAYS -> R.string.challenge_perfect_days
        WeeklyChallenge.FIVE_WITHOUT_SLIP -> R.string.challenge_no_slip
    }

@get:StringRes
val TransactionType.label: Int
    get() = when (this) {
        TransactionType.TASK_COMPLETED -> R.string.state_completed
        TransactionType.TASK_SKIPPED -> R.string.state_skipped
        TransactionType.TASK_MISSED -> R.string.state_missed
    }

@get:StringRes
val ThemeChoice.label: Int
    get() = when (this) {
        ThemeChoice.SYSTEM -> R.string.theme_system
        ThemeChoice.LIGHT -> R.string.theme_light
        ThemeChoice.DARK -> R.string.theme_dark
    }

@get:StringRes
val DraftError.label: Int
    get() = when (this) {
        DraftError.TITLE_EMPTY -> R.string.error_title_empty
        DraftError.TITLE_TOO_LONG -> R.string.error_title_long
        DraftError.SAME_TIMES -> R.string.error_same_times
        DraftError.NO_DAY -> R.string.error_no_day
        DraftError.IN_THE_PAST -> R.string.error_past
        DraftError.NO_APPS -> R.string.error_no_apps
    }

@get:StringRes
val NotificationIssue.label: Int
    get() = when (this) {
        NotificationIssue.BLOCKED -> R.string.issue_blocked
        NotificationIssue.CHANNEL_BLOCKED -> R.string.issue_channel_blocked
        NotificationIssue.DO_NOT_DISTURB -> R.string.issue_dnd
        NotificationIssue.SOUND_OFF_IN_SYSTEM -> R.string.issue_sound_off
        NotificationIssue.RINGER_SILENT -> R.string.issue_ringer
        NotificationIssue.VOLUME_ZERO -> R.string.issue_volume
    }

@get:StringRes
val AccountResult.label: Int
    get() = when (this) {
        AccountResult.OK -> R.string.account_saved
        AccountResult.BAD_USERNAME -> R.string.account_bad_username
        AccountResult.WEAK_PASSWORD -> R.string.account_weak_password
        AccountResult.WRONG_PASSWORD -> R.string.account_wrong_password
        AccountResult.NO_ACCOUNT -> R.string.account_none
        AccountResult.ALREADY_EXISTS -> R.string.account_exists
    }
