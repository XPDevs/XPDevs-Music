package app.spotless.mobile.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.cast.Cast
import app.spotless.mobile.cast.Remote
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Kinds
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import app.spotless.mobile.net.LyricsApi
import app.spotless.mobile.net.Wikidata
import kotlinx.coroutines.launch
import android.content.res.Configuration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import java.io.File

/** Copies a picked image beside the library so a custom cover needs no photo permission. */
private fun importCover(context: Context, trackId: String, uri: Uri): String? {
    val dir = File(context.filesDir, "covers").apply { mkdirs() }
    val target = File(dir, "${Integer.toHexString(trackId.hashCode())}.jpg")
    val copied = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
            true
        } ?: false
    }.getOrDefault(false)
    if (!copied) {
        runCatching { target.delete() }
        return null
    }
    return target.absolutePath
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(
    state: PlayerState,
    playback: PlaybackHandle,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onClose: () -> Unit,
    onOpenQueue: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenRelease: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCast: () -> Unit = {},
    /** Navigates to whatever the queue was started from (playlist, album, artist…). */
    onOpenSource: (String) -> Unit = {},
    /** Long-pressing the cover opens the same song menu the rest of the app uses. */
    onLongPressArt: (Track) -> Unit = {},
) {
    val context = LocalContext.current
    val library by Repo.state.collectAsState()
    val track = playback.currentTrack()
    // A picked image is copied into the app's own storage, so the cover survives without
    // photo-library permission and is still there after a restart.
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val selected = playback.currentTrack()
        if (uri != null && selected != null) {
            val saved = importCover(context, selected.id, uri)
            if (saved != null) {
                Repo.setCover(selected.id, saved)
                Ui.toast("Cover image set")
            } else {
                Ui.toast("Could not read that image")
            }
        }
    }
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var diagnostics by remember { mutableStateOf<PlaybackDiagnostics?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    var showBookmark by remember { mutableStateOf(false) }
    var bookmarkLabel by remember { mutableStateOf("") }
    var previewFraction by remember { mutableStateOf<Float?>(null) }

    val dragOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // Landscape has far less height than the portrait layout needs, so the content scrolls
    // instead of pushing the transport controls off the screen.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scrollState = rememberScrollState()
    val dismissThreshold = with(density) { 170.dp.toPx() }

    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.93f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 260f),
        label = "artScale",
    )
    // Experimental video backdrop: a muted Archive video instead of the plain gradient.
    val videoBackdrop = library.settings.videoBackdrop
    val videoSeconds = library.settings.videoBackdropSeconds.coerceIn(2, 15)
    // Set once the video has actually painted a frame, so the cover can step aside only then.
    var videoShowing by remember(state.mediaId, videoBackdrop) { mutableStateOf(false) }
    // Immersive video view: tapping the backdrop hides every control except what matters.
    var immersive by remember(state.mediaId, videoShowing) { mutableStateOf(false) }
    LaunchedEffect(videoShowing) { if (!videoShowing) immersive = false }
    val likeScale by animateFloatAsState(
        targetValue = if (liked) 1f else 0.9f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 620f),
        label = "npLike",
    )
    val shownFraction = previewFraction ?: state.progress
    val palette = paletteFor(state.mediaId ?: state.title)
    val downloaded = track != null && Downloads.isDownloaded(track.id)
    val coverPath = track?.let { Repo.coverFor(it.id) }
    val displayArt = remember(coverPath, state.art) {
        coverPath?.let { Uri.fromFile(File(it)).toString() } ?: state.art
    }
    // Only queues that were started from a real destination get a link back to it.
    val sourceLink = state.queueKey.takeIf { it.isNotBlank() }
    val sourceLabel = when {
        sourceLink == null -> "Playing from"
        sourceLink.startsWith(QueueKey.PLAYLIST) -> "Playing from playlist"
        sourceLink.startsWith(QueueKey.RELEASE) -> "Playing from album"
        sourceLink.startsWith(QueueKey.ARTIST) -> "Playing from artist"
        sourceLink == QueueKey.LIKED -> "Playing from liked songs"
        sourceLink == QueueKey.DOWNLOADS -> "Playing from downloads"
        else -> "Playing from"
    }

    val sleepRemaining = remember(state.positionMs, playback.sleepEndsAt) {
        playback.sleepEndsAt?.let { ((it - System.currentTimeMillis()) / 1000).coerceAtLeast(0) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, dragOffset.value.roundToInt()) }
            .pointerInput(videoShowing) {
                if (videoShowing) {
                    detectTapGestures { immersive = !immersive }
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (dragOffset.value > dismissThreshold) onClose()
                            else dragOffset.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f))
                        }
                    },
                    onVerticalDrag = { _, amount ->
                        scope.launch { dragOffset.snapTo((dragOffset.value + amount).coerceAtLeast(0f)) }
                    },
                )
            }
            .background(Brush.verticalGradient(palette)),
    ) {
        // Sits behind everything, carries no sound, and crops itself to the phone screen.
        if (videoBackdrop && track != null) {
            VideoBackdrop(
                track = track,
                clipMs = videoSeconds * 1000L,
                onVisibilityChanged = { videoShowing = it },
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (videoShowing) 0.38f else 0.5f)))
        }
        // Ambient glow: keeps the artwork edge from meeting a flat background.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(palette.first().copy(alpha = 0.55f), Color.Transparent),
                    ),
                ),
        )
        AnimatedVisibility(
            visible = !immersive,
            enter = fadeIn(tween(260)) + scaleIn(initialScale = 0.98f, animationSpec = tween(260)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.98f, animationSpec = tween(180)),
        ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(if (landscape) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(horizontal = 20.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimise player",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (Remote.live) "Casting to ${Remote.deviceName ?: "device"}" else sourceLabel,
                        color = if (Remote.live) Accent else wash(0.62f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (sourceLink != null) Modifier.clickable { onOpenSource(sourceLink) }
                                else Modifier,
                            )
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.queueTitle.ifBlank { "Your library" },
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (sourceLink != null) {
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Open what is playing",
                                tint = TextPrimary.copy(alpha = 0.5f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onOpenCast, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = if (Remote.live) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        contentDescription = "Cast to a device",
                        tint = if (Remote.live) Accent else TextPrimary,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(onClick = { showMore = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.MoreVert, "More", tint = TextPrimary, modifier = Modifier.size(21.dp))
                }
            }

            Spacer(Modifier.height(6.dp))
            BoxWithConstraints(
                Modifier
                    .then(if (landscape) Modifier.height(190.dp) else Modifier.weight(1f))
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                // Square, but never taller than the space the layout actually has: this keeps
                // the controls on screen on short displays and leaves air on tall ones.
                val side = minOf(maxWidth, maxHeight * 0.92f)
                if (!videoShowing) {
                AnimatedContent(
                    targetState = displayArt,
                    transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(240)) },
                    modifier = Modifier
                        .semantics {
                            contentDescription = "Cover art for ${state.title}. Long press for song options"
                        }
                        .pointerInput(state.mediaId) {
                            detectTapGestures(onLongPress = { track?.let(onLongPressArt) })
                        },
                    label = "npArtwork",
                ) { art ->
                    Artwork(
                        url = art,
                        size = side,
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = artScale
                                scaleY = artScale
                            }
                            // Flat cover with a hairline edge, like the reference player.
                            .border(1.dp, wash(0.06f), RoundedCornerShape(12.dp)),
                        corner = 12.dp,
                        seed = state.title,
                    )
                }
                }
            }
            Spacer(Modifier.height(8.dp))

            // The lyric pill sits closer to the artwork, off the dead centre of the screen.
            LyricsPeek(track = track, positionMs = state.positionMs) { showLyrics = true }
            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!videoShowing) {
                Box {
                    Artwork(
                        displayArt,
                        46.dp,
                        corner = 5.dp,
                        seed = state.title,
                    )
                    if (downloaded) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 3.dp, y = 3.dp)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(11.dp))
                        }
                    }
                }
                }
                Spacer(Modifier.width(12.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = track != null) { showInfo = true },
                ) {
                    AnimatedContent(
                        targetState = state.title,
                        transitionSpec = {
                            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith fadeOut(tween(140))
                        },
                        label = "npTitle",
                    ) { title ->
                        Text(
                            text = title.ifBlank { "Nothing playing" },
                            color = TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.7).sp,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(),
                        )
                    }
                    Text(
                        text = state.artist.ifBlank { "Unknown artist" },
                        color = TextSecondary.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (liked) Accent else wash(0.06f))
                        .border(
                            width = 1.dp,
                            color = if (liked) Color.Transparent else wash(0.16f),
                            shape = CircleShape,
                        )
                        .pressable(0.9f, onToggleLike),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (liked) "Remove from Liked Songs" else "Save to Liked Songs",
                        tint = if (liked) Color.Black else TextPrimary,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = likeScale
                                scaleY = likeScale
                            },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            SeekBar(
                progress = shownFraction,
                onPreview = { previewFraction = it },
                onCommit = {
                    playback.seekToFraction(it)
                    previewFraction = null
                },
            )
            Row(Modifier.fillMaxWidth().padding(top = 1.dp)) {
                Text(
                    Ia.formatDuration(if (previewFraction != null) (state.durationMs * shownFraction).toLong() else state.positionMs),
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    Ia.formatDuration(state.durationMs),
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val shuffleTint by animateColorAsState(if (state.shuffle) Accent else TextSecondary, tween(200), label = "shuffleTint")
                val shuffleBg by animateColorAsState(if (state.shuffle) AccentSoft else Color.Transparent, tween(200), label = "shuffleBg")
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(shuffleBg)
                        .pressable(0.9f) { playback.toggleShuffle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = shuffleTint, modifier = Modifier.size(22.dp))
                }
                IconButton(onClick = { playback.previous() }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = TextPrimary, modifier = Modifier.size(33.dp))
                }
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .shadow(18.dp, CircleShape)
                        .clip(CircleShape)
                        .background(TextPrimary)
                        .pressable(0.9f) { playback.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = if (state.isBuffering) 2 else if (state.isPlaying) 1 else 0,
                        transitionSpec = {
                            (scaleIn(initialScale = 0.6f) + fadeIn(tween(140))) togetherWith
                                (scaleOut(targetScale = 0.6f) + fadeOut(tween(110)))
                        },
                        label = "npPlay",
                    ) { mode ->
                        when (mode) {
                            2 -> CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                            1 -> Icon(Icons.Rounded.Pause, "Pause", tint = Color.Black, modifier = Modifier.size(32.dp))
                            else -> Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.Black, modifier = Modifier.size(36.dp))
                        }
                    }
                }
                IconButton(onClick = { playback.next() }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", tint = TextPrimary, modifier = Modifier.size(33.dp))
                }
                val repeatTint by animateColorAsState(if (state.repeatMode != 0) Accent else TextSecondary, tween(200), label = "repeatTint")
                val repeatBg by animateColorAsState(if (state.repeatMode != 0) AccentSoft else Color.Transparent, tween(200), label = "repeatBg")
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(repeatBg)
                        .pressable(0.9f) { playback.cycleRepeat() },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = state.repeatMode == 1,
                        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
                        label = "repeatIcon",
                    ) { one ->
                        Icon(
                            imageVector = if (one) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Repeat",
                            tint = repeatTint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(Radii.pill)
                        .background(wash(0.06f))
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = when {
                            Remote.live -> Icons.Rounded.CastConnected
                            AudioRoute.bluetooth -> Icons.Rounded.Bluetooth
                            else -> Icons.Rounded.Headphones
                        },
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (Remote.live) "Casting to ${Remote.deviceName ?: "TV"}" else AudioRoute.label,
                        color = Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        if (track != null) {
                            shareText(context, "${track.title}, ${track.artist}\n${Ia.detailsUrl(track.releaseId)}")
                        }
                    },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(Icons.Rounded.Share, "Share", tint = TextPrimary, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onOpenQueue, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.QueueMusic, "Queue", tint = TextPrimary, modifier = Modifier.size(20.dp))
                }
            }

            // Audiobooks and radio plays keep a rolling resume point. Offer it instead of
            // silently starting a two-hour chapter from the beginning.
            val resumePoint = remember(track?.id) {
                track?.takeIf { it.kind == Kinds.AUDIOBOOK || it.kind == Kinds.PODCAST }
                    ?.let { Repo.bookmark(it.releaseId) }
                    ?.takeIf { it.id.startsWith("auto:") && it.positionMs > 60_000L }
            }
            if (resumePoint != null && kotlin.math.abs(resumePoint.positionMs - state.positionMs) > 45_000L) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentSoft)
                        .clickable {
                            playback.seekTo(resumePoint.positionMs)
                            Ui.toast("Resumed at ${Ia.formatDuration(resumePoint.positionMs)}")
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "Resume at ${Ia.formatDuration(resumePoint.positionMs)}",
                        color = Accent,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            if (sleepRemaining != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(wash(0.12f))
                        .clickable { playback.cancelSleepTimer() }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Sleep in ${sleepRemaining / 60}:${"%02d".format(sleepRemaining % 60)} • tap to cancel",
                        color = TextPrimary,
                        fontSize = 10.5.sp,
                    )
                }
            }
            Spacer(Modifier.height(60.dp))
        }
        }

        // Lyrics sheet peeking from the bottom, like the reference.
        AnimatedVisibility(
            visible = !immersive,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(180)),
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Inset from the sides so the sheet reads as its own card, still flush with
                // the bottom edge.
                .padding(horizontal = 18.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(wash(0.07f))
                .border(1.dp, OutlineSoft, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .clickable { showLyrics = true }
                // The surface runs under the phone buttons while the row itself clears them.
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Lyrics, null, tint = TextPrimary.copy(alpha = 0.75f), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(9.dp))
            Text("Lyrics", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        }

        AnimatedVisibility(
            visible = immersive,
            enter = fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 14 },
            exit = fadeOut(tween(180)),
        ) {
            ImmersiveVideoOverlay(
                sourceLabel = sourceLabel,
                queueTitle = state.queueTitle.ifBlank { "Your library" },
                title = state.title.ifBlank { "Nothing playing" },
                artist = state.artist.ifBlank { "Unknown artist" },
                art = displayArt,
                liked = liked,
                onToggleLike = onToggleLike,
                progress = shownFraction,
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                onClose = onClose,
                onMore = { showMore = true },
            )
        }
    }

    if (showLyrics && track != null) {
        LyricsOverlay(
            track = track,
            positionMs = state.positionMs,
            onSeek = { playback.seekTo(it) },
            onClose = { showLyrics = false },
        )
    }

    val infoTrack = track
    // Archive items carry no artist portraits, so the credit card asks Wikidata once per artist
    // (session-cached) and falls back to the followed artist's art, then the album cover.
    val wikidataPortrait by produceState<String?>(null, showInfo, infoTrack?.artist) {
        value = if (showInfo && !infoTrack?.artist.isNullOrBlank()) {
            runCatching { Wikidata.artistImage(infoTrack?.artist.orEmpty()) }.getOrNull()
        } else {
            null
        }
    }
    val artistArt = remember(infoTrack?.id, showInfo, wikidataPortrait) {
        val artist = infoTrack?.artist
        if (artist.isNullOrBlank()) null
        else Repo.state.value.artists.firstOrNull { it.name.equals(artist, true) }?.art
            ?: wikidataPortrait
            ?: infoTrack.art
    }
    if (showInfo && infoTrack != null) {
        // Small bottom card rather than a full screen: the album and artist are the whole point.
        ModalBottomSheet(
            onDismissRequest = { showInfo = false },
            sheetState = rememberModalBottomSheetState(),
            shape = SheetShape,
            containerColor = Surface2,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(infoTrack.art, 48.dp, corner = 8.dp, seed = infoTrack.title)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            infoTrack.title.ifBlank { "Nothing playing" },
                            color = TextPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Track details",
                            color = TextTertiary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                TrackFact(
                    label = "Album",
                    value = infoTrack.album.ifBlank { infoTrack.title },
                    image = infoTrack.art,
                    onClick = if (infoTrack.releaseId.isNotBlank()) {
                        {
                            showInfo = false
                            onOpenRelease(infoTrack.releaseId)
                        }
                    } else null,
                )
                TrackFact(
                    label = "Artist",
                    value = infoTrack.artist.ifBlank { "Unknown artist" },
                    image = artistArt,
                    circle = true,
                    onClick = {
                        showInfo = false
                        onOpenArtist(infoTrack.artist, infoTrack.art)
                    },
                )
                infoTrack.year?.takeIf { it.isNotBlank() }?.let { year ->
                    TrackFact(label = "Year", value = year, image = null, onClick = null)
                }
            }
        }
    }

    if (showSpeed) {
        ModalBottomSheet(onDismissRequest = { showSpeed = false }, sheetState = rememberModalBottomSheetState(), shape = SheetShape, containerColor = Surface2) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                Text("Playback speed", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("${"%.2f".format(state.speed)}x", color = Muted, fontSize = 12.sp)
                Slider(
                    value = state.speed.coerceIn(0.5f, 2f),
                    onValueChange = { playback.setSpeed(it) },
                    valueRange = 0.5f..2f,
                    steps = 14,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { value ->
                        Pill("${value}x", state.speed == value) { playback.setSpeed(value) }
                    }
                }
            }
        }
    }

    if (showSleep) {
        ModalBottomSheet(onDismissRequest = { showSleep = false }, sheetState = rememberModalBottomSheetState(), shape = SheetShape, containerColor = Surface2) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("Sleep timer", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                listOf(5, 10, 15, 30, 45, 60).forEach { minutes ->
                    MenuAction("$minutes minutes") {
                        playback.startSleepTimer(minutes)
                        showSleep = false
                    }
                }
                MenuAction("End of this track") {
                    playback.stopAtEndOfTrack()
                    showSleep = false
                }
                MenuAction("Turn off") {
                    playback.cancelSleepTimer()
                    showSleep = false
                }
            }
        }
    }

    if (showMore) {
        ModalBottomSheet(onDismissRequest = { showMore = false }, sheetState = rememberModalBottomSheetState(), shape = SheetShape, containerColor = Surface2) {
            Column(Modifier.padding(bottom = 24.dp)) {
                if (track != null) {
                    MenuAction("Go to album") { showMore = false; onOpenRelease(track.releaseId) }
                    MenuAction("Go to artist") { showMore = false; onOpenArtist(track.artist, track.art) }
                    MenuAction(
                        if (coverPath != null) "Change cover image" else "Set a cover image",
                    ) {
                        showMore = false
                        coverPicker.launch("image/*")
                    }
                    if (coverPath != null) {
                        MenuAction("Use the Archive cover again") {
                            Repo.clearCover(track.id)
                            showMore = false
                            Ui.toast("Archive cover restored")
                        }
                    }
                    MenuAction("Start radio from this track") { showMore = false; playback.startRadio(track) }
                    MenuAction("Set A for A\u2013B repeat") {
                        playback.setRepeatStart()
                        showMore = false
                    }
                    if (playback.repeatRange != null) {
                        MenuAction("Set B and loop the section") {
                            playback.setRepeatEnd()
                            showMore = false
                        }
                        MenuAction("Clear A\u2013B repeat") {
                            playback.clearRepeatRange()
                            showMore = false
                        }
                    }
                    MenuAction("Add to a playlist") { showMore = false; onAddToPlaylist(track) }
                    MenuAction("Add to queue") { showMore = false; playback.addToQueue(track) }
                    MenuAction(if (downloaded) "Downloaded" else "Download this track") {
                        if (!downloaded) {
                            val started = Downloads.enqueue(listOf(track), Repo.settings().downloadFormat)
                            Ui.toast(if (started == 0) "Already downloaded" else "Downloading ${track.title}")
                        }
                        showMore = false
                    }
                }
                MenuAction("Sleep timer") { showMore = false; showSleep = true }
                MenuAction("Playback speed") { showMore = false; showSpeed = true }
                MenuAction("Save bookmark") {
                    bookmarkLabel = ""
                    showMore = false
                    showBookmark = true
                }
                MenuAction("Playback diagnostics") {
                    diagnostics = playback.diagnostics()
                    showMore = false
                    showDiagnostics = true
                }
                MenuAction("Equaliser") { showMore = false; onOpenSettings() }
            }
        }
    }

    if (showBookmark) {
        ModalBottomSheet(
            onDismissRequest = { showBookmark = false },
            sheetState = rememberModalBottomSheetState(),
            shape = SheetShape,
            containerColor = Surface2,
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Text("Save bookmark", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Keeps this exact position. Long items can hold as many bookmarks as you like.",
                    style = Type.meta,
                    color = TextTertiary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                )
                OutlinedTextField(
                    value = bookmarkLabel,
                    onValueChange = { bookmarkLabel = it.take(40) },
                    label = { Text("Name", color = Muted) },
                    placeholder = { Text("e.g. Chapter 4 notes", color = Muted) },
                    singleLine = true,
                    shape = Radii.field,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Surface3,
                        unfocusedContainerColor = Surface3,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Pill("Save at ${Ia.formatDuration(state.positionMs)}", true) {
                    playback.addBookmark(bookmarkLabel.ifBlank { "Bookmark" })
                    showBookmark = false
                }
            }
        }
    }

    if (showDiagnostics) {
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            containerColor = Surface2,
            title = {
                Text("Playback diagnostics", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                val info = diagnostics
                if (info == null) {
                    Text("Nothing is playing.", style = Type.meta, color = TextTertiary)
                } else {
                    Column {
                        DiagnosticRow("Track", info.title)
                        DiagnosticRow("Setting", qualityLabel(info.qualitySetting))
                        DiagnosticRow("Container", info.mimeType.ifBlank { "unknown" })
                        DiagnosticRow("Codec", info.codec.ifBlank { "unknown" })
                        DiagnosticRow(
                            "Bitrate",
                            if (info.bitrateKbps > 0) "${info.bitrateKbps} kbps" else "not reported (VBR)",
                        )
                        DiagnosticRow(
                            "Sample rate",
                            when {
                                info.sampleRateHz <= 0 -> "unknown"
                                info.sampleRateHz % 1000 == 0 -> "${info.sampleRateHz / 1000} kHz"
                                else -> "%.1f kHz".format(info.sampleRateHz / 1000f)
                            },
                        )
                        DiagnosticRow("Channels", if (info.channels > 0) "${info.channels}" else "unknown")
                        DiagnosticRow("Host", info.host.ifBlank { "unknown" })
                        DiagnosticRow("Buffered", Ia.formatDuration(info.bufferedMs))
                        DiagnosticRow("Position", "${Ia.formatDuration(info.positionMs)} / ${Ia.formatDuration(info.durationMs)}")
                        DiagnosticRow("Seamless", if (info.seamless) "on" else "off")
                        DiagnosticRow("Crossfade", if (info.crossfadeSeconds == 0) "off" else "${info.crossfadeSeconds}s")
                        DiagnosticRow("Normalisation", if (info.normalise) "on" else "off")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Values come from the decoder's current audio track, so they show what is actually playing rather than what the setting asked for.",
                            style = Type.meta,
                            color = TextTertiary,
                        )
                    }
                }
            },
            confirmButton = {
                Text(
                    "Close",
                    color = Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(Radii.pill)
                        .clickable { showDiagnostics = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
        )
    }
}

/** One labelled fact on the track details card; tappable when it leads somewhere. */
@Composable
private fun TrackFact(
    label: String,
    value: String,
    image: String?,
    onClick: (() -> Unit)?,
    circle: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = image,
            size = 38.dp,
            corner = 8.dp,
            circle = circle,
            seed = value,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label.uppercase(),
                color = TextTertiary,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Text(
                value,
                color = if (onClick != null) TextPrimary else TextSecondary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onClick != null) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = TextTertiary, fontSize = 11.5.sp, modifier = Modifier.width(96.dp))
        Text(value, color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

private fun qualityLabel(key: String): String = when (key) {
    "data" -> "Data saver"
    "high" -> "High"
    "vbr" -> "VBR MP3"
    "128" -> "128 kbps"
    "64" -> "64 kbps"
    "flac" -> "FLAC"
    "ogg" -> "Ogg Vorbis"
    else -> "Balanced"
}

/** One synced lyric line shown on the player, opening the full lyrics screen. */
@Composable
private fun LyricsPeek(track: Track?, positionMs: Long, onOpen: () -> Unit) {
    if (track == null) return
    val result = load("peek-${track.id}") {
        LyricsApi.fetch(track.artist, track.title, track.durationMs) ?: throw IllegalStateException("no lyrics")
    }
    val lyrics = result.data ?: return
    val line = when {
        lyrics.synced.isNotEmpty() ->
            lyrics.synced.lastOrNull { it.atMs <= positionMs }?.text ?: lyrics.synced.first().text
        else -> lyrics.plain?.lineSequence()?.firstOrNull { it.isNotBlank() }
    }
    if (line.isNullOrBlank()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(wash(0.06f))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Lyrics, contentDescription = null, tint = TextPrimary.copy(alpha = 0.5f), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            text = line,
            color = TextPrimary.copy(alpha = 0.72f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SeekBar(
    progress: Float,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var width by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(progress) }
    // Player state arrives every 400 ms. Gliding linearly over that same window keeps the fill
    // at playback speed instead of hopping four times a second, with no extra polling.
    val gliding by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(400, easing = LinearEasing),
        label = "seekGlide",
    )
    val shown = if (dragging) dragValue else gliding.coerceIn(0f, 1f)
    val thumbDp by animateFloatAsState(
        targetValue = if (dragging) 7f else 5f,
        animationSpec = tween(Motion.quick, easing = Motion.ease),
        label = "seekThumb",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .semantics {
                contentDescription = "Playback position"
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
            }
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onCommit((offset.x / width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragValue = (offset.x / width).coerceIn(0f, 1f)
                        onPreview(dragValue)
                    },
                    onHorizontalDrag = { change, _ ->
                        dragValue = (change.position.x / width).coerceIn(0f, 1f)
                        onPreview(dragValue)
                    },
                    onDragEnd = {
                        dragging = false
                        onCommit(dragValue)
                    },
                    onDragCancel = { dragging = false },
                )
            },
    ) {
        val centerY = size.height / 2f
        val trackHeight = 3.5.dp.toPx()
        val radius = trackHeight / 2f
        val played = (size.width * shown).coerceAtLeast(0f)
        // Flat hairline track: one line, one small handle, no halo or glow around it.
        drawRoundRect(
            color = TextPrimary.copy(alpha = 0.22f),
            topLeft = Offset(0f, centerY - radius),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(radius),
        )
        drawRoundRect(
            color = Accent,
            topLeft = Offset(0f, centerY - radius),
            size = Size(played, trackHeight),
            cornerRadius = CornerRadius(radius),
        )
        drawCircle(TextPrimary, radius = thumbDp.dp.toPx(), center = Offset(played, centerY))
    }
}

/**
 * Names the lyrics database and the record that was matched, so a wrong match is easy to spot
 * instead of passing as a line the song never had.
 */
@Composable
private fun LyricsSource(lyrics: LyricsApi.Lyrics) {
    val matched = when {
        lyrics.trackName.isBlank() -> null
        lyrics.artistName.isBlank() -> lyrics.trackName
        else -> "${lyrics.trackName} by ${lyrics.artistName}"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp)) {
        Text(
            "Lyrics from LRCLIB",
            color = TextPrimary.copy(alpha = 0.55f),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (matched != null) {
            Text(
                "Matched to $matched",
                color = TextPrimary.copy(alpha = 0.38f),
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun LyricsOverlay(track: Track, positionMs: Long, onSeek: (Long) -> Unit, onClose: () -> Unit) {
    val result = load("lyrics-${track.id}") {
        LyricsApi.fetch(track.artist, track.title, track.durationMs)
            ?: throw IllegalStateException("No lyrics found for this recording. Archive.org audio rarely ships with a lyric sheet.")
    }
    val lyrics = result.data
    val listState = rememberLazyListState()
    // A small shift lets a badly timed lyric file still line up with the recording.
    val offset = Repo.settings().lyricOffsetMs
    val effectivePosition = (positionMs + offset).coerceAtLeast(0L)
    val activeIndex = lyrics?.synced?.indexOfLast { it.atMs <= effectivePosition } ?: -1

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            // Keep one line of context above the active one so the scroll never feels like a jump.
            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(paletteFor(track.id))),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, end = Space.gutter)) {
                CircleIconButton(Icons.Rounded.KeyboardArrowDown, "Close lyrics", onClose, container = wash(0.08f), size = 38.dp)
                Spacer(Modifier.width(8.dp))
                Column {
                    Eyebrow("LYRICS")
                    Text("Sing along", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    listOf(-500 to "\u22120.5", 500 to "+0.5").forEach { (delta, label) ->
                        Text(
                            label,
                            color = TextPrimary.copy(alpha = 0.65f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .clip(Radii.pill)
                                .background(wash(0.08f))
                                .clickable {
                                    Repo.updateSettings {
                                        it.copy(lyricOffsetMs = (it.lyricOffsetMs + delta).coerceIn(-5000, 5000))
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                    Text(
                        if (offset == 0) "in sync" else "${if (offset > 0) "+" else "\u2212"}%.1fs".format(kotlin.math.abs(offset) / 1000f),
                        color = TextPrimary.copy(alpha = 0.4f),
                        fontSize = 9.5.sp,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(track.art, 52.dp, corner = 8.dp, seed = track.title)
                Spacer(Modifier.width(Space.m))
                Column {
                    Text(track.title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(1.dp))
                    Text(track.artist, color = TextSecondary.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
            when {
                result.loading -> StatusPanel("Looking for lyrics…", loading = true)
                lyrics == null -> StatusPanel(
                    result.error ?: "No lyrics found for this recording.\nArchive.org audio rarely ships with a lyric sheet.",
                )
                lyrics.instrumental -> StatusPanel("This track is instrumental.")
                lyrics.synced.isNotEmpty() -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(lyrics.synced) { index, line ->
                        val active = index == activeIndex
                        val color by animateColorAsState(if (active) TextPrimary else wash(0.34f), tween(260), label = "lyricColor")
                        val scale by animateFloatAsState(if (active) 1f else 0.97f, tween(260), label = "lyricScale")
                        Text(
                            text = line.text,
                            color = color,
                            fontSize = if (active) 20.sp else 16.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = if (active) (-0.3).sp else 0.sp,
                            lineHeight = if (active) 28.sp else 24.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clickable { onSeek((line.atMs - offset).coerceAtLeast(0L)) }
                                .padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
                        )
                    }
                    // Closes the list with where the words came from.
                    item { LyricsSource(lyrics) }
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            text = lyrics.plain ?: "",
                            color = TextPrimary.copy(alpha = 0.88f),
                            fontSize = 15.sp,
                            lineHeight = 25.sp,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        )
                    }
                    item { LyricsSource(lyrics) }
                }
            }
        }
    }

}
