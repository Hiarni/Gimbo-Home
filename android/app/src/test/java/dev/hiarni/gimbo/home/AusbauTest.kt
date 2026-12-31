package dev.hiarni.gimbo.home

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Widget-Stapel, Halbraster, Dock-Seiten, Gesten je Symbol, Ordner in der App-Übersicht und der Umzug aus anderen Launchern. */
class AusbauTest {
    private fun noOverlap(items: List<Item>) {
        val desk = items.filter { it.onDesktop }
        for (a in desk) for (b in desk) if (a.id < b.id && a.page == b.page)
            assertFalse("Überlappung ${a.id}/${b.id}", Layout.overlaps(a, b.x, b.y, b.w, b.h))
    }

    private fun widget(id: Long, c: Long = DESKTOP, x: Int = 0, wid: Int = id.toInt()) =
        Item(id, Kind.WIDGET, c, 0, x, 0, 2, 2, pkg = "w.x", cls = "w.x.P$id", widget = wid)

    @Test fun widgetStapel() {
        val items = listOf(widget(1), widget(2, c = 1, x = 0), widget(3, c = 1, x = 1), Item(9, Kind.APP, DESKTOP, 0, 3, 3, pkg = "a.b", cls = "a.b.M"))
        assertEquals(listOf(1L, 2L, 3L), Layout.stack(items, 1).map { it.id })
        assertEquals(1L, Layout.stackBase(items, items[2]).id)
        // Mittleres Widget heraus: Reihenfolge bleibt lückenlos
        val a = Layout.removeFromStack(items, 1, 2)
        assertEquals(listOf(1L, 3L), Layout.stack(a, 1).map { it.id })
        assertEquals(0, a.single { it.id == 3L }.x)
        // Basis heraus: das nächste übernimmt Platz, Größe und Rand
        val withPad = items.map { if (it.id == 1L) it.copy(x = 1, y = 2, pad = 7) else it }
        val b = Layout.removeFromStack(withPad, 1, 1)
        val nb = b.single { it.id == 2L }
        assertTrue(nb.onDesktop)
        assertEquals(listOf(1, 2, 2, 2, 7), listOf(nb.x, nb.y, nb.w, nb.h, nb.pad))
        assertEquals(2L, b.single { it.id == 3L }.container)
        assertEquals(listOf(2L, 3L), Layout.stack(b, 2).map { it.id })
        // Entfernen der Basis nimmt den ganzen Stapel mit, nie bleibt ein Widget ohne Platz zurück
        assertEquals(listOf(9L), Layout.remove(items, 1).map { it.id })
        // Ein Widget im Stapel einzeln entfernen räumt nicht wie ein Ordner auf (die Basis bleibt)
        assertEquals(listOf(1L, 3L, 9L), Layout.remove(items, 2).map { it.id }.sorted())
        // Sicherung hin und zurück; Stapel nur auf Widgets des Startbildschirms
        val back = Layout.fromJson(Layout.toJson(items))
        assertEquals(items.map { it.id }.toSet(), back.map { it.id }.toSet())
        val orphan = Layout.fromJson(Layout.toJson(listOf(Item(5, Kind.APP, DESKTOP, pkg = "a.b", cls = "a.b.M"), widget(6, c = 5))))
        assertEquals(listOf(5L), orphan.map { it.id })
        // Höchstens MAX_STACK Widgets je Stapel
        val big = listOf(widget(1)) + (2L..20L).map { widget(it, c = 1, x = it.toInt()) }
        assertEquals(Layout.MAX_STACK, Layout.stack(Layout.fromJson(Layout.toJson(big)), 1).size)
        // App der Basis deinstalliert: nur dieses Widget geht, das nächste rückt nach
        val gone = Layout.removeOne(items, 1)
        assertEquals(listOf(2L, 3L), Layout.stack(gone, 2).map { it.id })
        assertTrue(gone.single { it.id == 2L }.onDesktop)
        assertEquals(listOf(1L, 3L), Layout.stack(Layout.removeOne(items, 2), 1).map { it.id })
        assertEquals(listOf(2L, 3L, 9L), Layout.removeOne(items, 1).map { it.id }.sorted())
        // Dock-Plätze über 50 (drei Seiten × drei Reihen × sieben Plätze) überstehen das Speichern
        val far = Layout.fromJson(Layout.toJson(listOf(Item(40, Kind.APP, DOCK, 0, 62, 0, pkg = "a.b", cls = "a.b.M"))))
        assertEquals(62, far.single().x)
        // Verschieben der Basis: die anderen bleiben dran
        val moved = Layout.drop(items, items[0], Target.Cell(0, 0, 3), Grid(5, 6), 5)
        assertEquals(listOf(1L, 2L, 3L), Layout.stack(moved, 1).map { it.id })
        assertEquals(3, moved.single { it.id == 1L }.y)
    }

    @Test fun halbraster() {
        val apps = (0 until 6).map { Item(it + 1L, Kind.APP, DESKTOP, 0, it % 3, it / 3, pkg = "a.b$it", cls = "a.b$it.M") } +
            Item(20, Kind.WIDGET, DESKTOP, 0, 0, 3, 3, 2, pkg = "w.x", cls = "w.x.P", widget = 3)
        val fine = Grid(10, 12, 2)
        val up = Layout.fit(Layout.rescale(apps, 1, 2), fine, 5)
        noOverlap(up)
        assertEquals(listOf(2, 0), up.single { it.id == 2L }.let { listOf(it.x, it.y) })
        assertTrue(up.filter { it.kind == Kind.APP }.all { it.w == 2 && it.h == 2 })
        assertEquals(listOf(6, 4), up.single { it.id == 20L }.let { listOf(it.w, it.h) })
        // Halb versetzt ablegen: kein Ordner, sondern an genau diese Stelle
        val dropped = Layout.drop(up, up.single { it.id == 1L }, Target.Cell(0, 7, 1), fine, 5)
        noOverlap(dropped)
        assertEquals(listOf(7, 1), dropped.single { it.id == 1L }.let { listOf(it.x, it.y) })
        assertTrue(dropped.none { it.kind == Kind.FOLDER })
        // Genau auf ein anderes Symbol: Ordner in Symbolgröße
        val merged = Layout.drop(up, up.single { it.id == 1L }, Target.Cell(0, 2, 0), fine, 5)
        val f = merged.single { it.kind == Kind.FOLDER }
        assertEquals(listOf(2, 0, 2, 2), listOf(f.x, f.y, f.w, f.h))
        // Aus dem Dock ins Halbraster: wird 2 × 2
        val dockApp = Item(30, Kind.APP, DOCK, 0, 0, 0, pkg = "d.e", cls = "d.e.M")
        val fromDock = Layout.drop(up + dockApp, dockApp, Target.Cell(0, 6, 6), fine, 5)
        assertEquals(listOf(2, 2), fromDock.single { it.id == 30L }.let { listOf(it.w, it.h) })
        // Ordner mit zwei Symbolen, eins heraus: das übrige behält die Größe des Ordners
        val solo = Layout.remove(merged, 1)
        val rest = solo.single { it.id == 3L }
        assertEquals(listOf(true, 2, 2), listOf(rest.onDesktop, rest.w, rest.h))
        assertTrue(solo.none { it.kind == Kind.FOLDER })
        // Zurück aufs grobe Raster: alles wieder 1 × 1, nichts überlappt, nichts geht verloren
        val down = Layout.fit(Layout.rescale(dropped, 2, 1), Grid(5, 6), 5)
        noOverlap(down)
        assertEquals(dropped.size, down.size)
        assertTrue(down.filter { it.kind == Kind.APP }.all { it.w == 1 && it.h == 1 })
        assertEquals(Grid(10, 12, 2), Settings(cols = 5, rows = 6, subgrid = true).grid)
        assertEquals(Settings(subgrid = true), Settings.fromJson(Settings(subgrid = true).toJson()))
    }

    @Test fun dockSeitenUndNeueEinstellungen() {
        val s = Settings(dockPages = 3, dockSlots = 4, dockRows = 2, stackAuto = 10, drawerGroups = "folders", drawerGroupHide = false,
            labelFont = "serif", labelWeight = "bold")
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertEquals(24, s.dockCapacity)
        assertEquals(8, s.dockPerPage)
        val bad = Settings.fromJson(JSONObject("""{"dockPages":9,"stackAuto":999,"drawerGroups":"kreise","labelFont":"comic"}"""))
        assertEquals(1, bad.dockPages)
        assertEquals(Settings().stackAuto, bad.stackAuto)
        assertEquals("tabs", bad.drawerGroups)
        assertEquals(Settings().labelFont, bad.labelFont)
    }

    @Test fun gestenJeSymbol() {
        val folder = Item(1, Kind.FOLDER, DESKTOP, swipe = Action.FIRST, swipeDown = Action.DRAWER, cover = true)
        val kids = listOf(Item(2, Kind.APP, 1, 0, 0, pkg = "a.b", cls = "a.b.M"), Item(3, Kind.APP, 1, 0, 1, pkg = "c.d", cls = "c.d.M"))
        val app = Item(4, Kind.APP, DESKTOP, 0, 1, 0, pkg = "e.f", cls = "e.f.M", swipe = Action.FIRST, swipeDown = "rm -rf", cover = true)
        val back = Layout.fromJson(Layout.toJson(listOf(folder) + kids + app))
        val f = back.single { it.id == 1L }
        assertEquals(Action.FIRST, f.swipe)
        assertEquals(Action.DRAWER, f.swipeDown)
        assertTrue(f.cover)
        val a = back.single { it.id == 4L }
        assertNull(a.swipe)        // „erste App“ nur bei Ordnern
        assertNull(a.swipeDown)    // fremder Befehl fällt weg
        assertFalse(a.cover)
    }

    @Test fun umzugAusAnderemLauncher() {
        assertEquals(Triple("com.foo", "com.foo.Main", null), LauncherImport.parseIntent("#Intent;action=android.intent.action.MAIN;component=com.foo/.Main;end"))
        assertEquals(Triple("com.bar", "x.Y", null), LauncherImport.parseIntent("#Intent;component=com.bar/x.Y;end"))
        assertEquals(Triple("com.chat", null, "neu chat"), LauncherImport.parseIntent("#Intent;package=com.chat;S.shortcut_id=neu%20chat;end"))
        assertEquals(Triple(null, null, null), LauncherImport.parseIntent("kaputt"))

        fun row(id: Long, type: Int, intent: String?, container: Long, screen: Long, x: Int, y: Int, w: Int = 1, h: Int = 1, title: String? = null,
                provider: String? = null, rank: Int = 0) = LauncherImport.Row(id, title, intent, container, screen, x, y, w, h, type, provider, null, rank)
        fun app(p: String) = "#Intent;component=$p/.Main;end"
        val installed = setOf("com.a", "com.b", "com.c", "com.d", "com.w")
        val rows = listOf(
            row(1, 0, app("com.a"), -100, 5, 0, 0),
            row(2, 0, app("com.fehlt"), -100, 5, 1, 0),
            row(3, 2, null, -100, 9, 2, 3, title = "Spiele"),
            row(4, 0, app("com.b"), 3, 0, 0, 0, rank = 1),
            row(5, 0, app("com.c"), 3, 0, 1, 0, rank = 0),
            row(6, 2, null, -100, 9, 0, 0, title = "Leer"),
            row(7, 0, app("com.fehlt"), 6, 0, 0, 0),
            row(8, 0, app("com.d"), 6, 0, 1, 0),
            row(10, 0, app("com.d"), -101, 0, 0, 0),
            row(11, 0, app("com.a"), -101, 4, 4, 0),
            row(12, 4, null, -100, 5, 0, 2, 4, 2, provider = "com.w/.Uhr"),
            row(13, 6, "#Intent;package=com.b;S.shortcut_id=s1;end", -100, 5, 3, 0, title = "Neu"),
            row(14, 1, "#Intent;action=android.intent.action.CALL;end", -100, 5, 4, 0),
        )
        val r = LauncherImport.convert(rows, 0) { pkg, cls, _ -> if (pkg in installed) cls ?: "$pkg.Main" else null }!!
        // Seiten nach Bildschirm-ID: 5 → 0, 9 → 1
        assertEquals(0, r.items.single { it.pkg == "com.a" && it.onDesktop }.page)
        val folder = r.items.single { it.kind == Kind.FOLDER }
        assertEquals("Spiele", folder.label)
        assertEquals(1, folder.page)
        // Reihenfolge im Ordner nach Rang
        assertEquals(listOf("com.c", "com.b"), Layout.children(r.items, folder.id).map { it.pkg })
        // Ordner mit nur einer gültigen App wird zur App an seiner Stelle
        val single = r.items.single { it.pkg == "com.d" && it.onDesktop }
        assertEquals(listOf(1, 0, 0), listOf(single.page, single.x, single.y))
        // Dock mit Lücke: Platz nach Rang
        assertEquals(listOf(0, 4), r.items.filter { it.inDock }.map { it.x }.sorted())
        assertEquals(5, r.dockSlots)
        // Widget als Platzhalter (muss neu verbunden werden), volle Klasse
        val w = r.items.single { it.kind == Kind.WIDGET }
        assertEquals(listOf("com.w", "com.w.Uhr", "-1", "4", "2"), listOf(w.pkg, w.cls, w.widget.toString(), w.w.toString(), w.h.toString()))
        assertEquals("s1", r.items.single { it.kind == Kind.SHORTCUT }.shortcut)
        assertEquals(1, r.shortcuts)
        // Übersprungen: fehlende App (2×), alte Verknüpfung ohne App
        assertEquals(3, r.skipped)
        assertEquals(listOf(4, 4), listOf(r.cols, r.rows)) // die übersprungene Verknüpfung zählt nicht
        assertFalse(r.subgrid)
        // Das Ergebnis ist ein gültiges Layout, auch nach dem Speichern
        val again = Layout.fromJson(Layout.toJson(r.items))
        assertEquals(r.items.size, again.size)
        noOverlap(Layout.fit(r.items, Grid(r.cols, r.rows), r.dockSlots))
        // Sehr breites Raster: Halbraster erkannt
        val wide = LauncherImport.convert(listOf(row(1, 0, app("com.a"), -100, 0, 11, 13)), 0) { p, c, _ -> if (p in installed) c else null }!!
        assertTrue(wide.subgrid)
        assertEquals(listOf(7, 8), listOf(wide.cols, wide.rows)) // das Symbol reicht bis zur halben Zelle 13 bzw. 15
        assertNull(LauncherImport.convert(emptyList(), 0) { _, _, _ -> null })
        assertNull(LauncherImport.convert(listOf(row(1, 0, app("com.fehlt"), -100, 0, 0, 0)), 0) { _, _, _ -> null })
        assertNotNull(r)
    }

    @Test fun umzugDockSeitenUndLayoutExport() {
        fun row(id: Long, type: Int, intent: String?, container: Long, screen: Long, x: Int, provider: String? = null) =
            LauncherImport.Row(id, null, intent, container, screen, x, 0, 1, 1, type, provider, null, 0)
        fun app(p: String) = "#Intent;component=$p/.Main;end"
        val all: (String, String?, Long) -> String? = { p, c, _ -> if (p == "com.teslacoilsw.launcher") "x.Y" else c ?: "$p.Main" }
        // Dock mit Seiten: Platz in cellX, Seite in screen; nur die erste Seite zählt, die übrigen gelten als übersprungen
        val drawer = "#Intent;action=x.ACTION;component=com.teslacoilsw.launcher/.Handler;S.LAUNCHER_ACTION=APP_DRAWER;end"
        val r = LauncherImport.convert(listOf(
            row(1, 0, app("com.a"), -101, 0, 0), row(2, 0, app("com.b"), -101, 0, 1), row(3, 1, drawer, -101, 0, 3),
            row(4, 1, drawer, -101, 2, 2), row(5, 1, drawer, -101, 3, 2),
            row(6, 4, null, -100, 0, 0, provider = "com.teslacoilsw.launcher/#custom-widget-0"),
            row(7, 1, "#Intent;component=com.teslacoilsw.launcher/.Sonst;end", -100, 0, 1),
        ), 0, resolve = all)!!
        assertEquals(listOf(0 to "com.a", 1 to "com.b", 3 to ""), r.items.filter { it.inDock }.sortedBy { it.x }.map { it.x to it.pkg })
        assertEquals(Action.DRAWER, r.items.single { it.kind == Kind.ACTION }.shortcut)
        assertEquals(4, r.skipped) // zwei weitere Dock-Seiten, eigenes Widget und eigene Verknüpfung des Quell-Launchers
        // Halbe Zellen als Kommazahl: alles in halben Zellen
        val (half, placed) = LauncherImport.scaled(listOf(row(1, 0, app("com.a"), -100, 0, 0) to doubleArrayOf(1.5, 2.0, 1.0, 1.0)))
        assertTrue(half)
        assertEquals(listOf(3, 4, 2, 2), placed.single().let { listOf(it.x, it.y, it.w, it.h) })
        assertFalse(LauncherImport.scaled(listOf(row(1, 0, app("com.a"), -100, 0, 0) to doubleArrayOf(1.0, 2.0, 1.0, 1.0))).first)
        // Layout-Export als JSON
        val json = """{"kind":"home","version":1,"columns":7,"rows":7,"subgrid":true,"dockColumns":5,"items":[
            {"placement":{"kind":"dock","page":0,"column":3},"content":{"kind":"folder","title":"Apps","apps":[
                {"component":"com.c/com.c.Main","profile":"personal"},{"component":"com.d/com.d.Start","profile":"personal"},
                {"component":"com.e/com.e.Main","profile":"work"}]}},
            {"placement":{"kind":"dock","page":0,"column":0},"content":{"kind":"app","app":{"component":"com.a/com.a.Main","profile":"personal"}}},
            {"placement":{"kind":"page","page":1,"column":2,"row":4},"content":{"kind":"app","app":{"component":"com.b/com.b.Main","profile":"personal"}}},
            {"placement":{"kind":"dock","page":0,"column":1},"content":{"kind":"etwas"}}]}"""
        val j = LauncherImport.fromHomeJson(json, 0) { p, c, _ -> if (p == "com.fehlt") null else c }!!
        val folder = j.items.single { it.kind == Kind.FOLDER }
        assertEquals(listOf(true, 3, "Apps"), listOf(folder.inDock, folder.x, folder.label))
        assertEquals(listOf("com.c" to "com.c.Main", "com.d" to "com.d.Start"), Layout.children(j.items, folder.id).map { it.pkg to it.cls })
        assertEquals(0, j.items.single { it.pkg == "com.a" }.x)
        assertEquals(listOf(0, 2, 4), j.items.single { it.pkg == "com.b" }.let { listOf(it.page, it.x, it.y) })
        assertEquals(listOf(7, 7, 5), listOf(j.cols, j.rows, j.dockSlots))
        assertEquals(2, j.skipped) // Arbeitsprofil und unbekannter Inhalt
        assertNull(LauncherImport.fromHomeJson("""{"kind":"andere","items":[]}""", 0) { _, c, _ -> c })
        assertNull(LauncherImport.fromHomeJson("kaputt", 0) { _, c, _ -> c })
    }

    /** ZIP im Speicher bauen: Name zu Größe (Nullen, packen sich winzig klein). */
    private fun zip(vararg entries: Pair<String, Int>): java.io.ByteArrayInputStream {
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { z ->
            val chunk = ByteArray(1024 * 1024)
            for ((name, size) in entries) {
                z.putNextEntry(java.util.zip.ZipEntry(name))
                var left = size
                while (left > 0) { val n = minOf(left, chunk.size); z.write(chunk, 0, n); left -= n }
                z.closeEntry()
            }
        }
        return java.io.ByteArrayInputStream(bytes.toByteArray())
    }

    @Test fun umzugZipGrenzen() {
        val work = java.nio.file.Files.createTempDirectory("import").toFile()
        try {
            // ZIP-Bombe: 100 MB entpackt (auch in einem übersprungenen Eintrag) bricht ab
            assertTrue(runCatching { LauncherImport.unzipDbs(zip("bombe.bin" to 100 * 1024 * 1024), work) }.exceptionOrNull() is java.io.IOException)
            // Eine zu große Datenbank wird übersprungen und nicht liegen gelassen
            assertTrue(LauncherImport.unzipDbs(zip("riesig.db" to 33 * 1024 * 1024), work).isEmpty())
            assertFalse(java.io.File(work, "db0.db").exists())
            // Pfade aus dem Archiv werden nie benutzt
            val dbs = LauncherImport.unzipDbs(zip("../../boese.db" to 10), work)
            assertEquals(1, dbs.size)
            assertEquals(work, dbs[0].second.parentFile)
            assertEquals("db0.db", dbs[0].second.name)
            assertFalse(java.io.File(work.parentFile?.parentFile, "boese.db").exists())
            // Mehr als 500 Einträge: was danach kommt, wird nicht mehr gelesen
            val viele = (1..600).map { "x$it.txt" to 1 }.toTypedArray()
            assertTrue(LauncherImport.unzipDbs(zip(*viele, "spaet.db" to 10), work).isEmpty())
        } finally {
            work.deleteRecursively()
        }
    }

    @Test fun zurueckAufDenEigenenOrdner() {
        val grid = Grid(4, 5)
        val f = Item(10, Kind.FOLDER, DESKTOP, 0, 2, 2, label = "Social")
        val a = Item(1, Kind.APP, 10, 0, 0, 0, pkg = "a.b1", cls = "a.b1.Main")
        val b = Item(2, Kind.APP, 10, 0, 1, 0, pkg = "a.b2", cls = "a.b2.Main")
        val items = listOf(f, a, b)
        // Aus dem Zweier-Ordner gezogen und wieder auf ihm losgelassen: alles bleibt, Name inklusive
        assertEquals(items, Layout.drop(items, a, Target.Cell(0, 2, 2), grid, 5))
        val d = f.copy(container = DOCK, page = 0, x = 1, y = 0)
        assertEquals(listOf(d, a, b), Layout.drop(listOf(d, a, b), a, Target.Dock(1), grid, 5))
    }

    @Test fun fremdeDateiOhneLeereOrdner() {
        val leer = Item(10, Kind.FOLDER, DESKTOP, 0, 0, 0)
        val nurAktion = Item(11, Kind.ACTION, 10, 0, 0, 0, shortcut = Action.DRAWER)
        val einer = Item(20, Kind.FOLDER, DESKTOP, 0, 3, 3)
        val app = Item(21, Kind.APP, 20, 0, 0, 0, pkg = "a.b", cls = "a.b.Main")
        val aktion = Item(22, Kind.ACTION, 20, 0, 1, 0, shortcut = Action.DRAWER)
        val out = Layout.fromJson(Layout.toJson(listOf(leer, nurAktion, einer, app, aktion)))
        // Leerer Ordner fällt weg, der mit nur einer App wird zur App an seiner Stelle
        assertEquals(1, out.size)
        assertEquals(Kind.APP, out[0].kind)
        assertEquals(DESKTOP, out[0].container)
        assertEquals(3 to 3, out[0].x to out[0].y)
    }

    @Test fun sucheUndAppsObenAnpassbar() {
        val s = Settings(searchStyle = "glass", searchShape = "square", searchButtons = listOf(Action.CALENDAR, Action.APP + "a.b/a.b.M#0", Action.STORE), searchWeb = false, drawerSearchStyle = "line",
            drawerSearchShape = "rounded", drawerTopKind = "frequent", drawerTopRows = 3, drawerTopStyle = "card", drawerHeaders = false, drawerTabs = "text")
        assertEquals(s, Settings.fromJson(s.toJson()))
        // Fremde oder kaputte Werte fallen auf den Standard zurück
        val bad = Settings.fromJson(JSONObject().put("searchStyle", "neon").put("drawerTopRows", 9).put("drawerTabs", ""))
        assertEquals(Settings().searchStyle, bad.searchStyle)
        assertEquals(1, bad.drawerTopRows)
        assertEquals("chips", bad.drawerTabs)
        // Höchstens vier Knöpfe, unbekannte Aktionen und „nichts“ fallen weg
        val many = Settings.fromJson(JSONObject().put("searchButtons", org.json.JSONArray(listOf("camera", "boom", "none", "store", "calendar", "browser", "settings"))))
        assertEquals(listOf(Action.CAMERA, Action.STORE, Action.CALENDAR, Action.BROWSER), many.searchButtons)
    }

    @Test fun meistgenutztVorZuletztBenutzt() {
        Usage.data.value = mapOf("a" to (9 to 100L), "b" to (2 to 900L), "c" to (9 to 500L))
        assertEquals(listOf("c", "a", "b"), Usage.frequent(3))
        assertEquals(listOf("b", "c", "a"), Usage.recent(3))
        Usage.data.value = emptyMap()
    }

