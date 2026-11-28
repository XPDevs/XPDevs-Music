package app.spotless.mobile.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Playlist
import app.spotless.mobile.data.Profile
import app.spotless.mobile.data.Repo
import coil.compose.AsyncImage
import java.io.File
import java.net.URI

/**
 * The listener's own page: a full-bleed background picture with the name laid over it, the
 * playable library underneath (liked songs, most played, saved albums), and an edit sheet.
 *
 * The background is whatever URL the listener pastes in Edit profile; when there is none the
 * page falls back to their profile photo, then to a gradient built from their username.
 */
@Composable
fun ProfileScreen(
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenRelease: (String) -> Unit,
) {
    val library by Repo.state.collectAsState()
    val profile = library.profile
    val listState = rememberLazyListState()
    var tab by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }

    val liked = library.liked
    val popular = remember(library.history) {
        library.history.groupBy { it.trackId }
            .mapNotNull { (_, events) -> events.first().trackOrNull()?.let { track -> track to events.size } }
            .sortedByDescending { it.second }
            .take(8)
    }
    val resume = library.playback.track
    val playingLiked = playback.state.isPlaying && playback.state.queueKey == QueueKey.LIKED

    fun playLiked(fromStart: Boolean) {
        if (liked.isEmpty()) {
            Ui.toast("Like a few songs first")
            return
        }
        if (playingLiked && fromStart) {
            playback.togglePlayPause()
        } else if (fromStart) {
            playback.playTracks(liked, 0, false, "Liked songs", key = QueueKey.LIKED)
        } else {
            playback.shufflePlay(liked, "Liked songs", QueueKey.LIKED)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item {
                ProfileHero(
                    profile = profile,
                    onBack = onBack,
                    onEdit = { editing = true },
                )
            }

            item {
                Text(
                    text = buildString {
                        append(formatCount(library.history.size.toLong()))
                        append(if (library.history.size == 1) " play • " else " plays • ")
                        append(liked.size)
                        append(if (liked.size == 1) " liked song • " else " liked songs • ")
                        append(library.playlists.size)
                        append(if (library.playlists.size == 1) " playlist" else " playlists")
                    },
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 2.dp),
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(46.dp, Modifier.pressable(0.94f) { editing = true })
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .pressable(0.95f) { editing = true }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Edit profile", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { playLiked(fromStart = false) }) {
                        Icon(Icons.Rounded.Shuffle, "Shuffle liked songs", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(2.dp))
                    PlayPauseButton(
                        playing = playingLiked,
                        onClick = { playLiked(fromStart = true) },
                        size = 58.dp,
                        background = Accent,
                        foreground = Color.Black,
                    )
                }
            }

            if (resume != null && resume.releaseId.isNotBlank()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Card)
                            .pressable(0.98f) { onOpenRelease(resume.releaseId) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(resume.art, 46.dp, corner = 4.dp, seed = resume.title)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("PICK UP WHERE YOU LEFT OFF", style = Type.eyebrow, color = TextTertiary)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                resume.title,
                                color = TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                resume.artist,
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(Icons.Rounded.KeyboardArrowRight, null, tint = TextTertiary, modifier = Modifier.size(22.dp))
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    listOf("Music", "Playlists", "About").forEachIndexed { index, label ->
                        val active = tab == index
                        val underline by animateDpAsState(if (active) 22.dp else 0.dp, tween(200), label = "profileTabLine")
                        val color by animateColorAsState(if (active) TextPrimary else Muted, tween(200), label = "profileTabColor")
                        Column(
                            modifier = Modifier
                                .pressable(1f) { tab = index }
                                .padding(vertical = 4.dp),
                        ) {
                            Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.width(underline).height(2.dp).background(Accent, RoundedCornerShape(50)))
                        }
                    }
                }
            }

            if (tab == 0) {
                if (liked.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressable(0.99f) { onOpenLiked() }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(contentAlignment = Alignment.BottomEnd) {
                                Artwork(liked.firstOrNull()?.art, 54.dp, corner = 4.dp, seed = "Liked songs")
                                Box(
                                    modifier = Modifier.size(19.dp).clip(CircleShape).background(Accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Favorite, null, tint = Color.Black, modifier = Modifier.size(11.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Liked songs", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "${liked.size} songs • ${library.history.size} plays",
                                    color = Muted,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Icon(Icons.Rounded.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(22.dp))
                        }
                    }
                }

                if (popular.isNotEmpty()) {
                    item { SectionHeader("Popular", "Show all") { onOpenStats() } }
                    itemsIndexed(popular, key = { _, pair -> "profile-popular-${pair.first.id}" }) { index, (track, _) ->
                        TrackRow(
                            track = track,
                            position = index + 1,
                            isCurrent = playback.state.mediaId == track.id,
                            isPlaying = playback.state.isPlaying,
                            liked = Repo.isLiked(track.id),
                            onClick = { playback.playTracks(popular.map { it.first }, index, false, "Popular") },
                            onLike = { Repo.toggleLike(track) },
                        )
                    }
                } else {
                    item {
                        Text(
                            "Play something and your most played songs collect here.",
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                        )
                    }
                }

                if (library.releases.isNotEmpty()) {
                    item { SectionHeader("Saved albums") }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(library.releases.take(10), key = { it.id }) { release ->
                                ReleaseCard(release = release, saved = true) { onOpenRelease(release.id) }
                            }
                        }
                    }
                }
            }

            if (tab == 1) {
                if (library.playlists.isEmpty()) {
                    item {
                        Text(
                            "No playlists yet. Build one from the Create tab and it shows up here.",
                            color = Muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                        )
                    }
                }
                items(library.playlists, key = { it.id }) { playlist ->
                    ProfilePlaylistRow(playlist) { onOpenPlaylist(playlist.id) }
                }
                if (library.artists.isNotEmpty()) {
                    item { SectionHeader("Following") }
                    items(library.artists, key = { "follow-${it.name}" }) { artist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(Repo.artistBanner(artist.name) ?: artist.art, 44.dp, corner = 22.dp, seed = artist.name)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    artist.name,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text("Followed artist", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            if (tab == 2) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            profile.bio.ifBlank { "No bio yet. Tap Edit profile to add a line about your listening." },
                            color = if (profile.bio.isBlank()) Muted else TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProfileStat("Liked", "${liked.size}", Modifier.weight(1f)) { onOpenLiked() }
                        ProfileStat("Playlists", "${library.playlists.size}", Modifier.weight(1f)) {}
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ProfileStat("Following", "${library.artists.size}", Modifier.weight(1f)) { onOpenStats() }
                        ProfileStat("Minutes", "${Repo.totalMinutes()}", Modifier.weight(1f)) { onOpenStats() }
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Card)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, null, tint = Muted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Your profile lives on this device only. XPDevs Music has no account server and neither the photo nor the background link leaves the phone.",
                            color = Muted,
                            fontSize = 10.5.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Card)
                            .clickable(onClick = onOpenStats)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Edit, null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Listening stats and top artists",
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    if (editing) {
        ProfileEditSheet(profile = Repo.profile(), onDismiss = { editing = false })
    }
}

/* ---------------------------------------------------------------------------------------- */
/* Hero                                                                                      */
/* ---------------------------------------------------------------------------------------- */

@Composable
private fun ProfileHero(
    profile: Profile,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    val banner = profile.bannerUrl?.takeIf { it.isNotBlank() }
    val avatarPath = profile.avatarPath
    val avatarFile = remember(avatarPath) { avatarPath?.let { File(it) }?.takeIf { it.exists() } }
    val softShadow = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 2f), 12f))

    Box(Modifier.fillMaxWidth().height(380.dp)) {
        // Painted straight into the 380dp frame: the old scrollOffset translation slid the
        // picture down out of that frame and left a blank strip behind the top buttons.
        Box(Modifier.fillMaxSize()) {
            when {
                banner != null -> AsyncImage(
                    model = banner,
                    contentDescription = "Profile background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                avatarFile != null -> AsyncImage(
                    model = avatarFile,
                    contentDescription = "Profile background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(paletteFor(profile.username))))
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(220.dp).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape))
                        Box(Modifier.size(150.dp).border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape))
                    }
                }
            }
        }

        // No blanket scrim over the picture: only a short fade into the page colour at the very
        // bottom, so the name stays readable without dimming the artwork.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(170.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.65f), Bg))),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            CircleIconButton(Icons.Rounded.Edit, "Edit profile", onEdit)
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
        ) {
            Text(
                text = profile.displayName.ifBlank { "XPDevs Music listener" },
                color = Color.White,
                fontSize = if (profile.displayName.length > 22) 30.sp else 40.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.4).sp,
                lineHeight = 44.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = softShadow,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = profile.handle,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = softShadow,
                )
            }
        }
    }
}

