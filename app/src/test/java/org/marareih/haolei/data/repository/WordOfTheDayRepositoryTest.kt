package org.marareih.haolei.data.repository

import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.data.remote.WordOfTheDayFetch
import org.marareih.haolei.sync.FakeGate
import org.marareih.haolei.sync.FakeRemote
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.FakeNetwork
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate

/**
 * The Word of the Day is whatever the server returned for today's UTC date - kept per date with its ETag, shown offline only for that
 * same date, revalidated, and absent (never replaced by a local pick) whenever the server cannot vouch for it.
 */
class WordOfTheDayRepositoryTest {
    private lateinit var dir: File
    private lateinit var remote: FakeRemote
    private lateinit var clock: FakeClock
    private lateinit var network: FakeNetwork
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    private val minute = 60_000L
    private val hour = 60 * minute
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    @Before fun setUp() {
        dir = Files.createTempDirectory("wotd-test").toFile()
        remote = FakeRemote(); network = FakeNetwork()
        clock = FakeClock(at("2026-11-23T01:00:00Z"))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun storage() = FileWordOfTheDayStorage(File(dir, "wotd.json"), json)
    private fun repository() = WordOfTheDayRepository(remote, storage(), mockk<UserDataDao>(relaxed = true), FakeGate(), network, clock)

    private fun word(id: Int, english: String = "word$id", date: String = "2026-11-23") =
        WordOfTheDay(date = date, id = id, englishWord = english, maraWord = "mara$id", partOfSpeech = "noun", definition = "Definition $id.", example = "Example $id.")

    private fun serve(word: WordOfTheDay, etag: String? = "\"e${word.id}\"") {
        remote.wordOfTheDay = { _, _ -> RemoteResult.Success(WordOfTheDayFetch.Fresh(word, etag)) }
    }
    private fun serveNotModified() { remote.wordOfTheDay = { _, _ -> RemoteResult.Success(WordOfTheDayFetch.NotModified) } }
    private fun fail(error: RemoteError) { remote.wordOfTheDay = { _, _ -> RemoteResult.Failure(error) } }
    private fun refresh(r: WordOfTheDayRepository, force: Boolean = false) = runBlocking { r.refresh(force) }
    private fun shown(r: WordOfTheDayRepository) = runBlocking { r.observeToday().first() }
    private fun current(r: WordOfTheDayRepository) = runBlocking { r.current() }

    // ---- the card shows the server's word ----

    @Test fun `the card shows the word the server returned for todays UTC date`() {
        serve(word(7, "tomorrow"))
        val r = repository()
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertEquals(word(7, "tomorrow"), shown(r))
        assertEquals(LocalDate.of(2026, 11, 23), remote.wordOfTheDayCalls.single().first)
        assertNull(remote.wordOfTheDayCalls.single().second) // nothing cached yet, so no If-None-Match
    }

    @Test fun `the date asked for is the UTC date, not the phone's local one`() {
        clock.now = at("2026-11-23T23:30:00Z") // 07:30 on the 24th in UTC+8
        serve(word(7)); refresh(repository())
        assertEquals(LocalDate.of(2026, 11, 23), remote.wordOfTheDayCalls.single().first)
        clock.now = at("2026-11-24T00:00:00Z")
        refresh(repository(), force = true)
        assertEquals(LocalDate.of(2026, 11, 24), remote.wordOfTheDayCalls.last().first)
    }

    // ---- no card, no crash, no error ----

    @Test fun `404 (nothing suitable) gives no card`() {
        fail(RemoteError.Rejected(404, "no_entries"))
        val r = repository()
        assertEquals(WordOfTheDayRefresh.Unchanged, refresh(r))
        assertNull(shown(r))
    }

    @Test fun `503 gives no card`() {
        fail(RemoteError.Server(503))
        val r = repository()
        refresh(r)
        assertNull(shown(r))
    }

    @Test fun `400 (the phone's clock is far off) gives no card, and drops the saved word`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 2 * minute
        fail(RemoteError.Rejected(400, "date_out_of_range"))
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertNull(shown(r))
    }

