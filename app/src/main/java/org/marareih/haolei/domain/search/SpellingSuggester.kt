package org.marareih.haolei.domain.search

import org.marareih.haolei.data.local.TermHit
import kotlin.math.abs

/**
 * Typo-tolerant "did you mean" suggestions. Candidates are pre-filtered in SQL (same first letters, similar
 * length), so this only ever scores a few thousand terms - and only when a search found nothing, never per keystroke.
 */
object SpellingSuggester {

    /** Optimal-string-alignment distance (insert, delete, substitute, adjacent transposition = 1 edit). */
    fun distance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (abs(a.length - b.length) > limit) return limit + 1
        val previous2 = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        var beforePrevious = previous2
        var previousRowMin = 0
        for (i in 1..a.length) {
            current[0] = i
            var rowMin = current[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var value = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    value = minOf(value, beforePrevious[j - 2] + 1)
                }
                current[j] = value
                if (value < rowMin) rowMin = value
            }
            // A transposition reads two rows back, so bail out only when two consecutive rows are both over the limit.
            if (rowMin > limit && previousRowMin > limit) return limit + 1
            previousRowMin = rowMin
            val recycled = beforePrevious
            beforePrevious = previous
            previous = current
            current = recycled
        }
        return previous[b.length]
    }

    /** Longest edit distance accepted for a query of this length: short words tolerate one slip, longer words two. */
    fun maxDistanceFor(queryLength: Int): Int = if (queryLength <= 4) 1 else 2

    /** Up to [max] distinct display terms, closest first. [queryFolded] and candidates' `folded` must be folded. */
    fun suggest(queryFolded: String, candidates: List<TermHit>, max: Int = 3): List<String> {
        val limit = maxDistanceFor(queryFolded.length)
        return candidates.asSequence()
            .map { it to distance(queryFolded, it.folded, limit) }
            .filter { (hit, d) -> d in 1..limit && hit.folded != queryFolded }
            .sortedWith(compareBy({ it.second }, { abs(it.first.folded.length - queryFolded.length) }, { it.first.folded }))
            .map { it.first.term }
            .distinct()
            .take(max)
            .toList()
    }
}
