package io.github.bl1eaker.aniworld

import kotlin.math.abs

/** Find candidates remotely, then score every spelling against the original query. */
internal class AniLightTitleQuery(term: String) {
    private val normalized = normalizeTitle(term)
    private val compact = normalized.replace(" ", "")
    private val words = normalized.split(' ').distinct()

    init {
        require(compact.isNotEmpty()) { "Enter an anime title to search." }
    }

    // A typo may leave AniList's first page empty. Try a distinctive word or either
    // end of a single word, without issuing a separate request for every spelling.
    val searches: List<String> = buildList {
        add(term)
        if (normalized != term.lowercase()) add(normalized)
        if (words.size > 1) {
            addAll(words.sortedByDescending { it.length })
        } else if (compact.length >= 4 && compact.any { it.isLetter() }) {
            val size = (compact.length / 2).coerceIn(3, 6)
            add(compact.take(size))
            add(compact.takeLast(size))
        }
    }.filter { it.length >= 2 }.distinct().take(3)

    /** Lower is better. Preserve AniList's order for equally close matches. */
    fun score(title: String): Int? {
        val name = normalizeTitle(title)
        val joined = name.replace(" ", "")
        if (joined == compact) return 0
        if (name.startsWith("$normalized ")) return 1
        val parts = name.split(' ')
        // "neo gen" should rank Neon Genesis Evangelion ahead of an incidental
        // match in the middle of a title, even though both words are incomplete.
        if (words.size <= parts.size && words.indices.all { parts[it].startsWith(words[it]) }) return 2
        if (joined.startsWith(compact)) return 2
        if (joined.contains(compact)) return 3
        if (words.all { name.contains(it) }) return 4

        val whole = typoDistance(compact, joined)
        var edits = 0
        for (word in words) {
            if (name.contains(word)) continue
            val distance = parts.mapNotNull { typoDistance(word, it) }.minOrNull()
            if (distance == null || edits + distance > 2) return whole?.let { 4 + it }
            edits += distance
        }
        return 4 + minOf(whole ?: edits, edits)
    }
}

// Optimal string alignment distance counts a swapped pair of neighbours as one typo.
// Keep short words and season numbers exact.
private fun typoDistance(query: String, candidate: String): Int? {
    val limit = if (query.length >= 8) 2 else 1
    if (query.length < 4 || abs(query.length - candidate.length) > limit ||
        query.filter(Char::isDigit) != candidate.filter(Char::isDigit)) return null

    var older = IntArray(candidate.length + 1)
    var previous = IntArray(candidate.length + 1) { it }
    var current = IntArray(candidate.length + 1)
    for (i in 1..query.length) {
        current[0] = i
        for (j in 1..candidate.length) {
            val cost = if (query[i - 1] == candidate[j - 1]) 0 else 1
            current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            if (i > 1 && j > 1 && query[i - 1] == candidate[j - 2] && query[i - 2] == candidate[j - 1]) {
                current[j] = minOf(current[j], older[j - 2] + 1)
            }
        }
        val scratch = older
        older = previous
        previous = current
        current = scratch
    }
    return previous.last().takeIf { it <= limit }
}
