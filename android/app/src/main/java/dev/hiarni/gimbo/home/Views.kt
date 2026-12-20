package dev.hiarni.gimbo.home

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.offset
import android.appwidget.AppWidgetHostView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** Symbolgröße: einmal berechnet, überall gleich (Startbildschirm, Dock, Ordner, Schublade): ein Cache-Eintrag je App. */
data class IconSpec(val dp: Dp, val px: Int)

/** Eigener Symbolstil eines Bereichs (Dock, Ordner); leer = wie überall. */
val LocalIconStyle = androidx.compose.runtime.staticCompositionLocalOf { "" }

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

@Composable
fun appIcon(pkg: String, cls: String, serial: Long, px: Int): Icon? {
    val gen = Icons.generation.intValue
    val apps = Apps.list.value
    val area = LocalIconStyle.current.ifEmpty { null }
    val icon by produceState(Icons.cached(Icons.appKey(pkg, cls, serial, px, area)), pkg, cls, serial, px, gen, apps, area) {
        value = Icons.app(pkg, cls, serial, px, area) ?: value
    }
    return icon
}

@Composable
fun shortcutIcon(pkg: String, id: String, serial: Long, px: Int): Icon? {
    val gen = Icons.generation.intValue
    val ver = Apps.shortcutsVersion.intValue
    val area = LocalIconStyle.current.ifEmpty { null }
    val icon by produceState(Icons.cached(Icons.shortcutKey(pkg, id, serial, px, area)), pkg, id, serial, px, gen, ver, area) {
        value = Icons.shortcut(pkg, id, serial, px, area) ?: value
    }
    return icon
}

