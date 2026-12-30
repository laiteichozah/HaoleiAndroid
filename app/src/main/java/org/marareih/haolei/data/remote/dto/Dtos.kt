package org.marareih.haolei.data.remote.dto

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The wire types of the dictionary API (`API.md` in the backend repository, API version 1, base URL https://api.marareih.org).
 * Version 1 is frozen: it only ever gains optional fields, so every type here ignores what it does not know
 * (the shared `Json` has `ignoreUnknownKeys`) and every optional field has a default.
 */

/**
 * Reads a text field that the server may send as a string, a number or `null`. One badly-typed field must not make a
 * whole page of the dictionary unparseable.
 */
object FlexibleStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        return when (element) {
            is JsonNull -> null
            is JsonPrimitive -> element.content
            is JsonArray, is JsonObject -> element.toString()
        }
    }

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }
}

/** `GET /api/health` */
@Serializable
data class HealthDto(
    val status: String? = null,
    val timestamp: String? = null,
)

/** `GET /api/version`: has anything public changed since my last sync? */
@Serializable
data class VersionDto(
    @SerialName("api_version") val apiVersion: Int = 1,
    @SerialName("data_updated_at") @Serializable(with = FlexibleStringSerializer::class) val dataUpdatedAt: String? = null,
    @SerialName("approved_entries") val approvedEntries: Int = 0,
)

/** `GET /api/snapshot`: describes the latest complete dictionary file. */
@Serializable
data class SnapshotInfoDto(
    val version: Int = 0,
    @SerialName("data_updated_at") @Serializable(with = FlexibleStringSerializer::class) val dataUpdatedAt: String? = null,
    val entries: Int = 0,
    val bytes: Long = 0,
    /** SHA-256 of the `.gz` file exactly as served. */
    val sha256: String = "",
    /** Absolute URL of the file. */
    val url: String = "",
)

/** One page of `GET /api/updates`. */
@Serializable
data class UpdatesDto(
    val since: String? = null,
    val count: Int = 0,
    val results: List<UpdateRowDto> = emptyList(),
    val hasMore: Boolean = false,
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("data_updated_at") @Serializable(with = FlexibleStringSerializer::class) val dataUpdatedAt: String? = null,
    /** Concept ids that were public and no longer are. Only present on the first page, and only when asked for. */
    val removed: List<Int>? = null,
)

/** A changed, currently-approved entry. Carries no pronunciation, etymology, grammar or notes (only the snapshot does). */
@Serializable
data class UpdateRowDto(
    /** The concept id: the same id `/api/word`, `/api/search` and the snapshot use. */
    val id: Int,
    @SerialName("english_word") @Serializable(with = FlexibleStringSerializer::class) val englishWord: String? = null,
    @SerialName("mara_word") @Serializable(with = FlexibleStringSerializer::class) val maraWord: String? = null,
    @SerialName("part_of_speech") @Serializable(with = FlexibleStringSerializer::class) val partOfSpeech: String? = null,
    @Serializable(with = FlexibleStringSerializer::class) val definition: String? = null,
    @SerialName("example_sentence") @Serializable(with = FlexibleStringSerializer::class) val exampleSentence: String? = null,
    @SerialName("updated_at") @Serializable(with = FlexibleStringSerializer::class) val updatedAt: String? = null,
    /** Present when the request asked for `include=meanings` (the app always does). */
    val meanings: List<ApiMeaningDto>? = null,
)

/** One sense of an entry, as sent by `/api/updates?include=meanings` and inside the snapshot. */
@Serializable
data class ApiMeaningDto(
    val id: Int,
    @SerialName("part_of_speech") @Serializable(with = FlexibleStringSerializer::class) val partOfSpeech: String? = null,
    @Serializable(with = FlexibleStringSerializer::class) val definition: String? = null,
    val examples: List<String> = emptyList(),
    /** Entry-level on the server, so every sense of an entry repeats the same lists. */
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    /** The Mara words of this sense, preferred first (`meanings[].translations`). Empty from a server that does not send them. */
    val translations: List<String> = emptyList(),
)

/**
 * `GET /api/word-of-the-day`: one entry in the `/api/updates` row shape plus the UTC `date`. Only what the card shows is read; the
 * server has already screened the word (offensive/distressing words are never returned), the app cannot and does not repeat that.
 * `id` and `date` are required: an answer without them is not a word of the day.
 */
@Serializable
data class WordOfTheDayDto(
    @Serializable(with = FlexibleStringSerializer::class) val date: String? = null,
    val id: Int,
    @SerialName("english_word") @Serializable(with = FlexibleStringSerializer::class) val englishWord: String? = null,
    @SerialName("mara_word") @Serializable(with = FlexibleStringSerializer::class) val maraWord: String? = null,
    @SerialName("part_of_speech") @Serializable(with = FlexibleStringSerializer::class) val partOfSpeech: String? = null,
    @Serializable(with = FlexibleStringSerializer::class) val definition: String? = null,
    @SerialName("example_sentence") @Serializable(with = FlexibleStringSerializer::class) val exampleSentence: String? = null,
    @SerialName("updated_at") @Serializable(with = FlexibleStringSerializer::class) val updatedAt: String? = null,
    val meanings: List<ApiMeaningDto>? = null,
)

/** `POST /api/app/suggestions`. The install token goes in the `X-Install-Id` header, never in the body. */
@Serializable
data class AppSuggestionDto(
    @SerialName("source_word") val sourceWord: String,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("suggested_definition") val suggestedDefinition: String,
    @SerialName("english_word") val englishWord: String? = null,
    @SerialName("mara_word") val maraWord: String? = null,
    @SerialName("suggested_example") val suggestedExample: String? = null,
)

/** `201 { "success": true, "id": 42, "status": "new" }` */
@Serializable
data class AppAckDto(
    val success: Boolean? = null,
    val id: Long? = null,
    val status: String? = null,
)

/** A link of a person in `GET /api/credits`. */
@Serializable
data class CreditLinkDto(
    val label: String? = null,
    val url: String? = null,
)

/** A person or organisation in `GET /api/credits`. */
@Serializable
data class CreditDto(
    val name: String? = null,
    val role: String? = null,
    val links: List<CreditLinkDto> = emptyList(),
    @SerialName("image_url") val imageUrl: String? = null,
)

/**
 * `GET /api/credits`: the Credits, Contributors and Partners of the About screen, as the developer dashboard keeps them. The three
 * lists are nullable so an answer that is not this list at all (none of the three present) can be told from an empty one.
 */
@Serializable
data class CreditsDto(
    @SerialName("updated_at") @Serializable(with = FlexibleStringSerializer::class) val updatedAt: String? = null,
    val credits: List<CreditDto>? = null,
    val contributors: List<CreditDto>? = null,
    val partners: List<CreditDto>? = null,
)

/** Every error body: `{ "error": "...", "code": "...", "fields": { "name": "reason" } }`; `code` and `fields` are optional. */
@Serializable
data class ApiErrorDto(
    val error: String? = null,
    val code: String? = null,
    val fields: Map<String, String>? = null,
)
