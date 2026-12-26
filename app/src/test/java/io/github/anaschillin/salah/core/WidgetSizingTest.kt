package io.github.anaschillin.salah.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WidgetSizingTest {
    @Test fun rolePreferencesAndInsetThreshold() {
        assertEquals(16f, WidgetSizing.dailyTextSp(0, 0), 0f)
        assertEquals(14f, WidgetSizing.dailyTextSp(210, 140), 0f)
        assertEquals(8, WidgetSizing.insetVertical(79))
        assertEquals(10, WidgetSizing.insetVertical(80))
    }

    @Test fun oneRowUsesCompactLayoutAndExpandedSizesUseTwoColumns() {
        assertTrue(WidgetSizing.compactUpcoming(72))
        assertTrue(WidgetSizing.compactUpcoming(115))
        assertFalse(WidgetSizing.compactUpcoming(116))
        assertFalse(WidgetSizing.compactUpcoming(0))
    }

    @Test fun hiddenHeaderAndAbsentFooterFreeSpace() {
        assertTrue(WidgetSizing.dailyRowHeight(190, 1, false) > WidgetSizing.dailyRowHeight(190, 1, true))
        assertTrue(WidgetSizing.dailyRowHeight(190, 0, true) > WidgetSizing.dailyRowHeight(190, 2, true))
    }

    @Test fun expandedRowsAndSquareGrowBeyondCompactPreferences() {
        val compact = WidgetSizing.dailyTextSp(286, 180)
        val full = WidgetSizing.dailyTextSp(330, 400, contextRows = 1)
        assertTrue(full >= 23f && full > compact)
        assertTrue(WidgetSizing.squareTimeCap(160, 190) >= 44)
        assertTrue(WidgetSizing.squareTimeCap(160, 190) > WidgetSizing.squareTimeCap(120, 128))
        assertTrue(WidgetSizing.squareTimeCap(700, 700) <= 52)
    }

    @Test fun largerPreferenceRespectsSafeDailyBounds() {
        val compact = WidgetSizing.dailyTextSp(350, 320, scale = 0.82f)
        val balanced = WidgetSizing.dailyTextSp(350, 320)
        val large = WidgetSizing.dailyTextSp(350, 320, scale = 1.18f)
        val extraLarge = WidgetSizing.dailyTextSp(350, 320, scale = 1.35f)
        assertTrue(compact >= 14f && compact < balanced && balanced < large && large <= extraLarge)
        assertTrue(WidgetSizing.dailyTextSp(210, 140, scale = 1.35f) < extraLarge)
    }
}