@Composable
fun customIcon(spec: String?, px: Int): Icon? {
    // Immer gleich viele Compose-Aufrufe (kein frühes return davor); aus dem Speicher sofort, sonst im Hintergrund laden
    val gen = Icons.generation.intValue
    var icon by remember(spec, px) { mutableStateOf(spec?.let { Icons.cached("cu|$it|$px") }) }
    LaunchedEffect(spec, px, gen) { if (spec != null) Icons.custom(spec, px)?.let { icon = it } }
    return if (spec == null) null else icon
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
fun iconShape(dp: Dp): androidx.compose.ui.graphics.Shape = when (Store.settings.value.shape) {
    "square" -> RoundedCornerShape(dp * 0.08f)
    "rounded" -> RoundedCornerShape(dp * 0.24f)
    "squircle" -> RoundedCornerShape(dp * 0.34f)
    else -> CircleShape
}

@Composable
fun IconImage(icon: Icon?, spec: IconSpec, badge: Int = 0) {
    Box(Modifier.size(spec.dp)) {
        if (icon != null) Image(icon.bitmap, null, Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(spec.dp * 0.08f).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
        if (badge > 0) Badge(badge, icon?.color?.let { Color(it) }, spec.dp)
    }
}

/** Punkt in der Akzentfarbe, solange ein Update von Gimbo Home bereitsteht. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.UpdateDot(iconDp: Dp) {
    if (Updater.state !is UpdateState.Available) return
    Box(Modifier.align(Alignment.TopEnd).size(iconDp * 0.26f).clip(CircleShape).background(Color(0xFF4A68C9)).border(1.5.dp, Color.White, CircleShape))
}

/** Farbe der Marke: wie eingestellt, „app“ = Hauptfarbe des Symbols. */
fun badgeColor(app: Color?): Color = when (Store.settings.value.badgeColor) {
    "red" -> Color(0xFFE5484D)
    "orange" -> Color(0xFFF08A24)
    "accent" -> Color(0xFF4A68C9)
    "green" -> Color(0xFF2FA36B)
    "purple" -> Color(0xFF8B5CF6)
    "white" -> Color.White
    else -> app ?: Color(0xFF4A68C9)
}

/** Marke als Punkt oder Zahl, wie eingestellt (Ecke, Größe, Farbe, Ring). */
@Composable
fun androidx.compose.foundation.layout.BoxScope.Badge(count: Int, appColor: Color?, iconDp: Dp) {
    val s = Store.settings.value
    val color = badgeColor(appColor)
    val text = if (s.badgeColor == "white") Color(0xFF1B2030) else Color.White
    val k = s.badgeSize / 100f
    val align = when (s.badgePos) { "topStart" -> Alignment.TopStart; "bottomEnd" -> Alignment.BottomEnd; "bottomStart" -> Alignment.BottomStart; else -> Alignment.TopEnd }
    val ring = if (s.badgeRing) Modifier.border(1.5.dp, if (s.badgeColor == "white") Color(0x33000000) else Color.White, CircleShape) else Modifier
    if (s.badges == "count") {
        Box(
            Modifier.align(align).sizeIn(minWidth = iconDp * 0.36f * k, minHeight = iconDp * 0.36f * k).clip(CircleShape).background(color)
                .then(ring).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (count > 99) "99+" else count.toString(), color = text, fontSize = (iconDp.value * 0.2f * k).coerceIn(8f, 16f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        Box(Modifier.align(align).size(iconDp * 0.26f * k).clip(CircleShape).background(color).then(ring))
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
    Box(Modifier.size(spec.dp).padding(spec.dp * 0.04f).clip(iconShape(spec.dp)).background(Color(bg)), contentAlignment = Alignment.Center) {
        Icon(Actions.icon(item.shortcut.orEmpty()), null, tint = Color(fg), modifier = Modifier.size(spec.dp * 0.5f))
    }
}

/** Symbol mit Beschriftung für App, Verknüpfung, Aktion oder Ordner. */
@Composable
fun ItemFace(item: Item, items: List<Item>, spec: IconSpec, label: Boolean, modifier: Modifier = Modifier, style: TextStyle? = null, badges: Boolean = true) {
    val counts = Badges.counts.value
    val badge = if (badges) badgeOf(item, counts, items) else 0
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when (item.kind) {
            Kind.APP -> Box(Modifier.size(spec.dp)) {
                IconImage(appIcon(item.pkg, item.cls, item.user, spec.px), spec, badge)
                if (badge == 0 && item.pkg == BuildConfig.APPLICATION_ID) UpdateDot(spec.dp)
            }
            Kind.SHORTCUT -> {
                val ic = customIcon(item.icon, spec.px) ?: shortcutIcon(item.pkg, item.shortcut.orEmpty(), item.user, spec.px)
                Box(Modifier.size(spec.dp)) {
                    IconImage(ic, spec, badge)
                    // Kleines App-Symbol unten rechts (wie Pixel) kennzeichnet eine Verknüpfung
                    val owner = Apps.list.value.firstOrNull { it.pkg == item.pkg && it.serial == item.user }
                    if (owner != null && item.icon == null) appIcon(owner.pkg, owner.cls, owner.serial, spec.px)?.let {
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
            Text(text, style = style ?: homeLabelStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
        }
    }
}

/** Farbe eines Ordners: eigene oder die Grundfarbe aus den Einstellungen. */
fun folderColor(folder: Item): Color? = folder.icon?.takeIf { Layout.COLOR.matches(it) }?.let { Color(android.graphics.Color.parseColor(it)) }

/** Form des Ordnersymbols: eigene Wahl oder wie die App-Symbole. */
fun folderShape(dp: Dp): androidx.compose.ui.graphics.Shape = when (Store.settings.value.folderShape) {
    "circle" -> CircleShape
    "squircle" -> RoundedCornerShape(dp * 0.34f)
    "rounded" -> RoundedCornerShape(dp * 0.24f)
    "square" -> RoundedCornerShape(dp * 0.08f)
    else -> iconShape(dp)
}

/** Ordner: Fläche in Form mit Vorschau als Raster (2 × 2 oder 3 × 3), Stapel oder nur Ordnerzeichen. */
@Composable
fun FolderIcon(folder: Item, items: List<Item>, spec: IconSpec, badge: Int) =
    androidx.compose.runtime.CompositionLocalProvider(LocalIconStyle provides Store.settings.value.folderIcons.ifEmpty { LocalIconStyle.current }) { FolderIconBody(folder, items, spec, badge) }

@Composable
private fun FolderIconBody(folder: Item, items: List<Item>, spec: IconSpec, badge: Int) {
    val s = Store.settings.value
    val kids = Layout.children(items, folder.id)
    val d = spec.dp * (s.folderScale / 100f)
    val shape = folderShape(d)
    val bg = folderColor(folder)?.copy(alpha = 0.85f) ?: when (s.folderBg) {
        "dark" -> Color.Black.copy(alpha = 0.42f)
        "accent" -> Accent.copy(alpha = 0.85f)
        "none" -> Color.Transparent
        else -> Color.White.copy(alpha = 0.32f)
    }
    @Composable
    fun kidIcon(k: Item, px: Int): Icon? = when (k.kind) {
        Kind.SHORTCUT -> customIcon(k.icon, px) ?: shortcutIcon(k.pkg, k.shortcut.orEmpty(), k.user, px)
        else -> appIcon(k.pkg, k.cls, k.user, px)
    }
    Box(Modifier.size(spec.dp)) {
        // requiredSize: über 100 % darf das Ordnersymbol größer als der Platz des Symbols werden
        Box(Modifier.requiredSize(d).align(Alignment.Center)) {
            val cover = if (folder.cover) kids.firstOrNull() else null
            val own = folder.icon?.takeIf { !Layout.COLOR.matches(it) }
            if (own != null) {
                customIcon(own, spec.px)?.let { Image(it.bitmap, null, Modifier.fillMaxSize()) }
                Box(Modifier.align(Alignment.BottomEnd).size(d * 0.36f).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                    Icon(Ic.Folder, null, tint = Color.White, modifier = Modifier.size(d * 0.22f))
                }
            } else if (cover != null) {
                kidIcon(cover, spec.px)?.let { Image(it.bitmap, null, Modifier.fillMaxSize()) }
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
                        if (ic != null) Image(ic.bitmap, null, Modifier.size(d * 0.72f).align(Alignment.Center)
                            .offset(x = d * (0.13f * (i - mid)), y = d * (0.07f * (mid - i))).graphicsAlpha(1f - 0.25f * i))
                    }
                }
                "plain" -> Box(Modifier.fillMaxSize().clip(shape).background(bg), contentAlignment = Alignment.Center) {
                    Icon(Ic.Folder, null, tint = Color.White, modifier = Modifier.size(d * 0.5f))
                }
                else -> {
                    val n = if (s.folderStyle == "grid9") 3 else 2
                    Box(Modifier.fillMaxSize().clip(shape).background(bg).padding(d * (if (n == 3) 0.12f else 0.15f))) {
                        Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize()) {
                            val rows = kids.take(n * n).chunked(n)
                            for (row in rows) Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize().weight(1f)) {
                                for (k in row) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                    val ic = kidIcon(k, spec.px)
                                    if (ic != null) Image(ic.bitmap, null, Modifier.size(d * (if (n == 3) 0.22f else 0.32f)))
                                }
                                repeat(n - row.size) { Box(Modifier.weight(1f)) }
                            }
                            repeat(n - rows.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (badge > 0) Badge(badge, null, d)
        }
    }
}

private fun Modifier.graphicsAlpha(a: Float) = this.then(Modifier.graphicsLayer { alpha = a })

/** Ein Widget; ohne gültige ID (nach Wiederherstellen) ein Platzhalter zum Einrichten. */
@Composable
fun WidgetBox(item: Item, wDp: Dp, hDp: Dp, dim: Boolean, onLongPress: () -> Unit = {}, onSetup: () -> Unit) {
    val info = Widgets.info(item.widget)
    if (info == null) {
        Box(
            Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.35f))
                .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                // Lang drücken: dasselbe Menü wie bei einem echten Widget (Entfernen, Rand), sonst bliebe der Platz belegt
                .pointerInput(item.id) { detectTapGestures(onTap = { onSetup() }, onLongPress = { onLongPress() }) },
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
    androidx.compose.runtime.key(item.widget) { AndroidView(
        factory = { ctx ->
            Widgets.host.createView(ctx, item.widget, info).apply {
                (this as? Widgets.HostView)?.itemId = item.id
                setPadding(0, 0, 0, 0)
            }
        },
        update = { v: AppWidgetHostView ->
            (v as? Widgets.HostView)?.itemId = item.id
            v.alpha = if (dim) 0f else 1f
            Widgets.size(v, wDp.value, hDp.value)
        },
        modifier = Modifier.fillMaxSize(),
    ) }
}
