package com.mytracker.app.feature.export

import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.mytracker.app.core.database.*
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.calendar.*
import com.mytracker.app.feature.expenses.*
import java.time.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private fun uuid() = UUID.randomUUID().toString()
private fun id() = ExpenseId(uuid())

class CsvReportTest {
    @Test fun escapeAndNeutralizeSpreadsheetCells() {
        assertEquals("\"A,\"\"B\"\"\nC\"", csvCell("A,\"B\"\nC"))
        for (s in listOf("=1+1","+1","-2","@name","  =1","\tvalue","\rvalue","\n0","\uFEFF＠SUM","＋1","\u0000=3"))
            assertTrue(csvCell(s).startsWith("\"'"))
        assertEquals("\"1.50\"", csvCell("1.50"))
    }

    @Test fun exportsAllPagesAndOnlyMatchingItems() {
        val book = id()
        val food = ExpenseCategory(id(), book, "Food")
        val date = LocalDate.of(2026,12,13)
        fun purchase(day: LocalDate) = SavedExpense(Expense(id(), book, day, listOf(
            ExpenseItem(id(), "Bread", PhpMoney(1234), 2, food),
            ExpenseItem(id(), "Private", PhpMoney(998877))
        ), note = "=1+1"), true)
        val saved = List(25) { purchase(date) } + purchase(date.minusDays(1))
        val filter = ExpenseFilter(ExpensePeriod.DAY, date.toString(), categoryId = food.id.value, search = "bread")
        val report = expenseCsv(saved, filter)
        assertEquals(25, report.rows.size)
        assertEquals("25 purchases · ₱617.00", report.summary)
        assertEquals("24.68", report.rows.first()[4])
        assertTrue(report.rows.all { it.last() == "Pending" })
        val text = report.bytes().decodeToString()
        assertTrue(text.startsWith("\uFEFF\"Date"))
        assertTrue(text.contains("\"'=1+1\""))
        assertFalse(text.contains("Private"))
        assertTrue(text.endsWith("\r\n"))
    }

    @Test fun calendarIncludesOvernightOnceAndHonorsMidnightAndFilters() {
        val date = LocalDate.of(2026,12,13)
        val midnight = date.atStartOfDay(agendaZone).toInstant().toEpochMilli()
        val event = ActivityRow(uuid(), uuid(), "Review", null, midnight - 60_000, midnight + 60_000,
            "Asia/Manila", "", "Work", EventStatus.SCHEDULED)
        val rows = listOf(event, event.copy(id=uuid(), endMillis=midnight), event.copy(id=uuid(), status=EventStatus.CANCELED),
            event.copy(id=uuid(), notes="Other"),event.copy(id=uuid(), deletedAt=midnight))
        val filter = AgendaFilter("work", EventStatus.SCHEDULED, false)
        val report = activityCsv(rows, date..date, filter, setOf(event.id))
        assertEquals(1, report.rows.size)
        assertEquals("Pending", report.rows.single().last())
        assertEquals("2026-12-12T23:59:00", report.rows.single()[3])
        for (view in CalendarView.entries) {
            val range = CalendarState(day=date, view=view).exportRange()
            assertEquals(1, activityCsv(listOf(event), range, filter, emptySet()).rows.size)
        }
        val allDay = event.copy(day=date.toString(), startMillis=null, endMillis=null, zone=null)
        assertEquals("Yes", activityCsv(listOf(allDay), null, AgendaFilter(), emptySet()).rows.single()[2])
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CsvProviderTest {
    @Test fun singleReadGrantInvalidationAndLogout() {
        val app = RuntimeEnvironment.getApplication()
        val report = CsvReport("expenses.csv","Book","",listOf("A"),listOf(listOf("Fresh")), "book")
        val intent = CsvShare.share(app, report, report.bytes())
        val uri = requireNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("content", uri.scheme)
        assertEquals("text/csv", intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        val resolver = app.contentResolver
        val data = requireNotNull(resolver.openFileDescriptor(uri, "r"))
        ParcelFileDescriptor.AutoCloseInputStream(data).use { assertArrayEquals(report.bytes(), it.readBytes()) }
        assertTrue(runCatching { resolver.openFileDescriptor(uri, "w") }.isFailure)
        CsvShare.invalidate("book")
        assertNull(CsvShare.read(uri))
        val other = CsvShare.share(app, report, report.bytes()).clipData!!.getItemAt(0).uri
        CsvShare.clear()
        assertNull(CsvShare.read(other))
    }
}
