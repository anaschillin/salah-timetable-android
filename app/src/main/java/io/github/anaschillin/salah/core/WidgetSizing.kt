package io.github.anaschillin.salah.core

/** Conservative font scaling based on available launcher space, not screen resolution. */
object WidgetSizing {
    fun dailyTextSp(widthDp: Int, heightDp: Int): Float = when {
        widthDp >= 320 && heightDp >= 280 -> 16f
        widthDp >= 250 && heightDp >= 220 -> 14f
        else -> 13f
    }

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115

}
