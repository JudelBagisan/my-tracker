package com.mytracker.app.feature.export

import com.mytracker.app.core.database.ActivityRow
import com.mytracker.app.feature.calendar.*
import com.mytracker.app.feature.expenses.*
import java.time.*
import java.time.format.DateTimeFormatter

internal data class CsvReport(
    val file: String, val scope: String, val summary: String,
    val header: List<String>, val rows: List<List<String>>, val collection: String? = null,
) {
    fun bytes(): ByteArray = buildString {
        append('\uFEFF')
        fun line(cells: List<String>) {
            check(cells.size == header.size)
            append(cells.joinToString(",", transform = ::csvCell))
            append("\r\n")
        }
        line(header)
        rows.forEach(::line)
    }.toByteArray(Charsets.UTF_8)
}

// Quote every field, double quotes and neutralize formulas even behind whitespace or format characters.
internal fun csvCell(value: String): String {
    val clean = value.replace("\u0000", "")
    val significant = clean.dropWhile { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT }
    val risky = significant.firstOrNull()?.let { it in "=+-@＝＋－＠" } == true ||
        clean.firstOrNull()?.let { it in "\t\r\n" } == true
    return "\"" + (if (risky) "'" else "") + clean.replace("\"", "\"\"") + "\""
}

internal fun expenseCsv(saved: List<SavedExpense>, filter: ExpenseFilter, name: String = "Personal expenses",
    collection: String? = null): CsvReport {
    val matches = browseExpenses(saved, filter, 0, saved.size.coerceAtLeast(1))
    val range = filter.range()?.let { it.start.toString() + " – " + it.endInclusive } ?: "All dates"
    val rows = matches.rows.flatMap { match ->
        val e = match.saved.expense
        filter.matchingItems(e).map { item ->
            listOf(e.date.toString(), item.name, item.quantity.toString(), item.unitPrice.decimalText(),
                item.total.decimalText(), "PHP", item.category?.name.orEmpty(), e.paymentMethod.name,
                e.note, e.id.value, if (match.saved.pending) "Pending" else "Synced")
        }
    }
    return CsvReport("expenses.csv", name + " · " + range, matches.count.toString() + " purchases · ₱" + matches.totalText,
        listOf("Date (YYYY-MM-DD)", "Item", "Quantity", "Unit price (PHP)", "Line total (PHP)", "Currency",
            "Category", "Payment", "Note", "Purchase ID", "Sync"), rows, collection)
}

internal fun CalendarState.exportRange(): ClosedRange<LocalDate> = when (view) {
    CalendarView.DAY -> day..day
    CalendarView.WEEK -> day.monday()..day.monday().plusDays(6)
    CalendarView.MONTH -> day.withDayOfMonth(1)..day.withDayOfMonth(day.lengthOfMonth())
    CalendarView.YEAR -> day.withDayOfYear(1)..day.withDayOfYear(day.lengthOfYear())
}

internal fun activityCsv(events: List<ActivityRow>, range: ClosedRange<LocalDate>?, filter: AgendaFilter,
    pending: Set<String>, name: String = "Personal calendar", collection: String? = null,
    zone: java.time.ZoneId = agendaZone): CsvReport {
    val first = range?.start?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    val until = range?.endInclusive?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    val rows = events.filter { e ->
        e.deletedAt == null && filter.matches(e) && when {
            range == null -> true
            e.startMillis == null -> e.date() in range
            else -> e.startMillis < requireNotNull(until) && (e.endMillis ?: (e.startMillis + 1)) > requireNotNull(first)
        }
    }.distinctBy { it.id }.sortedWith(compareBy({ it.agendaDate(zone) }, { it.startMillis }, { it.title })).map { e ->
        fun display(date: ZonedDateTime?) = date?.withZoneSameInstant(zone)
            ?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).orEmpty()
        listOf(e.agendaDate(zone).toString(), e.title, if (e.day != null) "Yes" else "No", display(e.start()),
            display(e.end()), e.zone.orEmpty(), e.status.label, e.location, e.notes,
            if (e.id in pending) "Pending" else "Synced")
    }
    val dates = range?.let { it.start.toString() + " – " + it.endInclusive } ?: "All dates"
    return CsvReport("activities.csv", name + " · " + dates, rows.size.toString() + " activities · ${zone.id}",
        listOf("Date (YYYY-MM-DD)", "Activity", "All day", "Start (${zone.id})", "End (${zone.id})",
            "Original zone", "Status", "Location", "Notes", "Sync"), rows, collection)
}
