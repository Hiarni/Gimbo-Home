package dev.hiarni.gimbo.home

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Was eine Eingabe in der Suche außer einem Namen noch meinen kann. */
sealed interface Cmd {
    data class Timer(val seconds: Int) : Cmd
    data class Alarm(val hour: Int, val minute: Int, val tomorrow: Boolean) : Cmd
    /** Route zu einem Kontakt (hat er eine Adresse) oder zum Ort selbst. */
    data class Route(val target: String) : Cmd
    /** Einen Kontakt erreichen; zählt nur, wenn es ihn gibt. */
    data class Person(val how: How, val who: String) : Cmd
    data class Site(val site: Sites.Site, val term: String) : Cmd
    data class Phone(val number: String) : Cmd
    data class Mail(val address: String) : Cmd
    data class Web(val url: String) : Cmd
    /** Nur eine Auskunft (Uhrzeit woanders, Datum): antippen kopiert [value]. */
    data class Info(val title: String, val value: String) : Cmd

    enum class How { CALL, SMS, CHAT, MAIL }
}

/** Befehle in der Suche, offline und ohne Android: nur reine Funktionen, damit sie testbar sind. */
object Commands {
    /** [commands]: Timer, Wecker, Anrufen, Nummern, Uhrzeit und Datum; [sites]: Kürzel wie „yt“; [places]: Route. */
    fun parse(query: String, commands: Boolean = true, sites: Boolean = true, places: Boolean = true, now: ZonedDateTime = ZonedDateTime.now()): Cmd? {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.length < 2 || q.length > 80) return null
        val l = q.lowercase(Locale.ROOT)
        if (commands) {
            timer(l)?.let { return it }
            alarm(l, now)?.let { return it }
            worldTime(l, now)?.let { return it }
            Dates.eval(l, now.toLocalDate())?.let { return it }
            phone(q)?.let { return it }
            if (MAIL.matches(q)) return Cmd.Mail(q)
            web(q)?.let { return it }
        }
        if (places) ROUTE.firstNotNullOfOrNull { it.matchEntire(q)?.groupValues?.get(1)?.trim() }?.takeIf { it.length >= 2 }?.let { return Cmd.Route(it) }
        if (commands) person(q)?.let { return it }
        if (sites) Sites.parse(q)?.let { return it }
        return null
    }

    // ---- Timer und Wecker ----

    private val TIMER = listOf(
        Regex("(?:timer|countdown|eieruhr|kurzzeitwecker|kurzzeitmesser)(?: (?:auf|für|for|of|mit|stellen))? (.+)"),
        Regex("(.+) (?:timer|countdown)"),
    )
    private val PART = Regex("(\\d+(?:[.,]\\d+)?) ?(stunden|stunde|std|hours|hour|hrs|hr|h|minuten|minutes|minute|mins|min|m|sekunden|sekunde|seconds|second|sek|sec|s)?")
    private const val DAY = 86_400

    private fun timer(l: String): Cmd? = TIMER.firstNotNullOfOrNull { it.matchEntire(l) }?.let { m -> duration(m.groupValues[1]) }?.takeIf { it in 1..DAY }?.let { Cmd.Timer(it) }

    /** „10“, „10 min“, „1h30“, „1,5 h“, „1 std und 20 min“ in Sekunden; eine Zahl allein sind Minuten. */
    internal fun duration(text: String): Int? {
        var rest = text.trim()
        var sum = 0.0
        var last = ""
        var parts = 0
        while (rest.isNotEmpty()) {
            val m = PART.matchAt(rest, 0) ?: return null
            // „10 mo“: die Einheit muss enden, sonst ist es ein anderes Wort
            val after = rest.getOrNull(m.range.last + 1)
            if (m.groupValues[2].isNotEmpty() && after?.isLetter() == true) return null
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val unit = m.groupValues[2].take(1)
            sum += when {
                unit == "h" || m.groupValues[2].startsWith("st") -> v * 3600.also { last = "h" }
                unit == "m" -> v * 60.also { last = "m" }
                unit == "s" -> v.also { last = "s" }
                // Zahl ohne Einheit: allein Minuten, nach Stunden auch, nach Minuten Sekunden
                parts == 0 || last == "h" -> v * 60.also { last = "m" }
                last == "m" -> v.also { last = "s" }
                else -> return null
            }
            parts++
            if (parts > 3) return null
            rest = rest.substring(m.range.last + 1).trim().removePrefix("und ").removePrefix("and ").removePrefix("+").trim()
        }
        return if (parts == 0 || sum > DAY) null else sum.roundToInt()
    }

    private val ALARM_WORD = "(?:wecker|alarm|weck mich|wecke mich|wake me up|wake me)"
    private val ALARM = Regex("$ALARM_WORD(?: (?:um|at|auf|for))? (\\d{1,2})(?:[:.](\\d{2}))?(?: ?(uhr|am|pm))?(?: (\\d{2}))?")
    private val ALARM_IN = Regex("$ALARM_WORD in (.+)")

    private fun alarm(l: String, now: ZonedDateTime): Cmd? {
        ALARM_IN.matchEntire(l)?.let { m ->
            val s = duration(m.groupValues[1])?.takeIf { it in 60 until DAY } ?: return null
            val at = now.plusSeconds(s.toLong())
            return Cmd.Alarm(at.hour, at.minute, at.toLocalDate() != now.toLocalDate())
        }
        val m = ALARM.matchEntire(l) ?: return null
        var h = m.groupValues[1].toInt()
        val half = m.groupValues[3]
        // „6 uhr 30“
        val min = (m.groupValues[2].ifEmpty { if (half == "uhr") m.groupValues[4] else if (m.groupValues[4].isEmpty()) "" else return null }).ifEmpty { "0" }.toInt()
        if (half == "am" || half == "pm") {
            if (h !in 1..12) return null
            h = h % 12 + if (half == "pm") 12 else 0
        }
        if (h !in 0..23 || min !in 0..59) return null
        return Cmd.Alarm(h, min, !LocalTime.of(h, min).isAfter(now.toLocalTime()))
    }

    /** „10 Minuten“, „1 Std. 30 Min.“ */
    fun spoken(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        val set = listOf(h, m, s).count { it > 0 }
        if (set == 1) return when {
            h > 0 -> if (h == 1) t("1 Stunde", "1 hour") else t("$h Stunden", "$h hours")
            m > 0 -> if (m == 1) t("1 Minute", "1 minute") else t("$m Minuten", "$m minutes")
            else -> if (s == 1) t("1 Sekunde", "1 second") else t("$s Sekunden", "$s seconds")
        }
        return listOfNotNull(if (h > 0) t("$h Std.", "$h h") else null, if (m > 0) t("$m Min.", "$m min") else null, if (s > 0) t("$s Sek.", "$s s") else null).joinToString(" ")
    }

    // ---- Menschen, Nummern, Adressen im Netz ----

    private val ROUTE = listOf(
        Regex("(?:navi|navigation|navigiere|navigate|route|directions)(?: (?:zu|zum|zur|nach|to))? (.+)", RegexOption.IGNORE_CASE),
        Regex("(.+) (?:navi|route)", RegexOption.IGNORE_CASE),
    )
    private val PEOPLE = listOf(
        Cmd.How.CALL to Regex("(?:ruf|rufe|call|tel) (.+?)(?: an)?", RegexOption.IGNORE_CASE),
        Cmd.How.CALL to Regex("(.+) anrufen", RegexOption.IGNORE_CASE),
        Cmd.How.SMS to Regex("(?:sms|nachricht|text)(?: (?:an|to))? (.+)", RegexOption.IGNORE_CASE),
        Cmd.How.SMS to Regex("(.+) sms", RegexOption.IGNORE_CASE),
        Cmd.How.CHAT to Regex("(?:whatsapp|wa|signal|telegram|chat)(?: (?:an|mit|to|with))? (.+)", RegexOption.IGNORE_CASE),
        Cmd.How.MAIL to Regex("(?:e-?mail|mail)(?: (?:an|to))? (.+)", RegexOption.IGNORE_CASE),
    )

    private fun person(q: String): Cmd? = PEOPLE.firstNotNullOfOrNull { (how, r) -> r.matchEntire(q)?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 2 }?.let { Cmd.Person(how, it) } }

    private val PHONE = Regex("[+(]?[0-9(][0-9 ()/.\\-]*[0-9]")
    private val MAIL = Regex("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+")

    /** Eine Telefonnummer: 6 bis 15 Ziffern, keine Rechnung, kein Datum, keine Zahl mit Tausenderpunkten, keine IP-Adresse. */
    internal fun phone(q: String): Cmd? {
        val digits = q.count { it.isDigit() }
        if (digits !in 6..15 || !PHONE.matches(q)) return null
        if (Regex("\\d{1,3}(?:[. ]\\d{3})+").matches(q) && q[0] != '0' || Regex("\\d+\\.\\d+").matches(q)) return null
        if (Regex("\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}|\\d{4}[./-]\\d{1,2}[./-]\\d{1,2}").matches(q)) return null
        if (Regex("\\d{1,3}(?:\\.\\d{1,3}){3}").matches(q)) return null
        if (Calc.eval(q) != null) return null
        return Cmd.Phone(q)
    }

    private val TLD = "de|at|ch|li|lu|com|org|net|eu|io|info|app|dev|tv|me|uk|fr|it|es|nl|be|dk|se|no|fi|pl|cz|sk|si|hr|hu|us|ca|au|jp|xyz|gg|shop|online|cloud|wien|tirol|berlin|biz|ai|co|edu|gov"
    private val WEB = Regex("(?:https?://\\S+|(?:[\\p{L}\\d](?:[\\p{L}\\d-]*[\\p{L}\\d])?\\.)+(?:$TLD)(?::\\d+)?(?:[/?#]\\S*)?)", RegexOption.IGNORE_CASE)

    private fun web(q: String): Cmd? = if (!WEB.matches(q)) null else Cmd.Web(if (q.startsWith("http://", true) || q.startsWith("https://", true)) q else "https://$q")

    // ---- Adressen ----

    // Deutsch: Straßenname mit Endung, dann die Hausnummer („Lindenweg 8“, „Am Alten Platz 3a“); Englisch: Nummer davor („10 Downing Street“)
    private val STREET_DE = Regex("(?:^|.*[\\s,])(?:\\p{L}[\\p{L}.-]+|\\p{L}+ )(?:stra(?:ß|ss)e|str\\.?|gasse|g\\.|weg|platz|allee|ring|ufer|steig|promenade|kai|damm|markt|zeile|siedlung) ?\\d{1,4} ?[a-z]?(?:[\\s,/-].*)?", RegexOption.IGNORE_CASE)
    private val STREET_EN = Regex("\\d{1,5}[a-z]? (?:[\\p{L}'.-]+ ){1,4}(?:street|st|avenue|ave|road|rd|lane|ln|drive|dr|boulevard|blvd|square|court|way)\\b.*", RegexOption.IGNORE_CASE)
    // Ohne Straßenwort („Eggenberg 12, 8010 Graz“): erst Hausnummer und Postleitzahl mit Ort zusammen
    private val ZIP = Regex(".*\\p{L}{3,}[\\s,]+\\d{1,4}[a-z]?[\\s,]+(?:[a-z]{1,2}-)?\\d{4,5} \\p{L}{3,}.*", RegexOption.IGNORE_CASE)

    fun isAddress(query: String): Boolean {
        val q = query.trim().replace(Regex("\\s+"), " ")
        return q.length in 6..80 && (STREET_DE.matches(q) || STREET_EN.matches(q) || ZIP.matches(q))
    }

    // ---- Uhrzeit woanders ----

    private val TIME = listOf(Regex("(?:uhrzeit|zeit|wie ?spät(?: ist es)?|time)(?: (?:in|at))? (.+)"), Regex("(.+) (?:uhrzeit|time)"))

    private fun worldTime(l: String, now: ZonedDateTime): Cmd? {
        for (r in TIME) {
            val place = r.matchEntire(l)?.groupValues?.get(1)?.trim() ?: continue
            val zone = Zones.find(place) ?: continue
            val there = now.withZoneSameInstant(zone)
            val diff = there.offset.totalSeconds - now.offset.totalSeconds
            val days = ChronoUnit.DAYS.between(now.toLocalDate(), there.toLocalDate())
            val day = when (days) { 0L -> t("heute", "today"); 1L -> t("morgen", "tomorrow"); -1L -> t("gestern", "yesterday")
                in 2L..Long.MAX_VALUE -> t("übermorgen", "in 2 days"); else -> t("vorgestern", "2 days ago") }
            val hours = abs(diff) / 3600.0
            val h = java.text.NumberFormat.getInstance().apply { maximumFractionDigits = 2 }.format(hours)
            val gap = when { diff == 0 -> t("gleiche Zeit", "same time"); diff > 0 -> t("$h Std. später", "$h h ahead"); else -> t("$h Std. früher", "$h h behind") }
            return Cmd.Info(Zones.title(place) + " · " + day + " · " + gap, Dates.time(there.toLocalTime()))
        }
        return null
    }
}

