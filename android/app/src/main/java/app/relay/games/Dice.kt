package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.launch

// A die as a small cube in space: it tumbles about a slanted axis, bounces twice and comes to rest on the rolled face,
// turned a little so that its top and one side show. Everything is worked out in arrays made once: no allocation per frame.

private val ALIGN = arrayOf(
    floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), // 1 in front
    floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f), // 2 on top
    floatArrayOf(0f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, 0f), // 3 on the right
    floatArrayOf(0f, 0f, 1f, 0f, 1f, 0f, -1f, 0f, 0f), // 4 on the left
    floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f), // 5 below
    floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f), // 6 behind
)
// Each face: normal, then the two directions its pips are laid out in.
private val FACES = arrayOf(
    floatArrayOf(0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 0f),
    floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f),
    floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f),
    floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f),
    floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, -1f),
    floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f),
)
private val PIPS = arrayOf(
    floatArrayOf(0f, 0f),
    floatArrayOf(-1f, -1f, 1f, 1f),
    floatArrayOf(-1f, -1f, 0f, 0f, 1f, 1f),
    floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f),
    floatArrayOf(-1f, -1f, 1f, -1f, 0f, 0f, -1f, 1f, 1f, 1f),
    floatArrayOf(-1f, -1f, 1f, -1f, -1f, 0f, 1f, 0f, -1f, 1f, 1f, 1f),
)

