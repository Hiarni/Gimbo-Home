package dev.hiarni.gimbo.home

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Startbildschirm aus einem anderen Launcher übernehmen: Nova-Sicherung (.novabackup, ein ZIP mit der Datenbank) oder eine
 * Launcher3-Datenbank (Tabelle „favorites“, wie bei Pixel, Lawnchair, Niagara-Exporten u. a.). Nur lesen, alles prüfen,
 * nach bestem Wissen: was nicht passt (fehlende App, alte Verknüpfungsart), fällt weg und wird gezählt.
 */
object LauncherImport {
    /** Eine Zeile der Tabelle „favorites“ (Launcher3-Aufbau). */
    data class Row(
        val id: Long, val title: String?, val intent: String?, val container: Long, val screen: Long,
        val x: Int, val y: Int, val w: Int, val h: Int, val type: Int, val provider: String?, val profile: Long?, val rank: Int,
    )

    data class Result(
        val items: List<Item>, val cols: Int, val rows: Int, val subgrid: Boolean, val dockSlots: Int, val skipped: Int,
    ) {
        val apps get() = items.count { it.kind == Kind.APP }
        val folders get() = items.count { it.kind == Kind.FOLDER }
        val widgets get() = items.count { it.kind == Kind.WIDGET }
        val shortcuts get() = items.count { it.kind == Kind.SHORTCUT }
    }

    private const val L_DESKTOP = -100L
    private const val L_HOTSEAT = -101L
    private const val T_APP = 0
    private const val T_SHORTCUT = 1
    private const val T_FOLDER = 2
    private const val T_WIDGET = 4
    private const val T_DEEP = 6
    private const val MAX_DB = 32L * 1024 * 1024
    private const val MAX_ENTRIES = 500
    private const val MAX_UNZIPPED = 96L * 1024 * 1024

