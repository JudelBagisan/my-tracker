package com.mytracker.app.feature.expenses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.core.designsystem.TrackerCard
import com.mytracker.app.core.expense.*
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseScreen(controller: ExpenseController, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsStateWithLifecycle()
    val draft = state.draft
    val selected = state.saved.firstOrNull { it.expense.id.value == state.selectedId }
    var dateOpen by rememberSaveable { mutableStateOf(false) }
    var discardOpen by rememberSaveable { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val browsing = remember(state.saved, state.filter, state.page) { runCatching { browseExpenses(state.saved, state.filter, state.page) } }
    val page = browsing.getOrNull()
    val listState = rememberLazyListState()
    val mode = draft?.let { "draft-${it.id}" } ?: selected?.let { "detail-${it.expense.id.value}" } ?: "list"
    var scrollMode by rememberSaveable { mutableStateOf(mode) }
    var scrollPage by rememberSaveable { mutableStateOf(state.page) }
    LaunchedEffect(mode, state.error, state.page) {
        if (scrollMode != mode || state.error != null || scrollPage != state.page) listState.scrollToItem(0)
        scrollMode = mode
        scrollPage = state.page
    }
    BackHandler(enabled = draft != null || selected != null) {
        if (draft != null) { if (!state.saving) discardOpen = true } else controller.show(null)
    }
    LazyColumn(modifier.imePadding(), state = listState, contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text(if (draft != null) { if (draft.editing) "Edit expense" else "New expense" } else if (selected != null) "Expense details" else "Expenses",
                style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        }
        state.error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } }
        state.notice?.let { message -> item { Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } }
        if (state.undo != null && draft == null) item { OutlinedButton(onClick = controller::undoDelete, enabled = !state.saving) { Text("Undo delete") } }
        when {
            draft != null -> {
                item {
                    TrackerCard {
                        ChoiceField("Expense book", draft.bookId, state.books.map { it.id to it.name }, !state.saving && !draft.editing) { id ->
                            controller.edit { it.copy(bookId = id, items = it.items.map { row -> row.copy(category = null) }) }
                        }
                        OutlinedButton(onClick = { dateOpen = true }, enabled = !state.saving) { Text("Date: ${draft.date}") }
                        Text("Enter the price of one item and its whole-number quantity. Amounts are in PHP.")
                    }
                }
                items(draft.items, key = { it.id }) { row ->
                    TrackerCard {
                        val number = draft.items.indexOfFirst { it.id == row.id } + 1
                        Text("Item $number", style = MaterialTheme.typography.titleMedium)
                        fun change(update: (ItemInput) -> ItemInput) = controller.edit { d ->
                            d.copy(items = d.items.map { if (it.id == row.id) update(it) else it })
                        }
                        OutlinedTextField(row.name, { value -> change { it.copy(name = value.take(120)) } },
                            label = { Text("Item $number name") }, singleLine = true, enabled = !state.saving, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(row.price, { value -> change { it.copy(price = value.take(24)) } },
                            label = { Text("Unit price (PHP)") }, singleLine = true, enabled = !state.saving, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        OutlinedTextField(row.quantity, { value -> change { it.copy(quantity = value.take(6)) } },
                            label = { Text("Quantity") }, singleLine = true, enabled = !state.saving, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        val total = try { row.domain().total.decimalText() } catch (_: IllegalArgumentException) { null }
                        val categories = (state.saved.flatMap { it.expense.items }.mapNotNull { it.category } +
                            draft.items.mapNotNull { it.category }).filter { it.bookId.value == draft.bookId }
                        val names = (listOf("Food", "Transport", "Bills", "Shopping", "Health", "Other") + categories.map { it.name }).distinct()
                        ChoiceField("Category", row.category?.name.orEmpty(), listOf("" to "Uncategorized") + names.map { it to it }, !state.saving) { name ->
                            change { it.copy(category = if (name.isEmpty()) null else categories.firstOrNull { c -> c.name == name } ?:
                                ExpenseCategory(ExpenseId(java.util.UUID.nameUUIDFromBytes((draft.bookId + ":" + name).toByteArray(Charsets.UTF_8)).toString()), ExpenseId(draft.bookId), name)) }
                        }
                        Text(if (total == null) "Complete this item to calculate its total." else "Item total: ₱$total")
                        if (draft.items.size > 1) TextButton(onClick = { controller.edit { d -> d.copy(items = d.items.filterNot { it.id == row.id }) } },
                            enabled = !state.saving) { Text("Remove item $number") }
                    }
                }
                item {
                    OutlinedButton(onClick = { controller.edit { it.copy(items = it.items + ItemInput()) } },
                        enabled = !state.saving && draft.items.size < ExpenseLimits.MAX_ITEMS, modifier = Modifier.fillMaxWidth()) { Text("Add another item") }
                }
                item {
                    TrackerCard {
                        ChoiceField("Payment method", draft.payment.name, PaymentMethod.entries.map { it.name to it.name.replace('_',' ').lowercase().replaceFirstChar(Char::uppercase) }, !state.saving) { value ->
                            controller.edit { it.copy(payment = PaymentMethod.valueOf(value)) }
                        }
                        OutlinedTextField(draft.note, { value -> controller.edit { it.copy(note = value.take(1000)) } },
                            label = { Text("Note (optional)") }, enabled = !state.saving, modifier = Modifier.fillMaxWidth())
                        val total = try { draft.domain().total.decimalText() } catch (_: IllegalArgumentException) { null }
                        Text(if (total == null) "Grand total: complete valid items" else "Grand total: ₱$total", style = MaterialTheme.typography.titleLarge)
                        Text("Saved expenses stay on this phone until cloud sync is available. Unsaved drafts are kept only while the app stays open.")
                        Button(onClick = controller::save, enabled = !state.saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (state.saving) "Saving…" else "Save expense")
                        }
                        TextButton(onClick = { discardOpen = true }, enabled = !state.saving) { Text("Cancel") }
                    }
                }
            }
            selected != null -> {
                item {
                    TrackerCard {
                        Text("₱${selected.expense.total.decimalText()}", style = MaterialTheme.typography.headlineMedium)
                        Text(selected.expense.date.toString())
                        Text(state.books.firstOrNull { it.id == selected.expense.bookId.value }?.name ?: "Expense book")
                        Text(if (selected.pending) "Pending sync · saved on this phone" else "Saved on this phone")
                        Text("Payment: ${selected.expense.paymentMethod.name.replace('_',' ').lowercase()}")
                        if (selected.expense.note.isNotEmpty()) Text(selected.expense.note)
                        OutlinedButton(onClick = { controller.openExisting(false) }, enabled = !state.saving) { Text("Edit expense") }
                        OutlinedButton(onClick = { controller.openExisting(true) }, enabled = !state.saving) { Text("Duplicate expense") }
                        TextButton(onClick = { deleteOpen = true }, enabled = !state.saving) { Text("Delete expense") }
                        TextButton(onClick = { controller.show(null) }) { Text("Back to expenses") }
                    }
                }
                items(selected.expense.items, key = { it.id.value }) { row ->
                    TrackerCard {
                        Text(row.name, style = MaterialTheme.typography.titleMedium)
                        Text("${row.quantity} × ₱${row.unitPrice.decimalText()}")
                        Text("₱${row.total.decimalText()}")
                        Text(row.category?.name ?: "Uncategorized")
                    }
                }
            }
            else -> {
                item {
                    Text("Your local purchases. Cloud synchronization is coming later.")
                    Button(onClick = controller::start, enabled = !state.loading && state.books.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Add expense") }
                    TextButton(onClick = controller::refresh, enabled = !state.loading) { Text("Refresh / retry") }
                    OutlinedButton(onClick = { filtersOpen = !filtersOpen }) { Text(if (filtersOpen) "Hide filters" else "Filters and views") }
                    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (state.error == null && state.saved.isEmpty()) Text("No expenses yet. Add your first purchase.")
                }
                if (filtersOpen) item { ExpenseFilterControls(state, controller) }
                item {
                    if (browsing.isFailure) Text(browsing.exceptionOrNull()?.message ?: "Enter valid filter values.", color = MaterialTheme.colorScheme.error)
                    else if (!state.loading && state.error == null && page != null) {
                        Text("${page.count} matching purchases · ${if (state.filter.categoryId.isEmpty()) "Purchase total" else "Matching items total"}: ₱${page.totalText}")
                        if (state.saved.isNotEmpty() && page.count == 0) Text("No expenses match these filters. Clear filters to see all purchases.")
                    }
                }
                items(page?.rows.orEmpty(), key = { it.saved.expense.id.value }) { match ->
                    val saved = match.saved
                    Card(onClick = { controller.show(saved.expense.id.value) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(saved.expense.items.first().name, style = MaterialTheme.typography.titleMedium)
                            Text("${saved.expense.date} · ${saved.expense.items.size} item(s)")
                            Text("₱${saved.expense.total.decimalText()}", style = MaterialTheme.typography.titleLarge)
                            if (state.filter.categoryId.isNotEmpty()) Text("Matching items: ₱${match.matchingTotal.decimalText()}")
                            Text(if (saved.pending) "Pending sync · on this phone" else "On this phone")
                            Text("View details")
                        }
                    }
                }
                if (page != null && page.pages > 1) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { controller.page(page.page - 1) }, enabled = page.page > 0) { Text("Previous") }
                        Text("${page.page + 1} / ${page.pages}")
                        OutlinedButton(onClick = { controller.page(page.page + 1) }, enabled = page.page + 1 < page.pages) { Text("Next") }
                    }
                }
            }
        }
    }
    if (deleteOpen && selected != null) AlertDialog(onDismissRequest = { deleteOpen = false },
        title = { Text("Delete this expense?") }, text = { Text("It will be removed from your list. Undo is available until another deletion or app close.") },
        confirmButton = { TextButton(onClick = { deleteOpen = false; controller.deleteSelected() }, enabled = !state.saving) { Text("Confirm delete") } },
        dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("Keep expense") } })
    if (dateOpen && draft != null) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = draft.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), yearRange = 1..9999)
        DatePickerDialog(onDismissRequest = { dateOpen = false }, confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { millis -> controller.edit { it.copy(date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()) } }
                dateOpen = false
            }, enabled = picker.selectedDateMillis != null) { Text("Use date") }
        }, dismissButton = { TextButton(onClick = { dateOpen = false }) { Text("Cancel") } }) { DatePicker(picker) }
    }
    if (discardOpen && draft != null) AlertDialog(onDismissRequest = { discardOpen = false },
        title = { Text("Discard this draft?") }, text = { Text("This expense has not been saved.") },
        confirmButton = { TextButton(onClick = { controller.discard(); discardOpen = false }) { Text("Discard draft") } },
        dismissButton = { TextButton(onClick = { discardOpen = false }) { Text("Keep editing") } })
}

@Composable
internal fun ChoiceField(label: String, value: String, choices: List<Pair<String,String>>, enabled: Boolean, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${choices.firstOrNull { it.first == value }?.second.orEmpty()}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { select(id); open = false }) }
        }
    }
}
