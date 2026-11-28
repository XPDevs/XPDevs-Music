package app.spotless.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File

/** App-wide one-line messages (queued, downloaded, playlists saved...). */
object Ui {
    var toastText by mutableStateOf<String?>(null)
    fun toast(text: String) {
        toastText = text
    }
}

class LoadResult<T>(
    val data: T?,
    val error: String?,
    val loading: Boolean,
    val reload: () -> Unit = {},
)

@Composable
fun <T : Any> load(key: Any?, block: suspend () -> T): LoadResult<T> {
    var nonce by remember(key) { mutableIntStateOf(0) }
    var result by remember(key) { mutableStateOf<LoadResult<T>>(LoadResult(null, null, true)) }
    LaunchedEffect(key, nonce) {
        if (result.data == null) result = LoadResult(null, null, true)
        result = try {
            LoadResult(block(), null, false)
        } catch (e: Exception) {
            LoadResult(result.data, e.message ?: "Couldn't reach archive.org", false)
        }
    }
    return LoadResult(result.data, result.error, result.loading) { nonce += 1 }
}

fun formatCount(value: Long): String {
    val raw = when {
        value >= 1_000_000_000 -> "%.1fb".format(value / 1_000_000_000.0)
        value >= 1_000_000 -> "%.1fm".format(value / 1_000_000.0)
        value >= 1_000 -> "%.1fk".format(value / 1_000.0)
        else -> value.toString()
    }
    return raw.replace(".0", "")
}

/**
 * Deterministic cover art for items that have no usable thumbnail in the Archive.
 *
 * Drawn straight onto the canvas from the measured size: this sits behind every artwork in the
 * app, so it must not run a subcomposition per list row.
 */
@Composable
fun GeneratedCover(seed: String?, modifier: Modifier = Modifier) {
    val palette = remember(seed) { paletteFor(seed) }
    val initials = remember(seed) { initialsOf(seed) }
    var sidePx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .background(Brush.linearGradient(palette))
            .onSizeChanged { sidePx = minOf(it.width, it.height).toFloat() },
        contentAlignment = Alignment.Center,
    ) {
        if (sidePx > 0f) {
            Canvas(Modifier.fillMaxSize()) {
                val side = minOf(size.width, size.height)
                val stroke = 1.dp.toPx()
                drawCircle(Color.White.copy(alpha = 0.09f), radius = side * 0.37f, center = center, style = Stroke(stroke))
                drawCircle(Color.White.copy(alpha = 0.07f), radius = side * 0.25f, center = center, style = Stroke(stroke))
            }
            Text(
                text = initials,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = with(density) { (sidePx / density.density * 0.24f).sp },
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
            )
        }
    }
}

private fun initialsOf(seed: String?): String {
    val words = seed.orEmpty()
        .replace('/', ' ')
        .split(' ', '-', '_', '|', '.')
        .filter { it.isNotBlank() && it.first().isLetterOrDigit() }
    if (words.isEmpty()) return "\u266A"
    val letters = words.take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }
    return if (letters.isEmpty()) "\u266A" else letters.joinToString("")
}

@Composable
fun Artwork(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 8.dp,
    fill: Boolean = false,
    circle: Boolean = false,
    overlay: Boolean = false,
    seed: String? = null,
) {
    val context = LocalContext.current
    val shape = if (circle) CircleShape else RoundedCornerShape(corner)
    Box(
        modifier = (if (fill) modifier.fillMaxWidth() else modifier.size(size)).clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        GeneratedCover(seed ?: url, Modifier.fillMaxSize())
        if (!url.isNullOrBlank()) {
            // Plain AsyncImage rather than SubcomposeAsyncImage: one subcomposition per cover
            // is measurable in a long list, and the generated cover already fills the wait.
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(url)
                    .crossfade(200)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (overlay) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)))),
            )
        }
    }
}

/** The listener's own avatar: photo when set, otherwise their initials. */
@Composable
fun ProfileAvatar(size: Dp = 34.dp, modifier: Modifier = Modifier) {
    val library by Repo.state.collectAsState()
    val profile = library.profile
    val path = profile.avatarPath
    val file = remember(path) { path?.let { File(it) }?.takeIf { it.exists() } }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF4C4C4C), Color(0xFF242424)))),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = "Profile picture",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = initialsOf(profile.displayName),
                color = TextPrimary,
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun Avatar(size: Dp = 34.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF5A5A5A), Color(0xFF2C2C2C)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Person, contentDescription = "Profile", tint = TextPrimary.copy(alpha = 0.85f), modifier = Modifier.size(size * 0.56f))
    }
}

