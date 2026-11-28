package app.spotless.mobile.data

data class Genre(val label: String, val query: String, val tint: Long = 0xFF2A2A2A)

private const val AUDIO = "mediatype:(audio)"

private fun subj(name: String) = "subject:(\"$name\")"

private fun genre(label: String, subject: String, tint: Long) = Genre(
    label = label,
    query = "$AUDIO AND ${subj(subject)} AND format:(\"VBR MP3\")",
    tint = tint,
)

/** Browse lanes. Every one of these is a live advancedsearch query against archive.org. */
val GENRES: List<Genre> = listOf(
    genre("Jazz", "jazz", 0xFF7A4A1F),
    genre("Classical", "classical", 0xFF3B4C6B),
    genre("Blues", "blues", 0xFF2C3E6B),
    genre("Rock", "rock", 0xFF6B2A2A),
    genre("Folk", "folk", 0xFF3F5A2E),
    genre("Soul & Funk", "soul", 0xFF6B3B1F),
    genre("Country", "country", 0xFF6B5A2A),
    genre("Electronic", "electronic", 0xFF2A4A5A),
    genre("Ambient", "ambient", 0xFF2A3B4A),
    genre("Hip Hop", "hip-hop", 0xFF4A2A5A),
    genre("World", "world", 0xFF5A3A2A),
    genre("Reggae", "reggae", 0xFF2E5A3A),
    genre("Punk", "punk", 0xFF5A2A3A),
    genre("Soundtrack", "soundtrack", 0xFF3A3A5A),
    genre("Spoken Word", "spoken word", 0xFF3A4A4A),
    genre("Live Concerts", "live", 0xFF4A3A5A),
)

object Shelves {
    const val NEW_MUSIC = "$AUDIO AND format:(\"VBR MP3\") AND collection:(netlabels OR audio_music)"
    const val POPULAR = "$AUDIO AND collection:(netlabels) AND format:(\"VBR MP3\")"
    const val AUDIOBOOKS = "$AUDIO AND collection:(librivoxaudio) AND format:(\"VBR MP3\")"
    const val RADIO = "$AUDIO AND collection:(oldtimeradio) AND format:(\"VBR MP3\")"
    const val LIVE = "collection:(etree) AND format:(\"VBR MP3\")"
    const val SIXTIES = "$AUDIO AND collection:(78rpm) AND format:(\"VBR MP3\")"
    const val PUBLIC_DOMAIN = "$AUDIO AND collection:(unlockedrecordings) AND format:(\"VBR MP3\")"
}
