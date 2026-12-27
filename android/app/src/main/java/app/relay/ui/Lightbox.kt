package app.relay.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp as mix
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// "Held to the light": a photo, a film or a page is lifted out of the chat and held up on its thread. Its surroundings take a
// quiet light from its own colours; the other pictures of the chat hang on a thread below it, the present one tied as the knot.
// Let go, in any direction, it falls back into the place it came from.

// ---- the light of a picture

/** The two colours a picture gives its surroundings, measured once, off the main thread. */
@Immutable
data class Glow(val top: Color, val low: Color) {
    companion object {
        private val shelf = android.util.LruCache<Any, Glow>(160)
        fun known(key: Any): Glow? = shelf.get(key)
        fun keep(key: Any, g: Glow) { shelf.put(key, g) }

        /** The average colour of the upper and the lower half of [b]. Cheap: [b] is shrunk to 12 x 12 first. */
        fun of(b: Bitmap): Glow? = runCatching {
            val s = Bitmap.createScaledBitmap(if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b, 12, 12, true)
            fun mean(from: Int, to: Int): Color {
                var r = 0f; var g = 0f; var u = 0f; var n = 0
                for (y in from until to) for (x in 0 until 12) { val p = s.getPixel(x, y); r += (p shr 16 and 255); g += (p shr 8 and 255); u += (p and 255); n++ }
                return Color(r / n / 255f, g / n / 255f, u / n / 255f)
            }
            Glow(mean(0, 6), mean(6, 12))
        }.getOrNull()

        /** For a little stored picture (the bytes a message carries). */
        fun of(bytes: ByteArray?): Glow? = decode(bytes)?.let(::of)
    }
}

/** A colour of the picture made quiet: deep and low for a dark room, a faint tint of paper for a light one. */
internal fun quiet(c: Color, dark: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), hsv)
    val s = minOf(hsv[1], 0.6f)
    val v = hsv[2]
    return if (dark) Color.hsv(hsv[0], s * 0.8f, 0.07f + 0.15f * v) else Color.hsv(hsv[0], s * 0.16f, 0.935f + 0.04f * v)
}

/** True where the room around a picture is dark (the night look, and every film). Words and signs take the matching colour. */
val LocalDarkRoom = staticCompositionLocalOf { true }

private val NIGHT_INK = Color(0xFFF1EEE7)
private val ROOM = Color(0xFF0D0C0B)

// ---- one picture in the light box

/**
 * What the light box knows about the picture in front, and what a picture can ask of it: show or hide what is around it,
 * be pulled away, hide everything around it (a film on the whole screen, or in a small window).
 */
