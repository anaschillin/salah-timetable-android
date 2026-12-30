package io.github.anaschillin.salah.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.TimetableCoverage
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.MainActivity
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors

/** Re-read the approved end date even when a previously scheduled broadcast arrives late. */
class TimetableReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimetableReminder.refresh(context, goAsync())
    }
}

internal object TimetableReminder {
    const val CHANNEL = "timetable_expiry"
    const val NOTIFICATION_ID = 701
    private const val DELIVERED = "delivered_end"
    private val worker = Executors.newSingleThreadExecutor()

    fun refresh(context: Context, pending: BroadcastReceiver.PendingResult? = null) {
        val app = context.applicationContext
        worker.execute {
            try {
                sync(app, Instant.now())
            } catch (_: Exception) {
                // A failed read or a permission change must never interrupt import or widget updates.
            } finally {
                pending?.finish()
            }
        }
    }

    /** One pending, non-waking reminder. The date is always the mosque's local calendar date. */
    internal fun sync(context: Context, now: Instant) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = PendingIntent.getBroadcast(context, NOTIFICATION_ID,
            Intent(context, TimetableReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        val prefs = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
        // SQLiteOpenHelper does not implement AutoCloseable on API 26.
        val db = TimetableDb(context)
        val saved = try { db.approvedEndAndZone() } finally { db.close() }
        alarms.cancel(operation)
        if (saved == null) {
            manager.cancel(NOTIFICATION_ID)
            prefs.edit().clear().commit()
            return
        }
        val (end, zone) = saved
        val day = TimetableCoverage.reminderDate(end)
        val today = now.atZone(zone).toLocalDate()
        val delivered = prefs.getString(DELIVERED, null) == end.toString()
        if (!delivered || today != day) manager.cancel(NOTIFICATION_ID)
        if (delivered || today.isAfter(day)) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Timetable renewal",
            NotificationManager.IMPORTANCE_LOW).apply {
            description = "One reminder a week before the approved timetable ends"
            setShowBadge(false)
            setSound(null, null)
        })
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val at = day.atTime(9, 0).atZone(zone).toInstant()
        if (now.isBefore(at)) {
            alarms.setWindow(AlarmManager.RTC, at.toEpochMilli(), 600_000L, operation)
            return
        }
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = TimetableCoverage(end, ended = false).message
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_nav_timetable)
            .setContentTitle("Timetable renewal")
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(Duration.between(now, day.plusDays(1).atStartOfDay(zone).toInstant()).toMillis())
            .setContentIntent(open)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        // All callbacks run on the same worker. A dismissed reminder must stay dismissed.
        prefs.edit().putString(DELIVERED, end.toString()).commit()
    }
}
