package io.github.anaschillin.salah.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Synthetic reference snapshots using actual Android RemoteViews, never user database data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetVisualTest {
    @org.junit.Before fun enableClocks() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.of(2026, 12, 24)
    private val zone = ZoneId.of("Europe/London")
    private val times = mapOf(
        PrayerField.SUNRISE to LocalTime.of(8, 20), PrayerField.JUMUAH_KHUTBAH to LocalTime.of(12, 25),
        PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
        PrayerField.DHUHR_BEGIN to LocalTime.of(12, 10), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 9), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 55), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(15, 58),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 3), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val table = Timetable(listOf(DayRow(today, times), DayRow(today.plusDays(1), times)), "synthetic visual fixture")
    private fun snapshot(at: String) = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse(at), true).forHostClock()

    private fun render(name: String, widthDp: Int, heightDp: Int, views: RemoteViews): android.view.ViewGroup {
        val density = context.resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        val root = views.apply(context, FrameLayout(context)) as android.view.ViewGroup
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val refresh = root.findViewById<TextView>(R.id.widget_refresh)
        val expectsRefresh = when {
            name.startsWith("strip") -> widthDp >= 270 && heightDp >= 200
            name.startsWith("upcoming") -> heightDp > 115
            else -> true
        }
        assertTrue("$name: appropriate refresh visibility", refresh.visibility == if (expectsRefresh) View.VISIBLE else View.GONE)
        if (expectsRefresh) {
            assertTrue("$name: refresh target", refresh.width >= 48 * density && refresh.height >= 48 * density)
            val glyphSp = if (name.startsWith("strip")) 15 else 20
            // Android 14 uses non-linear font scaling. Match the same sp conversion as the launcher.
            val expectedPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                glyphSp.toFloat(), refresh.resources.displayMetrics)
            assertTrue("$name: consistently fitted refresh glyph (${refresh.textSize} vs $expectedPx)",
                kotlin.math.abs(refresh.textSize - expectedPx) < 1f)
            assertTrue("$name: refresh icon fits its target", refresh.layout.height <= refresh.height &&
                refresh.layout.getLineWidth(0) <= refresh.width + 1 && refresh.layout.getEllipsisCount(0) == 0)
        }
        val mosque = root.findViewById<TextView>(R.id.widget_mosque)
        val mosqueBounds = android.graphics.Rect(0, 0, mosque.width, mosque.height)
        root.offsetDescendantRectToMyCoords(mosque, mosqueBounds)
        val refreshBounds = android.graphics.Rect(0, 0, refresh.width, refresh.height)
        root.offsetDescendantRectToMyCoords(refresh, refreshBounds)
        if (mosque.visibility == View.VISIBLE) {
            assertTrue("$name: safe title inset", mosqueBounds.left >= 12 * density && mosqueBounds.top >= 8 * density)
            if (expectsRefresh) assertTrue("$name: title does not overlap refresh", mosqueBounds.right <= refreshBounds.left)
            else assertTrue("$name: title inside padded bounds", mosqueBounds.right <= root.width - root.paddingRight)
            assertTrue("$name: title fits its line height", mosque.layout.height <= mosque.height)
            if (name.startsWith("strip-both")) assertTrue("$name: header date and row order visible", mosque.layout.getEllipsisCount(0) == 0 && mosque.layout.getLineEnd(0) == mosque.text.length)
        }
        assertTrue("$name: bottom inset", root.paddingBottom >= 8 * density)
        if (!name.startsWith("strip")) {
            val date = root.findViewById<TextView>(R.id.widget_date)
            val dateLayout = date.layout
            if (!name.startsWith("square")) {
                val dateBounds = android.graphics.Rect(0, 0, date.width, date.height)
                root.offsetDescendantRectToMyCoords(date, dateBounds)
                if (expectsRefresh) assertTrue("$name: date stays before refresh", dateBounds.right <= refreshBounds.left)
                else assertTrue("$name: date inside padded bounds", dateBounds.right <= root.width - root.paddingRight)
            }
            assertTrue("$name: date is never truncated", dateLayout.lineCount >= 1 &&
                dateLayout.getLineEnd(dateLayout.lineCount - 1) == date.text.length &&
                (0 until dateLayout.lineCount).all { dateLayout.getEllipsisCount(it) == 0 && dateLayout.getLineWidth(it) <= date.width + 1 } &&
                dateLayout.height <= date.height)
        }
        if (name.startsWith("hub")) {
            if (root.findViewById<View>(R.id.hub_upcoming).visibility == View.VISIBLE) {
                for (id in listOf(R.id.hub_salah_label, R.id.hub_jamaat_label)) {
                    val label = root.findViewById<TextView>(id)
                    val layout = label.layout
                    assertTrue("$name: complete upcoming label ${label.text}", layout.height <= label.height &&
                        layout.getLineEnd(0) == label.text.length && layout.getEllipsisCount(0) == 0 &&
                        layout.getLineWidth(0) <= label.width + 1)
                }
            }
            val settings = root.findViewById<View>(R.id.hub_settings)
            val settingsBounds = android.graphics.Rect(0, 0, settings.width, settings.height)
            root.offsetDescendantRectToMyCoords(settings, settingsBounds)
            assertTrue("$name: settings target", settings.width >= 48 * density && settings.height >= 48 * density)
            assertTrue("$name: independent action targets", settingsBounds.right <= refreshBounds.left)
            for (id in listOf(R.id.hub_upcoming, R.id.hub_countdown, R.id.hub_strip_one,
                R.id.hub_strip_both, R.id.hub_daily, R.id.hub_upcoming_estimate)) {
                val module = root.findViewById<View>(id)
                if (module.visibility == View.VISIBLE) {
                    val bounds = android.graphics.Rect(0, 0, module.width, module.height)
                    root.offsetDescendantRectToMyCoords(module, bounds)
                    assertTrue("$name: actions above visible module", bounds.top >= refreshBounds.bottom)
                }
            }
        }
        if (name.startsWith("upcoming") && root.findViewById<View>(R.id.widget_events).visibility == View.VISIBLE) {
            val beginning = root.findViewById<TextView>(R.id.widget_next_salah)
            val jamaat = root.findViewById<TextView>(R.id.widget_next_jamaat)
            val beginningLabel = root.findViewById<TextView>(R.id.widget_next_salah_label)
            val jamaatLabel = root.findViewById<TextView>(R.id.widget_next_jamaat_label)
            fun bounds(view: View) = android.graphics.Rect(0, 0, view.width, view.height).also {
                root.offsetDescendantRectToMyCoords(view, it)
            }
            assertTrue("$name: beginning left, Jamaat right", bounds(beginning).right <= bounds(jamaat).left)
            assertTrue("$name: equal time text sizes", kotlin.math.abs(beginning.textSize - jamaat.textSize) <= density)
            assertTrue("$name: equal bold time fonts", beginning.typeface.style == jamaat.typeface.style &&
                beginning.typeface.isBold)
            assertTrue("$name: times aligned", bounds(beginning).top == bounds(jamaat).top)
            if (expectsRefresh) assertTrue("$name: refresh does not cover prayer content",
                refreshBounds.bottom <= bounds(beginningLabel).top && refreshBounds.bottom <= bounds(jamaatLabel).top)
            assertTrue("$name: symmetric side insets", root.paddingLeft == root.paddingRight)
            assertTrue("$name: bottom padding", root.paddingBottom >= (if (heightDp < 80) 8 else 10) * density)
            for ((label, time) in listOf(beginningLabel to beginning, jamaatLabel to jamaat)) {
                for (view in listOf(label, time)) {
                    val layout = view.layout
                    assertTrue("$name: complete single line ${view.text}", layout.lineCount == 1 &&
                        layout.getLineEnd(0) == view.text.length && layout.getEllipsisCount(0) == 0 &&
                        layout.getLineWidth(0) <= view.width + 1 && layout.height <= view.height)
                }
                assertTrue("$name: label and time adjacent", bounds(time).top - bounds(label).bottom in 0..(4 * density + 1).toInt())
            }
        }
        if (name.startsWith("square") || name.startsWith("strip") && root.findViewById<View>(R.id.widget_events).visibility == View.VISIBLE) {
            val ids = if (name.startsWith("square")) intArrayOf(R.id.widget_square_label, R.id.widget_square_time, R.id.widget_square_countdown, R.id.widget_date)
                else intArrayOf(R.id.widget_strip_0, R.id.widget_strip_1, R.id.widget_strip_2,
                    R.id.widget_strip_3, R.id.widget_strip_4, R.id.widget_strip_label_0, R.id.widget_strip_label_1, R.id.widget_strip_label_2, R.id.widget_strip_label_3, R.id.widget_strip_label_4)
            val checkIds = if (name.startsWith("strip-both")) ids + intArrayOf(R.id.widget_strip_begin_0, R.id.widget_strip_begin_1,
                R.id.widget_strip_begin_2, R.id.widget_strip_begin_3, R.id.widget_strip_begin_4) else ids
            for (id in checkIds) {
                val cell = root.findViewById<TextView>(id)
                if (name.startsWith("square") && cell.visibility != View.VISIBLE || name.startsWith("square") && id != R.id.widget_date && root.findViewById<View>(R.id.widget_events).visibility != View.VISIBLE) continue
                val layout = cell.layout
                assertTrue("$name: cell ${cell.text} height fits (${layout.height} <= ${cell.height}, textPx=${cell.textSize})", layout.height <= cell.height)
                assertTrue("$name: cell ${cell.text} not truncated", layout.getLineEnd(layout.lineCount - 1) == cell.text.length)
                for (line in 0 until layout.lineCount) {
                    assertTrue("$name: cell ${cell.text} width fits (${layout.getLineWidth(line)} <= ${cell.width})", layout.getLineWidth(line) <= cell.width + 1)
                    assertTrue("$name: cell ${cell.text} not ellipsized", layout.getEllipsisCount(line) == 0)
                }
            }
        }
        if (name.startsWith("square")) {
            val time = root.findViewById<TextView>(R.id.widget_square_time)
            val status = root.findViewById<TextView>(R.id.widget_status)
            if (root.findViewById<View>(R.id.widget_events).visibility == View.VISIBLE) {
                assertTrue("$name: published hero time minimum", time.textSize >= 24 * density && time.typeface.isBold)
                val label = root.findViewById<TextView>(R.id.widget_square_label)
                val countdown = root.findViewById<TextView>(R.id.widget_square_countdown)
                if (label.visibility == View.VISIBLE) assertTrue("$name: label floor", label.textSize >= 12 * density)
                if (countdown.visibility == View.VISIBLE) assertTrue("$name: estimate floor", countdown.textSize >= 12 * density)
            } else {
                assertTrue("$name: explicit status fallback", status.visibility == View.VISIBLE && status.text.isNotEmpty())
            }
        }
        if (name.startsWith("strip") && root.findViewById<View>(R.id.widget_events).visibility == View.VISIBLE) {
            val row = root.findViewById<View>(R.id.widget_events)
            assertTrue("$name: five columns use the full padded width", row.width == root.width - root.paddingLeft - root.paddingRight)
            if (expectsRefresh) {
                val rowBounds = android.graphics.Rect(0, 0, row.width, row.height)
                root.offsetDescendantRectToMyCoords(row, rowBounds)
                assertTrue("$name: refresh above all five columns", refreshBounds.bottom <= rowBounds.top)
            }
            val labelIds = intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_label_1, R.id.widget_strip_label_2, R.id.widget_strip_label_3, R.id.widget_strip_label_4)
            val valueIds = intArrayOf(R.id.widget_strip_0, R.id.widget_strip_1, R.id.widget_strip_2, R.id.widget_strip_3, R.id.widget_strip_4)
            fun inkBounds(id: Int): Pair<Float, Float> {
                val text = root.findViewById<TextView>(id)
                val bounds = android.graphics.Rect(0, 0, text.width, text.height)
                root.offsetDescendantRectToMyCoords(text, bounds)
                val layout = text.layout
                return (bounds.left + layout.getLineLeft(0)) to
                    (bounds.left + layout.getLineRight(0))
            }
            for (ids in listOf(labelIds, valueIds)) {
                for (i in 0 until ids.lastIndex) {
                    assertTrue("$name: distinguishable neighbouring columns",
                        inkBounds(ids[i + 1]).first - inkBounds(ids[i]).second >= 4 * density - 1)
                }
            }
            if (!name.startsWith("strip-both") && heightDp < 112) {
                assertTrue("$name: compact numbers do not overwhelm the strip",
                    root.findViewById<TextView>(valueIds[0]).textSize <= 19 * context.resources.displayMetrics.scaledDensity + 1)
            }
            for (i in labelIds.indices) {
                val label = root.findViewById<TextView>(labelIds[i])
                val value = root.findViewById<TextView>(valueIds[i])
                val labelInkBottom = label.top + label.height // bottom-aligned text
                val begin = if (name.startsWith("strip-both")) (label.parent as android.view.ViewGroup).getChildAt(1) else value
                val valueInkTop = begin.top // top-aligned text
                assertTrue("$name: label and time adjacent", valueInkTop - labelInkBottom in 0..(2 * density).toInt())
                val column = label.parent as View
                assertTrue("$name: centered label and value group", kotlin.math.abs(label.top - (column.height - value.bottom)) <= 2 * density)
                if (name.startsWith("strip-both")) assertTrue("$name: beginning and Jamaat adjacent", value.top == begin.bottom)
                else if (!name.contains("12h")) assertTrue("$name: readable 24-hour value", value.textSize >= (if (widthDp >= 270) 13 else 11) * density)
            }
        }
        if (name.startsWith("daily") && root.findViewById<View>(R.id.widget_table).visibility == View.VISIBLE) {
            val rows = intArrayOf(R.id.widget_row_0, R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4).map { root.findViewById<View>(it) }
            val names = intArrayOf(R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3, R.id.widget_name_4).map { root.findViewById<TextView>(it) }
            val beginIds = intArrayOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3, R.id.widget_begin_4)
            val jamaatIds = intArrayOf(R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2, R.id.widget_jamaat_3, R.id.widget_jamaat_4)
            for (i in rows.indices) {
                assertTrue("$name: row $i text fits", names[i].layout.height <= rows[i].height)
                for (cell in listOf(names[i], root.findViewById<TextView>(beginIds[i]), root.findViewById<TextView>(jamaatIds[i]))) {
                    val layout = cell.layout
                    assertTrue("$name: complete cell ${cell.text}", layout.height <= rows[i].height &&
                        layout.getLineEnd(layout.lineCount - 1) == cell.text.length &&
                        (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= cell.width + 1 })
                }
            }
            if (name.contains("no-khutbah")) {
                assertTrue("$name: Jumu'ah has no extra reserved space", kotlin.math.abs(rows[1].height - rows[2].height) <= 2 * density)
                assertTrue("$name: Sunrise belongs to Fajr without reserving Khutbah space", rows[0].height >= rows[2].height)
            }
        }
        if (name.startsWith("daily") || name.startsWith("hub")) {
            val isHub = name.startsWith("hub")
            val contexts = if (isHub) listOf(
                Triple(R.id.hub_fajr_context, R.id.hub_table_row_0, R.id.hub_table_row_1),
                Triple(R.id.hub_friday_context, R.id.hub_table_row_1, R.id.hub_table_row_2))
            else listOf(
                Triple(R.id.widget_fajr_context, R.id.widget_row_0, R.id.widget_row_1),
                Triple(R.id.widget_friday_context, R.id.widget_row_1, R.id.widget_row_2))
            for ((id, preceding, following) in contexts) {
                val cell = root.findViewById<TextView>(id)
                if (cell.visibility != View.VISIBLE) continue
                val l = cell.layout
                assertTrue("$name: complete contextual time ${cell.text}", l.lineCount == 1 &&
                    l.getLineEnd(0) == cell.text.length && l.getEllipsisCount(0) == 0 &&
                    l.getLineWidth(0) <= cell.width - cell.paddingLeft - cell.paddingRight + 1 &&
                    l.height <= cell.height)
                fun bounds(v: View) = android.graphics.Rect(0, 0, v.width, v.height).also { root.offsetDescendantRectToMyCoords(v, it) }
                val prayer = root.findViewById<View>(preceding)
                val nameId = when (id) {
                    R.id.hub_fajr_context -> R.id.hub_table_name_0
                    R.id.hub_friday_context -> R.id.hub_table_name_1
                    R.id.widget_fajr_context -> R.id.widget_name_0
                    else -> R.id.widget_name_1
                }
                val inner = bounds(cell)
                val outer = bounds(prayer)
                val label = bounds(root.findViewById<View>(nameId))
                assertTrue("$name: context lies inside its prayer row", inner.top >= outer.top && inner.bottom <= outer.bottom &&
                    inner.left == label.left && inner.bottom <= bounds(root.findViewById<View>(following)).top)
                assertTrue("$name: context immediately follows name", inner.top - label.bottom in 0..(4 * density).toInt())
            }
        }
        // A constrained host may show a truthful next-event summary instead of
        // forcing undersized text into the full table/strip/hero.
        val dataId = if (name.startsWith("daily")) R.id.widget_table else R.id.widget_events
        if (!name.startsWith("hub") && root.findViewById<View>(dataId).visibility == View.GONE) {
            val status = root.findViewById<TextView>(R.id.widget_status)
            assertTrue("$name: explicit compact fallback", status.visibility == View.VISIBLE && status.text.isNotEmpty())
            assertTrue("$name: fallback fits host", status.layout.height <= status.height &&
                status.layout.getLineEnd(status.layout.lineCount - 1) == status.text.length)
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.density = context.resources.displayMetrics.densityDpi
        root.draw(Canvas(bitmap))
        val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        assertTrue(file.length() > 1000L)
        bitmap.recycle()
        return root
    }

    @Test fun pickerPreviewsUseSyntheticNativeLayoutsAndHaveLegacyImages() {
        val entries = listOf(
            Triple(R.xml.widget_daily_info, "daily", 320 to 240),
            Triple(R.xml.widget_upcoming_info, "upcoming", 320 to 92),
            Triple(R.xml.widget_square_info, "square", 160 to 190),
            Triple(R.xml.widget_strip_info, "strip", 320 to 92),
            Triple(R.xml.widget_hub_info, "hub", 320 to 390))
        val ns = "http://schemas.android.com/apk/res/android"
        val density = context.resources.displayMetrics.density
        for ((provider, name, dims) in entries) {
            val parser = context.resources.getXml(provider)
            try {
                while (parser.next() != org.xmlpull.v1.XmlPullParser.START_TAG) { }
                val layout = parser.getAttributeResourceValue(ns, "previewLayout", 0)
                val drawable = parser.getAttributeResourceValue(ns, "previewImage", 0)
                val description = parser.getAttributeResourceValue(ns, "description", 0)
                assertTrue("$name picker metadata", layout != 0 && drawable != 0 && description != 0)
                assertTrue(context.getString(description).isNotBlank())
                assertTrue(context.getDrawable(drawable) != null)
                val root = RemoteViews(context.packageName, layout).apply(context, FrameLayout(context))
                val w = (dims.first * density).toInt()
                val h = (dims.second * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w, h)
                fun texts(v: View): List<TextView> = if (v is TextView) listOf(v)
                    else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
                    else emptyList()
                val visible = texts(root).filter { it.visibility == View.VISIBLE }
                if (name != "strip") assertTrue("$name contains sample date", visible.any { it.text.contains("Thu 24 Dec") })
                else assertTrue("Strip has no routine date header", visible.none { it.text.contains("Thu 24 Dec") })
                if (name == "daily" || name == "hub") assertTrue(visible.any { it.text == "Begins" })
                if (name in listOf("daily", "hub", "strip")) assertTrue(visible.any { it.text == "Jamaat" })
                assertTrue("$name contains sample time", visible.any { it.text.contains("15:00") })
                assertTrue("$name contains no live loading status", visible.none { it.text.contains("Loading") })
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.density = context.resources.displayMetrics.densityDpi
                root.draw(Canvas(bitmap))
                val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
                File(dir, "picker-$name.png").outputStream().use {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                bitmap.recycle()
            } finally { parser.close() }
        }
    }

    @Test fun timeHeadingsFitTheirPublishedRowsAndColumnsInEveryMode() = checkTimeHeadings("", 460)

    @Test fun timeHeadingsFitWithLargerSystemText() {
        val resources = context.resources
        val old = android.content.res.Configuration(resources.configuration)
        val large = android.content.res.Configuration(old).apply { fontScale = 1.5f }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(large, resources.displayMetrics)
        try {
            checkTimeHeadings("-large-system", 520)
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(old, resources.displayMetrics)
        }
    }

    private fun checkTimeHeadings(suffix: String, hubHeight: Int) {
        fun heading(root: android.view.ViewGroup, id: Int, title: String, value: Int, strip: Boolean, show: Boolean = true) {
            val label = root.findViewById<TextView>(id)
            assertEquals(title, if (show) View.VISIBLE else View.GONE, label.visibility)
            if (!show) return
            val time = root.findViewById<TextView>(value)
            assertEquals(title, label.text.toString())
            for (v in listOf(label, time)) {
                val layout = v.layout
                assertTrue("Complete ${v.text}", v.width > 0 && layout.height <= v.height &&
                    layout.getLineEnd(layout.lineCount - 1) == v.text.length &&
                    (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= v.width + 1 })
            }
            fun bounds(v: View) = android.graphics.Rect(0, 0, v.width, v.height).also {
                root.offsetDescendantRectToMyCoords(v, it)
            }
            val h = bounds(label)
            val b = bounds(time)
            assertTrue("$title $h aligns with ${time.text} $b", if (strip)
                h.right <= b.left && b.centerY() in h.top..h.bottom
            else h.bottom <= b.top && b.centerX() in h.left..h.right)
        }
        for (use24h in listOf(true, false)) {
            val data = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T14:12:00Z"), use24h).forHostClock()
            val key = (if (use24h) "24h" else "12h") + suffix
            val daily = render("daily-headings-$key", 330, 300, WidgetUpdater.dailyViews(context, data, 330, 300))
            heading(daily, R.id.widget_heading_begin, "Begins", R.id.widget_begin_0, false)
            heading(daily, R.id.widget_heading_jamaat, "Jamaat", R.id.widget_jamaat_0, false)
            for (mode in WidgetAppearance.StripContent.values()) {
                val style = WidgetAppearance(stripContent = mode, hubDailyContent = mode,
                    typography = WidgetAppearance.Typography.EXTRA_LARGE)
                val begin = mode != WidgetAppearance.StripContent.JAMAAT
                val jamaat = mode != WidgetAppearance.StripContent.BEGINNING
                val both = begin && jamaat
                val slug = "${mode.name.lowercase()}-headings-$key"
                val strip = render("strip-$slug", 330, 164, WidgetUpdater.stripViews(context, data, 330, style, 164))
                assertEquals(View.VISIBLE, strip.findViewById<View>(R.id.widget_events).visibility)
                heading(strip, R.id.strip_heading_begin, "Begins", if (both) R.id.widget_strip_begin_0 else R.id.widget_strip_0, true, begin)
                heading(strip, R.id.strip_heading_jamaat, "Jamaat", R.id.widget_strip_0, true, jamaat)
                val hub = render("hub-$slug", 330, hubHeight, WidgetUpdater.hubViews(context, data, 330, hubHeight, style))
                heading(hub, R.id.hub_table_header_begin, "Begins", R.id.hub_table_begin_0, false, begin)
                heading(hub, R.id.hub_table_header_jamaat, "Jamaat", R.id.hub_table_jamaat_0, false, jamaat)
                if (both) {
                    heading(hub, R.id.hub_strip_both_heading_begin, "Begins", R.id.hub_strip_both_begin_0, true)
                    heading(hub, R.id.hub_strip_both_heading_jamaat, "Jamaat", R.id.hub_strip_both_time_0, true)
                } else {
                    heading(hub, R.id.hub_strip_one_heading_begin, "Begins", R.id.hub_strip_one_time_0, true, begin)
                    heading(hub, R.id.hub_strip_one_heading_jamaat, "Jamaat", R.id.hub_strip_one_time_0, true, jamaat)
                }
            }
        }
    }

    @Test fun dashboardFirstConfirmedPlacementPreview() {
        val ledger = context.getSharedPreferences("widget_dashboard_placements", 0)
        ledger.edit().clear().commit()
        WidgetAppearance.remove(context, intArrayOf(353))
        try {
            WidgetAppearance.observeHubPlacements(context, intArrayOf())
            WidgetAppearance.observeHubPlacements(context, intArrayOf(353))
            val appearance = WidgetAppearance.read(context, 353, WidgetKind.HUB)
            val active = snapshot("2026-12-24T14:12:00Z")
            val root = render("hub-new-dashboard", 320, 390,
                WidgetUpdater.hubViews(context, active, 320, 390, appearance))
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hub_daily).visibility)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hub_header).visibility)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.hub_countdown).visibility)
            assertEquals(View.GONE, root.findViewById<View>(R.id.hub_upcoming).visibility)
            assertEquals(View.GONE, root.findViewById<View>(R.id.hub_strip_one).visibility)
            assertEquals(View.GONE, root.findViewById<View>(R.id.hub_strip_both).visibility)
        } finally {
            ledger.edit().clear().commit()
            WidgetAppearance.remove(context, intArrayOf(353))
        }
    }

    @Test fun dashboardSectionsReflowAndKeepPublishedTimes() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val defaults = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val full = render("hub-all", 320, 390,
            WidgetUpdater.hubViews(context, active, 320, 390, defaults))
        val ids = listOf(R.id.hub_upcoming, R.id.hub_countdown, R.id.hub_strip_both, R.id.hub_daily)
        assertTrue(ids.all { full.findViewById<View>(it).visibility == View.VISIBLE })
        assertTrue(full.findViewById<View>(R.id.hub_strip_one).visibility == View.GONE)
        fun checkTimes(root: View, id: Int) {
            val view = root.findViewById<TextView>(id)
            val layout = view.layout
            assertTrue("Dashboard cell ${view.text} fits", layout.height <= view.height &&
                layout.getLineEnd(layout.lineCount - 1) == view.text.length &&
                (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= view.width + 1 })
        }
        for (id in listOf(R.id.hub_salah_time, R.id.hub_jamaat_time, R.id.hub_countdown_time,
            R.id.hub_strip_both_begin_0, R.id.hub_strip_both_time_4, R.id.hub_table_jamaat_4)) {
            checkTimes(full, id)
        }
        val twelve = WidgetSnapshot.create(table, "A Very Long Mosque Name That Must Not Hide The Date", zone,
            Instant.parse("2026-12-24T14:12:00Z"), false).forHostClock()
        render("hub-12h-long-name", 320, 390,
            WidgetUpdater.hubViews(context, twelve, 320, 390, defaults))
        val onlyUpcoming = defaults.copy(hubModules = WidgetAppearance.HubModule.UPCOMING.bit)
        val compact = render("hub-upcoming-only", 320, 390,
            WidgetUpdater.hubViews(context, active, 320, 390, onlyUpcoming))
        assertTrue(ids.drop(1).all { compact.findViewById<View>(it).visibility == View.GONE })
        assertTrue(compact.findViewById<View>(ids.first()).height > full.findViewById<View>(ids.first()).height)
        val a = full.findViewById<TextView>(R.id.hub_salah_time)
        val b = compact.findViewById<TextView>(R.id.hub_salah_time)
        assertTrue(b.textSize > a.textSize && b.text == a.text)
        val min = render("hub-minimum", 250, 280,
            WidgetUpdater.hubViews(context, active, 250, 280, defaults))
        assertTrue(min.findViewById<View>(R.id.hub_compact_notice).visibility == View.VISIBLE)
        assertTrue(min.findViewById<View>(R.id.hub_upcoming).visibility == View.VISIBLE)
        assertTrue(min.findViewById<View>(R.id.hub_daily).visibility == View.VISIBLE)
        assertTrue(min.findViewById<View>(R.id.hub_strip_both).visibility == View.GONE)
        assertTrue(min.findViewById<View>(R.id.hub_countdown).visibility == View.GONE)
        for (id in listOf(R.id.hub_salah_time, R.id.hub_jamaat_time, R.id.hub_table_begin_4,
            R.id.hub_table_jamaat_4, R.id.hub_upcoming_estimate, R.id.hub_compact_notice)) checkTimes(min, id)
        assertTrue(min.findViewById<TextView>(R.id.hub_table_jamaat_4).text.toString() == "18:15")
        // Reapply the same preferences at a larger host size; no settings write required.
        WidgetUpdater.hubViews(context, active, 320, 390, defaults).reapply(context, min)
        assertTrue(ids.all { min.findViewById<View>(it).visibility == View.VISIBLE })
        assertTrue(min.findViewById<View>(R.id.hub_compact_notice).visibility == View.GONE)
        val stripOnly = defaults.copy(hubModules = WidgetAppearance.HubModule.STRIP.bit)
        val expanded = render("hub-strip-only", 320, 390,
            WidgetUpdater.hubViews(context, active, 320, 390, stripOnly))
        assertTrue(expanded.findViewById<TextView>(R.id.hub_strip_both_time_4).textSize >
            full.findViewById<TextView>(R.id.hub_strip_both_time_4).textSize)
        val empty = render("hub-none", 320, 390,
            WidgetUpdater.hubViews(context, active, 320, 390, defaults.copy(hubModules = 0)))
        assertTrue(ids.all { empty.findViewById<View>(it).visibility == View.GONE })
        assertTrue(empty.findViewById<TextView>(R.id.widget_status).text.toString().contains("Choose dashboard sections"))
    }

    @Test fun dashboardCompactPreservesDateAndSettingsAndSeparateEstimate() {
        val tomorrow = WidgetSnapshot.create(table, "Long Masjid Name That May Ellipsize", zone,
            Instant.parse("2026-12-24T20:12:00Z"), false).forHostClock()
        val all = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val compact = render("hub-compact-12h-tomorrow", 250, 280,
            WidgetUpdater.hubViews(context, tomorrow, 250, 280, all))
        assertTrue(compact.findViewById<TextView>(R.id.widget_date).text.toString() == tomorrow.dailyDate)
        assertTrue(compact.findViewById<TextView>(R.id.hub_salah_time).text.toString() == tomorrow.salahDisplay!!.time)
        assertTrue(compact.findViewById<TextView>(R.id.hub_jamaat_time).text.toString() == tomorrow.jamaatDisplay!!.time)
        assertTrue(compact.findViewById<View>(R.id.hub_upcoming_estimate).visibility == View.VISIBLE)

        val simple = all.copy(hubModules = WidgetAppearance.HubModule.UPCOMING.bit or WidgetAppearance.HubModule.DAILY.bit)
        val active = snapshot("2026-12-24T14:12:00Z")
        val shown = render("hub-simplified", 320, 390, WidgetUpdater.hubViews(context, active, 320, 390, simple))
        val hidden = render("hub-simplified-no-estimate", 320, 390,
            WidgetUpdater.hubViews(context, active, 320, 390, simple.copy(showCountdown = false)))
        assertTrue(shown.findViewById<View>(R.id.hub_upcoming_estimate).visibility == View.VISIBLE)
        assertTrue(hidden.findViewById<View>(R.id.hub_upcoming_estimate).visibility == View.GONE)
        assertTrue(hidden.findViewById<View>(R.id.hub_daily).height > shown.findViewById<View>(R.id.hub_daily).height)
        val missing = WidgetSnapshot.create(null, null, null, Instant.parse("2026-12-24T14:12:00Z"), true, true)
        val empty = render("hub-compact-unavailable", 250, 280,
            WidgetUpdater.hubViews(context, missing, 250, 280, all))
        assertTrue(empty.findViewById<View>(R.id.widget_status).visibility == View.VISIBLE)
        assertTrue(empty.findViewById<View>(R.id.hub_upcoming).visibility == View.GONE)
        assertTrue(empty.findViewById<View>(R.id.hub_compact_notice).visibility == View.GONE)
    }

    @Test fun dashboardAllModuleCombinationsAndIndependentDailyColumns() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val defaults = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val ids = listOf(R.id.hub_upcoming, R.id.hub_countdown, R.id.hub_strip_both, R.id.hub_daily)
        for (mask in 0..15) {
            val views = WidgetUpdater.hubViews(context, active, 320, 390, defaults.copy(hubModules = mask))
            val root = views.apply(context, FrameLayout(context))
            ids.forEachIndexed { i, id ->
                assertTrue("Mask $mask, section $i", root.findViewById<View>(id).visibility ==
                    if (mask and (1 shl i) != 0) View.VISIBLE else View.GONE)
            }
        }
        val daily = defaults.copy(hubModules = WidgetAppearance.HubModule.DAILY.bit)
        val both = render("hub-daily-both", 320, 390, WidgetUpdater.hubViews(context, active, 320, 390, daily))
        for (mode in listOf(WidgetAppearance.StripContent.BEGINNING, WidgetAppearance.StripContent.JAMAAT)) {
            val single = render("hub-daily-${mode.name.lowercase()}", 320, 390,
                WidgetUpdater.hubViews(context, active, 320, 390, daily.copy(hubDailyContent = mode)))
            val begin = mode == WidgetAppearance.StripContent.BEGINNING
            val shown = if (begin) R.id.hub_table_begin_4 else R.id.hub_table_jamaat_4
            val hidden = if (begin) R.id.hub_table_jamaat_4 else R.id.hub_table_begin_4
            val cell = single.findViewById<TextView>(shown)
            assertTrue(single.findViewById<View>(hidden).visibility == View.GONE)
            assertTrue(single.findViewById<View>(if (begin) R.id.hub_table_header_jamaat else R.id.hub_table_header_begin).visibility == View.GONE)
            assertTrue(cell.width > both.findViewById<View>(shown).width)
            assertTrue(cell.text == both.findViewById<TextView>(shown).text)
            assertTrue(cell.layout.getLineEnd(cell.layout.lineCount - 1) == cell.text.length && cell.layout.height <= cell.height)
        }
    }

    @Test fun hiddenOptionalContentReclaimsSpaceWithoutHidingPublishedDateOrTimes() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val default = WidgetAppearance()
        val noMosque = default.copy(showMosque = false)
        val noCountdown = default.copy(showCountdown = false)
        val minimal = noMosque.copy(showCountdown = false)
        fun font(root: View, id: Int) = root.findViewById<TextView>(id).textSize
        fun height(root: View, id: Int) = root.findViewById<View>(id).height
        fun value(root: View, id: Int) = root.findViewById<TextView>(id).text.toString()

        val square = render("square-full-context", 220, 140,
            WidgetUpdater.squareViews(context, active, default, 220, 140))
        val squareCompact = render("square-no-mosque", 220, 140,
            WidgetUpdater.squareViews(context, active, noMosque, 220, 140))
        val squareMinimal = render("square-no-countdown", 220, 140,
            WidgetUpdater.squareViews(context, active, minimal, 220, 140))
        assertTrue("Hiding square title preserves the action area", height(squareCompact, R.id.widget_events) >=
            height(square, R.id.widget_events))
        assertTrue("Hiding square title and countdown preserves or enlarges time", font(squareMinimal, R.id.widget_square_time) >=
            font(square, R.id.widget_square_time))
        assertTrue(value(squareMinimal, R.id.widget_square_time).contains(active.jamaatDisplay!!.time))
        assertTrue(squareMinimal.findViewById<View>(R.id.widget_square_countdown).visibility == View.GONE)
        assertTrue(value(squareMinimal, R.id.widget_date) == value(square, R.id.widget_date))
        render("square-narrow-no-mosque", 96, 96,
            WidgetUpdater.squareViews(context, active, minimal, 96, 96))

        val daily = render("daily-full-context", 320, 190,
            WidgetUpdater.dailyViews(context, active, 320, 190))
        val dailyCompact = render("daily-no-mosque", 320, 190,
            WidgetUpdater.dailyViews(context, active, 320, 190, noMosque))
        assertTrue("Daily table retains safe refresh action budget", height(dailyCompact, R.id.widget_table) >=
            height(daily, R.id.widget_table))
        assertTrue("Daily times gain available size", font(dailyCompact, R.id.widget_jamaat_2) >=
            font(daily, R.id.widget_jamaat_2))
        assertTrue(value(dailyCompact, R.id.widget_date) == value(daily, R.id.widget_date))

        val upcoming = render("upcoming-full-context", 286, 92,
            WidgetUpdater.upcomingViews(context, active, 286, 92))
        val upcomingCompact = render("upcoming-no-countdown", 286, 92,
            WidgetUpdater.upcomingViews(context, active, 286, 92, noCountdown))
        assertTrue("Shorter inline label can use freed width", font(upcomingCompact, R.id.widget_next_jamaat_label) >=
            font(upcoming, R.id.widget_next_jamaat_label))
        assertTrue("Time remains at least as large", font(upcomingCompact, R.id.widget_next_jamaat) >=
            font(upcoming, R.id.widget_next_jamaat))
        assertTrue(value(upcomingCompact, R.id.widget_next_jamaat) == value(upcoming, R.id.widget_next_jamaat))
        render("upcoming-no-mosque", 286, 92,
            WidgetUpdater.upcomingViews(context, active, 286, 92, minimal))

        val combined = render("strip-both-full-context", 320, 76,
            WidgetUpdater.stripViews(context, active, 320, default.copy(stripContent = WidgetAppearance.StripContent.BOTH), 76))
        val single = render("strip-single-reclaimed", 320, 76,
            WidgetUpdater.stripViews(context, active, 320, default, 76))
        assertTrue("Disabling beginnings retains a legible single row",
            font(single, R.id.widget_strip_2) >= 14 * context.resources.displayMetrics.density)
    }

    @Test fun renderSquareStates() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val evening12h = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T20:33:00Z"), false).forHostClock()
        val noon12h = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T12:00:00Z"), false).forHostClock()
        render("square-minimum", 120, 128, WidgetUpdater.squareViews(context, active, WidgetAppearance(), 120, 128))
        render("square-stretched", 134, 170, WidgetUpdater.squareViews(context, active, WidgetAppearance(), 134, 170))
        render("square-tall", 150, 210, WidgetUpdater.squareViews(context, active, WidgetAppearance(), 150, 210))
        render("square-minimum-12h", 120, 128, WidgetUpdater.squareViews(context, evening12h, WidgetAppearance(), 120, 128))
        render("square-tomorrow-12h", 150, 156, WidgetUpdater.squareViews(context, evening12h, WidgetAppearance(), 150, 156))
        render("square-noon-12h", 120, 128, WidgetUpdater.squareViews(context, noon12h, WidgetAppearance(), 120, 128))
    }

    @Test fun renderStripStates() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val evening12h = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T20:33:00Z"), false).forHostClock()
        render("strip-active", 286, 76, WidgetUpdater.stripViews(context, active, 286, WidgetAppearance(), 76))
        render("strip-stretched", 286, 92, WidgetUpdater.stripViews(context, active, 286, WidgetAppearance(), 92))
        render("strip-minimum-12h", 280, 72, WidgetUpdater.stripViews(context, evening12h, 280, WidgetAppearance(), 72))
        render("strip-friday-12h", 300, 80, WidgetUpdater.stripViews(context, evening12h, 300, WidgetAppearance(), 80))
    }

    @Test fun renderFilmstripContentModes() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val evening12h = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T20:33:00Z"), false).forHostClock()
        val both = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val begin = both.copy(stripContent = WidgetAppearance.StripContent.BEGINNING)
        render("strip-both-minimum", 280, 72, WidgetUpdater.stripViews(context, active, 280, both, 72))
        render("strip-both-minimum-12h", 280, 72, WidgetUpdater.stripViews(context, evening12h, 280, both, 72))
        render("strip-both-stretched", 300, 100, WidgetUpdater.stripViews(context, active, 300, both, 100))
        render("strip-beginning", 286, 76, WidgetUpdater.stripViews(context, active, 286, begin, 76))
    }

    @Test fun compactActionsAndExpandedCountdownDoNotStealPrayerSpace() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val slim = render("upcoming-narrow-priority", 180, 64,
            WidgetUpdater.upcomingViews(context, active, 180, 64))
        assertTrue(!slim.findViewById<TextView>(R.id.widget_next_jamaat_label).text.contains("in ~"))
        assertEquals(View.GONE, slim.findViewById<View>(R.id.widget_inline_countdown).visibility)
        assertTrue(slim.findViewById<TextView>(R.id.widget_next_jamaat).contentDescription.contains("Asr Jamaat, 15:00"))
        val tall = render("upcoming-countdown-footer", 320, 212,
            WidgetUpdater.upcomingViews(context, active, 320, 212))
        val footer = tall.findViewById<TextView>(R.id.widget_next_countdown)
        assertClock(tall, R.id.widget_next_countdown, active, 48)
        assertTrue(footer.text.startsWith("in ") && !footer.text.contains("~"))
        assertTrue(footer.layout.height <= footer.height && footer.layout.getEllipsisCount(0) == 0)
        val disabled = render("upcoming-countdown-footer-disabled", 320, 212,
            WidgetUpdater.upcomingViews(context, active, 320, 212, WidgetAppearance(showCountdown = false)))
        assertTrue(disabled.findViewById<View>(R.id.widget_next_countdown).visibility == View.GONE)
        assertTrue(disabled.findViewById<View>(R.id.widget_events).height >
            tall.findViewById<View>(R.id.widget_events).height)
        val strip = render("strip-inline-action", 320, 212,
            WidgetUpdater.stripViews(context, active, 320, WidgetAppearance(), 212))
        val columnIds = listOf(R.id.widget_strip_column_0, R.id.widget_strip_column_1,
            R.id.widget_strip_column_2, R.id.widget_strip_column_3, R.id.widget_strip_column_4)
        assertTrue("Tall filmstrip highlights only the next prayer", columnIds.count { strip.findViewById<View>(it).background != null } == 1)
        assertTrue("Tall highlight wraps its content rather than the entire host",
            strip.findViewById<View>(columnIds[2]).height < strip.findViewById<View>(R.id.widget_events).height)
        assertTrue("Tall next prayer retains a visible non-colour marker",
            strip.findViewById<TextView>(R.id.widget_strip_label_2).text.startsWith("›"))
        val compactStrip = render("strip-compact-highlight", 320, 76,
            WidgetUpdater.stripViews(context, active, 320, WidgetAppearance(), 76))
        assertTrue("Exactly one compact next-prayer column has a highlight",
            columnIds.count { compactStrip.findViewById<View>(it).background != null } == 1)
        WidgetUpdater.stripViews(context, active, 320, WidgetAppearance(), 212)
            .reapply(context, compactStrip)
        assertTrue("Resize to tall retains one grouped highlight",
            columnIds.count { compactStrip.findViewById<View>(it).background != null } == 1)
        val evening = snapshot("2026-12-24T19:00:00Z")
        WidgetUpdater.stripViews(context, evening, 320, WidgetAppearance(), 76)
            .reapply(context, strip)
        assertTrue("Reapply hides the action when shrinking", strip.findViewById<View>(R.id.widget_refresh).visibility == View.GONE)
        assertTrue("The highlight moves to tomorrow's Fajr and clears the old column",
            strip.findViewById<View>(columnIds.first()).background != null &&
                columnIds.drop(1).all { strip.findViewById<View>(it).background == null })
    }

    @Test fun filmstripTextActuallyScalesWithLauncherBounds() {
        val density = context.resources.displayMetrics.density
        val active = snapshot("2026-12-24T14:12:00Z")
        val twelveHour = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T14:12:00Z"), false).forHostClock()
        val both = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val beginning = both.copy(stripContent = WidgetAppearance.StripContent.BEGINNING)
        for ((mode, data) in listOf(both to active, both to twelveHour, beginning to active, WidgetAppearance() to active)) {
            // Simulate the launcher resize callback and regenerated RemoteViews.
            val ids = if (mode.stripContent == WidgetAppearance.StripContent.BOTH)
                intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_begin_0, R.id.widget_strip_0)
                else intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_0)
            fun measure(height: Int, width: Int = 286): List<Float> {
                val root = WidgetUpdater.stripViews(context, data, width, mode, height).apply(context, FrameLayout(context))
                val w = (width * density).toInt()
                val h = (height * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w, h)
                if (root.findViewById<View>(R.id.widget_events).visibility == View.GONE) {
                    assertTrue(root.findViewById<TextView>(R.id.widget_status).text.isNotEmpty())
                    return emptyList()
                }
                return ids.map { id ->
                    val cell = root.findViewById<TextView>(id)
                    val layout = cell.layout
                    assertTrue("Complete ${cell.text} at ${height}dp", layout.lineCount > 0 &&
                        layout.height <= cell.height && layout.getLineEnd(layout.lineCount - 1) == cell.text.length &&
                        (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= cell.width + 1 })
                    if (data === twelveHour && id != R.id.widget_strip_label_0) {
                        val displayed = cell.text
                        assertTrue("Meridiem remains present", displayed.endsWith("AM", ignoreCase = true) || displayed.endsWith("PM", ignoreCase = true))
                        assertTrue("Meridiem uses secondary type without shrinking numeric time",
                            displayed is android.text.Spanned &&
                                displayed.getSpans(0, displayed.length, android.text.style.RelativeSizeSpan::class.java)
                                    .any { displayed.getSpanEnd(it) == displayed.length && it.sizeChange < 1f })
                    }
                    cell.textSize / context.resources.displayMetrics.scaledDensity
                }
            }
            val small = measure(72)
            val compact = measure(92)
            val expanded = measure(160, 320)
            assertTrue("${mode.stripContent}: expanded strip is available", expanded.isNotEmpty())
            if (small.isNotEmpty()) {
                assertTrue("${mode.stripContent}: expanded times do not shrink", expanded.last() >= small.last())
                assertTrue("${mode.stripContent}: label does not shrink", expanded.first() >= small.first())
            }
            if (compact.isNotEmpty()) assertTrue("${mode.stripContent}: 4x1 time remains readable: $compact",
                compact.last() >= (if (data === twelveHour || mode.stripContent == WidgetAppearance.StripContent.BOTH) 10f else 14f))
            assertTrue("${mode.stripContent}: shrinking back is safe", measure(72).zip(small).all { (a, b) -> kotlin.math.abs(a - b) <= 1f })
        }
        render("strip-both-4x1-roomy", 286, 92, WidgetUpdater.stripViews(context, active, 286, both, 92))
        render("strip-both-4x2", 286, 160, WidgetUpdater.stripViews(context, active, 286, both, 160))
        render("strip-both-4x2-12h", 286, 160, WidgetUpdater.stripViews(context, twelveHour, 286, both, 160))
        render("strip-beginning-4x2", 286, 160, WidgetUpdater.stripViews(context, active, 286, beginning, 160))
        render("strip-jamaat-4x2", 286, 160, WidgetUpdater.stripViews(context, active, 286, WidgetAppearance(), 160))
    }

    @Test fun typographyPreferencesRespectHostBoundsAndRetainValues() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val density = context.resources.displayMetrics.density
        val targets = listOf(
            Triple(WidgetKind.DAILY, R.id.widget_jamaat_2, 350 to 320),
            Triple(WidgetKind.UPCOMING, R.id.widget_next_jamaat, 350 to 160),
            Triple(WidgetKind.SQUARE, R.id.widget_square_time, 220 to 240),
            Triple(WidgetKind.STRIP, R.id.widget_strip_2, 350 to 140),
            Triple(WidgetKind.HUB, R.id.hub_jamaat_time, 360 to 460)
        )
        for ((kind, id, dims) in targets) {
            val (w, h) = dims
            var previous = 0f
            var first = 0f
            var expected: String? = null
            for ((index, scale) in WidgetAppearance.Typography.entries.withIndex()) {
                val appearance = WidgetAppearance(typography = scale)
                val root = kind.views(context, active, w, h, appearance).apply(context, FrameLayout(context))
                root.measure(View.MeasureSpec.makeMeasureSpec((w * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((h * density).toInt(), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, (w * density).toInt(), (h * density).toInt())
                val time = root.findViewById<TextView>(id)
                val layout = time.layout
                assertTrue("${kind.title} ${scale.title}: preferred size must not shrink", time.textSize >= previous)
                assertTrue("${kind.title} ${scale.title}: complete time fits",
                    layout.height <= time.height && layout.getLineEnd(layout.lineCount - 1) == time.text.length &&
                        (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= time.width + 1 })
                if (index == 0) {
                    expected = time.text.toString()
                    first = time.textSize
                } else assertTrue("${kind.title}: unchanged published time", expected == time.text.toString())
                previous = time.textSize
            }
            assertTrue("${kind.title}: extra-large does not shrink below compact", previous >= first)
        }
        // Capture the actual launcher-sized layouts for visual review.
        val large = WidgetAppearance(typography = WidgetAppearance.Typography.LARGE)
        render("square-preset-large", 144, 160, WidgetUpdater.squareViews(context, active, large, 144, 160))
        render("upcoming-preset-large", 286, 105, WidgetUpdater.upcomingViews(context, active, 286, 105, large))
        render("daily-preset-large", 286, 256, WidgetUpdater.dailyViews(context, active, 286, 256, large))
        render("strip-preset-large", 320, 130, WidgetUpdater.stripViews(context, active, 320, large, 130))
        render("hub-preset-large", 360, 460, WidgetUpdater.hubViews(context, active, 360, 460, large))
    }

    @Test fun roomySamsungAspectRatioWidgetsUseAvailableSpace() {
        // Representative bounds inferred from the physical screenshots' aspect ratios,
        // not a claim about the precise dp values reported by One UI.
        val data = snapshot("2026-12-24T20:50:00Z")
        val style = WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT)
        val scaled = context.resources.displayMetrics.scaledDensity
        fun complete(root: View, id: Int, minimumSp: Int): TextView {
            val cell = root.findViewById<TextView>(id)
            var node: View? = cell
            while (node != null) {
                assertTrue("Visible value: ${cell.text}", node.visibility == View.VISIBLE)
                node = node.parent as? View
            }
            assertTrue("Readable ${cell.text}: ${cell.textSize / scaled}sp", cell.textSize >= minimumSp * scaled - 0.5f)
            val l = cell.layout
            assertTrue("Complete ${cell.text}",
                l.height <= cell.height && l.getLineEnd(l.lineCount - 1) == cell.text.length &&
                    (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 && l.getLineWidth(it) <= cell.width + 1 })
            return cell
        }

        val daily = render("daily-roomy-one-ui", 330, 400,
            WidgetUpdater.dailyViews(context, data, 330, 400, style))
        assertTrue(daily.findViewById<View>(R.id.widget_table).visibility == View.VISIBLE)
        val begins = complete(daily, R.id.widget_begin_0, 21)
        val jamaat = complete(daily, R.id.widget_jamaat_0, 21)
        assertTrue(begins.textSize == jamaat.textSize)
        complete(daily, R.id.widget_name_0, 19)
        complete(daily, R.id.widget_mosque, 15)
        complete(daily, R.id.widget_date, 13)
        assertTrue(complete(daily, R.id.widget_fajr_context, 13).text.contains("Sunrise"))
        assertTrue(complete(daily, R.id.widget_friday_context, 13).text.contains("Khutbah"))
        assertTrue(daily.findViewById<View>(R.id.widget_daily_context).visibility == View.GONE)
        assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_table_headings).visibility)
        assertEquals("Begins", daily.findViewById<TextView>(R.id.widget_heading_begin).text.toString())
        assertEquals("Jamaat", daily.findViewById<TextView>(R.id.widget_heading_jamaat).text.toString())

        val square = render("square-roomy-one-ui", 160, 190,
            WidgetUpdater.squareViews(context, data, style, 160, 190))
        complete(square, R.id.widget_mosque, 15)
        complete(square, R.id.widget_date, 13)
        complete(square, R.id.widget_square_time, 40)
        complete(square, R.id.widget_square_label, 14)
        complete(square, R.id.widget_square_countdown, 12)

        val hub = render("hub-roomy-one-ui", 330, 400,
            WidgetUpdater.hubViews(context, data, 330, 400, style))
        complete(hub, R.id.widget_mosque, 15)
        complete(hub, R.id.widget_date, 13)
        complete(hub, R.id.hub_countdown_time, 18)
        complete(hub, R.id.hub_table_jamaat_0, 17)

        val upcoming = render("upcoming-roomy-one-ui", 330, 92,
            WidgetUpdater.upcomingViews(context, data, 330, 92, style))
        val left = complete(upcoming, R.id.widget_next_salah, 23)
        val right = complete(upcoming, R.id.widget_next_jamaat, 23)
        assertTrue(left.textSize == right.textSize)
        complete(upcoming, R.id.widget_mosque, 15)
        complete(upcoming, R.id.widget_date, 13)

        val tableOnly = style.copy(hubModules = WidgetAppearance.HubModule.DAILY.bit)
        val hubTable = render("hub-context-roomy", 330, 400,
            WidgetUpdater.hubViews(context, data, 330, 400, tableOnly))
        assertTrue(complete(hubTable, R.id.hub_fajr_context, 12).text.contains("Sunrise"))
        assertTrue(complete(hubTable, R.id.hub_friday_context, 12).text.contains("Khutbah"))
        val fridayCompact = render("daily-context-compact-friday", 286, 256,
            WidgetUpdater.dailyViews(context, data, 286, 256, style))
        assertTrue(complete(fridayCompact, R.id.widget_fajr_context, 11).text.contains("Sunrise"))
        assertTrue(complete(fridayCompact, R.id.widget_friday_context, 11).text.contains("Khutbah"))
        assertTrue(fridayCompact.findViewById<View>(R.id.widget_daily_context).visibility == View.GONE)
        val longName = data.copy(mosque = "The Very Long Community Mosque and Education Centre")
        render("daily-metadata-long-name", 330, 400,
            WidgetUpdater.dailyViews(context, longName, 330, 400, style))
        render("square-metadata-long-name", 160, 190,
            WidgetUpdater.squareViews(context, longName, style, 160, 190))
        val dual = style.copy(stripContent = WidgetAppearance.StripContent.BOTH)
        val slim = render("strip-both-roomy-one-ui", 330, 84,
            WidgetUpdater.stripViews(context, data, 330, dual, 84))
        val tall = render("strip-both-roomy-one-ui-expanded", 330, 164,
            WidgetUpdater.stripViews(context, data, 330, dual, 164))
        assertTrue(tall.findViewById<TextView>(R.id.widget_strip_0).textSize >
            slim.findViewById<TextView>(R.id.widget_strip_0).textSize)
    }

    @Test fun cleanStripAndDailyMatchReportedLayout() {
        val data = snapshot("2026-12-24T12:00:00Z")
        val style = WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT,
            stripContent = WidgetAppearance.StripContent.BOTH)
        val daily = render("daily-sunrise-in-fajr-after-fajr", 330, 400,
            WidgetUpdater.dailyViews(context, data, 330, 400, style))
        assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_table_headings).visibility)
        assertEquals("Begins", daily.findViewById<TextView>(R.id.widget_heading_begin).text.toString())
        assertEquals("Jamaat", daily.findViewById<TextView>(R.id.widget_heading_jamaat).text.toString())
        val strip = render("strip-both-clean-one-ui", 330, 84, WidgetUpdater.stripViews(context, data, 330, style, 84))
        assertTrue(strip.findViewById<View>(R.id.widget_strip_header).visibility == View.GONE)
        assertTrue(strip.findViewById<View>(R.id.widget_strip_column_1).background != null)
        assertTrue(strip.findViewById<View>(R.id.widget_strip_begin_1).background == null)
        assertTrue(strip.findViewById<View>(R.id.widget_strip_1).background == null)
        val tomorrow = snapshot("2026-12-24T19:00:00Z")
        val rolled = render("strip-both-clean-tomorrow", 330, 92, WidgetUpdater.stripViews(context, tomorrow, 330, style, 92))
        assertTrue(rolled.findViewById<TextView>(R.id.widget_mosque).text.toString() == "Fri 25 Dec")
        assertTrue(rolled.findViewById<View>(R.id.widget_strip_column_0).background != null)
    }

    @Test fun otherWidgetsResizeWithoutClipping() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val twelveHour = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T14:12:00Z"), false).forHostClock()
        val density = context.resources.displayMetrics.density
        fun measured(views: RemoteViews, width: Int, height: Int, id: Int): Float {
            val root = views.apply(context, FrameLayout(context))
            val w = (width * density).toInt()
            val h = (height * density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            return root.findViewById<TextView>(id).textSize
        }
        for (data in listOf(active, twelveHour)) {
            assertTrue("Upcoming time grows with larger actual host",
                measured(WidgetUpdater.upcomingViews(context, data, 350, 130), 350, 130, R.id.widget_next_jamaat) > measured(WidgetUpdater.upcomingViews(context, data, 286, 76), 286, 76, R.id.widget_next_jamaat))
            assertTrue("Square time grows with larger host",
                measured(WidgetUpdater.squareViews(context, data, widthDp = 220, heightDp = 240), 220, 240, R.id.widget_square_time) >= measured(WidgetUpdater.squareViews(context, data, widthDp = 120, heightDp = 128), 120, 128, R.id.widget_square_time))
            val dailySmall = WidgetUpdater.dailyViews(context, data, 250, 156)
            val dailyLarge = WidgetUpdater.dailyViews(context, data, 350, 320)
            assertTrue("Daily time grows after reported resize",
                measured(dailyLarge, 350, 320, R.id.widget_jamaat_2) > measured(dailySmall, 250, 156, R.id.widget_jamaat_2))
        }
        render("upcoming-expanded-wide", 350, 160, WidgetUpdater.upcomingViews(context, active, 350, 160))
        render("upcoming-expanded-wide-12h", 350, 160, WidgetUpdater.upcomingViews(context, twelveHour, 350, 160))
        render("square-expanded", 220, 240, WidgetUpdater.squareViews(context, active, WidgetAppearance(), 220, 240))
        render("square-expanded-12h", 220, 240, WidgetUpdater.squareViews(context, twelveHour, WidgetAppearance(), 220, 240))
        render("daily-compact-resize", 210, 140, WidgetUpdater.dailyViews(context, active, 210, 140))
        render("upcoming-compact-resize", 180, 64, WidgetUpdater.upcomingViews(context, active, 180, 64))
        render("square-compact-resize", 96, 96, WidgetUpdater.squareViews(context, active, widthDp = 96, heightDp = 96))
        render("daily-expanded", 350, 320, WidgetUpdater.dailyViews(context, active, 350, 320))
        val daily12h = render("daily-expanded-12h", 350, 320, WidgetUpdater.dailyViews(context, twelveHour, 350, 320))
        val peerTimeIds = listOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3,
            R.id.widget_begin_4, R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2,
            R.id.widget_jamaat_3, R.id.widget_jamaat_4)
        assertTrue("All daily published times share one fitted font", peerTimeIds.map {
            daily12h.findViewById<TextView>(it).textSize
        }.distinct().size == 1)
        render("daily-minimum-12h", 250, 156, WidgetUpdater.dailyViews(context, twelveHour, 250, 156))
    }

    @Test fun renderReferenceStates() {
        val active = snapshot("2026-12-24T14:12:00Z")
        val evening = snapshot("2026-12-24T20:33:00Z")
        val evening12h = WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse("2026-12-24T20:33:00Z"), false).forHostClock()
        val daily = render("daily-active", 286, 256, WidgetUpdater.dailyViews(context, active, 286, 256))
        assertTrue(daily.findViewById<TextView>(R.id.widget_fajr_context).text.contains("Sunrise"))
        assertTrue(daily.findViewById<View>(R.id.widget_fajr_context).visibility == View.VISIBLE)
        assertTrue(daily.findViewById<View>(R.id.widget_daily_context).visibility == View.GONE)
        assertTrue(!daily.findViewById<TextView>(R.id.widget_name_0).text.contains("Sunrise"))
        val short = WidgetUpdater.dailyViews(context, active, 286, 179).apply(context, FrameLayout(context))
        assertTrue(short.findViewById<View>(R.id.widget_daily_context).visibility == View.GONE)
        assertTrue(short.findViewById<View>(R.id.widget_fajr_context).visibility == View.GONE)
        render("daily-evening", 286, 256, WidgetUpdater.dailyViews(context, evening, 286, 256))
        render("daily-friday-minimum", 250, 156, WidgetUpdater.dailyViews(context, evening, 250, 156))
        val noKhutbah = Timetable(listOf(DayRow(today.plusDays(1), times - PrayerField.JUMUAH_KHUTBAH)), "synthetic Friday without Khutbah")
        val friday = WidgetSnapshot.create(noKhutbah, "My Mosque", zone, Instant.parse("2026-12-25T10:12:00Z"), true).forHostClock()
        render("daily-friday-no-khutbah", 286, 256, WidgetUpdater.dailyViews(context, friday, 286, 256))
        render("daily-friday-no-khutbah-minimum", 250, 156, WidgetUpdater.dailyViews(context, friday, 250, 156))
        val earlyFriday = snapshot("2026-12-25T01:02:00Z")
        render("upcoming-friday", 286, 76, WidgetUpdater.upcomingViews(context, earlyFriday, 286, 76))
        render("upcoming-compact-active", 286, 76, WidgetUpdater.upcomingViews(context, active, 286, 76))
        render("upcoming-compact-evening", 286, 76, WidgetUpdater.upcomingViews(context, evening, 286, 76))
        render("upcoming-compact-minimum", 250, 72, WidgetUpdater.upcomingViews(context, evening, 250, 72))
        render("upcoming-compact-12h", 286, 76, WidgetUpdater.upcomingViews(context, evening12h, 286, 76))
        render("upcoming-compact-stretched", 286, 105, WidgetUpdater.upcomingViews(context, evening, 286, 105))
        render("upcoming-expanded-tall", 286, 200, WidgetUpdater.upcomingViews(context, evening, 286, 200))
        render("upcoming-expanded-active", 286, 130, WidgetUpdater.upcomingViews(context, active, 286, 130))
    }

    @Test fun renderLongMosqueNames() {
        val longName = "Central Masjid and Islamic Community Education Centre of Example Town"
        val active = WidgetSnapshot.create(table, longName, zone, Instant.parse("2026-12-24T14:12:00Z"), true).forHostClock()
        val evening = WidgetSnapshot.create(table, longName, zone, Instant.parse("2026-12-24T20:33:00Z"), false).forHostClock()
        render("square-long-name", 120, 128, WidgetUpdater.squareViews(context, active, WidgetAppearance(), 120, 128))
        render("square-long-name-12h", 120, 128, WidgetUpdater.squareViews(context, evening, WidgetAppearance(), 120, 128))
        render("daily-long-name", 250, 156, WidgetUpdater.dailyViews(context, active, 250, 156))
        render("upcoming-long-name", 250, 72, WidgetUpdater.upcomingViews(context, active, 250, 72))
        render("upcoming-expanded-long-name", 286, 130, WidgetUpdater.upcomingViews(context, evening, 286, 130))
        render("strip-long-name", 280, 72, WidgetUpdater.stripViews(context, active, 280, WidgetAppearance(), 72))
    }

    @Test fun renderConfiguredThemes() {
        val active = snapshot("2026-12-24T14:12:00Z")
        for (theme in listOf(WidgetAppearance.Theme.LIGHT, WidgetAppearance.Theme.DARK,
            WidgetAppearance.Theme.MIDNIGHT, WidgetAppearance.Theme.AMOLED, WidgetAppearance.Theme.DYNAMIC)) {
            val appearance = WidgetAppearance(theme)
            val name = theme.name.lowercase()
            val colors = WidgetColors.resolve(context, theme)
            for (ink in listOf(colors.ink, colors.muted, colors.accent, colors.past)) {
                assertTrue("$theme contrast on surface", androidx.core.graphics.ColorUtils.calculateContrast(
                    ink, colors.backgroundColor) >= 4.5)
            }
            assertTrue("$theme selected contrast", androidx.core.graphics.ColorUtils.calculateContrast(
                colors.highlightInk, colors.highlightColor) >= 4.5)
            val daily = render("daily-palette-$name", 286, 256,
                WidgetUpdater.dailyViews(context, active, 286, 256, appearance))
            assertTrue(daily.findViewById<TextView>(R.id.widget_jamaat_2).currentTextColor == colors.highlightInk)
            val square = render("square-palette-$name", 134, 170,
                WidgetUpdater.squareViews(context, active, appearance, 134, 170))
            assertTrue(square.findViewById<TextView>(R.id.widget_square_time).currentTextColor == colors.ink)
            val upcoming = render("upcoming-palette-$name", 286, 76,
                WidgetUpdater.upcomingViews(context, active, 286, 76, appearance))
            assertTrue(upcoming.findViewById<TextView>(R.id.widget_next_jamaat_label).currentTextColor == colors.accent)
            val strip = render("strip-palette-$name", 286, 76,
                WidgetUpdater.stripViews(context, active, 286, appearance, 76))
            assertTrue(strip.findViewById<TextView>(R.id.widget_strip_2).currentTextColor == colors.highlightInk)
            val hub = render("hub-palette-$name", 320, 390,
                WidgetUpdater.hubViews(context, active, 320, 390, appearance))
            assertTrue(hub.findViewById<TextView>(R.id.hub_jamaat_label).currentTextColor == colors.accent)
        }
    }
}
