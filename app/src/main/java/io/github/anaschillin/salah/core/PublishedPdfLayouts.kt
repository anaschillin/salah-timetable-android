package io.github.anaschillin.salah.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * Ports of the *inspected* Mosque A annual/monthly and Mosque B 2026 annual PDF
 * text layouts. These adapters must never infer missing rows or clock values.
 *
 * Source: home-assistant-salah-timetable/parsers/{mosque_a_layout,
 * mosque_a_monthly_layout,mosque_b_annual_layout}.py (MIT).
 *
 * These accept extracted PDF *text*, not scanned/image-only documents.
 */
object PublishedPdfLayouts {
    private val rowA = Regex("^([0-9]{1,2}) (Mon|Tue|Wed|Thu|Fri|Sat|Sun) ([0-9]{1,2}) (.+)$")
    private val monthA = Regex("(?m)^(${Month.entries.joinToString("|") { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }}) ([0-9]{4})$")
    private val yearLine = Regex("(?m)^([0-9]{4})$")
    private val clock12 = Regex("(?:[1-9]|1[0-2]):[0-5][0-9]")
    // Some PDFBox font mappings decode the published ditto glyph as '?'.
    // Accept it only in a known Jamaat column with a preceding explicit time.
    private val ditto = setOf("\"", "\"\"", "“", "”", "“”", "″", "?")
    private val weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private const val MARKER_A = "Dates Beginning / End Times Jamaat Times"
    private const val MOON_NOTE = "*Hijri Date is subject to Moonsighting"
    private const val HEADER_A = "Date Day Hijri Sehri Ends Dawn Sunrise Istewa (Noon) Dhuhr Start Asr Start Sunset Esha Start Fajr Dhuhr/Jumu'ah Asr Maghrib (Iftaar) Esha"
    private const val HEADER_A_MONTHLY = "Date Day Hijri Sehri Ends Dawn Sunrise Istewa (Noon) Dhuhr Start Asr Start Sunset Esha Start x Fajr Dhuhr / Jumu'ah Asr Maghrib (Iftaar) Esha"

    private fun fail(message: String): Nothing = throw UnrecognisedTimetable(message)
    private fun compact(text: String) = text.replace('’', '\'').replace("Jumu?ah", "Jumu'ah").replace("Sun-\nrise", "Sunrise").replace(Regex("\\s+"), "")
    // Match the full inspected signatures. Only the fasting name may vary in its known slot.
    private fun fastingHeadersA(template: String) = TimetableColumn.SUHOOR_END.names.map { name ->
        compact(template.replace("Sehri Ends", "$name Ends"))
    }.toSet()
    private val annualHeadersA = fastingHeadersA(HEADER_A)
    private val monthlyHeadersA = fastingHeadersA(HEADER_A_MONTHLY)

    private fun date(month: Int, year: Int, day: Int): LocalDate = try { LocalDate.of(year, month, day) }
        catch (_: Exception) { fail("Invalid published calendar date") }
    private fun year(year: Int) { if (year !in 1900..2199) fail("Unsupported calendar year") }

