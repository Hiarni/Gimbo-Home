package dev.hiarni.gimbo.home

import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect as ARect
import android.provider.MediaStore
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import android.provider.Telephony
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Eintrag entfernen und aufräumen (angeheftete Verknüpfungen abmelden, Widget-ID freigeben). */
fun removeItem(item: Item) {
    val before = Store.items.value
    Store.edit { tidyPages(Layout.remove(it, item.id)) }
    val gone = before.filter { b -> Store.items.value.none { it.id == b.id } }
    for (g in gone) if (g.kind == Kind.WIDGET && g.widget >= 0) Widgets.delete(g.widget)
}

/** Eintrag starten (App, Verknüpfung, Aktion) oder öffnen (Ordner). */
fun openItem(ctx: Context, state: HomeState, item: Item, bounds: Rect, scope: CoroutineScope) {
    val r = ARect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
    when (item.kind) {
        Kind.APP -> Apps.launch(ctx, item.pkg, item.cls, item.user, r)
        Kind.SHORTCUT -> Apps.startShortcut(ctx, item.pkg, item.shortcut.orEmpty(), item.user, r)
        Kind.FOLDER -> {
            state.menu = null
            // Antippen startet die erste App, der Ordner öffnet sich per Wischen nach oben
            val first = if (item.cover) Layout.children(Store.items.value, item.id).firstOrNull() else null
            if (first != null) openItem(ctx, state, first, bounds, scope) else { state.folderAt = bounds; state.folder = item.id }
        }
        Kind.ACTION -> Actions.run(ctx, item.shortcut.orEmpty(), state.ui(scope))
        Kind.WIDGET -> Unit
    }
}

/** Interne Wischaktion: Ordner öffnen. */
private const val OPEN_FOLDER = "\u0000open"

/** Endlos beim Ziehen: Seite vor dem Umblättern um [pages] zurückfalten, wenn der Schritt [dir] sonst mehr als [pages] von [start] wegführte. */
internal fun loopFold(current: Int, dir: Int, start: Int, pages: Int): Int =
    if (abs(current + dir - start) > pages) current - dir * pages else current

/** Faktor für endloses Blättern (so weit kommt niemand). */
const val LOOP = 1000

/**
 * Seiten, die neben der sichtbaren aufgebaut bleiben: ohne Endlos alle (beim Ziehen samt der neuen Seite). Endlos jede Seite einmal um die
 * sichtbare; beim Ziehen so viele mehr, wie man sich von der Ausgangsseite entfernt hat ([away]): die darf nie wegfallen, sonst bricht das
 * Ziehen ab. Eine mehr als nötig: ohne Android-Animationen springt der Pager schon weiter, bevor [away] nachkommt. Nicht gleich alle Seiten: das Anheben baute sonst jede Seite ein zweites Mal auf, samt Bildern aller Widgets.
 */
internal fun keptPages(loop: Boolean, pages: Int, away: Int = 0) = if (loop) maxOf(pages / 2, away + 1) else pages

/** Endlos: welche Kopie einer Seite das echte Widget bekommt (jede Seite genau einmal um [center]). Beim Blättern nach links
 *  ([leftward]) liegt das Fenster links, damit die Seite, die gerade hereinkommt, ihr echtes Widget zeigt und nicht ein altes Bild. */
internal fun isLiveCopy(index: Int, center: Int, pages: Int, leftward: Boolean = false) = (index - center).let { d ->
    if (leftward) d >= -(pages / 2) && d <= (pages - 1) / 2 else d >= -((pages - 1) / 2) && d <= pages / 2
}

/**
 * Leere Seiten nur aufräumen, wenn so eingestellt (sonst bleiben angelegte Startbildschirme stehen). Aufgeräumt wird, was durch diese
 * Änderung leer geworden ist; eine schon vorher leere Seite (eben mit „+“ angelegt) bleibt, bis etwas darauf lag. [all]: alle leeren.
 * Läuft innerhalb von [Store.edit]: [Store.items] ist dort noch der Stand vor der Änderung.
 */
fun tidyPages(items: List<Item>, all: Boolean = false): List<Item> {
    val s = Store.settings.value
    if (s.keepEmptyPages) return items
    val before = Store.items.value
    // Nimmt Store.edit die Liste nicht an (voll), auch die Seitenzahl nicht ändern
    if (items.size > Layout.MAX_ITEMS && items.size > before.size) return items
    val t = tidiedPages(before.filter { it.onDesktop }.map { it.page }, items.filter { it.onDesktop }.map { it.page }, s.pages, s.homePage, all)
    if (t.home != s.homePage || t.count != s.pages) Store.update { it.copy(homePage = t.home, pages = t.count) }
    return items.map { if (it.onDesktop) it.copy(page = t.map[it.page] ?: it.page) else it }
}

/** Ergebnis von [tidiedPages]: neue Startseite, Seitenzahl und neue Nummer jeder bleibenden Seite. */
internal class Tidied(val home: Int, val count: Int, val map: Map<Int, Int>)

/**
 * Welche Seiten bleiben ([before]/[after]: Seiten der Einträge vor und nach der Änderung, [pages]: bisherige Seitenzahl). Weg fällt,
 * was eben leer geworden ist (mit [all] jede leere Seite). Die Startseite rückt mit ihren Nachbarn auf; fällt sie selbst weg, die
 * Seite, die an ihre Stelle rückt. Seitenzahl im selben Schritt: sonst entstünde der Pager beim Endlos-Blättern erst danach neu und
 * spränge auf die Startseite.
 */
internal fun tidiedPages(before: Collection<Int>, after: Collection<Int>, pages: Int, homePage: Int, all: Boolean = false): Tidied {
    val used = after.toSet()
    val was = before.toSet()
    val top = maxOf(pages, (used.maxOrNull() ?: -1) + 1)
    val keep = (0 until top).filter { it in used || (!all && it < pages && it !in was) }.take(Settings.MAX_PAGES)
    val home = keep.indexOf(homePage).takeIf { it >= 0 } ?: keep.count { it < homePage }.coerceAtMost((keep.size - 1).coerceAtLeast(0))
    return Tidied(home, maxOf(1, keep.size), keep.withIndex().associate { (i, p) -> p to i })
}

/** Menü eines Widget-Platzhalters wie bei einem echten Widget, damit man ihn entfernen kann. */
private fun placeholderMenu(state: HomeState, item: Item, haptic: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    // Gesperrt bliebe das Menü eines Platzhalters leer (Rand und Entfernen gibt es dann nicht)
    if (state.busy || state.menu != null || Store.settings.value.lockLayout) return
    val g = state.geo
    // Aktuellen Stand nehmen: das Item im Gesten-Lambda kann nach einem Rasterwechsel veraltet sein
    val all = Store.items.value
    val base = Layout.stackBase(all, all.firstOrNull { it.id == item.id } ?: return)
    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    state.menu = Menu(Rect(g.grid.left + base.x * g.cellW, g.grid.top + base.y * g.cellH,
        g.grid.left + (base.x + base.w) * g.cellW, g.grid.top + (base.y + base.h) * g.cellH), item = base)
}

/** Grundausstattung, einmal und nur auf freie Plätze: Dock mit Telefon, Nachrichten, Schublade, Browser, Kamera; erste Seite Galerie, Play Store, Einstellungen. */
class Seed(val phone: AppInfo?, val sms: AppInfo?, val browser: AppInfo?, val camera: AppInfo?, val gallery: AppInfo?, val store: AppInfo?, val system: AppInfo?)

