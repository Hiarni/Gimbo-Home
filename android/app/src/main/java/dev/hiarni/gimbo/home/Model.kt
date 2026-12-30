package dev.hiarni.gimbo.home

import org.json.JSONArray
import org.json.JSONObject

// Layout als flache Liste von Einträgen; reine Logik ohne Android, damit in Unit-Tests prüfbar.

const val DESKTOP = -100L
const val DOCK = -101L

enum class Kind { APP, SHORTCUT, FOLDER, WIDGET, ACTION }

/** Eingebaute Suchleiste: liegt als WIDGET im Raster (Größe, Verschieben), wird aber nie an Androids Widget-Host gebunden. */
const val SEARCH_WIDGET = "gimbo:search"
val Item.isSearchBar get() = kind == Kind.WIDGET && cls == SEARCH_WIDGET

/**
 * Eintrag auf Startbildschirm, Dock oder in einem Ordner ([container] = Ordner-ID, [x] = Reihenfolge), [user] = Seriennummer des Profils.
 * APP/WIDGET: [pkg]/[cls] = Aktivität bzw. Widget-Anbieter. SHORTCUT: [pkg] + [shortcut]. FOLDER: [label] = Name. ACTION: [shortcut] = [Action].
 * WIDGET: [widget] = ID beim AppWidgetHost, -1 = neu einzurichten (z. B. nach Wiederherstellung).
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
    /** Eigenes Symbol für Verknüpfung oder Aktion ([CustomIcon]), bei Apps nur an dieser Stelle (sonst gilt das der App); bei Ordnern die Farbe als Hex „#RRGGBB“. */
    val icon: String? = null,
    /** Wischen nach oben ([Action] oder „app:…“); null = Geste des Startbildschirms. */
    val swipe: String? = null,
    /** Nur Widgets: eigener Rand in dp (0–32), null = Vorgabe aus den Einstellungen. */
    val pad: Int? = null,
    /** Wischen nach unten (wie [swipe]). */
    val swipeDown: String? = null,
    /** Nur Ordner: Antippen startet die erste App, Wischen nach oben öffnet den Ordner. */
    val cover: Boolean = false,
) {
    val onDesktop get() = container == DESKTOP
    val inDock get() = container == DOCK
    val inFolder get() = container >= 0
    /** Gleiche App, egal wo sie liegt (für Marken und Aufräumen). */
    val appKey get() = "$pkg/$cls#$user"
}

/** Raster in Zellen; [unit] = Zellen je Symbol (2 = feines Halbraster: Symbole lassen sich um halbe Zellen versetzen). */
data class Grid(val cols: Int, val rows: Int, val unit: Int = 1)

sealed interface Target {
    data class Cell(val page: Int, val x: Int, val y: Int) : Target
    data class Dock(val slot: Int) : Target
}

object Layout {
    val COLOR = Regex("#[0-9A-Fa-f]{6}")
    const val MAX_ITEMS = 2000
    /** Höchste Nummer beim Laden: weit unter dem Überlauf, aber mit Platz für neue Einträge darüber (nextId = größte + 1). */
    const val MAX_ID = Long.MAX_VALUE / 4

    fun overlaps(a: Item, x: Int, y: Int, w: Int, h: Int) = a.x < x + w && x < a.x + a.w && a.y < y + h && y < a.y + a.h

    fun pages(items: List<Item>) = (items.filter { it.onDesktop }.maxOfOrNull { it.page } ?: 0) + 1

    fun at(items: List<Item>, page: Int, x: Int, y: Int): Item? =
        items.firstOrNull { it.onDesktop && it.page == page && overlaps(it, x, y, 1, 1) }

    fun dockAt(items: List<Item>, slot: Int): Item? = items.firstOrNull { it.inDock && it.x == slot }

    fun children(items: List<Item>, folder: Long) = items.filter { it.container == folder }.sortedBy { it.x }

