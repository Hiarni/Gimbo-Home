package dev.hiarni.gimbo.home

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Der gewählte Sicherungsordner, so viel davon, wie [FolderBackup] braucht. Alles darf werfen (Netz weg, Speicher voll, Recht entzogen). */
internal interface BackupDir {
    /** Eine Datei darin; [id] kennt nur der Ordner. */
    class Doc(val id: String, val canRename: Boolean, val canDelete: Boolean)

    /** Die vorhandenen Dateien mit diesen Namen. */
    fun find(names: Set<String>): Map<String, Doc>
    /** Neue leere Datei; ihre Fähigkeiten sagt erst [refresh]. */
    fun create(name: String): Doc
    fun refresh(doc: Doc): Doc
    /** null: ließ sich nicht umbenennen. */
    fun rename(doc: Doc, name: String): Doc?
    fun delete(doc: Doc): Boolean
    /** Ersetzt den ganzen Inhalt. */
    fun write(doc: Doc, bytes: ByteArray)
    /** null: nicht lesbar oder größer als [Store.MAX_FILE]. */
    fun read(doc: Doc): String?
    /** Nur der Anfang (2 KB), ohne die ganze Datei zu lesen. */
    fun head(doc: Doc): String?
}

/**
 * Sicherung im eigenen Ordner, die einzige, die eine Neuinstallation übersteht. Erst eine neue Datei ganz schreiben, dann die alte ersetzen:
 * bricht das Schreiben ab (Speicher voll, Netz weg), bleibt die letzte gute Sicherung heil. Kann der Anbieter nicht umbenennen, wird die alte
 * erst nach geglücktem Probeschreiben überschrieben. Ohne Android-Aufrufe, damit Tests jeden Abbruch durchspielen können.
 */
