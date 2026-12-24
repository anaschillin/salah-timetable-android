package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Immutable, timestamped widget view data; no Android dependencies. */
data class WidgetSnapshot(
    val mosque: String,
    val date: String,
    val updated: String,
    val rows: List<Row>,
    val nextSalah: String,
    val nextJamaat: String,
    val status: String,
    val compactNextSalah: String = nextSalah,
    val compactNextJamaat: String = nextJamaat,
    val salahDisplay: EventDisplay? = null,
    val jamaatDisplay: EventDisplay? = null,
) {
    data class EventDisplay(val name: String, val time: String, val date: String?)
    enum class RowState { NORMAL, NEXT_JAMAAT, PAST }
    data class Row(val name: String, val beginning: String, val jamaat: String,
        val state: RowState = RowState.NORMAL)

    companion object {
        fun create(
            table: Timetable?,
            mosque: String?,
            zone: ZoneId?,
            now: Instant,
            use24Hour: Boolean,
            loadFailed: Boolean = false,
        ): WidgetSnapshot {
            if (table == null || zone == null) {
                val status = if (loadFailed || table != null) "Timetable unavailable — open app"
                    else "Import a mosque timetable"
                return WidgetSnapshot("Salah Timetable", "", "", emptyList(), "—", "—", status)
            }
            val local = now.atZone(zone)
            val today = local.toLocalDate()
            val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
            val updateStamp = "${local.format(dateFormat)} · ${DashboardLogic.displayTime(local.toLocalTime(), use24Hour)}"
            val day = DashboardLogic.rowForDate(table, today)
            val live = DashboardLogic.liveSummary(table, zone, now)
            // Only mark published times as passed when their local instant is unambiguous.
            fun passed(time: java.time.LocalTime?): Boolean {
                if (time == null) return false
                val dateTime = today.atTime(time)
                val offset = zone.rules.getValidOffsets(dateTime).singleOrNull() ?: return false
                return !dateTime.toInstant(offset).isAfter(now)
            }
            val lines = day?.let { DashboardLogic.lines(it) }?.map { line ->
                val next = live.nextJamaat
                val state = when {
                    next != null && next.event.at.toLocalDate() == today &&
                        next.name == line.name && next.event.at.toLocalTime() == line.jamaat -> RowState.NEXT_JAMAAT
                    passed(line.jamaat) && (line.beginning == null || passed(line.beginning)) -> RowState.PAST
                    else -> RowState.NORMAL
                }
                Row(line.name, DashboardLogic.displayTime(line.beginning, use24Hour),
                    DashboardLogic.displayTime(line.jamaat, use24Hour), state)
            }.orEmpty()
            fun event(data: DashboardLogic.Highlight?): String {
                if (data == null) return "—"
                val at = data.event.at
                return "${data.name} · ${at.format(dateFormat)} ${DashboardLogic.displayTime(at.toLocalTime(), use24Hour)}"
            }
            fun compactEvent(data: DashboardLogic.Highlight?): String {
                if (data == null) return "—"
                val at = data.event.at
                val time = DashboardLogic.displayTime(at.toLocalTime(), use24Hour)
                val whenDate = if (at.toLocalDate() == today) "" else "\n${at.format(dateFormat)}"
                return "${data.name} · $time$whenDate"
            }
            fun display(data: DashboardLogic.Highlight?): EventDisplay? {
                if (data == null) return null
                val at = data.event.at
                return EventDisplay(data.name, DashboardLogic.displayTime(at.toLocalTime(), use24Hour),
                    if (at.toLocalDate() == today) null else at.format(dateFormat))
            }
            return WidgetSnapshot(mosque ?: "My Mosque", local.format(dateFormat), updateStamp,
                lines, event(live.nextBeginning), event(live.nextJamaat),
                if (day == null) "No approved times for this date" else "",
                compactEvent(live.nextBeginning), compactEvent(live.nextJamaat),
                display(live.nextBeginning), display(live.nextJamaat))
        }
    }
}
