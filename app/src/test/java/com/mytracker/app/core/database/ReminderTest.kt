package com.mytracker.app.core.database

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import androidx.room.Room
import com.mytracker.app.core.notifications.*
import com.mytracker.app.feature.calendar.EventDraft
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderTest {
    private fun id() = UUID.randomUUID().toString()
    private val app = RuntimeEnvironment.getApplication()
    private val owner = id()
    private val cal = LocalCollection(id(), owner, "calendar", "Mine", 1)
    private val draft = EventDraft(cal.id, title = "Meeting", date = LocalDate.of(2040, 3, 1),
        time = LocalTime.of(0, 5), zone = "Asia/Tokyo")
    private val event = draft.record()
    private val target = ReminderTarget(AccountStorage.accountFileKey(owner), event.id)
    private val alarms = ActivityAlarms(app)
    private val manager = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    private fun allow() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @Test fun timeRules() {
        assertEquals(Instant.parse("2040-02-29T14:50:00Z").toEpochMilli(), ReminderSpec(15).trigger(event))
        val floating = draft.copy(allDay = true).record()
        assertEquals(Instant.parse("2040-02-29T00:30:00Z").toEpochMilli(),
            ReminderSpec(1440, LocalTime.of(8,30)).trigger(floating))
        assertThrows(IllegalArgumentException::class.java) { ReminderSpec(-1) }
        assertEquals(event.startMillis!! - 37L * 60_000, ReminderSpec(37).trigger(event))
    }

    @Test fun schedulingAndTap() {
        val due = event.startMillis!!
        shadowOf(notifications).setNotificationsEnabled(false)
        assertEquals(Timing.BLOCKED, alarms.schedule(target, due))
        assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
        allow()
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertEquals(Timing.APPROXIMATE, alarms.schedule(target, due))
        assertEquals(1, shadowOf(manager).scheduledAlarms.size)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertEquals(Timing.EXACT, alarms.schedule(target, due - 60_000))
        assertEquals(1, shadowOf(manager).scheduledAlarms.size)
        assertTrue(alarms.post(target, event))
        val notification = shadowOf(notifications).allNotifications.single()
        assertEquals(REMINDER_CHANNEL, notification.channelId)
        assertEquals(target, shadowOf(notification.contentIntent).savedIntent.reminderTarget())
        alarms.cancel(target)
        assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test fun localPreference() = runBlocking {
        allow()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(app, scope)
        try {
            store.switchAccount(owner)
            val repo = store.repository(owner)
            repo.cacheCollections(listOf(cal))
            assertTrue(repo.saveWithReminder(event, id(), false, null))
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            val saved = repo.calendarEvents(cal.id).single()
            assertFalse(repo.saveWithReminder(saved, id(), false, ReminderSpec(30)))
            val payload = repo.activityQueue().single().payload
            assertFalse(payload.contains("reminder"))
            assertEquals(1, shadowOf(manager).scheduledAlarms.size)
            store.close()
            store.switchAccount(owner)
            val after = store.repository(owner)
            assertEquals(ReminderSpec(30), after.calendarSnapshot(cal.id).reminders.getValue(saved.id).spec())
            after.saveWithReminder(saved.copy(status = EventStatus.CANCELED), id(), false, ReminderSpec(5))
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            assertTrue(after.calendarSnapshot(cal.id).reminders.isEmpty())
            after.saveWithReminder(event.copy(id = id()), id(), false, ReminderSpec(15))
            store.prepareLogout(owner, true)
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
        } finally { store.close(); scope.cancel() }
    }

    @Test fun coldDelivery() = runBlocking {
        allow()
        alarms.ensureChannel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(app, scope)
        val name = "tracker-${target.accountKey}.db"
        val due = System.currentTimeMillis() - 1_000
        val db = Room.databaseBuilder(app, TrackerDatabase::class.java, name).build()
        try {
            db.records().putCollection(cal)
            db.activities().put(event.copy(startMillis = due))
            db.reminders().put(ReminderRow(event.id, 0, 540, due, Timing.APPROXIMATE))
        } finally { db.close() }
        try {
            store.switchAccount(owner)
            store.close()
            store.deliverReminder(target, due)
            val alert = shadowOf(notifications).allNotifications.single()
            assertEquals(target, shadowOf(alert.contentIntent).savedIntent.reminderTarget())
            notifications.cancelAll()
            store.deliverReminder(target, due)
            assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        } finally { store.close(); scope.cancel() }
    }

    @Test fun restoreAndSwitch() = runBlocking {
        allow()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = AccountStorage(app, scope)
        try {
            store.switchAccount(owner)
            val local = store.repository(owner)
            local.cacheCollections(listOf(cal))
            local.saveWithReminder(event, id(), false, ReminderSpec(15))
            local.saveActivity(event.copy(id = id(), title = "No reminder"), id())
            store.close()
            alarms.cancel(target) // Simulate the OS losing all pending alarms.
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            store.restoreReminders()
            store.restoreReminders()
            assertEquals(1, shadowOf(manager).scheduledAlarms.size)
            assertTrue(alarms.awaiting(target))
            shadowOf(notifications).setNotificationsEnabled(false)
            store.restoreReminders()
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            store.switchAccount(owner)
            val current = store.repository(owner)
            suspend fun timing() = current.calendarSnapshot(cal.id).reminders.values.single().timing
            assertEquals(Timing.BLOCKED, timing())
            allow()
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            store.restoreReminders()
            assertEquals(Timing.APPROXIMATE, timing())
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            store.restoreReminders()
            assertEquals(Timing.EXACT, timing())
            assertEquals(1, shadowOf(manager).scheduledAlarms.size)
            store.close()
            store.switchAccount(id())
            store.restoreReminders()
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            store.switchAccount(owner)
            assertTrue(store.repository(owner).calendarSnapshot(cal.id).reminders.isEmpty())
        } finally { store.close(); scope.cancel() }
    }

    @Test fun noMissedReplay() = runBlocking {
        allow()
        val db = Room.inMemoryDatabaseBuilder(app, TrackerDatabase::class.java).build()
        try {
            val due = event.startMillis!!
            db.records().putCollection(cal)
            db.activities().put(event)
            db.reminders().put(ReminderRow(event.id, 0, 540, due, Timing.EXACT))
            db.reconcile(target.accountKey, alarms, now = due + 1)
            assertEquals(Timing.EXPIRED, db.reminders().get(event.id)?.timing)
            db.reconcile(target.accountKey, alarms, now = due - 1000)
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
            db.reminders().put(ReminderRow(event.id, 0, 540, due, Timing.EXACT, delivered = true))
            db.reconcile(target.accountKey, alarms, now = due - 1000)
            assertTrue(shadowOf(manager).scheduledAlarms.isEmpty())
        } finally { db.close() }
    }

    @Test fun verifiedOnce() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, TrackerDatabase::class.java).build()
        try {
            db.records().putCollection(cal)
            db.activities().put(event)
            val due = event.startMillis!!
            db.reminders().put(ReminderRow(event.id, 0, 540, due, Timing.EXACT))
            var posted = 0
            fun notify(row: ActivityRow): Boolean { posted++; return true }
            db.deliver(event.id, due, due - 1, ::notify)
            db.deliver(event.id, due - 1, due, ::notify)
            db.activities().put(event.copy(status = EventStatus.COMPLETED))
            db.deliver(event.id, due, due, ::notify)
            db.activities().put(event.copy(startMillis = due + 60_000))
            db.deliver(event.id, due, due, ::notify)
            assertEquals(0, posted)
            db.activities().put(event)
            db.deliver(event.id, due, due, ::notify)
            db.deliver(event.id, due, due, ::notify)
            assertEquals(1, posted)
        } finally { db.close() }
    }
}
