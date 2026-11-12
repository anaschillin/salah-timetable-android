package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Offline, pure Kotlin presentation rules shared by the Android dashboard and tests.
 * Data always comes from approved published rows; no astronomical calculation or
 * implied Jamaat time is used to fill missing cells.
 */
object DashboardLogic {
    enum class Mode { COMPACT, STANDARD, DETAILED }


    /**
     * Android equivalent of the HA summary-shell placement policy. The input is
     * the actual available dashboard width, not a hard-coded phone/tablet type.
     * This keeps font scaling, split-screen and rotation deterministic.
     */
    enum class SummaryArrangement { HIDDEN, COMPACT, STACKED, PAIRED, SINGLE }
    data class SummaryPlacement(val arrangement: SummaryArrangement, val timesOnRight: Boolean)

    fun summaryPlacement(
        contentWidthDp: Int,
        mode: Mode,
        showNext: Boolean,
        showPrevious: Boolean,
    ): SummaryPlacement {
        val count = listOf(showNext, showPrevious).count { it }
        if (count == 0) return SummaryPlacement(SummaryArrangement.HIDDEN, false)
        val inlineTimes = contentWidthDp >= 340
        if (mode == Mode.COMPACT) return SummaryPlacement(SummaryArrangement.COMPACT, inlineTimes)
        if (count == 1) return SummaryPlacement(SummaryArrangement.SINGLE, inlineTimes)
        if (contentWidthDp >= 620) return SummaryPlacement(SummaryArrangement.PAIRED, false)
        return SummaryPlacement(SummaryArrangement.STACKED, inlineTimes)
    }

    // Sunrise is contextual to Fajr, not a sixth prayer or a Jamaat time.
    // Detailed mode gives it a dedicated sub-row directly beneath Fajr.
    enum class SunrisePosition { FAJR_SUBROW, FOOTER }

    fun sunrisePosition(mode: Mode): SunrisePosition =
        if (mode == Mode.DETAILED) SunrisePosition.FAJR_SUBROW else SunrisePosition.FOOTER

    data class PrayerLine(
        val name: String,
        val beginning: LocalTime?,
        val jamaat: LocalTime?,
        val jamaatLabel: String = "Jamaat",
    )

    data class Highlight(
        val event: PrayerEvent,
        val name: String,
        val beginning: LocalTime?,
        val jamaat: LocalTime?,
    )

    fun rowForDate(table: Timetable, date: LocalDate): DayRow? = table.rows.firstOrNull { it.date == date }

    /** The selected date never changes the actual live event calculation. */
    fun selectedDate(today: LocalDate, offset: Int): LocalDate {
        require(offset in -1..1) { "Only yesterday, today or tomorrow is supported" }
        return today.plusDays(offset.toLong())
    }

    fun lines(day: DayRow): List<PrayerLine> {
        val t = day.times
        val friday = day.date.dayOfWeek.value == 5
        return listOf(
            PrayerLine("Fajr", t[PrayerField.FAJR_BEGIN], t[PrayerField.FAJR_JAMAAT]),
            PrayerLine(if (friday) "Jumu\'ah" else "Dhuhr", t[PrayerField.DHUHR_BEGIN],
                t[if (friday) PrayerField.JUMUAH_JAMAAT else PrayerField.DHUHR_JAMAAT],
                if (friday) "Jumu'ah" else "Jamaat"),
            PrayerLine("Asr", t[PrayerField.ASR_BEGIN], t[PrayerField.ASR_JAMAAT]),
            PrayerLine("Maghrib", t[PrayerField.MAGHRIB_BEGIN], t[PrayerField.MAGHRIB_JAMAAT]),
            PrayerLine("Isha", t[PrayerField.ISHA_BEGIN], t[PrayerField.ISHA_JAMAAT]),
        )
    }

