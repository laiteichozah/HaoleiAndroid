package org.marareih.haolei.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.text
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.SyncDisabled
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.ui.model.EntryRowModel
import org.marareih.haolei.ui.theme.HaoleiSerif
import org.marareih.haolei.ui.theme.LocalFontSize
import org.marareih.haolei.ui.theme.LocalIconSizes
import org.marareih.haolei.ui.theme.LocalIsDark
import org.marareih.haolei.ui.theme.LocalLineSpacing
import org.marareih.haolei.ui.theme.LocalReduceMotion
import org.marareih.haolei.ui.theme.LocalShapes
import org.marareih.haolei.ui.theme.LocalSpacing

// ---- small building blocks ----

/** A small rounded label, e.g. a part of speech. Tinted with [color]; the text keeps full contrast. */
@Composable
fun TagPill(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.tertiary) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        modifier = modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** An icon in a softly tinted rounded square: the leading mark of settings rows, study options and tiles. */
@Composable
fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(
                Brush.linearGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.08f))),
                RoundedCornerShape(size * 0.32f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** Heart toggle. Announces the word it acts on, has a 48dp target, and pops on toggle unless motion is reduced. */
@Composable
fun FavoriteButton(
    isFavorite: Boolean,
    word: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = LocalIconSizes.current.inline,
) {
    val reduceMotion = LocalReduceMotion.current
    val scale = remember { Animatable(1f) }
    LaunchedEffect(isFavorite) {
        if (isFavorite && !reduceMotion) {
            scale.animateTo(1.3f, spring(stiffness = Spring.StiffnessHigh))
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }
    IconButton(onClick = onToggle, modifier = modifier) {
        Icon(
            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = if (isFavorite) "Remove $word from favorites" else "Add $word to favorites",
            tint = if (isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(iconSize).scale(scale.value),
        )
    }
}

// ---- dictionary content ----

/** One dictionary result / browse / favorite row: a glass card with the headword set in the serif. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DictionaryRow(
    model: EntryRowModel,
    isFavorite: Boolean,
    onFavoriteClick: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    query: String = "",
    note: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val spacing = LocalSpacing.current
    val fontSize = LocalFontSize.current
    val lineSpacing = LocalLineSpacing.current
    val shape = RoundedCornerShape(LocalShapes.current.card * 0.75f)
    Box(modifier = modifier.fillMaxWidth().padding(horizontal = spacing.medium, vertical = spacing.extraSmall)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(cardFill(CardTone.Glass), shape)
                .border(cardEdge(CardTone.Glass)!!, shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = spacing.medium, end = spacing.extraSmall, top = spacing.listItemVertical, bottom = spacing.listItemVertical),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = highlightText(model.headword, query),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    model.partOfSpeech?.let {
                        Spacer(Modifier.width(spacing.small))
                        TagPill(it.lowercase())
                    }
                }
                Text(
                    text = model.translation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * lineSpacing).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                model.teaser?.let {
                    Text(
                        text = highlightText(it, query),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = (fontSize * 0.9f).sp,
                        lineHeight = (fontSize * 0.9f * lineSpacing).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                note?.let {
                    Text(text = it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 4.dp))
                }
            }
            FavoriteButton(isFavorite = isFavorite, word = model.headword, onToggle = onFavoriteClick)
        }
    }
}

/** An example sentence, set as a quotation: a thin accent rule and the serif italic. */
@Composable
fun QuoteBlock(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(
                    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)),
                    RoundedCornerShape(50),
                )
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = HaoleiSerif,
            fontStyle = FontStyle.Italic,
            fontSize = 17.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** The Word of the Day: the single most prominent thing on Home. */
@Composable
fun WotdHeroCard(
    model: EntryRowModel,
    definition: String?,
    example: String?,
    isFavorite: Boolean,
    onFavoriteClick: () -> Unit,
    /** Null hides the speaker: used when the word's language cannot be spoken (Mara, for now). */
    onSpeakClick: (() -> Unit)?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** An optional link under the word, e.g. "Previous words". */
    secondaryAction: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    HaoleiCard(modifier = modifier, onClick = onClick, tone = CardTone.Accent, cornerRadius = 28.dp, contentPadding = 20.dp) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // A large, faint initial: the page of a dictionary, not a decoration that competes with the word.
            Text(
                text = model.headword.firstOrNull { it.isLetter() }?.uppercaseChar()?.toString().orEmpty(),
                fontFamily = HaoleiSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 210.sp,
                color = scheme.primary.copy(alpha = 0.11f),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 40.dp, y = 70.dp).clearAndSetSemantics { },
            )
            Column(verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.small)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .background(scheme.primary.copy(alpha = 0.16f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("WORD OF THE DAY", style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                        }
                    }
                    if (onSpeakClick != null) {
                        IconButton(onClick = onSpeakClick) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Listen to ${model.headword}", tint = scheme.primary)
                        }
                    }
                    FavoriteButton(isFavorite = isFavorite, word = model.headword, onToggle = onFavoriteClick, iconSize = LocalIconSizes.current.standard)
                }
                Spacer(Modifier.height(2.dp))
                Text(text = model.headword, style = MaterialTheme.typography.displaySmall, color = scheme.onPrimaryContainer)
                model.partOfSpeech?.let {
                    Text(
                        text = it.lowercase(),
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = HaoleiSerif,
                        fontStyle = FontStyle.Italic,
                        color = scheme.tertiary,
                    )
                }
                Text(text = model.translation, style = MaterialTheme.typography.headlineSmall, color = scheme.primary)
                definition?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.82f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                example?.let { QuoteBlock("“$it”", modifier = Modifier.padding(top = 4.dp)) }
                secondaryAction?.invoke()
            }
        }
    }
}

