package org.marareih.haolei.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.marareih.haolei.data.repository.AppTheme
import kotlin.math.max
import kotlin.math.min

/**
 * One theme = one colour family. Every theme has a real light and a real dark variant, generated from three numbers
 * so the greys, containers and accents of a theme always belong together:
 *
 *  * [hue]: the family (degrees on the colour wheel) - the tint of the background, surfaces and primary;
 *  * [accentHue]: the secondary accent, used sparingly for contrast;
 *  * [neutralSat] / [primarySat]: how tinted the greys are and how vivid the primary is;
 *  * [depth]: how much darker the dark variant goes (1.0 is near-black, for OLED screens).
 *
 * Readability is not left to luck: the primary colours are searched for the lightest/darkest value that still reaches
 * 5:1 against their surface, and `ThemeUiTest` re-checks every text/background pair of every theme in both modes.
 * A warm gold is the shared tertiary, a small nod to the lamp-lit, handwritten feel of a printed dictionary.
 */
internal data class PaletteSeed(
    val hue: Float,
    val accentHue: Float,
    val neutralSat: Float = 0.30f,
    val primarySat: Float = 0.80f,
    val depth: Float = 0f,
)

object HaoleiPalettes {

    internal fun seed(theme: AppTheme): PaletteSeed = when (theme) {
        AppTheme.MIDNIGHT_BLUE, AppTheme.DYNAMIC -> PaletteSeed(hue = 232f, accentHue = 206f)
        AppTheme.ABYSS -> PaletteSeed(hue = 268f, accentHue = 322f, neutralSat = 0.22f, depth = 1f)
        AppTheme.SLATE -> PaletteSeed(hue = 212f, accentHue = 186f, neutralSat = 0.16f, primarySat = 0.40f)
        AppTheme.FOREST -> PaletteSeed(hue = 158f, accentHue = 190f, neutralSat = 0.32f, primarySat = 0.72f)
        AppTheme.PAPER -> PaletteSeed(hue = 24f, accentHue = 348f, neutralSat = 0.40f, primarySat = 0.62f)
        AppTheme.ARCTIC -> PaletteSeed(hue = 196f, accentHue = 252f, neutralSat = 0.30f, primarySat = 0.78f)
    }

    fun scheme(theme: AppTheme, dark: Boolean): ColorScheme =
        if (dark) darkScheme(seed(theme)) else lightScheme(seed(theme))

    /** The two colours a swatch in Settings shows: what the theme is called by, and what it sits on. */
    fun swatch(theme: AppTheme, dark: Boolean): Pair<Color, Color> {
        val s = scheme(theme, dark)
        return s.primary to s.background
    }

