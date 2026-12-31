package dev.hiarni.gimbo.home

import androidx.core.content.edit
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.roundToInt

val FOLDER_COLORS = listOf("#4A68C9", "#2FA36B", "#E5484D", "#F08A24", "#8B5CF6", "#0EA5B7", "#D9468F", "#5A6378")

/** Höchstens 4 MB lesen, mittig quadratisch auf 192 px als PNG ablegen; liefert den [CustomIcon]-Verweis oder null. */
fun saveCustomImage(ctx: android.content.Context, uri: Uri): String? = runCatching {
    // Dreimal öffnen statt puffern (große Kamerafotos): Größe, verkleinert dekodieren, Drehung
    val cr = ctx.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // Nur die Größe lesen: decodeStream liefert dabei immer null, abbrechen nur ohne Datenstrom
    (cr.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    // Auch die lange Seite begrenzen: ein Streifen von 300 × 40.000 Pixeln würde sonst voll gelesen
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 192 || maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val src = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    // Drehung und Spiegelung laut EXIF-Ausrichtung 1–8 (gespiegelte Selfies: 2, 4, 5, 7)
    val (turn, flip) = runCatching {
        when (cr.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }) {
            2 -> 0f to true
            3 -> 180f to false
            4 -> 180f to true
            5 -> 90f to true
            6 -> 90f to false
            7 -> 270f to true
            8 -> 270f to false
            else -> 0f to false
        }
    }.getOrDefault(0f to false)
    val side = minOf(src.width, src.height)
    val matrix = android.graphics.Matrix().apply { if (turn != 0f) postRotate(turn); if (flip) postScale(-1f, 1f) }
    val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side, matrix, true)
    val small = Bitmap.createScaledBitmap(square, 192, 192, true)
    val name = java.util.UUID.randomUUID().toString().replace("-", "") + ".png"
    // Sicher geschrieben: die Einstellungen verweisen gleich darauf, ein harter Neustart ließe sonst ein leeres Bild zurück
    val png = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    if (!writeSynced(java.io.File(Icons.customDir, name), png)) error("write")
    CustomIcon.file(name)
}.getOrNull()

/** Ungenutzte Bilder erst nach 8 Tagen löschen: die automatischen Sicherungen (7 Tage) verweisen noch darauf. */
fun cleanupCustomIcons() {
    val used = (Store.settings.value.icons.values + Store.items.value.mapNotNull { it.icon })
        .mapNotNull(CustomIcon::fileOf).toSet()
    // Erst nach dem anstehenden Schreiben (im Speicher-Thread): die Tagessicherung entsteht dabei und verweist vielleicht
    // noch auf das eben ersetzte Bild, sonst wäre es schon gelöscht, wenn sie es braucht
    Store.flush {
        // Bilder, auf die noch eine lokale Sicherung verweist, zählen als benutzt: sonst fehlen sie beim Zurückholen eines Stands
        val inBackups = Store.autoBackups().flatMap { f -> Store.readBackup(f)?.let(::iconFilesIn) ?: emptySet() }
        val keep = used + inBackups
        val now = System.currentTimeMillis()
        val old = now - 8L * 24 * 3600 * 1000
        // Benutzte Bilder bekommen das heutige Datum, es heißt so „zuletzt in Gebrauch gesehen“
        for (f in Icons.customDir.listFiles() ?: emptyArray()) {
            if (f.name in keep) f.setLastModified(now) else if (f.lastModified() < old) f.delete()
        }
    }
}

/** Namen eigener Symbol-Bilder („file:…“), auf die der Text einer Sicherung verweist. */
internal fun iconFilesIn(text: String): Set<String> =
    Regex("\"file:([A-Za-z0-9._-]{1,80})[\"|]").findAll(text).map { it.groupValues[1] }.toSet()

