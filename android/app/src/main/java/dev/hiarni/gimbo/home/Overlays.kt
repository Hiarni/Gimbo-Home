package dev.hiarni.gimbo.home

import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import android.Manifest
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.runtime.key
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** [always]: auch bei gesperrtem Layout. Alles andere gilt als Bearbeiten und fehlt dann im Menü. */
private class Entry(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val always: Boolean = false, val run: () -> Unit)

private class Shortcut(val info: ShortcutInfo, val icon: ImageBitmap?)

private fun loadShortcuts(ctx: android.content.Context, pkg: String, cls: String, serial: Long, px: Int): List<Shortcut> =
    Apps.shortcuts(pkg, cls, serial).map { info ->
        val d = runCatching { Apps.la.getShortcutIconDrawable(info, ctx.resources.displayMetrics.densityDpi) }.getOrNull()
        Shortcut(info, d?.let { dr -> Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b -> dr.setBounds(0, 0, px, px); dr.draw(Canvas(b)) }.asImageBitmap() })
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeMenu(state: HomeState, scope: CoroutineScope) {
    val m = state.menu ?: return
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val s = Store.settings.value
    val item = m.item
    val app = m.app
    val close = { state.menu = null; state.menuDragging = false }
    // Etwas aus dem Menü in der Übersicht geöffnet: danach zu wie beim Antippen einer App (zurück stünde sonst die alte Suche da)
    val leaveDrawer = { if (state.drawer > 0f) scope.launch { kotlinx.coroutines.delay(350); state.shutDrawer(); state.query = "" } }
    // App oder Eintrag inzwischen weg (z. B. von außen deinstalliert): Menü zu, sonst legte es noch ein totes Symbol ab
    // Nach dem Laden einer Sicherung kann dieselbe Nummer ein anderes Element sein: dann ebenfalls zu
    val gone = (app != null && Apps.list.value.none { it.key == app.key } && Spaces.apps.value.none { it.key == app.key }) || (item != null && Store.items.value.none { Layout.same(it, item) })
    androidx.compose.runtime.LaunchedEffect(gone) { if (gone && !state.menuDragging) close() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Vertrauliches Profil: nichts, was die App außerhalb zeigen oder ihren Namen speichern würde
    val secret = app != null && Spaces.isPrivate(app.serial)
    // Paket, Klasse, Profil der App hinter dem Eintrag
    val target: Triple<String, String, Long>? = when {
        app != null -> Triple(app.pkg, app.cls, app.serial)
        item != null && item.kind == Kind.APP -> Triple(item.pkg, item.cls, item.user)
        else -> null
    }
    @android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Fehlalarm: value wird zugewiesen
    val shortcuts by produceState<List<Shortcut>>(emptyList(), target) {
        value = withContext(Dispatchers.IO) { target?.takeIf { !secret }?.let { (p, c, u) -> loadShortcuts(ctx, p, c, u, (28 * density.density).roundToInt()) } ?: emptyList() }
    }
    // Gesperrtes Layout: nur Übliches wie App-Info, Kürzel und Meldungen, nichts zum Bearbeiten
    val entries = buildList {
        when {
            m.group != null -> {
                val g = m.group
                add(Entry(Ic.Edit, t("Bearbeiten", "Edit")) { close(); state.edit = Edit(group = g) })
                add(Entry(Ic.Apps, t("Apps auswählen", "Select apps")) { close(); state.pickGroup = g })
                if (s.groups.any { it.first == g }) add(Entry(Ic.Close, t("Gruppe auflösen", "Ungroup")) {
                    close(); state.removeGroup = g
                })
            }
            secret -> {
                add(Entry(Ic.Info, t("App-Info", "App info"), always = true) { close(); Apps.details(ctx, app!!.pkg, app.cls, app.serial) })
                if (!app!!.system) add(Entry(Ic.Trash, t("Deinstallieren", "Uninstall"), always = true) { close(); Apps.uninstall(ctx, app.pkg, app.serial) })
            }
            item == null && app == null -> {
                add(Entry(Ic.Widgets, t("Widgets", "Widgets")) { close(); state.widgets = true })
                add(Entry(Ic.Star, t("Aktion hinzufügen", "Add action")) {
                    close()
                    val g = state.geo
                    val gr = s.grid
                    val cx = ((m.anchor.center.x - g.grid.left) / g.cellW).toInt().coerceIn(0, gr.cols - gr.unit)
                    val cy = ((m.anchor.center.y - g.grid.top) / g.cellH).toInt().coerceIn(0, gr.rows - gr.unit)
                    state.addAction = Triple(m.page, cx, cy)
                })
                add(Entry(Ic.Pages, t("Seiten", "Pages"), always = true) { close(); state.overview = true })
                add(Entry(Ic.Wallpaper, t("Hintergrundbild", "Wallpaper")) {
                    close(); Actions.open(ctx, SettingsActivity.page(ctx, "wallpaper"))
                })
                // Abkürzung zu „Layout sperren“, damit nichts mehr versehentlich verrutscht
                add(Entry(Ic.Lock, if (s.lockLayout) t("Layout entsperren", "Unlock layout") else t("Layout sperren", "Lock layout"), always = true) {
                    close()
                    val locked = !Store.settings.value.lockLayout
                    Store.update { it.copy(lockLayout = locked) }
                    Apps.toast(ctx, if (locked) t("Layout gesperrt", "Layout locked") else t("Layout entsperrt", "Layout unlocked"))
                })
                add(Entry(Ic.Settings, t("Einstellungen", "Settings"), always = true) { close(); Actions.open(ctx, Intent(ctx, SettingsActivity::class.java)) })
            }
            item?.kind == Kind.ACTION -> {
                add(Entry(Ic.Edit, t("Bearbeiten", "Edit")) { close(); state.edit = Edit(item = item) })
                add(Entry(Ic.Close, t("Entfernen", "Remove")) { close(); removeItem(item) })
            }
            item?.isSearchBar == true -> {
                add(Entry(Ic.Resize, t("Größe ändern", "Resize")) { close(); state.resize = item.id })
                add(Entry(Ic.Settings, t("Suchleiste anpassen", "Customize search bar")) {
                    close(); Actions.open(ctx, SettingsActivity.page(ctx, "search"))
                })
                add(Entry(Ic.Close, t("Entfernen", "Remove")) { close(); removeItem(item) })
            }
            item?.kind == Kind.WIDGET -> {
                val all = Store.items.value
                val stack = Layout.stack(all, item.id)
                // Einstellen und aus dem Stapel nehmen gelten dem gerade sichtbaren Widget
                val shown = stack.getOrNull((state.stackIndex[item.id] ?: 0).coerceIn(0, (stack.size - 1).coerceAtLeast(0))) ?: item
                // Systemabfragen: nicht bei jeder Neuzeichnung des Menüs (Verknüpfungen laden, Marken ändern sich)
                val info = remember(item.widget, Widgets.generation.intValue) { Widgets.info(item.widget) }
                val shownInfo = remember(shown.widget, Widgets.generation.intValue) { Widgets.info(shown.widget) }
                if (info != null && (s.widgetFree || info.resizeMode != AppWidgetProviderInfo.RESIZE_NONE))
                    add(Entry(Ic.Resize, t("Größe ändern", "Resize")) { close(); state.resize = item.id })
                add(Entry(Ic.Edit, t("Rand", "Margin")) { close(); state.widgetPad = item })
                if (Build.VERSION.SDK_INT >= 28 && shownInfo?.configure != null && shownInfo.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0)
                    add(Entry(Ic.Settings, t("Widget einstellen", "Widget settings")) { close(); state.reconfigure(shown) })
                if (stack.size < Layout.MAX_STACK) add(Entry(Ic.Widgets, t("Widget darüberlegen", "Stack a widget")) {
                    close(); state.stackOn = item.id; state.widgets = true
                })
                if (stack.size > 1) add(Entry(Ic.Close, t("Aus dem Stapel nehmen", "Remove from stack")) {
                    close()
                    Store.edit { Layout.removeFromStack(it, item.id, shown.id) }
                    if (shown.widget >= 0) Widgets.delete(shown.widget)
                    state.stackIndex.remove(item.id)
                    // Ging die Basis, gehört die sichtbare Stelle nun zur neuen Basis
                    Store.items.value.firstOrNull { it.kind == Kind.WIDGET && it.onDesktop && it.page == item.page && it.x == item.x && it.y == item.y }
                        ?.let { state.stackIndex.remove(it.id) }
                })
                add(Entry(Ic.Close, if (stack.size > 1) t("Stapel entfernen", "Remove stack") else t("Entfernen", "Remove")) {
                    close(); if (stack.size > 1) state.removeAsk = item else removeItem(item)
                })
            }
            item?.kind == Kind.FOLDER -> {
                add(Entry(Ic.Edit, t("Bearbeiten", "Edit")) { close(); state.edit = Edit(item = item) })
                add(Entry(Ic.Plus, t("Apps auswählen", "Select apps")) { close(); state.pickFolder = item })
                add(Entry(Ic.Apps, t("Ordner auflösen", "Ungroup folder")) {
                    close()
                    Store.edit { l ->
                        val out = Layout.unfold(l, item.id, s.grid, state.page)
                        if (out == l) { Apps.toast(ctx, t("Kein Platz", "No room")); l } else tidyPages(out)
                    }
                })
            }
            else -> {
                val (p, c, u) = target ?: Triple(item!!.pkg, item.cls, item.user)
                add(Entry(Ic.Edit, t("Bearbeiten", "Edit")) { close(); state.edit = if (item != null) Edit(item = item) else Edit(app = app) })
                add(Entry(Ic.Info, t("App-Info", "App info"), always = true) { close(); Apps.details(ctx, p, c, u) })
                if (app != null) {
                    add(Entry(Ic.Home, t("Zum Startbildschirm", "Add to home screen")) {
                        close()
                        if (Layout.freeSpot(Store.items.value, s.unit, s.unit, s.grid, state.page) == null) return@Entry Apps.toast(ctx, t("Kein Platz", "No room"))
                        Store.edit { list ->
                            val (pg, x, y) = Layout.freeSpot(list, s.unit, s.unit, s.grid, state.page) ?: return@edit list
                            list + Item(Layout.nextId(list), Kind.APP, DESKTOP, pg, x, y, s.unit, s.unit, pkg = app.pkg, cls = app.cls, user = app.serial)
                        }
                        Apps.toast(ctx, t("Auf den Startbildschirm gelegt", "Added to home screen"))
                    })
                    add(Entry(Ic.Folder, t("Gruppen", "Groups")) { close(); state.groupApp = app })
                    if (state.drawer > 0f) add(Entry(Ic.Tune, t("Reihenfolge ändern", "Change order")) { close(); state.drawerEdit = true })
                    // Schon ausgeblendet (sichtbar in ihrer Gruppe oder in der Suche): einblenden statt still aus der Gruppe nehmen
                    if (app.key in s.hidden) add(Entry(Ic.Show, t("Einblenden", "Unhide")) { close(); Store.update { it.copy(hidden = it.hidden - app.key) } })
                    else add(Entry(Ic.Hide, t("Ausblenden", "Hide")) { close(); Store.update { it.hide(app.key) } })
                } else {
                    add(Entry(Ic.Close, t("Entfernen", "Remove")) { close(); removeItem(item!!) })
                    // Lang drücken im offenen Ordner: auch von hier aus die Apps des Ordners wählen
                    if (item!!.inFolder) add(Entry(Ic.Plus, t("Apps im Ordner auswählen", "Select apps in folder")) { close(); state.pickFolder = Store.items.value.firstOrNull { it.id == item.container } })
                }
                if (item?.kind != Kind.SHORTCUT && !Apps.isSystem(p, u)) add(Entry(Ic.Trash, t("Deinstallieren", "Uninstall"), always = true) { close(); Apps.uninstall(ctx, p, u) })
            }
        }
    }.filter { it.always || !s.lockLayout }

    // Nichts anzubieten (gesperrtes Layout: Ordner, Gruppe, Widget): kein leeres Kästchen, sondern sagen, warum
    if (entries.isEmpty() && target == null) { androidx.compose.runtime.LaunchedEffect(Unit) { close(); lockedNotice(ctx) }; return }
    if (!state.menuDragging) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
    HomeTheme {
        val c = MaterialTheme.colorScheme
        val margin = with(density) { 10.dp.toPx() }
        // Viele Verknüpfungen im Querformat: das Menü scrollt, statt oben aus dem Bild zu ragen
        val maxMenuHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height * 0.8f).toDp() }
        // Notch und Tastenleiste (im Querformat seitlich) frei lassen
        val safe = WindowInsets.safeBars
        val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = if (state.menuDragging) 0f else 1f }.layout { measurable, constraints ->
                val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val a = m.anchor
                    val left = safe.getLeft(this, dir) + margin
                    val right = constraints.maxWidth - safe.getRight(this, dir) - margin
                    val top = safe.getTop(this) + margin
                    val bottom = constraints.maxHeight - safe.getBottom(this) - margin
                    // Auch auf sehr schmalen Bildschirmen (größte Anzeigegröße, Außendisplay) nie außerhalb
                    val x = (a.center.x - p.width / 2f).coerceAtMost(right - p.width).coerceAtLeast(left.coerceAtMost(right - p.width).coerceAtLeast(0f))
                    // Über dem Symbol, wenn Platz ist, sonst darunter
                    val above = a.top - p.height - margin
                    val y = (if (above > top + margin * 3) above else (a.bottom + margin).coerceAtMost(bottom - p.height)).coerceAtLeast(top.coerceAtMost(bottom - p.height).coerceAtLeast(0f))
                    p.place(x.roundToInt(), y.roundToInt())
                }
            },
        ) {
            Column(
                Modifier.widthIn(min = 200.dp, max = 280.dp).heightIn(max = maxMenuHeight).clip(RoundedCornerShape(22.dp)).background(c.surface)
                    .border(1.dp, c.outlineVariant, RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
            ) {
                // Antippen startet; ziehen legt die Verknüpfung dorthin, loslassen ohne Ziehen an den ersten freien Platz
                fun pinned(sc: Shortcut) = Item(Layout.DRAG_ID, Kind.SHORTCUT, pkg = sc.info.`package`, user = target!!.third, shortcut = sc.info.id,
                    label = (sc.info.shortLabel ?: sc.info.longLabel)?.toString())
                for (sc in shortcuts) Row(
                    Modifier.fillMaxWidth().itemGestures(
                        key = sc.info.id,
                        onTap = { b -> close(); Apps.startShortcut(ctx, sc.info.`package`, sc.info.id, target!!.third, b.toAndroidRect()); leaveDrawer() },
                        onLong = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) },
                        // Längere IDs kürzt das Speichern: die Verknüpfung fände nach einem Neustart ihr Ziel nicht mehr
                        canDrag = { !Store.settings.value.lockLayout && sc.info.id.length <= Layout.MAX_SHORTCUT_ID },
                        onDragStart = { p, _, _ ->
                            focusManager.clearFocus() // Tastatur weg, sonst verdeckt sie Dock und Ablageziel
                            state.menuDragging = true
                            state.folder = null // ein offener Ordner läge sonst über dem gezogenen Symbol
                            state.pointer.value = p
                            // Gezogen wird ein Symbol in Zellgröße mit dem Finger in der Mitte, nicht die Menüzeile
                            val g = state.geo
                            val cw = g.cellW * g.unit
                            val ch = g.cellH * g.unit
                            state.drag = Drag(pinned(sc), Offset(cw / 2f, ch / 2f), IntSize(cw.roundToInt(), ch.roundToInt()), true)
                            state.shutDrawer()
                        },
                        onDrag = { state.pointer.value = it },
                        onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled); close(); state.query = "" },
                        onRelease = {
                            // Gesperrt bleibt das Menü offen: antippen startet das Kürzel weiterhin
                            if (Store.settings.value.lockLayout) return@itemGestures lockedNotice(ctx)
                            close()
                            if (sc.info.id.length > Layout.MAX_SHORTCUT_ID) return@itemGestures Apps.toast(ctx, t("Diese Verknüpfung lässt sich nicht hinzufügen", "This shortcut can't be added"))
                            val u = Store.settings.value.unit
                            if (Layout.freeSpot(Store.items.value, u, u, Store.settings.value.grid, state.page) == null) return@itemGestures Apps.toast(ctx, t("Kein Platz", "No room"))
                            Store.edit { list ->
                                val (pg, x, y) = Layout.freeSpot(list, u, u, Store.settings.value.grid, state.page) ?: return@edit list
                                list + pinned(sc).copy(id = Layout.nextId(list), page = pg, x = x, y = y, w = u, h = u)
                            }
                            Apps.toast(ctx, t("Auf den Startbildschirm gelegt", "Added to home screen"))
                        },
                    ).padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (sc.icon != null) Image(sc.icon, null, Modifier.size(26.dp)) else Spacer(Modifier.size(26.dp))
                    Text((sc.info.shortLabel ?: sc.info.longLabel ?: "").toString(), color = c.onSurface, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
                }
                if (shortcuts.isNotEmpty()) HorizontalDivider(color = c.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                // Freie Stelle: Symbolstil mit einem Tipp wechseln
                if (item == null && app == null && m.group == null && !s.lockLayout) {
                    Text(t("Symbolstil", "Icon style"), color = c.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp))
                    // Wischbar, damit bei großer Schrift kein Chip abgeschnitten wird
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp).padding(bottom = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                        for ((k, label) in listOf("" to t("Original", "Original"), IconStyle.DUSK to t("Abendlicht", "Dusk"), IconStyle.FLOAT to t("Schwebend", "Floating"), IconStyle.MONO to t("Einfarbig", "Mono"), IconStyle.PASTEL to t("Pastell", "Pastel"), IconStyle.GRAY to t("Schwarz-Weiß", "Black & white"))) {
                            val on = s.iconPack == k
                            Text(label, color = if (on) c.onPrimaryContainer else c.onSurface, fontSize = 13.sp, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(if (on) c.primaryContainer else c.surfaceVariant)
                                    .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { Store.update { it.copy(iconPack = k) } }.padding(horizontal = 10.dp, vertical = 7.dp))
                        }
                    }
                    HorizontalDivider(color = c.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                }
                // Neueste Benachrichtigungen der App: antippen öffnet, ✕ entfernt (wie in der Leiste)
                val notes = if (s.badges == "off") emptyList() else target?.let { (p, _, u) -> Badges.recent.value[Badges.key(p, u)] }.orEmpty()
                for (n in notes) key(n) {
                    // Lage der Zeile: öffnet die App ersatzweise, zieht sie von hier auf
                    val at = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
                    Row(
                    Modifier.fillMaxWidth().onGloballyPositioned { at[0] = it.boundsInRoot() }
                        .clickable {
                            close()
                            if (!Badges.open(ctx, n, at[0]?.toAndroidRect())) target?.let { (p, cl, u) -> Apps.launch(ctx, p, cl, u, at[0]?.toAndroidRect()) }
                            leaveDrawer()
                        }
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        if (n.title.isNotEmpty()) Text(n.title, color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (n.text.isNotEmpty()) Text(n.text, color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (n.clearable) Icon(Ic.Close, t("Entfernen", "Dismiss"), tint = c.onSurfaceVariant,
                        modifier = Modifier.clip(CircleShape).clickable { Badges.dismiss(n) }.padding(8.dp).size(18.dp))
                }
                }
                if (notes.isNotEmpty()) HorizontalDivider(color = c.outlineVariant, modifier = Modifier.padding(vertical = 4.dp))
                for (e in entries) Row(
                    Modifier.fillMaxWidth().clickable { e.run() }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(e.icon, null, tint = c.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    Text(e.label, color = c.onSurface, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

@Composable
fun FolderView(state: HomeState, scope: CoroutineScope) {
    // Der offene Ordner liegt nicht im Dock-Baum: ein Ordner aus dem Dock übernimmt dessen Stil hier selbst
    val s = Store.settings.value
    val inDock = Store.items.value.firstOrNull { it.id == state.folder }?.inDock == true
    androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides s.folderIcons.ifEmpty { if (inDock) s.dockIcons else "" }, LocalOnLight provides lightGround(folderColors(s).first)) { FolderViewBody(state, scope) }
}

/** Fläche (mit eingestellter Deckkraft) und Schrift des offenen Ordners; gilt auch für Gruppen der App-Übersicht. */
@Composable
fun folderColors(s: Settings): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    val (panel, text) = when (s.folderPanel) {
        "light" -> Color(0xFFF6F7FB) to Color(0xFF1B2030)
        "dark" -> Color(0xFF181B23) to Color.White
        "glass" -> Color(0xFF10131C) to Color.White
        "black" -> Color.Black to Color.White
        "accent" -> androidx.compose.ui.graphics.lerp(Color(0xFF10131C), Accent, 0.55f) to Color.White
        else -> c.surface to c.onSurface
    }
    // Glas: dieselbe Einstellung, aber deutlich durchsichtiger
    val alpha = (if (s.folderPanel == "glass") s.folderAlpha * 0.6f else s.folderAlpha.toFloat()) / 100f
    return panel.copy(alpha = alpha) to text
}

/**
 * Fenster an der eingestellten Stelle, zwischen Statusleiste und Navigationsleiste: Mitte, oben, unten bündig über [bottom]
 * (Unterkante des Rasters in px, 0 = Bildschirmrand), mittig auf der Höhe von [at] (angetipptes Symbol) oder frei.
 */
@Composable
fun Modifier.folderPlace(s: Settings, at: androidx.compose.ui.geometry.Rect?, bottom: Float, dockTop: Float = 0f): Modifier {
    val density = LocalDensity.current
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    val bars = WindowInsets.safeBars
    val topPad = bars.getTop(density) + with(density) { 8.dp.roundToPx() }
    val bottomPad = bars.getBottom(density) + with(density) { 8.dp.roundToPx() }
    val leftPad = bars.getLeft(density, dir)
    val rightPad = bars.getRight(density, dir)
    return layout { m, c ->
        val p = m.measure(c.copy(minWidth = 0, minHeight = 0, maxWidth = (c.maxWidth - leftPad - rightPad).coerceAtLeast(0)))
        layout(c.maxWidth, c.maxHeight) {
            p.place(
                folderLeft(s.folderAlign, s.folderX, at?.center?.x, c.maxWidth, p.width, leftPad, rightPad),
                folderTop(s.folderPos, s.folderY, at?.center?.y, bottom, c.maxHeight, p.height, topPad, bottomPad, dockTop),
            )
        }
    }
}

/** Fenstergröße: automatisch (höchstens 360 dp, bei vielen Spalten 480 dp) oder ein Anteil der Bildschirmbreite; der Rand liegt innen. */
fun Modifier.folderSize(s: Settings, wide: Boolean): Modifier =
    if (s.folderWidth == 0) padding(s.folderMargin.dp).widthIn(max = if (wide) 480.dp else 360.dp)
    else layout { m, c ->
        // Mindestens 240 dp breit (sofern der Bildschirm das hergibt); der Rand lässt dem Fenster selbst immer 200 dp
        val w = maxOf(c.maxWidth * s.folderWidth / 100f, 240.dp.toPx()).roundToInt().coerceAtMost(c.maxWidth)
        val pad = minOf(s.folderMargin.dp.roundToPx(), ((w - 200.dp.roundToPx()) / 2).coerceAtLeast(0))
        val inner = (w - 2 * pad).coerceAtLeast(0)
        val p = m.measure(c.copy(minWidth = inner, maxWidth = inner, minHeight = 0, maxHeight = (c.maxHeight - 2 * pad).coerceAtLeast(0)))
        layout(p.width + 2 * pad, p.height + 2 * pad) { p.place(pad, pad) }
    }

fun folderWindowShape(s: Settings, sheet: Boolean = false): androidx.compose.ui.graphics.Shape {
    val r = when (s.folderCorner) { "medium" -> 18.dp; "small" -> 8.dp; "none" -> 0.dp; else -> 28.dp }
    return if (sheet) RoundedCornerShape(topStart = r, topEnd = r) else RoundedCornerShape(r)
}

/** Fläche und Rahmen des Ordnerfensters. */
@Composable
fun Modifier.folderWindow(s: Settings, shape: androidx.compose.ui.graphics.Shape, panel: Color, text: Color): Modifier {
    // Unter einer durchscheinenden Fläche schiene der Schatten als dunkler Fleck durch
    val base = (if (s.folderFrame == "shadow" && panel.alpha >= 0.9f) shadow(18.dp, shape, clip = false) else this).clip(shape).background(panel)
    return when (s.folderFrame) {
        "outline" -> base.border(1.dp, text.copy(alpha = 0.22f), shape)
        "accent" -> base.border(1.5.dp, Accent.copy(alpha = 0.85f), shape)
        else -> base
    }
}

@Composable
fun FolderTitle(name: String, s: Settings, text: Color, modifier: Modifier = Modifier) {
    val m = modifier.fillMaxWidth()
    when (s.folderTitleStyle) {
        "center" -> Text(name, color = text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = m.padding(bottom = 12.dp))
        "large" -> Text(name, color = text, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = m.padding(bottom = 14.dp, start = 4.dp))
        "small" -> Text(name.uppercase(), color = text.copy(alpha = 0.7f), fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.4.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m.padding(bottom = 10.dp, start = 4.dp))
        else -> Text(name, color = text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = m.padding(bottom = 12.dp, start = 4.dp))
    }
}

/** Linke Kante des Ordnerfensters (Breite [pw]) auf einem Bildschirm der Breite [w]; bleibt innerhalb der seitlichen Leisten. */
internal fun folderLeft(align: String, percent: Int, iconX: Float?, w: Int, pw: Int, leftPad: Int, rightPad: Int): Int {
    val x = when (align) {
        "left" -> leftPad
        "right" -> w - rightPad - pw
        "icon" -> iconX?.let { (it - pw / 2f).roundToInt() } ?: ((w - pw) / 2)
        "custom" -> (w * percent / 100f - pw / 2f).roundToInt()
        else -> (w - pw) / 2
    }
    return x.coerceAtMost(w - rightPad - pw).coerceAtLeast(leftPad.coerceAtMost(maxOf(0, w - pw)))
}

/** Oberkante des Ordnerfensters (Höhe [ph]) auf einem Bildschirm der Höhe [h]; bleibt zwischen den Leisten, ist es höher, oben bündig. */
internal fun folderTop(pos: String, percent: Int, iconY: Float?, bottom: Float, h: Int, ph: Int, topPad: Int, bottomPad: Int, dockTop: Float = 0f): Int {
    val y = when (pos) {
        "top" -> topPad
        "bottom" -> (if (bottom > 0f) bottom.roundToInt() else h - bottomPad) - ph
        // Knapp über dem Dock; ohne Dock unten (das Fenster bringt seinen Rand selbst mit)
        "dock" -> (if (dockTop > 0f) dockTop.roundToInt() else h - bottomPad) - ph
        "screen" -> h - bottomPad - ph
        "icon" -> iconY?.let { (it - ph / 2f).roundToInt() } ?: ((h - ph) / 2)
        "custom" -> (h * percent / 100f - ph / 2f).roundToInt()
        else -> (h - ph) / 2
    }
    return y.coerceAtMost(h - bottomPad - ph).coerceAtLeast(topPad.coerceAtMost(maxOf(0, h - ph)))
}

/** Spalten im offenen Ordner (auch Gruppen-Ordner der App-Übersicht): eingestellt oder nach Anzahl. */
/** Größe des geöffneten Ordners nach „Geöffneter Ordner“ (Fenster, Blatt, Vollbild); auch für Gruppen-Ordner der App-Übersicht. */
@Composable
internal fun Modifier.folderOuter(s: Settings, full: Boolean, sheet: Boolean, wide: Boolean): Modifier = this.then(when {
    full -> Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars).padding(12.dp)
    sheet -> Modifier.windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Horizontal)).widthIn(max = 560.dp).fillMaxWidth()
        .heightIn(max = with(LocalDensity.current) { (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height * 0.75f).toDp() })
    else -> Modifier.folderSize(s, wide)
})