    @Test fun `another 4xx or a 500 says nothing about the word, so the saved word stays (while it is trusted)`() {
        serve(word(7)); val r = repository(); refresh(r)
        for (error in listOf(RemoteError.Rejected(403, "waf"), RemoteError.Rejected(401, null), RemoteError.Server(500), RemoteError.RateLimited(30))) {
            clock.now += 2 * minute
            fail(error)
            assertEquals(WordOfTheDayRefresh.Failed(error), refresh(r))
            assertEquals("$error", 7, shown(r)!!.id)
        }
    }

    @Test fun `a timeout gives no card, and says so as a failed attempt`() {
        fail(RemoteError.Timeout)
        val r = repository()
        assertEquals(WordOfTheDayRefresh.Failed(RemoteError.Timeout), refresh(r))
        assertNull(shown(r))
    }

    @Test fun `a malformed answer gives no card`() {
        fail(RemoteError.InvalidResponse("malformed JSON"))
        val r = repository()
        assertTrue(refresh(r) is WordOfTheDayRefresh.Failed)
        assertNull(shown(r))
    }

    @Test fun `a remote that throws is contained`() {
        remote.wordOfTheDay = { _, _ -> throw IllegalStateException("boom") }
        val r = repository()
        assertTrue(refresh(r) is WordOfTheDayRefresh.Failed)
        assertNull(shown(r))
    }

    @Test fun `404 after a word was shown takes it away (the server now has none)`() {
        serve(word(7)); val r = repository(); refresh(r)
        assertNotNull(shown(r))
        clock.now += 2 * minute
        fail(RemoteError.Rejected(404, "no_entries"))
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertNull(shown(r))
        assertNull(shown(repository())) // and it is gone from the saved copy too
    }

    // ---- revalidation ----

