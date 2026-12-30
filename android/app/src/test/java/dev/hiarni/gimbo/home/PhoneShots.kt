package dev.hiarni.gimbo.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import org.junit.Rule
import org.junit.Test
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.roundToInt

// README-Bild (docs/handy.png, docs/en/handy.png): Startbildschirm, Schublade, Ordner, Einstellungen, Schubladen-Designs.
// Schreibt nur bei ./gradlew :app:recordPaparazziDebug.
/** Beispiel-Apps, Hintergrund und Bausteine für alle README-Bilder. */
abstract class ReadmeShots {
    protected val shots = LinkedHashMap<String, BufferedImage>()

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = object : SnapshotHandler {
            override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int) = object : SnapshotHandler.FrameHandler {
                override fun handle(image: BufferedImage) { shots[snapshot.name!!] = image }
                override fun close() = Unit
            }
            override fun close() = Unit
        },
    )

    /** Beispiel-Apps ohne echte Marken: Name und Farbe. */
    protected class Demo(val de: String, val en: String, val color: Int)

    protected val demo = listOf(
        Demo("Telefon", "Phone", 0x3DDCB4), Demo("Nachrichten", "Messages", 0x4F8CFF), Demo("Browser", "Browser", 0xFF8A4C),
        Demo("Kamera", "Camera", 0x5A6378), Demo("Fotos", "Photos", 0xF25F8A), Demo("Kalender", "Calendar", 0x4F8CFF),
        Demo("Wetter", "Weather", 0x58B4FF), Demo("Notizen", "Notes", 0xFFC24C), Demo("Musik", "Music", 0xE9505F),
        Demo("Karten", "Maps", 0x2BB673), Demo("Mail", "Mail", 0x3F7BEF), Demo("Podcasts", "Podcasts", 0x9B59D9),
        Demo("Dateien", "Files", 0x4F8CFF), Demo("Uhr", "Clock", 0x22283A), Demo("Rechner", "Calculator", 0x3A4256),
        Demo("Rekorder", "Recorder", 0xE9505F), Demo("Kontakte", "Contacts", 0x2E9BF0), Demo("Einstellungen", "Settings", 0x5A6378),
        Demo("Bücher", "Books", 0xF08A3C), Demo("Fitness", "Fitness", 0x3DDCB4), Demo("Gimbo Air", "Gimbo Air", 0x7B6CFF),
        Demo("Gimbo Home", "Gimbo Home", 0x6E7BFF), Demo("Banking", "Banking", 0x1F9D8B), Demo("Spiele", "Games", 0xB45CFF),
        Demo("Taschenlampe", "Torch", 0xFFB020), Demo("Übersetzer", "Translate", 0x4F8CFF), Demo("Videos", "Videos", 0xE9505F),
        Demo("Wecker", "Alarm", 0xF0A040), Demo("Zug", "Trains", 0xD94848), Demo("Radio", "Radio", 0x9B59D9),
        Demo("Scanner", "Scanner", 0x2BB673), Demo("Sprachmemos", "Voice memos", 0xE9505F), Demo("Aufgaben", "Tasks", 0x4F8CFF),
        Demo("Zeitung", "News", 0x3A4256),
    )

    /** Zeichen der eigenen Symbolstile zu [demo], in derselben Reihenfolge. */
    private val demoSymbols = ("phone sms browser camera photos calendar weather notes music maps mail podcast files clock calc recorder contacts settings book fitness " +
        "wifi gimbo bank games torch translate video/violet clock/sand train radio scan recorder/violet tasks news").split(' ')

    protected fun pkg(i: Int) = "demo.app$i"
    protected fun cls(i: Int) = "demo.app$i.Main"

    /** Rundes Beispielsymbol mit Verlauf und Zeichen, so groß wie angefragt. */
    private fun icon(d: Demo, px: Int): dev.hiarni.gimbo.home.Icon {
        val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        // Etwas gedämpft (30 % Schiefer), damit das Bild ruhig wirkt wie die App selbst
        val mix = { c: Int, sh: Int -> ((c shr sh and 0xFF) * 0.7f + (0x5A6378 shr sh and 0xFF) * 0.3f).toInt() shl sh }
        val base = (0xFF000000.toInt()) or mix(d.color, 16) or mix(d.color, 8) or mix(d.color, 0)
        val light = android.graphics.Color.rgb(
            (android.graphics.Color.red(base) + 36).coerceAtMost(255), (android.graphics.Color.green(base) + 36).coerceAtMost(255),
            (android.graphics.Color.blue(base) + 36).coerceAtMost(255),
        )
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), light, base, android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawCircle(px / 2f, px / 2f, px / 2f, paint)
        // Das gezeichnete Zeichen der App in Weiß: vorn deckend, die hintere Ebene zarter
        val n = (px * 0.62f).roundToInt()
        val mark = GimboIcons.render(android.graphics.drawable.ColorDrawable(0), n, "circle", IconStyle.FLOAT, "${pkg(demo.indexOf(d))}/x")
        val all = IntArray(n * n)
        mark.getPixels(all, 0, n, 0, 0, n, n)
        val lum = { p: Int -> ((p shr 16 and 0xFF) * 3 + (p shr 8 and 0xFF) * 6 + (p and 0xFF)) / 10 }
        val on = all.filter { it ushr 24 > 200 }.map(lum)
        val lo = on.min(); val hi = maxOf(on.max(), lo + 1)
        for (k in all.indices) all[k] = ((all[k] ushr 24) * (0.26f + 0.74f * ((lum(all[k]) - lo) / (hi - lo).toFloat()).coerceIn(0f, 1f))).toInt() shl 24 or 0xFFFFFF
        mark.setPixels(all, 0, n, 0, 0, n, n)
        c.drawBitmap(mark, (px - n) / 2f, (px - n) / 2f, null)
        return Icon(bmp.asImageBitmap(), base)
    }

    /** Auch die übrigen eigenen Stile anwenden (Karten); die Seite „Symbole“ braucht dafür die Originale. */
    protected var styled = false

    private val OWN = Regex("""\|(look:[^|]+(?:\|[^|]+\|[^|]+\|\d+)?)\|\d+$""")

    protected fun setup(locale: Locale) {
        Locale.setDefault(locale)
        val en = locale.language == "en"
        val user = android.os.Process.myUserHandle()
        Apps.list.value = demo.mapIndexed { i, d -> AppInfo(pkg(i), cls(i), user, 0, if (en) d.en else d.de, false) }
            .sortedBy { it.label.lowercase() }
        (GimboIcons.apps as MutableMap<String, String>).putAll(demoSymbols.mapIndexed { i, k -> pkg(i) to k })
        Icons.preview = { key ->
            // "app|demo.app7/demo.app7.Main#0|154"
            val i = key.substringAfter("demo.app").substringBefore('/').toIntOrNull()
            val px = key.substringAfterLast('|').toIntOrNull()
            // Eigenes Aussehen dieser App: an dieser Stelle (steht im Schlüssel) oder überall
            val look = (OWN.find(key)?.groupValues?.get(1) ?: Store.settings.value.icons["${i?.let(::pkg)}/${i?.let(::cls)}#0"])?.let(IconLook::parse)
            val base = if (IconStyle.FLOAT_DEEP in key) IconStyle.FLOAT_DEEP else Store.settings.value.iconPack
            val style = look?.style(base) ?: base
            val shape = look?.shape ?: Store.settings.value.shape
            if (i == null || px == null) null
            // Vorschauen („Symbole“) zeichnen ihren Stil selbst und brauchen das Original
            else if (style != IconStyle.FLOAT_DEEP && (style.isEmpty() || !styled)) icon(demo[i], px)
            else if (style !in listOf(IconStyle.DUSK, IconStyle.FLOAT, IconStyle.FLOAT_DEEP)) IconStyle.render(android.graphics.drawable.BitmapDrawable(null as android.content.res.Resources?, icon(demo[i], px).bitmap.asAndroidBitmap()),
                px, shape, style, Icons.dark, "${pkg(i)}/${cls(i)}").let { Icon(it.asImageBitmap(), Icons.dominant(it)) }
            else IconStyle.render(android.graphics.drawable.ColorDrawable(0), px, shape, style, Icons.dark, "${pkg(i)}/${cls(i)}", look?.ground).let { Icon(it.asImageBitmap(), Icons.dominant(it)) }
        }
        val app = { i: Int, c: Long, x: Int, y: Int -> Item(100L + i, Kind.APP, c, 0, x, y, pkg = pkg(i), cls = cls(i)) }
        Store.items.value = listOf(
            // Dock wie beim ersten Start: Telefon, Nachrichten, App-Schublade, Browser, Kamera
            app(0, DOCK, 0, 0), app(1, DOCK, 1, 0), Item(2, Kind.ACTION, DOCK, 0, 2, 0, shortcut = Action.DRAWER), app(2, DOCK, 3, 0), app(3, DOCK, 4, 0),
            app(5, DESKTOP, 0, 4), app(6, DESKTOP, 1, 4), app(7, DESKTOP, 2, 4), app(10, DESKTOP, 3, 4),
            Item(1, Kind.FOLDER, DESKTOP, 0, 4, 4, label = if (en) "Tools" else "Werkzeuge"),
            app(12, 1, 0, 0), app(13, 1, 1, 0), app(14, 1, 2, 0), app(15, 1, 3, 0), app(24, 1, 4, 0), app(30, 1, 5, 0),
            app(8, DESKTOP, 0, 5), app(9, DESKTOP, 1, 5), app(11, DESKTOP, 2, 5), app(4, DESKTOP, 3, 5),
            Item(3, Kind.ACTION, DESKTOP, 0, 4, 5, shortcut = Action.SETTINGS),
        )
        Store.settings.value = Settings(onboarded = true)
        Usage.data.value = mapOf(Apps.list.value.first { it.pkg == pkg(8) }.key to (9 to 3L), Apps.list.value.first { it.pkg == pkg(10) }.key to (7 to 2L),
            Apps.list.value.first { it.pkg == pkg(6) }.key to (5 to 1L), Apps.list.value.first { it.pkg == pkg(1) }.key to (4 to 4L), Apps.list.value.first { it.pkg == pkg(20) }.key to (2 to 0L))
        Badges.counts.value = mapOf(Badges.key(pkg(1), 0) to 3, Badges.key(pkg(10), 0) to 12, Badges.key(pkg(15), 0) to 1)
    }

    protected val Wallpaper = Brush.linearGradient(
        listOf(Color(0xFF1A1F4A), Color(0xFF3B2F7A), Color(0xFF1F6F8B)),
        start = androidx.compose.ui.geometry.Offset(0f, 0f), end = androidx.compose.ui.geometry.Offset(900f, 2300f),
    )

    /** Nachgebaute Statusleiste (Paparazzis eigene ist schwarz und halbiert die Auflösung). */
    @Composable
    protected fun StatusBar(c: Color) {
        Row(Modifier.fillMaxWidth().height(38.dp).padding(start = 36.dp, end = 34.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("9:41", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c, modifier = Modifier.weight(1f))
            Icon(Wifi, null, tint = c, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Icon(Battery, null, tint = c, modifier = Modifier.size(15.dp))
        }
    }

    @Composable
    protected fun GestureBar(c: Color) {
        Box(Modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(108.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.copy(alpha = 0.7f)))
        }
    }

    private fun path(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black)).build()

    private val Wifi = path("M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z")
    private val Battery = path("M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4z")
}

