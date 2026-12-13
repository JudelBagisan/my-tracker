package com.mytracker.app.core.database

import android.content.Context
import androidx.room.Room
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class AccountStorageTest {
    // Short method names keep Robolectric's native SQLite fixture paths within Windows limits.
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var storage: AccountStorage
    private val accountA = UUID.randomUUID().toString()
    private val accountB = UUID.randomUUID().toString()

    @Before fun setup() {
        context = RuntimeEnvironment.getApplication()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        storage = AccountStorage(context, scope)
    }
    @After fun cleanup() = runBlocking { storage.close(); scope.cancel() }
    private fun record(owner: String = accountA) = LocalCollection(
        UUID.randomUUID().toString(), owner, "expense_book", "Personal expenses", serverRevision = 1,
    )

    @Test fun privateSettings() = runBlocking {
        val profile = Profile("Sample", "Asia/Tokyo")
        storage.switchAccount(accountA)
        storage.cacheProfile(accountA, profile)
        storage.display(accountA, Appearance.Dark, true)
        withTimeout(5000) { storage.state.first { it.privacy && it.profile == profile } }
        storage.switchAccount(accountB)
        assertEquals(Profile(), storage.state.value.profile)
        assertFalse(storage.state.value.privacy)
        storage.switchAccount(accountA)
        assertEquals(profile, storage.state.value.profile)
        assertEquals(Appearance.Dark, storage.state.value.appearance)
        assertTrue(storage.state.value.privacy)
        assertEquals(0, storage.deleteAccount(accountA) {})
        storage.switchAccount(accountA)
        assertEquals(Profile(), storage.state.value.profile)
        assertFalse(storage.state.value.privacy)
    }

    @Test fun deletionGate() = runBlocking {
        storage.switchAccount(accountA)
        val repo = storage.repository(accountA)
        repo.cacheCollections(listOf(record()))
        try {
            storage.deleteAccount(accountA) { error("transfer required") }
            fail()
        } catch (e: IllegalStateException) { assertEquals("transfer required", e.message) }
        assertEquals(1, repo.collections().size)
        repo.saveCollection(record(), UUID.randomUUID().toString())
        assertEquals(1, storage.deleteAccount(accountA) { fail("remote deletion despite pending change") })
        assertEquals(1, repo.pendingOperations().size)
    }

    @Test fun reopenKeepsRecordAndOutbox() = runBlocking {
        storage.switchAccount(accountA)
        val draft = record()
        val operationId = UUID.randomUUID().toString()
        storage.repository(accountA).saveCollection(draft, operationId)
        storage.close()
        storage = AccountStorage(context, scope)
        storage.switchAccount(accountA)
        assertEquals(draft, storage.repository(accountA).collections().single())
        assertEquals(operationId, storage.repository(accountA).pendingOperations().single().operationId)
    }

    @Test fun switchInvalidatesOldHandles() = runBlocking {
        storage.switchAccount(accountA)
        val previous = storage.repository(accountA)
        previous.saveCollection(record(), UUID.randomUUID().toString())
        storage.switchAccount(accountB)
        assertTrue(storage.repository(accountB).collections().isEmpty())
        assertTrue(storage.repository(accountB).pendingOperations().isEmpty())
        expectFailure { previous.collections() }
        expectFailure { previous.saveCollection(record(), UUID.randomUUID().toString()) }
        expectFailure { storage.repository(accountB).saveCollection(record(accountA), UUID.randomUUID().toString()) }
        storage.switchAccount(accountA)
        assertEquals(1, storage.repository(accountA).collections().size)
    }

    @Test fun preferencesStayIsolated() = runBlocking {
        storage.switchAccount(accountA)
        storage.setStartDestination(accountA, "Calendar")
        withTimeout(5_000) { storage.state.first { it.startDestination == "Calendar" } }
        storage.close()
        storage = AccountStorage(context, scope)
        storage.switchAccount(accountA)
        assertEquals("Calendar", storage.state.value.startDestination)
        storage.switchAccount(accountB)
        assertEquals("Home", storage.state.value.startDestination)
        expectFailure { storage.setStartDestination(accountA, "Expenses") }
        expectFailure { storage.setStartDestination(accountB, "NotAScreen") }
        storage.switchAccount(accountA)
        assertEquals("Calendar", storage.state.value.startDestination)
    }

    @Test fun retriesAreIdempotent() = runBlocking {
        storage.switchAccount(accountA)
        val repository = storage.repository(accountA)
        val draft = record()
        val operationId = UUID.randomUUID().toString()
        repository.saveCollection(draft, operationId)
        repository.saveCollection(draft, operationId)
        repository.saveCollection(draft.copy(name = "Later edit"), UUID.randomUUID().toString())
        repository.saveCollection(draft, operationId)
        expectFailure { repository.saveCollection(draft.copy(name = "Conflicting reuse"), operationId) }
        assertEquals("Later edit", repository.collections().single().name)
        assertEquals(2L, repository.collections().single().localRevision)
        val operations = repository.pendingOperations()
        assertEquals(2, operations.size)
        assertTrue(operations[0].sequence < operations[1].sequence)
    }

    @Test fun logoutRequiresDiscard() = runBlocking {
        storage.switchAccount(accountA)
        val previous = storage.repository(accountA)
        previous.saveCollection(record(), UUID.randomUUID().toString())
        assertEquals(1, storage.prepareLogout(accountA, discardPending = false))
        assertEquals(1, previous.collections().size)
        assertEquals(0, storage.prepareLogout(accountA, discardPending = true))
        expectFailure { previous.collections() }
        storage.switchAccount(accountA)
        assertTrue(storage.repository(accountA).collections().isEmpty())
        assertTrue(storage.repository(accountA).pendingOperations().isEmpty())
    }

    @Test fun sessionLossPreservesDraft() = runBlocking {
        storage.close()
        val canceled = mutableListOf<String>()
        storage = AccountStorage(context, scope, listOf(AccountCleanupHook { canceled.add(it) }))
        storage.switchAccount(accountA)
        val previous = storage.repository(accountA)
        previous.saveCollection(record(), UUID.randomUUID().toString())
        storage.switchAccount(null)
        expectFailure { previous.pendingOperations() }
        storage.switchAccount(accountA)
        assertEquals(1, storage.repository(accountA).pendingOperations().size)
        storage.prepareLogout(accountA, discardPending = true)
        assertEquals(listOf(accountA, accountA), canceled)
    }

    @Test fun failedQueueWriteRollsBack() = runBlocking {
        val name = "transaction-${UUID.randomUUID()}.db"
        val database = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
        try {
            val dao = database.records()
            val original = record()
            dao.putCollection(original)
            expectFailure {
                dao.saveAndEnqueue(original.copy(name = "Must roll back", localRevision = 2), PendingOperation(
                    operationId = UUID.randomUUID().toString(), recordId = "missing-parent",
                    payload = "{}", createdAtMillis = 1,
                ))
            }
            assertEquals(original, dao.collections().single())
            assertEquals(0, dao.pendingCount())
        } finally { database.close(); context.deleteDatabase(name) }
    }

    @Test fun sessionLossClearsCache() = runBlocking {
        val key = AccountStorage.accountFileKey(accountA)
        val database = Room.databaseBuilder(context, TrackerDatabase::class.java, "tracker-$key.db").build()
        val synced = record()
        database.records().putCollection(synced)
        database.close()
        storage.switchAccount(accountA)
        val pending = record()
        storage.repository(accountA).saveCollection(pending, UUID.randomUUID().toString())
        storage.switchAccount(null)
        storage.switchAccount(accountA)
        assertEquals(listOf(pending), storage.repository(accountA).collections())
    }

    private suspend fun expectFailure(block: suspend () -> Unit) {
        try { block() } catch (_: Exception) { return }
        fail("Expected operation to be rejected")
    }
}
