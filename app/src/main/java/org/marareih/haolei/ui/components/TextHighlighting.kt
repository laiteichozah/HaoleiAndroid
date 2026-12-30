package org.marareih.haolei.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.marareih.haolei.domain.text.HighlightMatcher

/** Highlights every occurrence of [query] in [text], ignoring case and accents ("tlah" lights up inside "tlâh"). */
@Composable
fun highlightText(
    text: String,
    query: String,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
): AnnotatedString = remember(text, query, highlightColor) {
    val ranges = if (query.isBlank()) emptyList() else HighlightMatcher.ranges(text, query)
    if (ranges.isEmpty()) {
        AnnotatedString(text)
    } else {
        buildAnnotatedString {
            var cursor = 0
            for (range in ranges) {
                append(text.substring(cursor, range.first))
                withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)) {
                    append(text.substring(range.first, range.last + 1))
                }
                cursor = range.last + 1
            }
            append(text.substring(cursor))
        }
    }
}
