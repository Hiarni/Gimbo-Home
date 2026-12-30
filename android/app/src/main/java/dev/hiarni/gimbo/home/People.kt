package dev.hiarni.gimbo.home

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import java.time.LocalDate
import java.time.ZonedDateTime

/** SQL-Muster „enthält [v]“, Sonderzeichen maskiert (ESCAPE '\'). */
internal fun likeAny(v: String) = "%" + v.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

/** LIKE ignoriert Groß/Klein nur bei A–Z: Umlaute klein, groß und mit großem Anfang einzeln fragen. */
internal fun likeForms(q: String) = listOf(q.lowercase(), q.uppercase(), q.lowercase().replaceFirstChar { it.uppercaseChar() }, q).distinct().map(::likeAny)

/** Kontakte nur mit Erlaubnis und nur, wenn in den Einstellungen eingeschaltet; nichts wird gespeichert. */
object ContactSearch {
    /** Eine Nummer, Adresse oder Mail mit ihrer Art („Mobil“, „Privat“). */
    data class Line(val value: String, val label: String = "")

    /** Weg zu einem Messenger, den dieser ins Adressbuch einträgt. */
    data class Chat(val app: String, val pkg: String, val uri: Uri, val mime: String)

    data class Contact(
        val name: String, val uri: Uri, val photo: androidx.compose.ui.graphics.ImageBitmap? = null,
        val phones: List<Line> = emptyList(), val places: List<Line> = emptyList(), val mails: List<Line> = emptyList(),
        val org: String? = null, /** Tage bis zum Geburtstag. */ val birthday: Int? = null, val chats: List<Chat> = emptyList(),
        /** Warum gefunden, wenn es nicht der Name war: Adresse, Firma oder Nummer. */
        val why: String? = null,
    ) {
        val rich get() = phones.isNotEmpty() || places.isNotEmpty() || mails.isNotEmpty() || chats.isNotEmpty()
    }

    private val CHATS = mapOf(
        "vnd.android.cursor.item/vnd.com.whatsapp.profile" to ("WhatsApp" to "com.whatsapp"),
        "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile" to ("WhatsApp" to "com.whatsapp.w4b"),
        "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact" to ("Signal" to "org.thoughtcrime.securesms"),
        "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile" to ("Telegram" to "org.telegram.messenger"),
    )

    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private class Base(val id: Long, val key: String, val name: String, val photo: String?)

    /** So viele werden gelesen und nach Trefferart sortiert, bevor die besten gezeigt werden. */
    private const val SCAN = 40

