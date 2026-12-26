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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.delay

// The last seconds of a turn: the thread of time burns down and snaps. In the last third a thread is laid round the board and two embers
// eat it from below; the light of the room draws in from the edges in the dye of whose turn it is. At five and four the room beats like a
// heart, and the seat with it. Three, two and one are cut out of cloth, as large as the board: each strikes in from above, throws up dust,
// gives the stage a jolt and is gone again before half a second is over. Then the thread snaps, the board loses its light for a breath,
// "Time!" is stamped on it, and the light sweeps on. A move in the last second mends the thread. Whoever watches sees it smaller, with the name.
// All of it is drawn over the board and never takes a touch; one clock (Burn.clock) drives it and is read by the drawing alone.

/** What the page knows of the table behind a [ClockNow]: its [rev], and how many turns ran out so far ([ups]). By it a move is told from a time that ran out, and both from a lost connection. */
class TurnMark(val rev: Long, val ups: Int)
val LocalTurnMark = compositionLocalOf<TurnMark?> { null }

/** The one clock of the stage, for whatever stands on it. */
internal val LocalBurn = staticCompositionLocalOf<Burn?> { null }

internal const val HEART = 5000L          // from here on the room beats
internal const val STRUCK = 210L          // so long after its blow a numeral hides nothing any more: the one it is for can still move
internal const val UP_SHOW = 1300L        // the thread snaps, "Time!", the light goes on
internal const val MEND_SHOW = 460L       // the relief after a move in the last seconds
private const val UP_STILL = 1200L
/** Without movement: how long a numeral stands over the board. */
private const val QUIET = 330L
private const val STAMPED = 230L          // when "Time!" lands
private const val KEPT = 0.16f            // so much of the thread is still there when it snaps

/** With [total] ms for a turn, how much is left when the thread is laid round the board. */
internal fun burnsFrom(total: Long) = maxOf(total / 3, 6000L).coerceAtMost(total * 6 / 10)

/** When the numeral [n] lands, in ms after its second began: each one falls faster. */
internal fun lands(n: Int) = 80L + 22L * n

/** How large the numeral [n] is, [f] ms into its second: it comes from above, over-size, gives under its own weight and stands. */
internal fun strikeScale(n: Int, f: Long, mine: Boolean): Float {
    val land = lands(n)
    if (f < land) { val x = f / land.toFloat(); return mix(if (mine) 2.7f - 0.2f * n else 1.35f, 1f, x * x) }
    val y = (f - land).toFloat()
    return 1f - (if (mine) 0.09f else 0.03f) * exp(-y / 45f) * cos(y / 30f) + 0.06f * span(f, land + 90, land + STRUCK)
}

/** How much of the numeral [n] is there, [f] ms into its second: whole for the blow itself, then a breath of it, then nothing. */
internal fun strikeAlpha(n: Int, f: Long): Float {
    val since = f - lands(n)
    return when {
        f < 0 -> 0f
        f < 45 -> f / 45f
        since < 90 -> 1f
        since < STRUCK -> mix(1f, 0.1f, span(since, 90, STRUCK))
        else -> 0.1f * (1f - span(since, STRUCK, 480))
    }
}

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
    private var rang = false
    private var mark: TurnMark? = null

    val rest: Long get() = clock.rest(clock.frame)
    val from: Long get() = turn?.let { burnsFrom(it.total) } ?: 0L
    /** The thread lies round the board and burns. */
    val hot by derivedStateOf { val t = turn; t != null && t.total > 0 && rest in 1..burnsFrom(t.total) }
    /** The second that runs, only in the last five; else 0. */
    val second by derivedStateOf { if (hot && rest <= HEART) ((rest + 999) / 1000).toInt() else 0 }
    /** How far the stage is pushed down, in dp: only while something lands on it. */
    val jolt by derivedStateOf {
        if (still) 0f
        else if (show == Show.UP) push(showMs - STAMPED, if (over?.mine == true) 11f else 4f)
        else if (second in 1..3 && turn?.mine == true) push(second * 1000L - rest - lands(second), 13f - 2.6f * second)
        else 0f
    }
    fun beat(): Float = if (!hot || still) 0f else heart(rest)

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
                val wait = if (burn.second in 1..3 && part > 1000 - QUIET) part - (1000 - QUIET) else part + 1 // the numeral steps back in the middle of its second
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