internal fun folderColumns(count: Int, s: Settings, full: Boolean = false): Int {
    if (s.folderCols > 0) return s.folderCols
    val auto = if (count <= 4) 2 else if (count <= 9) 3 else 4
    return if (full) maxOf(auto, 4) else auto
}

@Composable
private fun FolderViewBody(state: HomeState, scope: CoroutineScope) {
    val id = state.folder ?: return
    val items = Store.items.value
    val folder = items.firstOrNull { it.id == id && it.kind == Kind.FOLDER }
    if (folder == null) { state.folder = null; return }
    val kids = Layout.children(items, id)
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val s = Store.settings.value
    // Ziehen im Ordner sortiert um; erst außerhalb wird er unsichtbar (bleibt aber bestehen, sonst endet die Geste)
    // Fingerlage nur über derivedStateOf lesen: neu aufgebaut wird erst, wenn Zielplatz oder drinnen/draußen wechseln
    val mine = state.drag?.item?.container == id
    FolderDrop.pad = with(density) { 16.dp.toPx() }
    val count = kids.size
    val inside by remember(id, count) {
        derivedStateOf {
            val p = state.pointer.value
            state.drag?.item?.container == id && p.y >= state.geo.barHit && FolderDrop.inside(p, count, state.geo.width)
        }
    }
    val hover by remember(id, count) { derivedStateOf { if (inside) FolderDrop.index(state.pointer.value, count) else -1 } }
    val draggingOut = mine && !inside
    val mark = Accent.copy(alpha = 0.22f)
    HomeTheme {
        val (panel, text) = folderColors(s)
        val full = s.folderOpen == "full"
        val sheet = s.folderOpen == "sheet"
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = if (draggingOut) 0f else 1f }.background(Color.Black.copy(alpha = (s.folderDim / 100f + if (full) 0.15f else 0f).coerceAtMost(0.9f)))
                .pointerInput(Unit) { detectTapGestures { state.folder = null } },
            contentAlignment = if (sheet) Alignment.BottomCenter else Alignment.Center,
        ) {
            val cols = folderColumns(kids.size, s, full)
            val scale = s.folderIconScale
            // So groß wie die Symbole im Raster (Querformat: kleiner, weil die Zeilen niedrig sind)
            val grid = state.gridIcon
            val spec = remember(state.geo.cellW, state.geo.unit, scale, density, grid, s.iconScale) {
                val base = if (grid > 0f) grid * 100f / s.iconScale else minOf(state.geo.cellW * state.geo.unit / density.density * 0.64f, 64f)
                val dp = (base * scale / 100f).coerceIn(28f, 96f)
                IconSpec(dp.dp, (dp * density.density).roundToInt())
            }
            val shape = folderWindowShape(s, sheet)
            val dockTop = if (s.dock && !state.geo.dockSide) state.geo.dock.top else 0f
            val place = if (full || sheet) Modifier else Modifier.folderPlace(s, state.folderAt, state.geo.grid.bottom, dockTop)
            val outer = Modifier.folderOuter(s, full, sheet, cols > 4)
            Column(
                // Lang drücken auf eine freie Stelle im Ordner: Apps auswählen
                place.then(outer).folderWindow(s, shape, panel, text).pointerInput(id) {
                    detectTapGestures(onLongPress = {
                        // Lag ein Symbol unter dem Finger, hat dessen Menü Vorrang (beide Zeitgeber laufen gleichzeitig ab)
                        scope.launch {
                            kotlinx.coroutines.delay(60)
                            if (state.menu == null && state.drag == null && !Store.settings.value.lockLayout) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.pickFolder = Store.items.value.firstOrNull { it.id == id }
                            }
                        }
                    })
                }
                    .then(if (sheet) Modifier.windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom)) else Modifier).padding(18.dp),
            ) {
                // Eigenes langes Drücken (leer): sonst ginge zusätzlich die App-Auswahl des Fensters auf
                if (s.folderTitle) FolderTitle(itemLabel(folder), s, text, if (s.lockLayout) Modifier else Modifier.combinedClickable(onLongClick = {}) { state.edit = Edit(item = folder) })
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.then(if (full) Modifier.weight(1f) else if (sheet) Modifier.weight(1f, fill = false) else Modifier.heightIn(max = 420.dp))) {
                    // Platz für einen Namen: die Spalte, nicht das (vielleicht kleine) Symbol
                    val cell = maxWidth.value / cols
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for ((r, row) in kids.chunked(cols).withIndex()) Row(Modifier.fillMaxWidth()) {
                        for ((ci, k) in row.withIndex()) {
                            val i = r * cols + ci
                            ItemFace(
                                k, items, spec, s.folderLabels,
                                Modifier.weight(1f).onGloballyPositioned { FolderDrop.slots[i] = it.boundsInRoot() }
                                    .drawBehind {
                                        // Zielplatz beim Umsortieren
                                        if (i == hover) drawRoundRect(mark, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()))
                                    }
                                    .graphicsLayer { alpha = if (state.drag?.item?.id == k.id) 0.25f else 1f }
                                    .padding(vertical = when (s.folderGap) { "compact" -> 4.dp; "wide" -> 14.dp; else -> 8.dp }).itemGestures(
                                    key = k.id,
                                    onTap = { b -> openItem(ctx, state, k, b, scope); state.folder = null },
                                    onLong = { b -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.menu = Menu(b, item = k) },
                                    canDrag = { !Store.settings.value.lockLayout },
                                    onDragStart = { p, grab, size -> state.menu = null; state.pointer.value = p; state.drag = Drag(k, grab, size, false, spec) },
                                    onDrag = { state.pointer.value = it },
                                    onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled) },
                                    label = if (s.folderLabels) null else itemLabel(k),
                                ),
                                style = TextStyle(color = text, fontSize = 12.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), textAlign = TextAlign.Center),
                                cell = cell,
                            )
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                }
            }
        }
    }
}