    fun find(ctx: Context, query: String, max: Int = 4, signal: CancellationSignal? = null): List<Contact> {
        val q = query.trim()
        if (q.length < 2 || !allowed(ctx)) return emptyList()
        val hits = LinkedHashMap<Long, Base>()
        fun take(uri: Uri, id: String, where: String? = null, args: Array<String>? = null) {
            runCatching {
                val cols = arrayOf(id, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
                ctx.contentResolver.query(uri, cols, where, args, null, signal)?.use { c ->
                    var n = 0
                    while (c.moveToNext() && n++ < SCAN && signal?.isCanceled != true) {
                        val name = c.getString(2) ?: continue
                        val key = c.getString(1) ?: continue
                        hits.getOrPut(c.getLong(0)) { Base(c.getLong(0), key, name.take(60), c.getString(3)) }
                    }
                }
            }
        }
        take(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q)), ContactsContract.Contacts._ID)
        // Nummer in anderer Schreibweise („0660 …“ statt „+43 660 …“): das Adressbuch vergleicht sie selbst
        if (q.count { it.isDigit() } >= 5 && q.none { it.isLetter() })
            take(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(q)), ContactsContract.PhoneLookup.CONTACT_ID)
        // Wohnort und Firma: jedes Wort muss vorkommen („lindenweg graz“)
        val words = q.split(' ', ',').filter { it.isNotBlank() }.take(6)
        if (q.length >= 3) for ((mime, col) in listOf(StructuredPostal.CONTENT_ITEM_TYPE to StructuredPostal.FORMATTED_ADDRESS, Organization.CONTENT_ITEM_TYPE to Organization.COMPANY)) {
            val forms = words.map(::likeForms)
            take(ContactsContract.Data.CONTENT_URI, ContactsContract.Data.CONTACT_ID,
                ContactsContract.Data.MIMETYPE + " = ? AND " + forms.joinToString(" AND ") { f -> f.joinToString(" OR ", "(", ")") { "$col LIKE ? ESCAPE '\\'" } },
                (listOf(mime) + forms.flatten()).toTypedArray())
        }
        if (hits.isEmpty()) return emptyList()
        // Namen vor Wohnort und Firma; innerhalb gleich gut bleibt die Reihenfolge des Adressbuchs
        val best = hits.values.sortedBy { rank(it.name, q) }.take(max)
        val rows = details(ctx, best.map { it.id }, signal)
        return best.map { b ->
            val d = rows[b.id] ?: Rows()
            val named = rank(b.name, q) < OTHER
            Contact(b.name, ContactsContract.Contacts.getLookupUri(b.id, b.key), b.photo?.let { if (signal?.isCanceled == true) null else thumb(ctx, it.toUri()) },
                d.phones.distinctBy { digits(it.value) }, d.places.distinct(), d.mails.distinctBy { it.value.lowercase() }, d.org, d.birthday, d.chats.distinctBy { it.pkg },
                if (named) null else reason(q, d.places, d.org, d.phones, d.mails))
        }
    }

    private const val OTHER = 4

    /** Wie gut der Name passt: wie bei den Apps, dann jedes Wort irgendwo im Namen („Anna Huber“ in „Anna Maria Huber“), sonst [OTHER]. */
    internal fun rank(name: String, q: String): Int {
        val r = Search.rank(name, q)
        if (r >= 0) return r
        val n = Search.norm(name)
        val words = q.split(' ', ',').map(Search::norm).filter { it.isNotBlank() }
        return if (words.isNotEmpty() && words.all { it in n }) 3 else OTHER
    }

    private fun digits(s: String) = s.filter { it.isDigit() || it == '+' }

    /** Die Zeile, die zur Eingabe passt, wenn es der Name nicht war. */
    internal fun reason(q: String, places: List<Line>, org: String?, phones: List<Line>, mails: List<Line>): String? {
        val words = q.split(' ', ',').filter { it.isNotBlank() }.map(Search::norm)
        fun all(s: String) = Search.norm(s).let { n -> words.all { it in n } }
        val num = digits(q).trimStart('+', '0')
        return places.firstOrNull { all(it.value) }?.value ?: org?.takeIf(::all) ?: mails.firstOrNull { all(it.value) }?.value
            ?: phones.firstOrNull { num.length >= 3 && num in digits(it.value) }?.value
    }

    private class Rows {
        val phones = ArrayList<Line>(); val places = ArrayList<Line>(); val mails = ArrayList<Line>(); val chats = ArrayList<Chat>()
        var org: String? = null
        var birthday: Int? = null
        /** So viele Mobilnummern stehen schon vorn. */
        var mobiles = 0
    }

    /** Alle Angaben der gezeigten Kontakte in einer Abfrage; Bevorzugtes und Mobilnummern zuerst. */
    private fun details(ctx: Context, ids: List<Long>, signal: CancellationSignal?): Map<Long, Rows> {
        val out = HashMap<Long, Rows>()
        val mimes = listOf(Phone.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE) + CHATS.keys
        // data1 Wert, data2 Art, data3 eigene Bezeichnung: bei Nummer, Adresse, Mail und Ereignis gleich
        val cols = arrayOf(ContactsContract.Data._ID, ContactsContract.Data.CONTACT_ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3)
        val today = LocalDate.now()
        val res = ctx.resources
        runCatching {
            ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, cols,
                ContactsContract.Data.CONTACT_ID + " IN (" + ids.joinToString(",") + ") AND " + ContactsContract.Data.MIMETYPE + " IN (" + mimes.joinToString(",") { "?" } + ")", mimes.toTypedArray(),
                ContactsContract.Data.IS_SUPER_PRIMARY + " DESC, " + ContactsContract.Data.IS_PRIMARY + " DESC, " + ContactsContract.Data._ID, signal)?.use { c ->
                while (c.moveToNext() && signal?.isCanceled != true) {
                    val r = out.getOrPut(c.getLong(1)) { Rows() }
                    val mime = c.getString(2) ?: continue
                    val v = c.getString(3)?.replace(Regex("\\s*\\n\\s*"), ", ")?.trim()?.take(200)
                    CHATS[mime]?.let { (name, pkg) -> r.chats += Chat(name, pkg, ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, c.getLong(0)), mime) }
                    if (v.isNullOrBlank()) continue
                    val type = c.intOr(4)
                    val own = c.getString(5)
                    when (mime) {
                        Phone.CONTENT_ITEM_TYPE -> Line(v, Phone.getTypeLabel(res, type, own).toString()).let { l -> if (type == Phone.TYPE_MOBILE) r.phones.add(r.mobiles++, l) else r.phones += l }
                        StructuredPostal.CONTENT_ITEM_TYPE -> r.places += Line(v, StructuredPostal.getTypeLabel(res, type, own).toString())
                        Email.CONTENT_ITEM_TYPE -> r.mails += Line(v, Email.getTypeLabel(res, type, own).toString())
                        Organization.CONTENT_ITEM_TYPE -> if (r.org == null) r.org = v
                        Event.CONTENT_ITEM_TYPE -> if (type == Event.TYPE_BIRTHDAY && r.birthday == null) r.birthday = Dates.toBirthday(v, today)
                    }
                }
            }
        }
        return out
    }

    private fun Cursor.intOr(i: Int) = runCatching { getInt(i) }.getOrDefault(0)
}

