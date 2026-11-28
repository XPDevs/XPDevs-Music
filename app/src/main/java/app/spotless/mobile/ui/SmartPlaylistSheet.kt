package app.spotless.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Repo
import app.spotless.mobile.data.SmartRule

/**
 * Creates a playlist that stores rules instead of tracks. The rules run against local library
 * data only (liked songs, recent plays, downloads), so the list keeps itself current and works
 * offline; nothing here touches the network.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartPlaylistSheet(onDismiss: () -> Unit, onCreate: (String, SmartRule) -> Unit) {
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var decade by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("recent") }
    var limit by remember { mutableStateOf(50) }
    var likedOnly by remember { mutableStateOf(false) }
    var downloadedOnly by remember { mutableStateOf(false) }

    val rule = SmartRule(
        text = text.trim(),
        genre = genre.trim(),
        artist = artist.trim(),
        decade = decade,
        likedOnly = likedOnly,
        downloadedOnly = downloadedOnly,
        sort = sort,
        limit = limit,
    )
    val matches = remember(rule) { Repo.smartTracks(rule).size }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text("Smart playlist", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                "Rules over your liked songs, history and downloads. It updates itself as your library grows.",
                style = Type.meta,
                color = TextTertiary,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            Field("Name", name) { name = it }
            Spacer(Modifier.height(8.dp))
            Field("Words in the title, album or artist", text) { text = it }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box2(Modifier.weight(1f)) { Field("Genre", genre, Modifier.fillMaxWidth()) { genre = it } }
                Box2(Modifier.weight(1f)) { Field("Artist", artist, Modifier.fillMaxWidth()) { artist = it } }
            }
            Spacer(Modifier.height(14.dp))
            Label("Decade")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Any", decade.isBlank()) { decade = "" }
                listOf("1950", "1960", "1970", "1980", "1990", "2000", "2010", "2020").forEach { value ->
                    Pill(value.take(3) + "0s", decade == value) { decade = value }
                }
            }
            Spacer(Modifier.height(14.dp))
            Label("Sort")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("recent" to "Recent", "title" to "Title", "artist" to "Artist", "shuffle" to "Shuffle")
                    .forEach { (key, label) -> Pill(label, sort == key) { sort = key } }
            }
            Spacer(Modifier.height(14.dp))
            Label("Limit")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(25, 50, 100, 200).forEach { value -> Pill("$value", limit == value) { limit = value } }
            }
            Spacer(Modifier.height(10.dp))
            ToggleRow("Liked songs only", likedOnly) { likedOnly = it }
            ToggleRow("Downloaded only", downloadedOnly) { downloadedOnly = it }
            Spacer(Modifier.height(10.dp))
            Text(
                if (matches == 0) "Nothing in your library matches yet" else "$matches song${if (matches == 1) "" else "s"} match right now",
                style = Type.meta,
                color = if (matches == 0) TextTertiary else Accent,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("Create", true) {
                    onCreate(
                        name.trim().ifBlank {
                            rule.summary.take(28).ifBlank { "Smart playlist" }
                        },
                        rule,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Pill("Cancel", false) { onDismiss() }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, color = Muted, fontSize = 11.sp) },
        singleLine = true,
        shape = Radii.field,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Surface3,
            unfocusedContainerColor = Surface3,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            cursorColor = Accent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Two fields side by side without a RowScope wrapper around each call site. */
@Composable
private fun Box2(modifier: Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(modifier) { content() }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        color = TextTertiary,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Accent,
                uncheckedThumbColor = Muted,
                uncheckedTrackColor = Surface3,
                uncheckedBorderColor = OutlineSoft,
            ),
        )
    }
}
