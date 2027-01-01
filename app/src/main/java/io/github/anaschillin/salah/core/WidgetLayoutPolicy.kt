package io.github.anaschillin.salah.core

/**
 * Geometry only: use host-reported dp, not display pixels or launcher cell counts.
 * The renderer still measures actual strings using Android font metrics.
 * Layout constants must match the RemoteViews templates.
 */
object WidgetLayoutPolicy {
    // Keep a one-row alternative even if a host reports only its larger size.
    val fastingBreakpoints = listOf(140 to 60, 140 to 128, 210 to 64, 280 to 64,
        320 to 74, 240 to 114, 280 to 140, 360 to 150, 320 to 200, 380 to 216, 420 to 220)

    data class Fasting(
        val stacked: Boolean, val inset: Int, val vertical: Int, val refresh: Boolean,
        val mosque: Boolean, val clock: Boolean, val footer: Boolean, val header: Int, val gap: Int,
        val padX: Int, val padY: Int, val cellWidth: Float, val cellHeight: Float
    )

    fun fasting(width: Int, height: Int, mosque: Boolean, clock: Boolean): Fasting {
        val stacked = width < 220 && height >= 120
        val inset = if (width < 220) 8 else 12
        val vertical = when { height < 72 -> 5; height < 140 -> 8; else -> 10 }
        val refresh = !stacked && width >= 258 && height >= 138
        val name = mosque && if (stacked) height >= 180 else width >= 220 && height >= 106
        val countdown = clock && if (stacked) height >= 144 else width >= 220
        // Only put the clock below a horizontal pair when at least 96dp remains for the times.
        val footer = countdown && !stacked && height >= 200
        val header = when {
            refresh || (name && height >= 200) -> 48
            name -> 36
            height >= 110 -> 20
            height >= 72 -> 16
            else -> 14
        }
        val gap = if (height >= 100) 4 else 2
        val inner = width - 2 * inset
        val bottom = when {
            footer -> 32 // 28dp clock and 4dp separation
            stacked && countdown -> 22
            else -> 0
        }
        val body = height - 2 * vertical - header - gap - bottom
        val slotWidth = if (stacked) inner.toFloat() else (inner - 4) / 2f
        val slotHeight = if (stacked) (body - 4) / 2f else body.toFloat()
        // Each slot centres a content-sized outline. Leave the same space for both values
        // so the text stays aligned when the highlight moves or the clock is hidden.
        val padX = when {
            slotWidth < 86 -> 3
            slotWidth < 128 -> 6
            else -> (slotWidth * .08f).toInt().coerceAtMost(18)
        }
        val padY = when {
            slotHeight >= 110 -> 8
            slotHeight >= 88 -> 5
            slotHeight >= 64 -> 3
            slotHeight >= 50 -> 2
            else -> 1
        }
        return Fasting(stacked, inset, vertical, refresh, name, countdown, footer, header, gap,
            padX, padY, slotWidth - 2 * padX, slotHeight - 2 * padY - 1) // 1dp label-to-time gap
    }

    data class Upcoming(
        val compact: Boolean,
        val showRefresh: Boolean,
        val inlineCountdown: Boolean,
        val countdownFooter: Boolean,
        val dateWidth: Float,
        val cellWidth: Float,
        val labelHeight: Float,
        val timeHeight: Float,
        val labelCap: Int,
        val timeCap: Int
    )

    fun upcoming(widthDp: Int, heightDp: Int, countdown: Boolean): Upcoming {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val height = heightDp.takeIf { it > 0 } ?: 130
        val compact = WidgetSizing.compactUpcoming(heightDp)
        // A separated secondary line is only appropriate when it has ample room.
        val footer = !compact && height >= 192 && countdown
        val body = (height - 2 * WidgetSizing.insetVertical(height) - (if (compact) 18 else 48) - 4 - (if (footer) 20 else 0)).coerceAtLeast(16)
        val label = if (compact) body * 0.425f else body * 0.325f
        return Upcoming(compact, !compact, countdown && !footer && width >= 250,
            footer, (width - (if (compact) 24 else 72)).toFloat(),
            (width - 28) / 2f, label, body - label,
            if (compact) 13 else WidgetSizing.grow(13, 17, body.toFloat(), 52f, 16f),
            WidgetSizing.grow(32, 44, body.toFloat(), 50f, 5f))
    }

    data class Strip(
        val fallback: Boolean,
        val showRefresh: Boolean,
        val cellWidth: Float,
        val labelHeight: Float,
        val timeHeight: Float,
        val labelCap: Int,
        val timeCap: Int,
        val allowSplitMeridiem: Boolean
    )