/** Bildchen aus einer Inhalts-Adresse (Kontaktfoto), klein gelesen. */
private fun thumb(ctx: Context, uri: Uri): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }?.asImageBitmap()
}.getOrNull()

/**
 * Termine: aus dem Kalender von Android (mit Erlaubnis) und aus Gimbo Kalender, der seine eigenen Termine nur
 * Apps mit demselben Gimbo-Schlüssel zeigt. Nur wenn eingeschaltet; nichts wird gespeichert.
 */
object EventSearch {
    const val GIMBO = "dev.hiarni.gimbo.calendar"
    private const val GIMBO_PERMISSION = "$GIMBO.permission.SEARCH"
    private val GIMBO_URI = "content://$GIMBO.search/events".toUri()

    data class Hit(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String, /** Aus Gimbo Kalender: Kennung des einzelnen Termins einer Serie. */ val key: String? = null)

    fun device(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Gimbo Kalender ist da und kann gefragt werden (ab der Version mit Suche). Nur der echte: eine fremde App unter dieser Adresse bekäme sonst jede Eingabe. */
    fun gimbo(ctx: Context) = runCatching {
        val pm = ctx.packageManager
        genuine(pm.resolveContentProvider("$GIMBO.search", 0)?.packageName, pm.checkSignatures(ctx.packageName, GIMBO)) &&
            ContextCompat.checkSelfPermission(ctx, GIMBO_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    internal fun genuine(owner: String?, signatures: Int) = owner == GIMBO && signatures == PackageManager.SIGNATURE_MATCH

    fun allowed(ctx: Context) = device(ctx) || gimbo(ctx)

    /** So weit zurück und voraus wird gesucht. */
    private const val BACK = 180L
    private const val AHEAD = 400L

    fun find(ctx: Context, query: String, max: Int = 4, signal: CancellationSignal? = null, now: ZonedDateTime = ZonedDateTime.now()): List<Hit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val from = now.minusDays(BACK).toInstant().toEpochMilli()
        val to = now.plusDays(AHEAD).toInstant().toEpochMilli()
        val out = ArrayList<Hit>()
        if (device(ctx)) runCatching {
            val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION)
            // Kommendes und Vergangenes getrennt: tägliche Serien verbrauchten sonst alle gelesenen Zeilen schon vor heute
            val at = now.toInstant().toEpochMilli()
            for ((a, b, order) in listOf(Triple(at, to, " ASC"), Triple(from, at, " DESC"))) {
                val uri = CalendarContract.Instances.CONTENT_SEARCH_URI.buildUpon().appendPath(a.toString()).appendPath(b.toString()).appendPath(q).build()
                ctx.contentResolver.query(uri, cols, CalendarContract.Instances.VISIBLE + " = 1", null, CalendarContract.Instances.BEGIN + order, signal)?.use { c -> read(c, out, signal, false) }
            }
        }
        // Geschützte ausgeblendete Apps verraten auch hier nichts
        if (gimbo(ctx) && !(hiddenLocked() && GIMBO in Chooser.lockedPackages())) runCatching {
            val uri = GIMBO_URI.buildUpon().appendQueryParameter("q", q).appendQueryParameter("from", from.toString()).appendQueryParameter("to", to.toString()).build()
            ctx.contentResolver.query(uri, arrayOf("id", "title", "begin", "end", "allDay", "location", "key"), null, null, null, signal)?.use { c -> read(c, out, signal, true) }
        }
        return pick(out, now.toInstant().toEpochMilli(), max)
    }

    private fun read(c: Cursor, out: MutableList<Hit>, signal: CancellationSignal?, gimbo: Boolean) {
        var n = 0
        while (c.moveToNext() && n++ < 500 && signal?.isCanceled != true) out += Hit(c.getLong(0), c.getString(1).orEmpty().ifBlank { t("Ohne Titel", "No title") }.take(120), c.getLong(2), c.getLong(3), c.getInt(4) != 0,
            c.getString(5).orEmpty().replace(Regex("\\s*\\n\\s*"), ", ").trim().take(200), if (gimbo) c.getString(6).orEmpty() else null)
    }

    /** Kommende zuerst, dann die letzten; von einer Serie nur der nächste Termin, aus zwei Kalendern derselbe nur einmal. */
    internal fun pick(all: List<Hit>, now: Long, max: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Hit> {
        // Ganztägig steht in UTC und meint den Tag, nicht die Uhrzeit: vorbei, sobald hier der Tag danach begonnen hat
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun over(h: Hit) = if (h.allDay) java.time.Instant.ofEpochMilli(maxOf(h.end, h.begin + 86_400_000L)).atZone(java.time.ZoneOffset.UTC).toLocalDate() <= today else h.end <= now
        val (past, next) = all.partition(::over)
        return (next.sortedBy { it.begin } + past.sortedByDescending { it.begin })
            .distinctBy { (it.key != null) to it.id }.distinctBy { Triple(it.title.lowercase(), it.begin, it.allDay) }.take(max)
    }

    fun open(ctx: Context, h: Hit) {
        if (h.key != null) {
            val day = java.time.Instant.ofEpochMilli(h.begin).atZone(if (h.allDay) java.time.ZoneOffset.UTC else java.time.ZoneId.systemDefault()).toLocalDate()
            val i = Intent().setClassName(GIMBO, "de.luma.calendar.MainActivity").putExtra("date", day.toString()).putExtra("eventId", h.id).putExtra("occurrenceKey", h.key)
            if (!Actions.open(ctx, i)) noApp(ctx)
            return
        }
        val i = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, h.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, h.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, h.end)
        Chooser.openGuarded(ctx, "event", t("Termin öffnen", "Open event"), i) { noApp(ctx) }
    }

    /** Ort, zu dem man fahren kann: kein Link zu einer Besprechung und keine Zugangsdaten. */
    fun drivable(place: String) = place.length >= 3 && "://" !in place && !place.startsWith("www.") && place.any { it.isLetter() }
}

/** Wege aus der Suche in andere Apps. Daten gehen erst beim Antippen hinaus und nur an die gewählte App. */
object Reach {
    private fun go(ctx: Context, key: String, title: String, i: Intent, fallback: Intent? = null) = Chooser.openGuarded(ctx, key, title, i, fallback) { noApp(ctx) }