/** Die passenden Apps suchen (Paketabfragen: im Hintergrund aufrufen). */
fun seedPicks(ctx: Context, apps: List<AppInfo>): Seed {
    val pm = ctx.packageManager
    val mine = apps.filter { it.user == Apps.myUser }
    fun find(pkgs: List<String?>): AppInfo? = pkgs.asSequence().filterNotNull().distinct().mapNotNull { p -> mine.firstOrNull { it.pkg == p } }.firstOrNull()
    // Erst die Standard-App, dann alle passenden (System-Apps zuerst), zuletzt bekannte Pakete der großen Hersteller
    fun pick(i: Intent, known: List<String>): AppInfo? {
        val def = runCatching { pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()?.takeIf { it != "android" }
        val all = runCatching { pm.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName } }.getOrDefault(emptyList())
        val sys = all.sortedByDescending { p -> mine.firstOrNull { it.pkg == p }?.system == true }
        return find(listOf(def) + sys + known)
    }
    val phone = pick(Intent(Intent.ACTION_DIAL), listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer", "com.android.contacts"))
    val sms = find(listOf(runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull())) ?: pick(
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
        listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"))
    val browser = pick(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
        listOf("com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx"))
    val camera = pick(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        listOf("com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.camera", "com.android.camera2", "com.oneplus.camera"))
    val gallery = pick(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.miui.gallery", "com.android.gallery3d"))
    return Seed(phone, sms, browser, camera, gallery, find(listOf("com.android.vending")), find(listOf("com.android.settings")))
}

fun seedLayout(seed: Seed, items: List<Item>, s: Settings): List<Item> {
    val gallery = seed.gallery
    var out = items
    // Nur wer ganz neu anfängt (oder ein leeres Dock hat), bekommt auch die erste Seite eingerichtet
    val fresh = items.none { it.inDock } || items.isEmpty()
    val u = if (s.subgrid) 2 else 1
    fun span(c: Long) = if (c == DESKTOP) u else 1
    fun app(a: AppInfo, c: Long, page: Int, x: Int, y: Int) = Item(Layout.nextId(out), Kind.APP, c, page, x, y, span(c), span(c), pkg = a.pkg, cls = a.cls, user = a.serial)
    fun action(a: String, c: Long, page: Int, x: Int, y: Int) = Item(Layout.nextId(out), Kind.ACTION, c, page, x, y, span(c), span(c), shortcut = a)
    if (s.dock && out.none { it.inDock }) {
        val mid = s.dockSlots / 2
        val apps5 = listOfNotNull(seed.phone, seed.sms, seed.browser, seed.camera, gallery).distinct().iterator()
        for (slot in 0 until s.dockSlots) {
            if (slot == mid) { out = out + action(Action.DRAWER, DOCK, 0, slot, 0); continue }
            if (apps5.hasNext()) out = out + app(apps5.next(), DOCK, 0, slot, 0)
        }
    }
    if (!fresh) return out
    // Erste Seite, unterste Reihe von rechts: Home-Einstellungen, dann was im Dock keinen Platz fand
    val docked = out.filter { it.inDock }.map { it.pkg }.toSet()
    val row = listOfNotNull(gallery, seed.store, seed.system).filter { it.pkg !in docked }.distinct()
    val g = s.grid
    val y = g.rows - u
    var x = g.cols - u
    // Einstellungen-Symbol: möglichst unten rechts auf der ersten Seite, sonst der letzte freie Platz dort; nie eine neue Seite
    if (out.none { it.kind == Kind.ACTION && it.shortcut == Action.SETTINGS }) {
        val spot = (g.rows - u downTo 0 step u).asSequence().flatMap { yy -> (g.cols - u downTo 0 step u).asSequence().map { xx -> xx to yy } }
            .firstOrNull { (xx, yy) -> Layout.fits(out, 0, xx, yy, u, u, g) }
        if (spot != null) out = out + action(Action.SETTINGS, DESKTOP, 0, spot.first, spot.second)
    }
    for (a in row.reversed()) {
        x -= u
        if (x < 0) break
        if (out.any { it.kind == Kind.APP && it.pkg == a.pkg && it.user == a.serial }) continue
        if (Layout.fits(out, 0, x, y, u, u, g)) out = out + app(a, DESKTOP, 0, x, y)
    }
    return out
}

@Composable
fun HomeScreen(state: HomeState) {
    // Hier statt im Dock: beim Drehen wechselt das Dock seinen Platz (unten/Seite) und behielte sonst seine Seite nicht
    // Seite des Docks behalten, wenn der Startbildschirm neu entsteht (andere Systemsprache)
    // Ohne Beobachtung gelesen: sonst baute jedes Blättern im Dock den ganzen Startbildschirm neu auf
    val dockPager = rememberPagerState(initialPage = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { state.dockPage }) { Store.settings.value.dockPages }
    val s = Store.settings.value
    val items = Store.items.value
    val kids = remember(items) { Kids.of(items) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val used = Layout.pages(items)
    // Höchstgrenze gilt nur fürs Anlegen; liegt schon etwas weiter hinten (Raster verkleinert, alles voll), bleibt es erreichbar
    val pages = maxOf(s.pages, used)
    val dragging = state.drag != null
    // Endlos blättern: der Pager hat sehr viele Seiten, jede zeigt Seite (Index modulo Anzahl); neu angelegt, wenn sich das ändert
    val loop = s.loopPages && pages > 1
    // Neu angelegt (Seite entfernt oder dazu, Endlos umgeschaltet): auf der Seite bleiben, nur beim ersten Mal die Startseite
    val start = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { if (state.pager == null) s.homePage else state.page }.coerceIn(0, pages - 1)
    val pager = key(loop, if (loop) pages else 0) {
        rememberPagerState(initialPage = if (loop) pages * (LOOP / 2) + start else start) {
            if (loop) pages * LOOP else pages + if (dragging && !s.lockLayout && pages < Settings.MAX_PAGES) 1 else 0
        }
    }
    state.pager = pager
    state.pages = pages
    state.looping = loop
    val target = state.target
    LaunchedEffect(target, pager, pages) {
        val (p, animate) = target ?: return@LaunchedEffect
        try {
            val i = state.indexOf(p.coerceIn(0, pages - 1))
            if (animate) pager.animateScrollToPage(i) else pager.scrollToPage(i)
        } finally {
            if (state.target === target) state.target = null
        }
    }

    val apps = Apps.list.value
    val min = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.let { minOf(it.width, it.height) }.toDp().value }
    LaunchedEffect(apps.isNotEmpty(), s.seeded) {
        if (apps.isEmpty() || s.seeded) return@LaunchedEffect
        // Tablet beim ersten Start: mehr Spalten und Dock-Plätze, dafür eine Reihe weniger; später nie von selbst ändern.
        // Aufgeklappte Falt-Handys (innen um 700 dp) nicht: außen wären sieben Spalten zu eng
        if (min >= 720f && s.cols == 5 && s.rows == 6) Store.update { it.copy(cols = 7, rows = 5, dockSlots = 6) }
        val seed = withContext(Dispatchers.Default) { seedPicks(ctx, apps) }
        Store.edit { seedLayout(seed, it, Store.settings.value) }
        Store.update { it.copy(seeded = true) }
    }
    // Mehr Seiten belegt (Ziehen an den Rand, neue Apps): Seitenzahl nachziehen. Weniger nie hier, das macht tidyPages bei der Änderung
    // selbst (und beim Ausschalten von „Leere Seiten behalten“ die Einstellungsseite): sonst verschwände eine mit „+“ angelegte
    // leere Seite nach einem Neustart doch. Startseite begrenzen, sonst zeigte sie ins Leere
    LaunchedEffect(used, s.pages) {
        val cur = Store.settings.value
        if (used > cur.pages) Store.update { it.copy(pages = used.coerceAtMost(Settings.MAX_PAGES)) }
        else if (cur.homePage !in 0 until cur.pages) Store.update { it.copy(homePage = it.homePage.coerceIn(0, (it.pages - 1).coerceAtLeast(0))) }
    }

    // Home-Taste, während der Startbildschirm vorne ist
    LaunchedEffect(state.homePresses) {
        if (state.homePresses == state.homeHandled) return@LaunchedEffect
        state.homeHandled = state.homePresses
        when {
            state.busy -> { state.closeOverlays(); if (state.drawer > 0f) state.closeDrawer(scope) }
            s.homePress == Action.NONE -> pager.animateScrollToPage(state.indexOf(s.homePage.coerceIn(0, pages - 1)))
            else -> Actions.run(ctx, s.homePress, state.ui(scope))
        }
    }

    // Hintergrundbild beim Blättern mitbewegen
    val view = LocalView.current
    LaunchedEffect(pager, pages, s.wallpaperScroll) {
        val wm = runCatching { WallpaperManager.getInstance(ctx) }.getOrNull() ?: return@LaunchedEffect
        var steps = -1
        var sent = Float.NaN
        snapshotFlow { (if (loop) pager.currentPage % pages else pager.currentPage) + pager.currentPageOffsetFraction }.collect { pos ->
            val token = view.windowToken ?: return@collect
            val n = pages
            val x = if (!s.wallpaperScroll) 0.5f else wallX(pos, n, loop)
            // Nur bei einer Änderung zum System schicken (ohne Mitbewegen bliebe es sonst bei jedem Bild derselbe Wert)
            if (x == sent && steps == n) return@collect
            runCatching {
                if (steps != n) { wm.setWallpaperOffsetSteps(if (n > 1) 1f / (n - 1) else 1f, 1f); steps = n }
                wm.setWallpaperOffsets(token, x, 0.5f)
                sent = x
            }
        }
    }

    // Beim Ziehen am Rand verweilen: Seite wechseln (rechts hinter der letzten entsteht eine neue)
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        // Ausgangsseite des Ziehens: sie muss aufgebaut bleiben, sonst bricht das Ziehen ab
        val start = pager.currentPage
        var since = 0L
        try { while (true) {
            delay(80)
            val dir = edgeDir(state.geo, state.pointer.value, hasBar(state.drag))
            if (dir == 0) { since = 0; continue }
            val now = System.currentTimeMillis()
            if (since == 0L) since = now
            if (now - since > 550) {
                // Endlos: zur gleichwertigen Kopie näher an der Ausgangsseite springen (gleicher Inhalt, nichts sichtbar)
                val from = if (loop) loopFold(pager.currentPage, dir, start, pages) else pager.currentPage
                if (from != pager.currentPage) pager.scrollToPage(from)
                val to = from + dir
                if (to in 0 until pager.pageCount) pager.animateScrollToPage(to)
                since = 0
            }
        } } finally {
            // Losgelassen mitten im Umblättern: nicht zwischen zwei Seiten stehen bleiben
            if (pager.currentPageOffsetFraction != 0f) scope.launch { pager.animateScrollToPage(pager.currentPage) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().watchMultiTouch(state).homeGestures(state, scope, ctx)) {
        state.geo.width = constraints.maxWidth.toFloat()
        state.geo.height = constraints.maxHeight.toFloat()
        // Handy quer: das Dock wandert an die Seite, sonst bliebe dem Raster kaum Höhe
        val side = s.dock && maxWidth > maxHeight && maxHeight < 480.dp
        state.geo.dockSide = side
        val big = iconCap(minOf(maxWidth, maxHeight).value)
        WallpaperShade(s)
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // Mittig richtet der Rahmen um die Leiste aus (ResizeGuard), die Leiste selbst nimmt nur ihre Breite
            // Auf Tablets nicht über die ganze Breite: der eingestellte Anteil gilt von höchstens [PageWidth]
            val barPad = Modifier.widthIn(max = PageWidth).fillMaxWidth(s.searchWidth / 100f)
            val center = Modifier.align(Alignment.CenterHorizontally)
            if (s.searchBar == "top") ResizeGuard(state, center) { SearchBar(state, scope, barPad.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = (6 + s.marginX).dp, vertical = (4 + s.marginY).dp)
                    .onGloballyPositioned { state.geo.grid = it.boundsInRoot() },
            ) {
                val cellW = maxWidth / s.grid.cols
                val cellH = maxHeight / s.grid.rows
                // Passt unter das kleinste Symbol kein Name (Handy quer mit vielen Reihen): Namen weglassen, statt sie über die Reihe darunter zu legen
                val nameScale = labelFontScale(cellW.value * s.unit, s.labelSize, density.fontScale)
                val labels = s.labels && (cellH.value * s.unit - labelReserve(s.labelSize, nameScale)) * 0.82f >= 28f
                state.geo.labels = labels
                state.geo.cellW = with(density) { cellW.toPx() }
                state.geo.cellH = with(density) { cellH.toPx() }
                state.geo.unit = s.unit
                // Symbolgröße nach der sichtbaren Zelle (im Halbraster zwei Rasterzellen)
                val spec = remember(cellW, cellH, s.unit, s.iconScale, labels, s.drawerCols, s.drawerStyle, s.labelSize, nameScale, big) {
                    iconSpec(cellW.value * s.unit, cellH.value * s.unit, labels, s, density.density, maxWidth.value, nameScale, big)
                }
                SideEffect { state.gridIcon = spec.dp.value }
                // Alle Seiten bleiben aufgebaut (wie Launcher3): Widgets weiter Seiten bleiben aktuell und die Seitenübersicht hat ihr Bild.
                // Endlos: jede Seite einmal um die aktuelle herum; eine doppelt erfasste zeigt nur das Bild ihrer Widgets.
                // Während des Ziehens bleibt die Ausgangsseite aufgebaut und ihr Widget echt: sonst bricht das Ziehen ab, wenn sie aus dem Fenster fällt
                val frozen = remember(pager) { intArrayOf(pager.currentPage, 0) }
                val center by remember(pager) { derivedStateOf { if (state.drag == null) pager.currentPage.also { frozen[0] = it } else frozen[0] } }
                val leftward by remember(pager) {
                    derivedStateOf { if (state.drag == null) (pager.currentPageOffsetFraction < 0f).also { frozen[1] = if (it) 1 else 0 } else frozen[1] == 1 }
                }
                val away by remember(pager) { derivedStateOf { if (state.drag == null) 0 else kotlin.math.abs(pager.currentPage - frozen[0]) } }
                HorizontalPager(pager, beyondViewportPageCount = keptPages(loop, pages, away), key = { it }, modifier = Modifier.fillMaxSize()) { index ->
                    val page = if (loop) index % pages else index
                    val live = !loop || isLiveCopy(index, center, pages, leftward)
                    androidx.compose.runtime.CompositionLocalProvider(LocalWidgetLive provides live) {
                    Box(
                        Modifier.fillMaxSize().pageTransition(pager, index, s.transition).pointerInput(page, s.doubleTap) {
                            detectTapGestures(
                                onDoubleTap = { if (!state.busy) Actions.run(ctx, s.doubleTap, state.ui(scope)) },
                                onLongPress = { o ->
                                    // Auf einem Symbol oder Widget hat das eigene Menü Vorrang (beide Zeitgeber laufen gleichzeitig ab); auch kein Menü,
                                    // während ein anderer Finger etwas zieht
                                    val cx = (o.x / state.geo.cellW).toInt()
                                    val cy = (o.y / state.geo.cellH).toInt()
                                    if (Layout.at(Store.items.value, page, cx, cy) != null || state.busy) return@detectTapGestures
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val r = state.geo.grid
                                    state.menu = Menu(Rect(r.left + o.x - 1, r.top + o.y - 1, r.left + o.x + 1, r.top + o.y + 1), page = page)
                                },
                            )
                        },
                    ) {
                        for (item in items) if (item.onDesktop && item.page == page) key(item.id) {
                            Box(Modifier.offset(cellW * item.x, cellH * item.y).size(cellW * item.w, cellH * item.h)) {
                                Cell(item, kids[item.id] ?: Kids.NONE, spec, labels, state, scope, cellW * item.w, cellH * item.h)
                            }
                        }
                    }
                    }
                }
                ResizeFrame(state, cellW, cellH)
            }
            // Beim Ziehen hat der Pager eine Seite mehr: die zählt in der Anzeige mit;
            // erscheinen soll sie dafür nicht (bei einer Seite änderte sich sonst mitten im Ziehen die Rasterhöhe)
            if (pages > 1) PageIndicator(s.indicator, if (loop) pages else pager.pageCount, pager, loop)
            // Über dem Dock: zwischen Seitenanzeige und Dock; steht das Dock quer an der Seite, unten wie „unter dem Dock“
            if (s.searchBar == "dock") ResizeGuard(state, center) { SearchBar(state, scope, barPad.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = if (s.dock && !side) 4.dp else 8.dp)) }
            if (s.dock && !side) ResizeGuard(state) { Dock(state, items, scope, dockPager, side = false) }
            if (s.searchBar == "bottom") ResizeGuard(state, center) { SearchBar(state, scope, barPad.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) }
        }
        if (side) ResizeGuard(state) { Dock(state, items, scope, dockPager, side = true) }
        }

        DropBar(state)
        DropHighlight(state, s)
        FolderView(state, scope)
        // Nach dem Ordner: beim Umsortieren darin bleibt er sichtbar, das gezogene Symbol muss darüber liegen
        Ghost(state, items)
        Drawer(state, scope)
        HomeMenu(state, scope)
        WidgetPicker(state)
        PageOverview(state, scope)
        Dialogs(state)
        if (!s.onboarded) Welcome(state)
    }
}

/** Größtes Symbol (dp) bei 100 %: auf Handys 64, auf Tablets mit der kürzeren Seite [minDp] mehr, sonst wirkten sie dort verloren. */
internal fun iconCap(minDp: Float): Float = if (minDp < 600f) 64f else (minDp * 0.105f).coerceIn(64f, 88f)

internal fun iconSpec(cellWdp: Float, cellHdp: Float, labels: Boolean, s: Settings, density: Float, widthDp: Float, fontScale: Float = 1f, cap: Float = 64f): IconSpec {
    val home = minOf(cellWdp * 0.64f, (cellHdp - if (labels) labelReserve(s.labelSize, fontScale) else 0f) * 0.82f, cap)
    // Gleich groß wie in der Übersicht, deren Spalten sie begrenzen; die Liste hat eine feste Größe, dort zählen die Spalten nicht
    // Auf Tablets zeigt sie mehr Spalten als eingestellt
    val cols = if (cap > 64f) drawerColumns(s.drawerCols, widthDp, widthDp) else s.drawerCols
    val drawer = if (s.drawerStyle == "list") Float.MAX_VALUE else widthDp / cols * 0.64f
    val dp = (minOf(home, drawer) * s.iconScale / 100f).coerceIn(28f, 96f)
    return IconSpec(dp.dp, (dp * density).roundToInt())
}

/** Inhalt eines Ordners oder Stapels. Gleicher Inhalt gilt als unverändert: eine Änderung anderswo baut die Zelle nicht neu auf. */
@androidx.compose.runtime.Immutable
data class Kids(val list: List<Item>) {
    companion object {
        val NONE = Kids(emptyList())
        /** Einmal je Änderung der Einträge statt einer Suche über alle Einträge in jeder Zelle. */
        fun of(items: List<Item>): Map<Long, Kids> = items.groupBy { it.container }.mapValues { Kids(it.value) }
    }
}

/** Ein Platz im Raster oder Dock: Symbol mit Gesten oder Widget. */
@Composable
private fun Cell(
    item: Item, kids: Kids, spec: IconSpec, labels: Boolean, state: HomeState, scope: CoroutineScope,
    w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp,
) {
    val s = Store.settings.value
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    // Nur die gezogene Zelle (und die, die wieder sichtbar wird) baut sich beim Anheben und Ablegen neu auf, nicht jede Zelle aller Seiten
    val hidden by remember(state, item.id) { derivedStateOf { state.drag?.item?.id == item.id } }
    if (item.isSearchBar) {
        // Höhe der Leiste folgt der Zelle, bleibt aber in einem bequemen Bereich; die Leiste sitzt mittig
        val bar = (h - 12.dp).coerceIn(36.dp, 60.dp)
        // Gesten an der ganzen Zelle: der Griffpunkt beim Ziehen zählt dann wie bei Widgets ab der Zellecke
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = if (hidden) 0f else 1f }.itemGestures(
                    key = item.id,
                    onTap = { state.openDrawer(scope, search = true) },
                    onLong = { b -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.menu = Menu(b, item = item) },
                    canDrag = { !Store.settings.value.lockLayout },
                    onDragStart = { p, grab, size -> state.menu = null; state.pointer.value = p; state.drag = Drag(item, grab, size, false) },
                    onDrag = { state.pointer.value = it },
                    onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled) },
                ).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Lang gedrückt (Menü offen): der Knopf darunter löst nicht zusätzlich aus
            SearchBarFace(SearchLook.of(s), Modifier, height = minOf(bar, s.searchHeight.dp)) { a ->
                if (state.menu == null && state.drag == null) searchBarButton(ctx, a, state, scope)
            }
        }
        return
    }
    if (item.kind == Kind.WIDGET) {
        val pad = (item.pad ?: s.widgetPad).dp
        val stack = remember(item, kids) { Layout.stack(listOf(item) + kids.list, item.id) }
        if (stack.size <= 1) {
            Box(Modifier.fillMaxSize().padding(pad)) {
                WidgetBox(item, (w - pad * 2).coerceAtLeast(1.dp), (h - pad * 2).coerceAtLeast(1.dp), hidden, { placeholderMenu(state, item, haptic) }) { state.setupWidget(item) }
            }
            return
        }
        // Stapel: ein Widget sichtbar, darunter Punkte (antippen = nächstes), auf Wunsch weiter von selbst
        val idx = (state.stackIndex[item.id] ?: 0).coerceIn(0, stack.size - 1)
        val shown = stack[idx]
        if (s.stackAuto > 0 && item.page == state.page) {
            val lifecycle = (ctx as? androidx.activity.ComponentActivity)?.lifecycle
            // idx: nach jedem Wechsel (auch Antippen der Punkte) beginnt die Wartezeit neu
            LaunchedEffect(item.id, stack.size, s.stackAuto, lifecycle, idx) {
                // Nur solange der Startbildschirm sichtbar ist (sonst kein Wecken im Hintergrund)
                lifecycle?.let { lc -> lc.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                    val period = s.stackAuto * 1000L
                    var wait = period
                    while (true) {
                        delay(wait)
                        // Eben ein Widget berührt (Liste gescrollt, gedrückt): erst eine volle Runde danach weiter, nie unter dem Finger
                        wait = period - (android.os.SystemClock.uptimeMillis() - Widgets.touchedAt)
                        if (wait > 0) continue
                        wait = period
                        if (state.drag == null && state.menu == null) state.stackIndex[item.id] = ((state.stackIndex[item.id] ?: 0) + 1) % stack.size
                    }
                } }
            }
        }
        val dots = 14.dp
        Column(Modifier.fillMaxSize().padding(pad)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                WidgetBox(shown, (w - pad * 2).coerceAtLeast(1.dp), (h - pad * 2 - dots).coerceAtLeast(1.dp), hidden, { placeholderMenu(state, item, haptic) }) { state.setupWidget(shown) }
            }
            Row(
                Modifier.fillMaxWidth().height(dots).graphicsLayer { alpha = if (hidden) 0f else 1f }
                    .semantics { role = androidx.compose.ui.semantics.Role.Button; contentDescription = t("Nächstes Widget, ${idx + 1} von ${stack.size}", "Next widget, ${idx + 1} of ${stack.size}") }
                    .clickable(interactionSource = null, indication = null) { state.stackIndex[item.id] = (idx + 1) % stack.size },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(stack.size) { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(if (i == idx) 6.dp else 5.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (i == idx) 0.95f else 0.45f)))
                }
            }
        }
        return
    }
    ItemFace(
        item, kids.list, spec, labels,
        Modifier.fillMaxSize().graphicsLayer { alpha = if (hidden) 0f else 1f }.itemGestures(
            key = item.id,
            onTap = { b -> openItem(ctx, state, item, b, scope) },
            onLong = { b ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                state.menu = Menu(b, item = item)
            },
            canDrag = { !Store.settings.value.lockLayout },
            onDragStart = { p, grab, size -> state.menu = null; state.pointer.value = p; state.drag = Drag(item, grab, size, false, spec) },
            onDrag = { state.pointer.value = it },
            onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled) },
            label = if (labels) null else itemLabel(item),
        ),
        badges = !item.inDock || s.badgeDock,
        cell = w.value,
    )
}

