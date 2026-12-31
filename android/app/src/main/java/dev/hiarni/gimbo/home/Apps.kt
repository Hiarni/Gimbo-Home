package dev.hiarni.gimbo.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import java.text.Collator

/** Eine startbare App (je Profil: Arbeitsprofil-Apps erscheinen eigens, mit Koffer-Abzeichen). */
data class AppInfo(val pkg: String, val cls: String, val user: UserHandle, val serial: Long, val label: String, val system: Boolean, val installed: Long = 0, val category: Int = -1) {
    val key get() = "$pkg/$cls#$serial"
    val component get() = ComponentName(pkg, cls)
}

/** Änderungen kommen per LauncherApps-Rückruf, ohne Abfragen im Hintergrund. */
object Apps {
    val list = mutableStateOf<List<AppInfo>>(emptyList())
    /** Steigt, wenn sich App-Verknüpfungen ändern (angeheftete neu laden). */
    val shortcutsVersion = mutableIntStateOf(0)
    /** Je Paket, wie oft sich seine Verknüpfungen änderten (nur im Hauptthread): eine Chat-App macht nicht alle Namen ungültig. */
    private val scVersions = HashMap<String, Int>()
    fun shortcutVersion(pkg: String): Int { shortcutsVersion.intValue; return scVersions[pkg] ?: 0 }
    /** Schon einmal automatisch hinzugefügt (in diesem Prozess): ein Update kurz nach der Installation bringt sie nicht zurück. */
    private val autoAdded = HashSet<String>()

    lateinit var la: LauncherApps
        private set
    private lateinit var um: UserManager
    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    @Volatile private var infos: Map<String, LauncherActivityInfo> = emptyMap()
    /** Änderungszeit der App-Datei je Schlüssel: ändert sich mit jedem Update (Symbol-Speicher erkennt so Veraltetes). */
    @Volatile private var stamps: Map<String, Long> = emptyMap()

    fun stamp(key: String): Long = stamps[key] ?: 0L
    private val worker by lazy { Handler(HandlerThread("gimbo-apps").apply { start() }.looper) }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile var loaded = false
        private set

    val context: Context get() = app

