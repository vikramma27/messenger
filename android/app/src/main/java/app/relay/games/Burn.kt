package app.relay.games

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlinx.coroutines.delay

// The last seconds of a turn: the thread of time burns down and snaps. In the last third a thread is laid round the board and two embers
// eat it from above; the edges of the room begin to glow in the dye of whose turn it is. At five and four the room beats like a heart, and
// the plate of whose turn it is with it. Three, two and one are a patch of cloth in the place of the clock: it hangs on the last piece of the
// thread, as large as the room there allows, turns over with a blow and swings, and with each second a light runs once round the frame.
// All of that goes AROUND the game: it is cut out where the board, the keys and the words lie, so not a point of them changes, nothing on the
// table is shaken, and no touch is taken. Only when the time is up the thread snaps, the board loses its light for a breath, "Time!" is stamped
// on it, and the light sweeps on. A move in the last second mends the thread. Whoever watches sees the same, quieter.
// One clock (Burn.clock) drives it and is read by the drawing alone.

/** What the page knows of the table behind a [ClockNow]: its [rev], and how many turns ran out so far ([ups]). By it a move is told from a time that ran out, and both from a lost connection. */
class TurnMark(val rev: Long, val ups: Int)
val LocalTurnMark = compositionLocalOf<TurnMark?> { null }

/** The one clock of the stage, for whatever stands on it. */
internal val LocalBurn = staticCompositionLocalOf<Burn?> { null }

internal const val HEART = 5000L          // from here on the room beats
internal const val UP_SHOW = 1300L        // the thread snaps, "Time!", the light goes on
internal const val MEND_SHOW = 460L       // the relief after a move in the last seconds
private const val UP_STILL = 1200L
private const val STAMPED = 230L          // when "Time!" lands
private const val KEPT = 0.24f            // so much of the thread is still there when it snaps: the lower rim, on which the patch hangs
private const val WHIP = 0.16f            // how long its two ends are when they whip away

/** With [total] ms for a turn, how much is left when the thread is laid round the board. */
internal fun burnsFrom(total: Long) = maxOf(total / 3, 6000L).coerceAtMost(total * 6 / 10)

/** When the numeral [n] has turned over and strikes, in ms after its second began: each one falls faster. */
internal fun lands(n: Int) = 80L + 22L * n

/** How wide the patch is [f] ms into the second [n]: it turns over like a coin, gives under its own blow and stands. Below 0 the number before it is still seen. */
internal fun turnScale(n: Int, f: Long): Float {
    val x = span(f, 0, lands(n)); if (x < 1f) return -cos(PI.toFloat() * x)
    val y = (f - lands(n)).toFloat(); return 1f + 0.12f * exp(-y / 70f) * cos(y / 38f)
}

/** How far the patch swings on its thread, from -1 to 1: harder with each second, and it comes to rest before the next one. */
internal fun swing(n: Int, f: Long): Float { val y = (f - lands(n)).toFloat(); return if (y < 0) 0f else (1f - 0.18f * (n - 1)) * exp(-y / 330f) * sin(y / 88f) * (if (n % 2 == 0) -1 else 1) }

/** The heart, [rest] ms before the end: two beats each second, harder each time. Nothing before the last five seconds. */
internal fun heart(rest: Long): Float {
    if (rest <= 0 || rest > HEART) return 0f
    val n = ((rest + 999) / 1000).toInt()
    val f = n * 1000L - rest - if (n <= 3) lands(n) else 0L // with the numerals it beats as they land
    if (f < 0) return 0f
    fun one(at: Long) = if (f < at) 0f else { val x = (f - at).toFloat(); minOf(1f, x / 40f) * exp(-x / 150f) }
    return floatArrayOf(1f, 0.94f, 0.86f, 0.72f, 0.58f)[n - 1] * maxOf(one(0), 0.62f * one(230))
}

internal enum class Show { NONE, UP, MEND }

/** What lies on the stage. */
internal enum class StageSpot { STAGE, BOARD, KEYS, SEATS, OFFER, NEWS, WORDS, CLOCK }

/** Tells [burn] where [what] lies. */
internal fun Modifier.spot(burn: Burn?, what: StageSpot) = if (burn == null) this else onGloballyPositioned { val r = Rect(it.positionInRoot(), it.size.toSize()); if (burn.spots[what] != r) burn.spots[what] = r }

/** The clock of the stage for the faces of a call, which lie beside it: there the plate of whose turn it is beats too. */
internal val LocalBeat = staticCompositionLocalOf<MutableState<Burn?>?> { null }

/** Beats with the last seconds. Only the drawing grows: the place, and what one can touch there, stay. */
internal fun Modifier.beats(burn: Burn?, by: Float = 0.07f, from: (Size) -> Offset = { Offset(it.width / 2, it.height / 2) }) = if (burn == null) this else drawWithContent {
    val k = 1f + by * burn.beat() * burn.own
    if (k == 1f) drawContent() else scale(k, k, from(size)) { this@drawWithContent.drawContent() }
}

@Stable
internal class Burn {
    val clock = Shuttle()
    /** The turn whose time runs, as the service told it last. */
    var turn by mutableStateOf<ClockNow?>(null)
        private set
    /** What is shown after the time: it belongs to the turn that is over, and goes on when the next one has begun. */
    var show by mutableStateOf(Show.NONE)
        private set
    var take by mutableIntStateOf(0)
        private set
    var showMs by mutableLongStateOf(0L)
        private set
    /** Whose time it was, and what was left of the thread. */
    var over: ClockNow? = null
        private set
    var part = 0f
        private set
    /** The dye of the turn that burns; after it the one it had. */
    var dye = Color.Unspecified
    var still = false
    /** The next one begins at once, on this very board: then the sign that the time is up is only for the one whose time it was, and nobody else's board is covered. */
    var swift = false
    val signed: Boolean get() = show == Show.UP && (!swift || over?.mine == true)
    private var rang = false
    private var mark: TurnMark? = null

