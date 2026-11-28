package app.spotless.mobile.cast

import app.spotless.mobile.data.Track

/**
 * One playback surface, two transports.
 *
 * [Cast] drives a real Chromecast through the Google Cast SDK. [CastOs] drives a CastOS screen
 * over its pairing transport. The rest of the app only ever talks to this object, so a tap on
 * "next" does the same thing whichever screen is playing.
 */
object Remote {

    /** A screen is playing something right now. */
    val live: Boolean get() = Cast.casting || CastOs.casting

    /** A screen is attached to this phone, even if it is paused or idle. */
    val sessionLive: Boolean get() = Cast.sessionLive || CastOs.sessionLive

    val now: CastNow? get() = if (Cast.casting) Cast.now else CastOs.now

    val queue: List<Track> get() = if (Cast.casting) Cast.castQueue else CastOs.castQueue

    val deviceName: String? get() = if (Cast.casting) Cast.deviceName else CastOs.deviceName

    val busy: Boolean get() = Cast.busy || CastOs.busy

    val error: String? get() = Cast.error ?: CastOs.error

    fun clearError() {
        Cast.clearError()
        CastOs.clearError()
    }

    fun cast(tracks: List<Track>, startIndex: Int, label: String, onLocalPause: () -> Unit) {
        if (Cast.sessionLive) Cast.cast(tracks, startIndex, label, onLocalPause)
        else CastOs.cast(tracks, startIndex, label, onLocalPause)
    }

    fun enqueue(tracks: List<Track>, next: Boolean) {
        if (Cast.casting) Cast.enqueue(tracks, next) else CastOs.enqueue(tracks, next)
    }

    fun togglePlayPause() {
        if (Cast.casting) Cast.togglePlayPause() else CastOs.togglePlayPause()
    }

    fun next() {
        if (Cast.casting) Cast.next() else CastOs.next()
    }

    fun previous() {
        if (Cast.casting) Cast.previous() else CastOs.previous()
    }

    fun jumpTo(index: Int) {
        if (Cast.casting) Cast.jumpTo(index) else CastOs.jumpTo(index)
    }

    fun seekToMs(positionMs: Long) {
        if (Cast.casting) Cast.seekToMs(positionMs) else CastOs.seekToMs(positionMs)
    }

    fun seekToFraction(fraction: Float) {
        if (Cast.casting) Cast.seekToFraction(fraction) else CastOs.seekToFraction(fraction)
    }

    fun disconnect() {
        Cast.disconnect()
        CastOs.stopCasting()
    }
}
