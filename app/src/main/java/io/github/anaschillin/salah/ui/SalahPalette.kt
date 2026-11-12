package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.view.View
import com.google.android.material.color.MaterialColors
import com.google.android.material.button.MaterialButton

/**
 * One semantic Material 3 palette for the dashboard and timetable browser.
 * Resolving roles from the Activity's theme respects light/dark and Android 12+
 * dynamic colours; no design colour is hard-coded in the view implementations.
 */
internal object SalahPalette {
    private fun role(context: Context, attribute: Int, fallback: Int) =
        MaterialColors.getColor(context, attribute, fallback)

    fun background(context: Context) =
        role(context, android.R.attr.colorBackground, Color.WHITE)
    fun surface(context: Context) =
        role(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
    fun container(context: Context) =
        role(context, com.google.android.material.R.attr.colorSurfaceVariant, Color.LTGRAY)
    fun containerHigh(context: Context) =
        MaterialColors.layer(container(context), onSurface(context), 0.05f)
    fun onSurface(context: Context) =
        role(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
    fun muted(context: Context) =
        role(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)
    fun primary(context: Context) =
        role(context, com.google.android.material.R.attr.colorPrimary, Color.rgb(22, 107, 85))
    fun onPrimary(context: Context) =
        role(context, com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)
    fun outline(context: Context) =
        role(context, com.google.android.material.R.attr.colorOutline, Color.GRAY)

    fun button(context: Context, title: String, prominent: Boolean, onClick: () -> Unit): MaterialButton =
        MaterialButton(context).apply {
            text = title
            isAllCaps = false
            textSize = 14f
            minHeight = (48 * resources.displayMetrics.density + 0.5f).toInt()
            cornerRadius = (16 * resources.displayMetrics.density + 0.5f).toInt()
            if (prominent) {
                backgroundTintList = ColorStateList.valueOf(primary(context))
                setTextColor(onPrimary(context))
                strokeWidth = 0
            } else {
                backgroundTintList = ColorStateList.valueOf(containerHigh(context))
                setTextColor(onSurface(context))
                strokeColor = ColorStateList.valueOf(outline(context))
                strokeWidth = (resources.displayMetrics.density + 0.5f).toInt()
            }
            setOnClickListener { onClick() }
        }

    fun applySystemBars(activity: Activity) {
        val bg = background(activity)
        activity.window.statusBarColor = bg
        activity.window.navigationBarColor = bg
        val isLight = androidx.core.graphics.ColorUtils.calculateLuminance(bg) > 0.5
        if (Build.VERSION.SDK_INT >= 30) {
            activity.window.insetsController?.let { controller ->
                val statusFlag = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                val navFlag = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                controller.setSystemBarsAppearance(
                    if (isLight) statusFlag or navFlag else 0,
                    statusFlag or navFlag
                )
            }
        } else {
            @Suppress("DEPRECATION")
            activity.window.decorView.systemUiVisibility =
                (if (isLight) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        }
    }
}
