package org.marareih.haolei.ui.navigation

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import org.marareih.haolei.data.repository.LinkTarget
import org.marareih.haolei.data.repository.WordLinkResolver
import org.marareih.haolei.ui.common.SearchLauncher
import javax.inject.Inject

/** Gives the navigation host the two things it needs to open a link from the dictionary website. See [openWordLink]. */
@HiltViewModel
class WordLinkViewModel @Inject constructor(
    private val resolver: WordLinkResolver,
    private val searchLauncher: SearchLauncher,
) : ViewModel() {
    /** Where [url] leads, with the search direction already set to the link's language. Local only; never throws. */
    suspend fun resolve(url: String?): LinkTarget = resolver.resolve(url)

    /** Puts [term] in Home's search box, so a word that is not in the dictionary gets the normal "no results" page and suggestions. */
    fun showSearch(term: String) = searchLauncher.open(term)
}
