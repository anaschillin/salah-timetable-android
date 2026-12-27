package io.github.anaschillin.salah.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native measured Views with synthetic published times, never the user's data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayVisualTest {
    private val date = LocalDate.of(2026, 12, 25)
    private val zone = ZoneId.of("Europe/London")
    private val times = mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 9), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.SUNRISE to LocalTime.of(8, 16), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
        PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 11), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 57), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 4), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val timetable = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times)), "fictional")
    private fun descendants(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
            else emptyList()

    private fun scenario(name: String, widthDp: Int, theme: String, use24: Boolean,
                         mode: String = "STANDARD", focus: String = "BOTH", timeline: Boolean = true,
                         now: Instant = Instant.parse("2026-12-25T14:55:00Z"),
                         verify: (View) -> Unit = {}) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(OfflineDashboard.PREFS, 0)
        prefs.edit().clear().putString(SalahPalette.APPEARANCE_KEY, theme).putString("mode", mode)
            .putString("prayer_timeline_focus", focus).putBoolean("show_prayer_timeline", timeline)
            .putBoolean("use_24h", use24).putBoolean("show_islamic_night", false).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = OfflineDashboard(activity, timetable, "My Mosque", zone, nowProvider = { now }).view()
            val w = (widthDp * activity.resources.displayMetrics.density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, w, root.measuredHeight)
            val all = descendants(root)
            val labels = all.filterIsInstance<TextView>()
            assertTrue(labels.any { it.text.toString() == "NEXT SALAH" })
            assertTrue(labels.any { it.text.toString() == "NEXT JAMAAT" })
            val railCount = if (!timeline) 0 else if (focus == "BOTH") 2 else 1
            assertEquals(railCount, all.filterIsInstance<PrayerDayRail>().size)
            for (label in labels.filter { it.text.toString().matches(Regex("(?is).*\\d{1,2}:\\d{2}.*")) }) {
                assertTrue("$name: time has positive width: ${label.text}", label.width > 0)
                val layout = requireNotNull(label.layout)
                assertTrue("$name: complete time text: ${label.text}", layout.getLineEnd(layout.lineCount - 1) >= label.text.length)
                for (line in 0 until layout.lineCount) {
                    assertEquals("$name: no ellipsis in a time", 0, layout.getEllipsisCount(line))
                    assertTrue("$name: time line fits: ${label.text}", layout.getLineWidth(line) <= layout.width + 2f)
                }
            }
            verify(root)
            val bitmap = Bitmap.createBitmap(w, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(SalahPalette.background(activity))
            root.draw(canvas)
            val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        } finally {
            controller.pause().stop().destroy()
            prefs.edit().clear().commit()
        }
    }

    @Test fun phoneMidnightTodayShowsIndependentNextEventsAndFriday() =
        scenario("today-midnight-phone", 328, "midnight", true) { root ->
            val views = descendants(root)
            val texts = views.filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(texts.contains("15:57"))
            assertTrue(texts.contains("15:00"))
            assertTrue(texts.contains("Jumu'ah"))
            assertTrue(texts.contains("Sunrise · 08:16"))
            assertTrue(texts.indexOf("Fajr") < texts.indexOf("Sunrise · 08:16"))
            assertTrue(texts.indexOf("Sunrise · 08:16") < texts.indexOf("Jumu'ah"))
            assertTrue(views.filterIsInstance<PrayerDayRail>().any { it.contentDescription.contains("Asr 15:00, next published event") })
        }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h800dp-notnight-xhdpi")
    fun narrowIvoryCompactTwelveHourAndTomorrowDate() =
        scenario("today-ivory-compact-rollover", 288, "ivory", false, "COMPACT", "JAMAAT",
            now = Instant.parse("2026-12-25T20:00:00Z")) { root ->
            val labels = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(labels.contains("Fajr · Tomorrow"))
            assertTrue(labels.any { it.equals("7:00 am", ignoreCase = true) })
            assertFalse(labels.contains("DAILY PRAYER TIMES"))
        }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h1000dp-night-xhdpi")
    fun expandedDetailedAmoledWithoutTimeline() =
        scenario("today-amoled-tablet", 688, "amoled", true, "DETAILED", timeline = false) { root ->
            val labels = descendants(root).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(labels.contains("DAILY PRAYER TIMES"))
            assertTrue(labels.contains("Sunrise · 08:16"))
        }
}
