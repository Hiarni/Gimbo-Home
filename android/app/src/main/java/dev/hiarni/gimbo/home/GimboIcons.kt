package dev.hiarni.gimbo.home

import android.graphics.Bitmap
import kotlin.math.abs
import android.graphics.Rect
import android.os.Build
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser

/**
 * Die eigenen Symbole von Gimbo Home: „Abendlicht“ (dunkle Kachel) und „Schwebend“ (ohne Kachel). Bekannte Apps bekommen ein
 * gezeichnetes Zeichen aus [GIMBO_SYMBOLS], alle übrigen eines aus ihrem eigenen Symbol in denselben Farben.
 * Ändert sich eine Zuordnung oder ein Zeichen, muss RENDER in Icons.kt hochgezählt werden, sonst bleiben die alten Bilder auf der Platte.
 */
internal object GimboIcons {
    /** Hell, mittel, dunkel je Farbfamilie. */
    class Tone(val light: Int, val mid: Int, val dark: Int)

    val TONES = mapOf(
        "blue" to Tone(0xFF7EA6FF.toInt(), 0xFF4F78E0.toInt(), 0xFF2E4C9E.toInt()), "violet" to Tone(0xFFB3A0FF.toInt(), 0xFF7C66DE.toInt(), 0xFF4B3AA0.toInt()),
        "mint" to Tone(0xFF7FE0C4.toInt(), 0xFF36A78A.toInt(), 0xFF1C6D5B.toInt()), "rose" to Tone(0xFFFFA3B8.toInt(), 0xFFD9648A.toInt(), 0xFF93385A.toInt()),
        "sand" to Tone(0xFFFFD08A.toInt(), 0xFFD99A45.toInt(), 0xFF8E5E1E.toInt()), "slate" to Tone(0xFFB8C2DC.toInt(), 0xFF6F7C9E.toInt(), 0xFF434E6C.toInt()),
    )

    /** Ein Zeichen: Farbfamilie, hintere und vordere Ebene in der Schreibweise von [GIMBO_SYMBOLS]. */
    class Symbol(val tone: String, val back: String, val front: String)

    val symbols: Map<String, Symbol> by lazy {
        GIMBO_SYMBOLS.trim().lines().associate { l ->
            val (head, back, front) = l.split(" ; ")
            head.substringBefore(' ') to Symbol(head.substringAfter(' ').trim(), back, front)
        }
    }

    /** Paket → Zuordnung („Zeichen“, „Zeichen/Farbe“ oder „#Buchstaben/Farbe“). */
    val apps: Map<String, String> by lazy {
        HashMap<String, String>().apply {
            for (l in GIMBO_APPS.trim().lines()) { val key = l.substringBefore(": "); for (p in l.substringAfter(": ").split(' ')) put(p, key) }
        }
    }

    private val VENDORS = listOf(
        "com.android.", "com.google.android.", "com.sec.", "com.samsung.", "com.miui.", "com.xiaomi.", "com.mi.", "com.huawei.", "com.hihonor.", "com.oppo.", "com.coloros.",
        "com.oneplus.", "net.oneplus.", "com.heytap.", "com.realme.", "com.vivo.", "com.bbk.", "com.motorola.", "com.lenovo.", "com.lge.", "com.asus.", "com.sonyericsson.",
        "com.sonymobile.", "com.sony.", "com.transsion.", "com.nothing.", "com.tcl.", "com.tct.", "com.wiko.", "com.zte.", "cn.nubia.", "com.fairphone.", "com.hmdglobal.", "com.evenwell.",
        "com.htc.", "com.meizu.", "com.flyme.", "org.lineageos.", "com.cyanogenmod.", "org.fossify.", "com.simplemobiletools.", "com.mediatek.", "com.qualcomm.", "com.dts.", "foundation.e.", "dev.hiarni.",
    )