    /** Im Ordner umsortieren: [id] an die Stelle [index], die übrigen rücken nach. */
    fun reorder(items: List<Item>, folder: Long, id: Long, index: Int): List<Item> {
        val kids = children(items, folder)
        val moving = kids.firstOrNull { it.id == id } ?: return items
        val order = (kids - moving).toMutableList().apply { add(index.coerceIn(0, size), moving) }.mapIndexed { i, k -> k.id to i }.toMap()
        return items.map { k -> order[k.id]?.let { i -> k.copy(x = i) } ?: k }
    }

    // Widget-Stapel: Basis auf dem Startbildschirm (Platz, Größe, Rand) plus Widgets mit container = ID der Basis,
    // [x] = Reihenfolge; sichtbar ist jeweils eins.
    const val MAX_STACK = 8
    /** Längste Verknüpfungs-ID, die gespeichert wird (fromJson kürzt darauf; längere nimmt das Anheften nicht an). */
    const val MAX_SHORTCUT_ID = 512

    /**
     * App-Einträge eines Pakets, deren Aktivität es nicht mehr gibt, auf die neue umstellen.
     * Nur wenn genau eine Aktivität neu dazukam (Alias gewechselt, im Update umbenannt); sonst bliebe unklar,
     * welche gemeint ist, und ein nur kurz abgeschalteter zweiter Eintrag würde dauerhaft umgebogen.
     */
    fun retargetTo(now: List<String>, before: List<String>): String? = (now - before.toSet()).singleOrNull()

    /** [before]: was zuvor startbar war oder noch irgendwo gespeichert ist; alt ist davon, was jetzt fehlt. [borrowed] wie bei rekeyed. */
    fun retarget(items: List<Item>, pkg: String, user: Long, now: List<String>, before: List<String>, borrowed: Boolean = false): List<Item> {
        val to = retargetTo(now, before) ?: return items
        // Wisch-Aktionen „App öffnen“ an beliebigen Einträgen zeigen ebenfalls auf den alten Schlüssel
        // Dieselbe Menge alter Klassen für Einträge, Wisch-Aktionen und geliehene Symbole (wie in rekeyed)
        val stale = (before - now.toSet()).toSet()
        val acts = stale.map { "${Action.APP}$pkg/$it#$user" }.toSet()
        val toAct = "${Action.APP}$pkg/$to#$user"
        fun act(a: String?) = if (a in acts) toAct else a
        val lent = if (borrowed) stale.map { "app:$pkg/$it" }.toSet() else emptySet()
        val out = items.map {
            var moved = if (it.kind == Kind.APP && it.pkg == pkg && it.user == user && it.cls in stale) it.copy(cls = to) else it
            moved.icon?.let { i -> IconLook.rebase(i, lent, "app:$pkg/$to") }?.let { i -> if (i != moved.icon) moved = moved.copy(icon = i) }
            if (moved.swipe in acts || moved.swipeDown in acts) moved.copy(swipe = act(moved.swipe), swipeDown = act(moved.swipeDown)) else moved
        }
        return if (out == items) items else out
    }

    /** Alle Widgets eines Stapels, die Basis zuerst. */
    fun stack(items: List<Item>, baseId: Long): List<Item> {
        val base = items.firstOrNull { it.id == baseId } ?: return emptyList()
        return listOf(base) + items.filter { it.container == baseId && it.kind == Kind.WIDGET }.sortedBy { it.x }
    }

    /** Die Basis zu einem Widget (es selbst, wenn es keinem Stapel angehört). */
    fun stackBase(items: List<Item>, item: Item): Item =
        if (item.kind == Kind.WIDGET && item.container >= 0) items.firstOrNull { it.id == item.container && it.kind == Kind.WIDGET } ?: item else item

    /** Das gerade sichtbare Widget eines Stapels ([base]: sein Eintrag im Raster), sonst [base] selbst. */
    fun shownInStack(items: List<Item>, base: Item, index: Int): Item = stack(items, base.id).let { it.getOrNull(index.coerceIn(0, maxOf(0, it.size - 1))) } ?: base