@Stable
class Frame internal constructor(private val close: () -> Unit, private val enough: Float) {
    var bars by mutableStateOf(true)
    var immersed by mutableStateOf(false)
    /** How far the finger has pulled the picture away from its place. */
    var pull by mutableStateOf(Offset.Zero)
        private set
    internal var height = 1f
    /** 0 in its place, 1 a full screen away. */
    val pulled: Float get() = (pull.getDistance() / height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    /** Keys for the picture in front (a film takes the arrows); false: the light box handles the key. */
    var keys: ((KeyEvent) -> Boolean)? = null
    /** Height in pixels of what the light box shows below the picture (words, the thread), so a film's controls sit above it. */
    var below by mutableStateOf(0)
    /** How much of the screen the bar takes at the top, and the thread at the bottom, in pixels; words between them are not counted, or a picture would change its size from one to the next. */
    internal var above by mutableFloatStateOf(0f)
    internal var under by mutableFloatStateOf(0f)
    /** Whether the bar and the thread are asked for; they stay in place for a picture that is being pulled away. */
    internal val barred get() = bars && !immersed
    /** How far the picture has come out of its bubble, 0 to 1: only there it takes its place between the bars. */
    internal var arrival: androidx.compose.runtime.State<Float>? = null
    private var back: Job? = null

    fun tap() { bars = !bars }
    fun drag(by: Offset) { back?.cancel(); pull += by }

    /** The finger let go: far or fast enough and the picture goes back into the chat from where it is now; otherwise it returns. */
    suspend fun letGo(v: Velocity, still: Boolean) {
        val fast = hypot(v.x, v.y) > enough && (v.x * pull.x + v.y * pull.y) > 0
        if (pull.getDistance() > height * 0.12f || fast) { close(); return }
        if (still) { pull = Offset.Zero; return }
        animate(Offset.VectorConverter, pull, Offset.Zero, animationSpec = spring(0.78f, 520f)) { o, _ -> pull = o }
    }
}

/** A page of a screen or of a book, no photo: much taller than wide, and as tall as the [box] or taller. */
internal fun tallPage(box: Size, aspect: Float) = aspect > 0f && box.height > 0f && aspect <= minOf(0.6f, box.width / box.height * 1.02f)

/**
 * A page that is as tall as the screen or taller begins below the bar and ends above the thread, as long as they are shown: how much smaller it is then, and how far
 * its middle moves. Any other picture leaves room there by itself. Lying down a phone has too little height for that: the page stays large, and a touch takes the bars away.
 */
internal fun between(box: Size, aspect: Float, above: Float, under: Float): Pair<Float, Float> {
    val room = box.height - above - under
    if (!tallPage(box, aspect) || room < box.height * 0.6f) return 1f to 0f
    return minOf(room / box.height, box.width / (box.height * aspect)) to (above - under) / 2
}

/**
 * The light box: [count] pictures (or pages) side by side, starting at [start]. Swiping goes to the next one with depth: the one
 * that leaves sinks back, the next one comes over it. [film]: a video, for which the room goes dark. [glow] gives the light of a
 * picture; [thumb] draws the small picture for the thread at the bottom (none: no thread, as for a picture that opens once).
 * [day]: the day of a picture; each new day has a knot of its own on the thread, and while one goes along it the day in front is said.
 * [from] is the picture in its bubble, which it comes from and goes back to: its file, and its width by its height.
 */
@Composable
fun Lightbox(
    count: Int, start: Int, key: (Int) -> Any, onClose: () -> Unit,
    film: (Int) -> Boolean = { false },
    glow: suspend (Int) -> Glow? = { null },
    head: @Composable ColumnScope.(Int) -> Unit,
    tools: @Composable RowScope.(Int) -> Unit = {},
    foot: @Composable ColumnScope.(Int) -> Unit = {},
    thumb: (@Composable (Int) -> Unit)? = null,
    what: String = "Pictures",
    day: ((Int) -> String?)? = null,
    from: (Int) -> Pair<Long, Float>? = { null },
    onPage: (Int) -> Unit = {},
    pager: PagerState = rememberPagerState(start.coerceIn(0, (count - 1).coerceAtLeast(0))) { count },
    page: @Composable Frame.(Int, Boolean) -> Unit,
) {
    val still = Ui.still
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val close by rememberUpdatedState(onClose)
    val frame = remember { Frame({ close() }, with(density) { 1400.dp.toPx() }) }
    val now = pager.currentPage.coerceIn(0, (count - 1).coerceAtLeast(0))
    LaunchedEffect(now) { onPage(now) }

    // The light of the picture in front, mixed into the room once per picture.
    val night = Ui.c.dark
    val dark = night || film(now)
    var light by remember { mutableStateOf<Glow?>(null) }
    LaunchedEffect(now, count) { light = Glow.known(key(now)) ?: withContext(Dispatchers.Default) { runCatching { glow(now) }.getOrNull() }?.also { Glow.keep(key(now), it) } }
    val base = if (dark) ROOM else Ui.c.bg
    val spec = if (still) tween<Color>(0) else tween(Film.LIFT)
    val top by animateColorAsState(light?.let { quiet(it.top, dark) } ?: base, spec, label = "top")
    val low by animateColorAsState(light?.let { quiet(it.low, dark) } ?: base, spec, label = "low")
    val ink = if (dark) NIGHT_INK else Ui.c.text
    LightBars(dark)

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun go(by: Int) { val to = (pager.currentPage + by).coerceIn(0, count - 1); scope.launch { if (still) pager.scrollToPage(to) else pager.animateScrollToPage(to) } }
    val shown = frame.bars && !frame.immersed && frame.pull == Offset.Zero
    val there = rememberArrival()
    frame.arrival = there
    val edge = with(density) { VEIL.toPx() }
    // The thread has the same height for every picture, with the edge of the screen below it.
    val hem = WindowInsets.safeDrawing.getBottom(density); frame.under = if (thumb != null && count > 1) with(density) { (STRIP + VEIL).toPx() } + hem else 0f

    CompositionLocalProvider(LocalDarkRoom provides dark, LocalContentColor provides ink) {
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { frame.height = it.height.toFloat() }
                .drawGround(top, low, dark) { 1f - (frame.pulled * 1.6f).coerceIn(0f, 1f) }
                .focusRequester(focus).focusable()
                .onKeyEvent { e ->
                    if (frame.keys?.invoke(e) == true) return@onKeyEvent true
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionRight, Key.PageDown -> { go(1); true }
                        Key.DirectionLeft, Key.PageUp -> { go(-1); true }
                        Key.Escape -> { close(); true }
                        else -> false
                    }
                }
                .semantics {
                    customActions = listOfNotNull(
                        CustomAccessibilityAction("Next") { go(1); true }.takeIf { now < count - 1 },
                        CustomAccessibilityAction("Previous") { go(-1); true }.takeIf { now > 0 },
                        CustomAccessibilityAction(if (frame.bars) "Hide what is around it" else "Show what is around it") { frame.tap(); true },
                    )
                },
        ) {
            HorizontalPager(
                pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { key(it) },
                userScrollEnabled = frame.pull == Offset.Zero && !frame.immersed,
            ) { i ->
                Box(Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                    if (still) return@graphicsLayer
                    // Depth: the page on the left of the present place sinks back while the next one slides over it.
                    val d = i - (pager.currentPage + pager.currentPageOffsetFraction)
                    if (d < 0f) {
                        val k = (-d).coerceIn(0f, 1f)
                        translationX = k * size.width * 0.8f
                        scaleX = 1f - 0.1f * k; scaleY = scaleX
                        alpha = 1f - 0.75f * k
                    }
                }) {
                    val mine = i == pager.currentPage
                    Box(
                        Modifier.fillMaxSize()
                            .offset { if (mine) IntOffset(frame.pull.x.roundToInt(), frame.pull.y.roundToInt()) else IntOffset.Zero }
                            .layout { m, c ->
                                // A picture pulled away gets smaller as it goes, so that it fits back into its bubble.
                                val k = if (mine && c.hasBoundedWidth && c.hasBoundedHeight) 1f - 0.32f * frame.pulled else 1f
                                if (k >= 0.999f) { val p = m.measure(c); return@layout layout(p.width, p.height) { p.place(0, 0) } }
                                val w = (c.maxWidth * k).roundToInt(); val h = (c.maxHeight * k).roundToInt()
                                val p = m.measure(Constraints.fixed(w, h))
                                layout(c.maxWidth, c.maxHeight) { p.place((c.maxWidth - w) / 2, (c.maxHeight - h) / 2) }
                            }
                            .then(if (still || !mine) Modifier else from(i).let { Modifier.growsOut(it?.first, it?.second ?: 0f, frame, there) }),
                    ) { frame.page(i, mine && pager.settledPage == i) }
                }
            }

