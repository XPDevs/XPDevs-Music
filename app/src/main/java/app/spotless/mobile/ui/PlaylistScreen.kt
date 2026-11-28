package app.spotless.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.M3u
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlaylistScreen(
    playlistId: String,
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onMenuTrack: (Track) -> Unit,
    onDeleted: () -> Unit,
    onAddToPlaylist: (List<Track>) -> Unit = {},
) {
    val library by Repo.state.collectAsState()
    val stored = library.playlists.firstOrNull { it.id == playlistId }
    // Smart playlists store rules, not tracks: resolve the current matches so play, download,
    // export and the rows below all work on what the rules produce today.
    val loaded = stored?.let { list ->
        list.smart?.let { rule -> list.copy(tracks = Repo.smartTracks(rule)) } ?: list
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRename by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var name by remember(playlistId) { mutableStateOf(loaded?.name.orEmpty()) }
    var description by remember(playlistId) { mutableStateOf(loaded?.description.orEmpty()) }
    var tracksMenu by remember { mutableStateOf<Track?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showFolder by remember { mutableStateOf(false) }
    var folderName by remember(playlistId) { mutableStateOf(loaded?.folder.orEmpty()) }
    var selecting by remember(playlistId) { mutableStateOf(false) }
    val selected = remember(playlistId) { mutableStateMapOf<String, Boolean>() }

    fun toggleSelection(id: String) {
        if (selected.remove(id) == null) selected[id] = true
        if (selected.isEmpty()) selecting = false
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val current = Repo.playlist(playlistId) ?: return@rememberLauncherForActivityResult
        scope.launch {
            val items = current.tracks.mapNotNull { track ->
                M3uImport.exportUrl(track)?.let { track to it }
            }
            val text = M3u.build(items, current.name)
            val written = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            }.getOrDefault(false)
            Ui.toast(
                if (written) "Exported ${items.size} of ${current.tracks.size} tracks"
                else "Couldn't write that playlist",
            )
        }
    }

    val playlist = loaded
    if (playlist == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary) }
            }
            EmptyState("Playlist removed", "This playlist no longer exists.", action = "Back") { onBack() }
        }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary) }
            if (selecting) {
                Text(
                    "${selected.size} selected",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Done",
                    color = Accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        selecting = false
                        selected.clear()
                    }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, "Playlist options", tint = Muted)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Surface2) {
                        DropdownMenuItem(
                            text = { Text("Edit playlist", color = TextPrimary) },
                            onClick = { menuOpen = false; showRename = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Select tracks", color = TextPrimary) },
                            onClick = { menuOpen = false; selecting = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Share as plain text", color = TextPrimary) },
                            onClick = {
                                menuOpen = false
                                // Plain text keeps the playlist readable in any chat app, with
                                // no account or import code needed at the other end.
                                val body = buildString {
                                    append(playlist.name)
                                    if (playlist.description.isNotBlank()) append("\n").append(playlist.description)
                                    playlist.tracks.forEachIndexed { index, track ->
                                        append("\n").append(index + 1).append(". ").append(track.title)
                                        if (track.artist.isNotBlank()) append(" \u2014 ").append(track.artist)
                                    }
                                    append("\n\nShared from XPDevs Music")
                                }
                                shareText(context, body)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Move to folder", color = TextPrimary) },
                            onClick = {
                                menuOpen = false
                                folderName = playlist.folder
                                showFolder = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Export as M3U", color = TextPrimary) },
                            onClick = {
                                menuOpen = false
                                val name = playlist.name.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "playlist" }
                                exportLauncher.launch("$name.m3u8")
                            },
                        )
                    }
                }
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(
                        playlist.cover,
                        200.dp,
                        corner = 8.dp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = playlist.name,
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    if (playlist.description.isNotBlank()) {
                        Text(playlist.description, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                    }
                    Text(
                        text = buildString {
                            if (playlist.smart != null) append("Smart • ")
                            append("${playlist.tracks.size} songs • ${Ia.formatRuntime(playlist.runtimeMs)}")
                        },
                        color = Muted,
                        fontSize = 12.sp,
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Accent)
                            .pressable(0.9f) {
                                if (playlist.tracks.isEmpty()) Ui.toast("Add some songs first")
                                else playback.playTracks(
                                    playlist.tracks,
                                    0,
                                    false,
                                    "Playlist • ${playlist.name}",
                                    key = QueueKey.playlist(playlist.id),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.Black, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = {
                        if (playlist.tracks.isEmpty()) Ui.toast("Add some songs first")
                        else playback.shufflePlay(
                            playlist.tracks,
                            "Playlist • ${playlist.name}",
                            QueueKey.playlist(playlist.id),
                        )
                    }) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = TextPrimary) }
                    if (playlist.smart == null) {
                        IconButton(onClick = { showAdd = true }) { Icon(Icons.Rounded.Add, "Add songs", tint = TextPrimary) }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        val started = Downloads.enqueue(playlist.tracks, Repo.settings().downloadFormat)
                        if (started == 0) Ui.toast("Everything here is already downloaded")
                        else Ui.toast("Downloading ${started} songs")
                    }) { Icon(Icons.Rounded.Download, "Download playlist", tint = TextPrimary) }
                }
            }

            if (selecting) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val picked = playlist.tracks.filter { selected.containsKey(it.id) }
                        Pill("All", false) {
                            if (selected.size == playlist.tracks.size) selected.clear() else {
                                playlist.tracks.forEach { selected[it.id] = true }
                            }
                        }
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
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val picked = playlist.tracks.filter { selected.containsKey(it.id) }
                        Pill("Add to playlist", false) {
                            if (picked.isEmpty()) Ui.toast("Pick some tracks first") else {
                                onAddToPlaylist(picked)
                                selecting = false
                                selected.clear()
                            }
                        }
                        Pill("Remove", false) {
                            if (picked.isEmpty()) {
                                Ui.toast("Pick some tracks first")
                            } else {
                                picked.forEach { Repo.removeFromPlaylist(playlist.id, it.id) }
                                Ui.toast("Removed ${picked.size} tracks")
                                selected.clear()
                                selecting = false
                            }
                        }
                    }
                }
            }

            if (playlist.tracks.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().height(200.dp)) {
                        EmptyState("This playlist is empty", "Use Add to search the Archive and add whole albums.", action = "Add songs") { showAdd = true }
                    }
                }
            }

            items(playlist.tracks.size) { index ->
                val track = playlist.tracks[index]
                TrackRow(
                    track = track,
                    position = index + 1,
                    isCurrent = playback.state.mediaId == track.id,
                    isPlaying = playback.state.isPlaying,
                    liked = Repo.isLiked(track),
                    selected = selected.containsKey(track.id),
                    onClick = {
                        if (selecting) toggleSelection(track.id)
                        else playback.playTracks(
                            playlist.tracks,
                            index,
                            false,
                            "Playlist • ${playlist.name}",
                            key = QueueKey.playlist(playlist.id),
                        )
                    },
                    onLongPress = {
                        selecting = true
                        selected[track.id] = true
                    },
                    onLike = { if (!selecting) Repo.toggleLike(track) },
                    onMenu = if (selecting) null else ({ tracksMenu = track }),
                )
            }
        }
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Edit playlist", color = TextPrimary) },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name", color = Muted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, cursorColor = Accent),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description", color = Muted) },
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, cursorColor = Accent),
                    )
                    Spacer(Modifier.height(10.dp))
                    PlaylistActions(
                        playlist = playlist,
                        onRename = {
                            Repo.renamePlaylist(playlist.id, name, description)
                            showRename = false
                            Ui.toast("Playlist saved")
                        },
                        onDuplicate = {
                            Repo.duplicatePlaylist(playlist.id)
                            showRename = false
                            Ui.toast("Playlist duplicated")
                        },
                        onPin = { Repo.togglePin(playlist.id); showRename = false },
                        onShare = {
                            val code = Repo.exportPlaylist(playlist.id)
                            if (code != null) shareText(context, "XPDevs Music playlist “${playlist.name}”\n\n$code")
                            showRename = false
                        },
                        onDelete = {
                            Repo.deletePlaylist(playlist.id)
                            showRename = false
                            onDeleted()
                            Ui.toast("Playlist deleted")
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.renamePlaylist(playlist.id, name, description)
                    showRename = false
                }) { Text("Save", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Close", color = Muted) } },
            containerColor = CardHigh,
        )
    }

    val menuTrack = tracksMenu
    if (menuTrack != null) {
        val index = playlist.tracks.indexOfFirst { it.id == menuTrack.id }
        ModalBottomSheet(
            onDismissRequest = { tracksMenu = null },
            sheetState = rememberModalBottomSheetState(),
            shape = SheetShape,
            containerColor = Surface2,
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Artwork(menuTrack.art, 44.dp, corner = 6.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(menuTrack.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(menuTrack.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                MenuAction("Play next") { playback.playNext(menuTrack); tracksMenu = null }
                MenuAction("Add to queue") { playback.addToQueue(menuTrack); tracksMenu = null }
                if (index > 0) MenuAction("Move up") { Repo.moveInPlaylist(playlist.id, index, index - 1); tracksMenu = null }
                if (index in 0 until playlist.tracks.size - 1) MenuAction("Move down") { Repo.moveInPlaylist(playlist.id, index, index + 1); tracksMenu = null }
                MenuAction("Go to album") { onOpenRelease(menuTrack.releaseId); tracksMenu = null }
                MenuAction("More options") { onMenuTrack(menuTrack); tracksMenu = null }
                MenuAction("Remove from this playlist", danger = true) {
                    Repo.removeFromPlaylist(playlist.id, menuTrack.id)
                    tracksMenu = null
                }
            }
        }
    }

    if (showFolder) {
        AlertDialog(
            onDismissRequest = { showFolder = false },
            title = { Text("Move to folder", color = TextPrimary) },
            text = {
                Column {
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it.take(40) },
                        label = { Text("Folder name", color = Muted) },
                        placeholder = { Text("Leave empty for no folder", color = Muted) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = Accent,
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    val existing = Repo.playlistFolders()
                    if (existing.isNotEmpty()) {
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            existing.forEach { name ->
                                Pill(name, folderName == name) { folderName = name }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.setPlaylistFolder(playlist.id, folderName)
                    showFolder = false
                    Ui.toast(if (folderName.isBlank()) "Folder cleared" else "Moved to $folderName")
                }) { Text("Save", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { showFolder = false }) { Text("Cancel", color = Muted) } },
            containerColor = CardHigh,
        )
    }

    if (showAdd) {
        AddSongsSheet(
            onDismiss = { showAdd = false },
            onAddRelease = { release ->
                scope.launch {
                    val detail = runCatching { Ia.detail(release.id) }.getOrNull()
                    if (detail == null) {
                        Ui.toast("Couldn't load that album")
                    } else {
                        Repo.addToPlaylist(playlist.id, detail.tracks)
                        Ui.toast("Added ${detail.tracks.size} songs from ${release.title}")
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSongsSheet(onDismiss: () -> Unit, onAddRelease: (Release) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Release>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(query) {
        val text = query.trim()
        if (text.length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(400)
        loading = true
        results = runCatching {
            Ia.search("mediatype:(audio) AND format:(\"VBR MP3\") AND (title:($text) OR creator:($text))", rows = 25)
        }.getOrDefault(emptyList())
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface1,
    ) {
        Column(Modifier.fillMaxWidth().height(520.dp)) {
            Text("Add songs", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search albums and collections", color = Muted) },
                singleLine = true,
                shape = Radii.field,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Surface2,
                    unfocusedContainerColor = Surface2,
                    focusedBorderColor = Accent.copy(alpha = 0.55f),
                    unfocusedBorderColor = OutlineSoft,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = Accent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (loading) {
                StatusPanel("Searching…", loading = true)
            } else {
                LazyColumn {
                    items(results, key = { it.id }) { release ->
                        ReleaseRow(release, onClick = { onAddRelease(release) })
                    }
                    if (results.isEmpty()) {
                        item { Text("Type at least two characters to search the Archive.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun MenuAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.xl, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (danger) Danger else TextPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
