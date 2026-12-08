package com.mytracker.app.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.expenses.LocalExpenseDataSource
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ExpenseStorageTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun id() = UUID.randomUUID().toString()
    private fun purchase(book: String, itemId: String = id(), category: ExpenseCategory? = null) =
        Expense(ExpenseId(id()), ExpenseId(book), LocalDate.of(2026, 12, 8),
            listOf(ExpenseItem(ExpenseId(itemId), "Lunch", PhpMoney(12550), 2, category)))
    private suspend fun fails(block: suspend () -> Unit) {
        try { block() } catch (_: Exception) { return }; fail("Expected rejection")
    }

    @Test fun upgradePreservesV1() = runBlocking {
        val account = id(); val book = id(); val op = id()
        val name = "tracker-${AccountStorage.accountFileKey(account)}.db"
        val file = context.getDatabasePath(name); file.parentFile!!.mkdirs()
        val schema = JSONObject(File("schemas/com.mytracker.app.core.database.TrackerDatabase/1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                val indices = entity.optJSONArray("indices") ?: org.json.JSONArray()
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql")
                    .replace("\${TABLE_NAME}", entity.getString("tableName")))
            }
            db.execSQL("INSERT INTO collections VALUES (?, ?, 'expense_book', 'Existing', 1, 1)", arrayOf(book, account))
            db.execSQL("INSERT INTO outbox VALUES (1, ?, ?, '{}', 1)", arrayOf(op, book))
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = 1
        }
        val db = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
        try {
            assertEquals(book, db.records().collections().single().id)
            assertEquals(op, db.records().pending().single().operationId)
            assertTrue(db.expenses().all().isEmpty())
            assertEquals(2, db.openHelper.writableDatabase.version)
        } finally { db.close() }
    }

    @Test fun persistRetryAndLogout() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = AccountStorage(context, scope)
        try {
            val account = id(); val book = id()
            storage.switchAccount(account)
            var repo = storage.repository(account)
            repo.saveCollection(LocalCollection(book, account, "expense_book", "Book"), id())
            val category = ExpenseCategory(ExpenseId(id()), ExpenseId(book), "Food")
            val expense = purchase(book, category = category); val op = id()
            repo.saveExpense(expense, op); repo.saveExpense(expense, op)
            assertEquals(2, repo.pendingOperations().size)
            val edited = Expense(expense.id, expense.bookId, expense.date, expense.items, note = "Updated")
            repo.saveExpense(edited, id()); repo.saveExpense(expense, op)
            assertEquals("Updated", repo.expenses().single().note)
            fails { repo.saveExpense(edited, op) }
            storage.close(); storage.switchAccount(account); repo = storage.repository(account)
            assertEquals(25100L, repo.expenses().single().total.centavos)
            assertEquals(category, repo.expenses().single().items.single().category)
            val old = repo
            val other = id()
            storage.switchAccount(other); assertTrue(storage.state.value.ready)
            assertTrue(storage.repository(other).expenses().isEmpty())
            fails { old.expenses() }
            storage.switchAccount(account)
            assertEquals(3, storage.prepareLogout(account, false))
            storage.prepareLogout(account, true); storage.switchAccount(account)
            assertTrue(storage.repository(account).expenses().isEmpty())
        } finally { storage.close(); scope.cancel() }
    }

    @Test fun saveFailureRollsBack() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = AccountStorage(context, scope)
        try {
            val account = id(); val book = id()
            storage.switchAccount(account); val repo = storage.repository(account)
            repo.saveCollection(LocalCollection(book, account, "expense_book", "Book"), id())
            val first = purchase(book); repo.saveExpense(first, id())
            // Global item-ID collision occurs after the second header has been inserted.
            fails { repo.saveExpense(purchase(book, first.items.single().id.value), id()) }
            assertEquals(listOf(first.id), repo.expenses().map { it.id })
            assertEquals(2, repo.pendingOperations().size)
            val calendar = id()
            repo.saveCollection(LocalCollection(calendar, account, "calendar", "Calendar"), id())
            fails { repo.saveExpense(purchase(calendar), id()) }
            fails { repo.saveExpense(purchase(id()), id()) }
        } finally { storage.close(); scope.cancel() }
    }

    @Test fun foreignCategoryFails() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TrackerDatabase::class.java).build()
        try {
            val owner = id(); val a = id(); val b = id(); val cat = id(); val expense = id()
            db.records().putCollection(LocalCollection(a, owner, "expense_book", "A"))
            db.records().putCollection(LocalCollection(b, owner, "expense_book", "B"))
            db.expenses().addCategory(CategoryRow(cat, b, "Foreign"))
            db.expenses().putExpense(ExpenseRow(expense, a, "2026-12-08", "PHP", "CASH", "", null, 1))
            fails { db.withTransaction {
                db.expenses().addItems(listOf(ItemRow(id(), expense, a, 0, "Bad", 1, 1, cat)))
            } }
            assertTrue(db.expenses().items(expense).isEmpty())
        } finally { db.close() }
    }

    @Test fun offlineEntryReopens() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = AccountStorage(context, scope)
        try {
            val account = id(); val book = id(); val calendar = id()
            var calls = 0
            storage.switchAccount(account)
            var repo = storage.repository(account)
            val online = LocalExpenseDataSource(account, repo, PersonalCollectionSource {
                calls++
                listOf(LocalCollection(book, account, "expense_book", "Personal expenses", 1),
                    LocalCollection(calendar, account, "calendar", "Personal calendar", 1))
            })
            assertEquals(book, online.books().single().id)
            assertTrue(repo.pendingOperations().isEmpty()) // Server cache is not an unsynced edit.
            val draft = Expense(ExpenseId(id()), ExpenseId(book), LocalDate.of(2026,12,8), listOf(
                ExpenseItem(ExpenseId(id()), "Rice", PhpMoney(1235), 2),
                ExpenseItem(ExpenseId(id()), "Fare", PhpMoney(1500))))
            val op = id(); online.save(draft,op); online.save(draft,op)
            storage.close(); storage.switchAccount(account); repo = storage.repository(account)
            val offline = LocalExpenseDataSource(account, repo, PersonalCollectionSource { error("No internet") })
            assertEquals(book, offline.books().single().id)
            val saved = offline.expenses().single()
            assertEquals(3970L, saved.expense.total.centavos)
            assertEquals(listOf("Rice", "Fare"), saved.expense.items.map { it.name })
            assertTrue(saved.pending); assertEquals(1, calls); assertEquals(1, repo.pendingOperations().size)
        } finally { storage.close(); scope.cancel() }
    }
}