    /** Stichwörter in Paketen der Gerätehersteller; die erste passende Zeile gilt. „=wort“ nur als ganzer Teil. */
    private val WORDS = listOf(
        "scan" to "photos.scanner", "video" to "screenrecord", "games" to "=gamemode",
        "phone" to "dialer|incallui|=phone|=call|telecom", "contacts" to "contact|=people", "sms" to "messag|=mms|=sms", "recorder" to "voicenote|voicerecord|soundrecord|recorder|voicememo",
        "photoedit" to "photoeditor|mediaeditor|videoeditor", "photos" to "gallery|photo|album", "camera" to "camera|=cam", "clock" to "clock|alarm|=timer", "calendar" to "calendar",
        "calc" to "calculator", "files" to "filemanager|fileexplorer|myfiles|documentsui|=files|hidisk|filebrowser", "browser" to "browser", "settings" to "=settings|controlcenter",
        "bag" to "themestore|thememanager|=themes|theme|wallpaper|personaliz", "store" to "appstore|=market|appmarket|samsungapps|galaxyapps|mipicks|gamecenter|=store|=vending",
        "weather" to "weather", "notes" to "note|=memo|qmemo|memopad", "tasks" to "=tasks|reminder|todo", "radio" to "fmradio|=fm|radio", "video" to "video|movie", "music" to "music|=player|=audio|walkman",
        "heart" to "health", "fitness" to "fitness|=sport|sports|sporthealth", "wallet" to "wallet|=pay|samsungpay|mipay", "shield" to "security|securitycenter|phonemanager|devicecare|=sm|=lool|safecenter|antivirus|=guard",
        "broom" to "cleaner|cleanmaster|=clean", "battery" to "battery|=power", "compass" to "compass", "torch" to "flashlight|=torch", "scan" to "scanner|qrcode|barcode", "translate" to "translat",
        "mail" to "email|=mail", "maps" to "=maps|=map", "games" to "=game|games|gamehome|gamespace|gamelauncher", "tv" to "=tv|smarttv", "backup" to "backup|=restore|clonephone|easymover|phoneclone|transfer|=mover|smartswitch|=switch",
        "cloud" to "cloud", "help" to "=help|=tips|support|feedback|usermanual|=voc|members", "download" to "download", "printer" to "=print|printer|printservice|printspooler|mobileprint", "watch" to "wearable|=watch",
        "house" to "smarthome|=home2|homekit", "remote" to "remote", "measure" to "measure|=ruler", "book" to "=books|=reader|ebook", "news" to "=news|newspaper", "cast" to "screencast|=cast|mirror",
        "sim" to "=stk|=stk2|simtoolkit", "lock" to "applock|securefolder|privatespace", "search" to "=search|searchbox|voicesearch|finder|=scout", "draw" to "=draw|pendraw|sketch", "sound" to "dolby|equalizer|soundalive|dts",
        "key" to "=auth|password", "gimbo" to "gimbo", "phonecare" to "=update|updater|systemupdate", "podcast" to "podcast",
    ).map { (s, w) -> (if (s == "bag") "brush" else s) to w.split('|') }

