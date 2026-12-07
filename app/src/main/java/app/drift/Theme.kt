package app.drift

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0B0D12)
val Deep = Color(0xFF161A24)
val Coral = Color(0xFFFF7A45)
val Amber = Color(0xFFFFC069)
val Foam = Color(0xFF6FE3D0)
val Mist = Color(0xFF8A93A8)
val TextHi = Color(0xFFECEFF5)

private val scheme = darkColorScheme(
    primary = Coral,
    onPrimary = Ink,
    secondary = Foam,
    onSecondary = Ink,
    background = Ink,
    onBackground = TextHi,
    surface = Ink,
    onSurface = TextHi,
    surfaceVariant = Deep,
    onSurfaceVariant = Mist,
)

@Composable
fun DriftTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Each listener's colour (#43): Drift's three main colours, and white for Guest. */
fun listenerColor(i: Int): Color = when (i) {
    0 -> Coral
    1 -> Amber
    2 -> Foam
    else -> Color.White
}

/** ARGB of [listenerColor], for drawing on bitmaps. */
fun listenerArgb(i: Int): Int = when (i) {
    0 -> 0xFFFF7A45.toInt()
    1 -> 0xFFFFC069.toInt()
    2 -> 0xFF6FE3D0.toInt()
    else -> 0xFF000000.toInt() // Guest's badge is black with a ghost
}
