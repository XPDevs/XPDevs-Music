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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Repo
import java.util.Calendar

@Composable
fun StatsScreen(
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenGenre: (String) -> Unit = {},
    onOpenHistory: () -> Unit = {},
) {
    val library by Repo.state.collectAsState()
    val minutes = Repo.totalMinutes()
    val plays = library.history.size
    val artists = Repo.uniqueArtists()
    val streak = Repo.streakDays()
    val perDay = Repo.minutesPerDay(7)
    val topArtists = Repo.topArtists(8)
    val topTracks = Repo.topTracks(8)
    val genres = Repo.topGenres(6)
    val maxDay = perDay.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1

    LazyColumn(contentPadding = PaddingValues(bottom = 30.dp), modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back", tint = TextPrimary) }
                Text("Listening stats", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatCard("Minutes", minutes.toString(), Modifier.weight(1f))
                StatCard("Plays", plays.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatCard("Artists", artists.toString(), Modifier.weight(1f))
                StatCard("Day streak", streak.toString(), Modifier.weight(1f))
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF3A2230), Color(0xFF1F1F1F))),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(16.dp),
            ) {
                Text("THIS WEEK", color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                Text(
                    text = if (plays == 0) "No plays yet" else "You listened ${perDay.sumOf { it.second }} minutes",
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(92.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    perDay.forEach { (label, value) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .width(26.dp)
                                    .height((6 + (value.toFloat() / maxDay) * 64).dp)
                                    .background(if (value > 0) Accent else CardHigh, RoundedCornerShape(4.dp)),
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(label, color = Muted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }

        item { StatsHeader("Your 2026 in review") }
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .background(CardHigh, RoundedCornerShape(12.dp))
                    .padding(16.dp),
            ) {
                Text(
                    text = if (topArtists.isEmpty()) "Play something and your recap starts building."
                    else "Top artist: ${topArtists.first().first}",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (genres.isEmpty()) "No genre data yet."
                    else "You spent most of your time in ${genres.first().first}.",
                    color = Muted,
                    fontSize = 12.sp,
                )
                if (topTracks.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Most replayed: ${topTracks.first().first.substringAfter('/').replace('-', ' ')}", color = Muted, fontSize = 12.sp)
                }
            }
        }

        if (topArtists.isNotEmpty()) {
            item { StatsHeader("Top artists") }
            items(topArtists.size) { index ->
                val (name, count) = topArtists[index]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenArtist(name) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}", color = Muted, fontSize = 13.sp, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count plays", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }

        if (topTracks.isNotEmpty()) {
            item { StatsHeader("Top tracks") }
            items(topTracks.size) { index ->
                val (title, count) = topTracks[index]
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${index + 1}", color = Muted, fontSize = 13.sp, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title.substringAfter('/').replace('-', ' ').replace('_', ' '), color = TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count plays", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }

        if (genres.isNotEmpty()) {
            item { StatsHeader("Genres") }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    genres.forEach { (genre, count) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { onOpenGenre(genre) }.padding(vertical = 5.dp),
                        ) {
                            Text(genre, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.width(120.dp))
                            Box(
                                Modifier
                                    .height(8.dp)
                                    .fillMaxWidth()
                                    .background(CardHigh, RoundedCornerShape(4.dp)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(count.toFloat() / genres.first().second.coerceAtLeast(1))
                                        .height(8.dp)
                                        .background(Accent, RoundedCornerShape(4.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "See every play \u203A",
                color = Accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clickable { onOpenHistory() },
            )
        }

        item {
            Text(
                text = "Stats are computed on this device from your listening history. Private session plays are excluded.",
                color = Muted,
                fontSize = 11.sp,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(CardHigh, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Text(value, color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun StatsHeader(title: String) {
    Text(
        title,
        color = TextPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 6.dp),
    )
}

private fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)
