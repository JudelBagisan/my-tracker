package com.mytracker.app.feature.expenses

import com.mytracker.app.core.database.AccountStorage
import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.database.ExpenseConflict
import com.mytracker.app.core.database.Resolution
import com.mytracker.app.core.expense.Expense
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers

fun interface PersonalCollectionSource {
    suspend fun initializeCollections(accountId: String): List<LocalCollection>
}

data class SavedExpense(val expense: Expense, val pending: Boolean, val contributorId: String? = null, val version: Long? = null)
data class ExpenseSnapshot(val books: List<LocalCollection>, val saved: List<SavedExpense>, val conflicts: List<ExpenseConflict>)
interface ExpenseDataSource {
    fun changes(): Flow<ExpenseSnapshot> = emptyFlow()
    suspend fun resolve(review: ExpenseConflict, choice: Resolution): Boolean = false
    suspend fun restart() {}
    suspend fun saveChecked(expense: Expense, operationId: String, version: Long?) = save(expense, operationId)
    suspend fun deleteChecked(id: String, operationId: String, version: Long?) = delete(id, operationId)
    suspend fun books(): List<LocalCollection>
    suspend fun expenses(): List<SavedExpense>
    suspend fun save(expense: Expense, operationId: String)
    suspend fun delete(id: String, operationId: String)
}

/** Acquire the account handle inside a guarded load, not inside the auth-state observer. */
class DeferredExpenseDataSource(factory: () -> ExpenseDataSource) : ExpenseDataSource {
    private val source by lazy(factory)
    override fun changes() = flow { emitAll(source.changes()) }
    override suspend fun resolve(review: ExpenseConflict, choice: Resolution) = source.resolve(review, choice)
    override suspend fun restart() = source.restart()
    override suspend fun saveChecked(expense: Expense, operationId: String, version: Long?) = source.saveChecked(expense, operationId, version)
    override suspend fun deleteChecked(id: String, operationId: String, version: Long?) = source.deleteChecked(id, operationId, version)
    override suspend fun books() = source.books()
    override suspend fun expenses() = source.expenses()
    override suspend fun save(expense: Expense, operationId: String) = source.save(expense, operationId)
    override suspend fun delete(id: String, operationId: String) = source.delete(id, operationId)
}

class LocalExpenseDataSource(
    private val accountId: String,
    private val local: AccountStorage.AccountRepository,
    private val remote: PersonalCollectionSource,
    private val scheduleUpload: () -> Unit = {},
) : ExpenseDataSource {
    private suspend fun snapshot(): ExpenseSnapshot {
        val books = local.collections().filter { it.kind == "expense_book" }
        val ledger = local.ledger()
        return ExpenseSnapshot(books, ledger.purchases.map {
            SavedExpense(it.expense, it.pending, accountId, it.version)
        }, ledger.conflicts)
    }

    override fun changes() = local.changes().map { snapshot() }.flowOn(Dispatchers.IO)

    override suspend fun restart() {
        local.restart()
        scheduleUpload()
    }

    override suspend fun resolve(review: ExpenseConflict, choice: Resolution): Boolean {
        val resolved = local.resolve(review, choice)
        if (resolved) scheduleUpload()
        return resolved
    }
    override suspend fun books(): List<LocalCollection> {
        var books = local.collections().filter { it.kind == "expense_book" }
        if (books.isEmpty()) {
            local.cacheCollections(remote.initializeCollections(accountId))
            books = local.collections().filter { it.kind == "expense_book" }
        }
        check(books.isNotEmpty()) { "No expense book available" }
        return books
    }
    override suspend fun expenses() = snapshot().saved
    override suspend fun save(expense: Expense, operationId: String) = saveChecked(expense, operationId, null)
    override suspend fun delete(id: String, operationId: String) = deleteChecked(id, operationId, null)
    override suspend fun saveChecked(expense: Expense, operationId: String, version: Long?) {
        local.saveExpense(expense, operationId, localVersion = version)
        scheduleUpload()
    }
    override suspend fun deleteChecked(id: String, operationId: String, version: Long?) {
        local.deleteExpense(id, operationId, version)
        scheduleUpload()
    }
}

internal fun decodePersonalCollections(data: String, accountId: String): List<LocalCollection> {
    val rows = Json.parseToJsonElement(data).jsonArray.map { element ->
        val row = element.jsonObject
        require(row.getValue("owner_id").jsonPrimitive.content == accountId)
        require(row.getValue("is_personal").jsonPrimitive.boolean && row["deleted_at"] == JsonNull)
        LocalCollection(row.getValue("id").jsonPrimitive.content, accountId,
            row.getValue("kind").jsonPrimitive.content, row.getValue("name").jsonPrimitive.content,
            row.getValue("revision").jsonPrimitive.long)
    }
    require(rows.size == 2 && rows.map { it.kind }.toSet() == setOf("expense_book", "calendar"))
    require(rows.map { it.id }.toSet().size == 2)
    return rows
}
