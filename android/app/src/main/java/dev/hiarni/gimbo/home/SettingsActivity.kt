package dev.hiarni.gimbo.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class SettingsActivity : ComponentActivity() {
    private val resumed = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val start = intent.getStringExtra("page") ?: "main"
        setContent { HomeTheme { SettingsUi(start, resumed.intValue) { finish() } } }
    }

    override fun onResume() {
        super.onResume()
        resumed.intValue++
        Badges.ensure(this)
    }

    override fun onStop() {
        super.onStop()
        Store.flush()
    }
}

private fun set(f: (Settings) -> Settings) = Store.update(f)

/** [isHome] nur für die README-Bilder (dort gibt es keine Rollen). */
@Composable
internal fun SettingsUi(start: String, tick: Int, isHome: Boolean? = null, onClose: () -> Unit) {
    var stack by remember { mutableStateOf(listOf(start)) }
    val page = stack.last()
    val go = { p: String -> stack = stack + p }
    val back = { if (stack.size > 1) stack = stack.dropLast(1) else onClose() }
    BackHandler { back() }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding()) {
        Header(title(page), onBack = back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            when (page) {
                "main" -> Main(go, tick, isHome)
                "home" -> HomePage()
                "dock" -> DockPage()
                "drawer" -> DrawerPage(go)
                "icons" -> IconsPage()
                "gestures" -> GesturesPage()
                "badges" -> BadgesPage(tick)
                "look" -> LookPage()
                "hidden" -> HiddenPage()
                "access" -> AccessPage(tick)
                "backup" -> BackupPage()
                "about" -> AboutPage(go)
                "changelog" -> ChangelogPage()
            }
        }
    }
}

private fun title(p: String) = when (p) {
    "home" -> t("Startbildschirm", "Home screen")
    "dock" -> t("Dock", "Dock")
    "drawer" -> t("App-Schublade", "App drawer")
    "icons" -> t("Symbole", "Icons")
    "gestures" -> t("Gesten", "Gestures")
    "badges" -> t("Benachrichtigungsmarken", "Notification dots")
    "look" -> t("Darstellung", "Appearance")
    "hidden" -> t("Ausgeblendete Apps", "Hidden apps")
    "access" -> t("Berechtigungen & Akku", "Permissions & battery")
    "backup" -> t("Sicherung", "Backup")
    "about" -> t("Über Gimbo Home", "About Gimbo Home")
    "changelog" -> t("Änderungen", "Changelog")
    else -> t("Einstellungen", "Settings")
}

// ---------------------------------------------------------------- Bausteine

@Composable
private fun Group(title: String? = null, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    if (title != null) Text(title.uppercase(), color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp))
    else Spacer(Modifier.height(10.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).border(1.dp, c.outlineVariant, RoundedCornerShape(24.dp))) { content() }
}

@Composable
private fun Nav(icon: ImageVector, title: String, sub: String? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Orb(icon, 38.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = c.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = c.onSurfaceVariant, fontSize = 13.sp)
        }
        Icon(Ic.Chevron, null, tint = c.onSurfaceVariant)
    }
}

@Composable
private fun Toggle(title: String, sub: String? = null, value: Boolean, onChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.onSurface, fontSize = 16.sp)
            if (sub != null) Text(sub, color = c.onSurfaceVariant, fontSize = 13.sp)
        }
        HomeSwitch(value, onChange)
    }
}

