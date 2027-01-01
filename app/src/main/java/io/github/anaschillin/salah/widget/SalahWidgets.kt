package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.app.AlarmManager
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
import io.github.anaschillin.salah.core.WidgetLayoutPolicy
import io.github.anaschillin.salah.reminder.TimetableReminder
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.MainActivity
import io.github.anaschillin.salah.ui.OfflineDashboard
import java.time.Instant
import java.util.concurrent.Executors

/** Non-exported providers, invoked by the system or their explicit PendingIntents. */
abstract class SalahWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(WidgetUpdater.REFRESH_ACTION, WidgetUpdater.SCHEDULED_ACTION,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) {
            WidgetUpdater.refresh(context, goAsync(), restoreReminder = intent.action == WidgetUpdater.REFRESH_ACTION)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.refresh(context, goAsync(), restoreReminder = true)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetAppearance.remove(context, appWidgetIds)
        if (this is DashboardHubWidget) WidgetAppearance.forgetHubPlacements(context, appWidgetIds)
        WidgetUpdater.refresh(context, goAsync())
    }

    override fun onDisabled(context: Context) {
        WidgetUpdater.refresh(context, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        // Use the resize event's actual options rather than assuming the
        // manager's separately queried options have already caught up.
        WidgetUpdater.refresh(context, goAsync(), id, Bundle(newOptions), restoreReminder = true)
    }
}

class DailyTimetableWidget : SalahWidgetProvider()
class UpcomingPrayerWidget : SalahWidgetProvider()
class SquareJamaatWidget : SalahWidgetProvider()
class JamaatStripWidget : SalahWidgetProvider()
class DashboardHubWidget : SalahWidgetProvider()
class PrayerTimelineWidget : SalahWidgetProvider()
class RamadanWidget : SalahWidgetProvider()

object WidgetUpdater {
    const val REFRESH_ACTION = "io.github.anaschillin.salah.widget.REFRESH"
    const val SCHEDULED_ACTION = "io.github.anaschillin.salah.widget.SCHEDULED_REFRESH"
    private const val REFRESH_PREFS = "widget_refresh_state"
    private val executor = Executors.newSingleThreadExecutor()

    /** Serial refreshes prevent an older snapshot overwriting a later import/delete. */
    fun refresh(context: Context, pending: BroadcastReceiver.PendingResult? = null,
        resizedWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID, resizedOptions: Bundle? = null,
        restoreReminder: Boolean = false) {
        val app = context.applicationContext
        executor.execute {
            try {
                val manager = AppWidgetManager.getInstance(app) ?: return@execute
                val placements = WidgetKind.entries.associateWith {
                    manager.getAppWidgetIds(ComponentName(app, it.provider))
                }
                WidgetAppearance.observeHubPlacements(app, placements.getValue(WidgetKind.HUB))
                if (placements.values.all { it.isEmpty() }) {
                    WidgetTiming.schedule(app, null)
                    return@execute
                }
                val now = Instant.now()
                val widgets = placements.flatMap { (kind, ids) ->
                    ids.map { id -> Placement(id, kind, WidgetAppearance.read(app, id, kind)) }
                }
                val sources = widgets.groupBy { it.appearance.masjidId }
                val snapshots = sources.keys.associateWith { loadSnapshot(app, now, fixedId = it) }
                // Share one alarm at the earliest relevant boundary across masjids and timezones.
                WidgetTiming.schedule(app, sources.mapNotNull { (id, group) ->
                    snapshots.getValue(id).nextRefresh(now,
                        mosqueWidgetPlaced = group.any { it.kind == WidgetKind.TIMELINE },
                        fastingWidgetPlaced = group.any { it.kind == WidgetKind.RAMADAN })
                }.minOrNull())
                for ((id, kind, appearance) in widgets) {
                    try {
                        val options = if (id == resizedWidgetId && resizedOptions != null)
                            resizedOptions else manager.getAppWidgetOptions(id)
                        manager.updateAppWidget(id, sizedViews(app, kind, snapshots.getValue(appearance.masjidId),
                            options, appearance, id))
                    } catch (_: RuntimeException) {
                        // Continue updating the other placements if the launcher loses this ID.
                    }
                }
            } catch (_: Exception) {
                // A launcher may remove a widget during refresh; never crash the app.
            } finally {
                // Keep the broadcast alive through recovery after a restart. Prayer ticks
                // never re-arm the independent, once-per-timetable notification.
                if (restoreReminder) TimetableReminder.refresh(app, pending) else pending?.finish()
            }
        }
    }

    private data class Placement(val id: Int, val kind: WidgetKind, val appearance: WidgetAppearance)

    internal fun saveAppearance(context: Context, id: Int, kind: WidgetKind, appearance: WidgetAppearance,
        complete: (Boolean) -> Unit) {
        val app = context.applicationContext
        executor.execute {
            val success = runCatching {
                val manager = AppWidgetManager.getInstance(app)
                if (WidgetKind.forId(app, manager, id) != kind) false else {
                    val options = manager.getAppWidgetOptions(id)
                    // Render all supported host dimensions before saving preferences.
                    val snapshot = loadSnapshot(app, fixedId = appearance.masjidId)
                    if (snapshot.masjidRemoved) return@runCatching false
                    manager.updateAppWidget(id, sizedViews(app, kind, snapshot, options, appearance, id))
                    if (WidgetKind.forId(app, manager, id) != kind) false else {
                        WidgetAppearance.save(app, id, appearance)
                        true
                    }
                }
            }.getOrDefault(false)
            if (success) refresh(app, restoreReminder = true)
            android.os.Handler(android.os.Looper.getMainLooper()).post { complete(success) }
        }
    }

