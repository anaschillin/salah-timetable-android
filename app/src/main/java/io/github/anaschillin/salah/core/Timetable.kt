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
    // Enum names are persisted. Keep SEHRI_END readable by every installed version.
    SEHRI_END("Suhoor ends"), IFTAR("Iftar"), JUMUAH_KHUTBAH("Jumu\u0027ah Khutbah")
}

data class DayRow(val date: LocalDate, val times: Map<PrayerField, LocalTime>)

data class YearSource(val sha256: String, val kind: String, val layout: String)

class Timetable private constructor(
    val rows: List<DayRow>,
    val sources: Map<Int, YearSource>,
) {
    /** Import candidates always describe a single file and one civil year. */
    constructor(rows: List<DayRow>, sourceHash: String, sourceType: String = "pdf",
        layout: String = "generic-text-table-v1") : this(rows,
        mapOf(requireNotNull(rows.firstOrNull()).date.year to YearSource(sourceHash, sourceType, layout))) {
        require(rows.size <= 366)
    }

    init {
        require(rows.isNotEmpty())
        require(rows.zipWithNext().all { (a, b) -> a.date.isBefore(b.date) })
        require(rows.map { it.date.year }.toSet() == sources.keys)
        require(sources.values.map { it.layout }.distinct().size == 1)
    }

    companion object {
        /** The database associates each saved year with its own approved PDF. */
        internal fun fromDatabase(rows: List<DayRow>, sources: Map<Int, YearSource>) =
            Timetable(rows, sources.toSortedMap())
    }

    val sourceHash: String get() = sources.values.single().sha256
    val sourceType: String get() = sources.values.single().kind
    val layout: String get() = sources.values.first().layout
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
    /** Use the explicit Friday field when present, otherwise the published midday field. */
    fun middayJamaatField(row: DayRow): PrayerField =
        if (row.date.dayOfWeek.value == 5 && row.times.containsKey(PrayerField.JUMUAH_JAMAAT))
            PrayerField.JUMUAH_JAMAAT else PrayerField.DHUHR_JAMAAT

    private fun events(row: DayRow, zone: ZoneId, jamaat: Boolean): Sequence<PrayerEvent> =
        row.times.asSequence()
            .filter { (field, _) ->
                field.congregation == jamaat &&
                    field != PrayerField.SUNRISE &&
                    field != PrayerField.SEHRI_END &&
                    field != PrayerField.IFTAR &&
                    field != PrayerField.JUMUAH_KHUTBAH &&
                    (field !in listOf(PrayerField.DHUHR_JAMAAT, PrayerField.JUMUAH_JAMAAT) ||
                        field == middayJamaatField(row))
            }
            .mapNotNull { (field, _) -> publishedEvent(row, field, zone) }

    /** Resolve only a unique published local time; reject DST gaps and overlaps. */
    fun publishedEvent(row: DayRow, field: PrayerField, zone: ZoneId): PrayerEvent? {
        val time = row.times[field] ?: return null
        val local = row.date.atTime(time)
        val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return null
        return PrayerEvent(field, ZonedDateTime.ofStrict(local, offset, zone))
    }

    /** Never skip a missing civil day and misrepresent a future event as the next prayer. */
    fun next(timetable: Timetable, zone: ZoneId, now: Instant, jamaat: Boolean): PrayerEvent? {
        val today = now.atZone(zone).toLocalDate()
        if (timetable.rows.none { it.date == today }) return null
        return timetable.rows.asSequence()
            .filter { it.date == today || it.date == today.plusDays(1) }
            .flatMap { events(it, zone, jamaat) }
            .filter { it.at.toInstant().isAfter(now) }
            .minByOrNull { it.at.toInstant() }
    }

    /** The exact event becomes previous at its published instant, not one second later. */
    fun previousJamaat(timetable: Timetable, zone: ZoneId, now: Instant): PrayerEvent? {
        val today = now.atZone(zone).toLocalDate()
        return timetable.rows.asSequence()
            .filter { it.date == today || it.date == today.minusDays(1) }
            .flatMap { events(it, zone, true) }
            .filter { !it.at.toInstant().isAfter(now) }
            .maxByOrNull { it.at.toInstant() }
    }
}
