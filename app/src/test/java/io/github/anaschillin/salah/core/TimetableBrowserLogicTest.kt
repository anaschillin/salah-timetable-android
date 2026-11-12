package io.github.anaschillin.salah.core

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class TimetableBrowserLogicTest {
    private fun table(vararg dates: LocalDate) = Timetable(
        dates.sorted().map { date ->
            DayRow(date, mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 17)))
        }, "a".repeat(64)
    )

    @Test fun nextFiveAndTenAreInclusiveOfSelectedDay() {
        val all = table(*(1..31).map { LocalDate.of(2026, 1, it) }.toTypedArray())
        val date = LocalDate.of(2026, 1, 8)
        val five = TimetableBrowserLogic.window(all, date, TimetableBrowserLogic.Range.FIVE)
        val ten = TimetableBrowserLogic.window(all, date, TimetableBrowserLogic.Range.TEN)
        assertEquals(date, five.from)
        assertEquals(LocalDate.of(2026, 1, 12), five.through)
        assertEquals(5, five.publishedCount)
        assertEquals(10, ten.days.size)
        assertEquals(LocalDate.of(2026, 1, 17), ten.through)
        assertEquals(0, ten.missingCount)
    }

    @Test fun windowStopsAtPublishedCoverageAndNeverRollsIntoNextYear() {
        val all = table(*(1..31).map { LocalDate.of(2026, 12, it) }.toTypedArray())
        val window = TimetableBrowserLogic.window(
            all, LocalDate.of(2026, 12, 30), TimetableBrowserLogic.Range.THIRTY
        )
        assertEquals(2, window.days.size)
        assertEquals(LocalDate.of(2026, 12, 31), window.through)
        assertEquals(LocalDate.of(2026, 12, 1),
            TimetableBrowserLogic.clampDate(LocalDate.of(2025, 12, 1), all))
    }

    @Test fun fullYearShowsAll365PublishedDatesIndependentOfLookupDay() {
        val full = table(*(0L..364L).map { LocalDate.of(2026, 1, 1).plusDays(it) }.toTypedArray())
        val year = TimetableBrowserLogic.window(full, LocalDate.of(2026, 11, 8),
            TimetableBrowserLogic.Range.ALL)
        assertEquals(365, year.days.size)
        assertEquals(365, year.publishedCount)
        assertEquals(0, year.missingCount)
        assertEquals(LocalDate.of(2026, 1, 1), year.from)
        assertEquals(LocalDate.of(2026, 12, 31), year.through)
        assertEquals(311, TimetableBrowserLogic.positionOf(year, LocalDate.of(2026, 11, 8)))
    }

    @Test fun leapYearAndMissingDatesAreExplicit() {
        val partial = table(
            LocalDate.of(2028, 2, 28), LocalDate.of(2028, 2, 29),
            LocalDate.of(2028, 3, 2)
        )
        val all = TimetableBrowserLogic.window(partial, LocalDate.of(2028, 3, 1),
            TimetableBrowserLogic.Range.ALL)
        assertEquals(4, all.days.size)
        assertEquals(3, all.publishedCount)
        assertEquals(1, all.missingCount)
        assertNull(all.days[2].published)
        assertEquals(LocalDate.of(2028, 3, 1), all.days[2].date)
    }

    @Test fun storedRangeFallbackAndCustomBounds() {
        assertEquals(TimetableBrowserLogic.Range.TEN,
            TimetableBrowserLogic.Range.fromStored("unexpected"))
        assertEquals(TimetableBrowserLogic.Range.ALL,
            TimetableBrowserLogic.Range.fromStored("ALL"))
        val sample = table(*(1..20).map { LocalDate.of(2026, 8, it) }.toTypedArray())
        assertEquals(7, TimetableBrowserLogic.window(sample, sample.start,
            TimetableBrowserLogic.Range.CUSTOM, 7).days.size)
        assertThrows(IllegalArgumentException::class.java) {
            TimetableBrowserLogic.window(sample, sample.start,
                TimetableBrowserLogic.Range.CUSTOM, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TimetableBrowserLogic.window(sample, sample.start,
                TimetableBrowserLogic.Range.CUSTOM, 367)
        }
    }

    @Test fun aPartialMonthlySourceIsNeverCalledAnAnnualDataset() {
        val partial = table(*(1..30).map { LocalDate.of(2026, 11, it) }.toTypedArray())
        val result = TimetableBrowserLogic.window(partial, LocalDate.of(2026, 11, 15),
            TimetableBrowserLogic.Range.ALL)
        assertEquals(30, result.days.size)
        assertEquals(LocalDate.of(2026, 11, 1), result.from)
        assertEquals(LocalDate.of(2026, 11, 30), result.through)
    }
}
