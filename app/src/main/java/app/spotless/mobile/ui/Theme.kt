package app.spotless.mobile.ui

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.spotless.mobile.data.Repo

/**
 * Two palettes and one accent, all resolved at runtime.
 *
 * Every screen draws from the tokens below instead of hard-coded colours, so Settings can flip
 * the whole app between the original charcoal look and a paper white light mode, and swap the
 * mint accent for any colour the listener picks. The tokens are state-backed getters: reading
 * one inside a composable (or a draw lambda) subscribes that draw to the choice.
 */

/** The palette Spotless was designed around. Also the fallback for a bad custom colour. */
val AccentDefault = Color(0xFF3AE6A0)

/** One selectable accent swatch. The [key] is what Settings stores in the library file. */
data class AccentChoice(val key: String, val label: String, val color: Color)

val ACCENT_CHOICES: List<AccentChoice> = listOf(
    AccentChoice("mint", "Mint", AccentDefault),
    AccentChoice("emerald", "Emerald", Color(0xFF39D98A)),
    AccentChoice("sky", "Sky", Color(0xFF4CC4F5)),
    AccentChoice("indigo", "Indigo", Color(0xFF7C8CF8)),
    AccentChoice("violet", "Violet", Color(0xFFB07CF8)),
    AccentChoice("rose", "Rose", Color(0xFFF56A9B)),
    AccentChoice("amber", "Amber", Color(0xFFF5B942)),
    AccentChoice("coral", "Coral", Color(0xFFFF7A59)),
    AccentChoice("lime", "Lime", Color(0xFFB6E64A)),
    AccentChoice("ice", "Ice", Color(0xFF8FE3D8)),
)

/** Turns a stored accent value (a choice key or "#RRGGBB") into a colour. */
fun accentFor(value: String): Color {
    val clean = value.trim()
    if (clean.startsWith("#")) {
        val hex = clean.removePrefix("#")
        val parsed = hex.toLongOrNull(16)
        if (parsed != null && (hex.length == 6 || hex.length == 8)) {
            return if (hex.length == 6) Color(parsed.toInt() or 0xFF000000.toInt())
            else Color(parsed.toInt())
        }
        return AccentDefault
    }
    return ACCENT_CHOICES.firstOrNull { it.key.equals(clean, ignoreCase = true) }?.color ?: AccentDefault
}

/** The live choice, written by [SpotlessTheme] from Settings. */
private object Palette {
    var dark by mutableStateOf(true)
    var accent by mutableStateOf(AccentDefault)
}

val isDarkTheme: Boolean get() = Palette.dark

val Accent: Color get() = Palette.accent
val AccentDeep: Color get() = Palette.accent.darken(0.26f)
val AccentSoft: Color get() = Palette.accent.copy(alpha = if (Palette.dark) 0.18f else 0.14f)

private fun Color.darken(amount: Float): Color = Color(
    red = (red * (1f - amount)).coerceIn(0f, 1f),
    green = (green * (1f - amount)).coerceIn(0f, 1f),
    blue = (blue * (1f - amount)).coerceIn(0f, 1f),
    alpha = alpha,
)

/** Surface ladder: charcoal in the dark theme, paper and soft greys in the light one. */
val Bg: Color get() = if (Palette.dark) Color(0xFF101010) else Color(0xFFF7F6F3)
val BgElevated: Color get() = if (Palette.dark) Color(0xFF161616) else Color(0xFFFFFFFF)
val Card: Color get() = if (Palette.dark) Color(0xFF181818) else Color(0xFFFFFFFF)
val CardHigh: Color get() = if (Palette.dark) Color(0xFF202020) else Color(0xFFEFEDE8)
val CardHigher: Color get() = if (Palette.dark) Color(0xFF282828) else Color(0xFFE4E1DB)
val Muted: Color get() = if (Palette.dark) Color(0xFFA6A6A6) else Color(0xFF5F5F5F)
val Hairline: Color get() = if (Palette.dark) Color(0x1AFFFFFF) else Color(0x1A000000)
val ChipBg: Color get() = if (Palette.dark) Color(0xFF242424) else Color(0xFFE9E6E0)
val Olive: Color get() = if (Palette.dark) Color(0xFF35402C) else Color(0xFFDCE7D2)

