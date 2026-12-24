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
) {
    data class Row(val name: String, val beginning: String, val jamaat: String)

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
            val lines = day?.let { DashboardLogic.lines(it) }?.map { line ->
                Row(line.name, DashboardLogic.displayTime(line.beginning, use24Hour),
                    DashboardLogic.displayTime(line.jamaat, use24Hour))
            }.orEmpty()
            val live = DashboardLogic.liveSummary(table, zone, now)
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
            return WidgetSnapshot(mosque ?: "My Mosque", local.format(dateFormat), updateStamp,
                lines, event(live.nextBeginning), event(live.nextJamaat),
                if (day == null) "No approved times for this date" else "",
                compactEvent(live.nextBeginning), compactEvent(live.nextJamaat))
        }
    }
}
