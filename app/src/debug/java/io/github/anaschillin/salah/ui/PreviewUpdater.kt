package io.github.anaschillin.salah.ui

import android.app.Activity
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Lifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.anaschillin.salah.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URL
import java.lang.ref.WeakReference
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

/** Private, explicitly enabled Preview update channel. No timetable access. */
object PreviewUpdater {
    private const val API = "https://api.github.com/repos/anaschillin/salah-timetable-android"
    private const val APK = "salah-timetable-android-preview.apk"
    private const val PIN = "84de5179bd9e6fc41b274d0c40908e833e1e82b1284c95a32f66cb30dbc19890"
    private const val ALIAS = "salah-preview-updates-v1"
    private const val JOB_ID = 93621
    private const val PERIOD = 24L * 60 * 60 * 1000
    private const val MAX_APK = 100L * 1024 * 1024
    private val worker = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private var generation = 0L
    // All flight operations run under lock alongside the existing generation gate.
    private val flight = CheckFlight()
    private const val READY = "Verified update ready to install"
    // Main-thread UI state only. Never retain an Activity from the background worker.
    private var activeDialog = WeakReference<AlertDialog>(null)
    private var manualActivity = WeakReference<Activity>(null)
    private var installPermission: PendingPermission? = null

    internal data class UpdateOffer(val installed: String, val available: String, val digest: String)
    private data class PendingPermission(val activity: WeakReference<Activity>, val offer: UpdateOffer, val epoch: Long)

    /** Only a newer, verified, still-present APK is eligible for an install offer. */
    internal fun readyOffer(installed: String, available: String?, digest: String?,
        enabled: Boolean, verified: Boolean, fileExists: Boolean): UpdateOffer? {
        if (!enabled || !verified || !fileExists) return null
        val old = version(installed) ?: return null
        val name = available ?: return null
        val next = version(name) ?: return null
        if (compare(next, old) <= 0 || digest == null || !digest.matches(Regex("[0-9a-f]{64}"))) return null
        return UpdateOffer(installed, name, digest)
    }

    private fun readyOffer(c: Context): UpdateOffer? = synchronized(lock) {
        val p = prefs(c)
        if (!enabled(c) || flight.checking) return@synchronized null
        readyOffer(installed(c).versionName.orEmpty(), p.getString("readyVersion", null),
            p.getString("digest", null), enabled(c), p.getString("status", null) == READY, ready(c).isFile)
    }

