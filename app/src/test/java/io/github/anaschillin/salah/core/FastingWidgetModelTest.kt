package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class FastingWidgetModelTest {
    private val date = LocalDate.of(2026, 12, 31)
    private val zone = ZoneId.of("Europe/London")
    private val today = DayRow(date, mapOf(
        PrayerField.SEHRI_END to LocalTime.of(6, 1), PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 0), PrayerField.IFTAR to LocalTime.of(16, 3),
        PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 8)))
    private val tomorrow = DayRow(date.plusDays(1), mapOf(
        PrayerField.SEHRI_END to LocalTime.of(6, 2), PrayerField.IFTAR to LocalTime.of(16, 4)))
    private val table = Timetable.fromDatabase(listOf(today, tomorrow),
        listOf(today, tomorrow).associate { it.date.year to YearSource("a".repeat(64), "pdf", "test") })

    private fun at(time: String) = Instant.parse("2026-12-31T" + time + "Z")
    private fun snapshot(now: Instant) = WidgetSnapshot.create(table, "Sample Mosque", zone, now, true)

    @Test fun onlyPlacedFastingWidgetsAddSuhoorAndIftarBoundariesToTheSharedAlarm() {
        val before = at("06:00:59")
        val snap = snapshot(before)
        assertEquals(at("06:08:00"), snap.nextRefresh(before))
        assertEquals(at("06:01:00"), snap.nextRefresh(before, fastingWidgetPlaced = true))
        assertEquals(PrayerField.SEHRI_END, snap.fasting?.next)
        val start = snapshot(at("06:01:00"))
        assertEquals(PrayerField.IFTAR, start.fasting?.next)
        assertEquals(at("16:03:00"), start.fasting?.target)
        val sunset = at("16:00:00")
        assertEquals(at("16:03:00"), snapshot(sunset).nextRefresh(sunset, fastingWidgetPlaced = true))
        assertEquals(at("16:08:00"), snapshot(sunset).nextRefresh(sunset))
    }

    @Test fun iftarAdvancesTheWholePairAcrossYearsAndMidnightRestoresTheCurrentDate() {
        val before = requireNotNull(snapshot(at("16:02:59")).fasting)
        assertEquals("06:01", before.suhoor)
        assertEquals("16:03", before.iftar)
        assertFalse(before.tomorrow)
        val evening = at("16:03:00")
        val snap = snapshot(evening)
        val next = requireNotNull(snap.fasting)
        assertTrue(next.tomorrow)
        assertEquals("1 Jan", next.date)
        assertEquals("06:02", next.suhoor)
        assertEquals("16:04", next.iftar)
        assertEquals(Instant.parse("2027-01-01T06:02:00Z"), next.target)
        val midnight = Instant.parse("2027-01-01T00:00:00Z")
        val jamaat = at("16:08:00")
        assertEquals(jamaat, snap.nextRefresh(evening, fastingWidgetPlaced = true))
        assertEquals(midnight, snapshot(jamaat).nextRefresh(jamaat, fastingWidgetPlaced = true))
        assertEquals(next.copy(tomorrow = false), snapshot(midnight).fasting)
    }

    @Test fun missingValuesNeverUseFajrOrJamaatAndOnlyMaghribBeginningCanStandInForIftar() {
        val row = today.copy(times = today.times - PrayerField.SEHRI_END - PrayerField.IFTAR)
        val morning = at("04:00:00")
        val times = FastingWidgetModel.create(row, tomorrow, zone, morning, true)
        assertEquals("—", times.suhoor)
        assertEquals("16:00", times.iftar)
        assertTrue(times.usesMaghrib)
        assertEquals(at("16:00:00"), times.target)
        val missing = FastingWidgetModel.create(row.copy(times = row.times - PrayerField.MAGHRIB_BEGIN),
            tomorrow, zone, at("20:00:00"), true)
        assertEquals("—", missing.iftar)
        assertNull(missing.target)
        assertFalse(missing.tomorrow)
    }

    @Test fun gapsAndEmptyTomorrowStayOnTodaysFinalPairWithoutAnOverdueTarget() {
        for (row in listOf(null, tomorrow.copy(date = date.plusDays(2)),
            tomorrow.copy(times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 0))))) {
            val times = FastingWidgetModel.create(today, row, zone, at("18:00:00"), true)
            assertFalse(times.tomorrow)
            assertEquals("16:03", times.iftar)
            assertNull(times.target)
            assertNull(times.next)
        }
    }

    @Test fun mosqueLocalDateAndUniqueInstantsControlTargets() {
        val now = Instant.parse("2026-12-31T23:00:00Z")
        val ahead = WidgetSnapshot.create(table, "Sample Mosque", ZoneId.of("Asia/Kolkata"), now, true)
        assertEquals("1 Jan", ahead.fasting?.date)
        assertEquals(Instant.parse("2027-01-01T00:32:00Z"), ahead.fasting?.target)
        for (date in listOf(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 10, 25))) {
            val row = DayRow(date, mapOf(PrayerField.SEHRI_END to LocalTime.of(1, 30)))
            val model = FastingWidgetModel.create(row, null, zone, date.atStartOfDay(zone).toInstant(), true)
            assertEquals("01:30", model.suhoor)
            assertNull(model.target)
        }
    }
}
