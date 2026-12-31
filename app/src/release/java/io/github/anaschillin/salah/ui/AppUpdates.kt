package io.github.anaschillin.salah.ui

import android.app.Activity

/** Release has neither a network updater nor an installer entry point. */
internal object AppUpdates {
    const val available = false
    fun onStart(activity: Activity) = Unit
    fun onResume(activity: Activity) = Unit
    fun show(activity: Activity) = Unit
}
