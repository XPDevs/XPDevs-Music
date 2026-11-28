package app.spotless.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.ArchiveFilters
import app.spotless.mobile.data.dedupeReleases
import app.spotless.mobile.data.dedupeTracks
import app.spotless.mobile.data.offlineTracks
import app.spotless.mobile.net.Ia
import app.spotless.mobile.net.WikiBio
import app.spotless.mobile.net.Wikidata
import app.spotless.mobile.net.Wikipedia
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* ---------------------------------------------------------------------------------------- */
/* Album / collection                                                                        */
/* ---------------------------------------------------------------------------------------- */

@Composable
fun ReleaseScreen(
    releaseId: String,
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onMenuTrack: (Track) -> Unit,
    onAddToPlaylist: (List<Track>) -> Unit,
) {
    val context = LocalContext.current
    val library by Repo.state.collectAsState()
    val result = load(releaseId) { Ia.detail(releaseId) }
    val detail = result.data
    var expanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    if (detail == null) {
        Column(Modifier.fillMaxSize()) {
            TopOverlay(onBack = onBack)
            if (result.error != null) {
                StatusPanel(result.error, onRetry = result.reload)
            } else {
                StatusPanel("Loading item…", loading = true)
            }
        }
        return
    }

    val release = detail.release
    val tracks = detail.tracks
    val saved = Repo.isSaved(release.id)
    val playingThis = playback.state.isPlaying && playback.state.queueTitle == release.title

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 34.dp),
        ) {
            item {
                HeroHeader(
                    art = release.art,
                    title = release.title,
                    eyebrow = null,
                    meta = buildList {
                        add(release.creator)
                        release.year?.let { add(it) }
                        add(if (release.kind == "AUDIOBOOK") "${tracks.size} chapters" else "${tracks.size} tracks")
                        add(Ia.formatRuntime(tracks.sumOf { it.durationMs }))
                    }.joinToString(" • "),
                    height = 350.dp,
                ) {
                    Text(
                        text = release.creator,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onOpenArtist(release.creator, release.art) }
                            .padding(vertical = 4.dp),
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { playback.shufflePlay(tracks, release.title) }) {
                        Icon(Icons.Rounded.Shuffle, "Shuffle", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        val started = Downloads.enqueue(tracks, Repo.settings().downloadFormat)
                        Ui.toast(
                            when {
                                started == 0 -> "Everything here is already downloaded"
                                started < tracks.size -> "Downloading $started tracks \u2022 ${tracks.size - started} already saved"
                                else -> "Downloading ${tracks.size} tracks"
                            },
                        )
                    }) {
                        Icon(
                            Icons.Rounded.Download,
                            "Download",
                            tint = if (tracks.all { Downloads.isDownloaded(it.id) }) Accent else Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = {
                        Repo.toggleSave(release)
                        Ui.toast(if (saved) "Removed from library" else "Saved to library")
                    }) {
                        Icon(
                            imageVector = if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Save album",
                            tint = if (saved) Accent else Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    PlayPauseButton(
                        playing = playingThis,
                        onClick = {
                            if (playingThis) playback.togglePlayPause()
                            else playback.playTracks(tracks, 0, false, release.title, key = QueueKey.release(release.id))
                        },
                        size = 54.dp,
                        background = Accent,
                        foreground = Color.Black,
                    )
                }
            }

            val bookmarks = library.bookmarks
                .filter { it.releaseId == release.id }
                .sortedWith(compareBy({ it.automatic }, { -it.updated }))
            if (bookmarks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GroupHeading("Bookmarks")
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${bookmarks.size} saved position${if (bookmarks.size == 1) "" else "s"}",
                            style = Type.meta,
                            color = TextTertiary,
                        )
                    }
                }
                items(bookmarks, key = { "bookmark-${it.id}" }) { bookmark ->
                    Row(
                        modifier = Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardHigh)
                            .pressable(0.97f) {
                                val index = tracks.indexOfFirst { it.id == bookmark.trackId }
                                    .let { if (it >= 0) it else 0 }
                                playback.playTracks(
                                    tracks,
                                    index,
                                    false,
                                    release.title,
                                    bookmark.positionMs,
                                    QueueKey.release(release.id),
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (bookmark.automatic) "Resume" else bookmark.label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${bookmark.trackTitle} \u2022 ${Ia.formatDuration(bookmark.positionMs)}",
                                color = Muted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            "Remove",
                            color = Muted,
                            fontSize = 10.5.sp,
                            modifier = Modifier
                                .clickable { Repo.deleteBookmark(bookmark.id) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (!release.description.isNullOrBlank()) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(
                            text = release.description,
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            maxLines = if (expanded) 60 else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (expanded) "Show less" else "Read more",
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { expanded = !expanded }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }

            item {
                Text(
                    text = if (release.kind == "AUDIOBOOK") "Chapters" else "Tracks",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                )
            }

            itemsIndexed(tracks) { index, track ->
                TrackRow(
                    track = track,
                    position = index + 1,
                    isCurrent = playback.state.mediaId == track.id,
                    isPlaying = playback.state.isPlaying,
                    liked = Repo.isLiked(track),
                    onClick = { playback.playTracks(tracks, index, false, release.title, key = QueueKey.release(release.id)) },
                    onLike = { Repo.toggleLike(track) },
                    onMenu = { onMenuTrack(track) },
                )
            }

            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Internet Archive item", color = Muted, fontSize = 10.5.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = release.id,
                            color = Muted,
                            fontSize = 10.5.sp,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Ia.detailsUrl(release.id))))
                                    }
                                }
                                .padding(vertical = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Add all to playlist",
                            color = Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onAddToPlaylist(tracks) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                    if (detail.subjects.isNotEmpty()) {
                        Text("Subjects: " + detail.subjects.take(6).joinToString(", "), color = Muted, fontSize = 10.5.sp)
                    }
                }
            }
        }

        TopOverlay(
            onBack = onBack,
            actions = {
                CircleIconButton(
                    icon = Icons.Rounded.OpenInNew,
                    description = "Open on archive.org",
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Ia.detailsUrl(release.id))))
                        }
                    },
                )
                Spacer(Modifier.width(10.dp))
                CircleIconButton(
                    icon = Icons.Rounded.MoreVert,
                    description = "Add album to a playlist",
                    onClick = { onAddToPlaylist(tracks) },
                )
            },
        )
    }
}