@Composable
private fun Steps(title: String, value: Int, range: IntRange, step: Int = 1, format: (Int) -> String = { it.toString() }, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    var v by remember(value) { mutableStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
        Row {
            Text(title, color = c.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(format(v.roundToInt()), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            v, { v = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
            onValueChangeFinished = { onChange((v / step).roundToInt() * step) },
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
        )
    }
}

@Composable
private fun Choice(title: String, value: String, options: List<Pair<String, String>>, extra: (@Composable (close: () -> Unit) -> Unit)? = null, onChange: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(options.firstOrNull { it.first == value }?.second ?: Actions.label(value), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((k, label) in options) Row(Modifier.fillMaxWidth().clickable { onChange(k); open = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(k == value, { onChange(k); open = false }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                    Text(label, color = c.onSurface, fontSize = 15.sp)
                }
                extra?.invoke { open = false }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(t("Schließen", "Close")) } },
    )
}

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
}

// ---------------------------------------------------------------- Seiten

@Composable
private fun Main(go: (String) -> Unit, tick: Int, isHome: Boolean?) {
    val ctx = LocalContext.current
    val setHome = rememberSetHome()
    val s = Store.settings.value
    val home = remember(tick) { isHome ?: Actions.isDefaultHome(ctx) }
    val update = Updater.state
    if (!home) Box(Modifier.padding(top = 10.dp)) {
        Hint(Ic.Home, t("Gimbo Home ist noch nicht dein Startbildschirm", "Gimbo Home isn't your home screen yet"), t("Festlegen", "Set")) {
            setHome()
        }
    }
    if (update is UpdateState.Available) Box(Modifier.padding(top = 10.dp)) {
        Hint(Ic.Download, t("Version ${update.info.version} ist da", "Version ${update.info.version} is available"), t("Ansehen", "View")) { go("about") }
    }
    Group {
        Nav(Ic.Home, title("home"), "${s.cols} × ${s.rows} · " + t("Symbole ${s.iconScale} %", "icons ${s.iconScale} %")) { go("home") }
        Nav(Ic.Dock, title("dock"), if (s.dock) t("${s.dockSlots} Plätze", "${s.dockSlots} slots") else t("Aus", "Off")) { go("dock") }
        Nav(Ic.Apps, title("drawer"), t("${s.drawerCols} Spalten", "${s.drawerCols} columns")) { go("drawer") }
        Nav(Ic.Palette, title("icons"), if (s.iconPack.isEmpty()) t("System", "System") else t("Icon-Paket", "Icon pack")) { go("icons") }
        Nav(Ic.Gesture, title("gestures"), Actions.label(s.swipeUp) + " · " + Actions.label(s.doubleTap)) { go("gestures") }
        Nav(Ic.Bell, title("badges"), badgeLabel(s.badges)) { go("badges") }
        Nav(Ic.Wallpaper, title("look"), themeLabel(s.theme)) { go("look") }
    }
    Group {
        Nav(Ic.Shield, title("access")) { go("access") }
        Nav(Ic.History, title("backup"), if (s.autoBackup) t("Automatisch täglich", "Automatic, daily") else t("Nur von Hand", "Manual only")) { go("backup") }
        Nav(Ic.Info, title("about"), "Version ${BuildConfig.VERSION_NAME}") { go("about") }
    }
}

@Composable
private fun Hint(icon: ImageVector, text: String, action: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Orb(icon, 36.dp)
        Text(text, color = c.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        Text(action, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

private fun badgeLabel(b: String) = when (b) { "off" -> t("Aus", "Off"); "count" -> t("Zahl", "Number"); else -> t("Punkt", "Dot") }
private fun themeLabel(v: String) = when (v) { "light" -> t("Hell", "Light"); "dark" -> t("Dunkel", "Dark"); else -> t("Wie das System", "System") }

@Composable
private fun HomePage() {
    val s = Store.settings.value
    Group(t("Raster", "Grid")) {
        Steps(t("Spalten", "Columns"), s.cols, 3..8) { v -> set { it.copy(cols = v) } }
        Steps(t("Reihen", "Rows"), s.rows, 3..10) { v -> set { it.copy(rows = v) } }
        Note(t("Was nicht mehr passt, rückt an den nächsten freien Platz.", "Whatever no longer fits moves to the next free spot."))
    }
    Group(t("Symbole", "Icons")) {
        Steps(t("Größe", "Size"), s.iconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(iconScale = v) } }
        Toggle(t("Namen anzeigen", "Show labels"), value = s.labels) { v -> set { it.copy(labels = v) } }
    }
    Group(t("Verhalten", "Behaviour")) {
        Toggle(t("Neue Apps hinzufügen", "Add new apps"), t("Frisch installierte Apps auf den Startbildschirm legen", "Put newly installed apps on the home screen"), s.autoAdd) { v -> set { it.copy(autoAdd = v) } }
        Toggle(t("Layout sperren", "Lock layout"), t("Nichts versehentlich verschieben oder entfernen", "Prevent accidental moves and removals"), s.lockLayout) { v -> set { it.copy(lockLayout = v) } }
        Toggle(t("Seitenpunkte", "Page dots"), value = s.pageDots) { v -> set { it.copy(pageDots = v) } }
        Toggle(t("Hintergrund mitbewegen", "Scroll wallpaper"), value = s.wallpaperScroll) { v -> set { it.copy(wallpaperScroll = v) } }
        Toggle(t("Statusleiste anzeigen", "Show status bar"), value = s.statusBar) { v -> set { it.copy(statusBar = v) } }
        Toggle(t("Querformat erlauben", "Allow landscape"), t("Auf Tablets immer an", "Always on for tablets"), s.rotate) { v -> set { it.copy(rotate = v) } }
    }
}

@Composable
private fun DockPage() {
    val s = Store.settings.value
    Group {
        Toggle(t("Dock anzeigen", "Show dock"), value = s.dock) { v -> set { it.copy(dock = v) } }
        if (s.dock) {
            Steps(t("Plätze", "Slots"), s.dockSlots, 3..7) { v -> set { it.copy(dockSlots = v) } }
            Toggle(t("Hintergrund", "Background"), value = s.dockBg) { v -> set { it.copy(dockBg = v) } }
        }
    }
    Note(t("Ordner lassen sich auch ins Dock legen. Ohne Dock rücken seine Apps auf den Startbildschirm.", "Folders can go into the dock too. Without a dock its apps move to the home screen."))
}

@Composable
private fun DrawerPage(go: (String) -> Unit) {
    val s = Store.settings.value
    Group {
        Steps(t("Spalten", "Columns"), s.drawerCols, 3..7) { v -> set { it.copy(drawerCols = v) } }
        Toggle(t("Namen anzeigen", "Show labels"), value = s.drawerLabels) { v -> set { it.copy(drawerLabels = v) } }
        Steps(t("Deckkraft", "Opacity"), s.drawerAlpha, 0..100, 5, { "$it %" }) { v -> set { it.copy(drawerAlpha = v) } }
        Toggle(t("Tastatur sofort öffnen", "Open keyboard right away"), value = s.drawerKeyboard) { v -> set { it.copy(drawerKeyboard = v) } }
        Toggle(t("Buchstabenleiste", "Letter index"), value = s.drawerLetters) { v -> set { it.copy(drawerLetters = v) } }
    }
    Group { Nav(Ic.Hide, title("hidden"), t("${s.hidden.size} ausgeblendet", "${s.hidden.size} hidden")) { go("hidden") } }
}

@Composable
private fun HiddenPage() {
    val s = Store.settings.value
    val c = MaterialTheme.colorScheme
    Note(t("Ausgeblendete Apps fehlen in der Schublade und in der Suche. Auf dem Startbildschirm bleiben sie, wenn sie dort liegen.", "Hidden apps are missing from the drawer and search. They stay on the home screen if placed there."))
    Group {
        for (app in Apps.list.value) Row(
            Modifier.fillMaxWidth().clickable { set { it.copy(hidden = if (app.key in it.hidden) it.hidden - app.key else it.hidden + app.key) } }.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val spec = IconSpec(36.dp, (36 * LocalContext.current.resources.displayMetrics.density).roundToInt())
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec)
            Text(Apps.label(app), color = c.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
            Checkbox(app.key in s.hidden, null, colors = CheckboxDefaults.colors(checkedColor = Accent))
        }
    }
}

@Composable
private fun IconsPage() {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val packs = remember { IconPacks.installed(ctx) }
    Group(t("Icon-Paket", "Icon pack")) {
        Choice(t("Paket", "Pack"), s.iconPack, listOf("" to t("System", "System")) + packs) { v -> set { it.copy(iconPack = v) } }
        if (packs.isEmpty()) Note(t("Keine Icon-Pakete installiert. Pakete für Nova, ADW oder Apex funktionieren hier auch.", "No icon packs installed. Packs for Nova, ADW or Apex work here too."))
    }
    Group(t("Form", "Shape")) {
        Choice(
            t("Symbolform", "Icon shape"), s.shape,
            listOf("system" to t("Wie das System", "System"), "circle" to t("Kreis", "Circle"), "squircle" to "Squircle",
                "rounded" to t("Abgerundet", "Rounded"), "square" to t("Quadrat", "Square")),
        ) { v -> set { it.copy(shape = v) } }
        Note(t("Gilt für moderne (adaptive) Symbole; ältere bekommen eine weiße Fläche in derselben Form.", "Applies to modern (adaptive) icons; older ones get a white backdrop in the same shape."))
    }
}

@Composable
private fun GesturesPage() {
    val s = Store.settings.value
    val actions = Action.ALL.map { it to Actions.label(it) }
    @Composable
    fun row(title: String, value: String, home: Boolean = false, onChange: (String) -> Unit) {
        val opts = if (home) actions.map { if (it.first == Action.NONE) it.first to t("Zur ersten Seite", "Go to first page") else it } else actions
        Choice(title, value, opts, extra = { close -> AppPick { key -> onChange(Action.APP + key); close() } }, onChange = onChange)
    }
    Group {
        row(t("Nach oben wischen", "Swipe up"), s.swipeUp) { v -> set { it.copy(swipeUp = v) } }
        row(t("Nach unten wischen", "Swipe down"), s.swipeDown) { v -> set { it.copy(swipeDown = v) } }
        row(t("Doppelt tippen", "Double tap"), s.doubleTap) { v -> set { it.copy(doubleTap = v) } }
        row(t("Zwei Finger zusammenziehen", "Pinch in"), s.pinch) { v -> set { it.copy(pinch = v) } }
        row(t("Home-Taste auf dem Startbildschirm", "Home button on home screen"), s.homePress, home = true) { v -> set { it.copy(homePress = v) } }
    }
    Note(t("„Bildschirm sperren“ und „Letzte Apps“ brauchen die Bedienungshilfe von Gimbo Home (siehe Berechtigungen). Sie liest keine Inhalte.",
        "“Lock screen” and “Recent apps” need the Gimbo Home accessibility service (see Permissions). It reads no content."))
}

/** Unter den Aktionen: eine App als Ziel wählen. */
@Composable
private fun AppPick(onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp, horizontal = 12.dp)) {
        Text(t("App öffnen …", "Open app …"), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    if (open) Column(Modifier.heightIn(max = 320.dp)) {
        LazyColumn {
            items(Apps.list.value, key = { it.key }) { a ->
                Text(Apps.label(a), color = c.onSurface, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(a.key) }.padding(vertical = 9.dp, horizontal = 12.dp))
            }
        }
    }
}

@Composable
private fun BadgesPage(tick: Int) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val allowed = remember(tick) { Badges.allowed(ctx) }
    Group {
        Choice(t("Anzeige", "Style"), s.badges, listOf("off" to t("Aus", "Off"), "dot" to t("Punkt", "Dot"), "count" to t("Zahl", "Number"))) { v -> set { it.copy(badges = v) } }
    }
    if (s.badges != "off") Group(t("Zugriff", "Access")) {
        if (allowed) Note(if (Badges.connected.value) t("Erlaubt und verbunden.", "Allowed and connected.") else t("Erlaubt, verbindet gerade …", "Allowed, connecting …"))
        else Nav(Ic.Bell, t("Zugriff auf Benachrichtigungen erlauben", "Allow notification access"), t("Nötig für die Marken", "Needed for the dots")) { Actions.openNotificationAccess(ctx) }
    }
    if (s.badges != "off" && !allowed) RestrictedHint()
    Note(t(
        "Gimbo Home zählt nur, welche Apps Meldungen haben. Inhalte werden weder gelesen noch gespeichert oder gesendet. Was eine App in den System-Einstellungen ohne „App-Symbol-Marke“ eingestellt hat, zählt nicht mit, ebenso laufende Dienste wie Musik oder Navigation.",
        "Gimbo Home only counts which apps have notifications. Content is never read, stored or sent. Channels set to hide the app icon badge in system settings don't count, nor do ongoing services like music or navigation.",
    ))
}

@Composable
private fun LookPage() {
    val s = Store.settings.value
    Group {
        Choice(t("Design", "Theme"), s.theme, listOf("system" to themeLabel("system"), "light" to themeLabel("light"), "dark" to themeLabel("dark"))) { v -> set { it.copy(theme = v) } }
    }
    Note(t("Gilt für Schublade, Menüs und Einstellungen. Der Startbildschirm zeigt dein Hintergrundbild.", "Applies to the drawer, menus and settings. The home screen shows your wallpaper."))
}

@Composable
private fun AccessPage(tick: Int) {
    val ctx = LocalContext.current
    val setHome = rememberSetHome()
    val home = remember(tick) { Actions.isDefaultHome(ctx) }
    val badges = remember(tick) { Badges.allowed(ctx) }
    val access = remember(tick) { Actions.accessibilityOn(ctx) }
    val battery = remember(tick) { Actions.ignoresBattery(ctx) }
    var notify by remember(tick) { mutableStateOf(Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }
    Group(t("Nötig", "Required")) {
        Status(t("Standard-Startbildschirm", "Default home app"), t("Damit die Home-Taste hierher führt", "So the home button leads here"), home) {
            setHome()
        }
    }
    Group(t("Für Extras", "For extras")) {
        Status(t("Benachrichtigungszugriff", "Notification access"), t("Für die Marken an den Symbolen", "For the dots on icons"), badges) { Actions.openNotificationAccess(ctx) }
        Status(t("Bedienungshilfe", "Accessibility"), t("Nur für Sperren und „Letzte Apps“ per Geste", "Only for lock and “Recent apps” gestures"), access) { Actions.openAccessibility(ctx) }
        if (Build.VERSION.SDK_INT >= 33) Status(t("Benachrichtigungen", "Notifications"), t("Für den Hinweis auf Updates", "For update notices"), notify) { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
    if (!badges || !access) RestrictedHint()
    if (Actions.strictMaker) Group(t("Für deinen Hersteller", "For your device maker")) {
        Status(t("Akku-Optimierung aus", "Battery optimization off"), t("Hält die Marken zuverlässig, kostet praktisch keinen Akku: Gimbo Home arbeitet nur, wenn eine Meldung kommt", "Keeps the dots reliable at practically no battery cost: Gimbo Home only works when a notification arrives"), battery) { Actions.askBattery(ctx) }
        Nav(Ic.Battery, t("Autostart erlauben", "Allow autostart"), t("Manche Hersteller beenden sonst den Markendienst", "Some makers otherwise stop the dot service")) { Actions.openAutostart(ctx) }
    }
    Note(t(
        "Gimbo Home hat keinen Dienst, der im Hintergrund läuft, und keinen Internetzugang außer der Update-Prüfung bei GitHub (alle 3 Stunden beim Öffnen, abschaltbar).",
        "Gimbo Home runs no background service and uses the internet only for the update check on GitHub (every 3 hours when opened, can be turned off).",
    ))
}

/**
 * „Als Standard festlegen“: die Rollen-Abfrage braucht startActivityForResult (mit NEW_TASK schließt sie sich sofort).
 * Zeigt Android sie nicht mehr (nach zweimaligem Ablehnen), führt der Weg zu den Standard-Apps.
 */
@Composable
private fun rememberSetHome(): () -> Unit {
    val ctx = LocalContext.current
    val started = remember { longArrayOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Nur wenn Android die Abfrage gar nicht gezeigt hat (kommt sofort zurück); wer bewusst ablehnt, bleibt hier.
        // Unter Android 10 ist die Abfrage ohnehin schon die Einstellungsseite.
        if (Build.VERSION.SDK_INT >= 29 && !Actions.isDefaultHome(ctx) && System.currentTimeMillis() - started[0] < 700) Actions.openHomeSettings(ctx)
    }
    return { started[0] = System.currentTimeMillis(); runCatching { launcher.launch(Actions.homeRoleIntent(ctx)) }.onFailure { Actions.openHomeSettings(ctx) } }
}

/** Ab Android 13 sperrt das System bei Apps aus dem Browser Benachrichtigungszugriff und Bedienungshilfen, bis man sie freigibt. */
@Composable
private fun RestrictedHint() {
    if (Build.VERSION.SDK_INT < 33) return
    val ctx = LocalContext.current
    Note(t(
        "Ausgegraut? Android sperrt diese Rechte bei Apps, die nicht aus dem Play Store kommen. Freigeben: App-Info › ⋮ (oben rechts) › „Eingeschränkte Einstellungen zulassen“, dann hier erneut einschalten.",
        "Greyed out? Android restricts these for apps not installed from the Play Store. To allow: App info › ⋮ (top right) › “Allow restricted settings”, then turn it on here again.",
    ))
    Group { Nav(Ic.Info, t("App-Info öffnen", "Open app info")) { Actions.open(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) } }
}

@Composable
private fun Status(title: String, sub: String, ok: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.onSurface, fontSize = 16.sp)
            Text(sub, color = c.onSurfaceVariant, fontSize = 13.sp)
        }
        Text(if (ok) t("An", "On") else t("Einschalten", "Turn on"), color = if (ok) c.onSurfaceVariant else Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun BackupPage() {
    val ctx = LocalContext.current
    val s = Store.settings.value
    var pending by remember { mutableStateOf<Pair<Settings, List<Item>>?>(null) }
    var list by remember { mutableStateOf(Store.autoBackups()) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val ok = runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.backupJson().toString(2).toByteArray()) } }.isSuccess
        Apps.toast(ctx, if (ok) t("Gesichert", "Saved") else t("Speichern fehlgeschlagen", "Saving failed"))
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // Höchstens 2 MB lesen (Vertrauensgrenze: fremde Datei)
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (out.size() <= 2 * 1024 * 1024) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
        pending = text?.let(Store::parseBackup) ?: run { Apps.toast(ctx, t("Keine gültige Gimbo-Home-Sicherung", "Not a valid Gimbo Home backup")); null }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        // Bisherigen Ordner freigeben, sonst sammeln sich Freigaben an
        val old = Store.settings.value.backupFolder
        if (old.isNotEmpty() && old != uri.toString()) runCatching {
            ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        set { it.copy(backupFolder = uri.toString()) }
        Store.flush()
    }
    Group(t("Von Hand", "Manual")) {
        Nav(Ic.Upload, t("Sicherung speichern", "Save backup"), t("Startbildschirm und alle Einstellungen in eine Datei", "Home screen and all settings to a file")) {
            export.launch("Gimbo-Home-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(Date()) + ".json")
        }
        Nav(Ic.Download, t("Sicherung laden", "Load backup"), t("Ersetzt Startbildschirm und Einstellungen", "Replaces home screen and settings")) {
            import.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
        }
    }
    Group(t("Automatisch", "Automatic")) {
        Toggle(t("Tägliche Sicherung", "Daily backup"), t("Hebt den Stand der letzten 7 Tage auf", "Keeps the state of the last 7 days"), s.autoBackup) { v -> set { it.copy(autoBackup = v) } }
        if (s.autoBackup) {
            Nav(Ic.Folder, t("Zusätzlich in einen Ordner", "Also to a folder"),
                if (s.backupFolder.isEmpty()) t("Übersteht auch eine Neuinstallation", "Survives a reinstall too")
                else Uri.parse(s.backupFolder).lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: t("Ordner gewählt", "Folder chosen")) { folder.launch(null) }
            Store.folderError.value?.let { Note(t("Ordner nicht beschreibbar: $it", "Folder not writable: $it")) }
            if (s.backupFolder.isNotEmpty()) Nav(Ic.Close, t("Ordner nicht mehr benutzen", "Stop using the folder")) {
                runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(s.backupFolder), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                set { it.copy(backupFolder = "") }
            }
        }
    }
    if (list.isNotEmpty()) Group(t("Zurück zu einem Stand", "Restore a state")) {
        for (f in list) Nav(Ic.History, day(f), t("Stand vor den Änderungen dieses Tages", "State before that day's changes")) {
            pending = Store.readBackup(f)?.let { Store.parseBackup(it, local = true) }
        }
    }
    pending?.let { data ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(t("Sicherung übernehmen?", "Restore backup?")) },
            text = { Text(t("Startbildschirm und Einstellungen werden ersetzt (${data.second.size} Einträge). Widgets verbinden sich neu, wo Android es erlaubt; sonst zeigen sie „Widget einrichten“.",
                "Home screen and settings will be replaced (${data.second.size} items). Widgets reconnect where Android allows; otherwise they show “Set up widget”.")) },
            confirmButton = { TextButton({ Store.restore(data); Widgets.rebind(); Widgets.cleanup(Store.items.value); Icons.clear(); Badges.refresh(); pending = null; list = Store.autoBackups(); Apps.toast(ctx, t("Übernommen", "Restored")) }) { Text(t("Übernehmen", "Restore")) } },
            dismissButton = { TextButton({ pending = null }) { Text(t("Abbrechen", "Cancel")) } },
        )
    }
}

private fun day(f: File): String = runCatching {
    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(f.name.removePrefix("auto-").removeSuffix(".json"))!!
    DateFormat.getDateInstance(DateFormat.FULL).format(d)
}.getOrDefault(f.name)

@Composable
private fun AboutPage(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val uri = LocalUriHandler.current
    val c = MaterialTheme.colorScheme
    val state = Updater.state
    LaunchedEffect(Unit) { if (state == UpdateState.Idle) thread { Updater.check(ctx) } }
    Group {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text("Gimbo Home ${BuildConfig.VERSION_NAME}", color = c.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(t("Schlanker Startbildschirm ohne Werbung, Konto und Tracking.", "A lean home screen without ads, accounts or tracking."), color = c.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            when (state) {
                UpdateState.Idle, UpdateState.Checking -> Text(t("Suche nach Updates …", "Checking for updates …"), color = c.onSurfaceVariant, fontSize = 14.sp)
                UpdateState.UpToDate -> Text(t("Aktuell", "Up to date"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                is UpdateState.Available -> {
                    Text(t("Version ${state.info.version} ist da", "Version ${state.info.version} is available"), color = c.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    for (n in state.info.notes) Text("• $n", color = c.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    AirButton(t("Installieren", "Install"), Modifier.fillMaxWidth().padding(top = 12.dp)) { thread { Updater.install(ctx) } }
                }
                is UpdateState.Downloading -> {
                    Text(t("Lädt …", "Downloading …"), color = c.onSurfaceVariant, fontSize = 14.sp)
                    LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth().padding(top = 8.dp), color = Accent)
                }
                is UpdateState.Installing -> Text(t("Wird installiert …", "Installing …"), color = c.onSurfaceVariant, fontSize = 14.sp)
                is UpdateState.Failed -> {
                    Text(state.message, color = c.error, fontSize = 14.sp)
                    TextButton({ thread { if (state.info != null) Updater.install(ctx) else Updater.check(ctx) } }) { Text(t("Nochmal", "Retry")) }
                }
            }
        }
    }
    Group {
        Toggle(t("Automatisch nach Updates suchen", "Check for updates automatically"), t("Höchstens alle 3 Stunden, nur bei GitHub", "At most every 3 hours, only on GitHub"), s.updates) { v -> set { it.copy(updates = v) } }
        Nav(Ic.Refresh, t("Jetzt prüfen", "Check now")) { thread { Updater.check(ctx) } }
        Nav(Ic.History, title("changelog")) { go("changelog") }
        Nav(Ic.Code, "GitHub", "github.com/Hiarni/Gimbo-Home") { uri.openUri("https://github.com/Hiarni/Gimbo-Home") }
    }
    Note(t("Updates sind mit dem Gimbo-Schlüssel signiert; ohne gültige Signatur installiert Gimbo Home nichts. MIT-Lizenz.",
        "Updates are signed with the Gimbo key; without a valid signature Gimbo Home installs nothing. MIT license."))
}

@Composable
private fun ChangelogPage() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val entries = remember { Changelog.load(ctx) }
    for (e in entries) Group(e.version) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in e.points) Text("• $p", color = c.onSurface, fontSize = 14.sp)
            if (e.fixes.isNotEmpty()) {
                Text(t("Fehlerbehebungen", "Fixes"), color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                for (f in e.fixes) Text("• $f", color = c.onSurfaceVariant, fontSize = 13.sp)
            }
        }
    }
}
