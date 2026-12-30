package org.marareih.haolei.domain.learning

/**
 * One flashcard session, as a plain immutable value.
 *
 * What makes the deck stable: [deck] is a snapshot of card ids taken ONCE when the session starts. Nothing about
 * the database (new reviews, a sync, a re-sort) can change it afterwards, [total] never changes, and [index] only moves
 * through [answer].
 *
 * What makes answers safe: [answer] only accepts an answer for the card that is currently shown. A double tap, a swipe
 * that fires twice, or a stale callback for an earlier card is ignored, so the index can never skip a card and a card
 * can never be counted twice.
 */
data class StudySessionState(
    val sessionKey: String,
    val deck: List<Int>,
    val startedAt: Long,
    val index: Int = 0,
    val correct: Int = 0,
    val missed: List<Int> = emptyList(),
) {
    val total: Int get() = deck.size
    val currentCardId: Int? get() = deck.getOrNull(index)
    val isComplete: Boolean get() = index >= deck.size
    val answered: Int get() = index.coerceAtMost(deck.size)

    /** The state after answering [cardId]; unchanged (`this`) if [cardId] is not the current card. */
    fun answer(cardId: Int, grade: ReviewGrade): StudySessionState {
        if (isComplete || currentCardId != cardId) return this
        val gotIt = grade.quality >= 3
        return copy(
            index = index + 1,
            correct = if (gotIt) correct + 1 else correct,
            missed = if (gotIt) missed else missed + cardId,
        )
    }

    companion object {
        fun start(sessionKey: String, deck: List<Int>, startedAt: Long) =
            StudySessionState(sessionKey, deck.distinct(), startedAt)
    }
}
