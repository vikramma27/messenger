package app.relay.worlds

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.relay.core.KnotIs
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Film
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** A knot on the cord of a countdown, as it stands: a ring where nothing is tied in, a tight knot, a light where it can be opened, a loose loop once it was. */
internal fun DrawScope.tied(at: Offset, state: KnotIs, color: Color, pale: Color, ground: Color, r: Float) {
    val w = r * 0.28f
    when (state) {
        KnotIs.EMPTY -> knot(at, pale, ground, r * 0.7f, open = true, ring = w)
        KnotIs.OPEN -> { drawCircle(ground, r * 1.15f, at); drawCircle(color, r * 0.95f, at, style = Stroke(w * 1.3f)); drawArc(color, 200f, 110f, false, Offset(at.x - r * 1.7f, at.y - r * 0.5f), Size(r * 1.5f, r * 1.5f), style = Stroke(w * 1.1f, cap = StrokeCap.Round)) }
        else -> {
            if (state == KnotIs.READY) shine(at, color, r, 0.35f)
            val c = if (state == KnotIs.READY || state == KnotIs.WAITS) color else pale
            drawCircle(ground, r + w, at); drawCircle(c, r, at)
            // Two turns of the thread over the knot.
            drawArc(ground, 205f, 130f, false, Offset(at.x - r * 0.75f, at.y - r * 0.35f), Size(r * 1.5f, r * 1.3f), style = Stroke(w * 0.7f, cap = StrokeCap.Round))
            drawArc(ground, 25f, 130f, false, Offset(at.x - r * 0.75f, at.y - r * 0.95f), Size(r * 1.5f, r * 1.3f), style = Stroke(w * 0.7f, cap = StrokeCap.Round))
            if (state == KnotIs.WAITS) drawCircle(color, r * 1.55f, at, style = Stroke(w * 0.7f))
        }
    }
}

/** Light round a knot; [p] from a glimmer to the moment it opens. */
internal fun DrawScope.shine(at: Offset, color: Color, r: Float, p: Float) {
    for (i in 4 downTo 1) drawCircle(color, r * (1f + i * (0.35f + 1.1f * p)), at, alpha = 0.05f + 0.07f * p)
    val n = 18; for (i in 0 until n) { val a = (2 * PI * i / n).toFloat(); val x = cos(a); val y = sin(a); val from = r * (1.45f + 0.9f * p); val long = r * ((if (i % 2 == 0) 0.55f else 0.3f) + 2.2f * p * (if (i % 2 == 0) 1f else 0.6f)); drawLine(color, Offset(at.x + x * from, at.y + y * from), Offset(at.x + x * (from + long), at.y + y * (from + long)), r * 0.13f, StrokeCap.Round, alpha = 0.45f + 0.4f * p) }
}

/** Where the knot of a row lies. */
internal val KNOT_AT = 30.dp
internal val KNOT_ROOM = 64.dp

/** The piece of cord beside one row, with its knot. The pieces of all rows make one cord that sways a little. */
internal fun Modifier.onCord(n: Int, last: Boolean, state: KnotIs, color: Color, pale: Color, ground: Color, below: Boolean): Modifier = drawWithCache {
    val cx = 34.dp.toPx(); val y = KNOT_AT.toPx(); val a = 7.dp.toPx() * (if (n % 2 == 0) 1 else -1); val w = 4.5.dp.toPx(); val h = size.height
    val up = Path().apply { moveTo(cx + a, if (n == 0) -8.dp.toPx() else 0f); cubicTo(cx + a, y * 0.55f, cx + a * 0.3f, y * 0.8f, cx, y) }
    val down = Path().apply { moveTo(cx, y); if (last) { val e = 26.dp.toPx(); cubicTo(cx - a * 0.4f, y + e * 0.4f, cx - a, y + e * 0.6f, cx - a * 0.6f, y + e) } else cubicTo(cx - a * 0.3f, y + (h - y) * 0.25f, cx - a, y + (h - y) * 0.5f, cx - a, h) }
    val done = state == KnotIs.OPEN
    onDrawBehind { cord(down, if (done && below) color else pale, w, shadow = false); cord(up, if (done || state == KnotIs.READY || state == KnotIs.WAITS) color else pale, w, shadow = false); tied(Offset(cx, y), state, color, pale, ground, 9.dp.toPx()) }
}