    private fun mapping(field: PrayerField): Pair<PrayerField, PrayerField>? = when (field) {
        PrayerField.FAJR_BEGIN, PrayerField.FAJR_JAMAAT -> PrayerField.FAJR_BEGIN to PrayerField.FAJR_JAMAAT
        PrayerField.DHUHR_BEGIN, PrayerField.DHUHR_JAMAAT, PrayerField.JUMUAH_JAMAAT ->
            PrayerField.DHUHR_BEGIN to if (field == PrayerField.JUMUAH_JAMAAT) PrayerField.JUMUAH_JAMAAT else PrayerField.DHUHR_JAMAAT
        PrayerField.ASR_BEGIN, PrayerField.ASR_JAMAAT -> PrayerField.ASR_BEGIN to PrayerField.ASR_JAMAAT
        PrayerField.MAGHRIB_BEGIN, PrayerField.MAGHRIB_JAMAAT -> PrayerField.MAGHRIB_BEGIN to PrayerField.MAGHRIB_JAMAAT
        PrayerField.ISHA_BEGIN, PrayerField.ISHA_JAMAAT -> PrayerField.ISHA_BEGIN to PrayerField.ISHA_JAMAAT
        else -> null
    }

    private fun highlight(table: Timetable, event: PrayerEvent): Highlight {
        val source = rowForDate(table, event.at.toLocalDate())
        val pair = mapping(event.field)
        val begins = pair?.first?.let { source?.times?.get(it) }
        val jamaatField = if (pair?.first == PrayerField.DHUHR_BEGIN && event.at.dayOfWeek.value == 5) {
            PrayerField.JUMUAH_JAMAAT
        } else pair?.second
        val jamaat = jamaatField?.let { source?.times?.get(it) }
        val friday = event.at.dayOfWeek.value == 5
        val name = when (event.field) {
            PrayerField.FAJR_BEGIN, PrayerField.FAJR_JAMAAT -> "Fajr"
            PrayerField.DHUHR_BEGIN, PrayerField.DHUHR_JAMAAT ->
                if (friday) "Jumu\'ah" else "Dhuhr"
            PrayerField.JUMUAH_JAMAAT -> "Jumu'ah"
            PrayerField.ASR_BEGIN, PrayerField.ASR_JAMAAT -> "Asr"
            PrayerField.MAGHRIB_BEGIN, PrayerField.MAGHRIB_JAMAAT -> "Maghrib"
            PrayerField.ISHA_BEGIN, PrayerField.ISHA_JAMAAT -> "Isha"
            else -> "Prayer"
        }
        return Highlight(event, name, begins, jamaat)
    }

    /** Next published beginning today or tomorrow, as long as a row exists. */
    fun nextBeginning(table: Timetable, zone: ZoneId, now: Instant): Highlight? =
        PrayerEvents.next(table, zone, now, false)?.let { highlight(table, it) }

    /** Most recent published Jamaat in the current or immediately preceding civil day. */
    fun previousJamaat(table: Timetable, zone: ZoneId, now: Instant): Highlight? {
        val today = now.atZone(zone).toLocalDate()
        val event = table.rows.asSequence()
            .filter { it.date == today || it.date == today.minusDays(1) }
            .flatMap { row -> row.times.asSequence()
                .filter { (field, _) ->
                    field.congregation &&
                        (field != PrayerField.JUMUAH_JAMAAT || row.date.dayOfWeek.value == 5) &&
                        (field != PrayerField.DHUHR_JAMAAT ||
                            row.date.dayOfWeek.value != 5 ||
                            !row.times.containsKey(PrayerField.JUMUAH_JAMAAT))
                }
                .map { (field, at) -> PrayerEvent(field, ZonedDateTime.of(row.date, at, zone)) } }
            .filter { !it.at.toInstant().isAfter(now) }
            .maxByOrNull { it.at.toInstant() }
        return event?.let { highlight(table, it) }
    }

    /** A missing source value stays absent: no implied sunrise, Iftar, or Jamaat. */
    fun displayTime(time: LocalTime?, use24Hour: Boolean): String = time?.format(
        DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", Locale.UK)
    ) ?: "—"

    fun duration(target: Instant, now: Instant, elapsed: Boolean): String {
        val seconds = if (elapsed) Duration.between(target, now).seconds else Duration.between(now, target).seconds
        if (seconds < 0) return "—"
        return "%02d:%02d:%02d".format(Locale.ROOT, seconds / 3600, (seconds / 60) % 60, seconds % 60)
    }
}
