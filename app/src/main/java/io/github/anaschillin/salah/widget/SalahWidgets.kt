package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.WidgetSnapshot
import io.github.anaschillin.salah.core.WidgetSizing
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

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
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
                for (id in daily) {
                    val options = manager.getAppWidgetOptions(id)
                    val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    manager.updateAppWidget(id, dailyViews(app, snapshot, width, height))
                }
                for (id in upcoming) {
                    val options = manager.getAppWidgetOptions(id)
                    val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    manager.updateAppWidget(id, upcomingViews(app, snapshot, width, height))
                }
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

    private fun common(context: Context, view: RemoteViews, snapshot: WidgetSnapshot) {
        val heading = android.text.SpannableStringBuilder(snapshot.mosque)
        heading.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (snapshot.date.isNotEmpty()) {
            val start = heading.length
            heading.append(" · ").append(snapshot.date)
            heading.setSpan(android.text.style.ForegroundColorSpan(context.getColor(R.color.widget_muted)), start, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        view.setTextViewText(R.id.widget_mosque, heading)
        view.setTextViewText(R.id.widget_updated,
            if (snapshot.updated.isEmpty()) "Tap to open app" else "As of ${snapshot.updated.substringAfter(" · ")}")
        view.setContentDescription(R.id.widget_updated, "As of ${snapshot.updated}")
        view.setTextViewText(R.id.widget_status, snapshot.status)
        view.setViewVisibility(R.id.widget_status, if (snapshot.status.isEmpty()) View.GONE else View.VISIBLE)
    }

    internal fun dailyViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_daily).apply {
            common(context, this, snapshot)
            setViewVisibility(R.id.widget_table, if (snapshot.rows.isEmpty()) View.GONE else View.VISIBLE)
            val size = WidgetSizing.dailyTextSp(widthDp, heightDp)
            setTextViewTextSize(R.id.widget_mosque, TypedValue.COMPLEX_UNIT_SP, minOf(size, 16f))
            for (id in intArrayOf(R.id.widget_heading_prayer, R.id.widget_heading_begin, R.id.widget_heading_jamaat))
                setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, maxOf(11f, size - 2f))
            val names = intArrayOf(R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3, R.id.widget_name_4)
            val beginnings = intArrayOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3, R.id.widget_begin_4)
            val jamaats = intArrayOf(R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2, R.id.widget_jamaat_3, R.id.widget_jamaat_4)
            val backgrounds = intArrayOf(R.id.widget_highlight_0, R.id.widget_highlight_1, R.id.widget_highlight_2, R.id.widget_highlight_3, R.id.widget_highlight_4)
            for (index in names.indices) {
                val row = snapshot.rows.getOrNull(index)
                val highlight = row?.state == WidgetSnapshot.RowState.NEXT_JAMAAT
                val ink = context.getColor(when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> R.color.widget_highlight_ink
                    WidgetSnapshot.RowState.PAST -> R.color.widget_past
                    else -> R.color.widget_ink
                })
                setViewVisibility(backgrounds[index], if (highlight) View.VISIBLE else View.GONE)
                for (id in intArrayOf(names[index], beginnings[index], jamaats[index])) {
                    val value = if (id == beginnings[index]) row?.beginning else row?.jamaat
                    val cellSize = if (id != names[index] && (value?.length ?: 0) > 5) minOf(size, 12f) else size
                    setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, cellSize)
                    setTextColor(id, if (id == beginnings[index] && row?.state != WidgetSnapshot.RowState.PAST && !highlight)
                        context.getColor(R.color.widget_muted) else ink)
                }
                val description = when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> "${row?.name ?: "Prayer"}, next Jamaat as of last refresh"
                    WidgetSnapshot.RowState.PAST -> "${row?.name ?: "Prayer"}, published Jamaat time passed as of last refresh"
                    else -> row?.name ?: "Prayer"
                }
                setContentDescription(names[index], description)
                setTextViewText(names[index], row?.name ?: "—")
                setTextViewText(beginnings[index], row?.beginning ?: "—")
                setTextViewText(jamaats[index], row?.jamaat ?: "—")
            }
            attachActions(context, this, DailyTimetableWidget::class.java)
        }

    internal fun upcomingViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0): RemoteViews {
        val compact = WidgetSizing.compactUpcoming(heightDp)
        val layout = if (compact) R.layout.widget_upcoming else R.layout.widget_upcoming_expanded
        return RemoteViews(context.packageName, layout).apply {
            common(context, this, snapshot)
            setViewVisibility(R.id.widget_events, if (snapshot.status.isEmpty()) View.VISIBLE else View.GONE)
            val jamaat = snapshot.jamaatDisplay
            val salah = snapshot.salahDisplay
            // Native TextView autosizing measures the actual RemoteViews bounds, including
            // host padding, 12-hour time strings and the selected font size.
            setTextViewTextSize(R.id.widget_mosque, TypedValue.COMPLEX_UNIT_SP, if (compact) 14f else 16f)
            fun label(event: WidgetSnapshot.EventDisplay?, suffix: String, fallback: String): String {
                if (event == null) return fallback
                return "${event.name} $suffix" + (event.date?.let { " · $it" } ?: "")
            }
            // A single styled two-line text layout allows the host to size each
            // complete label/time pair against its actual available height.
            fun eventText(title: String, time: String, primary: Boolean, hasDate: Boolean): CharSequence {
                val text = android.text.SpannableStringBuilder(title).append('\n').append(time)
                val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                val split = title.length + 1
                text.setSpan(android.text.style.RelativeSizeSpan(if (primary) 0.30f else if (hasDate) 0.34f else 0.43f), 0, split, flags)
                text.setSpan(android.text.style.ForegroundColorSpan(context.getColor(
                    if (primary) R.color.widget_accent else R.color.widget_muted)), 0, split, flags)
                if (primary) text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, split, flags)
                text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), split, text.length, flags)
                return text
            }
            val primaryLabel = label(jamaat, "jamaat", "Next Jamaat")
            val secondaryLabel = label(salah, "begins", "Next Salah")
            setTextViewText(R.id.widget_next_jamaat, eventText(primaryLabel, jamaat?.time ?: "—", true, jamaat?.date != null))
            setTextViewText(R.id.widget_next_salah, eventText(secondaryLabel, salah?.time ?: "—", false, salah?.date != null))
            attachActions(context, this, UpcomingPrayerWidget::class.java)
        }
    }
}