    val rest: Long get() = clock.rest(clock.frame)
    val from: Long get() = turn?.let { burnsFrom(it.total) } ?: 0L
    /** The thread lies round the board and burns. */
    val hot by derivedStateOf { val t = turn; t != null && t.total > 0 && rest in 1..burnsFrom(t.total) }
    /** The second that runs, only in the last five; else 0. */
    val second by derivedStateOf { if (hot && rest <= HEART) ((rest + 999) / 1000).toInt() else 0 }
    /** How far the stage is pushed down, in dp: only when "Time!" lands on it. Before that the one whose turn it is still plays. */
    val jolt by derivedStateOf {
        if (still) 0f
        else if (signed) push(showMs - STAMPED, if (over?.mine == true) 11f else 4f)
        else 0f
    }
    fun beat(): Float = if (!hot || still) 0f else heart(rest)
    /** How loud all of it is: whoever only watches sees it quieter. */
    val own: Float get() = if (turn?.mine == true) 1f else 0.55f
    /** The number stands on the patch, not in the ring of the clock. */
    val patched by derivedStateOf { !still && second in 1..3 }

    /** What lies where, in the window. What the last seconds show keeps clear of it. */
    val spots = mutableStateMapOf<StageSpot, Rect>()
    /** The place of [what] on the stage, or null where it is not there. */
    fun spot(what: StageSpot): Rect? { val stage = spots[StageSpot.STAGE] ?: return null; return spots[what]?.takeIf { it.width > 0f && it.height > 0f }?.translate(-stage.left, -stage.top) }
    /** The burning thread lies so close to the row of weaving in the clock's line that both would be one tangle: then only the thread is drawn. */
    fun rimmed(dp: Float): Boolean { val board = spots[StageSpot.BOARD]; val news = spots[StageSpot.NEWS]; return hot && board != null && news != null && news.left < board.right && kotlin.math.abs(news.top - board.bottom - 6.5f * dp) < 10 * dp }
    /** What one needs for a move: not a point of it may change. */
    fun needed(): List<Rect> = listOf(StageSpot.BOARD, StageSpot.KEYS, StageSpot.WORDS).mapNotNull(::spot)

    private fun push(ms: Long, dp: Float) = if (ms < 0 || ms > 190) 0f else dp * exp(-ms / 55f) * cos(ms / 24f)

    /** Word from the service: the same turn, another one, or none ([now] null). */
    fun hear(now: ClockNow?, to: TurnMark?) {
        val old = turn; val was = mark
        val left = if (old == null) 0L else rest
        val other = old == null || now == null || now.left > left + SAME || now.left > now.total
        if (old != null && old.total > 0 && other && !rang && (to == null || was == null || to.rev != was.rev)) {
            if (to != null && was != null && to.ups > was.ups && left <= HEART) begin(Show.UP, old)
            else if (left in 1..burnsFrom(old.total)) begin(Show.MEND, old)
        }
        if (other) rang = now != null && now.left <= 0 // a table opened when the time was up already: nothing is made of it
        turn = now; mark = to
    }

    /** After each step of the clock: the moment the time is up. */
    fun pass() { val t = turn; if (t != null && t.total > 0 && !rang && rest <= 0) { rang = true; begin(Show.UP, t) } }

    private fun begin(what: Show, whose: ClockNow) {
        if (what == Show.MEND && still) return
        if (what == Show.UP) rang = true
        part = if (what == Show.UP) 0f else (rest.toFloat() / burnsFrom(whose.total)).coerceIn(0f, 1f)
        over = whose; show = what; showMs = 0; take++
    }

    suspend fun play() {
        if (show == Show.NONE) return
        if (still) { showMs = 500; delay(UP_STILL) }
        else { val length = if (show == Show.UP) UP_SHOW else MEND_SHOW; val s = withFrameMillis { it }; do { showMs = withFrameMillis { it } - s } while (showMs < length) }
        show = Show.NONE
    }
}

