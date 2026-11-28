package app.spotless.mobile.net

import app.spotless.mobile.data.artistKey
import app.spotless.mobile.data.dedupeKey
import app.spotless.mobile.data.titleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Lyrics from LRCLIB (https://lrclib.net), a free and key-less lyrics database.
 *
 * A result is only accepted when the record really is this recording: the title has to match
 * (after upload noise like "(Remastered)" is stripped) and the act or the running time has to
 * line up. Before searching, Wikidata is asked what the song is actually called, because the
 * Archive titles uploads by file stem ("01 - mood_indigo_64kb") and the lyrics database files
 * songs by their real name.
 */
object LyricsApi {

    data class Line(val atMs: Long, val text: String)

    data class Lyrics(
        val plain: String?,
        val synced: List<Line>,
        val trackName: String,
        val artistName: String,
        val instrumental: Boolean = false,
        /** Wikidata's name for the song, when it had one. */
        val canonicalTitle: String? = null,
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Session cache of lookups, misses included: the player asks for the same track on every
     * recomposition, and a miss should not turn into a fresh network round trip each time.
     */
    private val cache = object : LinkedHashMap<String, Lyrics?>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics?>?): Boolean =
            size > 64
    }

    suspend fun fetch(artist: String, title: String, durationMs: Long): Lyrics? {
        val cleanedArtist = clean(artist)
        val cleanedTitle = cleanTitle(title)
        if (cleanedTitle.isBlank()) return null

        val key = "${cleanedArtist.lowercase()}|${cleanedTitle.lowercase()}|${durationMs / 1000}"
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val found = runCatching { resolve(artist, title, cleanedArtist, cleanedTitle, durationMs) }
            .getOrNull()
        synchronized(cache) { cache[key] = found }
        return found
    }

    private suspend fun resolve(
        rawArtist: String,
        rawTitle: String,
        artist: String,
        title: String,
        durationMs: Long,
    ): Lyrics? {
        // Wikidata's proper name first, then what the Archive called the file.
        val canonical = runCatching { Wikidata.songTitle(artist, rawTitle) }.getOrNull()
        val variants = buildList {
            canonical?.let { add(cleanTitle(it)) }
            add(title)
            add(cleanTitle(rawTitle))
        }.filter { it.isNotBlank() }.distinctBy { dedupeKey(it) }

        val performers = artistVariants(artist)
        val reference = variants.firstOrNull() ?: title

        for (candidate in variants) {
            val rows = LinkedHashMap<String, JsonObject>()
            performers.forEach { performer ->
                val url = searchUrl(performer, candidate) ?: return@forEach
                fetchArray(url).forEach { rows[it.identity()] = it }
            }
            pick(rows.values.toList(), reference, variants, performers, durationMs)?.let { hit ->
                return hit.toLyrics(reference, canonical)
            }
            // Nothing conclusive from the field search: try the free-text endpoint once.
            val text = URLEncoder.encode("$candidate ${performers.firstOrNull().orEmpty()}".trim(), "UTF-8")
            fetchArray("https://lrclib.net/api/search?q=$text").forEach { rows[it.identity()] = it }
            pick(rows.values.toList(), reference, variants, performers, durationMs)?.let { hit ->
                return hit.toLyrics(reference, canonical)
            }
        }
        return null
    }

    /** A row plus the confidence that it is the same recording. */
    private class Scored(val row: JsonObject, val score: Double)

    /**
     * Rejects anything that is clearly a different song. A row survives only when its title
     * matches one of our variants, and then either the act or the running time has to agree:
     * an unknown artist with a different length is somebody else's recording of the same name.
     */
    private fun pick(
        rows: List<JsonObject>,
        reference: String,
        variants: List<String>,
        performers: List<String>,
        durationMs: Long,
    ): Scored? {
        if (rows.isEmpty()) return null
        val wanted = dedupeKey(titleKey(reference))
        val accepted = variants.mapTo(HashSet()) { dedupeKey(titleKey(it)) }
        val acts = performers.filter { it.isNotBlank() }.mapTo(HashSet()) { artistKey(it) }
        val seconds = durationMs / 1000.0

        val scored = rows.mapNotNull { row ->
            val rowTitle = row.text("trackName").orEmpty()
            val rowTitleKey = dedupeKey(titleKey(rowTitle))
            if (rowTitleKey.isBlank()) return@mapNotNull null
            val titleScore = when {
                rowTitleKey == wanted -> 6.0
                rowTitleKey in accepted -> 5.0
                accepted.any { it.isNotBlank() && (rowTitleKey.contains(it) || it.contains(rowTitleKey)) } -> 2.0
                // A different title is a different song; its lyrics are never shown.
                else -> return@mapNotNull null
            }

            val rowArtistKey = artistKey(row.text("artistName").orEmpty())
            val artistScore = when {
                acts.isEmpty() || rowArtistKey.isBlank() -> 0.0
                rowArtistKey in acts -> 4.0
                acts.any { rowArtistKey.contains(it) || it.contains(rowArtistKey) } -> 2.0
                else -> -2.5
            }

            val rowSeconds = row.text("duration")?.toDoubleOrNull() ?: 0.0
            val closeInTime = seconds > 0 && rowSeconds > 0 && abs(rowSeconds - seconds) <= 8
            val durationScore = if (seconds > 0 && rowSeconds > 0) {
                (6.0 - abs(rowSeconds - seconds) / 3.0).coerceAtLeast(-2.0)
            } else {
                0.0
            }
            if (artistScore < 0 && !closeInTime) return@mapNotNull null
            Scored(row, titleScore + artistScore + durationScore)
        }
        val best = scored.maxByOrNull { it.score } ?: return null
        return best.takeIf { it.score >= 5.0 }
    }

    private fun Scored.toLyrics(reference: String, canonical: String?): Lyrics? {
        val plain = row.text("plainLyrics")?.takeIf { it.isNotBlank() }
        val syncedText = row.text("syncedLyrics")?.takeIf { it.isNotBlank() }
        val synced = syncedText?.let(::parseLrc).orEmpty()
        val instrumental = row.text("instrumental") == "true"
        if (plain == null && synced.isEmpty() && !instrumental) return null
        return Lyrics(
            plain = plain,
            synced = synced,
            trackName = row.text("trackName") ?: reference,
            artistName = row.text("artistName").orEmpty(),
            instrumental = instrumental,
            canonicalTitle = canonical,
        )
    }

    /**
     * LRCLIB stores one act per record, while the Archive joins every credit into one string
     * ("Duke Ellington & His Orchestra feat. ..."). The full string is tried first, then its
     * first act on its own.
     */
    private fun artistVariants(artist: String): List<String> {
        val full = clean(artist)
        if (full.isBlank()) return listOf("")
        val primary = full
            .split(" feat. ", " featuring ", " ft. ", " & ", ", ", " and ", " with ")
            .map { it.trim() }
            .firstOrNull { it.length >= 2 && !it.equals(full, true) }
        return listOfNotNull(full, primary).distinctBy { it.lowercase() }.take(2)
    }

    private fun searchUrl(artist: String, title: String): String? {
        if (artist.isBlank() || title.isBlank()) return null
        return "https://lrclib.net/api/search?track_name=" + URLEncoder.encode(title, "UTF-8") +
            "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
    }

    private fun JsonObject.identity(): String {
        val id = text("id")
        if (!id.isNullOrBlank()) return id
        return text("trackName").orEmpty() + "|" + text("artistName").orEmpty() + "|" + text("duration").orEmpty()
    }

    private suspend fun fetchArray(url: String): List<JsonObject> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Ia.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val body = response.body?.string().orEmpty()
            val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return@withContext emptyList()
            if (root is JsonArray) root.filterIsInstance<JsonObject>() else emptyList()
        }
    }

    private fun JsonObject.text(key: String): String? {
        val value = this[key]
        return if (value is JsonPrimitive) value.contentOrNull else null
    }

    /** Parses `[mm:ss.xx] line` into timecoded lines, dropping metadata tags. */
    fun parseLrc(lrc: String): List<Line> {
        val result = mutableListOf<Line>()
        val pattern = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        lrc.lineSequence().forEach { raw ->
            val matches = pattern.findAll(raw).toList()
            if (matches.isEmpty()) return@forEach
            val text = raw.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fractionText = match.groupValues[3]
                val fraction = when (fractionText.length) {
                    0 -> 0L
                    1 -> fractionText.toLongOrNull()?.times(100) ?: 0L
                    2 -> fractionText.toLongOrNull()?.times(10) ?: 0L
                    else -> fractionText.take(3).toLongOrNull() ?: 0L
                }
                result.add(Line((minutes * 60 + seconds) * 1000 + fraction, text))
            }
        }
        return result.sortedBy { it.atMs }
    }

    private fun clean(text: String): String = text
        .replace(Regex("\\(.*?\\)"), "")
        .replace(Regex("\\[.*?]"), "")
        .trim()

    private fun cleanTitle(title: String): String = title
        .replace(Regex("\\(.*?\\)"), "")
        .replace(Regex("\\[.*?]"), "")
        .substringBefore(" - ")
        .trim()
}
