package app.spotless.mobile.data

import android.os.Bundle
import kotlinx.serialization.json.Json

/**
 * Carries the full [Track] through a Media3 MediaItem so the playback service can act on
 * the current song (notification like button) without asking the UI.
 */
object TrackExtras {

    private const val KEY = "spotless.track"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun pack(track: Track): Bundle = Bundle().apply {
        putString(KEY, runCatching { json.encodeToString(Track.serializer(), track) }.getOrNull())
    }

    fun unpack(bundle: Bundle?): Track? {
        val raw = bundle?.getString(KEY) ?: return null
        return runCatching { json.decodeFromString(Track.serializer(), raw) }.getOrNull()
    }
}