/** Runs [burn] by what the page gives as [LocalTurnClock]: its time, its sounds, and for the one whose turn it is a touch that gets stronger. */
@Composable
internal fun KeepTime(burn: Burn) {
    val now = LocalTurnClock.current
    val to = LocalTurnMark.current
    val still = Ui.still
    val context = LocalContext.current
    val life = LocalLifecycleOwner.current.lifecycle
    val tap = haptics()
    val clock = burn.clock
    SideEffect { burn.still = still }
    LaunchedEffect(now) { // each word from the service starts it again, also when the next turn has exactly the same time
        burn.hear(now, to)
        if (now == null) return@LaunchedEffect
        val total = now.total
        // More than a turn is left: a new turn has begun, and its move is still being watched. That is never the old time mended.
        clock.arrive(now.left, anew = now.left > total)
        if (now.left > total) {
            // The count-in, and the moment to watch the last move: nothing is woven yet, so no frame runs for it.
            var f = clock.frame
            clock.tick(f)
            while (clock.rest(f) > total) { val wait = ((clock.rest(f) - total - 1) % 1000) + 1; delay(wait); f += wait; clock.tick(f) }
            clock.arrive(clock.rest(f))
        }
        if (still) {
            // Plain: once a second.
            var f = clock.frame
            clock.tick(f); burn.pass()
            while (clock.rest(f) > -UP_MS) {
                val part = ((clock.rest(f) % 1000) + 1000) % 1000
                val wait = part + 1
                delay(wait); f += wait; clock.tick(f); burn.pass()
            }
        } else while (true) { withFrameMillis { clock.tick(it) }; burn.pass(); if (clock.rest(clock.frame) <= -UP_MS) break }
    }
    LaunchedEffect(burn.take) { burn.play() }

    var used by remember { mutableStateOf(false) }
    if (now != null && !used) SideEffect { used = true }
    val pool = remember(used) { if (used) SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() else null }
    val sounds = remember(pool) { pool?.let { p -> intArrayOf(R.raw.heart, R.raw.strike, R.raw.snap, R.raw.pluck).map { p.load(context, it, 1) } } }
    DisposableEffect(pool) { onDispose { pool?.release() } }
    fun awake() = life.currentState.isAtLeast(Lifecycle.State.RESUMED)
    fun play(which: Int, loud: Float, rate: Float, mine: Boolean) {
        if (sounds == null || context.getSystemService(AudioManager::class.java)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val v = if (mine) loud else loud * 0.35f // whoever watches hears it from across the table
        pool?.play(sounds[which], v, v, 1, 0, rate)
    }
    val second = burn.second
    LaunchedEffect(second) {
        val mine = burn.turn?.mine == true
        if (second == 0 || !awake() || clock.fresh()) return@LaunchedEffect
        if (second > 3) {
            play(0, if (second == 5) 0.55f else 0.75f, 1f, mine)
            if (mine) { tap.play(Tap.PICK); if (second == 4) { delay(230); tap.play(Tap.PICK) } }
        } else {
            if (!still) delay(lands(second))
            play(1, 1f - 0.1f * second, floatArrayOf(1.5f, 1.22f, 1f)[second - 1], mine)
            if (mine) { tap.play(if (second == 3) Tap.THRESHOLD else Tap.LONG); if (second == 1) { delay(110); tap.play(Tap.LONG) } }
        }
    }
    LaunchedEffect(burn.take) {
        val mine = burn.over?.mine == true
        if (!awake()) return@LaunchedEffect
        if (burn.show == Show.UP) { play(2, 1f, 1f, mine); if (mine) { tap.play(Tap.LOCK); delay(STAMPED); tap.play(Tap.ERROR) } }
        else if (burn.show == Show.MEND) play(3, 0.4f, 1.5f, mine)
    }
}

// ---- the light of the room

/** The light that draws in from the four edges of a room [size] large. */
private class Edges(private val size: Size, dye: Color) {
    private val w = size.width; private val h = size.height
    private val reach = minOf(w, h) * 0.3f
    private val stops = arrayOf(0f to dye.copy(alpha = 1f), 0.3f to dye.copy(alpha = 0.5f), 0.65f to dye.copy(alpha = 0.13f), 1f to dye.copy(alpha = 0f))
    private val down = Brush.verticalGradient(*stops, startY = 0f, endY = reach); private val up = Brush.verticalGradient(*stops, startY = h, endY = h - reach)
    private val right = Brush.horizontalGradient(*stops, startX = 0f, endX = reach); private val left = Brush.horizontalGradient(*stops, startX = w, endX = w - reach)
    /** [k] of the way in, [a] strong; [high] at the sides, [low] above and below. */
    fun DrawScope.shine(k: Float, a: Float, high: Float = 1f, low: Float = 1f) {
        if (a <= 0f) return
        scale(1f, k, Offset(0f, 0f)) { drawRect(down, size = Size(w, reach), alpha = a * low) }
        scale(1f, k, Offset(0f, h)) { drawRect(up, Offset(0f, h - reach), Size(w, reach), alpha = a * low) }
        scale(k, 1f, Offset(0f, 0f)) { drawRect(right, size = Size(reach, h), alpha = a * high) }
        scale(k, 1f, Offset(w, 0f)) { drawRect(left, Offset(w - reach, 0f), Size(reach, h), alpha = a * high) }
    }
}

/** Draws everywhere but on [these]: whole points are left out, so that not even their edges change. */
internal fun DrawScope.around(these: List<Rect>, draw: DrawScope.() -> Unit) = withTransform({ for (r in these) clipRect(floor(r.left), floor(r.top), ceil(r.right), ceil(r.bottom), ClipOp.Difference) }) { draw() }

private const val SHALLOW = 0.55f
private const val DEEP = 1.35f

/** Takes a light away over [r] and lets it end softly within [by] of it: nothing stands in a box cut out of the glow. For a layer of its own. */
private class Soft(r: Rect, by: Float) {
    private val a = Rect(floor(r.left), floor(r.top), ceil(r.right), ceil(r.bottom)); private val n = ceil(by)
    private val fall = arrayOf(0f to Color.Black, 0.3f to Color.Black.copy(alpha = 0.8f), 0.7f to Color.Black.copy(alpha = 0.24f), 1f to Color.Transparent)
    private val sides = listOf(
        Rect(a.left, a.top - n, a.right, a.top) to Brush.verticalGradient(*fall, startY = a.top, endY = a.top - n), Rect(a.left, a.bottom, a.right, a.bottom + n) to Brush.verticalGradient(*fall, startY = a.bottom, endY = a.bottom + n),
        Rect(a.left - n, a.top, a.left, a.bottom) to Brush.horizontalGradient(*fall, startX = a.left, endX = a.left - n), Rect(a.right, a.top, a.right + n, a.bottom) to Brush.horizontalGradient(*fall, startX = a.right, endX = a.right + n),
    ) + listOf(a.topLeft to Offset(-n, -n), a.topRight to Offset(0f, -n), a.bottomLeft to Offset(-n, 0f), a.bottomRight to Offset.Zero).map { (at, d) -> Rect(at + d, Size(n, n)) to Brush.radialGradient(*fall, center = at, radius = n) }
    fun DrawScope.take() {
        drawRect(Color.Black, a.topLeft, a.size, blendMode = BlendMode.DstOut)
        for ((where, brush) in sides) drawRect(brush, where.topLeft, where.size, blendMode = BlendMode.DstOut)
    }
}

/** Behind everything on the stage: the edges of the room glow in the dye of whose turn it is, stronger with each second. Where the game lies there is no glow. */
@Composable
internal fun Modifier.roomGlow(burn: Burn, light: Color): Modifier {
    val dark = Ui.c.dark
    val dye = if (burn.hot) light else burn.dye.takeOrElse { light }
    return drawWithCache {
        if (burn.still || !burn.hot && burn.show != Show.MEND) return@drawWithCache onDrawBehind { }
        val edges = Edges(size, dye); val room = Rect(Offset.Zero, size)
        val soft = listOf(StageSpot.BOARD to 6.dp, StageSpot.KEYS to 8.dp, StageSpot.WORDS to 24.dp).mapNotNull { (what, by) -> burn.spot(what)?.let { Soft(it, by.toPx()) } }
        // Two small soft pictures of it, drawn in shallow and deep: in each frame one only fades from one to the other.
        val fine = (0.75f / density).coerceIn(0.25f, 1f)
        fun glow(deep: Float) = Swatch(room, fine) { with(edges) { shine(deep, 1f) }; for (s in soft) with(s) { take() } }
        val near = glow(SHALLOW); val far = glow(DEEP)
        onDrawBehind {
            if (burn.still) return@onDrawBehind
            val (deep, strong) = if (burn.hot) { val on = 1f - burn.rest.toFloat() / burn.from; val b = burn.beat(); val n = burn.second
                (0.55f + 0.35f * on + 0.45f * b) to burn.own * (0.16f + (if (dark) 0.36f else 0.42f) * on + (if (n in 1..5) 0.05f * (6 - n) else 0f) + 0.36f * b).coerceAtMost(1f)
            } else if (burn.show == Show.MEND) { val x = span(burn.showMs, 0, MEND_SHOW); (0.85f - 0.4f * out3(x)) to 0.4f * (1f - x) } else return@onDrawBehind
            val x = ((deep - SHALLOW) / (DEEP - SHALLOW)).coerceIn(0f, 1f)
            around(burn.needed()) { lay(near, strong * (1f - x)); lay(far, strong * x) }
        }
    }
}

/** Over the whole stage when the time is up: its light falls back to the edges, and a beam sweeps on. [wide]: the seats stand beside the board, not above it. */
@Composable
internal fun RoomLight(burn: Burn, light: Color, wide: Boolean) {
    val told = LocalTurnClock.current
    SideEffect { if (burn.show == Show.NONE && burn.turn === told) burn.dye = light }
    if (burn.show != Show.UP) return
    val dye = if (burn.hot) light else burn.dye
    Spacer(Modifier.fillMaxSize().testTag("room-light").drawWithCache {
        val w = size.width; val h = size.height
        val edges = Edges(size, dye)
        val band = if (wide) w * 0.3f else h * 0.24f
        val clear = light.copy(alpha = 0f)
        val beam = if (wide) Brush.horizontalGradient(0f to clear, 0.75f to light.copy(alpha = 0.7f), 0.9f to Color.White, 1f to clear, startX = 0f, endX = band)
            else Brush.verticalGradient(0f to clear, 0.1f to Color.White, 0.25f to light.copy(alpha = 0.7f), 1f to clear, startY = 0f, endY = band)
        val high = if (wide) 1f else 0.7f; val low = if (wide) 0.8f else 0.55f // the seats and the keys lie at the top and at the foot of an upright phone
        onDrawBehind {
            if (burn.show != Show.UP || burn.still) return@onDrawBehind
            val ms = burn.showMs
            with(edges) { shine(1.1f - 0.5f * span(ms, 0, 300), (1f - span(ms, 0, 300)) * 0.95f, high, low) }
            val x = span(ms, 780, UP_SHOW)
            if (x > 0f && x < 1f) {
                val e = inOut(x); val a = 0.75f * sin(PI.toFloat() * x)
                if (wide) translate(left = -band + (w + band) * e) { drawRect(beam, size = Size(band, h), alpha = a) }
                else translate(top = h - (h + band) * e) { drawRect(beam, size = Size(w, band), alpha = a) }
            }
        }
    })
}

// ---- the thread round the board, "Time!"

/** Lies over the board, exactly as large as it, and only once the time is up: takes no touch and says nothing (the seconds are said by the clock under the board). */
@Composable
internal fun BoxScope.BoardBurn(burn: Burn) {
    if (!burn.signed) return
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.matchParentSize()) {
        Snap(burn, burn.dye.takeOrElse { EMBER })
        burn.over?.let { Stamp(burn, it, min(maxWidth, min(maxWidth, maxHeight) * 1.25f)) }
    }
}

