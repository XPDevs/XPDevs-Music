package app.spotless.mobile.playback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.spotless.mobile.data.Repo
import kotlin.math.abs

/**
 * The volume envelope of the real player.
 *
 * Crossfade used to be computed from a 400 ms UI poll, which meant it only ran while the
 * activity was alive and stepped in visible jumps. This lives in the service instead: it holds
 * the player itself, so a fade still happens with the screen off, and it ticks at ~25 fps only
 * while a fade is actually in progress (a slow poll otherwise).
 *
 * The envelope is derived from the playback position rather than from a stopwatch, so seeking,
 * pausing and buffering can never leave the volume stuck halfway: leave the fade window and it
 * is back at full volume on the next tick.
 */
@UnstableApi
object AudioEnvelope {

    /** Tick rate while a fade is in progress: smooth, but cheap. */
    private const val FADING_MS = 40L

    /** Tick rate otherwise: just enough to notice the fade-out window opening. */
    private const val IDLE_MS = 220L

    /** Silence inserted between tracks when seamless playback is switched off. */
    private const val GAP_MS = 260L
    private const val GAP_RAMP_MS = 180L

    /** Sleep timer ride-down. */
    private const val SLEEP_FADE_MS = 900L

    private const val EPSILON = 0.004f

    /**
     * A crossfade join never reaches silence. The outgoing track rides down to this level and
     * the incoming one starts there, so the two meet at the same volume instead of leaving a
     * hole between them. A plain fade-in (no crossfade set) still starts from zero.
     */
    private const val CROSSFADE_FLOOR = 0.35f

    private val main = Handler(Looper.getMainLooper())

    private var player: Player? = null
    private var itemStartedAt = 0L
    private var applied = 1f
    private var ticking = false

    private var ducking = false
    private var duckStartedAt = 0L
    private var duckFrom = 1f

    val bound: Boolean get() = player != null

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            itemStartedAt = SystemClock.elapsedRealtime()
            // A new item always starts at full volume; the fade-in then ramps it up.
            if (!ducking) {
                applied = 1f
                runCatching { player?.volume = 1f }
            }
            if (player?.isPlaying == true) start()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                start()
            } else {
                stop()
                ducking = false
                set(1f)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                ducking = false
                stop()
                set(1f)
            }
        }
    }

    fun bind(target: Player) {
        if (player === target) return
        unbind()
        player = target
        itemStartedAt = SystemClock.elapsedRealtime()
        applied = 1f
        runCatching { target.volume = 1f }
        target.addListener(listener)
        if (target.isPlaying) start()
    }

    fun unbind() {
        player?.let { target -> runCatching { target.removeListener(listener) } }
        player = null
        stop()
        ducking = false
        applied = 1f
    }

    /**
     * Sleep timer: rides the current volume down, then pauses the player. Returns false when
     * no player is attached so the caller can fall back to a plain pause.
     */
    fun pauseWithFade(): Boolean {
        val target = player ?: return false
        if (!target.isPlaying) {
            runCatching { target.pause() }
            return true
        }
        ducking = true
        duckFrom = applied.coerceIn(0f, 1f)
        duckStartedAt = SystemClock.elapsedRealtime()
        forceStart()
        return true
    }

    /** True only when a fade, a crossfade or the deliberate gap is actually configured. */
    private fun wanted(): Boolean {
        val settings = Repo.settings()
        return settings.crossfadeSeconds > 0 || settings.fadeSeconds > 0 || !settings.seamless
    }

    private fun start() {
        if (!wanted()) return
        forceStart()
    }

    private fun forceStart() {
        if (ticking) return
        ticking = true
        main.post(ticker)
    }

    private fun stop() {
        ticking = false
        main.removeCallbacks(ticker)
    }

    private fun schedule(delayMs: Long) {
        ticking = true
        main.postDelayed(ticker, delayMs)
    }

    private val ticker = object : Runnable {
        override fun run() {
            ticking = false
            val target = player ?: return

            if (ducking) {
                val elapsed = SystemClock.elapsedRealtime() - duckStartedAt
                if (elapsed >= SLEEP_FADE_MS) {
                    ducking = false
                    set(0f)
                    runCatching { target.pause() }
                    set(1f)
                    return
                }
                set(duckFrom * (1f - elapsed / SLEEP_FADE_MS.toFloat()))
                schedule(FADING_MS)
                return
            }

            if (!target.isPlaying) return
            // Fades switched off mid-track: stop the loop rather than wake up for nothing.
            if (!wanted()) return
            val volume = envelope(target)
            set(volume)
            schedule(if (volume < 0.995f || headingIntoFade(target)) FADING_MS else IDLE_MS)
        }
    }

    private fun set(volume: Float) {
        val target = player ?: return
        val clamped = volume.coerceIn(0f, 1f)
        if (abs(clamped - applied) < EPSILON) return
        applied = clamped
        runCatching { target.volume = clamped }
    }

    /** True when the crossfade window has just opened, so the ticker should speed up. */
    private fun headingIntoFade(target: Player): Boolean {
        val seconds = Repo.settings().crossfadeSeconds
        if (seconds <= 0) return false
        val duration = target.duration
        if (duration <= 0) return false
        return duration - target.currentPosition <= seconds * 1000L + IDLE_MS
    }

    private fun envelope(target: Player): Float {
        val settings = Repo.settings()
        val crossfade = settings.crossfadeSeconds * 1000L
        val fadeIn = maxOf(settings.fadeSeconds, settings.crossfadeSeconds) * 1000L

        val position = target.currentPosition.coerceAtLeast(0L)
        val duration = target.duration
        // With a crossfade configured both halves are blends and stay above silence.
        val floor = if (crossfade > 0L) CROSSFADE_FLOOR else 0f
        var volume = 1f

        // Incoming track: rise over the fade window.
        if (fadeIn > 0L && position < fadeIn) {
            volume = minOf(volume, blend(position.toFloat() / fadeIn, floor))
        }

        // Outgoing track: fall over the last crossfade seconds, but only when something
        // actually follows. A single track, or repeat-one, must not fade to nothing.
        val fadesOut = crossfade > 0L &&
            duration > 0L &&
            target.repeatMode != Player.REPEAT_MODE_ONE &&
            target.hasNextMediaItem()
        if (fadesOut) {
            val remaining = duration - position
            if (remaining in 0..crossfade) {
                volume = minOf(volume, blend(remaining.toFloat() / crossfade, floor))
            }
        }

        // Seamless off: a real gap at the join, which is what makes the toggle audible.
        if (!settings.seamless && crossfade == 0L && fadeIn == 0L) {
            val since = SystemClock.elapsedRealtime() - itemStartedAt
            volume = minOf(
                volume,
                when {
                    since < GAP_MS -> 0f
                    since < GAP_MS + GAP_RAMP_MS -> (since - GAP_MS).toFloat() / GAP_RAMP_MS
                    else -> 1f
                },
            )
        }

        return volume.coerceIn(0f, 1f)
    }

    /** Smoothstep from [floor] to full volume: 0 at the join, 1 at the far end of the window. */
    private fun blend(progress: Float, floor: Float): Float {
        val x = progress.coerceIn(0f, 1f)
        val eased = x * x * (3f - 2f * x)
        return (floor + (1f - floor) * eased).coerceIn(0f, 1f)
    }
}
