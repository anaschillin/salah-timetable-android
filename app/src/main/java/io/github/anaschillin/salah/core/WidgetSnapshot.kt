package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.Duration
import java.time.temporal.ChronoUnit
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
    val dailyDate: String = date,
    val jamaatCountdown: String? = null,
    val nextBoundary: Instant? = null,
    val stale: Boolean = false,
    val timeline: TimelineDisplay? = null,
    val salahCountdown: String? = null,
) {
    /** Today's rail remains today's rail after the daily table rolls to tomorrow. */
    data class TimelineDisplay(val day: PrayerTimeline.Day, val nowFraction: Float?, val use24Hour: Boolean)

    data class EventDisplay(val name: String, val time: String, val date: String?)
    enum class RowState { NORMAL, NEXT_JAMAAT, PAST, NEXT_BEGINNING }
    data class Row(val name: String, val beginning: String, val jamaat: String,
        val state: RowState = RowState.NORMAL, val context: String? = null,
        val beginningState: RowState = RowState.NORMAL)

    /** Non-waking best-effort minute ticks only when the screen is interactive. */
    fun nextRefresh(now: Instant, interactive: Boolean, upcoming: Boolean,
        timelineCountdown: Boolean = false): Instant? {
        val minute = if (interactive && ((upcoming && jamaatCountdown != null) || timelineCountdown))
            now.truncatedTo(ChronoUnit.MINUTES).plusSeconds(60) else null
        return listOfNotNull(nextBoundary, minute).filter { it.isAfter(now) }.minOrNull()
    }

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
                return WidgetSnapshot("Salah Timetable", "", "", emptyList(), "—", "—", status, stale = loadFailed)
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
            // After the published Isha congregation, reveal tomorrow only if its actual
            // published Fajr congregation is the next event. Never skip a missing date.
            val nextJamaat = live.nextJamaat
            val tomorrow = today.plusDays(1)
            val showTomorrow = passed(day?.times?.get(PrayerField.ISHA_JAMAAT)) &&
                nextJamaat != null && nextJamaat.name == "Fajr" && nextJamaat.event.at.toLocalDate() == tomorrow
            val dailyDay = if (showTomorrow) DashboardLogic.rowForDate(table, tomorrow) else day
            val dailyDate = dailyDay?.date ?: today
            val lines = dailyDay?.let { DashboardLogic.lines(it) }?.map { line ->
                val next = live.nextJamaat
                val state = when {
                    next != null && next.event.at.toLocalDate() == dailyDate &&
                        next.name == line.name && next.event.at.toLocalTime() == line.jamaat -> RowState.NEXT_JAMAAT
                    dailyDate == today && passed(line.jamaat) -> RowState.PAST
                    else -> RowState.NORMAL
                }
                val nextBeginning = live.nextBeginning
                val beginningState = when {
                    nextBeginning != null && nextBeginning.event.at.toLocalDate() == dailyDate &&
                        nextBeginning.name == line.name && nextBeginning.event.at.toLocalTime() == line.beginning -> RowState.NEXT_BEGINNING
                    dailyDate == today && passed(line.beginning) -> RowState.PAST
                    else -> RowState.NORMAL
                }
                val detail = when (line.name) {
                    "Fajr" -> dailyDay?.times?.get(PrayerField.SUNRISE)?.let { "Sunrise ${DashboardLogic.displayTime(it, use24Hour)}" }
                    "Jumu'ah" -> dailyDay?.times?.get(PrayerField.JUMUAH_KHUTBAH)?.let { "Khutbah ${DashboardLogic.displayTime(it, use24Hour)}" }
                    else -> null
                }
                Row(line.name, DashboardLogic.displayTime(line.beginning, use24Hour),
                    DashboardLogic.displayTime(line.jamaat, use24Hour), state, detail, beginningState)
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
            fun countdown(event: DashboardLogic.Highlight?) = event?.event?.at?.toInstant()?.let {
                val seconds = Duration.between(now, it).seconds
                val minutes = maxOf(1L, (seconds + 59L) / 60L)
                val hours = minutes / 60
                val remainder = minutes % 60
                when {
                    hours == 0L -> "$minutes min"
                    remainder == 0L -> "$hours h"
                    else -> "$hours h $remainder min"
                }
            }
            val midnight = if (day != null || today.isBefore(table.end))
                tomorrow.atStartOfDay(zone).toInstant() else null
            val boundary = listOfNotNull(midnight, live.nextBeginning?.event?.at?.toInstant(),
                live.nextJamaat?.event?.at?.toInstant()).filter { it.isAfter(now) }.minOrNull()
            return WidgetSnapshot(mosque ?: "My Mosque", local.format(dateFormat), updateStamp,
                lines, event(live.nextBeginning), event(live.nextJamaat),
                if (day == null) "No approved times for this date" else "",
                compactEvent(live.nextBeginning), compactEvent(live.nextJamaat),
                display(live.nextBeginning), display(live.nextJamaat), dailyDate.format(dateFormat), countdown(live.nextJamaat), boundary,
                timeline = day?.let { PrayerTimeline.forDay(it, zone, now, live) }?.let {
                    TimelineDisplay(it, it.nowFraction(now), use24Hour)
                }, salahCountdown = countdown(live.nextBeginning))
        }
    }
}
