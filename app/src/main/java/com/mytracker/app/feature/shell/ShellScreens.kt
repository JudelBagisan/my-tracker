package com.mytracker.app.feature.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mytracker.app.AppDestination
import com.mytracker.app.BuildConfig
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.sync.UploadState
import com.mytracker.app.core.sync.UploadPhase

@Composable
fun FeaturePlaceholder(destination: AppDestination, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        SectionTitle(stringResource(destination.label))
        TrackerCard {
            IconTile(destination.icon)
            Text("Something to look forward to", style = MaterialTheme.typography.titleLarge)
            Text(when(destination) {
                AppDestination.Calendar -> "Your plans and reminders will live here."
                AppDestination.Insights -> "Your spending patterns, at a glance."
                AppDestination.Shared -> "A space to track together."
                else -> "Your purchases, in one place."
            }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Coming soon", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun SettingsScreen(accountEmail: String, authMessage: String?, accountBusy: Boolean, signingOut: Boolean, onSignOut: () -> Unit,
    startDestination: String, pendingCount: Int, onStartDestinationChange: (String) -> Unit, modifier: Modifier = Modifier,
    upload: UploadState = UploadState(), retryUpload: () -> Unit = {}, settings: SettingsActions? = null) {
    var chooseStart by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        TrackerCard {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(R.drawable.ic_shared)
                Column(Modifier.weight(1f)) {
                    Text(settings?.data?.profile?.name?.takeIf { it.isNotBlank() } ?: "Your account", style = MaterialTheme.typography.titleMedium)
                    Text(accountEmail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            authMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { if ((settings?.data?.totalPending ?: pendingCount) == 0) confirmLogout = true else onSignOut() }, enabled = !accountBusy) {
                ActionLabel(R.drawable.ic_logout, if(signingOut) "Signing out…" else "Sign out")
            }
        }
        Text("Preferences", style = MaterialTheme.typography.titleLarge)
        Card(onClick = { chooseStart = true }, enabled = !accountBusy, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackerIcon(R.drawable.ic_home)
                Column(Modifier.weight(1f)) {
                    Text("Start screen", style = MaterialTheme.typography.titleMedium)
                    Text(startDestination, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TrackerIcon(R.drawable.ic_chevron)
            }
        }
        settings?.let { AccountPreferences(it, accountBusy) }
        TrackerCard {
            settings?.data?.totalPending?.takeIf { it > 0 }?.let { Text("$it unsynced changes on this phone") }
            ActionLabel(R.drawable.ic_phone, "Expense sync")
            Text(upload.label(pendingCount), style = MaterialTheme.typography.titleLarge)
            val calendarStatus = when (upload.activityPhase) {
                UploadPhase.CONFLICT -> "Review changes in Calendar"
                UploadPhase.FINISHED -> "Activities synced"
                UploadPhase.INVALID, UploadPhase.PAUSED, UploadPhase.AUTH -> "Calendar sync paused"
                UploadPhase.UPLOADING -> "Syncing activities…"
                UploadPhase.QUEUED, UploadPhase.MORE, UploadPhase.RETRYING -> "Calendar sync scheduled"
                else -> null
            }
            calendarStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            OutlinedButton(onClick = retryUpload, enabled = upload.phase != UploadPhase.UPLOADING) {
                ActionLabel(R.drawable.ic_refresh, if (pendingCount > 0) "Retry upload" else "Sync now")
            }
        }
        settings?.let { DeleteAccount(it, accountEmail, accountBusy, authMessage) }
        Text("My Tracker · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false }, title = { Text("Sign out?") },
        text = { Text("Signing out clears purchases and local activities on this phone. Synced purchases and activities return when you sign in online.") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; onSignOut() }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Stay signed in") } })
    if(chooseStart) AlertDialog(onDismissRequest = { chooseStart = false }, title = { Text("Start screen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Where would you like to start?", style = MaterialTheme.typography.bodyMedium)
                AppDestination.entries.forEach { destination ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = startDestination == destination.name,
                        enabled = !accountBusy, role = Role.RadioButton, onClick = { onStartDestinationChange(destination.name); chooseStart = false }),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TrackerIcon(destination.icon)
                        Text(stringResource(destination.label), Modifier.weight(1f))
                        RadioButton(selected = startDestination == destination.name, onClick = null)
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { chooseStart = false }) { Text("Close") } })
}
