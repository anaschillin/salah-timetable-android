package io.github.anaschillin.salah.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.MosqueWidgetModel
import io.github.anaschillin.salah.core.WidgetLayoutPolicy
import io.github.anaschillin.salah.core.WidgetSnapshot
import io.github.anaschillin.salah.ui.SalahPalette

/** My Mosque: native text/controls and a bounded, aligned ordinal rail bitmap.
 * The positions identify prayer columns, not a wall-clock scale. */
internal object TimelineWidgetRenderer {
    private val columns = intArrayOf(R.id.mosque_column_0, R.id.mosque_column_1, R.id.mosque_column_2,
        R.id.mosque_column_3, R.id.mosque_column_4)
    private val names = intArrayOf(R.id.mosque_name_0, R.id.mosque_name_1, R.id.mosque_name_2,
        R.id.mosque_name_3, R.id.mosque_name_4)
    private val begins = intArrayOf(R.id.mosque_begin_0, R.id.mosque_begin_1, R.id.mosque_begin_2,
        R.id.mosque_begin_3, R.id.mosque_begin_4)
    private val jamaats = intArrayOf(R.id.mosque_jamaat_0, R.id.mosque_jamaat_1, R.id.mosque_jamaat_2,
        R.id.mosque_jamaat_3, R.id.mosque_jamaat_4)
    private val rails = intArrayOf(R.id.mosque_rail_full, R.id.mosque_rail_short, R.id.mosque_rail_tiny)

