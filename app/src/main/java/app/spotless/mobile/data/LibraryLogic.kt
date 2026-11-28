package app.spotless.mobile.data

/*
 * The rules behind "this still works offline" and local search. They used to be copied into
 * four composables; keeping them pure makes them testable without an emulator.
 */

/** Ids of tracks whose audio is complete on the device. */
fun downloadedIdsOf(entries: Collection<Downloads.Entry>): Set<String> =
    entries.filter { it.done }.map { it.track.id }.toSet()

/** A track plays without a connection when it was imported from the phone or fully downloaded. */
fun Track.playsOffline(downloadedIds: Set<String>): Boolean = localUri != null || id in downloadedIds

fun offlineTracks(tracks: List<Track>, downloadedIds: Set<String>): List<Track> =
    tracks.filter { it.playsOffline(downloadedIds) }

fun offlineTracks(tracks: List<Track>, entries: Map<String, Downloads.Entry>): List<Track> =
    offlineTracks(tracks, downloadedIdsOf(entries.values))

/** Only collections where every song is on the device; an empty playlist is useless offline. */
fun offlinePlaylists(playlists: List<Playlist>, downloadedIds: Set<String>): List<Playlist> =
    playlists.filter { playlist ->
        playlist.tracks.isNotEmpty() && playlist.tracks.all { it.playsOffline(downloadedIds) }
    }

/** What offline search can look at: downloads, playlist songs and liked songs, each once. */
fun offlineSearchPool(
    downloaded: List<Track>,
    playlists: List<Playlist>,
    liked: List<Track>,
    downloadedIds: Set<String>,
): List<Track> = (downloaded + playlists.flatMap { it.tracks } + liked)
    .filter { it.playsOffline(downloadedIds) }
    .distinctBy { it.id }

/** Case-insensitive "contains" over any field. A blank query matches everything. */
fun matchesQuery(query: String, vararg fields: String?): Boolean {
    val term = query.trim()
    if (term.isEmpty()) return true
    return fields.any { it != null && it.contains(term, ignoreCase = true) }
}

fun searchOfflineTracks(query: String, pool: List<Track>): List<Track> =
    pool.filter { matchesQuery(query, it.title, it.artist, it.album) }

fun searchOfflineArtists(query: String, artists: List<ArtistFollow>): List<Pair<String, String?>> =
    artists.filter { matchesQuery(query, it.name) }.map { it.name to it.art }

/** Follows saved before their artwork was known, so the library rail can fill in the picture. */
fun artistsMissingArt(artists: List<ArtistFollow>, limit: Int = 4): List<ArtistFollow> =
    artists.filter { it.art.isNullOrBlank() }.take(limit)
