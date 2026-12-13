package com.mytracker.app.feature.insights

import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.feature.expenses.*
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class SpendingTotal(val centavos: BigInteger, val purchases: Int, val pending: Int)
internal data class CategorySpending(val id: String?, val name: String, val centavos: BigInteger)
internal data class ItemSpending(val name: String, val quantity: Long, val centavos: BigInteger)
internal data class Comparison(
    val range: ClosedRange<LocalDate>,
    val previous: SpendingTotal,
    val deltaCentavos: BigInteger,
    val percent: BigDecimal?,
)
internal data class SpendingReport(
    val total: SpendingTotal,
    val days: Map<LocalDate, SpendingTotal>,
    val categories: List<CategorySpending>,
    val topItems: List<ItemSpending>,
    val largest: List<ExpenseMatch>,
    val comparison: Comparison?,
) {
    val biggest get() = largest.firstOrNull()
}

private val spaces = Regex("[\\s\\p{Z}]+")
private fun itemKey(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFC).trim().replace(spaces, " ").lowercase(Locale.ROOT)

private fun List<ExpenseMatch>.summary() = SpendingTotal(totalCentavos(), size, count { it.saved.pending })

private fun previousRange(filter: ExpenseFilter): ClosedRange<LocalDate>? {
    val current = filter.range() ?: return null
    val start = current.start
    val previous = when (filter.period) {
        ExpensePeriod.MONTH -> start.minusMonths(1)
        ExpensePeriod.YEAR -> start.minusYears(1)
        else -> start.minusDays(ChronoUnit.DAYS.between(start, current.endInclusive) + 1)
    }
    return previous..start.minusDays(1)
}

/** Only the active account's verified personal expense books enter this calculation.
 * A missing or ambiguous selection is unavailable, never an implicit sum of all books.
 */
internal class PersonalSpending private constructor(
    val book: LocalCollection, private val rows: List<SavedExpense>,
) {
    companion object {
        fun selectedBook(accountId: String, books: List<LocalCollection>, selectedId: String): LocalCollection? =
            books.singleOrNull {
                accountId.isNotBlank() && it.ownerId == accountId && it.kind == "expense_book" &&
                    (selectedId.isEmpty() || it.id == selectedId)
            }

        fun from(accountId: String, books: List<LocalCollection>, saved: List<SavedExpense>,
            selectedId: String = ""): PersonalSpending? {
            val book = selectedBook(accountId, books, selectedId) ?: return null
            return PersonalSpending(book, saved.filter {
                it.expense.bookId.value == book.id && (it.contributorId == null || it.contributorId == accountId)
            })
        }
    }

    fun recent(limit: Int): List<SavedExpense> = rows.sortedWith(
        compareByDescending<SavedExpense> { it.expense.date }.thenBy { it.expense.id.value }
    ).take(limit)

    fun total(filter: ExpenseFilter): SpendingTotal = matches(filter).summary()

    private fun matches(filter: ExpenseFilter): List<ExpenseMatch> {
        require(filter.bookId.isEmpty() || filter.bookId == book.id)
        return matchingExpenses(rows, filter)
    }

    fun report(filter: ExpenseFilter): SpendingReport {
        val matches = matches(filter)
        val total = matches.summary()
        val days = matches.groupBy { it.saved.expense.date }.mapValues { it.value.summary() }.toSortedMap()
        val largest = matches.sortedWith(compareByDescending<ExpenseMatch> { it.matchingTotal.centavos }
            .thenByDescending { it.saved.expense.date }.thenBy { it.saved.expense.id.value }).take(5)
        val categories = mutableMapOf<String?, CategorySpending>()
        val items = mutableMapOf<String, ItemSpending>()
        for (match in matches) {
            for (line in filter.matchingItems(match.saved.expense)) {
                val amount = BigInteger.valueOf(line.total.centavos)
                val category = line.category
                val id = category?.id?.value
                val group = categories[id] ?: CategorySpending(id, category?.name ?: "Uncategorized", BigInteger.ZERO)
                categories[id] = group.copy(centavos = group.centavos + amount)
                val name = itemKey(line.name)
                val item = items[name] ?: ItemSpending(name, 0, BigInteger.ZERO)
                items[name] = item.copy(quantity = Math.addExact(item.quantity, line.quantity.toLong()),
                    centavos = item.centavos + amount)
            }
        }
        val comparison = previousRange(filter)?.let { range ->
            val previous = matchingExpenses(rows, filter, range).summary()
            val delta = total.centavos - previous.centavos
            val percent = if (previous.centavos.signum() == 0) null else delta.toBigDecimal()
                .movePointRight(2).divide(previous.centavos.toBigDecimal(), 2, RoundingMode.HALF_UP)
            Comparison(range, previous, delta, percent)
        }
        return SpendingReport(total, days,
            categories.values.sortedWith(compareByDescending<CategorySpending> { it.centavos }.thenBy { it.name }.thenBy { it.id }),
            items.values.sortedWith(compareByDescending<ItemSpending> { it.centavos }.thenBy { it.name }),
            largest, comparison)
    }
}

internal data class TrendBar(val start: LocalDate, val end: LocalDate, val amount: BigInteger)

/** Year views use calendar months. Longer arbitrary ranges use at most 31 equal-width day groups. */
internal fun SpendingReport.trend(filter: ExpenseFilter): List<TrendBar> {
    if (days.isEmpty()) return emptyList()
    val range = filter.range() ?: (days.keys.min()..days.keys.max())
    val first = range.start
    val last = range.endInclusive
    val monthly = filter.period == ExpensePeriod.YEAR
    val length = ChronoUnit.DAYS.between(first, last) + 1
    val width = (length + 30) / 31
    val sums = Array(if (monthly) 12 else ((length + width - 1) / width).toInt()) { BigInteger.ZERO }
    for ((date, day) in days) {
        val index = if (monthly) date.monthValue - 1 else (ChronoUnit.DAYS.between(first, date) / width).toInt()
        sums[index] += day.centavos
    }
    return sums.mapIndexed { i, sum ->
        val start = if (monthly) first.plusMonths(i.toLong()) else first.plusDays(i * width)
        val end = if (monthly) start.plusMonths(1).minusDays(1) else minOf(last, start.plusDays(width - 1))
        TrendBar(start, end, sum)
    }
}
