package dev.hiarni.gimbo.home

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage

/** Flächen über dem Startbildschirm, wirklich aufgebaut: sie müssen offen bleiben, bis jemand sie schließt. */
class OverlayTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.NoActionBar",
        // Nur aufbauen, kein Vergleichsbild
        snapshotHandler = object : SnapshotHandler {
            override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int) = object : SnapshotHandler.FrameHandler {
                override fun handle(image: BufferedImage) = Unit
                override fun close() = Unit
            }
            override fun close() = Unit
        },
    )

    /** 1.11.0: „Zurück“ der Kopfzeile lief schon beim Aufbau, die Widget-Auswahl war sofort wieder zu. */
    @Test fun widgetAuswahlBleibtOffen() {
        Store.settings.value = Settings(onboarded = true, seeded = true)
        val state = HomeState().apply { widgets = true }
        paparazzi.snapshot("widgets") { WidgetPicker(state) }
        assertTrue(state.widgets)
    }

    /** Gesperrtes Layout: ein Ordner hat nichts mehr anzubieten, sein Menü geht gleich wieder zu; das eines Symbols bleibt. */
    @Test fun gesperrtesMenue() {
        val folder = Item(1, Kind.FOLDER, DESKTOP, 0, 0, 0, 1, 1, label = "Ordner")
        val app = Item(2, Kind.APP, DESKTOP, 0, 1, 0, 1, 1, pkg = "a.b", cls = "a.b.C")
        Store.items.value = listOf(folder, app)
        fun open(item: Item, locked: Boolean): Boolean {
            Store.settings.value = Settings(onboarded = true, seeded = true, lockLayout = locked)
            val state = HomeState().apply { menu = Menu(androidx.compose.ui.geometry.Rect(300f, 900f, 400f, 1000f), item = item) }
            paparazzi.snapshot("menue-${item.id}-$locked") { HomeMenu(state, androidx.compose.runtime.rememberCoroutineScope()) }
            return state.menu != null
        }
        try {
            assertTrue(open(folder, false))
            assertTrue(!open(folder, true))
            assertTrue(open(app, true))
        } finally { Store.items.value = emptyList(); Store.settings.value = Settings() }
    }

    /** Gesperrtes Layout: Einstellungen ändern weder Seiten noch Raster oder Dock. */
    @Test fun gesperrteEinstellungen() {
        try {
            val locked = Settings(pages = 4, homePage = 1, lockLayout = true)
            Store.settings.value = locked
            assertTrue(!setLayout(paparazzi.context) { it.copy(pages = 1, homePage = 0) })
            assertTrue(Store.settings.value == locked)
        } finally { Store.settings.value = Settings() }
    }

    /** Ein angehängter Block an der Kopfzeile ist „Zurück“ und läuft nicht von selbst. */
    @Test fun kopfzeileZurueckNurAufTippen() {
        var back = 0
        paparazzi.snapshot("kopf") { HomeTheme { Header("Widgets") { back++ } } }
        assertTrue(back == 0)
    }

    /** Kamera, Dateien und Einstellungen von Android: Langschatten und Glanz im Vordergrund dürfen die Kachel nicht eckig einfärben. */
    /** Weißes Logo auf #F0F0F0: in jedem Stil ein Zeichen, keine einfarbige Fläche. */
    @Test fun blassesLogoImSymbol() {
        val pale = object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                c.drawColor(0xFFF0F0F0.toInt())
                c.drawRect(24f, 40f, 72f, 56f, android.graphics.Paint().apply { color = -1 })
            }
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(f: android.graphics.ColorFilter?) {}
            @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
        }
        val b = IconStyle.glyph(pale, 96)
        org.junit.Assert.assertEquals(255, b.getPixel(48, 48) ushr 24); org.junit.Assert.assertEquals(0, b.getPixel(48, 28) ushr 24)
        // Mit kleinem kräftigem Punkt daneben: weiter das Logo, nicht nur der vergrößerte Punkt
        val dotted = object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                pale.draw(c)
                c.drawRect(66f, 28f, 72f, 34f, android.graphics.Paint().apply { color = 0xFFE02020.toInt() })
            }
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(f: android.graphics.ColorFilter?) {}
            @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
        }
        val g = IconStyle.glyph(dotted, 96)
        org.junit.Assert.assertTrue("Logo links unten", g.getPixel(28, 54) ushr 24 > 200)
        org.junit.Assert.assertEquals("frei links oben", 0, g.getPixel(28, 36) ushr 24)
    }

    @Test fun schleierImSymbol() {
        val n = 96
        val veil = object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                c.drawColor(0x33000000)
                for (x in listOf(24f, 58f)) c.drawRect(x, 30f, x + 14f, 66f, android.graphics.Paint().apply { color = -1 })
            }
            override fun setAlpha(a: Int) {}
            override fun setColorFilter(f: android.graphics.ColorFilter?) {}
            @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        val b = IconStyle.glyph(veil, n)
        org.junit.Assert.assertEquals(255, b.getPixel(30, 48) ushr 24); org.junit.Assert.assertEquals(0, b.getPixel(48, 48) ushr 24)
    }

    private fun picture(f: (android.graphics.Canvas) -> Unit) = object : android.graphics.drawable.Drawable() {
        override fun draw(c: android.graphics.Canvas) = f(c)
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun paint(color: Int) = android.graphics.Paint(1).apply { this.color = color }

    /** Gezeichnete Symbole auf Scheibe oder Kachel: vorn ragt nichts über den Grund hinaus, auch keine breite Schrift. */
    @Test fun nichtsRagtHeraus() {
        val n = 240; val k = n / 24f
        val letters = GimboIcons.apps.values.filter { it.startsWith("#") }.distinct() + "#WWWW"
        val bad = ArrayList<String>()
        for (key in GimboIcons.symbols.keys + letters) {
            val s = GimboIcons.symbol(key)!!
            if (" + " in s.back || s.back[0] !in "oq") continue
            fun layer(d: String) = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                android.graphics.Canvas(b).apply { scale(k, k); GimboIcons.shapes(this, d, android.graphics.LinearGradient(0f, 0f, 0f, 24f, -1, -1, android.graphics.Shader.TileMode.CLAMP)) }
            }.let { b -> IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n) } }
            val back = layer(s.back); val front = layer(s.front)
            // Nur Zeichen, die ganz auf ihrem Grund sitzen sollen: mindestens neun Zehntel liegen darauf
            val on = front.indices.count { front[it] ushr 24 > 128 }; val out = front.indices.count { front[it] ushr 24 > 128 && back[it] ushr 24 < 128 }
            if (out * 150 > on && out < on / 10) bad += "$key $out/$on"
            if (key.startsWith("#")) { val x = front.indices.filter { front[it] ushr 24 > 128 }.map { it % n }; if (x.max() - x.min() > 15.3f * k) bad += "$key zu breit" }
        }
        org.junit.Assert.assertEquals(emptyList<String>(), bad)
    }

    /** Stern auf Scheibe, Logo auf ganzer Platte: in jedem Stil ein Bild, und das Logo bleibt neben seiner Scheibe zu sehen. */
    @Test fun logoAufScheibe() {
        val disc = picture { c -> c.drawCircle(48f, 48f, 36f, paint(0xFF43A047.toInt())); c.drawRect(38f, 38f, 58f, 58f, paint(-1)) }
        val plate = picture { c -> c.drawColor(0xFF1E88E5.toInt()); c.drawRect(32f, 32f, 64f, 64f, paint(-1)) }
        for (d in listOf(disc, plate)) for (st in IconStyle.ALL + IconStyle.FLOAT_DEEP) IconStyle.render(d, 96, "circle", st, false, null)
        val g = IconStyle.glyph(disc, 96)
        org.junit.Assert.assertEquals(255, g.getPixel(48, 30) ushr 24); assertTrue(g.getPixel(48, 48) ushr 24 in 40..110)
        val p = IconStyle.glyph(plate, 96)
        org.junit.Assert.assertEquals(255, p.getPixel(48, 48) ushr 24); org.junit.Assert.assertEquals(0, p.getPixel(12, 12) ushr 24)
    }

    /** Uhr, deren einfarbige Ebene nur Zeiger hat: das gezeichnete Zeichen zeigt Zifferblatt und Zeiger in zwei Tönen. */
    @Test fun uhrMitZifferblatt() {
        val b = GimboIcons.twoLayers(GimboIcons.symbol("clock")!!, 96)
        val px = IntArray(96 * 96).also { b.getPixels(it, 0, 96, 0, 0, 96, 96) }
        IconStyle.twoTone(px)
        assertTrue(px.count { it ushr 24 == 255 } > 96 * 96 / 4)
        assertTrue(px.count { it ushr 24 in 40..110 } > 96)
    }
}