@Composable
fun EditDialog(e: Edit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val s = Store.settings.value
    val item = e.item
    // App hinter dem Eintrag: Name und Symbol gelten dann überall für die App.
    // Fehlt sie gerade (Profil pausiert): ohne Originalnamen, sonst gälte der eigene Name als „unverändert“ und ginge verloren
    val app: AppInfo? = e.app ?: item?.takeIf { it.kind == Kind.APP }?.let { Apps.find(it.pkg, it.cls, it.user) ?: AppInfo(it.pkg, it.cls, Apps.myUser, it.user, "", false) }
    // Gruppe der App-Übersicht: wie ein Ordner, gespeichert in den Einstellungen
    val group = e.group
    val groupApps = remember(group) { group?.let { g -> drawerGroups(Apps.list.value, s).firstOrNull { it.first == g }?.second }?.let { keys -> Apps.list.value.filter { it.key in keys && (it.key !in s.hidden || !s.protectHidden) } } ?: emptyList() }
    // Automatische Gruppen heißen wie die Kategorie der App: nur Symbol und Farbe sind änderbar
    val renamable = group == null || s.groups.any { it.first == group }
    val folder = item?.kind == Kind.FOLDER || group != null
    val original = when {
        app != null -> app.label
        item?.kind == Kind.ACTION -> Actions.short(item.shortcut.orEmpty())
        // Unbenannt heißt ein Ordner „Ordner“ in der jeweiligen Sprache: diesen Namen nicht fest speichern
        item?.kind == Kind.FOLDER -> t("Ordner", "Folder")
        else -> ""
    }
    var name by remember { mutableStateOf(when { group != null -> group; app != null -> Apps.label(app); else -> itemLabel(item!!) }) }
    var icon by remember { mutableStateOf(when { group != null -> s.icons[groupKey(group)]; app != null -> item?.icon ?: s.icons[app.key]; else -> item?.icon }) }
    // Nur an dieser Stelle (eine App auf Startbildschirm, Dock oder im Ordner) oder überall
    var here by remember { mutableStateOf(app != null && item?.icon != null) }
    var swipe by remember { mutableStateOf(item?.swipe) }
    var swipeDown by remember { mutableStateOf(item?.swipeDown) }
    var cover by remember { mutableStateOf(item?.cover == true) }
    var swipeDownPick by remember { mutableStateOf(false) }
    var packPick by remember { mutableStateOf(false) }
    var swipePick by remember { mutableStateOf(false) }
    var glyphPick by remember { mutableStateOf(false) }
    var appPick by remember { mutableStateOf(false) }
    // null = wird noch geprüft (dann keine der beiden Zeilen, sonst springt die Liste)
    var hasPacks by remember { mutableStateOf<Boolean?>(null) }
    // Icon-Pakete mit einem Bild für diese App (oder die sie angleichen)
    var packs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) {
        val all = withContext(Dispatchers.IO) { shownPacks(IconPacks.installed(ctx)) }
        hasPacks = all.isNotEmpty()
        if (app != null) packs = withContext(Dispatchers.IO) { all.filter { Icons.fits(it.first, app) } }
    }
    // Neue Quelle: Form, Hintergrund und Größe bleiben; ganz wie sonst braucht keinen Eintrag
    fun pick(look: IconLook) { icon = look.takeIf { it != IconLook() }?.spec() }
    fun pick(base: String) = pick((icon?.takeIf { !Layout.COLOR.matches(it) }?.let(IconLook::parse) ?: IconLook()).copy(base = base))
    val scope = rememberCoroutineScope()
    // Im Hintergrund: Fotos aus der Cloud können dauern
    val image = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        ImagePick.done(ctx)
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { saveCustomImage(ctx, uri) }
            // Toast statt Hinweis: der Hinweis läge unter der Abdunklung des offenen Dialogs
            if (saved != null) pick(saved) else android.widget.Toast.makeText(ctx, t("Bild lässt sich nicht verwenden", "Can't use this image"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val px = (64 * density.density).roundToInt()
    val spec = IconSpec(64.dp, px)

    fun save() {
        val label = name.trim()
        if (group != null) {
            val wish = if (renamable) label.take(30).ifEmpty { group } else group
            val taken = wish != group && s.groups.any { it.first == wish }
            if (taken && groupNameTaken(ctx, s, wish)) return
            // Belegt von einer gesperrten unsichtbaren Gruppe: der Name bleibt still der alte, wie beim Anlegen (eine Meldung verriete sie)
            val newName = if (taken) group else wish
            Store.update { st ->
                st.copy(
                    groups = st.groups.map { if (it.first == group) newName to it.second else it },
                    icons = (st.icons - groupKey(group)).let { m -> icon?.let { m + (groupKey(newName) to it) } ?: m },
                )
            }
            Icons.refresh(); cleanupCustomIcons(); onClose()
            return
        }
        when {
            app != null -> {
                Store.update { st ->
                    st.copy(
                        names = if (label.isEmpty() || label == app.label) st.names - app.key else st.names + (app.key to label.take(40)),
                        icons = if (here) st.icons else if (icon == null || icon == IconLook.AUTO) st.icons - app.key else st.icons + (app.key to icon!!),
                    )
                }
                // Nur hier „wie eingestellt“: ausdrücklich, sonst gälte wieder das eigene Symbol der App
                val own = if (here) icon ?: IconLook.AUTO else null
                if (item != null && (swipe != item.swipe || swipeDown != item.swipeDown || own != item.icon))
                    Store.edit { l -> l.map { if (Layout.same(it, item)) it.copy(swipe = swipe, swipeDown = swipeDown, icon = own) else it } }
            }
            item != null -> Store.edit { l ->
                l.map {
                    // Nur dasselbe Element (inzwischen eine Sicherung geladen: die Nummer kann etwas anderes meinen)
                    if (!Layout.same(it, item)) it
                    // Eine Verknüpfung hat keinen ermittelbaren Standardnamen: leer heißt dort „Namen behalten“ statt namenlos
                    else it.copy(label = if (it.kind == Kind.SHORTCUT && label.isEmpty()) it.label else label.takeIf { v -> v.isNotEmpty() && v != original }?.take(40), icon = icon,
                        swipe = if (it.inFolder) null else swipe, swipeDown = if (it.inFolder) null else swipeDown, cover = folder && cover)
                }
            }
        }
        Icons.refresh()
        cleanupCustomIcons()
        onClose()
    }

    HomeTheme {
        val c = MaterialTheme.colorScheme
        GimboDialog(
            onDismissRequest = onClose,
            title = { Text(t("Bearbeiten", "Edit")) },
            text = {
                // Vorschau und Name bleiben oben stehen, während man unten Form und Größe ändert; quer am Handy fehlt dafür der Platz
                val scroll = Modifier.verticalScroll(rememberScrollState())
                val low = isLow()
                Column(if (low) scroll else Modifier) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                        // Vorschau im Stil des Bereichs (Dock, Ordner), wie das Symbol dort aussieht
                        val area = item?.let { areaStyle(it, Store.items.value, s) }.orEmpty()
                        androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides area) {
                        val light = LocalOnLight.current
                        when {
                            group != null -> groupFolder(group, groupApps, icon).let { (f, kids) -> FolderIcon(f, kids, spec, 0) }
                            folder -> FolderIcon(item!!.copy(icon = icon), Store.items.value, spec, 0)
                            app != null && icon != null -> IconImage(appIcon(app.pkg, app.cls, app.serial, px, icon), spec)
                            item?.kind == Kind.SHORTCUT -> IconImage(shortcutFace(item.copy(icon = icon), px), spec)
                            icon != null -> IconImage(customIcon(icon, px), spec)
                            // Eben „Standard-Symbol“ gewählt, gespeichert ist aber ein eigenes: das Symbol ohne das eigene zeigen
                            app != null && s.icons[app.key] != null -> IconImage(androidx.compose.runtime.produceState<Icon?>(null, app.key) {
                                value = Icons.previewWith(IconStyle.onLight(IconStyle.resolve(area, s.iconPack), light), app.pkg, app.cls, app.serial, px) }.value, spec)
                            app != null -> IconImage(Icons.cached(Icons.appKey(app.pkg, app.cls, app.serial, px, iconArea())) ?: appIcon(app.pkg, app.cls, app.serial, px), spec)
                            item?.kind == Kind.ACTION -> ActionIcon(item.copy(icon = null), spec)
                        }
                        }
                        OutlinedTextField(name, { name = it.take(if (group != null) 30 else 40) }, singleLine = true, enabled = renamable, label = { Text(t("Name", "Name")) },
                            modifier = Modifier.padding(start = 14.dp))
                    }
                    Column(if (low) Modifier else scroll) {
                    if (folder) {
                        Text(t("Farbe", "Colour"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Swatch(null, icon == null || !Layout.COLOR.matches(icon!!)) { icon = null }
                            for (col in FOLDER_COLORS.take(4)) Swatch(col, icon == col) { icon = col }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            Spacer(Modifier.size(34.dp))
                            for (col in FOLDER_COLORS.drop(4)) Swatch(col, icon == col) { icon = col }
                        }
                    }
                    val colored = folder && icon?.let(Layout.COLOR::matches) == true
                    val look = icon?.takeIf { !colored }?.let(IconLook::parse) ?: IconLook()
                    if (app != null || item?.kind == Kind.SHORTCUT) {
                        Text(if (app != null) t("Symbol dieser App", "Icon of this app") else t("Symbol", "Icon"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                        val area = item?.let { areaStyle(it, Store.items.value, s) }.orEmpty()
                        // Ein fremdes Bild oder ein entferntes Icon-Paket ist gewählt: als eigene Kachel dabei, damit immer genau eine markiert ist
                        val looks = lookChoices(packs)
                        LookTiles(if (look.base in looks) looks else looks + look.base, look.base, packs, { pick(it) }) { b ->
                            val size = 44.dp
                            val p = (44 * density.density).roundToInt()
                            androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides area) {
                                if (!b.startsWith(IconLook.LOOK)) IconImage(customIcon(b, p), IconSpec(size, p))
                                else if (app != null) PreviewIcon(IconLook(b).style(IconStyle.resolve(area, s.iconPack)), app, size)
                                else IconImage(shortcutIcon(item!!.pkg, item.shortcut.orEmpty(), item.user, p, b), IconSpec(size, p))
                            }
                        }
                    }
                    run {
                        Text(if (folder) t("Oder eigenes Symbol", "Or an own icon") else if (item?.kind == Kind.ACTION) t("Symbol", "Icon") else t("Weitere Quellen", "More sources"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                        Line(Ic.Star, t("Gimbo-Zeichen in eigener Farbe", "Gimbo sign in your colour")) { glyphPick = true }
                        if (hasPacks == true) Line(Ic.Palette, t("Aus Icon-Paket wählen", "Pick from icon pack")) { packPick = true }
                        Line(Ic.Apps, t("Symbol einer anderen App", "Another app's icon")) { appPick = true }
                        Line(Ic.Wallpaper, t("Eigenes Bild", "Own image")) {
                            // Keine Bildauswahl auf dem Gerät: sagen, und kein Merker, der später „ging verloren“ meldet
                            runCatching { ImagePick.start(ctx); image.launch("image/*") }.onFailure {
                                ImagePick.done(ctx)
                                android.widget.Toast.makeText(ctx, t("Keine App zur Bildauswahl gefunden", "No app to pick an image found"), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (hasPacks == false) Line(Ic.Download, t("Icon-Paket holen (Play Store)", "Get an icon pack (Play Store)")) { openPackStore(ctx) }
                        if (icon != null && !colored) Line(Ic.Refresh, t("Standard-Symbol", "Default icon")) { icon = null }
                    }
                    // Ordner und Aktionen zeichnen ihr eigenes Zeichen selbst: anpassen lässt sich nur ein gewähltes Bild
                    if (app != null || item?.kind == Kind.SHORTCUT || (icon != null && !colored)) LookExtras(look) { pick(it) }
                    if (app != null && item != null) {
                        Text(t("Gilt für", "Applies to"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(t("Überall", "Everywhere"), !here) { here = false }
                            Pill(t("Nur hier", "Only here"), here) { here = true }
                        }
                    }
                    if (item != null && !item.inFolder && item.kind != Kind.WIDGET) {
                        Text(t("Gesten auf diesem Symbol", "Gestures on this icon"), color = c.onSurfaceVariant, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                        val home = t("wie Startbildschirm", "same as home screen")
                        val openFolder = t("Ordner öffnen", "open folder")
                        // Beim Deckblatt-Ordner ist Wischen nach oben fest „Ordner öffnen“
                        if (folder && cover) Line(swipeIcon(null), t("Nach oben: ", "Swipe up: ") + openFolder) {}
                        else Line(swipeIcon(swipe), t("Nach oben: ", "Swipe up: ") + (swipe?.let(::swipeLabel) ?: home)) { swipePick = true }
                        Line(swipeIcon(swipeDown), t("Nach unten: ", "Swipe down: ") + (swipeDown?.let(::swipeLabel) ?: home)) { swipeDownPick = true }
                        if (folder) Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(cover, role = androidx.compose.ui.semantics.Role.Switch) { cover = it }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t("Antippen startet die erste App", "Tap starts the first app"), color = c.onSurface, fontSize = 15.sp)
                                Text(t("Wischen nach oben öffnet dann den Ordner", "Swiping up then opens the folder"), color = c.onSurfaceVariant, fontSize = 12.sp)
                            }
                            androidx.compose.material3.Switch(cover, null, Modifier.minimumInteractiveComponentSize())
                        }
                    }
                    if (app != null) Text(
                        if (here) t("Der Name gilt für die App überall, das Symbol nur an dieser Stelle.", "The name applies to the app everywhere, the icon only in this place.")
                        else t("Name und Symbol gelten für die App überall: Startbildschirm, Dock, Ordner und App-Übersicht.",
                            "Name and icon apply to the app everywhere: home screen, dock, folders and drawer."),
                        color = c.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp),
                    )
                    }
                }
            },
            confirmButton = { DialogButton(t("Speichern", "Save"), onClick = ::save) },
            dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = onClose) },
            scroll = false,
        )
        if (packPick) IconPackPicker(app, onDismiss = { packPick = false }) { pick(it); packPick = false }
        if (glyphPick) GlyphPicker(onDismiss = { glyphPick = false }) { pick(it); glyphPick = false }
        if (appPick) AppIconPicker(onDismiss = { appPick = false }) { pick(it); appPick = false }
        val first = if (folder) listOf(Action.FIRST) else emptyList()
        if (swipePick) ActionPicker(withApps = true, none = t("Wie Startbildschirm", "Same as home screen"), extra = first, onDismiss = { swipePick = false }) {
            swipe = it.takeIf { v -> v != Action.NONE }; swipePick = false
        }
        if (swipeDownPick) ActionPicker(withApps = true, none = t("Wie Startbildschirm", "Same as home screen"), extra = first, onDismiss = { swipeDownPick = false }) {
            swipeDown = it.takeIf { v -> v != Action.NONE }; swipeDownPick = false
        }
    }
}

@Composable
private fun Swatch(color: String?, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val fill = color?.let { Color(android.graphics.Color.parseColor(it)) } ?: Color.White.copy(alpha = 0.32f)
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(if (color == null) c.surfaceVariant else fill)
            .border(if (selected) 3.dp else 1.dp, if (selected) c.primary else c.outlineVariant, CircleShape)
            // TalkBack: Name der Farbe und ob gewählt
            .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = color?.let(Glyphs::colorName) ?: t("Keine Farbe", "No color") },
        contentAlignment = Alignment.Center,
    ) { if (color == null) Text("–", color = c.onSurfaceVariant) }
}

