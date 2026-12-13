package com.mytracker.app.core.database

import androidx.room.withTransaction
import com.mytracker.app.core.notifications.ActivityAlarms
import com.mytracker.app.core.notifications.ReminderTarget

/**
 * Caller holds AccountStorage's session mutex across both the Room and AlarmManager operations.
 * A full pass replaces future alarms after system changes. Sync only visits the affected IDs.
 * A synced event without a local preference never creates an alarm.
 */
internal suspend fun TrackerDatabase.reconcile(
    key: String, alarms: ActivityAlarms, changed: Set<String>? = null, now: Long = System.currentTimeMillis(),
) = withTransaction {
    val dao = reminders()
    val rows = changed?.mapNotNull { dao.get(it) } ?: dao.all()
    for (saved in rows) {
        val id = saved.activityId
        val target = ReminderTarget(key, id)
        val event = activities().find(id)
        if (event == null || event.deletedAt != null || event.status != EventStatus.SCHEDULED) {
            alarms.cancel(target)
            dao.remove(id)
            continue
        }
        if (activities().conflict(id) != null) {
            alarms.cancel(target)
            if (saved.timing != Timing.PAUSED) dao.put(saved.copy(timing = Timing.PAUSED))
            continue
        }
        val due = saved.spec().trigger(event)
        val moved = due != saved.due
        if (!moved && (saved.delivered || saved.timing == Timing.EXPIRED)) continue
        if (moved) alarms.cancel(target)
        val timing = when {
            due <= now -> {
                // An existing approximate alarm can still be waiting for Android to dispatch it.
                if (!moved && saved.timing == Timing.APPROXIMATE && alarms.awaiting(target) &&
                    (event.endMillis == null || now < event.endMillis)) continue
                alarms.cancel(target)
                Timing.EXPIRED
            }
            changed != null && !moved && saved.timing != Timing.PAUSED -> continue
            else -> {
                val result = alarms.schedule(target, due)
                if (result == Timing.BLOCKED) alarms.cancel(target)
                result
            }
        }
        val next = saved.copy(due = due, delivered = false, timing = timing)
        if (next != saved) dao.put(next)
    }
}
