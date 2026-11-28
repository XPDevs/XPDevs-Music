package app.spotless.mobile.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import kotlin.math.abs

/**
 * Everything the listener owns: likes, saved items, followed artists, playlists,
 * listening history and settings. Persisted as one JSON file in app storage.
 */
object Repo {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state

    private var file: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    fun init(context: Context) {
        if (file != null) return
        val target = File(context.applicationContext.filesDir, "library-v2.json")
        file = target
        val loaded = runCatching {
            if (target.exists()) json.decodeFromString<LibraryState>(target.readText()) else null
        }.getOrNull()
        if (loaded != null) _state.value = loaded
    }

    fun current(): LibraryState = _state.value

    fun settings(): Settings = _state.value.settings

    private fun update(block: (LibraryState) -> LibraryState) {
        _state.value = block(_state.value)
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(150)
            write()
        }
    }

    fun flush() {
        saveJob?.cancel()
        scope.launch { write() }
    }

    private fun write() {
        val target = file ?: return
        runCatching { target.writeText(json.encodeToString(LibraryState.serializer(), _state.value)) }
    }

    // ------------------------------------------------------------------ likes

    /**
     * One index per liked list, rebuilt only when that list changes: heart icons are redrawn
     * constantly, and normalising a title for every row on every scroll is wasted work.
     */
    private class LikedIndex(val liked: List<Track>, val ids: Set<String>, val keys: Set<String>)

    private var likedIndex: LikedIndex? = null

    private fun likeIndex(): LikedIndex {
        val liked = _state.value.liked
        likedIndex?.let { if (it.liked === liked) return it }
        val built = LikedIndex(
            liked = liked,
            ids = liked.mapTo(HashSet()) { it.id },
            keys = liked.mapTo(HashSet()) { dedupeTrackKey(it.title, it.artist) },
        )
        likedIndex = built
        return built
    }

    fun isLiked(trackId: String): Boolean = trackId in likeIndex().ids

    /** A different upload of a song already in Liked Songs counts as liked. */
    fun isLiked(track: Track): Boolean {
        val index = likeIndex()
        return track.id in index.ids || dedupeTrackKey(track.title, track.artist) in index.keys
    }

    fun toggleLike(track: Track) {
        val key = dedupeTrackKey(track.title, track.artist)
        update { state ->
            // Liking a second upload of a song that is already liked unlikes it instead of
            // filing a duplicate: one recording, one heart.
            val same = state.liked.firstOrNull {
                it.id == track.id || dedupeTrackKey(it.title, it.artist) == key
            }
            if (same != null) state.copy(liked = state.liked.filterNot { it.id == same.id })
            else state.copy(liked = listOf(track) + state.liked)
        }
    }

    fun likeAll(tracks: List<Track>) {
        update { state ->
            val ids = state.liked.mapTo(HashSet()) { it.id }
            val keys = state.liked.mapTo(HashSet()) { dedupeTrackKey(it.title, it.artist) }
            val fresh = tracks.filter { track ->
                track.id !in ids && dedupeTrackKey(track.title, track.artist) !in keys
            }
            state.copy(liked = fresh + state.liked)
        }
    }

    /**
     * True when a track credit belongs on this act's page. Exact keys match, and an ensemble
     * name ("Duke Ellington & His Orchestra") stays with the act it is named after instead of
     * becoming a second, half-empty artist page with the same liked songs.
     */
    private fun sameActCredit(trackArtist: String, key: String): Boolean {
        val trackKey = artistKey(trackArtist)
        if (trackKey == key) return true
        if (key.isBlank() || !trackKey.startsWith("$key ")) return false
        val tail = trackKey.removePrefix("$key ")
        return tail.startsWith("and his ") || tail.startsWith("and her ") ||
            tail == "orchestra" || tail.startsWith("orchestra ")
    }

    /** Liked songs credited to one act, with duplicate uploads folded into one row. */
    fun likedByArtist(name: String): List<Track> {
        val key = artistKey(name)
        return dedupeTracks(
            _state.value.liked.filter { sameActCredit(it.artist, key) },
        )
    }

    /** What deleting or moving this artist would touch; also used for the confirmation text. */
    fun artistFootprint(name: String): ArtistFootprint {
        val key = artistKey(name)
        if (key.isBlank()) return ArtistFootprint()
        val state = _state.value
        return ArtistFootprint(
            liked = state.liked.count { artistKey(it.artist) == key },
            albums = state.releases.count { artistKey(it.creator) == key },
            plays = state.history.count { artistKey(it.artist) == key },
            playlists = state.playlists.count { playlist ->
                playlist.tracks.any { artistKey(it.artist) == key }
            },
        )
    }

    /** Artists already in the library, offered as destinations when merging an artist. */
    fun artistChoices(exclude: String = ""): List<String> {
        val key = artistKey(exclude)
        val state = _state.value
        val names = buildList {
            addAll(state.artists.map { it.name })
            addAll(state.verified)
            addAll(state.liked.map { it.artist })
            addAll(state.releases.map { it.creator })
            addAll(state.history.map { it.artist })
        }
        return names
            .filter { it.isNotBlank() && !it.equals("Internet Archive", true) && artistKey(it) != key }
            .groupBy { artistKey(it) }
            .values
            .map { group -> group.first() }
            .sortedBy { it.lowercase() }
    }

    /**
     * Re-credits everything the library holds for [source] to [destination]: liked songs, saved
     * albums, playlist entries, recently played rows and play history. The source artist is then
     * dropped, and a follow or verification moves across. Nothing is deleted.
     */
    fun moveArtist(source: String, destination: String): ArtistFootprint? {
        val from = artistKey(source)
        val to = destination.trim()
        if (from.isBlank() || to.isBlank() || artistKey(to) == from) return null
        val moved = artistFootprint(source)
        update { state ->
            state.copy(
                liked = dedupeTracks(
                    state.liked.map { if (artistKey(it.artist) == from) it.copy(artist = to) else it },
                ),
                releases = dedupeReleases(
                    state.releases.map { if (artistKey(it.creator) == from) it.copy(creator = to) else it },
                ),
                playlists = state.playlists.map { playlist ->
                    playlist.copy(
                        tracks = dedupeTracks(
                            playlist.tracks.map {
                                if (artistKey(it.artist) == from) it.copy(artist = to) else it
                            },
                        ),
                    )
                },
                recent = state.recent.map { if (artistKey(it.artist) == from) it.copy(artist = to) else it },
                history = state.history.map { if (artistKey(it.artist) == from) it.copy(artist = to) else it },
                artists = run {
                    val sourceFollow = state.artists.firstOrNull { sameArtist(it.name, source) }
                    if (sourceFollow == null) state.artists
                    else {
                        val targetFollow = state.artists.firstOrNull { sameArtist(it.name, to) }
                        val rest = state.artists.filterNot {
                            sameArtist(it.name, source) || sameArtist(it.name, to)
                        }
                        listOf(
                            ArtistFollow(
                                name = to,
                                art = targetFollow?.art ?: sourceFollow.art,
                                since = targetFollow?.since ?: sourceFollow.since,
                            ),
                        ) + rest
                    }
                },
                verified = run {
                    val wasVerified = state.verified.any { sameArtist(it, source) }
                    val rest = state.verified.filterNot { sameArtist(it, source) }
                    if (wasVerified) (rest + to).distinctBy { artistKey(it) } else rest
                },
                artistBanners = run {
                    val oldKey = source.trim().lowercase()
                    val banner = state.artistBanners[oldKey]
                    val rest = state.artistBanners - oldKey
                    if (banner == null) rest else rest + (to.trim().lowercase() to banner)
                },
                // Remember the merge so the old name cannot come back from a fresh search.
                // Anything that used to point at the source now points at the destination.
                artistMerges = run {
                    val remapped = state.artistMerges
                        .filterKeys { it != artistKey(to) }
                        .mapValues { (_, value) -> if (artistKey(value) == from) to else value }
                    remapped + (from to to)
                },
            )
        }
        return moved
    }

    /**
     * Removes this artist from the library: liked songs, saved albums, playlist entries, recent
     * rows, play history, the follow and any verification. Downloads stay on the phone.
     */
    fun deleteArtist(name: String): ArtistFootprint {
        val key = artistKey(name)
        val gone = artistFootprint(name)
        if (key.isBlank()) return gone
        update { state ->
            state.copy(
                liked = state.liked.filterNot { artistKey(it.artist) == key },
                releases = state.releases.filterNot { artistKey(it.creator) == key },
                playlists = state.playlists.map { playlist ->
                    playlist.copy(tracks = playlist.tracks.filterNot { artistKey(it.artist) == key })
                },
                recent = state.recent.filterNot { artistKey(it.artist) == key },
                history = state.history.filterNot { artistKey(it.artist) == key },
                artists = state.artists.filterNot { sameArtist(it.name, name) },
                verified = state.verified.filterNot { sameArtist(it, name) },
                artistBanners = state.artistBanners - name.trim().lowercase(),
                artistMerges = state.artistMerges + (key to ""),
            )
        }
        return gone
    }

    // ------------------------------------------------------------------ saved items

    fun isSaved(releaseId: String): Boolean = _state.value.releases.any { it.id == releaseId }

    /** True when the library already holds this album, including a re-upload under another id. */
    fun holdsRelease(release: Release): Boolean {
        val key = dedupeReleaseKey(release.title, release.creator, release.kind)
        return _state.value.releases.any {
            it.id == release.id || dedupeReleaseKey(it.title, it.creator, it.kind) == key
        }
    }

    fun toggleSave(release: Release) {
        update { state ->
            val key = dedupeReleaseKey(release.title, release.creator, release.kind)
            val existing = state.releases.firstOrNull {
                it.id == release.id || dedupeReleaseKey(it.title, it.creator, it.kind) == key
            }
            // Saving a second upload of an album already in the library removes it instead of
            // filing a duplicate: one album, one entry.
            if (existing != null) state.copy(releases = state.releases.filterNot { it.id == existing.id })
            else state.copy(releases = listOf(release) + state.releases)
        }
    }

    fun saveRelease(release: Release) {
        if (holdsRelease(release)) return
        update { it.copy(releases = listOf(release) + it.releases) }
    }

    // ------------------------------------------------------------------ artists

    /** "The Beatles", "Beatles" and "the beatles" are one act everywhere in the library. */
    private fun sameArtist(a: String, b: String): Boolean {
        val left = artistKey(a)
        return left.isNotBlank() && left == artistKey(b)
    }

    fun isFollowing(name: String): Boolean =
        _state.value.artists.any { sameArtist(it.name, name) }

    fun followArtist(name: String, art: String?) {
        if (name.isBlank() || isFollowing(name)) return
        update { it.copy(artists = listOf(ArtistFollow(name = name, art = art)) + it.artists) }
    }

    /** Backfills a missing profile picture on an existing follow. */
    fun setArtistArt(name: String, art: String?) {
        if (art.isNullOrBlank()) return
        val current = _state.value.artists.firstOrNull { sameArtist(it.name, name) } ?: return
        if (current.art == art) return
        update { state ->
            state.copy(artists = state.artists.map { if (sameArtist(it.name, name)) it.copy(art = art) else it })
        }
    }

    fun unfollowArtist(name: String) {
        update { state -> state.copy(artists = state.artists.filterNot { sameArtist(it.name, name) }) }
    }

    fun toggleFollow(name: String, art: String?) {
        if (isFollowing(name)) unfollowArtist(name) else followArtist(name, art)
    }

    // ------------------------------------------------------------------ verified artists

    fun isVerified(name: String): Boolean = _state.value.verified.any { sameArtist(it, name) }

    fun verifiedArtists(): List<String> = _state.value.verified

    fun addVerified(name: String) {
        val clean = name.trim()
        if (clean.isBlank() || isVerified(clean)) return
        update { state -> state.copy(verified = (state.verified + clean).sortedBy { it.lowercase() }) }
    }

    fun removeVerified(name: String) {
        update { state -> state.copy(verified = state.verified.filterNot { sameArtist(it, name) }) }
    }

    fun toggleVerified(name: String) {
        if (isVerified(name)) removeVerified(name) else addVerified(name)
    }

    // ------------------------------------------------------------------ artist backgrounds

    /** The background the listener pasted for this artist page, if any. Local only. */
    fun artistBanner(name: String): String? =
        _state.value.artistBanners[name.trim().lowercase()]?.takeIf { it.isNotBlank() }

    fun setArtistBanner(name: String, url: String?) {
        val key = name.trim().lowercase()
        if (key.isBlank()) return
        update { state ->
            state.copy(
                artistBanners = if (url.isNullOrBlank()) state.artistBanners - key
                else state.artistBanners + (key to url.trim()),
            )
        }
    }

    // ------------------------------------------------------------------ playlists

    fun playlist(id: String): Playlist? = _state.value.playlists.firstOrNull { it.id == id }

    fun createPlaylist(name: String, tracks: List<Track> = emptyList(), folder: String = ""): Playlist {
        val playlist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "New playlist" },
            tracks = tracks,
            folder = folder.trim(),
        )
        update { it.copy(playlists = listOf(playlist) + it.playlists) }
        return playlist
    }

    fun createSmartPlaylist(name: String, rule: SmartRule): Playlist {
        val playlist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Smart playlist" },
            smart = rule,
        )
        update { it.copy(playlists = listOf(playlist) + it.playlists) }
        return playlist
    }

    /**
     * Resolves a smart playlist against the current library. Local only: liked songs, recent
     * plays and downloads, so the rules keep working offline and never cost a request.
     */
    fun smartTracks(rule: SmartRule): List<Track> {
        val state = _state.value
        // Library screens ask for the same rules on every recomposition (grid cards, list rows,
        // Home shortcuts). Resolving a rule walks the whole local pool, so the answer is memoised
        // until the library or the download list actually changes.
        val downloads = Downloads.entries.value.size
        smartMemo?.let { memo ->
            if (memo.state === state && memo.rule == rule && memo.downloads == downloads) return memo.tracks
        }
        val likedIds = state.liked.map { it.id }.toHashSet()
        val matched = Recommend.localPool(state).asSequence()
            .filter { track ->
                if (rule.likedOnly && track.id !in likedIds) return@filter false
                if (rule.downloadedOnly && !Downloads.isDownloaded(track.id)) return@filter false
                if (rule.genre.isNotBlank() &&
                    !matchesQuery(rule.genre, track.genre, track.album, track.title)
                ) return@filter false
                if (rule.artist.isNotBlank() && !matchesQuery(rule.artist, track.artist)) return@filter false
                if (rule.decade.isNotBlank() && !track.year.orEmpty().startsWith(rule.decade.take(3))) {
                    return@filter false
                }
                if (rule.text.isNotBlank() &&
                    !matchesQuery(rule.text, track.title, track.artist, track.album, track.genre)
                ) return@filter false
                true
            }
            .toList()
        val sorted = when (rule.sort) {
            "title" -> matched.sortedBy { it.title.lowercase() }
            "artist" -> matched.sortedBy { it.artist.lowercase() }
            "shuffle" -> matched.shuffled()
            else -> matched
        }
        val result = sorted.take(rule.limit.coerceIn(5, 200))
        smartMemo = SmartMemo(state, rule, downloads, result)
        return result
    }

    private class SmartMemo(
        val state: LibraryState,
        val rule: SmartRule,
        val downloads: Int,
        val tracks: List<Track>,
    )

    private var smartMemo: SmartMemo? = null

    /**
     * The rows a playlist actually plays: a smart playlist stores rules, not tracks, so reading
     * `playlist.tracks` gave it an empty cover and "0 songs" everywhere it was listed.
     */
    fun playlistTracks(playlist: Playlist): List<Track> =
        playlist.smart?.let { smartTracks(it) } ?: playlist.tracks

    fun playlistCover(playlist: Playlist): String? =
        playlistTracks(playlist).firstOrNull()?.art ?: playlist.cover

    // ------------------------------------------------------------------ playlist folders

    fun setPlaylistFolder(id: String, folder: String) {
        val clean = folder.trim().take(40)
        update { state ->
            state.copy(playlists = state.playlists.map {
                if (it.id == id) it.copy(folder = clean, updated = System.currentTimeMillis()) else it
            })
        }
    }

    fun playlistFolders(): List<String> =
        _state.value.playlists.map { it.folder }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }

    fun renamePlaylist(id: String, name: String, description: String) {
        update { state ->
            state.copy(playlists = state.playlists.map {
                if (it.id == id) it.copy(name = name.ifBlank { it.name }, description = description, updated = System.currentTimeMillis())
                else it
            })
        }
    }

    fun deletePlaylist(id: String) {
        update { it.copy(playlists = it.playlists.filterNot { playlist -> playlist.id == id }) }
    }

    fun duplicatePlaylist(id: String) {
        val source = playlist(id) ?: return
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = "${source.name} copy",
            pinned = false,
            updated = System.currentTimeMillis(),
        )
        update { it.copy(playlists = listOf(copy) + it.playlists) }
    }

    fun addToPlaylist(id: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        update { state ->
            state.copy(playlists = state.playlists.map { list ->
                if (list.id != id) list else {
                    // The same song can arrive from a re-upload with a new id; the recording key
                    // keeps one row per song instead of stacking copies of it.
                    val ids = list.tracks.mapTo(HashSet()) { it.id }
                    val keys = list.tracks.mapTo(HashSet()) { dedupeTrackKey(it.title, it.artist) }
                    val fresh = tracks.filter { track ->
                        track.id !in ids && dedupeTrackKey(track.title, track.artist) !in keys
                    }
                    list.copy(
                        tracks = list.tracks + fresh,
                        updated = System.currentTimeMillis(),
                    )
                }
            })
        }
    }

    fun removeFromPlaylist(id: String, trackId: String) {
        update { state ->
            state.copy(playlists = state.playlists.map { list ->
                if (list.id != id) list else list.copy(
                    tracks = list.tracks.filterNot { it.id == trackId },
                    updated = System.currentTimeMillis(),
                )
            })
        }
    }

    fun moveInPlaylist(id: String, from: Int, to: Int) {
        update { state ->
            state.copy(playlists = state.playlists.map { list ->
                if (list.id != id || from !in list.tracks.indices || to !in list.tracks.indices) list
                else {
                    val mutable = list.tracks.toMutableList()
                    val item = mutable.removeAt(from)
                    mutable.add(to, item)
                    list.copy(tracks = mutable, updated = System.currentTimeMillis())
                }
            })
        }
    }

    fun togglePin(id: String) {
        update { state ->
            state.copy(playlists = state.playlists.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
        }
    }

    fun exportPlaylist(id: String): String? {
        val playlist = playlist(id) ?: return null
        val payload = SharedPlaylist(playlist.name, playlist.description, playlist.tracks)
        val text = json.encodeToString(SharedPlaylist.serializer(), payload)
        return "SPOTLESS1:" + Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP)
    }

    fun importPlaylist(code: String): Playlist? {
        val trimmed = code.trim()
        if (!trimmed.startsWith("SPOTLESS1:")) return null
        val raw = runCatching {
            Base64.decode(trimmed.removePrefix("SPOTLESS1:"), Base64.DEFAULT).toString(Charsets.UTF_8)
        }.getOrNull() ?: return null
        val shared = runCatching { json.decodeFromString<SharedPlaylist>(raw) }.getOrNull() ?: return null
        if (shared.tracks.isEmpty()) return null
        return createPlaylist(shared.name, shared.tracks).also {
            if (shared.description.isNotBlank()) renamePlaylist(it.id, shared.name, shared.description)
        }
    }

    // ------------------------------------------------------------------ history

    fun recordPlay(track: Track) {
        if (settings().privateSession) {
            update { it.copy(recent = (listOf(track) + it.recent.filterNot { r -> r.id == track.id }).take(50)) }
            return
        }
        val event = HistoryEvent(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            art = track.art,
            genre = track.genre,
            at = System.currentTimeMillis(),
            ms = track.durationMs,
            releaseId = track.releaseId,
            album = track.album,
            stem = track.stem,
        )
        val key = dedupeTrackKey(track.title, track.artist)
        update { state ->
            state.copy(
                recent = (
                    listOf(track) + state.recent.filterNot {
                        it.id == track.id || dedupeTrackKey(it.title, it.artist) == key
                    }
                    ).take(50),
                history = (listOf(event) + state.history).take(4000),
            )
        }
    }

    fun clearHistory() {
        update { it.copy(history = emptyList(), recent = emptyList()) }
    }

    /** Newest-first full play history, timestamps included. */
    fun history(): List<HistoryEvent> = _state.value.history.sortedByDescending { it.at }

    fun deleteHistoryEvent(at: Long, trackId: String) {
        update { state ->
            state.copy(history = state.history.filterNot { it.at == at && it.trackId == trackId })
        }
    }

    fun addSearch(query: String) {
        val value = query.trim()
        if (value.length < 2) return
        update { state ->
            state.copy(searches = (listOf(value) + state.searches.filterNot { it.equals(value, true) }).take(12))
        }
    }

    fun clearSearches() {
        update { it.copy(searches = emptyList()) }
    }

    /** Drops one recent search without clearing the rest. */
    fun removeSearch(term: String) {
        update { it.copy(searches = it.searches.filterNot { saved -> saved == term }) }
    }

    fun updateSettings(block: (Settings) -> Settings) {
        update { it.copy(settings = block(it.settings)) }
    }

    // ------------------------------------------------------------------ profile

    fun profile(): Profile = _state.value.profile

    fun updateProfile(block: (Profile) -> Profile) {
        update { it.copy(profile = block(it.profile)) }
    }

    // ------------------------------------------------------------------ session + bookmarks

    fun playbackSnapshot(): PlaybackSnapshot = _state.value.playback

    fun bookmark(releaseId: String): PlaybackBookmark? =
        _state.value.bookmarks.filter { it.releaseId == releaseId }
            .maxByOrNull { it.updated }

    /** Every saved position for one item: the rolling resume point plus named bookmarks. */
    fun bookmarksFor(releaseId: String): List<PlaybackBookmark> =
        _state.value.bookmarks.filter { it.releaseId == releaseId }
            .sortedWith(compareBy({ it.automatic }, { -it.updated }))

    /** One write for both the queue snapshot and the rolling long-form resume point. */
    fun saveProgress(snapshot: PlaybackSnapshot, bookmark: PlaybackBookmark?) {
        update { state ->
            val bookmarks = if (bookmark == null) state.bookmarks
            else {
                val rest = state.bookmarks.filterNot { it.id == bookmark.id }
                (listOf(bookmark) + rest).take(120)
            }
            state.copy(playback = snapshot, bookmarks = bookmarks)
        }
    }

    /** Saves a named position, so an audiobook can keep many places at once. */
    fun addBookmark(bookmark: PlaybackBookmark) {
        val stored = if (bookmark.id.isBlank()) bookmark.copy(id = UUID.randomUUID().toString()) else bookmark
        update { state ->
            state.copy(bookmarks = (listOf(stored) + state.bookmarks.filterNot { it.id == stored.id }).take(120))
        }
    }

    fun deleteBookmark(id: String) {
        update { state -> state.copy(bookmarks = state.bookmarks.filterNot { it.id == id }) }
    }

    /** Removes only the automatic resume point, leaving named bookmarks intact. */
    fun clearBookmark(releaseId: String) {
        if (_state.value.bookmarks.none { it.releaseId == releaseId && it.automatic }) return
        update { state ->
            state.copy(bookmarks = state.bookmarks.filterNot { it.releaseId == releaseId && it.automatic })
        }
    }

    // ------------------------------------------------------------------ backup / restore

    fun backupJson(): String = json.encodeToString(LibraryState.serializer(), _state.value)

    /** Timestamp of the newest automatic backup, for the Settings row. */
    private val _lastBackup = MutableStateFlow(0L)
    val lastBackup: StateFlow<Long> = _lastBackup

    /**
     * Daily local snapshot, so a reset, a bad merge or a lost phone costs at most a day.
     * Five snapshots are kept in app storage; nothing leaves the device.
     */
    fun autoBackupIfDue(context: Context) {
        if (!settings().autoBackup) return
        scope.launch(Dispatchers.IO) {
            val directory = File(context.applicationContext.filesDir, "backups")
            if (!directory.exists()) directory.mkdirs()
            val newest = directory.listFiles()?.maxByOrNull { it.lastModified() }
            _lastBackup.value = newest?.lastModified() ?: 0L
            val now = System.currentTimeMillis()
            if (newest != null && now - newest.lastModified() < 86_400_000L) return@launch
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now))
            val target = File(directory, "xpdevs_music_$stamp.json")
            runCatching { target.writeText(backupJson()) }
            _lastBackup.value = now
            directory.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        }
    }

    fun backupNow(context: Context) {
        scope.launch(Dispatchers.IO) {
            val directory = File(context.applicationContext.filesDir, "backups")
            if (!directory.exists()) directory.mkdirs()
            val now = System.currentTimeMillis()
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(java.util.Date(now))
            val target = File(directory, "xpdevs_music_$stamp.json")
            runCatching { target.writeText(backupJson()) }
            _lastBackup.value = now
            directory.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        }
    }

    /**
     * Reads a backup written by [backupJson]. Replace takes the backup as-is (minus the
     * first-run flag); merge unions the lists so nothing already on the phone is lost.
     * Returns the number of tracks in the restored library, or null if the file is not one.
     */
    fun restoreJson(text: String, merge: Boolean): Int? {
        val incoming = runCatching { json.decodeFromString<LibraryState>(text) }.getOrNull() ?: return null
        update { current ->
            if (!merge) {
                incoming.copy(settings = incoming.settings.copy(onboarded = true))
            } else {
                current.copy(
                    liked = (incoming.liked + current.liked).distinctBy { dedupeTrackKey(it.title, it.artist) },
                    releases = (incoming.releases + current.releases)
                        .distinctBy { dedupeReleaseKey(it.title, it.creator, it.kind) },
                    artists = (incoming.artists + current.artists).distinctBy { artistKey(it.name) },
                    verified = (incoming.verified + current.verified)
                        .filter { it.isNotBlank() }
                        .distinctBy { artistKey(it).ifBlank { it.trim().lowercase() } },
                    artistMerges = incoming.artistMerges + current.artistMerges,
                    artistBanners = current.artistBanners + incoming.artistBanners,
                    playlists = (incoming.playlists + current.playlists).distinctBy { it.id },
                    recent = (incoming.recent + current.recent).distinctBy { it.id }.take(50),
                    history = (incoming.history + current.history)
                        .distinctBy { it.at to it.trackId }
                        .sortedByDescending { it.at }
                        .take(4000),
                    bookmarks = (incoming.bookmarks + current.bookmarks).distinctBy { it.id },
                    searches = (incoming.searches + current.searches).distinct().take(12),
                )
            }
        }
        return _state.value.liked.size + _state.value.playlists.sumOf { it.tracks.size }
    }

    fun clearPlayback() {
        update { it.copy(playback = PlaybackSnapshot()) }
    }

    // ------------------------------------------------------------------ artist merges

    /**
     * Follows a merge chain (A -> B -> C) to the name that should be shown. Null means the
     * chain ends at a deleted artist, so the name should not appear at all.
     */
    private fun resolveArtistName(name: String): String? {
        val merges = _state.value.artistMerges
        if (merges.isEmpty()) return name
        var current = name
        var mapped = false
        repeat(6) {
            val next = merges[artistKey(current)] ?: return if (mapped) current else name
            mapped = true
            if (next.isBlank()) return null
            if (artistKey(next) == artistKey(current)) return current
            current = next
        }
        return current
    }

    /** The name a removed/merged artist should be shown as; unchanged when never touched. */
    fun canonicalArtistName(name: String): String = resolveArtistName(name) ?: name

    /** True when this artist was deleted, or merged into an artist that was deleted. */
    fun isHiddenArtist(name: String): Boolean =
        _state.value.artistMerges.containsKey(artistKey(name)) && resolveArtistName(name) == null

    // ------------------------------------------------------------------ custom covers

    /** A cover the listener picked for this song, or null when the Archive art is in use. */
    fun coverFor(trackId: String): String? =
        _state.value.covers[trackId]?.takeIf { it.isNotBlank() && File(it).exists() }

    fun setCover(trackId: String, path: String) {
        if (trackId.isBlank() || path.isBlank()) return
        update { it.copy(covers = it.covers + (trackId to path)) }
    }

    fun clearCover(trackId: String) {
        update { it.copy(covers = it.covers - trackId) }
    }

    // ------------------------------------------------------------------ duplicates

    /** Groups of the same song saved more than once in Liked Songs. */
    fun duplicateLikedGroups(): List<List<Track>> =
        _state.value.liked.groupBy { dedupeTrackKey(it.title, it.artist) }
            .values.filter { it.size > 1 }

    /** Number of extra copies of a song sitting inside playlists. */
    fun duplicatePlaylistTracks(): Int = _state.value.playlists.sumOf { playlist ->
        playlist.tracks.size - playlist.tracks.distinctBy { dedupeTrackKey(it.title, it.artist) }.size
    }

    /** Keeps the first copy of each song in Liked Songs; returns how many were removed. */
    fun dedupeLiked(): Int {
        val liked = _state.value.liked
        val kept = liked.distinctBy { dedupeTrackKey(it.title, it.artist) }
        if (kept.size == liked.size) return 0
        update { it.copy(liked = kept) }
        return liked.size - kept.size
    }

    /** Groups of the same album saved more than once, including re-uploads under other ids. */
    fun duplicateSavedReleaseGroups(): List<List<Release>> =
        _state.value.releases
            .groupBy { dedupeReleaseKey(it.title, it.creator, it.kind) }
            .values.filter { it.size > 1 }

    /** Keeps the first copy of each album in the library; returns how many were removed. */
    fun dedupeSavedReleases(): Int {
        val releases = _state.value.releases
        val kept = releases.distinctBy { dedupeReleaseKey(it.title, it.creator, it.kind) }
        if (kept.size == releases.size) return 0
        update { it.copy(releases = kept) }
        return releases.size - kept.size
    }

    /** Followed artists that only differ by spelling: "The Beatles" beside "Beatles". */
    fun duplicateFollowedArtistGroups(): List<List<ArtistFollow>> =
        _state.value.artists
            .filter { artistKey(it.name).isNotBlank() }
            .groupBy { artistKey(it.name) }
            .values.filter { it.size > 1 }

    fun dedupeFollowedArtists(): Int {
        val artists = _state.value.artists
        val kept = artists.distinctBy { artistKey(it.name) }
        if (kept.size == artists.size) return 0
        update { it.copy(artists = kept) }
        return artists.size - kept.size
    }

    /** Drops second copies inside every playlist, keeping the original order. */
    fun dedupePlaylists(): Int {
        var removed = 0
        update { state ->
            state.copy(playlists = state.playlists.map { playlist ->
                val kept = playlist.tracks.distinctBy { dedupeTrackKey(it.title, it.artist) }
                removed += playlist.tracks.size - kept.size
                if (kept.size == playlist.tracks.size) playlist
                else playlist.copy(tracks = kept, updated = System.currentTimeMillis())
            })
        }
        return removed
    }

    /**
     * Full reset: drops the library file and every preference, so the next launch starts at
     * onboarding exactly like a fresh install. Downloads are cleared by the caller, since their
     * files live outside this JSON.
     */
    fun resetAll() {
        saveJob?.cancel()
        likedIndex = null
        smartMemo = null
        _state.value = LibraryState()
        file?.let { target -> runCatching { target.delete() } }
        write()
    }

    // ------------------------------------------------------------------ local phone music

    /**
     * Replaces the generated "On this device" playlist with a fresh scan of the phone.
     * It is an ordinary playlist so tracks can still be added or removed afterwards.
     */
    fun saveLocalPlaylist(name: String, tracks: List<Track>) {
        val now = System.currentTimeMillis()
        val existing = _state.value.playlists.firstOrNull { it.id == LOCAL_PLAYLIST_ID }
        update { state ->
            val playlist = Playlist(
                id = LOCAL_PLAYLIST_ID,
                name = name,
                description = "Audio files imported from this phone. Scan again any time from Settings.",
                tracks = tracks,
                created = existing?.created ?: now,
                updated = now,
            )
            state.copy(playlists = listOf(playlist) + state.playlists.filterNot { it.id == LOCAL_PLAYLIST_ID })
        }
    }

    fun localPlaylist(): Playlist? = _state.value.playlists.firstOrNull { it.id == LOCAL_PLAYLIST_ID }

    const val LOCAL_PLAYLIST_ID = "local-device"

    // ------------------------------------------------------------------ stats

    fun playCounts(): Map<String, Int> = _state.value.history.groupingBy { it.trackId }.eachCount()

    fun topTracks(limit: Int = 10): List<Pair<String, Int>> =
        playCounts().entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }

    fun topArtists(limit: Int = 10): List<Pair<String, Int>> =
        _state.value.history.groupingBy { it.artist.ifBlank { "Unknown" } }
            .eachCount().entries.sortedByDescending { it.value }.take(limit)
            .map { it.key to it.value }

    fun topGenres(limit: Int = 6): List<Pair<String, Int>> =
        _state.value.history.filter { !it.genre.isNullOrBlank() }
            .groupingBy { it.genre!!.lowercase().replaceFirstChar { c -> c.uppercase() } }
            .eachCount().entries.sortedByDescending { it.value }.take(limit)
            .map { it.key to it.value }

    fun totalMinutes(): Long {
        val history = _state.value.history
        if (history.isEmpty()) return 0
        val known = playCounts()
        val durations = history.groupBy { it.trackId }.mapValues { (_, events) ->
            events.first().ms.takeIf { it > 0 } ?: 180_000L
        }
        return known.entries.sumOf { (id, count) -> (durations[id] ?: 180_000L) * count } / 60_000
    }

    fun minutesPerDay(days: Int = 7): List<Pair<String, Int>> {
        val now = System.currentTimeMillis()
        val start = now - days * 86_400_000L
        val buckets = LinkedHashMap<Long, Int>()
        for (day in 0 until days) {
            val dayStart = start + day * 86_400_000L
            buckets[dayStart] = 0
        }
        _state.value.history.filter { it.at >= start }.forEach { event ->
            val day = ((event.at - start) / 86_400_000L).toInt().coerceIn(0, days - 1)
            val key = start + day * 86_400_000L
            buckets[key] = (buckets[key] ?: 0) + ((event.ms.takeIf { it > 0 } ?: 180_000L) / 60_000).toInt().coerceAtLeast(1)
        }
        return buckets.map { (at, minutes) ->
            val label = java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(at))
            label to minutes
        }
    }

    fun hourHistogram(): List<Int> {
        val hours = IntArray(24)
        _state.value.history.forEach { event ->
            val calendar = java.util.Calendar.getInstance().apply { timeInMillis = event.at }
            hours[calendar.get(java.util.Calendar.HOUR_OF_DAY)] += 1
        }
        return hours.toList()
    }

    fun uniqueArtists(): Int = _state.value.history.map { it.artist }.filter { it.isNotBlank() }.distinct().size

    fun uniqueTracks(): Int = playCounts().size

    fun streakDays(): Int {
        val days = _state.value.history.map {
            val calendar = java.util.Calendar.getInstance().apply {
                timeInMillis = it.at
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            calendar.timeInMillis
        }.distinct().sortedDescending()
        if (days.isEmpty()) return 0
        var streak = 0
        var cursor = days.first()
        val today = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (abs(today - cursor) > 86_400_000L) return 0
        val set = days.toSet()
        while (set.contains(cursor)) {
            streak += 1
            cursor -= 86_400_000L
        }
        return streak
    }
}
