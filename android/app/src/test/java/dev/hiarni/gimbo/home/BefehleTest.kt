package dev.hiarni.gimbo.home

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** Befehle, Datum, Uhrzeiten, Adressen, Kürzel, Tippfehler und Termine der Suche. */
class BefehleTest {
    private val before = Locale.getDefault()
    @Before fun deutsch() = Locale.setDefault(Locale.GERMANY)
    @After fun zurück() = Locale.setDefault(before)

    // Mittwoch, 30. Dezember 2026, 14:20 in Wien
    private val now = ZonedDateTime.of(2026, 12, 30, 14, 20, 0, 0, ZoneId.of("Europe/Vienna"))
    private val today = now.toLocalDate()
    private fun p(q: String) = Commands.parse(q, now = now)
    private fun info(q: String) = (p(q) as? Cmd.Info)?.value

    @Test fun timer() {
        for ((q, s) in listOf("timer 10" to 600, "Timer 10 min" to 600, "10 min timer" to 600, "timer 1h30" to 5400, "timer 1,5 h" to 5400, "timer 90 sek" to 90,
            "timer 1 std und 20 min" to 4800, "timer auf 5 minuten" to 300, "countdown 2m30" to 150, "timer 24 h" to 86400))
            assertEquals(q, Cmd.Timer(s), p(q))
        for (q in listOf("timer", "timer 0", "timer 25 h", "timer morgen", "timer 10 mo", "timer -5", "timer 99999999999 min")) assertFalse(q, p(q) is Cmd.Timer)
        assertEquals("10 Minuten", Commands.spoken(600))
        assertEquals("1 Std. 30 Min.", Commands.spoken(5400))
        assertEquals("1 Stunde", Commands.spoken(3600))
    }

    @Test fun wecker() {
        assertEquals(Cmd.Alarm(6, 30, true), p("wecker 6:30"))
        assertEquals(Cmd.Alarm(18, 0, false), p("wecker 18 uhr"))
        assertEquals(Cmd.Alarm(6, 30, true), p("wecker um 6 uhr 30"))
        assertEquals(Cmd.Alarm(18, 5, false), p("alarm 6:05 pm"))
        assertEquals(Cmd.Alarm(0, 0, true), p("alarm 12 am"))
        assertEquals(Cmd.Alarm(22, 20, false), p("wecker in 8 h"))
        assertEquals(Cmd.Alarm(0, 20, true), p("wecker in 10 stunden"))
        for (q in listOf("wecker", "wecker 25", "wecker 6:75", "alarm 13 pm", "wecker app")) assertFalse(q, p(q) is Cmd.Alarm)
    }

    @Test fun uhrzeitWoanders() {
        assertEquals("22:20", info("uhrzeit tokio"))
        assertEquals("08:20", info("zeit in new york"))
        assertEquals("18:50", info("uhrzeit delhi"))
        assertEquals("13:20", info("time london"))
        assertEquals("02:20", info("uhrzeit auckland"))
        assertTrue((p("uhrzeit auckland") as Cmd.Info).title.contains("morgen"))
        assertNull(p("uhrzeit nirgendwo"))
        // Jeder deutsche Name führt zu einer Zone, die es gibt
        for (q in listOf("teneriffa", "münchen", "südkorea", "neuseeland", "los angeles", "kiew", "bali")) assertNotNull(q, Zones.find(q))
    }

    @Test fun datum() {
        assertEquals("1 Tag", info("tage bis silvester"))
        assertEquals("359 Tage", info("tage bis 24.12."))
        assertEquals("359 Tage", info("wie viele tage bis weihnachten"))
        assertEquals("30 Tage", info("tage seit 30.11.2026"))
        assertEquals("Mi., 10. Februar 2027", info("heute + 6 wochen")?.replace("Mi,", "Mi.,"))
        assertEquals(info("heute + 6 wochen"), info("in 6 wochen"))
        assertEquals("So., 27. Dezember 2026", info("vor 3 tagen")?.replace("So,", "So.,"))
        assertEquals("Fr., 24. Dezember 2027", info("24.12.2027")?.replace("Fr,", "Fr.,"))
        assertEquals("22. März – 28. März", info("kw 12 2027"))
        assertEquals("9 Tage", info("1.1.2027 bis 10.1.2027"))
        assertEquals(LocalDate.of(2027, 3, 28), Dates.easter(2027))
        assertEquals(LocalDate.of(2024, 3, 31), Dates.easter(2024))
        // Nur in einem Schaltjahr: der nächste 29. Februar
        assertEquals(LocalDate.of(2028, 2, 29), Dates.day("29.2.", today))
        // Kein Datum: Wörter, Zahlen, Unmögliches
        for (q in listOf("mai", "morgen", "montag", "24.12", "31.2.2027", "kw 54", "kw 0", "in 99999 jahren", "tage")) assertNull(q, info(q))
        // 2020 hatte 53 Wochen, 2027 nur 52
        assertNotNull(info("kw 53 2020")); assertNull(info("kw 53 2027"))
    }

