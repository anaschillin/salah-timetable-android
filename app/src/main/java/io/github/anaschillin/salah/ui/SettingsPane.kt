package io.github.anaschillin.salah.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.PrayerTimeline
import io.github.anaschillin.salah.core.PublishedPdfLayouts
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.widget.WidgetConfigActivity
import io.github.anaschillin.salah.widget.WidgetUpdater

/** Existing local preferences, organised into durable, discoverable groups. */
internal class SettingsPane(
    private val activity: MainActivity,
    private val table: Timetable?,
    private val onAppearance: () -> Unit,
    private val onImport: () -> Unit,
    private val onErase: () -> Unit,
    private val onRetry: (() -> Unit)? = null
) {
    private val prefs = activity.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE)
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density + 0.5f).toInt()
    private val full = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val ink = SalahPalette.onSurface(activity)
    private val muted = SalahPalette.muted(activity)

    private fun label(text: String, size: Float, color: Int = ink, bold: Boolean = false) = TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private fun group(root: LinearLayout, title: String): LinearLayout {
        root.addView(label(title, 15f, SalahPalette.primary(activity), true),
            LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(18); bottomMargin = dp(8); marginStart = dp(4) })
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = MaterialShapeDrawable(
                ShapeAppearanceModel.builder().setAllCornerSizes(dp(18).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(SalahPalette.container(activity))
            }
            root.addView(this, LinearLayout.LayoutParams(full, wrap))
        }
    }
    private fun action(group: LinearLayout, text: String, click: () -> Unit) =
        SalahPalette.button(activity, text, false, click).also {
            group.addView(it, LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(4); bottomMargin = dp(4) })
        }
    private fun info(group: LinearLayout, content: String) {
        group.addView(label(content, 13f, muted), LinearLayout.LayoutParams(full, wrap).apply {
            topMargin = dp(6); bottomMargin = dp(6)
        })
    }
    private fun toggle(group: LinearLayout, label: String, key: String, default: Boolean = true) {
        group.addView(MaterialSwitch(activity).apply {
            text = label
            textSize = 15f
            setTextColor(ink)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(52)
            setPadding(0, dp(6), 0, dp(6))
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(key, checked).apply()
                if (key == "use_24h") WidgetUpdater.refresh(activity)
            }
        }, LinearLayout.LayoutParams(full, wrap))
    }

    fun view(): View = object : ScrollView(activity) {
        // Set responsive padding during measurement, before laying out the
        // child. Mutating the child's padding after layout can clip both sides
        // for a frame (and on some hosts until the next relayout).
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = View.MeasureSpec.getSize(widthMeasureSpec)
            val inset = maxOf(0, (available - dp(640)) / 2)
            if (paddingLeft != inset || paddingRight != inset) setPadding(inset, 0, inset, 0)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        isFillViewport = true
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        addView(root)
        val appearance = group(root, "Appearance")
        action(appearance, "Theme · ${SalahPalette.selectedTheme(activity).title}", onAppearance)
        info(appearance, "Widgets may inherit the app theme or use an independent theme.")
        activity.masjids?.let { state ->
            val masjids = group(root, "Masjids")
            info(masjids, "${state.active.name} · ${state.active.zone.id}")
            action(masjids, "Manage masjids", activity::openMasjids)
        }
        val display = group(root, "Today screen")
        val modes = DashboardLogic.Mode.entries
        fun mode() = runCatching {
            DashboardLogic.Mode.valueOf(prefs.getString("mode", "STANDARD") ?: "STANDARD")
        }.getOrDefault(DashboardLogic.Mode.STANDARD)
        val modeNames = listOf("Compact — optional daily table", "Standard — daily table", "Detailed — additional published information")
        lateinit var modeButton: com.google.android.material.button.MaterialButton
        modeButton = action(display, "Layout · ${mode().name.lowercase().replaceFirstChar { it.uppercase() }}") {
            var selection = modes.indexOf(mode())
            MaterialAlertDialogBuilder(activity).setTitle("Today layout")
                .setSingleChoiceItems(modeNames.toTypedArray(), selection) { _, which -> selection = which }
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply") { _, _ ->
                    prefs.edit().putString("mode", modes[selection].name).apply()
                    modeButton.text = "Layout · ${modes[selection].name.lowercase().replaceFirstChar { it.uppercase() }}"
                }.show()
        }
        toggle(display, "Show prayer-day timeline", "show_prayer_timeline")
        val focuses = PrayerTimeline.Focus.entries
        fun focus() = runCatching { PrayerTimeline.Focus.valueOf(prefs.getString("prayer_timeline_focus", "BOTH") ?: "BOTH") }
            .getOrDefault(PrayerTimeline.Focus.BOTH)
        fun focusName(value: PrayerTimeline.Focus) = when (value) {
            PrayerTimeline.Focus.BEGINNING -> "Beginning"
            PrayerTimeline.Focus.JAMAAT -> "Jamaat"
            PrayerTimeline.Focus.BOTH -> "Both"
        }
        lateinit var focusButton: com.google.android.material.button.MaterialButton
        focusButton = action(display, "Timeline focus · ${focusName(focus())}") {
            var selection = focuses.indexOf(focus())
            MaterialAlertDialogBuilder(activity).setTitle("Timeline focus")
                .setSingleChoiceItems(focuses.map(::focusName).toTypedArray(), selection) { _, which -> selection = which }
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply") { _, _ ->
                    prefs.edit().putString("prayer_timeline_focus", focuses[selection].name).apply()
                    focusButton.text = "Timeline focus · ${focusName(focuses[selection])}"
                }.show()
        }
        toggle(display, "Show next Salah", "show_next_beginning")
        toggle(display, "Show next Jamaat", "show_next_jamaat")
        toggle(display, "Show previous Jamaat", "show_previous_jamaat")
        toggle(display, "Show calculated Hijri date", "show_calculated_hijri")
        toggle(display, "Show Islamic night times", "show_islamic_night")
        val fasting = group(root, "Ramadan")
        val options = DashboardLogic.FastingMode.entries
        fun cardMode() = DashboardLogic.FastingMode.fromStored(prefs.getString(OfflineDashboard.FASTING_MODE, null))
        lateinit var fastingButton: com.google.android.material.button.MaterialButton
        fastingButton = action(fasting, "Fasting card · ${cardMode().title}") {
            MaterialAlertDialogBuilder(activity).setTitle("Fasting card on Today")
                .setSingleChoiceItems(options.map { it.title }.toTypedArray(), options.indexOf(cardMode())) { dialog, which ->
                    val choice = options[which]
                    prefs.edit().putString(OfflineDashboard.FASTING_MODE, choice.name).apply()
                    fastingButton.text = "Fasting card · ${choice.title}"
                    dialog.dismiss()
                }.setNegativeButton("Cancel", null).show()
        }
        info(fasting, "Automatic includes two days either side of calculated Ramadan. " +
            "Local moonsighting may differ. Always show works on any approved date.")
        val formats = group(root, "Time format")
        toggle(formats, "Use 24-hour clock", "use_24h")
        val widgets = group(root, "Home-screen widgets")
        action(widgets, "Manage widgets") { WidgetConfigActivity.showPicker(activity) }
        if (Build.VERSION.SDK_INT >= 31) {
            info(widgets, "Allow Alarms & reminders for live widget countdowns and timely prayer changes. " +
                "Without access, widgets show published times and highlights may update later. Widget alarms are silent.")
            action(widgets, "Alarms & reminders") {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + activity.packageName))
                try {
                    activity.startActivity(intent)
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(activity, "Open Alarms & reminders in Android settings.", Toast.LENGTH_LONG).show()
                } catch (_: SecurityException) {
                    Toast.makeText(activity, "Android blocked the settings screen.", Toast.LENGTH_LONG).show()
                }
            }
        }
        val source = group(root, "Approved timetable")
        if (onRetry != null) {
            info(source, "Could not read the saved timetable. Your data is unchanged.")
            action(source, "Retry loading timetable", onRetry)
        } else if (table == null) {
            info(source, "No approved timetable. Choose the current year’s PDF first. Then use Add another year.")
            action(source, "Choose PDF", onImport)
        } else {
            activity.masjids?.active?.let { info(source, "${it.name} · ${it.zone.id}") }
            info(source, "${table.start} – ${table.end} · ${table.rows.size} published dates")
            table.sources.forEach { (year, pdf) ->
                info(source, "$year · PDF layout · ${pdf.layout}")
                info(source, "SHA-256\n${pdf.sha256}")
            }
            PublishedPdfLayouts.sourceNotice(table)?.let { info(source, it) }
            action(source, "Add another year", activity::chooseAdditionalYear)
            action(source, "Import / replace PDF", onImport)
            info(source, "One silent notification seven days before the primary masjid’s last saved date, " +
                "around 9 am in its timezone. Primary masjid · ${activity.masjids?.primary?.name.orEmpty()}")
            action(source, "Expiry notification", activity::manageExpiryNotification)
            source.addView(View(activity).apply { setBackgroundColor(SalahPalette.outline(activity)) },
                LinearLayout.LayoutParams(full, dp(1)).apply { topMargin = dp(14); bottomMargin = dp(10) })
            if ((activity.masjids?.all?.size ?: 0) > 1) {
                action(source, "Manage or remove a masjid", activity::openMasjids)
            } else action(source, "Delete saved timetable", onErase).apply {
                backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError))
                setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnError))
                strokeWidth = 0
            }
        }
        val update = group(root, "App")
        val version = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
            .getOrNull() ?: "Unknown"
        info(update, "Installed version: $version")
        if (AppUpdates.available) action(update, "App updates") { AppUpdates.show(activity) }
        info(update, "Approved prayer times and settings stay on this device.")
    }
}