    private fun resumed(a: Activity): Boolean =
        !a.isFinishing && !a.isDestroyed &&
            ((a as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true)

    private fun track(a: Activity, dialog: AlertDialog): AlertDialog {
        val owner = a as? LifecycleOwner
        val observer = object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) { dialog.dismiss() }
        }
        dialog.setOnDismissListener {
            owner?.lifecycle?.removeObserver(observer)
            if (activeDialog.get() === dialog) activeDialog.clear()
        }
        activeDialog = WeakReference(dialog)
        dialog.show()
        owner?.lifecycle?.addObserver(observer)
        return dialog
    }

    /** The manual UI can observe a running check without starting another request.
     * Completion drains exactly once and is delivered outside the updater lock. */
    internal class CheckFlight {
        private var callbacks: MutableList<() -> Unit>? = null
        val checking: Boolean get() = callbacks != null

        fun start(done: () -> Unit) {
            kotlin.check(callbacks == null)
            callbacks = mutableListOf(done)
        }

        fun join(done: () -> Unit): Boolean {
            val active = callbacks ?: return false
            active.add(done)
            return true
        }

        fun finish(): List<() -> Unit> {
            val completed = callbacks.orEmpty()
            callbacks = null
            return completed
        }
    }
    private val redirects = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")
    private fun prefs(c: Context) = c.getSharedPreferences("preview_updates", Context.MODE_PRIVATE)
    private fun enabled(c: Context) = prefs(c).getString("secret", null) != null
    private fun ready(c: Context) = File(c.filesDir, "updates/ready/$APK")
    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        val existing = keyStore().getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        kotlin.check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    private fun save(c: Context, token: String) = synchronized(lock) {
        require(token.startsWith("github_pat_") && token.length in 20..512)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        generation++
        kotlin.check(prefs(c).edit().clear()
            .putString("secret", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).commit())
        ready(c).delete()
    }
    private fun token(c: Context): String {
        val p = prefs(c)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, Base64.decode(p.getString("iv", ""), Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(p.getString("secret", ""), Base64.NO_WRAP)), Charsets.UTF_8)
    }
    private fun disable(c: Context) = synchronized(lock) {
        generation++
        prefs(c).edit().clear().commit()
        runCatching { keyStore().deleteEntry(ALIAS) }
        ready(c).delete()
        c.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
    private fun schedule(c: Context) {
        if (!enabled(c)) return
        val jobs = c.getSystemService(JobScheduler::class.java) ?: return
        if (jobs.getPendingJob(JOB_ID) == null) {
            jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, PreviewUpdateJob::class.java))
                .setPeriodic(PERIOD).build())
        }
    }
    internal data class Candidate(val version: List<Int>, val run: Int, val attempt: Int, val apk: Long, val checksum: Long)
    internal fun version(name: String): List<Int>? {
        val m = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)-poc-preview$").matchEntire(name) ?: return null
        return m.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    }
    private fun compare(a: List<Int>, b: List<Int>): Int {
        for (i in a.indices) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return 0
    }
    internal fun candidate(releases: JSONArray, installed: String): Candidate? {
        val current = version(installed) ?: return null
        val pattern = Regex("^preview-(\\d+\\.\\d+\\.\\d+-poc-preview)-(\\d+)-(\\d+)$")
        var best: Candidate? = null
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft") || !release.optBoolean("prerelease")) continue
            val tag = pattern.matchEntire(release.optString("tag_name")) ?: continue
            val v = version(tag.groupValues[1]) ?: continue
            if (compare(v, current) <= 0) continue
            val assets = release.optJSONArray("assets") ?: continue
            fun asset(name: String): Long? {
                val matches = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                    .filter { it.optString("name") == name && it.optString("state") == "uploaded" }
                return matches.singleOrNull()?.optLong("id")?.takeIf { it > 0 }
            }
            val item = Candidate(v, tag.groupValues[2].toIntOrNull() ?: continue,
                tag.groupValues[3].toIntOrNull() ?: continue, asset(APK) ?: continue, asset("$APK.sha256") ?: continue)
            val old = best
            if (old == null || compare(item.version, old.version) > 0 ||
                (item.version == old.version && (item.run > old.run || item.run == old.run && item.attempt > old.attempt))) best = item
        }
        return best
    }
    private fun assertEnabled(c: Context, epoch: Long) = synchronized(lock) {
        kotlin.check(generation == epoch && enabled(c))
    }
    /** The token is sent only to api.github.com, never to an asset CDN or a redirect. */
    private fun <T> request(c: Context, epoch: Long, url: String, secret: String, accept: String, read: (InputStream) -> T): T {
        var next = URL(url)
        repeat(4) {
            assertEnabled(c, epoch)
            kotlin.check(next.protocol == "https" && next.userInfo == null && (next.port == -1 || next.port == 443))
            kotlin.check(next.host == "api.github.com" || next.host in redirects)
            val connection = next.openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("User-Agent", "Salah-Timetable-Preview")
            if (next.host == "api.github.com") {
                connection.setRequestProperty("Authorization", "Bearer $secret")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            try {
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use(read)
                    301, 302, 303, 307, 308 -> {
                        val redirected = URL(next, connection.getHeaderField("Location") ?: error("Missing redirect"))
                        // Reject redirects back to API or to unlisted destinations, including from the CDN.
                        kotlin.check(redirected.host in redirects)
                        next = redirected
                    }
                    401, 403, 404 -> error("Access denied")
                    else -> error("Update service unavailable")
                }
            } finally { connection.disconnect() }
        }
        error("Too many redirects")
    }
    private fun copy(input: InputStream, maximum: Long, write: (ByteArray, Int) -> Unit, active: () -> Unit = {}) {
        val buffer = ByteArray(32768)
        var total = 0L
        while (true) {
            active()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            kotlin.check(total <= maximum)
            write(buffer, n)
        }
    }
    private fun read(input: InputStream, max: Long): String {
        val output = java.io.ByteArrayOutputStream()
        copy(input, max, { b, n -> output.write(b, 0, n) })
        return output.toString("UTF-8")
    }
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun sha(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { copy(it, MAX_APK, { b, n -> md.update(b, 0, n) }) }
        return hex(md.digest())
    }
    @Suppress("DEPRECATION")
    private fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    @Suppress("DEPRECATION")
    private fun signatures(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures?.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }?.toSet() ?: emptySet()
    }
    @Suppress("DEPRECATION")
    private fun installed(c: Context) = c.packageManager.getPackageInfo(c.packageName,
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
    @Suppress("DEPRECATION")
    private fun verify(c: Context, file: File, checksum: String): PackageInfo {
        kotlin.check(checksum.matches(Regex("[0-9a-f]{64}")) && sha(file) == checksum)
        val current = installed(c)
        val archive = c.packageManager.getPackageArchiveInfo(file.absolutePath,
            if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES) ?: error("Invalid APK")
        kotlin.check(archive.packageName == c.packageName && c.packageName == "io.github.anaschillin.salah.offline.preview")
        kotlin.check(signatures(current) == setOf(PIN) && signatures(archive) == setOf(PIN))
        kotlin.check(code(archive) > code(current))
        kotlin.check(version(archive.versionName ?: "") != null)
        return archive
    }
    internal fun check(c: Context, force: Boolean = false, observeActive: Boolean = false, done: () -> Unit = {}) {
        val app = c.applicationContext
        val epoch: Long
        synchronized(lock) {
            val p = prefs(app)
            val elapsed = System.currentTimeMillis() - p.getLong("last", 0L)
            if (!enabled(app)) { done(); return }
            if (flight.checking) {
                // Foreground and manual UI can join the same download without
                // forcing another request; scheduled jobs still skip it.
                if (force || observeActive) flight.join(done) else done()
                return
            }
            if (!force && elapsed in 0 until PERIOD) { done(); return }
            epoch = generation
            p.edit().putLong("last", System.currentTimeMillis()).putString("status", "Checking for updates…").apply()
            flight.start(done)
        }
        worker.execute {
            val temporary = File(app.filesDir, "updates/download.part.apk")
            try {
                val secret = token(app)
                val current = installed(app)
                val releases = request(app, epoch, "$API/releases?per_page=100", secret, "application/vnd.github+json") {
                    JSONArray(read(it, 8L * 1024 * 1024))
                }
                val next = candidate(releases, current.versionName ?: "")
                if (next == null) {
                    synchronized(lock) {
                        assertEnabled(app, epoch)
                        ready(app).delete()
                        prefs(app).edit().remove("digest").remove("readyVersion").putString("status", "Up to date").apply()
                    }
                } else {
                    val hashText = request(app, epoch, "$API/releases/assets/${next.checksum}", secret, "application/octet-stream") { read(it, 1024) }
                    val match = Regex("^([0-9a-fA-F]{64})  salah-timetable-android-preview\\.apk$").matchEntire(hashText.trim()) ?: error("Invalid checksum")
                    val digest = match.groupValues[1].lowercase()
                    if (!ready(app).isFile || prefs(app).getString("digest", "") != digest) {
                        kotlin.check(temporary.parentFile?.mkdirs() == true || temporary.parentFile?.isDirectory == true)
                        request(app, epoch, "$API/releases/assets/${next.apk}", secret, "application/octet-stream") { input ->
                            temporary.outputStream().use { out -> copy(input, MAX_APK, { b, n -> out.write(b, 0, n) }) { assertEnabled(app, epoch) } }
                        }
                        val downloaded = verify(app, temporary, digest)
                        kotlin.check(version(downloaded.versionName ?: "") == next.version)
                        synchronized(lock) {
                            assertEnabled(app, epoch)
                            val destination = ready(app)
                            destination.parentFile?.mkdirs()
                            destination.delete()
                            kotlin.check(temporary.renameTo(destination))
                            prefs(app).edit().putString("digest", digest).putString("readyVersion", downloaded.versionName)
                                .putString("status", READY).apply()
                        }
                    } else {
                        val downloaded = verify(app, ready(app), digest)
                        kotlin.check(version(downloaded.versionName ?: "") == next.version)
                        synchronized(lock) {
                            assertEnabled(app, epoch)
                            prefs(app).edit().putString("readyVersion", downloaded.versionName)
                                .putString("status", READY).apply()
                        }
                    }
                }
            } catch (_: Exception) {
                synchronized(lock) {
                    if (generation == epoch && enabled(app)) prefs(app).edit()
                        .putString("status", "Update check failed. Check connection or token access; retry manually.").apply()
                }
            } finally {
                runCatching { temporary.delete() }
                val callbacks = synchronized(lock) { flight.finish() }
                callbacks.forEach { callback -> runCatching { callback() } }
            }
        }
    }
    /** Auto-offer once per verified version; manual entry can always reopen it. */
    internal fun maybeOffer(a: Activity): AlertDialog? {
        if (!resumed(a) || manualActivity.get() === a || activeDialog.get()?.isShowing == true) return null
        val offer = readyOffer(a) ?: return null
        if (prefs(a).getString("offeredVersion", null) == offer.available) return null
        return showOffer(a, offer)
    }

    fun onStart(a: Activity) {
        if (manualActivity.get() === a) manualActivity.clear()
        if (!enabled(a)) return
        schedule(a)
        val ref = WeakReference(a)
        check(a, observeActive = true) {
            Handler(Looper.getMainLooper()).post { ref.get()?.let { runCatching { maybeOffer(it) } } }
        }
    }

    fun onResume(a: Activity) {
        // The lifecycle reaches RESUMED after Activity.onResume returns.
        Handler(Looper.getMainLooper()).post {
            if (!resumed(a)) return@post
            val pending = installPermission
            if (pending != null && pending.activity.get() === a) {
                installPermission = null
                when {
                    !a.packageManager.canRequestPackageInstalls() ->
                        Toast.makeText(a, R.string.preview_update_permission_denied, Toast.LENGTH_LONG).show()
                    synchronized(lock) { generation == pending.epoch } -> install(a, pending.offer)
                    else -> Toast.makeText(a, R.string.preview_update_changed, Toast.LENGTH_LONG).show()
                }
            } else {
                if (pending != null && pending.activity.get()?.isDestroyed != false) installPermission = null
                runCatching { maybeOffer(a) }
            }
        }
    }

    private fun showOffer(a: Activity, offer: UpdateOffer): AlertDialog {
        return showInstallOffer(a, offer, { install(a, offer) }, { showMenu(a) }).also {
            // Persist only after the dialog is actually shown, not when a worker
            // finishes in the background. Later/Back leaves the APK available.
            prefs(a).edit().putString("offeredVersion", offer.available).apply()
        }
    }

    /** Single Material dialog shared by automatic and manual update results. */
    internal fun showInstallOffer(a: Activity, offer: UpdateOffer,
        onInstall: () -> Unit, onOptions: () -> Unit): AlertDialog {
        val message = a.getString(R.string.preview_update_available_message, offer.installed, offer.available) +
            if (a.packageManager.canRequestPackageInstalls()) "" else
                "\n\n" + a.getString(R.string.preview_update_permission_needed)
        return track(a, MaterialAlertDialogBuilder(a)
            .setTitle(R.string.preview_update_available_title)
            .setMessage(message)
            .setPositiveButton(R.string.preview_update_install) { _, _ -> onInstall() }
            .setNegativeButton(R.string.preview_update_later, null)
            .setNeutralButton(R.string.preview_update_options) { _, _ -> onOptions() }
            .create())
    }

    private fun install(a: Activity, offer: UpdateOffer) {
        if (!resumed(a) || readyOffer(a) != offer) {
            Toast.makeText(a, R.string.preview_update_changed, Toast.LENGTH_LONG).show()
            return
        }
        if (!a.packageManager.canRequestPackageInstalls()) {
            // The user has already tapped Install. If Android grants the setting,
            // resume the same offer once, without a second app confirmation.
            installPermission = PendingPermission(WeakReference(a), offer, synchronized(lock) { generation })
            runCatching { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))) }
                .onFailure {
                    installPermission = null
                    Toast.makeText(a, R.string.preview_update_permission_denied, Toast.LENGTH_LONG).show()
                }
            return
        }
        val app = a.applicationContext
        val epoch = synchronized(lock) { generation }
        val activityRef = WeakReference(a)
        worker.execute {
            val result = runCatching {
                synchronized(lock) {
                    assertEnabled(app, epoch)
                    kotlin.check(readyOffer(app) == offer)
                    val archive = verify(app, ready(app), offer.digest)
                    kotlin.check(archive.versionName == offer.available)
                    FileProvider.getUriForFile(app, "${app.packageName}.updates", ready(app))
                }
            }
            Handler(Looper.getMainLooper()).post {
                val activity = activityRef.get() ?: return@post
                if (!resumed(activity) || !activity.packageManager.canRequestPackageInstalls()) return@post
                result.onSuccess { uri ->
                    // Revocation, another check or a changed package invalidates
                    // the specific update the user consented to.
                    val valid = synchronized(lock) { generation == epoch && readyOffer(app) == offer }
                    if (!valid) {
                        Toast.makeText(activity, R.string.preview_update_changed, Toast.LENGTH_LONG).show()
                        return@onSuccess
                    }
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                        .onFailure { Toast.makeText(activity, "Unable to open Android installer.", Toast.LENGTH_LONG).show() }
                }.onFailure { Toast.makeText(activity, "Update could not be verified. Check again.", Toast.LENGTH_LONG).show() }
            }
        }
    }
    private fun configure(a: Activity) {
        val input = EditText(a).apply {
            hint = "github_pat_…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine()
        }
        track(a, MaterialAlertDialogBuilder(a).setTitle("Enable automatic Preview updates")
            .setMessage("Create a fine-grained GitHub token limited to this repository with Contents: Read-only. Enter it only here, not in chat. Checks/downloads use GitHub; no mosque data leaves the device. The Preview signing key is public: trust only this repository. Installation always requires Android confirmation.")
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Enable") { _, _ ->
                val value = input.text.toString().trim()
                input.text.clear()
                runCatching { save(a, value); schedule(a) }.onSuccess {
                    Toast.makeText(a, "Automatic checks enabled.", Toast.LENGTH_SHORT).show()
                    startManualCheck(a)
                }.onFailure { Toast.makeText(a, "Could not save token securely. Verify the token format.", Toast.LENGTH_LONG).show() }
            }.create())
    }
    private fun startManualCheck(a: Activity) {
        manualActivity = WeakReference(a)
        showCheckProgress(a, { done -> check(a, force = true, done = done) })
    }

    /** Main-thread dialog. Closing it hides only the UI, not the opt-in download.
     * The worker retains weak UI references and will not reopen a dismissed screen. */
    internal fun showCheckProgress(a: Activity, start: (() -> Unit) -> Unit,
        onComplete: (Activity) -> Unit = { show(it) }): AlertDialog {
        val builder = MaterialAlertDialogBuilder(a)
            .setTitle(R.string.preview_update_check_title)
            .setView(R.layout.preview_update_progress)
            .setNegativeButton(R.string.preview_update_close, null)
        // Revocation must remain available even while a long download is in progress.
        if (enabled(a)) builder.setNeutralButton(R.string.preview_update_disable) { _, _ ->
            disable(a)
            showMenu(a)
        }
        manualActivity = WeakReference(a)
        val dialog = track(a, builder.create())

        val activityRef = WeakReference(a)
        val dialogRef = WeakReference(dialog)
        val handler = Handler(Looper.getMainLooper())
        val finished: () -> Unit = {
            handler.post {
                val activity = activityRef.get()
                val progress = dialogRef.get()
                if (activity != null && progress?.isShowing == true) {
                    progress.dismiss()
                    if (resumed(activity)) onComplete(activity)
                }
            }
        }
        runCatching { start(finished) }.onFailure {
            dialog.dismiss()
            Toast.makeText(a, R.string.preview_update_start_failed, Toast.LENGTH_LONG).show()
        }
        return dialog
    }

    fun show(a: Activity): Boolean {
        manualActivity = WeakReference(a)
        if (activeDialog.get()?.isShowing == true) return true
        val active = enabled(a)
        if (active && synchronized(lock) { flight.checking }) {
            // Reopen the same operation. If it finished between this snapshot
            // and registration, restore the current status immediately.
            showCheckProgress(a, { done ->
                if (!synchronized(lock) { flight.join(done) }) done()
            })
            return true
        }
        val offer = readyOffer(a)
        if (offer != null) showOffer(a, offer) else showMenu(a)
        return true
    }

    private fun showMenu(a: Activity): AlertDialog {
        manualActivity = WeakReference(a)
        val p = prefs(a)
        val current = installed(a)
        val active = enabled(a)
        val offer = readyOffer(a)
        val status = p.getString("status", "Enabled").orEmpty().let {
            // A process can die during a check. Never present an old checking
            // string as live progress when there is no worker in this process.
            when {
                it == "Checking for updates…" -> "Previous check interrupted. Check again."
                it == READY && offer == null && p.getString("readyVersion", null) == current.versionName ->
                    "Downloaded version is already installed"
                it == READY && offer == null -> "Downloaded update is no longer available. Check again."
                else -> it
            }
        }
        val options = mutableListOf<Pair<String, () -> Unit>>()
        if (active) {
            options.add("Check now" to { startManualCheck(a) })
            offer?.let { available -> options.add("Install downloaded update" to { showOffer(a, available) }) }
            options.add("Disable automatic updates and remove token" to { disable(a); showMenu(a) })
        } else options.add("Enable automatic checks and downloads" to { configure(a) })
        options.add("Open GitHub releases in browser" to {
            runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/anaschillin/salah-timetable-android/releases"))) }
        })
        return track(a, MaterialAlertDialogBuilder(a).setTitle("App updates — ${current.versionName}\n" + if (active) status else "Automatic updates off")
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .setNegativeButton("Close", null)
            .create())
    }
}

/** Best-effort daily background work. Re-scheduled on app start after a reboot. */
class PreviewUpdateJob : JobService() {
    @Volatile private var running: JobParameters? = null
    override fun onStartJob(params: JobParameters): Boolean {
        running = params
        PreviewUpdater.check(this) { android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (running === params) { running = null; jobFinished(params, false) }
        } }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { running = null; return false }
}
