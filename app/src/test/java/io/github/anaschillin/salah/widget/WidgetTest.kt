package io.github.anaschillin.salah.widget

import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.OfflineDashboard
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WidgetTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val zone = ZoneId.of("Europe/London")

    @Before fun reset() {
        context.deleteDatabase("salah_offline.db")
        context.getSharedPreferences(OfflineDashboard.PREFS, 0).edit().clear().commit()
    }
    @After fun cleanup() { context.deleteDatabase("salah_offline.db") }

    @Test fun widgetsReadApprovedRowsAndClearAfterDeletion() {
        val db = TimetableDb(context)
        try {
            val table = Timetable(listOf(DayRow(LocalDate.of(2026, 12, 24),
                mapOf(PrayerField.ASR_BEGIN to LocalTime.of(14, 0),
                    PrayerField.ASR_JAMAAT to LocalTime.of(14, 15)))), "test")
            db.approve(table, "Widget Masjid", zone)
            val snapshot = WidgetUpdater.loadSnapshot(context, now)
            assertEquals("Widget Masjid", snapshot.mosque)
            assertTrue(snapshot.nextJamaat.endsWith("14:15"))
            val daily = WidgetUpdater.dailyViews(context, snapshot).apply(context, FrameLayout(context))
            assertEquals("Widget Masjid", daily.findViewById<TextView>(R.id.widget_mosque).text.toString())
            assertEquals("Thu 24 Dec", daily.findViewById<TextView>(R.id.widget_date).text.toString())
            assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_table).visibility)
            assertEquals("14:15", daily.findViewById<TextView>(R.id.widget_jamaat_2).text.toString())
            assertEquals(View.VISIBLE, daily.findViewById<View>(R.id.widget_highlight_2).visibility)
            assertEquals(context.getColor(R.color.widget_highlight_ink),
                daily.findViewById<TextView>(R.id.widget_jamaat_2).currentTextColor)
            val passed = WidgetUpdater.loadSnapshot(context, Instant.parse("2026-12-24T14:16:00Z"))
            WidgetUpdater.dailyViews(context, passed).reapply(context, daily)
            assertEquals(View.GONE, daily.findViewById<View>(R.id.widget_highlight_2).visibility)
            assertEquals(context.getColor(R.color.widget_past),
                daily.findViewById<TextView>(R.id.widget_jamaat_2).currentTextColor)
            val compact = WidgetUpdater.upcomingViews(context, snapshot).apply(context, FrameLayout(context))
            assertTrue(compact.findViewById<TextView>(R.id.widget_next_jamaat).text.toString().endsWith("14:15"))
            val oneRow = WidgetUpdater.upcomingViews(context, snapshot, 286, 76).apply(context, FrameLayout(context))
            assertEquals("14:15", oneRow.findViewById<TextView>(R.id.widget_next_jamaat).text.toString())
            assertEquals("Asr jamaat", oneRow.findViewById<TextView>(R.id.widget_label_jamaat).text.toString())
            assertTrue(oneRow.findViewById<TextView>(R.id.widget_next_jamaat).textSize > oneRow.findViewById<TextView>(R.id.widget_next_salah).textSize)
            assertEquals(View.VISIBLE, oneRow.findViewById<View>(R.id.widget_events).visibility)
            db.erase()
            val empty = WidgetUpdater.loadSnapshot(context, now)
            assertEquals("Import a mosque timetable", empty.status)
            val erased = WidgetUpdater.dailyViews(context, empty).apply(context, FrameLayout(context))
            assertEquals(View.GONE, erased.findViewById<View>(R.id.widget_table).visibility)
            assertEquals("—", erased.findViewById<TextView>(R.id.widget_jamaat_2).text.toString())
        } finally {
            db.close()
        }
    }
}