/** Dock: eine Reihe fester Plätze in einem der Designs (Glas, Fläche, schwebend, Leiste, Linie, ohne). */
@Composable
private fun Dock(state: HomeState, items: List<Item>, scope: CoroutineScope, pager: androidx.compose.foundation.pager.PagerState, side: Boolean) =
    androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides Store.settings.value.dockIcons, LocalOnLight provides lightGround(dockGround(Store.settings.value, isDark()))) {
        DockBody(state, items, scope, pager, side)
    }

/** Deckende Fläche des Docks („Fläche“, „Schwebend“); bei den durchscheinenden Stilen zählt das Hintergrundbild. */
internal fun dockGround(s: Settings, dark: Boolean): Color {
    val a = s.dockAlpha / 100f
    return when (s.dockStyle) {
        "solid" -> (if (dark) Color(0xFF151B30) else Color.White).copy(alpha = 0.35f + 0.65f * a)
        "float" -> (if (dark) Color(0xFF1C2340) else Color.White).copy(alpha = 0.5f + 0.5f * a)
        else -> Color.Transparent
    }
}

@Composable
private fun DockBody(state: HomeState, items: List<Item>, scope: CoroutineScope, pager: androidx.compose.foundation.pager.PagerState, side: Boolean) {
    val s = Store.settings.value
    val kids = remember(items) { Kids.of(items) }
    val density = LocalDensity.current
    val style = s.dockStyle
    val a = s.dockAlpha / 100f
    val dark = isDark()
    val outer = when (style) {
        "bar" -> if (side) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()
        "float" -> if (side) Modifier.fillMaxHeight().padding(horizontal = 10.dp, vertical = 22.dp) else Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)
        else -> if (side) Modifier.fillMaxHeight().padding(horizontal = 8.dp, vertical = 10.dp) else Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
    }
    val win = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    // Auf Tablets nur wenig größer als die Symbole im Raster (quer sind dessen Zeilen niedrig)
    val cap = iconCap(minOf(win.width, win.height) / density.density).let { if (it > 64f && state.gridIcon > 0f) minOf(it, state.gridIcon * 115f / s.iconScale).coerceAtLeast(48f) else it }
    BoxWithConstraints(outer, contentAlignment = Alignment.TopCenter) {
        // Auf Tablets nur so breit, wie die Plätze brauchen, und mittig; sonst lägen sie weit auseinander
        val dockW = if (side) maxWidth else minOf(maxWidth, (cap * 1.9f * s.dockSlots).dp.coerceAtLeast(480.dp))
        // Ein Platz: hochkant so breit wie eine Spalte, an der Seite so hoch wie eine Zeile
        val slot = if (side) maxHeight / s.dockSlots else dockW / s.dockSlots
        val nameScale = labelFontScale(if (side) 76f else slot.value, s.labelSize, density.fontScale)
        val rows = s.dockRows
        val grid = state.gridIcon
        // Platz für Namen wie im Raster (wächst mit Namensgröße und Systemschrift), sonst würden sie im Dock abgeschnitten
        val reserve = if (s.dockLabels) labelReserve(s.labelSize, nameScale) else 0f
        val spec = remember(slot, side, grid, cap, s.dockIconScale, s.drawerCols, s.drawerStyle, s.iconScale, s.dockLabels, reserve) {
            if (side) {
                // So groß wie die Symbole im Raster, aber nie größer als der Platz
                val base = if (grid > 0f) grid * 100f / s.iconScale else minOf(slot.value * 0.64f, 56f)
                val room = (slot.value - reserve) * 0.82f
                val dp = (base * s.dockIconScale / 100f).coerceAtMost(room).coerceIn(24f, 96f)
                IconSpec(dp.dp, (dp * density.density).roundToInt())
            } else iconSpec(slot.value, cap / 0.8f, false, s.copy(iconScale = s.dockIconScale), density.density, maxWidth.value, cap = cap)
        }
        val rowH = spec.dp + if (s.dockLabels) (reserve + 12f).dp else 18.dp
        // An der Seite: Breite einer Spalte (mit Namen breit genug für eine kurze Beschriftung)
        val colW = maxOf(spec.dp + 24.dp, if (s.dockLabels) 76.dp else 0.dp)
        val h = rowH * rows + 6.dp
        val shape = when (style) { "bar" -> RoundedCornerShape(0.dp); "float" -> RoundedCornerShape(32.dp); else -> RoundedCornerShape(28.dp) }
        val bg = when (style) {
            "glass" -> Modifier.clip(shape).background(Color.White.copy(alpha = 0.4f * a))
            "solid" -> Modifier.clip(shape).background(dockGround(s, dark))
            "float" -> Modifier.shadow(10.dp, shape).clip(shape).background(dockGround(s, dark))
            "bar" -> Modifier.background(Color.Black.copy(alpha = 0.6f * a))
            "line" -> Modifier.drawBehind {
                // Feste Helligkeit: die Deckkraft ist bei „Linie“ ausgeblendet, sie darf hier nicht unsichtbar mitwirken
                val c = Color.White.copy(alpha = 0.45f)
                if (side) drawLine(c, Offset(0f, 24.dp.toPx()), Offset(0f, size.height - 24.dp.toPx()), 1.dp.toPx())
                else drawLine(c, Offset(24.dp.toPx(), 0f), Offset(size.width - 24.dp.toPx(), 0f), 1.dp.toPx())
            }
            else -> Modifier
        }
        val dockPages = s.dockPages
        LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { state.dockPage = it } }
        LaunchedEffect(dockPages) { if (pager.currentPage >= dockPages) pager.scrollToPage(0) }
        // Beim Ziehen eines Symbols am Rand des Docks verweilen: Dock-Seite wechseln
        val dragging = state.drag != null
        if (dockPages > 1) LaunchedEffect(dragging) {
            if (!dragging) return@LaunchedEffect
            var since = 0L
            try { while (true) {
                delay(80)
                val p = state.pointer.value
                val dir = dockEdge(state.geo.dock, side, dockWide(style), p)
                if (dir == 0) { since = 0; continue }
                val now = System.currentTimeMillis()
                if (since == 0L) since = now
                if (now - since > 600) {
                    val to = pager.currentPage + dir
                    if (to in 0 until dockPages) pager.animateScrollToPage(to)
                    since = 0
                }
            } } finally {
                // Wie beim Startbildschirm: losgelassen mitten im Umblättern, nicht zwischen zwei Seiten stehen bleiben
                if (pager.currentPageOffsetFraction != 0f) scope.launch { pager.animateScrollToPage(pager.currentPage) }
            }
        }
        if (side) Row(verticalAlignment = Alignment.CenterVertically) {
            if (dockPages > 1) Column(Modifier.padding(end = 4.dp)) {
                repeat(dockPages) { i ->
                    Box(Modifier.padding(vertical = 3.dp).size(5.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (i == pager.currentPage) 0.9f else 0.4f)))
                }
            }
            Box(Modifier.fillMaxHeight().width(colW * rows + 6.dp).then(bg).onGloballyPositioned { state.geo.dock = it.boundsInRoot() }) {
                VerticalPager(pager, userScrollEnabled = dockPages > 1, beyondViewportPageCount = dockPages - 1, modifier = Modifier.fillMaxSize()) { pg ->
                    Row(Modifier.fillMaxSize().padding(horizontal = 3.dp)) {
                        for (r in 0 until rows) Column(Modifier.width(colW).fillMaxHeight()) {
                            for (col in 0 until s.dockSlots) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Layout.dockAt(items, pg * s.dockPerPage + r * s.dockSlots + col)?.let { item ->
                                    key(item.id) { Cell(item, kids[item.id] ?: Kids.NONE, spec, s.dockLabels, state, scope, colW, slot) }
                                }
                            }
                        }
                    }
                }
            }
        } else Column {
            // „Leiste“ und „Linie“ reichen von Rand zu Rand, ihre Plätze stehen trotzdem mittig
            val wide = dockWide(style)
            Box(Modifier.width(if (wide) this@BoxWithConstraints.maxWidth else dockW).height(h).then(bg), contentAlignment = Alignment.Center) {
            Box(Modifier.width(dockW).fillMaxHeight().onGloballyPositioned { state.geo.dock = it.boundsInRoot() }) {
                HorizontalPager(pager, userScrollEnabled = dockPages > 1, beyondViewportPageCount = dockPages - 1, modifier = Modifier.fillMaxSize()) { pg ->
                    Column(Modifier.fillMaxSize().padding(vertical = 3.dp)) {
                        for (r in 0 until rows) Row(Modifier.fillMaxWidth().height(rowH), verticalAlignment = Alignment.CenterVertically) {
                            for (col in 0 until s.dockSlots) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                Layout.dockAt(items, pg * s.dockPerPage + r * s.dockSlots + col)?.let { item ->
                                    key(item.id) { Cell(item, kids[item.id] ?: Kids.NONE, spec, s.dockLabels, state, scope, slot, rowH) }
                                }
                            }
                        }
                    }
                }
            }
            }
            if (dockPages > 1) Row(Modifier.width(dockW).padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                repeat(dockPages) { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(5.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (i == pager.currentPage) 0.9f else 0.4f)))
                }
            }
        }
    }
}

