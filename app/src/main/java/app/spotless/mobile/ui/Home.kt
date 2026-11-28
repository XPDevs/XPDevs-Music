package app.spotless.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.GENRES
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Playlist
import app.spotless.mobile.data.Recommend
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Shelves
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.downloadedIdsOf
import app.spotless.mobile.data.offlinePlaylists
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.Calendar

private data class HomeData(
    val newMusic: List<Release>,
    val popular: List<Release>,
    val jazz: List<Release>,
    val audiobooks: List<Release>,
    val radio: List<Release>,
    val live: List<Release>,
)

private val HOME_FILTERS = listOf("All", "Music", "Audiobooks", "Radio", "Live")

@Composable
fun HomeScreen(
    playback: PlaybackHandle,
    onOpenRelease: (String) -> Unit,
    onOpenQuery: (String, String, String?) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onResume: () -> Unit,
) {
    val library by Repo.state.collectAsState()
    var filter by remember { mutableStateOf("All") }
    val result = load("home") {
        coroutineScope {
            suspend fun shelf(query: String, sort: String?, rows: Int = 24) =
                async { runCatching { Ia.search(query, rows = rows, sort = sort) }.getOrDefault(emptyList()) }
            val newest = shelf(Shelves.NEW_MUSIC, "date desc")
            val popular = shelf(Shelves.POPULAR, "downloads desc")
            val jazz = shelf(GENRES.first().query, "downloads desc")
            val books = shelf(Shelves.AUDIOBOOKS, "downloads desc")
            val radio = shelf(Shelves.RADIO, "downloads desc")
            val live = shelf(Shelves.LIVE, "date desc")
            HomeData(
                newMusic = newest.await(),
                popular = popular.await(),
                jazz = jazz.await(),
                audiobooks = books.await(),
                radio = radio.await(),
                live = live.await(),
            )
        }
    }
    val data = result.data
    val online by Net.online.collectAsState()
    val downloads by Downloads.entries.collectAsState()
    val offlineLists = remember(library.playlists, downloads) {
        offlinePlaylists(library.playlists, downloadedIdsOf(downloads.values))
    }
    val seeds = (library.recent.take(2) + library.liked.shuffled().take(2)).distinctBy { it.id }.take(4)

    // Onboarding picks lead the page; without any picks the shelves stay as they were.
    val interests = library.settings.interests
    val tasteGenre = remember(interests) { GENRES.firstOrNull { it.label in interests } }
    val taste = load("taste-${tasteGenre?.label.orEmpty()}") {
        tasteGenre?.let { genre ->
            runCatching { Ia.search(genre.query, rows = 20, sort = "downloads desc") }.getOrDefault(emptyList())
        } ?: emptyList()
    }

    val forgotten = remember(library.liked, library.history) { Recommend.forgotten(library) }

    LazyColumn(modifier = Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 30.dp)) {
        item {
            Column(Modifier.padding(top = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Space.gutter, end = Space.m, bottom = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(38.dp, Modifier.pressable(0.92f, onOpenProfile))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Eyebrow(greeting())
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = "XPDevs Music",
                            style = Type.screen,
                            color = TextPrimary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        HeaderAction(Icons.Rounded.Refresh, "Refresh") { result.reload() }
                        HeaderAction(Icons.Rounded.Insights, "Listening stats") { onOpenStats() }
                        HeaderAction(Icons.Rounded.Settings, "Settings") { onOpenSettings() }
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.gutter),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    items(HOME_FILTERS, key = { it }) { label ->
                        Pill(label, filter == label) { filter = label }
                    }
                }
            }
        }

        item {
            val downloadsCount = Downloads.downloadedTracks().size
            val shortcuts = buildList {
                add(
                    Shortcut(
                        title = "Liked Songs",
                        subtitle = "${library.liked.size} songs",
                        art = library.liked.firstOrNull()?.art,
                        icon = Icons.Rounded.Favorite,
                        tint = Color(0xFF9B7BFF),
                        onClick = onOpenLiked,
                    ),
                )
                add(
                    Shortcut(
                        title = "Downloads",
                        subtitle = "$downloadsCount offline",
                        art = Downloads.newest()?.art,
                        icon = Icons.Rounded.Download,
                        tint = Color(0xFF2E7DE0),
                        onClick = onOpenDownloads,
                    ),
                )
                library.playlists.take(4).forEach { list ->
                    val rows = Repo.playlistTracks(list)
                    add(
                        Shortcut(
                            title = list.name,
                            subtitle = "${if (list.smart != null) "Smart playlist" else "Playlist"} • ${rows.size} songs",
                            art = rows.firstOrNull()?.art ?: list.cover,
                            icon = null,
                            tint = Color(0xFF3E3E3E),
                            onClick = { onOpenPlaylist(list.id) },
                        ),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                shortcuts.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { index, item ->
                            ShortcutTile(item, Modifier.weight(1f).appearIn(rowIndex * 2 + index, "shortcut-${item.title}"))
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.gutter, vertical = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface2)
                    .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                    .pressable(0.99f, onOpenSearch)
                    .padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Search songs, artists and collections",
                    color = TextTertiary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(CardHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(15.dp))
                }
            }
        }

        val saved = library.playback
        val savedTrack = saved.track
        if (!saved.empty && savedTrack != null) {
            item {
                Column(Modifier.padding(horizontal = Space.gutter, vertical = 2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 10.dp, top = 8.dp),
                    ) {
                        SectionMark()
                        Spacer(Modifier.width(10.dp))
                        Text("Continue listening", style = Type.section, color = TextPrimary)
                    }
                    val fraction = if (savedTrack.durationMs > 0) {
                        (saved.positionMs.toFloat() / savedTrack.durationMs).coerceIn(0f, 1f)
                    } else 0f
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Surface2)
                            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                            .pressable(0.97f, onResume),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(savedTrack.art, 54.dp, corner = 8.dp, seed = savedTrack.title)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    savedTrack.title,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    buildString {
                                        append(saved.queueTitle.ifBlank { savedTrack.artist })
                                        if (saved.positionMs > 0) append(" \u2022 ").append(Ia.formatDuration(saved.positionMs))
                                    },
                                    style = Type.meta,
                                    color = TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            PlayPauseButton(
                                playing = false,
                                onClick = onResume,
                                size = 40.dp,
                                background = Accent,
                                foreground = Color.Black,
                            )
                        }
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { fraction },
                            color = Accent,
                            trackColor = wash(0.08f),
                            modifier = Modifier.fillMaxWidth().height(2.5.dp),
                        )
                    }
                }
            }
        }

        if (!online) {
            item { SectionHeader("Available offline") }
            item {
                if (offlineLists.isEmpty()) {
                    Text(
                        text = "Nothing downloaded yet. Download an album, playlist or audiobook while you're online and it will appear here.",
                        color = Muted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(offlineLists, key = { "offline-${it.id}" }) { list ->
                            PlaylistCard(list) { onOpenPlaylist(list.id) }
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CardHigh)
                        .pressable(0.98f, onOpenDownloads)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = Color(0xFF4DA3FF), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = "${downloads.values.count { it.done }} downloaded songs",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text("Open Downloads", color = Muted, fontSize = 11.sp)
                }
            }
        }

        if (online && seeds.isNotEmpty()) {
            item { SectionHeader("Made for you", "All mixes") { onOpenStats() } }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(seeds, key = { _, track -> "mix-${track.id}" }) { index, seed ->
                        MixCard(
                            title = "Daily Mix ${index + 1}",
                            subtitle = seed.genre ?: seed.artist.ifBlank { "Made for you" },
                            art = seed.art,
                            modifier = Modifier.appearIn(index, "mix-${seed.id}"),
                            onClick = { playback.startRadio(seed) },
                        )
                    }
                }
            }
        }

        if (online && library.recent.isNotEmpty()) {
            item { SectionHeader("Jump back in") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(library.recent.take(12), key = { "recent-${it.id}" }) { track ->
                        TrackTile(track) { playback.playSingle(track, "Recently played") }
                    }
                }
            }
        }

        if (forgotten.isNotEmpty()) {
            item { SectionHeader("Forgotten favourites", "Liked Songs") { onOpenLiked() } }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(forgotten, key = { "forgotten-${it.id}" }) { track ->
                        TrackTile(track) { playback.playSingle(track, "Forgotten favourites") }
                    }
                }
            }
        }

        val tasteReleases = taste.data.orEmpty()
        if (online && tasteGenre != null && tasteReleases.isNotEmpty()) {
            item {
                SectionHeader("Because you like ${tasteGenre.label}", "Show all") {
                    onOpenGenre(tasteGenre.label)
                }
            }
            item { ReleaseRowScroller(tasteReleases, onOpenRelease) }
        }

        if (online && library.playlists.isNotEmpty()) {
            item { SectionHeader("Your playlists") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(library.playlists, key = { "pl-${it.id}" }) { list ->
                        PlaylistCard(list) { onOpenPlaylist(list.id) }
                    }
                }
            }
        }

        if (online) {
        val shelf = data
        if (shelf == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (result.error != null) {
                        StatusPanel(result.error, onRetry = result.reload)
                    } else {
                        ShelfSkeleton()
                    }
                }
            }
        } else {
            val showMusic = filter == "All" || filter == "Music"
            val showBooks = filter == "All" || filter == "Audiobooks"
            val showRadio = filter == "All" || filter == "Radio"
            val showLive = filter == "All" || filter == "Live"

            if (showMusic && shelf.newMusic.isNotEmpty()) {
                item {
                    SectionHeader("New in the Archive", "Show all") {
                        onOpenQuery("New in the Archive", Shelves.NEW_MUSIC, "date desc")
                    }
                }
                item { ReleaseRowScroller(shelf.newMusic, onOpenRelease) }
            }
            if (showMusic && shelf.popular.isNotEmpty()) {
                item {
                    SectionHeader("Most played", "Show all") {
                        onOpenQuery("Most played", Shelves.POPULAR, "downloads desc")
                    }
                }
                item { ReleaseRowScroller(shelf.popular, onOpenRelease) }
            }
            if (showMusic && shelf.jazz.isNotEmpty()) {
                item { SectionHeader("Jazz", "Show all") { onOpenGenre("Jazz") } }
                item { ReleaseRowScroller(shelf.jazz, onOpenRelease) }
            }
            if (showBooks && shelf.audiobooks.isNotEmpty()) {
                item {
                    SectionHeader("Audiobooks", "Show all") {
                        onOpenQuery("Audiobooks", Shelves.AUDIOBOOKS, "downloads desc")
                    }
                }
                item { ReleaseRowScroller(shelf.audiobooks, onOpenRelease) }
            }
            if (showRadio && shelf.radio.isNotEmpty()) {
                item {
                    SectionHeader("Old time radio", "Show all") {
                        onOpenQuery("Old time radio", Shelves.RADIO, "downloads desc")
                    }
                }
                item { ReleaseRowScroller(shelf.radio, onOpenRelease) }
            }
            if (showLive && shelf.live.isNotEmpty()) {
                item {
                    SectionHeader("Live concerts", "Show all") {
                        onOpenQuery("Live concerts", Shelves.LIVE, "date desc")
                    }
                }
                item { ReleaseRowScroller(shelf.live, onOpenRelease) }
            }
        }
        }

        if (online) {
            item { SectionHeader("Browse all") }
            item { GenreGrid(interests, onOpenGenre) }
        }

        item {
            Text(
                text = "Music, audiobooks and radio from archive.org. Downloads are Creative Commons or public domain recordings.",
                color = Muted,
                fontSize = 10.5.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
            )
        }
    }
}

