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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

// "Loom": every value comes from docs/design/v2. Screens use these names, never raw colours.

/** A colour that belongs to a person or a chat. [tint] is their bubble, [ground] the page, [cloth] a whole screen. */
@Immutable
class Dye(val name: String, val solid: Color, val onSolid: Color, val tint: Color, val ground: Color, val cloth: Color, val onCloth: Color)

/** The cards of Shades: a whole face in each of these, and the figure on it. [table]: the quiet cloth they lie on, so that they are the brightest thing there. */
@Immutable
class CardDye(
    val red: Color, val yellow: Color, val green: Color, val blue: Color, val black: Color, val on: Color, val onYellow: Color, val edge: Color, val back: Color,
    val table: Color, val onTable: Color,
)

@Immutable
class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color, val line: Color, val lineStrong: Color,
    val text: Color, val text2: Color, val text3: Color, val ink: Color, val onInk: Color, val bubbleOut: Color, val onBubbleOut: Color, val bubbleOutMeta: Color,
    val danger: Color, val onDanger: Color, val success: Color, val warn: Color, val scrim: Color, val vault: Color, val dyes: List<Dye>, val cards: CardDye,
) {
    val onSuccess get() = if (dark) bg else Color.White
    /** The same, with one's own words dark on light as everybody's: for notes, where nobody else writes. */
    fun paper() = Palette(dark, bg, surface, surface2, surface3, line, lineStrong, text, text2, text3, ink, onInk, surface, text, text2, danger, onDanger, success, warn, scrim, vault, dyes, cards)
    /** The four seats of a game: always shown with a shape as well. */
    val players = listOf(dyes[5].solid, dyes[1].solid, dyes[2].solid, dyes[7].solid)
}

/** The same night on screens that switch black pixels off. */
private val Black = Night.run {
    Palette(true, Color.Black, Color(0xFF141312), Color(0xFF1B1A18), surface3, line, lineStrong, text, text2, text3, ink, Color.Black, bubbleOut, onBubbleOut, bubbleOutMeta, danger, onDanger, success, warn, scrim, Color.Black,
        dyes.map { Dye(it.name, it.solid, it.onSolid, it.tint, Color.Black, it.cloth, it.onCloth) }, cards)
}

@OptIn(ExperimentalTextApi::class)
private fun family(weight: Int, width: Float) = FontFamily(Font(R.font.anek_tamil, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width))))