/** Liest die Pager-Position nur beim Zeichnen. */
@Composable
private fun PageIndicator(style: String, pages: Int, pager: androidx.compose.foundation.pager.PagerState, loop: Boolean) {
    fun real() = if (loop) pager.currentPage % pages else pager.currentPage
    when (style) {
        "dots" -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
            val current = real()
            repeat(pages) { i ->
                Box(Modifier.padding(horizontal = 3.dp).size(if (i == current) 7.dp else 6.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (i == current) 0.95f else 0.45f)))
            }
        }
        "line" -> Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = (pages * 22).coerceAtMost(220).dp, height = 3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))
                .drawBehind {
                    val seg = size.width / pages
                    // Endlos: zwischen letzter und erster Seite gleichmäßig zurück statt stehen und springen (wie das Hintergrundbild)
                    val pos = if (pages <= 1) 0f else wallX(real() + pager.currentPageOffsetFraction, pages, loop) * (pages - 1)
                    drawRoundRect(Color.White.copy(alpha = 0.95f), Offset(pos * seg, 0f), androidx.compose.ui.geometry.Size(seg, size.height),
                        androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                })
        }
        "number" -> Text("${real() + 1} / $pages", style = homeLabelStyle(), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
        else -> Unit
    }
}

/** Suchleiste auf dem Startbildschirm: öffnet die Schublade mit der Suche, rechts der Assistent. */
@Composable
private fun SearchBar(state: HomeState, scope: CoroutineScope, modifier: Modifier) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    SearchBarFace(SearchLook.of(s), modifier, height = s.searchHeight.dp, onClick = { state.openDrawer(scope, search = true) }) { a ->
        searchBarButton(ctx, a, state, scope)
    }
}

