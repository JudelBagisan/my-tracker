package com.mytracker.app.feature.calendar

import com.mytracker.app.core.database.*
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private fun newId() = UUID.randomUUID().toString()

data class EventDraft(
    val calendarId: String, val original: ActivityRow? = null,
    val id: String = original?.id ?: newId(), val operation: String = newId(),
    val title: String = original?.title.orEmpty(),
    val zone: String = original?.zone ?: "Asia/Manila",
    val date: LocalDate = original?.date() ?: LocalDate.now(ZoneId.of(zone)),
    val time: LocalTime = original?.start()?.toLocalTime() ?: LocalTime.of(9, 0),
    val allDay: Boolean = original?.day != null,
    val hasEnd: Boolean = original?.endMillis != null,
    val endDate: LocalDate = original?.end()?.toLocalDate() ?: date.atTime(time).plusHours(1).toLocalDate(),
    val endTime: LocalTime = original?.end()?.toLocalTime() ?: time.plusHours(1),
    val location: String = original?.location.orEmpty(), val notes: String = original?.notes.orEmpty(),
    val status: EventStatus = original?.status ?: EventStatus.SCHEDULED,
) {
    private fun instant(day: LocalDate, clock: LocalTime, old: ZonedDateTime?): Long {
        require(day.year in 1..9999 && zone in ZoneId.getAvailableZoneIds()) { "Choose a valid date and time zone." }
        val local = day.atTime(clock)
        if (old?.zone?.id == zone && old.toLocalDateTime() == local) return old.toInstant().toEpochMilli()
        val offsets = ZoneId.of(zone).rules.getValidOffsets(local)
        require(offsets.isNotEmpty()) { "This time is skipped by daylight saving. Choose another time." }
        require(offsets.size == 1) { "This time occurs twice. Choose an unambiguous time." }
        return local.toInstant(offsets.single()).toEpochMilli()
    }

    fun record() = ActivityRow(id, calendarId, title.trim(), if (allDay) date.toString() else null,
        if (allDay) null else instant(date, time, original?.start()),
        if (allDay || !hasEnd) null else instant(endDate, endTime, original?.end()),
        zone.takeUnless { allDay }, location.trim(), notes.trim(), status,
        original?.localRevision ?: 0L, original?.serverRevision)

    fun move(day: LocalDate) = copy(date = day, endDate = day.plusDays(endDate.toEpochDay() - date.toEpochDay()))
}

interface CalendarSource {
    suspend fun calendar(): LocalCollection
    suspend fun list(calendarId: String): List<ActivityRow>
    suspend fun write(event: ActivityRow, operationId: String, delete: Boolean)
}

class LocalCalendarSource(
    private val account: String, private val remote: PersonalCollectionSource,
    repository: () -> AccountStorage.AccountRepository,
) : CalendarSource {
    private val local by lazy(repository)
    override suspend fun calendar(): LocalCollection {
        suspend fun cached() = local.collections().singleOrNull { it.ownerId == account && it.kind == "calendar" }
        cached()?.let { return it }
        local.cacheCollections(remote.initializeCollections(account))
        return checkNotNull(cached())
    }
    override suspend fun list(calendarId: String) = local.calendarEvents(calendarId)
    override suspend fun write(event: ActivityRow, operationId: String, delete: Boolean) =
        local.saveActivity(event, operationId, delete)
}

data class CalendarState(
    val calendar: LocalCollection? = null, val events: List<ActivityRow> = emptyList(),
    val draft: EventDraft? = null, val selected: String? = null,
    val busy: Boolean = false, val error: String? = null,
)

class CalendarController(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(CalendarState())
    val state = mutable.asStateFlow()
    private var source: CalendarSource? = null
    private var task: Job? = null
    private var generation = 0

    fun bind(next: CalendarSource?) {
        generation++
        task?.cancel()
        source = next
        mutable.value = CalendarState()
    }

    fun open() {
        if (state.value.calendar != null) return
        runTask("Connect to set up your calendar, then retry.") { bound ->
            val calendar = bound.calendar()
            CalendarState(calendar, sorted(bound.list(calendar.id)))
        }
    }

    private fun sorted(rows: List<ActivityRow>) = rows.sortedWith(compareBy<ActivityRow> { it.date() }
        .thenBy { it.startMillis }.thenBy { it.title }.thenBy { it.id })

    private fun runTask(message: String, work: suspend (CalendarSource) -> CalendarState) {
        val bound = source ?: return
        if (state.value.busy) return
        val epoch = generation
        mutable.update { it.copy(busy = true, error = null) }
        task = scope.launch {
            try {
                val result = work(bound)
                if (generation == epoch) mutable.value = result
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (generation == epoch) mutable.update { it.copy(busy = false, error = message) }
            }
        }
    }

    fun select(id: String?) {
        if (!state.value.busy) mutable.update { it.copy(selected = id, draft = null, error = null) }
    }

    fun start() {
        val current = state.value
        val calendar = current.calendar ?: return
        if (current.busy || current.draft != null) return
        val original = current.events.firstOrNull { it.id == current.selected }
        mutable.update { it.copy(draft = EventDraft(calendar.id, original), error = null) }
    }

    fun change(update: (EventDraft) -> EventDraft) {
        val draft = state.value.draft ?: return
        if (!state.value.busy) mutable.update { it.copy(draft = update(draft).copy(operation = newId()), error = null) }
    }

    fun save() {
        val draft = state.value.draft ?: return
        val row = try { draft.record() } catch (error: IllegalArgumentException) {
            mutable.update { it.copy(error = error.message) }
            return
        }
        persist(row, draft.operation, false)
    }

    fun delete() {
        val current = state.value
        val row = current.events.firstOrNull { it.id == current.selected } ?: return
        persist(row, newId(), true)
    }

    private fun persist(row: ActivityRow, operation: String, delete: Boolean) {
        val current = state.value
        runTask("Couldn’t save the change. Try again.") { bound ->
            bound.write(row, operation, delete)
            val rest = current.events.filterNot { it.id == row.id }
            CalendarState(current.calendar, if (delete) rest else sorted(rest + row.copy(localRevision = row.localRevision + 1)),
                selected = row.id.takeUnless { delete })
        }
    }
}