    @Test fun suchleisteAlsElementImRaster() {
        val bar = Item(7, Kind.WIDGET, DESKTOP, 1, 0, 2, 5, 1, pkg = "dev.hiarni.gimbo.home", cls = SEARCH_WIDGET)
        val back = Layout.fromJson(Layout.toJson(listOf(bar)))
        assertEquals(1, back.size)
        assertTrue(back[0].isSearchBar)
        assertEquals(5 to 1, back[0].w to back[0].h)
        // Schmaleres Raster: die Leiste wird nur kürzer, nicht verworfen
        val fit = Layout.fit(back, Grid(4, 6), 5)
        assertEquals(4, fit.single().w)
        assertFalse(Item(8, Kind.WIDGET, DESKTOP, pkg = "a.b", cls = "a.b.W").isSearchBar)
        val s = Settings(drawerSearch = "off", drawerSearchButtons = listOf(Action.CALENDAR))
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test fun ordnerUmsortieren() {
        val f = Item(1, Kind.FOLDER, DESKTOP)
        val kids = (0..3).map { Item(10L + it, Kind.APP, 1, x = it, pkg = "a.b$it", cls = "a.b$it.M") }
        val out = Layout.reorder(listOf(f) + kids, 1, 10, 2)
        assertEquals(listOf(11L, 12L, 10L, 13L), Layout.children(out, 1).map { it.id })
        // Über das Ende hinaus: ans Ende
        assertEquals(listOf(11L, 12L, 13L, 10L), Layout.children(Layout.reorder(listOf(f) + kids, 1, 10, 99), 1).map { it.id })
    }

    @Test fun eigeneReihenfolgeUndGruppenSymbol() {
        val s = Settings(drawerSort = "custom", drawerOrder = listOf("b/b.M#0", "a/a.M#0"), drawerNewTop = true,
            icons = mapOf("group:Spiele" to "#2FA36B", "group:Fotos" to "glyph:camera:4A68C9:tonal"))
        assertEquals(s, Settings.fromJson(s.toJson()))
        // Farbe nur für Gruppen, nicht für Apps
        val bad = Settings.fromJson(JSONObject().put("icons", JSONObject().put("a/a.M#0", "#2FA36B")).put("drawerOrder", org.json.JSONArray(listOf("x", "x", ""))))
        assertEquals(emptyMap<String, String>(), bad.icons)
        assertEquals(listOf("x"), bad.drawerOrder)
    }

    @Test fun ordnerMitEigenemSymbol() {
        val f = Item(1, Kind.FOLDER, DESKTOP, icon = "glyph:camera:4A68C9:tonal")
        val back = Layout.fromJson(Layout.toJson(listOf(f, Item(2, Kind.APP, 1, pkg = "a.b", cls = "a.b.M"), Item(3, Kind.APP, 1, x = 1, pkg = "c.d", cls = "c.d.M"))))
        assertEquals("glyph:camera:4A68C9:tonal", back.first { it.id == 1L }.icon)
    }

    @Test fun reihenfolgeBehaeltVerborgeneApps() {
        // „b“ ist ausgeblendet: es bleibt hinter „a“, auch wenn „c“ nach vorn gezogen wird
        assertEquals(listOf("c", "a", "b", "d"), mergeOrder(listOf("a", "b", "c", "d"), listOf("c", "a", "d")))
        // Fehlt der Anfang, bleibt er vorn
        assertEquals(listOf("x", "d", "c"), mergeOrder(listOf("x", "c", "d"), listOf("d", "c")))
        assertEquals(listOf("a"), mergeOrder(emptyList(), listOf("a")))
    }

    @Test fun gruppenSchluesselSprachunabhaengig() {
        assertEquals(groupKey("Spiele"), groupKey("Games"))
        assertEquals("group:Arbeit", groupKey("Arbeit"))
    }

    @Test fun eigeneReihenfolgeSortiert() {
        val apps = listOf("zug", "alpha", "neu2", "mail", "neu1")
        val order = listOf("mail", "zug", "alpha", "weg")
        // Bekannte nach der Reihenfolge, neue A–Z dahinter; „weg“ (deinstalliert) stört nicht
        assertEquals(listOf("mail", "zug", "alpha", "neu1", "neu2"), customOrder(apps, { it }, order, false) { it.sorted() })
        assertEquals(listOf("neu1", "neu2", "mail", "zug", "alpha"), customOrder(apps, { it }, order, true) { it.sorted() })
        // Noch keine Reihenfolge: alles wie A–Z
        assertEquals(apps.sorted(), customOrder(apps, { it }, emptyList(), false) { it.sorted() })
    }

    @Test fun lizenztextUmbrechen() {
        val gpl = java.io.File("../../LICENSE").readText()
        val r = reflowLicense(gpl)
        // Absätze werden eine Zeile, Abschnitte und Aufzählungen bleiben eigene Zeilen
        assertTrue(r.lines().any { it.trim() == "The GNU General Public License is a free, copyleft license for software and other kinds of works." })
        assertTrue(r.lines().any { it.trim() == "0. Definitions." })
        assertTrue(r.lines().any { it.startsWith("a) The work must carry prominent notices") && it.endsWith("relevant date.") })
        assertTrue(!r.contains("\n\n\n"))
        val apache = reflowLicense(java.io.File("../../LICENSES/Apache-2.0.txt").readText())
        assertTrue(apache.lines().any { it.startsWith("(a) You must give any other recipients of the Work or Derivative Works a copy of this License; and") })
    }

    @Test fun randBlaetternUndDockPlaetze() {
        fun o(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
        // Hochkant 1080 px breit, Raster mit 16 px Rand, Dock unten mit 5 Plätzen in 2 Reihen
        val g = Geometry().apply { width = 1080f; height = 2400f; grid = androidx.compose.ui.geometry.Rect(16f, 100f, 1064f, 2000f); dock = androidx.compose.ui.geometry.Rect(0f, 2050f, 1080f, 2250f) }
        assertEquals(1, edgeDir(g, o(1075f, 800f), false)) // ganz am rechten Rand, hinter dem Raster
        assertEquals(1, edgeDir(g, o(1040f, 800f), false))
        assertEquals(-1, edgeDir(g, o(3f, 800f), false))
        assertEquals(0, edgeDir(g, o(540f, 800f), false))
        assertEquals(0, edgeDir(g, o(1075f, 2100f), false)) // unter dem Raster (Dock)
        val s = Settings(dockSlots = 5, dockRows = 2)
        assertEquals(3 to 1, dockCell(g, s, o(3.5f * 216f, 2200f)))
        // Handy quer: Dock rechts, Plätze untereinander, Reihen nebeneinander
        val q = Geometry().apply { width = 2340f; height = 1080f; dockSide = true; grid = androidx.compose.ui.geometry.Rect(100f, 60f, 2000f, 1000f); dock = androidx.compose.ui.geometry.Rect(2040f, 0f, 2240f, 1080f) }
        assertEquals(0, edgeDir(q, o(2100f, 500f), false)) // über dem seitlichen Dock nicht blättern
        assertEquals(1, edgeDir(q, o(1980f, 500f), false))
        assertEquals(-1, edgeDir(q, o(40f, 500f), false)) // unter der Notch links
        assertEquals(4 to 1, dockCell(q, s, o(2200f, 1070f)))
        assertEquals(0 to 0, dockCell(q, s, o(2050f, 10f)))
    }

    @Test fun neueOptikOptionen() {
        val s = Settings(shape = "flower", folderShape = "hexagon", folderStyle = "fan", folderBg = "black", folderBorder = true, folderPos = "custom", folderY = 70,
            badgeShape = "square", badgeStyle = "glow", badgeEdge = "outside", badgeColor = "teal",
            searchStyle = "clear", searchAlpha = 55, searchHeight = 40, searchHint = false, searchIcon = false, searchDate = "end", searchTint = "accent")
        assertEquals(s, Settings.fromJson(s.toJson()))
        val bad = Settings.fromJson(JSONObject().put("shape", "stern").put("folderPos", "irgendwo").put("folderY", 300).put("badgeStyle", "neon")
            .put("badgeEdge", "").put("searchAlpha", -5).put("searchHeight", 200).put("searchDate", "gestern").put("folderStyle", "wolke"))
        val d = Settings()
        assertEquals(d.shape, bad.shape)
        assertEquals(d.folderPos, bad.folderPos)
        assertEquals(d.folderY, bad.folderY)
        assertEquals(d.badgeStyle, bad.badgeStyle)
        assertEquals(d.badgeEdge, bad.badgeEdge)
        assertEquals(d.searchAlpha, bad.searchAlpha)
        assertEquals(d.searchHeight, bad.searchHeight)
        assertEquals(d.searchDate, bad.searchDate)
        assertEquals(d.folderStyle, bad.folderStyle)
    }

    @Test fun ordnerFensterStelle() {
        // Bildschirm 2000 px, Fenster 600 px, Leisten oben 100 und unten 150
        fun top(pos: String, percent: Int = 50, icon: Float? = null, bottom: Float = 0f, ph: Int = 600) = folderTop(pos, percent, icon, bottom, 2000, ph, 100, 150)
        assertEquals(700, top("center"))
        assertEquals(100, top("top"))
        assertEquals(1100, top("bottom", bottom = 1700f)) // bündig über dem Dock
        assertEquals(1250, top("bottom")) // ohne Dock (Gruppen der App-Übersicht): über der Navigationsleiste
        assertEquals(1100, top("custom", 70))
        assertEquals(100, top("custom", 10)) // nicht unter die Statusleiste
        assertEquals(1250, top("icon", icon = 1950f)) // Symbol ganz unten: nicht unter die Navigationsleiste
        assertEquals(700, top("icon")) // Lage unbekannt: Mitte
        assertEquals(0, top("center", ph = 2400)) // höher als der Bildschirm: oben bündig
        assertEquals(1200, folderTop("dock", 50, null, 1700f, 2000, 600, 100, 150, dockTop = 1800f)) // knapp über dem Dock, nicht über dem Raster-Ende
        assertEquals(1250, folderTop("dock", 50, null, 1700f, 2000, 600, 100, 150)) // ohne Dock: unten
        assertEquals(1250, top("screen", bottom = 1700f))
    }

    @Test fun ordnerFensterWaagrecht() {
        // Bildschirm 1000 px, Fenster 400 px, seitliche Leisten links 30 und rechts 20
        fun left(a: String, percent: Int = 50, icon: Float? = null, pw: Int = 400) = folderLeft(a, percent, icon, 1000, pw, 30, 20)
        assertEquals(300, left("center"))
        assertEquals(30, left("left"))
        assertEquals(580, left("right"))
        assertEquals(580, left("icon", icon = 990f)) // Symbol am Rand: Fenster bleibt ganz sichtbar
        assertEquals(300, left("icon")) // Lage unbekannt: Mitte
        assertEquals(30, left("custom", 0))
        assertEquals(500, left("custom", 70))
        assertEquals(0, left("center", pw = 1200)) // breiter als der Bildschirm: links bündig
    }

    @Test fun sucheUndOrdnerOptionen() {
        val s = Settings(searchBar = "dock", searchWidth = 80, searchButtons = listOf(Action.CALENDAR, Action.STORE, Action.CAMERA, Action.ASSISTANT),
            buttonIcons = mapOf(Action.STORE to "cart"), drawerSearchStyle = "clear", drawerSearchAlpha = 60, drawerSearchHeight = 40, drawerSearchHint = false,
            drawerSearchIcon = false, drawerSearchTint = "white", folderPos = "dock", folderAlign = "custom", folderX = 30, folderWidth = 80, folderMargin = 8,
            folderFrame = "accent", folderCorner = "none", folderTitleStyle = "small", folderDim = 0, folderGap = "wide", folderPanel = "black")
        assertEquals(s, Settings.fromJson(s.toJson()))
        val bad = Settings.fromJson(JSONObject().put("searchBar", "mitte").put("searchWidth", 20).put("folderWidth", 20).put("folderAlign", "oben")
            .put("folderDim", 99).put("buttonIcons", JSONObject().put(Action.STORE, "Wagen!").put("unbekannt", "cart"))
            .put("searchButtons", org.json.JSONArray(listOf(Action.CALENDAR, Action.STORE, Action.CAMERA, Action.ASSISTANT, Action.SETTINGS))))
        val d = Settings()
        assertEquals(d.searchBar, bad.searchBar)
        assertEquals(d.searchWidth, bad.searchWidth)
        assertEquals(d.folderWidth, bad.folderWidth)
        assertEquals(d.folderAlign, bad.folderAlign)
        assertEquals(d.folderDim, bad.folderDim)
        assertEquals(emptyMap<String, String>(), bad.buttonIcons)
        assertEquals(Settings.MAX_BUTTONS, bad.searchButtons.size)
        assertEquals(Glyphs.vector("cart"), buttonGlyph(Action.STORE, mapOf(Action.STORE to "cart")))
        assertEquals(Actions.icon(Action.STORE), buttonGlyph(Action.STORE, mapOf(Action.STORE to "gibtsnicht"))) // unbekanntes Zeichen: Standard
        // Zeichen entfernter Knöpfe werden nicht mitgespeichert, die Liste wächst nicht
        val stale = Settings(searchButtons = listOf(Action.CALENDAR), drawerSearchButtons = listOf(Action.STORE),
            buttonIcons = mapOf(Action.CALENDAR to "star", Action.STORE to "cart", Action.CAMERA to "photos"))
        assertEquals(mapOf(Action.CALENDAR to "star", Action.STORE to "cart"), Settings.fromJson(stale.toJson()).buttonIcons)
    }

    @Test fun ordnerSpalten() {
        // Gilt für Ordner des Startbildschirms und Gruppen-Ordner der App-Übersicht gleich
        assertEquals(2, folderColumns(3, Settings()))
        assertEquals(3, folderColumns(7, Settings()))
        assertEquals(4, folderColumns(12, Settings()))
        assertEquals(4, folderColumns(3, Settings(), full = true))
        assertEquals(5, folderColumns(3, Settings(folderCols = 5)))
    }

    @Test fun sicherungenGetrenntGekuerzt() {
        // Sieben Versuche mit dem Umzug dürfen keine Tagessicherung verdrängen
        val days = (1..7).map { "auto-2026-12-%02d.json".format(it) }
        val snaps = (1..7).map { "auto-2026-12-21-1200%02d-import.json".format(it) } + "auto-2026-12-21-130000-load.json"
        val names = (days + snaps).sortedDescending()
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).parse("2026-12-21 14:00")!!.time
        // Junge Stände bleiben bis zu zehn, auch der Ausgangsstand vor dem ersten Versuch
        assertTrue(Store.surplus(names, now).isEmpty())
        val many = (1..12).map { "auto-2026-12-20-1000%02d-load.json".format(it) }.sortedDescending()
        assertEquals(listOf("auto-2026-12-20-100002-load.json", "auto-2026-12-20-100001-load.json"), Store.surplus(many, now))
        // Ältere als sieben Tage gehen, die neuesten drei bleiben immer
        val old = (1..5).map { "auto-2026-11-0${it}-090000-import.json" }.sortedDescending()
        assertEquals(old.drop(3), Store.surplus(old, now))
        assertEquals(listOf("auto-2026-11-01-090000-import.json"), Store.surplus((old.take(2) + snaps.take(1) + old.drop(4)).sortedDescending(), now))
        // Mehr als sieben Tage: der älteste Tag geht
        assertEquals(listOf("auto-2026-11-30.json"), Store.surplus((days + "auto-2026-11-30.json").sortedDescending(), now))
    }

    @Test fun ordnerLageBeimWischen() {
        val g = Geometry().apply { width = 1080f; height = 2400f; cellW = 200f; cellH = 300f; grid = androidx.compose.ui.geometry.Rect(40f, 100f, 1040f, 2000f); dock = androidx.compose.ui.geometry.Rect(0f, 2050f, 1000f, 2250f) }
        val s = Settings(dockSlots = 5, dockRows = 1)
        val desk = Item(1, Kind.FOLDER, DESKTOP, 0, 2, 3, 1, 1)
        assertEquals(androidx.compose.ui.geometry.Rect(440f, 1000f, 640f, 1300f), itemRect(g, s, desk))
        val dock = Item(2, Kind.FOLDER, DOCK, x = 3)
        assertEquals(androidx.compose.ui.geometry.Rect(600f, 2050f, 800f, 2250f), itemRect(g, s, dock))
        assertNull(itemRect(g, s.copy(dock = false), dock))
        assertNull(itemRect(g, s, Item(3, Kind.APP, 1L)))
    }

    @Test fun ordnerAppsAuswaehlen() {
        val f = Item(10, Kind.FOLDER, DESKTOP, 0, 1, 1)
        val a = Item(11, Kind.APP, 10, x = 0, pkg = "a", cls = "a.M")
        val b = Item(12, Kind.APP, 10, x = 1, pkg = "b", cls = "b.M")
        val sc = Item(13, Kind.SHORTCUT, 10, x = 2, pkg = "c", shortcut = "neu")
        val items = listOf(f, a, b, sc)
        // b ab, d dazu: Verknüpfung bleibt, d hinten, Reihenfolge lückenlos
        val out = Layout.setFolderApps(items, 10, listOf(Triple("a", "a.M", 0L), Triple("d", "d.M", 0L)))
        val kids = Layout.children(out, 10)
        assertEquals(listOf("a", "c", "d"), kids.map { it.pkg })
        assertEquals(listOf(0, 1, 2), kids.map { it.x })
        // Nur eine App übrig: der Ordner löst sich auf, sie nimmt seinen Platz
        val one = Layout.setFolderApps(listOf(f, a, b), 10, listOf(Triple("b", "b.M", 0L)))
        assertTrue(one.none { it.id == 10L })
        assertEquals(DESKTOP to (1 to 1), one.single().let { it.container to (it.x to it.y) })
        // Nichts gewählt: der Ordner ist weg
        assertTrue(Layout.setFolderApps(listOf(f, a, b), 10, emptyList()).isEmpty())
        // App, die die Liste gerade nicht kennt (pausiertes Arbeitsprofil), bleibt im Ordner
        val kept = Layout.setFolderApps(items, 10, listOf(Triple("a", "a.M", 0L)), known = setOf("a/a.M#0"))
        assertEquals(listOf("a", "b", "c"), Layout.children(kept, 10).map { it.pkg })
    }

    @Test fun verknuepfungAlsAktion() {
        val a = Action.shortcut("org.mozilla.firefox", "private/tab", 0L)
        assertEquals(Triple("org.mozilla.firefox", "private/tab", 0L), Action.parseShortcut(a))
        assertNull(Action.parseShortcut("sc:x/org.a"))
        assertNull(Action.parseShortcut("sc://id"))
        // Bleibt beim Sichern und Laden erhalten; Kaputtes fällt auf den Standard zurück
        assertEquals(a, Settings.fromJson(Settings(swipeUp = a).toJson()).swipeUp)
        assertEquals(Settings().swipeUp, Settings.fromJson(JSONObject().put("swipeUp", "sc:kaputt")).swipeUp)
        assertTrue(Layout.validSwipe(a, Kind.APP))
    }

    @Test fun suchEinstellungen() {
        val s = Settings(searchHidden = false, searchFiles = true, searchStore = false)
        val back = Settings.fromJson(s.toJson())
        assertFalse(back.searchHidden)
        assertTrue(back.searchFiles)
        assertFalse(back.searchStore)
        assertTrue(Settings().searchHidden && Settings().searchShortcuts && !Settings().searchFiles)
        assertFalse(Settings(twoUp = Action.NONE, twoDown = Action.NONE, pinch = Action.NONE, spread = Action.NONE).twoFingerGestures)
        // Filter-Knopf: neu vorn bei älteren Ständen, danach bleibt die eigene Wahl (auch ohne Filter)
        val old = Settings(drawerSearchButtons = listOf(Action.ASSISTANT)).toJson().apply { remove("drawerFilter") }
        assertEquals(listOf(Action.FILTER, Action.ASSISTANT), Settings.fromJson(old).drawerSearchButtons)
        assertEquals(listOf(Action.ASSISTANT), Settings.fromJson(Settings(drawerSearchButtons = listOf(Action.ASSISTANT)).toJson()).drawerSearchButtons)
        // Vier eigene Knöpfe: keiner wird für den Filter verdrängt
        val four = listOf(Action.ASSISTANT, Action.CALENDAR, Action.STORE, Action.CAMERA)
        val full = Settings(drawerSearchButtons = four).toJson().apply { remove("drawerFilter") }
        assertEquals(four, Settings.fromJson(full).drawerSearchButtons)
        // Filter gilt nur für eingeschaltete Arten und nur mit Filter-Knopf
        assertEquals(SearchScope.CONTACTS, SearchScope.effective(SearchScope.CONTACTS, Settings(searchContacts = true)))
        assertEquals(SearchScope.ALL, SearchScope.effective(SearchScope.CONTACTS, Settings(searchContacts = false)))
        assertEquals(SearchScope.ALL, SearchScope.effective(SearchScope.CONTACTS, Settings(searchContacts = true, drawerSearchButtons = listOf(Action.ASSISTANT))))
        // Filter-Knopf auch in der Suchleiste des Startbildschirms: bleibt beim Laden erhalten und der Filter gilt
        val home = Settings(searchContacts = true, drawerSearchButtons = listOf(Action.ASSISTANT), searchButtons = listOf(Action.FILTER, Action.ASSISTANT))
        assertEquals(listOf(Action.FILTER, Action.ASSISTANT), Settings.fromJson(home.toJson()).searchButtons)
        assertEquals(SearchScope.CONTACTS, SearchScope.effective(SearchScope.CONTACTS, home))
    }

    @Test fun ziehenHaeltAusgangsseite() {
        // Ohne Endlos: von Seite 0 bis zur neuen Seite (Index = Seitenzahl) bleibt Seite 0 im Fenster
        for (pages in 1..12) assertTrue(keptPages(loop = false, pages = pages) >= pages)
        // Endlos: die Ausgangsseite bleibt im Fenster, wie weit man sich auch entfernt; jede Seite hat um die Mitte genau eine echte Kopie
        for (pages in 2..12) {
            for (away in 0..pages * 3) assertTrue(keptPages(loop = true, pages = pages, away = away) >= away)
            // Das Anheben allein baut keine Seite zusätzlich auf
            assertEquals(keptPages(loop = true, pages = pages), keptPages(loop = true, pages = pages, away = 0))
            assertTrue(keptPages(loop = true, pages = pages) < pages)
            val c = pages * 500
            for (left in listOf(false, true)) {
                val live = (c - pages..c + pages).filter { isLiveCopy(it, c, pages, left) }
                assertEquals((0 until pages).toSet(), live.map { it % pages }.toSet())
                assertEquals(pages, live.size)
                // Die Nachbarseite in Blätter-Richtung ist immer echt
                assertTrue(isLiveCopy(if (left) c - 1 else c + 1, c, pages, left))
            }
        }
    }

    @Test fun ausgeblendeteGeschuetzt() {
        val keys = listOf("bank/bank.Main#0", "chat/chat.Main#0", "chat/chat.Pay#0", "bank/bank.Main#10")
        // Ein Paket gilt nur als ausgeblendet, wenn alle seine Einträge im Profil ausgeblendet sind
        assertEquals(setOf("bank#0"), hiddenPackages(keys, setOf("bank/bank.Main#0", "chat/chat.Main#0")))
        assertTrue(hiddenPackages(keys, emptySet()).isEmpty())
        // Ausblenden nimmt die App aus eigenen Gruppen, Einblenden lässt die Gruppen in Ruhe
        val s = Settings(groups = listOf("Geld" to setOf("bank/bank.Main#0", "chat/chat.Pay#0"))).hide("bank/bank.Main#0")
        assertEquals(setOf("bank/bank.Main#0"), s.hidden)
        assertEquals(setOf("chat/chat.Pay#0"), s.groups.single().second)
    }

    @Test fun verknuepfungenAngeheftet() {
        val geste = Action.shortcut("org.mozilla.firefox", "private", 0L)
        val knopf = Action.shortcut("com.chat", "anna", 10L)
        val items = listOf(
            Item(1, Kind.SHORTCUT, DESKTOP, 0, 0, 0, pkg = "com.chat", shortcut = "bob"),
            Item(2, Kind.APP, DESKTOP, 0, 1, 0, pkg = "a", cls = "a.M", swipe = Action.shortcut("com.chat", "bob", 0L)),
        )
        val t = pinTargets(Settings(swipeUp = geste, searchButtons = listOf(knopf)), items)
        assertEquals(setOf("private"), t["org.mozilla.firefox" to 0L])
        assertEquals(setOf("bob"), t["com.chat" to 0L])
        assertEquals(setOf("anna"), t["com.chat" to 10L])
    }

    /** Animationen (Zurück, Home-Taste, Ablegen) brauchen die Bild-Uhr von Compose: lifecycleScope allein ließ Zurück abstürzen. */
    @Test fun animationenMitBildUhr() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeActivity.kt").readText()
        val bad = Regex("""[(,]\s*lifecycleScope\s*[,)]""").findAll(src).map { it.value }.toList()
        assertTrue("lifecycleScope direkt an die Oberfläche gegeben: $bad", bad.isEmpty())
        assertTrue(src.contains("AndroidUiDispatcher.Main"))
    }

