package com.mytracker.app.feature.shared

import com.mytracker.app.core.database.*
import com.mytracker.app.core.sync.UploadPhase
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class SharedOfflineTest {
    private fun id() = UUID.randomUUID().toString()
    private val app get() = RuntimeEnvironment.getApplication()
    private val fixture = SharedFixture()
    private val book = CollectionRef(fixture.book, "Book", true, Role.EDITOR)
    private val original = fixture.entry().getValue("expense").jsonObject
    private val history = mutableListOf(original)
    private val receipts = mutableMapOf<String,JsonObject>()
    private var lost = false
    private var calls = 0
    private var reject = false
    private val rpc: SharedRpc = { user, name, body ->
        when (name) {
            "shared_collections" -> fixture.rpc(fixture.account,name,body)
            "pull_activities" -> JsonArray(emptyList())
            "pull_expenses" -> buildJsonArray {
                val offset = body.getValue("p_after").jsonPrimitive.int
                history.forEachIndexed { i, row ->
                    if (i >= offset) add(buildJsonObject { put("cursor",i+1); put("expense",row) })
                }
            }
            "apply_expense" -> {
                calls++
                val op = body.getValue("p_operation").jsonPrimitive.content
                val change = body.getValue("p_change").jsonObject
                val latest = history.last().getValue("revision")
                val receipt = receipts.getOrPut(op) {
                    buildJsonObject {
                        put("operation_id",op)
                        put("id",change.getValue("id"))
                        when {
                            reject -> put("status","invalid")
                            latest != change["expected_revision"] -> put("status","conflict")
                            else -> {
                                put("status","applied")
                                history.add(JsonObject(change + mapOf("revision" to JsonPrimitive(latest.jsonPrimitive.long+1),
                                    "created_by" to JsonPrimitive(fixture.other), "edited_by" to JsonPrimitive(user),
                                    "deleted_at" to JsonNull)))
                            }
                        }
                    }
                }
                if (lost) { lost=false; throw IOException("Lost response") }
                receipt
            }
            else -> error(name)
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val a = AccountStorage(app,scope)
    private val b = AccountStorage(app,scope)
    private suspend fun sync(local: AccountStorage.AccountRepository, user: String) =
        syncShared(user,local,SharedRepository(user,rpc))
    private suspend fun prepare(store: AccountStorage, user: String): AccountStorage.AccountRepository {
        fixture.role = "editor"
        store.switchAccount(user)
        val local = store.repository(user)
        assertEquals(UploadPhase.FINISHED,sync(local,user))
        return local
    }
    private suspend fun change(local: AccountStorage.AccountRepository, note: String) {
        val body = JsonObject(original + mapOf("expected_revision" to JsonPrimitive(3),
            "action" to JsonPrimitive("upsert_expense"), "note" to JsonPrimitive(note)))
        local.shared { stage(book,id(),body,personalChanges(body,original)) }
    }
    @org.junit.After fun close() = runBlocking { a.close(); b.close(); scope.cancel() }

    @Test fun activeDraftSurvivesRevocationWithoutOriginalData() = runBlocking {
        val local = prepare(a,fixture.account)
        val controller = SharedController(scope,rpc)
        controller.bind(fixture.account,local)
        controller.open(book.id)
        withTimeout(10000) { controller.state.first { it.ready && !it.busy } }
        controller.edit(controller.state.value.records.single())
        val draft = (controller.state.value.draft as Draft.Purchase).value
        controller.update(Draft.Purchase(draft.copy(note="New private note")))
        fixture.revoked = true
        sync(local,fixture.account)
        val cleared = withTimeout(10000) { controller.state.first { it.recovered.isNotEmpty() } }
        assertNull(cleared.selected)
        assertNull(cleared.draft)
        assertEquals("note · New private note",cleared.recovered.single().changes)
        controller.bind(null)
        assertTrue(controller.state.value.recovered.isEmpty())
    }

    @Test fun offlineConflictAndExplicitReapply() = runBlocking {
        val left = prepare(a,fixture.account)
        val right = prepare(b,fixture.other)
        change(left,"First")
        change(right,"Second")
        assertTrue(left.expenses().isEmpty())
        assertEquals(UploadPhase.FINISHED,sync(left,fixture.account))
        assertEquals(UploadPhase.CONFLICT,sync(right,fixture.other))
        val pair = right.shared { snapshot(fixture.other,book.id) }.conflicts.single()
        assertEquals("First",pair.server?.expense?.note)
        assertEquals("Second",pair.phone?.expense?.note)
        right.shared { resolve(pair,true) }
        assertEquals(UploadPhase.FINISHED,sync(right,fixture.other))
        assertEquals("Second",history.last()["note"]?.jsonPrimitive?.content)
        assertEquals(3,history.size)
    }

    @Test fun removalPurgesCopiesAndKeepsOnlyPrivateDelta() = runBlocking {
        val local = prepare(a,fixture.account)
        change(local,"Private edit")
        fixture.revoked = true
        assertEquals(UploadPhase.FINISHED,sync(local,fixture.account))
        assertEquals(0,calls)
        local.shared {
            assertNull(space(book.id))
            assertTrue(copies(book.id).isEmpty())
            assertTrue(edits(book.id).isEmpty())
            assertEquals("note · Private edit",recovered().single().changes)
        }
        assertEquals(1,a.prepareLogout(fixture.account,false))
        assertEquals(0,a.prepareLogout(fixture.account,true))
        a.switchAccount(fixture.account)
        assertEquals(0,a.repository(fixture.account).shared { unsynced() })
    }

    @Test fun downgradedRoleAndRejectedEdit() = runBlocking {
        val local = prepare(a,fixture.account)
        change(local,"Phone")
        fixture.role="viewer"
        sync(local,fixture.account)
        assertEquals(0,calls)
        assertEquals(Role.VIEWER,local.shared { space(book.id)?.ref()?.role })
        assertEquals(1,local.shared { recovered().size })
        fixture.role="editor"
        sync(local,fixture.account)
        change(local,"Try again")
        reject=true
        sync(local,fixture.account)
        assertEquals(2,local.shared { recovered().size })
        assertTrue(local.shared { edits(book.id).isEmpty() })
    }

    @Test fun restartAndReplayAfterLostReply() = runBlocking {
        var local = prepare(a,fixture.account)
        change(local,"Offline")
        lost=true
        assertEquals(UploadPhase.RETRYING,sync(local,fixture.account))
        a.close()
        a.switchAccount(fixture.account)
        local=a.repository(fixture.account)
        assertEquals("Offline",local.shared { snapshot(fixture.account,book.id) }.records.single().expense?.note)
        assertEquals(UploadPhase.FINISHED,sync(local,fixture.account))
        assertEquals(1,receipts.size)
        assertEquals(2,history.size)
        assertEquals(0,local.shared { unsynced() })
    }

    @Test fun calendarOfflineCreateEditAndUndoBeforeSending() = runBlocking {
        val local = prepare(a,fixture.account)
        val calendar = local.shared { requireNotNull(space(fixture.calendar)).ref() }
        val event = id()
        val payload = buildJsonObject {
            put("id",event); put("calendar_id",calendar.id); put("title","Meeting")
            put("location",""); put("notes",""); put("activity_date","2026-12-13")
            put("timezone",JsonNull); put("starts_at",JsonNull); put("ends_at",JsonNull)
            put("expected_revision",JsonNull); put("status","SCHEDULED"); put("action","upsert_activity")
        }
        local.shared {
            stage(calendar,id(),payload,"Meeting")
            stage(calendar,id(),JsonObject(payload+("title" to JsonPrimitive("Party"))),"Party")
            assertEquals("Party",snapshot(fixture.account,calendar.id).records.single().event?.title)
            assertEquals(1,unsynced())
            stage(calendar,id(),JsonObject(payload+("action" to JsonPrimitive("delete_activity"))),"Delete")
            assertEquals(0,unsynced())
            assertTrue(snapshot(fixture.account,calendar.id).records.isEmpty())
        }
    }
}
