package org.marareih.haolei.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Haolei's design tokens. Screens and components read these through the `Local*` composition locals instead of
 * hard-coding numbers, so density, font size and reduced-motion settings apply everywhere consistently.
 * (Colors and typography live in Theme.kt / Themes.kt / Type.kt.)
 */
@Immutable
data class AppSpacing(
    val extraSmall: Dp = 4.dp,
    val small: Dp = 8.dp,
    val medium: Dp = 16.dp,
    val large: Dp = 24.dp,
    val extraLarge: Dp = 32.dp,
    val screenPadding: PaddingValues = PaddingValues(16.dp),
    // Vertical padding for compact list rows (e.g. dictionary entry rows), kept separate from
    // `small`/`medium` since it needs its own density-scaled value.
    val listItemVertical: Dp = 12.dp,
)

@Immutable
data class AppShapes(
    val card: Dp = 24.dp,
    val button: Dp = 24.dp,
    val searchBar: Dp = 28.dp,
    val chip: Dp = 12.dp,
    val small: Dp = 8.dp,
)

@Immutable
data class AppElevation(
    val none: Dp = 0.dp,
    val card: Dp = 1.dp,
    val raised: Dp = 3.dp,
)

@Immutable
data class AppIconSizes(
    val small: Dp = 16.dp,
    val inline: Dp = 20.dp,
    val standard: Dp = 24.dp,
    val feature: Dp = 40.dp,
    val hero: Dp = 96.dp,
)

/** Minimum interactive size recommended by Material and Android accessibility guidance. */
val MinTouchTarget: Dp = 48.dp

@Immutable
data class AppMotion(
    val short: Int = 150,
    val medium: Int = 300,
    val long: Int = 450,
)

val LocalSpacing = staticCompositionLocalOf { AppSpacing() }
val LocalShapes = staticCompositionLocalOf { AppShapes() }
val LocalElevation = staticCompositionLocalOf { AppElevation() }
val LocalIconSizes = staticCompositionLocalOf { AppIconSizes() }
val LocalMotion = staticCompositionLocalOf { AppMotion() }
val LocalFontSize = staticCompositionLocalOf { 15f }
val LocalLineSpacing = staticCompositionLocalOf { 1.4f }

/** True when the user (or the system's animation scale) asked for less motion; decorative animation must be skipped. */
val LocalReduceMotion = staticCompositionLocalOf { false }
