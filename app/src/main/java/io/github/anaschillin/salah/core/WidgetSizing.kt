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
        val preferred = (16f * scale).coerceAtLeast(14f)
        val row = dailyRowHeight(heightDp, contextRows, showMosque)
        return kotlin.math.floor(minOf(preferred, (width - 36) / 12f, row / 1.15f)).coerceAtLeast(14f)
    }

    fun dailyTimeSp(widthDp: Int, size: Float, longTime: Boolean): Float {
        if (!longTime) return size
        val width = widthDp.takeIf { it > 0 } ?: 286
        return minOf(size, kotlin.math.floor((width - 36) / 3.85f / 4.2f).coerceAtLeast(14f))
    }

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115
}
