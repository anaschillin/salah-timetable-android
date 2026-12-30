package io.github.anaschillin.salah.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.anaschillin.salah.R
import io.github.anaschillin.salah.core.TimetableCoverage
import io.github.anaschillin.salah.ui.MainActivity

/** Keep expiry separate from missing-day and read-error states. No cached times on expired hosts. */
internal object WidgetCoverage {
    fun ended(context: Context, coverage: TimetableCoverage, appearance: WidgetAppearance, w: Int, h: Int) =
        RemoteViews(context.packageName, R.layout.widget_ended).apply {
            val colors = WidgetColors.resolve(context, appearance.theme)
            setInt(R.id.widget_body, "setBackgroundResource", colors.background)
            setTextViewText(R.id.widget_status, coverage.message)
            setTextColor(R.id.widget_status, colors.ink)
            val size = WidgetUpdater.fitSp(context, coverage.message, w - 16f, h - 12f, 18, lines = 5, fineGrained = true)
            setTextViewTextSize(R.id.widget_status, TypedValue.COMPLEX_UNIT_SP, size.takeIf { it > 0 } ?: 10f)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            setOnClickPendingIntent(R.id.widget_body, PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }

    fun label(context: Context, view: RemoteViews, coverage: TimetableCoverage?, color: Int, width: Float,
        id: Int = R.id.widget_coverage, stacked: Boolean = false, reserve: Boolean = false) {
        val warning = coverage?.takeUnless { it.ended }
        view.setViewVisibility(id, when {
            warning != null -> View.VISIBLE
            reserve -> View.INVISIBLE
            else -> View.GONE
        })
        if (warning == null) return
        val compact = "Ends ${warning.shortDate}"
        val text = when {
            stacked -> "Ends\n${warning.shortDate}"
            width < 94f -> compact
            else -> warning.notice
        }
        val size = WidgetUpdater.fitSp(context, text, width, if (stacked) 34f else 16f,
            12, lines = if (stacked) 2 else 1, fineGrained = true)
        view.setTextViewText(id, text)
        view.setTextColor(id, color)
        view.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size.takeIf { it > 0f } ?: 8f)
        view.setContentDescription(id, warning.message)
    }

    /** Use the existing action's space on compact hosts, preserving the full 48dp tap area. */
    fun refreshLabel(view: RemoteViews, coverage: TimetableCoverage?) {
        val warning = coverage?.takeUnless { it.ended }
        val label = if (warning == null) "↻" else SpannableString("↻\nEnds\n${warning.shortDate}").apply {
            setSpan(AbsoluteSizeSpan(15, true), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(AbsoluteSizeSpan(10, true), 2, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        view.setTextViewText(R.id.widget_refresh, label)
        view.setContentDescription(R.id.widget_refresh, "Refresh prayer widget" +
            (warning?.let { ". ${it.message}" } ?: ""))
    }
}
