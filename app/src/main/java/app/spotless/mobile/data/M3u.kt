package app.spotless.mobile.data

/**
 * M3U / M3U8 playlists: the format every other music app and every radio tool can read.
 *
 * Parsing is deliberately forgiving. It understands the extended form
 * (`#EXTM3U`, `#EXTINF:<seconds>,<Artist> - <Title>`), plain URL lists, Windows line
 * endings and a UTF-8 BOM, which is what real playlists on disk look like.
 */
object M3u {

    data class Entry(
        val url: String?,
        val title: String?,
        val durationMs: Long = 0L,
        val group: String? = null,
    )

    private const val BOM = "\uFEFF"

    fun parse(text: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var pending: Entry? = null
        text.removePrefix(BOM).lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("#EXTINF:", true) -> {
                    val payload = line.substringAfter(':')
                    val seconds = payload.substringBefore(',').trim().toLongOrNull() ?: 0L
                    val label = payload.substringAfter(',', "").trim().ifBlank { null }
                    pending = Entry(url = null, title = label, durationMs = seconds * 1000L)
                }
                line.startsWith("#PLAYLIST:", true) -> {
                    // Groove/Rhythmbox folder name.
                    pending = pending ?: Entry(url = null, title = null, group = line.substringAfter(':').trim())
                }
                line.startsWith("#") -> Unit
                else -> {
                    val title = pending?.title
                    entries += Entry(
                        url = line,
                        title = title,
                        durationMs = pending?.durationMs ?: 0L,
                        group = pending?.group,
                    )
                    pending = null
                }
            }
        }
        return entries
    }

    /** A line only counts as a link if it has a scheme (http(s), file, content). */
    fun isLink(url: String): Boolean =
        url.startsWith("http://", true) || url.startsWith("https://", true) ||
            url.startsWith("file://", true) || url.startsWith("content://", true)

    fun build(items: List<Pair<Track, String>>, title: String): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#PLAYLIST:$title")
        items.forEach { (track, url) ->
            val seconds = track.durationMs / 1000
            val label = buildString {
                append(track.artist.ifBlank { "Unknown artist" })
                append(" - ")
                append(track.title)
            }
            appendLine("#EXTINF:$seconds,$label")
            appendLine(url)
        }
    }

    /** Turns "Artist - Title" back into its two halves, tolerating "Title" alone. */
    fun splitLabel(label: String?): Pair<String?, String?> {
        val clean = label?.trim().orEmpty()
        if (clean.isBlank()) return null to null
        val separator = clean.indexOf(" - ")
        return if (separator > 0) {
            clean.substring(0, separator).trim() to clean.substring(separator + 3).trim()
        } else {
            null to clean
        }
    }
}
