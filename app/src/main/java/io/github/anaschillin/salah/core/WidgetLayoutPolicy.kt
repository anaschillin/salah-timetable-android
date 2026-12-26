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
        val body = (height - (if (compact) 38 else 72) - (if (footer) 20 else 0)).coerceAtLeast(16)
        val label = body * if (compact) 0.4f else 0.325f
        return Upcoming(compact, !compact, countdown && !footer && width >= 250,
            footer, (width - (if (compact) 36 else 84)).toFloat(),
            (width - 36) / 2f, label, body - label,
            if (compact) 15 else 18, if (compact) 36 else 52)
    }

    data class Strip(
        val fallback: Boolean,
        val showRefresh: Boolean,
        val cellWidth: Float,
        val labelHeight: Float,
        val timeHeight: Float,
        val labelCap: Int,
        val timeCap: Int,
        val allowSplitMeridiem: Boolean,
        val fillSelectedColumn: Boolean
    )

    fun strip(widthDp: Int, heightDp: Int, both: Boolean): Strip {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val fallback = widthDp in 1..230 || heightDp in 1..62
        // An inline 48dp action gets its own row rather than covering a prayer cell.
        // Short/standard strips rely on automatic updates and tap-to-open.
        val refresh = !fallback && width >= 270 && heightDp >= 200
        val body = (heightDp - (if (refresh) 64 else 32)).coerceAtLeast(20)
        return Strip(fallback, refresh, (width - 24) / 5f - 6f,
            body * (if (both) 0.8f / 2.8f else 0.375f),
            body * (if (both) 1f / 2.8f else 0.625f),
            if (heightDp < 112) 15 else 18,
            if (both) (if (heightDp < 112) 17 else 24) else (if (heightDp < 112) 19 else 28),
            heightDp >= 112, !fallback && heightDp < 112)
    }
}
