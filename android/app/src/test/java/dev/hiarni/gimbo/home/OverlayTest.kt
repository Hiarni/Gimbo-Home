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
}
