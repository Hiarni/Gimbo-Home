package dev.hiarni.gimbo.home

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.Normalizer
import kotlin.math.roundToInt

/** Ohne Groß/Klein und Akzente; Treffer am Anfang vor Wortanfang vor irgendwo. */
object Search {
    // Gemerkt: jeder Tastendruck vergleicht mit allen Namen, die sich dabei nicht ändern (LruCache ist threadsicher)
    private val normed = android.util.LruCache<String, String>(2048)
    fun norm(s: String): String = normed.get(s) ?: fold(s).also { normed.put(s, it) }
    fun forget() = normed.evictAll()

    /**
     * Klein, Akzente weg (é → e), ß → ss, ø → o … Zeichen über/unter den Buchstaben nur bei lateinischer, griechischer, kyrillischer
     * Schrift und den freiwilligen Vokalzeichen in Arabisch und Hebräisch: in Hindi,
     * Thai und ähnlichen sind die Zeichen Vokale, ohne sie träfe „गु“ jeden Namen mit „ग“ und die Liste würde beim Tippen nicht kleiner.
     */
    internal fun fold(s: String): String {
        val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        val out = StringBuilder(d.length)
        var strip = false
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.getType(cp) == Character.NON_SPACING_MARK.toInt()) { if (!strip) out.appendCodePoint(cp); continue }
            val script = Character.UnicodeScript.of(cp)
            strip = script == Character.UnicodeScript.LATIN || script == Character.UnicodeScript.GREEK || script == Character.UnicodeScript.CYRILLIC ||
                script == Character.UnicodeScript.ARABIC || script == Character.UnicodeScript.HEBREW
            when (cp) {
                'ß'.code -> out.append("ss")
                'ø'.code -> out.append('o')
                'ł'.code -> out.append('l')
                'đ'.code -> out.append('d')
                'æ'.code -> out.append("ae")
                'œ'.code -> out.append("oe")
                else -> out.appendCodePoint(cp)
            }
        }
        return out.toString()
    }

    /** 0 = Anfang, 1 = Wortanfang, 2 = irgendwo, -1 = kein Treffer. */
    fun rank(label: String, query: String): Int {
        val q = norm(query.trim())
        if (q.isEmpty()) return 0
        val l = norm(label)
        val i = matchAt(l, q)
        return when {
            i < 0 -> if (initials(l).startsWith(q) && q.length >= 2) 2 else -1
            i == 0 -> 0
            !l[i - 1].isLetterOrDigit() -> 1
            else -> 2
        }
    }

    /** Beste Fundstelle von [q] in [l] (beide normiert): Anfang, sonst ein Wortanfang, sonst die erste („fo“ in „Firefox Focus“ → „Focus“). */
    fun matchAt(l: String, q: String): Int {
        val first = l.indexOf(q)
        var j = first
        while (j > 0) {
            if (!l[j - 1].isLetterOrDigit()) return j
            j = l.indexOf(q, j + 1)
        }
        return first
    }

    /** „Google Maps“ → „gm“: Suche nach Anfangsbuchstaben. */
    private fun initials(l: String) = l.split(' ', '-', '_', '.').filter { it.isNotEmpty() }.joinToString("") { it.take(1) }

    fun <T> filter(list: List<T>, query: String, label: (T) -> String): List<T> {
        if (query.isBlank()) return list
        return list.map { it to rank(label(it), query) }.filter { it.second >= 0 }.sortedBy { it.second }.map { it.first }
    }

    /**
     * Trotz Tippfehler gemeint („watsapp“ → „WhatsApp“, „gmial“ → „Gmail“): ab 5 Zeichen ein Fehler, ab 8 zwei. Verglichen wird mit dem
     * ganzen Namen und jedem Wort darin, auch nur mit deren Anfang. Kleinere Werte passen besser, null heißt nicht gemeint.
     */
    internal fun near(label: String, query: String): Int? {
        val q = norm(query.trim()).filter { it != ' ' }
        if (q.length < 5) return null
        val max = if (q.length >= 8) 2 else 1
        val l = norm(label)
        return (l.split(' ', '-', '_', '.').filter { it.isNotEmpty() } + l.filter { it != ' ' }).distinct().mapNotNull { w ->
            (q.length - max..q.length + max).filter { it in 1..w.length }.plus(w.length).distinct().minOfOrNull { n -> typos(w.substring(0, n), q, max) }
        }.minOrNull()?.takeIf { it <= max }
    }

    /** Zahl der Tippfehler (falscher, fehlender, doppelter oder vertauschter Buchstabe); mehr als [max] nur als „zu viele“. */
    private fun typos(a: String, b: String, max: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        var before = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
            }
            before = last
            last = row
        }
        return last[b.length]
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

private val AUTO_GROUPS = listOf(
    Triple(android.content.pm.ApplicationInfo.CATEGORY_GAME, "Spiele", "Games"), Triple(android.content.pm.ApplicationInfo.CATEGORY_SOCIAL, "Soziales", "Social"),
    Triple(android.content.pm.ApplicationInfo.CATEGORY_AUDIO, "Musik", "Music"), Triple(android.content.pm.ApplicationInfo.CATEGORY_VIDEO, "Video", "Video"),
    Triple(android.content.pm.ApplicationInfo.CATEGORY_IMAGE, "Fotos", "Photos"), Triple(android.content.pm.ApplicationInfo.CATEGORY_NEWS, "Nachrichten", "News"),
    Triple(android.content.pm.ApplicationInfo.CATEGORY_MAPS, "Karten", "Maps"), Triple(android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY, "Produktivität", "Productivity"),
)

/** Schlüssel für Symbol und Farbe einer Gruppe; automatische Gruppen nach Kategorie, damit ein Sprachwechsel nichts verliert. */
fun groupKey(name: String): String = AUTO_GROUPS.firstOrNull { name == it.second || name == it.third }?.let { "group:cat${it.first}" } ?: "group:$name"

/** Eigene Gruppen, dazu auf Wunsch automatische nach der Kategorie, die die App selbst angibt (ab 2 Apps). */
fun drawerGroups(all: List<AppInfo>, s: Settings): List<Pair<String, Set<String>>> {
    if (!s.drawerAutoGroups) return s.groups
    val cats = AUTO_GROUPS.map { (c, de, en) -> c to t(de, en) }
    val by = all.filter { it.key !in s.hidden }.groupBy { it.category }
    val auto = cats.mapNotNull { (c, name) -> by[c]?.takeIf { it.size >= 2 }?.let { name to it.map { a -> a.key }.toSet() } }
    // Über die Kategorie vergleichen wie groupKey: eine eigene Gruppe „Spiele“ ersetzt nach dem Sprachwechsel auch „Games“
    return s.groups + auto.filter { a -> s.groups.none { groupKey(it.first) == groupKey(a.first) } }
}

/** Eigene Reihenfolge: bekannte nach [order], noch nicht einsortierte (neu installiert) A–Z davor oder dahinter. */
fun <T> customOrder(list: List<T>, key: (T) -> String, order: List<String>, newTop: Boolean, az: (List<T>) -> List<T>): List<T> {
    val idx = order.withIndex().associate { it.value to it.index }
    val (known, fresh) = list.partition { key(it) in idx }
    val sorted = known.sortedBy { idx[key(it)] }
    return if (newTop) az(fresh) + sorted else sorted + az(fresh)
}