    /** Genau einen Eintrag entfernen: gehört er zu einem Stapel, rückt das nächste Widget nach, sonst wie [remove]. */
    fun removeOne(items: List<Item>, id: Long): List<Item> {
        val item = items.firstOrNull { it.id == id } ?: return items
        if (item.kind != Kind.WIDGET) return remove(items, id)
        val base = stackBase(items, item)
        return if (stack(items, base.id).size > 1) removeFromStack(items, base.id, id) else remove(items, id)
    }

    /** Ein Widget aus dem Stapel nehmen; geht die Basis, rückt das nächste an ihre Stelle (Platz, Größe, Rand bleiben). */
    fun removeFromStack(items: List<Item>, baseId: Long, id: Long): List<Item> {
        val all = stack(items, baseId)
        if (all.none { it.id == id }) return items
        val rest = all.filter { it.id != id }
        if (rest.isEmpty()) return items.filter { it.id != id }
        val base = all.first()
        val newBase = if (id == baseId) rest.first().copy(container = base.container, page = base.page, x = base.x, y = base.y, w = base.w, h = base.h, pad = base.pad) else base
        val order = rest.drop(1).mapIndexed { i, k -> k.id to i }.toMap()
        val ids = all.map { it.id }.toSet()
        return items.filter { it.id !in ids } + newBase + rest.drop(1).map { it.copy(container = newBase.id, x = order.getValue(it.id), y = 0) }
    }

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

    /** Wie [firstFree], aber nie über die letzte erlaubte Seite hinaus: ist ab [fromPage] alles voll, von vorn; null = nirgends Platz. */
    fun freeSpot(items: List<Item>, w: Int, h: Int, grid: Grid, fromPage: Int = 0): Triple<Int, Int, Int>? =
        firstFree(items, w, h, grid, fromPage).takeIf { it.first < Settings.MAX_PAGES }
            ?: firstFree(items, w, h, grid).takeIf { it.first < Settings.MAX_PAGES }

    fun nextId(items: List<Item>) = (items.maxOfOrNull { it.id } ?: 0) + 1

    /** Nummer eines Platzhalters beim Ziehen (aus Übersicht oder Menü): keine gespeicherte trägt sie, [fromJson] lässt nur 0 und mehr zu. */
    const val DRAG_ID = -1L

    /** Dasselbe Element: gleiche Nummer und gleiches Ziel. Nach dem Laden einer Sicherung kann eine Nummer etwas anderes meinen. */
    fun same(a: Item, b: Item) = a.id == b.id && a.kind == b.kind && a.pkg == b.pkg && a.cls == b.cls && a.user == b.user && a.shortcut == b.shortcut