    fun init(ctx: Context) {
        app = ctx.applicationContext
        la = app.getSystemService(LauncherApps::class.java)
        // Stempel vom letzten Lauf: gespeicherte Symbole sind beim Start sofort da, nicht erst nach dem vollen App-Scan (klein, privater Ordner)
        stamps = runCatching {
            stampFile.takeIf { it.isFile && it.length() < 1_000_000 }?.readLines()?.mapNotNull { l ->
                l.substringBefore('\t').takeIf { it.isNotEmpty() }?.let { k -> l.substringAfter('\t').toLongOrNull()?.let { k to it } }
            }?.toMap()
        }.getOrNull().orEmpty()
        um = app.getSystemService(UserManager::class.java)
        la.registerCallback(callback, main)
        // Arbeitsprofil angelegt, entfernt, pausiert oder fortgesetzt: LauncherApps meldet das nicht je App
        val profiles = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
        }
        androidx.core.content.ContextCompat.registerReceiver(app, object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != Intent.ACTION_MANAGED_PROFILE_REMOVED) return reload()
                // Android meldet das Entfernen, bevor das Profil ganz weg ist: per Nummer wäre es da noch auffindbar und bliebe stehen.
                // Darum das gemeldete Profil selbst als weg zählen (seine Nummer gilt, solange es noch eingetragen ist)
                val gone = androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_USER, UserHandle::class.java)
                    ?.let { u -> runCatching { serial(u) }.getOrNull()?.takeIf { it >= 0 } }
                reload { _, _ ->
                    val before = Store.items.value
                    Store.edit { items -> tidyPages(withoutUsers(items) { s -> s == serial(myUser) || (s != gone && user(s) != null) }) }
                    freeRemovedWidgets(before)
                }
            }
        }, profiles, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (android.os.Build.VERSION.SDK_INT >= 35) watchSpace()
        reload()
    }

    /** Vertrauliches Profil angelegt, entfernt, gesperrt oder entsperrt. Beim Sperren verschwindet alles sofort. */
    @androidx.annotation.RequiresApi(35)
    private fun watchSpace() {
        val f = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PROFILE_ADDED)
            addAction(Intent.ACTION_PROFILE_REMOVED)
            addAction(Intent.ACTION_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_PROFILE_ACCESSIBLE)
        }
        androidx.core.content.ContextCompat.registerReceiver(app, object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val user = androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_USER, UserHandle::class.java)
                if (i.action == Intent.ACTION_PROFILE_UNAVAILABLE && (user == null || user == Spaces.now.value?.user)) Spaces.closed()
                reload()
            }
        }, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Bei der Rückkehr: neu Standard geworden oder „gesperrt verbergen“ umgestellt, das meldet Android nicht. Nur bei einer Änderung neu lesen. */
    fun checkSpace() {
        if (gaveUp) { gaveUp = false; return reload() }
        if (android.os.Build.VERSION.SDK_INT >= 35 && loaded) worker.post { if (Spaces.find() != Spaces.now.value) load(null) }
    }

    val myUser: UserHandle get() = Process.myUserHandle()
    fun serial(user: UserHandle) = um.getSerialNumberForUser(user)
    fun user(serial: Long): UserHandle? = um.getUserForSerialNumber(serial)
    fun info(key: String): LauncherActivityInfo? = infos[key]

    /** Nur ein Eintrag im App-Menü (Profile zählen nicht extra). */
    fun alone(pkg: String): Boolean = "$pkg/".let { own -> infos.keys.filter { it.startsWith(own) } }.map { it.substringBefore('#') }.distinct().size == 1

    /** Seit Gimbo Home da ist installiert, in den letzten 3 Tagen, noch nie geöffnet. */
    fun recent(a: AppInfo): Boolean = a.installed > selfInstalled && System.currentTimeMillis() - a.installed < 3L * 24 * 3600 * 1000

    private val selfInstalled by lazy { runCatching { app.packageManager.getPackageInfo(app.packageName, 0).firstInstallTime }.getOrDefault(Long.MAX_VALUE) }
    @Volatile private var index: Pair<List<AppInfo>, Map<String, AppInfo>> = emptyList<AppInfo>() to emptyMap()

    /** Über eine Tabelle je Liste (läuft für jedes Symbol bei jedem Neuaufbau). */
    fun find(pkg: String, cls: String, serial: Long): AppInfo? {
        val l = list.value
        val i = index
        val m = if (i.first === l) i.second else l.associateBy { it.key }.also { index = l to it }
        return m["$pkg/$cls#$serial"]
    }

    /** Liste neu aufbauen (im Hintergrund), danach [then] auf dem Hauptthread mit der alten und neuen Liste. */
    fun reload(then: ((List<AppInfo>, List<AppInfo>) -> Unit)? = null) { worker.post { load(then) } }

    /** Nur im Hauptthread: gesammelte Aufgaben der Paket-Meldungen, die auf den nächsten Scan warten. */
    private val pending = ArrayList<(List<AppInfo>, List<AppInfo>) -> Unit>()
    private val batch = Runnable { val all = pending.toList(); pending.clear(); reload { old, new -> all.forEach { it(old, new) } } }

    /** Wie [reload], aber kurz gesammelt: viele Updates hintereinander (Play Store nachts) lösen einen Scan aus statt je einen. */
    private fun soon(then: ((List<AppInfo>, List<AppInfo>) -> Unit)? = null) {
        then?.let(pending::add)
        main.removeCallbacks(batch)
        main.postDelayed(batch, 400)
    }

    /** Fehlversuche von [load] in Folge (nur in [worker]). */
    private var tries = 0
    /** Aufgegeben: beim nächsten Öffnen des Startbildschirms noch einmal, siehe [checkSpace]. */
    @Volatile private var gaveUp = false

    /** Aufgaben, die auf die nächste lesbare Liste warten (nur in [worker]). */
    private val waiting = ArrayList<(List<AppInfo>, List<AppInfo>) -> Unit>()

    /** Liste nicht lesbar: bis zu fünfmal erneut, danach bleibt die alte stehen und [then] wartet auf den nächsten geglückten Scan. */
    private fun again(then: ((List<AppInfo>, List<AppInfo>) -> Unit)?) {
        if (tries++ < 5) { worker.postDelayed({ load(then) }, 2000); return }
        tries = 0
        gaveUp = true
        then?.let(waiting::add)
    }

    private fun load(then: ((List<AppInfo>, List<AppInfo>) -> Unit)?) {
        val map = HashMap<String, LauncherActivityInfo>()
        val st = HashMap<String, Long>()
        val out = ArrayList<AppInfo>()
        val ext = HashSet<String>()
        // Scheitert das eigene Profil (System überlastet), gilt weiter die alte Liste, auch nach dem letzten Versuch
        val profiles = readProfiles(Spaces.others(), myUser) { la.getActivityList(null, it) } ?: return again(then)
        for ((user, acts) in profiles) {
            val serial = serial(user)
            for (a in acts) {
                val ai = AppInfo(a.componentName.packageName, a.componentName.className, user, serial, a.label?.toString().orEmpty().trim(),
                    a.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0, a.firstInstallTime, a.applicationInfo.category)
                st[ai.key] = runCatching { java.io.File(a.applicationInfo.sourceDir).lastModified() }.getOrDefault(0L)
                // Auf einem anderen Speicher (SD-Karte als interner Speicher): fehlt sie später, ist die Karte vielleicht nur nicht eingebunden
                if (user == myUser && a.applicationInfo.storageUuid != android.os.storage.StorageManager.UUID_DEFAULT) ext += ai.pkg
                if (ai.pkg == app.packageName && user == myUser) continue // sich selbst nicht in der Schublade zeigen
                map[ai.key] = a
                out += ai
            }
        }
        tries = 0
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val sorted = out.sortedWith { a, b -> collator.compare(a.label, b.label) }
        // Vertrauliches Profil getrennt: nicht in der Liste, nicht in den gemerkten Dateien (ohne Stempel bleibt auch kein Symbol auf der Platte)
        val secret = Spaces.find()?.takeIf { it.open }?.let { sp ->
            runCatching { la.getActivityList(null, sp.user) }.getOrDefault(emptyList()).map { a ->
                AppInfo(a.componentName.packageName, a.componentName.className, sp.user, sp.serial, a.label?.toString().orEmpty().trim(),
                    a.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0).also { map[it.key] = a }
            }.sortedWith { a, b -> collator.compare(a.label, b.label) }
        }.orEmpty()
        infos = map
        val prev = stamps
        stamps = st
        loaded = true
        // Zuletzt bekannte Start-Aktivitäten, auch über einen Neustart hinweg: ein Wechsel, während Gimbo Home nicht lief, wird so beim Start erkannt
        val first = known == null
        val before = known ?: runCatching { knownFile.takeIf { it.isFile }?.readLines()?.toSet() }.getOrNull()
        val extBefore = externals ?: runCatching { externalFile.takeIf { it.isFile }?.readLines()?.toSet() }.getOrNull().orEmpty()
        // Gemerkt bleibt auch, was gerade fehlt: sonst gälte eine App auf herausgenommener Karte beim nächsten Start als deinstalliert
        val present = out.filter { it.user == myUser }.mapTo(HashSet()) { it.pkg }
        val nowKeys = st.keys.toSet()
        known = nowKeys
        val widBefore = widgetPkgs ?: runCatching { widgetFile.takeIf { it.isFile }?.readLines()?.filter { it.isNotEmpty() }?.toSet() }.getOrNull().orEmpty()
        val widNow = seenWidgets()
        widgetPkgs = widNow
        // Was fehlt: wirklich deinstalliert oder nur versteckt bzw. deaktiviert. Letzteres bleibt gemerkt, bis es wieder da ist: sonst fiele
        // nicht mehr auf, wenn es später deinstalliert wird, während Gimbo Home beendet ist
        val awayBefore = away ?: runCatching { awayFile.takeIf { it.isFile }?.readLines()?.filter { it.isNotEmpty() }?.toSet() }.getOrNull().orEmpty()
        val me = serial(myUser)
        val (wasPkgs, isPkgs) = catchUpPackages(before.orEmpty(), nowKeys, me)
        // Auch, was schon versteckt war, bevor es diese Liste gab; Platzhalter einer Sicherung, deren App nie da war, zählen nicht
        val placed = Store.items.value.filter { it.user == me }.mapNotNullTo(HashSet()) { it.pkg }
        val seen = awayBefore + widBefore.filter { it in placed } + (placed - isPkgs - widNow).filter(::installed)
        // Reine Widget-Apps und Verstecktes auf der SD-Karte stehen nicht in der Liste oben
        for (pkg in seen - isPkgs) if (onCard(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES) == true) ext += pkg
        val extNow = ext + extBefore.filter { it !in present && onCard(it) != false }
        externals = extNow
        val (lost, awayNow) = missingApps(wasPkgs + seen, isPkgs + widNow) { gone(it, myUser, it in extNow) }
        away = awayNow
        val late = waiting.toList()
        waiting.clear()
        main.post {
            val old = list.value
            list.value = sorted
            Spaces.show(secret)
            // Aktualisiert, während Gimbo Home nicht lief: das im Speicher gemerkte Symbol ist veraltet. Erst nach der neuen Liste:
            // sonst kennt forget die App beim ersten Scan noch nicht und zeichnet nichts neu
            st.filter { (k, v) -> prev[k].let { it != null && it != v } }.keys.map { it.substringBefore('/') }.toSet().forEach(Icons::forget)
            // Erster Start mit dieser Datei: nichts zu vergleichen (sonst wäre jede App „neu“)
            if (before != null && retargetChanged(before, nowKeys)) Usage.flush()
            // Bei jedem Scan: war Gimbo Home beendet oder die Liste nicht lesbar, holt sonst niemand das Aufräumen nach
            for (pkg in lost) dropPackage(pkg, me, sorted)
            // Deinstalliert, während Gimbo Home beendet war: die Namen sind nicht mehr bekannt. Ab Android 15 kann eine App ins vertrauliche
            // Profil umgezogen sein, dann lieber den ganzen Verlauf vergessen
            if (lost.isNotEmpty() && old.isEmpty() && android.os.Build.VERSION.SDK_INT >= 35) Recent.clear() else Recent.forget(old.filter { it.serial == me && it.pkg in lost })
            // Erster Scan dieses Prozesses: was sich änderte, während Gimbo Home beendet war, meldet kein Rückruf mehr
            if (first && before != null) catchUp(before, nowKeys, sorted)
            if (awayNow != awayBefore) Store.flush(onlyIfSaved = true) { writeSynced(awayFile, awayNow.joinToString("\n").toByteArray()) }
            if (widNow != widBefore) saveWidgets(widNow)
            // Erst, wenn die umgeschlüsselten Einträge gespeichert sind: sonst sähe der nächste Start keinen Wechsel mehr
            if (extNow != extBefore) Store.flush(onlyIfSaved = true) { writeSynced(externalFile, extNow.joinToString("\n").toByteArray()) }
            // Den neuen Stand erst nach dem Umschlüsseln festhalten: endet der Prozess dazwischen, holt der nächste Start es nach
            if (nowKeys != before) Store.flush(onlyIfSaved = true) { writeSynced(knownFile, nowKeys.joinToString("\n").toByteArray()) }
            if (st != prev) Store.flush(onlyIfSaved = true) { writeSynced(stampFile, st.entries.joinToString("\n") { "${it.key}\t${it.value}" }.toByteArray()) }
            late.forEach { it(old, sorted) }
            then?.invoke(old, sorted)
        }
    }

    @Volatile private var known: Set<String>? = null
    @Volatile private var externals: Set<String>? = null
    private val externalFile by lazy { java.io.File(app.filesDir, "apps-external.txt") }

    /** Eigenes Profil: installiert, aber gerade nicht in der Liste (vom App-Einfrierer versteckt oder deaktiviert); Zugriff in [worker]. */
    @Volatile private var away: Set<String>? = null
    private val awayFile by lazy { java.io.File(app.filesDir, "apps-away.txt") }

    /** Reine Widget-Apps auf dem Startbildschirm (ohne Startsymbol), zuletzt installiert gesehen; Zugriff in [worker]. */
    @Volatile private var widgetPkgs: Set<String>? = null
    private val widgetFile by lazy { java.io.File(app.filesDir, "apps-widgets.txt") }

    /**
     * Nur wirklich hier installierte: der Platzhalter einer geladenen Sicherung, deren App noch fehlt, bleibt so stehen.
     * Auf einem anderen Speicher (SD-Karte) lieber nicht merken: sie fehlt vielleicht nur, weil die Karte fehlt.
     */
    private fun seenWidgets(): Set<String> = widgetOnly(Store.items.value, known.orEmpty(), serial(myUser)).filterTo(HashSet()) { onCard(it) == false }

    /** Liegt die App auf einem anderen Speicher (SD-Karte)? null, wenn sie gerade nicht zu sehen ist; Versteckte nur mit [flags] MATCH_UNINSTALLED_PACKAGES. */
    private fun onCard(pkg: String, flags: Int = 0): Boolean? =
        runCatching { la.getApplicationInfo(pkg, flags, myUser)?.let { it.storageUuid != android.os.storage.StorageManager.UUID_DEFAULT } }.getOrNull()

    /** Nachweislich hier installiert, auch versteckt oder deaktiviert; im Zweifel nein (Gegenstück zu [gone]). */
    private fun installed(pkg: String): Boolean = runCatching {
        la.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES, myUser)?.let { it.flags and ApplicationInfo.FLAG_INSTALLED != 0 }
    }.getOrNull() == true

    private fun saveWidgets(now: Set<String>) = Store.flush(onlyIfSaved = true) { writeSynced(widgetFile, now.joinToString("\n").toByteArray()) }

    /** Beim Verlassen: ein eben abgelegtes Widget merken, falls der Prozess endet, bevor wieder ein Scan läuft. */
    fun noteWidgets() {
        if (widgetPkgs == null) return
        worker.post { val now = seenWidgets(); if (now != widgetPkgs) { widgetPkgs = now; main.post { saveWidgets(now) } } }
    }

    /** Frisch installierte Apps des Pakets auf den Startbildschirm (wenn „Neue Apps hinzufügen“ an ist). Nur im Hauptthread. */
    private fun addFresh(pkg: String, user: UserHandle, new: List<AppInfo>) {
        if (!Store.settings.value.autoAdd || user != myUser) return
        // Nur wirklich neue Apps auf den Startbildschirm, nicht nach einem Update oder Wiederherstellen;
        // neu heißt frisch installiert: die alte Liste kann die App schon enthalten (zwei Installationen kurz nacheinander)
        // Ausgeblendete bleiben weg, auch nach einer Neuinstallation (der Schlüssel bleibt ausgeblendet): sonst stünde eine geschützte offen da.
        // Ebenso Apps, die eine geladene Sicherung kannte, die aber fehlten (eigener Name, Gruppe …): die hatten auf dem alten Handy
        // keinen Platz auf dem Startbildschirm. Nur einmal: deinstalliert und neu installiert zählt sie wieder als neu
        val hidden = Store.settings.value.hidden
        val restored = Store.restoredApps()
        val fresh = freshApps(new, pkg, serial(user), System.currentTimeMillis(), autoAdded)
        if (fresh.any { it.key in restored }) Store.setRestoredApps(restored - fresh.mapTo(HashSet()) { it.key })
        val added = fresh.filterNot { it.key in hidden || it.key in restored }
        autoAdded += added.map { it.key }
        if (added.isEmpty()) return
        Store.edit { items ->
            var out = items
            for (a in added) {
                if (out.any { it.kind == Kind.APP && it.pkg == a.pkg && it.cls == a.cls && it.user == a.serial }) continue
                val s = Store.settings.value
                val u = s.unit
                val (p, x, y) = Layout.freeSpot(out, u, u, s.grid) ?: break // alle Seiten voll: die App bleibt in der Übersicht
                out = out + Item(Layout.nextId(out), Kind.APP, DESKTOP, p, x, y, u, u, pkg = a.pkg, cls = a.cls, user = a.serial)
            }
            out
        }
    }

    /**
     * Eintrag eines Pakets zum Anzeigen (Name, kleines Symbol): bevorzugt die Aktivität [cls]. Gesperrt nie ein geschützter Eintrag;
     * hat das Paket mehrere Startsymbole und ist nur eines geschützt, dann ein anderes (sonst stünde Name oder Symbol des geschützten da).
     */
    fun entryOf(pkg: String, serial: Long, cls: String? = null): AppInfo? {
        val hidden = if (hiddenLocked()) Store.settings.value.hidden else emptySet()
        val all = list.value.filter { it.pkg == pkg && it.serial == serial && it.key !in hidden }
        return all.firstOrNull { it.cls == cls } ?: all.firstOrNull()
    }

    /** Nach dem Laden einer Sicherung (Hauptthread): Apps, die sie kennt, die hier aber fehlen, kommen beim Installieren nicht auf den Startbildschirm. */
    /** [known]: beim Sichern installierte Apps des eigenen Profils ([Store.appsFrom]). */
    fun markRestored(known: Set<String> = emptySet()) {
        val installed = list.value.mapTo(HashSet()) { it.key }
        // Auch Plätze auf dem Startbildschirm: kommt die App mit anderem Startsymbol, gehört der Platz ihr
        val placed = Store.items.value.filter { it.kind == Kind.APP && it.pkg != null && it.cls != null }.map { "${it.pkg}/${it.cls}#${it.user}" }
        Store.setRestoredApps(restoredMissing(Store.settings.value.appKeys() + placed + known.map { "$it#${serial(myUser)}" }, installed))
    }

    /** Paket ist weg (deinstalliert oder deaktiviert): Einträge, Reihenfolge und Zähler aufräumen. Nur im Hauptthread. */
    private fun dropPackage(pkg: String, serial: Long, new: List<AppInfo>) {
        // Erst entfernen, wenn die App wirklich weg ist (nicht nur kurz während eines Updates)
        if (new.any { it.pkg == pkg && it.serial == serial }) return
        // Neu installiert zählt wieder als neu
        autoAdded.removeAll { it.startsWith("$pkg/") && it.endsWith("#$serial") }
        Usage.forget(pkg, serial)
        // Auch ihr Platz in der eigenen Reihenfolge: neu installiert landet sie sonst wieder dort statt bei den neuen
        if (Store.settings.value.drawerOrder.any { it.startsWith("$pkg/") && it.endsWith("#$serial") })
            Store.update { s -> s.copy(drawerOrder = s.drawerOrder.filterNot { it.startsWith("$pkg/") && it.endsWith("#$serial") }) }
        val before = Store.items.value
        // Wie Entfernen über das Menü: danach leere Seiten aufräumen
        Store.edit { items -> tidyPages(items.filter { it.pkg == pkg && it.user == serial && it.kind != Kind.FOLDER }.fold(items) { acc, it -> Layout.removeOne(acc, it.id) }) }
        freeRemovedWidgets(before)
    }

    /**
     * Wirklich deinstalliert. Deaktiviert zählt nicht: App-Einfrierer schalten Apps nur vorübergehend ab, Symbole und Widgets sollen bleiben.
     * Ab Android 11 meldet das System eine App auf nicht eingebundenem Speicher als unbekannt: für solche ([external]) heißt unbekannt nicht weg.
     * Im Zweifel (Fehler) gilt sie als vorhanden.
     */
    private fun gone(pkg: String, user: UserHandle, external: Boolean): Boolean = try {
        val ai = la.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES, user)
        if (ai == null) !external else ai.flags and ApplicationInfo.FLAG_INSTALLED == 0
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) { !external } catch (e: Exception) { false }

    /**
     * Nach dem ersten Scan eines neuen Prozesses: Änderungen, während Gimbo Home beendet war, nachholen (frisch
     * installiert, Arbeitsprofil entfernt; Deinstalliertes räumt [load] vorher weg). Nur das eigene Profil je Paket: ein pausiertes Arbeitsprofil liefert gar nichts.
     */
    private fun catchUp(before: Set<String>, now: Set<String>, new: List<AppInfo>) {
        val me = serial(myUser)
        val (was, isNow) = catchUpPackages(before, now, me)
        for (pkg in isNow - was) addFresh(pkg, myUser, new)
        // Nur Profile, die dieses Gerät kannte: Einträge einer fremden Sicherung (anderes Profil) bleiben wie bisher stehen
        val dead = before.mapNotNull { it.substringAfterLast('#').toLongOrNull() }.toSet().filter { it != me && user(it) == null }.toSet()
        if (dead.isNotEmpty()) {
            val b = Store.items.value
            Store.edit { items -> tidyPages(withoutUsers(items) { it !in dead }) }
            freeRemovedWidgets(b)
        }
    }
    private val knownFile by lazy { java.io.File(app.filesDir, "apps-known.txt") }
    private val stampFile by lazy { java.io.File(app.filesDir, "apps-stamps.txt") }

    /** Je Paket und Profil, deren Start-Aktivitäten sich geändert haben: Einträge und Einstellungen umschlüsseln. */
    private fun retargetChanged(before: Set<String>, now: Set<String>): Boolean {
        fun byApp(keys: Set<String>) = keys.groupBy({ it.substringBefore('/') to it.substringAfterLast('#') }) { it.substringAfter('/').substringBeforeLast('#') }
        val b = byApp(before)
        val n = byApp(now)
        var any = false
        val at = android.os.SystemClock.elapsedRealtime()
        for (app in b.keys - n.keys) goneAt[app] = at
        // Gespeicherte Verweise zählen nur, wenn die App eben erst ganz fehlte (Wechsel in zwei Meldungen, alte zuerst aus):
        // sonst bekäme eine neue Start-Aktivität die Einstellungen einer längst entfernten, nach einer Neuinstallation etwa
        // das Ausblenden eines früheren zweiten Eintrags
        for ((app, cls) in n) {
            val was = b[app]
            if (was?.toSet() == cls.toSet()) continue
            val serial = app.second.toLongOrNull() ?: continue
            val hidden = Store.settings.value.hidden
            val absent = was == null && goneAt.remove(app)?.let { at - it < 60_000L } == true
            // Erst nach dem Laden einer Sicherung installiert, dort aber mit anderem Startsymbol gemerkt: ebenso umschlüsseln, sonst stünde
            // eine geschützt ausgeblendete App offen da. Kennt die Sicherung die jetzige Start-Aktivität, war die andere ein zweiter Eintrag
            val late = if (was == null) restoredClasses(Store.restoredApps(), app.first, serial).takeIf { k -> k.none { it in cls } }.orEmpty() else emptyList()
            if (retarget(app.first, serial, cls, was ?: late, absent)) {
                any = true
                if (late.isNotEmpty()) Store.setRestoredApps(Store.restoredApps() - late.map { "${app.first}/$it#$serial" }.toSet() + cls.map { "${app.first}/$it#$serial" })
            }
            // Waren alle bisherigen Start-Aktivitäten ausgeblendet, gilt das auch für neue (zweites Symbol per Alias, erst an, dann alt aus):
            // sonst stünde eine geschützte App ohne Entsperren in Übersicht und Suche
            val prior = was ?: late
            val add = hiddenToo(app.first, serial, prior, cls, hidden)
            if (add.isNotEmpty()) Store.update { s -> s.copy(hidden = s.hidden + add) }
        }
        return any
    }

    /** Nur im Hauptthread: wann eine App (Paket, Profil als Text) zuletzt ganz aus der Liste fiel. */
    private val goneAt = HashMap<Pair<String, String>, Long>()

    private fun installedByApp() = known.orEmpty().groupBy({ it.substringBefore('/') to it.substringAfterLast('#') }) { it.substringAfter('/').substringBeforeLast('#') }

    /** Vor dem Wiederherstellen: je App die schon toten Verweise. Über sie hat der laufende Abgleich entschieden (etwa ein weggefallener zweiter Eintrag). */
    fun staleRefs(): Map<Pair<String, String>, Set<String>> = installedByApp().mapNotNull { (app, cls) ->
        app.second.toLongOrNull()?.let { serial -> app to (referenced(app.first, serial) - cls.toSet()) }
    }.toMap()

    /**
     * Nach dem Wiederherstellen (Sicherung von vor einem Symbolwechsel): Verweise auf nicht mehr vorhandene Start-Aktivitäten umschlüsseln. Nur im Hauptthread.
     * Nur, was das Wiederherstellen neu hereinbrachte ([before] von [staleRefs]), und nur, wenn die Sicherung die jetzige Start-Aktivität
     * gar nicht kennt: kennt sie sie, war die tote ein zweiter Eintrag daneben und kein Vorgänger.
     */
    fun reconcile(before: Map<Pair<String, String>, Set<String>>) {
        var any = false
        for ((app, cls) in installedByApp()) app.second.toLongOrNull()?.let { serial ->
            // Ohne die Zähler: die gehören zum laufenden Gerät, nicht zur Sicherung
            val refs = referenced(app.first, serial, usage = false)
            if (refs.any { it in cls }) return@let
            val stale = refs - before[app].orEmpty()
            if (stale.isNotEmpty()) any = retarget(app.first, serial, cls, stale.toList(), false) || any
        }
        if (any) Usage.flush()
    }

    /**
     * Neue Start-Aktivität (Symbolwechsel per Alias, umbenannt im Update): Einträge und Einstellungen zeigen auf die neue statt leer zu bleiben.
     * Alt ist, was zuvor startbar war oder noch irgendwo gespeichert ist: so klappt es auch, wenn Android den Wechsel in zwei Meldungen schickt.
     */
    private fun retarget(pkg: String, serial: Long, now: List<String>, before: List<String>, absent: Boolean): Boolean {
        val id = pkg to serial
        val at = android.os.SystemClock.elapsedRealtime()
        // Eben ohne Ersatz verschwundene Klassen (App mit mehreren Start-Aktivitäten, Wechsel in zwei Meldungen): nur kurz gültig,
        // eine Wochen später neue Start-Aktivität soll nichts erben
        val recent = vanished[id]?.takeIf { at - it.second < 60_000L }?.first.orEmpty()
        val old = (before + recent + if (absent) referenced(pkg, serial) else emptySet()).distinct()
        val to = Layout.retargetTo(now, old)
        if (to == null) {
            val gone = old.toSet() - now.toSet()
            if (gone.isNotEmpty()) vanished[id] = gone to at else vanished.remove(id)
            return false
        }
        vanished.remove(id)
        val from = (old - now.toSet()).map { "$pkg/$it#$serial" }.toSet()
        if (from.isEmpty()) return false
        // „Symbol einer anderen App“ gilt nur fürs eigene Profil
        val mine = serial == serial(myUser)
        Store.edit { Layout.retarget(it, pkg, serial, now, old, mine) }
        // Eigener Name, eigenes Symbol, Ausblenden, Reihenfolge, Gruppen, Gesten und Knöpfe hängen am Schlüssel: mitnehmen
        Store.update { it.rekeyed(from, "$pkg/$to#$serial", mine) }
        Usage.rekey(from, "$pkg/$to#$serial")
        return true
    }

    /** Nur im Hauptthread: je Paket und Profil die zuletzt ohne Ersatz verschwundenen Klassen und wann. */
    private val vanished = HashMap<Pair<String, Long>, Pair<Set<String>, Long>>()

    /** Klassen einer App, auf die Startbildschirm, Einstellungen oder Zähler noch zeigen. */
    private fun referenced(pkg: String, serial: Long, usage: Boolean = true): Set<String> {
        val head = "$pkg/"
        val tail = "#$serial"
        fun cls(key: String?) = key?.takeIf { it.startsWith(head) && it.endsWith(tail) }?.removePrefix(head)?.removeSuffix(tail)
        val s = Store.settings.value
        val out = HashSet<String>()
        for (it in Store.items.value) {
            if (it.kind == Kind.APP && it.pkg == pkg && it.user == serial) out += it.cls
            listOf(it.swipe, it.swipeDown).forEach { a -> cls(a?.removePrefix(Action.APP))?.let(out::add) }
        }
        s.appKeys().forEach { k -> cls(k)?.let(out::add) }
        if (usage) Usage.data.value.keys.forEach { k -> cls(k)?.let(out::add) }
        if (serial == serial(myUser)) (s.icons.values + Store.items.value.mapNotNull { it.icon })
            .forEach { v -> v.removePrefix("app:").takeIf { v.startsWith("app:$pkg/") }?.removePrefix(head)?.substringBefore('|')?.let(out::add) }
        return out
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(pkg: String, user: UserHandle) = soon { old, new ->
            Icons.forget(pkg)
            // Erster Scan noch nicht da: nichts zu vergleichen
            if (old.isNotEmpty()) addFresh(pkg, user, new)
            Widgets.packagesChanged(listOf(pkg))
        }

        override fun onPackageRemoved(pkg: String, user: UserHandle) = soon { old, new ->
            Icons.forget(pkg)
            // Vom App-Einfrierer nur versteckt meldet Android genauso: dann wie beim Deaktivieren alles stehen lassen
            if (gone(pkg, user, false)) dropPackage(pkg, serial(user), new) else Widgets.packagesChanged(listOf(pkg))
            // Nur wirklich deinstalliert: vom App-Einfrierer versteckte Apps behalten ihre Einträge
            if (new.none { it.pkg == pkg && it.serial == serial(user) } && gone(pkg, user, false)) Recent.forget(old.filter { it.pkg == pkg && it.serial == serial(user) })
        }

        override fun onPackageChanged(pkg: String, user: UserHandle) = soon { _, _ -> Icons.forget(pkg); Widgets.packagesChanged(listOf(pkg)) }
        override fun onPackagesAvailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = soon { _, _ -> pkgs.forEach(Icons::forget); Widgets.packagesChanged(pkgs.toList()) }
        override fun onPackagesUnavailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = soon()
        override fun onPackagesSuspended(pkgs: Array<out String>, user: UserHandle) = soon { _, _ -> pkgs.forEach(Icons::forget) }
        override fun onPackagesUnsuspended(pkgs: Array<out String>, user: UserHandle) = soon { _, _ -> pkgs.forEach(Icons::forget) }
        override fun onShortcutsChanged(pkg: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
            // Chat-Apps melden das bei fast jeder Nachricht: nur die Verknüpfungssymbole, das App-Symbol bleibt
            Icons.forgetShortcuts(pkg)
            scVersions.merge(pkg, 1, Int::plus)
            shortcutsVersion.intValue++
        }
    }

    fun label(a: AppInfo) = Store.settings.value.names[a.key] ?: a.label

    /** Öffnen aus dem Symbol heraus (Fensterkoordinaten); ohne Fenster oder abgeschaltet die Animation von Android. */
    fun reveal(ctx: Context, bounds: Rect?): android.os.Bundle? {
        if (bounds == null || !Store.settings.value.launchAnim) return null
        val v = (ctx as? android.app.Activity)?.window?.decorView ?: return null
        return android.app.ActivityOptions.makeClipRevealAnimation(v, bounds.left, bounds.top, bounds.width(), bounds.height()).toBundle()
    }

    fun launch(ctx: Context, pkg: String, cls: String, serial: Long, bounds: Rect? = null) {
        val user = user(serial) ?: return toast(ctx, t("App nicht gefunden", "App not found"))
        if (!Spaces.isPrivate(serial)) Usage.record("$pkg/$cls#$serial")
        val opts = reveal(ctx, bounds)
        try {
            la.startMainActivity(ComponentName(pkg, cls), user, bounds, opts)
        } catch (e: Exception) {
            // Komponente weg (z. B. nach Update umbenannt): die Haupt-Aktivität des Pakets versuchen
            val alt = runCatching { la.getActivityList(pkg, user).firstOrNull() }.getOrNull()
            if (alt != null) runCatching { la.startMainActivity(alt.componentName, user, bounds, opts) }.onFailure { toast(ctx, t("App lässt sich nicht starten", "Can't open the app")) }
            else toast(ctx, t("App nicht gefunden", "App not found"))
        }
    }

    fun details(ctx: Context, pkg: String, cls: String, serial: Long) {
        val user = user(serial) ?: return
        runCatching { la.startAppDetailsActivity(ComponentName(pkg, cls), user, null, null) }
    }

    /** Gerade zum Deinstallieren angefragt: Paket, Profil und wann der Dialog geöffnet wurde. Nur im Hauptthread. */
    private var removing: Triple<String, Long, Long>? = null

    /** Android fragt nach und löscht selbst; das Ergebnis kommt über [HomeActivity] in [uninstallDone] an. */
    fun uninstall(ctx: Context, pkg: String, serial: Long) {
        val i = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)).putExtra(Intent.EXTRA_RETURN_RESULT, true)
        user(serial)?.let { i.putExtra(Intent.EXTRA_USER, it) }
        removing = Triple(pkg, serial, android.os.SystemClock.elapsedRealtime())
        try {
            if (ctx is android.app.Activity) ctx.startActivityForResult(i, REQ_UNINSTALL) else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { refused(ctx) } // kein Dialog auf dem Gerät oder vom Hersteller gesperrt
    }

    /** Antwort des Dialogs. Abgelehnt (Geräteadministrator, Sperre des Herstellers …): nicht stumm stehen lassen, sondern den Weg über die App-Info öffnen. */
    fun uninstallDone(ctx: Context, code: Int, data: Intent?) {
        val asked = removing ?: return
        val reason = runCatching { data?.takeIf { it.hasExtra(DELETE_RESULT) }?.getIntExtra(DELETE_RESULT, 0) }.getOrNull()
        if (uninstallRefused(code, reason, android.os.SystemClock.elapsedRealtime() - asked.third)) refused(ctx) else removing = null
    }

    /** Die App-Info darf mehr als ein Startbildschirm: dort bietet Android auch das Abschalten eines Geräteadministrators an. */
    private fun refused(ctx: Context) {
        val (pkg, serial) = removing ?: return
        removing = null
        val user = user(serial) ?: return
        if (gone(pkg, user, false)) return
        // Ein echter Toast: die eigene Leiste läge hinter der App-Info
        android.widget.Toast.makeText(ctx.applicationContext, t("Android hat das Deinstallieren abgelehnt, bitte hier über die App-Info", "Android refused to uninstall, please use the app info here"),
            android.widget.Toast.LENGTH_LONG).show()
        val cls = (list.value + Spaces.apps.value).firstOrNull { it.pkg == pkg && it.serial == serial }?.cls ?: return
        details(ctx, pkg, cls, serial)
    }

    fun isSystem(pkg: String, serial: Long) = (list.value + Spaces.apps.value).firstOrNull { it.pkg == pkg && it.serial == serial }?.system ?: true

    /** Erst nutzbar, wenn Gimbo Home der Standard-Startbildschirm ist. */
    fun canShortcuts() = runCatching { la.hasShortcutHostPermission() }.getOrDefault(false)

    fun shortcuts(pkg: String, cls: String, serial: Long): List<ShortcutInfo> = runCatching {
        if (!canShortcuts()) return emptyList()
        val user = user(serial) ?: return emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setActivity(ComponentName(pkg, cls))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        (la.getShortcuts(q, user) ?: emptyList()).filter { it.isEnabled }
            .sortedWith(compareBy<ShortcutInfo>({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank })).take(5)
    }.getOrDefault(emptyList())

    /** Alle Verknüpfungen aller Apps und Profile (aus dem Manifest und dynamische, auf Wunsch auch angeheftete). Nicht im Hauptthread. */
    fun allShortcuts(pinned: Boolean = false): List<ShortcutInfo> = runCatching {
        if (!canShortcuts()) return emptyList()
        val flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
            (if (pinned) LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED else 0)
        Spaces.others().flatMap { u ->
            // Ohne Paket liefert das System alle; manche Geräte wollen ein Paket, dann einzeln je App
            runCatching { la.getShortcuts(LauncherApps.ShortcutQuery().setQueryFlags(flags), u) }.getOrNull()
                ?: list.value.filter { it.user == u }.map { it.pkg }.distinct().flatMap { p ->
                    runCatching { la.getShortcuts(LauncherApps.ShortcutQuery().setPackage(p).setQueryFlags(flags), u) }.getOrNull().orEmpty()
                }
        }.filter { it.isEnabled && !it.shortLabel.isNullOrBlank() }.distinctBy { Triple(it.`package`, it.id, it.userHandle) }
    }.getOrDefault(emptyList())

    fun pinned(pkg: String, id: String, serial: Long): ShortcutInfo? = runCatching {
        if (Spaces.isPrivate(serial)) return null
        val user = user(serial) ?: return null
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(listOf(id))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        la.getShortcuts(q, user)?.firstOrNull()
    }.getOrNull()

    // Android merkt sich angeheftete Verknüpfungen je Paket als Ganzes: immer alle melden (Startbildschirm, Gesten, Knöpfe)
    private fun pin(pkg: String, serial: Long, ids: Set<String>): Boolean {
        // Profil gibt es nicht mehr (oder es ist das vertrauliche): nichts anzuheften, nicht immer wieder versuchen
        val user = user(serial)?.takeIf { !Spaces.isPrivate(serial) } ?: return true
        return runCatching { la.pinShortcuts(pkg, ids.toList(), user) }.isSuccess
    }

    @Volatile private var pinned: Map<Pair<String, Long>, Set<String>>? = null
    /** Hat Android die angehefteten Verknüpfungen schon angenommen (sonst: noch nicht Standard oder noch nie abgeglichen)? */
    val pinsAccepted get() = pinned != null

    /** Nach jeder Änderung (Geste gewählt, Sicherung geladen …): Pakete, deren Satz sich geändert hat, neu melden; beim ersten Mal alle. */
    // Läuft vom Startbildschirm und nach Laden/Umzug aus den Einstellungen, beide im Hintergrund: nie gleichzeitig
    @Synchronized
    fun syncAllPins(wanted: Map<Pair<String, Long>, Set<String>>) {
        // Dazu, was ein noch vorhandener Stand vor Laden/Umzug braucht (sonst wäre er nach dem Zurücknehmen tot)
        val targets = mergePins(wanted, runCatching { Store.heldPins() }.getOrDefault(emptyMap()))
        // Nicht Standard: Android nimmt nichts an; erst merken, wenn es wirklich gemeldet werden konnte
        if (!canShortcuts()) { pinned = null; return }
        val old = pinned
        val done = targets.toMutableMap()
        for (k in if (old == null) targets.keys else old.keys + targets.keys)
            if (old == null || old[k] != targets[k]) {
                // Nicht angenommen (Arbeitsprofil pausiert …): alten Stand behalten, dann wird es beim nächsten Abgleich wiederholt
                if (!pin(k.first, k.second, targets[k].orEmpty())) { val was = old?.get(k); if (was == null) done.remove(k) else done[k] = was }
            }
        pinned = done
    }

    fun startShortcut(ctx: Context, pkg: String, id: String, serial: Long, bounds: Rect? = null) {
        val user = user(serial)?.takeIf { !Spaces.isPrivate(serial) } ?: return
        try {
            la.startShortcut(pkg, id, bounds, reveal(ctx, bounds), user)
        } catch (e: Exception) {
            // Arbeitsprofil pausiert: wie bei Arbeits-Apps anbieten, es einzuschalten (ab Android 9 darf das der Startbildschirm)
            val paused = user != myUser && runCatching { um.isQuietModeEnabled(user) }.getOrDefault(false)
            when {
                paused && android.os.Build.VERSION.SDK_INT >= 28 && runCatching { um.requestQuietModeEnabled(false, user) }.isSuccess -> Unit
                paused -> toast(ctx, t("Arbeitsprofil ist pausiert", "Work profile is paused"))
                else -> toast(ctx, t("Verknüpfung nicht verfügbar", "Shortcut not available"))
            }
        }
    }

    fun toast(ctx: Context, s: String) = Notice.show(ctx, s)
}

