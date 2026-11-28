package app.spotless.mobile.net

import android.net.Uri
import android.util.LruCache
import app.spotless.mobile.data.ArchiveFilters
import app.spotless.mobile.data.AudioFile
import app.spotless.mobile.data.Kinds
import app.spotless.mobile.data.Metadata
import app.spotless.mobile.data.Recommend
import app.spotless.mobile.data.SearchRank
import app.spotless.mobile.data.PlayableTrack
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.ReleaseDetail
import app.spotless.mobile.data.StreamRef
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.dedupeArtists
import app.spotless.mobile.data.titleKey
import app.spotless.mobile.data.dedupeReleases
import app.spotless.mobile.data.dedupeTracks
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Internet Archive metadata + search client.
 *
 * Everything the app plays comes from archive.org's public, key-less APIs:
 *  - advancedsearch.php for search / browse / radio
 *  - metadata/{id} for an item's file list
 *  - download/{id}/{file} for the audio itself
 */
object Ia {

    const val USER_AGENT = "XPDevsMusic/6.0 (Android; +https://github.com/fjenn/spotless)"

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val client: OkHttpClient get() = http

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cache = LruCache<String, ReleaseDetail>(96)

    /**
     * Search responses are the app's most repeated requests: Home, an artist page and a
     * collection shelf ask for the same query whenever you move around. Keeping the raw JSON
     * for a few minutes makes going back instant and spares archive.org the traffic.
     */
    private class Memo(val at: Long, val body: String)
    private val memo = LruCache<String, Memo>(48)
    private val memoWindowMs = 5 * 60_000L

    private val FIELDS = listOf(
        "identifier", "title", "creator", "year", "date", "downloads",
        "subject", "collection", "description", "item_size",
    )

    // ---------------------------------------------------------------- transport

