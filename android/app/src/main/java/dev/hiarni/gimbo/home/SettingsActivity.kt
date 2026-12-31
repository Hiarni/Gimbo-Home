package dev.hiarni.gimbo.home

import androidx.core.net.toUri
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import android.content.Context
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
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
        // Die geschützte Liste nie direkt von außen öffnen
        // Fremde Apps können die Einstellungen öffnen: unlesbare Extras (fremde Klassen) nicht abstürzen lassen
        val start = (runCatching { intent.getStringExtra("page") }.getOrNull() ?: "main").let { if (it == "hidden" && Store.settings.value.protectHidden) "main" else it } // dort sitzt der Eintrag zum Entsperren
        setContent {
            val dark = isDark()
            androidx.compose.runtime.SideEffect { Icons.setDark(dark) }
            // Wie der Startbildschirm immer links nach rechts: die Texte gibt es nur auf Deutsch und Englisch, gespiegelt zeigten die Pfeile falsch herum
            HomeTheme {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    SettingsUi(start, resumed.intValue) { finish() }; ChooserHost(); NoticeHost(24.dp)
                }
            }
        }
        if (savedInstanceState == null) installFrom(intent)
    }

    companion object {
        /** Eine bestimmte Seite öffnen: die Einstellungen laufen in eigener Aufgabe, ohne CLEAR_TASK käme nur die zuletzt offene Seite nach vorn. */
        fun page(ctx: android.content.Context, page: String): Intent = Intent(ctx, SettingsActivity::class.java).putExtra("page", page)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !isChangingConfigurations) { BackupHold.clear(); RestoreHold.take() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        installFrom(intent)
    }

    /** „Installieren“ aus der Benachrichtigung; war die App inzwischen beendet, erst neu bei GitHub fragen. */
    private fun installFrom(i: Intent?) {
        // Nur unsere eigene Benachrichtigung darf das Update anstoßen, und nur beim Antippen: öffnet man die Einstellungen später aus
        // „Letzte Apps“, liefert Android den alten Aufruf samt Token noch einmal
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val token = runCatching { i.getStringExtra("install") }.getOrNull() ?: return
        if (token != HomeActivity.installToken(this)) return
        i.removeExtra("install")
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).cancel(HomeActivity.UPDATE_ID) }
        val app = applicationContext
        // Fragt vor dem Laden selbst neu bei GitHub (auch, wenn die App inzwischen beendet war)
        Updater.forgetPrompt()
        thread(name = "gimbo-update") { Updater.install(app) }
    }

    override fun onPause() {
        super.onPause()
        Updater.paused()
    }

    override fun onResume() {
        super.onResume()
        Updater.resumed(this)
        resumed.intValue++
        if (BackupHold.relock) { BackupHold.relock = false; BackupHold.again.intValue++ }
        Badges.ensure(this)
    }

    override fun onStop() {
        super.onStop()
        Store.flush()
        // Drehen, Hell/Dunkel, geteilter Bildschirm: kein Verlassen, die Liste bleibt offen
        if (!isChangingConfigurations) {
            // Offene Rückfrage zum Umzug: sie verschwindet mit dem Sperren, bei der Rückkehr wieder nach dem Entsperren fragen
            if (Guard.unlocked && BackupHold.foreign.value != null) BackupHold.relock = true
            Guard.unlocked = false
        }
    }
}

/** Zuschneiden über das System; kann es das Bild nicht (fremder Anbieter), direkt für Start- und Sperrbildschirm setzen. */
private suspend fun setWallpaper(ctx: android.content.Context, uri: android.net.Uri) {
    val wm = android.app.WallpaperManager.getInstance(ctx)
    val crop = runCatching { wm.getCropAndSetWallpaperIntent(uri) }.getOrNull()
    if (crop != null && Actions.open(ctx, crop)) return
    val ok = withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.openInputStream(uri)?.use { wm.setStream(it) } != null }.getOrDefault(false)
    }
    Apps.toast(ctx, if (ok) t("Hintergrundbild gesetzt", "Wallpaper set") else t("Bild lässt sich nicht verwenden", "Can't use this image"))
}

/** Laden einer Sicherung überlebt den Neuaufbau der Einstellungen (Drehen beim Entsperren, auch mit PIN-Fenster). */
private val RestoreScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)

/** Offene Rückfragen der Seite Sicherung: überstehen den Neuaufbau (Drehen), gehen beim Schließen der Einstellungen. */
private object BackupHold {
    val pending = mutableStateOf<Pair<Settings, List<Item>>?>(null)
    val pendingImages = mutableStateOf<Map<String, ByteArray>>(emptyMap())
    /** Beim Sichern installierte Apps ([Store.appsFrom]), gehört zu [pending]. */
    var apps: Set<String> = emptySet()
    val foreign = mutableStateOf<LauncherImport.Result?>(null)
    val reading = mutableStateOf(false)
    /** Die Rückfrage zum Umzug war offen, als die Einstellungen verlassen wurden; [again] steigt bei der Rückkehr. */
    var relock = false
    val again = mutableIntStateOf(0)
    /** Steigt beim Schließen der Einstellungen: ein danach erst fertiges Lesen bringt keinen alten Dialog mehr (nur im Hauptthread). */
    var gen = 0
    fun clear() { gen++; pending.value = null; pendingImages.value = emptyMap(); foreign.value = null; reading.value = false; relock = false }
}

private object RestoreHold {
    var data: Pair<Settings, List<Item>>? = null
    var images: Map<String, ByteArray> = emptyMap()
    /** Wie [images] beim Bestätigen festgehalten: ein später fertiges Lesen darf die Liste nicht austauschen. */
    var apps: Set<String> = emptySet()
    fun take() = (data to images).also { data = null; images = emptyMap() }
}

/** Verknüpfungen sofort anheften: der Startbildschirm läuft vielleicht gerade nicht und gleicht erst später ab. */
private fun pinNow() {
    val t = pinTargets(Store.settings.value, Store.items.value)
    RestoreScope.launch(Dispatchers.IO) { Apps.syncAllPins(t) }
}

/** Entsperren mit Fingerabdruck, Gesicht oder PIN des Geräts; ohne Bildschirmsperre gibt es nichts zu schützen. */
object Guard {
    // Beobachtet: offene Dialoge und Vorschauen bauen sich beim Sperren sofort ohne die geschützten Apps neu auf
    var unlocked by mutableStateOf(false)

    fun secure(ctx: android.content.Context) = runCatching { ctx.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true }.getOrDefault(false)
}

/** Liefert eine Funktion, die [onOk] erst nach Entsperren ausführt (bis die Einstellungen verlassen werden). */
@Composable
fun rememberUnlock(onCancel: () -> Unit = {}, onOk: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val ok = androidx.compose.runtime.rememberUpdatedState(onOk)
    val no = androidx.compose.runtime.rememberUpdatedState(onCancel)
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) { Guard.unlocked = true; ok.value() } else no.value()
    }
    return remember(ctx) {
        {
            if (Guard.unlocked || !Guard.secure(ctx)) { Guard.unlocked = true; ok.value() }
            else if (Build.VERSION.SDK_INT >= 29) {
                val title = t("Ausgeblendete Apps", "Hidden apps")
                val b = android.hardware.biometrics.BiometricPrompt.Builder(ctx).setTitle(title)
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL) else b.setDeviceCredentialAllowed(true)
                runCatching {
                    b.build().authenticate(android.os.CancellationSignal(), ctx.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        // Kann nach einem Neuaufbau (Drehen während der Abfrage) eintreffen: dann gehören die Starter der alten Oberfläche
                        // nicht mehr dazu und würfen. Entsperrt ist trotzdem, das nächste Tippen geht ohne Abfrage durch
                        override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { Guard.unlocked = true; runCatching { ok.value() } }
                        // Abgebrochen oder gescheitert (Fehlversuche lässt die Abfrage selbst noch einmal zu)
                        override fun onAuthenticationError(code: Int, msg: CharSequence?) { runCatching { no.value() } }
                    })
                }.onFailure { no.value(); Apps.toast(ctx, t("Entsperren nicht möglich", "Can't unlock")) }
            } else {
                @Suppress("DEPRECATION")
                val i = ctx.getSystemService(android.app.KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(t("Ausgeblendete Apps", "Hidden apps"), null)
                // Stammt der Aufruf noch aus einer abgebauten Oberfläche, ist deren Starter abgemeldet und würfe
                if (i != null) runCatching { legacy.launch(i) }.onFailure { no.value() } else { Guard.unlocked = true; ok.value() }
            }
        }
    }
}

private fun set(f: (Settings) -> Settings) = Store.update(f)

/** Für alles, was Seiten, Raster oder Dock-Plätze ändert: bei gesperrtem Layout nur der Hinweis. */
internal fun setLayout(ctx: Context, f: (Settings) -> Settings): Boolean {
    if (Store.settings.value.lockLayout) { lockedNotice(ctx); return false }
    Store.update(f)
    return true
}

/** Fremde App öffnen (Bildauswahl, Dateien, Browser): fehlt sie oder ist sie deaktiviert, wirft Android; dann sagen statt abstürzen. */
private inline fun opening(ctx: android.content.Context, open: () -> Unit) {
    runCatching(open).onFailure { noApp(ctx) }
}

/** [isHome] nur für die README-Bilder (dort gibt es keine Rollen). */
@Composable
internal fun SettingsUi(start: String, tick: Int, isHome: Boolean? = null, onClose: () -> Unit) {
    // Übersteht Drehen und Hell/Dunkel-Wechsel, sonst ginge die Unterseite samt offener Dateiwahl verloren
    var stack by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(listOf(start)) }
    val page = stack.last()
    // Entsperrt nennen auch Gesten, Knöpfe und „immer …“-Zeilen geschützte Apps beim Namen: Schutz für alle Seiten, nicht nur für die Liste
    SecureWhileHiddenShown()
    val go = { p: String -> stack = stack + p }
    val back = { if (stack.size > 1) stack = stack.dropLast(1) else onClose() }
    BackHandler { back() }
    // Nach Verlassen (Home, Zuletzt verwendet) ist die geschützte Liste wieder zu
    LaunchedEffect(tick) {
        if (Store.settings.value.protectHidden && !Guard.unlocked && "hidden" in stack) stack = stack.filter { it != "hidden" }.ifEmpty { listOf("main") }
    }
    val c = MaterialTheme.colorScheme
    // Jede Unterseite beginnt oben; die Hauptseite steht nach dem Zurück, wo man sie verließ
    val mainScroll = rememberScrollState()
    val scroll = if (page == "main") mainScroll else key(page) { rememberScrollState() }
    androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides lightGround(c.background)) {
    Box(Modifier.fillMaxSize().background(c.background)) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        // Gruppen zählen beim Tiefenmesser rechts; je Seite neu
        val depth = remember(page, scroll) { Depth(scroll) }
        if (page == "main") Header(title(page), onBack = back)
        else Header(title(page), onBack = back, parent = if (page == "manyicons") title("icons") else t("Einstellungen", "Settings"), end = { DepthLabel(depth) })
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = sidePad(maxWidth)
        // Lange Liste: nur die sichtbaren Zeilen bauen; gesperrt nichts davon zeichnen, auch nicht im ersten Bild nach der Rückkehr
        if (page == "hidden") { if (!hiddenLocked()) HiddenPage(side, tick) } else if (page == "manyicons") ManyIconsPage(side) else
        {
        androidx.compose.runtime.CompositionLocalProvider(LocalDepth provides if (page == "main") null else depth) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom)).padding(horizontal = side).padding(bottom = 24.dp)) {
            when (page) {
                "main" -> Main(go, tick, isHome)
                "home" -> HomePage()
                "pages" -> PagesPage()
                "wallpaper" -> WallpaperPage()
                "groups" -> GroupsPage()
                "dock" -> DockPage()
                "drawer" -> DrawerPage(go)
                "search" -> SearchPage(tick)
                "icons" -> IconsPage(tick, go)
                "folders" -> FoldersPage()
                "gestures" -> GesturesPage()
                "badges" -> BadgesPage(tick)
                "look" -> LookPage()
                "access" -> AccessPage(tick)
                "backup" -> BackupPage()
                "about" -> AboutPage(go, tick, isHome)
                "licenses" -> LicensesPage()
            }
        }
        }
        if (page != "main") DepthGauge(depth, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom)).padding(top = 14.dp, bottom = 18.dp)
            // Im Rand neben den Karten, auf Tablets gleich daneben statt am Fensterrand
            .padding(end = (side - 17.dp).coerceAtLeast(0.dp)).width(18.dp).fillMaxHeight())
        }
        }
    }
        // Bei Tasten-Navigation lassen manche Systeme (MIUI, HyperOS) die Leiste ganz durchsichtig: Inhalt liefe sonst unter die Tasten
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsBottomHeight(WindowInsets.tappableElement).background(c.background.copy(alpha = 0.94f)))
    }
    }
}

/** Seitentitel auch für die Suche des Startbildschirms. */
internal fun settingsTitle(p: String) = title(p)

private fun title(p: String) = when (p) {
    "home" -> t("Raster und Namen", "Grid and labels")
    "search" -> t("Suche", "Search")
    "pages" -> t("Seiten", "Pages")
    "wallpaper" -> t("Hintergrundbild", "Wallpaper")
    "groups" -> t("Gruppen", "Groups")
    "dock" -> t("Dock", "Dock")
    "drawer" -> t("App-Übersicht", "App drawer")
    "icons" -> t("Symbole", "Icons")
    "manyicons" -> t("Mehrere Apps ändern", "Change several apps")
    "folders" -> t("Ordner", "Folders")
    "gestures" -> t("Gesten", "Gestures")
    "badges" -> t("Benachrichtigungsmarken", "Notification dots")
    "look" -> t("Hell und dunkel", "Light and dark")
    "hidden" -> t("Ausgeblendete Apps", "Hidden apps")
    "access" -> t("Berechtigungen und Akku", "Permissions and battery")
    "backup" -> t("Sicherung", "Backup")
    "about" -> t("Über Gimbo Home", "About Gimbo Home")
    "licenses" -> t("Open-Source-Lizenzen", "Open-source licenses")
    else -> t("Einstellungen", "Settings")
}

@Composable
private fun Group(title: String? = null, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    if (title != null) Text(title.uppercase(), color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp))
    else Spacer(Modifier.height(10.dp))
    Column(Modifier.depthMark(title).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).border(1.dp, c.outlineVariant, RoundedCornerShape(24.dp))) { content() }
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
    // Eine Zeile als Schalter (Bildschirmleser: Name und an/aus zusammen); der Schalter selbst zeigt nur an
    Row(Modifier.fillMaxWidth().toggleable(value, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)
        .padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.onSurface, fontSize = 16.sp)
            if (sub != null) Text(sub, color = c.onSurfaceVariant, fontSize = 13.sp)
        }
        HomeSwitch(value)
    }
}

@Composable
internal fun Steps(title: String, value: Int, range: IntRange, step: Int = 1, format: (Int) -> String = { it.toString() }, pad: Dp = 18.dp, onChange: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    // Nach dem Loslassen neu: wurde der Wert begrenzt (z. B. Seiten mit Symbolen), springt der Regler auf den gültigen
    var reset by remember { mutableIntStateOf(0) }
    val st = remember(value, range, step, reset) {
        androidx.compose.material3.SliderState(value.toFloat(), (range.last - range.first) / step - 1, range.first.toFloat()..range.last.toFloat())
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 10.dp)) {
        TitleValue(Modifier.fillMaxWidth(), { Text(title, color = c.onSurface, fontSize = 16.sp) }) {
            Text(format(st.value.roundToInt()), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            st, { st.value = it },
            // Bildschirmleser: Name und angezeigter Wert statt Prozent des Bereichs
            modifier = Modifier.semantics { contentDescription = title; stateDescription = format((st.value / step).roundToInt() * step) },
            onValueChangeFinished = { onChange((st.value / step).roundToInt() * step); reset++ },
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
        )
    }
}