/** Städte und Länder zu Zeitzonen, ohne Internet: die Städte der Zeitzonen-Datenbank und die gängigsten deutschen Namen. */
internal object Zones {
    // „ort ort2=Zone“; mehrteilige Namen mit Unterstrich
    private const val MORE = "tokio japan osaka kyoto=Asia/Tokyo;peking china shenzhen guangzhou=Asia/Shanghai;hongkong=Asia/Hong_Kong;singapur=Asia/Singapore;taiwan taipeh=Asia/Taipei;" +
        "südkorea korea=Asia/Seoul;delhi neu-delhi neu_delhi new_delhi mumbai bombay bangalore indien india=Asia/Kolkata;thailand phuket=Asia/Bangkok;vietnam hanoi saigon=Asia/Ho_Chi_Minh;" +
        "bali=Asia/Makassar;indonesien indonesia=Asia/Jakarta;philippinen philippines=Asia/Manila;malaysia=Asia/Kuala_Lumpur;abu_dhabi emirate uae=Asia/Dubai;katar doha=Asia/Qatar;" +
        "saudi-arabien riad saudi_arabia=Asia/Riyadh;israel tel_aviv=Asia/Jerusalem;iran teheran=Asia/Tehran;pakistan islamabad=Asia/Karachi;nepal kathmandu=Asia/Kathmandu;sri_lanka=Asia/Colombo;" +
        "türkei turkey ankara antalya=Europe/Istanbul;moskau russland russia st._petersburg=Europe/Moscow;kiew kyjiw kyiv ukraine=Europe/Kiev;griechenland greece athen kreta=Europe/Athens;" +
        "bukarest rumänien romania=Europe/Bucharest;bulgarien bulgaria=Europe/Sofia;finnland finland=Europe/Helsinki;" +
        "österreich austria graz linz salzburg innsbruck klagenfurt villach wien=Europe/Vienna;deutschland germany münchen hamburg köln frankfurt stuttgart düsseldorf leipzig dresden=Europe/Berlin;" +
        "schweiz switzerland genf bern basel zürich=Europe/Zurich;italien italy rom mailand venedig neapel florenz=Europe/Rome;frankreich france nizza lyon marseille=Europe/Paris;" +
        "spanien spain barcelona mallorca valencia sevilla=Europe/Madrid;teneriffa gran_canaria kanaren fuerteventura lanzarote=Atlantic/Canary;portugal lissabon porto=Europe/Lisbon;" +
        "england großbritannien uk schottland edinburgh manchester liverpool=Europe/London;irland ireland=Europe/Dublin;niederlande netherlands den_haag=Europe/Amsterdam;belgien belgium brüssel=Europe/Brussels;" +
        "dänemark denmark kopenhagen=Europe/Copenhagen;schweden sweden=Europe/Stockholm;norwegen norway=Europe/Oslo;polen poland warschau krakau=Europe/Warsaw;tschechien prag=Europe/Prague;" +
        "ungarn hungary=Europe/Budapest;kroatien croatia split=Europe/Zagreb;slowenien slovenia=Europe/Ljubljana;slowakei slovakia=Europe/Bratislava;serbien serbia belgrad=Europe/Belgrade;" +
        "island iceland=Atlantic/Reykjavik;ägypten egypt kairo hurghada=Africa/Cairo;südafrika south_africa kapstadt cape_town=Africa/Johannesburg;marokko morocco marrakesch=Africa/Casablanca;" +
        "kenia kenya=Africa/Nairobi;nigeria=Africa/Lagos;tunesien tunisia=Africa/Tunis;malediven maldives=Indian/Maldives;seychellen seychelles=Indian/Mahe;" +
        "new_york_city nyc washington boston miami atlanta philadelphia orlando=America/New_York;dallas houston austin new_orleans=America/Chicago;las_vegas la san_francisco san_diego seattle kalifornien california=America/Los_Angeles;" +
        "hawaii=Pacific/Honolulu;alaska=America/Anchorage;montreal ottawa=America/Toronto;kuba cuba havanna=America/Havana;mexiko mexiko-stadt mexico=America/Mexico_City;cancún=America/Cancun;" +
        "rio rio_de_janeiro brasilien brazil=America/Sao_Paulo;argentinien argentina=America/Argentina/Buenos_Aires;chile=America/Santiago;kolumbien colombia bogotá=America/Bogota;" +
        "dominikanische_republik punta_cana=America/Santo_Domingo;canberra=Australia/Sydney;neuseeland new_zealand wellington=Pacific/Auckland;utc=UTC;gmt=GMT"

