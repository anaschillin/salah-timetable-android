package io.github.anaschillin.salah.widget

import android.appwidget.AppWidgetManager
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import io.github.anaschillin.salah.core.WidgetLayoutPolicy
import kotlin.math.roundToInt

/** Keep candidate sizing and preview diagnostics based on the same host options.
 * An options bundle is advisory: it cannot reveal which size the launcher
 * ultimately selects or the actual pixels drawn on its surface. */
internal object TimelineHostSizing {
    private const val MAX_VARIANTS = 16
    private fun valid(size: SizeF) = size.width in 48f..1600f && size.height in 48f..1600f

    fun exact(options: Bundle): List<SizeF> {
        if (Build.VERSION.SDK_INT < 31) return emptyList()
        @Suppress("DEPRECATION")
        return options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().filter(::valid).distinct().take(MAX_VARIANTS)
    }

    fun legacy(options: Bundle, landscape: Boolean): SizeF? {
        val w = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
            else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val h = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return SizeF(w.toFloat(), h.toFloat()).takeIf(::valid)
    }

    fun previewTarget(options: Bundle, landscape: Boolean, fallback: SizeF): SizeF {
        val paired = legacy(options, landscape)
        val reported = exact(options)
        // Prefer the real orientation-specific pair rather than the tallest
        // size. This also avoids picking a different foldable window blindly.
        return if (paired != null) reported.minByOrNull {
            val dw = it.width - paired.width
            val dh = it.height - paired.height
            dw * dw + dh * dh
        } ?: paired else reported.maxByOrNull { if (landscape) it.width else it.height } ?: fallback
    }

    fun variants(options: Bundle, breakpoints: List<Pair<Int, Int>> = WidgetLayoutPolicy.mosqueBreakpoints): List<SizeF> {
        // A phone normally has two exact sizes. Give genuine reported pairs
        // precedence over generic breakpoints, including legacy paired sizes
        // where the launcher's API31+ list is empty. Keep room for resize
        // fallbacks even if a foldable/host sends an exceptionally long list.
        val supplied = (exact(options) + listOfNotNull(legacy(options, false), legacy(options, true)))
            .distinct().take(8)
        val base = breakpoints.map { (w, h) -> SizeF(w.toFloat(), h.toFloat()) }
        // Some hosts report pre-padding dimensions then select using a smaller
        // content rectangle. Offer slightly smaller fitting pairs at the
        // reported width/height, only when the resulting size is valid.
        val inset = supplied.take(4).mapNotNull {
            val reduced = SizeF(it.width - 16f, it.height - 16f)
            reduced.takeIf(::valid)
        }
        // Retain minimum, narrow, short and medium resize alternatives first;
        // use padding-safe and intermediate variants for the remaining slots.
        return (supplied + base.take(8) + inset + base.drop(8)).distinct().take(MAX_VARIANTS)
    }

    fun description(options: Bundle, landscape: Boolean, renderWidth: Int, renderHeight: Int,
        fontScale: Float, target: SizeF): String {
        fun label(size: SizeF) = "${size.width.roundToInt()}×${size.height.roundToInt()}dp"
        val reported = exact(options)
        val legacyPair = legacy(options, landscape)
        val mode = when {
            WidgetLayoutPolicy.mosqueShort(renderHeight) -> "compact"
            WidgetLayoutPolicy.mosqueMedium(renderWidth, renderHeight) -> "medium"
            else -> "expanded"
        }
        val source = if (reported.isEmpty()) "No exact launcher sizes" else
            "Launcher sizes: " + reported.joinToString(", ", transform = ::label)
        val selected = if (renderWidth != target.width.toInt() || renderHeight != target.height.toInt())
            "Target ${label(target)}; bounded preview ${renderWidth}×${renderHeight}dp"
        else "Preview ${renderWidth}×${renderHeight}dp"
        return "$source\n" +
            (legacyPair?.let { "Orientation pair: ${label(it)} · " } ?: "") +
            "$selected ($mode) · font scale ${(fontScale * 100).roundToInt()}%"
    }
}
