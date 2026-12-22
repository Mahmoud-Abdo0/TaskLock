package com.tasklock.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tasklock.app.R
import com.tasklock.app.ui.Accent
import com.tasklock.app.ui.ModeTag
import com.tasklock.app.ui.PillShape
import com.tasklock.app.ui.PillButton
import androidx.compose.material3.FilterChipDefaults
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.restriction.InstalledApp
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import com.tasklock.app.data.DraftError
import com.tasklock.app.data.Task
import com.tasklock.app.data.TaskEngine
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.domain.ReminderPolicy
import com.tasklock.app.domain.ScheduleSpec
import com.tasklock.app.system.Formats
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.Body
import com.tasklock.app.ui.ConfirmDialog
import com.tasklock.app.ui.EditorViewModel
import com.tasklock.app.ui.EmptyState
import com.tasklock.app.ui.OccurrenceRow
import com.tasklock.app.ui.OccurrenceSheet
import com.tasklock.app.ui.Page
import com.tasklock.app.ui.Panel
import com.tasklock.app.ui.ReminderChoice
import com.tasklock.app.ui.Routes
import com.tasklock.app.ui.Section
import com.tasklock.app.ui.SwitchRow
import com.tasklock.app.ui.TaskFilter
import com.tasklock.app.ui.TasksViewModel
import com.tasklock.app.ui.TimeDialog
import com.tasklock.app.ui.containerViewModel
import com.tasklock.app.ui.explanation
import com.tasklock.app.ui.firstDayOfWeek
import com.tasklock.app.ui.label
import java.time.DayOfWeek

private const val DAY_MILLIS = 86_400_000L

@Composable
private fun filterLabel(filter: TaskFilter): String = stringResource(
    when (filter) {
        TaskFilter.ALL -> R.string.filter_all
        TaskFilter.UPCOMING -> R.string.state_pending
        TaskFilter.ACTIVE -> R.string.state_active
        TaskFilter.COMPLETED -> R.string.state_completed
        TaskFilter.SKIPPED -> R.string.state_skipped
        TaskFilter.MISSED -> R.string.state_missed
        TaskFilter.NOT_COUNTED -> R.string.filter_not_counted
    },
)

@Composable
fun repeatText(task: ScheduleSpec): String {
    val context = LocalContext.current
    return when {
        !task.isRepeating -> task.onceDay?.let { Formats.shortDate(context, it) }.orEmpty()
        task.repeatDays == ScheduleSpec.EVERY_DAY -> stringResource(R.string.every_day)
        else -> weekDays().filter { ScheduleSpec.contains(task.repeatDays, it) }
            .joinToString(stringResource(R.string.list_separator)) { Formats.dayName(context, it) }
    }
}

private fun weekDays(): List<DayOfWeek> = (0L..6L).map { firstDayOfWeek().plus(it) }

@Composable
fun TasksScreen(app: AppViewModel, open: (String) -> Unit) {
    val model = containerViewModel { TasksViewModel(it) }
    val state = model.state.collectAsStateWithLifecycle().value
    val settings by app.settings.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    Page(
        stringResource(R.string.tab_tasks),
        floating = { PillButton(stringResource(R.string.task_new), Icons.Rounded.Add, { open("${Routes.EDITOR}/0") }) },
    ) {
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TaskFilter.entries.forEach {
                    FilterChip(
                        selected = filter == it, onClick = { filter = it }, label = { Text(filterLabel(it)) }, shape = PillShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }
        if (state == null) return@Page
        if (filter == TaskFilter.ALL) {
            if (state.tasks.isEmpty()) {
                item { EmptyState(Icons.Rounded.EventAvailable, stringResource(R.string.empty_tasks_title), stringResource(R.string.empty_tasks_body)) }
            }
            items(state.tasks, key = { it.id }) { task ->
                TaskCard(task, onEdit = { open("${Routes.EDITOR}/${task.id}") }, onDelete = { deleting = task.id })
            }
        } else {
            val items = state.occurrences(filter)
            if (items.isEmpty()) {
                item { EmptyState(Icons.Rounded.Inbox, stringResource(R.string.empty_filter_title), stringResource(R.string.empty_filter_body)) }
            }
            items(items, key = { it.id }) { item -> OccurrenceRow(item, showDate = true) { selected = item.id } }
        }
    }
    state?.tasks?.firstOrNull { it.id == deleting }?.let { task ->
        ConfirmDialog(
            title = stringResource(R.string.delete_title, task.title),
            body = stringResource(R.string.delete_body),
            confirm = stringResource(R.string.action_delete),
            destructive = true,
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                app.deleteTask(task)
            },
        )
    }
    state?.let { it.open + it.finished }?.firstOrNull { it.id == selected }?.let {
        OccurrenceSheet(it, app, settings?.confirmCompletion != false) { selected = null }
    }
}

