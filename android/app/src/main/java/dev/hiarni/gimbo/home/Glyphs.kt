package dev.hiarni.gimbo.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.material.icons.Icons as MIcons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath

/** Eingebaute Symbole, gespeichert als „glyph:name:RRGGBB:stil“; Namen nie umbenennen (stehen in Sicherungen), ein unbekannter zeigt das normale Symbol. */
object Glyphs {
    val ALL: List<Pair<String, ImageVector>> by lazy {
        listOf(
            "phone" to MIcons.Rounded.Call, "sms" to MIcons.Rounded.Sms, "chat" to MIcons.AutoMirrored.Rounded.Chat, "forum" to MIcons.Rounded.Forum,
            "mail" to MIcons.Rounded.Email, "send" to MIcons.AutoMirrored.Rounded.Send, "web" to MIcons.Rounded.Language, "public" to MIcons.Rounded.Public,
            "camera" to MIcons.Rounded.CameraAlt, "photos" to MIcons.Rounded.PhotoLibrary, "image" to MIcons.Rounded.Image, "video" to MIcons.Rounded.Videocam,
            "music" to MIcons.Rounded.MusicNote, "headphones" to MIcons.Rounded.Headphones, "play" to MIcons.Rounded.PlayCircle, "movie" to MIcons.Rounded.Movie,
            "tv" to MIcons.Rounded.LiveTv, "radio" to MIcons.Rounded.Radio, "mic" to MIcons.Rounded.Mic, "map" to MIcons.Rounded.Map,
            "navigation" to MIcons.Rounded.Navigation, "place" to MIcons.Rounded.Place, "calendar" to MIcons.Rounded.Event, "clock" to MIcons.Rounded.Schedule,
            "alarm" to MIcons.Rounded.Alarm, "calculator" to MIcons.Rounded.Calculate, "settings" to MIcons.Rounded.Settings, "build" to MIcons.Rounded.Build,
            "cloud" to MIcons.Rounded.Cloud, "folder" to MIcons.Rounded.Folder, "note" to MIcons.Rounded.Description, "book" to MIcons.AutoMirrored.Rounded.MenuBook,
            "edit" to MIcons.Rounded.Edit, "cart" to MIcons.Rounded.ShoppingCart, "store" to MIcons.Rounded.Storefront, "wallet" to MIcons.Rounded.AccountBalanceWallet,
            "card" to MIcons.Rounded.CreditCard, "bank" to MIcons.Rounded.AccountBalance, "games" to MIcons.Rounded.SportsEsports, "fitness" to MIcons.Rounded.FitnessCenter,
            "run" to MIcons.AutoMirrored.Rounded.DirectionsRun, "heart" to MIcons.Rounded.Favorite, "health" to MIcons.Rounded.LocalHospital, "food" to MIcons.Rounded.Restaurant,
            "cafe" to MIcons.Rounded.LocalCafe, "car" to MIcons.Rounded.DirectionsCar, "bus" to MIcons.Rounded.DirectionsBus, "train" to MIcons.Rounded.Train,
            "flight" to MIcons.Rounded.Flight, "home" to MIcons.Rounded.Home, "work" to MIcons.Rounded.Work, "school" to MIcons.Rounded.School,
            "pets" to MIcons.Rounded.Pets, "sun" to MIcons.Rounded.WbSunny, "night" to MIcons.Rounded.NightsStay, "lock" to MIcons.Rounded.Lock,
            "key" to MIcons.Rounded.VpnKey, "security" to MIcons.Rounded.Security, "wifi" to MIcons.Rounded.Wifi, "bluetooth" to MIcons.Rounded.Bluetooth,
            "download" to MIcons.Rounded.Download, "translate" to MIcons.Rounded.Translate, "news" to MIcons.AutoMirrored.Rounded.Article, "people" to MIcons.Rounded.Groups,
            "person" to MIcons.Rounded.Person, "star" to MIcons.Rounded.Star, "bolt" to MIcons.Rounded.Bolt, "idea" to MIcons.Rounded.Lightbulb,
            "brush" to MIcons.Rounded.Brush, "palette" to MIcons.Rounded.Palette, "code" to MIcons.Rounded.Code, "search" to MIcons.Rounded.Search,
            "bell" to MIcons.Rounded.Notifications, "apps" to MIcons.Rounded.Apps, "android" to MIcons.Rounded.Android, "qr" to MIcons.Rounded.QrCode,
        )
    }
    private val byName by lazy { ALL.toMap() }

