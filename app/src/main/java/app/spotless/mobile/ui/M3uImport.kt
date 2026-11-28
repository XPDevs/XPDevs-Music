package app.spotless.mobile.ui

import android.content.Context
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.M3u
import app.spotless.mobile.data.Playlist
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import java.net.URLDecoder

/**
 * Turns an imported M3U/M3U8 file into a real playlist.
 *
 * Archive links are resolved back to their item and track, local files match the
 * "On this device" playlist by URI, and any other direct http(s) audio URL becomes a
 * streamable track of its own. Entries that cannot be resolved are skipped and counted.
 */
object M3uImport {

    data class Result(val playlist: Playlist, val imported: Int, val skipped: Int)

    suspend fun import(context: Context, text: String, name: String): Result? {
        val entries = M3u.parse(text)
        if (entries.isEmpty()) return null
        val local = Repo.localPlaylist()?.tracks.orEmpty()
            .mapNotNull { track -> track.localUri?.let { it to track } }
            .toMap()
        val out = mutableListOf<Track>()
        var skipped = 0
        entries.forEach { entry ->
            val url = entry.url
            if (url == null || !M3u.isLink(url)) {
                skipped += 1
                return@forEach
            }
            val (artist, title) = M3u.splitLabel(entry.title)
            val track = when {
                url.startsWith("content://") || url.startsWith("file://") -> local[url]
                url.contains("archive.org") -> archiveTrack(url, title)
                else -> directTrack(url, artist, title, entry.durationMs)
            }
            if (track == null) skipped += 1 else out += track
        }
        if (out.isEmpty()) return null
        val playlist = Repo.createPlaylist(
            name = name,
            tracks = out.distinctBy { it.id },
            folder = "Imported",
        )
        return Result(playlist, playlist.tracks.size, skipped)
    }

    private suspend fun archiveTrack(url: String, title: String?): Track? {
        val identifier = Ia.identifierFromUrl(url) ?: return null
        val detail = runCatching { Ia.detail(identifier) }.getOrNull() ?: return null
        val file = url.substringAfter("/download/$identifier/", "")
            .substringBefore('?')
            .substringBefore('#')
        if (file.isNotBlank()) {
            val decoded = runCatching { URLDecoder.decode(file, "UTF-8") }.getOrDefault(file)
            detail.tracks.firstOrNull { it.stem == Ia.stemOf(decoded) }?.let { return it }
        }
        if (!title.isNullOrBlank()) {
            detail.tracks.firstOrNull { it.title.equals(title, true) }?.let { return it }
        }
        return detail.tracks.firstOrNull()
    }

    private fun directTrack(url: String, artist: String?, title: String?, durationMs: Long): Track? {
        val host = runCatching { android.net.Uri.parse(url).host }.getOrNull() ?: return null
        val file = url.substringAfterLast('/').substringBefore('?').ifBlank { url }
        val extension = file.substringAfterLast('.', "").lowercase()
        if (extension !in setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav")) return null
        return Track(
            id = "url:$url",
            title = title?.takeIf { it.isNotBlank() } ?: Ia.prettyName(file.substringBeforeLast('.')),
            artist = artist?.takeIf { it.isNotBlank() } ?: host,
            album = "Imported playlist",
            releaseId = "url",
            stem = file,
            durationMs = durationMs,
            localUri = url,
        )
    }

    /** Best URL for an exported entry: the local file when downloaded, else the stream. */
    suspend fun exportUrl(track: Track): String? {
        track.localUri?.let { return it }
        Downloads.localUri(track.id)?.let { return it }
        return runCatching { Ia.bestVariant(track, Repo.settings().quality)?.first?.url }.getOrNull()
    }
}
