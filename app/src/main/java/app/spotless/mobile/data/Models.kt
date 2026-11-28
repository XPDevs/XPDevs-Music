package app.spotless.mobile.data

import kotlinx.serialization.Serializable

object Kinds {
    const val MUSIC = "MUSIC"
    const val AUDIOBOOK = "AUDIOBOOK"
    const val PODCAST = "PODCAST"
}

/** One playable audio file inside an Internet Archive item. */
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val releaseId: String,
    val stem: String,
    val art: String? = null,
    val durationMs: Long = 0L,
    val trackNo: Int = 0,
    val year: String? = null,
    val genre: String? = null,
    val kind: String = Kinds.MUSIC,
    /** content:// URI for audio that lives on the phone instead of archive.org. */
    val localUri: String? = null,
) {
    val playable: Boolean get() = localUri != null || (releaseId.isNotBlank() && stem.isNotBlank())
    val subtitle: String get() = artist.ifBlank { album }
}

/** An Internet Archive item: an album, a live set, an audiobook or a radio series. */
@Serializable
data class Release(
    val id: String,
    val title: String,
    val creator: String = "Internet Archive",
    val year: String? = null,
    val art: String? = null,
    val description: String? = null,
    val kind: String = Kinds.MUSIC,
    val trackCount: Int = 0,
    val downloads: Long = 0L,
    val added: String? = null,
) {
    val subtitle: String
        get() = buildList {
            if (creator.isNotBlank() && !creator.equals("Internet Archive", true)) add(creator)
            year?.let { add(it) }
            if (kind == Kinds.AUDIOBOOK) add("Audiobook") else if (kind == Kinds.PODCAST) add("Radio")
        }.joinToString(" • ").ifBlank { "Internet Archive" }
}

@Serializable
data class ArtistFollow(
    val name: String,
    val art: String? = null,
    val since: Long = System.currentTimeMillis(),
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val tracks: List<Track> = emptyList(),
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    /** Optional folder name; blank means the playlist sits at the top level. */
    val folder: String = "",
    /**
     * When set, this playlist stores rules instead of tracks and resolves them on read, so it
     * keeps filling itself as the library grows.
     */
    val smart: SmartRule? = null,
) {
    val cover: String? get() = tracks.firstOrNull()?.art
    val runtimeMs: Long get() = tracks.sumOf { it.durationMs }
}

/** Rules for a self-updating playlist. Everything is evaluated against local library data. */
@Serializable
data class SmartRule(
    val text: String = "",
    val genre: String = "",
    val artist: String = "",
    /** Year prefix, e.g. "1970"; blank means any decade. */
    val decade: String = "",
    val likedOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
    /** recent, title, artist or shuffle. */
    val sort: String = "recent",
    val limit: Int = 50,
) {
    val anyFilter: Boolean
        get() = text.isNotBlank() || genre.isNotBlank() || artist.isNotBlank() ||
            decade.isNotBlank() || likedOnly || downloadedOnly

    val summary: String
        get() = buildList {
            if (likedOnly) add("Liked")
            if (downloadedOnly) add("Downloaded")
            if (genre.isNotBlank()) add(genre)
            if (artist.isNotBlank()) add(artist)
            if (decade.isNotBlank()) add(decade + "s")
            if (text.isNotBlank()) add("\u201C" + text + "\u201D")
            if (isEmpty()) add("Everything")
        }.joinToString(" \u2022 ")
}

@Serializable
data class HistoryEvent(
    val trackId: String,
    val title: String,
    val artist: String,
    val art: String? = null,
    val genre: String? = null,
    val at: Long = System.currentTimeMillis(),
    val ms: Long = 0L,
    // Enough to rebuild a playable Track from the history screen.
    val releaseId: String = "",
    val album: String = "",
    val stem: String = "",
) {
    fun trackOrNull(): Track? {
        if (releaseId.isBlank() || stem.isBlank()) return null
        return Track(
            id = trackId,
            title = title,
            artist = artist,
            album = album.ifBlank { title },
            releaseId = releaseId,
            stem = stem,
            art = art,
            durationMs = ms,
            genre = genre,
        )
    }
}

