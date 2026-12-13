package com.mytracker.app.feature.shared

import com.mytracker.app.feature.expenses.ItemInput
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

internal class SharedFixture {
    val account = UUID.randomUUID().toString()
    val book = UUID.randomUUID().toString()
    val calendar = UUID.randomUUID().toString()
    val expense = UUID.randomUUID().toString()
    val item = UUID.randomUUID().toString()
    val other = UUID.randomUUID().toString()
    var role = "viewer"
    var revoked = false
    var lastWrite: JsonObject? = null
    var conflict = false

    fun entry(cursor: Int = 1, deleted: Boolean = false, collection: String = book) = buildJsonObject {
        put("cursor", cursor)
        put("expense", buildJsonObject {
            put("id", expense)
            put("book_id", collection)
            put("revision", cursor * 3)
            put("created_by", other)
            put("edited_by", account)
            put("currency", "PHP")
            put("payment_method", "CASH")
            put("note", "")
            put("date", "2026-12-13")
            put("deleted_at", if (deleted) "2026-12-13T01:23:00Z" else null)
            put("items", buildJsonArray { add(buildJsonObject {
                put("name", "Lunch")
                put("id", item)
                put("quantity", 2)
                put("unit_price_centavos", 15550)
                put("category_id", JsonNull)
            }) })
        })
    }

    val rpc: SharedRpc = { user, name, args ->
        check(user == account)
        when (name) {
            "shared_collections" -> buildJsonArray {
                if (!revoked) add(buildJsonObject {
                    put("id", book); put("kind", "expense_book"); put("role", role); put("name", "Weekend trip")
                })
                add(buildJsonObject {
                    put("id", calendar); put("kind", "calendar"); put("role", role); put("name", "Family calendar")
                })
            }
            "pull_expenses" -> JsonArray(listOf(entry()))
            "pull_activities", "list_invitations" -> JsonArray(emptyList())
            "list_members" -> buildJsonArray {
                add(buildJsonObject { put("user_id", other); put("role", "editor"); put("display_name", "Sam") })
            }
            "transfer_collection" -> {
                check(args.getValue("p_editor").jsonPrimitive.content == other)
                check(args.getValue("p_collection").jsonPrimitive.content == book)
                role = "editor"
                JsonNull
            }
            "apply_expense", "apply_activity" -> {
                val change = args.getValue("p_change").jsonObject
                lastWrite = change
                buildJsonObject {
                    put("operation_id", args.getValue("p_operation"))
                    put("id", change.getValue("id"))
                    put("status", if (conflict) "conflict" else "applied")
                }
            }
            "create_invitation" -> buildJsonObject {
                put("id", item); put("role", args.getValue("p_role"))
                put("token", "a".repeat(64)); put("expires_at", "2026-12-20T09:00:00Z")
            }
            "accept_invitation" -> buildJsonObject { put("collection_id", book) }
            else -> error("Unexpected request " + name)
        }
    }
}
class SharedControllerTest {
    private val data = SharedFixture()
    private suspend fun SharedController.done() = withTimeout(5000) { state.first { !it.busy } }

    @Test fun viewerCannotEditAndRevocationClearsRecords() = runBlocking {
        val controller = SharedController(this, data.rpc)
        controller.bind(data.account)
        controller.join("a".repeat(64))
        val s = controller.done()
        val row = s.records.single()
        assertEquals(31100L, row.expense?.total?.centavos)
        assertEquals("You", s.person(row.editor))
        assertNotEquals("You", s.person(row.creator))
        controller.edit(row)
        assertNull(controller.state.value.draft)
        assertNull(data.lastWrite)
        data.revoked = true
        controller.refresh()
        val empty = controller.done()
        assertNull(empty.selected)
        assertTrue(empty.records.isEmpty())
        assertNotNull(empty.error)
    }

    @Test fun editPreservesRevisionAndStaleDraft() = runBlocking {
        data.role = "editor"
        val controller = SharedController(this, data.rpc)
        controller.bind(data.account)
        controller.open(data.book)
        controller.edit(controller.done().records.single())
        val draft = (controller.state.value.draft as Draft.Purchase).value
        controller.update(Draft.Purchase(draft.copy(items = listOf(ItemInput(name = "Fare", price = "45.30")))))
        data.conflict = true
        controller.save()
        val stale = controller.done()
        assertNotNull(stale.draft)
        assertTrue(stale.error.orEmpty().contains("changed"))
        val body = requireNotNull(data.lastWrite)
        assertEquals(3L, body.getValue("expected_revision").jsonPrimitive.long)
        assertEquals(4530L, body.getValue("items").jsonArray.single().jsonObject.getValue("unit_price_centavos").jsonPrimitive.long)
        assertEquals(data.book, body.getValue("book_id").jsonPrimitive.content)
    }

    @Test fun calendarEditorDoesNotUploadReminder() = runBlocking {
        data.role = "editor"
        val controller = SharedController(this, data.rpc)
        controller.bind(data.account)
        controller.open(data.calendar)
        controller.done()
        controller.edit()
        val draft = (controller.state.value.draft as Draft.Activity).value
        controller.update(Draft.Activity(draft.copy(title = "Party", allDay = true)))
        controller.save()
        assertNull(controller.done().error)
        val body = requireNotNull(data.lastWrite)
        assertEquals(data.calendar, body.getValue("calendar_id").jsonPrimitive.content)
        assertFalse("reminder" in body)
        assertEquals(JsonNull, body["expected_revision"])
    }

    @Test fun invitationDoesNotSurviveAccountSwitch() = runBlocking {
        data.role = "owner"
        val controller = SharedController(this, data.rpc)
        controller.bind(data.account)
        controller.open(data.book, true)
        controller.done()
        controller.invite(Role.EDITOR)
        assertEquals(64, controller.done().token?.length)
        controller.bind(data.other)
        assertEquals(SharedState(data.other), controller.state.value)
    }

    @Test fun historyPagesRemoveDeletedRecordsAndRejectCrossBookRows() = runBlocking {
        val c = CollectionRef(data.book, "Test", true, Role.VIEWER)
        val repo = SharedRepository(data.account, rpc = { _, _, body ->
            if (body.getValue("p_after").jsonPrimitive.long == 0L) JsonArray((1..100).map { data.entry(it) })
            else JsonArray(listOf(data.entry(101, deleted = true)))
        })
        assertTrue(repo.records(c).isEmpty())
        val invalid = SharedRepository(data.account, rpc = { _, _, _ -> JsonArray(listOf(data.entry(collection = data.other))) })
        assertTrue(runCatching { invalid.records(c) }.isFailure)
    }
}
