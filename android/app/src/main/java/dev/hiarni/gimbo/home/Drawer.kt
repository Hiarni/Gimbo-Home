package dev.hiarni.gimbo.home

import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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

/** Ohne Groß/Klein und Akzente; Treffer am Anfang vor Wortanfang vor irgendwo. */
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

/** Hintergrund und ob er dunkel ist (für Schriftfarbe und Suchfeld). */
@Composable
private fun drawerLook(s: Settings): Pair<Color, Boolean> {
    val sys = isDark()
    val a = s.drawerAlpha / 100f
    return when (s.drawerBg) {
        "light" -> Color(0xFFF4F7FD).copy(alpha = a) to false
        "dark" -> Color(0xFF0B1022).copy(alpha = a) to true
        "black" -> Color.Black.copy(alpha = a) to true
        "glass" -> Color(0xFF0B1022).copy(alpha = 0.45f * a) to true
        else -> Color(if (sys) 0xFF0B1022 else 0xFFF4F7FD).copy(alpha = a) to sys
    }
}

/** Eigene Gruppen, dazu auf Wunsch automatische nach der Kategorie, die die App selbst angibt (ab 2 Apps). */
fun drawerGroups(all: List<AppInfo>, s: Settings): List<Pair<String, Set<String>>> {
    if (!s.drawerAutoGroups) return s.groups
    val cats = listOf(
        android.content.pm.ApplicationInfo.CATEGORY_GAME to t("Spiele", "Games"), android.content.pm.ApplicationInfo.CATEGORY_SOCIAL to t("Soziales", "Social"),
        android.content.pm.ApplicationInfo.CATEGORY_AUDIO to t("Musik", "Music"), android.content.pm.ApplicationInfo.CATEGORY_VIDEO to t("Video", "Video"),
        android.content.pm.ApplicationInfo.CATEGORY_IMAGE to t("Fotos", "Photos"), android.content.pm.ApplicationInfo.CATEGORY_NEWS to t("Nachrichten", "News"),
        android.content.pm.ApplicationInfo.CATEGORY_MAPS to t("Karten", "Maps"), android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY to t("Produktivität", "Productivity"),
    )
    val by = all.filter { it.key !in s.hidden }.groupBy { it.category }
    val auto = cats.mapNotNull { (c, name) -> by[c]?.takeIf { it.size >= 2 }?.let { name to it.map { a -> a.key }.toSet() } }
    return s.groups + auto.filter { a -> s.groups.none { it.first == a.first } }
}

/** Ohne ausgeblendete, nach Tab gefiltert, sortiert wie eingestellt. */
private fun drawerApps(all: List<AppInfo>, s: Settings, groups: List<Pair<String, Set<String>>>, tab: String, usage: Map<String, Pair<Int, Long>>): List<AppInfo> {
    val visible = all.filter { it.key !in s.hidden }
    val inTab = when (tab) {
        "" -> visible
        WORK_TAB -> visible.filter { it.user != Apps.myUser }
        else -> groups.firstOrNull { it.first == tab }?.second?.let { keys -> visible.filter { it.key in keys } } ?: visible
    }
    return when (s.drawerSort) {
        "new" -> inTab.sortedByDescending { it.installed }
        "used" -> inTab.sortedByDescending { usage[it.key]?.first ?: 0 } // stabil: bei gleicher Nutzung bleibt A–Z
        else -> if (s.names.isEmpty()) inTab else java.text.Collator.getInstance().let { c -> inTab.sortedWith { a, b -> c.compare(Apps.label(a), Apps.label(b)) } }
    }
}

private const val WORK_TAB = "\u0000work"

