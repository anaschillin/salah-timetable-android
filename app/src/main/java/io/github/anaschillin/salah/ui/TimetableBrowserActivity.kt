package io.github.anaschillin.salah.ui

import androidx.appcompat.app.AppCompatActivity
import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.content.res.ColorStateList
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.core.TimetableBrowserLogic
import io.github.anaschillin.salah.core.TimetableBrowserLogic.Range
import io.github.anaschillin.salah.store.TimetableDb
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.GregorianCalendar
import java.util.Locale

/**
 * Second app tab: virtualised, read-only browser of the approved SQLite source.
 * Works offline and does not open the PDF or load hundreds of Android cards.
 */
class TimetableBrowserActivity : AppCompatActivity() {
    private lateinit var db: TimetableDb
    private var pane: TimetableBrowserPane? = null
    companion object { const val PREFS = "timetable_browser_settings" }

    override fun onCreate(savedInstanceState: Bundle?) {
        SalahPalette.configureAppearance(this)
        super.onCreate(savedInstanceState)
        SalahPalette.applySystemBars(this)
        db = TimetableDb(applicationContext)
        val loaded = try { db.load() } catch (_: Exception) { null }
        if (loaded == null) {
            Toast.makeText(this, "Import and approve a PDF before browsing its dates", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val browser = TimetableBrowserPane(this, loaded, db.mosqueName() ?: "My Mosque",
            db.mosqueZone() ?: ZoneId.systemDefault(), savedInstanceState?.getBundle("browser"))
        pane = browser
        // Keep the old non-exported Activity as a compatible entry point. New
        // navigation embeds the exact same pane in MainActivity.
        val shell = AdaptiveAppShell(this, { finish() }, {
            startActivity(android.content.Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.OPEN_SETTINGS, true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }, { finish() })
        setContentView(shell.root)
        shell.show(AppDestination.TIMETABLE, browser.view(), true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pane?.let { outState.putBundle("browser", it.saveState()) }
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        if (::db.isInitialized) db.close()
        super.onDestroy()
    }
}

/** Shared, virtualised content pane used by the adaptive shell. */
internal class TimetableBrowserPane(
    private val activity: AppCompatActivity,
    private val table: Timetable,
    private val mosqueName: String,
    private val zone: ZoneId,
    savedState: Bundle? = null
) {
    private val backgroundColor by lazy { SalahPalette.background(activity) }
    private val panel by lazy { SalahPalette.container(activity) }
    private val panelMuted by lazy { SalahPalette.containerHigh(activity) }
    private val ink by lazy { SalahPalette.onSurface(activity) }
    private val pale by lazy { SalahPalette.muted(activity) }
    private val green by lazy { SalahPalette.primary(activity) }
    private val stroke by lazy { SalahPalette.outline(activity) }
    private val prefs by lazy { activity.getSharedPreferences(TimetableBrowserActivity.PREFS, Context.MODE_PRIVATE) }
    private lateinit var selectedDate: LocalDate
    private lateinit var summary: TextView
    private lateinit var searchButton: Button
    private lateinit var list: ListView
    private lateinit var adapter: DayAdapter
    private lateinit var modes: TimetableTabs
    private lateinit var daysPane: LinearLayout
    private lateinit var monthPane: MonthlyTimetable
    private enum class Page(val title: String) { DAYS("Days"), MONTH("Month"), RAMADAN("Ramadan") }
    private var page = Page.entries.firstOrNull { it.name == savedState?.getString("page") } ?: Page.DAYS
    private var range: Range = Range.TEN
    private var customDays: Int = 7
    private var last24Hour = activity.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE).getBoolean("use_24h", true)

    companion object {
        private const val RANGE_KEY = "range"
        private const val CUSTOM_KEY = "custom_days"
        private const val DATE_KEY = "selected_date"
        private const val POSITION_KEY = "list_position"
        private const val TOP_KEY = "list_top"
    }

    private fun dp(n: Int): Int = (activity.resources.displayMetrics.density * n + 0.5f).toInt()
    private fun params() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun fill(color: Int, radius: Int = 14, border: Boolean = false) =
        MaterialShapeDrawable(
            ShapeAppearanceModel.builder().setAllCornerSizes(dp(radius).toFloat()).build()
        ).apply {
            fillColor = ColorStateList.valueOf(color)
            if (border) setStroke(dp(1).toFloat(), ColorStateList.valueOf(stroke))
        }

    private fun label(value: String, size: Float = 14f, color: Int = ink, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = true
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun button(value: String, primary: Boolean = false, onClick: () -> Unit) =
        SalahPalette.button(activity, value, primary, onClick)

    private val root: LinearLayout

    init {
        val restored = savedState?.getString(DATE_KEY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        selectedDate = TimetableBrowserLogic.clampDate(restored ?: LocalDate.now(zone), table)
        range = Range.fromStored(prefs.getString(RANGE_KEY, null))
        customDays = prefs.getInt(CUSTOM_KEY, 7).coerceIn(1, 366)
        root = buildScreen(savedState)
        if (savedState?.containsKey(POSITION_KEY) == true) {
            list.setSelectionFromTop(savedState.getInt(POSITION_KEY), savedState.getInt(TOP_KEY))
        }
    }

    fun view(): View = root

    fun saveState(): Bundle = Bundle().apply {
        putString(DATE_KEY, selectedDate.toString())
        putString("page", page.name)
        monthPane.saveState(this)
        putInt(POSITION_KEY, list.firstVisiblePosition.coerceAtLeast(0))
        putInt(TOP_KEY, list.getChildAt(0)?.top ?: 0)
    }

    /** Clock formatting may be changed in Settings while this pane is detached. */
    fun refresh() {
        val next = activity.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE).getBoolean("use_24h", true)
        monthPane.refresh(next)
        if (next == last24Hour) return
        last24Hour = next
        val position = list.firstVisiblePosition.coerceAtLeast(0)
        val top = list.getChildAt(0)?.top ?: 0
        adapter.notifyDataSetChanged()
        list.setSelectionFromTop(position, top)
    }

    fun tick() {
        if (page != Page.DAYS) monthPane.refresh()
    }

    fun openFasting(date: LocalDate, seasonal: Boolean) {
        selectedDate = TimetableBrowserLogic.clampDate(date, table)
        renderWindow(true)
        selectPage(if (seasonal && monthPane.hasSeason(date)) Page.RAMADAN else Page.MONTH,
            focus = selectedDate, fasting = true)
    }

    private fun selectPage(next: Page, focus: LocalDate? = null, fasting: Boolean = false) {
        page = next
        modes.select(page.ordinal)
        daysPane.visibility = if (page == Page.DAYS) View.VISIBLE else View.GONE
        monthPane.visibility = if (page == Page.DAYS) View.GONE else View.VISIBLE
        if (page != Page.DAYS) monthPane.showPeriod(page == Page.RAMADAN, focus, fasting)
    }

    private fun buildScreen(savedState: Bundle?): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(12), dp(12), dp(12), 0)
        }
        root.addView(label(mosqueName, 21f, green, true))
        root.addView(label("PUBLISHED TIMETABLE  •  " + table.sources.keys.joinToString() +
            "  •  " + table.rows.size + " imported dates", 11f, pale).apply { setPadding(0, 0, 0, dp(12)) })

        modes = TimetableTabs(activity, Page.entries.map { it.title }) { index ->
            selectPage(Page.entries[index])
        }
        root.addView(modes, params().apply { bottomMargin = dp(8) })
        daysPane = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(daysPane, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val search = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        searchButton = button("Date: " + selectedDate.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))) {
            chooseDate()
        }
        search.addView(searchButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f).apply {
            rightMargin = dp(7)
        })
        search.addView(button("Jump to month") { chooseMonth() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        daysPane.addView(search)

        val rangeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(5))
        }
        rangeRow.addView(label("Show", 14f, pale, true),
            LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT))
        val picker = Spinner(activity).apply {
            background = fill(panel, 12, true)
        }
        val options = Range.entries.map { it.title }
        val spinnerAdapter = object : ArrayAdapter<String>(
            activity, android.R.layout.simple_spinner_item, options
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                label(getItem(position) ?: "", 14f, ink, true).apply {
                    setPadding(dp(12), dp(11), dp(6), dp(11))
                }
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                label(getItem(position) ?: "", 15f, ink).apply {
                    setPadding(dp(16), dp(13), dp(16), dp(13))
                    setBackgroundColor(panelMuted)
                }
        }
        picker.adapter = spinnerAdapter
        picker.setSelection(range.ordinal, false)
        var firstSelection = true
        picker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (firstSelection) {
                    firstSelection = false
                    if (position == range.ordinal) return
                }
                val picked = Range.entries[position]
                if (picked == Range.CUSTOM) {
                    chooseCustomDays(picker)
                } else {
                    range = picked
                    saveRange()
                    renderWindow(true)
                }
            }
        }
        rangeRow.addView(picker, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        daysPane.addView(rangeRow)

        summary = label("", 12f, pale).apply { setPadding(dp(2), dp(7), 0, dp(9)) }
        daysPane.addView(summary)

        list = ListView(activity).apply {
            setBackgroundColor(backgroundColor)
            divider = null
            dividerHeight = dp(8)
            isFastScrollEnabled = true
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, dp(12))
            contentDescription = "Published timetable days in chronological order"
        }
        adapter = DayAdapter()
        list.adapter = adapter
        daysPane.addView(list, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        monthPane = MonthlyTimetable(activity, table, zone, selectedDate, last24Hour, savedState) { day ->
            val detail = android.widget.ScrollView(activity).apply { addView(adapter.card(day, false, null)) }
            MaterialAlertDialogBuilder(activity).setView(detail).setPositiveButton("Done", null).show()
        }
        root.addView(monthPane, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        renderWindow(true)
        selectPage(page)
        return root
    }

    private fun saveRange() {
        prefs.edit().putString(RANGE_KEY, range.name).putInt(CUSTOM_KEY, customDays).apply()
    }

    private fun chooseCustomDays(picker: Spinner) {
        val entry = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(customDays.toString())
            setSelectAllOnFocus(true)
            setTextColor(ink)
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("How many days?")
            .setMessage("Choose 1 to 366 calendar days, starting on the selected date.")
            .setView(entry)
            .setNegativeButton("Cancel") { _, _ -> picker.setSelection(range.ordinal) }
            .setPositiveButton("Apply") { _, _ ->
                val days = entry.text.toString().toIntOrNull()
                if (days == null || days !in 1..366) {
                    Toast.makeText(activity, "Enter a number from 1 to 366", Toast.LENGTH_LONG).show()
                    picker.setSelection(range.ordinal)
                } else {
                    customDays = days
                    range = Range.CUSTOM
                    saveRange()
                    renderWindow(true)
                }
            }.show()
    }

    private fun calendarMillis(day: LocalDate): Long =
        GregorianCalendar(day.year, day.monthValue - 1, day.dayOfMonth).timeInMillis

    private fun chooseDate() {
        DatePickerDialog(activity, { _, year, month, day ->
            selectedDate = TimetableBrowserLogic.clampDate(LocalDate.of(year, month + 1, day), table)
            monthPane.focus(selectedDate)
            renderWindow(true)
        }, selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth).apply {
            datePicker.minDate = calendarMillis(table.start)
            datePicker.maxDate = calendarMillis(table.end)
            setTitle("Jump to published date")
        }.show()
    }

    private fun chooseMonth() {
        val count = (ChronoUnit.MONTHS.between(YearMonth.from(table.start),
            YearMonth.from(table.end)) + 1).toInt()
        val months = (0 until count).map { YearMonth.from(table.start).plusMonths(it.toLong()) }
        val names = months.map {
            it.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK))
        }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle("Jump to month")
            .setItems(names) { _, which ->
                selectedDate = TimetableBrowserLogic.clampDate(months[which].atDay(1), table)
                monthPane.focus(selectedDate)
                renderWindow(true)
            }.show()
    }

    private fun renderWindow(scrollToDate: Boolean) {
        val window = TimetableBrowserLogic.window(table, selectedDate, range, customDays)
        adapter.days = window.days
        adapter.notifyDataSetChanged()
        val startFormat = if (window.from.year == window.through.year) "d MMM" else "d MMM yyyy"
        summary.text = window.from.format(DateTimeFormatter.ofPattern(startFormat, Locale.UK)) +
            " – " + window.through.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)) +
            "   •   " + window.publishedCount + " published" +
            (if (window.missingCount > 0) "   •   " + window.missingCount + " missing" else "")
        searchButton.text = "Date: " +
            selectedDate.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))
        if (scrollToDate) list.setSelection(
            TimetableBrowserLogic.positionOf(window, selectedDate))
    }

    private inner class DayAdapter : BaseAdapter() {
        var days: List<TimetableBrowserLogic.Day> = emptyList()

        override fun getCount() = days.size
        override fun getItem(position: Int) = days[position]
        override fun getItemId(position: Int) = days[position].date.toEpochDay()
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            card(days[position], position == 0 || days[position - 1].date.monthValue != days[position].date.monthValue, convertView)

        fun card(day: TimetableBrowserLogic.Day, monthBoundary: Boolean, convertView: View?): View {
            // ListView recycles day cards: the full year never inflates 365 cards at once.
            val root = (convertView as? LinearLayout) ?: LinearLayout(activity)
            root.removeAllViews()
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(dp(13), dp(12), dp(13), dp(13))
            root.background = fill(panel, 14, true)

            if (monthBoundary) {
                root.addView(label(day.date.format(DateTimeFormatter.ofPattern(
                    "MMMM yyyy", Locale.UK)).uppercase(Locale.UK), 11f, green, true).apply {
                    setPadding(0, 0, 0, dp(7))
                })
            }
            val dateLabel = day.date.format(DateTimeFormatter.ofPattern(
                if (table.sources.size > 1) "EEEE, d MMMM yyyy" else "EEEE, d MMMM", Locale.UK))
            root.addView(label(dateLabel, 17f, ink, true))
            if (day.published == null) {
                root.addView(label("No approved prayer times for this date", 13f, pale).apply {
                    setPadding(0, dp(9), 0, 0)
                })
                return root
            }
            val use24Hour = activity.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE)
                .getBoolean("use_24h", true)
            addPrayerHeader(root)
            DashboardLogic.lines(day.published!!).forEach { prayer ->
                addPrayerLine(root, prayer.name, DashboardLogic.displayTime(prayer.beginning, use24Hour),
                    DashboardLogic.displayTime(prayer.jamaat, use24Hour), true)
                if (prayer.name == "Fajr") {
                    day.published.times[PrayerField.SEHRI_END]?.let { suhoor ->
                        addPrayerLine(root, "↳ ${PrayerField.SEHRI_END.title}",
                            DashboardLogic.displayTime(suhoor, use24Hour), "", false)
                    }
                    val sunrise = day.published!!.times[PrayerField.SUNRISE]
                    if (sunrise != null) addPrayerLine(root, "↳ Sunrise",
                        DashboardLogic.displayTime(sunrise, use24Hour), "", false)
                }
                if (prayer.name == "Maghrib") {
                    day.published.times[PrayerField.IFTAR]?.let {
                        root.addView(label("Iftar · " + DashboardLogic.displayTime(it, use24Hour), 13f, green, true))
                    }
                }
            }
            return root
        }

        private fun addPrayerHeader(root: LinearLayout) {
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(7), 0, dp(4))
            }
            addColumns(header, "Prayer", "Beginning", "Jamaat", true)
            root.addView(header)
        }

        private fun addPrayerLine(root: LinearLayout, name: String,
                                  beginning: String, jamaat: String, bold: Boolean) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(if (bold) 6 else 3), 0, dp(if (bold) 6 else 3))
            }
            addColumns(line, name, beginning, jamaat, false, bold)
            root.addView(line)
        }

        private fun addColumns(line: LinearLayout, prayer: String, start: String,
                               jamaat: String, heading: Boolean, bold: Boolean = false) {
            val size = if (heading) 11f else if (bold) 13f else 12f
            val first = label(prayer, size, if (heading || !bold) pale else ink, bold)
            line.addView(first, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
            val second = label(start, size, if (heading || !bold) pale else ink)
            second.gravity = Gravity.END
            line.addView(second, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val third = label(jamaat, size, if (heading) pale else if (bold) green else pale)
            third.gravity = Gravity.END
            line.addView(third, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}
