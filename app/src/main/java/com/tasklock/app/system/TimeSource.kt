package com.tasklock.app.system

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.tasklock.app.domain.ClockReading
import java.time.Instant
import java.time.ZoneId

/** Every clock value the app uses, so tests can control time, timezone and reboots. */
interface TimeSource {
    fun now(): Long
    fun zone(): ZoneId
    fun bootCount(): Int

    /** Wall clock time of the last boot. */
    fun bootTime(): Long

    /** Milliseconds since boot, sleep included. Changing the date or time does not affect it. */
    fun elapsed(): Long

    fun reading() = ClockReading(now(), elapsed(), bootCount())

    fun today(): Long = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate().toEpochDay()
}

/**
 * Somebody is using the device: the screen is on and it is not locked. Asked only at the moment a task
 * is due, so it costs no battery, and it needs no permission. It cannot know whether a person really
 * looks at a screen that was left on.
 */
class DevicePresence(context: Context) : () -> Boolean {
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    override fun invoke(): Boolean = power.isInteractive && !keyguard.isKeyguardLocked
}

class DeviceTime(private val context: Context) : TimeSource {
    override fun now(): Long = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
    override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    override fun bootTime(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()
    override fun elapsed(): Long = SystemClock.elapsedRealtime()
}
