package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsets
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import io.github.anaschillin.salah.R

/** Shared theme selection; app and widgets resolve the same palette tokens. */
internal object SalahPalette {
    const val APPEARANCE_KEY = "appearance"
    private const val PREFS = OfflineDashboard.PREFS

    enum class Theme(val key: String, val title: String, val style: Int) {
        SYSTEM("follow_system", "System — device light/dark", R.style.Theme_SalahTimetable),
        EMERALD("emerald", "Emerald — charcoal and sage green", R.style.Theme_SalahTimetable_Emerald),
        IVORY("ivory", "Ivory — warm white and sage", R.style.Theme_SalahTimetable_Ivory),
        MIDNIGHT("midnight", "Midnight — navy and gold", R.style.Theme_SalahTimetable_Midnight),
        AMOLED("amoled", "AMOLED — pure black", R.style.Theme_SalahTimetable_Amoled),
        DYNAMIC("dynamic", "Dynamic — Android wallpaper colours", R.style.Theme_SalahTimetable_Dynamic);

        companion object {
            // Preserve the meaning of previously stored preferences without rewriting data.
            fun fromKey(key: String?): Theme = when (key) {
                "classic" -> EMERALD
                "system" -> DYNAMIC
                else -> entries.firstOrNull { it.key == key } ?: SYSTEM
            }
        }
    }

    fun selectedTheme(context: Context): Theme = Theme.fromKey(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(APPEARANCE_KEY, null))

    fun appearance(context: Context): String = selectedTheme(context).key

    fun configureAppearance(activity: Activity) {
        activity.setTheme(selectedTheme(activity).style)
    }

    private fun role(context: Context, attribute: Int, fallback: Int) =
        MaterialColors.getColor(context, attribute, fallback)

    fun background(context: Context): Int =
        role(context, android.R.attr.colorBackground, Color.WHITE)

    fun surface(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)

    fun container(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorSurfaceVariant, Color.LTGRAY)

    fun containerHigh(context: Context): Int =
        MaterialColors.layer(container(context), onSurface(context), 0.05f)

    fun onSurface(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)

    fun muted(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)

    fun primary(context: Context): Int =
        role(context, androidx.appcompat.R.attr.colorPrimary, Color.rgb(40, 98, 71))

    fun onPrimary(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)

    fun selectedSurface(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorPrimaryContainer, container(context))

    fun selectedInk(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorOnPrimaryContainer, onSurface(context))

    fun outline(context: Context): Int =
        role(context, com.google.android.material.R.attr.colorOutline, Color.GRAY)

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

    /** Apply the safe area once, including side navigation and landscape cutouts. */
    fun fitSystemInsets(root: View) {
        if (Build.VERSION.SDK_INT < 35) return
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            insets
        }
        root.requestApplyInsets()
    }

    /** Access decor first to avoid Android 15+ PhoneWindow startup crashes. */
    fun applySystemBars(activity: Activity) {
        val bg = background(activity)
        val window = activity.window
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = bg
            @Suppress("DEPRECATION")
            window.navigationBarColor = bg
        }

        val decor = window.decorView
        val isLight = ColorUtils.calculateLuminance(bg) > 0.5
        WindowCompat.getInsetsController(window, decor).apply {
            isAppearanceLightStatusBars = isLight
            isAppearanceLightNavigationBars = isLight
        }
    }
}
