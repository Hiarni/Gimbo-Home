package dev.hiarni.gimbo.home

import org.json.JSONArray
import org.json.JSONObject

/** Ziel einer Geste, der Home-Taste oder eines Aktions-Symbols; „app:<Schlüssel>“ öffnet eine App. */
object Action {
    const val NONE = "none"
    const val DRAWER = "drawer"
    const val SEARCH = "search"
    const val NOTIFICATIONS = "notifications"
    const val QUICK = "quick"
    const val LOCK = "lock"
    const val RECENTS = "recents"
    const val SETTINGS = "settings"
    const val PAGES = "pages"
    const val WIDGETS = "widgets"
    const val WALLPAPER = "wallpaper"
    const val FLASHLIGHT = "flashlight"
    const val CAMERA = "camera"
    const val ASSISTANT = "assistant"
    const val SCREENSHOT = "screenshot"
    const val POWER = "power"
    const val SPLIT = "split"
    const val CALENDAR = "calendar"
    const val STORE = "store"
    const val BROWSER = "browser"
    const val APP = "app:"
    /** Nur im Suchfeld der App-Übersicht: wählt, worin gesucht wird. */
    const val FILTER = "filter"
    /** Verknüpfung einer App („Neuer privater Tab“): „sc:<Profil>/<Paket>/<ID>“; die ID steht zuletzt, sie darf „/“ enthalten. */
    const val SHORTCUT = "sc:"
    fun shortcut(pkg: String, id: String, serial: Long) = "$SHORTCUT$serial/$pkg/$id"
    fun parseShortcut(a: String): Triple<String, String, Long>? {
        if (!a.startsWith(SHORTCUT) || a.length >= 1000) return null // ID bis 512 und Paket bis 256 Zeichen
        val p = a.removePrefix(SHORTCUT).split('/', limit = 3)
        val serial = p.getOrNull(0)?.toLongOrNull() ?: return null
        return if (p.size == 3 && p[1].isNotEmpty() && p[2].isNotEmpty()) Triple(p[1], p[2], serial) else null
    }
    /** Nur als Wischaktion eines Ordners: dessen erste App starten. */
    const val FIRST = "first"
    val ALL = listOf(NONE, DRAWER, SEARCH, NOTIFICATIONS, QUICK, PAGES, LOCK, RECENTS, SCREENSHOT, POWER, SPLIT, FLASHLIGHT, CAMERA, ASSISTANT,
        CALENDAR, STORE, BROWSER, WIDGETS, WALLPAPER, SETTINGS)
    /** Was als eigenes Symbol auf Startbildschirm oder Dock liegen kann. */
    val ITEMS = ALL - NONE
}

/** Unveränderlich: jede Änderung ist eine Kopie, so bemerkt Compose sie sofort. */
/** Verknüpfungen, die Android angeheftet halten soll, je (Paket, Profil): auf dem Startbildschirm und als Geste, Wischen auf
 *  einem Symbol oder Knopf. Nicht angeheftete verschwinden, sobald die App ihre Liste wechselt. */
fun pinTargets(s: Settings, items: List<Item>): Map<Pair<String, Long>, Set<String>> {
    val out = HashMap<Pair<String, Long>, MutableSet<String>>()
    for (i in items) if (i.kind == Kind.SHORTCUT) i.shortcut?.let { out.getOrPut(i.pkg to i.user) { HashSet() } += it }
    val actions = listOf(s.swipeUp, s.swipeDown, s.twoUp, s.twoDown, s.doubleTap, s.pinch, s.spread, s.homePress) +
        s.searchButtons + s.drawerSearchButtons + items.flatMap { listOfNotNull(it.swipe, it.swipeDown) }
    for (a in actions) Action.parseShortcut(a)?.let { (pkg, id, serial) -> out.getOrPut(pkg to serial) { HashSet() } += id }
    return out
}

/**
 * Paket und Profil („pkg#serial“), deren App-Einträge alle ausgeblendet sind: ihre Verknüpfungen gelten als ausgeblendet.
 * App-Liste noch nicht geladen (gleich nach dem Start): jedes Paket mit einem ausgeblendeten Eintrag, lieber zu viel sperren.
 */
fun hiddenPackages(appKeys: List<String>, hidden: Set<String>): Set<String> =
    if (hidden.isEmpty()) emptySet()
    else if (appKeys.isEmpty()) hidden.mapTo(HashSet()) { it.substringBefore('/') + "#" + it.substringAfterLast('#') }
    else appKeys.groupBy { it.substringBefore('/') + "#" + it.substringAfterLast('#') }.filterValues { l -> l.all { it in hidden } }.keys

/** Alle App-Schlüssel („Paket/Klasse#Profil“), auf die die Einstellungen zeigen (Namen, Symbole, Ausblenden, Reihenfolge, Gruppen, Gesten, Knöpfe). */
fun Settings.appKeys(): Set<String> = buildSet {
    addAll(names.keys); addAll(icons.keys); addAll(hidden); addAll(drawerOrder); groups.forEach { addAll(it.second) }
    for (a in listOf(swipeUp, swipeDown, twoUp, twoDown, doubleTap, pinch, spread, homePress) + searchButtons + drawerSearchButtons + buttonIcons.keys)
        if (a.startsWith(Action.APP)) add(a.removePrefix(Action.APP))
}

/**
 * Schlüssel einer App umbenennen (neue Start-Aktivität); was schon unter dem neuen Schlüssel steht, bleibt.
 * [borrowed]: auch „Symbol einer anderen App“ (app:Paket/Klasse, gilt nur fürs eigene Profil) umschreiben.
 */
