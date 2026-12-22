package com.tasklock.app.restriction

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import androidx.core.content.edit
import androidx.core.net.toUri
import com.tasklock.app.data.AppList
import com.tasklock.app.data.AppSettings
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.domain.OccurrenceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** A running task that restricts apps. */
data class RestrictionSession(
    val occurrenceId: String,
    val title: String,
    val mode: CommitmentMode,
    val startsAt: Long,
    val endsAt: Long,
    /** End of the running Break Period on the clock since boot, which the user cannot change. */
    val breakUntil: Long? = null,
    /** The task is due but the user has not pressed Start. Restricted apps lead to that button. */
    val awaitingStart: Boolean = false,
    /** Apps chosen for this task. Null means the list in the settings. */
    val apps: Set<String>? = null,
) {
    fun isOnBreak(elapsed: Long): Boolean = breakUntil != null && elapsed < breakUntil
}

/**
 * Current restriction, shared with the accessibility service.
 *
 * Releasing works in memory and on disk first and does not need the database, so the emergency
 * button frees the phone even if saving the result fails.
 */
class RestrictionController(context: Context) {
    private val prefs = context.getSharedPreferences("restriction", Context.MODE_PRIVATE)
    private val mutableSession = MutableStateFlow<RestrictionSession?>(null)
    val session: StateFlow<RestrictionSession?> = mutableSession

    private val mutableAwaiting = MutableStateFlow<String?>(null)

    /** The task that waits for the Start button, whether or not it restricts apps. */
    val awaitingStart: StateFlow<String?> = mutableAwaiting

    val released: Set<String> get() = prefs.getStringSet(KEY_RELEASED, null)?.toSet().orEmpty()

    @Synchronized
    fun release(occurrenceId: String) {
        prefs.edit(commit = true) { putStringSet(KEY_RELEASED, released + occurrenceId) }
        if (mutableSession.value?.occurrenceId == occurrenceId) mutableSession.value = null
        if (mutableAwaiting.value == occurrenceId) mutableAwaiting.value = null
    }

    @Synchronized
    fun update(open: List<TaskOccurrence>) {
        // Strict mode has no emergency release, so an old mark must not weaken it.
        val keep = released.intersect(open.filter { ModePolicy.hasEmergency(it.mode) }.map { it.id }.toSet())
        if (keep != released) prefs.edit { putStringSet(KEY_RELEASED, keep) }
        mutableSession.value = open
            // There is one current task. It stays restricted past its deadline, until the user resolves it.
            .firstOrNull { it.state.isCurrent && it.state != OccurrenceState.POSTPONED && it.restrictApps && it.id !in keep }
            ?.let {
                val breakUntil = it.breakState.anchor?.let { anchor -> anchor.elapsed + it.breakPlanned }
                RestrictionSession(
                    it.id, it.title, it.mode, it.effectiveStart, it.effectiveEnd, breakUntil,
                    it.state == OccurrenceState.AWAITING_START, AppList.decode(it.customApps),
                )
            }
        mutableAwaiting.value = open.firstOrNull { it.state == OccurrenceState.AWAITING_START && it.id !in keep }?.id
    }

    /** Back to normal: nothing is restricted and nothing is remembered. */
    @Synchronized
    fun clear() {
        prefs.edit(commit = true) { clear() }
        mutableSession.value = null
        mutableAwaiting.value = null
    }

    companion object {
        private const val KEY_RELEASED = "released"

        /** Set by the accessibility service while Android keeps it connected. */
        val serviceConnected = MutableStateFlow(false)
    }
}

object BlockPolicy {
    fun shouldBlock(
        packageName: String,
        session: RestrictionSession?,
        settings: AppSettings,
        protectedApps: Set<String>,
        launchableApps: Set<String>,
        now: Long,
        elapsed: Long = 0,
    ): Boolean {
        if (session == null || !isInForce(session, now, elapsed)) return false
        if (packageName in protectedApps) return false
        // A task with its own apps uses them instead of the settings. The settings are never changed.
        session.apps?.let { return packageName in it }
        return if (settings.restrictAllApps) {
            packageName in launchableApps && packageName !in settings.allowedApps
        } else {
            packageName in settings.restrictedApps
        }
    }

    /**
     * The deadline does not end a restriction, only the user does. A late alarm cannot extend a break,
     * nor the wait for the Start button of a task whose time is over.
     */
    fun isInForce(session: RestrictionSession, now: Long, elapsed: Long): Boolean =
        !session.isOnBreak(elapsed) && !(session.awaitingStart && now >= session.endsAt)

    /**
     * App info is recognised by the name of Android's screen. Which app it shows is not known without
     * reading the screen, so the pages of all apps count. The rest of Android's settings stays free.
     */
    fun isAppInfo(packageName: String, className: String?): Boolean =
        packageName == "com.android.settings" && className?.contains("InstalledAppDetails") == true

    /** TaskLock could be force stopped there, so the page stays closed while a task restricts apps. */
    fun closesAppInfo(session: RestrictionSession?, now: Long, elapsed: Long): Boolean =
        session != null && !session.awaitingStart && isInForce(session, now, elapsed)
}

data class InstalledApp(val packageName: String, val label: String)

/** Lists apps that can be restricted and works out which ones must never be. */
class AppCatalog(private val context: Context) {
    private val packages = context.packageManager

    /**
     * Phone, messages, emergency, settings, home screen, keyboards, alarm clock and the parts of
     * Android that are needed to get back to normal use.
     */
    fun protectedApps(): Set<String> = buildSet {
        addAll(ALWAYS_PROTECTED)
        add(context.packageName)
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add)
        Telephony.Sms.getDefaultSmsPackage(context)?.let(::add)
        addAll(handlers(Intent(Intent.ACTION_DIAL, "tel:".toUri())))
        addAll(handlers(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)))
        addAll(handlers(Intent(Settings.ACTION_SETTINGS)))
        addAll(handlers(Intent(AlarmClock.ACTION_SET_ALARM)))
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { add(it.packageName) }
    }

    fun launchablePackages(): Set<String> = handlers(launcherIntent()).toSet()

    suspend fun eligibleApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val skip = protectedApps()
        packages.queryIntentActivities(launcherIntent(), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName !in skip }
            .map { InstalledApp(it.activityInfo.packageName, it.activityInfo.applicationInfo.loadLabel(packages).toString()) }
            .sortedBy { it.label.lowercase() }
    }

    fun label(packageName: String): String = runCatching {
        packages.getApplicationInfo(packageName, 0).loadLabel(packages).toString()
    }.getOrDefault(packageName)

    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private fun handlers(intent: Intent): List<String> =
        packages.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }

    private companion object {
        val ALWAYS_PROTECTED = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.incallui",
            "com.samsung.android.incallui",
            "com.samsung.android.app.telephonyui",
            "com.android.contacts",
            "com.google.android.contacts",
            "com.samsung.android.app.contacts",
            "com.android.emergency",
            "com.google.android.apps.safetyhub",
            "com.sec.android.app.safetyassurance",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.miui.securitycenter",
        )
    }
}
