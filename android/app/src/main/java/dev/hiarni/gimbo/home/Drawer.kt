package dev.hiarni.gimbo.home

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.Normalizer
import kotlin.math.roundToInt

/** Suche in der Schublade: ohne Groß/Klein und Akzente; Treffer am Anfang vor Wortanfang vor irgendwo. */
object Search {
    private val marks = Regex("\\p{Mn}+")
    fun norm(s: String) = marks.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD), "")

    /** 0 = Anfang, 1 = Wortanfang, 2 = irgendwo, -1 = kein Treffer. */
    fun rank(label: String, query: String): Int {
        val q = norm(query.trim())
        if (q.isEmpty()) return 0
        val l = norm(label)
        val i = l.indexOf(q)
        return when {
            i < 0 -> if (initials(l).startsWith(q) && q.length >= 2) 2 else -1
            i == 0 -> 0
            !l[i - 1].isLetterOrDigit() -> 1
            else -> 2
        }
    }

    /** „Google Maps“ → „gm“: Suche nach Anfangsbuchstaben. */
    private fun initials(l: String) = l.split(' ', '-', '_', '.').filter { it.isNotEmpty() }.joinToString("") { it.take(1) }

    fun <T> filter(list: List<T>, query: String, label: (T) -> String): List<T> {
        if (query.isBlank()) return list
        return list.map { it to rank(label(it), query) }.filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }
    }

    /** Buchstabe für die Leiste rechts: Ziffern und Zeichen unter „#“. */
    fun letter(label: String): Char = norm(label).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
}

