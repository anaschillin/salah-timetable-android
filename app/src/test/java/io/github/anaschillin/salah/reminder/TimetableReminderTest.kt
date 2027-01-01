package io.github.anaschillin.salah.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import io.github.anaschillin.salah.core.DayRow
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimetableReminderTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(NotificationManager::class.java)!!
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java)!!)
    private val end = LocalDate.of(2027, 4, 1)
    private val zone = ZoneId.of("Europe/London")
    // The reminder date and expiry straddle the UK spring clock change.
    private val due = Instant.parse("2027-03-25T09:00:00Z")
    private fun sync(at: Instant) = TimetableReminder.sync(app, at)
    private fun save(date: LocalDate = end, mosqueZone: ZoneId = zone) {
        val table = Timetable(listOf(DayRow(date, mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(6, 0)))), "fixture")
        val db = TimetableDb(app)
        try {
            db.approve(table, "My Mosque", mosqueZone, db.saved().review(table, "My Mosque", mosqueZone))
        } finally { db.close() }
    }

    private fun erase() {
        val db = TimetableDb(app)
        try { db.erase() } finally { db.close() }
    }

    @Before fun reset() {
        app.deleteDatabase("salah_offline.db")
        app.getSharedPreferences(TimetableReminder.CHANNEL, Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(manager).setNotificationsEnabled(true)
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
        }
    }

    @After fun cleanup() {
        manager.cancelAll()
        app.deleteDatabase("salah_offline.db")
    }

    @Test @Config(sdk = [26, 34]) fun oneSilentNotificationAtNineWithoutExactAccessOrWidgets() {
        save()
        sync(due.minusSeconds(86_400))
        sync(due.minusSeconds(1))
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC, alarm.type)
        assertEquals(due.toEpochMilli(), alarm.triggerAtMs)
        assertEquals(600_000L, alarm.windowLengthMs)
        assertEquals(0L, alarm.intervalMs)
        assertTrue(manager.activeNotifications.isEmpty())
        sync(due)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        val posted = manager.activeNotifications.single().notification
        assertEquals(TimetableReminder.CHANNEL, posted.channelId)
        val channel = requireNotNull(manager.getNotificationChannel(posted.channelId))
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertEquals("Timetable ends Thu 1 Apr. Import the next one.", posted.extras.getCharSequence(Notification.EXTRA_TEXT))
        val open = shadowOf(requireNotNull(posted.contentIntent)).savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertTrue(open.getBooleanExtra(MainActivity.OPEN_SETTINGS, false))
        manager.cancel(TimetableReminder.NOTIFICATION_ID)
        sync(due.plusSeconds(30))
        sync(due.plusSeconds(3600))
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun sameDayRecoveryUsesMosqueDateAndNeverPostsOnALaterDay() {
        save(end, ZoneId.of("Asia/Dubai"))
        sync(Instant.parse("2027-03-24T22:00:00Z"))
        assertEquals(Instant.parse("2027-03-25T05:00:00Z").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        sync(Instant.parse("2027-03-25T19:59:59Z"))
        assertEquals(1, manager.activeNotifications.size)
        sync(Instant.parse("2027-03-25T20:00:00Z"))
        assertTrue(manager.activeNotifications.isEmpty())
        save(end.plusDays(1), ZoneId.of("Asia/Dubai"))
        sync(Instant.parse("2027-03-26T20:00:00Z"))
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun renewalAndEraseCancelBothPostedAndPendingReminders() {
        sync(due)
        assertTrue(manager.activeNotifications.isEmpty())
        save()
        sync(due)
        assertEquals(1, manager.activeNotifications.size)
        save(end.plusYears(1))
        sync(due.plusSeconds(60))
        assertTrue(manager.activeNotifications.isEmpty())
        val nextDue = end.plusYears(1).minusDays(7).atTime(9, 0).atZone(zone).toInstant()
        assertEquals(nextDue.toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        // Replacing an earlier year cannot move the reminder away from the latest saved date.
        save(end.minusDays(1))
        sync(due.plusSeconds(120))
        assertEquals(nextDue.toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        erase()
        sync(due.plusSeconds(180))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        sync(nextDue)
        assertTrue(manager.activeNotifications.isEmpty())
        save()
        sync(due)
        assertEquals(1, manager.activeNotifications.size)
        erase()
        sync(due)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun holidayDoesNotChangeOrDuplicateThePrimaryReminder() {
        save()
        val db = TimetableDb(app)
        try {
            val zoneAway = ZoneId.of("Asia/Dubai")
            val table = Timetable(listOf(DayRow(end.plusMonths(1),
                mapOf(PrayerField.FAJR_BEGIN to LocalTime.of(5, 30)))), "other")
            val review = io.github.anaschillin.salah.store.SavedTimetable(null, null, emptyMap())
                .review(table, "Second", zoneAway)
            db.approve(table, "Second", zoneAway, review, addMasjid = true)
            val state = checkNotNull(db.selection())
            db.select(state.all.last(), lastDay = end, now = due.minusSeconds(60))
            sync(due.minusSeconds(60))
            assertEquals(due.toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
            sync(due)
            assertEquals(1, manager.activeNotifications.size)
            manager.cancel(TimetableReminder.NOTIFICATION_ID)
            db.select(state.primary, now = due.plusSeconds(30))
            sync(due.plusSeconds(30))
            assertTrue(manager.activeNotifications.isEmpty())
            assertTrue(alarms.scheduledAlarms.isEmpty())
        } finally { db.close() }
    }

    @Test fun denialAndRevocationDoNotScheduleOrSend() {
        save()
        sync(due.minusSeconds(60))
        assertEquals(1, alarms.scheduledAlarms.size)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        sync(due.minusSeconds(30))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        sync(due)
        assertTrue(manager.activeNotifications.isEmpty())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(false)
        sync(due)
        assertTrue(manager.activeNotifications.isEmpty())
        shadowOf(manager).setNotificationsEnabled(true)
        sync(due.plusSeconds(60))
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test fun onlyExplicitActionAsksForNotificationsAndRepeatTapOpensSystemSettings() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val shadow = shadowOf(activity)
            assertNull(shadow.lastRequestedPermission)
            activity.manageExpiryNotification()
            assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), shadow.lastRequestedPermission.requestedPermissions)
            activity.manageExpiryNotification()
            val intent = shadow.nextStartedActivity
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
            assertEquals(activity.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        } finally { controller.pause().stop().destroy() }
    }
}
