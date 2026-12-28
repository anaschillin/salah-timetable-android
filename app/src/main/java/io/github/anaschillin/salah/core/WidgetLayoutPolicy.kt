package io.github.anaschillin.salah.core

/**
 * Geometry only: use host-reported dp, not display pixels or launcher cell counts.
 * The renderer still measures actual strings using Android font metrics.
 * Layout constants must match the RemoteViews templates.
 */
object WidgetLayoutPolicy {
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

    fun strip(widthDp: Int, heightDp: Int, both: Boolean, dated: Boolean = false): Strip {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val fallback = widthDp in 1..230 || heightDp in 1..62
        // An inline 48dp action gets its own row rather than covering a prayer cell.
        // Short/standard strips rely on automatic updates and tap-to-open.
        val refresh = !fallback && width >= 270 && heightDp >= 200
        val body = (heightDp - 2 * WidgetSizing.insetVertical(heightDp) - (if (refresh) 48 else if (dated) 16 else 0) - 6).coerceAtLeast(20)
        return Strip(fallback, refresh, (width - 24) / 5f - 6f,
            body * (if (both) 1.25f / 3.25f else 0.42f),
            body * (if (both) 1f / 3.25f else 0.58f),
            WidgetSizing.grow(14, if (heightDp < 112) 15 else 18, body.toFloat(), 44f, 18f),
            WidgetSizing.grow(16, if (heightDp < 112) 19 else 24, body.toFloat(), 44f, 10f),
            heightDp >= 112)
    }

    /** Keep both chronological rails in ordinary 4×1 hosts with a dedicated
     * slim paired representation. Full-height rails and exact named values
     * return on growth; only genuinely constrained hosts use a text fallback. */
    data class Timeline(val rails: Boolean, val compactRails: Boolean, val refresh: Boolean, val mosque: Boolean,
        val bodyHeight: Float, val labelHeight: Float, val stampHeight: Float,
        val valuesHeight: Float, val showValues: Boolean, val verticalInset: Int)

    fun timeline(widthDp: Int, heightDp: Int, both: Boolean, showMosque: Boolean,
        fontScale: Float = 1f): Timeline {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val height = heightDp.takeIf { it > 0 } ?: 76
        val scale = fontScale.coerceAtLeast(1f)
        val refresh = width >= 270 && height >= 200
        val mosque = showMosque && width >= 240 && height >= 128
        val header = if (refresh) 48f else if (mosque) 18f * scale else 0f
        val inset = WidgetSizing.insetVertical(height)
        val body = (height - 2 * inset - header).coerceAtLeast(0f)
        val count = if (both) 2 else 1
        val label = (if (height >= 160) 22f else 18f) * scale
        val stamp = 16f * scale
        val needed = count * (label + 20f) + stamp
        val rails = width >= 240 && body >= needed
        val values = (body - needed).coerceAtLeast(0f)
        if (rails || !both) return Timeline(rails, false, refresh, mosque, body, label, stamp, values,
            rails && width >= 270 && values >= (if (both) 54 else 38) * scale, inset)

        // Two 7dp tracks, directly below their own headings. Recover four
        // vertical dp at the 64dp minimum; retain standard horizontal padding.
        // No additional header or exact schedule is packed into these bounds.
        val compactInset = if (height < 72) 4 else if (height < 80) 6 else inset
        val compactBody = (height - 2 * compactInset - header).coerceAtLeast(0f)
        val compactStamp = 14f * scale
        val compactLabel = ((compactBody - 14f - compactStamp) / 2f).coerceAtLeast(0f)
        val compact = width >= 200 && height >= 64 && compactLabel >= 14f * scale
        return if (compact) Timeline(true, true, refresh, mosque, compactBody,
            minOf(compactLabel, 18f * scale), compactStamp, 0f, false, compactInset)
        else Timeline(false, false, refresh, mosque, body, label, stamp, 0f, false, inset)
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
        fun enough(enabled: Boolean, sectionWeight: Float, minimum: Float): Boolean =
            !enabled || normalBody * sectionWeight / normalWeight >= minimum * scale
        val selected = upcoming || countdown || strip || daily
        val compact = selected && ((!enough(upcoming, 2.5f, 42f) ||
            !enough(countdown, 2.5f, 42f) ||
            !enough(strip, stripWeight, if (bothStrip) 62f else 52f) ||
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
