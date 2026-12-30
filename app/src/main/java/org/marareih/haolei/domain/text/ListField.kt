package org.marareih.haolei.domain.text

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Dictionary list-like fields (examples, synonyms, antonyms, related words) arrive either as a JSON array of strings
 * (`["a","b"]`) or as plain text (`a, b`). This is the one place that understands both, so screens never parse JSON.
 */
object ListField {

    /** Comma/semicolon separated values - for synonyms, antonyms, related words. */
    fun parseWords(raw: String?): List<String> = parse(raw, splitPlainText = true)

    /** One item per example sentence. Plain text is kept whole: sentences legitimately contain commas. */
    fun parseExamples(raw: String?): List<String> = parse(raw, splitPlainText = false)

    private fun parse(raw: String?, splitPlainText: Boolean): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()

        if (text.startsWith("[")) {
            val parsed = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            if (parsed is JsonArray) {
                return parsed.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .map(TextNormalizer::clean)
                    .filter { it.isNotEmpty() }
            }
        }
        return if (splitPlainText) {
            text.split(',', ';', '\n').map(TextNormalizer::clean).filter { it.isNotEmpty() }
        } else {
            text.lines().map(TextNormalizer::clean).filter { it.isNotEmpty() }
        }
    }
}