/** Over the whole stage: the light that draws in from its edges and beats, and the light that sweeps on when the time is up. [wide]: the seats stand beside the board, not above it. */
@Composable
internal fun RoomLight(burn: Burn, light: Color, wide: Boolean) {
    val alive by remember(burn) { derivedStateOf { burn.hot || burn.show != Show.NONE } }
    val told = LocalTurnClock.current
    SideEffect { if (burn.show == Show.NONE && burn.turn === told) burn.dye = light }
    if (!alive) return
    val dye = if (burn.show == Show.NONE || burn.hot) light else burn.dye
    val dark = Ui.c.dark
    Spacer(Modifier.fillMaxSize().testTag("room-light").drawWithCache {
        val w = size.width; val h = size.height
        val reach = minOf(w, h) * 0.3f
        val stops = arrayOf(0f to dye.copy(alpha = 1f), 0.3f to dye.copy(alpha = 0.5f), 0.65f to dye.copy(alpha = 0.13f), 1f to dye.copy(alpha = 0f))
        val down = Brush.verticalGradient(*stops, startY = 0f, endY = reach); val up = Brush.verticalGradient(*stops, startY = h, endY = h - reach)
        val right = Brush.horizontalGradient(*stops, startX = 0f, endX = reach); val left = Brush.horizontalGradient(*stops, startX = w, endX = w - reach)
        val band = if (wide) w * 0.3f else h * 0.24f
        val clear = light.copy(alpha = 0f)
        val beam = if (wide) Brush.horizontalGradient(0f to clear, 0.75f to light.copy(alpha = 0.7f), 0.9f to Color.White, 1f to clear, startX = 0f, endX = band)
            else Brush.verticalGradient(0f to clear, 0.1f to Color.White, 0.25f to light.copy(alpha = 0.7f), 1f to clear, startY = 0f, endY = band)
        val high = if (wide) 1f else 0.7f // upright the board reaches from edge to edge: its outer columns stay to be read
        val low = if (wide) 0.8f else 0.55f // the seats and the keys lie at the top and at the foot of an upright phone: they stay to be read
        fun DrawScope.edges(k: Float, a: Float) {
            if (a <= 0f) return
            scale(1f, k, Offset(0f, 0f)) { drawRect(down, size = Size(w, reach), alpha = a * low) }
            scale(1f, k, Offset(0f, h)) { drawRect(up, Offset(0f, h - reach), Size(w, reach), alpha = a * low) }
            scale(k, 1f, Offset(0f, 0f)) { drawRect(right, size = Size(reach, h), alpha = a * high) }
            scale(k, 1f, Offset(w, 0f)) { drawRect(left, Offset(w - reach, 0f), Size(reach, h), alpha = a * high) }
        }
        onDrawBehind {
            if (burn.show == Show.UP && !burn.still) {
                val ms = burn.showMs
                edges(1.1f - 0.5f * span(ms, 0, 300), (1f - span(ms, 0, 300)) * 0.95f)
                val x = span(ms, 780, UP_SHOW)
                if (x > 0f && x < 1f) {
                    val e = inOut(x); val a = 0.75f * sin(PI.toFloat() * x)
                    if (wide) translate(left = -band + (w + band) * e) { drawRect(beam, size = Size(band, h), alpha = a) }
                    else translate(top = h - (h + band) * e) { drawRect(beam, size = Size(w, band), alpha = a) }
                }
            }
            if (burn.hot) {
                val on = 1f - burn.rest.toFloat() / burn.from
                val b = burn.beat()
                val own = if (burn.turn?.mine == true) 1f else 0.55f
                edges(0.5f + 0.35f * on + 0.45f * b, own * (0.14f + (if (dark) 0.34f else 0.42f) * on + 0.42f * b).coerceAtMost(0.96f))
            } else if (burn.show == Show.MEND) { val x = span(burn.showMs, 0, MEND_SHOW); edges(0.85f - 0.4f * out3(x), 0.4f * (1f - x)) }
        }
    })
}