@Composable
private fun Line(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(22.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
    }
}

/** Icon-Pakete im App-Markt suchen; ohne Markt im Browser. */
fun openPackStore(ctx: android.content.Context) = Chooser.open(ctx, Chooser.MARKET, t("Icon-Pakete suchen", "Find icon packs"), packStoreIntent(),
    android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=${Uri.encode("icon pack")}&c=apps")))

fun packStoreIntent() = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("market://search?q=${Uri.encode("icon pack")}&c=apps"))

private val GLYPH_STYLE_NAMES get() = listOf("fill" to t("Farbig", "Filled"), "tonal" to t("Hell", "Light"), "dark" to t("Dunkel", "Dark"))

/** Eingebautes Symbol (Stil, Farbe, Zeichen); braucht kein Icon-Paket. */
@Composable
fun GlyphPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var color by remember { mutableStateOf(Glyphs.COLORS[0]) }
    var style by remember { mutableStateOf("tonal") }
    val argb = (0xFF000000 or color.toLong(16)).toInt()
    val (bg, fg) = Glyphs.colors(argb, style)
    val shape = iconShape(42.dp)
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Gimbo-Symbol", "Gimbo icon")) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((k, name) in GLYPH_STYLE_NAMES) Pill(name, k == style) { style = k }
                }
                for (row in Glyphs.COLORS.chunked(5)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                    for (hex in row) {
                        val on = hex == color
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(Color((0xFF000000 or hex.toLong(16)).toInt()))
                                .border(if (on) 3.dp else 0.dp, if (on) c.onSurface else Color.Transparent, CircleShape)
                                .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { color = hex }.semantics { contentDescription = Glyphs.colorName(hex) },
                        )
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.heightIn(max = 340.dp).padding(top = 12.dp)) {
                    items(Glyphs.ALL, key = { it.first }) { (name, vec) ->
                        Box(Modifier.padding(5.dp).size(42.dp).clip(shape).background(Color(bg)).clickable { onPick(Glyphs.spec(name, color, style)) },
                            contentAlignment = Alignment.Center) {
                            Icon(vec, Glyphs.spokenName(name), tint = Color(fg), modifier = Modifier.size(23.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { DialogButton(t("Abbrechen", "Cancel"), onClick = onDismiss) },
        scroll = false,
    )
}

/** Zeichen für einen Knopf der Suchleiste; die Farbe folgt der Leiste. null = Standard-Zeichen. */
@Composable
fun ButtonGlyphPicker(current: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Zeichen für den Knopf", "Button symbol")) },
        text = {
            LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.heightIn(max = 380.dp)) {
                items(Glyphs.ALL, key = { it.first }) { (name, vec) ->
                    val on = name == current
                    Box(
                        Modifier.padding(4.dp).size(40.dp).clip(CircleShape).background(if (on) c.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .border(1.dp, if (on) c.primary else Color.Transparent, CircleShape).clickable { onPick(name) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(vec, Glyphs.spokenName(name), tint = if (on) c.primary else c.onSurface, modifier = Modifier.size(22.dp)) }
                }
            }
        },
        confirmButton = { DialogButton(t("Abbrechen", "Cancel"), onClick = onDismiss) },
        dismissButton = if (current != null) ({ DialogButton(t("Standard", "Default"), primary = false) { onPick(null) } }) else null,
        scroll = false,
    )
}

@Composable
fun AppIconPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    // Wie alle Auswahllisten: geschützte ausgeblendete Apps nur entsperrt
    val apps = remember(hiddenLocked()) { pickableApps().filter { it.user == Apps.myUser }.sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) }) }
    var query by remember { mutableStateOf("") }
    val px = (44 * density.density).roundToInt()
    val spec = IconSpec(44.dp, px)
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Symbol einer anderen App", "Another app's icon")) },
        text = {
            // Im Dialog aufgerufen, damit auch sein eigenes Fenster geschützt ist
            SecureWhileHiddenShown()
            Column {
                OutlinedTextField(query, { query = it.take(40) }, singleLine = true, label = { Text(t("Suchen", "Search")) }, modifier = Modifier.fillMaxWidth())
                val q = query.trim().lowercase()
                val shown = remember(apps, q) { if (q.isEmpty()) apps else Search.filter(apps, q) { Apps.label(it) } }
                LazyVerticalGrid(GridCells.Adaptive(68.dp), Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.key }) { a ->
                        Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick("app:${a.pkg}/${a.cls}") }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            // So, wie es übernommen wird: ohne ein eigenes Symbol jener App
                            IconImage(customIcon("app:${a.pkg}/${a.cls}", px), spec)
                            Text(Apps.label(a), color = c.onSurface, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { DialogButton(t("Abbrechen", "Cancel"), onClick = onDismiss) },
        scroll = false,
    )
}

