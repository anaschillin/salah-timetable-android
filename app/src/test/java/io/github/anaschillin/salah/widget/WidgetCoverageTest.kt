package io.github.anaschillin.salah.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.anaschillin.salah.core.*
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetCoverageTest {
    @org.junit.Before fun enableClocks() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val context get() = RuntimeEnvironment.getApplication()
    private val end = LocalDate.of(2026, 12, 31)
    private val times = mapOf(
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.SUNRISE to LocalTime.of(8, 20), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 10),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0), PrayerField.JUMUAH_JAMAAT to LocalTime.of(13, 15),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 9), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 55), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(15, 58),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 3), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val table = Timetable(listOf(DayRow(end, times)), "a".repeat(64))
    private val next = Timetable((1L..31L).map { DayRow(end.plusDays(it),
        times + (PrayerField.FAJR_JAMAAT to LocalTime.of(7, 5))) }, "b".repeat(64))
    private val renewed = Timetable.fromDatabase(table.rows + next.rows, table.sources + next.sources)
    private fun snapshot(source: Timetable, at: String) = WidgetSnapshot.create(source, "My Mosque",
        ZoneId.of("Europe/London"), Instant.parse(at), true).forHostClock()

    private fun visible(view: View): List<TextView> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { visible(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun render(kind: WidgetKind, data: WidgetSnapshot, state: String, height: Int = kind.height,
        appearance: WidgetAppearance = WidgetAppearance(hubModules = 9), previous: View? = null): View {
        val width = kind.width
        val views = kind.views(context, data, width, height, appearance)
        val root = previous?.also { views.reapply(context, it) } ?: views.apply(context, FrameLayout(context))
        val d = context.resources.displayMetrics.density
        val w = (width * d).toInt()
        val h = (height * d).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
        File(dir, "coverage-$kind-$height-$state.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
        return root
    }

    private fun checkWarning(root: View, name: String) {
        val labels = visible(root)
        val text = labels.joinToString(" ") { it.text.toString() }
        assertTrue("$name must retain Fajr Jamaat: $text", "07:00" in text)
        val notice = labels.firstOrNull { "Ends" in it.text }
        assertNotNull("$name must warn about expiry: $text", notice)
        val label = requireNotNull(notice)
        val layout = label.layout
        assertTrue("$name must fit the entire notice: $text", label.width > 0 && layout != null &&
            layout.lineCount > 0 && layout.height <= label.height &&
            layout.getLineEnd(layout.lineCount - 1) == label.text.length &&
            (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 &&
                layout.getLineWidth(it) <= label.width + 1 })
    }

    @Test fun allSixWarnThenClearOnRenewalAndShowTheNewYearsActualTime() {
        val now = "2026-12-31T04:00:00Z"
        for (kind in WidgetKind.entries) {
            val root = render(kind, snapshot(table, now), "warning")
            checkWarning(root, kind.name)
            val reapplied = render(kind, snapshot(renewed, now), "renewed", previous = root)
            assertFalse(kind.name, visible(reapplied).any { "Ends" in it.text })
            for (at in listOf("2026-12-31T19:00:00Z", "2027-01-01T00:01:00Z")) {
                val day = render(kind, snapshot(renewed, at), at.take(10))
                val text = visible(day).joinToString(" ") { it.text.toString() }
                assertTrue("$kind at $at: $text", "07:05" in text && "Ends" !in text)
            }
        }
    }

    @Test fun compactMyMosqueAndTwoRowFilmstripKeepTimes() {
        for (content in listOf(WidgetAppearance.StripContent.JAMAAT, WidgetAppearance.StripContent.BOTH)) {
            for (kind in listOf(WidgetKind.TIMELINE, WidgetKind.STRIP)) {
                val root = render(kind, snapshot(table, "2026-12-31T04:00:00Z"), content.name,
                    if (kind == WidgetKind.TIMELINE) 64 else 76, WidgetAppearance(stripContent = content))
                checkWarning(root, "$kind $content")
            }
        }
    }

    @Test fun expiredWidgetsExposeOnlyTheImportMessage() {
        for (kind in WidgetKind.entries) {
            val root = render(kind, snapshot(table, "2027-01-01T00:00:00Z"), "ended")
            assertEquals(kind.name, listOf("Timetable ended. Import a new one."),
                visible(root).map { it.text.toString() })
        }
    }
}
