package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.Ui
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// The living score under a name: a large number in the dye of the seat that rolls like a counter, and beneath the name the way to the goal in
// the material of the game. What is won flies as a glowing thread from its place on the board to the seat; the number strikes up as it arrives.

/** What a score is made of, as it lies on the board of its game. */
enum class Stuff { COIN, BEAD, PATCH, PAIR, TOKEN, CARD, LETTER }

/**
 * The score of one seat. [goal]: how many win the game, 0 where there is no such number (then the way is measured against whoever has most).
 * [words]: the part of the seat's note that says the same; it is drawn instead of written, and still read aloud. [near]: one step before the
 * victory. [less]: fewer is better. [from]: where on a board of that size the newest ones were won; its middle when nothing is said.
 */
class Points(val now: Int, val goal: Int, val stuff: Stuff, val words: String = "", val near: Boolean = false, val less: Boolean = false, val from: ((Size) -> Offset)? = null)

/** The gold of the leader's sign and of a seat one step before the victory. */
internal val LEAD_DAY = Color(0xFFC98A12)
internal val LEAD_NIGHT = Color(0xFFF4C557)
internal val goldNow: Color @Composable get() = if (Ui.c.dark) LEAD_NIGHT else LEAD_DAY

/** The same gold as a light over a whole place: on a white page the darker one would be brown. */
internal val glowNow: Color @Composable get() = if (Ui.c.dark) LEAD_NIGHT else Color(0xFFFFC62E)

/** How long what was won flies to its seat, and how long the number is lit afterwards. */
internal const val FLIGHT = 520
internal const val LIT = 950

/** How long the number rolls over [gain]: one step is quick, a hundred takes no more than a breath. */
internal fun rolls(gain: Int) = (240 + 38 * abs(gain)).coerceAtMost(900)

/** Who leads, or -1: nobody while all have the same, and nobody where nothing is counted. */
internal fun leader(all: List<Pair<Int, Points?>>): Int {
    val p = all.mapNotNull { (s, x) -> x?.let { s to it } }
    if (p.size < 2) return -1
    val best = if (p[0].second.less) p.minOf { it.second.now } else p.maxOf { it.second.now }
    return p.filter { it.second.now == best }.singleOrNull()?.first ?: -1
}

/** Wide enough for every number this score can reach without the seat moving. */
internal fun places(p: Points) = max(2.takeIf { p.goal == 0 && p.stuff != Stuff.CARD || p.goal > 9 } ?: 1, abs(p.now).toString().length + if (p.now < 0) 1 else 0)

/** The number of one seat as it is seen now: it rolls, is lit when something arrives, and tells how much that was. */
@Stable
internal class LiveScore(start: Int) {
    val value = Animatable(start.toFloat())
    /** 0 to 1 while what arrived is told; 1 at rest. */
    val lit = Animatable(1f)
    var gain by mutableIntStateOf(0)
    var aim = start
}

/** What is on its way from the board to a seat. */
internal class WonThread(val from: Offset, val to: Offset, val dye: Color) { val x = Animatable(0f) }

/** The way between the board and the seats of a stage: where both are, and what flies just now. */
@Stable
internal class Flights {
    var stage: LayoutCoordinates? = null
    var board: LayoutCoordinates? = null
    /** What of the board's place the board itself takes, in pixels, where it does not fill it: the picture of the finished board shows only that. */
    var framed by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    val posts = HashMap<Int, LayoutCoordinates>()
    val now = mutableStateListOf<WonThread>()

    fun way(seat: Int, p: Points, dye: Color): WonThread? {
        val s = stage?.takeIf { it.isAttached } ?: return null
        val b = board?.takeIf { it.isAttached } ?: return null
        val area = Size(b.size.width.toFloat(), b.size.height.toFloat())
        val from = s.localPositionOf(b, p.from?.invoke(area) ?: Offset(area.width / 2, area.height / 2))
        // Somebody whose place is in the room of the call: it flies up and out towards the faces.
        val to = posts[seat]?.takeIf { it.isAttached }?.let { s.localPositionOf(it, Offset(it.size.width / 2f, it.size.height / 2f)) } ?: Offset(s.size.width * (0.25f + 0.5f * (seat % 2)), 0f)
        return WonThread(from, to, dye)
    }
}
internal val LocalFlights = staticCompositionLocalOf<Flights?> { null }

