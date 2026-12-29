package io.github.anaschillin.salah.ui

import android.app.Activity

/** Production builds remain offline; no updater or installer capability. */
object PreviewUpdater {
    fun onStart(activity: Activity) = Unit
    fun onResume(activity: Activity) = Unit
    fun show(activity: Activity): Boolean = false
}