@Composable
private fun Choice(title: String, value: String, options: List<Pair<String, String>>, extra: (@Composable (close: () -> Unit) -> Unit)? = null, missing: String? = null, locked: Boolean = false, onChange: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    TitleValue(Modifier.fillMaxWidth().clickable { if (locked) lockedNotice(ctx) else open = true }.padding(horizontal = 18.dp, vertical = 14.dp), { Text(title, color = c.onSurface, fontSize = 16.sp) }) {
        Text(options.firstOrNull { it.first == value }?.second ?: missing ?: Actions.label(value), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if (open) GimboDialog(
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
        confirmButton = { DialogButton(t("Schließen", "Close"), onClick = { open = false }) },
        scroll = false,
    )
}

@Composable
private fun LockedNote() = Note(t("Das Layout ist gesperrt: Seiten, Raster und Dock bleiben, wie sie sind. Entsperren unter Raster und Namen › Verhalten.",
    "The layout is locked: pages, grid and dock stay as they are. Unlock it under Grid and labels › Behaviour."))

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
}

@Composable
private fun Main(go: (String) -> Unit, tick: Int, isHome: Boolean?) {
    val ctx = LocalContext.current
    val setHome = rememberSetHome()
    val s = Store.settings.value
    // Systemabfragen im Hintergrund; bis dahin kein Hinweis
    // Zuletzt gelesener Stand als Anfang: der Hinweis schiebt die Liste dann nicht nachträglich nach unten
    val home = androidx.compose.runtime.produceState(isHome ?: Seen.home ?: true, tick) {
        value = isHome ?: withContext(Dispatchers.IO) { Actions.isDefaultHome(ctx) }.also { Seen.home = it }
    }.value
    val update = Updater.ready
    if (!home) Box(Modifier.padding(top = 10.dp)) {
        Hint(Ic.Home, t("Gimbo Home ist noch nicht dein Startbildschirm", "Gimbo Home isn't your home screen yet"), t("Festlegen", "Set")) {
            setHome()
        }
    }
    if (update != null) Box(Modifier.padding(top = 10.dp)) {
        Hint(Ic.Download, t("Version ${update.version} ist da", "Version ${update.version} is available"), t("Ansehen", "View")) { go("about") }
    }
    // Was man auf dem Startbildschirm sieht, dann Finden, Aussehen und zuletzt Bedienung und Gerät
    Group(t("Startbildschirm", "Home screen")) {
        Nav(Ic.Home, title("home"), "${s.cols} × ${s.rows} · " + t("Symbole ${s.iconScale} %", "icons ${s.iconScale} %")) { go("home") }
        Nav(Ic.Pages, title("pages"), t("${maxOf(s.pages, Layout.pages(Store.items.value))} · ", "${maxOf(s.pages, Layout.pages(Store.items.value))} · ") + label(TRANSITION_NAMES, s.transition)) { go("pages") }
        Nav(Ic.Dock, title("dock"), if (s.dock) label(DOCK_NAMES, s.dockStyle) + " · " + t("${s.dockCapacity} Plätze", "${s.dockCapacity} slots") else t("Aus", "Off")) { go("dock") }
        Nav(Ic.Folder, title("folders"), label(FOLDER_NAMES, s.folderStyle) + " · " + label(FOLDER_OPEN_NAMES, s.folderOpen)) { go("folders") }
    }
    Group(t("Apps und Suche", "Apps and search")) {
        Nav(Ic.Apps, title("drawer"), label(DRAWER_NAMES, s.drawerStyle) + " · " + label(SORT_NAMES, s.drawerSort)) { go("drawer") }
        Nav(Ic.Search, title("search"), when (s.searchBar) { "off" -> t("Ohne Leiste", "No bar"); "top" -> t("Leiste oben", "Bar at the top"); "dock" -> t("Leiste über dem Dock", "Bar above the dock"); else -> t("Leiste unter dem Dock", "Bar below the dock") } +
            " · " + if (s.searchCalc) t("Rechner an", "calculator on") else t("Rechner aus", "calculator off")) { go("search") }
        val openHidden = rememberUnlock { go("hidden") }
        // Nur installierte zählen (ein deinstallierter Eintrag bleibt gemerkt, damit eine Neuinstallation ausgeblendet bleibt)
        val hiddenCount = remember(s.hidden, Apps.list.value) { Apps.list.value.count { it.key in s.hidden } }
        // Gesperrt keine Zahl: sie stiege mit jeder geschützten Neuinstallation
        Nav(Ic.Hide, title("hidden"), if (hiddenLocked()) t("Geschützt", "Protected") else t("$hiddenCount ausgeblendet", "$hiddenCount hidden")) { if (s.protectHidden) openHidden() else go("hidden") }
    }
    Group(t("Aussehen", "Appearance")) {
        Nav(Ic.Sun, title("look"), themeLabel(s.theme)) { go("look") }
        // Deinstalliertes oder von einem anderen Gerät mitgebrachtes Paket: es gelten die Original-Symbole
        val packGone = androidx.compose.runtime.produceState(false, s.iconPack, tick) {
            value = s.iconPack.isNotEmpty() && !IconStyle.builtIn(s.iconPack) && withContext(Dispatchers.IO) { runCatching { ctx.packageManager.getPackageInfo(s.iconPack, 0) }.isFailure }
        }.value
        Nav(Ic.Palette, title("icons"), if (packGone) t("Original (Paket fehlt)", "Original (pack missing)") else styleLabel(s.iconPack)) { go("icons") }
        Nav(Ic.Wallpaper, title("wallpaper"), if (s.dim > 0) t("Abgedunkelt ${s.dim} %", "Dimmed ${s.dim} %") else t("Bild, Abdunkeln, Verläufe", "Image, dim, shades")) { go("wallpaper") }
        Nav(Ic.Bell, title("badges"), badgeLabel(s.badges) + if (s.badges != "off") " · " + label(BADGE_COLOR_NAMES, s.badgeColor) else "") { go("badges") }
    }
    Group(t("Bedienung und System", "Controls and system")) {
        Nav(Ic.Gesture, title("gestures"), Actions.label(s.swipeUp) + " · " + Actions.label(s.doubleTap)) { go("gestures") }
        Nav(Ic.Shield, title("access")) { go("access") }
        Nav(Ic.History, title("backup"), if (s.autoBackup) t("Automatisch täglich", "Automatic, daily") else t("Nur von Hand", "Manual only")) { go("backup") }
        Nav(Ic.Info, title("about"), t("Standard-Launcher", "Default launcher") + " · Version ${BuildConfig.VERSION_NAME}") { go("about") }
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

private val LABEL_COLOR_NAMES get() = listOf("white" to t("Weiß", "White"), "dark" to t("Dunkel", "Dark"))
private val SEARCH_BAR_NAMES get() = listOf("off" to t("Aus", "Off"), "top" to t("Oben", "Top"), "dock" to t("Über dem Dock", "Above dock"), "bottom" to t("Unter dem Dock", "Below dock"))
private val INDICATOR_NAMES get() = listOf("dots" to t("Punkte", "Dots"), "line" to t("Strich", "Line"), "number" to t("Zahl", "Number"), "none" to t("Keine", "None"))
private val TRANSITION_NAMES get() = listOf("slide" to t("Schieben", "Slide"), "depth" to t("Tiefe", "Depth"), "zoom" to "Zoom", "cube" to t("Würfel", "Cube"),
    "fade" to t("Überblenden", "Fade"), "stack" to t("Stapel", "Stack"))
private val DOCK_NAMES get() = listOf("glass" to t("Glas", "Glass"), "solid" to t("Fläche", "Solid"), "float" to t("Schwebend", "Floating"),
    "bar" to t("Leiste", "Bar"), "line" to t("Linie", "Line"), "none" to t("Ohne", "None"))
private val DRAWER_NAMES get() = listOf("grid" to t("Raster", "Grid"), "list" to t("Liste", "List"), "pages" to t("Seiten", "Pages"))
private val DRAWER_BG_NAMES get() = listOf("theme" to t("Wie Design", "Theme"), "light" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"),
    "black" to t("Schwarz", "Black"), "glass" to t("Glas", "Glass"))
private val SPACING_NAMES get() = listOf("compact" to t("Eng", "Compact"), "normal" to t("Normal", "Normal"), "wide" to t("Weit", "Wide"))
private val SORT_NAMES get() = listOf("az" to "A–Z", "new" to t("Neueste zuerst", "Newest first"), "used" to t("Meistgenutzt", "Most used"), "custom" to t("Eigene Reihenfolge", "Own order"))
private val SEARCH_STYLE_NAMES get() = listOf("light" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"), "glass" to t("Glas", "Glass"), "outline" to t("Umriss", "Outline"),
    "accent" to t("Akzent", "Accent"), "black" to t("Schwarz", "Black"), "clear" to t("Ohne Fläche", "No background"))
private val DRAWER_SEARCH_NAMES get() = listOf("filled" to t("Gefüllt", "Filled"), "outline" to t("Umriss", "Outline"), "line" to t("Linie", "Line"),
    "accent" to t("Akzent", "Accent"), "clear" to t("Ohne Fläche", "No background"))
private val BAR_SHAPE_NAMES get() = listOf("round" to t("Rund", "Round"), "rounded" to t("Abgerundet", "Rounded"), "square" to t("Eckig", "Square"))
private val TOP_KIND_NAMES get() = listOf("recent" to t("Zuletzt benutzt", "Recently used"), "frequent" to t("Meistgenutzt", "Most used"))
private val TOP_STYLE_NAMES get() = listOf("plain" to t("Schlicht", "Plain"), "card" to t("Karte", "Card"))
private val TAB_STYLE_NAMES get() = listOf("chips" to t("Knöpfe", "Chips"), "text" to t("Text", "Text"))
private val DRAWER_SEARCH_POS_NAMES get() = TOP_BOTTOM_NAMES + ("off" to t("Aus (nur per Geste)", "Off (gesture only)"))
private val TOP_BOTTOM_NAMES get() = listOf("top" to t("Oben", "Top"), "bottom" to t("Unten", "Bottom"))
private val BADGE_COLOR_NAMES get() = listOf("app" to t("Farbe der App", "App colour"), "red" to t("Rot", "Red"), "orange" to "Orange",
    "yellow" to t("Gelb", "Yellow"), "green" to t("Grün", "Green"), "teal" to t("Petrol", "Teal"), "accent" to t("Gimbo-Blau", "Gimbo blue"),
    "blue" to t("Blau", "Blue"), "purple" to t("Lila", "Purple"), "pink" to "Pink", "white" to t("Weiß", "White"), "black" to t("Schwarz", "Black"))
private val BADGE_SHAPE_NAMES get() = listOf("circle" to t("Rund", "Round"), "rounded" to t("Eckig-rund", "Rounded square"), "square" to t("Eckig", "Square"))
private val BADGE_STYLE_NAMES get() = listOf("filled" to t("Voll", "Filled"), "soft" to t("Zart", "Soft"), "outline" to t("Umriss", "Outline"), "glow" to t("Leuchtend", "Glow"))
private val BADGE_EDGE_NAMES get() = listOf("inside" to t("Innen", "Inside"), "edge" to t("Auf dem Rand", "On the edge"), "outside" to t("Außen", "Outside"))
/** Auch im Bearbeiten-Dialog für ein einzelnes Symbol. */
internal fun shapeNames() = SHAPE_NAMES
private val SHAPE_NAMES get() = listOf("system" to t("Wie das System", "System"), "circle" to t("Kreis", "Circle"), "squircle" to "Squircle",
    "rounded" to t("Abgerundet", "Rounded"), "square" to t("Quadrat", "Square"), "teardrop" to t("Tropfen", "Teardrop"), "leaf" to t("Blatt", "Leaf"),
    "pebble" to t("Kiesel", "Pebble"), "hexagon" to t("Sechseck", "Hexagon"), "octagon" to t("Achteck", "Octagon"), "flower" to t("Blume", "Flower"))
private val SEARCH_DATE_NAMES get() = listOf("off" to t("Aus", "Off"), "start" to t("Links", "Left"), "end" to t("Rechts", "Right"))
private val SEARCH_TINT_NAMES get() = listOf("auto" to t("Passend zum Stil", "Match the style"), "white" to t("Weiß", "White"), "dark" to t("Dunkel", "Dark"), "accent" to t("Akzent", "Accent"))
private val FOLDER_POS_NAMES get() = listOf("center" to t("Mitte", "Centre"), "icon" to t("Beim Ordnersymbol", "Next to the folder"), "top" to t("Oben", "Top"),
    "bottom" to t("Unten am Raster", "Bottom of the grid"), "dock" to t("Knapp über dem Dock", "Just above the dock"), "screen" to t("Ganz unten", "Very bottom"),
    "custom" to t("Frei", "Custom"))
private val FOLDER_ALIGN_NAMES get() = listOf("center" to t("Mitte", "Centre"), "left" to t("Links", "Left"), "right" to t("Rechts", "Right"),
    "icon" to t("Beim Ordnersymbol", "Next to the folder"), "custom" to t("Frei", "Custom"))
private val FOLDER_FRAME_NAMES get() = listOf("plain" to t("Schlicht", "Plain"), "shadow" to t("Schatten", "Shadow"), "outline" to t("Rahmen", "Outline"), "accent" to t("Akzent-Rahmen", "Accent outline"))
private val FOLDER_CORNER_NAMES get() = listOf("large" to t("Stark gerundet", "Very round"), "medium" to t("Gerundet", "Round"), "small" to t("Leicht gerundet", "Slightly round"), "none" to t("Eckig", "Square"))
private val FOLDER_TITLE_NAMES get() = listOf("left" to t("Links", "Left"), "center" to t("Mittig", "Centred"), "large" to t("Groß", "Large"), "small" to t("Klein, Großbuchstaben", "Small caps"))
private val BADGE_POS_NAMES get() = listOf("topEnd" to t("Oben rechts", "Top right"), "topStart" to t("Oben links", "Top left"),
    "bottomEnd" to t("Unten rechts", "Bottom right"), "bottomStart" to t("Unten links", "Bottom left"))
/** Ob das Hintergrundbild hell ist, sagt Android erst ab 12: davor ist die Voreinstellung immer hell. */
private val BAR_ICON_NAMES get() = listOf("auto" to if (Build.VERSION.SDK_INT >= 31) t("Automatisch (nach Hintergrundbild)", "Automatic (by wallpaper)") else t("Standard (hell)", "Default (light)"), "light" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"))
private val FOLDER_NAMES get() = listOf("grid" to t("Raster 2 × 2", "Grid 2 × 2"), "grid9" to t("Raster 3 × 3", "Grid 3 × 3"), "stack" to t("Stapel", "Stack"),
    "fan" to t("Fächer", "Fan"), "big" to t("Groß und klein", "Big and small"), "pair" to t("Paar", "Pair"), "plain" to t("Ordnerzeichen", "Folder sign"))
private val FONT_NAMES get() = listOf("default" to t("Standard", "Default"), "light" to t("Leicht", "Light"), "condensed" to t("Schmal", "Condensed"),
    "serif" to t("Mit Serifen", "Serif"), "mono" to t("Schreibmaschine", "Monospace"), "casual" to t("Locker", "Casual"))
private val WEIGHT_NAMES get() = listOf("normal" to t("Normal", "Regular"), "medium" to t("Mittel", "Medium"), "bold" to t("Fett", "Bold"))
private val FOLDER_SHAPE_NAMES get() = listOf("icon" to t("Wie die Symbole", "Like the icons"), "circle" to t("Kreis", "Circle"), "squircle" to "Squircle",
    "rounded" to t("Abgerundet", "Rounded"), "square" to t("Quadrat", "Square"), "teardrop" to t("Tropfen", "Teardrop"), "leaf" to t("Blatt", "Leaf"),
    "pebble" to t("Kiesel", "Pebble"), "hexagon" to t("Sechseck", "Hexagon"), "octagon" to t("Achteck", "Octagon"), "flower" to t("Blume", "Flower"))
private val FOLDER_BG_NAMES get() = listOf("glass" to t("Glas", "Glass"), "light" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"), "black" to t("Schwarz", "Black"),
    "accent" to t("Akzentfarbe", "Accent colour"), "none" to t("Ohne", "None"))
private val FOLDER_OPEN_NAMES get() = listOf("popup" to t("Fenster", "Window"), "sheet" to t("Von unten", "From below"), "full" to t("Ganzer Bildschirm", "Full screen"))
private val FOLDER_PANEL_NAMES get() = listOf("theme" to t("Wie das Design", "Like the theme"), "light" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"), "glass" to t("Glas", "Glass"),
    "black" to t("Schwarz", "Black"), "accent" to t("Akzent", "Accent"))

private fun label(list: List<Pair<String, String>>, v: String) = list.firstOrNull { it.first == v }?.second ?: v

/** Wischen blättert durch, Antippen übernimmt sofort. */
@Composable
private fun StylePicker(options: List<Pair<String, String>>, value: String, preview: @Composable (String) -> Unit, onChange: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (options.indexOfFirst { it.first == value } - 1).coerceAtLeast(0))
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
        items(options.size) { i ->
            val (k, name) = options[i]
            val on = k == value
            Column(
                // Mit großer Schrift breiter, sonst zerfielen die Namen in Silben
                Modifier.padding(horizontal = 4.dp).width(112.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.6f)).clip(RoundedCornerShape(18.dp))
                    .border(if (on) 2.dp else 1.dp, if (on) c.primary else c.outlineVariant, RoundedCornerShape(18.dp))
                    // TalkBack sagt den gewählten Stil an
                    .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { onChange(k) }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(12.dp))) { preview(k) }
                Text(name, color = if (on) c.primary else c.onSurface, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Kleiner Beispiel-Hintergrund für die Vorschauen. */
private val Wall = Brush.verticalGradient(listOf(Color(0xFF2A2F6B), Color(0xFF3B4F9A), Color(0xFF2E7C9C)))

@Composable
private fun Dots(n: Int, color: Color, size: Dp = 9.dp) {
    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
        repeat(n) { Box(Modifier.size(size).clip(CircleShape).background(color)) }
    }
}

@Composable
private fun DockPreview(style: String) {
    Box(Modifier.fillMaxSize().background(Wall)) {
        val shape = RoundedCornerShape(if (style == "bar") 0.dp else 12.dp)
        val m = when (style) {
            "bar" -> Modifier.fillMaxWidth()
            "float" -> Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            else -> Modifier.fillMaxWidth().padding(4.dp)
        }
        val look = when (style) {
            "glass" -> Modifier.clip(shape).background(Color.White.copy(alpha = 0.18f))
            "solid" -> Modifier.clip(shape).background(Color(0xFF151B30).copy(alpha = 0.85f))
            "float" -> Modifier.shadow(6.dp, shape).clip(shape).background(Color.White.copy(alpha = 0.9f))
            "bar" -> Modifier.background(Color.Black.copy(alpha = 0.35f))
            "line" -> Modifier.drawBehind { drawLine(Color.White.copy(alpha = 0.6f), Offset(8f, 0f), Offset(size.width - 8f, 0f), 2f) }
            else -> Modifier
        }
        Box(Modifier.align(Alignment.BottomCenter).then(m).height(26.dp).then(look), contentAlignment = Alignment.Center) {
            Dots(4, if (style == "float") Color(0xFF4A68C9) else Color.White.copy(alpha = 0.9f))
        }
    }
}

@Composable
private fun SearchPreview(look: SearchLook) {
    Box(Modifier.fillMaxSize().background(Wall).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        SearchBarFace(look.copy(buttons = look.buttons.take(2)), Modifier, height = 30.dp, fit = false)
    }
}

/** Knöpfe rechts in einer Suchleiste: Antippen ändert die Aktion, Pfeile ändern die Reihenfolge, das Zeichen ist wählbar. */
@Composable
private fun SearchButtons(value: List<String>, extra: List<String> = emptyList(), onChange: (List<String>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val s = Store.settings.value
    var edit by remember { mutableStateOf<Int?>(null) }
    var glyph by remember { mutableStateOf<String?>(null) }
    val slots = if (value.size < Settings.MAX_BUTTONS) value + Action.NONE else value
    slots.forEachIndexed { i, b ->
        val add = b == Action.NONE
        Row(Modifier.fillMaxWidth().clickable { edit = i }.padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (add) Icon(Ic.Plus, null, tint = Accent, modifier = Modifier.size(22.dp)) else SearchButtonFace(b, s.buttonIcons, Accent, 20.dp, label = null)
            }
            Column(Modifier.weight(1f).padding(start = 16.dp, top = 6.dp, bottom = 6.dp)) {
                Text(if (add) t("Knopf hinzufügen", "Add button") else Actions.label(b), color = c.onSurface, fontSize = 16.sp)
                Text(if (add) t("Kalender, App-Store, Kamera, eine App …", "Calendar, app store, camera, an app …") else t("Knopf ${i + 1}", "Button ${i + 1}"),
                    color = c.onSurfaceVariant, fontSize = 13.sp)
            }
            if (!add) {
                IconButton({ glyph = b }) { Icon(Ic.Palette, t("Zeichen wählen", "Choose symbol"), tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                IconButton({ onChange(value.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) {
                    Icon(Ic.Chevron, t("Weiter nach vorn", "Move forward"), tint = if (i > 0) c.onSurfaceVariant else c.outlineVariant, modifier = Modifier.size(20.dp).rotate(-90f))
                }
                IconButton({ onChange(value.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < value.size - 1) {
                    Icon(Ic.Chevron, t("Weiter nach hinten", "Move back"), tint = if (i < value.size - 1) c.onSurfaceVariant else c.outlineVariant, modifier = Modifier.size(20.dp).rotate(90f))
                }
            }
        }
    }
    edit?.let { i ->
        ActionPicker(withApps = true, none = if (i < value.size) t("Kein Knopf", "No button") else null, extra = extra.filter { it !in value }, onDismiss = { edit = null }) { a ->
            edit = null
            val list = value.toMutableList()
            when {
                a == Action.NONE -> if (i < list.size) list.removeAt(i)
                i < list.size -> list[i] = a
                else -> list += a
            }
            onChange(list.distinct().take(Settings.MAX_BUTTONS))
            // Zeichen entfernter Knöpfe gleich vergessen (wie beim Speichern): sonst käme es beim Wiederhinzufügen nur bis zum Neustart zurück
            set { st -> st.copy(buttonIcons = st.buttonIcons.filterKeys { it in st.searchButtons || it in st.drawerSearchButtons }) }
        }
    }
    glyph?.let { b ->
        ButtonGlyphPicker(s.buttonIcons[b], onDismiss = { glyph = null }) { name ->
            glyph = null
            set { st -> st.copy(buttonIcons = if (name == null) st.buttonIcons - b else st.buttonIcons + (b to name)) }
        }
    }
}

@Composable
private fun DrawerSearchPreview(style: String, shape: String, bg: String) {
    val dark = when (bg) { "light" -> false; "theme" -> isDark(); else -> true }
    val back = if (dark) Color(0xFF0B1022) else Color(0xFFF4F7FD)
    val line = if (dark) Color.White.copy(alpha = 0.22f) else Color(0xFF4A68C9).copy(alpha = 0.25f)
    val sh = barShape(shape)
    Box(Modifier.fillMaxSize().background(back).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        val m = Modifier.fillMaxWidth().height(28.dp)
        Box(when (style) {
            "outline" -> m.clip(sh).border(1.dp, line, sh)
            "line" -> m.drawBehind { drawLine(line, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx()) }
            "accent" -> m.clip(sh).background(Accent.copy(alpha = 0.92f))
            "clear" -> m
            else -> m.clip(sh).background(line.copy(alpha = 0.35f))
        }, contentAlignment = Alignment.CenterStart) {
            val ink = when { style == "accent" -> Color.White; dark -> Color.White.copy(alpha = 0.7f); else -> Color(0xFF5A6378) }
            Icon(Ic.Search, null, tint = ink, modifier = Modifier.padding(start = 8.dp).size(14.dp))
        }
    }
}

@Composable
private fun DrawerPreview(style: String, bg: String) {
    val dark = when (bg) { "light" -> false; "theme" -> isDark(); else -> true }
    val back = when (bg) {
        "light" -> Color(0xFFF4F7FD)
        "black" -> Color.Black
        "glass" -> Color(0xFF0B1022).copy(alpha = 0.55f)
        "dark" -> Color(0xFF0B1022)
        else -> if (dark) Color(0xFF0B1022) else Color(0xFFF4F7FD)
    }
    val fg = if (dark) Color.White.copy(alpha = 0.85f) else Color(0xFF4A68C9)
    Box(Modifier.fillMaxSize().background(Wall)) {
        Column(Modifier.fillMaxSize().background(back).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(fg.copy(alpha = 0.25f)))
            if (style == "list") repeat(4) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(fg))
                    Box(Modifier.padding(start = 6.dp).height(4.dp).fillMaxWidth(0.7f).clip(RoundedCornerShape(2.dp)).background(fg.copy(alpha = 0.5f)))
                }
            } else {
                repeat(if (style == "pages") 3 else 4) { Dots(4, fg) }
                if (style == "pages") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    repeat(3) { i -> Box(Modifier.padding(horizontal = 2.dp).size(4.dp).clip(CircleShape).background(fg.copy(alpha = if (i == 0) 1f else 0.4f))) }
                }
            }
        }
    }
}

@Composable
private fun TransitionPreview(k: String) {
    Box(Modifier.fillMaxSize().background(Wall), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 34.dp, height = 54.dp).graphicsLayer {
                when (k) {
                    "depth" -> { scaleX = 0.8f; scaleY = 0.8f; alpha = 0.5f }
                    "zoom" -> { scaleX = 0.85f; scaleY = 0.85f }
                    "cube" -> { rotationY = 35f; cameraDistance = 8f * density }
                    "fade" -> alpha = 0.35f
                    "stack" -> { scaleX = 0.9f; scaleY = 0.9f; alpha = 0.7f }
                }
            }.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.85f)))
            Box(Modifier.size(width = 34.dp, height = 54.dp).graphicsLayer { if (k == "cube") { rotationY = -35f; cameraDistance = 8f * density } }
                .clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.55f)))
        }
    }
}

