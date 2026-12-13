package com.mytracker.app.feature.calendar

import com.mytracker.app.core.database.*
import com.mytracker.app.core.notifications.ReminderTarget
import com.mytracker.app.feature.expenses.PersonalCollectionSource
import java.time.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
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
    val reminder: ReminderSpec? = null,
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
    fun changes(calendarId: String): Flow<CalendarSnapshot> = emptyFlow()
    suspend fun resolve(pair: ActivityConflict, choice: Resolution): Boolean = false
    suspend fun calendar(): LocalCollection
    suspend fun list(calendarId: String): List<ActivityRow>
    suspend fun write(event: ActivityRow, operationId: String, delete: Boolean)
    suspend fun save(event: ActivityRow, operationId: String, delete: Boolean, reminder: ReminderSpec?) =
        write(event, operationId, delete)
}

class LocalCalendarSource(
    private val account: String, private val remote: PersonalCollectionSource,
    private val enqueue: () -> Unit,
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
    override fun changes(calendarId: String) = local.activityChanges().map { local.calendarSnapshot(calendarId) }
    override suspend fun resolve(pair: ActivityConflict, choice: Resolution) =
        local.resolveActivity(pair, choice).also { if (it) enqueue() }
    override suspend fun write(event: ActivityRow, operationId: String, delete: Boolean) =
        save(event, operationId, delete, null)
    override suspend fun save(event: ActivityRow, operationId: String, delete: Boolean, reminder: ReminderSpec?) {
        if (local.saveWithReminder(event, operationId, delete, reminder)) enqueue()
    }
}

data class CalendarState(
    val calendar: LocalCollection? = null, val events: List<ActivityRow> = emptyList(),
    val draft: EventDraft? = null, val selected: String? = null,
    val busy: Boolean = false, val error: String? = null,
    val pending: Set<String> = emptySet(), val conflicts: List<ActivityConflict> = emptyList(),
    val zone: ZoneId = agendaZone,
    val day: LocalDate = LocalDate.now(zone), val view: CalendarView = CalendarView.DAY,
    val filter: AgendaFilter = AgendaFilter(),
    val refreshFailed: Boolean = false,
    val reminders: Map<String, ReminderRow> = emptyMap(),
) {
    val weekly get() = view == CalendarView.WEEK
}

class CalendarController(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(CalendarState())
    val state = mutable.asStateFlow()
    private val request = MutableStateFlow<ReminderTarget?>(null)
    val requested = request.asStateFlow()
    fun requestOpen(target: ReminderTarget?) { request.value = target }
    private var source: CalendarSource? = null
    private var task: Job? = null
    private var observer: Job? = null
    private var generation = 0

    internal fun reportingZone(zone: ZoneId) {
        mutable.update { if (it.zone == zone) it else it.copy(zone = zone, day = LocalDate.now(zone)) }
    }

    fun bind(next: CalendarSource?) {
        generation++
        observer?.cancel()
        task?.cancel()
        source = next
        mutable.value = CalendarState()
    }

    fun open() {
        if (state.value.calendar != null && observer?.isActive == true) return
        runTask("Connect to set up your calendar, then retry.") { bound ->
            val calendar = bound.calendar()
            state.value.copy(calendar = calendar, events = bound.list(calendar.id), busy = false, refreshFailed = false)
        }
    }

    private fun watch(bound: CalendarSource, calendar: String, epoch: Int) {
        observer?.cancel()
        observer = scope.launch {
            try {
                bound.changes(calendar).collect { snapshot ->
                    if (epoch == generation) mutable.update { current ->
                        current.copy(events = snapshot.events, conflicts = snapshot.conflicts, pending = snapshot.pending,
                            reminders = snapshot.reminders,
                            selected = current.selected?.takeIf { id -> snapshot.events.any { it.id == id } })
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (epoch == generation) mutable.update { it.copy(refreshFailed = true, error = "Couldn’t refresh calendar. Try again.") }
            }
        }
    }

    fun navigate(day: LocalDate, weekly: Boolean = state.value.weekly) =
        show(day, if (weekly) CalendarView.WEEK else CalendarView.DAY)

    fun show(day: LocalDate, view: CalendarView) {
        if (day.year in 1..9999) mutable.update { it.copy(day = day, view = view) }
    }

    fun openActivity(id: String) {
        val row = state.value.events.firstOrNull { it.id == id } ?: return
        mutable.update { it.copy(day = row.agendaDate(it.zone), view = CalendarView.DAY, selected = id, draft = null, error = null) }
    }
    fun filter(value: AgendaFilter) = mutable.update { it.copy(filter = value) }
    fun resolve(pair: ActivityConflict, choice: Resolution) {
        runTask("This activity changed. Review the latest versions.") { bound ->
            check(bound.resolve(pair, choice))
            state.value.copy(busy = false, selected = null)
        }
    }

    private fun runTask(message: String, work: suspend (CalendarSource) -> CalendarState) {
        val bound = source ?: return
        if (state.value.busy) return
        val epoch = generation
        mutable.update { it.copy(busy = true, error = null) }
        task = scope.launch {
            try {
                val result = work(bound)
                if (generation == epoch) {
                    mutable.value = result
                    result.calendar?.let { watch(bound, it.id, epoch) }
                }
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
        val saved = current.reminders[current.selected]
        val reminder = saved?.takeIf { !it.delivered && it.due > System.currentTimeMillis() }?.spec()
        mutable.update { it.copy(draft = EventDraft(calendar.id, original, zone = original?.zone ?: current.zone.id, date = original?.date() ?: current.day,
            reminder = reminder), error = null) }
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
        if (row.status == EventStatus.SCHEDULED && draft.reminder != null &&
            draft.reminder.trigger(row) <= System.currentTimeMillis()) {
            mutable.update { it.copy(error = "Choose a future reminder time or turn off Remind me.") }
            return
        }
        persist(row, draft.operation, false)
    }

    fun saveCopy() {
        change { it.copy(id = newId(), original = null) }
        save()
    }

    fun delete() {
        val current = state.value
        val row = current.events.firstOrNull { it.id == current.selected } ?: return
        persist(row, newId(), true)
    }

    private fun persist(row: ActivityRow, operation: String, delete: Boolean) {
        val current = state.value
        runTask("Couldn’t save the change. Try again.") { bound ->
            bound.save(row, operation, delete, current.draft?.reminder)
            val events = bound.list(row.calendarId)
            state.value.copy(events = events,
                day = if (delete) current.day else row.agendaDate(current.zone), draft = null, busy = false,
                selected = row.id.takeUnless { delete })
        }
    }
}
