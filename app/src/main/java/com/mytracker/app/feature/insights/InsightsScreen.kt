package com.mytracker.app.feature.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytracker.app.R
import com.mytracker.app.core.designsystem.*
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.core.sync.UploadState
import com.mytracker.app.feature.expenses.*
import com.mytracker.app.feature.home.*
import java.math.BigInteger
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val short = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val full = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
private val month = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

private fun dates(start: LocalDate, end: LocalDate): String {
    if (start == end) return start.format(full)
    return start.format(if (start.year == end.year) short else full) + " – " + end.format(full)
}

private fun ExpenseFilter.label(): String {
    val range = range() ?: return "All time"
    return when (period) {
        ExpensePeriod.MONTH -> range.start.format(month)
        ExpensePeriod.YEAR -> range.start.year.toString()
        else -> dates(range.start, range.endInclusive)
    }
}

internal fun ExpenseFilter.shift(direction: Long): ExpenseFilter? {
    val start = range()?.start ?: return null
    val next = when (period) {
        ExpensePeriod.DAY -> start.plusDays(direction)
        ExpensePeriod.WEEK -> start.plusWeeks(direction)
        ExpensePeriod.MONTH -> start.plusMonths(direction)
        ExpensePeriod.YEAR -> start.plusYears(direction)
        else -> return null
    }
    return if (next.year in 1..9999) copy(anchor = next.toString(), end = next.toString()) else null
}

private val filterSaver = listSaver<ExpenseFilter, String>(
    save = { listOf(it.period.name, it.anchor, it.end, it.search, it.bookId, it.categoryId, it.payment,
        it.contributorId, it.minimum, it.maximum) },
    restore = { ExpenseFilter(ExpensePeriod.valueOf(it[0]), it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8], it[9]) },
)

@Composable
internal fun InsightsScreen(accountId: String, controller: ExpenseController, upload: UploadState,
    pending: Int, retry: () -> Unit, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsStateWithLifecycle()
    val today = reportingDate()
    val offline = isOffline()
    var selected by rememberSaveable(accountId, stateSaver = filterSaver) {
        mutableStateOf(ExpenseFilter(ExpensePeriod.MONTH, today.toString(), bookId = state.filter.bookId))
    }
    var filters by rememberSaveable { mutableStateOf(false) }
    val filter = selected
    val book = PersonalSpending.selectedBook(accountId, state.books, filter.bookId)
    val snapshot = state
    val report = key(accountId, filter, book, snapshot.saved) {
        produceState<SpendingReport?>(null) {
            value = withContext(Dispatchers.Default) {
                PersonalSpending.from(accountId, snapshot.books, snapshot.saved, filter.bookId)?.report(filter)
            }
        }.value
    }
    val labels = remember(filter, book, state.saved) {
        buildList {
            book?.let { add(it.name) }
            if (filter.search.isNotBlank()) add("“${filter.search.trim()}”")
            if (filter.categoryId.isNotEmpty()) add(if (filter.categoryId == "uncategorized") "Uncategorized"
                else state.saved.asSequence().flatMap { it.expense.items }.mapNotNull { it.category }
                    .firstOrNull { it.id.value == filter.categoryId }?.name ?: "Unavailable category")
            if (filter.payment.isNotEmpty()) add(filter.payment.lowercase().replace('_',' ').replaceFirstChar(Char::uppercase))
            if (filter.contributorId.isNotEmpty()) add("Me")
            if (filter.minimum.isNotBlank()) add("From ₱${filter.minimum}")
            if (filter.maximum.isNotBlank()) add("Up to ₱${filter.maximum}")
        }.joinToString(" · ")
    }
    val status = when {
        book == null && !state.loading -> if (state.books.isEmpty()) "Connect to set up your expense book." else "Choose a personal book in Filters."
        state.conflicts.isNotEmpty() || upload.phase == UploadPhase.CONFLICT -> "Review changes in Expenses"
        offline -> "Offline · Saved spending"
        upload.phase in listOf(UploadPhase.PAUSED, UploadPhase.INVALID, UploadPhase.AUTH) -> "Sync paused · Saved spending"
        pending > 0 -> "$pending pending"
        else -> ""
    }
    InsightsContent(report, filter, labels, modifier, status, { filters = true }, { selected = it },
        { controller.refresh(); retry() })
    if (filters) ExpenseFilterSheet(state.copy(filter = filter), onDismiss = { filters = false }, report = true) {
        selected = it
        filters = false
    }
}