private val SPARK = Color(0xFFFFE9A8)
private val FLAME = Color(0xFFFF9A2E)
internal val EMBER = Color(0xFFE8431C)

/** How hot the numeral [n] is: three wears the dye of the turn, one is nearly ember. */
private fun heat(dye: Color, n: Int) = lerp(dye, EMBER, floatArrayOf(0.92f, 0.5f, 0f)[n - 1])

/** Draws only above [foot]. */
private inline fun DrawScope.above(foot: Float, draw: DrawScope.() -> Unit) { if (foot == Float.MAX_VALUE) draw() else clipRect(-100_000f, -100_000f, 100_000f, foot) { draw() } }

/** What the thread is made of, for the thread that burns and for its ends when it snaps. */
private class Cord(on: CacheDrawScope, val dye: Color) {
    val thick = with(on) { 4.5f.dp.toPx() }
    val cord = Stroke(thick, cap = StrokeCap.Round); val shade = Stroke(thick * 1.25f, cap = StrokeCap.Round); val glow = Stroke(thick * 3.2f, cap = StrokeCap.Round)
    val ply = with(on) { Stroke(thick * 0.72f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f.dp.toPx(), 3.2f.dp.toPx()))) }
    val halo = with(on) { 34.dp.toPx() }
    val fire = Brush.radialGradient(0f to SPARK, 0.12f to FLAME.copy(alpha = 0.95f), 0.4f to EMBER.copy(alpha = 0.42f), 1f to EMBER.copy(alpha = 0f), center = Offset.Zero, radius = halo)
    val light = if (dye.red + dye.green + dye.blue > 1.6f) Color.Black.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.42f)

    val sheen = Stroke(thick * 0.3f, cap = StrokeCap.Round)
    /** How far the shimmer reaches from the middle of the thread. */
    val far = thick * 1.7f
    /** The thread with every ply of it: only for sewing it into a [Swatch]. */
    fun DrawScope.plied(path: Path) {
        translate(0f, 1.2f.dp.toPx()) { drawPath(path, Color.Black, 0.3f, shade) }
        drawPath(path, dye, 1f, cord); drawPath(path, light, 1f, ply)
    }
    /** A short piece of it that changes its shape in each frame: without the plies, which nobody could see there. */
    fun DrawScope.loose(path: Path, alpha: Float) { drawPath(path, dye, alpha, cord); drawPath(path, light, alpha, sheen) }
    fun DrawScope.ember(at: Offset, ms: Long, big: Float, seed: Int) = translate(at.x, at.y) {
        scale(big, big, Offset.Zero) { drawCircle(fire, halo, Offset.Zero); drawCircle(Color.White, 3.2f.dp.toPx(), Offset.Zero) }
        for (i in 0 until 9) {
            val lasts = 420 + i * 53; val t = ((ms + i * 97 + seed * 41) % lasts) / lasts.toFloat()
            val a = (i * 2.4f + seed) + ((ms + i * 97 + seed * 41) / lasts % 7) * 1.3f
            val d = (10 + i * 3.4f).dp.toPx() * big * out3(t)
            drawCircle(lerp(SPARK, EMBER, t), (2.6f - 1.7f * t).dp.toPx(), Offset(cos(a) * d, sin(a) * d - 16.dp.toPx() * big * t), 1f - t * t)
        }
    }
}