/** The number of [seat]: kept while the seats stand, and led to what the game says now. A new game begins without a show. */
@Composable
internal fun tallyOf(seat: Int, p: Points, dye: Color, fly: Boolean = true): LiveScore {
    val round = LocalReel.current?.act?.id
    val tally = remember(round, seat) { LiveScore(p.now) }
    val flights = LocalFlights.current
    val still = Ui.still
    LaunchedEffect(tally, p.now) {
        if (tally.aim == p.now && tally.value.value == p.now.toFloat()) return@LaunchedEffect
        val gain = p.now - tally.aim
        tally.aim = p.now
        if (still) { tally.value.snapTo(p.now.toFloat()); tally.lit.snapTo(1f); return@LaunchedEffect }
        val good = if (p.less) gain < 0 else gain > 0
        if (good && fly) flights?.way(seat, p, dye)?.let { f ->
            flights.now += f
            try { f.x.animateTo(1f, tween(FLIGHT, easing = LinearEasing)) } finally { flights.now -= f }
        }
        tally.gain = gain; tally.lit.snapTo(0f)
        coroutineScope {
            launch { tally.value.animateTo(p.now.toFloat(), tween(rolls(gain))) }
            tally.lit.animateTo(1f, tween(LIT, easing = LinearEasing))
        }
    }
    return tally
}

/** The digits of a counter, all of one height and each sewn once in white, and how far they stand apart. */
internal class Digits(shapes: List<Path>, sign: Path, val high: Float) {
    val step = shapes.maxOf { it.getBounds().width } * 1.1f
    val sewn = shapes.map(::white); val minus = white(sign)
    private fun white(p: Path) = Swatch(p.room(1f)) { drawPath(p, Color.White) }
}

@Composable
internal fun digitsOf(high: Dp): Digits {
    val context = LocalContext.current; val density = LocalDensity.current
    return remember(context, high, density) { with(density) { val h = high.toPx(); Digits((0..9).map { glyphs(context, "$it", h) }, glyphs(context, "-", h * 0.16f, h * 0.4f), h) } }
}

/** What stands at the place 10^[place] of a counter that shows [v]: the digit, and how far the next one has come up. */
internal fun wheel(v: Float, place: Int): Pair<Int, Float> {
    var ten = 1; repeat(place) { ten *= 10 }
    val whole = floor(v).toInt(); val part = v - whole
    // A higher wheel turns only while all below it go from nine to nought.
    val turns = place == 0 || whole % ten == ten - 1
    return whole / ten % 10 to if (turns) part else 0f
}

/** The counter with its middle at 0, 0 and its right edge at [right]. */
internal fun DrawScope.counter(v: Float, d: Digits, right: Float, color: Color) {
    val a = abs(v); val n = max(floor(a).toInt(), if (a > floor(a)) floor(a).toInt() + 1 else 0).toString().length
    val line = d.high * 1.35f; val ink = ColorFilter.tint(color)
    clipRect(right - (n + 1) * d.step, -line / 2, right + d.step, line / 2) {
        for (k in 0 until n) {
            val (digit, up) = wheel(a, k); val x = right - d.step * (k + 0.5f)
            if (k == 0 || floor(a).toInt().toString().length > k) translate(x, -up * line) { lay(d.sewn[digit], ink = ink) }
            if (up > 0f) translate(x, (1f - up) * line) { lay(d.sewn[(digit + 1) % 10], ink = ink) }
        }
        if (v < 0f) translate(right - d.step * (n + 0.35f), 0f) { lay(d.minus, ink = ink) }
    }
}

/** The large number of a score. All of its movement is drawing. */
@Composable
internal fun ScoreNumber(p: Points, tally: LiveScore, dye: Color, high: Dp, modifier: Modifier = Modifier, lit: Color = Ui.c.text) {
    val d = digitsOf(high)
    val bad = Ui.c.danger
    val wide = with(LocalDensity.current) { (d.step * places(p)).toDp() }
    Canvas(modifier.size(wide, high * 1.35f).testTag("score")) {
        val x = tally.lit.value
        val good = if (p.less) tally.gain < 0 else tally.gain > 0
        // It strikes up as the thread arrives, and settles; what is lost lets it sink.
        val hit = if (x >= 1f) 0f else (1f - x) * (1f - x) * cos(x * 9f)
        translate(size.width / 2, size.height / 2 + if (good) 0f else hit * d.high * 0.22f) {
            scale(1f + (if (good) 0.42f else -0.14f) * hit, Offset(size.width / 2 - d.step / 2, 0f)) {
                counter(tally.value.value, d, size.width / 2, if (x >= 1f) dye else lerp(if (good) lit else bad, dye, ((x - 0.35f) / 0.4f).coerceIn(0f, 1f)))
            }
        }
    }
}

/** "+10" or "-10" for [lifted], sewn once in its two colours, [high] tall. */
internal fun gainCut(shape: Path, color: Color, back: Color, high: Float) = Swatch(shape.room(high * 0.3f)) { drawPath(shape, back, style = Stroke(high * 0.42f, join = StrokeJoin.Round)); drawPath(shape, color) }

