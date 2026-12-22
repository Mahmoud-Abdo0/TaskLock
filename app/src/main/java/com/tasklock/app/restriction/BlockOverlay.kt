package com.tasklock.app.restriction

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.tasklock.app.AppContainer
import com.tasklock.app.R
import com.tasklock.app.system.AppLocale
import com.tasklock.app.ui.TaskLockTheme
import com.tasklock.app.ui.rememberNow

/**
 * The block screen as a window of the accessibility service. It belongs to no task, so Android and
 * Samsung offer no way to minimise, resize, split or float it, and it is not in Recents. It needs no
 * permission besides the service itself.
 *
 * It never takes the focus. The service therefore keeps hearing which app is really in front and can
 * take the overlay away for calls, notifications and the power menu. Status bar and navigation stay
 * free at all times.
 */
class BlockOverlay(
    private val service: AccessibilityService,
    private val container: AppContainer,
    private val onOpenTask: () -> Unit,
    private val onHome: () -> Unit,
    private val onEmergency: (String) -> Unit,
    private val onStart: (String) -> Unit,
) {
    private val manager = service.getSystemService(WindowManager::class.java)
    private var screen: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val patches = mutableListOf<View>()

    val isShown: Boolean get() = screen != null

    /** False when Android refuses the window. */
    fun show(packageName: String): Boolean {
        if (screen != null) return true
        val label = container.apps.label(packageName)
        val lifecycle = OverlayOwner()
        val view = ComposeView(AppLocale.wrap(service))
        view.setViewTreeLifecycleOwner(lifecycle)
        view.setViewTreeSavedStateRegistryOwner(lifecycle)
        view.setContent {
            val settings = container.settings.settings.collectAsStateWithLifecycle(null).value
            val session by container.restriction.session.collectAsStateWithLifecycle()
            val now by rememberNow()
            // Opaque from the first frame, before the settings are read.
            TaskLockTheme(settings?.theme ?: com.tasklock.app.data.ThemeChoice.SYSTEM) {
                Surface(Modifier.fillMaxSize()) {
                    session?.let { current ->
                        BlockContent(
                            current, label, now, onOpenTask, onHome,
                            onEmergency = { onEmergency(current.occurrenceId) }, onStart = { onStart(current.occurrenceId) },
                        )
                    }
                }
            }
        }
        return try {
            manager.addView(view, screenParams())
            screen = view
            owner = lifecycle.also { it.start() }
            true
        } catch (e: RuntimeException) {
            Log.w("TaskLock", "The overlay could not be shown", e)
            false
        }
    }

    /** After the phone was turned. */
    fun resize() {
        screen?.let { manager.updateViewLayout(it, screenParams()) }
    }

    /** Everything between the status bar and the navigation buttons. */
    private fun screenParams(): WindowManager.LayoutParams {
        val full = WindowManager.LayoutParams.MATCH_PARENT
        // Before Android 11 the system itself keeps this window out of the bars.
        if (Build.VERSION.SDK_INT < 30) return params(full, full)
        val metrics = manager.maximumWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        val screen = metrics.bounds
        return placed(Rect(screen.left + bars.left, screen.top + bars.top, screen.right - bars.right, screen.bottom - bars.bottom))
    }

    fun hide() {
        screen?.let(::remove)
        owner?.stop()
        screen = null
        owner = null
    }

    /** Covers restricted windows that stay visible next to another app, such as a pop-up. */
    fun patch(areas: List<Rect>) {
        while (patches.size > areas.size) remove(patches.removeAt(patches.lastIndex))
        areas.forEachIndexed { index, area ->
            val params = placed(area)
            try {
                if (index < patches.size) {
                    manager.updateViewLayout(patches[index], params)
                } else {
                    manager.addView(patchView().also { patches += it }, params)
                }
            } catch (e: RuntimeException) {
                Log.w("TaskLock", "A window could not be covered", e)
            }
        }
    }

    private fun patchView(): View {
        val context = AppLocale.wrap(service)
        return FrameLayout(context).apply {
            setBackgroundColor(PATCH_COLOR)
            // Touches end here and never reach the app below.
            isClickable = true
            addView(
                TextView(context).apply {
                    setText(R.string.block_patch)
                    setTextColor(android.graphics.Color.WHITE)
                    gravity = Gravity.CENTER
                    textSize = 16f
                },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
        }
    }

    @SuppressLint("RtlHardcoded") // Window bounds are absolute, also in right-to-left languages.
    private fun placed(area: Rect) = params(area.width(), area.height()).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = area.left
        y = area.top
        flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private fun params(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE,
    ).apply { title = "TaskLockBlock" }

    private fun remove(view: View) {
        try {
            manager.removeViewImmediate(view)
        } catch (e: IllegalArgumentException) {
            Log.w("TaskLock", "The overlay was already gone", e)
        }
    }

    private companion object {
        const val PATCH_COLOR = 0xFF11150F.toInt()
    }
}

/** What Compose needs when it is not inside an activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this).apply { performRestore(null) }
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    fun start() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}