@Composable
private fun IndicatorPreview(k: String) {
    Box(Modifier.fillMaxSize().background(Wall), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.padding(bottom = 14.dp)) {
            when (k) {
                "dots" -> Row { repeat(3) { i -> Box(Modifier.padding(2.dp).size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == 0) 1f else 0.45f))) } }
                "line" -> Box(Modifier.size(width = 54.dp, height = 3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.size(width = 18.dp, height = 3.dp).background(Color.White))
                }
                "number" -> Text("1 / 3", color = Color.White, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HomePage() {
    val s = Store.settings.value
    val ctx = LocalContext.current
    Group(t("Raster", "Grid")) {
        Steps(t("Spalten", "Columns"), s.cols, 3..8) { v -> setLayout(ctx) { it.copy(cols = v) } }
        Steps(t("Reihen", "Rows"), s.rows, 3..10) { v -> setLayout(ctx) { it.copy(rows = v) } }
        Toggle(t("Feines Raster", "Fine grid"), t("Symbole und Widgets auch um halbe Zellen versetzen", "Place icons and widgets in half-cell steps too"), s.subgrid) { v ->
            setLayout(ctx) { it.copy(subgrid = v) }
        }
        Steps(t("Rand links und rechts", "Side margin"), s.marginX, 0..48, 4, { "$it dp" }) { v -> set { it.copy(marginX = v) } }
        Steps(t("Rand oben und unten", "Top and bottom margin"), s.marginY, 0..64, 4, { "$it dp" }) { v -> set { it.copy(marginY = v) } }
        if (s.lockLayout) LockedNote() else Note(t("Was nicht mehr passt, rückt an den nächsten freien Platz.", "Whatever no longer fits moves to the next free spot."))
    }
    Group(t("Widgets", "Widgets")) {
        Steps(t("Rand um Widgets", "Widget margin"), s.widgetPad, 0..32, 2, { "$it dp" }) { v -> set { it.copy(widgetPad = v) } }
        Toggle(t("Größe frei ändern", "Free resizing"), t("Auch kleiner, größer oder in Richtungen, die das Widget nicht vorsieht", "Also smaller, larger or in directions the widget does not intend"), s.widgetFree) { v -> set { it.copy(widgetFree = v) } }
        Choice(t("Stapel weiterschalten", "Advance stacks"), s.stackAuto.toString(), listOf(
            "0" to t("Nur per Tipp", "Only by tapping"), "5" to t("Alle 5 Sekunden", "Every 5 seconds"),
            "10" to t("Alle 10 Sekunden", "Every 10 seconds"), "30" to t("Alle 30 Sekunden", "Every 30 seconds"),
        )) { v -> set { it.copy(stackAuto = v.toInt()) } }
        Note(t("Lange drücken auf ein Widget: Größe ändern, eigener Rand, Widget einstellen, Entfernen.",
            "Long press a widget: resize, own margin, widget settings, remove."))
    }
    Group(t("Symbole und Namen", "Icons and labels")) {
        Steps(t("Symbolgröße", "Icon size"), s.iconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(iconScale = v) } }
        Toggle(t("Namen anzeigen", "Show labels"), value = s.labels) { v -> set { it.copy(labels = v) } }
        // Gilt auch für die Namen im Dock: dort einstellbar bleiben, wenn nur sie an sind
        // Schriftart und -stärke gelten auch für App-Übersicht und Ordner: immer einstellbar
        Choice(t("Schriftart", "Font"), s.labelFont, FONT_NAMES) { v -> set { it.copy(labelFont = v) } }
        Choice(t("Schriftstärke", "Font weight"), s.labelWeight, WEIGHT_NAMES) { v -> set { it.copy(labelWeight = v) } }
        // Auch für die Seitenzahl („1 / 3“): sie nutzt Farbe, Größe und Schatten der Namen
        if (s.labels || (s.dock && s.dockLabels) || s.indicator == "number") {
            Choice(t("Schriftfarbe", "Label colour"), s.labelColor, LABEL_COLOR_NAMES) { v -> set { it.copy(labelColor = v) } }
            Steps(t("Schriftgröße", "Label size"), s.labelSize, 80..130, 5, { "$it %" }) { v -> set { it.copy(labelSize = v) } }
            Toggle(t("Schatten hinter Namen", "Label shadow"), value = s.labelShadow) { v -> set { it.copy(labelShadow = v) } }
        }
    }
    Group(t("Verhalten", "Behaviour")) {
        Toggle(t("Neue Apps hinzufügen", "Add new apps"), t("Frisch installierte Apps auf den Startbildschirm legen", "Put newly installed apps on the home screen"), s.autoAdd) { v -> set { it.copy(autoAdd = v) } }
        Toggle(t("Layout sperren", "Lock layout"), t("Langes Drücken zeigt nur App-Info, Kürzel und Deinstallieren; Seiten, Raster und Dock bleiben, wie sie sind", "Long press only offers app info, shortcuts and uninstall; pages, grid and dock stay as they are"), s.lockLayout) { v -> set { it.copy(lockLayout = v) } }
        Toggle(t("Statusleiste anzeigen", "Show status bar"), value = s.statusBar) { v -> set { it.copy(statusBar = v) } }
        Toggle(t("Querformat erlauben", "Allow landscape"), t("Auf Tablets immer an", "Always on for tablets"), s.rotate) { v -> set { it.copy(rotate = v) } }
        Toggle(t("Apps aus dem Symbol öffnen", "Open apps from their icon"), t("Die App wächst aus dem angetippten Symbol", "The app grows out of the tapped icon"), s.launchAnim) { v -> set { it.copy(launchAnim = v) } }
    }
    Note(t("Jedes Symbol lässt sich per langem Druck › Bearbeiten umbenennen und mit eigenem Bild oder einem Symbol aus einem Icon-Paket versehen.",
        "Long press any icon › Edit to rename it or give it your own image or an icon from an icon pack."))
}

@Composable
private fun PagesPage() {
    val s = Store.settings.value
    val ctx = LocalContext.current
    val used = Layout.pages(Store.items.value)
    val pages = maxOf(s.pages, used)
    Group(t("Startbildschirme", "Home screens")) {
        // Ohne „Leere Seiten behalten“ verschwänden neue leere Seiten gleich wieder
        if (s.keepEmptyPages) Steps(t("Anzahl", "Count"), pages, 1..Settings.MAX_PAGES) { v ->
            // Weniger Seiten nur, solange die wegfallenden leer sind
            val n = maxOf(v, Layout.pages(Store.items.value)).coerceAtMost(Settings.MAX_PAGES)
            setLayout(ctx) { it.copy(pages = n, homePage = it.homePage.coerceAtMost(n - 1)) }
        }
        Choice(t("Startseite", "Default page"), s.homePage.coerceIn(0, pages - 1).toString(), (0 until pages.coerceAtMost(Settings.MAX_PAGES)).map { it.toString() to t("Seite ${it + 1}", "Page ${it + 1}") }, locked = s.lockLayout) { v ->
            setLayout(ctx) { it.copy(homePage = v.toInt()) }
        }
        Toggle(t("Leere Seiten behalten", "Keep empty pages"), t("Sonst verschwindet eine Seite, sobald sie leer ist", "Otherwise a page disappears once it's empty"), s.keepEmptyPages) { v ->
            // Ausgeschaltet: vorhandene leere Seiten gleich entfernen (auch wenn der Startbildschirm gerade nicht läuft)
            if (setLayout(ctx) { it.copy(keepEmptyPages = v) } && !v) Store.edit { tidyPages(it, all = true) }
        }
        Toggle(t("Endlos blättern", "Endless scrolling"), t("Nach der letzten Seite kommt wieder die erste", "After the last page comes the first again"), s.loopPages) { v -> set { it.copy(loopPages = v) } }
    }
    if (s.lockLayout) LockedNote() else Note(t("Seiten verschieben, entfernen oder neu anlegen: auf dem Startbildschirm zusammenziehen (Seitenübersicht) oder lange auf eine freie Stelle drücken › Seiten.",
        "Move, remove or add pages: pinch on the home screen (page overview) or long press an empty spot › Pages."))
    Group(t("Übergang beim Blättern", "Page transition")) {
        StylePicker(TRANSITION_NAMES, s.transition, { k -> TransitionPreview(k) }) { v -> set { it.copy(transition = v) } }
    }
    Group(t("Seitenanzeige", "Page indicator")) {
        StylePicker(INDICATOR_NAMES, s.indicator, { k -> IndicatorPreview(k) }) { v -> set { it.copy(indicator = v) } }
    }
}

@Composable
private fun DockPage() {
    val s = Store.settings.value
    val ctx = LocalContext.current
    Group {
        Toggle(t("Dock anzeigen", "Show dock"), value = s.dock) { v -> setLayout(ctx) { it.copy(dock = v) } }
    }
    if (s.dock) {
        Group(t("Design", "Design")) {
            StylePicker(DOCK_NAMES, s.dockStyle, { k -> DockPreview(k) }) { v -> set { it.copy(dockStyle = v) } }
            if (s.dockStyle != "none" && s.dockStyle != "line") Steps(t("Deckkraft", "Opacity"), s.dockAlpha, 0..100, 5, { "$it %" }) { v -> set { it.copy(dockAlpha = v) } }
        }
        Group(t("Aufbau", "Layout")) {
            Steps(t("Plätze je Reihe", "Slots per row"), s.dockSlots, 3..7) { v -> setLayout(ctx) { it.copy(dockSlots = v) } }
            Steps(t("Reihen", "Rows"), s.dockRows, 1..3) { v -> setLayout(ctx) { it.copy(dockRows = v) } }
            Steps(t("Seiten", "Pages"), s.dockPages, 1..3) { v -> setLayout(ctx) { it.copy(dockPages = v) } }
            Steps(t("Symbolgröße", "Icon size"), s.dockIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(dockIconScale = v) } }
            Toggle(t("Namen anzeigen", "Show labels"), value = s.dockLabels) { v -> set { it.copy(dockLabels = v) } }
        }
    }
    if (s.lockLayout) LockedNote() else Note(t("Ordner und Aktionen (z. B. App-Übersicht) lassen sich auch ins Dock legen. Ohne Dock sind seine Einträge ausgeblendet und kommen beim Einschalten zurück.",
        "Folders and actions (e.g. app drawer) can go into the dock too. Without a dock its entries are hidden and come back when you turn it on."))
}