internal class FolderBackup(
    private val dir: BackupDir, private val device: String,
    /** Eine andere Installation schreibt in die Hauptdatei: diese hier schreibt ab jetzt unter dem genannten Namen. */
    private val ownName: (String) -> Unit,
    /** Der Ordner gehört jetzt zu dieser Installation; mit den Namen der beiseitegelegten Sicherungen. */
    private val adopted: (List<String>) -> Unit,
) {
    /** null: keine Kennung darin (ältere Fassung, halbe Datei). Nicht lesbar wirft: das heißt nicht „gehört niemandem“. */
    private fun deviceOf(doc: BackupDir.Doc): String? =
        deviceIn(dir.head(doc) ?: error("read"))

    private fun whole(doc: BackupDir.Doc) = Store.parseBackup(dir.read(doc) ?: error("read")) != null

    /**
     * [adopt]: erstes Schreiben in diesen Ordner; eine vorgefundene Sicherung wird beiseitegelegt. Schreibt danach eine andere Installation
     * (zweites Gerät) in die Hauptdatei, schreibt diese hier in eine eigene Datei ([own]), statt jene zu ersetzen oder bei jedem Mal beiseitezulegen.
     * [keep]: der jetzige Stand kommt aus einer älteren Sicherung (Daten waren beschädigt); auch die eigene Datei im Ordner, vielleicht neuer, bleibt daneben erhalten.
     */
    fun save(bytes: ByteArray, own: String?, adopt: Boolean, keep: Boolean = false) {
        val name = own ?: MAIN
        val tmpName = name.removeSuffix(".json") + ".neu.json"
        val found = HashMap(dir.find(setOf(name, tmpName)))
        // Auch die neue Datei: scheiterte beim anderen Gerät nur das Umbenennen, ist sie dessen einzige Sicherung
        // Ist sie nicht lesbar (etwa der Platzhalter eines Cloud-Anbieters), hält das nicht für immer auf: neben einer heilen Hauptdatei
        // darf sie überschrieben werden, sonst ist sie vielleicht die einzige Sicherung des anderen Geräts und wird nicht angefasst
        fun foreign(n: String): Boolean {
            val doc = found[n] ?: return false
            val by = runCatching { deviceOf(doc) }.getOrElse { if (n != tmpName) throw it; return found[name]?.let(::whole) != true }
            return by != null && by != device
        }
        if (own == null && !adopt && (foreign(name) || foreign(tmpName))) {
            val mine = "Gimbo-Home-Sicherung-" + device.take(8) + ".json"
            ownName(mine)
            return save(bytes, mine, false, keep)
        }
        val asides = ArrayList<String>()
        val mainWhole = keep && found[name]?.let { runCatching { whole(it) }.getOrDefault(false) } == true
        if (adopt || keep) for (n in listOf(name, tmpName)) {
            val doc = found[n] ?: continue
            // Von diesem Gerät geschrieben (Ordner A → B → A): keine fremde Sicherung, nichts beiseitelegen
            if (!keep && runCatching { deviceOf(doc) }.getOrNull() == device) continue
            // Enthält sie genau diesen Stand (Daten beschädigt, Speicher weiter voll: jeder Start lädt dieselbe Sicherung), geht nichts verloren
            if (keep && runCatching { sameState(dir.read(doc) ?: "", bytes.decodeToString()) }.getOrDefault(false)) continue
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())
            val aside = "Gimbo-Home-Sicherung-" + stamp + (if (n == tmpName) "-neu" else "") + ".json"
            // Umbenennen, sonst kopieren; geht beides nicht, lieber gar nicht sichern als die Datei zu ersetzen
            if (doc.canRename && runCatching { dir.rename(doc, aside) }.getOrNull() != null) found.remove(n)
            else {
                val text = runCatching { dir.read(doc) }.getOrNull()
                // Neue Datei nicht lesbar (Platzhalter eines Cloud-Anbieters), die Hauptdatei war heil und liegt schon daneben: nicht daran hängenbleiben
                if (text == null && n == tmpName && mainWhole) continue
                if (text == null) error("read")
                val copy = dir.create(aside)
                // Gescheitert: keine leere Datei zurücklassen, der nächste Versuch legt wieder eine an
                runCatching { dir.write(copy, text.toByteArray()) }.onFailure { runCatching { dir.delete(copy) }; throw it }
            }
            asides += aside
        }
        // Gleich jetzt als eigen merken und melden: scheitert das Schreiben danach, legt der nächste Versuch keine weitere Kopie an
        if (adopt || keep) adopted(asides)
        var old = found[name]
        var leftover = found[tmpName]
        // Vom letzten Mal liegt nur die neue Datei (dort scheiterte das Umbenennen): erst zur Hauptdatei machen, nie leeren
        if (old == null && leftover != null && leftover.canRename)
            runCatching { dir.rename(leftover!!, name) }.getOrNull()?.let { old = it; leftover = null }
        // Nur eine lesbare, vollständige Sicherung zählt als heil; eine halb geschriebene (Abbruch beim Schreiben) wird zur Arbeitsdatei
        // Lässt sie sich gerade nicht lesen, entscheidet die Hauptdatei: ist die heil, darf in die neue geschrieben werden, sonst nicht
        val broken = leftover?.takeUnless { l -> runCatching { whole(l) }.getOrElse { old?.let { !whole(it) } ?: true } }
        val only = leftover.takeIf { broken == null }
        if (only != null) {
            // Die liegengebliebene neue Datei ist vollständig und vielleicht die einzige heile Kopie (die Hauptdatei fehlt
            // oder ist halb überschrieben): nie hineinschreiben. Die Hauptdatei schreiben, erst wenn sie ganz ist, die andere entfernen
            val made = old == null
            val main = old ?: dir.create(name)
            val failed = runCatching { dir.write(main, bytes) }.exceptionOrNull()
            if (failed != null) { if (made) runCatching { dir.delete(main) }; throw failed }
            // Kann der Anbieter nicht löschen, die Datei wenigstens auffrischen, damit sie keinen alten Stand behält
            if (!runCatching { dir.delete(only) }.getOrDefault(false)) runCatching { dir.write(only, bytes) }
            return
        }
        val made = broken ?: dir.create(tmpName)
        val failed = runCatching { dir.write(made, bytes) }.exceptionOrNull()
        if (failed != null) { runCatching { dir.delete(made) }; throw failed }
        // Fähigkeiten der neuen Datei erst jetzt abfragen (eben angelegt: nicht in der Liste)
        val tmp = dir.refresh(made)
        val prev = old
        if (tmp.canRename && (prev == null || (prev.canDelete && runCatching { dir.delete(prev) }.getOrDefault(false)))) {
            // Scheitert nur das Umbenennen, liegt die ganze Sicherung in der neuen Datei und wird beim nächsten Mal übernommen
            dir.rename(tmp, name) ?: error("renameDocument")
            return
        }
        // Ohne Umbenennen: der Platz hat eben gereicht, also die alte Datei überschreiben und die neue wieder entfernen
        dir.write(prev ?: dir.create(name), bytes)
        runCatching { dir.delete(tmp) }
    }

    /** Gleiche Einstellungen und Einträge und kein eigenes Symbol-Bild, das nur die alte hat; Zeit und Version zählen nicht. */
    private fun sameState(old: String, new: String): Boolean {
        val a = Store.parseBackup(old) ?: return false
        return a == Store.parseBackup(new) && Store.imagesFrom(new).keys.containsAll(Store.imagesFrom(old).keys)
    }

    companion object { const val MAIN = "Gimbo-Home-Sicherung.json" }
}

