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
    @Test fun mosqueSelectsFullAndCompactRepresentations() {
        val full = WidgetLayoutPolicy.mosque(360, 235, true)
        assertTrue(full.full && full.grid && full.refresh)
        assertFalse(WidgetLayoutPolicy.mosqueMedium(360, 235))
        assertTrue(WidgetLayoutPolicy.mosqueMedium(440, 230))
        assertTrue(WidgetLayoutPolicy.mosqueMedium(500, 225))
        assertFalse(WidgetLayoutPolicy.mosque(440, 230, true).full)
        assertEquals(14, full.railHeight)
        assertEquals(16, full.horizontalInset)
        val compact = WidgetLayoutPolicy.mosque(286, 130, true)
        assertFalse(compact.full)
        assertTrue(compact.grid && compact.refresh)
        assertEquals(14, compact.railHeight)
        val tiny = WidgetLayoutPolicy.mosque(200, 64, true)
        assertFalse(tiny.grid)
        assertTrue(tiny.refresh)
        assertEquals(8, tiny.railHeight)
        assertTrue(WidgetLayoutPolicy.mosque(286, 256, true).grid)
        assertTrue(WidgetLayoutPolicy.mosque(286, 256, false).grid)
        assertFalse(WidgetLayoutPolicy.mosque(200, 256, true).grid)
        assertTrue(WidgetLayoutPolicy.mosque(200, 256, true).railHeight > 0)
        assertTrue(WidgetLayoutPolicy.mosqueShort(64))
        assertTrue(WidgetLayoutPolicy.mosqueShort(76))
        assertFalse(WidgetLayoutPolicy.mosqueShort(130))
        assertTrue(WidgetLayoutPolicy.mosqueBreakpoints.any { (w, h) -> w <= 286 && h <= 64 })
        assertTrue(WidgetLayoutPolicy.mosqueBreakpoints.any { (w, h) -> w == 360 && h == 150 })
        assertTrue(WidgetLayoutPolicy.mosqueBreakpoints.any { (w, h) -> w == 320 && h == 150 })
        assertTrue(WidgetLayoutPolicy.mosqueBreakpoints.any { (w, h) -> w == 360 && h == 162 })
        assertTrue(WidgetLayoutPolicy.mosqueBreakpoints.size < 16)
        val shortBoth = WidgetLayoutPolicy.mosqueShortRows(64, true)
        val shortSingle = WidgetLayoutPolicy.mosqueShortRows(64, false)
        assertTrue(shortSingle.time > shortBoth.time)
        assertTrue(shortBoth.height(true) + 10 <= 56)
        assertTrue(WidgetLayoutPolicy.mosqueShortRows(76, true).height(true) + 10 <= 56)
        val roomy = WidgetLayoutPolicy.mosqueGridRows(200f, true)
        assertTrue(roomy.height(true) <= 94f)
        assertTrue(roomy.time > roomy.name)
        for (both in listOf(true, false)) {
            val previous = WidgetLayoutPolicy.mosqueGridRows(74f, both, medium = true)
            val polished = WidgetLayoutPolicy.mosqueGridRows(84f, both, medium = true, polishedMedium = true)
            assertTrue(polished.name > previous.name)
            assertTrue(polished.time > previous.time)
            assertTrue(polished.height(both) <= 84f)
            val wide = WidgetLayoutPolicy.mosqueGridRows(200f, both, medium = true,
                wideMedium = true, polishedMedium = true)
            assertTrue(wide.height(both) <= if (both) 124f else 100f)
            val medium = WidgetLayoutPolicy.mosqueGridRows(74f, both, medium = true)
            val regular = WidgetLayoutPolicy.mosqueGridRows(74f, both)
            assertTrue(medium.time > regular.time)
            assertTrue(medium.height(both) <= 74f)
        }
    }
}
