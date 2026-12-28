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
}
