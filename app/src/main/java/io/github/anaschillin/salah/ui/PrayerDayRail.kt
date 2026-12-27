package io.github.anaschillin.salah.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import io.github.anaschillin.salah.core.DashboardLogic
import io.github.anaschillin.salah.core.PrayerTimeline
import java.time.Instant

/** A single accurately scaled lane; the labels and published table are native text. */
internal class PrayerDayRail(
    context: Context,
    private val day: PrayerTimeline.Day,
    private val lane: PrayerTimeline.Lane,
    private val use24Hour: Boolean,
    now: Instant,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = SalahPalette.primary(context)
    private val ink = SalahPalette.onSurface(context)
    private val track = SalahPalette.outline(context)
    private val surface = SalahPalette.container(context)
    private var current = now
    private fun dp(value: Float) = value * resources.displayMetrics.density

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = lane.label + ": " + lane.points.joinToString("; ") { point ->
            "${point.name} ${DashboardLogic.displayTime(point.publishedTime, use24Hour)}, " +
                when (point.state) {
                    PrayerTimeline.State.ELAPSED -> "published time passed"
                    PrayerTimeline.State.NEXT -> "next published event"
                    PrayerTimeline.State.UPCOMING -> "upcoming"
                    PrayerTimeline.State.SCHEDULED -> "published"
                    PrayerTimeline.State.MISSING -> "not published"
                    PrayerTimeline.State.UNRESOLVED -> "local time ambiguous or nonexistent"
                }
        }
    }

    fun update(now: Instant) {
        current = now
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(10f)
        val right = (width - left).coerceAtLeast(left)
        val middle = height / 2f
        fun x(f: Float) = left + (right - left) * f
        paint.strokeCap = Paint.Cap.ROUND
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = track
        canvas.drawLine(left, middle, right, middle, paint)
        day.nowFraction(current)?.let { fraction ->
            paint.color = accent
            canvas.drawLine(left, middle, x(fraction), middle, paint)
        }
        // Render next last, so it remains visible when published times coincide.
        lane.points.sortedBy { it.state == PrayerTimeline.State.NEXT }.forEach { point ->
            val fraction = point.fraction ?: return@forEach
            paint.style = Paint.Style.FILL
            paint.color = if (point.state == PrayerTimeline.State.ELAPSED) track else ink
            canvas.drawCircle(x(fraction), middle, dp(3.5f), paint)
            if (point.state == PrayerTimeline.State.NEXT) {
                paint.color = surface
                canvas.drawCircle(x(fraction), middle, dp(7f), paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2f)
                paint.color = accent
                canvas.drawCircle(x(fraction), middle, dp(6f), paint)
            }
        }
        day.nowFraction(current)?.let { fraction ->
            paint.color = accent
            paint.style = Paint.Style.FILL
            // A small triangle above the line is the live clock, not a prayer marker.
            val pointer = android.graphics.Path().apply {
                moveTo(x(fraction), middle - dp(9f))
                lineTo(x(fraction) - dp(4f), middle - dp(15f))
                lineTo(x(fraction) + dp(4f), middle - dp(15f))
                close()
            }
            canvas.drawPath(pointer, paint)
        }
    }
}
