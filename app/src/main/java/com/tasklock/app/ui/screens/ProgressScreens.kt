package com.tasklock.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tasklock.app.R
import com.tasklock.app.ui.ProgressRing
import com.tasklock.app.ui.IconDisc
import com.tasklock.app.ui.Figure
import com.tasklock.app.ui.Accent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import com.tasklock.app.domain.Achievement
import com.tasklock.app.domain.DailyStreak
import com.tasklock.app.domain.DayTotals
import com.tasklock.app.domain.DisciplineLevel
import com.tasklock.app.domain.TransactionType
import com.tasklock.app.domain.WeeklyChallenge
import com.tasklock.app.system.Formats
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.Body
import com.tasklock.app.ui.CalendarState
import com.tasklock.app.ui.CalendarViewModel
import com.tasklock.app.ui.EmptyState
import com.tasklock.app.ui.ListRow
import com.tasklock.app.ui.OccurrenceRow
import com.tasklock.app.ui.OccurrenceSheet
import com.tasklock.app.ui.Page
import com.tasklock.app.ui.Panel
import com.tasklock.app.ui.Routes
import com.tasklock.app.ui.Section
import com.tasklock.app.ui.StatsState
import com.tasklock.app.ui.StatsViewModel
import com.tasklock.app.ui.containerViewModel
import com.tasklock.app.ui.explanation
import com.tasklock.app.ui.firstDayOfWeek
import com.tasklock.app.ui.label
import com.tasklock.app.ui.weekStart
import java.time.LocalDate

private fun List<DayTotals>.total() = DayTotals(0, sumOf { it.completed }, sumOf { it.skipped }, sumOf { it.missed })

@Composable
private fun rateText(totals: DayTotals): String =
    if (totals.counted == 0) stringResource(R.string.no_data)
    else stringResource(R.string.rate, totals.percent, totals.completed, totals.counted)

