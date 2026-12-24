package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.WidgetSnapshot
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.MainActivity
import io.github.anaschillin.salah.ui.OfflineDashboard
import java.time.Instant
import java.util.concurrent.Executors

/** Non-exported providers, invoked by the system or their explicit PendingIntents. */
abstract class SalahWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetUpdater.REFRESH_ACTION) {
            WidgetUpdater.refresh(context, goAsync())
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.refresh(context, goAsync())
    }
}

class DailyTimetableWidget : SalahWidgetProvider()
class UpcomingPrayerWidget : SalahWidgetProvider()

object WidgetUpdater {
    const val REFRESH_ACTION = "io.github.anaschillin.salah.widget.REFRESH"
    private val executor = Executors.newSingleThreadExecutor()

    /** Serial refreshes prevent an older snapshot overwriting a later import/delete. */
    fun refresh(context: Context, pending: BroadcastReceiver.PendingResult? = null) {
        val app = context.applicationContext
        executor.execute {
            try {
                val manager = AppWidgetManager.getInstance(app) ?: return@execute
                val daily = manager.getAppWidgetIds(ComponentName(app, DailyTimetableWidget::class.java))
                val upcoming = manager.getAppWidgetIds(ComponentName(app, UpcomingPrayerWidget::class.java))
                if (daily.isEmpty() && upcoming.isEmpty()) return@execute
                val snapshot = loadSnapshot(app)
                if (daily.isNotEmpty()) manager.updateAppWidget(daily, dailyViews(app, snapshot))
                if (upcoming.isNotEmpty()) manager.updateAppWidget(upcoming, upcomingViews(app, snapshot))
            } catch (_: Exception) {
                // A launcher may remove a widget during refresh; never crash the app.
            } finally {
                pending?.finish()
            }
        }
    }

    internal fun loadSnapshot(context: Context, now: Instant = Instant.now()): WidgetSnapshot {
        val hours24 = context.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE)
            .getBoolean("use_24h", true)
        val db = TimetableDb(context)
        return try {
            // Read rows and metadata in the same SQLite transaction as a consistent snapshot.
            val sql = db.readableDatabase
            sql.beginTransactionNonExclusive()
            try {
                WidgetSnapshot.create(db.load(), db.mosqueName(), db.mosqueZone(), now, hours24)
                    .also { sql.setTransactionSuccessful() }
            } finally {
                sql.endTransaction()
            }
        } catch (_: Exception) {
            WidgetSnapshot.create(null, null, null, now, hours24, loadFailed = true)
        } finally {
            db.close()
        }
    }

    private fun attachActions(context: Context, view: RemoteViews, receiver: Class<out SalahWidgetProvider>) {
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val refresh = PendingIntent.getBroadcast(context, 0,
            Intent(context, receiver).setAction(REFRESH_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        view.setOnClickPendingIntent(R.id.widget_body, open)
        view.setOnClickPendingIntent(R.id.widget_refresh, refresh)
    }

    private fun common(view: RemoteViews, snapshot: WidgetSnapshot) {
        view.setTextViewText(R.id.widget_mosque, snapshot.mosque)
        view.setTextViewText(R.id.widget_date, snapshot.date)
        view.setTextViewText(R.id.widget_updated,
            if (snapshot.updated.isEmpty()) "Tap to open app" else "Updated ${snapshot.updated}")
        view.setTextViewText(R.id.widget_status, snapshot.status)
        view.setViewVisibility(R.id.widget_status, if (snapshot.status.isEmpty()) View.GONE else View.VISIBLE)
    }

    internal fun dailyViews(context: Context, snapshot: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_daily).apply {
            common(this, snapshot)
            setViewVisibility(R.id.widget_table, if (snapshot.rows.isEmpty()) View.GONE else View.VISIBLE)
            val names = intArrayOf(R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3, R.id.widget_name_4)
            val beginnings = intArrayOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3, R.id.widget_begin_4)
            val jamaats = intArrayOf(R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2, R.id.widget_jamaat_3, R.id.widget_jamaat_4)
            for (index in names.indices) {
                val row = snapshot.rows.getOrNull(index)
                setTextViewText(names[index], row?.name ?: "—")
                setTextViewText(beginnings[index], row?.beginning ?: "—")
                setTextViewText(jamaats[index], row?.jamaat ?: "—")
            }
            attachActions(context, this, DailyTimetableWidget::class.java)
        }

    internal fun upcomingViews(context: Context, snapshot: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_upcoming).apply {
            common(this, snapshot)
            setTextViewText(R.id.widget_next_salah, snapshot.nextSalah)
            setTextViewText(R.id.widget_next_jamaat, snapshot.nextJamaat)
            attachActions(context, this, UpcomingPrayerWidget::class.java)
        }
}
