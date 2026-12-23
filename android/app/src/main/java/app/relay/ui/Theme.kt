package app.relay.ui

import android.provider.Settings.Global
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.core.Theme

// "Still water": every value comes from docs/design/DESIGN.md. Screens use these names, never raw colours.

@Immutable
class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color, val line: Color, val lineStrong: Color,
    val text: Color, val text2: Color, val text3: Color, val primary: Color, val onPrimary: Color, val fill: Color, val container: Color, val onContainer: Color,
    val outMeta: Color, val bubbleIn: Color, val danger: Color, val onDanger: Color, val success: Color, val onSuccess: Color, val warn: Color, val scrim: Color,
    val players: List<Color>, val avatars: List<Pair<Color, Color>>,
) {
    val onFill = Color.White
    val ring get() = primary
}

private val Day = Palette(
    false, Color(0xFFF3F1EB), Color(0xFFFBFAF7), Color(0xFFE9E6DE), Color(0xFFDEDAD0), Color(0xFFD8D4C9), Color(0xFF86847C),
    Color(0xFF16171B), Color(0xFF464953), Color(0xFF5E616B), Color(0xFF2B3A9E), Color.White, Color(0xFF2B3A9E), Color(0xFFDFE3F8), Color(0xFF1B2470),
    Color(0xFFCDD2F4), Color.White, Color(0xFFB3261E), Color.White, Color(0xFF22703F), Color.White, Color(0xFF8A5600), Color(0x6616171B),
    listOf(Color(0xFF2B3A9E), Color(0xFF9A5B00), Color(0xFF22703F), Color(0xFFA8326A)),
    listOf(Color(0xFFDFE3F8) to Color(0xFF1B2470), Color(0xFFF1E2C6) to Color(0xFF5A3600), Color(0xFFD5EADB) to Color(0xFF14502C), Color(0xFFF3DAE6) to Color(0xFF6B1E44), Color(0xFFE3E0D8) to Color(0xFF2F3036)),
)

private val Night = Palette(
    true, Color(0xFF0D0F14), Color(0xFF151821), Color(0xFF1C202B), Color(0xFF252A37), Color(0xFF2A2F3C), Color(0xFF717788),
    Color(0xFFECEDF1), Color(0xFFAEB2BE), Color(0xFF9095A4), Color(0xFFAAB4FF), Color(0xFF10164A), Color(0xFF3443B8), Color(0xFF242C66), Color(0xFFDDE1FF),
    Color(0xFFD2D7FF), Color(0xFF1C202B), Color(0xFFFF8A7A), Color(0xFF3A0A05), Color(0xFF6FD39A), Color(0xFF04210F), Color(0xFFE8B858), Color(0x99000000),
    listOf(Color(0xFFAAB4FF), Color(0xFFF0B14A), Color(0xFF6FD39A), Color(0xFFF28DBB)),
    listOf(Color(0xFF242C66) to Color(0xFFDDE1FF), Color(0xFF3D2E14) to Color(0xFFF5D9A8), Color(0xFF173826) to Color(0xFFBDEBCD), Color(0xFF46203A) to Color(0xFFF8CFE2), Color(0xFF2A2E38) to Color(0xFFD9DBE2)),
)

/** The same night on screens that switch black pixels off. */
private val Black = Night.run { Palette(true, Color.Black, Color(0xFF0D0F14), Color(0xFF151821), surface3, line, lineStrong, text, text2, text3, primary, onPrimary, fill, container, onContainer, outMeta, Color(0xFF151821), danger, onDanger, success, onSuccess, warn, scrim, players, avatars) }

@OptIn(ExperimentalTextApi::class)
private fun family(weight: Int, width: Float) = FontFamily(Font(R.font.anek_tamil, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width))))

