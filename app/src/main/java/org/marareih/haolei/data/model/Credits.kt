package org.marareih.haolei.data.model

import kotlinx.serialization.Serializable

/** A link next to a name in the About screen: a label ("Facebook") and an https address. */
@Serializable
data class CreditLink(val label: String, val url: String)

/**
 * One person or organisation of the About screen. [imageUrl] is the picture's address on the dictionary API (its `?v=` changes
 * whenever the picture does); the file itself is kept on the device so the screen works offline.
 */
@Serializable
data class CreditPerson(
    val name: String,
    val role: String? = null,
    val links: List<CreditLink> = emptyList(),
    val imageUrl: String? = null,
)

/**
 * The people the About screen thanks, in the three groups the developer dashboard manages, as `GET /api/credits` publishes
 * them. [updatedAt] is the server's change clock for the whole list: the same value means the same list.
 */
@Serializable
data class CreditsList(
    val updatedAt: String = "",
    val credits: List<CreditPerson> = emptyList(),
    val contributors: List<CreditPerson> = emptyList(),
    val partners: List<CreditPerson> = emptyList(),
) {
    val isEmpty: Boolean get() = credits.isEmpty() && contributors.isEmpty() && partners.isEmpty()

    /** Every picture the list refers to. */
    val imageUrls: Set<String> get() = (credits + contributors + partners).mapNotNull { it.imageUrl }.toSet()
}