/** Ohne ausgeblendete, nach Tab gefiltert, sortiert wie eingestellt. */
private fun drawerApps(all: List<AppInfo>, s: Settings, groups: List<Pair<String, Set<String>>>, tab: String, usage: Map<String, Pair<Int, Long>>): List<AppInfo> {
    val visible = all.filter { it.key !in s.hidden }
    val inTab = when (tab) {
        "" -> visible
        WORK_TAB -> visible.filter { it.user != Apps.myUser }
        SPACE_TAB -> emptyList()
        // Gezielt zugeordnete ausgeblendete Apps stehen in ihrer Gruppe, außer die Liste ist geschützt
        else -> groups.firstOrNull { it.first == tab }?.second?.let { keys -> all.filter { it.key in keys && (it.key !in s.hidden || !s.protectHidden) } } ?: visible
    }
    fun az(l: List<AppInfo>) = if (s.names.isEmpty()) l else java.text.Collator.getInstance().let { c -> l.sortedWith { a, b -> c.compare(Apps.label(a), Apps.label(b)) } }
    return when (s.drawerSort) {
        // Stabil sortiert: bei Gleichstand bleibt A–Z, mit den eigenen Namen
        "new" -> az(inTab).sortedByDescending { it.installed }
        "used" -> az(inTab).sortedByDescending { usage[it.key]?.first ?: 0 }
        "custom" -> customOrder(inTab, { it.key }, s.drawerOrder, s.drawerNewTop, ::az)
        else -> az(inTab)
    }
}

private const val WORK_TAB = "\u0000work"
/** Vertrauliches Profil: eigener Reiter nur in der Darstellung „Seiten“, sonst steht es unter der Liste. */
private const val SPACE_TAB = "\u0000space"

/** Spalten der Übersicht: im Querformat mehr, damit die Kacheln so breit bleiben wie hochkant; auf Tablets nach der Breite. */
@Composable
private fun drawerColumns(s: Settings): Int {
    val c = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    return drawerColumns(s.drawerCols, c.width / density, c.height / density)
}

internal fun drawerColumns(cols: Int, wDp: Float, hDp: Float): Int {
    val turned = if (wDp > hDp && hDp > 0f) wDp / hDp else 1f
    // Eingestellt ist die Zahl für ein Handy: ein Tablet zeigt auf derselben Breite gleich viele
    val large = if (minOf(wDp, hDp) >= 600f) wDp / 520f else 1f
    return (cols * maxOf(turned, large)).toInt().coerceIn(cols, 12)
}

