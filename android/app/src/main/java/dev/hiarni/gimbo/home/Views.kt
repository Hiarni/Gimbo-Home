package dev.hiarni.gimbo.home

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.offset
import android.appwidget.AppWidgetHostView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.abs
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** Symbolgröße: einmal berechnet, überall gleich (Startbildschirm, Dock, Ordner, Schublade): ein Cache-Eintrag je App. */
data class IconSpec(val dp: Dp, val px: Int)

/** Eigener Symbolstil eines Bereichs (Dock, Ordner); leer = wie überall. */
val LocalIconStyle = androidx.compose.runtime.staticCompositionLocalOf { "" }

/** Liegen die Symbole hier auf hellem Grund? Auf dem Hintergrundbild nie (auch die Namen sind dort weiß). */
val LocalOnLight = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Hell genug, dass „Schwebend“ kräftige Farben braucht. */
fun lightGround(c: Color) = c.alpha >= 0.5f && c.luminance() > 0.5f

/** Symbolstil dieses Bereichs für die Symbol-Lader; null = wie überall. [own]: eigenes Symbol, dessen Aussehen hier ebenso auf hellem Grund liegen kann. */
@Composable
fun iconArea(own: String? = null): String? {
    val area = LocalIconStyle.current
    val style = IconStyle.resolve(area, Store.settings.value.iconPack).let { if (own == null) it else IconLook.parse(own).style(it) }
    return IconStyle.onLight(style, LocalOnLight.current).takeIf { it != style } ?: area.ifEmpty { null }
}

val LabelStyle = TextStyle(
    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
    shadow = Shadow(Color(0xAA000000), Offset(0f, 1.5f), 4f),
)

fun itemLabel(item: Item): String = when (item.kind) {
    Kind.FOLDER -> item.label?.takeIf { it.isNotBlank() } ?: t("Ordner", "Folder")
    Kind.APP -> Store.settings.value.names["${item.pkg}/${item.cls}#${item.user}"]
        ?: Apps.find(item.pkg, item.cls, item.user)?.label ?: ""
    Kind.SHORTCUT -> item.label.orEmpty()
    Kind.ACTION -> item.label?.takeIf { it.isNotBlank() } ?: Actions.short(item.shortcut.orEmpty())
    Kind.WIDGET -> ""
}

/** [item]: eigenes Symbol nur an dieser Stelle ([Item.icon]), geht dem der App vor. */
@Composable
fun appIcon(pkg: String, cls: String, serial: Long, px: Int, item: String? = null): Icon? {
    val gen = Icons.generation.intValue
    // Nur der Stand dieses Pakets, nicht die ganze App-Liste: ein Update einer App startet nicht jeden Symbol-Lader neu
    val ver = Icons.version(pkg)
    val area = iconArea(item ?: Store.settings.value.icons["$pkg/$cls#$serial"])
    // Das alte Bild bleibt nur bei derselben App stehen (Stil, Update): rückt an diesen Platz eine andere, gehört es ihr nicht
    val icon by androidx.compose.runtime.key(pkg, cls, serial) { produceState(Icons.cached(Icons.appKey(pkg, cls, serial, px, area, item)), px, gen, ver, area, item) {
        value = Icons.app(pkg, cls, serial, px, area, item) ?: value
        // Noch kein Symbol (App noch nicht gefunden, Arbeitsprofil gesperrt): mit jeder neuen App-Liste noch einmal versuchen
        if (value == null) androidx.compose.runtime.snapshotFlow { Apps.list.value }.drop(1).first { Icons.app(pkg, cls, serial, px, area, item)?.also { value = it } != null }
    } }
    return icon
}

