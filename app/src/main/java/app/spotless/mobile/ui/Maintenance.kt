package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Downloads
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.dedupeTrackKey

/**
 * One place to see the same song stored twice: downloaded twice from different Archive
 * uploads, liked twice, or listed twice inside a playlist. Every action here only removes the
 * extra copies, never the last one.
 */
@Composable
fun DuplicatesScreen(onBack: () -> Unit) {
    val entries by Downloads.entries.collectAsState()
    val library by Repo.state.collectAsState()

    val downloaded = entries.values.filter { it.done }
    val downloadGroups = downloaded
        .groupBy { dedupeTrackKey(it.track.title, it.track.artist) }
        .values
        .filter { it.size > 1 }
        .sortedByDescending { it.size }
    val likedGroups = Repo.duplicateLikedGroups()
    val playlistExtras = Repo.duplicatePlaylistTracks()
    val releaseGroups = Repo.duplicateSavedReleaseGroups()
    val artistGroups = Repo.duplicateFollowedArtistGroups()

    LazyColumn(contentPadding = PaddingValues(bottom = 30.dp), modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(end = Space.gutter),
            ) {
                CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack, container = Color.Transparent, tint = TextPrimary)
                Column(Modifier.weight(1f)) {
                    Eyebrow("LIBRARY CARE")
                    Text("Duplicates", style = Type.screen, color = TextPrimary)
                }
            }
        }

        item {
            Text(
                "The same recording reaching the library twice is normal on the Archive: the same " +
                    "album is uploaded by several collectors and one act can be spelled three ways. " +
                    "These actions keep one copy of each song, album and artist and remove the extras. " +
                    "Files that are not duplicates are never touched.",
                color = Muted,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
            )
        }

        item {
            Block("Downloaded songs", "${downloadGroups.size} duplicate group${if (downloadGroups.size == 1) "" else "s"}") {
                if (downloadGroups.isEmpty()) {
                    Text("Every downloaded song is unique.", color = Muted, fontSize = 12.sp)
                } else {
                    downloadGroups.take(30).forEach { group ->
                        val newest = group.maxByOrNull { it.at } ?: group.first()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    group.first().track.title,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${group.size} copies • ${formatSize(group.sumOf { it.bytes })}",
                                    style = Type.meta,
                                    color = TextTertiary,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Pill("Keep one", false) {
                                group.filterNot { it.track.id == newest.track.id }
                                    .forEach { Downloads.remove(it.track.id) }
                                Ui.toast("Kept ${newest.track.title}")
                            }
                        }
                    }
                }
            }
        }

        item {
            Block("Liked Songs", "${likedGroups.size} duplicate group${if (likedGroups.size == 1) "" else "s"}") {
                if (likedGroups.isEmpty()) {
                    Text("No song is saved twice in Liked Songs.", color = Muted, fontSize = 12.sp)
                } else {
                    likedGroups.take(20).forEach { group ->
                        Text(
                            "${group.first().title} • ${group.size} copies",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Pill("Keep one of each", true) {
                        val removed = Repo.dedupeLiked()
                        Ui.toast("Removed $removed duplicate${if (removed == 1) "" else "s"}")
                    }
                }
            }
        }

        item {
            Block("Playlists", if (playlistExtras == 0) "No repeats" else "$playlistExtras repeated entries") {
                Text(
                    if (playlistExtras == 0) {
                        "No playlist lists the same song twice."
                    } else {
                        "Playlists contain second copies of songs they already have. Cleaning keeps each song once, in its original position."
                    },
                    color = Muted,
                    fontSize = 12.sp,
                )
                if (playlistExtras > 0) {
                    Spacer(Modifier.height(8.dp))
                    Pill("Clean playlists", true) {
                        val removed = Repo.dedupePlaylists()
                        Ui.toast("Removed $removed repeated entr${if (removed == 1) "y" else "ies"}")
                    }
                }
            }
        }

        item {
            Block("Saved albums", "${releaseGroups.size} duplicate group${if (releaseGroups.size == 1) "" else "s"}") {
                if (releaseGroups.isEmpty()) {
                    Text("Every saved album is unique.", color = Muted, fontSize = 12.sp)
                } else {
                    releaseGroups.take(20).forEach { group ->
                        Text(
                            "${group.first().title} • ${group.size} copies",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Pill("Keep one of each", true) {
                        val removed = Repo.dedupeSavedReleases()
                        Ui.toast("Removed $removed duplicate${if (removed == 1) "" else "s"}")
                    }
                }
            }
        }

        item {
            Block("Followed artists", "${artistGroups.size} duplicate group${if (artistGroups.size == 1) "" else "s"}") {
                if (artistGroups.isEmpty()) {
                    Text("No artist is followed under two spellings.", color = Muted, fontSize = 12.sp)
                } else {
                    artistGroups.take(20).forEach { group ->
                        Text(
                            group.joinToString(", ") { it.name } + " • ${group.size} entries",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Pill("Merge names", true) {
                        val removed = Repo.dedupeFollowedArtists()
                        Ui.toast("Merged $removed duplicate artist${if (removed == 1) "" else "s"}")
                    }
                }
            }
        }

        item {
            Text(
                "Library: ${library.liked.size} liked • ${library.releases.size} albums • " +
                    "${library.artists.size} artists • ${library.playlists.size} playlists • " +
                    "${downloaded.size} downloaded",
                color = TextTertiary,
                fontSize = 10.5.sp,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.m),
            )
        }
    }
}

@Composable
private fun Block(title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface2)
            .border(1.dp, OutlineSoft, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(subtitle, color = TextTertiary, fontSize = 11.sp, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.0f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