            Fade(shown, Modifier.align(Alignment.TopCenter)) {
                Row(
                    // A ground of its own, as deep as the words and signs are: whatever lies below is not seen through it. Only its last edge is a veil.
                    Modifier.fillMaxWidth().onSizeChanged { frame.above = it.height.toFloat() }
                        .drawBehind { drawRect(Brush.verticalGradient(listOf(top, top.copy(alpha = 0f)), size.height - edge, size.height)) }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = VEIL),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBtn(app.relay.R.drawable.ic_arrow_back, "Back", tint = ink) { close() }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) { head(now) }
                    tools(now)
                }
            }
            Fade(shown, Modifier.align(Alignment.BottomCenter)) {
                Column(
                    Modifier.fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(listOf(low.copy(alpha = 0f), low), 0f, edge)) }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(top = VEIL)
                        .onSizeChanged { frame.below = it.height },
                ) {
                    foot(now)
                    if (thumb != null && count > 1) Strip(pager, count, thumb, what, ink, day)
                }
            }
        }
    }
}

/** How long the bars take to come or go, in milliseconds. */
private const val BARS = 160
/** Where the ground of the bars ends: over so much it goes from nothing to whole. */
private val VEIL = 12.dp
/** The height of the thread with the small pictures. */
private val STRIP = 80.dp

@Composable
private fun Fade(on: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val t = if (Ui.still) 0 else BARS
    AnimatedVisibility(on, modifier, enter = fadeIn(tween(t)), exit = fadeOut(tween(t))) { content() }
}