@Composable
private fun DrawerPage(go: (String) -> Unit) {
    val s = Store.settings.value
    Group(t("Design", "Design")) {
        StylePicker(DRAWER_NAMES, s.drawerStyle, { k -> DrawerPreview(k, s.drawerBg) }) { v -> set { it.copy(drawerStyle = v) } }
    }
    Group(t("Hintergrund", "Background")) {
        StylePicker(DRAWER_BG_NAMES, s.drawerBg, { k -> DrawerPreview(s.drawerStyle, k) }) { v -> set { it.copy(drawerBg = v) } }
        Steps(t("Deckkraft", "Opacity"), s.drawerAlpha, 0..100, 5, { "$it %" }) { v -> set { it.copy(drawerAlpha = v) } }
        if (Build.VERSION.SDK_INT >= 31) Toggle(t("Unschärfe dahinter", "Blur behind"), t("Verwischt das Hintergrundbild, wenn das Gerät es anbietet", "Blurs the wallpaper where the device supports it"), s.drawerBlur) { v -> set { it.copy(drawerBlur = v) } }
    }
    Group(t("Aufbau", "Layout")) {
        if (s.drawerStyle != "list") Steps(t("Spalten", "Columns"), s.drawerCols, 3..7) { v -> set { it.copy(drawerCols = v) } }
        Steps(t("Symbolgröße", "Icon size"), s.drawerIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(drawerIconScale = v) } }
        Choice(t("Abstand", "Spacing"), s.drawerSpacing, SPACING_NAMES) { v -> set { it.copy(drawerSpacing = v) } }
        if (s.drawerStyle != "list") Toggle(t("Namen anzeigen", "Show labels"), value = s.drawerLabels) { v -> set { it.copy(drawerLabels = v) } }
    }
    Group(t("Ordnung", "Order")) {
        Choice(t("Sortieren", "Sort"), s.drawerSort, SORT_NAMES) { v -> set { it.copy(drawerSort = v) } }
        val ctx = LocalContext.current
        Nav(Ic.Tune, t("Reihenfolge ändern", "Change order"), t("Apps per Ziehen anordnen, auch über App lange drücken", "Arrange apps by dragging, also via long-pressing an app")) {
            if (s.lockLayout) lockedNotice(ctx)
            else ctx.startActivity(Intent(ctx, HomeActivity::class.java).putExtra(EXTRA_DRAWER_ORDER, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (s.drawerSort == "custom") {
            Toggle(t("Neue Apps oben", "New apps on top"), t("Sonst kommen sie ans Ende", "Otherwise they go to the end"), s.drawerNewTop) { v -> set { it.copy(drawerNewTop = v) } }
            var asking by remember { mutableStateOf(false) }
            Nav(Ic.Refresh, t("Auf A–Z zurücksetzen", "Reset to A–Z")) { asking = true }
            if (asking) ResetDialog(t("Auf A–Z zurücksetzen?", "Reset to A–Z?"),
                t("Deine eigene Reihenfolge geht dabei verloren.", "Your own order will be lost."), { asking = false }) {
                set { it.copy(drawerSort = "az", drawerOrder = emptyList()) }
            }
        }
        if (s.drawerSort == "az" && s.drawerStyle != "pages") Toggle(t("Buchstabenleiste", "Letter index"), value = s.drawerLetters) { v -> set { it.copy(drawerLetters = v) } }
        // Im Stil „Seiten“ gibt es den oberen Bereich nicht
        // Überschriften gibt es nur mit „Apps oben“ (und nicht im Stil Seiten)
        if (s.drawerStyle != "pages" && s.drawerRecent) Toggle(t("Überschriften", "Section titles"), t("„Zuletzt benutzt“ und „Alle Apps“ über den Bereichen", "“Recently used” and “All apps” above the sections"), s.drawerHeaders) { v -> set { it.copy(drawerHeaders = v) } }
    }
    Group(t("Apps oben", "Apps on top")) {
        Toggle(t("Anzeigen", "Show"), t("Deine wichtigsten Apps über der Liste", "Your key apps above the list"), s.drawerRecent) { v -> set { it.copy(drawerRecent = v) } }
        if (s.drawerRecent) {
            Choice(t("Inhalt", "Content"), s.drawerTopKind, TOP_KIND_NAMES) { v -> set { it.copy(drawerTopKind = v) } }
            Steps(t("Reihen", "Rows"), s.drawerTopRows, 1..3) { v -> set { it.copy(drawerTopRows = v) } }
            Choice(t("Aussehen", "Look"), s.drawerTopStyle, TOP_STYLE_NAMES) { v -> set { it.copy(drawerTopStyle = v) } }
        }
        if (s.drawerStyle == "pages") Note(t("In der Darstellung „Seiten“ erscheint dieser Bereich nicht.", "This section doesn’t show in the “Pages” layout."))
    }
    Group(t("Gruppen und Ordner", "Groups and folders")) {
        val groups = shownGroups(s)
        Nav(Ic.Folder, title("groups"), if (groups.isEmpty()) t("Keine", "None") else groups.joinToString(" · ") { it.first }) { go("groups") }
        Choice(t("Gruppen zeigen als", "Show groups as"), s.drawerGroups, listOf("tabs" to t("Tabs oben", "Tabs at the top"), "folders" to t("Ordner", "Folders"))) { v ->
            set { it.copy(drawerGroups = v) }
        }
        val work = remember(Apps.list.value) { Apps.list.value.any { it.user != Apps.myUser } }
        // Tabs gibt es nur mit Gruppen (eigene oder automatische) oder Arbeitsprofil
        val anyGroups = s.groups.isNotEmpty() || s.drawerAutoGroups
        if ((s.drawerGroups == "tabs" || s.drawerStyle == "pages") && anyGroups || work) Choice(t("Aussehen der Tabs", "Tab look"), s.drawerTabs, TAB_STYLE_NAMES) { v -> set { it.copy(drawerTabs = v) } }
        if (s.drawerGroups == "folders") {
            if (s.drawerStyle != "pages") Toggle(t("Apps nur im Ordner", "Apps only in the folder"), t("Sonst stehen sie zusätzlich in der Liste", "Otherwise they also stay in the list"), s.drawerGroupHide) { v ->
                set { it.copy(drawerGroupHide = v) }
            }
            if (s.drawerStyle == "pages") Note(t("In der Darstellung „Seiten“ erscheinen Gruppen als Tabs.", "In the “Pages” layout, groups show as tabs."))
        }
    }
    Group(t("Neue Apps und Kategorien", "New apps and categories")) {
        // Der Punkt steht vor dem Namen: ohne Namen gäbe es nichts zu sehen
        if (s.drawerStyle == "list" || s.drawerLabels) Toggle(t("Neue Apps kennzeichnen", "Mark new apps"), if (s.drawerStyle == "list") t("„Neu“ hinter dem Namen, bis du sie über Gimbo Home öffnest (höchstens 3 Tage)", "“New” after the name until you open it from Gimbo Home (3 days at most)")
            else t("Ein Punkt vor dem Namen, bis du sie über Gimbo Home öffnest (höchstens 3 Tage)", "A dot before the name until you open it from Gimbo Home (3 days at most)"), s.drawerNew) { v -> set { it.copy(drawerNew = v) } }
        Toggle(t("Automatische Gruppen", "Automatic groups"), t("Spiele, Fotos, Musik … nach der Angabe der App selbst", "Games, photos, music … as the app itself declares"), s.drawerAutoGroups) { v -> set { it.copy(drawerAutoGroups = v) } }
    }
    Note(t("„Zuletzt benutzt“ und „Meistgenutzt“ zählen nur Starts über Gimbo Home und bleiben auf diesem Gerät.",
        "“Recently used” and “Most used” only count launches from Gimbo Home and stay on this device."))
}

/** Alles zum Suchen: Leiste auf dem Startbildschirm, Suchfeld der App-Übersicht und was beide finden. */
@Composable
private fun SearchPage(tick: Int) {
    val s = Store.settings.value
    val ctx = LocalContext.current
    Group(t("Suchleiste", "Search bar")) {
        Choice(t("Position", "Position"), s.searchBar, SEARCH_BAR_NAMES) { v -> set { it.copy(searchBar = v) } }
        if (s.searchBar != "off") Steps(t("Breite", "Width"), s.searchWidth, 50..100, 5, { "$it %" }) { v -> set { it.copy(searchWidth = v) } }
        Nav(Ic.Plus, t("Frei auf den Startbildschirm legen", "Place freely on the home screen"),
            t("Wie ein Widget: verschieben, Breite ändern, auf mehreren Seiten", "Like a widget: move, resize, on several pages")) {
            val pg = addSearchBar(s.homePage.coerceIn(0, maxOf(s.pages, Layout.pages(Store.items.value)) - 1))
            // Ohne Platz sagt es addSearchBar selbst
            if (pg != null || s.lockLayout) Apps.toast(ctx, if (pg == null) t("Das Layout ist gesperrt", "The layout is locked") else t("Suchleiste liegt auf Seite ${pg + 1}", "Search bar added to page ${pg + 1}"))
        }
        val placed = Store.items.value.any { it.isSearchBar }
        if (s.searchBar != "off" || placed) {
            StylePicker(SEARCH_STYLE_NAMES, s.searchStyle, { k -> SearchPreview(SearchLook.of(s).copy(style = k)) }) { v -> set { it.copy(searchStyle = v) } }
            Choice(t("Form", "Shape"), s.searchShape, BAR_SHAPE_NAMES) { v -> set { it.copy(searchShape = v) } }
            // Umriss und Ohne Fläche haben keine Fläche, deren Deckkraft der Regler ändern könnte
            if (s.searchStyle != "outline" && s.searchStyle != "clear") Steps(t("Deckkraft", "Opacity"), s.searchAlpha, 0..100, 5, { "$it %" }) { v -> set { it.copy(searchAlpha = v) } }
            Steps(t("Höhe", "Height"), s.searchHeight, 36..64, 4, { "$it dp" }) { v -> set { it.copy(searchHeight = v) } }
            Choice(t("Schriftfarbe", "Text colour"), s.searchTint, SEARCH_TINT_NAMES) { v -> set { it.copy(searchTint = v) } }
            Choice(t("Datum", "Date"), s.searchDate, SEARCH_DATE_NAMES) { v -> set { it.copy(searchDate = v) } }
            Toggle(t("Text „Suchen“", "“Search” text"), value = s.searchHint) { v -> set { it.copy(searchHint = v) } }
            Toggle(t("Lupe", "Magnifier"), value = s.searchIcon) { v -> set { it.copy(searchIcon = v) } }
            SearchButtons(s.searchButtons, extra = listOf(Action.FILTER)) { v -> set { it.copy(searchButtons = v) } }
        }
    }
    Group(t("Suchfeld der App-Übersicht", "Search field of the app drawer")) {
        Choice(t("Position", "Position"), s.drawerSearch, DRAWER_SEARCH_POS_NAMES) { v -> set { it.copy(drawerSearch = v) } }
        StylePicker(DRAWER_SEARCH_NAMES, s.drawerSearchStyle, { k -> DrawerSearchPreview(k, s.drawerSearchShape, s.drawerBg) }) { v -> set { it.copy(drawerSearchStyle = v) } }
        if (s.drawerSearchStyle != "line" && s.drawerSearchStyle != "clear") Choice(t("Form", "Shape"), s.drawerSearchShape, BAR_SHAPE_NAMES) { v -> set { it.copy(drawerSearchShape = v) } }
        if (s.drawerSearchStyle != "clear") Steps(t("Deckkraft", "Opacity"), s.drawerSearchAlpha, 0..100, 5, { "$it %" }) { v -> set { it.copy(drawerSearchAlpha = v) } }
        Steps(t("Höhe", "Height"), s.drawerSearchHeight, 36..64, 4, { "$it dp" }) { v -> set { it.copy(drawerSearchHeight = v) } }
        Choice(t("Schriftfarbe", "Text colour"), s.drawerSearchTint, SEARCH_TINT_NAMES) { v -> set { it.copy(drawerSearchTint = v) } }
        Toggle(t("Text „Apps suchen“", "“Search apps” text"), value = s.drawerSearchHint) { v -> set { it.copy(drawerSearchHint = v) } }
        Toggle(t("Lupe", "Magnifier"), value = s.drawerSearchIcon) { v -> set { it.copy(drawerSearchIcon = v) } }
        SearchButtons(s.drawerSearchButtons, extra = listOf(Action.FILTER)) { v -> set { it.copy(drawerSearchButtons = v) } }
        Toggle(t("Tastatur sofort öffnen", "Open keyboard right away"), value = s.drawerKeyboard) { v -> set { it.copy(drawerKeyboard = v) } }
    }
    // Gilt auch für die Suchleiste des Startbildschirms: sie öffnet dieselbe Suche
    Group(t("Was die Suche findet", "What search finds")) {
        Toggle(t("Ausgeblendete Apps", "Hidden apps"),
            if (s.protectHidden) t("Aus, solange die Liste geschützt ist", "Off while the list is protected") else t("Nur in der Suche, nicht in der Liste", "Only in search, not in the list"),
            s.searchHidden && !s.protectHidden) { v -> if (!s.protectHidden) set { it.copy(searchHidden = v) } }
        Toggle(t("App-Verknüpfungen", "App shortcuts"), t("Etwa „Neuer privater Tab“ oder angeheftete Webseiten", "E.g. “New private tab” or pinned web pages"), s.searchShortcuts) { v -> set { it.copy(searchShortcuts = v) } }
        Toggle(t("Ordner", "Folders"), t("Ordner des Startbildschirms nach Namen", "Home screen folders by name"), s.searchFolders) { v -> set { it.copy(searchFolders = v) } }
        // Zweimal abgelehnt: Android fragt nicht mehr und antwortet sofort; dann die App-Info, wo es sich erlauben lässt
        val asked = remember { longArrayOf(0L) }
        fun denied(msg: String) {
            if (System.currentTimeMillis() - asked[0] < 700) Actions.open(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri()))
            Apps.toast(ctx, msg)
        }
        val contacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) set { it.copy(searchContacts = true) }
            else denied(t("Zugriff auf Kontakte unter App-Info › Berechtigungen erlauben", "Allow contacts under App info › Permissions"))
        }
        // Systemabfragen im Hintergrund; bis zur Antwort kein „Zugriff fehlt“
        val contactsOk = androidx.compose.runtime.produceState(true, tick) { value = withContext(Dispatchers.IO) { ContactSearch.allowed(ctx) } }.value
        Toggle(t("Kontakte", "Contacts"),
            if (s.searchContacts && !contactsOk) t("Zugriff fehlt: zweimal antippen und erlauben", "Access missing: tap twice and allow")
            else t("Braucht Zugriff auf Kontakte; nichts verlässt das Gerät", "Needs contacts access; nothing leaves the device"),
            s.searchContacts) { v ->
            if (!v) set { it.copy(searchContacts = false) }
            else if (ContactSearch.allowed(ctx)) set { it.copy(searchContacts = true) } else { asked[0] = System.currentTimeMillis(); contacts.launch(android.Manifest.permission.READ_CONTACTS) }
        }
        if (s.searchContacts) Toggle(t("Kontakte als Karte", "Contacts as a card"), t("Mit Anrufen, Nachricht, Route, Adresse und Geburtstag", "With call, message, directions, address and birthday"), s.searchCards) { v -> set { it.copy(searchCards = v) } }
        val events = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            // Gimbo Kalender braucht die Erlaubnis nicht: ohne sie werden nur dessen Termine gefunden
            if (ok || EventSearch.gimbo(ctx)) set { it.copy(searchEvents = true) }
            else denied(t("Zugriff auf Kalender unter App-Info › Berechtigungen erlauben", "Allow calendar under App info › Permissions"))
        }
        val eventsFrom = androidx.compose.runtime.produceState(true to false, tick) { value = withContext(Dispatchers.IO) { EventSearch.device(ctx) to EventSearch.gimbo(ctx) } }.value
        Toggle(t("Termine", "Events"),
            when {
                s.searchEvents && !eventsFrom.first && !eventsFrom.second -> t("Zugriff fehlt: zweimal antippen und erlauben", "Access missing: tap twice and allow")
                eventsFrom.second && !eventsFrom.first && s.searchEvents -> t("Nur aus Gimbo Kalender; für andere Kalender zweimal antippen und erlauben", "Only from Gimbo Calendar; for other calendars tap twice and allow")
                eventsFrom.second -> t("Aus Gimbo Kalender und dem Kalender des Geräts; nichts verlässt das Gerät", "From Gimbo Calendar and the device calendar; nothing leaves the device")
                else -> t("Braucht Zugriff auf Kalender; nichts verlässt das Gerät", "Needs calendar access; nothing leaves the device")
            }, s.searchEvents) { v ->
            if (!v) set { it.copy(searchEvents = false) }
            else if (EventSearch.device(ctx)) set { it.copy(searchEvents = true) } else { asked[0] = System.currentTimeMillis(); events.launch(android.Manifest.permission.READ_CALENDAR) }
        }
        Toggle(t("Orte und Adressen", "Places and addresses"), t("„Lindenweg 8 Graz“ oder „navi anna“ zeigt Route und Karte", "“10 Main Street” or “navi anna” offers directions and map"), s.searchPlaces) { v -> set { it.copy(searchPlaces = v) } }
        val filesOk = androidx.compose.runtime.produceState(true, tick) { value = withContext(Dispatchers.IO) { FileSearch.allowed(ctx) } }.value
        val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) set { it.copy(searchFiles = true) }
            else denied(t("Zugriff auf Speicher unter App-Info › Berechtigungen erlauben", "Allow storage under App info › Permissions"))
        }
        Toggle(t("Dateien", "Files"),
            if (s.searchFiles && !filesOk) {
                // Vor Android 11 gibt es „Zugriff auf alle Dateien“ nicht: dort fragt das Antippen nach dem Speicher
                if (android.os.Build.VERSION.SDK_INT >= 30) t("Zugriff fehlt: zweimal antippen und „Zugriff auf alle Dateien“ erlauben", "Access missing: tap twice and allow “All files access”")
                else t("Zugriff fehlt: zweimal antippen und den Speicher erlauben", "Access missing: tap twice and allow storage")
            }
            else t("Sucht im Dateiindex des Geräts; liest nur Namen, nichts verlässt das Gerät", "Searches the device file index; reads names only, nothing leaves the device"),
            s.searchFiles) { v ->
            when {
                !v -> set { it.copy(searchFiles = false) }
                filesOk -> set { it.copy(searchFiles = true) }
                android.os.Build.VERSION.SDK_INT >= 30 -> {
                    // Die Systemseite meldet kein Ergebnis zurück: eingeschaltet wird gleich, gesucht erst mit Zugriff
                    set { it.copy(searchFiles = true) }
                    if (!Actions.open(ctx, FileSearch.settingsIntent(ctx))) Actions.open(ctx, Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
                else -> { asked[0] = System.currentTimeMillis(); storage.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE) }
            }
        }
        Toggle(t("Einstellungen von Gimbo Home", "Gimbo Home settings"), t("Etwa „Dock“ oder „Gesten“ direkt öffnen", "Open e.g. “Dock” or “Gestures” directly"), s.searchOwn) { v -> set { it.copy(searchOwn = v) } }
        Toggle(t("Android-Einstellungen", "Android settings"), t("Etwa „WLAN“ oder „Akku“ direkt öffnen", "Open e.g. “Wi-Fi” or “Battery” directly"), s.searchSettings) { v -> set { it.copy(searchSettings = v) } }
        Toggle(t("Rechner und Einheiten", "Calculator and units"), t("„12*7“, „19 % von 240“, „5 km in mi“", "“12*7”, “19 % of 240”, “5 km in mi”"), s.searchCalc) { v -> set { it.copy(searchCalc = v) } }
        Toggle(t("Befehle", "Commands"), t("„timer 10 min“, „wecker 6:30“, „anna anrufen“, „uhrzeit tokio“, „tage bis 24.12.“, Telefonnummern", "“timer 10 min”, “alarm 6:30”, “call anna”, “time tokyo”, “days until dec 24”, phone numbers"), s.searchCommands) { v -> set { it.copy(searchCommands = v) } }
        Toggle(t("Kürzel", "Shortcuts for sites"), t("yt, wiki, karten, play, spotify, amazon, ebay, übersetzen und web vor dem Suchwort; gesendet wird erst beim Antippen", "yt, wiki, maps, play, spotify, amazon, ebay, translate and web before the search term; sent only when you tap"), s.searchSites) { v -> set { it.copy(searchSites = v) } }
        Toggle(t("Tippfehler verzeihen", "Forgive typos"), t("„watsapp“ findet WhatsApp", "“watsapp” finds WhatsApp"), s.searchTypos) { v -> set { it.copy(searchTypos = v) } }
        Toggle(t("Letzte Suchen", "Recent searches"), t("Unter dem leeren Suchfeld; nur auf diesem Gerät, Ausschalten löscht sie", "Below the empty search field; only on this device, turning off deletes them"), s.searchRecent) { v ->
            set { it.copy(searchRecent = v) }
            if (!v) Recent.clear()
        }
        Toggle(t("Websuche anbieten", "Offer web search"), t("Unter den Treffern und mit der Eingabetaste, wenn keine App passt", "Below the results and with Enter when no app matches"), s.searchWeb) { v -> set { it.copy(searchWeb = v) } }
        Toggle(t("Im App-Store suchen", "Search the app store"), value = s.searchStore) { v -> set { it.copy(searchStore = v) } }
    }
}

/** Name der mit „Immer“ gemerkten App zu [key]; nach dem Sperren neu gefragt, sonst bliebe eine geschützte App genannt. */
@Composable
private fun savedName(key: String, intent: () -> Intent): String? {
    val s = Store.settings.value
    val ctx = LocalContext.current
    val locked = hiddenLocked()
    return androidx.compose.runtime.produceState<String?>(null, s.defaults, locked, s.hidden, s.protectHidden) {
        if (locked) value = null
        value = withContext(Dispatchers.IO) { Chooser.savedLabel(ctx, key, intent()) }
    }.value
}

/** Rückfrage vor dem Zurücksetzen: die Zeile liegt in einer Liste, ein Fehltipp beim Scrollen löschte sonst alles. */
@Composable
private fun ResetDialog(title: String, text: String, onClose: () -> Unit, onReset: () -> Unit) = GimboDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { DialogButton(t("Zurücksetzen", "Reset"), onClick = { onClose(); onReset() }) },
    dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = onClose) },
)

@Composable
private fun GroupsPage() {
    val s = Store.settings.value
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    // Übersteht das Drehen samt Auswahl (AppSelectDialog)
    var editing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    Note(t("Gruppen erscheinen als Tabs oben in der App-Übersicht oder als Ordner darin (App-Übersicht › Gruppen zeigen als). Eine App kann in mehreren Gruppen sein. Zuordnen geht auch per langem Druck auf eine App › Gruppen.",
        "Groups show as tabs at the top of the drawer or as folders inside it (App drawer › Show groups as). An app can be in several groups. You can also assign by long pressing an app › Groups."))
    Group {
        for ((name, apps) in shownGroups(s)) Row(Modifier.fillMaxWidth().clickable { editing = name }.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = c.onSurface, fontSize = 16.sp)
                // Nur, was die Übersicht zeigt: keine deinstallierten, keine geschützten Apps
                val n = Apps.list.value.count { a -> a.key in apps && !(s.protectHidden && a.key in s.hidden) }
                Text(t(amount(n, "App", "Apps"), amount(n, "app", "apps")), color = c.onSurfaceVariant, fontSize = 13.sp)
            }
            Icon(Ic.Trash, t("Löschen", "Delete"), tint = c.onSurfaceVariant,
                // Der Mülleimer liegt in der Zeile, die beim Antippen die Gruppe öffnet: erst nachfragen wie beim Löschen eines Stands
                modifier = Modifier.clip(CircleShape).clickable { removing = name }.padding(8.dp).size(22.dp))
        }
        if (s.groups.size < 20) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(newName, { newName = it.take(30) }, singleLine = true, label = { Text(t("Neue Gruppe", "New group")) }, modifier = Modifier.weight(1f))
            TextButton({
                val n = newName.trim()
                if (n.isNotEmpty() && s.groups.none { it.first == n }) { set { it.copy(groups = it.groups + (n to emptySet())) }; editing = n }
                if (!groupNameTaken(ctx, s, n)) newName = ""
            }) { Text(t("Anlegen", "Add")) }
        }
    }
    removing?.let { name -> RemoveGroupDialog(name) { removing = null } }
    editing?.let { name -> GroupAppsDialog(name) { editing = null } }
}

@Composable
private fun WallpaperPage() {
    val ctx = LocalContext.current
    val s = Store.settings.value
    Group {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch { setWallpaper(ctx, uri) } }
        Nav(Ic.Image, t("Foto aus der Galerie", "Photo from gallery"), t("Zuschneiden und als Hintergrund setzen", "Crop and set as wallpaper")) { opening(ctx) { gallery.launch("image/*") } }
        Nav(Ic.Wallpaper, t("Hintergrundbild wählen", "Choose wallpaper"), t("Designs oder Live-Hintergründe", "Themes or live wallpapers")) {
            Chooser.open(ctx, Chooser.WALLPAPER, t("Hintergrundbild", "Wallpaper"), Intent(Intent.ACTION_SET_WALLPAPER))
        }
        // Deinstalliert: Zeile weg, beim nächsten Öffnen fragt die Auswahl wieder
        savedName(Chooser.WALLPAPER) { Intent(Intent.ACTION_SET_WALLPAPER) }?.let { name ->
            Nav(Ic.Refresh, t("Immer mit $name", "Always with $name"), t("Tippen, um wieder zu fragen", "Tap to ask again")) { Chooser.remember(Chooser.WALLPAPER, null) }
        }
    }
    Group(t("Lesbarkeit", "Readability")) {
        Steps(t("Abdunkeln", "Dim"), s.dim, 0..70, 5, { "$it %" }) { v -> set { it.copy(dim = v) } }
        Toggle(t("Verlauf hinter der Statusleiste", "Shade behind status bar"), value = s.scrimTop) { v -> set { it.copy(scrimTop = v) } }
        Toggle(t("Verlauf hinter dem Dock", "Shade behind dock"), value = s.scrimBottom) { v -> set { it.copy(scrimBottom = v) } }
        Toggle(t("Navigationsleiste abdunkeln", "Darken navigation bar"), t("Die Tasten bleiben auch auf hellen Bildern gut sichtbar", "Keeps the buttons visible on bright wallpapers"), s.navShade) { v ->
            set { it.copy(navShade = v) }
        }
        Choice(t("Symbole der Statusleiste", "Status bar icons"), s.barIcons, BAR_ICON_NAMES) { v -> set { it.copy(barIcons = v) } }
    }
    Note(t("Auf hellen Bildern: Symbole der Statusleiste „Dunkel“ und unter Startbildschirm dunkle Namen wählen.",
        "On bright wallpapers: pick “Dark” status bar icons, and dark labels under Home screen."))
    Group(t("Bewegung", "Motion")) {
        Toggle(t("Beim Blättern mitbewegen", "Scroll with pages"), value = s.wallpaperScroll) { v -> set { it.copy(wallpaperScroll = v) } }
    }
}

