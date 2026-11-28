package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.data.Repo

/* Cards and notes shared by Library, Search and the artist surfaces. */

/** Liked Songs / Downloads: system collections, not editable, cover follows the newest song. */
@Composable
fun SystemCard(
    title: String,
    subtitle: String,
    art: String?,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(modifier = modifier.pressable(0.95f, onClick)) {
        Box {
            Artwork(
                url = art,
                size = 0.dp,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 12.dp,
                fill = true,
                overlay = true,
                seed = title,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = title,
            style = Type.card,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(subtitle, style = Type.meta, color = TextTertiary, maxLines = 1)
    }
}

@Composable
fun GridCard(
    title: String,
    subtitle: String,
    art: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    circle: Boolean = false,
    pinned: Boolean = false,
    seed: String? = null,
    onAdd: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(modifier = modifier.pressable(0.95f, onClick)) {
        Box {
            Artwork(
                url = art,
                size = 0.dp,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = corner,
                fill = true,
                circle = circle,
                seed = seed ?: title,
            )
            if (onAdd != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .pressable(0.9f, onAdd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add songs", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }
            if (onMenu != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .pressable(0.9f, onMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options", tint = TextPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = title,
            style = Type.card,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pinned) {
                Icon(Icons.Rounded.PushPin, null, tint = Accent, modifier = Modifier.size(11.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(subtitle, style = Type.meta, color = TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A followed artist: round picture, name and the "Artist" label. */
@Composable
fun ArtistCard(
    name: String,
    art: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GridCard(
        title = name,
        subtitle = "Artist",
        // A picture set on the artist page is used everywhere the artist is listed.
        art = Repo.artistBanner(name) ?: art,
        modifier = modifier,
        corner = 100.dp,
        circle = true,
        onClick = onClick,
    )
}

/** Browse-all tile: one shape, one scrim treatment, cohesive tones across Home and Search. */
@Composable
fun GenreCard(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 76.dp,
    onClick: () -> Unit,
) {
    val base = cohesiveTint(tint)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(base, base.copy(alpha = 0.62f))))
            .pressable(0.97f, onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.32f)))),
        )
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp, end = 40.dp),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.30f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(16.dp))
        }
    }
}

/** Pulls every tone toward the same value so the grid reads as one set. */
fun cohesiveTint(color: Color): Color = Color(
    red = color.red * 0.80f,
    green = color.green * 0.80f,
    blue = color.blue * 0.80f,
    alpha = 1f,
)

/** The amber "you're offline" strip used above filtered lists. */
@Composable
fun OfflineNote(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.s)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2B2318))
            .border(1.dp, Color(0xFF5A4728), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = Color(0xFFE8B25C), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(9.dp))
        Text(text, color = Color(0xFFF0DCC0), fontSize = 11.5.sp, lineHeight = 16.sp)
    }
}
