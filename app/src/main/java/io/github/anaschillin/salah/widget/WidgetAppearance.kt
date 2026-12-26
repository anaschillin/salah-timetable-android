package io.github.anaschillin.salah.widget

import android.content.Context
import android.graphics.Color
import io.github.anaschillin.salah.R

/** Preferences are independent for each allocated launcher widget. */
internal data class WidgetAppearance(
    val theme: Theme = Theme.SYSTEM,
    val showMosque: Boolean = true,
    val showCountdown: Boolean = true,
    val dimPast: Boolean = true,
    val stripContent: StripContent = StripContent.JAMAAT,
    val hubModules: Int = 15,
    val typography: Typography = Typography.BALANCED,
    val hubDailyContent: StripContent = StripContent.BOTH,
) {
    enum class HubModule(val bit: Int, val title: String) {
        UPCOMING(1, "Next Salah and Jamaat"),
        COUNTDOWN(2, "Next Jamaat countdown"),
        STRIP(4, "Five-prayer filmstrip"),
        DAILY(8, "Daily timetable")
    }
    fun shows(module: HubModule): Boolean = hubModules and module.bit != 0
    fun withModule(module: HubModule, enabled: Boolean) =
        copy(hubModules = if (enabled) hubModules or module.bit else hubModules and module.bit.inv())

    /** Preference changes the display scale, never the measured host bounds. */
    enum class Typography(val title: String, val factor: Float) {
        COMPACT("Compact", 0.82f), BALANCED("Balanced", 1f),
        LARGE("Large", 1.18f), EXTRA_LARGE("Extra large", 1.35f)
    }

    enum class Theme(val title: String) {
        SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark"), AMOLED("AMOLED black")
    }

    enum class StripContent(val title: String) {
        JAMAAT("Jamaat only"), BEGINNING("Beginning only"), BOTH("Beginning and Jamaat")
    }

    companion object {
        private const val PREFS = "widget_appearance"
        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun read(context: Context, id: Int): WidgetAppearance {
            if (id <= 0) return WidgetAppearance()
            val p = prefs(context)
            return runCatching {
                WidgetAppearance(
                    runCatching { Theme.valueOf(p.getString("${id}_theme", "SYSTEM") ?: "SYSTEM") }.getOrDefault(Theme.SYSTEM),
                    p.getBoolean("${id}_mosque", true),
                    p.getBoolean("${id}_countdown", true),
                    p.getBoolean("${id}_dim", true),
                    runCatching { StripContent.valueOf(p.getString("${id}_strip", "JAMAAT") ?: "JAMAAT") }.getOrDefault(StripContent.JAMAAT),
                    p.getInt("${id}_hub", 15) and 15,
                    runCatching { Typography.valueOf(p.getString("${id}_typography", "BALANCED") ?: "BALANCED") }
                        .getOrDefault(Typography.BALANCED),
                    runCatching { StripContent.valueOf(p.getString("${id}_hub_daily", "BOTH") ?: "BOTH") }
                        .getOrDefault(StripContent.BOTH))
            }.getOrDefault(WidgetAppearance())
        }
        fun save(context: Context, id: Int, appearance: WidgetAppearance) {
            if (id <= 0) return
            prefs(context).edit().putString("${id}_theme", appearance.theme.name)
                .putBoolean("${id}_mosque", appearance.showMosque)
                .putBoolean("${id}_countdown", appearance.showCountdown)
                .putBoolean("${id}_dim", appearance.dimPast).putString("${id}_strip", appearance.stripContent.name).putInt("${id}_hub", appearance.hubModules and 15)
                .putString("${id}_typography", appearance.typography.name)
                .putString("${id}_hub_daily", appearance.hubDailyContent.name).apply()
        }
        fun remove(context: Context, ids: IntArray) {
            prefs(context).edit().apply {
                for (id in ids) for (key in listOf("theme", "mosque", "countdown", "dim", "strip", "hub", "typography", "hub_daily")) remove("${id}_$key")
            }.apply()
        }
        fun clear(context: Context) { prefs(context).edit().clear().apply() }
    }
}

internal data class WidgetColors(val background: Int, val highlightBackground: Int,
    val ink: Int, val muted: Int, val accent: Int, val past: Int, val highlightInk: Int) {
    companion object {
        fun resolve(context: Context, theme: WidgetAppearance.Theme): WidgetColors {
            fun c(value: String) = Color.parseColor(value)
            return when (theme) {
                WidgetAppearance.Theme.SYSTEM -> WidgetColors(R.drawable.widget_background, R.drawable.widget_row_highlight,
                    context.getColor(R.color.widget_ink), context.getColor(R.color.widget_muted),
                    context.getColor(R.color.widget_accent), context.getColor(R.color.widget_past),
                    context.getColor(R.color.widget_highlight_ink))
                WidgetAppearance.Theme.LIGHT -> WidgetColors(R.drawable.widget_background_light, R.drawable.widget_highlight_light,
                    c("#14251F"), c("#456257"), c("#146747"), c("#526C65"), Color.WHITE)
                WidgetAppearance.Theme.DARK, WidgetAppearance.Theme.AMOLED -> WidgetColors(
                    if (theme == WidgetAppearance.Theme.AMOLED) R.drawable.widget_background_black else R.drawable.widget_background_dark,
                    R.drawable.widget_highlight_dark, c("#F2F7F6"), c("#BACDC7"), c("#73D0AD"), c("#9DB2B5"), c("#06231A"))
            }
        }
    }
}