fun Settings.rekeyed(from: Set<String>, to: String, borrowed: Boolean = false): Settings {
    if (from.isEmpty()) return this
    fun <V> moved(m: Map<String, V>): Map<String, V> = (m.filterKeys { it in from }.values.firstOrNull()?.let { mapOf(to to it) } ?: emptyMap()) + m.filterKeys { it !in from }
    fun swap(keys: Set<String>) = if (keys.any { it in from }) keys - from + to else keys
    // Gesten und Suchleisten-Knöpfe „App öffnen“ samt ihren Knopf-Symbolen
    val acts = from.map { Action.APP + it }.toSet()
    val toAct = Action.APP + to
    fun act(a: String) = if (a in acts) toAct else a
    val buttons = (buttonIcons.filterKeys { it in acts }.values.firstOrNull()?.let { mapOf(toAct to it) } ?: emptyMap()) + buttonIcons.filterKeys { it !in acts }
    val lent = if (borrowed) from.map { "app:" + it.substringBefore('#') }.toSet() else emptySet()
    val lentTo = "app:" + to.substringBefore('#')
    return copy(names = moved(names), icons = moved(icons).mapValues { (_, v) -> IconLook.rebase(v, lent, lentTo) }, hidden = swap(hidden),
        drawerOrder = drawerOrder.map { if (it in from) to else it }.distinct(), groups = groups.map { (n, k) -> n to swap(k) },
        swipeUp = act(swipeUp), swipeDown = act(swipeDown), twoUp = act(twoUp), twoDown = act(twoDown), doubleTap = act(doubleTap),
        pinch = act(pinch), spread = act(spread), homePress = act(homePress),
        searchButtons = searchButtons.map(::act).distinct(), drawerSearchButtons = drawerSearchButtons.map(::act).distinct(), buttonIcons = buttons)
}

/**
 * Profilnummern einer Sicherung, die es hier nicht gibt, den hiesigen zuordnen (neues Handy, zweiter Android-Benutzer). [used]: Nummer und wie oft
 * sie vorkommt, [others]: weitere Profile dieses Geräts. Nur, wo es eindeutig ist; alles andere bleibt stehen.
 */
internal fun userMap(used: Map<Long, Int>, me: Long, others: Collection<Long>): Map<Long, Long> {
    val gone = used.filterKeys { it != me && it !in others }.toMutableMap()
    val out = HashMap<Long, Long>()
    // Eigenes Profil: 0 ist immer der Hauptbenutzer, hier also man selbst (auch wenn dessen Arbeitsprofil zufällig die eigene Nummer trug); sonst die häufigste
    (if (0L in gone) 0L else if (me !in used) gone.maxByOrNull { it.value }?.key else null)?.let { out[it] = me; gone.remove(it) }
    val free = others.filter { it != me && it !in used }
    if (gone.size == 1 && free.size == 1) out[gone.keys.single()] = free.single()
    return out
}

/** Schlüssel „Paket/Klasse#Profil“ oder Aktion auf ein anderes Profil umschreiben; Gruppen („group:…“) haben keines. */
internal fun movedUser(v: String, m: Map<Long, Long>): String {
    if (v.startsWith("group:")) return v
    Action.parseShortcut(v)?.let { (pkg, id, u) -> return m[u]?.let { Action.shortcut(pkg, id, it) } ?: v }
    val to = m[v.substringAfterLast('#', "").toLongOrNull() ?: return v] ?: return v
    return v.substringBeforeLast('#') + "#" + to
}

/** Geladene Sicherung auf die Profile dieses Geräts umschreiben, siehe [userMap]. */
internal fun adoptUsers(data: Pair<Settings, List<Item>>, me: Long, others: Collection<Long>): Pair<Settings, List<Item>> {
    val (s, items) = data
    val own = { i: Item -> (i.kind == Kind.APP || i.kind == Kind.SHORTCUT || i.kind == Kind.WIDGET) && !i.isSearchBar }
    val seen = items.filter(own).map { it.user } + s.appKeys().filterNot { it.startsWith("group:") }.mapNotNull { it.substringAfterLast('#', "").toLongOrNull() } + pinTargets(s, items).keys.map { it.second }
    val m = userMap(seen.groupingBy { it }.eachCount(), me, others)
    if (m.isEmpty()) return data
    fun a(v: String) = movedUser(v, m)
    // Fallen zwei Schlüssel zusammen (dieselbe App privat und im fremden Arbeitsprofil), gewinnt der eigene
    fun <V> keys(x: Map<String, V>) = x.entries.sortedBy { a(it.key) != it.key }.associate { a(it.key) to it.value }
    return s.copy(names = keys(s.names), icons = keys(s.icons), hidden = s.hidden.map(::a).toSet(), drawerOrder = s.drawerOrder.map(::a).distinct(),
        groups = s.groups.map { (n, k) -> n to k.map(::a).toSet() }, swipeUp = a(s.swipeUp), swipeDown = a(s.swipeDown), twoUp = a(s.twoUp), twoDown = a(s.twoDown),
        doubleTap = a(s.doubleTap), pinch = a(s.pinch), spread = a(s.spread), homePress = a(s.homePress), searchButtons = s.searchButtons.map(::a).distinct(),
        drawerSearchButtons = s.drawerSearchButtons.map(::a).distinct(), buttonIcons = keys(s.buttonIcons)) to
        items.map { i -> i.copy(user = if (own(i)) m[i.user] ?: i.user else i.user, swipe = i.swipe?.let(::a), swipeDown = i.swipeDown?.let(::a)) }
}

