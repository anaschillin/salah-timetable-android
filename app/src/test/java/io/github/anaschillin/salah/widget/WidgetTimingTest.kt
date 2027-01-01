package io.github.anaschillin.salah.widget

import android.app.AlarmManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.TextView
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** Keep deterministic fixture dates and offsets even when the test host clock changes. */
internal fun WidgetSnapshot.forHostClock(jamaatMinutes: Int? = null): WidgetSnapshot {
    val sample = requireNotNull(mosqueWidget).jamaat.now
    if (jamaatMinutes != null) assertEquals(sample.plusSeconds(jamaatMinutes * 60L), jamaatTarget)
    val offset = System.currentTimeMillis() - sample.toEpochMilli()
    return copy(jamaatTarget = jamaatTarget?.plusMillis(offset), beginningTarget = beginningTarget?.plusMillis(offset),
        fasting = fasting?.let { it.copy(target = it.target?.plusMillis(offset)) })
}

internal fun assertClock(root: View, id: Int, snapshot: WidgetSnapshot, minutes: Int, beginning: Boolean = false) {
    val clock = root.findViewById<Chronometer>(id)
    assertEquals("Visible clock for ${root.resources.getResourceEntryName(id)}", View.VISIBLE, clock.visibility)
    assertTrue(clock.isCountDown)
    assertTrue(clock.text.isNotEmpty() && "~" !in clock.text)
    val model = requireNotNull(snapshot.mosqueWidget)
    val display = if (beginning) model.beginning else model.jamaat
    assertEquals(display.now.plusSeconds(minutes * 60L), display.next?.at(!beginning))
    // Robolectric pauses elapsedRealtime while real time advances during native font loading.
    // The binding must fall between the fixture sample and the actual observation, with
    // no arbitrary tolerance for slower runners.
    val target = requireNotNull(if (beginning) snapshot.beginningTarget else snapshot.jamaatTarget)
    val remaining = clock.base - SystemClock.elapsedRealtime()
    val observed = target.toEpochMilli() - System.currentTimeMillis()
    assertTrue("Clock has ${remaining}ms left, expected ${observed}..${minutes * 60_000L}",
        remaining in observed..(minutes * 60_000L))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetTimingTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = shadowOf(context.getSystemService(AlarmManager::class.java)!!)
    private fun snapshot(): WidgetSnapshot {
        val row = DayRow(LocalDate.of(2026, 12, 24), mapOf(
            PrayerField.FAJR_BEGIN to LocalTime.of(6, 9), PrayerField.FAJR_JAMAAT to LocalTime.of(7, 0),
            PrayerField.DHUHR_BEGIN to LocalTime.of(12, 12), PrayerField.DHUHR_JAMAAT to LocalTime.of(13, 0),
            PrayerField.ASR_BEGIN to LocalTime.of(14, 12), PrayerField.ASR_JAMAAT to LocalTime.of(15, 0),
            PrayerField.MAGHRIB_BEGIN to LocalTime.of(15, 58), PrayerField.MAGHRIB_JAMAAT to LocalTime.of(16, 1),
            PrayerField.ISHA_BEGIN to LocalTime.of(18, 6), PrayerField.ISHA_JAMAAT to LocalTime.of(18, 15)))
        return WidgetSnapshot.create(Timetable(listOf(row), "fixture"), "Home", ZoneId.of("Europe/London"),
            Instant.parse("2026-12-24T06:00:00Z"), true).forHostClock()
    }

    @Test fun optionalAccessChangesOneNonWakingAlarmAndCanCancelIt() {
        val at = Instant.ofEpochMilli(System.currentTimeMillis() + 270_000L)
        for (granted in listOf(false, true, false)) {
            ShadowAlarmManager.setCanScheduleExactAlarms(granted)
            assertEquals(granted, WidgetTiming.exactAvailable(context))
            WidgetTiming.schedule(context, at)
            val alarm = manager.scheduledAlarms.single()
            assertEquals(AlarmManager.RTC, alarm.type)
            assertEquals(at.toEpochMilli(), alarm.triggerAtMs)
            assertEquals(if (granted) 0L else 600_000L, alarm.windowLengthMs)
            assertEquals(0L, alarm.intervalMs)
        }
        WidgetTiming.schedule(context, null)
        assertTrue(manager.scheduledAlarms.isEmpty())
    }

    @Test @Config(sdk = [26, 30]) fun preAndroid12NeedsNoSettingsRequest() {
        assertTrue(WidgetTiming.exactAvailable(context))
        val target = Instant.ofEpochMilli(System.currentTimeMillis() + 60_000L)
        WidgetTiming.schedule(context, target)
        val alarm = manager.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC, alarm.type)
        assertEquals(0L, alarm.windowLengthMs)
        assertNotNull(WidgetTiming.base(context, target, true))
    }

    @Test fun targetsMustBeFutureEnabledAndPermitted() {
        val target = Instant.ofEpochMilli(System.currentTimeMillis() + 65_321)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertNull(WidgetTiming.base(context, target, true))
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        assertNull(WidgetTiming.base(context, target, false))
        assertNull(WidgetTiming.base(context, null, true))
        assertNull(WidgetTiming.base(context, target.minusSeconds(66), true))
        val base = requireNotNull(WidgetTiming.base(context, target, true))
        assertEquals(65_321.0, (base - SystemClock.elapsedRealtime()).toDouble(), 100.0)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun switchingAccessReappliesLiveClocksAndRetainsPublishedValues() {
        val snap = snapshot()
        val style = WidgetAppearance(hubModules = WidgetAppearance.HubModule.COUNTDOWN.bit)
        for ((kind, clockId, publishedId) in listOf(
            Triple(WidgetKind.UPCOMING, R.id.widget_next_countdown, R.id.widget_next_jamaat),
            Triple(WidgetKind.SQUARE, R.id.widget_square_countdown, R.id.widget_square_time),
            Triple(WidgetKind.HUB, R.id.hub_countdown_time, R.id.hub_published_time))) {
            fun views() = kind.views(context, snap, 330, 245, style)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            val root = views().apply(context, FrameLayout(context))
            assertClock(root, clockId, snap, 60)
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            views().reapply(context, root)
            assertEquals(View.GONE, root.findViewById<View>(clockId).visibility)
            val published = root.findViewById<TextView>(publishedId)
            assertEquals(View.VISIBLE, published.visibility)
            assertEquals("07:00", published.text.toString())
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            views().reapply(context, root)
            assertClock(root, clockId, snap, 60)
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun deniedAccessSuppressesEveryClockIncludingResizedLayouts() {
        val snap = snapshot()
        fun verify(view: View) {
            if (view is Chronometer) assertEquals(View.GONE, view.visibility)
            if (view is TextView) assertFalse(view.text.toString().contains("in ~"))
            if (view is ViewGroup) for (i in 0 until view.childCount) verify(view.getChildAt(i))
        }
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        for (kind in WidgetKind.entries) for (h in listOf(kind.height, 64, 245)) {
            verify(kind.views(context, snap, 360, h, WidgetAppearance(hubModules = 9)).apply(context, FrameLayout(context)))
        }
    }
}
