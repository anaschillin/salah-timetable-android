package io.github.anaschillin.salah.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutPolicyTest {
    @Test fun compactUpcomingReclaimsRefreshWidthAndPrioritisesPublishedTimes() {
        val narrow = WidgetLayoutPolicy.upcoming(180, 64, true)
        assertTrue(narrow.compact)
        assertFalse(narrow.showRefresh)
        assertFalse(narrow.inlineCountdown)
        assertFalse(narrow.countdownFooter)
        assertEquals(144f, narrow.dateWidth, 0.01f)
        val normal = WidgetLayoutPolicy.upcoming(286, 92, true)
        assertTrue(normal.inlineCountdown)
        assertTrue(normal.timeHeight > narrow.timeHeight)
    }

    @Test fun tallUpcomingReleasesFooterHeightWhenCountdownHidden() {
        val enabled = WidgetLayoutPolicy.upcoming(286, 200, true)
        val disabled = WidgetLayoutPolicy.upcoming(286, 200, false)
        assertTrue(enabled.showRefresh && enabled.countdownFooter)
        assertFalse(enabled.inlineCountdown)
        assertFalse(disabled.countdownFooter)
        assertEquals(20f, disabled.labelHeight + disabled.timeHeight -
            enabled.labelHeight - enabled.timeHeight, 0.01f)
        assertTrue(disabled.timeHeight > enabled.timeHeight)
    }

    @Test fun stripUsesOnlyActualHeaderSpaceAndExplicitFallback() {
        assertTrue(WidgetLayoutPolicy.strip(200, 76, true).fallback)
        assertTrue(WidgetLayoutPolicy.strip(286, 62, false).fallback)
        val slim = WidgetLayoutPolicy.strip(286, 76, false)
        val standard = WidgetLayoutPolicy.strip(286, 160, false)
        val expanded = WidgetLayoutPolicy.strip(286, 200, false)
        assertFalse(slim.showRefresh || standard.showRefresh)
        assertTrue(slim.fillSelectedColumn)
        assertFalse(standard.fillSelectedColumn || expanded.fillSelectedColumn)
        assertTrue(expanded.showRefresh)
        assertTrue(standard.timeHeight > slim.timeHeight)
        assertTrue(expanded.timeHeight > standard.timeHeight)
        assertEquals(136f, expanded.timeHeight + expanded.labelHeight, 0.01f)
        val both = WidgetLayoutPolicy.strip(286, 76, true)
        assertEquals(44f, both.labelHeight + both.timeHeight * 2, 0.01f)
        assertFalse(both.allowSplitMeridiem)
        assertTrue(standard.allowSplitMeridiem)
    }
}
