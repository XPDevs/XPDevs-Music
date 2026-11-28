package app.spotless.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.cast.Cast
import app.spotless.mobile.cast.CastOs
import app.spotless.mobile.cast.CastSheet
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.GENRES
import app.spotless.mobile.data.Net
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Shelves
import app.spotless.mobile.data.Track
import app.spotless.mobile.net.Ia
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Library : Route
    data class ReleaseDetail(val id: String) : Route
    data class Artist(val name: String, val art: String?) : Route
    data class ArtistSearch(val name: String) : Route
    data class ArtistLiked(val name: String) : Route
    data class PlaylistDetail(val id: String) : Route
    data class Collection(val title: String, val query: String, val sort: String?) : Route
    data object Liked : Route
    data object Queue : Route
    data object Settings : Route
    data object Stats : Route
    data object Downloads : Route
    data object Storage : Route
    data object Profile : Route
    data object History : Route
    data object Duplicates : Route
    data object Verified : Route
}

private fun Route.depth(): Int = when (this) {
    Route.Home, Route.Search, Route.Library -> 0
    else -> 1
}

private fun Route.tabIndex(): Int = when (this) {
    Route.Home -> 0
    Route.Search -> 1
    Route.Library -> 2
    else -> -1
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotlessApp(initialReleaseId: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    remember {
        Repo.init(context)
        Downloads.init(context)
        Downloads.wifiOnly = Repo.settings().downloadWifiOnly
        true
    }

    val repository by Repo.state.collectAsState()
    if (!repository.settings.onboarded) {
        OnboardingScreen { profile, picked ->
            Repo.updateProfile { profile }
            Repo.updateSettings { it.copy(onboarded = true, interests = picked) }
        }
        return
    }

    val playback = remember { PlaybackHandle(context, scope) }
    DisposableEffect(Unit) {
        playback.connect()
        onDispose {
            playback.release()
            Repo.flush()
        }
    }

    val nav = remember { mutableStateListOf<Route>(Route.Home) }
    var nowPlaying by remember { mutableStateOf(false) }
    var castOpen by remember { mutableStateOf(false) }
    var menuTrack by remember { mutableStateOf<Track?>(null) }
    var pickerTracks by remember { mutableStateOf<List<Track>?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }
    var createOpen by remember { mutableStateOf(false) }
    var smartOpen by remember { mutableStateOf(false) }
    var importCode by remember { mutableStateOf("") }

    LaunchedEffect(initialReleaseId) {
        if (!initialReleaseId.isNullOrBlank()) {
            nav.add(Route.ReleaseDetail(initialReleaseId))
        }
    }

    // The CastOS screen pushes its state over its socket; init only restores the pairing.
    LaunchedEffect(Unit) { CastOs.init() }
    // A daily local snapshot, so a reset or a bad merge never costs the whole library.
    LaunchedEffect(Unit) { Repo.autoBackupIfDue(context) }

    // Casting is a permanent feature now, and it is polled rather than event-driven so a
    // missing Play Services update can't crash the app.
    LaunchedEffect(Unit) {
        Cast.init(context)
        while (true) {
            Cast.sync()
            // Fast while a TV is actually playing, slow otherwise: the session poll is a binder
            // round trip, and there is no reason to pay for it four times a second when idle.
            delay(if (Cast.casting) 700 else 3_000)
        }
    }

    LaunchedEffect(playback.notice) {
        playback.notice?.let {
            Ui.toast(it)
            playback.clearNotice()
        }
    }

    fun go(route: Route) {
        nav.add(route)
    }

    BackHandler(enabled = createOpen || smartOpen || menuTrack != null || pickerTracks != null || nowPlaying || castOpen || nav.size > 1) {
        when {
            castOpen -> castOpen = false
            createOpen -> createOpen = false
            smartOpen -> smartOpen = false
            menuTrack != null -> menuTrack = null
            pickerTracks != null -> pickerTracks = null
            nowPlaying -> nowPlaying = false
            nav.size > 1 -> nav.removeAt(nav.lastIndex)
        }
    }

    val state = playback.state
    val route = nav.last()
    val tab = route.tabIndex()
    val online by Net.online.collectAsState()

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                Column(Modifier.navigationBarsPadding()) {
                    AnimatedVisibility(
                        visible = !state.idle,
                        enter = fadeIn(tween(Motion.base, easing = Motion.ease)) +
                            expandVertically(tween(Motion.slow, easing = Motion.ease), expandFrom = Alignment.Bottom),
                        exit = fadeOut(tween(Motion.quick, easing = Motion.leaveEase)) +
                            shrinkVertically(tween(Motion.base, easing = Motion.ease), shrinkTowards = Alignment.Bottom),
                    ) {
                        MiniPlayer(
                            state = state,
                            onOpen = { nowPlaying = true },
                            onToggle = { playback.togglePlayPause() },
                            onNext = { playback.next() },
                            onPrevious = { playback.previous() },
                            onQueue = { go(Route.Queue) },
                        )
                    }
                    AnimatedVisibility(
                        visible = !online,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Top),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Top),
                    ) {
                        OfflineBanner(onOpenDownloads = { go(Route.Downloads) })
                    }
                    BottomBar(tab) { index ->
                        when (index) {
                            3 -> createOpen = true
                            else -> {
                                val target = when (index) {
                                    1 -> Route.Search
                                    2 -> Route.Library
                                    else -> Route.Home
                                }
                                nav.clear()
                                nav.add(target)
                            }
                        }
                    }
                }
            },
        ) { inner ->
            Box(Modifier.fillMaxSize().padding(inner)) {
                AnimatedContent(
                    targetState = route,
                    transitionSpec = {
                        val from = initialState.depth()
                        val to = targetState.depth()
                        when {
                            from == 0 && to == 0 -> Motion.dissolve()
                            to > from -> Motion.push()
                            else -> Motion.pop()
                        }
                    },
                    label = "route",
                ) { current ->
                    when (current) {
                        Route.Home -> HomeScreen(
                            playback = playback,
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                            onOpenQuery = { title, query, sort -> go(Route.Collection(title, query, sort)) },
                            onOpenGenre = { label -> go(Route.Collection(label, genreQuery(label), "downloads desc")) },
                            onOpenLiked = { go(Route.Liked) },
                            onOpenDownloads = { go(Route.Downloads) },
                            onOpenStats = { go(Route.Stats) },
                            onOpenSettings = { go(Route.Settings) },
                            onOpenSearch = {
                                nav.clear()
                                nav.add(Route.Search)
                            },
                            onOpenPlaylist = { go(Route.PlaylistDetail(it)) },
                            onOpenProfile = { go(Route.Profile) },
                            onResume = {
                                if (playback.state.idle) playback.restoreSaved() else nowPlaying = true
                            },
                        )

                        Route.Search -> SearchScreen(
                            playback = playback,
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                            onOpenArtist = { name, art -> go(Route.Artist(name, art)) },
                            onOpenPlaylist = { go(Route.PlaylistDetail(it)) },
                            onOpenGenre = { label -> go(Route.Collection(label, genreQuery(label), "downloads desc")) },
                            onMenuTrack = { menuTrack = it },
                        )

                        Route.Library -> LibraryScreen(
                            playback = playback,
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                            onOpenArtist = { name, art -> go(Route.Artist(name, art)) },
                            onOpenPlaylist = { go(Route.PlaylistDetail(it)) },
                            onOpenLiked = { go(Route.Liked) },
                            onOpenDownloads = { go(Route.Downloads) },
                            onOpenStats = { go(Route.Stats) },
                            onOpenSettings = { go(Route.Settings) },
                            onMenuTrack = { menuTrack = it },
                            onAddToPlaylist = { pickerTracks = listOf(it) },
                            onAddTracks = { pickerTracks = it },
                            onOpenProfile = { go(Route.Profile) },
                        )

                        is Route.ReleaseDetail -> ReleaseScreen(
                            releaseId = current.id,
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenArtist = { name, art -> go(Route.Artist(name, art)) },
                            onMenuTrack = { menuTrack = it },
                            onAddToPlaylist = { pickerTracks = it },
                        )

                        is Route.Artist -> ArtistScreen(
                            name = current.name,
                            art = current.art,
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                            onSearchThisArtist = { go(Route.ArtistSearch(current.name)) },
                            onOpenLikedFromArtist = { go(Route.ArtistLiked(current.name)) },
                        )

                        is Route.ArtistSearch -> ArtistSearchScreen(
                            name = current.name,
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onMenuTrack = { menuTrack = it },
                        )

                        is Route.ArtistLiked -> ArtistLikedScreen(
                            name = current.name,
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onMenuTrack = { menuTrack = it },
                        )

                        is Route.Collection -> QueryScreen(
                            title = current.title,
                            query = current.query,
                            sort = current.sort,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                        )

                        is Route.PlaylistDetail -> PlaylistScreen(
                            playlistId = current.id,
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                            onMenuTrack = { menuTrack = it },
                            onDeleted = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onAddToPlaylist = { pickerTracks = it },
                        )

                        Route.Liked -> LikedScreen(
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onMenuTrack = { menuTrack = it },
                        )

                        Route.Queue -> QueueScreen(playback) { if (nav.size > 1) nav.removeAt(nav.lastIndex) }

                        Route.Settings -> SettingsScreen(
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenDownloads = { go(Route.Downloads) },
                            onOpenStats = { go(Route.Stats) },
                            onOpenProfile = { go(Route.Profile) },
                            onOpenPlaylist = { go(Route.PlaylistDetail(it)) },
                            onOpenHistory = { go(Route.History) },
                            onReplayOnboarding = { Repo.updateSettings { it.copy(onboarded = false) } },
                            onOpenDuplicates = { go(Route.Duplicates) },
                            onOpenVerified = { go(Route.Verified) },
                        )

                        Route.Profile -> ProfileScreen(
                            playback = playback,
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenLiked = { go(Route.Liked) },
                            onOpenStats = { go(Route.Stats) },
                            onOpenPlaylist = { go(Route.PlaylistDetail(it)) },
                            onOpenRelease = { go(Route.ReleaseDetail(it)) },
                        )

                        Route.History -> HistoryScreen(playback) { if (nav.size > 1) nav.removeAt(nav.lastIndex) }

                        Route.Stats -> StatsScreen(
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenArtist = { name -> go(Route.Artist(name, null)) },
                            onOpenGenre = { label -> go(Route.Collection(label, genreQuery(label), "downloads desc")) },
                            onOpenHistory = { go(Route.History) },
                        )

                        Route.Duplicates -> DuplicatesScreen { if (nav.size > 1) nav.removeAt(nav.lastIndex) }

                        Route.Verified -> VerifiedArtistsScreen(
                            onBack = { if (nav.size > 1) nav.removeAt(nav.lastIndex) },
                            onOpenArtist = { name -> go(Route.Artist(name, null)) },
                        )

                        Route.Downloads -> DownloadsScreen(playback) { if (nav.size > 1) nav.removeAt(nav.lastIndex) }

                        Route.Storage -> StorageScreen { if (nav.size > 1) nav.removeAt(nav.lastIndex) }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = nowPlaying && !state.idle,
            enter = slideInVertically(tween(Motion.slow, easing = Motion.ease)) { it } +
                fadeIn(tween(Motion.base, easing = Motion.ease)),
            exit = slideOutVertically(tween(Motion.base, easing = Motion.ease)) { it } +
                fadeOut(tween(Motion.quick, easing = Motion.leaveEase)),
        ) {
            val current = playback.currentTrack()
            NowPlayingScreen(
                state = state,
                playback = playback,
                liked = current != null && Repo.isLiked(current),
                onToggleLike = { if (current != null) Repo.toggleLike(current) },
                onClose = { nowPlaying = false },
                onOpenQueue = { nowPlaying = false; go(Route.Queue) },
                onAddToPlaylist = { pickerTracks = listOf(it) },
                onOpenArtist = { name, art -> nowPlaying = false; go(Route.Artist(name, art)) },
                onOpenRelease = { id -> nowPlaying = false; go(Route.ReleaseDetail(id)) },
                onOpenSettings = { nowPlaying = false; go(Route.Settings) },
                onOpenSource = { key ->
                    nowPlaying = false
                    when {
                        key.startsWith(QueueKey.PLAYLIST) -> go(Route.PlaylistDetail(key.removePrefix(QueueKey.PLAYLIST)))
                        key.startsWith(QueueKey.RELEASE) -> go(Route.ReleaseDetail(key.removePrefix(QueueKey.RELEASE)))
                        key.startsWith(QueueKey.ARTIST) ->
                            go(Route.Artist(key.removePrefix(QueueKey.ARTIST), playback.currentTrack()?.art))
                        key == QueueKey.LIKED -> go(Route.Liked)
                        key == QueueKey.DOWNLOADS -> go(Route.Downloads)
                    }
                },
                onOpenCast = { castOpen = true },
                onLongPressArt = { menuTrack = it },
            )
        }

        if (castOpen) {
            val label = playback.state.queueTitle.ifBlank { "XPDevs Music" }
            CastSheet(
                onDismiss = { castOpen = false },
                onHandOff = {
                    // The picker only chooses a route; the queue is handed over once the
                    // session is up, so the TV starts playing the right track.
                    if (!Cast.casting) {
                        Cast.handoffOnConnect(
                            tracks = playback.queueTracks(),
                            startIndex = playback.currentIndex(),
                            label = label,
                        ) { playback.pause() }
                    }
                },
                onSendQueue = {
                    CastOs.cast(playback.queueTracks(), playback.currentIndex(), label) {
                        playback.pause()
                    }
                },
            )
        }

        val track = menuTrack
        if (track != null) {
            TrackMenuSheet(
                track = track,
                playback = playback,
                onDismiss = { menuTrack = null },
                onOpenRelease = { menuTrack = null; go(Route.ReleaseDetail(it)) },
                onOpenArtist = { name, art -> menuTrack = null; go(Route.Artist(name, art)) },
                onAddToPlaylist = { pickerTracks = listOf(track); menuTrack = null },
            )
        }

        val picking = pickerTracks
        if (picking != null) {
            ModalBottomSheet(
                onDismissRequest = { pickerTracks = null },
                sheetState = rememberModalBottomSheetState(),
                shape = SheetShape,
                containerColor = Surface2,
            ) {
                Column(Modifier.padding(bottom = 24.dp)) {
                    Text(
                        text = "Add ${if (picking.size == 1) "song" else "${picking.size} songs"} to a playlist",
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    val playlists = Repo.current().playlists
                    playlists.forEach { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Repo.addToPlaylist(playlist.id, picking)
                                    Ui.toast("Added to ${playlist.name}")
                                    pickerTracks = null
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.QueueMusic, null, tint = Muted)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(playlist.name, color = TextPrimary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${playlist.tracks.size} songs", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            placeholder = { Text("New playlist name", color = Muted, fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = Accent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Pill("Create", true) {
                            val created = Repo.createPlaylist(newPlaylistName.ifBlank { "New playlist" }, picking)
                            newPlaylistName = ""
                            pickerTracks = null
                            Ui.toast("Created ${created.name}")
                        }
                    }
                }
            }
        }

        if (createOpen) {
            ModalBottomSheet(
                onDismissRequest = { createOpen = false },
                sheetState = rememberModalBottomSheetState(),
                shape = SheetShape,
                containerColor = Surface2,
            ) {
                Column(Modifier.padding(bottom = 28.dp)) {
                    Text(
                        "Create",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                    MenuRow(Icons.Rounded.Add, "New playlist") {
                        val count = Repo.current().playlists.size + 1
                        val created = Repo.createPlaylist("My playlist #$count")
                        createOpen = false
                        Ui.toast("Created ${created.name}")
                        go(Route.PlaylistDetail(created.id))
                    }
                    MenuRow(Icons.Rounded.Tune, "Smart playlist") {
                        createOpen = false
                        smartOpen = true
                    }
                    MenuRow(Icons.Rounded.Memory, "Storage") {
                        createOpen = false
                        go(Route.Storage)
                    }
                    MenuRow(Icons.Rounded.Radio, "Start a radio station") {
                        val seed = Repo.current().recent.firstOrNull() ?: Repo.current().liked.firstOrNull()
                        createOpen = false
                        if (seed == null) Ui.toast("Play something first and the radio follows on")
                        else playback.startRadio(seed)
                    }
                    MenuRow(Icons.Rounded.PlaylistAdd, "Import a playlist code") {
                        createOpen = false
                        nav.clear()
                        nav.add(Route.Library)
                    }
                    MenuRow(Icons.Rounded.Insights, "Listening stats") {
                        createOpen = false
                        go(Route.Stats)
                    }
                    MenuRow(Icons.Rounded.Settings, "Settings") {
                        createOpen = false
                        go(Route.Settings)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = importCode,
                            onValueChange = { importCode = it },
                            placeholder = { Text("SPOTLESS1:…", color = Muted, fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = Accent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Pill("Import", false) {
                            val imported = Repo.importPlaylist(importCode)
                            if (imported == null) {
                                Ui.toast("That code could not be read")
                            } else {
                                importCode = ""
                                createOpen = false
                                Ui.toast("Imported ${imported.name}")
                                go(Route.PlaylistDetail(imported.id))
                            }
                        }
                    }
                }
            }
        }

        if (smartOpen) {
            SmartPlaylistSheet(
                onDismiss = { smartOpen = false },
                onCreate = { name, rule ->
                    val created = Repo.createSmartPlaylist(name, rule)
                    smartOpen = false
                    Ui.toast("Created ${created.name}")
                    go(Route.PlaylistDetail(created.id))
                },
            )
        }

        val message = playback.error
        if (message != null) {
            Surface(
                color = Color(0xFF4A1930),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            ) {
                Column(Modifier.padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 10.dp)) {
                    Text(message, color = TextPrimary, fontSize = 12.sp)
                    Text(
                        "Dismiss",
                        color = Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp).clickable { playback.clearError() },
                    )
                }
            }
        }

        val toast = Ui.toastText
        LaunchedEffect(toast) {
            if (toast != null) {
                delay(2600)
                if (Ui.toastText == toast) Ui.toastText = null
            }
        }
        AnimatedVisibility(
            visible = toast != null && message == null && !createOpen,
            enter = slideInVertically(tween(240)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 138.dp),
        ) {
            Surface(color = Surface3, shape = RoundedCornerShape(14.dp), shadowElevation = 8.dp) {
                Text(
                    text = toast.orEmpty(),
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = playback.preparing,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(color = Surface3.copy(alpha = 0.96f), shape = RoundedCornerShape(14.dp), shadowElevation = 10.dp) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Space.m))
                    Text(playback.preparingLabel, color = TextPrimary, fontSize = 12.5.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackMenuSheet(
    track: Track,
    playback: PlaybackHandle,
    onDismiss: () -> Unit,
    onOpenRelease: (String) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onAddToPlaylist: () -> Unit,
) {
    val context = LocalContext.current
    val liked = Repo.isLiked(track)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = Space.xl, vertical = 10.dp)) {
                Artwork(track.art, 50.dp, corner = 8.dp, seed = track.title)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MenuRow(Icons.Rounded.Favorite, if (liked) "Remove from Liked Songs" else "Save to Liked Songs") {
                Repo.toggleLike(track)
                onDismiss()
            }
            MenuRow(Icons.Rounded.QueueMusic, "Add to queue") {
                playback.addToQueue(track)
                onDismiss()
            }
            MenuRow(Icons.Rounded.PlaylistAdd, "Play next") {
                playback.playNext(track)
                onDismiss()
            }
            MenuRow(Icons.Rounded.PlaylistAdd, "Add to playlist") { onAddToPlaylist() }
            if (Downloads.isDownloaded(track.id)) {
                MenuRow(Icons.Rounded.Delete, "Delete download") {
                    Downloads.remove(track.id)
                    Ui.toast("Download deleted")
                    onDismiss()
                }
            } else {
                MenuRow(Icons.Rounded.Download, "Download") {
                    val started = Downloads.enqueue(listOf(track), Repo.settings().downloadFormat)
                    Ui.toast(if (started == 0) "Already downloaded" else "Downloading ${track.title}")
                    onDismiss()
                }
            }
            MenuRow(Icons.Rounded.Radio, "Start radio") {
                playback.startRadio(track)
                onDismiss()
            }
            MenuRow(Icons.Rounded.OpenInNew, "Go to album") { onOpenRelease(track.releaseId) }
            MenuRow(Icons.Rounded.Share, "Share") {
                shareText(context, "${track.title}, ${track.artist}\n${Ia.detailsUrl(track.releaseId)}")
                onDismiss()
            }
        }
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.xl, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Surface3),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(Space.m))
        Text(label, style = Type.menu, color = TextPrimary)
    }
}

/** Small persistent strip above the tab bar while the phone has no connection. */
@Composable
private fun OfflineBanner(onOpenDownloads: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF241E14))
            .clickable(onClick = onOpenDownloads)
            .padding(horizontal = Space.gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = Color(0xFFE8B25C),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = "You're offline \u2014 connect to the internet to stream music",
            color = Color(0xFFF0DCC0),
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Space.s))
        Text(
            text = "Downloads",
            color = Color(0xFFE8B25C),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun genreQuery(label: String): String =
    GENRES.firstOrNull { it.label == label }?.query ?: Shelves.NEW_MUSIC
