package dev.hiarni.gimbo.home

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/** Rechnen und Umrechnen in der Suche, offline. Nur reine Funktionen, damit sie testbar sind. */
object Calc {
    private const val NUM = "(-?\\d+(?:[.,]\\d+)?)"
    private val PERCENT_OF = Regex("^$NUM\\s*%\\s*(?:von|of)\\s*$NUM$")
    private val CONVERT = Regex("^$NUM\\s*([a-zäöüßµ°²/]+\\d?)\\s+(?:in|to|nach|zu|=)\\s+([a-zäöüßµ°²/]+\\d?)$")
    // Kein „:“: „12:30“ ist eine Uhrzeit, keine Rechnung
    private val EXPR_CHARS = Regex("^[0-9.,+\\-*/^()%\\s×÷x]+$")

    /**
     * „12/24/2025“, „3/4/25“, „22-12-2024“: Tag und Monat in beliebiger Reihenfolge; „60/3/10“ bleibt eine Rechnung.
     * Mit Bindestrich nur mit vierstelligem Jahr: „20-10-10“ oder „100-20-5“ sind Rechnungen.
     */
    private fun slashDate(t: String): Boolean {
        val (a, b) = (Regex("(\\d{1,2})/(\\d{1,2})/\\d{2,4}").matchEntire(t) ?: Regex("(\\d{1,2})-(\\d{1,2})-\\d{4}").matchEntire(t))?.destructured ?: return false
        val x = a.toInt()
        val y = b.toInt()
        return x in 1..31 && y in 1..31 && minOf(x, y) <= 12
    }

    /** Ergebnis als „Ausdruck = Wert“-Paar oder null, wenn es keine Rechnung ist. */
    fun eval(query: String, locale: Locale = Locale.getDefault()): Pair<String, String>? {
        if (query.length > 80 || query.none { it.isDigit() }) return null
        val q = NUMBER.replace(query.trim().lowercase(Locale.ROOT)) { plain(it.value, locale) }
        PERCENT_OF.matchEntire(q)?.let { m ->
            val a = num(m.groupValues[1]) ?: return null
            val b = num(m.groupValues[2]) ?: return null
            return query.trim() to format(a / 100 * b, locale)
        }
        // Die einzige Einheit mit Leerzeichen
        CONVERT.matchEntire(q.replace("fl oz", "floz"))?.let { m ->
            val v = num(m.groupValues[1]) ?: return null
            val from = unit(m.groupValues[2]) ?: return null
            val to = unit(m.groupValues[3]) ?: return null
            val r = convert(v, from, to) ?: return null
            return "${format(v, locale)} ${from.symbol}" to "${format(r, locale)} ${to.symbol}"
        }
        if (!EXPR_CHARS.matches(q)) return null
        // Nur mit Rechenzeichen zwischen Zahlen; „-5“ oder „2024“ allein ist keine Rechnung
        val e = q.replace('×', '*').replace('x', '*').replace('÷', '/').replace(',', '.')
        if (!Regex("\\d\\s*[+\\-*/^%]|[)%]\\s*[+\\-*/^]|\\(").containsMatchIn(e)) return null
        // Telefonnummern und Datumsangaben („0711-123456“, „2024-12-22“) sind keine Rechnung: nur Ziffern und Bindestriche,
        // dabei eine Gruppe mit führender Null oder ein ganzes Datum; „100-20-5“ und „1500-30“ rechnen weiter
        val t = e.trim()
        // Ebenso mit Schrägstrich („0711/123456“, „12/24/2025“)
        // Auch mit Leerzeichen am Trenner („0711 / 123456“) und international („+49-711-123456“)
        val tight = t.replace(Regex("\\s*([-/])\\s*"), "$1")
        if (Regex("\\d+([-/]\\d+)+").matches(tight) && tight.split('-', '/').any { it.length > 1 && it[0] == '0' }) return null
        if (Regex("\\+\\d{1,3}([-/]\\d+){2,}").matches(tight) && tight.count { it.isDigit() } >= 8) return null
        if (Regex("\\+\\d{1,3}[-/]\\d{7,}").matches(tight)) return null
        if (Regex("\\d+([-/]\\d+)+").matches(t) &&
            (Regex("\\d{4}-\\d{1,2}-\\d{1,2}|\\d{4}/(0?[1-9]|1[0-2])/(0?[1-9]|[12]\\d|3[01])").matches(t) || slashDate(t))) return null
        val v = runCatching { Parser(e).run() }.getOrNull() ?: return null
        if (!v.isFinite()) return null
        return query.trim() to format(v, locale)
    }

    private fun num(s: String) = s.replace(',', '.').toDoubleOrNull()

    private val NUMBER = Regex("\\d+(?:[.,]\\d+)+")

    /** Zahl mit Trennzeichen in die Form „1234.5“: Tausendertrenner der Sprache (genau 3 Ziffern danach) fallen weg,
     *  ein einzelnes übriges Trennzeichen ist das Komma. Stehen beide da, ist das letzte das Komma („12,345.5“, „12.345,5“). */
    internal fun plain(n: String, locale: Locale): String {
        val dec = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val group = if (dec == ',') '.' else ','
        if ('.' in n && ',' in n) {
            val last = n.indexOfLast { it == '.' || it == ',' }
            return n.substring(0, last).filter { it.isDigit() } + "." + n.substring(last + 1)
        }
        val sep = if ('.' in n) '.' else ','
        val parts = n.split(sep)
        return when {
            // „0.125“ und „1234.567“ sind nie Tausendergruppen
            sep == group && parts[0].length <= 3 && parts.drop(1).all { it.length == 3 } && parts[0].any { it != '0' } -> parts.joinToString("")
            parts.size == 2 -> parts[0] + "." + parts[1]
            else -> n
        }
    }

