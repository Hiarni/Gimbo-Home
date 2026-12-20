package dev.hiarni.gimbo.home

import android.content.ActivityNotFoundException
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
import android.widget.Toast
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import java.text.Collator

/** Eine startbare App (je Profil: Arbeitsprofil-Apps erscheinen eigens, mit Koffer-Abzeichen). */
data class AppInfo(val pkg: String, val cls: String, val user: UserHandle, val serial: Long, val label: String, val system: Boolean) {
    val key get() = "$pkg/$cls#$serial"
    val component get() = ComponentName(pkg, cls)
}

/** Alle startbaren Apps über LauncherApps; Änderungen (Installieren, Entfernen, Update) kommen per Rückruf, ohne Abfragen im Hintergrund. */
object Apps {
    val list = mutableStateOf<List<AppInfo>>(emptyList())
    /** Steigt, wenn sich App-Verknüpfungen ändern (angeheftete neu laden). */
    val shortcutsVersion = mutableIntStateOf(0)

    lateinit var la: LauncherApps
        private set
    private lateinit var um: UserManager
    @android.annotation.SuppressLint("StaticFieldLeak") // Application-Kontext, lebt so lange wie der Prozess
    private lateinit var app: Context
    @Volatile private var infos: Map<String, LauncherActivityInfo> = emptyMap()
    private val worker by lazy { Handler(HandlerThread("gimbo-apps").apply { start() }.looper) }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile var loaded = false
        private set

    /** Application-Kontext (für Teile ohne eigenen). */
    val context: Context get() = app

    fun init(ctx: Context) {
        app = ctx.applicationContext
        la = app.getSystemService(LauncherApps::class.java)
        um = app.getSystemService(UserManager::class.java)
        la.registerCallback(callback, main)
        reload()
    }

    val myUser: UserHandle get() = Process.myUserHandle()
    fun serial(user: UserHandle) = um.getSerialNumberForUser(user)
    fun user(serial: Long): UserHandle? = um.getUserForSerialNumber(serial)
    fun info(key: String): LauncherActivityInfo? = infos[key]
    fun find(pkg: String, cls: String, serial: Long) = list.value.firstOrNull { it.pkg == pkg && it.cls == cls && it.serial == serial }

    /** Liste neu aufbauen (im Hintergrund), danach [then] auf dem Hauptthread mit der alten und neuen Liste. */
    fun reload(then: ((List<AppInfo>, List<AppInfo>) -> Unit)? = null) { worker.post { load(then) } }