    @Test fun `a changed id on revalidation replaces the cached word`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 2 * minute
        serve(word(8, "replacement"))
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertEquals(8, shown(r)!!.id)
        assertEquals("replacement", shown(repository())!!.englishWord) // the saved copy was replaced as well
    }

    @Test fun `revalidation sends the ETag of the cached word for that date`() {
        serve(word(7), etag = "\"v1\""); val r = repository(); refresh(r)
        clock.now += 2 * minute
        serveNotModified(); refresh(r)
        assertEquals("\"v1\"", remote.wordOfTheDayCalls.last().second)
    }

    @Test fun `a 304 keeps the word, and counts as a new confirmation`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 50 * minute
        serveNotModified()
        assertEquals(WordOfTheDayRefresh.Unchanged, refresh(r))
        assertEquals(7, shown(r)!!.id)
        clock.now += 50 * minute // 100 minutes after the first answer, 50 after the 304: still trusted
        assertEquals(7, shown(r)!!.id)
    }

    @Test fun `the same word again is no change, so the widget is not repainted for nothing`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 2 * minute
        serve(word(7), etag = "\"new-tag\"")
        assertEquals(WordOfTheDayRefresh.Unchanged, refresh(r))
    }

    @Test fun `a burst of foreground events sends one request, and force does not wait`() {
        serve(word(7)); val r = repository()
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertEquals(WordOfTheDayRefresh.Skipped, refresh(r))
        assertEquals(1, remote.wordOfTheDayCalls.size)
        clock.now += 61_000
        serveNotModified()
        assertEquals(WordOfTheDayRefresh.Unchanged, refresh(r))
        assertEquals(WordOfTheDayRefresh.Unchanged, refresh(r, force = true))
        assertEquals(3, remote.wordOfTheDayCalls.size)
    }

    // ---- offline ----

    @Test fun `offline, the word the server returned for the same date is shown, however old`() {
        serve(word(7)); val r = repository(); refresh(r)
        network.online = false
        fail(RemoteError.Offline)
        clock.now += 10 * hour // 11:00 UTC: still the 23rd
        assertEquals(7, shown(r)!!.id)
        assertEquals(7, current(r)!!.id)
    }

    @Test fun `offline, and it survives a restart of the app`() {
        serve(word(7)); refresh(repository())
        network.online = false; fail(RemoteError.Offline)
        assertEquals(7, shown(repository())!!.id) // a new repository: nothing in memory, only the saved file
    }

    @Test fun `offline with a word saved for another date shows nothing`() {
        serve(word(7)); val r = repository(); refresh(r)
        network.online = false; fail(RemoteError.Offline)
        clock.now = at("2026-11-24T00:00:01Z") // the next UTC day
        assertNull(shown(r))
        assertNull(current(r))
        assertNull(shown(repository()))
    }

    @Test fun `nothing ever comes from anywhere but the server - a phone with no saved word and no connection shows nothing`() {
        network.online = false; fail(RemoteError.Offline)
        val r = repository()
        refresh(r)
        assertNull(shown(r)); assertNull(current(r))
    }

    // ---- trust window while online ----

    @Test fun `online, a word is trusted for an hour after the server last confirmed it, and not longer`() {
        serve(word(7)); val r = repository(); refresh(r)
        fail(RemoteError.Timeout) // the server cannot be reached to confirm it again
        clock.now += 59 * minute
        assertEquals(7, shown(r)!!.id)
        clock.now += 2 * minute // 61 minutes
        assertNull(shown(r))
        assertNull(current(r))
    }

    @Test fun `the same stale word is shown again as soon as the phone is offline (the rule is for online use)`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 2 * hour
        assertNull(shown(r))
        network.online = false
        assertEquals(7, shown(r)!!.id)
    }

    @Test fun `a stale word is confirmed or replaced by the next revalidation`() {
        serve(word(7)); val r = repository(); refresh(r)
        clock.now += 2 * hour
        assertNull(shown(r))
        serveNotModified(); refresh(r)
        assertEquals(7, shown(r)!!.id)
    }

    @Test fun `a clock set back is not trusted online`() {
        serve(word(7)); val r = repository(); refresh(r)
        fail(RemoteError.Timeout)
        clock.now -= 10 * minute // before the confirmation: its age would be negative
        assertNull(shown(r))
    }

    // ---- the saved file ----

    @Test fun `a damaged saved file is ignored, not a crash`() {
        File(dir, "wotd.json").writeText("{ this is not json")
        fail(RemoteError.Offline)
        val r = repository()
        assertNull(shown(r))
        serve(word(7)); refresh(r, force = true)
        assertEquals(7, shown(r)!!.id) // and the next answer replaces the damaged file
        assertEquals(7, shown(repository())!!.id)
    }

    @Test fun `a saved word whose date is not a date is ignored`() {
        File(dir, "wotd.json").writeText("""[{"word":{"date":"tomorrow-ish","id":9,"englishWord":"x","maraWord":"y"},"confirmedAt":1}]""")
        val r = repository()
        runBlocking { r.load() }
        assertTrue(runBlocking { r.observeHistory().first() }.isEmpty())
    }

    @Test fun `a file that cannot be written does not crash the refresh`() {
        val blocked = File(dir, "blocked").also { it.writeText("a file where the folder should be") }
        val r = WordOfTheDayRepository(remote, FileWordOfTheDayStorage(File(blocked, "wotd.json"), json), mockk<UserDataDao>(relaxed = true), FakeGate(), network, clock)
        serve(word(7))
        assertEquals(WordOfTheDayRefresh.Changed, refresh(r))
        assertEquals(7, shown(r)!!.id) // held in memory for now
    }

    // ---- previous words ----

    @Test fun `previous words are the words the server returned on earlier dates, newest first, and only about two weeks of them`() {
        val r = repository()
        for (day in 0..20) { // the 3rd to the 23rd of November, one word each
            clock.now = at("2026-11-03T12:00:00Z") + day * 24 * hour
            val date = LocalDate.of(2026, 11, 3).plusDays(day.toLong()).toString()
            serve(word(100 + day, date = date)); refresh(r, force = true)
        }
        val history = runBlocking { r.observeHistory().first() }
        assertEquals((10..23).map { "2026-11-%02d".format(it) }.reversed(), history.map { it.date }) // 14 days, today first
        assertEquals(120, history.first().id)
    }

    @Test fun `todays word leaves Previous words when the server has none for today`() {
        serve(word(7)); val r = repository(); refresh(r)
        assertEquals(1, runBlocking { r.observeHistory().first() }.size)
        clock.now += 2 * minute
        fail(RemoteError.Rejected(404, "no_entries")); refresh(r)
        assertTrue(runBlocking { r.observeHistory().first() }.isEmpty())
    }
}
