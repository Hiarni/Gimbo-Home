package dev.hiarni.gimbo.home

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Gespeicherter Stand, Sicherungen fremder Geräte und Umzug: Prüfung von 1.11.1. */
class SicherungTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun app(id: Long, pkg: String, user: Long, x: Int = 0, y: Int = 0) = Item(id, Kind.APP, DESKTOP, 0, x, y, pkg = pkg, cls = "$pkg.M", user = user)
    private fun src(n: String) = File("src/main/java/dev/hiarni/gimbo/home/$n").readText().replace("\r\n", "\n")

    @Test fun profilnummernZuordnen() {
        // Neues Handy: Arbeitsprofil 10 heißt hier 11
        assertEquals(mapOf(10L to 11L), userMap(mapOf(0L to 9, 10L to 3), 0, listOf(0, 11)))
        // Zweiter Android-Benutzer: 0 ist hier 10
        assertEquals(mapOf(0L to 10L), userMap(mapOf(0L to 9), 10, listOf(10)))
        // Sicherung aus dem zweiten Benutzer, zurück zum ersten
        assertEquals(mapOf(12L to 0L), userMap(mapOf(12L to 9), 0, listOf(0)))
        // Hauptbenutzer mit Arbeitsprofil 10, geladen im zweiten Benutzer, der selbst 10 heißt
        assertEquals(mapOf(0L to 10L), userMap(mapOf(0L to 9, 10L to 3), 10, listOf(10)))
        // Alles bekannt, oder nicht eindeutig: nichts anfassen
        assertEquals(emptyMap<Long, Long>(), userMap(mapOf(0L to 9, 11L to 3), 0, listOf(0, 11)))
        assertEquals(emptyMap<Long, Long>(), userMap(mapOf(0L to 9, 10L to 3, 12L to 1), 0, listOf(0, 11)))
        assertEquals(emptyMap<Long, Long>(), userMap(mapOf(0L to 9, 10L to 3), 0, listOf(0)))
        assertEquals(emptyMap<Long, Long>(), userMap(emptyMap(), 0, listOf(0, 11)))
    }

    @Test fun sicherungVomAnderenHandy() {
        val s = Settings(names = mapOf("a.b/a.b.M#10" to "Büro", "group:Team#10" to "X", "group:Top #3" to "Y"), hidden = setOf("a.b/a.b.M#10", "c.d/c.d.M#0"), drawerOrder = listOf("a.b/a.b.M#10"),
            groups = listOf("Team#10" to setOf("a.b/a.b.M#10")), swipeUp = "app:a.b/a.b.M#10", swipeDown = Action.shortcut("a.b", "neu#10", 10), searchButtons = listOf(Action.FILTER))
        val items = listOf(app(1, "a.b", 10), app(2, "c.d", 0, 1).copy(swipe = "app:a.b/a.b.M#10"), Item(3, Kind.FOLDER, DESKTOP, 0, 2, 0))
        val (n, l) = adoptUsers(s to items, 0, listOf(0, 11))
        assertEquals(listOf(11L, 0L, 0L), l.map { it.user }); assertEquals("app:a.b/a.b.M#11", l[1].swipe)
        assertEquals(setOf("a.b/a.b.M#11", "c.d/c.d.M#0"), n.hidden); assertEquals(listOf("a.b/a.b.M#11"), n.drawerOrder)
        assertEquals(mapOf("a.b/a.b.M#11" to "Büro", "group:Team#10" to "X", "group:Top #3" to "Y"), n.names); assertEquals("Team#10" to setOf("a.b/a.b.M#11"), n.groups.single())
        assertEquals("app:a.b/a.b.M#11", n.swipeUp); assertEquals(Triple("a.b", "neu#10", 11L), Action.parseShortcut(n.swipeDown)); assertEquals(listOf(Action.FILTER), n.searchButtons)
        // Zweiter Benutzer 10, dieselbe App in der Sicherung privat (0) und beruflich (10): der eigene Name gewinnt, nichts doppelt
        val both = Settings(names = mapOf("a.b/a.b.M#0" to "privat", "a.b/a.b.M#10" to "Büro"), drawerOrder = listOf("a.b/a.b.M#0", "a.b/a.b.M#10"), searchButtons = listOf("app:a.b/a.b.M#0", "app:a.b/a.b.M#10"))
        adoptUsers(both to listOf(app(1, "a.b", 0)), 10, listOf(10)).first.let {
            assertEquals(mapOf("a.b/a.b.M#10" to "privat"), it.names); assertEquals(listOf("a.b/a.b.M#10"), it.drawerOrder); assertEquals(listOf("app:a.b/a.b.M#10"), it.searchButtons)
        }
        // Gleiches Gerät: unverändert
        val same = s to items
        assertTrue(adoptUsers(same, 0, listOf(0, 10)) === same)
    }

    @Test fun layoutImAltenMassstab() {
        val coarse = Settings(); val fine = coarse.copy(subgrid = true)
        val old = listOf(app(1, "a.b", 0, 2, 3), app(2, "c.d", 0, 4, 5))
        // Nur die Einstellungen kamen noch auf die Platte
        val got = Store.layoutFrom(Store.layoutJson(coarse, old), fine)
        assertEquals(listOf(4 to 6, 8 to 10), got.map { it.x to it.y }); assertEquals(listOf(2, 2), got.map { it.w })
        assertEquals(old, Store.layoutFrom(Store.layoutJson(coarse, old), coarse))
        // Ebenso das Dock: von 5 auf 7 Plätze, das letzte Symbol bleibt drin
        val dock = listOf(app(1, "a.b", 0).copy(container = DOCK), app(2, "c.d", 0, 4).copy(container = DOCK))
        val wide = coarse.copy(dockSlots = 7)
        assertEquals(Store.relayout(dock, coarse, wide).let { Layout.fit(it, wide.grid, wide.dockCapacity) }, Store.layoutFrom(Store.layoutJson(coarse, dock), wide))
        // Datei der Vorversion ohne Angabe: wie bisher
        assertEquals(old, Store.layoutFrom(JSONObject().put("items", Layout.toJson(old)), coarse))
    }

    @Test fun beschaedigteDateien() {
        val dir = tmp.root
        val s = Settings(cols = 6, hidden = setOf("a.b/a.b.M#0")); val list = listOf(app(1, "a.b", 0, 5, 1))
        val backup = File(dir, "auto-2026-01-01.json").apply { writeText(Store.backupJson(s, list, id = "x").toString()) }
        val broken = File(dir, "auto-2026-01-02.json").apply { writeText("{") }
        val empty = File(dir, "auto-2026-01-03.json").apply { writeText(Store.backupJson(Settings(), emptyList(), id = "x").toString()) }
        val backups = { listOf(empty, broken, backup) }
        // Erster Start: nichts da ist kein Schaden, auch wenn Sicherungen liegen
        Store.loadState(dir, backups).let { assertFalse(it.damaged); assertTrue(it.items.isEmpty()); assertEquals(Settings(), it.settings) }
        val set = File(dir, "settings.json"); val lay = File(dir, "layout.json")
        // Layout abgeschnitten: Einträge aus der neuesten lesbaren Sicherung, Einstellungen bleiben, die Datei bleibt erhalten
        set.writeText(s.copy(rows = 7).toJson().toString()); lay.writeText("{\"items\":[{\"id\":1")
        Store.loadState(dir, backups).let { assertTrue(it.damaged && it.recovered); assertEquals(list, it.items); assertEquals(7, it.settings.rows) }
        // Die Einstellungen rechnen inzwischen in halben Zellen, die Sicherung nicht
        File(dir, "fein").apply { mkdir(); File(this, "settings.json").writeText(s.copy(subgrid = true).toJson().toString()); File(this, "layout.json").writeText("{") }
            .let { d -> assertEquals(10 to 2, Store.loadState(d, backups).items.single().let { it.x to it.y }) }
        assertFalse(lay.exists()); assertEquals("{\"items\":[{\"id\":1", File(dir, "layout.json.defekt").readText())
        // Speichern klappte seither nicht (Speicher voll): auch der nächste Start nimmt die Sicherung, die beschädigte Datei bleibt
        Store.loadState(dir, backups).let { assertTrue(it.damaged && it.recovered); assertEquals(list, it.items) }
        assertTrue(File(dir, "layout.json.defekt").exists())
        // Einstellungen leer: ausgeblendete Apps kommen zurück, das heile Layout bleibt
        val other = listOf(app(4, "c.d", 0, 1, 1)); set.writeText(""); lay.writeText(Store.layoutJson(s, other).toString())
        Store.loadState(dir, backups).let { assertTrue(it.damaged); assertEquals(s.hidden, it.settings.hidden); assertTrue(it.settings.onboarded); assertEquals(other, it.items) }
        Store.loadState(dir, backups).let { assertEquals(s.hidden, it.settings.hidden); assertEquals(other, it.items) }
        // Wieder gespeichert: kein Schaden mehr, auch wenn die beschädigten Dateien noch daliegen
        set.writeText(s.toJson().toString())
        Store.loadState(dir, backups).let { assertFalse(it.damaged); assertEquals(other, it.items) }
        // Keine Sicherung da: Schaden gemeldet, nichts erfunden
        lay.writeText("kaputt")
        Store.loadState(dir) { emptyList() }.let { assertTrue(it.damaged); assertFalse(it.recovered); assertTrue(it.items.isEmpty()) }
    }

    /** App-Liste schon da, Profilnummer noch nicht abfragbar: die Sicherung entsteht trotzdem, nur ohne App-Liste. */
    @Test fun sicherungOhneProfilnummer() {
        val before = Apps.list.value
        try {
            Apps.list.value = listOf(AppInfo("a.b", "a.b.M", android.os.Process.myUserHandle(), 0, "App", false))
            val o = Store.backupJson(Settings(cols = 6), listOf(app(1, "a.b", 0, 5, 1)), id = "x")
            assertEquals(1, o.getJSONArray("items").length()); assertFalse(o.has("apps"))
        } finally { Apps.list.value = before }
    }

    @Test fun umzugImZweitenBenutzer() {
        fun row(id: Long, x: Int, profile: Long?) = LauncherImport.Row(id, "App", "#Intent;component=com.a$id/.M;end", -101, x.toLong(), x, 0, 1, 1, 0, null, profile, 0)
        val rows = listOf(row(1, 0, 0), row(2, 1, 0))
        val r = LauncherImport.convert(rows, 10) { _, cls, user -> cls.takeIf { user == 10L } }
        assertNotNull(r); assertEquals(listOf(10L, 10L), r!!.items.map { it.user })
        // Auch wenn das Arbeitsprofil dort zufällig die hiesige Nummer trug
        assertEquals(3, LauncherImport.convert(rows + row(3, 2, 10), 10) { _, cls, user -> cls.takeIf { user == 10L } }!!.items.size)
        // Neues Handy: Arbeitsprofil 10 heißt hier 11
        val work = LauncherImport.convert(listOf(row(1, 0, 0), row(2, 1, 0), row(3, 2, 10)), 0, others = listOf(0, 11)) { _, cls, user -> cls.takeIf { user == 0L || user == 11L } }!!
        assertEquals(listOf(0L, 0L, 11L), work.items.map { it.user }); assertEquals(0, work.skipped)
        // Nur Dock-Symbole sagen nichts über das Raster
        assertEquals(listOf(3, 3), listOf(r.cols, r.rows)); assertEquals(listOf(5, 6), r.keeping(Settings()).let { listOf(it.cols, it.rows) })
        assertEquals(listOf(4, 6), r.copy(cols = 4).keeping(Settings()).let { listOf(it.cols, it.rows) })
        // Nennt der Export sein Raster, gilt es auch mit drei Spalten
        fun export(grid: String) = LauncherImport.fromHomeJson("""{"kind":"home","version":1,$grid"items":[{"placement":{"kind":"grid","page":0,"column":0,"row":0},"content":{"kind":"app","app":{"component":"com.a/.M"}}}]}""", 0) { _, c, _ -> c }!!
            .keeping(Settings()).let { listOf(it.cols, it.rows) }
        assertEquals(listOf(3, 5), export("\"columns\":3,\"rows\":5,")); assertEquals(listOf(5, 6), export("")); assertEquals(listOf(3, 6), export("\"columns\":3,"))
        assertEquals(2, src("Import.kt").split("?.keeping(Store.settings.value)").size - 1)
    }

    @Test fun langeVerknuepfungAlsGeste() {
        val id = "x".repeat(Layout.MAX_SHORTCUT_ID); val pkg = "com." + "p".repeat(96)
        assertEquals(Triple(pkg, id, 0L), Action.parseShortcut(Action.shortcut(pkg, id, 0)))
    }

    /** Nur im Zusammenspiel mit Android sichtbar, daher am Quelltext. */
    @Test fun stellenOhneAndroid() {
        val set = src("SettingsActivity.kt")
        assertTrue(set.substringAfter("ActivityResultContracts.CreateDocument(\"application/json\")").substringBefore("Store.backupBytes").contains("RestoreScope.launch {"))
        assertTrue(set.contains("Store.restore(adoptUsers(data, ")); assertTrue(set.contains("val work = remember(Apps.list.value) {"))
        assertTrue(src("FolderBackup.kt").contains("?: error(\"query\")).use { c ->"))
        val views = src("Views.kt")
        assertTrue(views.contains("onTap = { setup() }, onLongPress = { press() }")); assertTrue(views.contains("val setup by androidx.compose.runtime.rememberUpdatedState(onSetup)"))
        assertTrue(src("Overlays.kt").contains("onDispose { if (!state.widgets) state.stackOn = null }"))
        assertTrue(src("Home.kt").contains("else Store.items.value.firstOrNull { it.id == d.item.id } ?: return"))
        val home = src("HomeActivity.kt")
        assertTrue(src("Store.kt").contains("persistedUriPermissions.any { it.isWritePermission && it.uri.toString() == folder }"))
        assertTrue(src("Store.kt").substringAfter("fun init(ctx: Context)").substringBefore("\n    }\n").let { it.indexOf("putString(\"folderKeepFor\", hurt)") in 0 until it.indexOf("settings.value = s\n") })
        assertTrue(home.contains("if (old.widget >= 0 && old.widget != p.id) Widgets.delete(old.widget)")); assertTrue(home.contains("if (pending != null) return@launch"))
    }
}
