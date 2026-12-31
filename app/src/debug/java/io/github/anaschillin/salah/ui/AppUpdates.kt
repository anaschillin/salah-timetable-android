package io.github.anaschillin.salah.ui

import android.app.Activity

internal object AppUpdates {
    const val available = true
    fun onStart(activity: Activity) = PreviewUpdater.onStart(activity)
    fun onResume(activity: Activity) = PreviewUpdater.onResume(activity)
    fun show(activity: Activity) = PreviewUpdater.show(activity)
}
