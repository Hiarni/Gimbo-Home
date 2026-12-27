package dev.hiarni.gimbo.home

import androidx.core.view.isVisible
import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.ceil
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.math.hypot

/** Was ein Widget beim langen Drücken und Ziehen meldet (Koordinaten im Fenster, wie die Compose-Wurzel). */
interface WidgetTouch {
    fun longPress(id: Long, x: Float, y: Float)
    fun dragStart(id: Long, x: Float, y: Float)
    fun drag(x: Float, y: Float)
    fun dragEnd()
    fun dragCancel()
}

object Widgets {
    private const val HOST_ID = 1024
    /** Ein Hintergrund-Thread für das Aufbauen der Widget-Ansichten. */
    private val inflater by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "gimbo-widget-inflate").apply { isDaemon = true } } }

    lateinit var host: Host
        private set
    lateinit var awm: AppWidgetManager
        private set
    var touch: WidgetTouch? = null

    fun init(ctx: Context) {
        awm = AppWidgetManager.getInstance(ctx)
        host = Host(ctx.applicationContext)
    }

    class Host(ctx: Context) : AppWidgetHost(ctx, HOST_ID) {
        // Ab Android 10 baut das System die Ansicht im Hintergrund auf (fremde Ressourcen laden, aufblasen); nur das Anwenden bleibt im Hauptthread.
        // Sonst kostete das bei zehn Widgets am Start und bei jeder Rückkehr nach Hause spürbar Zeit
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            HostView(context).also { if (android.os.Build.VERSION.SDK_INT >= 29) it.setExecutor(inflater) }
        /** Alle Ansichten beim System abmelden (geschützt in AppWidgetHost). */
        fun forgetViews() = clearViews()
    }

    /** Zeit des letzten Aufsetzens auf einer scrollbaren Liste in einem Widget: dann scrollt die Liste statt der Wischgeste. */
    @Volatile var scrollDownAt = -1L

    /** Letzte Berührung eines Widgets (Uhrzeit seit Start): ein Stapel schaltet nicht weiter, solange man ihn bedient. */
    @Volatile var touchedAt = -1L

    /** Steigt, wenn alle Widgets neu aufgebaut werden müssen (Hell/Dunkel, Sprache, Dichte, Drehen). */
    val generation = androidx.compose.runtime.mutableIntStateOf(0)

    /** Je Paket: steigt, wenn sich ein Anbieter geändert hat; die Info eines Widgets wird dann neu gelesen. Nur im Hauptthread. */
    private val pkgVersions = HashMap<String, Int>()
    private val pkgChanged = androidx.compose.runtime.mutableIntStateOf(0)
    fun version(pkg: String): Int { pkgChanged.intValue; return pkgVersions[pkg] ?: 0 }
    private val rebindScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    /**
     * Paket hinzugefügt, geändert (Komponente an/aus, App eingefroren und aufgetaut) oder wieder verfügbar (SD-Karte):
     * Android löscht dabei die Widget-IDs eines Anbieters, den es kurz nicht fand. Dann neu verbinden, sonst bliebe „Widget einrichten“.
     */
    fun packagesChanged(pkgs: Collection<String>) {
        if (Store.items.value.none { it.kind == Kind.WIDGET && !it.isSearchBar && it.pkg in pkgs }) return
        pkgs.forEach { pkgVersions.merge(it, 1, Int::plus) }
        pkgChanged.intValue++
        rebindScope.launch { runCatching { rebind() } }
    }

    /** Im Hintergrund bei Speicherdruck: die Bilder (bis 2 MB je Widget) entstehen beim nächsten Gebrauch neu. */
    fun trim() {
        shots.clear()
        shotAt.clear()
    }

    /** Nach einer solchen Änderung: Ansichten verwerfen, damit Android sie mit den passenden Ressourcen neu aufbaut. */
    fun reinflate() {
        views.clear()
        shots.clear()
        dirty.clear()
        shotAt.clear()
        generation.intValue++
    }

    /** Fängt langes Drücken ab, ohne das Widget sonst zu stören (Listen darin scrollen weiter, Knöpfe gehen weiter). */
    class HostView(ctx: Context) : AppWidgetHostView(ctx) {
        var itemId = -1L
        /** Zuletzt gemeldete Größe in dp, damit dieselbe Größe nicht erneut gemeldet wird. */
        var lastSize: Pair<Int, Int>? = null
        // Android setzt hier seinen Standardrand, auch später noch einmal, wenn die Widget-App aktualisiert wurde: immer ohne
        override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
            super.setAppWidget(appWidgetId, info)
            setPadding(0, 0, 0, 0)
        }

        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var pressed = false
        private var dragging = false
        private val loc = IntArray(2)
        private var downAt = 0L
        private val longPress = Runnable {
            // Lag inzwischen ein zweiter Finger (auch neben dem Widget): kein Menü, wie bei Symbolen
            if (Touch.multiAt >= downAt) return@Runnable
            pressed = true
            parent?.requestDisallowInterceptTouchEvent(true)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            touch?.longPress(itemId, downX - rootX(), downY - rootY())
        }

        /** Liegt unter (x, y) eine Liste oder ein Stapel, der senkrecht scrollen kann? */
        private fun scrollsAt(v: android.view.View, x: Float, y: Float): Boolean {
            if (v !== this && v.isVisible && (v is android.widget.StackView || v.canScrollVertically(1) || v.canScrollVertically(-1))) return true
            if (v is android.view.ViewGroup) for (i in v.childCount - 1 downTo 0) {
                val c = v.getChildAt(i)
                val cx = x + v.scrollX - c.left
                val cy = y + v.scrollY - c.top
                if (cx >= 0 && cy >= 0 && cx < c.width && cy < c.height && scrollsAt(c, cx, cy)) return true
            }
            return false
        }

        private fun rootX(): Float { rootView.getLocationOnScreen(loc); return loc[0].toFloat() }
        private fun rootY(): Float { rootView.getLocationOnScreen(loc); return loc[1].toFloat() }

        // Jede Berührung, auch wenn eine scrollende Liste das Abfangen sperrt (dann kommt onInterceptTouchEvent nicht mehr)
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            touchedAt = ev.eventTime
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; downAt = ev.downTime; pressed = false; dragging = false
                    scrollDownAt = if (scrollsAt(this, ev.x, ev.y)) ev.eventTime else -1L
                    removeCallbacks(longPress)
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (!pressed && hypot(ev.rawX - downX, ev.rawY - downY) > slop) removeCallbacks(longPress)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
            }
            return pressed
        }

        @SuppressLint("ClickableViewAccessibility") // Klicks bleiben beim Widget, hier nur Ziehen nach langem Drücken
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (!pressed) {
                // Keine klickbare Stelle getroffen: die Berührung trotzdem annehmen (wie Launcher3), sonst kommen Bewegen und
                // Loslassen hier nie an und das lange Drücken löst nach jedem Tippen oder Blättern aus. Blättert die Seite,
                // bekommt das Widget ACTION_CANCEL (Compose reicht Bewegungen erst nach dem Blättern weiter).
                val handled = super.onTouchEvent(ev)
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - downX, ev.rawY - downY) > slop) removeCallbacks(longPress)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
                }
                return handled || ev.actionMasked == MotionEvent.ACTION_DOWN
            }
            val x = ev.rawX - rootX()
            val y = ev.rawY - rootY()
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    // Liegt (oder lag) ein zweiter Finger auf, beginnt kein Ziehen
                    if (!dragging && hypot(ev.rawX - downX, ev.rawY - downY) > slop && !Store.settings.value.lockLayout && Touch.multiAt < ev.downTime) {
                        dragging = true
                        touch?.dragStart(itemId, x, y)
                    }
                    if (dragging) touch?.drag(x, y)
                }
                MotionEvent.ACTION_UP -> { if (dragging) touch?.dragEnd(); pressed = false; dragging = false }
                MotionEvent.ACTION_CANCEL -> { if (dragging) touch?.dragCancel(); pressed = false; dragging = false }
            }
            return true
        }

        private var capturing = false

        // Neu gezeichnet oder neuer Inhalt: das gemerkte Bild ist veraltet. Nur dann wird es neu gemacht (Seitenübersicht, Doppel beim Blättern)
        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            super.dispatchDraw(canvas)
            if (!capturing) dirty += appWidgetId
        }

        override fun updateAppWidget(remoteViews: android.widget.RemoteViews?) {
            super.updateAppWidget(remoteViews)
            dirty += appWidgetId
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(longPress)
            super.onDetachedFromWindow()
        }

        /** Verkleinertes Bild (längste Seite höchstens [max] px); null, wenn noch nicht gezeichnet oder nicht malbar. */
        fun capture(max: Int = 360): android.graphics.Bitmap? {
            if (width <= 0 || height <= 0) return null
            val k = minOf(1f, max.toFloat() / maxOf(width, height))
            // Widgets mit Hardware-Bildern lassen sich nicht in eine Software-Leinwand zeichnen: dann bleibt das alte Bild
            capturing = true
            return try {
                runCatching {
                    androidx.core.graphics.createBitmap((width * k).toInt().coerceAtLeast(1), (height * k).toInt().coerceAtLeast(1))
                        .also { b -> android.graphics.Canvas(b).apply { scale(k, k) }.let(::draw) }
                }.getOrNull()
            } finally { capturing = false }
        }
    }

    // Nur im Hauptthread benutzt (Ansichten und Compose).
    // Je Widget genau eine Ansicht: Android schickt Updates und geänderte Listen nur an die zuletzt erzeugte. Eine zweite
    // (Seite neu aufgebaut, endloses Blättern) ließ die sichtbare bis zum Neustart veralten.
    private val views = HashMap<Int, HostView>()
    private val shots = HashMap<Int, android.graphics.Bitmap>()
    /** Widgets, deren Bild seit dem letzten nicht mehr stimmt. */
    private val dirty = HashSet<Int>()
    /** Wann je Widget das Bild entstand: Uhren und Listen ändern sich auch ohne neues Zeichnen dieser Ansicht, darum zusätzlich ein Höchstalter. */
    private val shotAt = HashMap<Int, Long>()
    private fun stale(id: Int, maxAge: Long) = id in dirty || android.os.SystemClock.uptimeMillis() - (shotAt[id] ?: 0L) > maxAge

    /** Die eine Ansicht zu [id]; hängt sie noch an einer alten Stelle, zieht sie hierher um. */
    fun view(ctx: Context, id: Int, info: AppWidgetProviderInfo): AppWidgetHostView {
        views[id]?.takeIf { it.context === ctx }?.let { v -> (v.parent as? android.view.ViewGroup)?.removeView(v); return v }
        return host.createView(ctx, id, info).also { v -> if (v is HostView) views[id] = v }
    }

    /** Ansichten des beendeten Fensters freigeben, bei uns und beim System (sonst hielten sie es im Speicher). */
    fun release(ctx: Context) {
        views.values.removeAll { it.context === ctx }
        if (views.isEmpty()) runCatching { host.forgetViews() }
    }

    /** Widget endgültig entfernen: ID beim System freigeben, Ansicht und Bild vergessen. */
    fun delete(id: Int) {
        views.remove(id)
        shots.remove(id)
        dirty.remove(id)
        shotAt.remove(id)
        // Hält ein Stand vor Umzug/Laden die ID, bleibt sie verbunden (Zurücknehmen bringt das Widget samt Einrichtung zurück); frei gibt sie dann [cleanup]
        // Erst nach dem anstehenden Schreiben (im Speicher-Thread): ist das die erste Änderung des Tages, hält die Tagessicherung,
        // die dabei entsteht, das Widget noch; sonst gäbe es seine ID schon nicht mehr, wenn man zu ihr zurückgeht
        Store.flush { if (id !in Store.heldWidgets()) runCatching { host.deleteAppWidgetId(id) } }
    }

    /** Bild für die Seitenübersicht: neu nur, wenn sich das Widget seit dem letzten geändert hat, sonst das zuletzt gemachte. */
    fun shot(id: Int): android.graphics.Bitmap? {
        if (shots[id] == null || stale(id, 30_000L)) { dirty -= id; views[id]?.capture()?.let { shots[id] = it; shotAt[id] = android.os.SystemClock.uptimeMillis() } }
        return shots[id]
    }

    /** Bild für ein Doppel in voller Schärfe ([max] px); ein unverändertes, groß genuges wird wiederverwendet
     *  (viele Doppel beim Ziehen, Richtungswechsel). Ohne Ansicht null, damit der Aufrufer auf sie wartet. */
    fun recentShot(id: Int, max: Int = 720): android.graphics.Bitmap? {
        val old = shots[id]
        if (old != null && !stale(id, 2000L) && maxOf(old.width, old.height) >= minOf(max, views[id]?.let { maxOf(it.width, it.height) } ?: max)) return old
        dirty -= id
        return views[id]?.capture(max)?.also { shots[id] = it; shotAt[id] = android.os.SystemClock.uptimeMillis() }
    }

    /** Das zuletzt gemachte Bild, ohne neu zu zeichnen (im Aufbau billig). */
    fun lastShot(id: Int): android.graphics.Bitmap? = shots[id]

    /** Alle Widgets aller Profile, nach App sortiert. */
    fun providers(): List<AppWidgetProviderInfo> = runCatching { Apps.la.profiles }.getOrDefault(listOf(Apps.myUser))
        .flatMap { u -> runCatching { awm.getInstalledProvidersForProfile(u) }.getOrDefault(emptyList()) }

    /** Der Anbieter eines Eintrags, nur in dessen Profil gesucht. */
    fun provider(pkg: String, cls: String, serial: Long): AppWidgetProviderInfo? {
        val user = Apps.user(serial) ?: return null
        return runCatching { awm.getInstalledProvidersForProfile(user) }.getOrDefault(emptyList())
            .firstOrNull { it.provider.packageName == pkg && it.provider.className == cls }
    }

    // Ein Widget, das gerade verbunden oder eingerichtet wird, überlebt so auch, wenn Android den Startbildschirm
    // währenddessen beendet: ID, Anbieter, Profil, Seite und Platzhalter liegen bis zum Ergebnis in den Einstellungen
    private fun prefs() = Apps.context.getSharedPreferences("home", android.content.Context.MODE_PRIVATE)

    fun pendingId(): Int = prefs().getInt("pendingWidget", -1)

    /**
     * Widgets, die andere Apps gerade anheften (PinActivity), solange sie verbunden/eingerichtet werden; je Anfrage eine, damit zwei
     * gleichzeitige sich nicht verdrängen. Höchstens einen Tag: eine verlassene Anfrage (Prozess beendet) hält ihre ID nicht für immer.
     */
    @Synchronized fun pinIds(): Set<Int> = pins().keys
    @Synchronized fun savePin(id: Int) = writePins(pins() + (id to System.currentTimeMillis()))
    @Synchronized fun clearPin(id: Int) = writePins(pins() - id)

    private fun pins(): Map<Int, Long> {
        val now = System.currentTimeMillis()
        return prefs().getString("pinWidgets", null).orEmpty().split(',').mapNotNull { e ->
            val (i, at) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val id = i.toIntOrNull() ?: return@mapNotNull null
            // In beide Richtungen ein Tag: springt die Uhr kurz zurück, bleibt der Schutz; ein Stempel aus falscher Zukunft hält nicht ewig
            val time = at.toLongOrNull()?.takeIf { kotlin.math.abs(now - it) <= 86_400_000L } ?: return@mapNotNull null
            id to time
        }.toMap()
    }

    private fun writePins(m: Map<Int, Long>) = prefs().edit().putString("pinWidgets", m.entries.joinToString(",") { "${it.key}:${it.value}" }).remove("pinWidget").apply()

    /** Größe in Zellen, wenn das Raster noch nicht gemessen ist (eigene Activity, gleich nach Prozess-Neustart): aus dem Bildschirm geschätzt. */
    fun estimateSpan(ctx: Context, info: AppWidgetProviderInfo, grid: Grid): Pair<Int, Int> {
        val d = ctx.resources.displayMetrics
        return span(info, d.widthPixels / d.density / grid.cols, d.heightPixels / d.density * 0.8f / grid.rows, d.density, grid)
    }

    fun savePending(id: Int, info: AppWidgetProviderInfo, page: Int, replace: Long, stackOn: Long = -1) = prefs().edit()
        .putInt("pendingWidget", id).putString("pendingProvider", info.provider.flattenToString())
        .putLong("pendingUser", Apps.serial(info.profile)).putInt("pendingPage", page).putLong("pendingReplace", replace)
        .putLong("pendingStack", stackOn).apply()

    fun clearPending() = prefs().edit().remove("pendingWidget").remove("pendingProvider").remove("pendingUser").remove("pendingPage")
        .remove("pendingReplace").remove("pendingStack").apply()

    /** Sicherung geladen: Platzhalter, Stapel und Seite des Vorhabens können andere Elemente meinen (auch nach einem Neustart des Prozesses). */
    fun forgetTarget() = prefs().edit().remove("pendingReplace").remove("pendingStack").remove("pendingPage").apply()

    /** Stapel des gesicherten Vorhabens (-1 = keiner). */
    fun pendingStack(): Long = prefs().getLong("pendingStack", -1)

    /** Gesichertes Vorhaben: ID, Anbieter, Seite, Platzhalter; null, wenn keins offen ist oder der Anbieter fehlt. */
    fun loadPending(): Pair<Int, Triple<AppWidgetProviderInfo, Int, Long>>? {
        val p = prefs()
        val id = p.getInt("pendingWidget", -1).takeIf { it >= 0 } ?: return null
        val cn = p.getString("pendingProvider", null)?.let(ComponentName::unflattenFromString) ?: return null
        val user = p.getLong("pendingUser", 0)
        val info = providers().firstOrNull { it.provider == cn && Apps.serial(it.profile) == user } ?: return null
        return id to Triple(info, p.getInt("pendingPage", 0), p.getLong("pendingReplace", -1))
    }

    fun info(id: Int): AppWidgetProviderInfo? = if (id < 0) null else runCatching { awm.getAppWidgetInfo(id) }.getOrNull()

    /** Standardgröße in Zellen (ab Android 12 gibt der Anbieter sie an, sonst aus der Mindestgröße). */
    fun span(info: AppWidgetProviderInfo, cellWdp: Float, cellHdp: Float, density: Float, grid: Grid): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0)
            return (info.targetCellWidth * grid.unit).coerceIn(1, grid.cols) to (info.targetCellHeight * grid.unit).coerceIn(1, grid.rows)
        val w = ceil(info.minWidth / density / cellWdp).toInt().coerceIn(1, grid.cols)
        val h = ceil(info.minHeight / density / cellHdp).toInt().coerceIn(1, grid.rows)
        return w to h
    }

    /** Kleinste erlaubte Größe in Zellen beim Ändern der Größe. */
    fun minSpan(info: AppWidgetProviderInfo?, cellWdp: Float, cellHdp: Float, density: Float): Pair<Int, Int> {
        if (info == null) return 1 to 1
        val mw = (if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth) / density
        val mh = (if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight) / density
        return ceil(mw / cellWdp).toInt().coerceAtLeast(1) to ceil(mh / cellHdp).toInt().coerceAtLeast(1)
    }

    /** Teilt dem Widget seine echte Größe mit (in dp), damit es sein Layout anpasst. */
    fun size(view: AppWidgetHostView, wDp: Float, hDp: Float) {
        val key = wDp.toInt() to hDp.toInt()
        (view as? HostView)?.let { if (it.lastSize == key) return; it.lastSize = key }
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) view.updateAppWidgetSize(Bundle(), listOf(SizeF(wDp, hDp)))
            else @Suppress("DEPRECATION") view.updateAppWidgetSize(null, wDp.toInt(), hDp.toInt(), wDp.toInt(), hDp.toInt())
        }
    }

    /** IDs, die [rebind] gerade verbindet und noch nicht gespeichert hat: das Aufräumen lässt sie stehen. */
    private val binding = java.util.Collections.synchronizedSet(HashSet<Int>())

    /** Was nicht freigegeben werden darf: Widgets der Einträge und alles [held] (Stände, laufendes Anheften, Einrichten, Verbinden). */
    internal fun usedIds(items: List<Item>, held: Set<Int>): Set<Int> = items.filter { it.kind == Kind.WIDGET }.map { it.widget }.toSet() + held

    /** IDs, die der Host kennt, aber kein Eintrag mehr nutzt (z. B. nach Abbruch beim Einrichten): freigeben. */
    fun cleanup() {
        // Gehaltene Stände liest es von der Platte, die IDs per Systemaufruf: nicht auf dem Hauptthread. Erst nach dem anstehenden
        // Schreiben, damit eine dabei entstehende Tagessicherung ihre Widgets schon hält
        Store.flush {
            val held = Store.heldWidgets()
            val known = runCatching { host.appWidgetIds }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                // Erst hier entscheiden: ein inzwischen eingerichtetes oder abgelegtes Widget zählt so schon mit
                val used = usedIds(Store.items.value, pinIds() + pendingId() + held + synchronized(binding) { binding.toSet() })
                shots.keys.retainAll(used)
                views.keys.retainAll(used)
                known?.filter { it !in used }?.forEach { runCatching { host.deleteAppWidgetId(it) } }
            }
        }
    }

    /**
     * Nach dem Wiederherstellen und nach Paket-Meldungen: Widgets ohne gültige ID neu verbinden, soweit Android es ohne Rückfrage erlaubt.
     * Widgets mit Pflicht-Einrichtung bleiben Platzhalter: erst Antippen verbindet sie samt Einrichtung.
     * Die Systemaufrufe laufen im Hintergrund, nur das Speichern auf dem Hauptthread.
     */
    suspend fun rebind() {
        // Nicht zweimal zugleich (Paket-Meldung während des Wiederherstellens): sonst verbänden beide dasselbe Widget
        rebinding.withLock { rebindNow() }
    }
    private val rebinding = kotlinx.coroutines.sync.Mutex()

    private suspend fun rebindNow() {
        val items = Store.items.value
        val mine = ArrayList<Int>()
        try {
        val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            items.filter { it.kind == Kind.WIDGET && !it.isSearchBar }.mapNotNull { item ->
                // Gültig nur, wenn die ID noch genau zu diesem Anbieter gehört (sonst neu verbinden)
                val bound = info(item.widget)
                if (bound != null && bound.provider.packageName == item.pkg && bound.provider.className == item.cls &&
                    runCatching { Apps.serial(bound.profile) }.getOrNull() == item.user) return@mapNotNull null
                val user = Apps.user(item.user) ?: return@mapNotNull item to -1
                val p = provider(item.pkg, item.cls, item.user) ?: return@mapNotNull item to -1
                val optional = Build.VERSION.SDK_INT >= 31 && p.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
                if (p.configure != null && !optional) return@mapNotNull item to -1
                val id = host.allocateAppWidgetId()
                binding += id; mine += id
                val ok = runCatching { awm.bindAppWidgetIdIfAllowed(id, user, ComponentName(item.pkg, item.cls), null) }.getOrDefault(false)
                if (!ok) runCatching { host.deleteAppWidgetId(id) }
                item to (if (ok) id else -1)
            }.associateBy { it.first.id }
        }
        // Nur, wo der Eintrag noch derselbe ist (inzwischen erneut geladen: das folgende Aufräumen gibt die ID frei)
        fun same(a: Item, b: Item) = a.widget == b.widget && a.pkg == b.pkg && a.cls == b.cls && a.user == b.user
        if (fresh.isNotEmpty()) Store.edit { list -> list.map { cur -> fresh[cur.id]?.takeIf { same(it.first, cur) }?.let { cur.copy(widget = it.second) } ?: cur } }
        } finally {
            // Erst jetzt stehen sie in den Einträgen (oder wurden nicht übernommen und dürfen weg)
            binding.removeAll(mine.toSet())
        }
    }
}
