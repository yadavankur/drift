package app.drift

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.luminance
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
    /** Which of Drift's Now Playing layouts to use (layouts are code; a file only picks one). */
    val layout: PlayerLayout = PlayerLayout.Drift,
    val fonts: SkinFonts = SkinFonts(),
) {
    /** A light skin (pale background): dark status-bar icons, and dark veils instead of white ones. */
    val isLight: Boolean get() = colors.background.luminance() > 0.5f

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

/** Drift's Now Playing layouts (#24). All of them offer every control. */
enum class PlayerLayout(val id: String) {
    Drift("drift"), Tape("tape"), Glass("glass"), Orbit("orbit"), Brutal("brutal")
}

/** Fonts a skin can pick: Android's own, or three bundled open-licence ones (licences in assets/licences). */
enum class FontChoice(val id: String) {
    Sans("sans"), Serif("serif"), Mono("mono"), Orbitron("orbitron"), Cinzel("cinzel"), Bebas("bebas");

    val family: FontFamily
        get() = when (this) {
            Sans -> FontFamily.SansSerif
            Serif -> FontFamily.Serif
            Mono -> FontFamily.Monospace
            Orbitron -> FontFamily(Font(R.font.orbitron_regular), Font(R.font.orbitron_bold, FontWeight.Bold))
            Cinzel -> FontFamily(Font(R.font.cinzel_regular), Font(R.font.cinzel_bold, FontWeight.Bold))
            Bebas -> FontFamily(Font(R.font.bebas_regular))
        }
}

/** [title]: big text (titles, headings); [text]: everything else. */
@Immutable
data class SkinFonts(val title: FontChoice = FontChoice.Sans, val text: FontChoice = FontChoice.Sans) {
    val isDefault: Boolean get() = title == FontChoice.Sans && text == FontChoice.Sans
}

/** Drift's type scale with the skin's fonts. */
private fun typography(f: SkinFonts): Typography {
    val t = Typography()
    if (f.isDefault) return t
    val big = f.title.family
    val small = f.text.family
    return t.copy(
        displayLarge = t.displayLarge.copy(fontFamily = big),
        displayMedium = t.displayMedium.copy(fontFamily = big),
        displaySmall = t.displaySmall.copy(fontFamily = big),
        headlineLarge = t.headlineLarge.copy(fontFamily = big),
        headlineMedium = t.headlineMedium.copy(fontFamily = big),
        headlineSmall = t.headlineSmall.copy(fontFamily = big),
        titleLarge = t.titleLarge.copy(fontFamily = big),
        titleMedium = t.titleMedium.copy(fontFamily = small),
        titleSmall = t.titleSmall.copy(fontFamily = small),
        bodyLarge = t.bodyLarge.copy(fontFamily = small),
        bodyMedium = t.bodyMedium.copy(fontFamily = small),
        bodySmall = t.bodySmall.copy(fontFamily = small),
        labelLarge = t.labelLarge.copy(fontFamily = small),
        labelMedium = t.labelMedium.copy(fontFamily = small),
        labelSmall = t.labelSmall.copy(fontFamily = small),
    )
}

// Drift's original colour names, now read from the skin, so existing code reads the same.
// Outside Compose (draw lambdas, remember blocks), read them into a local first.
val Ink: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.background
val Deep: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.surface
val Coral: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent
val Amber: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent2
val Foam: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.accent3
val Mist: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.textLo
val TextHi: Color @Composable @ReadOnlyComposable get() = LocalSkin.current.colors.textHi
/** For faint layers over the background (pills, tracks, frosted glass): white, or black on a light skin. */
val Veil: Color @Composable @ReadOnlyComposable get() = if (LocalSkin.current.isLight) Color.Black else Color.White

@Composable
fun DriftTheme(skin: Skin = Skin.Base, art: Map<String, androidx.compose.ui.graphics.ImageBitmap> = emptyMap(), content: @Composable () -> Unit) {
    val c = skin.colors
    val scheme = remember(c) {
        if (skin.isLight) lightColorScheme(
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
        ) else darkColorScheme(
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
        if (skin.fonts.isDefault) {
            MaterialTheme(colorScheme = scheme, content = content)
        } else {
            val type = remember(skin.fonts) { typography(skin.fonts) }
            // Text that doesn't name a style follows the skin's text font too.
            MaterialTheme(colorScheme = scheme, typography = type) {
                androidx.compose.material3.ProvideTextStyle(type.bodyLarge, content)
            }
        }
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
