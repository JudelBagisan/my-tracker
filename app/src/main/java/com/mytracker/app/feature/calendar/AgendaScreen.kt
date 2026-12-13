package com.mytracker.app.feature.calendar

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import com.mytracker.app.feature.home.reportingDate
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.mytracker.app.R
import com.mytracker.app.core.database.*
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.feature.expenses.ChoiceField
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateLabel = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH)
private val compactDate = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val hour = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
private fun local(millis: Long) = Instant.ofEpochMilli(millis).atZone(agendaZone)

internal fun LazyListScope.agendaItems(days: List<AgendaDay>, controller: CalendarController, state: CalendarState,
    offline: Boolean, phase: UploadPhase) {
    item { AgendaNavigation(state, controller) }
    item {
        Button(onClick = controller::start, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            ActionLabel(R.drawable.ic_add, "Add activity")
        }
        val status = when {
            offline -> "Offline"
            phase == UploadPhase.UPLOADING -> "Syncing…"
            phase == UploadPhase.RETRYING -> "Waiting to retry"
            phase == UploadPhase.AUTH -> "Sign in again to sync"
            phase == UploadPhase.INVALID -> "Change rejected · Saved locally"
            phase == UploadPhase.PAUSED -> "Sync paused · Tap refresh"
            else -> ""
        }
        val pending = if (state.pending.isEmpty()) "" else "${state.pending.size} pending"
        val message = listOf(status, pending).filter { it.isNotEmpty() }.joinToString(" · ")
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        if (state.filter != AgendaFilter()) {
            val summary = listOfNotNull(state.filter.query.takeIf { it.isNotBlank() }, state.filter.status?.label,
                state.filter.allDay?.let { if (it) "All day" else "Timed" }).joinToString(" · ")
            TextButton(onClick = { controller.filter(AgendaFilter()) }) { ActionLabel(R.drawable.ic_close, summary) }
        }
    }
    items(state.conflicts, key = { "review-" + it.phone.id }) { pair ->
        ActivityReview(pair, state.busy, controller::resolve)
    }
    if (state.view == CalendarView.MONTH || state.view == CalendarView.YEAR) {
        item { CalendarGrid(state, controller, reportingDate()) }
        return
    }
    if (state.events.isEmpty() && !state.weekly) {
        item { TrackerCard { TrackerHeading("No activities yet") } }
        return
    }
    for (day in days) {
        if (state.weekly) item {
            OutlinedButton(onClick = { controller.navigate(day.day, false) }, enabled = day.day.year in 1..9999,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(day.day.format(dateLabel), Modifier.weight(1f).semantics { heading() })
                TrackerIcon(R.drawable.ic_chevron)
            }
        }
        if (day.floating.isEmpty() && day.timed.isEmpty()) item {
            Text(if (state.filter == AgendaFilter()) "No activities" else "No matching activities",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (day.floating.isNotEmpty()) item { TimeHeading("All day") }
        items(day.floating, key = { "${day.day}-${it.id}" }) { event ->
            AgendaCard(event, null, false, state, controller)
        }
        val groups = day.timed.groupBy { local(it.start).hour }
        for ((start, slots) in groups) {
            if (!state.weekly) item { TimeHeading(LocalTime.of(start, 0).format(hour)) }
            items(slots, key = { "${day.day}-${it.event.id}" }) { slot ->
                val from = if (slot.start == slot.event.startMillis) local(slot.start).format(clock) else "From previous day"
                val until = when {
                    slot.event.endMillis == null -> ""
                    slot.event.endMillis > slot.end -> " – continues tomorrow"
                    local(slot.end).toLocalDate() > day.day -> " – midnight"
                    else -> " – " + local(slot.end).format(clock)
                }
                AgendaCard(slot.event, from + until, slot.overlap, state, controller)
            }
        }
    }
}

@Composable
private fun TimeHeading(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() })
        HorizontalDivider(Modifier.weight(1f))
    }
}