@Composable
fun Drawer(state: HomeState, scope: CoroutineScope) {
    // Nur „offen oder zu“ löst Neuaufbau aus; die Position liest allein die Grafikebene (kein Neuaufbau je Bild)
    val open by remember(state) { derivedStateOf { state.drawer > 0f } }
    // Zu (auch per Wischen oder Home-Taste): beim nächsten Öffnen nicht wieder im Bearbeiten-Modus
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (!open && wasOpen) { state.drawerEdit = false; state.searchScope = SearchScope.ALL; state.scopeFromHome = false; state.searchFocused = false }; wasOpen = open }
    if (!open && state.drag?.fromDrawer != true) return
    val s = Store.settings.value
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val (bg, dark) = drawerLook(s)
    val all = Apps.list.value
    val usage = Usage.data.value
    var tab by remember { mutableStateOf("") }
    // Reiter nur mit mindestens einer App, die darin auch erscheint (sonst verriete ein leerer Reiter eine geschützte Gruppe)
    val hasWork = remember(all, s.hidden) { all.any { it.user != Apps.myUser && it.key !in s.hidden } }
    val folders = s.drawerGroups == "folders" && s.drawerStyle != "pages"
    val groups = remember(all, s.groups, s.drawerAutoGroups, s.hidden) { drawerGroups(all, s) }
    val groupTabs = if (folders) emptyList() else groups.filter { (_, keys) -> all.any { it.key in keys && (it.key !in s.hidden || !s.protectHidden) } }
    val space = Spaces.now.value
    val spaceTab = s.drawerStyle == "pages" && space != null && showsSpace(space.open, space.entryHidden, "", 0)
    val tabs = buildList { if (groupTabs.isNotEmpty() || hasWork || spaceTab) { add("" to t("Alle", "All")); groupTabs.forEach { add(it.first to it.first) }; if (hasWork) add(WORK_TAB to t("Arbeit", "Work")); if (spaceTab) add(SPACE_TAB to t("Vertraulich", "Private")) } }
    var openGroup by remember { mutableStateOf<String?>(null) }
    // Lage der zuletzt geöffneten Gruppen-Kachel: für „Geöffneter Ordner: beim Ordnersymbol“
    var groupAt by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Zurück schließt zuerst einen offenen Ordner, erst dann die App-Übersicht
    // Ein offenes Menü einer App darin geht vor (schließt die Activity über state.back)
    androidx.activity.compose.BackHandler(openGroup != null && state.menu == null) { openGroup = null }
    if (tabs.none { it.first == tab }) tab = ""
    val searching = state.query.isNotBlank()
    // Wer bei offenem Gruppen-Ordner tippt, sucht: der Ordner schließt, statt unsichtbar offen zu bleiben
    androidx.compose.runtime.LaunchedEffect(searching) { if (searching) openGroup = null }
    val list = remember(all, s.hidden, s.protectHidden, s.names, s.drawerSort, s.drawerOrder, s.drawerNewTop, groups, if (searching) "" else tab, if (s.drawerSort == "used") usage else null) {
        drawerApps(all, s, groups, if (searching) "" else tab, usage)
    }
    // Ordner der App-Übersicht: Gruppen mit mindestens einer sichtbaren App; deren Apps auf Wunsch nur im Ordner
    val tiles = remember(folders, groups, all, s.hidden, s.protectHidden, tab, searching, s.drawerSort, s.drawerOrder, s.drawerNewTop, s.names, usage.takeIf { s.drawerSort == "used" }) {
        if (!folders || searching || tab.isNotEmpty()) emptyList()
        else {
            // In der Reihenfolge der Übersicht (Sortieren), Symbol und geöffneter Ordner gleich; ausgeblendete ans Ende nach Namen
            val order = drawerApps(all, s, groups, "", usage).withIndex().associate { it.value.key to it.index }
            val c = java.text.Collator.getInstance()
            val cmp = compareBy<AppInfo> { order[it.key] ?: Int.MAX_VALUE }.then { a, b -> c.compare(Apps.label(a), Apps.label(b)) }
            // Eigens zugeordnete Apps stehen auch ausgeblendet in ihrer Gruppe (automatische Gruppen enthalten keine ausgeblendeten)
            groups.mapNotNull { (name, keys) -> all.filter { it.key in keys && (it.key !in s.hidden || !s.protectHidden) }.takeIf { it.isNotEmpty() }?.let { name to it.sortedWith(cmp) } }
        }
    }
    // Fällt die Kachel des offenen Ordners weg (letzte App ausgeblendet oder deinstalliert), schließt er, statt unsichtbar Zurück zu schlucken
    androidx.compose.runtime.LaunchedEffect(tiles, openGroup) { if (openGroup != null && tiles.none { it.first == openGroup }) openGroup = null }
    val inFolders = remember(tiles, s.drawerGroupHide) { if (s.drawerGroupHide) tiles.flatMap { it.second }.map { it.key }.toSet() else emptySet() }
    // Beim Suchen auf Wunsch auch die ausgeblendeten Apps; mit einem Filter auf eine andere Art gar keine
    val scope0 = SearchScope.effective(state.searchScope, s)
    val appsWanted = !searching || scope0 == SearchScope.ALL || scope0 == SearchScope.APPS
    val shown = remember(list, state.query, s.names, inFolders, s.searchHidden, s.protectHidden, s.hidden, all, appsWanted) {
        val pool = if (searching && s.searchHidden && !s.protectHidden) list + all.filter { it.key in s.hidden } else list
        if (!appsWanted) emptyList() else Search.filter(pool.filter { it.key !in inFolders }, state.query) { Apps.label(it) }
    }
    // Vertrauliches Profil: eigener Abschnitt unter allen Apps, beim Suchen nur entsperrt oder über seinen Namen
    val secret = Spaces.apps.value
    val spaceApps = remember(secret, state.query, appsWanted) { if (!appsWanted) emptyList() else spaceHits(secret, state.query) { l, q -> Search.filter(l, q) { it.label } } }
    val spaceShown = space?.takeIf { (searching && appsWanted || tab == SPACE_TAB || tab.isEmpty() && s.drawerStyle != "pages") && showsSpace(it.open, it.entryHidden, state.query, spaceApps.size) }
    val extrasWanted = searching && scope0 != SearchScope.APPS
    // Außerhalb der Liste: Wegscrollen verwirft die Abschnitte nicht und fragt nicht neu ab
    val found = if (extrasWanted) rememberSearchFound(state.query, state) else null
    // Befehle („timer 10 min“, „navi anna“) nur ohne Filter; ein Datum oder eine Uhrzeit steht statt des Rechenergebnisses
    val cmd = if (searching && scope0 == SearchScope.ALL) rememberCommand(state.query) else null
    val calcWanted = searching && s.searchCalc && scope0 == SearchScope.ALL && cmd !is Cmd.Info
    // Vertippt? Nur wenn sonst keine App passt und die Eingabe nichts anderes meint
    val near = remember(list, state.query, s.names, inFolders, s.searchHidden, s.protectHidden, s.hidden, all, appsWanted, s.searchTypos, shown.isEmpty(), spaceApps.isEmpty(), cmd == null) {
        if (!searching || !appsWanted || !s.searchTypos || shown.isNotEmpty() || spaceApps.isNotEmpty() || cmd != null || namesSpace(state.query)) emptyList()
        else (if (s.searchHidden && !s.protectHidden) list + all.filter { it.key in s.hidden } else list).filter { it.key !in inFolders }
            .mapNotNull { a -> Search.near(Apps.label(a), state.query)?.let { a to it } }.sortedBy { it.second }.take(NEAR_MAX).map { it.first }
    }
    val hits = shown.ifEmpty { near }
    val appsHead = searching && hits.isNotEmpty()
    val appsTitle = if (shown.isEmpty()) t("Meintest du", "Did you mean") else t("Apps", "Apps")
    // In der Liste stehen die Apps oben als Symbolreihen zu fünft, sonst in den Spalten der Übersicht
    val cols = drawerColumns(s)
    val perRow = if (s.drawerStyle == "list") 5 else cols
    val topCount = perRow * s.drawerTopRows
    val recent = remember(usage, all, s.hidden, s.drawerRecent, topCount, s.drawerTopKind) {
        if (!s.drawerRecent) emptyList() else {
            // Erst über alle Einträge filtern: deinstallierte oder ausgeblendete Apps dürfen den Platz nicht belegen
            val byKey = all.associateBy { it.key }
            val keys = if (s.drawerTopKind == "frequent") Usage.frequent(Int.MAX_VALUE) else Usage.recent(Int.MAX_VALUE)
            keys.asSequence().filter { it !in s.hidden }.mapNotNull { byKey[it] }.take(topCount).toList()
        }
    }
    val topTitle = if (s.drawerTopKind == "frequent") t("Meistgenutzt", "Most used") else t("Zuletzt benutzt", "Recently used")
    val showTop = recent.isNotEmpty() && !searching && tab.isEmpty()
    val card = s.drawerTopStyle == "card"
    // Einträge vor der eigentlichen Liste, für die Buchstabenleiste
    val topRows = remember(recent, perRow) { recent.chunked(perRow) }
    val lead = if (!showTop) 0 else (if (s.drawerHeaders) 2 else 1) + (if (card) 1 else topRows.size)
    val grid = rememberLazyGridState()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Neue Suche, anderer Filter oder Reiter: von oben, sonst hielte die Liste die vorige oberste App fest und die besten Treffer lägen darüber
    // Getrennt: der Zustand des gerade nicht gezeigten Stils wird nie gemessen und wartet darauf für immer
    LaunchedEffect(state.query, tab, state.searchScope) {
        // Nicht während eine App aus der Übersicht gezogen wird: beim Zuklappen springt der Filter zurück, und hochscrollen
        // würfe die gezogene Kachel aus der Liste (das Ziehen bräche ab)
        if (state.drag?.fromDrawer == true) return@LaunchedEffect
        launch { grid.scrollToItem(0) }; launch { listState.scrollToItem(0) }
    }
    val focus = remember { FocusRequester() }
    val fromDrawerDrag = state.drag?.fromDrawer == true

    // Die Schublade entsteht bei jedem Öffnen neu: nur eine noch nicht erledigte Bitte um Fokus ausführen
    var wanted by remember { mutableStateOf(false) }
    LaunchedEffect(state.focusSearch) {
        if (state.focusSearch > state.focusHandled && state.drawer > 0f) {
            state.focusHandled = state.focusSearch
            wanted = true
            // Ein ausgeblendetes Feld muss erst entstehen, bevor es den Fokus bekommt
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
    }
    // Bearbeiten-Modus aus einem offenen Gruppen-Ordner: der Ordner geht zu, sonst läge er darüber
    LaunchedEffect(state.drawerEdit) { if (state.drawerEdit) openGroup = null }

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

    HomeTheme(dark, onLight = !dark) {
        val text = MaterialTheme.colorScheme.onSurface
        val windowW = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
        val spec = remember(cols, s.drawerIconScale, windowW, state.geo.cellW, density, s.drawerStyle) {
            val g = state.geo
            val home = minOf(g.cellW * g.unit / density.density * 0.64f, iconCap(minOf(g.width, g.height) / density.density))
            val drawer = windowW / density.density / cols * 0.64f
            val base = if (s.drawerStyle == "list") 40f else minOf(home, drawer)
            val dp = (base * s.drawerIconScale / 100f).coerceIn(24f, 96f)
            IconSpec(dp.dp, (dp * density.density).roundToInt())
        }
        val gap = when (s.drawerSpacing) { "compact" -> 4.dp; "wide" -> 18.dp; else -> 10.dp }
        // Auf Tablets nicht breiter als eine Seite: Suchfeld, Listenzeilen und Treffer bleiben mittig lesbar
        val inset = sidePad((windowW / density.density).dp, 0.dp)
        val cellDp = windowW / density.density / cols
        // Beim Suchen stehen die Apps in derselben Spalte wie die übrigen Treffer
        val hitCols = (cols * (1f - 2 * inset.value * density.density / windowW.coerceAtLeast(1))).roundToInt().coerceAtLeast(3)
        // Eingabetaste, bevor Kontakte und Karten-App feststehen: gemerkt und gleich danach ausgeführt
        var entered by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(entered, found, state.query, cmd) {
            val q = entered ?: return@LaunchedEffect
            if (q == state.query && cmd != null && waits(cmd, q, found)) return@LaunchedEffect
            entered = null
            if (q != state.query || cmd == null) return@LaunchedEffect
            val run = actionsOf(ctx, cmd, q, found).firstOrNull()?.run
            if (run != null) run() else if (s.searchWeb && !namesSpace(q)) { Recent.add(q); webSearch(ctx, q) }
        }
        val search = @Composable {
            SearchField(state, if (spaceShown == null || namesSpace(state.query)) shown else shown + spaceApps, focus, text, Modifier.padding(horizontal = inset + 16.dp, vertical = 10.dp), { b -> Actions.run(ctx, b, state.ui(scope)) }, { a ->
                Apps.launch(ctx, a.pkg, a.cls, a.serial); state.closeDrawer(scope)
            }) {
                when {
                    cmd == null -> false
                    // Nur eine Auskunft: Tastatur weg, die Karte steht da
                    cmd is Cmd.Info -> true
                    waits(cmd, state.query, found) -> { entered = state.query; true }
                    else -> actionsOf(ctx, cmd, state.query, found).firstOrNull()?.run?.invoke() != null
                }
            }
        }
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = (1f - state.drawer) * state.geo.height; alpha = if (fromDrawerDrag) 0f else 1f }
                .background(bg)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars).imePadding()) {
                val where = if (s.drawerSearch == "off") (if (wanted || state.query.isNotEmpty()) "top" else "off") else s.drawerSearch
                val chips = @Composable {
                    val last = Recent.shown()
                    if (s.searchRecent && last.isNotEmpty() && state.searchFocused && !searching && scope0 == SearchScope.ALL) RecentChips(last, text, Modifier.padding(horizontal = inset)) { state.query = it }
                }
                if (where == "top") { search(); chips() }
                if (tabs.isNotEmpty() && !searching) TabRow(tabs, tab, text, s.drawerTabs) { tab = it }
                Box(Modifier.weight(1f)) {
                    val letters = s.drawerLetters && !searching && shown.size > 30 && s.drawerStyle != "pages" && s.drawerSort == "az"
                    val app = @Composable { a: AppInfo, list: Boolean -> DrawerApp(a, spec, s.drawerLabels, text, state, scope, haptic, list, gap, cellDp) }
                    when {
                        s.drawerStyle == "list" -> LazyColumn(
                            state = listState, modifier = Modifier.fillMaxSize().nestedScroll(nested),
                            contentPadding = PaddingValues(start = inset + 8.dp, end = inset + if (letters) 26.dp else 8.dp, bottom = 16.dp),
                        ) {
                            if (showTop) {
                                if (s.drawerHeaders) item { SectionTitle(topTitle, text) }
                                if (card) item(key = "recent") { TopCard(text) { topRows.forEach { TopRow(it, perRow, app) } } }
                                else items(topRows.size, key = { "recent:$it" }) { TopRow(topRows[it], perRow, app) }
                                item { if (s.drawerHeaders) SectionTitle(t("Alle Apps", "All apps"), text) else TopDivider(text) }
                            }
                            if (calcWanted) item(key = "calc") { CalcRow(state.query) }
                            if (cmd != null) item(key = "command") { CommandCard(cmd, state.query, found, text) }
                            if (appsHead) item(key = "apps-head") { SearchHeader(appsTitle, text) }
                            items(tiles, key = { "group:" + it.first }) { (name, apps) -> GroupTile(name, apps, spec, text, true, gap, state, cellDp) { b -> groupAt = b; openGroup = name } }
                            items(hits, key = { it.key }) { app(it, true) }
                            if (spaceShown != null) {
                                item(key = "space") { SpaceHeader(spaceShown, text) }
                                items(spaceApps, key = { "space:" + it.key }) { app(it, true) }
                            }
                            if (extrasWanted) item(key = "extras") { SearchExtras(state.query, found, text, state, scope) }
                        }
                        s.drawerStyle == "pages" && !searching && tab != SPACE_TAB -> androidx.compose.runtime.key(tab) { PagedApps(shown, s, state, scope, spec, app, gap) }
                        else -> LazyVerticalGrid(
                            GridCells.Fixed(if (searching) hitCols else cols), state = grid,
                            contentPadding = (if (searching) inset + 8.dp else 8.dp).let { PaddingValues(start = it, end = if (letters) 26.dp else it, bottom = 16.dp) },
                            modifier = Modifier.fillMaxSize().nestedScroll(nested),
                        ) {
                            if (showTop) {
                                if (s.drawerHeaders) item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(topTitle, text) }
                                if (card) item(key = "recent", span = { GridItemSpan(maxLineSpan) }) { TopCard(text) { topRows.forEach { TopRow(it, perRow, app) } } }
                                else items(topRows.size, key = { "recent:$it" }, span = { GridItemSpan(maxLineSpan) }) { TopRow(topRows[it], perRow, app) }
                                item(span = { GridItemSpan(maxLineSpan) }) { if (s.drawerHeaders) SectionTitle(t("Alle Apps", "All apps"), text) else TopDivider(text) }
                            }
                            if (calcWanted) item(key = "calc", span = { GridItemSpan(maxLineSpan) }) { CalcRow(state.query) }
                            if (cmd != null) item(key = "command", span = { GridItemSpan(maxLineSpan) }) { CommandCard(cmd, state.query, found, text) }
                            if (appsHead) item(key = "apps-head", span = { GridItemSpan(maxLineSpan) }) { SearchHeader(appsTitle, text) }
                            items(tiles, key = { "group:" + it.first }) { (name, apps) -> GroupTile(name, apps, spec, text, false, gap, state, cellDp) { b -> groupAt = b; openGroup = name } }
                            items(hits, key = { it.key }) { app(it, false) }
                            if (spaceShown != null) {
                                item(key = "space", span = { GridItemSpan(maxLineSpan) }) { SpaceHeader(spaceShown, text) }
                                items(spaceApps, key = { "space:" + it.key }) { app(it, false) }
                            }
                            if (extrasWanted) item(key = "extras", span = { GridItemSpan(maxLineSpan) }) { SearchExtras(state.query, found, text, state, scope) }
                        }
                    }
                    if (letters) Letters(shown, lead + tiles.size, grid, listState, s.drawerStyle == "list", scope, text, Modifier.align(Alignment.CenterEnd))
                }
                if (where == "bottom") { chips(); search() }
            }
            if (state.drawerEdit) {
                val apps = remember(all, s.hidden) { drawerApps(all, s, groups, "", usage) }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pointerInput(Unit) { detectTapGestures { } }
                    .windowInsetsPadding(WindowInsets.safeBars)) {
                    OrderEditor(state, apps, spec, text, perRow)
                }
            }
            tiles.firstOrNull { it.first == openGroup }?.let { (name, apps) ->
                val sorted = apps
                // Wie ein Ordner des Startbildschirms: Hintergrund, Deckkraft und Stelle aus „Geöffneter Ordner“ (ohne Dock: „unten“ = über der Navigationsleiste)
                val (panel, ink) = folderColors(s)
                val full = s.folderOpen == "full"
                val sheet = s.folderOpen == "sheet"
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (s.folderDim / 100f + if (full) 0.15f else 0f).coerceAtMost(0.9f)))
                    .pointerInput(Unit) { detectTapGestures { openGroup = null } }, contentAlignment = if (sheet) Alignment.BottomCenter else Alignment.Center) {
                    val sh = folderWindowShape(s, sheet)
                    // Spalten, Namen, Abstand und Symbolgröße wie beim Ordner des Startbildschirms
                    val inCols = folderColumns(sorted.size, s, full)
                    // Symbolstil wie in Ordnern des Startbildschirms
                    androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides s.folderIcons.ifEmpty { LocalIconStyle.current }, LocalOnLight provides lightGround(panel)) {
                    Column(
                        (if (full || sheet) Modifier else Modifier.folderPlace(s, groupAt, 0f)).folderOuter(s, full, sheet, inCols > 4).folderWindow(s, sh, panel, ink)
                            .pointerInput(name) {
                                detectTapGestures(onLongPress = {
                                    // Das Menü einer App unter dem Finger hat Vorrang, auch wenn sie inzwischen gezogen wird (das schließt ihr Menü)
                                    scope.launch {
                                        kotlinx.coroutines.delay(60)
                                        if (state.menu == null && state.drag == null && !Store.settings.value.lockLayout) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.pickGroup = name }
                                    }
                                })
                            }.then(if (sheet) Modifier.windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom)) else Modifier).padding(16.dp),
                    ) {
                        if (s.folderTitle) FolderTitle(name, s, ink)
                        // Grundgröße wie im Ordner des Startbildschirms: das Symbol im Raster, nicht das der App-Übersicht (Liste, eigene Größe)
                        val grid = state.gridIcon
                        val inSpec = remember(spec, grid, s.iconScale, s.folderIconScale) {
                            val base = if (grid > 0f) grid * 100f / s.iconScale else spec.dp.value
                            val dp = (base * s.folderIconScale / 100f).coerceIn(28f, 96f)
                            IconSpec(dp.dp, (dp * density.density).roundToInt())
                        }
                        val inGap = when (s.folderGap) { "compact" -> 4.dp; "wide" -> 14.dp; else -> 8.dp }
                        androidx.compose.foundation.layout.BoxWithConstraints(if (full) Modifier.weight(1f) else if (sheet) Modifier.weight(1f, fill = false) else Modifier.heightIn(max = 440.dp)) {
                            val inCell = maxWidth.value / inCols
                            LazyVerticalGrid(GridCells.Fixed(inCols)) {
                                items(sorted, key = { "in:" + it.key }) { a -> DrawerApp(a, inSpec, s.folderLabels, ink, state, scope, haptic, false, inGap, inCell) }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

/** Gruppe als Ordner: dieselben Bausteine wie ein Ordner des Startbildschirms (Stil, Form, Farbe, eigenes Symbol). */
fun groupFolder(name: String, apps: List<AppInfo>, icon: String?): Pair<Item, List<Item>> {
    val folder = Item(-1_000_000L - (name.hashCode().toLong() and 0xFFFFF), Kind.FOLDER, icon = icon, label = name)
    return folder to (listOf(folder) + apps.take(9).mapIndexed { i, a -> Item(-2_000_000L - i, Kind.APP, folder.id, x = i, pkg = a.pkg, cls = a.cls, user = a.serial) })
}

/** Ordner der App-Übersicht; lange drücken öffnet das Menü (Bearbeiten, Auflösen). */
@Composable
private fun GroupTile(name: String, apps: List<AppInfo>, spec: IconSpec, text: Color, list: Boolean, gap: androidx.compose.ui.unit.Dp, state: HomeState, cell: Float, onOpen: (androidx.compose.ui.geometry.Rect?) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val s = Store.settings.value
    val icon = s.icons[groupKey(name)]
    val (folder, kids) = remember(name, apps, icon) { groupFolder(name, apps, icon) }
    // Summe aller Apps der Gruppe wie bei Ordnern des Startbildschirms: steht eine App nur im Ordner, sähe man ihre Meldung sonst nirgends
    // Nur diese Kachel beobachtet ihre Zahl: eine neue Meldung baut nicht alle sichtbaren Kacheln neu auf
    val on = s.badges != "off" && s.badgeDrawer && s.badgeFolders
    val badge by remember(apps, on) { derivedStateOf { if (!on) 0 else apps.map { Badges.key(it.pkg, it.serial) }.distinct().sumOf { Badges.counts.value[it] ?: 0 } } }
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val face = @Composable { Box(Modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) { FolderIcon(folder, kids, spec, badge) } }
    val gestures = Modifier.itemGestures(
        key = "group:$name", onTap = { onOpen(bounds) },
        onLong = { b -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.menu = Menu(b, group = name) },
        canDrag = { false }, onDragStart = { _, _, _ -> }, onDrag = { }, onDragEnd = { },
        label = if (list || s.drawerLabels) null else name,
    )
    if (list) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(gestures).padding(horizontal = 10.dp, vertical = gap / 2 + 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        face()
        Text(name, color = text, fontSize = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical = gap).clip(RoundedCornerShape(16.dp)).then(gestures), horizontalAlignment = Alignment.CenterHorizontally) {
        face()
        // Namen wie bei den Apps nur, wenn eingeschaltet (in der Liste stehen sie immer da)
        if (s.drawerLabels) NameScale(cell, 100) { Text(name, color = text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp)) }
    }
}

@Composable
internal fun SearchField(state: HomeState, shown: List<AppInfo>, focus: FocusRequester, text: Color, modifier: Modifier, onButton: (String) -> Unit, onFirst: (AppInfo) -> Unit, onCommand: () -> Boolean = { false }) {
    val ctx = LocalContext.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val c = MaterialTheme.colorScheme
    val s = Store.settings.value
    val sh = barShape(s.drawerSearchShape)
    val k = s.drawerSearchAlpha / 100f
    // Farbe von Text, Lupe und Knöpfen: passend zum Stil oder fest gewählt (nie gleich der Fläche)
    val auto = if (s.drawerSearchStyle == "accent") Color.White else c.onSurfaceVariant
    val chosen = when (s.drawerSearchTint) {
        "white" -> Color.White
        "dark" -> Color(0xFF2A2F3A)
        "accent" -> Accent
        else -> auto
    }
    // Wie bei der Suchleiste: eine Farbe, die auf der Fläche kaum zu sehen wäre, weicht der passenden ([text] hebt sich vom Hintergrund ab)
    val ink = when {
        // Auf der Akzentfläche nur Akzent-Schrift unsichtbar, wie bei der Suchleiste des Startbildschirms
        s.drawerSearchStyle == "accent" -> if (s.drawerSearchTint == "accent") auto else chosen
        s.drawerSearchTint == "accent" -> chosen
        kotlin.math.abs(chosen.luminance() - text.luminance()) > 0.5f -> auto
        else -> chosen
    }
    val typed = if (s.drawerSearchTint == "auto") (if (s.drawerSearchStyle == "accent") Color.White else text) else ink
    val look = when (s.drawerSearchStyle) {
        "outline" -> Modifier.clip(sh).border(1.dp, c.outlineVariant.copy(alpha = c.outlineVariant.alpha * k), sh)
        // Nur eine Linie darunter, ganz ohne Fläche
        "line" -> Modifier.drawBehind { drawLine(c.onSurfaceVariant.copy(alpha = 0.4f * k), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        "accent" -> Modifier.clip(sh).background(Accent.copy(alpha = 0.92f * k))
        "clear" -> Modifier
        else -> Modifier.clip(sh).background(c.surfaceVariant.copy(alpha = c.surfaceVariant.alpha * k))
    }
    val h = s.drawerSearchHeight.dp
    val font = (h.value * 0.33f).sp
    Row(
        modifier.fillMaxWidth().height(h).then(look).padding(horizontal = if (s.drawerSearchStyle == "line" || s.drawerSearchStyle == "clear") 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val only = SearchScope.effective(state.searchScope, s)
        // Mit Filter zeigt das Feld dessen Zeichen in der Akzentfarbe (auch ohne Lupe), sonst die Lupe
        if (only != SearchScope.ALL) {
            Icon(SearchScope.icon(only), SearchScope.label(only), tint = if (s.drawerSearchStyle == "accent") Color.White else Accent, modifier = Modifier.size(h * 0.42f))
            Spacer(Modifier.width(10.dp))
        } else if (s.drawerSearchIcon) {
            Icon(Ic.Search, null, tint = ink, modifier = Modifier.size(h * 0.42f))
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f)) {
            if (state.query.isEmpty() && (s.drawerSearchHint || only != SearchScope.ALL)) Text(SearchScope.hint(only), color = ink, fontSize = font, maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { }) // der Name steht am Feld selbst
            // Nicht über das Prozessende hinaus gemerkt: die Suche selbst ist es auch nicht, sonst stünde der alte Text wieder da
            val field = remember { TextFieldState(state.query) }
            // Beide Richtungen abgleichen: Tippen setzt die Suche, Schließen der Übersicht leert das Feld
            // Zurück ins Feld nur, was nicht von dort kam: beim schnellen Tippen ist das Feld schon weiter, und der Abgleich verschluckte sonst Buchstaben
            val typedLast = remember { arrayOf(state.query) }
            LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect { typedLast[0] = it; if (it != state.query) state.query = it } }
            LaunchedEffect(state.query) { if (state.query != typedLast[0]) field.setTextAndPlaceCursorAtEnd(state.query) }
            BasicTextField(
                field,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = InputTransformation.maxLengthTrim(60),
                textStyle = TextStyle(color = typed, fontSize = font),
                cursorBrush = SolidColor(if (s.drawerSearchStyle == "accent") Color.White else Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                // Leeres Feld: nichts starten; mit Filter auf eine andere Art als Apps nur die Tastatur schließen
                onKeyboardAction = { _ ->
                    val only = SearchScope.effective(state.searchScope, s)
                    when {
                        state.query.isBlank() -> Unit
                        only != SearchScope.ALL && only != SearchScope.APPS -> focusManager.clearFocus()
                        // Eine passende App geht vor, dann der Befehl
                        shown.isEmpty() && onCommand() -> focusManager.clearFocus()
                        else -> shown.firstOrNull()?.let(onFirst) ?: Spaces.now.value?.takeIf { namesSpace(state.query) }.let { sp ->
                            // Der Zugang steht gerade da: ihn öffnen, den Begriff nie ins Web geben
                            if (sp != null) { if (!sp.open) Spaces.lock(ctx, false) } else if (s.searchWeb && only == SearchScope.ALL) { Recent.add(state.query); webSearch(ctx, state.query) }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { state.searchFocused = it.isFocused }
                    // Nur leer: sonst läse TalkBack den Hinweis statt des getippten Textes
                    .semantics { if (state.query.isEmpty()) contentDescription = SearchScope.hint(only) },
            )
        }
        // Alle Knöpfe gleich groß, gleiche Farbe und gleicher Abstand; beim Tippen bleiben nur Leeren und der Filter.
        // Tippfläche über die ganze Feldhöhe, Abstände und Zeichen wie bisher
        if (state.query.isNotEmpty()) Box(Modifier.searchKey(h) { state.query = "" }, contentAlignment = Alignment.Center) {
            Icon(Ic.Close, t("Leeren", "Clear"), tint = ink, modifier = Modifier.size(h * 0.42f))
        }
        // Über den Filter-Knopf der Suchleiste gekommen: Filter hier auch zeigen, sonst ließe er sich nicht ändern oder aufheben
        val buttons = if (state.scopeFromHome && Action.FILTER !in s.drawerSearchButtons) listOf(Action.FILTER) + s.drawerSearchButtons else s.drawerSearchButtons
        for (b in buttons) {
            if (b == Action.FILTER) ScopeButton(state, buttonGlyph(b, s.buttonIcons) ?: Ic.Filter, ink, s.drawerSearchStyle == "accent", h) { focus.requestFocus() }
            else if (state.query.isEmpty()) Box(Modifier.searchKey(h) { onButton(b) }, contentAlignment = Alignment.Center) {
                SearchButtonFace(b, s.buttonIcons, ink, h * 0.42f)
            }
        }
    }
}

/** Knopf im Suchfeld: Tippfläche so breit wie bisher (Zeichen plus Abstand), aber über die ganze Feldhöhe; der Kreis beim Tippen bleibt klein. */
private fun Modifier.searchKey(h: androidx.compose.ui.unit.Dp, onClick: () -> Unit) =
    width(h * 0.7f + 6.dp).fillMaxHeight()
        .clickable(null, androidx.compose.material3.ripple(bounded = false, radius = h * 0.35f), role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)

/** Filter-Symbol im Suchfeld: wählt, worin gesucht wird; „Alles“ hebt den Filter auf. */
@Composable
private fun ScopeButton(state: HomeState, glyph: androidx.compose.ui.graphics.vector.ImageVector, ink: Color, onAccent: Boolean, h: androidx.compose.ui.unit.Dp, refocus: () -> Unit) {
    val s = Store.settings.value
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    // Das Menü nimmt dem Feld die Tastatur: beim Schließen zurückholen, auch ohne Auswahl
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val close = { open = false; runCatching { refocus() }; keyboard?.show() }
    // Vom Filter-Knopf der Suchleiste: Auswahl gleich aufklappen, wenn die App-Übersicht steht
    LaunchedEffect(state.scopeAsk) {
        if (state.scopeAsk > state.scopeShown) { state.scopeShown = state.scopeAsk; kotlinx.coroutines.delay(320); open = true }
    }
    // Aktiver Filter: zarter Kreis dahinter, das Zeichen in der Akzentfarbe (auf Akzent-Fläche bleibt es in der Feldfarbe)
    val current = SearchScope.effective(state.searchScope, s)
    val active = current != SearchScope.ALL
    val tint = if (active && !onAccent) Accent else ink
    Box(Modifier.searchKey(h) { open = true }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(h * 0.7f).clip(CircleShape).background(if (active) tint.copy(alpha = 0.18f) else Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(glyph, t("Suche eingrenzen", "Narrow search"), tint = tint, modifier = Modifier.size(h * 0.42f))
        }
        androidx.compose.material3.DropdownMenu(
            open, { close() }, shape = RoundedCornerShape(18.dp), containerColor = c.surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant),
        ) {
            for (k in SearchScope.available(s)) {
                val on = k == current
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(SearchScope.label(k), color = if (on) Accent else c.onSurface, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) },
                    leadingIcon = { Icon(SearchScope.icon(k), null, tint = if (on) Accent else c.onSurfaceVariant, modifier = Modifier.size(20.dp)) },
                    onClick = { state.searchScope = k; close() },
                    modifier = Modifier.semantics { selected = on },
                )
            }
        }
    }
}

@Composable
private fun TabRow(tabs: List<Pair<String, String>>, selected: String, text: Color, style: String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        items(tabs.size) { i ->
            val (k, label) = tabs[i]
            val on = k == selected
            if (style == "text") Column(
                // Auswählbar mit Rolle Reiter: TalkBack sagt „ausgewählt“, nicht nur die Farbe zeigt es
                Modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(10.dp))
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab) { onSelect(k) }.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, color = if (on) Accent else text.copy(alpha = 0.7f), fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                Box(Modifier.padding(top = 4.dp).size(18.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(if (on) Accent else Color.Transparent))
            } else Text(
                label, color = if (on) MaterialTheme.colorScheme.onPrimary else text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab) { onSelect(k) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

/** „Zuletzt benutzt“ als eigene Karte. */
@Composable
private fun TopCard(text: Color, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp).clip(RoundedCornerShape(22.dp)).background(text.copy(alpha = 0.07f)).padding(vertical = 4.dp)) { content() }
}

@Composable
private fun TopRow(apps: List<AppInfo>, perRow: Int, app: @Composable (AppInfo, Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        for (a in apps) Box(Modifier.weight(1f)) { app(a, false) }
        repeat(perRow - apps.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun TopDivider(text: Color) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(1.dp).background(text.copy(alpha = 0.12f)))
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
        val rowH = gap * 2 + spec.dp + if (s.drawerLabels) 6.dp + 16.dp * labelFontScale(maxWidth.value / drawerColumns(s), 100, LocalDensity.current.fontScale) else 0.dp
        val rows = ((maxHeight - 28.dp) / rowH).toInt().coerceAtLeast(2)
        val cols = drawerColumns(s)
        val perPage = rows * cols
        val pageCount = ((apps.size + perPage - 1) / perPage).coerceAtLeast(1)
        val pager = androidx.compose.foundation.pager.rememberPagerState { pageCount }
        Column(Modifier.fillMaxSize()) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f)) { p ->
                Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    for (row in apps.drop(p * perPage).take(perPage).chunked(cols)) Row(Modifier.fillMaxWidth()) {
                        for (a in row) Box(Modifier.weight(1f)) { app(a, false) }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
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
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback, list: Boolean = false, gap: androidx.compose.ui.unit.Dp = 10.dp, cell: Float = spec.dp.value * 1.4f,
) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val s = Store.settings.value
    // Nur diese Kachel beobachtet ihre Zahl (wie auf dem Startbildschirm)
    val on = s.badges != "off" && s.badgeDrawer
    val badge by remember(app.pkg, app.serial, on) { derivedStateOf { if (on) Badges.counts.value[Badges.key(app.pkg, app.serial)] ?: 0 else 0 } }
    val gestures = Modifier.itemGestures(
        key = app.key,
        onTap = { b ->
            Apps.launch(ctx, app.pkg, app.cls, app.serial, android.graphics.Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt()))
            // Erst nach dem Start zuklappen, damit die Öffnen-Animation von hier ausgeht
            scope.launch { kotlinx.coroutines.delay(350); state.shutDrawer(); state.query = "" }
        },
        onLong = { b ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            // Tastatur weg: sonst verschöbe Weitertippen die Treffer unter dem Menü, und Enter ließe es offen stehen
            focusManager.clearFocus()
            state.menu = Menu(b, app = app)
        },
        // Aus dem vertraulichen Profil nichts auf den Startbildschirm: dort wäre es auch gesperrt zu sehen
        canDrag = { !Store.settings.value.lockLayout && !Spaces.isPrivate(app.serial) },
        onDragStart = { p, grab, size ->
            focusManager.clearFocus() // Tastatur weg, sonst verdeckt sie Dock und Ablageziel
            state.menu = null
            state.pointer.value = p
            // Liste: die Geste liegt auf der ganzen Zeile; gezogen wird ein Symbol in Zellgröße mit dem Finger in der Mitte (wie aus dem Menü)
            val (g0, s0) = if (!list) grab to size else state.geo.let { g ->
                val cw = g.cellW * g.unit
                val ch = g.cellH * g.unit
                Offset(cw / 2f, ch / 2f) to androidx.compose.ui.unit.IntSize(cw.roundToInt(), ch.roundToInt())
            }
            state.drag = Drag(Item(Layout.DRAG_ID, Kind.APP, pkg = app.pkg, cls = app.cls, user = app.serial), g0, s0, true)
            state.shutDrawer()
        },
        onDrag = { state.pointer.value = it },
        onDragEnd = { cancelled -> drop(state, scope, ctx, cancelled); state.query = "" },
        label = if (list || labels) null else Apps.label(app),
    )
    if (list) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(gestures).padding(horizontal = 10.dp, vertical = gap / 2 + 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(spec.dp)) {
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec, badge)
        }
        val fresh = s.drawerNew && Apps.recent(app) && Usage.openedBefore(app)
        Text(highlight(Apps.label(app), state.query), color = text, fontSize = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp).weight(1f, fill = false))
        if (fresh) Text(t("Neu", "New"), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
    } else Column(Modifier.fillMaxWidth().padding(vertical = gap).then(gestures), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(spec.dp)) {
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec, badge)
        }
        // Neu installiert: kleiner Punkt vor dem Namen, bis die App einmal geöffnet wurde
        val fresh = s.drawerNew && Apps.recent(app) && Usage.openedBefore(app)
        if (labels) NameScale(cell, 100) { Text(
            androidx.compose.ui.text.AnnotatedString(if (fresh) "• " else "") + highlight(Apps.label(app), state.query), color = text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        ) }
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
        // In der Reihenfolge der Liste: „#“ steht dort, wohin es springt (Kyrillisch, Ø oder Ł sortiert die Liste anders als A–Z)
        m.toList()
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
        // TalkBack hielte an jedem Buchstaben, bedienen ließen sie sich dort nicht
        modifier.width(24.dp).fillMaxHeight(0.8f).clearAndSetSemantics { }
            .onSizeChanged { h = it.height.toFloat() }
            .pointerInput(first, offset) {
                detectVerticalDragGestures(onDragStart = { jump(it.y) }, onDragEnd = { active = null }, onDragCancel = { active = null }) { ch, _ -> jump(ch.position.y) }
            }
            .pointerInput(first, offset) { detectTapGestures { jump(it.y); active = null } },
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Jeder Buchstabe gleich viel Platz (so stimmt die Sprungrechnung), eigene Zeilenhöhe statt der 24 sp des Themes.
        // Reicht die Höhe nicht (Querformat, große Schrift), nur jeder k-te: ein Tipp springt in seinen Abschnitt, Wischen erreicht alle
        val minPx = with(LocalDensity.current) { 12.sp.toPx() }
        val step = if (h <= 1f) 1 else maxOf(1, kotlin.math.ceil(first.size * minPx / h).toInt())
        for ((i, pair) in first.withIndex()) if (i % step == 0) Text(
            pair.first.toString(), color = if (pair.first == active) Accent else text.copy(alpha = 0.6f),
            fontSize = 10.sp, lineHeight = 11.sp, fontWeight = if (pair.first == active) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f).wrapContentHeight(),
        )
    }
}

