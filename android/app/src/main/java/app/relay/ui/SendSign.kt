package app.relay.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// ---- the key that sends: a needle with the thread of the chat, on a round piece of cloth
//
// It lies level, its tip toward the way out. Around the rim are twelve stitches: one is sewn for each word that is written. The thread breathes for a few
// seconds after the last letter and then lies still. Pressed, the needle draws back; sent, it shoots out with its thread behind it, and comes in again from
// the other side, threaded anew. Held, it is the hand of a clock and the stitches are its hours. See docs/design/v2/DESIGN.md, 5.8.

/** How large the cloth is that is seen; the finger has more. */
internal val SEND_CLOTH = 44.dp
internal val SEND_TOUCH = 48.dp
/** From the touch until the needle lies there again, in ms. Nothing waits for it. */
internal const val NEEDLE_TRIP = 900f
/** Where the eye of the needle is while it shoots out, in dp from the middle of its cloth; the thread to the words hangs there. */
internal fun eyeAt(t: Float): Float { val go = (t / GONE_AT).coerceIn(0f, 1f); return (SHOT * go * go + EYE) * SEND_CLOTH.value / 84f }
private const val GONE_AT = 230f; private const val BACK_AT = 330f; private const val STITCHES = 12

/** The thread of the chat on the round cloth, which is dark by day and light by night: so the dye of the other time of day is the one that can be seen there. */
internal val sendYarn: Color @Composable @ReadOnlyComposable get() { val c = Ui.c; return (if (c.dark) Day else Night).dyes[c.dyes.indexOf(Ui.dye).coerceAtLeast(0)].solid }

/** How many words [t] has, as far as there are stitches for them. */
internal fun stitches(t: CharSequence): Int { var n = 0; var gap = true; for (ch in t) { if (ch.isWhitespace()) gap = true else if (gap) { gap = false; if (++n == STITCHES) return n } }; return n }

/** What the needle does just now. Only drawing reads it, so a frame costs one small picture. */
@Stable
internal class KeyNeedle {
    /** ms since it was sent; from [NEEDLE_TRIP] on it is back. */ var trip by mutableFloatStateOf(NEEDLE_TRIP)
    /** 0: not there, 1: it lies on the cloth; how many stitches are sewn; how far it is pressed. */ val hereNow get() = here?.value ?: 1f; val sewnNow get() = sewn?.value ?: 0f; val pressNow get() = press?.value ?: 0f
    private var here: State<Float>? = null; private var sewn: State<Float>? = null; private var press: State<Float>? = null
    fun follow(h: Animatable<Float, *>, s: Animatable<Float, *>, p: Animatable<Float, *>) { here = h.asState(); sewn = s.asState(); press = p.asState() }
    /** How far it is a clock, and how far its hand has gone round. */ var clock by mutableFloatStateOf(0f); var hand by mutableFloatStateOf(0f)
    /** The breath of the thread: how strong, and where it is. */ var breath by mutableFloatStateOf(0f); var phase by mutableFloatStateOf(0f)
    val travels get() = trip < NEEDLE_TRIP
    /** How much of it is seen. When nothing is there to send any more, it still comes in once before the microphone takes its place. */
    fun seen(there: Boolean) = if (!travels) gentle(hereNow / 0.4f) else if (there) 1f else 1f - gentle((trip - 700f) / 200f)
    private var way: Job? = null
    /** Out with it, and in again. A second touch begins the way anew. */
    fun shoot(scope: CoroutineScope) { way?.cancel(); trip = 0f; way = scope.launch { val from = withFrameMillis { it }; while (trip < NEEDLE_TRIP) trip = withFrameMillis { (it - from).toFloat() } } }
    /** Something else needs the place: it is back at once. */
    fun stop() { way?.cancel(); trip = NEEDLE_TRIP }
    /** The hand of the clock goes round once, and [then] what it stands for opens. */
    suspend fun goesRound(then: () -> Unit) {
        if (clock > 0f) return
        try { Animatable(0f).animateTo(1f, tween(520)) { hand = value; clock = gentle(value / 0.22f) }; then(); Animatable(1f).animateTo(0f, tween(220)) { clock = value } } finally { clock = 0f; hand = 0f }
    }
    internal val thread = Path(); internal val round = Path(); internal val bend = FloatArray(14)
    init { round.addOval(Rect(Offset.Zero, 42f)) }
}

/**
 * The needle of a key. [there]: something can be sent. [text]: what is written; its words are the stitches, and the thread stirs when the hand rests.
 * It is asked for and not handed in, so that a letter draws the field anew and not the key as well.
 */
