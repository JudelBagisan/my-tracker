package com.mytracker.app.feature.calendar

import com.mytracker.app.core.database.EventStatus
import java.time.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CalendarGridTest {
    private val id = UUID.randomUUID().toString()
    private val leap = LocalDate.of(2028, 2, 29)
    private val trip = EventDraft(id, title = "Trip", date = leap, time = LocalTime.of(23, 30), hasEnd = true)

    @Test fun mondayGrid() {
        for (year in listOf(1900, 2000, 2026, 2028, 2100)) for (month in 1..12) {
            val ym = YearMonth.of(year, month)
            val cells = monthCells(ym)
            assertEquals(0, cells.size % 7)
            assertEquals(ym.lengthOfMonth(), cells.filterNotNull().size)
            assertEquals(ym.atDay(1).dayOfWeek.value - 1, cells.indexOf(ym.atDay(1)))
            assertEquals(ym.atEndOfMonth(), cells.filterNotNull().last())
        }
    }

    @Test fun overnightAndFilters() {
        val rows = listOf(trip.record(), trip.copy(allDay = true, title = "Leave").record())
        assertEquals(2, markerCounts(rows, leap, false, AgendaFilter()).last())
        assertEquals(1, markerCounts(rows, leap.plusDays(1), false, AgendaFilter()).first())
        assertEquals(listOf(2, 1), markerCounts(rows, leap, true, AgendaFilter()).slice(1..2))
        assertEquals(listOf(1, 0), markerCounts(rows, leap, true, AgendaFilter("Leave")).slice(1..2))
        val midnight = trip.copy(endTime = LocalTime.MIDNIGHT).record()
        assertEquals(0, markerCounts(listOf(midnight), leap.plusDays(1), false, AgendaFilter()).sum())
        val december = trip.move(LocalDate.of(2027, 12, 31)).record()
        assertEquals(1, markerCounts(listOf(december), leap, true, AgendaFilter()).first())
    }

    @Test fun nextThreeScheduled() {
        val now = leap.atTime(12,0).atZone(agendaZone).toInstant()
        val all = trip.copy(allDay = true, title = "All day").record()
        val rows = listOf(trip.copy(status = EventStatus.CANCELED).record(), trip.record(),
            trip.copy(time = LocalTime.of(8, 0)).record(), all, trip.move(leap.plusDays(2)).record(),
            trip.move(leap.plusDays(1)).copy(title = "Tomorrow").record())
        assertEquals(listOf("All day","Trip","Tomorrow"), upcoming(rows, now).map { it.title })
    }
}