// ---- the thread round the board, the numerals, "Time!"

/** Lies over the board, exactly as large as it: takes no touch and says nothing (the seconds are said by the clock under the board). */
@Composable
internal fun BoxScope.BoardBurn(burn: Burn, light: Color) {
    val alive by remember(burn) { derivedStateOf { burn.hot || burn.show != Show.NONE } }
    if (!alive) return
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.matchParentSize()) {
        val hot = burn.hot; val up = burn.show == Show.UP
        val side = min(maxWidth, maxHeight)
        Fuse(burn, if (hot) light else burn.dye)
        if (hot) for (n in 3 downTo 1) Strike(burn, n, light, side)
        if (up) burn.over?.let { Stamp(burn, it, min(maxWidth, side * 1.25f)) }
    }
}

private val SPARK = Color(0xFFFFE9A8)
private val FLAME = Color(0xFFFF9A2E)
internal val EMBER = Color(0xFFE8431C)

/** How hot the numeral [n] is: three wears the dye of the turn, one is nearly ember. */
private fun heat(dye: Color, n: Int) = lerp(dye, EMBER, floatArrayOf(0.92f, 0.5f, 0f)[n - 1])

@Composable
private fun Fuse(burn: Burn, dye: Color) {
    val ash = Ui.c.text2
    Spacer(Modifier.fillMaxSize().testTag("burning").drawWithCache {
        val w = size.width; val h = size.height
        val out = 1.5f.dp.toPx(); val r = 18.dp.toPx(); val thick = 6.5f.dp.toPx()
        // One half, from the middle of the foot round the right side to the middle of the top; the other is its mirror image.
        val half = Path().apply {
            moveTo(w / 2, h + out); lineTo(w + out - r, h + out); arcTo(Rect(w + out - 2 * r, h + out - 2 * r, w + out, h + out), 90f, -90f, false)
            lineTo(w + out, r - out); arcTo(Rect(w + out - 2 * r, -out, w + out, 2 * r - out), 0f, -90f, false); lineTo(w / 2, -out)
        }
        val way = PathMeasure().apply { setPath(half, false) }
        val long = way.length
        val bit = Path()
        val cord = Stroke(thick, cap = StrokeCap.Round); val shade = Stroke(thick * 1.25f, cap = StrokeCap.Round); val glow = Stroke(thick * 2.6f, cap = StrokeCap.Round)
        val ply = Stroke(thick * 0.72f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f.dp.toPx(), 3.2f.dp.toPx())))
        val burnt = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx())))
        val halo = 34.dp.toPx()
        val fire = Brush.radialGradient(0f to SPARK, 0.12f to FLAME.copy(alpha = 0.95f), 0.4f to EMBER.copy(alpha = 0.42f), 1f to EMBER.copy(alpha = 0f), center = Offset.Zero, radius = halo)
        val light = if (dye.red + dye.green + dye.blue > 1.6f) Color.Black.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.42f)
        val end = KEPT * long
        val whip = Path()

        fun DrawScope.lay(a: Float, b: Float, alpha: Float, hot: Float) {
            if (b - a < 1f) return
            bit.reset(); way.getSegment(a, b, bit, true)
            if (hot > 0f) drawPath(bit, dye, alpha * 0.35f * hot, glow)
            translate(0f, 1.6f.dp.toPx()) { drawPath(bit, Color.Black, alpha * 0.3f, shade) }
            drawPath(bit, dye, alpha, cord); drawPath(bit, light, alpha, ply)
        }
        fun DrawScope.ember(at: Offset, ms: Long, big: Float, seed: Int, still: Boolean) {
            translate(at.x, at.y) {
                scale(big, big, Offset.Zero) { drawCircle(fire, halo, Offset.Zero); drawCircle(Color.White, 3.2f.dp.toPx(), Offset.Zero) }
                if (still) return@translate
                for (i in 0 until 9) {
                    val lasts = 420 + i * 53; val t = ((ms + i * 97 + seed * 41) % lasts) / lasts.toFloat()
                    val a = (i * 2.4f + seed) + ((ms + i * 97 + seed * 41) / lasts % 7) * 1.3f
                    val d = (10 + i * 3.4f).dp.toPx() * big * out3(t)
                    val p = Offset(cos(a) * d, sin(a) * d - 16.dp.toPx() * big * t)
                    drawCircle(lerp(SPARK, EMBER, t), (2.6f - 1.7f * t).dp.toPx(), p, 1f - t * t)
                }
            }
        }
        // Both halves: [side] 1 is the right one.
        fun DrawScope.both(draw: DrawScope.(Int) -> Unit) { draw(0); scale(-1f, 1f, Offset(w / 2, h / 2)) { draw(1) } }

        onDrawBehind {
            val show = burn.show; val still = burn.still
            if (show == Show.UP) {
                val ms = burn.showMs
                val dark = if (still) 0.45f else span(ms, 0, 80) * (1f - span(ms, 800, 1240)) * 0.66f
                drawRoundRect(Color.Black.copy(alpha = dark), Offset(-out, -out), Size(w + 2 * out, h + 2 * out), CornerRadius(r))
                if (!still) {
                    // The last taut piece breaks in the middle, and its two ends whip away.
                    val x = span(ms, 0, 620)
                    if (x < 1f) both {
                        val a = Offset(w / 2 + end, -out)
                        val turn = -PI.toFloat() + 4.1f * out3(span(ms, 0, 330)); val fall = 150.dp.toPx() * x * x
                        val tip = a + Offset(cos(turn), sin(turn)) * (end * (1f - 0.25f * x)) + Offset(0f, fall)
                        val curl = a + Offset(cos(turn - 1.1f), sin(turn - 1.1f)) * (end * 0.7f) + Offset(0f, fall * 0.4f)
                        whip.reset(); whip.moveTo(a.x + 40.dp.toPx() * x, a.y + fall * 0.2f); whip.quadraticTo(curl.x, curl.y, tip.x, tip.y)
                        drawPath(whip, Color.White, 1f - span(ms, 0, 160), glow); drawPath(whip, dye, 1f - x * x, cord); drawPath(whip, light, 1f - x * x, ply)
                        ember(tip, ms, 0.8f * (1f - x), it, false)
                    }
                    if (ms < 260) { val f = 1f - ms / 260f; drawCircle(fire, halo * (1.5f + 4f * (1f - f)), Offset(w / 2, -out), f) }
                    dust(Offset(w / 2, h / 2), minOf(w, h) * 0.34f, minOf(w, h) * 0.66f, span(ms, STAMPED, STAMPED + 480), dye, 5)
                }
            }
            if (burn.hot) {
                val rest = burn.rest; val from = burn.from
                val laid = if (still) 1f else inOut(span(from - rest, 0, 480))
                val gone = (1f - KEPT) * long * (1f - rest.toFloat() / from)
                val b = burn.beat(); val near = 1f - rest.toFloat() / from
                bit.reset()
                both {
                    if (gone > 1f) { bit.reset(); way.getSegment(0f, gone, bit, true); drawPath(bit, ash, 0.45f, burnt) }
                    lay(maxOf(gone, long * (1f - laid)), long, 1f, near * 0.6f + b)
                    if (laid >= 1f) ember(way.getPosition(gone), rest, 0.85f + 0.4f * near + 0.45f * b, it, still)
                }
                // The numerals throw up dust as they land.
                val n = burn.second
                if (!still && n in 1..3) { val own = burn.turn?.mine == true; val land = lands(n); val s = minOf(w, h)
                    dust(Offset(w / 2, h * if (own) 0.5f else 0.27f), s * if (own) 0.36f else 0.16f, s * if (own) 0.72f else 0.3f, span(n * 1000L - rest, land, land + 460), heat(dye, n), n) }
            } else if (show == Show.MEND) {
                // Relief: the thread grows whole again, a light runs along with it, and all of it is gone.
                val x = span(burn.showMs, 0, MEND_SHOW); val at = (1f - KEPT) * long * (1f - burn.part) * (1f - out3(span(burn.showMs, 0, 280)))
                both { lay(at, long, 1f - x * x, 1f - x); drawCircle(Color.White, 5.dp.toPx() * (1f - x), way.getPosition(at)) }
            }
        }
    })
}

