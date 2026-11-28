package app.spotless.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DedupeTest {

    private fun track(
        id: String,
        title: String,
        artist: String = "Duke Ellington",
        album: String = "Album",
        durationMs: Long = 0L,
        art: String? = null,
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        releaseId = id.substringBefore('/'),
        stem = id.substringAfter('/'),
        art = art,
        durationMs = durationMs,
    )

    private fun release(id: String, title: String, creator: String = "Duke Ellington", downloads: Long = 0L) =
        Release(id = id, title = title, creator = creator, downloads = downloads)

    @Test
    fun keyIgnoresCasePunctuationAndTrackNumber() {
        assertEquals(dedupeKey("Mood Indigo"), dedupeKey("01 - mood  indigo!"))
        assertEquals(dedupeKey("Mood Indigo"), dedupeKey("2. Mood Indigo"))
        assertEquals(dedupeKey("Mood Indigo"), dedupeKey("03 Mood Indigo"))
    }

    @Test
    fun keyKeepsNamesThatOnlyStartWithADigit() {
        assertTrue(dedupeKey("50 Cent") != dedupeKey("Cent"))
        assertTrue(dedupeKey("7 Rings") != dedupeKey("Rings"))
        assertTrue(dedupeKey("1999") != dedupeKey("99"))
    }

    @Test
    fun keyIgnoresAccentsAndAmpersands() {
        assertEquals(dedupeKey("Beyoncé"), dedupeKey("Beyonce"))
        assertEquals(dedupeKey("Duke Ellington & His Orchestra"), dedupeKey("Duke Ellington and His Orchestra"))
    }

    @Test
    fun duplicateReleasesCollapseOntoTheMostPlayedCopy() {
        val merged = dedupeReleases(
            listOf(
                release("quiet-upload", "Mood Indigo", downloads = 12),
                release("popular-upload", "01 - Mood Indigo", downloads = 4_000),
                release("other", "Mood Indigo", creator = "Ella Fitzgerald"),
            ),
        )
        assertEquals(listOf("popular-upload", "other"), merged.map { it.id })
        assertEquals(4_000L, merged.first().downloads)
    }

    @Test
    fun duplicateReleasesFillMissingFields() {
        val merged = dedupeReleases(
            listOf(
                release("a", "Mood Indigo").copy(year = null),
                release("b", "mood indigo", downloads = 99).copy(year = "1930"),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("1930", merged.single().year)
        assertEquals("b", merged.single().id)
    }

    @Test
    fun sameTitleFromDifferentArtistsStaysSeparate() {
        val merged = dedupeReleases(
            listOf(
                release("a", "Summertime", creator = "Ella Fitzgerald"),
                release("b", "Summertime", creator = "Billie Holiday"),
            ),
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun sameRecordingFromDifferentUploadsCollapses() {
        val merged = dedupeTracks(
            listOf(
                track("a/one", "Mood Indigo", album = "The Duke", durationMs = 180_000),
                track("b/two", "01 - mood indigo", album = "Big Band Hits", durationMs = 181_000),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("a/one", merged.single().id)
    }

    @Test
    fun differentPerformancesWithDifferentLengthsStaySeparate() {
        val merged = dedupeTracks(
            listOf(
                track("a/one", "Summertime", durationMs = 180_000),
                track("b/two", "Summertime", durationMs = 300_000),
            ),
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun duplicateTracksMergeMissingArtAndDuration() {
        val merged = dedupeTracks(
            listOf(
                track("a/one", "Mood Indigo"),
                track("b/two", "Mood Indigo", durationMs = 185_000, art = "https://archive.org/services/img/b"),
            ),
        )
        val only = merged.single()
        assertEquals(185_000L, only.durationMs)
        assertEquals("https://archive.org/services/img/b", only.art)
    }

    @Test
    fun artistSpellingsCollapseOntoTheReadableName() {
        val merged = dedupeArtists(
            listOf(
                "DUKE ELLINGTON" to null,
                "duke ellington" to "https://archive.org/services/img/one",
                "Duke Ellington" to "https://archive.org/services/img/two",
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("Duke Ellington", merged.single().first)
        assertEquals("https://archive.org/services/img/one", merged.single().second)
    }

    @Test
    fun differentArtistsStaySeparate() {
        val merged = dedupeArtists(
            listOf("Duke Ellington" to null, "Ella Fitzgerald" to null, "Duke Ellington Orchestra" to null),
        )
        assertEquals(3, merged.size)
    }

    @Test
    fun emptyArtistRowsAreDropped() {
        assertTrue(dedupeArtists(listOf("   " to null, "-" to null)).isEmpty())
    }
}
