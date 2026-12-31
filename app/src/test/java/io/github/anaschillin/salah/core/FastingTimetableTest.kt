package io.github.anaschillin.salah.core

import io.github.anaschillin.salah.core.DashboardLogic.FastingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.HijrahDate
import org.junit.Assert.*
import org.junit.Test

class FastingTimetableTest {
    private val times = mapOf(
        PrayerField.SEHRI_END to LocalTime.of(5, 15),
        PrayerField.FAJR_BEGIN to LocalTime.of(5, 20),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(18, 1),
        PrayerField.IFTAR to LocalTime.of(18, 4),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(18, 11)
    )
    private val annual = LocalDate.of(2026, 12, 31)
    private val zone = ZoneId.of("Europe/London")
    private fun table(vararg dates: LocalDate) = Timetable.fromDatabase(
        dates.sorted().map { DayRow(it, times) },
        dates.associate { it.year to YearSource("a".repeat(64), "pdf", "test") }
    )

    @Test fun manualCardKeepsPublishedFajrAndIftarSeparate() {
        val row = DayRow(annual, times)
        assertNull(DashboardLogic.fastingTimes(row))
        assertNull(DashboardLogic.fastingTimes(row, FastingMode.OFF))
        assertEquals(FastingMode.AUTOMATIC, FastingMode.fromStored("old"))
        val card = requireNotNull(DashboardLogic.fastingTimes(row, FastingMode.ALWAYS))
        assertEquals("05:15", card.suhoorEnd.toString())
        assertEquals("18:04", card.iftar.toString())
        assertFalse(card.usesMaghrib)
        val brief = DayRow(annual, times - PrayerField.IFTAR - PrayerField.SEHRI_END)
        val fallback = DashboardLogic.publishedFastingTimes(brief)
        assertNull(fallback.suhoorEnd)
        assertTrue(fallback.usesMaghrib)
        assertEquals("18:01", fallback.iftar.toString())
        assertNull(DashboardLogic.publishedFastingTimes(brief.copy(times =
            brief.times - PrayerField.MAGHRIB_BEGIN)).iftar)
    }

    @Test fun countdownFollowsActualPublishedBoundariesIncludingNewYear() {
        val row = DayRow(annual, times)
        val next = DayRow(annual.plusDays(1), times)
        val targets = DashboardLogic.fastingTargets(row, next, zone, FastingMode.ALWAYS)
        fun at(instant: String) = targets.firstOrNull { it.at.isAfter(Instant.parse(instant)) }?.label
        assertEquals("Suhoor ends", at("2026-12-31T05:14:59Z"))
        assertEquals("Iftar", at("2026-12-31T05:15:00Z"))
        assertEquals("Iftar", at("2026-12-31T18:01:00Z"))
        assertEquals("Tomorrow · Suhoor ends", at("2026-12-31T18:04:00Z"))
        assertEquals(Instant.parse("2027-01-01T05:15:00Z"), targets.last().at)
        assertEquals(2, DashboardLogic.fastingTargets(row, DayRow(annual.plusDays(2), times),
            zone, FastingMode.ALWAYS).size)
        assertTrue(DashboardLogic.fastingTargets(row, next, zone, FastingMode.OFF).isEmpty())
    }

    @Test fun mosqueZoneAndDstGapsCannotCreateClocks() {
        val gap = DayRow(LocalDate.of(2026, 3, 29), mapOf(PrayerField.SEHRI_END to LocalTime.of(1, 20),
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(18, 1)))
        val target = DashboardLogic.fastingTargets(gap, null, zone, FastingMode.ALWAYS).single()
        assertEquals("Iftar (Maghrib begins)", target.label)
        assertEquals(Instant.parse("2026-03-29T17:01:00Z"), target.at)
        val ambiguous = DayRow(LocalDate.of(2026, 10, 25), mapOf(PrayerField.SEHRI_END to LocalTime.of(1, 30)))
        assertTrue(DashboardLogic.fastingTargets(ambiguous, null, zone, FastingMode.ALWAYS).isEmpty())
    }

    @Test fun civilMonthsIncludeLeapDayMissingEdgesAndGaps() {
        val first = LocalDate.of(2028, 2, 11)
        val table = table(first, first.plusDays(1), LocalDate.of(2028, 4, 2))
        val months = TimetableBrowserLogic.months(table)
        val rows = table.rows.associateBy { it.date }
        assertEquals(3, months.size)
        val february = months.first().window(rows)
        assertEquals(LocalDate.of(2028, 2, 29), february.through)
        assertEquals(2, february.publishedCount)
        assertEquals(27, february.missingCount)
        assertNull(february.days.first().published)
        assertEquals(0, months[1].window(rows).publishedCount)
        assertEquals(1, TimetableBrowserLogic.periodIndex(months, LocalDate.of(2028, 3, 1)))
        val rollover = TimetableBrowserLogic.months(table(annual, annual.plusDays(1)))
        assertEquals(2027, rollover.last().from.year)
    }

    @Test fun oneRamadanCrossesTwoMonthsAndKeepsMissingDaysExplicit() {
        val first = LocalDate.from(HijrahDate.of(1447, 9, 1))
        val last = LocalDate.from(HijrahDate.of(1447, 10, 1)).minusDays(1)
        val second = LocalDate.from(HijrahDate.of(1448, 9, 1))
        val table = table(first.plusDays(1), last, annual, second)
        val seasons = TimetableBrowserLogic.ramadans(table)
        assertEquals(listOf(1447, 1448), seasons.map { it.ramadanYear })
        val window = seasons.first().window(table.rows.associateBy { it.date })
        assertEquals(first, window.from)
        assertEquals(last, window.through)
        assertNotEquals(first.month, last.month)
        assertEquals(HijrahDate.of(1447, 9, 1).lengthOfMonth(), window.days.size)
        assertNull(window.days.first().published)
        assertEquals(2, window.publishedCount)
        assertEquals(0, TimetableBrowserLogic.periodIndex(seasons, last.plusDays(2)))
        assertEquals(1, TimetableBrowserLogic.periodIndex(seasons, annual))
        assertTrue(TimetableBrowserLogic.ramadans(table(annual)).isEmpty())
        assertNull(DashboardLogic.fastingTimes(DayRow(first, times), FastingMode.OFF))
    }
}
