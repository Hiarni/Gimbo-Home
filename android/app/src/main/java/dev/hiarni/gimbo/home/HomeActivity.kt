package dev.hiarni.gimbo.home

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

class HomeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Icons.init(this)
        Apps.init(this)
        Usage.load()
        Recent.load()
        Widgets.init(this)
        kotlin.concurrent.thread(name = "gimbo-cleanup") { Updater.cleanup(this); LauncherImport.cleanup(this) }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Im Hintergrund Speicher abgeben; die Symbole sind schnell neu gerendert
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) { Icons.trim(); Widgets.trim(); Usage.flush() }
    }
}

const val EXTRA_DRAWER_ORDER = "drawerOrder"

class HomeActivity : ComponentActivity() {
    private val state = HomeState()
    /** Für Animationen von außerhalb der Oberfläche (Zurück, Home-Taste, Widget ablegen): sie brauchen die Bild-Uhr von
     *  Compose, die lifecycleScope allein nicht hat (sonst Absturz „MonotonicFrameClock is not available“). */
    private val uiScope by lazy { kotlinx.coroutines.CoroutineScope(lifecycleScope.coroutineContext + androidx.compose.ui.platform.AndroidUiDispatcher.Main) }
    /** Widget, das gerade verbunden oder eingerichtet wird; [replace] = Platzhalter, der es bekommt. */
    private class Pending(val id: Int, val info: AppWidgetProviderInfo, val page: Int, val replace: Long = -1, val stackOn: Long = -1) {
        private val loads = Store.loads.intValue
        /** Inzwischen eine Sicherung geladen: [replace] und [stackOn] können andere Elemente meinen. */
        val stale get() = Store.loads.intValue != loads
    }
    private var pending: Pending? = null

