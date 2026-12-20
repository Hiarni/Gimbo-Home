package dev.hiarni.gimbo.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Fertiges Symbol: Bild in Zielgröße, Hauptfarbe (für die Marke) und bei Verknüpfungen der Name. */
class Icon(val bitmap: ImageBitmap, val color: Int, val label: String? = null)

/**
 * Symbole werden einmal in der benötigten Größe gerendert (Icon-Paket, Form, Arbeitsprofil-Abzeichen) und im Speicher
 * gehalten. Laden nur im Hintergrund, höchstens 4 gleichzeitig, damit das Scrollen der Schublade flüssig bleibt.
 */
object Icons {
    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    @OptIn(ExperimentalCoroutinesApi::class)
    private val loader = Dispatchers.IO.limitedParallelism(4)
    private val cache = object : LruCache<String, Icon>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Icon) = value.bitmap.width * value.bitmap.height * 4 / 1024
    }
    @Volatile private var pack: IconPacks.Pack? = null
    @Volatile private var packFor: String? = null

    /** Steigt bei jeder Änderung an Symbolen: angezeigte Symbole laden dann neu (meist aus dem Speicher). */
    val generation = androidx.compose.runtime.mutableIntStateOf(0)

    fun init(ctx: Context) { app = ctx.applicationContext }

    // ---------------------------------------------------------------- Speicher auf dem Gerät (schneller Kaltstart)

    /** Fertige Symbole als PNG: nach einem Neustart ist die Schublade sofort voll, statt jedes Symbol neu zu rendern. */
    private val disk by lazy { java.io.File(app.cacheDir, "icons").apply { mkdirs() } }

    private fun diskName(key: String, stamp: Long): String {
        val s = Store.settings.value
        val raw = "$key|${s.shape}|${s.iconPack}|${s.icons[key.substringAfter('|').substringBeforeLast('|')]}|$stamp"
        val md = java.security.MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return md.joinToString("") { "%02x".format(it) } + ".png"
    }

    private fun fromDisk(name: String): Icon? = runCatching {
        val f = java.io.File(disk, name)
        if (!f.exists()) return null
        val b = android.graphics.BitmapFactory.decodeFile(f.path) ?: return null
        Icon(b.asImageBitmap(), dominant(b))
    }.getOrNull()

    private fun toDisk(name: String, icon: Icon) = runCatching {
        val f = java.io.File(disk, name)
        val tmp = java.io.File(disk, "$name.tmp")
        tmp.outputStream().use { icon.bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(f)
        // Höchstens 1500 Dateien: die ältesten gehen (nur jedes 50. Mal nachzählen, nicht bei jedem Symbol)
        if (diskWrites.incrementAndGet() % 50 != 1) return@runCatching
        val all = disk.listFiles()
        if (all != null && all.size > 1500) all.sortedBy { it.lastModified() }.take(all.size - 1200).forEach { it.delete() }
    }

    private val diskWrites = java.util.concurrent.atomic.AtomicInteger()

    private fun clearDisk() = kotlin.concurrent.thread(name = "gimbo-icons") { disk.listFiles()?.forEach { it.delete() } }

    // ---------------------------------------------------------------- Eigene Symbole

    /** Ordner für eigene Bilder (Datei-Symbole). */
    val customDir by lazy { java.io.File(app.filesDir, "icons").apply { mkdirs() } }

    /** Eigenes Symbol laden: aus einem Icon-Paket oder einer Datei, unverändert (nur auf Zielgröße). */
    suspend fun custom(spec: String, px: Int): Icon? {
        val key = "cu|$spec|$px"
        cache.get(key)?.let { return it }
        return withContext(loader) { cache.get(key) ?: runCatching { renderCustom(spec, px) }.getOrNull()?.also { cache.put(key, it) } }
    }

    private fun renderCustom(spec: String, px: Int): Icon? {
        if (!CustomIcon.valid(spec)) return null
        val d: Drawable = when {
            spec.startsWith("glyph:") -> {
                val b = Glyphs.render(spec, px, Store.settings.value.shape) ?: return null
                return Icon(b.asImageBitmap(), dominant(b))
            }
            // Ohne eigenes Symbol jener App rendern, sonst könnten zwei Apps einander im Kreis verweisen
            spec.startsWith("app:") -> {
                val (pkg, cls) = spec.removePrefix("app:").split('/')
                return renderApp(pkg, cls, Apps.serial(Apps.myUser), px, custom = false)
            }
            spec.startsWith("pack:") -> {
                val (pkg, name) = spec.removePrefix("pack:").split(':')
                IconPacks.drawableByName(app, pkg, name) ?: return null
            }
            else -> {
                val f = java.io.File(customDir, spec.removePrefix("file:"))
                BitmapDrawable(app.resources, android.graphics.BitmapFactory.decodeFile(f.path) ?: return null)
            }
        }
        val bmp = plain(d, px)
        return Icon(bmp.asImageBitmap(), dominant(bmp))
    }

    /** Nur für die README-Bilder in den Tests: liefert Beispielsymbole zum Schlüssel, ohne Paketverwaltung. */
    internal var preview: ((String) -> Icon?)? = null

    fun cached(key: String): Icon? = cache.get(key) ?: preview?.invoke(key)?.also { cache.put(key, it) }

    /** Nach Wechsel von Icon-Paket, Form oder Größe alles neu rendern. */
    fun clear() { cache.evictAll(); packFor = null; clearDisk(); generation.intValue++ }

    /** Nach dem Ändern eines einzelnen Symbols: nur dessen Einträge neu (Speicher und Datei sind am Schlüssel erkennbar). */
    fun refresh() { cache.evictAll(); generation.intValue++ }

    fun trim() = cache.trimToSize(cache.maxSize() / 2)

    fun forget(pkg: String) {
        // Das gewählte Icon-Paket selbst wurde aktualisiert oder entfernt: alle Symbole neu (Speicher und Platte)
        if (pkg.isNotEmpty() && pkg == Store.settings.value.iconPack) { clear(); return }
        // Auch alles, was das Symbol dieser App nur übernommen hat („app:…“)
        val borrowers = Store.settings.value.icons.filterValues { it.startsWith("app:$pkg/") }.keys
        cache.snapshot().keys.filter { k ->
            k.contains("|$pkg/") || k.startsWith("sc|$pkg|") || k.contains("app:$pkg/") || borrowers.any { b -> k.startsWith("app|$b|") }
        }.forEach { cache.remove(it) }
        generation.intValue++
    }

    fun appKey(pkg: String, cls: String, serial: Long, px: Int) = "app|$pkg/$cls#$serial|$px"
    fun shortcutKey(pkg: String, id: String, serial: Long, px: Int) = "sc|$pkg|$id#$serial|$px"

    suspend fun app(pkg: String, cls: String, serial: Long, px: Int): Icon? {
        val key = appKey(pkg, cls, serial, px)
        cache.get(key)?.let { return it }
        return withContext(loader) {
            cache.get(key) ?: run {
                val stamp = Apps.stamp("$pkg/$cls#$serial")
                val name = diskName(key, stamp)
                // Symbol einer anderen App: nicht auf die Platte, es hängt an jener App (Installation, Update)
                val borrowed = Store.settings.value.icons["$pkg/$cls#$serial"]?.startsWith("app:") == true
                fromDisk(name) ?: runCatching { renderApp(pkg, cls, serial, px) }.getOrNull()?.also { if (stamp != 0L && !borrowed) toDisk(name, it) }
            }?.also { cache.put(key, it) }
        }
    }

    suspend fun shortcut(pkg: String, id: String, serial: Long, px: Int): Icon? {
        val key = shortcutKey(pkg, id, serial, px)
        cache.get(key)?.let { return it }
        return withContext(loader) {
            cache.get(key) ?: runCatching {
                val info = Apps.pinned(pkg, id, serial) ?: return@runCatching null
                val d = Apps.la.getShortcutIconDrawable(info, app.resources.displayMetrics.densityDpi)
                    ?: Apps.list.value.firstOrNull { it.pkg == pkg }?.let { Apps.info(it.key)?.getIcon(0) } ?: return@runCatching null
                val bmp = shaped(d, px, Store.settings.value.shape)
                Icon(bmp.asImageBitmap(), dominant(bmp), (info.shortLabel ?: info.longLabel)?.toString())
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    private fun renderApp(pkg: String, cls: String, serial: Long, px: Int, custom: Boolean = true): Icon? {
        val s = Store.settings.value
        // Nach einem Paketwechsel lädt nur ein Thread das Paket, die anderen warten darauf
        if (packFor != s.iconPack) synchronized(this) {
            if (packFor != s.iconPack) { pack = if (s.iconPack.isEmpty()) null else IconPacks.load(app, s.iconPack); packFor = s.iconPack }
        }
        val info = Apps.info("$pkg/$cls#$serial")
        val user = Apps.user(serial)
        if (custom) s.icons["$pkg/$cls#$serial"]?.let { spec -> renderCustom(spec, px)?.let { return it } }
        val fromPack = pack?.drawable("$pkg/$cls")
        val d = fromPack ?: info?.getIcon(app.resources.displayMetrics.densityDpi) ?: return null
        var bmp = if (fromPack != null) plain(fromPack, px) else shaped(d, px, s.shape)
        // Arbeitsprofil: Koffer-Abzeichen vom System
        if (user != null && user != Apps.myUser) {
            val badged = app.packageManager.getUserBadgedIcon(BitmapDrawable(app.resources, bmp), user)
            bmp = plain(badged, px)
        }
        return Icon(bmp.asImageBitmap(), dominant(bmp))
    }

    private fun plain(d: Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, px)
        d.draw(Canvas(b))
        return b
    }

    /** Adaptive Symbole in die gewählte Form schneiden; alte (nicht adaptive) bei eigener Form auf eine weiße Fläche setzen. */
    fun shaped(d: Drawable, px: Int, shape: String): Bitmap {
        if (shape == "system") return plain(d, px)
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val path = shapePath(shape, px.toFloat())
        c.save()
        c.clipPath(path)
        if (d is AdaptiveIconDrawable) {
            // Die Ebenen sind 108 dp groß, sichtbar sind die inneren 72 dp: um ein Viertel über den Rand hinaus zeichnen
            val o = px / 4
            d.background?.apply { setBounds(-o, -o, px + o, px + o); draw(c) }
            d.foreground?.apply { setBounds(-o, -o, px + o, px + o); draw(c) }
        } else {
            c.drawColor(Color.WHITE)
            val m = (px * 0.16f).toInt()
            d.setBounds(m, m, px - m, px - m)
            d.draw(c)
        }
        c.restore()
        return b
    }

    fun shapePath(shape: String, s: Float): Path = Path().apply {
        when (shape) {
            "circle" -> addCircle(s / 2, s / 2, s / 2, Path.Direction.CW)
            "rounded" -> addRoundRect(0f, 0f, s, s, s * 0.24f, s * 0.24f, Path.Direction.CW)
            "square" -> addRoundRect(0f, 0f, s, s, s * 0.08f, s * 0.08f, Path.Direction.CW)
            else -> { // Squircle: Superellipse |x|^4 + |y|^4 = 1
                val r = s / 2
                for (i in 0..96) {
                    val a = 2 * Math.PI * i / 96
                    val x = r + r * sign(cos(a)) * abs(cos(a)).pow(0.5)
                    val y = r + r * sign(sin(a)) * abs(sin(a)).pow(0.5)
                    if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
                }
                close()
            }
        }
    }

    private fun sign(v: Double) = if (v < 0) -1.0 else 1.0

    /** Kräftigste Farbe des Symbols (für den Markenpunkt wie bei Pixel); zu helle Farben ersetzt der Akzent. */
    private fun dominant(b: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(b, 12, 12, true)
        var best = 0
        var bestScore = -1f
        val hsv = FloatArray(3)
        for (y in 0 until 12) for (x in 0 until 12) {
            val p = small.getPixel(x, y)
            if (Color.alpha(p) < 200) continue
            Color.colorToHSV(p, hsv)
            val score = hsv[1] * (0.3f + hsv[2])
            if (score > bestScore) { bestScore = score; best = p }
        }
        if (small != b) small.recycle()
        Color.colorToHSV(best, hsv)
        if (bestScore < 0.15f || hsv[2] > 0.95f && hsv[1] < 0.3f) return 0xFF4F8CFF.toInt()
        hsv[2] = hsv[2].coerceIn(0.45f, 0.85f)
        hsv[1] = hsv[1].coerceAtLeast(0.45f)
        return Color.HSVToColor(hsv)
    }
}

/** Icon-Pakete im verbreiteten Format (ADW/Nova/GO): res/xml/appfilter.xml oder assets/appfilter.xml. */
object IconPacks {
    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME", "org.adw.ActivityStarter.THEMES",
    )

    /** Installierte Pakete: Paketname zu Anzeigename. */
    fun installed(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return ACTIONS.flatMap { a -> runCatching { pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }.getOrDefault(emptyList()) }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    }

    class Pack(private val res: Resources, private val pkg: String, private val map: Map<String, String>) {
        val size get() = map.size
        /** Alle Bildnamen des Pakets (für die Auswahl eines eigenen Symbols), sortiert. */
        val names: List<String> get() = map.values.distinct().sorted()
        fun drawable(component: String): Drawable? {
            val name = map[component] ?: return null
            @Suppress("DiscouragedApi")
            val id = res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: return null
            return runCatching { res.getDrawable(id, null) }.getOrNull()
        }
    }

    fun drawableByName(ctx: Context, pkg: String, name: String): Drawable? = runCatching {
        val res = ctx.packageManager.getResourcesForApplication(pkg)
        @Suppress("DiscouragedApi")
        val id = res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: return null
        res.getDrawable(id, null)
    }.getOrNull()

    fun load(ctx: Context, pkg: String): Pack? = runCatching {
        val res = ctx.packageManager.getResourcesForApplication(pkg)
        @Suppress("DiscouragedApi")
        val xmlId = res.getIdentifier("appfilter", "xml", pkg)
        if (xmlId != 0) res.getXml(xmlId).use { Pack(res, pkg, parse(it)) }
        else ctx.createPackageContext(pkg, 0).assets.open("appfilter.xml").use { stream ->
            Pack(res, pkg, parse(android.util.Xml.newPullParser().apply { setInput(stream, "UTF-8") }))
        }
    }.getOrNull()

    /** appfilter.xml lesen: höchstens 20000 Einträge (fremde Datei). */
    private fun parse(parser: XmlPullParser): Map<String, String> {
        val map = HashMap<String, String>()
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT && map.size < 20000) {
            if (ev == XmlPullParser.START_TAG && parser.name == "item") {
                val c = component(parser.getAttributeValue(null, "component"))
                val d = parser.getAttributeValue(null, "drawable")
                if (c != null && !d.isNullOrBlank()) map.putIfAbsent(c, d)
            }
            ev = parser.next()
        }
        return map
    }

    /** „ComponentInfo{paket/.Klasse}“ zu „paket/paket.Klasse“; Unbrauchbares zu null. */
    fun component(raw: String?): String? {
        val s = raw?.trim()?.removePrefix("ComponentInfo{")?.removeSuffix("}") ?: return null
        val slash = s.indexOf('/')
        if (slash <= 0 || slash == s.length - 1) return null
        val pkg = s.substring(0, slash)
        val cls = s.substring(slash + 1).let { if (it.startsWith(".")) pkg + it else it }
        return "$pkg/$cls"
    }
}
