package io.github.anaschillin.salah.ui

import android.os.Looper
import android.app.Activity
import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.appcompat.app.AlertDialog
import java.io.File
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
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

    private val digest = "a".repeat(64)
    private val next = "9.9.9-poc-preview"

    private fun fakeVerifiedReady(a: Activity, available: String = next) {
        // Synthetic state only: do not access Keystore, GitHub or a real installer.
        File(a.filesDir, "updates/ready/salah-timetable-android-preview.apk").apply {
            parentFile?.mkdirs()
            writeText("synthetic fixture; not an installable APK")
        }
        a.getSharedPreferences("preview_updates", 0).edit().putString("secret", "synthetic")
            .putString("readyVersion", available).putString("digest", digest)
            .putString("status", "Verified update ready to install")
            .putLong("last", System.currentTimeMillis()).commit()
    }

    private fun clearFixture(a: Activity) {
        a.getSharedPreferences("preview_updates", 0).edit().clear().commit()
        File(a.filesDir, "updates").deleteRecursively()
    }

    private fun assertInstallDialog(dialog: AlertDialog, current: String, available: String) {
        val message = requireNotNull(dialog.findViewById<TextView>(android.R.id.message)).text.toString()
        assertTrue(message.contains("Installed: $current"))
        assertTrue(message.contains("New version: $available"))
        assertTrue(message.contains("downloaded and verified"))
        assertEquals("Install update", dialog.getButton(DialogInterface.BUTTON_POSITIVE).text)
        assertEquals("Later", dialog.getButton(DialogInterface.BUTTON_NEGATIVE).text)
        assertEquals("Options", dialog.getButton(DialogInterface.BUTTON_NEUTRAL).text)
    }

    @Test fun onlyVerifiedNewerPresentPackageCanBeOffered() {
        fun offer(available: String? = next, hash: String? = digest, enabled: Boolean = true,
                  verified: Boolean = true, file: Boolean = true) =
            PreviewUpdater.readyOffer("0.2.65-poc-preview", available, hash, enabled, verified, file)
        assertEquals(next, offer()?.available)
        assertNull(offer("0.2.65-poc-preview"))
        assertNull(offer("0.2.64-poc-preview"))
        assertNull(offer("v9.9.9"))
        assertNull(offer(null))
        assertNull(offer(hash = "not a hash"))
        assertNull(offer(enabled = false))
        assertNull(offer(verified = false))
        assertNull(offer(file = false))
    }

    @Test fun manualCompletionDirectlyShowsVersionAndInstallInOneDialog() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        lateinit var finish: () -> Unit
        try {
            val progress = PreviewUpdater.showCheckProgress(a, { finish = it })
            fakeVerifiedReady(a)
            // An automatic check callback cannot stack a second prompt over progress.
            assertNull(PreviewUpdater.maybeOffer(a))
            finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(progress.isShowing)
            val prompt = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(prompt.isShowing)
            val current = a.packageManager.getPackageInfo(a.packageName, 0).versionName!!
            assertInstallDialog(prompt, current, next)
            assertNull(PreviewUpdater.maybeOffer(a))
            prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(prompt.isShowing)
            assertNull(PreviewUpdater.maybeOffer(a))
            assertTrue(PreviewUpdater.show(a))
            assertInstallDialog(ShadowDialog.getLatestDialog() as AlertDialog, current, next)
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun automaticReadyPromptIsOfferedOnceAndNextVersionStillAppears() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        try {
            fakeVerifiedReady(a)
            val prompt = requireNotNull(PreviewUpdater.maybeOffer(a))
            assertInstallDialog(prompt, a.packageManager.getPackageInfo(a.packageName, 0).versionName!!, next)
            assertNull(PreviewUpdater.maybeOffer(a))
            prompt.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(prompt.isShowing)
            assertNull(PreviewUpdater.maybeOffer(a))
            fakeVerifiedReady(a, "10.0.0-poc-preview")
            assertNotNull(PreviewUpdater.maybeOffer(a))
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun closedManualProgressDoesNotReopenEvenIfDownloadBecomesReady() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        lateinit var finish: () -> Unit
        try {
            val progress = PreviewUpdater.showCheckProgress(a, { finish = it })
            progress.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            fakeVerifiedReady(a)
            finish()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(progress.isShowing)
            assertNull(PreviewUpdater.maybeOffer(a))
            assertNull(a.getSharedPreferences("preview_updates", 0).getString("offeredVersion", null))
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun automaticPromptWaitsUntilActivityIsResumed() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        try {
            controller.pause().stop()
            fakeVerifiedReady(a)
            assertNull(PreviewUpdater.maybeOffer(a))
            controller.start().resume()
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(dialog.isShowing)
            assertInstallDialog(dialog, a.packageManager.getPackageInfo(a.packageName, 0).versionName!!, next)
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun noInstallPromptForFailedOrMissingDownload() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        try {
            fakeVerifiedReady(a)
            val p = a.getSharedPreferences("preview_updates", 0)
            p.edit().putString("status", "Update check failed.").commit()
            assertNull(PreviewUpdater.maybeOffer(a))
            p.edit().putString("status", "Verified update ready to install").commit()
            File(a.filesDir, "updates").deleteRecursively()
            assertNull(PreviewUpdater.maybeOffer(a))
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun installAndOptionsRequireExplicitClick() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        val offer = PreviewUpdater.UpdateOffer("0.2.65-poc-preview", next, digest)
        var installs = 0
        var options = 0
        try {
            val prompt = PreviewUpdater.showInstallOffer(a, offer, { installs++ }, { options++ })
            assertInstallDialog(prompt, offer.installed, offer.available)
            assertEquals(0, installs)
            assertEquals(0, options)
            prompt.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, installs)
            val second = PreviewUpdater.showInstallOffer(a, offer, { installs++ }, { options++ })
            second.getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, installs)
            assertEquals(1, options)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun permissionHandoffIsExplicitAndDenialDoesNotLaunchInstaller() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        val pm = shadowOf(a.packageManager)
        pm.setCanRequestPackageInstalls(false)
        try {
            fakeVerifiedReady(a)
            val dialog = requireNotNull(PreviewUpdater.maybeOffer(a))
            assertNull(shadowOf(a).nextStartedActivity)
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val setting = requireNotNull(shadowOf(a).nextStartedActivity)
            assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, setting.action)
            assertEquals("package:${a.packageName}", setting.data.toString())
            controller.pause().resume()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(shadowOf(a).nextStartedActivity)
        } finally { clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test fun permissionReturnCannotInstallDifferentDownload() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        val pm = shadowOf(a.packageManager)
        pm.setCanRequestPackageInstalls(false)
        try {
            fakeVerifiedReady(a)
            val dialog = requireNotNull(PreviewUpdater.maybeOffer(a))
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                requireNotNull(shadowOf(a).nextStartedActivity).action)
            controller.pause()
            fakeVerifiedReady(a, "10.0.0-poc-preview")
            pm.setCanRequestPackageInstalls(true)
            controller.resume()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(shadowOf(a).nextStartedActivity)
        } finally { pm.setCanRequestPackageInstalls(false); clearFixture(a); controller.pause().stop().destroy() }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renderSingleVersionOffer() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        try {
            val offer = PreviewUpdater.UpdateOffer("0.2.65-poc-preview", "0.2.66-poc-preview", digest)
            val dialog = PreviewUpdater.showInstallOffer(a, offer, {}, {})
            shadowOf(Looper.getMainLooper()).idle()
            assertInstallDialog(dialog, offer.installed, offer.available)
            val decor = dialog.window!!.decorView
            val w = (320 * a.resources.displayMetrics.density).toInt()
            val h = (720 * a.resources.displayMetrics.density).toInt()
            decor.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
            decor.layout(0, 0, w, decor.measuredHeight)
            val message = requireNotNull(dialog.findViewById<TextView>(android.R.id.message))
            val layout = requireNotNull(message.layout)
            assertTrue(layout.getLineEnd(layout.lineCount - 1) >= message.text.length)
            assertTrue((0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            val dir = File(System.getProperty("widgetPreviewDir", "build/widget-previews")).apply { mkdirs() }
            File(dir, "app-update-available.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun rejectsEqualOlderAndUnknownChannels() {
        val releases = JSONArray(listOf(release("preview-0.2.26-poc-preview-1-1", 1),
            release("preview-0.2.25-poc-preview-2-1", 2), release("v99.0.0", 3)).joinToString(",", "[", "]"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26-poc-preview"))
        assertNull(PreviewUpdater.candidate(releases, "0.2.26"))
    }
}
