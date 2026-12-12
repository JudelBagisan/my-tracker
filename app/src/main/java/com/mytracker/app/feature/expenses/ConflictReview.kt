package com.mytracker.app.feature.expenses

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mytracker.app.R
import com.mytracker.app.core.database.ExpenseConflict
import com.mytracker.app.core.database.Resolution
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.expense.Expense

@Composable
internal fun ConflictReview(
    conflicts: List<ExpenseConflict>, busy: Boolean, close: () -> Unit,
    edit: (ExpenseConflict) -> Unit, resolve: (ExpenseConflict, Resolution) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var decision by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneVersion by rememberSaveable { mutableLongStateOf(0L) }
    var cloudVersion by rememberSaveable { mutableLongStateOf(0L) }
    val pair = conflicts.firstOrNull { it.id == selected }
    val action = decision?.let(Resolution::valueOf)
    val changed = pair != null && (phoneVersion != pair.phoneVersion || cloudVersion != pair.cloudVersion)
    fun back() {
        when {
            action != null -> decision = null
            pair != null -> selected = null
            else -> close()
        }
    }
    Dialog(onDismissRequest = ::back) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pair != null) IconButton(onClick = ::back) { TrackerIcon(R.drawable.ic_back, "Back") }
                    Text(if (pair == null) "Review changes" else if (action == null) "Compare" else "Confirm",
                        Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = close) { TrackerIcon(R.drawable.ic_close, "Close review") }
                }
                key(selected, decision, changed) {
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)) {
                        when {
                            pair == null -> items(conflicts, key = { it.id }) { row ->
                                Card(onClick = {
                                    selected = row.id
                                    decision = null
                                    phoneVersion = row.phoneVersion
                                    cloudVersion = row.cloudVersion
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(row.phone.items.first().name, style = MaterialTheme.typography.titleMedium)
                                            Text("${row.phone.date} · ₱${row.phone.total.decimalText()}", style = MaterialTheme.typography.bodyMedium)
                                            Text(when {
                                                row.cloudDeleted -> "Deleted in cloud"
                                                row.phoneDeleted -> "Deleted on phone"
                                                else -> "Edited on both"
                                            }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                        }
                                        TrackerIcon(R.drawable.ic_chevron)
                                    }
                                }
                            }
                            changed -> item {
                                Text("This expense changed again. Compare the latest copies before choosing.")
                                Button(onClick = {
                                    phoneVersion = pair.phoneVersion
                                    cloudVersion = pair.cloudVersion
                                    decision = null
                                }) { Text("Compare again") }
                            }
                            action != null -> item {
                                Text(when {
                                    action == Resolution.CLOUD && pair.cloudDeleted -> "Remove this purchase and discard the phone edits?"
                                    action == Resolution.CLOUD -> "Replace the phone copy with the cloud version? Unsynced changes will be discarded."
                                    pair.phoneDeleted -> "Delete the cloud purchase too?"
                                    pair.cloudDeleted -> "Restore the deleted cloud purchase with the phone copy?"
                                    else -> "Replace the cloud purchase with the phone copy?"
                                })
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { resolve(pair, action) }, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Text(if (action == Resolution.CLOUD) "Keep cloud copy" else "Apply phone changes")
                                }
                                TextButton(onClick = ::back, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                            }
                            else -> {
                                item { VersionCard("This phone", pair.phone, pair.phoneDeleted, true) }
                                item { VersionCard("Cloud", pair.cloud, pair.cloudDeleted, false) }
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { decision = Resolution.CLOUD.name },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Use cloud version") }
                                        if (!pair.phoneDeleted || !pair.cloudDeleted) {
                                            OutlinedButton(onClick = { decision = Resolution.PHONE.name },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Use phone version") }
                                        }
                                        TextButton(onClick = { edit(pair) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                            ActionLabel(R.drawable.ic_edit, "Edit phone copy")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionCard(title: String, expense: Expense, deleted: Boolean, phone: Boolean) {
    Surface(shape = MaterialTheme.shapes.medium, color = if (phone) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ActionLabel(if (phone) R.drawable.ic_phone else R.drawable.ic_refresh, title)
            Text(if (deleted) "Deleted" else "₱${expense.total.decimalText()}", style = MaterialTheme.typography.headlineSmall)
            Text("${expense.date} · ${expense.paymentMethod.name.lowercase().replace('_', ' ')}", style = MaterialTheme.typography.bodyMedium)
            expense.items.forEach { item ->
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                Text("${item.quantity} × ₱${item.unitPrice.decimalText()} · ${item.category?.name ?: "Uncategorized"}",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (expense.note.isNotBlank()) Text(expense.note, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
