package io.github.anaschillin.salah.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.PrayerTimeline
import io.github.anaschillin.salah.core.WidgetLayoutPolicy
import io.github.anaschillin.salah.core.WidgetSizing
import io.github.anaschillin.salah.core.WidgetSnapshot

/** The rail alone is rasterised; published values, headings, actions and
 * accessibility descriptions remain native RemoteViews. A snapshot never
 * pretends to be a continuously updated clock or a prayer-completion tracker. */
internal object TimelineWidgetRenderer {
    private data class Lane(
        val model: PrayerTimeline.Lane?,
        val type: String,
        val event: WidgetSnapshot.EventDisplay?,
        val countdown: String?,
        val label: Int,
        val rail: Int,
        val compactRail: Int,
    ) {
        fun heading(compact: Boolean = false): String = event?.let {
            val kind = if (compact) {
                if (type == "beginning") "Begins" else "Jamaat"
            } else "Next $type"
            "$kind · ${it.name} ${it.time}" + (it.date?.let { date -> " · $date" } ?: "")
        } ?: "No next $type"
        fun described(stamp: String, estimate: Boolean): String =
            heading() + if (estimate && countdown != null) ", approximate countdown $countdown as of $stamp" else ""
    }

    fun views(context: Context, snapshot: WidgetSnapshot, widthDp: Int, heightDp: Int,
        appearance: WidgetAppearance): RemoteViews {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val height = heightDp.takeIf { it > 0 } ?: 76
        val innerWidth = (width - 24).coerceAtLeast(1).toFloat()
        val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
        val scale = context.resources.configuration.fontScale
        val plan = WidgetLayoutPolicy.timeline(width, height, both, appearance.showMosque, scale)
        val data = snapshot.timeline
        val colors = WidgetColors.resolve(context, appearance.theme)
        val beginning = Lane(data?.day?.beginning, "beginning", snapshot.salahDisplay,
            snapshot.salahCountdown, R.id.timeline_begin_label, R.id.timeline_begin_rail, R.id.timeline_begin_compact_rail)
        val jamaat = Lane(data?.day?.jamaat, "Jamaat", snapshot.jamaatDisplay,
            snapshot.jamaatCountdown, R.id.timeline_jamaat_label, R.id.timeline_jamaat_rail, R.id.timeline_jamaat_compact_rail)
        val lanes = when (appearance.stripContent) {
            WidgetAppearance.StripContent.BEGINNING -> listOf(beginning)
            WidgetAppearance.StripContent.JAMAAT -> listOf(jamaat)
            WidgetAppearance.StripContent.BOTH -> listOf(beginning, jamaat)
        }
        fun fitted(text: CharSequence, w: Float, h: Float, cap: Int, bold: Boolean = false, lines: Int = 1,
            minimum: Int = 12): Float =
            WidgetUpdater.fitSp(context, text, w, h, cap, bold, lines, appearance.typography, minimum)
        fun formatted(point: PrayerTimeline.Point) = DashboardLogic.displayTime(point.publishedTime, data?.use24Hour ?: true)
        fun status(point: PrayerTimeline.Point) = when (point.state) {
            PrayerTimeline.State.NEXT -> "next published event"
            PrayerTimeline.State.ELAPSED -> "published time elapsed"
            PrayerTimeline.State.UPCOMING -> "upcoming"
            PrayerTimeline.State.SCHEDULED -> "published"
            PrayerTimeline.State.MISSING -> "not published"
            PrayerTimeline.State.UNRESOLVED -> "local time ambiguous or nonexistent"
        }
        fun description(lane: Lane): String = "${lane.type} on ${snapshot.date}: " +
            lane.model?.points.orEmpty().joinToString("; ") { "${it.name} ${formatted(it)}, ${status(it)}" } +
            ". Day progress as of ${snapshot.updated}; ring marks next published time, triangle marks sample time."

        val cap = WidgetSizing.grow(15, 20, plan.labelHeight, 18f, 3f)
        val minHeading = if (plan.compactRails) 10 else 12
        val headings = lanes.map { lane ->
            val normal = lane.heading(plan.compactRails)
            val withEstimate = if (appearance.showCountdown && lane.countdown != null)
                "$normal · ~${lane.countdown}" else normal
            // Preserve the primary time's text size rather than shrink it to
            // accommodate an optional countdown.
            val normalSize = fitted(normal, innerWidth, plan.labelHeight, cap, true, minimum = minHeading)
            val withSize = fitted(withEstimate, innerWidth, plan.labelHeight, cap, true, minimum = minHeading)
            if (withSize >= minHeading && withSize >= normalSize - 1f) withEstimate else normal
        }
        val heroSize = headings.minOf { fitted(it, innerWidth, plan.labelHeight, cap, true, minimum = minHeading) }
        val gaps = lanes.sumOf { lane -> lane.model?.points.orEmpty().count { it.fraction == null } }
        val stamp = "As of ${snapshot.updated}"
        val stampWithGaps = if (gaps > 0) "$stamp · $gaps unplotted" else stamp
        val stampText = if (fitted(stampWithGaps, innerWidth, plan.stampHeight, 11, minimum = 10) >= 10f)
            stampWithGaps else stamp
        val stampSize = fitted(stampText, innerWidth, plan.stampHeight, 11, minimum = 10)
        val showRails = plan.rails && data != null && !snapshot.stale && snapshot.status.isEmpty() &&
            lanes.any { lane -> lane.model?.points.orEmpty().any { it.fraction != null } } &&
            heroSize >= minHeading && stampSize >= 10f

        return RemoteViews(context.packageName, R.layout.widget_timeline).apply {
            fun visible(id: Int, yes: Boolean) = setViewVisibility(id, if (yes) View.VISIBLE else View.GONE)
            fun font(id: Int, size: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size)
            val density = context.resources.displayMetrics.density
            setViewPadding(R.id.widget_body, (12 * density).toInt(),
                (plan.verticalInset * density).toInt(), (12 * density).toInt(),
                (plan.verticalInset * density).toInt())
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            visible(R.id.timeline_header, plan.mosque || plan.refresh)
            visible(R.id.widget_mosque, plan.mosque)
            setTextViewText(R.id.widget_mosque, snapshot.mosque)
            setTextColor(R.id.widget_mosque, colors.ink)
            font(R.id.widget_mosque, 13f)
            visible(R.id.widget_refresh, plan.refresh)
            setTextColor(R.id.widget_refresh, colors.accent)
            visible(R.id.widget_events, showRails)
            visible(R.id.widget_status, !showRails)
            // Reset each alternative explicitly; RemoteViews can be reapplied to
            // an existing host view after a mode change or resizing.
            for (lane in listOf(beginning, jamaat)) {
                visible(lane.label, false)
                visible(lane.rail, false)
                visible(lane.compactRail, false)
            }
            visible(R.id.timeline_values, false)
            if (showRails) {
                for ((index, lane) in lanes.withIndex()) {
                    visible(lane.label, true)
                    setTextViewText(lane.label, headings[index])
                    setTextColor(lane.label, colors.ink)
                    font(lane.label, heroSize)
                    setContentDescription(lane.label, lane.described(snapshot.updated, appearance.showCountdown))
                    val model = requireNotNull(lane.model)
                    val plottable = model.points.any { it.fraction != null }
                    val rail = if (plan.compactRails) lane.compactRail else lane.rail
                    visible(rail, plottable)
                    if (plottable) {
                        setImageViewBitmap(rail, railBitmap(innerWidth, data!!.nowFraction,
                            model.points, colors, appearance.dimPast, plan.compactRails))
                        setContentDescription(rail, description(lane))
                    }
                }
                setTextViewText(R.id.timeline_stamp, stampText)
                setTextColor(R.id.timeline_stamp, colors.muted)
                font(R.id.timeline_stamp, stampSize)
                setContentDescription(R.id.timeline_stamp, "Snapshot as of ${snapshot.updated}" +
                    if (gaps > 0) "; $gaps missing or unresolved times not plotted" else "")

                // The exact named times are a separate, evenly spaced schedule.
                // They are deliberately not positioned beneath individual dots on
                // the wall-clock-proportional rail, which could imply false times.
                if (plan.showValues) {
                    val ids = intArrayOf(R.id.timeline_value_0, R.id.timeline_value_1, R.id.timeline_value_2,
                        R.id.timeline_value_3, R.id.timeline_value_4)
                    val cells = ids.indices.map { i ->
                        val points = lanes.map { requireNotNull(it.model).points[i] }
                        SpannableStringBuilder(points[0].name).apply {
                            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            points.forEach { point ->
                                append("\n")
                                val start = length
                                append(formatted(point))
                                val color = when (point.state) {
                                    PrayerTimeline.State.NEXT -> colors.accent
                                    PrayerTimeline.State.ELAPSED -> if (appearance.dimPast) colors.past else colors.ink
                                    PrayerTimeline.State.MISSING, PrayerTimeline.State.UNRESOLVED -> colors.muted
                                    else -> colors.ink
                                }
                                setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
                    val size = cells.minOf { fitted(it, innerWidth / 5f - 4f, plan.valuesHeight,
                        14, lines = lanes.size + 1, minimum = 11) }
                    visible(R.id.timeline_values, size >= 11f)
                    if (size >= 11f) for ((i, id) in ids.withIndex()) {
                        setTextViewText(id, cells[i])
                        setTextColor(id, colors.ink)
                        font(id, size)
                        setContentDescription(id, lanes.joinToString("; ") { lane ->
                            val p = requireNotNull(lane.model).points[i]
                            "${p.name} ${lane.type}, ${formatted(p)}, ${status(p)}"
                        })
                    }
                }
            } else {
                val healthy = snapshot.status.isEmpty() && data != null && !snapshot.stale
                val essential = if (healthy) lanes.joinToString("\n") { it.heading() }
                    else snapshot.status.ifEmpty { "No approved times for this date" }
                val suffix = if (snapshot.updated.isNotEmpty()) "\nAs of ${snapshot.updated}" else ""
                val withStamp = essential + suffix
                val withStampSize = fitted(withStamp, innerWidth, plan.bodyHeight, 15, lines = 5, minimum = 10)
                val text = if (withStampSize >= 10f) withStamp else essential
                val size = fitted(text, innerWidth, plan.bodyHeight, 15, lines = 5, minimum = 10)
                val visibleText = if (size >= 10f) text else "Open app for prayer times"
                setTextViewText(R.id.widget_status, visibleText)
                setTextColor(R.id.widget_status, colors.ink)
                font(R.id.widget_status, if (size >= 10f) size else
                    fitted(visibleText, innerWidth, plan.bodyHeight, 14, lines = 3, minimum = 10))
                setContentDescription(R.id.widget_status, if (healthy)
                    lanes.joinToString("; ") { it.described(snapshot.updated, appearance.showCountdown) } +
                        suffix + ". Resize to display the prayer day rail."
                    else withStamp)
            }
            WidgetUpdater.attachActions(context, this, PrayerTimelineWidget::class.java)
        }
    }

    /** Allocate at most 640×40 RGBA pixels per lane, even for large hosts or
     * modern size mappings. Geometry uses the real host's aspect ratio, so
     * the launcher stretches it to the intended physical marker dimensions. */
    private fun railBitmap(widthDp: Float, now: Float?, points: List<PrayerTimeline.Point>,
        colors: WidgetColors, dimPast: Boolean, compact: Boolean): Bitmap {
        val width = (widthDp * 2).toInt().coerceIn(24, 640)
        val heightDp = if (compact) 7f else 20f
        val height = (heightDp * 2).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.scale(width / widthDp, height / heightDp)
        val left = 7f
        val right = (widthDp - left).coerceAtLeast(left)
        val middle = if (compact) 4.2f else 12.5f
        val nextRadius = if (compact) 2.2f else 4.8f
        val dotRadius = if (compact) 1.4f else 2.8f
        fun x(f: Float) = left + (right - left) * f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = if (compact) 1f else 1.5f
        paint.style = Paint.Style.STROKE
        paint.color = colors.muted
        c.drawLine(left, middle, right, middle, paint)
        now?.let {
            paint.color = colors.accent
            c.drawLine(left, middle, x(it), middle, paint)
        }
        for (p in points.sortedBy { it.state == PrayerTimeline.State.NEXT }) {
            val fraction = p.fraction ?: continue
            val at = x(fraction)
            paint.style = Paint.Style.FILL
            if (p.state == PrayerTimeline.State.NEXT) {
                paint.color = colors.backgroundColor
                c.drawCircle(at, middle, nextRadius + if (compact) 0.5f else 0.7f, paint)
                paint.style = Paint.Style.STROKE
                paint.color = colors.accent
                c.drawCircle(at, middle, nextRadius, paint)
            } else {
                paint.color = if (p.state == PrayerTimeline.State.ELAPSED && dimPast) colors.past else colors.ink
                c.drawCircle(at, middle, dotRadius, paint)
            }
        }
        now?.let {
            paint.style = Paint.Style.FILL
            paint.color = colors.accent
            val pointer = Path().apply {
                val half = if (compact) 1.8f else 3.5f
                val top = if (compact) 0.1f else 0.5f
                moveTo(x(it) - half, top)
                lineTo(x(it) + half, top)
                lineTo(x(it), if (compact) 2.3f else 6f)
                close()
            }
            c.drawPath(pointer, paint)
        }
        return bitmap
    }
}