    /** Nur die Telefon-App mit der Nummer: ein Fehltipp ruft niemanden an. */
    fun dial(ctx: Context, number: String) = go(ctx, "dial", t("Anrufen", "Call"), Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    fun sms(ctx: Context, number: String) = go(ctx, "sms", t("Nachricht", "Message"), Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))
    fun mail(ctx: Context, address: String) = go(ctx, "mail", t("Mail schreiben", "Write mail"), Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))
    fun save(ctx: Context, number: String) = go(ctx, "contact", t("Kontakt speichern", "Save contact"),
        Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, number))

    internal fun geo(place: String) = Intent(Intent.ACTION_VIEW, ("geo:0,0?q=" + Uri.encode(place)).toUri())
    /** Ohne Karten-App, oder wenn sie geschützt ist: die Karte im Browser. */
    private fun webMap(ctx: Context, place: String) = web(ctx, "https://www.google.com/maps/search/?api=1&query=" + Uri.encode(place))
    fun map(ctx: Context, place: String) = Chooser.openGuarded(ctx, "maps", t("Karten", "Maps"), geo(place)) { webMap(ctx, place) }
    /** Navigation gleich starten (Google Maps und andere, die es verstehen), sonst der Ort auf der Karte. */
    fun route(ctx: Context, place: String) = Chooser.openGuarded(ctx, "navi", t("Route", "Directions"),
        Intent(Intent.ACTION_VIEW, ("google.navigation:q=" + Uri.encode(place)).toUri()), geo(place)) { webMap(ctx, place) }

    fun web(ctx: Context, url: String) = go(ctx, "web", t("Im Browser öffnen", "Open in browser"), page(url),
        // Gehört die Adresse fest einer geschützten App, nennt Android nur sie: dann gezielt ein Browser
        browser(url))
    internal fun browser(url: String) = page(url).apply { selector = page("http://") }
    private fun page(url: String) = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)

    /** Messenger, sofern installiert und nicht gerade geschützt ausgeblendet. */
    fun chat(c: ContactSearch.Contact, wanted: String = ""): ContactSearch.Chat? {
        if (c.chats.isEmpty()) return null
        val hidden = if (hiddenLocked()) Chooser.lockedPackages() else emptySet()
        val here = Apps.list.value.mapTo(HashSet()) { it.pkg }
        val name = when (wanted.lowercase()) { "wa", "whatsapp" -> "WhatsApp"; "signal" -> "Signal"; "telegram" -> "Telegram"; else -> null }
        return c.chats.firstOrNull { it.pkg in here && it.pkg !in hidden && (name == null || it.app == name) }
    }

    fun openChat(ctx: Context, chat: ContactSearch.Chat) {
        if (!Actions.open(ctx, Intent(Intent.ACTION_VIEW).setDataAndType(chat.uri, chat.mime).setPackage(chat.pkg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))) noApp(ctx)
    }

    /** Die Uhr läuft ohne eigenes Fenster an: der Hinweis sagt, dass es geklappt hat, aber nur, wenn es eine Uhr gibt. */
    private fun clock(ctx: Context, title: String, done: String, i: Intent) {
        if (i.resolveActivity(ctx.packageManager) == null) return noApp(ctx)
        // Fragt Android erst, welche Uhr es sein soll, ist noch nichts gestellt
        val asks = i.resolveActivity(ctx.packageManager)?.packageName == "android"
        Chooser.openGuarded(ctx, "clock", title, i.putExtra(AlarmClock.EXTRA_SKIP_UI, true), done = { picked -> if (picked || !asks) Apps.toast(ctx, done) }) { noApp(ctx) }
    }

    fun timer(ctx: Context, seconds: Int) = clock(ctx, t("Timer", "Timer"), t("Timer: ", "Timer: ") + Commands.spoken(seconds),
        Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds))

    fun alarm(ctx: Context, a: Cmd.Alarm) = clock(ctx, t("Wecker", "Alarm"), t("Wecker: ", "Alarm: ") + Dates.time(java.time.LocalTime.of(a.hour, a.minute)),
        Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.hour).putExtra(AlarmClock.EXTRA_MINUTES, a.minute))

    fun site(ctx: Context, c: Cmd.Site) {
        when (c.site.id) {
            "maps" -> map(ctx, c.term)
            "store" -> Chooser.open(ctx, Chooser.MARKET, t("App-Store", "App store"), storeSearch(c.term),
                browser("https://play.google.com/store/search?q=" + Uri.encode(c.term) + "&c=apps"))
            "web" -> webSearch(ctx, c.term)
            else -> Sites.url(c.site, Uri.encode(c.term), java.util.Locale.getDefault().language == "de")?.let { web(ctx, it) }
        }
    }
}

