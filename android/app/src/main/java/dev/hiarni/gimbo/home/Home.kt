package dev.hiarni.gimbo.home

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect as ARect
import android.provider.MediaStore
import android.provider.Telephony
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Eintrag entfernen und aufräumen (angeheftete Verknüpfungen abmelden, Widget-ID freigeben). */
fun removeItem(item: Item) {
    val before = Store.items.value
    Store.edit { Layout.compactPages(Layout.remove(it, item.id)) }
    val gone = before.filter { b -> Store.items.value.none { it.id == b.id } }
    for (g in gone) when (g.kind) {
        Kind.WIDGET -> if (g.widget >= 0) runCatching { Widgets.host.deleteAppWidgetId(g.widget) }
        Kind.SHORTCUT -> Apps.syncPins(Store.items.value, g.pkg, g.user)
        else -> Unit
    }
}

/** Eintrag starten (App, Verknüpfung) oder öffnen (Ordner). */
fun openItem(ctx: Context, state: HomeState, item: Item, bounds: Rect) {
    val r = ARect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
    when (item.kind) {
        Kind.APP -> Apps.launch(ctx, item.pkg, item.cls, item.user, r)
        Kind.SHORTCUT -> Apps.startShortcut(ctx, item.pkg, item.shortcut.orEmpty(), item.user, r)
        Kind.FOLDER -> { state.menu = null; state.folder = item.id }
        Kind.WIDGET -> Unit
    }
}

/** Erster Start: Telefon, Nachrichten, Browser, Kamera und Galerie ins Dock, soweit vorhanden. */
fun defaultLayout(ctx: Context, apps: List<AppInfo>, slots: Int): List<Item> {
    val pm = ctx.packageManager
    fun pkgOf(i: Intent) = runCatching { pm.resolveActivity(i, 0)?.activityInfo?.packageName }.getOrNull()?.takeIf { it != "android" }
    val wanted = listOfNotNull(
        pkgOf(Intent(Intent.ACTION_DIAL)),
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull(),
        pkgOf(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)),
        pkgOf(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
        pkgOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)),
    ).distinct()
    val mine = apps.filter { it.user == Apps.myUser }
    return wanted.mapNotNull { p -> mine.firstOrNull { it.pkg == p } }.take(slots).mapIndexed { i, a ->
        Item(i + 1L, Kind.APP, DOCK, 0, i, 0, pkg = a.pkg, cls = a.cls, user = a.serial)
    }
}

