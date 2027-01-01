package io.github.anaschillin.salah.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import io.github.anaschillin.salah.core.WidgetSnapshot
import io.github.anaschillin.salah.ui.SalahPalette
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.ui.MainActivity
import io.github.anaschillin.salah.R

internal enum class WidgetKind(val title: String, val provider: Class<out SalahWidgetProvider>,
    val width: Int, val height: Int) {
    DAILY("Daily timetable", DailyTimetableWidget::class.java, 286, 230),
    UPCOMING("Next Salah and Jamaat", UpcomingPrayerWidget::class.java, 286, 76),
    SQUARE("Next Jamaat countdown", SquareJamaatWidget::class.java, 144, 160),
    STRIP("Five-prayer Jamaat strip", JamaatStripWidget::class.java, 286, 76),
    HUB("Salah dashboard", DashboardHubWidget::class.java, 320, 360),
    TIMELINE("My Mosque", PrayerTimelineWidget::class.java, 360, 235),
    RAMADAN("Ramadan · Suhoor and Iftar", RamadanWidget::class.java, 330, 150);

    fun views(context: Context, snapshot: WidgetSnapshot, w: Int, h: Int, appearance: WidgetAppearance, widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID): RemoteViews {
        val view = if (snapshot.masjidRemoved) WidgetCoverage.status(context, snapshot.status, appearance, w, h)
        else snapshot.coverage?.takeIf { it.ended }?.let { WidgetCoverage.ended(context, it, appearance, w, h) }
        ?: when (this) {
            DAILY -> WidgetUpdater.dailyViews(context, snapshot, w, h, appearance)
            UPCOMING -> WidgetUpdater.upcomingViews(context, snapshot, w, h, appearance)
            SQUARE -> WidgetUpdater.squareViews(context, snapshot, appearance, w, h)
            STRIP -> WidgetUpdater.stripViews(context, snapshot, w, appearance, h)
            HUB -> WidgetUpdater.hubViews(context, snapshot, w, h, appearance, widgetId)
            TIMELINE -> TimelineWidgetRenderer.views(context, snapshot, w, h, appearance)
            RAMADAN -> RamadanWidgetRenderer.views(context, snapshot, w, h, appearance)
        }
        if (appearance.masjidId != null && widgetId > 0) {
            val intent = if (snapshot.masjidRemoved) Intent(context, WidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            else Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.REQUEST_MASJID, appearance.masjidId)
            view.setOnClickPendingIntent(R.id.widget_body, PendingIntent.getActivity(context, widgetId,
                intent.setAction("${context.packageName}.widget.OPEN_MASJID"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        return view
    }

    companion object {
        // Launcher-configurable activity is exported. Accept only IDs actually
        // bound to one of our own provider components; never trust intent labels.
        fun forId(context: Context, manager: AppWidgetManager, id: Int): WidgetKind? {
            if (id <= 0) return null
            val provider = runCatching { manager.getAppWidgetInfo(id)?.provider }.getOrNull() ?: return null
            return entries.firstOrNull { provider == ComponentName(context, it.provider) }
        }
    }
}

/** Edits are staged until Save; result data contains only the allocated widget ID. */
class WidgetConfigActivity : AppCompatActivity() {
    private var appearance = WidgetAppearance()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState: Bundle?) {
        SalahPalette.configureAppearance(this)
        super.onCreate(savedInstanceState)
        SalahPalette.applySystemBars(this)
        setResult(Activity.RESULT_CANCELED)
        val manager = AppWidgetManager.getInstance(this)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val kind = WidgetKind.forId(this, manager, id) ?: run { finish(); return }
        if (kind == WidgetKind.HUB) {
            runCatching {
                WidgetAppearance.observeHubPlacements(this,
                    manager.getAppWidgetIds(ComponentName(this, DashboardHubWidget::class.java)))
            }
        }
        appearance = WidgetAppearance.read(this, id, kind)
        if (savedInstanceState != null) {
            appearance = WidgetAppearance(
                runCatching { WidgetAppearance.Theme.valueOf(savedInstanceState.getString("theme") ?: "INHERIT") }
                    .getOrDefault(WidgetAppearance.Theme.SYSTEM),
                savedInstanceState.getBoolean("mosque", true),
                savedInstanceState.getBoolean("countdown", true),
                savedInstanceState.getBoolean("dim", true),
                runCatching { WidgetAppearance.StripContent.valueOf(savedInstanceState.getString("strip") ?: "JAMAAT") }
                    .getOrDefault(WidgetAppearance.StripContent.JAMAAT),
                savedInstanceState.getInt("hub", 15) and 15,
                runCatching { WidgetAppearance.Typography.valueOf(savedInstanceState.getString("typography") ?: "BALANCED") }
                    .getOrDefault(WidgetAppearance.Typography.BALANCED),
                runCatching { WidgetAppearance.StripContent.valueOf(savedInstanceState.getString("hubDaily") ?: "BOTH") }
                    .getOrDefault(WidgetAppearance.StripContent.BOTH),
                savedInstanceState.getLong("masjidId").takeUnless { it == 0L })
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(SalahPalette.background(this@WidgetConfigActivity)); isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        scroll.addView(body)
        setContentView(scroll)
        SalahPalette.fitSystemInsets(scroll)
        fun text(label: String, size: Float) = TextView(this).apply {
            text = label
            textSize = size
            setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
            setPadding(0, dp(8), 0, dp(8))
        }
        body.addView(text(kind.title, 25f))
        var refreshPreview: () -> Unit = {}
        fun toggle(label: String, selected: Boolean, update: (Boolean) -> Unit): MaterialSwitch =
            MaterialSwitch(this).apply {
                text = label
                setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
                minHeight = dp(48)
                isChecked = selected
                setOnCheckedChangeListener { _, enabled -> update(enabled); refreshPreview() }
                body.addView(this)
            }
        if (kind == WidgetKind.HUB) {
            body.addView(text("Dashboard sections", 18f))
            val switches = WidgetAppearance.HubModule.entries.associateWith { module ->
                toggle(module.title, appearance.shows(module)) { appearance = appearance.withModule(module, it) }
            }
            body.addView(com.google.android.material.button.MaterialButton(this).apply {
                text = "Use next times and timetable"
                minHeight = dp(48)
                setOnClickListener {
                    switches.forEach { (module, control) ->
                        control.isChecked = module == WidgetAppearance.HubModule.UPCOMING ||
                            module == WidgetAppearance.HubModule.DAILY
                    }
                }
            })
            body.addView(text("Hidden sections free space. Smaller placements may use a compact view; resize to restore your selected sections.", 12f))
        }
        body.addView(text("Widget preview", 14f))
        // Never embed launcher RemoteViews directly into the activity hierarchy.
        // Render detached at bounded dimensions, so inflation, measuring and drawing
        // are isolated and a broken preview cannot prevent editing the widget.
        val options = runCatching { manager.getAppWidgetOptions(id) }.getOrNull() ?: Bundle()
        val maxWidth = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 32
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        @Suppress("DEPRECATION")
        val sizes = if (Build.VERSION.SDK_INT >= 31)
            options.getParcelableArrayList<android.util.SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width in 48f..1600f && it.height in 48f..1600f }
        else emptyList()
        val selectedSize = sizes.maxByOrNull { if (landscape) it.width else it.height }
        val hostTarget = if (kind == WidgetKind.TIMELINE || kind == WidgetKind.RAMADAN)
            TimelineHostSizing.previewTarget(options, landscape, android.util.SizeF(kind.width.toFloat(), kind.height.toFloat()))
        else null
        val width = hostTarget?.width?.toInt() ?: selectedSize?.width?.toInt() ?: options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
            else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: kind.width
        val height = hostTarget?.height?.toInt() ?: selectedSize?.height?.toInt() ?: options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
            else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 } ?: kind.height
        val bounds = hostTarget?.let { WidgetConfigPreview.timelineBounds(this, width, height) }
        val renderWidth = bounds?.first ?: minOf(width, maxWidth.coerceAtLeast(100), 420)
        val renderHeight = bounds?.second ?: height.coerceIn(72, if (kind == WidgetKind.HUB) 480 else 320)
        // Render at the actual host's dp budget, then uniformly scale only the
        // resulting picture to fit this screen. Never reflow to the preview box.
        val previewWidth: Int
        val previewHeight: Int
        if (hostTarget != null) {
            val scale = minOf(1f, minOf(maxWidth.coerceAtLeast(100), 420).toFloat() / renderWidth, 320f / renderHeight)
            previewWidth = (renderWidth * scale).toInt().coerceAtLeast(1)
            previewHeight = (renderHeight * scale).toInt().coerceAtLeast(1)
            if (kind == WidgetKind.TIMELINE) body.addView(text(TimelineHostSizing.description(options, landscape, renderWidth, renderHeight,
                resources.configuration.fontScale, hostTarget), 12f).apply {
                setTextColor(SalahPalette.muted(this@WidgetConfigActivity))
                setTextIsSelectable(true)
            })
        } else {
            previewWidth = renderWidth
            previewHeight = renderHeight
        }
        val preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Widget appearance preview"
            if (hostTarget != null) foreground = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.TRANSPARENT)
                setStroke(dp(1).coerceAtLeast(1), SalahPalette.outline(this@WidgetConfigActivity))
                cornerRadius = dp(24).toFloat()
            }
        }
        val previewUnavailable = text("Preview unavailable. You can still change and save the widget settings.", 14f)
        previewUnavailable.visibility = View.GONE
        body.addView(preview, LinearLayout.LayoutParams(dp(previewWidth), dp(previewHeight)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(previewUnavailable)
        fun loadPreview() = runCatching {
            WidgetUpdater.loadSnapshot(applicationContext, trackRefresh = false, fixedId = appearance.masjidId)
        }
            .getOrElse { WidgetSnapshot.create(null, null, null, java.time.Instant.now(), true, loadFailed = true) }
        var snapshot = loadPreview()
        fun render() {
            val bitmap = WidgetConfigPreview.render(applicationContext, kind, snapshot, renderWidth, renderHeight, appearance)
            preview.setImageBitmap(bitmap)
            preview.visibility = if (bitmap == null) View.GONE else View.VISIBLE
            previewUnavailable.visibility = if (bitmap == null) View.VISIBLE else View.GONE
        }
        refreshPreview = ::render
        val db = TimetableDb(applicationContext)
        val state = try { db.selection() } catch (_: Exception) { null } finally { db.close() }
        if (state != null || appearance.masjidId != null) {
            val masjids = state?.all.orEmpty()
            fun title(): String {
                val fixed = appearance.masjidId
                if (fixed == null) return "Follow active masjid · ${state?.active?.name.orEmpty()}"
                val name = masjids.firstOrNull { it.id == fixed }?.name ?: return "Choose another masjid"
                return "Fixed masjid · $name"
            }
            body.addView(text("Timetable", 18f))
            lateinit var source: TextView
            source = SalahPalette.button(this, title(), false) {
                val choices = listOf("Follow active masjid") + masjids.map { "${it.name} · ${it.zone.id}" }
                val fixedIndex = masjids.indexOfFirst { it.id == appearance.masjidId }
                val checked = when {
                    appearance.masjidId == null -> 0
                    fixedIndex < 0 -> -1
                    else -> fixedIndex + 1
                }
                MaterialAlertDialogBuilder(this).setTitle("Widget timetable")
                    .setSingleChoiceItems(choices.toTypedArray(), checked) { dialog, index ->
                        appearance = appearance.copy(masjidId = masjids.getOrNull(index - 1)?.id)
                        source.text = title()
                        snapshot = loadPreview()
                        render()
                        dialog.dismiss()
                    }.setNegativeButton("Cancel", null).show()
            }
            body.addView(source)
            body.addView(text("A fixed widget keeps its own timetable when you switch masjids or travel.", 14f))
        }
        body.addView(text("Appearance", 18f))
        val themes = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val themeIds = WidgetAppearance.Theme.entries.associateWith { View.generateViewId() }
        for ((theme, viewId) in themeIds) {
            themes.addView(MaterialRadioButton(this).apply {
                this.id = viewId
                text = theme.title
                setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
                minHeight = dp(48)
            })
        }
        themes.check(themeIds.getValue(appearance.theme))
        themes.setOnCheckedChangeListener { _, checked ->
            appearance = appearance.copy(theme = themeIds.entries.firstOrNull { it.value == checked }?.key ?: appearance.theme)
            render()
        }
        body.addView(themes)
        body.addView(text("Text size", 18f))
        val typography = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val typeIds = WidgetAppearance.Typography.entries.associateWith { View.generateViewId() }
        for ((preset, viewId) in typeIds) {
            typography.addView(MaterialRadioButton(this).apply {
                this.id = viewId
                text = preset.title
                setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
                minHeight = dp(48)
            })
        }
        typography.check(typeIds.getValue(appearance.typography))
        typography.setOnCheckedChangeListener { _, checked ->
            appearance = appearance.copy(typography = typeIds.entries.firstOrNull { it.value == checked }?.key ?: appearance.typography)
            render()
        }
        body.addView(typography)
        body.addView(text("Text still fits automatically when the widget is resized.", 12f))
        body.addView(text("Content", 18f))
        if (kind == WidgetKind.RAMADAN) {
            body.addView(text("Fasting times stay visible year-round. After Iftar, the widget shows tomorrow’s times when available.", 14f))
        }
        if (kind != WidgetKind.STRIP) toggle("Show mosque name", appearance.showMosque) { appearance = appearance.copy(showMosque = it) }
        if (kind in listOf(WidgetKind.UPCOMING, WidgetKind.SQUARE, WidgetKind.HUB, WidgetKind.TIMELINE, WidgetKind.RAMADAN))
            toggle("Show live countdown when available", appearance.showCountdown) { appearance = appearance.copy(showCountdown = it) }
        if (kind == WidgetKind.DAILY || kind == WidgetKind.STRIP || kind == WidgetKind.HUB || kind == WidgetKind.TIMELINE)
            toggle("Dim passed prayers", appearance.dimPast) { appearance = appearance.copy(dimPast = it) }
        if (kind == WidgetKind.STRIP || kind == WidgetKind.HUB || kind == WidgetKind.TIMELINE) {
            body.addView(text(if (kind == WidgetKind.TIMELINE) "Times" else "Filmstrip times", 16f))
            val content = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val contentIds = WidgetAppearance.StripContent.entries.associateWith { View.generateViewId() }
            for ((mode, viewId) in contentIds) {
                content.addView(MaterialRadioButton(this).apply {
                    this.id = viewId
                    text = mode.title
                    setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
                    minHeight = dp(48)
                })
            }
            content.check(contentIds.getValue(appearance.stripContent))
            content.setOnCheckedChangeListener { _, checked ->
                appearance = appearance.copy(stripContent = contentIds.entries.firstOrNull { it.value == checked }?.key ?: appearance.stripContent)
                render()
            }
            body.addView(content)
        }
        if (kind == WidgetKind.HUB) {
            body.addView(text("Daily timetable times", 16f))
            val daily = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val dailyIds = WidgetAppearance.StripContent.entries.associateWith { View.generateViewId() }
            for ((mode, viewId) in dailyIds) {
                daily.addView(MaterialRadioButton(this).apply {
                    this.id = viewId
                    text = "Daily: ${mode.title}"
                    setTextColor(SalahPalette.onSurface(this@WidgetConfigActivity))
                    minHeight = dp(48)
                })
            }
            daily.check(dailyIds.getValue(appearance.hubDailyContent))
            daily.setOnCheckedChangeListener { _, checked ->
                appearance = appearance.copy(hubDailyContent = dailyIds.entries.firstOrNull { it.value == checked }?.key ?: appearance.hubDailyContent)
                render()
            }
            body.addView(daily)
        }
        lateinit var saveButton: android.view.View
        saveButton = SalahPalette.button(this, "Save widget", true) {
            saveButton.isEnabled = false
            WidgetUpdater.saveAppearance(this, id, kind, appearance) { success ->
                if (!isFinishing && !isDestroyed) {
                    if (success) {
                        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    } else {
                        saveButton.isEnabled = true
                        android.widget.Toast.makeText(this, "Widget could not be updated.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        body.addView(saveButton)
        body.addView(SalahPalette.button(this, "Cancel", false) { finish() })
        // Controls are attached before attempting the optional preview.
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("theme", appearance.theme.name)
        outState.putBoolean("mosque", appearance.showMosque)
        outState.putBoolean("countdown", appearance.showCountdown)
        outState.putBoolean("dim", appearance.dimPast)
        outState.putString("strip", appearance.stripContent.name)
        outState.putInt("hub", appearance.hubModules)
        outState.putString("typography", appearance.typography.name)
        outState.putString("hubDaily", appearance.hubDailyContent.name)
        outState.putLong("masjidId", appearance.masjidId ?: 0L)
    }

    companion object {
        /** In-app fallback for launchers that do not expose reconfiguration. */
        fun showPicker(activity: Activity) {
            val manager = AppWidgetManager.getInstance(activity)
            val installed = WidgetKind.entries.flatMap { kind ->
                manager.getAppWidgetIds(ComponentName(activity, kind.provider)).map { kind to it }
            }
            if (installed.isEmpty()) {
                MaterialAlertDialogBuilder(activity).setTitle("Widget settings")
                    .setMessage("Add a Salah Timetable widget to your home screen first.")
                    .setPositiveButton("OK", null).show()
                return
            }
            val db = TimetableDb(activity)
            val state = try { db.selection() } catch (_: Exception) { null } finally { db.close() }
            val labels = installed.map { (kind, id) ->
                val fixed = WidgetAppearance.read(activity, id, kind).masjidId
                val source = when {
                    fixed != null -> state?.all?.firstOrNull { it.id == fixed }?.name ?: "Unavailable"
                    (state?.all?.size ?: 0) > 1 -> "Follow active"
                    else -> null
                }
                listOfNotNull(kind.title, source, "#$id").joinToString(" · ")
            }.toTypedArray()
            MaterialAlertDialogBuilder(activity).setTitle("Choose widget").setItems(labels) { _, index ->
                activity.startActivity(Intent(activity, WidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, installed[index].second))
            }.setNegativeButton("Cancel", null).show()
        }
    }
}

/** A screenshot of the same RemoteViews the launcher receives, not an interactive widget. */
internal object WidgetConfigPreview {
    fun timelineBounds(context: Context, widthDp: Int, heightDp: Int): Pair<Int, Int> {
        val width = widthDp.coerceIn(1, 1600)
        val height = heightDp.coerceIn(1, 1600)
        val density = context.resources.displayMetrics.density
        val scale = minOf(1f, 1600f / (width * density), 1600f / (height * density))
        return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
    }

    fun render(context: Context, kind: WidgetKind, snapshot: WidgetSnapshot, widthDp: Int, heightDp: Int,
        appearance: WidgetAppearance): Bitmap? = safely {
        val (boundedWidth, boundedHeight) = if (kind == WidgetKind.TIMELINE || kind == WidgetKind.RAMADAN)
            timelineBounds(context, widthDp, heightDp)
        else widthDp.coerceIn(72, 420) to heightDp.coerceIn(72, if (kind == WidgetKind.HUB) 480 else 320)
        val density = context.resources.displayMetrics.density
        val w = (boundedWidth * density).toInt().coerceIn(1, 1600)
        val h = (boundedHeight * density).toInt().coerceIn(1, 1600)
        val parent = FrameLayout(context)
        val child = kind.views(context, snapshot, boundedWidth, boundedHeight, appearance).apply(context, parent)
        child.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        child.layout(0, 0, w, h)
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            it.density = context.resources.displayMetrics.densityDpi
            child.draw(Canvas(it))
        }
    }

    internal fun safely(draw: () -> Bitmap): Bitmap? = try {
        draw()
    } catch (_: RuntimeException) {
        // Host-specific RemoteViews/graphics failures must not block configuration.
        null
    }
}
