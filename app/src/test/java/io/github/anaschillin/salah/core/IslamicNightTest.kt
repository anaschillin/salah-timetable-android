package io.github.anaschillin.salah.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IslamicNightTest {
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 12, 20)
    private fun table(
        date: LocalDate,
        sunset: Map<PrayerField, LocalTime> = mapOf(PrayerField.MAGHRIB_BEGIN to LocalTime.of(18, 0)),
        fajr: Map<PrayerField, LocalTime> = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 0)),
        gap: Long = 1,
    ) = Timetable(listOf(DayRow(date, sunset), DayRow(date.plusDays(gap), fajr)), "test")

    @Test fun nightCrossesMidnightAndUsesPublishedBeginnings() {
        val period = IslamicNight.forEvening(table(date), date, zone)!!
        assertEquals(date.plusDays(1).atStartOfDay(zone), period.midpoint)
        assertEquals(date.plusDays(1).atTime(2, 0).atZone(zone), period.lastThirdStarts)
        assertEquals(Duration.ofHours(12), Duration.between(period.sunset, period.fajr))
    }

    @Test fun neverUsesJamaatOrSuhoorAsFallback() {
        assertNull(IslamicNight.forEvening(table(date,
            sunset = mapOf(PrayerField.MAGHRIB_JAMAAT to LocalTime.of(18, 5))), date, zone))
        assertNull(IslamicNight.forEvening(table(date,
            fajr = mapOf(PrayerField.FAJR_JAMAAT to LocalTime.of(6, 30),
                PrayerField.SEHRI_END to LocalTime.of(5, 55))), date, zone))
    }

    @Test fun missingNextDayAndEndOfCoverageReturnNull() {
        assertNull(IslamicNight.forEvening(table(date, gap = 2), date, zone))
        assertNull(IslamicNight.forEvening(table(date), date.plusDays(1), zone))
        assertNull(IslamicNight.forEvening(table(date), date.minusDays(1), zone))
    }

    @Test fun springForwardDividesElapsedTimeNotWallClockTime() {
        val evening = LocalDate.of(2026, 3, 28)
        val period = IslamicNight.forEvening(table(evening), evening, zone)!!
        assertEquals(Duration.ofHours(11), Duration.between(period.sunset, period.fajr))
        assertEquals(Duration.ofMinutes(330), Duration.between(period.sunset, period.midpoint))
        assertEquals(Duration.ofMinutes(440), Duration.between(period.sunset, period.lastThirdStarts))
    }

    @Test fun autumnClockChangeUsesElapsedTime() {
        val evening = LocalDate.of(2026, 10, 24)
        val period = IslamicNight.forEvening(table(evening), evening, zone)!!
        assertEquals(Duration.ofHours(13), Duration.between(period.sunset, period.fajr))
        assertEquals(Duration.ofMinutes(390), Duration.between(period.sunset, period.midpoint))
        assertEquals(Duration.ofMinutes(520), Duration.between(period.sunset, period.lastThirdStarts))
    }

    @Test fun ambiguousOrNonexistentEndpointIsNotGuessed() {
        for (evening in listOf(LocalDate.of(2026, 3, 28), LocalDate.of(2026, 10, 24))) {
            val t = table(evening, fajr = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(1, 30)))
            assertNull(IslamicNight.forEvening(t, evening, zone))
        }
    }

    @Test fun implausibleLongNightIsRejected() {
        val t = table(date, sunset = mapOf(PrayerField.MAGHRIB_BEGIN to LocalTime.of(5, 0)))
        assertNull(IslamicNight.forEvening(t, date, zone))
    }

    @Test fun nonLondonZoneUsesMasjidTimezone() {
        val dubai = ZoneId.of("Asia/Dubai")
        val period = IslamicNight.forEvening(table(date), date, dubai)
        assertNotNull(period)
        assertEquals(date.plusDays(1).atStartOfDay(dubai), period!!.midpoint)
    }
}
