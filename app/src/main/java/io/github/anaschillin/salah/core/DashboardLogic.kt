package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.HijrahDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoField
import java.util.Locale

/**
 * Offline, pure Kotlin presentation rules shared by the Android dashboard and tests.
 * Data always comes from approved published rows; no astronomical calculation or
 * implied Jamaat time is used to fill missing cells.
 */
object DashboardLogic {
    enum class Mode { COMPACT, STANDARD, DETAILED }


    /** Two independent upcoming events share a row only when text has room. */
    enum class SummaryArrangement { HIDDEN, STACKED, PAIRED, SINGLE }

    fun summaryPlacement(
        contentWidthDp: Int,
        fontScale: Float,
        showNext: Boolean,
        showPrevious: Boolean,
        showNextJamaat: Boolean,
    ): SummaryArrangement {
        val count = listOf(showNext, showPrevious, showNextJamaat).count { it }
        if (count == 0) return SummaryArrangement.HIDDEN
        if (count == 1) return SummaryArrangement.SINGLE
        val effectiveWidth = contentWidthDp / fontScale.coerceAtLeast(1f)
        return if (showNext && showNextJamaat && effectiveWidth >= 320f)
            SummaryArrangement.PAIRED else SummaryArrangement.STACKED
    }

    enum class FastingMode(val title: String) {
        AUTOMATIC("Automatic"), ALWAYS("Always show"), OFF("Off");

        companion object {
            fun fromStored(value: String?) = entries.firstOrNull { it.name == value } ?: AUTOMATIC
        }
    }

    data class FastingTimes(val suhoorEnd: LocalTime?, val iftar: LocalTime?, val usesMaghrib: Boolean) {
        val iftarField get() = if (usesMaghrib) PrayerField.MAGHRIB_BEGIN else PrayerField.IFTAR
        val iftarLabel get() = if (usesMaghrib) "Iftar (Maghrib begins)" else "Iftar"
    }

    /** The calculated calendar controls visibility only. Both clocks come from the approved row. */
    fun fastingTimes(day: DayRow, mode: FastingMode = FastingMode.AUTOMATIC): FastingTimes? {
        if (mode == FastingMode.OFF) return null
        if (mode == FastingMode.AUTOMATIC && listOf(0L, -2L, 2L).none { offset ->
                try {
                    HijrahDate.from(day.date.plusDays(offset)).get(ChronoField.MONTH_OF_YEAR) == 9
                } catch (_: java.time.DateTimeException) {
                    false
                }
            }) return null
        return publishedFastingTimes(day)
    }

    fun publishedFastingTimes(day: DayRow): FastingTimes {
        val published = day.times[PrayerField.IFTAR]
        val sunset = day.times[PrayerField.MAGHRIB_BEGIN]
        return FastingTimes(day.times[PrayerField.SEHRI_END], published ?: sunset, published == null && sunset != null)
    }

    data class FastingTarget(val label: String, val at: Instant)

    /** The ticker can advance independently of Salah and Jamaat, including across the year boundary. */
    fun fastingTargets(day: DayRow, tomorrow: DayRow?, zone: ZoneId, mode: FastingMode): List<FastingTarget> {
        val times = fastingTimes(day, mode) ?: return emptyList()
        fun target(row: DayRow, field: PrayerField, label: String = field.title) =
            PrayerEvents.publishedEvent(row, field, zone)?.let { FastingTarget(label, it.at.toInstant()) }
        return listOfNotNull(
            target(day, PrayerField.SEHRI_END),
            target(day, times.iftarField, times.iftarLabel),
            tomorrow?.takeIf { it.date == day.date.plusDays(1) && fastingTimes(it, mode) != null }
                ?.let { target(it, PrayerField.SEHRI_END, "Tomorrow · ${PrayerField.SEHRI_END.title}") }
        ).sortedBy { it.at }
    }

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

    /** A single clock snapshot for the dashboard and future widgets. */
    data class LiveSummary(
        val nextBeginning: Highlight?,
        val nextJamaat: Highlight?,
        val previousJamaat: Highlight?,
    )

    fun liveSummary(table: Timetable, zone: ZoneId, now: Instant): LiveSummary = LiveSummary(
        nextBeginning(table, zone, now),
        nextJamaat(table, zone, now),
        previousJamaat(table, zone, now),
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
            PrayerLine(if (friday) "Jumu'ah" else "Dhuhr", t[PrayerField.DHUHR_BEGIN],
                t[PrayerEvents.middayJamaatField(day)],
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
        val jamaatField = if (pair?.first == PrayerField.DHUHR_BEGIN && source != null) {
            PrayerEvents.middayJamaatField(source)
        } else pair?.second
        val jamaat = jamaatField?.let { source?.times?.get(it) }
        val friday = event.at.dayOfWeek.value == 5
        val name = when (event.field) {
            PrayerField.FAJR_BEGIN, PrayerField.FAJR_JAMAAT -> "Fajr"
            PrayerField.DHUHR_BEGIN, PrayerField.DHUHR_JAMAAT ->
                if (friday) "Jumu'ah" else "Dhuhr"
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

    /** Independent next published congregation, never a prayer beginning. */
    fun nextJamaat(table: Timetable, zone: ZoneId, now: Instant): Highlight? =
        PrayerEvents.next(table, zone, now, true)?.let { highlight(table, it) }

    /** Most recent published Jamaat in the current or immediately preceding civil day. */
    fun previousJamaat(table: Timetable, zone: ZoneId, now: Instant): Highlight? =
        PrayerEvents.previousJamaat(table, zone, now)?.let { highlight(table, it) }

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
