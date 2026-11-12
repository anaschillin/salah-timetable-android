package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Canonical published values. Absent cells are absent; no estimated Salah times. */
enum class PrayerField(val title: String, val congregation: Boolean = false) {
    FAJR_BEGIN("Fajr begins"), FAJR_JAMAAT("Fajr Jamaat", true),
    SUNRISE("Sunrise"), DHUHR_BEGIN("Dhuhr begins"),
    DHUHR_JAMAAT("Dhuhr Jamaat", true), JUMUAH_JAMAAT("Jumu'ah Jamaat", true),
    ASR_BEGIN("Asr begins"), ASR_JAMAAT("Asr Jamaat", true),
    MAGHRIB_BEGIN("Maghrib begins"), MAGHRIB_JAMAAT("Maghrib Jamaat", true),
    ISHA_BEGIN("Isha begins"), ISHA_JAMAAT("Isha Jamaat", true),
    SEHRI_END("Sehri ends"), IFTAR("Iftar")
}

data class DayRow(val date: LocalDate, val times: Map<PrayerField, LocalTime>)

data class Timetable(
    val rows: List<DayRow>,
    val sourceHash: String,
    val sourceType: String = "pdf",
    val layout: String = "generic-text-table-v1",
) {
    init {
        require(rows.isNotEmpty())
        require(rows.size <= 366)
        require(rows.map { it.date }.distinct().size == rows.size)
        require(rows.zipWithNext().all { (a, b) -> a.date.isBefore(b.date) })
        require(rows.map { it.date.year }.distinct().size == 1)
    }
    val start: LocalDate get() = rows.first().date
    val end: LocalDate get() = rows.last().date
    val missingDates: Long get() = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1 - rows.size
    val missingBeginnings: Int get() {
        val required = listOf(PrayerField.FAJR_BEGIN, PrayerField.DHUHR_BEGIN,
            PrayerField.ASR_BEGIN, PrayerField.MAGHRIB_BEGIN, PrayerField.ISHA_BEGIN)
        return rows.sumOf { day -> required.count { !day.times.containsKey(it) } }
    }
}

data class PrayerEvent(val field: PrayerField, val at: ZonedDateTime) {
    fun countdown(now: Instant): String {
        val seconds = Duration.between(now, at.toInstant()).seconds.coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return "%02d:%02d:%02d".format(java.util.Locale.ROOT, hours, minutes, seconds % 60)
    }
}

object PrayerEvents {
    /** Never skip a missing civil day and misrepresent a future event as the next prayer. */
    fun next(timetable: Timetable, zone: ZoneId, now: Instant, jamaat: Boolean): PrayerEvent? {
        val localDate = now.atZone(zone).toLocalDate()
        return timetable.rows.asSequence()
            .filter { !it.date.isBefore(localDate) && !it.date.isAfter(localDate.plusDays(1)) }
            .flatMap { row -> row.times.asSequence()
                .filter { (field, _) ->
                    field.congregation == jamaat &&
                        field != PrayerField.SUNRISE &&
                        field != PrayerField.SEHRI_END &&
                        field != PrayerField.IFTAR &&
                        // Jumu'ah is a Friday-only congregation; where the source
                        // provides both midday columns, prefer Jumu'ah on Friday.
                        (field != PrayerField.JUMUAH_JAMAAT || row.date.dayOfWeek.value == 5) &&
                        (field != PrayerField.DHUHR_JAMAAT ||
                            row.date.dayOfWeek.value != 5 ||
                            !row.times.containsKey(PrayerField.JUMUAH_JAMAAT))
                }
                .map { (field, time) -> PrayerEvent(field, ZonedDateTime.of(row.date, time, zone)) } }
            .filter { it.at.toInstant().isAfter(now) }
            .minByOrNull { it.at.toInstant() }
    }
}
