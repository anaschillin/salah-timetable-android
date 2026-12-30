package io.github.anaschillin.salah.widget

import android.content.Context

import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.OfflineDashboard
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WidgetTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val zone = ZoneId.of("Europe/London")

    @Before fun reset() {
        context.deleteDatabase("salah_offline.db")
        context.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().clear().commit()
    }
    @After fun cleanup() { context.deleteDatabase("salah_offline.db") }

    @Test fun dashboardNewPlacementPresetDoesNotChangeLegacyOrSavedSettings() {
        val ledger = context.getSharedPreferences("widget_dashboard_placements", Context.MODE_PRIVATE)
        ledger.edit().clear().commit()
        WidgetAppearance.clear(context)
        WidgetAppearance.save(context, 102, WidgetAppearance(hubModules = 4))
        // The complete first enumeration may run immediately after an upgrade.
        WidgetAppearance.observeHubPlacements(context, intArrayOf(101, 102))
        assertEquals(15, WidgetAppearance.read(context, 101).hubModules)
        assertEquals(4, WidgetAppearance.read(context, 102).hubModules)
        // A subsequent new placement gets the two-section preset; unknown IDs
        // never change the legacy read fallback.
        WidgetAppearance.observeHubPlacements(context, intArrayOf(101, 102, 103))
        assertEquals(10, WidgetAppearance.read(context, 103).hubModules)
        assertEquals(15, WidgetAppearance.read(context, 104).hubModules)
        WidgetAppearance.save(context, 103, WidgetAppearance(hubModules = 15))
        WidgetAppearance.observeHubPlacements(context, intArrayOf(101, 102, 103))
        assertEquals(15, WidgetAppearance.read(context, 103).hubModules)
        // User data deletion still must not reclassify a known existing ID.
        WidgetAppearance.clear(context)
        WidgetAppearance.observeHubPlacements(context, intArrayOf(101, 102, 103))
        assertEquals(15, WidgetAppearance.read(context, 103).hubModules)
        WidgetAppearance.forgetHubPlacements(context, intArrayOf(103))
        WidgetAppearance.observeHubPlacements(context, intArrayOf(101, 102, 103))
        assertEquals(10, WidgetAppearance.read(context, 103).hubModules)
        ledger.edit().clear().commit()
        WidgetAppearance.clear(context)
    }

    @Test fun freshBootstrappedInstallGetsSimplerDashboardAndSavedChoiceWins() {
        val ledger = context.getSharedPreferences("widget_dashboard_placements", Context.MODE_PRIVATE)
        ledger.edit().clear().commit()
        WidgetAppearance.clear(context)
        WidgetAppearance.observeHubPlacements(context, intArrayOf())
        WidgetAppearance.save(context, 202, WidgetAppearance(hubModules = 0))
        WidgetAppearance.save(context, 203, WidgetAppearance(hubModules = 9))
        WidgetAppearance.observeHubPlacements(context, intArrayOf(201, 202, 203))
        assertEquals(9, WidgetAppearance.read(context, 203).hubModules)
        assertEquals(10, WidgetAppearance.read(context, 201).hubModules)
        assertEquals(0, WidgetAppearance.read(context, 202).hubModules)
        ledger.edit().clear().commit()
        WidgetAppearance.clear(context)
    }

    private fun assertCompactBounds(snapshot: io.github.anaschillin.salah.core.WidgetSnapshot) {
        val density = context.resources.displayMetrics.density
        for ((wdp, hdp) in listOf(250 to 72, 286 to 76, 350 to 90)) {
            val root = WidgetUpdater.upcomingViews(context, snapshot, wdp, hdp).apply(context, FrameLayout(context)) as android.view.ViewGroup
            val w = (wdp * density).toInt()
            val h = (hdp * density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            assertTrue("Safe horizontal inset", root.paddingLeft >= (12 * density).toInt())
            for (id in listOf(R.id.widget_mosque, R.id.widget_next_jamaat, R.id.widget_next_salah)) {
                val child = root.findViewById<TextView>(id)
                if (id != R.id.widget_mosque && root.findViewById<View>(R.id.widget_events).visibility == View.GONE) {
                    assertTrue(root.findViewById<TextView>(R.id.widget_status).text.contains("Jamaat:"))
                    continue
                }
                val rect = android.graphics.Rect(0, 0, child.width, child.height)
                root.offsetDescendantRectToMyCoords(child, rect)
                val name = child.resources.getResourceEntryName(id)
                assertTrue("Non-empty bounds for $name at $wdp x $hdp: $rect", rect.width() > 0 && rect.height() > 0)
                assertTrue("Content inside widget for $name at $wdp x $hdp: $rect", rect.left >= root.paddingLeft && rect.right <= w && rect.top >= 0 && rect.bottom <= h)
            }
        }
    }

    @Test fun tomorrowLabelsAndTimesFitCompactBounds() {
        val today = LocalDate.of(2026, 12, 24)
        val table = Timetable(listOf(
            DayRow(today, mapOf(PrayerField.ISHA_BEGIN to LocalTime.of(18, 0), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))),
            DayRow(today.plusDays(1), mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0)))
        ), "test")
        val snap = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "My Mosque", zone,
            Instant.parse("2026-12-24T20:15:00Z"), true).forHostClock(645)
        val view = WidgetUpdater.upcomingViews(context, snap, 286, 76).apply(context, FrameLayout(context))
        assertEquals("07:00", view.findViewById<TextView>(R.id.widget_next_jamaat).text.toString())
        assertEquals("Fajr Jamaat", view.findViewById<TextView>(R.id.widget_next_jamaat_label).text.toString())
        assertEquals("Fajr Jamaat, 07:00, Fri 25 Dec.", view.findViewById<TextView>(R.id.widget_next_jamaat).contentDescription)
        assertEquals("06:08", view.findViewById<TextView>(R.id.widget_next_salah).text.toString())
        assertEquals("My Mosque", view.findViewById<TextView>(R.id.widget_mosque).text.toString())
        assertEquals("Fri 25 Dec", view.findViewById<TextView>(R.id.widget_date).text.toString())
        assertCompactBounds(snap)
    }

    @Test fun staleTimestampShownOnlyWhenReadFails() {
        val failed = io.github.anaschillin.salah.core.WidgetSnapshot.create(null, null, null, now, true, loadFailed = true)
            .copy(updated = "Thu 24 Dec · 11:59")
        val stale = WidgetUpdater.upcomingViews(context, failed, 286, 76).apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, stale.findViewById<TextView>(R.id.widget_updated).visibility)
        assertTrue(stale.findViewById<TextView>(R.id.widget_updated).text.toString().contains("11:59"))
        assertEquals(View.GONE, stale.findViewById<View>(R.id.widget_events).visibility)
        val empty = io.github.anaschillin.salah.core.WidgetSnapshot.create(null, null, null, now, true)
        WidgetUpdater.upcomingViews(context, empty, 286, 76).reapply(context, stale)
        assertEquals(View.GONE, stale.findViewById<TextView>(R.id.widget_updated).visibility)
    }

    @Test fun widgetsReadApprovedRowsAndClearAfterDeletion() {
        val db = TimetableDb(context)
        try {
            val table = Timetable(listOf(DayRow(LocalDate.of(2026, 12, 24),
                mapOf(PrayerField.ASR_BEGIN to LocalTime.of(14, 0),
                    PrayerField.ASR_JAMAAT to LocalTime.of(14, 15)))), "test")
            db.approve(table, "Widget Masjid", zone)
            val snapshot = WidgetUpdater.loadSnapshot(context, now).forHostClock(135)
            assertEquals("Widget Masjid", snapshot.mosque)
            assertTrue(snapshot.nextJamaat.endsWith("14:15"))
            val daily = WidgetUpdater.dailyViews(context, snapshot).apply(context, FrameLayout(context))
            assertEquals("Widget Masjid", daily.findViewById<TextView>(R.id.widget_mosque).text.toString())
            assertEquals("Thu 24 Dec", daily.findViewById<TextView>(R.id.widget_date).text.toString())
            assertEquals(View.GONE, daily.findViewById<TextView>(R.id.widget_updated).visibility)
            assertTrue(daily.findViewById<TextView>(R.id.widget_updated).contentDescription.toString().contains("Thu 24 Dec"))
            assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_table).visibility)
            assertEquals("14:15", daily.findViewById<TextView>(R.id.widget_jamaat_2).text.toString())
            assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_highlight_2).visibility)
            assertEquals(context.getColor(R.color.widget_highlight_ink),
                daily.findViewById<TextView>(R.id.widget_jamaat_2).currentTextColor)
            val passed = WidgetUpdater.loadSnapshot(context, Instant.parse("2026-12-24T14:16:00Z"))
            WidgetUpdater.dailyViews(context, passed).reapply(context, daily)
            assertEquals(View.GONE, daily.findViewById<View>(R.id.widget_highlight_2).visibility)
            assertEquals(context.getColor(R.color.widget_past),
                daily.findViewById<TextView>(R.id.widget_jamaat_2).currentTextColor)
            val compact = WidgetUpdater.upcomingViews(context, snapshot).apply(context, FrameLayout(context))
            assertTrue(compact.findViewById<TextView>(R.id.widget_next_jamaat).text.toString().endsWith("14:15"))
            val oneRow = WidgetUpdater.upcomingViews(context, snapshot, 286, 76).apply(context, FrameLayout(context))
            assertEquals("14:15", oneRow.findViewById<TextView>(R.id.widget_next_jamaat).text.toString())
            assertEquals("Asr Jamaat", oneRow.findViewById<TextView>(R.id.widget_next_jamaat_label).text.toString())
            assertEquals("Asr Jamaat, 14:15, Thu 24 Dec.", oneRow.findViewById<TextView>(R.id.widget_next_jamaat).contentDescription)
            assertEquals(oneRow.findViewById<TextView>(R.id.widget_next_jamaat).autoSizeMaxTextSize, oneRow.findViewById<TextView>(R.id.widget_next_salah).autoSizeMaxTextSize)
            assertCompactBounds(snapshot)
            assertTrue(oneRow.findViewById<View>(R.id.widget_events).visibility == View.VISIBLE ||
                oneRow.findViewById<TextView>(R.id.widget_status).text.contains("Jamaat: Asr 14:15"))
            db.erase()
            val empty = WidgetUpdater.loadSnapshot(context, now)
            assertEquals("Import a mosque timetable", empty.status)
            val erased = WidgetUpdater.dailyViews(context, empty).apply(context, FrameLayout(context))
            assertEquals(View.GONE, erased.findViewById<View>(R.id.widget_table).visibility)
            assertEquals("—", erased.findViewById<TextView>(R.id.widget_jamaat_2).text.toString())
        } finally {
            db.close()
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun newWidgetsShowPublishedValuesAndRollover() {
        val today = LocalDate.of(2026, 12, 24)
        val table = Timetable(listOf(
            DayRow(today, mapOf(PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
                PrayerField.ASR_JAMAAT to LocalTime.of(14, 15), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))),
            DayRow(today.plusDays(1), mapOf(PrayerField.FAJR_JAMAAT to LocalTime.of(7, 5),
                PrayerField.JUMUAH_JAMAAT to LocalTime.of(13, 0)))
        ), "test")
        val active = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "Widget Masjid", zone, now, true).forHostClock()
        val square = WidgetUpdater.squareViews(context, active).apply(context, FrameLayout(context))
        assertEquals("Asr Jamaat", square.findViewById<TextView>(R.id.widget_square_label).text.toString())
        assertEquals("14:15", square.findViewById<TextView>(R.id.widget_square_time).text.toString())
        assertClock(square, R.id.widget_square_countdown, active, 135)
        val strip = WidgetUpdater.stripViews(context, active, 286).apply(context, FrameLayout(context))
        assertEquals("✓ Fajr", strip.findViewById<TextView>(R.id.widget_strip_label_0).text.toString())
        assertEquals("07:00", strip.findViewById<TextView>(R.id.widget_strip_0).text.toString())
        assertEquals("› Asr", strip.findViewById<TextView>(R.id.widget_strip_label_2).text.toString())
        assertEquals("14:15", strip.findViewById<TextView>(R.id.widget_strip_2).text.toString())
        assertEquals("Dhuhr", strip.findViewById<TextView>(R.id.widget_strip_label_1).text.toString())
        assertEquals("—", strip.findViewById<TextView>(R.id.widget_strip_1).text.toString())
        val evening = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "Widget Masjid", zone,
            Instant.parse("2026-12-24T20:15:00Z"), true).forHostClock()
        WidgetUpdater.squareViews(context, evening).reapply(context, square)
        assertEquals("Fri 25 Dec", square.findViewById<TextView>(R.id.widget_date).text.toString())
        assertEquals("Fajr Jamaat", square.findViewById<TextView>(R.id.widget_square_label).text.toString())
        assertEquals("07:05", square.findViewById<TextView>(R.id.widget_square_time).text.toString())
        assertClock(square, R.id.widget_square_countdown, evening, 650)
        WidgetUpdater.stripViews(context, evening, 286).reapply(context, strip)
        assertEquals("Fri 25 Dec", strip.findViewById<TextView>(R.id.widget_mosque).text.toString())
        assertEquals("Jumu'ah", strip.findViewById<TextView>(R.id.widget_strip_label_1).text.toString())
        assertEquals("13:00", strip.findViewById<TextView>(R.id.widget_strip_1).text.toString())
        WidgetUpdater.stripViews(context, evening, 200).reapply(context, strip)
        assertEquals(View.GONE, strip.findViewById<View>(R.id.widget_events).visibility)
        assertEquals("Jamaat: Fajr · 07:05 · Fri 25 Dec", strip.findViewById<TextView>(R.id.widget_status).text.toString())
        val empty = io.github.anaschillin.salah.core.WidgetSnapshot.create(null, null, null, now, true)
        WidgetUpdater.squareViews(context, empty).reapply(context, square)
        WidgetUpdater.stripViews(context, empty, 286).reapply(context, strip)
        assertEquals(View.GONE, square.findViewById<View>(R.id.widget_events).visibility)
        assertEquals(View.GONE, strip.findViewById<View>(R.id.widget_events).visibility)
        assertEquals("Import a mosque timetable", strip.findViewById<TextView>(R.id.widget_status).text.toString())
    }

    @Test fun widgetSettingsAreIndependentAndRemovedWithInstance() {
        WidgetAppearance.clear(context)
        val custom = WidgetAppearance(WidgetAppearance.Theme.AMOLED, false, false, false, WidgetAppearance.StripContent.BOTH, 0, WidgetAppearance.Typography.EXTRA_LARGE, WidgetAppearance.StripContent.BEGINNING)
        WidgetAppearance.save(context, 101, custom)
        assertEquals(custom, WidgetAppearance.read(context, 101))
        assertEquals(WidgetAppearance(), WidgetAppearance.read(context, 102))
        WidgetAppearance.save(context, 102, WidgetAppearance(WidgetAppearance.Theme.LIGHT, typography = WidgetAppearance.Typography.COMPACT))
        WidgetAppearance.remove(context, intArrayOf(101))
        assertEquals(WidgetAppearance(), WidgetAppearance.read(context, 101))
        assertEquals(WidgetAppearance.Theme.LIGHT, WidgetAppearance.read(context, 102).theme)
        assertEquals(WidgetAppearance.Typography.COMPACT, WidgetAppearance.read(context, 102).typography)
        context.getSharedPreferences("widget_appearance", 0).edit().putString("102_theme", "invalid").putString("102_typography", "invalid").putString("102_hub_daily", "invalid").commit()
        assertEquals(WidgetAppearance.Theme.SYSTEM, WidgetAppearance.read(context, 102).theme)
        assertEquals(WidgetAppearance.Typography.BALANCED, WidgetAppearance.read(context, 102).typography)
        assertEquals(WidgetAppearance.StripContent.BOTH, WidgetAppearance.read(context, 102).hubDailyContent)
        WidgetAppearance.clear(context)
    }

    @Test fun themeOverridesRemainIndependentAndInheritApplicationChanges() {
        val prefs = context.getSharedPreferences(OfflineDashboard.PREFS, 0)
        prefs.edit().putString("appearance", "midnight").commit()
        WidgetAppearance.save(context, 201, WidgetAppearance(theme = WidgetAppearance.Theme.INHERIT))
        WidgetAppearance.save(context, 202, WidgetAppearance(theme = WidgetAppearance.Theme.LIGHT))
        val inherited = WidgetColors.resolve(context, WidgetAppearance.read(context, 201).theme)
        val overridden = WidgetColors.resolve(context, WidgetAppearance.read(context, 202).theme)
        assertEquals(context.getColor(R.color.palette_midnight_background), inherited.backgroundColor)
        assertEquals(context.getColor(R.color.palette_ivory_background), overridden.backgroundColor)
        prefs.edit().putString("appearance", "amoled").commit()
        assertEquals(android.graphics.Color.BLACK, WidgetColors.resolve(context,
            WidgetAppearance.read(context, 201).theme).backgroundColor)
        assertEquals(overridden, WidgetColors.resolve(context, WidgetAppearance.read(context, 202).theme))
        WidgetAppearance.remove(context, intArrayOf(201, 202))
    }

    @Test fun fixedWidgetThemesMaintainReadableTextContrast() {
        for (theme in WidgetAppearance.Theme.entries.filter { it != WidgetAppearance.Theme.DYNAMIC }) {
            val colors = WidgetColors.resolve(context, theme)
            for (ink in listOf(colors.ink, colors.muted, colors.accent, colors.past)) {
                assertTrue("$theme on background", androidx.core.graphics.ColorUtils.calculateContrast(
                    ink, colors.backgroundColor) >= 4.5)
            }
            assertTrue("$theme selected", androidx.core.graphics.ColorUtils.calculateContrast(
                colors.highlightInk, colors.highlightColor) >= 4.5)
        }
        assertEquals(WidgetColors.resolve(context, WidgetAppearance.Theme.SYSTEM).backgroundColor,
            WidgetColors.resolve(context, WidgetAppearance.Theme.DYNAMIC).backgroundColor)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun appearanceOptionsApplyAndResetWithoutChangingPublishedTimes() {
        val today = LocalDate.of(2026, 12, 24)
        val table = Timetable(listOf(DayRow(today, mapOf(
            PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0), PrayerField.ASR_JAMAAT to LocalTime.of(14, 15)))),
            "synthetic")
        val snap = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "My Mosque", zone, now, true).forHostClock()
        val custom = WidgetAppearance(WidgetAppearance.Theme.LIGHT, false, false, false)
        val square = WidgetUpdater.squareViews(context, snap, custom).apply(context, FrameLayout(context))
        assertEquals(View.GONE, square.findViewById<View>(R.id.widget_mosque).visibility)
        assertEquals("Thu 24 Dec", square.findViewById<TextView>(R.id.widget_date).text.toString())
        assertEquals("14:15", square.findViewById<TextView>(R.id.widget_square_time).text.toString())
        assertEquals(View.GONE, square.findViewById<TextView>(R.id.widget_square_countdown).visibility)
        assertEquals(context.getColor(R.color.palette_ivory_ink), square.findViewById<TextView>(R.id.widget_square_time).currentTextColor)
        WidgetUpdater.squareViews(context, snap).reapply(context, square)
        assertEquals(View.VISIBLE, square.findViewById<View>(R.id.widget_mosque).visibility)
        assertClock(square, R.id.widget_square_countdown, snap, 135)
        val daily = WidgetUpdater.dailyViews(context, snap, 286, 256, custom).apply(context, FrameLayout(context))
        assertEquals(View.GONE, daily.findViewById<View>(R.id.widget_mosque).visibility)
        assertEquals("Thu 24 Dec", daily.findViewById<TextView>(R.id.widget_date).text.toString())
        assertEquals(context.getColor(R.color.palette_ivory_ink), daily.findViewById<TextView>(R.id.widget_jamaat_0).currentTextColor)
        val strip = WidgetUpdater.stripViews(context, snap, 286, custom).apply(context, FrameLayout(context))
        assertEquals("✓ Fajr", strip.findViewById<TextView>(R.id.widget_strip_label_0).text.toString())
        assertEquals("07:00", strip.findViewById<TextView>(R.id.widget_strip_0).text.toString())
        val upcoming = WidgetUpdater.upcomingViews(context, snap, 286, 76, custom).apply(context, FrameLayout(context))
        assertEquals("14:15", upcoming.findViewById<TextView>(R.id.widget_next_jamaat).text.toString())
        assertEquals("Asr Jamaat", upcoming.findViewById<TextView>(R.id.widget_next_jamaat_label).text.toString())
    }

    @Test fun filmstripModesPreserveIndependentPublishedTimes() {
        val table = Timetable(listOf(DayRow(LocalDate.of(2026, 12, 24), mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(6, 8), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
            PrayerField.ASR_BEGIN to LocalTime.of(14, 0), PrayerField.ASR_JAMAAT to LocalTime.of(14, 15)))), "test")
        val snap = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "Test", zone, now, true).forHostClock()
        val begins = WidgetAppearance(stripContent = WidgetAppearance.StripContent.BEGINNING)
        val both = begins.copy(stripContent = WidgetAppearance.StripContent.BOTH)
        val single = WidgetUpdater.stripViews(context, snap, 286, begins).apply(context, FrameLayout(context))
        assertEquals("06:08", single.findViewById<TextView>(R.id.widget_strip_0).text.toString())
        assertEquals("› Asr", single.findViewById<TextView>(R.id.widget_strip_label_2).text.toString())
        val combined = WidgetUpdater.stripViews(context, snap, 286, both).apply(context, FrameLayout(context))
        assertEquals("✓ Fajr", combined.findViewById<TextView>(R.id.widget_strip_label_0).text.toString())
        assertEquals("06:08", combined.findViewById<TextView>(R.id.widget_strip_begin_0).text.toString())
        assertEquals("07:00", combined.findViewById<TextView>(R.id.widget_strip_0).text.toString())
        assertEquals("14:00", combined.findViewById<TextView>(R.id.widget_strip_begin_2).text.toString())
        assertEquals("14:15", combined.findViewById<TextView>(R.id.widget_strip_2).text.toString())
        assertNull(combined.findViewById<TextView>(R.id.widget_strip_begin_2).background)
        assertNotNull(combined.findViewById<View>(R.id.widget_strip_column_2).background)
        assertEquals(View.GONE, combined.findViewById<View>(R.id.widget_strip_header).visibility)
        assertNull(combined.findViewById<TextView>(R.id.widget_strip_2).background)
        assertTrue(combined.findViewById<TextView>(R.id.widget_strip_begin_0).background == null)
        val mid = io.github.anaschillin.salah.core.WidgetSnapshot.create(table, "Test", zone,
            Instant.parse("2026-12-24T14:05:00Z"), true).forHostClock()
        WidgetUpdater.stripViews(context, mid, 286, both).reapply(context, combined)
        assertEquals("› Asr", combined.findViewById<TextView>(R.id.widget_strip_label_2).text.toString())
        assertEquals("14:00", combined.findViewById<TextView>(R.id.widget_strip_begin_2).text.toString())
        assertTrue(combined.findViewById<TextView>(R.id.widget_strip_begin_2).background == null)
        assertNull(combined.findViewById<TextView>(R.id.widget_strip_2).background)
        assertEquals("—", combined.findViewById<TextView>(R.id.widget_strip_begin_1).text.toString())
        val distinct = snap.copy(rows = snap.rows.mapIndexed { i, row ->
            when (i) {
                2 -> row.copy(beginningState = io.github.anaschillin.salah.core.WidgetSnapshot.RowState.PAST)
                3 -> row.copy(beginning = "15:55", beginningState = io.github.anaschillin.salah.core.WidgetSnapshot.RowState.NEXT_BEGINNING)
                else -> row
            }
        })
        WidgetUpdater.stripViews(context, distinct, 286, both).reapply(context, combined)
        assertNotNull(combined.findViewById<View>(R.id.widget_strip_column_2).background)
        assertNull(combined.findViewById<View>(R.id.widget_strip_column_3).background)
        assertEquals("› 15:55", combined.findViewById<TextView>(R.id.widget_strip_begin_3).text.toString())
        WidgetUpdater.stripViews(context, snap, 200, both).reapply(context, combined)
        assertEquals(View.GONE, combined.findViewById<View>(R.id.widget_events).visibility)
        assertTrue(combined.findViewById<TextView>(R.id.widget_status).text.toString().contains("Begins: Asr · 14:00"))
        assertTrue(combined.findViewById<TextView>(R.id.widget_status).text.toString().contains("Jamaat: Asr · 14:15"))
    }

    @Test fun unboundWidgetConfigurationIsRejected() {
        val manager = android.appwidget.AppWidgetManager.getInstance(context)
        assertNull(WidgetKind.forId(context, manager, -1))
        assertNull(WidgetKind.forId(context, manager, 999999))
    }
}
