package app.spotless.mobile.ui

import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia

/**
 * Experimental: the Archive's own `<audio file name>-itemvideo.mp4` sibling behind the player,
 * with the sound switched off and only its opening seconds looping.
 *
 * The surface fills the whole player and the decoder crops to it, so the video is cut for a phone
 * screen instead of sitting letterboxed in a smaller box. The clip length comes from Settings.
 *
 * The video player is separate from playback on purpose: it is muted, loops, never takes audio
 * focus and is released the moment the player closes, so it cannot change what is heard.
 */
@UnstableApi
@Composable
fun VideoBackdrop(
    track: Track,
    modifier: Modifier = Modifier,
    clipMs: Long = 3_000L,
    onVisibilityChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    var url by remember(track.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(track.id) {
        url = runCatching { Ia.videoUrl(track) }.getOrNull()
    }

    val resolved = url ?: return
    val player = remember {
        runCatching {
            ExoPlayer.Builder(context).build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
                // Fill the surface and crop the overflow: no letterboxed box on a tall phone.
                setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
            }
        }.getOrNull()
    } ?: return

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = onVisibilityChanged(true)
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            onVisibilityChanged(false)
            runCatching { player.release() }
        }
    }

    LaunchedEffect(resolved, clipMs) {
        onVisibilityChanged(false)
        val clip = MediaItem.Builder()
            .setUri(resolved)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setEndPositionMs(clipMs.coerceIn(2_000L, 15_000L))
                    .build(),
            )
            .build()
        runCatching {
            player.setMediaItem(clip)
            player.prepare()
            player.play()
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).also { view ->
                runCatching {
                    player.setVideoSurfaceView(view)
                    player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}
