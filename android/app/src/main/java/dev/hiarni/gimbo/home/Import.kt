package dev.hiarni.gimbo.home

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Launcher-Sicherung (ZIP mit Datenbank), Layout-Export (JSON) oder Launcher3-Datenbank (Tabelle „favorites“); nur lesen, Unpassendes fällt weg und wird gezählt. */
object LauncherImport {
    /** Spalten der Tabelle favorites, die der Umzug liest (keine Bilder). */
    private val FAVORITE_COLUMNS = listOf("_id", "title", "intent", "container", "screen", "cellX", "cellY", "spanX", "spanY", "itemType", "appWidgetProvider", "profileId", "rank")
    private val TEXT_COLUMNS = setOf("title", "intent", "appWidgetProvider")

    /** Eine Zeile der Tabelle „favorites“ (Launcher3-Aufbau). */
    data class Row(
        val id: Long, val title: String?, val intent: String?, val container: Long, val screen: Long,
        val x: Int, val y: Int, val w: Int, val h: Int, val type: Int, val provider: String?, val profile: Long?, val rank: Int,
    )

    data class Result(
        val items: List<Item>, val cols: Int, val rows: Int, val subgrid: Boolean, val dockSlots: Int, val skipped: Int,
        /** Die Datei nennt Spalten und Reihen selbst. */
        val namesCols: Boolean = false, val namesRows: Boolean = false,
    ) {
        /** Nennt die Datei kein Raster und reichen ihre Symbole nur bis in die dritte Spalte oder Reihe, sagt das nichts: dann das jetzige behalten. */
        fun keeping(s: Settings) = copy(cols = if (cols <= 3 && !namesCols) maxOf(cols, s.cols) else cols, rows = if (rows <= 3 && !namesRows) maxOf(rows, s.rows) else rows)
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
            if (n > 0) { total += n; if (total > MAX_UNZIPPED) throw java.util.zip.ZipException("zu groß") }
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
    /** Paket des Quell-Launchers: seine eigenen Einträge (Aktionen, Widgets) gibt es nur dort. */
    private const val SOURCE = "com.teslacoilsw.launcher"
    private const val MAX_JSON = 4 * 1024 * 1024

    /** [resolve] liefert zu (Paket, Klasse oder null, Profil) die startbare Klasse oder null, wenn nicht installiert; [me] = eigenes Profil. */
    /** [widget] prüft (Paket, Klasse, Profil) gegen die installierten Widget-Anbieter; ohne ihn genügt, dass das Paket eine App hat. */
    /** [guess]: Halbraster aus der Ausdehnung schließen (Datenbank); ein Export führt ganze Zellen, dort nie. */
    fun convert(rows: List<Row>, me: Long, screens: Map<Long, Int>? = null, half: Boolean = false,
                widget: ((String, String, Long) -> Boolean)? = null, guess: Boolean = true, others: Collection<Long> = emptyList(), resolve: (String, String?, Long) -> String?): Result? {
        if (rows.isEmpty()) return null
        var skipped = 0
        var next = 1L
        val out = mutableListOf<Item>()
        // Seiten: nach der Reihenfolge der Bildschirme (eigene Tabelle, sonst aufsteigende IDs)
        // Profilnummern des alten Geräts auf die hiesigen ([others]: weitere Profile hier)
        val users = userMap(rows.groupingBy { it.profile ?: me }.eachCount(), me, others)
        fun user(r: Row) = r.profile?.let { users[it] ?: it } ?: me
        val desktopScreens = rows.filter { it.container == L_DESKTOP }.map { it.screen }.distinct()
            .sortedWith(compareBy({ screens?.get(it) ?: Int.MAX_VALUE }, { it }))
        // Mehr Seiten als erlaubt: der Überhang zählt als nicht übernommen (die Apps bleiben in der Übersicht)
        val pageOf = desktopScreens.take(Settings.MAX_PAGES).mapIndexed { i, s -> s to i }.toMap()
        // Dock: Launcher3 führt den Platz als Rang in screen (= cellX), andere den Platz in cellX und die Dock-Seite in screen
        val allSeat = rows.filter { it.container == L_HOTSEAT }
        // Erkennbar daran, dass sich mehrere Einträge eine Dock-Seite teilen (bei Launcher3 hat jeder Platz seinen Rang), oder an einem
        // Platz, der weder Rang noch 0 ist (Launcher3 führt cellX gleich dem Rang, beim senkrechten Dock 0): so auch bei nur einem Symbol
        val paged = (allSeat.map { it.screen }.distinct().size < allSeat.size && allSeat.any { it.screen != it.x.toLong() }) ||
            allSeat.any { it.x != 0 && it.screen != it.x.toLong() }
        val firstSeat = allSeat.minOfOrNull { it.screen } ?: 0L
        val hotseat = (if (paged) allSeat.filter { it.screen == firstSeat } else allSeat).sortedWith(compareBy({ it.screen }, { it.x }))
        val slotOf = HashMap<Long, Int>()
        val ranks = hotseat.map { if (paged) it.x.toLong() else it.screen }
        val gapless = ranks.any { it < 0 || it > 6 } || ranks.distinct().size != ranks.size
        hotseat.forEachIndexed { i, r -> slotOf[r.id] = if (gapless) i else ranks[i].toInt() }

        fun place(r: Row): Triple<Long, Int, Pair<Int, Int>>? = when (r.container) {
            L_DESKTOP -> pageOf[r.screen]?.let { Triple(DESKTOP, it, r.x.coerceAtLeast(0) to r.y.coerceAtLeast(0)) }
            L_HOTSEAT -> slotOf[r.id]?.let { Triple(DOCK, 0, it to 0) }
            else -> null
        }

        fun leaf(r: Row, container: Long, page: Int, x: Int, y: Int): Item? {
            val user = user(r)
            val (pkg, cls, sc) = parseIntent(r.intent)
            // Verknüpfung des Quell-Launchers zur App-Übersicht
            if (r.intent?.contains("S.LAUNCHER_ACTION=APP_DRAWER") == true) return Item(next++, Kind.ACTION, container, page, x, y, shortcut = Action.DRAWER)
            return when (r.type) {
                T_APP, T_SHORTCUT -> {
                    if (pkg == null || !NAME.matches(pkg) || pkg == SOURCE) return null
                    val found = resolve(pkg, cls, user) ?: return null
                    // Alte Verknüpfung auf eine bestimmte Seite einer App (z. B. WLAN-Einstellungen): nur übernehmen, wenn es genau diese gibt,
                    // sonst öffnete das Symbol unter diesem Namen etwas anderes
                    if (r.type == T_SHORTCUT && found != cls) return null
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
            val (c, page, pos) = place(r) ?: run { skipped++; null } ?: continue
            val (x, y) = pos
            when (r.type) {
                T_FOLDER -> {
                    val kids = (byFolder[r.id] ?: emptyList()).sortedWith(compareBy({ it.rank }, { it.y }, { it.x }))
                    val all = kids.mapNotNull { k -> leaf(k, 0, 0, 0, 0).also { if (it == null) skipped++ } }
                    // Aktionen gehören nicht in Ordner (sie fielen beim nächsten Laden weg): neben den Ordner, den Platz sucht das Ausrichten
                    val (allActs, allMade) = all.partition { it.kind == Kind.ACTION }
                    // Nicht über die Höchstzahl (der Rest fiele beim nächsten Laden still weg): der Ordner zählt mit
                    val made = allMade.take((Layout.MAX_ITEMS - out.size - 1).coerceAtLeast(0))
                    val acts = allActs.take((Layout.MAX_ITEMS - out.size - 1 - made.size).coerceAtLeast(0))
                    skipped += allMade.size - made.size + allActs.size - acts.size
                    when (made.size) {
                        0 -> Unit
                        1 -> out += made[0].copy(container = c, page = page, x = x, y = y)
                        else -> {
                            val folder = Item(next++, Kind.FOLDER, c, page, x, y, label = r.title?.take(100)?.ifBlank { null })
                            out += folder
                            made.forEachIndexed { i, k -> out += k.copy(container = folder.id, x = i) }
                        }
                    }
                    acts.forEach { a -> out += a.copy(container = c, page = page, x = x, y = y) }
                }
                T_WIDGET -> {
                    val cn = r.provider?.split('/')
                    // Eigene Widgets des Quell-Launchers („#custom-widget-0“, Suchleiste) gibt es nur dort
                    if (c != DESKTOP || cn == null || cn.size != 2 || !NAME.matches(cn[0]) || cn[0] == SOURCE || cn[1].startsWith('#')) { skipped++; continue }
                    val cls = if (cn[1].startsWith('.')) cn[0] + cn[1] else cn[1]
                    // Auch Anbieter ohne Startsymbol (reine Widget-Pakete) zählen
                    val there = widget?.invoke(cn[0], cls, user(r)) ?: (resolve(cn[0], null, user(r)) != null)
                    if (!there) { skipped++; continue }
                    out += Item(next++, Kind.WIDGET, DESKTOP, page, x, y, r.w.coerceIn(1, 24), r.h.coerceIn(1, 24), pkg = cn[0], cls = cls,
                        user = user(r), widget = -1)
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
        val sub = half || (guess && (maxX > 8 || maxY > 10))
        // Im Halbraster belegt ein Symbol 2 × 2 halbe Zellen; mit 1 gezählt fehlte dem Raster die letzte Spalte oder Reihe
        fun end(at: (Item) -> Int, span: (Item) -> Int) = (desk.maxOfOrNull { at(it) + if (it.kind == Kind.WIDGET) span(it) else 2 } ?: 0).let { (it + 1) / 2 }
        val cols = (if (sub) end({ it.x }, { it.w }) else maxX).coerceIn(3, 8)
        val rowsN = (if (sub) end({ it.y }, { it.h }) else maxY).coerceIn(3, 10)
        val dock = out.filter { it.inDock }.maxOfOrNull { it.x + 1 } ?: 0
        return Result(out, cols, rowsN, sub, dock.coerceIn(3, 7), skipped)
    }

    /**
     * Layout-Export (`{"kind":"home",…}`): wird in Zeilen wie aus der Datenbank übersetzt. Vertrauensgrenze wie dort;
     * Arbeitsprofil und unbekannte Inhalte fallen weg und werden gezählt.
     */
    fun fromHomeJson(text: String, me: Long, widget: ((String, String, Long) -> Boolean)? = null, resolve: (String, String?, Long) -> String?): Result? = runCatching {
        if (text.length > MAX_JSON) return null
        val o = org.json.JSONObject(text)
        if (o.optString("kind") != "home") return null
        val list = o.optJSONArray("items") ?: return null
        val rows = mutableListOf<Row>()
        var skipped = 0
        var id = 1L
        fun num(p: org.json.JSONObject, vararg keys: String, d: Double) = keys.firstOrNull { p.has(it) }?.let { p.optDouble(it, d) } ?: d
        fun intent(app: org.json.JSONObject?): String? {
            val cn = app?.optString("component").orEmpty()
            if (app == null || '/' !in cn || app.optString("profile", "personal") != "personal") return null
            return "#Intent;component=$cn;end"
        }
        val raw = mutableListOf<Pair<Row, DoubleArray>>()
        for (i in 0 until minOf(list.length(), Layout.MAX_ITEMS)) {
            val e = list.optJSONObject(i) ?: continue
            val p = e.optJSONObject("placement") ?: run { skipped++; null } ?: continue
            val c = e.optJSONObject("content") ?: run { skipped++; null } ?: continue
            val dock = p.optString("kind") == "dock"
            val container = if (dock) L_HOTSEAT else L_DESKTOP
            // Dock: der Platz steht wie bei Launcher3 als Rang in screen (die Spalte), unabhängig vom Halbraster
            val page = if (dock) num(p, "column", "x", d = 0.0).toLong().coerceIn(0, 50) else p.optInt("page", 0).coerceIn(0, 50).toLong()
            val pos = doubleArrayOf(num(p, "column", "x", d = 0.0), if (dock) 0.0 else num(p, "row", "y", d = 0.0),
                num(p, "columnSpan", "spanX", "width", d = 1.0), num(p, "rowSpan", "spanY", "height", d = 1.0))
            val rowId = id++
            when (c.optString("kind")) {
                "app" -> intent(c.optJSONObject("app"))?.let { raw += Row(rowId, null, it, container, page, 0, 0, 1, 1, T_APP, null, null, 0) to pos } ?: skipped++
                "folder" -> {
                    val apps = c.optJSONArray("apps") ?: org.json.JSONArray()
                    raw += Row(rowId, c.optString("title").take(100), null, container, page, 0, 0, 1, 1, T_FOLDER, null, null, 0) to pos
                    for (k in 0 until minOf(apps.length(), 500)) {
                        val it = intent(apps.optJSONObject(k)) ?: run { skipped++; null } ?: continue
                        rows += Row(id++, null, it, rowId, 0, 0, 0, 1, 1, T_APP, null, null, k)
                    }
                }
                "widget" -> {
                    val prov = c.optString("provider").ifEmpty { c.optJSONObject("widget")?.optString("provider").orEmpty() }
                    raw += Row(rowId, null, null, container, page, 0, 0, 1, 1, T_WIDGET, prov.ifEmpty { null }, null, 0) to pos
                }
                else -> skipped++
            }
        }
        val (half, placed) = scaled(raw)
        val r = convert(rows + placed, me, null, half, widget, guess = false, resolve = resolve) ?: return null
        // Raster und Dock-Breite stehen im Export; sonst gilt, was convert aus den Plätzen schließt
        val cols = o.optInt("columns", 0).takeIf { it in 3..8 && it >= r.cols }
        val rowsN = o.optInt("rows", 0).takeIf { it in 3..10 && it >= r.rows }
        val dockSlots = o.optInt("dockColumns", 0).takeIf { it in 3..7 && it >= r.dockSlots } ?: r.dockSlots
        r.copy(cols = cols ?: r.cols, rows = rowsN ?: r.rows, dockSlots = dockSlots, skipped = r.skipped + skipped, namesCols = cols != null, namesRows = rowsN != null)
    }.getOrNull()

    /** Plätze aus Kommazahlen [x, y, w, h]: steht irgendwo eine halbe Zelle (1.5), zählt alles in halben Zellen. */
    internal fun scaled(raw: List<Pair<Row, DoubleArray>>): Pair<Boolean, List<Row>> {
        // Halbe Zellen zählen nur auf den Seiten: das Dock hat ganze Plätze
        val half = raw.any { (r, v) -> r.container != L_HOTSEAT && v.any { d -> d % 1.0 != 0.0 } }
        return half to raw.map { (r, v) ->
            val f = if (half && r.container != L_HOTSEAT) 2.0 else 1.0
            r.copy(x = (v[0] * f).toInt().coerceIn(0, 50), y = (v[1] * f).toInt().coerceIn(0, 50),
                w = (v[2] * f).toInt().coerceIn(1, 24), h = (v[3] * f).toInt().coerceIn(1, 24))
        }
    }

    /** Gibt es diesen Widget-Anbieter (Paket, Klasse, Profil)? Auch reine Widget-Pakete ohne Startsymbol zählen. */
    private fun widgetThere(): (String, String, Long) -> Boolean {
        val providers = runCatching { Widgets.providers().map { "${it.provider.packageName}/${it.provider.className}#${Apps.serial(it.profile)}" }.toSet() }.getOrDefault(emptySet())
        return { p, c, u -> "$p/$c#$u" in providers }
    }

    /** Startbare Klasse einer installierten App (die gesuchte, sonst die erste des Pakets) oder null. */
    private fun installed(): (String, String?, Long) -> String? {
        // Gleich nach einem Neustart des Prozesses (Android beendete Gimbo während der Dateiauswahl) läuft der erste App-Scan noch:
        // kurz warten, sonst fände der Umzug keine einzige App. Läuft im Hintergrund.
        var waited = 0
        while (Apps.list.value.isEmpty() && waited < 5000) { Thread.sleep(100); waited += 100 }
        val apps = Apps.list.value
        return { pkg, cls, user ->
            val mine = apps.filter { it.pkg == pkg && it.serial == user }
            (mine.firstOrNull { it.cls == cls } ?: mine.firstOrNull())?.cls
        }
    }

    /** Reste abgebrochener Umzüge (bis 160 MB, etwa wenn Android die App beim Entpacken beendet); laufende sind jünger als eine Stunde. */
    fun cleanup(ctx: Context) {
        val old = System.currentTimeMillis() - 3600_000L
        ctx.cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith("import") && f.lastModified() < old }?.forEach { it.deleteRecursively() }
    }

    /** ZIP, Datenbank oder JSON-Export; im Hintergrund aufrufen, null = nichts Brauchbares gefunden. */
    /** Die Datei selbst ließ sich nicht öffnen (etwa aus der Cloud ohne Netz): sagt nichts darüber, ob ihr Inhalt passt. */
    class Unreadable : Exception()

    @Throws(Unreadable::class)
    fun read(ctx: Context, uri: Uri): Result? {
        // Eigener Ordner je Umzug: ein noch laufender früherer (Einstellungen verlassen, neu gewählt) löscht sonst diesen
        cleanup(ctx)
        val work = File(ctx.cacheDir, "import-" + java.util.UUID.randomUUID()).apply { mkdirs() }
        try {
            val dbs = mutableListOf<Pair<String, File>>()
            val head = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { input ->
                val b = ByteArray(16); var got = 0
                while (got < b.size) { val n = input.read(b, got, b.size - got); if (n < 0) break; got += n }
                b.copyOf(got)
            } }.getOrElse { throw Unreadable() }
            if (head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
                ctx.contentResolver.openInputStream(uri)?.use { raw -> dbs += unzipDbs(raw, work) }
            } else if (String(head, Charsets.ISO_8859_1).trimStart('\uFEFF', '\u00EF', '\u00BB', '\u00BF', ' ', '\n', '\r', '\t').startsWith("{")) {
                val text = ctx.contentResolver.openInputStream(uri)?.use { input ->
                    // readNBytes gibt es erst ab Android 13
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (out.size() <= MAX_JSON) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                    if (out.size() > MAX_JSON) null else out.toByteArray().decodeToString().removePrefix("\uFEFF")
                } ?: return null
                return fromHomeJson(text, Apps.serial(Apps.myUser), widgetThere(), installed())?.keeping(Store.settings.value)
            } else if (String(head, Charsets.ISO_8859_1).startsWith("SQLite format 3")) {
                val f = File(work, "db0.db")
                if (ctx.contentResolver.openInputStream(uri)?.use { copy(it, f) } == true) dbs += "launcher.db" to f
            }
            // Die Datenbank mit „launcher“ im Namen zuerst prüfen; eine beschädigte hält die anderen nicht auf
            for ((_, f) in dbs.sortedBy { if ("launcher" in it.first) 0 else 1 }) runCatching { readDb(f) }.getOrNull()?.let { return it }
            return null
        } catch (e: Unreadable) {
            throw e
        } catch (e: java.util.zip.ZipException) {
            return null
        } catch (e: java.io.IOException) {
            throw Unreadable() // mitten im Lesen abgebrochen
        } catch (e: Exception) {
            return null
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Vertrauensgrenze: höchstens 5 Datenbanken zu je [MAX_DB], [MAX_ENTRIES] Einträge und [MAX_UNZIPPED] entpackt,
     * sonst IOException. Dateinamen immer db<n>.db, nie ein Pfad aus dem Archiv.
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
            // Wie bei favorites: nur echte Spalten (berechnete fehlen in table_info) und begrenzt, sonst füllte eine fremde Datei den Speicher
            val screenCols = if ("workspaceScreens" in tables) runCatching {
                db.rawQuery("PRAGMA table_info(workspaceScreens)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
            }.getOrDefault(emptySet()) else emptySet()
            val screens: Map<Long, Int>? = if ("_id" in screenCols && "screenRank" in screenCols) runCatching<Map<Long, Int>?> {
                db.rawQuery("SELECT _id, screenRank FROM workspaceScreens ORDER BY screenRank LIMIT ${Layout.MAX_ITEMS}", null).use { c ->
                    val id = c.getColumnIndex("_id")
                    val rank = c.getColumnIndex("screenRank")
                    if (id < 0 || rank < 0) null else buildMap<Long, Int> { while (c.moveToNext()) put(c.getLong(id), c.getInt(rank)) }
                }
            }.getOrNull() else null
            // Nur gebrauchte Spalten, Texte gekürzt: die Bildspalte oder eine riesige Zeile ließe sonst den ganzen Umzug scheitern
            val have = db.rawQuery("PRAGMA table_info(favorites)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
            val select = FAVORITE_COLUMNS.filter { it in have }.joinToString { if (it in TEXT_COLUMNS) "substr(\"$it\", 1, 2048) AS \"$it\"" else "\"$it\"" }
            if (select.isEmpty()) return null
            val rows = db.rawQuery("SELECT $select FROM favorites LIMIT ${Layout.MAX_ITEMS}", null).use { c ->
                fun col(n: String) = c.getColumnIndex(n)
                val iId = col("_id"); val iTitle = col("title"); val iIntent = col("intent"); val iCont = col("container")
                val iScreen = col("screen"); val iX = col("cellX"); val iY = col("cellY"); val iW = col("spanX"); val iH = col("spanY")
                val iType = col("itemType"); val iProv = col("appWidgetProvider"); val iProf = col("profileId"); val iRank = col("rank")
                if (iId < 0 || iCont < 0 || iType < 0) return null
                fun int(i: Int, d: Int) = if (i < 0 || c.isNull(i)) d else c.getInt(i)
                fun num(i: Int, d: Double) = if (i < 0 || c.isNull(i)) d else c.getDouble(i)
                fun str(i: Int) = if (i < 0 || c.isNull(i)) null else c.getString(i)?.take(2048)
                buildList {
                    while (c.moveToNext()) add(Row(
                        c.getLong(iId), str(iTitle), str(iIntent), c.getLong(iCont), if (iScreen < 0) 0 else c.getLong(iScreen),
                        0, 0, 1, 1, int(iType, -1), str(iProv),
                        // -1 steht bei manchen Launchern für das eigene Profil
                        if (iProf < 0 || c.isNull(iProf) || c.getLong(iProf) < 0) null else c.getLong(iProf), int(iRank, 0),
                    ) to doubleArrayOf(num(iX, 0.0), num(iY, 0.0), num(iW, 1.0), num(iH, 1.0)))
                }
            }.let(::scaled)
            return convert(rows.second, Apps.serial(Apps.myUser), screens, rows.first, widgetThere(), others = Spaces.others().map(Apps::serial), resolve = installed())?.keeping(Store.settings.value)
        }
    }
}