    private fun load(then: ((List<AppInfo>, List<AppInfo>) -> Unit)?) {
        val map = HashMap<String, LauncherActivityInfo>()
        val out = ArrayList<AppInfo>()
        for (user in runCatching { la.profiles }.getOrDefault(listOf(myUser))) {
            // Ein gesperrtes oder pausiertes Arbeitsprofil liefert nichts oder wirft: dann ohne dieses Profil
            val acts = runCatching { la.getActivityList(null, user) }.getOrDefault(emptyList())
            val serial = serial(user)
            for (a in acts) {
                val ai = AppInfo(a.componentName.packageName, a.componentName.className, user, serial, a.label?.toString().orEmpty().trim(),
                    a.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
                if (ai.pkg == app.packageName && user == myUser) continue // sich selbst nicht in der Schublade zeigen
                map[ai.key] = a
                out += ai
            }
        }
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val sorted = out.sortedWith { a, b -> collator.compare(a.label, b.label) }
        infos = map
        loaded = true
        main.post {
            val old = list.value
            list.value = sorted
            then?.invoke(old, sorted)
        }
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(pkg: String, user: UserHandle) = reload { old, new ->
            Icons.forget(pkg)
            if (!Store.settings.value.autoAdd || user != myUser) return@reload
            // Nur wirklich neue Apps auf den Startbildschirm, nicht nach einem Update oder Wiederherstellen
            val before = old.filter { it.pkg == pkg }.map { it.key }.toSet()
            val added = new.filter { it.pkg == pkg && it.serial == serial(user) && it.key !in before }
            if (old.isEmpty() || added.isEmpty()) return@reload
            Store.edit { items ->
                var out = items
                for (a in added) {
                    if (out.any { it.kind == Kind.APP && it.pkg == a.pkg && it.cls == a.cls && it.user == a.serial }) continue
                    val s = Store.settings.value
                    val (p, x, y) = Layout.firstFree(out, 1, 1, s.grid)
                    out = out + Item(Layout.nextId(out), Kind.APP, DESKTOP, p, x, y, pkg = a.pkg, cls = a.cls, user = a.serial)
                }
                out
            }
        }

        override fun onPackageRemoved(pkg: String, user: UserHandle) = reload { _, new ->
            Icons.forget(pkg)
            val serial = serial(user)
            // Erst entfernen, wenn die App wirklich weg ist (nicht nur kurz während eines Updates)
            if (new.any { it.pkg == pkg && it.serial == serial }) return@reload
            Store.edit { items -> items.filter { it.pkg == pkg && it.user == serial && it.kind != Kind.FOLDER }.fold(items) { acc, it -> Layout.remove(acc, it.id) } }
        }

        override fun onPackageChanged(pkg: String, user: UserHandle) = reload { _, _ -> Icons.forget(pkg) }
        override fun onPackagesAvailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = reload { _, _ -> pkgs.forEach(Icons::forget) }
        override fun onPackagesUnavailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesSuspended(pkgs: Array<out String>, user: UserHandle) = reload { _, _ -> pkgs.forEach(Icons::forget) }
        override fun onPackagesUnsuspended(pkgs: Array<out String>, user: UserHandle) = reload { _, _ -> pkgs.forEach(Icons::forget) }
        override fun onShortcutsChanged(pkg: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
            Icons.forget(pkg)
            shortcutsVersion.intValue++
        }
    }

    /** Angezeigter Name: eigener Name aus den Einstellungen, sonst der der App. */
    fun label(a: AppInfo) = Store.settings.value.names[a.key] ?: a.label

    // ---------------------------------------------------------------- Starten und Verwalten

    fun launch(ctx: Context, pkg: String, cls: String, serial: Long, bounds: Rect? = null) {
        val user = user(serial) ?: return toast(ctx, t("App nicht gefunden", "App not found"))
        try {
            la.startMainActivity(ComponentName(pkg, cls), user, bounds, null)
        } catch (e: Exception) {
            // Komponente weg (z. B. nach Update umbenannt): die Haupt-Aktivität des Pakets versuchen
            val alt = runCatching { la.getActivityList(pkg, user).firstOrNull() }.getOrNull()
            if (alt != null) runCatching { la.startMainActivity(alt.componentName, user, bounds, null) }.onFailure { toast(ctx, t("App lässt sich nicht starten", "Can't open the app")) }
            else toast(ctx, t("App nicht gefunden", "App not found"))
        }
    }

    fun details(ctx: Context, pkg: String, cls: String, serial: Long) {
        val user = user(serial) ?: return
        runCatching { la.startAppDetailsActivity(ComponentName(pkg, cls), user, null, null) }
    }

    fun uninstall(ctx: Context, pkg: String, serial: Long) {
        val i = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        user(serial)?.let { i.putExtra(Intent.EXTRA_USER, it) }
        try { ctx.startActivity(i) } catch (e: ActivityNotFoundException) { toast(ctx, t("Deinstallieren nicht möglich", "Can't uninstall")) }
    }

    fun isSystem(pkg: String, serial: Long) = list.value.firstOrNull { it.pkg == pkg && it.serial == serial }?.system ?: true

    // ---------------------------------------------------------------- App-Verknüpfungen (lange drücken)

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

    fun pinned(pkg: String, id: String, serial: Long): ShortcutInfo? = runCatching {
        val user = user(serial) ?: return null
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(listOf(id))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
        la.getShortcuts(q, user)?.firstOrNull()
    }.getOrNull()

    /** Android merkt sich angeheftete Verknüpfungen je Paket als Ganzes: immer alle vom Startbildschirm melden. */
    fun syncPins(items: List<Item>, pkg: String, serial: Long) {
        if (!canShortcuts()) return
        val user = user(serial) ?: return
        val ids = items.filter { it.kind == Kind.SHORTCUT && it.pkg == pkg && it.user == serial }.mapNotNull { it.shortcut }.distinct()
        runCatching { la.pinShortcuts(pkg, ids, user) }
    }

    fun startShortcut(ctx: Context, pkg: String, id: String, serial: Long, bounds: Rect? = null) {
        val user = user(serial) ?: return
        try {
            la.startShortcut(pkg, id, bounds, null, user)
        } catch (e: Exception) {
            toast(ctx, t("Verknüpfung nicht verfügbar", "Shortcut not available"))
        }
    }

    fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
}
