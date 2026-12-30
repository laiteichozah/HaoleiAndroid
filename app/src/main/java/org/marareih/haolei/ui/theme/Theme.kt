package org.marareih.haolei.ui.theme

import androidx.compose.material3.LocalContentColor
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.data.repository.LayoutDensity

/** Generous, consistent corner radii: the app is made of soft, rounded forms. */
private val HaoleiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

// Scales the app's spacing tokens by the user's chosen list density. DEFAULT matches AppSpacing's
// own defaults exactly so the common case renders identically to before this setting existed.
private fun spacingForDensity(density: LayoutDensity): AppSpacing = when (density) {
    LayoutDensity.COMPACT -> AppSpacing(
        extraSmall = 2.dp, small = 6.dp, medium = 12.dp, large = 18.dp, extraLarge = 24.dp,
        listItemVertical = 8.dp
    )
    LayoutDensity.DEFAULT -> AppSpacing()
    LayoutDensity.COMFORTABLE -> AppSpacing(
        extraSmall = 6.dp, small = 12.dp, medium = 20.dp, large = 28.dp, extraLarge = 36.dp,
        listItemVertical = 16.dp
    )
}

/**
 * Applies colours, type, shapes, spacing tokens and the gradient backdrop. Everything inside is transparent on top of
 * the backdrop unless a component draws its own surface (cards, bars, sheets).
 *
 * @param dynamicColor use Android's wallpaper-derived colours (Android 12+) instead of Haolei's own palette; the
 *   backdrop is derived from them too.
 * @param backdrop draw the full-screen gradient backdrop. Off for floating popups, which sit over other apps and
 *   bring their own opaque surface.
 */
@Composable
fun HaoleiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    appTheme: AppTheme = AppTheme.MIDNIGHT_BLUE,
    density: LayoutDensity = LayoutDensity.DEFAULT,
    fontSize: Float = 15f,
    lineSpacing: Float = 1.4f,
    reduceMotion: Boolean = false,
    backdrop: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        remember(appTheme, darkTheme) { HaoleiPalettes.scheme(appTheme, darkTheme) }
    }
    val art = remember(colorScheme, darkTheme) { colorScheme.toArt(darkTheme) }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // The app draws edge-to-edge (enforced from targetSdk 35), so bar colours come from the content behind
            // them; only the icon tint has to follow the theme.
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalSpacing provides spacingForDensity(density),
        LocalShapes provides AppShapes(),
        LocalElevation provides AppElevation(),
        LocalIconSizes provides AppIconSizes(),
        LocalMotion provides AppMotion(),
        LocalReduceMotion provides reduceMotion,
        LocalFontSize provides fontSize,
        LocalLineSpacing provides lineSpacing,
        LocalHaoleiArt provides art,
        LocalIsDark provides darkTheme,
        // No opaque Surface sits behind the screens any more, so say what text defaults to.
        LocalContentColor provides colorScheme.onBackground,
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = Typography, shapes = HaoleiShapes) {
            if (backdrop) HaoleiBackdrop { content() } else content()
        }
    }
}
