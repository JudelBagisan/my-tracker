package com.mytracker.app.feature.expenses

import com.mytracker.app.core.expense.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.math.BigInteger

enum class ExpensePeriod { ALL, DAY, WEEK, MONTH, YEAR, CUSTOM }
enum class ExpenseSort { NEWEST, OLDEST, HIGHEST, LOWEST }
data class ExpenseFilter(
    val period: ExpensePeriod = ExpensePeriod.ALL,
    val anchor: String = LocalDate.now(ZoneId.of("Asia/Manila")).toString(),
    val end: String = anchor, val search: String = "", val bookId: String = "",
    val categoryId: String = "", val payment: String = "", val contributorId: String = "",
    val minimum: String = "", val maximum: String = "", val sort: ExpenseSort = ExpenseSort.NEWEST,
) {
    fun range(): ClosedRange<LocalDate>? {
        if (period == ExpensePeriod.ALL) return null
        val date = LocalDate.parse(anchor)
        require(date.year in 1..9999) { "Use a date between years 1 and 9999" }
        return when (period) {
            ExpensePeriod.DAY -> date..date
            ExpensePeriod.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it..it.plusDays(6) }
            ExpensePeriod.MONTH -> date.withDayOfMonth(1)..date.withDayOfMonth(date.lengthOfMonth())
            ExpensePeriod.YEAR -> date.withDayOfYear(1)..date.withDayOfYear(date.lengthOfYear())
            ExpensePeriod.CUSTOM -> {
                val last = LocalDate.parse(end)
                require(last.year in 1..9999 && last >= date) { "End date must be on or after start date" }
                date..last
            }
            ExpensePeriod.ALL -> null
        }
    }
}
data class ExpenseMatch(val saved: SavedExpense, val matchingTotal: PhpMoney)
data class ExpensePage(val rows: List<ExpenseMatch>, val count: Int, val page: Int, val pages: Int, val totalText: String)

internal fun ExpenseFilter.matchingItems(expense: Expense): List<ExpenseItem> =
    if (categoryId.isEmpty()) expense.items else expense.items.filter {
        if (categoryId == "uncategorized") it.category == null else it.category?.id?.value == categoryId
    }

/** The list and reports filter the same full snapshot before sorting or paging. */
internal fun matchingExpenses(saved: List<SavedExpense>, filter: ExpenseFilter,
    range: ClosedRange<LocalDate>? = filter.range()): List<ExpenseMatch> {
    val until = range?.endInclusive?.plusDays(1) ?: LocalDate.MAX
    val search = filter.search.trim()
    val min = filter.minimum.takeIf { it.isNotBlank() }?.let(PhpMoney::parse)
    val max = filter.maximum.takeIf { it.isNotBlank() }?.let(PhpMoney::parse)
    require(min == null || max == null || min.centavos <= max.centavos) { "Minimum amount exceeds maximum" }
    return saved.mapNotNull { row ->
        val expense = row.expense
        if (range != null && (expense.date < range.start || expense.date >= until) ||
            filter.bookId.isNotEmpty() && expense.bookId.value != filter.bookId ||
            filter.payment.isNotEmpty() && expense.paymentMethod.name != filter.payment ||
            filter.contributorId.isNotEmpty() && row.contributorId != filter.contributorId) return@mapNotNull null
        if (search.isNotEmpty() && !expense.note.contains(search, true) && expense.items.none { it.name.contains(search,true) }) return@mapNotNull null
        val items = filter.matchingItems(expense)
        if (items.isEmpty()) return@mapNotNull null
        val total = if (filter.categoryId.isEmpty()) expense.total else items.fold(PhpMoney.ZERO) { sum, item -> sum + item.total }
        if (min != null && total.centavos < min.centavos || max != null && total.centavos > max.centavos) return@mapNotNull null
        ExpenseMatch(row, total)
    }
}

internal fun List<ExpenseMatch>.totalCentavos(): BigInteger =
    fold(BigInteger.ZERO) { total, row -> total + BigInteger.valueOf(row.matchingTotal.centavos) }

/** Pages a stable local snapshot. Category totals include only the matching items. */
fun browseExpenses(saved: List<SavedExpense>, filter: ExpenseFilter, page: Int, pageSize: Int = 20): ExpensePage {
    require(pageSize in 1..100)
    val matches = matchingExpenses(saved, filter)
    val order = when (filter.sort) {
        ExpenseSort.NEWEST -> compareByDescending<ExpenseMatch> { it.saved.expense.date }
        ExpenseSort.OLDEST -> compareBy<ExpenseMatch> { it.saved.expense.date }
        ExpenseSort.HIGHEST -> compareByDescending<ExpenseMatch> { it.matchingTotal.centavos }
        ExpenseSort.LOWEST -> compareBy<ExpenseMatch> { it.matchingTotal.centavos }
    }.thenBy { it.saved.expense.id.value }
    val sorted = matches.sortedWith(order)
    val pages = maxOf(1, (sorted.size + pageSize - 1) / pageSize)
    val current = page.coerceIn(0, pages - 1)
    val sum = sorted.totalCentavos()
    val totalText = "${sum / BigInteger.valueOf(100)}.${(sum % BigInteger.valueOf(100)).toString().padStart(2,'0')}"
    return ExpensePage(sorted.drop(current * pageSize).take(pageSize), sorted.size, current, pages, totalText)
}
