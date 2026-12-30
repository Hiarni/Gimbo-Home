package dev.hiarni.gimbo.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Akzentfarbe gedämpft (colorScheme.primary, hell/dunkel abgestimmt); der Verlauf Himmelblau -> Violett -> Minze nur in der Wortmarke.

val Sky = Color(0xFF4F8CFF)
val Violet = Color(0xFF7B6CFF)
val Mint = Color(0xFF3DDCB4)
val Coral = Color(0xFFF08A8A)
val AirGradient = Brush.linearGradient(listOf(Sky, Violet, Mint))

private val Light = lightColorScheme(
    primary = Color(0xFF4A68C9), primaryContainer = Color(0xFFE6ECFA), background = Color(0xFFF4F6FC), surface = Color.White, onPrimary = Color.White,
    onBackground = Color(0xFF0E1630), onSurface = Color(0xFF0E1630), onSurfaceVariant = Color(0xFF5B6585),
    outlineVariant = Color(0xFFE4E8F3), surfaceVariant = Color(0xFFEDF1FA), error = Color(0xFFD64545),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9DB5F2), primaryContainer = Color(0xFF212C4E), background = Color(0xFF0B1022), surface = Color(0xFF151B30), onPrimary = Color(0xFF0E1630),
    onBackground = Color(0xFFEEF2FF), onSurface = Color(0xFFEEF2FF), onSurfaceVariant = Color(0xFF98A2C3),
    outlineVariant = Color(0xFF252D47), surfaceVariant = Color(0xFF1C2340), error = Color(0xFFF08A8A),
)

/** Gedämpfte Akzentfarbe des aktuellen Designs (Schalter, Werte, Symbole). */
val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary

