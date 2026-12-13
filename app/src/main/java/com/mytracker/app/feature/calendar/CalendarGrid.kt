package com.mytracker.app.feature.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.mytracker.app.core.database.ActivityRow
import com.mytracker.app.core.database.EventStatus
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.R
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class CalendarView(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year") }

internal fun monthCells(month: YearMonth): List<LocalDate?> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    return List(((offset + month.lengthOfMonth() + 6) / 7) * 7) { index ->
        (index - offset + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
    }
}

/** Clip to the displayed interval before counting. Never expand a multi-year event into individual dates. */
internal fun markerCounts(events: List<ActivityRow>, day: LocalDate, year: Boolean, filter: AgendaFilter, zone: ZoneId = agendaZone): List<Int> {
    val first = if (year) day.withDayOfYear(1) else day.withDayOfMonth(1)
    val last = if (year) day.withDayOfYear(day.lengthOfYear()) else day.withDayOfMonth(day.lengthOfMonth())
    val size = if (year) 12 else day.lengthOfMonth()
    val changes = IntArray(size + 1)
    fun index(value: LocalDate) = (if (year) value.monthValue else value.dayOfMonth) - 1
    for (event in events) {
        if (event.deletedAt != null || !filter.matches(event)) continue
        val start = event.agendaDate(zone)
        val end = event.endMillis?.let { Instant.ofEpochMilli(it - 1).atZone(zone).toLocalDate() } ?: start
        if (end < first || start > last) continue
        changes[index(maxOf(first, start))]++
        changes[index(minOf(last, end)) + 1]--
    }
    var count = 0
    return List(size) { count += changes[it]; count }
}

internal fun upcoming(rows: List<ActivityRow>, now: Instant, zone: ZoneId = agendaZone): List<ActivityRow> {
    val today = now.atZone(zone).toLocalDate()
    return rows.filter {
        it.deletedAt == null && it.status == EventStatus.SCHEDULED &&
            (it.startMillis?.let { start -> start >= now.toEpochMilli() } ?: (it.date() >= today))
    }.sortedWith(compareBy<ActivityRow> { it.agendaDate(zone) }.thenBy { it.startMillis }
        .thenBy { it.title }.thenBy { it.id }).take(3)
}

private val dayLabel = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
private val localTime = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

@Composable
internal fun UpcomingCard(events: List<ActivityRow>, now: Instant, zone: ZoneId = agendaZone, onOpen: (ActivityRow?) -> Unit) {
    val rows = remember(events, now, zone) { upcoming(events, now, zone) }
    TrackerCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Upcoming", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { onOpen(null) }) { TrackerIcon(R.drawable.ic_calendar, "Open calendar") }
        }
        if (rows.isEmpty()) Text("No upcoming activities", color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEachIndexed { index, event ->
            if (index > 0) HorizontalDivider()
            val date = event.agendaDate(zone)
            val label = if (date == now.atZone(zone).toLocalDate()) "Today" else date.format(shortDay)
            val time = event.start()?.withZoneSameInstant(zone)?.format(localTime) ?: "All day"
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onOpen(event) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(R.drawable.ic_calendar)
                Column(Modifier.weight(1f)) {
                    Text(event.title, style = MaterialTheme.typography.titleMedium)
                    Text("$label · $time", style = MaterialTheme.typography.bodyMedium)
                }
                TrackerIcon(R.drawable.ic_chevron)
            }
        }
    }
}

@Composable
internal fun CalendarGrid(state: CalendarState, controller: CalendarController, today: LocalDate) {
    val year = state.view == CalendarView.YEAR
    val counts = remember(state.events, state.filter, state.day, year, state.zone) {
        markerCounts(state.events, state.day, year, state.filter, state.zone)
    }
    if (year) {
        val columns = if (LocalDensity.current.fontScale >= 1.3f) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Month.values().toList().chunked(columns).forEach { months ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    months.forEach { month ->
                        val count = counts[month.value - 1]
                        val current = state.day.year == today.year && month == today.month
                        val label = month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                        val name = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                        Surface(onClick = { controller.show(state.day.withMonth(month.value), CalendarView.MONTH) },
                            modifier = Modifier.weight(1f).semantics { contentDescription = "$name ${state.day.year}, $count activities" },
                            color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(label, style = MaterialTheme.typography.titleMedium)
                                Text(if (count > 0) "$count" else "—", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            if (counts.any { it > 0 }) Text("Activities per month", style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        val cells = remember(state.day) { monthCells(YearMonth.from(state.day)) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxOf(maxWidth, 336.dp, 250.dp * LocalDensity.current.fontScale)
            Column(Modifier.horizontalScroll(rememberScrollState()).width(width)
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
                .padding(vertical = 8.dp)) {
                Row {
                    DayOfWeek.values().forEach { weekday ->
                        Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(weekday.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                cells.chunked(7).forEach { week ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        week.forEach { date ->
                            if (date == null) Spacer(Modifier.weight(1f))
                            else {
                                val count = counts[date.dayOfMonth - 1]
                                val selectedDay = date == state.day
                                val colors = MaterialTheme.colorScheme
                                val background = when {
                                    selectedDay -> colors.primary
                                    date == today -> colors.primaryContainer
                                    else -> colors.surface
                                }
                                val ink = if (selectedDay) colors.onPrimary else colors.onSurface
                                Surface(onClick = { controller.show(date, CalendarView.DAY) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                                        selected = selectedDay
                                        contentDescription = date.format(dayLabel) + (if (date == today) ", today" else "") + ", $count activities"
                                    }, color = background, contentColor = ink, shape = CircleShape) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyLarge)
                                        Row(Modifier.height(7.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            repeat(minOf(count, 3)) {
                                                Box(Modifier.size(5.dp).background(if (selectedDay) ink else colors.primary, CircleShape))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (counts.none { it > 0 }) Text("No matching activities", style = MaterialTheme.typography.bodyMedium)
}