@Composable
internal fun rememberNeedle(there: Boolean, pressed: State<Boolean>, text: () -> CharSequence): KeyNeedle {
    val still = Ui.still; val n = remember { KeyNeedle() }; val now by rememberUpdatedState(text); val words by remember { derivedStateOf { stitches(now()) } }
    val here = remember { Animatable(if (there && still) 1f else 0f) }; val sewn = remember { Animatable(if (still) words.toFloat() else 0f) }; val press = remember { Animatable(0f) }
    n.follow(here, sewn, press)
    LaunchedEffect(there) { val to = if (there) 1f else 0f; if (still) here.snapTo(to) else here.animateTo(to, if (there) tween(420, easing = LinearEasing) else tween(140)) }
    LaunchedEffect(still) { snapshotFlow { words }.collectLatest { w -> if (still) sewn.snapTo(w.toFloat()) else sewn.animateTo(w.toFloat(), tween(220)) } } // read here, so that a new word does not go through the whole key anew
    LaunchedEffect(pressed.value) { if (!still) press.animateTo(if (pressed.value) 1f else 0f, Motion.snappy()) }
    // It stirs when the hand rests and not between two letters: a picture for the needle would stand in the way of the one for the next letter. A few seconds
    // later the thread lies still, and no frame is asked for any more.
    LaunchedEffect(still) { snapshotFlow { now().toString() }.collectLatest { t0 ->
        if (still || t0.isEmpty()) { n.breath = 0f; return@collectLatest }
        while (n.breath > 0f) { withFrameMillis { }; n.breath = (n.breath - 0.2f).coerceAtLeast(0f) }
        delay(REST)
        var last = withFrameMillis { it }; var t = 0f
        while (t < BREATH) { val ms = withFrameMillis { it }; val d = (ms - last).coerceIn(0, 50).toFloat(); last = ms; t += d
            n.phase += d * 2 * PI.toFloat() / 2_400f; n.breath = minOf(n.breath + d / 260f, 1f - t / BREATH) }
        n.breath = 0f
    } }
    return n
}
private const val BREATH = 2_600f
/** So long after a letter the hand rests: longer than between two words, or it would stir in every gap and cost a picture for each of its steps. */
private const val REST = 1_600L

// ---- drawn in a box of 88 x 88, whose middle is 0, 0

private val NEEDLE = Path().apply { moveTo(25f, 0f); quadraticTo(2f, -4f, -19f, -4.1f); quadraticTo(-25.5f, -4f, -25.5f, 0f); quadraticTo(-25.5f, 4f, -19f, 4.1f); quadraticTo(2f, 4f, 25f, 0f); close() }
/** The thread at rest, seen from the eye: two bows, and its end. */
private val LOOSE = floatArrayOf(0f, 0f, -4f, 13f, 10f, 20f, 20f, 13f, 27f, 8f, 33f, 10f, 37f, 17f)
private const val EYE = -18.5f
private const val SHOT = 175f
private const val PULLED = 42f