    fun format(v: Double, locale: Locale): String {
        val f = java.text.NumberFormat.getInstance(locale)
        f.maximumFractionDigits = when { abs(v) >= 1e6 -> 2; abs(v) >= 1 -> 6; else -> 10 }
        f.isGroupingUsed = abs(v) >= 10000
        return if (abs(v) >= 1e15 || (v != 0.0 && abs(v) < 1e-9)) String.format(locale, "%.6g", v) else f.format(v + 0.0) // + 0.0: „-5*0“ ist 0, nicht -0
    }

    /** Punkt vor Strich, Potenz rechts, „%“ hinter einer Zahl teilt durch 100. */
    private class Parser(val s: String) {
        var i = 0
        fun run(): Double { val v = expr(); skip(); require(i == s.length); return v }
        private fun skip() { while (i < s.length && s[i] == ' ') i++ }
        private fun peek(): Char { skip(); return if (i < s.length) s[i] else '\u0000' }
        /** „240+19%“ wie jeder Taschenrechner: 19 % von 240 dazu. */
        private fun expr(): Double {
            var v = term()
            var big = abs(v)
            // Bisher nur ganze Zahlen, die genau darstellbar sind: kein Rundungsrest, es zählt nur das Zwischenergebnis
            var exact = v % 1.0 == 0.0 && big < 9e15
            while (true) {
                val op = peek()
                if (op != '+' && op != '-') return v
                i++
                val r = term()
                // Nur eine Prozentzahl allein: in „100+50*10%“ gehört das Prozent zum Produkt (105, nicht 600)
                val pct = alone && s.substring(0, i).trimEnd().endsWith('%')
                val d = if (pct) v * r else r
                big = maxOf(big, abs(d))
                v = clean(if (op == '+') v + d else v - d, big)
                exact = exact && d % 1.0 == 0.0 && maxOf(big, abs(v)) < 9e15
                if (exact) big = abs(v)
                // „20-19,9-0,1“ geht auf: der Rundungsrest von Kommazahlen (1,4e-15) ist 0. Ganze Ergebnisse sind keiner,
                // auch nicht neben sehr großen Zahlen, und nach einer 0 zählen die bisherigen Summanden nicht mehr
                if (v == 0.0 || (v % 1.0 != 0.0 && abs(v) < big * 1e-15)) { v = 0.0; big = 0.0 }
            }
        }
        /** Kürzeste Kommazahl innerhalb der Genauigkeit des größten Summanden: „1234567,89-1234567“ ist 0,89, nicht 0,8899999999. */
        private fun clean(v: Double, big: Double): Double {
            if (v % 1.0 == 0.0) return v
            for (n in 0..10) {
                val r = java.math.BigDecimal(v).setScale(n, java.math.RoundingMode.HALF_EVEN).toDouble()
                if (abs(r - v) <= Math.ulp(big)) return r
            }
            return v
        }
        /** Ob der zuletzt gelesene Summand ohne Mal, Geteilt und Hoch dasteht (in Klammern zählt nicht). */
        private var alone = false
        private var power = false
        private fun term(): Double {
            var v = factor()
            var single = !power
            while (true) when (peek()) { '*' -> { i++; v *= factor(); single = false }; '/' -> { i++; v /= factor(); single = false }; else -> { alone = single; return v } }
        }
        private fun factor(): Double {
            val b = unary()
            return if (peek() == '^') { i++; Math.pow(b, factor()).also { power = true } } else b
        }
        private fun unary(): Double {
            return when (peek()) {
                // Vorzeichen bindet schwächer als die Potenz: -2^2 = -4
                '-' -> { i++; -factor() }
                '+' -> { i++; factor() }
                else -> { var v = atom(); while (peek() == '%') { i++; v /= 100 }; v }
            }
        }
        private fun atom(): Double {
            if (peek() == '(') { i++; val v = expr(); require(peek() == ')'); i++; power = false; return v }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > st)
            power = false
            return s.substring(st, i).toDouble()
        }
    }

    class Unit(val dim: String, val factor: Double, val symbol: String)

    private val UNITS: Map<String, Unit> = buildMap {
        fun add(dim: String, f: Double, sym: String, vararg names: String) { val u = Unit(dim, f, sym); for (n in names) put(n, u); put(sym.lowercase(Locale.ROOT), u) }
        add("len", 0.001, "mm", "millimeter", "millimetre"); add("len", 0.01, "cm", "zentimeter", "centimeter", "centimetre"); add("len", 1.0, "m", "meter", "metre")
        add("len", 1000.0, "km", "kilometer", "kilometre"); add("len", 0.0254, "in", "zoll", "inch", "inches"); add("len", 0.3048, "ft", "fuß", "fuss", "feet", "foot")
        add("len", 0.9144, "yd", "yard", "yards"); add("len", 1609.344, "mi", "meile", "meilen", "mile", "miles")
        add("mass", 1e-6, "mg", "milligramm"); add("mass", 0.001, "g", "gramm", "gram"); add("mass", 1.0, "kg", "kilo", "kilogramm", "kilogram")
        add("mass", 1000.0, "t", "tonne", "tonnen"); add("mass", 0.028349523125, "oz", "unze", "unzen", "ounce", "ounces")
        add("mass", 0.45359237, "lb", "lbs", "pfund", "pound", "pounds")
        add("vol", 0.001, "ml", "milliliter"); add("vol", 0.1, "dl", "deziliter"); add("vol", 1.0, "l", "liter", "litre")
        add("vol", 3.785411784, "gal", "gallone", "gallonen", "gallon", "gallons"); add("vol", 0.0295735295625, "fl oz", "floz")
        add("speed", 1 / 3.6, "km/h", "kmh"); add("speed", 1.0, "m/s"); add("speed", 0.44704, "mph"); add("speed", 0.514444, "kn", "knoten", "knots")
        add("area", 1.0, "m²", "m2", "qm"); add("area", 1e6, "km²", "km2"); add("area", 10000.0, "ha", "hektar", "hectare"); add("area", 4046.8564224, "acre", "acres")
        add("data", 1.0, "B", "byte", "bytes"); add("data", 1e3, "KB", "kilobyte"); add("data", 1e6, "MB", "megabyte"); add("data", 1e9, "GB", "gigabyte"); add("data", 1e12, "TB", "terabyte")
        add("time", 1.0, "s", "sek", "sekunde", "sekunden", "sec", "second"); add("time", 60.0, "min", "minute", "minuten"); add("time", 3600.0, "h", "std", "stunde", "stunden", "hour", "hr", "hrs")
        add("time", 86400.0, "d", "tag", "tage", "day", "days")
        add("temp", 0.0, "°C", "c", "celsius"); add("temp", 1.0, "°F", "f", "fahrenheit"); add("temp", 2.0, "K", "k", "kelvin")
    }

    /** Auch gebeugt: „Kilometern“, „Tagen“, „meters“ (nur ausgeschriebene Wörter, sonst würde aus „ms“ ein Meter). */
    private fun unit(s: String): Unit? = UNITS[s] ?: if (s.length >= 4 && (s.endsWith('n') || s.endsWith('s'))) UNITS[s.dropLast(1)] else null

    private fun convert(v: Double, a: Unit, b: Unit): Double? {
        if (a.dim != b.dim) return null
        if (a.dim != "temp") return v * a.factor / b.factor
        val c = when (a.symbol) { "°F" -> (v - 32) * 5 / 9; "K" -> v - 273.15; else -> v }
        return when (b.symbol) { "°F" -> c * 9 / 5 + 32; "K" -> c + 273.15; else -> c }
    }
}

