package app.spotless.mobile.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imports audio that already lives on the phone (Music folder, SD card, downloads from
 * other apps) through the Storage Access Framework. Nothing is copied — the playlist
 * holds content:// URIs and playback reads the files in place.
 */
object LocalMusic {

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "opus", "wav", "wave", "aiff", "aif", "wma",
    )

    suspend fun scan(context: Context, treeUri: Uri): List<Track> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val out = mutableListOf<Track>()
        walk(context, root, out, 0)
        out.distinctBy { it.localUri }.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
    }

    private fun walk(context: Context, dir: DocumentFile, out: MutableList<Track>, depth: Int) {
        if (depth > 8 || out.size >= 3000) return
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        children.forEach { file ->
            if (file.isDirectory) {
                walk(context, file, out, depth + 1)
            } else {
                val name = file.name ?: return@forEach
                val extension = name.substringAfterLast('.', "").lowercase()
                if (extension !in AUDIO_EXTENSIONS) return@forEach
                val uri = file.uri
                val meta = readMetadata(context, uri, name)
                out += Track(
                    id = "local:$uri",
                    title = meta.first,
                    artist = meta.second,
                    album = dir.name ?: "On this device",
                    releaseId = "local",
                    stem = uri.toString(),
                    durationMs = meta.third,
                    trackNo = 0,
                    kind = Kinds.MUSIC,
                    localUri = uri.toString(),
                )
            }
        }
    }

    private fun readMetadata(context: Context, uri: Uri, name: String): Triple<String, String, Long> {
        val fallbackTitle = name.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { name }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "On this device"
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            Triple(title, artist, duration)
        } catch (_: Exception) {
            Triple(fallbackTitle, "On this device", 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
