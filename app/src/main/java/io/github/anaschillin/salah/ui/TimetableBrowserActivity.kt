package io.github.anaschillin.salah.ui

import androidx.appcompat.app.AppCompatActivity
import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.content.res.ColorStateList
import com.google.android.material.color.DynamicColors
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
import io.github.anaschillin.salah.core.DayRow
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
    private val backgroundColor by lazy { SalahPalette.background(this) }
    private val panel by lazy { SalahPalette.container(this) }
    private val panelMuted by lazy { SalahPalette.containerHigh(this) }
    private val ink by lazy { SalahPalette.onSurface(this) }
    private val pale by lazy { SalahPalette.muted(this) }
    private val green by lazy { SalahPalette.primary(this) }
    private val stroke by lazy { SalahPalette.outline(this) }
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private lateinit var db: TimetableDb
    private lateinit var table: Timetable
    private lateinit var selectedDate: LocalDate
    private lateinit var summary: TextView
    private lateinit var searchButton: Button
    private lateinit var list: ListView
    private lateinit var adapter: DayAdapter
    private var range: Range = Range.TEN
    private var customDays: Int = 7

    companion object {
        const val PREFS = "timetable_browser_settings"
        private const val RANGE_KEY = "range"
        private const val CUSTOM_KEY = "custom_days"
        private const val DATE_KEY = "selected_date"
    }

    private fun dp(n: Int): Int = (resources.displayMetrics.density * n + 0.5f).toInt()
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
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = true
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun button(value: String, primary: Boolean = false, onClick: () -> Unit) =
        SalahPalette.button(this, value, primary, onClick)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        SalahPalette.applySystemBars(this)
        db = TimetableDb(applicationContext)
        val loaded = try { db.load() } catch (_: Exception) { null }
        if (loaded == null) {
            Toast.makeText(this, "Import and approve a PDF before browsing its dates", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        table = loaded
        val zone = db.mosqueZone() ?: ZoneId.systemDefault()
        val restored = savedInstanceState?.getString(DATE_KEY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        selectedDate = TimetableBrowserLogic.clampDate(restored ?: LocalDate.now(zone), table)
        range = Range.fromStored(prefs.getString(RANGE_KEY, null))
        customDays = prefs.getInt(CUSTOM_KEY, 7).coerceIn(1, 366)
        buildScreen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::selectedDate.isInitialized) outState.putString(DATE_KEY, selectedDate.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::db.isInitialized) db.close()
        super.onDestroy()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(12), dp(12), dp(12), 0)
        }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(dp(12), bars.top + dp(8), dp(12), bars.bottom)
                insets
            }
            root.requestApplyInsets()
        }
        root.addView(label(db.mosqueName() ?: "My Mosque", 21f, green, true))
        root.addView(label("PUBLISHED TIMETABLE  •  " + table.start.year +
            "  •  " + table.rows.size + " imported dates", 11f, pale))

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(6))
        }
        tabs.addView(button("Dashboard") { finish() },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(6) })
        tabs.addView(button("Timetable", primary = true) { },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(tabs)

        val search = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        searchButton = button("Date: " + selectedDate.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))) {
            chooseDate()
        }
        search.addView(searchButton, LinearLayout.LayoutParams(0, dp(46), 1.2f).apply {
            rightMargin = dp(7)
        })
        search.addView(button("Jump to month") { chooseMonth() },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(search)

        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(5))
        }
        rangeRow.addView(label("Show", 14f, pale, true),
            LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT))
        val picker = Spinner(this).apply {
            background = fill(panel, 12, true)
        }
        val options = Range.entries.map { it.title }
        val spinnerAdapter = object : ArrayAdapter<String>(
            this, android.R.layout.simple_spinner_item, options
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
        root.addView(rangeRow)

        summary = label("", 12f, pale).apply { setPadding(dp(2), dp(7), 0, dp(9)) }
        root.addView(summary)

        list = ListView(this).apply {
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
        root.addView(list, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        renderWindow(true)
    }

    private fun saveRange() {
        prefs.edit().putString(RANGE_KEY, range.name).putInt(CUSTOM_KEY, customDays).apply()
    }

    private fun chooseCustomDays(picker: Spinner) {
        val entry = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(customDays.toString())
            setSelectAllOnFocus(true)
            setTextColor(ink)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("How many days?")
            .setMessage("Choose 1 to 366 calendar days, starting on the selected date.")
            .setView(entry)
            .setNegativeButton("Cancel") { _, _ -> picker.setSelection(range.ordinal) }
            .setPositiveButton("Apply") { _, _ ->
                val days = entry.text.toString().toIntOrNull()
                if (days == null || days !in 1..366) {
                    Toast.makeText(this, "Enter a number from 1 to 366", Toast.LENGTH_LONG).show()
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
        DatePickerDialog(this, { _, year, month, day ->
            selectedDate = TimetableBrowserLogic.clampDate(LocalDate.of(year, month + 1, day), table)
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
        MaterialAlertDialogBuilder(this)
            .setTitle("Jump to month")
            .setItems(names) { _, which ->
                selectedDate = TimetableBrowserLogic.clampDate(months[which].atDay(1), table)
                renderWindow(true)
            }.show()
    }

    private fun renderWindow(scrollToDate: Boolean) {
        val window = TimetableBrowserLogic.window(table, selectedDate, range, customDays)
        adapter.days = window.days
        adapter.notifyDataSetChanged()
        summary.text = window.from.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)) +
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

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            // ListView recycles day cards: the full year never inflates 365 cards at once.
            val root = (convertView as? LinearLayout) ?: LinearLayout(this@TimetableBrowserActivity)
            root.removeAllViews()
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(dp(13), dp(12), dp(13), dp(13))
            root.background = fill(panel, 14, true)

            val day = days[position]
            val monthBoundary = position == 0 ||
                days[position - 1].date.monthValue != day.date.monthValue
            if (monthBoundary) {
                root.addView(label(day.date.format(DateTimeFormatter.ofPattern(
                    "MMMM yyyy", Locale.UK)).uppercase(Locale.UK), 11f, green, true).apply {
                    setPadding(0, 0, 0, dp(7))
                })
            }
            val dateLabel = day.date.format(DateTimeFormatter.ofPattern(
                "EEEE, d MMMM", Locale.UK))
            root.addView(label(dateLabel, 17f, ink, true))
            if (day.published == null) {
                root.addView(label("No approved prayer times for this date", 13f, pale).apply {
                    setPadding(0, dp(9), 0, 0)
                })
                return root
            }
            val use24Hour = getSharedPreferences(OfflineDashboard.PREFS, MODE_PRIVATE)
                .getBoolean("use_24h", true)
            addPrayerHeader(root)
            DashboardLogic.lines(day.published!!).forEach { prayer ->
                val title = if (prayer.jamaatLabel == "Jumu'ah") "Dhuhr / Jumu'ah" else prayer.name
                addPrayerLine(root, title, DashboardLogic.displayTime(prayer.beginning, use24Hour),
                    DashboardLogic.displayTime(prayer.jamaat, use24Hour), true)
                if (prayer.name == "Fajr") {
                    val sehri = day.published!!.times[PrayerField.SEHRI_END]
                    if (sehri != null) addPrayerLine(root, "↳ Sehri ends",
                        DashboardLogic.displayTime(sehri, use24Hour), "", false)
                    val sunrise = day.published!!.times[PrayerField.SUNRISE]
                    if (sunrise != null) addPrayerLine(root, "↳ Sunrise",
                        DashboardLogic.displayTime(sunrise, use24Hour), "", false)
                }
            }
            return root
        }

        private fun addPrayerHeader(root: LinearLayout) {
            val header = LinearLayout(this@TimetableBrowserActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(7), 0, dp(4))
            }
            addColumns(header, "Prayer", "Beginning", "Jamaat", true)
            root.addView(header)
        }

        private fun addPrayerLine(root: LinearLayout, name: String,
                                  beginning: String, jamaat: String, bold: Boolean) {
            val line = LinearLayout(this@TimetableBrowserActivity).apply {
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
