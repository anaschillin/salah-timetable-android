package io.github.anaschillin.salah.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.anaschillin.salah.core.TextTableParser
import io.github.anaschillin.salah.core.PdfTimetableParser
import io.github.anaschillin.salah.core.UnrecognisedTimetable
import io.github.anaschillin.salah.core.PublishedPdfLayouts
import io.github.anaschillin.salah.core.Timetable
import io.github.anaschillin.salah.pdf.PdfTextExtractor
import io.github.anaschillin.salah.reminder.TimetableReminder
import io.github.anaschillin.salah.store.ApprovedMasjid
import io.github.anaschillin.salah.store.Masjid
import io.github.anaschillin.salah.store.ImportReview
import io.github.anaschillin.salah.store.SavedTimetable
import io.github.anaschillin.salah.store.TimetableDb
import io.github.anaschillin.salah.widget.WidgetUpdater
import io.github.anaschillin.salah.widget.WidgetAppearance
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors

/** The dashboard and PDF import work without any optional permissions. */
class MainActivity : AppCompatActivity() {
    private val backgroundColor by lazy { SalahPalette.background(this) }
    private val foregroundColor by lazy { SalahPalette.onSurface(this) }
    private val accent by lazy { SalahPalette.primary(this) }
    private val muted by lazy { SalahPalette.muted(this) }
    private val pickPdfCode = 201
    private val addYearCode = 202
    private val addMasjidCode = 203
    private var pickerMasjid: Long = 0
    private var masjidsReturn = AppDestination.TODAY
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) TimetableReminder.refresh(this)
        message(if (granted) "Timetable notifications allowed" else "Timetable notifications are off")
    }
    private lateinit var db: TimetableDb
    private lateinit var body: LinearLayout
    private lateinit var shell: AdaptiveAppShell
    private var destination = AppDestination.TODAY
    // Leave the root gesture to Android for the predictive back-to-home animation.
    private val pageBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { back() }
    }
    private var returnDestination = AppDestination.TODAY
    private var importReturn = AppDestination.TODAY
    private var todayScroll: ScrollView? = null
    private var browser: TimetableBrowserPane? = null
    private var restoredBrowser: Bundle? = null
    private var restoredDay = 0
    private var restoredScroll = 0
    private var importGeneration = 0
    private var approved: ApprovedMasjid? = null
    private val active get() = approved?.table
    internal val masjids get() = approved?.selection
    private var loadFailed = false
    private var pending: Timetable? = null
    private var dashboard: OfflineDashboard? = null
    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            // No polling of SQLite. Re-read once at the selected masjid's local return boundary.
            if (destination != AppDestination.IMPORT && masjids?.returnAt?.let { !Instant.now().isBefore(it) } == true) {
                refreshSelection()
            }
            if (destination == AppDestination.TODAY) dashboard?.tick()
            if (destination == AppDestination.TIMETABLE) browser?.tick()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        SalahPalette.configureAppearance(this)
        super.onCreate(savedInstanceState)
        SalahPalette.applySystemBars(this)
        db = TimetableDb(applicationContext)
        readApproved()
        shell = AdaptiveAppShell(this, { showDestination(it) }, { openSettings() }, { back() })
        setContentView(shell.root)
        pickerMasjid = savedInstanceState?.getLong("picker_masjid") ?: 0L
        masjidsReturn = restoreDestination(savedInstanceState?.getString("masjids_return"), AppDestination.TODAY)
        val sameMasjid = savedInstanceState?.getLong("active_masjid") == approved?.masjid?.id
        if (sameMasjid) restoredDay = savedInstanceState?.getInt("today_day") ?: 0
        if (sameMasjid) restoredScroll = savedInstanceState?.getInt("today_scroll") ?: 0
        if (sameMasjid) restoredBrowser = savedInstanceState?.getBundle("browser")
        returnDestination = restoreDestination(savedInstanceState?.getString("return_destination"), AppDestination.TODAY)
        val requested = restoreDestination(savedInstanceState?.getString("destination"),
            if (intent.getBooleanExtra(OPEN_SETTINGS, false)) AppDestination.SETTINGS else AppDestination.TODAY)
        showDestination(if (requested == AppDestination.IMPORT) AppDestination.TODAY else requested)
        onBackPressedDispatcher.addCallback(this, pageBack)
        if (savedInstanceState == null) offerWidgetMasjid(intent)
    }

    companion object {
        internal const val OPEN_SETTINGS = "open_settings"
        internal const val REQUEST_MASJID = "request_masjid"
    }

    // An incoming intent may request a switch, never perform one without a user decision.
    private fun offerWidgetMasjid(intent: Intent) {
        val id = intent.getLongExtra(REQUEST_MASJID, 0L)
        val state = masjids ?: return
        val chosen = state.all.firstOrNull { it.id == id && it != state.active } ?: return
        val warning = if (state.returnAt != null) " This will end holiday mode." else ""
        MaterialAlertDialogBuilder(this).setTitle("Switch to ${chosen.name}?")
            .setMessage("Today is using ${state.active.name}. The widget is fixed to ${chosen.name}.$warning")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Switch") { _, _ -> selectMasjid(chosen) }.show()
    }

    private fun restoreDestination(value: String?, fallback: AppDestination) =
        AppDestination.entries.firstOrNull { it.name == value } ?: fallback

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (destination == AppDestination.IMPORT) {
            importGeneration++
            pending = null
            showDestination(importReturn)
        }
        refreshSelection()
        if (intent.getBooleanExtra(OPEN_SETTINGS, false)) openSettings() else {
            showDestination(AppDestination.TODAY)
            offerWidgetMasjid(intent)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("picker_masjid", pickerMasjid)
        outState.putLong("active_masjid", approved?.masjid?.id ?: 0L)
        outState.putString("masjids_return", masjidsReturn.name)
        outState.putString("destination", destination.name)
        outState.putString("return_destination", returnDestination.name)
        outState.putInt("today_day", dashboard?.selectedOffset ?: restoredDay)
        outState.putInt("today_scroll", todayScroll?.scrollY ?: restoredScroll)
        browser?.let { outState.putBundle("browser", it.saveState()) } ?: restoredBrowser?.let { outState.putBundle("browser", it) }
        super.onSaveInstanceState(outState)
    }

    override fun onStart() { super.onStart(); handler.post(tick); WidgetUpdater.refresh(this); AppUpdates.onStart(this) }
    override fun onResume() {
        super.onResume()
        if (active != null) TimetableReminder.refresh(this)
        AppUpdates.onResume(this)
    }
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
    private fun newScroll(): ScrollView = ScrollView(this).apply {
        setBackgroundColor(backgroundColor)
        isFillViewport = true
        body = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        addView(body)
    }

    private fun readApproved() {
        try {
            approved = db.approved()
            loadFailed = false
        } catch (_: Exception) {
            // A failed database read must never look like an invitation to replace the timetable.
            approved = null
            loadFailed = true
        }
    }

    private fun retryLoading() {
        readApproved()
        todayScroll = null
        showDestination(destination)
        if (active != null) {
            TimetableReminder.refresh(this)
            WidgetUpdater.refresh(this)
        }
    }

    override fun onRestart() {
        super.onRestart()
        if (destination != AppDestination.IMPORT) refreshSelection()
    }

    private fun refreshSelection() {
        val previous = masjids
        val failed = loadFailed
        if (!failed && previous != null && runCatching { db.selection() == previous }.getOrDefault(false)) return
        readApproved()
        if (previous != masjids || failed != loadFailed) {
            resetPages()
            showDestination(destination)
            WidgetUpdater.refresh(this)
        }
    }

    internal fun openMasjids() {
        if (masjids == null) return
        masjidsReturn = destination
        showDestination(AppDestination.MASJIDS)
    }

    internal fun selectMasjid(masjid: Masjid, primary: Boolean = false, lastDay: java.time.LocalDate? = null) {
        changeMasjids { db.select(masjid, primary, lastDay) }
    }

    internal fun removeMasjid(masjid: Masjid) {
        changeMasjids(stay = true) { db.remove(masjid) }
    }

    private fun changeMasjids(stay: Boolean = false, update: () -> Unit) {
        try {
            update()
        } catch (_: Exception) {
            refreshSelection()
            message("Could not make that change. Check the saved masjid and try again.")
            return
        }
        readApproved()
        resetPages()
        showDestination(if (stay) AppDestination.MASJIDS else AppDestination.TODAY)
        TimetableReminder.refresh(this)
        WidgetUpdater.refresh(this)
    }

    private fun openSettings() {
        if (destination != AppDestination.SETTINGS && destination != AppDestination.IMPORT) {
            // A renewal action can arrive while managing masjids from Settings.
            if (destination != AppDestination.MASJIDS) returnDestination = destination
            if (active == null) {
                readApproved()
                todayScroll = null
            }
            showDestination(AppDestination.SETTINGS)
        }
    }

    private fun back() {
        when (destination) {
            AppDestination.MASJIDS -> showDestination(masjidsReturn)
            AppDestination.SETTINGS -> showDestination(returnDestination)
            AppDestination.TIMETABLE -> showDestination(AppDestination.TODAY)
            AppDestination.IMPORT -> {
                // A cancelled extraction cannot later replace the current screen.
                importGeneration++
                pending = null
                showDestination(importReturn)
            }
            AppDestination.TODAY -> finish()
        }
    }

    private fun showDestination(requested: AppDestination) {
        val target = if (requested in listOf(AppDestination.TIMETABLE, AppDestination.MASJIDS) && active == null) AppDestination.TODAY else requested
        destination = target
        pageBack.isEnabled = target != AppDestination.TODAY
        val table = active
        when (target) {
            AppDestination.TODAY -> {
                val existing = todayScroll
                val pane = if (existing != null) {
                    dashboard?.view()
                    existing
                } else {
                    val scroll = newScroll()
                    if (table == null) {
                        heading("Salah Timetable")
                        if (loadFailed) {
                            paragraph("Could not read the saved timetable. Your data is unchanged.")
                            button("Retry loading timetable", action = ::retryLoading)
                        } else {
                            paragraph("No approved timetable. Choose the current year’s PDF first. Then use Add another year in Settings.")
                            button("Choose PDF") { choosePdf() }
                            paragraph("PDFs are processed locally. Unsupported layouts are rejected without replacing your saved data.")
                        }
                    } else {
                        val view = OfflineDashboard(this, table, checkNotNull(approved).masjid.name,
                            checkNotNull(approved).masjid.zone, restoredDay)
                        dashboard = view
                        body.addView(view.view())
                    }
                    todayScroll = scroll
                    scroll.post { scroll.scrollTo(0, restoredScroll) }
                    scroll
                }
                shell.show(target, pane, table != null)
            }
            AppDestination.TIMETABLE -> {
                val existing = browser
                val view = if (existing != null) existing.also { it.refresh() }
                    else TimetableBrowserPane(this, requireNotNull(table),
                        checkNotNull(approved).masjid.name, checkNotNull(approved).masjid.zone, restoredBrowser)
                        .also { browser = it; restoredBrowser = null }
                shell.show(target, view.view(), true)
            }
            AppDestination.MASJIDS -> shell.show(target, MasjidsPane(this, checkNotNull(masjids)).view(), true)
            AppDestination.SETTINGS -> shell.show(target, SettingsPane(this, table, { showAppearancePicker() },
                { choosePdf() }, { confirmErase() }, if (loadFailed) ::retryLoading else null).view(), table != null)
            AppDestination.IMPORT -> shell.show(target, newScroll(), table != null)
        }
    }

    internal fun openFastingTimetable(date: java.time.LocalDate, seasonal: Boolean) {
        if (active == null) return
        showDestination(AppDestination.TIMETABLE)
        browser?.openFasting(date, seasonal)
    }

    private fun resetPages() {
        todayScroll = null
        dashboard = null
        browser = null
        restoredBrowser = null
        restoredDay = 0
        restoredScroll = 0
    }

    private fun showHome() {
        resetPages()
        showDestination(AppDestination.TODAY)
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

    internal fun manageExpiryNotification() {
        val settings = getSharedPreferences(OfflineDashboard.PREFS, MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !settings.getBoolean("expiry_permission_requested", false)) {
            settings.edit().putBoolean("expiry_permission_requested", true).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        // After a denial, an explicit tap lets the user change the decision in Android.
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } catch (_: android.content.ActivityNotFoundException) {
            message("Open Notifications in this app’s Android settings.")
        } catch (_: SecurityException) {
            message("Android blocked the notification settings screen.")
        }
    }

    private fun confirmErase() {
        val expected = masjids?.all?.singleOrNull()?.saved() ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete all local Salah data?")
            .setMessage("The approved timetable, mosque information, source fingerprint and display preferences will be deleted from this app. Your original PDF will remain untouched.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                try {
                    db.erase(expected)
                    TimetableReminder.refresh(this)
                    getSharedPreferences(OfflineDashboard.PREFS, MODE_PRIVATE).edit().clear().apply()
                    getSharedPreferences(TimetableBrowserActivity.PREFS, MODE_PRIVATE).edit().clear().apply()
                    WidgetAppearance.clear(this)
                    approved = null
                    pending = null
                    WidgetUpdater.refresh(this)
                    showHome()
                    recreate()
                } catch (_: Exception) {
                    message("Could not delete saved data; try again")
                }
            }.show()
    }
    internal fun choosePdf() = pickPdf(pickPdfCode)
    internal fun chooseAdditionalYear() = pickPdf(addYearCode)
    internal fun chooseMasjidPdf() = pickPdf(addMasjidCode)

    // Keep the add-only constraint even if Android recreates the activity in the picker.
    private fun pickPdf(requestCode: Int) {
        pickerMasjid = approved?.masjid?.id ?: 0L
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, requestCode)
    }
    @Deprecated("For this dependency-light prototype; migrate to Activity Result APIs later")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || requestCode !in listOf(pickPdfCode, addYearCode, addMasjidCode)) return
        val uri: Uri = data?.data ?: return
        importReturn = destination
        val addingMasjid = requestCode == addMasjidCode
        val targetId = pickerMasjid
        val generation = ++importGeneration
        showDestination(AppDestination.IMPORT)
        heading("Extracting PDF locally")
        paragraph("Checking published dates and values. Nothing is uploaded.")
        io.execute {
            try {
                val bytes = PdfTextExtractor.readSelectedPdf(applicationContext, uri)
                val digest = TextTableParser.sha256(bytes)
                val pages = PdfTextExtractor.extract(applicationContext, bytes)
                val imported = PdfTimetableParser.parse(pages, digest)
                val saved = if (addingMasjid) SavedTimetable(null, null, emptyMap()) else db.saved()
                // A picker can remain open while a holiday ends or another screen switches masjids.
                if (!addingMasjid && (saved.masjidId ?: 0L) != targetId) {
                    runOnUiThread {
                        if (!isDestroyed && generation == importGeneration) {
                            readApproved()
                            resetPages()
                            showDestination(importReturn)
                            message("The active masjid changed. Choose the PDF again for the intended masjid.")
                        }
                    }
                    return@execute
                }
                runOnUiThread {
                    if (!isDestroyed && generation == importGeneration) {
                        pending = imported
                        showReview(imported, saved, addOnly = requestCode == addYearCode, addMasjid = addingMasjid)
                    }
                }
            } catch (error: Exception) {
                // Never log a PDF or its extracted contents.
                runOnUiThread {
                    if (isDestroyed || generation != importGeneration) return@runOnUiThread
                    showDestination(importReturn)
                    MaterialAlertDialogBuilder(this)
                        .setTitle("PDF not imported")
                        .setMessage(if (error is UnrecognisedTimetable) error.message ?: "Unrecognised PDF" else
                            "This PDF could not be processed on this device. No timetable was saved.")
                        .setPositiveButton("OK", null).show()
                }
            }
        }
    }
    internal fun showReview(candidate: Timetable, saved: SavedTimetable, addOnly: Boolean = false,
        addMasjid: Boolean = false) {
        showDestination(AppDestination.IMPORT)
        val year = candidate.start.year
        heading(when {
            addMasjid -> "Add masjid"
            addOnly -> "Add $year timetable"
            else -> "Review before approving"
        })
        if (addMasjid) {
            paragraph("Choose a distinct name and check the local timezone. Your saved masjids and current selection will stay the same.")
        } else if (!addOnly && saved.name != null) {
            paragraph("Updating ${saved.name}. For a different masjid, use Add masjid in Manage masjids.")
        }
        paragraph("Import is not active yet. Review source coverage and sample times.")
        paragraph("Dates: ${candidate.start} – ${candidate.end}; ${candidate.rows.size} rows")
        paragraph("Missing dates within range: ${candidate.missingDates}; missing daily beginnings: ${candidate.missingBeginnings}")
        PublishedPdfLayouts.sourceNotice(candidate)?.let { body.addView(text(it, 16f, accent)) }
        paragraph("Recognised layout: ${candidate.layout}")
        paragraph("SHA-256: ${candidate.sourceHash.take(16)}…")
        fun samples() {
            candidate.rows.take(3).forEach { row ->
                body.addView(text(row.date.toString(), 18f, accent))
                paragraph(row.times.entries.joinToString(" • ") { "${it.key.title} ${it.value}" })
            }
            if (candidate.rows.size > 3) paragraph("…and ${candidate.rows.size - 3} more dates")
        }
        fun reject() {
            pending = null
            showDestination(importReturn)
        }
        fun impactFor(plan: ImportReview) = buildString {
            fun years(values: Set<Int>) = values.sorted().joinToString().ifEmpty { "None" }
            if (plan.replaceAll) {
                if (saved.name != plan.name) append("Mosque changed from ${saved.name} to ${plan.name}.\n")
                if (saved.zone != plan.zone) append("Timezone changed from ${saved.zone} to ${plan.zone}.\n")
                val layout = saved.sources.values.first().layout
                if (layout != candidate.layout) append("PDF layout changed from $layout to ${candidate.layout}.\n")
                if ((masjids?.all?.size ?: 0) > 1) append("Only ${saved.name} will lose its saved dates.\n")
                else append("All saved dates will be removed.\n")
                append("The new timetable starts on ${candidate.start}.\n")
            }
            append("Add: ${years(plan.added)}\nReplace: ${years(plan.replaced)}\n")
            append("Keep: ${years(plan.kept)}\nRemove: ${years(plan.removed)}")
            if (plan.replaced.isNotEmpty()) append("\nThis file replaces the entire saved year, including dates absent from this PDF.")
        }
        if (addOnly) {
            val name = saved.name
            val zone = saved.zone
            if (name == null || zone == null || saved.sources.isEmpty()) {
                paragraph("No saved mosque to add this year to. Open Settings to review your timetable.")
            } else {
                val plan = saved.review(candidate, name, zone)
                paragraph("$name · ${zone.id}")
                when {
                    plan.canAddYear -> {
                        body.addView(text(impactFor(plan)))
                        paragraph("Check that this PDF belongs to $name. All saved years will stay available.")
                        samples()
                        button("Add $year and keep saved years") { saveApproved(candidate, plan, addOnly = true) }
                    }
                    plan.replaceAll -> paragraph("This PDF has a different layout. Choose a PDF matching the saved " +
                        "layout (${saved.sources.values.first().layout}). No saved dates have changed.")
                    else -> paragraph("$year is already saved. To replace that year, use Import / replace PDF in Settings. " +
                        "No saved dates have changed.")
                }
            }
            button("Cancel", primary = false, action = ::reject)
            return
        }
        val name = TextInputEditText(this).apply {
            setText(if (addMasjid) "" else saved.name ?: "My Mosque")
            setSingleLine()
            setTextColor(foregroundColor)
            setHintTextColor(muted)
        }
        val timezone = TextInputEditText(this).apply {
            setText(saved.zone?.id ?: ZoneId.systemDefault().id)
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
        val impact = text("", 15f)
        body.addView(impact)
        fun review(): ImportReview? {
            val mosque = name.text.toString().trim()
            if (mosque.length !in 1..100) return null
            val zone = runCatching { ZoneId.of(timezone.text.toString().trim()) }.getOrNull() ?: return null
            return saved.review(candidate, mosque, zone)
        }
        fun duplicate(plan: ImportReview) = masjids?.all.orEmpty().any {
            it.id != plan.saved.masjidId && it.name.equals(plan.name, ignoreCase = true)
        }
        fun updateImpact() {
            val plan = review()
            impact.text = if (plan == null) "Enter a mosque name and valid timezone to review changes."
            else if (duplicate(plan)) "That name is already saved. Choose a different name."
            else impactFor(plan)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateImpact()
        }
        name.addTextChangedListener(watcher)
        timezone.addTextChangedListener(watcher)
        updateImpact()
        samples()
        button(if (addMasjid) "Approve and add masjid" else "Approve and save locally") {
            val plan = review() ?: run {
                message("Enter a mosque name (1–100 characters) and a valid timezone, e.g. Europe/London")
                return@button
            }
            if (duplicate(plan)) {
                message("That name is already saved. Choose a different name.")
                return@button
            }
            if (!plan.replaceAll && plan.replaced.isEmpty()) {
                saveApproved(candidate, plan, addMasjid = addMasjid)
            } else {
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(if (plan.replaceAll) "Remove all dates for ${saved.name}?" else "Replace ${plan.year}?")
                    .setMessage(impact.text)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(when {
                        !plan.replaceAll -> "Replace year"
                        (masjids?.all?.size ?: 0) > 1 -> "Replace this masjid"
                        else -> "Remove all and import"
                    }) { _, _ ->
                        saveApproved(candidate, plan, removalConfirmed = plan.replaceAll)
                    }
                if (plan.replaceAll && year !in saved.sources && saved.sources.values.all { it.layout == candidate.layout }) {
                    // Return to review with the original details. The user still has to approve.
                    dialog.setNeutralButton("Use saved mosque") { _, _ ->
                        name.setText(saved.name)
                        timezone.setText(saved.zone?.id)
                    }
                }
                dialog.show()
            }
        }
        button("Reject this import", primary = false, action = ::reject)
    }
    private fun saveApproved(table: Timetable, plan: ImportReview, removalConfirmed: Boolean = false,
        addOnly: Boolean = false, addMasjid: Boolean = false) {
        try {
            db.approve(table, plan.name, plan.zone, plan, removalConfirmed, addOnly, addMasjid)
        } catch (_: Exception) {
            message("Save failed. The previous approved timetable is unchanged.")
            return
        }
        readApproved()
        pending = null
        if (addMasjid && !loadFailed) {
            resetPages()
            showDestination(AppDestination.MASJIDS)
            message("${plan.name} saved. Choose it to switch timetables.")
        } else showHome()
        TimetableReminder.refresh(this)
        WidgetUpdater.refresh(this)
    }
    private fun message(value: String) { Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
}
