package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class TimetableCoverageTest {
    private val end = LocalDate.of(2026, 12, 31)
    private val table = Timetable((14L downTo 0L).map { DayRow(end.minusDays(it),
        mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0))) }, "test")

    @Test fun warningsUseInclusiveMosqueLocalDatesAndExpireAfterFinalDay() {
        val zone = ZoneId.of("Asia/Dubai")
        fun at(instant: String) = WidgetSnapshot.create(table, "Test", zone, Instant.parse(instant), true)
        fun today(instant: String) = TimetableCoverage.noticeFor(table, Instant.parse(instant).atZone(zone).toLocalDate())
        for (before in listOf("2026-12-17T19:59:59Z", "2026-12-17T20:00:00Z", "2026-12-23T19:59:59Z")) {
            assertNull(today(before))
            assertNull(at(before).coverage)
        }
        val midnight = "2026-12-23T20:00:00Z"
        val first = at(midnight)
        assertEquals("Timetable ends Thu 31 Dec. Import the next one.", today(midnight)?.message)
        assertNull(first.coverage)
        assertEquals("06:08", first.rows.first().beginning)
        assertEquals("07:00", first.jamaatDisplay?.time)
        assertEquals("", first.status)
        val last = at("2026-12-31T19:59:59Z")
        assertNull(today("2026-12-24T20:00:00Z"))
        assertNull(today("2026-12-31T19:59:59Z"))
        assertNull(last.coverage)
        assertEquals(Instant.parse("2026-12-31T20:00:00Z"), last.nextBoundary)
        val expired = at("2026-12-31T20:00:00Z")
        assertEquals("Timetable ended. Import a new one.", expired.coverage?.message)
        assertTrue(expired.rows.isEmpty())
        assertNull(expired.salahDisplay)
        assertNull(expired.jamaatDisplay)
        assertNull(expired.jamaatTarget)
        assertNull(expired.nextBoundary)
    }

    @Test fun gapWithinCoverageIsNotExpiry() {
        val partial = Timetable(listOf(table.rows.first(), table.rows.last()), "test")
        val gap = WidgetSnapshot.create(partial, "Test", ZoneId.of("Europe/London"),
            Instant.parse("2026-12-23T12:00:00Z"), true)
        assertEquals("No approved times for this date", gap.status)
        assertNull(gap.coverage)
        assertNull(TimetableCoverage.noticeFor(partial, end.minusDays(2)))
        assertEquals(false, TimetableCoverage.noticeFor(partial, end.minusDays(7))?.ended)
        assertTrue(gap.rows.isEmpty())
    }
}
