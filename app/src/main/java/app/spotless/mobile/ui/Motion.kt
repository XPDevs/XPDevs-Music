package app.spotless.mobile.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The app's three motion speeds. Everything that moves picks one of these instead of inventing
 * its own duration, which is what makes a set of transitions feel like one product: small state
 * changes are [quick], surfaces settle on [base], and a screen change takes [slow].
 */
object Motion {
    const val quick = 140
    const val base = 220
    const val slow = 300

    val ease = FastOutSlowInEasing
    val leaveEase = FastOutLinearInEasing

    fun enter(ms: Int = base): EnterTransition = fadeIn(tween(ms, easing = ease))
    fun leave(ms: Int = quick): ExitTransition = fadeOut(tween(ms, easing = leaveEase))

    /** Into a detail screen: the new page arrives, the old one eases back a little. */
    fun push(): ContentTransform =
        (fadeIn(tween(base, easing = ease)) + slideInHorizontally(tween(slow, easing = ease)) { it / 10 }) togetherWith
            (fadeOut(tween(quick, easing = leaveEase)) + slideOutHorizontally(tween(slow, easing = ease)) { -it / 16 })

    /** Back out of it: the reverse, slightly louder on the outgoing page. */
    fun pop(): ContentTransform =
        (fadeIn(tween(base, easing = ease)) + slideInHorizontally(tween(slow, easing = ease)) { -it / 12 }) togetherWith
            (fadeOut(tween(quick, easing = leaveEase)) + slideOutHorizontally(tween(slow, easing = ease)) { it / 10 })

    /** Tab-to-tab: no direction, just a clean dissolve. */
    fun dissolve(): ContentTransform =
        fadeIn(tween(base, easing = ease)) togetherWith fadeOut(tween(quick, easing = leaveEase))
}

/**
 * Press feedback used across the app: a spring scale-down plus a disabled ripple.
 * Compose-friendly because it remembers its interaction source.
 */
@Composable
fun Modifier.pressable(
    scale: Float = 0.96f,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val value by animateFloatAsState(
        targetValue = if (pressed) scale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 780f),
        label = "pressScale",
    )
    return this
        .graphicsLayer {
            scaleX = value
            scaleY = value
        }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
}

/** Fade + rise used to stagger cards and rows into place. */
@Composable
fun Modifier.appearIn(index: Int = 0, key: Any? = Unit, distance: Float = 26f): Modifier {
    var visible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        delay((index.coerceIn(0, 12) * 32).toLong())
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(280),
        label = "appearAlpha",
    )
    val offset by animateFloatAsState(
        targetValue = if (visible) 0f else distance,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "appearOffset",
    )
    return this.graphicsLayer {
        this.alpha = alpha
        translationY = offset
    }
}

/** Breathing placeholder used while artwork or shelves load. */
@Composable
fun Shimmer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "shimmerAlpha",
    )
    Box(modifier.clip(shape).background(CardHigh.copy(alpha = alpha)))
}

/** Three bars that bounce while a track is playing. */
@Composable
fun PlayingBars(
    color: Color = Accent,
    height: Dp = 13.dp,
    barWidth: Dp = 2.5.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "bars")
    Row(
        modifier = modifier.height(height),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(3) { index ->
            val fraction by transition.animateFloat(
                initialValue = 0.28f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(340 + index * 120, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                ),
                label = "bar$index",
            )
            Box(
                Modifier
                    .width(barWidth)
                    .fillMaxHeight(fraction)
                    .background(color, RoundedCornerShape(50)),
            )
        }
    }
}

/** White circular play button that morphs between play and pause. */
@Composable
fun PlayPauseButton(
    playing: Boolean,
    onClick: () -> Unit,
    size: Dp = 56.dp,
    background: Color = TextPrimary,
    foreground: Color = Bg,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .pressable(0.9f, onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (scaleIn(initialScale = 0.55f) + fadeIn(tween(140))) togetherWith
                    (scaleOut(targetScale = 0.55f) + fadeOut(tween(110)))
            },
            label = "playPause",
        ) { isPlaying ->
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = foreground,
                modifier = Modifier.size(size * 0.5f),
            )
        }
    }
}

/** Crossfades an icon when the underlying boolean flips (shuffle on/off, mute...). */
@Composable
fun AnimatedIconSwap(
    first: androidx.compose.ui.graphics.vector.ImageVector,
    second: androidx.compose.ui.graphics.vector.ImageVector,
    showSecond: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    AnimatedContent(
        targetState = showSecond,
        transitionSpec = {
            (scaleIn(initialScale = 0.7f) + fadeIn(tween(160))) togetherWith
                (scaleOut(targetScale = 0.7f) + fadeOut(tween(120)))
        },
        label = "iconSwap",
    ) { secondVisible ->
        Icon(
            imageVector = if (secondVisible) second else first,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
    }
}
