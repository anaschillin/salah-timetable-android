package io.github.anaschillin.salah.widget

import android.content.Context
import io.github.anaschillin.salah.ui.SalahPalette
import io.github.anaschillin.salah.R

/** Preferences are independent for each allocated launcher widget. */
internal data class WidgetAppearance(
    val theme: Theme = Theme.INHERIT,
    val showMosque: Boolean = true,
    val showCountdown: Boolean = true,
    val dimPast: Boolean = true,
    val stripContent: StripContent = StripContent.JAMAAT,
    val hubModules: Int = 15,
    val typography: Typography = Typography.BALANCED,
    val hubDailyContent: StripContent = StripContent.BOTH,
    /** null follows Today. Positive IDs always refer to exactly one approved masjid. */
    val masjidId: Long? = null,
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
        INHERIT("Inherit app theme"),
        SYSTEM("Follow system"), LIGHT("Ivory — light"), DARK("Emerald — dark"),
        MIDNIGHT("Midnight — navy and gold"), AMOLED("AMOLED black"), DYNAMIC("Dynamic wallpaper colours")
    }

    enum class StripContent(val title: String) {
        JAMAAT("Jamaat only"), BEGINNING("Beginning only"), BOTH("Beginning and Jamaat")
    }

    companion object {
        private const val PREFS = "widget_appearance"
        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun read(context: Context, id: Int, kind: WidgetKind? = null): WidgetAppearance {
            val defaults = if (kind == WidgetKind.TIMELINE) WidgetAppearance(
                theme = Theme.MIDNIGHT, stripContent = StripContent.BOTH) else WidgetAppearance()
            if (id <= 0) return defaults
            val p = prefs(context)
            return runCatching {
                WidgetAppearance(
                    runCatching { Theme.valueOf(p.getString("${id}_theme", defaults.theme.name) ?: defaults.theme.name) }.getOrDefault(Theme.SYSTEM),
                    p.getBoolean("${id}_mosque", true),
                    p.getBoolean("${id}_countdown", true),
                    p.getBoolean("${id}_dim", true),
                    runCatching { StripContent.valueOf(p.getString("${id}_strip", defaults.stripContent.name) ?: defaults.stripContent.name) }.getOrDefault(defaults.stripContent),
                    p.getInt("${id}_hub", 15) and 15,
                    runCatching { Typography.valueOf(p.getString("${id}_typography", "BALANCED") ?: "BALANCED") }
                        .getOrDefault(Typography.BALANCED),
                    runCatching { StripContent.valueOf(p.getString("${id}_hub_daily", "BOTH") ?: "BOTH") }
                        .getOrDefault(StripContent.BOTH),
                    p.getLong("${id}_masjid_id", 0L).takeUnless { it == 0L })
            }.getOrDefault(defaults)
        }
        fun save(context: Context, id: Int, appearance: WidgetAppearance) {
            if (id <= 0) return
            prefs(context).edit().putString("${id}_theme", appearance.theme.name)
                .putBoolean("${id}_mosque", appearance.showMosque)
                .putBoolean("${id}_countdown", appearance.showCountdown)
                .putBoolean("${id}_dim", appearance.dimPast).putString("${id}_strip", appearance.stripContent.name).putInt("${id}_hub", appearance.hubModules and 15)
                .putString("${id}_typography", appearance.typography.name)
                .putString("${id}_hub_daily", appearance.hubDailyContent.name)
                .putLong("${id}_masjid_id", appearance.masjidId ?: 0L)
                // Retire the obsolete style choice without changing any other setting.
                .remove("${id}_timeline_style").apply()
        }
        fun remove(context: Context, ids: IntArray) {
            prefs(context).edit().apply {
                for (id in ids) for (key in listOf("theme", "mosque", "countdown", "dim", "strip", "hub", "typography", "hub_daily", "masjid_id", "timeline_style")) remove("${id}_$key")
            }.apply()
        }
        // Keep this ledger separate from appearance: clearing approved timetable
        // data resets settings but must not turn an existing placement into a new one.
        private const val HUB_LEDGER = "widget_dashboard_placements"
        private const val KNOWN_DASHBOARDS = "known"
        private val NEW_DASHBOARD_MODULES = HubModule.COUNTDOWN.bit or HubModule.DAILY.bit

        /** Bootstrap from a complete provider enumeration before assigning any
         * default. On first observation every current ID is conservatively legacy.
         * Only a positive ID first seen after that baseline gets the new preset,
         * and a previously saved setting always wins. */
        @Synchronized
        internal fun observeHubPlacements(context: Context, ids: IntArray) {
            val ledger = context.getSharedPreferences(HUB_LEDGER, Context.MODE_PRIVATE)
            val known = runCatching { ledger.getStringSet(KNOWN_DASHBOARDS, null)?.toSet() }.getOrNull()
            val current = ids.filter { it > 0 }.map { it.toString() }.toSet()
            if (known == null) {
                ledger.edit().putStringSet(KNOWN_DASHBOARDS, current).commit()
                return
            }
            val appearance = prefs(context)
            val recorded = known.toMutableSet()
            for (id in current - known) {
                val alreadySaved = appearance.all.keys.any { it.startsWith("${id}_") }
                // Persist the preset before classifying the ID as known; a process
                // interruption cannot discard a saved choice or mark an unsaved
                // new placement as successfully initialized.
                if (alreadySaved || appearance.edit().putInt("${id}_hub", NEW_DASHBOARD_MODULES).commit()) {
                    recorded.add(id)
                }
            }
            if (recorded != known) ledger.edit().putStringSet(KNOWN_DASHBOARDS, recorded).commit()
        }

        @Synchronized
        internal fun forgetHubPlacements(context: Context, ids: IntArray) {
            val ledger = context.getSharedPreferences(HUB_LEDGER, Context.MODE_PRIVATE)
            val known = runCatching { ledger.getStringSet(KNOWN_DASHBOARDS, null)?.toSet() }.getOrNull() ?: return
            ledger.edit().putStringSet(KNOWN_DASHBOARDS, known - ids.map { it.toString() }.toSet()).commit()
        }

        fun clear(context: Context) { prefs(context).edit().clear().apply() }
    }
}

