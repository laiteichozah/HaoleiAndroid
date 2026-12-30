package org.marareih.haolei.testing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.marareih.haolei.core.network.NetworkMonitor
import org.marareih.haolei.core.network.NetworkStatus
import org.marareih.haolei.sync.Clock

/** Shared fixtures for the Robolectric (real Room) tests. */
object TestData {
    fun context(): Context = ApplicationProvider.getApplicationContext()

    /** A fresh empty v10 database in memory, exactly as Room would create it - without the bundled asset. */
    fun newDb(): DictionaryDatabase =
        Room.inMemoryDatabaseBuilder(context(), DictionaryDatabase::class.java).allowMainThreadQueries().build()

    fun entry(
        id: Int,
        english: String,
        mara: String,
        pos: String? = "noun",
        updated: String = "2026-01-01T00:00:00.000Z",
    ) = DictionaryEntry(id = id, englishWord = english, maraWord = mara, partOfSpeech = pos, updatedAt = updated)

    fun meaning(id: Int, entryId: Int, definition: String, example: String? = null, synonyms: String? = null, maraWords: String? = null) =
        MeaningEntity(id = id, entryId = entryId, definition = definition, exampleSentence = example, synonyms = synonyms, maraWords = maraWords)

    fun payload(entry: DictionaryEntry, vararg meanings: MeaningEntity) = EntryPayload(entry, meanings.toList())

    /** Entry whose definitions the source did not state (a headword-only delta). */
    fun payloadWithoutMeanings(entry: DictionaryEntry) = EntryPayload(entry, null)
}

class FakeClock(var now: Long = 1_700_000_000_000L) : Clock {
    override fun nowMillis(): Long = now
    fun advanceDays(days: Long) {
        now += days * 24 * 60 * 60 * 1000
    }
}

/** A connection the test can switch on and off. */
class FakeNetwork(online: Boolean = true) : NetworkMonitor {
    private val flow = MutableStateFlow(NetworkStatus(isOnline = online, isMetered = false))
    override val status: StateFlow<NetworkStatus> = flow
    var online: Boolean
        get() = flow.value.isOnline
        set(value) { flow.value = NetworkStatus(isOnline = value, isMetered = false) }
}
