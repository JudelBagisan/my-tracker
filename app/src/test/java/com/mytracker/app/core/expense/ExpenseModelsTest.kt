package com.mytracker.app.core.expense

import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ExpenseModelsTest {
    private val book = id()
    private fun id() = ExpenseId(UUID.randomUUID().toString())
    private fun item(price: String = "12.35", quantity: Int = 1, category: ExpenseCategory? = null) =
        ExpenseItem(id(), "Rice", PhpMoney.parse(price), quantity, category)
    private fun expense(items: List<ExpenseItem>) = Expense(id(), book, LocalDate.of(2026, 12, 8), items)
    private fun invalid(block: () -> Unit) { assertThrows(IllegalArgumentException::class.java) { block() } }

    @Test fun parsesExactCentavos() {
        mapOf("0" to 0L, "0.01" to 1L, "12.3" to 1230L, " 12.35 " to 1235L, "0001.02" to 102L)
            .forEach { (text, expected) -> assertEquals(expected, PhpMoney.parse(text).centavos) }
        assertEquals("0.01", PhpMoney(1).decimalText())
        assertEquals("12.30", PhpMoney(1230).decimalText())
    }

    @Test fun rejectsMalformedAndFractionalCentavos() {
        listOf("", " ", "-1", "+1", "1,000.00", "1e3", "NaN", "Infinity", ".5", "1.", "1.001", "1.000", "1 2", "₱1", "１")
            .forEach { invalid { PhpMoney.parse(it) } }
    }

    @Test fun longBoundaryAndOverflowAreExplicit() {
        assertEquals(Long.MAX_VALUE, PhpMoney.parse("92233720368547758.07").centavos)
        assertEquals("92233720368547758.07", PhpMoney(Long.MAX_VALUE).decimalText())
        invalid { PhpMoney.parse("92233720368547758.08") }
        invalid { PhpMoney.parse("999999999999999999999999") }
        invalid { PhpMoney(-1) }
        invalid { PhpMoney(1) * 0 }
        assertThrows(ArithmeticException::class.java) { PhpMoney(Long.MAX_VALUE) + PhpMoney(1) }
        assertThrows(ArithmeticException::class.java) { PhpMoney(Long.MAX_VALUE) * 2 }
    }

    @Test fun quantitiesAreBoundedWholeNumbers() {
        assertEquals(1, ExpenseLimits.parseQuantity(" 1 "))
        assertEquals(10000, ExpenseLimits.parseQuantity("10000"))
        listOf("0", "-1", "1.5", "1.0", "10001", "9999999999", "1e2", "").forEach {
            invalid { ExpenseLimits.parseQuantity(it) }
        }
        invalid { item(quantity = 0) }; invalid { item(quantity = 10001) }
    }

    @Test fun totalsUseUnitPriceTimesQuantity() {
        val purchase = expense(listOf(item("0.10", 3), item("0.20", 2), item("12.35", 2)))
        assertEquals(2540L, purchase.total.centavos)
        assertEquals(ExpenseCurrency.PHP, purchase.currency)
        assertEquals(0L, expense(listOf(item("0"))).total.centavos)
    }

    @Test fun priceAndPurchaseLimitsAreEnforced() {
        val maximum = item("999999.99", 10000)
        assertEquals(999999990000L, maximum.total.centavos)
        invalid { item("1000000.00") }
        assertEquals(ExpenseLimits.MAX_TOTAL_CENTAVOS,
            expense(listOf(maximum, item("99.99"))).total.centavos)
        invalid { expense(listOf(maximum, item("100.00"))) }
    }

    @Test fun categoriesCannotCrossBooks() {
        val valid = ExpenseCategory(id(), book, "Food")
        assertEquals(valid, expense(listOf(item(category = valid))).items.single().category)
        invalid { expense(listOf(item(category = ExpenseCategory(id(), id(), "Foreign")))) }
        invalid { valid.copy(name = " ") }
        invalid { valid.copy(name = "x".repeat(81)) }
    }

    @Test fun itemIdentityAndCountsAreValidated() {
        val row = item()
        invalid { expense(emptyList()) }; invalid { expense(listOf(row, row)) }
        assertEquals(100, expense(List(100) { item() }).items.size)
        invalid { expense(List(101) { item() }) }
        invalid { row.copy(name = " ") }; invalid { row.copy(name = "x".repeat(121)) }
        assertEquals(120, row.copy(name = "x".repeat(120)).name.length)
        invalid { ExpenseId("1-1-1-1-1") }
    }

    @Test fun snapshotCannotBeMutatedByCaller() {
        val original = mutableListOf(item())
        val purchase = expense(original)
        original.clear()
        assertEquals(1, purchase.items.size)
        assertEquals(1235L, purchase.total.centavos)
        assertThrows(UnsupportedOperationException::class.java) { (purchase.items as MutableList<ExpenseItem>).clear() }
    }

    @Test fun datesAndNotesHavePortableBounds() {
        val rows = listOf(item())
        for (year in listOf(1, 9999)) Expense(id(), book, LocalDate.of(year, 1, 1), rows, note = "x".repeat(1000))
        for (year in listOf(0, 10000)) invalid { Expense(id(), book, LocalDate.of(year, 1, 1), rows) }
        invalid { Expense(id(), book, LocalDate.now(), rows, note = "x".repeat(1001)) }
    }
}
