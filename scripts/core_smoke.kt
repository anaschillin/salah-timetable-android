import io.github.anaschillin.salah.core.*
import java.time.*

fun reject(text: String) {
    try { TextTableParser.parse(listOf(text), "b".repeat(64)); error("Expected rejection") }
    catch (_: UnrecognisedTimetable) { /* correct */ }
}
fun main() {
    val text = """Salah Timetable
Year 2026
Date | Fajr Begin | Fajr Jamaat | Sunrise | Dhuhr Begin | Asr Begin | Maghrib Begin | Isha Begin
2026-11-08 | 05:40 | 06:05 | 07:20 | 12:00 | 14:30 | 16:30 | 18:20
2026-11-09 | 05:42 | 06:05 | 07:22 | 12:00 | 14:28 | 16:28 | 18:20"""
    val table = TextTableParser.parse(listOf(text), "b".repeat(64))
    check(table.rows.size == 2)
    check(table.missingDates == 0L)
    check(table.missingBeginnings == 0)
    val zone = ZoneId.of("Europe/London")
    val now = Instant.parse("2026-11-08T05:39:00Z")
    check(PrayerEvents.next(table, zone, now, false)?.countdown(now) == "00:01:00")
    check(PrayerEvents.next(table, zone, now, true)?.field == PrayerField.FAJR_JAMAAT)
    reject(text.replace("05:40", "25:40"))
    reject(text.replace("Fajr Begin", "Fajr"))
    reject(text.replace("2026-11-09", "2026-11-08"))
    println("PASS: core parsing, exact events, missing fields and invalid PDF table rejection")
}
