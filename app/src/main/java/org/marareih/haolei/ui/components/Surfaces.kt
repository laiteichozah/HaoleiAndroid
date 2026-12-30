package org.marareih.haolei.ui.components

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.marareih.haolei.ui.theme.LocalIsDark
import org.marareih.haolei.ui.theme.LocalShapes
import org.marareih.haolei.ui.theme.LocalSpacing

/** How a card sits on the backdrop. */
enum class CardTone {
    /** The default: frosted glass in the surface colour. */
    Glass,
    /** A little more opaque and lighter, for things that should lift off a glass card (inner panels). */
    Raised,
    /** A gradient of the theme's own colour, for the one thing on a screen that should be noticed. */
    Accent,
    /** Barely there: a faint tint with no edge, for grouping inside another card. */
    Quiet,
}

/**
 * The colour a glass card actually shows over [backdrop]: its lower (most transparent) alpha composited on the
 * backdrop. Contrast checks use this instead of the opaque scheme colour, because text sits on the blend.
 */
fun glassEffectiveColor(scheme: ColorScheme, dark: Boolean, backdrop: Color): Color =
    scheme.surfaceContainer.copy(alpha = if (dark) 0.58f else 0.82f).compositeOver(backdrop)

/** The fill of a card of the given tone: translucent, so the backdrop's glow shows through a little. */
@Composable
fun cardFill(tone: CardTone): Brush {
    val s = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    return when (tone) {
        CardTone.Glass -> Brush.verticalGradient(
            listOf(
                s.surfaceContainerHigh.copy(alpha = if (dark) 0.70f else 0.90f),
                s.surfaceContainer.copy(alpha = if (dark) 0.58f else 0.82f),
            )
        )
        CardTone.Raised -> Brush.verticalGradient(
            listOf(
                s.surfaceContainerHighest.copy(alpha = if (dark) 0.88f else 0.96f),
                s.surfaceContainerHigh.copy(alpha = if (dark) 0.80f else 0.92f),
            )
        )
        CardTone.Accent -> Brush.linearGradient(
            listOf(
                lerp(s.primaryContainer, s.tertiaryContainer, 0.10f),
                lerp(s.primaryContainer, s.secondaryContainer, 0.70f),
            )
        )
        CardTone.Quiet -> Brush.verticalGradient(listOf(s.onSurface.copy(alpha = 0.05f), s.onSurface.copy(alpha = 0.03f)))
    }
}

/** A fine highlight along the top-left edge fading to nearly nothing: what makes a flat panel read as glass. */
@Composable
fun cardEdge(tone: CardTone): BorderStroke? {
    val s = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    return when (tone) {
        CardTone.Quiet -> null
        CardTone.Accent -> BorderStroke(1.dp, Brush.linearGradient(listOf(s.primary.copy(alpha = 0.45f), s.primary.copy(alpha = 0.08f))))
        else -> BorderStroke(
            1.dp,
            Brush.linearGradient(
                if (dark) listOf(s.onSurface.copy(alpha = 0.20f), s.onSurface.copy(alpha = 0.05f))
                else listOf(Color.White.copy(alpha = 0.95f), s.outlineVariant.copy(alpha = 0.55f))
            ),
        )
    }
}

/**
 * Haolei's card: a rounded, softly translucent panel with a light edge. No drop shadow - depth comes from the glow of
 * the backdrop behind it and from tone - so it also looks right on a translucent fill.
 */
@Composable
fun HaoleiCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    cornerRadius: Dp = LocalShapes.current.card,
    tone: CardTone = CardTone.Glass,
    contentPadding: Dp = LocalSpacing.current.medium,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val edge = cardEdge(tone)
    var surface = modifier.clip(shape).background(cardFill(tone), shape)
    if (edge != null) surface = surface.border(edge, shape)
    if (onClick != null) surface = surface.clickable(role = Role.Button, onClick = onClick)
    val contentColor = if (tone == CardTone.Accent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(modifier = surface.padding(contentPadding), content = content)
    }
}

