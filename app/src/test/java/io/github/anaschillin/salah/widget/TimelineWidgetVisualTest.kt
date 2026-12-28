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
    private val context get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.of("Europe/London")
    private val date = LocalDate.of(2026, 12, 25)
    private val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 9),
        PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
        PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
        PrayerField.ASR_BEGIN to LocalTime.of(14, 11), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
        PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 57), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0),
        PrayerField.ISHA_BEGIN to LocalTime.of(18, 4), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
    private val table = Timetable(listOf(DayRow(date, times), DayRow(date.plusDays(1), times)), "synthetic")
    private fun snapshot(use24: Boolean = true, at: String = "2026-12-25T14:55:00Z") =
        WidgetSnapshot.create(table, "My Mosque", zone, Instant.parse(at), use24)

    private fun render(name: String, width: Int, height: Int, snapshot: WidgetSnapshot,
        appearance: WidgetAppearance, verify: (ViewGroup) -> Unit) {
        val root = TimelineWidgetRenderer.views(context, snapshot, width, height, appearance)
            .apply(context, FrameLayout(context)) as ViewGroup
        val density = context.resources.displayMetrics.density
        val w = (width * density).toInt(); val h = (height * density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val output = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
        File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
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
    private fun ViewGroup.visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    @Test fun compactSingleFocusShowsActualRailAndSnapshot() =
        render("timeline-compact-jamaat", 286, 76, snapshot(),
            WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT)) { root ->
            assertTrue(root.visible(R.id.widget_events))
            assertTrue(root.visible(R.id.timeline_jamaat_rail))
            assertFalse(root.visible(R.id.timeline_begin_rail))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("Asr 15:00"))
            assertTrue(root.label(R.id.timeline_stamp).contains("14:55"))
            val rail = root.findViewById<ImageView>(R.id.timeline_jamaat_rail)
            assertNotNull(rail.drawable)
            assertTrue(rail.contentDescription.contains("Asr 15:00, next published event"))
            assertTrue(rail.contentDescription.contains("Jumu'ah 12:45, published time elapsed"))
        }

    private fun assertCompactBoth(root: ViewGroup) {
        assertFalse(root.visible(R.id.widget_status))
        assertTrue(root.visible(R.id.widget_events))
        assertTrue(root.visible(R.id.timeline_begin_compact_rail))
        assertTrue(root.visible(R.id.timeline_jamaat_compact_rail))
        assertFalse(root.visible(R.id.timeline_begin_rail))
        assertFalse(root.visible(R.id.timeline_jamaat_rail))
        val begin = root.findViewById<ImageView>(R.id.timeline_begin_compact_rail)
        val jamaat = root.findViewById<ImageView>(R.id.timeline_jamaat_compact_rail)
        assertNotNull(begin.drawable)
        assertNotNull(jamaat.drawable)
        assertTrue("Intermediate track has positive height", begin.height > 0 && jamaat.height > 0)
        assertTrue("Beginning header and rail precede Jamaat",
            root.findViewById<TextView>(R.id.timeline_begin_label).bottom <= begin.top &&
                begin.bottom <= root.findViewById<TextView>(R.id.timeline_jamaat_label).top &&
                root.findViewById<TextView>(R.id.timeline_jamaat_label).bottom <= jamaat.top &&
                jamaat.bottom <= root.findViewById<TextView>(R.id.timeline_stamp).top)
        assertTrue("Beginning heading remains legible",
            root.findViewById<TextView>(R.id.timeline_begin_label).textSize >=
                10 * context.resources.displayMetrics.scaledDensity)
    }

    @Test fun shortBothRetainsIndependentRailsAndNextEvents() =
        render("timeline-compact-both", 286, 76, snapshot(),
            WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT,
                stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertCompactBoth(root)
            assertTrue(root.label(R.id.timeline_begin_label).contains("Maghrib 15:57"))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("Asr 15:00"))
            assertTrue(root.label(R.id.timeline_stamp).contains("14:55"))
            val begin = root.findViewById<ImageView>(R.id.timeline_begin_compact_rail)
            val jamaat = root.findViewById<ImageView>(R.id.timeline_jamaat_compact_rail)
            assertTrue(begin.contentDescription.contains("Maghrib 15:57, next published event"))
            assertTrue(jamaat.contentDescription.contains("Asr 15:00, next published event"))
        }

    @Test fun fourByTwoRestoresFullRails() =
        render("timeline-four-by-two-both", 286, 130, snapshot(),
            WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertTrue(root.visible(R.id.timeline_begin_rail))
            assertTrue(root.visible(R.id.timeline_jamaat_rail))
            assertFalse(root.visible(R.id.timeline_begin_compact_rail))
            assertFalse(root.visible(R.id.timeline_jamaat_compact_rail))
        }

    @Test fun shortBothPreservesFutureDatesAndTwelveHourTimes() =
        render("timeline-compact-both-tomorrow", 286, 76,
            snapshot(false, "2026-12-25T20:00:00Z"),
            WidgetAppearance(theme = WidgetAppearance.Theme.LIGHT,
                stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertCompactBoth(root)
            assertTrue(root.label(R.id.timeline_begin_label).contains("6:09 am · Sat 26 Dec"))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("7:00 am · Sat 26 Dec"))
            assertTrue(root.label(R.id.timeline_stamp).contains("Fri 25 Dec"))
        }

    @Test fun sameHostReapplyRestoresSelectedModeWithoutDuplicateRails() {
        val both = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)
        val snap = snapshot()
        val root = TimelineWidgetRenderer.views(context, snap, 330, 256, both)
            .apply(context, FrameLayout(context)) as ViewGroup
        assertTrue(root.visible(R.id.timeline_begin_rail))
        assertTrue(root.visible(R.id.timeline_values))
        TimelineWidgetRenderer.views(context, snap, 286, 76, both).reapply(context, root)
        assertTrue(root.visible(R.id.timeline_begin_compact_rail))
        assertTrue(root.visible(R.id.timeline_jamaat_compact_rail))
        assertFalse(root.visible(R.id.timeline_begin_rail))
        assertFalse(root.visible(R.id.timeline_values))
        TimelineWidgetRenderer.views(context, snap, 286, 76,
            both.copy(stripContent = WidgetAppearance.StripContent.JAMAAT)).reapply(context, root)
        assertFalse(root.visible(R.id.timeline_begin_label))
        assertFalse(root.visible(R.id.timeline_begin_compact_rail))
        assertFalse(root.visible(R.id.timeline_jamaat_compact_rail))
        assertTrue(root.visible(R.id.timeline_jamaat_rail))
        TimelineWidgetRenderer.views(context, snap, 330, 256, both).reapply(context, root)
        assertTrue(root.visible(R.id.timeline_begin_rail))
        assertTrue(root.visible(R.id.timeline_jamaat_rail))
        assertTrue(root.visible(R.id.timeline_values))
        assertFalse(root.visible(R.id.timeline_begin_compact_rail))
    }

    @Test fun expandedBothShowsIndependentRailsAndExactValues() =
        render("timeline-expanded-both", 330, 256, snapshot(),
            WidgetAppearance(theme = WidgetAppearance.Theme.MIDNIGHT,
                stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertTrue(root.visible(R.id.widget_events))
            assertTrue(root.visible(R.id.timeline_begin_rail))
            assertTrue(root.visible(R.id.timeline_jamaat_rail))
            assertTrue(root.visible(R.id.timeline_values))
            assertTrue(root.label(R.id.timeline_begin_label).contains("Maghrib 15:57"))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("Asr 15:00"))
            assertEquals("Asr\n14:11\n15:00", root.label(R.id.timeline_value_2))
            assertTrue(root.visible(R.id.widget_refresh))
        }

    @Test fun lightBeginningOnlyTwelveHourExpanded() =
        render("timeline-expanded-ivory-beginning", 330, 156, snapshot(false),
            WidgetAppearance(theme = WidgetAppearance.Theme.LIGHT,
                stripContent = WidgetAppearance.StripContent.BEGINNING, showCountdown = false)) { root ->
            assertTrue(root.visible(R.id.timeline_begin_rail))
            assertFalse(root.visible(R.id.timeline_jamaat_rail))
            assertTrue(root.visible(R.id.timeline_values))
            assertTrue(root.label(R.id.timeline_begin_label).contains("3:57 pm"))
            assertFalse(root.label(R.id.timeline_begin_label).contains("~"))
        }

    @Test fun afterIshaNamesTomorrowButRailRemainsTodaysElapsedTimes() =
        render("timeline-after-isha", 330, 156, snapshot(true, "2026-12-25T20:00:00Z"),
            WidgetAppearance(theme = WidgetAppearance.Theme.AMOLED)) { root ->
            assertTrue(root.visible(R.id.timeline_jamaat_rail))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("Sat 26 Dec"))
            assertTrue(root.label(R.id.timeline_stamp).contains("Fri 25 Dec"))
            assertFalse(root.findViewById<ImageView>(R.id.timeline_jamaat_rail).contentDescription.contains("next published event"))
        }

    @Test fun missingCoverageShowsStatusInsteadOfImaginaryProgress() =
        render("timeline-no-data", 200, 64,
            WidgetSnapshot.create(null, null, null, Instant.parse("2026-12-25T14:55:00Z"), true),
            WidgetAppearance()) { root ->
            assertTrue(root.visible(R.id.widget_status))
            assertFalse(root.visible(R.id.widget_events))
            assertTrue(root.label(R.id.widget_status).contains("Import"))
        }

    @Test fun minimumBothStillHasTwoRails() =
        render("timeline-narrow-both", 200, 64, snapshot(),
            WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertCompactBoth(root)
            assertTrue(root.label(R.id.timeline_begin_label).contains("Maghrib 15:57"))
            assertTrue(root.label(R.id.timeline_jamaat_label).contains("Asr 15:00"))
        }

    @Test fun extremeBoundsMayUseExplicitTextFallback() =
        render("timeline-extreme-both", 180, 56, snapshot(),
            WidgetAppearance(stripContent = WidgetAppearance.StripContent.BOTH)) { root ->
            assertTrue(root.visible(R.id.widget_status))
            assertFalse(root.visible(R.id.widget_events))
            assertTrue(root.findViewById<TextView>(R.id.widget_status).contentDescription.contains("Maghrib 15:57"))
            assertTrue(root.findViewById<TextView>(R.id.widget_status).contentDescription.contains("Asr 15:00"))
        }
}
