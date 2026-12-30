package org.marareih.haolei.data.repository

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.marareih.haolei.data.model.CreditLink
import org.marareih.haolei.data.model.CreditPerson
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.remote.CreditImageSource
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.sync.FakeRemote
import org.marareih.haolei.testing.FakeClock
import java.io.File
import java.nio.file.Files

/** A picture source that serves what the test says, and remembers what was asked. */
private class FakeImages(var bytes: (String) -> ByteArray? = { "PNG:$it".toByteArray() }) : CreditImageSource {
    val asked = mutableListOf<String>()
    override suspend fun download(imageUrl: String): ByteArray? { asked += imageUrl; return bytes(imageUrl) }
}

/**
 * The About screen's credits: kept on the device so the screen works offline, refreshed in the background, and replaced only
 * when the server's list is a different one.
 */
class CreditsRepositoryTest {
    private lateinit var dir: File
    private lateinit var remote: FakeRemote
    private lateinit var images: FakeImages
    private lateinit var clock: FakeClock
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Before fun setUp() {
        dir = Files.createTempDirectory("credits-test").toFile()
        remote = FakeRemote(); images = FakeImages(); clock = FakeClock()
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun storage() = FileCreditsStorage(dir, json)
    private fun repository(storage: CreditsStorage = storage()) = CreditsRepository(remote, storage, images, clock)
    private fun person(name: String, image: String? = null, role: String? = null, links: List<CreditLink> = emptyList()) = CreditPerson(name, role, links, image)
    private fun list(updatedAt: String, vararg credits: CreditPerson, contributors: List<CreditPerson> = emptyList(), partners: List<CreditPerson> = emptyList()) =
        CreditsList(updatedAt, credits.toList(), contributors, partners)
    private fun serve(list: CreditsList) { remote.credits = { RemoteResult.Success(list) } }
    private fun refresh(r: CreditsRepository) = runBlocking { r.refresh() }
    private fun current(r: CreditsRepository) = r.state.value
    private val pic1 = "https://api.marareih.org/api/credits/images/1?v=1"
    private val pic2 = "https://api.marareih.org/api/credits/images/2?v=1"

    @Test fun `before anything is known there is no list, and a phone that never reached the server shows nothing`() {
        val r = repository()
        runBlocking { r.load() }
        assertNull(current(r))
        assertTrue(refresh(r) is CreditsRefresh.Failed)
        assertNull(current(r))
    }

    @Test fun `the first answer is shown, kept on the device and survives a restart`() {
        serve(list("t1", person("Laitei", role = "Developer")))
        val r = repository()
        assertEquals(CreditsRefresh.Updated, refresh(r))
        assertEquals("Laitei", current(r)!!.list.credits.single().name)

        val afterRestart = repository()
        runBlocking { afterRestart.load() }
        assertEquals(current(r)!!.list, current(afterRestart)!!.list)
        remote.credits = { RemoteResult.Failure(RemoteError.Offline) }   // and it is shown with no connection at all
        assertEquals("Laitei", current(afterRestart)!!.list.credits.single().name)
    }

    @Test fun `a different list from the server replaces the saved one`() {
        val r = repository()
        serve(list("t1", person("Old"))); refresh(r)
        clock.now += 20 * 60_000
        serve(list("t2", person("New"))); assertEquals(CreditsRefresh.Updated, refresh(r))
        assertEquals("New", current(r)!!.list.credits.single().name)
        val restarted = repository(); runBlocking { restarted.load() }
        assertEquals("New", current(restarted)!!.list.credits.single().name)
    }

    @Test fun `the same list (same updated_at) changes nothing`() {
        val r = repository()
        serve(list("t1", person("A"))); refresh(r)
        val revision = current(r)!!.revision
        clock.now += 20 * 60_000
        assertEquals(CreditsRefresh.Unchanged, refresh(r))
        assertEquals(revision, current(r)!!.revision)
    }

    @Test fun `the server is asked at most once in 15 minutes, however often the screen or the job asks`() {
        val r = repository()
        serve(list("t1", person("A")))
        refresh(r)
        assertEquals(CreditsRefresh.TooSoon, refresh(r))
        clock.now += 14 * 60_000
        assertEquals(CreditsRefresh.TooSoon, refresh(r))
        assertEquals(1, remote.creditCalls)
        clock.now += 2 * 60_000
        refresh(r)
        assertEquals(2, remote.creditCalls)
    }

    @Test fun `a failed attempt does not start the 15 minutes, and keeps what the phone has`() {
        val r = repository()
        serve(list("t1", person("A"))); refresh(r)
        clock.now += 20 * 60_000
        remote.credits = { RemoteResult.Failure(RemoteError.Server(503)) }
        assertEquals(CreditsRefresh.Failed(RemoteError.Server(503)), refresh(r))
        assertEquals("A", current(r)!!.list.credits.single().name)
        serve(list("t2", person("B")))
        assertEquals(CreditsRefresh.Updated, refresh(r))     // retried at once: the failure did not count as a check
    }

    @Test fun `when every entry was removed on the server the old names go, and so do their pictures`() {
        val r = repository()
        serve(list("t1", person("A", image = pic1))); refresh(r)
        assertNotNull(storage().imageFile(pic1))
        clock.now += 20 * 60_000
        serve(CreditsList("t2")); assertEquals(CreditsRefresh.Updated, refresh(r))
        assertTrue(current(r)!!.list.isEmpty)
        assertNull(storage().imageFile(pic1))
    }

    @Test fun `pictures are downloaded after the list is shown, once, and each arrival is announced`() {
        serve(list("t1", person("A", image = pic1), person("B", image = pic2), person("C")))
        val r = repository()
        val revisions = mutableListOf<Int>()
        // the list is published first; the pictures follow (the revision grows with each one so the screen redraws)
        images.bytes = { url -> revisions += current(r)!!.revision; "PNG:$url".toByteArray() }
        refresh(r)
        assertEquals(listOf(pic1, pic2), images.asked)
        assertEquals(1, revisions.first()); assertTrue("the list was visible before its first picture arrived", revisions.isNotEmpty())
        assertEquals(3, current(r)!!.revision)
        assertEquals("PNG:$pic1", String(storage().imageFile(pic1)!!.readBytes()))
        assertNull(storage().imageFile("https://api.marareih.org/api/credits/images/9?v=1"))
    }

    @Test fun `a picture that cannot be downloaded does not cost the list, and is tried again next time`() {
        serve(list("t1", person("A", image = pic1)))
        images.bytes = { null }
        val r = repository()
        assertEquals(CreditsRefresh.Updated, refresh(r))
        assertEquals("A", current(r)!!.list.credits.single().name)
        assertNull(storage().imageFile(pic1))
        images.bytes = { "PNG".toByteArray() }; clock.now += 20 * 60_000
        assertEquals(CreditsRefresh.Unchanged, refresh(r))         // same list, but the missing picture is fetched now
        assertNotNull(storage().imageFile(pic1))
    }

    @Test fun `a picture already on the device is not downloaded again`() {
        serve(list("t1", person("A", image = pic1)))
        val r = repository()
        refresh(r)
        clock.now += 20 * 60_000
        serve(list("t2", person("A", image = pic1), person("B")))
        refresh(r)
        assertEquals(listOf(pic1), images.asked)
    }

    @Test fun `a changed picture (new version in its address) is fetched and the old file is removed`() {
        val r = repository()
        serve(list("t1", person("A", image = pic1))); refresh(r)
        clock.now += 20 * 60_000
        val v2 = "https://api.marareih.org/api/credits/images/1?v=2"
        serve(list("t2", person("A", image = v2))); refresh(r)
        assertNull(storage().imageFile(pic1))
        assertNotNull(storage().imageFile(v2))
    }

    @Test fun `a damaged saved file is ignored rather than crashing the About screen`() {
        File(dir, "credits.json").apply { parentFile!!.mkdirs(); writeText("{ this is not json") }
        val r = repository()
        runBlocking { r.load() }
        assertNull(current(r))
        serve(list("t1", person("A")))
        assertEquals(CreditsRefresh.Updated, refresh(r))
    }

    @Test fun `a disk that cannot be written to is a failed refresh, not a crash, and the screen keeps what it had`() {
        val good = storage()
        val r = repository(good)
        serve(list("t1", person("A"))); refresh(r)
        clock.now += 20 * 60_000
        val full = object : CreditsStorage by good {
            override suspend fun write(list: CreditsList) { throw java.io.IOException("No space left on device") }
        }
        val failing = CreditsRepository(remote, full, images, clock)
        runBlocking { failing.load() }
        serve(list("t2", person("B")))
        val result = refresh(failing)
        assertTrue(result is CreditsRefresh.Failed)
        assertEquals("A", current(failing)!!.list.credits.single().name)
    }

    @Test fun `saving is atomic enough that no half-written file is left behind`() {
        val r = repository()
        serve(list("t1", person("A", image = pic1))); refresh(r)
        val leftovers = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") }.toList()
        assertTrue("leftover temp files: $leftovers", leftovers.isEmpty())
    }

    @Test fun `picture files are named from a hash of the address, never from the address itself`() {
        val s = storage()
        runBlocking { s.saveImage("https://api.marareih.org/api/credits/images/../../etc/passwd?v=1", "x".toByteArray()) }
        val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path.replace('\\', '/') }.toList()
        assertTrue(files.toString(), files.all { it.matches(Regex("images/[0-9a-f]{64}")) })
        assertFalse(files.any { it.contains("passwd") })
    }
}
