package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Composable
fun QueueScreen(playback: PlaybackHandle, onBack: () -> Unit) {
    val state = playback.state
    val items = remember(state.index, state.count, state.queueTitle, state.mediaId) { playback.queue() }
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 64.dp.toPx() }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(end = Space.gutter),
        ) {
            CircleIconButton(Icons.Rounded.ArrowBack, "Back", onBack, container = Color.Transparent, tint = TextPrimary)
            Column(Modifier.weight(1f)) {
                Eyebrow("UP NEXT")
                Text("Queue", style = Type.screen, color = TextPrimary)
                Text(
                    text = state.queueTitle.ifBlank { "Playing from your library" },
                    style = Type.meta,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            QueueTools(
                onSort = { playback.sortQueueSmartly() },
                onDedupe = { playback.removeQueueDuplicates() },
                onClear = { playback.clearQueue() },
            )
        }

        if (items.isEmpty()) {
            EmptyState("The queue is empty", "Play an album or add tracks from any menu.")
            return@Column
        }

        Text(
            "Press and hold a song, then drag to move it.",
            color = TextTertiary,
            fontSize = 10.5.sp,
            modifier = Modifier.padding(start = Space.gutter, top = 2.dp, bottom = 4.dp),
        )

        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(items, key = { _, item -> item.mediaId + item.index }) { index, item ->
                val isCurrent = item.index == state.index
                val dragging = dragIndex == index
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (dragging) 1f else 0f)
                        .offset { IntOffset(0, if (dragging) dragOffset.roundToInt() else 0) }
                        .background(if (dragging) Surface2 else Color.Transparent)
                        .clickable { playback.jumpTo(item.index) }
                        .pointerInput(item.mediaId, items.size) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragIndex = index
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    dragIndex = -1
                                    dragOffset = 0f
                                },
                                onDragEnd = {
                                    val steps = (dragOffset / rowHeightPx).roundToInt()
                                    val target = (index + steps).coerceIn(0, items.lastIndex)
                                    if (target != index) playback.moveInQueue(index, target)
                                    dragIndex = -1
                                    dragOffset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                },
                            )
                        }
                        .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = "Drag to reorder",
                        tint = if (dragging) Accent else TextTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Artwork(item.art, 48.dp, corner = 8.dp, seed = item.title)
                    Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = if (isCurrent) Accent else TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(item.artist, style = Type.meta, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isCurrent) {
                        Text("Now playing", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
                    }
                    QueueMenu(
                        canUp = item.index > 0,
                        canDown = item.index < items.size - 1,
                        onUp = { playback.moveInQueue(item.index, item.index - 1) },
                        onDown = { playback.moveInQueue(item.index, item.index + 1) },
                        onRemove = { playback.removeFromQueue(item.index) },
                    )
                }
            }
        }
    }
}

/** Sort, dedupe and clear: the three things a long queue actually needs. */
@Composable
private fun QueueTools(onSort: () -> Unit, onDedupe: () -> Unit, onClear: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.MoreVert, "Queue tools", tint = TextSecondary, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Surface2) {
            DropdownMenuItem(
                text = { Text("Sort around what is playing", color = TextPrimary) },
                onClick = { onSort(); open = false },
            )
            DropdownMenuItem(
                text = { Text("Remove duplicate songs", color = TextPrimary) },
                onClick = { onDedupe(); open = false },
            )
            DropdownMenuItem(
                text = { Text("Clear queue", color = Color(0xFFE57373)) },
                onClick = { onClear(); open = false },
            )
        }
    }
}

@Composable
private fun QueueMenu(
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.MoreVert, "Queue options", tint = Muted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canUp) {
                DropdownMenuItem(
                    text = { Text("Move up", color = TextPrimary) },
                    onClick = { onUp(); open = false },
                )
            }
            if (canDown) {
                DropdownMenuItem(
                    text = { Text("Move down", color = TextPrimary) },
                    onClick = { onDown(); open = false },
                )
            }
            DropdownMenuItem(
                text = { Text("Remove from queue", color = Color(0xFFE57373)) },
                onClick = { onRemove(); open = false },
            )
        }
    }
}