@Composable
fun CircleIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    container: Color = Color(0x66000000),
    tint: Color = Color.White,
    iconSize: Dp = size * 0.5f,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(container)
            .pressable(0.9f, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun HeaderBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.s, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack, container = Color.Transparent, tint = TextPrimary, size = 40.dp)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = if (onBack != null) 2.dp else 10.dp),
        ) {
            if (subtitle != null) {
                Eyebrow(subtitle)
                Spacer(Modifier.height(1.dp))
            }
            Text(
                text = title,
                color = TextPrimary,
                fontSize = if (subtitle != null) 17.sp else 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (subtitle != null) (-0.3).sp else (-0.7).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Space.gutter, end = Space.gutter, top = Space.xxl, bottom = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionMark()
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = Type.section,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (action != null && onAction != null) {
            Text(
                text = action,
                style = Type.action,
                color = Accent,
                modifier = Modifier
                    .clip(Radii.pill)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
fun Divider() {
    InsetDivider()
}

@Composable
fun Pill(
    label: String,
    selected: Boolean,
    leading: ImageVector? = null,
    onClick: () -> Unit,
) {
    val container by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) Accent else ChipBg,
        animationSpec = tween(220),
        label = "pillBg",
    )
    val content by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) Color.Black else TextPrimary,
        animationSpec = tween(220),
        label = "pillFg",
    )
    Box(
        modifier = Modifier
            .clip(Radii.pill)
            .background(container)
            .then(if (selected) Modifier else Modifier.border(1.dp, OutlineSoft, Radii.pill))
            .pressable(0.95f, onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Icon(leading, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                color = content,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.1.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun StatusPanel(
    message: String? = null,
    loading: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().padding(Space.xxxl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loading) {
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(AccentSoft))
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(Space.l))
            }
            if (!message.isNullOrBlank()) {
                Text(text = message, style = Type.body, color = TextSecondary, textAlign = TextAlign.Center)
            }
            if (onRetry != null) {
                Spacer(Modifier.height(Space.l))
                Pill(label = "Try again", selected = true, onClick = onRetry)
            }
        }
    }
}