/** The room: the picture's two colours from top to bottom, a soft shade in the corners when it is dark. Drawn only. */
private fun Modifier.drawGround(top: Color, low: Color, dark: Boolean, alpha: () -> Float) = drawBehind {
    val a = alpha()
    if (a <= 0.003f) return@drawBehind
    drawRect(Brush.verticalGradient(listOf(top, lerp(top, low, 0.5f), low)), alpha = a)
    if (dark) drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), center, size.maxDimension * 0.75f), alpha = a)
}

/** The thread at the bottom: the small pictures hang from it, the one in front is the knot. Dragging along it goes through them. */
@Composable
private fun Strip(pager: PagerState, count: Int, thumb: @Composable (Int) -> Unit, what: String, ink: Color, day: ((Int) -> String?)?) {
    val scope = rememberCoroutineScope()
    val still = Ui.still
    val haptic = haptics()
    val dye = Ui.dye.solid
    val pitch = 45.dp
    val now = pager.currentPage
    var held by remember { mutableStateOf(false) }; var told by remember { mutableStateOf(false) }
    LaunchedEffect(held, pager.isScrollInProgress) { if (held || pager.isScrollInProgress) told = true else if (told) { kotlinx.coroutines.delay(900); told = false } }
    val seen = animateFloatAsState(if (told) 1f else 0f, if (still) snap() else tween(160), label = "day")
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(STRIP)
            .pointerInput(count) {
                detectTapGestures { o ->
                    val pos = pager.currentPage + pager.currentPageOffsetFraction
                    val i = (pos + (o.x - size.width / 2f) / pitch.toPx()).roundToInt().coerceIn(0, count - 1)
                    scope.launch { if (still) pager.scrollToPage(i) else pager.animateScrollToPage(i) }
                }
            }
            .pointerInput(count) {
                var from = 0; var moved = 0f; var at = 0
                detectHorizontalDragGestures(onDragStart = { from = pager.currentPage; moved = 0f; at = from; held = true }, onDragEnd = { held = false }, onDragCancel = { held = false }) { c, dx ->
                    c.consume(); moved += dx
                    val to = (from - moved / pitch.toPx()).roundToInt().coerceIn(0, count - 1)
                    if (to != at) { at = to; haptic.play(Tap.PICK); scope.launch { pager.scrollToPage(to) } }
                }
            }
            .semantics {
                contentDescription = what
                stateDescription = "${now + 1} of $count"
                progressBarRangeInfo = ProgressBarRangeInfo(now.toFloat(), 0f..(count - 1).coerceAtLeast(1).toFloat(), (count - 2).coerceAtLeast(0))
                setProgress("Go to") { v -> scope.launch { pager.scrollToPage(v.roundToInt().coerceIn(0, count - 1)) }; true }
            },
    ) {
        val mid = constraints.maxWidth / 2f
        val half = (maxWidth / pitch / 2).toInt() + 2
        val some = maxOf(0, now - half)..minOf(count - 1, now + half)
        val days = remember(day, some) { if (day == null) emptyMap() else (maxOf(0, some.first - 1)..some.last).associateWith { day(it) } }
        fun begins(i: Int) = day != null && days[i] != null && (i == 0 || days[i] != days[i - 1])
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val pos = pager.currentPage + pager.currentPageOffsetFraction
            val y = 14.dp.toPx(); val p = pitch.toPx()
            thread(Offset(0f, y), Offset(size.width, y), ink.copy(alpha = 0.45f), 1.4.dp.toPx())
            for (i in maxOf(0, now - half)..minOf(count - 1, now + half)) {
                val x = mid + (i - pos) * p
                drawLine(ink.copy(alpha = 0.45f), Offset(x, y), Offset(x, y + 10.dp.toPx()), 1.dp.toPx(), StrokeCap.Round)
                if (begins(i)) drawCircle(ink, 3.6.dp.toPx(), Offset(x, y)) // here a day begins
            }
            knot(Offset(mid, y), dye, Color.Transparent, 5.dp.toPx(), ring = 0f)
        }
        for (i in maxOf(0, now - half)..minOf(count - 1, now + half)) Box(
            Modifier.offset { IntOffset((mid + (i - (pager.currentPage + pager.currentPageOffsetFraction)) * pitch.toPx() - 17.dp.toPx()).roundToInt(), 24.dp.roundToPx()) }
                .size(34.dp)
                .graphicsLayer {
                    val k = 1f - abs(i - (pager.currentPage + pager.currentPageOffsetFraction)).coerceIn(0f, 1f)
                    scaleX = 1f + 10f / 34f * k; scaleY = scaleX; transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = 0.72f + 0.28f * k
                }
                .clip(Shape.xs).clearAndSetSemantics { },
        ) { thumb(i) }
        // The day of the one in front stands over its knot, on a ground of its own, and never beyond an edge.
        val said = days[now]
        if (said != null && (told || seen.value > 0f)) {
            var first = now; while (first > some.first && days[first - 1] == said) first--
            Say(said, Type.label, Modifier.layout { m, k ->
                val e = 8.dp.roundToPx(); val x = m.measure(Constraints(maxWidth = (k.maxWidth - 2 * e).coerceAtLeast(1)))
                val knot = mid + (first - (pager.currentPage + pager.currentPageOffsetFraction)) * pitch.toPx()
                layout(0, 0) { x.place((knot - x.width / 2f).roundToInt().coerceIn(e, maxOf(e, k.maxWidth - e - x.width)), 5.dp.roundToPx() - x.height) }
            }.graphicsLayer { alpha = seen.value }.clearAndSetSemantics { }.clip(Shape.s).background(ink).padding(horizontal = 11.dp, vertical = 5.dp), if (ink.luminance() > 0.5f) Color.Black else Color.White, 1)
        }
    }
}