@Composable
fun Drawer(state: HomeState, scope: CoroutineScope) {
    // Nur „offen oder zu“ löst Neuaufbau aus; die Position liest allein die Grafikebene (kein Neuaufbau je Bild)
    val open by remember(state) { derivedStateOf { state.drawer > 0f } }
    if (!open && state.drag?.fromDrawer != true) return
    val s = Store.settings.value
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val dark = isDark()
    val all = Apps.list.value
    val visible = remember(all, s.hidden) { all.filter { it.key !in s.hidden } }
    val shown = remember(visible, state.query, s.names) { Search.filter(visible, state.query) { Apps.label(it) } }
    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val fromDrawerDrag = state.drag?.fromDrawer == true

    // Die Schublade entsteht bei jedem Öffnen neu: nur eine noch nicht erledigte Bitte um Fokus ausführen
    LaunchedEffect(state.focusSearch) {
        if (state.focusSearch > state.focusHandled && state.drawer > 0f) { state.focusHandled = state.focusSearch; runCatching { focus.requestFocus() } }
    }
    // Zu: Fokus weg, wieder nach oben (nicht während eine App aus der Schublade gezogen wird, sonst verschwindet sie)
    val closed = !open && state.drag == null
    LaunchedEffect(closed) { if (closed) { focusManager.clearFocus(); grid.scrollToItem(0) } }

    // Am oberen Ende der Liste weiter nach unten ziehen schließt die Schublade (folgt dem Finger)
    val nested = remember(state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && state.drawer < 1f) {
                    state.dragDrawer(available.y); return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    state.dragDrawer(available.y); return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.drawer < 1f) {
                    state.settle(scope, if (available.y > 600f || (available.y > -600f && state.drawer < 0.75f)) 0f else 1f, available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    HomeTheme(dark) {
        val text = MaterialTheme.colorScheme.onSurface
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = (1f - state.drawer) * state.geo.height; alpha = if (fromDrawerDrag) 0f else 1f }
                .background(Color(if (dark) 0xFF0B1022 else 0xFFF4F7FD).copy(alpha = s.drawerAlpha / 100f))
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                // Suchfeld
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(26.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Ic.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (state.query.isEmpty()) Text(t("Apps suchen", "Search apps"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp)
                        BasicTextField(
                            state.query, { state.query = it.take(60) },
                            singleLine = true,
                            textStyle = TextStyle(color = text, fontSize = 16.sp),
                            cursorBrush = SolidColor(Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = {
                                shown.firstOrNull()?.let { a -> Apps.launch(ctx, a.pkg, a.cls, a.serial); state.closeDrawer(scope) }
                                    ?: webSearch(ctx, state.query)
                            }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    if (state.query.isNotEmpty()) Icon(Ic.Close, t("Leeren", "Clear"), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp).clickable { state.query = "" })
                }
                Box(Modifier.weight(1f)) {
                    val spec = remember(s.drawerCols, s.iconScale, state.geo.width, density) {
                        val g = state.geo
                        val cellW = g.cellW / density.density
                        val home = minOf(cellW * 0.64f, (g.cellH / density.density - if (s.labels) 22f else 0f) * 0.82f, 64f)
                        val drawer = g.width / density.density / s.drawerCols * 0.64f
                        val dp = (minOf(home, drawer) * s.iconScale / 100f).coerceIn(28f, 96f)
                        IconSpec(dp.dp, (dp * density.density).roundToInt())
                    }
                    LazyVerticalGrid(
                        GridCells.Fixed(s.drawerCols), state = grid,
                        contentPadding = PaddingValues(start = 8.dp, end = if (s.drawerLetters && state.query.isEmpty()) 26.dp else 8.dp, bottom = 16.dp),
                        modifier = Modifier.fillMaxSize().nestedScroll(nested),
                    ) {
                        items(shown, key = { it.key }) { app ->
                            DrawerApp(app, spec, s.drawerLabels, text, state, scope, haptic)
                        }
                        if (state.query.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { webSearch(ctx, state.query) }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Ic.Search, null, tint = Accent, modifier = Modifier.size(20.dp))
                                Text(t("„${state.query}“ im Web suchen", "Search the web for “${state.query}”"), color = text, fontSize = 15.sp,
                                    modifier = Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (s.drawerLetters && state.query.isEmpty() && shown.size > 30) Letters(shown, grid, scope, text, Modifier.align(Alignment.CenterEnd))
                }
            }
        }
    }
}

@Composable
private fun DrawerApp(app: AppInfo, spec: IconSpec, labels: Boolean, text: Color, state: HomeState, scope: CoroutineScope, haptic: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val counts = Badges.counts.value
    val badge = if (Store.settings.value.badges == "off") 0 else counts[Badges.key(app.pkg, app.serial)] ?: 0
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp).itemGestures(
            key = app.key,
            onTap = { b ->
                Apps.launch(ctx, app.pkg, app.cls, app.serial, android.graphics.Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt()))
                // Erst nach dem Start zuklappen, damit die Öffnen-Animation von hier ausgeht
                scope.launch { kotlinx.coroutines.delay(350); state.drawer = 0f; state.query = "" }
            },
            onLong = { b -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.menu = Menu(b, app = app) },
            canDrag = { !Store.settings.value.lockLayout },
            onDragStart = { p, grab, size ->
                focusManager.clearFocus() // Tastatur weg, sonst verdeckt sie Dock und Ablageziel
                state.menu = null
                state.pointer.value = p
                state.drag = Drag(Item(0, Kind.APP, pkg = app.pkg, cls = app.cls, user = app.serial), grab, size, true)
                state.drawer = 0f
            },
            onDrag = { state.pointer.value = it },
            onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled); state.query = "" },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec, badge)
        if (labels) Text(
            Apps.label(app), color = text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** Buchstaben-Leiste: tippen oder darüber ziehen springt zum Buchstaben. */
@Composable
private fun Letters(apps: List<AppInfo>, grid: androidx.compose.foundation.lazy.grid.LazyGridState, scope: CoroutineScope, text: Color, modifier: Modifier) {
    val first = remember(apps) {
        val m = LinkedHashMap<Char, Int>()
        apps.forEachIndexed { i, a -> m.putIfAbsent(Search.letter(Apps.label(a)), i) }
        m.toList().sortedBy { if (it.first == '#') ' ' else it.first }
    }
    var active by remember { mutableStateOf<Char?>(null) }
    var h by remember { mutableStateOf(1f) }
    fun jump(y: Float) {
        val i = (y / h * first.size).toInt().coerceIn(0, first.size - 1)
        if (active != first[i].first) {
            active = first[i].first
            scope.launch { grid.scrollToItem(first[i].second) }
        }
    }
    Column(
        modifier.width(24.dp).fillMaxHeight(0.8f)
            .onSizeChanged { h = it.height.toFloat() }
            .pointerInput(first) {
                detectVerticalDragGestures(onDragStart = { jump(it.y) }, onDragEnd = { active = null }, onDragCancel = { active = null }) { ch, _ -> jump(ch.position.y) }
            }
            .pointerInput(first) { detectTapGestures { jump(it.y); active = null } },
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for ((ch, _) in first) Text(
            ch.toString(), color = if (ch == active) Accent else text.copy(alpha = 0.6f),
            fontSize = 10.sp, fontWeight = if (ch == active) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

fun webSearch(ctx: android.content.Context, q: String) {
    if (q.isBlank()) return
    if (Actions.open(ctx, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))) return
    Actions.open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q))))
}
