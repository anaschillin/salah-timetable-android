package io.github.anaschillin.salah.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Synthetic extracted-text tests: NEVER use these fictional times as a published timetable. */
class PublishedPdfLayoutsTest {
    private val hash = "b".repeat(64)
    private val weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val aAnnualHeader = "Date Day Hijri Sehri Ends Dawn Sunrise Istewa (Noon) Dhuhr Start Asr Start Sunset Esha Start Fajr Dhuhr/Jumu'ah Asr Maghrib (Iftaar) Esha"
    private val aMonthlyHeader = "Date Day Hijri Sehri Ends Dawn Sunrise Istewa (Noon) Dhuhr Start Asr Start Sunset Esha Start x Fajr Dhuhr / Jumu'ah Asr Maghrib (Iftaar) Esha"
    private val aValues = "5:00 5:07 7:00 12:05 12:12 3:15 6:17 8:11 6:05 1:45 4:20 6:22 9:07"
    private val bValues = listOf("5:00", "5:07", "6:05", "7:00", "12:05", "12:45", "3:15", "4:20", "6:17", "8:11", "9:07")
    private fun days(month: Int, year: Int) = (1..LocalDate.of(year, month, 1).lengthOfMonth()).map { n ->
        val d = LocalDate.of(year, month, n)
        "${n} ${weekdays[d.dayOfWeek.value-1]} ${(n+8)%30+1} $aValues"
    }
    internal fun aAnnual(year: Int = 2026): List<String> = listOf(
        "SALAH TIMETABLE\n$year\nSYNTHETIC DATA",
        "Contact details\nNo real mosque or times",
    ) + (1..12).map { m ->
        val title = Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        listOf("$title $year", "Dates Beginning / End Times Jamaat Times",
            if (m == 10) aAnnualHeader.removePrefix("Date ") else aAnnualHeader,
            *days(m, year).toTypedArray(),
            "Second Jumu'ah Khutbah will commence at 4:15pm").joinToString("\n")
    }
    private fun aMonthly(): List<String> = listOf(5,6).map { m ->
        val title = Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        listOf("*Hijri Date is subject to Moonsighting", aMonthlyHeader,
            *days(m, 2022).map { it.replace(" 6:05 1:45", " x 6:05 1:45") }.toTypedArray(),
            "$title 2022", "Dates Beginning / End Times Jamaat Times",
            "Second Jumu'ah Khutbah will commence at 4:15pm").joinToString("\n")
    }
    private fun bAnnual(): List<String> {
        val header0 = "DATE FAJR ZOHAR ASAR MAGRIB ISHA"
        val header1 = "DATE DAY ISLAMIC START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
        val headerS0 = "DATE SEHRI FAJR ZOHAR ASAR MAGRIB ISHA"
        val headerS1 = "DATE DAY ISLAMIC END START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
        val headerFeb = "DATE DAY ISLAMIC SEHRI START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
        val prelude = (1..9).map { "Fictional publication line $it" }
        val pages = (1..12).map { m ->
            val year = 2026
            val hasSehri = m in 2..5
            val headings = when (m) {
                2 -> listOf(header0, headerFeb)
                in 3..5 -> listOf(headerS0, headerS1)
                else -> listOf(header0, header1)
            }
            val title = "${Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH)} $year"
            val rows = (1..LocalDate.of(year, m, 1).lengthOfMonth()).map { n ->
                val day = LocalDate.of(year, m, n)
                val date = if (n > 1) "$n" else if (m == 5) "May ..." else "${day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} 1,..."
                "$date ${weekdays[day.dayOfWeek.value-1]} ${(n+10)%30+1} ${(if(hasSehri) bValues else bValues.drop(1)).joinToString(" ")}"
            }
            (prelude + headings + rows + listOf("www.fictional.example", "Contact Number: Fictional", "Email: fictional@example.com", "$title$title", "Please Visit on - https://www.fictional.example")).joinToString("\n")
        }
        return listOf("SYNTHETIC CALENDAR & TIMETABLE\n2026\nwww.fictional.example") + pages + listOf("Ramadhan Kareem 1447 AH\nwww.fictional.example\nRAMADHAN 2026")
    }
    @Test fun importsMosqueAAnnualWithFridaySplitAndAnnualCoverage() {
        val actual = PdfTimetableParser.parse(aAnnual(), hash)
        assertEquals("mosque_a_annual_v1", actual.layout)
        assertEquals(365, actual.rows.size)
        assertEquals("05:07", actual.rows.first().times[PrayerField.FAJR_BEGIN].toString())
        assertEquals("13:45", actual.rows.first().times[PrayerField.DHUHR_JAMAAT].toString())
        assertEquals("13:45", actual.rows[1].times[PrayerField.JUMUAH_JAMAAT].toString())
        assertNull(actual.rows[1].times[PrayerField.DHUHR_JAMAAT])
    }
    @Test fun importsMosqueAMonthlyAndKeepsOnlyPrintedDates() {
        val actual = PdfTimetableParser.parse(aMonthly(), hash)
        assertEquals("mosque_a_monthly_v1", actual.layout)
        assertEquals(61, actual.rows.size)
        assertEquals(LocalDate.of(2022, 5, 1), actual.start)
        assertEquals(LocalDate.of(2022, 6, 30), actual.end)
        assertEquals(0L, actual.missingDates)
    }
    @Test fun importsMosqueBAnnualWithoutInventingMaghribJamaat() {
        val actual = PdfTimetableParser.parse(bAnnual(), hash)
        assertEquals("mosque_b_annual_v1", actual.layout)
        assertEquals(365, actual.rows.size)
        assertNull(actual.rows.first().times[PrayerField.SEHRI_END])
        assertEquals("05:00", actual.rows[31].times[PrayerField.SEHRI_END].toString())
        assertNull(actual.rows.first().times[PrayerField.MAGHRIB_JAMAAT])
    }
    @Test fun knownFastingSpellingsPreserveEveryFieldInPrintedLayouts() {
        for (pages in listOf(nuneatonPdfBoxSourceOrder(), aMonthly(), bAnnual())) {
            val original = PdfTimetableParser.parse(pages, hash)
            val renamed = pages.map { it.replace("Sehri", "Suhoor").replace("SEHRI", "SUHOOR") }
            val imported = PdfTimetableParser.parse(renamed, hash)
            assertEquals(original.layout, imported.layout)
            assertEquals(original.rows, imported.rows)
            assertEquals("05:00", imported.rows.first { PrayerField.SEHRI_END in it.times }
                .times[PrayerField.SEHRI_END].toString())
        }
    }