/**
 * The whole round of the thread on the outer rim [b] of the board, its corners [r] large, sewn once in four narrow strips: the thread, its shimmer and what is left when it has burnt.
 * In each frame only the pieces of it are shown that are still there. [foot]: where the shimmer ends below, so that it ends in one line and not in steps round the words.
 */
private class Round(private val b: Rect, private val r: Float, cord: Cord, ash: Color, burnt: Stroke, foot: Float) {
    private val mid = b.center.x; private val pad = ceil(cord.far) + 1
    private val all = Rect(floor(b.left - pad), floor(b.top - pad), ceil(b.right + pad), ceil(b.bottom + pad))
    private val high = ceil(b.top + r); private val low = maxOf(high, floor(b.bottom - r))
    private val strips = listOf(
        Rect(all.left, all.top, all.right, high), Rect(all.left, low, all.right, all.bottom),
        Rect(all.left, high, ceil(b.left + pad), low), Rect(floor(b.right - pad), high, all.right, low),
    )
    private val way = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(b, CornerRadius(r))) }
    private val thread = strips.map { Swatch(it) { with(cord) { plied(way) } } }
    private val shimmer = strips.map { Swatch(it) { above(foot) { drawPath(way, cord.dye, 1f, cord.glow) } } }
    private val gone = strips.map { Swatch(it) { drawPath(way, ash, 1f, burnt) } }

    /** What is still there when the right ember is at [p], and what is burnt; the left one is its mirror image. */
    private fun parts(p: Offset): Pair<List<Rect>, List<Rect>> {
        val other = 2 * mid - p.x
        return if (p.y <= b.top + 0.5f && p.x <= b.right - r) listOf(Rect(all.left, all.top, other, high), Rect(p.x, all.top, all.right, high), Rect(all.left, high, all.right, all.bottom)) to listOf(Rect(other, all.top, p.x, high))
        else if (p.y >= b.bottom - 0.5f) listOf(Rect(other, low, p.x, all.bottom)) to listOf(Rect(all.left, all.top, all.right, low), Rect(all.left, low, other, all.bottom), Rect(p.x, low, all.right, all.bottom))
        else listOf(Rect(all.left, p.y, all.right, all.bottom)) to listOf(Rect(all.left, all.top, all.right, p.y))
    }
    private fun DrawScope.lay(what: List<Swatch>, where: List<Rect>, alpha: Float) { for (s in what) for (w in where) if (w.overlaps(s.area)) lay(s, alpha, part = w) }
    fun DrawScope.lay(at: Offset, alpha: Float, hot: Float) { val there = parts(at).first; if (hot > 0f) lay(shimmer, there, (alpha * 0.35f * hot).coerceAtMost(1f)); lay(thread, there, alpha) }
    fun DrawScope.ashes(at: Offset, alpha: Float) { lay(gone, parts(at).second, alpha) }
}

/** Beside the board, never on it: how far its middle is from the board's edge. */
private val RIM = 3.5f.dp

/**
 * The thread round the board. Two embers eat it from the middle of the upper rim down both sides, towards the number that hangs on the lower one. With each
 * of the last five seconds a light runs once round the whole frame. Everything lies in the gaps between the board and what is around it.
 */