@Composable
fun IconPackPicker(app: AppInfo? = null, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    // Paketsuche fragt das System mehrfach: im Hintergrund, nicht beim Aufbau des Fensters
    val found by androidx.compose.runtime.produceState<List<Pair<String, String>>?>(null) { value = withContext(Dispatchers.IO) { IconPacks.installed(ctx) } }
    val packs = shownPacks(found ?: emptyList())
    var pack by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(found) { if (pack == null) packs.singleOrNull()?.let { pack = it.first } }
    var query by remember { mutableStateOf("") }
    var names by remember(pack) { mutableStateOf<List<String>?>(null) }
    // Was zur App passen könnte, zuerst
    var fitting by remember(pack) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(pack) {
        val p = pack ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { IconPacks.load(ctx, p) }
        val all = loaded?.names ?: emptyList()
        if (app != null) fitting = withContext(Dispatchers.Default) { IconPacks.fitting(all, loaded?.nameOf("${app.pkg}/${app.cls}", Apps.alone(app.pkg)), app.pkg, app.label) }
        names = all
    }
    val c = MaterialTheme.colorScheme
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { packCells.evictAll() } }
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(packs.firstOrNull { it.first == pack }?.second ?: t("Icon-Paket", "Icon pack")) },
        text = {
            if (found == null) Text(t("Lädt …", "Loading …"), color = c.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            else if (pack == null) LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(packs) { (p, label) ->
                    Text(label, color = c.onSurface, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { pack = p }.padding(vertical = 12.dp))
                }
            } else Column {
                OutlinedTextField(query, { query = it.take(40) }, singleLine = true, label = { Text(t("Suchen", "Search")) }, modifier = Modifier.fillMaxWidth())
                val list = names
                if (list == null) Text(t("Lädt …", "Loading …"), color = c.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                else {
                    val q = query.trim().lowercase().replace(' ', '_')
                    val shown = remember(list, q) { if (q.isEmpty()) list else list.filter { q in it } }
                    LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
                        if (q.isEmpty() && fitting.isNotEmpty()) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Text(t("Passend", "Suggested"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(4.dp)) }
                            items(fitting, key = { "+$it" }) { n -> PackCell(pack!!, n) { onPick(CustomIcon.pack(pack!!, n)) } }
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Text(t("Alle", "All"), color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(4.dp)) }
                        }
                        items(shown.take(3000), key = { it }) { n -> PackCell(pack!!, n) { onPick(CustomIcon.pack(pack!!, n)) } }
                    }
                }
            }
        },
        confirmButton = { DialogButton(t("Abbrechen", "Cancel"), onClick = onDismiss) },
        scroll = false,
    )
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val packLoader = Dispatchers.IO.limitedParallelism(4)
/** Höchstens etwa 6 MB Vorschaubilder; beim Schließen der Auswahl geleert. */
private val packCells = object : android.util.LruCache<String, ImageBitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

