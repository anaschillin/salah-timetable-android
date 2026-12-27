package io.github.anaschillin.salah.core

/** Conservative font scaling based on available launcher space, not screen resolution. */
object WidgetSizing {
    fun insetVertical(heightDp: Int) = if (heightDp in 1..79) 8 else 10

    fun dailyRowHeight(heightDp: Int, contextRows: Int, showMosque: Boolean, contextBudgetDp: Int = if (contextRows > 0) 20 else 0): Float {
        val height = heightDp.takeIf { it > 0 } ?: 256
        val header = if (showMosque) 32 else 20
        val footer = contextBudgetDp
        return ((height - 2 * insetVertical(height) - header - footer) / 5.7f).coerceAtLeast(1f)
    }

    fun dailyTextSp(widthDp: Int, heightDp: Int, contextRows: Int = 0, showMosque: Boolean = true, scale: Float = 1f,
        contextBudgetDp: Int = if (contextRows > 0) 20 else 0): Float {
        val width = widthDp.takeIf { it > 0 } ?: 286
        val row = dailyRowHeight(heightDp, contextRows, showMosque, contextBudgetDp)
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

    /** Modest supporting-type growth only when the host supplies useful space.
     * The renderer still fits the text in the existing action/header bounds. */
    enum class MetadataHost { DAILY, UPCOMING, SQUARE, HUB }

    fun metadataBonus(host: MetadataHost, widthDp: Int, heightDp: Int): Int = when (host) {
        MetadataHost.DAILY -> if (widthDp >= 280 && heightDp >= 240) 2 else 0
        MetadataHost.UPCOMING -> if (widthDp >= 280 && heightDp >= 130) 2
            else if (widthDp >= 300 && heightDp >= 92) 1 else 0
        MetadataHost.SQUARE -> if (widthDp >= 156 && heightDp >= 172) 2 else 0
        MetadataHost.HUB -> if (widthDp >= 280 && heightDp >= 320) 2 else 0
    }

    /** Two separate context lines can use more than the old single footer.
     * Only split when the fitted main table font preference is not reduced. */
    fun dailyContextBudget(widthDp: Int, heightDp: Int, count: Int, showMosque: Boolean, scale: Float): Int {
        if (count == 0) return 0
        val candidate = maxOf(20, count * 18)
        val before = dailyTextSp(widthDp, heightDp, count, showMosque, scale)
        val after = dailyTextSp(widthDp, heightDp, count, showMosque, scale, candidate)
        return if (after >= before) candidate else 20
    }

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115
}
