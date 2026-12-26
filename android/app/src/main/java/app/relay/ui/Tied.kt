package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

// The thread that runs down the side of a chat goes on where the page tells about that chat, and in the settings: it comes out from under the
// hem of the cloth, and each card of the page is tied to it. Nothing moves by itself: it runs down once, sways with the cloth when somebody
// scrolls, and swings where somebody touched.

/** Where the thread runs, from the edge of the page. */
private val AT = 8.dp
/** The knot of a card stands this far below its upper edge: in the middle of the first row. */
private val KNOT = 28.dp
/** The rows are woven in first; then the thread takes this long to come down. */
private const val DOWN = 460
/** How long one knot takes to be tied. */
private const val TIE = 420

/** The thread of one page. */
@Stable
internal class Chain(val cloth: HeadCloth, val scroll: ScrollState, val still: Boolean, /** The page stood here before: what is on it is tied already. */ var settled: Boolean, private val scope: CoroutineScope) {
    var dye by mutableStateOf(Color.Unspecified)
    var page: LayoutCoordinates? = null
    /** How far down it has come, in pixels of the page. */
    var deep by mutableFloatStateOf(if (still || settled) Float.MAX_VALUE else 0f)
    /** The lowest knot: there it ends. */
    var last by mutableFloatStateOf(0f); private set
    private val knots = HashMap<Any, Float>()
    private val pluck = Pluck(); private var swings: Job? = null; private var touched = 0f

    fun knot(who: Any, y: Float?) { if (y == null) knots.remove(who) else if (knots.put(who, y) == y) return; last = knots.values.maxOrNull() ?: 0f }

    /** Somebody touched something [y] pixels down the page. */
    fun touch(y: Float) { if (still) return; touched = y; swings?.cancel(); swings = scope.launch { pluck.go() } }

    val calm get() = pluck.still && cloth.sway == 0f
    fun seen(y: Float, room: Float) = y > scroll.value - room && y < scroll.value + scroll.viewportSize + room

    /** How far the cloth takes along what hangs at [y]: little under the hem, more towards the free end. */
    fun sway(y: Float): Float { val s = cloth.sway; if (s == 0f) return 0f; return s * 0.13f * (0.25f + 0.75f * ((y - scroll.value) / scroll.viewportSize.coerceAtLeast(1)).coerceIn(0f, 1f)) }
    /** How far the thread itself is off its line there: the sway, and the swing after a touch, which dies away up and down. */
    fun off(y: Float, dp: Float): Float = sway(y) + if (pluck.still) 0f else 4.5f * dp * pluck.at(0.5f, 0f) * exp(-abs(y - touched) / (150f * dp))

    fun draw(s: DrawScope) { with(s) {
        val end = minOf(deep, last); if (end <= 0f || dye == Color.Unspecified) return
        val x = AT.toPx(); val w = 3.dp.toPx()
        if (calm) return drawLine(dye, Offset(x, 0f), Offset(x, end), w, StrokeCap.Round)
        // While it swings, only what can be seen of it is bent.
        val step = 12.dp.toPx(); var y = (scroll.value - 4 * step).coerceIn(0f, end); val low = minOf(end, scroll.value + scroll.viewportSize + 4 * step)
        val p = Path().apply { moveTo(x + off(y, density), y) }
        while (y < low) { y = minOf(y + step, low); p.lineTo(x + off(y, density), y) }
        drawPath(p, dye, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    } }
}

internal val LocalChain = compositionLocalOf<Chain?> { null }

/** The rows of a page under the cloth [cloth], scrolled, on a thread of [dye] that comes out from under its hem. */
@Composable
internal fun Threaded(cloth: HeadCloth, dye: Color, modifier: Modifier = Modifier, inside: PaddingValues = PaddingValues(top = HEM_ROOM), gap: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState(); val still = Ui.still; val scope = rememberCoroutineScope()
    var seen by rememberSaveable { mutableStateOf(false) }
    val chain = remember(cloth, scroll, still) { Chain(cloth, scroll, still, seen, scope) }
    SideEffect { chain.dye = dye }
    LaunchedEffect(chain) {
        seen = true
        // Back again, the rows come from the store in their own time and are all tied already; what is added later is tied before one's eyes.
        if (chain.deep > 0f) { delay(700); chain.settled = false; return@LaunchedEffect }
        val run = Animatable(0f)
        launch { delay(240); run.animateTo(1f, tween(DOWN, easing = Film.glide)) }
        // It goes on as far as somebody has looked, and to the end when the end was seen.
        snapshotFlow { scroll.value + run.value * scroll.viewportSize }.first { at -> if (at > chain.deep) chain.deep = at; run.value >= 1f && scroll.viewportSize > 0 && at >= scroll.maxValue + scroll.viewportSize - 1f }
        chain.deep = Float.MAX_VALUE
    }
    Column(modifier.fillMaxSize().verticalScroll(scroll).onPlaced { chain.page = it }.drawBehind { chain.draw(this) }.padding(inside).safeBottom(), Arrangement.spacedBy(gap)) { CompositionLocalProvider(LocalChain provides chain) { content() } }
}

/** One card on the thread: where its knot is, how far it is tied, and its lines, which swing when it is touched. */
@Stable
internal class Board(val chain: Chain, private val scope: CoroutineScope) {
    var y by mutableFloatStateOf(-1f)
    var coordinates: LayoutCoordinates? = null
    val tie = Animatable(if (chain.still || chain.settled) 1f else 0f)
    /** Small knots of their own colour in place of the one of the card: the people of a group. By the height in the card. */
    val beads = mutableStateMapOf<Any, Pair<Float, Color>>()
    val pluck = Pluck(); var touched = 0f; private var swings: Job? = null