@Composable
private fun PackCell(pkg: String, name: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val px = (44 * LocalDensity.current.density).roundToInt()
    val key = "$pkg|$name|$px"
    var img by remember(key) { mutableStateOf(packCells.get(key)) }
    LaunchedEffect(key) {
        if (img != null) return@LaunchedEffect
        img = withContext(packLoader) {
            runCatching {
                IconPacks.drawableByName(ctx, pkg, name)?.let { d ->
                    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, px, px); d.draw(android.graphics.Canvas(b)); b.asImageBitmap()
                }
            }.getOrNull()?.also { packCells.put(key, it) }
        }
    }
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        img?.let { Image(it, name, Modifier.size(44.dp)) }
    }
}

/** Für Aktions-Symbole und Gesten auf Symbolen, wahlweise auch eine App. */
@Composable
fun ActionPicker(withApps: Boolean = false, none: String? = null, extra: List<String> = emptyList(), onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    // "", "apps" oder "shortcuts"
    var mode by remember { mutableStateOf("") }
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(when (mode) { "apps" -> t("App öffnen", "Open app"); "shortcuts" -> t("App-Verknüpfung", "App shortcut"); else -> t("Aktion", "Action") }) },
        text = {
            // Apps und Verknüpfungen zeigen entsperrt auch ausgeblendete
            if (mode != "") SecureWhileHiddenShown()
            if (mode == "shortcuts") ShortcutList(onPick)
            else LazyColumn(Modifier.heightIn(max = 460.dp)) {
                if (mode == "apps") items(pickableApps().sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) }), key = { it.key }) { a ->
                    Text(Apps.label(a), color = c.onSurface, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(Action.APP + a.key) }.padding(vertical = 10.dp))
                } else {
                    if (none != null) item { PickRow(Ic.Close, none) { onPick(Action.NONE) } }
                    items(extra) { a -> PickRow(swipeIcon(a), swipeLabel(a)) { onPick(a) } }
                    items(Action.ITEMS) { a -> PickRow(Actions.icon(a), Actions.label(a)) { onPick(a) } }
                    if (withApps) {
                        item { PickRow(Ic.Apps, t("App öffnen …", "Open app …")) { mode = "apps" } }
                        item { PickRow(Ic.Link, t("App-Verknüpfung …", "App shortcut …")) { mode = "shortcuts" } }
                    }
                }
            }
        },
        confirmButton = { DialogButton(t("Abbrechen", "Cancel"), onClick = onDismiss) },
        scroll = false,
    )
}

/** Apps zur Auswahl; ausgeblendete fehlen, solange ihre Liste geschützt und nicht entsperrt ist. */
internal fun pickableApps(): List<AppInfo> {
    val s = Store.settings.value
    return Apps.list.value.let { l -> if (hiddenLocked()) l.filter { it.key !in s.hidden } else l }
}

/** Ausgeblendete Apps sind geschützt und gerade nicht entsperrt: dann zeigt keine Auswahlliste sie. */
internal fun hiddenLocked() = Store.settings.value.protectHidden && !Guard.unlocked

/** Gruppen zum Anzeigen: gesperrt keine, die nur geschützte (oder fehlende) Apps enthält, wie bei den Tabs der Übersicht; neue leere bleiben. */
internal fun shownGroups(s: Settings): List<Pair<String, Set<String>>> {
    if (!hiddenLocked()) return s.groups
    val visible = Apps.list.value.mapNotNullTo(HashSet()) { it.key.takeIf { k -> k !in s.hidden } }
    return s.groups.filter { (_, apps) -> apps.none { it in s.hidden } || apps.any { it in visible } }
}

/** Gibt es die sichtbare Gruppe [name] schon, das sagen (als System-Hinweis: der eigene läge unter einem offenen Dialog). Eine gesperrte unsichtbare Gruppe verrät die Meldung nicht. */
internal fun groupNameTaken(ctx: android.content.Context, s: Settings, name: String): Boolean {
    if (shownGroups(s).none { it.first == name }) return false
    android.widget.Toast.makeText(ctx, t("Diesen Namen gibt es schon", "This name already exists"), android.widget.Toast.LENGTH_SHORT).show()
    return true
}

/** Solange entsperrt geschützte ausgeblendete Apps zu sehen sind: kein Vorschaubild in „Letzte Apps“, keine Bildschirmfotos (Fenster und Dialog; in einem Dialog innerhalb seines Inhalts aufrufen). */
@Composable
internal fun SecureWhileHiddenShown(on: Boolean = Store.settings.value.let { it.protectHidden && it.hidden.isNotEmpty() } && !hiddenLocked()) {
    val activity = androidx.activity.compose.LocalActivity.current?.window
    val dialog = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    androidx.compose.runtime.DisposableEffect(on, activity, dialog) {
        val windows = listOfNotNull(activity, dialog)
        if (on) windows.forEach { secure(it, true) }
        onDispose { if (on) windows.forEach { secure(it, false) } }
    }
}

/** Wie viele Listen je Fenster den Schutz brauchen: erst wenn die letzte zuklappt, darf er weg (nur Hauptthread). */
private val secureCount = java.util.WeakHashMap<android.view.Window, Int>()

