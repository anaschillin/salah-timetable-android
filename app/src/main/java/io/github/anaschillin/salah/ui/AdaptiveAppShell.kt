package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import io.github.anaschillin.salah.R

/** Only working primary destinations. Settings and approval are subordinate screens. */
internal enum class AppDestination(val title: String) { TODAY("Today"), TIMETABLE("Timetable"), SETTINGS("Settings"), IMPORT("Import timetable") }

/**
 * Native adaptive navigation for the current window rather than the device type.
 * Navigation and toolbar are outside scrolling content. Resize repositions these
 * views, not the content pane, so an in-progress date selection remains intact.
 */
internal class AdaptiveAppShell(
    private val activity: Activity,
    private val onNavigate: (AppDestination) -> Unit,
    private val onSettings: () -> Unit,
    private val onBack: () -> Unit
) {
    private fun dp(n: Int) = (activity.resources.displayMetrics.density * n + 0.5f).toInt()
    private val full = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val root = LinearLayout(activity).apply {
        id = R.id.app_shell
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(SalahPalette.background(activity))
    }
    private val bar = LinearLayout(activity).apply {
        id = R.id.app_toolbar
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(4), dp(12), dp(4))
    }
    private val heading = TextView(activity).apply {
        textSize = 20f
        setTextColor(SalahPalette.onSurface(activity))
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    private val tool = MaterialButton(activity).apply {
        id = R.id.app_toolbar_action
        textSize = 14f
        isAllCaps = false
        minHeight = dp(48)
        minimumWidth = dp(48)
        insetTop = 0
        insetBottom = 0
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(SalahPalette.containerHigh(activity))
        setTextColor(SalahPalette.onSurface(activity))
        strokeWidth = dp(1)
        strokeColor = ColorStateList.valueOf(SalahPalette.outline(activity))
        elevation = 0f
    }
    private val lower = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val content = FrameLayout(activity).apply { id = R.id.app_content }
    private val navigation = LinearLayout(activity).apply {
        id = R.id.app_navigation
        setBackgroundColor(SalahPalette.surface(activity))
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private val buttons = linkedMapOf<AppDestination, MaterialButton>()
    private var selected = AppDestination.TODAY
    private var browsingAvailable = false
    private var rail = false

    init {
        bar.addView(heading, LinearLayout.LayoutParams(0, wrap, 1f))
        bar.addView(tool, LinearLayout.LayoutParams(wrap, wrap))
        root.addView(bar, LinearLayout.LayoutParams(full, wrap))
        root.addView(lower, LinearLayout.LayoutParams(full, 0, 1f))
        for ((destination, icon) in listOf(AppDestination.TODAY to R.drawable.ic_nav_today,
            AppDestination.TIMETABLE to R.drawable.ic_nav_timetable)) {
            val button = MaterialButton(activity).apply {
                id = if (destination == AppDestination.TODAY) R.id.nav_today else R.id.nav_timetable
                text = destination.title
                textSize = 14f
                isAllCaps = false
                minHeight = dp(56)
                minWidth = 0
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(16)
                strokeWidth = 0
                elevation = 0f
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_TOP
                iconSize = dp(22)
                iconPadding = dp(4)
                setIconResource(icon)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { if (destination != selected) onNavigate(destination) }
            }
            buttons[destination] = button
        }
        attachNavigation(activity.resources.configuration.screenWidthDp >= 600)
        root.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val wide = (r - l - root.paddingLeft - root.paddingRight) / activity.resources.displayMetrics.density >= 600f
            if (wide != rail) root.post {
                if (root.isAttachedToWindow) {
                    val currentWide = (root.width - root.paddingLeft - root.paddingRight) / activity.resources.displayMetrics.density >= 600f
                    if (currentWide != rail) attachNavigation(currentWide)
                }
            }
        }
        // targetSdk 35 is edge to edge on Android 15+. Keep content and actions
        // outside system bars/cutouts; on older versions decor already fits.
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom))
                insets
            }
            root.requestApplyInsets()
        }
    }

    private fun attachNavigation(wide: Boolean) {
        rail = wide
        lower.removeAllViews()
        navigation.removeAllViews()
        lower.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        navigation.orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        navigation.gravity = if (wide) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
        navigation.setPadding(dp(if (wide) 8 else 12), dp(8), dp(if (wide) 8 else 12), dp(8))
        for (button in buttons.values) {
            val p = if (wide) LinearLayout.LayoutParams(full, wrap).apply { bottomMargin = dp(8) }
                else LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = dp(4); marginEnd = dp(4) }
            navigation.addView(button, p)
        }
        if (wide) {
            lower.addView(navigation, LinearLayout.LayoutParams(dp(104), full))
            lower.addView(content, LinearLayout.LayoutParams(0, full, 1f))
        } else {
            lower.addView(content, LinearLayout.LayoutParams(full, 0, 1f))
            lower.addView(navigation, LinearLayout.LayoutParams(full, wrap))
        }
        updateSelection()
    }

    fun show(destination: AppDestination, pane: View, hasTimetable: Boolean) {
        selected = destination
        browsingAvailable = hasTimetable
        if (content.childCount != 1 || content.getChildAt(0) !== pane) {
            content.removeAllViews()
            (pane.parent as? ViewGroup)?.removeView(pane)
            content.addView(pane, FrameLayout.LayoutParams(full, full))
        }
        updateSelection()
    }

    private fun updateSelection() {
        heading.text = selected.title
        val subpage = selected == AppDestination.SETTINGS || selected == AppDestination.IMPORT
        tool.text = if (subpage) "Back" else "Settings"
        tool.contentDescription = if (subpage) "Go back" else "Open settings"
        tool.setOnClickListener { if (subpage) onBack() else onSettings() }
        navigation.visibility = if (subpage || !browsingAvailable) View.GONE else View.VISIBLE
        for ((destination, button) in buttons) {
            val active = destination == selected
            val ink = if (active) SalahPalette.selectedInk(activity) else SalahPalette.muted(activity)
            button.isSelected = active
            button.backgroundTintList = ColorStateList.valueOf(if (active) SalahPalette.selectedSurface(activity) else SalahPalette.surface(activity))
            button.setTextColor(ink)
            button.iconTint = ColorStateList.valueOf(ink)
            button.contentDescription = destination.title + if (active) ", selected" else ""
        }
    }
}
