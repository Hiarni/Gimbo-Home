package dev.hiarni.gimbo.home

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SucheTest {
    private val de = Locale.GERMANY
    private val en = Locale.US
    private fun r(q: String, l: Locale = en) = Calc.eval(q, l)?.second

    @Test fun rechnen() {
        assertEquals("84", r("12*7"))
        assertEquals("14", r("2+3*4"))
        assertEquals("20", r("(2+3)*4"))
        assertEquals("-4", r("-2^2"))
        assertEquals("512", r("2^3^2"))
        assertEquals("0.5", r("1/2"))
        assertEquals("0,5", r("1/2", de))
        assertEquals("4", r("1,5+2,5", de))
        assertEquals("45.6", r("240*19%"))
        assertEquals("285.6", r("240+19%"))
        assertEquals("194.4", r("240 - 19 %"))
        assertEquals("2", r("1+1"))
        assertEquals("21", r("3 × 7"))
        assertEquals("12,345.5", r("12345+0.5"))
    }

    @Test fun keineRechnung() {
        assertNull(r("2024"))
        assertNull(r("-5"))
        assertNull(r("whatsapp"))
        assertNull(r("1/0"))
        assertNull(r("12:30"))
        assertNull(r("2+"))
        assertNull(r("(1+2"))
        assertNull(r("1+" + "1+".repeat(60) + "1"))
    }

    @Test fun prozentVon() {
        assertEquals("45.6", r("19 % von 240"))
        assertEquals("45,6", r("19% of 240", de))
    }

    @Test fun einheiten() {
        assertEquals("3.106856 mi", r("5 km in mi"))
        assertEquals("212 °F", r("100 c in f"))
        assertEquals("0 °C", r("273,15 kelvin to celsius"))
        // Tausendertrenner der Sprache, auch in der eigenen Ausgabe („12,345.5“)
        assertEquals("1500", r("1,000 + 500"))
        assertEquals("1001", r("1.000 + 1", de))
        assertEquals("1,5", r("1,000 + 0,5", de))
        assertEquals("24,691", r("12,345.5*2"))
        assertEquals("24.691", r("12.345,5*2", de))
        assertEquals("1 km", r("1,000 m in km"))
        assertEquals("2.5", r("2,5 + 0"))
        assertEquals("1.5 h", r("90 min in h"))
        assertEquals("2.204623 lb", r("1 kg in pfund"))
        assertEquals("100 km/h", r("27,7777777778 m/s in km/h"))
        assertEquals("29.57353 ml", r("1 fl oz in ml"))
        // verschiedene Größen lassen sich nicht umrechnen
        assertNull(r("5 km in kg"))
        assertNull(r("5 parsec in m"))
    }

    @Test fun einstellungenFinden() {
        assertEquals(AndroidSettingsWifi, SettingsSearch.find("wlan").first().action)
        assertEquals(AndroidSettingsWifi, SettingsSearch.find("wi-fi").first().action)
        assertTrue(SettingsSearch.find("akku").isNotEmpty())
        assertTrue(SettingsSearch.find("battery").isNotEmpty())
        // Stichwort statt Name
        assertTrue(SettingsSearch.find("helligkeit").any { it.en == "Display" })
        assertTrue(SettingsSearch.find("x").isEmpty())
        assertTrue(SettingsSearch.find("zzzz").isEmpty())
    }

    @Test fun neueEinstellungenHinUndZurück() {
        val s = Settings(drawerNew = false, drawerAutoGroups = true, searchContacts = true, searchCalc = false, searchSettings = false,
            protectHidden = true, launchAnim = false, dockIcons = IconStyle.ORIGINAL, folderIcons = IconStyle.PASTEL, monoColor = "mint")
        assertEquals(s, Settings.fromJson(s.toJson()))
        val bad = Settings.fromJson(JSONObject("""{"monoColor":"pink","dockIcons":"${"x".repeat(300)}"}"""))
        assertEquals("blue", bad.monoColor)
        assertEquals("", bad.dockIcons)
    }

    @Test fun stilJeBereich() {
        assertEquals(IconStyle.MONO, IconStyle.resolve("", IconStyle.MONO))
        assertEquals(IconStyle.MONO, IconStyle.resolve(null, IconStyle.MONO))
        assertEquals("", IconStyle.resolve(IconStyle.ORIGINAL, IconStyle.MONO))
        assertEquals("some.pack", IconStyle.resolve("some.pack", ""))
    }

    private val AndroidSettingsWifi = android.provider.Settings.ACTION_WIFI_SETTINGS

    @Test fun iconPaketLesen() {
        val xml = """
            <resources>
              <scale factor="0.8" />
              <iconback img1="back_a" img2="" img3="back_b" />
              <iconmask img1="mask" />
              <iconupon img1="upon" />
              <item component="ComponentInfo{a.b/.Main}" drawable="ab" />
              <item component="ComponentInfo{a.b/.Main}" drawable="doppelt" />
              <item component="ComponentInfo{kaputt}" drawable="x" />
              <item component="ComponentInfo{c.d/c.d.Start}" drawable="" />
              <calendar component="ComponentInfo{cal.app/.Cal}" prefix="cal_" />
            </resources>
        """.trimIndent()
        val f = IconPacks.parse(org.kxml2.io.KXmlParser().apply { setInput(java.io.StringReader(xml)) })
        // erster Eintrag gewinnt, unbrauchbare fallen weg
        assertEquals(mapOf("a.b/a.b.Main" to "ab"), f.map)
        assertEquals(mapOf("cal.app/cal.app.Cal" to "cal_"), f.calendars)
        assertEquals(listOf("back_a", "back_b"), f.backs)
        assertEquals("mask", f.mask)
        assertEquals("upon", f.upon)
        assertEquals(0.8f, f.scale, 0.001f)
        // Größe außerhalb des Bereichs wird nicht übernommen, Einträge sind gedeckelt
        val big = buildString {
            append("<r><scale factor=\"5\" />")
            for (i in 0 until 20100) append("<item component=\"ComponentInfo{p$i/.A}\" drawable=\"d\" />")
            append("</r>")
        }
        val g = IconPacks.parse(org.kxml2.io.KXmlParser().apply { setInput(java.io.StringReader(big)) })
        assertEquals(1f, g.scale, 0.001f)
        assertEquals(20000, g.map.size)
    }

    @Test fun meldungenImMenü() {
        val n = { key: String, time: Long -> Badges.Note(key, "t$time", "", time, null, true, true) }
        val s = { key: String, note: Badges.Note? -> Badges.Shown(key, visible = true, badge = true, ongoing = false, summary = false, note = note) }
        val out = Badges.notes(listOf(
            s("mail#0", n("1", 1)), s("mail#0", n("2", 5)), s("mail#0", n("3", 3)), s("mail#0", n("4", 4)),
            s("chat#0", null),                                                                   // privat: ohne Inhalt
            Badges.Shown("musik#0", visible = true, badge = true, ongoing = true, summary = false, note = n("m", 9)),  // laufend
            Badges.Shown("chat#0", visible = true, badge = true, ongoing = false, summary = true, note = n("s", 9)),   // Sammelmeldung
            Badges.Shown("weg#0", visible = false, badge = true, ongoing = false, summary = false, note = n("w", 9)),  // Kanal aus
            Badges.Shown("leise#0", visible = true, badge = false, ongoing = false, summary = false, note = n("l", 9)), // Kanal ohne Marke
        ))
        assertEquals(setOf("mail#0"), out.keys)
        assertEquals(listOf(5L, 4L, 3L), out.getValue("mail#0").map { it.time })
    }

    /** Wortanfang zählt auch, wenn der Suchtext vorher schon mitten im Wort vorkommt. */
    @Test fun wortanfangSpaeter() {
        assertEquals(1, Search.rank("Firefox Focus", "fo"))
        assertEquals(8, Search.matchAt(Search.norm("Firefox Focus"), "fo"))
        assertEquals(2, Search.rank("Telegram", "gram"))
        assertEquals(-1, Search.matchAt("uhr", "x"))
    }

    /** Telefonnummern und Datumsangaben werden nicht ausgerechnet, einfache Differenzen schon. */
    @Test fun nummernSindKeineRechnung() {
        assertNull(r("0711-123456"))
        assertNull(r("2024-12-22"))
        assertNull(r("0664-123-4567"))
        assertNull(r("2024-03"))
        assertEquals("1470", r("1500-30"))
        assertEquals("7", r("10-3"))
        assertEquals("750", r("1000-250"))
        assertEquals("75", r("100-20-5"))
        assertEquals("120,000", r("150000-30000"))
    }
}
