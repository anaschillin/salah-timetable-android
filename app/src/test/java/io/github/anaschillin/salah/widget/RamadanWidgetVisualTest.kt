package io.github.anaschillin.salah.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Chronometer
import android.appwidget.AppWidgetManager
import android.util.SizeF
import android.widget.TextView
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.WidgetSnapshot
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
class RamadanWidgetVisualTest {
    @org.junit.Before fun enableClocks() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val context get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 2, 20)
    private val times = mapOf(PrayerField.SEHRI_END to LocalTime.of(5, 14),
        PrayerField.FAJR_BEGIN to LocalTime.of(5, 22), PrayerField.MAGHRIB_BEGIN to LocalTime.of(17, 24),
        PrayerField.IFTAR to LocalTime.of(17, 27))
    private val midnight = WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT)
    private fun data(at: String = "14:00", use24: Boolean = true,
        fields: Map<PrayerField, LocalTime> = times, name: String = "My Mosque"): WidgetSnapshot {
        val tomorrow = fields + (PrayerField.SEHRI_END to LocalTime.of(5, 12))
        val table = Timetable(listOf(DayRow(date, fields), DayRow(date.plusDays(1), tomorrow)), "a".repeat(64))
        return WidgetSnapshot.create(table, name, zone, date.atTime(LocalTime.parse(at)).atZone(zone).toInstant(), use24)
            .forHostClock()
    }

    private fun render(name: String, w: Int, h: Int, snap: WidgetSnapshot = data(),
        style: WidgetAppearance = midnight, previous: ViewGroup? = null,
        views: RemoteViews = WidgetKind.RAMADAN.views(context, snap, w, h, style)): ViewGroup {
        val parent = FrameLayout(context)
        val root = previous?.also { views.reapply(context, it) } ?: (views.apply(context, parent) as ViewGroup)
        val density = context.resources.displayMetrics.density
        val width = (w * density).toInt()
        val height = (h * density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val output = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
        File(output, "fasting-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        fun check(view: View) {
            if (view.visibility != View.VISIBLE) return
            if (view is ViewGroup) for (i in 0 until view.childCount) check(view.getChildAt(i))
            if (view !is TextView || view.text.isEmpty()) return
            val layout = requireNotNull(view.layout)
            val label = "$name at $w x $h, " + view.text
            assertTrue("$label fits height", layout.height <= view.height)
            if (view.id != R.id.widget_mosque) {
                assertEquals(label, view.text.length, layout.getLineEnd(layout.lineCount - 1))
                for (line in 0 until layout.lineCount) {
                    assertEquals(label, 0, layout.getEllipsisCount(line))
                    assertTrue("$label fits width", layout.getLineWidth(line) <= view.width + 1)
                }
            }
            val bounds = Rect(0, 0, view.width, view.height)
            root.offsetDescendantRectToMyCoords(view, bounds)
            assertTrue("$label is inside safe padding", bounds.left >= root.paddingLeft &&
                bounds.right <= root.width - root.paddingRight && bounds.top >= root.paddingTop &&
                bounds.bottom <= root.height - root.paddingBottom)
        }
        check(root)
        return root
    }

    private fun ViewGroup.value(id: Int) = findViewById<TextView>(id).text.toString()
    private fun ViewGroup.visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
    private fun ViewGroup.checkPair(suhoor: String, iftar: String) {
        assertTrue(visible(R.id.widget_events))
        assertEquals("Suhoor", value(R.id.fasting_suhoor_label))
        assertEquals(suhoor, value(R.id.fasting_suhoor_time))
        assertEquals(iftar, value(R.id.fasting_iftar_time))
        val time = findViewById<TextView>(R.id.fasting_suhoor_time)
        assertTrue("Readable time", time.textSize >= 12 * resources.displayMetrics.density)
        assertEquals(time.textSize, findViewById<TextView>(R.id.fasting_iftar_time).textSize, .01f)
    }

    @Test fun compactAndTallHostsKeepBothTimesAndTheDate() {
        val sample = data(name = "Sample Mosque with a very long name and location")
        for ((w, h) in listOf(140 to 64, 160 to 150, 200 to 124, 250 to 72, 286 to 76,
            360 to 64, 360 to 74, 330 to 150, 360 to 162, 440 to 230, 720 to 106)) {
            val root = render("day-$w-$h", w, h, sample)
            root.checkPair("05:14", "17:27")
            assertTrue("Date", root.value(R.id.widget_date).contains("20 Feb"))
            assertEquals("Iftar", root.value(R.id.fasting_iftar_label))
            assertNotNull(root.findViewById<View>(R.id.fasting_iftar_group).background)
            if (w >= 250) {
                assertTrue(root.visible(R.id.fasting_clock))
                assertTrue(root.value(R.id.fasting_clock).startsWith("Iftar in "))
            }
            if (h >= 140 && w >= 280) {
                val refresh = root.findViewById<View>(R.id.widget_refresh)
                assertEquals(View.VISIBLE, refresh.visibility)
                assertTrue(refresh.width >= 48 * context.resources.displayMetrics.density && refresh.isClickable)
            }
            assertTrue(root.isClickable)
        }
    }

    @Test fun rolloverAndPermissionChangesClearOldHighlightsAndClocks() {
        val root = render("before", 360, 150, data("05:13"))
        assertTrue(root.value(R.id.fasting_clock).startsWith("Suhoor in "))
        assertTrue(root.findViewById<Chronometer>(R.id.fasting_clock).isCountDown)
        render("at-suhoor", 360, 150, data("05:14"), previous = root)
        assertTrue(root.value(R.id.fasting_clock).startsWith("Iftar in "))
        assertNull(root.findViewById<View>(R.id.fasting_suhoor_group).background)
        assertNotNull(root.findViewById<View>(R.id.fasting_iftar_group).background)
        val evening = data("17:27", false)
        render("evening", 360, 150, evening, midnight.copy(theme = WidgetAppearance.Theme.LIGHT), root)
        root.checkPair("5:12 am", "5:27 pm")
        assertEquals("Tomorrow · 21 Feb", root.value(R.id.widget_date))
        assertTrue(root.value(R.id.fasting_clock).startsWith("Suhoor in "))
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        render("no-access", 360, 150, evening, previous = root)
        assertFalse(root.visible(R.id.fasting_clock))
        root.checkPair("5:12 am", "5:27 pm")
        render("deleted", 360, 150, WidgetSnapshot.create(null, null, null, Instant.EPOCH, true), previous = root)
        assertFalse(root.visible(R.id.widget_events))
        assertFalse(root.visible(R.id.fasting_clock))
        assertTrue(root.value(R.id.widget_status).contains("Import"))
        assertEquals("", root.value(R.id.fasting_suhoor_time))
        assertEquals("", root.value(R.id.fasting_iftar_time))
        assertTrue(root.findViewById<View>(R.id.widget_date).contentDescription.isNullOrEmpty())
        assertTrue(root.findViewById<View>(R.id.fasting_iftar_group).contentDescription.isNullOrEmpty())
    }

    @Test fun fallbackAndMissingTimesAreExplicitAtEverySize() {
        val sample = data(fields = times - PrayerField.SEHRI_END - PrayerField.IFTAR)
        for ((w, h) in listOf(140 to 64, 144 to 150, 286 to 76, 330 to 150)) {
            val root = render("fallback-$w", w, h, sample, midnight.copy(theme = WidgetAppearance.Theme.LIGHT))
            root.checkPair("—", "17:24")
            assertTrue(root.value(R.id.fasting_iftar_label).contains("Maghrib") ||
                root.value(R.id.fasting_note).contains("Maghrib"))
            assertTrue(root.findViewById<View>(R.id.fasting_iftar_group).contentDescription.contains("Maghrib begins"))
        }
        val failure = WidgetSnapshot.create(null, null, null, Instant.EPOCH, true, loadFailed = true)
            .copy(updated = "Fri 20 Feb · 14:00")
        val failed = render("read-failure", 286, 76, failure)
        assertTrue(failed.value(R.id.widget_status).contains("As of"))
    }

    @Suppress("DEPRECATION")
    @Test fun largeSystemTextAndPerPlacementSwitchesKeepTimesLegible() {
        val resources = context.resources
        val original = android.content.res.Configuration(resources.configuration)
        try {
            resources.updateConfiguration(android.content.res.Configuration(original).apply { fontScale = 1.5f },
                resources.displayMetrics)
            val appearance = WidgetAppearance(theme = WidgetAppearance.Theme.AMOLED,
                showCountdown = false, showMosque = false, typography = WidgetAppearance.Typography.EXTRA_LARGE)
            val sample = data("18:00", false)
            for ((w, h) in listOf(140 to 64, 160 to 150, 286 to 74, 360 to 162)) {
                val root = render("large-$w", w, h, sample, appearance)
                root.checkPair("5:12 am", "5:27 pm")
                assertFalse(root.visible(R.id.widget_mosque))
                assertFalse(root.visible(R.id.fasting_clock))
                assertTrue(root.value(R.id.widget_date).contains("21 Feb"))
            }
        } finally {
            resources.updateConfiguration(original, resources.displayMetrics)
        }
    }

    @Test fun staleLargeOptionsStillSupplyACompactVariantAndThePreviewUsesTheHostSize() {
        val snap = data()
        val options = android.os.Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(360f, 162f)))
        }
        val responsive = WidgetUpdater.sizedViews(context, WidgetKind.RAMADAN, snap, options, midnight)
        val selected = RemoteViews::class.java.getDeclaredMethod("getRemoteViewsToApply",
            android.content.Context::class.java, SizeF::class.java)
            .invoke(responsive, context, SizeF(286f, 64f)) as RemoteViews
        render("resized", 286, 64, snap, views = selected).checkPair("05:14", "17:27")
        val preview = requireNotNull(WidgetConfigPreview.render(context, WidgetKind.RAMADAN, snap, 360, 64, midnight))
        assertEquals((64 * context.resources.displayMetrics.density).toInt(), preview.height)
        preview.recycle()
    }

    @Test fun nativePickerShowsOnlyFictionalSamples() {
        val ns = "http://schemas.android.com/apk/res/android"
        val parser = context.resources.getXml(R.xml.widget_ramadan_info)
        try {
            while (parser.next() != org.xmlpull.v1.XmlPullParser.START_TAG) { }
            assertEquals(R.layout.widget_preview_ramadan, parser.getAttributeResourceValue(ns, "previewLayout", 0))
            assertEquals(R.drawable.widget_preview_ramadan, parser.getAttributeResourceValue(ns, "previewImage", 0))
            assertNotNull(context.getDrawable(R.drawable.widget_preview_ramadan))
        } finally { parser.close() }
        val views = RemoteViews(context.packageName, R.layout.widget_preview_ramadan)
        val root = render("picker", 330, 150, views = views)
        fun labels(v: View): List<String> = when (v) {
            is TextView -> listOf(v.text.toString())
            is ViewGroup -> (0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
            else -> emptyList()
        }
        assertEquals(listOf("Sample Mosque", "Fri 20 Feb", "Suhoor", "05:14", "Iftar", "17:27"), labels(root))
    }
}
