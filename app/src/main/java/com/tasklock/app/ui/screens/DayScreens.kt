package com.tasklock.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tasklock.app.R
import com.tasklock.app.data.DeviceState
import com.tasklock.app.data.TaskOccurrence
import com.tasklock.app.domain.DisciplineLevel
import com.tasklock.app.domain.OccurrenceState
import com.tasklock.app.system.Formats
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.Body
import com.tasklock.app.ui.EmptyState
import com.tasklock.app.ui.GardenBackdrop
import com.tasklock.app.ui.HomeState
import com.tasklock.app.ui.HomeViewModel
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.OccurrenceRow
import com.tasklock.app.ui.OccurrenceSheet
import com.tasklock.app.ui.Page
import com.tasklock.app.ui.Panel
import com.tasklock.app.ui.Routes
import com.tasklock.app.ui.RunningTaskCard
import com.tasklock.app.ui.ScheduleViewModel
import com.tasklock.app.ui.Section
import com.tasklock.app.ui.containerViewModel
import com.tasklock.app.ui.label
import com.tasklock.app.ui.rememberNow
import com.tasklock.app.ui.stage
import com.tasklock.app.ui.timeRange
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(app: AppViewModel, open: (String) -> Unit) {
    val model = containerViewModel { HomeViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    val status by app.status.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Page(
        title = stringResource(R.string.app_name),
        floating = { AddTaskButton(open) },
        backdrop = {
            if (state != null) {
                val lifetime = state.profile.lifetimeEarned
                GardenBackdrop(
                    DisciplineLevel.of(lifetime), DisciplineLevel.progress(lifetime), state.seenLevel, gardenHeight(state), onSeen = app::setSeenLevel,
                )
            }
        },
    ) {
        if (state == null) return@Page
        item { Greeting(state) }
        item { GardenView(state) }
        if (status?.allRequiredGranted == false) {
            item { PermissionBanner { open(Routes.PERMISSIONS) } }
        }
        items(state.running, key = { "running-${it.id}" }) {
            RunningTaskCard(it, app, settings?.confirmCompletion != false)
        }
        items(state.expired, key = { "expired-${it.id}" }) {
            RunningTaskCard(it, app, settings?.confirmCompletion != false)
        }
        item { TodaySummary(state, open) }
        if (!state.hasTasks) {
            item {
                EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.empty_tasks_title), stringResource(R.string.empty_tasks_body)) {
                    Button(onClick = { open("${Routes.EDITOR}/0") }) { Text(stringResource(R.string.task_new)) }
                }
            }
        } else {
            item { Section(stringResource(R.string.home_next)) }
            val next = state.next
            if (next != null) {
                item { OccurrenceRow(next, showDate = next.epochDay != state.today) { selected = next.id } }
            } else {
                item { Body(stringResource(R.string.home_no_next)) }
            }
        }
        item { Section(stringResource(R.string.home_streaks)) }
        item {
            Panel {
                CountLine(stringResource(R.string.day_streak_current), state.dayStreak.current)
                CountLine(stringResource(R.string.day_streak_longest), state.dayStreak.longest)
            }
        }
        if (state.streaks.isEmpty()) {
            item { Body(stringResource(R.string.home_no_streaks)) }
        } else {
            item {
                Panel {
                    state.streaks.forEach { streak ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(streak.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                pluralStringResource(R.plurals.times_in_row, streak.current, streak.current),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip({ open(Routes.SCHEDULE) }, { Text(stringResource(R.string.home_open_schedule)) }, leadingIcon = { Icon(Icons.Rounded.EventAvailable, null) })
                AssistChip({ open(Routes.FOCUS) }, { Text(stringResource(R.string.focus_title)) }, leadingIcon = { Icon(Icons.Rounded.Timer, null) })
                AssistChip({ open(Routes.CALENDAR) }, { Text(stringResource(R.string.calendar_title)) }, leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) })
                AssistChip({ open(Routes.ACHIEVEMENTS) }, { Text(stringResource(R.string.achievements_title)) }, leadingIcon = { Icon(Icons.Rounded.EmojiEvents, null) })
                AssistChip({ open(Routes.REVIEW) }, { Text(stringResource(R.string.review_title)) }, leadingIcon = { Icon(Icons.Rounded.Nightlight, null) })
            }
        }
    }
    val all = state?.let { it.items + it.running + it.expired + listOfNotNull(it.next) }.orEmpty()
    all.firstOrNull { it.id == selected }?.let {
        OccurrenceSheet(it, app, settings?.confirmCompletion != false) { selected = null }
    }
}

