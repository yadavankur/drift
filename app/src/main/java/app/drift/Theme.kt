package app.drift

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Skins (#24). A skin only changes how Drift looks, never playback, shuffle, scores or data.
 * Colours are named by role, so a skin file can say what each one is for.
 */
@Immutable
data class SkinColors(
    /** The darkest colour: screens, and text on bright buttons ("Ink"). */
    val background: Color,
    /** Cards, sheets and dialogs ("Deep"). */
    val surface: Color,
    /** The main highlight: play button, switches, the heart ("Coral"). */
    val accent: Color,
    /** The second highlight ("Amber"). */
    val accent2: Color,
    /** The third highlight ("Foam"). */
    val accent3: Color,
    /** Quiet text and icons ("Mist"). */
    val textLo: Color,
    /** Main text ("TextHi"). */
    val textHi: Color,
)

@Immutable
data class Skin(
    val name: String,
    val colors: SkinColors,
    val author: String = "",
    /** Shapes Drift draws for the skin (none for Drift's own look). */
    val decor: Decor = Decor(),
    /** Optional images (only from a .driftskin zip). */
    val pictures: SkinPictures = SkinPictures(),
    /** One emoji that marks the skin in the car, on Drift's own cover tiles (#58). */
    val emblem: String = "",
) {
    companion object {
        /** Drift's own look, always there, and the fallback for any skin that can't be used. */
        val Base = Skin(
            name = "Drift",
            colors = SkinColors(
                background = Color(0xFF0B0D12),
                surface = Color(0xFF161A24),
                accent = Color(0xFFFF7A45),
                accent2 = Color(0xFFFFC069),
                accent3 = Color(0xFF6FE3D0),
                textLo = Color(0xFF8A93A8),
                textHi = Color(0xFFECEFF5),
            ),
        )
    }
}

val LocalSkin = staticCompositionLocalOf { Skin.Base }

// Drift's original colour names, now read from the skin, so existing code reads the same.
// Outside Compose (draw lambdas, remember blocks), read them into a local first.
val Ink: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.background
val Deep: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.surface
val Coral: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent
val Amber: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent2
val Foam: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent3
val Mist: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.textLo
val TextHi: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.textHi

@Composable
fun DriftTheme(skin: Skin = Skin.Base, art: Map<String, androidx.compose.ui.graphics.ImageBitmap> = emptyMap(), content: @Composable () -> Unit) {
    val c = skin.colors
    val scheme = remember(c) {
        darkColorScheme(
            primary = c.accent,
            onPrimary = c.background,
            secondary = c.accent3,
            onSecondary = c.background,
            background = c.background,
            onBackground = c.textHi,
            surface = c.background,
            onSurface = c.textHi,
            surfaceVariant = c.surface,
            onSurfaceVariant = c.textLo,
        )
    }
    CompositionLocalProvider(LocalSkin provides skin, LocalSkinArt provides art) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * Each listener's colour (#43), fixed: it says who's listening (also on the car's badge),
 * so skins never change it. Drift's three main colours, and white for Guest.
 */
private val ListenerColors = listOf(Color(0xFFFF7A45), Color(0xFFFFC069), Color(0xFF6FE3D0))

fun listenerColor(i: Int): Color = ListenerColors.getOrNull(i) ?: Color.White

/** ARGB of [listenerColor], for drawing on bitmaps. */
fun listenerArgb(i: Int): Int = when (i) {
    0 -> 0xFFFF7A45.toInt()
    1 -> 0xFFFFC069.toInt()
    2 -> 0xFF6FE3D0.toInt()
    else -> 0xFF000000.toInt() // Guest's badge is black with a ghost
}
