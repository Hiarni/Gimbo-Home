package dev.hiarni.gimbo.home

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

/** Rechnen und Umrechnen in der Suche, offline. Nur reine Funktionen, damit sie testbar sind. */
object Calc {
    private const val NUM = "(-?\\d+(?:[.,]\\d+)?)"
    private val PERCENT_OF = Regex("^$NUM\\s*%\\s*(?:von|of)\\s*$NUM$")
    private val CONVERT = Regex("^$NUM\\s*([a-zäöüµ°²/]+\\d?)\\s+(?:in|to|nach|zu|=)\\s+([a-zäöüµ°²/]+\\d?)$")
    // Kein „:“: „12:30“ ist eine Uhrzeit, keine Rechnung
    private val EXPR_CHARS = Regex("^[0-9.,+\\-*/^()%\\s×÷x]+$")

    /** Ergebnis als „Ausdruck = Wert“-Paar oder null, wenn es keine Rechnung ist. */
    fun eval(query: String, locale: Locale = Locale.getDefault()): Pair<String, String>? {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length > 80 || q.none { it.isDigit() }) return null
        PERCENT_OF.matchEntire(q)?.let { m ->
            val a = num(m.groupValues[1]) ?: return null
            val b = num(m.groupValues[2]) ?: return null
            return q to format(a / 100 * b, locale)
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
        val v = runCatching { Parser(e).run() }.getOrNull() ?: return null
        if (!v.isFinite()) return null
        return query.trim() to format(v, locale)
    }

    private fun num(s: String) = s.replace(',', '.').toDoubleOrNull()

    fun format(v: Double, locale: Locale): String {
        val f = java.text.NumberFormat.getInstance(locale)
        f.maximumFractionDigits = when { abs(v) >= 1e6 -> 2; abs(v) >= 1 -> 6; else -> 10 }
        f.isGroupingUsed = abs(v) >= 10000
        return if (abs(v) >= 1e15 || (v != 0.0 && abs(v) < 1e-9)) String.format(locale, "%.6g", v) else f.format(v)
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
            while (true) {
                val op = peek()
                if (op != '+' && op != '-') return v
                i++
                val r = term()
                val pct = s.substring(0, i).trimEnd().endsWith('%')
                val d = if (pct) v * r else r
                v = if (op == '+') v + d else v - d
            }
        }
        private fun term(): Double {
            var v = factor()
            while (true) when (peek()) { '*' -> { i++; v *= factor() }; '/' -> { i++; v /= factor() }; else -> return v }
        }
        private fun factor(): Double {
            val b = unary()
            return if (peek() == '^') { i++; Math.pow(b, factor()) } else b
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
            if (peek() == '(') { i++; val v = expr(); require(peek() == ')'); i++; return v }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > st)
            return s.substring(st, i).toDouble()
        }
    }

    class Unit(val dim: String, val factor: Double, val symbol: String)

    private val UNITS: Map<String, Unit> = buildMap {
        fun add(dim: String, f: Double, sym: String, vararg names: String) { val u = Unit(dim, f, sym); for (n in names) put(n, u); put(sym.lowercase(Locale.ROOT), u) }
        add("len", 0.001, "mm", "millimeter"); add("len", 0.01, "cm", "zentimeter", "centimeter"); add("len", 1.0, "m", "meter", "metre")
        add("len", 1000.0, "km", "kilometer"); add("len", 0.0254, "in", "zoll", "inch", "inches"); add("len", 0.3048, "ft", "fuß", "fuss", "feet", "foot")
        add("len", 0.9144, "yd", "yard", "yards"); add("len", 1609.344, "mi", "meile", "meilen", "mile", "miles")
        add("mass", 1e-6, "mg", "milligramm"); add("mass", 0.001, "g", "gramm", "gram"); add("mass", 1.0, "kg", "kilo", "kilogramm", "kilogram")
        add("mass", 1000.0, "t", "tonne", "tonnen"); add("mass", 0.028349523125, "oz", "unze", "unzen", "ounce", "ounces")
        add("mass", 0.45359237, "lb", "lbs", "pfund", "pound", "pounds")
        add("vol", 0.001, "ml", "milliliter"); add("vol", 0.1, "dl", "deziliter"); add("vol", 1.0, "l", "liter", "litre")
        add("vol", 3.785411784, "gal", "gallone", "gallonen", "gallon", "gallons"); add("vol", 0.0295735295625, "fl oz", "floz")
        add("speed", 1 / 3.6, "km/h", "kmh"); add("speed", 1.0, "m/s"); add("speed", 0.44704, "mph"); add("speed", 0.514444, "kn", "knoten", "knots")
        add("area", 1.0, "m²", "m2", "qm"); add("area", 1e6, "km²", "km2"); add("area", 10000.0, "ha", "hektar", "hectare"); add("area", 4046.8564224, "acre", "acres")
        add("data", 1.0, "B", "byte", "bytes"); add("data", 1e3, "KB", "kilobyte"); add("data", 1e6, "MB", "megabyte"); add("data", 1e9, "GB", "gigabyte"); add("data", 1e12, "TB", "terabyte")
        add("time", 1.0, "s", "sek", "sekunden", "sec", "seconds"); add("time", 60.0, "min", "minuten", "minutes"); add("time", 3600.0, "h", "std", "stunden", "hours")
        add("time", 86400.0, "d", "tag", "tage", "day", "days")
        add("temp", 0.0, "°C", "c", "celsius"); add("temp", 1.0, "°F", "f", "fahrenheit"); add("temp", 2.0, "K", "k", "kelvin")
    }

    private fun unit(s: String): Unit? = UNITS[s]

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
        Page("Datennutzung", "Data usage", AndroidSettings.ACTION_DATA_ROAMING_SETTINGS, "roaming mobile daten"),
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

