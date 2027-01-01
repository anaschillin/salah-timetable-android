package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Derived guidance only: never a substitute for a published prayer time. */
object IslamicNight {
    data class Period(
        val sunset: ZonedDateTime,
        val midpoint: ZonedDateTime,
        val lastThirdStarts: ZonedDateTime,
        val fajr: ZonedDateTime,
    )

    /**
     * The night following the selected civil date, from published Maghrib
     * beginning to the immediately following day's published Fajr beginning.
     * No Jamaat/Suhoor substitution or interpolation of missing values.
     */
    fun forEvening(table: Timetable, date: LocalDate, zone: ZoneId): Period? {
        val nextDate = date.plusDays(1)
        val sunsetTime = DashboardLogic.rowForDate(table, date)?.times?.get(PrayerField.MAGHRIB_BEGIN)
            ?: return null
        val fajrTime = DashboardLogic.rowForDate(table, nextDate)?.times?.get(PrayerField.FAJR_BEGIN)
            ?: return null
        val sunset = unambiguousTime(date, sunsetTime, zone) ?: return null
        val fajr = unambiguousTime(nextDate, fajrTime, zone) ?: return null
        val duration = Duration.between(sunset.toInstant(), fajr.toInstant())
        // Reject clearly implausible endpoints rather than inventing an interval.
        if (duration.isZero || duration.isNegative || duration >= Duration.ofHours(24)) return null
        return Period(
            sunset,
            sunset.plus(duration.dividedBy(2)),
            sunset.plus(duration.multipliedBy(2).dividedBy(3)),
            fajr,
        )
    }

    // Published wall-clock times carry no offset. Fail closed for DST gaps and
    // overlaps at the endpoints; elapsed-time division handles changes inside.
    private fun unambiguousTime(date: LocalDate, time: LocalTime, zone: ZoneId): ZonedDateTime? {
        val local = date.atTime(time)
        val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return null
        return ZonedDateTime.ofStrict(local, offset, zone)
    }
}
