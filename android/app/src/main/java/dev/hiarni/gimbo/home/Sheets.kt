package dev.hiarni.gimbo.home

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

private val Round = RoundedCornerShape(28.dp)

/** Dialog im Gimbo-Stil: Fläche und Rand wie die Karten, Knöpfe als dezenter Text. */
@Composable
fun GimboDialog(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    /** false, wenn [text] selbst scrollt (Liste, eigener Bildlauf); sonst scrollt der Text, wenn er nicht passt (Handy quer). */
    scroll: Boolean = true,
) {
    val low = isLow()
    // Ein eigenes Fenster fehlt auf den README-Bildern
    if (androidx.compose.ui.platform.LocalInspectionMode.current) { DialogCard(title, text, confirmButton, dismissButton, Modifier.padding(horizontal = 20.dp), scroll); return }
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides lightGround(MaterialTheme.colorScheme.surface)) {
            DialogCard(title, text, confirmButton, dismissButton, Modifier.windowInsetsPadding(WindowInsets.safeBars)
                .padding(horizontal = 20.dp, vertical = if (low) 12.dp else 32.dp), scroll)
        }
    }
}

/** Inhalt von [GimboDialog]; eigene Funktion, damit die README-Bilder ihn ohne Fenster zeichnen. */
@Composable
fun DialogCard(
    title: (@Composable () -> Unit)?,
    text: (@Composable () -> Unit)?,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    scroll: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.widthIn(max = 560.dp).fillMaxWidth().clip(Round).background(c.surface).border(1.dp, c.outlineVariant, Round)
            .padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 12.dp),
    ) {
        if (title != null) {
            ProvideTextStyle(TextStyle(color = c.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)) { title() }
            Spacer(Modifier.height(14.dp))
        }
        if (text != null) Box(Modifier.weight(1f, fill = false).then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(end = 8.dp)) {
            CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant) {
                ProvideTextStyle(TextStyle(fontSize = 15.sp, lineHeight = 21.sp)) { text() }
            }
        }
        // Passen die Knöpfe nicht nebeneinander (große Schrift), kommen sie untereinander statt Buchstabe für Buchstabe umzubrechen
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
            dismissButton?.invoke()
            confirmButton()
        }
    }
}

/** Knopf im Dialog: Hauptaktion in der Akzentfarbe, sonst neutral. */
@Composable
fun DialogButton(text: String, primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Text(
        text, fontSize = 15.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
        color = when { !enabled -> c.onSurfaceVariant.copy(alpha = 0.5f); primary -> c.primary; else -> c.onSurface },
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** Auswahl von unten, schwebend mit Abstand zum Rand. */
@Composable
fun GimboSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    // Manche Systeme (MIUI, HyperOS) melden dem Dialogfenster keine Navigationsleiste: dann gilt der Rand der Seite dahinter
    val outside = WindowInsets.navigationBars.getBottom(density)
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val none = remember { MutableInteractionSource() }
        val bottom = with(density) { (outside - WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0).toDp() }
        Box(Modifier.fillMaxSize().clickable(none, null, onClick = onDismiss), contentAlignment = Alignment.BottomCenter) {
            SheetCard(Modifier.windowInsetsPadding(WindowInsets.safeBars).padding(bottom = bottom).padding(12.dp).clickable(remember { MutableInteractionSource() }, null) { }, content)
        }
    }
}

@Composable
fun SheetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.widthIn(max = 560.dp).fillMaxWidth().clip(Round).background(c.surface).border(1.dp, c.outlineVariant, Round)
            // Querformat, große Schrift: die Knöpfe unten bleiben erreichbar
            .verticalScroll(rememberScrollState()).padding(20.dp),
    ) { androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides lightGround(c.surface)) { content() } }
}

/** Kurzer Hinweis unten im Gimbo-Stil; ist keine Gimbo-Seite sichtbar, ein normaler Toast. */
object Notice {
    val text = mutableStateOf<Pair<String, Long>?>(null)
    @Volatile var hosts = 0
    private val main = Handler(Looper.getMainLooper())