/* ---------------------------------------------------------------------------------------- */
/* Artist                                                                                    */
/* ---------------------------------------------------------------------------------------- */

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(
    name: String,
    art: String?,
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onSearchThisArtist: () -> Unit = {},
    onOpenLikedFromArtist: () -> Unit = {},
) {
    val result = load(name) {
        coroutineScope {
            val releases = async { Ia.search("mediatype:(audio) AND creator:(\"${esc(name)}\")", rows = 40, sort = "downloads desc") }
            val items = releases.await()
            // Track rows come out of the releases already fetched above, so opening an artist
            // page no longer runs a second identical search before the metadata calls.
            val tracks = async {
                runCatching { Ia.searchTracks(name, 20, sources = items.take(10)) }.getOrDefault(emptyList())
            }
            Pair(items, tracks.await())
        }
    }
    val scope = rememberCoroutineScope()
    val library by Repo.state.collectAsState()
    val following = Repo.isFollowing(name)
    val verifiedArtist = Repo.isVerified(name)
    val data = result.data
    var tab by remember { mutableStateOf(0) }
    var editingBackground by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var verifiedOpen by remember { mutableStateOf(false) }
    var adminOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    // A short Wikipedia biography for the About tab. Off in Settings means no request at all.
    val wiki by produceState<WikiBio>(initialValue = WikiBio.Off, name, library.settings.wikiAbout) {
        value = if (!library.settings.wikiAbout) WikiBio.Off
        else runCatching { Wikipedia.artistSummary(name) }.getOrNull()
            ?.let { WikiBio.Found(it) } ?: WikiBio.Missing
    }

    if (data == null) {
        Column(Modifier.fillMaxSize()) {
            TopOverlay(onBack = onBack)
            if (result.error != null) StatusPanel(result.error, onRetry = result.reload)
            else StatusPanel("Loading artist…", loading = true)
        }
        return
    }

    val releases = data.first
    val topTracks = data.second
    // Six chart rows used to repeat the same release cover; de-duplicating by title and
    // dropping the thumbnails is what makes them readable at a glance.
    val popularTracks = remember(topTracks) { topTracks.distinctBy { it.title.trim().lowercase() } }
    val savedIds = library.releases.map { it.id }.toHashSet()
    // Real portrait from Wikidata when it has one for this act; otherwise the cover we came in with.
    val customBanner = library.artistBanners[name.trim().lowercase()]
        ?.takeIf { normalizeImageUrl(it) != null }
    val portrait by produceState<String?>(art, name) {
        value = art ?: runCatching { Wikidata.artistImage(name) }.getOrNull()
    }
    // Custom background first, then the Wikidata portrait, then whatever cover we came in with.
    val heroArt = customBanner ?: portrait ?: art ?: releases.firstOrNull()?.art
    val leadRelease = releases.firstOrNull()
    // The top bar turns opaque as the 380dp hero scrolls away, so Back and Edit always sit on a
    // solid strip instead of floating over the release card.
    val density = LocalDensity.current
    val barFadePx = with(density) { 260.dp.toPx() }
    val barFraction by remember(barFadePx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset / barFadePx).coerceIn(0f, 1f)
        }
    }
    val plays = releases.sumOf { it.downloads }
    val likedHere = Repo.likedByArtist(name)
    val playingThis = playback.state.isPlaying && playback.state.queueTitle == name

    fun saveToLibrary(release: Release) {
        val wasSaved = Repo.isSaved(release.id)
        Repo.toggleSave(release)
        Ui.toast(if (wasSaved) "Removed from your library" else "Saved \u201C${release.title}\u201D to your library")
    }

    fun playArtist() {
        if (topTracks.isNotEmpty()) {
            playback.playTracks(topTracks, 0, false, name, key = QueueKey.artist(name))
        } else {
            scope.launch {
                val collected = releases.take(5)
                    .map { item -> async { runCatching { Ia.detail(item.id) }.getOrNull() } }
                    .awaitAll()
                    .filterNotNull()
                    .flatMap { it.tracks }
                if (collected.isEmpty()) Ui.toast("No playable recordings found")
                else playback.playTracks(collected, 0, false, name, key = QueueKey.artist(name))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 10.dp),
        ) {
            item {
                HeroHeader(
                    art = heroArt,
                    title = name,
                    eyebrow = "Artist",
                    meta = null,
                    height = 360.dp,
                ) {
                    // The headline figure for the page: how much this act has actually been
                    // played on the Archive. A ticked “verified” line used to sit here and
                    // read as a trust badge the app has no right to hand out.
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatCount(plays),
                            color = Color.White,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1).sp,
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (plays == 1L) "play" else "plays",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(if (releases.size == 1) "1 release" else "${releases.size} releases")
                            if (topTracks.isNotEmpty()) {
                                append(" · ")
                                append(if (topTracks.size == 1) "1 playable track" else "${topTracks.size} playable tracks")
                            }
                        },
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 11.5.sp,
                    )
                    if (verifiedArtist) {
                        Spacer(Modifier.height(12.dp))
                        // The badge is a button, not decoration: tapping it explains what the
                        // list is and how to take the artist back off it.
                        Row(
                            modifier = Modifier
                                .clip(Radii.pill)
                                .background(Color.Black.copy(alpha = 0.42f))
                                .border(1.dp, Color.White.copy(alpha = 0.2f), Radii.pill)
                                .pressable(0.95f) { verifiedOpen = true }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "XPDevs Music verified",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Follow is a quiet outlined chip and the play button is the only loud
                    // thing on the row, so the page has one primary action instead of two.
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(Radii.pill)
                            .background(if (following) Surface2 else Color.Transparent)
                            .border(1.dp, OutlineStrong, Radii.pill)
                            .pressable(0.95f) {
                                Repo.toggleFollow(name, heroArt)
                                Ui.toast(if (following) "Removed $name from your library" else "Following $name")
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (following) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = null,
                            tint = if (following) Accent else TextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (following) "Following" else "Follow",
                            color = if (following) TextPrimary else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // One shuffle only — the text action on the Popular section below. The
                    // crossed-arrows glyph read as a close button, and crashed into the play
                    // button's right edge instead of sharing the 16dp gutter.
                    PlayPauseButton(
                        playing = playingThis,
                        onClick = { if (playingThis) playback.togglePlayPause() else playArtist() },
                        size = 56.dp,
                        background = Accent,
                        foreground = Color.Black,
                    )
                }
            }

            item {
                // Scoped search: the query is always sent with this creator attached, so the
                // page can never wander off into the rest of the Archive.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Card)
                        .pressable(0.98f, onSearchThisArtist)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Search songs by $name",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(20.dp))
                }
            }

            if (leadRelease != null) {
                // The label moved out of the cramped card and into a normal section header, so
                // the row only has to hold a title and one line of metadata.
                item { SectionHeader("Most played release") }
                item {
                    ReleaseRow(release = leadRelease) { onOpenRelease(leadRelease.id) }
                }
            }

            // A pinned segmented switch, not a text row with an underline: the tabs stay on
            // screen while the section below changes, so switching Music / Releases / About
            // visibly swaps the whole page instead of reading as one endless scroll.
            stickyHeader {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Bg)
                        .padding(horizontal = Space.gutter, vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(Radii.pill)
                            .background(Surface2)
                            .padding(3.dp),
                    ) {
                        listOf("Music", "Releases", "About").forEachIndexed { index, label ->
                            val active = tab == index
                            Box(
                                modifier = Modifier
                                    .clip(Radii.pill)
                                    .background(if (active) Surface3 else Color.Transparent)
                                    .pressable(0.96f) { tab = index }
                                    .padding(horizontal = 15.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) TextPrimary else TextTertiary,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            if (tab == 0) {
                if (likedHere.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Opens the songs instead of playing them: the listener asked
                                // for a page they can read, not an instant queue.
                                .pressable(0.99f, onOpenLikedFromArtist)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // One mark instead of a heart layered on an avatar: the badge and
                            // the filled heart in the row below were saying the same thing twice.
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(AccentSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Favorite, null, tint = Accent, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Liked songs", color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (likedHere.size == 1) "1 song by $name" else "${likedHere.size} songs by $name",
                                    color = TextSecondary,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Icon(Icons.Rounded.KeyboardArrowRight, null, tint = TextTertiary, modifier = Modifier.size(22.dp))
                        }
                    }
                }

                item { SectionHeader("Popular", "Shuffle") { playback.shufflePlay(topTracks, name) } }
                if (topTracks.isEmpty()) {
                    item {
                        Text(
                            "No individual tracks could be resolved for this artist yet.",
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    itemsIndexed(popularTracks.take(6)) { index, track ->
                        TrackRow(
                            track = track,
                            position = index + 1,
                            showArtwork = false,
                            isCurrent = playback.state.mediaId == track.id,
                            isPlaying = playback.state.isPlaying,
                            liked = Repo.isLiked(track),
                            onClick = {
                                val start = topTracks.indexOf(track).coerceAtLeast(0)
                                playback.playTracks(topTracks, start, false, name, key = QueueKey.artist(name))
                            },
                            onLike = { Repo.toggleLike(track) },
                        )
                    }
                }

                item { SectionHeader("Discography", "Show all") { tab = 1 } }
                item {
                    // The rail now ends under a fade instead of a hard-cut card at the edge,
                    // which makes the half-visible third cover read as a deliberate peek.
                    Box(
                        modifier = Modifier.drawBehind {
                            val fade = 30.dp.toPx()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    listOf(Color.Transparent, Bg),
                                    startX = size.width - fade,
                                    endX = size.width,
                                ),
                                topLeft = Offset(size.width - fade, 0f),
                                size = Size(fade, size.height),
                            )
                        },
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(start = Space.gutter, end = 34.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(releases.take(12), key = { it.id }) { release ->
                                ReleaseCard(
                                    release = release,
                                    width = 144.dp,
                                    saved = release.id in savedIds,
                                    onToggleSave = { saveToLibrary(release) },
                                ) { onOpenRelease(release.id) }
                            }
                        }
                    }
                }
            }

            if (tab == 1) {
                item { SectionHeader("Releases") }
                items(releases, key = { it.id }) { release ->
                    ReleaseRow(
                        release = release,
                        saved = release.id in savedIds,
                        onToggleSave = { saveToLibrary(release) },
                    ) { onOpenRelease(release.id) }
                }
                if (releases.isEmpty()) {
                    item { EmptyState("No releases found", "archive.org has no items credited to this creator.") }
                }
            }

            if (tab == 2) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text("About", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        when (val bio = wiki) {
                            is WikiBio.Found -> {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Surface2)
                                        .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                                        .padding(14.dp),
                                ) {
                                    Eyebrow("FROM WIKIPEDIA")
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        bio.summary.title,
                                        color = TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (bio.summary.description.isNotBlank()) {
                                        Text(bio.summary.description, color = TextTertiary, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        bio.summary.extract,
                                        color = TextSecondary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 19.sp,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(CardHigh)
                                            .pressable(0.96f) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(bio.summary.url)),
                                                    )
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.OpenInNew, null, tint = TextPrimary, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Read on Wikipedia",
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "Summary from Wikipedia \u2022 CC BY SA 4.0",
                                        color = TextTertiary,
                                        fontSize = 10.sp,
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                            }
                            is WikiBio.Missing -> {
                                Text(
                                    "No Wikipedia summary for $name yet.",
                                    color = TextTertiary,
                                    fontSize = 11.sp,
                                )
                                Spacer(Modifier.height(10.dp))
                            }
                            WikiBio.Off -> Unit
                        }
                        Text(
                            buildString {
                                append("$name has ${releases.size} items on the Internet Archive")
                                if (plays > 0) append(" with ${formatCount(plays)} lifetime plays")
                                append(". Every track in this app streams straight from archive.org, so nothing is rehosted.")
                            },
                            color = Muted,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CardHigh)
                                .pressable(0.96f) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://archive.org/search?query=creator%3A%22${Uri.encode(name)}%22"),
                                            ),
                                        )
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.OpenInNew, null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Browse on archive.org", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(CardHigh)
                                .pressable(0.96f) { editingBackground = true }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Edit, null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Change background picture", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

        }

        TopOverlay(
            onBack = onBack,
            scrolledFraction = barFraction,
            actions = {
                // No pencil here: on someone else's artist page an edit affordance reads as if
                // the profile were yours. Editing the background lives in the overflow menu
                // and in the About tab.
                Box {
                    CircleIconButton(
                        icon = Icons.Rounded.MoreVert,
                        description = "Artist options",
                        onClick = { menuOpen = true },
                    )
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = Surface2,
                    ) {
                        ArtistMenuItem(
                            text = if (following) "Unfollow $name" else "Follow $name",
                            icon = if (following) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        ) {
                            menuOpen = false
                            Repo.toggleFollow(name, heroArt)
                            Ui.toast(if (following) "Removed $name from your library" else "Following $name")
                        }
                        ArtistMenuItem("Play all", Icons.Rounded.PlayArrow) {
                            menuOpen = false
                            playArtist()
                        }
                        ArtistMenuItem("Shuffle play", Icons.Rounded.Shuffle) {
                            menuOpen = false
                            if (topTracks.isNotEmpty()) playback.shufflePlay(topTracks, name)
                            else Ui.toast("No individual tracks resolved for this artist yet")
                        }
                        val missing = releases.count { it.id !in savedIds }
                        ArtistMenuItem(
                            text = if (missing == 0) "All releases already saved" else "Save $missing releases to library",
                            icon = Icons.Rounded.Download,
                            enabled = missing > 0,
                        ) {
                            menuOpen = false
                            releases.forEach { Repo.saveRelease(it) }
                            Ui.toast("Saved ${releases.size} releases to your library")
                        }
                        ArtistMenuItem(
                            text = if (verifiedArtist) "Remove from verified artists" else "Add to verified artists",
                            icon = Icons.Rounded.Verified,
                        ) {
                            menuOpen = false
                            Repo.toggleVerified(name)
                            Ui.toast(
                                if (verifiedArtist) "Removed $name from verified artists"
                                else "$name is now XPDevs Music verified",
                            )
                            if (!verifiedArtist) verifiedOpen = true
                        }
                        ArtistMenuItem("Delete or move this artist", Icons.Rounded.Delete) {
                            menuOpen = false
                            adminOpen = true
                        }
                        ArtistMenuItem("Change background picture", Icons.Rounded.Edit) {
                            menuOpen = false
                            editingBackground = true
                        }
                        ArtistMenuItem("Open on archive.org", Icons.Rounded.OpenInNew) {
                            menuOpen = false
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://archive.org/search?query=creator%3A%22${Uri.encode(name)}%22"),
                                    ),
                                )
                            }
                        }
                        ArtistMenuItem("Share artist link", Icons.Rounded.Share) {
                            menuOpen = false
                            val link = "https://archive.org/search?query=creator%3A%22${Uri.encode(name)}%22"
                            runCatching {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, name)
                                    putExtra(Intent.EXTRA_TEXT, "$name on the Internet Archive\n$link")
                                }
                                context.startActivity(Intent.createChooser(send, "Share artist"))
                            }
                        }
                    }
                }
            },
        )
    }

    if (editingBackground) {
        ArtistBackgroundSheet(
            artist = name,
            current = customBanner,
            onDismiss = { editingBackground = false },
        )
    }

    if (verifiedOpen) {
        VerifiedSheet(name = name, onDismiss = { verifiedOpen = false })
    }

    if (adminOpen) {
        ArtistAdminSheet(
            artist = name,
            onDismiss = { adminOpen = false },
            onRemoved = onBack,
        )
    }
}

