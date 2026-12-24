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

    /** Time is given the most visual weight; keep narrow/12h strings within their columns. */
    fun heroTimeSp(widthDp: Int, heightDp: Int, compact: Boolean, use12h: Boolean): Float = when {
        compact && widthDp >= 350 -> if (use12h) 23f else 27f
        compact && widthDp >= 300 -> if (use12h) 20f else 24f
        compact -> if (use12h) 17f else 21f
        widthDp >= 320 && heightDp >= 160 -> if (use12h) 32f else 40f
        widthDp >= 300 -> if (use12h) 25f else 29f
        else -> if (use12h) 21f else 25f
    }

    fun secondaryTimeSp(hero: Float): Float = maxOf(14f, hero * 0.75f)

    fun upcomingTextSp(widthDp: Int, heightDp: Int): Float = when {
        widthDp >= 320 && heightDp >= 240 -> 23f
        widthDp >= 270 && heightDp >= 180 -> 19f
        else -> 16f
    }
}
