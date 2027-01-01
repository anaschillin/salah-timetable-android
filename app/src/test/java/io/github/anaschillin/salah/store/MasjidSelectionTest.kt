package io.github.anaschillin.salah.store

import android.widget.FrameLayout
import android.widget.TextView
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.widget.WidgetAppearance
import io.github.anaschillin.salah.widget.WidgetKind
import io.github.anaschillin.salah.widget.WidgetUpdater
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
@Config(sdk = [34])
class MasjidSelectionTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val london = ZoneId.of("Europe/London")
    private val zone = ZoneId.of("Asia/Dubai")
    private val day = LocalDate.of(2027, 3, 28)
    private val now = Instant.parse("2027-03-28T00:00:00Z")
    private val midnight = Instant.parse("2027-03-28T20:00:00Z")
    private lateinit var db: TimetableDb
    private lateinit var home: Masjid
    private lateinit var away: Masjid

    private fun data(date: LocalDate, hour: Int) = Timetable(listOf(DayRow(date,
        mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(hour, 10),
            PrayerField.FAJR_JAMAAT to LocalTime.of(hour, 40)))), "hash-$hour")

    @Before fun setup() {
        app.deleteDatabase("salah_offline.db")
        db = TimetableDb(app)
        db.approve(data(day, 6), "Home", london)
        val table = data(day, 5)
        val review = SavedTimetable(null, null, emptyMap()).review(table, "Away", zone)
        db.approve(table, "Away", zone, review, addMasjid = true)
        val state = checkNotNull(db.selection())
        home = state.primary
        away = state.all.last()
    }

    @After fun clean() {
        db.close()
        app.deleteDatabase("salah_offline.db")
        WidgetAppearance.clear(app)
    }

    @Test fun holidayPersistsUntilLocalMidnightThenReturnsOnceEvenAfterClockChange() {
        db.select(away, lastDay = day, now = now)
        db.close()
        db = TimetableDb(app)
        assertEquals(away, db.selection(midnight.minusMillis(1))?.active)
        assertEquals(day, db.selection(now)?.lastHolidayDay)
        assertEquals(midnight, db.selection(now)?.returnAt)
        assertEquals(home, db.selection(midnight)?.active)
        assertNull(db.selection(now)?.returnAt)
        assertEquals(home, db.selection(now)?.active)
        assertThrows(IllegalArgumentException::class.java) {
            db.select(away, lastDay = day.minusDays(1), now = now)
        }
        db.select(away, lastDay = day, now = now)
        db.select(home, now = now)
        assertNull(db.selection(now)?.returnAt)
        db.select(away, makePrimary = true, now = now)
        assertEquals(away, db.selection(now)?.primary)
        assertEquals(day to zone, db.approvedEndAndZone())
    }

    @Test fun pinnedAndFollowingWidgetsReadIndependentValuesAndNeverBorrowMissingDates() {
        val pinned = WidgetAppearance(masjidId = away.id, showCountdown = false)
        WidgetAppearance.save(app, 12, pinned)
        assertEquals(pinned, WidgetAppearance.read(app, 12))
        assertNull(WidgetAppearance.read(app, 13).masjidId)
        val a = WidgetUpdater.loadSnapshot(app, now)
        val b = WidgetUpdater.loadSnapshot(app, now, fixedId = away.id)
        assertEquals("Home", a.mosque)
        assertEquals("06:10", a.rows.first().beginning)
        assertEquals("Away", b.mosque)
        assertEquals("05:10", b.rows.first().beginning)
        assertEquals(Instant.parse("2027-03-28T01:10:00Z"), b.nextRefresh(now))
        db.select(away, lastDay = day, now = now)
        val later = midnight.minusSeconds(1)
        assertEquals(midnight, WidgetUpdater.loadSnapshot(app, later).nextRefresh(later))
        assertEquals("Home", WidgetUpdater.loadSnapshot(app, midnight).mosque)
        val missing = WidgetUpdater.loadSnapshot(app, midnight, fixedId = away.id)
        assertEquals("Away", missing.mosque)
        assertTrue(missing.rows.isEmpty())
        assertTrue(missing.coverage?.ended == true)
        db.remove(away)
        val removed = WidgetUpdater.loadSnapshot(app, now, fixedId = away.id)
        assertTrue(removed.masjidRemoved)
        assertTrue(removed.rows.isEmpty())
        assertNull(removed.nextRefresh(now))
        for (kind in WidgetKind.entries) {
            val view = kind.views(app, removed, kind.width, kind.height, pinned, 12).apply(app, FrameLayout(app))
            assertEquals("Masjid removed. Tap to choose another.", view.findViewById<TextView>(R.id.widget_status).text)
        }
        WidgetAppearance.remove(app, intArrayOf(12))
        assertNull(WidgetAppearance.read(app, 12).masjidId)
    }

    @Test fun localClockChangeUsesCalendarDaysAndManualSwitchCancelsReturn() {
        db.select(away, makePrimary = true, now = now)
        db.select(home, lastDay = day, now = now)
        // London changes to summer time on 28 March. Midnight is only 23 hours away.
        val end = now.plusSeconds(23 * 3600L)
        assertEquals(end, db.selection(now)?.returnAt)
        db.select(home, now = now)
        assertEquals(home, db.selection(end)?.active)
        assertNull(db.selection(end)?.returnAt)
    }
}
