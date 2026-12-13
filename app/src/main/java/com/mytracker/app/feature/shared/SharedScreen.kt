package com.mytracker.app.feature.shared

import com.mytracker.app.feature.export.*
import com.mytracker.app.feature.home.isOffline
import com.mytracker.app.core.sync.UploadPhase
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.calendar.*
import com.mytracker.app.feature.expenses.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val shortDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
private enum class DialogKind { CREATE, JOIN, INVITE }

@Composable
internal fun SharedScreen(account: String, controller: SharedController, modifier: Modifier = Modifier,
    phase: UploadPhase = UploadPhase.IDLE) {
    val offline = isOffline()
    val s by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(account, s.account) { if (account == s.account) controller.refresh() }
    if (account != s.account) return
    val c = s.selected
    var dialog by remember(account) { mutableStateOf<DialogKind?>(null) }
    var confirm by remember(account, c, s.managing) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var chooseZone by remember { mutableStateOf(false) }
    val draft = s.draft
    fun back() {
        if (s.busy) return
        when {
            draft != null -> confirm = "Discard this draft?" to { controller.update(null) }
            s.managing -> controller.open(c?.id)
            else -> controller.open()
        }
    }
    BackHandler(c != null) { back() }
    if (chooseZone && draft is Draft.Activity) {
        ZonePicker(modifier, { chooseZone = false }) { zone ->
            controller.update(Draft.Activity(draft.value.copy(zone = zone)))
            chooseZone = false
        }
        return
    }
    val active = !s.busy
    val scroll = rememberLazyListState()
    LaunchedEffect(c?.id, s.managing, draft != null, s.error) { scroll.scrollToItem(0) }
    LazyColumn(modifier.imePadding(), state = scroll, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (c == null) {
                SectionTitle("Collections", if (offline) "Offline" else "Shared") {
                    IconButton(controller::refresh, enabled = active) { TrackerIcon(R.drawable.ic_refresh, "Refresh") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::back, enabled = active) { TrackerIcon(R.drawable.ic_back, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                        Text((if (c.book) "Expense book" else "Calendar") + " · " + c.role.label,
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    if (draft == null && !s.managing && s.downloaded) key(c.id, s.records, s.pending) {
                        ExportButton(active && s.records.isNotEmpty() && s.conflicts.isEmpty()) {
                            val pending = s.pending.mapTo(hashSetOf()) { it.id }
                            if (c.book) expenseCsv(s.records.map {
                                SavedExpense(requireNotNull(it.expense), it.id in pending, it.creator, it.revision)
                            }, ExpenseFilter(bookId = c.id), c.name, c.id)
                            else activityCsv(s.records.mapNotNull { it.event }, null, AgendaFilter(), pending, c.name, c.id, controller.reportingZone)
                        }
                    }
                    if (draft == null) IconButton(controller::refresh, enabled = active) {
                        TrackerIcon(R.drawable.ic_refresh, "Refresh")
                    }
                }
            }
            if (draft == null && !s.managing) {
                val pending = if (c == null) s.pendingCount else s.pending.size
                val message = when {
                    offline && c != null -> "Offline"
                    phase == UploadPhase.AUTH -> "Sign in again to sync"
                    phase in setOf(UploadPhase.PAUSED, UploadPhase.RETRYING) -> "Sync paused · Refresh to retry"
                    !s.downloaded -> "Waiting for first sync"
                    phase == UploadPhase.UPLOADING -> "Syncing…"
                    else -> ""
                }
                val summary = listOf(message, if (pending > 0) "$pending pending" else "")
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.labelLarge)
            }
            if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            s.error?.let { Text(it, Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error) }
        }
        when {
            c == null -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button({ dialog = DialogKind.CREATE }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = active) {
                            ActionLabel(R.drawable.ic_add, "Create")
                        }
                        OutlinedButton({ dialog = DialogKind.JOIN }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = active) {
                            ActionLabel(R.drawable.ic_shared, "Join")
                        }
                    }
                }
                items(s.recovered, key = { it.operation }) { note ->
                    RecoveryCard(note) {
                        confirm = "Delete this private draft?" to { controller.dismiss(note) }
                    }
                }
                if (s.collections.isEmpty() && s.ready && s.error == null && !offline && phase == UploadPhase.FINISHED) item {
                    TrackerCard(highlighted = true) {
                        IconTile(R.drawable.ic_shared)
                        Text("Plan together", style = MaterialTheme.typography.titleLarge)
                        Text("Create a separate expense book or calendar, or join with a code.")
                    }
                }
                items(s.collections, key = { it.id }) { entry ->
                    TrackerCard(Modifier.clickable(enabled = active) { controller.open(entry.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconTile(if (entry.book) R.drawable.ic_expenses else R.drawable.ic_calendar)
                            Column(Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                Text((if (entry.book) "Book" else "Calendar") + " · " + entry.role.label,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            TrackerIcon(R.drawable.ic_chevron)
                        }
                    }
                }
            }
            draft != null -> {
                item {
                    when (draft) {
                        is Draft.Activity -> EventFields(draft.value, { change ->
                            controller.update(Draft.Activity(change(draft.value)))
                        }, active, allowReminders = false) { chooseZone = true }
                        is Draft.Purchase -> PurchaseFields(draft.value, active) { controller.update(Draft.Purchase(it)) }
                    }
                }
                item { TrackerButton("Save", controller::save, Modifier.fillMaxWidth(), enabled = active) }
            }
            s.managing -> {
                item {
                    TrackerButton("Invite someone", { dialog = DialogKind.INVITE }, Modifier.fillMaxWidth(), active)
                    Text("Members", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                }
                items(s.members, key = { it.id }) { m ->
                    TrackerCard {
                        Text(s.person(m.id), style = MaterialTheme.typography.titleMedium)
                        if (m.role == Role.OWNER) Text("Owner") else {
                            RoleField(m.role, active) { role ->
                                if (role != m.role) confirm = "Change " + s.person(m.id) + " to " + role.label + "?" to {
                                    controller.change(m, role)
                                }
                            }
                            if (m.role == Role.EDITOR) TextButton({
                                confirm = "Transfer " + c.name + " to " + s.person(m.id) +
                                    "? You become an editor and unused invitations expire." to { controller.transfer(m) }
                            }, enabled = active) { ActionLabel(R.drawable.ic_shared, "Transfer ownership") }
                            TextButton({ confirm = "Remove " + s.person(m.id) + " from " + c.name + "?" to {
                                controller.change(m, null)
                            } }, enabled = active) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                if (s.invitations.isNotEmpty()) item { Text("Active invitations", style = MaterialTheme.typography.titleMedium) }
                items(s.invitations, key = { it.id }) { invite ->
                    TrackerCard {
                        val date = OffsetDateTime.parse(invite.expires).atZoneSameInstant(controller.reportingZone)
                        Text(invite.role.label + " · " + invite.id.take(8), style = MaterialTheme.typography.titleMedium)
                        Text("Expires " + date.format(shortDate))
                        TextButton({ confirm = "Revoke this invitation?" to { controller.revoke(invite) } },
                            enabled = active) { Text("Revoke") }
                    }
                }
            }
            else -> {
                items(s.conflicts, key = { it.edit.operation }) { pair ->
                    ReviewChange(pair, active) { keepPhone ->
                        confirm = (if (keepPhone && pair.server == null) "Save changes privately?" else
                            if (keepPhone) "Replace the shared version?" else "Discard your local changes?") to {
                            controller.review(pair, keepPhone)
                        }
                    }
                }
                item {
                    TrackerCard(highlighted = true) {
                        Text(if (c.book) "Total spent · All time" else "Activities",
                            style = MaterialTheme.typography.labelLarge)
                        Text(if (!s.downloaded) "—" else if (c.book) "₱" + s.records.fold(PhpMoney.ZERO) { total, r -> total + requireNotNull(r.expense).total }.decimalText()
                            else s.records.size.toString(), style = MaterialTheme.typography.headlineLarge)
                        if (!c.role.canEdit) ActionLabel(R.drawable.ic_lock, "Read only")
                        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button({ controller.edit() }, enabled = active, modifier = Modifier.heightIn(min = 48.dp)) {
                                ActionLabel(R.drawable.ic_add, "Add")
                            }
                            if (c.role == Role.OWNER) TextButton({ controller.open(c.id, true) }, enabled = active) {
                                ActionLabel(R.drawable.ic_shared, "Members")
                            }
                        }
                    }
                }
                if (s.records.isEmpty() && s.downloaded) item { Text(if (c.book) "No expenses yet" else "No activities yet") }
                items(s.records, key = { it.id }) { record ->
                    RecordCard(record, s, edit = { controller.edit(record) }, remove = {
                        confirm = "Delete " + record.title.take(60) + " for everyone?" to { controller.delete(record) }
                    })
                }
            }
        }
    }
    dialog?.let { mode ->
        CollectionDialog(mode, { dialog = null }) { input, book, role, key ->
            dialog = null
            when (mode) {
                DialogKind.CREATE -> controller.create(input, book, key)
                DialogKind.JOIN -> controller.join(input)
                DialogKind.INVITE -> controller.invite(role)
            }
        }
    }
    confirm?.let { (message, action) ->
        AlertDialog(onDismissRequest = { confirm = null },
            text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ confirm = null; action() }) { Text("Confirm") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
    s.token?.let { token -> TokenDialog(token, controller::hideToken) }
}

@Composable
private fun RecordCard(record: Record, state: SharedState, edit: () -> Unit, remove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TrackerCard(Modifier.clickable { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(record.date.format(shortDate), style = MaterialTheme.typography.labelMedium)
                Text(record.title, style = MaterialTheme.typography.titleMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                record.event?.let { Text(it.hours() + " · " + it.status.label, style = MaterialTheme.typography.bodyMedium) }
            }
            record.expense?.let { Text("₱" + it.total.decimalText(), style = MaterialTheme.typography.titleMedium) }
            TrackerIcon(if (expanded) R.drawable.ic_down else R.drawable.ic_chevron,
                if (expanded) "Collapse details" else "Show details")
        }
        if (expanded) {
            record.expense?.let { e ->
                e.items.forEach { Text(it.name + " · " + it.quantity + " × ₱" + it.unitPrice.decimalText() +
                    (it.category?.let { category -> " · " + category.name } ?: "")) }
                if (e.paymentMethod != PaymentMethod.UNSPECIFIED) Text(e.paymentMethod.name.replace('_',' '))
                if (e.note.isNotBlank()) Text(e.note)
            }
            record.event?.let { e ->
                listOfNotNull(e.zone, e.location, e.notes).filter { it.isNotBlank() }.forEach { Text(it) }
            }
            Text("Created by " + state.person(record.creator) + "\nLast edit by " + state.person(record.editor),
                style = MaterialTheme.typography.bodySmall)
            val pending = state.pending.find { it.id == record.id }
            if (pending != null) Text(if (pending.conflict) "Needs review" else "Pending upload")
            if (state.selected?.role?.canEdit == true && pending?.attempted != true && pending?.conflict != true) Row {
                TextButton(edit, enabled = !state.busy) { ActionLabel(R.drawable.ic_edit, "Edit") }
                TextButton(remove, enabled = !state.busy) { ActionLabel(R.drawable.ic_delete, "Delete") }
            }
        }
    }
}

@Composable
private fun RoleField(role: Role, enabled: Boolean, change: (Role) -> Unit) {
    ChoiceField("Access", role.name, listOf(Role.VIEWER, Role.EDITOR).map { it.name to it.label }, enabled) {
        change(Role.valueOf(it))
    }
}

@Composable
private fun CollectionDialog(mode: DialogKind, close: () -> Unit, submit: (String, Boolean, Role, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var book by remember { mutableStateOf(true) }
    var role by remember { mutableStateOf(Role.VIEWER) }
    val key = remember { UUID.randomUUID().toString() }
    val label = when (mode) {
        DialogKind.CREATE -> "Create collection"
        DialogKind.JOIN -> "Join with code"
        DialogKind.INVITE -> "Create invitation"
    }
    AlertDialog(onDismissRequest = close, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (mode) {
                DialogKind.CREATE -> {
                    ChoiceField("Type", if (book) "book" else "calendar",
                        listOf("book" to "Expense book", "calendar" to "Calendar"), true) { book = it == "book" }
                    OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true)
                }
                DialogKind.JOIN -> OutlinedTextField(name, { name = it.trim().take(128) }, label = { Text("Invitation code") })
                DialogKind.INVITE -> {
                    RoleField(role, true) { role = it }
                    Text(if (role == Role.VIEWER) "Can view records and totals." else "Can add, edit and delete records.")
                    Text("One use · Expires in 7 days", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }, confirmButton = {
        val valid = when (mode) {
            DialogKind.CREATE -> name.isNotBlank()
            DialogKind.JOIN -> name.matches(Regex("[0-9a-f]{64}"))
            DialogKind.INVITE -> true
        }
        TextButton({ submit(name, book, role, key) }, enabled = valid) { Text(if (mode == DialogKind.JOIN) "Join" else "Create") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
private fun TokenDialog(token: String, close: () -> Unit) {
    val context = LocalContext.current
    var copied by remember(token) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Text("Invitation ready") }, text = {
        Text("Copy the code now and send it privately. The first person to use it can join. You won’t see it again.")
    }, confirmButton = {
        TextButton({
            val clip = ClipData.newPlainText("My Tracker invitation", token)
            if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            copied = true
        }) { ActionLabel(R.drawable.ic_copy, if (copied) "Copied" else "Copy code") }
    }, dismissButton = { TextButton(close) { Text("Done") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseFields(draft: ExpenseDraft, enabled: Boolean, change: (ExpenseDraft) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val width = Modifier.fillMaxWidth()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PickerButton("Date", draft.date.format(shortDate), enabled) { choosing = true }
        draft.items.forEachIndexed { index, line ->
            key(line.id) {
                TrackerCard {
                    fun replace(next: ItemInput) = change(draft.copy(items = draft.items.toMutableList().apply { set(index, next) }))
                    OutlinedTextField(line.name, { replace(line.copy(name = it.take(120))) }, width, enabled = enabled,
                        label = { Text("Item name") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(line.price, { replace(line.copy(price = it)) }, Modifier.weight(1.5f),
                            enabled = enabled, label = { Text("Price (₱)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        OutlinedTextField(line.quantity, { replace(line.copy(quantity = it)) }, Modifier.weight(1f),
                            enabled = enabled, label = { Text("Qty") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    val category = line.category
                    OutlinedTextField(category?.name.orEmpty(), { value ->
                        replace(line.copy(category = value.take(80).takeIf { it.isNotBlank() }?.let { name ->
                            ExpenseCategory(ExpenseId(UUID.randomUUID().toString()), ExpenseId(draft.bookId), name)
                        }))
                    }, width, enabled = enabled, label = { Text("Category (optional)") }, singleLine = true)
                    if (draft.items.size > 1) TextButton({
                        change(draft.copy(items = draft.items - line))
                    }, enabled = enabled) { Text("Remove item") }
                }
            }
        }
        if (draft.items.size < ExpenseLimits.MAX_ITEMS) TextButton({
            change(draft.copy(items = draft.items + ItemInput()))
        }, enabled = enabled) { ActionLabel(R.drawable.ic_add, "Add item") }
        ChoiceField("Payment", draft.payment.name, PaymentMethod.entries.map { it.name to it.name.replace('_', ' ') }, enabled) {
            change(draft.copy(payment = PaymentMethod.valueOf(it)))
        }
        OutlinedTextField(draft.note, { change(draft.copy(note = it.take(1000))) }, width,
            enabled = enabled, label = { Text("Note") })
        val total = runCatching { draft.domain().total.decimalText() }.getOrNull()
        Text(if (total == null) "Total —" else "Total ₱" + total, style = MaterialTheme.typography.titleLarge)
    }
    if (choosing) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = draft.date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            yearRange = 1..9999)
        DatePickerDialog(onDismissRequest = { choosing = false }, confirmButton = {
            TextButton({
                picker.selectedDateMillis?.let { change(draft.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) }
                choosing = false
            }, enabled = picker.selectedDateMillis != null) { Text("Use date") }
        }, dismissButton = { TextButton({ choosing = false }) { Text("Cancel") } }) { DatePicker(picker) }
    }
}
private fun Record?.description(): String = when {
    this == null -> "Deleted"
    expense != null -> listOf(date.toString(), expense.items.joinToString("\n") {
        it.name + " · " + it.quantity + " × ₱" + it.unitPrice.decimalText() + " " + it.category?.name.orEmpty()
    }, expense.paymentMethod.name, expense.note).filter(String::isNotBlank).joinToString("\n")
    else -> requireNotNull(event).let { e ->
        listOfNotNull(e.title, date.toString() + " · " + e.hours(), e.zone, e.status.label, e.location, e.notes)
            .filter(String::isNotBlank).joinToString("\n")
    }
}

@Composable
private fun ReviewChange(pair: Divergence, active: Boolean, decide: (Boolean) -> Unit) {
    var open by remember(pair) { mutableStateOf(false) }
    OutlinedButton({ open = true }, enabled = active, modifier = Modifier.fillMaxWidth()) {
        ActionLabel(R.drawable.ic_info, "Review · " + (pair.phone ?: pair.server)?.title.orEmpty().take(35))
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Choose a version") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This phone", style = MaterialTheme.typography.titleMedium)
                Text(pair.phone.description())
                HorizontalDivider()
                Text("Shared", style = MaterialTheme.typography.titleMedium)
                Text(pair.server.description())
                Text(if (pair.server == null) "Recover saves your edits privately."
                    else "Your choice replaces the other version.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            TextButton({ open = false; decide(true) }, enabled = active) {
                Text(if (pair.server == null) "Recover" else "Use phone")
            }
        }, dismissButton = { TextButton({ open = false; decide(false) }, enabled = active) { Text("Use shared") } })
}

@Composable
private fun RecoveryCard(note: com.mytracker.app.core.database.RecoveredEdit, discard: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TrackerCard {
        TextButton({ expanded = !expanded }) { ActionLabel(R.drawable.ic_lock, "Private draft · " + note.reason) }
        if (expanded) {
            Text("Select text to copy your changes. This draft won’t upload.", style = MaterialTheme.typography.bodyMedium)
            androidx.compose.foundation.text.selection.SelectionContainer { Text(note.changes) }
            TextButton(discard) { Text("Delete draft", color = MaterialTheme.colorScheme.error) }
        }
    }
}