    private fun wallpaperIsLight(): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        val c = runCatching { android.app.WallpaperManager.getInstance(this).getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM) }.getOrNull() ?: return false
        return c.colorHints and android.app.WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        lastConfig = Configuration(resources.configuration)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // Sicherung geladen: Nummern können andere Elemente meinen, also alles Offene zu (Menü, Größe-Rahmen, Bearbeiten …), Ziehen beenden. Sofort, auch im
        // Hintergrund: erst bei der Rückkehr träfe es, was der Nutzer dann gerade öffnet („Reihenfolge ändern“ aus den Einstellungen)
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { Store.loads.intValue }.drop(1).collect { state.drag = null; state.closeOverlays() } }
        state.addWidget = { info, page ->
            val on = state.stackOn ?: -1L
            state.stackOn = null
            bind(Pending(Widgets.host.allocateAppWidgetId(), info, page, stackOn = on))
        }
        state.setupWidget = ::setup
        state.reconfigure = ::reconfigure
        // Ein Startbildschirm schließt sich nie mit Zurück
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { state.back(uiScope) }
        })
        Widgets.cleanup()
        if (savedInstanceState == null) openOrder(intent)
        setContent {
            val s = Store.settings.value
            val dark = isDark()
            androidx.compose.runtime.SideEffect { Icons.setDark(dark) }
            val drawerUp by remember { derivedStateOf { state.drawer > 0.5f } } // nicht bei jedem Bild der Schublade neu aufbauen
            // Helles Hintergrundbild (Android 12+ meldet, ob dunkle Schrift darauf besser lesbar ist): dunkle Symbole in der Statusleiste
            var wallLight by remember { mutableStateOf(wallpaperIsLight()) }
            androidx.compose.runtime.DisposableEffect(Unit) {
                if (Build.VERSION.SDK_INT < 31) return@DisposableEffect onDispose { }
                val wm = android.app.WallpaperManager.getInstance(this@HomeActivity)
                val l = android.app.WallpaperManager.OnColorsChangedListener { _, which ->
                    if (which and android.app.WallpaperManager.FLAG_SYSTEM != 0) wallLight = wallpaperIsLight()
                }
                runCatching { wm.addOnColorsChangedListener(l, android.os.Handler(mainLooper)) }
                onDispose { runCatching { wm.removeOnColorsChangedListener(l) } }
            }
            val drawerLight = when (s.drawerBg) { "light" -> true; "theme" -> !dark; else -> false }
            val lightBars = when {
                drawerUp -> drawerLight
                state.widgets -> !dark
                s.barIcons == "auto" -> wallLight && s.dim < 25 && !s.scrimTop
                else -> s.barIcons == "dark"
            }
            // Unschärfe hinter der offenen Schublade (ab Android 12, wenn das Gerät sie anbietet): verwischt das Hintergrundbild
            val drawerOpen by remember { derivedStateOf { state.drawer > 0.02f } }
            LaunchedEffect(drawerOpen, s.drawerBlur) {
                if (Build.VERSION.SDK_INT < 31) return@LaunchedEffect
                val on = drawerOpen && s.drawerBlur && windowManager.isCrossWindowBlurEnabled
                val lp = window.attributes
                val want = if (on) 80 else 0
                if (lp.blurBehindRadius != want) {
                    if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND) else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = lp.apply { blurBehindRadius = want }
                }
            }
            // Abgedunkelt ist die Leiste nur über dem Hintergrundbild: Übersicht und Widget-Auswahl decken die Fläche zu und brauchen auf Hell dunkle Tasten
            val shaded = s.navShade && !drawerUp && !state.widgets
            LaunchedEffect(lightBars, s.statusBar, shaded) {
                val c = WindowCompat.getInsetsController(window, window.decorView)
                c.isAppearanceLightStatusBars = lightBars
                c.isAppearanceLightNavigationBars = lightBars && !shaded
                if (s.statusBar) c.show(WindowInsetsCompat.Type.statusBars())
                else {
                    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    c.hide(WindowInsetsCompat.Type.statusBars())
                }
            }
            LaunchedEffect(s.rotate) { orientation(s.rotate) }
            // In den Einstellungen gesperrt, während hier noch ein Rahmen oder eine Auswahl offen war
            LaunchedEffect(s.lockLayout) { if (s.lockLayout) state.closeEdits() }
            // Eigenes Bild gewählt, aber Android hat Gimbo Home währenddessen beendet: sagen, statt es still zu verlieren
            LaunchedEffect(Unit) {
                if (ImagePick.lost(this@HomeActivity)) {
                    androidx.compose.runtime.withFrameNanos { }
                    Notice.show(this@HomeActivity, t("Bildauswahl ging verloren (zu wenig Speicher): bitte noch einmal wählen", "Image selection was lost (low memory): please pick it again"))
                }
            }
            // Verknüpfungen aus Gesten, Knöpfen und vom Startbildschirm angeheftet halten (nur bei Änderung, im Hintergrund)
            LaunchedEffect(Unit) {
                // Auch bei jeder Rückkehr: vielleicht gerade als Standard gewählt oder Arbeitsprofil wieder an; gemeldet wird nur, was fehlt
                androidx.compose.runtime.snapshotFlow { pinTargets(Store.settings.value, Store.items.value) to pinCheck.intValue }
                    // Erst nach dem Schreiben abheften: eine dabei entstehende Tagessicherung hält die Verknüpfung dann noch fest
                    .distinctUntilChanged().collect { (t, _) -> Store.written(); withContext(Dispatchers.IO) { Apps.syncAllPins(t) } }
            }
            // Raster, Ziehen und Griffe rechnen vom linken Rand: bei Sprachen mit Rechts-nach-links-Schrift nicht spiegeln
            HomeTheme(dark) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    // Neue Systemsprache: alles neu aufbauen, sonst blieben übersprungene Texte (Aktionsnamen, „Ordner“, Suchhinweis) in der alten
                    androidx.compose.runtime.key(androidx.compose.ui.platform.LocalConfiguration.current.locales) { HomeScreen(state) }
                }
            }
        }
    }

    private fun orientation(rotate: Boolean) {
        // Handys: hochkant, solange nicht anders gewünscht; Tablets drehen immer mit
        requestedOrientation = if (rotate || resources.configuration.smallestScreenWidthDp >= 600) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    /** Aus den eigenen Einstellungen: Übersicht im Modus „Reihenfolge ändern“ öffnen. */
    private fun openOrder(intent: Intent?): Boolean {
        // Der Startbildschirm ist für alle Apps erreichbar: unlesbare Extras (fremde Klassen) nicht abstürzen lassen
        if (runCatching { intent?.getBooleanExtra(EXTRA_DRAWER_ORDER, false) }.getOrNull() != true) return false
        runCatching { intent?.removeExtra(EXTRA_DRAWER_ORDER) }
        if (Store.settings.value.lockLayout) { lockedNotice(this); return true }
        state.openDrawer(uiScope); state.focusHandled = state.focusSearch; state.drawerEdit = true
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openOrder(intent)) return
        if (intent.action != Intent.ACTION_MAIN || !intent.hasCategory(Intent.CATEGORY_HOME)) return
        // Schon vorne und die Home-Taste gedrückt (nicht aus einer App zurück): eigene Aktion
        val alreadyHome = hasWindowFocus() && intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT == 0
        if (alreadyHome) state.homePresses++
        else {
            state.closeOverlays()
            // Auch die Fenster, die nicht am Startbildschirm hängen
            Chooser.ask.value = null
            Actions.needAccessibility.value = false
            state.shutDrawer()
            state.query = ""
            state.searchScope = ""
        }
    }

    override fun onStart() {
        super.onStart()
        // Widgets nur aktualisieren lassen, solange man sie sieht (spart Akku)
        runCatching { Widgets.host.startListening() }
        Widgets.touch = touch
        // Kalendersymbole wechseln um Mitternacht auch dann, wenn der Startbildschirm durchgehend offen ist (Ladeständer)
        val f = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_DATE_CHANGED)
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
        }
        androidx.core.content.ContextCompat.registerReceiver(this, dayChange, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private val pinCheck = androidx.compose.runtime.mutableIntStateOf(0)
    private var pinsAt = 0L

    private val dayChange = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) { Icons.checkDay(); dayTick.intValue++ }
    }

    override fun onPause() {
        super.onPause()
        Updater.paused()
    }

    override fun onResume() {
        super.onResume()
        Updater.resumed(this)
        state.resumed++
        dayTick.intValue++
        // Angeheftete Verknüpfungen abgleichen: solange Android sie noch nicht annahm (eben Standard geworden) bei jeder Rückkehr,
        // sonst höchstens alle 2 Minuten (Arbeitsprofil wieder an); Änderungen am Startbildschirm gleicht der Abgleich ohnehin sofort ab
        val now = android.os.SystemClock.elapsedRealtime()
        if (!Apps.pinsAccepted || now - pinsAt > 120_000) { pinsAt = now; pinCheck.intValue++ }
        Badges.ensure(this)
        Icons.checkDay()
        Apps.checkSpace()
        checkNews()
        // Ein Thread für beides statt zweier neuer bei jeder Rückkehr
        val updates = Store.settings.value.updates
        thread(name = "gimbo-resume") {
            SearchScope.refresh(this)
            if (updates) {
                Updater.checkIfDue(this)
                (Updater.state as? UpdateState.Available)?.let { notifyUpdate(it.info) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        runCatching { Widgets.host.stopListening() }
        runCatching { unregisterReceiver(dayChange) }
        state.drag = null
        // Ein unsichtbares Menü (Verknüpfung wurde herausgezogen) nicht zurücklassen
        if (state.menuDragging) { state.menu = null; state.menuDragging = false }
        Store.flush()
        Apps.noteWidgets()
    }

    override fun onDestroy() {
        Widgets.release(this)
        if (Widgets.touch === touch) Widgets.touch = null
        super.onDestroy()
    }

    private var lastConfig: Configuration? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        orientation(Store.settings.value.rotate)
        // Widgets haben eigene Ressourcen je Hell/Dunkel, Sprache, Dichte, Lage, Schrift und Bildschirmgröße (Aufklappen): die bleiben sonst beim alten Stand
        val diff = lastConfig?.diff(newConfig) ?: 0
        val mask = android.content.pm.ActivityInfo.CONFIG_UI_MODE or android.content.pm.ActivityInfo.CONFIG_LOCALE or
            android.content.pm.ActivityInfo.CONFIG_DENSITY or android.content.pm.ActivityInfo.CONFIG_ORIENTATION or
            android.content.pm.ActivityInfo.CONFIG_FONT_SCALE or android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
            android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            (if (Build.VERSION.SDK_INT >= 31) android.content.pm.ActivityInfo.CONFIG_FONT_WEIGHT_ADJUSTMENT else 0)
        if (diff and mask != 0) Widgets.reinflate()
        // Gedreht oder aufgeklappt: Menü und Ordnerlage hängen an alten Koordinaten (Aktion käme in eine andere Zelle)
        val geometry = android.content.pm.ActivityInfo.CONFIG_ORIENTATION or android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or
            android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        if (diff and geometry != 0) { if (!state.menuDragging) state.menu = null; state.folderAt = null }
        // Namen und Sortierung der Apps hängen an der Sprache
        if (diff and android.content.pm.ActivityInfo.CONFIG_LOCALE != 0) Apps.reload()
        lastConfig = Configuration(newConfig)
    }

    /** Widgets melden langes Drücken und Ziehen über die eigene HostView, nicht über Compose. */
    private val touch = object : WidgetTouch {
        override fun longPress(id: Long, x: Float, y: Float) {
            val item = Store.items.value.let { all -> all.firstOrNull { it.id == id }?.let { Layout.stackBase(all, it) } } ?: return
            if (state.busy) return
            state.menu = Menu(androidx.compose.ui.geometry.Rect(x - 1, y - 1, x + 1, y + 1), item = item)
        }
        override fun dragStart(id: Long, x: Float, y: Float) {
            val item = Store.items.value.let { all -> all.firstOrNull { it.id == id }?.let { Layout.stackBase(all, it) } } ?: return
            if (!item.onDesktop) return
            val g = state.geo
            val left = g.grid.left + item.x * g.cellW
            val top = g.grid.top + item.y * g.cellH
            state.menu = null
            state.pointer.value = androidx.compose.ui.geometry.Offset(x, y)
            state.drag = Drag(item, androidx.compose.ui.geometry.Offset(x - left, y - top),
                androidx.compose.ui.unit.IntSize((item.w * g.cellW).toInt(), (item.h * g.cellH).toInt()), false)
        }
        override fun drag(x: Float, y: Float) { state.pointer.value = androidx.compose.ui.geometry.Offset(x, y) }
        override fun dragEnd() = drop(state, uiScope, this@HomeActivity, false)
        override fun dragCancel() = drop(state, uiScope, this@HomeActivity, true)
    }

    private fun bind(p: Pending) {
        // Ein noch offenes Vorhaben gibt seine ID frei, bevor ein neues beginnt
        pending?.let { old -> if (old.id != p.id) runCatching { Widgets.host.deleteAppWidgetId(old.id) } }
        pending = p
        Widgets.savePending(p.id, p.info, p.page, p.replace, p.stackOn)
        val ok = runCatching { Widgets.awm.bindAppWidgetIdIfAllowed(p.id, p.info.profile, p.info.provider, null) }.getOrDefault(false)
        if (ok) return configure()
        val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, p.id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, p.info.profile)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(i, REQ_BIND) }.onFailure { cancel() }
    }

    private fun configure() {
        val p = pending ?: return
        val optional = Build.VERSION.SDK_INT >= 31 && p.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (p.info.configure == null || optional) return place()
        runCatching { Widgets.host.startAppWidgetConfigureActivityForResult(this, p.id, 0, REQ_CONFIG, null) }.onFailure { place() }
    }

    private fun place() {
        val p = pending ?: return
        pending = null
        Widgets.clearPending()
        // Während der Einrichtung gesperrt: nichts Neues mehr ablegen (ein Platzhalter darf sich weiter neu verbinden)
        if ((p.replace < 0 || p.stale) && Store.settings.value.lockLayout) { runCatching { Widgets.host.deleteAppWidgetId(p.id) }; return lockedNotice(this) }
        // Inzwischen eine Sicherung geladen: wie ein neues Widget ablegen
        if (p.replace >= 0 && !p.stale) {
            val old = Store.items.value.firstOrNull {
                it.id == p.replace && it.kind == Kind.WIDGET && it.pkg == p.info.provider.packageName && it.user == Apps.serial(p.info.profile)
            }
            // Eintrag inzwischen weg (App deinstalliert): die neue ID freigeben; hat er sich selbst verbunden: die alte
            if (old == null) { runCatching { Widgets.host.deleteAppWidgetId(p.id) }; return }
            Store.edit { list -> list.map { if (it.id == p.replace) it.copy(widget = p.id) else it } }
            if (old.widget >= 0 && old.widget != p.id) Widgets.delete(old.widget)
            return
        }
        // Auf einen Stapel legen: gleicher Platz und gleiche Größe wie die Basis
        if (p.stackOn >= 0 && !p.stale) {
            var added = -1
            Store.edit { list ->
                val base = list.firstOrNull { it.id == p.stackOn && it.kind == Kind.WIDGET && it.onDesktop && !it.isSearchBar }
                val stack = base?.let { Layout.stack(list, it.id) }
                if (base == null || stack!!.size >= Layout.MAX_STACK) list
                else {
                    added = stack.size
                    list + Item(Layout.nextId(list), Kind.WIDGET, base.id, base.page, stack.size - 1, 0, base.w, base.h, pkg = p.info.provider.packageName,
                        cls = p.info.provider.className, user = Apps.serial(p.info.profile), widget = p.id)
                }
            }
            if (added >= 0) { state.stackIndex[p.stackOn] = added; return }
            if (Store.items.value.none { it.id == p.stackOn }) Unit // Basis inzwischen weg: wie ein neues Widget ablegen
            else { runCatching { Widgets.host.deleteAppWidgetId(p.id) }; return Apps.toast(this, t("Der Stapel ist voll", "The stack is full")) }
        }
        val s = Store.settings.value
        val d = resources.displayMetrics.density
        // Gleich nach einem Prozess-Neustart ist das Raster noch nicht gemessen: dann aus dem Bildschirm schätzen
        val (w, h) = if (state.geo.cellW <= 1f) Widgets.estimateSpan(this, p.info, s.grid) else Widgets.span(p.info, state.geo.cellW / d, state.geo.cellH / d, d, s.grid)
        // Seite des alten Layouts gibt es nach dem Laden vielleicht nicht mehr: dann von vorn suchen
        val from = if (p.stale) 0 else p.page
        var page = from
        if (Layout.freeSpot(Store.items.value, w, h, s.grid, from) == null) {
            runCatching { Widgets.host.deleteAppWidgetId(p.id) }
            return Apps.toast(this, t("Kein Platz", "No room"))
        }
        Store.edit { list ->
            val (pg, x, y) = Layout.freeSpot(list, w, h, s.grid, from) ?: return@edit list
            page = pg
            list + Item(Layout.nextId(list), Kind.WIDGET, DESKTOP, pg, x, y, w, h, pkg = p.info.provider.packageName,
                cls = p.info.provider.className, user = Apps.serial(p.info.profile), widget = p.id)
        }
        state.goTo(uiScope, page)
    }

    private fun cancel() {
        pending?.let { runCatching { Widgets.host.deleteAppWidgetId(it.id) } }
        pending = null
        Widgets.clearPending()
    }

    /** Platzhalter (z. B. nach Wiederherstellen) antippen: dasselbe Widget neu verbinden. */
    private fun setup(item: Item) {
        // Läuft für diesen Platzhalter schon ein Ablauf (Doppeltippen), keinen zweiten starten: der gäbe die ID des ersten frei
        if (pending?.replace == item.id || settingUp == item.id) return
        settingUp = item.id
        // Die Anbieterliste ist ein Systemaufruf: nicht auf dem Hauptthread
        uiScope.launch {
            val info = withContext(Dispatchers.IO) { Widgets.provider(item.pkg, item.cls, item.user) }
            settingUp = -1L
            if (info == null) return@launch Apps.toast(this@HomeActivity, t("Die App zu diesem Widget fehlt", "The app for this widget is missing"))
            bind(Pending(Widgets.host.allocateAppWidgetId(), info, item.page, replace = item.id))
        }
    }

    /** Platzhalter, dessen Anbieter gerade gesucht wird (-1 = keiner). */
    private var settingUp = -1L

    private fun reconfigure(item: Item) {
        if (Build.VERSION.SDK_INT < 28) return
        runCatching { Widgets.host.startAppWidgetConfigureActivityForResult(this, item.widget, 0, REQ_RECONFIGURE, null) }
    }

    @Deprecated("Widget-Abläufe laufen über IntentSender, dafür gibt es keinen Ersatz ohne Umweg")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_UNINSTALL) return Apps.uninstallDone(this, resultCode, data)
        // Wurde der Startbildschirm in der Zwischenzeit neu gestartet, das gesicherte Vorhaben übernehmen (Anbieterliste im Hintergrund)
        if (pending == null && (requestCode == REQ_BIND || requestCode == REQ_CONFIG)) {
            uiScope.launch {
                val loaded = withContext(Dispatchers.IO) { Widgets.loadPending() }
                // Inzwischen ein neues Vorhaben begonnen: dieses Ergebnis gehört nicht dazu
                if (pending != null) return@launch
                pending = loaded?.let { (id, rest) -> Pending(id, rest.first, rest.second, rest.third, Widgets.pendingStack()) }
                if (pending == null) { Widgets.pendingId().takeIf { it >= 0 }?.let { runCatching { Widgets.host.deleteAppWidgetId(it) } }; Widgets.clearPending() }
                result(requestCode, resultCode)
            }
            return
        }
        result(requestCode, resultCode)
    }

    private fun result(requestCode: Int, resultCode: Int) {
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configure() else cancel()
            REQ_CONFIG -> if (resultCode == RESULT_OK) place() else cancel()
        }
    }

    private fun notifyUpdate(info: UpdateInfo) {
        val prefs = getSharedPreferences("home", MODE_PRIVATE)
        if (prefs.getString("notified", null) == info.version) return
        val nm = NotificationManagerCompat.from(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(UPDATE_CHANNEL, t("Updates", "Updates"), NotificationManager.IMPORTANCE_LOW))
        // Eigene Actions: ein Intent wie beim normalen Öffnen holte nur die laufenden Einstellungen nach vorn, ohne Seite und ohne Installieren
        // Und die alte Aufgabe ersetzen: begann sie selbst mit derselben Action, käme sie sonst ebenso nur nach vorn
        val about = Intent(this, SettingsActivity::class.java).setAction("$packageName.ABOUT").putExtra("page", "about")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, about, flags)
        val install = PendingIntent.getActivity(this, 1, Intent(about).setAction("$packageName.INSTALL").putExtra("install", installToken(this)), flags)
        val title = t("Gimbo Home ${info.version} ist da", "Gimbo Home ${info.version} is available")
        val lines = info.notes.take(6).joinToString("\n") { "✓  $it" }
        val n = NotificationCompat.Builder(this, UPDATE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_home)
            .setColor(0xFF4A68C9.toInt())
            .setContentTitle(title)
            .setContentText(info.notes.firstOrNull() ?: t("Tippen zum Ansehen und Installieren", "Tap to view and install"))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.ifEmpty { t("Tippen zum Ansehen und Installieren", "Tap to view and install") }))
            .addAction(0, t("Installieren", "Install"), install)
            .addAction(0, t("Was ist neu", "What's new"), open)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).build()
        runCatching { nm.notify(UPDATE_ID, n) }.onSuccess { prefs.edit().putString("notified", info.version).apply() }
    }

    /** Nach einem Update einmal „Was ist neu“ zeigen; bei der ersten Installation nicht. */
    private fun checkNews() {
        val prefs = getSharedPreferences("home", MODE_PRIVATE)
        val seen = prefs.getString("seenVersion", null)
        if (seen == BuildConfig.VERSION_NAME) return
        prefs.edit().putString("seenVersion", BuildConfig.VERSION_NAME).apply()
        runCatching { NotificationManagerCompat.from(this).cancel(UPDATE_ID) }
        // Ältere Versionen merkten sich nichts: dann zählt, ob die App schon vorher installiert war
        val updated = seen != null || runCatching { packageManager.getPackageInfo(packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } }.getOrDefault(false)
        if (updated) News.version.value = BuildConfig.VERSION_NAME
    }

    companion object {
        const val UPDATE_CHANNEL = "updates"
        const val UPDATE_ID = 1

        /** Zufallswert nur für unsere Benachrichtigung: die Einstellungen sind von außen aufrufbar, und Updates laufen ohne Rückfrage. */
        fun installToken(ctx: android.content.Context): String {
            val p = ctx.getSharedPreferences("home", android.content.Context.MODE_PRIVATE)
            p.getString("installToken", null)?.let { return it }
            val b = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE).also { p.edit().putString("installToken", it).apply() }
        }

        private const val REQ_BIND = 11
        private const val REQ_CONFIG = 12
        private const val REQ_RECONFIGURE = 13
    }
}
