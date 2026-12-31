package dev.hiarni.gimbo.home

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Was gerade gezogen wird: [grab] = Abstand des Fingers zur linken oberen Ecke, [size] = Größe in px,
 *  [icon] = Symbolgröße dort, wo es herkommt (Raster, Dock, Ordner); null: wie im Raster. */
data class Drag(val item: Item, val grab: Offset, val size: IntSize, val fromDrawer: Boolean, val icon: IconSpec? = null)

/** Langes Drücken: Menü an [anchor] (Fenster-Koordinaten) für einen Eintrag, eine App aus der Schublade oder freie Fläche. */
data class Menu(val anchor: Rect, val item: Item? = null, val app: AppInfo? = null, val page: Int = 0, val group: String? = null)

/** Was bearbeitet wird: [item] (auf Startbildschirm, Dock, in Ordnern) oder [app] (Schublade; gilt dann überall). */
data class Edit(val item: Item? = null, val app: AppInfo? = null, val group: String? = null)

/** Geometrie, die das Ablegen braucht (Fenster-Koordinaten in px). */
class Geometry {
    var grid = Rect.Zero
    var dock = Rect.Zero
    var cellW = 1f
    var cellH = 1f
    /** Rasterzellen je Symbol (2 im Halbraster). */
    var unit = 1
    /** Ob das Raster gerade Namen zeigt (fehlt der Platz, nicht): das gezogene Symbol rechnet seine Größe genauso. */
    var labels = true
    var barBottom = 0f
    /**
     * Bis hierhin gilt ein Finger als über der Leiste: höchstens bis zur Mitte der ersten Symbolreihe, sonst verdeckte die Leiste
     * (quer, viele Reihen) die oberste Reihe und Ablegen dort entfernte oder deinstallierte.
     */
    val barHit get() = if (grid == Rect.Zero) barBottom else minOf(barBottom, grid.top + cellH * unit / 2f)
    var width = 1f
    var height = 1f
    /** Dock an der Seite (Handy quer): Plätze laufen von oben nach unten, Reihen werden Spalten. */
    var dockSide = false
}

