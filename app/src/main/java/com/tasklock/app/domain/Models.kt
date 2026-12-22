package com.tasklock.app.domain

enum class CommitmentMode { FLEXIBLE, MODERATE, STRICT }

enum class OccurrenceState(val isFinal: Boolean) {
    PENDING(false),

    /** Its time has come while the device was locked or off screen. It begins when the user presses Start. */
    AWAITING_START(false),
    ACTIVE(false),
    POSTPONED(false),

    /** Still the current task, past its deadline. Only the user ends it. This is not a miss. */
    OVERDUE(false),

    /** Its whole time passed before it could begin. It never runs and waits for the user's decision. */
    EXPIRED(false),
    COMPLETED(true),
    SKIPPED(true),

    /** Only in history up to version 1.1.1. Nothing becomes missed any more. */
    MISSED(true),
    EMERGENCY_INTERRUPTED(true),

    /** The device was off or Android never delivered the task. No penalty and no streak change. */
    TECHNICAL_FAILURE(true);

    /** States that count towards the completion percentage. */
    val isCounted: Boolean get() = this == COMPLETED || this == SKIPPED || this == MISSED

    /** The one current task. While it is unresolved, no other task can begin. */
    val isCurrent: Boolean get() = this == AWAITING_START || this == ACTIVE || this == POSTPONED || this == OVERDUE
}

/** The only legal moves between occurrence states. Final states never change again. */
object StateMachine {
    private val allowed: Map<OccurrenceState, Set<OccurrenceState>> = mapOf(
        // Every move back to PENDING, and from OVERDUE to ACTIVE, happens only when the clock was moved back.
        OccurrenceState.PENDING to setOf(
            OccurrenceState.ACTIVE, OccurrenceState.AWAITING_START, OccurrenceState.EXPIRED, OccurrenceState.TECHNICAL_FAILURE,
        ),
        OccurrenceState.AWAITING_START to setOf(
            OccurrenceState.ACTIVE, OccurrenceState.EXPIRED, OccurrenceState.EMERGENCY_INTERRUPTED, OccurrenceState.PENDING,
        ),
        OccurrenceState.ACTIVE to setOf(
            OccurrenceState.POSTPONED, OccurrenceState.OVERDUE, OccurrenceState.COMPLETED, OccurrenceState.EMERGENCY_INTERRUPTED,
            OccurrenceState.PENDING,
        ),
        OccurrenceState.POSTPONED to setOf(
            OccurrenceState.ACTIVE, OccurrenceState.OVERDUE, OccurrenceState.COMPLETED, OccurrenceState.PENDING,
        ),
        OccurrenceState.OVERDUE to setOf(
            OccurrenceState.COMPLETED, OccurrenceState.SKIPPED, OccurrenceState.EMERGENCY_INTERRUPTED, OccurrenceState.ACTIVE,
            OccurrenceState.PENDING,
        ),
        OccurrenceState.EXPIRED to setOf(OccurrenceState.COMPLETED, OccurrenceState.SKIPPED, OccurrenceState.PENDING),
    )

    fun canMove(from: OccurrenceState, to: OccurrenceState): Boolean = to in allowed[from].orEmpty()
}

/** What each commitment mode lets the user do. Strict mode offers only completing and Break Period. */
object ModePolicy {
    const val SKIP_COUNTDOWN_SECONDS = 5
    const val DEFAULT_POSTPONE_MINUTES = 5
    const val MAX_POSTPONE_MINUTES = 120

    fun canPostpone(mode: CommitmentMode): Boolean = mode == CommitmentMode.FLEXIBLE

    fun canEverSkip(mode: CommitmentMode): Boolean = mode != CommitmentMode.STRICT

    fun hasEmergency(mode: CommitmentMode): Boolean = mode != CommitmentMode.STRICT

    fun skipDelaySeconds(mode: CommitmentMode): Int =
        if (mode == CommitmentMode.MODERATE) SKIP_COUNTDOWN_SECONDS else 0

    /** Skipping exists only once the scheduled time is over, and never in strict mode. */
    fun canSkip(mode: CommitmentMode, state: OccurrenceState): Boolean =
        canEverSkip(mode) && (state == OccurrenceState.OVERDUE || state == OccurrenceState.EXPIRED)

    fun canSkipNow(mode: CommitmentMode, state: OccurrenceState, waitedMillis: Long): Boolean =
        canSkip(mode, state) && waitedMillis >= skipDelaySeconds(mode) * 1000L
}

enum class FailureReason { DEVICE_OFF, NOT_DELIVERED }

/**
 * For a task that never began although no other task was in the way: TaskLock did not run during its
 * time, so the user was never told. Only facts recorded by the device are used. A task that did begin
 * is never ended by this.
 */
object FailurePolicy {
    fun reason(effectiveEnd: Long, currentBootTime: Long): FailureReason =
        if (currentBootTime >= effectiveEnd) FailureReason.DEVICE_OFF else FailureReason.NOT_DELIVERED
}