// ---- headings, empty states, status ----

/** A small, spaced, uppercase label that introduces a group. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = LocalSpacing.current.small, bottom = LocalSpacing.current.extraSmall),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { heading() }) {
            Box(
                Modifier
                    .size(width = 14.dp, height = 3.dp)
                    .background(
                        Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)),
                        RoundedCornerShape(50),
                    )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.3.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Shown in capitals, announced (and found by tests) as written: screen readers handle all-caps poorly.
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(title) },
            )
        }
        action?.invoke()
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxSize().padding(LocalSpacing.current.large),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(LocalIconSizes.current.hero)
                .background(Brush.radialGradient(listOf(scheme.primary.copy(alpha = 0.30f), Color.Transparent)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(cardFill(CardTone.Raised), CircleShape)
                    .border(cardEdge(CardTone.Raised)!!, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = scheme.primary)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

/**
 * Compact, non-intrusive indicator of the dictionary's state. It describes reality - "Offline" while still serving
 * the local dictionary is good news, not an error - and never blocks anything.
 */
@Composable
fun SyncStatusChip(status: SyncStatus, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val (icon, label, tone) = statusPresentation(status)
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    val container = when (tone) {
        StatusTone.Neutral -> scheme.surfaceContainerHigh.copy(alpha = if (dark) 0.8f else 0.92f)
        StatusTone.Good -> scheme.secondaryContainer
        StatusTone.Warning -> scheme.tertiary.copy(alpha = 0.18f).compositeOver(scheme.surfaceContainerHigh)
        StatusTone.Bad -> scheme.errorContainer
    }
    val content = when (tone) {
        StatusTone.Neutral -> scheme.onSurfaceVariant
        StatusTone.Good -> scheme.onSecondaryContainer
        StatusTone.Warning -> scheme.tertiary
        StatusTone.Bad -> scheme.onErrorContainer
    }
    val base = modifier.semantics(mergeDescendants = true) { contentDescription = "Dictionary status: $label" }
    val shape = RoundedCornerShape(50)
    val chip: @Composable () -> Unit = {
        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            if (status.phase == SyncPhase.SYNCING || status.phase == SyncPhase.INITIALIZING) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = content)
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = content)
            }
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, modifier = base, shape = shape, color = container, border = cardEdge(CardTone.Glass), content = chip)
    } else {
        Surface(modifier = base, shape = shape, color = container, border = cardEdge(CardTone.Glass), content = chip)
    }
}

enum class StatusTone { Neutral, Good, Warning, Bad }

fun statusPresentation(status: SyncStatus): Triple<ImageVector, String, StatusTone> = when (status.phase) {
    SyncPhase.INITIALIZING -> Triple(Icons.Default.Inventory2, "Preparing dictionary…", StatusTone.Neutral)
    SyncPhase.OFFLINE -> Triple(Icons.Default.CloudOff, "Offline · local dictionary", StatusTone.Neutral)
    SyncPhase.WAITING_FOR_WIFI -> Triple(Icons.Default.Wifi, "Update waits for Wi-Fi", StatusTone.Neutral)
    SyncPhase.SYNCING -> Triple(Icons.Default.SystemUpdateAlt, "Updating dictionary…", StatusTone.Neutral)
    SyncPhase.UPDATED -> Triple(Icons.Default.CloudDone, "Updated · ${status.lastChanges} changes", StatusTone.Good)
    SyncPhase.UP_TO_DATE -> Triple(Icons.Default.CloudDone, "Up to date", StatusTone.Good)
    SyncPhase.NOT_YET_SYNCED -> Triple(Icons.Default.Inventory2, "Built-in dictionary · not updated yet", StatusTone.Neutral)
    SyncPhase.FAILED -> Triple(Icons.Default.ErrorOutline, "Update failed · using local dictionary", StatusTone.Warning)
    SyncPhase.AUTO_SYNC_OFF -> Triple(Icons.Default.SyncDisabled, "Automatic updates off", StatusTone.Neutral)
}

// ---- settings rows ----

@Composable
fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        leadingContent = icon?.let { { IconBadge(it, size = 36.dp) } },
        trailingContent = {
            // The row is the click target (and announces its state); the switch itself only displays it.
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

@Composable
fun SettingsSliderItem(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueDisplay: String,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(valueDisplay, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            steps = steps,
            modifier = Modifier.semantics { contentDescription = "$title: $valueDisplay" },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        )
    }
}

@Composable
fun SettingsActionItem(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    onClick: () -> Unit,
    trailingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = subtitle?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        leadingContent = { IconBadge(icon, size = 36.dp) },
        trailingContent = trailingIcon?.let { { Icon(it, null, modifier = Modifier.size(LocalIconSizes.current.inline)) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

/** Label/value pair used in info lists. */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

/** Decorative content that a screen reader should skip. */
fun Modifier.decorative(): Modifier = this.clearAndSetSemantics { }