@Composable
fun shortcutIcon(pkg: String, id: String, serial: Long, px: Int, look: String? = null): Icon? {
    val gen = Icons.generation.intValue
    val ver = Apps.shortcutsVersion.intValue
    val own = Icons.version(pkg)
    val area = iconArea(look)
    val icon by androidx.compose.runtime.key(pkg, id, serial) { produceState(Icons.cached(Icons.shortcutKey(pkg, id, serial, px, area, look)), px, gen, ver, own, area, look) {
        value = Icons.shortcut(pkg, id, serial, px, area, look) ?: value
    } }
    return icon
}

/** Symbol einer Verknüpfung: fremdes Bild, eigenes Aussehen oder das der App. */
@Composable
fun shortcutFace(item: Item, px: Int): Icon? {
    val look = item.icon?.takeIf { it.startsWith(IconLook.LOOK) }
    return customIcon(item.icon.takeIf { look == null }, px) ?: shortcutIcon(item.pkg, item.shortcut.orEmpty(), item.user, px, look)
}

@Composable
fun customIcon(spec: String?, px: Int): Icon? = customIconOrGone(spec, px).first

/** Dazu, ob es das Bild nicht mehr gibt (Icon-Paket, App oder Datei weg) statt nur noch nicht geladen. */
@Composable
fun customIconOrGone(spec: String?, px: Int): Pair<Icon?, Boolean> {
    // Immer gleich viele Compose-Aufrufe (kein frühes return davor); aus dem Speicher sofort, sonst im Hintergrund laden
    val gen = Icons.generation.intValue
    val area = iconArea(spec)
    var icon by remember(spec, px, area) { mutableStateOf(spec?.let { Icons.cached(Icons.customKey(it, px, area)) }) }
    var gone by remember(spec, px) { mutableStateOf(false) }
    LaunchedEffect(spec, px, area, gen) { if (spec != null) { val i = Icons.custom(spec, px, area); if (i != null) icon = i; gone = i == null } }
    return if (spec == null) null to false else icon to (gone && icon == null)
}

private val fonts = HashMap<String, FontFamily>()

/** Schriftart der Namen (Systemschriften, auf jedem Gerät vorhanden). */
fun labelFamily(): FontFamily = Store.settings.value.labelFont.let { f ->
    fonts.getOrPut(f) {
        when (f) {
            "light" -> FontFamily(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL))
            "condensed" -> FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))
            "serif" -> FontFamily.Serif
            "mono" -> FontFamily.Monospace
            "casual" -> FontFamily(android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL))
            else -> FontFamily.Default
        }
    }
}

fun labelWeight(): FontWeight = when (Store.settings.value.labelWeight) {
    "normal" -> FontWeight.Normal
    "bold" -> FontWeight.Bold
    else -> FontWeight.Medium
}

@Composable
fun homeLabelStyle(): TextStyle {
    val s = Store.settings.value
    val dark = s.labelColor == "dark"
    return LabelStyle.copy(
        color = if (dark) Color(0xFF1B2030) else Color.White,
        fontSize = (12f * s.labelSize / 100f).sp,
        fontFamily = labelFamily(),
        fontWeight = labelWeight(),
        shadow = if (!s.labelShadow) null else if (dark) Shadow(Color(0x66FFFFFF), Offset(0f, 1f), 3f) else Shadow(Color(0xAA000000), Offset(0f, 1.5f), 4f),
    )
}

/** Form der Symbole als Compose-Form (für Aktionen und Ordner, passend zur Symbolform). */
fun iconShape(dp: Dp): androidx.compose.ui.graphics.Shape = shapeOf(Store.settings.value.shape)

/** Dieselbe Form wie beim Zuschneiden der Symbole ([Icons.shapePath]), je Name nur einmal gebaut. */
fun shapeOf(name: String): androidx.compose.ui.graphics.Shape = shapes.getOrPut(name) {
    if (name == "circle") CircleShape
    else androidx.compose.foundation.shape.GenericShape { size, _ ->
        // „system“ fragt die Maske bei jedem Zeichnen neu ab: ändert der Nutzer die Symbolform im System, folgt sie sofort
        val m = android.graphics.Matrix().apply { setScale(size.width / 100f, size.height / 100f) }
        addPath(android.graphics.Path(Icons.shapePath(name, 100f)).apply { transform(m) }.asComposePath())
    }
}