    @Test fun datumEnglisch() {
        Locale.setDefault(Locale.US)
        assertEquals("359 days", info("days until dec 24"))
        assertEquals("Fri, December 24, 2027", info("12/24/2027"))
        assertEquals("7:20 AM", info("time chicago")?.replace('\u202f', ' '))
    }

    @Test fun geburtstag() {
        assertEquals(12, Dates.toBirthday("1990-01-11", today))
        assertEquals(12, Dates.toBirthday("--01-11", today))
        assertEquals(12, Dates.toBirthday("19900111", today))
        assertEquals(0, Dates.toBirthday("1990-12-30", today))
        assertEquals(364, Dates.toBirthday("1990-12-29", today))
        // 29. Februar: 2027 am 1. März
        assertEquals(61, Dates.toBirthday("2000-02-29", today))
        for (bad in listOf(null, "", "30.12.1990", "1990-13-01", "1990-02-31", "abc")) assertNull(bad, Dates.toBirthday(bad, today))
    }

    @Test fun nummernUndNetz() {
        for (q in listOf("0660 1234567", "+43 660 1234567", "0316/123456", "(0316) 123456", "123456")) assertEquals(q, Cmd.Phone(q), Commands.phone(q))
        for (q in listOf("12345", "24.12.2026", "1.000.000", "100 000", "2026-12-24", "123456+1", "3.1415926", "12*345678", "1234567890123456")) assertNull(q, Commands.phone(q))
        assertEquals(Cmd.Mail("anna@example.org"), p("anna@example.org"))
        assertEquals(Cmd.Web("https://orf.at"), p("orf.at"))
        assertEquals(Cmd.Web("http://example.com/x?y=1"), p("http://example.com/x?y=1"))
        for (q in listOf("anna", "z.b.", "file:///x", "javascript:alert", "readme.md", "orf at")) assertFalse(q, p(q) is Cmd.Web)
    }

    @Test fun menschen() {
        assertEquals(Cmd.Person(Cmd.How.CALL, "anna"), p("anna anrufen"))
        assertEquals(Cmd.Person(Cmd.How.CALL, "Anna Berger"), p("ruf Anna Berger an"))
        assertEquals(Cmd.Person(Cmd.How.CALL, "anna"), p("call anna"))
        assertEquals(Cmd.Person(Cmd.How.SMS, "anna"), p("sms an anna"))
        assertEquals(Cmd.Person(Cmd.How.CHAT, "anna"), p("whatsapp anna"))
        assertEquals(Cmd.Person(Cmd.How.MAIL, "anna"), p("mail an anna"))
        assertEquals(Cmd.Route("anna"), p("navi anna"))
        assertEquals(Cmd.Route("Graz"), p("route nach Graz"))
        assertNull(p("anna"))
    }

    @Test fun schalterWirken() {
        assertNull(Commands.parse("timer 10", commands = false, now = now))
        assertNull(Commands.parse("navi graz", places = false, commands = false, now = now))
        assertNull(Commands.parse("yt katzen", sites = false, now = now))
        assertTrue(Commands.parse("yt katzen", commands = false, now = now) is Cmd.Site)
    }

