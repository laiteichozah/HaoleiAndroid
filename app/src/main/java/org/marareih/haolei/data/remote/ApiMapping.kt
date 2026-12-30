package org.marareih.haolei.data.remote

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.model.CreditLink
import org.marareih.haolei.data.model.CreditPerson
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.remote.dto.ApiMeaningDto
import org.marareih.haolei.data.remote.dto.CreditDto
import org.marareih.haolei.data.remote.dto.CreditsDto
import org.marareih.haolei.data.remote.dto.UpdatesDto
import org.marareih.haolei.data.remote.dto.WordOfTheDayDto
import org.marareih.haolei.domain.text.TextNormalizer

/** One page of `/api/updates`, mapped. */
internal data class MappedPage(val upserts: List<EntryPayload>, val removed: Set<Int>, val skipped: Int)

/**
 * API -> persistence mapping. Pure functions (no Android, no I/O), covered by unit tests, shared by the paged updates and
 * the snapshot file so both produce exactly the same rows.
 *
 * Storage conventions the UI already understands (`domain.text.ListField`): list-valued fields are JSON array text.
 */
internal object ApiMapping {
    private val listSerializer = ListSerializer(String.serializer())

    /** `["a","b"]`, or null for nothing: blanks and duplicates removed, NFC. */
    fun listText(items: List<String>): String? =
        items.map(TextNormalizer::clean).filter { it.isNotEmpty() }.distinct()
            .takeIf { it.isNotEmpty() }
            ?.let { Json.encodeToString(listSerializer, it) }

