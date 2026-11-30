package app.spotless.mobile.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.spotless.mobile.data.GENRES
import app.spotless.mobile.data.Profile
import app.spotless.mobile.data.Repo
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

private const val PAGES = 4

/**
 * First-run flow: what the app is, who is listening, which sounds to lead with, and the one
 * system permission that matters (playback notifications). Everything is skippable, and the
 * profile is only ever written to this phone.
 */
@Composable
fun OnboardingScreen(onFinish: (Profile, List<String>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(pageCount = { PAGES })

    val existing = remember { Repo.profile() }
    var name by remember { mutableStateOf(existing.displayName.takeIf { it != "XPDevs Music listener" }.orEmpty()) }
    var username by remember { mutableStateOf(existing.username.takeIf { it != "listener" }.orEmpty()) }
    var bio by remember { mutableStateOf(existing.bio) }
    var avatar by remember { mutableStateOf(existing.avatarPath) }
    var picked by remember {
        mutableStateOf(setOfNotNull(GENRES.first().label, GENRES.getOrNull(2)?.label))
    }

    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsGranted = granted
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = importAvatar(context, uri)
        if (saved == null) {
            Ui.toast("Couldn't read that picture")
        } else {
            val previous = avatar
            avatar = saved
            Repo.updateProfile { it.copy(avatarPath = saved) }
            if (previous != null && previous != saved) runCatching { File(previous).delete() }
        }
    }

    fun cleanName() = name.trim().take(40).ifBlank { "XPDevs Music listener" }
    fun cleanUser() = username.trim().lowercase()
        .filter { it.isLetterOrDigit() || it == '_' || it == '.' }
        .take(24)
        .ifBlank { "listener" }

    fun finish() {
        onFinish(
            Profile(
                displayName = cleanName(),
                username = cleanUser(),
                bio = bio.trim().take(160),
                avatarPath = avatar,
            ),
            picked.toList(),
        )
    }

    val last = pager.currentPage == PAGES - 1

    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pager.currentPage > 0) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable {
                        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ArrowBack, "Back", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            } else {
                Spacer(Modifier.width(38.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "STEP ${pager.currentPage + 1} OF $PAGES",
                style = Type.eyebrow,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            if (!last) {
                Text(
                    text = "Skip",
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(Radii.pill)
                        .clickable { finish() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            } else {
                Spacer(Modifier.width(56.dp))
            }
        }

        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
            when (page) {
                0 -> BrandPage()
                1 -> ProfilePage(
                    name = name,
                    username = username,
                    bio = bio,
                    avatar = avatar,
                    onName = { name = it.take(40) },
                    onUsername = {
                        username = it.lowercase()
                            .filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '.' }
                            .take(24)
                    },
                    onBio = { bio = it.take(160) },
                    onPick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                )
                2 -> TastePage(picked) { label ->
                    picked = if (label in picked) picked - label else picked + label
                }
                else -> ReadyPage(
                    name = cleanName(),
                    username = cleanUser(),
                    avatar = avatar,
                    interests = picked,
                    notificationsGranted = notificationsGranted,
                    onAskNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
        }

        Column(Modifier.navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                repeat(PAGES) { index ->
                    Box(
                        Modifier
                            .height(3.dp)
                            .width(if (index == pager.currentPage) 24.dp else 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                when {
                                    index == pager.currentPage -> Accent
                                    index < pager.currentPage -> Accent.copy(alpha = 0.45f)
                                    else -> wash(0.16f)
                                },
                            ),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(Radii.pill)
                    .background(Accent)
                    .clickable {
                        if (last) finish()
                        else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (last) "Start listening" else "Continue",
                    color = Color.Black,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
            }
        }
    }
}

@Composable
private fun BrandPage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(34.dp))
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Accent, AccentDeep))),
            contentAlignment = Alignment.Center,
        ) {
            Text("\u266A", color = Color.Black, fontSize = 40.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(Space.xxl))
        Eyebrow("WELCOME")
        Spacer(Modifier.height(Space.s))
        Text(
            text = "XPDevs Music",
            style = Type.screen.copy(fontSize = 40.sp, lineHeight = 44.sp),
            color = TextPrimary,
            letterSpacing = (-1.6).sp,
        )
        Spacer(Modifier.height(Space.m))
        Text(
            "Music, audiobooks and old time radio streamed straight from the Internet Archive. Free, no account, no ads.",
            style = Type.body,
            color = TextSecondary,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(Space.xxl))
        FeatureCard(Icons.Rounded.Public, "Every recording streams from archive.org", "Nothing is rehosted, so artists and archives keep the credit.")
        Spacer(Modifier.height(Space.s))
        FeatureCard(Icons.Rounded.CloudDownload, "Save and download for offline", "Liked Songs and Downloads stay playable on a plane or a train.")
        Spacer(Modifier.height(Space.s))
        FeatureCard(Icons.Rounded.Check, "No hidden algorithm", "Your library is a plain file on this phone and it stays there.")
        Spacer(Modifier.height(Space.xxl))
    }
}

@Composable
private fun FeatureCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String) {
    SpotlessCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.m, vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Accent, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(detail, style = Type.meta, color = TextTertiary)
            }
        }
    }
}