@Composable
private fun TaskCard(task: Task, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    Panel(onClick = onEdit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(task.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                    ModeTag(task.mode)
                }
                if (task.description.isNotEmpty()) Body(task.description)
                Body(
                    stringResource(
                        R.string.time_range, Formats.minuteOfDay(context, task.startMinute), Formats.minuteOfDay(context, task.endMinute),
                    ) + " · " + repeatText(task.schedule),
                )
                // The mode is the tag beside the title.
                Body(pluralStringResource(R.plurals.points, task.points, task.points))
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, stringResource(R.string.action_edit), tint = MaterialTheme.colorScheme.primary) }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete), tint = Accent.Danger) }
        }
    }
}

private enum class Picker { NONE, START, END, DATE }

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(taskId: Long, app: AppViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel("editor-$taskId") { EditorViewModel(it, taskId) }
    val state by model.state.collectAsStateWithLifecycle()
    var picker by rememberSaveable { mutableStateOf(Picker.NONE) }
    var choosingApps by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    // Clearing focus first keeps the keyboard from coming back when the picker closes.
    val pick = { which: Picker ->
        focus.clearFocus()
        picker = which
    }
    val leave = { if (state.changed) leaving = true else back() }
    val draft = state.draft
    LaunchedEffect(state.saved) {
        if (state.saved) {
            app.show(R.string.task_saved)
            back()
        }
    }
    BackHandler(enabled = state.changed) { leaving = true }
    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.discard_title),
            body = stringResource(R.string.discard_body),
            confirm = stringResource(R.string.discard_confirm),
            dismiss = stringResource(R.string.discard_keep),
            destructive = true,
            onDismiss = { leaving = false },
            onConfirm = {
                leaving = false
                back()
            },
        )
    }
    Page(stringResource(if (taskId == 0L) R.string.task_new else R.string.task_edit), leave) {
        if (state.loading) return@Page
        item {
            OutlinedTextField(
                value = draft.title,
                onValueChange = { text -> model.edit { it.copy(title = text.take(TaskEngine.MAX_TITLE)) } },
                label = { Text(stringResource(R.string.field_title)) },
                placeholder = { Text(stringResource(R.string.field_title_hint)) },
                isError = DraftError.TITLE_EMPTY in state.errors,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
        }
        item {
            OutlinedTextField(
                value = draft.description,
                onValueChange = { text -> model.edit { it.copy(description = text.take(TaskEngine.MAX_NOTE)) } },
                label = { Text(stringResource(R.string.field_description)) },
                modifier = Modifier.fillMaxWidth(), maxLines = 4,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ pick(Picker.START) }, Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.field_start, Formats.minuteOfDay(context, draft.startMinute)))
                }
                OutlinedButton({ pick(Picker.END) }, Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.field_end, Formats.minuteOfDay(context, draft.endMinute)))
                }
            }
        }
        if (draft.endMinute < draft.startMinute) item { Body(stringResource(R.string.ends_next_day)) }

        item { Section(stringResource(R.string.field_repeat)) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                weekDays().forEach { day ->
                    FilterChip(
                        selected = ScheduleSpec.contains(draft.repeatDays, day),
                        onClick = { model.edit { it.copy(repeatDays = it.repeatDays xor ScheduleSpec.bit(day)) } },
                        label = { Text(Formats.dayName(context, day)) },
                    )
                }
            }
        }
        if (draft.repeatDays == 0) {
            item {
                Panel {
                    Body(stringResource(R.string.once_hint))
                    OutlinedButton(onClick = { pick(Picker.DATE) }) {
                        Text(draft.onceDay?.let { Formats.fullDate(context, it) } ?: stringResource(R.string.field_date))
                    }
                }
            }
        }

        item { Section(stringResource(R.string.field_mode)) }
        item {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CommitmentMode.entries.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = draft.mode == mode, role = Role.RadioButton) { model.edit { it.copy(mode = mode) } }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = draft.mode == mode, onClick = null)
                        Column {
                            Text(stringResource(mode.label), style = MaterialTheme.typography.bodyLarge)
                            Body(stringResource(mode.explanation))
                        }
                    }
                }
            }
        }

        item {
            Panel {
                Text(pluralStringResource(R.plurals.reward, draft.reward, draft.reward), style = MaterialTheme.typography.bodyLarge)
                Body(stringResource(R.string.reward_hint))
            }
        }
        if (ReminderPolicy.hasDeadlineReminder(draft.schedule.durationMillis)) {
            item {
                ReminderChoice(
                    stringResource(R.string.field_reminder), stringResource(R.string.field_reminder_body), draft.reminderMinutes,
                ) { minutes -> model.edit { it.copy(reminderMinutes = minutes) } }
            }
        }
        item {
            SwitchRow(stringResource(R.string.field_restrict), draft.restrictApps, stringResource(R.string.field_restrict_body)) { on ->
                model.edit { it.copy(restrictApps = on) }
            }
        }
        if (draft.restrictApps) {
            item {
                Panel {
                    AppRuleRow(stringResource(R.string.field_apps_default), stringResource(R.string.field_apps_default_body), draft.customApps == null) {
                        model.edit { it.copy(customApps = null) }
                    }
                    AppRuleRow(stringResource(R.string.field_apps_custom), stringResource(R.string.field_apps_custom_body), draft.customApps != null) {
                        if (draft.customApps == null) {
                            model.edit { it.copy(customApps = emptySet()) }
                            choosingApps = true
                        }
                    }
                    draft.customApps?.let { chosen ->
                        OutlinedButton({ choosingApps = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.field_apps_choose, chosen.size))
                        }
                    }
                }
            }
        }
        item {
            SwitchRow(stringResource(R.string.field_confirm), draft.confirmCompletion, stringResource(R.string.field_confirm_body)) { on ->
                model.edit { it.copy(confirmCompletion = on) }
            }
        }

        if (state.errors.isNotEmpty() || state.conflict != null || state.failure != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val lines = state.errors.map { stringResource(it.label) } +
                        listOfNotNull(state.conflict?.let { conflictText(it) }, state.failure?.let { stringResource(it) })
                    lines.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }
        item {
            Button(onClick = model::save, enabled = !state.saving, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.task_save))
            }
        }
    }

    if (choosingApps) {
        AppPickerDialog(draft.customApps.orEmpty(), { choosingApps = false }) { chosen ->
            choosingApps = false
            model.edit { it.copy(customApps = chosen) }
        }
    }

    when (picker) {
        Picker.NONE -> Unit
        Picker.START -> TimeDialog(stringResource(R.string.pick_start), draft.startMinute, { picker = Picker.NONE }) { minute ->
            picker = Picker.NONE
            // Moving the start keeps the length, which is what people usually want.
            model.edit {
                it.copy(startMinute = minute, endMinute = (minute + it.schedule.durationMinutes) % ScheduleSpec.DAY_MINUTES)
            }
        }
        Picker.END -> TimeDialog(stringResource(R.string.pick_end), draft.endMinute, { picker = Picker.NONE }) { minute ->
            picker = Picker.NONE
            model.edit { it.copy(endMinute = minute) }
        }
        Picker.DATE -> {
            // The picker works in UTC, so whole days convert without any timezone shift.
            val date = rememberDatePickerState(initialSelectedDateMillis = draft.onceDay?.times(DAY_MILLIS))
            DatePickerDialog(
                onDismissRequest = { picker = Picker.NONE },
                confirmButton = {
                    TextButton(onClick = {
                        picker = Picker.NONE
                        date.selectedDateMillis?.let { millis -> model.edit { it.copy(onceDay = Math.floorDiv(millis, DAY_MILLIS)) } }
                    }) { Text(stringResource(R.string.action_ok)) }
                },
                dismissButton = { TextButton(onClick = { picker = Picker.NONE }) { Text(stringResource(R.string.action_cancel)) } },
            ) { DatePicker(date) }
        }
    }
}