/** A named equaliser curve the listener saved from the live bands. */
@Serializable
data class EqPreset(
    val name: String = "My preset",
    val bands: List<Int> = emptyList(),
)

@Serializable
data class Settings(
    /** "dark" or "light". Spotless was designed on charcoal, so dark stays the default. */
    val themeMode: String = "dark",
    /** An ACCENT_CHOICES key ("mint", "sky"…) or a "#RRGGBB" colour picked by hand. */
    val accentColor: String = "mint",
    /** Adds a summarised Wikipedia biography to the About tab of artist pages. */
    val wikiAbout: Boolean = true,
    val quality: String = "balanced",
    val downloadWifiOnly: Boolean = true,
    val autoplay: Boolean = true,
    val gapless: Boolean = true,
    val fadeSeconds: Int = 0,
    val eqEnabled: Boolean = false,
    val eqPreset: Int = -1,
    val eqBands: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    val privateSession: Boolean = false,
    val skipAheadSec: Int = 30,
    val skipBackSec: Int = 15,
    val speed: Float = 1f,
    val librarySort: String = "recent",
    val showInstrumentals: Boolean = true,
    val explicitFilter: Boolean = false,
    val autoplayRadio: Boolean = true,
    val dailyMixes: Boolean = true,
    /** First-run flow finished. Existing installs see it once after the update. */
    val onboarded: Boolean = false,
    /** Genre labels picked during onboarding; used to lead the Home shelves. */
    val interests: List<String> = emptyList(),
    /** Optional registered Cast receiver app ID, so the TV shows the Spotless receiver UI. */
    val castReceiverId: String = "",
    /** CastOS screen code (11 digits) and the session token the screen handed back. */
    val castOsCode: String = "",
    val castOsSession: String = "",
    val castOsToken: String = "",
    /** Fade-out of the ending track and fade-in of the next, in seconds. 0 disables it. */
    val crossfadeSeconds: Int = 0,
    /** Off inserts a short silence between tracks instead of a seamless transition. */
    val seamless: Boolean = true,
    /** Jumps over long silent runs inside a single recording (audiobooks, spoken word). */
    val skipSilence: Boolean = false,
    /** ReplayGain style loudness normalisation through the device LoudnessEnhancer. */
    val normalise: Boolean = false,
    /** Additional gain applied by normalisation, in dB (can be negative). */
    val normaliseGainDb: Float = 0f,
    /** Preferred encode for downloads: vbr, 128, 64, flac or ogg. */
    val downloadFormat: String = "vbr",
    /**
     * Experimental, off by default: plays a muted Internet Archive video behind the player,
     * the way a music video would sit behind the audio.
     */
    val videoBackdrop: Boolean = false,
    /** How many seconds of the Archive video loop behind the player (2–15). */
    val videoBackdropSeconds: Int = 3,
    /** Streams only what is already on the phone; nothing touches the network. */
    val offlineMode: Boolean = false,
    /** Size of the on-disk cache for streamed audio, in megabytes. */
    val streamCacheMb: Int = 512,
    /** Autoplay avoids songs that are already in the queue instead of repeating them. */
    val smartQueue: Boolean = true,
    /** Writes a local library backup at most once a day. */
    val autoBackup: Boolean = true,
    /** Shifts synced lyrics so a badly timed file can still be sung along to. */
    val lyricOffsetMs: Int = 0,
    /** Equaliser curves saved by the listener. */
    val eqCustomPresets: List<EqPreset> = emptyList(),
)

@Serializable
data class Profile(
    val displayName: String = "XPDevs Music listener",
    val username: String = "listener",
    val bio: String = "",
    val avatarPath: String? = null,
    /** Optional full width background picture for the profile page (a direct image URL). */
    val bannerUrl: String? = null,
) {
    val handle: String get() = "@" + username.ifBlank { "listener" }
}

@Serializable
data class PlaybackSnapshot(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
    val queueTitle: String = "",
    /** Where the queue came from ("playlist:id" etc.) so the player can link back. */
    val queueKey: String = "",
    val updated: Long = 0L,
) {
    val empty: Boolean get() = tracks.isEmpty()
    val track: Track? get() = tracks.getOrNull(index)
}