/** Seiten der Android-Einstellungen, gefunden über Namen in beiden Sprachen. */
object SettingsSearch {
    class Page(val de: String, val en: String, val action: String, val words: String = "") {
        val label get() = t(de, en)
    }

    val PAGES = listOf(
        Page("WLAN", "Wi-Fi", AndroidSettings.ACTION_WIFI_SETTINGS, "wifi wlan internet netzwerk network"),
        Page("Bluetooth", "Bluetooth", AndroidSettings.ACTION_BLUETOOTH_SETTINGS, "kopfhörer headphones"),
        Page("Netzwerk und Internet", "Network & internet", AndroidSettings.ACTION_WIRELESS_SETTINGS, "mobile daten sim hotspot"),
        Page("Flugmodus", "Airplane mode", AndroidSettings.ACTION_AIRPLANE_MODE_SETTINGS, "flugzeug"),
        Page("Datennutzung", "Data usage", if (android.os.Build.VERSION.SDK_INT >= 28) AndroidSettings.ACTION_DATA_USAGE_SETTINGS else AndroidSettings.ACTION_DATA_ROAMING_SETTINGS, "roaming mobile daten"),
        Page("NFC", "NFC", AndroidSettings.ACTION_NFC_SETTINGS, "bezahlen pay"),
        Page("Display", "Display", AndroidSettings.ACTION_DISPLAY_SETTINGS, "anzeige helligkeit brightness bildschirm screen dunkel dark"),
        Page("Ton", "Sound", AndroidSettings.ACTION_SOUND_SETTINGS, "lautstärke volume klingelton ringtone vibration"),
        Page("Nicht stören", "Do not disturb", "android.settings.ZEN_MODE_SETTINGS", "dnd ruhe"),
        Page("Benachrichtigungen", "Notifications", "android.settings.NOTIFICATION_SETTINGS", "mitteilungen"),
        Page("Akku", "Battery", Intent.ACTION_POWER_USAGE_SUMMARY, "batterie energie power"),
        Page("Speicher", "Storage", AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS, "platz space"),
        Page("Apps", "Apps", AndroidSettings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "anwendungen applications"),
        Page("Standard-Apps", "Default apps", AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, "launcher browser"),
        Page("Standort", "Location", AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS, "gps ort"),
        Page("Sicherheit", "Security", AndroidSettings.ACTION_SECURITY_SETTINGS, "sperre lock fingerabdruck fingerprint pin passwort"),
        Page("Datenschutz", "Privacy", AndroidSettings.ACTION_PRIVACY_SETTINGS, "berechtigungen permissions"),
        Page("Bedienungshilfen", "Accessibility", AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS, "barrierefrei schrift font"),
        Page("Datum und Uhrzeit", "Date & time", AndroidSettings.ACTION_DATE_SETTINGS, "zeit time zeitzone"),
        Page("Sprache", "Language", AndroidSettings.ACTION_LOCALE_SETTINGS, "language"),
        Page("Tastatur", "Keyboard", AndroidSettings.ACTION_INPUT_METHOD_SETTINGS, "eingabe input"),
        Page("Konten", "Accounts", AndroidSettings.ACTION_SYNC_SETTINGS, "sync google"),
        Page("Entwickleroptionen", "Developer options", AndroidSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "developer usb debugging"),
        Page("Über das Telefon", "About phone", AndroidSettings.ACTION_DEVICE_INFO_SETTINGS, "info version modell model"),
        Page("Einstellungen", "Settings", AndroidSettings.ACTION_SETTINGS, "system"),
    )

    /** Höchstens [max] Seiten, beste Treffer zuerst; erst ab 2 Zeichen. */
    fun find(query: String, max: Int = 3): List<Page> {
        if (query.trim().length < 2) return emptyList()
        return PAGES.mapNotNull { p ->
            val r = listOf(p.de, p.en).map { Search.rank(it, query) }.filter { it >= 0 }.minOrNull()
                ?: p.words.split(' ').map { Search.rank(it, query) }.filter { it >= 0 }.minOrNull()?.plus(3)
            r?.let { p to it }
        }.sortedBy { it.second }.take(max).map { it.first }
    }

