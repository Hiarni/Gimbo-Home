package dev.hiarni.gimbo.home

import org.json.JSONArray
import org.json.JSONObject

// Das Layout des Startbildschirms: eine flache Liste von Einträgen. Reine Logik ohne Android, darum in Unit-Tests prüfbar.

const val DESKTOP = -100L
const val DOCK = -101L

enum class Kind { APP, SHORTCUT, FOLDER, WIDGET, ACTION }

/**
 * Ein Eintrag auf dem Startbildschirm, im Dock oder in einem Ordner ([container] = Ordner-ID, [x] = Reihenfolge).
 * APP/WIDGET: [pkg]/[cls] = Aktivität bzw. Widget-Anbieter. SHORTCUT: [pkg] + [shortcut]. [user] = Seriennummer des Profils.
 * FOLDER: [label] = Name. ACTION: [shortcut] = Aktion aus [Action] (App-Schublade, Einstellungen …). WIDGET: [widget] = ID beim AppWidgetHost (-1 = muss neu eingerichtet werden, z. B. nach Wiederherstellung).
 */
data class Item(
    val id: Long,
    val kind: Kind,
    val container: Long = DESKTOP,
    val page: Int = 0,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 1,
    val h: Int = 1,
    val pkg: String = "",
    val cls: String = "",
    val user: Long = 0,
    val label: String? = null,
    val shortcut: String? = null,
    val widget: Int = -1,
    /** Eigenes Symbol für Verknüpfung oder Aktion ([CustomIcon]); bei Ordnern die Farbe als Hex „#RRGGBB“. */
    val icon: String? = null,
    /** Aktion beim Wischen nach oben auf diesem Symbol ([Action] oder „app:…“), sonst die Geste des Startbildschirms. */
    val swipe: String? = null,
    /** Nur Widgets: eigener Rand in dp (0–32), null = Vorgabe aus den Einstellungen. */
    val pad: Int? = null,
) {
    val onDesktop get() = container == DESKTOP
    val inDock get() = container == DOCK
    val inFolder get() = container >= 0
    /** Gleiche App, egal wo sie liegt (für Marken und Aufräumen). */
    val appKey get() = "$pkg/$cls#$user"
}

data class Grid(val cols: Int, val rows: Int)

/** Wohin ein gezogener Eintrag fällt. */
sealed interface Target {
    data class Cell(val page: Int, val x: Int, val y: Int) : Target
    data class Dock(val slot: Int) : Target
}

object Layout {
    val COLOR = Regex("#[0-9A-Fa-f]{6}")
    const val MAX_ITEMS = 2000

    fun overlaps(a: Item, x: Int, y: Int, w: Int, h: Int) = a.x < x + w && x < a.x + a.w && a.y < y + h && y < a.y + a.h

    fun pages(items: List<Item>) = (items.filter { it.onDesktop }.maxOfOrNull { it.page } ?: 0) + 1

    fun at(items: List<Item>, page: Int, x: Int, y: Int): Item? =
        items.firstOrNull { it.onDesktop && it.page == page && overlaps(it, x, y, 1, 1) }

    fun dockAt(items: List<Item>, slot: Int): Item? = items.firstOrNull { it.inDock && it.x == slot }

    fun children(items: List<Item>, folder: Long) = items.filter { it.container == folder }.sortedBy { it.x }

    fun fits(items: List<Item>, page: Int, x: Int, y: Int, w: Int, h: Int, grid: Grid, ignore: Long = Long.MIN_VALUE): Boolean {
        if (x < 0 || y < 0 || x + w > grid.cols || y + h > grid.rows) return false
        return items.none { it.id != ignore && it.onDesktop && it.page == page && overlaps(it, x, y, w, h) }
    }