/**
 * The knot whose day has come. A finger draws the thread down: the loops grow wide, light comes out of them, and the phone is felt at each turn that gives way.
 * Whoever cannot draw, or wants no movement, touches the button.
 */
@Composable
internal fun PullKnot(onOpen: suspend () -> Unit) {
    val a = LocalActs.current; val tap = haptics(); val still = Ui.still; val dye = Ui.dye; val ground = Ui.c.surface; val scope = rememberCoroutineScope()
    var pull by remember { mutableFloatStateOf(0f) }; var burst by remember { mutableFloatStateOf(0f) }; var turn by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }
    val path = remember { Path() }; val top = remember { Path() }; val near = LocalDensity.current; val reach = with(near) { 120.dp.toPx() }; val seam = remember(near) { Stroke(with(near) { 10.dp.toPx() }) }
    fun go() {
        if (busy) return; busy = true; tap.play(Tap.THRESHOLD)
        scope.launch {
            if (!still) { animate(pull, 1f, animationSpec = tween(260, easing = Film.glide)) { v, _ -> pull = v }; animate(0f, 1f, animationSpec = tween(520, easing = Film.glide)) { v, _ -> burst = v } }
            tap.play(Tap.SEND); a.run { try { onOpen() } finally { busy = false; pull = 0f; burst = 0f; turn = 0 } }
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(196.dp).clearAndSetSemantics { }.draggable(rememberDraggableState { d ->
            if (busy) return@rememberDraggableState
            pull = (pull + d / reach).coerceIn(0f, 1f); val now = (pull * 4).toInt(); if (now > turn) tap.play(Tap.PICK); turn = now
            if (pull >= 1f) go()
        }, Orientation.Vertical, onDragStopped = { if (!busy) { turn = 0; if (still) pull = 0f else animate(pull, 0f, animationSpec = spring(0.45f, 260f)) { v, _ -> pull = v } } })) {
            val x = size.width / 2; val mid = 78.dp.toPx(); val end = 132.dp.toPx() + pull * 46.dp.toPx(); val s = (5.6f + 6.4f * pull).dp.toPx(); val w = 6.dp.toPx()
            shine(Offset(x, mid), dye.solid, 15.dp.toPx() * (1f + burst), (0.18f + 0.5f * pull + 0.5f * burst).coerceAtMost(1f) * (if (burst > 0.6f) (1f - burst) / 0.4f else 1f))
            loosened(path, x, mid, end, s, burst); cord(path, dye.solid, w, shadow = false)
            if (burst == 0f) { above(top, x, mid, s, 0.2f); drawPath(top, ground, style = seam); above(top, x, mid, s, 0.26f); cord(top, dye.solid, w, shadow = false) }
            // A bead to take hold of.
            drawCircle(ground, 12.dp.toPx(), Offset(x, end)); drawCircle(dye.solid, 10.dp.toPx(), Offset(x, end)); drawCircle(dye.onSolid, 3.dp.toPx(), Offset(x, end))
        }
        Say("Draw the thread down", Type.caption, Modifier.clearAndSetSemantics { }, Ui.c.text2)
        Button("Open the knot", Modifier.padding(top = 4.dp), Btn.TONAL, small = true, enabled = !busy) { go() }
    }
}

/** Half of the way through the knot, in its own measure; the two ends come out beside each other and bend back to the middle. */
private const val ROUND = 2.59f
/** Where the cord lies above itself: over, under, over, as in a true knot. */
private val OVER = floatArrayOf(-2.366f, -0.271f, 1.823f)
private fun turnX(x: Float, s: Float, t: Float) = x - s * ((cos(t) - 2 * cos(2 * t)) * 0.95f + 0.5f)
private fun turnY(y: Float, s: Float, t: Float) = y - s * (sin(t) + 2 * sin(2 * t)) * 1.1f
private fun bend(a: Float, b: Float, c: Float, d: Float, u: Float): Float { val v = 1f - u; return v * v * v * a + 3 * v * v * u * b + 3 * v * u * u * c + u * u * u * d }