    private val all: Map<String, ZoneId> by lazy {
        buildMap {
            val known = ZoneId.getAvailableZoneIds()
            for (id in known) {
                if (id.substringBefore('/') !in setOf("Africa", "America", "Antarctica", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")) continue
                put(Search.fold(id.substringAfterLast('/').replace('_', ' ')), ZoneId.of(id))
            }
            for (line in MORE.split(';')) {
                val (names, id) = line.split('=')
                val zone = runCatching { ZoneId.of(id) }.getOrNull() ?: continue
                for (n in names.split(' ')) put(Search.fold(n.replace('_', ' ')), zone)
            }
        }
    }

    fun find(place: String): ZoneId? = all[Search.fold(place.trim())]

    fun title(place: String) = if (place.length <= 3) place.uppercase() else place.split(' ').joinToString(" ") { w -> if (w in setOf("de", "den", "und", "of")) w else w.replaceFirstChar { it.uppercase() } }
}

/** Rechnen mit Tagen: „tage bis 24.12.“, „heute + 6 wochen“, „24.12.2026“, „kw 12“. */
internal object Dates {
    private val german get() = Locale.getDefault().language == "de"

    fun time(x: LocalTime): String = x.format(DateTimeFormatter.ofPattern(if (german) "HH:mm" else "h:mm a", Locale.getDefault()))

    /** „Do., 24. Dezember 2026“ */
    fun full(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(if (german) "EEE, d. MMMM yyyy" else "EEE, MMMM d, yyyy", Locale.getDefault()))

    private val MONTHS = listOf("januar jänner jan january", "februar feber feb february", "märz mär march mar", "april apr", "mai may", "juni jun june", "juli jul july", "august aug", "september sep sept",
        "oktober okt october oct", "november nov", "dezember dez december dec").map { it.split(' ') }
    private val WEEKDAYS = listOf("montag monday", "dienstag tuesday", "mittwoch wednesday", "donnerstag thursday", "freitag friday", "samstag sonnabend saturday", "sonntag sunday").map { it.split(' ') }
    private val DMY = Regex("(\\d{1,2})\\.\\s?(\\d{1,2})\\.?(?:\\s?(\\d{4}|\\d{2}))?")
    private val SLASH = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4}|\\d{2})")
    private val ISO = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
    private val DAY_NAME = Regex("(\\d{1,2})\\.? (\\p{L}+)\\.?(?: (\\d{4}))?")
    private val NAME_DAY = Regex("(\\p{L}+)\\.? (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?")