@Composable
internal fun Fuse(burn: Burn, light: Color) {
    val alive by remember(burn) { derivedStateOf { burn.hot || burn.show == Show.MEND } }
    if (!alive) return
    val dye = if (burn.hot) light else burn.dye.takeOrElse { light }
    val ash = Ui.c.text2
    Spacer(Modifier.fillMaxSize().testTag("burning").drawWithCache {
        val board = burn.spot(StageSpot.BOARD) ?: return@drawWithCache onDrawBehind { }
        val b = board.inflate(RIM.toPx()); val r = 12.dp.toPx(); val mid = b.center.x
        // One half, from the middle of the upper rim round the right side to the middle of the lower one; the other is its mirror image.
        val half = Path().apply {
            moveTo(mid, b.top); lineTo(b.right - r, b.top); arcTo(Rect(b.right - 2 * r, b.top, b.right, b.top + 2 * r), -90f, 90f, false)
            lineTo(b.right, b.bottom - r); arcTo(Rect(b.right - 2 * r, b.bottom - 2 * r, b.right, b.bottom), 0f, 90f, false); lineTo(mid, b.bottom)
        }
        val way = PathMeasure().apply { setPath(half, false) }; val long = way.length
        val bit = Path(); val cord = Cord(this, dye)
        val burnt = Stroke(1.6f.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx())))
        val core = Stroke(3.dp.toPx(), cap = StrokeCap.Round); val wide = Stroke(9.dp.toPx(), cap = StrokeCap.Round)
        val clear = burn.needed() + listOfNotNull(burn.spot(StageSpot.SEATS), burn.spot(StageSpot.OFFER))
        // Words, keys that begin right under the board: the shimmer of the lower rim ends above them, all along.
        val foot = burn.needed().filter { it.top >= board.bottom && it.top < board.bottom + 14.dp.toPx() && it.left < board.right && it.right > board.left }.minOfOrNull { floor(it.top) } ?: Float.MAX_VALUE

        val round = Round(b, r, cord, ash, burnt, foot)
        /** The thread, and its ashes, when so much of each half is [gone]. */
        fun DrawScope.lay(gone: Float, alpha: Float, hot: Float) { val at = way.getPosition(gone.coerceIn(0f, long)); with(round) { lay(at, alpha, hot) } }
        fun DrawScope.ashes(gone: Float) { if (gone > 1f) { val at = way.getPosition(gone); with(round) { ashes(at, 0.45f) } } }
        fun DrawScope.both(draw: DrawScope.(Int) -> Unit) { draw(0); scale(-1f, 1f, Offset(mid, b.center.y)) { draw(1) } }
        /** A piece of the whole round, from [from] to [to] of it, on both halves where it lies on both. */
        fun DrawScope.gleam(from: Float, to: Float, alpha: Float) {
            fun DrawScope.piece(a: Float, z: Float) { if (z - a < 1f) return; bit.reset(); way.getSegment(a, z, bit, true); above(foot) { drawPath(bit, dye, alpha * 0.8f, wide) }; drawPath(bit, Color.White, alpha, core) }
            // The round begins in the middle of the lower rim, where the patch hangs: up the left side, over the top, down the right side.
            val a = from * 2 * long; val z = to * 2 * long
            if (a < long) scale(-1f, 1f, Offset(mid, b.center.y)) { piece(long - minOf(z, long), long - maxOf(a, 0f)) }
            if (z > long) piece(maxOf(a, long) - long, minOf(z, 2 * long) - long)
        }

        onDrawBehind {
            around(clear) {
                if (burn.hot) {
                    val rest = burn.rest; val from = burn.from; val near = 1f - rest.toFloat() / from
                    val gone = (1f - KEPT) * long * near
                    if (burn.still) { ashes(gone); lay(gone, 1f, 0f); return@around }
                    val laid = inOut(span(from - rest, 0, 480)); val beat = burn.beat(); val own = burn.own
                    ashes(gone); if (laid > 0f) lay(maxOf(gone, long * (1f - laid)), 1f, own * (near * 0.8f + 1.4f * beat))
                    val n = burn.second
                    if (n > 0) {
                        val x = span(n * 1000L - rest, if (n <= 3) lands(n) else 0L, 860)
                        if (x > 0f && x < 1f) { val head = 1.12f * inOut(x); for (k in 0..3) gleam(head - 0.12f + 0.03f * k, head - 0.09f + 0.03f * k, own * (0.2f + 0.26f * k) * minOf(1f, 5f * (1f - x))) }
                    }
                    if (laid >= 1f) both { with(cord) { ember(way.getPosition(gone), rest, own.coerceAtLeast(0.7f) * (0.85f + 0.4f * near + 0.45f * beat), it) } }
                } else if (burn.show == Show.MEND) {
                    // Relief: the thread grows whole again, a light runs along with it, and all of it is gone.
                    val x = span(burn.showMs, 0, MEND_SHOW); val at = (1f - KEPT) * long * (1f - burn.part) * (1f - out3(span(burn.showMs, 0, 280)))
                    lay(at, 1f - x * x, 1f - x); both { drawCircle(Color.White, 5.dp.toPx() * (1f - x), way.getPosition(at)) }
                }
            }
        }
    })
}

/** Where the patch hangs: its [middle], how [large] it is across, and the [knot] on the thread it hangs from. */
internal class Hang(val knot: Offset, val middle: Offset, val large: Float)

/**
 * The largest free place near the [clock] of a [stage], for a patch that covers nothing: beside the [words] or above them, between the [board] and the [keys]; where the
 * board has a column beside it ([wide]), under the words there. [dp] is one dp in pixels. Never larger than [most], and never smaller than the [ring] of the clock, whose place it has then.
 */
internal fun hangs(stage: Size, board: Rect, keys: Rect?, news: Rect, words: Rect?, clock: Rect, wide: Boolean, ring: Float, most: Float, dp: Float): Hang {
    val foot = (keys?.top ?: stage.height) - 5 * dp
    val places = if (wide) listOf(
        Rect((words?.right ?: news.center.x) + 8 * dp, news.top, news.right, foot),
        Rect(news.left, (words?.bottom ?: news.top) + 8 * dp, news.right, foot),
    ) else {
        val top = board.bottom + 8 * dp; val right = stage.width - 5 * dp
        listOf(Rect((words?.right ?: stage.width / 2) + 8 * dp, top, right, foot), Rect(stage.width / 2, top, right, minOf(foot, (words?.top ?: foot) - 4 * dp)))
    }
    fun side(r: Rect) = minOf(r.width, r.height) * 0.86f // it swings, and gives under its blow
    val best = places.maxBy(::side); val large = minOf(side(best), most)
    val knot = Offset(clock.center.x, if (wide) news.top - 3 * dp else board.bottom + 3.5f * dp)
    if (large <= ring) return Hang(knot, clock.center, ring)
    val free = large / 0.86f / 2
    val at = Offset(clock.center.x.coerceIn(best.left + free, best.right - free), clock.center.y.coerceIn(best.top + free, best.bottom - free))
    return Hang(knot.copy(x = if (wide) knot.x else at.x), at, large)
}