/** Dust and torn ends of thread that are thrown out in a ring round [at], from [a] to [b], while [x] goes from 0 to 1. */
private fun DrawScope.dust(at: Offset, a: Float, b: Float, x: Float, dye: Color, seed: Int) {
    if (x <= 0f || x >= 1f) return
    val e = out3(x); val fade = 1f - x
    drawCircle(Color.White, mix(a, b, e), at, 0.5f * fade * fade, Stroke((16.dp.toPx() * fade).coerceAtLeast(1f)))
    drawCircle(dye, mix(a, b * 0.94f, e), at, 0.55f * fade, Stroke((7.dp.toPx() * fade).coerceAtLeast(1f)))
    for (i in 0 until 26) {
        val k = ((i * 37 + seed * 13) % 26) / 26f
        val turn = i / 26f * 2 * PI.toFloat() + k * 0.5f
        val d = mix(a * 0.85f, b * (0.85f + 0.4f * k), e)
        val p = at + Offset(cos(turn) * d, sin(turn) * d + 26.dp.toPx() * x * x)
        val t = turn + 5f * x * (if (i % 2 == 0) 1 else -1); val l = (3f + 7f * k).dp.toPx()
        if (i % 3 == 0) drawCircle(Color.White, (1.5f + 3f * k).dp.toPx(), p, 0.8f * fade)
        else drawLine(if (i % 3 == 1) dye else Color.White, p - Offset(cos(t), sin(t)) * l, p + Offset(cos(t), sin(t)) * l, 2.4f.dp.toPx(), StrokeCap.Round, alpha = fade)
    }
}

