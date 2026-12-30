package org.marareih.haolei.data.remote

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** Where the install token comes from. A seam so tests can supply a fixed one. */
fun interface InstallIdSource {
    fun get(): String
}

/**
 * The random per-installation token the API asks for on the `/api/app/` endpoints (`X-Install-Id`): 22-64 characters of
 * `A-Z a-z 0-9 - _`. It is not an account and identifies nobody - it only lets the server rate-limit per install and lets
 * only the installation that submitted a suggestion read its status back.
 *
 * Made once, on first use, and kept in a file in the app's *no-backup* area: it is deliberately not part of Android's cloud
 * backup or a phone-to-phone transfer, so a restored copy of Haolei gets its own token and a token never leaves its
 * installation. It is sent to the `/api/app/` endpoints only, never to the endpoints that serve the dictionary.
 */
@Singleton
class InstallId @Inject constructor(
    @ApplicationContext private val context: Context,
) : InstallIdSource {
    private var cached: String? = null

    @Synchronized
    override fun get(): String {
        cached?.let { return it }
        val file = File(context.noBackupFilesDir, FILE_NAME)
        val stored = runCatching { file.takeIf { it.isFile }?.readText()?.trim() }.getOrNull()
        val id = stored?.takeIf(::isValid) ?: generate().also { fresh ->
            // If it cannot be saved the token still works for this run; the next run simply makes a new one.
            runCatching { file.writeText(fresh) }
        }
        cached = id
        return id
    }

    companion object {
        private const val FILE_NAME = "install_id"
        private val FORMAT = Regex("^[A-Za-z0-9_-]{22,64}$")

        fun isValid(id: String): Boolean = FORMAT.matches(id)

        /** 24 random bytes as unpadded base64url: 32 characters, 192 bits. */
        fun generate(random: SecureRandom = SecureRandom()): String {
            val bytes = ByteArray(24).also(random::nextBytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
