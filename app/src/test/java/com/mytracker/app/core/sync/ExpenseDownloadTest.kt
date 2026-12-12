package com.mytracker.app.core.sync

import com.mytracker.app.core.database.*
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.expenses.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ExpenseDownloadTest {
    private fun id() = UUID.randomUUID().toString()
    private val account = id()
    private val book = id()
    private val purchase = id()
    private val category = id()
    private val line = id()
    private val other = id()
    private val reject = UploadRemote { _, _, _ -> buildJsonObject { put("status", "conflict") } }

    private fun change(cursor: Int, name: String = "Coffee", deleted: Boolean = false, record: String = purchase,
        collection: String = book) = buildJsonObject {
        put("cursor", cursor)
        put("operation_id", id())
        putJsonObject("expense") {
            put("book_id", collection); put("id", record); put("revision", cursor * 3)
            put("currency", "PHP"); put("date", "2026-12-13"); put("payment_method", "CASH"); put("note", name)
            put("deleted_at", if (deleted) "2026-12-13T01:12:13.123456+00:00" else null)
            putJsonArray("items") {
                addJsonObject {
                    put("id", if (record == purchase) line else id()); put("name", name)
                    put("category_id", category); put("category_name", "Food")
                    put("unit_price_centavos", 9950); put("quantity", 2)
                }
            }
        }
    }
    private fun feed(vararg changes: JsonObject) = DownloadRemote { owner, collection, after, limit ->
        assertEquals(account, owner); assertEquals(book, collection)
        JsonArray(changes.drop(after.toInt()).take(limit))
    }
    private fun withStore(block: suspend (AccountStorage, AccountStorage.AccountRepository) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(RuntimeEnvironment.getApplication(), scope)
        try {
            store.switchAccount(account)
            val local = store.repository(account)
            local.cacheCollections(listOf(LocalCollection(book, account, "expense_book", "Personal", 1)))
            block(store, local)
        } finally { store.close(); scope.cancel() }
    }

    @Test fun resumeAndReplay() = withStore { store, local ->
        val rows = arrayOf(change(1), change(2, "Bread", record = other), change(3, deleted = true))
        val interrupted = DownloadRemote { _, _, after, _ ->
            if (after > 0) throw IOException()
            JsonArray(rows.take(2))
        }
        assertEquals(UploadPhase.RETRYING, synchronize(account, local, reject, interrupted, 0, { true }, 2))
        assertEquals(2L, local.position(book))
        assertEquals(2, local.expenses().size)
        store.close()
        store.switchAccount(account)
        val reopened = store.repository(account)
        val positions = mutableListOf<Long>()
        val remote = DownloadRemote { owner, collection, after, limit ->
            positions.add(after)
            feed(*rows).pull(owner, collection, after, limit)
        }
        assertEquals(UploadPhase.FINISHED, synchronize(account, reopened, reject, remote, 1, { true }, 2))
        assertEquals(listOf(2L), positions)
        val result = reopened.expenses().single()
        assertEquals(other, result.id.value)
        assertEquals(19900L, result.total.centavos)
        assertEquals("Food", result.items.single().category?.name)
        assertEquals("Bread", result.note)
        assertEquals(PaymentMethod.CASH, result.paymentMethod)
        reopened.restart()
        assertEquals(UploadPhase.MORE, synchronize(account, reopened, reject, remote, 0, { true }, 1, 1))
        assertEquals(other, reopened.expenses().single().id.value)
        assertEquals(UploadPhase.FINISHED, synchronize(account, reopened, reject, remote, 0, { true }))
        assertEquals(3L, reopened.position(book))
        assertTrue(reopened.pendingOperations().isEmpty())
        store.prepareLogout(account, true)
        store.switchAccount(account)
        assertEquals(0L, store.repository(account).position(book))
    }

    @Test fun lostReceiptBeforePull() = withStore { _, local ->
        val row = Expense(ExpenseId(purchase), ExpenseId(book), java.time.LocalDate.of(2026, 12, 13),
            listOf(ExpenseItem(ExpenseId(line), "Coffee", PhpMoney(9950), 2,
                ExpenseCategory(ExpenseId(category), ExpenseId(book), "Food"))), PaymentMethod.CASH, "Coffee")
        val operation = id()
        local.saveExpense(row, operation)
        var requests = 0
        val server = UploadRemote { _, op, _ ->
            assertEquals(operation, op)
            if (++requests == 1) throw IOException()
            buildJsonObject {
                put("status", "applied"); put("operation_id", op); put("id", purchase)
                put("book_id", book); put("revision", 3)
            }
        }
        val history = feed(JsonObject(change(1) + ("operation_id" to JsonPrimitive(operation))))
        assertEquals(UploadPhase.RETRYING, synchronize(account, local, server, history, 0, { true }))
        assertEquals(0L, local.position(book))
        assertEquals(UploadPhase.FINISHED, synchronize(account, local, server, history, 1, { true }))
        assertFalse(local.hasConflicts())
        assertEquals(1L, local.position(book))
        assertEquals(1, local.expenses().size)
        assertTrue(local.pendingOperations().isEmpty())
    }

    @Test fun rejectWrongPageOrAccount() = withStore { store, local ->
        for (bad in listOf(change(2, collection = id()), change(4))) {
            assertEquals(UploadPhase.PAUSED, synchronize(account, local, reject, feed(change(1), bad), 0, { true }))
            assertEquals(0L, local.position(book))
            assertTrue(local.expenses().isEmpty())
        }
        val reader = DownloadRemote { _, _, _, _ ->
            store.switchAccount(id())
            JsonArray(listOf(change(1)))
        }
        assertEquals(UploadPhase.AUTH, synchronize(account, local, reject, reader, 0, { store.state.value.accountId == account }))
        store.switchAccount(account)
        assertTrue(store.repository(account).expenses().isEmpty())
    }

    @Test fun editDeleteAcrossRestart() = withStore { store, local ->
        val original = change(1)
        val deletion = change(2, deleted = true)
        local.applyPage(book, 0, JsonArray(listOf(original)))
        val row = local.expenses().single()
        local.saveExpense(Expense(row.id, row.bookId, row.date, row.items, note = "My draft"), id())
        assertEquals(UploadPhase.CONFLICT, synchronize(account, local, reject, feed(original, deletion), 0, { true }))
        store.close(); store.switchAccount(account)
        val reopened = store.repository(account)
        val review = reopened.ledger().conflicts.single()
        assertTrue(review.cloudDeleted); assertFalse(review.phoneDeleted)
        assertEquals("My draft", review.phone.note)
        assertEquals("Coffee", review.cloud.note)
        reopened.saveExpense(Expense(ExpenseId(other), row.bookId, row.date, row.items.map { it.copy(id = ExpenseId(id())) }), id())
        assertEquals(other, reopened.head()?.purchaseId())
        assertTrue(reopened.resolve(review, Resolution.CLOUD))
        assertFalse(reopened.resolve(review, Resolution.PHONE))
        assertEquals(other, reopened.pendingOperations().single().purchaseId())
        assertEquals(other, reopened.expenses().single().id.value)
        assertTrue(reopened.ledger().conflicts.isEmpty())
    }

    @Test fun staleResolution() = withStore { _, local ->
        local.applyPage(book, 0, JsonArray(listOf(change(1))))
        val row = local.expenses().single()
        local.saveExpense(row, id())
        local.applyPage(book, 1, JsonArray(listOf(change(2, "Tea"))))
        val first = local.ledger().conflicts.single()
        local.saveExpense(Expense(row.id, row.bookId, row.date, row.items, note = "Reconciled"), id())
        assertFalse(local.resolve(first, Resolution.CLOUD))
        val second = local.ledger().conflicts.single()
        local.applyPage(book, 2, JsonArray(listOf(change(3, "Water"))))
        assertFalse(local.resolve(second, Resolution.PHONE))
        val previous = local.pendingOperations().map { it.operationId }
        assertTrue(local.resolve(local.ledger().conflicts.single(), Resolution.PHONE))
        val fresh = local.pendingOperations().single()
        assertFalse(fresh.operationId in previous)
        val request = Json.parseToJsonElement(fresh.payload).jsonObject
        assertEquals(9L, request.getValue("expected_revision").jsonPrimitive.long)
        assertEquals("Reconciled", request.getValue("note").jsonPrimitive.content)
        val newer = feed(change(1), change(2), change(3), change(4, "Milk"))
        assertEquals(UploadPhase.CONFLICT, synchronize(account, local, reject, newer, 0, { true }))
        val latest = local.ledger().conflicts.single()
        assertEquals("Milk", latest.cloud.note)
        assertEquals("Reconciled", latest.phone.note)
        assertTrue(local.resolve(latest, Resolution.CLOUD))
        assertEquals("Milk", local.expenses().single().note)
        assertTrue(local.pendingOperations().isEmpty())
    }

    @Test fun deleteAgainstCloudEdit() = withStore { _, local ->
        local.applyPage(book, 0, JsonArray(listOf(change(1))))
        local.deleteExpense(purchase, id())
        local.applyPage(book, 1, JsonArray(listOf(change(2, "Edited"))))
        val review = local.ledger().conflicts.single()
        assertTrue(review.phoneDeleted); assertFalse(review.cloudDeleted)
        assertTrue(local.resolve(review, Resolution.PHONE))
        val body = Json.parseToJsonElement(local.pendingOperations().single().payload).jsonObject
        assertEquals("delete_expense", body.getValue("action").jsonPrimitive.content)
        assertEquals(6L, body.getValue("expected_revision").jsonPrimitive.long)
        assertTrue(local.expenses().isEmpty())
    }

    @Test fun liveUpdatesAndStaleForm() = withStore { _, local ->
        val source = LocalExpenseDataSource(account, local, PersonalCollectionSource { error("Already initialized") })
        coroutineScope {
            val loaded = async { withTimeout(10000) { source.changes().first { it.saved.isNotEmpty() } } }
            local.applyPage(book, 0, JsonArray(listOf(change(1))))
            val original = loaded.await().saved.single()
            local.applyPage(book, 1, JsonArray(listOf(change(2, "Remote"))))
            try {
                source.saveChecked(original.expense, id(), original.version)
                fail("Stale form overwrote the remote copy")
            } catch (_: PurchaseChanged) { }
            assertEquals("Remote", local.expenses().single().note)
            assertTrue(local.pendingOperations().isEmpty())
        }
    }
}
