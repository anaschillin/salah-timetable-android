package io.github.anaschillin.salah.ui

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.TimetableBrowserLogic
import io.github.anaschillin.salah.core.TimetableBrowserLogic.Day
import io.github.anaschillin.salah.core.TimetableBrowserLogic.Period
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val FULL = ViewGroup.LayoutParams.MATCH_PARENT
private fun View.dp(n: Int) = (resources.displayMetrics.density * n + 0.5f).toInt()

/** Local view choices, separate from the primary Today / Timetable navigation. */
internal class TimetableTabs(
    activity: AppCompatActivity, options: List<String>, onPick: (Int) -> Unit
) : LinearLayout(activity) {
    private val buttons = options.mapIndexed { index, title ->
        SalahPalette.button(activity, title, false) { onPick(index) }.apply {
            minWidth = 0
            minimumWidth = 0
            insetTop = 0
            insetBottom = 0
            textSize = 14f
            setPadding(dp(3), dp(6), dp(3), dp(6))
            this@TimetableTabs.addView(this, LayoutParams(0, WRAP, 1f).apply {
                if (index != 0) marginStart = dp(5)
            })
        }
    }

    fun select(index: Int) {
        buttons.forEachIndexed { i, button ->
            button.isSelected = i == index
            button.backgroundTintList = ColorStateList.valueOf(if (i == index)
                SalahPalette.selectedSurface(context) else SalahPalette.container(context))
            button.setTextColor(if (i == index) SalahPalette.selectedInk(context) else SalahPalette.muted(context))
            button.strokeWidth = if (i == index) dp(2) else 0
            button.strokeColor = ColorStateList.valueOf(SalahPalette.primary(context))
        }
    }
}