@Composable
fun HomeScreen(state: HomeState) {
    val s = Store.settings.value
    val items = Store.items.value
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val pages = Layout.pages(items)
    val dragging = state.drag != null
    val pager = rememberPagerState { pages + if (dragging && !s.lockLayout) 1 else 0 }
    state.pager = pager

    // Erster Start: Dock mit den Standard-Apps füllen
    val apps = Apps.list.value
    LaunchedEffect(apps.isNotEmpty()) {
        if (apps.isNotEmpty() && items.isEmpty() && Store.isFresh) Store.edit { defaultLayout(ctx, apps, s.dockSlots) }
    }

    // Home-Taste, während der Startbildschirm vorne ist
    LaunchedEffect(state.homePresses) {
        if (state.homePresses == 0) return@LaunchedEffect
        when {
            state.busy -> { state.closeOverlays(); if (state.drawer > 0f) state.closeDrawer(scope) }
            s.homePress == Action.NONE -> pager.animateScrollToPage(0)
            else -> Actions.run(ctx, s.homePress) { if (it == Action.SEARCH) state.openDrawer(scope, true) else state.openDrawer(scope) }
        }
    }

    // Hintergrundbild beim Blättern mitbewegen
    val view = LocalView.current
    LaunchedEffect(pager, pages, s.wallpaperScroll) {
        val wm = WallpaperManager.getInstance(ctx)
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { pos ->
            val token = view.windowToken ?: return@collect
            val n = pages
            val x = if (!s.wallpaperScroll || n <= 1) 0.5f else (pos / (n - 1)).coerceIn(0f, 1f)
            runCatching {
                wm.setWallpaperOffsetSteps(if (n > 1) 1f / (n - 1) else 1f, 1f)
                wm.setWallpaperOffsets(token, x, 0.5f)
            }
        }
    }

    // Beim Ziehen am Rand verweilen: Seite wechseln (rechts hinter der letzten entsteht eine neue)
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        var since = 0L
        try { while (true) {
            delay(80)
            val p = state.pointer.value
            val g = state.geo
            val dir = when {
                p.y < g.barBottom || p.y > g.grid.bottom -> 0
                p.x < g.width * 0.07f -> -1
                p.x > g.width * 0.93f -> 1
                else -> 0
            }
            if (dir == 0) { since = 0; continue }
            val now = System.currentTimeMillis()
            if (since == 0L) since = now
            if (now - since > 550) {
                val to = pager.currentPage + dir
                if (to in 0 until pager.pageCount) pager.animateScrollToPage(to)
                since = 0
            }
        } } finally {
            // Losgelassen mitten im Umblättern: nicht zwischen zwei Seiten stehen bleiben
            if (pager.currentPageOffsetFraction != 0f) scope.launch { pager.animateScrollToPage(pager.currentPage) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().homeGestures(state, scope, ctx)) {
        state.geo.width = constraints.maxWidth.toFloat()
        state.geo.height = constraints.maxHeight.toFloat()
        val labels = s.labels
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
                    .onGloballyPositioned { state.geo.grid = it.boundsInRoot() },
            ) {
                val cellW = maxWidth / s.cols
                val cellH = maxHeight / s.rows
                state.geo.cellW = with(density) { cellW.toPx() }
                state.geo.cellH = with(density) { cellH.toPx() }
                val spec = remember(cellW, cellH, s.iconScale, labels, s.drawerCols) { iconSpec(cellW.value, cellH.value, labels, s, density.density, maxWidth.value) }
                HorizontalPager(pager, beyondViewportPageCount = pages, key = { it }, modifier = Modifier.fillMaxSize()) { page ->
                    Box(
                        Modifier.fillMaxSize().pointerInput(page, s.doubleTap) {
                            detectTapGestures(
                                onDoubleTap = { if (!state.busy) Actions.run(ctx, s.doubleTap) { a -> state.openDrawer(scope, a == Action.SEARCH) } },
                                onLongPress = { o ->
                                    // Auf einem Symbol oder Widget hat das eigene Menü Vorrang (beide Zeitgeber laufen gleichzeitig ab)
                                    val cx = (o.x / state.geo.cellW).toInt()
                                    val cy = (o.y / state.geo.cellH).toInt()
                                    if (Layout.at(Store.items.value, page, cx, cy) != null || state.menu != null) return@detectTapGestures
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val r = state.geo.grid
                                    state.menu = Menu(Rect(r.left + o.x - 1, r.top + o.y - 1, r.left + o.x + 1, r.top + o.y + 1), page = page)
                                },
                            )
                        },
                    ) {
                        for (item in items) if (item.onDesktop && item.page == page) key(item.id) {
                            Box(Modifier.offset(cellW * item.x, cellH * item.y).size(cellW * item.w, cellH * item.h)) {
                                Cell(item, items, spec, labels, state, scope, cellW * item.w, cellH * item.h)
                            }
                        }
                    }
                }
                ResizeFrame(state, cellW, cellH)
            }
            if (s.pageDots && pages > 1) Dots(pages, pager.currentPage)
            if (s.dock) Dock(state, items, scope, labels = false, cellW = null)
        }

        DropBar(state)
        DropHighlight(state, s)
        Ghost(state, items)
        FolderView(state, scope)
        Drawer(state, scope)
        HomeMenu(state, scope)
        WidgetPicker(state)
        Dialogs(state)
        if (!s.onboarded) Welcome(state)
    }
}

private fun iconSpec(cellWdp: Float, cellHdp: Float, labels: Boolean, s: Settings, density: Float, widthDp: Float): IconSpec {
    val home = minOf(cellWdp * 0.64f, (cellHdp - if (labels) 22f else 0f) * 0.82f, 64f)
    val drawer = widthDp / s.drawerCols * 0.64f
    val dp = (minOf(home, drawer) * s.iconScale / 100f).coerceIn(28f, 96f)
    return IconSpec(dp.dp, (dp * density).roundToInt())
}

