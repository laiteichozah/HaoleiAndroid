package org.marareih.haolei.ui.settings

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.marareih.haolei.data.model.CreditPerson
import org.marareih.haolei.data.repository.CreditsState
import java.io.File

/** The first letter or digit of a name, in capitals, for someone without a picture ("?" when there is none). */
internal fun creditInitial(name: String): String {
    val first = name.codePoints().filter { Character.isLetterOrDigit(it) }.findFirst()
    return if (first.isPresent) String(Character.toChars(Character.toUpperCase(first.asInt))) else "?"
}

/**
 * A picture file as a bitmap no bigger than needed for a small avatar, or null when it cannot be read (the letter is shown then).
 * Pictures are stored at most 512 px wide; this only reads them down to about 256 px.
 */
internal fun decodeAvatar(file: File): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    val shortSide = minOf(bounds.outWidth, bounds.outHeight)
    while (shortSide / (sample * 2) >= 256) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}

/**
 * The Credits, Contributors and Partners of the About dialog: a heading for each group that has someone in it, then each person with
 * a picture (or the first letter of the name), the name, the role, and their links. Only [CreditsState.revision] changes when a
 * picture has just arrived, so it is part of the key that makes a picture be looked for again.
 */
@Composable
internal fun CreditsSection(state: CreditsState, imageFile: (String) -> File?) {
    val list = state.list
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CreditGroup("Credits", CreditsIntro.CREDITS, list.credits, state.revision, imageFile)
        CreditGroup("Contributors", CreditsIntro.CONTRIBUTORS, list.contributors, state.revision, imageFile)
        CreditGroup("Partners", CreditsIntro.PARTNERS, list.partners, state.revision, imageFile)
    }
}

/** The line under each group's heading. The website's About page says exactly the same (dictionary/credits.js). */
internal object CreditsIntro {
    const val CREDITS = "With sincere appreciation for the people and teams whose work brought Haolei to life."
    const val CONTRIBUTORS = "With gratitude to those who generously shared their knowledge, time and care to enrich the Mara dictionary."
    const val PARTNERS = "In proud collaboration with the organisations that support the preservation and promotion of the Mara language."
}

/** A group with nobody in it draws nothing at all: no heading and no line. */
@Composable
private fun CreditGroup(title: String, intro: String, people: List<CreditPerson>, revision: Int, imageFile: (String) -> File?) {
    if (people.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(intro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        people.forEach { CreditRow(it, revision, imageFile) }
    }
}

@Composable
private fun CreditRow(person: CreditPerson, revision: Int, imageFile: (String) -> File?) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        CreditAvatar(person, revision, imageFile)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(person.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            person.role?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (person.links.isNotEmpty()) {
                val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
                Text(
                    text = buildAnnotatedString {
                        person.links.forEachIndexed { index, link ->
                            if (index > 0) append("  ·  ")
                            withLink(LinkAnnotation.Url(link.url, style)) { append(link.label) }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun CreditAvatar(person: CreditPerson, revision: Int, imageFile: (String) -> File?) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, person.imageUrl, revision) {
        val file = person.imageUrl?.let(imageFile)
        value = if (file == null) null else withContext(Dispatchers.IO) { runCatching { decodeAvatar(file) }.getOrNull() }
    }
    val shape = RoundedCornerShape(12.dp)
    val picture = bitmap
    if (picture != null) {
        Image(
            bitmap = picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(shape).testTag("credit-picture"),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp).clip(shape).background(MaterialTheme.colorScheme.primaryContainer).testTag("credit-initial"),
        ) {
            Text(creditInitial(person.name), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
