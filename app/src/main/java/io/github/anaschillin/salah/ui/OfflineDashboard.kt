package io.github.anaschillin.salah.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import android.widget.LinearLayout
import android.widget.TextView
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.DashboardLogic.FastingMode
import io.github.anaschillin.salah.core.DashboardLogic.FastingTimes
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.DashboardLogic.Highlight
import io.github.anaschillin.salah.core.DashboardLogic.LiveSummary
import io.github.anaschillin.salah.core.DashboardLogic.Mode
import io.github.anaschillin.salah.core.DashboardLogic.SummaryArrangement
import io.github.anaschillin.salah.core.IslamicNight
import io.github.anaschillin.salah.core.PrayerTimeline
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.TimetableCoverage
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
    private val activity: MainActivity,
    private val table: Timetable,
    private val mosqueName: String,
    private val zone: ZoneId,
    initialOffset: Int = 0,
    private val nowProvider: () -> Instant = Instant::now,
) {
    private val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val panel = SalahPalette.container(activity)
    private val ink = SalahPalette.onSurface(activity)
    private val pale = SalahPalette.muted(activity)
    private val green = SalahPalette.primary(activity)
    private val stroke = SalahPalette.outline(activity)
    private var offset = initialOffset.coerceIn(-1, 1)
    val selectedOffset: Int get() = offset
    private var lastToday: LocalDate = nowProvider().atZone(zone).toLocalDate()
    private var clock: TextView? = null
    // Cached at draw time. Compare current events every tick so an event crossing,
    // a manual clock change or a resumed activity cannot leave stale highlights.
    private var visibleSummary: LiveSummary? = null
    private var lastPlacement: SummaryArrangement? = null
    private val rails = mutableListOf<PrayerDayRail>()
    private var timelineClock: TextView? = null
    private var fastingClock: TextView? = null
    private var fastingTargets = emptyList<DashboardLogic.FastingTarget>()
    private val counters = mutableListOf<Triple<TextView, Highlight, Boolean>>()
    private val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
    }

    companion object {
        internal const val FASTING_MODE = "fasting_mode"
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
        fastingClock?.let { label ->
            val next = fastingTargets.firstOrNull { it.at.isAfter(now) }
            label.visibility = if (next != null) View.VISIBLE else View.GONE
            label.text = next?.let { "${it.label} in ${DashboardLogic.duration(it.at, now, false)}" }.orEmpty()
        }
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
        fastingClock = null
        fastingTargets = emptyList()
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
        add(root, space(6))
        dateTabs()
        add(root, space(6))
        dateTitle(date)
        val coverage = TimetableCoverage.noticeFor(table, today)
        if (coverage?.ended == true && offset == 0) {
            add(root, card(12).apply {
                add(this, text(coverage.message, 15f, ink, true))
                add(this, action("Import PDF", onClick = activity::choosePdf), 4)
            }, 10)
            clock?.visibility = View.GONE
            return
        }
        if (offset == 0 && today.isBefore(table.start)) {
            val start = table.start.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK))
            add(root, card(12).apply {
                add(this, text("Timetable starts $start", 16f, ink, true))
                add(this, text("No approved times for today. You can view the saved dates in Timetable.", 14f, pale), 6)
                if (today.year !in table.sources) {
                    add(this, action("Add ${today.year} timetable", onClick = activity::chooseAdditionalYear), 8)
                }
            }, 10)
            return
        }
        if (offset == 0 && placement != SummaryArrangement.HIDDEN) {
            add(root, space(8))
            highlights(placement, summary)
        }
        add(root, space(8))
        val day = DashboardLogic.rowForDate(table, date)
        if (day == null) {
            add(root, card().also {
                add(it, text("No approved times for this date", 18f, ink, true))
                add(it, text("The imported PDF does not contain this day. No times have been calculated or estimated.", 14f, pale), 8)
            })
        } else {
            val timeline = PrayerTimeline.forDay(day, zone, now, summary)
            val modeForFasting = FastingMode.fromStored(prefs.getString(FASTING_MODE, null))
            val fasting = DashboardLogic.fastingTimes(day, modeForFasting)
            if (fasting != null) add(root, ramadanCard(day, fasting, modeForFasting))
            val showTable = mode != Mode.COMPACT || prefs.getBoolean("compact_expanded", false) || offset != 0
            if (showTable) add(root, dailyTimetable(day, timeline), if (fasting == null) 0 else 8)
            if (mode == Mode.COMPACT && offset == 0) {
                add(root, action(if (prefs.getBoolean("compact_expanded", false)) "Hide daily timetable" else "Show daily timetable") {
                    prefs.edit().putBoolean("compact_expanded", !prefs.getBoolean("compact_expanded", false)).apply()
                    draw()
                }, if (showTable || fasting != null) 8 else 0)
            }
            if (prefs.getBoolean(SHOW_TIMELINE, true)) add(root, timelineCard(timeline, now), 12)
            if (showTable && prefs.getBoolean(SHOW_NIGHT, true)) add(root, nightCard(date), 12)
            if (mode == Mode.DETAILED) {
                add(root, space(12))
                add(root, details(day, fasting != null))
            }
        }
        add(root, space(8))
        updateCounters(now)
    }

    private fun header() {
        val horizontal = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val name = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val selection = activity.masjids?.takeIf { it.all.size > 1 }
        name.addView(text(if (selection == null) mosqueName else "$mosqueName  ▾", 20f, ink, true))
        if (selection != null) {
            val holiday = selection.lastHolidayDay
            if (holiday != null) name.addView(text("Holiday through $holiday", 13f, green))
            name.minimumHeight = dp(48)
            name.gravity = Gravity.CENTER_VERTICAL
            name.contentDescription = "Change masjid, $mosqueName, ${zone.id}" +
                (holiday?.let { ", holiday through $it" } ?: "")
            name.setOnClickListener { activity.openMasjids() }
        }
        if (zone.rules != ZoneId.systemDefault().rules) name.addView(text(zone.id, 12f, pale))
        horizontal.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clock = text("", 16f, ink, true).apply { gravity = Gravity.END }
        val tools = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(clock)
        }
        horizontal.addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(horizontal)
    }

    /** Keep the original soft segmented day selector, backed by Material buttons. */
    private fun dateTabs() {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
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
        add(root, text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.UK)), 17f, ink, true))
        if (prefs.getBoolean(HIJRI, true)) {
            val calculated = runCatching {
                HijrahDate.from(day).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK))
            }.getOrNull()
            if (calculated != null) add(root, text("Calculated Hijri: $calculated AH", 13f, pale), 1)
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
        val shell = card(12).apply { setPadding(dp(14), dp(8), dp(14), dp(8)) }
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
                fill().apply { topMargin = dp(6); bottomMargin = dp(6); height = dp(1) })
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
                    val previous = text("${data.name} · $shown$dateNote", 14f, ink, true)
                    val count = text("", 13f, pale)
                    val line = LinearLayout(activity).apply {
                        val paired = measuredWidthDp() / resources.configuration.fontScale >= 320f
                        orientation = if (paired) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                        if (paired) {
                            addView(previous, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                            addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
                        } else {
                            addView(previous)
                            addView(count)
                        }
                    }
                    add(this, line, 1)
                    counters += Triple(count, data, true)
                } else {
                    add(this, text(data.name + dateNote, 16f, ink, true), 1)
                    add(this, text(shown, 28f, ink, true).apply { includeFontPadding = false })
                    val count = text("", 14f, green, true)
                    add(this, count)
                    counters += Triple(count, data, false)
                }
            }
        }

    private fun ramadanCard(day: DayRow, fasting: FastingTimes, mode: FastingMode): View = card(14).apply {
        val use24 = prefs.getBoolean(USE_24H, true)
        val automatic = mode == FastingMode.AUTOMATIC
        add(this, section(if (automatic) "RAMADAN · CALCULATED DATES" else "FASTING TIMES"))
        val pair = measuredWidthDp() / resources.configuration.fontScale >= 320f
        val fields = LinearLayout(activity).apply {
            orientation = if (pair) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        fun value(label: String, at: LocalTime?, contextLabel: String, contextField: PrayerField?) {
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                add(this, text(DashboardLogic.displayTime(at, use24), 24f, green, true))
                add(this, text(label, 14f, ink))
                contentDescription = "$label, " + (at?.let { DashboardLogic.displayTime(it, use24) } ?: "not published")
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                for (i in 0 until childCount) getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            contextField?.let { day.times[it] }?.let { time ->
                // Keep Fajr and sunset separate even if they coincide with the fasting times.
                add(item, text("$contextLabel · ${DashboardLogic.displayTime(time, use24)}", 12f, pale), 2)
            }
            if (pair) fields.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            else add(fields, item, if (fields.childCount == 0) 0 else 8)
        }
        value(PrayerField.SEHRI_END.title, fasting.suhoorEnd, PrayerField.FAJR_BEGIN.title, PrayerField.FAJR_BEGIN)
        value(fasting.iftarLabel, fasting.iftar, PrayerField.MAGHRIB_BEGIN.title, PrayerField.MAGHRIB_BEGIN.takeUnless { fasting.usesMaghrib })
        add(this, fields, 6)
        if (offset == 0) {
            fastingTargets = DashboardLogic.fastingTargets(day,
                DashboardLogic.rowForDate(table, day.date.plusDays(1)), zone, mode)
            fastingClock = text("", 14f, green, true).also { add(this, it, 10) }
        }
        add(this, action("View fasting timetable") {
            activity.openFastingTimetable(day.date, automatic)
        }, 8)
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
            add(this, rail)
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

    private fun dailyTimetable(day: io.github.anaschillin.salah.core.DayRow, timeline: PrayerTimeline.Day): View {
        val box = card(12).apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
        if (measuredWidthDp() >= 480) add(box, section("DAILY PRAYER TIMES"))
        val rowInset = dp(8)
        val columns = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(rowInset, dp(2), rowInset, dp(4))
            addView(text("Prayer", 12f, pale, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
            addView(text("Begins", 12f, pale, true).apply { gravity = Gravity.END; setPadding(0, 0, dp(4), 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text("Jamaat", 12f, pale, true).apply { gravity = Gravity.END; setPadding(0, 0, dp(4), 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(columns)
        val use24 = prefs.getBoolean(USE_24H, true)
        val selectedInk = SalahPalette.selectedInk(activity)
        // One primary selection, matching the daily widget's Jamaat-first
        // emphasis. A different upcoming Beginning keeps its accent colour.
        // Only select an event on the displayed live day.
        val selectedIndex = if (timeline.live) {
            timeline.jamaat.points.indexOfFirst { it.state == PrayerTimeline.State.NEXT }.takeIf { it >= 0 }
                ?: timeline.beginning.points.indexOfFirst { it.state == PrayerTimeline.State.NEXT }
        } else -1
        fun timeCell(value: LocalTime?, point: PrayerTimeline.Point, kind: String, selected: Boolean): TextView {
            val next = point.state == PrayerTimeline.State.NEXT
            val past = point.state == PrayerTimeline.State.ELAPSED
            val shown = DashboardLogic.displayTime(value, use24)
            val color = when {
                past -> pale
                selected -> selectedInk
                next -> green
                else -> ink
            }
            return text(shown, 16f, color, true).apply {
                includeFontPadding = false
                gravity = Gravity.END
                setPadding(dp(4), dp(1), dp(4), dp(1))
                val status = when (point.state) {
                    PrayerTimeline.State.NEXT -> "next published event"
                    PrayerTimeline.State.ELAPSED -> "published time elapsed"
                    PrayerTimeline.State.MISSING -> "no published time"
                    PrayerTimeline.State.UNRESOLVED -> "unresolved local time"
                    PrayerTimeline.State.UPCOMING -> "upcoming"
                    PrayerTimeline.State.SCHEDULED -> "published schedule"
                }
                contentDescription = "${point.name} $kind, $shown, $status"
            }
        }
        val lines = DashboardLogic.lines(day)
        for ((index, line) in lines.withIndex()) {
            val beginning = timeline.beginning.points[index]
            val jamaat = timeline.jamaat.points[index]
            val selected = index == selectedIndex
            val bothPast = beginning.state == PrayerTimeline.State.ELAPSED && jamaat.state == PrayerTimeline.State.ELAPSED
            val nameColor = if (selected) selectedInk else if (bothPast) pale else ink
            val group = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(rowInset, dp(5), rowInset, dp(5))
                isSelected = selected
                if (selected) {
                    background = MaterialShapeDrawable(
                        ShapeAppearanceModel.builder().setAllCornerSizes(dp(12).toFloat()).build()
                    ).apply {
                        fillColor = ColorStateList.valueOf(SalahPalette.selectedSurface(activity))
                        setStroke(dp(1).toFloat(), ColorStateList.valueOf(stroke))
                    }
                }
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(text(line.name, 16f, nameColor, true).apply { includeFontPadding = false }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f))
                addView(timeCell(line.beginning, beginning, "Beginning", selected), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(timeCell(line.jamaat, jamaat, "Jamaat", selected), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            group.addView(row, fill())
            if (line.name == "Fajr") {
                // Approved Sunrise is part of the Fajr group, never a
                // separate beginning or congregation.
                add(group, text("Sunrise · ${DashboardLogic.displayTime(day.times[PrayerField.SUNRISE], use24)}",
                    14f, if (selected) selectedInk else pale), 2)
            }
            if (line.jamaatLabel == "Jumu'ah") {
                val sourceNote = if (day.times.containsKey(PrayerField.JUMUAH_JAMAAT))
                    "Friday • published Jumu'ah Jamaat"
                else "Friday • no separate Jumu'ah time; showing published midday Jamaat if available"
                add(group, text(sourceNote, 11f, if (selected) selectedInk else pale), 2)
            }
            // Leave breathing room around the selected outline without
            // doubling it up with an adjacent separator.
            if (!selected && (index == 0 || index - 1 != selectedIndex))
                box.addView(View(activity).apply { setBackgroundColor(stroke) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            box.addView(group, fill().apply {
                if (selected) { topMargin = dp(1); bottomMargin = dp(1) }
            })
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

    private fun details(day: io.github.anaschillin.salah.core.DayRow, fastingShown: Boolean): View = card(16).apply {
        val use24 = prefs.getBoolean(USE_24H, true)
        add(this, section("ADDITIONAL PUBLISHED INFORMATION"))
        if (!fastingShown) add(this, text("${PrayerField.SEHRI_END.title}: ${DashboardLogic.displayTime(day.times[PrayerField.SEHRI_END], use24)}", 15f), 10)
        add(this, text("Maghrib begins at sunset; Maghrib (Iftaar) Jamaat is a separate published column.", 13f, pale), 8)
        add(this, text("The calculated Hijri date may differ from local moonsighting.", 13f, pale), 6)
    }

}
