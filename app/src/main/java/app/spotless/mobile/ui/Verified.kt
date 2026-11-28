package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Verified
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Repo

/**
 * The listener's own list of trusted acts.
 *
 * Verification lives only in the library file: it is not a claim about the Archive, a moderation
 * decision or anything sent over the network. The list is editable here and from any artist page,
 * and the badge on an artist page is just a shortcut back to this explanation.
 */
@Composable
fun VerifiedArtistsScreen(
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
) {
    val library by Repo.state.collectAsState()
    val names = library.verified
    var draft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 30.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(end = Space.gutter),
            ) {
                CircleIconButton(
                    icon = Icons.Rounded.ArrowBack,
                    description = "Back",
                    onClick = onBack,
                    container = Color.Transparent,
                    tint = TextPrimary,
                )
                Column(Modifier.weight(1f)) {
                    Eyebrow("SPOTLESS")
                    Text("Verified artists", style = Type.screen, color = TextPrimary)
                }
            }
        }

        item {
            Text(
                "Artists you mark here get a green check on their page. The list is yours: it is " +
                    "stored on this phone, nothing is uploaded and it never changes what the " +
                    "Archive returns. Add an artist from their page or by name below.",
                color = Muted,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Add an artist by name", color = Muted, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Pill("Add", draft.isNotBlank()) {
                    val clean = draft.trim()
                    if (clean.isNotBlank()) {
                        Repo.addVerified(clean)
                        draft = ""
                        Ui.toast("$clean is XPDevs Music verified")
                    }
                }
            }
        }

        if (names.isEmpty()) {
            item {
                EmptyState(
                    "No verified artists yet",
                    "Open any artist page and choose \u201CAdd to verified artists\u201D in the menu, or type a name above.",
                )
            }
        } else {
            items(names, key = { it }) { name ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.gutter, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface2)
                        .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
                        .pressable(0.98f) { onOpenArtist(name) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(AccentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Verified, null, tint = Accent, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = name,
                            color = TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Verified by you · tap to open",
                            color = TextTertiary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                        )
                    }
                    IconButton(onClick = {
                        Repo.removeVerified(name)
                        Ui.toast("Removed $name from verified artists")
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove verification",
                            tint = TextTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            item {
                Text(
                    "${names.size} verified artist${if (names.size == 1) "" else "s"} · stored on this phone",
                    color = TextTertiary,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.m),
                )
            }
        }
    }
}

/** The bottom sheet behind the checkmark: what the badge means and how to remove it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifiedSheet(name: String, onDismiss: () -> Unit) {
    val library by Repo.state.collectAsState()
    val verified = library.verified.any { it.equals(name, true) }
    val count = library.verified.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(start = 22.dp, end = 22.dp, bottom = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(AccentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Verified, null, tint = Accent, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        "XPDevs Music verified",
                        color = TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                    )
                    Text("A badge you control", color = TextTertiary, fontSize = 11.5.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "$name is on your verified list. The green check marks an artist you trust on the " +
                    "Archive. It is your own list, stored on this phone and nothing is sent anywhere.",
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "$count verified artist${if (count == 1) "" else "s"} on this phone.",
                color = TextTertiary,
                fontSize = 11.5.sp,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (verified) {
                    Pill("Remove verification", false) {
                        Repo.removeVerified(name)
                        onDismiss()
                    }
                }
                Pill("Done", true, onClick = onDismiss)
            }
        }
    }
}
