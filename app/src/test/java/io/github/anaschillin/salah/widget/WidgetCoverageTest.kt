package io.github.anaschillin.salah.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.anaschillin.salah.R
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
        PrayerField.SEHRI_END to LocalTime.of(6, 2), PrayerField.IFTAR to LocalTime.of(15, 58),
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.SUNRISE to LocalTime.of(8, 20), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 10),
        PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0), PrayerField.JUMUAH_JAMAAT to LocalTime.of(13, 15),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 9), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 55), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(15, 58),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 3), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val table = Timetable((8L downTo 0L).map { DayRow(end.minusDays(it), times) }, "a".repeat(64))
    private val next = Timetable((1L..31L).map { DayRow(end.plusDays(it),
        times + (PrayerField.FAJR_JAMAAT to LocalTime.of(7, 5)) + (PrayerField.SEHRI_END to LocalTime.of(6, 3))) }, "b".repeat(64))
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

    private fun checkActive(root: View, name: String, expected: String = "07:00") {
        val labels = visible(root)
        val text = labels.joinToString(" ") { it.text.toString() }
        assertFalse("$name shows an expiry warning: $text", text.contains("Ends", ignoreCase = true))
        fun checkDescription(view: View) {
            if (view.visibility != View.VISIBLE) return
            assertFalse("$name announces an expiry warning", view.contentDescription?.contains("ends", true) == true)
            if (view is ViewGroup) for (i in 0 until view.childCount) checkDescription(view.getChildAt(i))
        }
        checkDescription(root)
        val label = requireNotNull(labels.firstOrNull { expected in it.text }) { "$name must retain $expected: $text" }
        val layout = label.layout
        assertTrue("$name must fit the published time: $text", label.width > 0 && layout != null &&
            layout.lineCount > 0 && layout.height <= label.height &&
            layout.getLineEnd(layout.lineCount - 1) == label.text.length &&
            (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 &&
                layout.getLineWidth(it) <= label.width + 1 })
    }

    @Test fun allProvidersKeepTimesWithoutAnEndLabelThroughoutTheFinalWeek() {
        for (kind in WidgetKind.entries) {
            for (date in listOf("2026-12-23", "2026-12-24", "2026-12-30")) {
                val data = snapshot(table, date + "T04:00:00Z")
                assertNull(data.coverage)
                checkActive(render(kind, data, date), "$kind $date", if (kind == WidgetKind.RAMADAN) "06:02" else "07:00")
            }
        }
    }

    @Test fun allProvidersKeepTheFinalDayAndShowTheNewYearsActualTimeOnRenewal() {
        val now = "2026-12-31T04:00:00Z"
        for (kind in WidgetKind.entries) {
            val root = render(kind, snapshot(table, now), "final-day")
            val expected = if (kind == WidgetKind.RAMADAN) "06:02" else "07:00"
            checkActive(root, kind.name, expected)
            val reapplied = render(kind, snapshot(renewed, now), "renewed", previous = root)
            checkActive(reapplied, kind.name, expected)
            for (at in listOf("2026-12-31T19:00:00Z", "2027-01-01T00:01:00Z")) {
                val day = render(kind, snapshot(renewed, at), at.take(10))
                checkActive(day, "$kind at $at", if (kind == WidgetKind.RAMADAN) "06:03" else "07:05")
            }
        }
    }

    @Test fun compactMyMosqueAndTwoRowFilmstripKeepTimes() {
        for (content in WidgetAppearance.StripContent.entries) {
            for (kind in listOf(WidgetKind.TIMELINE, WidgetKind.STRIP)) {
                val root = render(kind, snapshot(table, "2026-12-31T04:00:00Z"), content.name,
                    if (kind == WidgetKind.TIMELINE) 64 else 76, WidgetAppearance(stripContent = content))
                checkActive(root, "$kind $content",
                    if (content == WidgetAppearance.StripContent.BEGINNING) "06:08" else "07:00")
            }
        }
    }

    @Test fun upgradesClearOldExpiryTextAndDescriptionsOnReusedRefreshButtons() {
        val active = snapshot(table, "2026-12-31T04:00:00Z")
        for (kind in listOf(WidgetKind.SQUARE, WidgetKind.TIMELINE)) {
            val root = render(kind, active, "before-reapply")
            val refresh = root.findViewById<TextView>(R.id.widget_refresh)
            refresh.text = "↻\nEnds\n31/12"
            refresh.contentDescription = "Refresh prayer widget. Timetable ends Thu 31 Dec."
            val updated = render(kind, active, "reapplied", previous = root)
            assertEquals("↻", refresh.text.toString())
            assertEquals("Refresh prayer widget", refresh.contentDescription)
            checkActive(updated, kind.name)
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
