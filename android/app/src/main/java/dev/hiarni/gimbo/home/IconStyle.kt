package dev.hiarni.gimbo.home

import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.abs

/** Eingebaute Symbolstile; gelten für jede App, ohne Icon-Paket. Kennungen stehen in Sicherungen: nie umbenennen. */
object IconStyle {
    /** Für Dock und Ordner: ausdrücklich die Originale, auch wenn sonst ein Stil gilt. */
    const val ORIGINAL = "orig"

    fun resolve(area: String?, global: String) = when (area) { null, "" -> global; ORIGINAL -> ""; else -> area }
    const val MONO = "gimbo:mono"
    const val PASTEL = "gimbo:pastel"
    /** Schwarz, Weiß oder Grau; Kennung stammt noch aus „Graustufen“. */
    const val GRAY = "gimbo:gray"
    /** Eigene Symbole von Gimbo Home, siehe [GimboIcons]: „Abendlicht“ auf dunkler Kachel, „Schwebend“ ohne Kachel. */
    const val DUSK = "gimbo:dusk"
    const val FLOAT = "gimbo:float"
    /** „Schwebend“ auf hellem Grund (helle Übersicht, Ordner, Dialoge, Einstellungen): dieselben Zeichen, vorn kräftig statt hell. Nie gespeichert, nur zum Zeichnen. */
    const val FLOAT_DEEP = "gimbo:float:deep"
    val ALL = listOf(DUSK, FLOAT, MONO, PASTEL, GRAY)

    fun builtIn(id: String) = id in ALL || id == FLOAT_DEEP
    /** Farben hängen von hell/dunkel ab; Pastell bleibt immer hell und Abendlicht immer dunkel, „Schwebend“ richtet sich nach dem Grund ([onLight]). */
    fun themed(id: String) = id == MONO || id == GRAY

    /** Stil [id] auf hellem oder dunklem Grund. */
    fun onLight(id: String, light: Boolean) = if (light && id == FLOAT) FLOAT_DEEP else id

    /** Alles, was die Farben der Stile bestimmt: gehört in jeden Cache-Schlüssel. */
    fun tone(s: Settings) = "${s.monoColor}|${s.bwTone}"

    /** [component] („paket/klasse“) nur für App-Symbole: danach wählen Abendlicht und Schwebend ihr gezeichnetes Zeichen. */
    fun render(d: Drawable, px: Int, shape: String, style: String, dark: Boolean, component: String? = null,
        /** Eigener Hintergrund dieses Symbols, 0 = keiner ([IconLook.ground]). */ ground: Int? = null): Bitmap = when (style) {
        DUSK, FLOAT, FLOAT_DEEP -> GimboIcons.render(d, px, shape, style, component, ground)
        GRAY -> bw(Store.settings.value.bwTone, dark).let { (bg, fg) -> tile(glyph(d, px, component), px, shape, bg, fg, ground) }
        PASTEL -> {
            val hue = hue(Icons.plain(d, 24))
            val (bg, fg) = pastel(hue)
            tile(glyph(d, px, component), px, shape, bg, fg, ground)
        }
        else -> mono(Store.settings.value.monoColor, dark).let { (bg, fg) -> tile(glyph(d, px, component), px, shape, bg, fg, ground) }
    }

    /** Fläche und Zeichen von „Schwarz-Weiß“; „auto“ folgt hell und dunkel. */
    fun bw(tone: String, dark: Boolean): Pair<Int, Int> = when (if (tone == "auto") (if (dark) "black" else "white") else tone) {
        "white" -> 0xFFF7F7F8.toInt() to 0xFF17181B.toInt()
        "gray" -> 0xFF6B6E75.toInt() to 0xFFF7F7F8.toInt()
        "light" -> 0xFFD9DBDF.toInt() to 0xFF2A2C31.toInt()
        else -> 0xFF17181B.toInt() to 0xFFF4F4F5.toInt()
    }

    /** Fläche und Zeichen von „Einfarbig“ je Farbe, für dunkel und hell. */
    fun mono(color: String, dark: Boolean): Pair<Int, Int> {
        val h = when (color) { "mint" -> 162f; "violet" -> 252f; "coral" -> 4f; "sand" -> 38f; "slate" -> 222f; else -> 224f }
        val sat = if (color == "slate") 0.12f else 1f
        return if (dark) Color.HSVToColor(floatArrayOf(h, 0.55f * sat, 0.31f)) to Color.HSVToColor(floatArrayOf(h, 0.25f * sat, 0.97f))
        // Hell: Minze, Sand und Schiefer dunkler, damit das Zeichen wie bei den übrigen mindestens 4,5 : 1 Kontrast hat
        else Color.HSVToColor(floatArrayOf(h, 0.10f * sat, 0.97f)) to Color.HSVToColor(floatArrayOf(h, 0.62f * sat, when (color) { "mint" -> 0.48f; "sand" -> 0.52f; "slate" -> 0.46f; else -> 0.66f }))
    }