    fun touch(at: Float, knot: Float) { if (chain.still) return; touched = at; chain.touch(y + at - knot); swings?.cancel(); swings = scope.launch { pluck.go() } }

    /** The pull of the thread as the knot is drawn tight: a little towards it, and back. */
    fun tug(dp: Float): Float { val t = tie.value; return if (t <= 0f || t >= 1f) 0f else -5f * dp * sin(2 * PI.toFloat() * t) * (1f - t) }
}

internal val LocalBoard = compositionLocalOf<Board?> { null }

@Composable
internal fun rememberBoard(): Board? { val chain = LocalChain.current ?: return null; val scope = rememberCoroutineScope(); return remember(chain) { Board(chain, scope) } }

/** Ties what follows to the thread of the page. It stands [out] from the edge of the page; the knot is [at] below its upper edge, or in its middle without a number, and its end stops [short] of it. */
@Composable
internal fun Modifier.tied(board: Board? = rememberBoard(), out: Dp = 16.dp, at: Dp = KNOT, short: Dp = 0.dp): Modifier {
    if (board == null) return this
    val chain = board.chain; val ground = Ui.c.bg; val fixed = with(LocalDensity.current) { if (at == Dp.Unspecified) -1f else at.toPx() }
    fun knotIn(high: Float) = if (fixed < 0f) high / 2 else fixed
    LaunchedEffect(board) { if (board.tie.value < 1f) { snapshotFlow { board.y >= 0f && board.y <= chain.deep }.first { it }; board.tie.animateTo(1f, tween(TIE, easing = LinearEasing)) } }
    DisposableEffect(board) { onDispose { chain.knot(board, null) } }
    return onPlaced { board.coordinates = it }.onGloballyPositioned { c ->
        val y = knotIn(c.size.height.toFloat()) + (chain.page?.takeIf { it.isAttached }?.localPositionOf(c, Offset.Zero)?.y ?: return@onGloballyPositioned)
        if (y != board.y) { board.y = y; chain.knot(board, y) }
    }.graphicsLayer { translationX = chain.sway(board.y) + board.tug(density) }.drawBehind {
        val t = board.tie.value; if (t <= 0f) return@drawBehind; val down = knotIn(size.height)
        val x = AT.toPx() - out.toPx(); val own = chain.sway(board.y) + board.tug(density)
        fun knot(y: Float, page: Float, color: Color, big: Float, far: Float) {
            if (big <= 0f) return
            val from = Offset(x + chain.off(page, density) - own, y); val r = 4.dp.toPx()
            drawLine(color, from, Offset(from.x + (-short.toPx() - from.x) * far, y), 2.4.dp.toPx(), StrokeCap.Butt)
            drawCircle(ground, (r + 2.dp.toPx()) * big, from); drawCircle(color, r * big, from)
        }
        val top = board.y - down
        if (board.beads.isEmpty()) knot(down, board.y, chain.dye, dropped(t), (t / 0.3f).coerceAtMost(1f))
        else for ((y, c) in board.beads.values) { val page = top + y; if (chain.calm || chain.seen(page, 40.dp.toPx())) { val k = ((chain.deep - page) / 40.dp.toPx()).coerceIn(0f, 1f); knot(y, page, c, k, k) } }
    }
}

/** One of several who stand in a tied card, such as a member of a group: a small knot of their own colour [dye] on the thread. */
@Composable
internal fun Modifier.bead(who: Any, dye: Color): Modifier {
    val b = LocalBoard.current ?: return this
    DisposableEffect(b, who) { onDispose { b.beads.remove(who) } }
    return onPlaced { l -> val y = (b.coordinates?.takeIf { it.isAttached }?.localPositionOf(l, Offset.Zero)?.y ?: return@onPlaced) + l.size.height / 2f; if (b.beads[who] != y to dye) b.beads[who] = y to dye }
}

/** One long swing of something that hangs, which dies away. */
@Stable
private class Pendulum {
    private var t by mutableFloatStateOf(-1f)
    suspend fun go() { val start = withFrameNanos { it }; do { t = (withFrameNanos { it } - start) / 1e9f } while (t < 1.7f); t = -1f }
    val at get() = if (t < 0f) 0f else exp(-2.7f * t) * sin(2 * PI.toFloat() * 1.25f * t)
}

/**
 * Something small that hangs from the hem on a thread of its own, [length] above it: it swings out with the cloth, once when the page is opened,
 * the [turn]th a little later than the one before it, and gives way under a finger.
 */
@Composable
internal fun Modifier.dangles(length: Dp, turn: Int, pressed: Boolean): Modifier {
    val chain = LocalChain.current ?: return this
    val swing = remember(chain) { Pendulum() }; val first = remember(chain) { !chain.still && !chain.settled }
    LaunchedEffect(chain) { if (first) { delay(260L + 45L * turn); swing.go() } }
    val pull = animateFloatAsState(if (pressed && !chain.still) 5f else 0f, spring(0.34f, 520f), label = "pull")
    return graphicsLayer {
        transformOrigin = TransformOrigin(0.5f, -length.toPx() / size.height.coerceAtLeast(1f))
        rotationZ = -5f * chain.cloth.sway / (26f * density) - 7f * swing.at; translationY = pull.value * density
    }.drawBehind { val x = size.width / 2; drawLine(chain.dye, Offset(x, -length.toPx() - 14.dp.toPx()), Offset(x, 8.dp.toPx()), 2.dp.toPx()); drawCircle(chain.dye, 3.dp.toPx(), Offset(x, 7.dp.toPx())) }
}

/** A line in a tied card is a thread of its own: it swings when somebody touches beside it, and shows the colour of the page as long as it does. */
@Composable
internal fun Strung(board: Board, modifier: Modifier) {
    val c = Ui.c; val y = remember { floatArrayOf(0f) }
    Box(modifier.fillMaxWidth().height(1.dp).onPlaced { l -> board.coordinates?.takeIf { it.isAttached }?.let { y[0] = it.localPositionOf(l, Offset.Zero).y } }.drawBehind {
        if (board.pluck.still) return@drawBehind drawRect(c.line)
        val near = exp(-abs(y[0] - board.touched) / 80.dp.toPx()); val swing = 5.dp.toPx() * near; val mid = size.height / 2
        val p = Path().apply { moveTo(0f, mid); for (i in 1..40) { val u = i / 40f; lineTo(size.width * u, mid + swing * board.pluck.at(u, 1f)) } }
        drawPath(p, lerp(c.line, board.chain.dye, near * exp(-4f * board.pluck.t)), style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    })
}

/** Tells the card where it was touched, and takes the touch from nobody. A scroll is no touch. */
internal fun Modifier.plucks(board: Board?): Modifier = if (board == null || board.chain.still) this else pointerInput(board) {
    awaitEachGesture { val down = awaitFirstDown(false, PointerEventPass.Initial); if (waitForUpOrCancellation(PointerEventPass.Initial) != null) board.touch(down.position.y, KNOT.toPx()) }
}
