package io.github.anaschillin.salah.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Both values always belong to one approved mosque-local date. The placed widget
 * is an explicit request for fasting times, independent of the Today card setting. */
data class FastingWidgetModel(
    val date: String,
    val tomorrow: Boolean,
    val suhoor: String,
    val iftar: String,
    val usesMaghrib: Boolean,
    val next: PrayerField?,
    val target: Instant?,
) {
    companion object {
        private val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

        fun create(today: DayRow, following: DayRow?, zone: ZoneId, now: Instant, use24Hour: Boolean): FastingWidgetModel {
            // Never infer that Iftar passed from a missing or ambiguous evening time.
            val current = DashboardLogic.publishedFastingTimes(today)
            val iftar = PrayerEvents.publishedEvent(today, current.iftarField, zone)?.at?.toInstant()
            val tomorrow = following?.takeIf {
                it.date == today.date.plusDays(1) && iftar != null && !iftar.isAfter(now)
            }?.takeIf {
                val values = DashboardLogic.publishedFastingTimes(it)
                values.suhoorEnd != null || values.iftar != null
            }
            val row = tomorrow ?: today
            val values = tomorrow?.let(DashboardLogic::publishedFastingTimes) ?: current
            val next = listOfNotNull(PrayerEvents.publishedEvent(row, PrayerField.SEHRI_END, zone),
                PrayerEvents.publishedEvent(row, values.iftarField, zone))
                .filter { it.at.toInstant().isAfter(now) }.minByOrNull { it.at.toInstant() }
            return FastingWidgetModel(row.date.format(dateFormat), tomorrow != null,
                DashboardLogic.displayTime(values.suhoorEnd, use24Hour),
                DashboardLogic.displayTime(values.iftar, use24Hour), values.usesMaghrib,
                next?.field, next?.at?.toInstant())
        }
    }
}
