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
import android.provider.Settings as SystemSettings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

/** Deutsch bei deutscher Systemsprache, sonst Englisch (wie in der ganzen Gimbo-Familie). */
fun t(de: String, en: String) = if (Locale.getDefault().language == "de") de else en

/**
 * Was Gesten auslösen. Sperren, Übersicht und (zuverlässig) Benachrichtigungen gehen nur über die Bedienungshilfe
 * [LockService]; ohne sie klappt die Statusleiste über den Systemdienst auf, das Sperren fragt nach der Freigabe.
 */
object Actions {
    /** Gesetzt, wenn eine Aktion die Bedienungshilfe braucht, die noch fehlt: der Startbildschirm erklärt es dann. */
    val needAccessibility = mutableStateOf(false)

    fun label(a: String): String = when {
        a == Action.NONE -> t("Nichts", "Nothing")
        a == Action.DRAWER -> t("App-Schublade", "App drawer")
        a == Action.SEARCH -> t("Apps suchen", "Search apps")
        a == Action.NOTIFICATIONS -> t("Benachrichtigungen", "Notifications")
        a == Action.QUICK -> t("Schnelleinstellungen", "Quick settings")
        a == Action.LOCK -> t("Bildschirm sperren", "Lock screen")
        a == Action.RECENTS -> t("Letzte Apps", "Recent apps")
        a == Action.SETTINGS -> t("Gimbo-Home-Einstellungen", "Gimbo Home settings")
        a.startsWith(Action.APP) -> a.removePrefix(Action.APP).let { key -> Apps.list.value.firstOrNull { it.key == key }?.let(Apps::label) ?: t("App", "App") }
        else -> a
    }

    /** Führt alles aus, was keine Oberfläche braucht. Schublade und Suche erledigt der Startbildschirm selbst ([ui]). */
    fun run(ctx: Context, a: String, ui: (String) -> Unit) {
        when {
            a == Action.NONE -> Unit
            a == Action.DRAWER || a == Action.SEARCH -> ui(a)
            a == Action.SETTINGS -> open(ctx, Intent(ctx, SettingsActivity::class.java))
            a == Action.NOTIFICATIONS -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) statusBar(ctx, "expandNotificationsPanel")
            a == Action.QUICK -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) statusBar(ctx, "expandSettingsPanel")
            a == Action.RECENTS -> if (!LockService.global(AccessibilityService.GLOBAL_ACTION_RECENTS)) needAccessibility.value = true
            a == Action.LOCK -> when {
                Build.VERSION.SDK_INT < 28 -> Apps.toast(ctx, t("Sperren per Geste gibt es erst ab Android 9", "Lock gesture needs Android 9 or newer"))
                !LockService.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) -> needAccessibility.value = true
            }
            a.startsWith(Action.APP) -> {
                val key = a.removePrefix(Action.APP)
                val app = Apps.list.value.firstOrNull { it.key == key } ?: return Apps.toast(ctx, t("App nicht gefunden", "App not found"))
                Apps.launch(ctx, app.pkg, app.cls, app.serial)
            }
        }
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

    // ---------------------------------------------------------------- Standard-Startbildschirm und Rechte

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

/**
 * Bedienungshilfe nur für Sperren, Übersicht und Benachrichtigungen per Geste. Sie liest keine Bildschirminhalte
 * und empfängt keine Ereignisse (siehe res/xml/lock_service.xml); sie führt nur die drei globalen Aktionen aus.
 */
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
