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
import android.util.SizeF
import android.os.Build
import android.content.res.Configuration
import android.graphics.Typeface
import android.text.TextPaint
import android.text.StaticLayout
import android.text.Layout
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

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetAppearance.remove(context, appWidgetIds)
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
                for ((kind, ids) in listOf(WidgetKind.DAILY to daily, WidgetKind.UPCOMING to upcoming,
                    WidgetKind.SQUARE to square, WidgetKind.STRIP to strip)) {
                    for (id in ids) manager.updateAppWidget(id,
                        sizedViews(app, kind, snapshot, manager.getAppWidgetOptions(id), WidgetAppearance.read(app, id)))
                }
                val interactive = app.getSystemService(PowerManager::class.java)?.isInteractive == true
                val hasCountdown = (upcoming.asSequence() + square.asSequence()).any { WidgetAppearance.read(app, it).showCountdown }
                schedule(app, snapshot.nextRefresh(now, interactive, hasCountdown))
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

    internal fun saveAppearance(context: Context, id: Int, kind: WidgetKind, appearance: WidgetAppearance,
        complete: (Boolean) -> Unit) {
        val app = context.applicationContext
        executor.execute {
            val success = runCatching {
                val manager = AppWidgetManager.getInstance(app)
                if (WidgetKind.forId(app, manager, id) != kind) false else {
                    val options = manager.getAppWidgetOptions(id)
                    // Render all supported host dimensions before saving preferences.
                    manager.updateAppWidget(id, sizedViews(app, kind, loadSnapshot(app), options, appearance))
                    if (WidgetKind.forId(app, manager, id) != kind) false else {
                        WidgetAppearance.save(app, id, appearance)
                        true
                    }
                }
            }.getOrDefault(false)
            if (success) refresh(app)
            android.os.Handler(android.os.Looper.getMainLooper()).post { complete(success) }
        }
    }

    /** API 31+ hosts can select a RemoteViews for their actual size (including rotation).
     * Older hosts get the correctly paired portrait/landscape dimensions, not min/min. */
    internal fun sizedViews(context: Context, kind: WidgetKind, snapshot: WidgetSnapshot,
        options: Bundle, appearance: WidgetAppearance): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width in 48f..1600f && it.height in 48f..1600f }.distinct().take(16)
            if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith {
                kind.views(context, snapshot, it.width.toInt(), it.height.toInt(), appearance)
            })
        }
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val w = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
            else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: kind.width
        val h = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: kind.height
        return kind.views(context, snapshot, w, h, appearance)
    }

    /** Measure real font metrics, including spans and user font scaling. Explicit sizes
     * avoid launcher-dependent TextView autosize results and keep peer columns uniform. */
    private fun fitSp(context: Context, text: CharSequence, width: Float, height: Float,
        max: Int, bold: Boolean = false, lines: Int = 1): Float {
        val metrics = context.resources.displayMetrics
        val w = ((width - 1) * metrics.density).toInt().coerceAtLeast(1)
        val h = ((height - 1.5f) * metrics.density).toInt().coerceAtLeast(1)
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        for (sp in max downTo 7) {
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), metrics)
            val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            // TextView includes extra line spacing for fallback fonts (e.g. ✓).
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
            val layout = builder.build()
            if (layout.lineCount <= lines && layout.height <= h &&
                (0 until layout.lineCount).all { layout.getLineWidth(it) <= w }) return sp.toFloat()
        }
        return 7f
    }

    private fun RemoteViews.font(id: Int, sp: Float) =
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)

    internal fun loadSnapshot(context: Context, now: Instant = Instant.now(), trackRefresh: Boolean = true): WidgetSnapshot {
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
            !trackRefresh -> snapshot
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

    private fun styledHeading(colors: WidgetColors, name: String, date: String): CharSequence {
        val heading = android.text.SpannableStringBuilder(name)
        if (heading.isNotEmpty()) heading.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (date.isNotEmpty()) {
            val start = heading.length
            if (heading.isNotEmpty()) heading.append(" · ")
            heading.append(date)
            heading.setSpan(android.text.style.ForegroundColorSpan(colors.muted), start, heading.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return heading
    }

    private fun base(view: RemoteViews, colors: WidgetColors) {
        view.setInt(R.id.widget_body, "setBackgroundResource", colors.background)
        view.setTextColor(R.id.widget_mosque, colors.ink)
        view.setTextColor(R.id.widget_status, colors.muted)
        view.setTextColor(R.id.widget_refresh, colors.accent)
    }

    private fun common(view: RemoteViews, snapshot: WidgetSnapshot, date: String, appearance: WidgetAppearance, colors: WidgetColors) {
        base(view, colors)
        view.setTextColor(R.id.widget_updated, colors.muted)
        val mosque = snapshot.mosque.takeIf { appearance.showMosque }.orEmpty()
        view.setTextViewText(R.id.widget_mosque, mosque)
        view.setContentDescription(R.id.widget_mosque, mosque)
        view.setViewVisibility(R.id.widget_mosque, if (mosque.isEmpty()) View.GONE else View.VISIBLE)
        view.setTextViewText(R.id.widget_date, date)
        view.setTextColor(R.id.widget_date, colors.muted)
        view.setContentDescription(R.id.widget_date, date)
        view.setTextViewText(R.id.widget_updated,
            if (snapshot.updated.isEmpty()) "" else "As of ${snapshot.updated}")
        view.setViewVisibility(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) View.VISIBLE else View.GONE)
        view.setContentDescription(R.id.widget_updated, "As of ${snapshot.updated}")
        view.setTextViewText(R.id.widget_status, snapshot.status)
        view.setViewVisibility(R.id.widget_status, if (snapshot.status.isEmpty()) View.GONE else View.VISIBLE)
    }

    internal fun dailyViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0, appearance: WidgetAppearance = WidgetAppearance()): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_daily).apply {
            val colors = WidgetColors.resolve(context, appearance.theme)
            common(this, snapshot, snapshot.dailyDate, appearance, colors)
            setViewVisibility(R.id.widget_table, if (snapshot.rows.isEmpty()) View.GONE else View.VISIBLE)
            val showMosque = appearance.showMosque && snapshot.mosque.isNotEmpty()
            setViewVisibility(R.id.widget_header_spacer, if (showMosque) View.INVISIBLE else View.GONE)
            font(R.id.widget_date, if (showMosque) 12f else fitSp(context, snapshot.dailyDate,
                ((widthDp.takeIf { it > 0 } ?: 286) - 80).toFloat(), 20f, 16))
            val size = WidgetSizing.dailyTextSp(widthDp, heightDp, snapshot.rows.count { it.context != null }, showMosque)
            setTextViewTextSize(R.id.widget_mosque, TypedValue.COMPLEX_UNIT_SP, minOf(size, 16f))
            for (id in intArrayOf(R.id.widget_heading_prayer, R.id.widget_heading_begin, R.id.widget_heading_jamaat)) {
                setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, maxOf(11f, size - 2f))
                setTextColor(id, colors.muted)
            }
            val names = intArrayOf(R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3, R.id.widget_name_4)
            val beginnings = intArrayOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3, R.id.widget_begin_4)
            val jamaats = intArrayOf(R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2, R.id.widget_jamaat_3, R.id.widget_jamaat_4)
            val backgrounds = intArrayOf(R.id.widget_highlight_0, R.id.widget_highlight_1, R.id.widget_highlight_2, R.id.widget_highlight_3, R.id.widget_highlight_4)
            for (index in names.indices) {
                val row = snapshot.rows.getOrNull(index)
                val highlight = row?.state == WidgetSnapshot.RowState.NEXT_JAMAAT
                val ink = when (row?.state) {
                    WidgetSnapshot.RowState.NEXT_JAMAAT -> colors.highlightInk
                    WidgetSnapshot.RowState.PAST -> if (appearance.dimPast) colors.past else colors.ink
                    else -> colors.ink
                }
                setInt(backgrounds[index], "setBackgroundResource", colors.highlightBackground)
                setViewVisibility(backgrounds[index], if (highlight) View.VISIBLE else View.GONE)
                for (id in intArrayOf(names[index], beginnings[index], jamaats[index])) {
                    val value = if (id == beginnings[index]) row?.beginning else row?.jamaat
                    val cellSize = if (id == names[index]) size else WidgetSizing.dailyTimeSp(widthDp, size, (value?.length ?: 0) > 5)
                    setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, cellSize)
                    setTextColor(id, if (id == beginnings[index] && row?.state != WidgetSnapshot.RowState.PAST && !highlight)
                        colors.muted else ink)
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
                        if (highlight || row?.state == WidgetSnapshot.RowState.PAST) ink else colors.muted),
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

    internal fun upcomingViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0, appearance: WidgetAppearance = WidgetAppearance()): RemoteViews {
        val compact = WidgetSizing.compactUpcoming(heightDp)
        val layout = if (compact) R.layout.widget_upcoming else R.layout.widget_upcoming_expanded
        return RemoteViews(context.packageName, layout).apply {
            val jamaat = snapshot.jamaatDisplay
            val salah = snapshot.salahDisplay
            val eventDate = jamaat?.date?.takeIf { it == salah?.date } ?: snapshot.date
            val colors = WidgetColors.resolve(context, appearance.theme)
            common(this, snapshot, eventDate, appearance, colors)
            font(R.id.widget_date, if (appearance.showMosque && snapshot.mosque.isNotEmpty()) 12f
                else fitSp(context, eventDate, ((widthDp.takeIf { it > 0 } ?: 286) - 84).toFloat(),
                    if (compact) 18f else 24f, 16))
            setTextColor(R.id.widget_next_jamaat, colors.ink)
            setTextColor(R.id.widget_next_salah, colors.ink)
            setViewVisibility(R.id.widget_events, if (snapshot.status.isEmpty()) View.VISIBLE else View.GONE)
            // Size the labels and matching time fields against the reported host bounds.
            setTextViewTextSize(R.id.widget_mosque, TypedValue.COMPLEX_UNIT_SP, if (compact) 14f else 16f)
            fun label(event: WidgetSnapshot.EventDisplay?, suffix: String, fallback: String): String {
                if (event == null) return fallback
                return "${event.name} $suffix" + (event.date?.takeIf { it != eventDate }?.let { " · $it" } ?: "")
            }
            // Separate labels from the time fields so the countdown cannot shrink
            // one prayer time relative to the other. Both time fields share equal
            // width, height, gravity axis and font weight.
            val primaryLabel = label(jamaat, "jamaat", "Next Jamaat") +
                (snapshot.jamaatCountdown?.takeIf { appearance.showCountdown }?.let { " · in ~$it" } ?: "")
            val secondaryLabel = label(salah, "begins", "Next Salah")
            setTextColor(R.id.widget_next_jamaat_label, colors.accent)
            setTextColor(R.id.widget_next_salah_label, colors.muted)
            setTextViewText(R.id.widget_next_jamaat_label, primaryLabel)
            setTextViewText(R.id.widget_next_salah_label, secondaryLabel)
            setTextViewText(R.id.widget_next_jamaat, jamaat?.time ?: "—")
            setTextViewText(R.id.widget_next_salah, salah?.time ?: "—")
            val w = ((widthDp.takeIf { it > 0 } ?: 286) - 36) / 2f
            val h = ((heightDp.takeIf { it > 0 } ?: 130) - (if (compact) 38 else 72)).coerceAtLeast(16)
            // The countdown is inline, so hiding it frees horizontal label space,
            // not an extra row. Keep the time allocation stable and refit each label.
            val labelH = h * if (compact) 0.4f else 0.325f
            val valueH = h - labelH
            val size = minOf(fitSp(context, jamaat?.time ?: "—", w, valueH, 72, true),
                fitSp(context, salah?.time ?: "—", w, valueH, 72, true))
            font(R.id.widget_next_jamaat, size)
            font(R.id.widget_next_salah, size)
            font(R.id.widget_next_jamaat_label, fitSp(context, primaryLabel, w, labelH, 24, true))
            font(R.id.widget_next_salah_label, fitSp(context, secondaryLabel, w, labelH, 24, true))

            setContentDescription(R.id.widget_next_jamaat, "$primaryLabel, ${jamaat?.time ?: "—"}, ${jamaat?.date ?: eventDate}." +
                if (appearance.showCountdown && snapshot.jamaatCountdown != null) " Estimate as of ${snapshot.updated}" else "")
            setContentDescription(R.id.widget_next_salah, "$secondaryLabel, ${salah?.time ?: "—"}, ${salah?.date ?: eventDate}")
            attachActions(context, this, UpcomingPrayerWidget::class.java)
        }
    }

    internal fun squareViews(context: Context, snapshot: WidgetSnapshot, appearance: WidgetAppearance = WidgetAppearance(), widthDp: Int = 144, heightDp: Int = 160): RemoteViews =
        RemoteViews(context.packageName, if ((snapshot.jamaatDisplay?.time?.length ?: 0) > 5)
            R.layout.widget_square_12h else R.layout.widget_square).apply {
            val event = snapshot.jamaatDisplay
            val date = event?.date ?: snapshot.date
            val colors = WidgetColors.resolve(context, appearance.theme)
            base(this, colors)
            setTextColor(R.id.widget_date, colors.muted)
            setTextColor(R.id.widget_updated, colors.muted)
            setTextColor(R.id.widget_square_time, colors.ink)
            val showMosque = appearance.showMosque && snapshot.mosque.isNotEmpty()
            setTextViewText(R.id.widget_mosque, if (showMosque) snapshot.mosque else "")
            setViewVisibility(R.id.widget_mosque, if (showMosque) View.VISIBLE else View.GONE)
            val dateBesideRefresh = !showMosque && widthDp >= 144
            // Narrow squares need the date on its own full-width line below refresh.
            setViewVisibility(R.id.widget_header_spacer, if (!showMosque && !dateBesideRefresh) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_date, date)
            font(R.id.widget_date, fitSp(context, date, (widthDp - (if (dateBesideRefresh) 72 else 24)).toFloat(), 18f, 14))
            setTextViewText(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) "As of ${snapshot.updated}" else "")
            setViewVisibility(R.id.widget_updated, if (snapshot.stale && snapshot.updated.isNotEmpty()) View.VISIBLE else View.GONE)
            val status = snapshot.status.ifEmpty { if (event == null) "No next Jamaat" else "" }
            setTextViewText(R.id.widget_status, status)
            setViewVisibility(R.id.widget_status, if (status.isEmpty()) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.widget_events, if (status.isEmpty()) View.VISIBLE else View.GONE)
            val label = event?.let { "${it.name} Jamaat" } ?: "Next Jamaat"
            val time = event?.time ?: "—"
            val countdown = snapshot.jamaatCountdown?.takeIf { appearance.showCountdown }?.let { "in ~$it" }
            val content = android.text.SpannableStringBuilder(label).append('\n')
            val timeStart = content.length
            content.append(time)
            val timeEnd = content.length
            if (countdown != null) content.append('\n').append(countdown)
            val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            content.setSpan(android.text.style.RelativeSizeSpan(0.38f), 0, timeStart, flags)
            content.setSpan(android.text.style.ForegroundColorSpan(colors.accent), 0, timeStart, flags)
            if (countdown != null) {
                content.setSpan(android.text.style.RelativeSizeSpan(0.34f), timeEnd, content.length, flags)
                content.setSpan(android.text.style.ForegroundColorSpan(colors.muted), timeEnd, content.length, flags)
            }
            setTextViewText(R.id.widget_square_time, content)
            font(R.id.widget_square_time, fitSp(context, content, (widthDp - 24).toFloat(),
                (heightDp - (if (dateBesideRefresh) 38 else 56) - (if (snapshot.stale && snapshot.updated.isNotEmpty()) 18 else 0)).toFloat(), 80, true, if (countdown == null) 2 else 3))

            setContentDescription(R.id.widget_events, "${event?.name ?: "Next"} Jamaat, ${event?.time ?: "unavailable"}, $date. ${countdown?.let { "Approximate countdown $it as of ${snapshot.updated}" } ?: ""}")
            attachActions(context, this, SquareJamaatWidget::class.java)
        }

    internal fun stripViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, appearance: WidgetAppearance = WidgetAppearance(), heightDp: Int = 76): RemoteViews =
        RemoteViews(context.packageName, if (appearance.stripContent == WidgetAppearance.StripContent.BOTH)
            R.layout.widget_jamaat_strip_both else R.layout.widget_jamaat_strip).apply {
            val narrow = widthDp in 1..230 || heightDp in 1..62
            val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
            val beginningOnly = appearance.stripContent == WidgetAppearance.StripContent.BEGINNING
            val title = if (both) "Begins / Jamaat" else if (beginningOnly) "Begins" else "Jamaat"
            val hasRows = snapshot.status.isEmpty() && snapshot.rows.isNotEmpty()
            val status = snapshot.status.ifEmpty { if (!hasRows) "No approved times for this date" else "" }
            val event = if (beginningOnly) snapshot.salahDisplay else snapshot.jamaatDisplay
            val date = if (narrow && !both) event?.date ?: snapshot.date else if (narrow) snapshot.date else snapshot.dailyDate
            val colors = WidgetColors.resolve(context, appearance.theme)
            base(this, colors)
            setTextViewText(R.id.widget_mosque, styledHeading(colors, title, date))
            setContentDescription(R.id.widget_mosque, if (appearance.showMosque) "${snapshot.mosque}, $title, $date" else "$title, $date")
            val stamp = if (snapshot.stale && snapshot.updated.isNotEmpty()) "\nAs of ${snapshot.updated}" else ""
            fun nextLine(label: String, display: WidgetSnapshot.EventDisplay?): String =
                display?.let { "$label: ${it.name} · ${it.time}" + (it.date?.takeIf { d -> d != date }?.let { d -> " · $d" } ?: "") }
                    ?: "No next $label"
            val fallback = if (!hasRows) status + stamp else if (both)
                nextLine("Begins", snapshot.salahDisplay) + "\n" + nextLine("Jamaat", snapshot.jamaatDisplay)
            else event?.let { "Next: ${it.name} · ${it.time}" } ?: "No next $title"
            setTextViewText(R.id.widget_status, fallback)
            setViewVisibility(R.id.widget_status, if (!hasRows || narrow) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_events, if (hasRows && !narrow) View.VISIBLE else View.GONE)
            val ids = intArrayOf(R.id.widget_strip_0, R.id.widget_strip_1, R.id.widget_strip_2, R.id.widget_strip_3, R.id.widget_strip_4)
            val labels = intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_label_1, R.id.widget_strip_label_2, R.id.widget_strip_label_3, R.id.widget_strip_label_4)
            val begins = intArrayOf(R.id.widget_strip_begin_0, R.id.widget_strip_begin_1, R.id.widget_strip_begin_2, R.id.widget_strip_begin_3, R.id.widget_strip_begin_4)
            fun marker(state: WidgetSnapshot.RowState?) = when (state) {
                WidgetSnapshot.RowState.NEXT_JAMAAT, WidgetSnapshot.RowState.NEXT_BEGINNING -> "›"
                WidgetSnapshot.RowState.PAST -> "✓"
                else -> ""
            }
            fun ink(state: WidgetSnapshot.RowState?) = when (state) {
                WidgetSnapshot.RowState.NEXT_JAMAAT, WidgetSnapshot.RowState.NEXT_BEGINNING -> colors.accent
                WidgetSnapshot.RowState.PAST -> if (appearance.dimPast) colors.past else colors.ink
                else -> colors.ink
            }
            fun description(state: WidgetSnapshot.RowState?) = when (state) {
                WidgetSnapshot.RowState.NEXT_JAMAAT, WidgetSnapshot.RowState.NEXT_BEGINNING -> ", next as of last refresh"
                WidgetSnapshot.RowState.PAST -> ", passed as of last refresh"
                else -> ""
            }
            // Tight, aligned rows with a common font size chosen for the longest cell.
            // Use compact AM/PM on one line when possible; split consistently on taller hosts.
            val cellWidth = ((widthDp.takeIf { it > 0 } ?: 286) - 24) / 5f
            val bodyHeight = (heightDp - 28).coerceAtLeast(20)
            val allTimes = snapshot.rows.flatMap { row ->
                if (both) listOf(marker(row.beginningState) + (row.beginning ?: "—"), marker(row.state) + (row.jamaat ?: "—"))
                else listOf((if (beginningOnly) row.beginning else row.jamaat) ?: "—")
            }
            val split = allTimes.any { it.contains(' ') } && heightDp >= 112
            fun formatted(value: String) = if (split) value.replace(' ', '\n') else value
            val labelHeight = bodyHeight * if (both) (0.8f / 2.8f) else 0.375f
            val timeHeight = bodyHeight * if (both) (1f / 2.8f) else 0.625f
            val labelSize = snapshot.rows.minOfOrNull { row ->
                val state = if (beginningOnly) row.beginningState else row.state
                fitSp(context, (if (both) "" else marker(state)) + row.name, cellWidth, labelHeight, 30)
            } ?: 12f
            val valueSize = allTimes.minOfOrNull { time ->
                fitSp(context, formatted(time), cellWidth, timeHeight, 40, true, if (split) 2 else 1)
            } ?: 12f
            for (i in ids.indices) {
                val row = snapshot.rows.getOrNull(i)
                val name = row?.name ?: "—"
                val state = if (beginningOnly) row?.beginningState else row?.state
                val time = (if (beginningOnly) row?.beginning else row?.jamaat) ?: "—"
                setTextColor(labels[i], if (both) colors.ink else ink(state))
                setTextColor(ids[i], ink(state))
                setTextViewText(labels[i], (if (both) "" else marker(state)) + name)
                setTextViewText(ids[i], formatted(if (both) marker(state) + time else time))
                font(labels[i], labelSize)
                font(ids[i], valueSize)
                setContentDescription(ids[i], "$name ${if (beginningOnly) "beginning" else "Jamaat"}, $time${description(state)}")
                setContentDescription(labels[i], name + if (both) "" else description(state))
                if (both) {
                    val begin = row?.beginning ?: "—"
                    val beginState = row?.beginningState
                    setTextColor(begins[i], ink(beginState))
                    setTextViewText(begins[i], formatted(marker(beginState) + begin))
                    font(begins[i], valueSize)
                    setContentDescription(begins[i], "$name beginning, $begin${description(beginState)}")
                }
            }
            attachActions(context, this, JamaatStripWidget::class.java)
        }
}
