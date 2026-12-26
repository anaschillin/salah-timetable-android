package io.github.anaschillin.salah.ui

import androidx.appcompat.app.AppCompatActivity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.ViewGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.anaschillin.salah.core.PrayerEvents
import io.github.anaschillin.salah.core.PrayerField
import io.github.anaschillin.salah.core.TextTableParser
import io.github.anaschillin.salah.core.PdfTimetableParser
import io.github.anaschillin.salah.core.UnrecognisedTimetable
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.pdf.PdfTextExtractor
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.widget.WidgetUpdater
import io.github.anaschillin.salah.widget.WidgetConfigActivity
import io.github.anaschillin.salah.widget.WidgetAppearance
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** Deliberately dependency-light native prototype: no runtime permissions required. */
class MainActivity : AppCompatActivity() {
    private val backgroundColor by lazy { SalahPalette.background(this) }
    private val foregroundColor by lazy { SalahPalette.onSurface(this) }
    private val accent by lazy { SalahPalette.primary(this) }
    private val muted by lazy { SalahPalette.muted(this) }
    private val pickPdfCode = 201
    private lateinit var db: TimetableDb
    private lateinit var body: LinearLayout
    private var active: Timetable? = null
    private var pending: Timetable? = null
    private var dashboard: OfflineDashboard? = null
    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            dashboard?.tick()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        SalahPalette.configureAppearance(this)
        super.onCreate(savedInstanceState)
        SalahPalette.applySystemBars(this)
        db = TimetableDb(applicationContext)
        try { active = db.load() }
        catch (_: Exception) { Toast.makeText(this, "Saved timetable cannot be loaded. Your data was not changed.", Toast.LENGTH_LONG).show() }
        val outer = ScrollView(this).apply { setBackgroundColor(backgroundColor); isFillViewport = true }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(28))
        }
        outer.addView(body)
        setContentView(outer)
        // Android 15+ with targetSdk 35 draws edge-to-edge. Keep the header
        // below the actual status bar, instead of clipping the mosque name.
        if (Build.VERSION.SDK_INT >= 35) {
            outer.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(0, bars.top, 0, bars.bottom)
                insets
            }
            outer.requestApplyInsets()
        }
        showHome()
    }
    override fun onStart() { super.onStart(); handler.post(tick); WidgetUpdater.refresh(this); PreviewUpdater.onStart(this) }
    override fun onStop() { handler.removeCallbacks(tick); super.onStop() }
    override fun onDestroy() { io.shutdown(); db.close(); super.onDestroy() }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun text(message: String, size: Float = 16f, color: Int = foregroundColor): TextView = TextView(this).apply {
        this.text = message
        textSize = size
        setTextColor(color)
        setPadding(0, dp(7), 0, dp(7))
    }
    private fun heading(message: String) { body.addView(text(message, 27f, accent)) }
    private fun paragraph(message: String) { body.addView(text(message, 15f, muted)) }
    private fun button(label: String, primary: Boolean = true, action: () -> Unit) {
        body.addView(SalahPalette.button(this, label, primary, action),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
    }
    private fun clear() { body.removeAllViews(); dashboard = null }
    private fun showHome() {
        clear()
        val table = active
        if (table == null) {
            heading("Salah Timetable")
            paragraph("Offline timetable • Private • No account required")
            paragraph("No approved timetable. Select a supported local PDF to begin.")
            button("Choose PDF") { choosePdf() }
            button("Appearance", primary = false) { showAppearancePicker() }
            button("Widget settings", primary = false) { WidgetConfigActivity.showPicker(this) }
            button("App updates", primary = false) { AppUpdates.show(this) }
            paragraph("Known text-based mosque layouts only. Unsupported PDFs are rejected without replacing your saved data.")
            return
        }
        dashboard = OfflineDashboard(
            activity = this,
            table = table,
            mosqueName = db.mosqueName() ?: "My Mosque",
            zone = db.mosqueZone() ?: ZoneId.systemDefault(),
            onImport = { choosePdf() },
            onErase = { confirmErase() },
            onBrowse = { startActivity(Intent(this, TimetableBrowserActivity::class.java)) },
        )
        body.addView(dashboard!!.view())
    }

    private fun showAppearancePicker() {
        val themes = SalahPalette.Theme.entries
        var selected = SalahPalette.selectedTheme(this)
        MaterialAlertDialogBuilder(this)
            .setTitle("Appearance")
            .setSingleChoiceItems(themes.map { it.title }.toTypedArray(), themes.indexOf(selected)) { _, index ->
                selected = themes[index]
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                if (selected != SalahPalette.selectedTheme(this)) {
                    getSharedPreferences(OfflineDashboard.PREFS, MODE_PRIVATE).edit()
                        .putString(SalahPalette.APPEARANCE_KEY, selected.key).apply()
                    WidgetUpdater.refresh(this)
                    recreate()
                }
            }.show()
    }

    private fun confirmErase() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete all local Salah data?")
            .setMessage("The approved timetable, mosque information, source fingerprint and display preferences will be deleted from this app. Your original PDF will remain untouched.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                try {
                    db.erase()
                    getSharedPreferences(OfflineDashboard.PREFS, MODE_PRIVATE).edit().clear().apply()
                    getSharedPreferences(TimetableBrowserActivity.PREFS, MODE_PRIVATE).edit().clear().apply()
                    WidgetAppearance.clear(this)
                    active = null
                    pending = null
                    WidgetUpdater.refresh(this)
                    recreate()
                } catch (_: Exception) {
                    message("Could not delete saved data; try again")
                }
            }.show()
    }
    private fun choosePdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, pickPdfCode)
    }
    @Deprecated("For this dependency-light prototype; migrate to Activity Result APIs later")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickPdfCode || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        clear()
        heading("Extracting PDF locally")
        paragraph("Checking published dates and values. Nothing is uploaded.")
        io.execute {
            try {
                val bytes = PdfTextExtractor.readSelectedPdf(applicationContext, uri)
                val digest = TextTableParser.sha256(bytes)
                val pages = PdfTextExtractor.extract(applicationContext, bytes)
                val imported = PdfTimetableParser.parse(pages, digest)
                runOnUiThread { pending = imported; showReview(imported) }
            } catch (error: Exception) {
                // Never log a PDF or its extracted contents.
                runOnUiThread {
                    showHome()
                    MaterialAlertDialogBuilder(this)
                        .setTitle("PDF not imported")
                        .setMessage(if (error is UnrecognisedTimetable) error.message ?: "Unrecognised PDF" else
                            "This PDF could not be processed on this device. No timetable was saved.")
                        .setPositiveButton("OK", null).show()
                }
            }
        }
    }
    private fun showReview(candidate: Timetable) {
        clear()
        heading("Review before approving")
        paragraph("Import is not active yet. Review source coverage and sample times.")
        paragraph("Dates: ${candidate.start} – ${candidate.end}; ${candidate.rows.size} rows")
        paragraph("Missing dates within range: ${candidate.missingDates}; missing daily beginnings: ${candidate.missingBeginnings}")
        paragraph("Recognised layout: ${candidate.layout}")
        paragraph("SHA-256: ${candidate.sourceHash.take(16)}…")
        val name = TextInputEditText(this).apply {
            setText(db.mosqueName() ?: "My Mosque")
            setSingleLine()
            setTextColor(foregroundColor)
            setHintTextColor(muted)
        }
        val timezone = TextInputEditText(this).apply {
            setText(db.mosqueZone()?.id ?: ZoneId.systemDefault().id)
            setSingleLine()
            setTextColor(foregroundColor)
            setHintTextColor(muted)
        }
        body.addView(TextInputLayout(this).apply {
            hint = "Mosque name"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            addView(name)
        })
        body.addView(TextInputLayout(this).apply {
            hint = "Timezone (e.g. Europe/London)"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            addView(timezone)
        })
        candidate.rows.take(3).forEach { row ->
            body.addView(text(row.date.toString(), 18f, accent))
            paragraph(row.times.entries.joinToString(" • ") { "${it.key.title} ${it.value}" })
        }
        if (candidate.rows.size > 3) paragraph("…and ${candidate.rows.size - 3} more dates")
        button("Approve and save locally") {
            val mosqueName = name.text.toString().trim()
            val zone = try { ZoneId.of(timezone.text.toString().trim()) }
            catch (_: Exception) { message("Enter a valid IANA timezone, for example Europe/London"); return@button }
            if (mosqueName.length !in 1..100) { message("Mosque name must be 1–100 characters"); return@button }
            val save = { saveApproved(candidate, mosqueName, zone) }
            if (active == null) save()
            else MaterialAlertDialogBuilder(this).setTitle("Replace approved timetable?")
                .setMessage("This replaces all previously saved prayer dates in this prototype. No automatic merge is performed.")
                .setNegativeButton("Cancel", null).setPositiveButton("Replace") { _, _ -> save() }.show()
        }
        button("Reject this import", primary = false) { pending = null; showHome() }
    }
    private fun saveApproved(table: Timetable, mosqueName: String, zone: ZoneId) {
        try {
            db.approve(table, mosqueName, zone)
            active = table
            pending = null
            WidgetUpdater.refresh(this)
            showHome()
        } catch (_: Exception) { message("Save failed. The previous approved timetable is unchanged.") }
    }
    private fun message(value: String) { Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
}