    /** Sanfte Fläche im Farbton der App, Zeichen im selben Ton kräftiger; farblose Apps neutral. */
    fun pastel(hue: Float?): Pair<Int, Int> {
        val h = hue ?: 225f
        val neutral = hue == null
        return Color.HSVToColor(floatArrayOf(h, if (neutral) 0.04f else 0.17f, 0.97f)) to
            Color.HSVToColor(floatArrayOf(h, if (neutral) 0.18f else 0.68f, if (neutral) 0.34f else 0.52f))
    }

    /** Nur das Zeichen, ohne Fläche entsprechend größer. */
    private fun bare(mask: Bitmap, px: Int, fg: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val k = box(mask)?.let { (0.94f * px / maxOf(it[2], it[3])).coerceIn(1f, 1.7f) } ?: 1f
        Canvas(out).apply { scale(k, k, px / 2f, px / 2f) }
            .drawBitmap(mask, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN) })
        mask.recycle()
        return out
    }

    private fun tile(mask: Bitmap, px: Int, shape: String, styleBg: Int, styleFg: Int, ground: Int?): Bitmap {
        if (ground == 0) return bare(mask, px, styleFg)
        val bg = ground ?: styleBg
        val fg = if (ground == null) styleFg else Glyphs.readable(bg, styleFg)
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val path = Icons.shapePath(shape, px.toFloat())
        // Kaum sichtbarer Verlauf von oben nach unten, damit die Fläche nicht stumpf wirkt
        val light = Color.luminance(bg) > 0.5f
        val top = blend(bg, Color.WHITE, if (light) 0.5f else 0.07f)
        val bottom = blend(bg, Color.BLACK, if (light) 0.05f else 0.12f)
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, px.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
        // Feine Kante im Ton des Zeichens: helle Kacheln verschwinden sonst auf hellem Grund
        val edge = maxOf(1f, px / 96f)
        c.drawPath(Icons.shapePath(shape, px - edge).apply { offset(edge / 2, edge / 2) },
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = edge; color = fg; alpha = if (light) 26 else 20 })
        c.drawBitmap(mask, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN) })
        mask.recycle()
        return out
    }

    private fun blend(a: Int, b: Int, k: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt(),
    )

    /**
     * Das Zeichen der App als Maske: das frei stehende oder von seiner Platte gehobene Logo wie bei den Gimbo-Symbolen,
     * sonst was sich nach Helligkeit vom Grundton abhebt. Ein Logo mit zwei Tönen (Stern auf Scheibe) behält beide.
     */
    internal fun glyph(d: Drawable, px: Int, component: String? = null): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        (component?.let { GimboIcons.drawn(d, px, it) } ?: GimboIcons.mark(d, px))?.let { m ->
            // Fast alles bedeckt: das ist die Form selbst und kein Logo, dann erst nach Helligkeit suchen
            // Erst einpassen, dann abblassen: sonst fiele der blasse Ton (Ring um ein Zeichen) aus dem Ausschnitt
            if (cover(m) > 0.8f) m.recycle() else if (fit(m, c, px)) return b.also { twoTone(it) }
        }
        val full = GimboIcons.flat(d, px)
        // Nichts hebt sich ab: die Form selbst, nie eine leere Kachel
        if (fit(contrast(full), c, px)) full.recycle() else fit(full, c, px)
        return b
    }

    /** Zweifarbiges Logo in einer Farbe: der kleinere Ton wird blasser, sonst bliebe von „Logo auf Scheibe“ nur die Scheibe. */
    private fun twoTone(m: Bitmap) {
        val all = IntArray(m.width * m.height)
        m.getPixels(all, 0, m.width, 0, 0, m.width, m.height)
        twoTone(all)
        m.setPixels(all, 0, m.width, 0, 0, m.width, m.height)
    }

    internal fun twoTone(px: IntArray) {
        val cut = GimboIcons.split(px) ?: return
        val fewLight = px.count { it ushr 24 > 200 && lum(it) > cut } * 2 < px.count { it ushr 24 > 200 }
        for (i in px.indices) {
            val k = ((lum(px[i]) - cut) / 0.14f + 0.5f).coerceIn(0f, 1f).let { if (fewLight) it else 1f - it }
            val a = px[i] ushr 24
            // Was schon zart ist, bleibt; nur Kräftiges wird abgeblasst
            px[i] = ((a + (minOf(a, 76) - a) * k).toInt() shl 24) or (px[i] and 0xFFFFFF)
        }
    }

    /** Schatten und Glanz sind ein schwacher Schleier, oft bis in die Ecken, und kein Teil des Zeichens: Deckkraft bis ein Viertel weg, Kanten bleiben weich. */
    internal fun solid(b: Bitmap) {
        val all = IntArray(b.width * b.height)
        b.getPixels(all, 0, b.width, 0, 0, b.width, b.height)
        solid(all)
        b.setPixels(all, 0, b.width, 0, 0, b.width, b.height)
    }

    internal fun solid(px: IntArray) {
        for (i in px.indices) px[i] = (((px[i] ushr 24) - 64).coerceAtLeast(0) * 255 / 191 shl 24) or (px[i] and 0xFFFFFF)
    }

    /** Sichtbaren Teil der Maske auf gut die Hälfte der Kachel bringen, mittig (wie die einfarbigen Symbole von Android). */
    internal fun fit(m: Bitmap, c: Canvas, px: Int, part: Float = 0.48f): Boolean {
        val (l, t, w, h) = box(m) ?: run { m.recycle(); return false }
        // Breite Zeichen (Schriftzüge) dürfen etwas breiter werden, damit sie optisch gleich groß wirken
        val wide = maxOf(w, h).toFloat() / minOf(w, h) - 1f
        val box = px * (part + 0.08f * wide.coerceIn(0f, 1f) + 0.06f * (wide - 1f).coerceIn(0f, 2f)).coerceAtMost(0.9f)
        val k = box / maxOf(w, h)
        val dw = w * k
        val dh = h * k
        c.drawBitmap(m, Rect(l, t, l + w, t + h), android.graphics.RectF((px - dw) / 2, (px - dh) / 2, (px + dw) / 2, (px + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        m.recycle()
        return true
    }

    /** Sichtbarer Teil als links, oben, Breite, Höhe; null, wenn nichts zu sehen ist. */
    internal fun box(m: Bitmap): IntArray? {
        var l = m.width; var t = m.height; var r = -1; var bo = -1
        val mw = m.width
        val all = IntArray(mw * m.height)
        m.getPixels(all, 0, mw, 0, 0, mw, m.height)
        for (y in 0 until m.height step 2) for (x in 0 until mw step 2) if (all[y * mw + x] ushr 24 > 60) {
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bo) bo = y
        }
        if (r < l || bo < t) return null
        return intArrayOf(l, t, (r - l + 2).coerceAtMost(mw - l), (bo - t + 2).coerceAtMost(m.height - t))
    }

    /** Anteil deckender Pixel (Stichprobe). */
    internal fun cover(b: Bitmap): Float {
        var on = 0
        val n = 24
        val w = b.width
        val all = IntArray(w * b.height)
        b.getPixels(all, 0, w, 0, 0, w, b.height)
        for (y in 0 until n) for (x in 0 until n) if (all[(y * b.height / n) * w + x * w / n] ushr 24 > 128) on++
        return on / (n * n).toFloat()
    }

    /** Helligkeitsabstand zum häufigsten Ton als Deckkraft: Logo auf einfarbigem Grund wird zum Zeichen. */
    private fun contrast(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val hist = IntArray(16)
        for (p in px) if (Color.alpha(p) > 200) hist[(lum(p) * 15.99f).toInt()]++
        // Mitte der häufigsten Helligkeitsklasse
        val mode = ((hist.indices.maxByOrNull { hist[it] } ?: 0) + 0.5f) / 15.99f
        for (i in px.indices) {
            val p = px[i]
            // Weiche Kante der Platte: dort scheint der Grund durch, das ist kein Logo
            val d = if (Color.alpha(p) < 250) 0f else abs(lum(p) - mode)
            val a = ((d - 0.08f) / 0.17f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            px[i] = Color.argb((a * 255).toInt(), 255, 255, 255)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun lum(p: Int) = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f

    /** Farbton nach Sättigung gewichtet; null bei fast farblosen Symbolen. */
    internal fun hue(b: Bitmap): Float? {
        val hsv = FloatArray(3)
        var x = 0.0
        var y = 0.0
        var weight = 0.0
        var n = 0
        val all = IntArray(b.width * b.height)
        b.getPixels(all, 0, b.width, 0, 0, b.width, b.height)
        for (p in all) {
            if (p ushr 24 < 200) continue
            n++
            Color.colorToHSV(p, hsv)
            val w = (hsv[1] * hsv[2]).toDouble()
            x += Math.cos(Math.toRadians(hsv[0].toDouble())) * w
            y += Math.sin(Math.toRadians(hsv[0].toDouble())) * w
            weight += w
        }
        if (n == 0 || weight / n < 0.12) return null
        return ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360).toFloat()
    }
}
