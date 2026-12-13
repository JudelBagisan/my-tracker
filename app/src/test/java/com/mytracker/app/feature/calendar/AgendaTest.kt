package com.mytracker.app.feature.calendar

import com.mytracker.app.core.database.EventStatus
import java.time.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class AgendaTest {
    private val date = LocalDate.of(2026, 12, 31)
    private val draft = EventDraft(UUID.randomUUID().toString(), title = "Shift", date = date,
        time = LocalTime.of(23, 30), hasEnd = true)
    private fun event() = draft.copy(id = UUID.randomUUID().toString())

    @Test fun accountZoneMovesTimedEventsOnly() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val timed = draft.record()
        val allDay = event().copy(allDay = true).record()
        assertEquals(date.plusDays(1), timed.agendaDate(tokyo))
        assertEquals(date, allDay.agendaDate(tokyo))
        val rows = listOf(timed, allDay)
        assertTrue(agenda(rows, date, false, AgendaFilter(), tokyo).single().timed.isEmpty())
        assertEquals(1, markerCounts(rows, date, false, AgendaFilter(), tokyo).last())
        val csv = com.mytracker.app.feature.export.activityCsv(rows, date..date, AgendaFilter(), emptySet(), zone = tokyo)
        assertEquals(1, csv.rows.size)
        assertEquals("Yes", csv.rows.single()[2])
    }

    @Test fun boundaries() {
        val overnight = draft.record()
        val midnight = event().copy(endTime = LocalTime.MIDNIGHT).record()
        val holiday = event().copy(allDay = true, date = date.plusDays(1)).record()
        val week = agenda(listOf(overnight, midnight, holiday), date, true, AgendaFilter())
        assertEquals(LocalDate.of(2026, 12, 28), week.first().day)
        assertEquals(7, week.size)
        assertEquals(2, week[3].timed.size)
        assertTrue(week[3].timed.all { it.overlap })
        assertEquals(overnight, week[4].timed.single().event)
        assertFalse(week[4].timed.single().overlap)
        assertEquals(holiday, week[4].floating.single())
        assertEquals(week[4], agenda(listOf(overnight, midnight, holiday), date.plusDays(1), false, AgendaFilter()).single())
    }

    @Test fun filtersAndZones() {
        val foreign = event().copy(zone = "America/New_York", location = "Lobby", status = EventStatus.CANCELED).record()
        assertEquals(date.plusDays(1), foreign.agendaDate())
        val filtered = agenda(listOf(foreign, draft.record()), date, true, AgendaFilter("LOBBY", EventStatus.CANCELED, false))
        assertEquals(foreign, filtered.flatMap { it.timed }.single().event)
        assertTrue(agenda(listOf(foreign), date, false, AgendaFilter()).single().timed.isEmpty())
        val adjacent = event().copy(date = date.plusDays(1), time = draft.endTime, hasEnd = false).record()
        assertFalse(agenda(listOf(draft.record(), adjacent), adjacent.date(), false, AgendaFilter()).single().timed.any { it.overlap })
    }
}