    const val STRIP_LABEL_WIDTH = 42
    const val TABLE_HEADING_HEIGHT = 16

    fun strip(widthDp: Int, heightDp: Int, both: Boolean, dated: Boolean = false): Strip {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val fallback = widthDp in 1..230 || heightDp in 1..62
        // An inline 48dp action gets its own row rather than covering a prayer cell.
        // Short/standard strips rely on automatic updates and tap-to-open.
        val refresh = !fallback && width >= 270 && heightDp >= 200
        val body = (heightDp - 2 * WidgetSizing.insetVertical(heightDp) - (if (refresh) 48 else if (dated) 16 else 0) - 6).coerceAtLeast(20)
        // A date on a short host leaves very little height for Friday's name. Reserve
        // enough for the fallback font before assigning the remainder to the time.
        val label = when {
            both -> body * 1.25f / 3.25f
            dated -> maxOf(17f, body * .42f).coerceAtMost(body * .47f)
            else -> body * .42f
        }
        return Strip(fallback, refresh, (width - 24 - STRIP_LABEL_WIDTH) / 5f - 6f,
            label, (body - label) / if (both) 2f else 1f,
            WidgetSizing.grow(14, if (heightDp < 112) 15 else 18, body.toFloat(), 44f, 18f),
            WidgetSizing.grow(16, if (heightDp < 112) 19 else 24, body.toFloat(), 44f, 10f),
            heightDp >= 112)
    }

    /** Short hosts prioritise the chronological grid, not a large hero. */
    fun mosqueShort(heightDp: Int) = heightDp in 1..129

    /** Short and wide is determined from shape as well as absolute height.
     * A display with a larger dp working area can report 4x2 as >220dp high. */
    fun mosqueMedium(widthDp: Int, heightDp: Int): Boolean =
        heightDp in 130..219 || (heightDp in 220..300 && widthDp >= 400 && heightDp * 100 <= widthDp * 55)

    // Conservative lower bounds for host-side selection on Android 12+.
    // Exact reported sizes can supplement this set; the host can still pick
    // a smaller configuration when actual bounds differ or it is resized.
    val mosqueBreakpoints = listOf(
        // Essential fallbacks precede the finer intermediate widths/heights.
        180 to 52, 240 to 56, 286 to 64, 360 to 64, 286 to 130, 360 to 150,
        360 to 162, 200 to 220, 360 to 235, 320 to 64, 320 to 150, 286 to 235,
        286 to 56, 320 to 130, 286 to 150
    )

    /** Bounded intrinsic rows: reserve useful text height, not empty vertical cells.
     * The host can use the remaining space as balanced outer breathing room. */
    data class MosqueRows(val name: Float, val time: Float) {
        fun height(both: Boolean) = name + time * if (both) 2 else 1
    }

    fun mosqueShortRows(height: Int, both: Boolean): MosqueRows {
        // A host can render the 76dp variant at 64dp during a resize.
        val available = if (height <= 76) minOf(56, height - 8) else minOf(88, height - 12)
        val table = (available - 10).coerceAtLeast(0).toFloat()
        val name = if (both) minOf(18f, table * .30f) else minOf(24f, table * .40f)
        return MosqueRows(name, (table - name) / if (both) 2f else 1f)
    }

    fun mosqueGridRows(available: Float, both: Boolean, medium: Boolean = false,
        wideMedium: Boolean = false, polishedMedium: Boolean = false): MosqueRows {
        // The medium grid uses more of the available budget, but keep the
        // highlight intrinsically bounded, especially when only one row is shown.
        val cap = when {
            polishedMedium && wideMedium -> if (both) 124f else 100f
            polishedMedium -> if (both) 104f else 82f
            wideMedium -> if (both) 112f else 88f
            else -> if (both) 94f else 70f
        }
        val table = minOf(available, cap).coerceAtLeast(0f)
        val name = if (polishedMedium) minOf(24f, table * if (both) .28f else .34f)
            else if (medium) minOf(20f, table * if (both) .255f else .32f)
            else minOf(if (both) 26f else 28f, table * if (both) .30f else .40f)
        return MosqueRows(name, (table - name) / if (both) 2f else 1f)
    }

    /** Expanded geometry. */
    data class Mosque(val full: Boolean, val refresh: Boolean, val grid: Boolean,
        val horizontalInset: Int, val verticalInset: Int, val bodyHeight: Float,
        val railHeight: Int, val labelColumn: Int, val headerHeight: Float)