@Composable
private fun AddTaskButton(open: (String) -> Unit) {
    // Set explicitly: Android reported this button without a label on a real device.
    val newTaskLabel = stringResource(R.string.task_new)
    androidx.compose.material3.ExtendedFloatingActionButton(
        onClick = { open("${Routes.EDITOR}/0") },
        icon = { Icon(Icons.Rounded.Add, null) },
        text = { Text(stringResource(R.string.task_new), Modifier.clearAndSetSemantics {}) },
                modifier = Modifier.semantics { contentDescription = newTaskLabel },
    )
}

@Composable
private fun Greeting(state: HomeState) {
    val now by rememberNow()
    val hour = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
    val greeting = stringResource(
        when (hour) {
            in 4..11 -> R.string.greeting_morning
            in 12..16 -> R.string.greeting_afternoon
            else -> R.string.greeting_evening
        },
    )
    Column {
        Text(
            state.profile.username?.let { stringResource(R.string.greeting_named, greeting, it) } ?: greeting,
            style = MaterialTheme.typography.headlineMedium,
        )
        Body(Formats.fullDate(LocalContext.current, state.today))
    }
}

/** Less on a phone held sideways, more on a tablet. A running task is more important, so the plant gets smaller. */
@Composable
private fun gardenHeight(state: HomeState): Dp = with(LocalConfiguration.current) {
    val full = if (screenHeightDp < 480) 190.dp else if (screenWidthDp >= 600) 380.dp else 290.dp
    if (state.running.isEmpty()) full else minOf(full, 220.dp)
}

/** Leaves room for the plant above the first card and says what it shows. */
@Composable
private fun GardenView(state: HomeState) {
    val text = stringResource(DisciplineLevel.of(state.profile.lifetimeEarned).stage.label)
    Box(Modifier.fillMaxWidth().height(gardenHeight(state) - 120.dp).semantics { contentDescription = text })
}

@Composable
private fun PermissionBanner(onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.banner_permissions_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.banner_permissions_body), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TodaySummary(state: HomeState, open: (String) -> Unit) {
    val level = DisciplineLevel.of(state.profile.lifetimeEarned)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val label = stringResource(R.string.completion_percent, state.percent)
            Box(Modifier.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { state.percent / 100f }, modifier = Modifier.size(84.dp), strokeWidth = 8.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text(stringResource(R.string.percent, state.percent), style = MaterialTheme.typography.titleMedium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.home_completed, state.completed), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.home_remaining, state.remaining), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.home_points, state.profile.balance),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { open(Routes.POINTS) }) { Text(stringResource(R.string.points_history)) }
        }
        LevelProgress(state.profile.lifetimeEarned, level)
    }
}

@Composable
fun LevelProgress(lifetime: Long, level: DisciplineLevel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.level_line, stringResource(level.label)), style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { DisciplineLevel.progress(lifetime) }, modifier = Modifier.fillMaxWidth())
        val next = level.next
        Body(
            if (next == null) stringResource(R.string.level_max)
            else stringResource(R.string.level_next, next.threshold - lifetime, stringResource(next.label)),
        )
    }
}

@Composable
fun ScheduleScreen(app: AppViewModel, open: (String) -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { ScheduleViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    val settings by app.settings.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Page(stringResource(R.string.tab_schedule), floating = { AddTaskButton(open) }) {
        if (state == null) return@Page
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { model.move(-1) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.day_previous))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Formats.fullDate(context, state.day), style = MaterialTheme.typography.titleMedium)
                    if (state.day != state.today) {
                        TextButton(onClick = model::goToToday) { Text(stringResource(R.string.day_today)) }
                    }
                }
                IconButton(onClick = { model.move(1) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.day_next))
                }
            }
        }
        if (state.items.isEmpty()) {
            item { EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.empty_day_title), stringResource(R.string.empty_day_body)) }
        }
        state.items.forEachIndexed { index, item ->
            val gap = if (index == 0) 0 else (item.effectiveStart - state.items[index - 1].effectiveEnd) / 60_000
            if (gap > 0) item(key = "gap-${item.id}") { FreeTime(gap.toInt()) }
            item(key = item.id) { OccurrenceRow(item) { selected = item.id } }
        }
    }
    state?.items?.firstOrNull { it.id == selected }?.let {
        OccurrenceSheet(it, app, settings?.confirmCompletion != false, stored = !state.planned) { selected = null }
    }
}

