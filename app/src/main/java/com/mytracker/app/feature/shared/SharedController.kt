package com.mytracker.app.feature.shared

import com.mytracker.app.core.database.*
import com.mytracker.app.core.expense.*
import com.mytracker.app.feature.calendar.EventDraft
import com.mytracker.app.feature.expenses.*
import io.github.jan.supabase.exceptions.RestException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

internal enum class Role { OWNER, EDITOR, VIEWER;
    val label get() = name.lowercase().replaceFirstChar(Char::uppercase)
    val canEdit get() = this != VIEWER
}
internal data class CollectionRef(val id: String, val name: String, val book: Boolean, val role: Role)
internal data class Member(val id: String, val name: String, val role: Role)
internal data class Invitation(val id: String, val expires: String, val role: Role)
internal data class Record(
    val id: String, val revision: Long, val creator: String, val editor: String,
    val expense: Expense? = null, val event: ActivityRow? = null,
) {
    val date get() = expense?.date ?: requireNotNull(event).date()
    val title get() = expense?.items?.joinToString { it.name } ?: requireNotNull(event).title
}
internal sealed interface Draft {
    data class Purchase(val value: ExpenseDraft) : Draft
    data class Activity(val value: EventDraft) : Draft
}
internal data class SharedState(
    val account: String? = null, val collections: List<CollectionRef> = emptyList(),
    val selected: CollectionRef? = null, val records: List<Record> = emptyList(),
    val members: List<Member> = emptyList(), val invitations: List<Invitation> = emptyList(),
    val busy: Boolean = false, val error: String? = null, val token: String? = null,
    val draft: Draft? = null, val managing: Boolean = false, val ready: Boolean = false,
) {
    fun person(id: String): String = if (id == account) "You" else
        members.find { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: "Member " + id.take(8)
}
private fun JsonObject.text(key: String) = requireNotNull(getValue(key).jsonPrimitive.contentOrNull)
private fun JsonObject.role() = Role.valueOf(text("role").uppercase())
private fun id() = UUID.randomUUID().toString()
private fun args(vararg pairs: Pair<String, String>) = buildJsonObject { pairs.forEach { put(it.first, it.second) } }
private class Feedback(val label: String) : Exception()
internal typealias SharedRpc = suspend (String, String, JsonObject) -> JsonElement

/** Only the selected shared collection is read. Its history never enters personal Room or the outbox. */
internal class SharedRepository(private val account: String, private val rpc: SharedRpc) {
    suspend fun request(name: String, body: JsonObject = args()) = rpc(account, name, body)

    suspend fun catalog() = request("shared_collections").jsonArray.map { element ->
        val c = element.jsonObject
        require(c.text("kind") in setOf("expense_book", "calendar"))
        CollectionRef(c.text("id"), c.text("name"), c.text("kind") == "expense_book", c.role())
    }

    suspend fun records(c: CollectionRef): List<Record> {
        val result = mutableMapOf<String, Record>()
        var cursor = 0L
        do {
            val page = request(if (c.book) "pull_expenses" else "pull_activities", buildJsonObject {
                put(if (c.book) "p_book" else "p_calendar", c.id)
                put("p_after", cursor)
                put("p_limit", 100)
            }).jsonArray
            for (item in page) {
                val row = item.jsonObject
                cursor++
                check(row.text("cursor").toLong() == cursor)
                val raw = row.getValue(if (c.book) "expense" else "activity").jsonObject
                check(raw.text(if (c.book) "book_id" else "calendar_id") == c.id)
                val key = raw.text("id")
                if (raw.getValue("deleted_at") != JsonNull) result.remove(key)
                else result[key] = Record(key, raw.text("revision").toLong(), raw.text("created_by"),
                    raw.text("edited_by"), if (c.book) raw.decode(c.id).expense else null,
                    if (!c.book) raw.readEvent(c.id) else null)
            }
        } while (page.size == 100)
        return if (c.book) result.values.sortedByDescending { it.date }
            else result.values.sortedWith(compareBy({ it.date }, { it.event?.startMillis }))
    }

    suspend fun load(selectedId: String?, managing: Boolean): SharedState {
        val all = catalog()
        val c = all.find { it.id == selectedId }
        val base = SharedState(account, all, c, ready = true)
        if (c == null) return base.copy(error = selectedId?.let { "You no longer have access to this collection." })
        if (!managing || c.role != Role.OWNER) return base.copy(records = records(c))
        val body = args("p_collection" to c.id)
        val members = request("list_members", body).jsonArray.map { item ->
            val m = item.jsonObject
            Member(m.text("user_id"), m.text("display_name"), m.role())
        }
        val invitations = request("list_invitations", body).jsonArray.map { item ->
            val i = item.jsonObject
            Invitation(i.text("id"), i.text("expires_at"), i.role())
        }
        return base.copy(members = members, invitations = invitations, managing = true)
    }

    suspend fun mutate(c: CollectionRef, op: String, payload: JsonObject) {
        check(c.role.canEdit && payload.text(if (c.book) "book_id" else "calendar_id") == c.id)
        val result = request(if (c.book) "apply_expense" else "apply_activity", buildJsonObject {
            put("p_operation", op)
            put("p_change", payload)
        }).jsonObject
        when (result.text("status")) {
            "applied" -> check(result.text("operation_id") == op && result.text("id") == payload.text("id"))
            "conflict" -> throw Feedback("Someone changed this record. Close the draft and refresh before editing again.")
            else -> throw Feedback("Check the details and try again.")
        }
    }
}

private fun ExpenseDraft.payload(): JsonObject {
    val expense = domain()
    val baseRevision = version
    return buildJsonObject {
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
    }
}

private fun EventDraft.payload(): JsonObject {
    val event = record()
    return buildJsonObject {
        put("version", 1)
        put("action", "upsert_activity")
        put("calendar_id", event.calendarId)
        put("id", event.id)
        put("expected_revision", event.serverRevision)
        put("title", event.title)
        put("activity_date", event.day)
        put("starts_at", event.startMillis?.let { Instant.ofEpochMilli(it).toString() })
        put("ends_at", event.endMillis?.let { Instant.ofEpochMilli(it).toString() })
        put("timezone", event.zone)
        put("location", event.location)
        put("notes", event.notes)
        put("status", event.status.name)
    }
}

/** Bound by AuthViewModel. Cancel outstanding requests and clear drafts and codes on account changes. */
class SharedController internal constructor(private val scope: CoroutineScope, private val rpc: SharedRpc) {
    private val current = MutableStateFlow(SharedState())
    internal val state = current.asStateFlow()
    private var task: Job? = null

    internal fun bind(account: String?) {
        task?.cancel()
        current.value = SharedState(account)
    }

    private fun run(block: suspend SharedRepository.(SharedState) -> SharedState) {
        val before = current.value
        val account = before.account ?: return
        if (before.busy) return
        current.value = before.copy(busy = true, error = null)
        task = scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { block(SharedRepository(account, rpc), before) }
                ensureActive()
                current.value = next
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                ensureActive()
                val denied = e is RestException && e.statusCode in listOf(401, 403)
                current.value = when {
                    denied -> SharedState(account, error = "Access changed. Refresh your shared collections.")
                    e is Feedback -> before.copy(error = e.label)
                    e is RestException && e.statusCode == 400 ->
                        before.copy(error = "This code or change is unavailable. Check the details and refresh.")
                    else -> before.copy(error = "Couldn’t connect. Check your connection and refresh.")
                }
            }
        }
    }

    internal fun open(target: String? = null, manage: Boolean = false) = run { load(target, manage) }
    internal fun refresh() {
        val s = state.value
        if (s.draft == null && s.token == null) open(s.selected?.id, s.managing)
    }

    internal fun create(name: String, book: Boolean, key: String) = run {
        val result = request("create_shared_collection", args("p_id" to key, "p_name" to name.trim(),
            "p_kind" to if (book) "expense_book" else "calendar"))
        load(result.jsonPrimitive.content, false)
    }
    internal fun join(code: String) = run {
        val result = request("accept_invitation", args("p_token" to code.trim())).jsonObject
        load(result.text("collection_id"), false)
    }
    internal fun invite(role: Role) = run { s ->
        val c = requireNotNull(s.selected)
        check(c.role == Role.OWNER && role != Role.OWNER && s.managing)
        val response = request("create_invitation", args("p_collection" to c.id,
            "p_role" to role.name.lowercase())).jsonObject
        s.copy(error = null, token = response.text("token"), invitations = s.invitations +
            Invitation(response.text("id"), response.text("expires_at"), role))
    }
    internal fun hideToken() { current.update { it.copy(token = null) } }

    internal fun change(member: Member, role: Role?) = run { s ->
        val c = requireNotNull(s.selected)
        check(c.role == Role.OWNER && member.role != Role.OWNER && role != Role.OWNER)
        request(if (role == null) "remove_member" else "set_member_role", buildJsonObject {
            put("p_collection", c.id)
            put("p_user", member.id)
            if (role != null) put("p_role", role.name.lowercase())
        })
        load(c.id, true)
    }

    internal fun revoke(invitation: Invitation) = run { s ->
        val c = requireNotNull(s.selected)
        check(c.role == Role.OWNER)
        request("revoke_invitation", args("p_collection" to c.id, "p_invitation" to invitation.id))
        load(c.id, true)
    }

    internal fun edit(record: Record? = null) {
        val s = state.value
        val c = s.selected ?: return
        if (s.busy || !c.role.canEdit || (record != null && record !in s.records)) return
        val draft = if (c.book) Draft.Purchase(record?.expense?.let { e ->
            ExpenseDraft(id = e.id.value, bookId = c.id, date = e.date, note = e.note, payment = e.paymentMethod,
                editing = true, version = record.revision, items = e.items.map {
                    ItemInput(it.id.value, it.name, it.unitPrice.decimalText(), it.quantity.toString(), it.category)
                })
        } ?: ExpenseDraft(bookId = c.id)) else Draft.Activity(EventDraft(c.id, record?.event))
        update(draft)
    }
    internal fun update(draft: Draft?) {
        if (!state.value.busy) current.update { it.copy(draft = draft, error = null) }
    }

    internal fun save() = run { s ->
        val c = requireNotNull(s.selected)
        val (operation, payload) = try {
            when (val draft = requireNotNull(s.draft)) {
                is Draft.Purchase -> draft.value.operationId to draft.value.payload()
                is Draft.Activity -> draft.value.operation to draft.value.payload()
            }
        } catch (e: IllegalArgumentException) {
            throw Feedback(e.message ?: "Check the fields.")
        }
        mutate(c, operation, payload)
        load(c.id, false)
    }

    internal fun delete(record: Record) = run { s ->
        val c = requireNotNull(s.selected)
        check(record in s.records)
        mutate(c, id(), buildJsonObject {
            put("version", 1)
            put("action", if (c.book) "delete_expense" else "delete_activity")
            put(if (c.book) "book_id" else "calendar_id", c.id)
            put("id", record.id)
            put("expected_revision", record.revision)
        })
        load(c.id, false)
    }
}