private fun greeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        hour < 5 -> "LATE NIGHT LISTENING"
        hour < 12 -> "GOOD MORNING"
        hour < 18 -> "GOOD AFTERNOON"
        else -> "GOOD EVENING"
    }
}

@Composable
private fun ShelfSkeleton() {
    LazyRow(
        contentPadding = PaddingValues(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(4) {
            Column(Modifier.width(152.dp)) {
                Shimmer(Modifier.fillMaxWidth().aspectRatio(1f))
                Spacer(Modifier.height(10.dp))
                Shimmer(Modifier.fillMaxWidth(0.85f).height(12.dp), RoundedCornerShape(4.dp))
                Spacer(Modifier.height(6.dp))
                Shimmer(Modifier.fillMaxWidth(0.5f).height(10.dp), RoundedCornerShape(4.dp))
            }
        }
    }
}

@Composable
private fun ReleaseRowScroller(releases: List<Release>, onOpenRelease: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(releases, key = { _, item -> item.id }) { index, release ->
            ReleaseCard(release, onClick = { onOpenRelease(release.id) })
        }
    }
}

private data class Shortcut(
    val title: String,
    val subtitle: String,
    val art: String?,
    val icon: ImageVector?,
    val tint: Color,
    val onClick: () -> Unit,
)

