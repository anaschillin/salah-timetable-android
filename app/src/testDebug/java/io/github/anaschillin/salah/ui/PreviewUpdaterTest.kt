package io.github.anaschillin.salah.ui

import android.os.Looper
import android.view.View
import android.widget.TextView
import com.google.android.material.progressindicator.CircularProgressIndicator
import io.github.anaschillin.salah.R
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreviewUpdaterTest {
    private fun release(tag: String, id: Int, draft: Boolean = false, checksum: Boolean = true): String {
        val hash = if (checksum) """,{"name":"salah-timetable-android-preview.apk.sha256","state":"uploaded","id":${id + 1}}""" else ""
        return """{"tag_name":"$tag","prerelease":true,"draft":$draft,"assets":[{"name":"salah-timetable-android-preview.apk","state":"uploaded","id":$id}$hash]}"""
    }
    @Test fun selectsNewestNumericVersionAndRun() {
        val releases = listOf(release("preview-0.2.9-poc-preview-1-1", 1), release("preview-0.2.27-poc-preview-2-1", 2),
            release("preview-0.2.27-poc-preview-3-1", 3), release("preview-0.2.30-poc-preview-4-1", 4, draft = true),
            release("preview-0.2.31-poc-preview-5-1", 5, checksum = false))
        val chosen = PreviewUpdater.candidate(JSONArray(releases.joinToString(",", "[", "]")), "0.2.26-poc-preview")
        assertEquals(3L, chosen?.apk)
    }
    @Test fun manualObserversJoinOneCheckAndCompleteExactlyOnce() {
        val flight = PreviewUpdater.CheckFlight()
        val completed = mutableListOf<String>()
        assertFalse(flight.join { completed.add("unexpected") })
        flight.start { completed.add("initial") }
        assertTrue(flight.checking)
        assertTrue(flight.join { completed.add("manual") })
        assertTrue(flight.join { completed.add("reopened") })
        assertTrue(completed.isEmpty())
        flight.finish().forEach { it() }
        assertEquals(listOf("initial", "manual", "reopened"), completed)
        assertFalse(flight.checking)
        assertTrue(flight.finish().isEmpty())
        flight.start { completed.add("retry") }
        flight.finish().forEach { it() }
        assertEquals("retry", completed.last())
    }

    @Test fun progressDialogShowsIndeterminateSpinnerUntilActualCompletion() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        lateinit var finish: () -> Unit
        var restored = 0
        try {
            val dialog = PreviewUpdater.showCheckProgress(activity, { finish = it }, { restored++ })
            val spinner = requireNotNull(dialog.findViewById<CircularProgressIndicator>(R.id.preview_update_spinner))
            val message = requireNotNull(dialog.findViewById<TextView>(R.id.preview_update_progress_message))
            assertTrue(dialog.isShowing)
            assertTrue(spinner.isIndeterminate)
            assertEquals(View.VISIBLE, spinner.visibility)
            assertTrue(message.text.contains("downloaded and verified"))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("No timer-based dismissal", dialog.isShowing)
            finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
            assertEquals(1, restored)
            finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Do not reopen the menu twice", 1, restored)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun closingProgressDoesNotCancelOrReopenMenu() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        var restored = 0
        lateinit var finish: () -> Unit
        try {
            val dialog = PreviewUpdater.showCheckProgress(controller.get(), { finish = it }, { restored++ })
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(dialog.isShowing)
            finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, restored)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun destroyingActivityDismissesProgressWithoutReopeningIt() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        var restored = 0
        lateinit var finish: () -> Unit
        val dialog = PreviewUpdater.showCheckProgress(controller.get(), { finish = it }, { restored++ })
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        finish()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, restored)
    }

    @Test fun rejectsEqualOlderAndUnknownChannels() {
        val releases = JSONArray(listOf(release("preview-0.2.26-poc-preview-1-1", 1),
            release("preview-0.2.25-poc-preview-2-1", 2), release("v99.0.0", 3)).joinToString(",", "[", "]"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26-poc-preview"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26"))
    }
}
