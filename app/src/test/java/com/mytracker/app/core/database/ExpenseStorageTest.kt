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
            assertEquals(8, db.openHelper.writableDatabase.version)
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

    @Test fun deleteRestoreHistory() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val storage = AccountStorage(context,scope)
        try {
            val account=id(); val book=id()
            storage.switchAccount(account); var repo=storage.repository(account)
            repo.cacheCollections(listOf(LocalCollection(book,account,"expense_book","Personal",1)))
            val original=purchase(book); val createOp=id(); val editOp=id(); val deleteOp=id()
            repo.saveExpense(original,createOp)
            val edited=Expense(original.id,original.bookId,original.date,original.items.map { it.copy(quantity=3) })
            repo.saveExpense(edited,editOp)
            assertEquals(37650L,repo.expenses().single().total.centavos)
            repo.deleteExpense(original.id.value,deleteOp); repo.deleteExpense(original.id.value,deleteOp)
            assertTrue(repo.expenses().isEmpty())
            fails { repo.deleteExpense(original.id.value,id()) }
            fails { repo.saveExpense(edited,deleteOp) }
            assertEquals(listOf(createOp,editOp,deleteOp),repo.pendingOperations().map { it.operationId })
            val old=repo
            storage.close(); storage.switchAccount(account); repo=storage.repository(account)
            fails { old.deleteExpense(original.id.value,id()) }
            assertTrue(repo.expenses().isEmpty())
            assertEquals("delete_expense",JSONObject(repo.pendingOperations().last().payload).getString("action"))
            repo.saveExpense(edited,id()) // Undo restores the same record with a fresh operation.
            repo.deleteExpense(original.id.value,deleteOp) // Old retry cannot delete the restored version.
            storage.close(); storage.switchAccount(account); repo=storage.repository(account)
            assertEquals(original.id,repo.expenses().single().id)
            assertEquals(37650L,repo.expenses().single().total.centavos)
            assertEquals(4,repo.pendingOperations().size)
        } finally { storage.close(); scope.cancel() }
    }

    @Test fun upgradePreservesV2() = upgradeWithPurchase(2)
    @Test fun upgradePreservesV3() = upgradeWithPurchase(3)
    @Test fun upgradePreservesV4() = upgradeWithPurchase(4)

    @Test fun upgradePreservesV5() = upgradeWithPurchase(5)

    @Test fun upgradePreservesV6() = upgradeWithPurchase(6)

    @Test fun upgradePreservesV7() = upgradeWithPurchase(7)

    private fun upgradeWithPurchase(version: Int) = runBlocking {
        val calendar = id(); val event = id(); val queued = id()
        val account=id(); val book=id(); val expense=id(); val item=id(); val operation=id()
        val name="tracker-${AccountStorage.accountFileKey(account)}.db"
        val file=context.getDatabasePath(name); file.parentFile!!.mkdirs()
        val schema=JSONObject(File("schemas/com.mytracker.app.core.database.TrackerDatabase/$version.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
                val indices=entity.optJSONArray("indices") ?: org.json.JSONArray()
                for(j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
            }
            db.execSQL("INSERT INTO collections VALUES (?, ?, 'expense_book', 'Existing', 1, 1)",arrayOf(book,account))
            db.execSQL("INSERT INTO expenses(id,bookId,date,currency,paymentMethod,note,serverRevision,localRevision) VALUES (?, ?, '2026-12-11', 'PHP', 'CASH', '', 5, 1)",arrayOf(expense,book))
            db.execSQL("INSERT INTO expense_items VALUES (?, ?, ?, 0, 'Lunch', 12550, 2, NULL)",arrayOf(item,expense,book))
            db.execSQL("INSERT INTO outbox VALUES (1, ?, ?, '{}', 1)",arrayOf(operation,book))
            val setup=schema.getJSONArray("setupQueries")
            for(i in 0 until setup.length()) db.execSQL(setup.getString(i))
            if (version >= 5) {
                db.execSQL("INSERT INTO collections VALUES (?, ?, 'calendar', 'Personal', 1, 1)",arrayOf(calendar,account))
                db.execSQL("INSERT INTO activities VALUES (?, ?, 'Holiday', '2026-12-31', NULL, NULL, NULL, '', '', 'SCHEDULED', 1, NULL, NULL)",
                    arrayOf(event,calendar))
                if (version >= 7) db.execSQL("INSERT INTO local_reminders VALUES (?,0,540,123456789,'EXACT',0)", arrayOf(event))
                db.execSQL("INSERT INTO activity_outbox VALUES (1, ?, ?, '{}')",arrayOf(queued,event))
            }
            db.version=version
        }
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default); val storage=AccountStorage(context,scope)
        try {
            storage.switchAccount(account); val repo=storage.repository(account)
            if (version >= 5) {
                if (version >= 7) assertEquals(123456789L, repo.calendarSnapshot(calendar).reminders[event]?.due)
                assertEquals(event, repo.calendarEvents(calendar).single().id)
                assertEquals(queued, repo.activityHead()?.operationId)
            }
            val existing=repo.expenses().single()
            assertEquals(expense,existing.id.value); assertEquals(item,existing.items.single().id.value)
            assertEquals(25100L,existing.total.centavos)
            repo.saveExpense(existing,id()); repo.deleteExpense(expense,id())
            assertEquals(listOf(5L,5L),repo.pendingOperations().drop(1).map { JSONObject(it.payload).getLong("expected_revision") })
            storage.close()
            val db=Room.databaseBuilder(context,TrackerDatabase::class.java,name).build()
            try {
                val tombstone=db.expenses().expense(expense)!!
                assertNotNull(tombstone.deletedAt); assertEquals(5L,tombstone.serverRevision)
                assertEquals(item,db.expenses().items(expense).single().id)
                assertTrue(db.expenses().all().isEmpty()); assertEquals(8,db.openHelper.writableDatabase.version)
            } finally { db.close() }
        } finally { storage.close(); scope.cancel() }
    }
}