/** One table for civil months and calculated Ramadan. No prayer time comes from the calendar. */
internal class MonthlyTimetable(
    private val activity: AppCompatActivity,
    table: Timetable,
    private val zone: ZoneId,
    date: LocalDate,
    private var use24: Boolean,
    saved: Bundle?,
    private val openDay: (Day) -> Unit,
) : LinearLayout(activity) {
    private enum class Columns(val title: String) { BEGINS("Begins"), JAMAAT("Jamaat"), FASTING("Fasting") }

    private val ink = SalahPalette.onSurface(activity)
    private val pale = SalahPalette.muted(activity)
    private val primary = SalahPalette.primary(activity)
    private val surface = SalahPalette.container(activity)
    private val raised = SalahPalette.containerHigh(activity)
    private val accent = SalahPalette.selectedSurface(activity)
    private val accentInk = SalahPalette.selectedInk(activity)
    private val rows by lazy { table.rows.associateBy { it.date } }
    private val months by lazy { TimetableBrowserLogic.months(table) }
    private val seasons by lazy { TimetableBrowserLogic.ramadans(table) }
    private var anchor = saved?.getString("month_focus")?.let { LocalDate.parse(it) } ?: date
    private var columns = Columns.entries.firstOrNull { saved?.getString("columns") == it.name } ?: Columns.BEGINS
    private var seasonal = false
    private val fasting get() = seasonal || columns == Columns.FASTING
    private val periods get() = if (seasonal) seasons else months
    private var today = LocalDate.now(zone)
    private var current = emptyList<Day>()
    private var position = 0
    private var compact = false
    private var halfDayLine = false
    private var restoreRow = saved?.getInt("month_row")
    private var restoreTop = saved?.getInt("month_top") ?: 0
    private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
    private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val fullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.UK)
    private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.UK)

    private fun label(value: String, size: Float, color: Int, strong: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun step(delta: Int, arrow: String) = SalahPalette.button(activity, arrow, false) {
        moveTo(position + delta)
    }.apply {
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
        textSize = 24f
        insetTop = 0
        insetBottom = 0
    }

    private val previous = step(-1, "‹")
    private val next = step(1, "›")
    private val title = SalahPalette.button(activity, "", false) {
        MaterialAlertDialogBuilder(activity).setTitle(if (seasonal) "Calculated Ramadan" else "Jump to month")
            .setSingleChoiceItems(periods.map(::name).toTypedArray(), position) { dialog, which ->
                moveTo(which)
                dialog.dismiss()
            }.show()
    }.apply {
        setPadding(dp(4), dp(4), dp(4), dp(4))
        textSize = 16f
        insetTop = 0
        insetBottom = 0
    }
    private val navigation = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(previous, LayoutParams(dp(48), dp(48)))
        addView(title, LayoutParams(0, WRAP, 1f).apply { marginStart = dp(6); marginEnd = dp(6) })
        addView(next, LayoutParams(dp(48), dp(48)))
    }
    private val choices = TimetableTabs(activity, Columns.entries.map { it.title }) { index ->
        columns = Columns.entries[index]
        display(reset = false)
    }
    private val summary = label("", 13f, pale).apply { setPadding(dp(3), dp(8), dp(3), dp(8)) }
    private val headings = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(6))
    }
    private val controls = LinearLayout(activity).apply {
        orientation = VERTICAL
        addView(navigation, LayoutParams(FULL, WRAP))
        addView(choices, LayoutParams(FULL, WRAP).apply { topMargin = dp(7) })
        addView(summary, LayoutParams(FULL, WRAP))
        addView(headings, LayoutParams(FULL, WRAP))
    }
    private val adapter = Rows()
    private val list = ListView(activity).apply {
        divider = null
        dividerHeight = dp(2)
        setOnItemClickListener { _, _, index, _ ->
            current.getOrNull(index)?.takeIf { it.published != null }?.let(openDay)
        }
    }
    private val header = object : ScrollView(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // In landscape or at large type sizes the filters can scroll independently.
            val available = MeasureSpec.getSize(heightMeasureSpec)
            super.onMeasure(widthMeasureSpec,
                MeasureSpec.makeMeasureSpec((available * 0.65f).toInt(), MeasureSpec.AT_MOST))
        }
    }.apply { addView(controls) }

    init {
        orientation = VERTICAL
        addView(header, LayoutParams(FULL, WRAP))
        addView(list, LayoutParams(FULL, 0, 1f))
    }

    fun saveState(out: Bundle) {
        out.putString("month_focus", anchor.toString())
        out.putString("columns", columns.name)
        if (visibility == VISIBLE) {
            out.putInt("month_row", list.firstVisiblePosition.coerceAtLeast(0))
            out.putInt("month_top", list.getChildAt(0)?.top ?: 0)
        }
    }

    fun focus(date: LocalDate) {
        anchor = date
    }

    fun hasSeason(date: LocalDate) = seasons.any { it.contains(date) }

    fun showPeriod(ramadan: Boolean, focus: LocalDate?, fasting: Boolean) {
        seasonal = ramadan
        if (focus != null) anchor = focus
        if (!seasonal && fasting) columns = Columns.FASTING
        position = TimetableBrowserLogic.periodIndex(periods, anchor)
        display(reset = true)
        // A shortcut from Today takes priority over a previously scrolled month.
        if (focus != null) {
            val row = current.indexOfFirst { it.date == focus }
            if (row >= 0) list.setSelectionFromTop(row, 0)
        } else {
            restoreRow?.takeIf { it in current.indices }?.let { list.setSelectionFromTop(it, restoreTop) }
        }
        restoreRow = null
    }

    fun refresh(clock24: Boolean = use24) {
        val now = LocalDate.now(zone)
        if (now == today && clock24 == use24) return
        today = now
        use24 = clock24
        if (visibility == VISIBLE) display(reset = false)
    }

    private fun name(period: Period) = period.ramadanYear?.let { "Ramadan $it" } ?: period.from.format(monthName)

    private fun moveTo(index: Int) {
        val period = periods.getOrNull(index) ?: return
        position = index
        anchor = period.from
        display(reset = true)
    }

    private fun display(reset: Boolean) {
        val period = periods.getOrNull(position)
        choices.visibility = if (seasonal) GONE else VISIBLE
        choices.select(columns.ordinal)
        navigation.visibility = if (period == null) GONE else VISIBLE
        if (period == null) {
            current = emptyList()
            summary.text = "No approved dates in a calculated Ramadan. Choose Month, then Fasting to view other dates."
        } else {
            title.text = name(period) + " ▾"
            title.contentDescription = "Choose period, " + name(period)
            val noun = if (seasonal) "Ramadan" else "month"
            previous.contentDescription = "Previous $noun"
            next.contentDescription = "Next $noun"
            previous.isEnabled = position > 0
            next.isEnabled = position < periods.lastIndex
            listOf(previous, next).forEach { it.alpha = if (it.isEnabled) 1f else 0.38f }
            val window = period.window(rows)
            current = window.days
            val fallback = fasting && current.any { it.published?.let(DashboardLogic::publishedFastingTimes)?.usesMaghrib == true }
            summary.text = buildString {
                if (seasonal) {
                    val start = if (period.from.year == period.through.year) shortDate
                        else DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
                    append("Calculated · ${period.from.format(start)} – ${period.through.format(shortDate)} ${period.through.year}")
                } else append("${window.publishedCount} published dates")
                if (window.missingCount > 0) append(" · ${window.missingCount} missing")
                if (fallback) append("\n* No Iftar published. Showing Maghrib start.")
            }
        }
        updateHeadings()
        if (reset) {
            // A dataset notification can restore the old window's row on the next
            // layout, overriding the date requested by the Today shortcut.
            header.scrollTo(0, 0)
            list.adapter = adapter
        } else {
            adapter.notifyDataSetChanged()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val scaled = width / resources.displayMetrics.density / resources.configuration.fontScale.coerceAtLeast(1f)
        val small = scaled < (if (fasting) 282 else 318)
        val split = !use24 && scaled < 500
        if (small != compact || split != halfDayLine) {
            compact = small
            halfDayLine = split
            updateHeadings()
            adapter.notifyDataSetChanged()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun updateHeadings() {
        headings.removeAllViews()
        headings.visibility = if (compact || current.isEmpty()) GONE else VISIBLE
        if (headings.visibility != VISIBLE) return
        val names = if (fasting) {
            listOf("Date") + listOf(PrayerField.SEHRI_END, PrayerField.FAJR_BEGIN, PrayerField.MAGHRIB_BEGIN,
                PrayerField.IFTAR).map { it.title.replace(' ', '\n') }
        } else listOf("Date", "Fajr", "Dhuhr /\nJumu’ah", "Asr", "Maghrib", "Isha")
        for (name in names) headings.addView(label(name, 12f, pale, true).apply {
            gravity = Gravity.CENTER
        }, LayoutParams(0, WRAP, 1f))
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = current.size
        override fun getItem(position: Int) = current[position]
        override fun getItemId(position: Int) =
            current.getOrNull(position)?.date?.toEpochDay() ?: android.widget.AdapterView.INVALID_ROW_ID
        override fun isEnabled(position: Int) = getItem(position).published != null
        override fun areAllItemsEnabled() = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val day = current[position]
            val selected = day.date == today
            val row = convertView as? LinearLayout ?: LinearLayout(activity)
            row.removeAllViews()
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = dp(50)
            row.setPadding(0, dp(5), 0, dp(5))
            row.setBackgroundColor(if (selected) accent else if (position % 2 == 0) surface else raised)
            val main = if (selected) accentInk else ink
            val highlight = if (selected) accentInk else primary
            val date = day.date.format(if (seasonal) shortDate else weekday)
            val heading = if (seasonal) "Day ${position + 1}\n$date" else "$date ${day.date.dayOfMonth}"
            val spoken = StringBuilder(day.date.format(fullDate))
            if (seasonal) spoken.append(", calculated Ramadan day ${position + 1}")
            if (selected) spoken.append(", today")
            val dateView = label(if (selected) "$heading\nToday" else heading, 12f, highlight, true)
            dateView.gravity = Gravity.CENTER
            row.addView(dateView, if (compact) LayoutParams(dp(68), WRAP) else LayoutParams(0, WRAP, 1f))
            val published = day.published
            val count = if (fasting) 4 else 5
            if (published == null) {
                spoken.append(", no approved times")
                row.addView(label("No approved times", 13f, if (selected) main else pale).apply {
                    gravity = Gravity.CENTER
                }, LayoutParams(0, WRAP, count.toFloat()))
            } else {
                val times = if (fasting) DashboardLogic.publishedFastingTimes(published) else null
                val values = if (times != null) {
                    listOf(PrayerField.SEHRI_END.title to times.suhoorEnd,
                        PrayerField.FAJR_BEGIN.title to published.times[PrayerField.FAJR_BEGIN],
                        PrayerField.MAGHRIB_BEGIN.title to published.times[PrayerField.MAGHRIB_BEGIN],
                        times.iftarLabel to times.iftar)
                } else DashboardLogic.lines(published).map {
                    if (columns == Columns.JAMAAT) it.name + " Jamaat" to it.jamaat
                    else it.name + " begins" to it.beginning
                }
                val stack = if (compact) LinearLayout(activity).apply { orientation = VERTICAL } else null
                for ((index, pair) in values.withIndex()) {
                    val (name, value) = pair
                    val time = DashboardLogic.displayTime(value, use24)
                    val mark = if (index == 3 && times?.usesMaghrib == true) "*" else ""
                    val color = if (fasting && (index == 0 || index == 3)) highlight else main
                    spoken.append(", $name, ").append(if (value == null) "not published" else time)
                    if (stack != null) {
                        val line = LinearLayout(activity)
                        line.addView(label(name, 13f, main), LayoutParams(0, WRAP, 1f))
                        line.addView(label(time + mark, 14f, color, true), LayoutParams(WRAP, WRAP))
                        stack.addView(line)
                    } else {
                        val clock = if (halfDayLine) time.replace(" ", "\n") else time
                        row.addView(label(clock + mark, 14f, color, true).apply {
                            gravity = Gravity.CENTER
                            setFontFeatureSettings("tnum")
                        }, LayoutParams(0, WRAP, 1f))
                    }
                }
                if (stack != null) row.addView(stack, LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
                spoken.append(", open daily timetable")
            }
            row.contentDescription = spoken.toString()
            for (i in 0 until row.childCount) row.getChildAt(i).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            return row
        }
    }
}