    /** API 31+ hosts can select a RemoteViews for their actual size (including rotation).
     * Older hosts get the correctly paired portrait/landscape dimensions, not min/min. */
    internal fun sizedViews(context: Context, kind: WidgetKind, snapshot: WidgetSnapshot,
        options: Bundle, appearance: WidgetAppearance, widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width in 48f..1600f && it.height in 48f..1600f }.distinct().take(16)
            if (kind == WidgetKind.TIMELINE || kind == WidgetKind.RAMADAN) {
                // Preserve genuine paired portrait/landscape sizes before
                // supplementing them with conservative responsive alternatives.
                val variants = if (kind == WidgetKind.RAMADAN)
                    TimelineHostSizing.variants(options, WidgetLayoutPolicy.fastingBreakpoints)
                else TimelineHostSizing.variants(options)
                return RemoteViews(variants.associateWith {
                    kind.views(context, snapshot, it.width.toInt(), it.height.toInt(), appearance, widgetId)
                })
            }
            if (sizes.isNotEmpty()) return RemoteViews(sizes.associateWith {
                kind.views(context, snapshot, it.width.toInt(), it.height.toInt(), appearance, widgetId)
            })
        }
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val w = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
            else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: kind.width
        val h = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: kind.height
        return kind.views(context, snapshot, w, h, appearance, widgetId)
    }

    /** Measure real font metrics, including spans and user font scaling. Explicit sizes
     * avoid launcher-dependent TextView autosize results and keep peer columns uniform. */
    internal fun fitSp(context: Context, text: CharSequence, width: Float, height: Float,
        max: Int, bold: Boolean = false, lines: Int = 1,
        typography: WidgetAppearance.Typography = WidgetAppearance.Typography.BALANCED,
        minimumPreferred: Int = 7, fineGrained: Boolean = false): Float {
        val metrics = context.resources.displayMetrics
        val w = ((width - 1) * metrics.density).toInt().coerceAtLeast(1)
        val h = ((height - 1.5f) * metrics.density).toInt().coerceAtLeast(1)
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            fontFeatureSettings = "tnum"
        }
        val preferredMax = (max * typography.factor).toInt().coerceAtLeast(minimumPreferred)
        // Tiny nominal sp can still be legible at large system font scales.
        // The timeline's compact layout opts into measured half-sp candidates
        // and a distinct failure sentinel; legacy callers keep their old fit.
        val stepsPerSp = if (fineGrained) 2 else 1
        val minimumCandidate = if (fineGrained) 4 else 7
        for (step in preferredMax * stepsPerSp downTo minimumCandidate * stepsPerSp) {
            val sp = step.toFloat() / stepsPerSp
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
            val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
                .setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            // TextView includes extra line spacing for fallback fonts (e.g. ✓).
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
            val layout = builder.build()
            if (layout.lineCount <= lines && layout.height <= h &&
                (0 until layout.lineCount).all { layout.getLineWidth(it) <= w }) {
                // Compact also steps down when dimensions, rather than a role cap, are limiting.
                return if (typography == WidgetAppearance.Typography.COMPACT && sp >= minimumPreferred)
                    (sp * 0.92f).toInt().coerceAtLeast(minimumPreferred).toFloat()
                    else sp
            }
        }
        return if (fineGrained) 0f else 7f
    }

    private fun RemoteViews.font(id: Int, sp: Float) =
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)

    internal fun loadSnapshot(context: Context, now: Instant = Instant.now(), trackRefresh: Boolean = true,
        fixedId: Long? = null): WidgetSnapshot {
        val hours24 = context.getSharedPreferences(OfflineDashboard.PREFS, Context.MODE_PRIVATE)
            .getBoolean("use_24h", true)
        val db = TimetableDb(context)
        val prefs = context.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE)
        val snapshot = try {
            val saved = db.approved(fixedId, now)
            val view = WidgetSnapshot.create(saved?.table, saved?.masjid?.name, saved?.masjid?.zone, now, hours24)
            when {
                fixedId != null && saved == null -> view.copy(masjidRemoved = true,
                    status = "Masjid removed. Tap to choose another.")
                fixedId != null -> view
                else -> view.copy(nextBoundary = listOfNotNull(view.nextBoundary, saved?.selection?.returnAt).minOrNull())
            }
        } catch (_: Exception) {
            WidgetSnapshot.create(null, null, null, now, hours24, loadFailed = true)
        } finally {
            db.close()
        }
        // Do not show a normal timestamp on a freshly read snapshot. On a read
        // failure, expose the last successful stamp if known, but never cached times.
        val key = if (fixedId == null) "last_success" else "last_success_$fixedId"
        return when {
            snapshot.stale -> snapshot.copy(updated = prefs.getString(key, "") ?: "")
            !trackRefresh -> snapshot
            snapshot.status.isEmpty() -> snapshot.also { prefs.edit().putString(key, it.updated).apply() }
            else -> snapshot.also { prefs.edit().remove(key).apply() }
        }
    }

    internal fun attachActions(context: Context, view: RemoteViews, receiver: Class<out SalahWidgetProvider>) {
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val refresh = PendingIntent.getBroadcast(context, 0,
            Intent(context, receiver).setAction(REFRESH_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        view.setOnClickPendingIntent(R.id.widget_body, open)
        view.setOnClickPendingIntent(R.id.widget_refresh, refresh)
    }

    // A launcher can reuse the previous layout, including its old multi-line refresh label.
    internal fun resetRefreshLabel(view: RemoteViews) {
        view.setTextViewText(R.id.widget_refresh, "↻")
        view.setContentDescription(R.id.widget_refresh, "Refresh prayer widget")
    }

    private fun base(view: RemoteViews, colors: WidgetColors) {
        view.setInt(R.id.widget_body, "setBackgroundResource", colors.background)
        view.setTextColor(R.id.widget_mosque, colors.ink)
        view.setTextColor(R.id.widget_status, colors.muted)
        view.setTextColor(R.id.widget_refresh, colors.accent)
    }

    private fun RemoteViews.styleInsets(context: Context, heightDp: Int) {
        val density = context.resources.displayMetrics.density
        val horizontal = (12 * density).toInt()
        val vertical = (WidgetSizing.insetVertical(heightDp) * density).toInt()
        setViewPadding(R.id.widget_body, horizontal, vertical, horizontal, vertical)
    }

    private fun nextSummary(snapshot: WidgetSnapshot, date: String): String {
        fun line(kind: String, event: WidgetSnapshot.EventDisplay?) =
            event?.let { "$kind: ${it.name} ${it.time}" +
                (it.date?.let { d -> " · $d" } ?: "") } ?: "$kind: —"
        return line("Begins", snapshot.salahDisplay) + "\n" + line("Jamaat", snapshot.jamaatDisplay)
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
            styleInsets(context, heightDp)
            setViewVisibility(R.id.widget_table, if (snapshot.rows.isEmpty()) View.GONE else View.VISIBLE)
            val showMosque = appearance.showMosque && snapshot.mosque.isNotEmpty()
            val width = (widthDp.takeIf { it > 0 } ?: 286).toFloat()
            val bonus = WidgetSizing.metadataBonus(WidgetSizing.MetadataHost.DAILY, widthDp, heightDp)
            val dateSp = when {
                !showMosque -> fitSp(context, snapshot.dailyDate, width - 80f, 20f, 16)
                bonus > 0 -> fitSp(context, snapshot.dailyDate, width - 84f - 56f, 20f, 12 + bonus)
                else -> fitSp(context, snapshot.dailyDate, width - 84f, 20f, 12)
            }
            font(R.id.widget_date, dateSp)
            val sunrise = snapshot.rows.getOrNull(0)?.context
            val khutbah = snapshot.rows.getOrNull(1)?.context
            val details = listOfNotNull(sunrise, khutbah)
            val inlineSp = details.minOfOrNull { fitSp(context, it, width - 36f, 18f,
                12 + bonus, typography = appearance.typography) } ?: 0f
            // Context is part of the prayer row, never a detached footer.
            // At short heights prioritise Sunrise, then Khutbah, only if the
            // remaining main-line height is sufficient for readable times.
            val heading = WidgetLayoutPolicy.TABLE_HEADING_HEIGHT
            val showSunrise = sunrise != null && heightDp >= 180 && inlineSp >= 11f &&
                WidgetSizing.dailyRowHeight(heightDp, 1, showMosque, heading + 18) >= 20f
            val showKhutbah = khutbah != null && heightDp >= 180 && inlineSp >= 11f &&
                WidgetSizing.dailyRowHeight(heightDp, if (showSunrise) 2 else 1, showMosque,
                    heading + if (showSunrise) 36 else 18) >= 20f
            val budget = heading + (if (showSunrise) 18 else 0) + (if (showKhutbah) 18 else 0)
            fun contextLine(id: Int, value: String?, visible: Boolean, index: Int) {
                setTextViewText(id, value.orEmpty())
                val state = snapshot.rows.getOrNull(index)?.state
                setTextColor(id, when {
                    state == WidgetSnapshot.RowState.NEXT_JAMAAT -> colors.highlightInk
                    state == WidgetSnapshot.RowState.PAST && appearance.dimPast -> colors.past
                    else -> colors.muted
                })
                font(id, inlineSp.coerceAtLeast(11f))
                setViewVisibility(id, if (visible && value != null) View.VISIBLE else View.GONE)
            }
            contextLine(R.id.widget_fajr_context, sunrise, showSunrise, 0)
            contextLine(R.id.widget_friday_context, khutbah, showKhutbah, 1)
            setViewVisibility(R.id.widget_daily_context, View.GONE)
            setViewVisibility(R.id.widget_table_headings, View.VISIBLE)
            val size = WidgetSizing.dailyTextSp(widthDp, heightDp, if (budget > heading) details.size else 0,
                showMosque, appearance.typography.factor, budget)
            val preferredName = (14 * appearance.typography.factor).coerceIn(12f, 15f)
            val nameSp = fitSp(context, "Ag", width - 84f, 20f, (preferredName + bonus).toInt(), bold = true)
            font(R.id.widget_mosque, minOf(size, nameSp))
            val names = intArrayOf(R.id.widget_name_0, R.id.widget_name_1, R.id.widget_name_2, R.id.widget_name_3, R.id.widget_name_4)
            val beginnings = intArrayOf(R.id.widget_begin_0, R.id.widget_begin_1, R.id.widget_begin_2, R.id.widget_begin_3, R.id.widget_begin_4)
            val jamaats = intArrayOf(R.id.widget_jamaat_0, R.id.widget_jamaat_1, R.id.widget_jamaat_2, R.id.widget_jamaat_3, R.id.widget_jamaat_4)
            val backgrounds = intArrayOf(R.id.widget_highlight_0, R.id.widget_highlight_1, R.id.widget_highlight_2, R.id.widget_highlight_3, R.id.widget_highlight_4)
            val timeWidth = ((widthDp.takeIf { it > 0 } ?: 286) - 36) / 3.85f
            tableLabels(context, colors, timeWidth, R.id.widget_heading_prayer,
                R.id.widget_heading_begin, R.id.widget_heading_jamaat)
            val rowHeight = WidgetSizing.dailyRowHeight(heightDp, if (budget > heading) details.size else 0, showMosque, budget)
            val scaledText = context.resources.configuration.fontScale > 1f
            val timeSize = snapshot.rows.flatMap { listOf(it.beginning, it.jamaat) }
                .ifEmpty { listOf("—") }.minOf { value ->
                    minOf(WidgetSizing.dailyTimeSp(widthDp, size, value.length > 5),
                        fitSp(context, value, timeWidth, rowHeight, size.toInt(), true, fineGrained = scaledText))
                }
            val nameSize = snapshot.rows.map { it.name }.ifEmpty { listOf("—") }.minOf { name ->
                fitSp(context, name, timeWidth * 1.85f, rowHeight, (size - 2f).toInt().coerceAtLeast(12),
                    true, minimumPreferred = 12, fineGrained = scaledText)
            }
            val dailyFits = widthDp <= 0 || heightDp <= 0 ||
                (readable(context, timeSize, 14f) && readable(context, nameSize, 12f))
            if (!dailyFits && snapshot.rows.isNotEmpty()) {
                setViewVisibility(R.id.widget_table, View.GONE)
                setViewVisibility(R.id.widget_daily_context, View.GONE)
                setViewVisibility(R.id.widget_fajr_context, View.GONE)
                setViewVisibility(R.id.widget_friday_context, View.GONE)
                val summary = nextSummary(snapshot, snapshot.dailyDate)
                setTextViewText(R.id.widget_status, summary)
                setContentDescription(R.id.widget_status, "$summary. Resize for the daily timetable.")
                setViewVisibility(R.id.widget_status, View.VISIBLE)
            }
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
                    val cellSize = (if (id == names[index]) nameSize else timeSize).coerceAtLeast(4f)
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
                setTextViewText(names[index], name)
                setContentDescription(names[index], if (detail == null) description else "$description, $detail")
                setTextViewText(beginnings[index], row?.beginning ?: "—")
                setTextViewText(jamaats[index], row?.jamaat ?: "—")
                setContentDescription(beginnings[index], "$name beginning, ${row?.beginning ?: "—"}${stripStateDescription(row?.beginningState)}")
                setContentDescription(jamaats[index], "$name Jamaat, ${row?.jamaat ?: "—"}${stripStateDescription(row?.state)}")
            }
            attachActions(context, this, DailyTimetableWidget::class.java)
        }

    internal fun upcomingViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, heightDp: Int = 0, appearance: WidgetAppearance = WidgetAppearance()): RemoteViews {
        val base = WidgetTiming.base(context, snapshot.jamaatTarget,
            appearance.showCountdown && snapshot.jamaatDisplay != null && snapshot.status.isEmpty() && !snapshot.stale)
        val plan = WidgetLayoutPolicy.upcoming(widthDp, heightDp, base != null)
        val compact = plan.compact
        val layout = if (compact) R.layout.widget_upcoming else R.layout.widget_upcoming_expanded
        return RemoteViews(context.packageName, layout).apply {
            val jamaat = snapshot.jamaatDisplay
            val salah = snapshot.salahDisplay
            val eventDate = jamaat?.date?.takeIf { it == salah?.date } ?: snapshot.date
            val colors = WidgetColors.resolve(context, appearance.theme)
            common(this, snapshot, eventDate, appearance, colors)
            styleInsets(context, heightDp)
            setViewVisibility(R.id.widget_refresh, if (plan.showRefresh) View.VISIBLE else View.GONE)
            val hasMosque = appearance.showMosque && snapshot.mosque.isNotEmpty()
            val bonus = if (snapshot.stale && compact) 0 else
                WidgetSizing.metadataBonus(WidgetSizing.MetadataHost.UPCOMING, widthDp, heightDp)
            val headerHeight = if (compact) 18f else 24f
            font(R.id.widget_date, when {
                !hasMosque -> fitSp(context, eventDate, plan.dateWidth, headerHeight, 16)
                bonus > 0 -> fitSp(context, eventDate, plan.dateWidth - 62f, headerHeight, 12 + bonus)
                else -> 12f
            })
            setTextColor(R.id.widget_next_jamaat, colors.ink)
            setTextColor(R.id.widget_next_salah, colors.ink)
            setViewVisibility(R.id.widget_events, if (snapshot.status.isEmpty()) View.VISIBLE else View.GONE)
            val preferredName = (14f * appearance.typography.factor).coerceIn(12f, 15f)
            font(R.id.widget_mosque, if (bonus > 0) fitSp(context, "Ag",
                plan.dateWidth, headerHeight + if (compact) 1.5f else 0f, (preferredName + bonus).toInt(), bold = true) else preferredName)
            // Size both main time fields independently of the header.
            fun label(event: WidgetSnapshot.EventDisplay?, suffix: String, fallback: String): String {
                if (event == null) return fallback
                return "${event.name} $suffix" + (event.date?.takeIf { it != eventDate }?.let { " · $it" } ?: "")
            }
            // Separate labels from the time fields so the countdown cannot shrink
            // one prayer time relative to the other. Both time fields share equal
            // width, height, gravity axis and font weight.
            val primaryLabel = label(jamaat, "Jamaat", "Next Jamaat")
            val withClock = "$primaryLabel · ${WidgetTiming.SAMPLE}"
            val inlineSp = fitSp(context, withClock, plan.cellWidth - 2, plan.labelHeight,
                plan.labelCap, typography = appearance.typography, minimumPreferred = 12)
            val inline = plan.inlineCountdown && inlineSp >= 12f
            WidgetTiming.bind(this, R.id.widget_inline_countdown, base?.takeIf { inline }, " · %s")
            setTextColor(R.id.widget_inline_countdown, colors.accent)
            font(R.id.widget_inline_countdown, inlineSp)
            if (!compact) {
                WidgetTiming.bind(this, R.id.widget_next_countdown, base?.takeIf { plan.countdownFooter }, "in %s")
                setTextColor(R.id.widget_next_countdown, colors.muted)
                font(R.id.widget_next_countdown, fitSp(context, "in ${WidgetTiming.SAMPLE}",
                    plan.cellWidth * 2, 20f, 15, typography = appearance.typography))
            }
            val secondaryLabel = label(salah, "begins", "Next Salah")
            setTextColor(R.id.widget_next_jamaat_label, colors.accent)
            setTextColor(R.id.widget_next_salah_label, colors.muted)
            setTextViewText(R.id.widget_next_jamaat_label, primaryLabel)
            setTextViewText(R.id.widget_next_salah_label, secondaryLabel)
            setTextViewText(R.id.widget_next_jamaat, jamaat?.time ?: "—")
            setTextViewText(R.id.widget_next_salah, salah?.time ?: "—")
            val w = plan.cellWidth
            val labelH = plan.labelHeight
            val valueH = plan.timeHeight
            val timeCap = plan.timeCap
            val labelCap = plan.labelCap
            val size = minOf(fitSp(context, jamaat?.time ?: "—", w, valueH, timeCap, true, typography = appearance.typography, minimumPreferred = 24),
                fitSp(context, salah?.time ?: "—", w, valueH, timeCap, true, typography = appearance.typography, minimumPreferred = 24))
            val primarySp = if (inline) inlineSp else fitSp(context, primaryLabel, w, labelH, labelCap, typography = appearance.typography, minimumPreferred = 12)
            val secondarySp = fitSp(context, secondaryLabel, w, labelH, labelCap, typography = appearance.typography, minimumPreferred = 12)
            // At short heights the two-line data pair is the simpler representation:
            // do not squeeze the hero or its labels into unreadable sizes.
            val minimumTime = if (compact) 14f else 24f
            if (snapshot.status.isEmpty() && (size < minimumTime || primarySp < 12f || secondarySp < 12f)) {
                val summary = nextSummary(snapshot, eventDate)
                setViewVisibility(R.id.widget_events, View.GONE)
                setTextViewText(R.id.widget_status, summary)
                setViewVisibility(R.id.widget_status, View.VISIBLE)
                font(R.id.widget_status, 12f)
                setContentDescription(R.id.widget_status, "$summary. $primaryLabel")
            }
            font(R.id.widget_next_jamaat, size.coerceAtLeast(minimumTime))
            font(R.id.widget_next_salah, size.coerceAtLeast(minimumTime))
            font(R.id.widget_next_jamaat_label, primarySp.coerceAtLeast(12f))
            font(R.id.widget_next_salah_label, secondarySp.coerceAtLeast(12f))

            setContentDescription(R.id.widget_next_jamaat, "$primaryLabel, ${jamaat?.time ?: "—"}, ${jamaat?.date ?: eventDate}.")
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
            styleInsets(context, heightDp)
            setTextColor(R.id.widget_date, colors.muted)
            setTextColor(R.id.widget_updated, colors.muted)
            setTextColor(R.id.widget_square_time, colors.ink)
            val width = (widthDp - 24).coerceAtLeast(1).toFloat()
            val headerWidth = (width - 48).coerceAtLeast(1f)
            val stale = snapshot.stale && snapshot.updated.isNotEmpty()
            val body = (heightDp - 20 - 48 - if (stale) 18 else 0).coerceAtLeast(0).toFloat()
            val showMosque = appearance.showMosque && snapshot.mosque.isNotEmpty() &&
                heightDp >= 144 && headerWidth >= 54f &&
                (headerWidth >= 72f * context.resources.configuration.fontScale ||
                    fitSp(context, date, headerWidth, 30f, 12, lines = 2) >= 11f)
            setTextViewText(R.id.widget_mosque, if (showMosque) snapshot.mosque else "")
            setViewVisibility(R.id.widget_mosque, if (showMosque) View.VISIBLE else View.GONE)
            val bonus = WidgetSizing.metadataBonus(WidgetSizing.MetadataHost.SQUARE, widthDp, heightDp)
            val preferredName = (14 * appearance.typography.factor).coerceIn(12f, 15f)
            val titleSp = if (bonus > 0) fitSp(context, "Ag", headerWidth, 20f,
                (preferredName + bonus).toInt(), bold = true) else preferredName
            font(R.id.widget_mosque, titleSp)
            setTextViewText(R.id.widget_date, date)
            val oldDateSp = fitSp(context, date, headerWidth, if (showMosque) 30f else 48f,
                12, lines = 3).coerceAtLeast(11f)
            val largerDate = if (bonus > 0) fitSp(context, date, headerWidth,
                if (showMosque) 28f else 48f, 12 + bonus, lines = if (showMosque) 2 else 3) else oldDateSp
            font(R.id.widget_date, if (largerDate >= oldDateSp) largerDate else oldDateSp)
            setTextViewText(R.id.widget_updated, if (stale) "As of ${snapshot.updated}" else "")
            setViewVisibility(R.id.widget_updated, if (stale) View.VISIBLE else View.GONE)
            val label = event?.let { "${it.name} Jamaat" } ?: "Next Jamaat"
            val time = event?.time ?: "—"
            val base = WidgetTiming.base(context, snapshot.jamaatTarget,
                appearance.showCountdown && event != null && !snapshot.stale)
            val labelSp = fitSp(context, label, width, 26f, WidgetSizing.squareLabelCap(heightDp),
                typography = appearance.typography, minimumPreferred = 12).coerceAtLeast(12f)
            val countdownSp = fitSp(context, "in ${WidgetTiming.SAMPLE}", width, 26f, WidgetSizing.squareCountdownCap(heightDp),
                typography = appearance.typography, minimumPreferred = 12)
            // Reserve a full measured line and 4dp gap for each optional role. The
            // smallest launcher bounds cannot fit a 48dp action plus all event lines.
            val labelBudget = labelSp * context.resources.configuration.fontScale * 1.25f + 4f
            val countdownBudget = countdownSp * context.resources.configuration.fontScale * 1.25f + 4f
            val showLabel = body >= labelBudget + 32f
            val showCountdown = showLabel && base != null && countdownSp >= 12f &&
                body >= labelBudget + countdownBudget + 32f
            val timeBudget = body - (if (showLabel) labelBudget else 4f) -
                (if (showCountdown) countdownBudget else 0f)
            val timeSp = fitSp(context, time, width, timeBudget, WidgetSizing.squareTimeCap(widthDp, heightDp),
                true, typography = appearance.typography, minimumPreferred = 24)
            val canShowHero = timeSp >= 24f
            val status = snapshot.status.ifEmpty {
                if (event == null) "No next Jamaat"
                else if (!canShowHero) "${event.name} · $time"
                else ""
            }
            setTextViewText(R.id.widget_status, status)
            setViewVisibility(R.id.widget_status, if (status.isEmpty()) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.widget_events, if (status.isEmpty()) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_square_label, label)
            setTextColor(R.id.widget_square_label, colors.accent)
            font(R.id.widget_square_label, labelSp)
            setViewVisibility(R.id.widget_square_label, if (showLabel) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_square_time, time)
            font(R.id.widget_square_time, timeSp.coerceAtLeast(24f))
            WidgetTiming.bind(this, R.id.widget_square_countdown, base?.takeIf { showCountdown && status.isEmpty() }, "in %s")
            setTextColor(R.id.widget_square_countdown, colors.muted)
            font(R.id.widget_square_countdown, countdownSp.coerceAtLeast(12f))
            val description = "$label, $time, $date."
            setContentDescription(R.id.widget_events, description)
            setContentDescription(R.id.widget_status, if (canShowHero || event == null) status else description)
            resetRefreshLabel(this)
            attachActions(context, this, SquareJamaatWidget::class.java)
        }

    // Larger system type can meet the same readability floor with a smaller nominal sp value.
    // Use Android's own conversion, which accounts for non-linear scaling on newer devices.
    private fun readable(context: Context, sp: Float, minimum: Float): Boolean {
        val metrics = context.resources.displayMetrics
        return sp >= minimum || TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) >= minimum * metrics.density
    }

    private fun RemoteViews.tableLabels(context: Context, colors: WidgetColors, timeWidth: Float,
        prayer: Int, begins: Int, jamaat: Int) {
        val sp = listOf("Begins", "Jamaat").minOf {
            fitSp(context, it, timeWidth, WidgetLayoutPolicy.TABLE_HEADING_HEIGHT.toFloat(), 12, fineGrained = true).coerceAtLeast(4f)
        }
        for ((id, title) in listOf(prayer to "Prayer", begins to "Begins", jamaat to "Jamaat")) {
            setTextViewText(id, title)
            setTextColor(id, colors.muted)
            font(id, sp)
        }
    }

    // The gutter follows the actual prayer name and value heights, including split AM/PM.
    private fun RemoteViews.stripLabels(context: Context, colors: WidgetColors,
        mode: WidgetAppearance.StripContent, offset: Int, begins: Int, jamaat: Int,
        nameSp: Float, timeSp: Float, split: Boolean = false) {
        val metrics = context.resources.displayMetrics
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun line(sp: Float): Int {
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
            return paint.fontMetricsInt.run { descent - ascent }
        }
        val height = line(timeSp) + if (split) line(timeSp * .65f) else 0
        setInt(offset, "setHeight", line(nameSp))
        val labelSp = listOf("Begins", "Jamaat").minOf {
            fitSp(context, it, WidgetLayoutPolicy.STRIP_LABEL_WIDTH - 1f, height / metrics.density + 1.5f, 12,
                fineGrained = true)
        }.coerceAtLeast(4f)
        for ((id, title) in listOf(begins to "Begins", jamaat to "Jamaat")) {
            val show = if (id == begins) mode != WidgetAppearance.StripContent.JAMAAT
                else mode != WidgetAppearance.StripContent.BEGINNING
            setViewVisibility(id, if (show) View.VISIBLE else View.GONE)
            setTextViewText(id, title)
            setTextColor(id, colors.muted)
            setInt(id, "setHeight", height)
            font(id, labelSp)
        }
    }

    // Spans are also used during measurement, so the actual launcher text keeps its gutters.
    private fun condensed(text: CharSequence, factor: Float) = android.text.SpannableString(text).apply {
        setSpan(android.text.style.ScaleXSpan(factor), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun stripLabel(context: Context, name: String, state: WidgetSnapshot.RowState?, fit: (CharSequence) -> Float): CharSequence {
        val full = stripName(name, state)
        if (readable(context, fit(full), 12f)) return full
        val narrower = condensed(full, .82f)
        if (readable(context, fit(narrower), 12f)) return narrower
        // Keep the complete midday name on narrow Friday strips, including the date after Isha.
        if (name == "Jumu'ah") return condensed(full, .76f)
        return stripName(when (name) {
            "Maghrib" -> "Mag."
            "Dhuhr" -> "Dhu."
            else -> name
        }, state)
    }

    private fun stripTime(value: String, split: Boolean = false): CharSequence {
        val display = if (split) value.replace(' ', '\n') else value
        val result = android.text.SpannableStringBuilder(display)
        val flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        if (display.startsWith("›") || display.startsWith("✓")) {
            result.setSpan(android.text.style.RelativeSizeSpan(0.65f), 0, 1, flags)
        }
        val meridiem = display.lastIndexOfAny(charArrayOf(' ', '\n'))
        if (meridiem >= 0 && display.substring(meridiem + 1).uppercase(java.util.Locale.ROOT) in listOf("AM", "PM")) {
            val start = if (split) meridiem + 1 else meridiem
            result.setSpan(android.text.style.RelativeSizeSpan(0.65f), start, display.length, flags)
        }
        return result
    }

    private fun isNext(state: WidgetSnapshot.RowState?) =
        state == WidgetSnapshot.RowState.NEXT_JAMAAT || state == WidgetSnapshot.RowState.NEXT_BEGINNING

    private fun stripName(name: String, state: WidgetSnapshot.RowState?): String =
        when {
            state == WidgetSnapshot.RowState.PAST -> "✓ $name"
            isNext(state) -> "› $name"
            else -> name
        }

    private fun stripBeginning(row: WidgetSnapshot.Row?): String =
        (row?.beginning ?: "—").let { if (isNext(row?.beginningState) && !isNext(row?.state)) "› $it" else it }

    private fun stripStateDescription(state: WidgetSnapshot.RowState?) = when {
        isNext(state) -> ", next as of last refresh"
        state == WidgetSnapshot.RowState.PAST -> ", passed as of last refresh"
        else -> ""
    }

    internal fun stripViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int = 0, appearance: WidgetAppearance = WidgetAppearance(), heightDp: Int = 76): RemoteViews =
        RemoteViews(context.packageName, if (appearance.stripContent == WidgetAppearance.StripContent.BOTH)
            R.layout.widget_jamaat_strip_both else R.layout.widget_jamaat_strip).apply {
            val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
            val dated = snapshot.dailyDate.isNotEmpty() && snapshot.dailyDate != snapshot.date
            val plan = WidgetLayoutPolicy.strip(widthDp, heightDp, both, dated)
            val narrow = plan.fallback
            val beginningOnly = appearance.stripContent == WidgetAppearance.StripContent.BEGINNING
            val title = if (both) "Begins / Jamaat" else if (beginningOnly) "Begins" else "Jamaat"
            val hasRows = snapshot.status.isEmpty() && snapshot.rows.isNotEmpty()
            val status = snapshot.status.ifEmpty { if (!hasRows) "No approved times for this date" else "" }
            val event = if (beginningOnly) snapshot.salahDisplay else snapshot.jamaatDisplay
            val colors = WidgetColors.resolve(context, appearance.theme)
            base(this, colors)
            styleInsets(context, heightDp)
            val showDate = hasRows && !narrow && dated
            setTextViewText(R.id.widget_mosque, if (showDate) snapshot.dailyDate else "")
            setViewVisibility(R.id.widget_mosque, if (showDate) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_strip_header, if (showDate || plan.showRefresh) View.VISIBLE else View.GONE)
            font(R.id.widget_refresh, 15f)
            setViewVisibility(R.id.widget_refresh, if (plan.showRefresh) View.VISIBLE else View.GONE)

            val stamp = if (snapshot.stale && snapshot.updated.isNotEmpty()) "\nAs of ${snapshot.updated}" else ""
            fun nextLine(label: String, display: WidgetSnapshot.EventDisplay?): String =
                display?.let { "$label: ${it.name} · ${it.time}" + (it.date?.let { d -> " · $d" } ?: "") }
                    ?: "No next $label"
            val fallback = if (!hasRows) status + stamp else if (both)
                nextLine("Begins", snapshot.salahDisplay) + "\n" + nextLine("Jamaat", snapshot.jamaatDisplay)
            else event?.let { "$title: ${it.name} · ${it.time}" + (it.date?.let { d -> " · $d" } ?: "") } ?: "No next $title"
            setTextViewText(R.id.widget_status, fallback)
            setViewVisibility(R.id.widget_status, if (!hasRows || narrow) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_events, if (hasRows && !narrow) View.VISIBLE else View.GONE)
            val ids = intArrayOf(R.id.widget_strip_0, R.id.widget_strip_1, R.id.widget_strip_2, R.id.widget_strip_3, R.id.widget_strip_4)
            val labels = intArrayOf(R.id.widget_strip_label_0, R.id.widget_strip_label_1, R.id.widget_strip_label_2, R.id.widget_strip_label_3, R.id.widget_strip_label_4)
            val begins = intArrayOf(R.id.widget_strip_begin_0, R.id.widget_strip_begin_1, R.id.widget_strip_begin_2, R.id.widget_strip_begin_3, R.id.widget_strip_begin_4)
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
            // Keep an ink-free gutter between adjacent columns even if every time fits.
            // The 4dp layout gutter plus 2dp measurement reserve prevents a continuous
            // string of bold digits on dense launchers.
            val cellWidth = plan.cellWidth
            val labelCap = plan.labelCap
            val timeCap = plan.timeCap
            val allTimes = snapshot.rows.flatMap { row ->
                if (both) listOf(stripBeginning(row), row.jamaat)
                else listOf((if (beginningOnly) row.beginning else row.jamaat) ?: "—")
            }
            val split = allTimes.any { it.contains(' ') } && plan.allowSplitMeridiem
            fun formatted(value: String) = stripTime(value, split)
            val labelHeight = plan.labelHeight
            val timeHeight = plan.timeHeight
            val scaledText = context.resources.configuration.fontScale > 1f
            fun nameFit(value: CharSequence) = fitSp(context, value, cellWidth, labelHeight, labelCap,
                true, typography = appearance.typography, minimumPreferred = 12, fineGrained = scaledText)
            val displayedNames = snapshot.rows.map { row ->
                val state = if (beginningOnly) row.beginningState else row.state
                stripLabel(context, row.name, state, ::nameFit)
            }
            val labelSize = displayedNames.minOfOrNull(::nameFit) ?: 12f
            val minimumTime = if (both || allTimes.any { it.contains(' ') }) 10f else 14f
            val valueSize = allTimes.minOfOrNull { time ->
                fitSp(context, formatted(time), cellWidth, timeHeight, timeCap, true, if (split) 2 else 1, appearance.typography, minimumTime.toInt(), fineGrained = scaledText)
            } ?: 12f
            if (hasRows && !narrow && (!readable(context, labelSize, 12f) || !readable(context, valueSize, minimumTime))) {
                setViewVisibility(R.id.widget_events, View.GONE)
                setViewVisibility(R.id.widget_status, View.VISIBLE)
                setContentDescription(R.id.widget_status, "$fallback. Resize for all five prayers.")
                setViewVisibility(R.id.widget_mosque, View.GONE)
                setViewVisibility(R.id.widget_strip_header, if (plan.showRefresh) View.VISIBLE else View.GONE)
            }
            stripLabels(context, colors, appearance.stripContent, R.id.strip_heading_offset, R.id.strip_heading_begin,
                R.id.strip_heading_jamaat, labelSize.coerceAtLeast(4f), valueSize.coerceAtLeast(4f), split)
            val columns = intArrayOf(R.id.widget_strip_column_0, R.id.widget_strip_column_1,
                R.id.widget_strip_column_2, R.id.widget_strip_column_3, R.id.widget_strip_column_4)
            for (i in ids.indices) {
                val row = snapshot.rows.getOrNull(i)
                val name = row?.name ?: "—"
                val state = if (beginningOnly) row?.beginningState else row?.state
                val time = (if (beginningOnly) row?.beginning else row?.jamaat) ?: "—"
                val selected = isNext(state)
                setInt(columns[i], "setBackgroundResource", if (selected) colors.highlightBackground else 0)
                setTextColor(labels[i], if (selected) colors.highlightInk else ink(state))
                setInt(ids[i], "setBackgroundResource", 0)
                setTextColor(ids[i], if (selected) colors.highlightInk else ink(state))
                setTextViewText(labels[i], displayedNames.getOrNull(i) ?: "—")
                setTextViewText(ids[i], formatted(time))
                font(labels[i], labelSize.coerceAtLeast(4f))
                font(ids[i], valueSize.coerceAtLeast(4f))
                setContentDescription(ids[i], "$name ${if (beginningOnly) "beginning" else "Jamaat"}, $time${description(state)}, ${snapshot.dailyDate}")
                setContentDescription(labels[i], name + description(state))
                if (both) {
                    val begin = row?.beginning ?: "—"
                    val beginState = row?.beginningState
                    setInt(begins[i], "setBackgroundResource", 0)
                    setTextColor(begins[i], if (selected && beginState != WidgetSnapshot.RowState.PAST) colors.highlightInk else ink(beginState))
                    setTextViewText(begins[i], formatted(stripBeginning(row)))
                    font(begins[i], valueSize.coerceAtLeast(4f))
                    setContentDescription(begins[i], "$name beginning, $begin${description(beginState)}, ${snapshot.dailyDate}")
                }
            }
            attachActions(context, this, JamaatStripWidget::class.java)
        }


    /** Original, single-surface dashboard. All visible modules share the same
     * snapshot and height budget; hidden modules are GONE, not blank placeholders. */
    internal fun hubViews(context: Context, snapshot: WidgetSnapshot, widthDp: Int, heightDp: Int,
        appearance: WidgetAppearance = WidgetAppearance(), widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_hub).apply {
            val colors = WidgetColors.resolve(context, appearance.theme)
            val requestedUp = appearance.shows(WidgetAppearance.HubModule.UPCOMING)
            val requestedTimer = appearance.shows(WidgetAppearance.HubModule.COUNTDOWN)
            val requestedStrip = appearance.shows(WidgetAppearance.HubModule.STRIP)
            val requestedDaily = appearance.shows(WidgetAppearance.HubModule.DAILY)
            val both = appearance.stripContent == WidgetAppearance.StripContent.BOTH
            val beginningOnly = appearance.stripContent == WidgetAppearance.StripContent.BEGINNING
            val base = WidgetTiming.base(context, snapshot.jamaatTarget,
                appearance.showCountdown && snapshot.jamaatDisplay != null && !snapshot.stale)
            val plan = WidgetLayoutPolicy.hub(widthDp, heightDp, requestedUp, requestedTimer,
                requestedStrip, requestedDaily && snapshot.rows.isNotEmpty(), both, base != null,
                snapshot.stale && snapshot.updated.isNotEmpty(), context.resources.configuration.fontScale)
            val up = plan.upcoming
            val timer = plan.countdown
            val strip = plan.strip
            val daily = plan.daily
            val date = if (strip || daily) snapshot.dailyDate else snapshot.date
            common(this, snapshot, date, appearance, colors)
            styleInsets(context, heightDp)
            val status = snapshot.status.ifEmpty {
                if (!(requestedUp || requestedTimer || requestedStrip || requestedDaily)) "Choose dashboard sections in widget settings"
                else if (!(up || timer || strip || daily)) "No approved times for this date"
                else ""
            }
            setTextViewText(R.id.widget_status, status)
            setViewVisibility(R.id.widget_status, if (status.isEmpty()) View.GONE else View.VISIBLE)
            val active = status.isEmpty()
            fun visible(id: Int, enabled: Boolean) = setViewVisibility(id, if (active && enabled) View.VISIBLE else View.GONE)
            visible(R.id.hub_upcoming, up)
            visible(R.id.hub_countdown, timer)
            visible(R.id.hub_strip_one, strip && !both)
            visible(R.id.hub_strip_both, strip && both)
            visible(R.id.hub_daily, daily)
            WidgetTiming.bind(this, R.id.hub_upcoming_estimate, base?.takeIf { active && plan.estimate }, "Next Jamaat · in %s")
            WidgetTiming.bind(this, R.id.hub_countdown_time, base?.takeIf { active && timer }, "in %s")
            visible(R.id.hub_published_time, timer && base == null)
            visible(R.id.hub_compact_notice, plan.compact)
            val width = (widthDp - 24).coerceAtLeast(48).toFloat()
            val headerWidth = (width - 96).coerceAtLeast(20f)
            val bonus = WidgetSizing.metadataBonus(WidgetSizing.MetadataHost.HUB, widthDp, heightDp)
            font(R.id.widget_mosque, fitSp(context, "My Mosque", headerWidth, 21f, 14 + bonus, true))
            font(R.id.widget_date, fitSp(context, date, headerWidth, 18f, 12 + bonus))
            val compactNotice = "Compact view · resize for all sections"
            setTextViewText(R.id.hub_compact_notice, compactNotice)
            setTextColor(R.id.hub_compact_notice, colors.muted)
            font(R.id.hub_compact_notice, fitSp(context, compactNotice, width, 16f, 11))
            setTextColor(R.id.hub_upcoming_estimate, colors.accent)
            font(R.id.hub_upcoming_estimate, fitSp(context, "Next Jamaat · in ${WidgetTiming.SAMPLE}", width, 18f, 13))
            val stripWeight = plan.stripWeight
            fun section(w: Float) = plan.section(w)
            fun cell(id: Int, text: CharSequence, sp: Float, ink: Int = colors.ink) {
                setTextViewText(id, text)
                setTextColor(id, ink)
                font(id, sp)
            }
            fun label(event: WidgetSnapshot.EventDisplay?, fallback: String, suffix: String): String =
                event?.let { "${it.name} $suffix" +
                    ((it.date ?: snapshot.date).takeIf { d -> d != date }?.let { d -> " · $d" } ?: "") } ?: fallback
            fun rowInk(state: WidgetSnapshot.RowState?): Int = when (state) {
                WidgetSnapshot.RowState.NEXT_JAMAAT, WidgetSnapshot.RowState.NEXT_BEGINNING -> colors.accent
                WidgetSnapshot.RowState.PAST -> if (appearance.dimPast) colors.past else colors.ink
                else -> colors.ink
            }

            if (active && up) {
                val sala = snapshot.salahDisplay
                val jam = snapshot.jamaatDisplay
                val labels = listOf(label(sala, "Next Salah", "begins"), label(jam, "Next Jamaat", "Jamaat"))
                val values = listOf(sala?.time ?: "—", jam?.time ?: "—")
                val h = section(2.5f)
                val labelCap = WidgetSizing.grow(13, 17, h, 48f, 12f)
                val heroCap = WidgetSizing.grow(32, 44, h, 48f, 5f)
                val ls = labels.minOf { fitSp(context, it, width / 2, h * 0.4f, labelCap, typography = appearance.typography, minimumPreferred = 12) }
                val ts = values.minOf { fitSp(context, it, width / 2, h * 0.6f, heroCap, true, typography = appearance.typography, minimumPreferred = 24) }
                cell(R.id.hub_salah_label, labels[0], ls, colors.muted)
                cell(R.id.hub_jamaat_label, labels[1], ls, colors.accent)
                cell(R.id.hub_salah_time, values[0], ts)
                cell(R.id.hub_jamaat_time, values[1], ts)
                setContentDescription(R.id.hub_salah_time, "${labels[0]}, ${values[0]}")
                setContentDescription(R.id.hub_jamaat_time, "${labels[1]}, ${values[1]}")
            }
            if (active && timer) {
                val event = snapshot.jamaatDisplay
                val title = label(event, "Next Jamaat", "Jamaat") +
                    (event?.time?.takeIf { base != null }?.let { " · $it" } ?: "")
                val value = if (base != null) "in ${WidgetTiming.SAMPLE}" else event?.time ?: "—"
                val h = section(2.5f)
                val labelCap = WidgetSizing.grow(13, 17, h, 46f, 10f)
                // A dedicated countdown module is a primary value, unlike a small
                // supporting estimate; use its allotted space instead of a 14sp cap.
                val timerCap = if (base != null) WidgetSizing.grow(20, 34, h, 48f, 5f)
                    else WidgetSizing.grow(34, 48, h, 48f, 5f)
                cell(R.id.hub_countdown_label, title, fitSp(context, title, width, h * 0.4f, labelCap, typography = appearance.typography), colors.accent)
                val sp = fitSp(context, value, width, h * 0.6f, timerCap, true, typography = appearance.typography)
                if (base != null) {
                    font(R.id.hub_countdown_time, sp)
                    setTextColor(R.id.hub_countdown_time, colors.ink)
                } else {
                    cell(R.id.hub_published_time, value, sp)
                    setContentDescription(R.id.hub_published_time, "$title, $value")
                }
            }
            if (active && strip) {
                val begins = snapshot.rows.map { stripBeginning(it) }
                val times = snapshot.rows.map { row ->
                    if (beginningOnly) row.beginning else row.jamaat
                }
                val h = section(stripWeight)
                val lines = if (both) 3f else 2f
                val rowH = (h - 6f) / lines
                val stripWidth = (width - WidgetLayoutPolicy.STRIP_LABEL_WIDTH) / 5f - 6f
                val columnIds = if (both) intArrayOf(R.id.hub_strip_both_column_0, R.id.hub_strip_both_column_1, R.id.hub_strip_both_column_2, R.id.hub_strip_both_column_3, R.id.hub_strip_both_column_4)
                    else intArrayOf(R.id.hub_strip_one_column_0, R.id.hub_strip_one_column_1, R.id.hub_strip_one_column_2, R.id.hub_strip_one_column_3, R.id.hub_strip_one_column_4)
                val labelIds = if (both) intArrayOf(R.id.hub_strip_both_label_0, R.id.hub_strip_both_label_1, R.id.hub_strip_both_label_2, R.id.hub_strip_both_label_3, R.id.hub_strip_both_label_4) else intArrayOf(R.id.hub_strip_one_label_0, R.id.hub_strip_one_label_1, R.id.hub_strip_one_label_2, R.id.hub_strip_one_label_3, R.id.hub_strip_one_label_4)
                val timeIds = if (both) intArrayOf(R.id.hub_strip_both_time_0, R.id.hub_strip_both_time_1, R.id.hub_strip_both_time_2, R.id.hub_strip_both_time_3, R.id.hub_strip_both_time_4) else intArrayOf(R.id.hub_strip_one_time_0, R.id.hub_strip_one_time_1, R.id.hub_strip_one_time_2, R.id.hub_strip_one_time_3, R.id.hub_strip_one_time_4)
                val beginIds = intArrayOf(R.id.hub_strip_both_begin_0, R.id.hub_strip_both_begin_1, R.id.hub_strip_both_begin_2, R.id.hub_strip_both_begin_3, R.id.hub_strip_both_begin_4)
                val stripLabelCap = WidgetSizing.grow(14, 18, rowH, 18f, 4f)
                val stripTimeCap = WidgetSizing.grow(16, 24, rowH, 18f, 3f)
                fun nameFit(name: CharSequence) = fitSp(context, name, stripWidth, rowH, stripLabelCap, true,
                    typography = appearance.typography, minimumPreferred = 12)
                val labels = snapshot.rows.map { row ->
                    stripLabel(context, row.name, if (beginningOnly) row.beginningState else row.state, ::nameFit)
                }
                val peerLabels = labels.minOfOrNull(::nameFit) ?: 12f
                // When fewer modules are selected, allow taller digits without losing the row headings.
                fun timeText(value: String): CharSequence {
                    val text = stripTime(value)
                    return if (rowH >= 26f) condensed(text, .90f) else text
                }
                val peerTimes = ((if (both) times + begins else times).ifEmpty { listOf("—") })
                    .minOf { fitSp(context, timeText(it), stripWidth, rowH, stripTimeCap, true, typography = appearance.typography, minimumPreferred = 14) }
                if (both) stripLabels(context, colors, appearance.stripContent,
                    R.id.hub_strip_both_heading_offset, R.id.hub_strip_both_heading_begin,
                    R.id.hub_strip_both_heading_jamaat, peerLabels, peerTimes)
                else stripLabels(context, colors, appearance.stripContent,
                    R.id.hub_strip_one_heading_offset, R.id.hub_strip_one_heading_begin,
                    R.id.hub_strip_one_heading_jamaat, peerLabels, peerTimes)
                for (i in 0..4) {
                    val row = snapshot.rows.getOrNull(i)
                    val state = if (beginningOnly) row?.beginningState else row?.state
                    val selected = isNext(state)
                    setInt(columnIds[i], "setBackgroundResource", if (selected) colors.highlightBackground else 0)
                    cell(labelIds[i], labels.getOrNull(i) ?: "—", peerLabels, if (selected) colors.highlightInk else rowInk(state))
                    setInt(timeIds[i], "setBackgroundResource", 0)
                    setContentDescription(labelIds[i], row?.name.orEmpty() + stripStateDescription(state))
                    cell(timeIds[i], timeText(times.getOrNull(i) ?: "—"), peerTimes, if (isNext(state)) colors.highlightInk else rowInk(state))
                    setContentDescription(timeIds[i], "${row?.name ?: "Prayer"} ${if (beginningOnly) "beginning" else "Jamaat"}, ${(if (beginningOnly) row?.beginning else row?.jamaat) ?: "—"}${stripStateDescription(state)}")
                    if (both) {
                        setInt(beginIds[i], "setBackgroundResource", 0)
                        cell(beginIds[i], timeText(begins.getOrNull(i) ?: "—"), peerTimes, if (selected && row?.beginningState != WidgetSnapshot.RowState.PAST) colors.highlightInk else rowInk(row?.beginningState))
                        setContentDescription(beginIds[i], "${row?.name ?: "Prayer"} beginning, ${row?.beginning ?: "—"}${stripStateDescription(row?.beginningState)}")
                    }
                }
            }
            if (active && daily) {
                val h = section(7.5f) - WidgetLayoutPolicy.TABLE_HEADING_HEIGHT
                val sunrise = snapshot.rows.getOrNull(0)?.context
                val khutbah = snapshot.rows.getOrNull(1)?.context
                val details = listOfNotNull(sunrise, khutbah)
                val contextSp = details.minOfOrNull { fitSp(context, it, width - 12f,
                    16f, 12 + bonus, typography = appearance.typography) } ?: 0f
                fun rowHeight(reserve: Int) = (h - reserve) / 5f
                val showSunrise = sunrise != null && h >= 180f && contextSp >= 11f && rowHeight(16) >= 20f
                val showKhutbah = khutbah != null && h >= 180f && contextSp >= 11f &&
                    rowHeight(if (showSunrise) 32 else 16) >= 20f
                val rowH = rowHeight((if (showSunrise) 16 else 0) + (if (showKhutbah) 16 else 0))
                visible(R.id.hub_fajr_context, showSunrise)
                visible(R.id.hub_friday_context, showKhutbah)
                visible(R.id.hub_daily_context, false)
                visible(R.id.hub_table_headings, true)
                val tableWidth = (width - 12f).coerceAtLeast(36f)
                val showBeginning = appearance.hubDailyContent != WidgetAppearance.StripContent.JAMAAT
                val showJamaat = appearance.hubDailyContent != WidgetAppearance.StripContent.BEGINNING
                val columns = if (showBeginning && showJamaat) 3.8f else 2.8f
                val labelW = tableWidth * 1.8f / columns
                val timeW = tableWidth / columns
                val names = intArrayOf(R.id.hub_table_name_0, R.id.hub_table_name_1, R.id.hub_table_name_2, R.id.hub_table_name_3, R.id.hub_table_name_4)
                val starts = intArrayOf(R.id.hub_table_begin_0, R.id.hub_table_begin_1, R.id.hub_table_begin_2, R.id.hub_table_begin_3, R.id.hub_table_begin_4)
                val jamaats = intArrayOf(R.id.hub_table_jamaat_0, R.id.hub_table_jamaat_1, R.id.hub_table_jamaat_2, R.id.hub_table_jamaat_3, R.id.hub_table_jamaat_4)
                val rows = intArrayOf(R.id.hub_table_row_0, R.id.hub_table_row_1, R.id.hub_table_row_2, R.id.hub_table_row_3, R.id.hub_table_row_4)
                for (id in starts) visible(id, showBeginning)
                for (id in jamaats) visible(id, showJamaat)
                tableLabels(context, colors, timeW, R.id.hub_table_header_name,
                    R.id.hub_table_header_begin, R.id.hub_table_header_jamaat)
                visible(R.id.hub_table_header_begin, showBeginning)
                visible(R.id.hub_table_header_jamaat, showJamaat)
                val tableTimeCap = WidgetSizing.grow(16, 28, rowH, 20f, 2.6f)
                val tableNameCap = WidgetSizing.grow(14, 26, rowH, 20f, 2.6f)
                val timeSize = snapshot.rows.flatMap {
                    listOfNotNull(it.beginning.takeIf { showBeginning }, it.jamaat.takeIf { showJamaat })
                }.ifEmpty { listOf("—") }
                    .minOf { fitSp(context, it, timeW, rowH, tableTimeCap, true, typography = appearance.typography, minimumPreferred = 14) }
                val nameSize = snapshot.rows.map { it.name }.ifEmpty { listOf("—") }
                    .minOf { fitSp(context, it, labelW, rowH, tableNameCap, true, typography = appearance.typography, minimumPreferred = 12) }.coerceAtMost(timeSize)
                for (i in 0..4) {
                    val row = snapshot.rows.getOrNull(i)
                    val state = if (showJamaat) row?.state else row?.beginningState
                    val highlight = state == WidgetSnapshot.RowState.NEXT_JAMAAT || state == WidgetSnapshot.RowState.NEXT_BEGINNING
                    val ink = if (highlight) colors.highlightInk else if (state == WidgetSnapshot.RowState.PAST && appearance.dimPast) colors.past else colors.ink
                    setInt(rows[i], "setBackgroundResource", if (highlight) colors.highlightBackground else 0)
                    val name = row?.name ?: "—"
                    cell(names[i], name, nameSize, ink)
                    if (i < 2) cell(if (i == 0) R.id.hub_fajr_context else R.id.hub_friday_context,
                        row?.context.orEmpty(), contextSp.coerceAtLeast(11f),
                        if (highlight || state == WidgetSnapshot.RowState.PAST && appearance.dimPast) ink else colors.muted)
                    cell(starts[i], row?.beginning ?: "—", timeSize, if (!showJamaat || highlight || state == WidgetSnapshot.RowState.PAST) ink else colors.muted)
                    cell(jamaats[i], row?.jamaat ?: "—", timeSize, ink)
                    setContentDescription(names[i], name + stripStateDescription(state) + (row?.context?.let { ", $it" } ?: ""))
                    setContentDescription(starts[i], "$name beginning, ${row?.beginning ?: "—"}${stripStateDescription(row?.beginningState)}")
                    setContentDescription(jamaats[i], "$name Jamaat, ${row?.jamaat ?: "—"}${stripStateDescription(row?.state)}")
                }
            }
            attachActions(context, this, DashboardHubWidget::class.java)
            setTextColor(R.id.hub_settings, colors.accent)
            if (widgetId > 0) {
                val configure = PendingIntent.getActivity(context, widgetId,
                    Intent(context, WidgetConfigActivity::class.java)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                setOnClickPendingIntent(R.id.hub_settings, configure)
                setOnClickPendingIntent(R.id.hub_header, configure)
                if (!(requestedUp || requestedTimer || requestedStrip || requestedDaily))
                    setOnClickPendingIntent(R.id.widget_status, configure)
            }
        }
}