/** Knopf der Suchleiste: der Filter öffnet die Suche samt Auswahl, worin gesucht wird; alles andere ist eine Aktion. */
private fun searchBarButton(ctx: Context, a: String, state: HomeState, scope: CoroutineScope) {
    if (a != Action.FILTER) { Actions.run(ctx, a, state.ui(scope)); return }
    state.scopeFromHome = true
    state.openDrawer(scope, search = true)
    state.scopeAsk++
}

/** Alles, was das Aussehen der Suchleiste bestimmt (Einstellungen oder Vorschau). */
data class SearchLook(
    val style: String, val shape: String, val buttons: List<String>, val web: Boolean,
    val alpha: Int = 100, val hint: Boolean = true, val icon: Boolean = true, val date: String = "off", val tint: String = "auto",
    val icons: Map<String, String> = emptyMap(),
) {
    companion object {
        fun of(s: Settings) = SearchLook(s.searchStyle, s.searchShape, s.searchButtons, s.searchWeb, s.searchAlpha, s.searchHint, s.searchIcon, s.searchDate, s.searchTint, s.buttonIcons)
    }
}

/** Zeichen eines Knopfs der Suchleiste: das eigene, sonst das Bild der App (null) oder das der Aktion. */
fun buttonGlyph(b: String, icons: Map<String, String>): ImageVector? = icons[b]?.let(Glyphs::vector) ?: if (b.startsWith(Action.APP) || b.startsWith(Action.SHORTCUT)) null else Actions.icon(b)

/** Knopf-Inhalt: eigenes oder Aktions-Zeichen in [tint], bei Apps ohne eigenes Zeichen das App-Symbol. */
@Composable
fun SearchButtonFace(b: String, icons: Map<String, String>, tint: Color, size: Dp, label: String? = Actions.label(b)) {
    val glyph = buttonGlyph(b, icons)
    if (glyph != null) { Icon(glyph, label, tint = tint, modifier = Modifier.size(size)); return }
    // Gesperrt verrät auch das Symbol nichts, wie der Name
    if (Actions.concealed(b)) { Icon(Actions.icon(b), label, tint = tint, modifier = Modifier.size(size)); return }
    val app = Apps.list.value.firstOrNull { it.key == b.removePrefix(Action.APP) }
    val px = with(LocalDensity.current) { (size * 1.1f).roundToPx() }
    val sc = Action.parseShortcut(b)
    val img = if (sc != null) shortcutIcon(sc.first, sc.second, sc.third, px) else app?.let { appIcon(it.pkg, it.cls, it.serial, px) }
    if (img != null) Image(img.bitmap, label, Modifier.size(size * 1.1f))
    else Icon(Actions.icon(b), label, tint = tint, modifier = Modifier.size(size))
}

/**
 * Steigt, wenn sich das Datum geändert haben kann: Tageswechsel, Uhrzeit oder Zeitzone (Empfänger der HomeActivity, nur solange sie
 * sichtbar ist) und jede Rückkehr. Kein eigener Empfänger, der auch im Hintergrund bei jedem Einschalten des Bildschirms weckt.
 */
val dayTick = androidx.compose.runtime.mutableIntStateOf(0)

/** Heutiges Datum, kurz („So., 21. Dez.“). */
@Composable
private fun todayText(): String {
    fun now() = java.text.SimpleDateFormat(t("EE, d. MMM", "EEE, MMM d"), java.util.Locale.getDefault()).format(java.util.Date())
    val tick = dayTick.intValue
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    return remember(tick, conf) { now() }
}