/** Der Ordner über die Dateiauswahl von Android (Speicher, Karte, Cloud-Anbieter). */
internal class SafDir(ctx: Context, folder: String) : BackupDir {
    private val cr = ctx.contentResolver
    private val tree = Uri.parse(folder)
    private val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private fun doc(uri: Uri, flags: Int) = BackupDir.Doc(uri.toString(),
        canRename = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0, canDelete = flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0)
    private val BackupDir.Doc.uri get() = Uri.parse(id)

    override fun find(names: Set<String>): Map<String, BackupDir.Doc> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_FLAGS)
        val out = HashMap<String, BackupDir.Doc>()
        // Keine Antwort (Anbieter abgestürzt) ist kein leerer Ordner: sonst entstünde neben der vorhandenen Sicherung eine zweite
        (cr.query(children, cols, null, null, null) ?: error("query")).use { c ->
            while (c.moveToNext()) {
                val n = c.getString(1)
                if (n in names) out[n] = doc(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getInt(2))
            }
        }
        return out
    }

    override fun create(name: String) = doc(DocumentsContract.createDocument(cr, parent, "application/json", name) ?: error("createDocument"), 0)
    override fun refresh(doc: BackupDir.Doc) = doc(doc.uri,
        cr.query(doc.uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c -> if (c.moveToFirst()) c.getInt(0) else 0 } ?: 0)
    override fun rename(doc: BackupDir.Doc, name: String) = DocumentsContract.renameDocument(cr, doc.uri, name)?.let { BackupDir.Doc(it.toString(), doc.canRename, doc.canDelete) }
    override fun delete(doc: BackupDir.Doc) = DocumentsContract.deleteDocument(cr, doc.uri)
    override fun write(doc: BackupDir.Doc, bytes: ByteArray) = cr.openOutputStream(doc.uri, "wt")?.use { it.write(bytes) } ?: error("openOutputStream")

    override fun read(doc: BackupDir.Doc): String? = cr.openInputStream(doc.uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() <= Store.MAX_FILE) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        if (out.size() > Store.MAX_FILE) null else out.toByteArray().decodeToString()
    }

    override fun head(doc: BackupDir.Doc): String? = cr.openInputStream(doc.uri)?.use { input ->
        val b = ByteArray(2048)
        var n = 0
        while (n < b.size) { val r = input.read(b, n, b.size - n); if (r < 0) break; n += r }
        String(b, 0, n)
    }
}

/** Kennung des Geräts aus dem Anfang einer Sicherung (geschrieben in [Store.backupJson]). */
internal fun deviceIn(head: String): String? = Regex("\"device\"\\s*:\\s*\"([0-9a-f-]{8,64})\"").find(head)?.groupValues?.get(1)