    /** What the word page shows under "Word origin". The server sends structure; the app stores one readable line. */
    fun etymologyText(originLanguage: String?, originWord: String?, description: String?): String? {
        val text = description?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }
        if (text != null) return text
        val language = originLanguage?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }
        val word = originWord?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }
        return when {
            language != null && word != null -> "$language: $word"
            else -> language ?: word
        }
    }

    /**
     * Builds one entry, or null if the record cannot be used (no id, no words, no change time) - the caller counts that as
     * skipped, and a skipped record can never cause the local copy to delete anything.
     *
     * @param meanings null means "the source did not say" (the stored senses are kept); an empty list means "none".
     * @param partial true for rows that do not carry pronunciation/etymology/grammar/notes (see [EntryPayload.partial]).
     */
    fun payload(
        id: Int,
        english: String?,
        mara: String?,
        partOfSpeech: String?,
        updatedAt: String?,
        meanings: List<ApiMeaningDto>?,
        partial: Boolean,
        pronunciation: String? = null,
        alternativeSpellings: List<String> = emptyList(),
        etymology: String? = null,
        grammar: String? = null,
        notes: String? = null,
    ): EntryPayload? {
        val changed = updatedAt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val englishWord = english?.let(TextNormalizer::clean).orEmpty()
        val maraWord = mara?.let(TextNormalizer::clean).orEmpty()
        if (id <= 0 || (englishWord.isEmpty() && maraWord.isEmpty())) return null

        val usable = meanings?.filter { !it.definition.isNullOrBlank() }
        // Synonyms and antonyms belong to the entry on the server (every sense repeats them): store them once, on the entry,
        // so the word page does not show the same list twice.
        val synonyms = usable?.flatMap { it.synonyms }?.let(::listText)
        val antonyms = usable?.flatMap { it.antonyms }?.let(::listText)

        val entry = DictionaryEntry(
            id = id,
            englishWord = englishWord,
            maraWord = maraWord,
            partOfSpeech = partOfSpeech?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            pronunciation = pronunciation?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            synonyms = synonyms,
            antonyms = antonyms,
            notes = notes?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            alternativeSpellings = listText(alternativeSpellings),
            etymology = etymology?.takeIf { it.isNotBlank() },
            grammar = grammar?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            status = "approved",
            updatedAt = changed,
        )
        val senses = usable?.map { meaning(it, entryId = id, showPartOfSpeech = usable.size > 1) }
        return EntryPayload(entry, senses, partial)
    }

    private fun meaning(dto: ApiMeaningDto, entryId: Int, showPartOfSpeech: Boolean) = MeaningEntity(
        id = dto.id,
        entryId = entryId,
        definition = TextNormalizer.clean(dto.definition.orEmpty()),
        // The word page labels each sense with this; it is only useful when the senses differ ("noun" / "adjective").
        category = dto.partOfSpeech?.let(TextNormalizer::clean)?.takeIf { showPartOfSpeech && it.isNotEmpty() },
        exampleSentence = listText(dto.examples),
        synonyms = null,
        antonyms = null,
        maraWords = listText(dto.translations),
    )

    fun page(dto: UpdatesDto): MappedPage {
        var skipped = 0
        val upserts = ArrayList<EntryPayload>(dto.results.size)
        for (row in dto.results) {
            val mapped = payload(
                id = row.id, english = row.englishWord, mara = row.maraWord, partOfSpeech = row.partOfSpeech,
                updatedAt = row.updatedAt, meanings = row.meanings, partial = true,
            )
            if (mapped == null) skipped++ else upserts += mapped
        }
        return MappedPage(upserts, dto.removed.orEmpty().filter { it > 0 }.toSet(), skipped)
    }

    /**
     * The word the server chose for [requestedDate] (`YYYY-MM-DD`, UTC), or null when the answer is not a usable word of the
     * day: no id, no words, or - the important one - an answer for a *different* date (a proxy or cache replaying yesterday's
     * word must never be shown as today's). Text is only cleaned (NFC, whitespace), never filtered: the server already did that.
     */
    fun wordOfTheDay(dto: WordOfTheDayDto, requestedDate: String): WordOfTheDay? {
        if (dto.date?.trim() != requestedDate || dto.id <= 0) return null
        val english = dto.englishWord?.let(TextNormalizer::clean).orEmpty()
        val mara = dto.maraWord?.let(TextNormalizer::clean).orEmpty()
        if (english.isEmpty() && mara.isEmpty()) return null
        val first = dto.meanings?.firstOrNull()
        return WordOfTheDay(
            date = requestedDate,
            id = dto.id,
            englishWord = english,
            maraWord = mara,
            partOfSpeech = dto.partOfSpeech?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            definition = (first?.definition ?: dto.definition)?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            example = (first?.examples?.firstOrNull { it.isNotBlank() } ?: dto.exampleSentence)
                ?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
            updatedAt = dto.updatedAt?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private const val MAX_PEOPLE_PER_GROUP = 200
    private const val MAX_LINKS = 6
    private const val MAX_NAME = 200
    private const val MAX_ROLE = 300
    private const val MAX_LABEL = 60
    private const val PICTURE_PATH = "/api/credits/images/"

    /** An https address without a login, or null. Nothing else is ever shown as a link. */
    private fun httpsUrl(text: String?): HttpUrl? {
        val url = text?.trim()?.toHttpUrlOrNull() ?: return null
        return url.takeIf { it.scheme == "https" && it.username.isEmpty() && it.password.isEmpty() }
    }

    private fun creditPerson(dto: CreditDto, api: HttpUrl): CreditPerson? {
        val name = dto.name?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }?.take(MAX_NAME) ?: return null
        val links = dto.links.mapNotNull { link ->
            val url = httpsUrl(link.url) ?: return@mapNotNull null
            val label = link.label?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }?.take(MAX_LABEL) ?: url.host
            CreditLink(label, url.toString())
        }.take(MAX_LINKS)
        // A picture comes from the API's own host and path, never from somewhere else the server (or anyone in between) names.
        val picture = httpsUrl(dto.imageUrl)?.takeIf {
            it.host == api.host && it.port == api.port && it.encodedPath.startsWith(PICTURE_PATH)
        }?.toString()
        return CreditPerson(name, dto.role?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() }?.take(MAX_ROLE), links, picture)
    }

    /**
     * The About screen's list. Null when [dto] is not the credits list at all (none of the three groups present), so an odd answer
     * can never wipe the list the device already has. People without a name are dropped; links must be https.
     */
    fun credits(dto: CreditsDto, api: HttpUrl): CreditsList? {
        if (dto.credits == null && dto.contributors == null && dto.partners == null) return null
        fun group(items: List<CreditDto>?) = items.orEmpty().take(MAX_PEOPLE_PER_GROUP).mapNotNull { creditPerson(it, api) }
        return CreditsList(dto.updatedAt.orEmpty(), group(dto.credits), group(dto.contributors), group(dto.partners))
    }
}
