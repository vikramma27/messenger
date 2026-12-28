package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ---- the spindle and the loose ends: what the threads of the chats do where no chat is
//
// On the assistant's page the threads of the person's own chats run in from the right, through an eye, and leave it as one twisted
// cord: many conversations become one answer. While there is a talk the cord bends down and runs on beside the answers (Spun.kt).
// Under a short list of chats the same threads run on through the empty page, twist together, make one loop, and end at the pencil:
// from there a new one begins.

private fun turn(a: Float, b: Float, u: Float) = a + (b - a) * u
private fun smooth(u: Float) = u.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** The first [share] of each path. */
private fun DrawScope.threads(all: List<Pair<Path, Color>>, share: Float, wide: Float) = all.forEach { (p, c) ->
    val style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (share >= 1f) drawPath(p, c, style = style)
    else if (share > 0f) { val m = PathMeasure(); m.setPath(p, false); val q = Path(); m.getSegment(0f, m.length * share, q, true); drawPath(q, c, style = style) }
}

/**
 * [dyes]: the colours of the chats whose threads run in. [spinning]: the assistant works; the threads run through and the cord turns.
 * [share]: how much of the model is here, shown on the eye; null when nothing is on its way. [bend]: 0, the cord runs out at the left side; 1, it goes down at [foot].
 */
@Composable
internal fun Spindle(dyes: List<Color>, spinning: Boolean, share: Float?, modifier: Modifier = Modifier, foot: androidx.compose.ui.unit.Dp = 26.dp, bend: () -> Float = { 0f }) {
    val c = Ui.c
    val still = Ui.still
    var seen by rememberSaveable { mutableStateOf(false) }
    val drawn = remember { Animatable(if (still || seen) 1f else 0f) }
    val run = remember { Animatable(0f) }
    LaunchedEffect(Unit) { if (drawn.value < 1f) drawn.animateTo(1f, tween(1100, easing = Film.glide)); seen = true }
    LaunchedEffect(spinning, still) {
        if (still) return@LaunchedEffect
        if (spinning) { val from = run.value; val start = withInfiniteAnimationFrameNanos { it }; while (true) withInfiniteAnimationFrameNanos { it }.let { run.snapTo(from + (it - start) / 1e9f) } }
        else if (run.value > 0f) run.animateTo(run.value + 0.5f, tween(900, easing = LinearOutSlowInEasing)) // it runs out, it does not stop dead
    }
    Spacer(modifier.drawWithCache {
        val w = size.width; val h = size.height; val n = dyes.size
        val eye = Offset(w * 0.4f, h * 0.48f); val r = minOf(h * 0.24f, 27.dp.toPx())
        val ys = List(n) { i -> h * if (n == 1) 0.5f else turn(0.06f, 0.94f, i / (n - 1f)) }
        // The way of each thread from the edge to the eye, as a curve that can also be asked for a point.
        fun way(i: Int): List<Offset> { val y = ys[i]; val e = eye + Offset(0f, (i - (n - 1) / 2f) * 2.2.dp.toPx()); return listOf(Offset(w + 10.dp.toPx(), y), Offset(w * 0.76f, y), Offset(eye.x + w * 0.22f, turn(eye.y, y, 0.12f)), e) }
        val ways = List(n, { way(it) })
        fun at(p: List<Offset>, u: Float): Offset { val v = 1 - u; return p[0] * (v * v * v) + p[1] * (3 * v * v * u) + p[2] * (3 * v * u * u) + p[3] * (u * u * u) }
        val lines = ways.mapIndexed { i, p -> Path().apply { moveTo(p[0].x, p[0].y); cubicTo(p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y) } to dyes[i] }
        val out = eye.x + 12.dp.toPx(); val low = foot.toPx()
        /** The middle of the cord behind the eye: out at the side, or, with [b], in a bend down to the answers. */
        fun middle(u: Float, b: Float): Offset {
            val side = Offset(eye.x - out * u, eye.y + h * 0.16f * smooth(u) + sin(u * 3.1f) * 3.dp.toPx())
            return if (b <= 0f) side else side + (at(listOf(eye, Offset(turn(eye.x, low, 0.6f), eye.y + h * 0.1f), Offset(low, eye.y), Offset(low, h + 1f)), u) - side) * b
        }
        val steps = 56; val wide = 3.dp.toPx(); val ring = 4.5.dp.toPx()
        onDrawBehind {
            val t = run.value; val d = drawn.value; val b = bend()
            threads(lines, (d / 0.6f).coerceAtMost(1f), wide)
            // Little knots travel with the threads while it works.
            if (spinning) ways.forEachIndexed { i, p -> for (k in 0..1) { val u = (t * 0.42f + i * 0.37f + k * 0.5f) % 1f; knot(at(p, u), dyes[i], c.bg, 2.8.dp.toPx() * minOf(1f, 6 * (1 - u)), ring = 1.5.dp.toPx()) } }
            // Behind the eye they are one cord: each strand winds round the others, half of it in front.
            val gone = part(d, 0.55f, 1f)
            if (gone > 0f) for (front in listOf(false, true)) for (i in 0 until n) {
                val from = 2 * PI.toFloat() * i / n
                fun strand(k: Int): Pair<Offset, Float> {
                    val u = k / steps.toFloat(); val a = from + u * 26f - t * 5f; val grip = smooth(u * 5f)
                    val on = middle(u + 0.01f, b) - middle(u - 0.01f, b); val l = on.getDistance().coerceAtLeast(0.01f)
                    return middle(u, b) + Offset(-on.y / l, on.x / l) * (sin(a) * 4.6.dp.toPx() * grip * (1f - b * smooth((u - 0.6f) / 0.4f))) to cos(a) // at its foot it is as slim as the thread that runs on
                }
                var was = strand(0)
                for (k in 1..(steps * gone).toInt()) { val now = strand(k); if ((now.second >= 0f) == front) drawLine(if (front) dyes[i] else dyes[i].copy(alpha = 0.55f), was.first, now.first, wide * 1.15f, StrokeCap.Round); was = now }
            }
            // The eye itself, and on it how much of the model has arrived.
            val tilt = if (spinning) t * 40f else 0f
            if (share != null) { drawCircle(c.lineStrong, r, eye, style = Stroke(ring)); drawArc(c.ink, -90f, 360f * share.coerceIn(0f, 1f), false, eye - Offset(r, r), androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(ring, cap = StrokeCap.Round)) }
            else { drawCircle(c.ink, r, eye, style = Stroke(ring)); for (k in 0 until 18) { val a = (k * 20f + tilt) * PI.toFloat() / 180f; val v = Offset(cos(a), sin(a)); drawLine(c.onInk.copy(alpha = 0.3f), eye + v * (r - ring * 0.32f), eye + Offset(cos(a + 0.09f), sin(a + 0.09f)) * (r + ring * 0.32f), 1.2.dp.toPx(), StrokeCap.Round) } }
        }
    })
}