@Composable
private fun ArtistMenuItem(
    text: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                text,
                color = if (enabled) TextPrimary else Muted,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
            )
        },
        leadingIcon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) TextSecondary else Muted,
                modifier = Modifier.size(18.dp),
            )
        },
        enabled = enabled,
        onClick = onClick,
    )
}

/**
 * Lets the listener point one artist page at their own full width picture. Nothing is
 * uploaded: the link is stored in the local library file and only changes what this
 * phone shows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistBackgroundSheet(artist: String, current: String?, onDismiss: () -> Unit) {
    var draft by remember(current) { mutableStateOf(current.orEmpty()) }
    val preview = normalizeImageUrl(draft)

    fun apply(url: String?) {
        Repo.setArtistBanner(artist, url)
        Ui.toast(if (url == null) "Artist background removed" else "Artist background updated")
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text("Edit artist background", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                "The full width picture behind $artist's name. Paste a direct image link (jpg, png or webp). Leave it empty to fall back to the artist portrait.",
                style = Type.meta,
                color = TextTertiary,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
            )

            Text("Background image URL", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = { Text("https://example.com/artist.jpg", color = Muted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                trailingIcon = {
                    if (draft.isNotBlank()) {
                        Text(
                            "Clear",
                            color = Accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { draft = "" }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(8.dp),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            if (preview != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardHigh),
                ) {
                    AsyncImage(
                        model = preview,
                        contentDescription = "Artist background preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Accent)
                        .pressable(0.96f) {
                            val raw = draft.trim()
                            if (raw.isEmpty()) {
                                apply(null)
                            } else {
                                val url = normalizeImageUrl(raw)
                                if (url == null) Ui.toast("Paste a direct http or https image link") else apply(url)
                            }
                        }
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Save background", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Pill("Reset", false) { apply(null) }
                Pill("Cancel", false) { onDismiss() }
            }
        }
    }
}

/* ---------------------------------------------------------------------------------------- */
/* Shared hero pieces                                                                        */
/* ---------------------------------------------------------------------------------------- */

