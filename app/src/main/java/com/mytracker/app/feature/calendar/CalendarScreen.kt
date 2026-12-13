package com.mytracker.app.feature.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.R
import com.mytracker.app.core.database.*
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.feature.expenses.ChoiceField
import com.mytracker.app.feature.home.isOffline
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH)
private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private fun ActivityRow.hours(): String {
    val start = start() ?: return "All day"
    val end = end()
    val until = when {
        end == null -> ""
        end.toLocalDate() == start.toLocalDate() -> " – " + end.format(timeFormat)
        else -> " – " + end.format(dateFormat) + " " + end.format(timeFormat)
    }
    return start.format(timeFormat) + until
}

@Composable
internal fun CalendarScreen(controller: CalendarController, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsStateWithLifecycle()
    val draft = state.draft
    val selected = state.events.firstOrNull { it.id == state.selected }
    var prompt by rememberSaveable { mutableStateOf("") }
    val offline = isOffline()
    LaunchedEffect(controller) { controller.open() }
    fun back() {
        if (!state.busy) {
            if (draft != null) prompt = "discard" else controller.select(null)
        }
    }
    BackHandler(draft != null || selected != null, ::back)
    var choosingZone by rememberSaveable { mutableStateOf(false) }
    if (choosingZone && draft != null) {
        ZonePicker(modifier, { choosingZone = false }) { zone ->
            controller.change { it.copy(zone = zone) }
            choosingZone = false
        }
        return
    }
    key(draft?.id, state.selected) {
        LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                SectionTitle(when {
                    draft != null -> if (draft.original == null) "New activity" else "Edit activity"
                    selected != null -> "Activity"
                    else -> "Calendar"
                }, if (draft == null && selected == null) state.calendar?.name else null) {
                    if (draft != null || selected != null) IconButton(onClick = ::back, enabled = !state.busy) {
                        TrackerIcon(R.drawable.ic_back, "Back to calendar")
                    }
                }
            }
            if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (draft == null && state.error != null) item {
                Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                if (state.calendar == null) OutlinedButton(onClick = controller::open) { Text("Retry") }
            }
            when {
                draft != null -> {
                    item { EventFields(draft, controller::change, !state.busy) { choosingZone = true } }
                    item {
                        state.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 12.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        Button(onClick = controller::save, enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { ActionLabel(R.drawable.ic_check, "Save activity") }
                    }
                }
                selected != null -> {
                    item {
                        TrackerCard(highlighted = true) {
                            Text(selected.title, style = MaterialTheme.typography.headlineMedium)
                            ActionLabel(R.drawable.ic_calendar, selected.date().format(dateFormat))
                            Text(selected.hours(), style = MaterialTheme.typography.titleLarge)
                            selected.zone?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    item {
                        TrackerCard {
                            ActionLabel(R.drawable.ic_calendar, state.calendar?.name.orEmpty())
                            Text(selected.status.label, style = MaterialTheme.typography.titleMedium)
                            if (selected.location.isNotBlank()) Text(selected.location)
                            if (selected.notes.isNotBlank()) Text(selected.notes)
                            ActionLabel(R.drawable.ic_phone, "On this phone only")
                        }
                    }
                    item {
                        Button(onClick = controller::start, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                            ActionLabel(R.drawable.ic_edit, "Edit activity")
                        }
                        TextButton(onClick = { prompt = "delete" }, enabled = !state.busy,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()) { ActionLabel(R.drawable.ic_delete, "Delete activity") }
                    }
                }
                state.calendar != null -> {
                    item {
                        Button(onClick = controller::start, enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { ActionLabel(R.drawable.ic_add, "Add activity") }
                        Spacer(Modifier.height(12.dp))
                        ActionLabel(R.drawable.ic_phone, if (offline) "Offline · On this phone only" else "On this phone only")
                    }
                    if (state.events.isEmpty()) item {
                        TrackerCard {
                            IconTile(R.drawable.ic_calendar)
                            Text("No activities yet", style = MaterialTheme.typography.titleLarge)
                            Text("Add an appointment or an all-day plan.")
                        }
                    }
                    items(state.events, key = { it.id }) { row ->
                        Card(onClick = { controller.select(row.id) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                IconTile(when (row.status) {
                                    EventStatus.COMPLETED -> R.drawable.ic_check
                                    EventStatus.CANCELED -> R.drawable.ic_close
                                    else -> R.drawable.ic_calendar
                                })
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                                    Text(row.date().format(dateFormat), style = MaterialTheme.typography.bodyMedium)
                                    Text(row.hours() + (row.zone?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                                    Text(row.status.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                TrackerIcon(R.drawable.ic_chevron)
                            }
                        }
                    }
                }
            }
        }
    }
    if (prompt.isNotEmpty()) {
        val delete = prompt == "delete"
        AlertDialog(onDismissRequest = { prompt = "" },
            title = { Text(if (delete) "Delete activity?" else "Discard changes?") },
            text = { Text(if (delete) "This removes the activity from your calendar." else "Your edits will be lost.") },
            confirmButton = { TextButton(onClick = {
                prompt = ""
                if (delete) controller.delete() else controller.select(state.selected)
            }) { Text(if (delete) "Delete" else "Discard", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { prompt = "" }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventFields(draft: EventDraft, change: ((EventDraft) -> EventDraft) -> Unit, enabled: Boolean,
    chooseZone: () -> Unit) {
    var picker by rememberSaveable { mutableStateOf("") }
    var more by rememberSaveable { mutableStateOf(draft.notes.isNotEmpty() || draft.location.isNotEmpty()) }
    val width = Modifier.fillMaxWidth()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(draft.title, { text -> change { it.copy(title = text.take(120)) } },
            label = { Text("Activity title") }, singleLine = true, modifier = width, enabled = enabled)
        TrackerCard {
            ChoiceField("Status", draft.status.name, EventStatus.entries.map { it.name to it.label }, enabled) { value ->
                change { it.copy(status = EventStatus.valueOf(value)) }
            }
            Toggle("All day", draft.allDay, enabled) { value -> change { it.copy(allDay = value) } }
            PickerButton("Start date", draft.date.format(dateFormat), enabled) { picker = "date" }
            if (!draft.allDay) {
                PickerButton("Start time", draft.time.format(timeFormat), enabled) { picker = "time" }
                Toggle("End time", draft.hasEnd, enabled) { value -> change { it.copy(hasEnd = value) } }
                if (draft.hasEnd) {
                    PickerButton("End date", draft.endDate.format(dateFormat), enabled) { picker = "endDate" }
                    PickerButton("Ends at", draft.endTime.format(timeFormat), enabled) { picker = "endTime" }
                }
                PickerButton("Time zone", draft.zone, enabled, chooseZone)
            }
        }
        TextButton(onClick = { more = !more }) {
            ActionLabel(if (more) R.drawable.ic_close else R.drawable.ic_add, "Location and notes")
        }
        if (more) {
            OutlinedTextField(draft.location, { text -> change { it.copy(location = text.take(200)) } },
                label = { Text("Location") }, modifier = width, enabled = enabled)
            OutlinedTextField(draft.notes, { text -> change { it.copy(notes = text.take(1000)) } },
                label = { Text("Notes") }, modifier = width, enabled = enabled)
        }
    }
    when (picker) {
        "date", "endDate" -> {
            val start = picker == "date"
            val current = if (start) draft.date else draft.endDate
            val date = rememberDatePickerState(initialSelectedDateMillis = current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                yearRange = 1..9999)
            DatePickerDialog(onDismissRequest = { picker = "" }, confirmButton = {
                TextButton(onClick = {
                    date.selectedDateMillis?.let { millis ->
                        val next = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        change { if (start) it.move(next) else it.copy(endDate = next) }
                    }
                    picker = ""
                }, enabled = date.selectedDateMillis != null) { Text("Use date") }
            }, dismissButton = { TextButton(onClick = { picker = "" }) { Text("Cancel") } }) { DatePicker(date) }
        }
        "time", "endTime" -> {
            val start = picker == "time"
            val current = if (start) draft.time else draft.endTime
            val time = rememberTimePickerState(current.hour, current.minute, is24Hour = false)
            AlertDialog(onDismissRequest = { picker = "" }, title = { Text(if (start) "Start time" else "End time") },
                text = { Box(Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())) { TimeInput(time) } },
                confirmButton = { TextButton(onClick = {
                    val next = LocalTime.of(time.hour, time.minute)
                    change { if (!start) it.copy(endTime = next) else if (it.hasEnd) it.copy(time = next)
                        else it.copy(time = next, endTime = next.plusHours(1), endDate = it.date.atTime(next).plusHours(1).toLocalDate()) }
                    picker = ""
                }) { Text("Use time") } },
                dismissButton = { TextButton(onClick = { picker = "" }) { Text("Cancel") } })
        }
    }
}

@Composable
private fun ZonePicker(modifier: Modifier, close: () -> Unit, select: (String) -> Unit) {
    BackHandler(onBack = close)
    var query by rememberSaveable { mutableStateOf("") }
    val zones = remember { ZoneId.getAvailableZoneIds().filter { '/' in it || it == "UTC" }.sorted() }
    val matches = remember(query) {
        zones.filter { it.replace('_', ' ').contains(query.trim().replace('_', ' '), ignoreCase = true) }
    }
    LazyColumn(modifier.imePadding().padding(horizontal = 20.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            SectionTitle("Time zone") {
                IconButton(onClick = close) { TrackerIcon(R.drawable.ic_close, "Keep current time zone") }
            }
        }
        stickyHeader {
            Surface(color = MaterialTheme.colorScheme.background) {
                OutlinedTextField(query, { query = it }, label = { Text("Search city or zone") },
                    leadingIcon = { TrackerIcon(R.drawable.ic_search) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
        }
        if (matches.isEmpty()) item { Text("No matching time zones") }
        items(matches, key = { it }) { zone ->
            TextButton(onClick = { select(zone) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(zone, Modifier.weight(1f))
                TrackerIcon(R.drawable.ic_chevron)
            }
        }
    }
}

@Composable
private fun PickerButton(label: String, value: String, enabled: Boolean, open: () -> Unit) {
    OutlinedButton(onClick = open, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        TrackerIcon(R.drawable.ic_down)
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = enabled, modifier = Modifier.semantics {
            contentDescription = label
        })
    }
}
