package org.marareih.haolei.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.remote.CreditImageSource
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.sync.Clock
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * What the About screen shows: the list, and a counter that grows every time something about it changes (the list itself, or a
 * picture that has just arrived), so the screen knows to look at the picture files again.
 */
data class CreditsState(val list: CreditsList, val revision: Int)

/** What one [CreditsRepository.refresh] did. */
sealed interface CreditsRefresh {
    /** The server's list was different (or the first one) and now replaces the saved one. */
    data object Updated : CreditsRefresh

    /** The server's list is the one the phone already has. */
    data object Unchanged : CreditsRefresh

    /** Asked less than 15 minutes ago: nothing was sent. */
    data object TooSoon : CreditsRefresh

    data class Failed(val error: RemoteError) : CreditsRefresh
}

/** Where the last list and its pictures are kept on the device. */
interface CreditsStorage {
    /** The saved list, or null when there is none or the file is damaged. */
    suspend fun read(): CreditsList?
    suspend fun write(list: CreditsList)

    /** The saved picture for this address, or null. */
    fun imageFile(imageUrl: String): File?
    suspend fun saveImage(imageUrl: String, bytes: ByteArray)

    /** Deletes every saved picture except those for [imageUrls]. */
    suspend fun keepImages(imageUrls: Set<String>)
}

/**
 * The list in `credits/credits.json` and the pictures in `credits/images/<sha-256 of the address>` under the app's private files.
 * Private files are not in the cloud backup (it is an allow-list of the settings file only), and everything here can be fetched
 * again from the server. A picture's address carries its version, so a new picture is a new file and the old one is deleted.
 */
@Singleton
class FileCreditsStorage internal constructor(private val root: File, private val json: Json) : CreditsStorage {
    @Inject constructor(@ApplicationContext context: Context, json: Json) : this(File(context.filesDir, "credits"), json)

    private val listFile get() = File(root, "credits.json")
    private val imageDir get() = File(root, "images")

    private fun nameOf(imageUrl: String): String =
        MessageDigest.getInstance("SHA-256").digest(imageUrl.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Written beside the target and renamed over it, so a crash in the middle never leaves a half file. */
    private fun replace(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            target.delete()
            check(temp.renameTo(target)) { "could not save ${target.name}" }
        }
    }

    override suspend fun read(): CreditsList? = withContext(Dispatchers.IO) {
        try {
            listFile.takeIf { it.isFile }?.readText()?.let { json.decodeFromString(CreditsList.serializer(), it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null // damaged: the next refresh replaces it
        }
    }

    override suspend fun write(list: CreditsList) = withContext(Dispatchers.IO) {
        replace(listFile, json.encodeToString(CreditsList.serializer(), list).toByteArray())
    }

    override fun imageFile(imageUrl: String): File? = File(imageDir, nameOf(imageUrl)).takeIf { it.isFile && it.length() > 0 }

    override suspend fun saveImage(imageUrl: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        replace(File(imageDir, nameOf(imageUrl)), bytes)
    }

    override suspend fun keepImages(imageUrls: Set<String>) = withContext(Dispatchers.IO) {
        val keep = imageUrls.map(::nameOf).toSet()
        imageDir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        Unit
    }
}

/**
 * The Credits, Contributors and Partners of the About screen.
 *
 *  * [state] is what to show: the saved list, as soon as [load] has read it, so the screen works with no connection;
 *  * [refresh] asks the server (one small request, at most once in 15 minutes) and replaces the saved list only when the server's
 *    list is a different one (its `updated_at` differs). A failure, or an answer that is not the list, changes nothing;
 *  * pictures are downloaded after the list is shown, once each, and a failed picture is simply tried again next time.
 *
 * It is called when the app starts, by the background sync job, and when the About screen opens; the developer dashboard's changes
 * therefore reach the phone without an app update.
 */
@Singleton
class CreditsRepository @Inject constructor(
    private val remote: DictionaryRemote,
    private val storage: CreditsStorage,
    private val images: CreditImageSource,
    private val clock: Clock,
) {
    private val gate = Mutex()
    private val _state = MutableStateFlow<CreditsState?>(null)
    val state: StateFlow<CreditsState?> = _state.asStateFlow()
    private var loaded = false
    private var checkedAt: Long? = null

    /** The saved picture for [imageUrl], or null (not downloaded yet, or this person has none). */
    fun imageFile(imageUrl: String): File? = storage.imageFile(imageUrl)

    /** Reads the saved list (once). Cheap to call again. */
    suspend fun load() = gate.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        storage.read()?.let { _state.value = CreditsState(it, 1) }
    }

    suspend fun refresh(): CreditsRefresh = gate.withLock {
        loadLocked()
        val now = clock.nowMillis()
        val last = checkedAt
        if (last != null && now - last in 0 until MIN_INTERVAL_MILLIS) return@withLock CreditsRefresh.TooSoon
        when (val result = remote.fetchCredits()) {
            is RemoteResult.Failure -> CreditsRefresh.Failed(result.error) // not a check: the next call may try again at once
            is RemoteResult.Success -> {
                checkedAt = now
                try {
                    accept(result.value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A full disk or a file that cannot be written must not crash the app or fail the background job.
                    CreditsRefresh.Failed(RemoteError.Unknown(e.javaClass.simpleName))
                }
            }
        }
    }

    /** Makes the server's list the saved and shown one (when it is a different one) and brings in its pictures. */
    private suspend fun accept(fresh: CreditsList): CreditsRefresh {
        val current = _state.value?.list
        val same = current != null && fresh.updatedAt.isNotEmpty() && current.updatedAt == fresh.updatedAt
        if (!same) {
            storage.write(fresh)
            _state.value = CreditsState(fresh, (_state.value?.revision ?: 0) + 1)
        }
        fetchPictures(fresh)
        return if (same) CreditsRefresh.Unchanged else CreditsRefresh.Updated
    }

    /** One picture at a time; each arrival bumps the revision so the screen draws it. */
    private suspend fun fetchPictures(list: CreditsList) {
        for (url in list.imageUrls) {
            if (storage.imageFile(url) != null) continue
            val bytes = images.download(url) ?: continue
            storage.saveImage(url, bytes)
            _state.value?.let { _state.value = it.copy(revision = it.revision + 1) }
        }
        storage.keepImages(list.imageUrls)
    }

    private companion object {
        const val MIN_INTERVAL_MILLIS = 15 * 60 * 1000L
    }
}
