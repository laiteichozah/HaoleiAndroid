package org.marareih.haolei.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** Fetches a picture of the About screen. Returns null for anything that is not a usable picture; never throws. */
interface CreditImageSource {
    suspend fun download(imageUrl: String): ByteArray?
}

/**
 * Downloads a picture from the dictionary API: a plain GET (no install code, no cookies), only PNG, JPEG or WebP, and never more
 * than [MAX_BYTES] (the server itself stores at most 1 MB, so anything bigger is not from it). The address was already checked
 * to be on the API's own host when the list was read.
 */
@Singleton
class OkHttpCreditImageSource @Inject constructor(private val client: OkHttpClient) : CreditImageSource {

    override suspend fun download(imageUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(imageUrl).header("Accept", "image/png,image/jpeg,image/webp").build()
            client.newCall(request).execute().use { response ->
                val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                if (!response.isSuccessful || type !in ALLOWED_TYPES) return@use null
                val source = response.body?.source() ?: return@use null
                // Ask for one byte more than allowed: if they are there, the file is too big and nothing is kept.
                if (source.request(MAX_BYTES + 1)) null else source.readByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    companion object {
        const val MAX_BYTES = 1_500_000L
        private val ALLOWED_TYPES = setOf("image/png", "image/jpeg", "image/webp")
    }
}
