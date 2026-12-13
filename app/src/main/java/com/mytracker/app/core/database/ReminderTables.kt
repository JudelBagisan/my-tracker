package com.mytracker.app.core.database

import androidx.room.*
import java.time.*

/** One device preference per activity in the signed-in account's database. Never included in the outbox. */
data class ReminderSpec(val minutes: Int = 0, val at: LocalTime = LocalTime.of(9, 0)) {
    init { require(minutes >= 0) }
    fun trigger(event: ActivityRow): Long {
        val base = event.startMillis ?: event.date().atTime(at).atZone(ZoneId.of("Asia/Manila")).toInstant().toEpochMilli()
        return Math.subtractExact(base, minutes * 60_000L)
    }
}

enum class Timing { EXACT, APPROXIMATE, BLOCKED, PAUSED, EXPIRED }

@Entity(tableName = "local_reminders", foreignKeys = [ForeignKey(entity = ActivityRow::class,
    parentColumns = ["id"], childColumns = ["activityId"], onDelete = ForeignKey.CASCADE)])
data class ReminderRow(
    @PrimaryKey val activityId: String,
    val minutes: Int, val clockMinute: Int, val due: Long, val timing: Timing, val delivered: Boolean = false,
) {
    fun spec() = ReminderSpec(minutes, LocalTime.ofSecondOfDay(clockMinute * 60L))
    fun validFor(event: ActivityRow) = event.id == activityId && event.deletedAt == null &&
        event.status == EventStatus.SCHEDULED && spec().trigger(event) == due
}

@Dao
internal interface ReminderDao {
    @Query("SELECT * FROM local_reminders") suspend fun all(): List<ReminderRow>
    @Query("SELECT * FROM local_reminders WHERE activityId=:id") suspend fun get(id: String): ReminderRow?
    @Upsert suspend fun put(row: ReminderRow)
    @Query("DELETE FROM local_reminders WHERE activityId=:id") suspend fun remove(id: String)
    @Query("DELETE FROM local_reminders") suspend fun clear()
}

internal suspend fun TrackerDatabase.deliver(id: String, due: Long, now: Long, notify: (ActivityRow) -> Boolean) =
    withTransaction {
        val saved = reminders().get(id) ?: return@withTransaction
        val event = activities().find(id) ?: return@withTransaction
        if (saved.delivered || saved.due != due || now < due || saved.timing !in setOf(Timing.EXACT, Timing.APPROXIMATE) ||
            !saved.validFor(event) || activities().conflict(id) != null) return@withTransaction
        if (event.endMillis != null && now >= event.endMillis) {
            reminders().put(saved.copy(timing = Timing.EXPIRED))
            return@withTransaction
        }
        if (notify(event)) reminders().put(saved.copy(delivered = true))
        else reminders().put(saved.copy(timing = Timing.BLOCKED))
    }
