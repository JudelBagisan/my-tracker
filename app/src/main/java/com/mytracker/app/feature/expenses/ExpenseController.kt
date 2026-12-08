package com.mytracker.app.feature.expenses

import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.expense.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ItemInput(val id: String = UUID.randomUUID().toString(), val name: String = "", val price: String = "", val quantity: String = "1") {
    fun domain() = ExpenseItem(ExpenseId(id), name.trim(), PhpMoney.parse(price), ExpenseLimits.parseQuantity(quantity))
}
data class ExpenseDraft(
    val id: String = UUID.randomUUID().toString(), val operationId: String = UUID.randomUUID().toString(),
    val bookId: String, val date: LocalDate = LocalDate.now(ZoneId.of("Asia/Manila")),
    val items: List<ItemInput> = listOf(ItemInput()), val note: String = "",
    val payment: PaymentMethod = PaymentMethod.UNSPECIFIED,
) {
    fun domain() = Expense(ExpenseId(id), ExpenseId(bookId), date, items.map { it.domain() }, payment, note)
}
data class ExpenseUiState(
    val loading: Boolean = false, val saving: Boolean = false, val books: List<LocalCollection> = emptyList(),
    val saved: List<SavedExpense> = emptyList(), val draft: ExpenseDraft? = null,
    val selectedId: String? = null, val error: String? = null, val notice: String? = null,
)

/** Owned by AuthViewModel; drafts survive rotation and are cleared when account storage closes. */
class ExpenseController(private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(ExpenseUiState())
    val state = mutableState.asStateFlow()
    private var source: ExpenseDataSource? = null
    private var task: Job? = null
    private var generation = 0

    fun bind(value: ExpenseDataSource?) {
        generation++; task?.cancel(); source = value; mutableState.value = ExpenseUiState()
        if (value != null) refresh()
    }
    fun refresh() {
        val bound = source ?: return
        if (state.value.loading || state.value.saving) return
        val epoch = generation
        mutableState.update { it.copy(loading = true, error = null) }
        task = scope.launch {
            try {
                val books = bound.books(); val saved = bound.expenses()
                if (epoch == generation) mutableState.update { it.copy(books = books, saved = saved) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                if (epoch == generation) mutableState.update { it.copy(error =
                    "Could not open your expenses. First-time book setup needs internet. Reconnect and retry; saved data stays on this phone.") }
            } finally { if (epoch == generation) mutableState.update { it.copy(loading = false) } }
        }
    }
    fun start() {
        if (state.value.loading || state.value.saving || state.value.draft != null) return
        val book = state.value.books.firstOrNull() ?: return
        mutableState.update { it.copy(draft = ExpenseDraft(bookId = book.id), selectedId = null, error = null, notice = null) }
    }
    fun edit(change: (ExpenseDraft) -> ExpenseDraft) {
        if (state.value.saving) return
        val draft = state.value.draft ?: return
        mutableState.update { it.copy(draft = change(draft).copy(operationId = UUID.randomUUID().toString()), error = null) }
    }
    fun show(id: String?) { mutableState.update { it.copy(selectedId = id, error = null) } }
    fun discard() { if (!state.value.saving) mutableState.update { it.copy(draft = null, error = null) } }
    fun save() {
        if (state.value.saving || state.value.loading) return
        val draft = state.value.draft ?: return
        val bound = source ?: return
        val expense = try { draft.domain() } catch (e: IllegalArgumentException) {
            mutableState.update { it.copy(error = e.message ?: "Check the item fields.") }; return
        } catch (_: ArithmeticException) { mutableState.update { it.copy(error = "The total is too large.") }; return }
        if (state.value.books.none { it.id == draft.bookId }) return
        val epoch = generation
        mutableState.update { it.copy(saving = true, error = null) } // Synchronous duplicate-tap guard.
        task = scope.launch {
            try {
                bound.save(expense, draft.operationId)
                if (epoch == generation) mutableState.update { current -> current.copy(
                    draft = null, selectedId = expense.id.value,
                    saved = (current.saved.filterNot { it.expense.id == expense.id } + SavedExpense(expense, true))
                        .sortedWith(compareByDescending<SavedExpense> { it.expense.date }.thenBy { it.expense.id.value }),
                    notice = "Saved on this phone. Cloud sync is not available yet.") }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                if (epoch == generation) mutableState.update { it.copy(error = "Could not save. Your draft is kept; try again.") }
            } finally { if (epoch == generation) mutableState.update { it.copy(saving = false) } }
        }
    }
}