    fun open(ctx: Context, p: Page) {
        if (!Actions.open(ctx, Intent(p.action))) Actions.open(ctx, Intent(AndroidSettings.ACTION_SETTINGS))
    }
}

/** Verknüpfungen aller Apps; einmal geladen, solange die Suche offen ist (höchstens eine halbe Minute alt). */
object ShortcutSearch {
    /** [cls]: Aktivität, zu der die Verknüpfung gehört (null: unbekannt); [app]: Name der App zum Anzeigen. */
    /** [onlyPinned]: weder dynamisch noch fest in der App, nur angeheftet; zählt nur, solange sie wirklich auf dem Startbildschirm liegt. */
    class Hit(val pkg: String, val id: String, val serial: Long, val label: String, val cls: String?, val app: String = "", val onlyPinned: Boolean = false)

    @Volatile private var cache: Pair<Long, List<Hit>>? = null
    @Volatile private var stampOf = 0L

    fun find(query: String, max: Int = 4): List<Hit> {
        if (query.trim().length < 2) return emptyList()
        val now = android.os.SystemClock.uptimeMillis()
        // Gilt höchstens 30 s und nur, solange sich weder Verknüpfungen noch Apps geändert haben
        val stamp = Apps.shortcutsVersion.intValue.toLong() * 31 + System.identityHashCode(Apps.list.value)
        val all = cache?.takeIf { now - it.first < 30_000 && stampOf == stamp }?.second ?: Apps.allShortcuts(pinned = true).map { sc ->
            Hit(sc.`package`, sc.id, Apps.serial(sc.userHandle), sc.shortLabel.toString(), sc.activity?.className,
                onlyPinned = sc.isPinned && !sc.isDynamic && !sc.isDeclaredInManifest)
        }.also { cache = now to it; stampOf = stamp }
        // Verknüpfungen ausgeblendeter Apps nur, wenn die Suche Ausgeblendete finden darf (nie bei geschützter Liste)
        val s = Store.settings.value
        val open = s.searchHidden && !s.protectHidden
        val block = if (open) emptySet() else hiddenPackages(Apps.list.value.map { it.key }, s.hidden)
        // Auch einzeln geschützte Startsymbole eines Pakets, das noch andere hat: deren eigene Verknüpfungen bleiben weg
        val own = if (open) emptySet() else s.hidden
        // Nur angeheftete, die nicht mehr auf dem Startbildschirm liegen (eine Sicherung hält sie noch angeheftet): keine Treffer mehr
        val placed = pinTargets(s, Store.items.value)
        return Search.filter(all.filter { "${it.pkg}#${it.serial}" !in block && "${it.pkg}/${it.cls}#${it.serial}" !in own &&
            (!it.onlyPinned || placed[it.pkg to it.serial]?.contains(it.id) == true) }, query) { it.label }.take(max)
            // Name erst jetzt: er hängt an der Sperre (gesperrt nie der eines geschützten Eintrags)
            .map { Hit(it.pkg, it.id, it.serial, it.label, it.cls, Apps.entryOf(it.pkg, it.serial, it.cls)?.let(Apps::label) ?: it.pkg) }
    }
}

/** Dateien nur mit Erlaubnis und nur, wenn eingeschaltet. Gelesen wird allein der Index des Systems (Name, Art, Ordner); nichts wird gespeichert. */
object FileSearch {
    class Hit(val name: String, val uri: Uri, val mime: String, val where: String, val thumb: androidx.compose.ui.graphics.ImageBitmap? = null)

    /** Zeichen nach Art der Datei, wenn es kein Vorschaubild gibt. */
    fun glyph(mime: String) = when {
        mime.startsWith("image/") -> Ic.Image
        mime.startsWith("video/") -> Ic.Video
        mime.startsWith("audio/") -> Ic.Music
        else -> Ic.File
    }

