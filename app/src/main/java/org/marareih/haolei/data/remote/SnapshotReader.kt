package org.marareih.haolei.data.remote

import android.util.JsonReader
import android.util.JsonToken
import android.util.MalformedJsonException
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.remote.dto.ApiMeaningDto
import java.io.InputStream
import java.io.InputStreamReader
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/** A decoded snapshot file. */
internal data class ParsedSnapshot(
    val version: Int,
    val dataUpdatedAt: String?,
    val payloads: List<EntryPayload>,
    /** Records that could not be used. A snapshot with skipped records is never used to delete anything. */
    val skipped: Int,
)

/**
 * Reads the dictionary snapshot (`GET /api/snapshot/snapshot-vN.json.gz`): a gzip file - several gzip members back to
 * back, which `GZIPInputStream` reads as one stream - holding `{"version", "data_updated_at", "entries": [...]}`.
 *
 * Streamed with [JsonReader], one entry at a time, so memory use is the entries kept, not the file twice over; and the
 * SHA-256 of the raw `.gz` is computed on the way and compared with the value the API advertised. A file whose checksum
 * does not match is rejected as a whole - nothing from it is ever applied.
 */
internal object SnapshotReader {

    /** @throws IllegalArgumentException if the file is corrupt, truncated, not a snapshot, or fails its checksum. */
    fun read(raw: InputStream, expectedSha256: String): ParsedSnapshot {
        val digest = MessageDigest.getInstance("SHA-256")
        val counted = DigestInputStream(raw, digest)
        var version = 0
        var dataUpdatedAt: String? = null
        var skipped = 0
        val payloads = ArrayList<EntryPayload>()
        var sawEntries = false

        try {
            val gzip = GZIPInputStream(counted, BUFFER)
            val reader = JsonReader(InputStreamReader(gzip, Charsets.UTF_8))
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "version" -> version = reader.int() ?: 0
                    "data_updated_at" -> dataUpdatedAt = reader.string()
                    "entries" -> {
                        sawEntries = true
                        reader.beginArray()
                        while (reader.hasNext()) {
                            val payload = readEntry(reader)
                            if (payload == null) skipped++ else payloads += payload
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            // Read to the very end so the checksum covers the whole file (the JSON reader stops at the closing brace).
            val sink = ByteArray(BUFFER)
            while (gzip.read(sink) >= 0) Unit
            while (counted.read(sink) >= 0) Unit
        } catch (e: MalformedJsonException) {
            throw IllegalArgumentException("the snapshot is not valid JSON")
        } catch (e: ZipException) {
            throw IllegalArgumentException("the snapshot is not a valid gzip file")
        } catch (e: IllegalStateException) {
            throw IllegalArgumentException("the snapshot does not have the expected structure")
        }

        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        require(actual.equals(expectedSha256.trim(), ignoreCase = true)) { "the snapshot failed its checksum" }
        require(sawEntries) { "the snapshot has no entries list" }
        return ParsedSnapshot(version, dataUpdatedAt, payloads, skipped)
    }

    private fun readEntry(r: JsonReader): EntryPayload? {
        var id = 0
        var english: String? = null
        var mara: String? = null
        var pos: String? = null
        var updatedAt: String? = null
        var pronunciation: String? = null
        var etymology: String? = null
        var grammar: String? = null
        var notes: String? = null
        var alternatives: List<String> = emptyList()
        var meanings: List<ApiMeaningDto>? = null

        if (r.peek() != JsonToken.BEGIN_OBJECT) {
            r.skipValue()
            return null
        }
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "id" -> id = r.int() ?: 0
                "english_word" -> english = r.string()
                "mara_word" -> mara = r.string()
                "part_of_speech" -> pos = r.string()
                "updated_at" -> updatedAt = r.string()
                "grammar" -> grammar = r.string()
                "notes" -> notes = r.string()
                "alternative_spellings" -> alternatives = r.strings()
                "pronunciation" -> pronunciation = readObject(r)["ipa"]
                "etymology" -> readObject(r).let {
                    etymology = ApiMapping.etymologyText(it["origin_language"], it["origin_word"], it["description"])
                }
                "meanings" -> meanings = readMeanings(r)
                else -> r.skipValue() // categories, and whatever a later version of the API adds
            }
        }
        r.endObject()
        return ApiMapping.payload(
            id = id, english = english, mara = mara, partOfSpeech = pos, updatedAt = updatedAt, meanings = meanings,
            partial = false, pronunciation = pronunciation, alternativeSpellings = alternatives,
            etymology = etymology, grammar = grammar, notes = notes,
        )
    }

    private fun readMeanings(r: JsonReader): List<ApiMeaningDto>? {
        if (r.peek() != JsonToken.BEGIN_ARRAY) {
            r.skipValue()
            return null
        }
        val result = ArrayList<ApiMeaningDto>()
        r.beginArray()
        while (r.hasNext()) {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                continue
            }
            var id = 0
            var pos: String? = null
            var definition: String? = null
            var examples: List<String> = emptyList()
            var synonyms: List<String> = emptyList()
            var antonyms: List<String> = emptyList()
            var translations: List<String> = emptyList()
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "id" -> id = r.int() ?: 0
                    "part_of_speech" -> pos = r.string()
                    "definition" -> definition = r.string()
                    "examples" -> examples = r.strings()
                    "synonyms" -> synonyms = r.strings()
                    "antonyms" -> antonyms = r.strings()
                    "translations" -> translations = r.strings()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (id > 0) result += ApiMeaningDto(id, pos, definition, examples, synonyms, antonyms, translations)
        }
        r.endArray()
        return result
    }

    /** A small object such as `pronunciation` as string values; `null` or a non-object gives an empty map. */
    private fun readObject(r: JsonReader): Map<String, String?> {
        if (r.peek() != JsonToken.BEGIN_OBJECT) {
            r.skipValue()
            return emptyMap()
        }
        val map = HashMap<String, String?>()
        r.beginObject()
        while (r.hasNext()) map[r.nextName()] = r.string()
        r.endObject()
        return map
    }

    // ---- lenient token readers: a field of the wrong type is skipped, it does not abort the whole file ----

    private fun JsonReader.string(): String? = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        JsonToken.NULL -> {
            nextNull()
            null
        }
        else -> {
            skipValue()
            null
        }
    }

    private fun JsonReader.int(): Int? = when (peek()) {
        JsonToken.NUMBER, JsonToken.STRING -> nextString().toDoubleOrNull()?.toInt()
        JsonToken.NULL -> {
            nextNull()
            null
        }
        else -> {
            skipValue()
            null
        }
    }

    private fun JsonReader.strings(): List<String> {
        if (peek() != JsonToken.BEGIN_ARRAY) {
            skipValue()
            return emptyList()
        }
        val items = ArrayList<String>()
        beginArray()
        while (hasNext()) string()?.let(items::add)
        endArray()
        return items
    }

    private const val BUFFER = 64 * 1024
}