@Composable
fun Drawer(state: HomeState, scope: CoroutineScope) {
    // Nur „offen oder zu“ löst Neuaufbau aus; die Position liest allein die Grafikebene (kein Neuaufbau je Bild)
    val open by remember(state) { derivedStateOf { state.drawer > 0f } }
    if (!open && state.drag?.fromDrawer != true) return
    val s = Store.settings.value
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val (bg, dark) = drawerLook(s)
    val all = Apps.list.value
    val usage = Usage.data.value
    var tab by remember { mutableStateOf("") }
    val hasWork = remember(all) { all.any { it.user != Apps.myUser } }
    val folders = s.drawerGroups == "folders" && s.drawerStyle != "pages"
    val groups = remember(all, s.groups, s.drawerAutoGroups, s.hidden) { drawerGroups(all, s) }
    val groupTabs = if (folders) emptyList() else groups
    val tabs = buildList { if (groupTabs.isNotEmpty() || hasWork) { add("" to t("Alle", "All")); groupTabs.forEach { add(it.first to it.first) }; if (hasWork) add(WORK_TAB to t("Arbeit", "Work")) } }
    var openGroup by remember { mutableStateOf<String?>(null) }
    // Zurück schließt zuerst einen offenen Ordner, erst dann die App-Übersicht
    androidx.activity.compose.BackHandler(openGroup != null) { openGroup = null }
    if (tabs.none { it.first == tab }) tab = ""
    val searching = state.query.isNotBlank()
    val list = remember(all, s.hidden, s.names, s.drawerSort, groups, if (searching) "" else tab, if (s.drawerSort == "used") usage else null) {
        drawerApps(all, s, groups, if (searching) "" else tab, usage)
    }
    // Ordner der App-Übersicht: Gruppen mit mindestens einer sichtbaren App; deren Apps auf Wunsch nur im Ordner
    val tiles = remember(folders, groups, all, s.hidden, tab, searching) {
        if (!folders || searching || tab.isNotEmpty()) emptyList()
        else groups.mapNotNull { (name, keys) -> all.filter { it.key in keys && it.key !in s.hidden }.takeIf { it.isNotEmpty() }?.let { name to it } }
    }
    val inFolders = remember(tiles, s.drawerGroupHide) { if (s.drawerGroupHide) tiles.flatMap { it.second }.map { it.key }.toSet() else emptySet() }
    val shown = remember(list, state.query, s.names, inFolders) { Search.filter(list.filter { it.key !in inFolders }, state.query) { Apps.label(it) } }
    val recent = remember(usage, all, s.hidden, s.drawerRecent, s.drawerCols) {
        if (!s.drawerRecent) emptyList() else Usage.recent(s.drawerCols * 2).mapNotNull { k -> all.firstOrNull { it.key == k && it.key !in s.hidden } }.take(s.drawerCols)
    }
    val grid = rememberLazyGridState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val fromDrawerDrag = state.drag?.fromDrawer == true

    // Die Schublade entsteht bei jedem Öffnen neu: nur eine noch nicht erledigte Bitte um Fokus ausführen
    LaunchedEffect(state.focusSearch) {
        if (state.focusSearch > state.focusHandled && state.drawer > 0f) { state.focusHandled = state.focusSearch; runCatching { focus.requestFocus() } }
    }
    // Zu: Fokus weg, wieder nach oben (nicht während eine App aus der Schublade gezogen wird, sonst verschwindet sie)
    val closed = !open && state.drag == null
    LaunchedEffect(closed) { if (closed) { focusManager.clearFocus(); grid.scrollToItem(0); listState.scrollToItem(0); tab = ""; openGroup = null } }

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
                if (source == NestedScrollSource.UserInput && available.y > 0) { state.dragDrawer(available.y); return Offset(0f, available.y) }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.drawer in 0.001f..0.999f) {
                    state.settle(scope, if (available.y > 600f || state.drawer < 0.7f) 0f else 1f, available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    HomeTheme(dark) {
        val text = MaterialTheme.colorScheme.onSurface
        val spec = remember(s.drawerCols, s.drawerIconScale, state.geo.width, state.geo.cellW, density, s.drawerStyle) {
            val g = state.geo
            val home = minOf(g.cellW * g.unit / density.density * 0.64f, 64f)
            val drawer = g.width / density.density / s.drawerCols * 0.64f
            val base = if (s.drawerStyle == "list") 40f else minOf(home, drawer)
            val dp = (base * s.drawerIconScale / 100f).coerceIn(24f, 96f)
            IconSpec(dp.dp, (dp * density.density).roundToInt())
        }
        val gap = when (s.drawerSpacing) { "compact" -> 4.dp; "wide" -> 18.dp; else -> 10.dp }
        val search = @Composable {
            SearchField(state, shown, focus, text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { a ->
                Apps.launch(ctx, a.pkg, a.cls, a.serial); state.closeDrawer(scope)
            }
        }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = (1f - state.drawer) * state.geo.height; alpha = if (fromDrawerDrag) 0f else 1f }
                .background(bg)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                if (s.drawerSearch == "top") search()
                if (tabs.isNotEmpty() && state.query.isEmpty()) TabRow(tabs, tab, text) { tab = it }
                Box(Modifier.weight(1f)) {
                    val letters = s.drawerLetters && state.query.isEmpty() && shown.size > 30 && s.drawerStyle != "pages" && s.drawerSort == "az"
                    val app = @Composable { a: AppInfo, list: Boolean -> DrawerApp(a, spec, s.drawerLabels, text, state, scope, haptic, list, gap) }
                    when {
                        s.drawerStyle == "list" -> LazyColumn(
                            state = listState, modifier = Modifier.fillMaxSize().nestedScroll(nested),
                            contentPadding = PaddingValues(start = 8.dp, end = if (letters) 26.dp else 8.dp, bottom = 16.dp),
                        ) {
                            if (recent.isNotEmpty() && state.query.isEmpty() && tab.isEmpty()) {
                                item { SectionTitle(t("Zuletzt benutzt", "Recently used"), text) }
                                items(recent, key = { "recent:" + it.key }) { app(it, true) }
                                item { SectionTitle(t("Alle Apps", "All apps"), text) }
                            }
                            if (searching && s.searchCalc) item(key = "calc") { CalcRow(state.query, text) }
                            items(tiles, key = { "group:" + it.first }) { (name, apps) -> GroupTile(name, apps, spec, text, true, gap) { openGroup = name } }
                            items(shown, key = { it.key }) { app(it, true) }
                            if (searching) item(key = "extras") { SearchExtras(state.query, text) }
                        }
                        s.drawerStyle == "pages" && state.query.isEmpty() -> PagedApps(shown, s, state, scope, spec, app, gap)
                        else -> LazyVerticalGrid(
                            GridCells.Fixed(s.drawerCols), state = grid,
                            contentPadding = PaddingValues(start = 8.dp, end = if (letters) 26.dp else 8.dp, bottom = 16.dp),
                            modifier = Modifier.fillMaxSize().nestedScroll(nested),
                        ) {
                            if (recent.isNotEmpty() && state.query.isEmpty() && tab.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(t("Zuletzt benutzt", "Recently used"), text) }
                                items(recent, key = { "recent:" + it.key }) { app(it, false) }
                                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(t("Alle Apps", "All apps"), text) }
                            }
                            if (searching && s.searchCalc) item(key = "calc", span = { GridItemSpan(maxLineSpan) }) { CalcRow(state.query, text) }
                            items(tiles, key = { "group:" + it.first }) { (name, apps) -> GroupTile(name, apps, spec, text, false, gap) { openGroup = name } }
                            items(shown, key = { it.key }) { app(it, false) }
                            if (searching) item(key = "extras", span = { GridItemSpan(maxLineSpan) }) { SearchExtras(state.query, text) }
                        }
                    }
                    if (letters) Letters(shown, recent.size.let { if (it > 0 && tab.isEmpty()) it + 2 else 0 } + tiles.size, grid, listState, s.drawerStyle == "list", scope, text, Modifier.align(Alignment.CenterEnd))
                }
                if (s.drawerSearch == "bottom") search()
            }
            tiles.firstOrNull { it.first == openGroup }?.let { (name, apps) ->
                val sorted = remember(apps, s.names) { java.text.Collator.getInstance().let { c -> apps.sortedWith { a, b -> c.compare(Apps.label(a), Apps.label(b)) } } }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { openGroup = null } },
                    contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(24.dp).widthIn(max = 400.dp).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surface)
                            .pointerInput(Unit) { detectTapGestures { } }.padding(16.dp),
                    ) {
                        Text(name, color = MaterialTheme.colorScheme.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
                        LazyVerticalGrid(GridCells.Fixed(minOf(4, s.drawerCols)), Modifier.heightIn(max = 440.dp)) {
                            items(sorted, key = { "in:" + it.key }) { a -> DrawerApp(a, spec, true, MaterialTheme.colorScheme.onSurface, state, scope, haptic, false, gap) }
                        }
                    }
                }
            }
        }
    }
}

