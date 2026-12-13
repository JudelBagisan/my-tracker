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
    val pending: List<SharedEdit> = emptyList(), val conflicts: List<Divergence> = emptyList(),
    val recovered: List<RecoveredEdit> = emptyList(), val pendingCount: Int = 0, val downloaded: Boolean = true,
) {
    fun person(id: String): String = if (id == account) "You" else
        members.find { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: "Member " + id.take(8)
}
private fun JsonObject.text(key: String) = requireNotNull(getValue(key).jsonPrimitive.contentOrNull)
private fun JsonObject.role() = Role.valueOf(text("role").uppercase())
private fun id() = UUID.randomUUID().toString()
private fun args(vararg pairs: Pair<String, String>) = buildJsonObject { pairs.forEach { put(it.first, it.second) } }
internal class Feedback(val label: String) : Exception()
internal typealias SharedRpc = suspend (String, String, JsonObject) -> JsonElement

/** Membership commands require a live session. Local shared records stay out of personal totals. */
internal class SharedRepository(private val account: String, private val rpc: SharedRpc,
    val cache: AccountStorage.AccountRepository? = null, val enqueue: () -> Unit = {}) {
    suspend fun request(name: String, body: JsonObject = args()) = rpc(account, name, body)

    suspend fun catalog() = request("shared_collections").jsonArray.map { element ->
        val c = element.jsonObject
        require(c.text("kind") in setOf("expense_book", "calendar"))
        CollectionRef(c.text("id"), c.text("name"), c.text("kind") == "expense_book", c.role())
    }

    suspend fun page(c: CollectionRef, cursor: Long) =
        request(if (c.book) "pull_expenses" else "pull_activities", buildJsonObject {
            put(if (c.book) "p_book" else "p_calendar", c.id)
            put("p_after", cursor)
            put("p_limit", 100)
        }).jsonArray

    suspend fun records(c: CollectionRef): List<Record> {
        val result = mutableMapOf<String, Record>()
        var cursor = 0L
        do {
            val page = page(c, cursor)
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
        if (cache != null && !managing) {
            val result = cache.shared { snapshot(account, selectedId) }
            enqueue()
            return result
        }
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

    suspend fun joined(key: String): SharedState {
        if (cache != null) {
            val c = catalog().first { it.id == key }
            cache.shared { if (space(key) == null) put(SharedSpace(c.id, c.name, c.book, c.role.name)) }
        }
        return load(key, false)
    }

    suspend fun submit(c: CollectionRef, op: String, payload: JsonObject): String {
        check(c.role.canEdit && payload.text(if (c.book) "book_id" else "calendar_id") == c.id)
        val result = request(if (c.book) "apply_expense" else "apply_activity", buildJsonObject {
            put("p_operation", op)
            put("p_change", payload)
        }).jsonObject
        if (result.text("status") == "applied") {
            check(result.text("operation_id") == op && result.text("id") == payload.text("id"))
        }
        return result.text("status")
    }

    suspend fun mutate(c: CollectionRef, op: String, payload: JsonObject, changes: String) {
        if (cache != null) {
            cache.shared { stage(c, op, payload, changes) }
            return
        }
        when (submit(c, op, payload)) {
            "applied" -> Unit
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

private fun Draft.body() = when (this) {
    is Draft.Purchase -> value.payload()
    is Draft.Activity -> value.payload()
}

private fun Draft.recovery(original: JsonObject?): String {
    val body = try { body() } catch (_: IllegalArgumentException) {
        when (this) {
            is Draft.Activity -> buildJsonObject {
                put("title", value.title); put("location", value.location); put("notes", value.notes)
                put("activity_date", value.date.toString()); put("starts_at", value.time.toString())
                put("ends_at", value.endTime.toString()); put("timezone", value.zone); put("status", value.status.name)
            }
            is Draft.Purchase -> buildJsonObject {
                put("date", value.date.toString()); put("note", value.note); put("payment_method", value.payment.name)
                put("items", buildJsonArray { value.items.forEach { line -> add(buildJsonObject {
                    put("id", line.id); put("name", line.name); put("quantity", line.quantity)
                    put("price", line.price); put("category_name", line.category?.name)
                }) } })
            }
        }
    }
    return personalChanges(body, original)
}

/** Bound by AuthViewModel. Cancel outstanding requests and clear drafts and codes on account changes. */
class SharedController internal constructor(private val scope: CoroutineScope, private val rpc: SharedRpc) {
    private val current = MutableStateFlow(SharedState())
    internal val state = current.asStateFlow()
    private var task: Job? = null

    private var observer: Job? = null
    private var local: AccountStorage.AccountRepository? = null
    private var schedule: () -> Unit = {}
    private var baseline: JsonObject? = null

    internal var reportingZone = java.time.ZoneId.of("Asia/Manila")

    internal fun bind(account: String?, storage: AccountStorage.AccountRepository? = null, enqueue: () -> Unit = {}) {
        task?.cancel()
        observer?.cancel()
        baseline = null
        local = storage
        schedule = enqueue
        current.value = SharedState(account)
        if (account == null || storage == null) return
        observer = scope.launch {
            state.map { it.ready && !it.busy }.distinctUntilChanged().collectLatest { listen ->
                if (!listen) return@collectLatest
                storage.sharedChanges().onEach {
                        val before = current.value
                        val cached = storage.shared { snapshot(account, before.selected?.id) }
                        if (current.value.busy || current.value.selected?.id != before.selected?.id) return@onEach
                        val now = current.value
                        val lost = now.selected != null && cached.selected == null
                        val downgrade = now.selected?.role?.canEdit == true && cached.selected?.role?.canEdit == false
                        if (lost || downgrade) {
                            val draft = now.draft
                            if (draft != null) {
                                val note = draft.recovery(baseline)
                                storage.shared { recover(RecoveredEdit(id(), "Access changed", note)) }
                            }
                            baseline = null
                            current.value = cached.copy(error = "Access changed. Check private drafts in Shared.")
                        } else if (!now.managing) {
                            current.value = cached.copy(draft = now.draft, error = now.error)
                        }
                    }.catch {
                        if (currentCoroutineContext().isActive) current.value = SharedState(account,
                            error = "Couldn’t read shared data. Refresh to retry.")
                    }.collect()
            }
        }
    }

    internal fun review(pair: Divergence, keepPhone: Boolean) = run { s ->
        requireNotNull(cache).shared { resolve(pair, keepPhone) }
        load(s.selected?.id, false)
    }

    internal fun dismiss(note: RecoveredEdit) = run { s ->
        requireNotNull(cache).shared { dismiss(note.operation) }
        load(s.selected?.id, false)
    }

    private fun run(block: suspend SharedRepository.(SharedState) -> SharedState) {
        val before = current.value
        val account = before.account ?: return
        if (before.busy) return
        current.value = before.copy(busy = true, error = null)
        val repository = SharedRepository(account, rpc, local, schedule)
        task = scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { block(repository, before) }
                ensureActive()
                if (next.draft == null) baseline = null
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
        joined(result.jsonPrimitive.content)
    }
    internal fun join(code: String) = run {
        val result = request("accept_invitation", args("p_token" to code.trim())).jsonObject
        joined(result.text("collection_id"))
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

    internal fun transfer(member: Member) = run { s ->
        val c = requireNotNull(s.selected)
        check(s.managing && c.role == Role.OWNER && member.role == Role.EDITOR && member in s.members)
        request("transfer_collection", args("p_collection" to c.id, "p_editor" to member.id))
        cache?.shared { space(c.id)?.let { put(it.copy(role = Role.EDITOR.name)) } }
        load(c.id, false)
    }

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
                editing = true, version = record.revision.takeIf { it > 0 }, items = e.items.map {
                    ItemInput(it.id.value, it.name, it.unitPrice.decimalText(), it.quantity.toString(), it.category)
                })
        } ?: ExpenseDraft(bookId = c.id, date = java.time.LocalDate.now(reportingZone)))
        else Draft.Activity(EventDraft(c.id, record?.event, zone = record?.event?.zone ?: reportingZone.id))
        baseline = if (record == null) null else draft.body()
        update(draft)
    }
    internal fun update(draft: Draft?) {
        if (draft == null) baseline = null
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
        val changes = s.pending.find { it.id == payload.text("id") }?.personalChanges
        val delta = personalChanges(payload, baseline)
        mutate(c, operation, payload, if (changes == null) delta else changes + "\n" + delta)
        load(c.id, false)
    }

    internal fun delete(record: Record) = run { s ->
        val c = requireNotNull(s.selected)
        check(record in s.records)
        val payload = buildJsonObject {
            put("version", 1)
            put("action", if (c.book) "delete_expense" else "delete_activity")
            put(if (c.book) "book_id" else "calendar_id", c.id)
            put("id", record.id)
            put("expected_revision", record.revision.takeIf { it > 0 })
        }
        mutate(c, id(), payload, "Delete requested")
        load(c.id, false)
    }
}