    @Test fun kürzel() {
        val c = p("yt katzen & hunde") as Cmd.Site
        assertEquals("youtube", c.site.id); assertEquals("katzen & hunde", c.term)
        assertEquals("translate", (p("übersetzen guten morgen") as Cmd.Site).site.id)
        assertNull(p("yt")); assertNull(p("wiki "))
        for (s in Sites.ALL) for (de in listOf(true, false)) Sites.url(s, "a%26b", de)?.let { assertTrue(it, it.startsWith("https://") && it.contains("a%26b")) }
        // Kein Kürzel doppelt vergeben
        Sites.ALL.flatMap { it.keys }.let { assertEquals(it.size, it.toSet().size) }
    }

    @Test fun adressen() {
        for (q in listOf("lindenweg 8 graz", "Lindenweg 8, 8010 Graz", "Hauptstraße 12a", "hauptstr. 5 wien", "Mozartgasse 3", "Berliner Platz 4", "10 Downing Street", "221b baker street london", "Eggenberg 12, 8010 Graz"))
            assertTrue(q, Commands.isAddress(q))
        for (q in listOf("anna", "graz", "weg", "platz 1", "lindenweg", "android 16", "timer 10 min", "gimbo home 1.12", "windows 11 pro", "8010 graz")) assertFalse(q, Commands.isAddress(q))
    }

    @Test fun tippfehler() {
        for ((q, l) in listOf("watsapp" to "WhatsApp", "gmial" to "Gmail", "youtbe" to "YouTube", "kalendar" to "Gimbo Kalender", "einstelungen" to "Einstellungen", "spotfy" to "Spotify", "instgram" to "Instagram"))
            assertNotNull("$q → $l", Search.near(l, q))
        for ((q, l) in listOf("anna" to "Anne", "timer" to "Tinder", "wetter" to "Twitter", "x" to "X")) assertNull("$q ≠ $l", Search.near(l, q))
        assertTrue(Search.near("WhatsApp", "watsapp")!! > 0)
    }