/** Starts über Gimbo Home, nur lokal: kein Nutzungszugriff aufs System nötig; gebündelt im Hintergrund gespeichert. */
object Usage {
    /** Schlüssel zu (Anzahl, zuletzt in ms). */
    val data = mutableStateOf<Map<String, Pair<Int, Long>>>(emptyMap())
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    @Volatile private var dirty = false
    /** Ein Thread für alle Schreibvorgänge statt eines neuen je App-Start. */
    private val writer by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    /**
     * Ein App-Start schreibt nicht gleich: sonst schriebe jeder Start (mit fsync) die ganze Datei. Gesammelt wird 30 s, so geht bei
     * Neustart, Absturz oder eigenem Update höchstens das verloren; bei Speicherdruck ([HomeApp.onTrimMemory]) und vor dem
     * Installieren eines Updates wird sofort gespeichert.
     */
    private const val RECORD_DELAY = 30_000L
    private val save = Runnable {
        dirty = false
        val snap = data.value
        writer.execute {
            val o = org.json.JSONObject()
            for ((k, v) in snap) o.put(k, org.json.JSONArray().put(v.first).put(v.second))
            writeSynced(java.io.File(Apps.context.filesDir, "usage.json"), o.toString().toByteArray())
        }
    }

    fun load() = kotlin.concurrent.thread(name = "gimbo-usage") {
        val m = runCatching {
            val o = org.json.JSONObject(java.io.File(Apps.context.filesDir, "usage.json").readText())
            o.keys().asSequence().take(3000).associateWith { k -> o.getJSONArray(k).let { it.optInt(0) to it.optLong(1) } }
        }.getOrDefault(emptyMap())
        // Starts, die vor dem Laden kamen, zu den gespeicherten dazuzählen statt sie zu verwerfen
        main.post {
            val now = data.value
            data.value = m + now.mapValues { (k, v) -> m[k]?.let { o -> (o.first + v.first) to maxOf(o.second, v.second) } ?: v }
            loaded = true
            if (waiting.isNotEmpty()) {
                waiting.forEach { (from, to) -> rekey(from, to) }
                waiting.clear()
                // Gleich sichern: der bekannte Stand der Apps ist schon geschrieben, ein Neustart holte es nicht nach
                flush()
            }
        }
    }