@Composable
private fun TopOverlay(
    onBack: () -> Unit,
    scrolledFraction: Float = 0f,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    val opacity = scrolledFraction.coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Bg.copy(alpha = opacity)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.07f * opacity)),
        )
    }
}

@Composable
private fun HeroHeader(
    art: String?,
    title: String,
    eyebrow: String?,
    meta: String?,
    height: Dp,
    footer: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {},
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        // The picture simply fills the frame and scrolls with the list. It used to be pushed down
        // by scrollOffset, which slid it out of its own frame and left a black band sitting where
        // the hero should be for the rest of the scroll.
        if (art != null) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().background(CardHigh))
        }
        // No blanket scrim over the artwork: a faint top hint for the status bar, then a short
        // fade into the page colour so the title stays readable without dimming the picture.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.18f),
                        0.16f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.86f to Bg.copy(alpha = 0.7f),
                        1f to Bg,
                    ),
                ),
        )

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
        ) {
            if (eyebrow != null) {
                Text(
                    eyebrow.uppercase(),
                    color = TextPrimary.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = title,
                color = TextPrimary,
                fontSize = if (title.length > 24) 30.sp else 38.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.4).sp,
                lineHeight = 40.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 2f), 12f)),
            )
            footer()
            if (meta != null) {
                Spacer(Modifier.height(6.dp))
                Text(meta, color = TextPrimary.copy(alpha = 0.72f), fontSize = 11.5.sp)
            }
        }
    }
}