private fun secure(w: android.view.Window, on: Boolean) {
    val n = (secureCount[w] ?: 0) + if (on) 1 else -1
    if (n > 0) { secureCount[w] = n; w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    else { secureCount.remove(w); w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
}

/** Verknüpfungen aller Apps (z. B. „Neuer privater Tab“), nach App geordnet; antippen wählt sie als Aktion. */
@Composable
fun ShortcutList(onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val allowed = remember { Apps.canShortcuts() }
    @android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Fehlalarm: value wird zugewiesen
    // Beim Sperren neu laden: die Liste darf die Verknüpfungen geschützter Apps dann nicht mehr zeigen
    val locked = hiddenLocked()
    val groups by produceState<List<Pair<String, List<android.content.pm.ShortcutInfo>>>?>(null, allowed, locked) {
        value = null // die alte Liste nicht stehen lassen, bis die neue geladen ist (der Schutz ist beim Sperren sofort aus)
        value = withContext(Dispatchers.IO) {
            val coll = java.text.Collator.getInstance()
            val st = Store.settings.value
            val block = if (locked) hiddenPackages(Apps.list.value.map { it.key }, st.hidden) else emptySet()
            // Zu lange IDs kürzt das Speichern: die Auswahl täte nichts und wäre nach einem Neustart weg
            // Auch einzeln geschützte Startsymbole eines Pakets, das noch andere hat: deren Verknüpfungen bleiben weg, der Name ist der eines anderen
            val own = if (locked) st.hidden else emptySet()
            Apps.allShortcuts().filter { it.id.length <= Layout.MAX_SHORTCUT_ID }
                .filter { "${it.`package`}/${it.activity?.className}#${Apps.serial(it.userHandle)}" !in own }
                .groupBy { it.`package` to Apps.serial(it.userHandle) }.filterKeys { (p, u) -> "$p#$u" !in block }.map { (k, list) ->
                val app = Apps.entryOf(k.first, k.second)?.let(Apps::label) ?: k.first
                app to list.sortedWith(compareBy({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
            }.sortedWith { a, b -> coll.compare(a.first, b.first) }
        }
    }
    val g = groups
    when {
        !allowed -> Text(t("Verknüpfungen gibt Android nur dem Standard-Startbildschirm. Gimbo Home zuerst als Standard festlegen.",
            "Android only shares shortcuts with the default home app. Set Gimbo Home as default first."), color = c.onSurfaceVariant, fontSize = 14.sp)
        g == null -> Text(t("Lädt …", "Loading …"), color = c.onSurfaceVariant, fontSize = 14.sp)
        g.isEmpty() -> Text(t("Keine Verknüpfungen gefunden", "No shortcuts found"), color = c.onSurfaceVariant, fontSize = 14.sp)
        else -> LazyColumn(Modifier.heightIn(max = 460.dp).then(modifier)) {
            for ((app, list) in g) {
                item(key = "h:" + list.first().`package` + "#" + list.first().userHandle.hashCode()) {
                    Text(app, color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
                }
                items(list, key = { it.`package` + "/" + it.id + "#" + it.userHandle.hashCode() }) { sc ->
                    val serial = remember(sc) { Apps.serial(sc.userHandle) }
                    val px = with(density) { 28.dp.roundToPx() }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            val a = Action.shortcut(sc.`package`, sc.id, serial)
                            Actions.rememberShortcutLabel(a, "$app · ${sc.shortLabel}")
                            onPick(a)
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(28.dp)) { shortcutIcon(sc.`package`, sc.id, serial, px)?.let { IconImage(it, IconSpec(28.dp, px)) } }
                        Text(sc.shortLabel.toString(), color = c.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 14.dp))
                    }
                }
            }
        }
    }
}

/** Auch „erste App starten“ bei Ordnern. */
fun swipeLabel(v: String) = if (v == Action.FIRST) t("Erste App starten", "Start the first app") else Actions.label(v)
fun swipeIcon(v: String?) = when (v) { null -> Ic.Gesture; Action.FIRST -> Ic.Apps; else -> Actions.icon(v) }

@Composable
private fun PickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(22.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
    }
}

/** Alle Startbildschirme verkleinert; die Karte „+“ legt eine neue Seite an. */
@Composable
fun PageOverview(state: HomeState, scope: CoroutineScope) {
    if (!state.overview) return
    val s = Store.settings.value
    val items = Store.items.value
    val pages = state.pages
    var confirm by remember { mutableStateOf<Int?>(null) }
    val close = { state.overview = false }
    // Rückt die gezeigte Seite auf, mitgehen: der Pager behielte sonst ihre alte Nummer und zeigte die nächste
    val remove = { p: Int ->
        val shown = state.page
        removePage(p, pages)
        if (p < shown) state.goTo(scope, shown - 1, animate = false)
    }

    fun setPages(n: Int) = Store.update { it.copy(pages = n.coerceIn(1, Settings.MAX_PAGES)) }
    // Gesperrtes Layout: nur ansehen und springen
    val locked = s.lockLayout
    // Beim Sperren auch eine offene Rückfrage schließen: „Entfernen“ löschte die Seite sonst noch
    LaunchedEffect(locked) { if (locked) confirm = null }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { close() } }
            .windowInsetsPadding(WindowInsets.safeBars),
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text(t("Seiten", "Pages"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(4.dp, 8.dp, 4.dp, 14.dp))
            LazyVerticalGrid(GridCells.Fixed(if (state.geo.width > state.geo.height) 4 else 2), Modifier.weight(1f)) {
                items((0 until pages).toList(), key = { it }) { p ->
                    Column(Modifier.padding(8.dp)) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio((state.geo.grid.width / state.geo.grid.height.coerceAtLeast(1f)).coerceIn(0.3f, 2f))
                                .clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.12f))
                                .border(if (p == state.page) 2.dp else 1.dp, Color.White.copy(alpha = if (p == state.page) 0.9f else 0.3f), RoundedCornerShape(16.dp))
                                .clickable { close(); state.goTo(scope, p) }
                                .semantics {
                                    contentDescription = t("Seite ${p + 1}", "Page ${p + 1}") + if (p == s.homePage.coerceIn(0, pages - 1)) t(", Startseite", ", home page") else ""
                                },
                        ) { MiniPage(items.filter { it.onDesktop && it.page == p }, s, state.stackIndex) }
                        // Gesperrt gar keine Knöpfe zum Bearbeiten, nur das Zeichen der Startseite; gleiche Höhe, damit nichts springt
                        if (locked) Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                            if (p == s.homePage.coerceIn(0, pages - 1)) Icon(Ic.Home, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        // Ein ausgegrauter Knopf (Rand, letzte Seite) nimmt die Berührung nicht an: sie schlösse sonst die ganze Übersicht
                        else Row(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            MiniButton(Modifier.weight(1f), Ic.Left, t("Seite nach links", "Move page left"), p > 0) { Store.edit { Layout.swapPages(it, p, p - 1) }; followHome(p, p - 1) }
                            MiniButton(Modifier.weight(1f), Ic.Home, t("Als Startseite", "Set as home page"), true, active = p == s.homePage.coerceIn(0, pages - 1)) { Store.update { it.copy(homePage = p) } }
                            MiniButton(Modifier.weight(1f), Ic.Trash, t("Seite entfernen", "Remove page"), pages > 1) { if (items.any { it.onDesktop && it.page == p }) confirm = p else remove(p) }
                            MiniButton(Modifier.weight(1f), Ic.Chevron, t("Seite nach rechts", "Move page right"), p < pages - 1) { Store.edit { Layout.swapPages(it, p, p + 1) }; followHome(p, p + 1) }
                        }
                    }
                }
                if (pages < Settings.MAX_PAGES && !locked) item {
                    Box(
                        Modifier.padding(8.dp).fillMaxWidth().aspectRatio((state.geo.grid.width / state.geo.grid.height.coerceAtLeast(1f)).coerceIn(0.3f, 2f))
                            .clip(RoundedCornerShape(16.dp)).border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            .clickable { setPages(pages + 1) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Ic.Plus, t("Seite hinzufügen", "Add page"), tint = Color.White, modifier = Modifier.size(36.dp)) }
                }
            }
        }
    }
    confirm?.let { p ->
        HomeTheme {
            GimboDialog(
                onDismissRequest = { confirm = null },
                title = { Text(t("Seite ${p + 1} entfernen?", "Remove page ${p + 1}?")) },
                text = { Text(t("Alles auf dieser Seite wird mit entfernt (Apps bleiben installiert).", "Everything on this page is removed too (apps stay installed).")) },
                confirmButton = { DialogButton(t("Entfernen", "Remove"), onClick = { remove(p); confirm = null }) },
                dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = { confirm = null }) },
            )
        }
    }
}

