package dev.hiarni.gimbo.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Test
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * README-Karten (docs/karten, docs/en/karten): Symbolstile, Symbole einzeln, Suche, Menüs, Einstellungen, Ordner, Tablet.
 * Je Sprache einzeln: ./gradlew :app:recordPaparazziDebug --tests '*CardShots.deutsch', danach '*CardShots.english'.
 */
class CardShots : ReadmeShots() {
    private val top = 38.dp

    @Test fun deutsch() = all(Locale.GERMAN, "karten")

    @Test fun english() = all(Locale.ENGLISH, "en/karten")

    private fun all(locale: Locale, dir: String) {
        if (!System.getProperty("paparazzi.test.record").toBoolean()) return
        val out = File(System.getProperty("gimbo.docs") ?: return, dir).apply { mkdirs() }
        fun save(name: String, img: BufferedImage) { ImageIO.write(img, "PNG", File(out, "$name.png")) }
        setup(locale)
        styled = true
        val en = locale.language == "en"
        val base = Settings(onboarded = true, seeded = true, theme = "dark", searchBar = "dock", searchStyle = "glass", searchButtons = listOf(Action.CALENDAR, Action.ASSISTANT))

        // Symbolstile: derselbe Startbildschirm, je Stil ein eigener Hintergrund
        val looks = listOf(
            Triple(IconStyle.DUSK, wall(0xFF1A1F4A, 0xFF3B2F7A, 0xFF1F6F8B), base),
            Triple(IconStyle.FLOAT, wall(0xFF10131C, 0xFF252B3E, 0xFF3B4664), base),
            Triple(IconStyle.PASTEL, wall(0xFF5E4B8B, 0xFFB26A8F, 0xFFE2A07C), base),
            Triple(IconStyle.MONO, wall(0xFF16325C, 0xFF2D5F96, 0xFF6FA5CF), base),
            Triple(IconStyle.GRAY, wall(0xFF17181B, 0xFF34373D, 0xFF5B6068), base),
        )
        save("stile", card(looks.map { (style, w, s) -> home(s.copy(iconPack = style), w) }, 0.545f, 1f, 1900, labels = if (en) listOf("Dusk", "Floating", "Pastel", "Mono", "Black & White") else listOf("Abendlicht", "Schwebend", "Pastell", "Einfarbig", "Schwarz-Weiß")))

        val dusk = base.copy(iconPack = IconStyle.DUSK)
        // Symbole einzeln: Auswahl für eine App, gemischter Startbildschirm, mehrere Apps auf einmal
        fun look(i: Int, v: String) = "${pkg(i)}/${cls(i)}#0" to v
        val mixed = dusk.copy(icons = mapOf(look(5, IconLook.ORIGINAL), look(6, IconLook.ORIGINAL), look(10, IconLook.ORIGINAL), look(11, IconLook.of(IconStyle.PASTEL)), look(9, "${IconLook.of(IconStyle.DUSK)}|flower|C2410C|100"),
            look(2, IconLook.of(IconStyle.FLOAT)), look(0, IconLook.of(IconStyle.PASTEL)), look(17, IconLook.ORIGINAL), look(21, IconLook.of(IconStyle.PASTEL)), look(26, IconLook.ORIGINAL)))
        save("symbole", card(listOf(edit(mixed, 10), home(mixed, looks[1].second), page("manyicons", false, mixed)), 0f, 1f, 1900))

        // Suche: Rechner, Einheiten, Kontakte und Dateien
        save("suche", card(listOf(
            home(dusk) { drawer = 1f; query = if (en) "249.90-20%" else "249,90-20%" },
            found(dusk, "an", files(en)),
        ), 0f, 0.6f, 1100))

        // Suche: Kontakt mit Route und Adresse, Termin am Ort, Befehl
        val none = android.net.Uri.EMPTY
        fun line(a: String, b: String = "") = ContactSearch.Line(a, b)
        val anna = ContactSearch.Contact("Anna Berger", none, phones = listOf(line("0660 5550100", if (en) "Mobile" else "Mobil")), places = listOf(line("Lindenweg 8, 8010 Graz", if (en) "Home" else "Privat")),
            mails = listOf(line("anna@example.org")), birthday = 12)
        val nine = java.time.LocalDate.now().plusDays(1).atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val visit = EventSearch.Hit(1, if (en) "Dentist check-up" else "Zahnarzt Kontrolle", nine, nine + 3_600_000, false, "Ringstraße 5, Graz")
        save("suchen", card(listOf(
            found(dusk, "anna", Found(contacts = listOf(anna), maps = true, query = "anna")),
            (if (en) "dentist" else "zahnarzt").let { found(dusk, it, Found(events = listOf(visit), maps = true, query = it)) },
            "timer 10 min".let { found(dusk, it, Found(query = it)) },
        ), 0f, 0.62f, 1900))

        // Suche: Kürzel, Tippfehler, letzte Suchen
        val last = if (en) listOf("anna", "navi graz", "yt cats", "dentist") else listOf("anna", "navi graz", "yt katzen", "zahnarzt")
        save("kuerzel", card(listOf(
            home(dusk) { drawer = 1f; query = if (en) "yt cats" else "yt katzen" },
            home(dusk) { drawer = 1f; query = if (en) "calandar" else "kalneder" },
            found(dusk, "", Found(), last),
        ), 0f, 0.42f, 1900))

        // Langer Druck: letzte Meldungen im Menü des Symbols, Symbolstil auf freier Stelle
        val mail = Store.items.value.first { it.pkg == pkg(10) && it.onDesktop }
        fun note(id: String, a: String, b: String) = Badges.Note(id, a, b, 0, null, true, true)
        Badges.recent.value = mapOf(Badges.key(pkg(10), 0) to if (en) listOf(note("1", "Anna", "Are we still on for Friday at seven?"), note("2", "Library", "Your book is ready for pickup"))
            else listOf(note("1", "Anna", "Bleibt es bei Freitag um sieben?"), note("2", "Bücherei", "Dein Buch liegt zur Abholung bereit")))
        save("menue", card(listOf(
            home(dusk) { menu = Menu(Rect(w(0.62f), h(0.60f), w(0.78f), h(0.67f)), item = mail) },
            home(base.copy(iconPack = IconStyle.FLOAT), looks[1].second) { menu = Menu(Rect(w(0.45f), h(0.60f), w(0.55f), h(0.61f))) },
        ), 0.12f, 0.85f, 1100))
        // Dasselbe mit gesperrtem Layout: nichts zum Bearbeiten
        save("sperre", card(listOf(
            home(dusk.copy(lockLayout = true)) { menu = Menu(Rect(w(0.62f), h(0.60f), w(0.78f), h(0.67f)), item = mail) },
            home(base.copy(iconPack = IconStyle.FLOAT, lockLayout = true), looks[1].second) { menu = Menu(Rect(w(0.45f), h(0.60f), w(0.55f), h(0.61f))) },
        ), 0.12f, 0.85f, 1100))
        Badges.recent.value = emptyMap()

        // Gesperrt: Seitenübersicht ohne Knöpfe, Einstellungen „Seiten“ mit Hinweis
        val single = Store.items.value
        val some = single.filter { it.onDesktop && it.kind == Kind.APP && it.page == 0 }
        Store.items.value = single + some.drop(2).take(6).mapIndexed { n, i -> i.copy(id = 500L + n, page = 1, y = i.y - 1) } +
            some.takeLast(4).mapIndexed { n, i -> i.copy(id = 520L + n, page = 2) }
        val fixed = dusk.copy(lockLayout = true, pages = 4, homePage = 0)
        save("seiten", card(listOf(home(fixed) { overview = true }, page("pages", false, fixed)), 0f, 0.73f, 1100))
        Store.items.value = single

        // Einstellungen mit Vorschau und Tiefenmesser, hell und dunkel
        save("einstellungen", card(listOf(page("dock", false), page("folders", true)), 0f, 0.6f, 1100))

        // Ordner: Fenster und von unten
        val folder = Store.items.value
        save("ordner", card(listOf(
            home(dusk.copy(folderPos = "custom", folderY = 43)) { this.folder = 1 },
            home(base.copy(iconPack = IconStyle.PASTEL, folderOpen = "sheet", folderPanel = "light"), looks[2].second) { this.folder = 1 },
        ), 0.27f, 1f, 1100))
        Store.items.value = folder

        // Tablet quer: Startbildschirm und App-Übersicht
        val app = { i: Int, x: Int, y: Int -> Item(300L + i, Kind.APP, DESKTOP, 0, x, y, pkg = pkg(i), cls = cls(i)) }
        Store.items.value = Store.items.value.filter { !it.onDesktop } + listOf(5, 6, 7, 10, 16, 18, 19, 20).mapIndexed { n, i -> app(i, n, 2) } +
            listOf(17, 21, 25, 27, 28, 29, 32, 33).mapIndexed { n, i -> app(i, n, 1) } +
            listOf(8, 9, 11, 4, 22, 23, 26).mapIndexed { n, i -> app(i, n, 3) } + Store.items.value.first { it.id == 1L }.copy(x = 7, y = 3)
        device(2560, 1600, 320)
        save("tablet", card(listOf(
            home(dusk.copy(cols = 8, rows = 4)),
            home(dusk.copy(cols = 8, rows = 4, drawerRecent = true)) { drawer = 1f },
        ), 0f, 1f, 1900, 56f))
        println("Karten geschrieben: $out")
    }

