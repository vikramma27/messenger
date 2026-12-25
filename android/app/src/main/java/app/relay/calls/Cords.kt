package app.relay.calls

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.Motion
import app.relay.ui.Tap
import app.relay.ui.Ui
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import app.relay.ui.thread
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val YOURS = Color(0xFF1A1814)
private val THEIRS = Color(0xFFF8F6F1)

/**
 * Two people, two cords. While it rings they come from two sides and tremble at the face in the middle.
 * When the call begins they twist around each other and hang down from it; the voices decide how wide the braid is.
 * [centre] is the middle of the face, from the top. With [sound] the braid carries the voice itself down from the face.
 */
@Composable
fun Cords(ringing: Boolean, together: Boolean, level: Float, centre: Dp, face: Dp, modifier: Modifier = Modifier, awake: Boolean = true, sound: Voice? = null) {
    val still = Ui.still
    val twist by animateFloatAsState(if (together) 1f else 0f, if (still) androidx.compose.animation.core.snap() else tween(700), label = "twist")
    val voice by animateFloatAsState(level.coerceIn(0f, 1f), tween(130), label = "voice")
    var t by remember { mutableFloatStateOf(0f) }
    // The braid turns only while somebody speaks, and nothing moves when the page cannot be seen.
    val speaking = sound?.speaks ?: (level > 0.02f)
    val said by animateFloatAsState(if (sound?.speaks == true) 1f else 0f, tween(420), label = "said")
    val moving = !still && awake && (ringing || together && speaking)
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        val start = withInfiniteAnimationFrameNanos { it } - (t * 1e9f).toLong(); var last = 0L
        while (true) withInfiniteAnimationFrameNanos { if (it - last > 30_000_000) { t = (it - start) / 1e9f; last = it } } // 30 pictures a second are enough for a cord
    }
    Canvas(modifier.fillMaxSize()) {
        val w = 6.dp.toPx(); val c = Offset(size.width / 2, centre.toPx()); val r = face.toPx() / 2
        val past = sound?.since(System.nanoTime()) ?: 0f
        val wave = (5.dp + 9.dp * voice).toPx(); val pitch = 58.dp.toPx(); val n = 64
        val tremble = if (ringing && moving) 3.dp.toPx() * sin(2 * PI.toFloat() * 3 * t) else 0f
        fun point(side: Int, u: Float): Offset {
            // The path of the ringing cord: from the lower corner in a wide bend to the face.
            val from = Offset(if (side < 0) -10.dp.toPx() else size.width + 10.dp.toPx(), size.height * 0.98f)
            val bend = Offset(c.x + side * size.width * 0.06f, size.height * 0.86f)
            val a = from + (bend - from) * u; val b = bend + (c - bend) * u
            val ring = a + (b - a) * u + Offset(tremble * sin(PI.toFloat() * u) * sin(3 * PI.toFloat() * u) * side, 0f)
            if (twist == 0f) return ring
            val y = size.height + (c.y + r - size.height) * u
            val open = if (sound == null) wave else 5.dp.toPx() + 15.dp.toPx() * said * (if (still) 0.6f else sound.near((y - c.y - r).coerceAtLeast(0f) / 7.dp.toPx() + 1 - past))
            val braid = Offset(c.x + side * open * sin(2 * PI.toFloat() * (size.height - y) / pitch + t * 1.6f), y)
            return ring + (braid - ring) * twist
        }
        fun piece(side: Int, from: Int, to: Int) = Path().apply { for (i in from..to) { val p = point(side, i / n.toFloat()); if (i == from) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        if (twist < 1f) { cord(piece(-1, 0, n), YOURS, w); cord(piece(1, 0, n), THEIRS, w) }
        else {
            // Which cord lies on top changes at every crossing.
            fun over(i: Int): Boolean { val y = size.height + (c.y + r - size.height) * i / n; return sin(PI.toFloat() * (size.height - y) / pitch * 2 + t * 1.6f + PI.toFloat() / 2) > 0 }
            var i = 0
            while (i < n) { val top = over(i); var k = i + 1; while (k < n && over(k) == top) k++; if (top) { cord(piece(1, i, k), THEIRS, w, false); cord(piece(-1, i, k), YOURS, w, false) } else { cord(piece(-1, i, k), YOURS, w, false); cord(piece(1, i, k), THEIRS, w, false) }; i = k }
        }
        drawCircle(THEIRS.copy(alpha = 0.28f), r + 22.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        if (ringing) drawCircle(THEIRS.copy(alpha = 0.16f), r + 44.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        drawCircle(THEIRS, r + 4.dp.toPx(), c)
    }
}

/** The knot between the two buttons: pull it to the side you mean. The buttons do the same, so nobody has to use it. */
@Composable
fun KnotSlide(onLeft: () -> Unit, onRight: () -> Unit, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).clearAndSetSemantics { }) {
    val scope = rememberCoroutineScope()
    val tap = haptics()
    val c = Ui.c
    val far = with(LocalDensity.current) { maxWidth.toPx() / 2 - 28.dp.toPx() }
    val at = remember { Animatable(0f) }
    var told by remember { mutableFloatStateOf(0f) }
    Canvas(Modifier.fillMaxSize().draggable(rememberDraggableState { d ->
        val next = (at.value + d).coerceIn(-far, far)
        if (abs(next) >= far * 0.85f && abs(told) < far * 0.85f) tap.play(Tap.THRESHOLD)
        told = next
        scope.launch { at.snapTo(next) }
    }, Orientation.Horizontal, onDragStopped = { if (at.value <= -far * 0.85f) onLeft() else if (at.value >= far * 0.85f) onRight(); told = 0f; scope.launch { at.animateTo(0f, Motion.tie()) } })) {
        val y = size.height / 2; val x = size.width / 2 + at.value
        thread(Offset(20.dp.toPx(), y), Offset(size.width - 20.dp.toPx(), y), c.lineStrong, 2.dp.toPx())
        drawCircle(c.danger, 5.dp.toPx(), Offset(20.dp.toPx(), y)); drawCircle(c.success, 5.dp.toPx(), Offset(size.width - 20.dp.toPx(), y))
        knot(Offset(x, y), if (at.value < -far * 0.4f) c.danger else if (at.value > far * 0.4f) c.success else c.ink, c.bg, 13.dp.toPx(), ring = 4.dp.toPx())
    }
}
