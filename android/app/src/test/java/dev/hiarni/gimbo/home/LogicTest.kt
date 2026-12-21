package dev.hiarni.gimbo.home

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LogicTest {
    @Test fun einstellungenVonAußen() {
        val s = Settings.fromJson(JSONObject("""{"cols":99,"rows":4,"shape":"stern","badges":"count","swipeUp":"rm -rf","doubleTap":"app:a.b/a.b.M#0","hidden":["x",""],"names":{"k":"  "}}"""))
        assertEquals(Settings().cols, s.cols)
        assertEquals(4, s.rows)
        assertEquals("system", s.shape)
        assertEquals("count", s.badges)
        assertEquals(Action.DRAWER, s.swipeUp)
        assertEquals("app:a.b/a.b.M#0", s.doubleTap)
        assertEquals(setOf("x"), s.hidden)
        assertTrue(s.names.isEmpty())
        assertEquals(Settings(), Settings.fromJson(null))
        val full = Settings(cols = 6, hidden = setOf("a"), names = mapOf("a" to "B"), theme = "dark")
        assertEquals(full, Settings.fromJson(full.toJson()))
    }

    @Test fun sicherungHinUndZurück() {
        val s = Settings(cols = 4, rows = 5, backupFolder = "content://x", onboarded = true)
        val items = listOf(Item(1, Kind.APP, pkg = "a.b", cls = "a.b.M"), Item(2, Kind.WIDGET, DESKTOP, 0, 1, 0, 2, 2, pkg = "w.x", cls = "w.x.P", widget = 9))
        val json = JSONObject().put("app", "Gimbo Home").put("format", 1).put("settings", s.toJson().apply { remove("backupFolder"); remove("onboarded") }).put("items", Layout.toJson(items))
        val (s2, i2) = Store.parseBackup(json.toString())!!
        assertEquals(s.copy(backupFolder = "", onboarded = false), s2)
        // Widget-ID bleibt: gehört sie hier noch zum selben Anbieter, bleibt das eingerichtete Widget erhalten
        assertEquals(listOf(-1, 9), i2.map { it.widget })
        assertNull(Store.parseBackup("{\"app\":\"Gimbo Air\",\"format\":1,\"items\":[]}"))
        assertNull(Store.parseBackup("{\"app\":\"Gimbo Home\",\"format\":99,\"items\":[]}"))
        assertNull(Store.parseBackup("kein json"))
    }

    @Test fun suche() {
        assertEquals(0, Search.rank("Kamera", "kam"))
        assertEquals(1, Search.rank("Google Maps", "ma"))
        assertEquals(2, Search.rank("Google Maps", "gm"))
        assertEquals(2, Search.rank("Telegram", "gram"))
        assertEquals(0, Search.rank("Ärzte", "arz"))
        assertEquals(-1, Search.rank("Uhr", "x"))
        assertEquals(listOf("Maps", "Google Maps", "Gmail"), Search.filter(listOf("Gmail", "Google Maps", "Maps", "Uhr"), "ma") { it })
        assertEquals('A', Search.letter("Ärzte"))
        assertEquals('#', Search.letter("1Password"))
    }

    @Test fun markenZählen() {
        val e = { key: String, n: Int -> Badges.Entry(key, badge = true, ongoing = false, summary = false, number = n) }
        val out = Badges.count(listOf(
            e("mail#0", 0), e("mail#0", 3),
            Badges.Entry("mail#0", badge = true, ongoing = false, summary = true, number = 0),   // Zusammenfassung zählt nicht
            Badges.Entry("musik#0", badge = true, ongoing = true, summary = false, number = 0),  // laufend zählt nicht
            Badges.Entry("stumm#0", badge = false, ongoing = false, summary = false, number = 5), // Kanal ohne Marke
            e("mail#10", 500),
        ))
        assertEquals(mapOf("mail#0" to 4, "mail#10" to 99), out)
    }

    @Test fun iconPaketKomponenten() {
        assertEquals("a.b/a.b.Main", IconPacks.component("ComponentInfo{a.b/.Main}"))
        assertEquals("a.b/c.D", IconPacks.component(" ComponentInfo{a.b/c.D} "))
        assertNull(IconPacks.component("ComponentInfo{a.b}"))
        assertNull(IconPacks.component("ComponentInfo{/x}"))
        assertNull(IconPacks.component(null))
    }

    @Test fun echterChangelog() {
        val de = Changelog.parse(File("../../CHANGELOG.md").readText())
        val en = Changelog.parse(File("../../CHANGELOG.en.md").readText())
        assertEquals(BuildConfig.VERSION_NAME, de.first().version)
        assertEquals(de.map { it.version to it.points.size + it.fixes.size }, en.map { it.version to it.points.size + it.fixes.size })
        assertFalse(de.first().points.isEmpty())
    }

    @Test fun neueEinstellungenUndAltbestand() {
        // Alte Felder werden übernommen: keine Seitenpunkte → Anzeige „none“, kein Dock-Hintergrund → Stil „none“
        val old = Settings.fromJson(JSONObject("""{"pageDots":false,"dockBg":false}"""))
        assertEquals("none", old.indicator)
        assertEquals("none", old.dockStyle)
        // Unbekannte Werte fallen auf den Standard zurück, Bereiche werden begrenzt
        val bad = Settings.fromJson(JSONObject("""{"transition":"wirbel","dockRows":9,"badgeSize":5000,"pages":-3,"homePage":77,"twoDown":"x","groups":[{"name":"  ","apps":["a"]},{"name":"Spiele","apps":["g#0",""]}],"icons":{"k":"file:../../etc","j":"file:0123456789abcdef.png"}}"""))
        assertEquals("slide", bad.transition)
        assertEquals(Settings().dockRows, bad.dockRows)
        assertEquals(Settings().badgeSize, bad.badgeSize)
        assertEquals(Action.DRAWER, bad.twoDown)
        assertEquals(listOf("Spiele" to setOf("g#0")), bad.groups)
        assertEquals(mapOf("j" to "file:0123456789abcdef.png"), bad.icons)
        val full = Settings(dockStyle = "float", dockRows = 2, drawerStyle = "list", drawerSort = "used", badgeColor = "red", badgePos = "bottomStart",
            transition = "cube", pages = 3, homePage = 1, groups = listOf("Arbeit" to setOf("a#0", "b#0")), icons = mapOf("a#0" to "pack:p.q:ic_a"), dim = 30)
        assertEquals(full, Settings.fromJson(full.toJson()))
    }

    @Test fun bilderInDerSicherung() {
        // Kleinstes gültiges PNG-Kopfstück (8 Byte Kennung + IHDR 16×16)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 16, 0, 0, 0, 16, 8, 6, 0, 0, 0, 0, 0, 0, 0)
        assertTrue(Store.isPng(png))
        val huge = png.copyOf().also { it[16] = 0x7F } // Breite weit über 1024
        assertFalse(Store.isPng(huge))
        assertFalse(Store.isPng("kein Bild".toByteArray()))
        val b64 = { b: ByteArray -> java.util.Base64.getEncoder().encodeToString(b) }
        val text = JSONObject().put("images", JSONObject()
            .put("0123456789abcdef.png", b64(png))       // gültig
            .put("../../evil.png", b64(png))             // Pfad: verboten
            .put("fedcba9876543210.png", b64(huge))      // zu groß
            .put("aaaaaaaaaaaaaaaa.png", "%%kein-base64%%")
        ).toString()
        val got = Store.imagesFrom(text)
        assertEquals(setOf("0123456789abcdef.png"), got.keys)
        assertTrue(Store.imagesFrom("{}").isEmpty())
        assertTrue(Store.imagesFrom("Müll").isEmpty())
    }

    @Test fun widgetRandUndFreieGröße() {
        val w = Item(1, Kind.WIDGET, pkg = "a.b", cls = "a.b.W", w = 2, h = 2, pad = 12)
        val back = Layout.fromJson(Layout.toJson(listOf(w, w.copy(id = 2, pad = null), Item(3, Kind.APP, pkg = "a.b", cls = "a.b.M", pad = 5))))
        assertEquals(12, back[0].pad)
        assertNull(back[1].pad)
        assertNull(back[2].pad) // nur Widgets haben einen Rand
        val bad = Layout.fromJson(org.json.JSONArray("""[{"id":1,"kind":"WIDGET","pkg":"a.b","cls":"a.b.W","pad":999}]"""))
        assertEquals(32, bad[0].pad)
        val s = Settings(widgetPad = 10, widgetFree = true, marginX = 16, marginY = 24)
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertEquals(Settings().widgetPad, Settings.fromJson(JSONObject("""{"widgetPad":-4}""")).widgetPad)
    }

    @Test fun ordnerUndSymbolwahl() {
        val f = Settings(folderStyle = "grid9", folderShape = "circle", folderBg = "none", folderScale = 90, folderOpen = "sheet",
            folderPanel = "glass", folderAlpha = 60, folderCols = 5, folderTitle = false)
        assertEquals(f, Settings.fromJson(f.toJson()))
        val bad = Settings.fromJson(JSONObject("""{"folderStyle":"spirale","folderCols":9,"folderScale":500,"folderOpen":"x","folderAlpha":1}"""))
        assertEquals(Settings().folderStyle, bad.folderStyle)
        assertEquals(0, bad.folderCols)
        assertEquals(Settings().folderScale, bad.folderScale)
        assertEquals("popup", bad.folderOpen)
        assertEquals(Settings().folderAlpha, bad.folderAlpha)
        // Eingebaute Symbole und Symbole anderer Apps: nur sauberes Format
        assertTrue(CustomIcon.valid("glyph:phone:4A68C9:tonal"))
        assertFalse(CustomIcon.valid("glyph:phone:4A68C9:neon"))
        assertFalse(CustomIcon.valid("glyph:../x:4A68C9:fill"))
        assertTrue(CustomIcon.valid("app:com.example/com.example.Main"))
        assertFalse(CustomIcon.valid("app:com.example"))
        assertFalse(CustomIcon.valid("app:com example/x"))
        // Jeder Name ist eindeutig, gültig und findet sein Bild
        val names = Glyphs.ALL.map { it.first }
        assertEquals(names.size, names.toSet().size)
        for (n in names) {
            val spec = Glyphs.spec(n, "4A68C9", "fill")
            assertTrue(n, CustomIcon.valid(spec))
            assertTrue(n, Glyphs.parse(spec) != null)
        }
        assertNull(Glyphs.parse("glyph:gibtsnicht:4A68C9:fill"))
    }
}