/** Ein Platz im Raster oder Dock: Symbol mit Gesten oder Widget. */
@Composable
private fun Cell(
    item: Item, items: List<Item>, spec: IconSpec, labels: Boolean, state: HomeState, scope: CoroutineScope,
    w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hidden = state.drag?.item?.id == item.id
    if (item.kind == Kind.WIDGET) {
        Box(Modifier.fillMaxSize().padding(4.dp)) { WidgetBox(item, w - 8.dp, h - 8.dp, hidden) { state.setupWidget(item) } }
        return
    }
    ItemFace(
        item, items, spec, labels,
        Modifier.fillMaxSize().graphicsLayer { alpha = if (hidden) 0f else 1f }.itemGestures(
            key = item.id,
            onTap = { b -> openItem(ctx, state, item, b) },
            onLong = { b ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                state.menu = Menu(b, item = item)
            },
            canDrag = { !Store.settings.value.lockLayout },
            onDragStart = { p, grab, size -> state.menu = null; state.pointer.value = p; state.drag = Drag(item, grab, size, false) },
            onDrag = { state.pointer.value = it },
            onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled) },
        ),
    )
}

/** Dock: eine Reihe fester Plätze, wahlweise auf einer zarten Fläche. */
@Composable
private fun Dock(state: HomeState, items: List<Item>, scope: CoroutineScope, labels: Boolean, cellW: androidx.compose.ui.unit.Dp?) {
    val s = Store.settings.value
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
        val slotW = maxWidth / s.dockSlots
        val spec = iconSpec(slotW.value, 80f, false, s, LocalDensity.current.density, maxWidth.value)
        Row(
            Modifier.fillMaxWidth().height(spec.dp + 24.dp).clip(RoundedCornerShape(28.dp))
                .then(if (s.dockBg) Modifier.background(Color.White.copy(alpha = 0.16f)) else Modifier)
                .onGloballyPositioned { state.geo.dock = it.boundsInRoot() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (slot in 0 until s.dockSlots) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Layout.dockAt(items, slot)?.let { item ->
                    key(item.id) { Cell(item, items, spec, labels, state, scope, slotW, spec.dp + 24.dp) }
                }
            }
        }
    }
}

@Composable
private fun Dots(pages: Int, current: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
        repeat(pages) { i ->
            Box(Modifier.padding(horizontal = 3.dp).size(if (i == current) 7.dp else 6.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = if (i == current) 0.95f else 0.45f)))
        }
    }
}

// ---------------------------------------------------------------- Ziehen und Ablegen

/** Ziel unter dem Finger: Dock-Platz oder Rasterzelle der aktuellen Seite; null = außerhalb. */
fun targetAt(state: HomeState, p: Offset, d: Drag, s: Settings): Target? {
    val g = state.geo
    if (s.dock && d.item.kind != Kind.WIDGET && p.y >= g.dock.top - 8 && p.y <= g.dock.bottom + 24 && g.dock.width > 0) {
        val slot = floor((p.x - g.dock.left) / (g.dock.width / s.dockSlots)).toInt().coerceIn(0, s.dockSlots - 1)
        return Target.Dock(slot)
    }
    if (p.y < g.grid.top || p.y > g.grid.bottom) return null
    val page = state.pager?.currentPage ?: 0
    val w = d.item.w
    val h = d.item.h
    // Symbole: die Zelle unter dem Finger; größere Widgets: die linke obere Ecke rund auf die nächste Zelle
    val x = if (w == 1 && h == 1) floor((p.x - g.grid.left) / g.cellW).toInt() else ((p.x - d.grab.x - g.grid.left) / g.cellW).roundToInt()
    val y = if (w == 1 && h == 1) floor((p.y - g.grid.top) / g.cellH).toInt() else ((p.y - d.grab.y - g.grid.top) / g.cellH).roundToInt()
    return Target.Cell(page, x.coerceIn(0, s.cols - w.coerceAtMost(s.cols)), y.coerceIn(0, s.rows - h.coerceAtMost(s.rows)))
}

/** Was die Leiste oben beim Ziehen anbietet (von links nach rechts). */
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
    if (p.y < state.geo.barBottom) {
        val acts = barActions(d)
        if (acts.isEmpty()) return
        when (acts[(p.x / state.geo.width * acts.size).toInt().coerceIn(0, acts.size - 1)]) {
            "remove" -> removeItem(d.item)
            "info" -> Apps.details(ctx, d.item.pkg, d.item.cls, d.item.user)
            "uninstall" -> Apps.uninstall(ctx, d.item.pkg, d.item.user)
        }
        return
    }
    val target = targetAt(state, p, d, s) ?: return
    val moving = if (d.fromDrawer) d.item.copy(id = Layout.nextId(Store.items.value)) else d.item
    Store.edit { Layout.compactPages(Layout.drop(it, moving, target, s.grid, s.dockSlots)) }
    if (fromFolder) state.folder = null
    // Nach dem Aufräumen der Seiten dorthin blättern, wo der Eintrag jetzt liegt
    val placed = Store.items.value.firstOrNull { it.id == moving.id }
    val page = placed?.takeIf { it.onDesktop }?.page
    if (page != null) scope.launch { state.pager?.scrollToPage(page) }
}

