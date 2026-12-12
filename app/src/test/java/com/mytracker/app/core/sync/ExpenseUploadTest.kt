package com.mytracker.app.core.sync

import androidx.work.BackoffPolicy
import androidx.work.NetworkType
import com.mytracker.app.core.database.*
import com.mytracker.app.core.expense.*
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ExpenseUploadTest {
    private fun id() = UUID.randomUUID().toString()
    private val account = id()
    private val book = id()
    private fun purchase() = Expense(ExpenseId(id()),ExpenseId(book),LocalDate.of(2026,12,12),
        listOf(ExpenseItem(ExpenseId(id()),"Rice",PhpMoney(1235),2)))
    private fun ack(op: String, body: JsonObject, revision: Long) = buildJsonObject {
        put("status","applied"); put("operation_id",op); put("book_id",book)
        put("id",body.getValue("id")); put("revision",revision)
    }
    private fun withStore(block: suspend (AccountStorage,AccountStorage.AccountRepository) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(RuntimeEnvironment.getApplication(),scope)
        try {
            store.switchAccount(account)
            val queue = store.repository(account)
            queue.cacheCollections(listOf(LocalCollection(book,account,"expense_book","Personal",1)))
            block(store,queue)
        } finally { store.close(); scope.cancel() }
    }

    @Test fun reconnectAndReplay() = withStore { store, queue ->
        val original = purchase()
        queue.saveExpense(original,id())
        val receipts = mutableMapOf<String,JsonObject>()
        var calls = 0
        val server = UploadRemote { owner, op, payload ->
            assertEquals(account,owner)
            val receipt = receipts.getOrPut(op) { ack(op,payload,3) }
            if (++calls == 1) throw IOException("Lost the response after commit")
            receipt
        }
        assertEquals(UploadPhase.RETRYING,drainUploads(account,queue,server,0,{true}))
        assertEquals(1,queue.pendingOperations().size)
        store.close(); store.switchAccount(account)
        val reopened = store.repository(account)
        assertEquals(UploadPhase.FINISHED,drainUploads(account,reopened,server,1,{true}))
        assertEquals(1,receipts.size); assertEquals(2,calls)
        assertEquals(0,reopened.pendingOperations().size)
        assertEquals(original.id,reopened.expenses().single().id)
        store.switchAccount(null)
        store.switchAccount(account)
        val resumed = store.repository(account)
        assertEquals(original.id,resumed.expenses().single().id)
        resumed.deleteExpense(original.id.value,id())
        assertEquals(3L,Json.parseToJsonElement(resumed.head()!!.payload).jsonObject.getValue("expected_revision").jsonPrimitive.long)
    }

    @Test fun editsDuringUpload() = withStore { _, queue ->
        val original = purchase()
        val other = purchase()
        val edited = Expense(original.id,original.bookId,original.date,original.items.map { it.copy(quantity=4) })
        queue.saveExpense(original,id())
        val expected = mutableListOf<Long?>()
        val actions = mutableListOf<String>()
        val server = UploadRemote { _, op, body ->
            expected += body.getValue("expected_revision").jsonPrimitive.longOrNull
            actions += body.getValue("action").jsonPrimitive.content
            if (expected.size == 1) {
                queue.saveExpense(other,id())
                queue.saveExpense(edited,id())
                queue.deleteExpense(original.id.value,id())
                queue.saveExpense(edited,id())
            }
            ack(op,body,expected.size.toLong()*3)
        }
        assertEquals(UploadPhase.MORE,drainUploads(account,queue,server,0,{true},2))
        assertEquals(3,queue.pendingOperations().size)
        assertEquals(UploadPhase.FINISHED,drainUploads(account,queue,server,0,{true}))
        assertEquals(listOf(null,null,3L,9L,12L),expected)
        assertEquals(listOf("upsert_expense","upsert_expense","upsert_expense","delete_expense","upsert_expense"),actions)
        assertEquals(4940L,queue.expenses().single { it.id==original.id }.total.centavos)
        assertEquals(2,queue.expenses().size)
    }

    @Test fun rejectedAndBounded() = withStore { _, queue ->
        queue.saveExpense(purchase(),id())
        val pending = queue.head()
        for ((status,phase) in listOf("invalid" to UploadPhase.INVALID, "conflict" to UploadPhase.CONFLICT)) {
            val remote = UploadRemote { _,_,_ -> buildJsonObject { put("status",status) } }
            assertEquals(phase,drainUploads(account,queue,remote,0,{true}))
        }
        val incorrect = UploadRemote { _,_,body -> ack(id(),body,2) }
        assertEquals(UploadPhase.PAUSED,drainUploads(account,queue,incorrect,0,{true}))
        val offline = UploadRemote { _,_,_ -> throw IOException() }
        assertEquals(UploadPhase.PAUSED,drainUploads(account,queue,offline,MAX_ATTEMPTS-1,{true}))
        assertEquals(UploadPhase.AUTH,drainUploads(account,queue,offline,0,{false}))
        assertEquals(pending,queue.head())
    }

    @Test fun accountSwitch() = withStore { store, queue ->
        queue.saveExpense(purchase(),id())
        val other = id()
        val remote = UploadRemote { _,op,body ->
            store.switchAccount(other)
            ack(op,body,3)
        }
        assertEquals(UploadPhase.AUTH, drainUploads(account,queue,remote,0,{store.state.value.accountId==account}))
        store.openForUpload(account) { true }
        assertEquals(other,store.state.value.accountId)
        assertTrue(store.repository(other).pendingOperations().isEmpty())
        store.switchAccount(account)
        assertEquals(1,store.repository(account).pendingOperations().size)
    }

    @Test fun cancellation() = withStore { _, queue ->
        queue.saveExpense(purchase(),id())
        val remote = UploadRemote { _,_,_ -> throw CancellationException("stopped") }
        try { drainUploads(account,queue,remote,0,{true}); fail("Cancellation swallowed") }
        catch (_: CancellationException) { assertEquals(1,queue.pendingOperations().size) }
    }

    @Test fun networkAndBackoff() {
        val spec = uploadRequest(account).workSpec
        assertEquals(NetworkType.CONNECTED,spec.constraints.requiredNetworkType)
        assertEquals(BackoffPolicy.EXPONENTIAL,spec.backoffPolicy)
        assertEquals(30_000L,spec.backoffDelayDuration)
        assertEquals(account,spec.input.getString(ACCOUNT))
        assertEquals(1,spec.input.keyValueMap.size)
    }
}
