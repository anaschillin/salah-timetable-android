package io.github.anaschillin.salah.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.Instant

/** One non-waking alarm for the next boundary. Launchers run their own clocks. */
internal object WidgetTiming {
    const val SAMPLE = "00:00:00"

    fun exactAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || runCatching {
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        }.getOrDefault(false)

    fun base(context: Context, target: Instant?, enabled: Boolean): Long? {
        if (!enabled || target == null || !exactAvailable(context)) return null
        val remaining = target.toEpochMilli() - System.currentTimeMillis()
        if (remaining <= 0L) return null
        return SystemClock.elapsedRealtime() + remaining
    }

    /** Reapplication can reuse the very same host view. Stop hidden clocks explicitly. */
    fun bind(views: RemoteViews, id: Int, base: Long?, format: String = "%s") {
        val running = base != null && base > SystemClock.elapsedRealtime()
        views.setChronometerCountDown(id, true)
        // RemoteViews applies the base before the format. Prime the format first so the
        // initial text has its prefix even before the first launcher tick.
        if (running && format != "%s") views.setString(id, "setFormat", format)
        views.setChronometer(id, if (running) base!! else SystemClock.elapsedRealtime(), format, running)
        views.setViewVisibility(id, if (running) View.VISIBLE else View.GONE)
    }

    fun schedule(context: Context, at: Instant?) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = PendingIntent.getBroadcast(context, 1,
            Intent(context, DailyTimetableWidget::class.java).setAction(WidgetUpdater.SCHEDULED_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(operation)
        if (at == null) return
        val trigger = at.toEpochMilli()
        if (exactAvailable(context)) {
            try {
                alarm.setExact(AlarmManager.RTC, trigger, operation)
                return
            } catch (_: SecurityException) {
                // Special access may have changed between the capability check and the call.
            }
        }
        alarm.setWindow(AlarmManager.RTC, trigger, 600_000L, operation)
    }
}