/** Ordner der App-Übersicht: die ersten vier Apps wie auf dem Startbildschirm, darunter der Name. */
@Composable
private fun GroupTile(name: String, apps: List<AppInfo>, spec: IconSpec, text: Color, list: Boolean, gap: androidx.compose.ui.unit.Dp, onOpen: () -> Unit) {
    val face = @Composable {
        Box(Modifier.size(spec.dp).clip(iconShape(spec.dp)).background(text.copy(alpha = 0.14f)).padding(spec.dp * 0.15f)) {
            Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize()) {
                for (row in apps.take(4).chunked(2)) Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize().weight(1f)) {
                    for (a in row) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        appIcon(a.pkg, a.cls, a.serial, spec.px)?.let { Image(it.bitmap, null, Modifier.size(spec.dp * 0.32f)) }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
                if (apps.size <= 2) Box(Modifier.weight(1f))
            }
        }
    }
    if (list) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(horizontal = 10.dp, vertical = gap / 2 + 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        face()
        Text(name, color = text, fontSize = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical = gap).clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen), horizontalAlignment = Alignment.CenterHorizontally) {
        face()
        Text(name, color = text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
    }
}

@Composable
private fun SearchField(state: HomeState, shown: List<AppInfo>, focus: FocusRequester, text: Color, modifier: Modifier, onFirst: (AppInfo) -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.surfaceVariant).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Search, null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (state.query.isEmpty()) Text(t("Apps suchen", "Search apps"), color = c.onSurfaceVariant, fontSize = 16.sp)
            val field = rememberTextFieldState(state.query)
            // Beide Richtungen abgleichen: Tippen setzt die Suche, Schließen der Übersicht leert das Feld
            LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect { if (it != state.query) state.query = it } }
            LaunchedEffect(state.query) { if (field.text.toString() != state.query) field.setTextAndPlaceCursorAtEnd(state.query) }
            BasicTextField(
                field,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = InputTransformation.maxLengthTrim(60),
                textStyle = TextStyle(color = text, fontSize = 16.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                onKeyboardAction = { shown.firstOrNull()?.let(onFirst) ?: webSearch(ctx, state.query) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (state.query.isNotEmpty()) Icon(Ic.Close, t("Leeren", "Clear"), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp).clickable { state.query = "" })
    }
}

