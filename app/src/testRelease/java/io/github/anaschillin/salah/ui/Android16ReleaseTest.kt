package io.github.anaschillin.salah.ui

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.DisplayCutout
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.PdfTimetableParser
import io.github.anaschillin.salah.core.TextTableParser
import io.github.anaschillin.salah.pdf.PdfTextExtractor
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.widget.RamadanWidget
import io.github.anaschillin.salah.widget.WidgetAppearance
import io.github.anaschillin.salah.widget.WidgetKind
import io.github.anaschillin.salah.widget.WidgetUpdater
import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Android 16 tests against the offline source set. The emulator also exercises the optimized APK. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h1000dp-xhdpi")
class Android16ReleaseTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @Before @After fun reset() { app.deleteDatabase("salah_offline.db") }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun offlineSettingsAndReleaseIdentity() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertEquals(36, activity.applicationInfo.targetSdkVersion)
            assertEquals("salah.timetable.com", activity.packageName)
            assertEquals(0, activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
            assertFalse(AppUpdates.available)
            val root = activity.findViewById<ViewGroup>(R.id.app_shell)
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(texts(root).any { "Installed version" in it.text })
            assertFalse(texts(root).any { it.text == "App updates" })
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(texts(root).any { it.text == "Choose PDF" })
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun ramadanProviderDisplaysTheSavedSehriColumnAsSuhoor() {
        val receiver = app.packageManager.getReceiverInfo(ComponentName(app, RamadanWidget::class.java),
            PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        assertFalse(receiver.exported)
        assertEquals(R.xml.widget_ramadan_info, receiver.metaData.getInt("android.appwidget.provider"))
        val input = PdfTimetableParser.parse(listOf(
            "Date | Sehri Ends | Fajr Begins | Maghrib Begins | Iftar\n" +
                "2026-02-20 | 05:14 | 05:22 | 17:24 | 17:27"), "a".repeat(64))
        val db = TimetableDb(app)
        try { db.approve(input, "Sample Mosque", ZoneId.of("Europe/London")) } finally { db.close() }
        val snapshot = WidgetUpdater.loadSnapshot(app, Instant.parse("2026-02-20T08:00:00Z"), trackRefresh = false)
        val root = WidgetKind.RAMADAN.views(app, snapshot, 330, 150, WidgetAppearance()).apply(app, FrameLayout(app))
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_events).visibility)
        assertEquals("Suhoor", root.findViewById<TextView>(R.id.fasting_suhoor_label).text.toString())
        assertEquals("05:14", root.findViewById<TextView>(R.id.fasting_suhoor_time).text.toString())
        assertEquals("Iftar", root.findViewById<TextView>(R.id.fasting_iftar_label).text.toString())
        assertEquals("17:27", root.findViewById<TextView>(R.id.fasting_iftar_time).text.toString())
    }

    @Test fun systemBarsCutoutAndKeyboardUseTheLargestInsetOnEachEdge() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val shell = activity.findViewById<View>(R.id.app_shell)
            val config = ScrollView(activity).also { SalahPalette.fitSystemInsets(it) }
            val base = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 55, 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 45, 72))
                .setDisplayCutout(DisplayCutout(Insets.of(90, 0, 0, 0), Rect(0, 180, 90, 250), null, null, null))
                .build()
            val typing = WindowInsets.Builder(base).setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 600)).build()
            for (root in listOf(shell, config)) {
                repeat(2) { root.dispatchApplyWindowInsets(typing) }
                assertEquals(listOf(90, 55, 45, 600), listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom))
                root.dispatchApplyWindowInsets(base)
                assertEquals(72, root.paddingBottom)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun importReopenResizeAndBackThroughSettingsAndTimetable() {
        val bytes = File("../samples/synthetic-text-table-2026.pdf").readBytes()
        val input = PdfTimetableParser.parse(PdfTextExtractor.extract(app, bytes), TextTableParser.sha256(bytes))
        assertEquals(14, input.rows.size)
        assertEquals("05:40", input.rows.first().times.getValue(io.github.anaschillin.salah.core.PrayerField.FAJR_BEGIN).toString())
        val db = TimetableDb(app)
        try { db.approve(input, "Synthetic", ZoneId.of("Europe/London")) } finally { db.close() }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<ViewGroup>(R.id.app_shell)
            val nav = root.findViewById<LinearLayout>(R.id.app_navigation)
            fun resize(widthDp: Int) {
                val density = activity.resources.displayMetrics.density
                val width = (widthDp * density).toInt()
                val height = (880 * density).toInt()
                // Constrain the parent sizing pass too. The Android 16 decor view otherwise
                // remeasures its MATCH_PARENT child at tablet width while the looper drains.
                root.layoutParams = root.layoutParams.apply {
                    this.width = width
                    this.height = height
                }
                repeat(2) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, width, height)
                    shadowOf(Looper.getMainLooper()).idle()
                }
                assertEquals("Host width after layout", width, root.width)
            }
            resize(800)
            assertEquals(LinearLayout.VERTICAL, nav.orientation)
            root.findViewById<View>(R.id.nav_timetable).performClick()
            assertTrue(texts(root).any { "14 imported dates" in it.text })
            resize(390)
            assertEquals(LinearLayout.HORIZONTAL, nav.orientation)
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(texts(root).any { input.sourceHash in it.text })
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(root.findViewById<View>(R.id.nav_timetable).isSelected)
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(root.findViewById<View>(R.id.nav_today).isSelected)
            assertFalse(activity.isFinishing)
            assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        } finally { controller.pause().stop().destroy() }
    }
}
