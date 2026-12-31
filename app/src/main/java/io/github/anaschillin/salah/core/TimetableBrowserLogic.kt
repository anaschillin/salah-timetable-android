package io.github.anaschillin.salah.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

/**
 * Pure local timetable browsing. All dates are from approved PDF coverage;
 * missing dates are shown explicitly and prayer times are never calculated.
 */
object TimetableBrowserLogic {
    enum class Range(val days: Int?, val title: String) {
        FIVE(5, "Next 5 days"),
        TEN(10, "Next 10 days"),
        FOURTEEN(14, "Next 14 days"),
        THIRTY(30, "Next 30 days"),
        SIXTY(60, "Next 60 days"),
        ALL(null, "Entire imported timetable"),
        CUSTOM(-1, "Custom days");

        companion object {
            fun fromStored(value: String?): Range =
                entries.firstOrNull { it.name == value } ?: TEN
        }
    }

    data class Day(val date: LocalDate, val published: DayRow?)
    data class Window(val from: LocalDate, val through: LocalDate, val days: List<Day>) {
        val publishedCount: Int get() = days.count { it.published != null }
        val missingCount: Int get() = days.size - publishedCount
    }

    fun clampDate(date: LocalDate, table: Timetable): LocalDate =
        when {
            date.isBefore(table.start) -> table.start
            date.isAfter(table.end) -> table.end
            else -> date
        }

    /**
     * "Next N days" includes the selected date. "Entire imported timetable"
     * includes every calendar day between source.start and source.end, with
     * explicit missing-day placeholders (never invented prayer times).
     */
    fun window(table: Timetable, selectedDate: LocalDate, range: Range, customDays: Int = 10): Window {
        require(customDays in 1..366) { "Custom period must be 1 to 366 days" }
        val from = if (range == Range.ALL) table.start else clampDate(selectedDate, table)
        val requested = if (range == Range.CUSTOM) customDays else range.days
        val maximumDays = (ChronoUnit.DAYS.between(from, table.end) + 1).toInt()
        val count = (requested ?: maximumDays).coerceAtMost(maximumDays)
        val rowsByDate = table.rows.associateBy { it.date }
        val days = (0 until count).map { offset ->
            val date = from.plusDays(offset.toLong())
            Day(date, rowsByDate[date])
        }
        return Window(from, days.last().date, days)
    }

    /** Include every day of the requested month, even outside partial PDF coverage. */
    data class Period(val from: LocalDate, val through: LocalDate, val ramadanYear: Int? = null) {
        fun contains(date: LocalDate) = date in from..through

        fun window(rows: Map<LocalDate, DayRow>): Window {
            val count = ChronoUnit.DAYS.between(from, through).toInt() + 1
            return Window(from, through, List(count) { i ->
                val date = from.plusDays(i.toLong())
                Day(date, rows[date])
            })
        }
    }

    fun months(table: Timetable): List<Period> {
        val first = YearMonth.from(table.start)
        val count = ChronoUnit.MONTHS.between(first, YearMonth.from(table.end)).toInt() + 1
        return List(count) { i ->
            val month = first.plusMonths(i.toLong())
            Period(month.atDay(1), month.atEndOfMonth())
        }
    }

    /** Only offer calculated Ramadan months containing at least one approved row. */
    fun ramadans(table: Timetable): List<Period> = table.rows.mapNotNull { row ->
        try {
            val date = HijrahDate.from(row.date)
            if (date.get(ChronoField.MONTH_OF_YEAR) == 9) {
                val first = row.date.minusDays(date.get(ChronoField.DAY_OF_MONTH) - 1L)
                Period(first, first.plusDays(date.lengthOfMonth() - 1L), date.get(ChronoField.YEAR_OF_ERA))
            } else null
        } catch (_: java.time.DateTimeException) {
            null
        }
    }.distinct()

    /** Prefer the selected season (including the two-day card margin), then the upcoming one. */
    fun periodIndex(options: List<Period>, date: LocalDate): Int {
        val index = options.indexOfFirst {
            !date.isAfter(if (it.ramadanYear == null) it.through else it.through.plusDays(2))
        }
        return if (index < 0) options.lastIndex else index
    }

    fun positionOf(window: Window, date: LocalDate): Int =
        window.days.indexOfFirst { it.date == date }.coerceAtLeast(0)
}