/** "+10" as it lifts off a number, or "-10" as it falls: at [at], for [x] from 0 to 1. */
internal fun DrawScope.lifted(gain: Swatch, at: Offset, x: Float, up: Boolean, high: Float) {
    if (x <= 0f || x >= 1f) return
    val a = minOf(1f, x * 8f) * (1f - ((x - 0.55f) / 0.45f).coerceIn(0f, 1f))
    val y = high * 0.5f + (1f - (1f - x) * (1f - x)) * high * 1.1f
    translate(at.x, at.y + if (up) -y else y) {
        rotate(if (up) 0f else 14f * x, Offset.Zero) { lay(gain, a) }
    }
}

/** The way to the goal, in the material of the game: what is there lies full, what is missing is an empty place. Where that would be too small to count it is one woven band. */
@Composable
internal fun ScoreWay(p: Points, tally: LiveScore, most: Int, dye: Color, modifier: Modifier) {
    val empty = if (dye == Color.White) dye else Ui.c.text3; val gold = goldNow // white is asked for on a coloured plate, where grey is lost
    Canvas(modifier) {
        val v = tally.value.value.coerceAtLeast(0f)
        val goal = (if (p.goal > 0) p.goal else most).coerceAtLeast(1)
        val h = size.height; val r = h / 2
        val step = minOf(h * if (p.stuff == Stuff.PAIR) 1.5f else 1.16f, size.width / goal)
        if (step < h * 0.52f || p.goal == 0) { band(p.stuff, (v / goal).coerceIn(0f, 1f), dye, empty); return@Canvas }
        for (i in 0 until goal) thing(p.stuff, Offset(step * (i + 0.5f), r), minOf(r, step * 0.48f), (v - i).coerceIn(0f, 1f), if (i == goal - 1 && p.goal > 0) gold else dye, dye, empty)
    }
}

/** One of them: [full] from an empty place to the thing itself. */
private fun DrawScope.thing(stuff: Stuff, at: Offset, r: Float, full: Float, rim: Color, dye: Color, empty: Color) {
    val thin = Stroke(maxOf(1f, r * 0.2f))
    val e = r * 0.8f
    if (full < 1f) when (stuff) {
        Stuff.PATCH, Stuff.CARD, Stuff.LETTER, Stuff.PAIR -> drawRoundRect(empty.copy(alpha = 0.75f), at - Offset(e, e), Size(2 * e, 2 * e), CornerRadius(r * 0.25f), thin)
        else -> drawCircle(empty.copy(alpha = 0.75f), e, at, style = thin)
    }
    if (full <= 0f) return
    val k = r * (0.4f + 0.6f * full)
    val light = Color.White.copy(alpha = 0.5f * full); val c = dye.copy(alpha = full)
    when (stuff) {
        Stuff.COIN -> { drawCircle(c, k, at); drawCircle(light, k * 0.62f, at, style = thin) }
        Stuff.BEAD -> { drawCircle(c, k, at); drawCircle(light, k * 0.3f, at - Offset(k * 0.32f, k * 0.36f)) }
        Stuff.TOKEN -> { drawCircle(c, k * 0.45f, at - Offset(0f, k * 0.5f)); drawPath(Path().apply { moveTo(at.x - k * 0.75f, at.y + k); lineTo(at.x + k * 0.75f, at.y + k); lineTo(at.x + k * 0.2f, at.y - k * 0.3f); lineTo(at.x - k * 0.2f, at.y - k * 0.3f); close() }, c) }
        Stuff.PAIR -> for (s in listOf(-0.35f, 0.35f)) { drawRoundRect(if (s < 0) dye.copy(alpha = 0.55f * full) else c, at + Offset(s * k - k * 0.6f, -k * 0.85f), Size(k * 1.2f, k * 1.7f), CornerRadius(k * 0.25f)) }
        else -> { drawRoundRect(c, at - Offset(k * 0.9f, k * 0.9f), Size(k * 1.8f, k * 1.8f), CornerRadius(k * 0.25f)); drawLine(light, at + Offset(-k * 0.5f, -k * 0.5f), at + Offset(k * 0.5f, k * 0.5f), thin.width); drawLine(light, at + Offset(k * 0.5f, -k * 0.5f), at + Offset(-k * 0.5f, k * 0.5f), thin.width) }
    }
    if (rim != dye && full >= 1f) drawCircle(rim, k * 1.05f, at, style = thin)
}

