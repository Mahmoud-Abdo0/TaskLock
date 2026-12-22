package com.tasklock.app.ui.screens

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tasklock.app.AppContainer
import com.tasklock.app.R
import com.tasklock.app.data.AccountRepository
import com.tasklock.app.data.AccountResult
import com.tasklock.app.data.BackupCipher
import com.tasklock.app.data.BackupData
import com.tasklock.app.data.InvalidBackupException
import com.tasklock.app.data.TaskRunningException
import com.tasklock.app.data.WrongPasswordException
import com.tasklock.app.system.Formats
import com.tasklock.app.ui.AppViewModel
import com.tasklock.app.ui.Body
import com.tasklock.app.ui.ConfirmDialog
import com.tasklock.app.ui.LocalContainer
import com.tasklock.app.ui.Page
import com.tasklock.app.ui.Panel
import com.tasklock.app.ui.PasswordField
import com.tasklock.app.ui.Section
import com.tasklock.app.ui.containerViewModel
import com.tasklock.app.ui.label
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

data class BackupUiState(
    val busy: Boolean = false,
    /** File contents that are ready and wait for the user to choose where to save them. */
    val toSave: ByteArray? = null,
    val encrypted: Boolean = true,
    /** An encrypted file waiting for its password. */
    val toUnlock: ByteArray? = null,
    val preview: BackupData? = null,
    @param:StringRes val message: Int? = null,
    val isError: Boolean = false,
)

class BackupViewModel(private val container: AppContainer) : ViewModel() {
    private val mutable = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = mutable

    fun prepareBackup(password: String) = work {
        val bytes = container.backup.createEncrypted(password)
        mutable.update { it.copy(toSave = bytes, encrypted = true) }
    }

    fun prepareExport() = work {
        val bytes = container.backup.createExport()
        mutable.update { it.copy(toSave = bytes, encrypted = false) }
    }

    fun write(context: Context, uri: Uri?) = work {
        val bytes = mutable.value.toSave
        mutable.update { it.copy(toSave = null) }
        if (uri == null || bytes == null) return@work
        withContext(Dispatchers.IO) {
            // "wt" truncates, so replacing a longer file leaves no old bytes behind.
            (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No stream")).use { it.write(bytes) }
        }
        mutable.update { it.copy(message = R.string.backup_saved) }
    }

    fun load(context: Context, uri: Uri?) {
        if (uri == null) return
        work {
            val bytes = withContext(Dispatchers.IO) {
                (context.contentResolver.openInputStream(uri) ?: throw IOException("No stream")).use { input ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(chunk)
                        if (count < 0) break
                        buffer.write(chunk, 0, count)
                        if (buffer.size() > MAX_FILE) throw InvalidBackupException("File too large")
                    }
                    buffer.toByteArray()
                }
            }
            if (BackupCipher.isEncrypted(bytes)) {
                mutable.update { it.copy(toUnlock = bytes) }
            } else {
                val data = container.backup.read(bytes, null)
                mutable.update { it.copy(preview = data) }
            }
        }
    }

    fun unlock(password: String) = work {
        val bytes = mutable.value.toUnlock ?: return@work
        val data = container.backup.read(bytes, password)
        mutable.update { it.copy(toUnlock = null, preview = data) }
    }

    fun restore() = work {
        val data = mutable.value.preview ?: return@work
        mutable.update { it.copy(preview = null) }
        container.coordinator.restore(data)
        mutable.update { it.copy(message = R.string.restore_done) }
    }

    fun cancel() = mutable.update { it.copy(toUnlock = null, preview = null) }

    private fun work(block: suspend () -> Unit) {
        mutable.update { it.copy(busy = true, message = null, isError = false) }
        viewModelScope.launch {
            val error = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: WrongPasswordException) {
                R.string.backup_wrong_password
            } catch (_: InvalidBackupException) {
                R.string.backup_invalid
            } catch (_: TaskRunningException) {
                R.string.backup_task_running
            } catch (e: Exception) {
                Log.e("TaskLock", "Backup operation failed", e)
                R.string.backup_failed
            }
            mutable.update { if (error == null) it.copy(busy = false) else it.copy(busy = false, message = error, isError = true) }
        }
    }

    private companion object {
        const val MAX_FILE = 64 * 1024 * 1024
    }
}

