package app.spotless.mobile.data

import kotlin.math.abs

/**
 * Archive search returns whatever the Lucene query matched, in upload-date order. This reranks
 * the page the way a search box should: the word you typed in the title beats the same word in
 * a description, a prefix counts, and a near miss ("beetles" for "Beatles") still scores.
 */
object SearchRank {

    private val fieldToken = Regex("\\b\\w+:(\\([^)]*\\)|\"[^\"]*\"|\\S+)")
    private val booleanWord = Regex("\\b(?:AND|OR|NOT)\\b")

    /** The free-text part of an advanced query: what the listener actually typed. */
    fun terms(query: String): List<String> {
        val stripped = fieldToken.replace(query, " ")
            .replace(booleanWord, " ")
            .replace("\"", " ")
            .replace(Regex("[()\\[\\]]"), " ")
        return Metadata.tokens(stripped)
    }

    fun score(release: Release, terms: List<String>): Int {
        if (terms.isEmpty()) return 0
        val title = Metadata.tokens(release.title)
        val creator = Metadata.tokens(release.creator)
        var score = 0
        terms.forEach { term ->
            score += when {
                title.contains(term) -> 40
                title.any { it.startsWith(term) } -> 26
                title.any { close(it, term) } -> 16
                creator.contains(term) -> 18
                creator.any { close(it, term) } -> 9
                else -> 0
            }
        }
        // A listener who typed several words is looking for that phrase, not the words apart.
        if (terms.size > 1 && title.joinToString(" ").contains(terms.joinToString(" "))) score += 30
        return score
    }

    /** How closely a creator name matches the typed query, for ordering the Artists section. */
    fun nameScore(name: String, query: String): Int {
        val terms = terms(query)
        if (terms.isEmpty()) return 0
        val tokens = Metadata.tokens(name)
        val whole = tokens.joinToString(" ")
        var score = 0
        terms.forEach { term ->
            score += when {
                whole == term -> 30
                tokens.contains(term) -> 22
                tokens.any { it.startsWith(term) } -> 16
                tokens.any { close(it, term) } -> 10
                else -> 0
            }
        }
        return score
    }

    /**
     * Stable rerank: only reorders when at least one result actually matches a term, so a pure
     * browse query (a collection or genre shelf, which has no free text) keeps its order.
     */
    fun ranked(releases: List<Release>, query: String): List<Release> {
        val terms = terms(query)
        if (terms.isEmpty() || releases.size < 2) return releases
        val scored = releases.map { it to score(it, terms) }
        if (scored.none { it.second > 0 }) return releases
        return scored
            .sortedWith(
                compareByDescending<Pair<Release, Int>> { it.second }
                    .thenByDescending { it.first.downloads },
            )
            .map { it.first }
    }

    /** One edit apart: a typo, a doubled letter or a dropped one. */
    fun close(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4) return false
        if (abs(a.length - b.length) > 1) return false
        if (a.length == b.length) {
            var diff = 0
            for (index in a.indices) {
                if (a[index] != b[index]) {
                    diff += 1
                    if (diff > 1) return false
                }
            }
            return true
        }
        val longer = if (a.length > b.length) a else b
        val shorter = if (a.length > b.length) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < longer.length && j < shorter.length) {
            if (longer[i] == shorter[j]) {
                i += 1
                j += 1
            } else {
                if (skipped) return false
                skipped = true
                i += 1
            }
        }
        return true
    }

    /** Track-level rerank for search-result rows. */
    fun rankedTracks(tracks: List<Track>, query: String): List<Track> {
        val terms = terms(query)
        if (terms.isEmpty() || tracks.size < 2) return tracks
        val scored = tracks.map { track ->
            val title = Metadata.tokens(track.title)
            val artist = Metadata.tokens(track.artist)
            var score = 0
            terms.forEach { term ->
                score += when {
                    title.contains(term) -> 40
                    title.any { it.startsWith(term) } -> 26
                    title.any { close(it, term) } -> 16
                    artist.contains(term) -> 18
                    artist.any { close(it, term) } -> 9
                    else -> 0
                }
            }
            track to score
        }
        if (scored.none { it.second > 0 }) return tracks
        return scored.sortedByDescending { it.second }.map { it.first }
    }
}
