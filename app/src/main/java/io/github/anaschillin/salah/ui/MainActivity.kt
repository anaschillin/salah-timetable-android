package io.github.anaschillin.salah.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** Deliberately dependency-light native prototype: no runtime permissions required. */
class MainActivity : Activity() {
    private val backgroundColor = Color.rgb(12, 26, 33)
    private val foregroundColor = Color.rgb(235, 245, 241)
    private val accent = Color.rgb(115, 208, 173)
    private val muted = Color.rgb(169, 193, 187)
    private val pickPdfCode = 201
    private lateinit var db: TimetableDb
    private lateinit var body: LinearLayout
    private var active: Timetable? = null
    private var pending: Timetable? = null
    private var countdown: TextView? = null
    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refreshCountdowns()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        db = TimetableDb(applicationContext)
        try { active = db.load() }
        catch (_: Exception) { Toast.makeText(this, "Saved timetable cannot be loaded. Your data was not changed.", Toast.LENGTH_LONG).show() }
        val outer = ScrollView(this).apply { setBackgroundColor(backgroundColor); isFillViewport = true }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(30), dp(22), dp(36))
        }
        outer.addView(body)
        setContentView(outer)
        showHome()
    }
    override fun onStart() { super.onStart(); handler.post(tick) }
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
    private fun button(label: String, action: () -> Unit) {
        body.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
    }
    private fun clear() { body.removeAllViews(); countdown = null }
    private fun showHome() {
        clear()
        heading("Salah Timetable")
        paragraph("Offline • Private • No account or internet permission")
        val table = active
        if (table == null) {
            paragraph("No approved timetable. Select a supported PDF to begin. The PDF stays on your device.")
            button("Choose PDF") { choosePdf() }
            paragraph("Supported text PDFs: approved Mosque A annual/monthly, Mosque B 2026 annual and explicit ISO-date tables. Scanned PDFs and unknown layouts need separate verification.")
            return
        }
        val zone = db.mosqueZone() ?: ZoneId.systemDefault()
        heading(db.mosqueName() ?: "Your mosque")
        paragraph("${table.start} – ${table.end} • ${table.rows.size} published dates • ${zone.id}")
        val today = LocalDate.now(zone)
        val row = table.rows.firstOrNull { it.date == today }
        body.addView(text("${today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))}", 19f))
        if (row == null) paragraph("No approved prayer times for today. Import the applicable timetable; times will not be estimated.")
        else {
            val grid = row.times.entries.sortedBy { it.key.ordinal }
            for ((field, time) in grid) {
                val label = "${field.title}:   ${time.format(DateTimeFormatter.ofPattern("HH:mm"))}"
                body.addView(text(label, 17f))
            }
        }
        countdown = text("", 19f, accent).also { body.addView(it) }
        refreshCountdowns()
        button("Replace timetable PDF") { choosePdf() }
        button("Erase all local timetable data") {
            AlertDialog.Builder(this).setTitle("Erase saved timetable?")
                .setMessage("All approved dates, mosque settings and source metadata will be erased from this app. The original PDF in your Documents remains untouched.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Erase") { _, _ ->
                    try { db.erase(); active = null; pending = null; showHome() }
                    catch (_: Exception) { message("Could not erase data; please retry") }
                }.show()
        }
        paragraph("Source SHA-256 (first 12 characters): ${table.sourceHash.take(12)}…")
    }
    private fun refreshCountdowns() {
        val table = active ?: return
        val label = countdown ?: return
        val zone = db.mosqueZone() ?: ZoneId.systemDefault()
        val now = Instant.now()
        val next = PrayerEvents.next(table, zone, now, false)
        val jamaat = PrayerEvents.next(table, zone, now, true)
        fun format(event: io.github.anaschillin.salah.core.PrayerEvent?): String =
            event?.let { "${it.field.title} in ${it.countdown(now)}" } ?: "No upcoming published time available"
        label.text = "Next beginning: ${format(next)}\nNext Jamaat: ${format(jamaat)}"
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
                    AlertDialog.Builder(this)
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
        val name = EditText(this).apply {
            hint = "Mosque name"
            setText(db.mosqueName() ?: "My Mosque")
            setSingleLine()
            setTextColor(foregroundColor)
            setHintTextColor(muted)
        }
        val timezone = EditText(this).apply {
            hint = "Timezone (e.g. Europe/London)"
            setText(db.mosqueZone()?.id ?: ZoneId.systemDefault().id)
            setSingleLine()
            setTextColor(foregroundColor)
            setHintTextColor(muted)
        }
        body.addView(name)
        body.addView(timezone)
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
            else AlertDialog.Builder(this).setTitle("Replace approved timetable?")
                .setMessage("This replaces all previously saved prayer dates in this prototype. No automatic merge is performed.")
                .setNegativeButton("Cancel", null).setPositiveButton("Replace") { _, _ -> save() }.show()
        }
        button("Reject this import") { pending = null; showHome() }
    }
    private fun saveApproved(table: Timetable, mosqueName: String, zone: ZoneId) {
        try {
            db.approve(table, mosqueName, zone)
            active = table
            pending = null
            showHome()
        } catch (_: Exception) { message("Save failed. The previous approved timetable is unchanged.") }
    }
    private fun message(value: String) { Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
}