    /** Gaußsche Osterformel (gregorianisch). */
    internal fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(y, n / 31, n % 31 + 1)
    }

    private fun year(s: String, today: LocalDate) = s.toInt().let { if (s.length == 2) today.year / 100 * 100 + it else it }

    /**
     * Ein Tag aus Text. Ohne Jahr der nächste (heute zählt), mit [past] der letzte davor.
     */
    internal fun day(text: String, today: LocalDate, past: Boolean = false): LocalDate? {
        val s = text.trim()
        when (s) {
            "heute", "today" -> return today
            "morgen", "tomorrow" -> return today.plusDays(1)
            "übermorgen" -> return today.plusDays(2)
            "gestern", "yesterday" -> return today.minusDays(1)
            "vorgestern" -> return today.minusDays(2)
        }
        /** Jährlicher Tag: der nächste oder der letzte. */
        fun near(at: (Int) -> LocalDate?): LocalDate? {
            val years = if (past) (today.year downTo today.year - 8) else (today.year..today.year + 8)
            return years.firstNotNullOfOrNull { y -> at(y)?.takeIf { if (past) !it.isAfter(today) else !it.isBefore(today) } }
        }
        fun of(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
        fun fixed(m: Int, d: Int) = near { of(it, m, d) }
        when (s) {
            "weihnachten", "heiligabend", "heiliger abend", "heiligen abend", "christmas eve" -> return fixed(12, 24)
            "christmas", "christtag" -> return fixed(12, 25)
            "silvester", "new year's eve" -> return fixed(12, 31)
            "neujahr", "new year" -> return fixed(1, 1)
            "nikolaus" -> return fixed(12, 6)
            "halloween" -> return fixed(10, 31)
            "valentinstag", "valentine's day" -> return fixed(2, 14)
            "ostern", "ostersonntag", "easter" -> return near(::easter)
            "karfreitag", "good friday" -> return near { easter(it).minusDays(2) }
            "pfingsten", "pfingstsonntag" -> return near { easter(it).plusDays(49) }
        }
        WEEKDAYS.indexOfFirst { s in it }.takeIf { it >= 0 }?.let { i ->
            val dow = DayOfWeek.of(i + 1)
            return today.with(if (past) TemporalAdjusters.previousOrSame(dow) else TemporalAdjusters.nextOrSame(dow))
        }
        ISO.matchEntire(s)?.destructured?.let { (y, m, d) -> return of(y.toInt(), m.toInt(), d.toInt()) }
        DMY.matchEntire(s)?.let { r ->
            val (d, m, y) = r.destructured
            // „24.12“ allein kann auch eine Zahl sein: erst mit Punkt am Ende oder Jahr ein Datum
            if (y.isEmpty() && !s.endsWith('.')) return null
            return if (y.isEmpty()) fixed(m.toInt(), d.toInt()) else of(year(y, today), m.toInt(), d.toInt())
        }
        SLASH.matchEntire(s)?.destructured?.let { (a, b, y) ->
            val us = Locale.getDefault().country == "US"
            return if (us) of(year(y, today), a.toInt(), b.toInt()) else of(year(y, today), b.toInt(), a.toInt())
        }
        fun month(n: String) = MONTHS.indexOfFirst { n in it } + 1
        DAY_NAME.matchEntire(s)?.destructured?.let { (d, n, y) ->
            val m = month(n)
            if (m > 0) return if (y.isEmpty()) fixed(m, d.toInt()) else of(y.toInt(), m, d.toInt())
        }
        NAME_DAY.matchEntire(s)?.destructured?.let { (n, d, y) ->
            val m = month(n)
            if (m > 0) return if (y.isEmpty()) fixed(m, d.toInt()) else of(y.toInt(), m, d.toInt())
        }
        return null
    }

    private const val UNIT = "(tagen|tage|tag|days|day|wochen|woche|weeks|week|monaten|monate|monat|months|month|jahren|jahre|jahr|years|year)"
    private val UNTIL = Regex("(?:wie ?viele |how many )?(?:tage|wochen|days|weeks)(?: noch)? (?:bis|until|till|to)(?: (?:zum|zu|the))? (.+)")
    private val SINCE = Regex("(?:wie ?viele |how many )?(?:tage|wochen|days|weeks) (?:seit|since)(?: dem)? (.+)")
    private val PLUS = Regex("(.+?) ?([+-]) ?(\\d{1,5}) $UNIT")
    private val IN = Regex("(?:(.+) )?in (\\d{1,5}) $UNIT")
    private val AGO = listOf(Regex("vor (\\d{1,5}) $UNIT"), Regex("(\\d{1,5}) $UNIT ago"))
    private val BETWEEN = Regex("(?:tage |days )?(?:von |from )?(.+?) (?:bis|-|to|until) (.+)")
    private val WEEK = Regex("(?:kw|kalenderwoche|calendar week) ?(\\d{1,2})?(?:[ /](\\d{4}))?")

    private fun move(d: LocalDate, n: Long, unit: String): LocalDate? = runCatching {
        when (unit[0]) { 't', 'd' -> d.plusDays(n); 'w' -> d.plusWeeks(n); 'm' -> d.plusMonths(n); else -> d.plusYears(n) }
    }.getOrNull()?.takeIf { it.year in 1..9999 }

    fun days(n: Long) = if (abs(n) == 1L) t("$n Tag", "$n day") else t("$n Tage", "$n days")

    /** „in 12 Tagen“, „heute“, „vor 3 Tagen“ */
    fun distance(d: LocalDate, today: LocalDate): String = when (val n = ChronoUnit.DAYS.between(today, d)) {
        0L -> t("heute", "today")
        1L -> t("morgen", "tomorrow")
        -1L -> t("gestern", "yesterday")
        else -> if (n > 0) t("in $n Tagen", "in $n days") else t("vor ${-n} Tagen", "${-n} days ago")
    }

    fun eval(l: String, today: LocalDate): Cmd.Info? {
        UNTIL.matchEntire(l)?.let { m ->
            val d = day(m.groupValues[1], today) ?: return@let
            return Cmd.Info(t("Bis ${full(d)}", "Until ${full(d)}"), days(ChronoUnit.DAYS.between(today, d)))
        }
        SINCE.matchEntire(l)?.let { m ->
            val d = day(m.groupValues[1], today, past = true) ?: return@let
            return Cmd.Info(t("Seit ${full(d)}", "Since ${full(d)}"), days(ChronoUnit.DAYS.between(d, today)))
        }
        PLUS.matchEntire(l)?.let { m ->
            val from = day(m.groupValues[1], today) ?: return@let
            val n = m.groupValues[3].toLong() * if (m.groupValues[2] == "-") -1 else 1
            return move(from, n, m.groupValues[4])?.let { Cmd.Info(distance(it, today), full(it)) }
        }
        IN.matchEntire(l)?.let { m ->
            val from = if (m.groupValues[1].isEmpty()) today else day(m.groupValues[1], today) ?: return@let
            return move(from, m.groupValues[2].toLong(), m.groupValues[3])?.let { Cmd.Info(distance(it, today), full(it)) }
        }
        AGO.firstNotNullOfOrNull { it.matchEntire(l) }?.let { m ->
            return move(today, -m.groupValues[1].toLong(), m.groupValues[2])?.let { Cmd.Info(distance(it, today), full(it)) }
        }
        WEEK.matchEntire(l)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()
            // Ein Jahr ohne Woche („kw 2027“) meint nicht die laufende
            if (n == null && m.groupValues[2].isNotEmpty()) return null
            val y = m.groupValues[2].toIntOrNull() ?: today.get(IsoFields.WEEK_BASED_YEAR)
            val monday = (if (n == null) today else {
                // 4. Jänner liegt immer in der ersten Woche
                val d = LocalDate.of(y, 1, 4).plusWeeks(n - 1L)
                if (n < 1 || d.get(IsoFields.WEEK_BASED_YEAR) != y) return null
                d
            }).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val f = DateTimeFormatter.ofPattern(if (german) "d. MMMM" else "MMMM d", Locale.getDefault())
            val week = monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
            return Cmd.Info(t("Kalenderwoche $week, ${monday.get(IsoFields.WEEK_BASED_YEAR)}", "Calendar week $week, ${monday.get(IsoFields.WEEK_BASED_YEAR)}"), monday.format(f) + " – " + monday.plusDays(6).format(f))
        }
        // Ein ganzes Datum allein: Wochentag und Abstand („morgen“ oder „mai“ allein sind Suchwörter)
        if (l.any { it.isDigit() }) day(l, today)?.let { return Cmd.Info(distance(it, today), full(it)) }
        if (l.any { it.isDigit() }) BETWEEN.matchEntire(l)?.let { m ->
            val a = day(m.groupValues[1], today) ?: return@let
            val b = day(m.groupValues[2], today) ?: return@let
            return Cmd.Info(full(a) + " – " + full(b), days(abs(ChronoUnit.DAYS.between(a, b))))
        }
        return null
    }

    /** Tage bis zum nächsten Geburtstag aus dem Kontakt („1990-05-12“, „--05-12“, „19900512“), null wenn unlesbar. Am 29. Februar Geborene feiern sonst am 1. März. */
    fun toBirthday(raw: String?, today: LocalDate): Int? {
        val m = Regex("(?:\\d{4}-?|--)(\\d{2})-?(\\d{2})(?:T.*)?").matchEntire(raw?.trim() ?: return null) ?: return null
        val mo = m.groupValues[1].toInt()
        val d = m.groupValues[2].toInt()
        if (mo !in 1..12 || d !in 1..31) return null
        for (y in today.year..today.year + 1) {
            val at = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: if (mo == 2 && d == 29) LocalDate.of(y, 3, 1) else return null
            if (!at.isBefore(today)) return ChronoUnit.DAYS.between(today, at).toInt()
        }
        return null
    }

    /** Zeitpunkt eines Termins: „Heute, 14:00“, „Mo., 4. Jänner, 14:00“, mit Jahr nur, wenn es nicht das laufende ist; ganztägig ohne Uhrzeit. */
    fun event(begin: Long, allDay: Boolean, now: ZonedDateTime): String {
        // Ganztägige Termine stehen als Mitternacht UTC im Kalender
        val at = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneId.of("UTC") else now.zone)
        val d = at.toLocalDate()
        val n = ChronoUnit.DAYS.between(now.toLocalDate(), d)
        val day = when (n) {
            0L -> t("Heute", "Today")
            1L -> t("Morgen", "Tomorrow")
            -1L -> t("Gestern", "Yesterday")
            else -> {
                val y = if (d.year == now.year || n in 0..180) "" else " yyyy"
                d.format(DateTimeFormatter.ofPattern(if (german) "EEE, d. MMMM$y" else "EEE, MMMM d" + if (y.isEmpty()) "" else ", yyyy", Locale.getDefault()))
            }
        }
        return if (allDay) day else day + ", " + time(at.toLocalTime())
    }
}

