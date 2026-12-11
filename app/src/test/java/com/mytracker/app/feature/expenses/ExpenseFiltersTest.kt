package com.mytracker.app.feature.expenses

import com.mytracker.app.core.expense.*
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ExpenseFiltersTest {
    private fun id() = ExpenseId(UUID.randomUUID().toString())
    private val book = id()
    private val food = ExpenseCategory(id(), book, "Food")
    private fun row(date: String = "2026-12-11", amount: Long = 1000, bookId: ExpenseId = book,
        items: List<ExpenseItem> = listOf(ExpenseItem(id(), "Lunch", PhpMoney(amount))),
        owner: String = "owner", payment: PaymentMethod = PaymentMethod.CASH, note: String = "") =
        SavedExpense(Expense(id(), bookId, LocalDate.parse(date), items, payment, note), true, owner)

    @Test fun periodsIncludeCalendarBoundaries() {
        fun range(period: ExpensePeriod, anchor: String) = ExpenseFilter(period, anchor).range()
        assertEquals(LocalDate.parse("2024-02-01")..LocalDate.parse("2024-02-29"), range(ExpensePeriod.MONTH,"2024-02-10"))
        assertEquals(LocalDate.parse("2025-12-29")..LocalDate.parse("2026-01-04"), range(ExpensePeriod.WEEK,"2026-01-01"))
        assertEquals(LocalDate.parse("2024-01-01")..LocalDate.parse("2024-12-31"), range(ExpensePeriod.YEAR,"2024-02-29"))
        assertEquals(LocalDate.parse("2026-12-11")..LocalDate.parse("2026-12-11"), range(ExpensePeriod.DAY,"2026-12-11"))
        val rows = listOf("2026-12-09","2026-12-10","2026-12-11","2026-12-12").map { row(it) }
        assertEquals(2, browseExpenses(rows, ExpenseFilter(ExpensePeriod.CUSTOM,"2026-12-10","2026-12-11"),0).count)
        assertEquals(4, browseExpenses(rows, ExpenseFilter(anchor="invalid"),0).count)
    }

    @Test fun combinedFiltersUseCategorySubtotalNotPurchaseTotal() {
        val mixed = row(items = listOf(ExpenseItem(id(),"Rice",PhpMoney(1235),2,food), ExpenseItem(id(),"Fare",PhpMoney(1500))), note="Market")
        val other = row(bookId=id(), owner="someone",payment=PaymentMethod.CARD)
        val filter = ExpenseFilter(ExpensePeriod.DAY,"2026-12-11", search="mArKeT", bookId=book.value,
            categoryId=food.id.value, payment="CASH", contributorId="owner", minimum="24.70",maximum="24.70")
        val result = browseExpenses(listOf(mixed,other),filter,0)
        assertEquals(1,result.count); assertEquals("24.70",result.totalText)
        assertEquals(3970L,result.rows.single().saved.expense.total.centavos)
        assertEquals(2470L,result.rows.single().matchingTotal.centavos)
        assertEquals("39.70",browseExpenses(listOf(mixed),ExpenseFilter(search="rice"),0).totalText)
        assertEquals("15.00",browseExpenses(listOf(mixed),ExpenseFilter(categoryId="uncategorized"),0).totalText)
        for (rejected in listOf(filter.copy(search="absent"),filter.copy(payment="CARD"),filter.copy(contributorId="someone"),
            filter.copy(bookId=other.expense.bookId.value),filter.copy(minimum="25",maximum="30"))) {
            assertEquals(0,browseExpenses(listOf(mixed),rejected,0).count)
        }
    }

    @Test fun sortingPaginationAndTotalsAreStableAcrossPages() {
        val rows = (1..41).map { row(amount=it * 100L) }
        val high = ExpenseFilter(sort=ExpenseSort.HIGHEST)
        val first = browseExpenses(rows,high,0); val last = browseExpenses(rows,high,99)
        assertEquals(20, first.rows.size); assertEquals(41,first.count); assertEquals(3,first.pages)
        assertEquals(4100L,first.rows.first().matchingTotal.centavos)
        assertEquals(2,last.page); assertEquals(1,last.rows.size); assertEquals("861.00",last.totalText)
        assertEquals(100L,browseExpenses(rows,high.copy(sort=ExpenseSort.LOWEST),0).rows.first().matchingTotal.centavos)
        val equal = listOf(row(),row(),row())
        assertEquals(equal.map { it.expense.id.value }.sorted(),browseExpenses(equal,ExpenseFilter(),0).rows.map { it.saved.expense.id.value })
        val dates = listOf(row("2026-01-01"),row("2026-12-31"))
        assertEquals(dates.first().expense.id,browseExpenses(dates,ExpenseFilter(sort=ExpenseSort.OLDEST),0).rows.first().saved.expense.id)
        assertEquals(dates.last().expense.id,browseExpenses(dates,ExpenseFilter(),0).rows.first().saved.expense.id)
    }

    @Test fun emptyResultsAndInvalidFiltersAreDistinct() {
        val empty = browseExpenses(emptyList(),ExpenseFilter(),3)
        assertEquals(0,empty.count); assertEquals(0,empty.page); assertEquals("0.00",empty.totalText)
        for (f in listOf(ExpenseFilter(minimum="10",maximum="9"),ExpenseFilter(minimum="1.001"),
            ExpenseFilter(ExpensePeriod.CUSTOM,"2026-12-11","2026-12-10"),ExpenseFilter(ExpensePeriod.DAY,"0000-01-01"))) {
            assertThrows(IllegalArgumentException::class.java) { browseExpenses(emptyList(),f,0) }
        }
        assertThrows(java.time.format.DateTimeParseException::class.java) {
            browseExpenses(emptyList(),ExpenseFilter(ExpensePeriod.DAY,"2026-02-30"),0)
        }
    }
}
