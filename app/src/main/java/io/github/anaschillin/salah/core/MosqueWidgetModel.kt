package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/** Ordinal prayer-column timeline. The positions are NOT a wall-clock scale;
 * only the position within the active interval is proportional to elapsed time. */
data class MosqueWidgetModel(val beginning: Display, val jamaat: Display) {
    data class Cell(val name: String, val beginning: String, val jamaat: String,
        val beginsAt: Instant?, val jamaatAt: Instant?) {
        fun at(jamaatFocus: Boolean) = if (jamaatFocus) jamaatAt else beginsAt
        fun time(jamaatFocus: Boolean) = if (jamaatFocus) jamaat else beginning
    }

    data class Display(val date: LocalDate, val sampleDate: LocalDate, val sampleTime: String,
        val cells: List<Cell>, val nextIndex: Int?, val progress: Float?, val gapLabels: List<String?>,
        val countdown: String?, val now: Instant, val jamaatFocus: Boolean) {
        val next: Cell? get() = nextIndex?.let(cells::get)
        val tomorrow: Boolean get() = date != sampleDate
        val dateLabel: String get() = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
        val valid: Boolean get() = cells.size == 5 && nextIndex != null
        val headline: String get() = next?.let {
            "${it.name} ${if (jamaatFocus) "Jamaat" else "begins"} ${it.time(jamaatFocus)}"
        } ?: "No upcoming published time"
        val subline: String get() = next?.let {
            val verb = if (it.beginsAt?.let { at -> !at.isAfter(now) } == true) "began" else "begins"
            "${it.name} $verb ${it.beginning}"
        }.orEmpty()
    }

    companion object {
        private val beginningFields = listOf(PrayerField.FAJR_BEGIN, PrayerField.DHUHR_BEGIN,
            PrayerField.ASR_BEGIN, PrayerField.MAGHRIB_BEGIN, PrayerField.ISHA_BEGIN)

        fun create(table: Timetable, zone: ZoneId, now: Instant, use24Hour: Boolean): MosqueWidgetModel {
            val local = now.atZone(zone)
            val today = local.toLocalDate()
            val sampleTime = DashboardLogic.displayTime(local.toLocalTime(), use24Hour)
            fun cells(date: LocalDate): List<Cell> {
                val row = DashboardLogic.rowForDate(table, date) ?: return emptyList()
                val jamaatFields = listOf(PrayerField.FAJR_JAMAAT, PrayerEvents.middayJamaatField(row),
                    PrayerField.ASR_JAMAAT, PrayerField.MAGHRIB_JAMAAT, PrayerField.ISHA_JAMAAT)
                val names = listOf("Fajr", if (jamaatFields[1] == PrayerField.JUMUAH_JAMAAT) "Jumu'ah" else "Dhuhr",
                    "Asr", "Maghrib", "Isha")
                return names.indices.map { i ->
                    val begin = beginningFields[i]
                    val jamaat = jamaatFields[i]
                    Cell(names[i], DashboardLogic.displayTime(row.times[begin], use24Hour),
                        DashboardLogic.displayTime(row.times[jamaat], use24Hour),
                        PrayerEvents.publishedEvent(row, begin, zone)?.at?.toInstant(),
                        PrayerEvents.publishedEvent(row, jamaat, zone)?.at?.toInstant())
                }
            }
            val current = cells(today)
            val tomorrow = cells(today.plusDays(1))
            val previous = cells(today.minusDays(1))
            fun display(jamaatFocus: Boolean): Display {
                // Never carry yesterday's entries forward, skip a missing day,
                // or pretend an unknown Isha has passed.
                val isha = current.lastOrNull()?.at(jamaatFocus)
                val rollover = isha != null && !isha.isAfter(now)
                val date = if (rollover) today.plusDays(1) else today
                val rows = if (rollover) tomorrow else current
                val indexed = rows.mapIndexedNotNull { i, cell ->
                    cell.at(jamaatFocus)?.takeIf { it.isAfter(now) }?.let { i to it }
                }
                val next = indexed.minByOrNull { it.second }
                val index = next?.first
                val gaps = rows.indices.map { i ->
                    if (i == 0) null else gap(rows[i - 1].at(jamaatFocus), rows[i].at(jamaatFocus))
                }
                val start = index?.let { i ->
                    if (i > 0) rows[i - 1].at(jamaatFocus)
                    else if (rollover) isha
                    else previous.lastOrNull()?.at(jamaatFocus)
                        ?: today.atStartOfDay(zone).toInstant()
                }
                val progress = if (next != null && start != null &&
                    !start.isAfter(now) && start.isBefore(next.second))
                    (Duration.between(start, now).toMillis().toDouble() /
                        Duration.between(start, next.second).toMillis()).toFloat().coerceIn(0f, 1f)
                else null
                return Display(date, today, sampleTime, rows, index, progress, gaps,
                    next?.let { countdown(Duration.between(now, it.second)) }, now, jamaatFocus)
            }
            return MosqueWidgetModel(display(false), display(true))
        }

        internal fun gap(from: Instant?, to: Instant?): String? {
            if (from == null || to == null || to.isBefore(from)) return null
            val minutes = Duration.between(from, to).toMinutes()
            val hours = minutes / 60
            val remainder = minutes % 60
            return when {
                hours == 0L -> "${remainder}m"
                remainder == 0L -> "${hours}h"
                else -> "${hours}h ${remainder}m"
            }
        }

        internal fun countdown(duration: Duration): String {
            val minutes = duration.toMillis() / 60000.0
            return when {
                minutes < 5 -> "<5m"
                minutes >= 90 -> "~${(minutes / 60).roundToLong()}h"
                else -> "~${(minutes / 5).roundToLong() * 5}m"
            }
        }
    }
}
