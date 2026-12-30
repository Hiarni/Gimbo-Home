package dev.hiarni.gimbo.home

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aussehen je Symbol: Original, Stil oder Icon-Paket für eine einzelne App, dazu Form, Hintergrund und Größe. */
class IconLookTest {
    @Test fun schreibenUndLesen() {
        for (l in listOf(IconLook(), IconLook(IconLook.ORIGINAL), IconLook(IconLook.of(IconStyle.DUSK), "circle"), IconLook(IconLook.of("com.example.pack"), null, IconLook.NONE),
            IconLook("glyph:phone:4A68C9:fill", "leaf", "FFFFFF", 130), IconLook("file:0123456789abcdef.png", null, null, 70), IconLook("app:a.b/a.b.M", "square"), IconLook("pack:a.b:phone", null, "1E2330"))) {
            assertEquals(l, IconLook.parse(l.spec())); assertTrue(l.spec(), CustomIcon.valid(l.spec()))
        }
        // Ohne eigene Angaben bleibt die alte Schreibweise, ältere Versionen lesen sie weiter
        assertEquals("pack:a.b:phone", IconLook("pack:a.b:phone").spec())
    }

    @Test fun nurGeprueftes() {
        for (v in listOf("look:", "look:neon", "look:gimbo:neon", "look:a.b/c", "look:orig|", "look:orig|stern|-|100", "look:orig|-|rot|100", "look:orig|-|-|300", "look:orig|-|-|x", "look:orig|-|-|100|1",
            "file:../x.png|-|-|90", "look:gimbo:float:deep", "|circle|-|100")) assertFalse(v, CustomIcon.valid(v))
        // Ein Name mit Pfad bleibt auch mit Angaben dahinter ungültig, der Dateiname kommt ohne sie heraus
        assertEquals("0123456789abcdef.png", CustomIcon.fileOf("file:0123456789abcdef.png|circle|-|90"))
        assertNull(CustomIcon.fileOf("look:orig"))
        assertEquals(setOf("0123456789abcdef.png"), iconFilesIn("""{"icons":{"a":"file:0123456789abcdef.png|circle|-|90"}}"""))
        assertEquals(setOf("0123456789abcdef.png"), iconFilesIn("""{"icons":{"a":"file:0123456789abcdef.png"}}"""))
    }

    @Test fun originalTrotzStilUndPaket() {
        for (id in listOf("", IconStyle.DUSK, IconStyle.MONO, "com.example.pack", IconStyle.FLOAT_DEEP)) {
            assertEquals("", IconLook(IconLook.ORIGINAL).style(id))
            assertEquals(IconStyle.PASTEL, IconLook(IconLook.of(IconStyle.PASTEL)).style(id))
            assertEquals("x.y", IconLook(IconLook.of("x.y")).style(id))
            assertEquals(id, IconLook().style(id))
        }
    }

    @Test fun abendlichtUndSchwebendTauschenMitDemHintergrund() {
        assertEquals(IconStyle.FLOAT, IconLook(IconLook.of(IconStyle.DUSK), bg = IconLook.NONE).style(""))
        assertEquals(IconStyle.DUSK, IconLook(IconLook.of(IconStyle.FLOAT), bg = "FFFFFF").style(""))
        // Auf hellem Grund kräftig, auch wenn überall etwas anderes gilt
        assertEquals(IconStyle.FLOAT_DEEP, IconLook(IconLook.of(IconStyle.FLOAT)).style(IconStyle.FLOAT_DEEP))
        assertEquals(IconStyle.FLOAT_DEEP, IconLook(IconLook.of(IconStyle.DUSK), bg = IconLook.NONE).style(IconStyle.FLOAT_DEEP))
        assertEquals(IconStyle.MONO, IconLook(bg = IconLook.NONE).style(IconStyle.MONO))
    }

    @Test fun mehrereAppsAufEinmal() {
        val before = mapOf("a" to "file:0123456789abcdef.png|circle|-|90", "b" to IconLook.of(IconStyle.MONO), "group:x" to "#FFFFFF")
        val orig = IconLook.assign(before, listOf("a", "b", "c"), IconLook.ORIGINAL)
        assertEquals(mapOf("a" to "look:orig|circle|-|90", "b" to "look:orig", "c" to "look:orig", "group:x" to "#FFFFFF"), orig)
        // „Wie eingestellt“ braucht keinen Eintrag, eigene Form und Größe bleiben trotzdem
        assertEquals(mapOf("a" to "look:auto|circle|-|90", "group:x" to "#FFFFFF"), IconLook.assign(orig, listOf("a", "b", "c"), IconLook.AUTO))
    }

