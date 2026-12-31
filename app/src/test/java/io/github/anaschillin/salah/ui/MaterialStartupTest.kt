package io.github.anaschillin.salah.ui

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Tests real Android Activity startup and Material view inflation, not only
 * business logic. Covers both the first-run and approved-timetable paths.
 * Never needs network access or a real timetable PDF.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MaterialStartupTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        app.deleteDatabase("salah_offline.db")
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().clear().commit()
        app.getSharedPreferences(TimetableBrowserActivity.PREFS, 0).edit().clear().commit()
    }

    @After fun clean() {
        app.deleteDatabase("salah_offline.db")
    }

    private fun approvedTimetable() {
        val today = LocalDate.now(ZoneId.of("Europe/London"))
        val rows = listOf(
            DayRow(today, mapOf(
                PrayerField.FAJR_BEGIN to LocalTime.of(5, 30),
                PrayerField.FAJR_JAMAAT to LocalTime.of(6, 15),
                PrayerField.MAGHRIB_BEGIN to LocalTime.of(17, 20),
                PrayerField.MAGHRIB_JAMAAT to LocalTime.of(17, 25)
            )),
            DayRow(today.plusDays(1), mapOf(
                PrayerField.FAJR_BEGIN to LocalTime.of(5, 31),
                PrayerField.FAJR_JAMAAT to LocalTime.of(6, 15)
            ))
        )
        val db = TimetableDb(app)
        try {
            val zone = ZoneId.of("Europe/London")
            for (days in rows.groupBy { it.date.year }.values) {
                val candidate = Timetable(days, "a".repeat(64))
                db.approve(candidate, "Test Masjid", zone, db.saved().review(candidate, "Test Masjid", zone))
            }
        } finally { db.close() }
    }

    private fun containsText(root: View, value: String): Boolean {
        if (root is TextView && root.text?.toString()?.contains(value) == true) return true
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                if (containsText(root.getChildAt(index), value)) return true
            }
        }
        return false
    }

    private fun findButton(root: View, label: String): MaterialButton? {
        if (root is MaterialButton && root.text.toString() == label) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findButton(root.getChildAt(index), label)?.let { return it }
            }
        }
        return null
    }

    private fun containsMaterialButton(root: View): Boolean {
        if (root is MaterialButton) return true
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                if (containsMaterialButton(root.getChildAt(index))) return true
            }
        }
        return false
    }

    @Test fun firstRunCreatesTheMaterialPdfPickerButton() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "Choose PDF"))
            assertTrue(containsMaterialButton(root))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun failedReadIsDistinctFromEmptyAndRetryRestoresAllSavedDates() {
        approvedTimetable()
        val db = TimetableDb(app)
        val original = requireNotNull(db.load())
        // Simulate an unreadable source table, then restore it without touching any rows.
        db.writableDatabase.execSQL("ALTER TABLE year_sources RENAME TO unavailable")
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "Could not read the saved timetable"))
            assertFalse(containsText(root, "No approved timetable"))
            assertFalse(containsText(root, "Choose PDF"))
            root.findViewById<View>(io.github.anaschillin.salah.R.id.app_toolbar_action).performClick()
            assertTrue(containsText(root, "Retry loading timetable"))
            assertFalse(containsText(root, "Choose PDF"))
            db.writableDatabase.execSQL("ALTER TABLE unavailable RENAME TO year_sources")
            requireNotNull(findButton(root, "Retry loading timetable")).performClick()
            assertTrue(containsText(root, "Add another year"))
            assertFalse(containsText(root, "Could not read the saved timetable"))
            assertEquals(original.sources, db.load()?.sources)
            assertEquals(original.rows, db.load()?.rows)
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    @Test fun savedTimetableLaunchesDashboardWithMaterialDateTabs() {
        approvedTimetable()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "Test Masjid"))
            assertTrue(containsText(root, "Yesterday"))
            assertTrue(containsText(root, "Tomorrow"))
            assertTrue(containsText(root, "NEXT SALAH"))
            assertTrue(containsText(root, "NEXT JAMAAT"))
            assertTrue(containsText(root, "PREVIOUS JAMAAT"))
            assertTrue(containsText(root, "Islamic midnight"))
            assertTrue(containsText(root, "Last third begins"))
            assertTrue(containsMaterialButton(root))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun nextJamaatCanBeShownIndependentlyAndOnlyOnToday() {
        approvedTimetable()
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit()
            .putBoolean("show_next_beginning", false)
            .putBoolean("show_previous_jamaat", false)
            .putBoolean("show_next_jamaat", true).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "NEXT JAMAAT"))
            assertFalse(containsText(root, "NEXT SALAH"))
            assertFalse(containsText(root, "PREVIOUS JAMAAT"))
            findButton(root, "Tomorrow")!!.performClick()
            assertFalse(containsText(root, "PRAYER SUMMARY"))
            findButton(root, "Today")!!.performClick()
            assertTrue(containsText(root, "NEXT JAMAAT"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun IslamicNightCanBeHiddenViaSavedPreference() {
        approvedTimetable()
        app.getSharedPreferences(OfflineDashboard.PREFS, 0)
            .edit().putBoolean("show_islamic_night", false).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            assertFalse(containsText(controller.get().window.decorView, "ISLAMIC NIGHT"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [35])
    fun savedTimetableLaunchesMaterialBrowser() {
        approvedTimetable()
        val controller = Robolectric.buildActivity(TimetableBrowserActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "PUBLISHED TIMETABLE"))
            assertTrue(containsMaterialButton(root))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [35])
    fun savedTimetableStartsOnModernAndroidWithMaterialTheme() {
        approvedTimetable()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "Test Masjid"))
            assertTrue(containsText(root, "Today"))
            assertTrue(containsMaterialButton(root))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [35])
    fun modernAndroidEmptyStateStartsMaterialControls() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            assertTrue(containsText(root, "Choose PDF"))
            assertTrue(containsMaterialButton(root))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun systemPaletteIsTheDefaultAndMatchesTheWidgetSystemTokens() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertEquals(SalahPalette.Theme.SYSTEM.key, SalahPalette.appearance(activity))
            assertEquals(activity.getColor(io.github.anaschillin.salah.R.color.widget_background_color), SalahPalette.background(activity))
            assertEquals(activity.getColor(io.github.anaschillin.salah.R.color.salah_surface_variant), SalahPalette.container(activity))
            assertEquals(activity.getColor(io.github.anaschillin.salah.R.color.widget_accent), SalahPalette.primary(activity))
            assertTrue(containsText(activity.window.decorView, "Choose PDF"))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun legacyMaterialYouPreferenceRemainsAnOptInAppearance() {
        app.getSharedPreferences(OfflineDashboard.PREFS, 0)
            .edit().putString(SalahPalette.APPEARANCE_KEY, "system").commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertEquals(SalahPalette.Theme.DYNAMIC.key, SalahPalette.appearance(activity))
            assertEquals(activity.getColor(io.github.anaschillin.salah.R.color.widget_background_color), SalahPalette.background(activity))
            assertTrue(containsMaterialButton(activity.window.decorView))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun allThemesInflateAndInheritingWidgetsUseTheSameTokens() {
        for (theme in SalahPalette.Theme.entries) {
            app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit()
                .putString(SalahPalette.APPEARANCE_KEY, theme.key).commit()
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                val activity = controller.get()
                val colors = io.github.anaschillin.salah.widget.WidgetColors.resolve(activity,
                    io.github.anaschillin.salah.widget.WidgetAppearance.Theme.INHERIT)
                assertEquals(theme.key, SalahPalette.appearance(activity))
                assertEquals(theme.title, colors.backgroundColor, SalahPalette.background(activity))
                assertEquals(theme.title, colors.ink, SalahPalette.onSurface(activity))
                assertEquals(theme.title, colors.accent, SalahPalette.primary(activity))
                assertEquals(theme.title, colors.highlightColor, SalahPalette.selectedSurface(activity))
                assertEquals(theme.title, colors.highlightInk, SalahPalette.selectedInk(activity))
                assertTrue(containsMaterialButton(activity.window.decorView))
                assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
                    SalahPalette.onPrimary(activity), SalahPalette.primary(activity)) >= 4.5)
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test fun legacyAndInvalidThemeKeysResolveSafely() {
        assertEquals(SalahPalette.Theme.EMERALD, SalahPalette.Theme.fromKey("classic"))
        assertEquals(SalahPalette.Theme.DYNAMIC, SalahPalette.Theme.fromKey("system"))
        assertEquals(SalahPalette.Theme.SYSTEM, SalahPalette.Theme.fromKey("invalid"))
        assertEquals(SalahPalette.Theme.SYSTEM, SalahPalette.Theme.fromKey(null))
    }
}