private fun style(size: Int, line: Int, weight: Int, width: Float = 100f, spacing: TextUnit = 0.sp, tabular: Boolean = false) = TextStyle(
    fontFamily = family(weight, width), fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing,
    fontFeatureSettings = if (tabular) "tnum" else null, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

object Type {
    /** Wide letters are for normal sizes only: with large text they would push words off the screen. */
    var tight by mutableStateOf(false)
        internal set

    private class Two(val wide: TextStyle, val narrow: TextStyle)
    private fun two(size: Int, line: Int, weight: Int, width: Float, spacing: TextUnit = 0.sp, tabular: Boolean = false, small: Int = size) =
        Two(style(size, line, weight, width, spacing, tabular), style(small, line * small / size, weight, 100f, 0.sp, tabular))

    private val welcome2 = two(50, 52, 640, 125f, (-1.2).sp, small = 40)
    private val callName2 = two(48, 52, 620, 125f, (-1).sp, small = 38)
    private val display2 = two(40, 44, 620, 122f, (-0.5).sp, small = 34)
    private val tab2 = two(30, 34, 600, 118f, (-0.25).sp)
    private val headline2 = two(28, 34, 600, 112f, (-0.25).sp)
    private val title2 = two(21, 27, 600, 108f)
    private val numeral2 = two(76, 80, 300, 125f, (-1).sp, true, small = 52)
    private val number2 = two(40, 46, 620, 112f, tabular = true)
    private val day2 = two(28, 32, 600, 118f, tabular = true)
    private val keypad2 = two(30, 36, 500, 112f, tabular = true)
    private fun Two.now() = if (tight) narrow else wide

    val welcome get() = welcome2.now()
    val callName get() = callName2.now()
    val display get() = display2.now()
    val tab get() = tab2.now()
    val headline get() = headline2.now()
    val title get() = title2.now()
    val numeral get() = numeral2.now()
    val number get() = number2.now()
    val day get() = day2.now()
    val keypad get() = keypad2.now()
    val titleSmall = style(17, 23, 600)
    val body = style(17, 25, 420)
    val bubble = style(17, 24, 420)
    val bodySmall = style(15, 21, 420)
    val label = style(15, 20, 560, spacing = 0.1.sp)
    val button = style(17, 22, 620, 104f)
    val labelSmall = style(13, 17, 600, spacing = 0.1.sp)
    val caption = style(14, 19, 460, spacing = 0.1.sp)
    val captionBold = style(14, 19, 650, spacing = 0.1.sp)
    val meta = style(12, 16, 520, 96f, 0.2.sp, tabular = true)
}

/** Tamil letters are taller: the same text size needs a taller line. Any Tamil letter makes the whole text count as Tamil. */
fun TextStyle.forText(text: CharSequence): TextStyle = if (text.none { it in '\u0B80'..'\u0BFF' }) this else copy(
    lineHeight = when (fontSize.value) { 17f -> 28.sp; 15f -> 24.sp; 14f -> 22.sp; else -> (fontSize.value * if (fontSize.value > 20) 1.4f else 1.55f).sp }, letterSpacing = 0.sp,
)

/**
 * For what a person wrote themself, alone in its field or bubble: Arabic, Hebrew and their like begin at the right and end at the left, with
 * their full stop there as well. The app's own sentences and lists run from the left on every phone, also with such a name in them.
 */
fun TextStyle.written(): TextStyle = copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content)

object Shape {
    val tie = 6.dp
    val xs = RoundedCornerShape(6.dp)
    val quote = RoundedCornerShape(12.dp)
    val s = RoundedCornerShape(12.dp)
    val m = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(18.dp)
    val fab = RoundedCornerShape(20.dp)
    val l = RoundedCornerShape(24.dp)
    val xl = RoundedCornerShape(28.dp)
    val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val full = CircleShape
}

object Motion {
    private val enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private val leave = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    fun <T> fast() = tween<T>(120, easing = FastOutSlowInEasing)
    fun <T> medium() = tween<T>(200, easing = enter)
    fun <T> exit() = tween<T>(180, easing = leave)
    fun <T> page() = tween<T>(280, easing = enter)
    fun <T> slow() = tween<T>(600, easing = enter)
    /** For things that hang and swing. */
    fun <T> tie(still: Boolean = false) = spring<T>(if (still) 1f else 0.62f, 520f)
    fun <T> soft(still: Boolean = false) = spring<T>(if (still) 1f else 0.85f, 380f)
    fun <T> sag(still: Boolean = false) = spring<T>(if (still) 1f else 0.48f, 300f)
    fun <T> snappy(still: Boolean = false) = spring<T>(if (still) 1f else 0.7f, 700f)
}

private val LocalPalette = staticCompositionLocalOf { Day }
internal fun paperOf(p: Palette) = LocalPalette provides p
private val LocalStill = staticCompositionLocalOf { false }
val LocalDye = compositionLocalOf<Dye?> { null }

/** `Ui.c.text`, `Ui.still`: what a screen asks for most often. */
object Ui {
    val c: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    /** The person wants no movement: show the end state at once. */
    val still: Boolean @Composable @ReadOnlyComposable get() = LocalStill.current
    /** The colour of the chat or person in front of you; the app's own where there is none. */
    val dye: Dye @Composable @ReadOnlyComposable get() = LocalDye.current ?: LocalPalette.current.dyes[0]
}

/** How large letters are, by the phone and the app together. A window of its own (a menu, a question, a sheet) begins again with the size of the phone alone: what is written there goes by this. Null outside the app's theme. */
internal val LocalLetters = androidx.compose.runtime.staticCompositionLocalOf<Float?> { null }

