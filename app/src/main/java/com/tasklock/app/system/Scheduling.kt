package com.tasklock.app.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tasklock.app.TaskLockApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit

/**
 * Keeps exactly one alarm, set for the next moment something changes. A new alarm replaces the old
 * one, so duplicates are impossible, and a stale alarm only causes a harmless extra check.
 */
class AlarmScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun canBeExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    fun schedule(at: Long?) {
        if (at == null) {
            alarms.cancel(pendingIntent())
            return
        }
        if (canBeExact()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent())
                return
            } catch (e: SecurityException) {
                // The permission can be revoked between the check and the call.
                Log.w(TAG, "Exact alarms were revoked, using an inexact alarm", e)
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent())
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE, Intent(context, AlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        const val REQUEST_CODE = 100
    }
}

private const val TAG = "TaskLock"

/** Receivers must finish within about 10 seconds, so a stuck sync is cancelled before that. */
private const val RECEIVER_TIMEOUT_MS = 8_000L

private fun BroadcastReceiver.syncInBackground(context: Context, afterRestart: Boolean) {
    val app = context.applicationContext as? TaskLockApp ?: return
    val result = goAsync()
    app.container.scope.launch {
        try {
            withTimeout(RECEIVER_TIMEOUT_MS) { app.container.coordinator.sync(afterRestart) }
        } catch (e: CancellationException) {
            Log.w(TAG, "Sync took too long in a receiver", e)
        } finally {
            result.finish()
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = syncInBackground(context, afterRestart = false)
}

/** Rebuilds the alarm after a restart, an app update, or a change of clock, timezone or permission. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> syncInBackground(context, afterRestart = true)
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> syncInBackground(context, afterRestart = false)
        }
    }
}

/** Safety net for phones that drop alarms. It has no exact timing and is never relied on for it. */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TaskLockApp ?: return Result.success()
        app.container.coordinator.sync()
        return Result.success()
    }

    companion object {
        private const val NAME = "maintenance"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