// ---- a picture that can be looked at closely

/** How close a picture is looked at. The place is kept as shares of the screen, so turning the phone keeps it. */
@Stable
class Zoom(scale: Float = 1f, fx: Float = 0f, fy: Float = 0f) {
    var scale by mutableFloatStateOf(scale)
        private set
    private var fx by mutableFloatStateOf(fx)
    private var fy by mutableFloatStateOf(fy)
    /** The space the picture is shown in. */
    var box by mutableStateOf(Size.Zero)
        private set
    /** Width by height of the picture; 0 while it is not known. */
    var aspect by mutableFloatStateOf(0f)
    internal var job: Job? = null
    /** The light box around it; its bars take room from a tall page. */
    internal var frame: Frame? = null
    /** 1 while the bars are shown, 0 when they are gone. */
    var seat by mutableFloatStateOf(1f)
        private set
    private val above get() = frame?.above ?: 0f
    private val under get() = frame?.under ?: 0f
    /** How much smaller the whole picture is between the bars, and how far its middle moves, with [t] of the way gone. */
    internal fun shrink(t: Float = seat) = mix(1f, between(box, aspect, above, under).first, t)
    internal fun shift(t: Float = seat) = between(box, aspect, above, under).second * t
    /** Where the middle of the whole picture lies. */
    val mid: Offset get() = box.center + Offset(0f, shift())

    val zoomed get() = scale > 1.02f
    val pan: Offset get() = Offset(fx * box.width, fy * box.height)
    private fun place(p: Offset) { fx = if (box.width > 0) p.x / box.width else 0f; fy = if (box.height > 0) p.y / box.height else 0f }

    private fun whole(): Size {
        val s = box; val a = aspect
        if (a <= 0f || s.width <= 0f || s.height <= 0f) return s
        return if (a > s.width / s.height) Size(s.width, s.width / a) else Size(s.height * a, s.height)
    }
    /** The picture as it is shown when nobody looks closer. */
    fun fit(): Size = whole() * shrink()

    /** How far the picture may move at [s] before an edge comes into the screen: each way alike to the sides, but up and down only until its edge comes out from under a bar. */
    fun reach(s: Float = scale): Rect {
        val f = fit() * s; val x = max(0f, (f.width - box.width) / 2); val c = mid.y
        return Rect(-x, minOf(0f, box.height - under * seat - (c + f.height / 2)), x, max(0f, above * seat - (c - f.height / 2)))
    }
    private fun held(p: Offset, s: Float): Offset { val r = reach(s); return Offset(p.x.coerceIn(r.left, r.right), p.y.coerceIn(r.top, r.bottom)) }
    /** As close as one can look: so close, too, that a very long or very wide picture fills the screen across. */
    private val most: Float get() = max(MAX, fill())
    private fun fill(): Float { val f = fit(); return if (f.width > 0 && f.height > 0) max(box.width / f.width, box.height / f.height) else 1f }