/** Three, two, one: a patch of cloth with the number sewn on it. It grows out of the clock's ring, hangs on the thread, turns over with a blow each second and swings. */
@Composable
internal fun Patch(burn: Burn, light: Color, wide: Boolean) {
    if (!burn.patched) return
    val context = LocalContext.current; val paper = Ui.c.surface
    Spacer(Modifier.fillMaxSize().testTag("patch").drawWithCache {
        val board = burn.spot(StageSpot.BOARD); val news = burn.spot(StageSpot.NEWS); val clock = burn.spot(StageSpot.CLOCK)
        if (board == null || news == null || clock == null) return@drawWithCache onDrawBehind { }
        val ring = minOf(clock.width, clock.height) - 4.dp.toPx(); val own = burn.own
        val hang = hangs(size, board, burn.spot(StageSpot.KEYS), news, burn.spot(StageSpot.WORDS), clock, wide, ring, minOf(size.width, size.height).times(0.36f).coerceAtMost(190.dp.toPx()) * (if (own < 1f) 0.7f else 1f), 1.dp.toPx())
        val clear = burn.needed(); val r = hang.large / 2
        // Its shine and its blow end before the words beside it, so that they are not cut off there.
        val beside = burn.spot(StageSpot.WORDS)?.takeIf { it.right < hang.middle.x && it.bottom > hang.middle.y - r && it.top < hang.middle.y + r }?.let { hang.middle.x - it.right } ?: Float.MAX_VALUE
        val shine = minOf(r * 1.5f, maxOf(r * 1.06f, beside))
        val edge = scallops(r); val cord = Cord(this, light)
        val numbers = (1..4).map { glyphs(context, "$it", r * 1.08f) }; val dyes = (1..4).map { heat(light, it.coerceAtMost(3)) }; val cloths = dyes.map { weave(it, this) }
        val w = maxOf(1.3f.dp.toPx(), r * 0.045f); val hem = Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 3.2f, w * 2.8f)))
        // Each face of the patch is sewn once, with its number, its hem and its shadow; then it is only turned, stretched and swung.
        val faces = (0..3).map { i -> val ink = inkOn(dyes[i]); Swatch(Rect(Offset.Zero, r * 1.16f)) {
            translate(0f, r * 0.07f) { drawPath(edge, Color.Black.copy(alpha = 0.32f)) }
            drawPath(edge, paper); scale(0.95f, 0.95f, Offset.Zero) { drawPath(edge, cloths[i]) }
            drawCircle(ink, r * 0.79f, Offset.Zero, 0.9f, hem)
            translate(0f, r * 0.05f) { drawPath(numbers[i], Color.Black.copy(alpha = 0.28f)) }
            drawPath(numbers[i], ink)
            drawCircle(paper, r * 0.075f, Offset(0f, -r * 0.88f))
        } }
        // The piece of thread it hangs on, as it is when the patch has come to its place.
        val end = Offset(hang.middle.x, hang.middle.y - r * 0.94f); val string = Path()
        fun hung(to: Offset) { string.rewind(); string.moveTo(hang.knot.x, hang.knot.y); string.quadraticTo(hang.knot.x, (hang.knot.y + to.y) / 2, to.x, to.y) }
        val still = Path().apply { moveTo(hang.knot.x, hang.knot.y); quadraticTo(hang.knot.x, (hang.knot.y + end.y) / 2, end.x, end.y) }
        val strung = Swatch(still.room(cord.far + 2f)) { with(cord) { plied(still) } }; val warm = Swatch(still.room(cord.far + 2f)) { drawPath(still, cord.dye, 1f, cord.glow) }
        val halos = dyes.map { Brush.radialGradient(listOf(it.copy(alpha = 0.55f * own), it.copy(alpha = 0f)), Offset.Zero, shine) }
        onDrawBehind {
            val n = burn.second; if (n !in 1..3 || burn.still) return@onDrawBehind
            val f = n * 1000L - burn.rest
            // The first one grows out of the ring of the clock and falls to its place.
            val out = if (n == 3) out3(span(f, 0, lands(3) + 60)) else 1f
            val turn = turnScale(n, f); val face = if (turn < 0f) n + 1 else n; val dye = dyes[face - 1]
            val at = clock.center + (hang.middle - clock.center) * out; val k = mix(ring / hang.large, 1f, out)
            // Never so far that it would touch what lies beside it.
            val far = (at.y - hang.knot.y).coerceAtLeast(r); val most = minOf(9f, 57f * hang.large * 0.075f / far); val angle = most * own * swing(n, f) * out
            around(clear) {
                // The blow comes out from behind the patch, in its own measure and within the page: the number itself is never covered.
                if (own == 1f) dust(at, r * 0.9f, r * 1.5f, span(f, lands(n), lands(n) + 460), dye, n, (r / 64.dp.toPx()).coerceIn(0.3f, 1f), maxOf(r * 1.08f, minOf(beside, size.width - at.x, r * 1.4f)))
                rotate(angle, hang.knot) {
                    val top = at.y - r * k * 0.94f
                    if (top > hang.knot.y) if (out < 1f) { hung(Offset(at.x, top)); with(cord) { loose(string, out) } } else { lay(warm, 0.35f * burn.beat()); lay(strung) }
                    translate(at.x, at.y) {
                        drawCircle(halos[face - 1], shine, Offset.Zero, 0.35f + 0.65f * burn.beat())
                        scale(k * kotlin.math.abs(turn).coerceAtLeast(0.02f), k * (if (turn > 1f) turn else 1f), Offset.Zero) { lay(faces[face - 1]) }
                    }
                }
            }
        }
    })
}

/** A round piece of cloth, [r] from its middle to its edge, cut with scissors that leave small waves. */
private fun scallops(r: Float): Path = Path().apply {
    val n = 20; val step = 2 * PI.toFloat() / n
    fun at(k: Float, far: Float) = Offset(cos(k * step) * far, sin(k * step) * far)
    val first = at(0f, r * 0.94f); moveTo(first.x, first.y)
    for (i in 0 until n) { val c = at(i + 0.5f, r * 1.06f); val e = at(i + 1f, r * 0.94f); quadraticTo(c.x, c.y, e.x, e.y) }
    close()
}

