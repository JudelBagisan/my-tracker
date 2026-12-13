package com.mytracker.app.feature.expenses

import com.mytracker.app.feature.export.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.expense.*
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.core.sync.UploadState
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseScreen(controller: ExpenseController, modifier: Modifier = Modifier, pendingCount: Int? = null,
    upload: UploadState = UploadState(), retryUpload: () -> Unit = {}) {
    val state by controller.state.collectAsStateWithLifecycle()
    val draft = state.draft
    val selected = state.saved.firstOrNull { it.expense.id.value == state.selectedId }
    var dateOpen by rememberSaveable { mutableStateOf(false) }
    var discardOpen by rememberSaveable { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var reviewOpen by rememberSaveable { mutableStateOf(false) }
    var resyncOpen by rememberSaveable { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    var detailsOpen by rememberSaveable(draft?.id) { mutableStateOf(false) }
    val browsing = remember(state.saved, state.filter, state.page) { runCatching { browseExpenses(state.saved, state.filter, state.page) } }
    val page = browsing.getOrNull()
    val listState = rememberLazyListState()
    val mode = draft?.let { "draft-${it.id}" } ?: selected?.let { "detail-${it.expense.id.value}" } ?: "list"
    var scrollMode by rememberSaveable { mutableStateOf(mode) }
    var scrollPage by rememberSaveable { mutableIntStateOf(state.page) }
    LaunchedEffect(mode, state.error, state.page) {
        if (scrollMode != mode || state.error != null || scrollPage != state.page) listState.scrollToItem(0)
        scrollMode = mode
        scrollPage = state.page
    }
    BackHandler(enabled = draft != null || selected != null) {
        if (draft != null) { if (!state.saving) discardOpen = true } else controller.show(null)
    }
    LazyColumn(modifier.imePadding(), state = listState, contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            SectionTitle(if (draft != null) { if (draft.editing) "Edit expense" else "New expense" }
                else if (selected != null) "Expense details" else "Expenses") {
                if (draft != null || selected != null) {
                    IconButton(onClick = { if(draft != null) discardOpen = true else controller.show(null) }, enabled = !state.saving) {
                        TrackerIcon(R.drawable.ic_back, "Back to expenses")
                    }
                } else {
                    IconButton(onClick = { controller.refresh(); retryUpload() },
                        enabled = !state.loading && !state.saving && upload.phase != UploadPhase.UPLOADING) { TrackerIcon(R.drawable.ic_refresh, "Refresh expenses") }
                    key(state.saved, state.filter) {
                        ExportButton(page != null && page.count > 0 && !state.loading) { expenseCsv(state.saved, state.filter) }
                    }
                    IconButton(onClick = { filtersOpen = true }) { TrackerIcon(R.drawable.ic_filter, "Filters and views") }
                }
            }
        }
        state.error?.let { message -> item {
            Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } }
        if (draft == null && state.conflicts.isNotEmpty()) item {
            FilledTonalButton(onClick = { reviewOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                ActionLabel(R.drawable.ic_info, "Review changes (${state.conflicts.size})")
            }
        }
        if (draft == null) state.syncMessage?.let { message ->
            item {
                Text(message, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (state.undo != null && draft == null) item {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Expense deleted", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = controller::undoDelete, enabled = !state.saving) { ActionLabel(R.drawable.ic_undo, "Undo delete") }
                }
            }
        }
        when {
            draft != null -> {
                item {
                    if (state.conflicts.any { it.id == draft.id }) {
                        Text("Save your edits, then review both copies to finish syncing.", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (state.staleDraft) TextButton(onClick = controller::saveAsCopy) {
                        ActionLabel(R.drawable.ic_copy, "Create separate copy")
                    }
                    OutlinedButton(onClick = { dateOpen = true }, enabled = !state.saving) {
                        ActionLabel(R.drawable.ic_calendar, draft.date.toString())
                    }
                }
                items(draft.items, key = { it.id }) { row ->
                    TrackerCard {
                        val number = draft.items.indexOfFirst { it.id == row.id } + 1
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Item $number", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if(draft.items.size > 1) IconButton(onClick = { controller.edit { d -> d.copy(items = d.items.filterNot { it.id == row.id }) } }, enabled = !state.saving) {
                                TrackerIcon(R.drawable.ic_delete, "Remove item $number")
                            }
                        }
                        fun change(update: (ItemInput) -> ItemInput) = controller.edit { d ->
                            d.copy(items = d.items.map { if (it.id == row.id) update(it) else it })
                        }
                        OutlinedTextField(row.name, { value -> change { it.copy(name = value.take(120)) } },
                            label = { Text("Item $number name") }, singleLine = true, enabled = !state.saving, modifier = Modifier.fillMaxWidth())
                        val price: @Composable (Modifier) -> Unit = { fieldModifier ->
                            OutlinedTextField(row.price, { value -> change { it.copy(price = value.take(24)) } },
                                label = { Text("Unit price (PHP)") }, singleLine = true, enabled = !state.saving, modifier = fieldModifier,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        }
                        val quantity: @Composable (Modifier) -> Unit = { fieldModifier ->
                            OutlinedTextField(row.quantity, { value -> change { it.copy(quantity = value.take(6)) } },
                                label = { Text("Quantity") }, singleLine = true, enabled = !state.saving, modifier = fieldModifier,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                        if (LocalDensity.current.fontScale >= 1.3f) { price(Modifier.fillMaxWidth()); quantity(Modifier.fillMaxWidth()) }
                        else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { price(Modifier.weight(1.4f)); quantity(Modifier.weight(1f)) }
                        val categories = (state.saved.flatMap { it.expense.items }.mapNotNull { it.category } + draft.items.mapNotNull { it.category })
                            .filter { it.bookId.value == draft.bookId }
                        val names = (listOf("Food", "Transport", "Bills", "Shopping", "Health", "Other") + categories.map { it.name }).distinct()
                        ChoiceField("Category", row.category?.name.orEmpty(), listOf("" to "Uncategorized") + names.map { it to it }, !state.saving) { name ->
                            change { it.copy(category = if (name.isEmpty()) null else categories.firstOrNull { c -> c.name == name } ?:
                                ExpenseCategory(ExpenseId(java.util.UUID.nameUUIDFromBytes((draft.bookId + ":" + name).toByteArray(Charsets.UTF_8)).toString()), ExpenseId(draft.bookId), name)) }
                        }
                        val total = runCatching { row.domain().total.decimalText() }.getOrNull()
                        Text(total?.let { "Item total: ₱$it" } ?: "Enter item details", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                item {
                    OutlinedButton(onClick = { controller.edit { it.copy(items = it.items + ItemInput()) } },
                        enabled = !state.saving && draft.items.size < ExpenseLimits.MAX_ITEMS, modifier = Modifier.fillMaxWidth()) {
                        ActionLabel(R.drawable.ic_add, "Add another item")
                    }
                }
                item {
                    TextButton(onClick = { detailsOpen = !detailsOpen }) {
                        ActionLabel(if(detailsOpen) R.drawable.ic_close else R.drawable.ic_add, if(detailsOpen) "Hide optional details" else "Payment, note & book")
                    }
                    if(detailsOpen) TrackerCard {
                        ChoiceField("Payment method", draft.payment.name, PaymentMethod.entries.map { it.name to it.name.replace('_',' ').lowercase().replaceFirstChar(Char::uppercase) }, !state.saving) {
                            value -> controller.edit { it.copy(payment = PaymentMethod.valueOf(value)) }
                        }
                        OutlinedTextField(draft.note, { value -> controller.edit { it.copy(note = value.take(1000)) } },
                            label = { Text("Note (optional)") }, enabled = !state.saving, modifier = Modifier.fillMaxWidth())
                        ChoiceField("Expense book", draft.bookId, state.books.map { it.id to it.name }, !state.saving && !draft.editing) { id ->
                            controller.edit { it.copy(bookId = id, items = it.items.map { row -> row.copy(category = null) }) }
                        }
                    }
                }
                item {
                    TrackerCard(highlighted = true) {
                        val total = runCatching { draft.domain().total.decimalText() }.getOrNull()
                        Text("Grand total", style = MaterialTheme.typography.labelLarge)
                        Text(total?.let { "₱$it" } ?: "—", style = MaterialTheme.typography.displaySmall)
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(onClick = controller::save, enabled = !state.saving && !state.staleDraft, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            ActionLabel(R.drawable.ic_check, if (state.saving) "Saving…" else "Save expense")
                        }
                        Text("Saved on this phone", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            selected != null -> {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Purchase total", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                Box {
                                    IconButton(onClick = { actionsOpen = true }, enabled = !state.saving) { TrackerIcon(R.drawable.ic_more, "Expense actions") }
                                    DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                                        DropdownMenuItem(text = { Text("Duplicate expense") }, leadingIcon = { TrackerIcon(R.drawable.ic_copy) },
                                            onClick = { actionsOpen = false; controller.openExisting(true) })
                                        DropdownMenuItem(text = { Text("Delete expense", color = MaterialTheme.colorScheme.error) }, leadingIcon = { TrackerIcon(R.drawable.ic_delete) },
                                            onClick = { actionsOpen = false; deleteOpen = true })
                                    }
                                }
                            }
                            Text("₱${selected.expense.total.decimalText()}", style = MaterialTheme.typography.displaySmall)
                            ActionLabel(R.drawable.ic_calendar, selected.expense.date.toString())
                        }
                    }
                }
                item {
                    Button(onClick = { controller.openExisting(false) }, enabled = !state.saving, modifier = Modifier.fillMaxWidth()) {
                        ActionLabel(R.drawable.ic_edit, "Edit expense")
                    }
                }
                item { Text("Items", style = MaterialTheme.typography.titleLarge) }
                items(selected.expense.items, key = { it.id.value }) { row ->
                    TrackerCard {
                        Text(row.name, style = MaterialTheme.typography.titleMedium)
                        Text("${row.quantity} × ₱${row.unitPrice.decimalText()} · ${row.category?.name ?: "Uncategorized"}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("₱${row.total.decimalText()}", style = MaterialTheme.typography.titleLarge)
                    }
                }
                item {
                    TrackerCard {
                        ActionLabel(R.drawable.ic_expenses, state.books.firstOrNull { it.id == selected.expense.bookId.value }?.name ?: "Expense book")
                        Text(selected.expense.paymentMethod.name.replace('_',' ').lowercase().replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium)
                        if(selected.expense.note.isNotBlank()) Text(selected.expense.note)
                        Text(if(selected.pending) "Pending upload" else "Uploaded", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            else -> {
                if(state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if(page != null && !state.loading && state.error == null) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if(state.filter.categoryId.isEmpty()) "Total spending" else "Matching items total", style = MaterialTheme.typography.labelLarge)
                            Text("₱${page.totalText}", style = MaterialTheme.typography.displaySmall)
                            Text("${page.count} purchases · ${state.filter.period.name.lowercase().replaceFirstChar(Char::uppercase)}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    Button(onClick = controller::start, enabled = !state.loading && !state.saving && state.books.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { ActionLabel(R.drawable.ic_add, "Add expense") }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Purchases", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { filtersOpen = true }) { ActionLabel(R.drawable.ic_filter, "Filters") }
                    }
                    TextButton(onClick = { infoOpen = true }) { ActionLabel(R.drawable.ic_phone, upload.label(pendingCount ?: 0)) }
                    if (state.filter != controller.defaultFilter()) TextButton(onClick = { controller.filter(controller.defaultFilter()) }) { Text("Clear filters") }
                }
                if(browsing.isFailure) item { Text("Check your filters.", color = MaterialTheme.colorScheme.error) }
                if(page?.count == 0 && !state.loading && state.error == null) item {
                    TrackerCard {
                        IconTile(if(state.saved.isEmpty()) R.drawable.ic_expenses else R.drawable.ic_search)
                        Text(if(state.saved.isEmpty()) "Your first expense starts here" else "No matching expenses", style = MaterialTheme.typography.titleLarge)
                        Text(if(state.saved.isEmpty()) "Tap Add expense to get started." else "Try a different search or clear your filters.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(page?.rows.orEmpty(), key = { it.saved.expense.id.value }) { match ->
                    val expense = match.saved.expense
                    Card(onClick = { controller.show(expense.id.value) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(R.drawable.ic_expenses)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(expense.items.first().name, style = MaterialTheme.typography.titleMedium)
                                Text("${expense.date} · ${expense.items.size} item(s)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("₱${expense.total.decimalText()}", style = MaterialTheme.typography.titleLarge)
                                if(state.filter.categoryId.isNotEmpty()) Text("Matching: ₱${match.matchingTotal.decimalText()}", style = MaterialTheme.typography.bodyMedium)
                            }
                            TrackerIcon(R.drawable.ic_chevron)
                        }
                    }
                }
                if (page != null && page.pages > 1) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Page ${page.page + 1} of ${page.pages}", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { controller.page(page.page - 1) }, enabled = page.page > 0) { Text("Previous") }
                            OutlinedButton(onClick = { controller.page(page.page + 1) }, enabled = page.page + 1 < page.pages) { Text("Next") }
                        }
                    }
                }
            }
        }
    }
    if(filtersOpen) ExpenseFilterSheet(state, onDismiss = { filtersOpen = false }) { controller.filter(it); filtersOpen = false }
    LaunchedEffect(state.syncMessage) {
        if (state.syncMessage != null) {
            kotlinx.coroutines.delay(5000)
            controller.clearSyncMessage()
        }
    }
    if (reviewOpen && state.conflicts.isNotEmpty()) ConflictReview(state.conflicts, state.loading || state.saving,
        close = { reviewOpen = false }, edit = { reviewOpen = false; controller.editConflict(it) },
        resolve = { review, choice -> reviewOpen = false; controller.resolve(review, choice) })
    if (infoOpen) AlertDialog(onDismissRequest = { infoOpen = false }, icon = { TrackerIcon(R.drawable.ic_refresh) },
        title = { Text(upload.label(pendingCount ?: 0)) }, text = {
            Column {
                Text(when (upload.phase) {
                    UploadPhase.CONFLICT -> "Review both copies to finish syncing. Other purchases can still sync."
                    UploadPhase.INVALID -> "A queued change was rejected. Your changes are still on this phone."
                    else -> "Changes sync when connected. Missing purchases? Download the full history again."
                })
                TextButton(onClick = { infoOpen = false; resyncOpen = true },
                    enabled = !state.saving && !state.loading && upload.phase != UploadPhase.UPLOADING) { Text("Full sync") }
            }
        },
        confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("Close") } },
        dismissButton = { TextButton(onClick = { retryUpload(); infoOpen = false },
            enabled = upload.phase != UploadPhase.UPLOADING) { Text("Sync now") } })
    if (resyncOpen) AlertDialog(onDismissRequest = { resyncOpen = false },
        title = { Text("Download history again?") },
        text = { Text("This can use extra data. Unsynced purchases and changes under review stay on this phone.") },
        confirmButton = { TextButton(onClick = { resyncOpen = false; controller.restartSync() }) { Text("Start full sync") } },
        dismissButton = { TextButton(onClick = { resyncOpen = false }) { Text("Cancel") } })
    if (deleteOpen && selected != null) AlertDialog(onDismissRequest = { deleteOpen = false }, icon = { TrackerIcon(R.drawable.ic_delete) },
        title = { Text("Delete this expense?") }, text = { Text("You can undo until another deletion or app close.") },
        confirmButton = { TextButton(onClick = { deleteOpen = false; controller.deleteSelected() }, enabled = !state.saving) { Text("Confirm delete", color = MaterialTheme.colorScheme.error) } },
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
        title = { Text("Discard changes?") }, text = { Text("Your unsaved changes will be lost.") },
        confirmButton = { TextButton(onClick = { controller.discard(); discardOpen = false }) { Text("Discard draft") } },
        dismissButton = { TextButton(onClick = { discardOpen = false }) { Text("Keep editing") } })
}

@Composable
internal fun ChoiceField(label: String, value: String, choices: List<Pair<String,String>>, enabled: Boolean, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(choices.firstOrNull { it.first == value }?.second.orEmpty(), style = MaterialTheme.typography.bodyLarge)
            }
            TrackerIcon(R.drawable.ic_down)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { select(id); open = false }) }
        }
    }
}
