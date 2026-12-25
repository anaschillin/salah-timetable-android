package io.github.anaschillin.salah.core

import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

class UnrecognisedTimetable(message: String) : IllegalArgumentException(message)

/**
 * Strict generic adapter for explicit ISO-date PDF text tables only.
 * It intentionally does not claim compatibility with legacy Mosque A/B layouts.
 * Other source adapters must be individually ported and independently validated.
 */
object TextTableParser {
    private val dateFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)
    private val timePattern = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
    private val headerNames = mapOf(
        "fajr_begin" to PrayerField.FAJR_BEGIN, "fajr_begins" to PrayerField.FAJR_BEGIN,
        "fajr_start" to PrayerField.FAJR_BEGIN, "fajr_jamaat" to PrayerField.FAJR_JAMAAT,
        "fajr_jamah" to PrayerField.FAJR_JAMAAT,
        "sunrise" to PrayerField.SUNRISE,
        "dhuhr_begin" to PrayerField.DHUHR_BEGIN, "dhuhr_begins" to PrayerField.DHUHR_BEGIN,
        "dhuhr_start" to PrayerField.DHUHR_BEGIN, "zuhr_begin" to PrayerField.DHUHR_BEGIN,
        "zuhr_start" to PrayerField.DHUHR_BEGIN,
        "dhuhr_jamaat" to PrayerField.DHUHR_JAMAAT, "zuhr_jamaat" to PrayerField.DHUHR_JAMAAT,
        "jumuah_jamaat" to PrayerField.JUMUAH_JAMAAT, "jummah_jamaat" to PrayerField.JUMUAH_JAMAAT,
        "asr_begin" to PrayerField.ASR_BEGIN, "asr_begins" to PrayerField.ASR_BEGIN,
        "asr_start" to PrayerField.ASR_BEGIN, "asr_jamaat" to PrayerField.ASR_JAMAAT,
        "maghrib_begin" to PrayerField.MAGHRIB_BEGIN, "maghrib_begins" to PrayerField.MAGHRIB_BEGIN,
        "maghrib_start" to PrayerField.MAGHRIB_BEGIN, "maghrib_jamaat" to PrayerField.MAGHRIB_JAMAAT,
        "isha_begin" to PrayerField.ISHA_BEGIN, "isha_begins" to PrayerField.ISHA_BEGIN,
        "isha_start" to PrayerField.ISHA_BEGIN, "isha_jamaat" to PrayerField.ISHA_JAMAAT,
        "sehri_end" to PrayerField.SEHRI_END, "sehri_ends" to PrayerField.SEHRI_END,
        "iftar" to PrayerField.IFTAR,
        "khutbah" to PrayerField.JUMUAH_KHUTBAH, "jumuah_khutbah" to PrayerField.JUMUAH_KHUTBAH,
        "jumu_ah_khutbah" to PrayerField.JUMUAH_KHUTBAH, "jummah_khutbah" to PrayerField.JUMUAH_KHUTBAH,
    )
    private fun normalise(s: String): String = s.trim().lowercase(java.util.Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "_").trim('_')

    private fun columns(line: String): List<String> =
        if ('|' in line) line.split('|').map(String::trim)
        else line.trim().split(Regex("\\s{2,}"))

    fun parse(pages: List<String>, pdfHash: String): Timetable {
        if (pages.isEmpty() || pages.size > 16) throw UnrecognisedTimetable("PDF must have 1–16 text pages")
        if (!pdfHash.matches(Regex("[0-9a-f]{64}"))) throw UnrecognisedTimetable("Invalid source fingerprint")
        var headers: List<PrayerField>? = null
        val days = mutableListOf<DayRow>()
        var explicitYear: Int? = null
        var firstYear: Int? = null
        for ((pageNumber, page) in pages.withIndex()) {
            var sawPageHeader = false
            var rowsOnPage = 0
            for (raw in page.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (line.length > 4096) throw UnrecognisedTimetable("PDF line exceeds safety limit")
                if (!sawPageHeader && line.matches(Regex("Year [0-9]{4}"))) {
                    val yr = line.substring(5).toInt()
                    if (explicitYear != null && yr != explicitYear) throw UnrecognisedTimetable("Pages have different years")
                    explicitYear = yr
                    continue
                }
                if (!sawPageHeader && (line == "Salah Timetable" ||
                    line.matches(Regex("Mosque: [^|]{1,100}")))) continue
                val cells = columns(line)
                if (cells.firstOrNull()?.equals("Date", ignoreCase = true) == true) {
                    if (sawPageHeader) throw UnrecognisedTimetable("Repeated header on page ${pageNumber + 1}")
                    if (cells.size !in 2..32) throw UnrecognisedTimetable("Invalid table header width")
                    val resolved = cells.drop(1).map { headerNames[normalise(it)]
                        ?: throw UnrecognisedTimetable("Unknown or ambiguous column: $it") }
                    if (resolved.size != resolved.distinct().size) throw UnrecognisedTimetable("Duplicate prayer columns")
                    if (headers != null && headers != resolved) throw UnrecognisedTimetable("PDF pages disagree on prayer columns")
                    headers = resolved
                    sawPageHeader = true
                    continue
                }
                val mapped = headers ?: throw UnrecognisedTimetable("No recognised table header")
                if (!sawPageHeader || cells.size != mapped.size + 1) throw UnrecognisedTimetable("Unsupported PDF text table on page ${pageNumber + 1}")
                val date = try { LocalDate.parse(cells[0], dateFormatter) }
                    catch (_: Exception) { throw UnrecognisedTimetable("Date must be YYYY-MM-DD: ${cells[0].take(24)}") }
                if (date.year !in 1900..2199) throw UnrecognisedTimetable("Date year outside supported range")
                if (explicitYear != null && date.year != explicitYear) throw UnrecognisedTimetable("Published year mismatch")
                if (firstYear == null) firstYear = date.year
                if (firstYear != date.year) throw UnrecognisedTimetable("Mixed years in one PDF")
                if (days.isNotEmpty() && !days.last().date.isBefore(date)) throw UnrecognisedTimetable("Duplicate or unordered dates")
                if (days.size >= 366) throw UnrecognisedTimetable("Too many dates")
                val times = mutableMapOf<PrayerField, LocalTime>()
                for ((i, field) in mapped.withIndex()) {
                    val token = cells[i + 1]
                    if (token == "-" || token == "—") continue
                    if (!timePattern.matches(token)) throw UnrecognisedTimetable("Invalid ${field.title} time on $date")
                    times[field] = LocalTime.parse(token)
                }
                if (times.isEmpty()) throw UnrecognisedTimetable("No published times on $date")
                days.add(DayRow(date, times))
                rowsOnPage++
            }
            if (!sawPageHeader || rowsOnPage == 0) throw UnrecognisedTimetable("No dated table on page ${pageNumber + 1}")
        }
        return Timetable(days, pdfHash)
    }

    fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(data).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
