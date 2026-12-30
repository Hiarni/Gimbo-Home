package dev.hiarni.gimbo.home

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.provider.MediaStore
import androidx.compose.ui.graphics.vector.ImageVector
import android.provider.Settings as SystemSettings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

/** Deutsch bei deutscher Systemsprache, sonst Englisch. */
fun t(de: String, en: String) = if (Locale.getDefault().language == "de") de else en

/** Zahl mit Einzahl oder Mehrzahl („1 App“, „3 Apps“); in beide Texte von [t] einsetzen. */
fun amount(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** Sperren, Übersicht und (zuverlässig) Benachrichtigungen nur über [LockService]; ohne ihn klappt die Statusleiste per Systemdienst auf. */
object Actions {
    /** Gesetzt, wenn eine Aktion die Bedienungshilfe braucht, die noch fehlt: der Startbildschirm erklärt es dann. */
    val needAccessibility = mutableStateOf(false)

    fun label(a: String): String = when {
        a == Action.NONE -> t("Nichts", "Nothing")
        a == Action.DRAWER -> t("App-Übersicht", "App drawer")
        a == Action.SEARCH -> t("Apps suchen", "Search apps")
        a == Action.FILTER -> t("Suche eingrenzen", "Narrow search")
        a == Action.NOTIFICATIONS -> t("Benachrichtigungen", "Notifications")
        a == Action.QUICK -> t("Schnelleinstellungen", "Quick settings")
        a == Action.LOCK -> t("Bildschirm sperren", "Lock screen")
        a == Action.RECENTS -> t("Letzte Apps", "Recent apps")
        a == Action.SETTINGS -> t("Home-Einstellungen", "Home settings")
        a == Action.PAGES -> t("Seitenübersicht", "Page overview")
        a == Action.WIDGETS -> t("Widgets", "Widgets")
        a == Action.WALLPAPER -> t("Hintergrundbild", "Wallpaper")
        a == Action.FLASHLIGHT -> t("Taschenlampe", "Flashlight")
        a == Action.CAMERA -> t("Kamera", "Camera")
        a == Action.ASSISTANT -> t("Assistent", "Assistant")
        a == Action.SCREENSHOT -> t("Screenshot", "Screenshot")
        a == Action.POWER -> t("Ein/Aus-Menü", "Power menu")
        a == Action.SPLIT -> t("Geteilter Bildschirm", "Split screen")
        a == Action.CALENDAR -> t("Kalender", "Calendar")
        a == Action.STORE -> t("App-Store", "App store")
        a == Action.BROWSER -> t("Browser", "Browser")
        // Gesperrt keine geschützte App beim Namen nennen (Gesten, Knöpfe, Wischgesten je Symbol in den Einstellungen)
        a.startsWith(Action.APP) -> a.removePrefix(Action.APP).let { key ->
            if (hiddenLocked() && key in Store.settings.value.hidden) t("Geschützte App", "Protected app")
            else Apps.list.value.firstOrNull { it.key == key }?.let(Apps::label) ?: t("App", "App")
        }
        a.startsWith(Action.SHORTCUT) -> shortcutLabel(a)
        else -> a
    }

    // Nur im Hauptthread. Je Verknüpfung: Stand (Verknüpfungen, Apps) und Name. Gefragt wird das System im Hintergrund,
    // bis dahin gilt der bekannte oder der App-Name (Messenger ändern ihre Verknüpfungen bei jeder Nachricht)
    private val shortcutLabels = androidx.compose.runtime.mutableStateMapOf<String, Pair<Long, String>>()
    private val asking = HashSet<String>()
    private val labelWorker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    // Mit der Sperre: gesperrt nie der Name eines geschützten Eintrags (siehe [Apps.entryOf])
    // Nur die Verknüpfungen dieses Pakets: eine neue Chat-Nachricht einer anderen App fragt nicht alle Namen neu ab
    private fun labelStamp(pkg: String) = labelStamp(Apps.shortcutVersion(pkg), System.identityHashCode(Apps.list.value), Store.settings.value.hidden, hiddenLocked())

    /** Auch die ausgeblendeten Apps zählen: eine eben ausgeblendete geschützte App bliebe sonst beim gemerkten Namen. */
    internal fun labelStamp(version: Int, list: Int, hidden: Set<String>, locked: Boolean) = ((version.toLong() * 31 + list) * 31 + hidden.hashCode()) * 2 + if (locked) 1 else 0

    /** Beim Auswählen schon bekannt: dann braucht die Anzeige keine Abfrage beim System. */
    fun rememberShortcutLabel(a: String, label: String) { Action.parseShortcut(a)?.let { shortcutLabels[a] = labelStamp(it.first) to label } }

    /** „App · Verknüpfung“; fehlt die Verknüpfung (Gimbo Home nicht Standard, App entfernt), nur der App-Name. */
    private fun shortcutLabel(a: String): String {
        val (pkg, id, serial) = Action.parseShortcut(a) ?: return t("Verknüpfung", "Shortcut")
        val stamp = labelStamp(pkg)
        val known = shortcutLabels[a]
        if (known?.first == stamp) return known.second
        // Gesperrt auch den Verknüpfungsnamen einer geschützten App nicht zeigen (ganzes Paket oder nur ihr Startsymbol)
        val locked = hiddenLocked()
        val hidden = Store.settings.value.hidden
        if (locked && "$pkg#$serial" in hiddenPackages(Apps.list.value.map { it.key }, hidden)) return t("Geschützte App", "Protected app")
        val app = Apps.entryOf(pkg, serial)?.let(Apps::label)
        if (asking.add(a)) labelWorker.execute {
            val info = Apps.pinned(pkg, id, serial)
            val own = locked && info?.activity?.let { "$pkg/${it.className}#$serial" in hidden } == true
            val sc = info?.shortLabel?.toString()?.takeIf { it.isNotBlank() }
            val label = if (own) t("Geschützte App", "Protected app") else listOfNotNull(app, sc).joinToString(" · ").ifEmpty { t("Verknüpfung", "Shortcut") }
            main.post { asking.remove(a); shortcutLabels[a] = stamp to label }
        }
        // Gesperrt nicht den entsperrt gemerkten Namen überbrücken: er könnte zu einem geschützten Startsymbol gehören
        return known?.second?.takeIf { !locked } ?: app ?: t("Verknüpfung", "Shortcut")
    }

    /** Zeigt die Aktion auf eine App, die gesperrt nicht verraten werden darf? Dieselbe Regel wie beim Namen. */
    fun concealed(a: String): Boolean {
        if (!hiddenLocked() || !a.startsWith(Action.APP) && !a.startsWith(Action.SHORTCUT)) return false
        if (label(a) == t("Geschützte App", "Protected app")) return true
        // Zu welchem Startsymbol eine Verknüpfung gehört, steht erst nach der Abfrage fest: bis dahin vorsichtshalber verborgen
        val (pkg, _, serial) = Action.parseShortcut(a) ?: return false
        return shortcutLabels[a]?.first != labelStamp(pkg) && partlyHidden(pkg, serial, Store.settings.value.hidden)
    }
    internal fun partlyHidden(pkg: String, serial: Long, hidden: Set<String>) = hidden.any { it.startsWith("$pkg/") && it.endsWith("#$serial") }

    /** Kurzer Name unter einem Aktions-Symbol (passt in eine Rasterzelle). */
    fun short(a: String): String = when (a) {
        Action.DRAWER -> t("Apps", "Apps")
        Action.SEARCH -> t("Suchen", "Search")
        Action.NOTIFICATIONS -> t("Meldungen", "Alerts")
        Action.QUICK -> t("Schalter", "Toggles")
        Action.LOCK -> t("Sperren", "Lock")
        Action.RECENTS -> t("Zuletzt", "Recents")
        Action.SETTINGS -> t("Anpassen", "Customize")
        Action.PAGES -> t("Seiten", "Pages")
        Action.WALLPAPER -> t("Hintergrund", "Wallpaper")
        Action.FLASHLIGHT -> t("Lampe", "Torch")
        Action.POWER -> t("Ein/Aus", "Power")
        Action.SPLIT -> t("Teilen", "Split")
        else -> label(a)
    }

    /** Führt alles aus, was keine Oberfläche braucht. Schublade und Suche erledigt der Startbildschirm selbst ([ui]). */
    fun run(ctx: Context, a: String, ui: (String) -> Unit) {
        when {
            a == Action.NONE -> Unit
            a == Action.DRAWER || a == Action.SEARCH || a == Action.PAGES || a == Action.WIDGETS -> ui(a)
            a == Action.WALLPAPER -> Chooser.open(ctx, Chooser.WALLPAPER, label(a), Intent(Intent.ACTION_SET_WALLPAPER))
            a == Action.FLASHLIGHT -> Torch.toggle(ctx)
            // Eigene Auswahl statt der des Systems: die zeigte auch geschützte ausgeblendete Apps (etwa einen zweiten Store)
            a == Action.CALENDAR -> Chooser.open(ctx, Chooser.CALENDAR, label(a), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))
            a == Action.STORE -> Chooser.open(ctx, Chooser.STORE, label(a), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MARKET))
            a == Action.BROWSER -> Chooser.open(ctx, Chooser.BROWSER, label(a), Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER))
            // Eigene Auswahl nur, wenn die von Android eine geschützte App zeigte
            a == Action.CAMERA -> Chooser.openGuarded(ctx, "camera", label(a), Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) {
                Apps.toast(ctx, t("Keine Kamera-App gefunden", "No camera app found"))
            }
            a == Action.ASSISTANT -> Chooser.openGuarded(ctx, "assistant", label(a), Intent(Intent.ACTION_ASSIST), Intent(Intent.ACTION_VOICE_COMMAND)) {
                Apps.toast(ctx, t("Kein Assistent eingerichtet", "No assistant set up"))
            }
            a == Action.SCREENSHOT -> when {
                Build.VERSION.SDK_INT < 28 -> Apps.toast(ctx, t("Screenshot per Geste gibt es erst ab Android 9", "Screenshot gesture needs Android 9 or newer"))
                !LockService.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) -> needAccessibility.value = true
            }
            a == Action.POWER -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)) needAccessibility.value = true
            a == Action.SPLIT -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)) needAccessibility.value = true
            a == Action.SETTINGS -> open(ctx, Intent(ctx, SettingsActivity::class.java))
            a == Action.NOTIFICATIONS -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) statusBar(ctx, "expandNotificationsPanel")
            a == Action.QUICK -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) statusBar(ctx, "expandSettingsPanel")
            a == Action.RECENTS -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_RECENTS)) needAccessibility.value = true
            a == Action.LOCK -> when {
                Build.VERSION.SDK_INT < 28 -> Apps.toast(ctx, t("Sperren per Geste gibt es erst ab Android 9", "Lock gesture needs Android 9 or newer"))
                !LockService.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) -> needAccessibility.value = true
            }
            a.startsWith(Action.SHORTCUT) -> Action.parseShortcut(a)?.let { (pkg, id, serial) -> Apps.startShortcut(ctx, pkg, id, serial) }
            a.startsWith(Action.APP) -> {
                val key = a.removePrefix(Action.APP)
                val app = Apps.list.value.firstOrNull { it.key == key } ?: return Apps.toast(ctx, t("App nicht gefunden", "App not found"))
                Apps.launch(ctx, app.pkg, app.cls, app.serial)
            }
        }
    }

    fun icon(a: String): ImageVector = when (a) {
        Action.DRAWER -> Ic.Apps
        Action.SEARCH -> Ic.Search
        Action.NOTIFICATIONS -> Ic.Bell
        Action.QUICK -> Ic.Tune
        Action.PAGES -> Ic.Pages
        Action.LOCK -> Ic.Lock
        Action.RECENTS -> Ic.Recents
        Action.SCREENSHOT -> Ic.Screenshot
        Action.POWER -> Ic.Power
        Action.SPLIT -> Ic.Split
        Action.FLASHLIGHT -> Ic.Flashlight
        Action.CAMERA -> Ic.Camera
        Action.ASSISTANT -> Ic.Mic
        Action.FILTER -> Ic.Filter
        Action.WIDGETS -> Ic.Widgets
        Action.WALLPAPER -> Ic.Wallpaper
        Action.SETTINGS -> Ic.Settings
        Action.CALENDAR -> Ic.Calendar
        Action.STORE -> Ic.Store
        Action.BROWSER -> Ic.Globe
        else -> if (a.startsWith(Action.SHORTCUT)) Ic.Link else if (a.startsWith(Action.APP)) Ic.Apps else Ic.Home
    }


    /** Statusleiste per Systemdienst aufklappen (Recht EXPAND_STATUS_BAR, ohne Rückfrage). Nicht öffentlich, aber seit Android 4 stabil. */
    @SuppressLint("WrongConstant")
    private fun statusBar(ctx: Context, method: String) {
        runCatching {
            val sb = ctx.getSystemService("statusbar")
            sb.javaClass.getMethod(method).invoke(sb)
        }.onFailure { needAccessibility.value = true }
    }

    fun accessibilityOn(ctx: Context): Boolean {
        val enabled = SystemSettings.Secure.getString(ctx.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, LockService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun openAccessibility(ctx: Context) = open(ctx, Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS))

    fun isDefaultHome(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) return@runCatching ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == ctx.packageName
    }.getOrDefault(false)

    /** Ab Android 10 die System-Abfrage „Als Standard festlegen?“, davor die Auswahl in den Einstellungen. */
    fun homeRoleIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME)
        else Intent(SystemSettings.ACTION_HOME_SETTINGS)

    fun openHomeSettings(ctx: Context) = open(ctx, Intent(SystemSettings.ACTION_HOME_SETTINGS))

    /** Auswahl der Startbildschirm-Apps von Android; manche Hersteller haben sie nur unter Standard-Apps. */
    fun switchHome(ctx: Context) {
        if (!openHomeSettings(ctx) && !open(ctx, Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) open(ctx, Intent(SystemSettings.ACTION_SETTINGS))
    }

    /** Name des jetzigen Standard-Startbildschirms, null wenn keiner festgelegt ist. */
    fun homeName(ctx: Context): String? = runCatching {
        val pm = ctx.packageManager
        val r = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY) ?: return@runCatching null
        // Ohne Standard antwortet die Auswahl des Systems selbst
        if (r.activityInfo.packageName == "android" || r.activityInfo.name.endsWith("ResolverActivity")) null else r.loadLabel(pm).toString()
    }.getOrNull()

    fun openNotificationAccess(ctx: Context) {
        val me = ComponentName(ctx, Badges.Listener::class.java)
        // Ab Android 11 direkt zur Zeile von Gimbo Home, sonst die Liste
        if (Build.VERSION.SDK_INT >= 30 && open(ctx, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(SystemSettings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me.flattenToString()))) return
        open(ctx, Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun ignoresBattery(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    @SuppressLint("BatteryLife") // Nur auf ausdrücklichen Wunsch: hält die Markenzählung auf strengen Herstellern am Leben
    fun askBattery(ctx: Context) {
        if (!open(ctx, Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))))
            open(ctx, Intent(SystemSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** Hersteller, die Hintergrund-Dienste (auch die Marken) ohne „Autostart“ beenden. */
    val strictMaker: Boolean get() = Build.MANUFACTURER.lowercase(Locale.ROOT) in setOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "vivo", "realme", "oneplus", "meizu", "asus")

    /** Autostart-Seite des Herstellers (bekannte Adressen), sonst die App-Infos. */
    fun openAutostart(ctx: Context) {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"),
        )
        for (c in candidates) if (open(ctx, Intent().setComponent(c))) return
        open(ctx, Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    }

    fun open(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }
}

/** Taschenlampe ohne Kamera-Recht: CameraManager schaltet nur das Blitzlicht; der Zustand kommt per Rückruf (auch wenn andere schalten). */
object Torch {
    private val state = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private var registered = false
    private var pending = false
    /** Kamera mit Blitz: einmal gesucht, die Liste der Kameras ändert sich nicht. */
    private var flash: String? = null

    fun toggle(ctx: Context) {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return
        if (pending) return
        if (!registered) {
            registered = true
            pending = true
            // Der Rückruf meldet den aktuellen Zustand gleich nach dem Anmelden: erst danach schalten (sonst wirkt das erste Tippen nicht)
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            runCatching {
                cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { state[cameraId] = enabled }
                }, main)
            }
            main.postDelayed({ pending = false; toggle(ctx) }, 150)
            return
        }
        val id = flash ?: runCatching { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull()
            ?.also { flash = it } ?: return Apps.toast(ctx, t("Kein Blitzlicht gefunden", "No flashlight found"))
        val on = state[id] == true
        runCatching { cm.setTorchMode(id, !on); state[id] = !on }.onFailure { Apps.toast(ctx, t("Taschenlampe gerade nicht verfügbar", "Flashlight not available right now")) }
    }
}

/** Führt nur globale Aktionen aus: liest keine Bildschirminhalte, empfängt keine Ereignisse (res/xml/lock_service.xml). */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this; Actions.needAccessibility.value = false }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }

    companion object {
        @SuppressLint("StaticFieldLeak") // nur solange verbunden
        @Volatile private var instance: LockService? = null
        fun global(action: Int): Boolean = instance?.performGlobalAction(action) == true
    }
}