/** Startseite wandert mit, wenn ihre Seite verschoben wird. */
private fun followHome(a: Int, b: Int) = Store.update { s ->
    when (s.homePage) { a -> s.copy(homePage = b); b -> s.copy(homePage = a); else -> s }
}

private fun removePage(p: Int, pages: Int) {
    Store.edit { Layout.removePage(it, p) }
    Widgets.cleanup()
    Store.update { s ->
        // Wie beim Aufräumen leerer Seiten: die nachrückende Seite wird Startseite
        val home = when { s.homePage == p -> p.coerceAtMost(pages - 2).coerceAtLeast(0); s.homePage > p -> s.homePage - 1; else -> s.homePage }
        s.copy(pages = (pages - 1).coerceAtLeast(1), homePage = home)
    }
}

@Composable
private fun MiniButton(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, active: Boolean = false, onClick: () -> Unit) {
    // Tippfläche: ein Viertel der Breite und 48 dp hoch (mehr Breite gibt die Spalte nicht her), sichtbar bleibt der 36-dp-Kreis
    Box(
        modifier.height(48.dp)
            .clickable(null, androidx.compose.material3.ripple(bounded = false, radius = 18.dp), enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            // TalkBack: sonst nur „Schaltfläche“, Entfernen klänge wie Verschieben
            .semantics { contentDescription = label; if (active) selected = true },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(if (active) Color.White else Color.White.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (active) Color(0xFF4A68C9) else Color.White.copy(alpha = if (enabled) 0.95f else 0.3f), modifier = Modifier.size(20.dp))
        }
    }
}

/** Verkleinerte Seite: Symbole an ihren Plätzen, Widgets als Bild (Fläche, solange es noch keins gibt). */
@Composable
private fun MiniPage(items: List<Item>, s: Settings, stackIndex: Map<Long, Int>) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
        val cw = maxWidth / s.grid.cols
        val ch = maxHeight / s.grid.rows
        val icon = minOf(cw, ch) * s.unit * 0.7f
        val px = (icon.value * LocalDensity.current.density).roundToInt().coerceAtLeast(8)
        val all = Store.items.value
        for (it in items) Box(Modifier.offset(cw * it.x, ch * it.y).size(cw * it.w, ch * it.h), contentAlignment = Alignment.Center) {
            if (it.kind == Kind.WIDGET) {
                // Bei einem Stapel das Widget, das gerade zu sehen ist
                val wid = Layout.shownInStack(all, it, stackIndex[it.id] ?: 0).widget
                // Erst das gemerkte Bild (im Aufbau billig), nach dem ersten Bild auffrischen: neu gezeichnet wird nur ein geändertes Widget
                var shot by remember(wid) { mutableStateOf(if (it.isSearchBar) null else Widgets.lastShot(wid)?.asImageBitmap()) }
                if (!it.isSearchBar) { val id = wid; LaunchedEffect(id) { androidx.compose.runtime.withFrameNanos { }; Widgets.shot(id)?.let { b -> shot = b.asImageBitmap() } } }
                val img = shot
                if (it.isSearchBar) Box(Modifier.fillMaxWidth().padding(horizontal = 3.dp).height(minOf(ch * it.h, 14.dp)).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
                else if (img != null) Image(img, null, Modifier.fillMaxSize().padding(2.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                else Box(Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.3f)))
            }
            else ItemFace(it, all, IconSpec(icon, px), label = false, badges = false)
        }
    }
}

/** Eine App den Gruppen (Tabs der Schublade) zuordnen. */
@Composable
fun GroupDialog(app: AppInfo, onClose: () -> Unit) {
    val s = Store.settings.value
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = MaterialTheme.colorScheme
    var newName by remember { mutableStateOf("") }
    GimboDialog(
        onDismissRequest = onClose,
        title = { Text(Apps.label(app)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((name, apps) in shownGroups(s)) Row(
                    Modifier.fillMaxWidth().toggleable(app.key in apps, role = androidx.compose.ui.semantics.Role.Checkbox) { toggleGroup(name, app.key) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(app.key in apps, null, Modifier.minimumInteractiveComponentSize(),
                        colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = Accent))
                    Text(name, color = c.onSurface, fontSize = 15.sp)
                }
                if (s.groups.size < 20) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(newName, { newName = it.take(30) }, singleLine = true, label = { Text(t("Neue Gruppe", "New group")) }, modifier = Modifier.weight(1f))
                    TextButton({
                        val n = newName.trim()
                        if (n.isNotEmpty() && s.groups.none { it.first == n }) Store.update { it.copy(groups = it.groups + (n to setOf(app.key))) }
                        if (!groupNameTaken(ctx, s, n)) newName = ""
                    }) { Text(t("Anlegen", "Add")) }
                }
            }
        },
        confirmButton = { DialogButton(t("Fertig", "Done"), onClick = onClose) },
        scroll = false,
    )
}

/** Mehrere Apps auf einmal wählen (Ordner, Gruppen), mit Suche; ausgeblendete Apps sind dabei und so gekennzeichnet.
 *  Gewählte stehen oben in ihrer Reihenfolge; neu Angehakte kommen beim Übernehmen hinten dazu. */
