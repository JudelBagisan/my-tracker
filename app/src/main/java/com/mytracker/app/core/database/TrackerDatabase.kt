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
    @Query("SELECT count(*) FROM outbox")
    abstract suspend fun pendingCount(): Int
    @Query("SELECT count(*) FROM outbox")
    abstract fun observePendingCount(): Flow<Int>
    @Upsert abstract suspend fun putCollection(record: LocalCollection)
    @Insert abstract suspend fun enqueue(operation: PendingOperation)
    @Query("DELETE FROM outbox") abstract suspend fun clearOutbox()
    @Query("DELETE FROM collections") abstract suspend fun clearCollections()
    @Query("DELETE FROM collections WHERE id NOT IN (SELECT recordId FROM outbox)")
    abstract suspend fun clearSyncedCollections()

    @Transaction
    open suspend fun saveAndEnqueue(record: LocalCollection, operation: PendingOperation) {
        putCollection(record)
        enqueue(operation)
    }

    @Transaction
    open suspend fun clearAccount() {
        clearOutbox()
        clearCollections()
    }
}

@Database(entities = [LocalCollection::class, PendingOperation::class, CategoryRow::class, ExpenseRow::class, ItemRow::class],
    version = 3, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)])
internal abstract class TrackerDatabase : RoomDatabase() {
    abstract fun records(): TrackerDao
    abstract fun expenses(): ExpenseDao
}
