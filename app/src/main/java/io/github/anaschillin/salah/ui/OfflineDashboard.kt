package io.github.anaschillin.salah.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.DashboardLogic.Highlight
import io.github.anaschillin.salah.core.DashboardLogic.LiveSummary
import io.github.anaschillin.salah.core.DashboardLogic.Mode
import io.github.anaschillin.salah.core.DashboardLogic.SummaryArrangement
import io.github.anaschillin.salah.core.IslamicNight
import io.github.anaschillin.salah.core.PrayerTimeline
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.widget.WidgetUpdater
import io.github.anaschillin.salah.widget.WidgetConfigActivity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.HijrahDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * HA-independent, native Android dashboard. No WebView, network permission,
 * image downloads or background services. Uses native Material 3 Views.
 */
class OfflineDashboard(
    private val activity: Activity,
    private val table: Timetable,
    private val mosqueName: String,
    private val zone: ZoneId,
    private val onImport: () -> Unit,
    private val onErase: () -> Unit,
    private val onBrowse: () -> Unit,
    private val nowProvider: () -> Instant = Instant::now,
) {
    private val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val panel = SalahPalette.container(activity)
    private val ink = SalahPalette.onSurface(activity)
    private val pale = SalahPalette.muted(activity)
    private val green = SalahPalette.primary(activity)
    private val stroke = SalahPalette.outline(activity)
    private var offset = 0
    private var lastToday: LocalDate = nowProvider().atZone(zone).toLocalDate()
    private var clock: TextView? = null
    // Cached at draw time. Compare current events every tick so an event crossing,
    // a manual clock change or a resumed activity cannot leave stale highlights.
    private var visibleSummary: LiveSummary? = null
    private var lastPlacement: SummaryArrangement? = null
    private val rails = mutableListOf<PrayerDayRail>()
    private var timelineClock: TextView? = null
    private val counters = mutableListOf<Triple<TextView, Highlight, Boolean>>()
    private val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
    }

    companion object {
        const val PREFS = "offline_dashboard_settings"
        private const val MODE = "mode"
        private const val SHOW_NEXT = "show_next_beginning"
        private const val SHOW_NEXT_JAMAAT = "show_next_jamaat"
        private const val SHOW_PREVIOUS = "show_previous_jamaat"
        private const val HIJRI = "show_calculated_hijri"
        private const val SHOW_NIGHT = "show_islamic_night"
        private const val USE_24H = "use_24h"
        private const val SHOW_TIMELINE = "show_prayer_timeline"
        private const val TIMELINE_FOCUS = "prayer_timeline_focus"
    }

    init {
        // React to the measured content width: resizing a split-screen window
        // should rearrange the summary, without losing the current day tab.
        root.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val actualWidthDp = ((right - left) / activity.resources.displayMetrics.density).toInt()
            if (actualWidthDp <= 0) return@addOnLayoutChangeListener
            val requested = DashboardLogic.summaryPlacement(
                actualWidthDp, activity.resources.configuration.fontScale, prefs.getBoolean(SHOW_NEXT, true),
                prefs.getBoolean(SHOW_PREVIOUS, true), prefs.getBoolean(SHOW_NEXT_JAMAAT, true)
            )
            if (lastPlacement != requested) root.post {
                if (root.isAttachedToWindow &&
                    lastPlacement != DashboardLogic.summaryPlacement(
                        measuredWidthDp(), activity.resources.configuration.fontScale,
                        prefs.getBoolean(SHOW_NEXT, true),
                        prefs.getBoolean(SHOW_PREVIOUS, true), prefs.getBoolean(SHOW_NEXT_JAMAAT, true)
                    )
                ) draw()
            }
        }
    }

    private fun currentMode(): Mode = runCatching {
        Mode.valueOf(prefs.getString(MODE, Mode.STANDARD.name) ?: Mode.STANDARD.name)
    }.getOrDefault(Mode.STANDARD)

    private fun measuredWidthDp(): Int {
        val width = root.width.takeIf { it > 0 } ?: (
            activity.resources.displayMetrics.widthPixels - dp(32))
        return (width / activity.resources.displayMetrics.density).toInt().coerceAtLeast(0)
    }

    fun view(): View = root.also { draw() }

    private fun currentSummary(now: Instant): LiveSummary = DashboardLogic.liveSummary(table, zone, now)

    private fun timelineFocus(): PrayerTimeline.Focus = runCatching {
        PrayerTimeline.Focus.valueOf(prefs.getString(TIMELINE_FOCUS, "BOTH") ?: "BOTH")
    }.getOrDefault(PrayerTimeline.Focus.BOTH)

    /** Called by MainActivity's existing lifecycle-bound clock ticker. */
    fun tick() {
        val now = nowProvider()
        if (now.atZone(zone).toLocalDate() != lastToday ||
            (offset == 0 && currentSummary(now) != visibleSummary)) {
            draw(now)
        } else {
            updateCounters(now)
        }
    }

    private fun updateCounters(now: Instant) {
        val local = now.atZone(zone).toLocalTime()
        clock?.text = DashboardLogic.displayTime(local, prefs.getBoolean(USE_24H, true))
        timelineClock?.text = "Now · ${DashboardLogic.displayTime(local, prefs.getBoolean(USE_24H, true))}"
        rails.forEach { it.update(now) }
        for ((label, highlight, elapsed) in counters) {
            val duration = DashboardLogic.duration(highlight.event.at.toInstant(), now, elapsed)
            label.text = if (elapsed) "$duration elapsed" else "in $duration"
            label.contentDescription = if (elapsed) "$duration since published Jamaat" else "$duration remaining"
        }
    }

    private fun dp(n: Int): Int = (activity.resources.displayMetrics.density * n + 0.5f).toInt()
    private fun fill() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun space(n: Int) = View(activity).apply { layoutParams = LinearLayout.LayoutParams(dp(1), dp(n)) }
    private fun text(value: String, size: Float, color: Int = ink, strong: Boolean = false): TextView =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
            includeFontPadding = true
        }

    private fun add(root: LinearLayout, child: View, top: Int = 0) {
        val previous = child.layoutParams
        val params = if (previous is LinearLayout.LayoutParams) LinearLayout.LayoutParams(previous) else fill()
        params.topMargin += dp(top)
        root.addView(child, params)
    }

    private fun section(name: String) = text(name, 13f, pale, true).apply { letterSpacing = 0.09f }

    private fun action(label: String, primary: Boolean = false, onClick: () -> Unit): Button =
        SalahPalette.button(activity, label, primary, onClick)

    private fun draw(now: Instant = nowProvider()) {
        root.removeAllViews()
        counters.clear()
        clock = null
        timelineClock = null
        rails.clear()
        val summary = currentSummary(now)
        visibleSummary = summary
        val today = now.atZone(zone).toLocalDate()
        lastToday = today
        val date = DashboardLogic.selectedDate(today, offset)
        val mode = currentMode()
        val placement = DashboardLogic.summaryPlacement(
            measuredWidthDp(), activity.resources.configuration.fontScale, prefs.getBoolean(SHOW_NEXT, true),
            prefs.getBoolean(SHOW_PREVIOUS, true), prefs.getBoolean(SHOW_NEXT_JAMAAT, true))
        lastPlacement = placement
        header()
        add(root, space(12))
        browserTabs()
        add(root, space(12))
        dateTabs()
        add(root, space(12))
        dateTitle(date)
        if (offset == 0 && placement != SummaryArrangement.HIDDEN) {
            add(root, space(12))
            highlights(placement, summary)
        }
        add(root, space(14))
        val day = DashboardLogic.rowForDate(table, date)
        if (day == null) {
            add(root, card().also {
                add(it, text("No approved times for this date", 18f, ink, true))
                add(it, text("The imported PDF does not contain this day. No times have been calculated or estimated.", 14f, pale), 8)
            })
        } else {
            val timeline = PrayerTimeline.forDay(day, zone, now, summary)
            if (prefs.getBoolean(SHOW_TIMELINE, true)) add(root, timelineCard(timeline, now))
            if (mode == Mode.COMPACT) {
                add(root, action(if (prefs.getBoolean("compact_expanded", false)) "Hide daily timetable" else "Show daily timetable") {
                    prefs.edit().putBoolean("compact_expanded", !prefs.getBoolean("compact_expanded", false)).apply()
                    draw()
                }, 12)
            }
            if (mode != Mode.COMPACT || prefs.getBoolean("compact_expanded", false) || offset != 0) {
                add(root, dailyTimetable(day, mode, timeline), if (prefs.getBoolean(SHOW_TIMELINE, true)) 12 else 0)
                if (prefs.getBoolean(SHOW_NIGHT, true)) {
                    add(root, nightCard(date), 12)
                }
            }
            if (mode == Mode.DETAILED) {
                add(root, space(12))
                add(root, details(day))
            }
        }
        add(root, space(18))
        add(root, action("Import / replace PDF", primary = true, onClick = onImport))
        add(root, action("App updates  •  version & downloads") { AppUpdates.show(activity) }, 10)
        add(root, action("Delete saved timetable", onClick = onErase), 10)
        add(root, space(18))
        add(root, text("Stored privately on this device • No internet permission", 12f, pale).apply {
            gravity = Gravity.CENTER
        })
        add(root, space(14))
        updateCounters(now)
    }

    private fun header() {
        val horizontal = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val name = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        name.addView(text(mosqueName, 22f, ink, true))
        name.addView(text(zone.id, 12f, pale))
        horizontal.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clock = text("", 16f, ink, true).apply { gravity = Gravity.END }
        val tools = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(clock)
            val options = text("Display options  ⚙", 12f, green, true).apply {
                minimumHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                setPadding(dp(8), 0, 0, 0)
                setOnClickListener { settingsDialog() }
                isClickable = true
                isFocusable = true
                contentDescription = "Open display settings"
            }
            addView(options)
        }
        horizontal.addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(horizontal)
    }

    /** Main app tabs remain separate from the Yesterday/Today/Tomorrow day switcher. */
    private fun browserTabs() {
        val bar = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(action("Dashboard", primary = true) { },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(7) })
        bar.addView(action("Timetable") { onBrowse() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)
    }

    /** Keep the original soft segmented day selector, backed by Material buttons. */
    private fun dateTabs() {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = MaterialShapeDrawable(
                ShapeAppearanceModel.builder().setAllCornerSizes(dp(14).toFloat()).build()
            ).apply {
                fillColor = ColorStateList.valueOf(panel)
                setStroke(dp(1).toFloat(), ColorStateList.valueOf(stroke))
            }
        }
        listOf(-1 to "Yesterday", 0 to "Today", 1 to "Tomorrow").forEach { (choice, label) ->
            val chosen = choice == offset
            val tab = MaterialButton(activity).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                setPadding(dp(2), 0, dp(2), 0)
                cornerRadius = dp(11)
                minHeight = dp(48)
                insetTop = 0
                insetBottom = 0
                elevation = 0f
                setTextColor(if (chosen) SalahPalette.selectedInk(activity) else pale)
                backgroundTintList = ColorStateList.valueOf(if (chosen) SalahPalette.selectedSurface(activity) else panel)
                strokeWidth = 0
                isSelected = chosen
                contentDescription = "Show $label prayer timetable"
                setOnClickListener { offset = choice; draw() }
            }
            bar.addView(tab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(bar)
    }

    private fun dateTitle(day: LocalDate) {
        add(root, text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.UK)), 19f, ink, true))
        if (prefs.getBoolean(HIJRI, true)) {
            val calculated = runCatching {
                HijrahDate.from(day).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK))
            }.getOrNull()
            if (calculated != null) add(root, text("Calculated Hijri: $calculated AH", 13f, pale), 4)
        }
        if (offset != 0) add(root, text("Viewing ${if (offset < 0) "yesterday" else "tomorrow"} • countdowns are shown for Today only", 12f, pale), 4)
    }

    private fun card(padding: Int = 18): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        background = MaterialShapeDrawable(
            ShapeAppearanceModel.builder().setAllCornerSizes(dp(18).toFloat()).build()
        ).apply {
            fillColor = ColorStateList.valueOf(panel)
            setStroke(dp(1).toFloat(), ColorStateList.valueOf(stroke))
        }
    }

    /** Places the actual upcoming time first, with a compact supporting countdown. */
    private fun highlights(placement: SummaryArrangement, summary: LiveSummary) {
        val shell = card(16)
        val upcoming = mutableListOf<View>()
        if (prefs.getBoolean(SHOW_NEXT, true))
            upcoming += eventPanel("NEXT SALAH", summary.nextBeginning, false)
        if (prefs.getBoolean(SHOW_NEXT_JAMAAT, true))
            upcoming += eventPanel("NEXT JAMAAT", summary.nextJamaat, false)
        if (placement == SummaryArrangement.PAIRED) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            upcoming.forEachIndexed { index, view ->
                row.addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) leftMargin = dp(12)
                })
            }
            shell.addView(row)
        } else {
            upcoming.forEachIndexed { index, view -> add(shell, view, if (index == 0) 0 else 12) }
        }
        if (prefs.getBoolean(SHOW_PREVIOUS, true)) {
            if (upcoming.isNotEmpty()) shell.addView(View(activity).apply { setBackgroundColor(stroke) },
                fill().apply { topMargin = dp(12); bottomMargin = dp(12); height = dp(1) })
            shell.addView(eventPanel("PREVIOUS JAMAAT", summary.previousJamaat, true))
        }
        root.addView(shell)
    }

    private fun eventPanel(label: String, data: Highlight?, elapsed: Boolean): View =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            add(this, section(label))
            if (data == null) {
                add(this, text("No published event available", 14f, pale), 6)
            } else {
                val eventDate = data.event.at.toLocalDate()
                val dateNote = when (eventDate) {
                    lastToday -> ""
                    lastToday.minusDays(1) -> " · Yesterday"
                    lastToday.plusDays(1) -> " · Tomorrow"
                    else -> " · $eventDate"
                }
                val shown = DashboardLogic.displayTime(data.event.at.toLocalTime(), prefs.getBoolean(USE_24H, true))
                if (elapsed) {
                    add(this, text("${data.name} · $shown$dateNote", 16f, ink, true), 4)
                } else {
                    add(this, text(data.name + dateNote, 16f, ink, true), 4)
                    add(this, text(shown, 30f, ink, true), 2)
                }
                val count = text("", 14f, if (elapsed) pale else green, true)
                add(this, count, 2)
                counters += Triple(count, data, elapsed)
                count.contentDescription = if (elapsed) "Time since last published Jamaat" else "Time remaining"
            }
        }

    private fun timelineCard(day: PrayerTimeline.Day, now: Instant): View = card(16).apply {
        val focus = timelineFocus()
        val use24 = prefs.getBoolean(USE_24H, true)
        val focusButton = action("${focus.label} ▾") {
            val choices = PrayerTimeline.Focus.entries
            MaterialAlertDialogBuilder(activity).setTitle("Timeline focus")
                .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), choices.indexOf(focus)) { dialog, which ->
                    prefs.edit().putString(TIMELINE_FOCUS, choices[which].name).apply()
                    dialog.dismiss()
                    draw()
                }.setNegativeButton("Cancel", null).show()
        }
        focusButton.contentDescription = "Timeline focus: ${focus.label}"
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text("Prayer day", 18f, ink, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(focusButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        add(this, header)
        if (day.live) {
            timelineClock = text("", 14f, green, true)
            add(this, timelineClock!!, 4)
        } else add(this, text("Published schedule · no live indicator", 13f, pale), 4)
        for (lane in day.lanes(focus)) {
            val next = lane.points.firstOrNull { it.state == PrayerTimeline.State.NEXT }
            val label = when {
                next != null -> "${lane.label} · Next ${next.name} ${DashboardLogic.displayTime(next.publishedTime, use24)}"
                day.live -> "${lane.label} · No further resolved time today"
                else -> lane.label
            }
            add(this, text(label, 14f, ink, true), 8)
            val rail = PrayerDayRail(activity, day, lane, use24, now)
            rails.add(rail)
            add(this, rail.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38))
            })
            // Published text is always available in the timetable or by accessibility.
            val invalid = lane.points.count { it.fraction == null }
            if (invalid > 0) add(this, text("$invalid unplotted · missing or unresolved source times", 12f, pale))
        }
        val endpoints = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text("Start of day", 12f, pale), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text("End of day", 12f, pale).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        add(this, endpoints, 2)
        if (day.live) add(this, text("▲ Now  ·  ◯ Next published time", 12f, pale), 4)
        // A proportional rail cannot guarantee separate dots for close events.
        // Keep the named values available rather than shifting the dots.
        if (day.lanes(focus).any { lane ->
                lane.points.mapNotNull { it.fraction }.sorted().zipWithNext().any { (a, b) ->
                    (b - a) * (measuredWidthDp() - 52).coerceAtLeast(1) < 14
                }
            }) add(this, text("Close times can share a marker; see the daily timetable.", 12f, pale), 4)
    }

    private fun dailyTimetable(day: io.github.anaschillin.salah.core.DayRow, mode: Mode, timeline: PrayerTimeline.Day): View {
        val box = card(16)
        add(box, section("DAILY PRAYER TIMES"))
        val columns = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(8))
            addView(text("Prayer", 12f, pale, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
            addView(text("Begins", 12f, pale, true).apply { gravity = Gravity.END; setPadding(0, 0, dp(4), 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text("Jamaat", 12f, pale, true).apply { gravity = Gravity.END; setPadding(0, 0, dp(4), 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(columns)
        val use24 = prefs.getBoolean(USE_24H, true)
        fun timeCell(value: LocalTime?, point: PrayerTimeline.Point): TextView {
            val next = point.state == PrayerTimeline.State.NEXT
            val past = point.state == PrayerTimeline.State.ELAPSED
            return text(DashboardLogic.displayTime(value, use24) + if (next) "\nNext" else "",
                16f, if (next) SalahPalette.selectedInk(activity) else if (past) pale else ink, true).apply {
                gravity = Gravity.END
                if (next) {
                    background = MaterialShapeDrawable(
                        ShapeAppearanceModel.builder().setAllCornerSizes(dp(10).toFloat()).build()
                    ).apply { fillColor = ColorStateList.valueOf(SalahPalette.selectedSurface(activity)) }
                    setPadding(dp(4), dp(3), dp(4), dp(3))
                } else setPadding(dp(4), dp(3), dp(4), dp(3))
            }
        }
        for ((index, line) in DashboardLogic.lines(day).withIndex()) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), 0, dp(11))
            }
            row.addView(text(line.name, 16f, ink, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
            row.addView(timeCell(line.beginning, timeline.beginning.points[index]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(timeCell(line.jamaat, timeline.jamaat.points[index]), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(View(activity).apply { setBackgroundColor(stroke) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            box.addView(row)
            if (line.name == "Fajr" &&
                DashboardLogic.sunrisePosition(mode) == DashboardLogic.SunrisePosition.FAJR_SUBROW) {
                // Sunrise belongs beneath Fajr, aligned to the published
                // Beginning column; it has no corresponding Jamaat value.
                val sunrise = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, 0, dp(9))
                }
                sunrise.addView(text("↳ Sunrise", 13f, pale),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
                sunrise.addView(text(DashboardLogic.displayTime(day.times[PrayerField.SUNRISE], use24), 14f, pale).apply {
                    gravity = Gravity.END
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                sunrise.addView(View(activity),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                box.addView(sunrise)
            }
            if (line.jamaatLabel == "Jumu'ah") {
                val sourceNote = if (day.times.containsKey(PrayerField.JUMUAH_JAMAAT))
                    "Friday • published Jumu'ah Jamaat"
                else "Friday • no separate Jumu'ah time; showing published midday Jamaat if available"
                add(box, text(sourceNote, 11f, pale))
            }
        }
        if (DashboardLogic.sunrisePosition(mode) == DashboardLogic.SunrisePosition.FOOTER) {
            add(box, space(8))
            val sunrise = day.times[PrayerField.SUNRISE]
            add(box, text("Sunrise  ${DashboardLogic.displayTime(sunrise, use24)}", 14f, pale))
        }
        return box
    }

    private fun nightCard(date: LocalDate): View = card(16).apply {
        val use24 = prefs.getBoolean(USE_24H, true)
        val period = IslamicNight.forEvening(table, date, zone)
        add(this, section("ISLAMIC NIGHT"))
        add(this, text("Night following the selected date", 13f, pale), 6)
        if (period == null) {
            add(this, text("Unavailable from the approved timetable", 16f, ink, true), 8)
            add(this, text("Requires valid published Maghrib beginning and the following day's Fajr beginning.", 13f, pale), 4)
        } else {
            val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
            val zoneFormat = DateTimeFormatter.ofPattern("z", Locale.UK)
            fun label(at: java.time.ZonedDateTime): String =
                "${at.format(dayFormat)} · ${DashboardLogic.displayTime(at.toLocalTime(), use24)} ${at.format(zoneFormat)}"

            add(this, text("Maghrib (sunset): ${label(period.sunset)}", 14f, pale), 8)
            add(this, text("Islamic midnight", 13f, pale), 8)
            add(this, text(label(period.midpoint), 20f, ink, true))
            add(this, text("Last third begins", 13f, pale), 8)
            add(this, text(label(period.lastThirdStarts), 20f, green, true))
            add(this, text("Fajr: ${label(period.fajr)}", 14f, pale), 8)
            add(this, text("Derived from the published beginnings; displayed to the minute. Not separate published times.", 12f, pale), 8)
        }
    }

    private fun details(day: io.github.anaschillin.salah.core.DayRow): View = card(16).apply {
        val use24 = prefs.getBoolean(USE_24H, true)
        add(this, section("ADDITIONAL PUBLISHED INFORMATION"))
        add(this, text("Sehri ends: ${DashboardLogic.displayTime(day.times[PrayerField.SEHRI_END], use24)}", 15f), 10)
        add(this, text("Maghrib begins at sunset; Maghrib (Iftaar) Jamaat is a separate published column.", 13f, pale), 8)
        add(this, text("PDF: ${table.layout}  •  ${table.rows.size} dates", 12f, pale), 12)
        add(this, text("SHA-256: ${table.sourceHash.take(16)}…", 11f, pale), 4)
        add(this, text("Timezone: ${zone.id}  •  Hijri date is calculated and may differ from moonsighting.", 11f, pale), 6)
    }

    private fun settingsDialog() {
        val scroll = ScrollView(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(8))
        }
        scroll.addView(box)
        val choice = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        val current = runCatching { Mode.valueOf(prefs.getString(MODE, Mode.STANDARD.name) ?: Mode.STANDARD.name) }
            .getOrDefault(Mode.STANDARD)
        val ids = mutableMapOf<Mode, Int>()
        Mode.entries.forEach { mode ->
            val id = View.generateViewId()
            ids[mode] = id
            val description = when (mode) {
                Mode.COMPACT -> "Compact — combined summary, optional timetable"
                Mode.STANDARD -> "Standard — live cards and daily timetable"
                Mode.DETAILED -> "Detailed — includes published metadata"
            }
            choice.addView(MaterialRadioButton(activity).apply { this.id = id; text = description; setTextColor(ink); isChecked = mode == current })
        }
        // Appearance is shared with the year browser and persists across restarts.
        val currentAppearance = SalahPalette.appearance(activity)
        val appearanceGroup = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
        val appearanceIds = mutableMapOf<String, Int>()
        SalahPalette.Theme.entries.map { it.key to it.title }.forEach { (value, description) ->
            val id = View.generateViewId()
            appearanceIds[value] = id
            appearanceGroup.addView(MaterialRadioButton(activity).apply {
                this.id = id
                text = description
                setTextColor(ink)
                isChecked = value == currentAppearance
                setPadding(0, dp(5), 0, dp(5))
            })
        }
        box.addView(text("Appearance", 15f, ink, true))
        box.addView(appearanceGroup)
        add(box, text("Widgets can inherit this theme or use their own. Dynamic uses wallpaper colours on Android 12+ and otherwise follows System.", 12f, pale), 4)
        add(box, space(12))
        box.addView(text("Layout", 15f, ink, true))
        box.addView(choice)
        fun option(label: String, key: String, default: Boolean): MaterialSwitch {
            val toggle = MaterialSwitch(activity).apply {
                text = label
                setTextColor(ink)
                isChecked = prefs.getBoolean(key, default)
                setPadding(0, dp(10), 0, dp(10))
            }
            box.addView(toggle)
            return toggle
        }
        val timeline = option("Show prayer-day timeline", SHOW_TIMELINE, true)
        val next = option("Show next Salah", SHOW_NEXT, true)
        val nextJamaat = option("Show next Jamaat", SHOW_NEXT_JAMAAT, true)
        val previous = option("Show previous Jamaat", SHOW_PREVIOUS, true)
        val hijri = option("Show calculated Hijri date", HIJRI, true)
        val night = option("Show Islamic night times", SHOW_NIGHT, true)
        val hour24 = option("Use 24-hour clock", USE_24H, true)
        val installedVersion = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        }.getOrNull() ?: "Unknown"
        add(box, text("Installed preview: $installedVersion", 12f, pale), 8)
        add(box, text("Approved source: ${table.rows.size} dates • SHA-256 ${table.sourceHash.take(12)}…", 12f, pale), 6)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Display options")
            .setView(scroll)
            .setNeutralButton("Widgets") { _, _ -> WidgetConfigActivity.showPicker(activity) }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val selected = ids.entries.firstOrNull { it.value == choice.checkedRadioButtonId }?.key ?: current
                val chosenAppearance = appearanceIds.entries.firstOrNull {
                    it.value == appearanceGroup.checkedRadioButtonId
                }?.key ?: currentAppearance
                prefs.edit()
                    .putString(SalahPalette.APPEARANCE_KEY, chosenAppearance)
                    .putString(MODE, selected.name)
                    .putBoolean(SHOW_TIMELINE, timeline.isChecked)
                    .putBoolean(SHOW_NEXT, next.isChecked)
                    .putBoolean(SHOW_NEXT_JAMAAT, nextJamaat.isChecked)
                    .putBoolean(SHOW_PREVIOUS, previous.isChecked)
                    .putBoolean(HIJRI, hijri.isChecked)
                    .putBoolean(SHOW_NIGHT, night.isChecked)
                    .putBoolean(USE_24H, hour24.isChecked)
                    .apply()
                WidgetUpdater.refresh(activity)
                if (chosenAppearance != currentAppearance) activity.recreate() else draw()
            }.create()
        dialog.show()
    }
}
