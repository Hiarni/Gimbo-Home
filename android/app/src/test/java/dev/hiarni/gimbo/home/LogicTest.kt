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
        assertEquals(listOf(-1, -1), i2.map { it.widget })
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
}