@Composable
private fun FreeTime(minutes: Int) {
    val text = if (minutes < 60) {
        pluralStringResource(R.plurals.minutes, minutes, minutes)
    } else {
        stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    }
    Body(stringResource(R.string.free_time, text), Modifier.padding(horizontal = 16.dp))
}

@Composable
fun ReviewScreen(app: AppViewModel, back: () -> Unit) {
    val model = containerViewModel("review") { ScheduleViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    val settings by app.settings.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Page(stringResource(R.string.review_title), back) {
        if (state == null) return@Page
        val groups = listOf(
            OccurrenceState.COMPLETED, OccurrenceState.SKIPPED, OccurrenceState.MISSED,
            OccurrenceState.EMERGENCY_INTERRUPTED, OccurrenceState.TECHNICAL_FAILURE, OccurrenceState.OVERDUE, OccurrenceState.EXPIRED,
        ).map { group -> group to state.items.filter { it.state == group } }
        val open = state.items.filter { !it.state.isFinal }
        item { Body(Formats.fullDate(LocalContext.current, state.day)) }
        if (state.items.isEmpty()) {
            item { EmptyState(Icons.Rounded.Nightlight, stringResource(R.string.empty_day_title), stringResource(R.string.empty_day_body)) }
            return@Page
        }
        item {
            Panel {
                // Missed exists only in days before version 1.1.2.
                groups.take(3).filter { it.first != OccurrenceState.MISSED || it.second.isNotEmpty() }
                    .forEach { (group, items) -> CountLine(stringResource(group.label), items.size) }
                if (open.isNotEmpty()) CountLine(stringResource(R.string.review_still_open), open.size)
            }
        }
        groups.filter { it.second.isNotEmpty() }.forEach { (group, items) ->
            item(key = group.name) { Section(stringResource(group.label)) }
            items(items, key = { it.id }) { item -> OccurrenceRow(item) { selected = item.id } }
        }
    }
    state?.items?.firstOrNull { it.id == selected }?.let {
        OccurrenceSheet(it, app, settings?.confirmCompletion != false) { selected = null }
    }
}

@Composable
fun CountLine(label: String, value: Number) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusScreen(app: AppViewModel, back: () -> Unit) {
    val container = LocalContainer.current
    val device by container.settings.device.collectAsStateWithLifecycle<DeviceState?>(null)
    val running by container.restriction.session.collectAsStateWithLifecycle()
    val now by rememberNow()
    val current = device
    var minutes by rememberSaveable { mutableIntStateOf(25) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current) {
        if (current != null && !loaded) {
            minutes = current.focusMinutes
            loaded = true
        }
    }
    val endsAt = current?.focusEndsAt ?: 0
    val active = endsAt > now
    LaunchedEffect(endsAt > 0 && !active) { if (endsAt > 0 && !active) app.onTick() }
    Page(stringResource(R.string.focus_title), back) {
        item { Body(stringResource(R.string.focus_body)) }
        running?.let { session -> item { Body(stringResource(R.string.focus_task, session.title)) } }
        if (active) {
            item {
                Panel {
                    Text(
                        Formats.countdown(endsAt - now), Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.displayLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    LinearProgressIndicator(
                        progress = { ((endsAt - now).toFloat() / ((current?.focusMinutes ?: 25) * 60_000f)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { app.setFocusTimer(0) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.focus_stop))
                    }
                }
            }
        } else {
            item {
                Panel {
                    Text(pluralStringResource(R.plurals.minutes, minutes, minutes), style = MaterialTheme.typography.displaySmall)
                    Slider(value = minutes.toFloat(), onValueChange = { minutes = it.toInt().coerceIn(1, 120) }, valueRange = 1f..120f)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 25, 45, 60).forEach { option ->
                            FilterChip(
                                selected = minutes == option, onClick = { minutes = option },
                                label = { Text(pluralStringResource(R.plurals.minutes, option, option)) },
                            )
                        }
                    }
                    Button(onClick = { app.setFocusTimer(minutes) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.focus_start))
                    }
                }
            }
        }
    }
}
