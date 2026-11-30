package app.spotless.mobile.cast

import app.spotless.mobile.data.Track

/**
 * One playback surface for the TV, one transport.
 *
 * Every call goes straight to [Cast], the Google Cast SDK sender path. There used to be a second,
 * custom screen transport behind this object, and it was chosen whenever a Cast session was not
 * playing yet. That is why a tap could end up talking to a screen that had never been paired
 * instead of the Chromecast the listener had just picked.
 */
object Remote {

    /** A TV is playing something right now. */
    val live: Boolean get() = Cast.casting

    /** A TV is attached to this phone, playing, paused or loaded. */
    val sessionLive: Boolean get() = Cast.sessionLive

    val now: CastNow? get() = Cast.now

    val queue: List<Track> get() = Cast.castQueue

    val deviceName: String? get() = Cast.deviceName

    val busy: Boolean get() = Cast.busy

    val error: String? get() = Cast.error

    fun clearError() {
        Cast.clearError()
    }

    fun cast(tracks: List<Track>, startIndex: Int, label: String, onLocalPause: () -> Unit) {
        Cast.cast(tracks, startIndex, label, onLocalPause)
    }

    fun enqueue(tracks: List<Track>, next: Boolean) {
        Cast.enqueue(tracks, next)
    }

    fun togglePlayPause() {
        Cast.togglePlayPause()
    }

    fun next() {
        Cast.next()
    }

    fun previous() {
        Cast.previous()
    }

    fun jumpTo(index: Int) {
        Cast.jumpTo(index)
    }

    fun seekToMs(positionMs: Long) {
        Cast.seekToMs(positionMs)
    }

    fun seekToFraction(fraction: Float) {
        Cast.seekToFraction(fraction)
    }

    fun disconnect() {
        Cast.disconnect()
    }
}
