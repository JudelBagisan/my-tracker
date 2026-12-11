package com.mytracker.app.feature.expenses

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mytracker.app.core.designsystem.TrackerCard
import com.mytracker.app.core.expense.PaymentMethod

@Composable
internal fun ExpenseFilterControls(state: ExpenseUiState, controller: ExpenseController) {
    val f = state.filter
    TrackerCard {
        ChoiceField("Period", f.period.name, ExpensePeriod.entries.map { it.name to it.name.lowercase().replaceFirstChar(Char::uppercase) }, true) { controller.filter(f.copy(period = ExpensePeriod.valueOf(it))) }
        if (f.period != ExpensePeriod.ALL) {
            OutlinedTextField(f.anchor, { controller.filter(f.copy(anchor = it.take(10))) }, label = { Text(if (f.period == ExpensePeriod.CUSTOM) "Start date (YYYY-MM-DD)" else "Date within period (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
            if (f.period == ExpensePeriod.WEEK) Text("Weeks run Monday through Sunday.")
        }
        if (f.period == ExpensePeriod.CUSTOM) OutlinedTextField(f.end, { controller.filter(f.copy(end = it.take(10))) }, label = { Text("End date (inclusive, YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(f.search, { controller.filter(f.copy(search = it.take(120))) }, label = { Text("Search items or notes") }, modifier = Modifier.fillMaxWidth())
        ChoiceField("Book", f.bookId, listOf("" to "All books") + state.books.map { it.id to it.name }, true) { controller.filter(f.copy(bookId = it, categoryId = "")) }
        val categories = state.saved.flatMap { it.expense.items }.mapNotNull { it.category }.distinctBy { it.id }
            .filter { f.bookId.isEmpty() || it.bookId.value == f.bookId }
        ChoiceField("Category", f.categoryId, listOf("" to "All categories", "uncategorized" to "Uncategorized") + categories.map { it.id.value to it.name }, true) { controller.filter(f.copy(categoryId = it)) }
        ChoiceField("Payment", f.payment, listOf("" to "All methods") + PaymentMethod.entries.map { it.name to it.name.replace('_',' ') }, true) { controller.filter(f.copy(payment = it)) }
        val contributors = state.saved.mapNotNull { it.contributorId }.distinct()
        ChoiceField("Contributor", f.contributorId, listOf("" to "All contributors") + contributors.map { it to "Me (personal account)" }, true) { controller.filter(f.copy(contributorId = it)) }
        Text("Only your personal records are available until sharing is implemented.")
        OutlinedTextField(f.minimum, { controller.filter(f.copy(minimum = it.take(24))) }, label = { Text("Minimum PHP amount") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(f.maximum, { controller.filter(f.copy(maximum = it.take(24))) }, label = { Text("Maximum PHP amount") }, modifier = Modifier.fillMaxWidth())
        Text("Amount filters and sorting use matching item totals when a category is selected; otherwise they use purchase totals.")
        ChoiceField("Sort", f.sort.name, ExpenseSort.entries.map { it.name to it.name.lowercase().replaceFirstChar(Char::uppercase) }, true) { controller.filter(f.copy(sort = ExpenseSort.valueOf(it))) }
        TextButton(onClick = { controller.filter(ExpenseFilter()) }) { Text("Clear filters") }
    }
}
