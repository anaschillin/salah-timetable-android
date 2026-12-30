package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MosqueWidgetModelTest {
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 12, 28)
    private val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 9),
        PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 12),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0), PrayerField.ASR_BEGIN to LocalTime.of(14, 12),
        PrayerField.ASR_JAMAAT to LocalTime.of(15, 0), PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 58),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 1), PrayerField.ISHA_BEGIN to LocalTime.of(18, 6),
        PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private fun model(time: String, rows: List<DayRow> = listOf(DayRow(date, times),
        DayRow(date.plusDays(1), times))) =
        MosqueWidgetModel.create(Timetable(rows, "synthetic"), zone, Instant.parse("2026-12-28T${time}:00Z"), true)

    @Test fun exactOwnerExamples() {
        val early = model("00:59").jamaat
        assertEquals(0, early.nextIndex)
        assertEquals("Fajr Jamaat 07:00", early.headline)
        assertEquals("Fajr begins 06:09", early.subline)
        assertEquals(Duration.ofMinutes(361), Duration.between(early.now, early.next!!.jamaatAt))
        assertEquals(listOf(null, "6h", "2h", "1h 1m", "2h 14m"), early.gapLabels)
        assertEquals(59f / 420f, early.progress!!, .0001f)
        val between = model("06:30")
        assertEquals("Fajr began 06:09", between.jamaat.subline)
        assertEquals(1, between.beginning.nextIndex)
        assertEquals(1, model("07:00").jamaat.nextIndex)
        assertEquals(1, model("07:01").jamaat.nextIndex)
        val evening = model("18:16").jamaat
        assertTrue(evening.tomorrow)
        assertEquals(date.plusDays(1), evening.date)
        assertEquals(0, evening.nextIndex)
        assertEquals("Fajr Jamaat 07:00", evening.headline)
        assertTrue(evening.progress!! > 0f)
    }
    @Test fun missingCoverageNeverShowsOldRows() {
        val source = listOf(DayRow(date, times))
        assertFalse(model("18:16", source).jamaat.valid)
        assertTrue(model("18:16", source).jamaat.cells.isEmpty())
        assertFalse(model("00:59", listOf(DayRow(date.plusDays(1), times))).jamaat.valid)
    }
    @Test fun fridayUsesExplicitJumuahAndMissingIntervalsAreNotInvented() {
        val friday = date.minusDays(3)
        val row = DayRow(friday, times - PrayerField.ASR_JAMAAT +
            (PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45)))
        val d = MosqueWidgetModel.create(Timetable(listOf(row), "synthetic"), zone,
            Instant.parse("2026-12-25T12:15:00Z"), true).jamaat
        assertEquals("Jumu'ah", d.cells[1].name)
        assertEquals("12:45", d.cells[1].jamaat)
        assertNull(d.gapLabels[2])
        assertNull(d.gapLabels[3])
        assertEquals("—", d.cells[2].jamaat)
    }
    @Test fun countdownTargetsPreserveExactDurationsAtFormerRoundingBoundaries() {
        val fajr = Instant.parse("2026-12-28T07:00:00Z")
        val table = Timetable(listOf(DayRow(date, times)), "test")
        for (minutes in listOf(4L, 5L, 8L, 89L, 90L, 361L)) {
            val at = fajr.minusSeconds(minutes * 60)
            val live = MosqueWidgetModel.create(table, zone, at, true).jamaat
            assertEquals(fajr, live.next!!.jamaatAt)
            assertEquals(Duration.ofMinutes(minutes), Duration.between(live.now, live.next!!.jamaatAt))
            assertEquals(fajr, WidgetSnapshot.create(table, "Test", zone, at, true).jamaatTarget)
        }
    }
}
