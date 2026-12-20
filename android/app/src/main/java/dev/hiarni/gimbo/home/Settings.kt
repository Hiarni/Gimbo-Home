package dev.hiarni.gimbo.home

import org.json.JSONArray
import org.json.JSONObject

/** Was eine Geste oder die Home-Taste auslöst. „app:<Schlüssel>“ öffnet eine App. */
object Action {
    const val NONE = "none"
    const val DRAWER = "drawer"
    const val SEARCH = "search"
    const val NOTIFICATIONS = "notifications"
    const val QUICK = "quick"
    const val LOCK = "lock"
    const val RECENTS = "recents"
    const val SETTINGS = "settings"
    const val APP = "app:"
    val ALL = listOf(NONE, DRAWER, SEARCH, NOTIFICATIONS, QUICK, LOCK, RECENTS, SETTINGS)
}

/** Alle Einstellungen; unveränderlich, jede Änderung ist eine Kopie (so sieht Compose sie sofort). */
data class Settings(
    // Startbildschirm
    val cols: Int = 5,
    val rows: Int = 6,
    val iconScale: Int = 100,
    val labels: Boolean = true,
    val pageDots: Boolean = true,
    val wallpaperScroll: Boolean = true,
    val statusBar: Boolean = true,
    val lockLayout: Boolean = false,
    val autoAdd: Boolean = true,
    val rotate: Boolean = false,
    // Dock
    val dock: Boolean = true,
    val dockSlots: Int = 5,
    val dockBg: Boolean = true,
    // App-Schublade
    val drawerCols: Int = 5,
    val drawerLabels: Boolean = true,
    val drawerAlpha: Int = 94,
    val drawerKeyboard: Boolean = false,
    val drawerLetters: Boolean = true,
    // Symbole
    val iconPack: String = "",
    val shape: String = "system",
    // Marken
    val badges: String = "dot",
    // Gesten
    val swipeUp: String = Action.DRAWER,
    val swipeDown: String = Action.NOTIFICATIONS,
    val doubleTap: String = Action.LOCK,
    val pinch: String = Action.SETTINGS,
    val homePress: String = Action.NONE,
    // Darstellung
    val theme: String = "system",
    // Apps
    val hidden: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
    // Sonstiges
    val updates: Boolean = true,
    val autoBackup: Boolean = true,
    val backupFolder: String = "",
    val onboarded: Boolean = false,
) {
    val grid get() = Grid(cols, rows)

    fun toJson(): JSONObject = JSONObject().apply {
        put("cols", cols); put("rows", rows); put("iconScale", iconScale); put("labels", labels); put("pageDots", pageDots)
        put("wallpaperScroll", wallpaperScroll); put("statusBar", statusBar); put("lockLayout", lockLayout); put("autoAdd", autoAdd)
        put("rotate", rotate); put("dock", dock); put("dockSlots", dockSlots); put("dockBg", dockBg)
        put("drawerCols", drawerCols); put("drawerLabels", drawerLabels); put("drawerAlpha", drawerAlpha)
        put("drawerKeyboard", drawerKeyboard); put("drawerLetters", drawerLetters)
        put("iconPack", iconPack); put("shape", shape); put("badges", badges)
        put("swipeUp", swipeUp); put("swipeDown", swipeDown); put("doubleTap", doubleTap); put("pinch", pinch); put("homePress", homePress)
        put("theme", theme); put("hidden", JSONArray(hidden.sorted())); put("names", JSONObject(names as Map<*, *>))
        put("updates", updates); put("autoBackup", autoBackup); put("backupFolder", backupFolder); put("onboarded", onboarded)
    }

    companion object {
        val SHAPES = listOf("system", "circle", "squircle", "rounded", "square")
        val BADGES = listOf("off", "dot", "count")
        val THEMES = listOf("system", "light", "dark")

        /** Liest Einstellungen (auch aus fremden Dateien): fehlende oder ungültige Werte nehmen den Standard. */
        fun fromJson(o: JSONObject?): Settings {
            val d = Settings()
            if (o == null) return d
            fun int(k: String, def: Int, r: IntRange) = o.optInt(k, def).let { if (it in r) it else def }
            fun bool(k: String, def: Boolean) = o.optBoolean(k, def)
            fun pick(k: String, def: String, allowed: List<String>) = o.optString(k, def).let { if (it in allowed) it else def }
            fun action(k: String, def: String) = o.optString(k, def).let { if (it in Action.ALL || (it.startsWith(Action.APP) && it.length < 600)) it else def }
            val hidden = o.optJSONArray("hidden")?.let { a -> (0 until minOf(a.length(), 2000)).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() && s.length < 600 } }.toSet() } ?: d.hidden
            val names = o.optJSONObject("names")?.let { n -> n.keys().asSequence().take(2000).filter { it.length < 600 }.associateWith { n.optString(it).take(60) }.filterValues { it.isNotBlank() } } ?: d.names
            return Settings(
                cols = int("cols", d.cols, 3..8), rows = int("rows", d.rows, 3..10), iconScale = int("iconScale", d.iconScale, 60..150),
                labels = bool("labels", d.labels), pageDots = bool("pageDots", d.pageDots), wallpaperScroll = bool("wallpaperScroll", d.wallpaperScroll),
                statusBar = bool("statusBar", d.statusBar), lockLayout = bool("lockLayout", d.lockLayout), autoAdd = bool("autoAdd", d.autoAdd),
                rotate = bool("rotate", d.rotate), dock = bool("dock", d.dock), dockSlots = int("dockSlots", d.dockSlots, 3..7), dockBg = bool("dockBg", d.dockBg),
                drawerCols = int("drawerCols", d.drawerCols, 3..7), drawerLabels = bool("drawerLabels", d.drawerLabels),
                drawerAlpha = int("drawerAlpha", d.drawerAlpha, 0..100), drawerKeyboard = bool("drawerKeyboard", d.drawerKeyboard),
                drawerLetters = bool("drawerLetters", d.drawerLetters),
                iconPack = o.optString("iconPack", d.iconPack).takeIf { it.isEmpty() || it.length < 256 } ?: d.iconPack,
                shape = pick("shape", d.shape, SHAPES), badges = pick("badges", d.badges, BADGES),
                swipeUp = action("swipeUp", d.swipeUp), swipeDown = action("swipeDown", d.swipeDown), doubleTap = action("doubleTap", d.doubleTap),
                pinch = action("pinch", d.pinch), homePress = action("homePress", d.homePress),
                theme = pick("theme", d.theme, THEMES), hidden = hidden, names = names,
                updates = bool("updates", d.updates), autoBackup = bool("autoBackup", d.autoBackup),
                backupFolder = o.optString("backupFolder", d.backupFolder).takeIf { it.length < 1000 } ?: d.backupFolder,
                onboarded = bool("onboarded", d.onboarded),
            )
        }
    }
}