    fun mosque(widthDp: Int, heightDp: Int, both: Boolean): Mosque {
        val width = widthDp.takeIf { it > 0 } ?: 360
        val height = heightDp.takeIf { it > 0 } ?: 235
        val gridHeight = (if (both) 3 else 2) * 20
        val full = width >= 260 && height >= 220 && !mosqueMedium(width, height)
        val horizontal = if (full && width >= 340) 16 else 12
        val vertical = if (height >= 150) 8 else 4
        val body = (height - 2 * vertical).coerceAtLeast(0).toFloat()
        val refresh = body >= 48 && width >= 160
        val header = minOf(48f, body)
        // A full timetable already identifies the upcoming prayer by its
        // highlight. No duplicated next-event headline consumes this budget.
        val rail = if (body >= header + 14) 14 else if (body >= header + 8) 8 else 0
        val grid = width >= 240 && body >= header + rail + gridHeight
        return Mosque(full, refresh, grid, horizontal, vertical, body, rail, 36, header)
    }

    /**
     * Dashboard module geometry. The compact representation is derived, never saved.
     * The shared 48dp action row and 12dp outer insets are reserved exactly once.
     * Minima are conservative dp budgets at normal font scale, not launcher-cell counts.
     */
    data class Hub(
        val compact: Boolean,
        val upcoming: Boolean,
        val countdown: Boolean,
        val strip: Boolean,
        val daily: Boolean,
        val estimate: Boolean,
        val bodyHeight: Float,
        val totalWeight: Float,
        val stripWeight: Float
    ) {
        fun section(weight: Float): Float = (bodyHeight * weight / totalWeight - 4f).coerceAtLeast(8f)
    }

    fun hub(widthDp: Int, heightDp: Int, upcoming: Boolean, countdown: Boolean,
        strip: Boolean, daily: Boolean, bothStrip: Boolean, estimateAvailable: Boolean,
        staleStamp: Boolean, fontScale: Float = 1f): Hub {
        val width = widthDp.takeIf { it > 0 } ?: 320
        val height = heightDp.takeIf { it > 0 } ?: 360
        val scale = fontScale.coerceAtLeast(1f)
        val stripWeight = if (bothStrip) 3.5f else 2.5f
        fun weight(up: Boolean, timer: Boolean, film: Boolean, table: Boolean) =
            ((if (up) 2.5f else 0f) + (if (timer) 2.5f else 0f) +
                (if (film) stripWeight else 0f) + (if (table) 7.5f else 0f)).coerceAtLeast(1f)
        val available = (height - 68 - if (staleStamp) 18 else 0).coerceAtLeast(0)
        val normalEstimate = upcoming && !countdown && estimateAvailable
        val normalBody = (available - if (normalEstimate) 18 else 0).coerceAtLeast(0).toFloat()
        val normalWeight = weight(upcoming, countdown, strip, daily)
        fun enough(enabled: Boolean, sectionWeight: Float, minimum: Float, fixed: Float = 0f): Boolean =
            !enabled || normalBody * sectionWeight / normalWeight >= fixed + (minimum - fixed) * scale
        val selected = upcoming || countdown || strip || daily
        val compact = selected && ((!enough(upcoming, 2.5f, 42f) ||
            !enough(countdown, 2.5f, 42f) ||
            // The module's 4dp inset and the columns' 6dp padding stay fixed at every font scale.
            !enough(strip, stripWeight, if (bothStrip) 62f else 52f, fixed = 10f) ||
            !enough(daily, 7.5f, 120f)) ||
            (strip && width < 270) || width < 230)
        if (!compact) return Hub(false, upcoming, countdown, strip, daily,
            normalEstimate, normalBody, normalWeight, stripWeight)

        // On a constrained host keep both independent next events and, when there
        // is room, the selected daily table. Explain temporarily hidden modules.
        // An optional estimate is a separate line, not text crammed into a label.
        val compactEstimate = estimateAvailable && (upcoming || countdown) && available >= 108
        val compactBody = (available - 16 - if (compactEstimate) 18 else 0).coerceAtLeast(0).toFloat()
        val keepDaily = daily && width >= 230 && compactBody * 0.75f >= 120f * scale &&
            compactBody * 0.25f >= 40f * scale
        return Hub(true, true, false, false, keepDaily, compactEstimate,
            compactBody, weight(true, false, false, keepDaily), stripWeight)
    }

}
