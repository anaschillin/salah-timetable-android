package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class WidgetSnapshotTest {
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 12, 24)
    private val table = Timetable(listOf(
        DayRow(date, mapOf(
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(16, 0),
            PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 10),
            PrayerField.ISHA_BEGIN to LocalTime.of(18, 0))),
        DayRow(date.plusDays(1), mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(6, 0),
            PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0)))
    ), "test")

    @Test fun snapshotUsesIndependentPublishedUpcomingEventsAndHonours12HourPreference() {
        val snap = WidgetSnapshot.create(table, "Test Masjid", zone,
            Instant.parse("2026-12-24T16:05:00Z"), false)
        assertEquals("Test Masjid", snap.mosque)
        assertEquals(5, snap.rows.size)
        assertTrue(snap.nextSalah.startsWith("Isha"))
        assertTrue(snap.nextJamaat.startsWith("Maghrib"))
        assertTrue(snap.nextJamaat.endsWith("4:10 pm"))
        assertEquals("Maghrib · 4:10 pm", snap.compactNextJamaat)
        assertEquals(WidgetSnapshot.EventDisplay("Maghrib", "4:10 pm", null), snap.jamaatDisplay)
        assertEquals("4:00 pm", snap.rows.first { it.name == "Maghrib" }.beginning)
        assertEquals("—", snap.rows.first { it.name == "Asr" }.jamaat)
        assertTrue(snap.updated.contains("4:05 pm"))
        assertEquals(WidgetSnapshot.RowState.NEXT_JAMAAT, snap.rows.first { it.name == "Maghrib" }.state)
        assertEquals(WidgetSnapshot.RowState.NORMAL, snap.rows.first { it.name == "Isha" }.state)
    }

    @Test fun snapshotShowsNextDayWithExplicitDateAndRefreshStamp() {
        val snap = WidgetSnapshot.create(table, "Test Masjid", zone,
            Instant.parse("2026-12-24T23:00:00Z"), true)
        assertEquals("Thu 24 Dec", snap.date)
        assertEquals("Fajr · Fri 25 Dec 06:00", snap.nextSalah)
        assertEquals("Fajr · Fri 25 Dec 07:00", snap.nextJamaat)
        assertEquals("Fajr · 07:00\nFri 25 Dec", snap.compactNextJamaat)
        assertEquals(WidgetSnapshot.EventDisplay("Fajr", "07:00", "Fri 25 Dec"), snap.jamaatDisplay)
        assertTrue(snap.updated.contains("23:00"))
        assertEquals(WidgetSnapshot.RowState.PAST, snap.rows.first { it.name == "Maghrib" }.state)
        assertTrue(snap.rows.none { it.state == WidgetSnapshot.RowState.NEXT_JAMAAT })
        assertEquals(WidgetSnapshot.RowState.NORMAL, snap.rows.first { it.name == "Isha" }.state)
    }

    @Test fun emptyAndOutOfCoverageStatesNeverInventTimes() {
        val now = Instant.parse("2026-12-26T09:00:00Z")
        val snap = WidgetSnapshot.create(table, "Test Masjid", zone, now, true)
        assertTrue(snap.rows.isEmpty())
        assertEquals("—", snap.nextSalah)
        assertEquals("—", snap.nextJamaat)
        assertEquals("No approved times for this date", snap.status)
        val empty = WidgetSnapshot.create(null, null, null, now, true)
        assertEquals("Import a mosque timetable", empty.status)
        assertTrue(empty.rows.isEmpty())
        assertEquals("—", empty.nextSalah)
    }

    @Test fun masjidTimezoneDeterminesTheDisplayedCivilDate() {
        val snap = WidgetSnapshot.create(table, "Test Masjid", ZoneId.of("Asia/Dubai"),
            Instant.parse("2026-12-23T21:00:00Z"), true)
        assertEquals("Thu 24 Dec", snap.date)
        assertTrue(snap.updated.contains("01:00"))
    }
    @Test fun jamaatBoundaryDimsPassedRowAndRollsToApprovedTomorrowAfterIsha() {
        val full = Timetable(listOf(
            DayRow(date, mapOf(PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
                PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))),
            DayRow(date.plusDays(1), mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
                PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.SUNRISE to LocalTime.of(8, 20),
                PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11), PrayerField.JUMUAH_KHUTBAH to LocalTime.of(12, 25),
                PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 35)))
        ), "test")
        val pre = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-24T06:59:00Z"), true)
        assertEquals(Instant.parse("2026-12-24T07:00:00Z"), pre.jamaatTarget)
        assertEquals(Instant.parse("2026-12-24T07:00:00Z"), WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T06:42:01Z"), true).jamaatTarget)
        assertEquals(Instant.parse("2026-12-24T07:00:00Z"), WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T06:00:00Z"), true).jamaatTarget)
        assertEquals(Instant.parse("2026-12-24T07:00:00Z"), WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T05:35:00Z"), true).jamaatTarget)
        val passed = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-24T07:00:00Z"), true)
        assertEquals(WidgetSnapshot.RowState.PAST, passed.rows.first().state)
        assertEquals(WidgetSnapshot.RowState.NEXT_JAMAAT, passed.rows.last().state)
        val evening = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-24T18:15:00Z"), true)
        assertEquals("Thu 24 Dec", evening.date)
        assertEquals("Fri 25 Dec", evening.dailyDate)
        assertEquals(WidgetSnapshot.RowState.NEXT_JAMAAT, evening.rows.first().state)
        assertEquals("Sunrise 08:20", evening.rows.first().context)
        assertEquals("Khutbah 12:25", evening.rows[1].context)
        assertEquals("12:35", evening.rows[1].jamaat)
        assertEquals(Instant.parse("2026-12-25T07:00:00Z"), evening.jamaatTarget)
        assertEquals(Instant.parse("2026-12-25T06:08:00Z"), evening.beginningTarget)
        assertEquals(Instant.parse("2026-12-25T00:00:00Z"), evening.nextBoundary)
        assertEquals(Instant.parse("2026-12-24T18:30:00Z"), evening.nextRefresh(Instant.parse("2026-12-24T18:15:00Z"), true))
        assertEquals(evening.nextBoundary, evening.nextRefresh(Instant.parse("2026-12-24T18:15:00Z")))
        val friday = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-25T12:12:00Z"), true)
        assertEquals("Jumu'ah", friday.jamaatDisplay?.name)
        assertNull(friday.salahDisplay) // Khutbah is contextual, never a prayer beginning.
    }
    @Test fun missingTomorrowDoesNotHighlightInventedFajrAndFailureIsStale() {
        val one = Timetable(listOf(DayRow(date, mapOf(PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15)))), "test")
        val now = Instant.parse("2026-12-24T18:15:00Z")
        val snap = WidgetSnapshot.create(one, "Test", zone, now, true)
        assertEquals(snap.date, snap.dailyDate)
        assertNull(snap.jamaatTarget)
        assertEquals(WidgetSnapshot.RowState.PAST, snap.rows.last().state)
        assertTrue(WidgetSnapshot.create(null, null, null, now, true, loadFailed = true).stale)
    }
    @Test fun mosqueWidgetUsesIndependentFocusAndQuarterHourRefresh() {
        val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
            PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.ASR_BEGIN to LocalTime.of(14, 9),
            PrayerField.ASR_JAMAAT to LocalTime.of(15, 0), PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 55),
            PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
        val full = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times)), "timeline")
        val now = Instant.parse("2026-12-24T14:55:00Z")
        val snap = WidgetSnapshot.create(full, "Test", zone, now, false)
        val model = requireNotNull(snap.mosqueWidget)
        assertEquals("Maghrib", model.beginning.next?.name)
        assertEquals("Asr", model.jamaat.next?.name)
        assertEquals(Instant.parse("2026-12-24T15:00:00Z"), snap.nextRefresh(now, true))
        val early = Instant.parse("2026-12-24T09:00:00Z")
        val earlySnap = WidgetSnapshot.create(full, "Test", zone, early, true)
        assertEquals(Instant.parse("2026-12-24T09:15:00Z"), earlySnap.nextRefresh(early, true))
        assertEquals(earlySnap.nextBoundary, earlySnap.nextRefresh(early))
        val later = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-24T20:00:00Z"), true)
        assertTrue(later.mosqueWidget!!.jamaat.tomorrow)
        assertEquals("Fajr", later.mosqueWidget!!.jamaat.next?.name)
        assertNull(WidgetSnapshot.create(null, null, null, now, true, loadFailed = true).mosqueWidget)
    }
}