    fun views(context: Context, snapshot: WidgetSnapshot, widthDp: Int, heightDp: Int,
        appearance: WidgetAppearance): RemoteViews {
        val width = widthDp.takeIf { it > 0 } ?: 360
        val height = heightDp.takeIf { it > 0 } ?: 235
        val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
        val jamaatFocus = appearance.stripContent != WidgetAppearance.StripContent.BEGINNING
        val showBeginning = appearance.stripContent != WidgetAppearance.StripContent.JAMAAT
        val timeline = appearance.timelineStyle == WidgetAppearance.TimelineStyle.TIMELINE
        val data = snapshot.mosqueWidget?.let { if (jamaatFocus) it.jamaat else it.beginning }
        val healthy = data?.valid == true && !snapshot.stale && snapshot.status.isEmpty()
        val plan = WidgetLayoutPolicy.mosque(width, height, both, timeline)
        val w = (width - 2 * plan.horizontalInset).coerceAtLeast(1).toFloat()
        val headerWidth = (w - if (plan.refresh) 48f else 0f).coerceAtLeast(1f)
        val baseColors = WidgetColors.resolve(context, appearance.theme)
        val midnight = appearance.theme == WidgetAppearance.Theme.MIDNIGHT ||
            appearance.theme == WidgetAppearance.Theme.INHERIT &&
                SalahPalette.selectedTheme(context) == SalahPalette.Theme.MIDNIGHT
        val colors = if (midnight) baseColors.copy(
            ink = context.getColor(R.color.mosque_widget_ink),
            muted = context.getColor(R.color.mosque_widget_muted),
            accent = context.getColor(R.color.mosque_widget_gold),
            highlightBackground = R.drawable.widget_mosque_highlight,
            highlightColor = context.getColor(R.color.mosque_widget_selection)) else baseColors
        val track = if (midnight) context.getColor(R.color.mosque_widget_track) else colors.muted
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        fun fit(text: CharSequence, wd: Float, hd: Float, cap: Int, medium: Boolean = false,
            lines: Int = 1, min: Int = 10) =
            WidgetUpdater.fitSp(context, text, wd, hd, cap, medium, lines, appearance.typography, min)
        // A lower nominal sp at large system font scale can still be physically
        // larger than 10dp. Keep the grid when the measured glyphs fit, rather
        // than dropping it solely because the nominal size had to step down.
        // fitSp returns 7 as its failure sentinel, so never accept that value.
        fun legible(sp: Float): Boolean = sp > 7f &&
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / density >= 10f
        fun coloredHeadline(d: MosqueWidgetModel.Display): CharSequence = SpannableString(d.headline).apply {
            val time = d.next?.time(jamaatFocus).orEmpty()
            if (time.isNotEmpty()) setSpan(ForegroundColorSpan(colors.accent),
                length - time.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val headline = if (healthy) coloredHeadline(data!!) else "Timetable out of date. Tap refresh."
        val subline = if (healthy && both) data!!.subline else ""
        val stamp = if (healthy) "As of ${data!!.sampleTime}" else
            snapshot.updated.takeIf { it.isNotBlank() }?.let { "As of $it" }.orEmpty()
        // A future timetable date is explicitly qualified, not mistaken for
        // the last refresh date. Compact placements keep the short date.
        val fullStamp = stamp + if (data?.tomorrow == true && healthy) "\n${data.dateLabel} times" else ""
        val compactStamp = stamp + if (data?.tomorrow == true && healthy) " · ${data.dateLabel.substringAfter(' ')} times" else ""
        var grid = healthy && plan.grid
        val cellWidth = ((w - plan.labelColumn) / 5f).coerceAtLeast(1f)
        val nameSp = if (healthy) data!!.cells.minOf { fit(it.name, cellWidth - 2, 20f, 12) } else 10f
        val timeSp = if (healthy) data!!.cells.minOf { cell ->
            listOfNotNull(if (showBeginning) fit(cell.beginning, cellWidth - 2, 20f, 14) else null,
                if (jamaatFocus) fit(cell.jamaat, cellWidth - 2, 20f, 14, true) else null).min()
        } else 10f
        val rowLabelSp = minOf(fit("Begins", 44f, 20f, 11), fit("Jamaat", 44f, 20f, 11))
        grid = grid && legible(nameSp) && legible(timeSp) && legible(rowLabelSp)
        val railWidth = (w - if (grid) plan.labelColumn else 0).coerceAtLeast(1f)
        val gapText = if (healthy) data!!.gapLabels.mapIndexed { i, gap ->
            if (i == data.nextIndex && appearance.showCountdown) data.countdown else gap
        } else emptyList()
        val gapSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
            (11f * appearance.typography.factor).coerceAtLeast(10f), metrics) / density
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = gapSize; typeface = Typeface.DEFAULT }
        val gapFits = grid && plan.railHeight == 30 && context.resources.configuration.fontScale < 1.25f &&
            gapText.indices.all { i ->
                val length = if (i == 0) railWidth / 10f else railWidth / 5f
                gapText[i]?.let { labelPaint.measureText(it) <= length - 2 } ?: true
            }
        val railHeight = if (plan.railHeight == 30 && !gapFits) 14 else plan.railHeight
        val full = healthy && plan.full
        val compactSub = healthy && both
        // Fit the three compact text roles inside the same accessible action
        // row. If the system font or a future date needs more room, omit only
        // optional progress/extra grid first and preserve the essential text.
        val compactStampText = if (legible(fit(compactStamp, headerWidth, 14f, 11))) compactStamp
            else if (data?.tomorrow == true && healthy) "$stamp · ${data.dateLabel.substringAfter(' ')}" else stamp
        val compactStampSize = fit(compactStampText, headerWidth, 14f, 11)
        val subBudget = if (compactSub) 15f else 0f
        val stampBudget = if (compactStampText.isNotEmpty()) 14f else 0f
        val compactHeroBudget = (plan.headerHeight - subBudget - stampBudget).coerceAtLeast(16f)
        val compactHeroSize = fit(headline, headerWidth, compactHeroBudget, 24, true,
            lines = if (healthy) 1 else 2)
        val compactSubSize = fit(subline, headerWidth, 15f, 13)
        val compactContentFits = legible(compactHeroSize) && (!compactSub || legible(compactSubSize)) &&
            (compactStampText.isEmpty() || legible(compactStampSize))
        val showRail = healthy && timeline && railHeight > 0 && (full || compactContentFits)

        return RemoteViews(context.packageName, R.layout.widget_timeline).apply {
            fun visible(id: Int, yes: Boolean) = setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)
            fun font(id: Int, sp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)
            fun text(id: Int, value: CharSequence, color: Int, size: Float) {
                setTextViewText(id, value); setTextColor(id, color); font(id, size)
            }
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            setViewPadding(R.id.widget_body, (plan.horizontalInset * density).toInt(),
                (plan.verticalInset * density).toInt(), (plan.horizontalInset * density).toInt(),
                (plan.verticalInset * density).toInt())
            visible(R.id.widget_refresh, plan.refresh)
            setTextColor(R.id.widget_refresh, colors.accent)
            visible(R.id.mosque_full_header, full)
            visible(R.id.mosque_space_one, full)
            visible(R.id.mosque_space_two, full)
            visible(R.id.mosque_space_three, full)
            visible(R.id.mosque_compact_header, !full)
            visible(R.id.mosque_full_headline, full)
            visible(R.id.mosque_full_subline, full && both)
            visible(R.id.mosque_compact_subline, !full && compactSub && compactContentFits)
            visible(R.id.mosque_compact_stamp, !full && compactStampText.isNotEmpty() && compactContentFits)
            visible(R.id.mosque_rail, showRail)
            rails.forEach { visible(it, false) }
            visible(R.id.mosque_grid, grid && (full || compactContentFits))
            visible(R.id.mosque_rail_inset, grid)
            if (full) {
                val stampWidth = if (appearance.showMosque) headerWidth * .58f else headerWidth
                text(R.id.widget_mosque, if (appearance.showMosque) snapshot.mosque else "", colors.ink, 12f)
                text(R.id.mosque_full_stamp, fullStamp, colors.muted, fit(fullStamp, stampWidth, 42f, 11, lines = 2))
                text(R.id.mosque_full_headline, headline, colors.ink, fit(headline, w, 32f, 24, true))
                text(R.id.mosque_full_subline, subline, colors.muted, fit(subline, w, 18f, 13))
            } else if (compactContentFits) {
                text(R.id.mosque_compact_headline, headline, colors.ink, compactHeroSize)
                text(R.id.mosque_compact_subline, subline, colors.muted, compactSubSize)
                text(R.id.mosque_compact_stamp, compactStampText, colors.muted, compactStampSize)
                setContentDescription(R.id.mosque_compact_stamp, fullStamp)
            } else {
                // Extremely small or large-font host: retain the required
                // actual next times and date in an explicit readable summary.
                val summary = if (healthy) headline.toString() + (if (both) "\n$subline" else "") +
                    (if (data!!.tomorrow) " · ${data.dateLabel}" else "") else headline.toString()
                val summarySize = fit(summary, headerWidth, plan.headerHeight, 16, lines = 2)
                text(R.id.mosque_compact_headline,
                    if (legible(summarySize)) summary else "Open app for prayer times", colors.ink,
                    if (legible(summarySize)) summarySize else fit("Open app for prayer times", headerWidth, plan.headerHeight, 14, lines = 2))
                setContentDescription(R.id.mosque_compact_headline, "$summary. $fullStamp")
            }
            if (healthy) {
                val d = data!!
                val focus = if (jamaatFocus) "Jamaat" else "Beginning"
                val detail = d.cells.joinToString("; ") { cell ->
                    "${cell.name}: " + listOfNotNull(
                        if (showBeginning) "Begins ${cell.beginning}" else null,
                        if (jamaatFocus) "Jamaat ${cell.jamaat}" else null).joinToString(", ")
                }
                val desc = "${d.dateLabel}. Next $focus: ${d.headline}. " +
                    (if (appearance.showCountdown) "Estimated time left ${d.countdown}. " else "") +
                    "$detail. Equal prayer positions, not clock scale. Progress within current interval. $fullStamp."
                setContentDescription(R.id.widget_body, desc)
                if (showRail) {
                    val id = when (railHeight) { 30 -> R.id.mosque_rail_full; 14 -> R.id.mosque_rail_short; else -> R.id.mosque_rail_tiny }
                    visible(id, true)
                    setImageViewBitmap(id, railBitmap(railWidth, railHeight, d, gapText,
                        if (gapFits) gapSize else null, colors, track))
                    setContentDescription(id, desc)
                }
                if (grid) {
                    text(R.id.mosque_begin_labels, "Begins", colors.muted, rowLabelSp)
                    text(R.id.mosque_jamaat_labels, "Jamaat", colors.muted, rowLabelSp)
                    visible(R.id.mosque_begin_labels, showBeginning)
                    visible(R.id.mosque_jamaat_labels, jamaatFocus)
                    for (i in columns.indices) {
                        val cell = d.cells[i]
                        val selected = i == d.nextIndex
                        val elapsed = cell.at(jamaatFocus)?.let { !it.isAfter(d.now) } == true
                        val nameColor = if (selected) colors.accent else if (elapsed && appearance.dimPast) colors.past else colors.ink
                        fun valueColor(isJamaat: Boolean): Int = when {
                            selected && isJamaat == jamaatFocus -> colors.accent
                            cell.at(isJamaat)?.let { !it.isAfter(d.now) } == true && appearance.dimPast -> colors.past
                            isJamaat -> colors.ink
                            else -> colors.muted
                        }
                        setInt(columns[i], "setBackgroundResource",
                            if (selected && !timeline) colors.highlightBackground else 0)
                        text(names[i], cell.name, nameColor, nameSp)
                        text(begins[i], cell.beginning, valueColor(false), timeSp)
                        text(jamaats[i], cell.jamaat, valueColor(true), timeSp)
                        visible(begins[i], showBeginning)
                        visible(jamaats[i], jamaatFocus)
                        setContentDescription(names[i], cell.name + if (selected) ", next $focus" else "")
                        setContentDescription(begins[i], "${cell.name} begins ${cell.beginning}")
                        setContentDescription(jamaats[i], "${cell.name} Jamaat ${cell.jamaat}")
                    }
                }
            } else setContentDescription(R.id.widget_body, "${headline}. $fullStamp")
            WidgetUpdater.attachActions(context, this, PrayerTimelineWidget::class.java)
        }
    }

    /** Draw centers from the very same equal column geometry as the native
     * LinearLayouts. The bounded image is scaled to the real host width. */
    private fun railBitmap(widthDp: Float, heightDp: Int, data: MosqueWidgetModel.Display,
        gaps: List<String?>, gapSize: Float?, colors: WidgetColors, track: Int): Bitmap {
        val width = (widthDp * 2).toInt().coerceIn(24, 640)
        val height = heightDp * 2
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.scale(width / widthDp, height.toFloat() / heightDp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val step = widthDp / 5f
        fun x(i: Int) = (i + .5f) * step
        val middle = if (heightDp == 30) 22f else heightDp / 2f
        val radius = if (heightDp == 8) 2.5f else 4.5f
        val dot = if (heightDp == 8) 1.5f else 2.8f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (heightDp == 8) 1f else 1.5f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = track
        val left = if (heightDp == 8) 2f else 3.5f
        c.drawLine(left, middle, x(4), middle, paint)
        val index = data.nextIndex
        if (index != null && data.progress != null) {
            val start = if (index == 0) left else x(index - 1)
            val now = start + (x(index) - start) * data.progress
            paint.color = colors.accent
            c.drawLine(start, middle, now, middle, paint)
            paint.style = Paint.Style.FILL
            c.drawCircle(now, middle, if (heightDp == 8) 1.6f else 3f, paint)
        }
        for (i in data.cells.indices) {
            val known = data.cells[i].at(data.jamaatFocus) != null
            if (i == index) {
                paint.style = Paint.Style.FILL; paint.color = colors.backgroundColor
                c.drawCircle(x(i), middle, radius + .7f, paint)
                paint.style = Paint.Style.STROKE; paint.color = colors.accent
                c.drawCircle(x(i), middle, radius, paint)
            } else {
                paint.style = if (known) Paint.Style.FILL else Paint.Style.STROKE
                paint.color = if (known) colors.ink else track
                c.drawCircle(x(i), middle, dot, paint)
            }
        }
        if (gapSize != null) {
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = gapSize
            paint.typeface = Typeface.DEFAULT
            val baseline = 2f - paint.fontMetrics.ascent
            for (i in gaps.indices) {
                val label = gaps[i] ?: continue
                paint.color = if (i == index && label == data.countdown) colors.accent else colors.muted
                val start = if (i == 0) 0f else x(i - 1)
                c.drawText(label, (start + x(i)) / 2f, baseline, paint)
            }
        }
        return bitmap
    }
}