    /** The screen changed size (the phone turned): the same part of the picture stays in the middle, as close as before. */
    fun resize(s: Size) { if (s == box) return; box = s; place(held(pan, scale)) }

    /** Where a point of the screen lies on the picture, as shares of the fitted picture, -0.5 to 0.5 from its middle. */
    fun onPicture(at: Offset): Offset { val f = fit(); val q = (at - mid - pan) / scale; return Offset(q.x / f.width.coerceAtLeast(1f), q.y / f.height.coerceAtLeast(1f)) }

    /** Two fingers moved: the point between them stays under them. The edges give softly when pushed further. */
    fun move(centroid: Offset, by: Offset, factor: Float) {
        val s0 = scale
        val s1 = (s0 * factor).coerceIn(MIN * 0.8f, most * 1.25f)
        val k = s1 / s0
        val c = centroid - mid
        val p = (pan - c) * k + c
        val r = reach(s1)
        fun soft(v: Float, d: Float, low: Float, high: Float): Float { val q = v + d; return if (q > high && q > v || q < low && q < v) v + d * 0.3f else q }
        scale = s1
        place(Offset(soft(p.x, by.x, r.left, r.right), soft(p.y, by.y, r.top, r.bottom)))
    }

    /** True when moving by [dx] would only push the picture against its side: then the finger turns the page instead. */
    fun stuck(dx: Float): Boolean { val r = reach(); return dx < 0 && pan.x <= r.left + 0.5f || dx > 0 && pan.x >= r.right - 0.5f }

    /** Two taps: close in on that very point, or back to the whole picture. A page taller than the screen comes to the width of the screen, so that its lines can be read from end to end. */
    suspend fun toggle(at: Offset, still: Boolean) {
        if (zoomed) return to(1f, Offset.Zero, still)
        val fill = fill()
        val s1 = if (tallPage(box, aspect) && fill > 1.15f) fill else max(2.5f, fill)
        val c = at - mid
        to(s1, held(c - (c - pan) * (s1 / scale), s1), still)
    }

    suspend fun to(s1: Float, p1: Offset, still: Boolean) {
        val s0 = scale; val p0 = pan
        if (still) { scale = s1; place(p1); return }
        animate(0f, 1f, animationSpec = spring(0.9f, 420f)) { t, _ -> scale = mix(s0, s1, t); place(Offset(mix(p0.x, p1.x, t), mix(p0.y, p1.y, t))) }
    }

    /** The bars come or go. A whole page takes the room they had; one that is looked at closely stays as it is, and only its edges are let go or caught. */
    internal suspend fun bars(on: Boolean, still: Boolean) {
        val t1 = if (on) 1f else 0f
        if (t1 == seat) return
        if (!zoomed) { if (still) seat = t1 else animate(seat, t1, animationSpec = tween(BARS)) { v, _ -> seat = v }; return }
        val k = shrink() / shrink(t1); val m = mid; val s1 = scale * k; val p = pan
        seat = t1; scale = s1; place(p + m - mid)
        if (s1 <= 1.02f) to(1f, Offset.Zero, still) else to(s1, held(pan, s1), still)
    }

    /** The fingers let go: an overstretched picture comes back, a moving one glides on and comes to rest softly at its edge. */
    suspend fun settle(v: Velocity, d: androidx.compose.ui.unit.Density, still: Boolean) {
        val s1 = scale.coerceIn(MIN, most)
        if (s1 != scale || !zoomed) return to(s1, if (s1 <= 1.01f) Offset.Zero else held(pan, s1), still)
        val decay = splineBasedDecay<Float>(d)
        val goal = held(Offset(decay.calculateTargetValue(pan.x, v.x), decay.calculateTargetValue(pan.y, v.y)), scale)
        val here = pan
        if (still) { place(held(here, scale)); return }
        if (goal == here) return
        animate(Offset.VectorConverter, here, goal, Offset(v.x, v.y), spring(1f, 90f)) { o, _ -> place(held(o, scale)) }
    }

    companion object {
        const val MIN = 1f
        const val MAX = 6f
        val saver = listSaver<Zoom, Float>({ listOf(it.scale, it.fx, it.fy) }, { Zoom(it[0], it[1], it[2]) })
    }
}