    @Test fun rueckgaengigUeberstehtZweitesAntippenUndNeuaufbau() {
        val before = mapOf("a" to "file:0123456789abcdef.png|circle|-|90", "c" to "app:p/p.A")
        val (after, undo) = IconLook.change(before, listOf("a", "b"), IconLook.ORIGINAL)!!
        assertNull("nichts geändert: kein neuer Rückweg", IconLook.change(after, listOf("a", "b"), IconLook.ORIGINAL))
        // Drehen: nur einfache Listen im gespeicherten Zustand
        val saved = with(IconUndo.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(undo) }!!
        val back = IconUndo.Saver.restore(saved)!!
        assertEquals(before, back.restore(after))
        // Inzwischen an anderer Stelle Geändertes bleibt
        assertEquals("look:orig", back.restore(after + ("c" to "look:orig"))["c"])
    }

    @Test fun eigeneSymboleZaehlenAuchNurHier() {
        val s = Settings(icons = mapOf("a/a.M#0" to "look:orig", "group:x" to "#FFFFFF"), hidden = setOf("b/b.M#0"))
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "b", cls = "b.M", icon = "look:orig"), Item(2, Kind.APP, DESKTOP, 0, 1, 0, pkg = "c", cls = "c.M"),
            Item(3, Kind.SHORTCUT, DESKTOP, 0, 2, 0, pkg = "d", shortcut = "x", icon = "look:orig"),
            Item(4, Kind.APP, DESKTOP, 0, 3, 0, pkg = "e", cls = "e.M", icon = IconLook.AUTO))
        assertEquals(setOf("a/a.M#0", "b/b.M#0"), ownIconApps(s, items, false))
        assertEquals("gesperrt nie eine geschützte App verraten", setOf("a/a.M#0"), ownIconApps(s, items, true))
    }

    @Test fun mehrereAppsRaeumtNichtAufUndBrichtUm() {
        // Eigene Bilder braucht „Rückgängig“ noch; bei großer Schrift muss die Leiste umbrechen
        val page = java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText().substringAfter("fun ManyIconsPage").substringBefore("\n@Composable")
        assertFalse(page.contains("cleanupCustomIcons()"))
        // Quer mit offener Tastatur weicht die Leiste dem Suchfeld
        assertTrue(page.contains("if (!low || WindowInsets.ime.getBottom(density) == 0) Column("))
        assertTrue(page.contains("rememberSaveable(stateSaver = IconUndo.Saver)"))
        // Eigene Form: Maske und Hintergrund des Icon-Pakets bleiben weg
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Icons.kt").readText().contains("ground == null && o?.shape == null -> pack.dress("))
        assertTrue(page.substringBefore("Apps antippen").substringAfterLast("Umbrechend").contains("FlowRow("))
    }

    @Test fun sicherungUndUmbenennen() {
        val s = Settings(icons = mapOf("a.b/a.b.M#0" to "look:orig|leaf|none|120", "q/q.M#0" to "app:p/p.A1|circle|-|90"))
        assertEquals(s.icons, Settings.fromJson(JSONObject(s.toJson().toString())).icons)
        assertEquals("app:p/p.A2|circle|-|90", s.rekeyed(setOf("p/p.A1#0"), "p/p.A2#0", borrowed = true).icons["q/q.M#0"])
        val items = listOf(Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "p", cls = "p.A1", icon = "look:gimbo:dusk"), Item(2, Kind.SHORTCUT, DESKTOP, 0, 1, 0, pkg = "q", shortcut = "x", icon = "app:p/p.A1|-|-|80"))
        val out = Layout.retarget(items, "p", 0, listOf("p.A2"), listOf("p.A1"), borrowed = true)
        assertEquals("look:gimbo:dusk", out[0].icon); assertEquals("app:p/p.A2|-|-|80", out[1].icon)
        val app = Item(1, Kind.APP, DESKTOP, 0, 0, 0, pkg = "a.b", cls = "a.b.M", icon = "look:gimbo:dusk|circle|-|90")
        assertEquals(app.icon, Layout.fromJson(Layout.toJson(listOf(app))).single().icon)
    }

    @Test fun eigeneStelleHatEigenenPlatzImSpeicher() {
        val app = Icons.appKey("a", "b", 0, 96)
        val here = Icons.appKey("a", "b", 0, 96, null, "look:orig")
        assertTrue(app != here); assertTrue(here.endsWith("|96")); assertTrue(Icons.ofUser(here, 0))
        assertTrue(Icons.appKey("a", "b", 0, 96, IconStyle.FLOAT_DEEP, "look:orig") != here)
    }

    @Test fun passendeBilderZuerst() {
        val names = listOf("alarm", "whatsapp_business", "whatsapp", "maps", "phone")
        assertEquals(listOf("whatsapp", "whatsapp_business"), IconPacks.fitting(names, null, "com.whatsapp", "WhatsApp"))
        assertEquals("phone", IconPacks.fitting(names, "phone", "com.google.android.apps.maps", "Maps").first())
        assertTrue(IconPacks.fitting(names, null, "com.android.x", "Äö").isEmpty())
    }
}
