package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import com.google.android.material.color.MaterialColors
import androidx.core.view.WindowCompat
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
        role(context, androidx.appcompat.R.attr.colorPrimary, Color.rgb(22, 107, 85))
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

    /**
     * Resolve the decor view first. On Android 15+ PhoneWindow's insets controller
     * may dereference mDecor while it is still null in Activity.onCreate; asking
     * window.insetsController before the first setContentView crashes at launch.
     * WindowCompat also handles status/navigation icon contrast on older APIs.
     */
    fun applySystemBars(activity: Activity) {
        val bg = background(activity)
        val window = activity.window
        @Suppress("DEPRECATION")
        window.statusBarColor = bg
        @Suppress("DEPRECATION")
        window.navigationBarColor = bg

        val decor = window.decorView
        val isLight = androidx.core.graphics.ColorUtils.calculateLuminance(bg) > 0.5
        WindowCompat.getInsetsController(window, decor).apply {
            isAppearanceLightStatusBars = isLight
            isAppearanceLightNavigationBars = isLight
        }
    }
}
