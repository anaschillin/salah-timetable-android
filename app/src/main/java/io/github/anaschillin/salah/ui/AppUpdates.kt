package io.github.anaschillin.salah.ui

import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast

/**
 * Deliberately OFFLINE update guidance. No INTERNET permission, background
 * polling, GitHub token, APK download or REQUEST_INSTALL_PACKAGES capability.
 *
 * Github Actions artifacts for the private repository require the user's
 * own browser login and expire; package installation remains with Android.
 */
object AppUpdates {
    private const val PREVIEW_WORKFLOWS =
        "https://github.com/anaschillin/salah-timetable-android/actions/workflows/android.yml"

    fun show(activity: Activity) {
        val installed = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0)
        }.getOrNull()
        val installedName = installed?.versionName ?: "Unknown"
        @Suppress("DEPRECATION")
        val installedCode = if (Build.VERSION.SDK_INT >= 28) {
            installed?.longVersionCode ?: -1L
        } else {
            installed?.versionCode?.toLong() ?: -1L
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("App updates")
            .setMessage(
                "Installed: $installedName (build $installedCode)\n\n" +
                    "1. Open the Preview builds in your browser.\n" +
                    "2. Select the latest SUCCESSFUL Android build for the branch " +
                    "you want to test.\n" +
                    "3. Under Artifacts, download 'salah-timetable-preview-apk'. " +
                    "Extract the ZIP, then open the contained APK.\n\n" +
                    "Install over Salah Timetable Preview. Do NOT uninstall " +
                    "the existing Preview, or its saved timetable will be deleted.\n\n" +
                    "The Preview app does not access the internet, download updates " +
                    "or install packages itself. The private GitHub repository " +
                    "requires signing in through your browser. Artifacts expire."
            )
            .setNegativeButton("Close", null)
            .setPositiveButton("Open Preview builds") { _, _ ->
                try {
                    activity.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(PREVIEW_WORKFLOWS))
                            .addCategory(Intent.CATEGORY_BROWSABLE)
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(activity,
                        "No browser available. Open the repository Actions page manually.",
                        Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }
}
