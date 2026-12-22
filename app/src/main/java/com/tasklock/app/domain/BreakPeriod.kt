package com.tasklock.app.domain

object BreakPolicy {
    /** Total time of Break Period for one task, from its original duration only. */
    fun allowance(mode: CommitmentMode, originalDurationMs: Long): Long = when (mode) {
        CommitmentMode.FLEXIBLE -> 0
        // 20 percent
        CommitmentMode.MODERATE -> originalDurationMs / 5
        // 5 minutes for every full hour, so nothing under one hour
        CommitmentMode.STRICT -> originalDurationMs / HOUR_MS * STRICT_PER_HOUR_MS
    }

    private const val HOUR_MS = 60 * 60_000L
    private const val STRICT_PER_HOUR_MS = 5 * 60_000L

    /** Less than this cannot be used for anything, so it counts as nothing left. */
    const val MIN_SESSION_MS = 1_000L
}

/** One reading of the device's clocks. [elapsed] counts since boot and cannot be changed by the user. */
data class ClockReading(val wall: Long, val elapsed: Long, val boot: Int)

/**
 * Time used and left for Break Period. [planned] is what is left of the running session, counted from
 * [anchor]. Without an anchor no session is running.
 */
data class BreakState(val allowance: Long, val used: Long = 0, val planned: Long = 0, val anchor: ClockReading? = null) {
    val isRunning: Boolean get() = anchor != null
    val left: Long get() = (allowance - used).coerceAtLeast(0)

    /**
     * Moves the time used since [anchor] into [used] and starts counting again from [now]. Within one
     * boot only the clock since boot is trusted, so changing the date gives no extra time. After a
     * restart the wall clock is needed, but never for less than the phone has already been on, and a
     * clock that runs backwards uses up the whole session.
     */
    fun settle(now: ClockReading): BreakState {
        val from = anchor ?: return this
        val passed = when {
            from.boot == now.boot -> now.elapsed - from.elapsed
            now.wall < from.wall -> planned
            else -> maxOf(now.wall - from.wall, now.elapsed)
        }.coerceIn(0, planned)
        val rest = planned - passed
        return copy(used = used + passed, planned = rest, anchor = if (rest > 0) now else null)
    }

    /** Null when a session is already running or nothing is left. */
    fun start(length: Long, now: ClockReading): BreakState? {
        val session = minOf(length, left)
        return if (isRunning || session < BreakPolicy.MIN_SESSION_MS) null else copy(planned = session, anchor = now)
    }

    fun stop(now: ClockReading): BreakState = settle(now).copy(planned = 0, anchor = null)
}