/** Concentric vinyl rings with a note: the shared empty-state mark. */
@Composable
fun EmptyArtwork(modifier: Modifier = Modifier) {
    Box(modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(104.dp).border(1.dp, OutlineSoft, CircleShape))
        Box(Modifier.size(80.dp).border(1.dp, Color.White.copy(alpha = 0.05f), CircleShape))
        Box(Modifier.size(56.dp).clip(CircleShape).background(AccentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(horizontal = Space.xxxl, vertical = Space.xl), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyArtwork()
            Spacer(Modifier.height(Space.xl))
            Text(title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = Type.meta, color = TextTertiary, textAlign = TextAlign.Center)
            if (action != null && onAction != null) {
                Spacer(Modifier.height(Space.l))
                Pill(label = action, selected = true, onClick = onAction)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    modifier: Modifier = Modifier,
    track: Track,
    position: Int? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    liked: Boolean = false,
    selected: Boolean = false,
    showArtwork: Boolean = true,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onLike: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
) {
    val downloaded = Downloads.isDownloaded(track.id)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            pressed -> wash(0.08f)
            isCurrent -> Accent.copy(alpha = 0.07f)
            else -> Color.Transparent
        },
        animationSpec = tween(170),
        label = "rowBg",
    )
    val likeScale by animateFloatAsState(
        targetValue = if (liked) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 700f),
        label = "likeScale",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .then(
                if (onLongPress != null) {
                    Modifier.combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongPress,
                    )
                } else {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                },
            )
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(30.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                Box(Modifier.width(3.dp).height(22.dp).clip(RoundedCornerShape(50)).background(Accent))
            }
        }
        if (selected) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, "Selected", tint = Accent, modifier = Modifier.size(18.dp))
            }
        } else if (position != null) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isCurrent && isPlaying) {
                    PlayingBars(height = 12.dp, barWidth = 2.dp)
                } else {
                    AnimatedContent(
                        targetState = isCurrent,
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                        label = "rowIndicator",
                    ) { current ->
                        if (current) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, tint = Accent, modifier = Modifier.size(12.dp))
                        } else {
                            Text(
                                text = position.toString(),
                                color = TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
        if (showArtwork) {
            Artwork(track.art, 52.dp, corner = 8.dp, seed = track.title)
            Spacer(Modifier.width(Space.m))
        } else {
            Spacer(Modifier.width(Space.s))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isCurrent) Accent else TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.1).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Downloaded",
                        tint = Accent,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = buildString {
                        append(track.artist.ifBlank { "Unknown artist" })
                        if (track.durationMs > 0) append(" • ").append(Ia.formatDuration(track.durationMs))
                    },
                    style = Type.meta,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.AddCircle,
                    contentDescription = "Add to a playlist",
                    tint = TextTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (onLike != null) {
            IconButton(onClick = onLike, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (liked) "Remove from Liked Songs" else "Save to Liked Songs",
                    tint = if (liked) Accent else TextTertiary,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer {
                            scaleX = likeScale
                            scaleY = likeScale
                        },
                )
            }
        }
        if (onMenu != null) {
            IconButton(onClick = onMenu, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = TextTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun ReleaseCard(
    release: Release,
    width: Dp = 152.dp,
    saved: Boolean = false,
    onToggleSave: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(width)
            .pressable(0.96f, onClick)
            .padding(bottom = 2.dp),
    ) {
        Box {
            Artwork(release.art, width, corner = 10.dp, seed = release.title, overlay = true)
            if (onToggleSave != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        // Dark enough that a white heart still reads on pale album art.
                        .background(Color.Black.copy(alpha = 0.58f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().pressable(0.9f, onToggleSave),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (saved) "Remove from your library" else "Save to your library",
                            tint = if (saved) Accent else Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(30.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = trimAtWord(release.title, 34),
            style = Type.card,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = release.subtitle,
            style = Type.meta,
            color = TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ReleaseRow(
    release: Release,
    subtitle: String? = null,
    saved: Boolean = false,
    onToggleSave: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(0.985f, onClick)
            .padding(start = Space.gutter, end = Space.xs, top = Space.s, bottom = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(release.art, 56.dp, corner = 8.dp, seed = release.title)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                text = release.title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle ?: release.subtitle,
                style = Type.meta,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onToggleSave != null) {
            IconButton(onClick = onToggleSave, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (saved) "Remove from your library" else "Save to your library",
                    tint = if (saved) Accent else TextTertiary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
fun MiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onQueue: () -> Unit = {},
    onPrevious: () -> Unit = {},
) {
    if (state.idle) return
    // Linear and matched to the 400 ms state tick: the bar tracks the clock instead of
    // easing towards each new value, which used to look like it was lagging behind.
    val progress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = tween(400, easing = LinearEasing),
        label = "miniProgress",
    )
    val palette = remember(state.mediaId, state.title) { paletteFor(state.mediaId ?: state.title) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(palette.first().copy(alpha = 0.55f), Surface2)))
            .border(1.dp, OutlineSoft, shape)
            // Swipe up opens the player, swipe sideways skips: the gestures a mini player is
            // expected to have without hunting for small buttons.
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total < -56f) onOpen()
                        total = 0f
                    },
                    onDragCancel = { total = 0f },
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        total += amount
                    },
                )
            }
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total > 90f) onPrevious() else if (total < -90f) onNext()
                        total = 0f
                    },
                    onDragCancel = { total = 0f },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        total += amount
                    },
                )
            }
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(state.art, 44.dp, corner = 8.dp)
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = state.title,
                    transitionSpec = {
                        (fadeIn(tween(240)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(140))
                    },
                    label = "miniTitle",
                ) { title ->
                    Text(
                        text = title.ifBlank { "Nothing playing" },
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(1.dp))
                Text(
                    text = state.artist,
                    color = TextSecondary.copy(alpha = 0.8f),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Three controls, one shape each: queue (secondary), a round play/pause, then
            // next. Add-to-playlist lives in the track menus, so the bar stops reading as a
            // crowd of similar glyphs pressed against the edge.
            IconButton(onClick = onQueue, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.QueueMusic, contentDescription = "Queue", tint = TextSecondary, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(wash(0.10f))
                    .pressable(0.9f, onToggle),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = state.isPlaying,
                    transitionSpec = {
                        (scaleIn(initialScale = 0.65f) + fadeIn(tween(130))) togetherWith
                            (scaleOut(targetScale = 0.65f) + fadeOut(tween(110)))
                    },
                    label = "miniToggle",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = TextPrimary,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextPrimary, modifier = Modifier.size(22.dp))
            }
        }
        // An inset capsule, not a full-bleed strip: it belongs to the card instead of
        // borrowing the bar that sits under someone else's player.
        LinearProgressIndicator(
            progress = { progress },
            color = Accent,
            trackColor = wash(0.10f),
            modifier = Modifier
                .padding(start = 12.dp, end = 12.dp, bottom = 7.dp)
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(50)),
        )
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("Home", Icons.Rounded.Home),
    Tab("Search", Icons.Rounded.Search),
    Tab("Your Library", Icons.Rounded.Album),
    Tab("Create", Icons.Rounded.AddCircle),
)

@Composable
fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Bg)
            // The bar runs to the bottom edge and the tab row clears the phone buttons, so no
            // separate strip is ever drawn behind them.
            .navigationBarsPadding()
            .border(width = 0.dp, color = Color.Transparent),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEachIndexed { index, tab ->
                val active = index == selected
                val scale by animateFloatAsState(
                    targetValue = if (active) 1.04f else 1f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 640f),
                    label = "tabScale",
                )
                val tint by androidx.compose.animation.animateColorAsState(
                    targetValue = if (active) TextPrimary else TextTertiary,
                    animationSpec = tween(200),
                    label = "tabTint",
                )
                val pillAlpha by animateFloatAsState(
                    targetValue = if (active) 1f else 0f,
                    animationSpec = tween(200),
                    label = "tabPill",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .pressable(0.94f) { onSelect(index) }
                        .padding(vertical = 5.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .width(40.dp)
                                .height(25.dp)
                                .clip(Radii.pill)
                                .background(Accent.copy(alpha = 0.16f * pillAlpha)),
                        )
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 9.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 0.1.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
