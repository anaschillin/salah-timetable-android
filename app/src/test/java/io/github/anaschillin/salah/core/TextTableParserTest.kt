package io.github.anaschillin.salah.core

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TextTableParserTest {
    private val sha = "a".repeat(64)
    private val header = "Date | Fajr Begin | Fajr Jamaat | Sunrise | Dhuhr Begin | Dhuhr Jamaat | Asr Begin | Maghrib Begin | Isha Begin"
    private val first = "2026-11-08 | 05:40 | 06:05 | 07:20 | 12:00 | 12:45 | 14:30 | 16:30 | 18:20"
    private val second = "2026-11-09 | 05:42 | 06:05 | 07:22 | 12:00 | 12:45 | 14:28 | 16:28 | 18:20"
    private fun parse(text: String) = TextTableParser.parse(listOf(text), sha)

    @Test fun validTwoDayTable() {
        val table = parse(listOf("Salah Timetable", "Year 2026", header, first, second).joinToString("\n"))
        assertEquals(2, table.rows.size)
        assertEquals(0, table.missingDates)
        assertEquals(0, table.missingBeginnings)
        assertEquals("05:40", table.rows[0].times[PrayerField.FAJR_BEGIN].toString())
    }
    @Test fun rejectsAmbiguousHeading() {
        assertThrows(UnrecognisedTimetable::class.java) {
            parse("Date | Fajr\n2026-11-08 | 05:40")
        }
    }
    @Test fun rejectsUnorderedDates() {
        assertThrows(UnrecognisedTimetable::class.java) {
            parse(listOf(header, second, first).joinToString("\n"))
        }
    }
    @Test fun rejectsImpossibleClockTimes() {
        assertThrows(UnrecognisedTimetable::class.java) {
            parse(listOf(header, first.replace("05:40", "25:40")).joinToString("\n"))
        }
    }
    @Test fun rejectsScannedPagePlaceholder() {
        assertThrows(UnrecognisedTimetable::class.java) { parse(" ") }
    }
    @Test fun noInventedMissingCells() {
        val missing = parse("Date | Fajr Begin | Isha Begin\n2026-11-08 | - | 18:20")
        assertNull(missing.rows[0].times[PrayerField.FAJR_BEGIN])
        assertEquals(4, missing.missingBeginnings)
    }
    @Test fun respectsTimezoneAndExactBoundaries() {
        val table = parse(listOf(header, first, second).joinToString("\n"))
        val zone = ZoneId.of("Europe/London")
        val next = PrayerEvents.next(table, zone, Instant.parse("2026-11-08T05:39:00Z"), false)
        assertEquals(PrayerField.FAJR_BEGIN, next?.field)
        assertEquals("00:01:00", next?.countdown(Instant.parse("2026-11-08T05:39:00Z")))
        val after = PrayerEvents.next(table, zone, Instant.parse("2026-11-08T05:40:00Z"), false)
        assertEquals(PrayerField.DHUHR_BEGIN, after?.field)
    }
    @Test fun doesNotJumpOverMissingDays() {
        val table = parse("Date | Fajr Begin\n2026-11-12 | 05:45")
        assertNull(PrayerEvents.next(table, ZoneId.of("Europe/London"), Instant.parse("2026-11-08T00:00:00Z"), false))
    }
    @Test fun explicitKhutbahIsPreservedButNeverTreatedAsPrayerBeginning() {
        val t = parse("Date | Dhuhr Begin | Jumuah Khutbah | Jumuah Jamaat\n2026-12-25 | 12:11 | 12:25 | 12:35")
        assertEquals("12:25", t.rows.single().times[PrayerField.JUMUAH_KHUTBAH].toString())
        assertNull(PrayerEvents.next(t, ZoneId.of("Europe/London"), Instant.parse("2026-12-25T12:12:00Z"), false))
        assertEquals(PrayerField.JUMUAH_JAMAAT, PrayerEvents.next(t, ZoneId.of("Europe/London"), Instant.parse("2026-12-25T12:12:00Z"), true)?.field)
    }
}