    @Test fun terminZeit() {
        val z = now.zone
        fun ms(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = ZonedDateTime.of(y, m, d, h, min, 0, 0, z).toInstant().toEpochMilli()
        assertEquals("Heute, 18:00", Dates.event(ms(2026, 12, 30, 18), false, now))
        assertEquals("Morgen, 09:05", Dates.event(ms(2026, 12, 31, 9, 5), false, now))
        assertTrue(Dates.event(ms(2027, 1, 4, 14), false, now).let { it.contains("4. Januar") && it.endsWith("14:00") && !it.contains("2027") })
        assertTrue(Dates.event(ms(2026, 6, 1, 14), false, now).let { !it.contains("2026") })
        // Ganztägig steht als Mitternacht UTC im Kalender und darf nicht auf den Vortag oder eine Uhrzeit rutschen
        val utc = LocalDate.of(2026, 12, 31).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals("Morgen", Dates.event(utc, true, now))
        assertEquals("Morgen", Dates.event(utc, true, now.withZoneSameLocal(ZoneId.of("America/New_York"))))
    }

    @Test fun termineOrdnen() {
        fun h(id: Long, title: String, b: Long, e: Long = b + 10, key: String? = null) = EventSearch.Hit(id, title, b, e, false, "", key)
        val all = listOf(h(1, "Alt", 10), h(1, "Alt", 50), h(2, "Serie", 200), h(2, "Serie", 150), h(3, "Läuft", 95), h(9, "Serie", 150, key = "x"))
        val got = EventSearch.pick(all, 100, 10)
        // Laufendes und Kommendes zuerst, dann Vergangenes; je Termin nur einmal, derselbe aus zwei Kalendern auch
        assertEquals(listOf("Läuft" to 95L, "Serie" to 150L, "Alt" to 50L), got.map { it.title to it.begin })
        assertEquals(2, EventSearch.pick(all, 100, 2).size)
        assertTrue(EventSearch.drivable("Ringstraße 5")); assertFalse(EventSearch.drivable("https://meet.example.org/abc")); assertFalse(EventSearch.drivable(""))
    }

    @Test fun kontaktGrund() {
        val home = listOf(ContactSearch.Line("Lindenweg 8, 8010 Graz", "Privat"))
        val tel = listOf(ContactSearch.Line("+43 660 1234567", "Mobil"))
        assertEquals("Lindenweg 8, 8010 Graz", ContactSearch.reason("graz lindenweg", home, "Tischlerei", tel, emptyList()))
        assertEquals("Tischlerei", ContactSearch.reason("tischl", home, "Tischlerei", tel, emptyList()))
        assertEquals("+43 660 1234567", ContactSearch.reason("0660 1234567", home, null, tel, emptyList()))
        assertNull(ContactSearch.reason("xyz", home, null, tel, emptyList()))
        // Umlaute vergleicht die Datenbank nicht selbst; Platzhalter der Eingabe zählen als Zeichen
        assertTrue("%Öl%" in likeForms("öl") && "%öl%" in likeForms("öl"))
        assertEquals("%50\\%\\_a%", likeAny("50%_a"))
    }

    @Test fun letzteSuchen() {
        var l = emptyList<String>()
        for (q in listOf("anna", "graz", " Anna ", "a", "")) l = Recent.merged(l, q)
        assertEquals(listOf("Anna", "graz"), l)
        for (i in 1..20) l = Recent.merged(l, "suche $i")
        assertEquals(Recent.MAX, l.size); assertEquals("suche 20", l.first())
    }

    @Test fun neueSchalterBleiben() {
        val s = Settings(searchCards = false, searchEvents = true, searchPlaces = false, searchCommands = false, searchSites = false, searchTypos = false, searchRecent = false)
        assertEquals(s, Settings.fromJson(s.toJson()))
        // Kalender liest Gimbo Home erst nach dem Einschalten; der Suchverlauf steht in keiner Sicherung
        assertFalse(Settings().searchEvents)
        assertFalse(s.toJson().toString().contains("search.json"))
    }

    /** Schnelles Tippen: was aus dem Feld kam, wird nie dorthin zurückgeschrieben (sonst fehlten Buchstaben, „anna“ wurde „aa“). */
    @Test fun tippenVerliertNichts() {
        val src = java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText()
        assertTrue(src.contains("collect { typedLast[0] = it; if (it != state.query) state.query = it }"))
        assertTrue(src.contains("if (state.query != typedLast[0]) field.setTextAndPlaceCursorAtEnd(state.query)"))
    }

    @Test fun englischeMinuten() {
        for (q in listOf("timer 10 minutes", "10 minutes timer", "timer 10 minute", "timer 600 seconds")) assertEquals(q, Cmd.Timer(600), p(q))
        assertEquals(Cmd.Alarm(14, 25, false), p("alarm in 5 minutes"))
    }

    @Test fun keineFalschenTreffer() {
        assertNull(Commands.phone("192.168.0.1"))
        assertNotNull(Commands.phone("0660.555.01.00"))
        assertNull(p("kw 2027"))
        assertNotNull(info("kw 5 2027"))
        assertNotNull(info("kw"))
    }

    @Test fun zweiTageWeiter() {
        // Pago Pago 23:30 am 30., Kiritimati schon 1. Jänner 00:30
        val spät = ZonedDateTime.of(2026, 12, 30, 23, 30, 0, 0, ZoneId.of("Pacific/Pago_Pago"))
        assertTrue((Commands.parse("uhrzeit kiritimati", now = spät) as Cmd.Info).title.contains("übermorgen"))
        val früh = ZonedDateTime.of(2027, 1, 1, 0, 30, 0, 0, ZoneId.of("Pacific/Kiritimati"))
        assertTrue((Commands.parse("uhrzeit pago pago", now = früh) as Cmd.Info).title.contains("vorgestern"))
    }

    @Test fun verlaufVerrätNichts() {
        val geschützt = listOf("WhatsApp", "Tagebuch", "Photo Vault", "VK")
        for (q in listOf("whatsapp", "whats", "whatsapp anna", "Tagebuch", "tagebuhc", "vault", "photo vault öffnen", "watsapp anna", "vk anna")) assertTrue(q, Recent.names(q, geschützt))
        for (q in listOf("anna", "graz", "timer 10 min", "zahnarzt")) assertFalse(q, Recent.names(q, geschützt))
        assertFalse(Recent.names("anna", emptyList()))
        // Auch beim Anzeigen gefiltert, und mit einer Sicherung ohne Verlauf gelöscht
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Drawer.kt").readText().contains("Recent.shown()"))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/Store.kt").readText().contains("if (!data.first.searchRecent) Recent.clear()"))
    }

    @Test fun eingabetasteWartet() {
        val route = p("navi graz")!!
        assertTrue(waits(route, "navi graz", null))
        assertTrue(waits(route, "navi graz", Found(query = "navi gra")))
        assertFalse(waits(route, "navi graz", Found(query = "navi graz")))
        assertFalse(waits(Cmd.Timer(60), "timer 1", null))
    }

    @Test fun zweiterVorname() {
        assertEquals(0, ContactSearch.rank("Anna Huber", "anna huber"))
        assertEquals(3, ContactSearch.rank("Anna Maria Huber", "Anna Huber"))
        assertEquals(3, ContactSearch.rank("Huber, Anna", "anna huber"))
        assertEquals(4, ContactSearch.rank("Anna Berger", "anna huber"))
        assertEquals(4, ContactSearch.rank("Anna Berger", "graz"))
    }

    @Test fun ganztägigVorbei() {
        val wien = ZoneId.of("Europe/Vienna")
        fun tag(d: Int, ende: Int = d + 1) = EventSearch.Hit(d.toLong(), "T$d", utc(d), utc(ende), true, "")
        val got = EventSearch.pick(listOf(tag(29), tag(30), tag(28)), now.toInstant().toEpochMilli(), 10, wien)
        assertEquals(listOf(30L, 29L, 28L), got.map { it.id })
        // Fehlerhaft ohne Dauer: heute zählt trotzdem als heute
        assertEquals(30L, EventSearch.pick(listOf(tag(29), tag(30, 30)), now.toInstant().toEpochMilli(), 10, wien).first().id)
    }
    private fun utc(day: Int) = LocalDate.of(2026, 12, day).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test fun updateNachFehlversuch() {
        // Ein Fehlschlag mit Startprofil gilt nur für diese Version, eine ausdrückliche Ablehnung für alle
        assertFalse(Updater.withProfile("1.13.0", "1.13.0", false))
        assertTrue(Updater.withProfile("1.13.1", "1.13.0", false))
        assertTrue(Updater.withProfile("1.13.0", null, false))
        assertFalse(Updater.withProfile("1.13.1", null, true))
        // Meldungen verworfener Sitzungen zählen nicht, nach einem Neustart der App ist die Nummer unbekannt
        assertTrue(Updater.concerns(7, 7)); assertTrue(Updater.concerns(7, -1))
        assertFalse(Updater.concerns(6, 7)); assertFalse(Updater.concerns(6, -2))
        assertEquals("x", Updater.reason(10, 5, "x"))
        assertEquals("Zu wenig Speicher für das Update", Updater.reason(9, 5, "x"))
    }

    @Test fun gesperrtVerrätDerKnopfNichts() {
        val src = { n: String -> java.io.File("src/main/java/dev/hiarni/gimbo/home/$n").readText() }
        val h = src("Home.kt").substringAfter("fun SearchButtonFace(")
        assertTrue(h.indexOf("Actions.concealed(b)") in 1 until h.indexOf("appIcon("))
        assertTrue(h.indexOf("Actions.concealed(b)") < h.indexOf("shortcutIcon("))
        assertTrue(src("People.kt").contains("s.hidden.isNotEmpty() && Apps.list.value.isEmpty()) return true"))
    }

    @Test fun eigeneWahlFürAdressen() {
        assertTrue(Chooser.guarded("web"))
        assertFalse(java.io.File("src/main/java/dev/hiarni/gimbo/home/People.kt").readText().contains("\"websearch\""))
        // Verknüpfung eines Pakets, von dem nur ein Startsymbol geschützt ist
        assertTrue(Actions.partlyHidden("a.b", 0, setOf("a.b/X#0")))
        assertFalse(Actions.partlyHidden("a.b", 0, setOf("a.bc/X#0", "a.b/X#10")))
    }

    @Test fun ausgeblendetErbtSich() {
        val hidden = setOf("a.b/Alt#0", "a.b/Zwei#0")
        assertEquals(listOf("a.b/Neu#0"), hiddenToo("a.b", 0, listOf("Alt"), listOf("Neu"), hidden))
        assertEquals(listOf("a.b/N1#0", "a.b/N2#0"), hiddenToo("a.b", 0, listOf("Alt", "Zwei"), listOf("Alt", "N1", "N2"), hidden))
        assertEquals(emptyList<String>(), hiddenToo("a.b", 0, listOf("Alt", "Offen"), listOf("Neu"), hidden))
        assertEquals(emptyList<String>(), hiddenToo("a.b", 10, listOf("Alt"), listOf("Neu"), hidden))
        assertEquals(emptyList<String>(), hiddenToo("a.b", 0, emptyList(), listOf("Neu"), hidden))
    }

    @Test fun nurDerEchteKalender() {
        assertTrue(EventSearch.genuine("dev.hiarni.gimbo.calendar", 0))
        assertFalse(EventSearch.genuine("fremd.app", 0))
        assertFalse(EventSearch.genuine("dev.hiarni.gimbo.calendar", -3))
        assertFalse(EventSearch.genuine(null, 0))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/People.kt").readText().contains("selector = page(\"http://\")"))
    }

    @Test fun wieEineGeschützteAppUmgangenWird() {
        val yt = "youtube"; val web = "chrome"
        assertEquals(Chooser.Way.OTHER, Chooser.way(listOf(yt), setOf(yt), yt, null))
        assertEquals(Chooser.Way.OTHER, Chooser.way(listOf(yt), setOf(yt), yt, yt))
        assertEquals(Chooser.Way.PICK, Chooser.way(listOf(yt, web), setOf(yt), yt, null))
        assertEquals(Chooser.Way.DIRECT, Chooser.way(listOf(yt, web), setOf(yt), web, null))
        assertEquals(Chooser.Way.DIRECT, Chooser.way(listOf(yt, web), emptySet(), null, null))
        assertEquals(Chooser.Way.PICK, Chooser.way(listOf(yt, web), emptySet(), web, yt))
        assertEquals(Chooser.Way.DIRECT, Chooser.way(emptyList(), setOf(yt), null, null))
    }

    @Test fun rückfrageKommtGenauEinmal() {
        val p = Prompt<String>()
        p.resumed(); assertFalse(p.hold("vorn"))
        p.paused(); assertTrue(p.hold("a"))
        assertEquals("a", p.resumed()); assertEquals(null, p.resumed())
        p.paused(); p.hold("alt"); p.forget(); assertEquals(null, p.resumed())
    }

    @Test fun appListeInDerSicherung() {
        fun app(pkg: String, serial: Long = 0) = AppInfo(pkg, "$pkg.Main", android.os.Process.myUserHandle(), serial, pkg, false)
        assertEquals(listOf("a.b/a.b.Main", "c.d/c.d.Main"), Store.ownApps(listOf(app("c.d"), app("a.b"), app("a.b"))))
        // Noch ausstehende aus einer früheren Sicherung bleiben ausstehend, fremde Profile nicht
        assertEquals(listOf("a/A", "b/b.Main"), Store.ownApps(listOf(app("b")), Store.pendingOwn(setOf("a/A#0", "w/W#10"), 0)))
        assertTrue(java.io.File("src/main/java/dev/hiarni/gimbo/home/SettingsActivity.kt").readText().contains("val known = RestoreHold.apps"))
        assertEquals(setOf("a.b/X"), Store.appsFrom("""{"apps":["a.b/X","kaputt","a/b#7","a/b/c"]}"""))
        assertEquals(emptySet<String>(), Store.appsFrom("""{"app":"Gimbo Home"}""")); assertEquals(emptySet<String>(), Store.appsFrom("kein json"))
        // Fehlt noch auf dem neuen Handy: gemerkt, landet beim Installieren nicht auf dem Startbildschirm
        assertEquals(setOf("a.b/X#0"), restoredMissing(setOf("a.b/X#0", "c.d/Y#0"), setOf("c.d/Y#0")))
    }

    @Test fun werImVerlaufGeschütztIst() {
        fun app(pkg: String) = AppInfo(pkg, "M", android.os.Process.myUserHandle(), 0, pkg, false)
        val apps = listOf(app("a"), app("b")); val s = Settings(hidden = setOf("a/M#0"))
        assertEquals(emptyList<AppInfo>(), Recent.secretApps(s, apps, emptyList()))
        assertEquals(listOf("a"), Recent.secretApps(s.copy(protectHidden = true), apps, emptyList()).map { it.pkg })
        assertEquals(listOf("x"), Recent.secretApps(s, apps, listOf(app("x"))).map { it.pkg })
    }
}
