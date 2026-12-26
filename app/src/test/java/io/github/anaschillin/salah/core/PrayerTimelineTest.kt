package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class PrayerTimelineTest {
    private val zone = ZoneId.of("Europe/London")
    private val friday = LocalDate.of(2026, 12, 25)
    private val row = DayRow(friday, mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 9),
        PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 11),
        PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 57),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 4),
        PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15),
        PrayerField.SUNRISE to LocalTime.of(8, 16),
    ))
    private val tomorrow = row.copy(date = friday.plusDays(1))
    private val table = Timetable(listOf(row, tomorrow), "fixture")
    private fun day(selected: DayRow, now: Instant, source: Timetable = table) =
        PrayerTimeline.forDay(selected, zone, now, DashboardLogic.liveSummary(source, zone, now))

    @Test fun elapsedAndNextAreIndependentOfEachOther() {
        val now = Instant.parse("2026-12-25T14:55:00Z")
        val model = day(row, now)
        assertEquals(PrayerTimeline.State.ELAPSED, model.beginning.points[2].state)
        assertEquals("Maghrib", model.beginning.points.single { it.state == PrayerTimeline.State.NEXT }.name)
        assertEquals("Asr", model.jamaat.points.single { it.state == PrayerTimeline.State.NEXT }.name)
        assertEquals(14.916667f / 24f, model.nowFraction(now)!!, .0001f)
        assertEquals(15f / 24f, model.jamaat.points[2].fraction!!, .0001f)
        assertEquals(2, model.lanes(PrayerTimeline.Focus.BOTH).size)
        assertEquals(listOf(model.jamaat), model.lanes(PrayerTimeline.Focus.JAMAAT))
        assertEquals(listOf(model.beginning), model.lanes(PrayerTimeline.Focus.BEGINNING))
    }

    @Test fun fridayUsesOnlyPublishedJumuahAndSunriseIsNotAPrayer() {
        val model = day(row, Instant.parse("2026-12-25T12:30:00Z"))
        val midday = model.jamaat.points[1]
        assertEquals("Jumu'ah", midday.name)
        assertEquals(PrayerField.JUMUAH_JAMAAT, midday.field)
        assertEquals(LocalTime.of(12, 45), midday.publishedTime)
        assertEquals(PrayerTimeline.State.NEXT, midday.state)
        assertEquals(5, model.beginning.points.size)
        assertEquals(5, model.jamaat.points.size)
        val fallback = row.copy(times = row.times - PrayerField.JUMUAH_JAMAAT)
        assertEquals(PrayerField.DHUHR_JAMAAT,
            day(fallback, Instant.parse("2026-12-25T12:30:00Z"), Timetable(listOf(fallback), "fixture")).jamaat.points[1].field)
    }

    @Test fun tomorrowRolloverDoesNotHighlightADifferentDate() {
        val now = Instant.parse("2026-12-25T20:00:00Z")
        val today = day(row, now)
        assertTrue(today.jamaat.points.all { it.state == PrayerTimeline.State.ELAPSED })
        val future = day(tomorrow, now)
        assertNull(future.nowFraction(now))
        assertTrue(future.jamaat.points.all { it.state == PrayerTimeline.State.SCHEDULED })
        val yesterday = day(row, Instant.parse("2026-12-26T05:00:00Z"))
        assertNull(yesterday.nowFraction(now))
        assertTrue(yesterday.beginning.points.all { it.state == PrayerTimeline.State.SCHEDULED })
    }

    @Test fun missingValuesAreNotPlottedAndExactEventsBecomeElapsed() {
        val incomplete = row.copy(times = row.times - PrayerField.MAGHRIB_BEGIN)
        val now = Instant.parse("2026-12-25T15:00:00Z")
        val model = day(incomplete, now, Timetable(listOf(incomplete), "fixture"))
        assertEquals(PrayerTimeline.State.MISSING, model.beginning.points[3].state)
        assertNull(model.beginning.points[3].fraction)
        assertEquals(PrayerTimeline.State.ELAPSED, model.jamaat.points[2].state)
        assertEquals("Maghrib", model.jamaat.points.single { it.state == PrayerTimeline.State.NEXT }.name)
    }

    @Test fun daylightSavingDaysHaveCorrectDurationAndAmbiguousTimesAreUnplotted() {
        for ((date, hours) in listOf(LocalDate.of(2026, 3, 29) to 23, LocalDate.of(2026, 10, 25) to 25)) {
            val dst = DayRow(date, mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(1, 30),
                PrayerField.DHUHR_BEGIN to LocalTime.NOON))
            val now = date.atStartOfDay(zone).toInstant()
            val model = day(dst, now, Timetable(listOf(dst), "fixture"))
            assertEquals(hours * 3600L, model.end.epochSecond - model.start.epochSecond)
            assertEquals(PrayerTimeline.State.UNRESOLVED, model.beginning.points[0].state)
            assertEquals(LocalTime.of(1, 30), model.beginning.points[0].publishedTime)
            assertNull(model.beginning.points[0].fraction)
            val noonFraction = (LocalTime.NOON.atDate(date).atZone(zone).toInstant().epochSecond -
                model.start.epochSecond).toFloat() / (hours * 3600)
            assertEquals(noonFraction, model.beginning.points[1].fraction!!, .00001f)
        }
    }
}