    /** Der freie Platz für w × h, der (x, y) am nächsten liegt; null, wenn die Seite voll ist. */
    fun nearestFree(items: List<Item>, page: Int, x: Int, y: Int, w: Int, h: Int, grid: Grid, ignore: Long = Long.MIN_VALUE): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestD = Int.MAX_VALUE
        for (yy in 0..grid.rows - h) for (xx in 0..grid.cols - w) {
            if (!fits(items, page, xx, yy, w, h, grid, ignore)) continue
            val d = (xx - x) * (xx - x) + (yy - y) * (yy - y)
            if (d < bestD) { bestD = d; best = xx to yy }
        }
        return best
    }

    /** Erster freier Platz ab [fromPage] (Zeile für Zeile); passt nichts, eine neue Seite am Ende. */
    fun firstFree(items: List<Item>, w: Int, h: Int, grid: Grid, fromPage: Int = 0): Triple<Int, Int, Int> {
        val ww = w.coerceAtMost(grid.cols)
        val hh = h.coerceAtMost(grid.rows)
        val last = pages(items)
        for (p in fromPage until last) for (y in 0..grid.rows - hh) for (x in 0..grid.cols - ww) {
            if (fits(items, p, x, y, ww, hh, grid)) return Triple(p, x, y)
        }
        return Triple(maxOf(last, fromPage), 0, 0)
    }

    fun nextId(items: List<Item>) = (items.maxOfOrNull { it.id } ?: 0) + 1

    /**
     * Nimmt [id] aus dem Layout. Bleibt ein Ordner mit einem Eintrag zurück, tritt dieser an die Stelle des Ordners,
     * ein leerer Ordner verschwindet. Ein entfernter Ordner nimmt seinen Inhalt mit.
     */
    fun remove(items: List<Item>, id: Long): List<Item> {
        val item = items.firstOrNull { it.id == id } ?: return items
        var out = items.filter { it.id != id && it.container != id }
        if (item.inFolder) out = tidyFolder(out, item.container)
        return out
    }

    /** Nimmt nur [id] selbst heraus (zum Verschieben): ein Ordner behält seinen Inhalt. */
    private fun detach(items: List<Item>, id: Long): List<Item> {
        val item = items.firstOrNull { it.id == id } ?: return items
        val out = items.filter { it.id != id }
        return if (item.inFolder) tidyFolder(out, item.container) else out
    }

    private fun tidyFolder(items: List<Item>, folderId: Long): List<Item> {
        val folder = items.firstOrNull { it.id == folderId } ?: return items.filter { it.container != folderId }
        val kids = children(items, folderId)
        return when (kids.size) {
            0 -> items.filter { it.id != folderId }
            1 -> items.filter { it.id != folderId }.map {
                if (it.id == kids[0].id) it.copy(container = folder.container, page = folder.page, x = folder.x, y = folder.y) else it
            }
            else -> {
                // Reihenfolge lückenlos halten
                val order = kids.mapIndexed { i, k -> k.id to i }.toMap()
                items.map { k -> order[k.id]?.let { i -> k.copy(x = i) } ?: k }
            }
        }
    }

    /**
     * Legt [moving] (neu oder schon im Layout) bei [target] ab. App/Verknüpfung auf App/Verknüpfung = neuer Ordner,
     * auf einen Ordner = hinein. Ist der Platz sonst belegt, der nächste freie; ist die Seite voll, die erste freie Stelle.
     * Widgets gehen nicht ins Dock (dann bleibt alles, wie es war).
     */
    fun drop(items: List<Item>, moving: Item, target: Target, grid: Grid, dockSlots: Int): List<Item> {
        val existing = items.firstOrNull { it.id == moving.id }
        val icon = moving.kind == Kind.APP || moving.kind == Kind.SHORTCUT
        when (target) {
            is Target.Cell -> {
                if (existing != null && existing.onDesktop && existing.page == target.page && existing.x == target.x && existing.y == target.y) return items
                val occupant = if (moving.w == 1 && moving.h == 1) at(items, target.page, target.x, target.y)?.takeIf { it.id != moving.id } else null
                if (icon && occupant != null && occupant.kind != Kind.WIDGET && occupant.kind != Kind.ACTION) return merge(items, moving, occupant)
                val base = detach(items, moving.id)
                val w = moving.w.coerceAtMost(grid.cols)
                val h = moving.h.coerceAtMost(grid.rows)
                val x = target.x.coerceIn(0, grid.cols - w)
                val y = target.y.coerceIn(0, grid.rows - h)
                val spot = if (fits(base, target.page, x, y, w, h, grid)) x to y else nearestFree(base, target.page, x, y, w, h, grid)
                val placed = if (spot != null) moving.copy(container = DESKTOP, page = target.page, x = spot.first, y = spot.second, w = w, h = h)
                else firstFree(base, w, h, grid, target.page).let { (p, xx, yy) -> moving.copy(container = DESKTOP, page = p, x = xx, y = yy, w = w, h = h) }
                return base + placed
            }
            is Target.Dock -> {
                if (moving.kind == Kind.WIDGET || target.slot !in 0 until dockSlots) return items
                if (existing != null && existing.inDock && existing.x == target.slot) return items
                val occupant = dockAt(items, target.slot)?.takeIf { it.id != moving.id }
                if (occupant != null && icon && occupant.kind != Kind.WIDGET && occupant.kind != Kind.ACTION) return merge(items, moving, occupant)
                val base = detach(items, moving.id)
                val slot = if (dockAt(base, target.slot) == null) target.slot
                else (0 until dockSlots).minByOrNull { s -> if (dockAt(base, s) == null) kotlin.math.abs(s - target.slot) else Int.MAX_VALUE }
                    ?.takeIf { dockAt(base, it) == null } ?: return items
                return base + moving.copy(container = DOCK, page = 0, x = slot, y = 0, w = 1, h = 1)
            }
        }
    }

    /** [moving] auf [occupant]: in den Ordner oder ein neuer Ordner an der Stelle von [occupant]. */
    private fun merge(items: List<Item>, moving: Item, occupant: Item): List<Item> {
        val base = detach(items, moving.id)
        // Entfernen kann den Ordner des Gezogenen auflösen: dann liegt an seiner Stelle jetzt dessen letzter Eintrag
        val target = base.firstOrNull { it.id == occupant.id }
            ?: base.firstOrNull { it.container == occupant.container && it.page == occupant.page && it.x == occupant.x && it.y == occupant.y }
            ?: return items
        if (target.kind == Kind.FOLDER) return base + moving.copy(container = target.id, page = 0, x = children(base, target.id).size, y = 0, w = 1, h = 1)
        val folder = Item(nextId(base + moving), Kind.FOLDER, target.container, target.page, target.x, target.y)
        return base.map { if (it.id == target.id) it.copy(container = folder.id, page = 0, x = 0, y = 0) else it } +
            folder + moving.copy(container = folder.id, page = 0, x = 1, y = 0, w = 1, h = 1)
    }

    /** Ordner auflösen: der erste Eintrag nimmt den Platz des Ordners, die anderen die nächsten freien Plätze. */
    fun unfold(items: List<Item>, folderId: Long, grid: Grid): List<Item> {
        val folder = items.firstOrNull { it.id == folderId && it.kind == Kind.FOLDER } ?: return items
        val kids = children(items, folderId)
        var out = items.filter { it.id != folderId && it.container != folderId }
        kids.forEachIndexed { i, k ->
            val placed = if (i == 0) k.copy(container = folder.container, page = folder.page, x = folder.x, y = folder.y)
            else {
                val page = if (folder.onDesktop) folder.page else 0
                val spot = nearestFree(out, page, folder.x, folder.y, 1, 1, grid)
                if (spot != null && folder.onDesktop) k.copy(container = DESKTOP, page = page, x = spot.first, y = spot.second)
                else firstFree(out, 1, 1, grid).let { (p, x, y) -> k.copy(container = DESKTOP, page = p, x = x, y = y) }
            }
            out = out + placed
        }
        return out
    }

    /** Seite [page] samt Inhalt entfernen; die Seiten dahinter rücken nach. */
    fun removePage(items: List<Item>, page: Int): List<Item> {
        val gone = items.filter { it.onDesktop && it.page == page }.map { it.id }
        var out = items
        for (id in gone) out = remove(out, id)
        return out.map { if (it.onDesktop && it.page > page) it.copy(page = it.page - 1) else it }
    }

    /**
     * Neue Dock-Aufteilung: jedes Symbol behält Reihe und Spalte (Platz = Reihe × Plätze + Spalte). Was nicht mehr hineinpasst,
     * bekommt einen ungültigen Platz und wandert beim anschließenden [fit] auf den Startbildschirm.
     */
    fun reflowDock(items: List<Item>, oldSlots: Int, newSlots: Int, newRows: Int): List<Item> = items.map {
        if (!it.inDock) it
        else {
            val r = it.x / oldSlots
            val c = it.x % oldSlots
            it.copy(x = if (c < newSlots && r < newRows) r * newSlots + c else Int.MAX_VALUE / 2)
        }
    }

    /** Zwei Seiten tauschen (in der Seitenübersicht verschieben). */
    fun swapPages(items: List<Item>, a: Int, b: Int): List<Item> = items.map {
        when {
            !it.onDesktop -> it
            it.page == a -> it.copy(page = b)
            it.page == b -> it.copy(page = a)
            else -> it
        }
    }

    /** Leere Seiten zwischendrin schließen (nach dem Ziehen), Seite 0 bleibt immer. */
    fun compactPages(items: List<Item>): List<Item> {
        val used = items.filter { it.onDesktop }.map { it.page }.distinct().sorted()
        val map = used.mapIndexed { i, p -> p to i }.toMap()
        return items.map { if (it.onDesktop) it.copy(page = map.getValue(it.page)) else it }
    }

    /** Nach dem Ändern von Raster oder Dock: was nicht mehr passt, rückt an die nächste freie Stelle (notfalls neue Seite). */
    fun fit(items: List<Item>, grid: Grid, dockSlots: Int, dockOn: Boolean): List<Item> {
        // Alles, was im neuen Raster liegt und sich nicht überlappt, bleibt; der Rest wird neu verteilt
        val keep = mutableListOf<Item>()
        val move = mutableListOf<Item>()
        for (it in items) {
            when {
                it.onDesktop -> if (fitsInGrid(it, grid) && fits(keep, it.page, it.x, it.y, it.w, it.h, grid)) keep += it else move += it
                it.inDock -> if (dockOn && it.x < dockSlots) keep += it else move += it
                else -> keep += it
            }
        }
        var out: List<Item> = keep
        for (it in move) {
            val w = it.w.coerceAtMost(grid.cols)
            val h = it.h.coerceAtMost(grid.rows)
            val (p, x, y) = firstFree(out, w, h, grid)
            out = out + it.copy(container = DESKTOP, page = p, x = x, y = y, w = w, h = h)
        }
        return out
    }

    private fun fitsInGrid(it: Item, grid: Grid) = it.x >= 0 && it.y >= 0 && it.x + it.w <= grid.cols && it.y + it.h <= grid.rows

    // ---------------------------------------------------------------- JSON (Speichern und Sicherung)

    fun toJson(items: List<Item>): JSONArray = JSONArray().apply {
        for (it in items) put(JSONObject().apply {
            put("id", it.id); put("kind", it.kind.name); put("c", it.container); put("p", it.page)
            put("x", it.x); put("y", it.y); put("w", it.w); put("h", it.h)
            if (it.pkg.isNotEmpty()) put("pkg", it.pkg)
            if (it.cls.isNotEmpty()) put("cls", it.cls)
            if (it.user != 0L) put("u", it.user)
            it.label?.let { l -> put("label", l) }
            it.shortcut?.let { s -> put("sc", s) }
            if (it.widget != -1) put("wid", it.widget)
            it.icon?.let { i -> put("icon", i) }
            it.swipe?.let { w -> put("swipe", w) }
            it.pad?.let { p -> put("pad", p) }
        })
    }

    /**
     * Liest ein Layout aus einer Sicherung oder Datei (Vertrauensgrenze: alles prüfen). Ungültige Einträge fallen weg,
     * Einträge in nicht vorhandenen Ordnern ebenso. [keepWidgetIds] = false bei Sicherungen von anderswo: alte IDs gelten nicht.
     */
    fun fromJson(arr: JSONArray, keepWidgetIds: Boolean = true): List<Item> {
        val raw = mutableListOf<Item>()
        val ids = HashSet<Long>()
        for (i in 0 until minOf(arr.length(), MAX_ITEMS)) {
            val o = arr.optJSONObject(i) ?: continue
            val kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
            val id = o.optLong("id", -1)
            // Obergrenze, damit nextId nie überläuft (manipulierte Datei)
            if (id !in 0..1_000_000_000L || !ids.add(id)) continue
            val c = o.optLong("c", DESKTOP)
            val it = Item(
                id = id, kind = kind, container = c,
                page = o.optInt("p").coerceIn(0, 50), x = o.optInt("x").coerceIn(0, 50), y = o.optInt("y").coerceIn(0, 50),
                w = o.optInt("w", 1).coerceIn(1, 12), h = o.optInt("h", 1).coerceIn(1, 12),
                pkg = o.optString("pkg").take(256), cls = o.optString("cls").take(512), user = o.optLong("u", 0),
                label = if (o.has("label")) o.optString("label").take(100) else null,
                shortcut = if (o.has("sc")) o.optString("sc").take(512) else null,
                widget = if (keepWidgetIds) o.optInt("wid", -1) else -1,
                icon = o.optString("icon").takeIf { v -> if (kind == Kind.FOLDER) COLOR.matches(v) else CustomIcon.valid(v) },
                swipe = o.optString("swipe").takeIf { v -> v in Action.ITEMS || (v.startsWith(Action.APP) && v.length < 600) },
                pad = if (kind == Kind.WIDGET && o.has("pad")) o.optInt("pad").coerceIn(0, 32) else null,
            )
            val valid = when (kind) {
                Kind.APP -> NAME.matches(it.pkg) && it.cls.isNotEmpty()
                Kind.SHORTCUT -> NAME.matches(it.pkg) && !it.shortcut.isNullOrEmpty()
                Kind.WIDGET -> NAME.matches(it.pkg) && it.cls.isNotEmpty() && c == DESKTOP
                Kind.FOLDER -> c == DESKTOP || c == DOCK
                Kind.ACTION -> it.shortcut in Action.ITEMS
            }
            if (valid && (c == DESKTOP || c == DOCK || c >= 0)) raw += it
        }
        val folders = raw.filter { it.kind == Kind.FOLDER }.map { it.id }.toSet()
        return raw.filter { it.container == DESKTOP || it.container == DOCK || (it.container in folders && it.kind != Kind.FOLDER && it.kind != Kind.WIDGET && it.kind != Kind.ACTION) }
            .filter { it.kind != Kind.FOLDER || raw.any { k -> k.container == it.id } }
    }

    private val NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
}
