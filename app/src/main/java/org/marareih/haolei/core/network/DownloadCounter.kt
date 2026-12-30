package org.marareih.haolei.core.network

import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

/**
 * Counts the bytes of dictionary data received, so Settings can tell the user what updates cost them in mobile data.
 * Only the dictionary downloads are counted - the snapshot file and the updates pages (see [DownloadCountingInterceptor]); the count is process-wide
 * and monotonic, and `SyncEngine` records the difference across each sync attempt.
 */
@Singleton
class DownloadCounter @Inject constructor() {
    private val bytes = AtomicLong()

    fun add(count: Long) {
        if (count > 0) bytes.addAndGet(count)
    }

    fun total(): Long = bytes.get()
}

/**
 * Installed as an OkHttp *network* interceptor, so it sees the body as it came over the wire (still compressed) and
 * the figure matches what the data plan is charged for, not the larger decompressed size. Bytes are counted as they
 * are actually read, so an interrupted download counts what was received and no more.
 */
class DownloadCountingInterceptor(
    private val counter: DownloadCounter,
    private val counts: (lastPathSegment: String) -> Boolean = ::isDictionaryDownload,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" || !counts(request.url.pathSegments.lastOrNull().orEmpty())) return response
        val body = response.body ?: return response

        val counting = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0) counter.add(read)
                return read
            }
        }.buffer()

        val wrapped = object : ResponseBody() {
            override fun contentType(): MediaType? = body.contentType()
            override fun contentLength(): Long = body.contentLength()
            override fun source(): BufferedSource = counting
        }
        return response.newBuilder().body(wrapped).build()
    }
}

/**
 * The two kinds of request that carry the dictionary: `/api/updates` pages and the snapshot file (`snapshot-vN.json.gz`).
 * The small status calls (`/api/version`, `/api/snapshot`, `/api/health`) and every upload are not "dictionary data".
 */
fun isDictionaryDownload(lastPathSegment: String): Boolean =
    lastPathSegment == "updates" || (lastPathSegment.startsWith("snapshot-v") && lastPathSegment.endsWith(".json.gz"))