data class Settings(
    val cols: Int = 5,
    val rows: Int = 6,
    /** Feines Halbraster: Symbole und Widgets in halben Zellen setzen. */
    val subgrid: Boolean = false,
    val iconScale: Int = 100,
    val labels: Boolean = true,
    val labelColor: String = "white",
    val labelShadow: Boolean = true,
    val labelSize: Int = 100,
    val labelFont: String = "default",
    val labelWeight: String = "medium",
    val searchBar: String = "off",
    val statusBar: Boolean = true,
    val lockLayout: Boolean = false,
    val autoAdd: Boolean = true,
    val rotate: Boolean = false,
    /** Zusätzlicher Rand um das Raster in dp. */
    val marginX: Int = 0,
    val marginY: Int = 0,
    /** Rand um Widgets in dp; [widgetFree] = Größe frei ändern, auch gegen die Vorgaben des Widgets. */
    val widgetPad: Int = 4,
    val widgetFree: Boolean = false,
    /** Widget-Stapel von selbst weiterschalten: alle n Sekunden, 0 = aus. */
    val stackAuto: Int = 0,
    val pages: Int = 1,
    val homePage: Int = 0,
    val indicator: String = "dots",
    val transition: String = "slide",
    val keepEmptyPages: Boolean = true,
    val loopPages: Boolean = false,
    val dock: Boolean = true,
    val dockSlots: Int = 5,
    val dockRows: Int = 1,
    val dockPages: Int = 1,
    val dockStyle: String = "glass",
    val dockAlpha: Int = 40,
    val dockIconScale: Int = 100,
    val dockLabels: Boolean = false,
    val drawerStyle: String = "grid",
    val drawerBg: String = "theme",
    val drawerCols: Int = 5,
    val drawerLabels: Boolean = true,
    val drawerAlpha: Int = 94,
    val drawerIconScale: Int = 100,
    val drawerSpacing: String = "normal",
    val drawerSort: String = "az",
    /** Eigene Reihenfolge der App-Übersicht (App-Schlüssel); neue Apps kommen je nach [drawerNewTop] davor oder dahinter. */
    val drawerOrder: List<String> = emptyList(),
    val drawerNewTop: Boolean = false,
    val drawerSearch: String = "top",
    val drawerRecent: Boolean = false,
    /** Gruppen als Tabs oder als Ordner in der App-Übersicht; [drawerGroupHide] = Apps eines Ordners nur dort zeigen. */
    val drawerGroups: String = "tabs",
    val drawerGroupHide: Boolean = true,
    val drawerKeyboard: Boolean = false,
    val drawerLetters: Boolean = true,
    val drawerBlur: Boolean = false,
    /** Punkt an neu installierten Apps, bis man sie öffnet; Gruppen nach App-Kategorie (Spiele, Fotos …). */
    val drawerNew: Boolean = true,
    val drawerAutoGroups: Boolean = false,
    /** Suche: Kontakte (Berechtigung nötig), Rechner und Einheiten, Einstellungen von Android. */
    val searchContacts: Boolean = false,
    /** Ausgeblendete Apps erscheinen in der Suche (nur dort). */
    val searchHidden: Boolean = true,
    /** Verknüpfungen der Apps („Neuer privater Tab“, angeheftete Webseiten). */
    val searchShortcuts: Boolean = true,
    /** Ordner des Startbildschirms nach Namen. */
    val searchFolders: Boolean = true,
    /** Dateien auf dem Gerät; braucht Zugriff auf alle Dateien (bis Android 10: Speicher lesen). */
    val searchFiles: Boolean = false,
    val searchStore: Boolean = true,
    /** Kontakte mit Nummern, Adresse und Knöpfen statt nur dem Namen. */
    val searchCards: Boolean = true,
    /** Termine aus dem Kalender (Berechtigung nötig) und aus Gimbo Kalender. */
    val searchEvents: Boolean = false,
    /** Adressen erkennen, Route und Karten anbieten. */
    val searchPlaces: Boolean = true,
    /** Timer, Wecker, Anrufen, Nummern, Uhrzeit und Datum. */
    val searchCommands: Boolean = true,
    /** Kürzel wie „yt katzen“ oder „wiki wien“. */
    val searchSites: Boolean = true,
    /** Ähnliche App-Namen bei Tippfehlern. */
    val searchTypos: Boolean = true,
    /** Letzte Suchen am leeren Feld; stehen in keiner Sicherung. */
    val searchRecent: Boolean = true,
    /** Seiten der eigenen Einstellungen („Dock“, „Gesten“ …). */
    val searchOwn: Boolean = true,
    val searchCalc: Boolean = true,
    val searchSettings: Boolean = true,
    val searchWeb: Boolean = true,
    val searchStyle: String = "light",
    val searchShape: String = "round",
    /** Suchleiste: Deckkraft der Fläche in %, Höhe in dp, Text, Lupe, Datum (aus, links, rechts), Farbe von Text und Zeichen. */
    val searchAlpha: Int = 100,
    val searchHeight: Int = 48,
    val searchHint: Boolean = true,
    val searchIcon: Boolean = true,
    val searchDate: String = "off",
    val searchTint: String = "auto",
    /** Breite der Suchleiste oben oder unten in % (mittig). */
    val searchWidth: Int = 100,
    /** Knöpfe rechts in der Suchleiste (höchstens [MAX_BUTTONS]): Aktionen oder Apps, in dieser Reihenfolge. */
    val searchButtons: List<String> = listOf(Action.ASSISTANT),
    val drawerSearchStyle: String = "filled",
    val drawerSearchShape: String = "round",
    val drawerSearchButtons: List<String> = listOf(Action.FILTER),
    /** Suchfeld der App-Übersicht: wie die Suchleiste (Deckkraft, Höhe, Text, Lupe, Farbe). */
    val drawerSearchAlpha: Int = 100,
    val drawerSearchHeight: Int = 48,
    val drawerSearchHint: Boolean = true,
    val drawerSearchIcon: Boolean = true,
    val drawerSearchTint: String = "auto",
    /** Eigenes Zeichen je Knopf (Aktion oder App → Name eines eingebauten Gimbo-Zeichens), für beide Suchleisten. */
    val buttonIcons: Map<String, String> = emptyMap(),
    val drawerTopKind: String = "recent",
    val drawerTopRows: Int = 1,
    val drawerTopStyle: String = "plain",
    val drawerHeaders: Boolean = true,
    val drawerTabs: String = "chips",
    /** Liste der ausgeblendeten Apps nur nach Entsperren (Fingerabdruck, PIN). */
    val protectHidden: Boolean = false,
    /** Apps aus ihrem Symbol heraus öffnen. */
    val launchAnim: Boolean = true,
    /** Eigene Gruppen (Tabs) in der Schublade: Name zu App-Schlüsseln, in Reihenfolge. */
    val groups: List<Pair<String, Set<String>>> = emptyList(),
    val iconPack: String = "",
    /** Symbolstil nur für Dock bzw. Ordner; leer = wie überall. */
    val dockIcons: String = "",
    val folderIcons: String = "",
    /** Farbe von „Gimbo Einfarbig“. */
    val monoColor: String = "blue",
    /** Ton von „Gimbo Schwarz-Weiß“. */
    val bwTone: String = "auto",
    val shape: String = "system",
    val folderStyle: String = "grid",
    val folderIconScale: Int = 100,
    val folderLabels: Boolean = true,
    /** Ordnersymbol: Form („icon“ = wie die App-Symbole), Fläche, Größe in %. */
    val folderShape: String = "icon",
    val folderBg: String = "glass",
    val folderScale: Int = 100,
    /** Geöffneter Ordner; [folderCols] 0 = automatisch. */
    val folderOpen: String = "popup",
    val folderPanel: String = "theme",
    val folderAlpha: Int = 97,
    val folderCols: Int = 0,
    val folderTitle: Boolean = true,
    /** Wo der Ordner aufgeht (nur Fenster): senkrecht [folderPos] (frei: [folderY] % der Höhe), waagrecht [folderAlign] (frei: [folderX] % der Breite). */
    val folderPos: String = "center",
    val folderY: Int = 50,
    val folderAlign: String = "center",
    val folderX: Int = 50,
    /** Fensterbreite in % des Bildschirms, 0 = automatisch; Abstand des Fensters zum Rand in dp. */
    val folderWidth: Int = 0,
    val folderMargin: Int = 24,
    /** Fenster: Rahmen, Ecken, Titel, Abdunkeln dahinter in %, Abstand der Symbole. */
    val folderFrame: String = "plain",
    val folderCorner: String = "large",
    val folderTitleStyle: String = "left",
    val folderDim: Int = 35,
    val folderGap: String = "normal",
    val folderBorder: Boolean = false,
    val badges: String = "dot",
    val badgeColor: String = "app",
    val badgePos: String = "topEnd",
    val badgeSize: Int = 100,
    val badgeRing: Boolean = true,
    /** Marke: Form, Füllung (voll, zart, Umriss, Leuchten) und Lage zum Symbolrand (innen, auf dem Rand, außen). */
    val badgeShape: String = "circle",
    val badgeStyle: String = "filled",
    val badgeEdge: String = "inside",
    val badgeDock: Boolean = true,
    val badgeDrawer: Boolean = true,
    val badgeFolders: Boolean = true,
    val swipeUp: String = Action.DRAWER,
    val swipeDown: String = Action.NOTIFICATIONS,
    val twoUp: String = Action.SEARCH,
    val twoDown: String = Action.DRAWER,
    val doubleTap: String = Action.LOCK,
    val pinch: String = Action.PAGES,
    val spread: String = Action.SETTINGS,
    val homePress: String = Action.NONE,
    val wallpaperScroll: Boolean = true,
    val dim: Int = 0,
    val scrimTop: Boolean = false,
    val scrimBottom: Boolean = false,
    /** Verlauf hinter der Navigationsleiste, Tasten dann immer hell. */
    val navShade: Boolean = false,
    val barIcons: String = "auto",
    val theme: String = "system",
    val hidden: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
    /** Eigene Symbole je App (Schlüssel wie [names]): „pack:<Paket>:<Bild>“ aus einem Icon-Paket oder „file:<Name>“ (eigenes Bild). */
    val icons: Map<String, String> = emptyMap(),
    /** „Immer“ in der eigenen Auswahl: Zweck (z. B. „market“) zu Paket. */
    val defaults: Map<String, String> = emptyMap(),
    val updates: Boolean = true,
    val autoBackup: Boolean = true,
    val backupFolder: String = "",
    val onboarded: Boolean = false,
    /** Grundausstattung (Dock, Einstellungen-Symbol) schon einmal angelegt. */
    val seeded: Boolean = false,
) {
    val twoFingerGestures get() = listOf(twoUp, twoDown, pinch, spread).any { it != Action.NONE }

    /** Ausblenden nimmt die App auch aus eigenen Gruppen (dort stehen sonst gezielt zugeordnete, auch ausgeblendete Apps). */
    fun hide(key: String) = copy(hidden = hidden + key, groups = groups.map { (n, k) -> n to (k - key) })
    /** Zellen je Symbol im Layout (2 im Halbraster). */
    val unit get() = if (subgrid) 2 else 1
    val grid get() = Grid(cols * unit, rows * unit, unit)
    /** Platz im Dock = Reihe × Plätze + Spalte. */
    val dockPerPage get() = dockSlots * dockRows
    val dockCapacity get() = dockSlots * dockRows * dockPages

    fun toJson(): JSONObject = JSONObject().apply {
        put("cols", cols); put("rows", rows); put("iconScale", iconScale); put("labels", labels); put("labelColor", labelColor)
        put("labelShadow", labelShadow); put("labelSize", labelSize); put("labelFont", labelFont); put("labelWeight", labelWeight); put("searchBar", searchBar)
        put("statusBar", statusBar); put("lockLayout", lockLayout); put("autoAdd", autoAdd); put("rotate", rotate)
        put("subgrid", subgrid); put("marginX", marginX); put("marginY", marginY); put("widgetPad", widgetPad); put("widgetFree", widgetFree); put("stackAuto", stackAuto); put("pages", pages); put("homePage", homePage); put("indicator", indicator); put("transition", transition); put("keepEmptyPages", keepEmptyPages); put("loopPages", loopPages)
        put("dock", dock); put("dockSlots", dockSlots); put("dockRows", dockRows); put("dockPages", dockPages); put("dockStyle", dockStyle); put("dockAlpha", dockAlpha); put("dockIconScale", dockIconScale); put("folderIconScale", folderIconScale); put("folderLabels", folderLabels)
        put("dockLabels", dockLabels)
        put("drawerStyle", drawerStyle); put("drawerBg", drawerBg); put("drawerCols", drawerCols); put("drawerLabels", drawerLabels)
        put("drawerAlpha", drawerAlpha); put("drawerIconScale", drawerIconScale); put("drawerSpacing", drawerSpacing); put("drawerSort", drawerSort); put("drawerOrder", JSONArray(drawerOrder)); put("drawerNewTop", drawerNewTop)
        put("drawerSearch", drawerSearch); put("drawerRecent", drawerRecent); put("drawerGroups", drawerGroups); put("drawerGroupHide", drawerGroupHide); put("drawerKeyboard", drawerKeyboard); put("drawerLetters", drawerLetters); put("drawerBlur", drawerBlur)
        put("drawerNew", drawerNew); put("drawerAutoGroups", drawerAutoGroups); put("searchContacts", searchContacts); put("searchHidden", searchHidden); put("searchShortcuts", searchShortcuts)
        put("searchFolders", searchFolders); put("searchFiles", searchFiles); put("searchStore", searchStore); put("searchOwn", searchOwn); put("searchCalc", searchCalc); put("searchSettings", searchSettings)
        put("searchCards", searchCards); put("searchEvents", searchEvents); put("searchPlaces", searchPlaces); put("searchCommands", searchCommands); put("searchSites", searchSites); put("searchTypos", searchTypos); put("searchRecent", searchRecent)
        put("searchWeb", searchWeb); put("searchStyle", searchStyle); put("searchShape", searchShape); put("searchAlpha", searchAlpha); put("searchHeight", searchHeight); put("searchHint", searchHint); put("searchIcon", searchIcon); put("searchDate", searchDate); put("searchTint", searchTint); put("searchButtons", JSONArray(searchButtons))
        put("searchWidth", searchWidth); put("buttonIcons", JSONObject(buttonIcons.filterKeys { it in searchButtons || it in drawerSearchButtons })); put("drawerSearchAlpha", drawerSearchAlpha); put("drawerSearchHeight", drawerSearchHeight)
        put("drawerSearchHint", drawerSearchHint); put("drawerSearchIcon", drawerSearchIcon); put("drawerSearchTint", drawerSearchTint)
        put("drawerSearchStyle", drawerSearchStyle); put("drawerSearchShape", drawerSearchShape); put("drawerSearchButtons", JSONArray(drawerSearchButtons)); put("drawerFilter", true); put("drawerTopKind", drawerTopKind); put("drawerTopRows", drawerTopRows)
        put("drawerTopStyle", drawerTopStyle); put("drawerHeaders", drawerHeaders); put("drawerTabs", drawerTabs)
        put("protectHidden", protectHidden); put("launchAnim", launchAnim); put("dockIcons", dockIcons); put("folderIcons", folderIcons); put("monoColor", monoColor); put("bwTone", bwTone)
        put("groups", JSONArray().apply { for ((n, a) in groups) put(JSONObject().put("name", n).put("apps", JSONArray(a.sorted()))) })
        put("iconPack", iconPack); put("shape", shape); put("folderStyle", folderStyle); put("folderShape", folderShape); put("folderBg", folderBg); put("folderScale", folderScale)
        put("folderOpen", folderOpen); put("folderPanel", folderPanel); put("folderAlpha", folderAlpha); put("folderCols", folderCols); put("folderTitle", folderTitle); put("folderPos", folderPos); put("folderY", folderY); put("folderBorder", folderBorder)
        put("folderAlign", folderAlign); put("folderX", folderX); put("folderWidth", folderWidth); put("folderMargin", folderMargin); put("folderFrame", folderFrame)
        put("folderCorner", folderCorner); put("folderTitleStyle", folderTitleStyle); put("folderDim", folderDim); put("folderGap", folderGap)
        put("badges", badges); put("badgeColor", badgeColor); put("badgePos", badgePos); put("badgeSize", badgeSize); put("badgeRing", badgeRing); put("badgeShape", badgeShape); put("badgeStyle", badgeStyle); put("badgeEdge", badgeEdge)
        put("badgeDock", badgeDock); put("badgeDrawer", badgeDrawer); put("badgeFolders", badgeFolders)
        put("swipeUp", swipeUp); put("swipeDown", swipeDown); put("twoUp", twoUp); put("twoDown", twoDown); put("doubleTap", doubleTap)
        put("pinch", pinch); put("spread", spread); put("homePress", homePress)
        put("wallpaperScroll", wallpaperScroll); put("dim", dim); put("scrimTop", scrimTop); put("scrimBottom", scrimBottom); put("navShade", navShade); put("barIcons", barIcons)
        put("theme", theme); put("hidden", JSONArray(hidden.sorted())); put("names", JSONObject(names as Map<*, *>)); put("icons", JSONObject(icons as Map<*, *>)); put("defaults", JSONObject(defaults as Map<*, *>))
        put("updates", updates); put("autoBackup", autoBackup); put("backupFolder", backupFolder); put("onboarded", onboarded); put("seeded", seeded)
    }

    companion object {
        val FOLDER_STYLES = listOf("grid", "grid9", "stack", "fan", "big", "pair", "plain")
        val FONTS = listOf("default", "light", "condensed", "serif", "mono", "casual")
        val WEIGHTS = listOf("normal", "medium", "bold")
        val FOLDER_SHAPES = listOf("icon", "circle", "squircle", "rounded", "square", "teardrop", "leaf", "pebble", "hexagon", "octagon", "flower")
        val FOLDER_BGS = listOf("glass", "light", "dark", "black", "accent", "none")
        val FOLDER_POS = listOf("center", "icon", "top", "bottom", "dock", "screen", "custom")
        val FOLDER_ALIGNS = listOf("center", "left", "right", "icon", "custom")
        val FOLDER_FRAMES = listOf("plain", "shadow", "outline", "accent")
        val FOLDER_CORNERS = listOf("large", "medium", "small", "none")
        val FOLDER_TITLES = listOf("left", "center", "large", "small")
        val FOLDER_OPENS = listOf("popup", "sheet", "full")
        val FOLDER_PANELS = listOf("theme", "light", "dark", "glass", "black", "accent")
        val SHAPES = listOf("system", "circle", "squircle", "rounded", "square", "teardrop", "leaf", "pebble", "hexagon", "octagon", "flower")
        val BADGES = listOf("off", "dot", "count")
        val BADGE_COLORS = listOf("app", "red", "orange", "yellow", "green", "teal", "accent", "blue", "purple", "pink", "white", "black")
        val BADGE_SHAPES = listOf("circle", "rounded", "square")
        val BADGE_STYLES = listOf("filled", "soft", "outline", "glow")
        val BADGE_EDGES = listOf("inside", "edge", "outside")
        val BADGE_POS = listOf("topEnd", "topStart", "bottomEnd", "bottomStart")
        val THEMES = listOf("system", "light", "dark")
        val LABEL_COLORS = listOf("white", "dark")
        val SEARCH_BARS = listOf("off", "top", "dock", "bottom")
        const val MAX_BUTTONS = 4
        val INDICATORS = listOf("dots", "line", "number", "none")
        val TRANSITIONS = listOf("slide", "depth", "zoom", "cube", "fade", "stack")
        val DOCK_STYLES = listOf("glass", "solid", "float", "bar", "line", "none")
        val DRAWER_STYLES = listOf("grid", "list", "pages")
        val DRAWER_BGS = listOf("theme", "light", "dark", "black", "glass")
        val SPACINGS = listOf("compact", "normal", "wide")
        val SORTS = listOf("az", "new", "used", "custom")
        val TOP_BOTTOM = listOf("top", "bottom")
        val SEARCH_STYLES = listOf("light", "dark", "glass", "outline", "accent", "black", "clear")
        val SEARCH_DATES = listOf("off", "start", "end")
        val SEARCH_TINTS = listOf("auto", "white", "dark", "accent")
        val DRAWER_SEARCH_STYLES = listOf("filled", "outline", "line", "accent", "clear")
        val BAR_SHAPES = listOf("round", "rounded", "square")
        val TOP_KINDS = listOf("recent", "frequent")
        /** Name eines eingebauten Zeichens ([Glyphs.ALL]); unbekannte zeigt die Leiste mit dem Standard-Zeichen. */
        val GLYPH_NAME = Regex("[a-z]{2,20}")
        val TOP_STYLES = listOf("plain", "card")
        val TAB_STYLES = listOf("chips", "text")
        val BAR_ICONS = listOf("auto", "light", "dark")
        val MONO_COLORS = listOf("blue", "mint", "violet", "coral", "sand", "slate")
        val BW_TONES = listOf("auto", "black", "white", "gray", "light")
        const val MAX_PAGES = 12
        /** Takte, die die Auswahl „Stapel weiterschalten“ kennt (Sekunden, 0 = nur per Tipp). */
        val STACK_TICKS = setOf(0, 5, 10, 30)

        /** Auch für fremde Dateien: fehlende oder ungültige Werte nehmen den Standard. */
        fun fromJson(o: JSONObject?): Settings {
            val d = Settings()
            if (o == null) return d
            fun int(k: String, def: Int, r: IntRange) = o.optInt(k, def).let { if (it in r) it else def }
            fun bool(k: String, def: Boolean) = o.optBoolean(k, def)
            fun pick(k: String, def: String, allowed: List<String>) = o.optString(k, def).let { if (it in allowed) it else def }
            fun valid(v: String) = v in Action.ALL || (v.startsWith(Action.APP) && v.length < 600) || Action.parseShortcut(v) != null
            fun action(k: String, def: String) = o.optString(k, def).let { if (valid(it)) it else def }
            fun buttons(k: String) = o.optJSONArray(k)?.let { a -> (0 until minOf(a.length(), 20)).map { a.optString(it) } }
                ?.filter { (valid(it) || (k in setOf("drawerSearchButtons", "searchButtons") && it == Action.FILTER)) && it != Action.NONE }?.distinct()?.take(MAX_BUTTONS)
            val buttonIcons = o.optJSONObject("buttonIcons")?.let { n -> n.keys().asSequence().take(40).filter { valid(it) || it == Action.FILTER }.associateWith { n.optString(it) }
                .filterValues { GLYPH_NAME.matches(it) } } ?: d.buttonIcons
            val hidden = o.optJSONArray("hidden")?.let { a -> (0 until minOf(a.length(), 2000)).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() && s.length < 600 } }.toSet() } ?: d.hidden
            val names = o.optJSONObject("names")?.let { n -> n.keys().asSequence().take(2000).filter { it.length < 600 }.associateWith { n.optString(it).take(60) }.filterValues { it.isNotBlank() } } ?: d.names
            val defaults = o.optJSONObject("defaults")?.let { n -> n.keys().asSequence().take(20).filter { it.length < 40 }.associateWith { n.optString(it) }.filterValues { it.isNotBlank() && it.length < 256 } } ?: d.defaults
            val icons = o.optJSONObject("icons")?.let { n -> n.keys().asSequence().take(2000).filter { it.length < 600 }.associateWith { n.optString(it) }
                .filter { (k, v) -> CustomIcon.valid(v) || (k.startsWith("group:") && Layout.COLOR.matches(v)) } } ?: d.icons
            val groups = o.optJSONArray("groups")?.let { a ->
                (0 until minOf(a.length(), 20)).mapNotNull { i ->
                    val g = a.optJSONObject(i) ?: return@mapNotNull null
                    val n = g.optString("name").trim().take(30).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val apps = g.optJSONArray("apps")?.let { x -> (0 until minOf(x.length(), 2000)).mapNotNull { x.optString(it).takeIf { k -> k.isNotEmpty() && k.length < 600 } }.toSet() } ?: emptySet()
                    n to apps
                }.distinctBy { it.first }
            } ?: d.groups
            // Alte Schlüssel: Seitenpunkte und Dock-Hintergrund als Schalter
            val indicatorDef = if (o.has("pageDots") && !o.optBoolean("pageDots", true)) "none" else d.indicator
            val dockStyleDef = if (o.has("dockBg") && !o.optBoolean("dockBg", true)) "none" else d.dockStyle
            // Mehr belegte Seiten als erlaubt (Raster verkleinert, alles voll): begrenzen, der Standardwert ließe auch die Startseite zurückspringen
            val pages = o.optInt("pages", d.pages).let { if (it < 1) d.pages else it.coerceAtMost(MAX_PAGES) }
            return Settings(
                cols = int("cols", d.cols, 3..8), rows = int("rows", d.rows, 3..10), subgrid = bool("subgrid", d.subgrid), iconScale = int("iconScale", d.iconScale, 60..150),
                labels = bool("labels", d.labels), labelColor = pick("labelColor", d.labelColor, LABEL_COLORS), labelShadow = bool("labelShadow", d.labelShadow),
                labelSize = int("labelSize", d.labelSize, 80..130),
                labelFont = pick("labelFont", d.labelFont, FONTS), labelWeight = pick("labelWeight", d.labelWeight, WEIGHTS), searchBar = pick("searchBar", d.searchBar, SEARCH_BARS),
                statusBar = bool("statusBar", d.statusBar), lockLayout = bool("lockLayout", d.lockLayout), autoAdd = bool("autoAdd", d.autoAdd),
                rotate = bool("rotate", d.rotate),
                marginX = int("marginX", d.marginX, 0..48), marginY = int("marginY", d.marginY, 0..64),
                widgetPad = int("widgetPad", d.widgetPad, 0..32), widgetFree = bool("widgetFree", d.widgetFree), stackAuto = o.optInt("stackAuto", d.stackAuto).takeIf { it in STACK_TICKS } ?: d.stackAuto,
                pages = pages, homePage = o.optInt("homePage", d.homePage).coerceIn(0, pages - 1), indicator = pick("indicator", indicatorDef, INDICATORS),
                transition = pick("transition", d.transition, TRANSITIONS), keepEmptyPages = bool("keepEmptyPages", d.keepEmptyPages),
                loopPages = bool("loopPages", d.loopPages),
                dock = bool("dock", d.dock), dockSlots = int("dockSlots", d.dockSlots, 3..7), dockRows = int("dockRows", d.dockRows, 1..3), dockPages = int("dockPages", d.dockPages, 1..3), dockStyle = pick("dockStyle", dockStyleDef, DOCK_STYLES),
                dockAlpha = int("dockAlpha", d.dockAlpha, 0..100), dockIconScale = int("dockIconScale", d.dockIconScale, 60..150), folderIconScale = int("folderIconScale", d.folderIconScale, 60..150), folderLabels = bool("folderLabels", d.folderLabels),
                dockLabels = bool("dockLabels", d.dockLabels),
                drawerStyle = pick("drawerStyle", d.drawerStyle, DRAWER_STYLES), drawerBg = pick("drawerBg", d.drawerBg, DRAWER_BGS),
                drawerCols = int("drawerCols", d.drawerCols, 3..7), drawerLabels = bool("drawerLabels", d.drawerLabels),
                drawerAlpha = int("drawerAlpha", d.drawerAlpha, 0..100), drawerIconScale = int("drawerIconScale", d.drawerIconScale, 60..150),
                drawerSpacing = pick("drawerSpacing", d.drawerSpacing, SPACINGS), drawerSort = pick("drawerSort", d.drawerSort, SORTS), drawerNewTop = bool("drawerNewTop", d.drawerNewTop),
                drawerOrder = o.optJSONArray("drawerOrder")?.let { a -> (0 until minOf(a.length(), 3000)).map { a.optString(it) }.filter { it.isNotEmpty() && it.length < 600 }.distinct() } ?: d.drawerOrder,
                drawerSearch = pick("drawerSearch", d.drawerSearch, TOP_BOTTOM + "off"), drawerRecent = bool("drawerRecent", d.drawerRecent),
                drawerGroups = pick("drawerGroups", d.drawerGroups, listOf("tabs", "folders")), drawerGroupHide = bool("drawerGroupHide", d.drawerGroupHide),
                drawerKeyboard = bool("drawerKeyboard", d.drawerKeyboard), drawerLetters = bool("drawerLetters", d.drawerLetters), drawerBlur = bool("drawerBlur", d.drawerBlur), groups = groups,
                drawerNew = bool("drawerNew", d.drawerNew), drawerAutoGroups = bool("drawerAutoGroups", d.drawerAutoGroups),
                searchContacts = bool("searchContacts", d.searchContacts), searchHidden = bool("searchHidden", d.searchHidden),
                searchShortcuts = bool("searchShortcuts", d.searchShortcuts), searchFolders = bool("searchFolders", d.searchFolders),
                searchFiles = bool("searchFiles", d.searchFiles), searchStore = bool("searchStore", d.searchStore), searchOwn = bool("searchOwn", d.searchOwn), searchCalc = bool("searchCalc", d.searchCalc), searchSettings = bool("searchSettings", d.searchSettings),
                searchCards = bool("searchCards", d.searchCards), searchEvents = bool("searchEvents", d.searchEvents), searchPlaces = bool("searchPlaces", d.searchPlaces), searchCommands = bool("searchCommands", d.searchCommands), searchSites = bool("searchSites", d.searchSites), searchTypos = bool("searchTypos", d.searchTypos), searchRecent = bool("searchRecent", d.searchRecent),
                searchWeb = bool("searchWeb", d.searchWeb), searchStyle = pick("searchStyle", d.searchStyle, SEARCH_STYLES),
                searchShape = pick("searchShape", d.searchShape, BAR_SHAPES),
                searchAlpha = int("searchAlpha", d.searchAlpha, 0..100), searchHeight = int("searchHeight", d.searchHeight, 36..64),
                searchHint = bool("searchHint", d.searchHint), searchIcon = bool("searchIcon", d.searchIcon),
                searchWidth = int("searchWidth", d.searchWidth, 50..100), buttonIcons = buttonIcons,
                drawerSearchAlpha = int("drawerSearchAlpha", d.drawerSearchAlpha, 0..100), drawerSearchHeight = int("drawerSearchHeight", d.drawerSearchHeight, 36..64),
                drawerSearchHint = bool("drawerSearchHint", d.drawerSearchHint), drawerSearchIcon = bool("drawerSearchIcon", d.drawerSearchIcon),
                drawerSearchTint = pick("drawerSearchTint", d.drawerSearchTint, SEARCH_TINTS),
                searchDate = pick("searchDate", d.searchDate, SEARCH_DATES), searchTint = pick("searchTint", d.searchTint, SEARCH_TINTS), searchButtons = buttons("searchButtons") ?: d.searchButtons, drawerSearchButtons = buttons("drawerSearchButtons")?.let { b ->
                    // Ältere Stände kennen den Filter-Knopf noch nicht: einmal vorn dazu, danach entscheidet die eigene Liste
                    // (nur bei freiem Platz: ein eigener Knopf wird nie verdrängt)
                    if (o.has("drawerFilter") || Action.FILTER in b || b.size >= MAX_BUTTONS) b else listOf(Action.FILTER) + b
                } ?: d.drawerSearchButtons,
                drawerSearchStyle = pick("drawerSearchStyle", d.drawerSearchStyle, DRAWER_SEARCH_STYLES), drawerSearchShape = pick("drawerSearchShape", d.drawerSearchShape, BAR_SHAPES),
                drawerTopKind = pick("drawerTopKind", d.drawerTopKind, TOP_KINDS), drawerTopRows = int("drawerTopRows", d.drawerTopRows, 1..3),
                drawerTopStyle = pick("drawerTopStyle", d.drawerTopStyle, TOP_STYLES), drawerHeaders = bool("drawerHeaders", d.drawerHeaders),
                drawerTabs = pick("drawerTabs", d.drawerTabs, TAB_STYLES),
                protectHidden = bool("protectHidden", d.protectHidden), launchAnim = bool("launchAnim", d.launchAnim),
                dockIcons = o.optString("dockIcons", d.dockIcons).takeIf { it.length < 256 } ?: d.dockIcons,
                folderIcons = o.optString("folderIcons", d.folderIcons).takeIf { it.length < 256 } ?: d.folderIcons,
                monoColor = pick("monoColor", d.monoColor, MONO_COLORS), bwTone = pick("bwTone", d.bwTone, BW_TONES),
                iconPack = o.optString("iconPack", d.iconPack).takeIf { it.isEmpty() || it.length < 256 } ?: d.iconPack,
                shape = pick("shape", d.shape, SHAPES), folderStyle = pick("folderStyle", d.folderStyle, FOLDER_STYLES),
                folderShape = pick("folderShape", d.folderShape, FOLDER_SHAPES), folderBg = pick("folderBg", d.folderBg, FOLDER_BGS),
                folderScale = int("folderScale", d.folderScale, 70..115), folderOpen = pick("folderOpen", d.folderOpen, FOLDER_OPENS),
                folderPanel = pick("folderPanel", d.folderPanel, FOLDER_PANELS), folderAlpha = int("folderAlpha", d.folderAlpha, 40..100),
                folderCols = o.optInt("folderCols", d.folderCols).let { v -> if (v == 0 || v in 2..6) v else d.folderCols }, folderTitle = bool("folderTitle", d.folderTitle),
                folderPos = pick("folderPos", d.folderPos, FOLDER_POS), folderY = int("folderY", d.folderY, 10..90),
                folderAlign = pick("folderAlign", d.folderAlign, FOLDER_ALIGNS), folderX = int("folderX", d.folderX, 0..100),
                folderWidth = o.optInt("folderWidth", d.folderWidth).let { if (it == 0 || it in 40..100) it else d.folderWidth },
                folderMargin = int("folderMargin", d.folderMargin, 0..48), folderFrame = pick("folderFrame", d.folderFrame, FOLDER_FRAMES),
                folderCorner = pick("folderCorner", d.folderCorner, FOLDER_CORNERS), folderTitleStyle = pick("folderTitleStyle", d.folderTitleStyle, FOLDER_TITLES),
                folderDim = int("folderDim", d.folderDim, 0..80), folderGap = pick("folderGap", d.folderGap, SPACINGS), folderBorder = bool("folderBorder", d.folderBorder),
                badges = pick("badges", d.badges, BADGES), badgeColor = pick("badgeColor", d.badgeColor, BADGE_COLORS),
                badgePos = pick("badgePos", d.badgePos, BADGE_POS), badgeSize = int("badgeSize", d.badgeSize, 60..160),
                badgeRing = bool("badgeRing", d.badgeRing),
                badgeShape = pick("badgeShape", d.badgeShape, BADGE_SHAPES), badgeStyle = pick("badgeStyle", d.badgeStyle, BADGE_STYLES), badgeEdge = pick("badgeEdge", d.badgeEdge, BADGE_EDGES), badgeDock = bool("badgeDock", d.badgeDock), badgeDrawer = bool("badgeDrawer", d.badgeDrawer),
                badgeFolders = bool("badgeFolders", d.badgeFolders),
                swipeUp = action("swipeUp", d.swipeUp), swipeDown = action("swipeDown", d.swipeDown), twoUp = action("twoUp", d.twoUp),
                twoDown = action("twoDown", d.twoDown), doubleTap = action("doubleTap", d.doubleTap),
                pinch = action("pinch", d.pinch), spread = action("spread", d.spread), homePress = action("homePress", d.homePress),
                wallpaperScroll = bool("wallpaperScroll", d.wallpaperScroll), dim = int("dim", d.dim, 0..70), scrimTop = bool("scrimTop", d.scrimTop),
                scrimBottom = bool("scrimBottom", d.scrimBottom), navShade = bool("navShade", d.navShade), barIcons = pick("barIcons", d.barIcons, BAR_ICONS),
                theme = pick("theme", d.theme, THEMES), hidden = hidden, names = names, icons = icons, defaults = defaults,
                updates = bool("updates", d.updates), autoBackup = bool("autoBackup", d.autoBackup),
                backupFolder = o.optString("backupFolder", d.backupFolder).takeIf { it.length < 1000 } ?: d.backupFolder,
                onboarded = bool("onboarded", d.onboarded), seeded = bool("seeded", d.seeded),
            )
        }
    }
}