    fun allowed(ctx: Context) = if (android.os.Build.VERSION.SDK_INT >= 30) android.os.Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Ab Android 11 die Systemseite „Zugriff auf alle Dateien“ für Gimbo Home. */
    @androidx.annotation.RequiresApi(30)
    fun settingsIntent(ctx: Context): Intent =
        Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, ("package:" + ctx.packageName).toUri())

    /** Installationsdateien bleiben draußen: geöffnet ginge die Installation mit dem Installationsrecht von Gimbo Home (für eigene Updates) ohne Rückfrage zur Quelle. */
    private const val APK = "application/vnd.android.package-archive"

    /** So viele Zeilen werden gelesen und nach Trefferart sortiert, bevor die besten gezeigt werden. */
    private const val SCAN = 60

    fun find(ctx: Context, query: String, max: Int = 5, signal: android.os.CancellationSignal? = null): List<Hit> {
        val q = query.trim()
        if (q.length < 2 || !allowed(ctx)) return emptyList()
        val files = android.provider.MediaStore.Files.getContentUri("external")
        val name = android.provider.MediaStore.MediaColumns.DISPLAY_NAME
        val mime = android.provider.MediaStore.MediaColumns.MIME_TYPE
        @Suppress("DEPRECATION")
        val path = if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.MediaStore.MediaColumns.RELATIVE_PATH else android.provider.MediaStore.MediaColumns.DATA
        val forms = likeForms(q)
        class Row(val name: String, val uri: Uri, val type: String, val path: String)
        val rows = ArrayList<Row>()
        runCatching {
            // Ordner haben keine Art; versteckte Dateien (Punkt am Anfang) bleiben draußen
            ctx.contentResolver.query(files, arrayOf(android.provider.BaseColumns._ID, name, mime, path),
                "(" + forms.joinToString(" OR ") { "$name LIKE ? ESCAPE '\\'" } + ") AND $mime IS NOT NULL AND $mime != '$APK' AND $name NOT LIKE '.%'", forms.toTypedArray(),
                android.provider.MediaStore.MediaColumns.DATE_MODIFIED + " DESC", signal)?.use { c ->
                // Mehr lesen als gezeigt wird (ohne Vorschau, das ist billig): dann zählt die Trefferart, nicht nur das Datum
                while (c.moveToNext() && rows.size < SCAN && signal?.isCanceled != true) {
                    val n = c.getString(1) ?: continue
                    val p = c.getString(3).orEmpty().let { if (android.os.Build.VERSION.SDK_INT >= 29) it else it.substringBeforeLast('/').substringAfter("/0/") }
                    rows += Row(n, android.content.ContentUris.withAppendedId(files, c.getLong(0)), c.getString(2) ?: "*/*", p)
                }
            }
        }
        // Name beginnt mit der Eingabe vor Wortanfang vor irgendwo; innerhalb gleich gut bleibt das neueste vorn (stabil sortiert)
        return rows.sortedBy { Search.rank(it.name, q).let { r -> if (r < 0) 3 else r } }.take(max).map { r ->
            // Vorschau für Bilder, Videos und Musik (Albumbild); das System hält sie ohnehin bereit
            val small = if (signal?.isCanceled != true && android.os.Build.VERSION.SDK_INT >= 29 &&
                (r.type.startsWith("image/") || r.type.startsWith("video/") || r.type.startsWith("audio/")))
                runCatching { ctx.contentResolver.loadThumbnail(r.uri, android.util.Size(96, 96), signal).asImageBitmap() }.getOrNull() else null
            Hit(r.name.take(80), r.uri, r.type, r.path.trimEnd('/').take(60), small)
        }
    }

    fun open(ctx: Context, f: Hit) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(f.uri, f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Chooser.openGuarded(ctx, "file:" + f.mime.substringBefore('/'), f.name, i) { Apps.toast(ctx, t("Keine App für diese Datei", "No app for this file")) }
    }
}

/** Worauf sich die Suche beschränken lässt (Filter im Suchfeld). */
object SearchScope {
    private val contactsOk = androidx.compose.runtime.mutableStateOf(true)
    private val eventsOk = androidx.compose.runtime.mutableStateOf(true)
    private val filesOk = androidx.compose.runtime.mutableStateOf(true)
    private val shortcutsOk = androidx.compose.runtime.mutableStateOf(true)

    /** Erlaubnisse neu bestimmen, bei jeder Rückkehr zum Startbildschirm (im Hintergrund aufrufen). */
    fun refresh(ctx: Context) {
        contactsOk.value = runCatching { ContactSearch.allowed(ctx) }.getOrDefault(true)
        eventsOk.value = runCatching { EventSearch.allowed(ctx) }.getOrDefault(true)
        filesOk.value = runCatching { FileSearch.allowed(ctx) }.getOrDefault(true)
        // Verknüpfungen anderer Apps liest nur der Standard-Startbildschirm
        shortcutsOk.value = Apps.canShortcuts()
    }
    const val ALL = ""
    const val APPS = "apps"
    const val SHORTCUTS = "shortcuts"
    const val FOLDERS = "folders"
    const val CONTACTS = "contacts"
    const val EVENTS = "events"
    const val FILES = "files"
    const val SETTINGS = "settings"

    /** Nur die eingeschalteten Arten. */
    fun available(s: Settings) = buildList {
        add(ALL); add(APPS)
        if (s.searchShortcuts && shortcutsOk.value) add(SHORTCUTS)
        if (s.searchFolders) add(FOLDERS)
        // Ohne Erlaubnis (später entzogen) fände der Filter nie etwas; gemerkt statt bei jedem Tastendruck gefragt
        if (s.searchContacts && contactsOk.value) add(CONTACTS)
        if (s.searchEvents && eventsOk.value) add(EVENTS)
        if (s.searchFiles && filesOk.value) add(FILES)
        if (s.searchOwn || s.searchSettings) add(SETTINGS)
    }

    fun label(k: String) = when (k) {
        APPS -> t("Apps", "Apps")
        SHORTCUTS -> t("Verknüpfungen", "Shortcuts")
        FOLDERS -> t("Ordner", "Folders")
        CONTACTS -> t("Kontakte", "Contacts")
        EVENTS -> t("Termine", "Events")
        FILES -> t("Dateien", "Files")
        SETTINGS -> t("Einstellungen", "Settings")
        else -> t("Alles", "Everything")
    }

    fun icon(k: String) = when (k) {
        APPS -> Ic.Apps
        SHORTCUTS -> Ic.Link
        FOLDERS -> Ic.Folder
        CONTACTS -> Ic.Person
        EVENTS -> Ic.Calendar
        FILES -> Ic.File
        SETTINGS -> Ic.Settings
        else -> Ic.Search
    }

    /** Der Filter, der gerade gilt: nur eine eingeschaltete Art und nur, solange der Filter-Knopf da ist; sonst alles. */
    fun effective(k: String, s: Settings) = if (k != ALL && k in available(s) && (Action.FILTER in s.drawerSearchButtons || Action.FILTER in s.searchButtons)) k else ALL

    /** Text im leeren Suchfeld. */
    fun hint(k: String) = when (k) {
        ALL, APPS -> t("Apps suchen", "Search apps")
        else -> t("${label(k)} suchen", "Search ${label(k).lowercase()}")
    }
}

/** Der Teil von [label], auf den [query] passt, fett (ohne Groß/Klein und Akzente wie die Suche selbst). */
fun highlight(label: String, query: String): androidx.compose.ui.text.AnnotatedString {
    val q = Search.norm(query.trim())
    val l = Search.norm(label)
    val i = if (q.isEmpty() || l.length != label.length) -1 else Search.matchAt(l, q)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(label)
        if (i >= 0) addStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold), i, i + q.length)
    }
}

