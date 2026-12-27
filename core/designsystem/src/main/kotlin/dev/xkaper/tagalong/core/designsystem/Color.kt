package dev.xkaper.tagalong.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** The four color schemes in Settings. Seeds are primary, primary container, secondary container, tertiary container. */
enum class Palette(val primary: Color, val primaryContainer: Color, val secondary: Color, val tertiary: Color) {
    Fern(Color(0xFF00522F), Color(0xFF6BF5A8), Color(0xFFFFE05C), Color(0xFFFFB3DA)),
    Clay(Color(0xFF7A2A00), Color(0xFFFFB68F), Color(0xFFC8F06A), Color(0xFFA9D4FF)),
    Dive(Color(0xFF003F6B), Color(0xFF8FD0FF), Color(0xFFFFD166), Color(0xFFFFB1A3)),
    Plum(Color(0xFF6A0F45), Color(0xFFFF9FCB), Color(0xFFB7F0C1), Color(0xFFFFD98A)),
}

/** Colors the pictures use that Material has no role for. */
@Immutable
data class ExtraColors(
    /** Content rows: white in light, a raised green in dark. */
    val row: Color,
    /** The bottom bar and other surfaces that look the same in both themes. */
    val bar: Color, val onBar: Color, val onBarQuiet: Color, val barMint: Color,
    /** The Reading screen. */
    val deep: Color, val deepShape: Color, val deepButton: Color,
    /** Stronger shades behind icons on yellow, pink and mint cards. */
    val secondaryStrong: Color, val tertiaryStrong: Color, val primaryStrong: Color,
    val codeBackground: Color, val onCode: Color,
)

val LocalExtraColors = staticCompositionLocalOf<ExtraColors> { error("No theme") }

private val black = Color.Black
private val white = Color.White

private fun ink(seed: Color) = lerp(lerp(seed, Color(0xFF808080), 0.1f), black, 0.8f)

internal fun colorsFor(p: Palette, dark: Boolean): ColorScheme {
    val fern = p == Palette.Fern
    val onSecondary = if (fern) Color(0xFF2B2200) else ink(p.secondary)
    val onTertiary = if (fern) Color(0xFF3D0028) else ink(p.tertiary)
    val deepInk = if (fern) Color(0xFF00210F) else lerp(p.primary, black, 0.62f)
    return if (!dark) {
        val surface = if (fern) Color(0xFFF2FBF1) else lerp(p.primaryContainer, white, 0.9f)
        val container = if (fern) Color(0xFFE2F1E3) else lerp(p.primaryContainer, white, 0.76f)
        val high = if (fern) Color(0xFFD3E7D6) else lerp(p.primaryContainer, Color(0xFFF1F1F1), 0.62f)
        lightColorScheme(
            primary = p.primary, onPrimary = white, primaryContainer = p.primaryContainer, onPrimaryContainer = deepInk,
            secondary = lerp(p.secondary, black, 0.62f), onSecondary = white, secondaryContainer = p.secondary, onSecondaryContainer = onSecondary,
            tertiary = lerp(p.tertiary, black, 0.62f), onTertiary = white, tertiaryContainer = p.tertiary, onTertiaryContainer = onTertiary,
            error = Color(0xFFBA1A1A), onError = white, errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
            background = surface, onBackground = if (fern) Color(0xFF0E1F15) else lerp(p.primary, black, 0.72f),
            surface = surface, onSurface = if (fern) Color(0xFF0E1F15) else lerp(p.primary, black, 0.72f),
            surfaceVariant = high, onSurfaceVariant = if (fern) Color(0xFF3F5346) else lerp(lerp(p.primary, Color(0xFF606060), 0.6f), black, 0.25f),
            surfaceContainerLowest = white, surfaceContainerLow = lerp(surface, container, 0.5f), surfaceContainer = container,
            surfaceContainerHigh = high, surfaceContainerHighest = lerp(high, black, 0.05f), surfaceBright = white, surfaceDim = high,
            outline = if (fern) Color(0xFF6B7F72) else lerp(p.primary, Color(0xFF909090), 0.7f), outlineVariant = high,
            surfaceTint = p.primary, scrim = black,
        )
    } else {
        val surface = if (fern) Color(0xFF0A1410) else lerp(lerp(p.primary, Color(0xFF202020), 0.55f), black, 0.66f)
        fun up(fernColor: Long, amount: Float) = if (fern) Color(fernColor) else lerp(surface, lerp(p.primaryContainer, Color(0xFF909090), 0.6f), amount)
        val text = if (fern) Color(0xFFDFEDE1) else lerp(p.primaryContainer, white, 0.8f)
        darkColorScheme(
            primary = p.primaryContainer, onPrimary = deepInk,
            primaryContainer = if (fern) Color(0xFF0B6B41) else lerp(p.primary, p.primaryContainer, 0.12f),
            onPrimaryContainer = if (fern) Color(0xFFC9FFDC) else lerp(p.primaryContainer, white, 0.65f),
            secondary = p.secondary, onSecondary = onSecondary, secondaryContainer = p.secondary, onSecondaryContainer = onSecondary,
            tertiary = p.tertiary, onTertiary = onTertiary, tertiaryContainer = p.tertiary, onTertiaryContainer = onTertiary,
            error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
            background = surface, onBackground = text, surface = surface, onSurface = text,
            surfaceVariant = up(0xFF22342A, 0.17f), onSurfaceVariant = if (fern) Color(0xFFAABFAF) else lerp(text, Color(0xFF808080), 0.35f),
            surfaceContainerLowest = lerp(surface, black, 0.3f), surfaceContainerLow = lerp(surface, up(0xFF16241C, 0.08f), 0.5f),
            surfaceContainer = up(0xFF16241C, 0.08f), surfaceContainerHigh = up(0xFF22342A, 0.17f), surfaceContainerHighest = up(0xFF2B3F34, 0.24f),
            surfaceBright = up(0xFF1C2C23, 0.12f), surfaceDim = surface,
            outline = if (fern) Color(0xFF82968A) else lerp(text, Color(0xFF606060), 0.55f), outlineVariant = up(0xFF22342A, 0.17f),
            surfaceTint = p.primaryContainer, scrim = black,
        )
    }
}

internal fun extrasFor(p: Palette, scheme: ColorScheme, dark: Boolean): ExtraColors {
    val fern = p == Palette.Fern
    return ExtraColors(
        row = if (dark) scheme.surfaceBright else white,
        bar = p.primary, onBar = white, onBarQuiet = lerp(p.primaryContainer, white, 0.45f), barMint = p.primaryContainer,
        deep = lerp(p.primary, black, 0.25f), deepShape = lerp(p.primary, black, 0.12f), deepButton = lerp(p.primary, p.primaryContainer, 0.09f),
        secondaryStrong = if (fern) Color(0xFFFFCB1F) else lerp(p.secondary, lerp(p.secondary, black, 0.3f), 0.45f),
        tertiaryStrong = if (fern) Color(0xFFFF8CC8) else lerp(p.tertiary, lerp(p.tertiary, black, 0.3f), 0.45f),
        primaryStrong = lerp(p.primaryContainer, white, 0.4f),
        codeBackground = if (fern) Color(0xFF00210F) else lerp(p.primary, black, 0.62f), onCode = lerp(p.primaryContainer, white, 0.65f),
    )
}