/** [key]: Paket und Profil. */
/** [names]: Widget-Namen, schon im Hintergrund gelesen (loadLabel liest die Ressourcen des Pakets). */
private class Group(val label: String, val key: String, val list: List<AppWidgetProviderInfo>, val names: Map<AppWidgetProviderInfo, String>)

@Composable
fun WidgetPicker(state: HomeState) {
    if (!state.widgets) return
    // Zu ohne Auswahl: nicht beim nächsten Mal noch auf den Stapel legen (Neuaufbau durch Sprachwechsel: sie bleibt offen)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (!state.widgets) state.stackOn = null } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val s = Store.settings.value
    val groups by produceState<List<Group>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            // Geschützte ausgeblendete Apps zeigen auch ihre Widgets nicht
            val block = if (hiddenLocked()) hiddenPackages(Apps.list.value.map { it.key }, s.hidden) else emptySet()
            // Widgets, die ihr Anbieter nur zum Anheften aus der eigenen App gedacht hat, gehören nicht in die Liste
            Widgets.providers().filter { Build.VERSION.SDK_INT < 28 || it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
                .filter { "${it.provider.packageName}#${Apps.serial(it.profile)}" !in block }
                // Je App und Profil eine Reihe; der Name wie in der Übersicht, Widgets aus dem Arbeitsprofil gekennzeichnet
                .groupBy { "${it.provider.packageName}#${Apps.serial(it.profile)}" }.map { (key, list) ->
                val pkg = list[0].provider.packageName
                val serial = Apps.serial(list[0].profile)
                val work = list[0].profile != Apps.myUser
                val name = Apps.entryOf(pkg, serial)?.let { Apps.label(it) }
                    ?: runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                val names = list.associateWith { it.loadLabel(pm).orEmpty() }
                Group(if (work) name + " · " + t("Arbeit", "Work") else name, key, list.sortedWith(compareBy(java.text.Collator.getInstance()) { names[it] }), names)
            }.sortedWith(compareBy(java.text.Collator.getInstance()) { it.label })
        }
    }
    HomeTheme {
        val c = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().background(c.background).pointerInput(Unit) { detectTapGestures { } }.windowInsetsPadding(WindowInsets.safeBars)) {
            Header(if (state.stackOn != null) t("Widget darüberlegen", "Stack a widget") else t("Widgets", "Widgets"), onBack = { state.widgets = false })
            val list = groups
            if (list == null) Text(t("Lädt …", "Loading …"), color = c.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            else if (list.isEmpty()) Text(t("Keine Widgets gefunden", "No widgets found"), color = c.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                // Überschriften und Karten in der mittigen Spalte, die Reihen blättern bis zum Rand
                val side = sidePad(maxWidth, 20.dp)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                if (state.stackOn == null) item(key = "gimbo") {
                    Text("Gimbo Home", color = c.onBackground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = side, top = 18.dp, bottom = 8.dp))
                    Column(
                        Modifier.padding(horizontal = side - 2.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceVariant)
                            .clickable { state.widgets = false; addSearchBar(state.page)?.let { pg -> state.goTo(scope, pg, animate = false) } }.padding(14.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2F6B)).padding(12.dp)) {
                            SearchBarFace(SearchLook.of(s), Modifier, height = 40.dp)
                        }
                        Text(t("Suchleiste · frei setzen, verschieben und in der Breite ändern", "Search bar · place, move and resize freely"),
                            color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(list, key = { it.key }) { g ->
                    Text(g.label, color = c.onBackground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = side, top = 18.dp, bottom = 8.dp))
                    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = side - 6.dp)) {
                        items(g.list, key = { it.provider.flattenToString() + it.profile.hashCode() }) { info ->
                            val (w, h) = Widgets.span(info, state.geo.cellW / density.density, state.geo.cellH / density.density, density.density, s.grid)
                            // Im Halbraster in Symbolgrößen, wie überall sonst angezeigt
                            val u = s.grid.unit
                            WidgetCard(info, g.names[info].orEmpty(), "${(w + u - 1) / u} × ${(h + u - 1) / u}") {
                                state.widgets = false
                                state.addWidget(info, state.page)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

/** Vorschau eines Widgets, auf höchstens 360 px verkleinert (manche Apps liefern riesige Bilder). */
private fun loadPreview(ctx: android.content.Context, info: AppWidgetProviderInfo): ImageBitmap? = runCatching {
    val d = info.loadPreviewImage(ctx, 0) ?: info.loadIcon(ctx, 0) ?: return null
    val max = 360
    val iw = d.intrinsicWidth.takeIf { it > 0 } ?: max
    val ih = d.intrinsicHeight.takeIf { it > 0 } ?: max
    val k = minOf(1f, max.toFloat() / maxOf(iw, ih))
    val b = Bitmap.createBitmap((iw * k).roundToInt().coerceAtLeast(1), (ih * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, b.width, b.height)
    d.draw(Canvas(b))
    b.asImageBitmap()
}.getOrNull()

@Composable
private fun WidgetCard(info: AppWidgetProviderInfo, name: String, size: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    @android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Fehlalarm: value wird zugewiesen
    val preview by produceState<ImageBitmap?>(null, info) { value = withContext(Dispatchers.IO) { loadPreview(ctx, info) } }
    Column(
        Modifier.padding(6.dp).width(170.dp).clip(RoundedCornerShape(20.dp)).background(c.surface).clickable(onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
            preview?.let { Image(it, null, Modifier.padding(8.dp).fillMaxSize()) }
        }
        Text(name, color = c.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(size, color = c.onSurfaceVariant, fontSize = 12.sp)
    }
}

/** Mindestmaß beim Ändern der Größe; ein schon kleineres Widget darf bleiben, wie es ist, nur nicht weiter schrumpfen (sonst sperrte die
 *  Höhe auch die seitlichen Griffe). */
internal fun resizeOk(now: Item, next: Item, minW: Int, minH: Int, grid: Grid) =
    next.w >= minOf(minW, grid.cols, now.w) && next.h >= minOf(minH, grid.rows, now.h)

@Composable
fun ResizeFrame(state: HomeState, cellW: Dp, cellH: Dp) {
    val id = state.resize ?: return
    val s = Store.settings.value
    val item = Store.items.value.firstOrNull { it.id == id && it.kind == Kind.WIDGET && it.onDesktop }
    if (item == null || item.page != state.page) { state.resize = null; return }
    val density = LocalDensity.current
    // Nur die Einträge des eigenen Pakets als Schlüssel: ein Update einer anderen App fragt nicht jedes Widget neu ab
    val own = Apps.list.value.filter { it.pkg == item.pkg }
    val info = remember(item.widget, Widgets.generation.intValue, own) { Widgets.info(item.widget) }
    // Frei: jede Richtung, ab einer Zelle (das Widget erfährt seine echte Größe)
    val free = s.widgetFree
    val (minW, minH) = if (free) 1 to 1 else Widgets.minSpan(info, cellW.value, cellH.value, density.density)
    val horizontal = free || info == null || info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
    val vertical = free || info == null || info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0
    val cur by rememberUpdatedState(item)

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { state.resize = null } })
    Box(
        Modifier.offset(cellW * item.x, cellH * item.y).size(cellW * item.w, cellH * item.h).padding(2.dp)
            .border(2.dp, Color.White, RoundedCornerShape(18.dp)),
    )
    val cw = with(density) { cellW.toPx() }
    val ch = with(density) { cellH.toPx() }
    // Griffe: links, rechts, oben, unten (Mitte der Kante)
    val handles = buildList {
        if (horizontal) { add("l"); add("r") }
        if (vertical) { add("t"); add("b") }
    }
    for (h in handles) {
        val hx = when (h) { "l" -> cellW * item.x; "r" -> cellW * (item.x + item.w); else -> cellW * item.x + cellW * item.w / 2 }
        val hy = when (h) { "t" -> cellH * item.y; "b" -> cellH * (item.y + item.h); else -> cellH * item.y + cellH * item.h / 2 }
        var acc by remember(h) { mutableStateOf(0f) }
        Box(
            Modifier.offset(hx - 14.dp, hy - 14.dp).size(28.dp).clip(CircleShape).background(Color.White).padding(6.dp).clip(CircleShape).background(Accent)
                .pointerInput(h, minW, minH, s.grid, horizontal, vertical, cw, ch) {
                    detectDragGestures(onDragStart = { acc = 0f }) { change, d ->
                        change.consume()
                        acc += if (h == "l" || h == "r") d.x else d.y
                        val it = cur
                        val step = if (h == "l" || h == "r") cw else ch
                        val n = (acc / step).roundToInt()
                        if (n == 0) return@detectDragGestures
                        val next = when (h) {
                            "r" -> it.copy(w = it.w + n)
                            "l" -> it.copy(x = it.x + n, w = it.w - n)
                            "b" -> it.copy(h = it.h + n)
                            else -> it.copy(y = it.y + n, h = it.h - n)
                        }
                        if (resizeOk(it, next, minW, minH, s.grid) &&
                            Layout.fits(Store.items.value, next.page, next.x, next.y, next.w, next.h, s.grid, ignore = it.id)
                        ) {
                            Store.edit { list -> list.map { e -> if (e.id == it.id) next else e } }
                            acc -= n * step
                        }
                    }
                },
        )
    }
}

/** Rand um ein einzelnes Widget; „Standard“ nimmt wieder die Vorgabe aus den Einstellungen. */
/**
 * Das Element, für das ein Dialog geöffnet wurde, falls es noch genau dieses ist: nach dem Laden einer Sicherung kann seine Nummer
 * ein anderes Element sein (Dialoge hängen an der Nummer). Sonst null und der Dialog schließt, statt das fremde Element zu ändern.
 */
@Composable
private fun stillThere(asked: Item?, close: () -> Unit): Item? {
    // Inzwischen eine Sicherung geladen: unbenannte Ordner und Widgets gleichen sich in Nummer und Ziel, also nicht mehr dasselbe
    val opened = androidx.compose.runtime.remember(asked) { Store.loads.intValue }
    val found = asked?.takeIf { Store.loads.intValue == opened }?.let { a -> Store.items.value.firstOrNull { Layout.same(it, a) && it.label == a.label } }
    androidx.compose.runtime.LaunchedEffect(asked, found == null) { if (asked != null && found == null) close() }
    return found
}

@Composable
private fun WidgetPadDialog(id: Long, onDismiss: () -> Unit) {
    val item = Store.items.value.firstOrNull { it.id == id && it.kind == Kind.WIDGET }
    if (item == null) { androidx.compose.runtime.LaunchedEffect(id) { onDismiss() }; return }
    val s = Store.settings.value
    val st = remember(id) { androidx.compose.material3.SliderState((item.pad ?: s.widgetPad).toFloat(), 15, 0f..32f) }
    // Erst beim Loslassen übernehmen: jede Änderung schickt dem Widget eine neue Größe
    fun apply(p: Int?) = Store.edit { list -> list.map { if (it.id == id) it.copy(pad = p) else it } }
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Rand um das Widget", "Widget margin")) },
        text = {
            Column {
                Text("${st.value.roundToInt()} dp", color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.material3.Slider(st, { n -> st.value = n }, onValueChangeFinished = { apply(st.value.roundToInt()) })
            }
        },
        confirmButton = { DialogButton(t("Fertig", "Done"), onClick = onDismiss) },
        dismissButton = { DialogButton(t("Standard", "Default"), primary = false, onClick = { apply(null); onDismiss() }) },
    )
}

@Composable
fun Dialogs(state: HomeState) {
    val ctx = LocalContext.current
    HomeTheme {
        state.edit?.let { e -> EditDialog(e) { state.edit = null } }
        ChooserHost()
        // Über dem Dock; liegt es an der Seite (Handy quer), weiter unten
        val low = isLow()
        NoticeHost(if (low) 24.dp else 120.dp)
        NewsHost(if (low) 80.dp else 176.dp)
        state.groupApp?.let { a -> GroupDialog(a) { state.groupApp = null } }
        // Hier nichts über das Fenster hinaus merken: wird der Startbildschirm beendet, ist die Auswahl zu, und ihre Haken
        // tauchten sonst beim nächsten Ordner auf (in den Einstellungen bleibt sie beim Drehen offen und behält sie)
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
            stillThere(state.pickFolder) { state.pickFolder = null }?.let { f -> FolderAppsDialog(f.id) { state.pickFolder = null } }
            state.pickGroup?.let { g -> GroupAppsDialog(g) { state.pickGroup = null } }
        }
        stillThere(state.widgetPad) { state.widgetPad = null }?.let { w -> WidgetPadDialog(w.id) { state.widgetPad = null } }
        state.removeGroup?.let { g -> RemoveGroupDialog(g) { state.removeGroup = null } }
        // Ein Ordner nimmt beim Entfernen seinen ganzen Inhalt mit, ein Stapel alle Widgets: wie beim Entfernen einer Seite erst fragen
        stillThere(state.removeAsk) { state.removeAsk = null }?.let { f ->
            val stack = f.kind == Kind.WIDGET
            val name = if (stack) t("Stapel", "Stack") else f.label?.takeIf { it.isNotBlank() } ?: t("Ordner", "Folder")
            GimboDialog(
                onDismissRequest = { state.removeAsk = null },
                title = { Text(t("„$name“ entfernen?", "Remove “$name”?")) },
                text = { Text(if (stack) t("Alle Widgets darin werden entfernt und müssten neu eingerichtet werden.", "All widgets in it are removed and would have to be set up again.")
                    else t("Alles im Ordner wird mit entfernt (Apps bleiben installiert).", "Everything in the folder is removed too (apps stay installed).")) },
                confirmButton = { DialogButton(t("Entfernen", "Remove"), onClick = { state.removeAsk = null; removeItem(f) }) },
                dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { state.removeAsk = null }) },
            )
        }
        state.addAction?.let { at -> ActionPicker(onDismiss = { state.addAction = null }) { action ->
            state.addAction = null
            val s = Store.settings.value
            Store.edit { list ->
                val (pg, x, y) = at
                val u = s.unit
                // Wie beim Ablegen eines Symbols: die nächste freie Stelle, erst dann irgendwo
                val near = if (Layout.fits(list, pg, x, y, u, u, s.grid)) x to y else Layout.nearestFree(list, pg, x, y, u, u, s.grid)
                val spot = near?.let { (nx, ny) -> Triple(pg, nx, ny) } ?: Layout.freeSpot(list, u, u, s.grid, pg)
                    ?: run { Apps.toast(ctx, t("Kein Platz", "No room")); return@edit list }
                list + Item(Layout.nextId(list), Kind.ACTION, DESKTOP, spot.first, spot.second, spot.third, u, u, shortcut = action)
            }
        } }
        if (Actions.needAccessibility.value) GimboDialog(
            onDismissRequest = { Actions.needAccessibility.value = false },
            title = { Text(t("Bedienungshilfe nötig", "Accessibility needed")) },
            text = {
                Text(t(
                    "Sperren, „Letzte Apps“, Screenshot, Ein/Aus-Menü, geteilter Bildschirm sowie Benachrichtigungen und Schnelleinstellungen (wo Android sie sonst nicht öffnen lässt) gehen nur über die Bedienungshilfe „Gimbo Home“. Sie liest keine Inhalte und sieht nichts von anderen Apps, sie löst nur diese Aktionen aus.\n\nIn der Liste „Gimbo Home“ wählen und einschalten." +
                        // Ab Android 13 bei Apps aus dem Browser ausgegraut, bis man es freigibt
                        (if (Build.VERSION.SDK_INT >= 33) "\n\nAusgegraut? App-Info › ⋮ (oben rechts) › „Eingeschränkte Einstellungen zulassen“, dann erneut versuchen." else ""),
                    "Lock, recent apps, screenshot, power menu, split screen, and notifications and quick settings (where Android won't open them otherwise) only work through the “Gimbo Home” accessibility service. It reads no content and sees nothing of other apps; it only triggers these actions.\n\nPick “Gimbo Home” in the list and turn it on." +
                        (if (Build.VERSION.SDK_INT >= 33) "\n\nGreyed out? App info › ⋮ (top right) › “Allow restricted settings”, then try again." else ""),
                ))
            },
            confirmButton = { DialogButton(t("Öffnen", "Open"), onClick = { Actions.needAccessibility.value = false; Actions.openAccessibility(ctx) }) },
            dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { Actions.needAccessibility.value = false }) },
        )
    }
}

