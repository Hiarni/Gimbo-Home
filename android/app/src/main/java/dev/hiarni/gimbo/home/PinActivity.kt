package dev.hiarni.gimbo.home

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Build
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text

/** „Zum Startbildschirm“-Anfragen anderer Apps; Android schickt sie nur an den Standard-Startbildschirm. */
class PinActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Die Anfrage kommt über einen Binder der anfragenden App: was sie liefert oder wirft, darf den Startbildschirm nicht beenden
        val req = runCatching { Apps.la.getPinItemRequest(intent)?.takeIf { it.isValid } }.getOrNull()
        val resumed = savedInstanceState?.getInt(KEY_ID, -1) ?: -1
        // Nur einmal lesen: geprüft, angezeigt und abgelegt wird dasselbe, auch wenn die App beim nächsten Fragen etwas anderes liefert
        val shortcut = runCatching { req?.takeIf { it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo }.getOrNull()
        val provider = if (shortcut != null) null else runCatching { req?.getAppWidgetProviderInfo(this) }.getOrNull()
        val name = req?.let { runCatching {
            when {
                shortcut != null -> (shortcut.shortLabel ?: shortcut.longLabel)?.toString()
                else -> provider?.let { i -> Widgets.provider(i.provider.packageName, i.provider.className, Apps.serial(i.profile)) }?.loadLabel(packageManager)
            }.orEmpty()
        }.getOrNull() }
        // Gesperrt nichts von geschützten ausgeblendeten Apps annehmen (wie in der Widget-Auswahl); ein Widget heißt wie beim System
        // eingetragen, nicht wie in der Anfrage (die könnte eine fremde App gefälscht haben)
        val blocked = req != null && (runCatching { fromSpace(shortcut, provider) }.getOrDefault(true) || hiddenLocked() && runCatching { protectedTarget(shortcut, provider) }.getOrDefault(true))
        // Gesperrtes Layout: auch von anderen Apps nichts ablegen lassen
        val locked = Store.settings.value.lockLayout
        if (req == null || name == null || blocked || locked) {
            if (locked && req != null && !blocked) lockedNotice(this)
            // Anfrage inzwischen ungültig: eine schon belegte Widget-ID wieder freigeben
            if (resumed >= 0) { runCatching { Widgets.host.deleteAppWidgetId(resumed) }; Widgets.clearPin(resumed) }
            return finish()
        }
        // Neu erzeugt (Drehen, Hell/Dunkel, Prozess beendet), während Verbinden oder Einrichten offen war: dort weitermachen
        if (resumed >= 0) {
            val info = provider
            // Ein anderes Widget als das vor dem Neuaufbau bestätigte: nicht weitermachen
            if (info == null || info.provider.flattenToString() != savedInstanceState?.getString(KEY_PROVIDER)) { runCatching { Widgets.host.deleteAppWidgetId(resumed) }; Widgets.clearPin(resumed); return finish() }
            widget = Triple(req, info, resumed)
        }
        setContent {
            var asking by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(resumed < 0) }
            if (asking) HomeTheme {
                GimboDialog(
                    onDismissRequest = { finish() },
                    title = { Text(t("Zum Startbildschirm hinzufügen?", "Add to home screen?")) },
                    text = { Text(name) },
                    confirmButton = { DialogButton(t("Hinzufügen", "Add"), onClick = { asking = false; if (runCatching { accept(req, shortcut, provider) }.getOrElse { release(); true }) finish() }) },
                    dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { finish() }) },
                )
            }
        }
    }

    /** Aus dem vertraulichen Profil kommt nichts auf den Startbildschirm: dort bliebe es auch gesperrt sichtbar. */
    private fun fromSpace(shortcut: ShortcutInfo?, provider: AppWidgetProviderInfo?): Boolean {
        val user = shortcut?.userHandle ?: provider?.profile
        return user != null && user != Apps.myUser && user !in Spaces.others()
    }

    /** Gehört die Anfrage zu einer geschützten ausgeblendeten App (ganzes Paket oder, bei einer Verknüpfung, ihr Startsymbol)? */
    private fun protectedTarget(sc: ShortcutInfo?, provider: AppWidgetProviderInfo?): Boolean {
        val hidden = Store.settings.value.hidden
        val block = hiddenPackages(Apps.list.value.map { it.key }, hidden)
        return if (sc != null) {
            val serial = Apps.serial(sc.userHandle)
            "${sc.`package`}#$serial" in block || "${sc.`package`}/${sc.activity?.className}#$serial" in hidden
        } else {
            val info = provider ?: return true
            "${info.provider.packageName}#${Apps.serial(info.profile)}" in block
        }
    }

    /** true = fertig (Verknüpfung liegt oder Fehler); false = Widget-Ablauf läuft weiter und beendet die Activity selbst. */
    private fun accept(req: LauncherApps.PinItemRequest, shortcut: ShortcutInfo?, provider: AppWidgetProviderInfo?): Boolean {
        if (!req.isValid) return true
        val s = Store.settings.value
        // Während der Rückfrage gesperrt
        if (s.lockLayout) { lockedNotice(this); return true }
        if (shortcut != null) {
            val info = shortcut
            // Längere IDs kürzt das Speichern: nach einem Neustart fände die Verknüpfung ihr Ziel nicht mehr
            if (info.id.length > Layout.MAX_SHORTCUT_ID) { Apps.toast(this, t("Diese Verknüpfung lässt sich nicht hinzufügen", "This shortcut can't be added")); return true }
            // Dieselbe Verknüpfung erneut angeheftet (z. B. zweimal „Zum Startbildschirm“): Android fragt trotzdem, ein zweites Symbol braucht es nicht
            val serial = Apps.serial(info.userHandle)
            val there = Store.items.value.any { it.kind == Kind.SHORTCUT && it.pkg == info.`package` && it.user == serial && it.shortcut == info.id }
            // Vor dem Annehmen: sonst meldete die App Erfolg, und es läge nichts da
            if (!there && Layout.freeSpot(Store.items.value, s.unit, s.unit, s.grid) == null) { Apps.toast(this, t("Kein Platz", "No room")); return true }
            if (!runCatching { req.accept() }.getOrDefault(false)) return true
            // Eine fremde App könnte die Anfrage gefälscht haben: nur ablegen, was Android wirklich für Gimbo Home angeheftet hat
            val real = Apps.pinned(info.`package`, info.id, serial)?.takeIf { it.isPinned }
            if (real == null) { Apps.toast(this, t("Diese Verknüpfung lässt sich nicht hinzufügen", "This shortcut can't be added")); return true }
            if (there) {
                Apps.toast(this, t("Liegt schon auf dem Startbildschirm", "Already on the home screen")); return true
            }
            Store.edit { list ->
                val (pg, x, y) = Layout.freeSpot(list, s.unit, s.unit, s.grid) ?: return@edit list
                list + Item(Layout.nextId(list), Kind.SHORTCUT, DESKTOP, pg, x, y, s.unit, s.unit, pkg = info.`package`, user = serial,
                    shortcut = info.id, label = (real.shortLabel ?: real.longLabel)?.toString())
            }
            return true
        }
        val info = provider ?: return true
        val id = Widgets.host.allocateAppWidgetId()
        widget = Triple(req, info, id)
        Widgets.savePin(id) // vor dem Aufräumen beim Start des Startbildschirms schützen
        // Android verbindet angefragte Widgets nicht selbst: erst verbinden (notfalls mit Rückfrage), dann annehmen
        val ok = runCatching { Widgets.awm.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, req.getExtras()) }.getOrDefault(false)
        if (ok) { configure(); return false }
        val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(i, REQ_BIND) }.onFailure { cancel() }
        return false
    }

    /** Angefragtes Widget: Anfrage, Anbieter, ID beim Host (bis es liegt oder abgebrochen ist). */
    private var widget: Triple<LauncherApps.PinItemRequest, AppWidgetProviderInfo, Int>? = null

    private fun configure() {
        val (_, info, id) = widget ?: return finish()
        val optional = Build.VERSION.SDK_INT >= 31 && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure == null || optional) return place()
        runCatching { Widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null) }.onFailure { place() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        widget?.let { outState.putInt(KEY_ID, it.third); outState.putString(KEY_PROVIDER, it.second.provider.flattenToString()) }
    }

    private fun place() {
        val (req, info, id) = widget ?: return finish()
        widget = null
        // Länger als einen Tag offen: der Schutz ist abgelaufen, die ID womöglich schon aufgeräumt
        if (id !in Widgets.pinIds()) return finish()
        Widgets.clearPin(id)
        val s = Store.settings.value
        // Während der Einrichtung gesperrt
        if (s.lockLayout) { runCatching { Widgets.host.deleteAppWidgetId(id) }; lockedNotice(this); return finish() }
        // Zellmaße sind hier nicht gemessen: aus Bildschirm und Raster schätzen
        val (w, h) = Widgets.estimateSpan(this, info, s.grid)
        if (Layout.freeSpot(Store.items.value, w, h, s.grid) == null) {
            runCatching { Widgets.host.deleteAppWidgetId(id) }
            Apps.toast(this, t("Kein Platz", "No room"))
            return finish()
        }
        if (!runCatching { req.isValid }.getOrDefault(false) || !runCatching { req.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) }.getOrDefault(false)) {
            runCatching { Widgets.host.deleteAppWidgetId(id) }
            return finish()
        }
        Store.edit { list ->
            val (pg, x, y) = Layout.freeSpot(list, w, h, s.grid) ?: return@edit list
            list + Item(Layout.nextId(list), Kind.WIDGET, DESKTOP, pg, x, y, w, h, pkg = info.provider.packageName,
                cls = info.provider.className, user = Apps.serial(info.profile), widget = id)
        }
        finish()
    }

    private fun cancel() {
        release()
        finish()
    }

    /** Eigene ID freigeben und ihren Schutz aufheben (andere Anfragen behalten ihren). */
    private fun release() {
        val id = widget?.third ?: return
        widget = null
        runCatching { Widgets.host.deleteAppWidgetId(id) }
        Widgets.clearPin(id)
    }

    override fun onDestroy() {
        // Aus den letzten Apps entfernt, während Verbinden oder Einrichten offen war: die ID nicht liegen lassen
        if (isFinishing) release()
        super.onDestroy()
    }

    @Deprecated("Widget-Abläufe laufen über IntentSender, dafür gibt es keinen Ersatz ohne Umweg")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configure() else cancel()
            REQ_CONFIG -> if (resultCode == RESULT_OK) place() else cancel()
        }
    }

    companion object {
        private const val REQ_BIND = 21
        private const val REQ_CONFIG = 22
        private const val KEY_ID = "pinWidget"
        private const val KEY_PROVIDER = "pinProvider"
    }
}
