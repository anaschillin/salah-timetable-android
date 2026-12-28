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
        assertEquals("1 min", pre.jamaatCountdown)
        assertEquals("18 min", WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T06:42:01Z"), true).jamaatCountdown)
        assertEquals("1 h", WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T06:00:00Z"), true).jamaatCountdown)
        assertEquals("1 h 25 min", WidgetSnapshot.create(full, "Test", zone,
            Instant.parse("2026-12-24T05:35:00Z"), true).jamaatCountdown)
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
        assertEquals("12 h 45 min", evening.jamaatCountdown)
        assertEquals(Instant.parse("2026-12-25T00:00:00Z"), evening.nextBoundary)
        assertEquals(Instant.parse("2026-12-24T18:16:00Z"), evening.nextRefresh(Instant.parse("2026-12-24T18:15:00Z"), true, true))
        assertEquals(evening.nextBoundary, evening.nextRefresh(Instant.parse("2026-12-24T18:15:00Z"), false, true))
        val friday = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-25T12:12:00Z"), true)
        assertEquals("Jumu'ah", friday.jamaatDisplay?.name)
        assertNull(friday.salahDisplay) // Khutbah is contextual, never a prayer beginning.
    }
    @Test fun missingTomorrowDoesNotHighlightInventedFajrAndFailureIsStale() {
        val one = Timetable(listOf(DayRow(date, mapOf(PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15)))), "test")
        val now = Instant.parse("2026-12-24T18:15:00Z")
        val snap = WidgetSnapshot.create(one, "Test", zone, now, true)
        assertEquals(snap.date, snap.dailyDate)
        assertNull(snap.jamaatCountdown)
        assertEquals(WidgetSnapshot.RowState.PAST, snap.rows.last().state)
        assertTrue(WidgetSnapshot.create(null, null, null, now, true, loadFailed = true).stale)
    }
    @Test fun timelineUsesTodaysIndependentEventsAndDoesNotPretendTomorrowIsLive() {
        val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
            PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.ASR_BEGIN to LocalTime.of(14, 9),
            PrayerField.ASR_JAMAAT to LocalTime.of(15, 0), PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 55),
            PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
        val full = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times)), "timeline")
        val now = Instant.parse("2026-12-24T14:55:00Z")
        val snap = WidgetSnapshot.create(full, "Test", zone, now, false)
        val rail = requireNotNull(snap.timeline)
        assertEquals(date, rail.day.date)
        assertFalse(rail.use24Hour)
        assertEquals("Maghrib", rail.day.beginning.points.single { it.state == PrayerTimeline.State.NEXT }.name)
        assertEquals("Asr", rail.day.jamaat.points.single { it.state == PrayerTimeline.State.NEXT }.name)
        assertEquals(14.916667f / 24f, rail.nowFraction!!, .0001f)
        assertEquals("1 h", snap.salahCountdown)
        assertEquals("5 min", snap.jamaatCountdown)
        val later = WidgetSnapshot.create(full, "Test", zone, Instant.parse("2026-12-24T20:00:00Z"), true)
        assertEquals("Fri 25 Dec", later.dailyDate)
        assertEquals(date, later.timeline?.day?.date)
        assertTrue(later.timeline!!.day.jamaat.points.none { it.state == PrayerTimeline.State.NEXT })
        assertEquals("Fri 25 Dec", later.jamaatDisplay?.date)
        assertNull(WidgetSnapshot.create(null, null, null, now, true, loadFailed = true).timeline)
    }

    @Test fun timelineBeginningOnlyCanRequestMinuteRefreshWithoutAnyJamaat() {
        val source = Timetable(listOf(DayRow(date, mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 30)))), "test")
        val now = Instant.parse("2026-12-24T06:00:00Z")
        val snap = WidgetSnapshot.create(source, "Test", zone, now, true)
        assertNull(snap.jamaatCountdown)
        assertEquals("30 min", snap.salahCountdown)
        assertEquals(Instant.parse("2026-12-24T06:01:00Z"), snap.nextRefresh(now, true, false, true))
        assertEquals(snap.nextBoundary, snap.nextRefresh(now, false, false, true))
        assertEquals(snap.nextBoundary, snap.nextRefresh(now, true, false, false))
    }
}
