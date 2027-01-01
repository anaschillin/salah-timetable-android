package io.github.anaschillin.salah.widget

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.WidgetLayoutPolicy
import io.github.anaschillin.salah.core.WidgetSnapshot
import kotlin.math.roundToInt

internal object RamadanWidgetRenderer {
    fun views(context: Context, snapshot: WidgetSnapshot, width: Int, height: Int,
        appearance: WidgetAppearance): RemoteViews {
        val data = snapshot.fasting
        val base = WidgetTiming.base(context, data?.target, appearance.showCountdown)
        val layout = WidgetLayoutPolicy.fasting(width, height,
            appearance.showMosque && snapshot.mosque.isNotBlank(), base != null)
        val colors = WidgetColors.resolve(context, appearance.theme)
        val views = RemoteViews(context.packageName, if (layout.stacked) R.layout.widget_ramadan_stacked
            else R.layout.widget_ramadan)
        fun px(dp: Int) = (context.resources.displayMetrics.density * dp).roundToInt()
        fun show(id: Int, visible: Boolean) = views.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
        fun fit(value: String, w: Float, h: Float, cap: Int, bold: Boolean = false, lines: Int = 1) =
            WidgetUpdater.fitSp(context, value, w, h, cap, bold, lines, appearance.typography, fineGrained = true)
        fun text(id: Int, value: String, size: Float, color: Int) {
            views.setTextViewText(id, value)
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size.coerceAtLeast(4f))
            views.setTextColor(id, color)
        }

        val x = px(layout.inset)
        val y = px(layout.vertical)
        views.setViewPadding(R.id.widget_body, x, y, x, y)
        views.setInt(R.id.widget_body, "setBackgroundResource", colors.background)
        WidgetUpdater.attachActions(context, views, RamadanWidget::class.java)
        WidgetUpdater.resetRefreshLabel(views)
        show(R.id.widget_refresh, layout.refresh)
        views.setTextColor(R.id.widget_refresh, colors.accent)
        views.setTextViewTextSize(R.id.widget_refresh, TypedValue.COMPLEX_UNIT_DIP, 22f)
        show(R.id.widget_events, data != null)
        show(R.id.widget_status, data == null)
        show(R.id.fasting_header, data != null || layout.refresh)
        show(R.id.widget_mosque, layout.mosque && data != null)
        show(R.id.fasting_note, false)
        val inner = width - 2f * layout.inset
        if (data == null) {
            // Hosts can reapply the previous instance. Clear clocks and stale descriptions too.
            WidgetTiming.bind(views, R.id.fasting_clock, null)
            val status = snapshot.status.ifEmpty { "No approved times for this date" }
            val stamp = if (snapshot.stale && snapshot.updated.isNotEmpty()) "As of " + snapshot.updated else ""
            val spare = height - 2f * layout.vertical - if (layout.refresh) 48 else 0
            val message = if (layout.refresh || stamp.isEmpty()) status else "$status\n$stamp"
            views.setContentDescription(R.id.widget_date, stamp)
            views.setContentDescription(R.id.fasting_suhoor_group, "")
            views.setContentDescription(R.id.fasting_iftar_group, "")
            views.setTextViewText(R.id.fasting_suhoor_time, "")
            views.setTextViewText(R.id.fasting_iftar_time, "")
            text(R.id.widget_date, stamp, fit(stamp, inner - 48, 32f, 13), colors.muted)
            text(R.id.widget_status, message, fit(message, inner, spare, 17, lines = 4), colors.ink)
            return views
        }
        val suhoor = PrayerField.SEHRI_END.title
        val iftar = PrayerField.IFTAR.title
        val morning = data.next == PrayerField.SEHRI_END
        val date = if (data.tomorrow) "Tomorrow · ${data.date}" else snapshot.date
        val shortFallback = data.usesMaghrib && !layout.stacked && width < 200
        val eveningLabel = when {
            shortFallback -> "$iftar*"
            data.usesMaghrib -> "$iftar (Maghrib)"
            else -> iftar
        }
        val header = inner - (if (layout.refresh) 48 else 0) - (if (layout.clock && !layout.stacked) 8 else 0)
        val dateHeight = if (layout.mosque) 17f else layout.header.toFloat()
        // Give an explicit future date priority over an optional live clock.
        val separateClock = layout.stacked || !layout.clock
        val dateWidth = when {
            shortFallback -> header * .54f
            separateClock -> header
            else -> header * .48f
        }
        val dateText = if (!layout.stacked && width < 200) data.date else date
        val dateSize = fit(dateText, dateWidth, dateHeight, 14)
        text(R.id.widget_date, dateText, dateSize, colors.muted)
        views.setContentDescription(R.id.widget_date, date)
        if (layout.mosque) text(R.id.widget_mosque, snapshot.mosque, fit("Ag", dateWidth, 19f, 15, true), colors.ink)
        views.setViewPadding(R.id.fasting_header, 0, 0, 0, px(layout.gap))
        if (shortFallback) {
            show(R.id.fasting_note, true)
            text(R.id.fasting_note, "*Maghrib", fit("*Maghrib", header * .45f, dateHeight, 12), colors.muted)
        }
        val target = if (morning) suhoor else iftar
        val clockSize = if (!layout.clock) 14f else fit("$target in " + WidgetTiming.SAMPLE,
            if (layout.stacked) inner else header * .48f, if (layout.stacked) 21f else dateHeight, 16)
        views.setTextColor(R.id.fasting_clock, colors.accent)
        views.setTextViewTextSize(R.id.fasting_clock, TypedValue.COMPLEX_UNIT_SP, clockSize.coerceAtLeast(4f))
        WidgetTiming.bind(views, R.id.fasting_clock, base?.takeIf { layout.clock }, "$target in %s")

        // Size the two published times as peers, including suffixes at 12-hour settings.
        val cell = layout.cellWidth
        val room = layout.cellHeight - if (layout.cellHeight >= 50) 7 else 3
        val labelHeight = (room * .38f).coerceIn(14f, 30f)
        val labelSize = listOf(suhoor, eveningLabel).minOf { fit(it, cell, labelHeight, 18) }
        val timeSize = listOf(data.suhoor, data.iftar).minOf { fit(it, cell, room - labelHeight, 46, true) }
        fun bind(group: Int, labelId: Int, timeId: Int, label: String, value: String,
            selected: Boolean, description: String = label) {
            views.setInt(group, "setBackgroundResource", if (selected) colors.highlightBackground else 0)
            text(labelId, label, labelSize, if (selected) colors.highlightInk else colors.muted)
            text(timeId, value, timeSize, if (selected) colors.highlightInk else colors.ink)
            val published = if (value == "—") "not published" else value
            val state = if (selected) ", next" else ""
            views.setContentDescription(group, "$description, $published$state, $date")
        }
        bind(R.id.fasting_suhoor_group, R.id.fasting_suhoor_label, R.id.fasting_suhoor_time,
            suhoor, data.suhoor, morning)
        bind(R.id.fasting_iftar_group, R.id.fasting_iftar_label, R.id.fasting_iftar_time,
            eveningLabel, data.iftar, !morning && data.next != null,
            if (data.usesMaghrib) "Iftar (Maghrib begins)" else iftar)
        return views
    }
}
