package io.github.anaschillin.salah.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PdfTimetableParser
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.PublishedPdfLayoutsTest
import io.github.anaschillin.salah.store.SavedTimetable
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppShellVisualTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.of("Europe/London")
    @Before fun reset() {
        app.deleteDatabase("salah_offline.db")
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().clear()
            .putString(SalahPalette.APPEARANCE_KEY, "midnight").commit()
        app.getSharedPreferences(TimetableBrowserActivity.PREFS, 0).edit().clear().commit()
    }
    @After fun clean() { reset(); app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().clear().commit() }
    private fun fixture() {
        val date = LocalDate.now(zone)
        val times = mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(6, 9), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
            PrayerField.SUNRISE to LocalTime.of(8, 16), PrayerField.DHUHR_BEGIN to LocalTime.of(12, 11),
            PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0), PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45),
            PrayerField.ASR_BEGIN to LocalTime.of(14, 11), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 57), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 0),
            PrayerField.ISHA_BEGIN to LocalTime.of(18, 4), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15))
        val db = TimetableDb(app)
        try { db.approve(Timetable((-1L..30L).map { date.plusDays(it) }.filter { it.year == date.year }.map { DayRow(it, times) },
            "a".repeat(64)), "Sample Mosque", zone) } finally { db.close() }
    }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun measure(activity: MainActivity, widthDp: Int, heightDp: Int): ViewGroup {
        val root = activity.findViewById<ViewGroup>(R.id.app_shell)
        val density = activity.resources.displayMetrics.density
        val w = (widthDp * density).toInt(); val h = (heightDp * density).toInt()
        repeat(2) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            shadowOf(Looper.getMainLooper()).idle()
        }
        return root
    }
    private fun render(root: View, name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val folder = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
    private fun bounds(root: ViewGroup, view: View) = android.graphics.Rect(0, 0, view.width, view.height).also {
        root.offsetDescendantRectToMyCoords(view, it)
    }
    private fun assertNavigation(root: ViewGroup, rail: Boolean) {
        val nav = root.findViewById<LinearLayout>(R.id.app_navigation)
        val content = root.findViewById<View>(R.id.app_content)
        val bar = root.findViewById<View>(R.id.app_toolbar)
        assertEquals(View.VISIBLE, nav.visibility)
        assertEquals(if (rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL, nav.orientation)
        assertEquals(2, nav.childCount)
        assertTrue(bounds(root, bar).bottom <= bounds(root, content).top)
        if (rail) assertTrue(bounds(root, nav).right <= bounds(root, content).left)
        else assertTrue(bounds(root, content).bottom <= bounds(root, nav).top)
        for (id in listOf(R.id.nav_today, R.id.nav_timetable)) {
            val b = root.findViewById<MaterialButton>(id)
            assertTrue(b.width > 0 && b.height >= 48 * root.resources.displayMetrics.density)
            val layout = b.layout
            assertTrue("Complete navigation label: ${b.text}",
                layout.getLineEnd(layout.lineCount - 1) == b.text.length &&
                    (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
        }
    }

    private fun assertSettingsHorizontalFit(root: ViewGroup) {
        val scroll = descendants(root).filterIsInstance<ScrollView>().single()
        val content = scroll.getChildAt(0) as ViewGroup
        val b = bounds(root, content)
        val viewport = bounds(root, scroll)
        val left = maxOf(viewport.left + scroll.paddingLeft, b.left + content.paddingLeft)
        val right = minOf(viewport.right - scroll.paddingRight, b.right - content.paddingRight)
        assertTrue("Settings viewport must have usable width", right > left)
        for (view in descendants(content).filterIsInstance<TextView>()) {
            val actual = bounds(root, view)
            assertTrue("Settings field is clipped horizontally: ${view.text} at $actual outside $left..$right",
                actual.left >= left && actual.right <= right && actual.width() > 0)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h780dp-night-xxhdpi")
    fun phoneWithSystemBarsShowsTodayAndApprovedSource() {
        fixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            // 1080 × 2340, allowing 24dp above and 48dp below the app.
            val root = measure(activity, 360, 708)
            assertNavigation(root, false)
            val scroll = descendants(root).filterIsInstance<ScrollView>().single()
            val body = scroll.getChildAt(0) as LinearLayout
            val friday = LocalDate.of(2026, 12, 25)
            val db = TimetableDb(activity)
            val times = try { requireNotNull(db.load()).rows.first().times } finally { db.close() }
            val table = Timetable((-1L..1L).map { DayRow(friday.plusDays(it), times) }, "ab".repeat(32))
            val local = ZoneId.systemDefault()
            val now = friday.atTime(14, 55).atZone(local).toInstant()
            body.removeAllViews()
            body.addView(OfflineDashboard(activity, table, "My Mosque", local, nowProvider = { now }).view())
            measure(activity, 360, 708)
            render(root, "phone-friday-1080")
            val fields = descendants(body).filterIsInstance<TextView>()
            assertFalse(fields.any { it.text == local.id })
            val cells = fields.filter { it.contentDescription?.toString()?.matches(Regex(".* (Beginning|Jamaat), .*")) == true }
            assertEquals(10, cells.size)
            val bottom = bounds(root, scroll).bottom
            assertEquals(0, scroll.scrollY)
            for (cell in cells) {
                val row = bounds(root, cell.parent.parent as View)
                assertTrue("Every Friday row above navigation. ${cell.contentDescription} $row / $bottom", row.bottom <= bottom)
            }
            // A different mosque timezone requires a visible extra line, even in 12-hour mode.
            val remote = if (local.rules == zone.rules) ZoneId.of("Asia/Dubai") else zone
            app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().putBoolean("use_24h", false).commit()
            body.removeAllViews()
            body.addView(OfflineDashboard(activity, table, "My Mosque", remote,
                nowProvider = { friday.atTime(14, 55).atZone(remote).toInstant() }).view())
            measure(activity, 360, 708)
            render(root, "phone-friday-1080-12h-away")
            val away = descendants(body).filterIsInstance<TextView>()
            assertTrue(away.any { it.text == remote.id })
            val isha = away.single { it.contentDescription?.startsWith("Isha Jamaat,") == true }
            assertTrue(isha.text.endsWith("pm", ignoreCase = true))
            assertTrue("Isha visible when travelling", bounds(root, isha.parent.parent as View).bottom <= bottom)
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 708)
            assertSettingsHorizontalFit(root)
            val settings = descendants(root).filterIsInstance<ScrollView>().single()
            val source = descendants(settings).filterIsInstance<TextView>().single { it.text == "Approved timetable" }
            settings.scrollTo(0, source.top)
            render(root, "phone-approved-timetable")
            val labels = descendants(settings).filterIsInstance<TextView>()
            assertTrue(labels.any { "generic-text-table-v1" in it.text })
            assertTrue(labels.any { "a".repeat(64) in it.text })
            val remove = labels.filterIsInstance<MaterialButton>().single { it.text == "Delete saved timetable" }
            val replace = labels.single { it.text == "Import / replace PDF" }
            assertTrue(bounds(root, replace).bottom < bounds(root, remove).top)
            val tint = requireNotNull(remove.backgroundTintList).defaultColor
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(remove.currentTextColor, tint) >= 4.5)
            assertNotEquals((replace as MaterialButton).backgroundTintList?.defaultColor, tint)
            remove.performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertTrue(dialog.isShowing)
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val retained = TimetableDb(activity)
            try { assertNotNull(retained.load()) } finally { retained.close() }
        } finally { controller.pause().stop().destroy() }
    }

    // Synthetic extracted pages. Use different values so that checking each year detects an overwrite.
    private fun annual(year: Int): Timetable {
        val first = LocalDate.of(year, 1, 1)
        val fajr = if (year == 2026) "06:09" else "06:10"
        val pages = listOf(buildString {
            appendLine("Date | Fajr Begin | Fajr Jamaat | Sunrise | Dhuhr Begin | Asr Begin | Maghrib Begin | Isha Begin | Isha Jamaat")
            repeat(first.lengthOfYear()) { day ->
                appendLine("${first.plusDays(day.toLong())} | $fajr | 07:00 | 08:00 | 12:10 | 14:12 | 15:58 | 18:06 | 18:15")
            }
        })
        return PdfTimetableParser.parse(pages, (if (year == 2026) "a" else "b").repeat(64))
    }

    @Test fun annualWarningIsReadableBeforeApprovalAndRejectionIsReadOnly() {
        fixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val db = TimetableDb(app)
        try {
            val activity = controller.get()
            val home = db.saved()
            val annual = PdfTimetableParser.parse(PublishedPdfLayoutsTest().bMarchConflict(), "b".repeat(64))
            activity.showReview(annual, SavedTimetable(null, null, emptyMap()), addMasjid = true)
            val root = measure(activity, 360, 780)
            val labels = descendants(root).filterIsInstance<TextView>()
            val warning = labels.single { "28 March 2027" in it.text }
            assertTrue("12:40" in warning.text && "13:20" in warning.text && "left blank" in warning.text)
            assertTrue((0 until warning.lineCount).all { warning.layout.getEllipsisCount(it) == 0 })
            assertTrue(bounds(root, warning).bottom <= root.height)
            render(root, "annual-review-phone")
            labels.single { it.text == "Reject this import" }.performClick()
            assertEquals(home, db.saved())
            assertEquals(1, db.selection()?.all?.size)
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    @Test fun manageMasjidsKeepsPrimaryAndSwitchesTodayAndTimetable() {
        fixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val db = TimetableDb(app)
        try {
            val activity = controller.get()
            val root = measure(activity, 360, 780)
            fun labels() = descendants(root).filterIsInstance<TextView>()
            fun tap(label: String) {
                labels().single { it.text.toString() == label }.performClick()
                measure(activity, 360, 780)
            }
            val home = checkNotNull(db.approved())
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            tap("Manage masjids")
            tap("Add masjid")
            val picker = shadowOf(activity).nextStartedActivityForResult
            assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
            assertEquals("application/pdf", picker.intent.type)
            val away = "Sample Central Masjid"
            val sample = Timetable(listOf(DayRow(LocalDate.now(zone),
                mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 11)))), "b".repeat(64))
            activity.showReview(sample, SavedTimetable(null, null, emptyMap()),
                addMasjid = true)
            val inputs = labels().filterIsInstance<com.google.android.material.textfield.TextInputEditText>()
            assertTrue(inputs.first().text.isNullOrBlank())
            inputs.first().setText("sample mosque")
            tap("Approve and add masjid")
            assertEquals(1, db.selection()?.all?.size)
            inputs.first().setText(away)
            inputs.last().setText(zone.id)
            measure(activity, 360, 780)
            render(root, "masjid-approval")
            tap("Approve and add masjid")
            assertEquals(home.masjid, db.selection()?.primary)
            assertEquals(home.masjid, db.selection()?.active)
            assertEquals(2, db.selection()?.all?.size)
            assertTrue(labels().any { it.text == "Primary · In use" })
            assertSettingsHorizontalFit(root)
            render(root, "masjid-phone")
            measure(activity, 840, 800)
            assertSettingsHorizontalFit(root)
            render(root, "masjid-wide")
            tap("Use this masjid")
            assertEquals(away, db.mosqueName())
            assertEquals(sample.rows, db.load()?.rows)
            assertEquals(home.table.rows, db.approved(home.masjid.id)?.table?.rows)
            val header = labels().single { it.text.startsWith(away) }
            render(root, "masjid-today")
            (header.parent as View).performClick()
            measure(activity, 360, 780)
            assertTrue(labels().any { it.text == "Secondary · In use" })
            render(root, "masjid-away")
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            root.findViewById<View>(R.id.nav_timetable).performClick()
            measure(activity, 360, 780)
            assertTrue(labels().any { away in it.text })
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            tap("Manage masjids")
            tap("Return to primary")
            assertEquals(home.masjid, db.selection()?.active)
            assertEquals(home.table.rows, db.load()?.rows)
            val holiday = checkNotNull(db.selection()).all.single { it.name == away }
            activity.selectMasjid(holiday, lastDay = LocalDate.now(holiday.zone).plusDays(1))
            measure(activity, 360, 780)
            assertTrue(labels().any { it.text.startsWith("Holiday through ") })
            (labels().single { it.text.startsWith(away) }.parent as View).performClick()
            measure(activity, 360, 780)
            assertTrue(labels().any { it.text == "Change last day" })
            assertSettingsHorizontalFit(root)
            render(root, "masjid-holiday")
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    @Test fun approvalAddsNextYearAndKeepsThisYear() = checkTwoYears(2026, 2027)

    @Test fun approvalRestoresThisYearWithoutRemovingNextYear() = checkTwoYears(2027, 2026)

    @Test fun addYearKeepsTheCurrentYear() = checkTwoYears(2026, 2027, addOnly = true)

    @Test fun addYearRestoresTheCurrentYear() = checkTwoYears(2027, 2026, addOnly = true)

    private fun checkTwoYears(existing: Int, incoming: Int, addOnly: Boolean = false) {
        val first = annual(existing)
        val second = annual(incoming)
        val db = TimetableDb(app)
        db.approve(first, "Sample Mosque", zone)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            if (existing == 2027 && !addOnly) {
                val now = java.time.Instant.parse("2026-12-31T09:00:00Z")
                val view = OfflineDashboard(activity, first, "Sample Mosque", zone, nowProvider = { now }).view()
                val w = (328 * app.resources.displayMetrics.density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                view.layout(0, 0, w, view.measuredHeight)
                render(view, "year-future-only")
            }
            activity.showReview(second, db.saved(), addOnly = addOnly)
            val root = measure(activity, 360, 780)
            render(root, if (addOnly) "year-protected-$incoming" else "year-add-$incoming")
            val fields = descendants(root).filterIsInstance<TextView>()
            assertTrue(fields.any { "Add: $incoming" in it.text && "Keep: $existing" in it.text && "Remove: None" in it.text })
            if (addOnly) assertFalse(fields.any { it is android.widget.EditText })
            val action = if (addOnly) "Add $incoming and keep saved years" else "Approve and save locally"
            fields.single { it.text == action }.performClick()
            measure(activity, 360, 780)
            assertTrue(root.findViewById<View>(R.id.nav_today).isSelected)
            root.findViewById<View>(R.id.nav_timetable).performClick()
            measure(activity, 360, 780)
            assertTrue(descendants(root).filterIsInstance<TextView>().any {
                "2026, 2027" in it.text && "730 imported dates" in it.text
            })
            if (!addOnly) render(root, "year-timetable-$incoming")
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 780)
            val settings = descendants(root).filterIsInstance<TextView>()
            assertTrue(settings.any { "2026 · PDF layout" in it.text })
            assertTrue(settings.any { "2027 · PDF layout" in it.text })
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
        val reopened = TimetableDb(app)
        try {
            val data = requireNotNull(reopened.load())
            assertEquals(first.sources + second.sources, data.sources)
            assertEquals((first.rows + second.rows).sortedBy { it.date }, data.rows)
        } finally { reopened.close() }
    }

    @Test fun phoneKeepsNavFixedAndSettingsReturnToSelectedDay() {
        fixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = measure(activity, 360, 800)
            assertNavigation(root, false)
            render(root, "app-shell-today-phone")
            descendants(root).filterIsInstance<MaterialButton>().first { it.text == "Tomorrow" }.performClick()
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 800)
            assertEquals(View.GONE, root.findViewById<View>(R.id.app_navigation).visibility)
            assertSettingsHorizontalFit(root)
            render(root, "app-shell-settings-phone")
            descendants(root).filterIsInstance<MaterialSwitch>().first { it.text == "Use 24-hour clock" }.isChecked = false
            assertFalse(app.getSharedPreferences(OfflineDashboard.PREFS, 0).getBoolean("use_24h", true))
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 800)
            assertTrue(descendants(root).filterIsInstance<MaterialButton>().first { it.text == "Tomorrow" }.isSelected)
            root.findViewById<View>(R.id.nav_timetable).performClick()
            measure(activity, 360, 800)
            assertTrue(root.findViewById<View>(R.id.nav_timetable).isSelected)
            assertTrue(descendants(root).any { it is ListView })
            render(root, "app-shell-timetable-phone")
            root.findViewById<View>(R.id.nav_today).performClick()
            assertTrue(descendants(root).filterIsInstance<MaterialButton>().first { it.text == "Tomorrow" }.isSelected)
        } finally { controller.pause().stop().destroy() }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h1000dp-notnight-xhdpi")
    fun wideWindowUsesRailAndRetainsDestinationOnRecreation() {
        fixture()
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().putString(SalahPalette.APPEARANCE_KEY, "ivory").commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            var root = measure(controller.get(), 720, 1000)
            assertNavigation(root, true)
            render(root, "app-shell-today-tablet")
            root.findViewById<View>(R.id.nav_timetable).performClick()
            measure(controller.get(), 720, 1000)
            render(root, "app-shell-timetable-tablet")
            controller.recreate()
            root = measure(controller.get(), 720, 1000)
            assertTrue(root.findViewById<View>(R.id.nav_timetable).isSelected)
            assertTrue(descendants(root).any { it is ListView })
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            root = measure(controller.get(), 720, 1000)
            assertSettingsHorizontalFit(root)
            render(root, "app-shell-settings-tablet")
            controller.recreate()
            root = measure(controller.get(), 720, 1000)
            assertTrue(descendants(root).filterIsInstance<TextView>().any { it.text == "Home-screen widgets" })
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(root.findViewById<View>(R.id.nav_timetable).isSelected)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun emptyStateHasWorkingSettingsWithoutEmptyDestinations() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = measure(controller.get(), 360, 800)
            assertEquals(View.GONE, root.findViewById<View>(R.id.app_navigation).visibility)
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(descendants(root).filterIsInstance<TextView>().any { it.text == "Manage widgets" })
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(descendants(root).filterIsInstance<MaterialButton>().any { it.text == "Choose PDF" })
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun referenceSehriHeaderUsesSuhoorInReviewAndDailyView() {
        val data = PdfTimetableParser.parse(listOf(
            "Date | Sehri Ends | Fajr Begin | Sunrise | Dhuhr Begin | Asr Begin | Maghrib Begin | Isha Begin\n" +
                "2026-02-18 | 05:03 | 05:10 | 07:10 | 12:20 | 14:40 | 17:21 | 19:10"), "c".repeat(64))
        val db = TimetableDb(app)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.showReview(data, db.saved())
            val root = measure(activity, 360, 800)
            fun labels() = descendants(root).filterIsInstance<TextView>()
            assertTrue(labels().any { "Suhoor 05:03" in it.text })
            assertFalse(labels().any { "Sehri" in it.text })
            render(root, "suhoor-import-review")
            labels().single { it.text == "Approve and save locally" }.performClick()
            measure(activity, 360, 800)
            root.findViewById<View>(R.id.nav_timetable).performClick()
            measure(activity, 360, 800)
            assertTrue(labels().any { it.text == "↳ Suhoor" })
            assertFalse(labels().any { "Sehri" in it.text })
            render(root, "suhoor-daily")
        } finally {
            controller.pause().stop().destroy()
            db.close()
        }
    }

    private fun fastingFixture() {
        val first = LocalDate.of(2026, 2, 1)
        val days = (0L..58L).map { first.plusDays(it) }.filter { it != LocalDate.of(2026, 2, 21) }
        val db = TimetableDb(app)
        try {
            db.approve(Timetable(days.map { d ->
                val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 10),
                    PrayerField.FAJR_JAMAAT to LocalTime.of(6, 15), PrayerField.SUNRISE to LocalTime.of(7, 10),
                    PrayerField.DHUHR_BEGIN to LocalTime.of(12, 20), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 15),
                    PrayerField.JUMUAH_JAMAAT to LocalTime.of(12, 45),
                    PrayerField.ASR_BEGIN to LocalTime.of(14, 40), PrayerField.ASR_JAMAAT to LocalTime.of(15, 10),
                    PrayerField.MAGHRIB_BEGIN to LocalTime.of(17, 21), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(17, 28),
                    PrayerField.ISHA_BEGIN to LocalTime.of(19, 10), PrayerField.ISHA_JAMAAT to LocalTime.of(19, 45),
                    PrayerField.SEHRI_END to LocalTime.of(5, 3), PrayerField.IFTAR to LocalTime.of(17, 24))
                DayRow(d, when (d.dayOfMonth) {
                    19 -> times - PrayerField.IFTAR
                    20 -> times - PrayerField.SEHRI_END
                    else -> times
                })
            }, "d".repeat(64)), "Sample Mosque", zone)
        } finally { db.close() }
    }

    private fun checkMonth(width: Int, height: Int, name: String, use24: Boolean) {
        fastingFixture()
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().putBoolean("use_24h", use24).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.openFastingTimetable(LocalDate.of(2026, 2, 18), false)
            var root = measure(activity, width, height)
            fun button(text: String) = descendants(root).filterIsInstance<MaterialButton>()
                .single { it.isShown && it.text.toString() == text }
            fun rows() = descendants(root).filterIsInstance<ListView>().single { it.isShown }
            fun checkFit() {
                for (v in descendants(rows()).filterIsInstance<TextView>()) {
                    assertTrue("$name: positive cell width", v.width > 0)
                    val layout = requireNotNull(v.layout)
                    assertEquals(v.text.length, layout.getLineEnd(layout.lineCount - 1))
                    for (n in 0 until layout.lineCount) {
                        assertEquals(0, layout.getEllipsisCount(n))
                        assertTrue("$name: text fit ${v.text}", layout.getLineWidth(n) <= layout.width + 2f)
                    }
                }
            }
            assertTrue(button("Month").isSelected && button("Fasting").isSelected)
            assertEquals(28, rows().count)
            assertTrue("The shortcut should bring 18 February into view",
                17 in rows().firstVisiblePosition..rows().lastVisiblePosition)
            checkFit()
            render(root, "month-fasting-$name")
            button("Begins").performClick()
            root = measure(activity, width, height)
            checkFit()
            render(root, "month-begins-$name")
            button("Jamaat").performClick()
            root = measure(activity, width, height)
            val friday = rows().adapter.getView(5, null, rows())
            assertTrue(friday.contentDescription.toString().contains("Jumu'ah Jamaat, 12:45"))
            checkFit()
            render(root, "month-jamaat-$name")
            descendants(root).single { it.contentDescription == "Next month" }.performClick()
            root = measure(activity, width, height)
            assertEquals(31, rows().count)
            assertFalse(descendants(root).single { it.contentDescription == "Next month" }.isEnabled)
            button("Ramadan").performClick()
            root = measure(activity, width, height)
            assertTrue(rows().count in 29..30)
            val descriptions = (0 until rows().count).map { rows().adapter.getView(it, null, rows()).contentDescription.toString() }
            assertTrue(descriptions.any { "19 February" in it && "Iftar (Maghrib begins)" in it })
            assertTrue(descriptions.any { "20 February" in it && "Suhoor, not published" in it })
            assertTrue(descriptions.any { "21 February" in it && "no approved times" in it })
            assertTrue("calculated Ramadan day 1," in descriptions.first())
            assertTrue(descriptions.last().contains("March"))
            checkFit()
            render(root, "month-ramadan-$name")
            val first = rows().getChildAt(0)
            rows().performItemClick(first, 0, rows().adapter.getItemId(0))
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue(dialog.isShowing)
            val detail = descendants(dialog.window!!.decorView).filterIsInstance<TextView>()
            assertTrue(detail.any { "Iftar · " in it.text })
            assertTrue(detail.any { it.text == "↳ Suhoor" })
            dialog.dismiss()
            controller.recreate()
            root = measure(controller.get(), width, height)
            assertTrue(button("Ramadan").isSelected)
            button("Days").performClick()
            root = measure(controller.get(), width, height)
            assertTrue(rows().count > 0)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun fastingAndPrayerMonthsOnPhone() = checkMonth(360, 800, "phone", true)

    @Test
    @Config(sdk = [34], qualifiers = "w720dp-h1000dp-notnight-xhdpi")
    fun fastingAndPrayerMonthsOnTablet() {
        app.getSharedPreferences(OfflineDashboard.PREFS, 0).edit()
            .putString(SalahPalette.APPEARANCE_KEY, "ivory").commit()
        checkMonth(720, 1000, "tablet", false)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h740dp-night-xhdpi")
    fun narrowTwelveHourMonths() = checkMonth(320, 740, "narrow", false)

    @Test
    @Suppress("DEPRECATION")
    fun largeSystemTextReflowsMonthlyTimes() {
        val resources = app.resources
        val old = android.content.res.Configuration(resources.configuration)
        val large = android.content.res.Configuration(old).apply { fontScale = 1.5f }
        resources.updateConfiguration(large, resources.displayMetrics)
        try {
            checkMonth(360, 800, "large", false)
        } finally {
            resources.updateConfiguration(old, resources.displayMetrics)
        }
    }

    @Test fun emptyRamadanSurvivesRecreationAndReturnsToMonth() {
        val november = LocalDate.of(2026, 11, 8)
        val db = TimetableDb(app)
        try {
            val rows = annual(2026).rows.filter { it.date in november..november.plusDays(13) }
            db.approve(Timetable(rows, "d".repeat(64)), "Sample Mosque", zone)
        } finally { db.close() }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            controller.get().openFastingTimetable(november, false)
            var root = measure(controller.get(), 360, 800)
            fun button(text: String) = descendants(root).filterIsInstance<MaterialButton>()
                .single { it.isShown && it.text == text }
            fun checkEmpty() {
                assertTrue(button("Ramadan").isSelected)
                assertEquals(0, descendants(root).filterIsInstance<ListView>().single { it.isShown }.count)
                assertTrue(descendants(root).filterIsInstance<TextView>()
                    .any { it.isShown && it.text.startsWith("No approved dates in a calculated Ramadan") })
            }
            button("Ramadan").performClick()
            root = measure(controller.get(), 360, 800)
            checkEmpty()
            controller.recreate()
            root = measure(controller.get(), 360, 800)
            checkEmpty()
            button("Month").performClick()
            root = measure(controller.get(), 360, 800)
            assertTrue(button("Fasting").isSelected)
            assertEquals(30, descendants(root).filterIsInstance<ListView>().single { it.isShown }.count)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun automaticShortcutKeepsTheSelectedDateOnEitherSideOfRamadan() {
        fastingFixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val start = LocalDate.from(java.time.chrono.HijrahDate.of(1447, 9, 1))
            val end = LocalDate.from(java.time.chrono.HijrahDate.of(1447, 10, 1)).minusDays(1)
            for (date in listOf(start.minusDays(2), start.minusDays(1), start, end, end.plusDays(1), end.plusDays(2))) {
                activity.openFastingTimetable(date, true)
                val root = measure(activity, 360, 800)
                val page = if (date in start..end) "Ramadan" else "Month"
                assertTrue(descendants(root).filterIsInstance<MaterialButton>().any { it.text == page && it.isSelected })
                val list = descendants(root).filterIsInstance<ListView>().single { it.isShown }
                assertTrue("Shortcut must show $date in $page, visible rows ${list.firstVisiblePosition}..${list.lastVisiblePosition}",
                    (list.firstVisiblePosition..list.lastVisiblePosition).any { list.adapter.getItemId(it) == date.toEpochDay() })
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun settingShowsFastingCardOutsideRamadanAndLinksToSameMonth() {
        fixture()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = measure(activity, 360, 800)
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 800)
            val mode = descendants(root).filterIsInstance<MaterialButton>()
                .single { it.text == "Fasting card · Automatic" }
            val group = mode.parent as View
            descendants(root).filterIsInstance<ScrollView>().single().scrollTo(0, (group.top - 120).coerceAtLeast(0))
            render(root, "ramadan-settings")
            mode.performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            val choices = dialog.listView
            val row = choices.adapter.getView(1, null, choices)
            choices.performItemClick(row, 1, choices.adapter.getItemId(1))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Fasting card · Always show", mode.text.toString())
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            measure(activity, 360, 800)
            val action = descendants(root).filterIsInstance<MaterialButton>().single { it.text == "View fasting timetable" }
            action.performClick()
            measure(activity, 360, 800)
            val buttons = descendants(root).filterIsInstance<MaterialButton>()
            assertTrue(buttons.any { it.isSelected && it.text == "Fasting" })
            assertTrue(buttons.any { it.isSelected && it.text == "Month" })
            assertTrue(root.findViewById<View>(R.id.nav_timetable).isSelected)
            val date = LocalDate.now(zone)
            val month = date.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.UK))
            assertTrue(buttons.any { it.text.startsWith(month) })
        } finally { controller.pause().stop().destroy() }
    }
}
