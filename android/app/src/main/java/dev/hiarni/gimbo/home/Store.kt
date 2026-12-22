package dev.hiarni.gimbo.home

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Zustand nur auf dem Hauptthread ändern; geschrieben wird gebündelt und atomar im Hintergrund. */
object Store {
    const val FORMAT = 1
    private const val KEEP = 7
    private const val KEEP_SNAPSHOTS = 3
    private const val MAX_SNAPSHOTS = 10
    /** Sicherungen mit eigenen Symbol-Bildern werden größer (je Bild etwa 30–60 KB). */
    const val MAX_FILE = 8 * 1024 * 1024
    /** Rohbytes aller Bilder; als Base64 (×4/3) samt Rest bleibt die Datei sicher unter [MAX_FILE]. */
    private const val MAX_IMAGES = 4 * 1024 * 1024

    val settings = mutableStateOf(Settings())
    val items = mutableStateOf<List<Item>>(emptyList())
    /** Letzter Fehler beim Sichern in den eigenen Ordner, sonst null. */
    val folderError = mutableStateOf<String?>(null)
    /** Sicherung samt Zahl der eigenen Symbol-Bilder, die sie weglassen musste (zu groß oder über die Grenze); je Aufruf, nicht geteilt. */
    class Backup(val bytes: ByteArray, val imagesLeft: Int)
    /** Dasselbe für die letzte Sicherung im eigenen Ordner, für den Hinweis in den Einstellungen. */
    val folderImagesLeft = androidx.compose.runtime.mutableIntStateOf(0)

    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    private lateinit var dir: File
    private val io by lazy { Handler(HandlerThread("gimbo-store").apply { start() }.looper) }
    /** Eigener Faden für den Sicherungsordner: ein hängender Anbieter (Netz, Cloud) hält das lokale Speichern nicht auf. */
    private val folderIo by lazy { Handler(HandlerThread("gimbo-folder").apply { start() }.looper) }
    private val write = Runnable { writeNow() }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        dir = app.filesDir
        settings.value = Settings.fromJson(read(File(dir, "settings.json"))?.let { runCatching { JSONObject(it) }.getOrNull() })
        val loaded = read(File(dir, "layout.json"))?.let { runCatching { Layout.fromJson(JSONObject(it).getJSONArray("items")) }.getOrNull() } ?: emptyList()
        // Wurde nach einer Rasteränderung nur die Einstellung gespeichert, lägen Einträge sonst außerhalb
        val s = settings.value
        items.value = Layout.fit(loaded, s.grid, s.dockCapacity)
        // Erster Start mit dieser Regel: ein schon eingerichteter Ordner enthält die eigene Sicherung (die frühere Version schrieb dorthin)
        val p = prefs()
        if (!p.contains("folderOwned")) p.edit().putString("folderOwned", s.backupFolder).apply()
    }

    fun update(f: (Settings) -> Settings) {
        val old = settings.value
        val new = f(old)
        if (new == old) return
        settings.value = new
        if (new.dockSlots != old.dockSlots || new.dockRows != old.dockRows || new.dockPages != old.dockPages)
            items.value = Layout.reflowDock(items.value, old.dockSlots, new.dockSlots, new.dockRows, old.dockRows, new.dockPages)
        if (new.unit != old.unit) items.value = Layout.rescale(items.value, old.unit, new.unit)
        if (new.cols != old.cols || new.rows != old.rows || new.unit != old.unit || new.dockCapacity != old.dockCapacity || new.dockSlots != old.dockSlots) {
            items.value = Layout.fit(items.value, new.grid, new.dockCapacity)
        }
        // Die Dateinamen enthalten Stil, Form und Farbe: nur den Speicher leeren, die Dateien gelten beim Zurückwechseln wieder
        if (new.iconPack != old.iconPack || new.shape != old.shape || new.monoColor != old.monoColor || new.bwTone != old.bwTone) Icons.refresh()
        if (new.badges != old.badges) Badges.refresh()
        // Anderer oder kein Ordner: der Fehler des alten gilt nicht mehr
        if (new.backupFolder != old.backupFolder) folderError.value = null
        save()
    }

    fun edit(f: (List<Item>) -> List<Item>) {
        val new = f(items.value)
        if (new == items.value) return
        // Mehr als beim Laden gelesen wird: die neuesten gingen beim nächsten Start verloren, also gar nicht erst übernehmen
        if (new.size > Layout.MAX_ITEMS && new.size > items.value.size) {
            Notice.show(app, t("Startbildschirm ist voll (höchstens ${Layout.MAX_ITEMS} Einträge)", "Home screen is full (at most ${Layout.MAX_ITEMS} entries)"))
            return
        }
        items.value = new
        save()
    }

    private fun save() {
        io.removeCallbacks(write)
        io.postDelayed(write, 400)
    }

    /**
     * Sofort schreiben (z. B. wenn die App in den Hintergrund geht); läuft im Hintergrund-Thread. [then] läuft danach, mit
     * [onlyIfSaved] erst, wenn der Stand wirklich gespeichert ist (sonst beim nächsten geglückten Schreiben).
     */
    fun flush(onlyIfSaved: Boolean = false, then: (() -> Unit)? = null) {
        if (!::dir.isInitialized) return
        io.removeCallbacks(write)
        io.post(write)
        then?.let { t -> io.post { if (!onlyIfSaved || saved) t() else afterSave.add(t) } }
    }

    /** Ob das letzte Schreiben geklappt hat, und was darauf wartet (nur im Schreib-Thread benutzt). */
    private var saved = true
    private val afterSave = ArrayList<() -> Unit>()

    /** Wartet, bis der anstehende Stand geschrieben ist (samt Tagessicherung und dem, was sie festhält). */
    suspend fun written() {
        if (!::dir.isInitialized) return
        kotlinx.coroutines.suspendCancellableCoroutine<Unit> { c -> flush { if (c.isActive) c.resumeWith(Result.success(Unit)) } }
    }

    /** Nur in [folderIo] benutzt. */
    private var folderAt = -3_600_000L // Gerätelaufzeit; so geht die erste Sicherung gleich hinaus
    private var folderFor = ""

    /** Zuletzt geschriebener Stand (nur im Schreib-Thread benutzt): Unverändertes nicht erneut schreiben. */
    private var written: Pair<Settings, List<Item>>? = null

    private fun writeNow() {
        // Unveränderliche Objekte aus dem Hauptthread, daher hier sicher lesbar
        val s = settings.value
        val list = items.value
        if (written == s to list) return
        written = s to list
        if (s.autoBackup) dailyBackup()
        val ok = atomic(File(dir, "settings.json"), s.toJson().toString()) and
            atomic(File(dir, "layout.json"), JSONObject().put("items", Layout.toJson(list)).toString())
        // Gescheitert: beim nächsten Anlass (Änderung, flush) erneut versuchen
        if (!ok) written = null
        saved = ok
        if (ok && afterSave.isNotEmpty()) { val waiting = afterSave.toList(); afterSave.clear(); waiting.forEach { runCatching { it() } } }
        if (s.autoBackup && s.backupFolder.isNotEmpty()) { folderIo.removeCallbacks(folderTick); folderIo.post(folderTick) }
    }

    /** Eigener Ordner (oft Cloud) höchstens stündlich; Änderungen dazwischen holt ein Nachzügler nach. Läuft in [folderIo]. */
    private val folderTick = Runnable {
        val s = settings.value
        if (!s.autoBackup || s.backupFolder.isEmpty()) return@Runnable
        val wait = 3_600_000L - (android.os.SystemClock.elapsedRealtime() - folderAt)
        if (s.backupFolder != folderFor || wait <= 0) writeFolder(s, items.value)
        else { folderIo.removeCallbacks(folderLater); folderIo.postDelayed(folderLater, wait) }
    }

    private val folderLater = Runnable {
        val s = settings.value
        if (s.autoBackup && s.backupFolder.isNotEmpty()) writeFolder(s, items.value)
    }

    private fun writeFolder(s: Settings, list: List<Item>) {
        folderIo.removeCallbacks(folderLater)
        folderAt = android.os.SystemClock.elapsedRealtime()
        folderFor = s.backupFolder
        // Erstes Schreiben in diesen Ordner (neu gewählt, Neuinstallation, zweites Gerät): was dort liegt, wird beiseitegelegt, nie überschrieben
        val adopt = prefs().getString("folderOwned", null) != s.backupFolder
        var left = 0
        val err = runCatching { val b = backupBytes(s, list, images = true); left = b.imagesLeft; toFolder(s.backupFolder, b.bytes, adopt) }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
        // Inzwischen anderer oder kein Ordner gewählt: dessen Hinweis nicht mit einem alten Fehler überschreiben
        if (err != null) left = 0
        Handler(android.os.Looper.getMainLooper()).post { if (settings.value.backupFolder == s.backupFolder) { folderError.value = err; folderImagesLeft.intValue = left } }
    }

    /** Schon gemeldet, dass Speichern scheitert (bis es wieder klappt): nicht bei jeder Änderung erneut. */
    @Volatile private var warned = false

    /** Scheitert es (z. B. Speicher voll), bleibt die alte Datei heil; [warn] meldet das einmal, bis es wieder klappt. */
    private fun atomic(f: File, text: String, warn: Boolean = true): Boolean {
        val af = AtomicFile(f)
        try {
            val out = af.startWrite()
            try {
                out.write(text.toByteArray())
                af.finishWrite(out)
                if (warn) warned = false
                return true
            } catch (e: Exception) {
                af.failWrite(out)
                throw e
            }
        } catch (e: Exception) {
            if (!warn || warned) return false
            warned = true
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Apps.toast(app, t("Speichern fehlgeschlagen. Ist der Speicher voll?", "Saving failed. Is the storage full?"))
            }
            return false
        }
    }

    private fun read(f: File): String? = runCatching { if (f.length() > MAX_FILE) null else AtomicFile(f).readFully().decodeToString() }.getOrNull()

    /** [images] = eigene Symbol-Bilder mitnehmen (für den Umzug); tägliche Sicherungen brauchen sie nicht. */
    fun backupJson(s: Settings = settings.value, list: List<Item> = items.value, images: Boolean = false, counts: IntArray? = null): JSONObject = JSONObject().apply {
        put("app", "Gimbo Home")
        // Gleich oben: im Sicherungsordner erkennt eine andere Installation daran, dass die Datei nicht ihre ist (siehe toFolder)
        put("device", device)
        put("format", FORMAT)
        put("version", BuildConfig.VERSION_NAME)
        put("created", System.currentTimeMillis())
        // Der eigene Ordner gilt nur auf diesem Gerät (Android gibt das Recht nicht weiter)
        put("settings", s.toJson().apply { remove("backupFolder"); remove("onboarded") })
        put("items", Layout.toJson(list))
        if (images) {
            val names = (s.icons.values + list.mapNotNull { it.icon }).filter { CustomIcon.valid(it) && it.startsWith("file:") }.map { it.removePrefix("file:") }.toSet()
            val o = JSONObject()
            var total = 0
            var left = 0
            for (n in names.sorted()) {
                val f = File(Icons.customDir, n)
                // Fehlt die Datei (Speicher voll beim Wiederherstellen), zählt sie mit: die Hinweise zur Sicherung sagen es dann
                if (!f.isFile) { left++; continue }
                if (f.length() > 512 * 1024 || total + f.length() > MAX_IMAGES) { left++; continue }
                val b = runCatching { f.readBytes() }.getOrNull() ?: run { left++; null } ?: continue
                total += b.size
                o.put(n, java.util.Base64.getEncoder().encodeToString(b))
            }
            if (o.length() > 0) put("images", o)
            counts?.let { it[0] = left; it[1] = left + o.length() }
        }
    }

    /** Vertrauensgrenze: nur gültige Dateinamen, nur echte PNG bis 512 KB und 1024 px; schreibt nichts. */
    fun imagesFrom(text: String): Map<String, ByteArray> = runCatching {
        val o = JSONObject(text).optJSONObject("images") ?: return emptyMap()
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0
        for (k in o.keys().asSequence().take(500)) {
            if (!CustomIcon.valid("file:$k")) continue
            val b = runCatching { java.util.Base64.getDecoder().decode(o.optString(k)) }.getOrNull() ?: continue
            if (b.size > 512 * 1024 || total + b.size > MAX_IMAGES || !isPng(b)) continue
            total += b.size
            out[k] = b
        }
        out
    }.getOrDefault(emptyMap())

    /** PNG-Kennung und Größe aus dem Kopf (IHDR) prüfen, ohne zu dekodieren. */
    fun isPng(b: ByteArray): Boolean {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (b.size < 33 || !b.copyOfRange(0, 8).contentEquals(sig)) return false
        if (String(b, 12, 4, Charsets.US_ASCII) != "IHDR") return false
        fun int(at: Int) = ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)
        val w = int(16)
        val h = int(20)
        return w in 1..1024 && h in 1..1024
    }

    /** Zu groß mit Bildern: ohne Bilder (Layout geht vor). Im Hintergrund aufrufen, liest von der Platte. */
    fun backupBytes(s: Settings, list: List<Item>, images: Boolean): Backup {
        val counts = IntArray(2)
        val full = backupJson(s, list, images, counts).toString(2).toByteArray()
        if (full.size <= MAX_FILE - 64 * 1024 || !images) return Backup(full, counts[0])
        return Backup(backupJson(s, list, false).toString(2).toByteArray(), counts[1])
    }

    /**
     * Vorhandene gleichen Namens bleiben, wenn sie vollständig sind (Namen sind zufällig und eindeutig).
     * Erst in eine Zwischendatei, dann umbenennen: ein Abbruch hinterlässt kein halbes Bild, das später übersprungen würde.
     */
    /** Liefert die Zahl der Bilder, die sich nicht schreiben ließen (etwa bei vollem Speicher). */
    fun restoreImages(images: Map<String, ByteArray>): Int {
        var failed = 0
        for ((n, b) in images) {
            val f = File(Icons.customDir, n)
            if (f.isFile && f.length() == b.size.toLong()) continue
            if (!writeSynced(f, b)) failed++
        }
        return failed
    }

    private val backups get() = File(dir, "backups").apply { mkdirs() }

    /** Stand vor der ersten Änderung des Tages aufheben (die letzten [KEEP] Tage). */
    private fun dailyBackup() {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val f = File(backups, "auto-$day.json")
        // Schon einmal heute gesichert (auch wenn der Nutzer die Datei inzwischen gelöscht hat): ein neuer Stand wäre nicht mehr „vor den Änderungen“
        val mark = File(dir, "daily.day")
        if (f.exists() || runCatching { mark.readText() }.getOrNull() == day) return
        val old = read(File(dir, "layout.json")) ?: return
        val s = read(File(dir, "settings.json"))?.let { runCatching { Settings.fromJson(JSONObject(it)) }.getOrNull() } ?: return
        val list = runCatching { Layout.fromJson(JSONObject(old).getJSONArray("items")) }.getOrNull() ?: return
        // Merker nur nach geglückter Sicherung, sonst fehlt sie für den ganzen Tag (z. B. Speicher fast voll)
        if (atomic(f, backupJson(s, list).toString(), warn = false)) {
            runCatching { mark.writeText(day) }
            // Wie beim Snapshot: Widgets und angeheftete Verknüpfungen dieses Stands nicht freigeben, sonst kämen sie beim Zurückgehen
            // als „Widget einrichten“ oder totes Symbol wieder (Android löscht freigegebene endgültig)
            hold(f.name, list.filter { it.kind == Kind.WIDGET && it.widget >= 0 }.map { it.widget })
            holdPins(f.name, pinTargets(s, list))
        }
        // Ausgedünnte Stände geben ihre gehaltenen Widgets gleich frei (sonst erst beim nächsten Start). Nur dann: cleanup schreibt
        // erst, und scheitert dieses Schreiben (Speicher voll), liefe es sonst ohne Ende im Kreis über diese Tagessicherung
        if (pruneBackups()) Handler(android.os.Looper.getMainLooper()).post { Widgets.cleanup() }
    }

    /** Stand vor einem Umzug ([kind] "import") oder dem Laden einer Sicherung ("load"); im Hintergrund aufrufen. false: nicht gesichert. */
    fun snapshot(kind: String): Boolean {
        val s = settings.value
        val list = items.value
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(Date())
        var f = File(backups, "auto-$stamp-$kind.json")
        var n = 1
        while (f.exists()) f = File(backups, "auto-$stamp-${n++}-$kind.json")
        val ok = runCatching { atomic(f, backupJson(s, list).toString(), warn = false) }.getOrDefault(false)
        if (ok) {
            hold(f.name, list.filter { it.kind == Kind.WIDGET && it.widget >= 0 }.map { it.widget })
            // Ebenso die angehefteten Verknüpfungen: Android löscht freigegebene endgültig (etwa eine Web-Verknüpfung), Zurücknehmen brächte sie tot zurück
            holdPins(f.name, pinTargets(s, list))
        }
        pruneBackups()
        return ok
    }

    private fun prefs() = app.getSharedPreferences("home", Context.MODE_PRIVATE)

    /** Apps, die eine geladene Sicherung kannte, die aber nicht installiert waren ([Apps.markRestored]). */
    @Synchronized fun restoredApps(): Set<String> = runCatching { prefs().getStringSet("restoredApps", null)?.toSet() }.getOrNull().orEmpty()
    @Synchronized fun setRestoredApps(keys: Set<String>) { prefs().edit().putStringSet("restoredApps", HashSet(keys)).apply() }

    /** Widgets der Stände vor Umzug/Laden bleiben bei Android verbunden, solange der Stand da ist: Zurücknehmen bringt sie samt Einrichtung zurück. */
    @Synchronized fun heldWidgets(): Set<Int> {
        val o = runCatching { JSONObject(prefs().getString("heldWidgets", null) ?: "{}") }.getOrDefault(JSONObject())
        val out = HashSet<Int>()
        var changed = false
        for (k in o.keys().asSequence().toList()) {
            if (!File(backups, k).exists()) { o.remove(k); changed = true; continue }
            val a = o.optJSONArray(k) ?: continue
            for (i in 0 until a.length()) a.optInt(i, -1).takeIf { it >= 0 }?.let(out::add)
        }
        if (changed) prefs().edit().putString("heldWidgets", o.toString()).apply()
        return out
    }

    /** Verknüpfungen, auf die ein noch vorhandener Stand vor Laden/Umzug verweist: bleiben angeheftet, damit Zurücknehmen sie zurückbringt. */
    @Synchronized fun heldPins(): Map<Pair<String, Long>, Set<String>> {
        val o = runCatching { JSONObject(prefs().getString("heldPins", null) ?: "{}") }.getOrDefault(JSONObject())
        val out = HashMap<Pair<String, Long>, MutableSet<String>>()
        var changed = false
        for (k in o.keys().asSequence().toList()) {
            if (!File(backups, k).exists()) { o.remove(k); changed = true; continue }
            val a = o.optJSONArray(k) ?: continue
            for (i in 0 until a.length()) a.optJSONArray(i)?.let { e -> out.getOrPut(e.optString(0) to e.optLong(1)) { HashSet() } += e.optString(2) }
        }
        if (changed) prefs().edit().putString("heldPins", o.toString()).apply()
        return out
    }

    @Synchronized private fun holdPins(name: String, pins: Map<Pair<String, Long>, Set<String>>) {
        if (pins.isEmpty()) return
        val a = org.json.JSONArray()
        pins.forEach { (k, ids) -> ids.forEach { a.put(org.json.JSONArray().put(k.first).put(k.second).put(it)) } }
        val o = runCatching { JSONObject(prefs().getString("heldPins", null) ?: "{}") }.getOrDefault(JSONObject())
        prefs().edit().putString("heldPins", o.put(name, a).toString()).apply()
    }

    @Synchronized private fun hold(name: String, ids: List<Int>) {
        if (ids.isEmpty()) return
        val o = runCatching { JSONObject(prefs().getString("heldWidgets", null) ?: "{}") }.getOrDefault(JSONObject())
        prefs().edit().putString("heldWidgets", o.put(name, org.json.JSONArray(ids)).toString()).apply()
    }

    /** true: etwas gelöscht. */
    private fun pruneBackups(): Boolean = surplus(autoBackups().map { it.name }).count { File(backups, it).delete() } > 0

    /** Stand vor Umzug oder Laden (nicht Tagessicherung). */
    fun isSnapshot(name: String) = name.endsWith("-import.json") || name.endsWith("-load.json")

    /** Was weg kann ([names] neueste zuerst): Tagessicherungen und Stände vor Umzug/Laden getrennt gekürzt, damit Ausprobieren keine Tage verdrängt.
     *  Stände vor Umzug/Laden nach Alter: die neuesten [KEEP_SNAPSHOTS] immer, sonst alle der letzten [KEEP] Tage, höchstens [MAX_SNAPSHOTS]. */
    internal fun surplus(names: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        val (snaps, days) = names.partition(::isSnapshot)
        val since = now - KEEP * 24L * 3600 * 1000
        val fmt = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT)
        val wrong = misdated(names, now)
        val young = { n: String -> n !in wrong && runCatching { fmt.parse(n.substring(5, 22))!!.time >= since }.getOrDefault(false) }
        val keep = snaps.filterIndexed { i, n -> i < KEEP_SNAPSHOTS || (i < MAX_SNAPSHOTS && young(n)) }.toSet()
        return days.drop(KEEP) + snaps.filter { it !in keep }
    }

    /** Stände mit Datum in der Zukunft: entstanden, als die Uhr falsch ging. Sind es die meisten, geht eher die Uhr jetzt nach (Akku leer): dann keine. */
    private fun misdated(names: List<String>, now: Long): Set<String> {
        val limit = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now + 24L * 3600 * 1000))
        val wrong = names.filterTo(HashSet()) { it.length >= 15 && it.substring(5, 15) > limit }
        return if (wrong.size * 2 > names.size) emptySet() else wrong
    }

    /** Neueste zuerst; falsch datierte ([misdated]) ans Ende, sonst stünden sie für immer vorn und verdrängten echte. */
    internal fun newestFirst(names: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        val wrong = misdated(names, now)
        return names.sortedWith(compareBy<String> { it in wrong }.thenByDescending { it })
    }

    /** Nur eigene automatische Sicherungen in [backups]; true, wenn sie danach weg ist. */
    fun deleteBackup(f: File): Boolean =
        f.parentFile?.canonicalPath == backups.canonicalPath && f.name.startsWith("auto-") && f.name.endsWith(".json") && (f.delete() || !f.exists())

    /** Neueste zuerst. */
    fun autoBackups(): List<File> {
        val all = backups.listFiles { f -> f.name.startsWith("auto-") && f.name.endsWith(".json") }?.associateBy { it.name } ?: return emptyList()
        return newestFirst(all.keys.toList()).mapNotNull { all[it] }
    }

    /** null, wenn keine Gimbo-Home-Sicherung. */
    fun parseBackup(text: String): Pair<Settings, List<Item>>? = runCatching {
        if (text.length > MAX_FILE) return null
        val o = JSONObject(text)
        if (o.optString("app") != "Gimbo Home" || o.optInt("format") !in 1..FORMAT) return null
        Settings.fromJson(o.optJSONObject("settings")) to Layout.fromJson(o.getJSONArray("items"))
    }.getOrNull()

    fun readBackup(f: File): String? = read(f)

    /** Widgets verbindet danach [Widgets.rebind] neu. */
    /** Steigt bei jedem Laden einer Sicherung oder eines Umzugs: Nummern können danach andere Elemente meinen. */
    val loads = androidx.compose.runtime.mutableIntStateOf(0)

    fun restore(data: Pair<Settings, List<Item>>, onboarded: Boolean = true) {
        loads.intValue++
        val cur = settings.value
        settings.value = data.first.copy(backupFolder = cur.backupFolder, onboarded = onboarded)
        items.value = Layout.fit(data.second, data.first.grid, data.first.dockCapacity)
        save()
    }

    /** Datei aus dem gewählten Ordner lesen, höchstens [MAX_FILE]; null, wenn größer oder nicht lesbar. */
    private fun readDoc(uri: Uri): String? = app.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() <= MAX_FILE) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        if (out.size() > MAX_FILE) null else out.toByteArray().decodeToString()
    }

    /** Erst eine neue Datei ganz schreiben, dann die alte ersetzen: bricht das Schreiben ab (Speicher voll, Netz weg),
     *  bleibt die letzte gute Sicherung heil. Kann der Anbieter nicht umbenennen, wird die alte erst nach geglücktem Probeschreiben überschrieben. */
    /** Zufällige Kennung dieser Installation (neu nach einer Neuinstallation). */
    private val device by lazy { prefs().getString("device", null) ?: java.util.UUID.randomUUID().toString().also { prefs().edit().putString("device", it).apply() } }

    /** Kennung aus dem Kopf einer Sicherung (steht gleich oben), ohne die ganze Datei zu lesen; null bei älteren Sicherungen. */
    private fun headDevice(doc: Uri): String? = runCatching {
        app.contentResolver.openInputStream(doc)?.use { input ->
            val b = ByteArray(2048)
            var n = 0
            while (n < b.size) { val r = input.read(b, n, b.size - n); if (r < 0) break; n += r }
            Regex("\"device\"\\s*:\\s*\"([0-9a-f-]{8,64})\"").find(String(b, 0, n))?.groupValues?.get(1)
        }
    }.getOrNull()

    /**
     * [adopt]: erstes Schreiben in diesen Ordner; eine vorgefundene Sicherung wird beiseitegelegt. Schreibt danach eine andere Installation
     * (zweites Gerät) in die Hauptdatei, schreibt diese hier in eine eigene Datei, statt jene zu ersetzen oder bei jedem Mal beiseitezulegen.
     */
    private fun toFolder(folder: String, bytes: ByteArray, adopt: Boolean = false) {
        val tree = Uri.parse(folder)
        val cr = app.contentResolver
        if (adopt) prefs().edit().remove("folderFile").apply()
        val own = prefs().getString("folderFile", null)?.takeIf { prefs().getString("folderFileFor", null) == folder }
        val name = own ?: "Gimbo-Home-Sicherung.json"
        val tmpName = name.removeSuffix(".json") + ".neu.json"
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val found = HashMap<String, Pair<Uri, Int>>()
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_FLAGS)
        cr.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(1)
                if (n == name || n == tmpName) found[n] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)) to c.getInt(2)
            }
        }
        if (own == null && !adopt) found[name]?.let { (doc, _) ->
            val other = headDevice(doc)
            if (other != null && other != device) {
                val mine = "Gimbo-Home-Sicherung-" + device.take(8) + ".json"
                prefs().edit().putString("folderFile", mine).putString("folderFileFor", folder).apply()
                Notice.show(app, t("Im Ordner liegt die Sicherung eines anderen Geräts: diese hier heißt jetzt „$mine“", "The folder holds another device's backup: this one is now called “$mine”"))
                return toFolder(folder, bytes)
            }
        }
        val asides = ArrayList<String>()
        if (adopt) for (n in listOf(name, tmpName)) {
            val (doc, flags) = found[n] ?: continue
            // Von diesem Gerät geschrieben (Ordner A → B → A): keine fremde Sicherung, nichts beiseitelegen
            if (headDevice(doc) == device) continue
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.ROOT).format(java.util.Date())
            val aside = "Gimbo-Home-Sicherung-" + stamp + (if (n == tmpName) "-neu" else "") + ".json"
            // Umbenennen, sonst kopieren; geht beides nicht, lieber gar nicht sichern als die Datei zu ersetzen
            val renamed = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0 && runCatching { DocumentsContract.renameDocument(cr, doc, aside) }.getOrNull() != null
            if (renamed) found.remove(n)
            else {
                val text = readDoc(doc) ?: error("read")
                val copy = DocumentsContract.createDocument(cr, parent, "application/json", aside) ?: error("createDocument")
                cr.openOutputStream(copy, "wt")?.use { it.write(text.toByteArray()) } ?: error("openOutputStream")
            }
            asides += aside
        }
        // Gleich jetzt als eigen merken und melden: scheitert das Schreiben danach, legt der nächste Versuch keine weitere Kopie an
        if (adopt) prefs().edit().putString("folderOwned", folder).apply()
        if (asides.isNotEmpty()) Notice.show(app, t("Vorhandene Sicherung im Ordner behalten als „${asides.joinToString("“, „")}“", "Existing backup in the folder kept as “${asides.joinToString("”, “")}”"))
        var old = found[name]
        var leftover = found[tmpName]
        // Vom letzten Mal liegt nur die neue Datei (dort scheiterte das Umbenennen): erst zur Hauptdatei machen, nie leeren
        if (old == null && leftover != null && leftover.second and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0) {
            val l = leftover
            runCatching { DocumentsContract.renameDocument(cr, l.first, name) }.getOrNull()?.let { old = it to l.second; leftover = null }
        }
        // Nur eine lesbare, vollständige Sicherung zählt als heil; eine halb geschriebene (Abbruch beim Schreiben) wird zur Arbeitsdatei
        val broken = leftover?.takeUnless { l -> runCatching { readDoc(l.first)?.let(::parseBackup) != null }.getOrDefault(false) }
        val only = leftover.takeIf { broken == null }
        if (only != null) {
            // Die liegengebliebene neue Datei ist vollständig und vielleicht die einzige heile Kopie (die Hauptdatei fehlt
            // oder ist halb überschrieben): nie hineinschreiben. Die Hauptdatei schreiben, erst wenn sie ganz ist, die andere entfernen
            val made = old == null
            val main = old?.first ?: DocumentsContract.createDocument(cr, parent, "application/json", name) ?: error("createDocument")
            val failed = runCatching { cr.openOutputStream(main, "wt")?.use { it.write(bytes) } ?: error("openOutputStream") }.exceptionOrNull()
            if (failed != null) { if (made) runCatching { DocumentsContract.deleteDocument(cr, main) }; throw failed }
            // Kann der Anbieter nicht löschen, die Datei wenigstens auffrischen, damit sie keinen alten Stand behält
            if (!runCatching { DocumentsContract.deleteDocument(cr, only.first) }.getOrDefault(false))
                runCatching { cr.openOutputStream(only.first, "wt")?.use { it.write(bytes) } }
            return
        }
        val tmp = broken?.first ?: DocumentsContract.createDocument(cr, parent, "application/json", tmpName) ?: error("createDocument")
        val failed = runCatching { cr.openOutputStream(tmp, "wt")?.use { it.write(bytes) } ?: error("openOutputStream") }.exceptionOrNull()
        if (failed != null) { runCatching { DocumentsContract.deleteDocument(cr, tmp) }; throw failed }
        // Flags der neuen Datei erst jetzt abfragen (eben angelegt: nicht in der Liste)
        val flags = cr.query(tmp, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c -> if (c.moveToFirst()) c.getInt(0) else 0 } ?: 0
        val prev = old
        val canSwap = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0 &&
            (prev == null || prev.second and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0)
        if (canSwap && (prev == null || runCatching { DocumentsContract.deleteDocument(cr, prev.first) }.getOrDefault(false))) {
            // Scheitert nur das Umbenennen, liegt die ganze Sicherung in der neuen Datei und wird beim nächsten Mal übernommen
            DocumentsContract.renameDocument(cr, tmp, name) ?: error("renameDocument")
            return
        }
        // Ohne Umbenennen: der Platz hat eben gereicht, also die alte Datei überschreiben und die neue wieder entfernen
        val target = prev?.first ?: DocumentsContract.createDocument(cr, parent, "application/json", name) ?: error("createDocument")
        cr.openOutputStream(target, "wt")?.use { it.write(bytes) } ?: error("openOutputStream")
        runCatching { DocumentsContract.deleteDocument(cr, tmp) }
    }
}
