package io.github.anaschillin.salah.core

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class DashboardLogicTest {
    private val zone = ZoneId.of("Europe/London")
    private val hash = "d".repeat(64)
    private val monday = DayRow(LocalDate.of(2026, 11, 9), mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(5, 19),
        PrayerField.FAJR_JAMAAT to LocalTime.of(6, 40),
        PrayerField.DHUHR_BEGIN to LocalTime.of(11, 55),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 22),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 25),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 20),
        PrayerField.ISHA_JAMAAT to LocalTime.of(20, 0),
    ))
    private val sunday = DayRow(LocalDate.of(2026, 11, 8), mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(5, 17),
        PrayerField.FAJR_JAMAAT to LocalTime.of(6, 40),
        PrayerField.DHUHR_BEGIN to LocalTime.of(11, 55),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 24),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 27),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 21),
        PrayerField.ISHA_JAMAAT to LocalTime.of(18, 30),
    ))
    private val table = Timetable(listOf(sunday, monday), hash)

    @Test fun nextAndPreviousAreIndependentOfSelectedDate() {
        val now = Instant.parse("2026-11-08T22:00:00Z")
        val next = DashboardLogic.nextBeginning(table, zone, now)
        val previous = DashboardLogic.previousJamaat(table, zone, now)
        assertEquals(PrayerField.FAJR_BEGIN, next!!.event.field)
        assertEquals(LocalDate.of(2026, 11, 9), next.event.at.toLocalDate())
        assertEquals("05:19", DashboardLogic.displayTime(next.beginning, true))
        assertEquals(PrayerField.ISHA_JAMAAT, previous!!.event.field)
        assertEquals("18:30", DashboardLogic.displayTime(previous.jamaat, true))
        assertEquals("03:30:00", DashboardLogic.duration(previous.event.at.toInstant(), now, true))
    }

    @Test fun dateTabsNeverCalculatePrayerTimes() {
        val today = LocalDate.of(2026, 11, 8)
        assertEquals(today.minusDays(1), DashboardLogic.selectedDate(today, -1))
        assertEquals(today, DashboardLogic.selectedDate(today, 0))
        assertEquals(today.plusDays(1), DashboardLogic.selectedDate(today, 1))
        assertNull(DashboardLogic.rowForDate(table, today.minusDays(1)))
        assertThrows(IllegalArgumentException::class.java) { DashboardLogic.selectedDate(today, 2) }
    }

    @Test fun fridayMiddayIsLabelledJumuah() {
        val friday = DayRow(LocalDate.of(2026, 11, 6), mapOf(
            PrayerField.DHUHR_BEGIN to LocalTime.of(11, 54),
            PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 35),
        ))
        val line = DashboardLogic.lines(friday)[1]
        assertEquals("Jumu'ah", line.name)
        assertEquals("Jumu'ah", line.jamaatLabel)
        // The label changes, not the two values published by the mosque.
        assertEquals(LocalTime.of(11, 54), line.beginning)
        assertEquals(LocalTime.of(12, 35), line.jamaat)
        assertNull(DashboardLogic.lines(friday)[0].jamaat)
    }

    @Test fun fridayLiveSummaryUsesJumuahForBeginningAndPreviousJamaat() {
        val friday = DayRow(LocalDate.of(2026, 11, 6), mapOf(
            PrayerField.DHUHR_BEGIN to LocalTime.of(11, 54),
            PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 35),
        ))
        val fridayTable = Timetable(listOf(friday), hash)
        val next = DashboardLogic.nextBeginning(fridayTable, zone,
            Instant.parse("2026-11-06T11:53:00Z"))
        assertEquals(PrayerField.DHUHR_BEGIN, next?.event?.field)
        assertEquals("Jumu'ah", next?.name)
        assertEquals(LocalTime.of(11, 54), next?.beginning)
        assertEquals(LocalTime.of(12, 35), next?.jamaat)

        val previous = DashboardLogic.previousJamaat(fridayTable, zone,
            Instant.parse("2026-11-06T12:36:00Z"))
        assertEquals(PrayerField.JUMUAH_JAMAAT, previous?.event?.field)
        assertEquals("Jumu'ah", previous?.name)
    }

    @Test fun weekdayMiddayRemainsDhuhr() {
        val line = DashboardLogic.lines(monday)[1]
        assertEquals("Dhuhr", line.name)
        assertEquals("Jamaat", line.jamaatLabel)
        assertEquals(LocalTime.of(11, 55), line.beginning)
        assertEquals(LocalTime.of(13, 0), line.jamaat)

        val next = DashboardLogic.nextBeginning(table, zone,
            Instant.parse("2026-11-09T11:50:00Z"))
        assertEquals("Dhuhr", next?.name)
        val previous = DashboardLogic.previousJamaat(table, zone,
            Instant.parse("2026-11-09T13:01:00Z"))
        assertEquals("Dhuhr", previous?.name)
    }

    @Test fun missingTimesStayMissingEvenIfIftarFieldExists() {
        val row = DayRow(LocalDate.of(2026, 11, 8), mapOf(
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 24),
            PrayerField.IFTAR to LocalTime.of(16, 27),
        ))
        val maghrib = DashboardLogic.lines(row).single { it.name == "Maghrib" }
        assertEquals(LocalTime.of(16, 24), maghrib.beginning)
        assertNull(maghrib.jamaat)
        assertEquals("—", DashboardLogic.displayTime(maghrib.jamaat, true))
        assertEquals("—", DashboardLogic.displayTime(null, false))
    }

    @Test fun absentNextAndPreviousEventsDoNotCrossUnsupportedDays() {
        assertNull(DashboardLogic.nextBeginning(table, zone, Instant.parse("2027-01-01T00:00:00Z")))
        assertNull(DashboardLogic.previousJamaat(table, zone, Instant.parse("2027-01-01T00:00:00Z")))
    }

    @Test fun clockFormattingAndElapsedBoundaries() {
        assertEquals("1:00 pm", DashboardLogic.displayTime(LocalTime.of(13, 0), false))
        assertEquals("13:00", DashboardLogic.displayTime(LocalTime.of(13, 0), true))
        val now = Instant.parse("2026-11-08T12:00:00Z")
        assertEquals("00:00:00", DashboardLogic.duration(now, now, false))
        assertEquals("—", DashboardLogic.duration(now.plusSeconds(1), now, true))
    }

    @Test fun beginningBoundaryChangesHighlightedPrayerAtExactPublishedInstant() {
        val before = Instant.parse("2026-11-08T05:16:59Z")
        val at = before.plusSeconds(1)
        assertEquals(PrayerField.FAJR_BEGIN, DashboardLogic.nextBeginning(table, zone, before)?.event?.field)
        assertEquals(PrayerField.DHUHR_BEGIN, DashboardLogic.nextBeginning(table, zone, at)?.event?.field)
        assertEquals("00:00:01", DashboardLogic.duration(at, before, false))
        assertEquals("00:00:00", DashboardLogic.duration(at, at, false))
    }

    @Test fun jamaatBoundaryChangesPreviousAndSurvivesMidnight() {
        val before = Instant.parse("2026-11-08T06:39:59Z")
        val at = before.plusSeconds(1)
        assertNull(DashboardLogic.previousJamaat(table, zone, before))
        assertEquals(PrayerField.FAJR_JAMAAT,
            DashboardLogic.previousJamaat(table, zone, at)?.event?.field)
        assertEquals(PrayerField.ISHA_JAMAAT,
            DashboardLogic.previousJamaat(table, zone, Instant.parse("2026-11-09T00:00:00Z"))?.event?.field)
        assertEquals(PrayerField.FAJR_BEGIN,
            DashboardLogic.nextBeginning(table, zone, Instant.parse("2026-11-09T00:00:00Z"))?.event?.field)
    }

    @Test fun clockChangesRecomputeLiveEventsRatherThanHoldingOldCountdown() {
        val later = Instant.parse("2026-11-08T17:00:00Z")
        val earlier = Instant.parse("2026-11-08T16:20:00Z")
        assertEquals(PrayerField.ISHA_BEGIN, DashboardLogic.nextBeginning(table, zone, later)?.event?.field)
        assertEquals(PrayerField.MAGHRIB_BEGIN, DashboardLogic.nextBeginning(table, zone, earlier)?.event?.field)
        assertEquals(PrayerField.MAGHRIB_JAMAAT, DashboardLogic.previousJamaat(table, zone, later)?.event?.field)
        assertEquals(PrayerField.DHUHR_JAMAAT, DashboardLogic.previousJamaat(table, zone, earlier)?.event?.field)
    }

    @Test fun noRolloverPastApprovedCoverage() {
        assertNull(DashboardLogic.nextBeginning(table, zone, Instant.parse("2026-11-09T20:01:00Z")))
        assertNull(DashboardLogic.previousJamaat(table, zone, Instant.parse("2026-11-11T00:00:00Z")))
    }

    @Test fun fridayJumuahIsTheOnlyMiddayJamaatWhenBothColumnsExist() {
        val friday = DayRow(LocalDate.of(2026, 11, 6), mapOf(
            PrayerField.DHUHR_BEGIN to LocalTime.of(11, 54),
            PrayerField.DHUHR_JAMAAT to LocalTime.of(12, 10),
            PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 35),
        ))
        val fridayTable = Timetable(listOf(friday), hash)
        val before = Instant.parse("2026-11-06T12:00:00Z")
        assertEquals(PrayerField.JUMUAH_JAMAAT,
            PrayerEvents.next(fridayTable, zone, before, true)?.field)
        assertNull(DashboardLogic.previousJamaat(fridayTable, zone,
            Instant.parse("2026-11-06T12:15:00Z")))
        assertEquals(PrayerField.JUMUAH_JAMAAT,
            DashboardLogic.previousJamaat(fridayTable, zone,
                Instant.parse("2026-11-06T12:35:00Z"))?.event?.field)
    }

    @Test fun jumuahIsNeverShownAsAWeekdayCongregation() {
        val mondayRow = DayRow(LocalDate.of(2026, 11, 9), mapOf(
            PrayerField.DHUHR_BEGIN to LocalTime.of(11, 55),
            PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
            PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 35),
        ))
        val mondayTable = Timetable(listOf(mondayRow), hash)
        assertEquals(PrayerField.DHUHR_JAMAAT,
            PrayerEvents.next(mondayTable, zone,
                Instant.parse("2026-11-09T12:00:00Z"), true)?.field)
        assertNull(DashboardLogic.previousJamaat(mondayTable, zone,
            Instant.parse("2026-11-09T12:40:00Z")))
    }

    @Test fun fridayDhuhrJamaatRemainsAvailableWhenJumuahIsAbsent() {
        val friday = DayRow(LocalDate.of(2026, 11, 6), mapOf(
            PrayerField.DHUHR_BEGIN to LocalTime.of(11, 54),
            PrayerField.DHUHR_JAMAAT to LocalTime.of(12, 30),
        ))
        val fridayTable = Timetable(listOf(friday), hash)
        assertEquals(PrayerField.DHUHR_JAMAAT,
            PrayerEvents.next(fridayTable, zone,
                Instant.parse("2026-11-06T12:00:00Z"), true)?.field)
    }

    @Test fun responsivePlacementMatchesHomeAssistantSummaryPrinciples() {
        val placement = DashboardLogic::summaryPlacement
        assertEquals(DashboardLogic.SummaryArrangement.HIDDEN,
            DashboardLogic.summaryPlacement(380, DashboardLogic.Mode.STANDARD, false, false).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.COMPACT,
            DashboardLogic.summaryPlacement(380, DashboardLogic.Mode.COMPACT, true, true).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.STACKED,
            DashboardLogic.summaryPlacement(380, DashboardLogic.Mode.STANDARD, true, true).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.PAIRED,
            DashboardLogic.summaryPlacement(700, DashboardLogic.Mode.DETAILED, true, true).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.SINGLE,
            DashboardLogic.summaryPlacement(700, DashboardLogic.Mode.STANDARD, true, false).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.SINGLE,
            DashboardLogic.summaryPlacement(700, DashboardLogic.Mode.STANDARD, false, true).arrangement)
        assertTrue(DashboardLogic.summaryPlacement(380, DashboardLogic.Mode.DETAILED, false, true).timesOnRight)
        assertFalse(DashboardLogic.summaryPlacement(310, DashboardLogic.Mode.DETAILED, false, true).timesOnRight)
        assertFalse(DashboardLogic.summaryPlacement(700, DashboardLogic.Mode.DETAILED, true, true).timesOnRight)
    }

    @Test fun arrangementUsesContentWidthAndNotDeviceClassification() {
        assertEquals(DashboardLogic.SummaryArrangement.STACKED,
            DashboardLogic.summaryPlacement(619, DashboardLogic.Mode.STANDARD, true, true).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.PAIRED,
            DashboardLogic.summaryPlacement(620, DashboardLogic.Mode.STANDARD, true, true).arrangement)
        assertEquals(DashboardLogic.SummaryArrangement.COMPACT,
            DashboardLogic.summaryPlacement(800, DashboardLogic.Mode.COMPACT, true, true).arrangement)
    }

    @Test fun sunriseIsPlacedDirectlyBeneathFajrOnlyInDetailedMode() {
        assertEquals(DashboardLogic.SunrisePosition.FAJR_SUBROW,
            DashboardLogic.sunrisePosition(DashboardLogic.Mode.DETAILED))
        assertEquals(DashboardLogic.SunrisePosition.FOOTER,
            DashboardLogic.sunrisePosition(DashboardLogic.Mode.STANDARD))
        assertEquals(DashboardLogic.SunrisePosition.FOOTER,
            DashboardLogic.sunrisePosition(DashboardLogic.Mode.COMPACT))
        val withSunrise = DayRow(LocalDate.of(2026, 11, 8), mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(5, 17),
            PrayerField.FAJR_JAMAAT to LocalTime.of(6, 40),
            PrayerField.SUNRISE to LocalTime.of(7, 15),
        ))
        assertEquals("07:15", DashboardLogic.displayTime(withSunrise.times[PrayerField.SUNRISE], true))
        assertEquals("—", DashboardLogic.displayTime(sunday.times[PrayerField.SUNRISE], true))
        assertEquals(5, DashboardLogic.lines(withSunrise).size)
        assertEquals("Fajr", DashboardLogic.lines(withSunrise).first().name)
    }

}