/** Per-item bookmark so an audiobook and an album each keep their own place. */
@Serializable
data class PlaybackBookmark(
    /** "auto:<releaseId>" for the rolling resume point, a UUID for saved bookmarks. */
    val id: String = "",
    val releaseId: String,
    val trackId: String,
    val trackTitle: String,
    val positionMs: Long,
    val durationMs: Long,
    val art: String? = null,
    val updated: Long = System.currentTimeMillis(),
    /** Empty for the automatic resume point; a name for a saved bookmark. */
    val label: String = "",
) {
    val automatic: Boolean get() = label.isBlank()
}

@Serializable
data class LibraryState(
    val liked: List<Track> = emptyList(),
    val releases: List<Release> = emptyList(),
    val artists: List<ArtistFollow> = emptyList(),
    /** Artist names the listener has marked as Spotless verified. Local, hand-curated. */
    val verified: List<String> = emptyList(),
    /**
     * Artists the listener removed or merged: artistKey(source) -> destination name, blank when
     * the artist was deleted. Applied to every fresh Archive search so the old name stays gone.
     */
    val artistMerges: Map<String, String> = emptyMap(),
    /** Covers the listener picked for a song, keyed by track id and stored on this phone. */
    val covers: Map<String, String> = emptyMap(),
    val playlists: List<Playlist> = emptyList(),
    val recent: List<Track> = emptyList(),
    val history: List<HistoryEvent> = emptyList(),
    val searches: List<String> = emptyList(),
    val settings: Settings = Settings(),
    val skipped: List<String> = emptyList(),
    val profile: Profile = Profile(),
    /** Custom full width artist-page pictures, keyed by the lowercased creator name. */
    val artistBanners: Map<String, String> = emptyMap(),
    val playback: PlaybackSnapshot = PlaybackSnapshot(),
    val bookmarks: List<PlaybackBookmark> = emptyList(),
)

/** How much of the local library is credited to one artist, for the manage-artist sheet. */
data class ArtistFootprint(
    val liked: Int = 0,
    val albums: Int = 0,
    val plays: Int = 0,
    val playlists: Int = 0,
)

/** Non-persisted detail for one Archive item. */
data class ReleaseDetail(
    val release: Release,
    val tracks: List<Track>,
    val subjects: List<String>,
    val variants: Map<String, List<AudioFile>>,
    /** `<audio file name>-itemvideo.mp4` siblings in the same item, keyed by audio stem. */
    val videos: Map<String, String> = emptyMap(),
    val license: String? = null,
)

data class AudioFile(val name: String, val format: String, val size: Long = 0L)

data class StreamRef(val url: String, val mimeType: String, val format: String, val sizeBytes: Long = 0L)

data class PlayableTrack(val track: Track, val uri: String, val mimeType: String)

@Serializable
data class SharedPlaylist(
    val name: String,
    val description: String = "",
    val tracks: List<Track> = emptyList(),
)

/** Extra constraints applied on top of the search text when querying archive.org. */
data class ArchiveFilters(
    /** all, music, live, audiobooks or radio. */
    val kind: String = "all",
    val collection: String = "",
    val creator: String = "",
    val yearFrom: String = "",
    val yearTo: String = "",
    val sort: String = "downloads desc",
) {
    val active: Boolean
        get() = kind != "all" || collection.isNotBlank() || creator.isNotBlank() ||
            yearFrom.isNotBlank() || yearTo.isNotBlank() || sort != "downloads desc"

    val summary: String
        get() = buildList {
            if (kind != "all") add(kind.replaceFirstChar { it.uppercase() })
            if (collection.isNotBlank()) add(collection)
            if (creator.isNotBlank()) add(creator)
            if (yearFrom.isNotBlank() || yearTo.isNotBlank()) {
                add("${yearFrom.ifBlank { "any" }}\u2013${yearTo.ifBlank { "any" }}")
            }
            if (sort != "downloads desc") add(sort.substringBefore(' ').replaceFirstChar { it.uppercase() })
        }.joinToString(" \u2022 ")
}