/** Verweis auf ein eigenes Symbol (Icon-Paket, Datei, eingebaut, andere App); nur geprüfte Namen. */
object CustomIcon {
    private val PKG = Regex("[A-Za-z0-9_.]{1,200}")
    private val RES = Regex("[a-z0-9_]{1,200}")
    private val FILE = Regex("[a-z0-9]{8,64}\\.png")
    private val CLS = Regex("[A-Za-z0-9_.$]{1,300}")
    private val GLYPH = Regex("glyph:[a-z0-9]{1,30}:[0-9A-Fa-f]{6}:(fill|tonal|dark)")
    fun pack(pkg: String, drawable: String) = "pack:$pkg:$drawable"
    fun file(name: String) = "file:$name"
    /** Form, Hintergrund und Größe dürfen hinter jeder Quelle stehen ([IconLook]). */
    fun valid(v: String): Boolean = v.split('|').let { p -> base(p[0]) && (p.size == 1 || (p.size == 4 && IconLook.extrasValid(p.drop(1)))) }

    /** Dateiname eines eigenen Bilds, sonst null. */
    fun fileOf(v: String): String? = if (v.startsWith("file:")) v.removePrefix("file:").substringBefore('|') else null

    private fun base(v: String): Boolean = when {
        v == IconLook.AUTO || v == IconLook.ORIGINAL -> true
        // Die App selbst in einem Gimbo-Stil oder mit ihrem Bild aus einem Icon-Paket
        v.startsWith(IconLook.LOOK) -> v.removePrefix(IconLook.LOOK).let { it in IconStyle.ALL || ('.' in it && PKG.matches(it)) }
        v.startsWith("pack:") -> v.removePrefix("pack:").split(':').let { it.size == 2 && PKG.matches(it[0]) && RES.matches(it[1]) }
        v.startsWith("file:") -> FILE.matches(v.removePrefix("file:"))
        // Eingebautes Symbol oder das einer anderen App im eigenen Profil
        v.startsWith("glyph:") -> GLYPH.matches(v)
        v.startsWith("app:") -> v.removePrefix("app:").split('/').let { it.size == 2 && PKG.matches(it[0]) && CLS.matches(it[1]) }
        else -> false
    }
}
