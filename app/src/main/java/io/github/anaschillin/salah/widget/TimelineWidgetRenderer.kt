package io.github.anaschillin.salah.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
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
    private val rails = intArrayOf(R.id.mosque_rail_full, R.id.mosque_rail_medium, R.id.mosque_rail_short, R.id.mosque_rail_tiny)

    private val rows = intArrayOf(R.id.mosque_row_0, R.id.mosque_row_1, R.id.mosque_row_2,
        R.id.mosque_row_3, R.id.mosque_row_4)
    private val rowNames = intArrayOf(R.id.mosque_row_name_0, R.id.mosque_row_name_1, R.id.mosque_row_name_2,
        R.id.mosque_row_name_3, R.id.mosque_row_name_4)
    private val rowBegins = intArrayOf(R.id.mosque_row_begin_0, R.id.mosque_row_begin_1, R.id.mosque_row_begin_2,
        R.id.mosque_row_begin_3, R.id.mosque_row_begin_4)
    private val rowJamaats = intArrayOf(R.id.mosque_row_jamaat_0, R.id.mosque_row_jamaat_1, R.id.mosque_row_jamaat_2,
        R.id.mosque_row_jamaat_3, R.id.mosque_row_jamaat_4)

    private fun prominent(value: String, enabled: Boolean): CharSequence =
        if (!enabled) value else SpannableString(value).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    // TextView.setHeight is a RemoteViews-supported setter, and works on the
    // minimum SDK too. wrap_content + weight lets smaller actual hosts shrink
    // the intrinsic rows, instead of stretching a coloured slab when roomy.
    private fun RemoteViews.rowHeight(id: Int, dp: Float, density: Float) =
        setInt(id, "setHeight", (dp * density).toInt().coerceAtLeast(1))

    fun views(context: Context, snapshot: WidgetSnapshot, widthDp: Int, heightDp: Int,
        appearance: WidgetAppearance): RemoteViews {
        val width = widthDp.takeIf { it > 0 } ?: 360
        val height = heightDp.takeIf { it > 0 } ?: 235
        val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
        val jamaatFocus = appearance.stripContent != WidgetAppearance.StripContent.BEGINNING
        val showBeginning = appearance.stripContent != WidgetAppearance.StripContent.JAMAAT
        val data = snapshot.mosqueWidget?.let { if (jamaatFocus) it.jamaat else it.beginning }
        val healthy = data?.valid == true && !snapshot.stale && snapshot.status.isEmpty()
        val base = WidgetTiming.base(context, if (jamaatFocus) snapshot.jamaatTarget else snapshot.beginningTarget,
            healthy && appearance.showCountdown)
        val plan = WidgetLayoutPolicy.mosque(width, height, both)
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
        if (WidgetLayoutPolicy.mosqueShort(height)) {
            return shortViews(context, snapshot, width, height, appearance,
                data?.takeIf { healthy }, colors, track, base)
        }
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        // Readability is a physical dp floor, NOT a nominal sp floor or a
        // maximum preference. At small system font scale, raise the nominal
        // preferred minimum before measuring instead of deleting all rows.
        fun physical(sp: Float) =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / density
        fun minimumSp(dp: Int) = (8..64).firstOrNull { physical(it.toFloat()) >= dp } ?: 64
        fun fit(text: CharSequence, wd: Float, hd: Float, cap: Int, medium: Boolean = false,
            lines: Int = 1, min: Int = 10) =
            WidgetUpdater.fitSp(context, text, wd, hd, cap, medium, lines, appearance.typography, minimumSp(min))
        fun legible(sp: Float, min: Int = 10): Boolean = sp > 7f && physical(sp) >= min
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
        val cellWidth = ((w - plan.labelColumn) / 5f).coerceAtLeast(1f)
        val cells = data?.cells.orEmpty()
        fun shortName(name: String) = when (name) {
            "Maghrib" -> "Magh."
            "Jumu'ah" -> "Jum."
            else -> name
        }
        val medium = WidgetLayoutPolicy.mosqueMedium(width, height)
        // Restrict this polish to the wide, two-row launcher geometry. The
        // narrow reflow, 130dp minimum, short strip and full layout stay intact.
        val polishedMedium = medium && width >= 280 && height >= 150
        val gridRailWidth = (w - plan.labelColumn).coerceAtLeast(1f)
        // The rail contains only published intervals. Remaining time belongs to a live host clock.
        val gapText = if (healthy) data!!.gapLabels else emptyList()
        val gapSize = maxOf(10f, physical(11f * appearance.typography.factor))
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = gapSize; typeface = Typeface.DEFAULT }
        val gapCandidateFits = healthy && plan.grid && plan.railHeight == 24 &&
            context.resources.configuration.fontScale < 1.25f && gapText.indices.all { i ->
                val length = if (i == 0) gridRailWidth / 10f else gridRailWidth / 5f
                gapText[i]?.let { labelPaint.measureText(it) <= length - 2 } ?: true
            }
        // A 22dp rail uses a tighter top inset for ordinary labels. Keep the
        // full rail when larger glyph metrics need room above the markers.
        val labeledRailHeight = if (polishedMedium &&
            labelPaint.fontMetrics.descent - labelPaint.fontMetrics.ascent <= 15.5f) 22 else 24
        val chosenGridRail = when {
            gapCandidateFits -> labeledRailHeight
            plan.railHeight >= 14 -> 14
            else -> plan.railHeight
        }
        // Reuse the exact rail budget when gap labels cannot fit, instead of
        // leaving their unused height blank. Other representations retain their
        // prior conservative geometry.
        val railBudget = if (polishedMedium) chosenGridRail else plan.railHeight
        val tableRows = WidgetLayoutPolicy.mosqueGridRows(
            plan.bodyHeight - plan.headerHeight - railBudget, both, medium,
            wideMedium = medium && height >= 220, polishedMedium = polishedMedium)
        val nameHeight = tableRows.name
        val timeHeight = tableRows.time
        val nameCap = if (polishedMedium && nameHeight >= 20f) 18 else if (nameHeight >= 20f) 16 else 14
        val timeCap = if (polishedMedium) (if (both) 24 else 30)
            else if (medium) (if (both) 22 else 27) else if (both) 20 else 25
        val nameMin = if (nameHeight >= 18f) 12 else 10
        val timeMin = if (timeHeight >= 24f && cellWidth >= 45f)
            (if (polishedMedium) (if (both) 17 else 19) else if (medium) 16 else 15) else 12
        val columnNames = cells.map { cell ->
            if (legible(fit(cell.name, cellWidth - 3, nameHeight, nameCap, min = nameMin))) cell.name else shortName(cell.name)
        }
        val nameSp = columnNames.minOfOrNull { fit(it, cellWidth - 3, nameHeight, nameCap, min = nameMin) } ?: 10f
        fun timesSp(width: Float, height: Float, cap: Int, min: Int = 11) = cells.minOfOrNull { cell ->
            listOfNotNull(if (showBeginning) fit(cell.beginning, width, height, cap, !both, min = min) else null,
                if (jamaatFocus) fit(cell.jamaat, width, height, cap, true, min = min) else null).min()
        } ?: 11f
        val timeSp = timesSp(cellWidth - 5, timeHeight, timeCap, timeMin)
        fun label(text: String, short: String): String =
            if (legible(fit(text, plan.labelColumn.toFloat(), timeHeight, 12))) text else short
        val beginLabel = label("Begins", "Beg.")
        val jamaatLabel = label("Jamaat", "Jam.")
        val rowLabelSp = minOf(fit(beginLabel, plan.labelColumn.toFloat(), timeHeight, 12),
            fit(jamaatLabel, plan.labelColumn.toFloat(), timeHeight, 12))
        val grid = healthy && plan.grid && legible(nameSp) && legible(timeSp, 11) && legible(rowLabelSp)

        // A roomy host MUST have a timetable, even when one of the five
        // horizontal cells is too narrow. Reflow to a native vertical table
        // with wide name/time slots; do not throw away the requested data.
        val rowNameWidth = w * (if (both) .4f else 4f / 7f)
        val rowTimeWidth = w * (if (both) .3f else 3f / 7f)
        // One aligned rail-caption row plus the table header and five prayers.
        val verticalRowHeight = ((plan.bodyHeight - plan.headerHeight - 14) / 7f).coerceAtLeast(1f)
        val verticalNameSp = cells.minOfOrNull { fit(it.name, rowNameWidth - 4, verticalRowHeight, 14) } ?: 10f
        val verticalTimeSp = timesSp(rowTimeWidth - 4, verticalRowHeight, 16)
        val verticalLabelSp = minOf(fit("Begins", rowTimeWidth - 3, verticalRowHeight, 11),
            fit("Jamaat", rowTimeWidth - 3, verticalRowHeight, 11))
        val railNames = cells.map { shortName(it.name) }
        val railNameSp = railNames.minOfOrNull { fit(it, w / 5 - 2, verticalRowHeight, 11) } ?: 10f
        val rowTable = healthy && !grid && width >= 180 && verticalRowHeight >= 18 &&
            legible(verticalNameSp) && legible(verticalTimeSp, 11) && legible(verticalLabelSp) && legible(railNameSp)
        val railCaptions = rowTable
        val railWidth = (w - if (grid) plan.labelColumn else 0).coerceAtLeast(1f)
        val gapFits = grid && gapCandidateFits
        val railHeight = when {
            gapFits -> labeledRailHeight
            plan.railHeight >= 14 -> 14
            else -> plan.railHeight
        }
        val tableVisible = grid || rowTable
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
        // An unlabeled rail is not useful when neither a grid nor labeled
        // vertical reflow fits. Only the genuine next-time fallback has a hero.
        val showRail = healthy && (grid || railCaptions) && railHeight > 0
        val resizeHint = healthy && !tableVisible && plan.bodyHeight >= plan.headerHeight + 18

        val topAligned = medium && grid
        // A distinct native layout ID means a host switching between a tall
        // and a medium size inflates the appropriate root rather than relying
        // on mutable gravity being reapplied to a recycled full-size view.
        return RemoteViews(context.packageName,
            if (topAligned) R.layout.widget_timeline_medium else R.layout.widget_timeline).apply {
            fun visible(id: Int, yes: Boolean) = setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)
            fun font(id: Int, sp: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)
            fun text(id: Int, value: CharSequence, color: Int, size: Float) {
                setTextViewText(id, value); setTextColor(id, color); font(id, size)
            }
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            setViewPadding(R.id.widget_body, (plan.horizontalInset * density).toInt(),
                (plan.verticalInset * density).toInt(), (plan.horizontalInset * density).toInt(),
                (plan.verticalInset * density).toInt())
            // Only the roomy medium grid needs the top-biased metadata. Reset
            // all mutable properties on reapply so full/fallback stays centred.
            // Tomorrow can have a two-line timestamp/date. Its header uses
            // the full accessible action height, not an extra top inset that
            // can clip the second line inside a weighted native LinearLayout.
            val compactHeaderInset = topAligned && data?.tomorrow != true
            val headerGravity = if (compactHeaderInset) Gravity.TOP else Gravity.CENTER_VERTICAL
            // Move the visible single-line header closer to the timeline
            // within its unchanged 48dp action row, not by shrinking the hit area.
            val metadataInset = if (compactHeaderInset) (if (polishedMedium) 10 else 6) else 0
            val refreshInset = if (compactHeaderInset && snapshot.coverage == null) (if (polishedMedium) 8 else 4) else 0
            setInt(R.id.mosque_header, "setGravity", headerGravity or Gravity.START)
            setInt(R.id.mosque_full_header, "setGravity", headerGravity or Gravity.START)
            setViewPadding(R.id.mosque_full_header, 0, (metadataInset * density).toInt(), 0, 0)
            setInt(R.id.widget_refresh, "setGravity", headerGravity or Gravity.CENTER_HORIZONTAL)
            setViewPadding(R.id.widget_refresh, 0, (refreshInset * density).toInt(), 0, 0)
            visible(R.id.widget_refresh, plan.refresh)
            WidgetCoverage.refreshLabel(this, snapshot.coverage)
            setTextColor(R.id.widget_refresh, colors.accent)
            val clockSp = fit(WidgetTiming.SAMPLE, headerWidth * .58f, 17f, 13)
            val showClock = tableVisible && base != null && legible(clockSp)
            WidgetTiming.bind(this, R.id.mosque_full_clock, base?.takeIf { showClock })
            setTextColor(R.id.mosque_full_clock, colors.accent)
            font(R.id.mosque_full_clock, clockSp)
            visible(R.id.mosque_full_header, tableVisible)
            visible(R.id.mosque_compact_header, !tableVisible)
            visible(R.id.mosque_compact_subline, !tableVisible && compactSub && compactContentFits)
            visible(R.id.mosque_compact_stamp, !tableVisible && compactStampText.isNotEmpty() && compactContentFits)
            visible(R.id.mosque_rail, showRail)
            rails.forEach { visible(it, false) }
            visible(R.id.mosque_grid, grid || railCaptions)
            visible(R.id.mosque_label_column, grid)
            visible(R.id.mosque_rail_inset, grid)
            visible(R.id.mosque_rows, rowTable)
            visible(R.id.mosque_resize_hint, resizeHint)
            if (resizeHint) text(R.id.mosque_resize_hint, "Enlarge for all prayer times", colors.muted,
                fit("Enlarge for all prayer times", w, 18f, 12))
            if (tableVisible) {
                // Metadata only: the selected prayer and exact time(s) are
                // already legible in the highlighted column or table row.
                val stampWidth = if (appearance.showMosque) headerWidth * .58f else headerWidth
                val candidateStamps = if (data?.tomorrow == true) listOf(fullStamp,
                    "${data.dateLabel.substringAfter(' ')} times", data.dateLabel.substringAfter(' '))
                    else listOf(stamp)
                val stampHeight = if (showClock && data?.tomorrow == true) 28f
                    else if (showClock) 20f else if (compactHeaderInset && polishedMedium) 38f else 42f
                val visibleStamp = candidateStamps.firstOrNull { legible(fit(it, stampWidth, stampHeight, 12, lines = 2, min = 10)) }
                    ?: candidateStamps.last()
                text(R.id.widget_mosque, if (appearance.showMosque) snapshot.mosque else "", colors.ink,
                    fit(snapshot.mosque, headerWidth * .42f, 30f, if (compactHeaderInset) 16 else 15, min = if (compactHeaderInset) 13 else 12))
                visible(R.id.widget_mosque, appearance.showMosque)
                text(R.id.mosque_full_stamp, visibleStamp, colors.muted,
                    fit(visibleStamp, stampWidth, stampHeight, 12, lines = 2, min = 10))
                setContentDescription(R.id.mosque_full_stamp, fullStamp)
            } else if (compactContentFits) {
                text(R.id.mosque_compact_headline, headline, colors.ink, compactHeroSize)
                text(R.id.mosque_compact_subline, subline, colors.ink, compactSubSize)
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
                    "$detail. Equal prayer positions, not clock scale. Progress within current interval. $fullStamp."
                setContentDescription(R.id.widget_body, desc)
                if (showRail) {
                    val id = when (railHeight) { 24 -> R.id.mosque_rail_full; 22 -> R.id.mosque_rail_medium; 14 -> R.id.mosque_rail_short; else -> R.id.mosque_rail_tiny }
                    visible(id, true)
                    setImageViewBitmap(id, railBitmap(railWidth, railHeight, d, gapText,
                        if (gapFits) gapSize else null, colors, track, prominent = medium && grid))
                    setContentDescription(id, desc)
                }
                fun nameColor(i: Int): Int {
                    val cell = d.cells[i]
                    val elapsed = cell.at(jamaatFocus)?.let { !it.isAfter(d.now) } == true
                    return when {
                        i == d.nextIndex -> colors.accent
                        elapsed && appearance.dimPast -> colors.past
                        else -> colors.ink
                    }
                }
                fun valueColor(i: Int, isJamaat: Boolean): Int = when {
                    i == d.nextIndex && isJamaat == jamaatFocus -> colors.accent
                    d.cells[i].at(isJamaat)?.let { !it.isAfter(d.now) } == true && appearance.dimPast -> colors.past
                    isJamaat || !jamaatFocus -> colors.ink
                    else -> colors.muted
                }
                if (grid || railCaptions) {
                    val captionHeight = if (grid) nameHeight else verticalRowHeight
                    rowHeight(R.id.mosque_name_labels, captionHeight, density)
                    rowHeight(R.id.mosque_begin_labels, timeHeight, density)
                    rowHeight(R.id.mosque_jamaat_labels, timeHeight, density)
                    text(R.id.mosque_begin_labels, beginLabel, colors.muted, rowLabelSp)
                    text(R.id.mosque_jamaat_labels, jamaatLabel, colors.muted, rowLabelSp)
                    setContentDescription(R.id.mosque_begin_labels, "Beginning")
                    setContentDescription(R.id.mosque_jamaat_labels, "Jamaat")
                    visible(R.id.mosque_begin_labels, grid && showBeginning)
                    visible(R.id.mosque_jamaat_labels, grid && jamaatFocus)
                    for (i in columns.indices) {
                        val cell = d.cells[i]
                        val selected = i == d.nextIndex
                        setInt(columns[i], "setBackgroundResource",
                            if (selected && grid) colors.highlightBackground else 0)
                        rowHeight(names[i], captionHeight, density)
                        rowHeight(begins[i], timeHeight, density)
                        rowHeight(jamaats[i], timeHeight, density)
                        text(names[i], if (grid) columnNames[i] else railNames[i], nameColor(i),
                            if (grid) nameSp else railNameSp)
                        text(begins[i], prominent(cell.beginning, !both), valueColor(i, false), timeSp)
                        text(jamaats[i], cell.jamaat, valueColor(i, true), timeSp)
                        visible(begins[i], grid && showBeginning)
                        visible(jamaats[i], grid && jamaatFocus)
                        setContentDescription(names[i], cell.name + if (selected) ", next $focus" else "")
                        setContentDescription(begins[i], "${cell.name} begins ${cell.beginning}")
                        setContentDescription(jamaats[i], "${cell.name} Jamaat ${cell.jamaat}")
                    }
                }
                if (rowTable) {
                    text(R.id.mosque_rows_prayer_label, "Prayer", colors.muted, verticalLabelSp)
                    text(R.id.mosque_rows_begin_label, "Begins", colors.muted, verticalLabelSp)
                    text(R.id.mosque_rows_jamaat_label, "Jamaat", colors.muted, verticalLabelSp)
                    visible(R.id.mosque_rows_begin_label, showBeginning)
                    visible(R.id.mosque_rows_jamaat_label, jamaatFocus)
                    for (i in rows.indices) {
                        val cell = d.cells[i]
                        val selected = i == d.nextIndex
                        setInt(rows[i], "setBackgroundResource",
                            if (selected) colors.highlightBackground else 0)
                        text(rowNames[i], cell.name, nameColor(i), verticalNameSp)
                        text(rowBegins[i], prominent(cell.beginning, !both), valueColor(i, false), verticalTimeSp)
                        text(rowJamaats[i], cell.jamaat, valueColor(i, true), verticalTimeSp)
                        visible(rowBegins[i], showBeginning)
                        visible(rowJamaats[i], jamaatFocus)
                        setContentDescription(rowNames[i], cell.name + if (selected) ", next $focus" else "")
                        setContentDescription(rowBegins[i], "${cell.name} begins ${cell.beginning}")
                        setContentDescription(rowJamaats[i], "${cell.name} Jamaat ${cell.jamaat}")
                    }
                }
            } else setContentDescription(R.id.widget_body, "${headline}. $fullStamp")
            WidgetUpdater.attachActions(context, this, PrayerTimelineWidget::class.java)
        }
    }

    /**
     * Dedicated one-row launcher layout. Fit the actual five prayer columns
     * first, with a reserved side action. Do not spend 48dp of vertical
     * space on a redundant hero. Intrinsic rows keep the highlight compact
     * and vertically centred even when the launcher gives a taller view.
     */
    private fun shortViews(context: Context, snapshot: WidgetSnapshot, width: Int, height: Int,
        appearance: WidgetAppearance, data: MosqueWidgetModel.Display?, colors: WidgetColors, track: Int, base: Long?): RemoteViews {
        val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
        val jamaat = appearance.stripContent != WidgetAppearance.StripContent.BEGINNING
        val beginning = appearance.stripContent != WidgetAppearance.StripContent.JAMAAT
        val metrics = context.resources.displayMetrics
        val refresh = height >= 52 && width >= 160
        // Reserve a small width safety margin for host discrepancies; the
        // short row policy independently handles smaller actual heights.
        val contentWidth = (width - 16 - (if (refresh) 48 else 0) - 8).coerceAtLeast(1).toFloat()
        val safeHeight = (height - 8).coerceAtLeast(1).toFloat()
        val tableRows = WidgetLayoutPolicy.mosqueShortRows(height, both)
        val nameHeight = tableRows.name
        val timeHeight = tableRows.time
        val shareRefresh = !both && refresh
        val labelWidth = if (shareRefresh) 48f else 42f
        val labelHeight = if (shareRefresh) 14f else timeHeight
        val contextHeight = if (shareRefresh) 14f else nameHeight
        val railWidth = (contentWidth - if (shareRefresh) 0 else 42).coerceAtLeast(1f)
        val cellWidth = railWidth / 5f
        fun physical(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / metrics.density
        fun fit(text: String, w: Float, h: Float, max: Int, min: Int = 10, bold: Boolean = false, lines: Int = 1): Float {
            val floor = (4..64).firstOrNull { physical(it.toFloat()) >= min } ?: 64
            return WidgetUpdater.fitSp(context, text, w, h, max, bold, lines, appearance.typography, floor,
                fineGrained = true)
        }
        fun legible(sp: Float, min: Int = 10) = sp > 0f && physical(sp) >= min
        val cells = data?.cells.orEmpty()
        val nameCap = if (both) 14 else 16
        val nameMin = if (both) 10 else 12
        val namesShown = cells.map {
            if (legible(fit(it.name, cellWidth - 2, nameHeight, nameCap, nameMin))) it.name
            else when (it.name) { "Maghrib" -> "Magh."; "Jumu'ah" -> "Jum."; else -> it.name }
        }
        val nameSp = namesShown.minOfOrNull { fit(it, cellWidth - 2, nameHeight, nameCap, nameMin) } ?: 7f
        val minimumTime = if (height < 64) 10 else 11
        val preferredTime = if (both) 13 else 17
        val timeCap = if (both) 18 else 25
        val timeSp = cells.minOfOrNull { cell -> listOfNotNull(
            if (beginning) fit(cell.beginning, cellWidth - 2, timeHeight, timeCap, preferredTime, !both) else null,
            if (jamaat) fit(cell.jamaat, cellWidth - 2, timeHeight, timeCap, preferredTime, true) else null
        ).min() } ?: 7f
        val rowLabelSp = minOf(fit("Beg.", labelWidth, labelHeight, 12), fit("Jam.", labelWidth, labelHeight, 12))
        val dateLabel = data?.takeIf { it.tomorrow }?.dateLabel?.substringAfter(' ').orEmpty()
        val contextText = when {
            dateLabel.isNotEmpty() -> if (legible(fit(dateLabel, labelWidth, contextHeight, 11))) dateLabel
                else data!!.date.let { "${it.dayOfMonth}/${it.monthValue}" }
            else -> ""
        }
        val contextSp = fit(contextText, labelWidth, contextHeight, 11)
        val grid = data != null && width >= 240 && nameHeight >= 11 && timeHeight >= 13 &&
            legible(nameSp) && legible(timeSp, minimumTime) && legible(rowLabelSp) &&
            (dateLabel.isEmpty() || legible(contextSp))
        val combinedAction = grid && shareRefresh
        return RemoteViews(context.packageName, if (combinedAction) R.layout.widget_timeline_short_single
            else R.layout.widget_timeline_short).apply {
            fun visible(id: Int, yes: Boolean) = setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)
            fun text(id: Int, value: CharSequence, color: Int, size: Float) {
                setTextViewText(id, value); setTextColor(id, color)
                setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size)
            }
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            visible(R.id.widget_refresh, refresh)
            val warning = snapshot.coverage?.takeUnless { it.ended }
            if (combinedAction) {
                val actionText = warning?.let { "Ends ${it.shortDate}" } ?: "↻"
                text(R.id.mosque_short_refresh_icon, actionText, colors.accent,
                    fit(actionText, 48f, 20f, 18).coerceAtLeast(4f))
                val modeText = if (jamaat) "Jamaat" else "Beginning"
                setContentDescription(R.id.widget_refresh, "Refresh prayer widget · $modeText" +
                    (if (contextText.isNotEmpty()) " · $contextText" else "") +
                    (warning?.let { ". ${it.message}" } ?: ""))
            } else {
                WidgetCoverage.refreshLabel(this, warning)
                setTextColor(R.id.widget_refresh, colors.accent)
                visible(R.id.mosque_short_summary, !grid)
            }
            val clockSp = fit(WidgetTiming.SAMPLE, labelWidth, contextHeight, 11, min = 9)
            val showClock = grid && base != null && dateLabel.isEmpty() && physical(clockSp) >= 9f
            WidgetTiming.bind(this, R.id.mosque_short_clock, base?.takeIf { showClock })
            visible(R.id.mosque_short_context, !showClock)
            setTextColor(R.id.mosque_short_clock, colors.accent)
            setTextViewTextSize(R.id.mosque_short_clock, TypedValue.COMPLEX_UNIT_SP, clockSp.coerceAtLeast(4f))
            if (!combinedAction) {
                WidgetTiming.bind(this, R.id.mosque_summary_clock, base?.takeIf { !grid && dateLabel.isEmpty() })
            }
            visible(R.id.mosque_short_strip, grid)
            if (grid) {
                val d = data!!
                val focus = if (jamaat) "Jamaat" else "Beginning"
                val detail = d.cells.joinToString("; ") { cell ->
                    cell.name + ": " + listOfNotNull(
                        if (beginning) "Begins ${cell.beginning}" else null,
                        if (jamaat) "Jamaat ${cell.jamaat}" else null).joinToString(", ")
                }
                val desc = "${d.dateLabel}. As of ${d.sampleTime}. Next $focus: ${d.headline}. " +
                    detail
                setContentDescription(R.id.widget_body, desc)
                setImageViewBitmap(R.id.mosque_rail_tiny, railBitmap(railWidth,
                    10, d, emptyList(), null, colors, track))
                setContentDescription(R.id.mosque_rail_tiny, desc)
                if (!combinedAction) {
                    rowHeight(R.id.mosque_short_context, nameHeight, metrics.density)
                    rowHeight(R.id.mosque_short_clock, nameHeight, metrics.density)
                    rowHeight(R.id.mosque_begin_labels, timeHeight, metrics.density)
                    rowHeight(R.id.mosque_jamaat_labels, timeHeight, metrics.density)
                }
                text(R.id.mosque_short_context, contextText.takeIf { legible(contextSp) }.orEmpty(), colors.accent, contextSp.takeIf { it > 0f } ?: 1f)
                setContentDescription(R.id.mosque_short_context, if (d.tomorrow) d.dateLabel else contextText)
                val prefix = if (combinedAction && warning != null) "↻ " else ""
                val modeSp = if (prefix.isEmpty()) rowLabelSp else
                    minOf(fit("↻ Beg.", labelWidth, labelHeight, 12), fit("↻ Jam.", labelWidth, labelHeight, 12))
                text(R.id.mosque_begin_labels, prefix + "Beg.", colors.muted, modeSp)
                text(R.id.mosque_jamaat_labels, prefix + "Jam.", colors.muted, modeSp)
                setContentDescription(R.id.mosque_begin_labels, "Beginning")
                setContentDescription(R.id.mosque_jamaat_labels, "Jamaat")
                visible(R.id.mosque_begin_labels, beginning)
                visible(R.id.mosque_jamaat_labels, jamaat)
                for (i in columns.indices) {
                    val cell = d.cells[i]
                    val selected = i == d.nextIndex
                    fun timeColor(isJamaat: Boolean) = when {
                        selected && isJamaat == jamaat -> colors.accent
                        cell.at(isJamaat)?.let { !it.isAfter(d.now) } == true && appearance.dimPast -> colors.past
                        isJamaat || !jamaat -> colors.ink
                        else -> colors.muted
                    }
                    val nameColor = when {
                        selected -> colors.accent
                        cell.at(jamaat)?.let { !it.isAfter(d.now) } == true && appearance.dimPast -> colors.past
                        else -> colors.ink
                    }
                    setInt(columns[i], "setBackgroundResource", if (selected) colors.highlightBackground else 0)
                    rowHeight(names[i], nameHeight, metrics.density)
                    rowHeight(begins[i], timeHeight, metrics.density)
                    rowHeight(jamaats[i], timeHeight, metrics.density)
                    text(names[i], namesShown[i], nameColor, nameSp)
                    text(begins[i], prominent(cell.beginning, !both), timeColor(false), timeSp)
                    text(jamaats[i], cell.jamaat, timeColor(true), timeSp)
                    visible(begins[i], beginning); visible(jamaats[i], jamaat)
                    setContentDescription(names[i], cell.name + if (selected) ", next $focus" else "")
                    setContentDescription(begins[i], "${cell.name} begins ${cell.beginning}")
                    setContentDescription(jamaats[i], "${cell.name} Jamaat ${cell.jamaat}")
                }
            } else {
                // A truly narrow host cannot show five readable columns.
                // Keep the actual time(s), date and live clock instead of an
                // unlabeled five-dot rail that offers no useful information.
                val main = data?.headline ?: "Timetable out of date. Tap refresh."
                val secondary = data?.subline?.takeIf { both }.orEmpty()
                val meta = data?.takeIf { it.tomorrow }?.dateLabel.orEmpty()
                val showMeta = meta.isNotEmpty()
                val lineCount = 1 + (if (secondary.isNotEmpty()) 1 else 0) + (if (showMeta || base != null) 1 else 0)
                val lineHeight = safeHeight / lineCount
                val mainSize = fit(main, contentWidth, if (data == null) safeHeight else lineHeight, 21,
                    min = 11, bold = true, lines = if (data == null) 2 else 1)
                val subSize = fit(secondary, contentWidth, lineHeight, 16, min = 11)
                val metaSize = fit(meta, contentWidth, lineHeight, 12)
                setTextColor(R.id.mosque_summary_clock, colors.accent)
                setTextViewTextSize(R.id.mosque_summary_clock, TypedValue.COMPLEX_UNIT_SP,
                    fit(WidgetTiming.SAMPLE, contentWidth, lineHeight, 12).coerceAtLeast(4f))
                text(R.id.mosque_compact_headline, main, colors.ink, mainSize.takeIf { it > 0f } ?: 7f)
                text(R.id.mosque_compact_subline, secondary, colors.ink, subSize.takeIf { it > 0f } ?: 7f)
                text(R.id.mosque_compact_stamp, meta, colors.muted, metaSize.takeIf { it > 0f } ?: 7f)
                visible(R.id.mosque_compact_subline, secondary.isNotEmpty())
                visible(R.id.mosque_compact_stamp, showMeta)
                setContentDescription(R.id.widget_body, "$main. $secondary. $meta" +
                    (data?.let { ". As of ${it.sampleTime}. Enlarge for all prayer times." } ?: ""))
            }
            WidgetUpdater.attachActions(context, this, PrayerTimelineWidget::class.java)
        }
    }

    /** Draw centers from the very same equal column geometry as the native
     * LinearLayouts. The bounded image is scaled to the real host width. */
    private fun railBitmap(widthDp: Float, heightDp: Int, data: MosqueWidgetModel.Display,
        gaps: List<String?>, gapSize: Float?, colors: WidgetColors, track: Int, prominent: Boolean = false): Bitmap {
        val width = (widthDp * 2).toInt().coerceIn(24, 640)
        val height = heightDp * 2
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.scale(width / widthDp, height.toFloat() / heightDp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val step = widthDp / 5f
        fun x(i: Int) = (i + .5f) * step
        val slim = heightDp <= 10
        val middle = if (gapSize != null) heightDp - (if (prominent) 6.5f else 5f) else heightDp / 2f
        val radius = if (slim) 3f else if (prominent) 5f else 4.5f
        val dot = if (slim) 2f else if (prominent) 3.4f else 2.8f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (prominent) 2f else 1.5f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = track
        val left = if (slim) 2f else 3.5f
        c.drawLine(left, middle, x(4), middle, paint)
        val index = data.nextIndex
        if (index != null && data.progress != null) {
            val start = if (index == 0) left else x(index - 1)
            val now = start + (x(index) - start) * data.progress
            paint.color = colors.accent
            c.drawLine(start, middle, now, middle, paint)
            paint.style = Paint.Style.FILL
            c.drawCircle(now, middle, if (slim) 2f else 3f, paint)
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
            val baseline = (if (heightDp == 22) 0f else 2f) - paint.fontMetrics.ascent
            for (i in gaps.indices) {
                val label = gaps[i] ?: continue
                paint.color = colors.muted
                val start = if (i == 0) 0f else x(i - 1)
                c.drawText(label, (start + x(i)) / 2f, baseline, paint)
            }
        }
        return bitmap
    }
}