/** Nicht gespeichert: nach einem Neustart ist alles zu. */
class HomeState {
    /** 0 = zu, 1 = offen; folgt beim Wischen dem Finger. */
    var drawer by mutableFloatStateOf(0f)
    var folder by mutableStateOf<Long?>(null)
    /** Wo das Symbol des offenen Ordners lag (Fensterkoordinaten), für „beim Ordnersymbol“; null = unbekannt. */
    var folderAt: androidx.compose.ui.geometry.Rect? = null
    var menu by mutableStateOf<Menu?>(null)
    var drag by mutableStateOf<Drag?>(null)
    /** Fingerposition beim Ziehen; eigener Zustand, damit nur Geist und Ziel-Markierung neu zeichnen. */
    val pointer = mutableStateOf(Offset.Zero)
    var resize by mutableStateOf<Long?>(null)
    var dockPage by mutableStateOf(0)
    /** Widget-Auswahl legt das neue Widget auf diesen Stapel (ID der Basis), sonst null. */
    var stackOn by mutableStateOf<Long?>(null)
    /** Sichtbares Widget je Stapel (ID der Basis → Stelle), nur für diese Sitzung. */
    val stackIndex = androidx.compose.runtime.mutableStateMapOf<Long, Int>()
    /** Widget, dessen Rand gerade eingestellt wird. */
    var widgetPad by mutableStateOf<Item?>(null)
    /** Ordner mit Inhalt auf „Entfernen“ gezogen: erst nachfragen. */
    var removeAsk by mutableStateOf<Item?>(null)
    /** Gruppe der App-Übersicht, deren Auflösen gerade bestätigt werden soll. */
    var removeGroup by mutableStateOf<String?>(null)
    var widgets by mutableStateOf(false)
    /** Eigene Reihenfolge der App-Übersicht wird gerade bearbeitet. */
    var drawerEdit by mutableStateOf(false)
    /** Seitenübersicht: alle Startbildschirme verkleinert (hinzufügen, verschieben, Startseite, entfernen). */
    var overview by mutableStateOf(false)
    /** Bearbeiten (Name, Symbol, Wischgeste, Ordnerfarbe): ein Eintrag oder eine App aus der Schublade. */
    var edit by mutableStateOf<Edit?>(null)
    /** Aktion an diese Stelle legen (Seite, x, y), nach Wahl aus der Liste. */
    var addAction by mutableStateOf<Triple<Int, Int, Int>?>(null)
    /** App einer Gruppe (Tab der Schublade) zuordnen. */
    var groupApp by mutableStateOf<AppInfo?>(null)
    /** Ordner des Startbildschirms, dessen Apps gerade ausgewählt werden. */
    var pickFolder by mutableStateOf<Item?>(null)
    /** Gruppe der App-Übersicht, deren Apps gerade ausgewählt werden. */
    var pickGroup by mutableStateOf<String?>(null)
    /** Eine Verknüpfung wird gerade aus dem Menü gezogen: Menü unsichtbar, aber noch da (sonst bricht die Geste ab). */
    var menuDragging by mutableStateOf(false)
    var query by mutableStateOf("")
    /** Das Suchfeld ist gerade aktiv (dann stehen darunter die letzten Suchen). */
    var searchFocused by mutableStateOf(false)
    /** Worin gesucht wird: "" = alles, sonst nur eine Art (siehe [SearchScope]). */
    var searchScope by mutableStateOf("")
    /** Steigt, wenn der Filter-Knopf der Suchleiste die Auswahl im Suchfeld der App-Übersicht öffnen soll. */
    var scopeAsk by mutableIntStateOf(0)
    var scopeShown = 0
    /** Über den Filter-Knopf der Suchleiste geöffnet: das Suchfeld zeigt den Filter, auch wenn er dort nicht gewählt ist. */
    var scopeFromHome by mutableStateOf(false)
    /** Steigt, wenn die Suche den Fokus bekommen soll. */
    var focusSearch by mutableIntStateOf(0)
    /** Steigt bei jedem Druck auf die Home-Taste, während der Startbildschirm schon vorne ist. */
    var homePresses by mutableIntStateOf(0)
    /** Zuletzt ausgeführter Druck: baut sich der Startbildschirm neu auf (andere Sprache), läuft die Aktion nicht noch einmal. */
    var homeHandled = 0
    /** Steigt bei jedem onResume: Berechtigungen und Standard-Launcher neu prüfen. */
    var resumed by mutableIntStateOf(0)
    val geo = Geometry()
    /** Symbolgröße im Raster (dp), für das Dock an der Seite. */
    var gridIcon by mutableFloatStateOf(0f)
    // Von der Activity gesetzt (brauchen Activity-Ergebnisse)
    var addWidget: (android.appwidget.AppWidgetProviderInfo, Int) -> Unit = { _, _ -> }
    var setupWidget: (Item) -> Unit = {}
    var reconfigure: (Item) -> Unit = {}
    var pager: PagerState? = null
    /** Echte Seitenzahl; beim endlosen Blättern hat der Pager [LOOP]-mal so viele (Seite = Index modulo [pages]). */
    var pages = 1
    var looping = false

    /** Aktuelle echte Seite (auch beim endlosen Blättern). */
    val page: Int get() = (pager?.currentPage ?: 0).let { if (looping) it % pages else it }

    /** Pager-Index der echten Seite [p], der am nächsten an der aktuellen liegt. */
    fun indexOf(p: Int): Int {
        val pg = pager ?: return p
        if (!looping) return p.coerceIn(0, pg.pageCount - 1)
        val base = pg.currentPage - pg.currentPage % pages
        return listOf(base - pages + p, base + p, base + pages + p).minBy { kotlin.math.abs(it - pg.currentPage) }.coerceIn(0, pg.pageCount - 1)
    }

    /** Gewünschte Seite; der Startbildschirm springt erst nach dem Neuaufbau hin (neue Seite, neuer Pager). */
    var target by mutableStateOf<Pair<Int, Boolean>?>(null)

    @Suppress("UNUSED_PARAMETER")
    fun goTo(scope: CoroutineScope, p: Int, animate: Boolean = true) { target = p to animate }
    private var anim: Job? = null

    val busy get() = drag != null || menu != null || folder != null || resize != null || widgets || overview || drawer > 0f || !Store.settings.value.onboarded

    /** Zuletzt erledigte Bitte um den Such-Fokus (die Schublade entsteht bei jedem Öffnen neu). */
    var focusHandled = 0