/** Aussehen der Suchleiste; auch für die Vorschau in den Einstellungen. */
@Composable
fun SearchBarFace(
    look: SearchLook, modifier: Modifier, height: Dp = 48.dp,
    onClick: (() -> Unit)? = null,
    /** false in der kleinen Stil-Vorschau: dort zählt das Aussehen, nicht der Platz für Text. */
    fit: Boolean = true,
    onButton: ((String) -> Unit)? = null,
) {
    val style = look.style
    var (bg, fg, icon) = when (style) {
        "dark" -> Triple(Color(0xFF17181B).copy(alpha = 0.88f), Color(0xFFD9DBE3), Color(0xFF9DB0F0))
        "glass" -> Triple(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.92f), Color.White)
        "outline", "clear" -> Triple(Color.Transparent, Color.White.copy(alpha = 0.95f), Color.White)
        "accent" -> Triple(Accent.copy(alpha = 0.92f), Color.White.copy(alpha = 0.95f), Color.White)
        "black" -> Triple(Color.Black.copy(alpha = 0.9f), Color(0xFFE4E6EC), Color.White)
        else -> Triple(Color.White.copy(alpha = 0.92f), Color(0xFF5A6378), Color(0xFF4A68C9))
    }
    // Schriftfarbe gleich der Fläche wäre unsichtbar: dann bleibt die passende Farbe des Stils
    val clash = (look.tint == "accent" && style == "accent") || (look.tint == "white" && style == "light") || (look.tint == "dark" && style in setOf("dark", "black"))
    if (!clash) when (look.tint) {
        "white" -> { fg = Color.White.copy(alpha = 0.95f); icon = Color.White }
        "dark" -> { fg = Color(0xFF2A2F3A); icon = Color(0xFF2A2F3A) }
        "accent" -> { fg = Accent; icon = Accent }
    }
    val k = look.alpha / 100f
    bg = bg.copy(alpha = bg.alpha * k)
    val sh = barShape(look.shape)
    val edge = when (style) { "glass" -> Color.White.copy(alpha = 0.32f * k); "outline" -> Color.White.copy(alpha = 0.85f); else -> Color.Transparent }
    // Ohne Fläche braucht die Schrift einen Schatten, sonst geht sie auf hellen Bildern unter
    val shadow = if (style == "clear") Shadow(Color(0xAA000000), Offset(0f, 1.5f), 4f) else null
    val textStyle = TextStyle(color = fg, fontSize = (height.value * 0.31f).sp, shadow = shadow)
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
    // Schmale Leiste: hintere Knöpfe weglassen statt sie auf null zu quetschen (Platz für Ränder, Lupe und etwas Text bleibt)
    val room = maxWidth - height * 2 / 3 - (if (look.icon) height * 0.46f + height / 4 else 0.dp) - (if (look.date != "off") 64.dp else 0.dp) - 32.dp
    val buttons = if (!fit) look.buttons else look.buttons.take((room / (height * 0.8f)).toInt().coerceIn(0, look.buttons.size))
    Row(
        Modifier.fillMaxSize().clip(sh).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .background(bg).border(if (style == "outline") 1.5.dp else 1.dp, edge, sh).padding(horizontal = height / 3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (look.icon) Icon(Ic.Search, null, tint = icon, modifier = Modifier.padding(end = height / 4).size(height * 0.46f))
        if (look.date == "start") Text(todayText(), style = textStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, modifier = Modifier.padding(end = height / 4))
        // Mit mehreren Knöpfen bleibt wenig Platz: kurzer Text statt eines mitten im Wort abgeschnittenen
        val hint = when {
            !look.hint -> ""
            buttons.size >= 2 || look.date != "off" -> t("Suchen", "Search")
            look.web -> t("Apps und Web durchsuchen", "Search apps and web")
            else -> t("Apps durchsuchen", "Search apps")
        }
        // Ohne Hinweistext hätte die Leiste für Bildschirmleser keinen Namen (die Vorschauen ohne Knöpfe brauchen keinen)
        Text(hint, style = textStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { if (hint.isEmpty() && onButton != null) contentDescription = t("Suchen", "Search") })
        if (look.date == "end") Text(todayText(), style = textStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, modifier = Modifier.padding(start = height / 4))
        for (b in buttons) {
            // Ganze Höhe als Trefferfläche, das Zeichen bleibt klein
            // Das Aufsetzen nicht abfangen: so lässt sich die Leiste auch hier lange drücken und ziehen
            val tap = Modifier.size(height * 0.8f, height).let { m ->
                if (onButton == null) m else m.pointerInput(b) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val up = waitForUpOrCancellation()
                        // Kurz angetippt: Knopf; lange gedrückt gehört der Leiste (Menü, Ziehen)
                        // Verbraucht: sonst zählt die Leiste darunter dasselbe Loslassen als eigenes Antippen
                        if (up != null && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) { up.consume(); onButton(b) }
                    }
                }
            }
            // Eigener Knopf für Bildschirmleser, sonst ginge er im Element der Leiste auf und öffnete nur die Suche
            val a11y = if (onButton == null) Modifier else Modifier.semantics(mergeDescendants = true) {
                role = androidx.compose.ui.semantics.Role.Button; onClick { onButton(b); true }
            }
            Box(tap.then(a11y), contentAlignment = Alignment.Center) {
                androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides lightGround(bg)) { SearchButtonFace(b, look.icons, fg, height * 0.46f) }
            }
        }
    }
    }
}

/** Abdunkeln und Verläufe hinter Statusleiste und Dock (bessere Lesbarkeit auf hellen Hintergründen). */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.WallpaperShade(s: Settings) {
    if (s.dim > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = s.dim / 100f)))
    if (s.scrimTop) Box(Modifier.fillMaxWidth().height(160.dp).align(Alignment.TopCenter)
        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent))))
    if (s.scrimBottom) Box(Modifier.fillMaxWidth().height(240.dp).align(Alignment.BottomCenter)
        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))))
    if (s.navShade) {
        // Die Knöpfe sind dabei immer weiß: auch eine seitliche Leiste (quer, drei Knöpfe) bekommt ihren Schatten
        val d = androidx.compose.ui.platform.LocalDensity.current
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        val bars = WindowInsets.navigationBars
        val nav = with(d) { bars.getBottom(this).toDp() }
        val left = with(d) { bars.getLeft(this, dir).toDp() }
        val right = with(d) { bars.getRight(this, dir).toDp() }
        if (nav > 0.dp) Box(Modifier.fillMaxWidth().height(nav + 28.dp).align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)))))
        if (left > 0.dp) Box(Modifier.fillMaxHeight().width(left + 28.dp).align(Alignment.CenterStart)
            .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent))))
        if (right > 0.dp) Box(Modifier.fillMaxHeight().width(right + 28.dp).align(Alignment.CenterEnd)
            .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)))))
    }
}

/** Übergänge beim Blättern; [page] ist die Seite dieses Inhalts. Alles nur in der Grafikebene (kein Neuaufbau je Bild). */
fun Modifier.pageTransition(pager: androidx.compose.foundation.pager.PagerState, page: Int, style: String): Modifier =
    if (style == "slide") this else graphicsLayer {
        val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
        val a = abs(off).coerceAtMost(1f)
        // Nur Seiten, die gerade ins Bild gleiten, an Ort und Stelle halten; weiter entfernte bleiben, wo der Pager sie hinlegt
        val shift = pageShift(off)
        when (style) {
            "zoom" -> { scaleX = 1f - 0.18f * a; scaleY = scaleX; alpha = 1f - 0.6f * a }
            "fade" -> if (shift != 0f) { translationX = shift * size.width; alpha = 1f - a }
            "depth" -> if (shift > 0f) { translationX = shift * size.width; scaleX = 1f - 0.25f * a; scaleY = scaleX; alpha = 1f - a }
            "stack" -> if (shift > 0f) { translationX = shift * size.width; scaleX = 1f - 0.08f * a; scaleY = scaleX; alpha = 1f - 0.5f * a }
            "cube" -> {
                cameraDistance = 12f * density
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (off > 0f) 1f else 0f, 0.5f)
                rotationY = -90f * off.coerceIn(-1f, 1f)
            }
        }
    }

/** Versatz einer Seite beim Übergang: nur solange sie weniger als eine Seite entfernt ist, sonst lägen Nachbarn im Ruhezustand über der aktuellen. */
internal fun pageShift(off: Float): Float = if (abs(off) < 1f) off else 0f

/** Größe in Rasterzellen, die ein gezogener Eintrag auf dem Startbildschirm belegt. */
fun dropSpan(item: Item, s: Settings): Pair<Int, Int> = if (item.kind == Kind.WIDGET) item.w to item.h else s.unit to s.unit

/** „Leiste“ und „Linie“ reichen sichtbar bis zum Rand, auch wenn ihre Plätze schmal in der Mitte stehen. */
internal fun dockWide(style: String) = style == "bar" || style == "line"

/** Finger am Rand des Docks: -1 vorige Dock-Seite, 1 nächste, 0 keine. */
internal fun dockEdge(g: androidx.compose.ui.geometry.Rect, side: Boolean, wide: Boolean, p: Offset): Int = when {
    if (wide && !side) p.y < g.top || p.y >= g.bottom else !g.contains(p) -> 0
    side && p.y < g.top + g.height * 0.08f -> -1
    side && p.y > g.bottom - g.height * 0.08f -> 1
    !side && p.x < g.left + g.width * 0.08f -> -1
    !side && p.x > g.right - g.width * 0.08f -> 1
    else -> 0
}

/** Ziel unter dem Finger: Dock-Platz oder Rasterzelle der aktuellen Seite; null = außerhalb. */
fun targetAt(state: HomeState, p: Offset, d: Drag, s: Settings): Target? {
    val g = state.geo
    // Auf Tablets steht das Dock schmal in der Mitte: weit daneben ist nichts. „Leiste“ und „Linie“ reichen sichtbar bis zum Rand.
    val near = dockWide(s.dockStyle) || (g.dock.width / s.dockSlots / 2).let { p.x >= g.dock.left - it && p.x <= g.dock.right + it }
    val inDock = if (g.dockSide) p.x >= g.dock.left - 8 && p.x <= g.dock.right + 24 else near && p.y >= g.dock.top - 8 && p.y <= g.dock.bottom + 24
    if (s.dock && d.item.kind != Kind.WIDGET && inDock && g.dock.width > 0) {
        val (c, r) = dockCell(g, s, p)
        val col = c.coerceIn(0, s.dockSlots - 1)
        val row = r.coerceIn(0, s.dockRows - 1)
        val slot = state.dockPage.coerceIn(0, s.dockPages - 1) * s.dockPerPage + row * s.dockSlots + col
        return Target.Dock(slot)
    }
    if (p.y < g.grid.top || p.y > g.grid.bottom) return null
    val page = state.page
    val (w, h) = dropSpan(d.item, s)
    // Symbole: die Zelle unter dem Finger; Größeres: von der Mitte des gezogenen Bildes aus auf die nächste Zelle gerundet
    // (nicht von seiner Ecke: aus Ordner, Dock oder Übersicht ist es anders groß als der Platz, das Symbol sitzt darin mittig)
    val x = if (w == 1 && h == 1) floor((p.x - g.grid.left) / g.cellW).toInt() else ((p.x - d.grab.x + d.size.width / 2f - g.grid.left) / g.cellW - w / 2f).roundToInt()
    val y = if (w == 1 && h == 1) floor((p.y - g.grid.top) / g.cellH).toInt() else ((p.y - d.grab.y + d.size.height / 2f - g.grid.top) / g.cellH - h / 2f).roundToInt()
    val gr = s.grid
    return Target.Cell(page, x.coerceIn(0, gr.cols - w.coerceAtMost(gr.cols)), y.coerceIn(0, gr.rows - h.coerceAtMost(gr.rows)))
}

/** Gibt es für [d] die Leiste oben (sonst ist dort ganz normal Startbildschirm)? Billig, ohne PackageManager. */
private fun hasBar(d: Drag?) = d != null && (!d.fromDrawer || d.item.kind == Kind.APP)

private fun barActions(d: Drag): List<String> = buildList {
    if (!d.fromDrawer) add("remove")
    if (d.item.kind == Kind.APP) {
        add("info")
        if (!Apps.isSystem(d.item.pkg, d.item.user)) add("uninstall")
    }
}

