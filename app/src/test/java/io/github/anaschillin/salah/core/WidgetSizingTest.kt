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

    @Test fun refreshHeaderProtectedAndAbsentContextFreesSpace() {
        assertEquals(WidgetSizing.dailyRowHeight(190, 1, false), WidgetSizing.dailyRowHeight(190, 1, true), 0f)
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
    @Test fun metadataPreferencesGrowOnlyWithRoom() {
        for ((host, compact, roomy) in listOf(
            Triple(WidgetSizing.MetadataHost.DAILY, 210 to 140, 330 to 400),
            Triple(WidgetSizing.MetadataHost.UPCOMING, 180 to 64, 330 to 92),
            Triple(WidgetSizing.MetadataHost.SQUARE, 96 to 96, 160 to 190),
            Triple(WidgetSizing.MetadataHost.HUB, 250 to 280, 330 to 400)
        )) {
            assertEquals(0, WidgetSizing.metadataBonus(host, compact.first, compact.second))
            assertTrue(WidgetSizing.metadataBonus(host, roomy.first, roomy.second) in 1..2)
        }
    }

    @Test fun associatedContextHasExplicitHeightBudget() {
        val plain = WidgetSizing.dailyRowHeight(330, 0, true, 0)
        val one = WidgetSizing.dailyRowHeight(330, 1, true, 18)
        val two = WidgetSizing.dailyRowHeight(330, 2, true, 36)
        assertEquals(18f / 5, plain - one, 0.01f)
        assertEquals(18f / 5, one - two, 0.01f)
        assertTrue(WidgetSizing.dailyTextSp(330, 400, 2, true, 1f, 36) >= 21f)
    }
}