    fun show(ctx: Context, s: String) {
        val app = ctx.applicationContext
        // Mit TalkBack den Toast: den liest Android von selbst vor, die eigene Leiste nicht
        val spoken = app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        // Vor Android 11 kennt der Startbildschirm die Höhe der Tastatur nicht: ist sie offen, läge die Leiste dahinter
        fun covered() = android.os.Build.VERSION.SDK_INT < 30 &&
            app.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.isAcceptingText == true
        main.post { if (hosts > 0 && !spoken && !covered()) text.value = s to SystemClock.uptimeMillis() else Toast.makeText(app, s, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
fun NoticeHost(bottom: Dp) {
    val owner = LocalLifecycleOwner.current
    // Nur sichtbare Seiten zählen, sonst ginge ein Hinweis im Hintergrund verloren
    DisposableEffect(owner) {
        var counted = false
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && !counted) { counted = true; Notice.hosts++ }
            if (e == Lifecycle.Event.ON_PAUSE && counted) { counted = false; Notice.hosts-- }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); if (counted) Notice.hosts-- }
    }
    // Nach der Zeit gemessen, nicht nach dem Effekt: sonst zeigte ein zweites Fenster einen alten Hinweis noch einmal
    val n = Notice.text.value?.takeIf { SystemClock.uptimeMillis() - it.second < 2600 }
    var last by remember { mutableStateOf("") }
    if (n != null) last = n.first
    LaunchedEffect(n) { if (n != null) { delay(2600 - (SystemClock.uptimeMillis() - n.second)); if (Notice.text.value === n) Notice.text.value = null } }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        // Über der Tastatur: in der Suche läge der Hinweis sonst dahinter
        .imePadding().padding(bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(n != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) { NoticePill(last) }
    }
}

@Composable
fun NoticePill(text: String) {
    val c = MaterialTheme.colorScheme
    val pill = RoundedCornerShape(99.dp)
    Row(
        Modifier.padding(horizontal = 24.dp).clip(pill).background(c.surface).border(1.dp, c.outlineVariant, pill).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Info, null, tint = Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = c.onSurface, fontSize = 14.sp)
    }
}

/** Nach einem Update: Version, die einmal „Was ist neu“ zeigen soll. */
object News {
    val version = mutableStateOf<String?>(null)
}

