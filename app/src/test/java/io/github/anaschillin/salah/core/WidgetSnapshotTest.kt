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
}