@Composable
private fun HiddenPage(side: Dp, tick: Int) {
    val s = Store.settings.value
    val c = MaterialTheme.colorScheme
    // Geschützt: kein Vorschaubild in „Letzte Apps“ und keine Bildschirmfotos, solange die Liste offen ist
    SecureWhileHiddenShown(s.protectHidden)
    // Sortierung gilt nur für diese Liste; „Ausgeblendete zuerst“ springt beim Antippen nicht um, erst beim nächsten Öffnen
    var sort by remember { mutableStateOf("name") }
    val hiddenAtOpen = remember(sort) { s.hidden }
    val apps = remember(Apps.list.value, sort, hiddenAtOpen) {
        val byName = Apps.list.value.sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) })
        when (sort) {
            "desc" -> byName.reversed()
            "hidden" -> byName.sortedByDescending { it.key in hiddenAtOpen }
            "new" -> byName.sortedByDescending { it.installed }
            "system" -> byName.sortedBy { it.system }
            else -> byName
        }
    }
    val bottom = WindowInsets.safeBars.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, bottom = bottom + 24.dp)) {
    item { Note(t("Ausgeblendete Apps fehlen in der Liste der App-Übersicht. Auf dem Startbildschirm, in Ordnern und Gruppen, denen du sie zuordnest, bleiben sie; in der Suche, solange „Ausgeblendete Apps“ dort an ist. Per langem Druck ausgeblendet, verlassen sie auch ihre Gruppen. Mit „Liste schützen“ bleiben sie nur noch auf dem Startbildschirm und in Ordnern. Gesten und Knöpfe, die du selbst auf so eine App legst, öffnen sie ohne Entsperren.",
        "Hidden apps are missing from the drawer list. They stay on the home screen and in folders and groups you assign them to; in search while “Hidden apps” is on there. Hidden by long press, they also leave their groups. With “Protect the list” they only stay on the home screen and in folders. Gestures and buttons you assign to such an app open it without unlocking.")) }
    item { HiddenProtect(tick) }
    item { HiddenSort(sort) { sort = it } }
    item { Spacer(Modifier.height(10.dp)) }
    // Wie eine Gruppe, aber Zeile für Zeile: Rand und Ecken je nach Lage in der Liste
    itemsIndexed(apps, key = { _, a -> a.key }) { i, app ->
        val first = i == 0; val last = i == apps.lastIndex
        val r = 24.dp
        val shape = RoundedCornerShape(topStart = if (first) r else 0.dp, topEnd = if (first) r else 0.dp, bottomStart = if (last) r else 0.dp, bottomEnd = if (last) r else 0.dp)
        val line = c.outlineVariant; val fill = c.surface
        Row(
            Modifier.fillMaxWidth().drawBehind {
                val rp = r.toPx(); val sw = 1.dp.toPx()
                val top = if (first) 0f else -2 * rp
                val bot = if (last) size.height else size.height + 2 * rp
                clipRect {
                    drawRoundRect(fill, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, bot - top), androidx.compose.ui.geometry.CornerRadius(rp))
                    drawRoundRect(line, androidx.compose.ui.geometry.Offset(sw / 2, top + sw / 2), androidx.compose.ui.geometry.Size(size.width - sw, bot - top - sw),
                        androidx.compose.ui.geometry.CornerRadius(rp - sw / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                }
            }.clip(shape).toggleable(app.key in s.hidden, role = androidx.compose.ui.semantics.Role.Checkbox) { set { it.copy(hidden = if (app.key in it.hidden) it.hidden - app.key else it.hidden + app.key) } }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val spec = IconSpec(36.dp, (36 * androidx.compose.ui.platform.LocalDensity.current.density).roundToInt())
            IconImage(appIcon(app.pkg, app.cls, app.serial, spec.px), spec)
            Text(Apps.label(app), color = c.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
            Checkbox(app.key in s.hidden, null, colors = CheckboxDefaults.colors(checkedColor = Accent))
        }
    }
    }
}

@Composable
private fun HiddenProtect(tick: Int) {
    val s = Store.settings.value
    val ctx = LocalContext.current
    val stopProtect = rememberUnlock { set { it.copy(protectHidden = false) } }
    Group {
        // Neu prüfen bei jeder Rückkehr: die Bildschirmsperre wird oft erst jetzt eingerichtet
        val secure = androidx.compose.runtime.produceState(Seen.secure ?: true, tick) { value = withContext(Dispatchers.IO) { Guard.secure(ctx) }.also { Seen.secure = it } }.value
        Toggle(t("Liste schützen", "Protect the list"),
            if (secure) t("Nur nach Fingerabdruck oder PIN des Geräts", "Only after fingerprint or device PIN") else t("Erst eine Bildschirmsperre einrichten", "Set up a screen lock first"),
            // Beim Antippen frisch prüfen: der angezeigte Stand kann noch der zuletzt gelesene sein
            s.protectHidden) { v -> if (!v) stopProtect() else if (Guard.secure(ctx)) { Guard.unlocked = true; set { it.copy(protectHidden = true) } } }
    }
}

@Composable
private fun HiddenSort(sort: String, pick: (String) -> Unit) {
    Group {
        Choice(t("Sortieren", "Sort"), sort, listOf("name" to "A–Z", "desc" to "Z–A", "hidden" to t("Ausgeblendete zuerst", "Hidden first"),
            "new" to t("Zuletzt installiert", "Recently installed"), "system" to t("Eigene vor System-Apps", "Own before system apps")), onChange = pick)
    }
}

/** Erste fünf Apps des Docks, sonst der Liste: daran zeigt jede Option ihre Wirkung. */
private fun previewApps(): List<AppInfo> {
    // Geschützte nie, auch entsperrt nicht: Vorschauen haben keinen Bildschirmschutz
    val all = Store.settings.value.let { s -> Apps.list.value.filter { !(s.protectHidden && it.key in s.hidden) } }
    val dock = Store.items.value.filter { it.kind == Kind.APP && it.inDock }.sortedBy { it.x }
        .mapNotNull { i -> all.firstOrNull { it.pkg == i.pkg && it.cls == i.cls && it.serial == i.user } }
    return (dock + all).distinctBy { it.key }.take(5)
}

/** Icon-Pakete für Listen: gesperrt ohne die geschützten ausgeblendeten. */
internal fun shownPacks(all: List<Pair<String, String>>): List<Pair<String, String>> =
    if (hiddenLocked()) Chooser.lockedPackages().let { hide -> all.filter { it.first !in hide } } else all

fun styleLabel(id: String, packs: List<Pair<String, String>> = emptyList()) = when (id) {
    "" -> t("Original", "Original")
    IconStyle.DUSK -> t("Gimbo Abendlicht", "Gimbo Dusk")
    IconStyle.FLOAT -> t("Gimbo Schwebend", "Gimbo Floating")
    IconStyle.MONO -> t("Gimbo Einfarbig", "Gimbo Mono")
    IconStyle.PASTEL -> t("Gimbo Pastell", "Gimbo Pastel")
    IconStyle.GRAY -> t("Gimbo Schwarz-Weiß", "Gimbo Black & White")
    else -> packs.firstOrNull { it.first == id }?.second ?: t("Icon-Paket", "Icon pack")
}

@Composable
private fun IconsPage(tick: Int, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    var found by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    // Auch bei der Rückkehr aus dem App-Markt: ein eben installiertes Paket erscheint sofort
    LaunchedEffect(tick) { found = withContext(Dispatchers.IO) { IconPacks.installed(ctx) } }
    val packs = found?.let(::shownPacks)
    val sample = remember(Apps.list.value, Store.items.value, hiddenLocked()) { previewApps() }
    // Gewähltes Paket nicht (mehr) installiert: es gelten die Original-Symbole, also ist „Original“ angehakt
    val gone = found?.let { l -> s.iconPack.isNotEmpty() && !IconStyle.builtIn(s.iconPack) && l.none { it.first == s.iconPack } } == true
    Group(t("Symbolstil", "Icon style")) {
        StyleOption("", styleLabel(""), t("Die Symbole der Apps, wie sie sind", "The apps' own icons, as they are"), sample, selected = gone)
        StyleOption(IconStyle.DUSK, styleLabel(IconStyle.DUSK), t("Eigene Symbole auf nachtblauen Kacheln", "Our own icons on night-blue tiles"), sample)
        StyleOption(IconStyle.FLOAT, styleLabel(IconStyle.FLOAT), t("Dieselben Symbole groß und ohne Kachel", "The same icons, large and without a tile"), sample)
        StyleOption(IconStyle.MONO, styleLabel(IconStyle.MONO), t("Ruhig in Gimbo-Blau, passt zu hell und dunkel", "Calm Gimbo blue, fits light and dark"), sample)
        StyleOption(IconStyle.PASTEL, styleLabel(IconStyle.PASTEL), t("Sanfte Farben, jede App in ihrem eigenen Ton", "Soft colours, each app in its own tone"), sample)
        StyleOption(IconStyle.GRAY, styleLabel(IconStyle.GRAY), t("Schwarz, Weiß oder Grau, ganz ohne Farbe", "Black, white or grey, no colour at all"), sample)
    }
    // Der Dock-Stil zählt bei sichtbarem Dock oder wenn ein Ordner darin liegt (über die Suche weiter zu öffnen)
    val dockStyled = s.dock || Store.items.value.any { it.kind == Kind.FOLDER && it.inDock }
    val styles = listOf(s.iconPack, if (dockStyled) s.dockIcons else "", s.folderIcons)
    if (IconStyle.MONO in styles) Group(t("Farbe von Einfarbig", "Monochrome colour")) {
        MonoColors(s.monoColor) { v -> set { it.copy(monoColor = v) } }
    }
    if (IconStyle.GRAY in styles) Group(t("Ton von Schwarz-Weiß", "Black & white tone")) {
        BwTones(s.bwTone) { v -> set { it.copy(bwTone = v) } }
    }
    Group(t("Dock und Ordner", "Dock and folders")) {
        val area = buildList {
            add("" to t("Wie überall", "Same as everywhere")); add(IconStyle.ORIGINAL to styleLabel(""))
            for (k in IconStyle.ALL) add(k to styleLabel(k))
            packs?.let { addAll(it) }
        }
        // Paket nicht (mehr) installiert: Original; während die Pakete noch laden, nichts statt des Paketnamens
        // Ein geschütztes Paket ist da, wird gesperrt aber nicht genannt
        val missing = { id: String -> if (packs == null) "" else if (found.orEmpty().any { it.first == id }) styleLabel(id) else t("Original (Paket fehlt)", "Original (pack missing)") }
        // Wirkt auch bei ausgeschaltetem Dock in Ordnern, die dort liegen: dann auch hier zeigen
        if (dockStyled) Choice(t("Symbolstil im Dock", "Icon style in the dock"), s.dockIcons, area, missing = missing(s.dockIcons)) { v -> set { it.copy(dockIcons = v) } }
        Choice(t("Symbolstil in Ordnern", "Icon style in folders"), s.folderIcons, area, missing = missing(s.folderIcons)) { v -> set { it.copy(folderIcons = v) } }
    }
    Group(t("Icon-Pakete", "Icon packs")) {
        val list = packs
        if (list != null) for ((p, label) in list) StyleOption(p, label, null, sample, pack = true)
        if (list?.isEmpty() == true) Note(t("Noch keine Icon-Pakete installiert. Die üblichen Pakete für andere Launcher funktionieren hier, samt Kalendersymbol mit dem heutigen Datum.",
            "No icon packs installed yet. The usual packs made for other launchers work here, including a calendar icon with today's date."))
        Nav(Ic.Download, t("Icon-Pakete holen", "Get icon packs"), t("Im App-Markt suchen", "Search the app store")) { openPackStore(ctx) }
        savedName(Chooser.MARKET) { packStoreIntent() }?.let { name ->
            Nav(Ic.Refresh, t("App-Store-Suche: immer $name", "App store search: always $name"), t("Tippen, um wieder zu fragen", "Tap to ask again")) { Chooser.remember(Chooser.MARKET, null) }
        }
    }
    Note(t("Fehlt eine App im Paket, gleicht Gimbo Home ihr Symbol an, wenn das Paket dafür Hintergrund oder Maske mitbringt. Einzelne Symbole: lange drücken › Bearbeiten.",
        "If a pack lacks an app, Gimbo Home adapts its icon when the pack provides a background or mask for it. Single icons: long press › Edit."))
    Group(t("Form", "Shape")) {
        StylePicker(SHAPE_NAMES, s.shape, { k -> ShapePreview(k) }) { v -> set { it.copy(shape = v) } }
        Note(t("Gilt für moderne (adaptive) Symbole; ältere bekommen eine weiße Fläche in derselben Form.", "Applies to modern (adaptive) icons; older ones get a white backdrop in the same shape."))
    }
    Group(t("Größe", "Size")) {
        // „Überall“ zeigt den gemeinsamen Wert, solange alle gleich sind, sonst den des Startbildschirms
        Steps(t("Überall", "Everywhere"), s.iconScale, 60..150, 5, { "$it %" }) { v ->
            set { it.copy(iconScale = v, dockIconScale = v, folderIconScale = v, drawerIconScale = v) }
        }
        Steps(t("Startbildschirm", "Home screen"), s.iconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(iconScale = v) } }
        if (s.dock) Steps(t("Dock", "Dock"), s.dockIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(dockIconScale = v) } }
        Steps(t("Ordner", "Folders"), s.folderIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(folderIconScale = v) } }
        Steps(t("App-Übersicht", "App drawer"), s.drawerIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(drawerIconScale = v) } }
    }
    Group(t("Namen", "Labels")) {
        Toggle(t("Startbildschirm", "Home screen"), value = s.labels) { v -> set { it.copy(labels = v) } }
        if (s.dock) Toggle(t("Dock", "Dock"), value = s.dockLabels) { v -> set { it.copy(dockLabels = v) } }
        Toggle(t("Ordner", "Folders"), value = s.folderLabels) { v -> set { it.copy(folderLabels = v) } }
        Toggle(t("App-Übersicht", "App drawer"), t("In der Liste stehen die Namen immer da", "The list view always shows names"), s.drawerLabels) { v -> set { it.copy(drawerLabels = v) } }
    }
    Group(t("Eigene Symbole", "Custom icons")) {
        // Nur installierte, gesperrt ohne geschützte (wie die Zahl der Ausgeblendeten)
        val locked = hiddenLocked()
        // Auch „Nur hier“ gewählte Symbole
        val placed = Store.items.value.any { it.kind == Kind.APP && it.icon != null && !(locked && it.appKey in s.hidden) }
        val n = remember(s.icons, s.hidden, locked, Apps.list.value, Store.items.value) { ownIconApps(s, Store.items.value, locked).let { own -> Apps.list.value.count { it.key in own } } }
        Note(t("${amount(n, "App", "Apps")} mit eigenem Symbol. Ändern: lange auf ein Symbol drücken (Startbildschirm, Dock, Ordner oder App-Übersicht) › Bearbeiten. Zur Wahl stehen immer das Original, jeder Gimbo-Stil und jedes Icon-Paket, dazu über 70 Gimbo-Zeichen, das Symbol einer anderen App und eigene Bilder; Form, Hintergrund und Größe je Symbol.",
            "${amount(n, "app", "apps")} with a custom icon. To change: long press any icon (home screen, dock, folder or drawer) › Edit. You can always pick the original, any Gimbo style and any icon pack, plus over 70 Gimbo signs, another app's icon and your own images; with shape, background and size per icon."))
        Nav(Ic.Apps, title("manyicons"), t("Einen Stil für ausgewählte Apps, etwa allen das Original", "One style for the apps you pick, such as the original for all")) { go("manyicons") }
        // Entsperrt auch, wenn nur deinstallierte oder ausgeblendete Apps eins haben: sonst ließe es sich hier nie mehr zurücksetzen
        if (n > 0 || placed || (!locked && s.icons.keys.any { !it.startsWith("group:") })) {
            var asking by remember { mutableStateOf(false) }
            Nav(Ic.Refresh, t("Alle zurücksetzen", "Reset all")) { asking = true }
            if (asking) ResetDialog(t("Alle eigenen Symbole zurücksetzen?", "Reset all custom icons?"),
                t("Die Apps bekommen wieder ihr normales Symbol, auch die mit eigenen Bildern.", "Apps get their normal icon back, including those with your own images."), { asking = false }) {
                set { it.copy(icons = it.icons.filterKeys { k -> k.startsWith("group:") || (locked && k in it.hidden) }) }
                Store.edit { l -> l.map { i -> if (i.kind == Kind.APP && i.icon != null && !(locked && i.appKey in s.hidden)) i.copy(icon = null) else i } }
                Icons.refresh(); cleanupCustomIcons()
            }
        }
    }
}

