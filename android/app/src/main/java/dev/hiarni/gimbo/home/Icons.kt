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
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toDrawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Bild in Zielgröße, Hauptfarbe für die Marke, Name nur bei Verknüpfungen. */
class Icon(val bitmap: ImageBitmap, val color: Int, val label: String? = null)

/** Einmal in Zielgröße rendern und behalten; laden nur im Hintergrund, höchstens 4 gleichzeitig (flüssiges Scrollen). */
object Icons {
    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    @OptIn(ExperimentalCoroutinesApi::class)
    private val loader = Dispatchers.IO.limitedParallelism(4)
    private val cache = object : LruCache<String, Icon>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Icon) = value.bitmap.width * value.bitmap.height * 4 / 1024
    }
    /** Geladene Icon-Pakete; die gerade benutzten werden nie verdrängt, sonst läse die Symbol-Seite sie immer wieder neu. */
    private val packs = object : LinkedHashMap<String, Lazy<IconPacks.Pack?>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lazy<IconPacks.Pack?>>): Boolean {
            if (size <= 6) return false
            val s = Store.settings.value
            val used = setOf(s.iconPack, s.dockIcons, s.folderIcons)
            if (eldest.key !in used) return true
            // Das älteste ist in Gebrauch: stattdessen das älteste unbenutzte verdrängen (sonst wüchse der Speicher ohne Ende)
            keys.firstOrNull { it !in used }?.let { remove(it) }
            return false
        }
    }

    /** Die Sperre gilt nur dem Nachschlagen; geladen wird im Lazy, andere Threads warten nur auf dieses Paket. */
    private fun packOf(id: String): IconPacks.Pack? {
        if (id.isEmpty() || IconStyle.builtIn(id)) return null
        return synchronized(packs) { packs.getOrPut(id) { lazy { IconPacks.load(app, id) } } }.value
    }

    private fun loadedPack(id: String): IconPacks.Pack? = synchronized(packs) { packs[id] }?.takeIf { it.isInitialized() }?.value

    /** Hell oder dunkel: Einfarbig und Pastell richten sich danach. */
    @Volatile var dark = false
        private set

    fun setDark(d: Boolean) {
        if (d == dark) return
        dark = d
        Store.settings.value.let { s -> if (IconStyle.themed(s.iconPack) || IconStyle.themed(s.dockIcons) || IconStyle.themed(s.folderIcons)) refresh() }
    }

    @Volatile private var day = -1

    /** Bei Tageswechsel die Kalendersymbole des Pakets neu (sie stehen nicht auf der Platte). */
    fun checkDay() {
        val d = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
        val s = Store.settings.value
        if (day != -1 && d != day && listOf(s.iconPack, s.dockIcons, s.folderIcons).any { loadedPack(it)?.hasCalendars == true }) refresh()
        day = d
        // „Wie System“: hat der Nutzer die Symbolform im System geändert, alle App-Symbole neu zeichnen. Nur dann die Maske ausmessen
        // (bei jeder Rückkehr auf dem Hauptthread); bei anderer Form vergessen, ein Wechsel der Form zeichnet ohnehin neu
        if (s.shape != "system") { mask = ""; return }
        val m = maskPrint()
        if (mask.isNotEmpty() && m != mask) refresh()
        mask = m
    }

    /** Fingerabdruck der Symbolmaske des Systems (Länge und Fläche des Umrisses). */
    @Volatile private var mask = ""
    private fun maskPrint(): String = runCatching {
        val p = shapePath("system", 100f)
        val b = android.graphics.RectF().also { p.computeBounds(it, true) }
        "%.1f|%.1f|%.1f".format(java.util.Locale.ROOT, android.graphics.PathMeasure(p, true).length, b.width(), b.height())
    }.getOrDefault("")

    /** Steigt bei jeder Änderung an Symbolen: angezeigte Symbole laden dann neu (meist aus dem Speicher). */
    val generation = androidx.compose.runtime.mutableIntStateOf(0)

    /** Stand je Paket: ein Update einer App lädt nur deren Symbole neu, nicht alle (wie [generation] für alles). */
    private val versions = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    fun version(pkg: String) = versions[pkg] ?: 0

    fun init(ctx: Context) { app = ctx.applicationContext }

    /** Fertige Symbole als PNG, damit die Schublade nach einem Neustart sofort voll ist. */
    private val disk by lazy { java.io.File(app.cacheDir, "icons").apply { mkdirs() } }

    /** Bei jeder Änderung an der Darstellung erhöhen, sonst zeigt die Platte nach dem Update alte Bilder. */
    private const val RENDER = 10 // 10: fehlerhafte Zeichen neu, Logo auf Scheibe bleibt sichtbar

    private fun diskName(key: String, app: String, stamp: Long, id: String, dk: Boolean): String {
        val s = Store.settings.value
        val tone = if (IconStyle.themed(id)) "|$dk|${IconStyle.tone(s)}" else ""
        val own = s.icons[app]
        // Stand der Pakete im Namen: die Dateien überdauern einen Wechsel, ein Update des Pakets soll sie trotzdem ablösen
        val ver = "${packStamp(id)}|${own?.takeIf { it.startsWith("pack:") }?.split(':')?.getOrNull(1)?.let(::packStamp)}"
        // „Wie System“: die Form gehört zum Namen, sonst kämen nach einem Wechsel im System alte Bilder von der Platte
        val shape = if (s.shape == "system") "system:${mask.ifEmpty { maskPrint().also { mask = it } }}" else s.shape
        val raw = "$RENDER|$key|$shape|$id$tone|$own|$stamp|$ver"
        val md = java.security.MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return md.joinToString("") { "%02x".format(it) } + ".png"
    }

    private val packStamps = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun packStamp(id: String): Long = if (id.isEmpty() || IconStyle.builtIn(id)) 0L
        else packStamps.getOrPut(id) { runCatching { app.packageManager.getPackageInfo(id, 0).lastUpdateTime }.getOrDefault(0L) }

    private fun fromDisk(name: String): Icon? = runCatching {
        val f = java.io.File(disk, name)
        if (!f.exists()) return null
        val b = android.graphics.BitmapFactory.decodeFile(f.path) ?: return null
        // Aufräumen geht nach Dateizeit: gebrauchte Symbole auffrischen (höchstens einmal am Tag), damit selten genutzte zuerst gehen
        val now = System.currentTimeMillis()
        if (now - f.lastModified() > 86_400_000L) f.setLastModified(now)
        Icon(b.asImageBitmap(), dominant(b))
    }.getOrNull()

    private fun toDisk(name: String, icon: Icon) = runCatching {
        // „Cache leeren“ in den App-Infos löscht den Ordner, während der Launcher weiterläuft
        if (!disk.isDirectory) disk.mkdirs()
        val f = java.io.File(disk, name)
        val tmp = java.io.File(disk, "$name.tmp")
        // Speicher voll: compress wirft nicht, es meldet nur false; ein halbes Bild bliebe sonst für immer liegen
        val ok = tmp.outputStream().use { icon.bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!ok || !tmp.renameTo(f)) { tmp.delete(); return@runCatching }
        // Höchstens 1500 Dateien: die ältesten gehen (nur jedes 50. Mal nachzählen, nicht bei jedem Symbol)
        if (diskWrites.incrementAndGet() % 50 != 1) return@runCatching
        val all = disk.listFiles()
        if (all != null && all.size > 1500) all.sortedBy { it.lastModified() }.take(all.size - 1200).forEach { it.delete() }
    }

    private val diskWrites = java.util.concurrent.atomic.AtomicInteger()

    private fun clearDisk() = kotlin.concurrent.thread(name = "gimbo-icons") { disk.listFiles()?.forEach { it.delete() } }

    val customDir by lazy { java.io.File(app.filesDir, "icons").apply { mkdirs() } }

    /** Eigenes Symbol unverändert, nur auf Zielgröße. */
    suspend fun custom(spec: String, px: Int, area: String? = null): Icon? {
        val key = customKey(spec, px, area)
        cache.get(key)?.let { return it }
        val ep = epoch.get()
        return withContext(loader) { cache.get(key) ?: runCatching { renderCustom(spec, px, IconStyle.resolve(area, Store.settings.value.iconPack)) }.getOrNull()?.also { keep(key, it, ep) } }
    }

    /** Nur das Symbol einer anderen App hängt vom Stil des Bereichs ab (Dock, Ordner, heller Grund). */
    fun customKey(spec: String, px: Int, area: String?): String = if (area != null && spec.startsWith("app:")) "cu|$spec|$area|$px" else "cu|$spec|$px"

    private fun renderCustom(spec: String, px: Int, id: String = Store.settings.value.iconPack, dk: Boolean = dark): Icon? {
        if (!CustomIcon.valid(spec)) return null
        val d: Drawable = when {
            spec.startsWith("glyph:") -> {
                val b = Glyphs.render(spec, px, Store.settings.value.shape) ?: return null
                return Icon(b.asImageBitmap(), dominant(b))
            }
            // Ohne eigenes Symbol jener App rendern, sonst könnten zwei Apps einander im Kreis verweisen
            spec.startsWith("app:") -> {
                val (pkg, cls) = spec.removePrefix("app:").split('/')
                return renderApp(pkg, cls, Apps.serial(Apps.myUser), px, custom = false, id = id, dk = dk)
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
        val bmp = if (d is AdaptiveIconDrawable) shaped(d, px, Store.settings.value.shape) else plain(d, px)
        return Icon(bmp.asImageBitmap(), dominant(bmp))
    }

    /** Nur für die README-Bilder in den Tests: Beispielsymbole ohne Paketverwaltung. */
    internal var preview: ((String) -> Icon?)? = null

    fun cached(key: String): Icon? = cache.get(key) ?: preview?.invoke(key)?.also { cache.put(key, it) }

    /** Nach Wechsel von Icon-Paket, Form oder Größe alles neu rendern. */
    /** Steigt bei jedem Leeren: ein Bild, das vorher zu zeichnen begann, kommt danach nicht mehr in den Speicher. */
    private val epoch = java.util.concurrent.atomic.AtomicInteger()

    private fun keep(key: String, icon: Icon, ep: Int) { if (epoch.get() == ep) cache.put(key, icon) }

    fun clear() { epoch.incrementAndGet(); cache.evictAll(); clearDisk(); generation.intValue++ }

    /** Nach Änderung eines einzelnen Symbols; die Dateien bleiben, ihr Name enthält das eigene Symbol. */
    fun refresh() { epoch.incrementAndGet(); cache.evictAll(); generation.intValue++ }

    /** Alle Symbole eines Profils aus dem Speicher; was gerade noch lädt, kommt nicht mehr hinein. */
    fun forgetUser(serial: Long) {
        epoch.incrementAndGet()
        cache.snapshot().keys.filter { ofUser(it, serial) }.forEach { cache.remove(it) }
    }

    internal fun ofUser(key: String, serial: Long) = "#$serial|" in key

    fun trim() = cache.trimToSize(cache.maxSize() / 2)

    fun forget(pkg: String) {
        // Was gerade noch lädt, begann vielleicht mit dem alten Stand der App: zeigen ja, merken nein
        epoch.incrementAndGet()
        // Das gewählte Icon-Paket selbst wurde aktualisiert oder entfernt: alle Symbole neu (Speicher und Platte)
        synchronized(packs) { packs.remove(pkg) }
        packStamps.remove(pkg)
        val s = Store.settings.value
        if (pkg.isNotEmpty() && (pkg == s.iconPack || pkg == s.dockIcons || pkg == s.folderIcons)) { clear(); return }
        // Auch alles, was das Symbol dieser App nur übernommen hat („app:…“)
        // und Apps mit einem einzelnen Symbol aus diesem Icon-Paket („pack:<Paket>:…“)
        val borrowed = { v: String? -> v != null && (v.startsWith("app:$pkg/") || v.startsWith("pack:$pkg:")) }
        val borrowers = Store.settings.value.icons.filterValues(borrowed).keys
        // Ebenso eigene Symbole direkt an Ordnern und Verknüpfungen (ihr Bild hält die Ansicht selbst, nicht nur der Speicher)
        val onItems = Store.items.value.any { borrowed(it.icon) }
        cache.snapshot().keys.filter { k ->
            // „pack:<Paket>:“: einzelne Symbole, die aus diesem Icon-Paket gewählt wurden
            k.contains("|$pkg/") || k.startsWith("sc|$pkg|") || k.startsWith("pv|$pkg|") || k.contains("app:$pkg/") || k.contains("pack:$pkg:") || borrowers.any { b -> k.startsWith("app|$b|") }
        }.onEach { cache.remove(it) }.let { removed ->
            // Nichts davon im Speicher und keine App dieses Pakets zu sehen: nichts neu zu zeichnen
            // Auch bei Symbolen, die nur geborgt sind (aus diesem Icon-Paket, das selbst kein Startsymbol hat): ihr Bild kann noch angezeigt sein
            // Nur App- und Verknüpfungssymbole dieses Pakets betroffen: nur diese neu; Geborgtes hängt an anderen Einträgen, dann alles
            val own = { k: String -> k.startsWith("sc|$pkg|") || (k.startsWith("app|") && k.contains("|$pkg/")) }
            if (borrowers.isNotEmpty() || onItems || !removed.all(own)) generation.intValue++
            else if (removed.isNotEmpty() || Apps.list.value.any { it.pkg == pkg }) versions[pkg] = version(pkg) + 1
        }
    }

    /** Nur die Verknüpfungssymbole einer App vergessen (das App-Symbol bleibt, nichts wird neu gezeichnet). */
    fun forgetShortcuts(pkg: String) = cache.snapshot().keys.filter { it.startsWith("sc|$pkg|") }.forEach { cache.remove(it) }

    /** [id] nur für einen eigenen Stil im Dock oder in Ordnern; die Größe bleibt am Ende (README-Bilder lesen sie dort). */
    fun appKey(pkg: String, cls: String, serial: Long, px: Int, id: String? = null) = if (id == null) "app|$pkg/$cls#$serial|$px" else "app|$pkg/$cls#$serial|$id|$px"
    fun shortcutKey(pkg: String, id: String, serial: Long, px: Int, area: String? = null) = if (area == null) "sc|$pkg|$id#$serial|$px" else "sc|$pkg|$id#$serial|$area|$px"

    suspend fun app(pkg: String, cls: String, serial: Long, px: Int, area: String? = null): Icon? {
        val key = appKey(pkg, cls, serial, px, area)
        val ep = epoch.get()
        val id = IconStyle.resolve(area, Store.settings.value.iconPack)
        cache.get(key)?.let { return it }
        return withContext(loader) {
            // Hell/dunkel einmal lesen: ein Wechsel mitten im Zeichnen legte sonst das falsche Bild ab
            val dk = dark
            cache.get(key) ?: run {
                val stamp = Apps.stamp("$pkg/$cls#$serial")
                val name = diskName(key, "$pkg/$cls#$serial", stamp, id, dk)
                // Symbol einer anderen App: nicht auf die Platte, es hängt an jener App (Installation, Update)
                val borrowed = Store.settings.value.icons["$pkg/$cls#$serial"]?.startsWith("app:") == true
                // Kalendersymbole wechseln täglich und kommen nie auf die Platte; so muss ein Treffer dort nicht aufs Paket warten
                fromDisk(name) ?: runCatching { renderApp(pkg, cls, serial, px, id = id, dk = dk) }.getOrNull()?.also {
                    val daily = packOf(id)?.daily("$pkg/$cls") == true
                    // Form oder eigenes Symbol während des Zeichnens geändert: nicht unter dem alten Namen ablegen
                    if (stamp != 0L && !borrowed && !daily && diskName(key, "$pkg/$cls#$serial", stamp, id, dk) == name) toDisk(name, it)
                }
            }?.also { if (dk == dark || !IconStyle.themed(id)) keep(key, it, ep) }
        }
    }

    suspend fun shortcut(pkg: String, id: String, serial: Long, px: Int, area: String? = null): Icon? {
        val key = shortcutKey(pkg, id, serial, px, area)
        val ep = epoch.get()
        val style = IconStyle.resolve(area, Store.settings.value.iconPack)
        cache.get(key)?.let { return it }
        return withContext(loader) {
            val dk = dark
            cache.get(key) ?: runCatching {
                val info = Apps.pinned(pkg, id, serial) ?: return@runCatching null
                val d = Apps.la.getShortcutIconDrawable(info, app.resources.displayMetrics.densityDpi)
                    ?: Apps.entryOf(pkg, serial)?.let { Apps.info(it.key)?.getIcon(0) } ?: return@runCatching null
                val s = Store.settings.value
                var bmp = if (IconStyle.builtIn(style)) IconStyle.render(d, px, s.shape, style, dk) else shaped(d, px, s.shape)
                // Android liefert Verknüpfungs-Symbole ohne Profil-Abzeichen: wie bei Apps den Koffer ergänzen
                if (info.userHandle != Apps.myUser) bmp = plain(app.packageManager.getUserBadgedIcon(bmp.toDrawable(app.resources), info.userHandle), px)
                Icon(bmp.asImageBitmap(), dominant(bmp), (info.shortLabel ?: info.longLabel)?.toString())
            }.getOrNull()?.also { if (dk == dark) keep(key, it, ep) }
        }
    }

    /** Vorschau eines Pakets oder Stils, ohne ihn zu wählen; nur im Speicher. */
    suspend fun previewWith(id: String, pkg: String, cls: String, serial: Long, px: Int): Icon? {
        val dk = dark
        val key = "pv|$id|$dk|${IconStyle.tone(Store.settings.value)}|$pkg/$cls#$serial|$px"
        val ep = epoch.get()
        cache.get(key)?.let { return it }
        return withContext(loader) {
            runCatching {
                // README-Bilder: Beispielsymbole statt installierter Apps
                val demo = preview?.invoke(appKey(pkg, cls, serial, px))
                if (demo != null) {
                    if (!IconStyle.builtIn(id)) return@runCatching demo
                    val b = IconStyle.render(BitmapDrawable(null as Resources?, demo.bitmap.asAndroidBitmap()), px, Store.settings.value.shape, id, dk, "$pkg/$cls")
                    return@runCatching Icon(b.asImageBitmap(), dominant(b))
                }
                renderApp(pkg, cls, serial, px, custom = false, id = id, dk = dk)
            }.getOrNull()?.also { keep(key, it, ep) }
        }
    }

    fun previewCached(id: String, pkg: String, cls: String, serial: Long, px: Int): Icon? = cache.get("pv|$id|$dark|${IconStyle.tone(Store.settings.value)}|$pkg/$cls#$serial|$px")

    /** Wie viele der Apps das Paket selbst zeichnet; null bei Stilen oder wenn es sich nicht laden lässt. */
    fun coverage(id: String, apps: List<AppInfo>): Int? = packOf(id)?.let { p -> apps.count { p.covers("${it.pkg}/${it.cls}", Apps.alone(it.pkg)) } }

    fun packSize(id: String): Int? = packOf(id)?.size

    private fun renderApp(pkg: String, cls: String, serial: Long, px: Int, custom: Boolean = true, id: String = Store.settings.value.iconPack, dk: Boolean = dark): Icon? {
        val s = Store.settings.value
        val pack = packOf(id)
        val info = Apps.info("$pkg/$cls#$serial")
        val user = Apps.user(serial)
        // Eigenes Symbol: im Arbeitsprofil trotzdem mit Koffer-Abzeichen, sonst sähe es aus wie die private App
        if (custom) s.icons["$pkg/$cls#$serial"]?.let { spec -> renderCustom(spec, px, id, dk)?.let { ic ->
            return if (user == null || user == Apps.myUser) ic
            else Icon(plain(app.packageManager.getUserBadgedIcon(ic.bitmap.asAndroidBitmap().toDrawable(app.resources), user), px).asImageBitmap(), ic.color)
        } }
        val component = "$pkg/$cls"
        val fromPack = pack?.drawable(component, Apps.alone(pkg))
        val d = fromPack ?: info?.getIcon(app.resources.displayMetrics.densityDpi) ?: return null
        var bmp = when {
            // Fertiges Bild bleibt, wie es ist; nur ein adaptives hat keine eigene Form und bekommt die gewählte
            fromPack != null -> if (fromPack is AdaptiveIconDrawable) shaped(fromPack, px, s.shape) else plain(fromPack, px)
            IconStyle.builtIn(id) -> IconStyle.render(d, px, s.shape, id, dk, component)
            // Fehlt die App im Paket: mit dessen Hintergrund, Maske und Rahmen angleichen (Standard von ADW)
            pack != null && pack.dresses -> pack.dress(shaped(d, px, s.shape), component, px)
            else -> shaped(d, px, s.shape)
        }
        // Arbeitsprofil: Koffer-Abzeichen vom System
        if (user != null && user != Apps.myUser) {
            val badged = app.packageManager.getUserBadgedIcon(BitmapDrawable(app.resources, bmp), user)
            bmp = plain(badged, px)
        }
        return Icon(bmp.asImageBitmap(), dominant(bmp))
    }

    fun plain(d: Drawable, px: Int): Bitmap {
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
            // Alte Symbole auf ihre eigene Randfarbe setzen, sonst auf Weiß
            c.drawColor(edgeColor(d))
            val m = (px * 0.16f).toInt()
            d.setBounds(m, m, px - m, px - m)
            d.draw(c)
        }
        c.restore()
        return b
    }

    /** Häufigste deckende Farbe am Rand eines alten Symbols, wenn klar eine überwiegt. */
    private fun edgeColor(d: Drawable): Int {
        val n = 24
        val b = plain(d, n)
        val counts = HashMap<Int, Int>()
        var total = 0
        for (i in 0 until n) for (p in intArrayOf(b.getPixel(i, 1), b.getPixel(i, n - 2), b.getPixel(1, i), b.getPixel(n - 2, i))) {
            if (Color.alpha(p) < 240) continue
            total++
            // grob gerundet, damit leichte Verläufe als eine Farbe zählen
            val q = p and 0xFFF0F0F0.toInt()
            counts[q] = (counts[q] ?: 0) + 1
        }
        b.recycle()
        val best = counts.maxByOrNull { it.value } ?: return Color.WHITE
        return if (total >= 48 && best.value * 2 >= total) best.key or 0xFF080808.toInt() else Color.WHITE
    }

    fun shapePath(shape: String, s: Float): Path = Path().apply {
        when (shape) {
            // Maske des Systems; wo sie fehlt (ältere Geräte, Vorschau), ein Squircle-ähnliches Rechteck
            "system" -> runCatching { AdaptiveIconDrawable(ColorDrawable(0), ColorDrawable(0)).apply { setBounds(0, 0, s.toInt(), s.toInt()) }.iconMask }
                .getOrNull()?.takeIf { !it.isEmpty }?.let { addPath(it) } ?: addRoundRect(0f, 0f, s, s, s * 0.3f, s * 0.3f, Path.Direction.CW)
            "circle" -> addCircle(s / 2, s / 2, s / 2, Path.Direction.CW)
            "rounded" -> addRoundRect(0f, 0f, s, s, s * 0.24f, s * 0.24f, Path.Direction.CW)
            "square" -> addRoundRect(0f, 0f, s, s, s * 0.08f, s * 0.08f, Path.Direction.CW)
            // Ecken links oben, rechts oben, rechts unten, links unten (je x und y)
            "teardrop" -> addRoundRect(0f, 0f, s, s, corners(s * 0.5f, s * 0.5f, s * 0.14f, s * 0.5f), Path.Direction.CW)
            "leaf" -> addRoundRect(0f, 0f, s, s, corners(s * 0.5f, s * 0.1f, s * 0.5f, s * 0.1f), Path.Direction.CW)
            "hexagon" -> polygon(this, 6, s, Math.PI / 2, 0.18f)
            "octagon" -> polygon(this, 8, s, Math.PI / 8, 0.14f)
            // Welle aus 8 Bögen bzw. ein unregelmäßiger Kiesel; beide auf die volle Fläche gestreckt
            "flower" -> radial(this, s) { a -> 1.0 + 0.075 * cos(8 * a) }
            "pebble" -> radial(this, s) { a -> 1.0 + 0.07 * sin(2 * a + 0.7) + 0.045 * cos(3 * a + 0.3) }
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

    private fun corners(tl: Float, tr: Float, br: Float, bl: Float) = floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)

    /** Regelmäßiges Vieleck mit abgerundeten Ecken ([round] = Anteil der Kante, der in die Rundung geht). */
    private fun polygon(p: Path, n: Int, s: Float, start: Double, round: Float) {
        val r = s / 2
        val pts = (0 until n).map { i -> val a = start + 2 * Math.PI * i / n; (r + r * cos(a)).toFloat() to (r + r * sin(a)).toFloat() }
        fun lerp(a: Pair<Float, Float>, b: Pair<Float, Float>, t: Float) = (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
        for (i in 0 until n) {
            val prev = pts[(i + n - 1) % n]; val cur = pts[i]; val next = pts[(i + 1) % n]
            val from = lerp(cur, prev, round); val to = lerp(cur, next, round)
            if (i == 0) p.moveTo(from.first, from.second) else p.lineTo(from.first, from.second)
            p.quadTo(cur.first, cur.second, to.first, to.second)
        }
        p.close()
    }

    /** Form aus einem Radius je Winkel, danach auf 0..s gestreckt, damit sie die Fläche wie die übrigen Formen füllt. */
    private fun radial(p: Path, s: Float, radius: (Double) -> Double) {
        val pts = (0 until 144).map { i -> val a = 2 * Math.PI * i / 144; val k = radius(a); k * cos(a) to k * sin(a) }
        val minX = pts.minOf { it.first }; val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }; val maxY = pts.maxOf { it.second }
        pts.forEachIndexed { i, (x, y) ->
            val px = ((x - minX) / (maxX - minX) * s).toFloat(); val py = ((y - minY) / (maxY - minY) * s).toFloat()
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        p.close()
    }

    /** Kräftigste Farbe für den Markenpunkt; zu helle ersetzt der Akzent. */
    internal fun dominant(b: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(b, 12, 12, true)
        var best = 0
        var bestScore = -1f
        val hsv = FloatArray(3)
        val all = IntArray(144)
        small.getPixels(all, 0, 12, 0, 0, 12, 12)
        for (p in all) {
            if (p ushr 24 < 200) continue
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

/** Icon-Pakete im verbreiteten Format (ADW/GO): res/xml/appfilter.xml oder assets/appfilter.xml. */
object IconPacks {
    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme", "com.anddoes.launcher.THEME", "org.adw.ActivityStarter.THEMES",
    )

    /** Installierte Pakete: Paketname zu Anzeigename. */
    fun installed(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        return ACTIONS.flatMap { a -> runCatching { pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }.getOrDefault(emptyList()) }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }.sortedWith(compareBy(java.text.Collator.getInstance()) { it.second })
    }

    /** Inhalt der appfilter.xml: Zuordnungen, Kalender und das Angleichen fremder Symbole. */
    class Filter(
        val map: Map<String, String>, val calendars: Map<String, String> = emptyMap(),
        val backs: List<String> = emptyList(), val mask: String? = null, val upon: String? = null, val scale: Float = 1f,
    ) {
        /** Je Paket das Bild, wenn alle seine Einträge dasselbe nennen. */
        private val byPkg by lazy { map.entries.groupBy({ it.key.substringBefore('/') }, { it.value }).mapNotNull { (p, v) -> v.distinct().singleOrNull()?.let { p to it } }.toMap() }

        /** Bildname; [alone]: die App hat nur einen Eintrag im Menü, dann gilt das Bild auch, wenn sie ihre Startklasse umbenannt hat. */
        fun named(component: String, alone: Boolean): String? = map[component] ?: if (alone) byPkg[component.substringBefore('/')] else null
    }

    class Pack(private val res: Resources, private val pkg: String, private val f: Filter) {
        val size get() = f.map.size
        val hasCalendars get() = f.calendars.isNotEmpty()
        val dresses get() = f.backs.isNotEmpty() || f.mask != null || f.upon != null
        /** Alle Bildnamen des Pakets, sortiert. */
        val names: List<String> get() = f.map.values.distinct().sorted()
        fun covers(component: String, alone: Boolean = false) = f.named(component, alone) != null || component in f.calendars
        fun daily(component: String) = component in f.calendars

        fun drawable(component: String, alone: Boolean = false): Drawable? {
            val name = f.calendars[component]?.let { it + java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH) }
            return name?.let(::byName) ?: f.named(component, alone)?.let(::byName)
        }

        private fun byName(name: String): Drawable? = image(res, pkg, name)

        /** Symbol verkleinern, Maske ausstanzen, Hintergrund darunter, Rahmen darüber. */
        fun dress(icon: Bitmap, component: String, px: Int): Bitmap {
            val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val inset = ((px - px * f.scale) / 2).toInt().coerceIn(0, px / 3)
            c.drawBitmap(icon, null, Rect(inset, inset, px - inset, px - inset), Paint(Paint.FILTER_BITMAP_FLAG))
            f.mask?.let(::byName)?.let { m ->
                val mb = Icons.plain(m, px)
                c.drawBitmap(mb, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
                mb.recycle()
            }
            f.backs.takeIf { it.isNotEmpty() }?.let { byName(it[Math.floorMod(component.hashCode(), it.size)]) }?.let { back ->
                val bb = Icons.plain(back, px)
                c.drawBitmap(bb, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER) })
                bb.recycle()
            }
            f.upon?.let(::byName)?.let { up -> up.setBounds(0, 0, px, px); up.draw(c) }
            return out
        }
    }

    fun drawableByName(ctx: Context, pkg: String, name: String): Drawable? = runCatching {
        image(ctx.packageManager.getResourcesForApplication(pkg), pkg, name)
    }.getOrNull()

    /** Bild eines Pakets; manche legen ihre Bilder unter mipmap statt drawable ab. */
    @Suppress("DiscouragedApi")
    private fun image(res: Resources, pkg: String, name: String): Drawable? = listOf("drawable", "mipmap").firstNotNullOfOrNull { type ->
        res.getIdentifier(name, type, pkg).takeIf { it != 0 }?.let { runCatching { res.getDrawable(it, null) }.getOrNull() }
    }

    fun load(ctx: Context, pkg: String): Pack? = runCatching {
        val res = ctx.packageManager.getResourcesForApplication(pkg)
        @Suppress("DiscouragedApi")
        val xmlId = res.getIdentifier("appfilter", "xml", pkg)
        val own = if (xmlId != 0) runCatching { res.getXml(xmlId).use { parse(it) } }.getOrNull() else null
        // Leere Vorlage unter res/xml: die Zuordnungen stehen dann nur unter assets
        val filter = own?.takeIf { it.map.isNotEmpty() } ?: runCatching {
            ctx.createPackageContext(pkg, 0).assets.open("appfilter.xml").use { stream -> parse(android.util.Xml.newPullParser().apply { setInput(stream, "UTF-8") }) }
        }.getOrNull() ?: own
        filter?.let { Pack(res, pkg, it) }
    }.getOrNull()

    /** appfilter.xml lesen: höchstens 20000 Einträge (fremde Datei). */
    internal fun parse(parser: XmlPullParser): Filter {
        val map = HashMap<String, String>()
        val calendars = HashMap<String, String>()
        val backs = ArrayList<String>()
        var mask: String? = null
        var upon: String? = null
        var scale = 1f
        fun images() = (0 until parser.attributeCount).filter { parser.getAttributeName(it).startsWith("img") }.map { parser.getAttributeValue(it) }.filter { it.isNotBlank() }
        // Eine fehlerhafte Stelle (nur in ungeprüften assets/appfilter.xml möglich): das bis dahin Gelesene behalten, nicht das ganze Paket verwerfen
        try {
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT && map.size < 20000) {
                if (ev == XmlPullParser.START_TAG) when (parser.name) {
                    "item" -> {
                        val c = component(parser.getAttributeValue(null, "component"))
                        val d = parser.getAttributeValue(null, "drawable")?.trim()
                        if (c != null && !d.isNullOrBlank()) map.putIfAbsent(c, d)
                    }
                    "calendar" -> {
                        val c = component(parser.getAttributeValue(null, "component"))
                        val pre = parser.getAttributeValue(null, "prefix")
                        if (c != null && !pre.isNullOrBlank() && calendars.size < 200) calendars.putIfAbsent(c, pre)
                    }
                    "iconback" -> if (backs.isEmpty()) backs += images().take(50)
                    "iconmask" -> if (mask == null) mask = images().firstOrNull()
                    "iconupon" -> if (upon == null) upon = images().firstOrNull()
                    "scale" -> parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.let { if (it in 0.3f..1.2f) scale = it }
                }
                ev = parser.next()
            }
        } catch (e: org.xmlpull.v1.XmlPullParserException) {
        } catch (e: java.io.IOException) {
        }
        return Filter(map, calendars, backs, mask, upon, scale)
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