/** A cord from the top to [end] with one real knot round [mid], [s] large. With [free] it falls out of the knot, until it hangs straight at 1. */
private fun loosened(p: Path, x: Float, mid: Float, end: Float, s: Float, free: Float) {
    p.rewind(); p.moveTo(x, 0f); val side = 16; val round = 96; val all = 2 * side + round
    val ax = turnX(x, s, -ROUND); val ay = turnY(mid, s, -ROUND); val bx = turnX(x, s, ROUND); val by = turnY(mid, s, ROUND); val h = 0.6f / 0.02f
    val avx = (turnX(x, s, -ROUND + 0.01f) - turnX(x, s, -ROUND - 0.01f)) * h; val avy = (turnY(mid, s, -ROUND + 0.01f) - turnY(mid, s, -ROUND - 0.01f)) * h
    val bvx = (turnX(x, s, ROUND + 0.01f) - turnX(x, s, ROUND - 0.01f)) * h; val bvy = (turnY(mid, s, ROUND + 0.01f) - turnY(mid, s, ROUND - 0.01f)) * h
    for (i in 1..all) {
        val px: Float; val py: Float
        if (i <= side) { val u = i / side.toFloat(); px = bend(x, x, ax - avx, ax, u); py = bend(0f, ay * 0.6f, ay - avy, ay, u) }
        else if (i <= side + round) { val t = -ROUND + 2 * ROUND * (i - side) / round; px = turnX(x, s, t); py = turnY(mid, s, t) }
        else { val u = (i - side - round) / side.toFloat(); px = bend(bx, bx + bvx, x, x, u); py = bend(by, by + bvy, by + (end - by) * 0.4f, end, u) }
        p.lineTo(px + (x - px) * free, py + (end * i / all - py) * free)
    }
}
/** The three pieces of the knot that lie above, each [far] to both sides. */
private fun above(p: Path, x: Float, mid: Float, s: Float, far: Float) { p.rewind(); for (o in OVER) for (i in 0..8) { val t = o - far + far * i / 4; if (i == 0) p.moveTo(turnX(x, s, t), turnY(mid, s, t)) else p.lineTo(turnX(x, s, t), turnY(mid, s, t)) } }

/** What was in the knot unrolls like a piece of cloth: the roll goes down in front of it. */
internal fun Modifier.unrolls(share: () -> Float, cloth: Color, seam: Color): Modifier = clipToBounds().layout { m, k -> val x = m.measure(k); val h = (x.height * share()).roundToInt().coerceIn(0, x.height); layout(x.width, h) { x.place(0, 0) } }.drawWithContent {
    drawContent(); val s = share(); if (s >= 1f) return@drawWithContent
    val r = 11.dp.toPx() * (1f - 0.5f * s); val y = size.height - 2 * r
    drawRoundRect(cloth, Offset(0f, y), Size(size.width, 2 * r), CornerRadius(r)); drawRoundRect(seam, Offset(0f, y), Size(size.width, 2 * r), CornerRadius(r), Stroke(1.2.dp.toPx())); drawLine(seam, Offset(r, y + r), Offset(size.width - r, y + r), 1.dp.toPx())
}

/** The whole cord, lying: in the message and in the strip above a chat. */
@Composable
internal fun LyingCord(states: List<KnotIs>, color: Color, pale: Color, ground: Color, modifier: Modifier = Modifier) = Spacer(modifier.drawWithCache {
    val most = (size.width / 22.dp.toPx()).toInt().coerceIn(1, 14); val shown = if (states.size <= most) states else (0 until most).map { states[it * (states.size - 1) / (most - 1).coerceAtLeast(1)] }
    val y = size.height / 2; val a = 4.dp.toPx(); val step = size.width / shown.size; val path = Path().apply { moveTo(0f, y); for (i in shown.indices) { val x = step * (i + 0.5f); val s = if (i % 2 == 0) a else -a; cubicTo(x - step * 0.3f, y + s, x - step * 0.2f, y + s, x, y); if (i == shown.lastIndex) lineTo(size.width, y) } }
    onDrawBehind { cord(path, pale, 3.5.dp.toPx(), shadow = false); shown.forEachIndexed { i, k -> tied(Offset(step * (i + 0.5f), y), k, color, pale, ground, 6.5.dp.toPx()) } }
})
