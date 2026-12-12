package com.mytracker.app.feature.expenses

import com.mytracker.app.core.database.AccountStorage
import com.mytracker.app.core.database.LocalCollection
import com.mytracker.app.core.expense.Expense
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll

fun interface PersonalCollectionSource {
    suspend fun initializeCollections(accountId: String): List<LocalCollection>
}

data class SavedExpense(val expense: Expense, val pending: Boolean, val contributorId: String? = null)
interface ExpenseDataSource {
    fun pendingIds(): Flow<Set<String>> = emptyFlow()
    suspend fun books(): List<LocalCollection>
    suspend fun expenses(): List<SavedExpense>
    suspend fun save(expense: Expense, operationId: String)
    suspend fun delete(id: String, operationId: String)
}

/** Acquire the account handle inside a guarded load, not inside the auth-state observer. */
class DeferredExpenseDataSource(factory: () -> ExpenseDataSource) : ExpenseDataSource {
    private val source by lazy(factory)
    override fun pendingIds() = flow { emitAll(source.pendingIds()) }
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
    override fun pendingIds() = local.pendingIds()
    override suspend fun books(): List<LocalCollection> {
        var books = local.collections().filter { it.kind == "expense_book" }
        if (books.isEmpty()) {
            local.cacheCollections(remote.initializeCollections(accountId))
            books = local.collections().filter { it.kind == "expense_book" }
        }
        check(books.isNotEmpty()) { "No expense book available" }
        return books
    }
    override suspend fun expenses(): List<SavedExpense> {
        val pending = local.pendingOperations().mapNotNull { op ->
            val json = Json.parseToJsonElement(op.payload).jsonObject
            if (json["action"]?.jsonPrimitive?.content == "upsert_expense") json["id"]?.jsonPrimitive?.content else null
        }.toSet()
        return local.expenses().map { SavedExpense(it, it.id.value in pending, accountId) }
    }
    override suspend fun save(expense: Expense, operationId: String) {
        local.saveExpense(expense, operationId)
        scheduleUpload()
    }
    override suspend fun delete(id: String, operationId: String) {
        local.deleteExpense(id, operationId)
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
