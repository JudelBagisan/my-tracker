package com.mytracker.app.feature.shared

import com.mytracker.app.core.database.*
import com.mytracker.app.core.sync.MAX_ATTEMPTS
import com.mytracker.app.core.sync.UploadPhase
import com.mytracker.app.feature.export.CsvShare
import io.github.jan.supabase.exceptions.RestException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal data class Divergence(val edit: SharedEdit, val phone: Record?, val server: Record?)
internal fun SharedSpace.ref() = CollectionRef(id, name, book, Role.valueOf(role))
private fun String.obj() = Json.parseToJsonElement(this).jsonObject
private fun JsonObject.field(name: String) = get(name)?.jsonPrimitive?.contentOrNull

private fun JsonObject.record(c: CollectionRef): Record {
    val expense = if (c.book) decode(c.id).expense else null
    val event = if (c.book) null else readEvent(c.id)
    return Record(requireNotNull(field("id")), getValue("revision").jsonPrimitive.long,
        requireNotNull(field("created_by")), requireNotNull(field("edited_by")), expense, event)
}

private fun SharedEdit.preview(c: CollectionRef, account: String, previous: Record?): Record? {
    val body = payload.obj()
    if (body.field("action")!!.startsWith("delete_")) return null
    val version = body.field("expected_revision")?.toLong()
    val snapshot = buildJsonObject {
        body.forEach { (k, v) -> put(k, v) }
        put("revision", version ?: 1L)
        put("created_by", previous?.creator ?: account)
        put("edited_by", account)
        put("deleted_at", JsonNull)
    }.record(c)
    return snapshot.copy(revision = version ?: 0, event = snapshot.event?.copy(serverRevision = version))
}

// Recovery keeps only locally entered fields. Never copy a downloaded record, membership or original values.
internal fun personalChanges(body: JsonObject, base: JsonObject?): String = buildList {
    fun fields(row: JsonObject, old: JsonObject?, prefix: String) {
        for ((key, value) in row) {
            if (key !in setOf("date","payment_method","note","title","activity_date","starts_at","ends_at",
                    "location","notes","price","timezone","status","name","quantity","unit_price_centavos","category_name")) continue
            if (value == old?.get(key) || (old == null && row.field(key).isNullOrBlank())) continue
            add(prefix + key.replace('_',' ') + " · " + (row.field(key)?.ifBlank { "(cleared)" } ?: "(cleared)"))
        }
    }
    fields(body, base, "")
    val oldItems = base?.get("items")?.jsonArray?.associate { it.jsonObject.field("id") to it.jsonObject }.orEmpty()
    val items = body["items"]?.jsonArray.orEmpty()
    items.forEachIndexed { i, value ->
        val row = value.jsonObject
        fields(row, oldItems[row.field("id")], "Item " + (i + 1) + " · ")
    }
    if (oldItems.keys.any { id -> items.none { it.jsonObject.field("id") == id } }) add("Removed item")
}.joinToString("\n").ifBlank { "No changed fields" }

private suspend fun SharedDao.rescue(edit: SharedEdit, reason: String) {
    recover(RecoveredEdit(edit.operation, reason, edit.personalChanges))
    dropEdit(edit.operation)
}

internal suspend fun SharedDao.acceptCatalog(all: List<CollectionRef>) {
    val fresh = all.associateBy { it.id }
    for (old in spaces()) {
        val c = fresh[old.id]
        if (c == null || !c.role.canEdit) {
            for (edit in edits(old.id)) rescue(edit, if (c == null) "Access removed" else "Now read only")
        }
        if (c == null) {
            removeSpace(old.id)
            CsvShare.invalidate(old.id)
        }
    }
    for (c in all) {
        val old = space(c.id)
        check(old == null || old.book == c.book)
        val next = SharedSpace(c.id, c.name, c.book, c.role.name, old?.cursor ?: -1)
        if (old != next) put(next)
    }
}

internal suspend fun SharedDao.snapshot(account: String, selected: String?): SharedState {
    val all = spaces().map { it.ref() }
    val c = all.find { it.id == selected }
    val recovered = recovered()
    val base = SharedState(account, all, c, ready = true, recovered = recovered,
        pendingCount = unsynced() - recovered.size)
    if (c == null) return base.copy(error = selected?.let { "Access to this collection was removed." })
    val rows = copies(c.id).associate { it.id to it.snapshot.obj().record(c) }.toMutableMap()
    val conflicts = mutableListOf<Divergence>()
    val pending = edits(c.id)
    for (edit in pending) {
        val server = rows[edit.id]
        val phone = edit.preview(c, account, server)
        if (edit.conflict) conflicts.add(Divergence(edit, phone, server))
        if (phone == null) rows.remove(edit.id) else rows[edit.id] = phone
    }
    val sorted = if (c.book) rows.values.sortedByDescending { it.date }
        else rows.values.sortedWith(compareBy({ it.date }, { it.event?.startMillis }))
    return base.copy(records = sorted, pending = pending, conflicts = conflicts,
        downloaded = requireNotNull(space(c.id)).cursor >= 0)
}

