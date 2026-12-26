package io.github.anaschillin.salah.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WidgetSizingTest {
    @Test fun compactAndUnknownSizesUseSafeDefault() {
        assertEquals(14f, WidgetSizing.dailyTextSp(250, 168), 0f)
        assertEquals(13f, WidgetSizing.dailyTextSp(0, 0), 0f)
    }

    @Test fun oneRowUsesCompactLayoutAndExpandedSizesUseTwoColumns() {
        assertTrue(WidgetSizing.compactUpcoming(72))
        assertTrue(WidgetSizing.compactUpcoming(115))
        assertFalse(WidgetSizing.compactUpcoming(116))
        assertFalse(WidgetSizing.compactUpcoming(0))
    }

    @Test fun hiddenHeaderAndAbsentContextFreeSpaceButDoNotOverrideWidthLimit() {
        assertTrue(WidgetSizing.dailyTextSp(350, 190, 1, false) > WidgetSizing.dailyTextSp(350, 190, 1, true))
        assertTrue(WidgetSizing.dailyTextSp(350, 190, 0, true) > WidgetSizing.dailyTextSp(350, 190, 2, true))
        assertEquals(WidgetSizing.dailyTextSp(245, 320, 0, false), WidgetSizing.dailyTextSp(245, 320, 2, true), 0f)
    }

    @Test fun largerWidgetsUseMoreReadableTypeButNarrowOnesDoNotOvergrow() {
        assertEquals(22f, WidgetSizing.dailyTextSp(350, 320), 0f)
        assertEquals(15f, WidgetSizing.dailyTextSp(250, 240), 0f)
        assertEquals(15f, WidgetSizing.dailyTextSp(245, 320), 0f)
        assertTrue(WidgetSizing.dailyTextSp(350, 320) > WidgetSizing.dailyTextSp(350, 180))
        assertTrue(WidgetSizing.dailyTimeSp(350, 24f, true) > WidgetSizing.dailyTimeSp(250, 17f, true))
    }
    @Test fun largerPreferenceRespectsSafeDailyBounds() {
        val compact = WidgetSizing.dailyTextSp(350, 320, scale = 0.82f)
        val balanced = WidgetSizing.dailyTextSp(350, 320)
        val large = WidgetSizing.dailyTextSp(350, 320, scale = 1.18f)
        val extraLarge = WidgetSizing.dailyTextSp(350, 320, scale = 1.35f)
        assertTrue(compact < balanced && balanced < large && large <= extraLarge)
        assertTrue(WidgetSizing.dailyTextSp(210, 140, scale = 1.35f) < extraLarge)
    }
}