/** Drawable and text roles are resolved from the same resource palette as app themes. */
internal data class WidgetColors(val background: Int, val highlightBackground: Int,
    val ink: Int, val muted: Int, val accent: Int, val past: Int, val highlightInk: Int,
    val backgroundColor: Int, val highlightColor: Int) {
    companion object {
        fun resolve(context: Context, theme: WidgetAppearance.Theme): WidgetColors {
            val chosen = when (theme) {
                WidgetAppearance.Theme.INHERIT -> SalahPalette.selectedTheme(context)
                WidgetAppearance.Theme.SYSTEM -> SalahPalette.Theme.SYSTEM
                WidgetAppearance.Theme.LIGHT -> SalahPalette.Theme.IVORY
                WidgetAppearance.Theme.DARK -> SalahPalette.Theme.EMERALD
                WidgetAppearance.Theme.MIDNIGHT -> SalahPalette.Theme.MIDNIGHT
                WidgetAppearance.Theme.AMOLED -> SalahPalette.Theme.AMOLED
                WidgetAppearance.Theme.DYNAMIC -> SalahPalette.Theme.DYNAMIC
            }
            fun palette(background: Int, highlight: Int, ink: Int, muted: Int, accent: Int,
                past: Int, highlightInk: Int, surface: Int, selected: Int) = WidgetColors(
                background, highlight, context.getColor(ink), context.getColor(muted),
                context.getColor(accent), context.getColor(past), context.getColor(highlightInk),
                context.getColor(surface), context.getColor(selected))
            return when (chosen) {
                SalahPalette.Theme.SYSTEM -> palette(R.drawable.widget_background, R.drawable.widget_row_highlight,
                    R.color.widget_ink, R.color.widget_muted, R.color.widget_accent, R.color.widget_past,
                    R.color.widget_highlight_ink, R.color.widget_background_color, R.color.widget_highlight)
                SalahPalette.Theme.IVORY -> palette(R.drawable.widget_background_light, R.drawable.widget_highlight_light,
                    R.color.palette_ivory_ink, R.color.palette_ivory_muted, R.color.palette_ivory_accent,
                    R.color.palette_ivory_past, R.color.palette_ivory_selected_ink, R.color.palette_ivory_background,
                    R.color.palette_ivory_selected)
                SalahPalette.Theme.EMERALD -> palette(R.drawable.widget_background_dark, R.drawable.widget_highlight_dark,
                    R.color.palette_emerald_ink, R.color.palette_emerald_muted, R.color.palette_emerald_accent,
                    R.color.palette_emerald_past, R.color.palette_emerald_selected_ink, R.color.palette_emerald_background,
                    R.color.palette_emerald_selected)
                SalahPalette.Theme.MIDNIGHT -> palette(R.drawable.widget_background_midnight, R.drawable.widget_highlight_midnight,
                    R.color.palette_midnight_ink, R.color.palette_midnight_muted, R.color.palette_midnight_accent,
                    R.color.palette_midnight_past, R.color.palette_midnight_selected_ink, R.color.palette_midnight_background,
                    R.color.palette_midnight_selected)
                SalahPalette.Theme.AMOLED -> palette(R.drawable.widget_background_black, R.drawable.widget_highlight_black,
                    R.color.palette_amoled_ink, R.color.palette_amoled_muted, R.color.palette_amoled_accent,
                    R.color.palette_amoled_past, R.color.palette_amoled_selected_ink, R.color.palette_amoled_background,
                    R.color.palette_amoled_selected)
                SalahPalette.Theme.DYNAMIC -> palette(R.drawable.widget_background_dynamic, R.drawable.widget_highlight_dynamic,
                    R.color.palette_dynamic_ink, R.color.palette_dynamic_muted, R.color.palette_dynamic_accent,
                    R.color.palette_dynamic_past, R.color.palette_dynamic_selected_ink, R.color.palette_dynamic_background,
                    R.color.palette_dynamic_selected)
            }
        }
    }
}