/** One numeral. For the one whose turn it is as large as the board; for those who watch smaller, in the upper half, with the name under it. */
@Composable
private fun BoxScope.Strike(burn: Burn, n: Int, light: Color, side: Dp) {
    val context = LocalContext.current
    val turn = burn.turn ?: return
    val mine = turn.mine
    val color = heat(light, n)
    val size = side * if (mine) floatArrayOf(1f, 0.93f, 0.86f)[n - 1] else 0.44f
    Box(
        Modifier.align(if (mine) Alignment.Center else BiasAlignment(0f, -0.72f)).requiredSize(size).graphicsLayer {
            val f = n * 1000L - burn.rest
            if (burn.still) { alpha = if (burn.second != n) 0f else if (f < QUIET) 0.75f else 0.12f // without movement too it is there for the blow only; return@graphicsLayer }
            alpha = strikeAlpha(n, f)
            if (alpha <= 0f) return@graphicsLayer
            val s = strikeScale(n, f, mine)
            scaleX = s; scaleY = s
            rotationZ = if (mine) floatArrayOf(-3f, 4f, -5f)[n - 1] * (1f + 2.2f * (1f - span(f, 0, lands(n)))) else 0f
        }.testTag("strike-$n"),
    ) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val high = this.size.height * if (mine) 0.86f else 0.72f
            val cut = cutOut(context, "$n", high, this)
            val cloth = weave(color, this)
            onDrawBehind { translate(this.size.width / 2, if (mine) this.size.height / 2 else high * 0.55f) { cutCloth(cut, cloth, color) } }
        })
        if (!mine) Tag(turn.who, color, Modifier.align(Alignment.BottomCenter))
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
            onDrawBehind {
                translate(this.size.width / 2, pad + b / 2) {
                    translate(3.dp.toPx(), 7.dp.toPx()) { drawPath(plate, Color.Black.copy(alpha = 0.4f)) }
                    drawPath(plate, cloth); drawPath(hem, CHALK, style = stitch)
                    translate(2.dp.toPx(), 3.5f.dp.toPx()) { drawPath(word, Color.Black.copy(alpha = 0.32f)) }
                    drawPath(word, CHALK)
                }
            }
        })
        if (!mine) Tag(whose.who, color, Modifier.align(Alignment.BottomCenter))
    }
}
