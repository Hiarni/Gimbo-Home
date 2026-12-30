package dev.hiarni.gimbo.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Eigenes Symbol, zerlegt: Quelle ([CustomIcon]) und dazu Form, Hintergrund und Größe nur für dieses Symbol.
 * Geschrieben als „Quelle“ oder „Quelle|Form|Hintergrund|Größe“, „-“ = wie sonst. Steht in Sicherungen: nie umbenennen.
 */
data class IconLook(val base: String = AUTO, val shape: String? = null, val bg: String? = null, val size: Int = 100) {
    /** Die App selbst in einem bestimmten Aussehen, kein fremdes Bild. */
    val own get() = base.startsWith(LOOK)
    val scale get() = size / 100f
    /** null = Hintergrund des Symbols, 0 = keiner, sonst die Farbe (ARGB). */
    val ground: Int? get() = when (bg) { null -> null; NONE -> 0; else -> (0xFF000000 or bg.toLong(16)).toInt() }

    fun pixels(px: Int) = (px * scale).roundToInt().coerceAtLeast(1)

    fun spec() = if (shape == null && bg == null && size == 100) base else "$base|${shape ?: "-"}|${bg ?: "-"}|$size"

    /**
     * Stil, in dem gezeichnet wird, wenn hier sonst [id] gilt. „Abendlicht“ und „Schwebend“ sind dieselben Zeichen mit und ohne Kachel:
     * ohne Hintergrund wird aus dem einen das andere, mit eigener Farbe umgekehrt.
     */
    fun style(id: String): String {
        val named = when { !own || base == AUTO -> id; base == ORIGINAL -> ""; else -> base.removePrefix(LOOK) }
        val st = if (bg == null || named !in PLATES) named else if (bg == NONE) IconStyle.FLOAT else IconStyle.DUSK
        // Der Grund ist hell: das sagt nur der Bereich
        return if (st == IconStyle.FLOAT && id == IconStyle.FLOAT_DEEP) id else st
    }

    companion object {
        const val LOOK = "look:"
        /** Wie eingestellt (nötig, um an einer Stelle vom eigenen Symbol der App abzuweichen). */
        const val AUTO = "look:auto"
        const val ORIGINAL = "look:orig"
        const val NONE = "none"
        val SIZES = 70..130
        private val PLATES = setOf(IconStyle.DUSK, IconStyle.FLOAT, IconStyle.FLOAT_DEEP)
        private val HEX = Regex("[0-9A-Fa-f]{6}")

        /** Stil oder Icon-Paket [id] für eine einzelne App; leer = Original. */
        fun of(id: String) = if (id.isEmpty()) ORIGINAL else LOOK + id

        fun parse(v: String): IconLook {
            val p = v.split('|')
            if (p.size != 4) return IconLook(p[0])
            return IconLook(p[0], p[1].takeIf { it in Settings.SHAPES }, p[2].takeIf { it == NONE || HEX.matches(it) }, p[3].toIntOrNull()?.takeIf { it in SIZES } ?: 100)
        }

        /** Nur die Angaben hinter der Quelle. */
        internal fun extrasValid(p: List<String>) = (p[0] == "-" || p[0] in Settings.SHAPES) && (p[1] == "-" || p[1] == NONE || HEX.matches(p[1])) && p[2].toIntOrNull() in SIZES

        /** Quelle [from] durch [to] ersetzen, Form, Hintergrund und Größe bleiben. */
        fun rebase(v: String, from: Set<String>, to: String) = v.substringBefore('|').let { if (it in from) to + v.substring(it.length) else v }

        /** [base] für alle [keys]; eigene Form, Hintergrund und Größe bleiben. „Wie eingestellt“ ohne solche Angaben braucht keinen Eintrag. */
        fun assign(icons: Map<String, String>, keys: Collection<String>, base: String): Map<String, String> {
            val out = LinkedHashMap(icons)
            for (k in keys) {
                val n = (icons[k]?.let(::parse) ?: IconLook()).copy(base = base)
                if (n == IconLook()) out.remove(k) else out[k] = n.spec()
            }
            return out
        }

        /** Wie [assign], dazu der Rückweg; null, wenn sich nichts ändert (ein zweites Antippen soll den Rückweg nicht überschreiben). */
        fun change(icons: Map<String, String>, keys: List<String>, base: String): Pair<Map<String, String>, IconUndo>? =
            assign(icons, keys, base).takeIf { it != icons }?.let { it to IconUndo(keys, icons.filterKeys { k -> k in keys }) }
    }
}

/** Eigene Symbole der zuletzt gemeinsam geänderten Apps, wie sie vorher waren. */
data class IconUndo(val keys: List<String>, val before: Map<String, String>) {
    fun restore(icons: Map<String, String>) = icons - keys.toSet() + before

    companion object {
        /** Für Drehen und Hell/Dunkel-Wechsel. Nur Listen: der Name einer eigenen Klasse ist im fertigen Build nach einem Update ein anderer. */
        val Saver = androidx.compose.runtime.saveable.Saver<IconUndo?, ArrayList<ArrayList<String>>>(
            save = { u -> u?.let { arrayListOf(ArrayList(it.keys), ArrayList(it.before.keys), ArrayList(it.before.values)) } },
            restore = { l -> IconUndo(l[0], l[1].zip(l[2]).toMap()) },
        )
    }
}

/** Apps mit eigenem Symbol, überall oder „Nur hier“; [locked]: ohne die geschützten ausgeblendeten. */
internal fun ownIconApps(s: Settings, items: List<Item>, locked: Boolean): Set<String> =
    (s.icons.keys.filter { !it.startsWith("group:") } + items.filter { it.kind == Kind.APP && it.icon != null && it.icon != IconLook.AUTO }.map { it.appKey }).filterTo(HashSet()) { !(locked && it in s.hidden) }