@Composable
private fun TabRow(tabs: List<Pair<String, String>>, selected: String, text: Color, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        items(tabs.size) { i ->
            val (k, label) = tabs[i]
            val on = k == selected
            Text(
                label, color = if (on) MaterialTheme.colorScheme.onPrimary else text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onSelect(k) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, text: Color) {
    Text(title.uppercase(), color = text.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 4.dp))
}

/** Schublade als waagrechte Seiten mit Punkten darunter. */
@Composable
private fun PagedApps(
    apps: List<AppInfo>, s: Settings, state: HomeState, scope: CoroutineScope, spec: IconSpec, app: @Composable (AppInfo, Boolean) -> Unit,
    gap: androidx.compose.ui.unit.Dp,
) {
    // Senkrecht ziehen schließt die Schublade (der Pager selbst blättert nur waagrecht)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        detectVerticalDragGestures(
            onVerticalDrag = { c, dy -> if (dy > 0 || state.drawer < 1f) { c.consume(); state.dragDrawer(dy) } },
            onDragEnd = { state.settle(scope, if (state.drawer < 0.8f) 0f else 1f, 0f) },
            onDragCancel = { state.settle(scope, if (state.drawer < 0.8f) 0f else 1f, 0f) },
        )
    }) {
        // Reihenhöhe wie ein Eintrag wirklich ist: Abstand oben und unten, Symbol, Name (6 dp + eine Zeile)
        val rowH = gap * 2 + spec.dp + if (s.drawerLabels) 6.dp + with(LocalDensity.current) { 16.sp.toDp() } else 0.dp
        val rows = ((maxHeight - 28.dp) / rowH).toInt().coerceAtLeast(2)
        val perPage = rows * s.drawerCols
        val pageCount = ((apps.size + perPage - 1) / perPage).coerceAtLeast(1)
        val pager = androidx.compose.foundation.pager.rememberPagerState { pageCount }
        Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f)) { p ->
                Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    for (row in apps.drop(p * perPage).take(perPage).chunked(s.drawerCols)) Row(Modifier.fillMaxWidth()) {
                        for (a in row) Box(Modifier.weight(1f)) { app(a, false) }
                        repeat(s.drawerCols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                repeat(pageCount) { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(if (i == pager.currentPage) 7.dp else 6.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (i == pager.currentPage) 0.9f else 0.35f)))
                }
            }
        }
    }
}