/* ---------------------------------------------------------------------------------------- */
/* Collection query                                                                          */
/* ---------------------------------------------------------------------------------------- */

@Composable
fun QueryScreen(
    title: String,
    query: String,
    sort: String?,
    onBack: () -> Unit,
    onOpenRelease: (String) -> Unit,
) {
    var page by remember { mutableStateOf(1) }
    var results by remember { mutableStateOf<List<Release>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val library by Repo.state.collectAsState()
    val savedIds = library.releases.map { it.id }.toHashSet()

    LaunchedEffect(query, page) {
        loading = true
        error = null
        try {
            val next = Ia.search(query, rows = 40, page = page, sort = sort)
            // Later pages repeat earlier uploads of the same album, so merge across pages too.
            results = dedupeReleases(if (page == 1) next else results + next)
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HeaderBar(title = title, onBack = onBack, subtitle = "ARCHIVE COLLECTION")
        LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
            itemsIndexed(results, key = { _, item -> item.id }) { index, release ->
                Column(Modifier.appearIn(index % 10, release.id)) {
                    ReleaseRow(
                        release = release,
                        saved = release.id in savedIds,
                        onToggleSave = {
                            val wasSaved = Repo.isSaved(release.id)
                            Repo.toggleSave(release)
                            Ui.toast(if (wasSaved) "Removed from your library" else "Saved to your library")
                        },
                    ) { onOpenRelease(release.id) }
                }
            }
            if (error != null && results.isEmpty()) {
                item { StatusPanel(error, onRetry = { page = 1 }) }
            } else if (loading) {
                item { StatusPanel("Loading…", loading = true) }
            } else if (results.isNotEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        Pill("Load more", false) { page += 1 }
                    }
                }
            } else {
                item { EmptyState("Nothing here", "archive.org returned no items for this shelf.") }
            }
        }
    }
}