    /** Angesagter Name eines Symbols (TalkBack); die Kennung selbst ist englisch und bleibt so (steht in Sicherungen). */
    fun spokenName(name: String): String = when (name) {
        "phone" -> t("Telefon", "Phone"); "sms" -> t("SMS", "SMS"); "chat" -> t("Chat", "Chat"); "forum" -> t("Forum", "Forum")
        "mail" -> t("E-Mail", "Email"); "send" -> t("Senden", "Send"); "web" -> t("Web", "Web"); "public" -> t("Weltkugel", "Globe")
        "camera" -> t("Kamera", "Camera"); "photos" -> t("Fotos", "Photos"); "image" -> t("Bild", "Image"); "video" -> t("Video", "Video")
        "music" -> t("Musik", "Music"); "headphones" -> t("Kopfhörer", "Headphones"); "play" -> t("Abspielen", "Play"); "movie" -> t("Film", "Movie")
        "tv" -> t("Fernsehen", "TV"); "radio" -> t("Radio", "Radio"); "mic" -> t("Mikrofon", "Microphone"); "map" -> t("Karte", "Map")
        "navigation" -> t("Navigation", "Navigation"); "place" -> t("Ort", "Place"); "calendar" -> t("Kalender", "Calendar"); "clock" -> t("Uhr", "Clock")
        "alarm" -> t("Wecker", "Alarm"); "calculator" -> t("Rechner", "Calculator"); "settings" -> t("Einstellungen", "Settings"); "build" -> t("Werkzeug", "Tools")
        "cloud" -> t("Cloud", "Cloud"); "folder" -> t("Ordner", "Folder"); "note" -> t("Notiz", "Note"); "book" -> t("Buch", "Book")
        "edit" -> t("Bearbeiten", "Edit"); "cart" -> t("Einkaufswagen", "Cart"); "store" -> t("Laden", "Store"); "wallet" -> t("Geldbörse", "Wallet")
        "card" -> t("Karte (Zahlung)", "Card"); "bank" -> t("Bank", "Bank"); "games" -> t("Spiele", "Games"); "fitness" -> t("Fitness", "Fitness")
        "run" -> t("Laufen", "Running"); "heart" -> t("Herz", "Heart"); "health" -> t("Gesundheit", "Health"); "food" -> t("Essen", "Food")
        "cafe" -> t("Café", "Café"); "car" -> t("Auto", "Car"); "bus" -> t("Bus", "Bus"); "train" -> t("Zug", "Train")
        "flight" -> t("Flug", "Flight"); "home" -> t("Zuhause", "Home"); "work" -> t("Arbeit", "Work"); "school" -> t("Schule", "School")
        "pets" -> t("Haustiere", "Pets"); "sun" -> t("Sonne", "Sun"); "night" -> t("Nacht", "Night"); "lock" -> t("Schloss", "Lock")
        "key" -> t("Schlüssel", "Key"); "security" -> t("Sicherheit", "Security"); "wifi" -> t("WLAN", "Wi-Fi"); "bluetooth" -> t("Bluetooth", "Bluetooth")
        "download" -> t("Download", "Download"); "translate" -> t("Übersetzen", "Translate"); "news" -> t("Nachrichten", "News"); "people" -> t("Gruppe", "Group")
        "person" -> t("Person", "Person"); "star" -> t("Stern", "Star"); "bolt" -> t("Blitz", "Flash"); "idea" -> t("Idee", "Idea")
        "brush" -> t("Pinsel", "Brush"); "palette" -> t("Farbpalette", "Palette"); "code" -> t("Code", "Code"); "search" -> t("Suche", "Search")
        "bell" -> t("Glocke", "Bell"); "apps" -> t("Apps", "Apps"); "android" -> t("Android", "Android"); "qr" -> t("QR-Code", "QR code")
        else -> name
    }

    /** Farben zur Auswahl (ohne „#“), die erste ist der Gimbo-Akzent. */
    val COLORS = listOf("4A68C9", "2F8FD8", "0EA5B7", "2FA36B", "E0A32E", "F08A24", "E5484D", "D9468F", "8B5CF6", "5A6378")

    /** Name einer dieser Farben (auch mit „#“) für TalkBack; sonst der Farbwert. */
    fun colorName(hex: String): String = when (hex.removePrefix("#").uppercase()) {
        "4A68C9" -> t("Blau", "Blue"); "2F8FD8" -> t("Himmelblau", "Sky blue"); "0EA5B7" -> t("Türkis", "Teal"); "2FA36B" -> t("Grün", "Green")
        "E0A32E" -> t("Gelb", "Yellow"); "F08A24" -> t("Orange", "Orange"); "E5484D" -> t("Rot", "Red"); "D9468F" -> t("Pink", "Pink")
        "8B5CF6" -> t("Violett", "Violet"); "5A6378" -> t("Grau", "Grey"); else -> hex
    }
    /** fill = Farbfläche, weißes Zeichen · tonal = helle Fläche, farbiges Zeichen · dark = dunkle Fläche, farbiges Zeichen. */
    val STYLES = listOf("fill", "tonal", "dark")

