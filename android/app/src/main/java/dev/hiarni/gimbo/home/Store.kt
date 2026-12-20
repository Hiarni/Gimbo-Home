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

/**
 * Hält Einstellungen und Layout (Compose-Zustand, nur auf dem Hauptthread ändern) und schreibt sie gebündelt
 * im Hintergrund: settings.json und layout.json, atomar. Dazu einmal am Tag eine Sicherung des vorigen Stands
 * (die letzten 7 Tage) und, falls gewählt, eine Kopie in einen eigenen Ordner, die eine Neuinstallation übersteht.
 */
object Store {
    const val FORMAT = 1
    private const val KEEP = 7
    private const val MAX_FILE = 2 * 1024 * 1024

    val settings = mutableStateOf(Settings())
    val items = mutableStateOf<List<Item>>(emptyList())
    /** Letzter Fehler beim Sichern in den eigenen Ordner (für die Einstellungen), sonst null. */
    val folderError = mutableStateOf<String?>(null)

    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    private lateinit var dir: File
    private val io by lazy { Handler(HandlerThread("gimbo-store").apply { start() }.looper) }
    private val write = Runnable { writeNow() }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        dir = app.filesDir
        settings.value = Settings.fromJson(read(File(dir, "settings.json"))?.let { runCatching { JSONObject(it) }.getOrNull() })
        items.value = read(File(dir, "layout.json"))?.let { runCatching { Layout.fromJson(JSONObject(it).getJSONArray("items")) }.getOrNull() } ?: emptyList()
    }

    val isFresh get() = !File(dir, "layout.json").exists()

    fun update(f: (Settings) -> Settings) {
        val old = settings.value
        val new = f(old)
        if (new == old) return
        settings.value = new
        if (new.dockSlots != old.dockSlots || new.dockRows != old.dockRows) items.value = Layout.reflowDock(items.value, old.dockSlots, new.dockSlots, new.dockRows)
        if (new.cols != old.cols || new.rows != old.rows || new.dockCapacity != old.dockCapacity || new.dockSlots != old.dockSlots || new.dock != old.dock) {
            items.value = Layout.fit(items.value, new.grid, new.dockCapacity, new.dock)
        }
        if (new.iconPack != old.iconPack || new.shape != old.shape) Icons.clear()
        if (new.badges != old.badges) Badges.refresh()
        save()
    }

    fun edit(f: (List<Item>) -> List<Item>) {
        val new = f(items.value)
        if (new == items.value) return
        items.value = new
        save()
    }

    private fun save() {
        io.removeCallbacks(write)
        io.postDelayed(write, 400)
    }

    /** Sofort schreiben (z. B. wenn die App in den Hintergrund geht); läuft im Hintergrund-Thread. */
    fun flush() {
        if (!::dir.isInitialized) return
        io.removeCallbacks(write)
        io.post(write)
    }

    private var folderAt = 0L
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
        atomic(File(dir, "settings.json"), s.toJson().toString())
        atomic(File(dir, "layout.json"), JSONObject().put("items", Layout.toJson(list)).toString())
        // In den eigenen Ordner (oft ein Cloud-Ordner) höchstens einmal je Stunde, nicht bei jedem Verschieben;
        // Änderungen innerhalb der Stunde holt ein Nachzügler am Ende der Stunde nach
        if (s.autoBackup && s.backupFolder.isNotEmpty()) {
            val wait = 3_600_000L - (System.currentTimeMillis() - folderAt)
            if (s.backupFolder != folderFor || wait <= 0) writeFolder(s, list)
            else { io.removeCallbacks(folderLater); io.postDelayed(folderLater, wait) }
        }
    }

    private val folderLater = Runnable {
        val s = settings.value
        if (s.autoBackup && s.backupFolder.isNotEmpty()) writeFolder(s, items.value)
    }

    private fun writeFolder(s: Settings, list: List<Item>) {
        io.removeCallbacks(folderLater)
        folderAt = System.currentTimeMillis()
        folderFor = s.backupFolder
        val err = runCatching { toFolder(Uri.parse(s.backupFolder), backupJson(s, list).toString(2)) }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
        Handler(android.os.Looper.getMainLooper()).post { folderError.value = err }
    }

    private fun atomic(f: File, text: String) {
        val af = AtomicFile(f)
        val out = af.startWrite()
        try {
            out.write(text.toByteArray())
            af.finishWrite(out)
        } catch (e: Exception) {
            af.failWrite(out)
        }
    }

    private fun read(f: File): String? = runCatching { if (f.length() > MAX_FILE) null else AtomicFile(f).readFully().decodeToString() }.getOrNull()

    // ---------------------------------------------------------------- Sicherung

    fun backupJson(s: Settings = settings.value, list: List<Item> = items.value): JSONObject = JSONObject().apply {
        put("app", "Gimbo Home")
        put("format", FORMAT)
        put("version", BuildConfig.VERSION_NAME)
        put("created", System.currentTimeMillis())
        // Der eigene Ordner gilt nur auf diesem Gerät (Android gibt das Recht nicht weiter)
        put("settings", s.toJson().apply { remove("backupFolder"); remove("onboarded") })
        put("items", Layout.toJson(list))
    }

    private val backups get() = File(dir, "backups").apply { mkdirs() }

    /** Einmal am Tag den Stand vor der ersten Änderung des Tages aufheben (die letzten [KEEP] Tage). */
    private fun dailyBackup() {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val f = File(backups, "auto-$day.json")
        if (f.exists()) return
        val old = read(File(dir, "layout.json")) ?: return
        val s = read(File(dir, "settings.json"))?.let { runCatching { Settings.fromJson(JSONObject(it)) }.getOrNull() } ?: return
        val list = runCatching { Layout.fromJson(JSONObject(old).getJSONArray("items")) }.getOrNull() ?: return
        atomic(f, backupJson(s, list).toString())
        autoBackups().drop(KEEP).forEach { it.delete() }
    }

    /** Automatische Sicherungen, neueste zuerst. */
    fun autoBackups(): List<File> = backups.listFiles { f -> f.name.startsWith("auto-") && f.name.endsWith(".json") }?.sortedByDescending { it.name } ?: emptyList()

    /**
     * Text einer Sicherung prüfen; null, wenn es keine Gimbo-Home-Sicherung ist. [local] = eigene tägliche Sicherung
     * auf diesem Gerät: Widget-IDs bleiben (gehören sie noch zum selben Anbieter, sind die Widgets sofort wieder da).
     */
    fun parseBackup(text: String, local: Boolean = false): Pair<Settings, List<Item>>? = runCatching {
        if (text.length > MAX_FILE) return null
        val o = JSONObject(text)
        if (o.optString("app") != "Gimbo Home" || o.optInt("format") !in 1..FORMAT) return null
        Settings.fromJson(o.optJSONObject("settings")) to Layout.fromJson(o.getJSONArray("items"), keepWidgetIds = local)
    }.getOrNull()

    fun readBackup(f: File): String? = read(f)

    /** Sicherung übernehmen; Widgets werden danach von [Widgets.rebind] neu verbunden. */
    fun restore(data: Pair<Settings, List<Item>>) {
        val cur = settings.value
        settings.value = data.first.copy(backupFolder = cur.backupFolder, onboarded = true)
        items.value = Layout.fit(data.second, data.first.grid, data.first.dockCapacity, data.first.dock)
        save()
    }

    /** Eine Datei im gewählten Ordner (Speicherzugriffs-Framework) anlegen oder überschreiben. */
    private fun toFolder(tree: Uri, text: String) {
        val cr = app.contentResolver
        val name = "Gimbo-Home-Sicherung.json"
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        var target: Uri? = null
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) { target = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)); break }
        }
        val uri = target ?: DocumentsContract.createDocument(cr, parent, "application/json", name) ?: error("createDocument")
        cr.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("openOutputStream")
    }
}