    /** Seit der (Neu-)Installation nie geöffnet: ein Start vor der Installation zählt nicht. */
    fun openedBefore(a: AppInfo) = (data.value[a.key]?.second ?: 0L) < a.installed

    /** App ganz deinstalliert: ihre Starts vergessen, eine Neuinstallation fängt bei null an. */
    /** Starts einer App unter neuem Schlüssel weiterführen (neue Start-Aktivität): Zähler addiert, letzte Nutzung die neuere. */
    /** Nur im Hauptthread: Umschlüsseln vor dem Laden der Datei wartet darauf, sonst kämen die alten Zähler danach unter dem alten Schlüssel zurück. */
    private var loaded = false
    private val waiting = ArrayList<Pair<Set<String>, String>>()

    fun rekey(from: Set<String>, to: String) {
        if (!loaded) { waiting += from to to; return }
        val old = data.value.filterKeys { it in from }
        if (old.isEmpty()) return
        val merged = (old.values + listOfNotNull(data.value[to])).reduce { a, b -> (a.first + b.first) to maxOf(a.second, b.second) }
        data.value = data.value - from + (to to merged)
        main.removeCallbacks(save)
        dirty = true
        main.postDelayed(save, 3000)
    }

    fun forget(pkg: String, serial: Long) {
        val gone = data.value.keys.filter { it.startsWith("$pkg/") && it.endsWith("#$serial") }
        if (gone.isEmpty()) return
        data.value = data.value - gone.toSet()
        main.removeCallbacks(save)
        dirty = true
        main.postDelayed(save, 3000)
    }

