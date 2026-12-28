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
        assertEquals(156f, narrow.dateWidth, 0.01f)
        val normal = WidgetLayoutPolicy.upcoming(286, 92, true)
        assertTrue(normal.inlineCountdown)
        assertTrue(normal.timeHeight > narrow.timeHeight)
        assertTrue(normal.timeHeight > normal.labelHeight)
        assertTrue(WidgetLayoutPolicy.upcoming(330, 160, true).timeCap > normal.timeCap)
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
        assertTrue(expanded.showRefresh)
        assertTrue(standard.timeHeight > slim.timeHeight)
        assertTrue(standard.timeCap > slim.timeCap)
        // Adding a dedicated refresh action may reclaim some of the larger host.
        assertTrue(expanded.timeHeight > slim.timeHeight)
        assertEquals(126f, expanded.timeHeight + expanded.labelHeight, 0.01f)
        val both = WidgetLayoutPolicy.strip(286, 76, true)
        assertEquals(54f, both.labelHeight + both.timeHeight * 2, 0.01f)
        val dated = WidgetLayoutPolicy.strip(286, 76, true, dated = true)
        assertEquals(16f, both.labelHeight + both.timeHeight * 2 - dated.labelHeight - dated.timeHeight * 2, 0.01f)
        assertFalse(both.allowSplitMeridiem)
        assertTrue(standard.allowSplitMeridiem)
    }

    @Test fun dashboardCondensesWithoutChangingRequestedSectionsAndRestoresOnGrowth() {
        fun plan(w: Int, h: Int, scale: Float = 1f) =
            WidgetLayoutPolicy.hub(w, h, true, true, true, true, true, true, false, scale)
        val minimum = plan(250, 280)
        assertTrue(minimum.compact && minimum.upcoming && minimum.daily && minimum.estimate)
        assertFalse(minimum.countdown || minimum.strip)
        val expanded = plan(320, 390)
        assertFalse(expanded.compact || expanded.estimate)
        assertTrue(expanded.upcoming && expanded.countdown && expanded.strip && expanded.daily)
        assertTrue(plan(320, 390, 1.5f).compact)
        val short = plan(230, 210)
        assertTrue(short.compact && short.upcoming)
        assertFalse(short.daily)
        assertTrue(minimum.section(7.5f) > short.section(2.5f))
    }

    @Test fun simplifiedDashboardHasIndependentEstimateBudgetAndNoAutoFallbackWhenItFits() {
        val simple = WidgetLayoutPolicy.hub(250, 280, true, false, false, true, false, true, false)
        val noEstimate = WidgetLayoutPolicy.hub(250, 280, true, false, false, true, false, false, false)
        assertFalse(simple.compact)
        assertTrue(simple.upcoming && simple.daily && simple.estimate)
        assertFalse(noEstimate.estimate)
        assertEquals(18f, noEstimate.bodyHeight - simple.bodyHeight, 0.01f)
        val empty = WidgetLayoutPolicy.hub(250, 280, false, false, false, false, true, true, false)
        assertFalse(empty.compact || empty.upcoming || empty.countdown || empty.strip || empty.daily)
    }
    @Test fun timelineAdaptivelyRetainsBothEventTypes() {
        val compact = WidgetLayoutPolicy.timeline(286, 76, false, true)
        assertTrue(compact.rails)
        assertFalse(compact.refresh)
        assertFalse(compact.showValues)
        val both = WidgetLayoutPolicy.timeline(286, 76, true, true)
        assertTrue(both.rails)
        assertTrue(both.compactRails)
        assertFalse(both.showValues)
        val minimum = WidgetLayoutPolicy.timeline(200, 64, true, true)
        assertTrue(minimum.rails && minimum.compactRails)
        assertTrue(minimum.bodyHeight >= 2 * (minimum.labelHeight + 7f) + minimum.stampHeight)
        assertFalse(WidgetLayoutPolicy.timeline(180, 56, true, true).rails)
        assertFalse(WidgetLayoutPolicy.timeline(286, 76, true, true, 1.5f).rails)
        val taller = WidgetLayoutPolicy.timeline(330, 156, true, true)
        assertTrue(taller.rails)
        assertFalse(taller.compactRails)
        assertFalse(taller.refresh)
        val expanded = WidgetLayoutPolicy.timeline(330, 256, true, true)
        assertTrue(expanded.rails)
        assertTrue(expanded.refresh)
        assertTrue(expanded.showValues)
        assertFalse(WidgetLayoutPolicy.timeline(200, 64, false, true).rails)
        assertFalse(WidgetLayoutPolicy.timeline(286, 76, false, true, 1.5f).rails)
    }
}
