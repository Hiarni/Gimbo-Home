package dev.hiarni.gimbo.home

import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eigene Symbole, ihre Zuordnung, Maße für große Bildschirme und Schrift, Tiefenmesser. */
class SymbolTest {
    private val lines = GIMBO_SYMBOLS.trim().lines()

    @Test fun jedesZeichenIstLesbar() {
        assertEquals(lines.size, GimboIcons.symbols.size)
        for ((name, s) in GimboIcons.symbols) {
            assertNotNull("$name: Farbe ${s.tone}", GimboIcons.TONES[s.tone])
            for (shape in (s.back + " + " + s.front).split(" + ")) {
                val body = shape.trim().substring(1).trim()
                when (shape.trim()[0]) {
                    'o' -> assertEquals("$name: $shape", 3, body.split(' ').mapNotNull { it.toFloatOrNull() }.size)
                    'q' -> assertEquals("$name: $shape", 5, body.split(' ').mapNotNull { it.toFloatOrNull() }.size)
                    'p', 'e' -> assertTrue("$name: $shape", PathParser().parsePathString(body).toNodes().size > 2)
                    'l' -> { assertNotNull(name, body.substringBefore(' ').toFloatOrNull()); assertTrue("$name: $shape", PathParser().parsePathString(body.substringAfter(' ')).toNodes().size > 1) }
                    't' -> assertEquals("$name: $shape", 4, body.split(' ', limit = 4).size)
                    else -> throw AssertionError("$name: unbekannte Form $shape")
                }
            }
        }
    }