/** Seiten der eigenen Einstellungen, über Titel und Stichwörter. */
object OwnSettingsSearch {
    private val WORDS = listOf(
        "home" to "startbildschirm raster grid spalten reihen namen beschriftung labels schrift font sperren lock widget widgets stapel stack",
        "pages" to "seiten pages endlos loop übergang transition",
        "wallpaper" to "hintergrund wallpaper abdunkeln dim",
        "dock" to "dock leiste bar",
        "drawer" to "app-übersicht schublade drawer sortieren sort",
        "search" to "suche suchen search suchleiste suchfeld search bar rechner calculator kontakte contacts dateien files websuche web termine kalender events calendar adresse navigation route karten maps timer wecker alarm kürzel tippfehler verlauf history",
        "icons" to "symbole icons symbolpaket icon pack form shape größe size",
        "folders" to "ordner folder vorschau preview fenster",
        "groups" to "gruppen groups tabs kategorien categories",
        "gestures" to "gesten gestures wischen swipe doppelt tippen double tap finger",
        "badges" to "benachrichtigungsmarken marken punkte dots badges zahl",
        "look" to "darstellung aussehen erscheinungsbild thema theme dunkel dark hell light",
        "hidden" to "ausgeblendete apps verstecken hide hidden",
        "access" to "berechtigungen permissions akku battery standard default",
        "backup" to "sicherung backup wiederherstellen restore importieren import exportieren export",
        "about" to "über about version update aktualisierung",
    )

    fun find(query: String, max: Int = 2): List<String> {
        if (query.trim().length < 2) return emptyList()
        return WORDS.mapNotNull { (key, words) ->
            val r = Search.rank(settingsTitle(key), query).takeIf { it >= 0 } ?: words.split(' ').map { Search.rank(it, query) }.filter { it >= 0 }.minOrNull()?.plus(3)
            r?.let { key to it }
        }.sortedBy { it.second }.take(max).map { it.first }
    }
}

/** Rechenergebnis über den Apps; antippen kopiert es. */
@Composable
fun CalcRow(query: String) {
    val r = remember(query) { Calc.eval(query) } ?: return
    ResultCard(r.first, r.second)
}

/** Ein Ergebnis groß auf einer Karte (Rechner, Datum, Uhrzeit); antippen kopiert es. */
@Composable
internal fun ResultCard(title: String, value: String) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(shape).background(c.surface).border(1.dp, c.outlineVariant, shape)
            .clickable(onClickLabel = t("Kopieren", "Copy")) { copy(ctx, value) }.padding(start = 20.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.onSurfaceVariant, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Lange Zahlen kleiner und notfalls zweizeilig: ein abgeschnittenes Ergebnis wäre falsch
            val size = when { value.length <= 11 -> 34; value.length <= 17 -> 26; else -> 20 }
            Text(value, color = c.onSurface, fontSize = size.sp, lineHeight = (size * 1.2f).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Ic.Copy, null, tint = Accent, modifier = Modifier.padding(start = 14.dp).size(20.dp))
    }
}

internal fun copy(ctx: Context, s: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Gimbo Home", s))
    // Ab Android 13 zeigt das System selbst eine Bestätigung
    if (android.os.Build.VERSION.SDK_INT < 33) Apps.toast(ctx, t("Kopiert", "Copied"))
}

/** Was außer Apps gesucht wird, auf einen Blick: Ordner, Verknüpfungen, Kontakte, Termine, Dateien. */
internal data class Found(
    val scope: String = SearchScope.ALL,
    val store: Boolean = false,
    val folders: List<Item> = emptyList(),
    val shortcuts: List<ShortcutSearch.Hit> = emptyList(),
    val contacts: List<ContactSearch.Contact> = emptyList(),
    val files: List<FileSearch.Hit> = emptyList(),
    val events: List<EventSearch.Hit> = emptyList(),
    /** Kontakte, die ein Befehl meint („anna anrufen“, „navi anna“). */
    val people: List<ContactSearch.Contact> = emptyList(),
    /** Eine Karten-App ist da. */
    val maps: Boolean = false,
    /** Zu welcher Eingabe das gehört. */
    val query: String = "",
)

/** Unter den Apps, je Art ein Abschnitt mit Überschrift: Ordner, Verknüpfungen, Kontakte, Dateien, Einstellungen, Weitersuchen.
 *  Mit Filter nur diese Art, dafür mehr Treffer. */
