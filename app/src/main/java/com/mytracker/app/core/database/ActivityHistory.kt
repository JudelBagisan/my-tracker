package com.mytracker.app.core.database

import androidx.room.withTransaction
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.serialization.json.*

data class ActivityConflict(val phone: ActivityRow, val cloud: ActivityRow)
data class CalendarSnapshot(val events: List<ActivityRow>, val pending: Set<String> = emptySet(),
    val conflicts: List<ActivityConflict> = emptyList(), val reminders: Map<String, ReminderRow> = emptyMap())

private suspend fun TrackerDatabase.calendar(owner: String, id: String) {
    val row = checkNotNull(records().collection(id))
    require(row.ownerId == owner && row.kind == "calendar")
}

internal fun JsonObject.readEvent(calendar: String): ActivityRow {
    fun field(name: String) = getValue(name).jsonPrimitive
    fun text(name: String) = requireNotNull(field(name).contentOrNull)
    fun millis(name: String) = field(name).contentOrNull?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    require(text("calendar_id") == calendar)
    return ActivityRow(text("id"), calendar, text("title"), field("activity_date").contentOrNull,
        millis("starts_at"), millis("ends_at"), field("timezone").contentOrNull,
        text("location"), text("notes"), EventStatus.valueOf(text("status")),
        serverRevision = field("revision").long.also { require(it > 0) }, deletedAt = millis("deleted_at"))
}

internal suspend fun TrackerDatabase.calendarSnapshot(owner: String, id: String) = withTransaction {
    calendar(owner, id)
    val dao = activities()
    val pairs = dao.conflicts().mapNotNull { conflict ->
        val phone = checkNotNull(dao.find(conflict.activityId))
        if (phone.calendarId != id) return@mapNotNull null
        val cloud = Json.parseToJsonElement(conflict.snapshot).jsonObject.readEvent(id)
        check(cloud.id == phone.id && cloud.serverRevision == conflict.revision)
        ActivityConflict(phone, cloud)
    }
    CalendarSnapshot(dao.list(id), dao.pending().mapTo(hashSetOf()) { it.activityId }, pairs,
        reminders().all().associateBy { it.activityId })
}

private fun ActivityOperation.basedOn(revision: Long): String {
    val data = Json.parseToJsonElement(payload).jsonObject
    return JsonObject(data + ("expected_revision" to JsonPrimitive(revision))).toString()
}

internal suspend fun TrackerDatabase.ackActivity(owner: String, op: ActivityOperation, ack: JsonObject) = withTransaction {
    val dao = activities()
    val row = checkNotNull(dao.find(op.activityId))
    calendar(owner, row.calendarId)
    check(dao.head() == op)
    fun field(name: String) = ack.getValue(name).jsonPrimitive
    val revision = field("revision").long
    check(field("status").content == "applied" && field("operation_id").content == op.operationId &&
        field("calendar_id").content == row.calendarId && field("id").content == row.id &&
        revision == Math.addExact(row.serverRevision ?: 0L, 1L))
    // Acknowledging an older snapshot must never overwrite newer edits or a pending deletion.
    dao.put(row.copy(serverRevision = revision))
    check(dao.remove(op.operationId) == 1)
    dao.pending().firstOrNull { it.activityId == row.id }?.let { next ->
        check(dao.rebase(next.operationId, next.basedOn(revision)) == 1)
    }
    Unit
}

internal suspend fun TrackerDatabase.applyActivities(owner: String, id: String, after: Long, page: JsonArray) = withTransaction {
    calendar(owner, id)
    val dao = activities()
    check((dao.position(id) ?: 0L) == after)
    require(page.size in 1..100)
    val pending = dao.pending().mapTo(hashSetOf()) { it.activityId }
    var cursor = after
    for (entry in page) {
        cursor = Math.addExact(cursor, 1L)
        require(entry.jsonObject.getValue("cursor").jsonPrimitive.long == cursor)
        val raw = entry.jsonObject.getValue("activity").jsonObject
        val event = raw.readEvent(id)
        val revision = requireNotNull(event.serverRevision)
        val old = dao.find(event.id)
        require(old == null || old.calendarId == id)
        if (revision <= (old?.serverRevision ?: 0L)) continue
        if (event.id in pending) {
            if (revision > (dao.conflict(event.id)?.revision ?: 0L))
                dao.review(ActivityConflictRow(event.id, revision, raw.toString()))
        } else {
            dao.put(event.copy(localRevision = Math.addExact(old?.localRevision ?: 0L, 1L)))
        }
    }
    dao.advance(ActivityCursor(id, cursor))
    cursor
}

internal suspend fun TrackerDatabase.resolveActivity(owner: String, pair: ActivityConflict, choice: Resolution) = withTransaction {
    val dao = activities()
    val phone = pair.phone
    calendar(owner, phone.calendarId)
    val conflict = dao.conflict(phone.id) ?: return@withTransaction false
    val cloud = Json.parseToJsonElement(conflict.snapshot).jsonObject.readEvent(phone.calendarId)
    if (dao.find(phone.id) != phone || cloud != pair.cloud || cloud.id != phone.id) return@withTransaction false
    val operations = dao.pending().filter { it.activityId == phone.id }
    check(operations.isNotEmpty())
    operations.forEach { check(dao.remove(it.operationId) == 1) }
    dao.reviewed(phone.id)
    val version = Math.addExact(phone.localRevision, 1L)
    if (choice == Resolution.CLOUD || cloud.deletedAt != null) {
        dao.put(cloud.copy(localRevision = version))
        if (choice == Resolution.PHONE && phone.deletedAt == null) {
            val copy = phone.copy(id = UUID.randomUUID().toString(), localRevision = 0, serverRevision = null)
            writeActivity(owner, copy, UUID.randomUUID().toString(), false)
        }
    } else {
        dao.put(phone.copy(serverRevision = cloud.serverRevision, localRevision = version))
        dao.enqueue(ActivityOperation(operationId = UUID.randomUUID().toString(), activityId = phone.id,
            payload = operations.last().basedOn(conflict.revision)))
    }
    true
}