@Composable
fun BackupScreen(app: AppViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val model = containerViewModel { BackupViewModel(it) }
    val state by model.state.collectAsStateWithLifecycle()
    var askingPassword by rememberSaveable { mutableStateOf(false) }
    var confirmingExport by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { model.write(context, it) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { model.load(context, it) }

    Page(stringResource(R.string.backup_title), back) {
        item { Body(stringResource(R.string.backup_intro)) }
        if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.message?.let { message ->
            item {
                Text(
                    stringResource(message), style = MaterialTheme.typography.bodyLarge,
                    color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        if (state.toSave != null) {
            item {
                Panel {
                    Text(stringResource(R.string.backup_ready), style = MaterialTheme.typography.titleMedium)
                    Button(onClick = {
                        val extension = if (state.encrypted) "tlbackup" else "json"
                        save.launch("TaskLock-${LocalDate.now()}.$extension")
                    }) { Text(stringResource(R.string.backup_choose_place)) }
                }
            }
        }
        item {
            Panel {
                Section(stringResource(R.string.backup_encrypted))
                Body(stringResource(R.string.backup_encrypted_body))
                Button(onClick = { askingPassword = true }, enabled = !state.busy) { Text(stringResource(R.string.backup_create)) }
            }
        }
        item {
            Panel {
                Section(stringResource(R.string.export_title))
                Body(stringResource(R.string.export_body))
                OutlinedButton(onClick = { confirmingExport = true }, enabled = !state.busy) { Text(stringResource(R.string.export_create)) }
            }
        }
        item {
            Panel {
                Section(stringResource(R.string.restore_title))
                Body(stringResource(R.string.restore_body))
                OutlinedButton(onClick = { choose.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text(stringResource(R.string.restore_choose)) }
            }
        }
    }

    if (askingPassword) {
        NewPasswordDialog(stringResource(R.string.backup_password_title), stringResource(R.string.backup_password_body), { askingPassword = false }) {
            askingPassword = false
            model.prepareBackup(it)
        }
    }
    if (confirmingExport) {
        ConfirmDialog(
            stringResource(R.string.export_title), stringResource(R.string.export_warning), stringResource(R.string.export_create),
            onDismiss = { confirmingExport = false },
        ) {
            confirmingExport = false
            model.prepareExport()
        }
    }
    if (state.toUnlock != null && !state.busy) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = model::cancel,
            title = { Text(stringResource(R.string.restore_password_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.isError) state.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    PasswordField(password, stringResource(R.string.field_password)) { password = it }
                }
            },
            confirmButton = {
                TextButton(enabled = password.isNotEmpty(), onClick = { model.unlock(password) }) { Text(stringResource(R.string.action_continue)) }
            },
            dismissButton = { TextButton(onClick = model::cancel) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    state.preview?.let { data ->
        ConfirmDialog(
            title = stringResource(R.string.restore_confirm_title),
            body = stringResource(
                R.string.restore_confirm_body, Formats.dateTime(context, data.createdAt), data.tasks.count { it.deletedAt == null },
                data.occurrences.count { it.state.isFinal }, data.profile.balance,
            ),
            confirm = stringResource(R.string.restore_confirm), destructive = true,
            onDismiss = model::cancel, onConfirm = model::restore,
        )
    }
}

@Composable
private fun NewPasswordDialog(title: String, body: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Deliberately not saved across process death: passwords must not reach the saved state.
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val tooShort = password.length < AccountRepository.MIN_PASSWORD
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                PasswordField(password, stringResource(R.string.field_password)) { password = it }
                PasswordField(repeat, stringResource(R.string.field_password_repeat)) { repeat = it }
                if (password.isNotEmpty() && tooShort) Text(stringResource(R.string.account_weak_password), color = MaterialTheme.colorScheme.error)
                if (repeat.isNotEmpty() && repeat != password) Text(stringResource(R.string.passwords_differ), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !tooShort && password == repeat, onClick = { onConfirm(password) }) { Text(stringResource(R.string.action_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private enum class AccountDialog { NONE, NAME, PASSWORD, DELETE }

@Composable
fun AccountScreen(app: AppViewModel, back: () -> Unit) {
    val account = LocalContainer.current.account
    val username by account.username.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableStateOf(AccountDialog.NONE) }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun reset() {
        dialog = AccountDialog.NONE
        name = ""
        password = ""
        repeat = ""
        current = ""
        error = null
    }

    fun submit(action: suspend () -> AccountResult) {
        busy = true
        error = null
        scope.launch {
            try {
                val result = action()
                if (result == AccountResult.OK) {
                    reset()
                    app.show(R.string.account_saved)
                } else {
                    error = result.label
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TaskLock", "Account change failed", e)
                error = R.string.error_generic
            } finally {
                busy = false
            }
        }
    }

    Page(stringResource(R.string.account_title), back) {
        item { Body(stringResource(R.string.account_intro)) }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        val existing = username
        if (existing == null) {
            item {
                Panel {
                    NameField(name) { name = it }
                    PasswordField(password, stringResource(R.string.field_password)) { password = it }
                    PasswordField(repeat, stringResource(R.string.field_password_repeat)) { repeat = it }
                    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                    if (repeat.isNotEmpty() && repeat != password) {
                        Text(stringResource(R.string.passwords_differ), color = MaterialTheme.colorScheme.error)
                    }
                    Button(enabled = !busy && password == repeat, onClick = { submit { account.create(name, password) } }) {
                        Text(stringResource(R.string.account_create))
                    }
                }
            }
        } else {
            item {
                Panel {
                    Text(existing, style = MaterialTheme.typography.titleLarge)
                    OutlinedButton({ dialog = AccountDialog.NAME }) { Text(stringResource(R.string.account_change_name)) }
                    OutlinedButton({ dialog = AccountDialog.PASSWORD }) { Text(stringResource(R.string.account_change_password)) }
                    TextButton({ dialog = AccountDialog.DELETE }) {
                        Text(stringResource(R.string.account_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (dialog != AccountDialog.NONE) {
        val title = when (dialog) {
            AccountDialog.NAME -> R.string.account_change_name
            AccountDialog.PASSWORD -> R.string.account_change_password
            else -> R.string.account_delete
        }
        AlertDialog(
            onDismissRequest = { if (!busy) reset() },
            title = { Text(stringResource(title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dialog == AccountDialog.DELETE) Text(stringResource(R.string.account_delete_body))
                    if (dialog == AccountDialog.NAME) NameField(name) { name = it }
                    PasswordField(current, stringResource(R.string.field_current_password)) { current = it }
                    if (dialog == AccountDialog.PASSWORD) {
                        PasswordField(password, stringResource(R.string.field_new_password)) { password = it }
                        PasswordField(repeat, stringResource(R.string.field_password_repeat)) { repeat = it }
                    }
                    if (repeat.isNotEmpty() && repeat != password) {
                        Text(stringResource(R.string.passwords_differ), color = MaterialTheme.colorScheme.error)
                    }
                    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && password == repeat, onClick = {
                    submit {
                        when (dialog) {
                            AccountDialog.NAME -> account.changeUsername(current, name)
                            AccountDialog.PASSWORD -> account.changePassword(current, password)
                            else -> account.delete(current)
                        }
                    }
                }) { Text(stringResource(if (dialog == AccountDialog.DELETE) R.string.account_delete else R.string.action_save)) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = ::reset) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.take(30)) }, label = { Text(stringResource(R.string.field_username)) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
    )
}
