package com.tasklock.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FreeBreakfast
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tasklock.app.R
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import com.tasklock.app.data.TaskEngine
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.domain.BreakPolicy
import com.tasklock.app.domain.ModePolicy
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.domain.StateMachine
import com.tasklock.app.system.Formats
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class OpenDialog { NONE, COMPLETE, SKIP, POSTPONE, EMERGENCY, BREAK }

/** The current task, or an expired one, with its time and every action its mode allows right now. */
@Composable
fun RunningTaskCard(item: TaskOccurrence, app: AppViewModel, confirmEnabled: Boolean) {
    val now by rememberNow()
    val context = LocalContext.current
    val target = if (item.state == OccurrenceState.POSTPONED) item.effectiveStart else item.effectiveEnd
    LaunchedEffect(now >= target) { if (now >= target) app.onTick() }
    val overdue = item.state == OccurrenceState.OVERDUE
    // Green while the task runs, amber once its planned time is over or it waits, as in the reference design.
    val accent = when (item.state) {
        OccurrenceState.ACTIVE, OccurrenceState.AWAITING_START -> MaterialTheme.colorScheme.primary
        OccurrenceState.EXPIRED -> MaterialTheme.colorScheme.outline
        else -> Accent.Amber
    }
    Card(
        Modifier.fillMaxWidth(),
        shape = CardShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), cardColor())))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StateChip(item.state)
                ModeTag(item.mode)
            }
            Text(item.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            when (item.state) {
                OccurrenceState.OVERDUE -> {
                    val spoken = stringResource(R.string.overtime, Formats.elapsed(now - target))
                    Surface(
                        Modifier.fillMaxWidth(), shape = CardShape, color = Accent.AmberDeep.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, Accent.Amber.copy(alpha = 0.7f)),
                    ) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                Formats.elapsed(now - target), Modifier.semantics { contentDescription = spoken },
                                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold), color = Accent.Amber,
                            )
                            Text(scheduledRange(item), style = MaterialTheme.typography.bodyMedium, color = Accent.AmberText)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Accent.Amber, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.overdue_body), style = MaterialTheme.typography.bodyMedium, color = Accent.AmberText)
                    }
                }
                OccurrenceState.EXPIRED -> {
                    Text(Formats.shortDate(context, item.epochDay) + " · " + scheduledRange(item), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.expired_body), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                OccurrenceState.AWAITING_START -> {
                    Text(stringResource(R.string.awaiting_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.awaiting_left, Formats.countdown(target - now), Formats.time(context, target)), style = MaterialTheme.typography.bodyMedium)
                }
                else -> {
                    val active = item.state == OccurrenceState.ACTIVE
                    val length = (item.effectiveEnd - item.effectiveStart).coerceAtLeast(1)
                    val left = if (active) (target - now).toFloat() / length else 1f
                    ProgressRing(left, 200.dp, 12.dp, color = accent, animate = false) {
                        Text(Formats.countdown(target - now), style = MaterialTheme.typography.displaySmall)
                    }
                    Text(
                        stringResource(if (active) R.string.time_left_until else R.string.resumes_at, Formats.time(context, target)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!overdue) Text(pluralStringResource(R.plurals.points, item.points, item.points), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OccurrenceActions(item, app, confirmEnabled)
        }
    }
}

/** The time as it was planned, whatever happened since. */
@Composable
private fun scheduledRange(item: TaskOccurrence): String {
    val context = LocalContext.current
    return stringResource(
        R.string.scheduled_range, Formats.time(context, item.scheduledStart), Formats.time(context, item.scheduledEnd),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OccurrenceActions(item: TaskOccurrence, app: AppViewModel, confirmEnabled: Boolean, onDone: () -> Unit = {}) {
    var dialog by rememberSaveable(item.id) { mutableStateOf(OpenDialog.NONE) }
    val running = item.state == OccurrenceState.ACTIVE || item.state == OccurrenceState.OVERDUE
    val close = { dialog = OpenDialog.NONE }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item.state == OccurrenceState.AWAITING_START) {
            Button(
                onClick = {
                    app.start(item)
                    onDone()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = PillShape,
            ) {
                Icon(Icons.Rounded.PlayArrow, null)
                Text(stringResource(R.string.action_start), Modifier.padding(start = 8.dp))
            }
        }
        if (StateMachine.canMove(item.state, OccurrenceState.COMPLETED)) {
            Button(
                onClick = {
                    if (confirmEnabled && item.confirmCompletion) {
                        dialog = OpenDialog.COMPLETE
                    } else {
                        app.complete(item, "")
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = PillShape,
            ) {
                Icon(Icons.Rounded.Check, null)
                Text(stringResource(R.string.action_complete), Modifier.padding(start = 8.dp))
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            if (item.state == OccurrenceState.ACTIVE && ModePolicy.canPostpone(item.mode)) {
                OutlinedButton(onClick = { dialog = OpenDialog.POSTPONE }, shape = PillShape) { Text(stringResource(R.string.action_postpone)) }
            }
            if (ModePolicy.canSkip(item.mode, item.state)) {
                OutlinedButton(onClick = { dialog = OpenDialog.SKIP }, shape = PillShape) { Text(stringResource(R.string.action_skip)) }
            }
            if (running && ModePolicy.hasEmergency(item.mode)) {
                Button(
                    onClick = { dialog = OpenDialog.EMERGENCY },
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, null)
                    Text(stringResource(R.string.action_emergency), Modifier.padding(start = 8.dp))
                }
            }
        }
        if (running && item.breakAllowance > 0) BreakControls(item, onStart = { dialog = OpenDialog.BREAK }, onEnd = { app.endBreak(item) })
        if (running && !ModePolicy.canEverSkip(item.mode)) {
            Text(stringResource(R.string.strict_hint), style = MaterialTheme.typography.bodySmall)
        }
    }

    when (dialog) {
        OpenDialog.NONE -> Unit
        OpenDialog.COMPLETE -> CompleteDialog(close) { note ->
            close()
            app.complete(item, note)
            onDone()
        }
        OpenDialog.SKIP -> SkipDialog(item, close) { waited ->
            close()
            app.skip(item, waited)
            onDone()
        }
        OpenDialog.POSTPONE -> PostponeDialog(close) { minutes ->
            close()
            app.postpone(item, minutes)
            onDone()
        }
        OpenDialog.BREAK -> BreakDialog(item.breakState.left, close) { millis ->
            close()
            app.startBreak(item, millis)
            onDone()
        }
        OpenDialog.EMERGENCY -> EmergencyDialog(close) {
            close()
            app.emergency(item)
            onDone()
        }
    }
}

/** The Break Period button with what is left, or the running break with its countdown. */
@Composable
private fun BreakControls(item: TaskOccurrence, onStart: () -> Unit, onEnd: () -> Unit) {
    val container = LocalContainer.current
    val now by rememberNow()
    // Read again every second, from the clock the user cannot change.
    val state = remember(item, now) { item.breakState.settle(container.time.reading()) }
    val total = Formats.countdown(item.breakAllowance)
    if (state.isRunning) {
        Text(stringResource(R.string.break_running, Formats.countdown(state.planned)), style = MaterialTheme.typography.titleMedium, color = Accent.Amber)
        OutlinedButton(onClick = onEnd, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = PillShape) { Text(stringResource(R.string.break_end)) }
    } else {
        val usable = state.left >= BreakPolicy.MIN_SESSION_MS
        OutlinedButton(
            onClick = onStart, enabled = usable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = PillShape,
            border = BorderStroke(1.dp, if (usable) Accent.Amber else MaterialTheme.colorScheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent.Amber),
        ) {
            Icon(Icons.Rounded.FreeBreakfast, null)
            Text(stringResource(R.string.action_break), Modifier.padding(start = 8.dp))
        }
        Text(
            if (usable) stringResource(R.string.break_left, Formats.countdown(state.left), total) else stringResource(R.string.break_used_up, total),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Whole minutes up to what is left. The last step is always exactly the rest. */
@Composable
private fun BreakDialog(left: Long, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    val steps = ((left + 59_999) / 60_000).toInt().coerceAtLeast(1)
    var step by rememberSaveable { mutableIntStateOf(1) }
    val length = minOf(step * 60_000L, left)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_break)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.break_body))
                Text(Formats.countdown(length), style = MaterialTheme.typography.displaySmall)
                if (steps > 1) {
                    Slider(
                        value = step.toFloat(), onValueChange = { step = it.roundToInt().coerceIn(1, steps) },
                        valueRange = 1f..steps.toFloat(), steps = steps - 2,
                    )
                }
                Text(stringResource(R.string.break_left_dialog, Formats.countdown(left)), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(length) }) { Text(stringResource(R.string.break_start)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun CompleteDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.complete_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.complete_statement), style = MaterialTheme.typography.bodyLarge)
                Body(stringResource(R.string.complete_honesty))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(TaskEngine.MAX_NOTE) },
                    label = { Text(stringResource(R.string.note_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(note) }) { Text(stringResource(R.string.complete_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.complete_back)) } },
    )
}

/** In moderate mode the button stays disabled until the visible countdown has finished. */
@Composable
private fun SkipDialog(item: TaskOccurrence, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    val delaySeconds = ModePolicy.skipDelaySeconds(item.mode)
    val openedAt = remember { SystemClock.elapsedRealtime() }
    var left by remember { mutableIntStateOf(delaySeconds) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(100)
            val waited = SystemClock.elapsedRealtime() - openedAt
            left = ((delaySeconds * 1000L - waited + 999) / 1000).toInt().coerceAtLeast(0)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.skip_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.skip_body))
                if (left > 0) {
                    Text(
                        pluralStringResource(R.plurals.skip_countdown, left, left),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = left == 0, onClick = { onConfirm(SystemClock.elapsedRealtime() - openedAt) }) {
                Text(stringResource(R.string.action_skip))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.complete_back)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostponeDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(ModePolicy.DEFAULT_POSTPONE_MINUTES) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.postpone_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.postpone_body))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 30).forEach { option ->
                        FilterChip(
                            selected = minutes == option, onClick = { minutes = option },
                            label = { Text(pluralStringResource(R.plurals.minutes, option, option)) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(minutes) }) { Text(stringResource(R.string.action_postpone)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun EmergencyDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDialog(
    title = stringResource(R.string.emergency_title),
    body = stringResource(R.string.emergency_body),
    confirm = stringResource(R.string.emergency_confirm),
    destructive = true,
    onDismiss = onDismiss,
    onConfirm = onConfirm,
)

/** Everything known about one occurrence, with its note and any action that is still possible. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OccurrenceSheet(item: TaskOccurrence, app: AppViewModel, confirmEnabled: Boolean, stored: Boolean = true, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var note by rememberSaveable(item.id) { mutableStateOf(item.note) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StateChip(item.state)
            Text(item.title, style = MaterialTheme.typography.headlineSmall)
            Body(Formats.fullDate(context, item.epochDay) + "\n" + timeRange(item))
            Body(
                stringResource(
                    R.string.details_line, stringResource(item.mode.label),
                    pluralStringResource(R.plurals.points, item.points, item.points),
                ),
            )
            if (item.postponeCount > 0) {
                Body(pluralStringResource(R.plurals.postponed_times, item.postponeCount, item.postponeCount))
            }
            item.activatedAt?.let { Body(stringResource(R.string.detail_started, Formats.dateTime(context, it))) }
            if (item.state == OccurrenceState.COMPLETED || item.state == OccurrenceState.SKIPPED) {
                item.finishedAt?.let { Body(stringResource(R.string.detail_finished, Formats.dateTime(context, it))) }
            }
            if (item.overtime >= 1_000) Body(stringResource(R.string.overtime, Formats.elapsed(item.overtime)))
            if (item.state == OccurrenceState.OVERDUE) Body(stringResource(R.string.overdue_body))
            if (item.state == OccurrenceState.EXPIRED) Body(stringResource(R.string.expired_body))
            if (item.state == OccurrenceState.PENDING && item.waitingSince != null) Body(stringResource(R.string.waiting_body))
            if (item.breakUsed >= BreakPolicy.MIN_SESSION_MS) {
                Body(stringResource(R.string.break_used, Formats.countdown(item.breakUsed), Formats.countdown(item.breakAllowance)))
            }
            item.failure?.let { Body(stringResource(it.label)) }
            if (item.state == OccurrenceState.EMERGENCY_INTERRUPTED) Body(stringResource(R.string.emergency_no_penalty))
            if (!item.state.isFinal && item.state != OccurrenceState.PENDING) {
                OccurrenceActions(item, app, confirmEnabled, onDone = onDismiss)
            }
            if (stored && item.state != OccurrenceState.PENDING) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(TaskEngine.MAX_NOTE) },
                    label = { Text(stringResource(R.string.note_label)) },
                    supportingText = { Text(stringResource(R.string.note_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                TextButton(
                    enabled = note.trim() != item.note,
                    onClick = {
                        app.setNote(item, note)
                        onDismiss()
                    },
                ) { Text(stringResource(R.string.note_save)) }
            }
        }
    }
}
