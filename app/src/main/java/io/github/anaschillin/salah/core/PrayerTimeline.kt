package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * An elapsed-time rail for one approved mosque-local civil day, not a solar
 * position calculation. Missing/ambiguous wall times are never plotted.
 * The model is independent of Android Views and widget snapshot scheduling.
 */
object PrayerTimeline {
    enum class Focus(val label: String) { BOTH("Both"), BEGINNING("Begins"), JAMAAT("Jamaat") }
    enum class State { ELAPSED, NEXT, UPCOMING, SCHEDULED, MISSING, UNRESOLVED }
    data class Point(
        val name: String,
        val field: PrayerField,
        val publishedTime: LocalTime?,
        val fraction: Float?,
        val state: State,
    )
    data class Lane(val label: String, val points: List<Point>)
    data class Day(
        val date: LocalDate,
        val beginning: Lane,
        val jamaat: Lane,
        val start: Instant,
        val end: Instant,
        val live: Boolean,
    ) {
        fun lanes(focus: Focus): List<Lane> = when (focus) {
            Focus.BOTH -> listOf(beginning, jamaat)
            Focus.BEGINNING -> listOf(beginning)
            Focus.JAMAAT -> listOf(jamaat)
        }

        fun nowFraction(now: Instant): Float? =
            if (live && !now.isBefore(start) && now.isBefore(end)) fraction(start, end, now) else null
    }

    private fun fraction(start: Instant, end: Instant, at: Instant): Float =
        (Duration.between(start, at).toMillis().toDouble() /
            Duration.between(start, end).toMillis().coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)

    fun forDay(row: DayRow, zone: ZoneId, now: Instant, summary: DashboardLogic.LiveSummary): Day {
        val start = row.date.atStartOfDay(zone).toInstant()
        val end = row.date.plusDays(1).atStartOfDay(zone).toInstant()
        val live = now.atZone(zone).toLocalDate() == row.date
        val names = DashboardLogic.lines(row).map { it.name }
        fun lane(label: String, fields: List<PrayerField>, next: PrayerEvent?): Lane =
            Lane(label, fields.mapIndexed { index, field ->
                val published = row.times[field]
                val event = PrayerEvents.publishedEvent(row, field, zone)
                val instant = event?.at?.toInstant()
                val state = when {
                    published == null -> State.MISSING
                    instant == null -> State.UNRESOLVED
                    !live -> State.SCHEDULED
                    !instant.isAfter(now) -> State.ELAPSED
                    event == next -> State.NEXT
                    else -> State.UPCOMING
                }
                Point(names[index], field, published, instant?.let { fraction(start, end, it) }, state)
            })
        return Day(row.date,
            lane("Begins", listOf(PrayerField.FAJR_BEGIN, PrayerField.DHUHR_BEGIN, PrayerField.ASR_BEGIN,
                PrayerField.MAGHRIB_BEGIN, PrayerField.ISHA_BEGIN), summary.nextBeginning?.event),
            lane("Jamaat", listOf(PrayerField.FAJR_JAMAAT, PrayerEvents.middayJamaatField(row), PrayerField.ASR_JAMAAT,
                PrayerField.MAGHRIB_JAMAAT, PrayerField.ISHA_JAMAAT), summary.nextJamaat?.event),
            start, end, live)
    }
}