    /** Sofort speichern, was noch wartet: Android kann den Prozess beenden, bevor die Sammelzeit um ist. */
    fun flush() {
        if (!dirty) return
        main.removeCallbacks(save)
        save.run()
    }

    fun record(key: String) {
        val cur = data.value[key]
        data.value = data.value + (key to ((cur?.first ?: 0) + 1 to System.currentTimeMillis()))
        // Wartet schon ein Speichern, nimmt es diesen Start mit: nicht neu stellen, sonst verschöbe jede Folge von Starts es immer weiter
        if (dirty) return
        dirty = true
        main.postDelayed(save, RECORD_DELAY)
    }

    fun recent(n: Int): List<String> = data.value.entries.sortedByDescending { it.value.second }.take(n).map { it.key }
    /** Meistgenutzt; bei Gleichstand die zuletzt geöffnete zuerst. */
    fun frequent(n: Int): List<String> = data.value.entries.sortedWith(compareByDescending<Map.Entry<String, Pair<Int, Long>>> { it.value.first }.thenByDescending { it.value.second }).take(n).map { it.key }
    fun count(key: String) = data.value[key]?.first ?: 0
}

/** Neue Apps eines Pakets im Profil [serial]: vor höchstens 10 Minuten installiert und noch nicht hinzugefügt. */
internal fun freshApps(list: List<AppInfo>, pkg: String, serial: Long, now: Long, done: Set<String>): List<AppInfo> =
    list.filter { it.pkg == pkg && it.serial == serial && it.key !in done && it.installed > 0 && now - it.installed in 0..10 * 60 * 1000L }

