package com.mytracker.app.core.database

import com.mytracker.app.core.sync.*
import com.mytracker.app.feature.calendar.EventDraft
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ActivitySyncTest {
    private fun id() = UUID.randomUUID().toString()
    private val owner = id()
    private val cal = id()
    private val collection = LocalCollection(cal, owner, "calendar", "Mine", 1)
    private val row = EventDraft(cal, title = "Visit", hasEnd = true, zone = "Asia/Tokyo").record()
    private val feed = mutableListOf<JsonObject>()
    private val receipts = mutableMapOf<String,JsonObject>()
    private val reader = DownloadRemote { _, _, after, limit -> JsonArray(feed.drop(after.toInt()).take(limit)) }
    private val writer = UploadRemote { _, op, body ->
        receipts[op] ?: run {
            val last = feed.map { it.getValue("activity").jsonObject }.lastOrNull { it["id"] == body["id"] }
            if (body["expected_revision"] != (last?.get("revision") ?: JsonNull)) {
                buildJsonObject { put("status", "conflict") }
            } else {
                val revision = (last?.get("revision")?.jsonPrimitive?.long ?: 0) + 1
                val deleted = body["action"]?.jsonPrimitive?.content == "delete_activity"
                val event = buildJsonObject {
                    (if (deleted) checkNotNull(last) else body).forEach { (key, value) -> put(key, value) }
                    put("revision", revision)
                    put("deleted_at", if (deleted) "2026-12-01T01:00:00Z" else null)
                }
                feed.add(buildJsonObject { put("cursor", feed.size + 1); put("activity", event) })
                buildJsonObject {
                    put("status", "applied"); put("revision", revision); put("id", body.getValue("id"))
                    put("calendar_id", cal); put("operation_id", op)
                }.also { receipts[op] = it }
            }
        }
    }

    private fun scenario(test: suspend (AccountStorage) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(RuntimeEnvironment.getApplication(), scope)
        try {
            store.switchAccount(owner)
            store.repository(owner).cacheCollections(listOf(collection))
            test(store)
        } finally { store.close(); scope.cancel() }
    }
    private suspend fun sync(repo: AccountStorage.AccountRepository) =
        syncActivities(owner, repo, writer, reader, 0, { true }, pageSize = 2)

    @Test fun syncedReminders() = scenario { store ->
        val app = RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        val repo = store.repository(owner)
        val plan = EventDraft(cal, title = "Plan", date = java.time.LocalDate.of(2040, 1, 1), allDay = true)
        val spec = ReminderSpec(15)
        repo.saveWithReminder(plan.record(), id(), false, spec)
        val body = Json.parseToJsonElement(repo.activityHead()!!.payload).jsonObject
        sync(repo)
        suspend fun remote(rev: Int, date: String, status: String = "SCHEDULED", delete: Boolean = false) {
            val edit = JsonObject(body + mapOf("expected_revision" to JsonPrimitive(rev),
                "activity_date" to JsonPrimitive(date), "status" to JsonPrimitive(status),
                "action" to JsonPrimitive(if (delete) "delete_activity" else "upsert_activity")))
            assertEquals("applied", writer.apply(owner, id(), edit)["status"]?.jsonPrimitive?.content)
            sync(repo)
        }
        suspend fun preference() = repo.calendarSnapshot(cal).reminders[plan.id]
        remote(1, "2040-01-02")
        assertEquals(spec.trigger(plan.move(plan.date.plusDays(1)).record()), preference()?.due)
        assertEquals(1, manager.scheduledAlarms.size)
        val first = repo.calendarEvents(cal).single()
        repo.saveWithReminder(first.copy(title = "Local"), id(), false, spec)
        remote(2, "2040-01-03")
        assertEquals(Timing.PAUSED, preference()?.timing)
        assertTrue(manager.scheduledAlarms.isEmpty())
        assertTrue(repo.resolveActivity(repo.calendarSnapshot(cal).conflicts.single(), Resolution.CLOUD))
        assertEquals(1, manager.scheduledAlarms.size)
        remote(3, "2040-01-03", "CANCELED")
        assertNull(preference())
        assertTrue(manager.scheduledAlarms.isEmpty())
        remote(4, "2040-01-04")
        assertNull(preference())
        repo.saveWithReminder(repo.calendarEvents(cal).single(), id(), false, spec)
        assertEquals(1, manager.scheduledAlarms.size)
        remote(5, "2040-01-04", delete = true)
        assertNull(preference())
        assertTrue(manager.scheduledAlarms.isEmpty())
    }

    @Test fun lostAckAndReplay() = scenario { store ->
        val repo = store.repository(owner)
        repo.saveActivity(row, id())
        val selected = repo.calendarEvents(cal).single()
        val interrupted = UploadRemote { user, op, change ->
            writer.apply(user, op, change)
            throw java.io.IOException("lost receipt")
        }
        assertEquals(UploadPhase.RETRYING, syncActivities(owner, repo, interrupted, reader, 0, { true }))
        repo.saveActivity(selected.copy(status = EventStatus.CANCELED), id())
        assertEquals(UploadPhase.FINISHED, sync(repo))
        assertEquals(2, feed.size)
        assertTrue(repo.activityQueue().isEmpty())
        assertTrue(repo.pendingOperations().isEmpty())
        val saved = repo.calendarEvents(cal).single()
        assertEquals(2L, saved.serverRevision)
        store.prepareLogout(owner, false)
        store.switchAccount(owner)
        val fresh = store.repository(owner)
        fresh.cacheCollections(listOf(collection))
        assertEquals(UploadPhase.FINISHED, sync(fresh))
        assertEquals(saved, fresh.calendarEvents(cal).single())
        fresh.saveActivity(saved, id(), true)
        assertEquals(UploadPhase.FINISHED, sync(fresh))
        assertTrue(fresh.calendarEvents(cal).isEmpty())
        assertEquals(3L, fresh.activityPosition(cal))
    }

    @Test fun reviewAndDelete() = scenario { store ->
        val repo = store.repository(owner)
        repo.saveActivity(row, id())
        sync(repo)
        val base = repo.calendarEvents(cal).single()
        repo.saveActivity(base.copy(title = "Phone"), id())
        val body = Json.parseToJsonElement(repo.activityHead()!!.payload).jsonObject
        writer.apply(owner, id(), JsonObject(body + ("title" to JsonPrimitive("Remote"))))
        assertEquals(UploadPhase.CONFLICT, sync(repo))
        val pair = repo.calendarSnapshot(cal).conflicts.single()
        assertEquals("Phone", pair.phone.title)
        assertEquals("Remote", pair.cloud.title)
        repo.saveActivity(EventDraft(cal, title = "Other", allDay = true).record(), id())
        assertEquals(UploadPhase.CONFLICT, sync(repo))
        assertEquals(1, repo.activityQueue().size)
        assertTrue(repo.resolveActivity(pair, Resolution.PHONE))
        assertFalse(repo.resolveActivity(pair, Resolution.CLOUD))
        assertEquals(UploadPhase.FINISHED, sync(repo))
        val current = repo.calendarEvents(cal).single { it.id == row.id }
        assertEquals(3L, current.serverRevision)
        repo.saveActivity(current.copy(notes = "Edited"), id())
        writer.apply(owner, id(), JsonObject(body + mapOf("expected_revision" to JsonPrimitive(3),
            "action" to JsonPrimitive("delete_activity"))))
        assertEquals(UploadPhase.CONFLICT, sync(repo))
        store.close()
        store.switchAccount(owner)
        val resumed = store.repository(owner)
        val deletion = resumed.calendarSnapshot(cal).conflicts.single()
        assertNotNull(deletion.cloud.deletedAt)
        assertTrue(resumed.resolveActivity(deletion, Resolution.CLOUD))
        assertEquals(UploadPhase.FINISHED, sync(resumed))
        assertEquals("Other", resumed.calendarEvents(cal).single().title)
    }

    @Test fun twoReplicas() = scenario { store ->
        val left = store.repository(owner)
        val right = androidx.room.Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(), TrackerDatabase::class.java).build()
        try {
            val dao = right.activities()
            right.records().putCollection(collection)
            suspend fun pullRight() {
                val after = dao.position(cal) ?: 0L
                val page = reader.pull(owner, cal, after, 25)
                if (page.isNotEmpty()) right.applyActivities(owner, cal, after, page)
            }
            suspend fun sendRight() {
                val op = requireNotNull(dao.head())
                val receipt = writer.apply(owner, op.operationId, Json.parseToJsonElement(op.payload).jsonObject)
                right.ackActivity(owner, op, receipt)
                pullRight()
            }
            left.saveActivity(row, id())
            sync(left)
            pullRight()
            assertEquals(left.calendarEvents(cal), dao.list(cal))
            right.writeActivity(owner, dao.list(cal).single().copy(status = EventStatus.CANCELED), id(), false)
            sendRight()
            sync(left)
            assertEquals(EventStatus.CANCELED, left.calendarEvents(cal).single().status)
            left.saveActivity(left.calendarEvents(cal).single().copy(title = "First"), id())
            right.writeActivity(owner, dao.list(cal).single().copy(title = "Second"), id(), false)
            sendRight()
            assertEquals(UploadPhase.CONFLICT, sync(left))
            assertTrue(left.resolveActivity(left.calendarSnapshot(cal).conflicts.single(), Resolution.CLOUD))
            assertEquals(dao.list(cal).single().title, left.calendarEvents(cal).single().title)
            right.writeActivity(owner, dao.list(cal).single(), id(), true)
            sendRight()
            left.saveActivity(left.calendarEvents(cal).single().copy(title = "Offline"), id())
            assertEquals(UploadPhase.CONFLICT, sync(left))
            assertTrue(left.resolveActivity(left.calendarSnapshot(cal).conflicts.single(), Resolution.PHONE))
            sync(left)
            pullRight()
            val copy = dao.list(cal).single()
            assertNotEquals(row.id, copy.id)
            assertEquals("Offline", copy.title)
            assertEquals(copy, left.calendarEvents(cal).single())
            assertNotNull(dao.find(row.id)?.deletedAt)
        } finally {
            right.close()
        }
    }

    @Test fun rejectGapAndAccountLoss() = scenario { store ->
        val repo = store.repository(owner)
        repo.saveActivity(row, id())
        assertEquals(UploadPhase.AUTH, syncActivities(owner, repo, writer, reader, 0, { false }))
        assertTrue(feed.isEmpty())
        sync(repo)
        val gap = JsonObject(feed.first() + ("cursor" to JsonPrimitive(3)))
        assertTrue(runCatching { repo.applyActivities(cal, 1L, JsonArray(listOf(gap))) }.isFailure)
        assertEquals(1L, repo.activityPosition(cal))
        assertEquals(UploadPhase.RETRYING, workerResult(UploadPhase.CONFLICT, UploadPhase.RETRYING))
    }
}
