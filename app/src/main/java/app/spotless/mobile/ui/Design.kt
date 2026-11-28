package app.spotless.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Spotless design language.
 *
 * Every screen draws its spacing, corners and type from the tokens below so the app reads as
 * one product: 4dp rhythm, a small set of radii, one green accent on charcoal.
 */

object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp

    /** Horizontal gutter used by every screen and section. */
    val gutter = 16.dp

    /** Space reserved under the last item of a scrolling screen. */
    val screenBottom = 28.dp
}

object Radii {
    val xs = 6.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp

    val artwork = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(md)
    val tile = RoundedCornerShape(md)
    val field = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(50)
}

/** Bottom sheets share one silhouette so every menu feels like the same surface. */
val SheetShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

object Type {
    /** Screen titles: Home, Search, Your Library, Settings. */
    val screen = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.9).sp, lineHeight = 31.sp)

    /** Section titles such as "Most played". */
    val section = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, lineHeight = 24.sp)

    /** Sub-headings inside a screen ("Artists you follow"). */
    val group = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, lineHeight = 20.sp)

    /** Album / playlist / track names on cards. */
    val card = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.5.sp)

    val body = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp)

    /** Artist names, counts, durations, helper copy. */
    val meta = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Normal, lineHeight = 15.sp)

    /** Small uppercase labels (greetings, "PLAYING FROM PLAYLIST"). */
    val eyebrow = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp, lineHeight = 13.sp)

    /** Text action in a section header ("Show all"). */
    val action = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp)

    /** Bottom sheet menu item. */
    val menu = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
}

/** Two-layer surface used for grouping settings and cards without heavy boxes. */
@Composable
fun SpotlessCard(
    modifier: Modifier = Modifier,
    color: Color = Surface2,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(Radii.card)
            .background(color)
            .border(1.dp, OutlineSoft, Radii.card),
    ) {
        content()
    }
}

/** The 3dp green tick that marks every section title. */
@Composable
fun SectionMark(color: Color = Accent) {
    Box(
        Modifier
            .size(width = 3.dp, height = 15.dp)
            .clip(RoundedCornerShape(50))
            .background(color),
    )
}

/** Section title used inside a screen body, with the same rhythm as SectionHeader. */
@Composable
fun GroupHeading(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionMark()
        Spacer(Modifier.width(Space.s))
        Text(text, style = Type.group, color = TextPrimary)
    }
}

/** Uppercase helper label ("GOOD EVENING"). */
@Composable
fun Eyebrow(text: String, color: Color = TextTertiary) {
    Text(text, style = Type.eyebrow, color = color)
}

/** Small square action used in screen headers (refresh, stats, settings). */
@Composable
fun HeaderAction(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Surface2)
            .pressable(0.9f, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = TextSecondary, modifier = Modifier.size(18.dp))
    }
}

/**
 * Shortens a title at a word boundary, so a card never ellipsises halfway through a word.
 * Comic-book titles and "(Remastered)" suffixes are the usual offenders.
 */
fun trimAtWord(text: String, maxChars: Int): String {
    val clean = text.trim()
    if (clean.length <= maxChars) return clean
    val cut = clean.take(maxChars)
    val space = cut.lastIndexOf(' ')
    val head = if (space > maxChars / 2) cut.substring(0, space) else cut
    return head.trimEnd().trimEnd(',', ';', ':', '-', '\u2013', '\u2014') + "\u2026"
}

/** Hairline that stops at the standard gutter, used between list groups. */
@Composable
fun InsetDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter)
            .height(1.dp)
            .background(Hairline),
    )
}
