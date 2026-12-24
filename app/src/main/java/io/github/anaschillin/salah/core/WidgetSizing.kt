package io.github.anaschillin.salah.core

/** Conservative font scaling based on available launcher space, not screen resolution. */
object WidgetSizing {
    fun dailyTextSp(widthDp: Int, heightDp: Int): Float = when {
        widthDp >= 320 && heightDp >= 280 -> 18f
        widthDp >= 270 && heightDp >= 220 -> 16f
        else -> 13f
    }

    // Launcher option heights are in dp. Unknown size uses the expanded layout.
    fun compactUpcoming(heightDp: Int): Boolean = heightDp in 1..115

    fun compactUpcomingTextSp(widthDp: Int): Float = if (widthDp >= 320) 15f else 13f

    fun upcomingTextSp(widthDp: Int, heightDp: Int): Float = when {
        widthDp >= 320 && heightDp >= 240 -> 23f
        widthDp >= 270 && heightDp >= 180 -> 19f
        else -> 16f
    }
}