/** Kontakte nur mit Erlaubnis und nur, wenn in den Einstellungen eingeschaltet; nichts wird gespeichert. */
object ContactSearch {
    class Contact(val name: String, val uri: Uri)

    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun find(ctx: Context, query: String, max: Int = 4): List<Contact> {
        val q = query.trim()
        if (q.length < 2 || !allowed(ctx)) return emptyList()
        val out = ArrayList<Contact>()
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q))
        val cols = arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
        runCatching {
            ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < max) {
                    val name = c.getString(2) ?: continue
                    out += Contact(name.take(60), ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1) ?: continue))
                }
            }
        }
        return out
    }
}

/** Rechenergebnis über den Apps; antippen kopiert es. */
@Composable
fun CalcRow(query: String, text: Color) {
    val r = remember(query) { Calc.eval(query) } ?: return
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable { copy(ctx, r.second) }.padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(r.first + " =", color = text.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(r.second, color = text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun copy(ctx: Context, s: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Gimbo Home", s))
    // Ab Android 13 zeigt das System selbst eine Bestätigung
    if (android.os.Build.VERSION.SDK_INT < 33) Apps.toast(ctx, t("Kopiert", "Copied"))
}

/** Unter den Apps: Einstellungen, Kontakte, Websuche. */
@Composable
fun SearchExtras(query: String, text: Color) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val pages = remember(query, s.searchSettings) { if (s.searchSettings) SettingsSearch.find(query) else emptyList() }
    @android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Fehlalarm: value wird zugewiesen
    val contacts by produceState(emptyList<ContactSearch.Contact>(), query, s.searchContacts) {
        if (!s.searchContacts) { value = emptyList(); return@produceState }
        delay(150) // erst wenn das Tippen kurz ruht
        value = withContext(Dispatchers.IO) { ContactSearch.find(ctx, query) }
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        for (c in contacts) ExtraRow(Ic.Person, c.name, t("Kontakt", "Contact"), text, initial = c.name.firstOrNull()?.uppercaseChar()) {
            Actions.open(ctx, Intent(Intent.ACTION_VIEW, c.uri))
        }
        for (p in pages) ExtraRow(Ic.Settings, p.label, t("Android-Einstellungen", "Android settings"), text) { SettingsSearch.open(ctx, p) }
        if (s.searchWeb) ExtraRow(Ic.Search, t("„$query“ im Web suchen", "Search the web for “$query”"), null, text) { webSearch(ctx, query) }
    }
}

@Composable
private fun ExtraRow(icon: ImageVector, title: String, sub: String?, text: Color, initial: Char? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            if (initial != null) Text(initial.toString(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            else Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, color = text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = text.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
        }
    }
}