/** docs/handy.png und docs/en/handy.png: sechs Handys nebeneinander. */
class PhoneShots : ReadmeShots() {
    @Test fun deutsch() = shoot(Locale.GERMAN, "handy.png")

    @Test fun english() = shoot(Locale.ENGLISH, "en/handy.png")

    private fun shoot(locale: Locale, file: String) {
        setup(locale)
        paparazzi.snapshot("1") { Home() }
        val groups = listOf((if (Locale.getDefault().language == "en") "Games" else "Spiele") to setOf(Apps.list.value.first { it.pkg == pkg(23) }.key),
            (if (Locale.getDefault().language == "en") "Work" else "Arbeit") to setOf(Apps.list.value.first { it.pkg == pkg(10) }.key))
        Store.settings.value = Settings(onboarded = true, theme = "dark", drawerRecent = true, groups = groups)
        paparazzi.snapshot("2") {
            val state = HomeState().apply { drawer = 1f }
            state.geo.width = 1080f; state.geo.cellW = 216f; state.geo.cellH = 330f
            Box(Modifier.fillMaxSize().background(Wallpaper)) {
                HomeTheme(dark = true) {
                    Column(Modifier.fillMaxSize()) {
                        Spacer(Modifier.height(38.dp))
                        Box(Modifier.weight(1f)) { Drawer(state, rememberCoroutineScope()) }
                    }
                }
                StatusBar(Color.White)
            }
        }
        // Suche: Treffer in Abschnitten, Suchwort hervorgehoben, Filter-Knopf im Suchfeld
        val word = if (locale.language == "en") "la" else "sp"
        paparazzi.snapshot("2s") {
            val state = HomeState().apply { drawer = 1f; query = word }
            state.geo.width = 1080f; state.geo.cellW = 216f; state.geo.cellH = 330f
            Box(Modifier.fillMaxSize().background(Wallpaper)) {
                HomeTheme(dark = true) {
                    Column(Modifier.fillMaxSize()) {
                        Spacer(Modifier.height(38.dp))
                        Box(Modifier.weight(1f)) { Drawer(state, rememberCoroutineScope()) }
                    }
                }
                StatusBar(Color.White)
            }
        }
        Store.settings.value = Settings(onboarded = true)
        paparazzi.snapshot("3") {
            val state = HomeState().apply { folder = 1 }
            state.geo.cellW = 216f
            Box(Modifier.fillMaxSize()) {
                Home()
                FolderView(state, rememberCoroutineScope())
            }
        }
        paparazzi.snapshot("4") {
            HomeTheme(dark = false) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    Column(Modifier.fillMaxSize()) {
                        Spacer(Modifier.height(30.dp))
                        // Leerer Empfänger für Activity-Ergebnisse (gibt es in der Vorschau nicht)
                        val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
                            override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
                                override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
                            }
                        }
                        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) {
                            Box(Modifier.weight(1f)) { SettingsUi("main", 0, isHome = true) {} }
                        }
                    }
                    StatusBar(Color(0xFF1B2030))
                }
            }
        }
        // Die Vorschau-Symbole laden sonst nebenher und fehlen im Bild: vorher in den Speicher legen
        Icons.setDark(false)
        val dock = Store.items.value.filter { it.kind == Kind.APP && it.inDock }.sortedBy { it.x }
            .mapNotNull { i -> Apps.list.value.firstOrNull { it.pkg == i.pkg && it.cls == i.cls } }
        val px = (40 * paparazzi.context.resources.displayMetrics.density).roundToInt()
        kotlinx.coroutines.runBlocking {
            for (id in (listOf("") + IconStyle.ALL).map { IconStyle.onLight(it, true) }) for (a in (dock + Apps.list.value).distinctBy { it.key }.take(5))
                Icons.previewWith(id, a.pkg, a.cls, a.serial, px)
        }
        run { paparazzi.snapshot("5") {
            HomeTheme(dark = false) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    Column(Modifier.fillMaxSize()) {
                        Spacer(Modifier.height(30.dp))
                        val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
                            override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
                                override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
                            }
                        }
                        androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) {
                            Box(Modifier.weight(1f)) { SettingsUi("icons", 0, isHome = true) {} }
                        }
                    }
                    StatusBar(Color(0xFF1B2030))
                }
            }
        } }
        Icons.preview = null
        Usage.data.value = emptyMap()
        if (!System.getProperty("paparazzi.test.record").toBoolean()) return
        val docs = File(System.getProperty("gimbo.docs") ?: return)
        val out = File(docs, file).apply { parentFile!!.mkdirs() }
        ImageIO.write(combine(shots.values.toList()), "PNG", out)
        println("Screenshot geschrieben: $out")
    }

    /** Startbildschirm mit denselben Bausteinen wie die App (Symbol, Marke, Ordner, Dock), nur ohne Gesten. */
    @Composable
    private fun Home() {
        val items = Store.items.value
        val density = LocalDensity.current.density
        val cols = 5
        val cellW = 1080f / density / cols
        val dp = minOf(cellW * 0.64f, 64f)
        val spec = IconSpec(dp.dp, (dp * density).roundToInt())
        Box(Modifier.fillMaxSize().background(Wallpaper)) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(38.dp))
                Spacer(Modifier.weight(1f))
                // Frei platzierte Suchleiste mit eigenen Knöpfen
                SearchBarFace(SearchLook("glass", "round", listOf(Action.CALENDAR, Action.STORE, Action.ASSISTANT), true),
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp), height = 48.dp)
                for (y in 4..5) Row(Modifier.fillMaxWidth().height(96.dp)) {
                    for (x in 0 until cols) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        items.firstOrNull { it.onDesktop && it.x == x && it.y == y }?.let { ItemFace(it, items, spec, true, Modifier.fillMaxSize()) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
                    repeat(2) { i ->
                        Box(Modifier.padding(horizontal = 3.dp).size(if (i == 0) 7.dp else 6.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = if (i == 0) 0.95f else 0.45f)))
                    }
                }
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp).fillMaxWidth().height(spec.dp + 24.dp).clip(RoundedCornerShape(28.dp))
                        .background(Color.White.copy(alpha = 0.16f)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (slot in 0 until 5) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        items.firstOrNull { it.inDock && it.x == slot }?.let { ItemFace(it, items, spec, false) }
                    }
                }
                GestureBar(Color.White)
            }
            StatusBar(Color.White)
        }
    }

    // Fünf Handys nebeneinander auf dunklem Grund mit runden Ecken
    private fun combine(images: List<BufferedImage>): BufferedImage {
        val w = images[0].width
        val h = images[0].height
        val gap = 96
        val pad = 112
        val result = BufferedImage(pad * 2 + images.size * w + (images.size - 1) * gap, pad * 2 + h, BufferedImage.TYPE_INT_ARGB)
        val g = result.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.color = java.awt.Color(0x0C, 0x0F, 0x27)
        g.fillRoundRect(0, 0, result.width, result.height, 128, 128)
        images.forEachIndexed { i, img ->
            val x = pad + i * (w + gap)
            val shape = RoundRectangle2D.Float(x.toFloat(), pad.toFloat(), w.toFloat(), h.toFloat(), 88f, 88f)
            g.clip = shape
            g.drawImage(img, x, pad, w, h, null)
            g.clip = null
            g.color = java.awt.Color(255, 255, 255, 40)
            g.draw(shape)
        }
        g.dispose()
        return result
    }
}