@Composable
private fun ShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface2)
            .border(1.dp, OutlineSoft, RoundedCornerShape(12.dp))
            .pressable(0.96f, shortcut.onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(62.dp)) {
            if (shortcut.art != null) {
                Artwork(shortcut.art, 62.dp, corner = 0.dp, seed = shortcut.title)
            } else {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .background(Brush.linearGradient(listOf(cohesiveTint(shortcut.tint), cohesiveTint(shortcut.tint).copy(alpha = 0.55f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    shortcut.icon?.let { Icon(it, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(22.dp)) }
                }
            }
            if (shortcut.icon != null && shortcut.art != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .size(19.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(shortcut.icon, contentDescription = null, tint = shortcut.tint, modifier = Modifier.size(11.dp))
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(
                text = shortcut.title,
                color = TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = shortcut.subtitle,
                color = TextTertiary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TrackTile(track: Track, onClick: () -> Unit) {
    Column(modifier = Modifier.width(108.dp).pressable(0.96f, onClick)) {
        Artwork(track.art, 108.dp, corner = 10.dp)
        Spacer(Modifier.height(8.dp))
        Text(track.title, style = Type.card, color = TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(1.dp))
        Text(track.artist, style = Type.meta, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit) {
    Column(modifier = Modifier.width(140.dp).pressable(0.96f, onClick)) {
        Artwork(playlist.cover, 140.dp, corner = 10.dp)
        Spacer(Modifier.height(8.dp))
        Text(playlist.name, style = Type.card, color = TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(1.dp))
        Text("Playlist • ${playlist.tracks.size} songs", style = Type.meta, color = TextTertiary, maxLines = 1)
    }
}

@Composable
private fun MixCard(title: String, subtitle: String, art: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier = modifier.width(152.dp).pressable(0.96f, onClick)) {
        Box {
            Artwork(art, 152.dp, corner = 12.dp, overlay = true)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(9.dp)
                    .size(32.dp)
                    .shadow(8.dp, CircleShape)
                    .background(Accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(title, style = Type.card, color = TextPrimary, maxLines = 1)
        Spacer(Modifier.height(1.dp))
        Text(subtitle, style = Type.meta, color = TextTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GenreGrid(interests: List<String>, onOpenGenre: (String) -> Unit) {
    // Stable sort: the picks from onboarding come first, the rest keep their usual order.
    val ordered = GENRES.sortedByDescending { it.label in interests }
    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        ordered.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                row.forEach { genre ->
                    GenreCard(
                        label = genre.label,
                        tint = Color(genre.tint),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenGenre(genre.label) },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
