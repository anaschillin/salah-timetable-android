package io.github.anaschillin.salah.core

import org.junit.Assert.*
import org.junit.Test

class PrayerOrderTest {
    private val hash = "b".repeat(64)
    private fun parse(headers: String, row: String) =
        PdfTimetableParser.parse(listOf("Date | $headers\n2026-12-31 | $row"), hash)

    private fun rejected(headers: String, row: String): String {
        val error = assertThrows(UnrecognisedTimetable::class.java) { parse(headers, row) }
        val message = requireNotNull(error.message)
        assertTrue(message, message.contains("2026-12-31"))
        return message
    }

    @Test fun invalidLastRowRejectsEntireFileWithActionableError() {
        val pages = listOf("Date | Dhuhr Begin | Asr Begin\n2026-12-30 | 12:10 | 14:15",
            "Date | Dhuhr Begin | Asr Begin\n2026-12-31 | 12:10 | 02:00")
        for (parser in listOf(TextTableParser::parse, PdfTimetableParser::parse)) {
            val message = assertThrows(UnrecognisedTimetable::class.java) { parser(pages, hash) }.message!!
            for (value in listOf("2026-12-31", "Dhuhr begins", "12:10", "Asr begins", "02:00")) {
                assertTrue(message, message.contains(value))
            }
        }
        rejected("Fajr Begin | Sunrise | Dhuhr Begin | Asr Begin | Maghrib Begin | Isha Begin",
            "06:00 | 07:20 | 15:30 | 12:10 | 16:30 | 18:15")
    }

    @Test fun strictBoundariesRejectTiesIncludingAcrossGaps() {
        val beginnings = listOf("Fajr Begin", "Sunrise", "Dhuhr Begin", "Asr Begin", "Maghrib Begin", "Isha Begin")
        val strict = beginnings.zipWithNext() + listOf(
            "Dhuhr Jamaat" to "Maghrib Begin", "Jumuah Jamaat" to "Maghrib Begin",
            "Asr Jamaat" to "Maghrib Begin", "Maghrib Jamaat" to "Isha Begin")
        for ((a, b) in strict) {
            parse("$a | $b", "13:00 | 13:01")
            rejected("$a | $b", "13:00 | 13:00")
            rejected("$a | $b", "13:01 | 13:00")
        }
        rejected("Fajr Begin | Sunrise | Asr Begin", "06:12 | - | 06:11")
        rejected("Maghrib Begin | Sunrise", "16:00 | 16:30")
    }

    @Test fun inclusiveBoundariesAndNoExtraOrdering() {
        for ((a, b) in listOf("Sehri End" to "Fajr Begin", "Fajr Begin" to "Fajr Jamaat",
            "Fajr Jamaat" to "Sunrise", "Dhuhr Begin" to "Dhuhr Jamaat",
            "Dhuhr Begin" to "Jumuah Jamaat", "Asr Begin" to "Asr Jamaat",
            "Maghrib Begin" to "Maghrib Jamaat", "Isha Begin" to "Isha Jamaat")) {
            parse("$a | $b", "13:00 | 13:00")
            rejected("$a | $b", "13:01 | 13:00")
        }
        parse("Dhuhr Begin | Dhuhr Jamaat | Asr Begin | Maghrib Begin | Iftar | Khutbah",
            "12:05 | 14:45 | 14:10 | 16:08 | 12:00 | 11:55")
        parse("Fajr Begin | Sunrise | Dhuhr Begin | Asr Begin | Maghrib Begin | Isha Begin",
            "06:00 | 07:20 | 12:10 | 14:15 | 16:30 | 18:15")
    }

    @Test fun preNoonIshaIsRejectedEvenWithoutOtherFields() {
        for (field in listOf("Isha Begin", "Isha Jamaat")) {
            for (invalid in listOf("00:00", "00:15", "02:00", "11:59")) {
                val message = rejected(field, invalid)
                assertTrue(message, message.contains("Isha after midnight is not supported yet"))
                assertTrue(message, message.contains(invalid) && message.contains("12:00"))
            }
            parse(field, "12:00")
        }
        val message = rejected("Isha Begin | Isha Jamaat", "22:15 | 00:15")
        assertTrue(message, message.contains("22:15") && message.contains("00:15"))
    }
}