    private fun wall(a: Long, b: Long, c: Long) = Brush.linearGradient(listOf(Color(a), Color(b), Color(c)), start = Offset(0f, 0f), end = Offset(900f, 2300f))

    private var size = 1080 to 2340
    private fun w(k: Float) = size.first * k
    private fun h(k: Float) = size.second * k

    private fun device(w: Int, h: Int, dpi: Int) {
        size = w to h
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = w, screenHeight = h, xdpi = dpi, ydpi = dpi, density = Density.create(dpi),
            orientation = if (w > h) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT))
    }

    /** Der echte Startbildschirm mit allem, was darüber aufgeht. */
    private fun home(s: Settings, wall: Brush = Wallpaper, prep: HomeState.() -> Unit = {}): BufferedImage = shot(s) {
        HomeTheme(dark = true) {
            val state = remember { HomeState().apply {
                geo.width = w(1f); geo.height = h(1f); geo.cellW = w(1f) / s.cols; geo.cellH = h(0.8f) / s.rows
                geo.grid = Rect(0f, h(0.05f), w(1f), h(0.8f))
            }.apply(prep) }
            Box(Modifier.fillMaxSize().background(wall)) {
                // Aufgeklappte App-Übersicht: Platz für die Statusleiste, sonst regeln das die Systemränder
                val open = state.drawer > 0f && size.first < size.second
                if (open) Box(Modifier.fillMaxWidth().height(top).background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f)))
                // Die Seitenübersicht ebenso, mit ihrer eigenen Abdunklung
                if (state.overview) Box(Modifier.fillMaxWidth().height(top).background(Color.Black.copy(alpha = 0.6f)))
                Box(Modifier.fillMaxSize().padding(top = if (open || state.overview) top else 0.dp)) { HomeScreen(state) }
                StatusBar(Color.White)
            }
        }
    }

    private fun files(en: Boolean): Found {
        val none = android.net.Uri.EMPTY
        return Found(
            contacts = listOf(ContactSearch.Contact("Anna Berger", none), ContactSearch.Contact("Anton Huber", none)),
            files = if (en) listOf(FileSearch.Hit("Plan garden.pdf", none, "application/pdf", "Documents"), FileSearch.Hit("Island.jpg", none, "image/jpeg", "Pictures"))
                else listOf(FileSearch.Hit("Angebot Küche.pdf", none, "application/pdf", "Dokumente"), FileSearch.Hit("Strand.jpg", none, "image/jpeg", "Bilder")),
        )
    }

    /** Suchtreffer mit Kontakten, Terminen und Dateien: die gibt es ohne Gerät nicht, darum hier vorgegeben. */
    private fun found(s: Settings, q: String, hits: Found, last: List<String> = emptyList()): BufferedImage = shot(s) {
        HomeTheme(dark = true) {
            val state = remember { HomeState().apply { drawer = 1f; query = q } }
            Box(Modifier.fillMaxSize().background(Color(0xFF0B1020))) {
                Column(Modifier.fillMaxSize().padding(top = top)) {
                    SearchField(state, emptyList(), remember { FocusRequester() }, Color.White, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), {}, {})
                    rememberCommand(q)?.let { Box(Modifier.padding(horizontal = 8.dp)) { CommandCard(it, q, hits, Color.White) } }
                    if (last.isNotEmpty()) RecentChips(last, Color.White, Modifier.padding(horizontal = 16.dp)) {} else Box(Modifier.padding(horizontal = 8.dp)) { SearchExtras(state.query, hits, Color.White, state, rememberCoroutineScope()) }
                }
                StatusBar(Color.White)
            }
        }
    }

    /** „Bearbeiten“ für die App [i], über dem abgedunkelten Startbildschirm. */
    private fun edit(s: Settings, i: Int): BufferedImage = shot(s, {
        val a = Apps.list.value.first { it.pkg == pkg(i) }
        val px = (44 * 440 / 160f).roundToInt()
        for (id in listOf("") + IconStyle.ALL + IconStyle.FLOAT_DEEP) kotlinx.coroutines.runBlocking { Icons.previewWith(id, a.pkg, a.cls, a.serial, px) }
    }) {
        HomeTheme(dark = false) {
            Box(Modifier.fillMaxSize().background(Wallpaper).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Box(Modifier.padding(top = 44.dp, bottom = 24.dp)) {
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) { EditDialog(Edit(item = Store.items.value.first { it.pkg == pkg(i) })) {} }
                }
                Box(Modifier.fillMaxSize()) { StatusBar(Color.White) }
            }
        }
    }

    private fun page(id: String, dark: Boolean, s: Settings = Settings(onboarded = true, seeded = true)): BufferedImage = shot(s) {
        HomeTheme(dark = dark) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.fillMaxWidth().height(30.dp))
                    Box(Modifier.weight(1f)) { SettingsUi(id, 0, isHome = true) {} }
                }
                StatusBar(if (dark) Color.White else Color(0xFF1B2030))
            }
        }
    }

    private fun shot(s: Settings, fill: () -> Unit = {}, content: @Composable () -> Unit): BufferedImage {
        Store.settings.value = s
        // Gespeicherte Symbole gehören zum vorigen Stil
        (Icons::class.java.getDeclaredField("cache").apply { isAccessible = true }.get(Icons) as android.util.LruCache<*, *>).evictAll()
        fill()
        shots.clear()
        val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
            override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
            }
        }
        paparazzi.snapshot("x") { CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) { content() } }
        return shots.values.last()
    }

    /** Ausschnitte nebeneinander auf dunklem Grund, auf [width] verkleinert. */
    private fun card(images: List<BufferedImage>, from: Float, to: Float, width: Int, corner: Float = 88f, labels: List<String> = emptyList()): BufferedImage {
        val iw = images[0].width
        val y0 = (images[0].height * from).roundToInt()
        val ih = (images[0].height * to).roundToInt() - y0
        val gap = 84
        val pad = 96
        val full = pad * 2 + images.size * iw + (images.size - 1) * gap
        val k = width / full.toDouble()
        val result = BufferedImage(width, ((pad * 2 + ih + if (labels.isEmpty()) 0 else 90) * k).roundToInt(), BufferedImage.TYPE_INT_ARGB)
        val g = result.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = java.awt.Color(0x0C, 0x0F, 0x27)
        g.fillRoundRect(0, 0, result.width, result.height, 56, 56)
        images.forEachIndexed { i, img ->
            val x = ((pad + i * (iw + gap)) * k).roundToInt()
            val y = (pad * k).roundToInt()
            val w = (iw * k).roundToInt()
            val h = (ih * k).roundToInt()
            // Weich verkleinern: Flächenmittel statt einzelner Punkte
            val small = img.getSubimage(0, y0, iw, ih).getScaledInstance(w, h, java.awt.Image.SCALE_AREA_AVERAGING)
            val part = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            part.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                val r = (corner * k).toFloat()
                fill(RoundRectangle2D.Float(0f, 0f, w.toFloat(), h.toFloat(), r, r))
                composite = java.awt.AlphaComposite.SrcIn
                drawImage(small, 0, 0, null)
                dispose()
            }
            g.drawImage(part, x, y, null)
            labels.getOrNull(i)?.let {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 20)
                g.color = java.awt.Color(0xE6, 0xE9, 0xF7)
                g.drawString(it, x + (w - g.fontMetrics.stringWidth(it)) / 2, y + h + (96 * k).roundToInt())
            }
            g.color = java.awt.Color(255, 255, 255, 40)
            g.draw(RoundRectangle2D.Float(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat(), (corner * k).toFloat(), (corner * k).toFloat()))
        }
        g.dispose()
        return result
    }
}