@Composable
internal fun SearchExtras(query: String, found: Found?, text: Color, state: HomeState, scope: kotlinx.coroutines.CoroutineScope) {
    val s = Store.settings.value
    val only = SearchScope.effective(state.searchScope, s)
    fun wants(k: String) = only == SearchScope.ALL || only == k
    val many = only != SearchScope.ALL
    val pages = remember(query, s.searchSettings, only) { if (s.searchSettings && wants(SearchScope.SETTINGS)) SettingsSearch.find(query, if (many) 8 else 3) else emptyList() }
    val own = remember(query, s.searchOwn, only) { if (s.searchOwn && wants(SearchScope.SETTINGS)) OwnSettingsSearch.find(query, if (many) 8 else 2) else emptyList() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    @Suppress("NAME_SHADOWING") val found = found ?: Found()
    SearchSections(query, found, pages, own, density, text, state, scope)
}

/** Kontakte, Dateien, Verknüpfungen und Ordner zur Suche; in der App-Übersicht außerhalb der Liste gehalten. */
@Composable
internal fun rememberSearchFound(query: String, state: HomeState): Found {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val only = SearchScope.effective(state.searchScope, s)
    fun wants(k: String) = only == SearchScope.ALL || only == k
    val many = only != SearchScope.ALL
    @android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Fehlalarm: value wird zugewiesen
    // Auch Ausblenden und Schützen gehören dazu: sonst blieben Verknüpfungen einer eben geschützten App stehen
    // Auch das Ende des ersten App-Scans: bis dahin sperrt die Suche vorsichtshalber mehr, danach genau
    val loaded = Apps.list.value.isNotEmpty()
    val found by produceState(Found(), query, only, s.searchContacts, s.searchShortcuts, s.searchFolders, s.searchEvents, s.searchPlaces, s.searchCommands, s.searchCards, s.searchFiles, s.hidden, s.protectHidden, s.searchHidden, loaded) {
        // Anderer Filter: alte Abschnitte gleich weg, nicht erst nach der neuen Suche
        if (value.scope != only) value = Found(scope = only)
        // Eben ausgeblendet oder geschützt: Verknüpfungen dieser Apps sofort weg, nicht erst nach der neuen Suche
        val open = s.searchHidden && !s.protectHidden
        val block = if (open) emptySet() else hiddenPackages(Apps.list.value.map { it.key }, s.hidden)
        val own = if (open) emptySet() else s.hidden
        val gone = { h: ShortcutSearch.Hit -> "${h.pkg}#${h.serial}" in block || "${h.pkg}/${h.cls}#${h.serial}" in own }
        if (value.shortcuts.any(gone)) value = value.copy(shortcuts = value.shortcuts.filterNot(gone))
        delay(150) // erst wenn das Tippen kurz ruht
        val items = Store.items.value
        val max = if (many) 30 else 0
        // Eine neue Suche bricht die vorige ab (Datenbank und Vorschaubilder), sonst stauen sich Abfragen beim Tippen
        val signal = SearchWork.next()
        value = kotlinx.coroutines.coroutineScope {
            val work = async(Dispatchers.IO) { Found(
                scope = only,
                query = query,
                store = s.searchStore && !many && available(ctx, "store", storeSearch("x")),
                maps = available(ctx, "maps", Reach.geo("x")),
                people = if (s.searchContacts && !many) commandPeople(ctx, Commands.parse(query, s.searchCommands, false, s.searchPlaces), signal) else emptyList(),
                events = if (s.searchEvents && wants(SearchScope.EVENTS)) EventSearch.find(ctx, query, maxOf(max, 4), signal) else emptyList(),
                folders = if (!s.searchFolders || !wants(SearchScope.FOLDERS) || query.trim().length < 2) emptyList()
                    else Search.filter(items.filter { it.kind == Kind.FOLDER && !it.label.isNullOrBlank() }, query) { it.label.orEmpty() }.take(maxOf(max, 3)),
                shortcuts = if (s.searchShortcuts && wants(SearchScope.SHORTCUTS)) ShortcutSearch.find(query, maxOf(max, 4)) else emptyList(),
                contacts = if (s.searchContacts && wants(SearchScope.CONTACTS)) ContactSearch.find(ctx, query, maxOf(max, 4), signal) else emptyList(),
                files = if (s.searchFiles && wants(SearchScope.FILES)) FileSearch.find(ctx, query, maxOf(max, 5), signal) else emptyList(),
            ) }
            // Suche verlassen oder neue Eingabe: Abfrage und Vorschaubilder gleich abbrechen, nicht erst fertig laden und wegwerfen
            try { work.await() } finally { signal.cancel() }
        }
    }
    return found
}

@Composable
private fun SearchSections(query: String, found: Found, pages: List<SettingsSearch.Page>, own: List<String>, density: androidx.compose.ui.unit.Density,
                           text: Color, state: HomeState, scope: kotlinx.coroutines.CoroutineScope) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val many = SearchScope.effective(state.searchScope, s) != SearchScope.ALL
    val small = with(density) { 36.dp.roundToPx() }
    val badge = with(density) { 18.dp.roundToPx() }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        if (found.folders.isNotEmpty()) Section(t("Ordner", "Folders"), text) {
            val all = Store.items.value
            for (f in found.folders) key(f.id) {
                ExtraRow(Ic.Folder, highlight(f.label.orEmpty(), query), t("Ordner", "Folder"), text,
                    image = { FolderIcon(f, all, IconSpec(36.dp, small), 0) }) {
                    state.closeDrawer(scope); state.folderAt = null; state.folder = f.id
                }
            }
        }
        // App bei offener Suche deinstalliert: ihre Treffer gleich weg, sie ließen sich nicht mehr starten.
        // Ein Paketname statt des App-Namens heißt: hatte nie ein Startsymbol, bleibt also
        val shortcuts = found.shortcuts.filter { it.app == it.pkg || Apps.entryOf(it.pkg, it.serial, it.cls) != null }
        if (shortcuts.isNotEmpty()) Section(t("Verknüpfungen", "Shortcuts"), text) {
            for (h in shortcuts) key(h.pkg, h.id, h.serial) {
                val img = shortcutIcon(h.pkg, h.id, h.serial, small)
                val at = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
                // Kleines App-Symbol unten rechts: man sieht gleich, zu welcher App die Verknüpfung gehört
                val app = Apps.entryOf(h.pkg, h.serial, h.cls)
                val appImg = app?.let { appIcon(it.pkg, it.cls, it.serial, badge) }
                ExtraRow(Ic.Link, highlight(h.label, query), h.app, text, image = img?.let { i -> {
                    Box(Modifier.size(36.dp)) {
                        IconImage(i, IconSpec(36.dp, small))
                        if (appImg != null) Box(Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 3.dp)) { IconImage(appImg, IconSpec(18.dp, badge)) }
                    }
                } }, onBounds = { at[0] = it }) {
                    // Von der Zeile aus aufziehen wie Apps aus der Übersicht
                    Apps.startShortcut(ctx, h.pkg, h.id, h.serial, at[0]?.toAndroidRect()); state.closeDrawer(scope)
                }
            }
        }
        if (s.searchPlaces && found.maps && !many && Commands.isAddress(query)) PlaceSection(query, text)
        if (found.contacts.isNotEmpty()) PeopleSection(found.contacts, query, found.maps, text)
        if (found.events.isNotEmpty()) EventSection(found.events, query, found.maps, text)
        if (found.files.isNotEmpty()) Section(t("Dateien", "Files"), text) {
            for (f in found.files) key(f.uri) { ExtraRow(FileSearch.glyph(f.mime), highlight(f.name, query), f.where.ifEmpty { t("Datei", "File") }, text,
                image = f.thumb?.let { p -> { androidx.compose.foundation.Image(p, null, Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }) {
                FileSearch.open(ctx, f)
            } }
        }
        if (own.isNotEmpty() || pages.isNotEmpty()) Section(t("Einstellungen", "Settings"), text) {
            for (k in own) ExtraRow(Ic.Tune, highlight(settingsTitle(k), query), "Gimbo Home", text) { Actions.open(ctx, SettingsActivity.page(ctx, k)) }
            for (p in pages) ExtraRow(Ic.Settings, highlight(p.label, query), t("Android", "Android"), text) { SettingsSearch.open(ctx, p) }
        }
        val store = found.store && s.searchStore
        // Einen Befehl („timer 10 min“) sucht niemand auf der Karte
        val maps = found.maps && s.searchPlaces && !Commands.isAddress(query) && query.trim().length >= 2 && Commands.parse(query, s.searchCommands, s.searchSites, true) == null
        if (!many && (s.searchWeb || store || maps)) Section(t("Weitersuchen", "Search elsewhere"), text) {
            if (s.searchWeb) ExtraRow(Ic.Globe, androidx.compose.ui.text.AnnotatedString(t("„$query“ im Web", "“$query” on the web")), null, text) { Recent.add(query); webSearch(ctx, query) }
            if (maps) ExtraRow(Ic.Place, androidx.compose.ui.text.AnnotatedString(t("„$query“ in Karten", "“$query” in maps")), null, text) { Recent.add(query); Reach.map(ctx, query.trim()) }
            if (store) ExtraRow(Ic.Store, androidx.compose.ui.text.AnnotatedString(t("„$query“ im App-Store", "“$query” in the app store")), null, text) {
                Chooser.open(ctx, Chooser.MARKET, t("App-Store", "App store"), storeSearch(query))
            }
        }
    }
}

