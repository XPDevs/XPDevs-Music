package app.spotless.mobile.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import app.spotless.mobile.MainActivity
import app.spotless.mobile.R
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.TrackExtras
import app.spotless.mobile.widget.NowPlayingWidget
import app.spotless.mobile.net.Ia
import app.spotless.mobile.net.ReplayGain
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Background playback for archive.org streams and downloaded files. Media3 owns the
 * notification, lock screen controls and audio focus; the notification carries cover art,
 * title/artist/album, a seek bar, transport controls and a Liked Songs heart, which is what
 * One UI 9 shows in its media panel and live notification.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer

    /** Last state the notification buttons were built for, so they are not repainted needlessly. */
    private var buttonSignature = ""

    private val likeCommand = SessionCommand(ACTION_LIKE, Bundle.EMPTY)
    private val shuffleCommand = SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY)
    private val repeatCommand = SessionCommand(ACTION_REPEAT, Bundle.EMPTY)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        // The service can be the first component to touch Repo (e.g. resume from the panel).
        Repo.init(this)
        // The channel has to exist before the first frame of audio, or the media card has
        // nowhere to render on Android 8+.
        PlaybackNotifications.ensureChannel(this)
        // The service can be started from the notification or the widget before any screen
        // exists, so downloads must be readable from here too.
        Downloads.init(this)
        StreamCache.init(this, Repo.settings().streamCacheMb.toLong())

        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val remote = OkHttpDataSource.Factory(http)
            .setUserAgent(Ia.USER_AGENT)
            .setDefaultRequestProperties(mapOf("Accept-Language" to "en-US,en;q=0.9"))

        // Downloaded tracks are file:// or content:// URIs; OkHttp alone cannot open those,
        // which is why offline songs refused to play. DefaultDataSource routes local
        // schemes itself and hands https:// to OkHttp (through the streaming cache).
        val dataSource = DefaultDataSource.Factory(this, StreamCache.wrap(remote))

        // Tighter buffering so the next item is ready before the current one ends: that is
        // what makes a seamless (gapless) join possible, and it also shortens starts.
        // 60 s of forward buffer is plenty for archive.org even on FLAC, and every second of
        // buffer is held in RAM, so this stays deliberately modest.
        val loadControl = DefaultLoadControl.Builder()
            // Start playing as soon as ~750 ms is ready, then keep a deep reserve: archive.org
            // can stall mid-song, and 90 s of look-ahead hides that without a rebuffer.
            .setBufferDurationsMs(15_000, 90_000, 750, 1_500)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()

        // Crossfade, start fades and the gapless gap are driven here, on the player that
        // actually makes sound, so they keep working with the screen off.
        AudioEnvelope.bind(player)

        // Silence skipping is a decoder flag, not an audio effect, so it is set straight on the
        // player; the settings collector below keeps it in step with the toggle.
        player.skipSilenceEnabled = Repo.settings().skipSilence

        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager
        val sessionId = runCatching { audioManager?.generateAudioSessionId() ?: 0 }.getOrDefault(0)
        if (sessionId != 0) {
            player.setAudioSessionId(sessionId)
            AudioFx.attach(sessionId)
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(PlaybackNotifications.CHANNEL_ID)
                .setChannelName(R.string.playback_channel)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification) },
        )

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val buttons = notificationButtons(session.player)
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(notificationCommands())
                    .setCustomLayout(buttons)
                    // API 33+ (and One UI's Now Bar) builds its media card from these
                    // preferences, not from the custom layout, so both are kept in sync.
                    .setMediaButtonPreferences(buttons)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    ACTION_LIKE -> currentTrack(session.player)?.let { track ->
                        Repo.toggleLike(track)
                        refreshButtons(session)
                    }
                    ACTION_SHUFFLE -> {
                        val player = session.player
                        player.shuffleModeEnabled = !player.shuffleModeEnabled
                        refreshButtons(session)
                    }
                    ACTION_REPEAT -> {
                        val player = session.player
                        player.repeatMode = when (player.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                        refreshButtons(session)
                    }
                    else -> return super.onCustomCommand(session, controller, customCommand, args)
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(callback)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                session?.let { active -> refreshButtons(active) }
                applyTrackGain(mediaItem)
                publishWidget(mediaItem)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                publishWidget(player.currentMediaItem)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                    session?.let { active -> refreshButtons(active) }
                    publishWidget(player.currentMediaItem)
                }
            }
        })

        // Liking from inside the app has to repaint the heart in the notification.
        scope.launch {
            Repo.state.collect { state ->
                session?.let { active -> refreshButtons(active) }
                val skip = state.settings.skipSilence
                if (player.skipSilenceEnabled != skip) player.skipSilenceEnabled = skip
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = session?.player
        if (active == null || !active.playWhenReady || active.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        AudioEnvelope.unbind()
        session?.let { active ->
            active.player.release()
            active.release()
        }
        session = null
        AudioFx.release()
        super.onDestroy()
    }

    private fun currentTrack(player: Player): Track? =
        TrackExtras.unpack(player.currentMediaItem?.mediaMetadata?.extras)

    /** Keeps the home-screen widget in step with the session without waking a second player. */
    private fun publishWidget(mediaItem: MediaItem?) {
        val metadata = mediaItem?.mediaMetadata
        val track = TrackExtras.unpack(metadata?.extras)
        val title = metadata?.title?.toString().orEmpty().ifBlank { track?.title.orEmpty() }
        val artist = metadata?.artist?.toString().orEmpty().ifBlank { track?.artist.orEmpty() }
        NowPlayingWidget.update(this, title, artist, player.isPlaying)
    }

    /**
     * Normalisation follows each recording rather than one global guess: the ReplayGain value in
     * the stream's ID3 tag is read once per track (Range request, cached) and handed to the
     * LoudnessEnhancer on top of the listener's own gain. Off simply leaves the offset at zero.
     */
    private fun applyTrackGain(mediaItem: MediaItem?) {
        if (!Repo.settings().normalise) {
            AudioFx.setTrackGain(null)
            return
        }
        val item = mediaItem ?: return
        val track = TrackExtras.unpack(item.mediaMetadata.extras) ?: return
        val url = item.localConfiguration?.uri?.toString() ?: return
        scope.launch {
            val gain = ReplayGain.trackGain(track.id, url)
            AudioFx.setTrackGain(gain)
        }
    }

    /** Custom commands have to be advertised, or the platform drops the buttons. */
    private fun notificationCommands(): SessionCommands =
        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            .add(likeCommand)
            .add(shuffleCommand)
            .add(repeatCommand)
            .build()

    /**
     * Repaints the notification buttons only when what they show actually changed. Library
     * edits and settings sliders emit state constantly, and republishing the preferences each
     * time makes One UI's media card rebuild for no reason.
     */
    private fun refreshButtons(session: MediaSession) {
        val player = session.player
        val track = currentTrack(player)
        val signature = player.shuffleModeEnabled.toString() + "/" + player.repeatMode + "/" +
            track?.id + "/" + (track != null && Repo.isLiked(track))
        if (signature == buttonSignature) return
        buttonSignature = signature
        val buttons = notificationButtons(player)
        runCatching {
            session.setCustomLayout(buttons)
            session.setMediaButtonPreferences(buttons)
        }
    }

    /**
     * Notification and lock screen controls.
     *
     * A media card only has five button slots and play/pause plus previous/next already take
     * three of them, so a fourth and fifth button is all that survives. Shuffle and repeat are
     * therefore declared first and pinned to the back/forward secondary slots, which is what
     * keeps them on One UI 9's Now Bar and in the expanded notification. The heart is declared
     * last in the overflow slot so it can never push either of them out.
     *
     * Icons follow the real player state, so a shuffle toggled inside the app shows here too.
     */
    private fun notificationButtons(player: Player): List<CommandButton> {
        val track = currentTrack(player)
        val liked = track != null && Repo.isLiked(track)
        val shuffle = CommandButton.Builder(
            if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
        )
            .setDisplayName(if (player.shuffleModeEnabled) "Shuffle on" else "Shuffle off")
            .setSessionCommand(shuffleCommand)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build()
        val repeat = CommandButton.Builder(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                else -> CommandButton.ICON_REPEAT_OFF
            },
        )
            .setDisplayName(
                when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "Repeat one"
                    Player.REPEAT_MODE_ALL -> "Repeat all"
                    else -> "Repeat off"
                },
            )
            .setSessionCommand(repeatCommand)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
            .build()
        val like = CommandButton.Builder(
            if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
        )
            .setDisplayName(if (liked) "Remove from Liked Songs" else "Save to Liked Songs")
            .setSessionCommand(likeCommand)
            .setEnabled(track != null)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
        return listOf(shuffle, repeat, like)
    }

    private companion object {
        const val ACTION_LIKE = "app.spotless.mobile.LIKE"
        const val ACTION_SHUFFLE = "app.spotless.mobile.SHUFFLE"
        const val ACTION_REPEAT = "app.spotless.mobile.REPEAT"
    }
}