    fun spec(name: String, color: String, style: String) = "glyph:$name:$color:$style"

    fun vector(name: String): ImageVector? = byName[name]

    /** (Bild, Farbe als ARGB, Stil) oder null, wenn das Format nicht stimmt oder der Name unbekannt ist. */
    fun parse(spec: String): Triple<ImageVector, Int, String>? {
        val p = spec.removePrefix("glyph:").split(':')
        if (p.size != 3 || p[2] !in STYLES || !Regex("[0-9A-Fa-f]{6}").matches(p[1])) return null
        val v = byName[p[0]] ?: return null
        return Triple(v, (0xFF000000 or p[1].toLong(16)).toInt(), p[2])
    }

    /** Fläche und Zeichen eines Stils (ARGB). */
    fun colors(color: Int, style: String): Pair<Int, Int> = when (style) {
        // Helle Fläche: zu blasse Zeichen (Gelb, Orange, Türkis …) schrittweise abdunkeln, bis sie 3 : 1 erreichen
        "tonal" -> mix(0xFFFFFFFF.toInt(), color, 0.16f).let { bg ->
            var k = 0f; var fg = color
            while (contrast(bg, fg) < 3f && k < 0.6f) { k += 0.05f; fg = mix(color, 0xFF000000.toInt(), k) }
            bg to fg
        }
        "dark" -> DARK to mix(color, 0xFFFFFFFF.toInt(), 0.25f)
        // Farbfläche: auf hellen Farben ist ein weißes Zeichen kaum lesbar, dann das dunkle der Gimbo-Symbole
        else -> color to (if (contrast(color, 0xFFFFFFFF.toInt()) >= 3f) 0xFFFFFFFF.toInt() else DARK)
    }

    private const val DARK = 0xFF1E2330.toInt()

    /** Kontrastverhältnis nach WCAG (1 bis 21). */
    internal fun contrast(a: Int, b: Int): Float {
        fun lum(c: Int): Double {
            fun ch(s: Int) = ((c shr s) and 0xFF) / 255.0
            fun lin(v: Double) = if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * lin(ch(16)) + 0.7152 * lin(ch(8)) + 0.0722 * lin(ch(0))
        }
        val (x, y) = lum(a) to lum(b)
        return ((maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)).toFloat()
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt() and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** [fg], wenn es auf [bg] zu lesen ist, sonst Weiß oder das dunkle Grau der Gimbo-Symbole. */
    internal fun readable(bg: Int, fg: Int): Int = if (contrast(bg, fg) >= 3f) fg else if (contrast(bg, 0xFFFFFFFF.toInt()) >= 3f) 0xFFFFFFFF.toInt() else DARK

    /** Als Bild in [px] und Symbolform [shape] (wie die App-Symbole); [ground]: eigener Hintergrund, 0 = keiner ([IconLook.ground]). */
    fun render(spec: String, px: Int, shape: String, ground: Int? = null): Bitmap? {
        val (vec, color, style) = parse(spec) ?: return null
        val own = colors(color, style)
        val bg = ground ?: own.first
        // Ohne Fläche trägt das Zeichen die gewählte Farbe, sonst bliebe von „Farbig“ nur Weiß
        val fg = when { ground == null -> own.second; ground == 0 -> if (style == "fill") color else own.second; else -> readable(bg, own.second) }
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bg }
        if (ground != 0) c.drawPath(Icons.shapePath(shape, px.toFloat()), paint)
        val g = px * (if (ground == 0) 0.84f else 0.54f)
        c.save()
        c.translate((px - g) / 2f, (px - g) / 2f)
        c.scale(g / vec.viewportWidth, g / vec.viewportHeight)
        paint.color = fg
        draw(c, vec.root, paint, fg)
        c.restore()
        return b
    }

    private fun draw(c: Canvas, group: VectorGroup, paint: Paint, fg: Int) {
        for (n in group) when (n) {
            is VectorGroup -> draw(c, n, paint, fg)
            is VectorPath -> {
                val path = PathParser().addPathNodes(n.pathData).toPath().asAndroidPath()
                path.fillType = if (n.pathFillType == PathFillType.EvenOdd) android.graphics.Path.FillType.EVEN_ODD else android.graphics.Path.FillType.WINDING
                paint.color = fg
                paint.alpha = (n.fillAlpha * 255).toInt().coerceIn(0, 255)
                c.drawPath(path, paint)
            }
        }
    }
}
