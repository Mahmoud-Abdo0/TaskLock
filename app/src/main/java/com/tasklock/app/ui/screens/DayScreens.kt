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
import com.tasklock.app.ui.firstDayOfWeek
import com.tasklock.app.ui.CardShape
import com.tasklock.app.ui.Accent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Coffee
import com.tasklock.app.ui.StateChip
import com.tasklock.app.ui.SlimBar
import com.tasklock.app.ui.ProgressRing
import com.tasklock.app.ui.PillButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material.icons.rounded.Lock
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
        titleIcon = Icons.Rounded.Lock,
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
        item { TodaySummary(state) }
        item { PointsPanel(state, open) }
        if (!state.hasTasks) {
            item {
                EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.empty_tasks_title), stringResource(R.string.empty_tasks_body)) {
                    Button(onClick = { open("${Routes.EDITOR}/0") }) { Text(stringResource(R.string.task_new)) }
                }
            }
        }
        item {
            // Side by side as in the reference design. Equal heights keep the pair tidy.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel(Modifier.weight(1f).fillMaxHeight()) {
                    Text(stringResource(R.string.home_streaks), style = MaterialTheme.typography.titleMedium)
                    CountLine(stringResource(R.string.day_streak_current), state.dayStreak.current)
                    CountLine(stringResource(R.string.day_streak_longest), state.dayStreak.longest)
                }
                if (state.hasTasks) {
                    val next = state.next
                    Panel(Modifier.weight(1f).fillMaxHeight(), onClick = next?.let { { selected = it.id } }) {
                        Text(stringResource(R.string.home_next), style = MaterialTheme.typography.titleMedium)
                        if (next != null) {
                            Text(next.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (next.epochDay != state.today) Body(Formats.shortDate(LocalContext.current, next.epochDay))
                            Body(timeRange(next))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StateChip(next.state)
                                Body(pluralStringResource(R.plurals.points, next.points, next.points))
                            }
                        } else {
                            Body(stringResource(R.string.home_no_next))
                        }
                    }
                }
            }
        }
        if (state.streaks.isEmpty()) {
            item { Body(stringResource(R.string.home_no_streaks), Modifier.padding(horizontal = 4.dp)) }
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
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
    PillButton(stringResource(R.string.task_new), Icons.Rounded.Add, { open("${Routes.EDITOR}/0") })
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
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            state.profile.username?.let { stringResource(R.string.greeting_named, greeting, it) } ?: greeting,
            style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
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
private fun TodaySummary(state: HomeState) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val label = stringResource(R.string.completion_percent, state.percent)
            ProgressRing(state.percent / 100f, 84.dp, 8.dp, Modifier.semantics { contentDescription = label }) {
                Text(stringResource(R.string.percent, state.percent), style = MaterialTheme.typography.titleMedium)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.home_completed, state.completed), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.home_remaining, state.remaining), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PointsPanel(state: HomeState, open: (String) -> Unit) {
    val level = DisciplineLevel.of(state.profile.lifetimeEarned)
    Panel {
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
        SlimBar(DisciplineLevel.progress(lifetime))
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
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { model.move(-1) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.day_previous))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Formats.fullDate(context, state.day), style = MaterialTheme.typography.titleMedium)
                    }
                    IconButton(onClick = { model.move(1) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.day_next))
                    }
                }
                WeekStrip(state.day, state.today) { model.move(it - state.day) }
                if (state.day != state.today) {
                    TextButton(onClick = model::goToToday, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.day_today))
                    }
                }
            }
        }
        if (state.items.isEmpty()) {
            item { EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.empty_day_title), stringResource(R.string.empty_day_body)) }
        }
        state.items.forEachIndexed { index, item ->
            val gap = if (index == 0) 0 else (item.effectiveStart - state.items[index - 1].effectiveEnd) / 60_000
            if (gap > 0) item(key = "gap-${item.id}") { FreeTime(gap.toInt()) }
            item(key = item.id) {
                // The time column on the start side turns the list into a timeline.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                    Text(
                        Formats.time(context, item.effectiveStart), Modifier.width(64.dp).padding(top = 18.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(Modifier.weight(1f)) { OccurrenceRow(item) { selected = item.id } }
                }
            }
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
    Row(Modifier.fillMaxWidth().padding(start = 74.dp)) {
        Panel(border = Accent.Amber.copy(alpha = 0.6f), container = Accent.AmberDeep.copy(alpha = 0.55f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Coffee, null, tint = Accent.Amber, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.free_time, text), style = MaterialTheme.typography.bodyMedium, color = Accent.AmberText)
            }
        }
    }
}

/** The seven days of the selected week. The selected day is a filled circle, today a ring. */
@Composable
private fun WeekStrip(day: Long, today: Long, onSelect: (Long) -> Unit) {
    val context = LocalContext.current
    val date = java.time.LocalDate.ofEpochDay(day)
    val first = date.with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDayOfWeek())).toEpochDay()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        (first until first + 7).forEach { each ->
            val picked = each == day
            val weekday = java.time.LocalDate.ofEpochDay(each).dayOfWeek
            val label = Formats.fullDate(context, each)
            Column(
                Modifier.weight(1f).clip(CardShape).clickable(role = Role.Button) { onSelect(each) }
                    .semantics { contentDescription = label; selected = picked }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(Formats.dayName(context, weekday), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(if (picked) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .then(if (each == today && !picked) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        java.time.LocalDate.ofEpochDay(each).dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (picked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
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
