package io.github.anaschillin.salah.ui

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.textfield.TextInputEditText
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.*
import io.github.anaschillin.salah.store.TimetableDb
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ImportCoverageTest {
    private val zone = ZoneId.of("Europe/London")
    private val end = LocalDate.of(2026, 12, 31)
    private val times = mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 8),
        PrayerField.ISHA_JAMAAT to LocalTime.of(19, 0))
    private val table = Timetable(listOf(DayRow(end, times)), "a".repeat(64))
    private fun labels(view: View): List<TextView> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun todayOpensThePdfPickerAndLosesAllTimesAtMosqueMidnight() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            var now = Instant.parse("2026-12-23T23:59:59Z")
            val dashboard = OfflineDashboard(activity, table, "My Mosque", zone, nowProvider = { now })
            val root = dashboard.view()
            assertFalse(labels(root).any { "Timetable ends" in it.text })
            now = now.plusSeconds(1)
            dashboard.tick()
            assertFalse(labels(root).any { "Timetable ends" in it.text })
            assertFalse(labels(root).any { it.text.toString() == "Import PDF" })
            now = Instant.parse("2026-12-31T21:00:00Z")
            dashboard.tick()
            assertTrue(labels(root).any { "19:00" in it.text })
            now = Instant.parse("2027-01-01T00:00:00Z")
            dashboard.tick()
            val text = labels(root).joinToString(" ") { it.text.toString() }
            assertTrue(text, "Timetable ended. Import a new one." in text)
            assertFalse(text, Regex("[0-9]:[0-9]").containsMatchIn(text) || "elapsed" in text)
            labels(root).first { it.text.toString() == "Import PDF" }.performClick()
            val intent = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
            assertEquals("application/pdf", intent.type)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun futureOnlyOffersProtectedPickerAndTurnsLiveAtMosqueMidnight() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val db = TimetableDb(activity)
        try {
            val future = Timetable(listOf(DayRow(end.plusDays(1), times)), "b".repeat(64))
            db.approve(future, "My Mosque", zone)
            var now = Instant.parse("2026-12-31T23:59:59Z")
            val dashboard = OfflineDashboard(activity, future, "My Mosque", zone, nowProvider = { now })
            val view = dashboard.view()
            assertTrue(labels(view).any { it.text == "Timetable starts Fri 1 Jan 2027" })
            assertFalse(labels(view).any { "06:08" in it.text || "NEXT SALAH" in it.text })
            labels(view).single { it.text == "Add 2026 timetable" }.performClick()
            val picker = shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.intent.action)
            assertEquals("application/pdf", picker.intent.type)
            now = now.plusSeconds(1)
            dashboard.tick()
            assertFalse(labels(view).any { "Timetable starts" in it.text })
            assertTrue(labels(view).any { "06:08" in it.text })
            // The instance opened before approval must re-read the saved year in Settings.
            val root = activity.window.decorView
            root.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(labels(root).any { "2027 · PDF layout" in it.text })
            labels(root).single { it.text == "Add another year" }.performClick()
            assertEquals(picker.requestCode, shadowOf(activity).nextStartedActivityForResult.requestCode)
            labels(root).single { it.text == "Import / replace PDF" }.performClick()
            assertNotEquals(picker.requestCode, shadowOf(activity).nextStartedActivityForResult.requestCode)
        } finally {
            db.close()
            controller.pause().stop().destroy()
            activity.deleteDatabase("salah_offline.db")
        }
    }

    @Test fun addingAnExistingYearOrDifferentLayoutOffersOnlyCancellation() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val db = TimetableDb(activity)
        try {
            db.approve(table, "My Mosque", zone)
            val saved = db.saved()
            val other = Timetable(listOf(DayRow(end.plusDays(1), times)), "b".repeat(64), layout = "different")
            for ((candidate, reason) in listOf(table to "already saved", other to "different layout")) {
                activity.showReview(candidate, saved, addOnly = true)
                val screen = labels(activity.window.decorView)
                assertTrue(screen.any { reason in it.text })
                assertFalse(screen.any { it is TextInputEditText || it.text == "Approve and save locally" ||
                    "keep saved years" in it.text || "Remove all" in it.text })
                screen.single { it.text == "Cancel" }.performClick()
                assertEquals(saved, db.saved())
                assertEquals(table.rows, db.load()?.rows)
            }
        } finally {
            db.close()
            controller.pause().stop().destroy()
            activity.deleteDatabase("salah_offline.db")
        }
    }

    @Test fun useSavedMosqueReturnsToReviewWithoutDeletingAnything() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val db = TimetableDb(activity)
        try {
            db.approve(table, "My Mosque", zone)
            val future = Timetable(listOf(DayRow(end.plusDays(1), times)), "b".repeat(64))
            activity.showReview(future, db.saved())
            val root = activity.window.decorView
            val inputs = labels(root).filterIsInstance<TextInputEditText>()
            inputs.first().setText("My Mosque 2027")
            inputs.last().setText("Asia/Dubai")
            assertTrue(labels(root).any { "Mosque changed from My Mosque to My Mosque 2027" in it.text &&
                "Timezone changed from Europe/London to Asia/Dubai" in it.text && "Remove: 2026" in it.text })
            labels(root).single { it.text == "Approve and save locally" }.performClick()
            val dialog = requireNotNull(ShadowDialog.getLatestDialog())
            labels(dialog.window!!.decorView).single { it.text == "Use saved mosque" }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
            assertEquals(table.rows, db.load()?.rows)
            assertTrue(labels(root).any { "Keep: 2026" in it.text && "Remove: None" in it.text })
            labels(root).single { it.text == "Approve and save locally" }.performClick()
            assertEquals(table.rows + future.rows, db.load()?.rows)
        } finally {
            db.close()
            controller.pause().stop().destroy()
            activity.deleteDatabase("salah_offline.db")
        }
    }

    @Test fun explicitReplacementByFutureYearStillShowsApprovedSourceAfterRestart() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val db = TimetableDb(activity)
        try {
            db.approve(table, "My Mosque", zone)
            val future = Timetable(listOf(DayRow(end.plusDays(1), times)), "b".repeat(64), layout = "another-layout")
            activity.showReview(future, db.saved())
            val root = activity.window.decorView
            assertTrue(labels(root).any { "PDF layout changed from generic-text-table-v1 to another-layout" in it.text })
            labels(root).single { it.text == "Approve and save locally" }.performClick()
            val dialog = requireNotNull(ShadowDialog.getLatestDialog())
            val choices = labels(dialog.window!!.decorView)
            assertFalse(choices.any { it.text == "Use saved mosque" })
            choices.single { it.text == "Remove all and import" }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
            assertEquals(future.rows, db.load()?.rows)
            controller.recreate()
            val reopened = controller.get().window.decorView
            reopened.findViewById<View>(R.id.app_toolbar_action).performClick()
            assertTrue(labels(reopened).any { "2027 · PDF layout · another-layout" in it.text })
            assertFalse(labels(reopened).any { "No approved timetable" in it.text })
        } finally {
            db.close()
            controller.pause().stop().destroy()
            activity.deleteDatabase("salah_offline.db")
        }
    }

    @Test fun editingTheMosqueUpdatesTheReviewAndCancellingLeavesTheDatabaseUntouched() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val db = TimetableDb(activity)
        try {
            db.approve(table, "My Mosque", zone)
            val saved = db.saved()
            activity.showReview(Timetable(listOf(DayRow(end.plusDays(1), times)), "b".repeat(64)), saved)
            val root = activity.window.decorView
            assertTrue(labels(root).any { "Add: 2027" in it.text && "Keep: 2026" in it.text })
            labels(root).filterIsInstance<TextInputEditText>().first().setText("Another mosque")
            assertTrue(labels(root).any { "All saved dates will be removed." in it.text && "Remove: 2026" in it.text })
            labels(root).first { it.text.toString() == "Approve and save locally" }.performClick()
            val dialog = requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(dialog.isShowing)
            assertTrue(labels(dialog.window!!.decorView).any { it.text.toString() == "Remove all and import" })
            dialog.cancel()
            labels(root).first { it.text.toString() == "Reject this import" }.performClick()
            assertEquals(saved, db.saved())
            assertEquals(table.rows, db.load()?.rows)
        } finally {
            db.close()
            controller.pause().stop().destroy()
            activity.deleteDatabase("salah_offline.db")
        }
    }
}
