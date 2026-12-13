package com.mytracker.app.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.core.sync.UploadState
import com.mytracker.app.feature.expenses.ExpensePeriod
import com.mytracker.app.feature.expenses.SavedExpense
import java.math.BigInteger
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val fullDate = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.ENGLISH)
private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val datedYear = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
internal fun pesos(centavos: BigInteger): String = String.format(Locale.US, "₱%,.2f", centavos.toBigDecimal(2))

@Composable
internal fun HomeScreen(
    data: Dashboard?, date: LocalDate, onAdd: () -> Unit, onBrowse: (ExpensePeriod) -> Unit,
    onPurchase: (String) -> Unit, onSync: () -> Unit, modifier: Modifier = Modifier,
    chooseBook: Boolean = false, showBook: Boolean = false,
    problem: String? = null, busy: Boolean = false, pending: Int = 0, upload: UploadState = UploadState(),
    upcoming: (@Composable () -> Unit)? = null,
    offline: Boolean = false, conflictIds: Set<String> = emptySet(), drafting: Boolean = false,
) {
    val large = LocalDensity.current.fontScale >= 1.3f
    val reviewing = conflictIds.isNotEmpty() || upload.phase == UploadPhase.CONFLICT
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val status: @Composable () -> Unit = {
            val label = when {
                reviewing -> "Review changes"
                offline -> if (pending > 0) "Offline · $pending pending" else "Offline"
                upload.phase == UploadPhase.AUTH -> "Sign in again"
                upload.phase == UploadPhase.INVALID -> "Sync issue"
                upload.phase == UploadPhase.PAUSED -> "Retry sync"
                upload.phase == UploadPhase.RETRYING -> "Retrying"
                upload.phase == UploadPhase.UPLOADING -> "Syncing…"
                pending > 0 -> "$pending pending"
                upload.phase == UploadPhase.FINISHED -> "Synced"
                else -> "Sync"
            }
            TextButton(onClick = onSync, enabled = !busy && (reviewing || upload.phase != UploadPhase.UPLOADING),
                modifier = Modifier.heightIn(min = 48.dp)) {
                ActionLabel(when {
                    reviewing -> R.drawable.ic_info
                    offline -> R.drawable.ic_phone
                    upload.phase == UploadPhase.FINISHED && pending == 0 -> R.drawable.ic_check
                    else -> R.drawable.ic_refresh
                }, label)
            }
        }
        if (large) {
            SectionTitle("Overview", date.format(fullDate))
            status()
        } else SectionTitle("Overview", date.format(fullDate)) { status() }
        when {
            problem != null -> TrackerCard {
                ActionLabel(R.drawable.ic_info, problem)
                OutlinedButton(onClick = onSync) { Text(if (chooseBook) "Open expenses" else "Retry") }
            }
            data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> {
                if (showBook) ActionLabel(R.drawable.ic_expenses, data.book.name)
                SpendingCard(data, drafting, !busy, onAdd, onBrowse)
                upcoming?.invoke()
                if (large) {
                    RecentTitle()
                    TextButton(onClick = { onBrowse(ExpensePeriod.ALL) }) { Text("View all") }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    RecentTitle()
                    TextButton(onClick = { onBrowse(ExpensePeriod.ALL) }) { Text("View all") }
                }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth()) {
                        if (data.recent.isEmpty()) {
                            Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                IconTile(R.drawable.ic_expenses)
                                Text(if (upload.phase == UploadPhase.UPLOADING) "Checking purchases…"
                                    else if (upload.phase == UploadPhase.AUTH || upload.phase == UploadPhase.PAUSED || offline)
                                        "No purchases on this phone" else "No purchases yet", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        data.recent.forEachIndexed { index, row ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            PurchaseRow(row, date, row.expense.id.value in conflictIds) { onPurchase(row.expense.id.value) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTitle() {
    Text("Recent expenses", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
private fun SpendingCard(data: Dashboard, drafting: Boolean, enabled: Boolean, add: () -> Unit, browse: (ExpensePeriod) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val monthAmount = pesos(data.month.centavos)
    val large = LocalDensity.current.fontScale >= 1.3f
    Surface(shape = MaterialTheme.shapes.large, color = palette.primary, contentColor = palette.onPrimary) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                val center = Offset(size.width, 12.dp.toPx())
                for (radius in listOf(52, 76, 100, 124)) {
                    drawCircle(palette.onPrimary.copy(alpha = 0.11f), radius.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                }
            }
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "View month expenses") {
                    browse(ExpensePeriod.MONTH)
                }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackerIcon(R.drawable.ic_calendar, modifier = Modifier.size(20.dp))
                        Text(data.date.format(monthTitle), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TrackerIcon(R.drawable.ic_chevron)
                    }
                    Text(monthAmount, style = when {
                        large || monthAmount.length > 13 -> MaterialTheme.typography.headlineSmall
                        else -> MaterialTheme.typography.displaySmall
                    })
                }
                HorizontalDivider(color = palette.onPrimary.copy(alpha = 0.25f))
                val today = pesos(data.today.centavos)
                val todayModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "View today’s expenses") { browse(ExpensePeriod.DAY) }
                if (large || today.length > 13) Column(todayModifier) {
                    Text("Today", style = MaterialTheme.typography.bodyMedium)
                    Text(today, style = MaterialTheme.typography.titleLarge)
                } else Row(todayModifier, verticalAlignment = Alignment.CenterVertically) {
                    Text("Today", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(today, style = MaterialTheme.typography.titleLarge)
                    TrackerIcon(R.drawable.ic_chevron, modifier = Modifier.padding(start = 8.dp))
                }
                Button(onClick = add, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.surface, contentColor = palette.onSurface)) {
                    ActionLabel(if (drafting) R.drawable.ic_edit else R.drawable.ic_add, if (drafting) "Resume draft" else "Add expense")
                }
            }
        }
    }
}

@Composable
private fun PurchaseRow(row: SavedExpense, today: LocalDate, conflict: Boolean, onClick: () -> Unit) {
    val expense = row.expense
    val first = expense.items.first()
    val amount = pesos(BigInteger.valueOf(expense.total.centavos))
    val stacked = LocalDensity.current.fontScale >= 1.3f || amount.length > 10
    val date = when (expense.date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> expense.date.format(if (expense.date.year == today.year) shortDate else datedYear)
    }
    val status = when {
        conflict -> " · Review"
        row.pending -> " · Pending"
        else -> ""
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(when (first.category?.name) {
            "Food" -> R.drawable.ic_food
            "Transport" -> R.drawable.ic_transport
            "Shopping" -> R.drawable.ic_bag
            "Health" -> R.drawable.ic_health
            "Bills" -> R.drawable.ic_bills
            else -> R.drawable.ic_expenses
        })
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(first.name + if (expense.items.size > 1) " +${expense.items.size - 1}" else "",
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(date + status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (stacked) Text(amount, style = MaterialTheme.typography.titleMedium)
        }
        if (!stacked) Text(amount, style = MaterialTheme.typography.titleMedium)
    }
}