// ---- screen chrome ----

/** A Scaffold that lets the backdrop show through. Use this instead of Material's for every screen. */
@Composable
fun HaoleiScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    contentWindowInsets: WindowInsets = androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = contentWindowInsets,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun haoleiTopBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
    titleContentColor = MaterialTheme.colorScheme.onSurface,
    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Left-aligned top bar on the backdrop: no fill, serif title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HaoleiTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(title = title, modifier = modifier, navigationIcon = navigationIcon, actions = actions, colors = haoleiTopBarColors())
}

/** Centre-aligned variant for the top-level screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HaoleiCenterTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    androidx.compose.material3.CenterAlignedTopAppBar(
        title = title, modifier = modifier, navigationIcon = navigationIcon, actions = actions, colors = haoleiTopBarColors(),
    )
}

/** Colours of a destination in the navigation bar, rail and drawer: the theme's primary on a soft pill. */
@Composable
fun haoleiNavItemColors(): NavigationBarItemColors = NavigationBarItemDefaults.colors(
    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedTextColor = MaterialTheme.colorScheme.primary,
    indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * The bottom navigation, floating: inset from the screen edges, fully rounded, in the same glass as the cards. The
 * backdrop stays visible around and beneath it instead of ending in a solid strip.
 */
@Composable
fun HaoleiNavigationBar(content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(32.dp)
    val s = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
        NavigationBar(
            modifier = Modifier
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            s.surfaceContainerHighest.copy(alpha = if (dark) 0.92f else 0.96f),
                            s.surfaceContainerHigh.copy(alpha = if (dark) 0.86f else 0.92f),
                        )
                    ),
                    shape,
                )
                .border(cardEdge(CardTone.Glass)!!, shape),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
            content = content,
        )
    }
}

// ---- chips ----

/** A suggestion chip in the glass style (recent words, recent searches, "did you mean"). */
@Composable
fun HaoleiChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val s = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    SuggestionChip(
        onClick = onClick,
        modifier = modifier,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        icon = icon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(16.dp)) } },
        shape = RoundedCornerShape(50),
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = s.surfaceContainerHigh.copy(alpha = if (dark) 0.72f else 0.9f),
            labelColor = s.onSurface,
            iconContentColor = s.primary,
        ),
        border = SuggestionChipDefaults.suggestionChipBorder(enabled = true, borderColor = s.outlineVariant.copy(alpha = 0.7f)),
    )
}

/** Colours for filter chips (sort options, tabs): quiet when off, the theme's container when on. */
@Composable
fun haoleiFilterChipColors(): SelectableChipColors {
    val s = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    return FilterChipDefaults.filterChipColors(
        containerColor = s.surfaceContainerHigh.copy(alpha = if (dark) 0.6f else 0.85f),
        labelColor = s.onSurfaceVariant,
        selectedContainerColor = s.primaryContainer,
        selectedLabelColor = s.onPrimaryContainer,
        selectedLeadingIconColor = s.onPrimaryContainer,
    )
}

// ---- text fields ----

/** Glass fill, a quiet outline that turns into the theme's primary when focused. */
@Composable
fun haoleiTextFieldColors(): TextFieldColors {
    val sc = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = sc.surfaceContainerHigh.copy(alpha = if (dark) 0.85f else 0.95f),
        unfocusedContainerColor = sc.surfaceContainerHigh.copy(alpha = if (dark) 0.65f else 0.85f),
        disabledContainerColor = sc.surfaceContainerHigh.copy(alpha = 0.4f),
        unfocusedBorderColor = sc.outlineVariant.copy(alpha = 0.8f),
        focusedBorderColor = sc.primary,
    )
}

/** Corner radius for form fields (search pills use a fully rounded shape instead). */
val HaoleiFieldShape = RoundedCornerShape(20.dp)