private val shapes = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.graphics.Shape>()

@Composable
fun IconImage(icon: Icon?, spec: IconSpec, badge: Int = 0) {
    Box(Modifier.size(spec.dp)) {
        if (icon != null) IconPic(icon, Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(spec.dp * 0.08f).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
        if (badge > 0) Badge(badge, icon?.color?.let { Color(it) }, spec.dp)
    }
}

/** Bild eines Symbols in seiner eigenen Größe; über 100 % ragt es über den Platz hinaus, statt ihn zu verschieben. */
@Composable
fun IconPic(icon: Icon, modifier: Modifier) =
    Image(icon.bitmap, null, if (icon.scale == 1f) modifier else modifier.graphicsLayer { scaleX = icon.scale; scaleY = icon.scale })

/** Punkt in der Akzentfarbe, solange ein Update von Gimbo Home bereitsteht. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.UpdateDot(iconDp: Dp) {
    if (Updater.state !is UpdateState.Available) return
    Box(Modifier.align(Alignment.TopEnd).size(iconDp * 0.26f).clip(CircleShape).background(Color(0xFF4A68C9)).border(1.5.dp, Color.White, CircleShape))
}

/** Farbe der Marke: wie eingestellt, „app“ = Hauptfarbe des Symbols. */
fun badgeColor(app: Color?, name: String = Store.settings.value.badgeColor): Color = when (name) {
    "red" -> Color(0xFFE5484D)
    "orange" -> Color(0xFFF08A24)
    "yellow" -> Color(0xFFF2C230)
    "accent" -> Color(0xFF4A68C9)
    "blue" -> Color(0xFF2F8CF0)
    "green" -> Color(0xFF2FA36B)
    "teal" -> Color(0xFF14A3A3)
    "purple" -> Color(0xFF8B5CF6)
    "pink" -> Color(0xFFE5579A)
    "white" -> Color.White
    "black" -> Color(0xFF1B1D22)
    else -> app ?: Color(0xFF4A68C9)
}

/** Marke als Punkt oder Zahl, wie eingestellt (Ecke, Lage zum Rand, Größe, Form, Füllung, Farbe, Ring). */
@Composable
fun androidx.compose.foundation.layout.BoxScope.Badge(count: Int, appColor: Color?, iconDp: Dp, s: Settings = Store.settings.value) {
    val color = badgeColor(appColor, s.badgeColor)
    val light = color.luminance() > 0.5f
    val k = s.badgeSize / 100f
    val number = s.badges == "count"
    val h = iconDp * (if (number) 0.36f else 0.26f) * k
    val align = when (s.badgePos) { "topStart" -> Alignment.TopStart; "bottomEnd" -> Alignment.BottomEnd; "bottomStart" -> Alignment.BottomStart; else -> Alignment.TopEnd }
    // Lage zum Rand: innen bündig, mittig auf dem Rand oder fast ganz außerhalb
    val shift = when (s.badgeEdge) { "edge" -> 0.4f; "outside" -> 0.7f; else -> 0f } * h.value
    val sx = if (s.badgePos.endsWith("End")) shift else -shift
    val sy = if (s.badgePos.startsWith("top")) -shift else shift
    val shape = when (s.badgeShape) { "rounded" -> RoundedCornerShape(h * 0.3f); "square" -> RoundedCornerShape(h * 0.12f); else -> CircleShape }
    val (fill, ink, edge) = when (s.badgeStyle) {
        // Helle Farben (Weiß, Gelb) hätten auf heller Füllung keine lesbare Zahl: dann dunkle Schrift und feiner dunkler Rand
        "soft" -> if (light) Triple(androidx.compose.ui.graphics.lerp(color, Color.White, 0.5f), Color(0xFF1B2030), Color(0x33000000))
            else Triple(androidx.compose.ui.graphics.lerp(color, Color.White, 0.78f), androidx.compose.ui.graphics.lerp(color, Color.Black, 0.25f), color.copy(alpha = 0.5f))
        "outline" -> if (light) Triple(Color.White, Color(0xFF1B2030), Color(0x33000000))
            else Triple(Color.White, androidx.compose.ui.graphics.lerp(color, Color.Black, 0.1f), color)
        else -> Triple(color, if (light) Color(0xFF1B2030) else Color.White, if (light) Color(0x33000000) else Color.White)
    }
    val ring = when {
        s.badgeStyle == "outline" -> Modifier.border(2.dp, edge, shape)
        s.badgeRing -> Modifier.border(1.5.dp, edge, shape)
        else -> Modifier
    }
    val glow = if (s.badgeStyle == "glow") Modifier.shadow(6.dp, shape, ambientColor = color, spotColor = color) else Modifier
    val base = Modifier.align(align).offset(sx.dp, sy.dp).then(glow)
    if (number) {
        Box(
            base.sizeIn(minWidth = h, minHeight = h).clip(shape).background(fill).then(ring).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Zeilenhöhe wie die Schrift: die 24 sp des Themes machten die runde Marke oval
            val size = (iconDp.value * 0.2f * k).coerceIn(8f, 16f)
            Text(if (count > 99) "99+" else count.toString(), color = ink, fontSize = size.sp, lineHeight = (size * 1.1f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        Box(base.size(h).clip(shape).background(fill).then(ring), contentAlignment = Alignment.Center) {
            // Zart und Umriss: kleiner Kern in der Farbe, damit der Punkt nicht leer wirkt
            if (s.badgeStyle == "soft" || s.badgeStyle == "outline") Box(Modifier.size(h * 0.42f).clip(shape).background(color))
        }
    }
}

fun badgeOf(item: Item, counts: Map<String, Int>, items: List<Item>): Int {
    val s = Store.settings.value
    if (s.badges == "off") return 0
    return when (item.kind) {
        Kind.APP, Kind.SHORTCUT -> counts[Badges.key(item.pkg, item.user)] ?: 0
        // Ordner: Summe des Inhalts, jede App nur einmal
        Kind.FOLDER -> if (!s.badgeFolders) 0 else Layout.children(items, item.id).map { Badges.key(it.pkg, it.user) }.distinct().sumOf { counts[it] ?: 0 }
        Kind.WIDGET, Kind.ACTION -> 0
    }
}

/** Aktion als Symbol: helle Fläche in Symbolform mit dem Zeichen der Aktion (oder eigenes Bild). */
@Composable
fun ActionIcon(item: Item, spec: IconSpec) {
    val custom = customIcon(item.icon, spec.px)
    if (custom != null) { IconImage(custom, spec); return }
    // Im gewählten Symbolstil, damit Aktionen zwischen den Apps nicht herausfallen
    val style = IconStyle.resolve(LocalIconStyle.current, Store.settings.value.iconPack)
    val (bg, fg) = when (style) {
        IconStyle.MONO -> IconStyle.mono(Store.settings.value.monoColor, isDark())
        IconStyle.PASTEL -> IconStyle.pastel(225f)
        IconStyle.GRAY -> IconStyle.bw(Store.settings.value.bwTone, isDark())
        else -> 0xF0FFFFFF.toInt() to 0xFF4A68C9.toInt()
    }
    if (style == IconStyle.FLOAT || style == IconStyle.DUSK) { GimboAction(item, spec, style == IconStyle.DUSK); return }
    Box(Modifier.size(spec.dp).padding(spec.dp * 0.04f).clip(iconShape(spec.dp)).background(Color(bg)), contentAlignment = Alignment.Center) {
        Icon(Actions.icon(item.shortcut.orEmpty()), null, tint = Color(fg), modifier = Modifier.size(spec.dp * 0.5f))
    }
}

/** Aktion in „Abendlicht“ (dunkle Kachel) oder „Schwebend“ (nur das Zeichen, größer). */
@Composable
private fun GimboAction(item: Item, spec: IconSpec, tile: Boolean) {
    val tone = GimboIcons.TONES.getValue("violet")
    val brush = remember { androidx.compose.ui.graphics.Brush.linearGradient(*GimboIcons.DUSK.mapIndexed { i, c -> GimboIcons.DUSK_AT[i] to Color(c) }.toTypedArray()) }
    val shape = iconShape(spec.dp)
    Box(if (tile) Modifier.size(spec.dp).clip(shape).background(brush).border(1.dp, Color.White.copy(alpha = 0.13f), shape) else Modifier.size(spec.dp), contentAlignment = Alignment.Center) {
        Icon(Actions.icon(item.shortcut.orEmpty()), null, tint = if (tile) Color(0xFFF1F3FD) else Color(if (LocalOnLight.current) tone.mid else tone.light), modifier = Modifier.size(spec.dp * if (tile) 0.54f else 0.78f))
    }
}

/** Symbolstil des Bereichs, in dem [item] liegt, wie ihn Dock und Ordnerfenster setzen (für Kopien außerhalb: gezogenes Symbol, Bearbeiten). */
fun areaStyle(item: Item, items: List<Item>, s: Settings = Store.settings.value): String = when {
    item.inDock -> s.dockIcons
    item.inFolder -> s.folderIcons.ifEmpty { if (items.firstOrNull { it.id == item.container }?.inDock == true) s.dockIcons else "" }
    else -> ""
}

/** Symbol mit Beschriftung für App, Verknüpfung, Aktion oder Ordner. */
@Composable
fun ItemFace(item: Item, items: List<Item>, spec: IconSpec, label: Boolean, modifier: Modifier = Modifier, style: TextStyle? = null, badges: Boolean = true,
    /** Breite für den Namen (dp), begrenzt große Systemschrift. */ cell: Float = spec.dp.value * 1.4f) {
    // Nur dieses Symbol beobachtet seine Zahl: eine geänderte Marke baut nicht alle Symbole aller Seiten neu auf
    val badge by remember(item, items, badges) { derivedStateOf { if (badges) badgeOf(item, Badges.counts.value, items) else 0 } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when (item.kind) {
            Kind.APP -> Box(Modifier.size(spec.dp)) {
                IconImage(appIcon(item.pkg, item.cls, item.user, spec.px, item.icon), spec, badge)
                if (badge == 0 && item.pkg == BuildConfig.APPLICATION_ID) UpdateDot(spec.dp)
            }
            Kind.SHORTCUT -> {
                val ic = shortcutFace(item, spec.px)
                Box(Modifier.size(spec.dp)) {
                    IconImage(ic, spec, badge)
                    // Kleines App-Symbol unten rechts (wie Pixel) kennzeichnet eine Verknüpfung
                    val owner = Apps.entryOf(item.pkg, item.user)
                    if (owner != null && (item.icon == null || item.icon.startsWith(IconLook.LOOK))) appIcon(owner.pkg, owner.cls, owner.serial, spec.px)?.let {
                        Image(it.bitmap, null, Modifier.size(spec.dp * 0.38f).align(Alignment.BottomEnd))
                    }
                }
            }
            Kind.ACTION -> Box(Modifier.size(spec.dp)) {
                ActionIcon(item, spec)
                if (item.shortcut == Action.SETTINGS) UpdateDot(spec.dp)
            }
            Kind.FOLDER -> FolderIcon(item, items, spec, badge)
            Kind.WIDGET -> Unit
        }
        if (label) {
            val text = when (item.kind) {
                Kind.SHORTCUT -> item.label?.takeIf { it.isNotBlank() } ?: shortcutIcon(item.pkg, item.shortcut.orEmpty(), item.user, spec.px)?.label.orEmpty()
                else -> itemLabel(item)
            }
            NameScale(cell, Store.settings.value.labelSize) {
                Text(text, style = style ?: homeLabelStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
            }
        }
    }
}

/** Farbe eines Ordners: eigene oder die Grundfarbe aus den Einstellungen. */
fun folderColor(folder: Item): Color? = folder.icon?.takeIf { Layout.COLOR.matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }

/** Form des Ordnersymbols: eigene Wahl oder wie die App-Symbole. */
fun folderShape(dp: Dp, s: Settings = Store.settings.value): androidx.compose.ui.graphics.Shape = if (s.folderShape == "icon") shapeOf(s.shape) else shapeOf(s.folderShape)

/** Ordner: Fläche in Form mit Vorschau als Raster (2 × 2 oder 3 × 3), Stapel oder nur Ordnerzeichen. */
@Composable
fun FolderIcon(folder: Item, items: List<Item>, spec: IconSpec, badge: Int, s: Settings = Store.settings.value) =
    androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides s.folderIcons.ifEmpty { LocalIconStyle.current }, LocalOnLight provides folderOnLight(folder, s, folderPlate(folder, s), LocalOnLight.current)) {
        FolderIconBody(folder, items, spec, badge, s)
    }

/** Fläche des Ordnersymbols. */
@Composable
private fun folderPlate(folder: Item, s: Settings): Color = folderColor(folder)?.copy(alpha = 0.85f) ?: when (s.folderBg) {
    "dark" -> Color.Black.copy(alpha = 0.42f)
    "light" -> Color.White.copy(alpha = 0.9f)
    "black" -> Color(0xFF15161A).copy(alpha = 0.88f)
    "accent" -> Accent.copy(alpha = 0.85f)
    "none" -> Color.Transparent
    else -> Color.White.copy(alpha = 0.32f)
}

/** Heller Grund für die Symbole im Ordner: seine Fläche, wenn sie deckt; ohne Fläche (Stapel, Deckblatt, Glas, keine) der Grund dahinter. */
internal fun folderOnLight(folder: Item, s: Settings, plate: Color, around: Boolean): Boolean =
    if (folder.cover || s.folderStyle == "stack" || plate.alpha < 0.4f) around else plate.luminance() > 0.5f

@Composable
private fun FolderIconBody(folder: Item, items: List<Item>, spec: IconSpec, badge: Int, s: Settings) {
    val kids = Layout.children(items, folder.id)
    val d = spec.dp * (s.folderScale / 100f)
    val shape = folderShape(d, s)
    val bg = folderPlate(folder, s)
    @Composable
    fun kidIcon(k: Item, px: Int): Icon? = when (k.kind) {
        Kind.SHORTCUT -> shortcutFace(k, px)
        else -> appIcon(k.pkg, k.cls, k.user, px, k.icon)
    }
    val plate = Modifier.fillMaxSize().clip(shape).background(bg)
        .then(if (s.folderBorder) Modifier.border(1.dp, Color.White.copy(alpha = 0.65f), shape) else Modifier)
    // Zeichen auf heller Fläche dunkel, sonst weiß
    val mark = if (s.folderBg == "light" && folderColor(folder) == null) Color(0xFF3A4050) else Color.White
    Box(Modifier.size(spec.dp)) {
        // requiredSize: über 100 % darf das Ordnersymbol größer als der Platz des Symbols werden
        Box(Modifier.requiredSize(d).align(Alignment.Center)) {
            val cover = if (folder.cover) kids.firstOrNull() else null
            val own = folder.icon?.takeIf { !Layout.COLOR.matches(it) }
            // Gibt es das eigene Bild nicht mehr, sieht der Ordner aus wie ohne (sonst bliebe nur das kleine Zeichen)
            val (image, gone) = customIconOrGone(own, spec.px)
            if (own != null && !gone) {
                image?.let { IconPic(it, Modifier.fillMaxSize()) }
                Box(Modifier.align(Alignment.BottomEnd).size(d * 0.36f).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                    Icon(Ic.Folder, null, tint = Color.White, modifier = Modifier.size(d * 0.22f))
                }
            } else if (cover != null) {
                kidIcon(cover, spec.px)?.let { IconPic(it, Modifier.fillMaxSize()) }
                Box(Modifier.align(Alignment.BottomEnd).size(d * 0.36f).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                    Icon(Ic.Folder, null, tint = Color.White, modifier = Modifier.size(d * 0.22f))
                }
            } else when (s.folderStyle) {
                "stack" -> {
                    // Die ersten drei leicht versetzt übereinander, vorne das erste
                    // Mittig, egal ob ein, zwei oder drei Symbole
                    val mid = (minOf(kids.size, 3) - 1) / 2f
                    for ((i, k) in kids.take(3).withIndex().reversed()) {
                        val ic = kidIcon(k, spec.px)
                        if (ic != null) IconPic(ic, Modifier.size(d * 0.72f).align(Alignment.Center)
                            .offset(x = d * (0.13f * (i - mid)), y = d * (0.07f * (mid - i))).graphicsAlpha(1f - 0.25f * i))
                    }
                }
                "plain" -> Box(plate, contentAlignment = Alignment.Center) {
                    Icon(Ic.Folder, null, tint = mark, modifier = Modifier.size(d * 0.5f))
                }
                // Fächer: bis zu drei Symbole, unten gemeinsam angesetzt und gespreizt
                "fan" -> Box(plate) {
                    val shown = kids.take(3)
                    val mid = (shown.size - 1) / 2f
                    for ((i, k) in shown.withIndex().reversed()) {
                        val ic = kidIcon(k, spec.px) ?: continue
                        val o = i - mid
                        IconPic(ic, Modifier.size(d * 0.44f).align(Alignment.Center)
                            .offset(x = d * 0.2f * o, y = d * (0.04f + 0.07f * abs(o)))
                            .graphicsLayer { rotationZ = 16f * o })
                    }
                }
                // Groß und klein: die erste App groß, drei weitere klein daneben
                "big" -> Box(plate.padding(d * 0.12f)) {
                    kids.firstOrNull()?.let { k -> kidIcon(k, spec.px)?.let { IconPic(it, Modifier.size(d * 0.48f).align(Alignment.TopStart)) } }
                    val spots = listOf(Alignment.TopEnd, Alignment.BottomEnd, Alignment.BottomStart)
                    for ((i, k) in kids.drop(1).take(3).withIndex()) kidIcon(k, spec.px)?.let {
                        IconPic(it, Modifier.size(d * 0.25f).align(spots[i]))
                    }
                }
                // Paar: zwei Symbole schräg übereinander, das erste vorne
                "pair" -> Box(plate.padding(d * 0.13f)) {
                    kids.getOrNull(1)?.let { k -> kidIcon(k, spec.px)?.let { IconPic(it, Modifier.size(d * 0.48f).align(Alignment.BottomEnd)) } }
                    kids.firstOrNull()?.let { k -> kidIcon(k, spec.px)?.let { IconPic(it, Modifier.size(d * 0.48f).align(Alignment.TopStart)) } }
                }
                else -> {
                    val n = if (s.folderStyle == "grid9") 3 else 2
                    Box(plate.padding(d * (if (n == 3) 0.12f else 0.15f))) {
                        Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize()) {
                            val rows = kids.take(n * n).chunked(n)
                            for (row in rows) Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize().weight(1f)) {
                                for (k in row) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                    val ic = kidIcon(k, spec.px)
                                    if (ic != null) IconPic(ic, Modifier.size(d * (if (n == 3) 0.22f else 0.32f)))
                                }
                                repeat(n - row.size) { Box(Modifier.weight(1f)) }
                            }
                            repeat(n - rows.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (badge > 0) Badge(badge, null, d, s)
        }
    }
}

private fun Modifier.graphicsAlpha(a: Float) = this.then(Modifier.graphicsLayer { alpha = a })

/** false auf Seiten, die beim endlosen Blättern nur als Doppel im Bild sind. */
val LocalWidgetLive = androidx.compose.runtime.staticCompositionLocalOf { true }

/** Ein Widget; ohne gültige ID (nach Wiederherstellen) ein Platzhalter zum Einrichten. */
@Composable
fun WidgetBox(item: Item, wDp: Dp, hDp: Dp, dim: Boolean, onLongPress: () -> Unit = {}, onSetup: () -> Unit) {
    // Systemabfrage: nur neu, wenn sich Widget, Widgets oder Apps ändern (nicht bei jedem Neuzeichnen beim Ziehen)
    // Nur die Einträge des eigenen Pakets als Schlüssel: ein Update einer anderen App fragt nicht jedes Widget neu ab
    val own = Apps.list.value.filter { it.pkg == item.pkg }
    // Nicht beim Drehen oder Wechsel ins Dunkle (generation): die Info ändert sich nur mit dem Paket, seinem Anbieter oder der Bildschirmdichte
    // Widgets.version: Anbieter geändert (aufgetaut, Update mit neuer Klasse): sonst bliebe die alte Info gemerkt
    val info = remember(item.widget, androidx.compose.ui.platform.LocalDensity.current.density, own, Widgets.version(item.pkg)) { Widgets.info(item.widget) }
    // Nach dem Laden einer Sicherung kann dieselbe Nummer ein anderes Widget sein: nie den Block des alten ausführen
    val setup by androidx.compose.runtime.rememberUpdatedState(onSetup)
    val press by androidx.compose.runtime.rememberUpdatedState(onLongPress)
    if (info == null) {
        Box(
            Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.35f))
                .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                // Lang drücken: dasselbe Menü wie bei einem echten Widget (Entfernen, Rand), sonst bliebe der Platz belegt
                .pointerInput(item.id) { detectTapGestures(onTap = { setup() }, onLongPress = { press() }) },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
                Icon(Ic.Widgets, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Text(t("Widget einrichten", "Set up widget"), style = LabelStyle, modifier = Modifier.padding(top = 6.dp))
            }
        }
        return
    }
    // Neue Widget-ID (nach Wiederherstellen oder Neuverbinden) braucht eine neue Ansicht, nicht die alte weiterbenutzen
    // Beim endlosen Blättern steht eine Seite zweimal im Bild; die Ansicht gehört dem Original, das Doppel zeigt ihr Bild
    if (!LocalWidgetLive.current) {
        val gen = Widgets.generation.intValue
        var shot by remember(item.widget, gen) { mutableStateOf(Widgets.lastShot(item.widget)?.asImageBitmap()) }
        // Frisch nach dem nächsten Bild (nicht im Aufbau); ist das Original noch nicht vermessen, ein paar Bilder später
        LaunchedEffect(item.widget, gen) {
            repeat(5) { androidx.compose.runtime.withFrameNanos { }; Widgets.recentShot(item.widget)?.let { shot = it.asImageBitmap(); return@LaunchedEffect } }
        }
        shot?.let { shot -> androidx.compose.foundation.Image(shot, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
        return
    }
    androidx.compose.runtime.key(item.widget, Widgets.generation.intValue) { AndroidView(
        factory = { ctx ->
            Widgets.view(ctx, item.widget, info).apply {
                (this as? Widgets.HostView)?.itemId = item.id
            }
        },
        update = { v: AppWidgetHostView ->
            (v as? Widgets.HostView)?.itemId = item.id
            // Der Startbildschirm rechnet fest von links; der Inhalt fremder Widgets folgt trotzdem der Sprache des Systems
            v.layoutDirection = android.view.View.LAYOUT_DIRECTION_LOCALE
            v.alpha = if (dim) 0f else 1f
            Widgets.size(v, wDp.value, hDp.value)
        },
        modifier = Modifier.fillMaxSize(),
    ) }
}