@Composable
fun AppSelectDialog(title: String, selected: List<String>, onDismiss: () -> Unit, onDone: (List<AppInfo>) -> Unit) {
    val s = Store.settings.value
    val sel = remember(selected) { selected.distinct() }
    // Geschützte ausgeblendete Apps zeigt nur die entsperrte Liste, auch schon gewählte nicht; die Aufrufer behalten sie
    val all = Apps.list.value.let { l -> if (hiddenLocked()) l.filter { it.key !in s.hidden } else l }
    // Auswahl und Suche überstehen das Drehen der Einstellungen
    var chosen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(sel.filter { k -> all.any { it.key == k } }) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Nach dem Sperren nur zählen, was noch zu sehen ist (und übernommen wird)
    val count = remember(all, chosen) { val keys = all.mapTo(HashSet()) { it.key }; chosen.count { it in keys } }
    // Reihenfolge beim Öffnen festhalten, damit beim Anhaken nichts springt
    val ordered = remember(all) {
        val byKey = all.associateBy { it.key }
        val first = sel.mapNotNull { byKey[it] }
        first + all.filter { it.key !in sel }.sortedWith(compareBy(java.text.Collator.getInstance()) { Apps.label(it) })
    }
    GimboDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            SecureWhileHiddenShown()
            AppSelectList(ordered, chosen, query, { query = it }) { k -> chosen = if (k in chosen) chosen - k else chosen + k }
        },
        confirmButton = { DialogButton(t("Übernehmen ($count)", "Apply ($count)"), onClick = {
            val byKey = all.associateBy { it.key }
            onDone(chosen.mapNotNull { byKey[it] })
        }) },
        dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = onDismiss) },
        scroll = false,
    )
}

/** Inhalt von [AppSelectDialog]; eigene Funktion, damit die README-Bilder ihn ohne Fenster zeichnen. */
@Composable
fun AppSelectList(ordered: List<AppInfo>, chosen: List<String>, query: String, onQuery: (String) -> Unit, onToggle: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val s = Store.settings.value
    val px = with(LocalDensity.current) { 36.dp.roundToPx() }
    val shown = remember(ordered, query) { Search.filter(ordered, query) { Apps.label(it) } }
    Column {
        OutlinedTextField(query, { onQuery(it.take(40)) }, singleLine = true, label = { Text(t("Suchen", "Search")) }, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
            items(shown, key = { it.key }) { a ->
                val on = a.key in chosen
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { onToggle(a.key) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconImage(appIcon(a.pkg, a.cls, a.serial, px), IconSpec(36.dp, px))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(Apps.label(a), color = c.onSurface, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (a.key in s.hidden) Text(t("Ausgeblendet", "Hidden"), color = c.onSurfaceVariant, fontSize = 12.sp)
                    }
                    androidx.compose.material3.Checkbox(on, null, colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = Accent))
                }
            }
        }
    }
}

/** Apps eines Ordners des Startbildschirms wählen. */
@Composable
fun FolderAppsDialog(folderId: Long, onClose: () -> Unit) {
    val items = Store.items.value
    val folder = items.firstOrNull { it.id == folderId && it.kind == Kind.FOLDER } ?: run { onClose(); return }
    val selected = remember(folderId) { Layout.children(items, folderId).filter { it.kind == Kind.APP }.map { it.appKey } }
    AppSelectDialog(itemLabel(folder).ifBlank { t("Ordner", "Folder") }, selected, onClose) { apps ->
        // Nur Apps, die die Liste zeigen konnte, dürfen wegfallen (pausiertes Arbeitsprofil, ausgehängter Speicher, gesperrte ausgeblendete)
        val known = Apps.list.value.map { it.key }.toSet().let { k -> if (hiddenLocked()) k - Store.settings.value.hidden else k }
        Store.edit { tidyPages(Layout.setFolderApps(it, folderId, apps.map { a -> Triple(a.pkg, a.cls, a.serial) }, known)) }
        onClose()
    }
}

/** Vor dem Löschen einer Gruppe fragen, in den Einstellungen und im Menü der App-Übersicht. */
@Composable
fun RemoveGroupDialog(name: String, onClose: () -> Unit) {
    GimboDialog(
        onDismissRequest = onClose,
        title = { Text(t("Gruppe „$name“ löschen?", "Delete group “$name”?")) },
        text = { Text(t("Die Apps bleiben, nur die Gruppe, ihre Zuordnungen und ihre Farbe gehen.", "The apps stay; only the group, its assignments and its color go.")) },
        confirmButton = { DialogButton(t("Löschen", "Delete"), onClick = {
            onClose()
            Store.update { it.copy(groups = it.groups.filter { g -> g.first != name }, icons = it.icons - groupKey(name)) }
        }) },
        dismissButton = { DialogButton(t("Abbrechen", "Cancel"), primary = false, onClick = onClose) },
    )
}

/** Apps einer Gruppe der App-Übersicht wählen; eine automatische Gruppe wird dadurch zur eigenen. */
@Composable
fun GroupAppsDialog(name: String, onClose: () -> Unit) {
    val s = Store.settings.value
    val selected = remember(name) {
        (s.groups.firstOrNull { it.first == name }?.second ?: drawerGroups(Apps.list.value, s).firstOrNull { it.first == name }?.second ?: emptySet()).toList()
    }
    AppSelectDialog(name, selected, onClose) { apps ->
        val known = Apps.list.value.map { it.key }.toSet()
        // Nicht gezeigte bleiben: Apps, die gerade fehlen, und gesperrte ausgeblendete
        val keys = apps.map { it.key }.toSet() + selected.filter { it !in known || (hiddenLocked() && it in s.hidden) }
        // Aus einer automatischen Gruppe wird eine eigene: höchstens 20 wie überall (mehr verlöre der nächste Start)
        if (s.groups.none { it.first == name } && s.groups.size >= 20) Apps.toast(Apps.context, t("Höchstens 20 eigene Gruppen", "At most 20 own groups"))
        else Store.update { st ->
            if (st.groups.any { it.first == name }) st.copy(groups = st.groups.map { if (it.first == name) name to keys else it })
            else st.copy(groups = (st.groups + (name to keys)).take(20))
        }
        onClose()
    }
}

fun toggleGroup(name: String, key: String) = Store.update { s ->
    s.copy(groups = s.groups.map { (n, a) -> if (n == name) n to (if (key in a) a - key else a + key) else n to a })
}

/**
 * Bildauswahl für ein eigenes Symbol: beendet Android Gimbo Home währenddessen (wenig Speicher), kommt das Ergebnis nie an
 * und der Dialog ist weg. Dann beim nächsten Start ein Hinweis statt stillem Verlust.
 */
internal object ImagePick {
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("home", android.content.Context.MODE_PRIVATE)
    fun start(ctx: android.content.Context) = prefs(ctx).edit { putLong("imagePick", System.currentTimeMillis()) }
    fun done(ctx: android.content.Context) = prefs(ctx).edit { remove("imagePick") }
    /** Begonnen, aber nie beendet (höchstens eine Stunde her); setzt sich dabei zurück. */
    fun lost(ctx: android.content.Context): Boolean {
        val at = prefs(ctx).getLong("imagePick", 0L)
        if (at == 0L) return false
        done(ctx)
        return System.currentTimeMillis() - at in 0..3_600_000L
    }
}