@Composable
private fun AppRuleRow(title: String, body: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Body(body)
        }
    }
}

/** Installed apps that may be restricted, with their icons. Phone, settings and the like are never listed. */
@Composable
private fun AppPickerDialog(initial: Set<String>, dismiss: () -> Unit, confirm: (Set<String>) -> Unit) {
    val container = LocalContainer.current
    val apps by produceState<List<InstalledApp>?>(null) { value = container.apps.eligibleApps() }
    var chosen by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.apps_pick_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, label = { Text(stringResource(R.string.apps_search)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                val list = apps
                if (list == null) {
                    Body(stringResource(R.string.loading))
                } else {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(list.filter { it.label.contains(query.trim(), ignoreCase = true) }, key = { it.packageName }) { item ->
                            val on = item.packageName in chosen
                            Row(
                                Modifier.fillMaxWidth()
                                    .toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + item.packageName else chosen - item.packageName }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Checkbox(on, null)
                                AppIcon(item.packageName)
                                Text(item.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ confirm(chosen) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun conflictText(other: Task): String {
    val context = LocalContext.current
    return stringResource(
        R.string.error_conflict, other.title,
        Formats.minuteOfDay(context, other.startMinute), Formats.minuteOfDay(context, other.endMinute), repeatText(other.schedule),
    )
}
