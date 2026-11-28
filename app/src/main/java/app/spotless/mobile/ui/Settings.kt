package app.spotless.mobile.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.core.app.NotificationManagerCompat
import app.spotless.mobile.cast.Cast
import app.spotless.mobile.cast.CastOs
import app.spotless.mobile.data.AutoBackup
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.LocalMusic
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.Settings
import app.spotless.mobile.data.SpotifyImport
import app.spotless.mobile.playback.AudioFx
import app.spotless.mobile.playback.StreamCache
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    playback: PlaybackHandle,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenPlaylist: (String) -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    onOpenDuplicates: () -> Unit = {},
    onOpenVerified: () -> Unit = {},
) {
    val library by Repo.state.collectAsState()
    val lastBackup by Repo.lastBackup.collectAsState()
    val settings = library.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    val localPlaylist = library.playlists.firstOrNull { it.id == Repo.LOCAL_PLAYLIST_ID }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scanning = true
        scope.launch {
            val tracks = runCatching { LocalMusic.scan(context, uri) }.getOrDefault(emptyList())
            scanning = false
            if (tracks.isEmpty()) {
                Ui.toast("No audio files found in that folder")
            } else {
                Repo.saveLocalPlaylist("On this device", tracks)
                Ui.toast("Added ${tracks.size} songs from this phone")
                onOpenPlaylist(Repo.LOCAL_PLAYLIST_ID)
            }
        }
    }

    var importingM3u by remember { mutableStateOf(false) }
    var restoreCandidate by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val notificationLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Ui.toast(
                if (granted) "Playback notifications enabled"
                else "Still blocked \u2014 allow them in Android settings",
            )
        }
    var spotifyBusy by remember { mutableStateOf(false) }
    var spotifyDone by remember { mutableStateOf(0) }
    var spotifyTotal by remember { mutableStateOf(0) }

    // Reads a Spotify export that is already on the phone. No login, no API, no account.
    val spotifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Ui.toast("Couldn't read that file")
            return@rememberLauncherForActivityResult
        }
        val entries = runCatching { SpotifyImport.parse(text) }.getOrDefault(emptyList())
        if (entries.isEmpty()) {
            Ui.toast("No songs found. Export your Spotify data as JSON first")
            return@rememberLauncherForActivityResult
        }
        spotifyBusy = true
        spotifyDone = 0
        spotifyTotal = entries.size.coerceAtMost(60)
        scope.launch {
            val result = runCatching {
                SpotifyImport.import(entries, limit = 60) { done, total ->
                    spotifyDone = done
                    spotifyTotal = total
                }
            }.getOrNull()
            spotifyBusy = false
            if (result == null) {
                Ui.toast("That import didn't finish")
            } else {
                val skipped = if (result.skipped > 0) " \u2022 ${result.skipped} not on the Archive" else ""
                Ui.toast(
                    if (result.matched == 0) "Nothing from that export is on the Archive"
                    else "Imported ${result.matched} songs$skipped",
                )
                if (result.matched > 0) onOpenPlaylist(result.playlist.id)
            }
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val written = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(Repo.backupJson().toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
        Ui.toast(if (written) "Library backed up" else "Couldn't write that file")
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Ui.toast("Couldn't read that file")
        } else {
            restoreCandidate = text
        }
    }

    val m3uLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Ui.toast("Couldn't read that playlist")
            return@rememberLauncherForActivityResult
        }
        val fallback = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.take(40)
            ?.takeIf { it.isNotBlank() } ?: "Imported playlist"
        importingM3u = true
        scope.launch {
            val result = runCatching { M3uImport.import(context, text, fallback) }.getOrNull()
            importingM3u = false
            if (result == null) {
                Ui.toast("No playable tracks in that playlist")
            } else {
                val skipped = if (result.skipped > 0) " \u2022 ${result.skipped} skipped" else ""
                Ui.toast("Imported ${result.imported} tracks$skipped")
                onOpenPlaylist(result.playlist.id)
            }
        }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 30.dp), modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(end = Space.gutter),
            ) {
                CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack, container = Color.Transparent, tint = TextPrimary)
                Column(Modifier.weight(1f)) {
                    Eyebrow("SPOTLESS")
                    Text("Settings", style = Type.screen, color = TextPrimary)
                }
            }
        }

        item {
            SpotlessCard(
                Modifier
                    .padding(horizontal = Space.gutter, vertical = Space.s)
                    .pressable(0.99f, onOpenProfile),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(50.dp)
                    Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Text(
                            library.profile.displayName,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(library.profile.handle, style = Type.meta, color = TextTertiary)
                    }
                    Pill("Edit", false) { onOpenProfile() }
                }
            }
        }

        item { SettingsHeader("Appearance") }
        item {
            SettingsBlock {
                Text("Theme", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Dark is the charcoal look XPDevs Music was designed on. Light switches every screen, " +
                        "sheet and the player to a paper white palette.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("dark" to "Dark", "light" to "Light").forEach { (key, label) ->
                        Pill(label, settings.themeMode == key) {
                            Repo.updateSettings { it.copy(themeMode = key) }
                        }
                    }
                }
            }
        }
        item {
            SettingsBlock {
                Text("Accent colour", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Used for the play button, section marks, selections and highlights across the app.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    maxItemsInEachRow = 5,
                ) {
                    ACCENT_CHOICES.forEach { choice ->
                        AccentSwatch(
                            choice = choice,
                            selected = settings.accentColor.equals(choice.key, ignoreCase = true),
                        ) {
                            Repo.updateSettings { it.copy(accentColor = choice.key) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                var accentDraft by remember(settings.accentColor) {
                    mutableStateOf(if (settings.accentColor.startsWith("#")) settings.accentColor.uppercase() else "")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = accentDraft,
                        onValueChange = { accentDraft = it.take(7) },
                        placeholder = { Text("#RRGGBB", color = TextTertiary, fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = TextPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = Accent,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = OutlineSoft,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Pill("Apply", false) {
                        val hex = accentDraft.trim().removePrefix("#")
                        val valid = hex.length == 6 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
                        if (valid) {
                            Repo.updateSettings { it.copy(accentColor = "#" + hex.uppercase()) }
                            Ui.toast("Accent colour updated")
                        } else {
                            Ui.toast("Type a colour like #4CC4F5")
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill("Default", settings.accentColor == "mint") {
                        Repo.updateSettings { it.copy(accentColor = "mint") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Pick a swatch above or type any colour as #RRGGBB.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            }
        }

        item { SettingsHeader("Your music") }
        item {
            SettingsBlock {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Download, null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Music already on this phone", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Pick a folder of MP3, M4A, FLAC or OGG files and XPDevs Music builds an editable playlist from them. Files stay where they are and nothing is copied or uploaded.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                if (localPlaylist != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${localPlaylist.tracks.size} songs in \u201C${localPlaylist.name}\u201D",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(if (localPlaylist == null) "Choose folder" else "Scan again", true) {
                        folderPicker.launch(null)
                    }
                    if (localPlaylist != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Open playlist",
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { onOpenPlaylist(Repo.LOCAL_PLAYLIST_ID) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (scanning) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Scanning\u2026", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }

        item { SettingsHeader("Playback") }
        item {
            val allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            SettingsRow(
                title = if (allowed) "Playback notifications" else "Turn on playback notifications",
                detail = if (allowed) {
                    "The live media card, lock screen controls and Now Bar are allowed"
                } else {
                    "Android is blocking XPDevs Music notifications. Tap to allow the media card"
                },
                icon = Icons.Rounded.Notifications,
            ) {
                if (!allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(context)
                }
            }
        }
        item {
            SettingsBlock {
                Text("Streaming quality", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Archive items usually ship several encodes. Higher quality uses more data.",
                    color = Muted,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("data" to "Data saver", "balanced" to "Balanced", "high" to "High").forEach { (key, label) ->
                        Pill(label, settings.quality == key) {
                            Repo.updateSettings { it.copy(quality = key) }
                        }
                    }
                }
            }
        }
        item {
            SettingsSwitch(
                title = "Autoplay similar recordings",
                detail = "Keeps the music going with related items when the queue ends.",
                checked = settings.autoplay,
            ) { value -> Repo.updateSettings { it.copy(autoplay = value) } }
        }
        item {
            SettingsSwitch(
                title = "Smart queue",
                detail = "Autoplay skips songs that are already in the queue, so the same track never plays twice in a row.",
                checked = settings.smartQueue,
            ) { value -> Repo.updateSettings { it.copy(smartQueue = value) } }
        }
        item {
            SettingsSwitch(
                title = "Offline mode",
                detail = "Plays only what is downloaded. Nothing is requested from archive.org, so this works with no connection at all.",
                checked = settings.offlineMode,
            ) { value ->
                Repo.updateSettings { it.copy(offlineMode = value) }
                Ui.toast(if (value) "Offline mode on \u2014 downloads only" else "Offline mode off")
            }
        }
        item {
            SettingsBlock {
                Text("Fade in", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(if (settings.fadeSeconds == 0) "Off" else "${settings.fadeSeconds}s at the start of each track", color = Muted, fontSize = 11.sp)
                Slider(
                    value = settings.fadeSeconds.toFloat(),
                    onValueChange = { value -> Repo.updateSettings { it.copy(fadeSeconds = value.toInt()) } },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                                    thumbColor = Accent,
                                    activeTrackColor = Accent,
                                    inactiveTrackColor = wash(0.14f),
                                ),
                )
            }
        }
        item {
            SettingsBlock {
                Text("Crossfade", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (settings.crossfadeSeconds == 0) "Off \u2014 tracks change at full volume"
                    else "${settings.crossfadeSeconds}s: this track fades out, the next fades in",
                    color = Muted,
                    fontSize = 11.sp,
                )
                Slider(
                    value = settings.crossfadeSeconds.toFloat(),
                    onValueChange = { value -> Repo.updateSettings { it.copy(crossfadeSeconds = value.toInt()) } },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = wash(0.14f),
                    ),
                )
            }
        }
        item {
            SettingsSwitch(
                title = "Seamless playback",
                detail = "Joins tracks without a gap where the file allows it. Off leaves a short silence between songs.",
                checked = settings.seamless,
            ) { value -> Repo.updateSettings { it.copy(seamless = value) } }
        }
        item {
            SettingsSwitch(
                title = "Skip silence",
                detail = "Jumps over long silent stretches inside a single recording. Made for audiobooks and radio plays; the decoder detects it, so it costs no extra battery.",
                checked = settings.skipSilence,
            ) { value -> Repo.updateSettings { it.copy(skipSilence = value) } }
        }
        item {
            SettingsBlock {
                Text("Skip buttons", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Used in the player and on Bluetooth remotes.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Back ${settings.skipBackSec}s", false) {
                        Repo.updateSettings { it.copy(skipBackSec = if (it.skipBackSec == 15) 30 else 15) }
                    }
                    Pill("Forward ${settings.skipAheadSec}s", false) {
                        Repo.updateSettings { it.copy(skipAheadSec = if (it.skipAheadSec == 30) 45 else 30) }
                    }
                }
            }
        }
        item {
            SettingsBlock {
                Text("Lyrics timing", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (settings.lyricOffsetMs == 0) "Synced lyrics follow the recording exactly."
                    else "Synced lyrics are shifted ${if (settings.lyricOffsetMs > 0) "later" else "earlier"} by " +
                        "%.1f s.".format(kotlin.math.abs(settings.lyricOffsetMs) / 1000f),
                    color = Muted,
                    fontSize = 11.sp,
                )
                Slider(
                    value = (settings.lyricOffsetMs / 1000f).coerceIn(-5f, 5f),
                    onValueChange = { value ->
                        Repo.updateSettings { it.copy(lyricOffsetMs = (value * 1000).toInt()) }
                    },
                    valueRange = -5f..5f,
                    steps = 19,
                    colors = SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = wash(0.14f),
                    ),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("0.5 s back", false) { Repo.updateSettings { it.copy(lyricOffsetMs = (it.lyricOffsetMs - 500).coerceAtLeast(-5000)) } }
                    Pill("Reset", settings.lyricOffsetMs == 0) { Repo.updateSettings { it.copy(lyricOffsetMs = 0) } }
                    Pill("+0.5 s", false) { Repo.updateSettings { it.copy(lyricOffsetMs = (it.lyricOffsetMs + 500).coerceAtMost(5000)) } }
                }
            }
        }

        item {
            SettingsRow("Playback notifications", "Lock screen and One UI media panel controls", Icons.Rounded.Notifications) {
                runCatching {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            }
        }

        item { SettingsHeader("Equaliser") }
        item {
            SettingsBlock {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Equaliser", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (AudioFx.attached) "Device audio effect on the playing session" else "Start a song to attach the equaliser",
                            color = Muted,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = AudioFx.enabled,
                        onCheckedChange = { AudioFx.enable(it) },
                        colors = SpotlessSwitchColors(),
                    )
                }
                if (AudioFx.attached) {
                    Spacer(Modifier.height(10.dp))
                    PresetPicker()
                    Spacer(Modifier.height(6.dp))
                    AudioFx.bands.forEach { band ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(band.label, color = Muted, fontSize = 10.sp, modifier = Modifier.width(52.dp))
                            Slider(
                                value = band.level.toFloat(),
                                onValueChange = { AudioFx.setBand(band.index, it.toInt()) },
                                valueRange = band.min.toFloat()..band.max.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Accent,
                                    activeTrackColor = Accent,
                                    inactiveTrackColor = wash(0.14f),
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text("${band.level / 100}", color = Muted, fontSize = 10.sp, modifier = Modifier.width(30.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Bass boost", color = Muted, fontSize = 11.sp, modifier = Modifier.width(72.dp))
                        Slider(
                            value = AudioFx.bassLevel.toFloat(),
                            onValueChange = { AudioFx.setBass(it.toInt()) },
                            valueRange = 0f..1000f,
                            colors = SliderDefaults.colors(
                                    thumbColor = Accent,
                                    activeTrackColor = Accent,
                                    inactiveTrackColor = wash(0.14f),
                                ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
            SettingsBlock {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Volume normalisation", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "ReplayGain style levelling on the playing session, so quiet Archive transfers match loud ones.",
                            color = Muted,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = settings.normalise,
                        onCheckedChange = { AudioFx.setNormalisation(it) },
                        colors = SpotlessSwitchColors(),
                    )
                }
                if (settings.normalise) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Gain ${if (settings.normaliseGainDb >= 0) "+" else ""}%.1f dB".format(settings.normaliseGainDb),
                        color = Muted,
                        fontSize = 11.sp,
                    )
                    Slider(
                        value = settings.normaliseGainDb.coerceIn(-12f, 12f),
                        onValueChange = { value -> AudioFx.setNormalisation(true, value) },
                        valueRange = -12f..12f,
                        steps = 23,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = wash(0.14f),
                        ),
                    )
                }
            }
        }

        item { SettingsHeader("Downloads") }
        item {
            SettingsBlock {
                Text("Download format", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Which encode XPDevs Music saves for offline listening.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "vbr" to "VBR MP3",
                        "128" to "128 kbps",
                        "64" to "64 kbps",
                        "flac" to "FLAC",
                        "ogg" to "Ogg Vorbis",
                    ).forEach { (key, label) ->
                        Pill(label, settings.downloadFormat == key) {
                            Repo.updateSettings { it.copy(downloadFormat = key) }
                        }
                    }
                }
            }
        }
        item {
            SettingsSwitch(
                title = "Download over WiFi only",
                detail = "Mobile downloads are skipped until you are on WiFi.",
                checked = settings.downloadWifiOnly,
            ) { value ->
                Repo.updateSettings { it.copy(downloadWifiOnly = value) }
                Downloads.wifiOnly = value
            }
        }
        item {
            SettingsRow("Manage downloads", "${Downloads.downloadedTracks().size} tracks • ${formatBytes(Downloads.totalBytes())}", Icons.Rounded.Download) {
                onOpenDownloads()
            }
        }
        item {
            val failed = Downloads.entries.collectAsState().value.values.count { it.status == "FAILED" }
            if (failed > 0) {
                SettingsRow(
                    "Retry $failed failed download${if (failed == 1) "" else "s"}",
                    "Resumes from where each file stopped instead of starting again",
                    Icons.Rounded.Refresh,
                ) { Downloads.retryFailed(Repo.settings().downloadFormat) }
            }
        }
        item {
            SettingsBlock {
                Text("Streaming cache", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "${formatBytes(StreamCache.sizeBytes())} of streamed audio kept on this phone (${settings.streamCacheMb} MB limit). " +
                        "A replay or a seek inside a song you already heard starts instantly instead of downloading it again.",
                    color = Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(256, 512, 1024, 2048).forEach { size ->
                        Pill("${size} MB", settings.streamCacheMb == size) {
                            Repo.updateSettings { it.copy(streamCacheMb = size) }
                            Ui.toast("Cache size applies next time XPDevs Music starts")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Pill("Clear cache", false) {
                    StreamCache.clear()
                    Ui.toast("Streaming cache cleared")
                }
            }
        }
        item {
            SettingsRow(
                "Find duplicate songs",
                "The same recording saved twice, or the same song from two Archive uploads",
                Icons.Rounded.Refresh,
            ) { onOpenDuplicates() }
        }

        item { SettingsHeader("Privacy") }
        item {
            SettingsSwitch(
                title = "Private session",
                detail = "Listening is not added to your history or stats.",
                checked = settings.privateSession,
            ) { value -> Repo.updateSettings { it.copy(privateSession = value) } }
        }
        item {
            SettingsRow("Clear listening history", "Removes ${library.history.size} plays from stats", Icons.Rounded.Delete, danger = true) {
                Repo.clearHistory()
                Ui.toast("Listening history cleared")
            }
        }
        item {
            SettingsRow("Clear recent searches", "${library.searches.size} saved searches", Icons.Rounded.Refresh) {
                Repo.clearSearches()
                Ui.toast("Searches cleared")
            }
        }
        item {
            SettingsRow("Listening history", "${library.history.size} plays with timestamps", Icons.Rounded.History) {
                onOpenHistory()
            }
        }

        item { SettingsHeader("Backup & import") }
        item {
            SettingsSwitch(
                title = "Daily local backup",
                detail = "Writes a snapshot of your library into app storage once a day and keeps the last five. Nothing is uploaded anywhere.",
                checked = settings.autoBackup,
            ) { value ->
                Repo.updateSettings { it.copy(autoBackup = value) }
                if (value) AutoBackup.schedule(context) else AutoBackup.cancel(context)
            }
        }
        item {
            SettingsRow(
                "Save a snapshot now",
                if (lastBackup > 0) "Last one ${agoText(lastBackup)} • kept on this phone" else "No snapshot yet",
                Icons.Rounded.Refresh,
            ) {
                Repo.backupNow(context)
                Ui.toast("Snapshot saved on this phone")
            }
        }
        item {
            SettingsRow(
                "Back up library",
                "Likes, playlists, follows, bookmarks, history and settings in one JSON file",
                Icons.Rounded.UploadFile,
            ) { backupLauncher.launch("xpdevs_music_library_backup.json") }
        }
        item {
            SettingsRow(
                "Restore library",
                "Reads an XPDevs Music backup. Merge keeps what is already on this phone",
                Icons.Rounded.FileDownload,
            ) { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
        }
        item {
            SettingsRow(
                if (importingM3u) "Importing playlist\u2026" else "Import M3U / M3U8 playlist",
                "Reads a .m3u or .m3u8 file from storage and turns it into a playlist",
                Icons.Rounded.PlaylistAdd,
            ) {
                if (!importingM3u) {
                    m3uLauncher.launch(
                        arrayOf(
                            "audio/x-mpegurl",
                            "audio/mpegurl",
                            "text/plain",
                            "application/octet-stream",
                            "*/*",
                        ),
                    )
                }
            }
        }

        // Casting is no longer an experiment: the button is always in the player, and these
        // rows only configure which receiver it talks to.
        item { SettingsHeader("Casting") }
        item {
            var showReceiver by remember { mutableStateOf(false) }
            SettingsRow(
                title = "TV receiver screen",
                detail = if (settings.castReceiverId.isBlank()) {
                    "Google's default receiver. Add the XPDevs Music receiver for a branded TV screen."
                } else {
                    "Custom receiver • ${settings.castReceiverId}"
                },
                icon = Icons.Rounded.Cast,
            ) { showReceiver = true }
            if (showReceiver) {
                ReceiverIdDialog(
                    current = settings.castReceiverId,
                    onDismiss = { showReceiver = false },
                    onSave = { id ->
                        Repo.updateSettings { it.copy(castReceiverId = id) }
                        showReceiver = false
                        Ui.toast(
                            if (id.isBlank()) "Back to Google's default receiver. Restart XPDevs Music."
                            else "Receiver saved. Restart XPDevs Music to use it.",
                        )
                    },
                )
            }
        }
        item { SettingsHeader("Extras") }
        item {
            SettingsSwitch(
                title = "Music video backdrop",
                detail = "Plays a muted video from the Archive behind the player, the way a music video would. Off by default: it costs extra data and battery.",
                checked = settings.videoBackdrop,
            ) { value ->
                Repo.updateSettings { it.copy(videoBackdrop = value) }
                Ui.toast(if (value) "Video backdrop on" else "Video backdrop off")
            }
        }
        if (settings.videoBackdrop) {
            item {
                SettingsBlock {
                    Text("Backdrop length", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "${settings.videoBackdropSeconds}s of the video, on a loop. Only that opening " +
                            "slice plays, so a long file costs no more data than a short one.",
                        color = Muted,
                        fontSize = 11.sp,
                    )
                    Slider(
                        value = settings.videoBackdropSeconds.toFloat(),
                        onValueChange = { value ->
                            Repo.updateSettings { it.copy(videoBackdropSeconds = value.toInt().coerceIn(2, 15)) }
                        },
                        valueRange = 2f..15f,
                        steps = 12,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = wash(0.14f),
                        ),
                    )
                }
            }
        }
        item {
            SettingsRow(
                title = when {
                    !spotifyBusy -> "Import from Spotify"
                    spotifyTotal > 0 -> "Importing \u2022 $spotifyDone of $spotifyTotal"
                    else -> "Importing from Spotify\u2026"
                },
                detail = if (spotifyBusy) {
                    "Matching your songs on archive.org. You can keep using the app."
                } else {
                    "Reads a Spotify data export you already downloaded (JSON). Nothing connects to Spotify."
                },
                icon = Icons.Rounded.PlaylistAdd,
            ) {
                if (!spotifyBusy) {
                    spotifyLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            }
        }
        item {
            SettingsRow("Replay the intro", "See onboarding again and reselect your sounds", Icons.Rounded.AutoAwesome) {
                onReplayOnboarding()
            }
        }

        item { SettingsHeader("Reset") }
        item {
            SettingsRow(
                title = "Delete everything",
                detail = "Wipes likes, playlists, follows, bookmarks, history, downloads and settings, then starts fresh",
                icon = Icons.Rounded.Delete,
                danger = true,
            ) { confirmReset = true }
        }

        item { SettingsHeader("Artist pages") }
        item {
            SettingsRow(
                title = "Verified artists",
                detail = if (library.verified.isEmpty()) {
                    "Mark the artists you trust; a green check appears on their page"
                } else {
                    "${library.verified.size} verified · add or remove them"
                },
                icon = Icons.Rounded.Verified,
            ) { onOpenVerified() }
        }
        item {
            SettingsSwitch(
                title = "Wikipedia summaries",
                detail = "Adds a short, summarised Wikipedia biography to the About tab of artist pages. " +
                    "Only the opening summary is shown, never the whole article. Off leaves the archive.org details on their own.",
                checked = settings.wikiAbout,
            ) { value -> Repo.updateSettings { it.copy(wikiAbout = value) } }
        }

        item { SettingsHeader("About") }
        item {
            SettingsBlock {
                Text("XPDevs Music for Android", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Music, audiobooks and radio streamed from the Internet Archive. Lyrics from LRCLIB.", color = Muted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Archive.org • archive.org/details",
                    color = Muted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://archive.org/details/audio"))) }
                    },
                )
                Text("A port of fjenn/spotless, licensed under GPL 3.0. This build is free and has no accounts or ads.", color = Muted, fontSize = 10.sp)
            }
        }
        item {
            SettingsRow("Listening stats", "Your top artists, tracks and minutes", Icons.Rounded.Insights) { onOpenStats() }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = Surface2,
            title = { Text("Delete everything?", color = TextPrimary) },
            text = {
                Text(
                    "This removes your liked songs, playlists, followed artists, bookmarks, listening " +
                        "history, downloads and every setting from this phone. There is nothing to restore " +
                        "from, so export a backup first if you want one.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    playback.pause()
                    Downloads.removeAll()
                    Repo.resetAll()
                    Ui.toast("XPDevs Music was reset")
                }) { Text("Delete everything", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Cancel", color = TextSecondary) }
            },
        )
    }

    val candidate = restoreCandidate
    if (candidate != null) {
        AlertDialog(
            onDismissRequest = { restoreCandidate = null },
            title = { Text("Restore library", color = TextPrimary) },
            text = {
                Text(
                    "Merge adds everything from the backup without losing what is on this phone. " +
                        "Replace swaps the whole library (likes, playlists, follows, history, settings) for the backup.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val count = Repo.restoreJson(candidate, merge = false)
                        restoreCandidate = null
                        Ui.toast(if (count == null) "That file isn't an XPDevs Music backup" else "Library replaced ($count tracks)")
                    }) { Text("Replace", color = Danger) }
                    TextButton(onClick = {
                        val count = Repo.restoreJson(candidate, merge = true)
                        restoreCandidate = null
                        Ui.toast(if (count == null) "That file isn't an XPDevs Music backup" else "Library merged ($count tracks)")
                    }) { Text("Merge", color = Accent) }
                }
            },
            dismissButton = {
                TextButton(onClick = { restoreCandidate = null }) { Text("Cancel", color = TextSecondary) }
            },
            containerColor = Surface2,
        )
    }
}

@Composable
private fun PresetPicker() {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Preset", style = Type.meta, color = TextTertiary)
            Spacer(Modifier.weight(1f))
            Text(
                AudioFx.presetNames.getOrNull(AudioFx.presetIndex) ?: "Custom",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            items(AudioFx.presetNames.size) { index ->
                Pill(AudioFx.presetNames[index], AudioFx.presetIndex == index) { AudioFx.usePreset(index) }
            }
        }
        val settings = Repo.settings()
        if (settings.eqCustomPresets.isNotEmpty() || AudioFx.bands.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Your presets", style = Type.meta, color = TextTertiary)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                items(settings.eqCustomPresets.size) { index ->
                    val preset = settings.eqCustomPresets[index]
                    Pill(preset.name, false) { AudioFx.applyCustomPreset(preset) }
                }
                item {
                    Pill("Save current curve", false) {
                        AudioFx.saveCustomPreset("My preset ${settings.eqCustomPresets.size + 1}")
                        Ui.toast("Equaliser curve saved")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiverIdDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember(current) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface2,
        title = {
            Text("TV receiver screen", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column {
                Text(
                    "Google's default receiver shows a plain player on the TV. XPDevs Music also ships its own receiver, the cast receiver folder in the project. Host it over HTTPS, register it at cast.google.com/publish and paste the application ID here.",
                    style = Type.meta,
                    color = TextTertiary,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.trim().take(60) },
                    singleLine = true,
                    placeholder = { Text("CC1AD845", color = TextTertiary) },
                    shape = Radii.field,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Surface3,
                        unfocusedContainerColor = Surface3,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = OutlineSoft,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Leave it empty for the default receiver. XPDevs Music must restart before the change applies.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            }
        },
        confirmButton = {
            Text(
                "Save",
                color = Accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(Radii.pill).clickable { onSave(value) }.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
        dismissButton = {
            Text(
                "Cancel",
                color = TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.clip(Radii.pill).clickable { onDismiss() }.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
    )
}

@Composable
private fun SettingsHeader(title: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.gutter, end = Space.gutter, top = Space.xxl, bottom = Space.s),
    ) {
        GroupHeading(title)
    }
}

@Composable
private fun SettingsBlock(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        content()
    }
}

@Composable
private fun SpotlessSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.Black,
    checkedTrackColor = Accent,
    checkedBorderColor = Accent,
    uncheckedThumbColor = TextSecondary,
    uncheckedTrackColor = Surface3,
    uncheckedBorderColor = OutlineStrong,
)

@Composable
private fun SettingsSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(detail, style = Type.meta, color = TextTertiary)
        }
        Spacer(Modifier.width(Space.m))
        Switch(checked = checked, onCheckedChange = onChange, colors = SpotlessSwitchColors())
    }
}

@Composable
private fun SettingsRow(
    title: String,
    detail: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (danger) Danger.copy(alpha = 0.14f) else Surface3),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (danger) Danger else TextSecondary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) Danger else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(1.dp))
            Text(detail, style = Type.meta, color = TextTertiary)
        }
    }
}

@Composable
private fun AccentSwatch(choice: AccentChoice, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(choice.color)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) TextPrimary else OutlineSoft,
                    shape = CircleShape,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            choice.label,
            color = if (selected) TextPrimary else TextTertiary,
            fontSize = 10.sp,
        )
    }
}

private fun openNotificationSettings(context: android.content.Context) {
    val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(
                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        }
    }
}

private fun agoText(at: Long): String {
    val minutes = ((System.currentTimeMillis() - at) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 1_440 -> "${minutes / 60} h ago"
        else -> "${minutes / 1_440} days ago"
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 MB"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}

@Composable
fun DownloadsScreen(playback: PlaybackHandle, onBack: () -> Unit) {
    val entries by Downloads.entries.collectAsState()
    val sorted = entries.values.sortedBy { it.track.title.lowercase() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = Space.gutter)) {
            CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack, container = Color.Transparent, tint = TextPrimary)
            Column(Modifier.weight(1f)) {
                Eyebrow("OFFLINE")
                Text("Downloads", style = Type.screen, color = TextPrimary)
                Text("${entries.values.count { it.done }} tracks • ${formatBytes(Downloads.totalBytes())}", style = Type.meta, color = TextTertiary)
            }
            if (entries.values.any { it.running }) {
                Text(
                    "Stop all",
                    color = Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        Downloads.cancelAll()
                        Ui.toast("Downloads stopped")
                    }.padding(10.dp),
                )
            }
            if (entries.isNotEmpty()) {
                Text(
                    "Remove all",
                    color = Danger,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable {
                        Downloads.removeAll()
                        Ui.toast("Downloads removed")
                    }.padding(12.dp),
                )
            }
        }
        if (sorted.isEmpty()) {
            EmptyState("Nothing downloaded", "Use the download button on an album, playlist or track.")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(sorted, key = { it.track.id }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (entry.done) playback.playTracks(listOf(entry.track), 0, false, "Downloads", key = QueueKey.DOWNLOADS)
                        }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(entry.track.art, 50.dp, corner = 8.dp, seed = entry.track.title)
                    Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Text(entry.track.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = when (entry.status) {
                                "DONE" -> "${entry.track.artist} • ${formatBytes(entry.bytes)}"
                                "FAILED" -> entry.error ?: "Download failed"
                                "RUNNING" -> if (entry.total > 0) "Downloading ${entry.bytes * 100 / entry.total}%" else "Downloading…"
                                else -> "Queued"
                            },
                            color = if (entry.status == "FAILED") Color(0xFFE57373) else Muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (entry.running) {
                            val fraction = if (entry.total > 0) entry.bytes.toFloat() / entry.total else 0f
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { fraction },
                                color = Accent,
                                trackColor = Hairline,
                                modifier = Modifier.fillMaxWidth().height(2.dp).padding(top = 4.dp),
                            )
                        }
                    }
                    if (entry.running) {
                        IconButton(onClick = { Downloads.cancel(entry.track.id); Ui.toast("Download stopped") }) {
                            Icon(Icons.Rounded.Close, "Stop download", tint = Muted)
                        }
                    }
                    if (entry.status == "FAILED") {
                        IconButton(onClick = { Downloads.retry(entry.track.id, Repo.settings().downloadFormat) }) {
                            Icon(Icons.Rounded.Refresh, "Retry", tint = Muted)
                        }
                    }
                    IconButton(onClick = { Downloads.remove(entry.track.id); Ui.toast("Download deleted") }) {
                        Icon(Icons.Rounded.Delete, "Delete download", tint = Muted)
                    }
                }
            }
        }
    }
}