fun drop(state: HomeState, scope: CoroutineScope, ctx: Context, cancelled: Boolean) {
    val d = state.drag ?: return
    state.drag = null
    val fromFolder = d.item.inFolder
    if (cancelled) return
    val s = Store.settings.value
    val p = state.pointer.value
    // Im offenen Ordner losgelassen (nicht auf der Ablage-Leiste): nur umsortieren, der Ordner bleibt offen
    val kids = if (fromFolder && state.folder == d.item.container) Layout.children(Store.items.value, d.item.container) else emptyList()
    if (kids.isNotEmpty() && !(hasBar(d) && p.y < state.geo.barHit) && FolderDrop.inside(p, kids.size, state.geo.width)) {
        Store.edit { Layout.reorder(it, d.item.container, d.item.id, FolderDrop.index(p, kids.size)) }
        return
    }
    if (hasBar(d) && p.y < state.geo.barHit) {
        val acts = barActions(d)
        if (acts.isEmpty()) return
        when (acts[(p.x / state.geo.width * acts.size).toInt().coerceIn(0, acts.size - 1)]) {
            "remove" -> {
                // Bei einem Stapel nur das sichtbare Widget (der ganze Stapel geht über das Menü)
                val stack = if (d.item.kind == Kind.WIDGET) Layout.stack(Store.items.value, d.item.id) else emptyList()
                if (stack.size > 1) {
                    val shown = stack[(state.stackIndex[d.item.id] ?: 0).coerceIn(0, stack.size - 1)]
                    Store.edit { Layout.removeFromStack(it, d.item.id, shown.id) }
                    if (shown.widget >= 0) Widgets.delete(shown.widget)
                    state.stackIndex.remove(d.item.id)
                    Store.items.value.firstOrNull { it.kind == Kind.WIDGET && it.onDesktop && it.page == d.item.page && it.x == d.item.x && it.y == d.item.y }
                        ?.let { state.stackIndex.remove(it.id) }
                } else if (d.item.kind == Kind.FOLDER && Layout.children(Store.items.value, d.item.id).isNotEmpty()) state.removeAsk = d.item
                else removeItem(d.item)
            }
            "info" -> Apps.details(ctx, d.item.pkg, d.item.cls, d.item.user)
            "uninstall" -> Apps.uninstall(ctx, d.item.pkg, d.item.user)
        }
        return
    }
    val target = targetAt(state, p, d, s) ?: return
    // Aus Übersicht oder Menü, die App ist inzwischen weg (deinstalliert, Profil entfernt): kein totes Symbol ablegen
    if (d.fromDrawer && d.item.pkg.isNotEmpty() && Apps.list.value.none { it.pkg == d.item.pkg && it.serial == d.item.user }) return
    // Während des Ziehens aktualisiert (neue Start-Aktivität) oder entfernt: der jetzige Eintrag zählt, nicht der beim Anheben
    val moving = if (d.fromDrawer) d.item.copy(id = Layout.nextId(Store.items.value)) else Store.items.value.firstOrNull { it.id == d.item.id } ?: return
    var full = false
    Store.edit { tidyPages(Layout.drop(it, moving, target, s.grid, s.dockCapacity, s.dockPerPage, s.dockSlots) { full = true }) }
    // Kein Platz: sagen, statt stumm nichts zu tun; ein offener Ordner bleibt offen (die App liegt ja noch darin)
    if (full) { Apps.toast(ctx, t("Kein Platz", "No room")); return }
    if (fromFolder) state.folder = null
    // Nach dem Aufräumen der Seiten dorthin blättern, wo der Eintrag jetzt liegt
    // Liegt er in einem (eben angelegten) Ordner: dorthin, wo der Ordner liegt
    val now = Store.items.value
    val placed = now.firstOrNull { it.id == moving.id }?.let { p -> if (p.onDesktop || p.inDock) p else now.firstOrNull { it.id == p.container } ?: p }
    val page = placed?.takeIf { it.onDesktop }?.page
    if (page != null) state.goTo(scope, page, animate = false)
}

@Composable
private fun DropBar(state: HomeState) {
    val d = state.drag ?: return
    val acts = barActions(d)
    if (acts.isEmpty()) return
    val hover by remember(acts.size) {
        derivedStateOf {
            val p = state.pointer.value
            if (p.y < state.geo.barHit) (p.x / state.geo.width * acts.size).toInt().coerceIn(0, acts.size - 1) else -1
        }
    }
    Row(
        // Auch unter der Kameraaussparung frei, wenn die Statusleiste ausgeblendet ist (wie alle anderen Ränder)
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.35f)).windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Top)).height(64.dp)
            .onGloballyPositioned { state.geo.barBottom = it.boundsInRoot().bottom },
    ) {
        acts.forEachIndexed { i, a ->
            val over = hover == i
            Row(
                Modifier.weight(1f).fillMaxSize().background(if (over) (if (a == "info") Sky else Coral).copy(alpha = 0.55f) else Color.Transparent),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(when (a) { "remove" -> Ic.Close; "info" -> Ic.Info; else -> Ic.Trash }, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text(
                    when (a) { "remove" -> t("Entfernen", "Remove"); "info" -> t("App-Info", "App info"); else -> t("Deinstallieren", "Uninstall") },
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

/** Zeigt, wohin der Eintrag fällt: Rahmen um die Zielzelle(n) bzw. den Dock-Platz. */
@Composable
private fun DropHighlight(state: HomeState, s: Settings) {
    val d = state.drag ?: return
    val target by remember(d, s) {
        derivedStateOf {
            val p = state.pointer.value
            // Über dem offenen Ordner wird nur umsortiert: kein Ziel auf dem Startbildschirm darunter
            val inFolder = d.item.inFolder && state.folder == d.item.container &&
                FolderDrop.inside(p, Layout.children(Store.items.value, d.item.container).size, state.geo.width)
            if (inFolder || (hasBar(d) && p.y < state.geo.barHit)) null else targetAt(state, p, d, s)
        }
    }
    val g = state.geo
    val density = LocalDensity.current
    val r = when (val t = target) {
        is Target.Cell -> {
            val (w, h) = dropSpan(d.item, s)
            Rect(g.grid.left + t.x * g.cellW, g.grid.top + t.y * g.cellH, g.grid.left + (t.x + w) * g.cellW, g.grid.top + (t.y + h) * g.cellH)
        }
        is Target.Dock -> dockSlotRect(g, s, t.slot)
        null -> return
    }
    with(density) {
        Box(
            Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.size(r.width.toDp(), r.height.toDp()).padding(4.dp)
                .clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.14f))
                .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(18.dp)),
        )
    }
}

/** Das gezogene Symbol folgt dem Finger. */
@Composable
private fun Ghost(state: HomeState, items: List<Item>) {
    val d = state.drag ?: return
    val density = LocalDensity.current
    val s = Store.settings.value
    with(density) {
        Box(
            Modifier.offset { (state.pointer.value - d.grab).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .size(d.size.width.toDp(), d.size.height.toDp()).graphicsLayer { scaleX = 1.08f; scaleY = 1.08f },
        ) {
            if (d.item.kind == Kind.WIDGET) {
                Box(Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.25f))
                    .border(1.5.dp, Color.White, RoundedCornerShape(20.dp)))
            } else {
                // Behält beim Ziehen seine Größe aus Dock oder Ordner und passt sich erst beim Ablegen an
                val spec = d.icon ?: remember(d.size, s.iconScale) {
                    val g = state.geo
                    iconSpec(g.cellW * g.unit / density.density, g.cellH * g.unit / density.density, g.labels, s, density.density, g.grid.width / density.density,
                        labelFontScale(g.cellW * g.unit / density.density, s.labelSize, density.fontScale), iconCap(minOf(g.width, g.height) / density.density))
                }
                // Stil und Marken wie an der Stelle, von der es kommt (Dock, Ordner): sonst wechselt das Symbol beim Ziehen sein Aussehen
                androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides areaStyle(d.item, items, s)) {
                    ItemFace(d.item, items, spec, label = false, modifier = Modifier.fillMaxSize(), badges = !d.item.inDock || s.badgeDock)
                }
            }
        }
    }
}

/** Blätterrichtung, wenn der Finger beim Ziehen am Rand des Rasters verweilt; 0 = nicht blättern (Leiste oben, unter dem Raster, über dem seitlichen Dock). */
internal fun edgeDir(g: Geometry, p: Offset, bar: Boolean): Int = when {
    (bar && p.y < g.barHit) || p.y > g.grid.bottom || (g.dockSide && p.x > g.grid.right) -> 0
    p.x < g.grid.left + g.width * 0.06f -> -1
    p.x > g.grid.right - g.width * 0.06f -> 1
    else -> 0
}

/** Fläche eines Dock-Platzes (Fensterkoordinaten); an der Seite sind die Achsen getauscht: Plätze untereinander, Reihen nebeneinander. */
internal fun dockSlotRect(g: Geometry, s: Settings, slot: Int): Rect {
    val c = slot % s.dockSlots
    val r = (slot % s.dockPerPage) / s.dockSlots
    val (x, y) = if (g.dockSide) r to c else c to r
    val sw = g.dock.width / if (g.dockSide) s.dockRows else s.dockSlots
    val sh = g.dock.height / if (g.dockSide) s.dockSlots else s.dockRows
    return Rect(g.dock.left + x * sw, g.dock.top + y * sh, g.dock.left + (x + 1) * sw, g.dock.top + (y + 1) * sh)
}

/** Wo [item] gerade liegt (Rasterzellen der aktuellen Seite oder Dock-Platz); null = nicht sichtbar. */
internal fun itemRect(g: Geometry, s: Settings, item: Item): Rect? = when {
    item.inDock -> if (s.dock && g.dock.width > 0) dockSlotRect(g, s, item.x) else null
    item.onDesktop -> Rect(g.grid.left + item.x * g.cellW, g.grid.top + item.y * g.cellH, g.grid.left + (item.x + item.w) * g.cellW, g.grid.top + (item.y + item.h) * g.cellH)
    else -> null
}