/** Kurzer Name eines Aussehens oder einer anderen Quelle. */
internal fun lookName(base: String, packs: List<Pair<String, String>> = emptyList()): String = when {
    base == IconLook.AUTO -> t("Wie eingestellt", "As set")
    base == IconLook.ORIGINAL -> t("Original", "Original")
    base.startsWith("glyph:") -> t("Gimbo-Zeichen", "Gimbo sign")
    base.startsWith("pack:") -> t("Aus Paket", "From pack")
    base.startsWith("app:") -> t("Andere App", "Another app")
    base.startsWith("file:") -> t("Eigenes Bild", "Own image")
    else -> when (val id = base.removePrefix(IconLook.LOOK)) {
        IconStyle.DUSK -> t("Abendlicht", "Dusk")
        IconStyle.FLOAT -> t("Schwebend", "Floating")
        IconStyle.MONO -> t("Einfarbig", "Mono")
        IconStyle.PASTEL -> t("Pastell", "Pastel")
        IconStyle.GRAY -> t("Schwarz-Weiß", "Black & White")
        else -> packs.firstOrNull { it.first == id }?.second ?: t("Icon-Paket", "Icon pack")
    }
}

/** Aussehen zur Auswahl: wie eingestellt, Original, die Gimbo-Stile und die [packs]. */
internal fun lookChoices(packs: List<Pair<String, String>>): List<String> =
    listOf(IconLook.AUTO, IconLook.ORIGINAL) + IconStyle.ALL.map(IconLook::of) + packs.map { IconLook.of(it.first) }

/** Runder Wahlknopf mit Text. */
@Composable
internal fun Pill(text: String, on: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, if (on) c.primary else c.outlineVariant, RoundedCornerShape(50))
            .background(if (on) c.primary.copy(alpha = 0.12f) else Color.Transparent)
            // Ein Knopf ist nie „nicht ausgewählt“: das sagt TalkBack nur bei einer Wahl
            .then(if (role == Role.Button) Modifier.clickable(role = role, onClick = onClick) else Modifier.selectable(on, role = role, onClick = onClick))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(text, color = if (on) c.primary else c.onSurface, fontSize = 13.sp, maxLines = 1) }
}

/** Alle Aussehen eines Symbols als Kacheln, vier nebeneinander (große Schrift: drei). */
@Composable
internal fun LookTiles(bases: List<String>, current: String, packs: List<Pair<String, String>>, onPick: (String) -> Unit, face: @Composable (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val cols = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 3 else 4
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in bases.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            for (b in row) {
                val on = b == current
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) c.primary.copy(alpha = 0.12f) else Color.Transparent)
                        .border(2.dp, if (on) c.primary else Color.Transparent, RoundedCornerShape(14.dp))
                        .selectable(on, role = Role.RadioButton) { onPick(b) }.padding(horizontal = 2.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    androidx.compose.runtime.key(b) { face(b) }
                    Text(lookName(b, packs), color = if (on) c.primary else c.onSurface, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                }
            }
            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private val GROUNDS = listOf("FFFFFF", "1E2330") + Glyphs.COLORS

private fun groundName(hex: String) = when (hex) { "FFFFFF" -> t("Weiß", "White"); "1E2330" -> t("Dunkel", "Dark"); else -> Glyphs.colorName(hex) }

/** Form, Hintergrund und Größe nur für dieses Symbol. */
@Composable
internal fun LookExtras(look: IconLook, onChange: (IconLook) -> Unit) {
    val c = MaterialTheme.colorScheme
    @Composable
    fun head(text: String) = Text(text, color = c.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))

    val shapes = shapeNames().toMap()
    head(t("Form: ", "Shape: ") + (look.shape?.let { shapes[it] } ?: t("wie überall", "same as everywhere")))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Pill(t("Wie überall", "Same as everywhere"), look.shape == null) { onChange(look.copy(shape = null)) }
        // „Wie das System“ hieße hier dasselbe wie „Wie überall“ oder wäre nicht zu unterscheiden
        for (k in Settings.SHAPES - "system") {
            val on = look.shape == k
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, if (on) c.primary else Color.Transparent, RoundedCornerShape(12.dp))
                    .selectable(on, role = Role.RadioButton) { onChange(look.copy(shape = k)) }.semantics { contentDescription = shapes[k] ?: k },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(26.dp).clip(shapeOf(k)).background(if (on) c.primary else c.onSurfaceVariant.copy(alpha = 0.55f))) }
        }
    }
    head(t("Hintergrund", "Background"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Pill(t("Vom Symbol", "From the icon"), look.bg == null) { onChange(look.copy(bg = null)) }
        Pill(t("Ohne", "None"), look.bg == IconLook.NONE) { onChange(look.copy(bg = IconLook.NONE)) }
        for (hex in GROUNDS) {
            val on = look.bg == hex
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Color((0xFF000000 or hex.toLong(16)).toInt()))
                    .border(if (on) 3.dp else 1.dp, if (on) c.primary else c.outlineVariant, CircleShape)
                    .selectable(on, role = Role.RadioButton) { onChange(look.copy(bg = hex)) }.semantics { contentDescription = groundName(hex) },
            )
        }
    }
    Spacer(Modifier.padding(top = 8.dp))
    Steps(t("Größe", "Size"), look.size, IconLook.SIZES, 5, { "$it %" }, pad = 0.dp) { onChange(look.copy(size = it)) }
}
