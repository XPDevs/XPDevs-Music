package app.spotless.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs on the JVM, so the offline rules are checked without a phone. */
class LibraryLogicTest {

    private fun track(
        id: String,
        localUri: String? = null,
        title: String = "Song $id",
        artist: String = "Artist",
        album: String = "Album",
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        releaseId = "rel",
        stem = "$id.mp3",
        localUri = localUri,
    )

    private fun playlist(id: String, vararg tracks: Track) =
        Playlist(id = id, name = "Playlist $id", tracks = tracks.toList())

    @Test
    fun importedTrackPlaysOffline() {
        assertTrue(track("a", localUri = "content://song").playsOffline(emptySet()))
    }

    @Test
    fun downloadedTrackPlaysOffline() {
        assertTrue(track("a").playsOffline(setOf("a")))
    }

    @Test
    fun streamOnlyTrackNeedsNetwork() {
        assertFalse(track("a").playsOffline(setOf("b")))
    }

    @Test
    fun offlinePlaylistsNeedsEverySongOnDevice() {
        val downloaded = setOf("1", "2")
        val full = playlist("full", track("1"), track("2", localUri = "content://two"))
        val partial = playlist("partial", track("1"), track("9"))
        val empty = playlist("empty")

        val kept = offlinePlaylists(listOf(full, partial, empty), downloaded).map { it.id }

        assertEquals(listOf("full"), kept)
    }

    @Test
    fun offlineTracksKeepsLocalAndDownloaded() {
        val pool = listOf(track("1"), track("2", localUri = "content://two"), track("3"))

        assertEquals(listOf("1", "2"), offlineTracks(pool, setOf("1")).map { it.id })
    }

    @Test
    fun offlineSearchPoolDropsStreamsAndDuplicates() {
        val shared = track("shared")
        val pool = offlineSearchPool(
            downloaded = listOf(shared, track("local", localUri = "content://x")),
            playlists = listOf(playlist("p", shared, track("stream"))),
            liked = listOf(shared),
            downloadedIds = setOf("shared"),
        )

        assertEquals(listOf("shared", "local"), pool.map { it.id })
    }

    @Test
    fun matchesQueryIgnoresCaseAndFields() {
        assertTrue(matchesQuery("blue", "Kind of Blue", "Miles Davis"))
        assertTrue(matchesQuery("  DAVIS ", "Kind of Blue", "Miles Davis"))
        assertFalse(matchesQuery("coltrane", "Kind of Blue", "Miles Davis"))
        assertFalse(matchesQuery("blue", null, "Miles Davis"))
    }

    @Test
    fun blankQueryMatchesEverything() {
        assertTrue(matchesQuery("", "Kind of Blue"))
        assertTrue(matchesQuery("   ", null))
    }

    @Test
    fun searchOfflineTracksLooksAtTitleArtistAlbum() {
        val pool = listOf(
            track("1", title = "Blue in Green"),
            track("2", artist = "Blue Note All Stars"),
            track("3", album = "Blue Train"),
            track("4", title = "Giant Steps"),
        )

        assertEquals(listOf("1", "2", "3"), searchOfflineTracks("blue", pool).map { it.id })
        assertEquals(4, searchOfflineTracks("", pool).size)
    }

    @Test
    fun searchOfflineArtistsMatchesNames() {
        val artists = listOf(ArtistFollow("LilyPichu", "art"), ArtistFollow("Miles Davis"))

        assertEquals(listOf("LilyPichu" to "art"), searchOfflineArtists("lily", artists))
        assertTrue(searchOfflineArtists("nobody", artists).isEmpty())
    }

    @Test
    fun artistsMissingArtIsLimitedAndOrdered() {
        val artists = listOf(
            ArtistFollow("Blank"),
            ArtistFollow("Has art", "art"),
            ArtistFollow("Room", "  "),
            ArtistFollow("Three"),
            ArtistFollow("Four"),
            ArtistFollow("Five"),
        )

        assertEquals(listOf("Blank", "Room", "Three", "Four"), artistsMissingArt(artists).map { it.name })
        assertEquals(listOf("Blank"), artistsMissingArt(artists, limit = 1).map { it.name })
    }
}
