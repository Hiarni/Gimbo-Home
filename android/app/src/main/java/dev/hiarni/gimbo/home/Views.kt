package dev.hiarni.gimbo.home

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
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

val LabelStyle = TextStyle(
    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
    shadow = Shadow(Color(0xAA000000), Offset(0f, 1.5f), 4f),
)

/** Name eines Eintrags wie angezeigt. */
fun itemLabel(item: Item): String = when (item.kind) {
    Kind.FOLDER -> item.label?.takeIf { it.isNotBlank() } ?: t("Ordner", "Folder")
    Kind.APP -> Store.settings.value.names["${item.pkg}/${item.cls}#${item.user}"]
        ?: Apps.find(item.pkg, item.cls, item.user)?.label ?: ""
    Kind.SHORTCUT -> item.label.orEmpty()
    Kind.WIDGET -> ""
}

@Composable
fun appIcon(pkg: String, cls: String, serial: Long, px: Int): Icon? {
    val gen = Icons.generation.intValue
    val apps = Apps.list.value
    val icon by produceState(Icons.cached(Icons.appKey(pkg, cls, serial, px)), pkg, cls, serial, px, gen, apps) {
        value = Icons.app(pkg, cls, serial, px) ?: value
    }
    return icon
}

@Composable
fun shortcutIcon(pkg: String, id: String, serial: Long, px: Int): Icon? {
    val gen = Icons.generation.intValue
    val ver = Apps.shortcutsVersion.intValue
    val icon by produceState(Icons.cached(Icons.shortcutKey(pkg, id, serial, px)), pkg, id, serial, px, gen, ver) {
        value = Icons.shortcut(pkg, id, serial, px) ?: value
    }
    return icon
}

/** Symbol mit Marke (Punkt in der Farbe der App oder Zahl). */
@Composable
fun IconImage(icon: Icon?, spec: IconSpec, badge: Int = 0) {
    Box(Modifier.size(spec.dp)) {
        if (icon != null) Image(icon.bitmap, null, Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(spec.dp * 0.08f).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
        if (badge > 0) Badge(badge, icon?.color?.let { Color(it) } ?: Sky, spec.dp, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
fun Badge(count: Int, color: Color, iconDp: Dp, modifier: Modifier) {
    val style = Store.settings.value.badges
    if (style == "count") {
        Box(
            modifier.sizeIn(minWidth = iconDp * 0.36f, minHeight = iconDp * 0.36f).clip(CircleShape).background(color)
                .border(1.5.dp, Color.White, CircleShape).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (count > 99) "99+" else count.toString(), color = Color.White, fontSize = (iconDp.value * 0.2f).coerceIn(9f, 13f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        Box(modifier.size(iconDp * 0.26f).clip(CircleShape).background(color).border(1.5.dp, Color.White, CircleShape))
    }
}

fun badgeOf(item: Item, counts: Map<String, Int>, items: List<Item>): Int {
    if (Store.settings.value.badges == "off") return 0
    return when (item.kind) {
        Kind.APP, Kind.SHORTCUT -> counts[Badges.key(item.pkg, item.user)] ?: 0
        // Ordner: Summe des Inhalts, jede App nur einmal
        Kind.FOLDER -> Layout.children(items, item.id).map { Badges.key(it.pkg, it.user) }.distinct().sumOf { counts[it] ?: 0 }
        Kind.WIDGET -> 0
    }
}

/** Symbol mit Beschriftung für App, Verknüpfung oder Ordner. */
@Composable
fun ItemFace(item: Item, items: List<Item>, spec: IconSpec, label: Boolean, modifier: Modifier = Modifier, style: TextStyle = LabelStyle) {
    val counts = Badges.counts.value
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when (item.kind) {
            Kind.APP -> IconImage(appIcon(item.pkg, item.cls, item.user, spec.px), spec, badgeOf(item, counts, items))
            Kind.SHORTCUT -> {
                val ic = shortcutIcon(item.pkg, item.shortcut.orEmpty(), item.user, spec.px)
                Box(Modifier.size(spec.dp)) {
                    IconImage(ic, spec, badgeOf(item, counts, items))
                    // Kleines App-Symbol unten rechts wie bei Pixel: zeigt, dass es eine Verknüpfung ist
                    val owner = Apps.list.value.firstOrNull { it.pkg == item.pkg && it.serial == item.user }
                    if (owner != null) appIcon(owner.pkg, owner.cls, owner.serial, spec.px)?.let {
                        Image(it.bitmap, null, Modifier.size(spec.dp * 0.38f).align(Alignment.BottomEnd))
                    }
                }
            }
            Kind.FOLDER -> FolderIcon(item, items, spec, badgeOf(item, counts, items))
            Kind.WIDGET -> Unit
        }
        if (label) {
            val text = when (item.kind) {
                Kind.SHORTCUT -> shortcutIcon(item.pkg, item.shortcut.orEmpty(), item.user, spec.px)?.label ?: item.label.orEmpty()
                else -> itemLabel(item)
            }
            Text(text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
        }
    }
}

/** Ordner: getönte Fläche in Symbolform mit bis zu vier kleinen Symbolen. */
@Composable
fun FolderIcon(folder: Item, items: List<Item>, spec: IconSpec, badge: Int) {
    val kids = Layout.children(items, folder.id).take(4)
    val shape = when (Store.settings.value.shape) { "circle" -> CircleShape; "square" -> RoundedCornerShape(spec.dp * 0.08f); else -> RoundedCornerShape(spec.dp * 0.26f) }
    Box(Modifier.size(spec.dp)) {
        Box(Modifier.fillMaxSize().clip(shape).background(Color.White.copy(alpha = 0.32f)).padding(spec.dp * 0.15f)) {
            Column(verticalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize()) {
                for (row in kids.chunked(2)) Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxSize().weight(1f)) {
                    for (k in row) Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        val ic = if (k.kind == Kind.SHORTCUT) shortcutIcon(k.pkg, k.shortcut.orEmpty(), k.user, spec.px) else appIcon(k.pkg, k.cls, k.user, spec.px)
                        if (ic != null) Image(ic.bitmap, null, Modifier.size(spec.dp * 0.32f))
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
                if (kids.size <= 2) Box(Modifier.weight(1f))
            }
        }
        if (badge > 0) Badge(badge, Sky, spec.dp, Modifier.align(Alignment.TopEnd))
    }
}

/** Ein Widget; ohne gültige ID (nach Wiederherstellen) ein Platzhalter zum Einrichten. */
@Composable
fun WidgetBox(item: Item, wDp: Dp, hDp: Dp, dim: Boolean, onSetup: () -> Unit) {
    val info = Widgets.info(item.widget)
    if (info == null) {
        Box(
            Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.35f))
                .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(20.dp)).clickable(onClick = onSetup),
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
