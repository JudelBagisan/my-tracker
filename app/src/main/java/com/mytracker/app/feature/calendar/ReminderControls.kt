package com.mytracker.app.feature.calendar

import android.Manifest
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mytracker.app.R
import com.mytracker.app.core.database.*
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.notifications.ActivityAlarms
import com.mytracker.app.core.notifications.REMINDER_CHANNEL
import com.mytracker.app.feature.expenses.ChoiceField
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeLabel = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val whenLabel = DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a", Locale.ENGLISH)
private val presets = listOf(0, 5, 15, 30, 1440)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderControls(draft: EventDraft, change: ((EventDraft) -> EventDraft) -> Unit, enabled: Boolean) {
    val context = LocalContext.current
    val alarms = remember(context) { ActivityAlarms(context) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    var exact by remember { mutableStateOf(alarms.exactAllowed()) }
    var settingsError by remember { mutableStateOf(false) }
    var timePicker by rememberSaveable { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf(false) }
    val choice = draft.reminder
    fun set(option: ReminderSpec?) = change { it.copy(reminder = option) }
    fun enable() {
        blocked = !alarms.notificationsAllowed()
        if (!blocked) set(ReminderSpec())
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enable() else blocked = true
    }
    LifecycleResumeEffect(alarms, choice) {
        exact = alarms.exactAllowed()
        if (blocked || choice != null) blocked = !alarms.notificationsAllowed()
        onPauseOrDispose { }
    }
    fun settings(intent: Intent) {
        try { context.startActivity(intent) } catch (_: RuntimeException) { settingsError = true }
    }
    TrackerCard {
        Toggle("Remind me", choice != null, enabled) { on ->
            if (!on) {
                blocked = false
                set(null)
            } else {
                alarms.ensureChannel()
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else enable()
            }
        }
        if (blocked) {
            Text("Notifications are off. You can save without an alert or allow notifications and turn Remind me on.",
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = {
                val channel = context.getSystemService(android.app.NotificationManager::class.java)
                    .getNotificationChannel(REMINDER_CHANNEL)
                settings(if (channel?.importance == android.app.NotificationManager.IMPORTANCE_NONE)
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, REMINDER_CHANNEL)
                else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Notification settings") }
        }
        if (choice != null) {
            if (draft.allDay) PickerButton("All-day alert · Manila", choice.at.format(timeLabel), enabled) { timePicker = true }
            val options = listOf(0 to if (draft.allDay) "At selected time" else "At start",
                5 to "5 minutes before", 15 to "15 minutes before", 30 to "30 minutes before", 1440 to "1 day before")
                .map { it.first.toString() to it.second }
            val key = choice.minutes.toString()
            ChoiceField("Alert", key, options + (if (choice.minutes in presets) emptyList() else
                listOf(key to "$key minutes before")) + ("custom" to "Custom…"), enabled) { value ->
                if (value == "custom") custom = true else set(choice.copy(minutes = value.toInt()))
            }
            if (!exact && !blocked && Build.VERSION.SDK_INT >= 31) {
                Text("Approximate timing. Android may delay this alert.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { settings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    "package:${context.packageName}".toUri())) }) { Text("Allow exact alarms") }
            }
            if (timePicker) {
                val time = rememberTimePickerState(choice.at.hour, choice.at.minute, is24Hour = false)
                AlertDialog(onDismissRequest = { timePicker = false }, title = { Text("Manila time") },
                    text = { Box(Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) { TimeInput(time) } },
                    confirmButton = { TextButton(onClick = {
                        set(choice.copy(at = LocalTime.of(time.hour, time.minute)))
                        timePicker = false
                    }) { Text("Use time") } },
                    dismissButton = { TextButton(onClick = { timePicker = false }) { Text("Cancel") } })
            }
            if (custom) {
                var input by rememberSaveable { mutableStateOf("") }
                val minutes = input.toIntOrNull()?.takeIf { it > 0 }
                ModalBottomSheet(onDismissRequest = { custom = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        TrackerHeading("Custom reminder")
                        OutlinedTextField(input, { input = it.filter(Char::isDigit).take(9) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text("Minutes before") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { set(choice.copy(minutes = requireNotNull(minutes))); custom = false },
                            enabled = minutes != null, modifier = Modifier.fillMaxWidth()) { Text("Use offset") }
                    }
                }
            }
        }
        if (settingsError) Text("Open My Tracker in Android settings to change access.")
    }
}

@Composable
internal fun ReminderSummary(event: ActivityRow, reminder: ReminderRow) {
    val context = LocalContext.current
    val alarms = remember(context) { ActivityAlarms(context) }
    val whenText = Instant.ofEpochMilli(reminder.due).atZone(agendaZone).format(whenLabel)
    val label = when {
        reminder.timing == Timing.PAUSED -> "Reminder paused · Review the activity conflict"
        reminder.timing == Timing.EXPIRED -> "Reminder time passed"
        !reminder.validFor(event) -> "Updating reminder…"
        reminder.delivered -> "Reminder sent"
        reminder.timing == Timing.BLOCKED || !alarms.notificationsAllowed() -> "Alert unavailable · Check notification settings"
        reminder.timing == Timing.EXACT && !alarms.exactAllowed() -> "Exact access changed · Updating alert"
        reminder.timing == Timing.APPROXIMATE -> "Approximate · $whenText Manila"
        else -> "$whenText Manila"
    }
    ActionLabel(R.drawable.ic_reminder, label)
}