    fun openDrawer(scope: CoroutineScope, search: Boolean = false) {
        closeOverlays()
        if (search || Store.settings.value.drawerKeyboard) focusSearch++ else focusHandled = focusSearch
        settle(scope, 1f)
    }

    fun closeDrawer(scope: CoroutineScope) {
        query = ""
        searchScope = ""
        scopeFromHome = false
        drawerEdit = false
        settle(scope, 0f)
    }

    /** Schublade zu Ende auf- oder zuschieben, mit Schwung aus [velocity] (px/s, negativ = nach oben). */
    fun settle(scope: CoroutineScope, target: Float, velocity: Float = 0f) {
        anim?.cancel()
        closing = target == 0f
        anim = scope.launch {
            val a = Animatable(drawer)
            a.animateTo(target, spring(dampingRatio = 1f, stiffness = 600f), initialVelocity = -velocity / geo.height) { drawer = value }
            closing = false
            if (target == 0f) query = ""
        }
    }

    /** Fährt die Schublade gerade zu: gleich ganz zu (eine neue Geste auf dem Startbildschirm beginnt). */
    private var closing = false
    fun stopClosing() {
        if (!closing) return
        shutDrawer()
        query = ""
    }

    /** Schublade sofort zu; eine laufende Bewegung zöge sie sonst wieder auf. */
    fun shutDrawer() {
        anim?.cancel()
        closing = false
        drawer = 0f
    }

    fun dragDrawer(dy: Float) {
        closing = false
        anim?.cancel()
        drawer = (drawer - dy / geo.height).coerceIn(0f, 1f)
    }

    fun closeOverlays() {
        closeEdits()
        menu = null
        folder = null
        overview = false
        menuDragging = false
    }

    /** Alles, womit man etwas ändert; auch beim Sperren des Layouts zu. */
    fun closeEdits() {
        edit = null
        addAction = null
        groupApp = null
        resize = null
        widgets = false
        drawerEdit = false
        pickFolder = null
        pickGroup = null
        widgetPad = null
        removeAsk = null
        removeGroup = null
    }

    /** Was eine Aktion auf dem Startbildschirm selbst öffnet (alles andere erledigt [Actions.run]). */
    fun ui(scope: CoroutineScope): (String) -> Unit = { a ->
        when (a) {
            Action.PAGES -> { closeOverlays(); if (drawer > 0f) closeDrawer(scope); overview = true }
            Action.WIDGETS -> {
                closeOverlays(); if (drawer > 0f) closeDrawer(scope)
                if (Store.settings.value.lockLayout) lockedNotice(Apps.context) else widgets = true
            }
            else -> openDrawer(scope, a == Action.SEARCH)
        }
    }

    /** Zurück-Taste: das Oberste schließen. true, wenn etwas zu war. */
    fun back(scope: CoroutineScope): Boolean = when {
        edit != null || addAction != null || groupApp != null -> { edit = null; addAction = null; groupApp = null; true }
        menu != null -> { menu = null; true }
        removeAsk != null || removeGroup != null -> { removeAsk = null; removeGroup = null; true }
        resize != null -> { resize = null; true }
        widgets -> { widgets = false; true }
        overview -> { overview = false; true }
        folder != null -> { folder = null; true }
        drawer > 0f -> { closeDrawer(scope); true }
        else -> false
    }
}

/** Hinweis, warum gerade nichts zum Bearbeiten aufgeht. */
fun lockedNotice(ctx: android.content.Context) = Apps.toast(ctx, t("Das Layout ist gesperrt", "The layout is locked"))