@Composable
fun NewsHost(bottom: Dp) {
    val v = News.version.value ?: return
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    LaunchedEffect(v) { delay(9000); if (News.version.value == v) News.version.value = null }
    val pill = RoundedCornerShape(99.dp)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.padding(horizontal = 24.dp).clip(pill).background(c.surface).border(1.dp, c.outlineVariant, pill)
                .clickable {
                    News.version.value = null
                    Actions.open(ctx, Intent(ctx, SettingsActivity::class.java).setAction("${ctx.packageName}.ABOUT").putExtra("page", "about"))
                }.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ic.Info, null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(t("Gimbo Home $v installiert", "Gimbo Home $v installed"), color = c.onSurface, fontSize = 14.sp)
            Spacer(Modifier.width(12.dp))
            Text(t("Was ist neu", "What's new"), color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(pill).background(c.primary.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

/** Eigene Auswahl statt der Systemauswahl: welche App öffnet etwas, auf Wunsch „Immer“ (in den Einstellungen änderbar). */
object Chooser {
    class Option(val pkg: String, val cls: String, val label: String, val icon: ImageBitmap?)
    class Ask(val key: String, val title: String, val intent: Intent, val options: List<Option>, val done: (Boolean) -> Unit = {})

    const val MARKET = "market"
    const val WALLPAPER = "wallpaper"
    const val CALENDAR = "calendar"
    /** Startseite des Stores (Aktion); getrennt von [MARKET] (Suche im Store), nicht jeder Store kann beides. */
    const val STORE = "store"
    const val BROWSER = "browser"

    val ask = mutableStateOf<Ask?>(null)

    /** Symbole nur, wenn die Auswahl wirklich erscheint. */
    fun options(ctx: Context, intent: Intent, icons: Boolean = false): List<Option> {
        val pm = ctx.packageManager
        val px = (40 * ctx.resources.displayMetrics.density).toInt()
        // Geschützte ausgeblendete Apps erscheinen auch hier nicht (etwa ein zweiter App-Store)
        val hidden = if (!hiddenLocked()) emptySet() else lockedPackages()
        // Startseiten einer Art (Kalender, Store, Browser) tragen meist keine Standard-Kategorie: dort nicht danach filtern
        val flags = if (intent.action == Intent.ACTION_MAIN) 0 else PackageManager.MATCH_DEFAULT_ONLY
        return runCatching { pm.queryIntentActivities(intent, flags) }.getOrDefault(emptyList())
            .filter { it.activityInfo.packageName != ctx.packageName && it.activityInfo.packageName !in hidden }
            .distinctBy { it.activityInfo.packageName }
            .map { r ->
                val icon = if (!icons) null else runCatching { Icons.shaped(r.loadIcon(pm), px, Store.settings.value.shape).asImageBitmap() }.getOrNull()
                Option(r.activityInfo.packageName, r.activityInfo.name, r.loadLabel(pm).toString(), icon)
            }
            .sortedWith(compareBy(java.text.Collator.getInstance()) { it.label })
    }

    /** Name der gespeicherten App, null wenn keine gespeichert oder sie nicht mehr da ist (Systemabfrage: im Hintergrund aufrufen). */
    fun savedLabel(ctx: Context, key: String, intent: Intent): String? {
        val pkg = Store.settings.value.defaults[key] ?: return null
        return options(ctx, intent).firstOrNull { it.pkg == pkg }?.label
    }

    /** Gespeicherte Wahl, einzige App oder Auswahl; ohne passende App [fallback]. */
    fun open(ctx: Context, key: String, title: String, intent: Intent, fallback: Intent? = null, done: (Boolean) -> Unit = {}) {
        val savedPkg = Store.settings.value.defaults[key]
        val main = Handler(Looper.getMainLooper())
        // Systemabfragen und Symbole im Hintergrund: mit mehreren Stores oder Hintergrund-Apps sonst spürbares Stocken
        kotlin.concurrent.thread(name = "gimbo-chooser") {
            val list = options(ctx, intent)
            val pick = savedPkg?.let { s -> list.firstOrNull { it.pkg == s } } ?: list.singleOrNull()
            val shown = if (pick == null && list.size > 1) options(ctx, intent, icons = true) else emptyList()
            main.post {
                // Inzwischen verlassen: nichts mehr starten oder zeigen (die Auswahl erschiene sonst später im nächsten Fenster)
                if ((ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == false) return@post
                when {
                    pick != null -> launch(ctx, intent, pick, done)
                    shown.isEmpty() -> {
                        val none = { Apps.toast(ctx, t("Keine passende App gefunden", "No suitable app found")); Unit }
                        // Geschützt wie die Trefferliste: den Web-Link des Ersatzes nähme sonst gerade die eben ausgelassene App an
                        if (fallback == null) none() else openGuarded(ctx, "websearch", title, fallback, null, none = none)
                    }
                    else -> ask.value = Ask(key, title, intent, shown, done)
                }
            }
        }
    }

    /** Schlüssel von [openGuarded]: ihre gemerkte Wahl lässt sich in den Einstellungen (Gesten) zurücksetzen. */
    fun guarded(key: String) = key in setOf("websearch", "web", "contact", "camera", "assistant", "dial", "sms", "mail", "maps", "navi", "event", "clock") || key.startsWith("file:")

    fun guardedLabel(key: String) = when (key) {
        "websearch" -> t("Websuche", "Web search")
        "web" -> t("Web-Adressen", "Web addresses")
        "contact" -> t("Kontakte", "Contacts")
        "camera" -> t("Kamera", "Camera")
        "assistant" -> t("Assistent", "Assistant")
        "dial" -> t("Telefon", "Phone")
        "sms" -> t("Nachrichten", "Messages")
        "mail" -> t("Mail", "Mail")
        "maps" -> t("Karten", "Maps")
        "navi" -> t("Navigation", "Navigation")
        "event" -> t("Termine", "Events")
        "clock" -> t("Uhr", "Clock")
        "file:image" -> t("Bilder", "Images")
        "file:video" -> t("Videos", "Videos")
        "file:audio" -> t("Musik", "Music")
        else -> t("Dateien", "Files")
    }

    /** Pakete geschützter ausgeblendeter Apps im eigenen Profil (nur gesperrt von Belang). */
    internal fun lockedPackages(): Set<String> = runCatching {
        val me = Apps.serial(Apps.myUser)
        hiddenPackages(Apps.list.value.map { it.key }, Store.settings.value.hidden).filter { it.endsWith("#$me") }.map { it.substringBefore('#') }.toSet()
    }.getOrDefault(emptySet())

    /**
     * Wie [Actions.open] (Standard-App von Android, sonst deren Auswahl), außer die Auswahl von Android zeigte eine geschützte App:
     * dann die eigene Auswahl ohne sie. Kein Treffer: [fallback], sonst [none]. [done] nach dem Start von [intent], mit true, wenn die App feststand.
     */
    fun openGuarded(ctx: Context, key: String, title: String, intent: Intent, fallback: Intent? = null, done: (Boolean) -> Unit = {}, none: () -> Unit) {
        fun direct() = Actions.open(ctx, intent).also { if (it) done(false) }
        // Gemerkte Wahl („Immer“ in der eigenen Auswahl): gilt, solange die App da und nicht gesperrt ist, auch ohne Sperre
        val saved = Store.settings.value.defaults[key]
        val locked = hiddenLocked()
        if (!locked && saved == null) { if (!direct() && (fallback == null || !Actions.open(ctx, fallback))) none(); return }
        val main = Handler(Looper.getMainLooper())
        kotlin.concurrent.thread(name = "gimbo-chooser") {
            val pm = ctx.packageManager
            val blocked = if (locked) lockedPackages() else emptySet()
            val all = runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY) }.getOrDefault(emptyList()).map { it.activityInfo.packageName }
            // Fest gewählte Standard-App (die Auswahl von Android selbst gehört zu keinem der Treffer)
            val def = runCatching { pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
            main.post {
                if ((ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == false) return@post
                // Ersatz (DuckDuckGo, Sprachbefehl) ebenso geschützt öffnen, nie direkt über die Auswahl von Android
                fun other() = if (fallback != null) openGuarded(ctx, key, title, fallback, null, none = none) else none()
                when (way(all, blocked, def, saved)) {
                    Way.PICK -> open(ctx, key, title, intent, done = done)
                    Way.DIRECT -> if (!direct()) other()
                    Way.OTHER -> other()
                }
            }
        }
    }

    internal enum class Way { PICK, DIRECT, OTHER }

    /** Wie öffnen? [all] passende Pakete, [blocked] geschützte, [def] Standard-App von Android, [saved] eigene gemerkte Wahl. */
    internal fun way(all: List<String>, blocked: Set<String>, def: String?, saved: String?): Way {
        val usable = all.filter { it !in blocked }
        return when {
            saved != null && saved in usable -> Way.PICK
            // Nichts Sichtbares (geschützte Apps sind immer sichtbar): wie bisher versuchen, dann der Ersatz
            all.isEmpty() -> Way.DIRECT
            usable.isEmpty() -> Way.OTHER
            usable.size == all.size || (def != null && def in usable) -> Way.DIRECT
            else -> Way.PICK
        }
    }

    fun launch(ctx: Context, intent: Intent, o: Option, done: (Boolean) -> Unit = {}) {
        val i = Intent(intent).setClassName(o.pkg, o.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }.onSuccess { done(true) }.onFailure { Apps.toast(ctx, t("App lässt sich nicht öffnen", "Can't open the app")) }
    }

    fun remember(key: String, pkg: String?) = Store.update { s -> s.copy(defaults = if (pkg == null) s.defaults - key else s.defaults + (key to pkg)) }
}

@Composable
fun ChooserHost() {
    // Fenster nicht mehr sichtbar: Auswahl schließen, sonst erschiene sie im nächsten (Startbildschirm, geteilter Bildschirm)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) Chooser.ask.value = null }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val a = Chooser.ask.value ?: return
    val ctx = LocalContext.current
    val close = { Chooser.ask.value = null }
    GimboSheet(close) {
        ChooserContent(a.title, a.options, onOnce = { o -> close(); Chooser.launch(ctx, a.intent, o, a.done) }) { o ->
            close(); Chooser.remember(a.key, o.pkg); Chooser.launch(ctx, a.intent, o, a.done)
        }
    }
}

/** Kacheln wie bei Android: antippen wählt, nochmal antippen öffnet einmal. */
@Composable
fun ChooserContent(title: String, options: List<Chooser.Option>, initial: Int = -1, onOnce: (Chooser.Option) -> Unit, onAlways: (Chooser.Option) -> Unit) {
    val c = MaterialTheme.colorScheme
    var sel by remember { mutableStateOf(initial) }
    Text(t("Öffnen mit", "Open with"), color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
    Text(title, color = c.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp))
    // Zwei oder drei Apps füllen die Breite, ab vier in Reihen zu vier
    val cols = options.size.coerceIn(2, 4)
    for (row in options.indices.chunked(cols)) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in row) {
            val o = options[i]
            val on = i == sel
            val tile = RoundedCornerShape(20.dp)
            Column(
                Modifier.weight(1f).clip(tile).background(if (on) c.primaryContainer else c.surfaceVariant.copy(alpha = 0.5f))
                    .border(if (on) 1.5.dp else 1.dp, if (on) c.primary else c.outlineVariant, tile)
                    .semantics { selected = on }
                    .clickable(onClickLabel = if (on) t("Nur einmal öffnen", "Open just once") else t("Auswählen", "Select")) { if (on) onOnce(o) else sel = i }.padding(vertical = 14.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (o.icon != null) Image(o.icon, null, Modifier.size(40.dp)) else Box(Modifier.size(40.dp))
                Text(o.label, color = c.onSurface, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
    }
    val chosen = options.getOrNull(sel)
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton(t("Nur einmal", "Just once"), false, chosen != null, Modifier.weight(1f)) { chosen?.let(onOnce) }
        SheetButton(t("Immer", "Always"), true, chosen != null, Modifier.weight(1f)) { chosen?.let(onAlways) }
    }
    Text(t("„Immer“ lässt sich in den Einstellungen wieder ändern.", "“Always” can be changed again in the settings."),
        color = c.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp).fillMaxWidth(), textAlign = TextAlign.Center)
}

@Composable
private fun SheetButton(text: String, primary: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.clip(shape)
            .then(if (primary && enabled) Modifier.background(c.primary) else Modifier.border(1.dp, c.outlineVariant, shape))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            color = when { !enabled -> c.onSurfaceVariant.copy(alpha = 0.6f); primary -> c.onPrimary; else -> c.onSurface })
    }
}
