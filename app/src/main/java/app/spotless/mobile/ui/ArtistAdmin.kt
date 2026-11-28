package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Repo

/**
 * Removing an artist is a library decision, not a moderation one: nothing is deleted from the
 * Archive. Everything credited to the act can either move to another artist the listener keeps
 * (liked songs, saved albums, playlist rows and play history) or be dropped from this phone.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArtistAdminSheet(
    artist: String,
    onDismiss: () -> Unit,
    onRemoved: () -> Unit,
) {
    val library by Repo.state.collectAsState()
    val footprint = remember(library, artist) { Repo.artistFootprint(artist) }
    val choices = remember(library, artist) { Repo.artistChoices(artist) }
    var move by remember { mutableStateOf(true) }
    var target by remember { mutableStateOf("") }
    var confirmingDelete by remember { mutableStateOf(false) }

    val matches = remember(choices, target) {
        if (target.isBlank()) choices.take(6)
        else choices.filter { it.contains(target.trim(), true) }.take(6)
    }
    val summary = remember(footprint) {
        buildString {
            append(plural(footprint.liked, "liked song", "liked songs"))
            append(" · ")
            append(plural(footprint.albums, "saved album", "saved albums"))
            if (footprint.plays > 0) {
                append(" · ")
                append(plural(footprint.plays, "play", "plays"))
            }
            if (footprint.playlists > 0) {
                append(" · in ")
                append(plural(footprint.playlists, "playlist", "playlists"))
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            containerColor = Surface2,
            title = {
                Text("Delete $artist?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This removes $summary from this phone. The music stays on archive.org and " +
                        "downloads stay in Downloads until you remove them there.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    val gone = Repo.deleteArtist(artist)
                    onDismiss()
                    Ui.toast(
                        "Removed ${plural(gone.liked, "liked song", "liked songs")} and " +
                            plural(gone.albums, "album", "albums"),
                    )
                    onRemoved()
                }) {
                    Text("Delete", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
        ) {
            Text("MANAGE ARTIST", color = Accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text(artist, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            Text(summary, color = TextTertiary, fontSize = 11.5.sp)
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Move to another artist", move) { move = true }
                Pill("Delete from library", !move) { move = false }
            }
            Spacer(Modifier.height(14.dp))

            if (move) {
                Text(
                    "Everything credited to $artist, including liked songs, saved albums, playlist entries " +
                        "and play history, is credited to the artist you choose. Nothing is deleted.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it.take(80) },
                    label = { Text("Artist to keep", color = Muted) },
                    placeholder = { Text("Type a name or pick one below", color = Muted, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Surface3,
                        unfocusedContainerColor = Surface3,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent,
                        focusedBorderColor = Accent.copy(alpha = 0.55f),
                        unfocusedBorderColor = OutlineSoft,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (matches.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("IN YOUR LIBRARY", color = TextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        matches.forEach { name ->
                            Pill(name, target.equals(name, true)) { target = name }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(
                        if (target.isBlank()) "Move everything" else "Move everything to ${target.trim()}",
                        target.isNotBlank(),
                    ) {
                        val label = target.trim()
                        val moved = Repo.moveArtist(artist, label)
                        if (moved == null) {
                            Ui.toast("Pick an artist that is not $artist")
                        } else {
                            onDismiss()
                            Ui.toast(
                                "Moved ${plural(moved.liked, "song", "songs")} and " +
                                    plural(moved.albums, "album", "albums") + " to $label",
                            )
                            onRemoved()
                        }
                    }
                    Pill("Cancel", false, onClick = onDismiss)
                }
            } else {
                Text(
                    "Removes this artist's liked songs, saved albums, playlist entries and play " +
                        "history from this phone. Downloads stay in Downloads until you remove them. " +
                        "archive.org itself is untouched.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Delete $artist", true) { confirmingDelete = true }
                    Pill("Cancel", false, onClick = onDismiss)
                }
            }
        }
    }
}

private fun plural(count: Int, one: String, many: String): String = "$count ${if (count == 1) one else many}"