/** Apps, Verknüpfungen und Widgets aus Profilen, die es nicht mehr gibt, entfernen (Ordner und Stapel räumen sich dabei selbst auf). */
internal fun withoutUsers(items: List<Item>, alive: (Long) -> Boolean): List<Item> =
    items.filter { (it.kind == Kind.APP || it.kind == Kind.SHORTCUT || (it.kind == Kind.WIDGET && !it.isSearchBar)) && !alive(it.user) }
        .fold(items) { acc, it -> Layout.removeOne(acc, it.id) }

/** IDs der Widgets, die seit [before] weggefallen sind, gleich beim System freigeben. */
internal fun freeRemovedWidgets(before: List<Item>) {
    val now = Store.items.value.map { it.id }.toSet()
    before.filter { b -> b.kind == Kind.WIDGET && b.widget >= 0 && b.id !in now }.forEach { Widgets.delete(it.widget) }
}

/** Früher gesehene Pakete, die jetzt fehlen: deinstalliert (nach [gone]) und nur gerade nicht sichtbar. */
internal fun missingApps(was: Set<String>, present: Set<String>, gone: (String) -> Boolean): Pair<Set<String>, Set<String>> =
    (was - present).partition(gone).let { (lost, away) -> lost.toSet() to away.toSet() }