@Composable fun rememberZoom(key: Any) = rememberSaveable(key, saver = Zoom.saver) { Zoom() }

/**
 * A picture to look at closely: two fingers to come close (the point between them stays under them), two taps to come close
 * exactly where the finger was, a push that glides on and stops softly at the edge, and pulled away when it is whole on screen.
 * [load] makes the picture at a given longest side in pixels; it is asked again, sharper, when one looks closely.
 */
@Composable
fun Photo(
    key: Any, load: suspend (Int) -> Bitmap?, frame: Frame?, label: String = "Photo", small: ImageBitmap? = null,
    onGlow: (Glow) -> Unit = {}, zoom: Zoom = rememberZoom(key), damaged: String = DAMAGED,
    /** Draws the picture itself where it moves; what [load] makes only says how large it is. */ live: (@Composable (Modifier) -> Unit)? = null,
    /** The page around it has left the room for the bars already. */ placed: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val still = Ui.still
    val f by rememberUpdatedState(frame)
    zoom.frame = frame.takeUnless { placed }
    if (zoom.aspect == 0f && small != null && small.height > 0) zoom.aspect = small.width.toFloat() / small.height // its tiny copy tells the shape before the picture is read
    val barred = zoom.frame?.barred ?: true
    LaunchedEffect(zoom, barred) { zoom.bars(barred, still) }
    var side by remember(key) { mutableStateOf(0) }
    var bad by remember(key) { mutableStateOf(false) }
    val sharp = zoom.scale > 1.8f
    val want = if (sharp) (side * 5 / 2).coerceAtMost(4096) else side
    var shown by remember(key) { mutableStateOf<Painter?>(null) }
    val first = remember(small) { small?.let { BitmapPainter(it) } }
    LaunchedEffect(key, want) {
        if (want <= 0) return@LaunchedEffect
        val (b, look) = withContext(Dispatchers.IO) { runCatching { load(want)?.let { it to painted(it) } }.getOrNull() } ?: (null to null)
        if (b == null) { if (shown == null) bad = true; return@LaunchedEffect }
        if (b.width > 0 && b.height > 0) zoom.aspect = b.width.toFloat() / b.height
        shown = look
        if (Glow.known(key) == null) withContext(Dispatchers.Default) { Glow.of(b) }?.let { Glow.keep(key, it); onGlow(it) }
    }
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { s -> if (f?.pull == Offset.Zero || f == null) { zoom.resize(Size(s.width.toFloat(), s.height.toFloat())); side = (max(s.width, s.height) / 256 + 1) * 256 } }
            .semantics {
                contentDescription = label
                if (zoom.zoomed) stateDescription = "Close up, ${(zoom.scale * 100).roundToInt()} %"
                customActions = listOf(
                    CustomAccessibilityAction(if (zoom.zoomed) "Show the whole picture" else "Look closer") { scope.launch { zoom.toggle(zoom.mid + zoom.pan, still) }; true },
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { p -> zoom.job?.cancel(); zoom.job = scope.launch { zoom.toggle(p, still) } }, onTap = { f?.tap() })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    zoom.job?.cancel()
                    val speed = VelocityTracker()
                    var mode = 0 // 0 not yet known, 1 looking closely, 2 pulled away, 3 left to the page turner
                    var slop = Offset.Zero
                    do {
                        val ev = awaitPointerEvent()
                        val fingers = ev.changes.count { it.pressed }
                        ev.changes.firstOrNull { it.pressed }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                        val k = ev.calculateZoom(); val d = ev.calculatePan()
                        if (mode == 0) {
                            if (fingers > 1 || zoom.zoomed) mode = 1
                            else { slop += d; if (slop.getDistance() > viewConfiguration.touchSlop) mode = if (abs(slop.y) > abs(slop.x) && f != null) 2 else 3 }
                        }
                        when (mode) {
                            1 -> {
                                if (fingers == 1 && !zoom.zoomed) mode = 3
                                else if (fingers == 1 && abs(d.x) > abs(d.y) && zoom.stuck(d.x)) mode = 3
                                else {
                                    val c = ev.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: zoom.mid
                                    zoom.move(c, d, k)
                                    ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                            2 -> { if (fingers == 1) f?.drag(d); ev.changes.forEach { if (it.positionChanged()) it.consume() } }
                        }
                    } while (ev.changes.any { it.pressed })
                    val v = runCatching { speed.calculateVelocity() }.getOrDefault(Velocity.Zero)
                    when (mode) {
                        1, 3 -> if (zoom.zoomed || zoom.scale < 1f) zoom.job = scope.launch { zoom.settle(v, this@pointerInput, still) }
                        2 -> f?.let { fr -> scope.launch { fr.letGo(v, still) } }
                    }
                }
            },
        Alignment.Center,
    ) {
        val b = shown ?: first
        val close = Modifier.fillMaxSize().graphicsLayer {
            val t = zoom.seat * (f?.arrival?.value ?: 1f); val s = zoom.scale * zoom.shrink(t); val k = if (zoom.box.height > 0) size.height / zoom.box.height else 1f // smaller while it is pulled away
            scaleX = s; scaleY = s; translationX = zoom.pan.x; translationY = zoom.pan.y + zoom.shift(t) * k
        }
        if (live != null && shown != null) live(close) else if (b != null) Image(b, null, close, contentScale = ContentScale.Fit)
        if (bad) Trouble(damaged)
        else if (shown == null) Spinner(40.dp, LocalContentColor.current)
    }
}