/** Die gerade laufende Suche; eine neue bricht sie ab. */
private object SearchWork {
    private var signal: android.os.CancellationSignal? = null
    @Synchronized fun next(): android.os.CancellationSignal {
        signal?.cancel()
        return android.os.CancellationSignal().also { signal = it }
    }
}

// Gibt es einen App-Store, eine Karten-App? Abfrage beim System nur einmal je App-Liste, im Hintergrund
private val known = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Boolean>>()

private fun available(ctx: Context, what: String, intent: Intent): Boolean {
    // Auch Ausblenden und Sperre: die Auswahl lässt geschützte Apps weg
    val key = (System.identityHashCode(Apps.list.value) * 31 + Store.settings.value.hidden.hashCode()) * 2 + if (hiddenLocked()) 1 else 0
    known[what]?.takeIf { it.first == key }?.let { return it.second }
    return Chooser.options(ctx, intent).isNotEmpty().also { known[what] = key to it }
}

/** Kontakte zu einem Befehl: nur nach Namen gefundene, die das Gefragte auch haben. */
private fun commandPeople(ctx: Context, cmd: Cmd?, signal: android.os.CancellationSignal): List<ContactSearch.Contact> = when (cmd) {
    is Cmd.Person -> ContactSearch.find(ctx, cmd.who, 6, signal).filter { c -> c.why == null && when (cmd.how) {
        Cmd.How.CALL, Cmd.How.SMS -> c.phones.isNotEmpty()
        Cmd.How.CHAT -> c.chats.isNotEmpty()
        Cmd.How.MAIL -> c.mails.isNotEmpty()
    } }
    is Cmd.Route -> ContactSearch.find(ctx, cmd.target, 6, signal).filter { it.why == null && it.places.isNotEmpty() }
    else -> emptyList()
}

/** Überschrift über einer Art von Treffern; darunter eine Karte wie die Gruppen der Einstellungen. */
@Composable
fun SearchHeader(title: String, text: Color) {
    Text(title.uppercase(), color = text.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 22.dp, top = 14.dp, bottom = 6.dp))
}

@Composable
private fun Section(title: String, text: Color, content: @Composable () -> Unit) {
    SearchHeader(title, text)
    Card(content = content)
}

internal fun storeSearch(q: String) = Intent(Intent.ACTION_VIEW, ("market://search?q=" + Uri.encode(q) + "&c=apps").toUri())

@Composable
internal fun ExtraRow(icon: ImageVector, title: androidx.compose.ui.text.AnnotatedString, sub: CharSequence?, text: Color, initial: Char? = null, image: (@Composable () -> Unit)? = null, onBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(if (onBounds != null) Modifier.onGloballyPositioned { onBounds(it.boundsInRoot()) } else Modifier)
            .clickable(onClick = onClick).padding(start = 16.dp, end = if (trailing == null) 16.dp else 6.dp, top = if (trailing == null) 10.dp else 4.dp, bottom = if (trailing == null) 10.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (image != null) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { image() }
        else Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            if (initial != null) Text(initial.toString(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            else Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub as? androidx.compose.ui.text.AnnotatedString ?: androidx.compose.ui.text.AnnotatedString(sub.toString()), color = text.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}