@Composable
private fun ProfilePage(
    name: String,
    username: String,
    bio: String,
    avatar: String?,
    onName: (String) -> Unit,
    onUsername: (String) -> Unit,
    onBio: (String) -> Unit,
    onPick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Eyebrow("MAKE IT YOURS")
        Spacer(Modifier.height(Space.s))
        Text("Your profile", style = Type.screen, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "A name, a photo and a line about what you listen to. It lives on this phone and there is no XPDevs Music account behind it.",
            style = Type.body,
            color = TextSecondary,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(Space.xxl))
        Box(contentAlignment = Alignment.BottomEnd) {
            OnboardAvatar(avatar, name, 92.dp, onPick)
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Accent)
                    .border(2.dp, Bg, CircleShape)
                    .clickable(onClick = onPick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PhotoCamera, "Add a photo", tint = Color.Black, modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.height(Space.l))
        FieldLabel("Display name")
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            placeholder = { Text("What should XPDevs Music call you?", color = TextTertiary) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Person, null, tint = TextTertiary, modifier = Modifier.size(18.dp)) },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            shape = Radii.field,
            colors = onboardFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.l))
        FieldLabel("Username")
        OutlinedTextField(
            value = username,
            onValueChange = onUsername,
            placeholder = { Text("listener", color = TextTertiary) },
            singleLine = true,
            prefix = { Text("@", color = TextTertiary, fontSize = 15.sp) },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
            shape = Radii.field,
            colors = onboardFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.l))
        FieldLabel("About you (optional)")
        OutlinedTextField(
            value = bio,
            onValueChange = onBio,
            placeholder = { Text("A line about your listening", color = TextTertiary) },
            maxLines = 3,
            shape = Radii.field,
            colors = onboardFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.m))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PhotoCamera, null, tint = TextTertiary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "The photo never leaves the phone. You can change all of this later in Settings.",
                style = Type.meta,
                color = TextTertiary,
            )
        }
        Spacer(Modifier.height(Space.xxl))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TastePage(picked: Set<String>, onToggle: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Eyebrow("YOUR SOUNDS")
        Spacer(Modifier.height(Space.s))
        Text("What do you listen to?", style = Type.screen, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "Pick a few and they lead the shelves on Home. You can replay this from Settings any time.",
            style = Type.body,
            color = TextSecondary,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(Space.xl))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            GENRES.forEach { genre ->
                val active = genre.label in picked
                Row(
                    modifier = Modifier
                        .clip(Radii.pill)
                        .background(if (active) Accent else Surface2)
                        .border(1.dp, if (active) Accent else OutlineSoft, Radii.pill)
                        .clickable { onToggle(genre.label) }
                        .padding(horizontal = 15.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (active) {
                        Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        genre.label,
                        color = if (active) Color.Black else TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.l))
        Text(
            if (picked.isEmpty()) "Nothing picked. Home will just show everything." else "${picked.size} picked",
            style = Type.meta,
            color = if (picked.isEmpty()) TextTertiary else Accent,
        )
        Spacer(Modifier.height(Space.xxl))
    }
}

@Composable
private fun ReadyPage(
    name: String,
    username: String,
    avatar: String?,
    interests: Set<String>,
    notificationsGranted: Boolean,
    onAskNotifications: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Eyebrow("READY")
        Spacer(Modifier.height(Space.s))
        Text("You're set", style = Type.screen, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            if (interests.isEmpty()) "Home starts with everything the Archive has."
            else "Home leads with ${interests.joinToString(", ")}.",
            style = Type.body,
            color = TextSecondary,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(Space.xl))
        SpotlessCard(color = Surface2) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(Space.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnboardAvatar(avatar, name, 54.dp) {}
                Spacer(Modifier.width(Space.m))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("@$username", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(Space.m))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Radii.card)
                .background(Surface2)
                .border(1.dp, OutlineSoft, Radii.card)
                .clickable { if (!notificationsGranted) onAskNotifications() }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (notificationsGranted) AccentSoft else Surface3),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Notifications,
                    null,
                    tint = if (notificationsGranted) Accent else TextSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text("Playback controls", color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Allow notifications so the lock screen and One UI media panel can show what's playing.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            }
            Text(
                if (notificationsGranted) "On" else "Allow",
                color = if (notificationsGranted) Accent else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Spacer(Modifier.height(Space.m))
        Text(
            "Casting to a TV is built in: the Cast button in the player finds Chromecast and Google Cast devices on your WiFi.",
            style = Type.meta,
            color = TextTertiary,
        )
        Spacer(Modifier.height(Space.xxl))
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = Type.eyebrow, color = TextTertiary)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun onboardFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Surface2,
    unfocusedContainerColor = Surface2,
    focusedBorderColor = Accent,
    unfocusedBorderColor = OutlineSoft,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = Accent,
)

/** Avatar preview that follows the typed name before the profile is saved. */
@Composable
private fun OnboardAvatar(path: String?, name: String, size: Dp, onClick: () -> Unit) {
    val file = remember(path) { path?.let { File(it) }?.takeIf { it.exists() } }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF3C3C3C), Color(0xFF1C1C1C))))
            .border(1.dp, OutlineSoft, CircleShape)
            .clickable(onClick = onClick),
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
                text = initials(name),
                color = TextPrimary,
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private fun initials(text: String): String =
    text.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .map { it.first().uppercaseChar() }
        .joinToString("")
        .ifBlank { "S" }
