package app.spotless.mobile.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.ArchiveFilters
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.GENRES
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Playlist
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Release
import app.spotless.mobile.data.Track
import app.spotless.mobile.data.dedupeArtists
import app.spotless.mobile.data.dedupeReleases
import app.spotless.mobile.data.dedupeTrackKey
import app.spotless.mobile.data.dedupeTracks
import app.spotless.mobile.data.downloadedIdsOf
import app.spotless.mobile.data.offlineSearchPool
import app.spotless.mobile.data.searchOfflineArtists
import app.spotless.mobile.data.searchOfflineTracks
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FILTERS = listOf("All", "Songs", "Albums", "Artists", "Playlists")

/**
 * Which sections a run fills: the chip, the connection state and the archive filters. The typed text
 * is deliberately left out, so editing the query keeps the current results on screen while the next
 * request is in flight and only a different section set blanks them.
 */
private fun searchScope(filter: String, online: Boolean, filters: ArchiveFilters): String =
    buildString {
        append(filter)
        append('|').append(if (online) "on" else "off")
        append('|').append(filters.kind)
        append('|').append(filters.collection)
        append('|').append(filters.creator)
        append('|').append(filters.yearFrom)
        append('|').append(filters.yearTo)
        append('|').append(filters.sort)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    playback: PlaybackHandle,
    onOpenRelease: (String) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
    onMenuTrack: (Track) -> Unit,
) {
    val library by Repo.state.collectAsState()
    val online by Net.online.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var albums by remember { mutableStateOf<List<Release>>(emptyList()) }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Pair<String, String?>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var filters by remember { mutableStateOf(ArchiveFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    // Which chip and filter combination the three lists below belong to. Written once a run has
    // filled them, read by the layout so sections a chip does not produce can never be drawn.
    var resultScope by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current

    LaunchedEffect(query, filter, online, filters) {
        val text = query.trim()
        val scope = searchScope(filter, online, filters)
        if (text.length < 2) {
            albums = emptyList(); tracks = emptyList(); artists = emptyList(); error = null
            resultScope = scope
            return@LaunchedEffect
        }
        // A pasted archive.org link points at one item, so it is opened instead of searched.
        if (Ia.identifierFromUrl(text) != null) {
            albums = emptyList(); tracks = emptyList(); artists = emptyList(); error = null
            resultScope = scope
            return@LaunchedEffect
        }
        if (!online) {
            // Offline search runs over what is already on the phone instead of the Archive.
            val state = Repo.current()
            val downloaded = Downloads.downloadedTracks()
            val pool = offlineSearchPool(downloaded, state.playlists, state.liked, downloadedIdsOf(Downloads.entries.value.values))
            albums = emptyList()
            error = null
            tracks = searchOfflineTracks(text, pool)
            artists = searchOfflineArtists(text, state.artists)
            resultScope = scope
            return@LaunchedEffect
        }
        delay(380)
        error = null
        // A run only fetches the sections its chip asks for, so the ones it will not touch are
        // dropped now rather than surviving as leftovers from the previous query.
        if (filter != "Albums" && filter != "All") albums = emptyList()
        if (filter != "Songs" && filter != "All") tracks = emptyList()
        if (filter != "Artists" && filter != "All") artists = emptyList()
        try {
            val escaped = text.replace("\"", " ").replace("(", " ").replace(")", " ")
            val albumQuery = if (filters.active) {
                Ia.queryFor(text, filters)
            } else {
                "mediatype:(audio) AND format:(\"VBR MP3\") AND " +
                    "(title:($escaped) OR creator:($escaped) OR subject:($escaped))"
            }
            // The three sections used to run one after another, so a search cost three
            // round trips in series. They now run together, and the track rows reuse the album
            // response instead of asking archive.org the same question a second time.
            coroutineScope {
                val albumDeferred: Deferred<List<Release>>? = if (filter == "Albums" || filter == "All") {
                    async<List<Release>> {
                        runCatching {
                            Ia.search(albumQuery, rows = 40, sort = filters.sort.takeIf { filters.active })
                        }.getOrDefault(emptyList<Release>())
                    }
                } else null
                val artistJob = if (filter == "Artists" || filter == "All") {
                    launch { artists = runCatching { Ia.artistNames(text) }.getOrDefault(emptyList()) }
                } else null
                val trackJob = if (filter == "Songs" || filter == "All") {
                    launch {
                        val seed = albumDeferred?.await()?.take(10)
                        tracks = runCatching { Ia.searchTracks(text, 30, filters, sources = seed) }
                            .getOrDefault(emptyList())
                    }
                } else null
                albums = albumDeferred?.await().orEmpty()
                trackJob?.join()
                artistJob?.join()
                // A removed or merged artist must stay gone: the Archive is asked fresh every
                // time, so the local merge map is applied to its answer before anything is shown.
                albums = dedupeReleases(
                    albums
                        .filterNot { Repo.isHiddenArtist(it.creator) }
                        .map { it.copy(creator = Repo.canonicalArtistName(it.creator)) },
                )
                tracks = dedupeTracks(
                    tracks
                        .filterNot { Repo.isHiddenArtist(it.artist) }
                        .map { it.copy(artist = Repo.canonicalArtistName(it.artist)) },
                )
                artists = dedupeArtists(
                    artists
                        .filterNot { Repo.isHiddenArtist(it.first) }
                        .map { (artistName, artistArt) ->
                            Repo.canonicalArtistName(artistName) to artistArt
                        },
                )
            }
            resultScope = scope
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A newer query replaced this one; its own run owns the lists from here.
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Search failed"
            resultScope = scope
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(start = Space.gutter, top = 10.dp, bottom = 2.dp)) {
            Eyebrow("FIND YOUR NEXT FAVOURITE")
            Spacer(Modifier.height(1.dp))
            Text("Search", style = Type.screen, color = TextPrimary)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("What do you want to listen to?", color = Muted, fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Muted) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Clear", tint = Muted)
                    }
                }
            },
            singleLine = true,
            shape = Radii.field,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                Repo.addSearch(query)
                focus.clearFocus()
            }),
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
                .padding(horizontal = Space.gutter, vertical = 10.dp),
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            modifier = Modifier.padding(bottom = Space.xs),
        ) {
            items(FILTERS) { label ->
                Pill(label, filter == label) {
                    filter = label
                    Repo.addSearch(query)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Space.gutter, end = Space.gutter, bottom = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(if (filters.active) "Filters \u2022 on" else "Filters", filters.active) { showFilters = true }
            if (filters.active) {
                Spacer(Modifier.width(Space.s))
                Text(
                    filters.summary,
                    style = Type.meta,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Reset",
                    style = Type.action,
                    color = Accent,
                    modifier = Modifier
                        .clickable { filters = ArchiveFilters() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }

        val text = query.trim()
        val fresh = resultScope == searchScope(filter, online, filters)
        val archiveId = remember(text) { Ia.identifierFromUrl(text) }
        if (archiveId != null) {
            Column(Modifier.padding(horizontal = Space.gutter, vertical = Space.xs)) {
                GroupHeading("Archive link")
                Spacer(Modifier.height(Space.m))
                ArchiveLinkCard(archiveId) { onOpenRelease(archiveId) }
                Spacer(Modifier.height(Space.s))
                Text(
                    "XPDevs Music opens the item where it lives, so it streams from its original archive.org page and nothing is copied.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            }
            return@Column
        }
        if (text.length < 2) {
            LazyColumn(contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp)) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = TextTertiary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(Space.s))
                        Text(
                            "Paste an archive.org/details/\u2026 link to open that album or recording.",
                            style = Type.meta,
                            color = TextTertiary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(Space.m))
                }
                if (library.searches.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GroupHeading("Recent searches", Modifier.weight(1f))
                            Text(
                                "Clear",
                                style = Type.action,
                                color = TextSecondary,
                                modifier = Modifier.clickable { Repo.clearSearches() }.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                    items(library.searches) { term ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { query = term }
                                .padding(horizontal = Space.gutter, vertical = 6.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(Surface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(Space.m))
                            Text(term, color = TextPrimary, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = { Repo.removeSearch(term) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Remove \u201C$term\u201D from recent searches", tint = TextTertiary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
                if (online) {
                    item {
                        SectionHeader("Browse all")
                    }
                    item {
                        Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                            GENRES.chunked(2).forEach { row ->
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
                }
            }
            return@Column
        }

        // This chip and filter combination has not filled the lists yet, so the rows still in them
        // were fetched for another one. Typing does not get here: the text is not part of the scope.
        if (!fresh) {
            StatusPanel("Searching the Archive…", loading = true)
            return@Column
        }
        if (error != null) {
            StatusPanel(error, onRetry = { query = query.trim() + " " })
            return@Column
        }

        // Unified search: the same text looks through what the listener owns as well as the
        // Archive, so a song saved yesterday is one tap away instead of scrolling past results.
        val inLibrary = remember(text, library.liked, library.recent) {
            if (text.length < 2) emptyList() else {
                // Liked, downloaded and recently played copies of one recording are one row, not
                // three: the same upload reaching the library through different doors is normal.
                val pool = dedupeTracks(library.liked + Downloads.downloadedTracks() + library.recent)
                pool.filter { track ->
                    track.title.contains(text, true) || track.artist.contains(text, true) ||
                        track.album.contains(text, true)
                }.take(6)
            }
        }
        // A recording already shown under "In your library" does not appear again as a Top track.
        val libraryKeys = remember(inLibrary) {
            inLibrary.mapTo(HashSet()) { dedupeTrackKey(it.title, it.artist) }
        }
        val visibleTracks = remember(tracks, libraryKeys) {
            tracks.filterNot { dedupeTrackKey(it.title, it.artist) in libraryKeys }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
            if (!online) {
                item {
                    OfflineNote("Offline \u2014 matching downloaded songs, your playlists and followed artists.")
                }
            }
            if (filter == "All" && inLibrary.isNotEmpty()) {
                item { SectionHeader("In your library") }
                items(inLibrary.size) { index ->
                    val track = inLibrary[index]
                    TrackRow(
                        track = track,
                        position = index + 1,
                        isCurrent = playback.state.mediaId == track.id,
                        isPlaying = playback.state.isPlaying,
                        liked = Repo.isLiked(track),
                        onClick = { playback.playTracks(inLibrary, index, false, "Your library \u2022 $text") },
                        onLike = { Repo.toggleLike(track) },
                        onMenu = { onMenuTrack(track) },
                    )
                }
            }
            if (filter == "Playlists") {
                val matches = library.playlists.filter { it.name.contains(text, true) || it.description.contains(text, true) }
                if (matches.isEmpty()) {
                    item { EmptyState("No playlists match", "Playlists you create show up here.") }
                }
                items(matches, key = { it.id }) { playlist ->
                    PlaylistRow(playlist) { onOpenPlaylist(playlist.id) }
                }
                return@LazyColumn
            }
            if (albums.isNotEmpty()) {
                item { SectionHeader("Albums & collections") }
                items(albums.take(if (filter == "Albums") 60 else 8), key = { it.id }) { release ->
                    ReleaseRow(release) { onOpenRelease(release.id) }
                }
            }
            if (artists.isNotEmpty()) {
                item { SectionHeader("Artists") }
                items(artists, key = { it.first }) { artist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenArtist(artist.first, artist.second) }
                            .padding(horizontal = Space.gutter, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // A picture the listener set on the artist page follows them into search.
                        Artwork(
                            library.artistBanners[artist.first.trim().lowercase()] ?: artist.second,
                            50.dp,
                            corner = 25.dp,
                            seed = artist.first,
                        )
                        Spacer(Modifier.width(Space.m))
                        Column {
                            Text(artist.first, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Artist", style = Type.meta, color = TextTertiary)
                        }
                    }
                }
            }
            if (visibleTracks.isNotEmpty()) {
                item { SectionHeader(if (filter == "All") "Top tracks" else "Tracks") }
                items(visibleTracks.size) { index ->
                    val track = visibleTracks[index]
                    TrackRow(
                        track = track,
                        position = index + 1,
                        isCurrent = playback.state.mediaId == track.id,
                        isPlaying = playback.state.isPlaying,
                        liked = Repo.isLiked(track),
                        onClick = { playback.playTracks(visibleTracks, index, false, "Search • $text") },
                        onLike = { Repo.toggleLike(track) },
                        onMenu = { onMenuTrack(track) },
                    )
                }
            }
            if (albums.isEmpty() && visibleTracks.isEmpty() && artists.isEmpty() && inLibrary.isEmpty()) {
                item {
                    if (online) {
                        EmptyState("Nothing found for “$text”", "Try an artist, album or genre like “Duke Ellington”.")
                    } else {
                        EmptyState(
                            "Nothing downloaded matches “$text”",
                            "Offline search only covers music already on this phone. Downloads and playlists are searched.",
                        )
                    }
                }
            }
        }
    }
    if (showFilters) {
        ArchiveFilterSheet(
            current = filters,
            onApply = {
                filters = it
                showFilters = false
            },
            onDismiss = { showFilters = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArchiveFilterSheet(
    current: ArchiveFilters,
    onApply: (ArchiveFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(current.kind) }
    var collection by remember { mutableStateOf(current.collection) }
    var creator by remember { mutableStateOf(current.creator) }
    var yearFrom by remember { mutableStateOf(current.yearFrom) }
    var yearTo by remember { mutableStateOf(current.yearTo) }
    var sort by remember { mutableStateOf(current.sort) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface1,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                Icon(Icons.Rounded.Tune, null, tint = Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Archive filters", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                "Narrow the search before it is sent to archive.org.",
                style = Type.meta,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )

            Text("Media type", style = Type.meta, color = TextTertiary, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("all" to "Everything", "music" to "Music", "live" to "Live sets", "audiobooks" to "Audiobooks", "radio" to "Radio")) { (key, label) ->
                    Pill(label, kind == key) { kind = key }
                }
            }

            Text("Sort", style = Type.meta, color = TextTertiary, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    listOf(
                        "downloads desc" to "Most played",
                        "date desc" to "Newest",
                        "week desc" to "This week",
                        "titleSorter asc" to "A\u2013Z",
                    ),
                ) { (key, label) ->
                    Pill(label, sort == key) { sort = key }
                }
            }

            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = collection,
                    onValueChange = { collection = it.take(40) },
                    label = { Text("Collection", color = Muted) },
                    placeholder = { Text("e.g. netlabels, 78rpm, etree", color = Muted) },
                    singleLine = true,
                    shape = Radii.field,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Surface2,
                        unfocusedContainerColor = Surface2,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                        focusedBorderColor = Accent.copy(alpha = 0.55f),
                        unfocusedBorderColor = OutlineSoft,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = creator,
                    onValueChange = { creator = it.take(60) },
                    label = { Text("Creator", color = Muted) },
                    singleLine = true,
                    shape = Radii.field,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Surface2,
                        unfocusedContainerColor = Surface2,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                        focusedBorderColor = Accent.copy(alpha = 0.55f),
                        unfocusedBorderColor = OutlineSoft,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = yearFrom,
                        onValueChange = { yearFrom = it.filter(Char::isDigit).take(4) },
                        label = { Text("Year from", color = Muted) },
                        singleLine = true,
                        shape = Radii.field,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Surface2,
                            unfocusedContainerColor = Surface2,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = Accent,
                            focusedBorderColor = Accent.copy(alpha = 0.55f),
                            unfocusedBorderColor = OutlineSoft,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = yearTo,
                        onValueChange = { yearTo = it.filter(Char::isDigit).take(4) },
                        label = { Text("Year to", color = Muted) },
                        singleLine = true,
                        shape = Radii.field,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Surface2,
                            unfocusedContainerColor = Surface2,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = Accent,
                            focusedBorderColor = Accent.copy(alpha = 0.55f),
                            unfocusedBorderColor = OutlineSoft,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Pill("Apply filters", true) {
                    onApply(
                        ArchiveFilters(
                            kind = kind,
                            collection = collection.trim(),
                            creator = creator.trim(),
                            yearFrom = yearFrom.trim(),
                            yearTo = yearTo.trim(),
                            sort = sort,
                        ),
                    )
                }
                Pill("Clear", false) {
                    kind = "all"
                    collection = ""
                    creator = ""
                    yearFrom = ""
                    yearTo = ""
                    sort = "downloads desc"
                }
            }
        }
    }
}

@Composable
private fun ArchiveLinkCard(id: String, onOpen: () -> Unit) {
    SpotlessCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Public, null, tint = Accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text("Open this Archive item", color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(id, style = Type.meta, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    val rows = Repo.playlistTracks(playlist)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.gutter, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(rows.firstOrNull()?.art ?: playlist.cover, 50.dp, corner = 8.dp, seed = playlist.name)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${if (playlist.smart != null) "Smart playlist" else "Playlist"} • ${rows.size} songs",
                style = Type.meta,
                color = TextTertiary,
            )
        }
    }
}
