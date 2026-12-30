package org.marareih.haolei.ui.quicklookup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.marareih.haolei.quicklookup.ClipboardOffer
import org.marareih.haolei.ui.components.CardTone
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.IconBadge

/**
 * "You copied “word” - look it up?" Shown at the top of Haolei, only in the "Offer to look it up" mode, only for a new
 * copy that passed the text filter. Dismisses itself after a while; nothing about it is stored.
 */
@Composable
fun ClipboardOfferBanner(
    offer: ClipboardOffer?,
    onLookup: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(offer) {
        if (offer != null) {
            delay(AUTO_HIDE_MS)
            onDismiss()
        }
    }
    AnimatedVisibility(
        visible = offer != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier,
    ) {
        // Keep the last text while the exit animation plays.
        val text = offer?.text.orEmpty()
        Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 560.dp)) {
            HaoleiCard(
                tone = CardTone.Raised,
                contentPadding = 10.dp,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("clipboard-offer"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(Icons.Default.Search, size = 36.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("You copied", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("“$text”", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onLookup(text) }, modifier = Modifier.testTag("clipboard-offer-lookup")) { Text("Look up") }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp).testTag("clipboard-offer-dismiss")) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss")
                    }
                }
            }
            Spacer(Modifier.size(0.dp))
        }
    }
}

private const val AUTO_HIDE_MS = 15_000L