    @Test fun fastingAliasesNeverPermitUnreviewedColumnPositionsOrNames() {
        for (pages in listOf(
            aAnnual().map { it.replace("Sehri Ends Dawn", "Dawn Suhoor Ends") },
            aMonthly().map { it.replace("Sehri Ends", "Suhoor Starts") },
            bAnnual().map { it.replace("SEHRI FAJR", "FAJR SUHOOR") }
        )) assertThrows(UnrecognisedTimetable::class.java) { PdfTimetableParser.parse(pages, hash) }
    }

    @Test fun rejectsCorruptMonthWithoutTimeGuessing() {
        val bad = aAnnual().toMutableList()
        bad[2] = bad[2].replace("1 Thu", "1 Wed")
        assertThrows(UnrecognisedTimetable::class.java) { PdfTimetableParser.parse(bad, hash) }
    }
    @Test fun rejectsUnknownTextLayout() {
        assertThrows(UnrecognisedTimetable::class.java) { PdfTimetableParser.parse(listOf("05:00 Fajr 18:30 Isha"), hash) }
    }
    @Test fun preservesGenericTextTableSupport() {
        val actual = PdfTimetableParser.parse(listOf("Date | Fajr Begin\n2026-11-08 | 05:45"), hash)
        assertEquals("generic-text-table-v1", actual.layout)
        assertEquals(1, actual.rows.size)
    }
    /** Synthetic calendar with Nuneaton 2026 PDFBox source-order headings. */
    private fun nuneatonPdfBoxSourceOrder(): List<String> =
        aAnnual().mapIndexed { index, page ->
            if (index < 2) page else {
                val month = index - 1
                val original = if (month == 10) aAnnualHeader.removePrefix("Date ") else aAnnualHeader
                val sourceHeader = listOf(
                    if (month == 10) "Day Hijri Sehri" else "Date Day Hijri Sehri",
                    "Ends", "Dawn Sunrise Istewa", "(Noon)", "Dhuhr", "Start",
                    "Asr", "Start", "Sunset Esha", "Start", "Fajr Dhuhr/",
                    "Jumu?ah", "Asr Maghrib", "(Iftaar)", "Esha",
                ).joinToString("\n")
                val restored = page.replace(original, sourceHeader)
                val secondDay = LocalDate.of(2026, month, 2)
                val prefix = "2 " + weekdays[secondDay.dayOfWeek.value - 1] + " 11 "
                restored.replace(
                    prefix + aValues,
                    prefix + aValues.replace(
                        "6:05 1:45 4:20 6:22 9:07",
                        listOf("?", "\"", "\"", "6:22", "\"").joinToString(" "),
                    ),
                )
            }
        }

    @Test fun nuneatonSourceOrderRecognisesAll365Dates() {
        val table = PdfTimetableParser.parse(nuneatonPdfBoxSourceOrder(), hash)
        assertEquals("mosque_a_annual_v1", table.layout)
        assertEquals(365, table.rows.size)
        assertEquals(0L, table.missingDates)
        assertEquals("06:05", table.rows[1].times[PrayerField.FAJR_JAMAAT].toString())
        assertEquals("13:45", table.rows[1].times[PrayerField.JUMUAH_JAMAAT].toString())
        assertEquals("21:07", table.rows[1].times[PrayerField.ISHA_JAMAAT].toString())
    }

    @Test fun unknownGlyphInBeginningColumnIsRejected() {
        val altered = nuneatonPdfBoxSourceOrder().toMutableList()
        altered[2] = altered[2].replace("2 Fri 11 5:00", "2 Fri 11 ?")
        assertThrows(UnrecognisedTimetable::class.java) { PdfTimetableParser.parse(altered, hash) }
    }

}
