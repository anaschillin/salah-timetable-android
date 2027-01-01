package io.github.anaschillin.salah.core

import java.util.Locale

private val beginnings = listOf("Begin", "Begins", "Beginning", "Start", "Starts")
private val congregations = listOf("Jamaat", "Jama'at", "Jamah", "Jamaah", "Jama'ah")
private val midday = listOf("Dhuhr", "Zuhr", "Zohar", "Dhur")
private val friday = listOf("Jumuah", "Jumu'ah", "Jummah", "Jumah")
private val afternoon = listOf("Asr", "Asar")
private val evening = listOf("Maghrib", "Magrib")
private val night = listOf("Isha", "Esha")

/**
 * Approved PDF spellings, independent of display titles and the keys stored in SQLite.
 * Only complete headings match. Bare prayer names cannot distinguish begins from Jamaat.
 */
internal enum class TimetableColumn(
    val field: PrayerField,
    val names: List<String>,
    private val suffixes: List<String> = listOf(""),
) {
    SUHOOR_END(PrayerField.SEHRI_END, listOf("Suhoor", "Suhur", "Sehri", "Sahri"), listOf("", "End", "Ends")),
    FAJR_BEGIN(PrayerField.FAJR_BEGIN, listOf("Fajr"), beginnings),
    FAJR_JAMAAT(PrayerField.FAJR_JAMAAT, listOf("Fajr"), congregations),
    SUNRISE(PrayerField.SUNRISE, listOf("Sunrise", "Sun Rise")),
    DHUHR_BEGIN(PrayerField.DHUHR_BEGIN, midday, beginnings),
    DHUHR_JAMAAT(PrayerField.DHUHR_JAMAAT, midday, congregations),
    JUMUAH_JAMAAT(PrayerField.JUMUAH_JAMAAT, friday, congregations),
    JUMUAH_KHUTBAH(PrayerField.JUMUAH_KHUTBAH, listOf("Khutbah") + friday.map { "$it Khutbah" }),
    ASR_BEGIN(PrayerField.ASR_BEGIN, afternoon, beginnings),
    ASR_JAMAAT(PrayerField.ASR_JAMAAT, afternoon, congregations),
    MAGHRIB_BEGIN(PrayerField.MAGHRIB_BEGIN, evening, beginnings),
    MAGHRIB_JAMAAT(PrayerField.MAGHRIB_JAMAAT, evening, congregations),
    IFTAR(PrayerField.IFTAR, listOf("Iftar", "Iftaar")),
    ISHA_BEGIN(PrayerField.ISHA_BEGIN, night, beginnings),
    ISHA_JAMAAT(PrayerField.ISHA_JAMAAT, night, congregations);

    companion object {
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private fun key(text: String) = text.lowercase(Locale.ROOT).replace(separators, " ").trim()

        private val byHeading = buildMap<String, PrayerField> {
            for (column in TimetableColumn.entries) {
                for (name in column.names) for (suffix in column.suffixes) {
                    val heading = key("$name $suffix")
                    check(heading.isNotEmpty() && put(heading, column.field) == null) {
                        "Empty or duplicate timetable heading '$heading'"
                    }
                }
            }
        }

        fun resolve(heading: String): PrayerField? = byHeading[key(heading)]
    }
}
