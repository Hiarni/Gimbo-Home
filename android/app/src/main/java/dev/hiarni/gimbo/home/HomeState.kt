package dev.hiarni.gimbo.home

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

/** Was gerade gezogen wird: [grab] = Abstand des Fingers zur linken oberen Ecke, [size] = Größe in px. */
data class Drag(val item: Item, val grab: Offset, val size: IntSize, val fromDrawer: Boolean)

/** Langes Drücken: Menü an [anchor] (Fenster-Koordinaten) für einen Eintrag, eine App aus der Schublade oder freie Fläche. */
data class Menu(val anchor: Rect, val item: Item? = null, val app: AppInfo? = null, val page: Int = 0)

/** Geometrie, die das Ablegen braucht (Fenster-Koordinaten in px). */
class Geometry {
    var grid = Rect.Zero
    var dock = Rect.Zero
    var cellW = 1f
    var cellH = 1f
    var barBottom = 0f
    var width = 1f
    var height = 1f
}

/** Zustand der Oberfläche des Startbildschirms (nicht gespeichert: nach einem Neustart ist alles zu). */
class HomeState {
    /** 0 = zu, 1 = offen; folgt beim Wischen dem Finger. */
    var drawer by mutableFloatStateOf(0f)
    var folder by mutableStateOf<Long?>(null)
    var menu by mutableStateOf<Menu?>(null)
    var drag by mutableStateOf<Drag?>(null)
    /** Fingerposition beim Ziehen; eigener Zustand, damit nur Geist und Ziel-Markierung neu zeichnen. */
    val pointer = mutableStateOf(Offset.Zero)
    var resize by mutableStateOf<Long?>(null)
    var widgets by mutableStateOf(false)
    var rename by mutableStateOf<Item?>(null)
    var renameApp by mutableStateOf<AppInfo?>(null)
    var query by mutableStateOf("")
    /** Steigt, wenn die Suche den Fokus bekommen soll. */
    var focusSearch by mutableIntStateOf(0)
    /** Steigt bei jedem Druck auf die Home-Taste, während der Startbildschirm schon vorne ist. */
    var homePresses by mutableIntStateOf(0)
    /** Steigt bei jedem onResume: Berechtigungen und Standard-Launcher neu prüfen. */
    var resumed by mutableIntStateOf(0)
    val geo = Geometry()
    // Von der Activity gesetzt (brauchen Activity-Ergebnisse)
    var addWidget: (android.appwidget.AppWidgetProviderInfo, Int) -> Unit = { _, _ -> }
    var setupWidget: (Item) -> Unit = {}
    var reconfigure: (Item) -> Unit = {}
    var pager: PagerState? = null
    private var anim: Job? = null

    val busy get() = drag != null || menu != null || folder != null || resize != null || widgets || drawer > 0f || !Store.settings.value.onboarded

    /** Zuletzt erledigte Bitte um den Such-Fokus (die Schublade entsteht bei jedem Öffnen neu). */
    var focusHandled = 0

    fun openDrawer(scope: CoroutineScope, search: Boolean = false) {
        closeOverlays()
        if (search || Store.settings.value.drawerKeyboard) focusSearch++ else focusHandled = focusSearch
        settle(scope, 1f)
    }

    fun closeDrawer(scope: CoroutineScope) {
        query = ""
        settle(scope, 0f)
    }

    /** Schublade zu Ende auf- oder zuschieben, mit Schwung aus [velocity] (px/s, negativ = nach oben). */
    fun settle(scope: CoroutineScope, target: Float, velocity: Float = 0f) {
        anim?.cancel()
        anim = scope.launch {
            val a = Animatable(drawer)
            a.animateTo(target, spring(dampingRatio = 1f, stiffness = 600f), initialVelocity = -velocity / geo.height) { drawer = value }
            if (target == 0f) query = ""
        }
    }

    fun dragDrawer(dy: Float) {
        anim?.cancel()
        drawer = (drawer - dy / geo.height).coerceIn(0f, 1f)
    }

    fun closeOverlays() {
        rename = null
        renameApp = null
        menu = null
        folder = null
        resize = null
        widgets = false
    }

    /** Zurück-Taste: das Oberste schließen. true, wenn etwas zu war. */
    fun back(scope: CoroutineScope): Boolean = when {
        rename != null || renameApp != null -> { rename = null; renameApp = null; true }
        menu != null -> { menu = null; true }
        resize != null -> { resize = null; true }
        widgets -> { widgets = false; true }
        folder != null -> { folder = null; true }
        drawer > 0f -> { closeDrawer(scope); true }
        else -> false
    }
}

/**
 * Antippen, langes Drücken (Menü) und Ziehen nach langem Drücken für Symbole. Bewegt sich der Finger vor dem
 * langen Drücken, gibt das Symbol die Geste ab (Seite wechseln, Schublade). Positionen in Fenster-Koordinaten.
 */
fun Modifier.itemGestures(
    key: Any?,
    onTap: (Rect) -> Unit,
    onLong: (Rect) -> Unit,
    canDrag: () -> Boolean,
    onDragStart: (pointer: Offset, grab: Offset, size: IntSize) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: (cancelled: Boolean) -> Unit,
): Modifier = composed {
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // Immer die neuesten Rückrufe (z. B. umbenannter Ordner), ohne die laufende Geste neu zu starten
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLong)
    val may by rememberUpdatedState(canDrag)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    onGloballyPositioned { holder[0] = it }.pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val slop = viewConfiguration.touchSlop
            // 1 = angetippt, 0 = abgegeben, null = lange gedrückt
            val result = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var r = -1
                while (r < 0) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id }
                    r = when {
                        c == null -> 0
                        !c.pressed -> if (c.isConsumed) 0 else { c.consume(); 1 }
                        c.isConsumed || (c.position - down.position).getDistance() > slop -> 0
                        else -> -1
                    }
                }
                r
            }
            val lc = holder[0] ?: return@awaitEachGesture
            if (!lc.isAttached) return@awaitEachGesture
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
                        finish(cancelled)
                        return@awaitEachGesture
                    }
                    if (!lc.isAttached) { finish(true); return@awaitEachGesture }
                    val root = lc.localToRoot(c.position)
                    if (!dragging && (c.position - down.position).getDistance() > slop && may()) {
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