/** Je Profil lesen; ein fremdes, das wirft (gesperrt, pausiert), bleibt leer. null, wenn das eigene nicht lesbar ist: „keine Apps“ wäre falsch. */
internal fun <U, A> readProfiles(users: List<U>, own: U, read: (U) -> List<A>): List<Pair<U, List<A>>>? =
    users.map { u -> u to (runCatching { read(u) }.getOrElse { if (u == own) return null else emptyList() }) }

/** Pakete des eigenen Profils [me] vorher und jetzt (Schlüssel Paket/Klasse#Profil). */
internal fun catchUpPackages(before: Set<String>, now: Set<String>, me: Long): Pair<Set<String>, Set<String>> {
    fun pkgs(keys: Set<String>) = keys.filter { it.substringAfterLast('#') == me.toString() }.mapTo(HashSet()) { it.substringBefore('/') }
    return pkgs(before) to pkgs(now)
}

/** Pakete mit Widget im eigenen Profil [me], aber ohne Startsymbol in [known] (Schlüssel Paket/Klasse#Profil). */
internal fun widgetOnly(items: List<Item>, known: Set<String>, me: Long): Set<String> {
    val apps = known.filter { it.endsWith("#$me") }.mapTo(HashSet()) { it.substringBefore('/') }
    return items.filter { it.kind == Kind.WIDGET && !it.isSearchBar && it.user == me && it.pkg !in apps }.mapNotNullTo(HashSet()) { it.pkg }
}