    /** Nimmt [id] heraus: ein Ordner mit einem Eintrag löst sich auf, ein leerer verschwindet, ein entfernter nimmt seinen Inhalt mit. */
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
        if (folder.kind == Kind.WIDGET) return items
        val kids = children(items, folderId)
        return when (kids.size) {
            0 -> items.filter { it.id != folderId }
            1 -> items.filter { it.id != folderId }.map {
                if (it.id == kids[0].id) it.copy(container = folder.container, page = folder.page, x = folder.x, y = folder.y, w = folder.w, h = folder.h) else it
            }
            else -> {
                // Reihenfolge lückenlos halten
                val order = kids.mapIndexed { i, k -> k.id to i }.toMap()
                items.map { k -> order[k.id]?.let { i -> k.copy(x = i) } ?: k }
            }
        }
    }

    /** Legt [moving] bei [target] ab: auf App/Verknüpfung neuer Ordner, auf Ordner hinein, sonst nächster freier Platz; Widgets nie ins Dock. */
    /** [dockPerPage] und [dockCols]: Plätze je Dock-Seite und je Reihe; ein besetzter Platz weicht nur auf derselben Dock-Seite aus. */
    /** [onFull]: abgelehnt, weil kein Platz ist (Dock-Seite voll, letzte Seite voll); sonst unverändert heißt „liegt schon dort“. */
    fun drop(items: List<Item>, moving: Item, target: Target, grid: Grid, dockSlots: Int, dockPerPage: Int = dockSlots, dockCols: Int = dockPerPage,
             onFull: () -> Unit = {}): List<Item> {
        val existing = items.firstOrNull { it.id == moving.id }
        val icon = moving.kind == Kind.APP || moving.kind == Kind.SHORTCUT
        when (target) {
            is Target.Cell -> {
                if (existing != null && existing.onDesktop && existing.page == target.page && existing.x == target.x && existing.y == target.y) return items
                val occupant = when {
                    moving.kind == Kind.WIDGET -> null
                    grid.unit == 1 -> at(items, target.page, target.x, target.y)
                    // Halbraster: nur genau auf ein anderes Symbol gelegt wird ein Ordner, halb daneben nicht
                    else -> items.firstOrNull { it.onDesktop && it.page == target.page && it.x == target.x && it.y == target.y }
                }?.takeIf { it.id != moving.id }
                // Zurück auf den eigenen Ordner: bleibt, sonst löst sich ein Zweier-Ordner auf und Name und Farbe gehen verloren
                if (existing != null && occupant != null && existing.container == occupant.id) return items
                if (icon && occupant != null && occupant.kind != Kind.WIDGET && occupant.kind != Kind.ACTION) return merge(items, moving, occupant)
                val base = detach(items, moving.id)
                val w = if (moving.kind == Kind.WIDGET) moving.w.coerceAtMost(grid.cols) else grid.unit
                val h = if (moving.kind == Kind.WIDGET) moving.h.coerceAtMost(grid.rows) else grid.unit
                val x = target.x.coerceIn(0, grid.cols - w)
                val y = target.y.coerceIn(0, grid.rows - h)
                val spot = if (fits(base, target.page, x, y, w, h, grid)) x to y else nearestFree(base, target.page, x, y, w, h, grid)
                val placed = if (spot != null) moving.copy(container = DESKTOP, page = target.page, x = spot.first, y = spot.second, w = w, h = h)
                // Kein Platz mehr bis zur letzten erlaubten Seite: liegen lassen statt eine Seite zu viel anzulegen
                else (freeSpot(base, w, h, grid, target.page) ?: run { onFull(); return items })
                    .let { (p, xx, yy) -> moving.copy(container = DESKTOP, page = p, x = xx, y = yy, w = w, h = h) }
                return base + placed
            }
            is Target.Dock -> {
                if (moving.kind == Kind.WIDGET || target.slot !in 0 until dockSlots) { onFull(); return items }
                if (existing != null && existing.inDock && existing.x == target.slot) return items
                val occupant = dockAt(items, target.slot)?.takeIf { it.id != moving.id }
                if (existing != null && occupant != null && existing.container == occupant.id) return items
                if (occupant != null && icon && occupant.kind != Kind.WIDGET && occupant.kind != Kind.ACTION) return merge(items, moving, occupant)
                val base = detach(items, moving.id)
                val per = dockPerPage.coerceAtLeast(1)
                val cols = dockCols.coerceIn(1, per)
                val first = target.slot / per * per
                // Nächster freier Platz nach Lage (Reihe und Spalte), nur auf der sichtbaren Dock-Seite
                fun dist(s: Int) = kotlin.math.abs((s - first) / cols - (target.slot - first) / cols) + kotlin.math.abs((s - first) % cols - (target.slot - first) % cols)
                val slot = if (dockAt(base, target.slot) == null) target.slot
                else (first until minOf(first + per, dockSlots)).filter { dockAt(base, it) == null }.minByOrNull { dist(it) } ?: run { onFull(); return items }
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
        val folder = Item(nextId(base + moving), Kind.FOLDER, target.container, target.page, target.x, target.y, target.w, target.h)
        return base.map { if (it.id == target.id) it.copy(container = folder.id, page = 0, x = 0, y = 0) else it } +
            folder + moving.copy(container = folder.id, page = 0, x = 1, y = 0, w = 1, h = 1)
    }

    /** Ordnerinhalt nach einer Auswahl ([apps] als Paket, Klasse, Profil): Abgewählte gehen, Neue kommen hinten dazu, Verknüpfungen
     *  bleiben. Bleibt nur ein Eintrag, löst sich der Ordner auf (wie beim Herausziehen), ohne einen ist er weg. */
    fun setFolderApps(items: List<Item>, folderId: Long, apps: List<Triple<String, String, Long>>, known: Set<String>? = null): List<Item> {
        if (items.none { it.id == folderId && it.kind == Kind.FOLDER }) return items
        val want = apps.map { "${it.first}/${it.second}#${it.third}" }.toSet()
        val kids = children(items, folderId)
        // [known]: was die Auswahl zeigen konnte; Apps, die gerade nicht da sind, bleiben stehen
        val gone = kids.filter { it.kind == Kind.APP && it.appKey !in want && (known == null || it.appKey in known) }.map { it.id }.toSet()
        var out = items.filter { it.id !in gone }
        val have = kids.filter { it.id !in gone && it.kind == Kind.APP }.map { it.appKey }.toSet()
        var x = kids.size
        for ((p, c, u) in apps) if ("$p/$c#$u" !in have) out = out + Item(nextId(out), Kind.APP, folderId, 0, x++, 0, 1, 1, pkg = p, cls = c, user = u)
        return tidyFolder(out, folderId)
    }

    /** Ordner auflösen: der erste Eintrag nimmt den Platz des Ordners, die anderen die nächsten freien Plätze. Passen nicht alle, bleibt er. */
    fun unfold(items: List<Item>, folderId: Long, grid: Grid, from: Int = 0): List<Item> {
        val folder = items.firstOrNull { it.id == folderId && it.kind == Kind.FOLDER } ?: return items
        val kids = children(items, folderId)
        var out = items.filter { it.id != folderId && it.container != folderId }
        kids.forEachIndexed { i, k ->
            val u = grid.unit
            val placed = if (i == 0) k.copy(container = folder.container, page = folder.page, x = folder.x, y = folder.y, w = folder.w, h = folder.h)
            else {
                // Ab der Seite des Ordners (Dock: ab der sichtbaren Seite), nicht ab Seite 1
                val page = if (folder.onDesktop) folder.page else from
                val spot = nearestFree(out, page, folder.x, folder.y, u, u, grid)
                if (spot != null && folder.onDesktop) k.copy(container = DESKTOP, page = page, x = spot.first, y = spot.second, w = u, h = u)
                else (freeSpot(out, u, u, grid, page) ?: return items).let { (p, x, y) -> k.copy(container = DESKTOP, page = p, x = x, y = y, w = u, h = u) }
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

    /** Neue Dock-Aufteilung: Reihe und Spalte bleiben; was nicht mehr passt, bekommt einen ungültigen Platz und wandert beim [fit] auf den Startbildschirm. */
    fun reflowDock(items: List<Item>, oldSlots: Int, newSlots: Int, newRows: Int, oldRows: Int = 3, newPages: Int = 1): List<Item> = items.map {
        if (!it.inDock) it
        else {
            // Platz = Seite × (Plätze je Seite) + Reihe × Plätze + Spalte; Seite, Reihe und Spalte bleiben, wo es geht
            val per = oldSlots * oldRows
            val page = it.x / per
            val r = (it.x % per) / oldSlots
            val c = it.x % oldSlots
            it.copy(x = if (c < newSlots && r < newRows && page < newPages) page * newSlots * newRows + r * newSlots + c else Int.MAX_VALUE / 2)
        }
    }

    fun swapPages(items: List<Item>, a: Int, b: Int): List<Item> = items.map {
        when {
            !it.onDesktop -> it
            it.page == a -> it.copy(page = b)
            it.page == b -> it.copy(page = a)
            else -> it
        }
    }

    /** Nach dem Ändern von Raster oder Dock: was nicht mehr passt, rückt an die nächste freie Stelle (notfalls neue Seite). */
    // Ausgeschaltetes Dock: seine Einträge bleiben, wo sie sind (nur nicht sichtbar), damit es beim Wiedereinschalten unverändert zurückkommt
    fun fit(items: List<Item>, grid: Grid, dockSlots: Int): List<Item> {
        // Alles, was im neuen Raster liegt und sich nicht überlappt, bleibt; der Rest wird neu verteilt
        val keep = mutableListOf<Item>()
        val move = mutableListOf<Item>()
        val dockUsed = HashSet<Int>()
        for (raw in items) {
            val it = if (raw.onDesktop && raw.kind != Kind.WIDGET && (raw.w != grid.unit || raw.h != grid.unit)) raw.copy(w = grid.unit, h = grid.unit) else raw
            when {
                it.onDesktop -> if (fitsInGrid(it, grid) && fits(keep, it.page, it.x, it.y, it.w, it.h, grid)) keep += it else move += it
                // Ein Dock-Platz trägt nur einen Eintrag (ein zweiter wäre unsichtbar)
                it.inDock -> if (it.x < dockSlots && dockUsed.add(it.x)) keep += it else move += it
                else -> keep += it
            }
        }
        var out: List<Item> = keep
        // Ab der eigenen Seite suchen (sonst wandert ein Eintrag von Seite 4 auf Seite 1);
        // je Größe und Ausgangsseite ab der zuletzt gefundenen weiter: dazwischen ist nichts mehr frei (sonst wächst das bei vielen Einträgen kubisch)
        val from = HashMap<Triple<Int, Int, Int>, Int>()
        for (it in move) {
            val w = if (it.kind == Kind.WIDGET) it.w.coerceAtMost(grid.cols) else grid.unit
            val h = if (it.kind == Kind.WIDGET) it.h.coerceAtMost(grid.rows) else grid.unit
            val own = if (it.onDesktop) it.page.coerceAtLeast(0) else 0
            var found = firstFree(out, w, h, grid, from[Triple(w, h, own)] ?: own)
            from[Triple(w, h, own)] = found.first
            // Ab der eigenen Seite bis zur letzten erlaubten kein Platz: vorn suchen, statt eine Seite zu viel anzulegen
            if (found.first >= Settings.MAX_PAGES && own > 0) {
                found = firstFree(out, w, h, grid, from[Triple(w, h, 0)] ?: 0)
                from[Triple(w, h, 0)] = found.first
            }
            val (p, x, y) = found
            out = out + it.copy(container = DESKTOP, page = p, x = x, y = y, w = w, h = h)
        }
        return out
    }

    /** Halbraster ein (1 → 2) oder aus (2 → 1): Startbildschirm umrechnen; Überlappungen löst das anschließende [fit]. */
    fun rescale(items: List<Item>, from: Int, to: Int): List<Item> {
        if (from == to) return items
        return items.map {
            if (!it.onDesktop) it
            else if (to > from) it.copy(x = it.x * to / from, y = it.y * to / from, w = it.w * to / from, h = it.h * to / from)
            else it.copy(x = it.x * to / from, y = it.y * to / from, w = maxOf(1, (it.w * to + from - 1) / from), h = maxOf(1, (it.h * to + from - 1) / from))
        }
    }

    private fun fitsInGrid(it: Item, grid: Grid) = it.x >= 0 && it.y >= 0 && it.x + it.w <= grid.cols && it.y + it.h <= grid.rows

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
            it.swipeDown?.let { w -> put("swipeDown", w) }
            if (it.cover) put("cover", true)
        })
    }

    /** Vertrauensgrenze (Sicherung, Datei): Ungültiges und Einträge in fehlenden Ordnern fallen weg.
     *  Widget-IDs bleiben (gehört eine nicht mehr zu diesem Anbieter, verbindet [Widgets.rebind] neu), doppelte gelten als keine. */
    fun fromJson(arr: JSONArray): List<Item> {
        val raw = mutableListOf<Item>()
        val ids = HashSet<Long>()
        for (i in 0 until minOf(arr.length(), MAX_ITEMS)) {
            val o = arr.optJSONObject(i) ?: continue
            val kind = runCatching { Kind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
            val id = o.optLong("id", -1)
            // Obergrenze, damit nextId nie überläuft (manipulierte Datei); mit viel Platz darüber, sonst fielen neue Einträge beim nächsten Laden weg
            if (id !in 0..MAX_ID || !ids.add(id)) continue
            val c = o.optLong("c", DESKTOP)
            val it = Item(
                id = id, kind = kind, container = c,
                page = o.optInt("p").coerceIn(0, 50), x = o.optInt("x").coerceIn(0, MAX_ITEMS), y = o.optInt("y").coerceIn(0, 50),
                w = o.optInt("w", 1).coerceIn(1, 24), h = o.optInt("h", 1).coerceIn(1, 24),
                pkg = o.optString("pkg").take(256), cls = o.optString("cls").take(512), user = o.optLong("u", 0),
                label = if (o.has("label")) o.optString("label").take(100) else null,
                shortcut = if (o.has("sc")) o.optString("sc").take(Layout.MAX_SHORTCUT_ID) else null,
                widget = if (kind == Kind.WIDGET) o.optInt("wid", -1).coerceAtLeast(-1) else -1,
                icon = o.optString("icon").takeIf { v -> (kind == Kind.FOLDER && COLOR.matches(v)) || CustomIcon.valid(v) },
                swipe = o.optString("swipe").takeIf { v -> validSwipe(v, kind) },
                swipeDown = o.optString("swipeDown").takeIf { v -> validSwipe(v, kind) },
                cover = kind == Kind.FOLDER && o.optBoolean("cover"),
                pad = if (kind == Kind.WIDGET && o.has("pad")) o.optInt("pad").coerceIn(0, 32) else null,
            )
            val valid = when (kind) {
                Kind.APP -> NAME.matches(it.pkg) && it.cls.isNotEmpty()
                Kind.SHORTCUT -> NAME.matches(it.pkg) && !it.shortcut.isNullOrEmpty()
                Kind.WIDGET -> NAME.matches(it.pkg) && it.cls.isNotEmpty() && (c == DESKTOP || c >= 0)
                Kind.FOLDER -> c == DESKTOP || c == DOCK
                Kind.ACTION -> it.shortcut in Action.ITEMS
            }
            if (valid && (c == DESKTOP || c == DOCK || c >= 0) && (kind != Kind.WIDGET || c == DESKTOP || c >= 0)) raw += it
        }
        val folders = raw.filter { it.kind == Kind.FOLDER }.map { it.id }.toSet()
        // Stapel: nur auf ein Widget des Startbildschirms, höchstens MAX_STACK insgesamt
        val bases = raw.filter { it.kind == Kind.WIDGET && it.container == DESKTOP && !it.isSearchBar }.map { it.id }.toSet()
        // Die Suchleiste ist nie Teil eines Stapels; die Reihenfolge wird lückenlos (sonst landete ein neues Widget mittendrin)
        val order = raw.filter { it.kind == Kind.WIDGET && !it.isSearchBar && it.container in bases }.groupBy { it.container }
            .flatMap { (_, l) -> l.sortedBy { it.x }.take(MAX_STACK - 1).mapIndexed { i, m -> m.id to i } }.toMap()
        val stacked = order.keys
        val kept = raw.filter {
            it.container == DESKTOP || it.container == DOCK || it.id in stacked ||
                (it.container in folders && it.kind != Kind.FOLDER && it.kind != Kind.WIDGET && it.kind != Kind.ACTION)
        }.map { m -> order[m.id]?.takeIf { it != m.x }?.let { m.copy(x = it) } ?: m }
            // Widget-IDs erst jetzt vergeben: ein verworfener Eintrag mit derselben ID nähme sie sonst dem gültigen weg
            .let { l -> val wids = HashSet<Int>(); l.map { if (it.widget >= 0 && !wids.add(it.widget)) it.copy(widget = -1) else it } }
        // Ordner nach dem Filtern prüfen: leere fallen weg, einer mit nur einem Eintrag löst sich auf wie sonst auch
        return kept.filter { it.kind == Kind.FOLDER }.map { it.id }.fold(kept) { acc, id -> tidyFolder(acc, id) }
    }

    private val NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")

    /** Erlaubte Wischaktion eines Eintrags: Aktion, App oder (nur Ordner) „erste App starten“. */
    fun validSwipe(v: String, kind: Kind) = v in Action.ITEMS || (v.startsWith(Action.APP) && v.length < 600) || Action.parseShortcut(v) != null || (kind == Kind.FOLDER && v == Action.FIRST)
}
