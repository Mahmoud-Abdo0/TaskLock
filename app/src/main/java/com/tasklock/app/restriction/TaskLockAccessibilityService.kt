package com.tasklock.app.restriction

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.tasklock.app.R
import com.tasklock.app.TaskLockApp
import com.tasklock.app.data.AppSettings
import com.tasklock.app.system.AppLocale
import com.tasklock.app.system.DevicePresence
import com.tasklock.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Learns which app comes to the front and, during a task, covers a restricted app.
 *
 * Covering has two layers. [BlockOverlay] is drawn at once and cannot be minimised or resized.
 * [BlockActivity] opens below it, which stops the restricted app and ends split screen. The overlay
 * stays, because Samsung keeps a pop-up above every normal screen. It makes way only for system
 * panels such as notifications or the power menu, while [BlockActivity] still covers the app.
 *
 * With the user's separate consent the service also sees the list of visible windows and covers
 * restricted apps that stay visible in a pop-up or in half of the screen without being in front.
 * Only app names and window positions are used, only in memory. Text on the screen is never read.
 */
class TaskLockAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container by lazy { (application as TaskLockApp).container }
    private val overlay by lazy {
        BlockOverlay(
            this, container,
            onOpenTask = { leaveTo(BlockActivity.openTaskIntent(this), packageName) },
            onHome = { leaveTo(BlockActivity.homeIntent(), null) },
            // The application scope outlives the overlay, which closes at once.
            onEmergency = { id -> container.scope.launch { container.coordinator.emergency(id) } },
            onStart = { id -> container.scope.launch { container.coordinator.start(id) } },
        )
    }
    private var settings: AppSettings? = null
    private var hasConsent = false
    private var seesWindows = false

    /** The app that last took the focus. TaskLock's own block screens never count. */
    private var foreground: String? = null
    private var lastBlocked: String? = null

    /** The last window came from Android itself: notifications, quick settings or the power menu. */
    private var systemPanel = false

    /** Android's App info page is open. A dialog on top of it does not change that. */
    private var appInfoOpen = false
    private var watcher: Job? = null
    private var windowCheck: Job? = null

    // Looked up once per session. Querying the package manager for every event would be slow.
    private var protectedApps: Set<String> = emptySet()
    private var launchableApps: Set<String> = emptySet()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // The overlay lies above the lock screen, so it must be gone before that is needed.
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                uncover()
            } else {
                enforce()
                askToStart()
            }
        }
    }

    override fun onServiceConnected() {
        RestrictionController.serviceConnected.value = true
        refreshApps()
        val screenEvents = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screenEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            container.settings.settings.collect {
                settings = it
                enforce()
            }
        }
        scope.launch {
            container.settings.device.collect {
                hasConsent = it.accessibilityConsent
                observeWindows(it.accessibilityConsent && it.windowConsent)
                enforce()
            }
        }
        scope.launch {
            BlockActivity.inFront.collect { inFront ->
                if (inFront) {
                    systemPanel = false
                    enforce()
                } else {
                    makeWayForPanel()
                }
            }
        }
        scope.launch {
            container.restriction.session.collectLatest { session ->
                if (session != null) refreshApps()
                // The user may already be inside a restricted app when the task begins.
                enforce()
                checkWindows()
                val breakUntil = session?.breakUntil ?: return@collectLatest
                // Restrictions come back on time even when the alarm is late.
                delay((breakUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                enforce()
                container.coordinator.requestSync()
            }
        }
        scope.launch {
            // Usually empty while the device is in use. It is not when the user came back a moment too early.
            container.restriction.awaitingStart.collect { if (it != null && DevicePresence(this@TaskLockAccessibilityService)()) askToStart() }
        }
        container.coordinator.requestSync()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!hasConsent) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            checkWindows()
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.packageName?.toString() ?: return
        // Keyboards and the notification shade open on top of an app without replacing it.
        if (name == SYSTEM_UI) {
            systemPanel = true
            makeWayForPanel()
            return
        }
        if (name in protectedApps && event.className?.contains("SoftInputWindow") == true) return
        if (name != packageName) systemPanel = false
        val className = event.className?.toString()
        if (BlockPolicy.isAppInfo(name, className)) {
            appInfoOpen = true
        } else if (className?.endsWith("Dialog") != true) {
            appInfoOpen = false
        }
        // Overlays and dialogs of TaskLock say nothing about the app below them. Its block screen
        // coming back, for example after a call, means the app it stands for is in front again.
        foreground = when {
            name != packageName || event.className == MainActivity::class.java.name -> name
            event.className == BlockActivity::class.java.name -> lastBlocked ?: return
            else -> return
        }
        // Catches up when Android delivered the alarm late.
        container.coordinator.syncIfDue()
        enforce()
        checkWindows()
    }

    private fun refreshApps() {
        protectedApps = container.apps.protectedApps()
        launchableApps = container.apps.launchablePackages()
    }

    private fun isBlocked(name: String): Boolean {
        val current = settings ?: return false
        return hasConsent && BlockPolicy.shouldBlock(
            name, container.restriction.session.value, current, protectedApps, launchableApps,
            System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        )
    }

    /** Phone calls and the lock screen always win. */
    private fun mustStayFree(): Boolean = isPhoneCall() || getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun enforce() {
        closeAppInfo()
        val name = foreground
        if (name == null || !isBlocked(name) || mustStayFree()) {
            uncover()
            return
        }
        lastBlocked = name
        val covered = cover(name)
        overlay.patch(emptyList())
        openBlockActivity(name)
        if (watcher?.isActive == true) return
        watcher = scope.launch {
            delay(FALLBACK_DELAY_MS)
            // Some phones refuse both screens. Leaving the app is the next best thing.
            if (!covered && !BlockActivity.isVisible) performGlobalAction(GLOBAL_ACTION_HOME)
            // A call can begin, the phone can lock and the task can end without any window event.
            while (isActive) {
                val blocked = foreground?.let(::isBlocked) == true
                if (!blocked) {
                    uncover()
                } else if (mustStayFree()) {
                    overlay.hide()
                } else {
                    foreground?.let(::cover)
                }
                delay(WATCH_MS)
            }
        }
    }

    /** The user is back and a task came due in the meantime: TaskLock opens with its Start button. */
    private fun askToStart() {
        if (!hasConsent || container.restriction.awaitingStart.value == null || mustStayFree()) return
        startActivity(BlockActivity.openTaskIntent(this))
    }

    private fun closeAppInfo() {
        if (!appInfoOpen || !hasConsent || mustStayFree()) return
        val session = container.restriction.session.value
        if (!BlockPolicy.closesAppInfo(session, System.currentTimeMillis(), SystemClock.elapsedRealtime())) return
        appInfoOpen = false
        performGlobalAction(GLOBAL_ACTION_HOME)
        Toast.makeText(this, AppLocale.wrap(this).getString(R.string.app_info_closed), Toast.LENGTH_LONG).show()
    }

    private fun cover(name: String): Boolean = makeWayForPanel() || overlay.show(name)

    /**
     * True while a panel has the focus and the full block screen is right below it, so nothing is
     * exposed. Never opens anything: this also runs while the user is on the way to the home screen.
     */
    private fun makeWayForPanel(): Boolean {
        val makesWay = systemPanel && BlockActivity.isVisible && !BlockActivity.inFront.value
        if (makesWay) overlay.hide()
        return makesWay
    }

    private fun openBlockActivity(name: String) {
        // Opening it again below an open panel would close the panel.
        if (BlockActivity.inFront.value || (systemPanel && BlockActivity.isVisible)) return
        try {
            startActivity(BlockActivity.intent(this, name))
        } catch (e: RuntimeException) {
            Log.w("TaskLock", "The block screen could not be opened", e)
        }
    }

    private fun uncover() {
        overlay.hide()
        overlay.patch(emptyList())
        watcher?.cancel()
        watcher = null
    }

    /** The overlay goes away when the other app reports that it is in front, so nothing shows in between. */
    private fun leaveTo(intent: Intent, name: String?) {
        startActivity(intent)
        scope.launch {
            delay(LEAVE_MS)
            // The other app was in front already and sent no event.
            if (overlay.isShown) {
                foreground = name
                enforce()
                checkWindows()
            }
        }
    }

    // region Visible windows

    private fun observeWindows(on: Boolean) {
        seesWindows = on
        val info = serviceInfo ?: return
        val events = AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val flag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.eventTypes = if (on) info.eventTypes or events else info.eventTypes and events.inv()
        info.flags = if (on) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
        // The service may have started while a restricted app was already open, which sends no event.
        checkWindows()
    }

    /** Waits a moment, because windows still overlap while Android animates a change. */
    private fun checkWindows() {
        if (!seesWindows || container.restriction.session.value == null) return
        if (windowCheck?.isActive == true) return
        windowCheck = scope.launch {
            delay(WINDOW_SETTLE_MS)
            coverVisibleWindows()
        }
    }

    private fun coverVisibleWindows() {
        val free = mustStayFree()
        val focused = windows.firstOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.root?.packageName?.toString()
        if (focused != null && focused != foreground && isBlocked(focused)) {
            foreground = focused
            systemPanel = false
            enforce()
        }
        val metrics = resources.displayMetrics
        val areas = if (overlay.isShown || free) {
            emptyList()
        } else {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { window ->
                val name = window.root?.packageName?.toString() ?: return@mapNotNull null
                if (!isBlocked(name)) return@mapNotNull null
                val area = Rect().also(window::getBoundsInScreen)
                val wide = area.width() >= metrics.widthPixels * FULL
                val tall = area.height() >= metrics.heightPixels * FULL
                when {
                    // A whole-screen app is handled when it takes the focus. Seen here it is just closing.
                    wide && tall -> null
                    // The bar of a pop-up stays free, so the user can close it.
                    !wide && !tall && !window.isInPictureInPictureMode ->
                        area.apply { top = minOf(bottom, top + (POPUP_BAR_DP * metrics.density).toInt()) }
                    else -> area
                }
            }.filter { it.width() > 0 && it.height() > 0 }
        }
        overlay.patch(areas)
    }

    // endregion

    /** Extra protection for phones whose call screen is in a package TaskLock does not know. */
    private fun isPhoneCall(): Boolean = when (getSystemService(AudioManager::class.java).mode) {
        AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL -> true
        else -> false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.resize()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        RestrictionController.serviceConnected.value = false
        uncover()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        RestrictionController.serviceConnected.value = false
        uncover()
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
        const val FALLBACK_DELAY_MS = 1_200L
        const val WATCH_MS = 500L
        const val LEAVE_MS = 700L
        const val WINDOW_SETTLE_MS = 250L
        const val POPUP_BAR_DP = 40
        const val FULL = 0.95f
    }
}