@Composable
internal fun InsightsContent(report: SpendingReport?, filter: ExpenseFilter, labels: String, modifier: Modifier,
    status: String, openFilters: () -> Unit, change: (ExpenseFilter) -> Unit, refresh: () -> Unit) {
    key(filter) {
        val list = rememberLazyListState()
        val compact by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        LazyColumn(modifier.padding(horizontal = 20.dp), state = list, contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            stickyHeader {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (compact) {
                            Column(Modifier.weight(1f)) {
                                Text(filter.label(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (labels.isNotEmpty()) Text(labels, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Text("Insights", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                            IconButton(onClick = refresh) { TrackerIcon(R.drawable.ic_refresh, "Refresh spending") }
                        }
                        IconButton(onClick = openFilters) { TrackerIcon(R.drawable.ic_filter, "Report filters") }
                    }
                }
            }
            item {
                val prev = filter.shift(-1)
                val next = filter.shift(1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (prev != null || next != null) IconButton(enabled = prev != null, onClick = { prev?.let(change) }) {
                        TrackerIcon(R.drawable.ic_back, "Previous period")
                    }
                    TextButton(onClick = openFilters, modifier = Modifier.weight(1f)) {
                        ActionLabel(R.drawable.ic_down, filter.label())
                    }
                    if (prev != null || next != null) IconButton(enabled = next != null, onClick = { next?.let(change) }) {
                        TrackerIcon(R.drawable.ic_chevron, "Next period")
                    }
                }
                if (labels.isNotEmpty()) Text(labels, style = MaterialTheme.typography.bodyMedium)
                if (status.isNotEmpty()) ActionLabel(R.drawable.ic_info, status)
            }
            if (report == null) {
                if (status.isBlank() || labels.isNotBlank()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else {
                item {
                    TrackerCard(highlighted = true) {
                        val count = report.total.purchases
                        Text("Total spent · " + if (count == 1) "1 purchase" else "$count purchases",
                            style = MaterialTheme.typography.titleMedium)
                        Text(pesos(report.total.centavos), style = MaterialTheme.typography.headlineLarge)
                        report.comparison?.let { comparison ->
                            val delta = comparison.deltaCentavos
                            val direction = when (delta.signum()) { 1 -> "more"; -1 -> "less"; else -> "" }
                            val changeText = if (delta.signum() == 0) "No change" else
                                "${pesos(delta.abs())} $direction" + (comparison.percent?.let { " (${it.abs()}%)" } ?: "")
                            Text(changeText, style = MaterialTheme.typography.titleMedium)
                            Text("vs ${pesos(comparison.previous.centavos)} · ${dates(comparison.range.start, comparison.range.endInclusive)}",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (report.days.isEmpty()) item {
                    TrackerCard {
                        ActionLabel(R.drawable.ic_expenses, "No matching expenses")
                        OutlinedButton(onClick = openFilters) { Text("Change filters") }
                    }
                } else {
                    item { Trend(report, filter) }
                    item {
                        TrackerCard {
                            TrackerHeading("By category")
                            report.categories.forEach {
                                AmountLine(it.name, it.centavos)
                                LinearProgressIndicator(progress = { ratio(it.centavos, report.total.centavos) },
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics { })
                            }
                        }
                    }
                    item {
                        TrackerCard {
                            TrackerHeading("Largest purchases")
                            report.largest.forEachIndexed { index, match ->
                                val expense = match.saved.expense
                                val lines = filter.matchingItems(expense)
                                val extra = if (lines.size > 1) " +${lines.size - 1}" else ""
                                AmountLine("${index + 1}. ${lines.first().name}$extra", match.matchingTotal.centavos.toBigInteger(),
                                    expense.date.format(full) + if (match.saved.pending) " · Pending" else "")
                            }
                        }
                    }
                    item {
                        TrackerCard {
                            TrackerHeading("Top items")
                            report.topItems.take(5).forEach {
                                AmountLine(it.name.replaceFirstChar(Char::uppercase), it.centavos, "Qty ${it.quantity}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AmountLine(label: String, value: BigInteger, detail: String? = null) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        if (LocalDensity.current.fontScale >= 1.3f || value.toString().length > 10) {
            Text(label)
            Text(pesos(value), style = MaterialTheme.typography.titleMedium)
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f))
            Text(pesos(value), style = MaterialTheme.typography.titleMedium)
        }
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private fun ratio(value: BigInteger, maximum: BigInteger) =
    if (maximum.signum() == 0) 0f else (value.toDouble() / maximum.toDouble()).toFloat()

@Composable
private fun Trend(report: SpendingReport, filter: ExpenseFilter) {
    val bars = remember(report, filter) { report.trend(filter) }
    val peak = bars.maxBy { it.amount }
    val color = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outlineVariant
    fun label(bar: TrendBar) = if (filter.period == ExpensePeriod.YEAR) bar.start.format(month) else dates(bar.start, bar.end)
    val summary = "Peak ${pesos(peak.amount)} · ${label(peak)}"
    var expanded by rememberSaveable { mutableStateOf(false) }
    TrackerCard {
        TrackerHeading("Spending trend")
        Text(summary, style = MaterialTheme.typography.bodyMedium)
        Canvas(Modifier.fillMaxWidth().height(124.dp).semantics {
            contentDescription = "Spending in pesos, ${bars.size} periods. $summary. Show values for the full list."
        }) {
            val step = size.width / bars.size
            val width = minOf(36.dp.toPx(), step * 0.7f)
            drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            bars.forEachIndexed { i, bar ->
                val height = size.height * ratio(bar.amount, peak.amount)
                drawRect(color, Offset(step * (i + 0.5f) - width / 2, size.height - height), Size(width, height))
            }
        }
        val first = bars.first().start
        val last = bars.last().end
        if (first == last || LocalDensity.current.fontScale >= 1.3f) {
            Text(dates(first, last), style = MaterialTheme.typography.labelLarge)
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val format = if (first.year == last.year) short else full
            Text(first.format(format), style = MaterialTheme.typography.labelLarge)
            if (bars.size > 6 && first.year == last.year) {
                Text(bars[bars.size / 2].start.format(short), style = MaterialTheme.typography.labelLarge)
            }
            Text(last.format(format), style = MaterialTheme.typography.labelLarge)
        }
        TextButton(onClick = { expanded = !expanded }) {
            ActionLabel(if (expanded) R.drawable.ic_close else R.drawable.ic_down, if (expanded) "Hide values" else "Show values")
        }
        if (expanded) bars.forEach { AmountLine(label(it), it.amount) }
    }
}