    private fun clockA(token: String, col: Int): Int {
        if (!clock12.matches(token)) fail("Invalid Mosque A published time")
        val h = token.substringBefore(':').toInt()
        val m = token.substringAfter(':').toInt()
        val hour = when (col) {
            0, 1, 2, 8 -> h % 12
            3, 4 -> if (h == 1) 13 else if (h in 11..12) h else fail("Unsupported noon-hour notation")
            else -> h % 12 + 12
        }
        return hour * 60 + m
    }
    private fun clocksA(tokens: List<String>, prior: MutableMap<Int, Int>): List<Int> {
        if (tokens.size != 13) fail("Mosque A must contain thirteen published time cells")
        val times = tokens.mapIndexed { i, token ->
            if (token in ditto) {
                if (i < 8) fail("A quotation mark cannot replace a beginning time")
                prior[i] ?: fail("Unresolved Jamaat quotation mark")
            } else clockA(token, i).also { prior[i] = it }
        }
        if (!(0..6).all { times[it] < times[it + 1] }) fail("Mosque A beginning times are out of order")
        if (!(times[1] <= times[8] && times[8] <= times[2] &&
                    times[4] <= times[9] && times[9] < times[6] &&
                    times[5] <= times[10] && times[10] < times[6] &&
                    times[6] <= times[11] && times[11] < times[7] &&
                    times[7] <= times[12])) fail("Mosque A Jamaat order is inconsistent")
        return times
    }
    private fun time(value: Int): LocalTime = LocalTime.of(value / 60, value % 60)
    private fun mappingA(day: LocalDate, t: List<Int>): DayRow {
        val times = mutableMapOf(
            TimetableColumn.SUHOOR_END.field to time(t[0]),
            PrayerField.FAJR_BEGIN to time(t[1]),
            PrayerField.SUNRISE to time(t[2]),
            PrayerField.DHUHR_BEGIN to time(t[4]),
            PrayerField.ASR_BEGIN to time(t[5]),
            PrayerField.MAGHRIB_BEGIN to time(t[6]),
            PrayerField.ISHA_BEGIN to time(t[7]),
            PrayerField.FAJR_JAMAAT to time(t[8]),
            PrayerField.ASR_JAMAAT to time(t[10]),
            PrayerField.MAGHRIB_JAMAAT to time(t[11]),
            PrayerField.ISHA_JAMAAT to time(t[12]),
            PrayerField.IFTAR to time(t[11]),
        )
        times[if (day.dayOfWeek.value == 5) PrayerField.JUMUAH_JAMAAT else PrayerField.DHUHR_JAMAAT] = time(t[9])
        return DayRow(day, times)
    }
    private fun rowsA(lines: List<String>, month: Int, year: Int, monthly: Boolean): List<DayRow> {
        val indices = lines.indices.filter { rowA.matches(lines[it].trim()) }
        val expected = date(month, year, 1).lengthOfMonth()
        val first = indices.firstOrNull() ?: -1
        if (indices.size != expected || indices != (first until first + expected).toList()) {
            fail("Mosque A month has missing, extra or interrupted dates")
        }
        val prior = mutableMapOf<Int, Int>()
        return indices.mapIndexed { offset, position ->
            val match = rowA.matchEntire(lines[position].trim()) ?: fail("Unrecognised dated row")
            val day = date(month, year, offset + 1)
            if (match.groupValues[1].toInt() != day.dayOfMonth ||
                match.groupValues[2] != weekdays[day.dayOfWeek.value - 1] ||
                match.groupValues[3].toInt() !in 1..30) fail("Published date, weekday or Hijri cell mismatch")
            val raw = match.groupValues[4].trim().split(Regex("\\s+"))
            val cells = if (monthly) {
                if (raw.size != 14 || raw[8] != "x") fail("Unrecognised monthly column separator")
                raw.take(8) + raw.drop(9)
            } else raw
            mappingA(day, clocksA(cells, prior))
        }
    }
    fun mosqueAAnnual(pages: List<String>, hash: String): Timetable {
        if (pages.size != 14) fail("Mosque A annual calendar requires 14 pages")
        val cover = pages.first()
        val years = yearLine.findAll(cover).map { it.groupValues[1] }.toList()
        if (!cover.contains("SALAH TIMETABLE") || years.size != 1) fail("Mosque A cover not recognised")
        val yr = years.single().toInt(); year(yr)
        if (pages[1].isBlank() || pages[1].lines().any { rowA.matches(it.trim()) }) fail("Missing Mosque A contact page")
        val rows = mutableListOf<DayRow>()
        for (m in 1..12) {
            val page = pages[m + 1]
            val titles = monthA.findAll(page).map { it.groupValues[1] to it.groupValues[2] }.toList()
            val title = Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH) to yr.toString()
            if (titles != listOf(title)) fail("Mosque A month/year headings do not match")
            val lines = page.lines()
            val marker = lines.indices.filter { lines[it].trim() == MARKER_A }
            if (marker.size != 1) fail("Mosque A table header not recognised")
            val firstRow = lines.indexOfFirst { rowA.matches(it.trim()) }
            if (firstRow <= marker.single()) fail("Mosque A table header is incomplete")
            val actualHeader = compact(lines.subList(marker.single() + 1, firstRow).joinToString("\n"))
            if (actualHeader !in annualHeadersA && "Date$actualHeader" !in annualHeadersA) {
                fail("Mosque A column headings are not supported")
            }
            rows += rowsA(lines, m, yr, false)
        }
        return Timetable(rows, hash, layout = "mosque_a_annual_v1")
    }
    fun mosqueAMonthly(pages: List<String>, hash: String): Timetable {
        if (pages.size !in 1..12) fail("Mosque A monthly calendar requires 1–12 pages")
        val rows = mutableListOf<DayRow>()
        var lastYear = 0
        var lastMonth = 0
        for (page in pages) {
            val titles = monthA.findAll(page).map { it.groupValues[1] to it.groupValues[2] }.toList()
            if (titles.size != 1) fail("Mosque A monthly page requires a month/year caption")
            val month = Month.entries.firstOrNull { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH) == titles.single().first }
                ?: fail("Unrecognised month")
            val m = month.value
            val y = titles.single().second.toInt(); year(y)
            if (lastMonth != 0 && (y != lastYear || m != lastMonth + 1)) fail("Monthly PDF pages must be consecutive")
            lastYear = y; lastMonth = m
            val lines = page.lines().map(String::trim).filter(String::isNotBlank)
            val firstRow = lines.indexOfFirst { rowA.matches(it) }
            if (firstRow < 2 || lines.first() != MOON_NOTE || compact(lines.subList(1, firstRow).joinToString("\n")) !in monthlyHeadersA) {
                fail("Mosque A monthly table header is not recognised")
            }
            val lastRow = lines.indexOfLast { rowA.matches(it) }
            var footer = lines.drop(lastRow + 1)
            if (footer.firstOrNull() == "x") footer = footer.drop(1)
            if (footer.none { it.contains("${month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} $y") } ||
                MARKER_A !in footer ||
                !footer.joinToString(" ").contains(Regex("Second Jumu['’]ah Khutbah will commence at\\s+(?:[1-9]|1[0-2]):[0-5][0-9]\\s*(?:am|pm)", RegexOption.IGNORE_CASE))) {
                fail("Mosque A monthly footer is not recognised")
            }
            rows += rowsA(lines, m, y, true)
        }
        return Timetable(rows, hash, layout = "mosque_a_monthly_v1")
    }

    private const val B_SITE = "www."
    private const val B_FRI = "ﻪﻌﻤﺟ"
    private const val B_PLAIN0 = "DATE FAJR ZOHAR ASAR MAGRIB ISHA"
    private const val B_PLAIN1 = "DATE DAY ISLAMIC START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
    private const val B_SEHRI0 = "DATE SEHRI FAJR ZOHAR ASAR MAGRIB ISHA"
    private const val B_SEHRI1 = "DATE DAY ISLAMIC END START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
    private const val B_FEB1 = "DATE DAY ISLAMIC SEHRI START JAMAAT SUNRISE START JAMAAT START JAMAAT START START JAMAAT"
    private val fastingHeadersB = TimetableColumn.SUHOOR_END.names.map { name ->
        listOf(B_SEHRI0.replace("SEHRI", name.uppercase(Locale.ROOT)), B_SEHRI1)
    }
    private val februaryHeadersB = TimetableColumn.SUHOOR_END.names.map { name ->
        listOf(B_PLAIN0, B_FEB1.replace("SEHRI", name.uppercase(Locale.ROOT)))
    }
    private val rowB = Regex("^((?:[0-9]{1,2}|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) [0-9]{1,2},?\\s*(?:…|\\.{3})|May (?:…|\\.{3}))) (Mon|Tue|Wed|Thu|Fri|Sat|Sun|$B_FRI) ([0-9]{1,2}) (.+)$")
    private val bMonthTitle = Regex("(${Month.entries.joinToString("|") { it.getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH) }}) ([0-9]{4})")
    private fun clockB(value: String, col: Int): Int {
        if (!clock12.matches(value)) fail("Invalid Mosque B published time")
        val h = value.substringBefore(':').toInt()
        val m = value.substringAfter(':').toInt()
        val hour = when {
            col < 4 -> h % 12
            col == 4 || col == 5 -> if (h == 1) 13 else if (h in 11..12) h else fail("Unsupported Mosque B noon time")
            else -> h % 12 + 12
        }
        return hour * 60 + m
    }
    private fun mappingB(day: LocalDate, values: List<Int?>): DayRow {
        val fields = listOf(TimetableColumn.SUHOOR_END.field, PrayerField.FAJR_BEGIN, PrayerField.FAJR_JAMAAT,
            PrayerField.SUNRISE, PrayerField.DHUHR_BEGIN, PrayerField.DHUHR_JAMAAT,
            PrayerField.ASR_BEGIN, PrayerField.ASR_JAMAAT, PrayerField.MAGHRIB_BEGIN,
            PrayerField.ISHA_BEGIN, PrayerField.ISHA_JAMAAT)
        return DayRow(day, fields.zip(values).mapNotNull { (field, value) -> value?.let { field to time(it) } }.toMap())
    }
    fun mosqueBAnnual(pages: List<String>, hash: String): Timetable {
        if (pages.size != 14) fail("Mosque B annual calendar requires 14 pages")
        val cover = pages.first()
        val years = yearLine.findAll(cover).map { it.groupValues[1] }.toList()
        if (!cover.contains(B_SITE) || compact(cover).contains("CALENDAR&TIMETABLE").not() || years != listOf("2026")) fail("Mosque B annual cover is not recognised")
        if (!pages.last().contains("RAMADHAN 2026") || !pages.last().contains("Ramadhan Kareem 1447 AH") || !pages.last().contains(B_SITE)) {
            fail("Mosque B Ramadan context page is not recognised")
        }
        val rows = mutableListOf<DayRow>()
        for (m in 1..12) {
            val page = pages[m]
            val titles = bMonthTitle.findAll(page).map { it.groupValues[1] to it.groupValues[2] }.toList()
            val title = Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH) to "2026"
            if (!page.contains(B_SITE) || titles != listOf(title, title)) fail("Mosque B monthly page identity does not match")
            val lines = page.lines().map(String::trim).filter(String::isNotBlank)
            if (lines.size < 11) fail("Mosque B monthly header is incomplete")
            val hasSuhoor = m in 2..5
            val headings = lines.slice(9..10)
            val recognised = when (m) {
                2 -> headings in februaryHeadersB
                in 3..5 -> headings in fastingHeadersB
                else -> headings == listOf(B_PLAIN0, B_PLAIN1)
            }
            if (!recognised) fail("Mosque B printed column headings differ")
            val count = date(m, 2026, 1).lengthOfMonth()
            if (lines.size < 11 + count + 5) fail("Incomplete Mosque B month")
            val monthRows = lines.drop(11).take(count)
            val footer = lines.drop(11 + count)
            if (footer.size !in 5..6 || !footer[0].startsWith(B_SITE) || !footer[1].startsWith("Contact Number:") ||
                !footer[2].startsWith("Email:") || !footer.last().startsWith("Please Visit on - https://") ||
                !compact(footer.subList(3, footer.lastIndex).joinToString("")).startsWith(compact("${title.first} 2026${title.first} 2026"))) {
                fail("Mosque B month footer is not recognised")
            }
            for ((index, line) in monthRows.withIndex()) {
                val match = rowB.matchEntire(line) ?: fail("Mosque B dated row is not recognised")
                val day = date(m, 2026, index + 1)
                val dateCell = match.groupValues[1]
                val label = when {
                    dateCell.matches(Regex("[0-9]{1,2}")) -> {
                        if (index == 0 && m != 1) fail("First day needs published month label")
                        dateCell.toInt()
                    }
                    index != 0 -> fail("Month label found outside first day")
                    dateCell == "May …" || dateCell == "May ..." -> if (m == 5) 1 else fail("Unrecognised clipped day label")
                    else -> {
                        val text = Regex("^([A-Z][a-z]{2}) ([0-9]{1,2}),?\\s*(?:…|\\.{3})$").matchEntire(dateCell)
                            ?: fail("Published month/day label not recognised")
                        if (text.groupValues[1] != day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) fail("Wrong month label")
                        text.groupValues[2].toInt()
                    }
                }
                val weekday = if (match.groupValues[2] == B_FRI) "Fri" else match.groupValues[2]
                if (label != day.dayOfMonth || weekday != weekdays[day.dayOfWeek.value - 1] || match.groupValues[3].toInt() !in 1..30) {
                    fail("Mosque B published date or weekday mismatch")
                }
                val raw = match.groupValues[4].trim().split(Regex("\\s+"))
                if (raw.size != if (hasSuhoor) 11 else 10) fail("Mosque B row has wrong number of time cells")
                val valueList = raw.mapIndexed { i, value -> clockB(value, if (hasSuhoor) i else i + 1) }
                if (!(0 until valueList.lastIndex).all { valueList[it] <= valueList[it + 1] }) fail("Mosque B daily times are out of order")
                rows += mappingB(day, if (hasSuhoor) valueList.map { it } else listOf(null) + valueList.map { it })
            }
        }
        return Timetable(rows, hash, layout = "mosque_b_annual_v1")
    }
}

