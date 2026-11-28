package app.spotless.mobile.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads

/**
 * Offline storage manager: what is actually on the phone, what it costs, and the one place to
 * reclaim space without hunting through albums.
 */
@Composable
fun StorageScreen(onBack: () -> Unit) {
    val entries by Downloads.entries.collectAsState()
    val context = LocalContext.current
    val saved = entries.values.filter { it.done }.sortedByDescending { it.bytes }
    val total = saved.sumOf { it.bytes }
    val free = remember(saved.size) { runCatching { context.filesDir.usableSpace }.getOrDefault(0L) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary) }
            Eyebrow("OFFLINE")
        }
        Text(
            "Storage",
            style = Type.screen,
            color = TextPrimary,
            modifier = Modifier.padding(start = Space.gutter, bottom = 6.dp),
        )

        LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.gutter)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface2)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(CardHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Memory, null, tint = Accent, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(bytesText(total), color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${saved.size} song${if (saved.size == 1) "" else "s"} downloaded • ${bytesText(free)} free",
                            style = Type.meta,
                            color = TextTertiary,
                        )
                    }
                }
            }
            item {
                Text(
                    "Downloaded songs play from disk and work with no connection. Deleting one here removes the file; the song can be streamed or downloaded again at any time.",
                    style = Type.meta,
                    color = TextTertiary,
                    modifier = Modifier.padding(horizontal = Space.gutter, vertical = 12.dp),
                )
            }
            items(saved, key = { it.track.id }) { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(entry.track.art, 44.dp, corner = 8.dp, seed = entry.track.title)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            entry.track.title,
                            color = TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                append(entry.track.artist.ifBlank { entry.track.album })
                                if (entry.bytes > 0) append(" • ").append(bytesText(entry.bytes))
                            },
                            style = Type.meta,
                            color = TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { Downloads.remove(entry.track.id) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete download", tint = Muted, modifier = Modifier.size(19.dp))
                    }
                }
            }
            if (saved.isNotEmpty()) {
                item {
                    Box(Modifier.padding(horizontal = Space.gutter, vertical = 16.dp)) {
                        Pill("Delete all ${saved.size}", false) { confirmClear = true }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = CardHigh,
            title = { Text("Delete all downloads?", color = TextPrimary) },
            text = {
                Text(
                    "Frees ${bytesText(total)}. Liked songs, playlists and bookmarks are kept; only the audio files are removed.",
                    color = Muted,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    saved.forEach { Downloads.remove(it.track.id) }
                    confirmClear = false
                    Ui.toast("Freed ${bytesText(total)}")
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Keep", color = Muted) }
            },
        )
    }
}

/** Compact byte size: 940 MB, 1.2 GB, 380 KB. */
internal fun bytesText(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> "%.0f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
