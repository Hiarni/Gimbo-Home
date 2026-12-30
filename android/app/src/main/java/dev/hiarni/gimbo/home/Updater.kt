package dev.hiarni.gimbo.home

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.security.DigestInputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.net.HttpURLConnection
import java.net.URL

/** [signed]: Die Prüfsumme [sha256] trägt eine gültige Gimbo-Signatur. */
data class UpdateInfo(val version: String, val url: String, val size: Long, val notes: List<String>, val sha256: String? = null, val signed: Boolean = false)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Installing(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String, val info: UpdateInfo?) : UpdateState
}

object Updater {
    private const val API = "https://api.github.com/repos/Hiarni/Gimbo-Home/releases/latest"
    private const val EVERY = 3 * 60 * 60 * 1000L
    private const val RETRY = 10 * 60 * 1000L
    private const val ACTION = "dev.hiarni.gimbo.home.UPDATE"

    /** Öffentlicher Release-Schlüssel (ECDSA P-256). Nie austauschen: sonst nimmt die App kein Update mehr an. */
    const val KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEY17IkfehibhVpfmGC4h0kt1b6QXaCzVynZzdr0Ibz7iSvvnkT+8VSGMuR5zUBccxXTsyIMCxtP+lw90BXVDVWg=="

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    fun infoOf(s: UpdateState): UpdateInfo? = when (s) {
        is UpdateState.Available -> s.info
        is UpdateState.Downloading -> s.info
        is UpdateState.Installing -> s.info
        is UpdateState.Failed -> s.info
        else -> null
    }

    /** Bereitstehendes Update, auch nach einem gescheiterten oder abgebrochenen Versuch. */
    val ready: UpdateInfo? get() = when (val s = state) { is UpdateState.Available -> s.info; is UpdateState.Failed -> s.info; else -> null }

    /** Ist gerade ein Fenster von Gimbo Home vorn? Aus dem Hintergrund lässt Android den Bestätigungsdialog stillschweigend weg. */
    private val prompt = Prompt<Intent>()

    /** Fenster kommt nach vorn (Hauptthread): die Rückfrage nachholen, die unterwegs ankam. */
    fun resumed(activity: android.app.Activity) {
        val confirm = prompt.resumed() ?: return
        if (runCatching { activity.startActivity(confirm) }.isFailure) state = UpdateState.Failed(t("Bestätigung ließ sich nicht öffnen", "Couldn't open the confirmation"), infoOf(state))
    }
    fun paused() = prompt.paused()
    /** Es beginnt ein neuer Versuch (Hauptthread): die Rückfrage des alten wäre gleich wirkungslos. */
    fun forgetPrompt() = prompt.forget()

    /** Laufende Installations-Sitzung: verworfene ältere melden ihren Abbruch oft erst, wenn die neue schon läuft. -1 = nach einem Neustart unbekannt. */
    @Volatile private var session = -1
    internal fun concerns(id: Int, current: Int) = current == -1 || id == current

    private val busy get() = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing

