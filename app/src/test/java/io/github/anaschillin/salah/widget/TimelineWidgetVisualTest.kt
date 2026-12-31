package io.github.anaschillin.salah.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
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
class TimelineWidgetVisualTest {
    @org.junit.Before fun enableClocks() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    private val context get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 12, 28)
    private val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 9),
        PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 12),
        PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 12), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 58), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 1),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 6), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val table = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times + (PrayerField.FAJR_JAMAAT to LocalTime.of(7, 5)))), "synthetic")
    private fun snapshot(use24: Boolean = true, at: String = "2026-12-28T00:59:00Z") =
        WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse(at), use24).forHostClock()

    private fun render(name: String, width: Int, height: Int, snapshot: WidgetSnapshot,
        appearance: WidgetAppearance, save: Boolean = true, actualWidth: Int = width, actualHeight: Int = height,
        views: android.widget.RemoteViews? = null, verify: (ViewGroup) -> Unit) {
        val root = (views ?: TimelineWidgetRenderer.views(context, snapshot, width, height, appearance))
            .apply(context, FrameLayout(context)) as ViewGroup
        val density = context.resources.displayMetrics.density
        val w = (actualWidth * density).toInt(); val h = (actualHeight * density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        if (save) {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val output = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
            File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        fun descendants(v: View): List<View> =
            listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()
        fun visible(v: View): Boolean =
            v.visibility == View.VISIBLE && (v == root || (v.parent as? View)?.let { visible(it) } == true)
        for (text in descendants(root).filterIsInstance<TextView>().filter { visible(it) }) {
            val layout = requireNotNull(text.layout)
            assertTrue("$name: text fits height: ${text.text}", layout.height <= text.height)
            val optionalMosque = text.id == R.id.widget_mosque
            if (!optionalMosque) {
                assertEquals("$name: non-optional text complete: ${text.text}", text.text.length,
                    layout.getLineEnd(layout.lineCount - 1))
                for (line in 0 until layout.lineCount) {
                    assertEquals("$name: no ellipsis", 0, layout.getEllipsisCount(line))
                    assertTrue("$name: text fits width: ${text.text}", layout.getLineWidth(line) <= text.width + 1)
                }
            }
            val bounds = Rect(0, 0, text.width, text.height)
            root.offsetDescendantRectToMyCoords(text, bounds)
            assertTrue("$name: no clipping: ${text.text}", bounds.left >= root.paddingLeft &&
                bounds.right <= root.width - root.paddingRight && bounds.top >= root.paddingTop &&
                bounds.bottom <= root.height - root.paddingBottom)
        }
        val refresh = root.findViewById<View>(R.id.widget_refresh)
        if (visible(refresh)) assertTrue("48dp refresh target", refresh.width >= 48 * density && refresh.height >= 48 * density)
        verify(root)
    }
    private fun ViewGroup.label(id: Int) = findViewById<TextView>(id).text.toString()
    private fun ViewGroup.visible(id: Int): Boolean {
        var v: View? = findViewById(id)
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            if (v == this) return true
            v = v.parent as? View
        }
        return false
    }

    private val both = WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT,
        stripContent = WidgetAppearance.StripContent.BOTH)
    private fun ViewGroup.rail(): ImageView? =
        listOf(R.id.mosque_rail_full, R.id.mosque_rail_medium, R.id.mosque_rail_short, R.id.mosque_rail_tiny)
            .firstOrNull { visible(it) }?.let { findViewById<ImageView>(it) }
    private fun assertGrid(root: ViewGroup) {
        assertTrue(root.visible(R.id.mosque_grid))
        assertEquals("Fajr", root.label(R.id.mosque_name_0))
        assertEquals("06:09", root.label(R.id.mosque_begin_0))
        val rail = requireNotNull(root.rail())
        assertNotNull(rail.drawable)
        val bounds = Rect(0, 0, rail.width, rail.height)
        root.offsetDescendantRectToMyCoords(rail, bounds)
        listOf(R.id.mosque_column_0, R.id.mosque_column_1, R.id.mosque_column_2,
            R.id.mosque_column_3, R.id.mosque_column_4).forEachIndexed { i, id ->
            val col = root.findViewById<View>(id)
            val b = Rect(0, 0, col.width, col.height)
            root.offsetDescendantRectToMyCoords(col, b)
            assertEquals("rail aligns to column centre", bounds.left + (i + .5f) * bounds.width() / 5f,
                b.exactCenterX(), 2f)
        }
    }
    private fun noRepeatedSummary(root: ViewGroup) {
        assertFalse("No repeated headline when timetable is visible", root.visible(R.id.mosque_compact_headline))
        assertFalse("No repeated begins/began line", root.visible(R.id.mosque_compact_subline))
    }

    @Test fun fullBothWithAlignedRail() {
        val current = snapshot()
        render("mosque-full-both", 360, 235, current, both) { root ->
            assertGrid(root)
            noRepeatedSummary(root)
            assertTrue("Grid content remains bounded", root.findViewById<View>(R.id.mosque_grid).height <=
                95 * context.resources.displayMetrics.density)
            assertEquals("As of 00:59", root.label(R.id.mosque_full_stamp))
            assertFalse(root.visible(R.id.mosque_rail_full))
            assertFalse(root.visible(R.id.mosque_rail_medium))
            assertTrue(root.visible(R.id.mosque_rail_short))
            val description = root.rail()!!.contentDescription
            assertTrue(description.contains("Fajr Jamaat 07:00"))
            assertFalse(description.contains("~"))
            assertClock(root, R.id.mosque_full_clock, current, 361)
            assertEquals("07:00", root.label(R.id.mosque_jamaat_0))
            assertTrue(root.visible(R.id.widget_refresh))
        }
    }
    @Test fun passedBeginningStillUsesFajrJamaat() =
        render("mosque-full-began", 360, 235, snapshot(at = "2026-12-28T06:30:00Z"), both) { root ->
            noRepeatedSummary(root)
            assertGrid(root)
            assertNotNull(root.findViewById<View>(R.id.mosque_column_0).background)
            assertEquals("07:00", root.label(R.id.mosque_jamaat_0))
        }
    @Test fun activeIntervalMovesAfterJamaat() =
        render("mosque-full-dhuhr", 360, 235, snapshot(at = "2026-12-28T07:01:00Z"), both) { root ->
            noRepeatedSummary(root)
            assertGrid(root)
            assertNotNull(root.findViewById<View>(R.id.mosque_column_1).background)
            assertEquals("13:00", root.label(R.id.mosque_jamaat_1))
        }
    @Test fun unifiedWidgetHighlightsEntireNextColumn() =
        render("mosque-full-table", 360, 235, snapshot(), both) { root ->
            assertGrid(root)
            assertTrue(root.visible(R.id.mosque_rail))
            assertNotNull(root.findViewById<View>(R.id.mosque_column_0).background)
            assertNull(root.findViewById<View>(R.id.mosque_column_1).background)
        }
    @Test fun singleModesKeepOnlyRequestedRows() {
        render("mosque-full-beginning", 360, 235, snapshot(), both.copy(stripContent = WidgetAppearance.StripContent.BEGINNING)) { root ->
            assertGrid(root)
            noRepeatedSummary(root)
            assertFalse(root.visible(R.id.mosque_jamaat_0))
            assertTrue(root.visible(R.id.mosque_begin_0))
        }
        render("mosque-full-jamaat", 360, 235, snapshot(), both.copy(stripContent = WidgetAppearance.StripContent.JAMAAT)) { root ->
            assertTrue(root.visible(R.id.mosque_rail))
            assertTrue(root.visible(R.id.mosque_jamaat_0))
            assertFalse(root.visible(R.id.mosque_begin_0))
            noRepeatedSummary(root)
        }
    }
    @Test fun compactBothRetainsRailAndGridWhenSpaceAllows() =
        render("mosque-compact-both", 286, 130, snapshot(), both) { root ->
            assertGrid(root)
            assertTrue(root.visible(R.id.mosque_rail_short))
            assertTrue(root.visible(R.id.mosque_full_header))
            noRepeatedSummary(root)
        }
    @Test fun shortBothRetainsAllFivePrayersAndBothTimes() =
        render("mosque-short-both", 286, 76, snapshot(), both) { root ->
            assertGrid(root)
            assertTimes(root, snapshot(), both)
            assertFalse(root.visible(R.id.mosque_compact_headline))
            assertTrue(root.visible(R.id.widget_refresh))
        }
    @Test fun oneRowTomorrowKeepsDateAndAllTenTimesEvenWhenHostIsSmaller() {
        val next = snapshot(at = "2026-12-28T18:16:00Z")
        render("mosque-short-tomorrow-host-mismatch", 286, 76, next, both,
            actualWidth = 274, actualHeight = 64) { root ->
            assertTimes(root, next, both)
            assertTrue(root.visible(R.id.mosque_short_context))
            assertTrue(root.label(R.id.mosque_short_context) in listOf("29 Dec", "29/12"))
            assertEquals("07:05", root.label(R.id.mosque_jamaat_0))
        }
    }
    @Test fun frameworkSelectsShortVariantEvenWithStaleTallOptions() {
        val next = snapshot(at = "2026-12-28T18:16:00Z")
        val options = android.os.Bundle().apply {
            putParcelableArrayList(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(android.util.SizeF(286f, 256f)))
        }
        val responsive = WidgetUpdater.sizedViews(context, WidgetKind.TIMELINE, next, options, both)
        // Test-only access to the SDK 34 host-selection implementation.
        // Production only uses the public RemoteViews(size map) constructor.
        val selected = android.widget.RemoteViews::class.java.getDeclaredMethod("getRemoteViewsToApply",
            android.content.Context::class.java, android.util.SizeF::class.java)
            .invoke(responsive, context, android.util.SizeF(286f, 64f)) as android.widget.RemoteViews
        render("mosque-short-stale-options", 286, 64, next, both, views = selected) { root ->
            assertTimes(root, next, both)
            assertTrue(root.visible(R.id.mosque_short_strip))
            assertTrue(root.label(R.id.mosque_short_context) in listOf("29 Dec", "29/12"))
        }
    }
    @Test fun minimumIsLegible() =
        render("mosque-minimum-both", 200, 64, snapshot(), both) { root ->
            assertTimes(root, snapshot(), both, requireTable = false)
            assertFalse(root.visible(R.id.mosque_rail))
        }
    @Test fun afterIshaUsesTomorrowsValuesAndExplicitDate() =
        render("mosque-tomorrow", 360, 235, snapshot(at = "2026-12-28T18:16:00Z"), both) { root ->
            assertGrid(root)
            noRepeatedSummary(root)
            assertEquals("07:05", root.label(R.id.mosque_jamaat_0))
            assertTrue(root.label(R.id.mosque_full_stamp).contains("Tue 29 Dec"))
            assertTrue(root.rail()!!.contentDescription.contains("Tue 29 Dec"))
        }
    @Test fun lightTwelveHourMode() =
        render("mosque-light-12h", 360, 235, snapshot(false), both.copy(theme = WidgetAppearance.Theme.LIGHT)) { root ->
            noRepeatedSummary(root)
            assertEquals("7:00 am", root.label(R.id.mosque_jamaat_0))
            assertTrue(root.visible(R.id.mosque_rail))
        }
    @Test fun largeSystemTextRemovesGapLabelsBeforeTimes() {
        val resources = context.resources
        val old = android.content.res.Configuration(resources.configuration)
        val large = android.content.res.Configuration(old).apply { fontScale = 1.5f }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(large, resources.displayMetrics)
        try {
            render("mosque-large-font", 360, 235, snapshot(), both) { root ->
                assertFalse(root.visible(R.id.mosque_rail_full))
                assertTrue(root.visible(R.id.mosque_rail_short))
                assertGrid(root)
                noRepeatedSummary(root)
            }
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(old, resources.displayMetrics)
        }
    }
    @Test fun missingCoverageUsesStatusWithoutRail() =
        render("mosque-missing", 286, 76,
            WidgetSnapshot.create(null, null, null, Instant.parse("2026-12-28T00:59:00Z"), true), both) { root ->
            assertFalse(root.visible(R.id.mosque_grid))
            assertFalse(root.visible(R.id.mosque_rail))
            assertTrue(root.label(R.id.mosque_compact_headline).contains("Timetable out of date"))
        }
    // Dimensions inferred from the supplied One UI screenshot, not measured
    // host options. Small system text and Compact preference reproduce the
    // previously omitted grid with plenty of vertical room.
    @Test fun reportedSamsungSizedBothKeepsEntireTimetableAtSmallFontScale() {
        val resources = context.resources
        val old = android.content.res.Configuration(resources.configuration)
        val small = android.content.res.Configuration(old).apply { fontScale = .75f }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(small, resources.displayMetrics)
        try {
            render("mosque-samsung-both-small-font", 286, 256, snapshot(at = "2026-12-28T12:50:00Z"),
                both.copy(typography = WidgetAppearance.Typography.COMPACT)) { root ->
                assertGrid(root)
                assertTrue(root.visible(R.id.mosque_rail))
                assertTrue(root.visible(R.id.mosque_begin_1))
                assertTrue(root.visible(R.id.mosque_jamaat_1))
                assertEquals("12:12", root.label(R.id.mosque_begin_1))
                assertEquals("13:00", root.label(R.id.mosque_jamaat_1))
            }
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(old, resources.displayMetrics)
        }
    }

    @Test fun unifiedHighlightKeepsTimelineAtSamsungSizedPlacement() =
        render("mosque-samsung-table-both", 286, 256, snapshot(at = "2026-12-28T12:50:00Z"),
            both) { root ->
            assertGrid(root)
            assertTrue(root.visible(R.id.mosque_rail))
            assertNotNull(root.rail())
            assertEquals("12:12", root.label(R.id.mosque_begin_1))
            assertEquals("13:00", root.label(R.id.mosque_jamaat_1))
        }

    private fun assertTimes(root: ViewGroup, current: WidgetSnapshot, appearance: WidgetAppearance,
        requireTable: Boolean = true) {
        val jamaat = appearance.stripContent != WidgetAppearance.StripContent.BEGINNING
        val begins = appearance.stripContent != WidgetAppearance.StripContent.JAMAAT
        val d = current.mosqueWidget!!.let { if (jamaat) it.jamaat else it.beginning }
        val hasTable = root.visible(R.id.mosque_grid) || root.visible(R.id.mosque_rows)
        if (hasTable) {
            val rail = requireNotNull(root.rail())
            assertTrue(root.visible(R.id.mosque_rail))
            assertNotNull(rail.drawable)
            assertTrue(rail.width > 0 && rail.height > 0)
        }
        if (hasTable) {
            noRepeatedSummary(root)
        } else {
            assertTrue(root.visible(R.id.mosque_compact_headline))
            val headline = root.label(R.id.mosque_compact_headline)
            assertTrue("fallback: $headline", headline.contains(d.headline))
            if (begins && jamaat) assertTrue("both focused times: $headline", headline.contains(d.subline) ||
                root.visible(R.id.mosque_compact_subline) && root.label(R.id.mosque_compact_subline) == d.subline)
            assertFalse("No unlabeled rail in fallback", root.visible(R.id.mosque_rail))
        }
        val rowTable = root.visible(R.id.mosque_rows)
        fun id(prefix: String, i: Int) = context.resources.getIdentifier(
            "mosque_${if (rowTable) "row_" else ""}${prefix}_$i", "id", context.packageName)
        if (!requireTable) return
        assertTrue("five published prayers must be visible (${root.width}x${root.height}px, ${appearance.typography}, fontScale=${context.resources.configuration.fontScale})", hasTable)
        for (i in d.cells.indices) {
            val cell = d.cells[i]
            val name = id("name", i)
            val begin = id("begin", i)
            val congregation = id("jamaat", i)
            assertTrue("prayer $i visible", root.visible(name))
            assertTrue(root.findViewById<View>(name).contentDescription.toString().startsWith(cell.name))
            assertEquals("beginning $i visible", begins, root.visible(begin))
            assertEquals("jamaat $i visible", jamaat, root.visible(congregation))
            if (begins) assertEquals(cell.beginning, root.label(begin))
            if (jamaat) assertEquals(cell.jamaat, root.label(congregation))
            val slot = root.findViewById<View>(context.resources.getIdentifier(
                "mosque_${if (rowTable) "row" else "column"}_$i", "id", context.packageName))
            assertEquals("whole prayer highlight $i", i == d.nextIndex, slot.background != null)
        }
    }

    @Test fun everySavedTimeModeAcrossSizes() {
        val current = snapshot(at = "2026-12-28T12:50:00Z")
        val sizes = listOf(Triple(360, 235, true), Triple(286, 256, true),
            Triple(286, 130, true), Triple(286, 180, true), Triple(200, 256, true), Triple(200, 220, true), Triple(286, 76, true),
            Triple(286, 64, true), Triple(320, 64, true), Triple(200, 64, false))
        var id = 1000
        for (mode in WidgetAppearance.StripContent.entries) {
            val appearance = both.copy(stripContent = mode)
            WidgetAppearance.save(context, id, appearance)
            val saved = WidgetAppearance.read(context, id++, WidgetKind.TIMELINE)
            assertEquals(appearance, saved)
            for ((w, h, timetable) in sizes) {
                render("mosque-matrix-${mode.name}-$w-$h", w, h, current, saved,
                    save = (w == 286 && h in listOf(180, 256)) || h <= 76 || w == 200) { root ->
                    assertTimes(root, current, saved, timetable)
                }
            }
        }
    }

    @Test fun fontScaleAndPreferenceNeverHideRoomyTimetable() {
        val resources = context.resources
        val original = android.content.res.Configuration(resources.configuration)
        val current = snapshot(at = "2026-12-28T12:50:00Z")
        try {
            for (scale in listOf(.75f, 1f, 1.5f)) {
                @Suppress("DEPRECATION")
                resources.updateConfiguration(android.content.res.Configuration(original).apply {
                    fontScale = scale
                }, resources.displayMetrics)
                for (typography in WidgetAppearance.Typography.entries) {
                    val appearance = both.copy(typography = typography)
                    for ((w,h) in listOf(286 to 256, 286 to 76, 320 to 64)) {
                        render("mosque-font-$scale-${typography.name}-$w-$h", w, h,
                            current, appearance, save = typography == WidgetAppearance.Typography.COMPACT ||
                                typography == WidgetAppearance.Typography.EXTRA_LARGE) { root ->
                            assertTimes(root, current, appearance)
                        }
                    }
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(original, resources.displayMetrics)
        }
    }

    @Test fun twelveHourNarrowAndFridayDoNotDropEitherTime() {
        val current = snapshot(false, "2026-12-28T12:50:00Z")
        val friday = WidgetSnapshot.create(Timetable(listOf(DayRow(date.minusDays(3), times)), "synthetic"),
            "My Mosque", zone, Instant.parse("2026-12-25T12:20:00Z"), true).forHostClock()
        render("mosque-12h-narrow", 286, 256, current, both) { assertTimes(it, current, both) }
        render("mosque-friday", 286, 256, friday, both) { assertTimes(it, friday, both) }
        render("mosque-friday-short", 286, 76, friday, both) { assertTimes(it, friday, both) }
        render("mosque-12h-short-wide", 360, 76, current, both) { assertTimes(it, current, both) }
        render("mosque-12h-short-narrow", 286, 76, current, both) {
            assertTimes(it, current, both, requireTable = false)
        }
    }

    @Test fun tomorrowDateSurvivesTableFirstExpandedAndNarrowLayouts() {
        val current = snapshot(at = "2026-12-28T18:16:00Z")
        for ((width, height) in listOf(286 to 130, 200 to 220)) {
            render("mosque-tomorrow-table-$width-$height", width, height, current, both) { root ->
                assertTimes(root, current, both)
                assertTrue(root.label(R.id.mosque_full_stamp).contains("29 Dec"))
                val stamp = root.findViewById<TextView>(R.id.mosque_full_stamp)
                assertTrue(stamp.contentDescription.contains("Tue 29 Dec"))
                // Parent clipping can cut off the final date line even when
                // the TextView by itself reports a complete text layout.
                val header = root.findViewById<View>(R.id.mosque_full_header)
                val stampBounds = Rect(0, 0, stamp.width, stamp.height).also {
                    root.offsetDescendantRectToMyCoords(stamp, it)
                }
                val headerBounds = Rect(0, 0, header.width, header.height).also {
                    root.offsetDescendantRectToMyCoords(header, it)
                }
                assertTrue("future date fits header", headerBounds.contains(stampBounds))
                assertTrue("full date line height fits", stamp.layout.height <=
                    stamp.height - stamp.totalPaddingTop - stamp.totalPaddingBottom)
                assertTrue(root.visible(R.id.widget_refresh))
            }
        }
    }

    @Test fun expandedFallbackRetainsActualNextTimesButNoUnlabeledRail() {
        val current = snapshot()
        render("mosque-narrow-medium-fallback", 200, 130, current, both) { root ->
            assertTimes(root, current, both, requireTable = false)
            assertFalse(root.visible(R.id.mosque_grid))
            assertFalse(root.visible(R.id.mosque_rows))
            assertTrue(root.visible(R.id.mosque_compact_headline))
            assertTrue(root.visible(R.id.widget_refresh))
        }
    }

    // Screenshot-derived approximate dp, not actual Samsung host measurements.
    // Specifically check the visual defect the previous tests missed: excessive
    // column height, a rail pressed to the edge and tiny single-mode times.
    @Test fun oneUiWideShortAndMediumKeepCompactReadableGroups() {
        val current = snapshot()
        val density = context.resources.displayMetrics.density
        fun ViewGroup.dp(id: Int) = findViewById<TextView>(id).textSize / density
        fun ViewGroup.rect(id: Int): Rect {
            val v = findViewById<View>(id)
            return Rect(0, 0, v.width, v.height).also { offsetDescendantRectToMyCoords(v, it) }
        }
        for (mode in WidgetAppearance.StripContent.entries) {
            val appearance = both.copy(stripContent = mode)
            val isBoth = mode == WidgetAppearance.StripContent.BOTH
            val timeId = if (mode == WidgetAppearance.StripContent.BEGINNING) R.id.mosque_begin_0 else R.id.mosque_jamaat_0
            render("mosque-oneui-4x1-${mode.name}", 360, 64, current, appearance,
                actualWidth = 360, actualHeight = 74) { root ->
                assertTimes(root, current, appearance)
                val rail = root.rect(R.id.mosque_rail)
                val cell = root.rect(R.id.mosque_column_0)
                assertTrue("rail has top breathing room", rail.top >= 5 * density)
                assertTrue("highlight has bottom breathing room", root.height - cell.bottom >= 5 * density)
                assertTrue("no oversized shaded column", cell.height() <= 47 * density)
                assertTrue("time text is readable", root.dp(timeId) >= if (isBoth) 12f else 16f)
                val action = root.rect(R.id.widget_refresh)
                assertTrue("refresh is actionable", root.findViewById<View>(R.id.widget_refresh).isClickable)
                if (!isBoth) {
                    assertTrue("the only time dominates its name", root.dp(timeId) > root.dp(R.id.mosque_name_0))
                    assertEquals("reuse side metadata space for refresh", root.paddingLeft, action.left)
                    assertTrue("five columns reclaim the separate label gutter", cell.width() >= 58 * density)
                    assertTrue("refresh never overlaps prayer columns", action.right <= cell.left)
                    assertClock(root, R.id.mosque_short_clock, current, 361)
                    assertTrue("mode remains visible", root.visible(if (mode == WidgetAppearance.StripContent.BEGINNING)
                        R.id.mosque_begin_labels else R.id.mosque_jamaat_labels))
                    assertTrue(root.visible(R.id.mosque_short_refresh_icon))
                } else {
                    assertEquals("Both keeps existing right action", root.width - root.paddingRight, action.right)
                    assertTrue("Both keeps the separate label gutter", cell.width() < 58 * density)
                }
            }
            render("mosque-oneui-4x2-${mode.name}", 360, 150, current, appearance,
                actualWidth = 360, actualHeight = 162) { root ->
                assertTimes(root, current, appearance)
                val cell = root.rect(R.id.mosque_column_0)
                assertTrue("compact bounded highlight", cell.height() <= (if (isBoth) 94 else 70) * density)
                assertTrue("time text grows in wider 4x2", root.dp(timeId) >= if (isBoth) 16f else 18f)
                assertTrue("header is near the top", root.rect(R.id.widget_mosque).top <= 18 * density)
                assertTrue("highlight has bottom breathing room", root.height - cell.bottom >= 8 * density)
            }
        }
    }

    @Test fun singleModeCompactActionRetainsTomorrowDateAndTwelveHourTime() {
        for (mode in listOf(WidgetAppearance.StripContent.BEGINNING, WidgetAppearance.StripContent.JAMAAT)) {
            val appearance = both.copy(stripContent = mode, showCountdown = false)
            val next = snapshot(at = "2026-12-28T18:16:00Z", use24 = false)
            render("mosque-4x1-single-tomorrow-12h-${mode.name}", 360, 64, next, appearance, actualHeight = 74) { root ->
                assertTimes(root, next, appearance)
                assertTrue(root.visible(R.id.mosque_short_refresh_icon))
                assertTrue(root.label(R.id.mosque_short_context) in listOf("29 Dec", "29/12"))
                assertTrue(root.findViewById<View>(R.id.widget_refresh).contentDescription.contains("Refresh"))
                assertTrue(root.findViewById<View>(R.id.widget_refresh).isClickable)
            }
        }
    }

    @Test fun mediumExactResponsiveVariantUsesMoreHeightAndAlignsHeader() {
        val current = snapshot(at = "2026-12-28T12:50:00Z")
        val options = android.os.Bundle().apply {
            putParcelableArrayList(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(android.util.SizeF(360f, 235f)))
        }
        for (mode in WidgetAppearance.StripContent.entries) {
            val appearance = both.copy(stripContent = mode)
            val sized = WidgetUpdater.sizedViews(context, WidgetKind.TIMELINE, current, options, appearance)
            val selected = android.widget.RemoteViews::class.java.getDeclaredMethod("getRemoteViewsToApply",
                android.content.Context::class.java, android.util.SizeF::class.java)
                .invoke(sized, context, android.util.SizeF(360f, 162f)) as android.widget.RemoteViews
            assertEquals(R.layout.widget_timeline_medium, selected.layoutId)
            render("mosque-oneui-4x2-exact-${mode.name}", 360, 162, current, appearance, views = selected) { root ->
                assertTimes(root, current, appearance)
                val title = root.findViewById<View>(R.id.widget_mosque)
                val grid = root.findViewById<View>(R.id.mosque_grid)
                val density = context.resources.displayMetrics.density
                val titleBounds = Rect(0, 0, title.width, title.height).also {
                    root.offsetDescendantRectToMyCoords(title, it)
                }
                assertTrue("medium metadata stays at top", titleBounds.top <= 18 * density)
                assertTrue("grid stays within bottom inset", grid.bottom <= root.height - root.paddingBottom)
                assertTrue("medium uses available height", root.height - grid.bottom <= 32 * density)
            }
        }
    }

    @Test fun frameworkKeepsPortraitAndLandscapeSizesAndFitsPaddedHost() {
        val current = snapshot(at = "2026-12-28T12:50:00Z")
        val portrait = android.util.SizeF(392f, 176f)
        val landscape = android.util.SizeF(720f, 106f)
        val options = android.os.Bundle().apply {
            putParcelableArrayList(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(portrait, landscape))
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 392)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 176)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 720)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 106)
        }
        assertEquals(portrait, TimelineHostSizing.previewTarget(options, false, portrait))
        assertEquals(landscape, TimelineHostSizing.previewTarget(options, true, portrait))
        val variants = TimelineHostSizing.variants(options)
        assertTrue(variants.containsAll(listOf(portrait, landscape, android.util.SizeF(376f, 160f))))
        assertTrue(variants.size <= 16)
        assertEquals(440 to 230, WidgetConfigPreview.timelineBounds(context, 440, 230))
        for ((w, h) in listOf(392 to 176, 376 to 160, 720 to 106)) {
            val responsive = WidgetUpdater.sizedViews(context, WidgetKind.TIMELINE, current, options, both)
            val selected = android.widget.RemoteViews::class.java.getDeclaredMethod("getRemoteViewsToApply",
                android.content.Context::class.java, android.util.SizeF::class.java)
                .invoke(responsive, context, android.util.SizeF(w.toFloat(), h.toFloat())) as android.widget.RemoteViews
            if (h >= 130) assertEquals(R.layout.widget_timeline_medium, selected.layoutId)
            render("mosque-host-${w}x$h", w, h, current, both, views = selected) { root ->
                assertTimes(root, current, both)
                val density = context.resources.displayMetrics.density
                if (h >= 130) {
                    val title = root.findViewById<View>(R.id.widget_mosque)
                    val bounds = Rect(0, 0, title.width, title.height).also {
                        root.offsetDescendantRectToMyCoords(title, it)
                    }
                    assertTrue("medium title remains at top", bounds.top <= 18 * density)
                    assertTrue("roomier host uses readable time type",
                        root.findViewById<TextView>(R.id.mosque_jamaat_0).textSize / density >= 18f)
                }
            }
        }
    }

    @Test fun wideTallReportedHostUsesMediumInsteadOfCentredFullTemplate() {
        val current = snapshot(at = "2026-12-28T12:50:00Z")
        val medium = TimelineWidgetRenderer.views(context, current, 440, 230, both)
        assertEquals(R.layout.widget_timeline_medium, medium.layoutId)
        assertEquals(R.layout.widget_timeline,
            TimelineWidgetRenderer.views(context, current, 360, 235, both).layoutId)
        render("mosque-wide-medium-440x230", 440, 230, current, both, views = medium) { root ->
            assertTimes(root, current, both)
            val title = root.findViewById<View>(R.id.widget_mosque)
            val bounds = Rect(0, 0, title.width, title.height).also {
                root.offsetDescendantRectToMyCoords(title, it)
            }
            assertTrue(bounds.top <= 18 * context.resources.displayMetrics.density)
        }
    }

    @Test fun mediumPolishBalancesMetadataAndTimetableAcrossTypographyAndTimeModes() {
        val current = snapshot(at = "2026-12-28T17:01:00Z")
        val density = context.resources.displayMetrics.density
        for (mode in WidgetAppearance.StripContent.entries) {
            var balancedTime = 0f
            var balancedName = 0f
            for (typography in listOf(WidgetAppearance.Typography.BALANCED, WidgetAppearance.Typography.LARGE)) {
                val appearance = both.copy(stripContent = mode, typography = typography)
                for (height in listOf(150, 162)) {
                    render("mosque-polished-4x2-${mode.name}-${typography.name}-$height", 360, height,
                        current, appearance, actualHeight = 162) { root ->
                        assertTimes(root, current, appearance)
                        fun rect(id: Int): Rect {
                            val view = root.findViewById<View>(id)
                            return Rect(0, 0, view.width, view.height).also { root.offsetDescendantRectToMyCoords(view, it) }
                        }
                        val title = rect(R.id.widget_mosque)
                        val rail = rect(R.id.mosque_rail)
                        val refresh = rect(R.id.widget_refresh)
                        val grid = rect(R.id.mosque_grid)
                        assertTrue("header stays near top", title.top <= 18 * density)
                        assertTrue("header-to-rail gap is bounded", (rail.top - title.bottom) / density <= 22f)
                        assertTrue("refresh keeps its full target and never overlaps rail",
                            refresh.width() >= 48 * density && refresh.height() >= 48 * density &&
                                refresh.bottom <= rail.top)
                        assertTrue("bottom breathing room without a large blank footer",
                            (root.height - grid.bottom) / density in 8f..25f)
                        val timeId = if (mode == WidgetAppearance.StripContent.BEGINNING)
                            R.id.mosque_begin_4 else R.id.mosque_jamaat_4
                        val time = root.findViewById<TextView>(timeId).textSize / density
                        val name = root.findViewById<TextView>(R.id.mosque_name_4).textSize / density
                        assertTrue("readable times", time >= if (mode == WidgetAppearance.StripContent.BOTH) 16f else 18f)
                        assertTrue("readable names", name >= 12f)
                        if (height == 162) {
                            if (typography == WidgetAppearance.Typography.BALANCED) {
                                balancedTime = time
                                balancedName = name
                            } else {
                                assertTrue("Large doesn't shrink fitted values", time >= balancedTime)
                                assertTrue("Large doesn't shrink fitted names", name >= balancedName)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun mediumUsesRecoveredRailHeightAndPreservesFutureDateWithLargeFonts() {
        val resources = context.resources
        val original = android.content.res.Configuration(resources.configuration)
        val current = snapshot(use24 = false, at = "2026-12-28T18:16:00Z")
        try {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(android.content.res.Configuration(original).apply { fontScale = 1.5f },
                resources.displayMetrics)
            val appearance = both.copy(typography = WidgetAppearance.Typography.LARGE)
            render("mosque-polished-4x2-tomorrow-12h-large-system", 392, 176, current, appearance) { root ->
                assertTimes(root, current, appearance)
                assertTrue(root.visible(R.id.mosque_rail_short))
                assertTrue(root.label(R.id.mosque_full_stamp).contains("29 Dec"))
                val stamp = root.findViewById<TextView>(R.id.mosque_full_stamp)
                assertTrue(stamp.layout.height <= stamp.height - stamp.totalPaddingTop - stamp.totalPaddingBottom)
                val grid = root.findViewById<View>(R.id.mosque_grid)
                assertTrue("unused gap-label height goes to the table",
                    root.height - grid.bottom <= 20 * resources.displayMetrics.density)
            }
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(original, resources.displayMetrics)
        }
    }

    @Test fun shortWideWithSmallSystemTextStillGivesSingleTimePriority() {
        val resources = context.resources
        val original = android.content.res.Configuration(resources.configuration)
        try {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(android.content.res.Configuration(original).apply { fontScale = .75f },
                resources.displayMetrics)
            for (mode in listOf(WidgetAppearance.StripContent.BEGINNING, WidgetAppearance.StripContent.JAMAAT)) {
                val appearance = both.copy(stripContent = mode, typography = WidgetAppearance.Typography.COMPACT)
                render("mosque-oneui-small-font-${mode.name}", 360, 64, snapshot(), appearance, actualHeight = 74) { root ->
                    assertTimes(root, snapshot(), appearance)
                    val time = root.findViewById<TextView>(if (mode == WidgetAppearance.StripContent.BEGINNING)
                        R.id.mosque_begin_0 else R.id.mosque_jamaat_0)
                    assertTrue("minimum physical single time size", time.textSize / resources.displayMetrics.density >= 15f)
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(original, resources.displayMetrics)
        }
    }

    @Test fun reapplyUpdatesRowsAndRetainsHighlight() {
        val root = TimelineWidgetRenderer.views(context, snapshot(), 360, 235, both)
            .apply(context, FrameLayout(context)) as ViewGroup
        TimelineWidgetRenderer.views(context, snapshot(), 360, 235,
            both.copy(stripContent = WidgetAppearance.StripContent.JAMAAT)).reapply(context, root)
        assertTrue(root.visible(R.id.mosque_rail))
        assertFalse(root.visible(R.id.mosque_begin_0))
        assertNotNull(root.findViewById<View>(R.id.mosque_column_0).background)
        TimelineWidgetRenderer.views(context, snapshot(), 360, 235, both).reapply(context, root)
        assertTrue(root.visible(R.id.mosque_rail))
        assertTrue(root.visible(R.id.mosque_begin_0))
        assertNotNull(root.findViewById<View>(R.id.mosque_column_0).background)
    }
}