/** Safe auto-detection: accept exactly one recognised layout, never guess clocks. */
object PdfTimetableParser {
    fun parse(pages: List<String>, pdfHash: String): Timetable {
        if (pages.isEmpty() || pages.size > 16) throw UnrecognisedTimetable("PDF must have 1–16 text pages")
        if (!pdfHash.matches(Regex("[0-9a-f]{64}"))) throw UnrecognisedTimetable("Invalid source fingerprint")
        val parsers: List<(List<String>, String) -> Timetable> = listOf(
            TextTableParser::parse,
            PublishedPdfLayouts::mosqueAAnnual,
            PublishedPdfLayouts::mosqueAMonthly,
            PublishedPdfLayouts::mosqueBAnnual,
        )
        var orderError: InvalidPrayerOrder? = null
        val matches = parsers.mapNotNull { parser ->
            try { parser(pages, pdfHash) }
            catch (error: InvalidPrayerOrder) { orderError = error; null }
            catch (_: UnrecognisedTimetable) { null }
            catch (_: IllegalArgumentException) { null }
        }
        orderError?.let { throw it }
        return when (matches.size) {
            1 -> matches.single()
            0 -> throw UnrecognisedTimetable("PDF layout is not supported yet. This app currently recognises a limited set of text-based mosque calendars. Please share this PDF for a verified adapter; no data was saved.")
            else -> throw UnrecognisedTimetable("PDF matches multiple formats; no timetable was saved")
        }
    }
}
