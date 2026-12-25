package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.app.AlarmManager
import android.os.PowerManager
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
        if (intent.action in listOf(WidgetUpdater.REFRESH_ACTION, WidgetUpdater.SCHEDULED_ACTION,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            WidgetUpdater.refresh(context, goAsync())
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.refresh(context, goAsync())
    }

    override fun onDisabled(context: Context) {
        WidgetUpdater.refresh(context, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        WidgetUpdater.refresh(context, goAsync())
    }
}

class DailyTimetableWidget : SalahWidgetProvider()
class UpcomingPrayerWidget : SalahWidgetProvider()
class SquareJamaatWidget : SalahWidgetProvider()
class JamaatStripWidget : SalahWidgetProvider()

object WidgetUpdater {
    const val REFRESH_ACTION = "io.github.anaschillin.salah.widget.REFRESH"
    const val SCHEDULED_ACTION = "io.github.anaschillin.salah.widget.SCHEDULED_REFRESH"
    private const val REFRESH_PREFS = "widget_refresh_state"
    private val executor = Executors.newSingleThreadExecutor()

    /** Serial refreshes prevent an older snapshot overwriting a later import/delete. */
    fun refresh(context: Context, pending: BroadcastReceiver.PendingResult? = null) {
        val app = context.applicationContext
        executor.execute {
            try {
                val manager = AppWidgetManager.getInstance(app) ?: return@execute
                val daily = manager.getAppWidgetIds(ComponentName(app, DailyTimetableWidget::class.java))
                val upcoming = manager.getAppWidgetIds(ComponentName(app, UpcomingPrayerWidget::class.java))
                val square = manager.getAppWidgetIds(ComponentName(app, SquareJamaatWidget::class.java))
                val strip = manager.getAppWidgetIds(ComponentName(app, JamaatStripWidget::class.java))
                if (daily.isEmpty() && upcoming.isEmpty() && square.isEmpty() && strip.isEmpty()) {
                    schedule(app, null)
                    return@execute
                }
                val now = Instant.now()
                val snapshot = loadSnapshot(app, now)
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
                for (id in square) manager.updateAppWidget(id, squareViews(app, snapshot))
                for (id in strip) {
                    val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    manager.updateAppWidget(id, stripViews(app, snapshot, width))
                }
                val interactive = app.getSystemService(PowerManager::class.java)?.isInteractive == true
                schedule(app, snapshot.nextRefresh(now, interactive, upcoming.isNotEmpty() || square.isNotEmpty()))
            } catch (_: Exception) {
                // A launcher may remove a widget during refresh; never crash the app.
            } finally {
                pending?.finish()
            }
        }
    }

    /** One non-wakeup, inexact alarm. No permission or idle wakeups; the host can delay delivery. */
    private fun schedule(context: Context, at: Instant?) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = PendingIntent.getBroadcast(context, 1,
            Intent(context, DailyTimetableWidget::class.java).setAction(SCHEDULED_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(operation)
        if (at != null) {
            alarm.set(AlarmManager.RTC, maxOf(at.toEpochMilli(), System.currentTimeMillis() + 500L), operation)
        }
    }

    internal fun loadSnapshot(context: Context, now: Instant = Instant.now()): WidgetSnapshot {
        val hours24 = context.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE)
            .getBoolean("use_24h", true)
        val db = TimetableDb(context)
        val prefs = context.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE)
        val snapshot = try {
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
        // Do not show a normal timestamp on a freshly read snapshot. On a read
        // failure, expose the last successful stamp if known, but never cached times.
        return when {
            snapshot.stale -> snapshot.copy(updated = prefs.getString("last_success", "") ?: "")
            snapshot.status.isEmpty() -> snapshot.also { prefs.edit().putString("last_success", it.updated).apply() }
            else -> snapshot.also { prefs.edit().remove("last_success").apply() }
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

    private fun styledHeading(context: Context, name: String, date: String): CharSequence {
        val heading = android.text.SpannableStringBuilder(name)
        heading.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (date.isNotEmpty()) {
            val start = heading.length
            heading.append(" · ").append(date)
            heading.setSpan(android.text.style.ForegroundColorSpan(context.getColor(R.color.widget_muted)), start, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return heading
    }

    private fun common(context: Context, view: RemoteViews, snapshot: WidgetSnapshot, date: String = snapshot.date) {
        view.setTextViewText(R.id.widget_mosque, styledHeading(context, snapshot.mosque, date))
        view.setTextViewText(R.id.widget_updated,
            if (snapshot.updated.isEmpty()) "" else "As of ${snapshot.updated}")
        view.setViewVisibility(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) View.VISIBLE else View.GONE)
        view.setContentDescription(R.id.widget_updated, "As of ${snapshot.updated}")
        view.setTextViewText(R.id.widget_status, snapshot.status)
        view.setViewVisibility(R.id.widget_status, if (snapshot.status.isEmpty()) View.GONE else View.VISIBLE)
    }

    internal fun dailyViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_daily).apply {
            common(context, this, snapshot, snapshot.dailyDate)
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
                val detail = row?.context
                val name = row?.name ?: "—"
                val styled = android.text.SpannableStringBuilder(name)
                val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                styled.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, name.length, flags)
                if (detail != null) {
                    val start = styled.length
                    styled.append('\n').append(detail)
                    styled.setSpan(android.text.style.RelativeSizeSpan(0.65f), start, styled.length, flags)
                    styled.setSpan(android.text.style.ForegroundColorSpan(
                        if (highlight || row?.state == WidgetSnapshot.RowState.PAST) ink else context.getColor(R.color.widget_muted)),
                        start, styled.length, flags)
                    if (heightDp in 1..190) setTextViewTextSize(names[index], TypedValue.COMPLEX_UNIT_SP, minOf(size, 11f))
                }
                setTextViewText(names[index], styled)
                setContentDescription(names[index], if (detail == null) description else "$description, $detail")
                setTextViewText(beginnings[index], row?.beginning ?: "—")
                setTextViewText(jamaats[index], row?.jamaat ?: "—")
            }
            attachActions(context, this, DailyTimetableWidget::class.java)
        }

    internal fun upcomingViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0): RemoteViews {
        val compact = WidgetSizing.compactUpcoming(heightDp)
        val layout = if (compact) R.layout.widget_upcoming else R.layout.widget_upcoming_expanded
        return RemoteViews(context.packageName, layout).apply {
            val jamaat = snapshot.jamaatDisplay
            val salah = snapshot.salahDisplay
            val eventDate = jamaat?.date?.takeIf { it == salah?.date } ?: snapshot.date
            common(context, this, snapshot, eventDate)
            setViewVisibility(R.id.widget_events, if (snapshot.status.isEmpty()) View.VISIBLE else View.GONE)
            // Native TextView autosizing measures the actual RemoteViews bounds, including
            // host padding, 12-hour time strings and the selected font size.
            setTextViewTextSize(R.id.widget_mosque, TypedValue.COMPLEX_UNIT_SP, if (compact) 14f else 16f)
            fun label(event: WidgetSnapshot.EventDisplay?, suffix: String, fallback: String): String {
                if (event == null) return fallback
                return "${event.name} $suffix" + (event.date?.takeIf { it != eventDate }?.let { " · $it" } ?: "")
            }
            // A single styled two-line text layout allows the host to size each
            // complete label/time pair against its actual available height.
            fun eventText(title: String, time: String, primary: Boolean): CharSequence {
                val text = android.text.SpannableStringBuilder(title).append('\n').append(time)
                val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                val split = title.length + 1
                text.setSpan(android.text.style.RelativeSizeSpan(if (primary) 0.30f else 0.42f), 0, split, flags)
                text.setSpan(android.text.style.ForegroundColorSpan(context.getColor(
                    if (primary) R.color.widget_accent else R.color.widget_muted)), 0, split, flags)
                if (primary) text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, split, flags)
                text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), split, text.length, flags)
                return text
            }
            val primaryLabel = label(jamaat, "jamaat", "Next Jamaat") +
                (snapshot.jamaatCountdown?.let { " · in ~$it" } ?: "")
            val secondaryLabel = label(salah, "begins", "Next Salah")
            setTextViewText(R.id.widget_next_jamaat, eventText(primaryLabel, jamaat?.time ?: "—", true))
            setTextViewText(R.id.widget_next_salah, eventText(secondaryLabel, salah?.time ?: "—", false))
            setContentDescription(R.id.widget_next_jamaat, "$primaryLabel, ${jamaat?.time ?: "—"}, ${jamaat?.date ?: eventDate}. Estimate as of ${snapshot.updated}")
            setContentDescription(R.id.widget_next_salah, "$secondaryLabel, ${salah?.time ?: "—"}, ${salah?.date ?: eventDate}")
            attachActions(context, this, UpcomingPrayerWidget::class.java)
        }
    }

    internal fun squareViews(context: Context, snapshot: WidgetSnapshot): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_square).apply {
            val event = snapshot.jamaatDisplay
            val date = event?.date ?: snapshot.date
            setTextViewText(R.id.widget_mosque, snapshot.mosque)
            setTextViewText(R.id.widget_date, date)
            setTextViewText(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) "As of ${snapshot.updated}" else "")
            setViewVisibility(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) View.VISIBLE else View.GONE)
            val status = snapshot.status.ifEmpty { if (event == null) "No next Jamaat" else "" }
            setTextViewText(R.id.widget_status, status)
            setViewVisibility(R.id.widget_status, if (status.isEmpty()) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.widget_events, if (status.isEmpty()) View.VISIBLE else View.GONE)
            val label = event?.let { "${it.name} Jamaat" } ?: "Next Jamaat"
            val time = event?.time ?: "—"
            val countdown = snapshot.jamaatCountdown?.let { "in ~$it" }
            val content = android.text.SpannableStringBuilder(label).append('\n')
            val timeStart = content.length
            content.append(time)
            val timeEnd = content.length
            if (countdown != null) content.append('\n').append(countdown)
            val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            content.setSpan(android.text.style.RelativeSizeSpan(0.38f), 0, timeStart, flags)
            content.setSpan(android.text.style.ForegroundColorSpan(context.getColor(R.color.widget_accent)), 0, timeStart, flags)
            content.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, timeStart, flags)
            content.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), timeStart, timeEnd, flags)
            if (countdown != null) {
                content.setSpan(android.text.style.RelativeSizeSpan(0.34f), timeEnd, content.length, flags)
                content.setSpan(android.text.style.ForegroundColorSpan(context.getColor(R.color.widget_muted)), timeEnd, content.length, flags)
            }
            setTextViewText(R.id.widget_square_time, content)
            setContentDescription(R.id.widget_events, "${event?.name ?: "Next"} Jamaat, ${event?.time ?: "unavailable"}, $date. Approximate countdown ${snapshot.jamaatCountdown ?: "unavailable"} as of ${snapshot.updated}")
            attachActions(context, this, SquareJamaatWidget::class.java)
        }

    internal fun stripViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_jamaat_strip).apply {
            val narrow = widthDp in 1..279
            val hasRows = snapshot.status.isEmpty() && snapshot.rows.isNotEmpty()
            val status = snapshot.status.ifEmpty { if (!hasRows) "No approved times for this date" else "" }
            val event = snapshot.jamaatDisplay
            val date = if (narrow) event?.date ?: snapshot.date else snapshot.dailyDate
            setTextViewText(R.id.widget_mosque, styledHeading(context, "Jamaat", date))
            setContentDescription(R.id.widget_mosque, "${snapshot.mosque}, Jamaat, $date")
            val stamp = if (snapshot.stale && snapshot.updated.isNotEmpty()) "\nAs of ${snapshot.updated}" else ""
            val fallback = if (!hasRows) status + stamp else event?.let { "Next: ${it.name} · ${it.time}" } ?: "No next Jamaat"
            setTextViewText(R.id.widget_status, fallback)
            setViewVisibility(R.id.widget_status, if (!hasRows || narrow) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_events, if (hasRows && !narrow) View.VISIBLE else View.GONE)
            val ids = intArrayOf(R.id.widget_strip_0, R.id.widget_strip_1, R.id.widget_strip_2, R.id.widget_strip_3, R.id.widget_strip_4)
            val labels = intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_label_1, R.id.widget_strip_label_2, R.id.widget_strip_label_3, R.id.widget_strip_label_4)
            for (i in ids.indices) {
                val row = snapshot.rows.getOrNull(i)
                val name = row?.name ?: "—"
                val prefix = when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> "›"
                    WidgetSnapshot.RowState.PAST -> "✓"
                    else -> ""
                }
                val label = prefix + name
                val time = row?.jamaat ?: "—"
                val ink = when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> R.color.widget_accent
                    WidgetSnapshot.RowState.PAST -> R.color.widget_past
                    else -> R.color.widget_ink
                }
                setTextColor(labels[i], context.getColor(ink))
                setTextColor(ids[i], context.getColor(ink))
                setTextViewText(labels[i], label)
                // Keep AM/PM readable without forcing a long 12-hour string into a narrow cell.
                setTextViewText(ids[i], time.replace(' ', '\n'))
                val state = when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> ", next as of last refresh"
                    WidgetSnapshot.RowState.PAST -> ", passed as of last refresh"
                    else -> ""
                }
                setContentDescription(ids[i], "$name Jamaat, $time$state")
                setContentDescription(labels[i], "$name$state")
            }
            attachActions(context, this, JamaatStripWidget::class.java)
        }
}
