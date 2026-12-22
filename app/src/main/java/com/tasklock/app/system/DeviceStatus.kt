package com.tasklock.app.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import com.tasklock.app.data.AppSettings
import com.tasklock.app.data.DeviceState
import com.tasklock.app.restriction.NotificationPolicy
import com.tasklock.app.restriction.RestrictionController

/** Reasons a task notification may not be seen, heard or felt. */
enum class NotificationIssue { BLOCKED, CHANNEL_BLOCKED, DO_NOT_DISTURB, SOUND_OFF_IN_SYSTEM, RINGER_SILENT, VOLUME_ZERO }

data class DeviceStatus(
    val notificationsAllowed: Boolean = false,
    val exactAlarms: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val accessibilityRunning: Boolean = false,
    val accessibilityConsent: Boolean = false,
    val windowConsent: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    /** Optional: lets TaskLock hide notifications of restricted apps during a task. */
    val notificationAccess: Boolean = false,
    val notificationIssues: List<NotificationIssue> = emptyList(),
) {
    /** True only when blocking really works right now, not merely when it was requested. */
    val canRestrict: Boolean get() = accessibilityConsent && accessibilityEnabled && accessibilityRunning

    /** Restricted apps are also covered while they are only visible, in a pop-up or in half of the screen. */
    val coversPopups: Boolean get() = canRestrict && windowConsent
    val allRequiredGranted: Boolean get() = notificationsAllowed && exactAlarms && coversPopups
}

/** Values read from Android that decide whether a notification reaches the user. */
data class NotificationFacts(
    val allowed: Boolean,
    val channelImportance: Int?,
    val channelHasSound: Boolean,
    val interruptionFilter: Int,
    val ringerMode: Int,
    val notificationVolume: Int,
)

object NotificationHealth {
    fun issues(facts: NotificationFacts, soundOn: Boolean): List<NotificationIssue> = buildList {
        if (!facts.allowed) {
            add(NotificationIssue.BLOCKED)
            return@buildList
        }
        if (facts.channelImportance == NotificationManager.IMPORTANCE_NONE) {
            add(NotificationIssue.CHANNEL_BLOCKED)
            return@buildList
        }
        if (facts.interruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            facts.interruptionFilter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        ) {
            add(NotificationIssue.DO_NOT_DISTURB)
        }
        if (!soundOn) return@buildList
        val quietChannel = facts.channelImportance != null && facts.channelImportance < NotificationManager.IMPORTANCE_DEFAULT
        when {
            quietChannel || !facts.channelHasSound -> add(NotificationIssue.SOUND_OFF_IN_SYSTEM)
            facts.ringerMode != AudioManager.RINGER_MODE_NORMAL -> add(NotificationIssue.RINGER_SILENT)
            facts.notificationVolume == 0 -> add(NotificationIssue.VOLUME_ZERO)
        }
    }
}

/** Always asks Android for the current state. Nothing is assumed or remembered. */
class DeviceStatusReader(private val context: Context, private val scheduler: AlarmScheduler) {
    fun read(settings: AppSettings, device: DeviceState): DeviceStatus = DeviceStatus(
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        exactAlarms = scheduler.canBeExact(),
        accessibilityEnabled = isAccessibilityEnabled(),
        accessibilityRunning = RestrictionController.serviceConnected.value,
        accessibilityConsent = device.accessibilityConsent,
        windowConsent = device.windowConsent,
        batteryUnrestricted = context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName),
        notificationAccess = NotificationPolicy.hasAccess(context),
        notificationIssues = NotificationHealth.issues(notificationFacts(settings), settings.soundOn),
    )

    /**
     * Whether the user switched the service on. AccessibilityManager lists only services Android
     * runs, so it reports false right when the user most needs to hear "switched on, not running":
     * after an app update some phones leave the service off until a restart.
     */
    private fun isAccessibilityEnabled(): Boolean {
        val switchedOn = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')
            ?.mapNotNull(ComponentName::unflattenFromString)
            ?.any { it.packageName == context.packageName } == true
        return switchedOn || context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }
    }

    private fun notificationFacts(settings: AppSettings): NotificationFacts {
        val manager = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val channel = manager.getNotificationChannel(Notifier.taskChannelId(settings.soundOn, settings.vibrationOn))
        return NotificationFacts(
            allowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            channelImportance = channel?.importance,
            channelHasSound = channel == null || channel.sound != null,
            interruptionFilter = manager.currentInterruptionFilter,
            ringerMode = audio.ringerMode,
            notificationVolume = audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION),
        )
    }
}