    /** Zählt alles, was entpackt wird, auch übersprungene Einträge (closeEntry liest über read). */
    private class LimitedZip(input: InputStream) : ZipInputStream(input) {
        private var total = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) { total += n; if (total > MAX_UNZIPPED) throw java.io.IOException("zu groß") }
            return n
        }
    }

    /** Teile einer Intent-URI („#Intent;component=a.b/.C;S.shortcut_id=x;end“) ohne Android lesen. */
    fun parseIntent(uri: String?): Triple<String?, String?, String?> {
        if (uri.isNullOrEmpty()) return Triple(null, null, null)
        val parts = uri.substringAfter("#Intent;", "").substringBefore(";end").split(';')
        fun value(key: String) = parts.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.let(::decode)
        var pkg = value("package")
        var cls: String? = null
        value("component")?.let { c ->
            val p = c.substringBefore('/')
            val k = c.substringAfter('/', "")
            if (p.isNotEmpty() && k.isNotEmpty()) { pkg = p; cls = if (k.startsWith('.')) p + k else k }
        }
        return Triple(pkg, cls, value("S.shortcut_id"))
    }

    private fun decode(s: String) = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private val NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")

    /**
     * Zeilen in Einträge umrechnen. [resolve] findet zur App (Paket, Klasse oder null, Profil) die startbare Aktivität
     * (Klasse) oder null, wenn sie hier nicht installiert ist. [me] = eigenes Profil.
     */
    fun convert(rows: List<Row>, me: Long, screens: Map<Long, Int>? = null, resolve: (String, String?, Long) -> String?): Result? {
        if (rows.isEmpty()) return null
        var skipped = 0
        var next = 1L
        val out = mutableListOf<Item>()
        // Seiten: nach der Reihenfolge der Bildschirme (eigene Tabelle, sonst aufsteigende IDs)
        val desktopScreens = rows.filter { it.container == L_DESKTOP }.map { it.screen }.distinct()
            .sortedWith(compareBy({ screens?.get(it) ?: Int.MAX_VALUE }, { it }))
        val pageOf = desktopScreens.mapIndexed { i, s -> s to i }.toMap()
        // Dock: Plätze nach Rang (screen), Lücken bleiben
        val hotseat = rows.filter { it.container == L_HOTSEAT }.sortedWith(compareBy({ it.screen }, { it.x }))
        val slotOf = HashMap<Long, Int>()
        val ranks = hotseat.map { it.screen }
        val gapless = ranks.any { it < 0 || it > 6 } || ranks.distinct().size != ranks.size
        hotseat.forEachIndexed { i, r -> slotOf[r.id] = if (gapless) i else r.screen.toInt() }

        fun place(r: Row): Triple<Long, Int, Pair<Int, Int>>? = when (r.container) {
            L_DESKTOP -> Triple(DESKTOP, pageOf[r.screen] ?: 0, r.x.coerceAtLeast(0) to r.y.coerceAtLeast(0))
            L_HOTSEAT -> Triple(DOCK, 0, (slotOf[r.id] ?: 0) to 0)
            else -> null
        }

        fun leaf(r: Row, container: Long, page: Int, x: Int, y: Int): Item? {
            val user = r.profile ?: me
            val (pkg, cls, sc) = parseIntent(r.intent)
            return when (r.type) {
                T_APP, T_SHORTCUT -> {
                    if (pkg == null || !NAME.matches(pkg)) return null
                    val found = resolve(pkg, cls, user) ?: return null
                    Item(next++, Kind.APP, container, page, x, y, pkg = pkg, cls = found, user = user,
                        label = r.title?.take(100)?.takeIf { r.type == T_SHORTCUT })
                }
                T_DEEP -> {
                    if (pkg == null || !NAME.matches(pkg) || sc.isNullOrEmpty() || sc.length > 512) return null
                    if (resolve(pkg, null, user) == null) return null
                    Item(next++, Kind.SHORTCUT, container, page, x, y, pkg = pkg, shortcut = sc, user = user, label = r.title?.take(100))
                }
                else -> null
            }
        }

        val byFolder = rows.filter { it.container >= 0 }.groupBy { it.container }
        for (r in rows.filter { it.container == L_DESKTOP || it.container == L_HOTSEAT }) {
            val (c, page, pos) = place(r) ?: continue
            val (x, y) = pos
            when (r.type) {
                T_FOLDER -> {
                    val kids = (byFolder[r.id] ?: emptyList()).sortedWith(compareBy({ it.rank }, { it.y }, { it.x }))
                    val made = kids.mapNotNull { k -> leaf(k, 0, 0, 0, 0).also { if (it == null) skipped++ } }
                    when (made.size) {
                        0 -> Unit
                        1 -> out += made[0].copy(container = c, page = page, x = x, y = y)
                        else -> {
                            val folder = Item(next++, Kind.FOLDER, c, page, x, y, label = r.title?.take(100)?.ifBlank { null })
                            out += folder
                            made.forEachIndexed { i, k -> out += k.copy(container = folder.id, x = i) }
                        }
                    }
                }
                T_WIDGET -> {
                    val cn = r.provider?.split('/')
                    if (c != DESKTOP || cn == null || cn.size != 2 || !NAME.matches(cn[0]) || resolve(cn[0], null, r.profile ?: me) == null) { skipped++; continue }
                    val cls = if (cn[1].startsWith('.')) cn[0] + cn[1] else cn[1]
                    out += Item(next++, Kind.WIDGET, DESKTOP, page, x, y, r.w.coerceIn(1, 24), r.h.coerceIn(1, 24), pkg = cn[0], cls = cls,
                        user = r.profile ?: me, widget = -1)
                }
                else -> out += leaf(r, c, page, x, y) ?: run { skipped++; null } ?: continue
            }
            if (out.size >= Layout.MAX_ITEMS) break
        }
        if (out.isEmpty()) return null
        // Raster aus der Ausdehnung; ist es breiter als 8 bzw. höher als 10, war es ein Halbraster
        val desk = out.filter { it.onDesktop }
        val maxX = desk.maxOfOrNull { it.x + it.w } ?: 0
        val maxY = desk.maxOfOrNull { it.y + it.h } ?: 0
        val sub = maxX > 8 || maxY > 10
        val cols = (if (sub) (maxX + 1) / 2 else maxX).coerceIn(3, 8)
        val rowsN = (if (sub) (maxY + 1) / 2 else maxY).coerceIn(3, 10)
        val dock = out.filter { it.inDock }.maxOfOrNull { it.x + 1 } ?: 0
        return Result(out, cols, rowsN, sub, dock.coerceIn(3, 7), skipped)
    }

    /** Datei lesen (ZIP oder Datenbank), im Hintergrund aufrufen. null = nichts Brauchbares gefunden. */
    fun read(ctx: Context, uri: Uri): Result? {
        val work = File(ctx.cacheDir, "import").apply { deleteRecursively(); mkdirs() }
        try {
            val dbs = mutableListOf<Pair<String, File>>()
            val head = ctx.contentResolver.openInputStream(uri)?.use { input ->
                val b = ByteArray(16); var got = 0
                while (got < b.size) { val n = input.read(b, got, b.size - got); if (n < 0) break; got += n }
                b.copyOf(got)
            } ?: return null
            if (head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
                ctx.contentResolver.openInputStream(uri)?.use { raw -> dbs += unzipDbs(raw, work) }
            } else if (String(head, Charsets.ISO_8859_1).startsWith("SQLite format 3")) {
                val f = File(work, "db0.db")
                if (ctx.contentResolver.openInputStream(uri)?.use { copy(it, f) } == true) dbs += "launcher.db" to f
            }
            // Die Datenbank mit „launcher“ im Namen zuerst prüfen
            for ((_, f) in dbs.sortedBy { if ("launcher" in it.first) 0 else 1 }) readDb(f)?.let { return it }
            return null
        } catch (e: Exception) {
            return null
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Datenbanken (*.db) aus einem ZIP nach [work] entpacken (Vertrauensgrenze: fremde Datei). Höchstens 5 Datenbanken
     * zu je [MAX_DB], [MAX_ENTRIES] Einträge und [MAX_UNZIPPED] entpackt; mehr wirft eine IOException. Die Dateien heißen
     * immer db<n>.db, ein Pfad aus dem Archiv wird nie benutzt.
     */
    internal fun unzipDbs(input: InputStream, work: File): List<Pair<String, File>> {
        val dbs = mutableListOf<Pair<String, File>>()
        LimitedZip(input).use { zip ->
            var n = 0
            while (true) {
                val e = zip.nextEntry ?: break
                if (++n > MAX_ENTRIES || dbs.size >= 5) break
                if (e.isDirectory || !e.name.substringAfterLast('/').endsWith(".db")) continue
                val f = File(work, "db${dbs.size}.db")
                if (copy(zip, f)) dbs += e.name.lowercase() to f
            }
        }
        return dbs
    }

    /** Höchstens [MAX_DB] kopieren; ist es mehr, die angefangene Datei (erst nach dem Schließen) wieder löschen. */
    private fun copy(input: InputStream, to: File): Boolean {
        var total = 0L
        val ok = to.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_DB) return@use false
                out.write(buf, 0, n)
            }
            true
        }
        if (!ok) to.delete()
        return ok
    }

    private fun readDb(f: File): Result? {
        val db = runCatching { SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY) }.getOrNull() ?: return null
        db.use {
            // Nur gewöhnliche Tabellen (keine virtuellen: weniger Angriffsfläche bei einer fremden Datei)
            val tables = db.rawQuery("SELECT name, sql FROM sqlite_master WHERE type='table'", null).use { c ->
                buildSet {
                    while (c.moveToNext()) {
                        val sql = c.getString(1)?.trim()?.uppercase() ?: continue
                        if (sql.startsWith("CREATE TABLE") && "VIRTUAL" !in sql) add(c.getString(0))
                    }
                }
            }
            if ("favorites" !in tables) return null
            val screens: Map<Long, Int>? = if ("workspaceScreens" in tables) runCatching<Map<Long, Int>?> {
                db.rawQuery("SELECT * FROM workspaceScreens", null).use { c ->
                    val id = c.getColumnIndex("_id")
                    val rank = c.getColumnIndex("screenRank")
                    if (id < 0 || rank < 0) null else buildMap<Long, Int> { while (c.moveToNext()) put(c.getLong(id), c.getInt(rank)) }
                }
            }.getOrNull() else null
            val rows = db.rawQuery("SELECT * FROM favorites LIMIT ${Layout.MAX_ITEMS}", null).use { c ->
                fun col(n: String) = c.getColumnIndex(n)
                val iId = col("_id"); val iTitle = col("title"); val iIntent = col("intent"); val iCont = col("container")
                val iScreen = col("screen"); val iX = col("cellX"); val iY = col("cellY"); val iW = col("spanX"); val iH = col("spanY")
                val iType = col("itemType"); val iProv = col("appWidgetProvider"); val iProf = col("profileId"); val iRank = col("rank")
                if (iId < 0 || iCont < 0 || iType < 0) return null
                fun int(i: Int, d: Int) = if (i < 0 || c.isNull(i)) d else c.getInt(i)
                fun str(i: Int) = if (i < 0 || c.isNull(i)) null else c.getString(i)?.take(2048)
                buildList {
                    while (c.moveToNext()) add(Row(
                        c.getLong(iId), str(iTitle), str(iIntent), c.getLong(iCont), if (iScreen < 0) 0 else c.getLong(iScreen),
                        int(iX, 0).coerceIn(0, 50), int(iY, 0).coerceIn(0, 50), int(iW, 1).coerceIn(1, 24), int(iH, 1).coerceIn(1, 24),
                        int(iType, -1), str(iProv), if (iProf < 0 || c.isNull(iProf)) null else c.getLong(iProf), int(iRank, 0),
                    ))
                }
            }
            val apps = Apps.list.value
            return convert(rows, Apps.serial(Apps.myUser), screens) { pkg, cls, user ->
                val mine = apps.filter { it.pkg == pkg && it.serial == user }
                (mine.firstOrNull { it.cls == cls } ?: mine.firstOrNull())?.cls
            }
        }
    }
}