const val DAMAGED = "This picture is damaged and cannot be shown."

/** A short word in the middle of the room, on a quiet card, with what can be done about it. */
@Composable
fun Trouble(text: String, action: String? = null, above: @Composable () -> Unit = {}, onAction: () -> Unit = {}) {
    val dark = LocalDarkRoom.current
    Column(
        Modifier.padding(32.dp).clip(Shape.m).background(if (dark) Color.Black.copy(alpha = 0.55f) else Ui.c.surface.copy(alpha = 0.92f)).padding(20.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        above()
        Say(text, Type.body, color = LocalContentColor.current, align = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) Button(action, kind = Btn.OUTLINE, small = true, onClick = onAction)
    }
}

/** The signs of the window this page lies in, where it is not the one of the app: see [Over]. */
internal val LocalSigns = staticCompositionLocalOf<Signs?> { null }

/** White or dark signs on the system bars, as the room needs. */
@Composable
internal fun LightBars(dark: Boolean = true, bottom: Boolean = true) {
    val signs = LocalSigns.current ?: LocalHost.current?.signs ?: return
    androidx.compose.runtime.DisposableEffect(signs, dark, bottom) { val mine = Signs.Wish(dark, bottom); signs.pages += mine; onDispose { signs.pages -= mine } }
}

/** What stands behind the clock decides its colour: the line of a call over every page first, then the page that came last, then the theme. */
internal class Signs {
    class Wish(val dark: Boolean, val bottom: Boolean)
    /** A page whose content scrolls away under the lower edge, and the colour it lies on. */
    class Foot(val ground: Color)
    val pages = androidx.compose.runtime.mutableStateListOf<Wish>()
    val feet = androidx.compose.runtime.mutableStateListOf<Foot>()
    var line by mutableStateOf<Boolean?>(null)
}

/** Android's own three buttons stand in the middle of what scrolls away under them. There the page's own colour lies between: the words end at its edge. Not over the line for the finger, which nobody has to read. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ButtonGround(signs: Signs) {
    val ground = signs.feet.lastOrNull()?.ground ?: return
    val here = androidx.compose.ui.platform.LocalDensity.current; val bar = WindowInsets.navigationBars.getBottom(here)
    val high = if (android.os.Build.VERSION.SDK_INT < 29) bar else minOf(bar, WindowInsets.tappableElement.getBottom(here)) // older phones know no other bar than the one with buttons
    if (high > 0) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(with(here) { high.toDp() }).background(ground))
}

@Composable
internal fun Signed(host: app.relay.MainActivity) {
    val night = Ui.c.dark
    val top = host.signs.line ?: host.signs.pages.lastOrNull()?.dark ?: night
    val low = host.signs.pages.lastOrNull { it.bottom }?.dark ?: night
    androidx.compose.runtime.DisposableEffect(top, low, night) {
        val c = androidx.core.view.WindowCompat.getInsetsController(host.window, host.window.decorView)
        c.isAppearanceLightStatusBars = !top; c.isAppearanceLightNavigationBars = !low
        onDispose { }
    }
}
