package com.mytracker.app.core.database

import androidx.room.*
import java.time.*
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class EventStatus(val label: String) {
    SCHEDULED("Scheduled"), COMPLETED("Completed"), CANCELED("Canceled")
}

/** Floating dates never pass through midnight UTC. Timed events keep their original zone. */
@Entity(tableName = "activities", foreignKeys = [ForeignKey(entity = LocalCollection::class,
    parentColumns = ["id"], childColumns = ["calendarId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("calendarId", "day"), Index("calendarId", "startMillis")])
data class ActivityRow(
    @PrimaryKey val id: String,
    val calendarId: String,
    val title: String,
    val day: String?,
    val startMillis: Long?,
    val endMillis: Long?,
    val zone: String?,
    val location: String,
    val notes: String,
    val status: EventStatus,
    val localRevision: Long = 0,
    val serverRevision: Long? = null,
    val deletedAt: Long? = null,
) {
    init {
        require(UUID.fromString(id).toString() == id && UUID.fromString(calendarId).toString() == calendarId)
        require(title.isNotBlank() && title.length <= 120) { "Enter a title of 1 to 120 characters." }
        require(location.length <= 200 && notes.length <= 1000) { "Shorten the location or notes." }
        if (day != null) {
            require(startMillis == null && endMillis == null && zone == null)
            require(LocalDate.parse(day).year in 1..9999)
        } else {
            require(startMillis != null && zone != null && zone in ZoneId.getAvailableZoneIds())
            require(endMillis == null || endMillis > startMillis) { "End must be after the start." }
            require(listOfNotNull(startMillis, endMillis).all { Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)).year in 1..9999 })
        }
    }
    fun start() = startMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)) }
    fun end() = endMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)) }
    fun date(): LocalDate = day?.let(LocalDate::parse) ?: requireNotNull(start()).toLocalDate()
}

@Entity(tableName = "activity_outbox", foreignKeys = [ForeignKey(entity = ActivityRow::class,
    parentColumns = ["id"], childColumns = ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId"), Index(value = ["operationId"], unique = true)])
internal data class ActivityOperation(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val operationId: String, val activityId: String, val payload: String,
)

@Entity(tableName = "activity_cursors", foreignKeys = [ForeignKey(entity = LocalCollection::class,
    parentColumns = ["id"], childColumns = ["calendarId"], onDelete = ForeignKey.CASCADE)])
internal data class ActivityCursor(@PrimaryKey val calendarId: String, val position: Long)

@Entity(tableName = "activity_conflicts", foreignKeys = [ForeignKey(entity = ActivityRow::class,
    parentColumns = ["id"], childColumns = ["activityId"], onDelete = ForeignKey.CASCADE)])
internal data class ActivityConflictRow(@PrimaryKey val activityId: String, val revision: Long, val snapshot: String)

@Dao
internal interface ActivityDao {
    @Query("SELECT position FROM activity_cursors WHERE calendarId=:id") suspend fun position(id: String): Long?
    @Upsert suspend fun advance(row: ActivityCursor)
    @Query("SELECT * FROM activity_conflicts") suspend fun conflicts(): List<ActivityConflictRow>
    @Query("SELECT * FROM activity_conflicts WHERE activityId=:id") suspend fun conflict(id: String): ActivityConflictRow?
    @Upsert suspend fun review(row: ActivityConflictRow)
    @Query("DELETE FROM activity_conflicts WHERE activityId=:id") suspend fun reviewed(id: String)
    @Query("SELECT * FROM activity_outbox WHERE activityId NOT IN (SELECT activityId FROM activity_conflicts) ORDER BY sequence LIMIT 1")
    suspend fun head(): ActivityOperation?
    @Query("DELETE FROM activity_outbox WHERE operationId=:id") suspend fun remove(id: String): Int
    @Query("UPDATE activity_outbox SET payload=:payload WHERE operationId=:id") suspend fun rebase(id: String, payload: String): Int
    @Query("SELECT (SELECT count(*) FROM activities) + (SELECT count(*) FROM activity_outbox) + (SELECT count(*) FROM activity_conflicts) + (SELECT count(*) FROM local_reminders)")
    fun changes(): kotlinx.coroutines.flow.Flow<Int>
    @Query("SELECT * FROM activities WHERE calendarId = :calendar AND deletedAt IS NULL")
    suspend fun list(calendar: String): List<ActivityRow>
    @Query("SELECT * FROM activities WHERE id = :id") suspend fun find(id: String): ActivityRow?
    @Upsert suspend fun put(row: ActivityRow)
    @Insert suspend fun enqueue(row: ActivityOperation)
    @Query("SELECT * FROM activity_outbox WHERE operationId = :id") suspend fun operation(id: String): ActivityOperation?
    @Query("SELECT * FROM activity_outbox ORDER BY sequence") suspend fun pending(): List<ActivityOperation>
    @Query("SELECT count(*) FROM activity_outbox") suspend fun pendingCount(): Int
}

internal suspend fun TrackerDatabase.writeActivity(owner: String, event: ActivityRow, operation: String, delete: Boolean) =
    withTransaction {
        require(UUID.fromString(operation).toString() == operation)
        val calendar = checkNotNull(records().collection(event.calendarId))
        require(calendar.kind == "calendar" && calendar.ownerId == owner)
        val dao = activities()
        val old = dao.find(event.id)
        val payload = buildJsonObject {
            put("version", 1)
            put("action", if (delete) "delete_activity" else "upsert_activity")
            put("calendar_id", event.calendarId)
            put("id", event.id)
            put("expected_revision", old?.serverRevision)
            put("local_base", event.localRevision)
            if (!delete) {
                put("title", event.title)
                put("activity_date", event.day)
                put("starts_at", event.startMillis?.let { Instant.ofEpochMilli(it).toString() })
                put("ends_at", event.endMillis?.let { Instant.ofEpochMilli(it).toString() })
                put("timezone", event.zone)
                put("location", event.location)
                put("notes", event.notes)
                put("status", event.status.name)
            }
        }.toString()
        val previous = dao.operation(operation)
        if (previous != null) {
            check(previous.payload == payload)
            return@withTransaction
        }
        check(dao.conflict(event.id) == null)
        check(event.deletedAt == null && old?.deletedAt == null && (!delete || old != null))
        check(old == null || old.calendarId == event.calendarId)
        check((old?.localRevision ?: 0L) == event.localRevision && (old != null || event.serverRevision == null))
        val next = if (delete) checkNotNull(old).copy(deletedAt = System.currentTimeMillis()) else event
        dao.put(next.copy(serverRevision = old?.serverRevision, localRevision = Math.addExact(event.localRevision, 1L)))
        dao.enqueue(ActivityOperation(operationId = operation, activityId = event.id, payload = payload))
    }