@Composable
private fun AgendaCard(event: ActivityRow, time: String?, overlap: Boolean, state: CalendarState, controller: CalendarController) {
    Card(onClick = { controller.select(event.id) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconTile(when (event.status) {
                EventStatus.COMPLETED -> R.drawable.ic_check
                EventStatus.CANCELED -> R.drawable.ic_close
                else -> R.drawable.ic_calendar
            })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(event.title, style = MaterialTheme.typography.titleMedium)
                time?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text(event.status.label + (if (overlap) " · Overlap" else "") +
                    (if (event.id in state.pending) " · Pending" else ""), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            TrackerIcon(R.drawable.ic_chevron)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgendaNavigation(state: CalendarState, controller: CalendarController) {
    var picker by rememberSaveable { mutableStateOf(false) }
    val date = state.day
    val first = date.monday()
    val last = first.plusDays(6)
    val mode = state.view
    val label = when (mode) {
        CalendarView.DAY -> date.format(dateLabel)
        CalendarView.WEEK -> first.format(if (first.year == last.year) compactDate else dateLabel) + " – " + last.format(dateLabel)
        CalendarView.MONTH -> date.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + date.year
        CalendarView.YEAR -> date.year.toString()
    }
    fun shift(amount: Long) = when (mode) {
        CalendarView.DAY -> date.plusDays(amount)
        CalendarView.WEEK -> date.plusWeeks(amount)
        CalendarView.MONTH -> date.plusMonths(amount)
        CalendarView.YEAR -> date.plusYears(amount)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CalendarView.entries.forEach { option ->
            FilterChip(selected = mode == option, onClick = { controller.show(date, option) },
                label = { Text(option.label) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { controller.show(shift(-1), mode) }, enabled = shift(-1).year >= 1) {
            TrackerIcon(R.drawable.ic_back, "Previous " + mode.label.lowercase())
        }
        TextButton(onClick = { picker = true }, modifier = Modifier.weight(1f)) { ActionLabel(R.drawable.ic_down, label) }
        IconButton(onClick = { controller.show(shift(1), mode) }, enabled = shift(1).year <= 9999) {
            TrackerIcon(R.drawable.ic_chevron, "Next " + mode.label.lowercase())
        }
        TextButton(onClick = { controller.navigate(LocalDate.now(agendaZone), false) }) { Text("Today") }
    }
    if (picker) {
        val selected = rememberDatePickerState(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), yearRange = 1..9999)
        DatePickerDialog(onDismissRequest = { picker = false }, confirmButton = {
            TextButton(enabled = selected.selectedDateMillis != null, onClick = {
                selected.selectedDateMillis?.let { controller.show(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate(), mode) }
                picker = false
            }) { Text("Use date") }
        }, dismissButton = { TextButton(onClick = { picker = false }) { Text("Cancel") } }) { DatePicker(selected) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgendaFilters(value: AgendaFilter, apply: (AgendaFilter) -> Unit) {
    var draft by remember { mutableStateOf<AgendaFilter?>(null) }
    IconButton(onClick = { draft = value }) { TrackerIcon(R.drawable.ic_filter, "Filter activities") }
    val filter = draft ?: return
    ModalBottomSheet(onDismissRequest = { draft = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle("Filter activities") {
                IconButton(onClick = { draft = null }) { TrackerIcon(R.drawable.ic_close, "Close filters") }
            }
            OutlinedTextField(filter.query, { draft = filter.copy(query = it.take(100)) },
                label = { Text("Title, location or notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            ChoiceField("Status", filter.status?.name.orEmpty(), listOf("" to "All statuses") +
                EventStatus.entries.map { it.name to it.label }, true) { name ->
                draft = filter.copy(status = EventStatus.entries.find { it.name == name })
            }
            ChoiceField("Time", filter.allDay.toString(), listOf("null" to "Any time", "true" to "All day", "false" to "Timed"), true) {
                draft = filter.copy(allDay = it.toBooleanStrictOrNull())
            }
            Button(onClick = { apply(filter.copy(query = filter.query.trim())); draft = null },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Apply") }
            TextButton(onClick = { draft = AgendaFilter() }) { Text("Reset filters") }
        }
    }
}

@Composable
internal fun ActivityReview(pair: ActivityConflict, busy: Boolean, resolve: (ActivityConflict, Resolution) -> Unit) {
    var open by remember(pair) { mutableStateOf(false) }
    var choice by remember(pair) { mutableStateOf<Resolution?>(null) }
    TrackerCard(highlighted = true) {
        ActionLabel(R.drawable.ic_info, "Changed on two devices")
        Text(pair.phone.title, style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { open = true }, enabled = !busy) { Text("Review changes") }
    }
    val copy = pair.cloud.deletedAt != null && pair.phone.deletedAt == null
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Compare activities") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((label, row) in listOf("This phone" to pair.phone, "Cloud" to pair.cloud)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(if (row.deletedAt != null) "Deleted" else row.status.label)
                Text(row.title)
                Text(row.date().format(dateLabel) + " · " + row.hours() + (row.zone?.let { " · $it" } ?: ""))
                if (row.location.isNotBlank()) Text(row.location)
                if (row.notes.isNotBlank()) Text(row.notes)
                HorizontalDivider()
            }
            if (pair.cloud.deletedAt == null || copy) OutlinedButton(onClick = { choice = Resolution.PHONE }) {
                Text(if (copy) "Save phone copy as new" else if (pair.phone.deletedAt != null) "Keep deletion" else "Keep phone version")
            }
            OutlinedButton(onClick = { choice = Resolution.CLOUD }) { Text("Use cloud version") }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } })
    choice?.let { selected ->
        val prompt = when {
            selected == Resolution.CLOUD -> "Discard this phone’s edits and use the cloud version?"
            copy -> "Create a new activity and keep the original deleted?"
            pair.phone.deletedAt != null -> "Delete the updated cloud activity?"
            else -> "Replace the cloud version with this phone’s edits?"
        }
        AlertDialog(onDismissRequest = { choice = null }, title = { Text("Confirm choice") }, text = { Text(prompt) },
            confirmButton = { TextButton(onClick = {
                open = false
                choice = null
                resolve(pair, selected)
            }, enabled = !busy) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { choice = null }) { Text("Cancel") } })
    }
}
