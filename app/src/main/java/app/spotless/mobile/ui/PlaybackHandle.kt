package app.spotless.mobile.ui

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.spotless.mobile.cast.Cast
import app.spotless.mobile.cast.Remote
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Kinds
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.PlayableTrack
import app.spotless.mobile.data.PlaybackBookmark
import app.spotless.mobile.data.PlaybackSnapshot
import app.spotless.mobile.data.Recommend
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.StreamRef
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.TrackExtras
import app.spotless.mobile.data.dedupeTrackKey
import app.spotless.mobile.net.Ia
import app.spotless.mobile.playback.ArtworkBytes
import app.spotless.mobile.playback.PlaybackService
import app.spotless.mobile.playback.AudioEnvelope
import app.spotless.mobile.playback.AudioFx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class PlayerState(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val art: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val index: Int = 0,
    val count: Int = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val mediaId: String? = null,
    val speed: Float = 1f,
    val queueTitle: String = "",
    /** Encoded origin of the queue, so the player header can link back to it. */
    val queueKey: String = "",
) {
    val idle: Boolean get() = count == 0
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Where a queue came from, encoded as "kind:reference". The player header turns a key back
 * into a destination, so starting a playlist must record its id rather than only its name.
 */
object QueueKey {
    const val PLAYLIST = "playlist:"
    const val RELEASE = "release:"
    const val ARTIST = "artist:"
    const val LIKED = "liked"
    const val DOWNLOADS = "downloads"

    fun playlist(id: String) = PLAYLIST + id
    fun release(id: String) = RELEASE + id
    fun artist(name: String) = ARTIST + name
}

private data class QueueRow(
    val index: Int,
    val id: String,
    val artist: String,
    val genre: String,
    val title: String,
)

data class QueueItem(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val art: String?,
    val durationMs: Long,
)

/** What the decoder is actually receiving, rather than what the setting asked for. */
data class PlaybackDiagnostics(
    val title: String = "",
    val uri: String = "",
    val host: String = "",
    val mimeType: String = "",
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val qualitySetting: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val isPlaying: Boolean = false,
    val seamless: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val normalise: Boolean = false,
)

/**
 * Compose-facing player: resolves Internet Archive file URLs, builds the Media3 queue,
 * exposes state and implements queue editing, radio autoplay, fades and the sleep timer.
 */
class PlaybackHandle(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var controller: MediaController? by mutableStateOf(null)
        private set

    var state: PlayerState by mutableStateOf(PlayerState())
        private set

    var preparing: Boolean by mutableStateOf(false)
        private set

    /** What the loading card says: streaming from archive.org or starting a local file. */
    var preparingLabel: String by mutableStateOf("Loading audio from the Archive…")
        private set

    /** Sleep timer that stops at the end of the current track instead of after N minutes. */
    var stopAfterTrack: Boolean by mutableStateOf(false)
        private set

    /** A–B repeat range, in milliseconds, for practising a section of a recording. */
    var repeatRange: Pair<Long, Long>? by mutableStateOf(null)
        private set

    /** The track the A marker belongs to; a transition clears the range. */
    private var repeatTrackId: String? = null

    var error: String? by mutableStateOf(null)
    var notice: String? by mutableStateOf(null)

    var sleepEndsAt by mutableStateOf<Long?>(null)
        private set

    var radioFilling by mutableStateOf(false)
        private set

    private val known = mutableMapOf<String, Track>()
    private val alternatives = mutableMapOf<String, List<StreamRef>>()
    private val attempts = mutableMapOf<String, Int>()
    private var recovering = false
    private var released = false
    private var restored = false
    private var lastSaved = 0L
    private var sleepJob: Job? = null
    private var lastAutoplayId: String? = null
    private var lastCastError: String? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onPlayerError(playerError: PlaybackException) {
            val broken = currentTrack()
            if (broken != null && tryAlternative(broken)) return
            val reason = playerError.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase()
            error = buildString {
                append(broken?.let { "Couldn't play \u201C${it.title}\u201D" } ?: "Playback failed")
                append(" \u2014 ").append(reason)
                append(". Skipping to the next track.")
            }
            skipBrokenTrack()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = controller ?: return
            sync(player)
            val track = mediaItem?.mediaId?.let { known[it] }
            if (track != null) {
                Repo.recordPlay(track)
                maybeExtendQueue(track)
            }
            // An A–B range belongs to one recording, and "end of track" has just arrived.
            if (repeatRange != null && track?.id != repeatTrackId) clearRepeatRange()
            if (stopAfterTrack) {
                stopAfterTrack = false
                player.pause()
                notice = "Sleep timer stopped playback"
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = controller ?: return
            if (!isPlaying) persistProgress(player, force = true)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                currentTrack()?.let { track ->
                    if (isLongForm(track)) Repo.clearBookmark(track.releaseId)
                }
            }
        }
    }

    fun connect() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                val built = runCatching { future.get() }.getOrNull()
                if (built != null) {
                    controller = built
                    built.addListener(listener)
                    applySpeed(built)
                    sync(built)
                    restoreSession(built)
                    scope.launch {
                        while (isActive && !released) {
                            // Cast failures must reach the screen even when the picker is shut.
                            // Both transports report through Remote, so Chromecast and CastOS
                            // errors land in the same notice.
                            Remote.error?.let { message ->
                                if (message != lastCastError) {
                                    lastCastError = message
                                    error = message
                                }
                                Remote.clearError()
                            }
                            runCatching { sync(built) }
                            runCatching { enforceRepeatRange(built) }
                            // Saving a position walks the whole queue, so it only runs while
                            // something is actually moving. A paused player is checked on a
                            // slow tick, which keeps the app idle-cheap the way Spotify is.
                            val active = built.isPlaying || Remote.live
                            if (active) runCatching { persistProgress(built) }
                            delay(if (active) 400L else 1_500L)
                        }
                    }
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun release() {
        released = true
        controller?.let {
            it.removeListener(listener)
            it.release()
        }
        controller = null
        sleepJob?.cancel()
    }

    private fun sync(player: Player) {
        // While casting, the receiver is the source of truth so the phone can never show one
        // track while the TV plays another.
        val castNow = if (Remote.live) Remote.now else null
        castNow?.track?.let { track -> known[track.id] = track }
        val next = if (castNow != null) {
            PlayerState(
                title = castNow.title.ifBlank { castNow.track?.title.orEmpty() },
                artist = castNow.artist.ifBlank { castNow.track?.artist.orEmpty() },
                album = castNow.album.ifBlank { castNow.track?.album.orEmpty() },
                art = castNow.art ?: castNow.track?.art,
                isPlaying = castNow.playing,
                isBuffering = Remote.busy,
                positionMs = castNow.positionMs,
                durationMs = castNow.durationMs,
                index = castNow.index,
                count = castNow.total.coerceAtLeast(1),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                hasNext = castNow.index < castNow.total - 1,
                hasPrevious = castNow.index > 0,
                mediaId = castNow.track?.id,
                speed = player.playbackParameters.speed,
                queueTitle = state.queueTitle,
                queueKey = state.queueKey,
            )
        } else PlayerState(
            title = player.mediaMetadata.title?.toString().orEmpty(),
            artist = player.mediaMetadata.artist?.toString().orEmpty(),
            album = player.mediaMetadata.albumTitle?.toString().orEmpty(),
            art = player.currentMediaItem?.mediaId?.let { id -> known[id]?.art } ?: player.mediaMetadata.artworkUri?.toString(),
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = if (player.duration > 0) player.duration else 0L,
            index = player.currentMediaItemIndex,
            count = player.mediaItemCount,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            hasNext = player.hasNextMediaItem(),
            hasPrevious = player.hasPreviousMediaItem(),
            mediaId = player.currentMediaItem?.mediaId,
            speed = player.playbackParameters.speed,
            queueTitle = state.queueTitle,
            queueKey = state.queueKey,
        )
        // The 400 ms tick mostly repeats identical state; skipping those keeps recomposition off.
        if (next != state) state = next
    }

    // ------------------------------------------------------------------ playback start

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        label: String = "",
        startPositionMs: Long = 0L,
        key: String = "",
    ) {
        if (tracks.isEmpty()) {
            error = "Nothing to play here"
            return
        }
        // A live cast session means every new selection goes to the TV, not to this phone.
        if (Remote.sessionLive) {
            state = state.copy(queueTitle = label, queueKey = key)
            // Silence this phone before resolving, then hand the whole queue to the TV.
            runCatching { controller?.pause() }
            Remote.cast(tracks, startIndex, label) { runCatching { controller?.pause() } }
            return
        }
        val player = controller ?: run {
            error = "Player is still starting"
            return
        }
        val startTrack = tracks.getOrNull(startIndex)
        val settings = Repo.settings()
        val offline = settings.offlineMode || !Net.online.value
        scope.launch {
            error = null
            try {
                val quality = settings.quality
                // Resolve the local half synchronously: a downloaded album should start without
                // a spinner and without asking archive.org anything at all.
                val localUris = tracks.associate { it.id to Downloads.localUri(it.id) }
                val allLocal = tracks.all { it.localUri != null || localUris[it.id] != null }
                preparingLabel = when {
                    allLocal -> "Starting from your downloads"
                    offline -> "Loading downloaded songs"
                    else -> "Loading audio from the Archive…"
                }
                preparing = !allLocal
                val resolved = Ia.resolve(tracks, quality, localOnly = offline || allLocal) { Downloads.localUri(it) }
                if (resolved.isEmpty()) {
                    error = if (offline) {
                        "You're offline and none of these songs are downloaded. Turn off Offline mode or download them first."
                    } else {
                        "None of these recordings have a streamable audio file on archive.org"
                    }
                    return@launch
                }
                resolved.forEach { known[it.track.id] = it.track }
                attempts.clear()
                alternatives.clear()
                val dropped = tracks.count { it.playable } - resolved.size
                if (dropped > 0) {
                    notice = "Skipped $dropped recording${if (dropped == 1) "" else "s"} with no usable audio file"
                }
                val cappedStart = resolved.indexOfFirst { it.track.id == startTrack?.id }.coerceAtLeast(0)
                val art = artworkFor(resolved)
                player.setMediaItems(
                    resolved.map { toMediaItem(it, it.track.art?.let { url -> art[url] }) },
                    cappedStart,
                    startPositionMs.coerceAtLeast(0L),
                )
                player.shuffleModeEnabled = shuffle
                player.prepare()
                player.play()
                state = state.copy(queueTitle = label, queueKey = key)
                applySpeed(player)
                lastAutoplayId = null
                persistProgress(player, force = true)
            } catch (e: Exception) {
                error = e.message ?: "Couldn't start playback"
            } finally {
                preparing = false
            }
        }
    }

    fun playSingle(track: Track, label: String = "", key: String = "") =
        playTracks(listOf(track), 0, false, label, key = key)

    fun shufflePlay(tracks: List<Track>, label: String = "", key: String = "") =
        playTracks(tracks, (0 until tracks.size).random(), true, label, key = key)

    // ------------------------------------------------------------------ queue editing

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (Remote.live) {
            Remote.enqueue(tracks, next = false)
            notice = "Added to the TV queue"
            return
        }
        val player = controller ?: return
        scope.launch {
            val resolved = Ia.resolve(tracks, Repo.settings().quality) { Downloads.localUri(it) }
            if (resolved.isEmpty()) {
                error = "No playable audio in that selection"
                return@launch
            }
            resolved.forEach { known[it.track.id] = it.track }
            val art = artworkFor(resolved)
            player.addMediaItems(resolved.map { toMediaItem(it, it.track.art?.let { url -> art[url] }) })
            notice = if (resolved.size == 1) "Added to queue" else "Added ${resolved.size} tracks to queue"
        }
    }

    fun addToQueue(track: Track) = addToQueue(listOf(track))

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (Remote.live) {
            Remote.enqueue(tracks, next = true)
            notice = "Playing next on the TV"
            return
        }
        val player = controller ?: return
        scope.launch {
            val resolved = Ia.resolve(tracks, Repo.settings().quality) { Downloads.localUri(it) }
            if (resolved.isEmpty()) {
                error = "No playable audio in that selection"
                return@launch
            }
            resolved.forEach { known[it.track.id] = it.track }
            val at = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
            val art = artworkFor(resolved)
            player.addMediaItems(at, resolved.map { toMediaItem(it, it.track.art?.let { url -> art[url] }) })
            notice = "Playing next"
        }
    }

    fun playNext(track: Track) = playNext(listOf(track))

    fun removeFromQueue(index: Int) {
        if (Remote.live) {
            notice = "Queue editing isn't available while casting"
            return
        }
        val player = controller ?: return
        if (index == player.currentMediaItemIndex) {
            next()
            return
        }
        if (index in 0 until player.mediaItemCount) player.removeMediaItem(index)
    }

    fun moveInQueue(from: Int, to: Int) {
        if (Remote.live) {
            notice = "Queue editing isn't available while casting"
            return
        }
        val player = controller ?: return
        if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount) {
            player.moveMediaItem(from, to)
        }
    }

    fun clearQueue() {
        if (Remote.live) {
            notice = "Queue editing isn't available while casting"
            return
        }
        controller?.clearMediaItems()
    }

    fun jumpTo(index: Int) {
        if (Remote.live) {
            Remote.jumpTo(index)
            return
        }
        val player = controller ?: return
        if (index in 0 until player.mediaItemCount) {
            player.seekToDefaultPosition(index)
            player.play()
        }
    }

    fun queue(): List<QueueItem> {
        if (Remote.live && Remote.queue.isNotEmpty()) {
            return Remote.queue.mapIndexed { index, track ->
                QueueItem(index, track.id, track.title, track.artist, track.art, track.durationMs)
            }
        }
        val player = controller ?: return emptyList()
        return (0 until player.mediaItemCount).mapNotNull { index ->
            val item = player.getMediaItemAt(index)
            val metadata = item.mediaMetadata
            QueueItem(
                index = index,
                mediaId = item.mediaId,
                title = metadata.title?.toString().orEmpty(),
                artist = metadata.artist?.toString().orEmpty(),
                art = known[item.mediaId]?.art ?: metadata.artworkUri?.toString(),
                durationMs = if (index == player.currentMediaItemIndex) player.duration.coerceAtLeast(0) else 0L,
            )
        }
    }

    fun currentTrack(): Track? = state.mediaId?.let { known[it] }

    /** The whole queue as real tracks, so casting can hand it to the TV. */
    fun queueTracks(): List<Track> {
        if (Remote.live && Remote.queue.isNotEmpty()) return Remote.queue
        val player = controller ?: return emptyList()
        return (0 until player.mediaItemCount).mapNotNull { index ->
            player.getMediaItemAt(index).mediaId?.let { known[it] }
        }
    }

    fun currentIndex(): Int = if (Remote.live) state.index else controller?.currentMediaItemIndex ?: 0

    fun pause() {
        runCatching { controller?.pause() }
    }

    // ------------------------------------------------------------------ transport

    fun togglePlayPause() {
        if (Remote.live) {
            Remote.togglePlayPause()
            return
        }
        val player = controller ?: return
        when {
            player.isPlaying -> player.pause()
            player.playbackState == Player.STATE_IDLE -> {
                player.prepare()
                player.play()
            }
            else -> player.play()
        }
    }

    fun next() {
        if (Remote.live) {
            Remote.next()
            return
        }
        val player = controller ?: return
        if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekTo(0, 0)
    }

    fun previous() {
        if (Remote.live) {
            Remote.previous()
            return
        }
        val player = controller ?: return
        if (player.currentPosition > 4000L) player.seekTo(0L) else player.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        if (Remote.live) {
            Remote.seekToMs(positionMs)
            return
        }
        val player = controller ?: return
        val duration = player.duration
        player.seekTo(if (duration > 0) positionMs.coerceIn(0L, duration) else positionMs)
    }

    fun seekToFraction(fraction: Float) {
        if (Remote.live) {
            Remote.seekToFraction(fraction)
            return
        }
        val player = controller ?: return
        val duration = player.duration
        if (duration > 0) player.seekTo((duration * fraction).toLong().coerceIn(0L, duration))
    }

    fun skipForward() {
        val seconds = Repo.settings().skipAheadSec
        if (Remote.live) {
            Remote.seekToMs(state.positionMs + seconds * 1000L)
            return
        }
        val player = controller ?: return
        seekTo(player.currentPosition + seconds * 1000L)
    }

    fun skipBackward() {
        val seconds = Repo.settings().skipBackSec
        if (Remote.live) {
            Remote.seekToMs((state.positionMs - seconds * 1000L).coerceAtLeast(0L))
            return
        }
        val player = controller ?: return
        seekTo((player.currentPosition - seconds * 1000L).coerceAtLeast(0))
    }

    fun toggleShuffle() {
        val player = controller ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val player = controller ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) {
        controller?.let { player ->
            player.setPlaybackSpeed(speed)
            applySpeed(player)
        }
        Repo.updateSettings { it.copy(speed = speed) }
    }

    private fun applySpeed(player: Player? = controller) {
        val speed = Repo.settings().speed
        if (speed > 0f) runCatching { player?.setPlaybackSpeed(speed) }
    }

    // ------------------------------------------------------------------ sleep timer

    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepEndsAt = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            fadeOutAndPause()
            sleepEndsAt = null
        }
        notice = "Sleep timer set for $minutes min"
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        sleepEndsAt = null
        stopAfterTrack = false
    }

    /** Stops when the current track finishes rather than after a countdown. */
    fun stopAtEndOfTrack() {
        sleepJob?.cancel()
        sleepJob = null
        sleepEndsAt = null
        stopAfterTrack = true
        notice = "Sleep timer will stop at the end of this track"
    }

    // ------------------------------------------------------------------ A–B repeat

    /** Marks the start of the section to loop, at the current position. */
    fun setRepeatStart() {
        val track = currentTrack()
        repeatTrackId = track?.id
        val start = positionMs()
        repeatRange = start to (repeatRange?.second ?: 0L)
        notice = "A at ${Ia.formatDuration(start)} \u2014 set B to loop"
    }

    /** Marks the end of the section; playback then loops back to A. */
    fun setRepeatEnd() {
        val start = repeatRange?.first ?: return
        val end = positionMs()
        if (end <= start) {
            notice = "B has to be after A"
            return
        }
        repeatRange = start to end
        notice = "Looping ${Ia.formatDuration(start)}\u2013${Ia.formatDuration(end)}"
    }

    fun clearRepeatRange() {
        repeatRange = null
        repeatTrackId = null
    }

    fun positionMs(): Long = if (Remote.live) state.positionMs else controller?.currentPosition ?: state.positionMs

    private fun enforceRepeatRange(player: Player) {
        val range = repeatRange ?: return
        if (range.second <= range.first) return
        if (player.playbackState != Player.STATE_READY) return
        if (player.currentPosition >= range.second) player.seekTo(range.first)
    }

    // ------------------------------------------------------------------ queue intelligence

    /** Removes a second copy of the same song from the queue, keeping the current item. */
    fun removeQueueDuplicates(): Int {
        if (Remote.live) return 0
        val player = controller ?: return 0
        val seen = HashSet<String>()
        val current = player.currentMediaItemIndex
        val remove = ArrayList<Int>()
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            val track = known[item.mediaId]
            val key = track?.let { dedupeTrackKey(it.title, it.artist) } ?: item.mediaId
            if (index == current) {
                seen.add(key)
                continue
            }
            if (!seen.add(key)) remove.add(index)
        }
        remove.sortedDescending().forEach { player.removeMediaItem(it) }
        if (remove.isNotEmpty()) notice = "Removed ${remove.size} duplicate${if (remove.size == 1) "" else "s"} from the queue"
        return remove.size
    }

    /** Groups the queue around the current song: same artist and genre first, then the rest. */
    fun sortQueueSmartly() {
        if (Remote.live) return
        val player = controller ?: return
        if (player.mediaItemCount < 3) return
        val current = player.currentMediaItemIndex
        val seed = known[player.getMediaItemAt(current).mediaId]
        val rows = (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)
            val track = known[item.mediaId]
            QueueRow(
                index = index,
                id = item.mediaId.orEmpty(),
                artist = track?.artist.orEmpty(),
                genre = track?.genre.orEmpty(),
                title = track?.title.orEmpty(),
            )
        }
        val ordered = rows.sortedWith(
            compareBy<QueueRow>(
                { if (it.index == current) 0 else 1 },
                { if (seed != null && it.genre.isNotBlank() && it.genre == seed.genre) 0 else 1 },
                { if (seed != null && it.artist.equals(seed.artist, true)) 0 else 1 },
                { it.artist.lowercase() },
                { it.title.lowercase() },
            ),
        )
        // Walk the target order and move each song into place, preserving playback position.
        ordered.forEachIndexed { target, row ->
            if (target == current) return@forEachIndexed
            val at = (target until player.mediaItemCount).firstOrNull { index ->
                player.getMediaItemAt(index).mediaId == row.id
            } ?: return@forEachIndexed
            if (at != target) player.moveMediaItem(at, target)
        }
        notice = "Queue sorted around what is playing"
    }

    /**
     * Sleep timer ride-down. The fade itself belongs to [AudioEnvelope], which owns the real
     * player's volume; it also pauses once it reaches zero.
     */
    private fun fadeOutAndPause() {
        if (AudioEnvelope.pauseWithFade()) return
        runCatching { controller?.pause() }
    }

    // ------------------------------------------------------------------ bookmarks + diagnostics

    /** Saves the current position under a name; long-form items can hold many. */
    fun addBookmark(label: String) {
        val track = currentTrack() ?: run {
            notice = "Play something first"
            return
        }
        val player = controller
        val position = if (Remote.live) state.positionMs else player?.currentPosition ?: state.positionMs
        val duration = if (Remote.live) state.durationMs else player?.duration?.coerceAtLeast(0L) ?: state.durationMs
        Repo.addBookmark(
            PlaybackBookmark(
                id = java.util.UUID.randomUUID().toString(),
                releaseId = track.releaseId,
                trackId = track.id,
                trackTitle = track.title,
                positionMs = position.coerceAtLeast(0L),
                durationMs = duration.coerceAtLeast(0L),
                art = track.art,
                label = label.ifBlank { "Bookmark" }.take(40),
            ),
        )
        notice = "Bookmark saved at ${Ia.formatDuration(position.coerceAtLeast(0L))}"
    }

    fun bookmarksForCurrent(): List<PlaybackBookmark> =
        currentTrack()?.let { Repo.bookmarksFor(it.releaseId) }.orEmpty()

    fun diagnostics(): PlaybackDiagnostics? {
        val player = controller ?: return null
        val item = player.currentMediaItem ?: return null
        if (item.mediaId.isNullOrBlank()) return null
        var mime = ""
        var codec = ""
        var bitrate = 0
        var rate = 0
        var channels = 0
        runCatching {
            val tracks = player.currentTracks
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO || group.length == 0) continue
                val format = group.getTrackFormat(0)
                mime = format.sampleMimeType.orEmpty()
                codec = format.codecs.orEmpty()
                bitrate = format.bitrate ?: 0
                rate = format.sampleRate
                channels = format.channelCount
                break
            }
        }
        val uri = item.localConfiguration?.uri?.toString().orEmpty()
        val host = runCatching { android.net.Uri.parse(uri).host }.getOrNull().orEmpty()
        val settings = Repo.settings()
        return PlaybackDiagnostics(
            title = player.mediaMetadata.title?.toString().orEmpty(),
            uri = uri,
            host = host,
            mimeType = mime,
            codec = codec,
            bitrateKbps = bitrate / 1000,
            sampleRateHz = rate,
            channels = channels,
            qualitySetting = settings.quality,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            bufferedMs = player.bufferedPosition.coerceAtLeast(0L),
            isPlaying = player.isPlaying,
            seamless = settings.seamless,
            crossfadeSeconds = settings.crossfadeSeconds,
            normalise = settings.normalise,
        )
    }

    // ------------------------------------------------------------------ radio

    private fun maybeExtendQueue(track: Track) {
        val settings = Repo.settings()
        if (!settings.autoplay || radioFilling) return
        val player = controller ?: return
        if (player.mediaItemCount == 0) return
        if (player.currentMediaItemIndex < player.mediaItemCount - 2) return
        if (lastAutoplayId == track.id) return
        lastAutoplayId = track.id
        radioFilling = true
        scope.launch {
            try {
                // Queue intelligence: never add a song that is already queued, and when smart
                // queueing is on, skip another upload of a song the queue already holds.
                val inQueue = (0 until player.mediaItemCount)
                    .mapNotNull { player.getMediaItemAt(it).mediaId }
                    .toSet()
                val queuedKeys = inQueue.mapNotNull { known[it] }
                    .map { dedupeTrackKey(it.title, it.artist) }
                    .toSet()
                val related = Ia.radio(track, 20).filter { candidate ->
                    if (candidate.id == track.id || candidate.id in inQueue) return@filter false
                    if (!settings.smartQueue) return@filter true
                    dedupeTrackKey(candidate.title, candidate.artist) !in queuedKeys
                }.take(12)
                if (related.isEmpty()) return@launch
                val resolved = Ia.resolve(related, settings.quality) { Downloads.localUri(it) }
                if (resolved.isEmpty()) return@launch
                resolved.forEach { known[it.track.id] = it.track }
                val art = artworkFor(resolved)
                player.addMediaItems(resolved.map { toMediaItem(it, it.track.art?.let { url -> art[url] }) })
                notice = "Autoplay added ${resolved.size} related recordings"
            } catch (_: Exception) {
                // Autoplay is best-effort; a failed radio lookup must not interrupt playback.
            } finally {
                radioFilling = false
            }
        }
    }

    fun startRadio(track: Track) {
        scope.launch {
            preparing = true
            try {
                // Radio starts from what the listener already owns: their own likes, history and
                // downloads rank first, then the Archive widens it by subject and creator.
                val local = Recommend.similar(track, Recommend.localPool(Repo.state.value), 8)
                val related = Ia.radio(track, 20)
                val queue = (local + related).distinctBy { it.id }
                if (queue.isEmpty()) {
                    error = "Couldn't find related recordings"
                    return@launch
                }
                playTracks(listOf(track) + queue, 0, false, "Radio • ${track.title}")
            } finally {
                preparing = false
            }
        }
    }

    /**
     * When a derivative 404s, is restricted or uses a codec ExoPlayer rejects, swap the
     * current item for the next encode of the same recording instead of stopping.
     */
    private fun tryAlternative(track: Track): Boolean {
        val player = controller ?: return false
        if (recovering) return true
        recovering = true
        val position = player.currentPosition.coerceAtLeast(0L)
        val index = player.currentMediaItemIndex
        val local = player.currentMediaItem?.localConfiguration?.uri?.scheme == "file"
        scope.launch {
            try {
                val list = alternatives.getOrPut(track.id) {
                    runCatching { Ia.streamCandidates(track, Repo.settings().quality) }.getOrDefault(emptyList())
                }
                val used = attempts[track.id] ?: if (local) -1 else 0
                val next = list.getOrNull(used + 1)
                if (next == null) {
                    error = "Skipped \u201C${track.title}\u201D \u2014 no playable stream in the Archive item."
                    skipBrokenTrack()
                    return@launch
                }
                attempts[track.id] = used + 1
                if (index in 0 until player.mediaItemCount) {
                    val currentArt = player.currentMediaItem?.mediaMetadata?.artworkData
                    player.replaceMediaItem(index, toMediaItem(PlayableTrack(track, next.url, next.mimeType), currentArt))
                    player.seekTo(index, position)
                    player.prepare()
                    player.play()
                    notice = "Retrying \u201C${track.title}\u201D as ${next.format.ifBlank { "another encode" }}"
                }
            } catch (e: Exception) {
                error = e.message ?: "Couldn't recover playback"
            } finally {
                recovering = false
            }
        }
        return true
    }

    private fun skipBrokenTrack() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
        } else {
            player.pause()
        }
    }

    // ------------------------------------------------------------------ session persistence

    fun restoreSaved() {
        val player = controller ?: return
        restored = false
        restoreSession(player)
    }

    private fun restoreSession(player: MediaController) {
        if (restored) return
        restored = true
        val snapshot = Repo.playbackSnapshot()
        if (snapshot.tracks.isEmpty()) return
        scope.launch {
            try {
                val settings = Repo.settings()
                val offline = settings.offlineMode || !Net.online.value
                val resolved = Ia.resolve(snapshot.tracks, settings.quality, localOnly = offline) { Downloads.localUri(it) }
                if (resolved.isEmpty()) return@launch
                resolved.forEach { known[it.track.id] = it.track }
                val wanted = snapshot.track?.id
                val index = resolved.indexOfFirst { it.track.id == wanted }
                    .let { if (it >= 0) it else snapshot.index.coerceIn(0, resolved.lastIndex) }
                val art = artworkFor(resolved)
                player.setMediaItems(
                    resolved.map { toMediaItem(it, it.track.art?.let { url -> art[url] }) },
                    index,
                    snapshot.positionMs.coerceAtLeast(0L),
                )
                player.shuffleModeEnabled = snapshot.shuffle
                player.repeatMode = snapshot.repeatMode
                player.prepare()
                state = state.copy(queueTitle = snapshot.queueTitle, queueKey = snapshot.queueKey)
                notice = "Picked up where you left off"
            } catch (_: Exception) {
                // A saved queue that can no longer be resolved just stays paused.
            }
        }
    }

    private fun isLongForm(track: Track): Boolean =
        track.kind == Kinds.AUDIOBOOK || track.kind == Kinds.PODCAST || state.durationMs > 20 * 60_000L

    private fun persistProgress(player: Player, force: Boolean = false) {
        if (player.mediaItemCount == 0) return
        val now = System.currentTimeMillis()
        // Every save serialises the whole library, so it is deliberately unhurried: ten
        // seconds of position drift costs nothing when resuming and keeps the disk quiet.
        if (!force && now - lastSaved < 10_000L) return
        lastSaved = now
        val tracks = (0 until player.mediaItemCount).mapNotNull { index ->
            player.getMediaItemAt(index).mediaId?.let { known[it] }
        }
        if (tracks.isEmpty()) return
        val current = currentTrack()
        val bookmark = if (current != null && isLongForm(current)) {
            PlaybackBookmark(
                id = "auto:${current.releaseId}",
                releaseId = current.releaseId,
                trackId = current.id,
                trackTitle = current.title,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                art = current.art,
                updated = now,
                label = "",
            )
        } else null
        Repo.saveProgress(
            PlaybackSnapshot(
                tracks = tracks,
                index = player.currentMediaItemIndex,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                queueTitle = state.queueTitle,
                queueKey = state.queueKey,
                updated = now,
            ),
            bookmark,
        )
    }

    fun clearError() {
        error = null
    }

    fun clearNotice() {
        notice = null
    }

    fun equalizerSession(): Int = AudioFx.session

    /**
     * Fetches the cover images for a resolved queue, one per release, so the lock screen
     * and One UI media panel get the album art. Bounded so slow art never blocks playback.
     */
    private suspend fun artworkFor(playables: List<PlayableTrack>): Map<String, ByteArray?> {
        val urls = playables.mapNotNull { it.track.art }.distinct().take(8)
        if (urls.isEmpty()) return emptyMap()
        return coroutineScope {
            urls.map { url ->
                async { url to withTimeoutOrNull(3_500) { ArtworkBytes.load(context, url) } }
            }.awaitAll().toMap()
        }
    }

    private fun toMediaItem(playable: PlayableTrack, art: ByteArray? = null): MediaItem {
        val track = playable.track
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist.ifBlank { track.album })
            .setAlbumTitle(track.album)
            .setTrackNumber(track.trackNo.takeIf { it > 0 })
            .setExtras(TrackExtras.pack(track))
            .apply {
                if (art != null) {
                    setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                } else {
                    track.art?.let { setArtworkUri(it.toUri()) }
                }
            }
            .build()
        val builder = MediaItem.Builder()
            .setUri(playable.uri)
            .setMediaId(track.id)
            .setMediaMetadata(metadata)
        // Only pin a MIME type when we actually know it; a wrong guess forces the wrong extractor.
        if (playable.mimeType.isNotBlank()) builder.setMimeType(playable.mimeType)
        return builder.build()
    }
}