/** A woven band as long as the share of the way that is done, sewn at its edge; the rest is a thin thread. */
private fun DrawScope.band(stuff: Stuff, share: Float, dye: Color, empty: Color) {
    val h = size.height; val y = h / 2; val w = size.width
    drawLine(empty.copy(alpha = 0.6f), Offset(0f, y), Offset(w, y), maxOf(1f, h * 0.14f), StrokeCap.Round)
    if (share <= 0f) return
    val end = maxOf(h * 0.6f, w * share); val b = h * 0.78f
    drawRoundRect(dye, Offset(0f, y - b / 2), Size(end, b), CornerRadius(h * 0.2f))
    val light = Color.White.copy(alpha = 0.45f); var x = h * 0.5f
    while (x < end - h * 0.2f) { if (stuff == Stuff.PATCH || stuff == Stuff.PAIR) drawLine(light, Offset(x, y - b / 2), Offset(x, y + b / 2), h * 0.1f) else drawLine(light, Offset(x - h * 0.16f, y - b * 0.25f), Offset(x + h * 0.16f, y + b * 0.25f), h * 0.12f, StrokeCap.Round); x += h * 0.8f }
}

/** The sign of whoever leads: a small crown of gold thread with its middle at [at], [r] to each side. */
internal fun DrawScope.crown(at: Offset, r: Float, gold: Color, edge: Color, alpha: Float) {
    if (alpha <= 0f) return
    val p = Path().apply {
        moveTo(at.x - r, at.y + r * 0.6f); lineTo(at.x - r * 1.05f, at.y - r * 0.4f); lineTo(at.x - r * 0.45f, at.y + r * 0.02f); lineTo(at.x, at.y - r * 0.8f)
        lineTo(at.x + r * 0.45f, at.y + r * 0.02f); lineTo(at.x + r * 1.05f, at.y - r * 0.4f); lineTo(at.x + r, at.y + r * 0.6f); close()
    }
    drawPath(p, edge.copy(alpha = alpha), style = Stroke(r * 0.55f, join = StrokeJoin.Round))
    drawPath(p, gold.copy(alpha = alpha)); drawPath(p, gold.copy(alpha = alpha), style = Stroke(r * 0.16f, join = StrokeJoin.Round))
}

/** The same sign for the room of a call, as large as its place. */
internal object LeadSign { fun DrawScope.draw(gold: Color, edge: Color) = crown(Offset(size.width / 2, size.height * 0.56f), size.width * 0.38f, gold, edge, 1f) }

/** What flies from the board to the seats: a head of light, a burning thread behind it in the dye of the seat, and sparks that stay back. Nothing is there while nothing flies. */
@Composable
internal fun InFlight(flights: Flights) {
    for (f in flights.now) Spacer(Modifier.fillMaxSize().testTag("flight").drawWithCache {
        val way = Path().apply {
            moveTo(f.from.x, f.from.y)
            val mid = (f.from + f.to) / 2f; val side = (f.to - f.from).let { Offset(-it.y, it.x) } * if (f.to.x > f.from.x) -0.22f else 0.22f
            quadraticTo(mid.x + side.x, mid.y + side.y, f.to.x, f.to.y)
        }
        val m = PathMeasure().apply { setPath(way, false) }; val part = Path()
        val w = 6.dp.toPx()
        onDrawBehind {
            val x = f.x.value
            val e = x * x * (3f - 2f * x); val head = m.length * e; val tail = m.length * (e - 0.42f * sin(PI.toFloat() * x)).coerceAtLeast(0f)
            if (x < 0.45f) { val q = x / 0.45f; drawCircle(f.dye.copy(alpha = 0.7f * (1f - q)), w * (2f + 8f * q), f.from, style = Stroke(w * 0.8f * (1f - q))) }
            part.rewind(); m.getSegment(tail, head, part, true)
            drawPath(part, f.dye.copy(alpha = 0.28f), style = Stroke(w * 3.2f, cap = StrokeCap.Round))
            drawPath(part, f.dye, style = Stroke(w * 1.2f, cap = StrokeCap.Round))
            drawPath(part, CHALK.copy(alpha = 0.85f), style = Stroke(w * 0.4f, cap = StrokeCap.Round))
            val at = m.getPosition(head)
            drawCircle(LEAD_NIGHT.copy(alpha = 0.35f), w * 3.4f, at); drawCircle(LEAD_NIGHT, w * 1.5f, at); drawCircle(Color.White, w * 0.8f, at)
            for (k in 1..7) {
                val born = k / 9f; if (e < born) continue
                val age = ((e - born) * 2.6f).coerceIn(0f, 1f); val turn = k * 2.4f
                drawCircle(LEAD_NIGHT.copy(alpha = 1f - age), w * 0.5f * (1f - age * 0.6f), m.getPosition(m.length * born) + Offset(cos(turn), sin(turn) + age) * (w * 4f * age))
            }
        }
    })
}
