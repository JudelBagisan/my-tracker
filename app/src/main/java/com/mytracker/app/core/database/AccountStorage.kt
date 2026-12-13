package com.mytracker.app.core.database

import android.content.Context
import com.mytracker.app.core.notifications.ActivityAlarms
import com.mytracker.app.core.notifications.ReminderTarget
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.room.withTransaction
import com.mytracker.app.core.expense.*
import kotlinx.serialization.json.JsonArray
import com.mytracker.app.AppDestination
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.mytracker.app.core.sync.UploadQueue
import com.mytracker.app.core.sync.UploadReceipt

class PurchaseChanged : IllegalStateException()

/** One active, account-bound handle. Old handles fail closed after switch/logout. */
class AccountStorage(
    context: Context,
    private val scope: CoroutineScope,
    private val cleanupHooks: List<AccountCleanupHook> = emptyList(),
) : LocalDataController, AccountSettings {
    private val context = context.applicationContext
    private val mutex = Mutex()
    private val alarms = ActivityAlarms(this.context)
    // An old account database can survive process death. Only the last opened account may deliver.
    private val reminderOwner by lazy { this.context.getSharedPreferences("reminder_owner", Context.MODE_PRIVATE) }

    /** Session changes, alarm recovery and delivery share one lock, even on a cold process start. */
    private suspend fun withReminderAccount(block: suspend (TrackerDatabase, String) -> Unit) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val session = active
                val key = session?.let { accountFileKey(it.accountId) } ?: reminderOwner.getString("key", null)
                    ?: return@withLock
                if (session != null) block(session.database, key)
                else withExistingFile(key) { db -> block(db, key) }
            }
        }

    private suspend fun withExistingFile(key: String, block: suspend (TrackerDatabase) -> Unit) {
        if (!key.matches(Regex("[0-9a-f]{64}"))) return
        val name = "tracker-$key.db"
        if (!context.getDatabasePath(name).isFile) return
        val db = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
        try { block(db) } finally { db.close() }
    }

    internal suspend fun restoreReminders() = withReminderAccount { db, key -> db.reconcile(key, alarms) }

    internal suspend fun deliverReminder(target: ReminderTarget, due: Long) = withReminderAccount { db, key ->
        if (key == target.accountKey)
            db.deliver(target.activityId, due, System.currentTimeMillis()) { alarms.post(target, it) }
    }

    private suspend fun clearAlerts(db: TrackerDatabase, key: String) {
        val dao = db.reminders()
        dao.all().forEach { alarms.cancel(ReminderTarget(key, it.activityId)) }
        dao.clear()
    }

    private suspend fun cancelReminders(session: Session) {
        reminderOwner.edit().remove("key").apply()
        clearAlerts(session.database, accountFileKey(session.accountId))
    }

    @Volatile private var active: Session? = null
    private val mutableState = MutableStateFlow(LocalDataState())
    override val state = mutableState.asStateFlow()
    private val startKey = stringPreferencesKey("start_destination")

    private val nameKey = stringPreferencesKey("profile_name")
    private val zoneKey = stringPreferencesKey("report_zone")
    private val appearanceKey = stringPreferencesKey("appearance")
    private val privateKey = androidx.datastore.preferences.core.booleanPreferencesKey("secure_window")

    private fun Preferences.snapshot(account: String, count: Int, other: Int) = LocalDataState(
        account, true, this[startKey].validDestination(), count,
        profile = Profile(this[nameKey].orEmpty(), this[zoneKey] ?: "Asia/Manila"),
        appearance = Appearance.entries.find { it.name == this[appearanceKey] } ?: Appearance.System,
        privacy = this[privateKey] ?: false, otherPending = other,
    )

    override suspend fun cacheProfile(account: String, profile: Profile) = mutex.withLock {
        checkNotNull(active?.takeIf { it.accountId == account }).preferences.edit {
            it[nameKey] = profile.name
            it[zoneKey] = profile.zone
        }
        Unit
    }

    override suspend fun display(account: String, appearance: Appearance, privacy: Boolean) = mutex.withLock {
        checkNotNull(active?.takeIf { it.accountId == account }).preferences.edit {
            it[appearanceKey] = appearance.name
            it[privateKey] = privacy
        }
        Unit
    }

    private class Session(
        val accountId: String,
        val database: TrackerDatabase,
        val preferences: DataStore<Preferences>,
        val preferenceJob: Job,
    ) { var observation: Job? = null }

    override suspend fun switchAccount(accountId: String?) = open(accountId) { true }

    /** A cold worker may reopen the current account, never displace a different active one. */
    internal suspend fun openForUpload(accountId: String, authorized: () -> Boolean) =
        open(accountId) { authorized() && (active == null || active?.accountId == accountId) }

    private suspend fun open(accountId: String?, authorized: () -> Boolean) = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            if (!authorized()) return@withLock
            val previous = reminderOwner.getString("key", null)
            if (active == null && previous != null && previous != accountId?.let { accountFileKey(it) }) {
                reminderOwner.edit().remove("key").apply()
                withExistingFile(previous) { clearAlerts(it, previous) }
            }
            if (active?.accountId == accountId && (accountId == null || state.value.ready)) return@withLock
            // Mask old UI immediately, before disk cleanup or opening another account.
            mutableState.value = LocalDataState(accountId)
            try {
                releaseActive(clearSynced = true)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.value = LocalDataState(accountId, error = STORAGE_ERROR)
                return@withLock
            }
            if (accountId == null) return@withLock
            var database: TrackerDatabase? = null
            var preferenceJob: Job? = null
            try {
                val key = accountFileKey(accountId)
                database = Room.databaseBuilder(context, TrackerDatabase::class.java, "tracker-$key.db")
                    .build() // No destructive migration fallback; preserve data on schema mismatch.
                preferenceJob = SupervisorJob(scope.coroutineContext[Job])
                val preferences = PreferenceDataStoreFactory.create(
                    scope = CoroutineScope(preferenceJob + Dispatchers.IO),
                    produceFile = { File(context.filesDir, "datastore/account-$key.preferences_pb") },
                )
                val prefs = preferences.data.first()
                val count = database.records().pendingCount() // Open/validate before allowing the shell.
                val session = Session(accountId, database, preferences, preferenceJob)
                reminderOwner.edit().putString("key", key).apply()
                active = session
                mutableState.value = prefs.snapshot(accountId, count, database.records().observeOtherPending().first())
                session.observation = scope.launch {
                    combine(preferences.data, session.database.records().observePendingCount(),
                        session.database.records().observeOtherPending()) { latest, pending, other ->
                        latest.snapshot(accountId, pending, other)
                    }.catch { error ->
                        if (error is CancellationException) throw error
                        if (active === session) mutableState.value = LocalDataState(accountId, error = STORAGE_ERROR)
                    }.collect { value -> if (active === session) mutableState.value = value }
                }
            } catch (error: Exception) {
                preferenceJob?.cancelAndJoin()
                database?.close()
                active = null
                mutableState.value = LocalDataState(accountId, error = STORAGE_ERROR)
                if (error is CancellationException) throw error
            }
        }
    }

    fun repository(accountId: String): AccountRepository {
        val session = active
        check(session != null && session.accountId == accountId && state.value.ready) { "Account storage is not ready" }
        return AccountRepository(session)
    }

    inner class AccountRepository internal constructor(private val token: Any) : UploadQueue {
        private suspend fun <T> access(block: suspend (Session) -> T): T = mutex.withLock {
            val session = active
            check(session != null && session === token && state.value.ready) { "This account session has closed" }
            block(session)
        }

        internal suspend fun <T> shared(block: suspend SharedDao.() -> T): T = access { session ->
            session.database.withTransaction { block(session.database.shared()) }
        }

        internal fun sharedChanges() = flow {
            emitAll(access { it.database.shared().changes() })
        }.flowOn(Dispatchers.IO)

        suspend fun collections(): List<LocalCollection> = access { it.database.records().collections() }
        suspend fun pendingOperations(): List<PendingOperation> = access { it.database.records().pending() }
        override suspend fun head() = access { it.database.records().nextUpload() }
        internal fun changes() = flow {
            emitAll(access { it.database.records().observeChanges() })
        }.flowOn(Dispatchers.IO)

        internal suspend fun ledger() = access { it.database.ledger() }
        internal suspend fun hasConflicts() = access { it.database.records().conflicts().isNotEmpty() }
        internal suspend fun position(book: String) = access { it.database.records().position(book) ?: 0L }
        internal suspend fun restart() = access { it.database.records().restart() }
        internal suspend fun applyPage(book: String, after: Long, page: JsonArray) = access {
            it.database.applyPage(it.accountId, book, after, page)
        }
        internal suspend fun resolve(review: ExpenseConflict, choice: Resolution) =
            access { it.database.resolveConflict(review, choice) }

        override suspend fun acknowledge(operation: PendingOperation, receipt: UploadReceipt) = access { session ->
            session.database.withTransaction {
                val records = session.database.records()
                check(records.nextUpload() == operation)
                val payload = Json.parseToJsonElement(operation.payload).jsonObject
                check(receipt.operationId == operation.operationId && receipt.bookId == operation.recordId &&
                    receipt.expenseId == payload.getValue("id").jsonPrimitive.content)
                val expenses = session.database.expenses()
                val current = checkNotNull(expenses.expense(receipt.expenseId))
                check(current.bookId == receipt.bookId && receipt.revision > (current.serverRevision ?: 0L))
                // Preserve edits and tombstones created while this network request was in flight.
                expenses.putExpense(current.copy(serverRevision = receipt.revision))
                check(records.acknowledge(operation.operationId) == 1)
                // Only the next mutation for THIS purchase can inherit this acknowledgement.
                val next = records.pending().firstOrNull { row ->
                    row.recordId == receipt.bookId &&
                        Json.parseToJsonElement(row.payload).jsonObject["id"]?.jsonPrimitive?.content == receipt.expenseId
                }
                if (next != null) {
                    val body = Json.parseToJsonElement(next.payload).jsonObject
                    val rebased = JsonObject(body + ("expected_revision" to JsonPrimitive(receipt.revision)))
                    check(records.rebase(next.operationId, rebased.toString()) == 1)
                }
            }
        }

        /** Cache verified server identities without creating a local mutation. */
        suspend fun cacheCollections(records: List<LocalCollection>) = access { session ->
            records.forEach {
                require(UUID.fromString(it.id).toString() == it.id)
                require(it.ownerId == session.accountId && it.kind in setOf("expense_book", "calendar"))
                require(it.name.isNotBlank() && it.name.length <= 80 && (it.serverRevision ?: 0) > 0)
            }
            session.database.withTransaction {
                records.forEach { row ->
                    val old = session.database.records().collection(row.id)
                    if (old == null) session.database.records().putCollection(row)
                    else require(old.ownerId == row.ownerId && old.kind == row.kind)
                }
            }
        }

        internal suspend fun calendarEvents(calendarId: String) = access { session ->
            val calendar = checkNotNull(session.database.records().collection(calendarId))
            require(calendar.kind == "calendar" && calendar.ownerId == session.accountId)
            session.database.activities().list(calendarId)
        }

        internal suspend fun saveActivity(row: ActivityRow, operationId: String, delete: Boolean = false) =
            access { it.database.writeActivity(it.accountId, row, operationId, delete) }

        internal suspend fun saveWithReminder(event: ActivityRow, operation: String, delete: Boolean, option: ReminderSpec?) =
            access { session ->
                val db = session.database
                val target = ReminderTarget(accountFileKey(session.accountId), event.id)
                db.withTransaction {
                    val calendar = checkNotNull(db.records().collection(event.calendarId))
                    require(calendar.ownerId == session.accountId && calendar.kind == "calendar")
                    val old = db.activities().find(event.id)
                    val changed = delete || old != event.copy(serverRevision = old?.serverRevision)
                    if (changed) db.writeActivity(session.accountId, event, operation, delete)
                    val existing = db.reminders().get(event.id)
                    val enabled = option?.takeIf { !delete && event.status == EventStatus.SCHEDULED }
                    if (existing?.delivered == true && enabled?.trigger(event) == existing.due) return@withTransaction changed
                    if (existing != null) alarms.cancel(target)
                    if (enabled == null) db.reminders().remove(event.id)
                    else {
                        val due = enabled.trigger(event)
                        val timing = alarms.schedule(target, due)
                        db.reminders().put(ReminderRow(event.id, enabled.minutes, enabled.at.toSecondOfDay() / 60, due, timing))
                    }
                    changed
                }
            }

        internal suspend fun activityQueue() = access { it.database.activities().pending() }

        internal fun activityChanges() = flow {
            emitAll(access { it.database.activities().changes() })
        }.flowOn(Dispatchers.IO)
        internal suspend fun calendarSnapshot(calendar: String) = access {
            it.database.calendarSnapshot(it.accountId, calendar)
        }
        internal suspend fun activityHead() = access { it.database.activities().head() }
        internal suspend fun activityPosition(calendar: String) = access { it.database.activities().position(calendar) ?: 0L }
        internal suspend fun activityConflicts() = access { it.database.activities().conflicts().isNotEmpty() }
        internal suspend fun acknowledgeActivity(op: ActivityOperation, receipt: kotlinx.serialization.json.JsonObject) =
            access { it.database.ackActivity(it.accountId, op, receipt) }
        internal suspend fun applyActivities(calendar: String, after: Long, page: JsonArray) =
            access { session ->
                val db = session.database
                val ids = page.mapTo(hashSetOf()) { it.jsonObject.getValue("activity").jsonObject.getValue("id").jsonPrimitive.content }
                val cursor = db.applyActivities(session.accountId, calendar, after, page)
                db.reconcile(accountFileKey(session.accountId), alarms, ids)
                cursor
            }
        internal suspend fun resolveActivity(pair: ActivityConflict, choice: Resolution) =
            access { session ->
                val db = session.database
                val resolved = db.resolveActivity(session.accountId, pair, choice)
                if (resolved) db.reconcile(accountFileKey(session.accountId), alarms, setOf(pair.phone.id))
                resolved
            }

        suspend fun expenses(): List<Expense> = access { session ->
            session.database.withTransaction {
                val dao = session.database.expenses()
                dao.all().map { dao.readPurchase(it) }
            }
        }

        /** Purchase + items + category snapshots + outbox are one atomic local change. */
        suspend fun saveExpense(expense: Expense, operationId: String, expectedRevision: Long? = null,
            localVersion: Long? = null) = access { session ->
            require(UUID.fromString(operationId).toString() == operationId)
            require(expectedRevision == null || expectedRevision > 0)
            val baseRevision = expectedRevision ?: session.database.expenses().expense(expense.id.value)?.serverRevision
            val payload = buildJsonObject {
                put("version", 1); put("action", "upsert_expense")
                put("id", expense.id.value); put("book_id", expense.bookId.value)
                put("date", expense.date.toString()); put("currency", expense.currency.name)
                put("payment_method", expense.paymentMethod.name); put("note", expense.note)
                put("expected_revision", baseRevision)
                put("items", buildJsonArray { expense.items.forEach { item -> add(buildJsonObject {
                    put("id", item.id.value); put("name", item.name)
                    put("unit_price_centavos", item.unitPrice.centavos); put("quantity", item.quantity)
                    put("category_id", item.category?.id?.value); put("category_name", item.category?.name)
                }) } })
            }.toString()
            session.database.withTransaction {
                val records = session.database.records()
                val book = checkNotNull(records.collection(expense.bookId.value)) { "Expense book is missing" }
                require(book.ownerId == session.accountId && book.kind == "expense_book") { "Invalid expense book" }
                val prior = records.operation(operationId)
                if (prior != null) {
                    check(prior.recordId == book.id && prior.payload == payload) { "Operation ID reused for different data" }
                    return@withTransaction
                }
                val dao = session.database.expenses()
                val previous = dao.expense(expense.id.value)
                require(previous == null || previous.bookId == book.id) { "Expense cannot move between books" }
                if (localVersion != null && previous?.localRevision != localVersion) throw PurchaseChanged()
                dao.storePurchase(expense, baseRevision, Math.addExact(previous?.localRevision ?: 0L, 1L))
                records.enqueue(PendingOperation(operationId = operationId, recordId = book.id,
                    payload = payload, createdAtMillis = System.currentTimeMillis()))
            }
        }

        /** Keep a tombstone, items and all prior operations until the future sync protocol acknowledges them. */
        suspend fun deleteExpense(id: String, operationId: String, localVersion: Long? = null) = access { session ->
            require(UUID.fromString(id).toString() == id)
            require(UUID.fromString(operationId).toString() == operationId)
            session.database.withTransaction {
                val dao = session.database.expenses()
                val row = checkNotNull(dao.expense(id)) { "Expense is missing" }
                val records = session.database.records()
                val book = checkNotNull(records.collection(row.bookId))
                require(book.ownerId == session.accountId && book.kind == "expense_book")
                val payload = buildJsonObject {
                    put("version", 1); put("action", "delete_expense"); put("id", id)
                    put("book_id", row.bookId); put("expected_revision", row.serverRevision)
                }.toString()
                val prior = records.operation(operationId)
                if (prior != null) {
                    check(prior.recordId == row.bookId && prior.payload == payload) { "Operation ID reused" }
                    return@withTransaction
                }
                if (localVersion != null && row.localRevision != localVersion) throw PurchaseChanged()
                check(row.deletedAt == null) { "Expense is already deleted" }
                dao.putExpense(row.copy(deletedAt = System.currentTimeMillis(), localRevision = Math.addExact(row.localRevision, 1)))
                records.enqueue(PendingOperation(operationId = operationId, recordId = row.bookId,
                    payload = payload, createdAtMillis = System.currentTimeMillis()))
            }
        }

        /** Callers keep operationId stable across retries. No network work is performed here. */
        suspend fun saveCollection(record: LocalCollection, operationId: String) = access { session ->
            require(UUID.fromString(record.id).toString() == record.id)
            require(UUID.fromString(operationId).toString() == operationId)
            require(record.ownerId == session.accountId) { "Record belongs to another account" }
            require(record.kind in setOf("expense_book", "calendar"))
            require(record.name.isNotBlank() && record.name.length <= 80)
            require(record.serverRevision == null || record.serverRevision > 0)
            val payload = buildJsonObject {
                put("version", 1); put("action", "upsert_collection")
                put("id", record.id); put("owner_id", record.ownerId); put("kind", record.kind)
                put("name", record.name); put("expected_revision", record.serverRevision)
            }.toString()
            val dao = session.database.records()
            val duplicate = dao.operation(operationId)
            if (duplicate != null) {
                check(duplicate.recordId == record.id && duplicate.payload == payload) { "Operation ID reused for different data" }
                return@access
            }
            val current = dao.collection(record.id)
            check(current == null || current.kind == record.kind) { "Collection type cannot change" }
            val next = record.copy(localRevision = Math.addExact(current?.localRevision ?: 0L, 1L))
            dao.saveAndEnqueue(next, PendingOperation(
                operationId = operationId, recordId = record.id, payload = payload,
                createdAtMillis = System.currentTimeMillis(),
            ))
        }
    }

    override suspend fun setStartDestination(accountId: String, destination: String) = mutex.withLock {
        require(AppDestination.entries.any { it.name == destination })
        val session = active
        check(session?.accountId == accountId) { "Account session changed" }
        checkNotNull(session).preferences.edit { it[startKey] = destination }
        Unit
    }

    override suspend fun prepareLogout(accountId: String, discardPending: Boolean): Int =
        finishAccount(accountId, discardPending, null)

    override suspend fun deleteAccount(account: String, deleteRemote: suspend () -> Unit): Int =
        finishAccount(account, false, deleteRemote)

    private suspend fun finishAccount(accountId: String, discardPending: Boolean, deleteRemote: (suspend () -> Unit)?): Int =
        withContext(NonCancellable + Dispatchers.IO) {
            mutex.withLock {
                val session = active
                check(session?.accountId == accountId) { "Account storage is unavailable; retry before signing out" }
                val dao = checkNotNull(session).database.records()
                val count = dao.pendingCount() + session.database.activities().pendingCount() +
                    session.database.shared().unsynced()
                if (count > 0 && !discardPending) return@withLock count
                // Exclude new local writes between the last pending check and server confirmation.
                deleteRemote?.invoke()
                cleanupHooks.forEach { it.cancelAccountWork(accountId) }
                cancelReminders(session)
                dao.clearAccount()
                session.preferences.edit { if (deleteRemote != null) it.clear() else it.remove(nameKey) }
                mutableState.value = LocalDataState()
                releaseActive(clearSynced = false)
                0
            }
        }

    /** Lock cached data on session loss; preserve unsynced records for this account's next login. */
    private suspend fun releaseActive(clearSynced: Boolean) {
        val session = active ?: return
        active = null
        session.observation?.cancelAndJoin()
        try {
            if (clearSynced) {
                cleanupHooks.forEach { it.cancelAccountWork(session.accountId) }
                cancelReminders(session)
                session.database.records().clearSyncedCollections()
            }
        } finally {
            session.preferenceJob.cancelAndJoin()
            session.database.close()
        }
    }

    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            mutableState.value = LocalDataState()
            releaseActive(clearSynced = false) // App process close is not logout.
        }
    }

    private fun String?.validDestination() = takeIf { value -> AppDestination.entries.any { it.name == value } } ?: "Home"

    companion object {
        const val STORAGE_ERROR = "Could not open your local data. Retry without clearing app data."
        internal fun accountFileKey(accountId: String): String {
            require(UUID.fromString(accountId).toString() == accountId) { "Invalid account identifier" }
            return MessageDigest.getInstance("SHA-256").digest(accountId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