/** Ein Aussehen für viele Apps auf einmal: oben antippen, unten wählen. */
@Composable
private fun ManyIconsPage(side: Dp) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val c = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Übersteht Drehen und den Hell/Dunkel-Wechsel
    var picked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(emptyList<String>()) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var undo by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = IconUndo.Saver) { mutableStateOf<IconUndo?>(null) }
    val packs by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>()) { value = withContext(Dispatchers.IO) { IconPacks.installed(ctx) } }
    val apps = remember(Apps.list.value, s.names, hiddenLocked()) { pickableApps().sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) }) }
    val q = query.trim().lowercase()
    val shown = remember(apps, q) { if (q.isEmpty()) apps else Search.filter(apps, q) { Apps.label(it) } }
    // Wieder gesperrte oder deinstallierte zählen nicht mehr mit
    val all = remember(apps) { apps.mapTo(HashSet()) { it.key } }
    val chosen = picked.filter { it in all }
    fun assign(base: String) {
        val (after, back) = IconLook.change(s.icons, chosen, base) ?: return
        undo = back
        set { it.copy(icons = after) }
        // Eigene Bilder hier nicht aufräumen: „Rückgängig“ braucht sie noch, das nächste Speichern eines Symbols holt es nach
        Icons.refresh()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = side).windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom)).windowInsetsPadding(WindowInsets.ime)) {
        val search = @Composable { OutlinedTextField(query, { query = it.take(40) }, singleLine = true, label = { Text(t("Suchen", "Search")) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) }
        // Quer am Handy rollt das Suchfeld mit, sonst bliebe für die Apps kaum eine Reihe
        val low = isLow()
        if (!low) search()
        val spec = IconSpec(48.dp, (48 * density.density).roundToInt())
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(78.dp), Modifier.weight(1f).fillMaxWidth()) {
            if (low) item(key = "search", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { search() }
            items(shown.size, key = { shown[it].key }) { i ->
                val a = shown[i]
                val on = a.key in chosen
                Column(
                    Modifier.padding(2.dp).clip(RoundedCornerShape(16.dp)).background(if (on) c.primary.copy(alpha = 0.12f) else Color.Transparent)
                        .border(2.dp, if (on) c.primary else Color.Transparent, RoundedCornerShape(16.dp))
                        .toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { picked = if (on) picked - a.key else picked + a.key }.padding(horizontal = 4.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        IconImage(appIcon(a.pkg, a.cls, a.serial, spec.px), spec)
                        if (on) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(20.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                            Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(Apps.label(a), color = c.onSurface, fontSize = 11.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        // Quer mit Tastatur reicht die Höhe nur für das Suchfeld
        if (!low || WindowInsets.ime.getBottom(density) == 0) Column(Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).border(1.dp, c.outlineVariant, RoundedCornerShape(24.dp)).padding(vertical = 12.dp)) {
            // Umbrechend: bei großer Schrift bliebe neben „Rückgängig“ sonst kein Platz für die Zahl
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp), itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (chosen.isEmpty()) t("Apps antippen", "Tap apps") else t("${chosen.size} gewählt", "${chosen.size} picked"), color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                val button = androidx.compose.ui.semantics.Role.Button
                undo?.let { u -> Pill(t("Rückgängig", "Undo"), false, button) { set { it.copy(icons = u.restore(it.icons)) }; undo = null; Icons.refresh() } }
                // Bei einer Suche nur, was gerade zu sehen ist
                Pill(t("Alle", "All"), false, button) { picked = (picked + shown.map { it.key }).distinct() }
                Pill(t("Keine", "None"), false, button) { picked = emptyList() }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                val looks = lookChoices(shownPacks(packs))
                items(looks.size) { i ->
                    Pill(lookName(looks[i], packs), false, androidx.compose.ui.semantics.Role.Button) {
                        if (chosen.isEmpty()) android.widget.Toast.makeText(ctx, t("Erst Apps antippen", "Tap some apps first"), android.widget.Toast.LENGTH_SHORT).show()
                        else assign(looks[i])
                    }
                }
            }
        }
    }
}

@Composable
private fun FoldersPage() {
    val s = Store.settings.value
    Group(t("Ordnersymbol", "Folder icon")) {
        StylePicker(FOLDER_NAMES, s.folderStyle, { k -> FolderStylePreview(k) }) { v -> set { it.copy(folderStyle = v) } }
        // Der Stapel hat weder Fläche noch Rand: dort bliebe die Wahl ohne Wirkung
        if (s.folderStyle != "stack") Choice(t("Form", "Shape"), s.folderShape, FOLDER_SHAPE_NAMES) { v -> set { it.copy(folderShape = v) } }
        if (s.folderStyle != "stack") Choice(t("Fläche", "Background"), s.folderBg, FOLDER_BG_NAMES) { v -> set { it.copy(folderBg = v) } }
        if (s.folderStyle != "stack") Toggle(t("Rand", "Border"), t("Feiner heller Rand um das Ordnersymbol", "Thin light border around the folder icon"), s.folderBorder) { v -> set { it.copy(folderBorder = v) } }
        Steps(t("Größe", "Size"), s.folderScale, 70..115, 5, { "$it %" }) { v -> set { it.copy(folderScale = v) } }
        Note(t("Eigene Farbe und eigener Name je Ordner: lange drücken › Bearbeiten.", "Own colour and name per folder: long press › Edit."))
    }
    Group(t("Geöffneter Ordner", "Open folder")) {
        StylePicker(FOLDER_OPEN_NAMES, s.folderOpen, { k -> FolderOpenPreview(k, s.folderPanel) }) { v -> set { it.copy(folderOpen = v) } }
        if (s.folderOpen == "popup") {
            FolderPlacePreview(s)
            Choice(t("Senkrecht", "Vertical"), s.folderPos, FOLDER_POS_NAMES) { v -> set { it.copy(folderPos = v) } }
            if (s.folderPos == "custom") Steps(t("Höhe auf dem Bildschirm", "Height on screen"), s.folderY, 10..90, 5, { t("$it % von oben", "$it % from top") }) { v -> set { it.copy(folderY = v) } }
            Choice(t("Waagrecht", "Horizontal"), s.folderAlign, FOLDER_ALIGN_NAMES) { v -> set { it.copy(folderAlign = v) } }
            if (s.folderAlign == "custom") Steps(t("Stelle in der Breite", "Position across"), s.folderX, 0..100, 5, { t("$it % von links", "$it % from left") }) { v -> set { it.copy(folderX = v) } }
            // 35 steht für „automatisch“ (gespeichert als 0)
            Steps(t("Breite", "Width"), if (s.folderWidth == 0) 35 else s.folderWidth, 35..100, 5, { if (it == 35) t("Automatisch", "Automatic") else "$it %" }) { v ->
                set { it.copy(folderWidth = if (v == 35) 0 else v) }
            }
            Steps(t("Abstand zum Rand", "Distance to edge"), s.folderMargin, 0..48, 4, { "$it dp" }) { v -> set { it.copy(folderMargin = v) } }
        }
    }
    Group(t("Aussehen des Ordnerfensters", "Folder window look")) {
        StylePicker(FOLDER_FRAME_NAMES, s.folderFrame, { k -> FolderFramePreview(s.copy(folderFrame = k)) }) { v -> set { it.copy(folderFrame = v) } }
        Choice(t("Ecken", "Corners"), s.folderCorner, FOLDER_CORNER_NAMES) { v -> set { it.copy(folderCorner = v) } }
        Choice(t("Hintergrund", "Background"), s.folderPanel, FOLDER_PANEL_NAMES) { v -> set { it.copy(folderPanel = v) } }
        Steps(t("Deckkraft", "Opacity"), s.folderAlpha, 40..100, 5, { "$it %" }) { v -> set { it.copy(folderAlpha = v) } }
        Steps(t("Dahinter abdunkeln", "Dim behind"), s.folderDim, 0..80, 5, { "$it %" }) { v -> set { it.copy(folderDim = v) } }
        Toggle(t("Ordnername oben", "Folder name on top"), value = s.folderTitle) { v -> set { it.copy(folderTitle = v) } }
        if (s.folderTitle) Choice(t("Darstellung des Namens", "Name style"), s.folderTitleStyle, FOLDER_TITLE_NAMES) { v -> set { it.copy(folderTitleStyle = v) } }
        Choice(t("Spalten", "Columns"), s.folderCols.toString(), listOf("0" to t("Automatisch", "Automatic")) + (2..6).map { "$it" to "$it" }) { v ->
            set { it.copy(folderCols = v.toInt()) }
        }
        Steps(t("Symbolgröße", "Icon size"), s.folderIconScale, 60..150, 5, { "$it %" }) { v -> set { it.copy(folderIconScale = v) } }
        Choice(t("Abstand der Symbole", "Icon spacing"), s.folderGap, SPACING_NAMES) { v -> set { it.copy(folderGap = v) } }
        Toggle(t("Namen der Apps", "App labels"), value = s.folderLabels) { v -> set { it.copy(folderLabels = v) } }
        Note(t("Gilt auch für die Gruppen-Ordner der App-Übersicht.", "Also applies to group folders in the app drawer."))
    }
}

private val PreviewKids = listOf(0xFFE5484D, 0xFF2FA36B, 0xFFF08A24, 0xFF8B5CF6, 0xFF0EA5B7, 0xFFD9468F, 0xFF4A68C9, 0xFFE0A32E, 0xFF5A6378).map { Color(it) }

@Composable
private fun FolderStylePreview(style: String) {
    // Wie [previewApps]: geschützte nie, auch entsperrt nicht (Vorschauen haben keinen Bildschirmschutz)
    val st = Store.settings.value
    val sample = remember(Apps.list.value, st.hidden, st.protectHidden) {
        val s = st
        (previewApps() + Apps.list.value.filter { !(s.protectHidden && it.key in s.hidden) }).distinctBy { it.key }.take(9)
    }
    val items = remember(sample) {
        listOf(Item(1, Kind.FOLDER, DESKTOP)) + sample.mapIndexed { i, a -> Item(10L + i, Kind.APP, 1, 0, i, 0, pkg = a.pkg, cls = a.cls, user = a.serial) }
    }
    val px = (58 * androidx.compose.ui.platform.LocalDensity.current.density).roundToInt()
    Box(Modifier.fillMaxSize().background(Wall), contentAlignment = Alignment.Center) {
        // Der Verlauf steht für das Hintergrundbild, nicht für die (helle) Einstellungsseite
        androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides false) {
            FolderIcon(items[0], items, IconSpec(58.dp, px), 0, Store.settings.value.copy(folderStyle = style))
        }
    }
}

/** Form wie auf dem Startbildschirm, mit dem ersten Beispiel-Symbol. */
@Composable
private fun ShapePreview(shape: String) {
    Box(Modifier.fillMaxSize().background(Wall), contentAlignment = Alignment.Center) {
        Box(Modifier.size(54.dp).clip(shapeOf(shape)).background(Brush.linearGradient(listOf(Color(0xFF6C86E6), Color(0xFF3F55A8)))), contentAlignment = Alignment.Center) {
            Icon(Ic.Home, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

/** Kleines Handy mit Dock: zeigt, wo das Ordnerfenster mit den aktuellen Einstellungen aufgeht. */
@Composable
private fun FolderPlacePreview(s: Settings) {
    val w = 150; val h = 250
    // Maßstab zur echten Bildschirmbreite: quer oder auf dem Tablet gelten Prozent und 240 dp Mindestbreite anders als auf 400 dp
    val screen = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value }
    val k = w / screen.coerceAtLeast(1f)
    val dockTop = if (s.dock) h - 8 - 24 else 0
    val gridBottom = if (s.dock) dockTop - 14 else h - 22
    // Wie folderSize: mindestens 240 dp breit
    val pw = (if (s.folderWidth == 0) minOf(w * 0.9f, 360 * k + 2 * s.folderMargin * k) else maxOf(w * s.folderWidth / 100f, 240 * k).coerceAtMost(w.toFloat())).roundToInt()
    val ph = (62 + 2 * s.folderMargin * k).roundToInt()
    val x = folderLeft(s.folderAlign, s.folderX, w * 0.7f, w, pw, 0, 0)
    val y = folderTop(s.folderPos, s.folderY, h * 0.45f, gridBottom.toFloat(), h, ph, 12, 8, dockTop.toFloat())
    val (panel, text) = folderColors(s)
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(20.dp)).background(Wall)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = s.folderDim / 100f)))
            // Ordnersymbol, an dem „beim Ordnersymbol“ ausgerichtet wird
            Box(Modifier.offset((w * 0.7f - 9).dp, (h * 0.45f - 9).dp).size(18.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.35f)))
            if (s.dock) Box(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 8.dp).fillMaxWidth().height(24.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f)))
            val m = (s.folderMargin * k).dp
            Box(Modifier.offset(x.dp, y.dp).size(pw.dp, ph.dp).padding(m)) {
                Column(Modifier.fillMaxSize().folderWindow(s, RoundedCornerShape(when (s.folderCorner) { "medium" -> 8.dp; "small" -> 4.dp; "none" -> 0.dp; else -> 12.dp }), panel, text)
                    .padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (s.folderTitle) Box(Modifier.width(34.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(text.copy(alpha = 0.6f)))
                    repeat(2) { r ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            repeat(3) { c -> Box(Modifier.size(10.dp).clip(CircleShape).background(PreviewKids[(r * 3 + c) % PreviewKids.size])) }
                        }
                    }
                }
            }
        }
    }
}

/** Ordnerfenster im gewählten Rahmen auf dem Hintergrund. */
@Composable
private fun FolderFramePreview(s: Settings) {
    val (panel, text) = folderColors(s)
    Box(Modifier.fillMaxSize().background(Wall), contentAlignment = Alignment.Center) {
        Column(Modifier.size(70.dp, 56.dp).folderWindow(s, RoundedCornerShape(12.dp), panel, text).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            repeat(2) { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(3) { c -> Box(Modifier.size(9.dp).clip(CircleShape).background(PreviewKids[(r * 3 + c) % PreviewKids.size])) }
                }
            }
        }
    }
}

@Composable
private fun FolderOpenPreview(open: String, panel: String) {
    val pc = when (panel) {
        "light" -> Color(0xFFF6F7FB)
        "dark" -> Color(0xFF181B23)
        "glass" -> Color(0xFF10131C).copy(alpha = 0.55f)
        "black" -> Color.Black
        "accent" -> androidx.compose.ui.graphics.lerp(Color(0xFF10131C), Accent, 0.55f)
        else -> MaterialTheme.colorScheme.surface
    }
    Box(Modifier.fillMaxSize().background(Wall)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
        val m = when (open) {
            "full" -> Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(10.dp))
            "sheet" -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(54.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            else -> Modifier.align(Alignment.Center).size(64.dp, 54.dp).clip(RoundedCornerShape(10.dp))
        }
        Column(m.background(pc).padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            repeat(if (open == "full") 4 else 2) { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(3) { k -> Box(Modifier.size(9.dp).clip(CircleShape).background(PreviewKids[(r * 3 + k) % PreviewKids.size])) }
                }
            }
        }
    }
}

@Composable
private fun GesturesPage() {
    val s = Store.settings.value
    val actions = Action.ALL.map { it to Actions.label(it) }
    @Composable
    fun row(title: String, value: String, home: Boolean = false, onChange: (String) -> Unit) {
        val opts = if (home) actions.map { if (it.first == Action.NONE) it.first to t("Zur Startseite", "Go to default page") else it } else actions
        Choice(title, value, opts, extra = { close ->
            AppPick { key -> onChange(Action.APP + key); close() }
            ShortcutPick { a -> onChange(a); close() }
        }, onChange = onChange)
    }
    Group(t("Ein Finger", "One finger")) {
        row(t("Nach oben wischen", "Swipe up"), s.swipeUp) { v -> set { it.copy(swipeUp = v) } }
        row(t("Nach unten wischen", "Swipe down"), s.swipeDown) { v -> set { it.copy(swipeDown = v) } }
        row(t("Doppelt tippen", "Double tap"), s.doubleTap) { v -> set { it.copy(doubleTap = v) } }
    }
    Group(t("Zwei Finger", "Two fingers")) {
        row(t("Nach oben wischen", "Swipe up"), s.twoUp) { v -> set { it.copy(twoUp = v) } }
        row(t("Nach unten wischen", "Swipe down"), s.twoDown) { v -> set { it.copy(twoDown = v) } }
        row(t("Zusammenziehen", "Pinch in"), s.pinch) { v -> set { it.copy(pinch = v) } }
        row(t("Auseinanderziehen", "Spread"), s.spread) { v -> set { it.copy(spread = v) } }
    }
    Group(t("Tasten", "Buttons")) {
        row(t("Home-Taste auf dem Startbildschirm", "Home button on home screen"), s.homePress, home = true) { v -> set { it.copy(homePress = v) } }
    }
    // Gemerkte Wahl der Aktionen Kalender, App-Store und Browser und der eigenen Auswahl: nur, wenn eine gemerkt ist
    val ctx = LocalContext.current
    val locked = hiddenLocked()
    val saved = androidx.compose.runtime.produceState(emptyList<Pair<String, String>>(), s.defaults, locked, s.hidden, s.protectHidden) {
        value = withContext(Dispatchers.IO) {
            listOf(Chooser.CALENDAR to Intent.CATEGORY_APP_CALENDAR, Chooser.STORE to Intent.CATEGORY_APP_MARKET, Chooser.BROWSER to Intent.CATEGORY_APP_BROWSER).mapNotNull { (k, cat) ->
                Chooser.savedLabel(ctx, k, Intent(Intent.ACTION_MAIN).addCategory(cat))?.let { k to it }
            } +
                // Suche im App-Store (Suchfeld, Icon-Pakete): hier, wo alle „immer“ stehen, auf die der Hinweis beim Wählen verweist
                listOfNotNull(Chooser.savedLabel(ctx, Chooser.MARKET, packStoreIntent())?.let { Chooser.MARKET to it }) + s.defaults.filterKeys { Chooser.guarded(it) }.let { d ->
                // Gesperrt keine geschützte App beim Namen nennen
                val hide = if (locked) Chooser.lockedPackages() else emptySet()
                d.filterValues { it !in hide }
            }.mapNotNull { (k, pkg) ->
                // Gemerkt in der eigenen Auswahl statt der von Android (Websuche, Dateien, Kontakte, Kamera, Assistent)
                runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()?.let { k to it }
            }
        }
    }.value
    if (saved.isNotEmpty()) Group {
        for ((k, name) in saved) Nav(Ic.Refresh, when (k) {
            Chooser.CALENDAR -> t("Kalender: immer $name", "Calendar: always $name")
            Chooser.STORE -> t("App-Store: immer $name", "App store: always $name")
            Chooser.BROWSER -> t("Browser: immer $name", "Browser: always $name")
            Chooser.MARKET -> t("App-Store-Suche: immer $name", "App store search: always $name")
            else -> Chooser.guardedLabel(k) + t(": immer $name", ": always $name")
        },
            t("Tippen, um wieder zu fragen", "Tap to ask again")) { Chooser.remember(k, null) }
    }
    Note(t("Auf einzelnen Symbolen lässt sich das Wischen nach oben oder unten eigens belegen: lange drücken › Bearbeiten.",
        "Swipe up or down can be set per icon: long press › Edit."))
    Note(t("Sperren, Letzte Apps, Screenshot, Ein/Aus-Menü und geteilter Bildschirm brauchen die Bedienungshilfe von Gimbo Home (siehe Berechtigungen). Sie liest keine Inhalte.",
        "Lock, recent apps, screenshot, power menu and split screen need the Gimbo Home accessibility service (see Permissions). It reads no content."))
}

/** Aufklappbar wie [AppPick]: eine Verknüpfung einer App als Geste (öffnet z. B. gleich einen privaten Tab mit Tastatur). */
@Composable
private fun ShortcutPick(onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp, horizontal = 12.dp)) {
        Text(t("App-Verknüpfung …", "App shortcut …"), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    if (open) SecureWhileHiddenShown()
    if (open) Box(Modifier.padding(horizontal = 12.dp)) { ShortcutList(onPick, Modifier.heightIn(max = 320.dp)) }
}

@Composable
private fun AppPick(onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp, horizontal = 12.dp)) {
        Text(t("App öffnen …", "Open app …"), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    if (open) SecureWhileHiddenShown()
    if (open) Column(Modifier.heightIn(max = 320.dp)) {
        LazyColumn {
            // Nach dem angezeigten (auch eigenen) Namen sortiert, wie in den anderen Auswahllisten
            items(pickableApps().sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) }), key = { it.key }) { a ->
                Text(Apps.label(a), color = c.onSurface, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(a.key) }.padding(vertical = 9.dp, horizontal = 12.dp))
            }
        }
    }
}

@Composable
private fun BadgesPage(tick: Int) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    // null = wird noch gelesen (im Hintergrund): dann weder „erlaubt“ noch der Hinweis auf eingeschränkte Einstellungen
    val allowed = androidx.compose.runtime.produceState(Seen.access?.get(1), tick) { value = withContext(Dispatchers.IO) { Badges.allowed(ctx) } }.value
    // Vorschau der Marke, wie gerade eingestellt
    if (s.badges != "off") Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(110.dp).clip(RoundedCornerShape(24.dp)).background(Wall), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            for ((col, n) in listOf(0xFF2FA36B to 3, 0xFF4F8CFF to 12, 0xFFE5484D to 1)) Box(Modifier.size(56.dp)) {
                Box(Modifier.fillMaxSize().padding(3.dp).clip(iconShape(56.dp)).background(Color(col)))
                Badge(n, Color(col), 56.dp)
            }
        }
    }
    Group(t("Anzeige", "Display")) {
        Choice(t("Art", "Style"), s.badges, listOf("off" to t("Aus", "Off"), "dot" to t("Punkt", "Dot"), "count" to t("Zahl", "Number"))) { v -> set { it.copy(badges = v) } }
        if (s.badges != "off") {
            Choice(t("Füllung", "Fill"), s.badgeStyle, BADGE_STYLE_NAMES) { v -> set { it.copy(badgeStyle = v) } }
            Choice(t("Form", "Shape"), s.badgeShape, BADGE_SHAPE_NAMES) { v -> set { it.copy(badgeShape = v) } }
            Choice(t("Farbe", "Colour"), s.badgeColor, BADGE_COLOR_NAMES) { v -> set { it.copy(badgeColor = v) } }
            Choice(t("Position", "Position"), s.badgePos, BADGE_POS_NAMES) { v -> set { it.copy(badgePos = v) } }
            Choice(t("Lage am Rand", "Edge"), s.badgeEdge, BADGE_EDGE_NAMES) { v -> set { it.copy(badgeEdge = v) } }
            Steps(t("Größe", "Size"), s.badgeSize, 60..160, 10, { "$it %" }) { v -> set { it.copy(badgeSize = v) } }
            // „Umriss“ ist selbst schon ein Rand
            if (s.badgeStyle != "outline") Toggle(t("Rand", "Ring"), t("Feiner Rand um die Marke", "Thin ring around the dot"), s.badgeRing) { v -> set { it.copy(badgeRing = v) } }
        }
    }
    if (s.badges != "off") Group(t("Wo", "Where")) {
        if (s.dock) Toggle(t("Im Dock", "In the dock"), value = s.badgeDock) { v -> set { it.copy(badgeDock = v) } }
        Toggle(t("In der App-Übersicht", "In the drawer"), value = s.badgeDrawer) { v -> set { it.copy(badgeDrawer = v) } }
        Toggle(t("An Ordnern", "On folders"), t("Summe der Apps im Ordner", "Sum of the apps inside"), s.badgeFolders) { v -> set { it.copy(badgeFolders = v) } }
    }
    if (s.badges != "off" && allowed != null) Group(t("Zugriff", "Access")) {
        if (allowed == true) Note(if (Badges.connected.value) t("Erlaubt und verbunden.", "Allowed and connected.") else t("Erlaubt, verbindet gerade …", "Allowed, connecting …"))
        else if (allowed == false) Nav(Ic.Bell, t("Zugriff auf Benachrichtigungen erlauben", "Allow notification access"), t("Nötig für die Marken", "Needed for the dots")) { Actions.openNotificationAccess(ctx) }
    }
    if (s.badges != "off" && allowed == false) RestrictedHint()
    Note(t(
        "Gimbo Home zählt, welche Apps Meldungen haben, und zeigt Titel und Text der letzten im Menü des Symbols. Beides bleibt im Arbeitsspeicher, nichts wird gespeichert oder gesendet. Was eine App in den System-Einstellungen ohne „App-Symbol-Marke“ eingestellt hat, zählt nicht mit, ebenso laufende Dienste wie Musik oder Navigation.",
        "Gimbo Home counts which apps have notifications and shows the title and text of the latest ones in the icon's menu. Both stay in memory, nothing is stored or sent. Channels set to hide the app icon badge in system settings don't count, nor do ongoing services like music or navigation.",
    ))
}

