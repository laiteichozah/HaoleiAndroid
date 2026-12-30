package org.marareih.haolei.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** The active backdrop colours. Set by [HaoleiTheme]. */
val LocalHaoleiArt = compositionLocalOf<HaoleiArt> {
    HaoleiPalettes.scheme(org.marareih.haolei.data.repository.AppTheme.MIDNIGHT_BLUE, dark = true).toArt(dark = true)
}

/** True when the dark variant of the theme is showing. Components use it to pick glass opacity and edge highlights. */
val LocalIsDark = staticCompositionLocalOf { true }

/**
 * The screen behind everything: a soft vertical gradient with two large glows of the theme's colours, instead of a
 * flat fill. It is drawn once (the brushes are cached per size), never animates, and costs one pass of three
 * rectangles, so it is as cheap as a solid colour. Screens are transparent on top of it.
 */
@Composable
fun HaoleiBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val art = LocalHaoleiArt.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val base = Brush.verticalGradient(
                    0f to art.top,
                    0.45f to art.middle,
                    1f to art.bottom,
                )
                val upper = Brush.radialGradient(
                    colors = listOf(art.glowPrimary, Color.Transparent),
                    center = Offset(w * 0.10f, -h * 0.02f),
                    radius = w * 1.05f,
                )
                val lower = Brush.radialGradient(
                    colors = listOf(art.glowSecondary, Color.Transparent),
                    center = Offset(w * 1.05f, h * 0.60f),
                    radius = w * 0.95f,
                )
                onDrawBehind {
                    drawRect(base)
                    drawRect(upper)
                    drawRect(lower)
                }
            },
        content = content,
    )
}