/** One labelled bar. The number is always written out, so the bar is never the only source. */
@Composable
private fun RateBar(label: String, totals: DayTotals) {
    val text = rateText(totals)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$label: $text" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.widthIn(min = 76.dp), style = MaterialTheme.typography.bodyMedium)
        Box(
            Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (totals.percent > 0) {
                Box(
                    Modifier.fillMaxWidth(totals.percent / 100f).height(10.dp).clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Text(text, Modifier.widthIn(min = 92.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
    }
}

/**
 * Completion of each of the last seven days as a column. The percentage is written above each column and
 * the day below it, so the chart never relies on colour or length alone. Days without tasks show no column.
 */
@Composable
private fun WeekChart(days: List<DayTotals>) {
    val context = LocalContext.current
    val noData = stringResource(R.string.no_data)
    Row(Modifier.fillMaxWidth().height(168.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { day ->
            val name = Formats.dayName(context, LocalDate.ofEpochDay(day.epochDay).dayOfWeek)
            val text = if (day.counted == 0) noData else stringResource(R.string.percent, day.percent)
            Column(
                Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = "$name: $text" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom,
            ) {
                if (day.counted > 0) {
                    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Box(
                        Modifier.padding(top = 4.dp).fillMaxWidth(0.62f).fillMaxHeight((day.percent / 100f).coerceAtLeast(0.03f) * 0.72f)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)))),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Text(name, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
fun StatsScreen(open: (String) -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { StatsViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    Page(stringResource(R.string.tab_stats)) {
        if (state == null) return@Page
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconDisc(Icons.Rounded.Paid, Accent.Amber)
                    Text(stringResource(R.string.stat_balance), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(state.profile.balance.toString(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                }
                CountLine(stringResource(R.string.stat_lifetime), state.profile.lifetimeEarned)
                CountLine(stringResource(R.string.stat_deducted), state.profile.totalDeducted)
                LevelProgress(state.profile.lifetimeEarned, DisciplineLevel.of(state.profile.lifetimeEarned))
            }
        }
        item {
            Panel {
                ListRow(stringResource(R.string.points_history), icon = Icons.Rounded.Paid, onClick = { open(Routes.POINTS) })
                ListRow(stringResource(R.string.calendar_title), icon = Icons.Rounded.CalendarMonth, onClick = { open(Routes.CALENDAR) })
                ListRow(stringResource(R.string.achievements_title), icon = Icons.Rounded.EmojiEvents, onClick = { open(Routes.ACHIEVEMENTS) })
            }
        }
        item { Section(stringResource(R.string.day_streak_title)) }
        item { DayStreakPanel(state) }
        item { Section(stringResource(R.string.stat_performance)) }
        item {
            Panel {
                RateBar(stringResource(R.string.day_today), state.days.filter { it.epochDay == state.today }.total())
                RateBar(stringResource(R.string.period_week), state.week.total())
                RateBar(stringResource(R.string.period_30_days), state.days.total())
            }
        }
        item { Section(stringResource(R.string.stat_last_7_days)) }
        item {
            val byDay = state.days.associateBy { it.epochDay }
            Panel {
                WeekChart((state.today - 6..state.today).map { day -> byDay[day] ?: DayTotals(day, 0, 0, 0) })
                (state.today - 6..state.today).forEach { day ->
                    RateBar(Formats.dayName(context, LocalDate.ofEpochDay(day).dayOfWeek), byDay[day] ?: DayTotals(day, 0, 0, 0))
                }
            }
        }
        item { Section(stringResource(R.string.stat_results)) }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel(Modifier.weight(1f).fillMaxHeight()) { Figure(state.counts.completed.toString(), stringResource(R.string.state_completed), color = MaterialTheme.colorScheme.primary) }
                Panel(Modifier.weight(1f).fillMaxHeight()) { Figure(state.counts.skipped.toString(), stringResource(R.string.state_skipped), color = Color(0xFFB79BE0)) }
                Panel(Modifier.weight(1f).fillMaxHeight()) { Figure(state.counts.missed.toString(), stringResource(R.string.state_missed), color = Accent.Danger) }
            }
        }
        item {
            Panel {
                CountLine(stringResource(R.string.state_emergency), state.counts.emergency)
                CountLine(stringResource(R.string.state_technical), state.counts.technical)
            }
        }
        item { Section(stringResource(R.string.stat_streaks)) }
        if (state.streaks.isEmpty()) {
            item { Body(stringResource(R.string.home_no_streaks)) }
        } else {
            item {
                Panel {
                    CountLine(stringResource(R.string.stat_longest_overall), state.longestStreak)
                    state.streaks.forEach {
                        ListRow(it.title, stringResource(R.string.streak_line, it.current, it.longest))
                    }
                }
            }
        }
        if (state.streakHistory.isNotEmpty()) {
            item { Section(stringResource(R.string.stat_streak_history)) }
            item {
                Panel {
                    state.streakHistory.forEach {
                        ListRow(
                            it.title,
                            pluralStringResource(R.plurals.times_in_row, it.length, it.length) + "\n" + stringResource(
                                R.string.time_range, Formats.shortDate(context, it.startDay), Formats.shortDate(context, it.endDay),
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** Today's completion as a large number, what it still needs, and the days decided so far. */
@Composable
private fun DayStreakPanel(state: StatsState) {
    val context = LocalContext.current
    val today = state.days.firstOrNull { it.epochDay == state.today }
    // Unfinished tasks count too, so the number is the share of the whole day.
    val eligible = today?.let { it.counted + it.open } ?: 0
    val result = state.dayResults.firstOrNull { it.epochDay == state.today }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val percent = if (today == null || eligible == 0) null else today.completed * 100 / eligible
            ProgressRing((percent ?: 0) / 100f, 96.dp, 9.dp) {
                Text(
                    if (percent == null) stringResource(R.string.no_data) else stringResource(R.string.percent, percent),
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.day_completion), style = MaterialTheme.typography.titleMedium)
                CountLine(stringResource(R.string.day_streak_current), state.dayStreak.current)
                CountLine(stringResource(R.string.day_streak_longest), state.dayStreak.longest)
            }
        }
        Body(
            stringResource(
                when {
                    eligible == 0 -> R.string.day_status_empty
                    result == null -> R.string.day_status_open
                    result.reached -> R.string.day_status_reached
                    else -> R.string.day_status_failed
                },
            ),
        )
        state.dayResults.takeLast(7).reversed().forEach {
            ListRow(
                Formats.shortDate(context, it.epochDay),
                stringResource(
                    R.string.day_result_line, it.completed * 100 / it.eligible, DailyStreak.requiredPercent(it.mode), stringResource(it.mode.label),
                ),
                icon = if (it.reached) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
            )
        }
        Body(stringResource(R.string.day_streak_rules))
    }
}

@Composable
fun PointsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { StatsViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    Page(stringResource(R.string.points_history), back) {
        if (state == null) return@Page
        item { Text(stringResource(R.string.home_points, state.profile.balance), style = MaterialTheme.typography.titleLarge) }
        item { Body(stringResource(R.string.points_rules)) }
        if (state.transactions.isEmpty()) {
            item { EmptyState(Icons.Rounded.Paid, stringResource(R.string.empty_points_title), stringResource(R.string.empty_points_body)) }
        }
        items(state.transactions, key = { it.id }) { entry ->
            val earned = entry.type == TransactionType.TASK_COMPLETED
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.taskTitle, style = MaterialTheme.typography.titleMedium)
                        Body(stringResource(entry.type.label) + " · " + Formats.dateTime(context, entry.createdAt))
                        if (entry.actual != entry.intended) Body(stringResource(R.string.penalty_reduced, entry.intended, entry.actual))
                        Body(stringResource(R.string.balance_after, entry.balanceAfter))
                    }
                    Text(
                        // The marks keep the sign next to the number in right-to-left text.
                        "\u2066" + (if (earned) "+" else "\u2212") + entry.actual + "\u2069",
                        style = MaterialTheme.typography.titleLarge,
                        color = if (earned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
fun AchievementsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { StatsViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    Page(stringResource(R.string.achievements_title), back) {
        if (state == null) return@Page
        item { Section(stringResource(R.string.challenges_title)) }
        item {
            Panel {
                Body(stringResource(R.string.challenges_body))
                WeeklyChallenge.entries.forEach {
                    ProgressLine(stringResource(it.label), null, it.progress(state.week), it.target)
                }
            }
        }
        item { Section(stringResource(R.string.achievements_title)) }
        items(Achievement.entries, key = { it.name }) { item ->
            val unlockedAt = state.unlocked[item.name]
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(
                        if (unlockedAt != null) Icons.Rounded.EmojiEvents else Icons.Rounded.Lock, null,
                        tint = if (unlockedAt != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                    )
                    Column(Modifier.weight(1f)) {
                        if (unlockedAt != null) {
                            Text(stringResource(item.label), style = MaterialTheme.typography.titleMedium)
                            Body(stringResource(item.explanation))
                            Body(stringResource(R.string.unlocked_on, Formats.dateTime(context, unlockedAt)))
                        } else {
                            ProgressLine(stringResource(item.label), stringResource(item.explanation), item.progress(state.facts), item.target)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressLine(title: String, body: String?, value: Int, target: Int) {
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.progress_of, value, target), style = MaterialTheme.typography.labelLarge)
        }
        if (body != null) Body(body)
        LinearProgressIndicator(progress = { value.toFloat() / target }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun CalendarScreen(app: AppViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { CalendarViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    val settings by app.settings.collectAsStateWithLifecycle()
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Page(stringResource(R.string.calendar_title), back) {
        if (state == null) return@Page
        val inMonth = state.days.values.filter { java.time.YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) == state.month }
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { model.moveMonth(-1) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.month_previous))
                    }
                    Text(
                        Formats.month(context, state.month), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                    )
                    IconButton(onClick = { model.moveMonth(1) }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.month_next))
                    }
                }
                MonthGrid(state, model::select)
                Body(stringResource(R.string.calendar_legend))
            }
        }
        item { Section(stringResource(R.string.calendar_month)) }
        item { Panel { RateBar(stringResource(R.string.period_month), inMonth.total()) } }
        item { Section(stringResource(R.string.calendar_weeks)) }
        item {
            Panel {
                weeks(state).forEach { start ->
                    RateBar(Formats.shortDate(context, start), (start..start + 6).mapNotNull { state.days[it] }.total())
                }
            }
        }
        item { Section(Formats.fullDate(context, state.selected)) }
        if (state.items.isEmpty()) item { Body(stringResource(R.string.empty_day_title)) }
        items(state.items, key = { it.id }) { item -> OccurrenceRow(item) { opened = item.id } }
    }
    state?.items?.firstOrNull { it.id == opened }?.let {
        OccurrenceSheet(it, app, settings?.confirmCompletion != false) { opened = null }
    }
}

private fun weeks(state: CalendarState): List<Long> =
    (weekStart(state.month.atDay(1).toEpochDay())..state.month.atEndOfMonth().toEpochDay() step 7).toList()

@Composable
private fun MonthGrid(state: CalendarState, onSelect: (Long) -> Unit) {
    val context = LocalContext.current
    val low = MaterialTheme.colorScheme.surfaceContainerHighest
    val high = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            (0L..6L).forEach {
                Text(
                    Formats.dayName(context, firstDayOfWeek().plus(it), java.time.format.TextStyle.NARROW), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                )
            }
        }
        weeks(state).forEach { start ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (start..start + 6).forEach { day ->
                    val date = LocalDate.ofEpochDay(day)
                    if (date.month != state.month.month) {
                        Box(Modifier.weight(1f).aspectRatio(1f))
                        return@forEach
                    }
                    val totals = state.days[day]
                    val counted = totals != null && totals.counted > 0
                    val share = (totals?.percent ?: 0) / 100f
                    val fill = if (counted) lerp(low, high, 0.15f + 0.85f * share) else MaterialTheme.colorScheme.surfaceContainerLow
                    val description = Formats.fullDate(context, day) + ": " + rateText(totals ?: DayTotals(day, 0, 0, 0))
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(shape).background(fill)
                            .then(if (day == state.selected) Modifier.border(2.dp, MaterialTheme.colorScheme.secondary, shape) else Modifier)
                            .clickable { onSelect(day) }
                            .clearAndSetSemantics { contentDescription = description },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (day == state.today) FontWeight.Bold else FontWeight.Normal,
                            color = if (counted && share > 0.45f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