/** Text ramp: three steps, always with comfortable contrast on the current surface. */
val TextPrimary: Color get() = if (Palette.dark) Color(0xFFF6F6F6) else Color(0xFF121212)
val TextSecondary: Color get() = if (Palette.dark) Color(0xFFB8B8B8) else Color(0xFF444444)
val TextTertiary: Color get() = if (Palette.dark) Color(0xFF8C8C8C) else Color(0xFF6B6B6B)

val Surface1: Color get() = BgElevated
val Surface2: Color get() = if (Palette.dark) Color(0xFF1E1E1E) else Color(0xFFFFFFFF)
val Surface3: Color get() = if (Palette.dark) Color(0xFF272727) else Color(0xFFE9E6E0)
val OutlineSoft: Color get() = if (Palette.dark) Color(0x14FFFFFF) else Color(0x12000000)
val OutlineStrong: Color get() = if (Palette.dark) Color(0x26FFFFFF) else Color(0x26000000)
val Danger: Color get() = if (Palette.dark) Color(0xFFF0736A) else Color(0xFFCB4B41)

/**
 * A translucent wash that works on either theme: white over charcoal, black over paper.
 * Used for inset controls, quiet button fills and hairline tracks.
 */
fun wash(alpha: Float): Color =
    if (Palette.dark) Color(0xFFFFFFFF).copy(alpha = alpha) else Color.Black.copy(alpha = alpha * 0.8f)

/** Palettes used for the now-playing and mini-player gradients. */
private val DARK_PALETTES: List<List<Color>> = listOf(
    listOf(Color(0xFF2E4034), Color(0xFF16211C)),
    listOf(Color(0xFF40301F), Color(0xFF1F1812)),
    listOf(Color(0xFF2A2C48), Color(0xFF15161F)),
    listOf(Color(0xFF43273A), Color(0xFF20141B)),
    listOf(Color(0xFF1F3A40), Color(0xFF101C1F)),
    listOf(Color(0xFF3B3620), Color(0xFF1D1B10)),
)

/** The same six hues, washed out so white-to-black text stays readable in light mode. */
private val LIGHT_PALETTES: List<List<Color>> = listOf(
    listOf(Color(0xFFD5E7DC), Color(0xFFEFF5F1)),
    listOf(Color(0xFFF1E1D0), Color(0xFFF8F2EB)),
    listOf(Color(0xFFDCE0F2), Color(0xFFF1F2F9)),
    listOf(Color(0xFFF2DAE5), Color(0xFFFAEFF4)),
    listOf(Color(0xFFD3E7EB), Color(0xFFEDF6F7)),
    listOf(Color(0xFFEDE5CE), Color(0xFFF7F4EA)),
)

fun paletteFor(seed: String?): List<Color> {
    val hash = (seed ?: "spotless").hashCode() and 0x7fffffff
    val palettes = if (Palette.dark) DARK_PALETTES else LIGHT_PALETTES
    return palettes[hash % palettes.size] + Bg
}

private fun spotlessScheme() = if (Palette.dark) {
    darkColorScheme(
        primary = Accent,
        onPrimary = Color.Black,
        primaryContainer = Accent,
        onPrimaryContainer = Color.Black,
        secondary = CardHigh,
        onSecondary = TextPrimary,
        background = Bg,
        onBackground = TextPrimary,
        surface = Card,
        onSurface = TextPrimary,
        surfaceVariant = CardHigh,
        onSurfaceVariant = Muted,
        outline = OutlineStrong,
        outlineVariant = Hairline,
    )
} else {
    lightColorScheme(
        primary = Accent,
        onPrimary = Color.Black,
        primaryContainer = Accent,
        onPrimaryContainer = Color.Black,
        secondary = CardHigh,
        onSecondary = TextPrimary,
        background = Bg,
        onBackground = TextPrimary,
        surface = Card,
        onSurface = TextPrimary,
        surfaceVariant = CardHigh,
        onSurfaceVariant = Muted,
        outline = OutlineStrong,
        outlineVariant = Hairline,
    )
}

private val SpotlessTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 48.sp, letterSpacing = (-1.5).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, letterSpacing = (-1).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.5.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 0.6.sp),
)

@Composable
fun SpotlessTheme(content: @Composable () -> Unit) {
    val settings = Repo.state.collectAsState().value.settings
    val dark = settings.themeMode != "light"
    val accent = accentFor(settings.accentColor)
    // Written after composition so the read below settles in one extra pass instead of
    // fighting the frame that is already being composed.
    SideEffect {
        Palette.dark = dark
        Palette.accent = accent
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = spotlessScheme(), typography = SpotlessTypography, content = content)
}