internal suspend fun SharedDao.stage(c: CollectionRef, op: String, body: JsonObject, changes: String) {
    val recordId = requireNotNull(body.field("id"))
    check(body.field(if (c.book) "book_id" else "calendar_id") == c.id)
    if (space(c.id)?.ref()?.role?.canEdit != true) {
        recover(RecoveredEdit(op, "Access changed", changes))
        return
    }
    val prior = edits(c.id).find { it.id == recordId }
    if (prior?.operation == op) { check(prior.payload == body.toString()); return }
    if (prior?.attempted == true || prior?.conflict == true) throw Feedback("Sync or review this record before editing it again.")
    if (prior != null) dropEdit(prior.operation)
    if (body.field("action")!!.startsWith("delete_") && body.field("expected_revision") == null) return
    val base = copyOf(c.id, recordId)?.snapshot?.obj()
    val stale = base?.field("revision") != body.field("expected_revision")
    put(SharedEdit(c.id, recordId, op, body.toString(), changes, conflict = stale))
}

internal suspend fun SharedDao.resolve(pair: Divergence, keepPhone: Boolean) {
    val edit = pair.edit
    if (operation(edit.operation) != edit) throw Feedback("This change was already reviewed.")
    val latest = copyOf(edit.space, edit.id)?.snapshot?.obj()?.field("revision")?.toLong()
    if (latest != pair.server?.revision) throw Feedback("The other version changed. Review it again.")
    dropEdit(edit.operation)
    if (!keepPhone) return
    val op = UUID.randomUUID().toString()
    if (latest == null) {
        rescue(edit, "Deleted on another device")
        return
    }
    val payload = JsonObject(edit.payload.obj() + ("expected_revision" to JsonPrimitive(latest)))
    put(edit.copy(operation = op, payload = payload.toString(), attempted = false, conflict = false))
}

/** A page and its cursor commit together. A failed download leaves the operation replayable. */
private suspend fun SharedDao.apply(c: CollectionRef, after: Long, page: JsonArray) {
    val stored = requireNotNull(space(c.id))
    check(stored.cursor.coerceAtLeast(0) == after)
    var cursor = after
    for (item in page) {
        val row = item.jsonObject
        check(row.getValue("cursor").jsonPrimitive.long == cursor + 1)
        cursor++
        val raw = row.getValue(if (c.book) "expense" else "activity").jsonObject
        check(raw.field(if (c.book) "book_id" else "calendar_id") == c.id)
        val id = requireNotNull(raw.field("id"))
        if (raw.getValue("deleted_at") != JsonNull) removeCopy(c.id, id)
        else {
            raw.record(c)
            put(SharedCopy(c.id, id, raw.toString()))
        }
    }
    if (cursor != stored.cursor) put(stored.copy(cursor = cursor))
}

/** Called by the account's serialized WorkManager pass. Room locks never span network requests. */
internal suspend fun syncShared(account: String, local: AccountStorage.AccountRepository, remote: SharedRepository,
    attempt: Int = 0): UploadPhase {
    fun retry() = if (attempt + 1 < MAX_ATTEMPTS) UploadPhase.RETRYING else UploadPhase.PAUSED
    return try {
        val all = remote.catalog()
        local.shared { acceptCatalog(all) }
        var remaining = 60 + all.size
        var conflict = false
        for (c in all) {
            try {
                val outstanding = local.shared { edits(c.id) }
                val acknowledged = mutableListOf<String>()
                val stale = mutableListOf<String>()
                for (row in outstanding) {
                    if (row.conflict) { conflict = true; continue }
                    if (remaining <= 1 || acknowledged.size >= 20) break
                    val op = local.shared {
                        val current = operation(row.operation) ?: return@shared null
                        if (!current.attempted) put(current.copy(attempted = true))
                        current
                    } ?: continue
                    --remaining
                    val result = remote.submit(c, op.operation, op.payload.obj())
                    when (result) {
                        "applied" -> acknowledged.add(op.operation)
                        "conflict" -> stale.add(op.operation)
                        "invalid" -> local.shared { operation(op.operation)?.let { rescue(it, "Change rejected") } }
                        else -> error("Unknown response")
                    }
                }
                do {
                    if (remaining-- <= 0) return UploadPhase.MORE
                    val after = local.shared { requireNotNull(space(c.id)).cursor.coerceAtLeast(0) }
                    val page = remote.page(c, after)
                    local.shared {
                        apply(c, after, page)
                        if (page.size < 100) {
                            acknowledged.forEach { dropEdit(it) }
                            for (id in stale) operation(id)?.let { put(it.copy(conflict = true)) }
                        }
                    }
                } while (page.size == 100)
                conflict = conflict || stale.isNotEmpty()
                if (local.shared { edits(c.id).any { !it.conflict } }) return UploadPhase.MORE
            } catch (e: RestException) {
                if (e.statusCode != 403) throw e
                local.shared {
                    for (edit in edits(c.id)) rescue(edit, "Access changed")
                    removeSpace(c.id)
                    CsvShare.invalidate(c.id)
                }
            }
        }
        if (conflict) UploadPhase.CONFLICT else UploadPhase.FINISHED
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (e: RestException) {
        if (e.statusCode == 401) UploadPhase.AUTH else retry()
    } catch (_: Exception) { retry() }
}
