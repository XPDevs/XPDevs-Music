package app.spotless.mobile.data

import app.spotless.mobile.net.Ia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads a Spotify data export the listener already downloaded and rebuilds it as a Spotless
 * playlist. Nothing connects to Spotify, no account is involved and no token is asked for: the
 * file is parsed on the phone and each entry is matched against archive.org.
 *
 * Spotify's export changes shape between years, so every known spelling of "the track name" and
 * "the artist name" is accepted, including Exportify-style playlist dumps.
 */
object SpotifyImport {

    data class Entry(val title: String, val artist: String)

    data class Result(
        val playlist: Playlist,
        val attempted: Int,
        val matched: Int,
        val skipped: Int,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val TITLE_KEYS = listOf(
        "trackName",
        "master_metadata_track_name",
        "track_name",
        "Track Name",
        "track",
        "name",
        "title",
    )

    private val ARTIST_KEYS = listOf(
        "artistName",
        "master_metadata_album_artist_name",
        "artist_name",
        "Artist Name(s)",
        "Artist Name",
        "artist",
        "artists",
    )

    /** Every distinct song in the file, in the order Spotify wrote them. */
    fun parse(text: String): List<Entry> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val rows = when {
            root is JsonArray -> root
            root is JsonObject -> {
                val direct = root["tracks"] as? JsonArray ?: root["items"] as? JsonArray
                val history = root["streamingHistory"] as? JsonArray
                direct ?: history ?: root["data"] as? JsonArray ?: JsonArray(emptyList())
            }
            else -> JsonArray(emptyList())
        }
        val entries = rows.mapNotNull { row -> (row as? JsonObject)?.entry() }
        return entries
            .filter { it.title.isNotBlank() && it.artist.isNotBlank() }
            .distinctBy { dedupeTrackKey(it.title, it.artist) }
    }

    /**
     * Looks every entry up on archive.org, three at a time, and returns one playlist holding
     * what was found. [onProgress] is called on the main thread after each lookup.
     */
    suspend fun import(
        entries: List<Entry>,
        limit: Int = 60,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result {
        val wanted = entries.take(limit.coerceIn(1, 200))
        val gate = Semaphore(3)
        val done = AtomicInteger(0)
        val found = coroutineScope {
            wanted.map { entry ->
                async(Dispatchers.IO) {
                    val track = gate.withPermit {
                        runCatching { Ia.findTrack(entry.artist, entry.title) }.getOrNull()
                    }
                    withContext(Dispatchers.Main) { onProgress(done.incrementAndGet(), wanted.size) }
                    track
                }
            }.awaitAll().filterNotNull()
        }
        // The same recording can sit in several of the exported entries under variant titles.
        val tracks = dedupeTracks(found)
        val playlist = Repo.createPlaylist(
            name = "Imported from Spotify",
            tracks = tracks,
        )
        return Result(
            playlist = playlist,
            attempted = wanted.size,
            matched = tracks.size,
            skipped = wanted.size - tracks.size,
        )
    }

    private fun JsonObject.entry(): Entry? {
        val nested = (this["track"] as? JsonObject) ?: this
        val title = TITLE_KEYS.firstNotNullOfOrNull { key -> nested.text(key) }
        val artist = ARTIST_KEYS.firstNotNullOfOrNull { key -> nested.artist(key) }
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return null
        return Entry(title = title.trim(), artist = artist.trim())
    }

    private fun JsonObject.text(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        val raw = value.contentOrNull?.trim().orEmpty()
        // "name" is also the key a playlist row uses for itself; a track name never looks like a URL.
        if (raw.isBlank() || raw.startsWith("spotify:", true)) return null
        return raw
    }

    private fun JsonObject.artist(key: String): String? {
        val value = this[key] ?: return null
        return when (value) {
            is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            is JsonArray -> value.joinToString(", ") { element ->
                when (element) {
                    is JsonPrimitive -> element.contentOrNull.orEmpty()
                    is JsonObject -> element["name"]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    else -> ""
                }
            }.trim().takeIf { it.isNotBlank() }
            else -> null
        }
    }
}
