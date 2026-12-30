package org.marareih.haolei.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Pictures of the About screen: only what looks like a small picture from the server is kept. */
class CreditImageSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: OkHttpCreditImageSource

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        source = OkHttpCreditImageSource(OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build())
    }

    @After fun tearDown() { runCatching { server.shutdown() } }

    private fun get(path: String = "/api/credits/images/1?v=1") = runBlocking { source.download(server.url(path).toString()) }
    private fun image(type: String, bytes: ByteArray, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", type).setBody(Buffer().write(bytes))

    @Test fun `a PNG, a JPEG and a WebP picture are returned as they are`() {
        for (type in listOf("image/png", "image/jpeg", "image/webp", "image/PNG; charset=binary")) {
            val bytes = byteArrayOf(1, 2, 3, 4, 5)
            server.enqueue(image(type, bytes))
            assertArrayEquals(type, bytes, get())
        }
    }

    @Test fun `it is one plain GET asking for pictures, with no install code, cookie or login`() {
        server.enqueue(image("image/png", byteArrayOf(1)))
        get()
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/credits/images/1?v=1", request.path)
        assertEquals("image/png,image/jpeg,image/webp", request.getHeader("Accept"))
        assertNull(request.getHeader("X-Install-Id")); assertNull(request.getHeader("Cookie")); assertNull(request.getHeader("Authorization"))
    }

    @Test fun `anything that is not one of the three picture types is refused, whatever the bytes`() {
        for (type in listOf("text/html", "image/svg+xml", "image/gif", "application/octet-stream", "application/json")) {
            server.enqueue(image(type, byteArrayOf(1, 2, 3)))
            assertNull(type, get())
        }
        server.enqueue(MockResponse().setBody("no content type at all"))
        assertNull(get())
    }

    @Test fun `a missing picture, a server error and an empty body give nothing`() {
        server.enqueue(image("image/png", byteArrayOf(1), 404)); assertNull(get())
        server.enqueue(image("image/png", byteArrayOf(1), 503)); assertNull(get())
        server.enqueue(image("image/png", ByteArray(0))); assertNull(get())
    }

    @Test fun `a file bigger than the limit is refused without being read to the end`() {
        server.enqueue(image("image/png", ByteArray((OkHttpCreditImageSource.MAX_BYTES + 1).toInt())))
        assertNull(get())
        server.enqueue(image("image/png", ByteArray(OkHttpCreditImageSource.MAX_BYTES.toInt())))
        assertEquals(OkHttpCreditImageSource.MAX_BYTES.toInt(), get()!!.size)
    }

    @Test fun `no connection and a bad address give nothing instead of throwing`() {
        val url = server.url("/x").toString()
        server.shutdown()
        assertNull(runBlocking { source.download(url) })
        assertNull(runBlocking { source.download("not a url") })
        assertNull(runBlocking { source.download("") })
    }
}