/* ---------------------------------------------------------------------------------------- */
/* Edit sheet                                                                                */
/* ---------------------------------------------------------------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditSheet(profile: Profile, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var name by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var username by remember(profile.username) { mutableStateOf(profile.username) }
    var bio by remember(profile.bio) { mutableStateOf(profile.bio) }
    var banner by remember(profile.bannerUrl) { mutableStateOf(profile.bannerUrl.orEmpty()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = importAvatar(context, uri)
        if (saved == null) {
            Ui.toast("Couldn't read that picture")
        } else {
            val previous = Repo.profile().avatarPath
            Repo.updateProfile { it.copy(avatarPath = saved) }
            if (previous != null && previous != saved) runCatching { File(previous).delete() }
            Ui.toast("Profile picture updated")
        }
    }

    fun openPicker() {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun save() {
        val rawBanner = banner.trim()
        if (rawBanner.isNotEmpty() && normalizeImageUrl(rawBanner) == null) {
            Ui.toast("Paste a direct http or https image link")
            return
        }
        val cleanName = name.trim().take(40).ifBlank { "XPDevs Music listener" }
        val cleanUser = username.trim().lowercase()
            .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
            .take(24)
            .ifBlank { "listener" }
        val cleanBio = bio.trim().take(160)
        Repo.updateProfile {
            it.copy(
                displayName = cleanName,
                username = cleanUser,
                bio = cleanBio,
                bannerUrl = rawBanner.ifEmpty { null },
            )
        }
        name = cleanName
        username = cleanUser
        bio = cleanBio
        Ui.toast("Profile saved")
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
            Text("Edit profile", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                "Everything here stays on this phone.",
                style = Type.meta,
                color = TextTertiary,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    ProfileAvatar(72.dp)
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Accent)
                            .pressable(0.9f) { openPicker() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PhotoCamera, "Change photo", tint = Color.Black, modifier = Modifier.size(14.dp))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        profile.displayName.ifBlank { "XPDevs Music listener" },
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(profile.handle, color = Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Change photo", false) { openPicker() }
                        if (!profile.avatarPath.isNullOrBlank()) {
                            Pill("Remove", false) {
                                val previous = Repo.profile().avatarPath
                                Repo.updateProfile { it.copy(avatarPath = null) }
                                if (previous != null) runCatching { File(previous).delete() }
                                Ui.toast("Photo removed")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Display name", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                placeholder = { Text("Your name", color = Muted) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Person, null, tint = Muted, modifier = Modifier.size(18.dp)) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
                shape = RoundedCornerShape(8.dp),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            Spacer(Modifier.height(12.dp))
            Text("Username", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = username,
                onValueChange = { raw ->
                    username = raw.lowercase()
                        .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
                        .take(24)
                },
                placeholder = { Text("username", color = Muted) },
                singleLine = true,
                prefix = { Text("@", color = Muted, fontSize = 15.sp) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
                shape = RoundedCornerShape(8.dp),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            Spacer(Modifier.height(12.dp))
            Text("About you", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(160) },
                placeholder = { Text("A line about your listening", color = Muted) },
                maxLines = 3,
                shape = RoundedCornerShape(8.dp),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            Spacer(Modifier.height(18.dp))
            Text("Background image URL", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            Text(
                "The full width picture behind your name. Paste a direct image link (jpg, png or webp). Leave it empty to use your photo or the green gradient.",
                style = Type.meta,
                color = TextTertiary,
                modifier = Modifier.padding(top = 2.dp),
            )
            OutlinedTextField(
                value = banner,
                onValueChange = { banner = it.take(500) },
                placeholder = { Text("https://example.com/cover.jpg", color = Muted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                trailingIcon = {
                    if (banner.isNotBlank()) {
                        Text(
                            "Clear",
                            color = Accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { banner = "" }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                },
                shape = RoundedCornerShape(8.dp),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            val preview = normalizeImageUrl(banner)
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
                        contentDescription = "Background preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Accent)
                        .pressable(0.96f) { save() }
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Save profile", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Pill("Cancel", false) { onDismiss() }
            }
        }
    }
}

/** Only absolute http(s) links are accepted, so a typo is reported instead of a blank hero. */
internal fun normalizeImageUrl(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    val parsed = runCatching { URI(value) }.getOrNull() ?: return null
    if (parsed.scheme?.lowercase() !in listOf("http", "https")) return null
    if (parsed.host.isNullOrBlank()) return null
    return value
}

@Composable
private fun ProfilePlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    val tracks = remember(playlist) {
        playlist.smart?.let { rule -> runCatching { Repo.smartTracks(rule) }.getOrDefault(emptyList()) }
            ?: playlist.tracks
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(0.99f) { onClick() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(tracks.firstOrNull()?.art, 52.dp, corner = 6.dp, seed = playlist.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(tracks.size)
                    append(if (tracks.size == 1) " song" else " songs")
                    if (playlist.smart != null) append(" • Smart")
                },
                color = Muted,
                fontSize = 11.5.sp,
            )
        }
        Icon(Icons.Rounded.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = CardHigh,
    unfocusedContainerColor = CardHigh,
    focusedBorderColor = Accent,
    unfocusedBorderColor = Color.Transparent,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = Accent,
)

@Composable
private fun ProfileStat(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Card)
            .pressable(0.97f, onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 10.5.sp)
    }
}

/** Copies a picked image into app storage so it survives without read permission. */
internal fun importAvatar(context: Context, uri: Uri): String? {
    val dir = File(context.filesDir, "profile").apply { mkdirs() }
    val target = File(dir, "avatar-${System.currentTimeMillis()}.jpg")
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
