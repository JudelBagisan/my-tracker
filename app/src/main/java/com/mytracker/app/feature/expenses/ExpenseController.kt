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
import kotlinx.coroutines.flow.catch

data class ItemInput(val id: String = UUID.randomUUID().toString(), val name: String = "", val price: String = "", val quantity: String = "1",
    val category: ExpenseCategory? = null) {
    fun domain() = ExpenseItem(ExpenseId(id), name.trim(), PhpMoney.parse(price), ExpenseLimits.parseQuantity(quantity), category)
}
data class ExpenseDraft(
    val id: String = UUID.randomUUID().toString(), val operationId: String = UUID.randomUUID().toString(),
    val bookId: String, val date: LocalDate = LocalDate.now(ZoneId.of("Asia/Manila")),
    val items: List<ItemInput> = listOf(ItemInput()), val note: String = "",
    val payment: PaymentMethod = PaymentMethod.UNSPECIFIED,
    val editing: Boolean = false,
) {
    fun domain() = Expense(ExpenseId(id), ExpenseId(bookId), date, items.map { it.domain() }, payment, note)
}
data class ExpenseUiState(
    val loading: Boolean = false, val saving: Boolean = false, val books: List<LocalCollection> = emptyList(),
    val saved: List<SavedExpense> = emptyList(), val draft: ExpenseDraft? = null,
    val selectedId: String? = null, val error: String? = null, val notice: String? = null,
    val filter: ExpenseFilter = ExpenseFilter(), val page: Int = 0, val undo: SavedExpense? = null,
)

/** Owned by AuthViewModel; drafts survive rotation and are cleared when account storage closes. */
class ExpenseController(private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(ExpenseUiState())
    val state = mutableState.asStateFlow()
    private var source: ExpenseDataSource? = null
    private var task: Job? = null
    private var pendingTask: Job? = null
    private var generation = 0
    private var deleteAttempt: Pair<String, String>? = null
    private var undoAttempt: String? = null

    fun bind(value: ExpenseDataSource?) {
        generation++; task?.cancel(); source = value; deleteAttempt = null; undoAttempt = null; mutableState.value = ExpenseUiState()
        pendingTask?.cancel()
        if (value != null) {
            refresh()
            val epoch = generation
            pendingTask = scope.launch {
                value.pendingIds().catch { error ->
                    if (error is CancellationException) throw error
                    // Refresh reloads the local state if the handle closed during a switch.
                }.collect { ids ->
                    if (generation == epoch) mutableState.update { current ->
                        current.copy(saved = current.saved.map { row ->
                            row.copy(pending = row.expense.id.value in ids)
                        })
                    }
                }
            }
        }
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
    fun openExisting(duplicate: Boolean) {
        if (state.value.saving || state.value.loading) return
        val existing = state.value.saved.firstOrNull { it.expense.id.value == state.value.selectedId }?.expense ?: return
        val draft = ExpenseDraft(id = if (duplicate) UUID.randomUUID().toString() else existing.id.value,
            bookId = existing.bookId.value, date = existing.date, note = existing.note, payment = existing.paymentMethod,
            editing = !duplicate, items = existing.items.map { ItemInput(
                if (duplicate) UUID.randomUUID().toString() else it.id.value, it.name, it.unitPrice.decimalText(), it.quantity.toString(), it.category) })
        mutableState.update { it.copy(draft = draft, selectedId = null, error = null, notice = null) }
    }
    fun filter(value: ExpenseFilter) { mutableState.update { it.copy(filter = value, page = 0) } }
    fun page(value: Int) { mutableState.update { it.copy(page = value.coerceAtLeast(0)) } }
    fun deleteSelected() {
        val current = state.value
        if (current.saving || current.loading) return
        val deleted = current.saved.firstOrNull { it.expense.id.value == current.selectedId } ?: return
        val bound = source ?: return
        val epoch = generation
        val operation = deleteAttempt?.takeIf { it.first == deleted.expense.id.value }?.second ?: UUID.randomUUID().toString()
        deleteAttempt = deleted.expense.id.value to operation
        mutableState.update { it.copy(saving = true, error = null) }
        task = scope.launch {
            try {
                bound.delete(deleted.expense.id.value, operation)
                if (epoch == generation) { deleteAttempt = null; undoAttempt = null }
                if (epoch == generation) mutableState.update { it.copy(saved = it.saved.filterNot { row -> row.expense.id == deleted.expense.id },
                    selectedId = null, undo = deleted, notice = "Expense deleted. Undo is available until another deletion or app close.") }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { if (epoch == generation) mutableState.update { it.copy(error = "Could not delete. Try again.") }
            } finally { if (epoch == generation) mutableState.update { it.copy(saving = false) } }
        }
    }
    fun undoDelete() {
        if (state.value.saving || state.value.loading) return
        val deleted = state.value.undo ?: return
        val bound = source ?: return
        val epoch = generation
        val operation = undoAttempt ?: UUID.randomUUID().toString().also { undoAttempt = it }
        mutableState.update { it.copy(saving = true, error = null) }
        task = scope.launch {
            try {
                bound.save(deleted.expense, operation)
                if (epoch == generation) undoAttempt = null
                if (epoch == generation) mutableState.update { it.copy(saved = it.saved.filterNot { row -> row.expense.id == deleted.expense.id } + deleted.copy(pending = true),
                    undo = null, selectedId = deleted.expense.id.value, notice = "Expense restored on this phone.") }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { if (epoch == generation) mutableState.update { it.copy(error = "Could not restore. Try Undo again.") }
            } finally { if (epoch == generation) mutableState.update { it.copy(saving = false) } }
        }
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
                    saved = (current.saved.filterNot { it.expense.id == expense.id } + SavedExpense(expense, true,
                        current.books.firstOrNull { it.id == expense.bookId.value }?.ownerId))
                        .sortedWith(compareByDescending<SavedExpense> { it.expense.date }.thenBy { it.expense.id.value }),
                    notice = "Saved on this phone.") }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                if (epoch == generation) mutableState.update { it.copy(error = "Could not save. Your draft is kept; try again.") }
            } finally { if (epoch == generation) mutableState.update { it.copy(saving = false) } }
        }
    }
}
