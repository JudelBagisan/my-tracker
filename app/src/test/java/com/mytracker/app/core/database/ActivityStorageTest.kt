package com.mytracker.app.core.database

import com.mytracker.app.feature.calendar.EventDraft
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ActivityStorageTest {
    private fun id() = UUID.randomUUID().toString()
    private val date = LocalDate.of(2026, 12, 31)

    @Test fun clockRules() {
        val draft = EventDraft(id(), title = "Holiday", date = date, time = LocalTime.of(23, 45), hasEnd = true)
        val row = draft.record()
        assertEquals(date.plusDays(1), row.end()?.toLocalDate())
        assertEquals(row, EventDraft(row.calendarId, row).record())
        val floating = draft.copy(allDay = true).record()
        assertNull(floating.zone)
        assertNull(floating.startMillis)
        assertNull(floating.endMillis)
        assertEquals(date, floating.date())
        assertThrows(IllegalArgumentException::class.java) { draft.copy(endDate = date).record() }
        assertThrows(IllegalArgumentException::class.java) { draft.copy(title = " ").record() }
        val ny = draft.copy(zone = "America/New_York", hasEnd = false)
        assertThrows(IllegalArgumentException::class.java) {
            ny.copy(date = LocalDate.of(2026, 3, 8), time = LocalTime.of(2, 30)).record()
        }
        assertThrows(IllegalArgumentException::class.java) {
            ny.copy(date = LocalDate.of(2026, 11, 1), time = LocalTime.of(1, 30)).record()
        }
        val foreign = ny.record()
        assertEquals("America/New_York", foreign.zone)
        assertEquals(foreign, EventDraft(foreign.calendarId, foreign).record())
    }

    @Test fun localLifecycle() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(RuntimeEnvironment.getApplication(), scope)
        val owner = id()
        val calendar = LocalCollection(id(), owner, "calendar", "Personal", 1)
        val book = LocalCollection(id(), owner, "expense_book", "Book", 1)
        try {
            store.switchAccount(owner)
            val repo = store.repository(owner)
            repo.cacheCollections(listOf(calendar, book))
            val draft = EventDraft(calendar.id, title = "Visit", date = date, hasEnd = true, notes = "Lobby")
            val row = draft.record()
            val second = draft.copy(id = id(), title = "Holiday", allDay = true).record()
            assertTrue(runCatching { repo.saveActivity(row.copy(calendarId = book.id), id()) }.isFailure)
            repo.saveActivity(row, draft.operation)
            repo.saveActivity(row, draft.operation)
            assertTrue(runCatching { repo.saveActivity(row.copy(title = "Oops"), draft.operation) }.isFailure)
            repo.saveActivity(second, id())
            assertEquals(2, repo.activityQueue().size)
            store.close()
            store.switchAccount(owner)
            val fresh = store.repository(owner)
            val rows = fresh.calendarEvents(calendar.id)
            assertEquals(setOf(row.copy(localRevision = 1), second.copy(localRevision = 1)), rows.toSet())
            val changed = rows.single { it.id == row.id }.copy(status = EventStatus.COMPLETED)
            fresh.saveActivity(changed, id())
            assertTrue(runCatching { fresh.saveActivity(changed, id()) }.isFailure)
            val edited = fresh.calendarEvents(calendar.id).single { it.id == row.id }
            assertEquals(EventStatus.COMPLETED, edited.status)
            fresh.saveActivity(edited, id(), delete = true)
            assertEquals(second.id, fresh.calendarEvents(calendar.id).single().id)
            val operations = fresh.activityQueue()
            assertEquals(4, operations.size)
            assertTrue(operations.first().payload.contains("SCHEDULED"))
            assertTrue(operations.last().payload.contains("delete_activity"))
            assertEquals(4, store.prepareLogout(owner, false))
            store.switchAccount(id())
            assertTrue(runCatching { fresh.calendarEvents(calendar.id) }.isFailure)
            store.switchAccount(owner)
            assertEquals(4, store.repository(owner).activityQueue().size)
            store.prepareLogout(owner, true)
            store.switchAccount(owner)
            assertTrue(store.repository(owner).activityQueue().isEmpty())
        } finally {
            store.close()
            scope.cancel()
        }
    }
}
