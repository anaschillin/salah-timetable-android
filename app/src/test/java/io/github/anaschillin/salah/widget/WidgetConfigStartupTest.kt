package io.github.anaschillin.salah.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.materialswitch.MaterialSwitch
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the actual launcher entry point, not just standalone RemoteViews. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetConfigStartupTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun prepare() {
        WidgetAppearance.clear(app)
        app.deleteDatabase("salah_offline.db")
        val date = LocalDate.now(ZoneId.of("Europe/London"))
        val rows = (0L..1L).map { offset ->
            DayRow(date.plusDays(offset), mapOf(
                PrayerField.FAJR_BEGIN to LocalTime.of(6, 9), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
                PrayerField.SUNRISE to LocalTime.of(8, 16), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
                PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
                PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15)))
        }
        val db = TimetableDb(app)
        try {
            val zone = ZoneId.of("Europe/London")
            for (days in rows.groupBy { it.date.year }.values) {
                val candidate = Timetable(days, "a".repeat(64))
                db.approve(candidate, "Test Masjid", zone, db.saved().review(candidate, "Test Masjid", zone))
            }
        } finally { db.close() }
    }

    @After fun cleanup() {
        WidgetAppearance.clear(app)
        app.deleteDatabase("salah_offline.db")
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    @Test fun changingMasjidIsStagedAcrossRotationAndCancelLeavesTheOtherWidgetAlone() {
        val db = TimetableDb(app)
        val state = try {
            val table = checkNotNull(db.load())
            val candidate = Timetable(listOf(table.rows.first()), "b".repeat(64))
            val zone = ZoneId.of("Europe/London")
            val plan = io.github.anaschillin.salah.store.SavedTimetable(null, null, emptyMap())
                .review(candidate, "Second Masjid", zone)
            db.approve(candidate, "Second Masjid", zone, plan, addMasjid = true)
            checkNotNull(db.selection())
        } finally { db.close() }
        val manager = AppWidgetManager.getInstance(app)
        val id = 511
        shadowOf(manager).addBoundWidget(id, AppWidgetProviderInfo().apply {
            provider = ComponentName(app, WidgetKind.RAMADAN.provider)
            initialLayout = R.layout.widget_ramadan
        })
        WidgetAppearance.save(app, id + 1, WidgetAppearance(masjidId = state.primary.id))
        val intent = Intent(app, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        val controller = Robolectric.buildActivity(WidgetConfigActivity::class.java, intent).setup()
        try {
            fun label(value: String) = descendants(controller.get().window.decorView).filterIsInstance<TextView>()
                .single { it.text.toString() == value }
            label("Follow active masjid · Test Masjid").performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            val list = dialog.listView
            assertEquals(3, list.adapter.count)
            list.performItemClick(list.adapter.getView(2, null, list), 2, 2L)
            assertEquals("Fixed masjid · Second Masjid", label("Fixed masjid · Second Masjid").text.toString())
            controller.recreate()
            val fixed = label("Fixed masjid · Second Masjid")
            val root = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val density = root.resources.displayMetrics.density
            val width = (360 * density).toInt()
            val height = (780 * density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
            assertTrue(fixed.width > 0 && fixed.width <= width)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val folder = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
            File(folder, "masjid-widget.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            bitmap.recycle()
            label("Cancel").performClick()
            assertNull(WidgetAppearance.read(app, id).masjidId)
            assertEquals(state.primary.id, WidgetAppearance.read(app, id + 1).masjidId)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun allBoundWidgetsOpenSettingsAndAllowThemeChanges() {
        val manager = AppWidgetManager.getInstance(app)
        for ((index, kind) in WidgetKind.entries.withIndex()) {
            val id = 100 + index
            val info = AppWidgetProviderInfo().apply {
                provider = ComponentName(app, kind.provider)
                initialLayout = when (kind) {
                    WidgetKind.DAILY -> R.layout.widget_daily
                    WidgetKind.UPCOMING -> R.layout.widget_upcoming
                    WidgetKind.SQUARE -> R.layout.widget_square
                    WidgetKind.STRIP -> R.layout.widget_jamaat_strip
                    WidgetKind.HUB -> R.layout.widget_hub
                    WidgetKind.TIMELINE -> R.layout.widget_timeline
                    WidgetKind.RAMADAN -> R.layout.widget_ramadan
                }
            }
            shadowOf(manager).addBoundWidget(id, info)
            manager.updateAppWidgetOptions(id, Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, if (kind == WidgetKind.DAILY) 500 else kind.width)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, if (kind == WidgetKind.DAILY) 500 else kind.height)
            })
            assertEquals(kind, WidgetKind.forId(app, manager, id))
            val intent = Intent(app, WidgetConfigActivity::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            val controller = Robolectric.buildActivity(WidgetConfigActivity::class.java, intent).setup()
            try {
                val activity = controller.get()
                val root = activity.window.decorView
                val views = descendants(root).toList()
                assertFalse("Configuration must stay open: ${kind.title}", activity.isFinishing)
                assertTrue(views.filterIsInstance<TextView>().any { it.text.toString() == "Save widget" })
                assertTrue(views.filterIsInstance<TextView>().any { it.text.toString() == "Cancel" })
                val black = views.filterIsInstance<MaterialRadioButton>().single { it.text.toString() == "AMOLED black" }
                black.performClick()
                assertTrue(black.isChecked)
                val balanced = views.filterIsInstance<MaterialRadioButton>().single { it.text.toString() == "Balanced" }
                assertTrue(balanced.isChecked)
                val large = views.filterIsInstance<MaterialRadioButton>().single { it.text.toString() == "Extra large" }
                large.performClick()
                assertTrue(large.isChecked)
                val expected = when (kind) {
                    WidgetKind.DAILY, WidgetKind.STRIP -> "Dim passed prayers"
                    else -> "Show live countdown when available"
                }
                val toggle = views.filterIsInstance<MaterialSwitch>().single { it.text.toString() == expected }
                toggle.performClick()
                assertFalse(toggle.isChecked)
                if (kind == WidgetKind.HUB) {
                    val heading = views.filterIsInstance<TextView>().single { it.text.toString() == "Dashboard sections" }
                    val appearanceHeading = views.filterIsInstance<TextView>().single { it.text.toString() == "Appearance" }
                    assertTrue(views.indexOf(heading) < views.indexOf(appearanceHeading))
                    val dailyOnly = views.filterIsInstance<MaterialRadioButton>().single { it.text.toString() == "Daily: Jamaat only" }
                    dailyOnly.performClick()
                    assertTrue(dailyOnly.isChecked)
                    val preset = views.filterIsInstance<TextView>().single { it.text.toString() == "Use next times and timetable" }
                    preset.performClick()
                    for (module in WidgetAppearance.HubModule.entries) {
                        val section = views.filterIsInstance<MaterialSwitch>().single { it.text.toString() == module.title }
                        assertEquals(module == WidgetAppearance.HubModule.UPCOMING || module == WidgetAppearance.HubModule.DAILY,
                            section.isChecked)
                        if (section.isChecked) section.performClick()
                        assertFalse(section.isChecked)
                    }
                }
                if (kind == WidgetKind.TIMELINE) {
                    assertTrue(views.filterIsInstance<TextView>().any {
                        it.text.toString().contains("No exact launcher sizes") &&
                            it.text.toString().contains("font scale")
                    })
                    assertFalse(views.filterIsInstance<MaterialRadioButton>().any {
                        it.text.toString() in listOf("Timeline", "Table")
                    })
                }
                if (kind == WidgetKind.STRIP || kind == WidgetKind.HUB || kind == WidgetKind.TIMELINE) {
                    val both = views.filterIsInstance<MaterialRadioButton>().single { it.text.toString() == "Beginning and Jamaat" }
                    both.performClick()
                    assertTrue(both.isChecked)
                }
                val preview = views.filterIsInstance<ImageView>().single { it.contentDescription == "Widget appearance preview" }
                assertTrue("Native snapshot or explicit fallback must be available",
                    preview.drawable != null || views.filterIsInstance<TextView>().any {
                        it.visibility == View.VISIBLE && it.text.toString().startsWith("Preview unavailable")
                    })
                views.filterIsInstance<TextView>().single { it.text.toString() == "Cancel" }.performClick()
                assertEquals(WidgetAppearance(), WidgetAppearance.read(app, id))
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test fun mosqueDefaultsAndSavedChoicesAreInstanceSpecific() {
        val defaults = WidgetAppearance.read(app, 100, WidgetKind.TIMELINE)
        assertEquals(WidgetAppearance.Theme.MIDNIGHT, defaults.theme)
        assertEquals(WidgetAppearance.StripContent.BOTH, defaults.stripContent)
        val legacy = WidgetAppearance(theme = WidgetAppearance.Theme.LIGHT,
            stripContent = WidgetAppearance.StripContent.BEGINNING)
        WidgetAppearance.save(app, 100, legacy)
        assertEquals(legacy, WidgetAppearance.read(app, 100, WidgetKind.TIMELINE))
        // Legacy placements may have saved either style. Ignore only that
        // obsolete key and retain the independent time/theme preferences.
        val previous = defaults.copy(theme = WidgetAppearance.Theme.AMOLED,
            showCountdown = false, stripContent = WidgetAppearance.StripContent.JAMAAT)
        WidgetAppearance.save(app, 101, previous)
        app.getSharedPreferences("widget_appearance", android.content.Context.MODE_PRIVATE)
            .edit().putString("101_timeline_style", "TABLE").apply()
        assertEquals(previous, WidgetAppearance.read(app, 101, WidgetKind.TIMELINE))
        assertEquals(legacy, WidgetAppearance.read(app, 100, WidgetKind.TIMELINE))
        WidgetAppearance.remove(app, intArrayOf(101))
        assertEquals(defaults, WidgetAppearance.read(app, 101, WidgetKind.TIMELINE))
        assertEquals(WidgetAppearance(), WidgetAppearance.read(app, 101, WidgetKind.STRIP))
    }

    @Test fun renderingFailureRemainsNonFatal() {
        assertNull(WidgetConfigPreview.safely { throw IllegalStateException("synthetic preview inflation failure") })
    }
}
