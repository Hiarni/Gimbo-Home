package dev.hiarni.gimbo.home

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Build
import android.content.pm.LauncherApps
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton

/**
 * Apps bitten darum, eine Verknüpfung oder ein Widget auf den Startbildschirm zu legen (z. B. „Zum Startbildschirm“
 * im Browser). Android schickt die Anfrage nur an den Standard-Startbildschirm; hier wird nachgefragt und abgelegt.
 */
class PinActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = runCatching { Apps.la.getPinItemRequest(intent) }.getOrNull()
        if (req == null || !req.isValid) {
            // Anfrage inzwischen ungültig: eine schon belegte Widget-ID wieder freigeben
            savedInstanceState?.getInt(KEY_ID, -1)?.takeIf { it >= 0 }?.let { runCatching { Widgets.host.deleteAppWidgetId(it) }; Widgets.clearPin() }
            return finish()
        }
        val name = when (req.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> req.shortcutInfo?.let { (it.shortLabel ?: it.longLabel)?.toString() }
            else -> req.getAppWidgetProviderInfo(this)?.loadLabel(packageManager)
        }.orEmpty()
        // Neu erzeugt (Drehen, Hell/Dunkel, Prozess beendet), während Verbinden oder Einrichten offen war: dort weitermachen
        val resumed = savedInstanceState?.getInt(KEY_ID, -1) ?: -1
        if (resumed >= 0) {
            val info = req.getAppWidgetProviderInfo(this)
            if (info == null) { runCatching { Widgets.host.deleteAppWidgetId(resumed) }; Widgets.clearPin(); return finish() }
            widget = Triple(req, info, resumed)
        }
        setContent {
            var asking by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(resumed < 0) }
            if (asking) HomeTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(t("Zum Startbildschirm hinzufügen?", "Add to home screen?")) },
                    text = { Text(name) },
                    confirmButton = { TextButton({ asking = false; if (accept(req)) finish() }) { Text(t("Hinzufügen", "Add")) } },
                    dismissButton = { TextButton({ finish() }) { Text(t("Abbrechen", "Cancel")) } },
                )
            }
        }
    }

    /** true = fertig (Verknüpfung liegt oder Fehler); false = Widget-Ablauf läuft weiter und beendet die Activity selbst. */
    private fun accept(req: LauncherApps.PinItemRequest): Boolean {
        if (!req.isValid) return true
        val s = Store.settings.value
        if (req.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            val info = req.shortcutInfo ?: return true
            if (!runCatching { req.accept() }.getOrDefault(false)) return true
            Store.edit { list ->
                val (pg, x, y) = Layout.firstFree(list, s.unit, s.unit, s.grid)
                list + Item(Layout.nextId(list), Kind.SHORTCUT, DESKTOP, pg, x, y, s.unit, s.unit, pkg = info.`package`, user = Apps.serial(info.userHandle),
                    shortcut = info.id, label = (info.shortLabel ?: info.longLabel)?.toString())
            }
            return true
        }
        val info = req.getAppWidgetProviderInfo(this) ?: return true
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
        widget?.let { outState.putInt(KEY_ID, it.third) }
    }

    private fun place() {
        val (req, info, id) = widget ?: return finish()
        widget = null
        Widgets.clearPin()
        if (!req.isValid || !runCatching { req.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) }.getOrDefault(false)) {
            runCatching { Widgets.host.deleteAppWidgetId(id) }
            return finish()
        }
        val s = Store.settings.value
        // Zellmaße sind hier nicht gemessen: aus Bildschirm und Raster schätzen
        val (w, h) = Widgets.estimateSpan(this, info, s.grid)
        Store.edit { list ->
            val (pg, x, y) = Layout.firstFree(list, w, h, s.grid)
            list + Item(Layout.nextId(list), Kind.WIDGET, DESKTOP, pg, x, y, w, h, pkg = info.provider.packageName,
                cls = info.provider.className, user = Apps.serial(info.profile), widget = id)
        }
        finish()
    }

    private fun cancel() {
        widget?.let { runCatching { Widgets.host.deleteAppWidgetId(it.third) } }
        widget = null
        Widgets.clearPin()
        finish()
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
    }
}
