package dev.hiarni.gimbo.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Eine Gruppe der Seite: Titel, Lage und Höhe im Inhalt (px). */
internal data class Mark(val title: String, val top: Float, val height: Float)

/** Tiefenmesser der Einstellungen: kennt die Gruppen der offenen Seite und sagt, bei welcher man gerade ist. Zeigt nur an, bedient wird er nicht. */
internal class Depth(val scroll: ScrollState) {
    val groups = mutableStateMapOf<Any, Mark>()
    val marks by derivedStateOf { groups.values.sortedBy { it.top } }
    /** Erst ab zwei Gruppen und nur, wenn die Seite überhaupt rollt. */
    val on by derivedStateOf { groups.size > 1 && scroll.maxValue in 1 until Int.MAX_VALUE }
    val at by derivedStateOf { depthAt(marks, scroll.value, scroll.maxValue, scroll.viewportSize) }
}

/** Stelle im Inhalt, auf die der Blick fällt: oben die erste, unten die letzte Zeile, dazwischen gleichmäßig. */
internal fun depthFocus(scroll: Int, max: Int, view: Int): Float = scroll + view * (if (max > 0) scroll.toFloat() / max else 0f)

/** Nummer der Gruppe an dieser Stelle. */
internal fun depthAt(marks: List<Mark>, scroll: Int, max: Int, view: Int): Int {
    if (max > 0 && scroll >= max) return marks.lastIndex.coerceAtLeast(0)
    val y = depthFocus(scroll, max, view)
    return marks.indexOfLast { it.top <= y }.coerceAtLeast(0)
}

internal val LocalDepth = staticCompositionLocalOf<Depth?> { null }

/** Meldet eine Gruppe beim Tiefenmesser der Seite an. */
@Composable
internal fun Modifier.depthMark(title: String?): Modifier {
    val depth = LocalDepth.current ?: return this
    if (title == null) return this
    val key = remember(depth, title) { Any() }
    DisposableEffect(key) { onDispose { depth.groups.remove(key) } }
    return onPlaced { depth.groups[key] = Mark(title, it.positionInParent().y, it.size.height.toFloat()) }
}

/** „Suchfeld · 2 von 3“ rechts im Seitenkopf; reicht der Platz nicht (schmal, große Schrift), nur „2 von 3“. */
@Composable
internal fun DepthLabel(depth: Depth) {
    if (!depth.on) return
    val m = depth.marks
    val i = depth.at.coerceIn(0, m.lastIndex)
    val style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)
    val texts = listOf(t("${m[i].title} · ${i + 1} von ${m.size}", "${m[i].title} · ${i + 1} of ${m.size}"), t("${i + 1} von ${m.size}", "${i + 1} of ${m.size}"), "${i + 1}/${m.size}")
    val measure = rememberTextMeasurer()
    // Nur für die Augen: TalkBack liest die Gruppen selbst vor
    BoxWithConstraints(Modifier.clearAndSetSemantics { }) {
        val fits = texts.firstOrNull { measure.measure(it, style, softWrap = false, maxLines = 1).size.width <= constraints.maxWidth } ?: return@BoxWithConstraints
        Text(fits, color = Accent, style = style, maxLines = 1, softWrap = false)
    }
}

/** Die Leiste: ein Stück je Gruppe, so lang wie ihr Anteil; gefüllt bis zum leuchtenden Punkt. */
@Composable
internal fun DepthGauge(depth: Depth, modifier: Modifier) {
    if (!depth.on) return
    val rest = MaterialTheme.colorScheme.outlineVariant
    val ink = Accent
    Canvas(modifier) {
        val m = depth.marks
        val total = m.sumOf { it.height.toDouble() }.toFloat()
        if (total <= 0f || m.size < 2) return@Canvas
        val line = 3.dp.toPx()
        val gap = 7.dp.toPx()
        val x = size.width / 2
        val room = size.height - gap * (m.size - 1)
        val focus = depthFocus(depth.scroll.value, depth.scroll.maxValue, depth.scroll.viewportSize)
        val i = depth.at.coerceIn(0, m.lastIndex)
        var y = 0f
        m.forEachIndexed { n, g ->
            val h = room * g.height / total
            val a = Offset(x, y + line / 2)
            val b = Offset(x, y + h - line / 2)
            drawLine(if (n < i) ink else rest, a, b, line, StrokeCap.Round)
            if (n == i) {
                val end = depth.scroll.value >= depth.scroll.maxValue
                val k = if (end) 1f else ((focus - g.top) / g.height).coerceIn(0f, 1f)
                val dot = Offset(x, a.y + (b.y - a.y) * k)
                if (k > 0f) drawLine(ink, a, dot, line, StrokeCap.Round)
                drawCircle(ink.copy(alpha = 0.22f), 9.dp.toPx(), dot)
                drawCircle(ink, 5.dp.toPx(), dot)
            }
            y += h + gap
        }
    }
}
