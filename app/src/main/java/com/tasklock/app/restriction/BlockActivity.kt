package com.tasklock.app.restriction

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tasklock.app.R
import com.tasklock.app.ui.appBackground
import com.tasklock.app.ui.PillShape
import com.tasklock.app.ui.Accent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import com.tasklock.app.TaskLockApp
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.system.AppLocale
import com.tasklock.app.system.Formats

import com.tasklock.app.ui.MainActivity
import com.tasklock.app.ui.TaskLockTheme
import com.tasklock.app.ui.rememberNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Takes the place of a restricted app, which stops it and ends split screen. Some phones can turn any
 * screen into a pop-up. This one closes itself then, and [BlockOverlay] covers the app until a new
 * full one is in front. It closes by itself as soon as the restriction ends.
 */
class BlockActivity : ComponentActivity() {
    private val container by lazy { (application as TaskLockApp).container }
    private val blockedApp = MutableStateFlow("")

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        readIntent(intent)
        setContent {
            val settings = container.settings.settings.collectAsStateWithLifecycle(null).value ?: return@setContent
            val session by container.restriction.session.collectAsStateWithLifecycle()
            val app by blockedApp.collectAsStateWithLifecycle()
            val now by rememberNow()
            val current = session
            val over = current == null || !BlockPolicy.isInForce(current, now, SystemClock.elapsedRealtime())
            LaunchedEffect(over) {
                if (over) {
                    container.coordinator.requestSync()
                    finish()
                }
            }
            TaskLockTheme(settings.theme) {
                Surface(Modifier.fillMaxSize()) {
                    if (current != null) {
                        BlockContent(
                            session = current, appName = app, now = now,
                            onOpenTask = {
                                startActivity(openTaskIntent(this))
                                finish()
                            },
                            onHome = ::goHome,
                            onEmergency = {
                                // The application scope outlives this screen, which closes at once.
                                container.scope.launch { container.coordinator.emergency(current.occurrenceId) }
                            },
                            onStart = { container.scope.launch { container.coordinator.start(current.occurrenceId) } },
                        )
                    }
                }
            }
            BackHandler { goHome() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isVisible = !isInMultiWindowMode
        leaveMultiWindow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        inFront.value = hasFocus && isVisible
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        leaveMultiWindow()
    }

    /** A block screen in a small window blocks nothing, so it closes and the service opens a full one. */
    private fun leaveMultiWindow() {
        if (!isInMultiWindowMode) return
        isVisible = false
        inFront.value = false
        finishAndRemoveTask()
    }

    override fun onPause() {
        isVisible = false
        inFront.value = false
        super.onPause()
    }

    private fun readIntent(intent: Intent) {
        blockedApp.value = intent.getStringExtra(EXTRA_PACKAGE)?.let(container.apps::label).orEmpty()
    }

    private fun goHome() {
        startActivity(homeIntent())
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "package"

        /** Full screen and not replaced by another app. The notification shade may lie on top. */
        @Volatile
        var isVisible = false
            private set

        /** Full screen with the focus, so nothing at all lies on top. */
        val inFront = MutableStateFlow(false)

        fun homeIntent(): Intent =
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun openTaskIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun intent(context: Context, packageName: String): Intent = Intent(context, BlockActivity::class.java)
            .putExtra(EXTRA_PACKAGE, packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}

@Composable
fun BlockContent(
    session: RestrictionSession,
    appName: String,
    now: Long,
    onOpenTask: () -> Unit,
    onHome: () -> Unit,
    onEmergency: () -> Unit,
    onStart: () -> Unit,
) {
    val overdue = now >= session.endsAt
    var asking by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(appBackground()).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // The lock is the one large element: a disc with a soft glow behind it.
            Box(
                Modifier.size(132.dp).background(
                    Brush.radialGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), Color.Transparent)), CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(88.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary) }
            }
            Text(stringResource(R.string.block_title, appName), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.block_task, session.title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (session.awaitingStart) {
                Text(stringResource(R.string.awaiting_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Button(onStart, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = PillShape) { Text(stringResource(R.string.action_start)) }
            } else if (overdue) {
                Text(
                    stringResource(R.string.overtime, Formats.elapsed(now - session.endsAt)), style = MaterialTheme.typography.headlineMedium,
                    color = Accent.Amber,
                )
                Text(stringResource(R.string.block_overdue), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            } else {
                Text(Formats.countdown(session.endsAt - now), style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold))
            }
            Button(onOpenTask, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = PillShape) { Text(stringResource(R.string.block_open_task)) }
            OutlinedButton(onHome, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = PillShape) { Text(stringResource(R.string.block_home)) }
            if (ModePolicy.hasEmergency(session.mode)) {
                // Confirmed in place: a dialog cannot open on top of the overlay.
                if (asking) {
                    Text(stringResource(R.string.emergency_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                }
                Button(
                    onClick = { if (asking) onEmergency() else asking = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, null)
                    Text(
                        stringResource(if (asking) R.string.emergency_confirm else R.string.action_emergency),
                        Modifier.padding(start = 8.dp),
                    )
                }
                if (asking) TextButton({ asking = false }) { Text(stringResource(R.string.action_cancel)) }
            }
            Text(
                stringResource(R.string.block_calls), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

}
