package com.mytracker.app.feature.insights

import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.expenses.*
import com.mytracker.app.feature.home.dashboard
import com.mytracker.app.feature.home.pesos
import java.math.BigDecimal
import java.math.BigInteger
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SpendingReportTest {
    private fun id() = ExpenseId(UUID.randomUUID().toString())
    private val book = LocalCollection(id().value, "owner", "expense_book", "Personal", 1)
    private val food = ExpenseCategory(id(), ExpenseId(book.id), "Food")
    private fun line(cents: Long, name: String = "Lunch", quantity: Int = 1, category: ExpenseCategory? = null) =
        ExpenseItem(id(), name, PhpMoney(cents), quantity, category)
    private fun row(date: String, amount: Long = 100, pending: Boolean = false, source: LocalCollection = book,
        items: List<ExpenseItem> = listOf(line(amount))) = SavedExpense(
        Expense(id(), ExpenseId(source.id), LocalDate.parse(date), items, PaymentMethod.CASH, "market"), pending, source.ownerId)
    private fun spending(rows: List<SavedExpense>) = requireNotNull(PersonalSpending.from("owner", listOf(book), rows))
    private fun amount(value: Long) = BigInteger.valueOf(value)

    @Test fun trendAndRanking() {
        val rows = (1..8).map { row("2024-02-29", it * 10L) } + row("2026-12-31", 32)
        val source = spending(rows)
        val month = ExpenseFilter(ExpensePeriod.MONTH, "2024-02-29")
        val report = source.report(month)
        val bars = report.trend(month)
        assertEquals(29, bars.size)
        assertEquals(amount(0), bars.first().amount)
        assertEquals(amount(360), bars.last().amount)
        assertEquals(listOf(80L,70L,60L,50L,40L), report.largest.map { it.matchingTotal.centavos })
        val year = month.copy(period = ExpensePeriod.YEAR)
        assertEquals(12, source.report(year).trend(year).size)
        assertEquals(amount(360), source.report(year).trend(year)[1].amount)
        for (filter in listOf(ExpenseFilter(), ExpenseFilter(ExpensePeriod.CUSTOM, "0001-01-01", "9999-12-31"))) {
            val trend = source.report(filter).trend(filter)
            assertTrue(trend.size <= 31)
            assertEquals(amount(392), trend.sumOf { it.amount })
            assertTrue(trend.zipWithNext().all { (a, b) -> a.end.plusDays(1) == b.start })
        }
        assertEquals("2024-03-01", month.shift(1)?.anchor)
        assertNull(month.copy(anchor = "0001-01-01").shift(-1))
        assertTrue(spending(emptyList()).report(month).trend(month).isEmpty())
    }

    @Test fun fullPeriodAcrossPages() {
        val rows = (1..41).map { row("2026-01-01", it * 100L, pending = it == 2) } +
            listOf(row("2025-12-31", 700), row("2026-01-31", 125), row("2026-02-01", 400))
        val filter = ExpenseFilter(ExpensePeriod.MONTH, "2026-01-09")
        val report = spending(rows).report(filter)
        val page = browseExpenses(rows, filter, 2)
        assertEquals(2, page.rows.size)
        assertEquals("862.25", page.totalText)
        assertEquals(SpendingTotal(amount(86225), 42, 1), report.total)
        assertEquals(amount(86100), report.days.getValue(LocalDate.of(2026, 1, 1)).centavos)
        assertEquals(amount(700), report.comparison?.previous?.centavos)
        assertEquals(amount(85525), report.comparison?.deltaCentavos)
        assertEquals(BigDecimal("12217.86"), report.comparison?.percent)
        assertEquals(4100L, report.biggest?.matchingTotal?.centavos)
    }

    @Test fun calendarBoundaries() {
        val rows = listOf(row("2023-12-31", 1000), row("2024-01-01", 200), row("2024-02-29", 300),
            row("2024-03-01", 50), row("2024-12-31", 200), row("2025-01-01", 600))
        val source = spending(rows)
        val year = source.report(ExpenseFilter(ExpensePeriod.YEAR, "2024-02-29"))
        assertEquals(amount(750), year.total.centavos)
        assertEquals(BigDecimal("-25.00"), year.comparison?.percent)
        val march = source.report(ExpenseFilter(ExpensePeriod.MONTH, "2024-03-31"))
        assertEquals(amount(300), march.comparison?.previous?.centavos)
        assertEquals(LocalDate.of(2024, 2, 29), march.comparison?.range?.endInclusive)
        val week = source.report(ExpenseFilter(ExpensePeriod.WEEK, "2025-01-01"))
        assertEquals(amount(800), week.total.centavos)
        assertEquals(LocalDate.of(2024, 12, 29), week.comparison?.range?.endInclusive)
        val custom = source.report(ExpenseFilter(ExpensePeriod.CUSTOM, "2025-01-01", "2025-01-02"))
        assertEquals(amount(200), custom.comparison?.previous?.centavos)
        assertEquals(LocalDate.of(2024, 12, 30), custom.comparison?.range?.start)
        assertEquals(amount(600), custom.total.centavos)
    }

    @Test fun normalizedItemsAndCategorySubtotals() {
        val mixed = row("2026-12-13", items = listOf(line(1250, " Iced  Tea ", 2, food), line(6000, "Fare")))
        val separate = row("2026-12-12", items = listOf(line(3000, "ICED\u00a0tea", 1, food)))
        val rows = listOf(mixed, separate)
        val source = spending(rows)
        val all = source.report(ExpenseFilter())
        assertEquals(amount(11500), all.total.centavos)
        assertEquals(listOf(CategorySpending(null, "Uncategorized", amount(6000)),
            CategorySpending(food.id.value, "Food", amount(5500))), all.categories)
        assertEquals(listOf(ItemSpending("fare", 1, amount(6000)), ItemSpending("iced tea", 3, amount(5500))), all.topItems)
        assertEquals(mixed, all.biggest?.saved)
        val filtered = ExpenseFilter(categoryId = food.id.value, contributorId = "owner", search = "Market",
            payment = "CASH", minimum = "25.00", maximum = "30.00", bookId = book.id)
        val meals = source.report(filtered)
        assertEquals(amount(5500), meals.total.centavos)
        assertEquals("55.00", browseExpenses(rows, filtered, 0).totalText)
        assertEquals(separate, meals.biggest?.saved)
        assertEquals(amount(5500), meals.topItems.single().centavos)
        assertEquals(amount(6000), source.total(ExpenseFilter(categoryId = "uncategorized")).centavos)
        assertEquals(amount(0), source.total(filtered.copy(payment = "CARD")).centavos)
    }

    @Test fun emptyAndZeroBaselines() {
        val empty = spending(emptyList()).report(ExpenseFilter(ExpensePeriod.DAY, "2026-01-02"))
        assertEquals(SpendingTotal(amount(0), 0, 0), empty.total)
        assertNull(empty.biggest)
        assertTrue(empty.topItems.isEmpty() && empty.days.isEmpty() && empty.categories.isEmpty())
        assertNull(empty.comparison?.percent)
        val rows = spending(listOf(row("2026-01-01", 0), row("2026-01-02", 505)))
        val comparison = requireNotNull(rows.report(ExpenseFilter(ExpensePeriod.DAY, "2026-01-02")).comparison)
        assertNull(comparison.percent)
        assertEquals(amount(505), comparison.deltaCentavos)
        assertNull(rows.report(ExpenseFilter()).comparison)
        assertEquals(BigDecimal("-100.00"), rows.report(ExpenseFilter(ExpensePeriod.DAY, "2026-01-03")).comparison?.percent)
        assertEquals("₱123,456,789,012,345,678.91", pesos(BigInteger("12345678901234567891")))
    }

    @Test fun personalBookBoundary() {
        val shared = book.copy(id = id().value, ownerId = "another")
        val calendar = book.copy(id = id().value, kind = "calendar")
        val second = book.copy(id = id().value)
        val date = LocalDate.parse("2026-12-13")
        val rows = listOf(row("2026-12-13", 123, true), row("2026-12-13", 800, source = shared),
            row("2026-12-13", 900, source = second), row("2026-12-13", 400).copy(contributorId = "another"))
        val state = ExpenseUiState(books = listOf(book, shared, calendar), saved = rows)
        val home = requireNotNull(dashboard("owner", state, date))
        assertEquals(SpendingTotal(amount(123), 1, 1), home.today)
        assertEquals(home.today, home.month)
        assertEquals(rows.first(), home.recent.single())
        assertNull(dashboard("stranger", state, date))
        assertNull(dashboard("owner", state.copy(filter = ExpenseFilter(bookId = shared.id)), date))
        val multiple = state.copy(books = state.books + second)
        assertNull(dashboard("owner", multiple, date))
        val selected = multiple.copy(filter = ExpenseFilter(bookId = second.id))
        assertEquals(amount(900), dashboard("owner", selected, date)?.month?.centavos)
        assertThrows(IllegalArgumentException::class.java) { spending(rows).report(ExpenseFilter(bookId = shared.id)) }
    }

    @Test fun recentAndTotalsIndependentOfListPage() {
        val rows = (1..5).map { row("2026-12-0$it", it * 100L) } + row("2026-11-30", 700)
        val state = ExpenseUiState(saved = rows, books = listOf(book), page = 5,
            filter = ExpenseFilter(ExpensePeriod.YEAR, "2025-01-01", search = "none"))
        val home = requireNotNull(dashboard("owner", state, LocalDate.parse("2026-12-05")))
        assertEquals(amount(1500), home.month.centavos)
        assertEquals(amount(500), home.today.centavos)
        assertEquals(listOf(5, 4, 3, 2), home.recent.map { it.expense.date.dayOfMonth })
        val tomorrow = requireNotNull(dashboard("owner", state, home.date.plusDays(1)))
        assertEquals(amount(0), tomorrow.today.centavos)
        assertEquals(home.month, tomorrow.month)
    }
}