    @Test fun jedeZuordnungHatEinZeichen() {
        val seen = HashSet<String>()
        for (l in GIMBO_APPS.trim().lines()) {
            val key = l.substringBefore(": ")
            assertNotNull(key, GimboIcons.symbol(key))
            if ('/' in key) assertNotNull(key, GimboIcons.TONES[key.substringAfter('/')])
            for (p in l.substringAfter(": ").split(' ')) {
                assertTrue("Paket in „$key“: '$p'", Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*").matches(p))
                assertTrue("doppelt: $p", seen.add(p))
            }
        }
        assertTrue(seen.size > 800)
    }

    @Test fun bekannteApps() {
        val k = { c: String -> GimboIcons.keyFor(c) }
        assertEquals("whatsapp", k("com.whatsapp/com.whatsapp.Main"))
        assertEquals("youtube", k("com.google.android.youtube/x.Y"))
        assertEquals("#N26/mint", k("de.number26.android/x.Y"))
        // Fremde App mit einem Stichwort im Namen: nicht raten, sondern ihr eigenes Symbol angleichen
        assertNull(k("com.fremd.camera.pro/x.Y"))
        assertNull(k("com.spiel.messagequest/x.Y"))
    }

    @Test fun herstellerApps() {
        val k = { c: String -> GimboIcons.keyFor(c) }
        for ((c, want) in listOf(
            "com.samsung.android.dialer/com.samsung.android.dialer.DialtactsActivity" to "phone", "com.android.contacts/com.android.contacts.activities.TwelveKeyDialer" to "phone",
            "com.android.contacts/com.android.contacts.activities.PeopleActivity" to "contacts", "com.samsung.android.app.contacts/com.samsung.android.contacts.contactslist.PeopleActivity" to "contacts",
            "com.google.android.contacts/com.android.contacts.activities.PeopleActivity" to "contacts", "com.google.android.dialer/com.google.android.dialer.extensions.GoogleDialtactsActivity" to "phone",
            "com.samsung.android.messaging/x.Y" to "sms", "com.android.mms/x.Y" to "sms", "com.sec.android.app.camera/x.Y" to "camera", "com.android.camera/x.Y" to "camera", "com.sec.android.app.voicenote/x.Y" to "recorder",
            "com.samsung.android.app.notes/x.Y" to "notes", "com.miui.notes/x.Y" to "notes", "com.sec.android.app.clockpackage/x.Y" to "clock", "com.android.deskclock/x.Y" to "clock", "com.android.settings/x.Y" to "settings",
            "com.miui.securitycenter/x.Y" to "shield", "com.miui.weather2/x.Y" to "weather", "com.sec.android.daemonapp/x.Y" to null, "com.coloros.filemanager/x.Y" to "files", "com.samsung.android.calendar/x.Y" to "calendar",
            "com.android.stk/x.Y" to "sim", "com.coloros.compass2/x.Y" to "compass", "com.huawei.android.thememanager/x.Y" to "brush",
        )) assertEquals(c, want, k(c)?.substringBefore('/'))
    }

    /** Stichwörter treffen nur ganze Bedeutungen: Spielmodus ist keine Notiz, Fingerabdruck kein Drucker, Schaltersteuerung keine Sicherung. */
    @Test fun keineFalschenStichwoerter() {
        for ((pkg, want) in listOf(
            "com.motorola.gamemode" to "games", "com.samsung.android.memoryguardian" to null, "com.android.fingerprint" to null, "com.google.android.accessibility.switchaccess" to null,
            "com.google.android.transport" to null, "com.google.android.apps.photos.scanner" to "scan", "com.miui.screenrecorder" to "video", "com.sonymobile.photopro" to "camera",
            "com.sony.tvsideview.phone" to "tv", "com.sec.print.mobileprint" to "printer", "com.samsung.android.smartswitchassistant" to "backup", "com.samsung.android.app.memo" to "notes",
            "com.huawei.search" to "search", "dev.hiarni.gimbo.air" to "backup", "dev.hiarni.ephyro" to "jelly", "com.sec.android.app.voicenote" to "recorder",
        )) assertEquals(pkg, want, GimboIcons.keyFor("$pkg/x.Y"))
    }

    /** Icon-Paket kennt nur die alte Startklasse: das Bild gilt trotzdem, außer es ist nicht eindeutig oder die App hat mehrere Einträge. */
    @Test fun paketMitAlterStartklasse() {
        val f = IconPacks.Filter(mapOf("a.b/a.b.Alt" to "ab", "a.b/a.b.Aelter" to "ab", "c.d/c.d.Telefon" to "tel", "c.d/c.d.Kontakte" to "kon"))
        assertEquals("ab", f.named("a.b/a.b.Neu", true)); assertNull(f.named("a.b/a.b.Neu", false)); assertEquals("ab", f.named("a.b/a.b.Alt", false))
        assertNull(f.named("c.d/c.d.Neu", true)); assertEquals("tel", f.named("c.d/c.d.Telefon", true)); assertNull(f.named("x.y/x.y.Z", true))
    }

    /** Logo auf Scheibe in einer Farbe: der kleinere Ton wird blass, der größere bleibt voll; Einfarbiges bleibt unberührt. */
    @Test fun zweiToeneInEinerFarbe() {
        val white = -1; val blue = 0xFF1E60C0.toInt()
        for ((big, small) in listOf(blue to white, white to blue)) {
            val px = IntArray(100) { if (it < 8) small else big }
            IconStyle.twoTone(px)
            assertEquals(255, px[50] ushr 24); assertTrue(px[0] ushr 24 in 50..100)
        }
        val one = IntArray(100) { blue }; IconStyle.twoTone(one); assertTrue(one.all { it == blue })
    }

    /** Reste vom Schatten einer runden Platte (schmale Bögen, Krümel) gehören nicht zum Logo. */
    @Test fun bogenreste() {
        val n = 96
        val m = GimboIcons.lift(IntArray(n * n) { val x = it % n; val y = it / n; val r = Math.hypot(x - 47.5, y - 47.5)
            if (x in 34..61 && y in 34..61) 0xFF205080.toInt() else if (r in 42.0..43.3 && y > 75) 0xFF808080.toInt() else 0xFFF4F4F4.toInt() }, n)!!
        assertEquals(255, m[48 * n + 48] ushr 24); assertEquals(0, (72 * n until n * n).count { m[it] ushr 24 > 0 })
        // Ein Ring, der zum Logo gehört (Podcast), liegt weiter innen und bleibt
        val p = GimboIcons.lift(IntArray(n * n) { val x = it % n; val y = it / n; val r = Math.hypot(x - 47.5, y - 47.5)
            if (r < 12 || r in 33.0..36.0 && y < 70) 0xFF205080.toInt() else 0xFFF4F4F4.toInt() }, n)!!
        assertEquals(255, p[13 * n + 48] ushr 24)
    }

    @Test fun farbfamilien() {
        assertEquals("slate", GimboIcons.family(null))
        assertEquals(listOf("rose", "sand", "mint", "blue", "violet", "rose"), listOf(4f, 40f, 140f, 215f, 270f, 340f).map { GimboIcons.family(it) })
    }

    @Test fun logoMitZweiToenen() {
        val white = 0xFFFFFFFF.toInt(); val navy = 0xFF102040.toInt(); val near = 0xFFE8E8E8.toInt()
        assertNull(GimboIcons.split(IntArray(100) { white }))
        assertNull(GimboIcons.split(IntArray(100) { if (it < 50) white else near }))
        assertNull(GimboIcons.split(IntArray(100)))
        assertTrue(GimboIcons.split(IntArray(100) { if (it < 40) navy else white })!! in 0.1f..0.99f)
    }

    @Test fun logoVonDerPlatte() {
        val n = 96
        fun pic(f: (Int, Int) -> Int) = IntArray(n * n) { f(it % n, it / n) }
        fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        fun inside(x: Int, y: Int) = x in 34..61 && y in 34..61
        // Platte mit Verlauf, weißes Logo: nur das Logo bleibt, in seiner Farbe
        val a = GimboIcons.lift(pic { x, y -> if (inside(x, y)) rgb(255, 255, 255) else rgb(20 + x, 90 + y / 2, 160 - y / 2) }, n)!!
        assertEquals(255, a[48 * n + 48] ushr 24); assertEquals(0xFFFFFF, a[48 * n + 48] and 0xFFFFFF); assertEquals(0, a[20 * n + 20] ushr 24)
        // Runde Platte mit freien Ecken
        val r = GimboIcons.lift(pic { x, y -> if (Math.hypot(x - 47.5, y - 47.5) > 47) 0 else if (inside(x, y)) rgb(250, 220, 40) else rgb(30, 30, 40) }, n)!!
        assertEquals(255, r[48 * n + 48] ushr 24); assertEquals(0, r[12 * n + 48] ushr 24)
        // Glanz in der Ecke gehört nicht zum Logo
        val g = GimboIcons.lift(pic { x, y -> if (inside(x, y)) rgb(255, 255, 255) else if (x + y < 26) rgb(64, 114, 184) else rgb(40, 90, 160) }, n)!!
        assertEquals(255, g[48 * n + 48] ushr 24); assertEquals(0, g[10 * n + 10] ushr 24)
        // Blasses Logo (Weiß auf Hellgrau), auch mit kräftigem Punkt daneben: voll deckend ausgeschnitten, nie ein Schleier oder die ganze Fläche
        for (plate in listOf(240, 232)) for (dot in listOf(false, true)) {
            val m = GimboIcons.lift(pic { x, y -> if (dot && x in 66..71 && y in 30..35) rgb(220, 30, 40) else if (inside(x, y)) rgb(255, 255, 255) else rgb(plate, plate, plate) }, n)!!
            assertEquals("$plate $dot", 255, m[48 * n + 48] ushr 24); assertEquals("$plate $dot", 0, m[20 * n + 48] ushr 24); assertEquals(if (dot) 255 else 0, m[32 * n + 68] ushr 24)
        }
        // Kein Logo: sanfter Schein in der Mitte, zweigeteilte Platte, Rauschen, kaum messbarer Unterschied; dann zählt die ganze Form
        fun whole(f: (Int, Int) -> Int) = GimboIcons.lift(pic(f), n).let { it == null || it[48 * n + 48] ushr 24 == 255 && it[20 * n + 48] ushr 24 == 255 }
        assertTrue(whole { x, y -> val g = (228 + 24 * Math.exp(-((x - 48.0) * (x - 48.0) + (y - 48.0) * (y - 48.0)) / 500)).toInt(); rgb(g, g, g) })
        assertTrue(whole { _, y -> if (y < 48) rgb(244, 244, 244) else rgb(228, 228, 228) })
        assertTrue(whole { x, y -> val g = 232 + (x * 7919 + y * 104729) % 13; rgb(g, g, g) })
        assertTrue(whole { x, y -> if (inside(x, y)) rgb(255, 255, 255) else rgb(250, 250, 250) })
        assertNotNull(GimboIcons.lift(pic { x, y -> if (inside(x, y)) rgb(255, 255, 255) else rgb(200, 200, 200) }, n))
        // Ganzes Bild: kein ruhiger Rand
        assertNull(GimboIcons.lift(pic { x, y -> val k = (x / 7 * 31 + y / 5 * 17) % 9 * 28; rgb(k, 255 - k, (k * 3) % 255) }, n))
        // Leere Fläche: die Form selbst
        assertEquals(255, GimboIcons.lift(pic { _, _ -> rgb(80, 120, 200) }, n)!![0] ushr 24)
    }

    /** Deckkraft bis ein Viertel gehört zu Schatten und Glanz, nicht zum Zeichen (Bild dazu: OverlayTest). */
    @Test fun schleierIstKeinZeichen() {
        val px = intArrayOf(0x40FFFFFF, 0x80112233.toInt(), -1, 0)
        IconStyle.solid(px)
        assertEquals(listOf(0, 85, 255, 0), px.map { it ushr 24 }); assertEquals(0x112233, px[1] and 0xFFFFFF)
        val style = java.io.File("src/main/java/dev/hiarni/gimbo/home/GimboIcons.kt").readText()
        assertTrue(style.contains("return zoom(d.foreground, front, px).also { IconStyle.solid(it) }"))
        assertTrue(style.contains("if (IconStyle.cover(b) in 0.02f..0.55f) return b.also { IconStyle.solid(it) }"))
    }

    @Test fun schwebendNachDemGrund() {
        assertEquals(IconStyle.FLOAT_DEEP, IconStyle.onLight(IconStyle.FLOAT, true)); assertEquals(IconStyle.FLOAT, IconStyle.onLight(IconStyle.FLOAT, false))
        assertEquals(IconStyle.DUSK, IconStyle.onLight(IconStyle.DUSK, true)); assertTrue(IconStyle.FLOAT_DEEP !in IconStyle.ALL)
        // Dock: weiße Fläche im hellen Design, sonst zählt das Hintergrundbild
        val dock = { style: String, dark: Boolean -> lightGround(dockGround(Settings(dockStyle = style), dark)) }
        assertTrue(dock("solid", false)); assertTrue(dock("float", false)); assertTrue(!dock("solid", true)); assertTrue(!dock("glass", false)); assertTrue(!dock("bar", false))
        val home = java.io.File("src/main/java/dev/hiarni/gimbo/home/Home.kt").readText()
        assertTrue(home.contains("LocalOnLight provides lightGround(dockGround(Store.settings.value, isDark()))")); assertTrue(home.contains("LocalOnLight provides lightGround(bg)) { SearchButtonFace("))
        // Ordner: deckende Fläche entscheidet, Glas und Stapel erben
        val f = Item(1, Kind.FOLDER, DESKTOP, 0, 0, 0)
        val white = androidx.compose.ui.graphics.Color.White; val black = androidx.compose.ui.graphics.Color.Black
        assertTrue(folderOnLight(f, Settings(), white.copy(alpha = 0.9f), false)); assertTrue(!folderOnLight(f, Settings(), black.copy(alpha = 0.88f), true))
        assertTrue(!folderOnLight(f, Settings(), white.copy(alpha = 0.32f), false)); assertTrue(folderOnLight(f, Settings(folderStyle = "stack"), black, true))
    }

    @Test fun ablegenNebenDemMittigenDock() {
        val st = HomeState()
        st.geo.grid = androidx.compose.ui.geometry.Rect(0f, 0f, 1280f, 680f); st.geo.cellW = 256f; st.geo.cellH = 136f
        st.geo.dock = androidx.compose.ui.geometry.Rect(340f, 700f, 940f, 800f)
        val app = Drag(Item(Layout.DRAG_ID, Kind.APP, pkg = "a", cls = "A"), androidx.compose.ui.geometry.Offset(10f, 10f), androidx.compose.ui.unit.IntSize(80, 80), true)
        val s = Settings(dockSlots = 5, dockStyle = "solid")
        fun at(x: Float, s: Settings) = targetAt(st, androidx.compose.ui.geometry.Offset(x, 750f), app, s)
        assertEquals(null, at(20f, s)); assertEquals(null, at(1260f, s))
        assertEquals(Target.Dock(0), at(300f, s)); assertEquals(Target.Dock(4), at(980f, s)); assertEquals(Target.Dock(2), at(640f, s))
        assertEquals(Target.Dock(0), at(20f, s.copy(dockStyle = "bar")))
    }

    @Test fun dockSeiteAmRand() {
        val g = androidx.compose.ui.geometry.Rect(340f, 700f, 940f, 800f)
        fun at(x: Float, y: Float, wide: Boolean) = dockEdge(g, false, wide, androidx.compose.ui.geometry.Offset(x, y))
        assertEquals(1, at(930f, 750f, false)); assertEquals(-1, at(350f, 750f, false)); assertEquals(0, at(640f, 750f, false)); assertEquals(0, at(1270f, 750f, false))
        // „Leiste“ und „Linie“ reichen bis zum Bildschirmrand
        assertEquals(1, at(1270f, 750f, true)); assertEquals(-1, at(5f, 750f, true)); assertEquals(0, at(1270f, 600f, true))
    }

    /** Ein von einer anderen App geliehenes Symbol richtet sich nach dem Bereich, ein eigenes Bild nicht. */
    @Test fun geliehenesSymbolJeBereich() {
        assertTrue(Icons.customKey("app:a/B", 96, null) != Icons.customKey("app:a/B", 96, IconStyle.FLOAT_DEEP))
        assertEquals(Icons.customKey("file:x.png", 96, null), Icons.customKey("file:x.png", 96, IconStyle.FLOAT_DEEP))
    }

    /** Das Menü der Suchleiste führt dorthin, wo ihre Einstellungen wirklich stehen. */
    @Test fun suchleisteAnpassen() {
        val dir = java.io.File("src/main/java/dev/hiarni/gimbo/home")
        val menu = java.io.File(dir, "Overlays.kt").readText().substringAfter("Suchleiste anpassen").take(200)
        assertTrue(menu.contains("SettingsActivity.page(ctx, \"search\")"))
        assertTrue(java.io.File(dir, "SettingsActivity.kt").readText().substringAfter("fun SearchPage(").take(1500).contains("searchBar"))
    }

    @Test fun grosseBildschirme() {
        assertEquals(64f, iconCap(411f)); assertEquals(64f, iconCap(600f)); assertEquals(84f, iconCap(800f), 0.01f); assertEquals(88f, iconCap(1232f))
        // Handy hochkant wie eingestellt, quer mehr; Tablet nach der Breite, nie über zwölf
        assertEquals(5, drawerColumns(5, 411f, 891f)); assertEquals(10, drawerColumns(5, 891f, 411f)); assertEquals(5, drawerColumns(5, 600f, 960f)); assertEquals(7, drawerColumns(5, 800f, 1280f))
        assertEquals(12, drawerColumns(5, 1280f, 800f)); assertEquals(12, drawerColumns(7, 1973f, 1232f))
        // Startbildschirm nicht größer als die Übersicht mit ihren sieben Spalten (800 / 7 * 0,64)
        assertEquals(73.1f, iconSpec(160f, 200f, true, Settings(drawerCols = 5), 2f, 800f, 1f, iconCap(800f)).dp.value, 0.1f)
        assertEquals(52.7f, iconSpec(82f, 110f, true, Settings(drawerCols = 5), 2f, 411.5f, 1f, iconCap(411f)).dp.value, 0.3f)
    }

    @Test fun namenBeiGrosserSchrift() {
        assertEquals(1f, labelFontScale(72f, 100, 1f)); assertEquals(0.85f, labelFontScale(72f, 100, 0.85f))
        // 72 dp breite Zelle: 200 % würden nach fünf Buchstaben abschneiden
        assertEquals(1.44f, labelFontScale(72f, 100, 2f), 0.01f)
        // Nie kleiner als ohne große Schrift
        assertEquals(1f, labelFontScale(40f, 130, 2f))
        assertEquals(2f, labelFontScale(140f, 100, 2f))
    }

    @Test fun tiefenmesser() {
        val m = listOf(Mark("A", 40f, 300f), Mark("B", 380f, 200f), Mark("C", 620f, 900f))
        assertEquals(0, depthAt(m, 0, 900, 600))
        assertEquals(1, depthAt(m, 260, 900, 600))
        assertEquals(2, depthAt(m, 500, 900, 600))
        // Ganz unten immer die letzte Gruppe, auch wenn sie sehr kurz ist
        assertEquals(2, depthAt(m.dropLast(1) + Mark("C", 1490f, 5f), 900, 900, 600))
        assertEquals(0, depthAt(emptyList(), 0, 0, 0))
    }
}
