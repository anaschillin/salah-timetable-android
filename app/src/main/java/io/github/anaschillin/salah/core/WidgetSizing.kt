package io.github.anaschillin.salah.core

/** Conservative font scaling based on available launcher space, not screen resolution. */
object WidgetSizing {
    fun insetVertical(heightDp: Int) = if (heightDp in 1..79) 8 else 10

    fun dailyRowHeight(heightDp: Int, contextRows: Int, showMosque: Boolean): Float {
        val height = heightDp.takeIf { it > 0 } ?: 256
        val header = if (showMosque) 32 else 20
        val footer = if (contextRows > 0) 20 else 0
        return ((height - 2 * insetVertical(height) - header - footer) / 5.7f).coerceAtLeast(1f)
    }

    fun dailyTextSp(widthDp: Int, heightDp: Int, contextRows: Int = 0, showMosque: Boolean = true, scale: Float = 1f): Float {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val row = dailyRowHeight(heightDp, contextRows, showMosque)
        // Preferred sizes are compact targets, not a ceiling at every launcher size.
        // Grow with the row, but leave room for the shared time columns and vertical
        // breathing room. The renderer measures every actual string afterward.
        val base = if (heightDp <= 0) 16f else grow(16, 28, row, 24f, 2.6f).toFloat()
        val preferred = (base * scale).coerceAtLeast(14f)
        return kotlin.math.floor(minOf(preferred, (width - 36) / 10.7f, row / 1.35f)).coerceAtLeast(14f)
    }

    fun dailyTimeSp(widthDp: Int, size: Float, longTime: Boolean): Float {
        if (!longTime) return size
        val width = widthDp.takeIf { it > 0 } ?: 286
        return minOf(size, kotlin.math.floor((width - 36) / 3.85f / 4.2f).coerceAtLeast(14f))
    }

    /** Bounded role preference: only consume extra space beyond the compact budget. */
    fun grow(preferred: Int, maximum: Int, available: Float, baseline: Float, dpPerSp: Float): Int =
        (preferred + ((available - baseline).coerceAtLeast(0f) / dpPerSp).toInt())
            .coerceAtMost(maximum)

    fun squareTimeCap(widthDp: Int, heightDp: Int) =
        grow(34, 52, minOf(widthDp, heightDp).toFloat(), 120f, 2.4f)

    fun squareLabelCap(heightDp: Int) = grow(13, 18, heightDp.toFloat(), 154f, 12f)
    fun squareCountdownCap(heightDp: Int) = grow(14, 17, heightDp.toFloat(), 154f, 14f)

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115
}
