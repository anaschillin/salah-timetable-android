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
        assertEquals("Jumu'ah", line.jamaatLabel)
        assertEquals(LocalTime.of(12, 35), line.jamaat)
        assertNull(DashboardLogic.lines(friday)[0].jamaat)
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
}
