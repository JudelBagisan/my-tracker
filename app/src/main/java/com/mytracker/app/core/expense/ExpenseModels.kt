package com.mytracker.app.core.expense

import java.time.LocalDate
import java.util.Collections
import java.util.UUID

/** Nonnegative PHP centavos. Never construct money through floating-point conversion. */
@JvmInline
value class PhpMoney(val centavos: Long) {
    init { require(centavos >= 0) { "Amount cannot be negative" } }

    operator fun plus(other: PhpMoney) = PhpMoney(Math.addExact(centavos, other.centavos))
    operator fun times(quantity: Int): PhpMoney {
        require(quantity > 0) { "Quantity must be positive" }
        return PhpMoney(Math.multiplyExact(centavos, quantity.toLong()))
    }

    /** Stable, locale-independent decimal text; UI may add currency/grouping separately. */
    fun decimalText(): String = "${centavos / 100}.${(centavos % 100).toString().padStart(2, '0')}"

    companion object {
        val ZERO = PhpMoney(0)
        private val decimalPattern = Regex("[0-9]{1,17}(\\.[0-9]{1,2})?")

        fun parse(text: String): PhpMoney {
            val input = text.trim()
            require(decimalPattern.matches(input)) { "Enter a PHP amount with up to two decimal places" }
            val parts = input.split('.')
            val digits = parts[0] + parts.getOrElse(1) { "" }.padEnd(2, '0')
            return PhpMoney(requireNotNull(digits.toLongOrNull()) { "Amount is too large" })
        }
    }
}

@JvmInline
value class ExpenseId(val value: String) {
    init { require(UUID.fromString(value).toString() == value) { "Use a canonical UUID" } }
}

enum class ExpenseCurrency { PHP }
enum class PaymentMethod { UNSPECIFIED, CASH, CARD, BANK_TRANSFER, E_WALLET, OTHER }

object ExpenseLimits {
    const val MAX_UNIT_CENTAVOS = 99_999_999L // PHP 999,999.99
    const val MAX_TOTAL_CENTAVOS = 999_999_999_999L // PHP 9,999,999,999.99
    const val MAX_QUANTITY = 10_000
    const val MAX_ITEMS = 100

    fun parseQuantity(text: String): Int {
        val input = text.trim()
        require(Regex("[0-9]{1,5}").matches(input)) { "Enter a whole-number quantity" }
        return input.toInt().also { require(it in 1..MAX_QUANTITY) { "Quantity must be between 1 and 10,000" } }
    }
}

data class ExpenseCategory(val id: ExpenseId, val bookId: ExpenseId, val name: String) {
    init { require(name.isNotBlank() && name.length <= 80) { "Category name must contain 1–80 characters" } }
}

data class ExpenseItem(
    val id: ExpenseId,
    val name: String,
    val unitPrice: PhpMoney,
    val quantity: Int = 1,
    val category: ExpenseCategory? = null,
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "Item name must contain 1–120 characters" }
        require(unitPrice.centavos <= ExpenseLimits.MAX_UNIT_CENTAVOS) { "Unit price exceeds PHP 999,999.99" }
        require(quantity in 1..ExpenseLimits.MAX_QUANTITY) { "Quantity must be between 1 and 10,000" }
    }
    val total: PhpMoney get() = unitPrice * quantity
}

/** Validated purchase snapshot. Totals are derived; callers cannot supply a grand total. */
class Expense(
    val id: ExpenseId,
    val bookId: ExpenseId,
    val date: LocalDate,
    items: List<ExpenseItem>,
    val paymentMethod: PaymentMethod = PaymentMethod.UNSPECIFIED,
    val note: String = "",
) {
    val currency: ExpenseCurrency = ExpenseCurrency.PHP
    val items: List<ExpenseItem> = Collections.unmodifiableList(ArrayList(items))
    val total: PhpMoney

    init {
        require(date.year in 1..9999) { "Date must be between years 1 and 9999" }
        require(note.length <= 1000) { "Note cannot exceed 1,000 characters" }
        require(this.items.size in 1..ExpenseLimits.MAX_ITEMS) { "An expense needs 1–100 items" }
        require(this.items.map { it.id }.toSet().size == this.items.size) { "Item IDs must be unique" }
        require(this.items.all { it.category == null || it.category.bookId == bookId }) {
            "Category must belong to the expense book"
        }
        total = this.items.fold(PhpMoney.ZERO) { sum, item -> sum + item.total }
        require(total.centavos <= ExpenseLimits.MAX_TOTAL_CENTAVOS) { "Expense total exceeds PHP 9,999,999,999.99" }
    }
}
