package io.github.anaschillin.salah.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WidgetSizingTest {
    @Test fun compactAndUnknownSizesUseSafeDefault() {
        assertEquals(13f, WidgetSizing.dailyTextSp(250, 168), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(230, 130), 0f)
        assertEquals(13f, WidgetSizing.dailyTextSp(0, 0), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(0, 0), 0f)
    }

    @Test fun oneRowUsesCompactLayoutAndExpandedSizesUseTwoColumns() {
        assertTrue(WidgetSizing.compactUpcoming(72))
        assertTrue(WidgetSizing.compactUpcoming(115))
        assertFalse(WidgetSizing.compactUpcoming(116))
        assertFalse(WidgetSizing.compactUpcoming(0))
        assertEquals(13f, WidgetSizing.compactUpcomingTextSp(250), 0f)
        assertEquals(15f, WidgetSizing.compactUpcomingTextSp(350), 0f)
    }

    @Test fun heroTimeIsLargerAndTwelveHourFormatUsesLessSpace() {
        val hero = WidgetSizing.heroTimeSp(350, 76, true, false)
        assertTrue(hero > WidgetSizing.secondaryTimeSp(hero))
        assertTrue(WidgetSizing.heroTimeSp(350, 76, true, true) < hero)
        assertTrue(WidgetSizing.heroTimeSp(250, 72, true, true) < hero)
    }

    @Test fun largerWidgetsUseMoreReadableTypeButNarrowOnesDoNotOvergrow() {
        assertEquals(18f, WidgetSizing.dailyTextSp(350, 320), 0f)
        assertEquals(23f, WidgetSizing.upcomingTextSp(350, 300), 0f)
        assertEquals(13f, WidgetSizing.dailyTextSp(245, 320), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(245, 300), 0f)
    }
}
