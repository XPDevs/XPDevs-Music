package app.spotless.mobile.data

/**
 * Local recommendation layer. Everything here runs on what is already in the library, so it
 * costs no requests and works offline; archive.org is only consulted afterwards to widen a
 * radio once the local pool is exhausted.
 */
object Recommend {

    /** Liked songs the listener has not played recently: the "you forgot this" shelf. */
    fun forgotten(library: LibraryState, limit: Int = 12): List<Track> {
        if (library.liked.isEmpty()) return emptyList()
        val played = library.history.map { it.trackId }.toHashSet()
        val unheard = library.liked.filterNot { it.id in played }
        if (unheard.isEmpty()) return emptyList()
        return unheard.shuffled().take(limit)
    }

    /**
     * Tracks that plausibly belong beside [seed]: same artist first, then shared genre, then the
     * same decade, with word overlap in the title as the tie-breaker.
     */
    fun similar(seed: Track, pool: List<Track>, limit: Int = 20): List<Track> {
        if (pool.isEmpty()) return emptyList()
        val seedWords = Metadata.tokens(seed.title).toSet()
        val seedDecade = Metadata.decade(seed.year)
        return pool.asSequence()
            .filter { it.id != seed.id && it.releaseId != seed.releaseId }
            .map { track ->
                var score = 0
                if (track.artist.equals(seed.artist, true)) score += 12
                if (!track.genre.isNullOrBlank() && track.genre.equals(seed.genre, true)) score += 6
                if (seedDecade != null && track.year?.startsWith(seedDecade.take(3)) == true) score += 3
                score += Metadata.tokens(track.title).count { it in seedWords }
                track to score
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
            .toList()
    }

    /** Everything the listener already owns, for local similarity and smart playlists. */
    fun localPool(library: LibraryState): List<Track> =
        (library.liked + library.recent + Downloads.downloadedTracks())
            .distinctBy { it.id }
}
