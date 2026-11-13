package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import io.github.anaschillin.salah.R

/**
 * Material 3 components with two appearances:
 * - Classic restores the original dark Salah dashboard (default).
 * - System follows DayNight and Android 12+ Material You wallpaper colours.
 * Both use the same application logic and app-private settings.
 */
internal object SalahPalette {
    const val APPEARANCE_KEY = "appearance"
    const val CLASSIC = "classic"
    const val SYSTEM = "system"
    private const val PREFS = OfflineDashboard.PREFS

    fun appearance(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(APPEARANCE_KEY, CLASSIC)
            .let { if (it == SYSTEM) SYSTEM else CLASSIC }

    private fun classic(context: Context) = appearance(context) == CLASSIC

    /** Call before Activity.super.onCreate, so the AppCompat view theme is stable. */
    fun configureAppearance(activity: Activity) {
        if (classic(activity)) {
            activity.setTheme(R.style.Theme_SalahTimetable_Classic)
        } else {
            activity.setTheme(R.style.Theme_SalahTimetable)
            DynamicColors.applyToActivityIfAvailable(activity)
        }
    }

    private fun role(context: Context, attribute: Int, fallback: Int) =
        MaterialColors.getColor(context, attribute, fallback)

    fun background(context: Context): Int =
        if (classic(context)) Color.rgb(12, 26, 33)
        else role(context, android.R.attr.colorBackground, Color.WHITE)

    fun surface(context: Context): Int =
        if (classic(context)) Color.rgb(23, 43, 50)
        else role(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)

    fun container(context: Context): Int =
        if (classic(context)) Color.rgb(23, 43, 50)
        else role(context, com.google.android.material.R.attr.colorSurfaceVariant, Color.LTGRAY)

    fun containerHigh(context: Context): Int =
        if (classic(context)) Color.rgb(30, 53, 60)
        else MaterialColors.layer(container(context), onSurface(context), 0.05f)

    fun onSurface(context: Context): Int =
        if (classic(context)) Color.rgb(236, 246, 241)
        else role(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)

    fun muted(context: Context): Int =
        if (classic(context)) Color.rgb(169, 193, 187)
        else role(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)

    fun primary(context: Context): Int =
        if (classic(context)) Color.rgb(115, 208, 173)
        else role(context, androidx.appcompat.R.attr.colorPrimary, Color.rgb(22, 107, 85))

    fun onPrimary(context: Context): Int =
        if (classic(context)) Color.rgb(8, 28, 27)
        else role(context, com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)

    fun outline(context: Context): Int =
        if (classic(context)) Color.rgb(58, 91, 93)
        else role(context, com.google.android.material.R.attr.colorOutline, Color.GRAY)

    fun button(context: Context, title: String, prominent: Boolean, onClick: () -> Unit): MaterialButton =
        MaterialButton(context).apply {
            text = title
            isAllCaps = false
            textSize = 14f
            minHeight = (48 * resources.displayMetrics.density + 0.5f).toInt()
            cornerRadius = (13 * resources.displayMetrics.density + 0.5f).toInt()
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

    /** Access decor first to avoid Android 15+ PhoneWindow startup crashes. */
    fun applySystemBars(activity: Activity) {
        val bg = background(activity)
        val window = activity.window
        @Suppress("DEPRECATION")
        window.statusBarColor = bg
        @Suppress("DEPRECATION")
        window.navigationBarColor = bg

        val decor = window.decorView
        val isLight = ColorUtils.calculateLuminance(bg) > 0.5
        WindowCompat.getInsetsController(window, decor).apply {
            isAppearanceLightStatusBars = isLight
            isAppearanceLightNavigationBars = isLight
        }
    }
}
