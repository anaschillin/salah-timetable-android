package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.TimetableCoverage
import io.github.anaschillin.salah.ui.MainActivity

/** Keep expiry separate from missing-day and read-error states. No cached times on expired hosts. */
internal object WidgetCoverage {
    fun ended(context: Context, coverage: TimetableCoverage, appearance: WidgetAppearance, w: Int, h: Int) =
        status(context, coverage.message, appearance, w, h)

    fun status(context: Context, message: String, appearance: WidgetAppearance, w: Int, h: Int) =
        RemoteViews(context.packageName, R.layout.widget_ended).apply {
            val colors = WidgetColors.resolve(context, appearance.theme)
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            setTextViewText(R.id.widget_status, message)
            setTextColor(R.id.widget_status, colors.ink)
            val size = WidgetUpdater.fitSp(context, message, w - 16f, h - 12f, 18, lines = 5, fineGrained = true)
            setTextViewTextSize(R.id.widget_status, TypedValue.COMPLEX_UNIT_SP, size.takeIf { it > 0 } ?: 10f)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            setOnClickPendingIntent(R.id.widget_body, PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
}
