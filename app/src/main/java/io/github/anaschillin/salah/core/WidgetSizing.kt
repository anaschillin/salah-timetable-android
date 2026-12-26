package io.github.anaschillin.salah.core

/** Conservative font scaling based on available launcher space, not screen resolution. */
object WidgetSizing {
    fun dailyTextSp(widthDp: Int, heightDp: Int, contextRows: Int = 2, showMosque: Boolean = true): Float {
        if (widthDp <= 0 || heightDp <= 0) return 13f
        // Reserve only the header and context rows that are actually displayed.
        // Both dimensions constrain typography; scale progressively on resize.
        val header = if (showMosque) 46 else 34
        val rowBudget = 7.5f + contextRows.coerceIn(0, 2) * 0.5f
        return kotlin.math.floor(minOf((widthDp - 32) / 12.6f, (heightDp - header) / rowBudget))
            .coerceIn(10f, 32f)
    }

    fun dailyTimeSp(widthDp: Int, size: Float, longTime: Boolean): Float {
        if (!longTime) return size
        if (widthDp <= 0) return minOf(size, 12f)
        // 12-hour times must fit the published time plus AM/PM in a third of the table.
        return minOf(size, kotlin.math.floor((widthDp - 32) / 3.85f / 4.5f).coerceAtLeast(9f))
    }

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115

}
