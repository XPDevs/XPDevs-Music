package app.spotless.mobile.data

/**
 * Archive.org metadata is uploaded by listeners rather than labels, so titles arrive as
 * "01 - Song.mp3", "CD2 - Intro", "Song (1)" or with a duplicated artist list. Everything that
 * turns raw metadata into a [Track] or a [Release] runs through here first, which is what makes
 * artist pages, albums and search results look curated without a metadata provider.
 */
object Metadata {

    private val extension = Regex("\\.(mp3|flac|ogg|oga|m4a|aac|wav|opus|wma|aiff?|ape|mpc|shn)$", RegexOption.IGNORE_CASE)
    private val leadingNumber = Regex("^\\s*(?:\\(?\\d{1,3}[).\\]]?\\s*[-–—._]\\s*)+")
    private val discPrefix = Regex("^\\s*(?:cd|disc|disk|vol(?:ume)?|part)\\s*\\d+\\s*[-–—:._]?\\s*", RegexOption.IGNORE_CASE)
    private val duplicatedExtension = Regex("\\s*\\((?:mp3|flac|ogg|m4a)\\)\\s*$", RegexOption.IGNORE_CASE)
    private val yearSuffix = Regex("\\s*[\\[(]\\s*(?:19|20)\\d{2}\\s*[\\])]\\s*$")

    /** Title without file extension, track numbering, disc markers or padding. */
    fun title(raw: String?): String {
        val original = raw?.trim().orEmpty()
        if (original.isBlank()) return original
        var text = extension.replace(original, "")
        text = duplicatedExtension.replace(text, "")
        text = text.replace('_', ' ')
        text = discPrefix.replace(text, "")
        text = leadingNumber.replace(text, "")
        text = text.replace(Regex("\\s{2,}"), " ").trim().trim('-', '–', '—', '.', ',')
        return text.ifBlank { original }
    }

    /** Artist without a leading "by", and without the trailing list some uploads carry. */
    fun artist(raw: String?): String {
        var text = raw?.trim().orEmpty()
        if (text.isBlank()) return text
        if (text.startsWith("by ", true)) text = text.substring(3)
        text = text.substringBefore(';').trim()
        return text.ifBlank { "Internet Archive" }
    }

    /** Album name: the item title without a trailing release year in brackets. */
    fun album(raw: String?): String {
        val text = title(raw)
        return yearSuffix.replace(text, "").trim().ifBlank { text }
    }

    /** Four-digit year out of any date-ish string, or null. */
    fun year(raw: String?): String? =
        Regex("(1[5-9]\\d{2}|20[0-4]\\d)").find(raw.orEmpty())?.value

    private val stopWords = setOf(
        "the", "and", "a", "an", "of", "vol", "volume", "disc", "cd", "side",
    )

    /** Lowercase content words, used by search ranking and similarity. */
    fun tokens(text: String?): List<String> =
        text.orEmpty().lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 && it !in stopWords }

    /** Decade label ("1960") for a year string, used by smart playlists and radio. */
    fun decade(year: String?): String? = year?.take(3)?.let { prefix -> prefix + "0" }
}