/**
 * Die letzten Suchen für das leere Suchfeld: nur auf dem Gerät, nie in Sicherungen; beim Ausschalten gelöscht.
 * Gemerkt wird erst, was man auch geöffnet hat, und nie Namen von Apps oder deren Verknüpfungen (sie könnten ausgeblendet sein).
 */
object Recent {
    const val MAX = 8
    val list = androidx.compose.runtime.mutableStateOf<List<String>>(emptyList())
    private val writer by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    private fun file() = java.io.File(Apps.context.noBackupFilesDir, "search.json")
    /** Vor dem Laden Gelöschtes darf nicht zurückkommen. */
    private var cleared = false

    internal fun merged(old: List<String>, new: String): List<String> {
        val v = new.trim().take(60)
        return if (v.length < 2) old else (listOf(v) + old.filter { Search.norm(it) != Search.norm(v) }).take(MAX)
    }

    fun load() = kotlin.concurrent.thread(name = "gimbo-recent") {
        val old = runCatching { org.json.JSONArray(file().readText()).let { a -> (0 until minOf(a.length(), MAX)).map { a.getString(it).take(60) } } }.getOrDefault(emptyList())
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (!cleared && Store.settings.value.searchRecent) list.value = list.value.asReversed().fold(old, ::merged)
        }
    }

    fun add(q: String) {
        val s = Store.settings.value
        if (!s.searchRecent || secret(q)) return
        put(merged(list.value, q))
    }

    /** Was davon gezeigt werden darf: eine App kann auch erst nach der Suche geschützt worden sein. */
    fun shown(): List<String> = list.value.filterNot(::secret)

    /** Der Zugang zum vertraulichen Profil, dessen Apps und geschützte ausgeblendete Apps hinterlassen keine Spur. */
    private fun secret(q: String): Boolean {
        val s = Store.settings.value
        if (namesSpace(q)) return true
        // App-Liste noch nicht da: welche Namen geschützt sind, ist unbekannt
        if (s.protectHidden && s.hidden.isNotEmpty() && Apps.list.value.isEmpty()) return true
        return names(q, secretApps(s, Apps.list.value, Spaces.apps.value).flatMap { listOf(it.label, Apps.label(it)) })
    }

    internal fun secretApps(s: Settings, apps: List<AppInfo>, space: List<AppInfo>) = space + if (s.protectHidden) apps.filter { it.key in s.hidden } else emptyList()

    /** Deinstalliert, vielleicht ins vertrauliche Profil umgezogen: dort ist ihr Name gesperrt nicht mehr bekannt, also gleich vergessen. */
    fun forget(gone: List<AppInfo>) {
        if (gone.isEmpty() || list.value.isEmpty()) return
        val labels = gone.flatMap { listOf(it.label, Apps.label(it)) }
        list.value.filterNot { names(it, labels) }.let { if (it.size < list.value.size) put(it) }
    }

    /** Nennt die Suche eine der Apps: ganz, als Teil, vertippt oder in einem ihrer Wörter („whatsapp anna“)? */
    internal fun names(q: String, labels: Collection<String>): Boolean {
        val whole = Search.norm(q.trim())
        val words = whole.split(' ').filter { it.length >= 3 }
        return labels.distinct().any { l ->
            val n = Search.norm(l)
            n.isNotBlank() && (Search.rank(l, q) >= 0 || n.length >= 3 && n in whole || Search.near(l, q) != null || n in whole.split(' ') ||
                n.split(' ', '-').any { part -> words.any { part.startsWith(it) } } || words.any { Search.near(l, it) != null })
        }
    }

    fun remove(q: String) = put(list.value - q)
    fun clear() { cleared = true; put(emptyList()) }

    private fun put(new: List<String>) {
        if (new == list.value && new.isNotEmpty()) return
        list.value = new
        writer.execute { if (new.isEmpty()) file().delete() else writeSynced(file(), org.json.JSONArray(new).toString().toByteArray()) }
    }
}