/** The cloth with its stitches and the needle, in the middle of this place. [k]: how much of the needle there is to be seen. [out], [outYarn]: its colours where it has left the cloth. */
internal fun DrawScope.needleKey(n: KeyNeedle, cloth: Color, mark: Color, yarn: Color, out: Color, outYarn: Color, k: Float) {
    val r = SEND_CLOTH.toPx() / 2; val u = r / 42f; val m = center
    drawCircle(cloth, r, m)
    if (k <= 0f) return
    val c = n.clock; val turned = layoutDirection == LayoutDirection.Rtl
    withTransform({ translate(m.x, m.y); scale(if (turned) -u else u, u, Offset.Zero) }) {
        for (i in 0 until STITCHES) {
            val a = (i - 3) * PI.toFloat() / 6; val x = cos(a); val y = sin(a)
            val lit = (n.sewnNow - i).coerceIn(0f, 1f); val past = if (n.hand * STITCHES > (i + 9) % STITCHES) c else 0f
            // A stitch runs along the rim; as an hour it points to the middle.
            val along = 4.6f * (1 - c); val inward = (if (i % 3 == 0) 4.4f else 2.6f) * c
            val p = Offset(x * 35.5f, y * 35.5f); val d = Offset(-y * along + x * inward, x * along + y * inward)
            drawLine(mark, p - d, p + d, 2.2f, StrokeCap.Round, alpha = 0.30f * k * (1 - maxOf(lit, past)))
            val on = maxOf(lit * (1 - c), past); if (on > 0f) drawLine(yarn, p - d, p + d, 2.6f, StrokeCap.Round, alpha = on * k)
        }
        // Where it is: on its way out, not there, on its way in, or at rest. [pull]: how straight the thread is drawn behind it.
        val t = n.trip; val x: Float; val pull: Float
        if (t < BACK_AT) { val go = (t / GONE_AT).coerceAtMost(1f); x = SHOT * go * go - 3.5f * n.pressNow * (1 - go); pull = swift(t / 90f) }
        else { val come = if (n.travels) (t - BACK_AT) / 400f else n.hereNow; x = -92f * (1 - swift(come)) - 3.5f * n.pressNow; pull = 1f - gentle((come - 0.55f) / 0.45f) }
        if (t in GONE_AT..BACK_AT) return@withTransform
        val b = n.breath
        n.thread.rewind()
        for (i in 0..6) {
            val far = i / 6f; val sway = b * far * sin(n.phase - i * 0.55f)
            val px = mid(LOOSE[2 * i] + 0.9f * sway, -PULLED * far, pull) + EYE; val py = mid(LOOSE[2 * i + 1] * (1f - 0.30f * n.pressNow) + 2.1f * sway, 0f, pull)
            n.bend[2 * i] = px; n.bend[2 * i + 1] = py
        }
        val q = n.bend; n.thread.moveTo(q[0], q[1]); n.thread.cubicTo(q[2], q[3], q[4], q[5], q[6], q[7]); n.thread.cubicTo(q[8], q[9], q[10], q[11], q[12], q[13])
        fun body(color: Color, hole: Color, thread: Color, k: Float) = withTransform({ translate(x, 0f) }) {
            val stroke = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(n.thread, thread, (1f - c) * k, stroke) // behind the needle, and out of its eye over the edge
            drawPath(NEEDLE, color, k); drawOval(hole, Offset(EYE - 4f, -1.7f), Size(8f, 3.4f), k)
            if (pull < 0.6f) drawLine(thread, Offset(q[0], q[1]), Offset(at(q, 0, 0.2f), at(q, 1, 0.2f)), 3f, StrokeCap.Round, alpha = (1f - c) * k)
            else drawLine(thread, Offset(q[0], q[1]), Offset(q[0] - 9f, 0f), 3f, StrokeCap.Round, alpha = (1f - c) * k)
        }
        rotate(360f * n.hand, Offset.Zero) {
            clipPath(n.round) { body(mark, cloth, yarn, k) }
            if (t < GONE_AT && t > 0f) clipPath(n.round, ClipOp.Difference) { body(out, outYarn, outYarn, k * (1f - gentle((x - 60f) / 90f))) }
        }
    }
}
/** One coordinate of the first bow of the thread. */
private fun at(q: FloatArray, xy: Int, t: Float): Float { val s = 1 - t; return s * s * s * q[xy] + 3 * s * s * t * q[2 + xy] + 3 * s * t * t * q[4 + xy] + t * t * t * q[6 + xy] }

/** The round key that sends, wherever something is written or chosen. [text]: what is written. [sign]: another picture in its place, such as the one that stops. */
@Composable
internal fun SendKey(label: String, modifier: Modifier = Modifier, text: String = "", enabled: Boolean = true, action: String = label, @DrawableRes sign: Int? = null, high: Dp = 52.dp, onClick: () -> Unit) {
    val c = Ui.c; val still = Ui.still; val yarn = sendYarn; val dye = Ui.dye.solid; val scope = rememberCoroutineScope()
    val touch = remember { MutableInteractionSource() }; val down = touch.collectIsPressedAsState()
    val n = rememberNeedle(true, down) { text }
    Box(modifier.size(SEND_TOUCH, high).clickable(touch, ripple(false, SEND_CLOTH / 2), enabled, action, Role.Button) { if (!still && sign == null) n.shoot(scope); onClick() }.semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.graphicsLayer { val s = 1f - 0.07f * n.pressNow; scaleX = s; scaleY = s }.size(SEND_CLOTH).drawBehind {
            if (enabled) needleKey(n, c.ink, c.onInk, yarn, c.ink, dye, if (sign == null) 1f else 0f) else needleKey(n, c.surface3, c.text3, c.text3, c.text3, c.text3, if (sign == null) 1f else 0f)
        }, Alignment.Center) { if (sign != null) Glyph(sign, size = 22.dp, tint = if (enabled) c.onInk else c.text3) }
    }
}