    /** Beim Öffnen der App: höchstens alle 3 Stunden bei GitHub fragen (blockiert, im Thread aufrufen). */
    fun checkIfDue(ctx: Context) {
        val p = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)
        val age = System.currentTimeMillis() - p.getLong("updateChecked", 0)
        val every = if (p.getBoolean("updateFailed", false)) RETRY else EVERY
        if (age in 0 until every && state != UpdateState.Idle) return // nach einem Neustart der App einmal fragen, sonst alle 3 Stunden
        check(ctx)
    }

    private val checking = java.util.concurrent.atomic.AtomicBoolean(false)
    // Doppeltipp oder Benachrichtigung und Knopf zugleich: nur eine Installation lädt in dieselbe Datei
    private val installing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Reste früherer Updates wegräumen (abgebrochener Download, App mitten im Laden beendet). Beim Start, im Hintergrund. */
    fun cleanup(ctx: Context) {
        if (state is UpdateState.Downloading || state is UpdateState.Installing) return
        File(ctx.cacheDir, "update").deleteRecursively()
    }

    /** Blockiert; im Thread aufrufen. Läuft nie doppelt, auch bei schnell wiederholtem Öffnen. */
    fun check(ctx: Context) {
        if (busy || !checking.compareAndSet(false, true)) return
        try { checkNow(ctx) } finally { checking.set(false) }
    }

    private fun checkNow(ctx: Context) {
        val before = infoOf(state)
        state = UpdateState.Checking
        val info = runCatching { latest() }
        // Fehlgeschlagen (etwa gleich nach dem Aufwachen, noch ohne Netz): in 10 Minuten wieder, nicht erst in 3 Stunden
        ctx.getSharedPreferences("home", Context.MODE_PRIVATE).edit()
            .putLong("updateChecked", System.currentTimeMillis()).putBoolean("updateFailed", info.isFailure).apply()
        state = when {
            info.isFailure -> before?.let { UpdateState.Available(it) } ?: UpdateState.Failed(
                // GitHub begrenzt Anfragen je IP (oft geteilt im Mobilfunk): das ist keine fehlende Verbindung
                if (info.exceptionOrNull()?.message.let { it == "HTTP 403" || it == "HTTP 429" }) t("GitHub-Limit erreicht, später erneut versuchen", "GitHub limit reached, try again later")
                else t("Keine Verbindung zu GitHub", "Can't reach GitHub"), null)
            info.getOrNull()?.let { newer(BuildConfig.VERSION_NAME, it.version) } == true -> UpdateState.Available(info.getOrNull()!!)
            else -> UpdateState.UpToDate
        }
    }

    /** Laden, prüfen, an Androids Installer geben (blockiert; im Thread aufrufen). */
    fun install(ctx: Context) {
        if (!installing.compareAndSet(false, true)) return
        try {
            // Die gemerkte Release-Angabe kann veraltet sein (der Launcher läuft tagelang, das alte Release samt Datei ist inzwischen
            // gelöscht): erst neu fragen. Ohne Netz bleibt die bisherige Angabe; läuft schon eine Prüfung, deren Ergebnis abwarten
            // (bei schlechtem Netz bis zu 30 s und mehr) und nicht gleich noch einmal fragen
            check(ctx)
            awaitEnd(90_000) { checking.get() }
            installNow(ctx)
        } finally { installing.set(false) }
    }

    /** Wartet, bis [running] endet, höchstens [limit] ms. */
    internal fun awaitEnd(limit: Long, step: Long = 150, running: () -> Boolean): Boolean {
        val end = System.nanoTime() + limit * 1_000_000
        while (running()) { if (System.nanoTime() >= end) return false; Thread.sleep(step) }
        return true
    }

    private fun installNow(ctx: Context) {
        // Das Installieren beendet den Prozess: gesammelte App-Starts vorher speichern
        Usage.flush()
        val info = infoOf(state) ?: return
        if (state is UpdateState.Downloading || state is UpdateState.Installing) return
        if (!info.signed) {
            state = UpdateState.Failed(t("Keine gültige Gimbo-Signatur: wird nicht installiert", "No valid Gimbo signature: won't be installed"), info)
            return
        }
        val app = ctx.applicationContext
        val file = File(File(app.cacheDir, "update").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "Gimbo-Home.apk")
        state = UpdateState.Downloading(info, 0f)
        val ok = runCatching { download(info, file) }.isSuccess
        if (!ok) {
            file.delete()
            state = UpdateState.Failed(reason(free(app), info.size, t("Download fehlgeschlagen", "Download failed")), info)
            return
        }
        // Nur ein neueres Gimbo Home; die Signatur prüft Android beim Installieren selbst (fremd signiert = abgelehnt)
        val pm = app.packageManager
        val archive = pm.getPackageArchiveInfo(file.path, 0)
        val installed = pm.getPackageInfo(app.packageName, 0)
        if (archive == null || archive.packageName != app.packageName ||
            PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)
        ) {
            file.delete()
            state = UpdateState.Failed(t("Die Datei ist kein gültiges Update", "The file isn't a valid update"), info)
            return
        }
        state = UpdateState.Installing(info)
        val done = runCatching { commit(app, file, info.version) }
        // Android hat die Datei in die Installations-Sitzung kopiert: die APK im Cache wird nicht mehr gebraucht
        file.delete()
        if (done.isFailure) state = UpdateState.Failed(reason(free(app), info.size, t("Installation fehlgeschlagen", "Installation failed")), info)
    }

    /** Gebraucht wird die Datei zweimal: im Cache und in der Installations-Sitzung. */
    internal fun reason(free: Long, size: Long, other: String) = if (free < size * 2) failure(PackageInstaller.STATUS_FAILURE_STORAGE) else other

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "Gimbo-Home")
    }

    private fun latest(): UpdateInfo? {
        val c = open(API).apply { setRequestProperty("Accept", "application/vnd.github+json") }
        try {
            kotlin.check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
            val assets = root.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            val url = apk.getString("browser_download_url")
            kotlin.check(url.startsWith("https://")) { "url" }
            val tag = root.getString("tag_name")
            val body = root.optString("body")
            val name = apk.getString("name")
            val sha = apk.optString("digest").removePrefix("sha256:").lowercase().takeIf { it.length == 64 }
            return UpdateInfo(tag.removePrefix("v"), url, apk.optLong("size"), notes(body), sha, trusted(tag, name, sha, body))
        } finally {
            c.disconnect()
        }
    }

    /** Hauptpunkte aus dem versteckten Block der Release-Notizen: „- Deutsch · English“. */
    fun notes(body: String): List<String> = body.lines().map { it.trim() }.filter { it.startsWith("- ") && " · " in it }.map {
        val text = it.removePrefix("- ")
        val cut = text.lastIndexOf(" · ")
        t(text.substring(0, cut), text.substring(cut + 3))
    }

    /** Nur ein Paket genau dieser Version mit gültiger Signatur über seine Prüfsumme: eine alte Signatur trägt kein anderes Paket. */
    fun trusted(tag: String, name: String, sha: String?, body: String?, key: String = KEY) =
        sha != null && tag.isNotEmpty() && name.contains("-$tag", ignoreCase = true) && isSigned(body, name, sha, key)

    /**
     * Versteckter Block am Ende der Release-Notizen, je Paket „<Name> <Signatur base64>“, signiert über „<Name>\n<sha256 klein>“.
     * Die Signatur kommt aus .NET als r||s (64 Bytes), Java erwartet DER.
     */
    fun isSigned(notes: String?, name: String, sha: String, key: String = KEY): Boolean {
        val m = Regex("^${Regex.escape(name)} ([A-Za-z0-9+/]+={0,2})\\s*$", RegexOption.MULTILINE).find(notes ?: return false) ?: return false
        return runCatching {
            val raw = Base64.getDecoder().decode(m.groupValues[1])
            if (raw.size != 64) return false
            fun int(b: ByteArray): ByteArray {
                var i = 0
                while (i < b.size - 1 && b[i] == 0.toByte()) i++
                val v = b.copyOfRange(i, b.size)
                return if (v[0] < 0) byteArrayOf(0) + v else v
            }
            val r = int(raw.copyOfRange(0, 32))
            val s = int(raw.copyOfRange(32, 64))
            val seq = byteArrayOf(2, r.size.toByte()) + r + byteArrayOf(2, s.size.toByte()) + s
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(key))))
                update("$name\n${sha.lowercase()}".toByteArray())
                verify(byteArrayOf(0x30, seq.size.toByte()) + seq)
            }
        }.getOrDefault(false)
    }

    /** „0.4.0“ < „0.10.0“: Teile als Zahlen vergleichen. */
    fun newer(current: String, latest: String): Boolean {
        val a = current.split('.').map { it.toIntOrNull() ?: 0 }
        val b = latest.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = b.getOrElse(i) { 0 } - a.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Was an der geladenen Datei nicht stimmt (null = heil). Die signierte Prüfsumme muss zu ihr passen, sonst nützt die Signatur nichts. */
    internal fun damage(file: File, size: Long, sha256: String?): String? {
        if (size > 0 && file.length() != size) return "size"
        val md = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), md).use { val buf = ByteArray(64 * 1024); while (it.read(buf) >= 0) continue }
        return if (md.digest().joinToString("") { "%02x".format(it) } == sha256) null else "sha256"
    }

    private fun download(info: UpdateInfo, file: File) {
        val c = open(info.url)
        try {
            kotlin.check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val total = if (info.size > 0) info.size else c.contentLength.toLong()
            var done = 0L
            var shown = -1
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != shown) {
                            shown = pct
                            state = UpdateState.Downloading(info, pct / 100f)
                        }
                    }
                }
            }
            damage(file, info.size, info.sha256)?.let { error(it) }
        } catch (e: Exception) {
            file.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }

    private fun commit(ctx: Context, file: File, version: String) {
        // Noch vom letzten Update gesetzt: ein Fehler vor dem Profil (Speicher voll) darf es nicht für immer abschalten
        prefs(ctx).edit().remove(WITH_PROFILE).apply()
        session = NONE
        android.os.Handler(android.os.Looper.getMainLooper()).post { prompt.forget() }
        val installer = ctx.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            // Ab Android 12 darf sich eine App ohne erneute Rückfrage selbst aktualisieren (manche Hersteller fragen trotzdem)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        session = id
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                // Mit dem Startprofil übersetzt Android den Code gleich beim Installieren. Sonst liefe der Launcher nach jedem Update langsamer
                // und mit mehr Rechenzeit, bis das Handy irgendwann nachts am Ladegerät nachholt
                val dm = if (Build.VERSION.SDK_INT >= 31 && withProfile(version, prefs(ctx).getString(FAILED_WITH, null), prefs(ctx).getBoolean(REJECTED, false))) profileOf(file) else null
                prefs(ctx).edit().putString(WITH_PROFILE, version.takeIf { dm != null }).apply()
                if (dm != null) session.openWrite("base.dm", 0, dm.size.toLong()).use { out -> out.write(dm); session.fsync(out) }
                // Mutable, damit das System Status und Bestätigungs-Abfrage eintragen kann
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setAction(ACTION), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            noteFailure(ctx, PackageInstaller.STATUS_FAILURE)
            throw e
        }
    }

    private const val PROFILE = "assets/startprofil.dm"
    private const val WITH_PROFILE = "updateProfileOf"
    private const val FAILED_WITH = "updateProfileFailed"
    private const val REJECTED = "updateProfileRejected"
    private const val NONE = -2
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)

    /** Das Startprofil aus der geladenen (schon geprüften) APK; ältere Versionen haben keins. */
    internal fun profileOf(apk: File): ByteArray? = runCatching {
        java.util.zip.ZipFile(apk).use { z -> z.getEntry(PROFILE)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Ohne Profil nur die Version, die damit scheiterte, außer das Gerät lehnte es ausdrücklich als ungültig ab. */
    internal fun withProfile(version: String, failed: String?, rejected: Boolean) = !rejected && version != failed

    /** Lehnt ein Gerät das Paket mit Profil als ungültig ab, geht es beim nächsten Versuch ohne: das Update darf daran nie scheitern. */
    private fun noteFailure(ctx: Context, status: Int) {
        if (status != PackageInstaller.STATUS_FAILURE_INVALID && status != PackageInstaller.STATUS_FAILURE) return
        val version = prefs(ctx).getString(WITH_PROFILE, null) ?: return
        prefs(ctx).edit().putString(FAILED_WITH, version).apply { if (status == PackageInstaller.STATUS_FAILURE_INVALID) putBoolean(REJECTED, true) }.apply()
    }

    /** Grund einer abgelehnten Installation in Worten: nicht jeder Fehler ist ein Abbruch durch den Nutzer. */
    internal fun failure(status: Int): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> t("Installation abgebrochen", "Installation cancelled")
        PackageInstaller.STATUS_FAILURE_STORAGE -> t("Zu wenig Speicher für das Update", "Not enough storage for the update")
        // Etwa eine selbst gebaute App mit anderem Schlüssel: Android ersetzt sie nicht
        PackageInstaller.STATUS_FAILURE_CONFLICT -> t("Passt nicht zur installierten App (andere Signatur): bitte von GitHub neu installieren",
            "Doesn't match the installed app (different signature): please reinstall from GitHub")
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> t("Das Update passt nicht zu diesem Gerät", "The update isn't compatible with this device")
        PackageInstaller.STATUS_FAILURE_BLOCKED -> t("Vom System blockiert", "Blocked by the system")
        else -> t("Installation fehlgeschlagen", "Installation failed")
    }

    /** Rückmeldung des Installers: Bestätigung öffnen oder Fehler zeigen. Erfolg beendet die App ohnehin (neue Version startet). */
    class UpdateReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (!concerns(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), session)) return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val info = infoOf(state)
                    val confirm = runCatching { intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) }.getOrNull()
                    if (confirm != null && info != null && prompt.hold(confirm)) {
                        state = UpdateState.Available(info)
                        return
                    }
                    val shown = confirm != null && runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                    // Verlässt man den Dialog mit Home, meldet Android nichts mehr: wieder den Knopf zeigen statt endlos „Wird installiert“
                    state = if (shown && info != null) UpdateState.Available(info)
                        else UpdateState.Failed(t("Bestätigung ließ sich nicht öffnen", "Couldn't open the confirmation"), info)
                }
                PackageInstaller.STATUS_SUCCESS -> Unit
                else -> {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    noteFailure(ctx, status)
                    state = UpdateState.Failed(failure(status), infoOf(state))
                }
            }
        }
    }
}

/** Geschrieben wird in den Zwischenspeicher: es zählt, was jetzt frei ist, nicht was Android erst räumen könnte. */
@android.annotation.SuppressLint("UsableSpace")
private fun free(ctx: Context) = ctx.cacheDir.usableSpace

/** Rückfrage des Installers, die ankam, während kein Fenster vorn war: genau einmal bei der Rückkehr (nur im Hauptthread). */
internal class Prompt<T : Any> {
    private var front = false
    private var waiting: T? = null
    /** true: aufgehoben; false: ein Fenster ist vorn, gleich zeigen. */
    fun hold(p: T): Boolean { if (!front) waiting = p; return !front }
    fun resumed(): T? { front = true; return waiting.also { waiting = null } }
    fun paused() { front = false }
    fun forget() { waiting = null }
}
