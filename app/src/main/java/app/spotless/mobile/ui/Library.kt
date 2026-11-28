package app.spotless.mobile.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Playlist
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.artistsMissingArt
import app.spotless.mobile.data.downloadedIdsOf
import app.spotless.mobile.data.matchesQuery
import app.spotless.mobile.data.offlinePlaylists
import app.spotless.mobile.data.offlineTracks
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.launch

private val LIBRARY_FILTERS = listOf("Playlists", "Albums", "Artists", "Liked", "Downloads")

private fun sortLabel(key: String) = when (key) {
    "alpha" -> "Alphabetical"
    "creator" -> "Creator"
    else -> "Recents"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    playback: PlaybackHandle,
    onOpenRelease: (String) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit,
    onMenuTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit = {},
    onAddTracks: ((List<Track>) -> Unit)? = null,
    onOpenProfile: () -> Unit = {},
    onCreatePlaylist: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var addTarget by remember { mutableStateOf<Playlist?>(null) }
    var menuPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var deleteTarget by remember { mutableStateOf<Playlist?>(null) }
    val library by Repo.state.collectAsState()
    val downloads by Downloads.entries.collectAsState()
    val online by Net.online.collectAsState()
    val downloadedIds = remember(downloads) { downloadedIdsOf(downloads.values) }

    // Repairs follows saved before their artist page had artwork, so the PFP is never blank.
    LaunchedEffect(online, library.artists) {
        if (!online) return@LaunchedEffect
        artistsMissingArt(library.artists).forEach { artist ->
            val found = runCatching { Ia.artistNames(artist.name) }.getOrNull()
                ?.firstOrNull { it.first.equals(artist.name, true) }?.second
            if (found != null) Repo.setArtistArt(artist.name, found)
        }
    }
    var filter by remember { mutableStateOf("Playlists") }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(library.settings.librarySort) }
    var grid by remember { mutableStateOf(true) }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var importCode by remember { mutableStateOf("") }
    var moreOpen by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf("") }
    var folderTarget by remember { mutableStateOf<Playlist?>(null) }
    var folderName by remember { mutableStateOf("") }

    val term = search.trim().lowercase()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Space.gutter, end = Space.m, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Eyebrow("YOUR COLLECTION")
                Spacer(Modifier.height(1.dp))
                Text("Your Library", style = Type.screen, color = TextPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                HeaderAction(Icons.Rounded.Search, "Search library") { searchOpen = !searchOpen }
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Accent)
                        .pressable(0.9f) { showCreate = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, "Create playlist", tint = Color.Black, modifier = Modifier.size(20.dp))
                }
                Box {
                    HeaderAction(Icons.Rounded.MoreVert, "More") { moreOpen = true }
                DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }, containerColor = Surface2) {
                    DropdownMenuItem(
                        text = { Text("New playlist", color = TextPrimary) },
                        onClick = { moreOpen = false; showCreate = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Import playlist code", color = TextPrimary) },
                        onClick = { moreOpen = false; showImport = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Listening stats", color = TextPrimary) },
                        onClick = { moreOpen = false; onOpenStats() },
                    )
                    DropdownMenuItem(
                        text = { Text("Settings", color = TextPrimary) },
                        onClick = { moreOpen = false; onOpenSettings() },
                    )
                }
                }
            }
        }

        AnimatedVisibility(
            visible = searchOpen,
            enter = expandVertically(tween(200)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search in your library", color = Muted, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = Radii.field,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent.copy(alpha = 0.55f),
                    unfocusedBorderColor = OutlineSoft,
                    focusedContainerColor = Surface2,
                    unfocusedContainerColor = Surface2,
                    cursorColor = Accent,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.gutter, vertical = 6.dp),
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            items(LIBRARY_FILTERS) { label ->
                Pill(label, filter == label) { filter = label }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.gutter, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(Radii.pill)
                    .background(Surface2)
                    .border(1.dp, OutlineSoft, Radii.pill)
                    .padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.SwapVert, null, tint = TextTertiary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                SortMenu(current = sort, label = sortLabel(sort)) {
                    sort = it
                    Repo.updateSettings { settings -> settings.copy(librarySort = it) }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Surface2)
                    .pressable(0.9f) { grid = !grid },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (grid) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    contentDescription = if (grid) "List view" else "Grid view",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
            when (filter) {
                "Playlists" -> {
                    // Offline the tab becomes the downloaded shelf: only collections that play
                    // without a connection are listed (local imports count as downloaded).
                    val source = if (online) library.playlists else offlinePlaylists(library.playlists, downloadedIds)
                    val lists = source
                        .filter { term.isBlank() || it.name.lowercase().contains(term) }
                        .filter { folder.isBlank() || it.folder == folder }
                        .sortedWith(playlistComparator(sort))
                    LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SystemCard(
                                    title = "Liked Songs",
                                    subtitle = "${library.liked.size} songs",
                                    art = library.liked.firstOrNull()?.art,
                                    icon = Icons.Rounded.Favorite,
                                    tint = Color(0xFFFF6B9A),
                                    modifier = Modifier.weight(1f),
                                    onClick = onOpenLiked,
                                )
                                SystemCard(
                                    title = "Downloads",
                                    subtitle = "${downloads.values.count { it.done }} offline",
                                    art = Downloads.newest()?.art,
                                    icon = Icons.Rounded.Download,
                                    tint = Color(0xFF4DA3FF),
                                    modifier = Modifier.weight(1f),
                                    onClick = onOpenDownloads,
                                )
                            }
                        }
                        val folders = Repo.playlistFolders()
                        if (folders.isNotEmpty()) {
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = Space.gutter, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                                ) {
                                    item {
                                        Pill("All", folder.isBlank()) { folder = "" }
                                    }
                                    items(folders, key = { "folder-$it" }) { name ->
                                        Pill(name, folder == name) { folder = name }
                                    }
                                }
                            }
                        }
                        if (library.artists.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GroupHeading("Artists you follow", Modifier.weight(1f))
                                    Text(
                                        "See all",
                                        style = Type.action,
                                        color = TextSecondary,
                                        modifier = Modifier
                                            .clickable { filter = "Artists" }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(library.artists, key = { "follow-${it.name}" }) { artist ->
                                        ArtistCard(
                                            name = artist.name,
                                            art = artist.art,
                                            modifier = Modifier.width(112.dp),
                                            onClick = { onOpenArtist(artist.name, artist.art) },
                                        )
                                    }
                                }
                            }
                        }
                        // Saving an album or playlist anywhere in the app lands here straight away,
                        // without having to switch filters first.
                        val savedAlbums = if (online) library.releases else emptyList()
                        if (savedAlbums.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GroupHeading("Saved albums", Modifier.weight(1f))
                                    Text(
                                        "See all",
                                        style = Type.action,
                                        color = TextSecondary,
                                        modifier = Modifier
                                            .clickable { filter = "Albums" }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(savedAlbums, key = { "saved-${it.id}" }) { album ->
                                        ReleaseCard(album, saved = true, onToggleSave = { Repo.toggleSave(album) }) {
                                            onOpenRelease(album.id)
                                        }
                                    }
                                }
                            }
                        }

                        if (!online) {
                            item {
                                Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.m)) {
                                    GroupHeading("Available offline")
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Only downloaded music plays without a connection. Everything else is hidden until you're back online.",
                                        style = Type.meta,
                                        color = TextTertiary,
                                    )
                                }
                            }
                        }
                        if (lists.isEmpty()) {
                            item {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.gutter, vertical = Space.m)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Surface2)
                                        .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                                        .padding(16.dp),
                                ) {
                                    Text(
                                        text = when {
                                            !online && term.isBlank() -> "Nothing downloaded yet"
                                            term.isBlank() -> "No playlists of your own yet"
                                            else -> "No matching playlists"
                                        },
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (!online) {
                                            "Download an album or playlist while you're online and it will show up here."
                                        } else {
                                            "Liked Songs and Downloads always live here. Create a playlist when you want your own running order."
                                        },
                                        style = Type.meta,
                                        color = TextTertiary,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    if (online) {
                                        Pill("Create playlist", true) { showCreate = true }
                                    } else {
                                        Pill("Open Downloads", true) { onOpenDownloads() }
                                    }
                                }
                            }
                        }
                        if (grid) {
                            itemsIndexed(lists.chunked(2), key = { _, row -> "plrow-${row.first().id}" }) { rowIndex, row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    row.forEachIndexed { index, playlist ->
                                        val rows = Repo.playlistTracks(playlist)
                                        GridCard(
                                            title = playlist.name,
                                            subtitle = "${if (playlist.smart != null) "Smart playlist" else "Playlist"} • ${rows.size} songs",
                                            art = rows.firstOrNull()?.art ?: playlist.cover,
                                            seed = playlist.name,
                                            pinned = playlist.pinned,
                                            corner = 8.dp,
                                            modifier = Modifier.weight(1f).appearIn(rowIndex * 2 + index, "pl-${playlist.id}"),
                                            onAdd = { addTarget = playlist },
                                            onMenu = { menuPlaylist = playlist },
                                            onClick = { onOpenPlaylist(playlist.id) },
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            items(lists, key = { it.id }) { playlist ->
                                PlaylistRow(
                                    playlist = playlist,
                                    onClick = { onOpenPlaylist(playlist.id) },
                                    onPlay = {
                                        val rows = Repo.playlistTracks(playlist)
                                        if (rows.isNotEmpty()) {
                                            playback.playTracks(
                                                rows,
                                                0,
                                                false,
                                                "Playlist • ${playlist.name}",
                                                key = QueueKey.playlist(playlist.id),
                                            )
                                        } else {
                                            Ui.toast("This playlist is empty")
                                        }
                                    },
                                    onMenu = { menuPlaylist = playlist },
                                    onAdd = { addTarget = playlist },
                                )
                            }
                        }
                    }
                }

                "Liked" -> LikedList(
                    (if (online) library.liked else offlineTracks(library.liked, downloadedIds))
                        .filter { matchesQuery(term, it.title, it.artist) },
                    playback,
                    onMenuTrack,
                    onAddTrack = onAddToPlaylist,
                    onAddTracks = onAddTracks,
                    offline = !online,
                )

                "Albums" -> {
                    val albums = library.releases
                        .filter {
                            term.isBlank() || it.title.lowercase().contains(term) || it.creator.lowercase().contains(term)
                        }
                        .sortedWith(releaseComparator(sort))
                    if (albums.isEmpty()) {
                        EmptyState("No saved albums", "Tap the heart on any album to keep it here.")
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
                            if (grid) {
                                itemsIndexed(albums.chunked(2), key = { _, row -> "alrow-${row.first().id}" }) { rowIndex, row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        row.forEachIndexed { index, album ->
                                            GridCard(
                                                title = album.title,
                                                subtitle = album.subtitle,
                                                art = album.art,
                                                corner = 6.dp,
                                                modifier = Modifier.weight(1f).appearIn(rowIndex * 2 + index, "al-${album.id}"),
                                                onClick = { onOpenRelease(album.id) },
                                            )
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(albums, key = { it.id }) { album ->
                                    ReleaseRow(album) { onOpenRelease(album.id) }
                                }
                            }
                        }
                    }
                }

                "Artists" -> {
                    val artists = library.artists.filter { term.isBlank() || it.name.lowercase().contains(term) }
                    if (artists.isEmpty()) {
                        EmptyState("No followed artists", "Open an artist and tap Follow to keep them here.")
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
                            if (grid) {
                                itemsIndexed(artists.chunked(2), key = { _, row -> "arow-${row.first().name}" }) { rowIndex, row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        row.forEachIndexed { index, artist ->
                                            ArtistCard(
                                                name = artist.name,
                                                art = artist.art,
                                                modifier = Modifier.weight(1f).appearIn(rowIndex * 2 + index, "ar-${artist.name}"),
                                                onClick = { onOpenArtist(artist.name, artist.art) },
                                            )
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(artists, key = { it.name }) { artist ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressable(0.985f) { onOpenArtist(artist.name, artist.art) }
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Artwork(Repo.artistBanner(artist.name) ?: artist.art, 52.dp, circle = true)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(artist.name, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("Artist", color = Muted, fontSize = 11.5.sp)
                                        }
                                        Text(
                                            "Following",
                                            color = Accent,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { Repo.unfollowArtist(artist.name) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    val offline = downloads.values.filter { it.done }
                        .map { it.track }
                        .filter {
                            term.isBlank() || it.title.lowercase().contains(term) || it.artist.lowercase().contains(term)
                        }
                    if (offline.isEmpty()) {
                        EmptyState(
                            "Nothing downloaded yet",
                            "Download albums or playlists to listen without a connection.",
                            action = "Browse downloads",
                        ) { onOpenDownloads() }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
                            itemsIndexed(offline) { index, track ->
                                TrackRow(
                                    track = track,
                                    position = index + 1,
                                    isCurrent = playback.state.mediaId == track.id,
                                    isPlaying = playback.state.isPlaying,
                                    liked = Repo.isLiked(track),
                                    onClick = { playback.playTracks(offline, index, false, "Downloads", key = QueueKey.DOWNLOADS) },
                                    onLike = { Repo.toggleLike(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onMenu = { onMenuTrack(track) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Import a playlist", color = TextPrimary) },
            text = {
                Column {
                    Text("Paste a SPOTLESS1 code someone shared with you.", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = importCode,
                        onValueChange = { importCode = it },
                        placeholder = { Text("SPOTLESS1:…", color = Muted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = Accent,
                        ),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val imported = Repo.importPlaylist(importCode)
                    if (imported == null) {
                        Ui.toast("That code could not be read")
                    } else {
                        showImport = false
                        importCode = ""
                        Ui.toast("Imported ${imported.name}")
                        onOpenPlaylist(imported.id)
                    }
                }) { Text("Import", color = Accent) } 
            },
            dismissButton = { TextButton(onClick = { showImport = false }) { Text("Cancel", color = Muted) } },
            containerColor = Surface2,
        )
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New playlist", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("Playlist name", color = Muted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val created = Repo.createPlaylist(newName.ifBlank { "New playlist" })
                    newName = ""
                    showCreate = false
                    onCreatePlaylist?.invoke()
                    onOpenPlaylist(created.id)
                }) { Text("Create", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel", color = TextTertiary) } },
            containerColor = Surface2,
        )
    }

    val target = addTarget
    if (target != null) {
        AddSongsSheet(
            onDismiss = { addTarget = null },
            onAddRelease = { release ->
                scope.launch {
                    val detail = runCatching { Ia.detail(release.id) }.getOrNull()
                    if (detail == null) {
                        Ui.toast("Couldn't load that album")
                    } else {
                        Repo.addToPlaylist(target.id, detail.tracks)
                        Ui.toast("Added ${detail.tracks.size} songs to ${target.name}")
                    }
                }
            },
        )
    }

    val menu = menuPlaylist
    if (menu != null) {
        ModalBottomSheet(
            onDismissRequest = { menuPlaylist = null },
            sheetState = rememberModalBottomSheetState(),
            shape = SheetShape,
            containerColor = Surface2,
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Artwork(menu.cover, 46.dp, corner = 6.dp, seed = menu.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(menu.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Playlist • ${menu.tracks.size} songs", color = Muted, fontSize = 11.5.sp)
                    }
                }
                MenuAction("Open playlist") { menuPlaylist = null; onOpenPlaylist(menu.id) }
                MenuAction("Add songs") { menuPlaylist = null; addTarget = menu }
                MenuAction(if (menu.folder.isBlank()) "Move to folder" else "Folder \u2022 ${menu.folder}") {
                    folderName = menu.folder
                    folderTarget = menu
                    menuPlaylist = null
                }
                MenuAction(if (menu.pinned) "Unpin from top" else "Pin to top") {
                    Repo.togglePin(menu.id)
                    menuPlaylist = null
                }
                MenuAction("Duplicate") {
                    Repo.duplicatePlaylist(menu.id)
                    menuPlaylist = null
                    Ui.toast("Playlist duplicated")
                }
                MenuAction("Share as code") {
                    val code = Repo.exportPlaylist(menu.id)
                    menuPlaylist = null
                    if (code != null) shareText(context, "XPDevs Music playlist “${menu.name}”\n\n$code")
                }
                MenuAction("Delete playlist", danger = true) {
                    menuPlaylist = null
                    deleteTarget = menu
                }
            }
        }
    }

    val toDelete = deleteTarget
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete “${toDelete.name}”?", color = TextPrimary) },
            text = {
                Text(
                    "The playlist is removed from this device. Downloaded audio stays in Downloads and liked songs stay in Liked Songs.",
                    color = TextTertiary,
                    fontSize = 12.5.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.deletePlaylist(toDelete.id)
                    deleteTarget = null
                    Ui.toast("Playlist deleted")
                }) { Text("Delete", color = Color(0xFFE57373)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = TextTertiary) } },
            containerColor = Surface2,
        )
    }

    val moving = folderTarget
    if (moving != null) {
        AlertDialog(
            onDismissRequest = { folderTarget = null },
            title = { Text("Playlist folder", color = TextPrimary) },
            text = {
                Column {
                    Text(
                        "Group playlists into folders. Leave the name empty to take it out of its folder.",
                        style = Type.meta,
                        color = TextTertiary,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it.take(40) },
                        singleLine = true,
                        placeholder = { Text("Folder name", color = Muted) },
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
                    val existing = Repo.playlistFolders()
                    if (existing.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        existing.forEach { name ->
                            Text(
                                name,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { folderName = name }
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.setPlaylistFolder(moving.id, folderName)
                    folderTarget = null
                    Ui.toast(if (folderName.isBlank()) "Folder cleared" else "Moved to $folderName")
                }) { Text("Save", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { folderTarget = null }) { Text("Cancel", color = TextTertiary) } },
            containerColor = Surface2,
        )
    }
}

@Composable
fun LikedList(
    tracks: List<Track>,
    playback: PlaybackHandle,
    onMenuTrack: (Track) -> Unit,
    onAddTrack: ((Track) -> Unit)? = null,
    onAddTracks: ((List<Track>) -> Unit)? = null,
    offline: Boolean = false,
) {
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    fun toggle(id: String) {
        if (selected.remove(id) == null) selected[id] = true
        if (selected.isEmpty()) selecting = false
    }
    if (tracks.isEmpty()) {
        EmptyState(
            if (offline) "No liked songs available offline" else "Songs you like, all in one place",
            if (offline) "Download a liked song and it stays playable without a connection." else "Tap the heart on any track to save it here.",
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 26.dp)) {
        if (offline) {
            item {
                OfflineNote(
                    "Offline \u2014 showing only liked songs you've downloaded. Everything else is back when you reconnect.",
                )
            }
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF9B7BFF), Color(0xFFE0D9FF)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Favorite, null, tint = TextPrimary, modifier = Modifier.size(34.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Liked Songs", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                        Text(
                            "${tracks.size} songs • ${Ia.formatRuntime(tracks.sumOf { it.durationMs })}",
                            color = Muted,
                            fontSize = 11.5.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill("Play", true) { playback.playTracks(tracks, 0, false, "Liked Songs", key = QueueKey.LIKED) }
                            Pill("Shuffle", false) { playback.shufflePlay(tracks, "Liked Songs", QueueKey.LIKED) }
                        }
                    }
                }
            }
        }
        if (selecting) {
            item {
                val picked = tracks.filter { selected.containsKey(it.id) }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${picked.size} selected", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Done",
                            color = Accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                selecting = false
                                selected.clear()
                            }.padding(8.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Download", false) {
                            if (picked.isEmpty()) Ui.toast("Pick some tracks first")
                            else {
                                val started = Downloads.enqueue(picked, Repo.settings().downloadFormat)
                                Ui.toast(if (started == 0) "Already downloaded" else "Downloading ${started} tracks")
                            }
                        }
                        Pill("Queue", false) {
                            if (picked.isEmpty()) Ui.toast("Pick some tracks first") else playback.addToQueue(picked)
                        }
                        if (onAddTracks != null) {
                            Pill("Playlist", false) {
                                if (picked.isEmpty()) Ui.toast("Pick some tracks first") else {
                                    onAddTracks(picked)
                                    selecting = false
                                    selected.clear()
                                }
                            }
                        }
                        Pill("Unlike", false) {
                            if (picked.isEmpty()) Ui.toast("Pick some tracks first") else {
                                picked.forEach { Repo.toggleLike(it) }
                                selected.clear()
                                selecting = false
                                Ui.toast("Removed ${picked.size} from Liked Songs")
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        itemsIndexed(tracks) { index, track ->
            val addAction: (() -> Unit)? = onAddTrack?.let { callback -> { callback(track) } }
            TrackRow(
                track = track,
                position = index + 1,
                isCurrent = playback.state.mediaId == track.id,
                isPlaying = playback.state.isPlaying,
                liked = true,
                selected = selected.containsKey(track.id),
                onClick = {
                    if (selecting) toggle(track.id)
                    else playback.playTracks(tracks, index, false, "Liked Songs", key = QueueKey.LIKED)
                },
                onLongPress = {
                    selecting = true
                    selected[track.id] = true
                },
                onLike = { if (!selecting) Repo.toggleLike(track) },
                onAddToPlaylist = if (selecting) null else addAction,
                onMenu = if (selecting) null else ({ onMenuTrack(track) }),
            )
        }
    }
}

@Composable
fun PlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
    onAdd: () -> Unit = {},
) {
    // Smart playlists store rules rather than rows, so their cover and count have to be
    // resolved the same way the playlist screen resolves them.
    val rows = Repo.playlistTracks(playlist)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(0.985f, onClick)
            .padding(start = Space.gutter, end = Space.xs, top = Space.s, bottom = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(rows.firstOrNull()?.art ?: playlist.cover, 56.dp, corner = 8.dp, seed = playlist.name)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playlist.pinned) {
                    Icon(Icons.Rounded.PushPin, null, tint = Accent, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = buildString {
                        if (playlist.folder.isNotBlank()) append(playlist.folder).append(" \u2022 ")
                        append(if (playlist.smart != null) "Smart playlist" else "Playlist")
                        append(" \u2022 ${rows.size} songs")
                    },
                    style = Type.meta,
                    color = TextTertiary,
                    maxLines = 1,
                )
            }
        }
        IconButton(onClick = onAdd, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = "Add songs", tint = TextTertiary, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onMenu, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "Options", tint = TextTertiary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SortMenu(current: String, label: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.ExpandMore, contentDescription = "Sort", tint = TextTertiary, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Surface2) {
            listOf("recent" to "Recently added", "alpha" to "Alphabetical", "creator" to "Creator").forEach { (key, text) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            color = if (current == key) Accent else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = if (current == key) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = { onSelect(key); open = false },
                )
            }
        }
    }
}

private fun playlistComparator(sort: String): Comparator<Playlist> = when (sort) {
    "alpha" -> compareBy { it.name.lowercase() }
    "creator" -> compareByDescending<Playlist> { it.tracks.size }.thenBy { it.name.lowercase() }
    else -> compareByDescending<Playlist> { it.pinned }.thenByDescending { it.updated }
}

private fun releaseComparator(sort: String): Comparator<Release> = when (sort) {
    "alpha" -> compareBy { it.title.lowercase() }
    "creator" -> compareBy<Release> { it.creator.lowercase() }.thenBy { it.title.lowercase() }
    else -> compareByDescending { it.year ?: "" }
}

@Composable
fun PlaylistActions(
    playlist: Playlist,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onPin: () -> Unit,
    onShare: () -> Unit,
) {
    Column {
        MenuRow("Rename", Icons.Rounded.Edit, onRename)
        MenuRow("Duplicate", Icons.Rounded.Add, onDuplicate)
        MenuRow(if (playlist.pinned) "Unpin" else "Pin to top", Icons.Rounded.PushPin, onPin)
        MenuRow("Share as code", Icons.Rounded.Share, onShare)
        MenuRow("Delete playlist", Icons.Rounded.Delete, onDelete)
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.xl, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = TextSecondary, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(Space.m))
        Text(label, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
    }
}

fun shareText(context: android.content.Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share"))
}
