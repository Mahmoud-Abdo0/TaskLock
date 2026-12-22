package com.tasklock.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tasklock.app.BuildConfig
import com.tasklock.app.R
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Translate
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.domain.CommitmentMode
import com.tasklock.app.restriction.InstalledApp
import com.tasklock.app.restriction.NotificationPolicy
import com.tasklock.app.system.AppLanguage
import com.tasklock.app.system.AppLocale
import com.tasklock.app.system.Formats
import com.tasklock.app.system.NotificationIssue
import com.tasklock.app.system.Notifier
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.Body
import com.tasklock.app.ui.Choice
import com.tasklock.app.ui.ConfirmDialog
import com.tasklock.app.ui.ListRow
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.Page
import com.tasklock.app.ui.Panel
import com.tasklock.app.ui.ReminderChoice
import com.tasklock.app.ui.Routes
import com.tasklock.app.ui.Section
import com.tasklock.app.ui.SwitchRow
import com.tasklock.app.ui.TimeDialog
import com.tasklock.app.ui.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** Opens a system screen, or the app's own details page on phones that lack it. */
private fun Context.openSettings(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        startActivity(appDetails(this))
    }
}

private fun appDetails(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private fun notificationSettings(context: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

@Composable
fun SettingsScreen(app: AppViewModel, open: (String) -> Unit) {
    val context = LocalContext.current
    val container = LocalContainer.current
    val activity = LocalActivity.current
    val settings = app.settings.collectAsStateWithLifecycle().value ?: return
    val status by app.status.collectAsStateWithLifecycle()
    var pickingReview by rememberSaveable { mutableStateOf(false) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    Page(stringResource(R.string.tab_settings)) {
        item { Section(stringResource(R.string.settings_general)) }
        item {
            Panel {
                Choice(
                    stringResource(R.string.settings_language), AppLanguage.entries, AppLocale.current(context),
                    { stringResource(if (it == AppLanguage.ARABIC) R.string.language_arabic else R.string.language_english) },
                    icon = Icons.Rounded.Translate,
                ) { language ->
                    if (language != AppLocale.current(context)) {
                        AppLocale.set(context, language)
                        // Channel names appear in Android's own settings and need the new language too.
                        container.scope.launch { container.notifier.updateChannels(container.settings.current()) }
                        activity?.recreate()
                    }
                }
                Choice(stringResource(R.string.settings_theme), ThemeChoice.entries, settings.theme, { stringResource(it.label) }, icon = Icons.Rounded.Palette) { value ->
                    app.updateSettings { it.copy(theme = value) }
                }
                Choice(
                    stringResource(R.string.settings_default_mode), CommitmentMode.entries, settings.defaultMode, { stringResource(it.label) },
                    icon = Icons.Rounded.Shield,
                ) { value -> app.updateSettings { it.copy(defaultMode = value) } }
                SwitchRow(stringResource(R.string.settings_confirm), settings.confirmCompletion, stringResource(R.string.settings_confirm_body), icon = Icons.Rounded.TaskAlt) { on ->
                    app.updateSettings { it.copy(confirmCompletion = on) }
                }
            }
        }
        item { Section(stringResource(R.string.settings_notifications)) }
        item {
            Panel {
                SwitchRow(stringResource(R.string.settings_sound), settings.soundOn, stringResource(R.string.settings_sound_body), icon = Icons.AutoMirrored.Rounded.VolumeUp) { on ->
                    app.updateSettings { it.copy(soundOn = on) }
                }
                SwitchRow(stringResource(R.string.settings_vibration), settings.vibrationOn, icon = Icons.Rounded.Vibration) { on ->
                    app.updateSettings { it.copy(vibrationOn = on) }
                }
                ReminderChoice(stringResource(R.string.settings_upcoming), stringResource(R.string.settings_upcoming_body), settings.upcomingMinutes) { minutes ->
                    app.updateSettings { it.copy(upcomingMinutes = minutes) }
                }
                status?.notificationIssues.orEmpty().forEach { IssueLine(stringResource(it.label)) }
                ListRow(
                    stringResource(R.string.settings_system_notifications), stringResource(R.string.settings_system_notifications_body),
                    icon = Icons.Rounded.Notifications,
                    onClick = {
                        val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, Notifier.taskChannelId(settings.soundOn, settings.vibrationOn))
                        val blocked = NotificationIssue.BLOCKED in status?.notificationIssues.orEmpty()
                        context.openSettings(if (blocked) notificationSettings(context) else channel)
                    },
                )
                SwitchRow(stringResource(R.string.settings_review), settings.reviewReminder, stringResource(R.string.settings_review_body), icon = Icons.Rounded.Nightlight) { on ->
                    app.updateSettings { it.copy(reviewReminder = on) }
                }
                if (settings.reviewReminder) {
                    ListRow(
                        stringResource(R.string.settings_review_time), Formats.minuteOfDay(context, settings.reviewMinute),
                        onClick = { pickingReview = true },
                    )
                }
            }
        }
        item { Section(stringResource(R.string.settings_restrictions)) }
        item {
            Panel {
                ListRow(stringResource(R.string.apps_title), stringResource(R.string.apps_subtitle), Icons.Rounded.Block, { open(Routes.APPS) })
                ListRow(
                    stringResource(R.string.permissions_title),
                    status?.let { stringResource(if (it.allRequiredGranted) R.string.permissions_all else R.string.permissions_missing) },
                    Icons.Rounded.VerifiedUser, { open(Routes.PERMISSIONS) },
                )
            }
        }
        item { Section(stringResource(R.string.settings_data)) }
        item {
            Panel {
                ListRow(stringResource(R.string.account_title), stringResource(R.string.account_subtitle), Icons.Rounded.Person, { open(Routes.ACCOUNT) })
                ListRow(stringResource(R.string.backup_title), stringResource(R.string.backup_subtitle), Icons.Rounded.Save, { open(Routes.BACKUP) })
                ListRow(stringResource(R.string.reset_title), stringResource(R.string.reset_subtitle), Icons.Rounded.Restore, { resetting = true })
            }
        }
        item {
            Panel {
                ListRow(stringResource(R.string.privacy_title), icon = Icons.Rounded.PrivacyTip, onClick = { open(Routes.PRIVACY) })
                ListRow(stringResource(R.string.about_title), icon = Icons.Rounded.Info, onClick = { open(Routes.ABOUT) })
            }
        }
    }
    if (pickingReview) {
        TimeDialog(stringResource(R.string.settings_review_time), settings.reviewMinute, { pickingReview = false }) { minute ->
            pickingReview = false
            app.updateSettings { it.copy(reviewMinute = minute) }
        }
    }
    if (resetting) {
        ConfirmDialog(
            stringResource(R.string.reset_title), stringResource(R.string.reset_body), stringResource(R.string.reset_confirm),
            destructive = true, onDismiss = { resetting = false },
        ) {
            resetting = false
            app.resetStatistics()
        }
    }
}

@Composable
private fun IssueLine(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Error, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PermissionsScreen(app: AppViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val status = app.status.collectAsStateWithLifecycle().value
    var disclosing by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        app.onResume()
        // Android stops showing its dialog after two refusals. Then only its settings page helps.
        if (!granted && activity != null && !activity.canAskAgain()) context.openSettings(notificationSettings(context))
    }
    Page(stringResource(R.string.permissions_title), back) {
        item { Body(stringResource(R.string.permissions_intro)) }
        if (status == null) return@Page
        item {
            PermissionCard(stringResource(R.string.perm_notifications), stringResource(R.string.perm_notifications_body), status.notificationsAllowed) {
                if (!status.notificationsAllowed) {
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.openSettings(notificationSettings(context))
                    }) { Text(stringResource(R.string.perm_allow)) }
                }
            }
        }
        item {
            PermissionCard(stringResource(R.string.perm_alarms), stringResource(R.string.perm_alarms_body), status.exactAlarms) {
                if (!status.exactAlarms && Build.VERSION.SDK_INT >= 31) {
                    Button(onClick = {
                        context.openSettings(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)),
                        )
                    }) { Text(stringResource(R.string.perm_allow)) }
                }
            }
        }
        item {
            PermissionCard(stringResource(R.string.perm_accessibility), stringResource(R.string.perm_accessibility_body), status.canRestrict) {
                when {
                    status.canRestrict -> {
                        OutlinedButton(onClick = { app.setConsent(false) }) { Text(stringResource(R.string.perm_accessibility_withdraw)) }
                    }
                    !status.accessibilityConsent ->
                        Button(onClick = { disclosing = true }) { Text(stringResource(R.string.perm_review_allow)) }
                    else -> {
                        if (status.accessibilityEnabled) IssueLine(stringResource(R.string.perm_accessibility_not_running))
                        Button(onClick = { context.openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                            Text(stringResource(R.string.perm_open_accessibility))
                        }
                        if (Build.VERSION.SDK_INT >= 33) {
                            Body(stringResource(R.string.perm_restricted_settings))
                            TextButton(onClick = { context.openSettings(appDetails(context)) }) { Text(stringResource(R.string.perm_app_info)) }
                        }
                    }
                }
            }
        }
        if (status.canRestrict) {
            item {
                PermissionCard(stringResource(R.string.perm_windows), stringResource(R.string.perm_windows_body), status.coversPopups) {
                    if (!status.coversPopups) {
                        Button(onClick = { disclosing = true }) { Text(stringResource(R.string.perm_review_allow)) }
                    }
                }
            }
        }
        item {
            PermissionCard(stringResource(R.string.perm_notification_access), stringResource(R.string.perm_notification_access_body), status.notificationAccess, optional = true) {
                if (!status.notificationAccess) {
                    Button(onClick = {
                        val component = NotificationPolicy.component(context).flattenToString()
                        val exact = if (Build.VERSION.SDK_INT >= 30) {
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
                        } else {
                            null
                        }
                        // Some phones lack the page for one app. The list of all apps is always there.
                        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        context.openSettings(exact?.takeIf { it.resolveActivity(context.packageManager) != null } ?: list)
                    }) { Text(stringResource(R.string.perm_allow)) }
                    if (Build.VERSION.SDK_INT >= 33) {
                        Body(stringResource(R.string.perm_restricted_settings))
                        TextButton(onClick = { context.openSettings(appDetails(context)) }) { Text(stringResource(R.string.perm_app_info)) }
                    }
                }
            }
        }
        item {
            PermissionCard(stringResource(R.string.perm_battery), stringResource(R.string.perm_battery_body), status.batteryUnrestricted, optional = true) {
                if (!status.batteryUnrestricted) {
                    OutlinedButton(onClick = { context.openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
                        Text(stringResource(R.string.perm_battery_open))
                    }
                }
            }
        }
        item { Section(stringResource(R.string.limits_title)) }
        item { Body(stringResource(R.string.limits_body)) }
    }
    if (disclosing) {
        ConfirmDialog(
            title = stringResource(R.string.disclosure_title), body = stringResource(R.string.disclosure_body),
            confirm = stringResource(R.string.disclosure_agree), dismiss = stringResource(R.string.disclosure_decline),
            onDismiss = { disclosing = false },
        ) {
            disclosing = false
            app.setConsent(true)
            if (status?.canRestrict != true) context.openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }
}

private fun Activity.canAskAgain() =
    Build.VERSION.SDK_INT >= 33 && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

@Composable
private fun PermissionCard(title: String, body: String, granted: Boolean, optional: Boolean = false, actions: @Composable () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Error, null,
                tint = when {
                    granted -> MaterialTheme.colorScheme.tertiary
                    optional -> MaterialTheme.colorScheme.outline
                    else -> MaterialTheme.colorScheme.error
                },
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        when {
                            granted -> R.string.perm_granted
                            optional -> R.string.perm_optional
                            else -> R.string.perm_missing
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        Body(body)
        actions()
    }
}

@Composable
fun AppsScreen(app: AppViewModel, open: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val settings = app.settings.collectAsStateWithLifecycle().value ?: return
    val status by app.status.collectAsStateWithLifecycle()
    val session by container.restriction.session.collectAsStateWithLifecycle()
    val apps by produceState<List<InstalledApp>?>(null) { value = container.apps.eligibleApps() }
    var query by rememberSaveable { mutableStateOf("") }
    val locked = session != null
    Page(stringResource(R.string.apps_title), back) {
        item { Body(stringResource(R.string.apps_intro)) }
        if (status?.canRestrict == false) {
            item {
                Panel {
                    IssueLine(stringResource(R.string.apps_not_enforced))
                    Button(onClick = { open(Routes.PERMISSIONS) }) { Text(stringResource(R.string.permissions_title)) }
                }
            }
        }
        if (locked) item { Panel { IssueLine(stringResource(R.string.apps_locked)) } }
        item {
            SwitchRow(stringResource(R.string.apps_all), settings.restrictAllApps, stringResource(R.string.apps_all_body), !locked) { on ->
                app.updateSettings { it.copy(restrictAllApps = on) }
            }
        }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, label = { Text(stringResource(R.string.apps_search)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
        }
        val list = apps
        if (list == null) {
            item { Body(stringResource(R.string.loading)) }
        } else {
            val shown = list.filter { it.label.contains(query.trim(), ignoreCase = true) }
            if (shown.isEmpty()) item { Body(stringResource(R.string.apps_none)) }
            items(shown, key = { it.packageName }) { item ->
                val restricted = if (settings.restrictAllApps) item.packageName !in settings.allowedApps else item.packageName in settings.restrictedApps
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon(item.packageName)
                    SwitchRow(item.label, restricted, enabled = !locked) { on ->
                        app.updateSettings {
                            if (it.restrictAllApps) {
                                it.copy(allowedApps = if (on) it.allowedApps - item.packageName else it.allowedApps + item.packageName)
                            } else {
                                it.copy(restrictedApps = if (on) it.restrictedApps + item.packageName else it.restrictedApps - item.packageName)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppIcon(packageName: String) {
    val packages = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching { packages.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    val image = icon
    if (image != null) Image(image, null, Modifier.size(36.dp)) else Icon(Icons.Rounded.Block, null, Modifier.size(36.dp))
}

@Composable
fun AboutScreen(back: () -> Unit) = Page(stringResource(R.string.about_title), back) {
    item { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium) }
    item { Body(stringResource(R.string.about_version, BuildConfig.VERSION_NAME)) }
    item { Body(stringResource(R.string.about_body)) }
    item { Section(stringResource(R.string.about_rules_title)) }
    item { Body(stringResource(R.string.about_rules)) }
    item { Section(stringResource(R.string.limits_title)) }
    item { Body(stringResource(R.string.limits_body)) }
}

@Composable
fun PrivacyScreen(back: () -> Unit) = Page(stringResource(R.string.privacy_title), back) {
    item { Body(stringResource(R.string.privacy_body)) }
}
