package com.mytracker.app.feature.expenses

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.expense.PaymentMethod

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseFilterSheet(state: ExpenseUiState, onDismiss: () -> Unit, report: Boolean = false, apply: (ExpenseFilter) -> Unit) {
    // Editing the sheet does not change the list until Apply; dismissal discards it.
    val zone = com.mytracker.app.feature.home.LocalReportZone.current
    var draft by remember { mutableStateOf(state.filter) }
    var advanced by rememberSaveable { mutableStateOf(state.filter.categoryId.isNotEmpty() || state.filter.payment.isNotEmpty() ||
        state.filter.bookId.isNotEmpty() || state.filter.contributorId.isNotEmpty() || state.filter.minimum.isNotEmpty() || state.filter.maximum.isNotEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionTitle("Filters") {
                IconButton(onClick = onDismiss) { TrackerIcon(R.drawable.ic_close, "Close filters") }
            }
            OutlinedTextField(draft.search, { draft = draft.copy(search = it.take(120)) }, label = { Text("Search items or notes") },
                leadingIcon = { TrackerIcon(R.drawable.ic_search) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            ChoiceField("Period", draft.period.name, ExpensePeriod.entries.map { it.name to it.name.lowercase().replaceFirstChar(Char::uppercase) }, true) {
                draft = draft.copy(period = ExpensePeriod.valueOf(it)); error = null
            }
            if(draft.period != ExpensePeriod.ALL) {
                OutlinedTextField(draft.anchor, { draft = draft.copy(anchor = it.take(10)); error = null },
                    label = { Text(if(draft.period == ExpensePeriod.CUSTOM) "Start date (YYYY-MM-DD)" else "Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if(draft.period == ExpensePeriod.WEEK) Text("Monday to Sunday", style = MaterialTheme.typography.bodyMedium)
            }
            if(draft.period == ExpensePeriod.CUSTOM) OutlinedTextField(draft.end, { draft = draft.copy(end = it.take(10)); error = null },
                label = { Text("End date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (!report) ChoiceField("Sort", draft.sort.name, ExpenseSort.entries.map { it.name to when(it) {
                ExpenseSort.NEWEST -> "Newest first"
                ExpenseSort.OLDEST -> "Oldest first"
                ExpenseSort.HIGHEST -> "Highest amount"
                ExpenseSort.LOWEST -> "Lowest amount"
            } }, true) { draft = draft.copy(sort = ExpenseSort.valueOf(it)) }
            TextButton(onClick = { advanced = !advanced }) { ActionLabel(if(advanced) R.drawable.ic_close else R.drawable.ic_filter, if(advanced) "Fewer filters" else "More filters") }
            if(advanced) {
                ChoiceField("Book", draft.bookId, listOf("" to "All books") + state.books.map { it.id to it.name }, true) { draft = draft.copy(bookId = it, categoryId = "") }
                val categories = state.saved.flatMap { it.expense.items }.mapNotNull { it.category }.distinctBy { it.id }
                    .filter { draft.bookId.isEmpty() || it.bookId.value == draft.bookId }
                ChoiceField("Category", draft.categoryId, listOf("" to "All categories", "uncategorized" to "Uncategorized") + categories.map { it.id.value to it.name }, true) {
                    draft = draft.copy(categoryId = it)
                }
                ChoiceField("Payment", draft.payment, listOf("" to "All methods") + PaymentMethod.entries.map { it.name to it.name.replace('_',' ').lowercase().replaceFirstChar(Char::uppercase) }, true) {
                    draft = draft.copy(payment = it)
                }
                ChoiceField("Contributor", draft.contributorId, listOf("" to "All contributors") + state.saved.mapNotNull { it.contributorId }.distinct().map { it to "Me" }, true) {
                    draft = draft.copy(contributorId = it)
                }
                OutlinedTextField(draft.minimum, { draft = draft.copy(minimum = it.take(24)); error = null }, label = { Text("Minimum PHP amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(draft.maximum, { draft = draft.copy(maximum = it.take(24)); error = null }, label = { Text("Maximum PHP amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                if(draft.categoryId.isNotEmpty()) Text("Amounts use matching category items.", style = MaterialTheme.typography.bodyMedium)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                val result = runCatching { browseExpenses(state.saved, draft, 0) }
                if(result.isSuccess) apply(draft) else error = if(result.exceptionOrNull() is java.time.DateTimeException)
                    "Use a valid date in YYYY-MM-DD format." else result.exceptionOrNull()?.message ?: "Check your filters."
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Apply filters") }
            TextButton(onClick = { draft = ExpenseFilter(anchor = java.time.LocalDate.now(zone).toString()); error = null }) { Text("Reset filters") }
        }
    }
}