/** Kürzel, um gleich anderswo zu suchen: „yt katzen“, „wiki wien“. Gesendet wird erst beim Antippen, von der App oder dem Browser. */
object Sites {
    class Site(val id: String, val name: String, val keys: List<String>)

    val ALL = listOf(
        Site("youtube", "YouTube", listOf("yt", "youtube")),
        Site("wiki", "Wikipedia", listOf("wiki", "wikipedia")),
        Site("maps", "", listOf("karte", "karten", "maps", "map")),
        Site("store", "", listOf("play", "playstore", "store", "app-store", "appstore")),
        Site("spotify", "Spotify", listOf("spotify")),
        Site("amazon", "Amazon", listOf("amazon")),
        Site("ebay", "eBay", listOf("ebay")),
        Site("translate", "", listOf("übersetze", "übersetzen", "übersetzung", "translate")),
        Site("web", "", listOf("web", "suche", "search")),
    )

    fun name(s: Site) = when (s.id) {
        "maps" -> t("Karten", "Maps")
        "store" -> t("App-Store", "App store")
        "translate" -> t("Übersetzen", "Translate")
        "web" -> t("Web", "Web")
        else -> s.name
    }

    fun parse(q: String): Cmd? {
        val key = q.substringBefore(' ').lowercase(Locale.ROOT)
        val term = q.substringAfter(' ', "").trim()
        if (term.isEmpty()) return null
        return ALL.firstOrNull { key in it.keys }?.let { Cmd.Site(it, term) }
    }

    /** Adresse zu [s]; [e] ist der schon maskierte Suchbegriff. Karten, Store und Websuche gehen über eigene Wege (null). */
    fun url(s: Site, e: String, de: Boolean): String? = when (s.id) {
        "youtube" -> "https://www.youtube.com/results?search_query=$e"
        "wiki" -> "https://${if (de) "de" else "en"}.wikipedia.org/w/index.php?search=$e"
        "spotify" -> "https://open.spotify.com/search/$e"
        "amazon" -> "https://www.amazon.${if (de) "de" else "com"}/s?k=$e"
        "ebay" -> "https://www.ebay.${if (de) "de" else "com"}/sch/i.html?_nkw=$e"
        "translate" -> "https://translate.google.com/?sl=auto&tl=${if (de) "de" else "en"}&text=$e"
        else -> null
    }
}