@Composable
private fun DrawerApp(
    app: AppInfo, spec: IconSpec, labels: Boolean, text: Color, state: HomeState, scope: CoroutineScope,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback, list: Boolean = false, gap: androidx.compose.ui.unit.Dp = 10.dp,
) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val counts = Badges.counts.value
    val s = Store.settings.value
    val badge = if (s.badges == "off" || !s.badgeDrawer) 0 else counts[Badges.key(app.pkg, app.serial)] ?: 0
    val gestures = Modifier.itemGestures(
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
    )
    if (list) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(gestures).padding(horizontal = 10.dp, vertical = gap / 2 + 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(spec.dp)) {
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec, badge)
            if (badge == 0 && app.pkg == BuildConfig.APPLICATION_ID) UpdateDot(spec.dp)
        }
        val fresh = s.drawerNew && Apps.recent(app) && app.key !in Usage.data.value
        Text(Apps.label(app), color = text, fontSize = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp).weight(1f, fill = false))
        if (fresh) Text(t("Neu", "New"), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical = gap).then(gestures), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(spec.dp)) {
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec, badge)
            if (badge == 0 && app.pkg == BuildConfig.APPLICATION_ID) UpdateDot(spec.dp)
        }
        // Neu installiert: kleiner Punkt vor dem Namen, bis die App einmal geöffnet wurde
        val fresh = s.drawerNew && Apps.recent(app) && app.key !in Usage.data.value
        if (labels) Text(
            (if (fresh) "• " else "") + Apps.label(app), color = text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** Tippen oder darüber ziehen springt zum Buchstaben. */
@Composable
private fun Letters(
    apps: List<AppInfo>, offset: Int, grid: androidx.compose.foundation.lazy.grid.LazyGridState, list: androidx.compose.foundation.lazy.LazyListState,
    isList: Boolean, scope: CoroutineScope, text: Color, modifier: Modifier,
) {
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
            scope.launch { if (isList) list.scrollToItem(first[i].second + offset) else grid.scrollToItem(first[i].second + offset) }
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