@Composable
private fun DropBar(state: HomeState) {
    val d = state.drag ?: return
    val acts = barActions(d)
    if (acts.isEmpty()) return
    val p by state.pointer
    Row(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.35f)).statusBarsPadding().height(64.dp)
            .onGloballyPositioned { state.geo.barBottom = it.boundsInRoot().bottom },
    ) {
        acts.forEachIndexed { i, a ->
            val over = p.y < state.geo.barBottom && (p.x / state.geo.width * acts.size).toInt().coerceIn(0, acts.size - 1) == i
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
    val target by remember(d, s) { derivedStateOf { if (state.pointer.value.y < state.geo.barBottom) null else targetAt(state, state.pointer.value, d, s) } }
    val g = state.geo
    val density = LocalDensity.current
    val r = when (val t = target) {
        is Target.Cell -> Rect(g.grid.left + t.x * g.cellW, g.grid.top + t.y * g.cellH, g.grid.left + (t.x + d.item.w) * g.cellW, g.grid.top + (t.y + d.item.h) * g.cellH)
        is Target.Dock -> (g.dock.width / s.dockSlots).let { sw -> Rect(g.dock.left + t.slot * sw, g.dock.top, g.dock.left + (t.slot + 1) * sw, g.dock.bottom) }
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
                val spec = remember(d.size, s.iconScale) {
                    val g = state.geo
                    iconSpec(g.cellW / density.density, g.cellH / density.density, s.labels, s, density.density, g.width / density.density)
                }
                ItemFace(d.item, items, spec, label = false, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

// ---------------------------------------------------------------- Gesten auf dem Startbildschirm

/**
 * Wischen nach oben/unten und Zusammenziehen mit zwei Fingern. Was Seitenwechsel, Symbole oder Widgets für sich
 * beanspruchen (verbraucht), bleibt bei ihnen. Die Schublade folgt beim Wischen nach oben dem Finger.
 */
private fun Modifier.homeGestures(state: HomeState, scope: CoroutineScope, ctx: Context): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (state.busy) return@awaitEachGesture
        val s = Store.settings.value
        val slop = viewConfiguration.touchSlop
        var total = Offset.Zero
        var claimed = false
        var up = false
        var pinch0 = 0f
        var pinched = false
        val tracker = VelocityTracker()
        while (true) {
            val ev = awaitPointerEvent()
            val pressed = ev.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2 && !claimed) {
                val span = (pressed[0].position - pressed[1].position).getDistance()
                if (pinch0 == 0f) pinch0 = span
                else if (!pinched && span < pinch0 * 0.65f) {
                    pinched = true
                    Actions.run(ctx, s.pinch) { a -> state.openDrawer(scope, a == Action.SEARCH) }
                }
                ev.changes.forEach { it.consume() }
                continue
            }
            if (pinch0 != 0f) continue
            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
            if (!claimed) {
                if (c.isConsumed) return@awaitEachGesture
                total += c.positionChange()
                if (abs(total.y) > slop && abs(total.y) > abs(total.x) * 1.3f) {
                    claimed = true
                    up = total.y < 0
                }
            }
            if (claimed) {
                tracker.addPosition(c.uptimeMillis, c.position)
                if (up && s.swipeUp == Action.DRAWER) state.dragDrawer(c.positionChange().y)
                c.consume()
            }
        }
        if (!claimed) return@awaitEachGesture
        val v = tracker.calculateVelocity().y
        val far = abs(total.y) > 64.dp.toPx() || abs(v) > 900f
        if (up && s.swipeUp == Action.DRAWER) {
            val open = v < -600f || (v < 600f && state.drawer > 0.3f)
            state.settle(scope, if (open) 1f else 0f, v)
            if (open && Store.settings.value.drawerKeyboard) state.focusSearch++
        } else if (far) {
            Actions.run(ctx, if (up) s.swipeUp else s.swipeDown) { a -> state.openDrawer(scope, a == Action.SEARCH) }
        }
    }
}
