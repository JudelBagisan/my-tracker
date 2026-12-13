package com.mytracker.app.feature.calendar

import com.mytracker.app.core.database.ActivityRow
import com.mytracker.app.core.database.EventStatus
import java.time.*

internal val agendaZone: ZoneId = ZoneId.of("Asia/Manila")
internal fun ActivityRow.agendaDate(zone: ZoneId = agendaZone): LocalDate = start()?.withZoneSameInstant(zone)?.toLocalDate() ?: date()
internal fun LocalDate.monday(): LocalDate = minusDays(dayOfWeek.value - 1L)

data class AgendaFilter(val query: String = "", val status: EventStatus? = null, val allDay: Boolean? = null) {
    fun matches(event: ActivityRow): Boolean = (status == null || event.status == status) &&
        (allDay == null || (event.day != null) == allDay) &&
        (query.isBlank() || listOf(event.title, event.location, event.notes).any { it.contains(query.trim(), true) })
}

internal data class Slot(val event: ActivityRow, val start: Long, val end: Long, val overlap: Boolean = false)
internal data class AgendaDay(val day: LocalDate, val floating: List<ActivityRow>, val timed: List<Slot>)

/** Half-open intervals clipped to the displayed day. No-end events occupy a single instant. */
internal fun agenda(events: List<ActivityRow>, day: LocalDate, weekly: Boolean, filter: AgendaFilter, zone: ZoneId = agendaZone): List<AgendaDay> {
    val rows = events.filter(filter::matches)
    val first = if (weekly) day.monday() else day
    return List(if (weekly) 7 else 1) { index ->
        val date = first.plusDays(index.toLong())
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val floating = rows.filter { it.day == date.toString() }.sortedBy { it.title }
        val slots = rows.mapNotNull { row ->
            val from = row.startMillis ?: return@mapNotNull null
            val until = row.endMillis ?: (from + 1)
            if (from >= end || until <= start) null else Slot(row, maxOf(from, start), minOf(until, end))
        }.sortedWith(compareBy<Slot> { it.start }.thenBy { it.event.title }.thenBy { it.event.id })
        var previousEnd = Long.MIN_VALUE
        val marked = slots.mapIndexed { i, slot ->
            val overlap = previousEnd > slot.start || (slots.getOrNull(i + 1)?.start ?: Long.MAX_VALUE) < slot.end
            previousEnd = maxOf(previousEnd, slot.end)
            slot.copy(overlap = overlap)
        }
        AgendaDay(date, floating, marked)
    }
}