/** So viele Vorschläge höchstens unter „Meintest du“. */
private const val NEAR_MAX = 4

fun webSearch(ctx: android.content.Context, q: String) {
    if (q.isBlank()) return
    // Über die eigene Auswahl, falls die von Android eine geschützte App zeigte
    Chooser.openGuarded(ctx, "websearch", t("Im Web suchen", "Search the web"), Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q)))) { noApp(ctx) }
}

/** Keine App kann das öffnen (kein Browser, keine Kontakte-App): sagen, statt dass der Tipp nichts tut. */
fun noApp(ctx: android.content.Context) = Apps.toast(ctx, t("Keine passende App gefunden", "No suitable app found"))

/** Neue Reihenfolge [shown] übernehmen; Schlüssel aus [old], die gerade fehlen (ausgeblendet, Profil pausiert), bleiben hinter ihrem bisherigen Vorgänger. */
fun mergeOrder(old: List<String>, shown: List<String>): List<String> {
    val visible = shown.toSet()
    val out = shown.toMutableList()
    var prev: String? = null
    for (k in old) {
        if (k in visible) { prev = k; continue }
        if (k in out) continue
        val at = prev?.let { out.indexOf(it) + 1 } ?: 0
        out.add(at, k); prev = k
    }
    return out
}

/** Eigene Reihenfolge: lange drücken und ziehen, die anderen rücken nach; am Rand blättert die Liste mit. */
@Composable
private fun OrderEditor(state: HomeState, apps: List<AppInfo>, spec: IconSpec, text: Color, cols: Int) {
    val s = Store.settings.value
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val order = remember { mutableStateListOf<String>().apply { addAll(apps.map { it.key }) } }
    val byKey = remember(apps) { apps.associateBy { it.key } }
    // Apps kommen oder gehen, während der Editor offen ist: keine leeren Zellen, neue ans Ende
    LaunchedEffect(byKey) {
        order.retainAll { it in byKey }
        apps.forEach { if (it.key !in order) order.add(it.key) }
    }
    var changed by remember { mutableStateOf(false) }
    // Nur nach einer echten Änderung eigene Reihenfolge einschalten; ausgeblendete und pausierte Apps behalten ihren Platz
    fun save() { if (changed) Store.update { it.copy(drawerSort = "custom", drawerOrder = mergeOrder(it.drawerOrder, order.toList())) } }
    fun done() { save(); state.drawerEdit = false }
    androidx.activity.compose.BackHandler { done() }
    val scroll = rememberScrollState()
    // In der Liste stehen die Namen immer da (dort gibt es den Schalter nicht): auch hier
    val names = s.drawerLabels || s.drawerStyle == "list"
    val rowH = spec.dp + if (names) 44.dp else 22.dp
    val rowPx = with(density) { rowH.toPx() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var viewH by remember { mutableStateOf(1f) }
    val lastWidth = remember { floatArrayOf(1f) } // Breite fürs Weiterblättern (kein Zustand: ändert nichts an der Anzeige)
    fun slot(p: Offset, width: Float): Int {
        val col = (p.x / (width / cols)).toInt().coerceIn(0, cols - 1)
        val row = (p.y / rowPx).toInt().coerceAtLeast(0)
        return (row * cols + col).coerceIn(0, (order.size - 1).coerceAtLeast(0))
    }
    // Am oberen oder unteren Rand weiterblättern, auch wenn der Finger still liegt
    LaunchedEffect(dragKey) {
        while (dragKey != null) {
            val y = pointer.y - scroll.value
            val step = when { y < rowPx * 0.5f -> -rowPx / 8; y > viewH - rowPx * 0.5f -> rowPx / 8; else -> 0f }
            if (step != 0f) {
                val moved = scroll.scrollBy(step)
                pointer += Offset(0f, moved)
                val to = slot(pointer, lastWidth[0])
                val from = order.indexOf(dragKey)
                if (from >= 0 && to != from) { order.removeAt(from); order.add(to, dragKey!!); changed = true }
            }
            kotlinx.coroutines.delay(16)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Reihenfolge ändern", "Change order"), color = c.onBackground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(t("Lange drücken und ziehen", "Long press and drag"), color = c.onSurfaceVariant, fontSize = 13.sp)
            }
            DialogButton(t("A–Z", "A–Z"), primary = false) {
                val coll = java.text.Collator.getInstance()
                val sorted = order.sortedWith { a, b -> coll.compare(byKey[a]?.let(Apps::label).orEmpty(), byKey[b]?.let(Apps::label).orEmpty()) }
                order.clear(); order.addAll(sorted)
                changed = false
                Store.update { it.copy(drawerSort = "az", drawerOrder = emptyList()) }
            }
            DialogButton(t("Fertig", "Done")) { done() }
        }
        // Breite sofort aus den Vorgaben: sonst starten alle Symbole links oben und fliegen erst an ihren Platz
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewH = it.height.toFloat() }.verticalScroll(scroll)) {
            val width = constraints.maxWidth.toFloat()
            lastWidth[0] = width
            val rows = (order.size + cols - 1) / cols
            Box(
                Modifier.fillMaxWidth().height(rowH * rows + 24.dp)
                    .pointerInput(cols, rowPx, width) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { o ->
                                // Nur, wenn unter dem Finger wirklich eine App liegt (nicht die leere Zelle hinter der letzten)
                                val raw = (o.y / rowPx).toInt() * cols + (o.x / (width / cols)).toInt().coerceIn(0, cols - 1)
                                val i = if (o.y >= 0f && raw in order.indices) slot(o, width) else -1
                                if (i in order.indices) { dragKey = order[i]; pointer = o; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                            },
                            onDrag = { ch, d ->
                                ch.consume()
                                val k = dragKey ?: return@detectDragGesturesAfterLongPress
                                pointer += d
                                val to = slot(pointer, width)
                                val from = order.indexOf(k)
                                if (from >= 0 && to != from) { order.removeAt(from); order.add(to, k); changed = true }
                            },
                            onDragEnd = { dragKey = null; save() },
                            onDragCancel = { dragKey = null; save() },
                        )
                    },
            ) {
                val cellW = with(density) { (width / cols).toDp() }
                // Nur die sichtbaren Reihen (plus eine Reihe Rand) und die gezogene App aufbauen, nicht alle Apps auf einmal
                val visible by remember(rowPx) { androidx.compose.runtime.derivedStateOf { (scroll.value / rowPx).toInt() - 1..((scroll.value + viewH) / rowPx).toInt() + 1 } }
                for ((i, k) in order.withIndex()) if (i / cols in visible || k == dragKey) androidx.compose.runtime.key(k) {
                    val a = byKey[k]
                    if (a != null) {
                    val drag = k == dragKey
                    val target = IntOffset(((i % cols) * width / cols).roundToInt(), ((i / cols) * rowPx).roundToInt())
                    val anim by androidx.compose.animation.core.animateIntOffsetAsState(target, label = "order")
                    Column(
                        Modifier.zIndex(if (drag) 1f else 0f)
                            .offset { if (drag) IntOffset((pointer.x - width / cols / 2).roundToInt(), (pointer.y - rowPx / 2).roundToInt()) else anim }
                            .size(cellW, rowH).graphicsLayer { if (drag) { scaleX = 1.12f; scaleY = 1.12f; alpha = 0.92f } }.padding(top = 10.dp)
                            // Ohne sichtbaren Namen fände TalkBack die App nicht
                            .then(if (names) Modifier else Modifier.semantics { contentDescription = Apps.label(a) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconImage(appIcon(a.pkg, a.cls, a.serial, spec.px), spec, 0)
                        if (names) Text(Apps.label(a), color = text, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = labelFamily(), fontWeight = labelWeight(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
                    }
                    }
                }
            }
        }
    }
}
