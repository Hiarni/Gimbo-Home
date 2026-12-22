package dev.hiarni.gimbo.home

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    private val grid = Grid(4, 4)
    private fun app(id: Long, x: Int, y: Int, page: Int = 0, c: Long = DESKTOP) = Item(id, Kind.APP, c, page, x, y, pkg = "a.b$id", cls = "a.b$id.Main")

    /** Kein Platz doppelt belegt, jeder Ordner hat mindestens zwei Einträge, Ordnerreihenfolge lückenlos. */
    private fun valid(items: List<Item>) {
        val desk = items.filter { it.onDesktop }
        for (a in desk) for (b in desk) if (a.id < b.id && a.page == b.page)
            assertTrue("Überlappung ${a.id}/${b.id}", !Layout.overlaps(a, b.x, b.y, b.w, b.h))
        val dock = items.filter { it.inDock }.map { it.x }
        assertEquals("Dock doppelt", dock.size, dock.toSet().size)
        for (f in items.filter { it.kind == Kind.FOLDER }) {
            val kids = Layout.children(items, f.id)
            assertTrue("Ordner ${f.id} mit ${kids.size}", kids.size >= 2)
            assertEquals((kids.indices).toList(), kids.map { it.x })
        }
        assertTrue("Waise", items.filter { it.inFolder }.all { k -> items.any { it.id == k.container && it.kind == Kind.FOLDER } })
    }

    @Test fun appAufAppGibtOrdner() {
        val out = Layout.drop(listOf(app(1, 0, 0), app(2, 1, 0)), app(2, 1, 0), Target.Cell(0, 0, 0), grid, 5)
        valid(out)
        val folder = out.single { it.kind == Kind.FOLDER }
        assertEquals(0 to 0, folder.x to folder.y)
        assertEquals(listOf(1L, 2L), Layout.children(out, folder.id).map { it.id })
    }

    @Test fun ausZweierOrdnerAufDenOrdnerSelbst() {
        // Ordner mit zwei Apps; eine herausziehen und wieder auf den (sich auflösenden) Ordner fallen lassen
        val f = Item(10, Kind.FOLDER, DESKTOP, 0, 2, 2)
        val items = listOf(f, app(1, 0, 0, c = 10), app(2, 1, 0, c = 10))
        val out = Layout.drop(items, items[2], Target.Cell(0, 2, 2), grid, 5)
        valid(out)
        assertEquals(2, out.count { it.kind == Kind.APP })
        assertEquals(1, out.count { it.kind == Kind.FOLDER })
    }

    @Test fun ausOrdnerZiehenLöstAuf() {
        val f = Item(10, Kind.FOLDER, DOCK, 0, 1, 0)
        val items = listOf(f, app(1, 0, 0, c = 10), app(2, 1, 0, c = 10))
        val out = Layout.drop(items, items[2], Target.Cell(0, 3, 3), grid, 5)
        valid(out)
        assertNull(out.firstOrNull { it.kind == Kind.FOLDER })
        assertEquals(DOCK to 1, out.first { it.id == 1L }.let { it.container to it.x })
    }

    @Test fun belegterPlatzWeichtAus() {
        val w = Item(5, Kind.WIDGET, DESKTOP, 0, 0, 0, 2, 2, pkg = "w.x", cls = "w.x.P", widget = 7)
        val out = Layout.drop(listOf(w), app(1, 9, 9), Target.Cell(0, 1, 1), grid, 5)
        valid(out)
        val a = out.first { it.id == 1L }
        assertEquals(0, a.page)
        assertTrue(Layout.fits(out.filter { it.id != 1L }, 0, a.x, a.y, 1, 1, grid))
    }

    @Test fun volleSeiteNimmtNeueSeite() {
        val full = (0 until 16).map { app(it + 1L, it % 4, it / 4) }
        val wide = Item(100, Kind.WIDGET, DESKTOP, 0, 0, 0, 2, 1, pkg = "w.x", cls = "w.x.P")
        val out = Layout.drop(full, wide, Target.Cell(0, 0, 0), grid, 5)
        valid(out)
        assertEquals(1, out.first { it.id == 100L }.page)
    }

    @Test fun widgetNichtInsDock() {
        val w = Item(5, Kind.WIDGET, DESKTOP, 0, 0, 0, 2, 2, pkg = "w.x", cls = "w.x.P")
        assertEquals(listOf(w), Layout.drop(listOf(w), w, Target.Dock(0), grid, 5))
    }

    @Test fun dockRücktZumNächstenFreienPlatz() {
        val items = listOf(Item(1, Kind.WIDGET, DESKTOP, pkg = "w.x", cls = "w.x.P"), app(2, 0, 0, c = DOCK).copy(x = 2))
        // Dock-Platz 2 ist von einer App belegt: App darauf -> Ordner, also mit Widget-Belegung nicht testbar; freier Platz wird genommen
        val out = Layout.drop(items, app(3, 0, 0), Target.Dock(3), grid, 5)
        valid(out)
        assertEquals(3, out.first { it.id == 3L }.x)
    }

    @Test fun ordnerAuflösen() {
        val f = Item(10, Kind.FOLDER, DESKTOP, 0, 1, 1)
        val items = listOf(f, app(1, 0, 0, c = 10), app(2, 1, 0, c = 10), app(3, 2, 0, c = 10))
        val out = Layout.unfold(items, 10, grid)
        valid(out)
        assertEquals(3, out.count { it.onDesktop })
        assertEquals(1 to 1, out.first { it.id == 1L }.let { it.x to it.y })
    }

    @Test fun kleineresRasterVerteiltNeu() {
        val items = listOf(app(1, 3, 3), app(2, 0, 0), app(3, 4, 0, c = DOCK).copy(x = 4))
        val out = Layout.fit(items, Grid(3, 3), dockSlots = 3)
        valid(out)
        assertTrue(out.filter { it.onDesktop }.all { it.x < 3 && it.y < 3 })
        assertEquals(DESKTOP, out.first { it.id == 3L }.container)
    }

    private fun tidy(items: List<Item>): List<Item> {
        val used = items.filter { it.onDesktop }.map { it.page }
        val map = tidiedPages(used, used, 1, 0, all = true).map
        return items.map { if (it.onDesktop) it.copy(page = map.getValue(it.page)) else it }
    }

    @Test fun leereSeitenSchließen() {
        val out = tidy(listOf(app(1, 0, 0, page = 0), app(2, 0, 0, page = 3)))
        assertEquals(1, out.first { it.id == 2L }.page)
    }

    @Test fun jsonHinUndZurück() {
        val f = Item(10, Kind.FOLDER, DESKTOP, 1, 1, 1, label = "Spiele")
        val items = listOf(f, app(1, 0, 0, c = 10), app(2, 1, 0, c = 10),
            Item(3, Kind.SHORTCUT, DOCK, 0, 0, 0, pkg = "a.b", shortcut = "s1", label = "Neu", user = 10),
            Item(4, Kind.WIDGET, DESKTOP, 0, 0, 0, 2, 2, pkg = "w.x", cls = "w.x.P", widget = 42))
        assertEquals(items, Layout.fromJson(JSONArray(Layout.toJson(items).toString())))
        // Widget-IDs bleiben (auch aus einer Datei: rebind prüft den Anbieter), doppelte gelten als keine
        val twice = items + Item(5, Kind.WIDGET, DESKTOP, 1, 0, 2, 2, 2, pkg = "w.x", cls = "w.x.P", widget = 42)
        assertEquals(listOf(42, -1), Layout.fromJson(Layout.toJson(twice)).filter { it.kind == Kind.WIDGET }.sortedBy { it.id }.map { it.widget })
    }

    @Test fun jsonVonAußenWirdGeprüft() {
        val arr = JSONArray()
            .put(JSONObject().put("id", 1).put("kind", "APP").put("pkg", "../evil").put("cls", "x"))          // ungültiges Paket
            .put(JSONObject().put("id", 2).put("kind", "NOPE"))                                                // unbekannte Art
            .put(JSONObject().put("id", 3).put("kind", "APP").put("pkg", "a.b").put("cls", "a.b.M").put("c", 99)) // Ordner fehlt
            .put(JSONObject().put("id", 4).put("kind", "WIDGET").put("pkg", "a.b").put("cls", "a.b.W").put("c", DOCK)) // Widget im Dock
            .put(JSONObject().put("id", 5).put("kind", "APP").put("pkg", "a.b").put("cls", "a.b.M").put("x", 9999).put("w", -3))
            .put(JSONObject().put("id", 5).put("kind", "APP").put("pkg", "c.d").put("cls", "c.d.M"))           // doppelte ID
            .put(JSONObject().put("id", 6).put("kind", "FOLDER"))                                              // leerer Ordner
        val out = Layout.fromJson(arr)
        assertEquals(listOf(5L), out.map { it.id })
        assertEquals(Layout.MAX_ITEMS to 1, out[0].x to out[0].w)   // Reihenfolge und Dock-Plätze bis MAX_ITEMS, Raster ordnet fit
    }

    @Test fun zufälligesZiehenBleibtGültig() {
        val rnd = java.util.Random(4)
        var items: List<Item> = (1..12L).map { app(it, ((it - 1) % 4).toInt(), ((it - 1) / 4).toInt()) }
        repeat(3000) {
            val pool = items.filter { it.kind != Kind.FOLDER || rnd.nextInt(4) == 0 }
            val m = pool[rnd.nextInt(pool.size)]
            val target = if (rnd.nextInt(5) == 0) Target.Dock(rnd.nextInt(5)) else Target.Cell(rnd.nextInt(3), rnd.nextInt(4), rnd.nextInt(4))
            items = tidy(Layout.drop(items, m, target, grid, 5))
            if (rnd.nextInt(20) == 0) items.firstOrNull { it.kind == Kind.FOLDER }?.let { items = Layout.unfold(items, it.id, grid) }
            valid(items)
            assertEquals("App verloren", 12, items.count { it.kind == Kind.APP })
        }
        assertNotNull(items)
    }

    @Test fun seiteEntfernenUndTauschen() {
        val items = listOf(app(1, 0, 0, 0), app(2, 0, 0, 1), app(3, 1, 1, 2), Item(9, Kind.APP, DOCK, 0, 0, 0, pkg = "d", cls = "d.M"))
        val out = Layout.removePage(items, 1)
        valid(out)
        assertEquals(listOf(1L, 3L, 9L), out.map { it.id }.sorted())
        assertEquals(1, out.single { it.id == 3L }.page)
        assertEquals(0, out.single { it.id == 9L }.page) // Dock bleibt
        val swapped = Layout.swapPages(items, 0, 2)
        assertEquals(2, swapped.single { it.id == 1L }.page)
        assertEquals(0, swapped.single { it.id == 3L }.page)
        assertEquals(items.single { it.id == 9L }, swapped.single { it.id == 9L })
    }

    @Test fun aktionenBleibenAusOrdnernDraußen() {
        val act = Item(5, Kind.ACTION, DESKTOP, 0, 1, 0, shortcut = Action.DRAWER)
        val out = Layout.drop(listOf(app(1, 0, 0), act), act, Target.Cell(0, 0, 0), grid, 5)
        valid(out)
        assertTrue(out.none { it.kind == Kind.FOLDER })
        // Aktions-Einträge aus einer Datei: nur bekannte Aktionen, eigene Farbe/Symbol nur in gültiger Form
        val arr = JSONArray("""[{"id":1,"kind":"ACTION","c":-100,"p":0,"x":0,"y":0,"sc":"drawer","icon":"file:0123456789abcdef.png"},{"id":2,"kind":"ACTION","c":-100,"p":0,"x":1,"y":0,"sc":"rm -rf"},{"id":3,"kind":"FOLDER","c":-100,"p":0,"x":2,"y":0,"icon":"javascript:x"},{"id":4,"kind":"FOLDER","c":-100,"p":0,"x":3,"y":0,"icon":"#4A68C9"}]""")
        val read = Layout.fromJson(arr)
        assertEquals(Action.DRAWER, read.single { it.id == 1L }.shortcut)
        assertEquals("file:0123456789abcdef.png", read.single { it.id == 1L }.icon)
        assertNull(read.firstOrNull { it.id == 2L })
        assertNull(read.firstOrNull { it.id == 3L }?.icon)
    }

    @Test fun dockBehältReiheUndSpalte() {
        val dock = (0 until 10).map { Item(50L + it, Kind.APP, DOCK, 0, it, 0, pkg = "d$it", cls = "d$it.M") }
        // 5 × 2 → 4 × 2: die rechte Spalte fällt weg, alles andere bleibt in seiner Reihe
        val out = Layout.fit(Layout.reflowDock(dock, 5, 4, 2), grid, 8)
        valid(out)
        assertEquals(3, out.single { it.id == 53L }.x)
        assertEquals(4, out.single { it.id == 55L }.x)   // Reihe 1, Spalte 0
        assertTrue(out.single { it.id == 54L }.onDesktop)
        assertTrue(out.single { it.id == 59L }.onDesktop)
        // 6 × 1 → 3 × 2: gleiche Zahl an Plätzen, aber die Reihe wird nicht umgebrochen
        val six = dock.take(6)
        val folded = Layout.fit(Layout.reflowDock(six, 6, 3, 2), grid, 6)
        valid(folded)
        assertEquals(listOf(0, 1, 2), folded.filter { it.inDock }.map { it.x }.sorted())
        assertEquals(3, folded.count { it.onDesktop })
        // 4 × 1 mit 2 Seiten → 1 Seite: die zweite Seite rückt auf den Startbildschirm
        val paged = (0 until 8).map { Item(70L + it, Kind.APP, DOCK, 0, it, 0, pkg = "p$it", cls = "p$it.M") }
        val one = Layout.fit(Layout.reflowDock(paged, 4, 4, 1, oldRows = 1, newPages = 1), grid, 4)
        valid(one)
        assertEquals(listOf(0, 1, 2, 3), one.filter { it.inDock }.map { it.x }.sorted())
        assertEquals(4, one.count { it.onDesktop })
        // 4 × 1 mit 2 Seiten → 4 × 2 mit 2 Seiten: Seite 2 bleibt Seite 2 (Plätze 8–11)
        val two = Layout.reflowDock(paged, 4, 4, 2, oldRows = 1, newPages = 2)
        assertEquals(listOf(0, 1, 2, 3, 8, 9, 10, 11), two.map { it.x }.sorted())
    }

    /** fit: doppelte Dock-Plätze werden verteilt; viele Einträge außerhalb des Rasters gehen schnell und überlappen nicht. */
    @Test fun fitDockUndViele() {
        val g = Settings(cols = 5, rows = 6).grid
        val dock = listOf(Item(1, Kind.APP, DOCK, 0, 0, 0, pkg = "a.b", cls = "a.b.M"), Item(2, Kind.APP, DOCK, 0, 0, 0, pkg = "c.d", cls = "c.d.M"))
        val d = Layout.fit(dock, g, 5)
        assertEquals(1, d.count { it.inDock })
        assertTrue(d.first { it.id == 2L }.onDesktop)
        val many = (1L..2000L).map { Item(it, Kind.APP, DESKTOP, 0, 2000, 0, pkg = "a.b", cls = "a.b.M$it") }
        val t0 = System.nanoTime()
        val out = Layout.fit(many, g, 5)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("fit dauerte $ms ms", ms < 3000)
        assertEquals(2000, out.map { Triple(it.page, it.x, it.y) }.toSet().size)
    }
}
