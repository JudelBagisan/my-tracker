package com.mytracker.app.core.database

import androidx.room.Dao
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Collection metadata only. Expense/item models are introduced in F06. */
@Entity(tableName = "collections")
data class LocalCollection(
    @PrimaryKey val id: String,
    val ownerId: String,
    val kind: String,
    val name: String,
    val serverRevision: Long? = null,
    val localRevision: Long = 1,
)

@Entity(
    tableName = "outbox",
    foreignKeys = [ForeignKey(
        entity = LocalCollection::class, parentColumns = ["id"], childColumns = ["recordId"],
        onDelete = ForeignKey.RESTRICT,
    )],
    indices = [Index(value = ["operationId"], unique = true), Index("recordId")],
)
data class PendingOperation(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val operationId: String,
    val recordId: String,
    val payload: String,
    val createdAtMillis: Long,
)

@Dao
internal abstract class TrackerDao {
    @Query("SELECT * FROM collections ORDER BY kind, id")
    abstract suspend fun collections(): List<LocalCollection>
    @Query("SELECT * FROM collections WHERE id = :id")
    abstract suspend fun collection(id: String): LocalCollection?
    @Query("SELECT * FROM outbox ORDER BY sequence")
    abstract suspend fun pending(): List<PendingOperation>
    @Query("SELECT * FROM outbox WHERE operationId = :id")
    abstract suspend fun operation(id: String): PendingOperation?
    @Query("SELECT * FROM outbox ORDER BY sequence LIMIT 1")
    abstract suspend fun head(): PendingOperation?
    @Query("DELETE FROM outbox WHERE operationId = :operation")
    abstract suspend fun acknowledge(operation: String): Int
    @Query("UPDATE outbox SET payload = :payload WHERE operationId = :operation")
    abstract suspend fun rebase(operation: String, payload: String): Int
    @Query("SELECT count(*) FROM outbox")
    abstract suspend fun pendingCount(): Int
    @Query("SELECT count(*) FROM outbox")
    abstract fun observePendingCount(): Flow<Int>
    @Query("SELECT (SELECT count(*) FROM activity_outbox) + (SELECT count(*) FROM shared_edits) + " +
        "(SELECT count(*) FROM recovered_edits)")
    abstract fun observeOtherPending(): Flow<Int>
    @Query("SELECT (SELECT count(*) FROM outbox) + (SELECT count(*) FROM expenses) + " +
        "(SELECT count(*) FROM expense_conflicts) + (SELECT count(*) FROM collections)")
    abstract fun observeChanges(): Flow<Int>
    @Query("SELECT * FROM expense_conflicts ORDER BY expenseId")
    abstract suspend fun conflicts(): List<ConflictRow>
    @Query("SELECT * FROM expense_conflicts WHERE expenseId = :id")
    abstract suspend fun conflict(id: String): ConflictRow?
    @Upsert abstract suspend fun putConflict(row: ConflictRow)
    @Query("DELETE FROM expense_conflicts WHERE expenseId = :id")
    abstract suspend fun removeConflict(id: String)
    @Query("SELECT position FROM expense_cursors WHERE bookId = :book")
    abstract suspend fun position(book: String): Long?
    @Upsert abstract suspend fun advance(row: CursorRow)
    @Query("DELETE FROM expense_cursors")
    abstract suspend fun restart()
    @Upsert abstract suspend fun putCollection(record: LocalCollection)
    @Insert abstract suspend fun enqueue(operation: PendingOperation)
    @Query("DELETE FROM outbox") abstract suspend fun clearOutbox()
    @Query("DELETE FROM collections") abstract suspend fun clearCollections()
    // Keep purchases available offline after an unexpected session loss.
    // Keep them locked to their own account on session loss. Explicit logout still clears all.
    @Query("DELETE FROM collections WHERE id NOT IN (SELECT recordId FROM outbox) AND id NOT IN (SELECT bookId FROM expenses) AND id NOT IN (SELECT calendarId FROM activities)")
    abstract suspend fun clearSyncedCollections()

    @Transaction
    open suspend fun saveAndEnqueue(record: LocalCollection, operation: PendingOperation) {
        putCollection(record)
        enqueue(operation)
    }

    @Query("DELETE FROM shared_spaces") abstract suspend fun clearShared()
    @Query("DELETE FROM recovered_edits") abstract suspend fun clearRecovered()

    @Transaction
    open suspend fun clearAccount() {
        clearShared()
        clearRecovered()
        clearOutbox()
        clearCollections()
    }
}

@Entity(tableName = "expense_cursors", foreignKeys = [ForeignKey(
    entity = LocalCollection::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE,
)])
internal data class CursorRow(@PrimaryKey val bookId: String, val position: Long)

@Entity(tableName = "expense_conflicts", foreignKeys = [ForeignKey(
    entity = ExpenseRow::class, parentColumns = ["id"], childColumns = ["expenseId"], onDelete = ForeignKey.CASCADE,
)])
internal data class ConflictRow(@PrimaryKey val expenseId: String, val revision: Long, val snapshot: String)

@Database(entities = [LocalCollection::class, PendingOperation::class, CategoryRow::class, ExpenseRow::class,
    ItemRow::class, CursorRow::class, ConflictRow::class, ActivityRow::class, ActivityOperation::class,
    ActivityCursor::class, ActivityConflictRow::class, ReminderRow::class, SharedSpace::class,
    SharedCopy::class, SharedEdit::class, RecoveredEdit::class], version = 8, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8)])
internal abstract class TrackerDatabase : RoomDatabase() {
    abstract fun shared(): SharedDao
    abstract fun reminders(): ReminderDao
    abstract fun activities(): ActivityDao
    abstract fun records(): TrackerDao
    abstract fun expenses(): ExpenseDao
}
