package com.mytracker.app.feature.expenses

import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.expense.*
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExpenseControllerTest {
    private fun id() = UUID.randomUUID().toString()
    private class FakeSource : ExpenseDataSource {
        val book = LocalCollection(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "expense_book", "Personal expenses", 1)
        var rows = emptyList<SavedExpense>()
        var calls = 0
        var failSave = false
        var failLoad = false
        var failDelete = false
        val deletions = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        val operations = mutableListOf<String>()
        override suspend fun books(): List<LocalCollection> { if (failLoad) error("offline"); return listOf(book) }
        override suspend fun expenses() = rows
        override suspend fun delete(id: String, operationId: String) {
            deletions.add(operationId)
            if (failDelete) error("disk failure")
            rows = rows.filterNot { it.expense.id.value == id }
        }
        override suspend fun save(expense: Expense, operationId: String) {
            calls++; operations.add(operationId); gate?.await()
            if (failSave) error("disk failure")
            rows = rows.filterNot { it.expense.id == expense.id } + SavedExpense(expense, true)
        }
    }
    private fun fill(controller: ExpenseController) {
        controller.start()
        controller.edit { it.copy(items = listOf(ItemInput(name="Rice", price="12.35", quantity="2"), ItemInput(name="Fare",price="15.00"))) }
    }
    @Test fun quickAddKeepsDraft() = runTest {
        val source = FakeSource()
        val controller = ExpenseController(this)
        controller.bind(source)
        advanceUntilIdle()
        controller.startInBook(id())
        assertNull(controller.state.value.draft)
        controller.startInBook(source.book.id)
        controller.edit { it.copy(note = "Keep my draft") }
        val draft = requireNotNull(controller.state.value.draft)
        assertEquals(source.book.id, draft.bookId)
        controller.startInBook(source.book.id)
        assertEquals(draft, controller.state.value.draft)
        assertEquals(0, source.calls)
    }

    @Test fun duplicateTapSavesOnce() = runTest {
        val source = FakeSource(); val controller = ExpenseController(this)
        controller.bind(source); advanceUntilIdle(); fill(controller)
        source.gate = CompletableDeferred()
        controller.save(); controller.save(); runCurrent()
        assertTrue(controller.state.value.saving); assertEquals(1, source.calls)
        source.gate!!.complete(Unit); advanceUntilIdle(); controller.save()
        assertNull(controller.state.value.draft)
        assertEquals(3970L, controller.state.value.saved.single().expense.total.centavos)
        assertTrue(controller.state.value.saved.single().pending)
        assertEquals(1, source.calls)
    }
    @Test fun retryKeepsIdentity() = runTest {
        val source = FakeSource(); val controller = ExpenseController(this)
        controller.bind(source); advanceUntilIdle(); fill(controller)
        val draft = controller.state.value.draft!!
        source.failSave = true; controller.save(); advanceUntilIdle()
        assertEquals(draft, controller.state.value.draft); assertNotNull(controller.state.value.error)
        source.failSave = false; controller.save(); advanceUntilIdle()
        assertEquals(listOf(draft.operationId, draft.operationId), source.operations)
        assertEquals(draft.id, controller.state.value.saved.single().expense.id.value)
    }
    @Test fun invalidInputNeverWrites() = runTest {
        val source = FakeSource(); val controller = ExpenseController(this)
        controller.bind(source); advanceUntilIdle(); fill(controller)
        controller.edit { it.copy(items = listOf(ItemInput(name="Bad",price="1.001"))) }
        controller.save(); advanceUntilIdle()
        assertEquals(0, source.calls); assertNotNull(controller.state.value.error)
    }
    @Test fun accountSwitchClearsDraftAndLateSave() = runTest {
        val a = FakeSource(); val b = FakeSource(); val controller = ExpenseController(this)
        controller.bind(a); advanceUntilIdle(); fill(controller)
        a.gate = CompletableDeferred(); controller.save(); runCurrent()
        controller.bind(b); a.gate!!.complete(Unit); advanceUntilIdle()
        assertNull(controller.state.value.draft); assertTrue(controller.state.value.saved.isEmpty())
        assertEquals(b.book, controller.state.value.books.single())
        assertFalse(controller.state.value.saving)
    }
    @Test fun failedSetupCanRetry() = runTest {
        val source = FakeSource(); source.failLoad = true
        val controller = ExpenseController(this); controller.bind(source); advanceUntilIdle()
        assertNotNull(controller.state.value.error); controller.start(); assertNull(controller.state.value.draft)
        source.failLoad = false; controller.refresh(); advanceUntilIdle(); controller.start()
        assertNotNull(controller.state.value.draft); assertNull(controller.state.value.error)
    }
    @Test fun remoteIdentityIsValidated() {
        val owner = id()
        val json = """[{"id":"${id()}","owner_id":"$owner","kind":"expense_book","name":"Personal expenses","revision":1,"is_personal":true,"deleted_at":null},{"id":"${id()}","owner_id":"$owner","kind":"calendar","name":"Personal calendar","revision":1,"is_personal":true,"deleted_at":null}]"""
        assertEquals(2, decodePersonalCollections(json,owner).size)
        assertThrows(IllegalArgumentException::class.java) { decodePersonalCollections(json,id()) }
        assertThrows(IllegalArgumentException::class.java) { decodePersonalCollections(json.replace("\"is_personal\":true","\"is_personal\":false"),owner) }
    }

    @Test fun closingStorageDoesNotCrashBinding() = runTest {
        val source = FakeSource(); var closed = true
        val controller = ExpenseController(this)
        controller.bind(DeferredExpenseDataSource { check(!closed); source })
        advanceUntilIdle()
        assertNotNull(controller.state.value.error)
        closed = false; controller.refresh(); advanceUntilIdle()
        assertEquals(source.book, controller.state.value.books.single())
        assertNull(controller.state.value.error)
    }

    @Test fun editAndDuplicatePreserveValuesButUseCorrectIdentities() = runTest {
        val source = FakeSource(); val controller = ExpenseController(this)
        controller.bind(source); advanceUntilIdle(); fill(controller)
        val category = ExpenseCategory(ExpenseId(id()),ExpenseId(source.book.id),"Food")
        controller.edit { it.copy(items=it.items.map { row -> row.copy(category=category) }) }
        controller.save(); advanceUntilIdle()
        val original = controller.state.value.saved.single().expense
        controller.openExisting(false)
        assertEquals(original.id.value,controller.state.value.draft!!.id)
        assertTrue(controller.state.value.draft!!.editing)
        controller.edit { it.copy(items=it.items.mapIndexed { index, row -> if(index==0) row.copy(quantity="3") else row }) }
        controller.save(); advanceUntilIdle()
        val edited = controller.state.value.saved.single().expense
        assertEquals(5205L,edited.total.centavos); assertEquals(original.items.map { it.id },edited.items.map { it.id })
        controller.openExisting(true)
        val duplicate = controller.state.value.draft!!
        assertFalse(duplicate.editing); assertNotEquals(edited.id.value,duplicate.id)
        assertTrue(duplicate.items.none { item -> edited.items.any { it.id.value==item.id } })
        assertEquals(listOf(category,category),duplicate.items.map { it.category })
        assertEquals(2,source.calls) // Opening a duplicate is still only a draft.
        controller.save(); advanceUntilIdle()
        assertEquals(2,controller.state.value.saved.size); assertEquals(3,source.calls)
    }

    @Test fun deletionAndUndoRetrySafelyAndAccountSwitchClearsUndo() = runTest {
        val source = FakeSource(); val controller = ExpenseController(this)
        controller.bind(source); advanceUntilIdle(); fill(controller); controller.save(); advanceUntilIdle()
        val original = controller.state.value.saved.single().expense
        source.failDelete=true; controller.deleteSelected(); advanceUntilIdle()
        assertEquals(1,controller.state.value.saved.size); assertNull(controller.state.value.undo)
        source.failDelete=false; controller.deleteSelected(); controller.deleteSelected(); advanceUntilIdle()
        assertTrue(controller.state.value.saved.isEmpty()); assertEquals(original.id,controller.state.value.undo!!.expense.id)
        assertEquals(2,source.deletions.size); assertEquals(source.deletions[0],source.deletions[1])
        source.failSave=true; controller.undoDelete(); advanceUntilIdle()
        assertNotNull(controller.state.value.undo); assertNotNull(controller.state.value.error)
        source.failSave=false; controller.undoDelete(); controller.undoDelete(); advanceUntilIdle()
        assertNull(controller.state.value.undo); assertEquals(original.id,controller.state.value.saved.single().expense.id)
        assertEquals(source.operations[1],source.operations[2])
        controller.deleteSelected(); advanceUntilIdle(); controller.bind(FakeSource()); advanceUntilIdle()
        assertNull(controller.state.value.undo); assertTrue(controller.state.value.saved.isEmpty())
    }
}
