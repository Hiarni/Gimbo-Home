package dev.hiarni.gimbo.home

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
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
        val st = loadState(dir, ::autoBackups)
        // Sicherungen nennen den eigenen Ordner nicht: nach beschädigten Einstellungen den zuletzt benutzten behalten, solange das Recht darauf besteht
        val folder = if (st.damaged && st.settings.backupFolder.isEmpty() && !File(dir, "settings.json").exists()) prefs().getString("folderOwned", null).orEmpty() else ""
        val kept = folder.isNotEmpty() && runCatching { app.contentResolver.persistedUriPermissions.any { it.isWritePermission && it.uri.toString() == folder } }.getOrDefault(false)
        val s = if (kept) st.settings.copy(backupFolder = folder) else st.settings
        // Der geladene Stand ist älter als der verlorene: die Datei im Ordner beim nächsten Schreiben beiseitelegen, nicht ersetzen
        // Mit Adresse: gilt auch, wenn das Recht fehlt und derselbe Ordner neu gewählt wird, und überlebt den Wechsel in einen anderen
        val hurt = if (st.damaged) s.backupFolder.ifEmpty { prefs().getString("folderOwned", null).orEmpty() } else ""
        // commit: muss auf der Platte sein, bevor der ältere Stand gespeichert wird
        @android.annotation.SuppressLint("ApplySharedPref")
        if (hurt.isNotEmpty()) prefs().edit().putString("folderKeepFor", hurt).commit()
        settings.value = s
        items.value = st.items
        // Erst wenn der Startbildschirm steht: beim Prozessstart wäre der Hinweis schon wieder weg
        if (st.damaged) Handler(android.os.Looper.getMainLooper()).postDelayed({
            Notice.show(app, if (st.recovered) t("Gespeicherte Daten waren beschädigt: letzte automatische Sicherung geladen", "Saved data was damaged: latest automatic backup loaded")
                else t("Gespeicherte Daten waren beschädigt und ließen sich nicht laden", "Saved data was damaged and could not be loaded"))
        }, 2500)
        // Erster Start mit dieser Regel: ein schon eingerichteter Ordner enthält die eigene Sicherung (die frühere Version schrieb dorthin)
        val p = prefs()
        if (!p.contains("folderOwned")) p.edit().putString("folderOwned", s.backupFolder).apply()
    }

    /** [damaged]: etwas war nicht lesbar; [recovered]: dafür gilt eine automatische Sicherung. */
    internal class State(val settings: Settings, val items: List<Item>, val damaged: Boolean, val recovered: Boolean)

    /**
     * Stand von der Platte. Eine vorhandene, aber unlesbare Datei ist nicht „leer“: sie bleibt als „….defekt“ liegen, statt beim nächsten
     * Speichern überschrieben zu werden, und die neueste lesbare automatische Sicherung springt für sie ein.
     */
    internal fun loadState(dir: File, backups: () -> List<File>): State {
        fun json(name: String): JSONObject? = read(File(dir, name))?.let { runCatching { JSONObject(it) }.getOrNull() }
        val set = json("settings.json")
        val lay = json("layout.json")?.takeIf { it.optJSONArray("items") != null }
        val bad = listOfNotNull("settings.json".takeIf { set == null }, "layout.json".takeIf { lay == null })
            // Fehlt sie, liegt aber die beschädigte noch da, kam seither kein Speichern durch (Speicher voll): weiter die Sicherung nehmen
            .filter { File(dir, it).exists() || File(dir, "$it.defekt").exists() }
        for (n in bad) if (File(dir, n).exists()) runCatching { File(dir, "$n.defekt").let { d -> d.delete(); File(dir, n).renameTo(d) } }
        // Lieber ein älterer Stand mit Einträgen als der leere von vor der Ersteinrichtung
        val all = if (bad.isEmpty()) emptyList() else backups().mapNotNull { f -> read(f)?.let(::parseBackup) }
        val old = all.firstOrNull { it.second.isNotEmpty() } ?: all.firstOrNull()
        val s = if (set == null && old != null && "settings.json" in bad) old.first.copy(onboarded = true) else Settings.fromJson(set)
        val items = when {
            lay != null -> runCatching { layoutFrom(lay, s) }.getOrDefault(emptyList())
            old != null && "layout.json" in bad -> Layout.fit(relayout(old.second, old.first, s), s.grid, s.dockCapacity)
            else -> emptyList()
        }
        return State(s, items, bad.isNotEmpty(), old != null)
    }

    /** Mit Halbraster und Dock-Aufteilung, für die die Plätze gelten: beide Dateien entstehen nacheinander, die zweite kann fehlen (Speicher voll). */
    internal fun layoutJson(s: Settings, list: List<Item>): JSONObject = JSONObject()
        .put("grid", JSONObject().put("fine", s.subgrid).put("slots", s.dockSlots).put("rows", s.dockRows).put("pages", s.dockPages))
        .put("items", Layout.toJson(list))

    /** Einträge aus layout.json, passend zu [s] umgerechnet. */
    internal fun layoutFrom(o: JSONObject, s: Settings): List<Item> {
        val list = Layout.fromJson(o.getJSONArray("items"))
        val g = o.optJSONObject("grid")
        val was = if (g == null) s else s.copy(subgrid = g.optBoolean("fine", s.subgrid), dockSlots = g.optInt("slots", s.dockSlots).coerceAtLeast(1),
            dockRows = g.optInt("rows", s.dockRows).coerceAtLeast(1), dockPages = g.optInt("pages", s.dockPages).coerceAtLeast(1))
        // Wurde nach einer Rasteränderung nur die Einstellung gespeichert, lägen Einträge sonst außerhalb
        return Layout.fit(relayout(list, was, s), s.grid, s.dockCapacity)
    }

    /** Einträge an ein geändertes Raster oder Dock anpassen; sonst unverändert. */
    internal fun relayout(items: List<Item>, old: Settings, new: Settings): List<Item> {
        var out = items
        if (new.dockSlots != old.dockSlots || new.dockRows != old.dockRows || new.dockPages != old.dockPages)
            out = Layout.reflowDock(out, old.dockSlots, new.dockSlots, new.dockRows, old.dockRows, new.dockPages)
        if (new.unit != old.unit) out = Layout.rescale(out, old.unit, new.unit)
        if (new.cols != old.cols || new.rows != old.rows || new.unit != old.unit || new.dockCapacity != old.dockCapacity || new.dockSlots != old.dockSlots)
            out = Layout.fit(out, new.grid, new.dockCapacity)
        return out
    }

    fun update(f: (Settings) -> Settings) {
        val old = settings.value
        val new = f(old)
        if (new == old) return
        settings.value = new
        items.value = relayout(items.value, old, new)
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

    /** Ordner gewählt, auch derselbe noch einmal (etwa weil die Freigabe weg war): gleich hineinschreiben, ohne Stundenfrist und auch ohne Änderung. */
    fun folderPicked() {
        folderError.value = null
        io.post { written = null; folderIo.post { folderFor = "" } }
        flush()
    }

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
            atomic(File(dir, "layout.json"), layoutJson(s, list).toString())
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
        // Gescheitert (Netz weg, Anbieter fort): in einer Stunde erneut, auch wenn sich bis dahin nichts ändert
        if (err != null) folderIo.postDelayed(folderLater, 3_600_000L)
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
    fun backupJson(s: Settings = settings.value, list: List<Item> = items.value, images: Boolean = false, counts: IntArray? = null, id: String = device): JSONObject = JSONObject().apply {
        put("app", "Gimbo Home")
        // Gleich oben: im Sicherungsordner erkennt eine andere Installation daran, dass die Datei nicht ihre ist (siehe toFolder)
        put("device", id)
        put("format", FORMAT)
        put("version", BuildConfig.VERSION_NAME)
        put("created", System.currentTimeMillis())
        // Der eigene Ordner gilt nur auf diesem Gerät (Android gibt das Recht nicht weiter)
        put("settings", s.toJson().apply { remove("backupFolder"); remove("onboarded") })
        put("items", Layout.toJson(list))
        // Auch Apps ohne eigene Einstellung: auf dem neuen Handy kommen sie nach und nach und gelten sonst als neu. Nie das vertrauliche Profil
        // Ist die Profilnummer nicht abfragbar, fehlt nur die Liste: die Sicherung selbst darf daran nicht scheitern
        runCatching { Apps.serial(Apps.myUser) }.getOrNull()?.let { me ->
            ownApps(Apps.list.value.filter { it.serial == me }, pendingOwn(restoredApps(), me)).takeIf { it.isNotEmpty() }?.let { put("apps", org.json.JSONArray(it)) }
        }
        if (images) {
            val names = (s.icons.values + list.mapNotNull { it.icon }).filter { CustomIcon.valid(it) }.mapNotNull(CustomIcon::fileOf).toSet()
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

    /** [pending]: aus einer früher geladenen Sicherung noch ausstehend; ein neuer Stand darf sie nicht vergessen. */
    internal fun ownApps(list: List<AppInfo>, pending: List<String> = emptyList()): List<String> = (list.map { "${it.pkg}/${it.cls}" } + pending).distinct().sorted()
    internal fun pendingOwn(keys: Set<String>, me: Long): List<String> = keys.filter { it.endsWith("#$me") }.map { it.removeSuffix("#$me") }

    /** Beim Sichern installierte Apps (Paket/Klasse, nur eigenes Profil); leer bei Sicherungen bis 1.12.0. */
    fun appsFrom(text: String): Set<String> = runCatching {
        val a = JSONObject(text).optJSONArray("apps") ?: return emptySet()
        (0 until minOf(a.length(), 5000)).mapNotNullTo(LinkedHashSet()) { i -> a.optString(i).takeIf { it.length < 512 && it.count { c -> c == '/' } == 1 && '#' !in it } }
    }.getOrDefault(emptySet())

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
        val list = runCatching { layoutFrom(JSONObject(old), s) }.getOrNull() ?: return
        // Merker nur nach geglückter Sicherung, sonst fehlt sie für den ganzen Tag (z. B. Speicher fast voll)
        if (atomic(f, backupJson(s, list).toString(), warn = false)) {
            runCatching { mark.writeText(day) }
            // Wie beim Snapshot: Widgets und angeheftete Verknüpfungen dieses Stands nicht freigeben, sonst kämen sie beim Zurückgehen
            // als „Widget einrichten“ oder totes Symbol wieder (Android löscht freigegebene endgültig)
            hold(f.name, list)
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
            hold(f.name, list)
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
        val (ids, left) = heldIn(prefs().getString("heldWidgets", null)) { File(backups, it).exists() }
        if (left != null) prefs().edit().putString("heldWidgets", left).apply()
        return ids
    }

    /** Widgets, die ein noch vorhandener Stand hält; dazu der gekürzte Eintrag, wenn Stände inzwischen weg sind (sonst null). */
    internal fun heldIn(json: String?, exists: (String) -> Boolean): Pair<Set<Int>, String?> {
        val o = runCatching { JSONObject(json ?: "{}") }.getOrDefault(JSONObject())
        val out = HashSet<Int>()
        var changed = false
        for (k in o.keys().asSequence().toList()) {
            if (!exists(k)) { o.remove(k); changed = true; continue }
            val a = o.optJSONArray(k) ?: continue
            for (i in 0 until a.length()) a.optInt(i, -1).takeIf { it >= 0 }?.let(out::add)
        }
        return out to if (changed) o.toString() else null
    }

    /** Derselbe Eintrag, in dem der Stand [name] seine Widgets hält. */
    internal fun withHeld(json: String?, name: String, list: List<Item>): String {
        val ids = list.filter { it.kind == Kind.WIDGET && it.widget >= 0 }.map { it.widget }
        return runCatching { JSONObject(json ?: "{}") }.getOrDefault(JSONObject()).apply { if (ids.isNotEmpty()) put(name, org.json.JSONArray(ids)) }.toString()
    }

    /** Verknüpfungen, auf die ein noch vorhandener Stand vor Laden/Umzug verweist: bleiben angeheftet, damit Zurücknehmen sie zurückbringt. */
    @Synchronized fun heldPins(): Map<Pair<String, Long>, Set<String>> {
        val o = runCatching { JSONObject(prefs().getString("heldPins", null) ?: "{}") }.getOrDefault(JSONObject())
        val before = o.length()
        val out = pinsIn(o) { File(backups, it).exists() }
        if (o.length() != before) prefs().edit().putString("heldPins", o.toString()).apply()
        return out
    }

    /** Verknüpfungen aller Stände in [o], die es noch gibt ([there]); die übrigen fallen aus [o] heraus. */
    internal fun pinsIn(o: JSONObject, there: (String) -> Boolean): Map<Pair<String, Long>, Set<String>> {
        val out = HashMap<Pair<String, Long>, MutableSet<String>>()
        for (k in o.keys().asSequence().toList()) {
            if (!there(k)) { o.remove(k); continue }
            val a = o.optJSONArray(k) ?: continue
            for (i in 0 until a.length()) a.optJSONArray(i)?.let { e -> out.getOrPut(e.optString(0) to e.optLong(1)) { HashSet() } += e.optString(2) }
        }
        return out
    }

    /** Gegenstück zu [pinsIn]: je Verknüpfung Paket, Profil und Kennung. */
    internal fun pinsJson(pins: Map<Pair<String, Long>, Set<String>>) = org.json.JSONArray().also { a ->
        pins.forEach { (k, ids) -> ids.forEach { a.put(org.json.JSONArray().put(k.first).put(k.second).put(it)) } }
    }

    @Synchronized private fun holdPins(name: String, pins: Map<Pair<String, Long>, Set<String>>) {
        if (pins.isEmpty()) return
        val o = runCatching { JSONObject(prefs().getString("heldPins", null) ?: "{}") }.getOrDefault(JSONObject())
        prefs().edit().putString("heldPins", o.put(name, pinsJson(pins)).toString()).apply()
    }

    @Synchronized private fun hold(name: String, list: List<Item>) =
        prefs().edit().putString("heldWidgets", withHeld(prefs().getString("heldWidgets", null), name, list)).apply()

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
        val young = { n: String -> runCatching { fmt.parse(n.substring(5, 22))!!.time >= since }.getOrDefault(false) }
        val keep = snaps.filterIndexed { i, n -> i < KEEP_SNAPSHOTS || (i < MAX_SNAPSHOTS && young(n)) }.toSet()
        return days.drop(KEEP) + snaps.filter { it !in keep }
    }

    /** Neueste zuerst; Stände mit Datum in der Zukunft (entstanden, als die Uhr vorging) ans Ende, sonst stünden sie für immer vorn und verdrängten echte. */
    internal fun newestFirst(names: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        val limit = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now + 24L * 3600 * 1000))
        return names.sortedWith(compareBy<String> { it.length >= 15 && it.substring(5, 15) > limit }.thenByDescending { it })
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
        runCatching { Widgets.forgetTarget() }
        val cur = settings.value
        settings.value = data.first.copy(backupFolder = cur.backupFolder, onboarded = onboarded)
        items.value = Layout.fit(Spaces.outside(data.second), data.first.grid, data.first.dockCapacity)
        // Mit der Sicherung ausgeschaltet heißt auch hier gelöscht
        if (!data.first.searchRecent) Recent.clear()
        save()
    }

    /** Zufällige Kennung dieser Installation (neu nach einer Neuinstallation). */
    private val device by lazy { prefs().getString("device", null) ?: java.util.UUID.randomUUID().toString().also { prefs().edit().putString("device", it).apply() } }

    /** Der gemerkte eigene Dateiname gilt nur in dem Ordner, für den er vergeben wurde. */
    internal fun ownFile(folder: String, file: String?, fileFor: String?): String? = file?.takeIf { fileFor == folder }

    /** In den eigenen Ordner schreiben, siehe [FolderBackup]. [adopt]: erstes Schreiben in diesen Ordner. */
    private fun toFolder(folder: String, bytes: ByteArray, adopt: Boolean) {
        val p = prefs()
        if (adopt) p.edit().remove("folderFile").apply()
        val keep = p.getString("folderKeepFor", null) == folder
        val own = ownFile(folder, p.getString("folderFile", null), p.getString("folderFileFor", null))
        FolderBackup(SafDir(app, folder), device,
            ownName = { mine ->
                p.edit().putString("folderFile", mine).putString("folderFileFor", folder).apply()
                Notice.show(app, t("Im Ordner liegt die Sicherung eines anderen Geräts: diese hier heißt jetzt „$mine“", "The folder holds another device's backup: this one is now called “$mine”"))
            },
            adopted = { asides ->
                p.edit().putString("folderOwned", folder).apply()
                if (keep) p.edit().remove("folderKeepFor").apply()
                if (asides.isNotEmpty()) Notice.show(app, t("Vorhandene Sicherung im Ordner behalten als „${asides.joinToString("“, „")}“", "Existing backup in the folder kept as “${asides.joinToString("”, “")}”"))
            },
        ).save(bytes, own.takeIf { !adopt }, adopt, keep)
    }
}