/** Zwei Sätze angehefteter Verknüpfungen je Paket und Profil vereinen. */
internal fun mergePins(a: Map<Pair<String, Long>, Set<String>>, b: Map<Pair<String, Long>, Set<String>>): Map<Pair<String, Long>, Set<String>> =
    if (b.isEmpty()) a else (a.keys + b.keys).associateWith { a[it].orEmpty() + b[it].orEmpty() }

/** Neue Start-Aktivitäten [now], die verborgen bleiben müssen, weil alle bisherigen [prior] ausgeblendet waren. */
internal fun hiddenToo(pkg: String, serial: Long, prior: List<String>, now: List<String>, hidden: Set<String>): List<String> =
    if (prior.isEmpty() || !prior.all { "$pkg/$it#$serial" in hidden }) emptyList() else (now - prior.toSet()).map { "$pkg/$it#$serial" }

/** Start-Aktivitäten einer App, die eine geladene Sicherung kannte ([keys] = Paket/Klasse#Profil). */
internal fun restoredClasses(keys: Set<String>, pkg: String, serial: Long): List<String> =
    keys.filter { it.startsWith("$pkg/") && it.endsWith("#$serial") }.map { it.removePrefix("$pkg/").removeSuffix("#$serial") }

/** App-Schlüssel (Paket/Klasse#Profil) aus [keys], die nicht installiert sind; Gruppen- und andere Schlüssel zählen nicht. */
internal fun restoredMissing(keys: Set<String>, installed: Set<String>): Set<String> =
    keys.filterTo(HashSet()) { '/' in it && '#' in it && !it.startsWith("group:") && it !in installed }

/**
 * Datei sicher ersetzen: erst eine Kopie schreiben und auf den Speicher bringen (fsync), dann umbenennen. Ein harter Neustart
 * hinterlässt so den alten oder den neuen Stand, nie eine leere Datei. false: nicht geschrieben (alter Stand bleibt).
 */
internal fun writeSynced(f: java.io.File, bytes: ByteArray): Boolean {
    val tmp = java.io.File(f.path + ".tmp")
    return runCatching {
        java.io.FileOutputStream(tmp).use { out -> out.write(bytes); out.flush(); out.fd.sync() }
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }.onFailure { tmp.delete() }.isSuccess
}

internal const val REQ_UNINSTALL = 14
/** Grund des Dialogs (in Android nicht öffentlich benannt): 1 = gelöscht, -5 = vom Nutzer abgebrochen, sonst abgelehnt. */
private const val DELETE_RESULT = "android.intent.extra.INSTALL_RESULT"

/**
 * Hat Android das Deinstallieren abgelehnt? Neuere Dialoge melden auch „Abbrechen“ als [android.app.Activity.RESULT_FIRST_USER], dann ohne Grund.
 * Kam die Antwort sofort, hat der Dialog sich gar nicht erst gezeigt.
 */
internal fun uninstallRefused(code: Int, reason: Int?, ms: Long): Boolean =
    code == android.app.Activity.RESULT_FIRST_USER && if (reason != null) reason != 1 && reason != -5 else ms < 800