private fun style(size: Int, line: Int, weight: Int, width: Float = 100f, spacing: TextUnit = 0.sp, tabular: Boolean = false) = TextStyle(
    fontFamily = family(weight, width), fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing,
    fontFeatureSettings = if (tabular) "tnum" else null, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

object Type {
    val display = style(40, 46, 620, 112f, (-0.5).sp)
    val callName = style(32, 38, 620, 112f, (-0.5).sp)
    val wordmark = style(24, 30, 650, 114f)
    val headline = style(28, 34, 600, 108f)
    val title = style(20, 26, 600, 104f)
    val titleSmall = style(16, 22, 600)
    val body = style(16, 24, 400)
    val bubble = style(16, 22, 400)
    val bodySmall = style(14, 20, 400)
    val label = style(15, 20, 600, spacing = 0.1.sp)
    val labelSmall = style(12, 16, 600, spacing = 0.1.sp)
    val caption = style(12, 16, 500)
    val captionBold = style(12, 16, 700)
    val meta = style(12, 16, 500, tabular = true)
    val keypad = style(30, 36, 500, 104f, tabular = true)
    val number = style(40, 46, 620, 104f, tabular = true)
}

/** Tamil letters are taller: the same text size needs a taller line. Any Tamil letter makes the whole text count as Tamil. */
fun TextStyle.forText(text: CharSequence): TextStyle = if (text.none { it in '\u0B80'..'\u0BFF' }) this else when (fontSize.value) {
    40f -> copy(lineHeight = 52.sp, letterSpacing = 0.sp)
    32f -> copy(lineHeight = 42.sp, letterSpacing = 0.sp)
    28f -> copy(lineHeight = 40.sp, letterSpacing = 0.sp)
    24f -> copy(lineHeight = 34.sp, letterSpacing = 0.sp)
    20f -> copy(lineHeight = 30.sp, letterSpacing = 0.sp)
    16f -> copy(lineHeight = if (lineHeight.value == 22f && fontWeight == FontWeight(400)) 24.sp else 26.sp, letterSpacing = 0.sp)
    else -> copy(lineHeight = (lineHeight.value + 2).sp, letterSpacing = 0.sp)
}

object Shape {
    val xs = RoundedCornerShape(6.dp)
    val quote = RoundedCornerShape(8.dp)
    val s = RoundedCornerShape(12.dp)
    val m = RoundedCornerShape(16.dp)
    val fab = RoundedCornerShape(18.dp)
    val l = RoundedCornerShape(20.dp)
    val xl = RoundedCornerShape(28.dp)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val full = CircleShape
}

object Motion {
    private val enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private val leave = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    fun <T> fast() = tween<T>(120, easing = FastOutSlowInEasing)
    fun <T> medium() = tween<T>(220, easing = enter)
    fun <T> exit() = tween<T>(160, easing = leave)
    fun <T> page() = tween<T>(300, easing = enter)
    fun <T> soft(still: Boolean = false) = spring<T>(if (still) 1f else 0.85f, 380f)
    fun <T> snappy(still: Boolean = false) = spring<T>(if (still) 1f else 0.7f, 700f)
}

private val LocalPalette = staticCompositionLocalOf { Day }
private val LocalStill = staticCompositionLocalOf { false }

/** `Ui.c.text`, `Ui.still`: what a screen asks for most often. */
object Ui {
    val c: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    /** The person wants no movement: show the end state at once. */
    val still: Boolean @Composable @ReadOnlyComposable get() = LocalStill.current
}

@Composable
fun AppTheme(theme: Int = Theme.SYSTEM, textScale: Float = 1f, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val c = when (theme) {
        Theme.LIGHT -> Day
        Theme.DARK -> Night
        Theme.BLACK -> Black
        else -> if (isSystemInDarkTheme()) Night else Day
    }
    val context = LocalContext.current
    val still = reduceMotion || remember { Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val d = LocalDensity.current
    val scheme = if (c.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = scheme.copy(
            primary = c.primary, onPrimary = c.onPrimary, primaryContainer = c.container, onPrimaryContainer = c.onContainer, inversePrimary = c.primary,
            secondary = c.text2, onSecondary = c.bg, secondaryContainer = c.container, onSecondaryContainer = c.onContainer,
            tertiary = c.primary, onTertiary = c.onPrimary, tertiaryContainer = c.container, onTertiaryContainer = c.onContainer,
            background = c.bg, onBackground = c.text, surface = c.bg, onSurface = c.text, surfaceVariant = c.surface2, onSurfaceVariant = c.text2, surfaceTint = c.surface,
            surfaceBright = c.surface, surfaceDim = c.surface2, surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface, surfaceContainerHigh = c.surface2, surfaceContainerHighest = c.surface3,
            inverseSurface = c.text, inverseOnSurface = c.bg, outline = c.lineStrong, outlineVariant = c.line, error = c.danger, onError = c.onDanger, errorContainer = c.surface2, onErrorContainer = c.danger, scrim = c.scrim.copy(alpha = 1f),
        ),
        shapes = Shapes(Shape.xs, Shape.s, Shape.m, Shape.l, Shape.xl),
        typography = Typography(Type.display, Type.display, Type.callName, Type.headline, Type.headline, Type.wordmark, Type.title, Type.titleSmall, Type.label, Type.body, Type.bodySmall, Type.caption, Type.label, Type.labelSmall, Type.labelSmall),
    ) {
        CompositionLocalProvider(
            LocalPalette provides c, LocalStill provides still, LocalContentColor provides c.text, LocalTextStyle provides Type.body,
            LocalDensity provides Density(d.density, d.fontScale * textScale), content = content,
        )
    }
}

internal val Wide = 0.08.em // section labels, Latin only
