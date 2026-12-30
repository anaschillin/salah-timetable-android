package io.github.anaschillin.salah.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Coverage refers to the final approved date, even when there are gaps before it. */
data class TimetableCoverage(val end: LocalDate, val ended: Boolean) {
    private val date = end.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
    val message = if (ended) "Timetable ended. Import a new one."
        else "Timetable ends $date. Import the next one."

    companion object {
        fun reminderDate(end: LocalDate): LocalDate = end.minusDays(7)

        fun noticeFor(table: Timetable, mosqueToday: LocalDate): TimetableCoverage? = when {
            mosqueToday.isAfter(table.end) -> TimetableCoverage(table.end, ended = true)
            mosqueToday == reminderDate(table.end) -> TimetableCoverage(table.end, ended = false)
            else -> null
        }
    }
}