@Composable
fun isDark(): Boolean = when (Store.settings.value.theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun HomeTheme(dark: Boolean = isDark(), /** Heller Grund unter den Symbolen, siehe [LocalOnLight]. */ onLight: Boolean = LocalOnLight.current, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Wrapping) { androidx.compose.runtime.CompositionLocalProvider(LocalOnLight provides onLight, content = content) }

/** Lange Wörter mit Trennstrich an einer Silbe umbrechen („Benachrichtigungs-marken“) statt mitten im Wort. */
private val Wrapping = androidx.compose.material3.Typography().let {
    it.copy(bodyLarge = it.bodyLarge.copy(hyphens = androidx.compose.ui.text.style.Hyphens.Auto, lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph))
}

/** Titel links, Wert rechts; passt beides nicht nebeneinander (lange Wörter, große Schrift), steht der Wert unter dem Titel. */
@Composable
fun TitleValue(modifier: Modifier = Modifier, title: @Composable () -> Unit, value: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(contents = listOf(title, value), modifier = modifier) { (a, b), c ->
        val gap = 12.dp.roundToPx()
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val beside = a[0].maxIntrinsicWidth(c.maxHeight) + gap + b[0].maxIntrinsicWidth(c.maxHeight) <= c.maxWidth
        val v = b[0].measure(loose)
        val k = a[0].measure(if (beside) loose.copy(maxWidth = (c.maxWidth - v.width - gap).coerceAtLeast(0)) else loose)
        val h = if (beside) maxOf(k.height, v.height) else k.height + v.height
        layout(c.maxWidth, h.coerceAtLeast(c.minHeight)) {
            if (beside) { k.placeRelative(0, (h - k.height) / 2); v.placeRelative(c.maxWidth - v.width, (h - v.height) / 2) }
            else { k.placeRelative(0, 0); v.placeRelative(0, k.height) }
        }
    }
}

// Material-Pfade, 24 × 24

private fun icon(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()

/** Ecken der Suchfelder: rund, abgerundet, eckig. */
fun barShape(k: String) = when (k) { "rounded" -> RoundedCornerShape(14.dp); "square" -> RoundedCornerShape(4.dp); else -> RoundedCornerShape(50) }

object Ic {
    // Suche: Kontakte, Orte, Befehle
    val Phone = icon("M6.62,10.79c1.44,2.83 3.76,5.14 6.59,6.59l2.2,-2.2c0.27,-0.27 0.67,-0.36 1.02,-0.24 1.12,0.37 2.33,0.57 3.57,0.57 0.55,0 1,0.45 1,1V20c0,0.55 -0.45,1 -1,1 -9.39,0 -17,-7.61 -17,-17 0,-0.55 0.45,-1 1,-1h3.5c0.55,0 1,0.45 1,1 0,1.25 0.2,2.45 0.57,3.57 0.11,0.35 0.03,0.74 -0.25,1.02l-2.2,2.2z")
    val Message = icon("M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM6,9h12v2H6V9zM14,14H6v-2h8v2zM18,8H6V6h12v2z")
    val Chat = icon("M21,6h-2v9H6v2c0,0.55 0.45,1 1,1h11l4,4V7c0,-0.55 -0.45,-1 -1,-1zM17,12V3c0,-0.55 -0.45,-1 -1,-1H3c-0.55,0 -1,0.45 -1,1v14l4,-4h10c0.55,0 1,-0.45 1,-1z")
    val Navigation = icon("M12,2L4.5,20.29l0.71,0.71L12,18l6.79,3 0.71,-0.71z")
    val Place = icon("M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7zM12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z")
    val Mail = icon("M20,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM20,8l-8,5 -8,-5V6l8,5 8,-5v2z")
    val Cake = icon("M12,6c1.11,0 2,-0.9 2,-2 0,-0.38 -0.1,-0.73 -0.29,-1.03L12,0l-1.71,2.97c-0.19,0.3 -0.29,0.65 -0.29,1.03 0,1.1 0.9,2 2,2zM19,9h-6V7h-2v2H5c-1.66,0 -3,1.34 -3,3v9c0,0.55 0.45,1 1,1h18c0.55,0 1,-0.45 1,-1v-9c0,-1.66 -1.34,-3 -3,-3z")
    val Timer = icon("M6,2v6h0.01L6,8.01 10,12l-4,4 0.01,0.01H6V22h12v-5.99h-0.01L18,16l-4,-4 4,-3.99 -0.01,-0.01H18V2H6z")
    val Alarm = icon("M22,5.72l-4.6,-3.86 -1.29,1.53 4.6,3.86L22,5.72zM7.88,3.39L6.6,1.86 2,5.71l1.29,1.53 4.59,-3.85zM12.5,8H11v6l4.75,2.85 0.75,-1.23 -4,-2.37V8zM12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z")
    val Apps = icon("M4,8h4V4H4v4zM10,20h4v-4h-4v4zM4,20h4v-4H4v4zM4,14h4v-4H4v4zM10,14h4v-4h-4v4zM16,4v4h4V4h-4zM10,8h4V4h-4v4zM16,14h4v-4h-4v4zM16,20h4v-4h-4v4z")
    val Widgets = icon("M13,13v8h8v-8h-8zM3,21h8v-8H3v8zM3,3v8h8V3H3zM16.66,1.69L11,7.34 16.66,13l5.66,-5.66 -5.66,-5.65z")
    val Wallpaper = icon("M4,4h7V2H4c-1.1,0 -2,0.9 -2,2v7h2V4zM10,13l-4,5h12l-3,-4 -2.03,2.71L10,13zM17,8.5c0,-0.83 -0.67,-1.5 -1.5,-1.5S14,7.67 14,8.5s0.67,1.5 1.5,1.5S17,9.33 17,8.5zM20,2h-7v2h7v7h2V4c0,-1.1 -0.9,-2 -2,-2zM20,20h-7v2h7c1.1,0 2,-0.9 2,-2v-7h-2v7zM4,13H2v7c0,1.1 0.9,2 2,2h7v-2H4v-7z")
    val Info = icon("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-6h2v6zM13,9h-2V7h2v2z")
    val Trash = icon("M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z")
    val Close = icon("M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z")
    val Show = icon("M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z")
    val Hide = icon("M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2zM11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z")
    val Edit = icon("M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z")
    val Copy = icon("M9.5,8C8.67,8 8,8.67 8,9.5v10C8,20.33 8.67,21 9.5,21h10c0.83,0 1.5,-0.67 1.5,-1.500v-10C21,8.670 20.330,8 19.500,8h-10zM9.500,6h10C21.430,6 23,7.570 23,9.500v10c0,1.930 -1.570,3.500 -3.500,3.500h-10C7.570,23 6,21.430 6,19.500v-10C6,7.570 7.570,6 9.500,6zM4.500,1h10C16.430,1 18,2.570 18,4.500h-2C16,3.670 15.330,3 14.500,3h-10C3.670,3 3,3.670 3,4.500v10C3,15.330 3.670,16 4.500,16v2C2.570,18 1,16.430 1,14.500v-10C1,2.570 2.570,1 4.500,1z")
    val Sun = icon("M12,7a5,5 0 1,0 0,10a5,5 0 1,0 0,-10zM11,1h2v3h-2zM11,20h2v3h-2zM1,11h3v2H1zM20,11h3v2h-3zM4.220,5.640l1.420,-1.420l2.120,2.120l-1.420,1.420zM16.240,17.660l1.420,-1.420l2.120,2.120l-1.420,1.420zM4.220,18.360l2.120,-2.120l1.420,1.420l-2.120,2.120zM16.240,6.340l2.120,-2.120l1.420,1.420l-2.120,2.120z")
    val Lock = icon("M18,8h-1V6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2H6c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V10c0,-1.1 -0.9,-2 -2,-2zM12,17c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2zM15.1,8H8.9V6c0,-1.71 1.39,-3.1 3.1,-3.1 1.71,0 3.1,1.39 3.1,3.1v2z")
    val Home = icon("M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val Gesture = icon("M9,11.24V7.5C9,6.12 10.12,5 11.5,5S14,6.12 14,7.5v3.74c1.21,-0.81 2,-2.18 2,-3.74C16,5.01 13.99,3 11.5,3S7,5.01 7,7.5c0,1.56 0.79,2.93 2,3.74zM18.84,15.87l-4.54,-2.26c-0.17,-0.07 -0.35,-0.11 -0.54,-0.11H13v-6c0,-0.83 -0.67,-1.5 -1.5,-1.5S10,6.67 10,7.5v10.74l-3.43,-0.72c-0.08,-0.01 -0.15,-0.03 -0.24,-0.03 -0.31,0 -0.59,0.13 -0.79,0.33l-0.79,0.8 4.94,4.94c0.27,0.27 0.65,0.44 1.06,0.44h6.79c0.75,0 1.33,-0.55 1.44,-1.28l0.75,-5.27c0.01,-0.07 0.02,-0.14 0.02,-0.2 0,-0.62 -0.38,-1.16 -0.91,-1.38z")
    val Palette = icon("M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 -0.23,-0.26 -0.38,-0.61 -0.38,-0.99 0,-0.83 0.67,-1.5 1.5,-1.5H16c2.76,0 5,-2.24 5,-5 0,-4.42 -4.03,-8 -9,-8zM6.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,9 6.5,9 8,9.67 8,10.5 7.33,12 6.5,12zM9.5,8C8.67,8 8,7.33 8,6.5S8.67,5 9.5,5s1.5,0.67 1.5,1.5S10.33,8 9.5,8zM14.5,8c-0.83,0 -1.5,-0.67 -1.5,-1.5S13.67,5 14.5,5s1.5,0.67 1.5,1.5S15.33,8 14.5,8zM17.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S16.67,9 17.5,9s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z")
    val Bell = icon("M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z")
    val History = icon("M13,3c-4.97,0 -9,4.03 -9,9H1l3.89,3.89 0.07,0.14L9,12H6c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08V8H12z")
    val Shield = icon("M12,1L3,5v6c0,5.55 3.84,10.74 9,12 5.16,-1.26 9,-6.45 9,-12V5l-9,-4z")
    val Dock = icon("M21,3H3c-1.11,0 -2,0.89 -2,2v14c0,1.11 0.89,2 2,2h18c1.11,0 2,-0.89 2,-2V5c0,-1.11 -0.89,-2 -2,-2zM21,19H3v-3h18v3z")
    val Upload = icon("M9,16h6v-6h4l-7,-7 -7,7h4zM5,18h14v2H5z")
    val Download = icon("M5,20h14v-2H5v2zM19,9h-4V3H9v6H5l7,7 7,-7z")
    val Folder = icon("M10,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z")
    val Search = icon("M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z")
    val Settings = icon("M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z")
    val Chevron = icon("M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")
    val Back = icon("M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z")
    val Check = icon("M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z")
    val Plus = icon("M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z")
    val Resize = icon("M19,12h-2v3h-3v2h5v-5zM7,9h3V7H5v5h2V9zM21,3H3c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM21,19.01H3V4.99h18v14.02z")
    val Battery = icon("M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4zM11,20v-5.5H9L13,7v5.5h2L11,20z")
    val Refresh = icon("M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z")
    val Tune = icon("M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z")
    val Pages = icon("M7,19h10V4H7v15zM2,17h4V6H2v11zM18,6v11h4V6h-4z")
    val Recents = icon("M18,4H6c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM18,18H6V6h12v12z")
    val Screenshot = icon("M3,5v4h2V5h4V3H5c-1.1,0 -2,0.9 -2,2zM5,15H3v4c0,1.1 0.9,2 2,2h4v-2H5v-4zM19,19h-4v2h4c1.1,0 2,-0.9 2,-2v-4h-2v4zM19,3h-4v2h4v4h2V5c0,-1.1 -0.9,-2 -2,-2z")
    val Power = icon("M13,3h-2v10h2L13,3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z")
    val Split = icon("M3,15h8v-2H3v2zM3,19h8v-2H3v2zM3,11h8V9H3v2zM3,5v2h8V5H3zM13,5h8v14h-8z")
    val Flashlight = icon("M6,14l3,3v5h6v-5l3,-3V9H6v5zM11,2h2v3h-2zM3.5,5.88l1.41,-1.41 2.12,2.12L5.62,8 3.5,5.88zM16.96,6.59l2.12,-2.12 1.41,1.41L18.38,8l-1.42,-1.41z")
    val Camera = icon("M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z")
    val Calendar = icon("M19,4h-1V2h-2v2H8V2H6v2H5c-1.11,0 -1.99,0.9 -1.99,2L3,20c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM19,20H5V10h14v10zM9,14H7v-2h2v2zM13,14h-2v-2h2v2zM17,14h-2v-2h2v2zM9,18H7v-2h2v2zM13,18h-2v-2h2v2zM17,18h-2v-2h2v2z")
    val Store = icon("M19,6h-2c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6H5c-1.1,0 -1.99,0.9 -1.99,2L3,20c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2zM12,3c1.66,0 3,1.34 3,3H9c0,-1.66 1.34,-3 3,-3zM12,13c-2.76,0 -5,-2.24 -5,-5h2c0,1.66 1.34,3 3,3s3,-1.34 3,-3h2c0,2.76 -2.24,5 -5,5z")
    val Globe = icon("M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM11,19.93c-3.95,-0.49 -7,-3.85 -7,-7.93 0,-0.62 0.08,-1.21 0.21,-1.79L9,15v1c0,1.1 0.9,2 2,2v1.93zM17.9,17.39c-0.26,-0.81 -1,-1.39 -1.9,-1.39h-1v-3c0,-0.55 -0.45,-1 -1,-1H8v-2h2c0.55,0 1,-0.45 1,-1V7h2c1.1,0 2,-0.9 2,-2v-0.41c2.93,1.19 5,4.06 5,7.41 0,2.08 -0.8,3.97 -2.1,5.39z")
    val Mic = icon("M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z")
    val Left = icon("M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z")
    val Star = icon("M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z")
    val Code = icon("M9.4,16.6L4.8,12l4.6,-4.6L8,6l-6,6 6,6 1.4,-1.4zM14.6,16.6l4.6,-4.6 -4.6,-4.6L16,6l6,6 -6,6 -1.4,-1.4z")
    val Image = icon("M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z")
    val Link = icon("M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z")
    val Filter = icon("M10,18h4v-2h-4v2zM3,6v2h18V6H3zM6,13h12v-2H6v2z")
    val Video = icon("M17,10.5V7c0,-0.55 -0.45,-1 -1,-1H4c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h12c0.55,0 1,-0.45 1,-1v-3.5l4,4v-11l-4,4z")
    val Music = icon("M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z")
    val File = icon("M14,2H6c-1.1,0 -1.99,0.9 -1.99,2L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z")
    val Person = icon("M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z")
}

/** Symbol vor einer Zeile: nur das Zeichen in der Akzentfarbe, ohne Fläche (Stil „Nur Symbol“). */
@Composable
fun Orb(icon: ImageVector, size: androidx.compose.ui.unit.Dp = 40.dp, tint: Color = Accent) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.6f))
    }
}