@Composable
fun Welcome(state: HomeState) {
    val ctx = LocalContext.current
    val tick = state.resumed
    // Systemabfragen im Hintergrund; bis zur ersten Antwort gelten beide Schritte als offen (beim ersten Start ohnehin so)
    val checks = produceState(false to false, tick) { value = withContext(Dispatchers.IO) { Actions.isDefaultHome(ctx) to Badges.allowed(ctx) } }.value
    val (home, badges) = checks
    var notified by remember(tick) {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val asked = remember { longArrayOf(0L) }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notified = ok
        // Zweimal abgelehnt: Android fragt nicht mehr und antwortet sofort; dann die Benachrichtigungs-Einstellungen der App (wie in den Einstellungen)
        if (!ok && System.currentTimeMillis() - asked[0] < 700)
            Actions.open(ctx, Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    // Dieselbe Rückfallkette wie in den Einstellungen: nach „Nicht mehr fragen“ oder ohne Systemseite (Android 8/9) die Auswahl über die Einstellungen
    val setHome = rememberSetHome { state.resumed++ }
    HomeTheme {
        val c = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.BottomCenter) {
            // Wenig Höhe (Handy quer): Begrüßung links, Schritte rechts; scrollt, falls es trotzdem nicht passt
            val low = isLow()
            Column(
                Modifier.windowInsetsPadding(WindowInsets.safeBars).padding(14.dp).widthIn(max = if (low) 760.dp else 560.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp)).background(c.surface).verticalScroll(rememberScrollState()).padding(22.dp),
            ) {
                val intro = @Composable {
                    Text("GIMBO HOME", style = TextStyle(brush = AirGradient, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 3.sp))
                    Text(t("Willkommen", "Welcome"), color = c.onSurface, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    Text(t("Ein paar kurze Schritte, alles lässt sich später in den Einstellungen ändern.", "A few quick steps; everything can be changed later in settings."),
                        color = c.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                }
                val steps = @Composable {
                    Step(Ic.Home, t("Als Startbildschirm festlegen", "Set as home screen"), t("Damit die Home-Taste hierher führt", "So the home button leads here"), home) {
                        setHome()
                    }
                    Step(Ic.Bell, t("Benachrichtigungsmarken", "Notification dots"), t("Zeigt Punkte an Apps mit neuen Meldungen und deren Text im Menü des Symbols; nichts wird gespeichert oder gesendet", "Shows dots on apps with new notifications and their text in the icon's menu; nothing is stored or sent"), badges) {
                        Actions.openNotificationAccess(ctx)
                    }
                    // Ab Android 13 bei Apps aus dem Browser ausgegraut: wie in den Einstellungen sagen, wo man es freigibt
                    if (Build.VERSION.SDK_INT >= 33 && !badges) Text(
                        t("Ausgegraut? App-Info › ⋮ › „Eingeschränkte Einstellungen zulassen“", "Greyed out? App info › ⋮ › “Allow restricted settings”"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(start = 14.dp, top = 2.dp, bottom = 4.dp),
                    )
                    if (Build.VERSION.SDK_INT >= 33) Step(Ic.Download, t("Hinweis auf Updates", "Update notices"), t("Eine Meldung, wenn eine neue Version bereitsteht", "A notification when a new version is ready"), notified) {
                        asked[0] = System.currentTimeMillis(); notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val go = @Composable {
                    AirButton(t("Los geht's", "Let's go"), Modifier.fillMaxWidth().padding(top = 14.dp)) {
                        Store.update { it.copy(onboarded = true) }
                    }
                }
                if (low) Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    Column(Modifier.weight(0.8f)) { intro(); go() }
                    Column(Modifier.weight(1.2f)) { steps() }
                } else { intro(); steps(); go() }
            }
        }
    }
}

@Composable
private fun Step(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, done: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(c.surfaceVariant)
            .clickable(enabled = !done, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Orb(if (done) Ic.Check else icon, 38.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = c.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(if (done) t("Erledigt", "Done") else sub, color = if (done) Mint else c.onSurfaceVariant, fontSize = 13.sp)
        }
        if (!done) Icon(Ic.Chevron, null, tint = c.onSurfaceVariant)
    }
}

/** Eingebaute Suchleiste auf den ersten freien Platz ab [page] legen: volle Breite, eine Zeile. Gibt die Seite zurück, null bei gesperrtem Layout oder ohne Platz. */
fun addSearchBar(page: Int): Int? {
    val s = Store.settings.value
    if (s.lockLayout) return null
    var placed: Int? = null
    Store.edit { list ->
        val (pg, x, y) = Layout.freeSpot(list, s.grid.cols, s.unit, s.grid, page) ?: run { Apps.toast(Apps.context, t("Kein Platz", "No room")); return@edit list }
        placed = pg
        list + Item(Layout.nextId(list), Kind.WIDGET, DESKTOP, pg, x, y, s.grid.cols, s.unit, pkg = BuildConfig.APPLICATION_ID, cls = SEARCH_WIDGET)
    }
    return placed
}

/** Lage des offenen Ordners und seiner Plätze (Wurzel-Koordinaten), fürs Umsortieren beim Ziehen. */
object FolderDrop {
    val slots = HashMap<Int, Rect>()
    /** Rand um die Plätze, der noch als „im Ordner“ gilt (px). */
    var pad = 0f

    /** Nur ganz sichtbare Plätze: weggescrollte schrumpfen bei boundsInRoot zu flachen Streifen. */
    private fun visible(count: Int): List<Pair<Int, Rect>> {
        val all = (0 until count).mapNotNull { i -> slots[i]?.let { i to it } }
        val full = all.maxOfOrNull { it.second.height } ?: return emptyList()
        return all.filter { it.second.height >= full * 0.6f }
    }

    /** Finger über den Symbolen des Ordners (nicht über dem ganzen Feld, das im Vollbild fast alles abdeckt). */
    fun inside(p: Offset, count: Int, screenWidth: Float): Boolean {
        val v = visible(count)
        if (v.isEmpty()) return false
        val box = v.map { it.second }.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        // Füllen die Symbole fast die ganze Breite (voller Vollbild-Ordner): ein Streifen an den Seiten und unten bleibt zum Herausziehen
        val full = screenWidth > 0f && box.width > screenWidth * 0.85f
        val area = if (full) Rect(box.left + pad, box.top - pad, box.right - pad, box.bottom - pad) else box.inflate(pad)
        return area.contains(p)
    }

    /** Nächster sichtbarer Platz zum Finger. */
    fun index(p: Offset, count: Int): Int = visible(count).minByOrNull { (it.second.center - p).getDistanceSquared() }?.first ?: 0
}
