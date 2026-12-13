package com.mytracker.app.feature.shell

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mytracker.app.R
import com.mytracker.app.core.database.*
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.notifications.ActivityAlarms
import com.mytracker.app.feature.calendar.PickerButton
import com.mytracker.app.feature.calendar.Toggle
import com.mytracker.app.feature.calendar.ZonePicker

class SettingsActions(
    val data: LocalDataState,
    val save: (Profile) -> Unit,
    val display: (Appearance, Boolean) -> Unit,
    val delete: (String, String) -> Unit,
)

@Composable
internal fun AccountPreferences(actions: SettingsActions, busy: Boolean) {
    val data = actions.data
    val context = LocalContext.current
    val alarms = remember(context) { ActivityAlarms(context) }
    var timing by remember { mutableStateOf("") }
    LifecycleResumeEffect(alarms) {
        timing = when {
            !alarms.notificationsAllowed() -> "Notifications off"
            alarms.exactAllowed() -> "Notifications on · Exact timing"
            else -> "Notifications on · Approximate timing"
        }
        onPauseOrDispose { }
    }
    var profile by remember(data.accountId) { mutableStateOf<Profile?>(null) }
    var theme by remember { mutableStateOf(false) }
    TrackerCard {
        TextButton({ profile = data.profile }, enabled = !busy) {
            ActionLabel(R.drawable.ic_edit, "Profile · " + data.profile.zone)
        }
        TextButton({ theme = true }, enabled = !busy) {
            ActionLabel(R.drawable.ic_eye, "Theme · " + data.appearance.name)
        }
        HorizontalDivider()
        ActionLabel(R.drawable.ic_lock, "Privacy")
        Toggle("Block screenshots and previews", data.privacy, !busy) {
            actions.display(data.appearance, it)
        }
        HorizontalDivider()
        ActionLabel(R.drawable.ic_reminder, "Reminders")
        Text(timing, style = MaterialTheme.typography.bodyMedium)
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        var unavailable by remember { mutableStateOf(false) }
        TextButton({
            try {
                context.startActivity(intent)
            } catch (_: android.content.ActivityNotFoundException) {
                unavailable = true
            }
        }) { Text("Notification settings") }
        if (unavailable) Text("Open Settings → Apps → My Tracker → Notifications.")
    }
    if (theme) AlertDialog(onDismissRequest = { theme = false }, title = { Text("Theme") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Appearance.entries.forEach { mode ->
                    val selected = data.appearance == mode
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(
                        selected = selected, role = Role.RadioButton, enabled = !busy, onClick = {
                            actions.display(mode, data.privacy)
                            theme = false
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Text(mode.name, Modifier.weight(1f))
                        RadioButton(selected, onClick = null)
                    }
                }
            }
        }, confirmButton = { TextButton({ theme = false }) { Text("Close") } })
    profile?.let { draft ->
        var zones by remember { mutableStateOf(false) }
        if (zones) Dialog({ zones = false }) {
            Surface(shape = MaterialTheme.shapes.large) {
                ZonePicker(Modifier.fillMaxWidth().fillMaxHeight(0.85f), { zones = false }) {
                    profile = draft.copy(zone = it)
                    zones = false
                }
            }
        } else AlertDialog(onDismissRequest = { profile = null }, title = { Text("Profile") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft.name, { if (it.length <= 80) profile = draft.copy(name = it) },
                        label = { Text("Display name") }, singleLine = true,
                        supportingText = { Text("Visible to people you share with") })
                    PickerButton("Time zone", draft.zone, !busy) { zones = true }
                    Text("Used for reports and new events. All-day alerts use Manila time.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton({ actions.save(draft.copy(name = draft.name.trim())); profile = null },
                    enabled = !busy && draft != data.profile) { Text("Save online") }
            },
            dismissButton = { TextButton({ profile = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun DeleteAccount(actions: SettingsActions, email: String, busy: Boolean, message: String?) {
    var attempted by remember(actions.data.accountId) { mutableStateOf(false) }
    LaunchedEffect(attempted, busy, message) {
        if (attempted && !busy && message == null) attempted = false
    }
    if (attempted && !busy && message != null) AlertDialog(onDismissRequest = { attempted = false },
        title = { Text("Check account deletion") }, text = { Text(message) },
        confirmButton = { TextButton({ attempted = false }) { Text("Close") } })
    var open by remember(actions.data.accountId) { mutableStateOf(false) }
    val pending = actions.data.totalPending
    TextButton({ open = true }, enabled = !busy && email.isNotBlank(), colors = ButtonDefaults.textButtonColors(
        contentColor = MaterialTheme.colorScheme.error)) {
        ActionLabel(R.drawable.ic_delete, "Delete account")
    }
    if (attempted && busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!open) return
    Dialog(onDismissRequest = { open = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            DeletionForm(email, pending, busy, cancel = { open = false }) { password, confirmation ->
                attempted = true
                actions.delete(password, confirmation)
                open = false
            }
        }
    }
}

@Composable
internal fun DeletionForm(email: String, pending: Int, busy: Boolean, cancel: () -> Unit,
    delete: (String, String) -> Unit) {
    // Never save credentials in a Bundle, preferences or ViewModel state.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val mask = remember { PasswordVisualTransformation() }
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (pending > 0) "Unsynced changes" else "Delete account permanently?",
            style = MaterialTheme.typography.headlineSmall)
        if (pending > 0) {
            Text("Sync or resolve $pending changes, including any recovery drafts, before deleting.")
        } else {
            Text(email, style = MaterialTheme.typography.titleMedium)
            Text("Your profile, personal data and collections with no other members will be erased. This cannot be undone.")
            Text("Transfer collections with members to an editor in Shared → Members first. Shared entries and exported files remain.")
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Current password") }, visualTransformation = mask,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            OutlinedTextField(confirmation, { confirmation = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Type DELETE") })
            Button({ delete(password, confirmation) }, Modifier.fillMaxWidth(),
                enabled = !busy && confirmation == "DELETE" && password.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)) {
                Text("Delete permanently")
            }
        }
        TextButton(cancel, Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}