/** An in der Akzentfarbe, aus als Umriss. */
@Composable
fun HomeSwitch(on: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(48.dp, 28.dp).clip(RoundedCornerShape(99.dp))
            .then(if (on) Modifier.background(c.primary) else Modifier.border(1.5.dp, c.onSurfaceVariant, RoundedCornerShape(99.dp)))
            .padding(horizontal = if (on) 4.dp else 6.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(if (on) 20.dp else 14.dp).clip(CircleShape).background(if (on) c.onPrimary else c.onSurfaceVariant)) }
}

@Composable
fun AirButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.clip(RoundedCornerShape(18.dp))
            .then(if (primary) Modifier.background(c.primary) else Modifier.border(1.dp, c.outlineVariant, RoundedCornerShape(18.dp)))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) c.onPrimary else c.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

/** Status- und Navigationsleiste samt Kamera-Aussparung (im Querformat seitlich), ohne Tastatur. */
val WindowInsets.Companion.safeBars: WindowInsets
    @Composable get() = systemBars.union(displayCutout)

/** Wenig Höhe (Handy quer): flacher Seitenkopf, Dock an der Seite, Inhalte zweispaltig. */
@Composable
fun isLow(): Boolean {
    val size = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val h = size.height / androidx.compose.ui.platform.LocalDensity.current.density
    return size.width > size.height && h < 480f
}