@Composable
fun LikedScreen(playback: PlaybackHandle, onBack: () -> Unit, onMenuTrack: (Track) -> Unit) {
    val library by Repo.state.collectAsState()
    val online by Net.online.collectAsState()
    val liked = dedupeTracks(
        if (online) library.liked else offlineTracks(library.liked, Downloads.entries.value),
    )
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HeaderBar(
            title = "Liked Songs",
            onBack = onBack,
            subtitle = if (online) "${liked.size} SONGS" else "${liked.size} OFFLINE",
        )
        LikedList(liked, playback, onMenuTrack, offline = !online)
    }
}

private fun esc(text: String): String = text.replace("\"", " ").replace("(", " ").replace(")", " ").trim()

/**
 * Search that never leaves the artist: the query always carries a creator clause, so the
 * Archive only answers with recordings credited to this act.
 */
@Composable
fun ArtistSearchScreen(
    name: String,
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onMenuTrack: (Track) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var debounced by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(320)
        debounced = query.trim()
    }
    val filters = remember(name) { ArchiveFilters(creator = name, sort = "downloads desc") }
    val result = load("artist-search:$name|$debounced") {
        Ia.searchTracks(debounced.ifBlank { name }, 40, filters)
    }
    val tracks = result.data.orEmpty()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HeaderBar(title = name, onBack = onBack, subtitle = "SONGS BY THIS ARTIST")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(80) },
            placeholder = { Text("Search songs by $name", color = Muted, fontSize = 13.5.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Muted) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    Text(
                        "Clear",
                        color = Accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable { query = "" }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            shape = RoundedCornerShape(8.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when {
            result.error != null -> StatusPanel(result.error)
            tracks.isEmpty() && result.loading -> StatusPanel("Searching $name on the Archive…", loading = true)
            tracks.isEmpty() -> EmptyState(
                "No songs by $name match",
                "Only recordings credited to this artist are searched here, so try a word from the title.",
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
                item {
                    Text(
                        if (debounced.isBlank()) "Songs by $name" else "${tracks.size} matches by $name",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    TrackRow(
                        track = track,
                        position = index + 1,
                        isCurrent = playback.state.mediaId == track.id,
                        isPlaying = playback.state.isPlaying,
                        liked = Repo.isLiked(track),
                        onClick = {
                            playback.playTracks(
                                tracks,
                                index,
                                false,
                                name,
                                key = QueueKey.artist(name),
                            )
                        },
                        onLike = { Repo.toggleLike(track) },
                        onMenu = { onMenuTrack(track) },
                    )
                }
            }
        }
    }
}

/** The liked songs this artist actually contributed, as a page rather than a play button. */
@Composable
fun ArtistLikedScreen(
    name: String,
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onMenuTrack: (Track) -> Unit,
) {
    val library by Repo.state.collectAsState()
    val liked = remember(library.liked, name) { Repo.likedByArtist(name) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        HeaderBar(title = "Liked songs", onBack = onBack, subtitle = name.uppercase())
        LikedList(liked, playback, onMenuTrack)
    }
}
