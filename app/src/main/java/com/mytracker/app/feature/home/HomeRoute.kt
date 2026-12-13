package com.mytracker.app.feature.home

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.core.sync.UploadState
import com.mytracker.app.feature.expenses.*
import com.mytracker.app.feature.insights.PersonalSpending
import com.mytracker.app.feature.insights.SpendingTotal
import java.math.BigInteger
import java.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal val reportingZone: ZoneId = ZoneId.of("Asia/Manila")

internal data class Dashboard(
    val book: LocalCollection,
    val date: LocalDate,
    val month: SpendingTotal,
    val today: SpendingTotal,
    val recent: List<SavedExpense>,
)

internal fun dashboard(accountId: String, state: ExpenseUiState, date: LocalDate): Dashboard? {
    val spending = PersonalSpending.from(accountId, state.books, state.saved, state.filter.bookId) ?: return null
    val report = spending.report(ExpenseFilter(ExpensePeriod.MONTH, date.toString()))
    return Dashboard(spending.book, date, report.total, report.days[date] ?: SpendingTotal(BigInteger.ZERO, 0, 0),
        spending.recent(4))
}

internal val LocalReportZone = androidx.compose.runtime.staticCompositionLocalOf { reportingZone }

@Composable
internal fun reportingDate(): LocalDate {
    val reportingZone = LocalReportZone.current
    val owner = LocalLifecycleOwner.current
    val date by produceState(LocalDate.now(reportingZone), owner, reportingZone) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = ZonedDateTime.now(reportingZone)
                value = now.toLocalDate()
                val next = value.plusDays(1).atStartOfDay(reportingZone)
                delay(Duration.between(now, next).toMillis().coerceAtLeast(1L))
            }
        }
    }
    return date
}

@Composable
internal fun isOffline(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(ConnectivityManager::class.java) } ?: return false
    fun disconnected() = manager.getNetworkCapabilities(manager.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
    var offline by remember(manager) { mutableStateOf(disconnected()) }
    DisposableEffect(manager) {
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                offline = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
            override fun onLost(network: Network) { offline = true }
        }
        manager.registerDefaultNetworkCallback(listener)
        onDispose { manager.unregisterNetworkCallback(listener) }
    }
    return offline
}

@Composable
internal fun HomeRoute(
    accountId: String, controller: ExpenseController, upload: UploadState, pending: Int,
    retry: () -> Unit, onOpenExpenses: () -> Unit, modifier: Modifier = Modifier,
    upcoming: (@Composable () -> Unit)? = null,
) {
    val state = controller.state.collectAsStateWithLifecycle().value
    val date = reportingDate()
    val offline = isOffline()
    val selected = state.filter.bookId
    val book = PersonalSpending.selectedBook(accountId, state.books, selected)
    val data = key(accountId, selected, book?.id, date) {
        produceState<Dashboard?>(null, state.books, state.saved) {
            value = withContext(Dispatchers.Default) { dashboard(accountId, state, date) }
        }.value
    }
    val available = book != null
    var draftPrompt by rememberSaveable { mutableStateOf(false) }

    fun browse(period: ExpensePeriod, id: String? = null) {
        if (state.draft != null) {
            draftPrompt = true
            return
        }
        controller.filter(ExpenseFilter(period, date.toString(), bookId = selected))
        controller.show(id)
        onOpenExpenses()
    }

    val problem = when {
        state.loading -> null
        state.books.isEmpty() -> if (offline) "Connect to set up your expense book." else "Couldn’t open your expense book."
        !available -> "Select a personal book in Expenses."
        else -> null
    }
    HomeScreen(
        data = data.takeIf { available }, date = date, modifier = modifier, problem = problem, upcoming = upcoming,
        chooseBook = !available && state.books.isNotEmpty(), showBook = selected.isNotEmpty(),
        busy = state.saving || state.loading, pending = pending, upload = upload, offline = offline,
        conflictIds = state.conflicts.mapTo(mutableSetOf()) { it.id }, drafting = state.draft != null,
        onAdd = {
            if (data != null && state.draft == null) controller.startInBook(data.book.id)
            onOpenExpenses()
        },
        onBrowse = { period -> browse(period) },
        onPurchase = { id -> browse(ExpensePeriod.ALL, id) },
        onSync = {
            when {
                state.conflicts.isNotEmpty() || upload.phase == UploadPhase.CONFLICT -> browse(ExpensePeriod.ALL)
                !available && state.books.isNotEmpty() -> onOpenExpenses()
                else -> { controller.refresh(); retry() }
            }
        },
    )
    if (draftPrompt) AlertDialog(
        onDismissRequest = { draftPrompt = false },
        title = { Text("Unfinished expense") },
        text = { Text("Save or discard your draft before opening another purchase.") },
        confirmButton = { TextButton(onClick = { draftPrompt = false; onOpenExpenses() }) { Text("Resume draft") } },
        dismissButton = { TextButton(onClick = { draftPrompt = false }) { Text("Cancel") } },
    )
}