/** Höchstbreite einer Seite; breiter wird nur der Rand, der Bildlauf bleibt am Fensterrand. */
val PageWidth = 720.dp

/** Seitenrand, der den Inhalt auf [PageWidth] mittig hält (mindestens [min]). */
fun sidePad(width: Dp, min: Dp = 16.dp): Dp = maxOf(min, (width - PageWidth) / 2 + min)

/** Wortmarke im Verlauf, darunter der große Titel; bei wenig Höhe eine Zeile. */
@Composable
fun Header(title: String, /** Statt der Wortmarke: wohin die Seite gehört. */ parent: String? = null, /** Rechts oben, etwa die Stelle auf der Seite. */ end: (@Composable () -> Unit)? = null, /** Zuletzt: ein angehängter Block ist immer „Zurück“, nie Inhalt, der schon beim Aufbau liefe. */ onBack: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val low = isLow()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = sidePad(maxWidth, 20.dp)
        Column(Modifier.fillMaxWidth().padding(start = side, end = side, top = if (low) 8.dp else 14.dp, bottom = if (low) 4.dp else 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.surface).border(1.dp, c.outlineVariant, CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                        Icon(Ic.Back, t("Zurück", "Back"), tint = c.onSurface, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                }
                if (low) Column(Modifier.weight(1.8f)) {
                    if (parent != null) Text(parent, color = c.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
                    else Text("GIMBO HOME", style = androidx.compose.ui.text.TextStyle(brush = AirGradient, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 3.sp))
                    Text(title, color = c.onBackground, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
                }
                else if (parent != null) Text(parent, color = c.onSurfaceVariant, fontSize = 15.sp, maxLines = 1)
                else Text("GIMBO HOME", style = androidx.compose.ui.text.TextStyle(brush = AirGradient, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 3.sp))
                if (end != null) Box(Modifier.weight(1f).padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) { end() }
            }
            if (!low) Text(title, color = c.onBackground, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
