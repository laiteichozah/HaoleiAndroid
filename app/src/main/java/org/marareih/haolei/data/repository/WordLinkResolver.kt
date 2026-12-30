package org.marareih.haolei.data.repository

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.domain.link.WordLink
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** Where a link from the dictionary website leads inside the app. */
sealed interface LinkTarget {
    /** The word is in the local dictionary: show its page, in the link's direction. */
    data class Entry(val id: Int, val lang: DictLang) : LinkTarget

    /** Nothing in the local dictionary has this headword: show the normal search with [term] in it (its "no results" page and suggestions). */
    data class NotFound(val term: String, val lang: DictLang) : LinkTarget

    /** Not a link to a word at all (or the dictionary could not be read): just open the home screen. */
    data object Home : LinkTarget
}

/**
 * Turns a link into [LinkTarget]. Everything stays on the phone: the word is looked up in the local dictionary only, exactly as the
 * search screen's exact lookup does it (the indexed `search_terms` equality on the folded text, a bound parameter, so case and accents
 * do not matter and nothing from the link is ever part of the SQL). Nothing is sent to the network, nothing is logged, and a link
 * never makes the app open the website - the website's own link would open the app again, in a loop.
 */
@Singleton
class WordLinkResolver @Inject constructor(
    private val dictionary: DictionaryDao,
    private val gate: DictionaryGate,
    private val preferences: UserPreferencesRepository,
) {
    /**
     * [url] is the address the link carried. For a link to a word this also sets the search direction to the link's language (a link
     * to a Mara word is a Mara -> English lookup), so Home, Back from the word and the next search all agree with it. Never throws.
     */
    suspend fun resolve(url: String?): LinkTarget {
        val link = WordLink.parse(url) ?: return LinkTarget.Home
        return try {
            preferences.updateSearchDirection(if (link.lang == DictLang.EN) SearchDirection.EN_MRH else SearchDirection.MRH_EN)
            // A link can be the very first thing a new install does: wait (a little) for the bundled dictionary to be usable.
            try {
                withTimeout(READY_TIMEOUT_MILLIS) { gate.awaitReady() }
            } catch (_: TimeoutCancellationException) {
                // Look anyway; a dictionary that is not ready simply has nothing yet.
            }
            val folded = TextNormalizer.fold(link.term)
            val entry = if (folded.isEmpty()) null else dictionary.findByTerm(link.lang.code, folded).firstOrNull()
            if (entry != null) LinkTarget.Entry(entry.entry.id, link.lang) else LinkTarget.NotFound(link.term, link.lang)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LinkTarget.Home // an unreadable database must not turn a tapped link into a crash
        }
    }

    private companion object {
        const val READY_TIMEOUT_MILLIS = 8_000L
    }
}