    /** Zuordnung für eine App („paket/klasse“); null, wenn sie keine eigene hat und ihr Symbol angeglichen wird. */
    fun keyFor(component: String): String? {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "").lowercase()
        // Telefon steckt oft in der Kontakte-App und umgekehrt: die Klasse entscheidet
        if (VENDORS.any { pkg.startsWith(it) } && ("dialer" in pkg || "contact" in pkg)) {
            if ("dial" in cls && "people" !in cls && "contactsactivity" !in cls) return "phone"
            if ("people" in cls || "contact" in cls.substringAfterLast('.')) return "contacts"
        }
        apps[pkg]?.let { return it }
        val rest = VENDORS.firstOrNull { pkg.startsWith(it) }?.let { pkg.removePrefix(it).lowercase() } ?: return null
        val parts = rest.split('.')
        return WORDS.firstOrNull { (_, w) -> w.any { if (it[0] == '=') it.substring(1) in parts else it in rest } }?.first
    }

    fun symbol(key: String): Symbol? {
        val tone = key.substringAfter('/', "")
        val name = key.substringBefore('/')
        if (name.startsWith("#")) {
            val s = name.substring(1)
            val size = when (s.length) { 1 -> 13f; 2 -> 10.5f; 3 -> 7.4f; else -> 5.6f }
            return Symbol(tone.ifEmpty { "blue" }, "q 2.5 2.5 19 19 5.2", "t $size 12 12 $s")
        }
        return symbols[name]?.let { if (tone.isEmpty()) it else Symbol(tone, it.back, it.front) }
    }

    /** Farben eines Bilds: hintere und vordere Ebene, je oben und unten. */
    private class Ink(val back0: Int, val back1: Int, val front0: Int, val front1: Int)

    private fun ink(tone: Tone, tile: Boolean, dark: Boolean, slate: Boolean) = when {
        tile -> Ink(mix(tone.light, tone.mid, 0.12f), mix(tone.mid, tone.dark, 0.12f), 0xFFFFFFFF.toInt(), 0xFFE9ECFA.toInt())
        dark -> Ink(mix(tone.mid, tone.light, 0.12f), mix(tone.mid, tone.dark, 0.35f), if (slate) 0xFFF6F8FF.toInt() else mix(tone.light, Color.WHITE, 0.62f), if (slate) 0xFFDDE3F5.toInt() else mix(tone.light, Color.WHITE, 0.22f))
        // Heller Grund: hinten zart, vorn kräftig, damit das Zeichen ohne Kachel lesbar bleibt
        else -> Ink(mix(tone.light, Color.WHITE, 0.15f), mix(tone.light, tone.mid, 0.20f), mix(tone.mid, tone.dark, 0.65f), tone.dark)
    }

    /** [ground]: eigene Farbe der Kachel statt des Verlaufs. */
    fun render(d: Drawable, px: Int, shape: String, style: String, component: String?, ground: Int? = null): Bitmap {
        val tile = style == IconStyle.DUSK
        val dark = style != IconStyle.FLOAT_DEEP
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // Helle Kachel: vorn kräftig statt weiß, wie „Schwebend“ auf hellem Grund
        val pale = tile && ground != null && Color.luminance(ground) > 0.5f
        if (tile) tile(c, px, shape, ground)
        val sym = component?.let { keyFor(it) }?.let { symbol(it) }
        if (sym != null) draw(c, sym, px, tile, dark, pale) else adopt(c, d, px, shape, tile, dark, pale)
        return out
    }

    /** Verlauf der Abendlicht-Kachel, auch für Aktionen und Vorschauen. */
    val DUSK = intArrayOf(0xFF2B2558.toInt(), 0xFF171A3A.toInt(), 0xFF1B2F63.toInt())
    val DUSK_AT = floatArrayOf(0f, 0.55f, 1f)

    private fun tile(c: Canvas, px: Int, shape: String, ground: Int?) {
        val s = px.toFloat()
        c.drawPath(Icons.shapePath(shape, s), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (ground != null) color = ground else shader = LinearGradient(0f, 0f, s, s, DUSK, DUSK_AT, Shader.TileMode.CLAMP) })
        // Feine helle Kante: die dunkle Kachel verschwindet sonst auf dunklem Grund
        val edge = maxOf(1f, s / 80f)
        c.drawPath(Icons.shapePath(shape, s - edge).apply { offset(edge / 2, edge / 2) }, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = edge; color = Color.WHITE; alpha = 34 })
    }

    private fun draw(c: Canvas, sym: Symbol, px: Int, tile: Boolean, dark: Boolean, pale: Boolean) {
        val tone = TONES[sym.tone] ?: TONES.getValue("blue")
        val ink = ink(tone, tile && !pale, dark && !pale, sym.tone == "slate")
        val k = px * (if (tile) 0.0268f else 0.0385f)
        c.save()
        c.translate((px - 24 * k) / 2, (px - 24 * k) / 2)
        c.scale(k, k)
        shapes(c, sym.back, LinearGradient(0f, 2f, 0f, 22f, ink.back0, ink.back1, Shader.TileMode.CLAMP))
        shapes(c, sym.front, LinearGradient(0f, 3f, 0f, 21f, ink.front0, ink.front1, Shader.TileMode.CLAMP))
        c.restore()
    }

    /** Breiteste Schrift auf der 19 breiten Kachel. */
    private const val TEXT = 15f

    internal fun shapes(c: Canvas, layer: String, ink: Shader) {
        for (s in layer.split(" + ")) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = ink }
            val body = s.trim().substring(1).trim()
            when (s.trim()[0]) {
                'o' -> { val (x, y, r) = body.split(' ').map { it.toFloat() }; if (r > 0) c.drawCircle(x, y, r, p) }
                'q' -> { val n = body.split(' ').map { it.toFloat() }; if (n[2] > 0) c.drawRoundRect(RectF(n[0], n[1], n[0] + n[2], n[1] + n[3]), n[4], n[4], p) }
                'p', 'e' -> c.drawPath(path(body, s.trim()[0] == 'e'), p)
                'l' -> c.drawPath(path(body.substringAfter(' '), false), p.apply {
                    style = Paint.Style.STROKE; strokeWidth = body.substringBefore(' ').toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                })
                't' -> {
                    val (size, x, y, text) = body.split(' ', limit = 4)
                    // Groß messen und verkleinern: bei Schriftgröße 8 rundet Android die Buchstabenabstände
                    p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); p.textSize = 100f
                    val box = android.graphics.Rect().also { p.getTextBounds(text, 0, text.length, it) }
                    // Höchstens so breit wie die Kachel, auch mit einer breiten Schrift am Handy
                    val k = minOf(size.toFloat() / 100f, TEXT / box.width().coerceAtLeast(1))
                    val line = Path().also { p.getTextPath(text, 0, text.length, -box.exactCenterX(), -box.exactCenterY(), it) }
                    line.transform(android.graphics.Matrix().apply { setScale(k, k); postTranslate(x.toFloat(), y.toFloat()) })
                    c.drawPath(line, p)
                }
            }
        }
    }

    internal fun path(data: String, holes: Boolean): Path =
        PathParser().parsePathString(data).toPath().asAndroidPath().apply { fillType = if (holes) Path.FillType.EVEN_ODD else Path.FillType.WINDING }

    /** Farbfamilie zum Farbton einer App. */
    fun family(hue: Float?): String = when {
        hue == null -> "slate"
        hue < 18f || hue >= 325f -> "rose"
        hue < 65f -> "sand"
        hue < 178f -> "mint"
        hue < 243f -> "blue"
        else -> "violet"
    }

    /** Eine App ohne eigenes Zeichen: ihr Logo zweifarbig wie die gezeichneten; ein ganzes Bild (Spiele) als Verlauf im selben Ton. */
    private fun adopt(c: Canvas, d: Drawable, px: Int, shape: String, tile: Boolean, dark: Boolean, pale: Boolean) {
        val name = Icons.plain(d, 24).let { b -> family(IconStyle.hue(b)).also { b.recycle() } }
        val tone = TONES.getValue(name)
        val ink = ink(tone, tile && !pale, dark && !pale, name == "slate")
        val whole = { full: Bitmap -> picture(c, full, px, if (tile) shape else "rounded", tone, if (tile) 1f else 0.88f) }
        val raw = mark(d, px) ?: return whole(flat(d, px))
        val mark = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        if (!IconStyle.fit(raw, Canvas(mark), px, if (tile) 0.56f else 0.80f)) return whole(flat(d, px)) // nie ein leeres Symbol
        val all = IntArray(px * px)
        mark.getPixels(all, 0, px, 0, 0, px, px)
        val cut = split(all)
        for (i in all.indices) {
            val a = all[i] ushr 24
            if (a == 0) continue
            val y = (i / px) / px.toFloat()
            val back = mix(ink.back0, ink.back1, y)
            val front = mix(ink.front0, ink.front1, y)
            // Logo mit zwei Tönen: das Helle nach vorn, das Dunkle nach hinten; einfarbiges bekommt einen Verlauf
            val k = if (cut != null) ((lum(all[i]) - cut) / 0.14f + 0.5f).coerceIn(0f, 1f) else 1f - ((y - 0.2f) / 0.75f).coerceIn(0f, 1f) * 0.62f
            all[i] = (mix(back, front, k) and 0xFFFFFF) or (a shl 24)
        }
        mark.setPixels(all, 0, px, 0, 0, px, px)
        c.drawBitmap(mark, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        mark.recycle()
    }

    /** Helligkeit, die ein Logo in zwei Töne teilt (Otsu); null, wenn es im Grunde einfarbig ist. */
    internal fun split(px: IntArray): Float? {
        val hist = IntArray(32)
        var n = 0
        for (p in px) if (p ushr 24 > 200) { hist[(lum(p) * 31.99f).toInt()]++; n++ }
        if (n == 0) return null
        val total = hist.indices.sumOf { it.toDouble() * hist[it] }
        var w = 0; var sum = 0.0; var best = -1.0; var cut = 0.0; var gap = 0.0; var share = 0.0
        for (i in 0 until 31) {
            w += hist[i]; sum += i.toDouble() * hist[i]
            if (w == 0 || w == n) continue
            val lo = sum / w; val hi = (total - sum) / (n - w)
            val between = w.toDouble() * (n - w) * (hi - lo) * (hi - lo)
            if (between > best) { best = between; cut = (lo + hi) / 2; gap = (hi - lo) / 32; share = w.toDouble() / n }
        }
        // Kleine Teile (Ausrufezeichen, Stern auf Scheibe) nur bei deutlichem Unterschied
        return if (gap > 0.2 && share in 0.12..0.88 || gap > 0.35 && share in 0.04..0.96) ((cut + 0.5) / 32).toFloat() else null
    }

    /** Das Logo der App in seinen Farben: frei stehend oder von der Platte gehoben; null bei einem ganzen Bild. */
    internal fun mark(d: Drawable, px: Int): Bitmap? {
        freeGlyph(d, px)?.let { return it }
        fun lifted(n: Int) = flat(d, n).let { full -> lift(full).also { full.recycle() } }
        val m = lifted(px) ?: return null
        // Kleines Logo auf großer Platte wird gleich vergrößert: doppelt so fein ausschneiden, sonst sind die Kanten stufig
        val box = IconStyle.box(m) ?: return m
        return if (maxOf(box[2], box[3]) < px * 0.7f) lifted(px * 2)?.also { m.recycle() } ?: m else m
    }

    /** Zeichen, das schon frei steht: einfarbige Ebene, freier Vordergrund oder ein altes Symbol ohne Platte. */
    private fun freeGlyph(d: Drawable, px: Int): Bitmap? {
        if (d is AdaptiveIconDrawable) {
            // Die einfarbige Ebene zählt nur mit ihrer Deckkraft (so färbt sie auch Android), ihre Farben sagen nichts
            if (Build.VERSION.SDK_INT >= 33) layer(d.monochrome, px)?.let { zoom(d.monochrome, it, px) }?.let { b ->
                b.setPixels(IntArray(px * px).also { b.getPixels(it, 0, px, 0, 0, px, px); for (i in it.indices) it[i] = it[i] or 0xFFFFFF }, 0, px, 0, 0, px, px)
                return b
            }
            val front = layer(d.foreground, px) ?: return null
            if (logoBehind(d, front, px)) { front.recycle(); return null }
            return zoom(d.foreground, front, px).also { IconStyle.solid(it) }
        }
        val b = Icons.plain(d, px)
        if (IconStyle.cover(b) in 0.02f..0.55f) return b.also { IconStyle.solid(it) }
        b.recycle(); return null
    }

    /** Vorn nur ein kleines Abzeichen (bis [SMALL] bedeckt), das Logo steckt im Hintergrund: dann zählt das ganze Symbol. */
    private fun logoBehind(d: AdaptiveIconDrawable, front: Bitmap, px: Int): Boolean {
        val part = IconStyle.cover(front)
        val back = d.background
        if (part >= SMALL || back == null || back is ColorDrawable || back is GradientDrawable) return false
        val logo = lift(Icons.shaped(AdaptiveIconDrawable(back, null), px, "square")) ?: return false
        return IconStyle.cover(logo).also { logo.recycle() } in part..0.55f
    }

    private const val SMALL = 0.12f
    private const val THIN = 0.07f

    /** Die einfarbige Ebene der App sind nur dünne Striche (Zeiger einer Uhr ohne Zifferblatt): das gezeichnete Zeichen in zwei Tönen, falls es eines gibt. */
    internal fun drawn(d: Drawable, px: Int, component: String): Bitmap? {
        if (Build.VERSION.SDK_INT < 33 || d !is AdaptiveIconDrawable) return null
        val m = layer(d.monochrome, px) ?: return null
        if (IconStyle.cover(m).also { m.recycle() } >= THIN) return null
        return keyFor(component)?.let { symbol(it) }?.let { twoLayers(it, px) }
    }

    internal fun twoLayers(sym: Symbol, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        c.scale(px / 24f, px / 24f)
        fun flat(color: Int) = LinearGradient(0f, 0f, 0f, 24f, color, color, Shader.TileMode.CLAMP)
        shapes(c, sym.back, flat(Color.BLACK)); shapes(c, sym.front, flat(Color.WHITE))
    }

    /** Sichtbarer Teil einer Ebene (innere 72 von 108 dp); null, wenn sie leer ist oder fast alles bedeckt. */
    private fun layer(l: Drawable?, px: Int): Bitmap? {
        val o = px / 4
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        l?.let { it.setBounds(-o, -o, px + o, px + o); it.draw(Canvas(b)) }
        if (IconStyle.cover(b) in 0.02f..0.55f) return b
        b.recycle(); return null
    }

    /** Kleines Zeichen gleich groß zeichnen statt das fertige Bild zu vergrößern, sonst wird es stufig. */
    private fun zoom(l: Drawable?, small: Bitmap, px: Int): Bitmap {
        val (x, y, w, h) = IconStyle.box(small) ?: return small
        val k = minOf(px * 0.94f / maxOf(w, h), 5f)
        if (l == null || k < 1.1f) return small
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val dx = px / 2f - (x + w / 2f) * k; val dy = px / 2f - (y + h / 2f) * k
        val c = Canvas(b)
        // Was außerhalb des sichtbaren Teils liegt, bleibt draußen
        c.clipRect(dx, dy, dx + px * k, dy + px * k)
        l.setBounds((dx - px / 4 * k).toInt(), (dy - px / 4 * k).toInt(), (dx + (px + px / 4) * k).toInt(), (dy + (px + px / 4) * k).toInt())
        l.draw(c)
        small.recycle()
        return b
    }

    /** Das ganze Symbol randlos: alte Symbole ohne ihren durchsichtigen Rand. */
    internal fun flat(d: Drawable, px: Int): Bitmap {
        if (d is AdaptiveIconDrawable) return Icons.shaped(d, px, "square")
        val src = Icons.plain(d, px)
        val all = IntArray(px * px)
        src.getPixels(all, 0, px, 0, 0, px, px)
        var l = px; var t = px; var r = -1; var b = -1
        for (i in all.indices) if (all[i] ushr 24 > 200) { val x = i % px; val y = i / px; if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        if (r - l < 8 || b - t < 8) return src
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val side = maxOf(r - l, b - t) + 1f
        val k = px / side
        val x0 = (px - (r - l + 1) * k) / 2; val y0 = (px - (b - t + 1) * k) / 2
        Canvas(out).drawBitmap(src, Rect(l, t, r + 1, b + 1), RectF(x0, y0, px - x0, px - y0), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return out
    }

    /** Das Logo von seiner Platte heben, in den eigenen Farben; null, wenn es keine ruhige Platte gibt (ganzes Bild). */
    internal fun lift(full: Bitmap): Bitmap? {
        val n = full.width
        val all = IntArray(n * n)
        full.getPixels(all, 0, n, 0, 0, n, n)
        val mask = lift(all, n) ?: return null
        // Beschreibbar: aus Farbwerten erzeugte Bilder sind schreibgeschützt, der Aufrufer färbt noch um
        return Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply { setPixels(mask, 0, n, 0, 0, n, n) }
    }

    /**
     * Platte = Farbe am Rand, auch als Verlauf: je Kanal eine Ebene a + b·x + c·y durch einen Ring knapp innerhalb der Kante, Ausreißer
     * fallen im zweiten Durchgang weg. Was davon abweicht, ist das Logo. Weicht nichts ab, ist die Form selbst das Zeichen.
     */
    internal fun lift(px: IntArray, n: Int): IntArray? = lift(px, n, 0.40..0.45) ?: lift(px, n, 0.455..0.485)

    /** Großes Logo berührt den inneren Ring: dann gilt der äußere knapp an der Kante. */
    private fun lift(px: IntArray, n: Int, at: ClosedFloatingPointRange<Double>): IntArray? {
        val ring = ArrayList<Int>()
        for (i in px.indices) {
            val x = (i % n + 0.5f) / n - 0.5f; val y = (i / n + 0.5f) / n - 0.5f
            // Zwischen Quadrat und Kreis: trifft runde und eckige Platten innerhalb ihrer Kante
            val r = maxOf(Math.hypot(x.toDouble(), y.toDouble()) * 1.02, maxOf(abs(x), abs(y)).toDouble())
            if (r in at && px[i] ushr 24 > 200) ring.add(i)
        }
        if (ring.size < n) return null
        fun ch(p: Int, k: Int) = (p shr (16 - 8 * k) and 0xFF) / 255.0
        var use: List<Int> = ring
        val fit = Array(3) { DoubleArray(3) }
        fun off(i: Int): Double {
            val x = (i % n).toDouble() / n - 0.5; val y = (i / n).toDouble() / n - 0.5
            return Math.sqrt((0..2).sumOf { k -> (ch(px[i], k) - fit[k][0] - fit[k][1] * x - fit[k][2] * y).let { it * it } })
        }
        repeat(3) {
            for (k in 0..2) plane(use, n) { ch(px[it], k) }.copyInto(fit[k])
            val d = ring.map { off(it) }.sorted()
            // Drei Viertel des Rings gehören zur Platte, der Rest darf Logo sein
            val limit = maxOf(d[d.size * 3 / 4], 0.02)
            use = ring.filter { off(it) <= limit }
        }
        if (use.map { off(it) }.average() > 0.045) return null
        val out = IntArray(px.size)
        var on = 0.0; var solid = 0; var seen = 0; var strong = 0
        for (i in px.indices) {
            val a = px[i] ushr 24
            if (a > 200) solid++
            val x = abs((i % n + 0.5f) / n - 0.5f); val y = abs((i / n + 0.5f) / n - 0.5f)
            // Zierkante der Platte zählt nicht zum Logo
            if (a < 128 || maxOf(x, y) > 0.455f || Math.hypot(x.toDouble(), y.toDouble()) > 0.60) continue
            val v = ((off(i) - 0.13) / 0.16).coerceIn(0.0, 1.0)
            on += v
            if (v > 0.1) seen++
            if (v > 0.5) strong++
            out[i] = ((v * 255).toInt() shl 24) or (px[i] and 0xFFFFFF)
        }
        val share = on / solid.coerceAtLeast(1)
        // Hebt sich fast nichts deutlich ab (Weiß auf Hellgrau, höchstens ein kräftiger Punkt), wäre das Zeichen kaum zu sehen:
        // dann das blasse Logo kräftig ausschneiden, sonst lieber das ganze Bild
        if (share < 0.012 || strong * 5 < seen) faint(px, n, ring, ::off)?.let { return it }
        return when { share < 0.012 -> px.copyOf(); share > 0.62 || strong * 5 < seen -> null; else -> out.also { sweep(it, n) } }
    }

    /**
     * Blasses Logo auf fast gleicher Platte (Weiß auf #F0F0F0): zählt nur mit gleichmäßigem Abstand zur Platte und klarer Kante. Verläufe,
     * Glanz und Rauschen haben beides nicht; was bis in den Rand reicht (zweigeteilte Platte), ist kein Logo. null: nichts Eindeutiges.
     */
    private fun faint(px: IntArray, n: Int, ring: List<Int>, off: (Int) -> Double): IntArray? {
        val noise = ring.map(off).sorted().let { it[it.size * 9 / 10] }
        val least = maxOf(0.05, noise * 3)
        val d = DoubleArray(px.size)
        for (i in px.indices) {
            val x = (i % n + 0.5) / n - 0.5; val y = (i / n + 0.5) / n - 0.5
            if (px[i] ushr 24 > 200 && maxOf(abs(x), abs(y)) < 0.44 && Math.hypot(x, y) < 0.56) d[i] = off(i)
        }
        val hit = d.filter { it > least }.sorted()
        if (hit.size < px.size * 0.02 || hit.size > px.size * 0.45) return null
        val level = hit[hit.size / 2]
        // Kante: höchstens ein Drittel liegt zwischen Platte und Logo
        if (d.count { it > level * 0.3 && it < level * 0.7 } > hit.size / 3) return null
        if (ring.count { off(it) > level * 0.5 } > ring.size / 20) return null
        return IntArray(px.size) { i -> ((((d[i] / level - 0.35) / 0.3).coerceIn(0.0, 1.0) * 255).toInt() shl 24) or (px[i] and 0xFFFFFF) }.also { sweep(it, n) }
    }

    /** Glanz oder Schatten der Platte am Rand entfernen: kleine blasse Flecken, die die Kante berühren, sonst säße das Logo schief. */
    private fun sweep(px: IntArray, n: Int) {
        val seen = BooleanArray(px.size)
        val spots = ArrayList<Pair<List<Int>, Boolean>>()
        for (s in px.indices) {
            if (seen[s] || px[s] ushr 24 < 8) continue
            val part = ArrayList<Int>().apply { add(s) }
            seen[s] = true
            var edge = false
            var at = 0
            while (at < part.size) {
                val i = part[at++]
                val x = i % n; val y = i / n
                if (minOf(x, y, n - 1 - x, n - 1 - y) < n * 0.075f || Math.hypot(x - n / 2.0, y - n / 2.0) > n * 0.56) edge = true
                for (j in intArrayOf(if (x > 0) i - 1 else i, if (x < n - 1) i + 1 else i, if (y > 0) i - n else i, if (y < n - 1) i + n else i))
                    if (!seen[j] && px[j] ushr 24 >= 8) { seen[j] = true; part.add(j) }
            }
            spots.add(part to edge)
        }
        val most = spots.maxOfOrNull { it.first.size } ?: return
        // Schmale Bögen und Krümel außen sind Reste vom Schatten der Platte
        for ((part, _) in spots) if (part.size < most * 0.15f) {
            val l = part.minOf { it % n }; val r = part.maxOf { it % n }; val t = part.minOf { it / n }; val b = part.maxOf { it / n }
            val far = part.sumOf { Math.hypot(it % n - n / 2.0, it / n - n / 2.0) } / part.size > n * 0.42
            if (far && (part.size < most * 0.04f || part.size * 3 < (r - l + 1) * (b - t + 1))) for (i in part) px[i] = 0
        }
        for ((part, edge) in spots) if (edge && (part.size < most * 0.02f || part.size < most * 0.3f && part.sumOf { px[it] ushr 24 } < part.size * 150)) for (i in part) px[i] = 0
    }

    /** Ausgleichsebene durch [at]; Wert je Punkt aus [v]. */
    private fun plane(at: List<Int>, n: Int, v: (Int) -> Double): DoubleArray {
        val m = Array(3) { DoubleArray(4) }
        for (i in at) {
            val r = doubleArrayOf(1.0, (i % n).toDouble() / n - 0.5, (i / n).toDouble() / n - 0.5, v(i))
            for (a in 0..2) for (b in 0..3) m[a][b] += r[a] * r[b]
        }
        for (a in 0..2) m[a][a] += 1e-6 * at.size
        for (a in 0..2) for (b in 0..2) if (a != b) { val k = m[b][a] / m[a][a]; for (c in 0..3) m[b][c] -= k * m[a][c] }
        return DoubleArray(3) { m[it][3] / m[it][it] }
    }

    /** Ganzes Bild als Verlauf in einem Ton; ausgeschnitten in [shape]. */
    private fun picture(c: Canvas, b: Bitmap, px: Int, shape: String, tone: Tone, size: Float) {
        val all = IntArray(px * px)
        b.getPixels(all, 0, px, 0, 0, px, px)
        // Kontrast auf den vorhandenen Umfang strecken, sonst wirken dunkle Bilder nur dunkel
        val sorted = FloatArray(1024) { lum(all[(it.toLong() * all.size / 1024).toInt()]) }.also { it.sort() }
        val lo = sorted[40]; val hi = maxOf(sorted[983], lo + 0.1f)
        val stops = intArrayOf(mix(DUSK[1], tone.dark, 0.25f), tone.dark, tone.mid, tone.light, 0xFFF8F9FF.toInt())
        for (i in all.indices) {
            // Freie Ecken alter Symbole wie die dunkelste Stelle füllen, damit die Form voll bleibt
            if (all[i] ushr 24 < 128) { all[i] = stops[0]; continue }
            val v = ((lum(all[i]) - lo) / (hi - lo)).coerceIn(0f, 1f) * 4f
            val s = v.toInt().coerceAtMost(3)
            all[i] = mix(stops[s], stops[s + 1], v - s)
        }
        b.setPixels(all, 0, px, 0, 0, px, px)
        val w = px * size
        val o = (px - w) / 2
        val layer = c.saveLayer(null, null)
        c.drawPath(Icons.shapePath(shape, w).apply { offset(o, o) }, Paint(Paint.ANTI_ALIAS_FLAG))
        c.drawBitmap(b, null, RectF(o, o, o + w, o + w), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        c.restoreToCount(layer)
        b.recycle()
    }

    private fun lum(p: Int) = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f

    internal fun mix(a: Int, b: Int, k: Float): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * k).toInt().coerceIn(0, 255)
        return Color.rgb(m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
    }
}
