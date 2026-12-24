package io.github.anaschillin.salah.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetSizingTest {
    @Test fun compactAndUnknownSizesUseSafeDefault() {
        assertEquals(13f, WidgetSizing.dailyTextSp(250, 168), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(230, 130), 0f)
        assertEquals(13f, WidgetSizing.dailyTextSp(0, 0), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(0, 0), 0f)
    }

    @Test fun largerWidgetsUseMoreReadableTypeButNarrowOnesDoNotOvergrow() {
        assertEquals(18f, WidgetSizing.dailyTextSp(350, 320), 0f)
        assertEquals(23f, WidgetSizing.upcomingTextSp(350, 300), 0f)
        assertEquals(13f, WidgetSizing.dailyTextSp(245, 320), 0f)
        assertEquals(16f, WidgetSizing.upcomingTextSp(245, 300), 0f)
    }
}