@Composable
fun AppTheme(theme: Int = Theme.SYSTEM, textScale: Float = 1f, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val c = when (theme) {
        Theme.LIGHT -> Day
        Theme.DARK -> Night
        Theme.BLACK -> Black
        else -> if (isSystemInDarkTheme()) Night else Day
    }
    val context = LocalContext.current
    val saver = saving()
    var off by remember { mutableStateOf(movementOff(context)) } // Android's own switch; it may be turned while the app waits in the background
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { off = movementOff(context) }
    val still = reduceMotion || saver || off
    val d = LocalDensity.current
    val tight = d.fontScale * textScale >= 1.3f || android.os.Build.VERSION.SDK_INT < 28 // Android 8 sets the wide letters with gaps between some of them
    if (Type.tight != tight) SideEffect { Type.tight = tight }
    val scheme = if (c.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = scheme.copy(
            primary = c.ink, onPrimary = c.onInk, primaryContainer = c.surface2, onPrimaryContainer = c.text, inversePrimary = c.onInk,
            secondary = c.text2, onSecondary = c.bg, secondaryContainer = c.surface2, onSecondaryContainer = c.text,
            tertiary = c.ink, onTertiary = c.onInk, tertiaryContainer = c.surface2, onTertiaryContainer = c.text,
            background = c.bg, onBackground = c.text, surface = c.bg, onSurface = c.text, surfaceVariant = c.surface2, onSurfaceVariant = c.text2, surfaceTint = c.surface,
            surfaceBright = c.surface, surfaceDim = c.surface2, surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface, surfaceContainerHigh = c.surface2, surfaceContainerHighest = c.surface3,
            inverseSurface = c.ink, inverseOnSurface = c.onInk, outline = c.lineStrong, outlineVariant = c.line, error = c.danger, onError = c.onDanger, errorContainer = c.surface2, onErrorContainer = c.danger, scrim = c.scrim,
        ),
        shapes = Shapes(Shape.xs, Shape.s, Shape.m, Shape.l, Shape.xl),
        typography = Typography(Type.display, Type.display, Type.callName, Type.headline, Type.headline, Type.headline, Type.title, Type.titleSmall, Type.label, Type.body, Type.bodySmall, Type.caption, Type.label, Type.labelSmall, Type.labelSmall),
    ) {
        CompositionLocalProvider(
            LocalPalette provides c, LocalStill provides still, LocalContentColor provides c.text, LocalTextStyle provides Type.body,
            LocalLetters provides d.fontScale * textScale, LocalDensity provides Density(d.density, d.fontScale * textScale), content = content,
        )
    }
}

/** Battery saver counts as "no movement": the phone asked to spend as little as it can. Follows the switch while the app is open. */
@Composable
private fun saving(): Boolean {
    val context = LocalContext.current
    val power = remember { context.getSystemService(android.os.PowerManager::class.java) }
    var on by remember { mutableStateOf(power?.isPowerSaveMode == true) }
    androidx.compose.runtime.DisposableEffect(context) {
        val r = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: android.content.Intent) { on = power?.isPowerSaveMode == true } }
        // a broadcast of the system: before Android 13 no flag, and no permission of androidx that may be missing
        val f = android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, android.content.Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(r, f)
        onDispose { runCatching { context.unregisterReceiver(r) } }
    }
    return on
}

/** Pages on black, such as the camera: night colours whatever the theme, so that nothing dark lands on dark. */
@Composable
fun OnBlack(on: Boolean = true, content: @Composable () -> Unit) {
    val c = if (on) Night else Ui.c; val dye = LocalDye.current?.let { d -> c.dyes.find { it.name == d.name } ?: d } // the thread and the cursor too: the dye of the day is too dark there
    CompositionLocalProvider(LocalPalette provides c, LocalDye provides dye, LocalContentColor provides c.text, content = content)
}

internal val Wide = 0.08.em // section labels, Latin only

/** Android's own switch for less movement, in the settings for accessibility. */
private fun movementOff(c: android.content.Context) = Global.getFloat(c.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