    /**
     * Fetches text with two retries: archive.org rate-limits bursts of metadata calls,
     * and a dropped request used to erase that item from a queue entirely.
     */
    suspend fun getText(url: String): String = withContext(Dispatchers.IO) {
        var lastError: IOException? = null
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("archive.org returned HTTP ${response.code}")
                    return@withContext response.body?.string().orEmpty()
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
            }
        }
        throw lastError ?: IOException("archive.org did not respond")
    }

    private suspend fun getJson(url: String): JsonElement {
        val now = System.currentTimeMillis()
        memo.get(url)?.takeIf { now - it.at < memoWindowMs }?.let { return json.parseToJsonElement(it.body) }
        val body = getText(url)
        memo.put(url, Memo(now, body))
        return json.parseToJsonElement(body)
    }

    // ---------------------------------------------------------------- search

    fun searchUrl(query: String, rows: Int, page: Int, sort: String?): String = buildString {
        append("https://archive.org/advancedsearch.php?q=")
        append(URLEncoder.encode(query, "UTF-8"))
        append("&rows=").append(rows)
        append("&page=").append(page)
        append("&output=json")
        FIELDS.forEach { append("&fl%5B%5D=").append(it) }
        if (!sort.isNullOrBlank()) {
            append("&sort%5B%5D=").append(URLEncoder.encode(sort, "UTF-8"))
        }
    }

    suspend fun search(
        query: String,
        rows: Int = 30,
        page: Int = 1,
        sort: String? = null,
    ): List<Release> {
        val root = getJson(searchUrl(query, rows, page, sort))
        val docs = root.asObject()?.get("response")?.asObject()?.get("docs")?.asArray()
            ?: return emptyList()
        // The same upload often appears more than once (re-uploads, collections): merge it.
        // Then rerank the page: Lucene orders by relevance to a query, not to the listener.
        return SearchRank.ranked(dedupeReleases(docs.mapNotNull { it.asObject()?.toRelease() }), query)
    }

    suspend fun searchCount(query: String): Int {
        val root = getJson(searchUrl(query, rows = 0, page = 1, sort = null))
        val found = root.asObject()?.get("response")?.asObject()?.get("numFound")
        return (found as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
    }

    /**
     * Track-level search: resolves the strongest matching items and flattens their tracks.
     *
     * [sources] lets a caller hand over releases it already fetched for the same query, which
     * removes a whole search round trip from every keystroke on the combined results screen.
     */
    suspend fun searchTracks(
        query: String,
        limit: Int = 30,
        filters: ArchiveFilters? = null,
        sources: List<Release>? = null,
    ): List<Track> = coroutineScope {
        val items = sources?.takeIf { it.isNotEmpty() } ?: if (filters != null && filters.active) {
            search(queryFor(query, filters), rows = 10, sort = filters.sort)
        } else {
            search(query, rows = 10, sort = "downloads desc")
        }
        val gate = Semaphore(6)
        val details = items.map { item ->
            async { gate.withPermit { runCatching { detail(item.id) }.getOrNull() } }
        }.awaitAll()
        val flat = details.filterNotNull().flatMap { it.tracks }
        // Same rerank as the release rows: a typed word in the title beats a mention somewhere
        // else, prefixes count, and a one-letter typo still finds the recording.
        val ranked = SearchRank.rankedTracks(flat, query)
        // Archive items overlap heavily, so keep one row per recording before trimming.
        dedupeTracks(ranked).take(limit)
    }

    /** Builds the advanced-search query: text plus media type, collection, creator and years. */
    fun queryFor(text: String, filters: ArchiveFilters): String {
        val parts = mutableListOf<String>()
        parts += when (filters.kind) {
            "music" -> "mediatype:(audio)"
            "live" -> "(mediatype:(etree) OR collection:(etree))"
            "audiobooks" -> "(collection:(librivoxaudio) OR collection:(audio_bookspoetry) OR collection:(bookspoetry))"
            "radio" -> "(collection:(oldtimeradio) OR collection:(radioprograms) OR collection:(radioshows))"
            else -> "(mediatype:(audio) OR mediatype:(etree))"
        }
        if (text.isNotBlank()) {
            val value = escape(text)
            parts += "(title:($value) OR creator:($value) OR subject:($value))"
        }
        if (filters.collection.isNotBlank()) {
            parts += "collection:(${escape(filters.collection)})"
        }
        if (filters.creator.isNotBlank()) {
            parts += "creator:(${escape(filters.creator)})"
        }
        val from = filters.yearFrom.filter(Char::isDigit).take(4)
        val to = filters.yearTo.filter(Char::isDigit).take(4)
        when {
            from.isNotBlank() && to.isNotBlank() -> parts += "year:[$from TO $to]"
            from.isNotBlank() -> parts += "year:[$from TO 2100]"
            to.isNotBlank() -> parts += "year:[1000 TO $to]"
        }
        return parts.joinToString(" AND ")
    }

    /**
     * Every distinct creator found for an artist-name query. A quoted creator phrase misses
     * partial names ("beatl") and single-word prefixes, so a wildcard clause is OR'ed in and the
     * survivors are ordered by how close the creator name is to what was typed.
     */
    suspend fun artistNames(query: String): List<Pair<String, String?>> {
        val clean = escape(query)
        val prefix = if (clean.length >= 3 && !clean.contains(' ')) " OR creator:($clean*)" else ""
        val items = search("mediatype:(audio) AND (creator:(\"$clean\")$prefix)", rows = 40, sort = "downloads desc")
        val names = items.groupBy { it.creator }
            .map { (creator, list) -> creator to list.firstOrNull()?.art }
            .filter { it.first.isNotBlank() && !it.first.equals("Internet Archive", true) }
        // "DUKE ELLINGTON", "duke ellington" and "Duke Ellington" are one artist.
        return dedupeArtists(names)
            .sortedByDescending { (creator, _) -> SearchRank.nameScore(creator, query) }
            .take(12)
    }

    // ---------------------------------------------------------------- item detail

    suspend fun detail(id: String): ReleaseDetail {
        cache.get(id)?.let { return it }
        val root = getJson("https://archive.org/metadata/${Uri.encode(id)}").asObject()
            ?: throw IOException("Item not found")
        val metadata = root["metadata"]?.asObject()
        val files = root["files"]?.asArray()
        if (metadata == null && files == null) throw IOException("This item has no playable audio")

        val identifier = metadata?.str("identifier") ?: id
        val collections = metadata?.str("collection").orEmpty().lowercase()
        val kind = when {
            collections.contains("librivox") || collections.contains("bookspoetry") ||
                collections.contains("audiobook") -> Kinds.AUDIOBOOK
            collections.contains("oldtimeradio") || collections.contains("radioprograms") ||
                collections.contains("radioshows") -> Kinds.PODCAST
            else -> Kinds.MUSIC
        }

        val title = Metadata.album(cleanText(metadata?.str("title") ?: identifier))
        val creator = Metadata.artist(metadata?.str("creator") ?: "Internet Archive")
        val art = artUrl(identifier)
        val subjects = metadata?.str("subject")
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.take(12)
            .orEmpty()
        val year = Metadata.year(metadata?.str("year") ?: metadata?.str("date"))

        val variants = linkedMapOf<String, MutableList<AudioFile>>()
        val videos = HashMap<String, String>()
        val titles = HashMap<String, String>()
        val numbers = HashMap<String, Int>()
        val lengths = HashMap<String, Long>()
        var added = 0

        files?.forEach { element ->
            val file = element.asObject() ?: return@forEach
            val name = file.str("name") ?: return@forEach
            val format = file.str("format") ?: return@forEach
            // Archive audio items carry a short `<file>-itemvideo.mp4` derivative beside the
            // audio. Pair it with the stem now so the player never has to search for it.
            VIDEO_SUFFIXES.firstOrNull { name.lowercase().endsWith(it) }?.let { suffix ->
                val stem = name.dropLast(suffix.length).trim()
                if (stem.isNotBlank()) {
                    val url = fileUrl(identifier, name)
                    videos.putIfAbsent(stem, url)
                    videos.putIfAbsent(stemOf(stem), url)
                }
            }
            if (!isAudio(format, name)) return@forEach
            val stem = stemOf(name)
            if (stem.isBlank()) return@forEach
            if (added++ > 900) return@forEach
            val entry = AudioFile(name = name, format = format, size = file.str("size")?.toLongOrNull() ?: 0L)
            variants.getOrPut(stem) { mutableListOf() }.add(entry)
            file.str("title")?.takeIf { it.isNotBlank() }?.let { titles.putIfAbsent(stem, cleanText(it)) }
            file.str("track")?.let { raw ->
                raw.substringBefore('/').trim().toIntOrNull()?.let { numbers.putIfAbsent(stem, it) }
            }
            file.str("length")?.let { raw -> parseLength(raw)?.let { lengths.putIfAbsent(stem, it) } }
        }

        var index = 0
        val tracks = dedupeTracks(variants.keys.map { stem ->
            index += 1
            val best = pickVariant(variants[stem].orEmpty(), "balanced")
            Track(
                id = "$identifier/$stem",
                title = Metadata.title(titles[stem] ?: prettyName(stem)),
                artist = creator,
                album = title,
                releaseId = identifier,
                stem = stem,
                art = art,
                durationMs = lengths[stem] ?: 0L,
                trackNo = numbers[stem] ?: leadingNumber(stem) ?: index,
                year = year,
                genre = subjects.firstOrNull(),
                kind = kind,
            )
        }.sortedWith(compareBy({ if (it.trackNo > 0) 0 else 1 }, { it.trackNo }, { it.title.lowercase() })))

        val release = Release(
            id = identifier,
            title = title,
            creator = creator,
            year = year,
            art = art,
            description = cleanText(metadata?.str("description") ?: ""),
            kind = kind,
            trackCount = tracks.size,
            added = metadata?.str("publicdate") ?: metadata?.str("date"),
        )
        val detail = ReleaseDetail(
            release = release,
            tracks = tracks,
            subjects = subjects,
            variants = variants,
            videos = videos,
            license = metadata?.str("licenseurl"),
        )
        cache.put(identifier, detail)
        return detail
    }

    fun cached(id: String): ReleaseDetail? = cache.get(id)

    fun forget(id: String) {
        cache.remove(id)
    }

    // ---------------------------------------------------------------- streaming

    suspend fun stream(track: Track, quality: String, localPath: String? = null): StreamRef? {
        if (!track.playable) return null
        track.localUri?.let { return StreamRef(it, mimeOf(track.stem), "on device") }
        if (localPath != null) {
            return StreamRef(localPath, mimeOf(localPath), "downloaded")
        }
        val item = runCatching { detail(track.releaseId) }.getOrNull() ?: return null
        val files = item.variants[track.stem] ?: return null
        val file = pickVariant(files, quality) ?: return null
        return StreamRef(
            url = fileUrl(track.releaseId, file.name),
            mimeType = mimeOf(file.name),
            format = file.format,
            sizeBytes = file.size,
        )
    }

    /**
     * Resolves a whole queue, fetching each item's file list once. Downloaded tracks are
     * resolved from disk without touching the network, so offline albums start instantly
     * even with no connection at all.
     */
    suspend fun resolve(
        tracks: List<Track>,
        quality: String,
        localOnly: Boolean = false,
        localPath: (String) -> String?,
    ): List<PlayableTrack> = coroutineScope {
        val playable = tracks.filter { it.playable }
        val localUris = playable.associate { it.id to localPath(it.id) }
        // Offline mode never asks archive.org a question: the queue is built purely from disk.
        if (localOnly) {
            return@coroutineScope playable.mapNotNull { track ->
                track.localUri?.let { return@mapNotNull PlayableTrack(track, it, mimeOf(track.stem)) }
                localUris[track.id]?.let { return@mapNotNull PlayableTrack(track, it, mimeOf(it)) }
                null
            }
        }
        val byItem = playable.filter { localUris[it.id] == null }.groupBy { it.releaseId }
        val gate = Semaphore(6)
        val items = byItem.keys.map { id ->
            async { id to gate.withPermit { runCatching { detail(id) }.getOrNull() } }
        }.awaitAll().toMap()
        playable.mapNotNull { track ->
            track.localUri?.let { return@mapNotNull PlayableTrack(track, it, mimeOf(track.stem)) }
            localUris[track.id]?.let { return@mapNotNull PlayableTrack(track, it, mimeOf(it)) }
            val item = items[track.releaseId] ?: return@mapNotNull null
            val file = pickVariant(item.variants[track.stem].orEmpty(), quality) ?: return@mapNotNull null
            PlayableTrack(track, fileUrl(track.releaseId, file.name), mimeOf(file.name))
        }
    }

    suspend fun bestVariant(track: Track, quality: String): Pair<StreamRef, String>? {
        val item = runCatching { detail(track.releaseId) }.getOrNull() ?: return null
        val file = pickVariant(item.variants[track.stem].orEmpty(), quality) ?: return null
        return StreamRef(fileUrl(track.releaseId, file.name), mimeOf(file.name), file.format, file.size) to file.name
    }

    fun fileUrl(identifier: String, name: String): String {
        // Encode each path segment separately: some Archive files live in sub-folders and
        // encoding the slash made those streams 404.
        val item = identifier.split('/').joinToString("/") { Uri.encode(it) }
        val file = name.split('/').joinToString("/") { Uri.encode(it) }
        return "https://archive.org/download/$item/$file"
    }

    fun artUrl(identifier: String): String = "https://archive.org/services/img/$identifier"

    fun detailsUrl(identifier: String): String = "https://archive.org/details/$identifier"

    /**
     * Pulls an Archive identifier out of anything a listener might paste: a details page, a
     * download link, a bare path, or a link with a query, fragment or extra path segments.
     */
    fun identifierFromUrl(raw: String): String? {
        val text = raw.trim()
        if (text.length < 8) return null
        val lower = text.lowercase()
        val marker = when {
            "/details/" in lower -> "/details/"
            "/download/" in lower -> "/download/"
            else -> return null
        }
        val id = text.substringAfter(marker, "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .trim()
        if (id.isBlank() || id.length > 120) return null
        // Archive identifiers are letters, digits, dots, dashes and underscores only.
        if (!id.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) return null
        return id
    }

    /**
     * One recording for a title/creator pair: a single search and one metadata lookup.
     * Used by the Spotify import, where hundreds of matches must stay cheap.
     */
    suspend fun findTrack(artist: String, title: String): Track? {
        if (title.isBlank()) return null
        val clean = escape(title)
        val query = buildString {
            append("mediatype:(audio)")
            if (artist.isNotBlank()) append(" AND creator:(\"").append(escape(artist)).append("\")")
            append(" AND (title:(\"").append(clean).append("\") OR subject:(\"").append(clean).append("\"))")
        }
        val items = runCatching { search(query, rows = 3, sort = "downloads desc") }
            .getOrDefault(emptyList())
        val candidates = items.ifEmpty {
            runCatching { search("mediatype:(audio) AND (\"$clean\")", rows = 3) }
                .getOrDefault(emptyList())
        }
        val wanted = titleKey(title)
        for (item in candidates.take(2)) {
            val detail = runCatching { detail(item.id) }.getOrNull() ?: continue
            val hit = detail.tracks.firstOrNull { titleKey(it.title).contains(wanted, true) }
                ?: detail.tracks.firstOrNull()
            if (hit != null) return hit
        }
        return null
    }

    // ---------------------------------------------------------------- video

    /**
     * The muted backdrop for a recording: the Archive's own `<audio file name>-itemvideo.mp4`
     * sibling in the same item, and nothing else. It sits next to the audio, so it is the exact
     * upload rather than a lookalike concert film. An empty string caches a miss.
     */
    private val videoMemo = LruCache<String, String>(64)

    suspend fun videoUrl(track: Track): String? = coroutineScope {
        if (track.releaseId.isBlank() || track.stem.isBlank()) return@coroutineScope null
        videoMemo.get(track.id)?.let { return@coroutineScope it.ifBlank { null } }
        val item = runCatching { detail(track.releaseId) }.getOrNull()
        val stems = listOf(track.stem, stemOf(track.stem)).distinct()
        val found = stems.firstNotNullOfOrNull { stem -> item?.videos?.get(stem) }
        videoMemo.put(track.id, found.orEmpty())
        found
    }

    // ---------------------------------------------------------------- radio

    /**
     * Infinite-radio seed: shared subjects first, then the same act, then a local rerank so a
     * quiet archival neighbour cannot outrank a real genre match. The player prepends tracks the
     * listener already owns, so radio starts from their own library.
     */
    suspend fun radio(seed: Track, limit: Int = 12): List<Track> = coroutineScope {
        val item = runCatching { detail(seed.releaseId) }.getOrNull()
        val subjects = (item?.subjects.orEmpty() + listOfNotNull(seed.genre))
            .filter { it.length in 3..40 }
            .distinctBy { it.lowercase() }
            .take(2)
        val query = buildString {
            append("mediatype:(audio)")
            val clauses = mutableListOf<String>()
            subjects.forEach { clauses += "subject:(\"" + escape(it) + "\")" }
            if (seed.artist.isNotBlank()) clauses += "creator:(\"" + escape(seed.artist) + "\")"
            if (clauses.isNotEmpty()) append(" AND (").append(clauses.joinToString(" OR ")).append(")")
            append(" AND -identifier:(\"").append(escape(seed.releaseId)).append("\")")
        }
        val ids = search(query, rows = 10, sort = "downloads desc")
            .map { it.id }
            .filter { it != seed.releaseId }
        val gate = Semaphore(4)
        val details = ids.map { id ->
            async { gate.withPermit { runCatching { detail(id) }.getOrNull() } }
        }.awaitAll().filterNotNull()
        val candidates = dedupeTracks(details.flatMap { it.tracks.take(2) })
        val ranked = Recommend.similar(seed, candidates, limit)
        if (ranked.size >= limit) ranked
        else (ranked + candidates.shuffled()).distinctBy { it.id }.take(limit)
    }

    // ---------------------------------------------------------------- parsing helpers

    private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

    private fun JsonObject.str(key: String): String? {
        val value = this[key] ?: return null
        val raw = when (value) {
            is JsonPrimitive -> value.contentOrNull
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
            else -> null
        }?.trim()
        return if (raw.isNullOrBlank() || raw.equals("null", true)) null else raw
    }

    private fun JsonObject.toRelease(): Release? {
        val identifier = str("identifier") ?: return null
        val collections = str("collection").orEmpty().lowercase()
        val kind = when {
            collections.contains("librivox") || collections.contains("bookspoetry") ||
                collections.contains("audiobook") -> Kinds.AUDIOBOOK
            collections.contains("oldtimeradio") || collections.contains("radioprograms") -> Kinds.PODCAST
            else -> Kinds.MUSIC
        }
        val year = (str("year") ?: str("date")?.take(4))?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        return Release(
            id = identifier,
            title = cleanText(str("title") ?: identifier),
            creator = str("creator") ?: "Internet Archive",
            year = year,
            art = artUrl(identifier),
            description = cleanText(str("description").orEmpty()),
            kind = kind,
            downloads = str("downloads")?.toLongOrNull() ?: 0L,
            added = str("date"),
        )
    }

    /** The video sibling Archive generates for an audio item, named after the audio file. */
    private val VIDEO_SUFFIXES = listOf("-itemvideo.mp4", "-itemvideo.webm", "-itemvideo.ogv", "-itemvideo.mkv")

    private val AUDIO_FORMATS = setOf(
        "vbr mp3", "mp3", "64kbps mp3", "128kbps mp3", "flac", "24bit flac", "ogg vorbis",
        "aac", "m4a", "apple lossless", "wav", "wave", "aiff", "opus", "matroska",
    )

    private fun isAudio(format: String, name: String): Boolean {
        val lower = format.lowercase()
        if (lower in AUDIO_FORMATS) return true
        if (lower.contains("m3u") || lower.contains("zip")) return false
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in setOf("mp3", "ogg", "flac", "m4a", "aac", "wav", "opus", "aiff")
    }

    fun stemOf(name: String): String = name.substringBeforeLast('.')
        .removeSuffix("_64kb")
        .removeSuffix("_64Kbps")
        .removeSuffix("_128kb")
        .removeSuffix("-64kb")
        .removeSuffix("_vbr")

    fun prettyName(stem: String): String {
        var text = stem.replace('_', ' ').replace(Regex("\\s{2,}"), " ").trim()
        text = text.replace(Regex("^\\d{1,3}[\\s.\\-]+"), "")
        text = text.replace(Regex("[\\[\\]]"), "")
        return text.ifBlank { stem }
    }

    private fun leadingNumber(name: String): Int? =
        Regex("^(\\d{1,3})[\\s.\\-_]").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun streamable(files: List<AudioFile>): List<AudioFile> {
        val usable = files.filter { file ->
            val name = file.name.lowercase()
            !name.endsWith(".m3u") && !name.endsWith(".m3u8") && !name.endsWith(".zip") &&
                !name.endsWith(".torrent") && !name.endsWith(".xml") && !name.endsWith(".json")
        }
        val withBytes = usable.filter { it.size > 0 }
        return withBytes.ifEmpty { usable }
    }

    /** Variants ordered by the listener's quality preference, with MP3 kept as a safety net. */
    private fun orderVariants(files: List<AudioFile>, quality: String): List<AudioFile> {
        val usable = streamable(files)
        if (usable.isEmpty()) return emptyList()
        val order = when (quality) {
            "data", "64" -> listOf("64Kbps MP3", "VBR MP3", "MP3", "128Kbps MP3", "Ogg Vorbis", "Flac")
            "high", "flac" -> listOf("Flac", "24bit FLAC", "VBR MP3", "MP3", "128Kbps MP3", "Ogg Vorbis", "64Kbps MP3")
            "128" -> listOf("128Kbps MP3", "VBR MP3", "MP3", "64Kbps MP3", "Ogg Vorbis", "Flac")
            "vbr" -> listOf("VBR MP3", "MP3", "128Kbps MP3", "64Kbps MP3", "Ogg Vorbis", "Flac")
            "ogg" -> listOf("Ogg Vorbis", "VBR MP3", "MP3", "128Kbps MP3", "64Kbps MP3", "Flac")
            else -> listOf("VBR MP3", "MP3", "128Kbps MP3", "64Kbps MP3", "Ogg Vorbis", "Flac")
        }
        return usable.sortedBy { file ->
            val index = order.indexOfFirst { it.equals(file.format, true) }
            if (index < 0) order.size else index
        }
    }

    private fun pickVariant(files: List<AudioFile>, quality: String): AudioFile? =
        orderVariants(files, quality).firstOrNull()

    /**
     * Every URL worth trying for a track, best first. Playback falls back through this
     * list when a derivative is missing or refuses to stream.
     */
    suspend fun streamCandidates(track: Track, quality: String): List<StreamRef> {
        if (!track.playable) return emptyList()
        track.localUri?.let { return listOf(StreamRef(it, mimeOf(track.stem), "on device")) }
        val item = runCatching { detail(track.releaseId) }.getOrNull() ?: return emptyList()
        val variants = runCatching { item.variants[track.stem].orEmpty() }.getOrDefault(emptyList())
        val refs = orderVariants(variants, quality).map { file ->
            StreamRef(
                url = fileUrl(track.releaseId, file.name),
                mimeType = mimeOf(file.name),
                format = file.format,
                sizeBytes = file.size,
            )
        }
        if (refs.isEmpty() && track.stem.isNotBlank()) {
            // Last resort for tracks whose stem no longer lines up with the metadata list
            // (old playlists, items whose derivatives were renamed).
            val guess = if (track.stem.contains('.')) track.stem else "${track.stem}.mp3"
            return listOf(StreamRef(fileUrl(track.releaseId, guess), "audio/mpeg", "guessed"))
        }
        return refs.distinctBy { it.url }
    }

    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "flac" -> "audio/flac"
        "m4a", "mp4", "aac" -> "audio/mp4"
        "wav" -> "audio/wav"
        "opus" -> "audio/opus"
        "aiff", "aif" -> "audio/aiff"
        "wma" -> "audio/x-ms-wma"
        "ra", "rm" -> "audio/x-pn-realaudio"
        else -> ""
    }

    fun parseLength(raw: String): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if (value.contains(':')) {
            var total = 0L
            value.split(':').forEach { part ->
                val number = part.toDoubleOrNull() ?: return null
                total = total * 60 + number.toLong()
            }
            return total * 1000
        }
        val seconds = value.toDoubleOrNull() ?: return null
        return (seconds * 1000).toLong()
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0) return "0:00"
        val total = ms / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }

    fun formatRuntime(ms: Long): String {
        val minutes = ms / 60000
        return when {
            minutes >= 60 -> "%d hr %d min".format(minutes / 60, minutes % 60)
            minutes > 0 -> "$minutes min"
            else -> "<1 min"
        }
    }

    private val TAGS = Regex("<[^>]*>")

    fun cleanText(text: String): String {
        if (text.isBlank()) return ""
        var value = text.replace(TAGS, " ")
            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&nbsp;", " ").replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\s*\\n\\s*"), "\n")
            .trim()
        if (value.length > 1200) value = value.take(1200).trimEnd() + "…"
        return value
    }

    private fun escape(text: String): String = text.replace("\"", " ").replace("(", " ").replace(")", " ").trim()
}