    private fun hsl(h: Float, s: Float, l: Float): Color =
        Color.hsl(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))

    /** Walks lightness from [start] in [step]s until [ok] holds (or [limit] is reached), keeping hue and saturation. */
    private fun solve(h: Float, s: Float, start: Float, step: Float, limit: Float, ok: (Color) -> Boolean): Color {
        var l = start
        var c = hsl(h, s, l)
        while (!ok(c) && (if (step < 0) l > limit else l < limit)) { l += step; c = hsl(h, s, l) }
        return c
    }

    internal fun contrast(a: Color, b: Color): Float {
        val hi = max(a.luminance(), b.luminance()); val lo = min(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun darkScheme(p: PaletteSeed): ColorScheme {
        val h = p.hue; val n = p.neutralSat; val d = p.depth
        // The deeper the theme, the closer to black and the flatter the steps between surfaces.
        fun step(base: Float) = base * (1f - 0.55f * d)
        val background = hsl(h, n, step(0.075f))
        val surface = hsl(h, n * 0.92f, step(0.105f))
        val lowest = hsl(h, n, step(0.055f))
        val low = hsl(h, n * 0.92f, step(0.12f))
        val container = hsl(h, n * 0.9f, step(0.145f))
        val high = hsl(h, n * 0.88f, step(0.175f))
        val highest = hsl(h, n * 0.86f, step(0.21f))
        val onSurface = hsl(h, 0.25f, 0.93f)
        val onSurfaceVariant = hsl(h, 0.16f, 0.76f)

        val onPrimary = hsl(h, 0.6f, 0.10f)
        val primary = solve(h, p.primarySat, 0.74f, +0.02f, 0.92f) {
            contrast(it, high) >= 5.2f && contrast(onPrimary, it) >= 5.2f
        }
        val secondary = solve(p.accentHue, 0.62f, 0.76f, +0.02f, 0.92f) { contrast(it, high) >= 5.2f }
        val tertiary = solve(40f, 0.86f, 0.72f, +0.02f, 0.92f) { contrast(it, high) >= 5.2f }

        return darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = hsl(h, p.primarySat * 0.62f, 0.27f), onPrimaryContainer = hsl(h, 0.9f, 0.92f),
            inversePrimary = hsl(h, 0.7f, 0.42f),
            secondary = secondary, onSecondary = hsl(p.accentHue, 0.5f, 0.10f),
            secondaryContainer = hsl(p.accentHue, 0.40f, 0.24f), onSecondaryContainer = hsl(p.accentHue, 0.7f, 0.92f),
            tertiary = tertiary, onTertiary = hsl(40f, 0.7f, 0.12f),
            tertiaryContainer = hsl(38f, 0.45f, 0.24f), onTertiaryContainer = hsl(40f, 0.8f, 0.92f),
            background = background, onBackground = onSurface,
            surface = surface, onSurface = onSurface,
            surfaceVariant = highest, onSurfaceVariant = onSurfaceVariant,
            surfaceTint = primary,
            inverseSurface = hsl(h, 0.10f, 0.90f), inverseOnSurface = hsl(h, 0.2f, 0.15f),
            error = hsl(4f, 0.85f, 0.72f), onError = hsl(4f, 0.8f, 0.12f),
            errorContainer = hsl(4f, 0.5f, 0.26f), onErrorContainer = hsl(4f, 0.8f, 0.92f),
            outline = hsl(h, 0.14f, 0.50f), outlineVariant = hsl(h, 0.18f, 0.30f),
            scrim = Color.Black,
            surfaceBright = highest, surfaceDim = lowest,
            surfaceContainerLowest = lowest, surfaceContainerLow = low, surfaceContainer = container,
            surfaceContainerHigh = high, surfaceContainerHighest = highest,
        )
    }

    private fun lightScheme(p: PaletteSeed): ColorScheme {
        val h = p.hue; val n = p.neutralSat
        val background = hsl(h, n + 0.10f, 0.968f)
        val surface = hsl(h, n, 0.992f)
        val lowest = Color.White
        val low = hsl(h, n, 0.982f)
        val container = hsl(h, n, 0.962f)
        val high = hsl(h, n, 0.946f)
        val highest = hsl(h, n, 0.93f)
        val onSurface = hsl(h, 0.30f, 0.11f)
        val onSurfaceVariant = hsl(h, 0.14f, 0.33f)

        val onPrimary = Color.White
        val primary = solve(h, p.primarySat, 0.46f, -0.02f, 0.18f) {
            contrast(it, surface) >= 5.2f && contrast(onPrimary, it) >= 5.2f
        }
        val secondary = solve(p.accentHue, 0.50f, 0.44f, -0.02f, 0.18f) { contrast(it, surface) >= 5.2f }
        val tertiary = solve(36f, 0.90f, 0.40f, -0.02f, 0.16f) { contrast(it, surface) >= 5.2f }

        return lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = hsl(h, 0.85f, 0.91f), onPrimaryContainer = hsl(h, 0.8f, 0.14f),
            inversePrimary = hsl(h, 0.8f, 0.74f),
            secondary = secondary, onSecondary = Color.White,
            secondaryContainer = hsl(p.accentHue, 0.6f, 0.91f), onSecondaryContainer = hsl(p.accentHue, 0.7f, 0.14f),
            tertiary = tertiary, onTertiary = Color.White,
            tertiaryContainer = hsl(40f, 0.9f, 0.90f), onTertiaryContainer = hsl(36f, 0.9f, 0.14f),
            background = background, onBackground = onSurface,
            surface = surface, onSurface = onSurface,
            surfaceVariant = highest, onSurfaceVariant = onSurfaceVariant,
            surfaceTint = primary,
            inverseSurface = hsl(h, 0.25f, 0.16f), inverseOnSurface = hsl(h, 0.2f, 0.94f),
            error = hsl(4f, 0.72f, 0.42f), onError = Color.White,
            errorContainer = hsl(4f, 0.85f, 0.93f), onErrorContainer = hsl(4f, 0.8f, 0.16f),
            outline = hsl(h, 0.10f, 0.50f), outlineVariant = hsl(h, 0.20f, 0.86f),
            scrim = Color.Black,
            surfaceBright = lowest, surfaceDim = highest,
            surfaceContainerLowest = lowest, surfaceContainerLow = low, surfaceContainer = container,
            surfaceContainerHigh = high, surfaceContainerHighest = highest,
        )
    }
}

/**
 * The colours of the screen's backdrop: a soft vertical gradient with two blurred "glows" of the theme's own colours.
 * It is derived from whatever [ColorScheme] is active - the generated palettes and Android's dynamic (wallpaper)
 * colours alike - so a flat fill is never needed.
 */
@Immutable
class HaoleiArt(
    val top: Color,
    val middle: Color,
    val bottom: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
)

internal fun ColorScheme.toArt(dark: Boolean): HaoleiArt = HaoleiArt(
    top = lerp(background, primaryContainer, if (dark) 0.58f else 0.50f),
    middle = lerp(background, primaryContainer, if (dark) 0.16f else 0.14f),
    bottom = if (dark) lerp(background, Color.Black, 0.30f) else lerp(background, secondaryContainer, 0.30f),
    glowPrimary = primary.copy(alpha = if (dark) 0.30f else 0.20f),
    glowSecondary = secondary.copy(alpha = if (dark) 0.13f else 0.15f),
)
