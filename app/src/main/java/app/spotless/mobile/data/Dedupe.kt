package app.spotless.mobile.data

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/*
 * archive.org has no one-row-per-recording rule: the same song can sit in a dozen uploads and
 * the same creator is spelled "Duke Ellington", "duke ellington" or "DUKE ELLINGTON". These
 * helpers fold those result rows into one so search, artist pages and radio never list the
 * same song or artist twice. They are pure, so the merge rules are unit tested.
 */

/** Leading track number, but only when it is zero-padded or followed by "1.", "2 -", "3)". */
private val LEADING_NUMBER = Regex(
    "^\\s*(?:(?:0\\d{1,2}|\\d{1,3})\\s*[.\\-\\u2013\\u2014)]\\s*|0\\d{1,2}\\s+)",
)
private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
private val WHITESPACE = Regex("\\s{2,}")
private val DIACRITICS = Regex("\\p{Mn}+")

/**
 * Comparison key: ignores case, accents, punctuation and track numbering, and treats "&"
 * like "and". Two results with the same key are the same song or artist.
 */
fun dedupeKey(vararg parts: String?): String = parts.joinToString(" ") { part ->
    Normalizer.normalize(part.orEmpty(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase(Locale.ROOT)
        .replace("&", " and ")
        .replace(LEADING_NUMBER, " ")
        .replace(NON_ALPHANUMERIC, " ")
        .trim()
}.replace(WHITESPACE, " ").trim()

/**
 * Bracketed upload noise: "(Remastered 2011)", "[Deluxe Edition]", "(feat. X)". A whole
 * bracket is dropped when it carries any of these words, which is what turns
 * "Song (Remastered)" and "Song" into the same row.
 */
private val QUALIFIER = Regex(
    "(?i)[\\(\\[\\{][^\\)\\]\\}]*?" +
        "(?:remaster|remastered|deluxe|expanded|anniversary|edition|version|edit|mono|" +
        "stereo|explicit|clean|bonus|single|radio|from the|soundtrack|ost|feat\\.?|ft\\.?)" +
        "[^\\)\\]\\}]*[\\)\\]\\}]",
)
private val FEATURING = Regex("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$")
private val REMASTER_TAIL = Regex("(?i)[\\s\\-\\u2013\\u2014]+(?:remaster(?:ed)?(?: \\d{4})?|\\d{4} remaster(?:ed)?)$")
private val LIVE = Regex("(?i)\\blive\\b")

/**
 * A title without the qualifiers different uploads add to the same recording. Live takes are
 * left alone on purpose: a concert performance is not the studio track, so it stays its own row.
 */
fun titleKey(title: String): String {
    if (title.isBlank()) return title
    // A live recording keeps every qualifier that tells it apart from the studio version.
    if (LIVE.containsMatchIn(title)) return title.replace(FEATURING, " ").trim()
    var value = title
    var previous: String
    do {
        previous = value
        value = value.replace(QUALIFIER, " ")
    } while (value != previous)
    val cleaned = value.replace(FEATURING, " ").replace(REMASTER_TAIL, " ").trim()
    return cleaned.ifBlank { title }
}

/** Creator name without a leading article, so "The Beatles" and "Beatles" are one act. */
fun artistKey(name: String): String = dedupeKey(name).removePrefix("the ").trim()

/** Comparison key for one recording: cleaned title plus creator. */
fun dedupeTrackKey(title: String, artist: String): String =
    dedupeKey(titleKey(title)) + "|" + artistKey(artist)

/**
 * Comparison key for an album across re-uploads. Edition and remaster noise is dropped, and
 * the creator is folded to the same form used for artists, so "Mood Indigo (Deluxe)" by
 * "The Duke Ellington Orchestra" cannot sit beside the original as a second album.
 */
fun dedupeReleaseKey(title: String, creator: String, kind: String): String =
    dedupeKey(titleKey(title), artistKey(creator), kind)

/** One row per album/collection; the copy with the most plays represents the group. */
fun dedupeReleases(releases: List<Release>): List<Release> {
    val merged = LinkedHashMap<String, Release>()
    releases.forEach { release ->
        val key = dedupeReleaseKey(release.title, release.creator, release.kind)
        val kept = merged[key]
        merged[key] = if (kept == null) release else mergeRelease(kept, release)
    }
    return merged.values.toList()
}

private fun mergeRelease(a: Release, b: Release): Release {
    val (best, other) = if (b.downloads > a.downloads) b to a else a to b
    return best.copy(
        year = best.year ?: other.year,
        art = best.art ?: other.art,
        description = best.description?.takeIf { it.isNotBlank() } ?: other.description,
        added = best.added ?: other.added,
        trackCount = maxOf(best.trackCount, other.trackCount),
        downloads = maxOf(a.downloads, b.downloads),
    )
}

/**
 * One row per recording. Take counts title and artist only, so the same recording from two
 * different uploads (different releaseId and album) collapses into the first playable copy.
 */
fun dedupeTracks(tracks: List<Track>): List<Track> {
    val kept = mutableListOf<Track>()
    val slots = HashMap<String, MutableList<Int>>()
    tracks.forEach { track ->
        val key = dedupeTrackKey(track.title, track.artist)
        val matches = slots.getOrPut(key) { mutableListOf() }
        val index = matches.firstOrNull { sameRecording(kept[it], track) }
        if (index == null) {
            matches += kept.size
            kept += track
        } else {
            kept[index] = mergeTrack(kept[index], track)
        }
    }
    return kept
}

/** The same upload is often listed at a slightly different length. */
private const val DURATION_TOLERANCE_MS = 3_000L

private fun sameRecording(a: Track, b: Track): Boolean =
    a.durationMs <= 0 || b.durationMs <= 0 || abs(a.durationMs - b.durationMs) <= DURATION_TOLERANCE_MS

private fun mergeTrack(kept: Track, duplicate: Track): Track = kept.copy(
    art = kept.art ?: duplicate.art,
    durationMs = if (kept.durationMs > 0) kept.durationMs else duplicate.durationMs,
    year = kept.year ?: duplicate.year,
    genre = kept.genre ?: duplicate.genre,
    trackNo = if (kept.trackNo > 0) kept.trackNo else duplicate.trackNo,
)

/** One row per creator, even when the Archive spells the name differently per upload. */
fun dedupeArtists(artists: List<Pair<String, String?>>): List<Pair<String, String?>> {
    val merged = LinkedHashMap<String, Pair<String, String?>>()
    artists.forEach { (rawName, art) ->
        val name = rawName.trim()
        val key = artistKey(name)
        if (key.isBlank()) return@forEach
        val kept = merged[key]
        merged[key] = if (kept == null) name to art
        else preferredName(kept.first, name) to (kept.second ?: art)
    }
    return merged.values.toList()
}

/** "Duke Ellington" beats "DUKE ELLINGTON" and "duke ellington" as the label to show. */
private fun preferredName(current: String, candidate: String): String = when {
    current == current.uppercase(Locale.ROOT) && candidate != candidate.uppercase(Locale.ROOT) -> candidate
    current.firstOrNull()?.isLowerCase() == true && candidate.firstOrNull()?.isUpperCase() == true -> candidate
    else -> current
}