@Composable
private fun LookPage() {
    val s = Store.settings.value
    Group {
        Choice(t("Design", "Theme"), s.theme, listOf("system" to themeLabel("system"), "light" to themeLabel("light"), "dark" to themeLabel("dark"))) { v -> set { it.copy(theme = v) } }
    }
    Note(t("Gilt für die App-Übersicht, Menüs und Einstellungen. Der Startbildschirm zeigt dein Hintergrundbild.", "Applies to the drawer, menus and settings. The home screen shows your wallpaper."))
}

/** Zuletzt im Hintergrund gelesene Systemstände: Anfangswert beim nächsten Öffnen, damit nichts springt. */
private object Seen {
    @Volatile var home: Boolean? = null
    @Volatile var access: BooleanArray? = null
    @Volatile var secure: Boolean? = null
}

@Composable
private fun AccessPage(tick: Int) {
    val ctx = LocalContext.current
    val setHome = rememberSetHome()
    // Systemabfragen im Hintergrund; bei der Rückkehr bleibt der alte Stand sichtbar, bis der neue da ist
    // Ohne bekannten Stand nichts zeigen statt kurz „An“; danach bleibt der letzte Stand bis zum neuen stehen
    val got = androidx.compose.runtime.produceState(Seen.access, tick) {
        value = withContext(Dispatchers.IO) { booleanArrayOf(Actions.isDefaultHome(ctx), Badges.allowed(ctx), Actions.accessibilityOn(ctx), Actions.ignoresBattery(ctx)) }.also { Seen.access = it; Seen.home = it[0] }
    }.value ?: return
    val home = got[0]; val badges = got[1]; val access = got[2]; val battery = got[3]
    var notify by remember(tick) { mutableStateOf(Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    val asked = remember { longArrayOf(0L) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notify = ok
        // Zweimal abgelehnt: Android fragt nicht mehr und antwortet sofort; dann die Benachrichtigungs-Einstellungen der App
        if (!ok && System.currentTimeMillis() - asked[0] < 700) Actions.open(ctx, Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    Group(t("Nötig", "Required")) {
        Status(t("Standard-Startbildschirm", "Default home app"), t("Damit die Home-Taste hierher führt", "So the home button leads here"), home) {
            setHome()
        }
        Nav(Ic.Home, t("Standard-Launcher wechseln", "Change default launcher"), t("Startbildschirm-Auswahl von Android öffnen", "Open Android's home app picker")) { Actions.switchHome(ctx) }
    }
    Group(t("Für Extras", "For extras")) {
        Status(t("Benachrichtigungszugriff", "Notification access"), t("Für die Marken an den Symbolen", "For the dots on icons"), badges) { Actions.openNotificationAccess(ctx) }
        Status(t("Bedienungshilfe", "Accessibility"), t("Für Gesten, Knöpfe und Aktions-Symbole: Sperren, Letzte Apps, Screenshot, Ein/Aus-Menü, geteilter Bildschirm", "For gestures, buttons and action icons: lock, recent apps, screenshot, power menu, split screen"), access) { Actions.openAccessibility(ctx) }
        if (Build.VERSION.SDK_INT >= 33) Status(t("Benachrichtigungen", "Notifications"), t("Für den Hinweis auf Updates", "For update notices"), notify) { asked[0] = System.currentTimeMillis(); ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }
    if (!badges || !access) RestrictedHint()
    if (Actions.strictMaker) Group(t("Für deinen Hersteller", "For your device maker")) {
        Status(t("Akku-Optimierung aus", "Battery optimization off"), t("Hält die Marken zuverlässig, kostet praktisch keinen Akku: Gimbo Home arbeitet nur, wenn eine Meldung kommt", "Keeps the dots reliable at practically no battery cost: Gimbo Home only works when a notification arrives"), battery) { Actions.askBattery(ctx) }
        Nav(Ic.Battery, t("Autostart erlauben", "Allow autostart"), t("Manche Hersteller beenden sonst den Markendienst", "Some makers otherwise stop the dot service")) { Actions.openAutostart(ctx) }
    }
    Note(t(
        "Gimbo Home läuft im Hintergrund nur über die Dienste, die du oben einschaltest (Marken, Bedienungshilfe); sie arbeiten nur bei neuen Benachrichtigungen bzw. deinen Gesten. Ins Internet geht nur die Update-Prüfung bei GitHub (alle 3 Stunden beim Öffnen, abschaltbar).",
        "Gimbo Home only runs in the background through the services you turn on above (dots, accessibility); they only work on new notifications or your gestures. The internet is used only for the update check on GitHub (every 3 hours when opened, can be turned off).",
    ))
}

/** Rollen-Abfrage braucht startActivityForResult (mit NEW_TASK schließt sie sofort); nach zweimaligem Ablehnen zeigt Android sie nicht mehr. */
@Composable
internal fun rememberSetHome(then: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val started = remember { longArrayOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Nur wenn Android die Abfrage gar nicht gezeigt hat (kommt sofort zurück); wer bewusst ablehnt, bleibt hier.
        if (Build.VERSION.SDK_INT >= 29 && !Actions.isDefaultHome(ctx) && System.currentTimeMillis() - started[0] < 700) Actions.switchHome(ctx)
        then()
    }
    // Ohne passende Systemseite (manche Geräte mit Android 8/9): die Rückfallkette über Standard-Apps und Einstellungen
    return { started[0] = System.currentTimeMillis(); runCatching { launcher.launch(Actions.homeRoleIntent(ctx)) }.onFailure { Actions.switchHome(ctx) } }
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
    var pending by BackupHold.pending
    // Bilder aus der geladenen Datei (schon geprüft), werden erst beim Übernehmen geschrieben
    var pendingImages by BackupHold.pendingImages
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var list by remember { mutableStateOf(emptyList<File>()) }
    LaunchedEffect(Unit) { list = withContext(Dispatchers.IO) { Store.autoBackups() } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val s0 = Store.settings.value
        val l0 = Store.items.value
        // Bilder lesen und in einen Cloud-Ordner schreiben kann dauern: nicht auf dem Hauptthread; die Meldung kommt auch nach Drehen oder Zurück
        RestoreScope.launch {
            var left = 0
            val ok = withContext(Dispatchers.IO) {
                runCatching { val b = Store.backupBytes(s0, l0, images = true); left = b.imagesLeft; ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(b.bytes) } }.isSuccess
            }
            Apps.toast(ctx, when {
                !ok -> t("Speichern fehlgeschlagen", "Saving failed")
                left > 0 -> t("Gesichert, ohne ${amount(left, "Symbol-Bild", "Symbol-Bilder")} (zu groß oder fehlen)", "Saved, without ${amount(left, "icon image", "icon images")} (too large or missing)")
                else -> t("Gesichert", "Saved")
            })
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // Lesen läuft unabhängig von der Seite: Drehen währenddessen verliert die gewählte Datei nicht
        val g = BackupHold.gen
        RestoreScope.launch {
            // Höchstens 8 MB lesen (Vertrauensgrenze: fremde Datei; mit eigenen Symbol-Bildern), im Hintergrund prüfen
            val got = withContext(Dispatchers.IO) {
                val text = runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(64 * 1024)
                        while (out.size() <= Store.MAX_FILE) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                        out.toString(Charsets.UTF_8.name())
                    }
                }
                text.map { b -> Store.parseBackup(b)?.let { Triple(it, Store.imagesFrom(b), Store.appsFrom(b)) } }
            }
            if (g != BackupHold.gen) return@launch
            // Nicht lesbar (etwa aus der Cloud ohne Netz) ist etwas anderes als ungültig: die Sicherung kann heil sein
            val data = got.getOrNull()
            pendingImages = data?.second ?: emptyMap()
            BackupHold.apps = data?.third ?: emptySet()
            pending = data?.first ?: run { Apps.toast(ctx, if (got.isFailure) unreadable() else t("Keine gültige Gimbo-Home-Sicherung", "Not a valid Gimbo Home backup")); null }
        }
    }
    // Umzug aus einem anderen Launcher: gelesen im Hintergrund, übernommen erst nach Rückfrage
    var foreign by BackupHold.foreign
    var reading by BackupHold.reading
    // Die Rückfrage verrät, welche Apps installiert sind, und legt sie auf den Startbildschirm: bei geschützter Liste erst nach dem
    // Lesen entsperren (die Dateiauswahl sperrt wieder, eine Abfrage davor hielte nicht bis zur Rückfrage)
    // Abgebrochen: die Datei vergessen, sonst stünde die Rückfrage nach einem späteren Entsperren plötzlich da. Nicht beim Drehen,
    // dort bricht Android die Abfrage der alten Oberfläche ab und die neue fragt gleich wieder
    val turning = { (ctx as? android.app.Activity)?.let { it.isChangingConfigurations || it.isDestroyed } == true }
    val front = { (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) != false }
    val unlockImport = rememberUnlock(onCancel = {
        // Auch wer die App während der Abfrage verlässt, gilt für Android als „abgebrochen“, und das kommt oft noch vor onPause an:
        // kurz warten. Dann im Hintergrund: Datei behalten und bei der Rückkehr wieder fragen
        if (!turning()) scope.launch {
            kotlinx.coroutines.delay(600)
            if (!turning() && !Guard.unlocked && foreign != null) { if (front()) foreign = null else BackupHold.relock = true }
        }
    }) { }
    // Aus der Oberfläche fragen, nicht aus dem Lesevorgang: der überdauert ein Drehen und hielte die Abfrage der alten Oberfläche fest
    LaunchedEffect(foreign, BackupHold.again.intValue) {
        // Erst im Vordergrund: im Hintergrund bricht Android die Abfrage gleich wieder ab
        if (foreign != null && Store.settings.value.protectHidden && !Guard.unlocked) { if (front()) unlockImport() else BackupHold.relock = true }
    }
    val other = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        // Dieselbe Datei noch einmal: das gleiche Ergebnis löste sonst keine neue Rückfrage aus
        foreign = null
        reading = true
        val g = BackupHold.gen
        RestoreScope.launch {
            val got = withContext(Dispatchers.IO) { runCatching { LauncherImport.read(ctx, uri) } }
            if (g != BackupHold.gen) return@launch
            reading = false
            foreign = got.getOrNull() ?: run {
                Apps.toast(ctx, if (got.isFailure) unreadable() else t("Kein Startbildschirm in der Datei gefunden", "No home screen found in the file")); null
            }
        }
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
        Store.folderPicked()
    }
    // Die Datei enthält die Liste ausgeblendeter Apps: bei geschützter Liste erst entsperren, wie beim Laden
    val save = rememberUnlock { opening(ctx) { export.launch("Gimbo-Home-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(Date()) + ".json") } }
    Group(t("Von Hand", "Manual")) {
        Nav(Ic.Upload, t("Sicherung speichern", "Save backup"), t("Startbildschirm, alle Einstellungen, eigene Symbole und die Liste deiner Apps in eine Datei", "Home screen, all settings, custom icons and your app list to a file")) {
            if (Store.settings.value.protectHidden) save() else opening(ctx) { export.launch("Gimbo-Home-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(Date()) + ".json") }
        }
        Nav(Ic.Download, t("Sicherung laden", "Load backup"), t("Ersetzt Startbildschirm und Einstellungen", "Replaces home screen and settings")) {
            opening(ctx) { import.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
    }
    Group(t("Umzug", "Move over")) {
        Nav(Ic.Home, t("Aus anderem Launcher übernehmen", "Import from another launcher"),
            if (reading) t("Wird gelesen …", "Reading …")
            else t("Sicherung oder Layout-Export eines anderen Launchers", "Backup or layout export from another launcher")) {
            if (!reading) opening(ctx) { other.launch(arrayOf("*/*")) }
        }
    }
    // Gesperrt (noch nicht entsperrt oder inzwischen verlassen) keine Rückfrage: weder die Zahlen noch „Übernehmen“ ohne Entsperren
    if (!Store.settings.value.protectHidden || Guard.unlocked) foreign?.let { r ->
        GimboDialog(
            onDismissRequest = { foreign = null },
            title = { Text(t("Startbildschirm übernehmen?", "Import home screen?")) },
            text = { Text(t(
                "Gefunden: ${amount(r.apps, "App", "Apps")}, ${r.folders} Ordner, ${amount(r.widgets, "Widget", "Widgets")}, ${amount(r.shortcuts, "Verknüpfung", "Verknüpfungen")}" +
                    (if (r.skipped > 0) ", ${r.skipped} übersprungen (App fehlt hier oder alte Verknüpfungsart)" else "") +
                    ".\n\nStartbildschirm und Dock werden ersetzt, Raster ${r.cols} × ${r.rows}${if (r.subgrid) " (fein)" else ""}. Deine übrigen Einstellungen bleiben. Widgets verbinden sich neu, wo Android es erlaubt; sonst zeigen sie „Widget einrichten“. Vorher wird der jetzige Stand gesichert.",
                "Found: ${amount(r.apps, "app", "apps")}, ${amount(r.folders, "folder", "folders")}, ${amount(r.widgets, "widget", "widgets")}, ${amount(r.shortcuts, "shortcut", "shortcuts")}" +
                    (if (r.skipped > 0) ", ${r.skipped} skipped (app missing here or old shortcut type)" else "") +
                    ".\n\nHome screen and dock will be replaced, grid ${r.cols} × ${r.rows}${if (r.subgrid) " (fine)" else ""}. Your other settings stay. Widgets reconnect where Android allows; otherwise they show “Set up widget”. The current state is backed up first.",
            )) },
            confirmButton = { DialogButton(t("Übernehmen", "Import"), onClick = {
                foreign = null
                // Wie beim Laden: wird die Seite währenddessen neu aufgebaut, läuft der Umzug trotzdem zu Ende
                RestoreScope.launch {
                    if (!withContext(Dispatchers.IO) { Store.snapshot("import") }) {
                        Apps.toast(ctx, t("Jetziger Stand ließ sich nicht sichern (Speicher voll?): nichts übernommen", "Couldn't back up the current state (storage full?): nothing imported"))
                        return@launch
                    }
                    val cur = Store.settings.value
                    val dockUsed = r.items.any { it.inDock }
                    val pre = Apps.staleRefs()
                    Store.restore(cur.copy(cols = r.cols, rows = r.rows, subgrid = r.subgrid, dock = dockUsed || cur.dock,
                        dockSlots = if (dockUsed) r.dockSlots else cur.dockSlots, dockRows = if (dockUsed) 1 else cur.dockRows,
                        // Übernommen zählt als eingerichtet (keine Grundausstattung darüber); die Begrüßung mit den Rechten kommt trotzdem
                        dockPages = if (dockUsed) 1 else cur.dockPages, seeded = true,
                        // Seiten gehören zum ersetzten Startbildschirm: sonst blieben alte leere Seiten und die Startseite zeigte auf eine davon
                        pages = Layout.pages(r.items).coerceIn(1, Settings.MAX_PAGES), homePage = 0) to r.items, onboarded = cur.onboarded)
                    Apps.reconcile(pre); Widgets.rebind(); Widgets.cleanup()
                    pinNow()
                    list = withContext(Dispatchers.IO) { Store.autoBackups() }
                    Apps.toast(ctx, t("Übernommen", "Imported"))
                }
            }) },
            dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { foreign = null }) },
        )
    }
    // Die Ordner-Sicherung enthält die Liste ausgeblendeter Apps wie „Sicherung speichern“: bei geschützter Liste erst entsperren
    val pickFolder = rememberUnlock { opening(ctx) { folder.launch(null) } }
    Group(t("Automatisch", "Automatic")) {
        Toggle(t("Tägliche Sicherung", "Daily backup"), t("Hebt den Stand der letzten 7 Tage auf", "Keeps the state of the last 7 days"), s.autoBackup) { v -> set { it.copy(autoBackup = v) } }
        if (s.autoBackup) {
            Nav(Ic.Folder, t("Zusätzlich in einen Ordner", "Also to a folder"),
                if (s.backupFolder.isEmpty()) t("Übersteht auch eine Neuinstallation", "Survives a reinstall too")
                else Uri.parse(s.backupFolder).lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: t("Ordner gewählt", "Folder chosen")) {
                if (s.protectHidden) pickFolder() else opening(ctx) { folder.launch(null) }
            }
            Store.folderError.value?.let { Note(t("Ordner nicht beschreibbar: $it", "Folder not writable: $it")) }
            Store.folderImagesLeft.intValue.takeIf { it > 0 && s.backupFolder.isNotEmpty() }?.let {
                Note(t("Letzte Sicherung im Ordner ohne ${amount(it, "Symbol-Bild", "Symbol-Bilder")} (zu groß oder fehlen)", "Last folder backup without ${amount(it, "icon image", "icon images")} (too large or missing)"))
            }
            if (s.backupFolder.isNotEmpty()) Nav(Ic.Close, t("Ordner nicht mehr benutzen", "Stop using the folder")) {
                runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(s.backupFolder), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                set { it.copy(backupFolder = "") }
            }
        }
    }
    // Löschen: eine einzelne oder alle Sicherungen, jeweils erst nach Rückfrage
    var remove by remember { mutableStateOf<List<File>?>(null) }
    if (list.isNotEmpty()) Group(t("Zurück zu einem Stand", "Restore a state")) {
        for (f in list) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Nav(Ic.History, day(f),
                    if (f.name.endsWith("-import.json")) t("Stand vor der Übernahme aus einem anderen Launcher", "State before importing from another launcher")
                    else if (f.name.endsWith("-load.json")) t("Stand vor dem Laden einer Sicherung", "State before loading a backup")
                    else t("Stand vor den Änderungen dieses Tages", "State before that day's changes")) {
                    // Bis 8 MB: im Hintergrund lesen und prüfen; inzwischen geschlossen: verwerfen, sonst stünde die Rückfrage beim nächsten Öffnen da
                    val g = BackupHold.gen
                    RestoreScope.launch {
                        val got = withContext(Dispatchers.IO) { Store.readBackup(f)?.let { b -> Store.parseBackup(b)?.let { it to Store.appsFrom(b) } } }
                        if (g != BackupHold.gen) return@launch
                        pendingImages = emptyMap()
                        BackupHold.apps = got?.second ?: emptySet()
                        pending = got?.first ?: run { Apps.toast(ctx, t("Stand ließ sich nicht lesen", "Couldn't read this state")); null }
                    }
                }
            }
            IconButton(onClick = { remove = listOf(f) }, modifier = Modifier.padding(end = 6.dp)) {
                Icon(Ic.Trash, t("Löschen", "Delete"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (list.size > 1) Nav(Ic.Trash, t("Alle Stände löschen", "Delete all states"), t("${list.size} Sicherungen dieses Geräts", "${list.size} backups on this device")) { remove = list }
    }
    remove?.let { files ->
        GimboDialog(
            onDismissRequest = { remove = null },
            title = { Text(if (files.size == 1) t("Stand löschen?", "Delete state?") else t("Alle ${files.size} Stände löschen?", "Delete all ${files.size} states?")) },
            text = { Text(if (files.size == 1) t("„${day(files[0])}“ wird endgültig gelöscht.", "“${day(files[0])}” will be deleted for good.")
                else t("Alle automatischen Sicherungen auf diesem Gerät werden endgültig gelöscht. Dein Startbildschirm bleibt, wie er ist.", "All automatic backups on this device will be deleted for good. Your home screen stays as it is.")) },
            confirmButton = { DialogButton(t("Löschen", "Delete"), onClick = {
                remove = null
                RestoreScope.launch {
                    val (failed, left) = withContext(Dispatchers.IO) { files.count { !Store.deleteBackup(it) } to Store.autoBackups() }
                    // Widgets gelöschter Stände nicht länger bei Android verbunden halten
                    Widgets.cleanup()
                    list = left
                    if (failed > 0) Apps.toast(ctx, t("Nicht alles ließ sich löschen", "Some could not be deleted"))
                }
            }) },
            dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { remove = null }) },
        )
    }
    // Übernehmen ersetzt auch die ausgeblendeten Apps und ihren Schutz: bei geschützter Liste erst entsperren
    val restoreNow: () -> Unit = {
        val known = RestoreHold.apps
        val (data, images) = RestoreHold.take()
        // Eigener Rahmen: wird die Seite währenddessen neu aufgebaut (Drehen beim Entsperren), läuft das Laden trotzdem
        if (data != null) RestoreScope.launch {
            // Vorher den jetzigen Stand aufheben: ein Fehlgriff lässt sich so zurücknehmen; geht das nicht, wird nichts ersetzt
            var lost = 0
            val saved = withContext(Dispatchers.IO) { Store.snapshot("load").also { if (it) lost = Store.restoreImages(images) } }
            if (!saved) { Apps.toast(ctx, t("Jetziger Stand ließ sich nicht sichern (Speicher voll?): nichts übernommen", "Couldn't back up the current state (storage full?): nothing restored")); return@launch }
            val pre = Apps.staleRefs()
            // Auf einem frischen Gerät kommt die Begrüßung mit den Rechten trotzdem
            Store.restore(adoptUsers(data, Apps.serial(Apps.myUser), Spaces.others().map(Apps::serial)), onboarded = Store.settings.value.onboarded); Apps.reconcile(pre); Apps.markRestored(known); Widgets.rebind(); Widgets.cleanup(); Icons.clear(); Badges.refresh()
            pinNow()
            list = withContext(Dispatchers.IO) { Store.autoBackups() }
            Apps.toast(ctx, if (lost == 0) t("Übernommen", "Restored")
                else if (lost == 1) t("Übernommen, 1 eigenes Bild ließ sich nicht speichern (Speicher voll?)", "Restored, 1 custom image couldn't be saved (storage full?)")
                else t("Übernommen, $lost eigene Bilder ließen sich nicht speichern (Speicher voll?)", "Restored, $lost custom images couldn't be saved (storage full?)"))
        }
    }
    // Abgebrochen: die schon gelesene Sicherung samt Bildern nicht bis zum nächsten Mal im Speicher halten
    // Beim Drehen bricht Android die Abfrage selbst ab: dann steht die Rückfrage in der neuen Oberfläche wieder da
    val unlockRestore = rememberUnlock(onCancel = {
        val (data, images) = RestoreHold.take()
        if (data != null && turning()) { pendingImages = images; pending = data; BackupHold.apps = RestoreHold.apps }
    }, onOk = restoreNow)
    pending?.let { data ->
        GimboDialog(
            // Auch die Bilder loslassen: sie blieben sonst im Speicher, solange die Einstellungen offen sind
            onDismissRequest = { pending = null; pendingImages = emptyMap() },
            title = { Text(t("Sicherung übernehmen?", "Restore backup?")) },
            text = { Text(t("Startbildschirm und Einstellungen werden ersetzt (${amount(data.second.size, "Eintrag", "Einträge")}). Widgets verbinden sich neu, wo Android es erlaubt; sonst zeigen sie „Widget einrichten“.",
                "Home screen and settings will be replaced (${amount(data.second.size, "item", "items")}). Widgets reconnect where Android allows; otherwise they show “Set up widget”.")) },
            confirmButton = { DialogButton(t("Übernehmen", "Restore"), onClick = {
                pending = null
                RestoreHold.data = data; RestoreHold.images = pendingImages; RestoreHold.apps = BackupHold.apps
                pendingImages = emptyMap()
                if (Store.settings.value.protectHidden) unlockRestore() else restoreNow()
            }) },
            dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { pending = null; pendingImages = emptyMap() }) },
        )
    }
}

private fun day(f: File): String = runCatching {
    val name = f.name.removePrefix("auto-").removeSuffix(".json")
    if (Store.isSnapshot(f.name)) {
        val d = java.text.SimpleDateFormat("yyyy-MM-dd-HHmmss", java.util.Locale.ROOT).parse(name.take(17))!!
        DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT).format(d)
    } else DateFormat.getDateInstance(DateFormat.FULL).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(name)!!)
}.getOrDefault(f.name)

@Composable
private fun AboutPage(go: (String) -> Unit, tick: Int, isHome: Boolean?) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val uri = LocalUriHandler.current
    val c = MaterialTheme.colorScheme
    val state = Updater.state
    // Mit abgeschalteter Prüfung nicht von selbst bei GitHub fragen; „Jetzt prüfen“ bleibt
    // Auch gleich nach dem Einschalten der Prüfung (sonst stünde „Suche nach Updates …“, ohne dass gesucht wird)
    LaunchedEffect(s.updates) { if (Updater.state == UpdateState.Idle && s.updates) thread { Updater.check(ctx) } }
    val info = (state as? UpdateState.Available)?.info
    val busy = state == UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing
    Group {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gimbo Home ${BuildConfig.VERSION_NAME}", color = c.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                val (badge, tone) = when {
                    state is UpdateState.Failed -> t("Fehler", "Failed") to c.error
                    info != null -> t("Update ${info.version}", "Update ${info.version}") to c.primary
                    state == UpdateState.UpToDate -> t("Aktuell", "Up to date") to c.onSurfaceVariant
                    else -> null to c.onSurfaceVariant
                }
                if (badge != null) Text(badge, color = tone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(tone.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
            }
            Text(
                when (state) {
                    UpdateState.Idle -> if (Store.settings.value.updates) t("Suche nach Updates …", "Checking for updates …") else t("Automatische Prüfung ist aus.", "Automatic checking is off.")
                    UpdateState.Checking -> t("Suche nach Updates …", "Checking for updates …")
                    UpdateState.UpToDate -> t("Du hast die neueste Version.", "You have the latest version.")
                    is UpdateState.Available -> t("Version ${state.info.version} ist da.", "Version ${state.info.version} is available.")
                    is UpdateState.Downloading -> t("Lädt … ${(state.progress * 100).toInt()} %", "Downloading … ${(state.progress * 100).toInt()} %")
                    is UpdateState.Installing -> t("Wird installiert …", "Installing …")
                    is UpdateState.Failed -> state.message
                },
                color = if (state is UpdateState.Failed) c.error else c.onSurface, fontSize = 14.sp,
            )
            val checked = remember(state) { ctx.getSharedPreferences("home", Context.MODE_PRIVATE).getLong("updateChecked", 0) }
            if (checked > 0) Text(t("Zuletzt geprüft: ", "Last checked: ") + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(java.util.Date(checked)),
                color = c.onSurfaceVariant, fontSize = 12.sp)
            when (state) {
                is UpdateState.Downloading -> LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth(), color = Accent)
                UpdateState.Checking, is UpdateState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                else -> Unit
            }
            info?.notes?.takeIf { it.isNotEmpty() }?.let { notes ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.primary.copy(alpha = 0.08f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (n in notes) Text("✓  $n", color = c.onSurface, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
            if (info != null) AirButton(t("Installieren", "Install"), Modifier.fillMaxWidth().padding(top = 4.dp)) { if (!busy) thread { Updater.install(ctx) } }
            else if (state is UpdateState.Failed) AirButton(t("Nochmal versuchen", "Try again"), Modifier.fillMaxWidth().padding(top = 4.dp), primary = false) {
                thread { if (state.info != null) Updater.install(ctx) else Updater.check(ctx) }
            }
            else if (!busy) AirButton(t("Jetzt prüfen", "Check now"), Modifier.fillMaxWidth().padding(top = 4.dp), primary = false) { thread { Updater.check(ctx) } }
        }
    }
    Group {
        Toggle(t("Automatisch nach Updates suchen", "Check for updates automatically"), t("Höchstens alle 3 Stunden, nur bei GitHub", "At most every 3 hours, only on GitHub"), s.updates) { v -> set { it.copy(updates = v) } }
    }
    Group(t("Standard-Launcher", "Default launcher")) {
        // Immer da, auch wenn Gimbo Home schon Standard ist: zum Zurück- oder Weiterwechseln
        // "" = wird noch gelesen
        val current = androidx.compose.runtime.produceState<String?>(if (isHome != null) "Gimbo Home" else "", tick) {
            value = if (isHome != null) "Gimbo Home" else withContext(Dispatchers.IO) { Actions.homeName(ctx) }
        }.value
        Nav(Ic.Home, t("Standard-Launcher wechseln", "Change default launcher"),
            when (current) { "" -> null; null -> t("Keiner festgelegt", "None set"); else -> t("Jetzt: $current", "Now: $current") }) { Actions.switchHome(ctx) }
    }
    WhatsNew()
    Group {
        Nav(Ic.History, t("Alle Änderungen auf GitHub", "All changes on GitHub")) {
            opening(ctx) { uri.openUri("https://github.com/Hiarni/Gimbo-Home/blob/main/" + t("CHANGELOG.md", "CHANGELOG.en.md")) }
        }
        Nav(Ic.Code, "GitHub", "github.com/Hiarni/Gimbo-Home") { opening(ctx) { uri.openUri("https://github.com/Hiarni/Gimbo-Home") } }
        Nav(Ic.Info, title("licenses"), "GPL-3.0 · Apache-2.0") { go("licenses") }
    }
    Note(t("Updates sind mit dem Gimbo-Schlüssel signiert; ohne gültige Signatur installiert Gimbo Home nichts. Gefragt wird nur GitHub, ohne Konto und ohne Daten über dich.",
        "Updates are signed with the Gimbo key; without a valid signature Gimbo Home installs nothing. Only GitHub is asked, without an account or data about you."))
}

/** Lizenztexte sind auf 80 Zeichen umbrochen: Absätze zu einer Zeile zusammenziehen (Folgezeilen sind oft weniger eingerückt), Überschriften und Aufzählungen behalten ihre Zeile. */
internal fun reflowLicense(text: String): String {
    val marker = Regex("""^(\d+\.|\(?[a-z0-9]{1,3}\)|[-*=]).*""")
    val out = mutableListOf<StringBuilder>()
    var previous = ""
    for (raw in text.replace("\r\n", "\n").trimEnd().lines()) {
        val content = raw.trim()
        if (content.isEmpty()) out += StringBuilder()
        else if (out.isNotEmpty() && out.last().isNotEmpty() && previous.length >= 45 && !marker.matches(content)) out.last().append(' ').append(content)
        else out += StringBuilder(content)
        previous = raw.trimEnd()
    }
    return out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
}

/** Lizenz der App und der mitgelieferten Bibliotheken; die vollen Texte erst beim Aufklappen laden. */
@Composable
private fun LicensesPage() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf<String?>(null) }
    Note(t("Gimbo Home ist freie Software unter der GNU General Public License 3.0: Du darfst es nutzen, ändern und weitergeben, veränderte Fassungen aber nur mit Quellcode unter derselben Lizenz. Ohne Gewähr. Versionen bis 1.3.0 stehen unter MIT.",
        "Gimbo Home is free software under the GNU General Public License 3.0: you may use, change and share it, but modified versions only with source code under the same license. No warranty. Versions up to 1.3.0 are under MIT."))
    Group(t("Enthaltene Bibliotheken", "Included libraries")) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((name, by) in listOf(
                "AndroidX Activity, Core, Lifecycle" to "The Android Open Source Project",
                "Jetpack Compose (UI, Foundation, Material 3, Material Icons)" to "The Android Open Source Project",
                t("Kotlin-Standardbibliothek, kotlinx.coroutines", "Kotlin standard library, kotlinx.coroutines") to "JetBrains s.r.o.",
            )) Column {
                Text(name, color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Apache-2.0 · © $by", color = c.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
    Group(t("Lizenztexte", "License texts")) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            for ((file, name) in listOf("GPL-3.0.txt" to "GNU General Public License 3.0", "Apache-2.0.txt" to "Apache License 2.0")) {
                Fold(name, null, open == file) { open = if (open == file) null else file }
                if (open == file) {
                    val text = remember(file) { runCatching { reflowLicense(ctx.assets.open("licenses/$file").bufferedReader().use { it.readText() }) }.getOrDefault("") }
                    SelectionContainer { Text(text, color = c.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) }
                }
            }
        }
    }
}

/** Was ist neu: die installierte Version offen, ihre Fehlerbehebungen und frühere Versionen zum Aufklappen. */
@Composable
private fun WhatsNew() {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val log = androidx.compose.runtime.produceState<List<ChangelogEntry>?>(null) { value = withContext(Dispatchers.IO) { Changelog.load(ctx) } }.value ?: return
    val current = log.firstOrNull { it.version == BuildConfig.VERSION_NAME } ?: log.firstOrNull() ?: return
    val earlier = log.filter { it !== current }
    var fixes by remember { mutableStateOf(false) }
    var older by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(emptySet<String>()) }
    Group(t("Was ist neu · ${current.version}", "What's new · ${current.version}")) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (p in current.points) Text("✓  $p", color = c.onSurface, fontSize = 14.sp, lineHeight = 19.sp)
            }
            if (current.fixes.isNotEmpty()) {
                Fold(if (current.fixes.size == 1) t("1 Fehlerbehebung", "1 bug fix") else t("${current.fixes.size} Fehlerbehebungen", "${current.fixes.size} bug fixes"), null, fixes) { fixes = !fixes }
                // Ein Text für die ganze Liste: bei Hunderten Zeilen sonst Hunderte Textfelder auf einmal
                if (fixes) Text(current.fixes.joinToString("\n") { "•  $it" }, color = c.onSurfaceVariant, fontSize = 13.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(start = 32.dp, end = 8.dp, bottom = 6.dp))
            }
            if (earlier.isNotEmpty()) {
                HorizontalDivider(color = c.outlineVariant, modifier = Modifier.padding(vertical = 6.dp))
                Fold(t("Frühere Versionen", "Earlier versions"), "${earlier.size}", older) { older = !older }
                if (older) for (e in earlier) {
                    val on = e.version in open
                    Fold(e.version, if (on) null else e.points.firstOrNull() ?: e.fixes.firstOrNull(), on, indent = 18.dp) { open = if (on) open - e.version else open + e.version }
                    if (on) Column(Modifier.padding(start = 50.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (p in e.points) Text("✓  $p", color = c.onSurface, fontSize = 13.sp, lineHeight = 18.sp)
                        if (e.fixes.isNotEmpty()) {
                            Text(if (e.fixes.size == 1) t("1 Fehlerbehebung", "1 bug fix") else t("${e.fixes.size} Fehlerbehebungen", "${e.fixes.size} bug fixes"),
                                color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                            Text(e.fixes.joinToString("\n") { "•  $it" }, color = c.onSurfaceVariant, fontSize = 12.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fold(title: String, extra: String?, on: Boolean, indent: Dp = 0.dp, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(start = indent + 4.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Chevron, null, tint = if (on) c.primary else c.onSurfaceVariant, modifier = Modifier.size(18.dp).rotate(if (on) 90f else 0f))
        Spacer(Modifier.width(10.dp))
        Text(title, color = c.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (extra != null) {
            Spacer(Modifier.width(10.dp))
            Text(extra, color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** Töne von Schwarz-Weiß, gleiche Tupfer wie bei Einfarbig. */
@Composable
private fun BwTones(value: String, onChange: (String) -> Unit) {
    val dark = isDark()
    val names = mapOf("auto" to t("Automatisch", "Automatic"), "black" to t("Schwarz", "Black"), "white" to t("Weiß", "White"),
        "gray" to t("Grau", "Grey"), "light" to t("Hellgrau", "Light grey"))
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (k in Settings.BW_TONES) {
            val (bg, fg) = IconStyle.bw(k, dark)
            Column(Modifier.clip(RoundedCornerShape(14.dp)).selectable(k == value, role = androidx.compose.ui.semantics.Role.RadioButton) { onChange(k) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(bg))
                        .border(if (k == value) 2.dp else 1.dp, if (k == value) Accent else MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(14.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(fg))) }
                Text(names[k] ?: k, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Farbtupfer wie bei Android: antippen wählt. */
@Composable
private fun MonoColors(value: String, onChange: (String) -> Unit) {
    val dark = isDark()
    val names = mapOf("blue" to t("Blau", "Blue"), "mint" to t("Minze", "Mint"), "violet" to t("Violett", "Violet"),
        "coral" to t("Koralle", "Coral"), "sand" to t("Sand", "Sand"), "slate" to t("Schiefer", "Slate"))
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (k in Settings.MONO_COLORS) {
            val (bg, fg) = IconStyle.mono(k, dark)
            Column(Modifier.clip(RoundedCornerShape(14.dp)).selectable(k == value, role = androidx.compose.ui.semantics.Role.RadioButton) { onChange(k) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(bg))
                        .border(if (k == value) 2.dp else 0.dp, if (k == value) Accent else androidx.compose.ui.graphics.Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(14.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(fg))) }
                Text(names[k] ?: k, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun StyleOption(id: String, title: String, sub: String?, apps: List<AppInfo>, pack: Boolean = false, selected: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val on = selected || Store.settings.value.iconPack == id
    var info by remember(id) { mutableStateOf(sub) }
    if (pack) LaunchedEffect(id) {
        info = withContext(Dispatchers.IO) {
            val n = Icons.packSize(id)
            val all = Store.settings.value.let { s -> Apps.list.value.filter { !(s.protectHidden && it.key in s.hidden) } }
            val fits = if (n == null) 0 else Icons.coverage(id, all)
            if (n == null) t("Lässt sich nicht laden", "Can't be loaded")
            else t("${amount(n, "Symbol", "Symbole")} · passt zu $fits von ${amount(all.size, "App", "Apps")}", "${amount(n, "icon", "icons")} · fits $fits of ${amount(all.size, "app", "apps")}")
        }
    }
    Column(
        Modifier.fillMaxWidth().clickable { set { it.copy(iconPack = id) } }
            .background(if (on) c.primaryContainer.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = c.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                info?.let { Text(it, color = c.onSurfaceVariant, fontSize = 13.sp) }
            }
            if (on) Icon(Ic.Check, t("Gewählt", "Selected"), tint = Accent, modifier = Modifier.size(22.dp))
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (a in apps) PreviewIcon(id, a) }
    }
}

@Composable
internal fun PreviewIcon(style: String, a: AppInfo, size: Dp = 40.dp) {
    val id = IconStyle.onLight(style, LocalOnLight.current)
    val px = (size.value * androidx.compose.ui.platform.LocalDensity.current.density).roundToInt()
    val gen = Icons.generation.intValue
    val dark = isDark()
    val mono = IconStyle.tone(Store.settings.value)
    var icon by remember(id, a.key, mono) { mutableStateOf(Icons.previewCached(id, a.pkg, a.cls, a.serial, px)) }
    LaunchedEffect(id, a.key, gen, dark, mono) { Icons.previewWith(id, a.pkg, a.cls, a.serial, px)?.let { icon = it } }
    IconImage(icon, IconSpec(size, px))
}

private fun unreadable() = t("Die Datei ließ sich nicht lesen. Liegt sie in der Cloud, braucht es Internet.", "Couldn't read the file. If it's in the cloud, you need internet.")