/** Tippen, langes Drücken (Menü) und Ziehen danach; bewegt sich der Finger vorher, gibt das Symbol die Geste ab. Fenster-Koordinaten. */
fun Modifier.itemGestures(
    key: Any?,
    onTap: (Rect) -> Unit,
    onLong: (Rect) -> Unit,
    canDrag: () -> Boolean,
    onDragStart: (pointer: Offset, grab: Offset, size: IntSize) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: (cancelled: Boolean) -> Unit,
    /** Lange gedrückt und losgelassen, ohne zu ziehen. */
    onRelease: (() -> Unit)? = null,
    /** Name für Bildschirmleser, wenn kein Text darunter steht (Dock, Symbole ohne Namen). */
    label: String? = null,
): Modifier = composed {
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Immer die neuesten Rückrufe (z. B. umbenannter Ordner), ohne die laufende Geste neu zu starten
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLong)
    val may by rememberUpdatedState(canDrag)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val release by rememberUpdatedState(onRelease)
    onGloballyPositioned { holder[0] = it }
        // Bildschirmleser (TalkBack): ein Element mit Namen, Öffnen und Menü als Aktionen (die Gesten unten sind reine Berührung)
        .semantics(mergeDescendants = true) {
            if (!label.isNullOrBlank()) contentDescription = label
            onClick { holder[0]?.takeIf { it.isAttached }?.let { tap(it.boundsInRoot()) }; true }
            // Wie lange drücken und loslassen ohne Ziehen (etwa Verknüpfung aus dem Menü auf den Startbildschirm)
            onLongClick { holder[0]?.takeIf { it.isAttached }?.let { long(it.boundsInRoot()); release?.invoke() }; true }
        }
        .pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val multi = { Touch.multiAt >= down.uptimeMillis }
            val slop = viewConfiguration.touchSlop
            // 1 = angetippt, 0 = abgegeben, null = lange gedrückt
            val result = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var r = -1
                while (r < 0) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id }
                    r = when {
                        c == null -> 0
                        multi() || ev.changes.count { it.pressed } > 1 -> 0
                        !c.pressed -> if (c.isConsumed) 0 else { c.consume(); 1 }
                        c.isConsumed || (c.position - down.position).getDistance() > slop -> 0
                        else -> -1
                    }
                }
                r
            }
            val lc = holder[0] ?: return@awaitEachGesture
            if (!lc.isAttached) return@awaitEachGesture
            if (multi()) return@awaitEachGesture
            when (result) {
                0 -> return@awaitEachGesture
                1 -> { tap(lc.boundsInRoot()); return@awaitEachGesture }
            }
            long(lc.boundsInRoot())
            var dragging = false
            var ended = false
            fun finish(cancelled: Boolean) { if (dragging && !ended) { ended = true; end(cancelled) } }
            try {
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id }
                    if (c == null) { finish(true); return@awaitEachGesture }
                    if (!c.pressed) {
                        // Abgebrochene Berührung (Bildschirm aus, Anruf, Systemgeste) kommt als schon verbrauchtes „Loslassen“: kein Ablegen
                        val cancelled = c.isConsumed
                        c.consume()
                        if (!dragging && !cancelled) release?.invoke()
                        finish(cancelled)
                        return@awaitEachGesture
                    }
                    if (!lc.isAttached) { finish(true); return@awaitEachGesture }
                    val root = lc.localToRoot(c.position)
                    // Liegt ein zweiter Finger auf, beginnt kein Ziehen (sonst liefe danach noch eine Zwei-Finger-Geste)
                    if (!dragging && (c.position - down.position).getDistance() > slop && !multi() && may()) {
                        dragging = true
                        start(root, down.position, size)
                    }
                    if (dragging) move(root)
                    c.consume()
                }
            } finally {
                // Wird die Geste abgebrochen (Ordner geschlossen, Symbol verschwindet), hängt das Ziehen sonst fest
                finish(true)
            }
        }
    }
}

/** Wann zuletzt zwei Finger lagen: ein Symbol sieht nur seine eigenen Finger und erkennt so trotzdem Zusammenziehen oder Zwei-Finger-Wischen. */
object Touch {
    @Volatile var multiAt = -1L
}

/** Vor allen Kindern: merkt sich Berührungen mit mehreren Fingern. Ist eine Zwei-Finger-Geste belegt, bekommt sie allein der
 *  Startbildschirm: sonst blättert die Seite mit, wenn der erste Finger etwas schräg aufsetzt. */
fun Modifier.watchMultiTouch(state: HomeState): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        do {
            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (ev.changes.count { it.pressed } > 1) {
                Touch.multiAt = ev.changes.maxOf { it.uptimeMillis }
                // Offene Ebenen (Übersicht, Ordner, Seitenübersicht) behalten ihr Scrollen mit zwei Fingern
                if (Store.settings.value.twoFingerGestures && !state.busy) ev.changes.forEach { it.consume() }
            }
        } while (ev.changes.any { it.pressed })
    }
}