    /** Eigene Bilder, auf die eine lokale Sicherung verweist, gelten beim Aufräumen als benutzt. */
    @Test fun bilderInSicherungen() {
        val s = Settings(icons = mapOf("a/a.M#0" to "file:0123abcd.png", "b/b.M#0" to "pack:p.q:ic_b"))
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "c", cls = "c.M", icon = "file:feedbeef99.png"))
        val text = JSONObject().put("settings", s.toJson()).put("items", Layout.toJson(items)).toString(2)
        assertEquals(setOf("0123abcd.png", "feedbeef99.png"), iconFilesIn(text))
        assertTrue(iconFilesIn("{}").isEmpty())
    }

    /** Geschützte ausgeblendete Apps erscheinen in keiner Auswahlliste, auch nicht als schon gewählte. */
    @Test fun auswahlOhneGeschuetzte() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        val picker = src.substringAfter("fun AppIconPicker(").substringBefore("\n}\n")
        assertTrue("Symbol einer anderen App ohne Schutz", picker.contains("pickableApps()"))
        val select = src.substringAfter("fun AppSelectDialog(").substringBefore("\n}\n")
        assertFalse("Schon gewählte geschützte Apps sichtbar", select.contains("it.key in sel }"))
        assertTrue(select.contains("hiddenLocked()"))
    }

    /** Einstellungen: Unterseite übersteht Drehen, Umzug läuft unabhängig von der Seite, fremde Extras stürzen nicht ab. */
    @Test fun einstellungenNeuaufbau() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(Regex("""var stack by [\w.]*rememberSaveable""").containsMatchIn(src))
        assertTrue(src.contains("runCatching { intent.getStringExtra(\"page\") }"))
        val confirm = src.substringAfter("t(\"Übernehmen\", \"Import\")").substringBefore("dismissButton")
        assertTrue("Umzug am Seitenrahmen", confirm.contains("RestoreScope.launch") && !confirm.contains("scope.launch"))
        assertFalse(Regex("""var (pending|foreign) by remember""").containsMatchIn(src))
    }

    /** Dock rastet nach abgebrochenem Rand-Blättern ein; versteckte Widgets nicht in der Liste; Filter-Menü gibt die Tastatur zurück. */
    @Test fun dockWidgetsFilter() {
        val home = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        val dock = home.substringAfter("fun DockBody(").substringBefore("\n}\n")
        assertTrue("Dock bleibt zwischen Seiten stehen", dock.contains("} } finally {") && dock.contains("animateScrollToPage(pager.currentPage)"))
        val over = java.io.File("src/main/java/dev/hiarni/gimbo/home/Overlays.kt").readText()
        assertTrue(over.contains("WIDGET_FEATURE_HIDE_FROM_PICKER"))
        val drawer = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        assertTrue(drawer.substringAfter("fun ScopeButton(").substringBefore("\n}\n").contains("keyboard?.show()"))
    }

    /** Systemabfragen nicht beim Aufbau der Oberfläche; Umzug liest keine Bildspalte. */
    @Test fun ohneHauptthreadAbfragen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertFalse(src("Editing.kt").contains("remember { IconPacks.installed(ctx) }"))
        assertTrue(src("Sheets.kt").substringAfter("fun open(ctx: Context, key: String").substringBefore("\n    }\n").contains("thread("))
        val imp = src("Import.kt")
        assertFalse(imp.contains("SELECT * FROM"))
        assertTrue(imp.contains("PRAGMA table_info(favorites)"))
    }

    /** Eigenes Bild: das Lesen der Größe liefert immer null und darf nicht als Fehler gelten. */
    @Test fun eigenesBildGroesse() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        val f = src.substringAfter("fun saveCustomImage(").substringBefore("\n}\n")
        assertFalse("decodeStream mit inJustDecodeBounds als Fehler gewertet", Regex("""decodeStream\(it, null, bounds\) \}\s*\?:""").containsMatchIn(f))
        assertTrue(f.contains("inJustDecodeBounds = true"))
    }

    /** Home-Taste schließt jedes Fenster; fremde Extras lassen den Startbildschirm nicht abstürzen. */
    @Test fun homeTasteUndFremdeExtras() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeState.kt").readText()
        val close = st.substringAfter("fun closeEdits()").substringBefore("\n    }\n")
        assertTrue(st.substringAfter("fun closeOverlays()").substringBefore("\n    }\n").contains("closeEdits()"))
        for (f in listOf("pickFolder", "pickGroup", "widgetPad")) assertTrue("$f bleibt offen", close.contains("$f = null"))
        val act = java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeActivity.kt").readText()
        assertTrue(act.contains("runCatching { intent?.getBooleanExtra(EXTRA_DRAWER_ORDER"))
        val home = act.substringAfter("override fun onNewIntent(").substringBefore("\n    }\n")
        assertTrue(home.contains("Chooser.ask.value = null") && home.contains("needAccessibility.value = false"))
    }

    /** Neu heißt frisch installiert, auch wenn die alte Liste die App schon kannte; entfernte Profile räumen ihre Symbole. */
    @Test fun neueAppsUndProfile() {
        val u = android.os.Process.myUserHandle()
        val now = 1_000_000_000L
        val a = AppInfo("p", "p.Main", u, 0, "P", false, installed = now - 60_000)
        val old = AppInfo("p", "p.Old", u, 0, "P2", false, installed = now - 86_400_000)
        val other = AppInfo("p", "p.Main", u, 10, "P", false, installed = now - 1000)
        assertEquals(listOf(a), freshApps(listOf(a, old, other), "p", 0, now, emptySet()))
        assertTrue(freshApps(listOf(a), "p", 0, now, setOf(a.key)).isEmpty())
        val items = listOf(
            Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "w", cls = "w.M", user = 10),
            Item(2, Kind.FOLDER, DESKTOP, 0, 1, 0),
            Item(3, Kind.APP, 2, 0, 0, 0, pkg = "w2", cls = "w2.M", user = 10),
            Item(4, Kind.APP, 2, 0, 1, 0, pkg = "a", cls = "a.M"),
            Item(5, Kind.APP, 2, 0, 2, 0, pkg = "b", cls = "b.M"),
        )
        val apps = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue("Neuinstallation nach Deinstallation blockiert", apps.substringAfter("private fun dropPackage").substringBefore("private fun gone").contains("autoAdded.removeAll"))
        val out = withoutUsers(items) { it == 0L }
        assertEquals(listOf(2L, 4L, 5L), out.map { it.id }.sorted())
    }

    /** Einstellungen: Drehen sperrt nicht, Sperre/Regler/Updates folgen dem echten Stand, Rückfallwege führen irgendwohin. */
    @Test fun einstellungenRueckfaelle() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(src.substringAfter("override fun onStop()").substringBefore("\n/**").contains(Regex("""if \(!isChangingConfigurations\) \{[^}]*Guard\.unlocked = false""")))
        assertTrue(src.contains("Guard.secure(ctx) }.also { Seen.secure = it }"))
        assertTrue(src.contains("remember(value, range, step, reset)"))
        assertTrue(src.contains("ACTION_APP_NOTIFICATION_SETTINGS"))
        assertFalse(src.substringAfter("fun rememberSetHome()").substringBefore("\n}\n").contains("openHomeSettings"))
        assertTrue(src.contains("Updater.state == UpdateState.Idle && s.updates"))
    }

    /** Hinweise: eingeschränkte Einstellungen im Bedienungshilfe-Dialog, GitHub-Limit, fehlender Kontaktzugriff. */
    @Test fun hinweiseStimmen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Overlays.kt").contains("Eingeschränkte Einstellungen zulassen"))
        assertTrue(src("Updater.kt").contains("GitHub-Limit erreicht"))
        assertTrue(src("SettingsActivity.kt").contains("ContactSearch.allowed(ctx)"))
        assertTrue(src("Finder.kt").contains("s.searchContacts && contactsOk.value"))
    }

    /** Icon-Paket-Update vergisst gewählte Einzelsymbole, Laden richtet ins Raster aus, Widget-Abfrage gemerkt, Marken aus lösen den Dienst. */
    @Test fun speicherWidgetsMarken() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Icons.kt").substringAfter("fun forget(pkg: String)").substringBefore("\n    }\n").contains("pack:\$pkg:"))
        assertTrue(src("Store.kt").substringAfter("fun init(ctx: Context)").substringBefore("\n    }\n").contains("loadState(dir, ::autoBackups)"))
        assertTrue(src("Store.kt").substringAfter("internal fun layoutFrom(").substringBefore("\n    }\n").contains("Layout.fit("))
        for (f in listOf("Views.kt", "Overlays.kt")) assertFalse("$f fragt bei jedem Neuzeichnen", Regex("""^    val info = Widgets\.info\(""", RegexOption.MULTILINE).containsMatchIn(src(f)))
        assertTrue(src("Badges.kt").contains("requestUnbind()"))
    }

    /** Nach dem Bestätigungsdialog des Installers bleibt der Updater nicht auf „Wird installiert“ stehen. */
    @Test fun updaterNachBestaetigung() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Updater.kt").readText()
        val pending = src.substringAfter("STATUS_PENDING_USER_ACTION ->").substringBefore("STATUS_SUCCESS")
        assertTrue(pending.contains("state = "))
    }

    /** Widgets gesicherter Stände vor Umzug/Laden werden nicht freigegeben, solange der Stand da ist. */
    @Test fun widgetsInStaendenGehalten() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Widgets.kt").contains("pinIds() + pendingId() + held"))
        assertTrue(src("Store.kt").substringAfter("fun snapshot(kind: String)").substringBefore("\n    }\n").contains("hold(f.name"))
    }

    /** Sicherungsordner (Abläufe: FolderBackupTest): Fehlerhinweis folgt dem Ordner; Stand lesen im Hintergrund. */
    @Test fun sicherungsordnerUndStaende() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Store.kt").contains("if (new.backupFolder != old.backupFolder) folderError.value = null"))
        assertFalse(src("SettingsActivity.kt").contains("pending = Store.readBackup(f)"))
    }

    /** App-Wahl ohne geschützte ausgeblendete Apps; gespeicherter Name wird im Hintergrund geholt. */
    @Test fun appWahl() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Sheets.kt").substringAfter("fun options(").substringBefore("\n    }\n").contains("hiddenLocked()"))
        assertFalse(src("SettingsActivity.kt").contains("remember(s.defaults) { Chooser.savedLabel"))
    }

    /** Datum folgt Systemmeldungen, Startbildschirm fest links-nach-rechts, Größe-Ändern mit aktueller Zellgröße. */
    @Test fun datumRichtungGriffe() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("HomeActivity.kt").contains("{ Icons.checkDay(); dayTick.intValue++ }"))
        assertTrue(src("HomeActivity.kt").contains("LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr"))
        assertTrue(src("Overlays.kt").contains("horizontal, vertical, cw, ch)"))
    }

    /** Umzug: Aktionen aus Ordnern landen neben dem Ordner statt darin. */
    @Test fun umzugAktionenNebenOrdner() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Import.kt").readText()
        assertTrue(src.contains("all.partition { it.kind == Kind.ACTION }"))
    }

    /** Sortierung nach Nutzung/Neu ordnet Gleichstand nach eigenen Namen; Dateien-Filter nur mit Zugriff. */
    @Test fun sortierungUndDateienFilter() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Drawer.kt").contains("\"used\" -> az(inTab).sortedByDescending"))
        assertTrue(src("Finder.kt").contains("s.searchFiles && filesOk.value"))
    }

    /** Gesten-Auswahl, Vorschauen, Widget-Liste und „Sicherung speichern“ verraten geschützte ausgeblendete Apps nicht. */
    @Test fun geschuetzteAppsUeberall() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val set = src("SettingsActivity.kt")
        assertTrue(set.contains("items(pickableApps().sortedWith("))
        assertTrue(set.contains("val all = Store.settings.value.let { s -> Apps.list.value.filter { !(s.protectHidden && it.key in s.hidden) } }"))
        assertTrue(set.contains("(previewApps() + Apps.list.value.filter { !(s.protectHidden && it.key in s.hidden) })"))
        assertTrue(set.contains("if (Store.settings.value.protectHidden) save() else opening(ctx) { export.launch"))
        assertTrue(src("Overlays.kt").contains("!in block }"))
    }

    /** Bearbeiten einer gerade fehlenden App behält ihren eigenen Namen. */
    @Test fun eigenerNameFehlendeApp() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        assertTrue(src.contains("Apps.myUser, it.user, \"\", false)"))
    }

    /** Alter Fehler überschreibt keinen neuen Ordner, gelöschte Stände geben Widgets frei. */
    @Test fun ordnerSicherungUndGehalteneWidgets() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val store = src("Store.kt")
        assertTrue(store.contains("if (settings.value.backupFolder == s.backupFolder) { folderError.value = err"))
        assertTrue(store.contains("post { Widgets.cleanup() }"))
        assertTrue(Regex("deleteBackup\\(it\\) }[^\\n]*\\s+// Widgets gelöschter Stände[^\\n]*\\s+Widgets.cleanup\\(").containsMatchIn(src("SettingsActivity.kt")))
    }

    /** Widgets erben die feste Links-nach-rechts-Richtung des Rasters nicht. */
    @Test fun widgetsInSystemrichtung() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Views.kt").readText()
        assertTrue(src.contains("v.layoutDirection = android.view.View.LAYOUT_DIRECTION_LOCALE"))
    }

    /** Einstellungsseiten: Icon-Pakete nach Rückkehr neu, Update-Text bei abgeschalteter Prüfung, Hinweistexte, Systemabfragen im Hintergrund. */
    @Test fun einstellungsseiten() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(src.contains("\"icons\" -> IconsPage(tick, go)"))
        assertTrue(src.contains("Automatische Prüfung ist aus."))
        assertTrue(src.contains("Zugriff fehlt: zweimal antippen und „Zugriff auf alle Dateien“"))
        assertTrue(src.contains("Per langem Druck ausgeblendet, verlassen sie auch ihre Gruppen."))
        assertTrue(src.contains("Für Gesten, Knöpfe und Aktions-Symbole: Sperren, Letzte Apps, Screenshot"))
        for (slow in listOf("remember(tick) { isHome ?: Actions.isDefaultHome", "remember(tick) { Actions.isDefaultHome", "mutableStateOf(Store.autoBackups())", "remember { Changelog.load(ctx) }"))
            assertTrue(slow, !src.contains(slow))
    }

    /** Symbole: Vorschau ohne eigenes Symbol, Paket-Update erneuert auch einzeln gewählte App-Symbole, Abzeichen bei eigenem Symbol, Systemform im Speicher. */
    @Test fun symboleAktuell() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val icons = src("Icons.kt")
        assertTrue(icons.contains("v.startsWith(\"pack:\$pkg:\")) }"))
        assertTrue(icons.contains("getUserBadgedIcon(ic.bitmap.asAndroidBitmap().toDrawable(app.resources)"))
        assertTrue(icons.contains("\"system:\${mask"))
        assertTrue(icons.contains("if (mask.isNotEmpty() && m != mask) refresh()"))
        assertTrue(src("Editing.kt").contains("app != null && s.icons[app.key] != null -> IconImage("))
    }

    /** Übergänge verschieben nur Seiten, die gerade hereingleiten; ruhende Nachbarn bleiben außerhalb des Bildes. */
    @Test fun seitenuebergangNurEineSeite() {
        assertEquals(0f, pageShift(1f), 0f)
        assertEquals(0f, pageShift(-1f), 0f)
        assertEquals(0f, pageShift(2f), 0f)
        assertEquals(0.4f, pageShift(0.4f), 0f)
        assertEquals(-0.7f, pageShift(-0.7f), 0f)
    }

    /** Ordnerwahl verlangt Entsperren, offene Suche folgt dem Schutz, leere Reiter verschwinden. */
    @Test fun schutzAuchOrdnerSucheReiter() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("SettingsActivity.kt").contains("if (s.protectHidden) pickFolder() else opening(ctx) { folder.launch(null) }"))
        assertTrue(src("Finder.kt").contains("s.searchFiles, s.hidden, s.protectHidden, s.searchHidden, loaded)"))
        val drawer = src("Drawer.kt")
        assertTrue(drawer.contains("it.user != Apps.myUser && it.key !in s.hidden"))
        assertTrue(drawer.contains("groups.filter { (_, keys) -> all.any { it.key in keys"))
    }

    /** Entfernte Widgets eines gehaltenen Stands bleiben verbunden. */
    @Test fun ordnerNieInKopieUndGehalteneIds() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Widgets.kt").contains("if (id !in Store.heldWidgets()) runCatching { host.deleteAppWidgetId(id) }"))
    }

    /** Geänderte Darstellung (Abzeichen bei eigenem Symbol) löst die alten Bilder auf der Platte ab. */
    @Test fun symbolBilderNeu() {
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Icons.kt").readText().contains("private const val RENDER = "))
    }

    /** Endlos-Blättern beim Ziehen bleibt nahe der Ausgangsseite; Seitenzahl ändert sich mit dem Aufräumen; Hintergrund nur bei Änderung. */
    @Test fun endlosZiehenUndHintergrund() {
        // 2 Seiten, Start bei 2000: aufgebaut bleiben 1998..2002; der dritte Schritt nach rechts (2003) führte zu weit
        assertEquals(2001, loopFold(2001, 1, 2000, 2))
        assertEquals(2000, loopFold(2002, 1, 2000, 2))
        assertEquals(2000, loopFold(1998, -1, 2000, 2))
        assertEquals(2000, loopFold(2000, 1, 2000, 2))
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertTrue(src.contains("Store.update { it.copy(homePage = t.home, pages = t.count) }"))
        assertTrue(src.contains("if (x == sent && steps == n) return@collect"))
    }

    /** Umzug: Widgets reiner Widget-Pakete bleiben, alte Verknüpfungen nur bei genau passender Seite. */
    @Test fun umzugWidgetsUndAlteVerknuepfungen() {
        fun row(id: Long, type: Int, intent: String?, x: Int, provider: String? = null, title: String? = null) =
            LauncherImport.Row(id, title, intent, -100, 0, x, 0, 1, 1, type, provider, null, 0)
        val rows = listOf(
            row(1, 4, null, 0, provider = "com.akku/.Widget"),
            row(2, 1, "#Intent;component=com.android.settings/.WifiSettings;end", 1, title = "WLAN"),
            row(3, 1, "#Intent;component=com.app/.Main;end", 2, title = "Meine App"),
            row(4, 0, "#Intent;component=com.app/.Main;end", 3),
        )
        val apps = mapOf("com.android.settings" to "com.android.settings.Settings", "com.app" to "com.app.Main")
        val r = LauncherImport.convert(rows, 0, widget = { p, c, _ -> p == "com.akku" && c == "com.akku.Widget" }) { p, c, _ ->
            apps[p]?.let { main -> if (c == main || c == null) main else main } }!!
        assertEquals(1, r.items.count { it.kind == Kind.WIDGET && it.pkg == "com.akku" })
        assertEquals(0, r.items.count { it.label == "WLAN" })
        assertEquals(1, r.items.count { it.label == "Meine App" })
        assertEquals(1, r.skipped)
    }

    /** Update-Prüfung startet nach dem Einschalten; Rechte-, Marken- und Willkommensseite fragen das System im Hintergrund, ohne falsche Zwischenwerte. */
    @Test fun systemstandOhneSpringen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val set = src("SettingsActivity.kt")
        assertTrue(set.contains("LaunchedEffect(s.updates) { if (Updater.state == UpdateState.Idle && s.updates)"))
        assertTrue(set.contains("produceState(Seen.access, tick)"))
        assertFalse(set.contains("Triple(true, true, true)"))
        assertFalse(set.contains("remember(tick) { Badges.allowed(ctx) }"))
        assertFalse(src("Overlays.kt").contains("remember(tick) { Actions.isDefaultHome(ctx) }"))
    }

    /** Rechner: „0.125“ ist keine Tausendergruppe, „Fuß“ wird erkannt, „% von“ zeigt die Eingabe; „Neu“ nach Neuinstallation, Datennutzung. */
    @Test fun rechnerNeuUndDatennutzung() {
        val de = java.util.Locale.GERMANY
        assertEquals("0.125", Calc.plain("0.125", de))
        assertEquals("1000", Calc.plain("1.000", de))
        assertEquals("1", Calc.eval("0.125 * 8", de)?.second)
        assertNotNull(Calc.eval("5 Fuß in m", de))
        assertEquals("15 % von 1.299,99", Calc.eval("15 % von 1.299,99", de)?.first)
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Drawer.kt").contains("Apps.recent(app) && Usage.openedBefore(app)"))
        assertTrue(src("Apps.kt").contains("Usage.forget(pkg, serial)"))
        assertTrue(src("Finder.kt").contains("ACTION_DATA_USAGE_SETTINGS"))
    }

    /** Nachprüfung: halbe Ordner-Sicherung zählt nicht als heil, JSON-Umzug prüft Widgets, Seiten springen nicht, Suche folgt sofort, Widget-Löschen abseits des Hauptthreads. */
    @Test fun nachpruefungRundeZwei() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertFalse(src("Store.kt").contains("DocumentsContract")) // Abläufe: FolderBackupTest
        assertTrue(src("Import.kt").contains("fromHomeJson(text, Apps.serial(Apps.myUser), widgetThere(), installed())"))
        // Reines Widget-Paket ohne Startsymbol: bleibt mit Anbieter-Prüfung erhalten
        val r = LauncherImport.fromHomeJson("""{"kind":"home","version":1,"columns":5,"rows":5,"items":[
            {"placement":{"kind":"page","page":0,"column":0,"row":0,"columnSpan":2,"rowSpan":2},"content":{"kind":"widget","provider":"com.akku/com.akku.Widget"}},
            {"placement":{"kind":"page","page":0,"column":3,"row":0},"content":{"kind":"app","app":{"component":"com.a/com.a.Main","profile":"personal"}}}]}""",
            0, { p, c, _ -> p == "com.akku" && c == "com.akku.Widget" }) { p, c, _ -> if (p == "com.a") c ?: "com.a.Main" else null }!!
        assertEquals(1, r.items.count { it.kind == Kind.WIDGET && it.pkg == "com.akku" })
        assertTrue(src("SettingsActivity.kt").contains("Seen.access = it; Seen.home = it[0]"))
        assertTrue(src("SettingsActivity.kt").contains("produceState(Seen.access?.get(1), tick)"))
        assertTrue(src("Finder.kt").contains("Verknüpfungen dieser Apps sofort weg"))
        assertTrue(src("Widgets.kt").contains("Store.flush { if (id !in Store.heldWidgets())"))
    }

    /** Geschützte Liste: kein Vorschaubild in „Letzte Apps“, gesperrt nie gezeichnet, Liste baut nur sichtbare Zeilen; Such-Schalter ehrlich. */
    @Test fun geschuetzteListeSicher() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(src.contains("if (page == \"hidden\") { if (!hiddenLocked()) HiddenPage(side, tick) }"))
        assertTrue(src.contains("SecureWhileHiddenShown(s.protectHidden)"))
        assertTrue(src.substringAfter("private fun HiddenPage(").substringBefore("private fun HiddenSort").contains("itemsIndexed(apps, key"))
        assertTrue(src.contains("s.searchHidden && !s.protectHidden) { v -> if (!s.protectHidden)"))
    }

    /** Startseite bleibt innerhalb der Seiten, Sicherungen laden nur erlaubte Werte, Seite löschen wie Aufräumen. */
    @Test fun startseiteUndSeitenzahl() {
        val s = Settings.fromJson(org.json.JSONObject("""{"pages":30,"homePage":20,"stackAuto":15}"""))
        assertTrue(s.pages <= Settings.MAX_PAGES)
        assertTrue(s.homePage < s.pages)
        assertTrue(s.stackAuto in Settings.STACK_TICKS)
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Home.kt").contains("else if (cur.homePage !in 0 until cur.pages) Store.update { it.copy(homePage = it.homePage.coerceIn(0, (it.pages - 1).coerceAtLeast(0))) }"))
        assertTrue(src("Editing.kt").contains("s.homePage == p -> p.coerceAtMost(pages - 2).coerceAtLeast(0)"))
        assertTrue(src("SettingsActivity.kt").contains("if (s.keepEmptyPages) Steps(t(\"Anzahl\""))
        assertTrue(src("SettingsActivity.kt").contains("addSearchBar(s.homePage.coerceIn(0,"))
    }

    /** Profil weg: auch seine Widgets (nie die Suchleiste); Deinstallieren räumt Seiten und die eigene Reihenfolge auf. */
    @Test fun profilUndDeinstallierenRaeumenAuf() {
        val items = listOf(
            Item(1, Kind.WIDGET, DESKTOP, 0, 0, 0, 2, 2, pkg = "com.w", cls = "com.w.W", user = 10, widget = 5),
            Item(2, Kind.WIDGET, DESKTOP, 0, 0, 2, 4, 1, pkg = BuildConfig.APPLICATION_ID, cls = SEARCH_WIDGET, user = 10),
            Item(3, Kind.WIDGET, DESKTOP, 0, 2, 0, 2, 2, pkg = "com.w", cls = "com.w.W", user = 0, widget = 6),
        )
        val left = withoutUsers(items) { it == 0L }
        assertEquals(listOf(2L, 3L), left.map { it.id }.sorted())
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(src.contains("Store.edit { items -> tidyPages(items.filter { it.pkg == pkg"))
        assertTrue(src.contains("tidyPages(withoutUsers(items)"))
        assertTrue(src.contains("drawerOrder = s.drawerOrder.filterNot"))
    }

    /** App-Einfrierer „Verstecken“: Android meldet die App als entfernt, obwohl sie noch installiert ist. */
    @Test fun versteckteAppBehaeltEintraege() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        val removed = src.substringAfter("override fun onPackageRemoved(").substringBefore("override fun onPackageChanged(")
        assertTrue(removed.contains("if (gone(pkg, user, false)) dropPackage(pkg, serial(user), new) else Widgets.packagesChanged(listOf(pkg))"))
        // Der einzige andere Weg zu dropPackage bekommt nur, was gone() schon bestätigt hat
        assertEquals(3, Regex("dropPackage\\(").findAll(src).count())
    }

    /** Lehnt Android das Deinstallieren ab, führt Gimbo Home zur App-Info; Abbrechen und Erfolg öffnen nichts. */
    @Test fun deinstallierenAbgelehnt() {
        val failed = android.app.Activity.RESULT_FIRST_USER
        assertTrue("Geräteadministrator", uninstallRefused(failed, -2, 4000))
        assertTrue("Dialog zeigte sich nie", uninstallRefused(failed, null, 120))
        assertTrue("Dialog zeigte sich nie, langsames Handy mit kaltem Paketinstaller", uninstallRefused(failed, null, 700))
        assertFalse("abgebrochen, neuer Dialog", uninstallRefused(failed, null, 3000))
        assertFalse("abgebrochen mit Grund", uninstallRefused(failed, -5, 3000))
        assertFalse("abgebrochen, alter Dialog", uninstallRefused(android.app.Activity.RESULT_CANCELED, null, 100))
        assertFalse("gelöscht", uninstallRefused(android.app.Activity.RESULT_OK, 1, 2000))
        val home = java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeActivity.kt").readText()
        assertTrue(home.contains("if (requestCode == REQ_UNINSTALL) return Apps.uninstallDone(this, resultCode, data)"))
        // Der Hinweis gehört über die App-Info, nicht in die Leiste des Startbildschirms dahinter
        val refused = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText().substringAfter("private fun refused(").substringBefore("fun isSystem(")
        assertTrue(refused.contains("Toast.makeText(ctx.applicationContext") && !refused.contains(" toast(ctx"))
    }

    /** Verknüpfungen aus dem Arbeitsprofil tragen das Koffer-Abzeichen; Rückfall-Symbol nur aus dem eigenen Profil. */
    @Test fun verknuepfungMitAbzeichen() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Icons.kt").readText()
        assertTrue(src.contains("if (info.userHandle != Apps.myUser) bmp = plain(app.packageManager.getUserBadgedIcon("))
        assertTrue(src.contains("Apps.entryOf(pkg, serial)?.let { Apps.info(it.key)?.getIcon(0) }"))
    }

    /** Systemabfragen und Widget-Aufräumen nicht auf dem Hauptthread. */
    @Test fun systemabfragenImHintergrund() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val set = src("SettingsActivity.kt")
        assertFalse(set.contains("remember(tick) { ContactSearch.allowed(ctx) }"))
        assertFalse(set.contains("remember(tick) { FileSearch.allowed(ctx) }"))
        assertFalse(set.contains("remember(tick) { Guard.secure(ctx) }"))
        assertTrue(Regex("Store\\.flush \\{\\s+val held = Store\\.heldWidgets\\(\\)").containsMatchIn(src("Widgets.kt")))
    }

    /** Ablegen auf vollen Seiten legt keine Seite über das Limit an. */
    @Test fun ablegenNichtUeberSeitenLimit() {
        val grid = Grid(2, 2)
        var id = 0L
        // Je Seite ein Widget über das ganze Raster: Ablegen darauf kann keinen Ordner bilden
        val full = (0 until Settings.MAX_PAGES).map { p -> Item(++id, Kind.WIDGET, DESKTOP, p, 0, 0, 2, 2, pkg = "w", cls = "w.W", widget = p) }
        val dockApp = Item(++id, Kind.APP, DOCK, 0, 0, 0, pkg = "d", cls = "c")
        val items = full + dockApp
        val r = Layout.drop(items, dockApp, Target.Cell(Settings.MAX_PAGES - 1, 0, 0), grid, 5)
        assertTrue(r.none { it.onDesktop && it.page >= Settings.MAX_PAGES })
        assertEquals(DOCK, r.single { it.id == dockApp.id }.container)
    }

    /** Übersicht und Bearbeiten: Einblenden statt still aus der Gruppe, Zurück schließt erst das Menü, Ordner-Symbolstil, Sortierung wie die Übersicht, Vorschau wie die Kachel, leere Zelle greift nichts. */
    @Test fun uebersichtUndBearbeitenStimmig() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Overlays.kt").contains("if (app.key in s.hidden) add(Entry(Ic.Show"))
        assertTrue(src("Drawer.kt").contains("BackHandler(openGroup != null && state.menu == null)"))
        assertTrue(src("Drawer.kt").substringAfter("tiles.firstOrNull { it.first == openGroup }").substringBefore("OrderEditor(").contains("LocalIconStyle provides s.folderIcons"))
        assertFalse(src("Editing.kt").contains("sortedBy { Apps.label(it).lowercase() }"))
        assertFalse(src("Overlays.kt").contains("sortedBy { it.label.lowercase() }"))
        for (f in listOf("Sheets.kt", "Icons.kt", "Editing.kt", "Overlays.kt")) assertFalse(f, Regex("sortedBy \\{[^}]*lowercase\\(\\) \\}").containsMatchIn(src(f)))
        assertTrue(src("Editing.kt").contains("it.key in keys && (it.key !in s.hidden || !s.protectHidden)"))
        assertTrue(src("Drawer.kt").contains("raw in order.indices) slot(o, width) else -1"))
    }

    /** Nachprüfung: Widget-Aufräumen entscheidet erst auf dem Hauptthread, Auswahllisten mit entsperrten geschützten Apps sind geschützt, Ablegen sucht auch auf früheren Seiten. */
    @Test fun nachpruefungSchutzUndAufraeumen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val cleanup = src("Widgets.kt").substringAfter("fun cleanup()").substringBefore("fun rebind()")
        assertTrue(cleanup.indexOf("Store.items.value") > cleanup.indexOf(".post {"))
        assertTrue(src("Editing.kt").substringAfter("fun AppSelectDialog(").substringBefore("confirmButton").contains("SecureWhileHiddenShown()"))
        assertTrue(src("SettingsActivity.kt").contains("if (open) SecureWhileHiddenShown()"))
        val grid = Grid(2, 2)
        var id = 0L
        val pages = (0 until Settings.MAX_PAGES).map { p -> Item(++id, Kind.WIDGET, DESKTOP, p, 0, 0, if (p == 1) 1 else 2, 2, pkg = "w", cls = "w.W", widget = p) }
        val dockApp = Item(++id, Kind.APP, DOCK, 0, 0, 0, pkg = "d", cls = "c")
        val r = Layout.drop(pages + dockApp, dockApp, Target.Cell(Settings.MAX_PAGES - 1, 0, 0), grid, 5)
        assertEquals(1, r.single { it.id == dockApp.id }.page)
    }

    /** Schutz im Dialog: der Aufruf steht im Inhalt des Dialogs, sonst erreicht er dessen Fenster nicht. */
    @Test fun schutzImDialogfenster() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        for (f in listOf("fun AppIconPicker(", "fun ActionPicker(", "fun AppSelectDialog(")) {
            val body = src.substringAfter(f).substringBefore("\n}\n")
            assertTrue(f, body.contains("SecureWhileHiddenShown()"))
            assertTrue(f, body.indexOf("SecureWhileHiddenShown()") > body.indexOf("text = {"))
        }
    }

    /** Sicherung laden: Widgets mit Pflicht-Einrichtung bleiben Platzhalter, Systemaufrufe und Dateien im Hintergrund. */
    @Test fun widgetsNachLadenEingerichtet() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val rebind = src("Widgets.kt").substringAfter("suspend fun rebind()")
        assertTrue(rebind.contains("p.configure != null && !optional"))
        assertTrue(rebind.indexOf("Dispatchers.IO") < rebind.indexOf("allocateAppWidgetId"))
        val backup = src("SettingsActivity.kt").substringAfter("private fun BackupPage()")
        assertFalse(Regex("\\n\\s+list = Store.autoBackups\\(\\)").containsMatchIn(backup))
        assertFalse(src("HomeActivity.kt").contains("Widgets.providers().firstOrNull"))
    }

    /** Umzug: Dock-Plätze aus dem JSON-Export ohne Lücken (auch mit Halbraster), höchstens 12 Seiten. */
    @Test fun umzugDockUndSeitenzahl() {
        fun app(p: String, col: Double, kind: String = "dock", page: Int = 0) =
            """{"placement":{"kind":"$kind","page":$page,"column":$col,"row":0},"content":{"kind":"app","app":{"component":"$p/$p.Main","profile":"personal"}}}"""
        val dock = (0..3).joinToString(",") { app("com.d$it", it.toDouble()) }
        val r = LauncherImport.fromHomeJson("""{"kind":"home","version":1,"items":[$dock,${app("com.h", 1.5, "page")}]}""", 0) { _, c, _ -> c }!!
        assertEquals(listOf(0, 1, 2, 3), (0..3).map { i -> r.items.single { it.pkg == "com.d$i" }.x })
        assertEquals(4, r.dockSlots.coerceAtMost(4))
        val single = LauncherImport.fromHomeJson("""{"kind":"home","version":1,"items":[${app("com.e", 3.0)},${app("com.h", 0.0, "page")}]}""", 0) { _, c, _ -> c }!!
        assertEquals(3, single.items.single { it.pkg == "com.e" }.x)
        val pages = (0 until Settings.MAX_PAGES + 3).joinToString(",") { app("com.p$it", 0.0, "page", it) }
        val many = LauncherImport.fromHomeJson("""{"kind":"home","version":1,"items":[$pages]}""", 0) { _, c, _ -> c }!!
        assertEquals(Settings.MAX_PAGES - 1, many.items.maxOf { it.page })
        assertEquals(3, many.skipped)
    }

    /** Raster und Ablegen: Einträge bleiben auf ihrer Seite, Dock weicht nur auf der sichtbaren Seite und nach Lage aus, Ordner-Seite und Seitenanzeige stimmen. */
    @Test fun rasterUndAblegenAufDerSeite() {
        val grid = Grid(4, 4)
        val filler = (0 until 3).map { Item(100L + it, Kind.APP, DESKTOP, 0, it, 0, pkg = "f$it", cls = "c") }
        val wide = Item(1, Kind.APP, DESKTOP, 3, 4, 0, pkg = "a", cls = "c")
        assertEquals(3, Layout.fit(filler + wide, grid, 5).single { it.id == 1L }.page)
        // Dock: 2 Seiten zu je 5 Plätzen, Seite 1 voll mit Aktion auf Platz 2
        val dock = (0 until 5).map { Item(200L + it, if (it == 2) Kind.ACTION else Kind.APP, DOCK, 0, it, 0, pkg = "d$it", cls = "c", shortcut = if (it == 2) Action.DRAWER else null) }
        val m = Item(9, Kind.APP, DESKTOP, 0, 0, 1, pkg = "m", cls = "c")
        assertEquals(dock + m, Layout.drop(dock + m, m, Target.Dock(2), grid, 10, 5, 5))
        // Zwei Reihen zu 4: Platz 1 besetzt → direkt darunter (5) statt Anfang der nächsten Reihe (4)
        val two = listOf(0, 1, 2, 3, 4).map { Item(300L + it, Kind.APP, DOCK, 0, it, 0, pkg = "e$it", cls = "c") }.let { l -> l.filter { it.x != 4 } }
        val wid = Item(8, Kind.WIDGET, DOCK, 0, 1, 0, pkg = "w", cls = "c")
        val r = Layout.drop(two.filter { it.x != 1 } + wid + m, m, Target.Dock(1), grid, 8, 8, 4)
        assertEquals(5, r.single { it.id == 9L }.x)
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertTrue(src.contains("now.firstOrNull { it.id == p.container }"))
        assertTrue(src.contains("if (pages > 1) PageIndicator(s.indicator, if (loop) pages else pager.pageCount, pager, loop)"))
        assertTrue(src.contains("s.dockCapacity, s.dockPerPage, s.dockSlots)"))
    }

    /** Widget-Auswahl: je App und Profil eine Reihe, Name wie in der Übersicht, Arbeitsprofil gekennzeichnet. */
    @Test fun widgetAuswahlNachProfil() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Overlays.kt").readText()
        assertTrue(src.contains("groupBy { \"\${it.provider.packageName}#\${Apps.serial(it.profile)}\" }"))
        assertTrue(src.contains("Apps.entryOf(pkg, serial)?.let { Apps.label(it) }"))
        assertTrue(src.contains("items(list, key = { it.key }) { g ->"))
    }

    /** Übersicht und Suche: Tippen schließt den Gruppen-Ordner, Menü einer verschwundenen App schließt, Abschnitte außerhalb der Liste, Erlaubnisse gemerkt. */
    @Test fun uebersichtUndSucheStabil() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Drawer.kt").contains("LaunchedEffect(searching) { if (searching) openGroup = null }"))
        assertTrue(src("Overlays.kt").contains("if (gone && !state.menuDragging) close()"))
        val drawer = src("Drawer.kt")
        assertTrue(drawer.indexOf("rememberSearchFound(state.query, state)") in 0 until drawer.indexOf("LazyColumn("))
        val scope = src("Finder.kt").substringAfter("fun available(s: Settings)").substringBefore("fun label(")
        assertFalse(scope.contains("allowed("))
        assertTrue(src("HomeActivity.kt").contains("SearchScope.refresh(this)"))
    }

    /** Sicherung meldet weggelassene Bilder, Bilder kommen atomar zurück, Zählung nur installierter, Widget-Info und Icon-Pakete sparsam. */
    @Test fun sicherungUndSpeicherSauber() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val store = src("Store.kt")
        assertTrue(store.contains("counts?.let { it[0] = left; it[1] = left + o.length() }"))
        assertTrue(store.contains("return Backup(backupJson(s, list, false).toString(2).toByteArray(), counts[1])"))
        val restore = store.substringAfter("fun restoreImages(").substringBefore("\n    }\n")
        assertTrue(restore.contains("writeSynced(f, b)"))
        assertFalse(restore.contains("f.writeBytes(b)"))
        assertTrue(src("SettingsActivity.kt").contains("left > 0 -> t(\"Gesichert, ohne"))
        assertTrue(src("SettingsActivity.kt").contains("Apps.list.value.count { it.key in s.hidden }"))
        assertFalse(src("Views.kt").contains("Widgets.generation.intValue, Apps.list.value)"))
        assertFalse(src("Overlays.kt").contains("Widgets.generation.intValue, Apps.list.value)"))
        assertTrue(src("Icons.kt").contains("keys.firstOrNull { it !in used }?.let { remove(it) }"))
    }

    /** Nachprüfung: Rasteränderung legt keine 13. Seite an, Verknüpfungslisten geschützt, Neuverbinden nur am unveränderten Eintrag. */
    @Test fun nachpruefungRasterSchutzWidgets() {
        val grid = Grid(2, 2)
        var id = 0L
        // Seiten 0..11: Seite 0 hat eine Lücke, alle anderen voll; ein Eintrag von Seite 11 passt nicht mehr ins Raster
        val full = (0 until Settings.MAX_PAGES).flatMap { p -> (0 until 4).filter { !(p == 0 && it == 3) }.map { c -> Item(++id, Kind.APP, DESKTOP, p, c % 2, c / 2, pkg = "p$p$c", cls = "c") } }
        val off = Item(++id, Kind.APP, DESKTOP, Settings.MAX_PAGES - 1, 3, 0, pkg = "off", cls = "c")
        assertEquals(0, Layout.fit(full + off, grid, 5).single { it.id == off.id }.page)
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Editing.kt").contains("if (mode != \"\") SecureWhileHiddenShown()"))
        assertTrue(src("SettingsActivity.kt").substringAfter("private fun ShortcutPick(").substringBefore("private fun AppPick(").contains("SecureWhileHiddenShown()"))
        assertTrue(src("Widgets.kt").contains("takeIf { same(it.first, cur) }"))
    }

    /** Sperre der ausgeblendeten Apps ist ein beobachteter Zustand: offene Dialoge und Vorschauen bauen sich beim Sperren neu auf. */
    @Test fun sperreIstBeobachtet() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val guard = src("SettingsActivity.kt").substringAfter("object Guard {").substringBefore("\n}")
        assertTrue(guard.contains("var unlocked by mutableStateOf(false)"))
        assertTrue(src("SettingsActivity.kt").contains("remember(Apps.list.value, Store.items.value, hiddenLocked()) { previewApps() }"))
        assertTrue(src("SettingsActivity.kt").contains("remember(Apps.list.value, st.hidden, st.protectHidden) {"))
    }

    /** Widget-IDs: Neuverbinden ist vor dem Aufräumen geschützt, Platzhalter starten nur einen Ablauf, abgebrochene Anfragen geben ihre ID frei. */
    @Test fun widgetIdsSauber() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val widgets = src("Widgets.kt")
        assertTrue(widgets.substringAfter("fun cleanup()").substringBefore("fun rebind").contains("binding.toSet()"))
        assertTrue(widgets.substringAfter("suspend fun rebind()").contains("binding += id"))
        val home = src("HomeActivity.kt").substringAfter("private fun setup(item: Item)").substringBefore("private fun reconfigure")
        assertTrue(home.contains("pending?.replace == item.id || settingUp == item.id"))
        assertTrue(home.contains("withContext(Dispatchers.IO) { Widgets.provider("))
        assertTrue(src("HomeActivity.kt").contains("withContext(Dispatchers.IO) { Widgets.loadPending() }"))
        val pin = src("PinActivity.kt")
        assertTrue(pin.contains("override fun onDestroy()"))
        assertTrue(pin.contains("if (id !in Widgets.pinIds()) return finish()"))
    }

    /** Neue Start-Aktivität: Einträge folgen ihr; lange Verknüpfungs-IDs werden abgelehnt; App-Starts werden beim Verlassen gespeichert. */
    @Test fun startAktivitaetUndStarts() {
        val items = listOf(
            Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "p", cls = "p.Old", user = 0),
            Item(2, Kind.APP, DESKTOP, 0, 1, 0, pkg = "p", cls = "p.Other", user = 0),
            Item(3, Kind.APP, DESKTOP, 0, 2, 0, pkg = "p", cls = "p.Old", user = 10),
        )
        val out = Layout.retarget(items, "p", 0, listOf("p.New", "p.Other"), listOf("p.Old", "p.Other"))
        assertEquals("p.New", out[0].cls)
        assertEquals("p.Other", out[1].cls)
        assertEquals("p.Old", out[2].cls) // anderes Profil
        assertSame(items, Layout.retarget(items, "p", 0, emptyList(), listOf("p.Old")))
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertTrue(src("PinActivity.kt").contains("info.id.length > Layout.MAX_SHORTCUT_ID"))
        assertTrue(src("HomeActivity.kt").contains("Usage.flush() }"))
    }

    /** Übersicht: neue Suche und Reiter beginnen oben, ein verwaister Ordner schließt, der Editor baut nur Sichtbares, die Leiste folgt der Liste. */
    @Test fun uebersichtScrollOrdnerLeiste() {
        val d = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        assertTrue(d.contains("LaunchedEffect(state.query, tab, state.searchScope) {") && d.contains("launch { grid.scrollToItem(0) }; launch { listState.scrollToItem(0) }"))
        assertTrue(d.contains("key(tab) { PagedApps("))
        assertTrue(d.contains("tiles.none { it.first == openGroup }) openGroup = null"))
        assertTrue(d.contains("if (i / cols in visible || k == dragKey)"))
        assertFalse(d.contains("sortedBy { if (it.first == '#') ' ' else it.first }"))
    }

    /** Einstellungen: fehlendes Icon-Paket benannt, Dock-Optionen nur mit Dock, abgelehnter Zugriff führt zur App-Info; Bearbeiten: Bild und Gruppenname begrenzt. */
    @Test fun einstellungenUndBearbeitenGrenzen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("?: missing ?: Actions.label(value)"))
        assertTrue(st.contains("if (packGone) t(\"Original (Paket fehlt)\""))
        assertTrue(st.contains("if (dockStyled) Choice(t(\"Symbolstil im Dock\""))
        assertTrue(st.contains("if (s.dock) Steps(t(\"Dock\", \"Dock\"), s.dockIconScale"))
        assertTrue(st.contains("if (s.dock) Toggle(t(\"Dock\", \"Dock\"), value = s.dockLabels)"))
        assertTrue(st.contains("if (s.dock) Toggle(t(\"Im Dock\", \"In the dock\"), value = s.badgeDock)"))
        assertTrue(st.contains("else denied(t(\"Zugriff auf Kontakte"))
        assertTrue(st.contains("else denied(t(\"Zugriff auf Speicher"))
        val ed = src("Editing.kt")
        assertTrue(ed.contains("maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048"))
        assertTrue(ed.contains("name = it.take(if (group != null) 30 else 40)"))
    }

    /** Nachprüfung: Umstellen nur bei genau einer neuen Aktivität, eigene Einstellungen ziehen mit, fremder Pin-Schutz bleibt. */
    @Test fun nachpruefungRetargetUndPin() {
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "p", cls = "p.Main", user = 0))
        // Zweiter Eintrag nur kurz abgeschaltet: nichts Neues, nichts umbiegen
        assertSame(items, Layout.retarget(items, "p", 0, listOf("p.Tasks"), listOf("p.Main", "p.Tasks")))
        // Umbenannt bei zwei Einträgen: genau die neue
        assertEquals("p.Main2", Layout.retarget(items, "p", 0, listOf("p.Main2", "p.Tasks"), listOf("p.Main", "p.Tasks")).single().cls)
        val old = "p/p.Main#0"; val new = "p/p.Main2#0"
        val s = Settings(names = mapOf(old to "Mein"), icons = mapOf(old to "x.png"), hidden = setOf(old), drawerOrder = listOf("a", old), groups = listOf("G" to setOf(old, "b")))
            .rekeyed(setOf(old), new)
        assertEquals("Mein", s.names[new]); assertEquals("x.png", s.icons[new]); assertEquals(setOf(new), s.hidden)
        assertEquals(listOf("a", new), s.drawerOrder); assertEquals(setOf(new, "b"), s.groups.single().second)
        val pin = java.io.File("src/main/java/dev/hiarni/gimbo/home/PinActivity.kt").readText()
        assertFalse(pin.contains("deleteAppWidgetId(it) }; Widgets.clearPin()"))
        assertFalse(pin.contains("deleteAppWidgetId(resumed) }; Widgets.clearPin()"))
    }

    /** Ordner-Sicherung: eine vorgefundene Sicherung (Neuinstallation, zweites Gerät) wird beim ersten Schreiben beiseitegelegt, nie ersetzt. */
    @Test fun ordnerSicherungWirdNichtUeberschrieben() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText()
        assertTrue(st.contains("val adopt = prefs().getString(\"folderOwned\", null) != s.backupFolder"))
        assertTrue(st.contains("if (!p.contains(\"folderOwned\")) p.edit().putString(\"folderOwned\", s.backupFolder).apply()"))
        assertTrue(st.substringAfter("private fun toFolder(").contains("p.edit().putString(\"folderOwned\", folder).apply()"))
    }

    /** Sperre: Verknüpfungsliste und Symbol-Auswahl laden beim Sperren neu; der Bildschirmfoto-Schutz zählt je Fenster mit. */
    @Test fun sperreUeberallUndSchutzGezaehlt() {
        val ed = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        assertTrue(ed.contains("val apps = remember(hiddenLocked()) { pickableApps()"))
        assertTrue(ed.contains("(null, allowed, locked)"))
        assertFalse(ed.contains("st.protectHidden && !Guard.unlocked"))
        assertTrue(ed.contains("private val secureCount = java.util.WeakHashMap"))
        assertTrue(ed.contains("onDispose { if (on) windows.forEach { secure(it, false) } }"))
    }

    /** Neue Start-Aktivität: Gesten, Knöpfe, Wisch-Aktionen und Starts ziehen mit; pausierte Apps ohne Marke; lange IDs auch im Menü abgelehnt. */
    @Test fun umschluesselnVollstaendig() {
        val old = "p/p.Main#0"; val new = "p/p.Main2#0"
        val s = Settings(doubleTap = Action.APP + old, searchButtons = listOf(Action.ASSISTANT, Action.APP + old), buttonIcons = mapOf(Action.APP + old to "★"))
            .rekeyed(setOf(old), new)
        assertEquals(Action.APP + new, s.doubleTap)
        assertEquals(listOf(Action.ASSISTANT, Action.APP + new), s.searchButtons)
        assertEquals("★", s.buttonIcons[Action.APP + new])
        val items = listOf(Item(1, Kind.SHORTCUT, DESKTOP, 0, 0, 0, pkg = "q", shortcut = "x", swipe = Action.APP + old))
        assertEquals(Action.APP + new, Layout.retarget(items, "p", 0, listOf("p.Main2"), listOf("p.Main")).single().swipe)
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Apps.kt").contains("Usage.rekey(from,"))
        assertTrue(src("Badges.kt").contains("r.canShowBadge() && !(android.os.Build.VERSION.SDK_INT >= 29 && r.isSuspended)"))
        assertTrue(src("Overlays.kt").contains("sc.info.id.length <= Layout.MAX_SHORTCUT_ID"))
    }

    /** Ordner auflösen ab seiner Seite; Ziehen aus der Liste in Zellgröße; neuer Pager bleibt auf der Seite. */
    @Test fun aufloesenZiehenSeite() {
        val grid = Grid(2, 2)
        val items = listOf(
            Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "a", cls = "c"), Item(2, Kind.APP, DESKTOP, 0, 1, 0, pkg = "b", cls = "c"),
            Item(3, Kind.APP, DESKTOP, 0, 0, 1, pkg = "d", cls = "c"),
            Item(10, Kind.FOLDER, DESKTOP, 1, 0, 0),
            Item(11, Kind.APP, 10, 0, 0, 0, pkg = "e", cls = "c"), Item(12, Kind.APP, 10, 0, 1, 0, pkg = "f", cls = "c"),
            Item(13, Kind.APP, 10, 0, 2, 0, pkg = "g", cls = "c"),
            Item(4, Kind.APP, DESKTOP, 1, 1, 0, pkg = "h", cls = "c"), Item(5, Kind.APP, DESKTOP, 1, 0, 1, pkg = "i", cls = "c"),
            Item(6, Kind.APP, DESKTOP, 1, 1, 1, pkg = "j", cls = "c"),
        )
        val out = Layout.unfold(items, 10, grid)
        // Seite 1 ist voll: die übrigen kommen danach, nicht in die Lücke auf Seite 0
        assertTrue(out.filter { it.id == 12L || it.id == 13L }.all { it.page >= 1 })
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Drawer.kt").contains("val (g0, s0) = if (!list) grab to size else"))
        assertTrue(src("Home.kt").contains("if (state.pager == null) s.homePage else state.page"))
    }

    /** Kleinere Funde: Widget-Namen im Hintergrund, Ordnername, EXIF-Spiegelung, Bilderzahl je Sicherung, Symbol-Speicher, Datum, Regler, Paket fehlt, Suche, Vorabversionen. */
    @Test fun kleinereFundeBehoben() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertFalse(src("Overlays.kt").contains("Text(info.loadLabel(ctx.packageManager)"))
        assertTrue(src("Editing.kt").contains("item?.kind == Kind.FOLDER -> t(\"Ordner\", \"Folder\")"))
        assertTrue(src("Editing.kt").contains("            7 -> 270f to true"))
        assertFalse(src("Store.kt").contains("var imagesLeft"))
        assertTrue(src("Icons.kt").contains("if (now - f.lastModified() > 86_400_000L) f.setLastModified(now)"))
        assertTrue(src("HomeActivity.kt").contains("addAction(android.content.Intent.ACTION_DATE_CHANGED)"))
        assertTrue(src("SettingsActivity.kt").contains("if (s.searchStyle != \"outline\" && s.searchStyle != \"clear\") Steps("))
        assertTrue(src("SettingsActivity.kt").contains("sample, selected = gone)"))
        assertTrue(src("Drawer.kt").contains("private val normed = android.util.LruCache<String, String>(2048)"))
        assertFalse(src("Drawer.kt").contains("val closed = !open && state.drag == null"))
        val wf = java.io.File("../../.github/workflows/build.yml").readText()
        assertTrue(wf.contains("^v([0-9]+\\.[0-9]+\\.[0-9]+)\$ ]]"))
    }

    /** Schutz: Umzug nur entsperrt, Gruppenzahl ohne geschützte Apps, Suchtreffer „Ausgeblendete Apps“ führt zum Entsperr-Eintrag. */
    @Test fun schutzBeiUmzugUndGruppen() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(st.contains("if (foreign != null && Store.settings.value.protectHidden && !Guard.unlocked) { if (front()) unlockImport()"))
        assertTrue(st.contains("if (!Store.settings.value.protectHidden || Guard.unlocked) foreign?.let { r ->"))
        assertTrue(st.contains("a.key in apps && !(s.protectHidden && a.key in s.hidden)"))
        assertTrue(st.contains("Store.settings.value.protectHidden) \"main\" else it"))
    }

    /** Verknüpfungsliste: beim Sperren sofort leer bis zum Neuladen, zu lange IDs nicht wählbar. */
    @Test fun verknuepfungslisteSauber() {
        val ed = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText().replace("\r\n", "\n")
        val f = ed.substringAfter("fun ShortcutList(").substringBefore("val g = groups")
        assertTrue(f.contains("(null, allowed, locked) {\n        value = null"))
        assertTrue(f.contains("Apps.allShortcuts().filter { it.id.length <= Layout.MAX_SHORTCUT_ID }"))
    }

    /** Umschlüsseln: alte Klassen aus Gemerktem und Gespeichertem, gleiche Regel für Einträge, Wisch-Aktionen und geliehene Symbole. */
    @Test fun umschluesselnAuchNachNeustart() {
        // Zweite Meldung eines Alias-Wechsels: vorher nichts startbar, gespeichert ist noch die alte Klasse
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "p", cls = "p.A1"), Item(2, Kind.SHORTCUT, DESKTOP, 0, 1, 0, pkg = "q", shortcut = "x", icon = "app:p/p.A1"))
        val out = Layout.retarget(items, "p", 0, listOf("p.A2"), listOf("p.A1"), borrowed = true)
        assertEquals("p.A2", out[0].cls)
        assertEquals("app:p/p.A2", out[1].icon)
        // Ein Eintrag einer Klasse, die nicht als alt gilt, bleibt
        val other = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "p", cls = "p.B"))
        assertSame(other, Layout.retarget(other, "p", 0, listOf("p.A2"), listOf("p.A1")))
        val s = Settings(icons = mapOf("q/q.M#0" to "app:p/p.A1")).rekeyed(setOf("p/p.A1#0"), "p/p.A2#0", borrowed = true)
        assertEquals("app:p/p.A2", s.icons["q/q.M#0"])
        assertTrue(Settings(doubleTap = Action.APP + "p/p.A1#0").appKeys().contains("p/p.A1#0"))
        val apps = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(apps.contains("val old = (before + recent + if (absent) referenced(pkg, serial) else emptySet()).distinct()"))
        assertTrue(apps.contains("if (before != null && retargetChanged(before, nowKeys))"))
    }

    /** Sicherungsordner mit zwei Geräten: Kennung gleich oben, fremde Hauptdatei bleibt, diese Installation schreibt in eine eigene; Hinweis gleich nach dem Beiseitelegen. */
    @Test fun sicherungsordnerZweiGeraete() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText().replace("\r\n", "\n")
        assertTrue(st.contains("put(\"app\", \"Gimbo Home\")\n        // Gleich oben"))
        assertFalse(st.contains("kept?.let"))
    }

    /** Anheften: fremde Anfrage kann den Startbildschirm nicht beenden; je Anfrage ein Platz mit Ablaufzeit, keine verdrängt die andere. */
    @Test fun anheftenRobust() {
        val pin = java.io.File("src/main/java/dev/hiarni/gimbo/home/PinActivity.kt").readText()
        assertTrue(pin.contains("runCatching { Apps.la.getPinItemRequest(intent)?.takeIf { it.isValid } }"))
        assertTrue(pin.contains("runCatching { accept(req, shortcut, provider) }.getOrElse { release(); true }"))
        assertFalse(pin.contains("Widgets.pinId()"))
        val w = java.io.File("src/main/java/dev/hiarni/gimbo/home/Widgets.kt").readText()
        assertTrue(w.contains("@Synchronized fun pinIds(): Set<Int> = pins().keys"))
        assertTrue(w.contains("kotlin.math.abs(now - it) <= 86_400_000L"))
    }

    /** Kleinere Funde f33a6f9: Verknüpfungsname, Widget-Menü, Gruppen nach Sprachwechsel, Sortierung, Schalter im Stil Seiten, Suche, toter Code. */
    @Test fun kleinereFundeF33() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertTrue(src("Editing.kt").contains("if (it.kind == Kind.SHORTCUT && label.isEmpty()) it.label else"))
        assertTrue(src("Overlays.kt").contains("remember(item.widget, Widgets.generation.intValue) { Widgets.info(item.widget) }"))
        assertTrue(src("Drawer.kt").contains("s.groups.none { groupKey(it.first) == groupKey(a.first) }"))
        assertFalse(src("Drawer.kt").contains("UpdateDot("))
        assertTrue(src("SettingsActivity.kt").contains("items(pickableApps().sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) })"))
        assertTrue(src("SettingsActivity.kt").contains("if (s.drawerStyle != \"pages\" && s.drawerRecent) Toggle(t(\"Überschriften\""))
        assertTrue(src("SettingsActivity.kt").contains("if (s.drawerStyle != \"pages\") Toggle(t(\"Apps nur im Ordner\""))
        assertTrue(src("Finder.kt").contains("\"groups\" to \"gruppen"))
        assertFalse(java.io.File("../../.github/workflows/build.yml").readText().contains("prerelease"))
    }

    /** Entsperren, während die Einstellungen neu aufgebaut wurden: der späte Erfolg darf nicht abstürzen. */
    @Test fun entsperrenNachDrehen() {
        val set = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(set.contains("AuthenticationResult?) { Guard.unlocked = true; runCatching { ok.value() } }"))
    }

    /** Automatisch hinzufügen lässt ausgeblendete Apps weg, auch nach einer Neuinstallation. */
    @Test fun autoAddOhneAusgeblendete() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(a.contains("val added = fresh.filterNot { it.key in hidden || it.key in restored }"))
        // „known“ sind die Schlüssel der Einstellungen, ausgeblendete gehören dazu
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Settings.kt").readText().contains("addAll(hidden)"))
    }

    /** Umschlüsseln: alte Verweise nur, wenn die App zuvor fehlte; Zähler warten aufs Laden; bekannte Liste erst nach dem Speichern. */
    @Test fun umschluesselnFolgefehler() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText().replace("\r\n", "\n")
        assertTrue(a.contains("val old = (before + recent + if (absent) referenced(pkg, serial) else emptySet()).distinct()"))
        assertTrue(a.contains("cls, was ?: late, absent)"))
        assertTrue(a.contains("if (!loaded) { waiting += from to to; return }"))
        val load = a.substringAfter("val nowKeys = st.keys.toSet()").substringBefore("then?.invoke")
        assertTrue(load.indexOf("retargetChanged(before, nowKeys)") < load.indexOf("Store.flush(onlyIfSaved = true) {"))
        assertFalse(load.substringBefore("main.post").contains("writeText"))
    }

    /** Store, Kalender, Browser über die eigene Auswahl (ohne geschützte Apps), gemerkte Wahl zurücksetzbar. */
    @Test fun artAppsUeberEigeneAuswahl() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Actions.kt").readText()
        assertFalse(a.contains("makeMainSelectorActivity"))
        assertTrue(a.contains("Chooser.open(ctx, Chooser.BROWSER"))
        val sh = java.io.File("src/main/java/dev/hiarni/gimbo/home/Sheets.kt").readText()
        assertTrue(sh.contains("if (intent.action == Intent.ACTION_MAIN) 0 else PackageManager.MATCH_DEFAULT_ONLY"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText().contains("Chooser.remember(k, null)"))
    }

    /** Gesperrt verraten weder Gruppennamen noch Zahlen geschützte Apps; Vorschauen zeigen sie nie. */
    @Test fun gruppenUndZahlenGeschuetzt() {
        val set = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(set.contains("for ((name, apps) in shownGroups(s)) Row(Modifier.fillMaxWidth().clickable { editing = name }"))
        assertTrue(set.contains("if (hiddenLocked()) t(\"Geschützt\", \"Protected\")"))
        assertFalse(set.substringAfter("private fun previewApps()").substringBefore("\n}").contains("pickableApps()"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText().contains("for ((name, apps) in shownGroups(s)) Row("))
    }

    /** Leiste nur bis zur Mitte der ersten Reihe; Ordner mit Inhalt fragt; Deckblatt öffnet per Wischen; kein leeres Menü; Halbraster. */
    @Test fun startbildschirm27c() {
        val g = Geometry().apply { grid = androidx.compose.ui.geometry.Rect(0f, 100f, 500f, 900f); cellH = 60f; unit = 1; barBottom = 200f }
        assertEquals(130f, g.barHit, 0.01f)
        g.unit = 2; g.cellH = 30f
        assertEquals(130f, g.barHit, 0.01f)
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val home = src("Home.kt")
        assertFalse(home.contains("p.y < state.geo.barBottom"))
        assertTrue(Regex("isNotEmpty\\(\\)\\) state\\.removeAsk = d\\.item\\s").containsMatchIn(home))
        assertTrue(home.contains("own = if (up) hit?.takeIf { it.kind == Kind.FOLDER && it.cover }?.let { OPEN_FOLDER } ?: hit?.swipe"))
        val ov = src("Overlays.kt")
        assertTrue(ov.contains("if (entries.isEmpty() && target == null)"))
        assertTrue(ov.contains("Layout.nearestFree(list, pg, x, y, u, u, s.grid)"))
        assertTrue(ov.contains("(w + u - 1) / u} × \${(h + u - 1) / u}"))
    }

    /** Layout-Export mit 11 ganzen Reihen: kein geratenes Halbraster, das ganze und halbe Zellen mischte. */
    @Test fun exportOhneGeratenesHalbraster() {
        val json = """{"kind":"home","version":1,"columns":6,"rows":11,"subgrid":false,"items":[
            {"placement":{"kind":"page","page":0,"column":5,"row":10},"content":{"kind":"app","app":{"component":"com.a/com.a.Main","profile":"personal"}}},
            {"placement":{"kind":"page","page":0,"column":0,"row":0},"content":{"kind":"app","app":{"component":"com.b/com.b.Main","profile":"personal"}}}]}"""
        val j = LauncherImport.fromHomeJson(json, 0) { _, c, _ -> c }!!
        assertFalse(j.subgrid)
        assertEquals(6, j.cols)
    }

    /** Kleinere Funde 27c530e: Bilder beim Laden, 20 Gruppen, Rechner mit „/“, Schalter ohne Wirkung, Gruppen-Ordner sortiert, Dateien-Hinweis. */
    @Test fun kleinereFunde27c() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Store.kt").contains("fun restoreImages(images: Map<String, ByteArray>): Int"))
        assertTrue(src("Store.kt").contains("if (!f.isFile) { left++; continue }"))
        assertTrue(src("Editing.kt").contains("s.groups.none { it.first == name } && s.groups.size >= 20"))
        val loc = java.util.Locale.GERMANY
        assertNull(Calc.eval("0711/123456", loc))
        assertNull(Calc.eval("12/24/2025", loc))
        assertNotNull(Calc.eval("100/4", loc))
        val set = src("SettingsActivity.kt")
        assertTrue(set.contains("if (s.drawerStyle != \"pages\" && s.drawerRecent) Toggle(t(\"Überschriften\""))
        assertTrue(set.contains("&& anyGroups || work) Choice(t(\"Aussehen der Tabs\""))
        assertTrue(set.contains("\"Access missing: tap twice and allow storage\""))
        val d = src("Drawer.kt")
        assertTrue(d.contains("s.drawerSearchStyle == \"accent\" -> if (s.drawerSearchTint == \"accent\") auto else chosen"))
        assertTrue(d.contains("name to it.sortedWith(cmp)"))
    }

    /** Abschlussprüfung 27c530e: kurz gemerkte verschwundene Klassen, eigener Store-Schlüssel, Rechner mit Datum, Ablauf in beide Richtungen. */
    @Test fun abschlussPruefung27c() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val a = src("Apps.kt")
        assertTrue(a.contains("vanished[id]?.takeIf { at - it.second < 60_000L }"))
        assertTrue(a.contains("// Gleich sichern: der bekannte Stand"))
        assertTrue(src("Actions.kt").contains("Chooser.open(ctx, Chooser.STORE,"))
        assertTrue(src("Widgets.kt").contains("kotlin.math.abs(now - it) <= 86_400_000L"))
        assertTrue(src("Drawer.kt").contains("s.drawerOrder, s.drawerNewTop, s.names, usage.takeIf"))
        val loc = java.util.Locale.GERMANY
        assertNull(Calc.eval("12/24/2025", loc))
        assertNull(Calc.eval("3/4/25", loc))
        assertNotNull(Calc.eval("60/3/10", loc))
    }


    /** Audit c67a003, 1+2: neue Start-Aktivität einer ganz ausgeblendeten App bleibt ausgeblendet; Wiederherstellen schlüsselt veraltete Verweise um. */
    @Test fun schutzStartpunktUndWiederherstellen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val a = src("Apps.kt")
        assertTrue(a.contains("hiddenToo(app.first, serial, prior, cls, hidden)"))
        assertTrue(a.contains("s.copy(hidden = s.hidden + add)"))
        assertTrue(a.contains("fun reconcile(before: Map<Pair<String, String>, Set<String>>)"))
        assertEquals(2, Regex("Apps\\.reconcile\\(pre\\)").findAll(src("SettingsActivity.kt")).count())
    }


    /** Audit c67a003, 3+8+15: Arbeitsprofil-Texte nur öffentlich, keine APK-Treffer, Symbolzahl nur installierte und sichtbare. */
    @Test fun schutzTexteDateienZahl() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Badges.kt").contains("n.visibility == Notification.VISIBILITY_PUBLIC) n else n.publicVersion"))
        assertTrue(src("Finder.kt").contains("AND \$mime != '\$APK'"))
        assertTrue(src("SettingsActivity.kt").contains("ownIconApps(s, Store.items.value, locked).let { own -> Apps.list.value.count { it.key in own } }"))
    }


    /** Audit c67a003, 4+7: Widgets im Hintergrund aufbauen, Bilder nur bei Änderung neu. */
    @Test fun widgetsImHintergrund() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        val w = src("Widgets.kt")
        assertTrue(w.contains("it.setExecutor(inflater)"))
        assertTrue(w.contains("if (!capturing) dirty += appWidgetId"))
        assertTrue(w.contains("if (shots[id] == null || stale(id, 30_000L))"))
        assertTrue(w.contains("!stale(id, 2000L)"))
        assertTrue(src("Editing.kt").contains("Widgets.lastShot(wid)?.asImageBitmap()) }"))
    }


    /** Audit c67a003, 5+12+13+14: Stempel vom letzten Lauf, gesammelte Paket-Meldungen, Marken je Symbol, ruhige Dauer-Meldungen. */
    @Test fun startUndHintergrundSparsam() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        val a = src("Apps.kt")
        assertTrue(a.contains("\"apps-stamps.txt\""))
        assertTrue(a.contains("prev[k].let { it != null && it != v } }.keys.map { it.substringBefore('/') }.toSet().forEach(Icons::forget)"))
        assertTrue(a.contains("main.postDelayed(batch, 400)"))
        assertFalse(a.contains("= reload {"))
        assertTrue(src("Views.kt").contains("derivedStateOf { if (badges) badgeOf(item, Badges.counts.value, items) else 0 }"))
        val b = src("Badges.kt")
        assertTrue(b.contains("if (was != null && (was.ongoing || was.summary) && (now.ongoing || now.summary)) return@post"))
        assertTrue(b.contains("if (recent.value != notes)"))
    }


    /** Audit c67a003, 9–11+16: Layout-Grenze, Widget-IDs erst nach der Prüfung, Stapel ohne Suchleiste und lückenlos, Knopf-Zeichen. */
    @Test fun sicherungRobustUndGrenzen() {
        fun w(id: Long, c: Long, x: Int, wid: Int, pkg: String = "com.a", cls: String = "W") =
            JSONObject().put("id", id).put("kind", "WIDGET").put("c", c).put("x", x).put("w", 2).put("h", 2).put("pkg", pkg).put("cls", cls).put("wid", wid)
        // Ungültiger Eintrag (Paketname) hält die ID 7 nicht fest
        val a = Layout.fromJson(org.json.JSONArray().put(w(1, DESKTOP, 0, 7, pkg = "x")).put(w(2, DESKTOP, 0, 7)))
        assertEquals(7, a.single().widget)
        // Doppelte ID: nur die erste behält sie
        val b = Layout.fromJson(org.json.JSONArray().put(w(1, DESKTOP, 0, 7)).put(w(2, DESKTOP, 3, 7)))
        assertEquals(listOf(7, -1), b.map { it.widget })
        // Suchleiste nicht im Stapel, Mitglieder lückenlos 0, 1
        val c = Layout.fromJson(org.json.JSONArray().put(w(1, DESKTOP, 0, 1)).put(w(2, 1, 0, 2)).put(w(3, 1, 5, 3))
            .put(w(4, 1, 2, -1, pkg = "dev.hiarni.gimbo.home", cls = SEARCH_WIDGET)))
        assertEquals(listOf(1L, 2L, 3L), c.map { it.id })
        assertEquals(listOf(0, 1), c.filter { it.container == 1L }.map { it.x })
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Store.kt").contains("if (new.size > Layout.MAX_ITEMS && new.size > items.value.size)"))
        assertTrue(src("SettingsActivity.kt").contains("buttonIcons = st.buttonIcons.filterKeys { it in st.searchButtons || it in st.drawerSearchButtons }"))
    }

    /** Abschlussprüfung c67a003: Umschlüsseln nach dem Wiederherstellen trotz erwähnter neuer Klasse, Zurücksetzen bleibt erreichbar. */
    @Test fun abschlussPruefungC67() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText() }
        assertTrue(src("Apps.kt").contains("retarget(app.first, serial, cls, stale.toList(), false)"))
        assertTrue(src("SettingsActivity.kt").contains("if (n > 0 || placed || (!locked && s.icons.keys.any { !it.startsWith(\"group:\") }))"))
        assertEquals("A", Layout.retargetTo(listOf("A"), listOf("C")))
    }

    /** Audit 1632c05, 1: Wiederherstellen biegt nur neu hereingebrachte tote Einträge um und nur, wenn die Sicherung die jetzige nicht kennt; Neuinstallation erbt nichts. */
    @Test fun umschluesselnNurNeueVerweise() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(a.contains("if (refs.any { it in cls }) return@let"))
        assertTrue(a.contains("val stale = refs - before[app].orEmpty()"))
        assertTrue(a.contains("referenced(app.first, serial, usage = false)"))
        assertTrue(a.contains("goneAt.remove(app)?.let { at - it < 60_000L } == true"))
        assertEquals(2, Regex("val pre = Apps\\.staleRefs\\(\\)").findAll(java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()).count())
    }

    /** Audit 1632c05, 2+4+5+10: Gruppen-Ordner der App-Übersicht folgen den Ordner-Einstellungen wie Ordner des Startbildschirms. */
    @Test fun gruppenOrdnerWieOrdner() {
        val d = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        assertTrue(d.contains("folderOuter(s, full, sheet, inCols > 4)"))
        assertTrue(d.contains("Modifier.folderPlace(s, groupAt, 0f)"))
        assertTrue(d.contains("val inCols = folderColumns(sorted.size, s, full)"))
        assertTrue(d.contains("if (s.drawerLabels) NameScale(cell, 100) { Text(name, color = text, fontSize = 12.sp"))
        assertTrue(d.contains("s.badgeDrawer && s.badgeFolders") && d.contains("if (!on) 0 else apps.map { Badges.key(it.pkg, it.serial) }"))
        assertTrue(d.contains("val base = if (grid > 0f) grid * 100f / s.iconScale else spec.dp.value"))
        assertFalse(d.contains("FolderIcon(folder, kids, spec, 0)"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Overlays.kt").readText().contains("val outer = Modifier.folderOuter(s, full, sheet, cols > 4)"))
    }

    /** Audit 1632c05, 3+9: gezogenes Symbol und Vorschau im Bearbeiten-Dialog im Stil ihres Bereichs (Dock, Ordner). */
    @Test fun stilDesBereichs() {
        val f = Item(1, Kind.FOLDER, DOCK, x = 0)
        val inF = Item(2, Kind.APP, 1, pkg = "com.a", cls = "A")
        val inDock = Item(3, Kind.APP, DOCK, x = 1, pkg = "com.b", cls = "B")
        val home = Item(4, Kind.APP, DESKTOP, pkg = "com.c", cls = "C")
        val all = listOf(f, inF, inDock, home)
        val s = Settings(dockIcons = "gimbo:mono")
        assertEquals("gimbo:mono", areaStyle(inDock, all, s))
        assertEquals("gimbo:mono", areaStyle(inF, all, s))
        assertEquals("", areaStyle(home, all, s))
        assertEquals("gimbo:pastel", areaStyle(inF, all, s.copy(folderIcons = "gimbo:pastel")))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Home.kt").contains("LocalIconStyle provides areaStyle(d.item, items, s)"))
        assertTrue(src("Editing.kt").contains("Icons.previewWith(IconStyle.onLight(IconStyle.resolve(area, s.iconPack), light)"))
    }

    /** Audit 1632c05, 6+11: Widgets neu bei Schrift und Bildschirmgröße, Startbildschirm neu bei anderer Sprache. */
    @Test fun systemWechsel() {
        val h = java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeActivity.kt").readText()
        assertTrue(h.contains("ActivityInfo.CONFIG_FONT_SCALE or android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE"))
        assertTrue(h.contains("CONFIG_FONT_WEIGHT_ADJUSTMENT else 0)"))
        assertTrue(h.contains("key(androidx.compose.ui.platform.LocalConfiguration.current.locales) { HomeScreen(state) }"))
    }

    /** Audit 1632c05, 7+8+12–16: leere Seiten, Dock-Namen, verlorene Bildauswahl, Update-Prüfung, alter Dialog, Uhr, verspätete Auswahl. */
    @Test fun kleinereFunde1632() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("SettingsActivity.kt").contains("if (s.labels || (s.dock && s.dockLabels) || s.indicator == \"number\") {"))
        assertTrue(src("Editing.kt").contains("ImagePick.start(ctx); image.launch"))
        assertTrue(src("HomeActivity.kt").contains("if (ImagePick.lost(this@HomeActivity))"))
        val set = src("SettingsActivity.kt")
        assertEquals(3, Regex("if \\(g != BackupHold.gen\\) return@launch").findAll(set).count())
        assertTrue(set.contains("fun clear() { gen++;"))
        val st = src("Store.kt")
        assertFalse(st.contains("System.currentTimeMillis() - folderAt"))
        assertTrue(st.contains("folderAt = android.os.SystemClock.elapsedRealtime()"))
        assertTrue(src("Sheets.kt").contains("isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == false) return@post"))
    }

    /** Abschlussprüfung 1632c05: neuer Aufbau nach Sprachwechsel ohne Home-Aktion, leere Seite nur beim Umschalten, echte Prüfzeit, keine falsche Meldung. */
    @Test fun folgefehler1632() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val h = src("Home.kt")
        assertTrue(h.contains("if (state.homePresses == state.homeHandled) return@LaunchedEffect"))
        assertTrue(h.contains("rememberPagerState(initialPage = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { state.dockPage })"))
        assertFalse(h.contains("val switchedOff = keepWas[0] && !cur.keepEmptyPages"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText().contains("&& !v) Store.edit { tidyPages(it, all = true) }"))
        val u = src("Updater.kt")
        assertTrue(u.contains(".putLong(\"updateChecked\", System.currentTimeMillis()).putBoolean(\"updateFailed\", info.isFailure)"))
        assertTrue(u.contains("if (p.getBoolean(\"updateFailed\", false)) RETRY else EVERY"))
        assertTrue(src("Editing.kt").contains("image.launch(\"image/*\") }.onFailure {\n                                ImagePick.done(ctx)") ||
            src("Editing.kt").replace("\r\n", "\n").contains("image.launch(\"image/*\") }.onFailure {\n                                ImagePick.done(ctx)"))
    }

    /** Audit f44f737, 1: Dock aus und wieder an behält seine Einträge. */
    @Test fun dockAusBehaeltEintraege() {
        val dock = (0 until 5).map { Item(it + 1L, Kind.APP, DOCK, x = it, pkg = "p$it", cls = "C") }
        val out = Layout.fit(dock, Grid(4, 6), 5)
        assertEquals(dock, out.filter { it.inDock })
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText()
        assertFalse(st.contains("new.dock != old.dock"))
    }

    /** Audit f44f737, 2+3: Auswahl von Android ohne geschützte Apps, Sperre auch vor dem ersten App-Scan. */
    @Test fun schutzAuswahlUndStart() {
        assertEquals(setOf("bank#0", "chat#10"), hiddenPackages(emptyList(), setOf("bank/bank.Main#0", "chat/chat.A#10")))
        assertTrue(hiddenPackages(emptyList(), emptySet()).isEmpty())
        assertTrue(Chooser.guarded("websearch") && Chooser.guarded("file:image") && !Chooser.guarded(Chooser.STORE))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Drawer.kt").contains("Chooser.openGuarded(ctx, \"websearch\""))
        assertTrue(src("Finder.kt").contains("Chooser.openGuarded(ctx, \"file:\""))
        assertTrue(src("SearchCards.kt").contains("Chooser.openGuarded(ctx, \"contact\""))
        assertTrue(src("Actions.kt").contains("Chooser.openGuarded(ctx, \"camera\""))
        assertTrue(src("Actions.kt").contains("Chooser.openGuarded(ctx, \"assistant\""))
        assertTrue(src("Finder.kt").contains("s.searchHidden, loaded) {"))
        assertTrue(src("SettingsActivity.kt").contains("s.defaults.filterKeys { Chooser.guarded(it) }"))
    }

    /** Audit f44f737, 4–8: Vorschau und Zurücksetzen schützen, Optionen nur wo wirksam, Texte passend. */
    @Test fun einstellungenF44() {
        val set = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText().replace("\r\n", "\n")
        val preview = set.substringAfter("private fun FolderStylePreview").substringBefore("val items = remember(sample)")
        assertFalse(preview.contains("pickableApps()"))
        assertTrue(preview.contains("!(s.protectHidden && it.key in s.hidden)"))
        assertTrue(set.contains("k.startsWith(\"group:\") || (locked && k in it.hidden)"))
        val font = set.indexOf("Choice(t(\"Schriftart\", \"Font\")")
        assertTrue(font in 0 until set.indexOf("if (s.labels || (s.dock && s.dockLabels) || s.indicator == \"number\") {"))
        assertTrue(set.contains("val styles = listOf(s.iconPack, if (dockStyled) s.dockIcons else \"\", s.folderIcons)"))
        assertTrue(set.contains("Wischen nach oben oder unten eigens belegen"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Overlays.kt").readText().contains("Ein paar kurze Schritte"))
    }

    /** Audit f44f737, 9: fehlerhaftes appfilter behält das Gelesene (10, eigene Sicherung: FolderBackupTest). */
    @Test fun iconPaketUndOrdner() {
        val xml = "<resources>\n<item component=\"ComponentInfo{a.b/.Main}\" drawable=\"ab\" />\n<item component=\"ComponentInfo{c.d/.X}\" drawable=\"a & b\" />\n</resources>"
        val f = IconPacks.parse(org.kxml2.io.KXmlParser().apply { setInput(java.io.StringReader(xml)) })
        assertEquals(mapOf("a.b/a.b.Main" to "ab"), f.map)
    }

    /** Audit f44f737, 11+12: kein Widget-Menü mit zwei Fingern, Ablageleiste frei von der Kameraaussparung. */
    @Test fun widgetZweiFingerUndAblage() {
        val w = java.io.File("src/main/java/dev/hiarni/gimbo/home/Widgets.kt").readText()
        assertTrue(w.contains("if (Touch.multiAt >= downAt) return@Runnable"))
        assertEquals(2, Regex("MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks\\(longPress\\)").findAll(w).count())
        val h = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertFalse(h.contains("statusBarsPadding()"))
        assertTrue(h.contains("windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Top)).height(64.dp)"))
    }

    /** Abschlussprüfung f44f737: Ersatz ebenso geschützt, gemerkte Wahl gesperrt ohne geschützte Namen, ein Titel, Dock-Ordner-Stil. */
    @Test fun folgefehlerF44() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val sh = src("Sheets.kt")
        assertTrue(sh.contains("fun other() = if (fallback != null) openGuarded(ctx, key, title, fallback, null, none = none) else none()"))
        assertTrue(sh.contains("Way.PICK -> open(ctx, key, title, intent, done = done)") && sh.contains("else -> Way.PICK"))
        assertFalse(sh.contains("Actions.open(ctx, fallback))) none() }"))
        val set = src("SettingsActivity.kt")
        assertTrue(set.contains("d.filterValues { it !in hide }"))
        assertTrue(set.contains("val dockStyled = s.dock || Store.items.value.any { it.kind == Kind.FOLDER && it.inDock }"))
        assertTrue(src("Finder.kt").contains("f.mime.substringBefore('/'), f.name, i)"))
    }

    /** Eigene Apps nicht lesbar: nie „keine Apps“, auch nicht nach dem letzten Versuch; ein gesperrtes Arbeitsprofil stört nicht. */
    @Test fun eigeneAppsNichtLesbar() {
        val fail = { _: Int -> error("System überlastet") }
        assertEquals(null, readProfiles<Int, String>(listOf(0, 10), 0) { if (it == 0) fail(it) else listOf("b") })
        assertEquals(listOf(0 to listOf("a"), 10 to emptyList()), readProfiles(listOf(0, 10), 0) { if (it == 10) fail(it) else listOf("a") })
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(src.contains("{ la.getActivityList(null, it) } ?: return again(then)"))
        val again = src.substringAfter("private fun again(").substringBefore("private fun load(")
        assertTrue(again.contains("then?.let(waiting::add)") && !again.contains("list.value"))
        assertTrue(src.contains("late.forEach { it(old, sorted) }"))
        assertTrue(src.contains("if (gaveUp) { gaveUp = false; return reload() }"))
    }

    @Test fun appAbgleichNachNeustart() {
        val (was, now) = catchUpPackages(setOf("a/A#0", "b/B#0", "w/W#10"), setOf("a/A2#0", "c/C#0"), 0L)
        assertEquals(setOf("a", "b"), was)
        assertEquals(setOf("a", "c"), now)
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(src.contains("if (first && before != null) catchUp(before, nowKeys, sorted)"))
        assertTrue(src.contains("{ gone(it, myUser, it in extNow) }"))
        // Reine Widget-App auf der SD-Karte: vor dem Vergleich vermerkt, sonst gälte sie ohne Karte als deinstalliert
        assertTrue(src.indexOf("if (onCard(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES) == true) ext += pkg") in 1 until src.indexOf("= missingApps(wasPkgs + seen"))
        assertTrue(src.contains("(placed - isPkgs - widNow).filter(::installed)"))
        // Versteckt oder deaktiviert bleibt über Neustarts gemerkt; später deinstalliert fällt es dann noch auf
        val installed = hashSetOf("da", "versteckt")
        val gone = { p: String -> p !in installed }
        val (lost, away) = missingApps(setOf("da", "versteckt", "weg"), setOf("da"), gone)
        assertEquals(setOf("weg"), lost); assertEquals(setOf("versteckt"), away)
        assertEquals("Neustart, weiter versteckt", emptySet<String>() to setOf("versteckt"), missingApps(setOf("da") + away, setOf("da"), gone))
        assertEquals("aufgetaut", emptySet<String>() to emptySet<String>(), missingApps(setOf("da") + away, setOf("da", "versteckt"), gone))
        installed -= "versteckt"
        assertEquals("deinstalliert", setOf("versteckt") to emptySet<String>(), missingApps(setOf("da") + away, setOf("da"), gone))
        // Reine Widget-Apps: nur eigenes Profil, ohne Startsymbol, ohne die eigene Suchleiste
        fun w(id: Long, p: String, u: Long, c: String = "W") = Item(id, Kind.WIDGET, DESKTOP, 0, 0, 0, pkg = p, cls = c, user = u)
        assertEquals(setOf("nur.widget"), widgetOnly(listOf(w(1, "nur.widget", 0), w(2, "a", 0), w(3, "arbeit", 10), w(4, "ich", 0, SEARCH_WIDGET), Item(5, Kind.APP, pkg = "b", cls = "B")), setOf("a/A#0", "arbeit/A#0"), 0))
        assertTrue("bei jedem Scan", src.contains("\n            for (pkg in lost) dropPackage(pkg, me, sorted)"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/HomeActivity.kt").readText().substringAfter("override fun onStop()").take(700).contains("Apps.noteWidgets()"))
        assertTrue(src.contains(".filterNot { it.key in hidden || it.key in restored }"))
        assertTrue(src.contains("filter { it != me && user(it) == null }"))
    }

    @Test fun zuruecknehmenBehaeltBilderUndVerknuepfungen() {
        val a = mapOf(("c" to 0L) to setOf("x"))
        val b = mapOf(("c" to 0L) to setOf("web"), ("d" to 10L) to setOf("y"))
        assertEquals(mapOf(("c" to 0L) to setOf("x", "web"), ("d" to 10L) to setOf("y")), mergePins(a, b))
        assertEquals(a, mergePins(a, emptyMap()))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Store.kt").contains("holdPins(f.name, pinTargets(s, list))"))
        assertTrue(src("Apps.kt").contains("val targets = mergePins(wanted, runCatching { Store.heldPins() }"))
        val ed = src("Editing.kt")
        assertTrue(ed.substringAfter("fun cleanupCustomIcons()").substringBefore("\n}").contains("Store.flush {"))
        assertFalse(ed.contains("thread(name = \"gimbo-icons\")"))
    }

    @Test fun willkommenUndUmzug() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val w = src("Overlays.kt").substringAfter("fun Welcome(").substringBefore("\nprivate fun Step(")
        assertTrue(w.contains("val setHome = rememberSetHome { state.resumed++ }"))
        assertFalse(w.contains("Actions.openHomeSettings(ctx)"))
        assertTrue(w.contains("ACTION_APP_NOTIFICATION_SETTINGS"))
        assertTrue(w.contains("asked[0] = System.currentTimeMillis(); notify.launch"))
        assertTrue(w.contains("Eingeschränkte Einstellungen zulassen"))
        assertTrue(src("SettingsActivity.kt").contains("homePage = 0) to r.items, onboarded = cur.onboarded)"))
        assertTrue(src("Store.kt").contains("onboarded = onboarded)"))
        assertTrue(src("Import.kt").contains("while (Apps.list.value.isEmpty() && waited < 5000)"))
    }

    @Test fun blaetternProfilAnimationMarken() {
        // 3 Seiten endlos: letzte → erste läuft gleichmäßig zurück, ohne Sprung in der Mitte
        assertEquals(1f, wallX(2f, 3), 1e-4f)
        assertEquals(0.5f, wallX(2.5f, 3), 1e-4f)
        assertEquals(0.5f, wallX(-0.5f, 3), 1e-4f)
        assertEquals(0f, wallX(0f, 3), 1e-4f)
        assertEquals(0.5f, wallX(1f, 3), 1e-4f)
        assertEquals(0.5f, wallX(0f, 1), 1e-4f)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Apps.kt").contains("um.requestQuietModeEnabled(false, user)"))
        val o = src("Overlays.kt")
        assertTrue(o.contains("target!!.third, b.toAndroidRect())"))
        assertTrue(o.contains("Apps.launch(ctx, p, cl, u, at[0]?.toAndroidRect())"))
        assertTrue(src("Finder.kt").contains("Apps.startShortcut(ctx, h.pkg, h.id, h.serial, at[0]?.toAndroidRect())"))
        val d = src("Drawer.kt")
        assertFalse(d.contains("val counts = Badges.counts.value"))
        assertEquals(2, Regex("derivedStateOf \\{ if \\(!?on\\)").findAll(d).count())
    }

    @Test fun bedienungshilfenUndDarstellung() {
        // Platz für Namen: wie bisher 22 dp, mit großer Schrift mehr
        assertEquals(22f, labelReserve(100, 1f), 1e-4f)
        assertTrue(labelReserve(100, 2f) > 32f)
        assertTrue(labelReserve(130, 1f) > 22f)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val hs = src("HomeState.kt")
        assertTrue(hs.contains(".semantics(mergeDescendants = true) {"))
        assertTrue(hs.contains("long(it.boundsInRoot()); release?.invoke() }; true }"))
        assertTrue(src("Home.kt").contains("label = if (labels) null else itemLabel(item),"))
        assertTrue(src("Drawer.kt").contains("label = if (list || labels) null else Apps.label(app),"))
        assertTrue(src("Overlays.kt").contains("label = if (s.folderLabels) null else itemLabel(k),"))
        val set = src("SettingsActivity.kt")
        assertTrue(set.contains("toggleable(value, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)"))
        assertTrue(set.contains("stateDescription = format("))
        assertTrue(set.contains("LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr"))
        assertFalse(src("Theme.kt").contains(".toggleable("))
        assertTrue(src("Home.kt").contains("bars.getRight(this, dir)"))
    }

    @Test fun folgefehler86f() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val a = src("Apps.kt")
        // Karte nicht eingebunden: unbekannt heißt nicht weg; deaktiviert (App-Einfrierer) löscht nichts
        assertTrue(a.contains("if (ai == null) !external else ai.flags and ApplicationInfo.FLAG_INSTALLED == 0"))
        assertTrue(a.contains("NameNotFoundException) { !external }"))
        assertFalse(a.contains("!ai.enabled"))
        assertTrue(a.contains("override fun onPackageChanged(pkg: String, user: UserHandle) = soon { _, _ -> Icons.forget(pkg); Widgets.packagesChanged(listOf(pkg)) }"))
        assertTrue(a.contains("storageUuid != android.os.storage.StorageManager.UUID_DEFAULT) ext += ai.pkg"))
        assertTrue(a.contains("val extNow = ext + extBefore.filter { it !in present && onCard(it) != false }"))
        assertTrue(src("Home.kt").contains("role = androidx.compose.ui.semantics.Role.Button; onClick { onButton(b); true }"))
        assertTrue(src("HomeState.kt").contains("if (!label.isNullOrBlank()) contentDescription = label"))
    }

    @Test fun ziehenAusSucheUndMenue() {
        val d = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText().replace("\r\n", "\n")
        val scroll = d.substringAfter("LaunchedEffect(state.query, tab, state.searchScope) {").substringBefore("launch { grid.scrollToItem(0) }")
        assertTrue(scroll.contains("if (state.drag?.fromDrawer == true) return@LaunchedEffect"))
        val long = d.substringAfter("private fun DrawerApp(").substringAfter("onLong = { b ->").substringBefore("canDrag")
        assertTrue(long.contains("focusManager.clearFocus()"))
    }

    @Test fun gesperrtKeinNameInAktionen() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Actions.kt").readText()
        assertTrue(a.contains("if (hiddenLocked() && key in Store.settings.value.hidden) t(\"Geschützte App\", \"Protected app\")"))
    }

    @Test fun neuinstallierteAppWiederHinzu() {
        val got = restoredMissing(setOf("a/A#0", "b/B#0", "group:Spiele", "c/C#10"), setOf("a/A#0"))
        assertEquals(setOf("b/B#0", "c/C#10"), got)
        // Danach mit anderem Startsymbol installiert: die gemerkten Klassen genau dieser App und dieses Profils
        assertEquals(listOf("a.b.Alt"), restoredClasses(setOf("a.b/a.b.Alt#0", "a.b/a.b.Alt#10", "a.bc/X#0"), "a.b", 0))
        assertEquals("a.b.Neu", Layout.retargetTo(listOf("a.b.Neu"), restoredClasses(setOf("a.b/a.b.Alt#0"), "a.b", 0)))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val a = src("Apps.kt")
        assertFalse(a.contains("val known = Store.settings.value.appKeys()"))
        assertTrue(a.contains("Store.setRestoredApps(restored - fresh.mapTo(HashSet()) { it.key })"))
        assertTrue(src("SettingsActivity.kt").contains("Apps.reconcile(pre); Apps.markRestored(known);"))
    }

    @Test fun menueNachLadenDrehenUndNummerNull() {
        val x = Item(7, Kind.APP, DESKTOP, 0, 0, 0, pkg = "x", cls = "X")
        val y = Item(7, Kind.APP, DESKTOP, 0, 0, 0, pkg = "y", cls = "Y")
        assertTrue(Layout.same(x, x.copy(label = "neu", x = 2)))
        assertFalse(Layout.same(x, y))
        assertTrue(Layout.DRAG_ID < 0)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Overlays.kt").contains("Store.items.value.none { Layout.same(it, item) }"))
        assertTrue(src("Editing.kt").contains("if (!Layout.same(it, item)) it"))
        assertTrue(src("HomeActivity.kt").contains("if (diff and geometry != 0) { if (!state.menuDragging) state.menu = null; state.folderAt = null }"))
        assertFalse(src("Drawer.kt").contains("Drag(Item(0,"))
        assertFalse(src("Overlays.kt").contains("Item(0, Kind.SHORTCUT"))
    }

    @Test fun sicheresSchreibenUndUmzug() {
        val dir = java.nio.file.Files.createTempDirectory("ws").toFile()
        val f = java.io.File(dir, "usage.json")
        assertTrue(writeSynced(f, "eins".toByteArray()))
        assertTrue(writeSynced(f, "zwei".toByteArray()))
        assertEquals("zwei", f.readText())
        assertFalse(java.io.File(dir, "usage.json.tmp").exists())
        // Ziel nicht beschreibbar (ist ein Ordner): false, keine Reste
        val blocked = java.io.File(dir, "ordner").apply { mkdirs(); java.io.File(this, "x").writeText("x") }
        assertFalse(writeSynced(blocked, "x".toByteArray()))
        assertFalse(java.io.File(dir, "ordner.tmp").exists())
        dir.deleteRecursively()
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertFalse(src("Apps.kt").contains("tmp.renameTo("))
        assertTrue(src("Store.kt").contains("if (!writeSynced(f, b)) failed++"))
        assertTrue(src("Editing.kt").contains("if (!writeSynced(java.io.File(Icons.customDir, name), png)) error(\"write\")"))
        val imp = src("Import.kt")
        assertTrue(imp.contains("File(ctx.cacheDir, \"import-\" + java.util.UUID.randomUUID())"))
        assertTrue(imp.contains("val made = allMade.take((Layout.MAX_ITEMS - out.size - 1).coerceAtLeast(0))"))
    }

    @Test fun tagesstandHaeltWidgetsUndPins() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText().replace("\r\n", "\n")
        val daily = st.substringAfter("private fun dailyBackup()").substringBefore("\n    }\n")
        assertTrue(daily.contains("hold(f.name, list)"))
        assertTrue(daily.contains("holdPins(f.name, pinTargets(s, list))"))
    }

    @Test fun schutzBeiMehrerenStartsymbolen() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val a = src("Apps.kt")
        assertTrue(a.contains("fun entryOf(pkg: String, serial: Long, cls: String? = null): AppInfo?"))
        assertTrue(a.contains("val hidden = if (hiddenLocked()) Store.settings.value.hidden else emptySet()"))
        val f = src("Finder.kt")
        assertTrue(f.contains("\"\${it.pkg}/\${it.cls}#\${it.serial}\" !in own"))
        assertTrue(f.contains("val app = Apps.entryOf(h.pkg, h.serial, h.cls)"))
        // Keine Paket-Suche mehr, die den ersten (womöglich geschützten) Eintrag nimmt
        for (n in listOf("Finder.kt", "Overlays.kt", "Views.kt", "Icons.kt"))
            assertFalse(n, Regex("firstOrNull \\{ it.pkg == [a-z.]+pkg && it.serial == [a-z.]+ \\}").containsMatchIn(src(n)))
    }

    @Test fun buchstabenleisteUndMarke() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val d = src("Drawer.kt")
        assertTrue(d.contains("fontSize = 10.sp, lineHeight = 11.sp"))
        assertTrue(d.contains("modifier = Modifier.weight(1f).wrapContentHeight()"))
        assertTrue(d.contains("val step = if (h <= 1f) 1 else maxOf(1, kotlin.math.ceil(first.size * minPx / h).toInt())"))
        assertTrue(src("Views.kt").contains("lineHeight = (size * 1.1f).sp"))
    }

    @Test fun arbeitsprofilEntferntWaehrendLauf() {
        val a = java.io.File("src/main/java/dev/hiarni/gimbo/home/Apps.kt").readText()
        assertTrue(a.contains("IntentCompat.getParcelableExtra(i, Intent.EXTRA_USER, UserHandle::class.java)"))
        assertTrue(a.contains("withoutUsers(items) { s -> s == serial(myUser) || (s != gone && user(s) != null) }"))
        // Das gemeldete Profil fällt weg, andere lebende bleiben
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "a", cls = "A", user = 0), Item(2, Kind.APP, DESKTOP, 0, 1, 0, pkg = "b", cls = "B", user = 10),
            Item(3, Kind.APP, DESKTOP, 0, 2, 0, pkg = "c", cls = "C", user = 11))
        val gone = 10L
        assertEquals(listOf(1L, 3L), withoutUsers(items) { s -> s == 0L || (s != gone && s in setOf(10L, 11L)) }.map { it.id })
    }

    @Test fun talkBackSeitenUndReiter() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val e = src("Editing.kt")
        assertTrue(e.contains(".semantics { contentDescription = label; if (active) selected = true }"))
        assertTrue(e.contains("MiniButton(Modifier.weight(1f), Ic.Trash, t(\"Seite entfernen\", \"Remove page\")"))
        assertTrue(e.contains("contentDescription = t(\"Seite \${p + 1}\", \"Page \${p + 1}\")"))
        val d = src("Drawer.kt")
        assertEquals(2, Regex("selectable\\(selected = on, role = androidx.compose.ui.semantics.Role.Tab\\)").findAll(d).count())
        assertTrue(d.contains("modifier = Modifier.semantics { selected = on }"))
    }

    @Test fun ablegenZielUndSeitenAufraeumen() {
        // 4 × 5 Raster ab y = 100, Zelle 100 × 160; Dock unten, 4 Plätze
        val st = HomeState()
        st.geo.grid = androidx.compose.ui.geometry.Rect(0f, 100f, 400f, 900f); st.geo.cellW = 100f; st.geo.cellH = 160f
        st.geo.dock = androidx.compose.ui.geometry.Rect(0f, 920f, 400f, 1000f)
        val s = Settings(cols = 4, rows = 5, dockSlots = 4)
        val app = Drag(Item(Layout.DRAG_ID, Kind.APP, pkg = "a", cls = "A"), androidx.compose.ui.geometry.Offset(10f, 10f), androidx.compose.ui.unit.IntSize(80, 80), true)
        val o = { x: Float, y: Float -> androidx.compose.ui.geometry.Offset(x, y) }
        assertEquals(Target.Cell(0, 2, 1), targetAt(st, o(250f, 300f), app, s))
        assertEquals(Target.Cell(0, 3, 4), targetAt(st, o(399f, 899f), app, s))
        assertNull(targetAt(st, o(200f, 50f), app, s))
        assertEquals(Target.Dock(3), targetAt(st, o(350f, 950f), app, s))
        // Knapp über dem Dock (Toleranz 8 px) zählt schon zum Dock
        assertEquals(Target.Dock(0), targetAt(st, o(10f, 913f), app, s))
        // Dock aus: dort ist nichts
        assertNull(targetAt(st, o(350f, 950f), app, s.copy(dock = false)))
        // Breites Widget am rechten Rand rückt ins Raster
        val w = Drag(Item(Layout.DRAG_ID, Kind.WIDGET, w = 3, h = 2), o(0f, 0f), androidx.compose.ui.unit.IntSize(300, 320), true)
        assertEquals(Target.Cell(0, 1, 3), targetAt(st, o(390f, 880f), w, s))
        // Startseite rückt mit: Seiten 0, 1, 3 belegt, Start 3 -> 2; Start 2 (leer) -> die nachrückende 3, also 2
        val tp = { used: List<Int>, home: Int -> tidiedPages(emptyList(), used, 8, home, all = true).let { it.home to it.count } }
        assertEquals(2 to 3, tp(listOf(0, 1, 3, 3), 3))
        assertEquals(2 to 3, tp(listOf(0, 1, 3), 2))
        assertEquals(0 to 1, tp(emptyList(), 4))
        assertEquals(1 to 2, tp(listOf(0, 1), 7))
        // Hintergrundbild ohne Endlos-Blättern: auf der Zusatzseite beim Ziehen am Rand, nicht zurück
        assertEquals(1f, wallX(3f, 3, loop = false), 0f)
        assertEquals(0.5f, wallX(1f, 3, loop = false), 0f)
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertTrue(src.contains("val rowH = spec.dp + if (s.dockLabels) (reserve + 12f).dp else 18.dp"))
        assertTrue(src.contains("labelFontScale(g.cellW * g.unit / density.density, s.labelSize, density.fontScale), iconCap(minOf(g.width, g.height) / density.density))"))
    }

    @Test fun sucheFaltetSchriften() {
        assertEquals("fussball", Search.fold("Fußball"))
        assertEquals("lodz", Search.fold("Łódź"))
        assertEquals("cafe", Search.fold("Café"))
        assertEquals("oresund", Search.fold("Øresund"))
        assertEquals("ελλαδα", Search.fold("Ελλάδα"))
        // Vokalzeichen in Hindi bleiben: „गु“ ist nicht „ग“
        assertEquals("गु", Search.fold("गु"))
        assertTrue(Search.fold("गुगल").startsWith("गु"))
    }

    @Test fun einstellungenMenueUndSpeicher() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("Ohne Dock sind seine Einträge ausgeblendet und kommen beim Einschalten zurück."))
        assertTrue(st.contains("if (s.labels || (s.dock && s.dockLabels) || s.indicator == \"number\")"))
        assertTrue(st.contains("„Neu“ hinter dem Namen"))
        assertEquals(2, Regex("Symbol-Bilder\"\\)\\} \\(zu groß oder fehlen\\)").findAll(st).count())
        assertFalse(st.contains("Symbol-Bilder (zu groß)\""))
        val o = src("Overlays.kt")
        assertTrue(o.contains("if (!Badges.open(ctx, n, at[0]?.toAndroidRect()))"))
        assertTrue(o.contains("val leaveDrawer = {"))
        assertEquals(2, Regex("leaveDrawer\\(\\)").findAll(o).count())
        // Die Animation aus der Zeile geht auf jeder Android-Version mit
        assertTrue(src("Badges.kt").contains("pi.send(ctx, 0, null, null, null, null, startOptions(reveal))"))
        assertTrue(src("Badges.kt").contains("return reveal?.toBundle()") && src("Badges.kt").contains("(reveal ?: android.app.ActivityOptions.makeBasic())"))
        assertTrue(src("HomeActivity.kt").contains("{ Icons.trim(); Widgets.trim(); Usage.flush() }"))
    }

    @Test fun folgefehlerSucheSchutzUndArabisch() {
        val f = java.io.File("src/main/java/dev/hiarni/gimbo/home/Finder.kt").readText()
        // Einzeln geschützte Startsymbole auch dann, wenn kein ganzes Paket gesperrt ist
        assertTrue(f.contains("val own = if (open) emptySet() else s.hidden"))
        assertFalse(f.contains("if (block.isEmpty()) emptySet() else s.hidden"))
        // Arabische Vokalzeichen (Fatha) sind freiwillig: weg wie Akzente
        assertEquals("كتب", Search.fold("كَتَبَ"))
    }

    @Test fun tippflaechenSuchfeldUndSeiten() {
        val d = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        val e = java.io.File("src/main/java/dev/hiarni/gimbo/home/Editing.kt").readText()
        // Knöpfe im Suchfeld: ganze Feldhöhe, alle über denselben Helfer
        assertTrue(d.contains("width(h * 0.7f + 6.dp).fillMaxHeight()"))
        assertEquals(3, Regex("Modifier\\.searchKey\\(h\\)").findAll(d).count())
        assertFalse(d.contains("size(h * 0.7f).clip(CircleShape).clickable"))
        // Seitenübersicht: Viertel der Breite, 48 dp hoch, Kreis bleibt 36 dp
        assertEquals(4, Regex("MiniButton\\(Modifier\\.weight\\(1f\\)").findAll(e).count())
        assertTrue(e.contains("modifier.height(48.dp)"))
    }

    @Test fun neueLeereSeiteBleibt() {
        // Seiten 0 und 1 belegt, Seite 2 eben mit „+“ angelegt: ein Verschieben auf Seite 1 lässt sie stehen
        tidiedPages(listOf(0, 1), listOf(1, 1), 3, 0).let { assertEquals(2, it.count); assertEquals(mapOf(1 to 0, 2 to 1), it.map); assertEquals(0, it.home) }
        tidiedPages(listOf(0, 1), listOf(0, 1), 3, 0).let { assertEquals(3, it.count); assertEquals(mapOf(0 to 0, 1 to 1, 2 to 2), it.map) }
        // Etwas auf die neue Seite gelegt und wieder weg: jetzt ist sie eben leer geworden und fällt weg
        assertEquals(2, tidiedPages(listOf(0, 1, 2), listOf(0, 1), 3, 0).count)
        // Ausgeschaltet: alle leeren Seiten weg
        assertEquals(2, tidiedPages(listOf(0, 1), listOf(0, 1), 3, 2, all = true).count)
        assertEquals(1, tidiedPages(listOf(0, 1), listOf(0, 1), 3, 2, all = true).home)
        // Später nur beim Start kleiner machen, sonst nähme das Angleichen die neue Seite wieder
        val h = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertFalse(h.contains("(cur.pages < used || first)"))
    }

    @Test fun freigabeErstNachTagesstand() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val w = src("Widgets.kt")
        // Freigeben läuft im Speicher-Thread nach dem Schreiben (dort entsteht die Tagessicherung und hält ihre Widgets)
        assertTrue(w.contains("Store.flush { if (id !in Store.heldWidgets()) runCatching { host.deleteAppWidgetId(id) } }"))
        assertFalse(w.contains("gimbo-widget-delete"))
        assertFalse(w.contains("gimbo-widget-cleanup"))
        assertTrue(src("HomeActivity.kt").contains("Store.written(); withContext(Dispatchers.IO) { Apps.syncAllPins(t) }"))
    }

    @Test fun umzugSetztSeiten() {
        val set = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(set.contains("pages = Layout.pages(r.items).coerceIn(1, Settings.MAX_PAGES), homePage = 0) to r.items"))
        // Zwei belegte Seiten ergeben zwei Seiten
        val a = { id: Long, p: Int -> Item(id, Kind.APP, DESKTOP, p, 0, 0, pkg = "a$id", cls = "a$id.M") }
        assertEquals(2, Layout.pages(listOf(a(1, 0), a(2, 1))))
    }

    @Test fun ordnerRueckfrageGenauDieser() {
        val o = java.io.File("src/main/java/dev/hiarni/gimbo/home/Overlays.kt").readText()
        assertTrue(o.contains("Store.items.value.firstOrNull { Layout.same(it, a) && it.label == a.label }"))
        assertTrue(o.contains("if (asked != null && found == null) close()"))
        assertTrue(o.contains("stillThere(state.removeAsk) { state.removeAsk = null }?.let { f ->"))
        assertFalse(o.contains("state.removeAsk?.let { id -> Store.items.value.firstOrNull { it.id == id } }"))
        // Nach dem Laden einer Sicherung: gleiche Nummer, aber ein Symbol, kein Ordner
        val f = Item(7, Kind.FOLDER, DESKTOP, 0, 0, 0, label = "Spiele")
        assertFalse(Layout.same(Item(7, Kind.APP, DESKTOP, 0, 0, 0, pkg = "a", cls = "a.M"), f))
    }

    @Test fun schutzVerknuepfungslisteUndAnheften() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val e = src("Editing.kt")
        assertTrue(e.contains("val own = if (locked) st.hidden else emptySet()"))
        assertTrue(e.contains("val app = Apps.entryOf(k.first, k.second)?.let(Apps::label) ?: k.first"))
        val a = src("Actions.kt")
        assertTrue(a.contains("val app = Apps.entryOf(pkg, serial)?.let(Apps::label)"))
        assertTrue(a.contains("Store.settings.value.hidden, hiddenLocked())"))
        val p = src("PinActivity.kt")
        assertTrue(p.contains("if (req == null || name == null || blocked || locked)"))
        assertTrue(p.contains("Widgets.provider(i.provider.packageName, i.provider.className, Apps.serial(i.profile))"))
        assertFalse(p.contains("r.getAppWidgetProviderInfo(this)?.loadLabel(packageManager)"))
    }

    @Test fun gruppenordnerZiehenUndUmzugGrenze() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Drawer.kt").contains("if (state.menu == null && state.drag == null && !Store.settings.value.lockLayout) {"))
        val i = src("Import.kt")
        assertTrue(i.contains("PRAGMA table_info(workspaceScreens)"))
        assertTrue(i.contains("FROM workspaceScreens ORDER BY screenRank LIMIT \${Layout.MAX_ITEMS}"))
    }

    @Test fun nachSpeichernUndNummerngrenze() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertEquals(5, Regex("Store\\.flush\\(onlyIfSaved = true\\)").findAll(src("Apps.kt")).count())
        assertTrue(src("Store.kt").contains("if (!onlyIfSaved || saved) t() else afterSave.add(t)"))
        // Eine Sicherung mit sehr großer Nummer: der nächste neue Eintrag (größte + 1) wird beim Laden nicht verworfen
        val big = 1_000_000_000L
        val folder = Item(big + 1, Kind.FOLDER, DESKTOP, 0, 1, 0, label = "Neu")
        val list = listOf(Item(big, Kind.APP, DESKTOP, 0, 0, 0, pkg = "x.a", cls = "x.a.M"), folder,
            Item(big + 2, Kind.APP, big + 1, 0, 0, 0, pkg = "x.b", cls = "x.b.M"), Item(big + 3, Kind.APP, big + 1, 0, 1, 0, pkg = "x.c", cls = "x.c.M"))
        assertEquals(big + 4, Layout.nextId(list))
        val back = Layout.fromJson(Layout.toJson(list))
        assertEquals(4, back.size)
    }

    @Test fun keinKreisBeiVollemSpeicher() {
        val s = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText()
        // Das Aufräumen schreibt erst: nach jeder (auch gescheiterten) Tagessicherung angestoßen, liefe es bei vollem Speicher im Kreis
        assertTrue(s.contains("if (pruneBackups()) Handler(android.os.Looper.getMainLooper()).post { Widgets.cleanup() }"))
        assertTrue(s.contains("private fun pruneBackups(): Boolean"))
    }

    @Test fun keinNeuaufbauOhneAenderung() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val apps = src("Apps.kt")
        // Verknüpfungsnamen je Paket: eine Chat-App macht nicht alle ungültig
        assertTrue(apps.contains("scVersions.merge(pkg, 1, Int::plus)"))
        assertTrue(src("Actions.kt").contains("private fun labelStamp(pkg: String) = labelStamp(Apps.shortcutVersion(pkg)"))
        assertTrue(src("Icons.kt").contains("if (borrowers.isNotEmpty() || onItems || !removed.all(own)) generation.intValue++"))
        // Widget-Info nicht bei jedem Drehen neu abfragen
        assertFalse(src("Views.kt").contains("remember(item.widget, Widgets.generation.intValue, own) { Widgets.info(item.widget) }"))
    }

    @Test fun leereSeiteUeberstehtNeustartUndDialogeAmElement() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val home = src("Home.kt")
        // Beim Start keine Seiten mehr kürzen: eine mit „+“ angelegte leere Seite bleibt, bis etwas darauf lag
        assertFalse(home.contains("(cur.pages < used || first)"))
        assertTrue(home.contains("if (used > cur.pages) Store.update { it.copy(pages = used.coerceAtMost(Settings.MAX_PAGES)) }"))
        // Ausschalten räumt dort auf, wo geschaltet wird
        assertTrue(src("SettingsActivity.kt").contains("&& !v) Store.edit { tidyPages(it, all = true) }"))
        // „Apps auswählen“ und „Rand“ hängen am ganzen Element, nicht nur an der Nummer
        val o = src("Overlays.kt")
        assertTrue(o.contains("stillThere(state.pickFolder) { state.pickFolder = null }?.let { f -> FolderAppsDialog(f.id)"))
        assertTrue(o.contains("stillThere(state.widgetPad) { state.widgetPad = null }?.let { w -> WidgetPadDialog(w.id)"))
        val st = src("HomeState.kt")
        assertTrue(st.contains("var widgetPad by mutableStateOf<Item?>(null)") && st.contains("var pickFolder by mutableStateOf<Item?>(null)"))
    }

    @Test fun schutzVerknuepfungsnameUndAbbruchLeert() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val a = src("Actions.kt")
        // Gesperrt nennt eine Geste mit Verknüpfung einer geschützten App deren Namen nicht
        assertTrue(a.contains("if (locked && \"\$pkg#\$serial\" in hiddenPackages(Apps.list.value.map { it.key }, hidden)) return t(\"Geschützte App\", \"Protected app\")"))
        assertTrue(a.contains("val own = locked && info?.activity?.let { \"\$pkg/\${it.className}#\$serial\" in hidden } == true"))
        // Abgebrochene Entsperrung gibt die gelesene Sicherung frei
        val s = src("SettingsActivity.kt")
        assertTrue(s.contains("if (data != null && turning()) { pendingImages = images; pending = data; BackupHold.apps = RestoreHold.apps }"))
        assertTrue(s.contains("override fun onAuthenticationError(code: Int, msg: CharSequence?) { runCatching { no.value() } }"))
        assertTrue(s.contains("{ BackupHold.clear(); RestoreHold.take() }"))
    }

    @Test fun wenigerArbeitImHintergrund() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val a = src("HomeActivity.kt")
        // Pin-Abgleich nicht bei jeder Rückkehr, ein Thread statt zweier
        assertTrue(a.contains("if (!Apps.pinsAccepted || now - pinsAt > 120_000) { pinsAt = now; pinCheck.intValue++ }"))
        assertTrue(a.contains("pinTargets(Store.settings.value, Store.items.value) to pinCheck.intValue }"))
        assertFalse(a.contains("thread(name = \"gimbo-search-access\")"))
        // Maske nur bei Form „Wie System“ ausmessen
        assertTrue(src("Icons.kt").contains("if (s.shape != \"system\") { mask = \"\"; return }"))
        // Datum ohne eigenen Empfänger, der im Hintergrund weckt
        val h = src("Home.kt")
        assertFalse(h.contains("ACTION_SCREEN_ON"))
        assertTrue(h.contains("return remember(tick, conf) { now() }"))
        // Nutzung: gesammelt, ein Schreib-Thread, gespeichert bei Speicherdruck
        val u = src("Apps.kt")
        assertTrue(u.contains("main.postDelayed(save, RECORD_DELAY)"))
        assertFalse(u.contains("kotlin.concurrent.thread(name = \"gimbo-usage\") {\n            val o"))
        assertTrue(a.contains("{ Icons.trim(); Widgets.trim(); Usage.flush() }"))
    }

    @Test fun groessenUndVersteckteEinstellungen() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val h = src("Home.kt")
        // Spalten der Übersicht begrenzen die Symbole nur im Raster-Stil
        assertTrue(h.contains("val drawer = if (s.drawerStyle == \"list\") Float.MAX_VALUE else widthDp / cols * 0.64f"))
        // Kein Platz für Namen unter dem kleinsten Symbol: Namen weg statt Überlappen
        assertTrue(h.contains("val labels = s.labels && (cellH.value * s.unit - labelReserve(s.labelSize, nameScale)) * 0.82f >= 28f"))
        // Dock-Linie ohne versteckte Deckkraft
        assertFalse(h.contains("Color.White.copy(alpha = 0.25f + 0.5f * a)"))
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("maxOf(w * s.folderWidth / 100f, 240 * k)"))
        assertTrue(st.contains("if (dockStyled) Choice(t(\"Symbolstil im Dock\""))
        // Ein langer Wert drückt den Titel nicht mehr zusammen, er rückt darunter
        assertTrue(st.contains("TitleValue("))
        assertTrue(src("Drawer.kt").contains("val names = s.drawerLabels || s.drawerStyle == \"list\""))
    }

    @Test fun textEinzahlUndTalkBack() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertEquals("1 App", amount(1, "App", "Apps"))
        assertEquals("3 Apps", amount(3, "App", "Apps"))
        assertEquals("0 Apps", amount(0, "App", "Apps"))
        val s = src("SettingsActivity.kt")
        assertFalse(s.contains("t(\"\$n Apps\", \"\$n apps\")"))
        assertTrue(s.contains("\${amount(r.apps, \"App\", \"Apps\")}"))
        assertTrue(s.contains("Dein Startbildschirm bleibt, wie er ist."))
        assertFalse(s.contains("hat keinen Dienst, der im Hintergrund läuft"))
        assertTrue(s.contains("Chooser.MARKET -> t(\"App-Store-Suche: immer \$name\""))
        // TalkBack: Farben und Symbole mit Namen, Stile mit Auswahlzustand
        assertEquals("Blau", Glyphs.colorName("#4A68C9").let { if (it == "Blue") "Blau" else it })
        val e = src("Editing.kt")
        assertTrue(e.contains("Icon(vec, Glyphs.spokenName(name), tint = Color(fg), modifier = Modifier.size(23.dp))"))
        assertTrue(e.contains(".semantics { contentDescription = color?.let(Glyphs::colorName) ?: t(\"Keine Farbe\", \"No color\") }"))
        assertTrue(s.contains("selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onChange(k) }.padding(8.dp)"))
    }

    @Test fun nachpruefungRunde1() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        // App-Starts: höchstens 30 s ungespeichert, vor einem Update gespeichert
        assertTrue(src("Apps.kt").contains("private const val RECORD_DELAY = 30_000L"))
        assertTrue(src("Updater.kt").contains("Usage.flush()\n        val info = infoOf(state) ?: return") || src("Updater.kt").contains("Usage.flush()\r\n        val info = infoOf(state) ?: return"))
        // Das gezogene Symbol rechnet mit denselben Namen wie das Raster
        assertTrue(src("Home.kt").contains("state.geo.labels = labels"))
        assertTrue(src("Home.kt").contains("g.cellH * g.unit / density.density, g.labels, s,"))
        // TalkBack: jedes Gimbo-Symbol hat einen eigenen Namen
        for ((name, _) in Glyphs.ALL) assertTrue(name, Glyphs.spokenName(name) != name)
        assertFalse(src("SettingsActivity.kt").contains("keinen ständig laufenden Hintergrunddienst"))
    }

    @Test fun widgetsNachPaketMeldungNeuVerbinden() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val apps = src("Apps.kt")
        // Aufgetaut, Komponente wieder an, SD-Karte zurück: Android hat die Widget-IDs gelöscht, Gimbo verbindet neu
        assertTrue(apps.contains("Icons.forget(pkg); Widgets.packagesChanged(listOf(pkg))"))
        assertTrue(apps.contains("pkgs.forEach(Icons::forget); Widgets.packagesChanged(pkgs.toList())"))
        assertTrue(apps.contains("if (old.isNotEmpty()) addFresh(pkg, user, new)\n            Widgets.packagesChanged(listOf(pkg))") || apps.contains("if (old.isNotEmpty()) addFresh(pkg, user, new)\r\n            Widgets.packagesChanged(listOf(pkg))"))
        val w = src("Widgets.kt")
        assertTrue(w.contains("rebindScope.launch { runCatching { rebind() } }"))
        assertTrue(w.contains("rebinding.withLock { rebindNow() }"))
        // Die gemerkte Info liest neu, wenn sich der Anbieter geändert hat
        assertTrue(src("Views.kt").contains("own, Widgets.version(item.pkg)) { Widgets.info(item.widget) }"))
    }

    @Test fun dialogSchliesstNachGeladenerSicherung() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Store.kt").contains("fun restore(data: Pair<Settings, List<Item>>, onboarded: Boolean = true) {\n        loads.intValue++") ||
            src("Store.kt").contains("fun restore(data: Pair<Settings, List<Item>>, onboarded: Boolean = true) {\r\n        loads.intValue++"))
        val o = src("Overlays.kt")
        assertTrue(o.contains("val opened = androidx.compose.runtime.remember(asked) { Store.loads.intValue }"))
        assertTrue(o.contains("asked?.takeIf { Store.loads.intValue == opened }"))
    }

    @Test fun sammelzeitVorschauUndGeborgtesSymbol() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        // Eine Folge von App-Starts verschiebt das Speichern nicht immer weiter
        val apps = src("Apps.kt")
        val rec = apps.substringAfter("fun record(key: String)").substringBefore("fun recent(")
        assertFalse(rec.contains("removeCallbacks(save)"))
        assertTrue(rec.contains("if (dirty) return"))
        // Vorschau der Ordnerbreite rechnet mit der echten Bildschirmbreite
        assertTrue(src("SettingsActivity.kt").contains("val k = w / screen.coerceAtLeast(1f)"))
        assertFalse(src("SettingsActivity.kt").contains("val k = w / 400f"))
        // Geborgte Symbole direkt an Elementen frischen sich nach dem Update ihres Pakets auf
        assertTrue(src("Icons.kt").contains("val onItems = Store.items.value.any { borrowed(it.icon) }"))
    }

    @Test fun stapelWischenUndGroesseRahmen() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val home = src("Home.kt")
        // Stapel: neue Wartezeit nach jedem Wechsel, nicht unter dem Finger
        assertTrue(home.contains("LaunchedEffect(item.id, stack.size, s.stackAuto, lifecycle, idx)"))
        assertTrue(home.contains("wait = period - (android.os.SystemClock.uptimeMillis() - Widgets.touchedAt)"))
        assertTrue(src("Widgets.kt").contains("touchedAt = ev.eventTime"))
        // Schublade fährt zu: die nächste Geste gilt
        val g = home.substringAfter("private fun Modifier.homeGestures")
        assertTrue(g.indexOf("state.stopClosing()") in 0 until g.indexOf("if (state.busy) return@awaitEachGesture"))
        assertTrue(src("HomeState.kt").contains("closing = target == 0f"))
        // Größe ändern: Dock und Suchleisten bedienen nichts, ein Tipp schließt den Rahmen
        assertEquals(5, Regex("ResizeGuard\\(state(, center)?\\) \\{ (SearchBar|Dock)\\(").findAll(home).count())
    }

    @Test fun ablegenOhnePlatzUndDoppeltesAnheften() {
        val grid = Grid(5, 6)
        val dock = (0 until 5).map { Item(10L + it, Kind.APP, DOCK, 0, it, 0, 1, 1, pkg = "x.d$it", cls = "x.d$it.M") }
        val m = Item(1, Kind.APP, 99L, 0, 0, 0, 1, 1, pkg = "x.m", cls = "x.m.M")
        val folder = Item(99, Kind.FOLDER, DESKTOP, 0, 0, 0, 1, 1)
        val other = Item(2, Kind.APP, 99L, 0, 1, 0, 1, 1, pkg = "x.o", cls = "x.o.M")
        val act = Item(20, Kind.ACTION, DOCK, 0, 4, 0, 1, 1, cls = "drawer")
        val items = dock.dropLast(1) + act + folder + m + other
        // Volles Dock, Ablegen auf eine Aktion: abgelehnt, und das wird gemeldet
        var full = false
        assertSame(items, Layout.drop(items, m, Target.Dock(4), grid, 5) { full = true })
        assertTrue(full)
        // Zurück an den eigenen Platz ist keine Ablehnung
        full = false
        val d0 = dock[0]
        assertSame(items, Layout.drop(items, d0, Target.Dock(0), grid, 5) { full = true })
        assertFalse(full)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val home = src("Home.kt")
        assertTrue(home.contains("if (full) { Apps.toast(ctx, t(\"Kein Platz\", \"No room\")); return }\n    if (fromFolder) state.folder = null") ||
            home.contains("if (full) { Apps.toast(ctx, t(\"Kein Platz\", \"No room\")); return }\r\n    if (fromFolder) state.folder = null"))
        assertTrue(home.contains("if (d.fromDrawer && d.item.pkg.isNotEmpty() && Apps.list.value.none { it.pkg == d.item.pkg && it.serial == d.item.user }) return"))
        assertTrue(src("PinActivity.kt").contains("t(\"Liegt schon auf dem Startbildschirm\", \"Already on the home screen\")"))
    }

    @Test fun sucheTrefferUndAuswahl() {
        // Daten mit Bindestrich sind keine Rechnung, große Zahlen weiter schon
        assertNull(Calc.eval("22-12-2024"))
        assertNull(Calc.eval("12-22-2024"))
        assertNotNull(Calc.eval("100-20-5"))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val f = src("Finder.kt")
        // Dateien nach Trefferart, erst dann Vorschaubilder
        assertTrue(f.contains("return rows.sortedBy { Search.rank(it.name, q)"))
        // Verlassen bricht laufende Abfragen ab
        assertTrue(f.contains("try { work.await() } finally { signal.cancel() }"))
        // Filter Verknüpfungen nur als Standard-Startbildschirm, Store-Zeile kennt die Sperre
        assertTrue(f.contains("if (s.searchShortcuts && shortcutsOk.value) add(SHORTCUTS)"))
        assertTrue(f.contains("Store.settings.value.hidden.hashCode()) * 2 + if (hiddenLocked()) 1 else 0"))
        // Nur noch angeheftete Verknüpfungen, die nicht mehr liegen, sind keine Treffer
        assertTrue(f.contains("(!it.onlyPinned || placed[it.pkg to it.serial]?.contains(it.id) == true)"))
        assertTrue(src("SearchCards.kt").contains("{ noApp(ctx) }") && src("Drawer.kt").contains("{ noApp(ctx) }"))
        // „Immer“ gilt auch ohne Sperre und mit sichtbaren Apps
        val sh = src("Sheets.kt")
        assertTrue(sh.contains("if (!locked && saved == null)"))
        assertTrue(sh.contains("saved != null && saved in usable -> Way.PICK"))
    }

    @Test fun nachpruefungSuchleisteDatumStapel() {
        // Bindestrich-Ketten mit kurzem Jahr bleiben Rechnungen, nur vierstellige Jahre sind Daten
        assertNotNull(Calc.eval("20-10-10"))
        assertNotNull(Calc.eval("5-3-10"))
        assertNull(Calc.eval("22-12-2024"))
        assertNull(Calc.eval("12/24/25"))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val home = src("Home.kt")
        // Schmale Suchleiste bleibt mittig: der Rahmen um sie wird ausgerichtet
        assertEquals(3, Regex("ResizeGuard\\(state, center\\) \\{ SearchBar\\(").findAll(home).count())
        assertTrue(home.contains("Box(modifier) {"))
        assertFalse(home.contains("val barPad = Modifier.align("))
        // Stapel: jede Berührung zählt, auch beim Scrollen einer Liste
        assertTrue(src("Widgets.kt").contains("override fun dispatchTouchEvent(ev: MotionEvent): Boolean {\n            touchedAt = ev.eventTime") ||
            src("Widgets.kt").contains("override fun dispatchTouchEvent(ev: MotionEvent): Boolean {\r\n            touchedAt = ev.eventTime"))
    }

    /** Umzug: Entsperren aus der Oberfläche (kein Absturz nach Drehen auf Android 8/9), Abbruch vergisst die Datei; Laden behält die Begrüßung. */
    @Test fun umzugEntsperrenUndLaden() {
        val st = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        assertTrue(st.contains("runCatching { legacy.launch(i) }.onFailure { no.value() }"))
        assertFalse(st.contains("if (got != null && Store.settings.value.protectHidden) unlockImport()"))
        assertTrue(st.contains("if (foreign != null && Store.settings.value.protectHidden && !Guard.unlocked) { if (front()) unlockImport()"))
        assertTrue(st.contains("if (!turning()) scope.launch {"))
        assertTrue(st.contains("Spaces.others().map(Apps::serial)), onboarded = Store.settings.value.onboarded)"))
    }

    /** Updater: fragt vor jedem Installieren neu, nennt den Grund einer Ablehnung, ignoriert alte Aufrufe aus „Letzte Apps“. */
    @Test fun updaterFrischUndGruende() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val u = src("Updater.kt")
        val inst = u.substringAfter("fun install(ctx: Context) {").substringBefore("private fun installNow")
        assertTrue(inst.indexOf("check(ctx)") in 1 until inst.indexOf("installNow(ctx)"))
        assertTrue(u.contains("val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)"))
        assertTrue(u.contains("state = UpdateState.Failed(failure(status), infoOf(state))"))
        // Startprofil: vor dem Übergeben gemerkt und nach einem Fehler weggelassen, sonst scheiterte jedes weitere Update daran
        assertTrue(u.indexOf("putString(WITH_PROFILE, version.takeIf { dm != null })") in 1 until u.indexOf("openWrite(\"base.dm\""))
        assertEquals(2, Regex("""\n +noteFailure\(ctx, """).findAll(u).count())
        // Der Merker vom vorigen Update gilt nicht mehr, wenn schon die APK nicht in die Sitzung passt
        val com = u.substringAfter("private fun commit(ctx: Context, file: File) {")
        assertTrue(com.indexOf("remove(WITH_PROFILE)") in 1 until com.indexOf("installer.createSession("))
        assertFalse(Updater.failure(android.content.pm.PackageInstaller.STATUS_FAILURE_STORAGE) == Updater.failure(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED))
        assertFalse(Updater.failure(android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT) == Updater.failure(android.content.pm.PackageInstaller.STATUS_FAILURE))
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return"))
    }

    /** Release-Notizen bleiben unter GitHubs Grenze: erst Abzeichen als Text, dann Verweis auf den Changelog. */
    @Test fun releaseNotizenGrenze() {
        val wf = java.io.File("../../.github/workflows/build.yml").readText()
        assertTrue(wf.contains("\$max = 124000"))
        assertTrue(wf.contains("\$nfix = & \$rows \$defix"))
        assertTrue(wf.contains("if (\$notes.Length -gt \$max) { throw"))
        assertEquals(3, Regex("\\\$notes = & \\\$make").findAll(wf).count())
    }

    /** Leistung: Ziehen und Ablegen bauen nur betroffene Zellen neu, ein App-Update lädt nur die Symbole dieser App neu. */
    @Test fun neuaufbauNurWoNoetig() {
        val folder = Item(1, Kind.FOLDER)
        val a = Item(2, Kind.APP, container = 1, pkg = "a")
        val b = Item(3, Kind.APP, container = 1, x = 1, pkg = "b")
        val loose = Item(4, Kind.APP, pkg = "c")
        val before = Kids.of(listOf(folder, a, b, loose))
        // Eine Änderung außerhalb des Ordners: gleicher Inhalt gilt als gleich (die Zelle wird übersprungen)
        val after = Kids.of(listOf(folder, a, b, loose.copy(x = 3)))
        assertEquals(before[1L], after[1L])
        assertFalse(before[1L] === after[1L])
        // Im Ordner verschoben: neu
        assertFalse(before[1L] == Kids.of(listOf(folder, a.copy(x = 2), b, loose))[1L])
        assertNull(before[4L])
        assertEquals(listOf(Item(10, Kind.WIDGET), Item(11, Kind.WIDGET, container = 10, x = 0)),
            Layout.stack(listOf(Item(10, Kind.WIDGET)) + Kids.of(listOf(Item(11, Kind.WIDGET, container = 10)))[10L]!!.list, 10))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val home = src("Home.kt")
        assertTrue(home.contains("val hidden by remember(state, item.id) { derivedStateOf { state.drag?.item?.id == item.id } }"))
        assertFalse(home.contains("Cell(item, items,"))
        assertEquals(3, Regex("Cell\\(item, kids\\[item.id\\] \\?: Kids.NONE,").findAll(home).count())
        val v = src("Views.kt")
        val appIcon = v.substringAfter("fun appIcon(").substringBefore("return icon")
        assertFalse(appIcon.contains("val apps = Apps.list.value"))
        assertTrue(appIcon.contains("px, area, item)), px, gen, ver, area, item) {"))
        assertTrue(src("Icons.kt").contains("else if (removed.isNotEmpty() || Apps.list.value.any { it.pkg == pkg }) versions[pkg] = version(pkg) + 1"))
    }

    /** Kleinere Funde: Umzug mit einem Dock-Symbol, Einstellungssuche, Reste und Symbole, Texte. */
    @Test fun kleinereFundeNachV19() {
        fun row(id: Long, container: Long, screen: Long, x: Int) =
            LauncherImport.Row(id, null, "#Intent;component=com.a$id/.Main;end", container, screen, x, 0, 1, 1, 0, null, null, 0)
        val all: (String, String?, Long) -> String? = { p, c, _ -> c ?: "$p.Main" }
        // Ein einziges Dock-Symbol mit Platz in cellX und Seite in screen: bleibt in der Mitte
        val one = LauncherImport.convert(listOf(row(1, -101, 0, 3), row(2, -100, 0, 0)), 0, resolve = all)!!
        assertEquals(listOf(3), one.items.filter { it.inDock }.map { it.x })
        // Launcher3: Rang in screen und cellX (oder cellX 0 beim senkrechten Dock): unverändert
        val l3 = LauncherImport.convert(listOf(row(1, -101, 2, 2), row(2, -101, 4, 0), row(3, -100, 0, 0)), 0, resolve = all)!!
        assertEquals(listOf(2, 4), l3.items.filter { it.inDock }.map { it.x }.sorted())
        // Einstellungssuche: Schrift und Widgets führen zum Startbildschirm
        assertEquals("home", OwnSettingsSearch.find("Schrift").first())
        assertTrue("home" in OwnSettingsSearch.find("Widget"))
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("Mit „Liste schützen“ bleiben sie nur noch auf dem Startbildschirm und in Ordnern."))
        assertTrue(st.contains("modifier = Modifier.clip(CircleShape).clickable { removing = name }"))
        assertFalse(st.contains("for (f in current.fixes) Text("))
        assertTrue(src("IconStyle.kt").contains("if (fit(contrast(full), c, px)) full.recycle() else fit(full, c, px)"))
        assertTrue(src("Icons.kt").contains("if (!disk.isDirectory) disk.mkdirs()"))
        assertTrue(src("HomeActivity.kt").contains("Updater.cleanup(this); LauncherImport.cleanup(this)"))
    }

    /** Kontrast: Gimbo-Symbole in allen Farben lesbar, „Einfarbig“ hell mit dunklerem Zeichen, alte Bilder auf der Platte abgelöst. */
    @Test fun symbolKontrast() {
        for (hex in Glyphs.COLORS) {
            val c = (0xFF000000 or hex.toLong(16)).toInt()
            for (style in listOf("fill", "tonal")) {
                val (bg, fg) = Glyphs.colors(c, style)
                assertTrue("$hex $style", Glyphs.contrast(bg, fg) >= 3f)
            }
        }
        // Gelb bekommt ein dunkles Zeichen, Blau behält das weiße
        assertEquals(0xFF1E2330.toInt(), Glyphs.colors(0xFFE0A32E.toInt(), "fill").second)
        assertEquals(0xFFFFFFFF.toInt(), Glyphs.colors(0xFF4A68C9.toInt(), "fill").second)
        assertEquals(21f, Glyphs.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01f)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("IconStyle.kt").contains("""when (color) { "mint" -> 0.48f; "sand" -> 0.52f; "slate" -> 0.46f; else -> 0.66f }"""))
        assertTrue(src("Icons.kt").contains("private const val RENDER = 10"))
    }

    /** Hinweise über der Tastatur und für TalkBack hörbar; Auswahl, Suchfeld und Buchstabenleiste mit TalkBack. */
    @Test fun hinweiseUndTalkBack() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n") }
        val sh = src("Sheets.kt")
        assertTrue(sh.substringAfter("fun NoticeHost(").substringBefore("fun NoticePill(").contains(".imePadding().padding(bottom = bottom)"))
        assertTrue(sh.contains("if (hosts > 0 && !spoken && !covered()) text.value"))
        assertTrue(sh.contains(".semantics { selected = on }\n                    .clickable(onClickLabel = "))
        val dr = src("Drawer.kt")
        assertTrue(dr.contains(".semantics { if (state.query.isEmpty()) contentDescription = SearchScope.hint(only) }"))
        assertTrue(dr.contains("fillMaxHeight(0.8f).clearAndSetSemantics { }"))
    }

    /** Umzug-Rückfrage kommt nach dem Verlassen wieder, Zurücksetzen fragt nach, Auswahl übersteht das Drehen, Abbruch gibt Bilder frei. */
    @Test fun einstellungenRueckfragen() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n") }
        val st = src("SettingsActivity.kt")
        assertTrue(st.contains("if (Guard.unlocked && BackupHold.foreign.value != null) BackupHold.relock = true\n            Guard.unlocked = false"))
        assertTrue(st.contains("LaunchedEffect(foreign, BackupHold.again.intValue)"))
        // Dieselbe Datei liefert ein gleiches Ergebnis: ohne Leeren davor bliebe eine neue Wahl stumm
        assertTrue(st.contains("foreign = null\n        reading = true"))
        assertFalse(st.contains("onDismissRequest = { pending = null },"))
        assertFalse(st.contains("""t("Alle zurücksetzen", "Reset all")) { set"""))
        assertFalse(st.contains("""t("Auf A–Z zurücksetzen", "Reset to A–Z")) { set"""))
        assertTrue(st.contains("var editing by androidx.compose.runtime.saveable.rememberSaveable"))
        assertTrue(src("Editing.kt").contains("var chosen by androidx.compose.runtime.saveable.rememberSaveable"))
    }

    /** Übersicht sofort zu: eine noch laufende Öffnen-Bewegung zieht sie nicht wieder auf; nach dem Laden einer Sicherung ist alles Offene zu. */
    @Test fun uebersichtBleibtZuUndFensterNachLaden() {
        val clock = androidx.compose.runtime.BroadcastFrameClock()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + clock)
        val st = HomeState()
        st.settle(scope, 1f)
        for (i in 0..5L) clock.sendFrame(i * 16_000_000L)
        assertTrue("läuft", st.drawer > 0f && st.drawer < 1f)
        st.shutDrawer()
        for (i in 6..40L) clock.sendFrame(i * 16_000_000L)
        assertEquals(0f, st.drawer, 0f)
        val dir = java.io.File("src/main/java/dev/hiarni/gimbo/home")
        // Nirgends mehr nur die Lage setzen, ohne die Bewegung zu beenden
        for (f in listOf("HomeActivity.kt", "Overlays.kt", "Drawer.kt", "Home.kt")) assertFalse(f, java.io.File(dir, f).readText().contains("state.drawer = 0f"))
        val ha = java.io.File(dir, "HomeActivity.kt").readText()
        assertTrue(ha.contains("if (p.stackOn >= 0 && !p.stale)"))
        assertTrue(ha.contains("if (p.replace >= 0 && !p.stale)"))
        // Gleich beim Laden, nicht erst bei der Rückkehr zum Startbildschirm
        assertTrue(ha.contains("snapshotFlow { Store.loads.intValue }.drop(1).collect { state.drag = null; state.closeOverlays() }"))
        assertTrue(java.io.File(dir, "Store.kt").readText().contains("runCatching { Widgets.forgetTarget() }"))
    }

    /** Höchstens 12 Seiten, auf jedem Weg: sind alle voll, wird nichts abgelegt statt eine 13. Seite angelegt. */
    @Test fun nieEineDreizehnteSeite() {
        val g = Grid(2, 2)
        val full = (0 until Settings.MAX_PAGES).flatMap { p -> (0..1).flatMap { y -> (0..1).map { x -> Item(p * 4L + y * 2 + x, Kind.APP, DESKTOP, p, x, y, pkg = "p$p$x$y", cls = "M") } } }
        assertEquals(Settings.MAX_PAGES, Layout.firstFree(full, 1, 1, g).first)
        assertNull(Layout.freeSpot(full, 1, 1, g))
        assertNull(Layout.freeSpot(full, 1, 1, g, 5))
        // Vorn ist noch etwas frei: dorthin, auch wenn ab der aktuellen Seite alles voll ist
        assertEquals(Triple(2, 1, 0), Layout.freeSpot(full.filter { !(it.page == 2 && it.x == 1 && it.y == 0) }, 1, 1, g, 7))
        assertEquals(Triple(0, 0, 0), Layout.freeSpot(emptyList(), 1, 1, g))
        // Ordner auflösen ohne Platz: der Ordner bleibt ganz
        val f = full.filter { it.id != 0L } + Item(100, Kind.FOLDER, DESKTOP, 0, 0, 0) +
            (0..2).map { Item(101L + it, Kind.APP, 100, x = it, pkg = "k$it", cls = "M") }
        assertEquals(f, Layout.unfold(f, 100, g))
        // Kein Weg ruft die Suche ohne Grenze auf
        for (n in java.io.File("src/main/java/dev/hiarni/gimbo/home").listFiles()!!) if (n.name != "Model.kt") assertFalse(n.name, n.readText().contains("firstFree("))
    }

    /** Falsch datierte Stände (Uhr ging vor) stehen hinten und gehen zuerst; geht die Uhr nach, bleibt alles wie nach Namen. */
    @Test fun staendeMitFalschemDatum() {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
        val now = fmt.parse("2026-12-21 14:00")!!.time
        val days = (15..21).map { "auto-2026-12-$it.json" }.sortedDescending()
        val wrong = "auto-2027-06-01.json"
        assertEquals(days + wrong, Store.newestFirst(days + wrong, now))
        assertEquals(listOf(wrong), Store.surplus(Store.newestFirst(days + wrong, now), now))
        val snaps = (10..13).map { "auto-2026-11-$it-090000-import.json" }.sortedDescending()
        val bad = "auto-2027-06-01-090000-load.json"
        val out = Store.surplus(Store.newestFirst(snaps + bad, now), now)
        // Kein echter Stand muss wegen des falschen gehen; über der Höchstzahl geht der falsche zuerst
        assertEquals(listOf(snaps.last()), out)
        val ten = (0..9).map { "auto-2026-12-20-10000$it-load.json" }.sortedDescending()
        assertEquals(listOf(bad), Store.surplus(Store.newestFirst(ten + bad, now), now))
        // Auch wenn die falsch datierten überwiegen: die heutige bleibt, eine falsche geht
        val ahead = (1..7).map { "auto-2027-01-0$it.json" }.sortedDescending()
        assertEquals(listOf("auto-2027-01-01.json"), Store.surplus(Store.newestFirst(ahead + "auto-2026-12-21.json", now), now))
        // Morgen (andere Zeitzone) ist noch kein Fehler
        assertEquals("auto-2026-12-22.json", Store.newestFirst(days + "auto-2026-12-22.json", now).first())
        // Uhr auf 1970 (Akku leer): kein echter Stand vor Umzug geht verloren
        val dead = fmt.parse("1970-01-01 02:00")!!.time
        val young = (1..9).map { "auto-2026-12-20-10000$it-load.json" }.sortedDescending()
        assertEquals(young, Store.newestFirst(young, dead))
        assertTrue(Store.surplus(young, dead).isEmpty())
    }

    /** Spätes Laden nach einem App-Update, gefälschtes Anheften, Verknüpfungstreffer einer eben entfernten App. */
    @Test fun symboleAnheftenTreffer() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n") }
        assertTrue(src("Icons.kt").substringAfter("fun forget(pkg: String) {").substringBefore("synchronized(packs)").contains("epoch.incrementAndGet()"))
        val ap = src("Apps.kt")
        assertTrue(ap.indexOf("list.value = sorted") in 0 until ap.indexOf(".forEach(Icons::forget)"))
        val pin = src("PinActivity.kt")
        assertTrue(pin.indexOf("req.accept() }") < pin.indexOf("?.takeIf { it.isPinned }") && pin.indexOf("?.takeIf { it.isPinned }") < pin.indexOf("Kind.SHORTCUT, DESKTOP"))
        assertTrue(src("Finder.kt").contains("it.app == it.pkg || Apps.entryOf(it.pkg, it.serial, it.cls) != null"))
    }

    /** Folgefehler der Abschlussprüfung d77e263: Auswahl eines anderen Ordners, Suchtext bei TalkBack, Tastatur vor Android 11, verlassene Abfrage. */
    @Test fun folgefehlerD77e263() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n") }
        // Startbildschirm: die Haken einer beendeten Auswahl dürfen nicht im nächsten Ordner landen
        val o = src("Overlays.kt").substringAfter("LocalSaveableStateRegistry provides null) {").substringBefore("\n        }\n")
        assertTrue(o.contains("FolderAppsDialog(") && o.contains("GroupAppsDialog("))
        assertTrue(src("Drawer.kt").contains("if (state.query.isEmpty()) contentDescription = SearchScope.hint(only)"))
        assertTrue(src("Sheets.kt").contains("if (hosts > 0 && !spoken && !covered())"))
        val s = src("SettingsActivity.kt")
        // Verlassen während der Abfrage: Datei behalten; nie aus dem Hintergrund fragen
        assertTrue(s.contains("{ if (front()) foreign = null else BackupHold.relock = true }"))
        assertTrue(s.contains("{ if (front()) unlockImport() else BackupHold.relock = true }"))
        assertTrue(src("HomeActivity.kt").contains("val from = if (p.stale) 0 else p.page"))
        assertTrue(src("Widgets.kt").contains("remove(\"pendingStack\").remove(\"pendingPage\").apply()"))
    }

    /** Gezogenes Symbol behält die Größe aus Dock, Ordner oder Raster, statt auf die Rastergröße zu springen. */
    @Test fun ziehenBehaeltSymbolgroesse() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertTrue(src("Home.kt").contains("state.drag = Drag(item, grab, size, false, spec)"))
        assertTrue(src("Overlays.kt").contains("state.drag = Drag(k, grab, size, false, spec)"))
        assertTrue(src("Home.kt").substringAfter("val d = state.drag ?: return").contains("val spec = d.icon ?: remember("))
    }

    /** Die Erklärung zum Benachrichtigungszugriff stimmt: Titel und Text zeigt das Menü. Fremde Apps öffnen stürzt nie ab. */
    @Test fun ehrlicherHinweisUndFehlendeApps() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        for (f in listOf("SettingsActivity.kt", "Overlays.kt")) for (w in listOf("weder gelesen", "nichts gelesen", "never read", "nothing read")) assertFalse(f, src(f).contains(w))
        val open = Regex("""\b(gallery|export|import|other|folder)\.launch\(|\buri\.openUri\(""")
        val lines = src("SettingsActivity.kt").lines().filter { open.containsMatchIn(it) }
        assertEquals(9, lines.size)
        for (l in lines) assertTrue(l.trim(), open.findAll(l).all { l.substring(0, it.range.first).endsWith("opening(ctx) { ") })
    }

    /** Endlos ohne Animationen: Vorlauf von einer Seite; Halbraster: Ziel unter dem gezogenen Bild; Größe ändern trotz zu kleiner Höhe. */
    @Test fun ziehenVorlaufMitteUndGriffe() {
        for (pages in 2..12) for (away in 0..pages) assertTrue(keptPages(loop = true, pages = pages, away = away) >= away + 1)
        // Halbraster 8 × 10, halbe Zelle 50 × 80; Symbol aus einem Ordner mit 2 Spalten: Zelle 200 breit, Symbol in der Mitte
        val st = HomeState()
        st.geo.grid = androidx.compose.ui.geometry.Rect(0f, 100f, 400f, 900f); st.geo.cellW = 50f; st.geo.cellH = 80f
        val s = Settings(cols = 4, rows = 5, subgrid = true, dock = false)
        val o = { x: Float, y: Float -> androidx.compose.ui.geometry.Offset(x, y) }
        val app = Item(Layout.DRAG_ID, Kind.APP, pkg = "a", cls = "A")
        // Finger auf der Mitte des Bildes bei (250, 420): Platz 2 × 2 (100 × 160) um diese Mitte, also ab (200, 340) = Zelle 4, 3
        assertEquals(Target.Cell(0, 4, 3), targetAt(st, o(250f, 420f), Drag(app, o(100f, 80f), androidx.compose.ui.unit.IntSize(200, 160), true), s))
        // Aus dem Raster selbst (gleich große Zelle) bleibt es wie bisher
        assertEquals(Target.Cell(0, 4, 3), targetAt(st, o(250f, 420f), Drag(app, o(50f, 80f), androidx.compose.ui.unit.IntSize(100, 160), false), s))
        // Widget 2 × 1 bei Mindestmaß 2 × 2: Breite lässt sich ändern, Höhe wachsen, nichts unter das Mindestmaß schrumpfen
        val g = Grid(5, 6)
        val w = Item(1, Kind.WIDGET, w = 2, h = 1)
        assertTrue(resizeOk(w, w.copy(w = 3), 2, 2, g))
        assertTrue(resizeOk(w, w.copy(h = 2), 2, 2, g))
        assertFalse(resizeOk(w, w.copy(w = 1), 2, 2, g))
        assertFalse(resizeOk(w, w.copy(h = 0), 2, 2, g))
        assertFalse(resizeOk(w.copy(h = 3), w.copy(h = 1), 2, 2, g))
        assertTrue(resizeOk(w.copy(w = 5), w.copy(w = 5, h = 2), 9, 2, g))
    }

    /** Rechner: Aufschlag nur bei einer Prozentzahl allein; Suchfeld merkt nichts übers Prozessende, „Öffnen mit“ scrollt, Suchleiste hat immer einen Namen. */
    @Test fun prozentImProduktUndSuchfeld() {
        val de = java.util.Locale.GERMANY
        for ((q, r) in listOf("100+50*10%" to "105", "80+20/10%" to "280", "100-50*10%" to "95", "240+19%" to "285,6", "200-10%" to "180",
            "100*2+10%" to "220", "100+(5+5)%" to "110", "100+(2*5)%" to "110", "100+10%+50*10%" to "115", "50*10%" to "5", "100+10%*2" to "100,2",
            "100+2^10%" to "101,071773", "100-2^10%" to "98,928227", "100+(2^3)%" to "108", "100+-2^10%" to "98,928227", "2^3+10%" to "8,8"))
            assertEquals(q, r, Calc.eval(q, de)?.second)
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        assertFalse(src("Drawer.kt").contains("rememberTextFieldState"))
        val card = src("Sheets.kt").substringAfter("fun SheetCard(").substringBefore("content = content")
        assertTrue(card.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(src("Home.kt").contains("semantics { if (hint.isEmpty() && onButton != null) contentDescription = t(\"Suchen\", \"Search\") }"))
    }

    /** Umzug mit halben Zellen: ein Symbol zählt 2 × 2, und das Raster aus dem Export gilt auch dann; nichts rutscht nach vorn. */
    @Test fun umzugHalbrasterVolleBreite() {
        val all: (String, String?, Long) -> String? = { p, c, _ -> c ?: "$p.Main" }
        fun app(p: String, col: Double, row: Double) =
            """{"placement":{"kind":"grid","page":0,"column":$col,"row":$row},"content":{"kind":"app","app":{"component":"$p/.Main"}}}"""
        val icons = (0..3).joinToString(",") { app("com.a$it", it + 0.5, 4.5) }
        // Vier mittig gesetzte Symbole in der Reihe 4,5 eines 5 × 6 Rasters
        val r = LauncherImport.fromHomeJson("""{"kind":"home","columns":5,"rows":6,"items":[$icons]}""", 0, null, all)!!
        assertTrue(r.subgrid)
        assertEquals(listOf(5, 6), listOf(r.cols, r.rows))
        // Ohne Angabe im Export: groß genug für alles, nichts wird umgesetzt
        val bare = LauncherImport.fromHomeJson("""{"kind":"home","items":[$icons]}""", 0, null, all)!!
        assertEquals(listOf(5, 6), listOf(bare.cols, bare.rows))
        for (x in listOf(r, bare)) {
            val fit = Layout.fit(x.items, Settings(cols = x.cols, rows = x.rows, subgrid = true).grid, x.dockSlots)
            assertEquals(listOf(1 to 9, 3 to 9, 5 to 9, 7 to 9), fit.sortedBy { it.x }.map { it.x to it.y })
        }
        // Ganze Zellen bleiben wie bisher; ein Widget zählt mit seiner echten Größe
        val whole = LauncherImport.fromHomeJson("""{"kind":"home","items":[${app("com.a", 3.0, 4.0)}]}""", 0, null, all)!!
        assertFalse(whole.subgrid)
        assertEquals(listOf(4, 5), listOf(whole.cols, whole.rows))
        val w = LauncherImport.fromHomeJson("""{"kind":"home","items":[${app("com.a", 0.5, 0.0)},{"placement":{"kind":"grid","page":0,"column":0,"row":1,"columnSpan":4,"rowSpan":2},"content":{"kind":"widget","provider":"com.w/.Uhr"}}]}""", 0, null, all)!!
        assertEquals(listOf(4, 3), listOf(w.cols, w.rows))
    }

    /** Ordner-Sicherung: nach einem Fehler von selbst erneut, nach jeder Ordnerwahl sofort (auch bei demselben Ordner). */
    @Test fun ordnerSicherungErneutVersuchen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertTrue(src("Store.kt").substringAfter("private fun writeFolder(").substringBefore("\n    }\n").contains("if (err != null) folderIo.postDelayed(folderLater, 3_600_000L)"))
        assertTrue(src("Store.kt").contains("io.post { written = null; folderIo.post { folderFor = \"\" } }\n        flush()"))
        assertTrue(src("SettingsActivity.kt").contains("set { it.copy(backupFolder = uri.toString()) }\n        Store.folderPicked()"))
    }

    /** Rechner: aufgehende Kommazahlen ergeben 0, ausgeschriebene Einheiten werden erkannt, Telefonnummern mit Leerzeichen oder „+“ nicht gerechnet. */
    @Test fun rechnerRestEinheitenNummern() {
        val de = java.util.Locale.GERMANY
        for (q in listOf("20-19,9-0,1", "1,1+2,2-3,3", "0,1+0,2-0,3", "4,35*100-435", "1000000,1-1000000-0,1", "5-5"))
            assertEquals(q, "0", Calc.eval(q, de)?.second)
        // Richtige Ergebnisse neben großen Zahlen sind kein Rundungsrest
        for ((q, r) in listOf("100000000000001-100000000000000" to 1.0, "1000000000000000-999999999999995" to 5.0, "10^15-10^15+5" to 5.0,
            "100000000000000,5-100000000000000" to 0.5, "1000000-1000000+0,0000000001" to 1e-10))
            assertEquals(q, r, Calc.eval(q, de)!!.second.replace(',', '.').toDouble(), r * 1e-6)
        // Kleine echte Werte bleiben
        assertEquals("0,001", Calc.eval("1,001-1", de)?.second)
        assertEquals("0,0000001", Calc.eval("0,0000003-0,0000002", de)?.second)
        assertEquals("0,3", Calc.eval("0,1+0,2", de)?.second)
        for ((q, r) in listOf("1 Stunde in Minuten" to "60 min", "1 Minute in Sekunden" to "60 s", "2 Stunden in Minuten" to "120 min", "5 Kilometern in Metern" to "5000 m",
            "48 Stunden in Tagen" to "2 d", "1 hour in minutes" to "60 min", "120 seconds to minutes" to "2 min", "3 kilometers in meters" to "3000 m", "2 litres in ml" to "2000 ml",
            "10 meters in cm" to "1000 cm", "3 hrs in min" to "180 min", "1 kilometre in m" to "1000 m", "5 km in m" to "5000 m"))
            assertEquals(q, r, Calc.eval(q, de)?.second)
        // „ms“ ist kein Meter, Unbekanntes bleibt unbekannt
        for (q in listOf("5 ms in km", "5 tischen in m", "1 stunde in meter")) assertNull(q, Calc.eval(q, de))
        for (q in listOf("0711 / 123456", "0711 - 123456", "0711-123456", "+49-711-123456", "+49 - 711 - 123456", "+1-555-123-4567")) assertNull(q, Calc.eval(q, de))
        for ((q, r) in listOf("100 - 20 - 5" to "75", "2024 - 12 - 22" to "1990", "+5-3" to "2", "1500 / 30" to "50", "+10-5-3" to "2")) assertEquals(q, r, Calc.eval(q, de)?.second)
    }

    /** Einstellungen: jede Seite mit eigener Scrollposition; Navigationstasten folgen der Fläche darunter; „Automatisch“ nur, wo es wirkt. */
    @Test fun scrollJeSeiteUndLeisten() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        val ui = src("SettingsActivity.kt").substringAfter("internal fun SettingsUi(").substringBefore("\n}\n")
        assertTrue(ui.contains("val scroll = if (page == \"main\") mainScroll else key(page) { rememberScrollState() }"))
        assertTrue(ui.contains("verticalScroll(scroll)")); assertFalse(ui.contains("verticalScroll(rememberScrollState())"))
        assertTrue(src("SettingsActivity.kt").contains("listOf(\"auto\" to if (Build.VERSION.SDK_INT >= 31)"))
        val home = src("HomeActivity.kt")
        assertTrue(home.contains("val shaded = s.navShade && !drawerUp && !state.widgets"))
        assertTrue(home.contains("LaunchedEffect(lightBars, s.statusBar, shaded)"))
        assertTrue(home.contains("isAppearanceLightNavigationBars = lightBars && !shaded"))
    }

    /** Ordner-Symbole: Bild gehört zur App, nicht zum Platz; fehlt das eigene Bild, normale Darstellung; Stapel-Punkte haben einen Namen. */
    @Test fun ordnerSymboleUndStapelPunkte() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        val v = src("Views.kt")
        assertTrue(v.contains("key(pkg, cls, serial) { produceState(")); assertTrue(v.contains("key(pkg, id, serial) { produceState("))
        assertTrue(v.contains("if (own != null && !gone) {"))
        assertTrue(v.contains("icon to (gone && icon == null)"))
        assertTrue(src("Home.kt").contains("\"Next widget, \${idx + 1} of \${stack.size}\""))
    }

    /** Löschen mit Rückfrage: Gruppe im Menü wie in den Einstellungen (ein Dialog), Stapel wie ein Ordner; Zurück schließt sie. */
    @Test fun rueckfrageGruppeUndStapel() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        val o = src("Overlays.kt")
        assertFalse(o.contains("groups = st.groups.filter { it.first != g }"))
        assertTrue(o.contains("state.removeGroup?.let { g -> RemoveGroupDialog(g) { state.removeGroup = null } }"))
        assertTrue(o.contains("if (stack.size > 1) state.removeAsk = item else removeItem(item)"))
        assertTrue(src("SettingsActivity.kt").contains("removing?.let { name -> RemoveGroupDialog(name) { removing = null } }"))
        // Alles Offene schließen (Sicherung geladen) nimmt auch die Rückfragen mit
        val st = HomeState()
        st.removeAsk = Item(1, Kind.WIDGET); st.removeGroup = "Spiele"
        st.closeOverlays()
        assertNull(st.removeAsk); assertNull(st.removeGroup)
    }

    /** Mehr belegte Seiten als erlaubt: begrenzt statt Standardwert, die Startseite bleibt. */
    @Test fun startseiteBleibtBeiZuVielenSeiten() {
        val a = Settings.fromJson(org.json.JSONObject("""{"pages":15,"homePage":4}"""))
        assertEquals(Settings.MAX_PAGES, a.pages); assertEquals(4, a.homePage)
        val b = Settings.fromJson(org.json.JSONObject("""{"pages":15,"homePage":14}"""))
        assertEquals(Settings.MAX_PAGES - 1, b.homePage)
        val c = Settings.fromJson(org.json.JSONObject("""{"pages":0,"homePage":-3}"""))
        assertEquals(Settings().pages, c.pages); assertEquals(0, c.homePage)
    }

    /** Nach dem Sperren nennt und zählt nichts mehr eine geschützte App; belegte Gruppennamen werden gemeldet. */
    @Test fun gesperrtBleibtNichtsStehen() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        val set = src("SettingsActivity.kt"); val ed = src("Editing.kt")
        assertFalse(set.contains("produceState<String?>(null, s.defaults)"))
        assertTrue(set.substringAfter("private fun savedName(").contains("s.defaults, locked, s.hidden, s.protectHidden) {\n        if (locked) value = null\n"))
        assertFalse(ed.contains("chosen.size})"))
        assertTrue(src("Actions.kt").contains("known?.second?.takeIf { !locked }"))
        assertTrue(set.contains("if (!groupNameTaken(ctx, s, n)) newName = \"\"")); assertTrue(ed.contains("if (!groupNameTaken(ctx, s, n)) newName = \"\""))
        assertTrue(ed.substringAfter("fun groupNameTaken(").substringBefore("\n}\n").contains("shownGroups(s)"))
    }

    /** Verspätetes kommt nicht mehr an: Stand lesen, Marken nach dem Trennen, Ziehen nach dem Laden, Menü beim Ziehen. */
    @Test fun verspaetetesVerfaellt() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertTrue(src("SettingsActivity.kt").substringAfter("Store.readBackup(f)?.let").substringBefore("pendingImages").contains("if (g != BackupHold.gen) return@launch"))
        assertTrue(src("Badges.kt").contains("main.post { if (listener === this) publish(counts, notes) }"))
        assertTrue(src("Home.kt").contains("cx, cy) != null || state.busy) return@detectTapGestures"))
        assertTrue(src("Apps.kt").contains("addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)"))
        assertTrue(src("Import.kt").contains("runCatching { readDb(f) }.getOrNull()?.let { return it }"))
        assertTrue(src("Editing.kt").contains("if (p < shown) state.goTo(scope, shown - 1, animate = false)"))
    }

    /** Rechner: vier Ziffern vor dem Punkt sind keine Tausendergruppe, kein Rundungsrest unter 1, kein „-0“, weitere Nummern und Daten. */
    @Test fun rechnerTrennerRestUndNummern() {
        val de = java.util.Locale.GERMANY
        val en = java.util.Locale.US
        for ((q, r) in listOf("1234.567*2" to "2469,134", "1.000*2" to "2000", "123.456*1" to "123.456", "1234567,89-1234567" to "0,89", "100000000,1-100000000" to "0,1",
            "9234567,89-9234567" to "0,89", "100000000,1-100000000-0,05" to "0,05", "-5*0" to "0", "0*-5" to "0", "-(5-5)" to "0", "1,001-1" to "0,001", "10/4-1" to "1,5"))
            assertEquals(q, r, Calc.eval(q, de)?.second)
        assertEquals("2469.134", Calc.eval("1234,567*2", en)?.second)
        for (q in listOf("+49-17612345678", "2025/12/24", "2025/1/5")) assertNull(q, Calc.eval(q, de))
        for (q in listOf("100-20-5", "20-10-10", "60/3/10", "1500-30", "2025/13/24", "500-100-1000", "+5-3")) assertNotNull(q, Calc.eval(q, de))
        val d = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        assertFalse(d.contains(".pointerInput(first) {"))
        assertTrue(d.contains("if (names) Modifier else Modifier.semantics { contentDescription = Apps.label(a) }"))
    }

    /** Seitenübersicht: vom Stapel zählt das sichtbare Widget, auch bei zu großer Nummer; ohne Stapel der Eintrag selbst. */
    @Test fun sichtbaresWidgetImStapel() {
        val base = Item(1, Kind.WIDGET, widget = 10)
        val all = listOf(base, Item(4, Kind.WIDGET, container = 1, x = 2, widget = 40), Item(2, Kind.WIDGET, container = 1, x = 1, widget = 20), Item(3, Kind.WIDGET, widget = 30))
        assertEquals(10, Layout.shownInStack(all, base, 0).widget)
        assertEquals(20, Layout.shownInStack(all, base, 1).widget)
        assertEquals(40, Layout.shownInStack(all, base, 7).widget)
        assertEquals(30, Layout.shownInStack(all, all[3], 1).widget)
        assertEquals(10, Layout.shownInStack(emptyList(), base, 1).widget)
    }

    /** Widget-Rand nach App-Update, geschützter Ersatz-Link, Haken für TalkBack, halbe Symbol-Dateien, Paket-Vorschau. */
    @Test fun widgetsSymboleUndHaken() {
        val src = { f: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n") }
        assertTrue(src("Widgets.kt").contains("super.setAppWidget(appWidgetId, info)\n            setPadding(0, 0, 0, 0)\n        }"))
        assertTrue(src("Sheets.kt").contains("openGuarded(ctx, \"websearch\", title, fallback, null, none = none)"))
        assertTrue(src("Editing.kt").contains("Layout.shownInStack(all, it, stackIndex[it.id] ?: 0).widget"))
        assertFalse(src("Sheets.kt").substringAfter("fun open(ctx: Context, key").substringBefore("/** Schlüssel von").contains("Actions.open("))
        val ed = src("Editing.kt")
        assertTrue(ed.contains("toggleable(on, role")); assertTrue(ed.contains("toggleable(app.key in apps, role")); assertTrue(ed.contains("toggleable(cover, role"))
        assertTrue(src("SettingsActivity.kt").contains("toggleable(app.key in s.hidden, role"))
        assertFalse(ed.substringAfter("fun groupNameTaken(").substringBefore("\n}\n").contains("Apps.toast"))
        assertTrue(src("Icons.kt").contains("if (!ok || !tmp.renameTo(f)) { tmp.delete(); return@runCatching }"))
        assertTrue(src("Icons.kt").contains("k.startsWith(\"pv|\$pkg|\")"))
    }

    /** Gemerkter Verknüpfungsname: jede Änderung an Ausgeblendeten, Sperre, Liste oder Verknüpfungen fragt neu. */
    @Test fun verknuepfungsnameNachAusblenden() {
        val a = Actions.labelStamp(1, 7, emptySet(), true)
        assertEquals(a, Actions.labelStamp(1, 7, emptySet(), true))
        for (b in listOf(Actions.labelStamp(1, 7, setOf("com.x/.A#0"), true), Actions.labelStamp(1, 7, emptySet(), false), Actions.labelStamp(2, 7, emptySet(), true), Actions.labelStamp(1, 8, emptySet(), true)))
            assertTrue(a != b)
    }

    /** Rechner: ganze Zahlen tragen keinen Rundungsrest, der kleine Kommawert danach bleibt. */
    @Test fun rechnerKleinerWertNebenGrossen() {
        val de = java.util.Locale.GERMANY
        for ((q, r) in listOf("10000000000-9999999999+0,000001" to "1,000001", "1000000000000-999999999999+0,0001" to "1,0001", "1000000,1+1000000,1-2000000" to "0,2",
            "100000000000000,3-100000000000000" to "0,3", "0,1+0,2-0,3" to "0", "1234567,89-1234567" to "0,89", "200+10%" to "220", "5-7,5" to "-2,5"))
            assertEquals(q, r, Calc.eval(q, de)?.second)
    }

    /** Geladenes Update: Größe und signierte Prüfsumme müssen zur Datei passen. */
    @Test fun updateDateiGeprueft() {
        val f = java.io.File.createTempFile("gimbo", ".apk")
        try {
            f.writeText("abc")
            val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            assertNull(Updater.damage(f, 3, sha)); assertNull(Updater.damage(f, 0, sha))
            assertEquals("size", Updater.damage(f, 4, sha))
            assertEquals("sha256", Updater.damage(f, 3, sha.replace('b', 'c'))); assertEquals("sha256", Updater.damage(f, 3, null))
            f.writeText("abd"); assertEquals("sha256", Updater.damage(f, 3, sha))
        } finally { f.delete() }
        val u = java.io.File("src/main/java/dev/hiarni/gimbo/home/Updater.kt").readText()
        assertTrue(u.contains("damage(file, info.size, info.sha256)?.let { error(it) }"))
    }

    /** Dock umgebaut: alte und neue Reihen nicht vertauscht, ohne Rasteränderung bleibt alles. */
    @Test fun rasterAenderungBautUm() {
        val old = Settings(dockSlots = 5, dockRows = 1, dockPages = 2)
        val item = Item(1, Kind.APP, container = DOCK, x = 5, pkg = "a", cls = "b")
        assertEquals(8, Store.relayout(listOf(item), old, old.copy(dockSlots = 4, dockRows = 2)).single().x)
        assertEquals(listOf(item), Store.relayout(listOf(item), old, old.copy(labels = !old.labels)))
    }

    /** Sicherung hin und zurück mit dem echten Schreiber: Einträge, Einstellungen, Gerätekennung, kein fremder Ordner. */
    @Test fun sicherungMitEchtemSchreiber() {
        val s = Settings(cols = 6, homePage = 0, backupFolder = "content://ordner")
        val items = listOf(Item(1, Kind.APP, page = 0, x = 2, y = 3, pkg = "com.a", cls = "com.a.Main"), Item(2, Kind.APP, container = DOCK, x = 1, pkg = "com.b", cls = "com.b.Main"))
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val text = Store.backupJson(s, items, id = id).toString(2)
        val back = Store.parseBackup(text)!!
        assertEquals(6, back.first.cols); assertEquals("", back.first.backupFolder); assertEquals(items, back.second)
        assertEquals(id, deviceIn(text))
    }

    /** Gehaltene Verknüpfungen: gleich gelesen wie geschrieben, gelöschte Stände fallen heraus; Dateiname gilt nur im eigenen Ordner. */
    @Test fun gehalteneVerknuepfungenUndOrdnername() {
        val pins = mapOf(("com.c" to 10L) to setOf("web", "chat"), ("com.d" to 0L) to setOf("x"))
        val o = org.json.JSONObject().put("a.json", Store.pinsJson(pins)).put("weg.json", Store.pinsJson(mapOf(("com.e" to 0L) to setOf("y"))))
        assertEquals(pins, Store.pinsIn(org.json.JSONObject(o.toString()).also { assertEquals(2, it.length()) }) { it == "a.json" })
        assertTrue(Store.pinsIn(o) { false }.isEmpty()); assertEquals(0, o.length())
        assertEquals("x.json", Store.ownFile("A", "x.json", "A")); assertNull(Store.ownFile("B", "x.json", "A")); assertNull(Store.ownFile("A", null, "A"))
    }


    /** Vertrauliches Profil: richtig erkannt, ohne Auskunft über ein pausiertes Profil lieber nichts; gesperrt findet es nur sein Name. */
    @Test fun vertraulichesProfilErkanntUndVerborgen() {
        assertEquals(ProfileKind.PRIVATE, profileKind("android.os.usertype.profile.PRIVATE", true))
        assertEquals(ProfileKind.PRIVATE, profileKind("android.os.usertype.profile.PRIVATE", false))
        assertEquals(ProfileKind.NORMAL, profileKind("android.os.usertype.profile.MANAGED", true))
        assertEquals(ProfileKind.UNKNOWN, profileKind(null, true)); assertEquals(ProfileKind.NORMAL, profileKind(null, false))
        // Ohne Suche: offen immer, gesperrt nur, wenn Android den Zugang nicht verbergen soll
        assertTrue(showsSpace(true, true, "", 0)); assertTrue(showsSpace(false, false, " ", 0)); assertFalse(showsSpace(false, true, "", 0))
        // Suche: gesperrt verraten auch Treffer nichts, nur der ausgeschriebene Name öffnet den Zugang
        assertTrue(showsSpace(true, false, "bank", 1)); assertFalse(showsSpace(true, false, "bank", 0)); assertFalse(showsSpace(false, false, "bank", 1))
        for (q in listOf("Private Space", " vertrauliches profil ", "Privater Bereich")) assertTrue(q, showsSpace(false, true, q, 0))
        for (q in listOf("priv", "privat", "vertraulich", "space")) assertFalse(q, showsSpace(false, false, q, 0))
    }

    /** Apps des vertraulichen Profils kommen in keine andere Liste, keine Zählung und nicht auf den Startbildschirm. */
    @Test fun vertraulichesProfilBleibtGetrennt() {
        val dir = java.io.File("src/main/java/dev/hiarni/gimbo/home")
        fun text(f: String) = java.io.File(dir, f).readText().replace("\r\n", "\n")
        // Alle Profile fragt nur Space.kt ab, alle anderen bekommen sie ohne das vertrauliche
        val direct = dir.listFiles()!!.filter { it.name != "Space.kt" && Regex("""\bla\.profiles\b|userProfiles""").containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), direct.map { it.name })
        val apps = text("Apps.kt")
        assertTrue(apps.contains("readProfiles(Spaces.others(), myUser) {") && apps.contains("Spaces.others().flatMap { u ->"))
        assertTrue(apps.contains("if (!Spaces.isPrivate(serial)) Usage.record("))
        assertTrue(apps.contains("Intent.ACTION_PROFILE_UNAVAILABLE && (user == null || user == Spaces.now.value?.user)) Spaces.closed()"))
        assertTrue(text("Widgets.kt").contains("fun providers(): List<AppWidgetProviderInfo> = Spaces.others()"))
        assertTrue(text("Drawer.kt").contains("canDrag = { !Store.settings.value.lockLayout && !Spaces.isPrivate(app.serial) }"))
        assertTrue(text("PinActivity.kt").contains("runCatching { fromSpace(shortcut, provider) }.getOrDefault(true) ||"))
        // Das Menü bietet nur App-Info und Deinstallieren, keine Verknüpfungen zum Herausziehen
        val menu = text("Overlays.kt")
        assertTrue(menu.contains("target?.takeIf { !secret }?.let"))
        val own = menu.substringAfter("            secret -> {").substringBefore("            item == null && app == null -> {")
        assertEquals(2, Regex("""add\(Entry""").findAll(own).count())
    }

    /** Vor dem Installieren wird eine laufende Prüfung ganz abgewartet; danach bleibt das Antippen nicht ohne Wirkung. */
    @Test fun installierenWartetAufLaufendePruefung() {
        var left = 3
        assertTrue(Updater.awaitEnd(5_000, step = 1) { left-- > 0 }); assertEquals(-1, left)
        assertFalse(Updater.awaitEnd(5, step = 1) { true })
        val u = java.io.File("src/main/java/dev/hiarni/gimbo/home/Updater.kt").readText().replace("\r\n", "\n")
        assertTrue(u.contains("check(ctx)\n            awaitEnd(90_000) { checking.get() }\n            installNow(ctx)"))
    }

    /** Schalter ohne Wirkung stehen nicht da; ein belegter Name einer gesperrten Gruppe verrät sie auch beim Umbenennen nicht. */
    @Test fun wirkungsloseSchalterUndGruppenname() {
        val dir = "src/main/java/dev/hiarni/gimbo/home"
        val ui = java.io.File("$dir/SettingsActivity.kt").readText().replace("\r\n", "\n")
        for (x in listOf("Choice(t(\"Form\", \"Shape\"), s.folderShape", "Choice(t(\"Fläche\", \"Background\"), s.folderBg", "Toggle(t(\"Rand\", \"Border\")"))
            assertTrue(x, ui.contains("if (s.folderStyle != \"stack\") $x"))
        assertTrue(ui.contains("if (s.badgeStyle != \"outline\") Toggle(t(\"Rand\", \"Ring\")"))
        val ed = java.io.File("$dir/Editing.kt").readText().replace("\r\n", "\n")
        assertTrue(ed.contains("if (taken && groupNameTaken(ctx, s, wish)) return"))
        assertTrue(ed.contains("val newName = if (taken) group else wish"))
    }


    /** Vertrauliches Profil: Zugang ohne Auskunft verborgen, nach dem Entsperren über den Namen alle Apps, sonst nur Treffer. */
    @Test fun vertraulichesProfilZugangUndTreffer() {
        assertTrue(entryHidden(null)); assertTrue(entryHidden(true)); assertFalse(entryHidden(false))
        val f = { l: List<String>, q: String -> l.filter { q in it } }
        assertEquals(listOf("bank", "fotos"), spaceHits(listOf("bank", "fotos"), "Private Space", f))
        assertEquals(listOf("bank"), spaceHits(listOf("bank", "fotos"), "ban", f)); assertEquals(2, spaceHits(listOf("bank", "fotos"), "", f).size)
        assertTrue(Icons.ofUser(Icons.appKey("a", "b", 10, 96), 10)); assertTrue(Icons.ofUser(Icons.shortcutKey("a", "x", 10, 96), 10))
        assertFalse(Icons.ofUser(Icons.appKey("a", "b", 0, 96), 10)); assertFalse(Icons.ofUser(Icons.appKey("a", "b", 110, 96), 10))
    }

    /** Sicherung eines anderen Geräts: trägt dort das Arbeitsprofil die Nummer des hiesigen vertraulichen, kommen dessen Einträge nicht auf den Startbildschirm. */
    @Test fun vertraulichesProfilNichtAusFremderSicherung() {
        val items = listOf(Item(1, Kind.APP, pkg = "a", cls = "b", user = 10), Item(2, Kind.SHORTCUT, x = 1, pkg = "a", user = 10, shortcut = "s"),
            Item(3, Kind.WIDGET, y = 2, w = 2, h = 2, pkg = "a", cls = "w", user = 10), Item(4, Kind.APP, x = 2, pkg = "a", cls = "b"), Item(5, Kind.APP, x = 3, pkg = "a", cls = "b", user = 11))
        val was = Spaces.serial
        try {
            Spaces.serial = -1; assertEquals(items, Spaces.outside(items))
            Spaces.serial = 10; assertEquals(listOf(4L, 5L), Spaces.outside(items).map { it.id })
        } finally { Spaces.serial = was }
        val store = java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText()
        assertTrue(store.contains("Layout.fit(Spaces.outside(data.second)"))
    }

    /** Prüfung 1.11.1: geschützte Namen im Vorschaubild, geschütztes Icon-Paket, Pin-Anfrage nur einmal gelesen. */
    @Test fun geschuetztePaketeUndPin() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n") }
        val set = src("SettingsActivity.kt")
        assertTrue(set.substringAfter("internal fun SettingsUi(").substringBefore("BackHandler").contains("\n    SecureWhileHiddenShown()\n"))
        // Jede Liste der Icon-Pakete läuft durch den Filter; „fehlt“ zählt weiter alle installierten
        assertTrue(set.contains("val packs = found?.let(::shownPacks)")); assertTrue(set.contains("val gone = found?.let {"))
        assertEquals(src("Editing.kt").split("IconPacks.installed(").size, src("Editing.kt").split("shownPacks(").size)
        val pin = src("PinActivity.kt")
        assertEquals(1, pin.split("getAppWidgetProviderInfo(").size - 1); assertEquals(1, pin.split("?.shortcutInfo").size - 1)
        assertTrue(pin.contains("info.provider.flattenToString() != savedInstanceState?.getString(KEY_PROVIDER)"))
    }

    /** Gesperrtes Layout: im Menü bleibt nur, was ausdrücklich erlaubt ist; jeder andere Weg zum Bearbeiten ist zu. */
    @Test fun gesperrtesLayoutOhneBearbeiten() {
        fun text(f: String) = java.io.File("src/main/java/dev/hiarni/gimbo/home/$f").readText().replace("\r\n", "\n")
        val menu = text("Overlays.kt").substringAfter("val entries = buildList {").substringBefore("// Nichts anzubieten")
        assertTrue(menu.trimEnd().endsWith("}.filter { it.always || !s.lockLayout }"))
        val allowed = menu.lines().filter { "always = true" in it }.map { Regex("""t\("([^"]+)"""").find(it)!!.groupValues[1] }.toSet()
        assertEquals(setOf("App-Info", "Deinstallieren", "Seiten", "Layout entsperren", "Einstellungen"), allowed)
        assertTrue(text("Overlays.kt").contains("m.group == null && !s.lockLayout) {"))
        assertTrue(text("Overlays.kt").contains("if (s.lockLayout) Modifier else Modifier.combinedClickable(onLongClick = {}) { state.edit = Edit(item = folder) }"))
        assertTrue(text("Drawer.kt").contains("!Store.settings.value.lockLayout) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.pickGroup = name }"))
        assertTrue(text("Editing.kt").contains("if (locked) Box(Modifier.fillMaxWidth().height(48.dp)"))
        assertTrue(text("Editing.kt").contains("else Row(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }"))
        assertTrue(text("PinActivity.kt").contains("|| blocked || locked) {"))
        assertTrue(text("PinActivity.kt").substringAfter("private fun accept(").substringBefore("req.accept()").contains("if (s.lockLayout) { lockedNotice(this); return true }"))
        // Mitten in einem Vorgang gesperrt: offene Rückfrage zu, fertig eingerichtetes Widget nicht mehr ablegen
        assertTrue(text("Editing.kt").contains("LaunchedEffect(locked) { if (locked) confirm = null }"))
        assertTrue(text("Overlays.kt").contains("if (Store.settings.value.lockLayout) return@itemGestures lockedNotice(ctx)\n                            close()"))
        assertTrue(text("PinActivity.kt").contains("if (s.lockLayout) { runCatching { Widgets.host.deleteAppWidgetId(id) }; lockedNotice(this); return finish() }"))
        val act = text("HomeActivity.kt")
        assertTrue(act.contains("if ((p.replace < 0 || p.stale) && Store.settings.value.lockLayout) { runCatching { Widgets.host.deleteAppWidgetId(p.id) }; return lockedNotice(this) }"))
        assertTrue(act.contains("LaunchedEffect(s.lockLayout) { if (s.lockLayout) state.closeEdits() }"))
        assertTrue(act.substringAfter("private fun openOrder(").substringBefore("state.drawerEdit = true").contains("if (Store.settings.value.lockLayout) { lockedNotice(this); return true }"))
    }

    /** 1.14.0: gesperrt ließen sich Seiten, Raster und Dock-Plätze über die Einstellungen weiter ändern, leere Seiten sogar löschen. */
    @Test fun gesperrtAuchInDenEinstellungen() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText()
        for (f in listOf("pages", "homePage", "keepEmptyPages", "cols", "rows", "subgrid", "dock", "dockSlots", "dockRows", "dockPages")) {
            assertTrue(f, Regex("""setLayout\(ctx\) \{ it\.copy\($f = """).containsMatchIn(src) || f == "homePage" && "setLayout(ctx) { it.copy(homePage = " in src)
            assertTrue(f, !Regex("""[ (]set \{ it\.copy\($f = """).containsMatchIn(src))
        }
    }

    /** Gesperrt verschwindet keine leer gewordene Seite (letzte App darauf deinstalliert). */
    @Test fun gesperrtBleibenLeereSeiten() {
        val a = Item(1, Kind.APP, DESKTOP, 0, 0, 0, 1, 1, pkg = "a", cls = "a.A")
        val b = Item(2, Kind.APP, DESKTOP, 1, 0, 0, 1, 1, pkg = "b", cls = "b.B")
        val c = Item(3, Kind.APP, DESKTOP, 2, 0, 0, 1, 1, pkg = "c", cls = "c.C")
        try {
            Store.items.value = listOf(a, b, c)
            Store.settings.value = Settings(pages = 3, keepEmptyPages = false, lockLayout = true)
            assertEquals(listOf(0, 2), tidyPages(listOf(a, c)).map { it.page })
            assertEquals(3, Store.settings.value.pages)
        } finally { Store.items.value = emptyList(); Store.settings.value = Settings() }
    }

    /** Beim Sperren gehen offene Bearbeitungen zu, das Übrige bleibt. */
    @Test fun sperrenSchliesstBearbeitungen() {
        val st = HomeState()
        st.resize = 3; st.widgets = true; st.drawerEdit = true; st.pickGroup = "a"; st.overview = true; st.folder = 5
        st.closeEdits()
        assertTrue(st.resize == null && !st.widgets && !st.drawerEdit && st.pickGroup == null)
        assertTrue(st.overview && st.folder == 5L)
        st.closeOverlays()
        assertTrue(!st.overview && st.folder == null)
    }
}