/** The time is up: the last piece of the thread, on the lower rim, breaks, its two ends whip away, and the board loses its light for a breath. */
@Composable
private fun Snap(burn: Burn, dye: Color) = Spacer(Modifier.fillMaxSize().testTag("snap").drawWithCache {
    val w = size.width; val h = size.height; val out = 1.5f.dp.toPx(); val r = 18.dp.toPx(); val foot = h + RIM.toPx()
    val end = WHIP * (w + h); val cord = Cord(this, dye); val whip = Path()
    onDrawBehind {
        if (burn.show != Show.UP) return@onDrawBehind
        val ms = burn.showMs; val still = burn.still
        val dark = if (still) 0.45f else span(ms, 0, 80) * (1f - span(ms, 800, 1240)) * 0.66f
        drawRoundRect(Color.Black.copy(alpha = dark), Offset(-out, -out), Size(w + 2 * out, h + 2 * out), CornerRadius(r))
        if (still) return@onDrawBehind
        val x = span(ms, 0, 620)
        if (x < 1f) for (side in 0..1) scale(if (side == 0) 1f else -1f, 1f, Offset(w / 2, h / 2)) {
            val a = Offset(w / 2 + end, foot)
            val turn = -PI.toFloat() + 4.1f * out3(span(ms, 0, 330)); val fall = 150.dp.toPx() * x * x
            val tip = a + Offset(cos(turn), sin(turn)) * (end * (1f - 0.25f * x)) + Offset(0f, fall)
            val curl = a + Offset(cos(turn - 1.1f), sin(turn - 1.1f)) * (end * 0.7f) + Offset(0f, fall * 0.4f)
            whip.reset(); whip.moveTo(a.x + 40.dp.toPx() * x, a.y + fall * 0.2f); whip.quadraticTo(curl.x, curl.y, tip.x, tip.y)
            drawPath(whip, Color.White, 1f - span(ms, 0, 160), cord.glow); with(cord) { loose(whip, 1f - x * x) }
            with(cord) { ember(tip, ms, 0.8f * (1f - x), side) }
        }
        if (ms < 260) { val f = 1f - ms / 260f; translate(w / 2, foot) { drawCircle(cord.fire, cord.halo * (1.5f + 4f * (1f - f)), Offset.Zero, f) } }
        dust(Offset(w / 2, h / 2), minOf(w, h) * 0.34f, minOf(w, h) * 0.66f, span(ms, STAMPED, STAMPED + 480), dye, 5)
    }
})

/** Dust and torn ends of thread that are thrown out in a ring round [at], from [a] to [b], while [x] goes from 0 to 1. [fine]: how thick all of it is; [ring]: how far the ring itself goes. */
private fun DrawScope.dust(at: Offset, a: Float, b: Float, x: Float, dye: Color, seed: Int, fine: Float = 1f, ring: Float = b) {
    if (x <= 0f || x >= 1f) return
    val e = out3(x); val fade = 1f - x
    drawCircle(Color.White, mix(a, ring, e), at, 0.5f * fade * fade, Stroke((16.dp.toPx() * fine * fade).coerceAtLeast(1f)))
    drawCircle(dye, mix(a, ring * 0.94f, e), at, 0.55f * fade, Stroke((7.dp.toPx() * fine * fade).coerceAtLeast(1f)))
    for (i in 0 until 26) {
        val k = ((i * 37 + seed * 13) % 26) / 26f
        val turn = i / 26f * 2 * PI.toFloat() + k * 0.5f
        val d = mix(a * 0.85f, b * (0.85f + 0.4f * k), e)
        val p = at + Offset(cos(turn) * d, sin(turn) * d + 26.dp.toPx() * fine * x * x)
        val t = turn + 5f * x * (if (i % 2 == 0) 1 else -1); val l = (3f + 7f * k).dp.toPx() * fine
        if (i % 3 == 0) drawCircle(Color.White, (1.5f + 3f * k).dp.toPx() * fine, p, 0.8f * fade)
        else drawLine(if (i % 3 == 1) dye else Color.White, p - Offset(cos(t), sin(t)) * l, p + Offset(cos(t), sin(t)) * l, 2.4f.dp.toPx() * fine.coerceAtLeast(0.6f), StrokeCap.Round, alpha = fade)
    }
}

/** A name on a small piece of cloth. The clock says it to a screen reader; this is only seen. */
@Composable
internal fun Tag(name: String, color: Color, modifier: Modifier) = Whole(
    name, Type.titleSmall.copy(textAlign = TextAlign.Center),
    modifier.widthIn(max = 220.dp).clip(Shape.xs).drawBehind { drawRect(color) }.padding(horizontal = 12.dp, vertical = 3.dp).clearAndSetSemantics { }, inkOn(color), 0.7f,
)

/** "Time!": a label of cloth, cut with zigzag scissors and stamped on the dark board. */
@Composable
private fun BoxScope.Stamp(burn: Burn, whose: ClockNow, wide: Dp) {
    val context = LocalContext.current
    val mine = whose.mine
    val color = EMBER
    val w = wide * if (mine) 0.9f else 0.56f
    Box(
        Modifier.align(Alignment.Center).requiredSize(w, w * if (mine) 0.46f else 0.56f).graphicsLayer {
            if (burn.still) return@graphicsLayer
            val ms = burn.showMs
            val x = span(ms, STAMPED - 140, STAMPED); val y = (ms - STAMPED).toFloat(); val off = span(ms, 860, 1130)
            val s = if (x < 1f) mix(if (mine) 2.6f else 1.5f, 1f, x * x) else 1f - 0.08f * exp(-y / 50f) * cos(y / 32f)
            scaleX = s; scaleY = s
            alpha = minOf(1f, x * 2.5f) * (1f - off * off)
            rotationZ = -6f - 9f * (1f - x) - 14f * off * off
            translationY = 90.dp.toPx() * off * off
        }.testTag("time-up"),
    ) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val pad = 10.dp.toPx(); val foot = if (mine) 0f else this.size.height * 0.2f
            val a = this.size.width - 2 * pad; val b = this.size.height - 2 * pad - foot
            val plate = zigzag(a, b, 9.dp.toPx())
            val hem = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(-a / 2 + 13.dp.toPx(), -b / 2 + 9.dp.toPx(), a / 2 - 13.dp.toPx(), b / 2 - 9.dp.toPx(), CornerRadius(6.dp.toPx()))) }
            val stitch = Stroke(2.2f.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())))
            val cloth = weave(color, this)
            val word = glyphs(context, "Time!", b * 0.58f, a * 0.8f)
            val label = Swatch(plate.room(8.dp.toPx())) {
                translate(3.dp.toPx(), 7.dp.toPx()) { drawPath(plate, Color.Black.copy(alpha = 0.4f)) }
                drawPath(plate, cloth); drawPath(hem, CHALK, style = stitch)
                translate(2.dp.toPx(), 3.5f.dp.toPx()) { drawPath(word, Color.Black.copy(alpha = 0.32f)) }
                drawPath(word, CHALK)
            }
            onDrawBehind { translate(this.size.width / 2, pad + b / 2) { lay(label) } }
        })
        if (!mine) Tag(whose.who, color, Modifier.align(Alignment.BottomCenter))
    }
}