private fun part(x: Float, a: Float, b: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f)

/**
 * The threads of the few chats in a short list run on below it, twist together, make one loop and end at the pencil in the corner.
 * [last]: the key of the last chat. Nothing is drawn when there is no room for it. Decoration: a screen reader does not hear of it.
 */
@Composable
internal fun LooseEnds(list: LazyListState, last: String, dyes: List<Color>, modifier: Modifier) {
    val still = Ui.still
    var seen by rememberSaveable { mutableStateOf(false) }
    val drawn = remember { Animatable(if (still || seen) 1f else 0f) }
    LaunchedEffect(Unit) { if (drawn.value < 1f) drawn.animateTo(1f, tween(1250, 250, Film.glide)); seen = true }
    Spacer(modifier.drawWithCache {
        val all = list.layoutInfo.visibleItemsInfo
        val top = all.find { it.key == last }?.let { (it.offset + it.size).toFloat() } ?: return@drawWithCache onDrawBehind { }
        val free = all.maxOf { (it.offset + it.size).toFloat() } // something may stand below the last chat: the threads pass it on their way
        val to = Offset(size.width - 48.dp.toPx(), size.height - 46.dp.toPx())
        val high = to.y - free
        if (high < 120.dp.toPx()) return@drawWithCache onDrawBehind { }
        val x0 = 22.dp.toPx(); val n = dyes.size; val steps = 260
        val r = minOf(high * 0.17f, 40.dp.toPx()); val a = Offset(x0, free); val b = Offset(x0, free + high * 0.95f); val c = Offset(size.width * 0.42f, to.y - high * 0.08f)
        val fall = ((free - top) / (free - top + 1.6f * high)).coerceIn(0f, 0.4f) // the share of the way beside what stands below the last chat
        /** The middle of the bundle: straight down past what stands there, then a long bend with one loop in it. */
        fun mid(u: Float): Offset {
            if (u < fall) return Offset(x0, turn(top, free, u / fall))
            val s = (u - fall) / (1 - fall); val v = 1 - s
            val on = a * (v * v * v) + b * (3 * v * v * s) + c * (3 * v * s * s) + to * (s * s * s)
            val round = 2 * PI.toFloat() * smooth(part(s, 0.42f, 0.8f))
            return on + Offset(sin(round) * r * 1.25f, (cos(round) - 1) * r)
        }
        val points = List(steps + 1) { mid(it / steps.toFloat()) }
        val lines = dyes.mapIndexed { i, dye ->
            val side = (i - (n - 1) / 2f) * 5.dp.toPx(); val from = 2 * PI.toFloat() * i / n
            Path().apply {
                points.forEachIndexed { k, p ->
                    val u = k / steps.toFloat(); val d = points[minOf(k + 1, steps)] - points[maxOf(k - 1, 0)]; val l = d.getDistance().coerceAtLeast(0.01f)
                    val off = turn(side, if (n == 1) 0f else sin(from + u * 34f) * turn(6f, 3f, u).dp.toPx(), smooth(part(u, 0.1f, 0.42f))) * smooth(part(u, 0f, 0.09f)) // they come out of the one thread of the last chat
                    val q = p + Offset(-d.y / l, d.x / l) * off
                    if (k == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
                }
            } to dye
        }
        onDrawBehind { threads(lines, drawn.value, 3.2.dp.toPx()) }
    })
}
