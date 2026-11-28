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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.HistoryEvent
import app.spotless.mobile.data.Repo
import app.spotless.mobile.net.Ia
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Every recorded play, newest first, with the exact time it happened and how long the
 * recording is. Entries can be replayed or removed one at a time.
 */
@Composable
fun HistoryScreen(playback: PlaybackHandle, onBack: () -> Unit) {
    val library by Repo.state.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val events = remember(library.history) { library.history.sortedByDescending { it.at } }
    val dayFormat = remember { SimpleDateFormat("EEEE d MMMM", Locale.getDefault()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val grouped = remember(events) {
        events.groupBy { event -> dayFormat.format(Date(event.at)) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = Space.gutter)) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary) }
            Column(Modifier.weight(1f)) {
                Eyebrow("EVERY PLAY")
                Text("Listening history", style = Type.screen, color = TextPrimary)
                Text(
                    "${events.size} plays • stored on this device",
                    style = Type.meta,
                    color = TextTertiary,
                )
            }
            if (events.isNotEmpty()) {
                Text(
                    "Clear",
                    color = Danger,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(Radii.pill)
                        .background(Surface2)
                        .clickable { confirmClear = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        if (events.isEmpty()) {
            EmptyState(
                "No plays yet",
                "Play something and every listen is logged here with a timestamp. Private session keeps entries out.",
            )
            return@Column
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
            grouped.forEach { (day, dayEvents) ->
                item(key = "day-$day") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Space.gutter, end = Space.gutter, top = 18.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.History, null, tint = TextTertiary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(8.dp))
                        GroupHeading(dayLabel(day, dayFormat), Modifier.weight(1f))
                        Text(
                            "${dayEvents.size} played",
                            style = Type.meta,
                            color = TextTertiary,
                        )
                    }
                }
                items(dayEvents, key = { "${it.at}-${it.trackId}" }) { event ->
                    HistoryRow(
                        modifier = Modifier.animateItem(),
                        event = event,
                        time = timeFormat.format(Date(event.at)),
                        onPlay = {
                            val track = event.trackOrNull()
                            if (track == null) {
                                Ui.toast("This entry has no playable link")
                            } else {
                                playback.playSingle(track, "History")
                            }
                        },
                        onDelete = { Repo.deleteHistoryEvent(event.at, event.trackId) },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear listening history?", color = TextPrimary) },
            text = {
                Text(
                    "All ${events.size} plays are removed and listening stats start again. Likes, playlists and downloads are untouched.",
                    style = Type.meta,
                    color = TextTertiary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.clearHistory()
                    confirmClear = false
                    Ui.toast("Listening history cleared")
                }) { Text("Clear", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel", color = TextSecondary) }
            },
            containerColor = Surface2,
        )
    }
}

@Composable
private fun HistoryRow(
    modifier: Modifier = Modifier,
    event: HistoryEvent,
    time: String,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(start = Space.gutter, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            time,
            color = TextTertiary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(46.dp),
        )
        Artwork(event.art, 46.dp, corner = 7.dp, seed = event.title)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                event.title,
                color = TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(event.artist.ifBlank { "Unknown artist" })
                    if (event.ms > 0) append(" \u2022 ").append(Ia.formatDuration(event.ms))
                    event.genre?.takeIf { it.isNotBlank() }?.let { append(" \u2022 ").append(it) }
                },
                style = Type.meta,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Rounded.Delete, "Remove from history", tint = TextTertiary, modifier = Modifier.size(17.dp))
        }
    }
}

private fun dayLabel(day: String, format: SimpleDateFormat): String {
    val calendar = Calendar.getInstance()
    val today = format.format(calendar.time)
    if (today == day) return "Today"
    calendar.add(Calendar.DAY_OF_YEAR, -1)
    if (format.format(calendar.time) == day) return "Yesterday"
    return day
}
