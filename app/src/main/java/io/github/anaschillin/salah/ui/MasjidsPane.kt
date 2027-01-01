package io.github.anaschillin.salah.ui

import android.app.DatePickerDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import io.github.anaschillin.salah.store.Masjid
import io.github.anaschillin.salah.store.MasjidSelection
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Each action captures the specific saved masjid, including the years the owner saw. */
internal class MasjidsPane(private val activity: MainActivity, private val state: MasjidSelection) {
    private val full = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val accent = SalahPalette.primary(activity)
    private val ink = SalahPalette.onSurface(activity)
    private val muted = SalahPalette.muted(activity)
    private val date = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density + .5f).toInt()
    private fun params(top: Int = 0) = LinearLayout.LayoutParams(full, wrap).apply { topMargin = dp(top) }
    private fun column(inset: Int) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(inset), dp(inset), dp(inset), dp(inset))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun view(): View {
        val scroll = object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val inset = ((View.MeasureSpec.getSize(widthMeasureSpec) - dp(640)) / 2).coerceAtLeast(0)
                if (paddingLeft != inset) setPadding(inset, 0, inset, 0)
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }
        val page = column(16)
        scroll.addView(page)
        page.addView(label("Today, Timetable and widgets that follow the app use the active masjid.", 15f, muted))
        page.addView(SalahPalette.button(activity, "Add masjid", true, activity::chooseMasjidPdf), params(12))
        for (masjid in state.all.sortedByDescending { it == state.primary }) {
            val active = state.active == masjid
            val primary = state.primary == masjid
            val card = column(16)
            card.background = MaterialShapeDrawable(ShapeAppearanceModel.builder()
                .setAllCornerSizes(dp(18).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(SalahPalette.container(activity))
                if (active) setStroke(dp(1).toFloat(), accent)
            }
            val role = if (primary) "Primary" else "Secondary"
            card.addView(label(if (active) "$role · In use" else role, 14f, if (active) accent else muted, true))
            card.addView(label(masjid.name, 20f, ink, true), params(4))
            card.addView(label("${masjid.zone.id} · ${masjid.sources.keys.joinToString()}", 14f, muted), params(4))
            if (active && state.returnAt != null) {
                val end = checkNotNull(state.lastHolidayDay)
                card.addView(label("Holiday through ${end.format(date)}. Returns to ${state.primary.name} at local midnight.",
                    15f, ink), params(8))
            }
            fun action(title: String, click: () -> Unit) {
                card.addView(SalahPalette.button(activity, title, false, click).apply {
                    contentDescription = "$title · ${masjid.name}"
                }, params(8))
            }
            if (!active) {
                action(if (primary) "Return to primary" else "Use this masjid") { activity.selectMasjid(masjid) }
            }
            if (!primary) {
                action(if (active && state.returnAt != null) "Change last day" else "Holiday mode") {
                    chooseLastDay(masjid)
                }
                action("More options") { options(masjid) }
            }
            page.addView(card, params(16))
        }
        page.addView(label("Use Add another year under Approved timetable to keep earlier years for the active masjid.",
            14f, muted), params(16))
        return scroll
    }

    private fun chooseLastDay(masjid: Masjid) {
        val today = LocalDate.now(masjid.zone)
        val start = state.lastHolidayDay?.takeIf { masjid == state.active && !it.isBefore(today) } ?: today
        val picker = DatePickerDialog(activity, { _, year, month, day ->
            val last = LocalDate.of(year, month + 1, day)
            MaterialAlertDialogBuilder(activity)
                .setTitle("Start holiday mode?")
                .setMessage("Use ${masjid.name} through ${last.format(date)}. Return to ${state.primary.name} " +
                    "at midnight on ${last.plusDays(1).format(date)} (${masjid.zone.id}). " +
                    "Dates missing from the selected timetable stay unavailable.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use for holiday") { _, _ -> activity.selectMasjid(masjid, lastDay = last) }
                .show()
        }, start.year, start.monthValue - 1, start.dayOfMonth)
        // DatePicker interprets its bounds in the phone zone. The chosen day belongs to the masjid.
        picker.datePicker.minDate = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        picker.setTitle("Last day at ${masjid.name}")
        picker.show()
    }

    private fun options(masjid: Masjid) {
        val actions = listOf("Make primary", "Remove masjid")
        MaterialAlertDialogBuilder(activity).setTitle(masjid.name)
            .setItems(actions.toTypedArray()) { _, which ->
                val remove = which == 1
                val explanation = if (remove)
                    "Delete ${masjid.name} and its saved years (${masjid.sources.keys.joinToString()})? " +
                        "Widgets fixed to this masjid will need a new selection. Other masjids and original PDFs are kept."
                else "Use ${masjid.name} now and for your renewal reminder. ${state.primary.name} stays saved as a secondary masjid. Any holiday will end."
                MaterialAlertDialogBuilder(activity)
                    .setTitle(actions[which])
                    .setMessage(explanation)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(if (remove) "Remove" else "Make primary") { _, _ ->
                        if (remove) activity.removeMasjid(masjid) else activity.selectMasjid(masjid, primary = true)
                    }.show()
            }.setNegativeButton("Cancel", null).show()
    }
}