private fun mul(a: FloatArray, b: FloatArray, out: FloatArray) {
    for (r in 0..2) for (c in 0..2) out[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
}

private fun rx(a: Float, out: FloatArray) { val c = cos(a); val s = sin(a); out.fill(0f); out[0] = 1f; out[4] = c; out[5] = -s; out[7] = s; out[8] = c }
private fun ry(a: Float, out: FloatArray) { val c = cos(a); val s = sin(a); out.fill(0f); out[4] = 1f; out[0] = c; out[2] = s; out[6] = -s; out[8] = c }

/** Rotation by [a] about the axis (x, y, z) of length 1. */
private fun about(x: Float, y: Float, z: Float, a: Float, out: FloatArray) {
    val c = cos(a); val s = sin(a); val k = 1 - c
    out[0] = c + x * x * k; out[1] = x * y * k - z * s; out[2] = x * z * k + y * s
    out[3] = y * x * k + z * s; out[4] = c + y * y * k; out[5] = y * z * k - x * s
    out[6] = z * x * k - y * s; out[7] = z * y * k + x * s; out[8] = c + z * z * k
}

class Cube {
    private val tilt = FloatArray(9).also { val a = FloatArray(9); val b = FloatArray(9); rx(-0.42f, a); ry(-0.46f, b); mul(a, b, it) }
    private val m = FloatArray(9)
    private val t1 = FloatArray(9)
    private val t2 = FloatArray(9)
    private val p = FloatArray(3)
    val face = Path()

    /** Turns [face] towards the eye, then [spin] radians further about a slanted axis. */
    fun set(value: Int, spin: Float) {
        val v = (value - 1).coerceIn(0, 5)
        about(0.55f, 0.75f, 0.37f, spin, t1)
        mul(ALIGN[v], t1, t2)
        mul(tilt, t2, m)
    }

    fun turn(x: Float, y: Float, z: Float): FloatArray {
        p[0] = m[0] * x + m[1] * y + m[2] * z; p[1] = m[3] * x + m[4] * y + m[5] * z; p[2] = m[6] * x + m[7] * y + m[8] * z
        return p
    }
}

/** The die at [at] with half its edge [h]; [rest] 0 to 1 is how far the roll has come, [lift] how high it is above its shadow. */
fun DrawScope.drawDie(cube: Cube, value: Int, at: Offset, h: Float, body: Color, pip: Color, spin: Float, lift: Float = 0f, wobble: Float = 0f) {
    val shadowW = h * (2.1f - 0.5f * (lift / (h * 2f)).coerceIn(0f, 1f))
    drawOval(Color.Black.copy(alpha = 0.18f * (1f - 0.5f * (lift / (h * 2f)).coerceIn(0f, 1f))), Offset(at.x - shadowW / 2, at.y + h * 1.05f), Size(shadowW, h * 0.42f))
    val c = Offset(at.x, at.y - lift)
    cube.set(if (value in 1..6) value else 1, spin)
    rotate(wobble, c) {
        for (f in 0..5) {
            val d = FACES[f]
            val n = cube.turn(d[0], d[1], d[2]); val nx = n[0]; val ny = n[1]; val nz = n[2]
            if (nz <= 0.02f) continue
            val u = cube.turn(d[3], d[4], d[5]); val ux = u[0]; val uy = u[1]; val uz = u[2]
            val w = cube.turn(d[6], d[7], d[8]); val wx = w[0]; val wy = w[1]; val wz = w[2]
            fun sx(a: Float, b: Float) = c.x + (nx + ux * a + wx * b) * h * 0.92f * (4f / (4f - (nz + uz * a + wz * b) * 0.5f))
            fun sy(a: Float, b: Float) = c.y + (ny + uy * a + wy * b) * h * 0.92f * (4f / (4f - (nz + uz * a + wz * b) * 0.5f))
            val path = cube.face
            path.reset()
            path.moveTo(sx(-1f, -1f), sy(-1f, -1f)); path.lineTo(sx(1f, -1f), sy(1f, -1f)); path.lineTo(sx(1f, 1f), sy(1f, 1f)); path.lineTo(sx(-1f, 1f), sy(-1f, 1f)); path.close()
            val light = (-0.35f * nx - 0.55f * ny + 0.76f * nz).coerceAtLeast(0f)
            val k = 0.6f + 0.42f * light
            val shade = Color((body.red * k).coerceIn(0f, 1f), (body.green * k).coerceIn(0f, 1f), (body.blue * k).coerceIn(0f, 1f), body.alpha)
            drawPath(path, shade)
            drawPath(path, shade, style = Stroke(h * 0.34f, join = StrokeJoin.Round))
            if (nz < 0.22f || value !in 1..6) continue
            val pips = PIPS[f]
            val r = h * 0.17f * (0.5f + 0.5f * nz)
            var i = 0
            while (i < pips.size) {
                val a = pips[i] * 0.52f; val b = pips[i + 1] * 0.52f
                drawCircle(pip.copy(alpha = pip.alpha * (0.55f + 0.45f * nz)), r, Offset(sx(a, b), sy(a, b)))
                i += 2
            }
        }
    }
}

/** How a roll moves: [x] 0 to 1 over the tumble. Returns spin (radians) and lift (shares of the edge). [power] 0..1: how hard it was thrown. */
fun tumbleSpin(x: Float, value: Int, power: Float = 0.5f): Float = if (x >= 1f) 0f else (2.4f + 0.2f * value) * (0.7f + 0.6f * power) * PI.toFloat() * (1f - x).let { it * it * (3 - 2 * it) }
fun tumbleLift(x: Float): Float = if (x >= 1f) 0f else (1f - x) * abs(sin(PI.toFloat() * minOf(1f, x * 1.12f) * 2.5f)) * 0.9f

/** A die that stands still, for small places. */
@Composable
fun StillDie(value: Int, color: Color, pip: Color, side: Dp, modifier: Modifier = Modifier) {
    val cube = remember { Cube() }
    Canvas(modifier.size(side).semantics { contentDescription = if (value in 1..6) "Die shows $value" else "Die not rolled yet" }) {
        drawDie(cube, value, Offset(size.width / 2, size.height * 0.46f), size.minDimension * 0.3f, color, pip, 0f)
    }
}

internal fun hypot(x: Float, y: Float) = sqrt(x * x + y * y)

/** How hard the last throw was, from the gesture: the tumble that follows turns more or less. */
class Throw { var power by mutableFloatStateOf(0.5f) }

/**
 * The die one wants to throw: it lies on a strip of felt. Pressing gathers it into the hand (it sinks and trembles a little,
 * a tick when it is ready), letting go throws it off to the side; a longer hold and a sweep of the finger throw harder.
 * A plain tap throws too. It answers the touch in the next frame; it does not move when nobody touches it.
 */
@Composable
fun ThrowPad(enabled: Boolean, value: Int, body: Color, pip: Color, words: String, hint: String, toss: Throw, modifier: Modifier = Modifier, shaking: Boolean = false, onThrow: () -> Unit) {
    val c = Ui.c
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val gather = remember { Animatable(0f) }
    val out = remember { Animatable(0f) }
    LaunchedEffect(enabled) { if (enabled) { out.snapTo(0f); gather.snapTo(0f) } }
    // Live: the other person's die rattles in their hand before it falls (for as long as their sign lasts).
    val tell = LocalTell.current
    val canNow = rememberUpdatedState(enabled)
    val throwNow = rememberUpdatedState(onThrow)
    val rattle = remember { Animatable(0f) }
    LaunchedEffect(shaking, still) {
        if (!shaking || still) { rattle.snapTo(0f); return@LaunchedEffect }
        while (true) { rattle.animateTo(1f, tween(60)); rattle.animateTo(-1f, tween(90)) }
    }
    val cube = remember { Cube() }
    Row(
        modifier.fillMaxSize().clip(Shape.l).background(body.copy(alpha = if (enabled) 0.16f else 0.07f)).border(1.dp, if (enabled) body else c.line, Shape.l)
            // Keyed on nothing: a room update or a change of [enabled] never cancels a throw already in the hand.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!canNow.value) return@awaitEachGesture
                    down.consume()
                    tap.play(Tap.PICK)
                    tell("shake", 1)
                    val start = down.uptimeMillis
                    scope.launch { gather.snapTo(0.08f); if (!still) { gather.animateTo(1f, tween(650, easing = LinearEasing)); tap.play(Tap.THRESHOLD) } }
                    var sweep = 0f
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { val held = (ch.uptimeMillis - start).coerceAtLeast(0L); toss.power = (0.25f + held / 900f + sweep).coerceIn(0.2f, 1f); break }
                        sweep = (kotlin.math.abs(ch.position.x - down.position.x) / (160.dp.toPx())).coerceAtMost(0.5f)
                        ch.consume()
                    }
                    scope.launch {
                        gather.stop()
                        if (!still) out.animateTo(1f, tween(220, easing = FastOutLinearInEasing))
                    }
                    tap.play(Tap.SEND)
                    throwNow.value()
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = if (enabled) "Roll the die" else words
                role = Role.Button
                if (enabled) onClick("Roll") { toss.power = 0.5f; onThrow(); true } else disabled()
            }
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Canvas(Modifier.fillMaxHeight().padding(vertical = 2.dp).size(46.dp).graphicsLayer {
            val g = gather.value; val o = out.value; val q = rattle.value
            scaleX = 1f - 0.16f * g + 0.1f * o; scaleY = scaleX
            translationX = o * 160.dp.toPx(); alpha = 1f - o
            rotationZ = (if (g > 0f && g < 1f) sin(g * 38f) * 7f * g else 0f) + q * 10f
            translationY = -kotlin.math.abs(q) * 3.dp.toPx()
        }) {
            drawDie(cube, if (value in 1..6) value else 6, Offset(size.width / 2, size.height * 0.46f), size.minDimension * 0.3f, if (enabled || shaking) body else body.copy(alpha = 0.5f), pip, 0.35f)
        }
        val both = lineHigh(Type.titleSmall) + lineHigh(Type.meta) <= 52.dp // the key is no higher: with large letters what it does stands alone, the hint would hang out below
        Column(Modifier.weight(1f)) {
            Whole(if (enabled) "Roll" else words, Type.titleSmall, color = c.text)
            if (hint.isNotEmpty() && both) Whole(hint, Type.meta, color = c.text2)
        }
    }
}
