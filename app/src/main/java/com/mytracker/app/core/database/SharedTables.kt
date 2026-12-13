package com.mytracker.app.core.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// Kept outside the personal ledgers, including for a shared collection's owner.
@Entity(tableName = "shared_spaces")
internal data class SharedSpace(@PrimaryKey val id: String, val name: String, val book: Boolean,
    val role: String, val cursor: Long = -1)

@Entity(tableName = "shared_copies", primaryKeys = ["space", "id"], foreignKeys = [
    ForeignKey(entity = SharedSpace::class, parentColumns = ["id"], childColumns = ["space"], onDelete = ForeignKey.CASCADE)])
internal data class SharedCopy(val space: String, val id: String, val snapshot: String)

@Entity(tableName = "shared_edits", primaryKeys = ["space", "id"], indices = [Index("operation", unique = true)],
    foreignKeys = [ForeignKey(entity = SharedSpace::class, parentColumns = ["id"], childColumns = ["space"],
        onDelete = ForeignKey.CASCADE)])
internal data class SharedEdit(val space: String, val id: String, val operation: String, val payload: String,
    val personalChanges: String, val attempted: Boolean = false, val conflict: Boolean = false)

@Entity(tableName = "recovered_edits")
internal data class RecoveredEdit(@PrimaryKey val operation: String, val reason: String, val changes: String)

@Dao
internal interface SharedDao {
    @Query("SELECT * FROM shared_spaces ORDER BY name COLLATE NOCASE, id") suspend fun spaces(): List<SharedSpace>
    @Query("SELECT * FROM shared_spaces WHERE id=:id") suspend fun space(id: String): SharedSpace?
    @Upsert suspend fun put(space: SharedSpace)
    @Query("DELETE FROM shared_spaces WHERE id=:id") suspend fun removeSpace(id: String)
    @Query("SELECT * FROM shared_copies WHERE space=:space") suspend fun copies(space: String): List<SharedCopy>
    @Query("SELECT * FROM shared_copies WHERE space=:space AND id=:id") suspend fun copyOf(space: String, id: String): SharedCopy?
    @Upsert suspend fun put(copy: SharedCopy)
    @Query("DELETE FROM shared_copies WHERE space=:space AND id=:id") suspend fun removeCopy(space: String, id: String)
    @Query("SELECT * FROM shared_edits WHERE space=:space") suspend fun edits(space: String): List<SharedEdit>
    @Query("SELECT * FROM shared_edits WHERE operation=:op") suspend fun operation(op: String): SharedEdit?
    @Upsert suspend fun put(edit: SharedEdit)
    @Query("DELETE FROM shared_edits WHERE operation=:op") suspend fun dropEdit(op: String)
    @Upsert suspend fun recover(edit: RecoveredEdit)
    @Query("SELECT * FROM recovered_edits") suspend fun recovered(): List<RecoveredEdit>
    @Query("DELETE FROM recovered_edits WHERE operation=:op") suspend fun dismiss(op: String)
    @Query("SELECT (SELECT count(*) FROM shared_edits) + (SELECT count(*) FROM recovered_edits)")
    suspend fun unsynced(): Int
    @Query("SELECT (SELECT count(*) FROM shared_spaces) + (SELECT count(*) FROM shared_copies) + (SELECT count(*) FROM shared_edits) + (SELECT count(*) FROM recovered_edits)")
    fun changes(): Flow<Int>
}