/** Dock-Platz unter [p] als (Platz in der Reihe, Reihe); beim Dock an der Seite sind die Achsen getauscht. */
internal fun dockCell(g: Geometry, s: Settings, p: Offset): Pair<Int, Int> {
    val d = g.dock
    return if (g.dockSide) floor((p.y - d.top) / (d.height / s.dockSlots)).toInt() to floor((p.x - d.left) / (d.width / s.dockRows)).toInt()
    else floor((p.x - d.left) / (d.width / s.dockSlots)).toInt() to floor((p.y - d.top) / (d.height / s.dockRows)).toInt()
}

/** Eintrag unter einem Punkt (Fenster-Koordinaten): Rasterzelle der aktuellen Seite oder Dock-Platz. */
fun itemAt(state: HomeState, p: Offset): Item? {
    val g = state.geo
    val s = Store.settings.value
    val items = Store.items.value
    if (s.dock && g.dock.contains(p) && g.dock.width > 0) {
        val (col, row) = dockCell(g, s, p)
        return Layout.dockAt(items, state.dockPage.coerceIn(0, s.dockPages - 1) * s.dockPerPage + row * s.dockSlots + col)
    }
    if (!g.grid.contains(p)) return null
    return Layout.at(items, state.page, ((p.x - g.grid.left) / g.cellW).toInt(), ((p.y - g.grid.top) / g.cellH).toInt())
}

/**
 * Während „Größe ändern“: Dock und Suchleisten liegen außerhalb des Rasters, wo der Rahmen Tipps abfängt.
 * Ein Tipp dort schließt den Rahmen, statt eine App zu starten oder ein Menü über dem Rahmen zu öffnen.
 */
@Composable
private fun ResizeGuard(state: HomeState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        content()
        if (state.resize != null) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { state.resize = null } })
    }
}

/** Wischen nach oben/unten und zwei Finger; was Seitenwechsel, Symbole oder Widgets verbrauchen, bleibt bei ihnen. Die Schublade folgt dem Finger. */
private fun Modifier.homeGestures(state: HomeState, scope: CoroutineScope, ctx: Context): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // Fährt die Übersicht gerade zu: sofort zu, die neue Geste gilt (sonst ginge ein schnelles Wischen danach verloren)
        state.stopClosing()
        if (state.busy) return@awaitEachGesture
        val s = Store.settings.value
        val slop = viewConfiguration.touchSlop
        var total = Offset.Zero
        var claimed = false
        var up = false
        var pinch0 = 0f
        var center0 = Offset.Zero
        // Zwei Finger: zuletzt erkannte Geste, ausgeführt erst beim Loslassen (eine gestartete App bekommt dann sofort den Fokus)
        var multi: String? = null
        var own: String? = null
        var ownItem: Item? = null
        var cancelled = false
        val tracker = VelocityTracker()
        while (true) {
            val ev = awaitPointerEvent()
            val pressed = ev.changes.filter { it.pressed }
            // Vom System abgebrochen (Anruf, Bildschirm aus): kommt als schon verbrauchtes Loslassen; dann nichts auslösen
            if (pressed.isEmpty()) { cancelled = ev.changes.all { it.isConsumed }; break }
            // Hat inzwischen etwas anderes übernommen (Menü nach langem Druck, Ziehen eines Symbols), gilt keine Geste des Startbildschirms
            if (state.busy && !(claimed && up && own == null && s.swipeUp == Action.DRAWER)) return@awaitEachGesture
            // Zwei Finger: zusammenziehen, auseinanderziehen oder gemeinsam nach oben/unten wischen
            if (pressed.size >= 2 && !claimed) {
                val span = (pressed[0].position - pressed[1].position).getDistance()
                val center = (pressed[0].position + pressed[1].position) / 2f
                if (pinch0 == 0f) { pinch0 = span.coerceAtLeast(1f); center0 = center }
                else {
                    val dy = center.y - center0.y
                    val dx = center.x - center0.x
                    val ratio = span / pinch0
                    // Wischen nur, wenn beide Finger klar gemeinsam senkrecht laufen; sonst Ziehen/Spreizen mit deutlichem Abstand
                    multi = when {
                        ratio < 0.6f && abs(dy) < 120.dp.toPx() -> s.pinch
                        ratio > 1.6f && abs(dy) < 120.dp.toPx() -> s.spread
                        abs(dy) > 80.dp.toPx() && abs(dx) < abs(dy) * 0.6f && ratio > 0.75f && ratio < 1.33f -> if (dy < 0) s.twoUp else s.twoDown
                        else -> null
                    }
                }
                ev.changes.forEach { it.consume() }
                continue
            }
            if (pinch0 != 0f) continue
            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
            total += c.positionChangeIgnoreConsumed()
            if (!claimed) {
                if (c.isConsumed) return@awaitEachGesture
                // Auf einer scrollbaren Liste in einem Widget scrollt die Liste
                if (abs(Widgets.scrollDownAt - down.uptimeMillis) <= 1) return@awaitEachGesture
                if (abs(total.y) > slop && abs(total.y) > abs(total.x) * 1.6f) {
                    claimed = true
                    up = total.y < 0
                    // Wischen auf einem Symbol mit eigener Wischaktion: die gilt statt der Geste des Startbildschirms
                    val hit = itemAt(state, down.position)
                    // Ein Deckblatt-Ordner öffnet nur so: eine eigene Wischaktion nach oben machte ihn unerreichbar
                    own = if (up) hit?.takeIf { it.kind == Kind.FOLDER && it.cover }?.let { OPEN_FOLDER } ?: hit?.swipe else hit?.swipeDown
                    ownItem = hit
                }
            }
            if (claimed) {
                tracker.addPosition(c.uptimeMillis, c.position)
                if (up && own == null && s.swipeUp == Action.DRAWER) state.dragDrawer(c.positionChange().y)
                c.consume()
            }
        }
        if (cancelled) {
            // Aufgezogene App-Übersicht wieder schließen, sonst bliebe sie halb offen stehen
            if (claimed && up && own == null && s.swipeUp == Action.DRAWER) state.settle(scope, 0f, 0f)
            return@awaitEachGesture
        }
        if (pinch0 != 0f) { if (!state.busy) multi?.let { Actions.run(ctx, it, state.ui(scope)) }; return@awaitEachGesture }
        if (!claimed) return@awaitEachGesture
        val v = tracker.calculateVelocity().y
        // Weit genug oder schnell genug in dieselbe Richtung, und dabei überwiegend senkrecht
        val sameWay = if (up) total.y < 0 && v < 300f else total.y > 0 && v > -300f
        val far = sameWay && abs(total.y) > abs(total.x) && (abs(total.y) > 88.dp.toPx() || (abs(total.y) > 32.dp.toPx() && abs(v) > 700.dp.toPx()))
        if (own != null) {
            if (far) when (own) {
                Action.FIRST -> ownItem?.let { f -> Layout.children(Store.items.value, f.id).firstOrNull() }?.let { k ->
                    openItem(ctx, state, k, Rect(down.position.x, down.position.y, down.position.x + 1f, down.position.y + 1f), scope)
                }
                // Wie beim Antippen: das Fenster kennt die Lage des Symbols (für „beim Ordnersymbol“)
                OPEN_FOLDER -> { state.folderAt = ownItem?.let { itemRect(state.geo, s, it) }; state.folder = ownItem?.id }
                else -> Actions.run(ctx, own, state.ui(scope))
            }
        } else if (up && s.swipeUp == Action.DRAWER) {
            val open = v < -600f || (v < 600f && state.drawer > 0.3f)
            state.settle(scope, if (open) 1f else 0f, v)
            if (open && Store.settings.value.drawerKeyboard) state.focusSearch++
        } else if (far) {
            Actions.run(ctx, if (up) s.swipeUp else s.swipeDown, state.ui(scope))
        }
    }
}

/**
 * Lage des Hintergrundbilds (0 bis 1) bei Seite [pos] von [n]. Endlos blättern bringt Werte über n-1 oder unter 0 (Übergang
 * letzte ↔ erste Seite): dort gleichmäßig zurücklaufen, statt erst stillzustehen und dann um die ganze Breite zu springen.
 */
internal fun wallX(pos: Float, n: Int, loop: Boolean = true): Float = when {
    n <= 1 -> 0.5f
    // Ohne Endlos-Blättern gibt es kein Überlaufen: beim Ziehen auf die neue, zusätzliche Seite am Rand stehen bleiben
    !loop -> (pos / (n - 1)).coerceIn(0f, 1f)
    pos > n - 1 -> (n - pos).coerceIn(0f, 1f)
    pos < 0f -> (-pos).coerceIn(0f, 1f)
    else -> pos / (n - 1)
}

/** Systemschrift, mit der Namen unter Symbolen gezeichnet werden: große Schrift wächst nur so weit, dass in [cellWdp] noch rund acht Zeichen passen. */
internal fun labelFontScale(cellWdp: Float, labelSize: Int, fontScale: Float): Float =
    if (fontScale <= 1f) fontScale else fontScale.coerceAtMost(maxOf(1f, cellWdp * 0.24f / (12f * labelSize / 100f)))

/** Zeichnet [content] mit [labelFontScale] statt der vollen Systemschrift. */
@Composable
internal fun NameScale(cellWdp: Float, labelSize: Int, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val k = labelFontScale(cellWdp, labelSize, d.fontScale)
    if (k == d.fontScale) content()
    else androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(d.density, k), content = content)
}

/** Platz für den Namen unter einem Symbol (dp): wächst mit Namensgröße und Systemschrift, sonst würde der Name abgeschnitten. Mindestens wie bisher 22. */
internal fun labelReserve(labelSize: Int, fontScale: Float): Float = maxOf(22f, 12f * labelSize / 100f * fontScale * 1.35f + 4f)
