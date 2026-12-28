package app.relay.ui

import android.content.Context
import android.graphics.RuntimeShader
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.R
import app.relay.core.Mark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** The thread itself: cream on every cloth, in both themes. */
internal val CREAM = Color(0xFFF8F6F1)
private val INK = Color(0xFF1A1814)
private const val N = 112 // points of the thread: two runs of 56
private const val TAG = 112 // dp, the radius the tag is drawn at before it is scaled
private const val FINGER = 54 // dp, the smallest radius of a tag that a finger can draw on

// ---- where things stand in each chapter

/**
 * One pose of the scene, in pixels of the screen. The thread runs from A (off the left edge) to M and on to the tip T;
 * [ma] and [ta] are the directions it runs through M and T, in degrees (0 right, 90 down).
 * G is the tag (your mark) or, while restoring, the spool. N is the bottom-left corner of the words on the cloth.
 */
internal class Pose(
    val ax: Float, val ay: Float, val mx: Float, val my: Float, val ma: Float, val tx: Float, val ty: Float, val ta: Float,
    val gx: Float, val gy: Float, val gr: Float, val nx: Float, val ny: Float, val nk: Float, val depth: Float, val phone: Rect, val ft: Float,
)

internal fun poseOf(s: Story, fw: Float, fh: Float, ft: Float, sw: Float, sh: Float, dp: Float, fs: Float): Pose {
    val low = fh - 32 * dp // the paper panel covers the frame from here
    val avail = (low - ft).coerceAtLeast(110 * dp)
    val left = -18 * dp
    val words = (64 * dp * fs).coerceAtMost(128 * dp)
    val ph = phoneRect(fw, ft + 96 * dp, low - 16 * dp, dp)
    val avX = 46 * dp; val avY = ft + 42 * dp; val avR = 26 * dp
    fun pose(ax: Float, ay: Float, mx: Float, my: Float, ma: Float, tx: Float, ty: Float, ta: Float, gx: Float = tx, gy: Float = ty, gr: Float = 0f, nx: Float = 24 * dp, ny: Float = low - 20 * dp, nk: Float = 1f, depth: Float = 0f) =
        Pose(ax, ay, mx, my, ma, tx, ty, ta, gx, gy, gr, nx, ny, nk, depth, ph, ft)
    return when (s.chapter) {
        Chapter.BEGIN -> {
            // Between the clock and the name. On a low phone little is left there: the thread runs across it, and never through the letters.
            val free = low - 20 * dp - words - (if (s.who != null) (24 * dp * fs).coerceAtMost(40 * dp) else 0f) - ft
            if (free < 0.5f * avail + 48 * dp) pose(left, ft + 0.12f * free, 0.40f * fw, ft + 0.42f * free, 3f, 0.72f * fw, ft + 0.22f * free, -4f)
            else pose(left, ft + 0.40f * avail, 0.40f * fw, ft + 0.20f * avail, -8f, 0.76f * fw, ft + 0.50f * avail, 128f)
        }
        Chapter.INVITE, Chapter.PASTE -> pose(left, ft + 0.16f * avail, 0.34f * fw, ft + 0.30f * avail, 38f, 0.54f * fw, fh + 40 * dp, 90f, depth = 150 * dp)
        Chapter.MARK -> {
            val tagTop = ft + 34 * dp
            val wordsTop = low - 18 * dp - if (s.drawing) 0f else words // while it is drawn on, the tag has the cloth to itself
            val r = minOf((wordsTop - 16 * dp - tagTop) / 2, fw * (if (s.drawing) 0.36f else 0.30f), TAG * dp)
            if (r >= FINGER * dp) pose(left, ft + 0.10f * avail, fw / 2, tagTop - 10 * dp, 90f, fw / 2, tagTop - 10 * dp, 90f, fw / 2, tagTop + r, r, depth = 280 * dp)
            else {
                val q = ((low - ft - 44 * dp) / 2).coerceIn(26 * dp, 78 * dp)
                val gx = 24 * dp + q; val gy = ft + 30 * dp + q
                pose(left, ft + 8 * dp, gx, gy - q - 10 * dp, 90f, gx, gy - q - 10 * dp, 90f, gx, gy, q, gx + q + 18 * dp, gy + words * 0.3f, 0.6f, 280 * dp)
            }
        }
        Chapter.RESTORE -> {
            val r = minOf(0.19f * fw, 0.19f * avail, 70 * dp)
            val gx = fw * 0.46f; val gy = ft + 0.38f * avail
            pose(left, gy - 0.35f * r, gx + 0.62f * r, gy + 1.02f * r, 78f, gx + 0.9f * r, low - 14 * dp, 92f, gx, gy, r, depth = 280 * dp)
        }
        Chapter.LINK -> {
            val y = ft + 0.46f * avail
            pose(left, y - 40 * dp, 0.24f * fw, y - 26 * dp, 18f, if (s.check != null) fw / 2 - 9 * dp else 0.40f * fw, y, 0f, fw / 2, y, 0f, depth = 280 * dp)
        }
        Chapter.REACH -> {
            val w = ph.width; val h = ph.height; val cx = ph.center.x
            val (tx, ty, ta) = when (s.station) {
                0 -> Triple(cx, ph.top + 0.11f * h, 90f)
                1 -> Triple(cx - 0.12f * w, ph.top + 0.47f * h, -50f)
                2 -> Triple(cx, ph.bottom - 0.08f * h, 90f)
                3 -> Triple(cx, ph.top + 0.47f * h, 90f)
                else -> Triple(0.30f * fw, low - 10 * dp, 96f)
            }
            pose(left, avY - 4 * dp, avX, avY, 62f, tx, ty, ta, avX, avY, avR, avX + avR + 14 * dp, avY + 15 * dp * fs.coerceAtMost(1.6f), 0.42f, (440 + 130 * s.station) * dp)
        }
        Chapter.LAND -> pose(left, avY, avX, avY, 62f, 0.3f * fw, low, 96f, sw - 28 * dp, ft + 32 * dp, 19 * dp, avX + avR + 14 * dp, avY + 15 * dp, 0.42f, 1100 * dp)
    }
}

/** The phone drawn in the scene, where it shows what a permission does. */
private fun phoneRect(fw: Float, top: Float, bottom: Float, dp: Float): Rect {
    val h = ((bottom - top) * 0.92f).coerceIn(70 * dp, 520 * dp); val w = h * 0.52f; val cx = fw * 0.58f
    val t = top + ((bottom - top) - h).coerceAtLeast(0f) * 0.4f
    return Rect(cx - w / 2, t, cx + w / 2, t + h)
}

// ---- what moves

/** Every moving value of the scene. Drawing reads them, so a change repaints without composing anything again. */
@Stable
internal class Live(val scope: CoroutineScope, introAt: Float) {
    var pose by mutableStateOf<Pose?>(null)
    var clothDye = 0
    lateinit var ax: State<Float>; lateinit var ay: State<Float>; lateinit var mx: State<Float>; lateinit var my: State<Float>; lateinit var ma: State<Float>
    lateinit var tx: State<Float>; lateinit var ty: State<Float>; lateinit var ta: State<Float>
    lateinit var gx: State<Float>; lateinit var gy: State<Float>; lateinit var gr: State<Float>
    lateinit var nx: State<Float>; lateinit var ny: State<Float>; lateinit var nk: State<Float>; lateinit var depth: State<Float>
    lateinit var appA: State<Float>; lateinit var nameA: State<Float>; lateinit var tagA: State<Float>; lateinit var tongueA: State<Float>
    lateinit var spoolA: State<Float>; lateinit var linkA: State<Float>; lateinit var inviteA: State<Float>; lateinit var bow: State<Float>
    lateinit var cloth: State<Color>
    lateinit var vis: List<State<Float>>; lateinit var tied: List<State<Float>>
    val intro = Animatable(introAt)
    val land = Animatable(0f)
    /** Where the empty list of chats will draw its loose loop (from the list laid out under the last frame); below zero until known. */
    var loopTop by mutableFloatStateOf(-1f)
    var loopHigh by mutableIntStateOf(0)
    val ripple = Animatable(0f)
    var origin by mutableStateOf(Offset.Zero)
    val px = Animatable(0f); val py = Animatable(0f)
    val play = Animatable(1f)
    val shake = Animatable(0f)
    var spin by mutableFloatStateOf(0f)
    var skips by mutableIntStateOf(0)
    var touches by mutableIntStateOf(0)
    private val wagT = Animatable(9f)
    private var wagAmp by mutableFloatStateOf(0f)

    val rise: State<Float> = derivedStateOf { ease((intro.value - 0.42f) / 0.45f) }
    val flood get() = ease((intro.value - 0.04f) / 0.42f)
    val untie get() = ((intro.value - 0.14f) / 0.62f).coerceIn(0f, 1f)

    /** How far the end of the thread is off its line now, as a share of the widest swing. A wagtail's tail: quick, then still. */
    /** Time since the last wag began, in seconds; past 1.3 the end is still. */
    val wagging get() = wagT.value
    fun wag(): Float { val t = wagT.value; return if (t >= 1.3f) 0f else wagAmp * exp(-3.4f * t) * sin(2 * PI.toFloat() * 4.4f * t) }
    suspend fun wag(a: Float) { wagAmp = a; wagT.snapTo(0f); wagT.animateTo(1.3f, tween(1300, easing = LinearEasing)) }
    /** Where the swing takes the tip, in pixels. */
    fun wagOffset(px: Float): Offset { val r = ta.value * DEG; return Offset(-sin(r), cos(r)) * (wag() * px) }

    fun skip() { skips++; scope.launch { intro.snapTo(1f) }; scope.launch { play.snapTo(1f) } }
}

private const val DEG = (PI / 180).toFloat()
internal fun ease(u: Float): Float { val v = 1 - u.coerceIn(0f, 1f); return 1 - v * v * v }

/** A value that travels to its target on a spring, jumps there when motion is off, and lands at once when the scene is touched. */
@Composable
private fun glide(target: Float, go: Boolean, skips: Int, stiff: Float = 140f, damp: Float = 0.86f): State<Float> {
    val a = remember { Animatable(target) }
    val now by rememberUpdatedState(target)
    LaunchedEffect(target, go) { if (go) a.animateTo(target, spring(damp, stiff)) else a.snapTo(target) }
    LaunchedEffect(skips) { if (skips > 0) a.snapTo(now) }
    return a.asState()
}

@Composable
internal fun rememberLive(s: Story, pose: Pose, measured: Boolean, sound: Chime?, t: Turns): Live {
    val still = Ui.still
    val scope = rememberCoroutineScope()
    var played by rememberSaveable { mutableStateOf(false) }
    val fresh = !still && !played && s.chapter == Chapter.BEGIN
    val l = remember { Live(scope, if (fresh) 0f else 1f) }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(measured) { if (measured) { withFrameNanos { }; armed = true } }
    val go = armed && !still
    SideEffect { l.pose = pose }
    val k = l.skips
    l.ax = glide(pose.ax, go, k); l.ay = glide(pose.ay, go, k)
    l.mx = glide(pose.mx, go, k, 120f); l.my = glide(pose.my, go, k, 120f); l.ma = glide(pose.ma, go, k, 120f)
    l.tx = glide(pose.tx, go, k, 150f, 0.74f); l.ty = glide(pose.ty, go, k, 150f, 0.74f); l.ta = glide(pose.ta, go, k, 150f, 0.8f)
    l.gx = glide(pose.gx, go, k, 130f, 0.8f); l.gy = glide(pose.gy, go, k, 130f, 0.8f); l.gr = glide(pose.gr, go, k, 160f, 0.7f)
    l.nx = glide(pose.nx, go, k, 160f); l.ny = glide(pose.ny, go, k, 160f); l.nk = glide(pose.nk, go, k, 160f)
    l.depth = glide(pose.depth, go, k, 40f, 1f)
    val ch = s.chapter
    l.appA = glide(if (ch == Chapter.BEGIN) 1f else 0f, go, k, 260f, 1f)
    l.nameA = glide(if (ch == Chapter.MARK && !s.drawing || ch == Chapter.REACH) 1f else 0f, go, k, 260f, 1f)
    l.tagA = glide(if (ch == Chapter.MARK || ch == Chapter.REACH || ch == Chapter.LAND) 1f else 0f, go, k, 260f, 1f)
    l.tongueA = glide(if (ch == Chapter.BEGIN || ch == Chapter.INVITE || ch == Chapter.PASTE || ch == Chapter.LINK) 1f else 0f, go, k, 260f, 1f)
    l.spoolA = glide(if (ch == Chapter.RESTORE) 1f else 0f, go, k, 220f, 1f)
    l.linkA = glide(if (ch == Chapter.LINK) 1f else 0f, go, k, 220f, 1f)
    l.inviteA = glide(if (s.who != null && (ch == Chapter.MARK || ch == Chapter.BEGIN)) 1f else 0f, go, k, 220f, 1f)
    l.bow = glide(if (ch == Chapter.REACH && s.station == 2 && !s.allowed[2]) 1f else 0f, go, k, 110f, 0.55f)
    l.vis = List(5) { i -> glide(if (ch == Chapter.REACH && s.station == i) 1f else 0f, go, k, 240f, 1f) }
    l.tied = List(4) { i -> glide(if (s.allowed[i]) 1f else 0f, go, k, 420f, 0.5f) }
    l.clothDye = if (ch == Chapter.MARK || ch == Chapter.REACH || ch == Chapter.LAND) s.dye else 0
    l.cloth = animateColorAsState(Ui.c.dyes[l.clothDye].cloth, if (go) tween(650) else snap(), label = "cloth")

    LaunchedEffect(Unit) {
        if (!fresh) { l.intro.snapTo(1f); played = true; return@LaunchedEffect }
        try { l.intro.animateTo(1f, tween(1700, easing = LinearEasing)) } catch (x: CancellationException) { if (!currentCoroutineContext().isActive) throw x }
        played = true
        sound?.play(0)
        l.wag(1f)
    }
    // Now and then the loose end wags, a few times only, and never while the app is not on screen.
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ch, go, l.touches) {
        if (ch != Chapter.BEGIN || !go) return@LaunchedEffect
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) { delay(2_400); repeat(3) { l.wag(0.7f); delay(1_500) } }
    }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(s.name, s.dye, s.drawn) { if (!typed) typed = true else if (go) l.wag(0.45f) }
    LaunchedEffect(s.taken) { if (s.taken && go) { l.shake.snapTo(1f); l.shake.animateTo(0f, spring(0.22f, 900f)) } }
    LaunchedEffect(ch, s.station) { if (ch == Chapter.REACH && go) { l.play.snapTo(0f); l.play.animateTo(1f, tween(1500, easing = LinearEasing)) } else l.play.snapTo(1f) }
    LaunchedEffect(s.busy, go) {
        if (!s.busy || !go) return@LaunchedEffect
        val t0 = withFrameNanos { it }; var last = 0L
        while (true) withFrameNanos { if (it - last >= 33_000_000L) { l.spin = (it - t0) / 1e9f; last = it } } // 30 pictures a second are enough to spin a thread
    }
    LaunchedEffect(ch) {
        if (ch != Chapter.LAND) { l.land.snapTo(0f); return@LaunchedEffect }
        sound?.play(s.dye)
        if (go) try { l.land.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) } catch (x: CancellationException) { if (!currentCoroutineContext().isActive) throw x }
        l.land.snapTo(1f)
        t.landed()
    }
    LaunchedEffect(l.skips) { if (l.skips > 0 && ch == Chapter.LAND) l.land.snapTo(1f) }
    return l
}

// ---- the scene

private const val SCENE = """
uniform float2 uSize; layout(color) uniform half4 uDye; uniform float uDensity; uniform float2 uLight; uniform float uRipple; uniform float uPhase; uniform float2 uOrigin; uniform float uDepth;
float hash(float n) { return fract(sin(n) * 43758.5453); }
half4 main(float2 p) {
    float2 d = p - uOrigin; float r = length(d);
    float w = uRipple * sin(r * 0.045 - uPhase) * exp(-r * 0.004);
    float2 dir = r > 0.001 ? d / r : float2(0.0);
    float2 q = p + dir * w * 6.0 + float2(0.0, uDepth);
    float2 g = q * uDensity; float2 cell = floor(g); float2 f = fract(g);
    float over = mod(cell.x + cell.y, 2.0);
    float warp = smoothstep(0.0, 0.25, f.x) * (1.0 - smoothstep(0.75, 1.0, f.x));
    float weft = smoothstep(0.0, 0.25, f.y) * (1.0 - smoothstep(0.75, 1.0, f.y));
    float thread = mix(weft, warp, over);
    float slub = (hash(mod(cell.x, 512.0) * 17.0 + mod(cell.y, 512.0) * 3.0) - 0.5) * 0.06;
    float shade = 0.90 + 0.10 * thread + slub;
    float s = 1.0 - distance(p / uSize, uLight) * 1.2;
    shade *= 0.86 + 0.14 * smoothstep(0.0, 1.0, s) + 0.04 * w;
    shade = clamp(shade, 0.76, 1.0);
    return half4(uDye.rgb * half(shade), 1.0);
}
"""

@RequiresApi(33)
private class SceneWeave { val shader = RuntimeShader(SCENE); val brush = ShaderBrush(shader) }

/** The cloth, the thread and what it shows. Decorative for a screen reader: the panel says all of it in words. */
@Composable
internal fun Scene(s: Story, l: Live, modifier: Modifier) {
    val c = Ui.c
    val still = Ui.still
    val tap = haptics()
    // Some builds of Android refuse the shader; plain cloth with a soft light is the fallback.
    val weave = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { SceneWeave() }.getOrNull() else null }
    Spacer(modifier.clearAndSetSemantics { }.pointerInput(s.chapter, still) {
        awaitEachGesture {
            val down = awaitFirstDown()
            l.skip(); l.touches++
            if (still) return@awaitEachGesture
            val tip = Offset(l.tx.value, l.ty.value)
            if (s.chapter == Chapter.BEGIN && (down.position - tip).getDistance() < 100.dp.toPx()) {
                // The loose end can be pulled about a little, and wags when let go.
                tap.play(Tap.PICK); down.consume()
                val reach = 80.dp.toPx()
                do {
                    val e = awaitPointerEvent(); val ch = e.changes.first()
                    if (ch.pressed) { var o = ch.position - down.position; val d = o.getDistance(); if (d > reach) o *= reach / d; l.scope.launch { l.px.snapTo(o.x); l.py.snapTo(o.y) }; ch.consume() }
                } while (e.changes.any { it.pressed })
                l.scope.launch { l.px.animateTo(0f, spring(0.42f, 260f)) }
                l.scope.launch { l.py.animateTo(0f, spring(0.42f, 260f)) }
                l.scope.launch { l.wag(0.8f) }
            } else {
                l.origin = down.position
                l.scope.launch { l.ripple.snapTo(1f); l.ripple.animateTo(0f, tween(1600)) }
            }
        }
    }.drawWithCache {
        val dp = density
        val w = 7 * dp
        val pts = FloatArray(N * 2)
        val knot = knotPoints(size.width / 2, size.height / 2, 17 * dp)
        val tied = Knot.running(size.width / 2, size.height / 2, 17 * dp, w, size.width / 2 - 3.6f * 17 * dp, size.width / 2 + 3.6f * 17 * dp).whole
        val loop = loopPoints(size.width, l.loopTop.takeIf { it >= 0f } ?: ((l.pose?.ft ?: 0f) + 282 * dp), if (l.loopHigh > 0) l.loopHigh.toFloat() else 128 * dp, dp); val curl = Curl(loop)
        val one = Path(); val two = Path(); val other = Path()
        val main = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shade = Stroke(1.1f * w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val plies = Array(8) { k -> Stroke(0.8f * w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.16f * w, 0.46f * w), k * 0.62f * w / 8), cap = StrokeCap.Butt) }
        val dashed = Stroke(0.62f * w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * dp, 9 * dp)))
        val thin = Stroke(2 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val ring = Stroke(2.5f * dp)
        val dash2 = Stroke(2 * dp, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * dp, 6 * dp)))
        val light = Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)), Offset(size.width * 0.35f, size.height * 0.25f), size.maxDimension)
        val glow = c.dyes[s.dye].solid.let { Brush.verticalGradient(listOf(it.copy(alpha = 0.18f), it.copy(alpha = 0.065f), it.copy(alpha = 0f)), 0f, 28 * dp) }
        val cover = hypot(size.width, size.height) / 2 + 12 * dp
        onDrawBehind {
            val cloth = l.cloth.value
            val pose = l.pose
            val land = ease(l.land.value)
            val flood = l.flood
            // the cloth: it floods out of the knot of the splash, and lifts away at the end
            drawRect(c.bg)
            val lx = l.tx.value; val ly = l.ty.value
            fun weaveBrush(): Brush? {
                if (Build.VERSION.SDK_INT < 33) return null
                val sh = weave?.shader ?: return null
                sh.setFloatUniform("uSize", size.width, size.height); sh.setColorUniform("uDye", cloth.toArgb()); sh.setFloatUniform("uDensity", 1f / (3 * dp))
                sh.setFloatUniform("uLight", (lx / size.width).coerceIn(0f, 1f), (ly / size.height).coerceIn(0f, 1f)); sh.setFloatUniform("uRipple", l.ripple.value * 0.9f)
                sh.setFloatUniform("uPhase", (1 - l.ripple.value) * 12f); sh.setFloatUniform("uOrigin", l.origin.x, l.origin.y); sh.setFloatUniform("uDepth", l.depth.value)
                return weave.brush
            }
            val b = weaveBrush()
            val clothH = size.height * (1 - land)
            if (flood < 1f) { val r = cover * flood; val at = Offset(size.width / 2, size.height / 2); if (b != null) drawCircle(b, r, at) else drawCircle(cloth, r, at) }
            else if (clothH > 0f) { if (b != null) drawRect(b, size = Size(size.width, clothH)) else { drawRect(cloth, size = Size(size.width, clothH)); drawRect(light, size = Size(size.width, clothH)) } }
            // at night the cloth throws the light of its dye on the page below its hem, while it falls and when it hangs, as everywhere in the app
            if (c.dark && flood >= 1f && land > 0f && clothH > 0f) translate(0f, clothH) { drawRect(glow, size = Size(size.width, 28 * dp)) }

            // the thread's line
            val tipX = l.tx.value + l.px.value; val tipY = l.ty.value + l.py.value
            val mX = l.mx.value + l.px.value * 0.25f; val mY = l.my.value + l.py.value * 0.25f
            val aX = l.ax.value; val aY = l.ay.value
            val am = hypot(mX - aX, mY - aY); val mt = hypot(tipX - mX, tipY - mY)
            val mr = l.ma.value * DEG; val tr = l.ta.value * DEG
            val bowPx = l.bow.value * (pose?.phone?.width ?: 0f) * 0.42f
            val nx = -sin(tr) * bowPx; val ny = cos(tr) * bowPx
            cubic(pts, 0, aX, aY, aX + am * 0.42f, aY, mX - cos(mr) * am * 0.38f, mY - sin(mr) * am * 0.38f, mX, mY)
            cubic(pts, N / 2, mX, mY, mX + cos(mr) * mt * 0.38f + nx, mY + sin(mr) * mt * 0.38f + ny, tipX - cos(tr) * mt * 0.38f + nx, tipY - sin(tr) * mt * 0.38f + ny, tipX, tipY)
            // the swing of the loose end, by length from the tip, so a run of no length cannot stick out
            val wagPx = 16 * dp; val wo = l.wagOffset(wagPx)
            if (wo != Offset.Zero) {
                var total = 0f; for (i in 1 until N) total += hypot(pts[2 * i] - pts[2 * i - 2], pts[2 * i + 1] - pts[2 * i - 1])
                var run = 0f
                for (i in 0 until N) { if (i > 0) run += hypot(pts[2 * i] - pts[2 * i - 2], pts[2 * i + 1] - pts[2 * i - 1]); val f = if (total <= 0f) 1f else ((run / total - 0.6f) / 0.4f).coerceAtLeast(0f); pts[2 * i] += wo.x * f * f; pts[2 * i + 1] += wo.y * f * f }
            }
            val untie = l.untie
            if (untie < 1f) for (i in 0 until N) { val sh = i / (N - 1f); val e = ease(((untie - 0.4f * (1 - sh)) / 0.6f)); pts[2 * i] = knot[2 * i] + (pts[2 * i] - knot[2 * i]) * e; pts[2 * i + 1] = knot[2 * i + 1] + (pts[2 * i + 1] - knot[2 * i + 1]) * e }
            if (land > 0f) curl.bend(pts, land)
            one.reset(); two.reset()
            one.moveTo(pts[0], pts[1]); for (i in 1 until N / 2) one.lineTo(pts[2 * i], pts[2 * i + 1])
            two.moveTo(pts[N - 2], pts[N - 1]); for (i in N / 2 until N) two.lineTo(pts[2 * i], pts[2 * i + 1])
            val color = lerp(lerp(c.dyes[0].solid, CREAM, flood), c.dyes[s.dye].solid, land)
            val ply = Color.Black.copy(alpha = 0.13f)
            val phase = plies[(l.spin * 10).toInt().mod(8)]
            // While it lands it becomes as thin as the thread of the list, which goes on from here.
            val thick = if (land > 0f) w + ((if (l.loopHigh > 0) looseWide(l.loopHigh.toFloat(), dp) else w) - w) * land else w
            val body = if (thick == w) main else Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round); val below = if (thick == w) shade else Stroke(1.1f * thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val turns = if (thick == w) phase else Stroke(0.8f * thick, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.16f * thick, 0.46f * thick), (l.spin * 10).toInt().mod(8) * 0.62f * thick / 8), cap = StrokeCap.Butt)
            fun rope(p: Path, k: Color = color) {
                translate(0.35f * thick, 0.6f * thick) { drawPath(p, Color.Black.copy(alpha = 0.16f * k.alpha), style = below) }
                drawPath(p, k, style = body); drawPath(p, ply.copy(alpha = ply.alpha * k.alpha), style = turns)
            }
            val v = l.vis
            val reach = s.chapter == Chapter.REACH
            // what the thread shows inside the phone, under the thread
            if (pose != null) for (i in 0..3) if (v[i].value > 0.01f) vignette(i, v[i].value, l.play.value, l.tied[i].value, pose.phone, cloth, c.dyes[s.dye].solid, c.dark, pts, w, thin, dash2, other, main, shade, ring)

            if (untie < 0.03f) tied.forEach { rope(it) }
            else {
                if (s.problem != null && (s.chapter == Chapter.MARK || s.chapter == Chapter.RESTORE)) drawPath(one, color, style = dashed) else rope(one)
                val future = (reach && (s.station == 4 || (s.station == 2 && l.tied[2].value < 0.5f)))
                if (future && land < 0.5f) drawPath(two, color, style = dashed) else rope(two)
            }
            // the frayed end of a loose thread: two plies coming apart
            val ta2 = l.tongueA.value * untie
            if (ta2 > 0.02f && land == 0f) {
                val ex = pts[2 * N - 2]; val ey = pts[2 * N - 1]; val dx = ex - pts[2 * N - 6]; val dy = ey - pts[2 * N - 5]; val dl = hypot(dx, dy).coerceAtLeast(0.1f)
                val ux = dx / dl; val uy = dy / dl; val len = 15 * dp
                for (q in 0..1) { val a = 0.36f * (2 * q - 1); val rx = ux * cos(a) - uy * sin(a); val ry = ux * sin(a) + uy * cos(a); drawLine(color.copy(alpha = ta2), Offset(ex, ey), Offset(ex + rx * len, ey + ry * len), 3.2f * dp, StrokeCap.Round) }
            }
            // the end talks: every wag throws three short stitches off it, like words, and they fade
            val wt = l.wagging
            if (ta2 > 0.02f && land == 0f && wt < 0.9f && s.chapter == Chapter.BEGIN) {
                val ex = pts[2 * N - 2]; val ey = pts[2 * N - 1]; val f = ease(wt / 0.9f)
                for (j in 0 until 3) {
                    val a = (l.ta.value - 34f + j * 34f) * DEG; val d0 = 16 * dp + 30 * dp * f; val len = 9 * dp * (1 - 0.5f * f)
                    val ox = cos(a); val oy = sin(a)
                    drawLine(color.copy(alpha = ta2 * (1 - f)), Offset(ex + ox * d0, ey + oy * d0), Offset(ex + ox * (d0 + len), ey + oy * (d0 + len)), 3 * dp, StrokeCap.Round)
                }
            }
            // the invitation: the other person's thread already hangs there, waiting to be tied
            val inv = l.inviteA.value
            if (inv > 0.02f) {
                val ex = l.gx.value + l.gr.value * 0.78f + 18 * dp; val ey = l.gy.value - l.gr.value * 0.82f - 6 * dp
                val sx = size.width + 20 * dp; val sy = (if (s.chapter == Chapter.BEGIN) l.my.value else l.ay.value) + 8 * dp
                val fx = if (s.chapter == Chapter.BEGIN) l.tx.value + 34 * dp else ex; val fy = if (s.chapter == Chapter.BEGIN) l.ty.value - 30 * dp else ey
                other.reset(); other.moveTo(sx, sy); other.cubicTo(sx - 90 * dp, sy, fx + 40 * dp, fy - 50 * dp, fx, fy)
                drawPath(other, CREAM.copy(alpha = 0.7f * inv), style = dashed)
                tie(Offset(fx, fy), CREAM.copy(alpha = inv), cloth, 6 * dp, open = true, ring = ring)
            }
            // linking: a thread comes from the other phone to meet yours
            val lk = l.linkA.value
            if (lk > 0.02f) {
                val cx = l.gx.value; val y = l.ty.value; val ox = 2 * cx - l.tx.value
                other.reset(); other.moveTo(size.width + 20 * dp, y - 40 * dp); other.cubicTo(size.width * 0.82f, y - 40 * dp, ox + 50 * dp, y, ox, y)
                rope(other, CREAM.copy(alpha = 0.72f * lk))
                if (s.check != null) tie(Offset(cx, y), CREAM.copy(alpha = lk), cloth, 8 * dp, open = true, ring = ring)
            }
            // restoring: the backup is a spool; each finished group of the recovery key ties one knot
            val sp = l.spoolA.value
            if (sp > 0.02f) {
                spool(l.gx.value, l.gy.value, l.gr.value, sp, s.chosen, if (s.busy) l.spin else 0f, cloth, thin, dash2)
                if (s.chosen) for (k in 0 until 6) { val i = N / 2 + 8 + k * 8; tie(Offset(pts[2 * i], pts[2 * i + 1]), CREAM.copy(alpha = sp), cloth, (if (k < s.groups) 6.5f else 5f) * dp, open = k >= s.groups, ring = ring) }
            }
            // five knots for what is asked later; on a small phone there is no room between your mark and the paper, and they would lie on each other
            val room4 = ((l.ty.value - l.gy.value - l.gr.value - 40 * dp) / (40 * dp)).coerceIn(0f, 1f)
            if (reach && s.station == 4 && room4 > 0f) for (k in 0 until 5) { val i = N / 2 + 14 + k * 9; tie(Offset(pts[2 * i], pts[2 * i + 1]), CREAM.copy(alpha = v[4].value * room4), cloth, 5 * dp, open = true, ring = ring) }
            // where the thread meets the tag, and the end inside the phone
            val g = l.tagA.value
            if (g > 0.3f && s.chapter == Chapter.MARK) { val k = Offset(pts[N - 2], pts[N - 1]); val wo2 = l.wagOffset(16 * dp); drawLine(CREAM, k, Offset(l.gx.value + wo2.x, l.gy.value - l.gr.value + 14 * dp * l.gr.value / (TAG * dp) + wo2.y), 2.5f * dp, StrokeCap.Round); tie(k, CREAM, cloth, 7 * dp, ring = ring) }
            if (reach && s.station < 4 && land == 0f) { val k = l.tied[s.station].value; tie(Offset(pts[2 * N - 2], pts[2 * N - 1]), CREAM, cloth, (6 + 2 * k) * dp, open = k < 0.5f, ring = ring) }
        }
    })
}

/** One permission shown by what it does. [v] fades it, [p] runs 0 to 1 once each time it is shown, [k] is 1 when allowed. */
private fun DrawScope.vignette(i: Int, v: Float, p: Float, k: Float, r: Rect, cloth: Color, you: Color, dark: Boolean, pts: FloatArray, w: Float, thin: Stroke, dash2: Stroke, other: Path, main: Stroke, shade: Stroke, ring: Stroke) {
    val dp = density
    val night = if (i == 0) 0f else 1f
    val pw = r.width; val ph = r.height
    val rad = CornerRadius(pw * 0.17f)
    // at night it stands in the light of a lamp: one soft circle that lies still, and no glow round the lines
    if (dark) { val wide = maxOf(ph * 0.72f, pw * 1.15f); drawCircle(Brush.radialGradient(listOf(you.copy(alpha = 0.42f * v), you.copy(alpha = 0.26f * v), you.copy(alpha = 0f)), r.center, wide), wide, r.center) }
    drawRoundRect(Color.Black.copy(alpha = (0.14f + 0.2f * night) * v), r.topLeft, r.size, rad)
    drawRoundRect(CREAM.copy(alpha = 0.9f * v), r.topLeft, r.size, rad, thin)
    drawLine(CREAM.copy(alpha = 0.6f * v), Offset(r.center.x - pw * 0.1f, r.top + 7 * dp), Offset(r.center.x + pw * 0.1f, r.top + 7 * dp), 2 * dp, StrokeCap.Round)
    when (i) {
        0 -> { // a message arrives on the screen
            val f = (p / 0.4f).coerceIn(0f, 1f)
            if (f < 1f) { val j = N / 2 + ((N / 2 - 1) * f).toInt(); drawCircle(CREAM.copy(alpha = v), 4.5f * dp, Offset(pts[2 * j], pts[2 * j + 1])) }
            val bp = ease((p - 0.34f) / 0.3f)
            val top = r.top + 0.15f * ph - (1 - bp) * 14 * dp; val bh = 0.13f * ph
            val left = r.left + 0.08f * pw; val bw = 0.84f * pw
            drawRoundRect(CREAM.copy(alpha = 0.95f * v * bp), Offset(left, top), Size(bw, bh), CornerRadius(bh * 0.3f))
            drawCircle(you.copy(alpha = v * bp), bh * 0.28f, Offset(left + bh * 0.5f, top + bh / 2))
            drawLine(INK.copy(alpha = 0.5f * v * bp), Offset(left + bh, top + bh * 0.38f), Offset(left + bw * 0.62f, top + bh * 0.38f), 2.4f * dp, StrokeCap.Round)
            drawLine(INK.copy(alpha = 0.3f * v * bp), Offset(left + bh, top + bh * 0.64f), Offset(left + bw * 0.84f, top + bh * 0.64f), 2.4f * dp, StrokeCap.Round)
            val rp = ((p - 0.62f) / 0.38f).coerceIn(0f, 1f)
            if (rp > 0f && rp < 1f) drawCircle(CREAM.copy(alpha = (1 - rp) * 0.7f * v), pw * (0.35f + 0.45f * rp), Offset(r.center.x, top + bh / 2), style = thin)
            for (n in 0 until 3) drawLine(CREAM.copy(alpha = 0.28f * v), Offset(r.left + 0.14f * pw, r.top + (0.5f + 0.09f * n) * ph), Offset(r.right - (0.14f + 0.12f * n) * pw, r.top + (0.5f + 0.09f * n) * ph), 3 * dp, StrokeCap.Round)
        }
        1 -> { // a call shows on the locked screen: their cord and yours meet at the face
            val face = Offset(r.center.x, r.top + 0.36f * ph); val fr = 0.2f * pw
            drawCircle(CREAM.copy(alpha = 0.16f * v), fr, face); drawCircle(CREAM.copy(alpha = 0.9f * v), fr, face, style = thin)
            val tremble = sin(p * 2 * PI.toFloat() * 9f) * (1 - p) * 3 * dp * (1 - k)
            val ex = face.x + 0.12f * pw; val ey = r.top + 0.47f * ph
            other.reset(); other.moveTo(r.right + 22 * dp, r.bottom + 30 * dp); other.cubicTo(r.right + tremble, r.bottom - 0.1f * ph, ex + 0.1f * pw - tremble, ey + 0.2f * ph, ex, ey)
            val theirs = if (dark) CREAM.copy(alpha = 0.55f) else INK
            translate(0.35f * w, 0.6f * w) { drawPath(other, Color.Black.copy(alpha = 0.16f * v), style = shade) }
            drawPath(other, theirs.copy(alpha = theirs.alpha * v), style = main)
            for (n in 0..1) drawCircle(CREAM.copy(alpha = 0.75f * v), 0.07f * pw, Offset(r.left + (0.3f + 0.4f * n) * pw, r.bottom - 0.12f * ph), style = thin)
            drawLine(CREAM.copy(alpha = 0.55f * v), Offset(r.center.x - 0.2f * pw, r.top + 0.12f * ph), Offset(r.center.x + 0.2f * pw, r.top + 0.12f * ph), 5 * dp, StrokeCap.Round)
        }
        2 -> { // night: Android would pause the line; allowed, it stays tight and a message comes through
            val m = Offset(r.right - 0.24f * pw, r.top + 0.16f * ph); val mr = 0.12f * pw
            drawArc(CREAM.copy(alpha = 0.85f * v), 70f, 220f, false, Offset(m.x - mr, m.y - mr), Size(2 * mr, 2 * mr), style = thin)
            for (n in 0 until 3) drawCircle(CREAM.copy(alpha = 0.5f * v), 1.4f * dp, Offset(r.left + (0.2f + 0.17f * n) * pw, r.top + (0.12f + 0.07f * (n % 2)) * ph))
            if (k > 0.5f) { val j = N / 2 + ((N / 2 - 1) * ease(p)).toInt(); drawCircle(CREAM.copy(alpha = v * k), 4.5f * dp, Offset(pts[2 * j], pts[2 * j + 1])) }
        }
        3 -> { // a clock: the scheduled knot lands on the minute
            val cc = Offset(r.center.x, r.top + 0.47f * ph); val cr = 0.36f * pw
            for (n in 0 until 12) { val a = n * 30f * DEG - PI.toFloat() / 2; drawCircle(CREAM.copy(alpha = (if (n == 0) 0.95f else 0.6f) * v), (if (n == 0) 3.2f else 2f) * dp, Offset(cc.x + cos(a) * cr, cc.y + sin(a) * cr)) }
            val sweep = (1 - ease(p)) * 200f
            val miss = (1 - k) * (14f + sin(p * 2 * PI.toFloat() * 2f) * 4f)
            val a = (-90f - sweep - miss) * DEG
            val hand = Offset(cc.x + cos(a) * cr * 0.8f, cc.y + sin(a) * cr * 0.8f)
            drawLine(CREAM.copy(alpha = v), cc, hand, 4 * dp, StrokeCap.Round)
            tie(hand, CREAM.copy(alpha = v), cloth, (4 + 2 * k) * dp, open = k < 0.5f, ring = ring)
            drawLine(CREAM.copy(alpha = 0.5f * v), Offset(cc.x - 0.16f * pw, r.bottom - 0.16f * ph), Offset(cc.x + 0.16f * pw, r.bottom - 0.16f * ph), 3 * dp, StrokeCap.Round, dash2.pathEffect)
        }
    }
}


/** The backup as a spool of thread, empty until a file is chosen. */
private fun DrawScope.spool(x: Float, y: Float, r: Float, a: Float, full: Boolean, spin: Float, cloth: Color, thin: Stroke, dash2: Stroke) {
    val dp = density
    val core = Rect(x - 0.78f * r, y - 0.82f * r, x + 0.78f * r, y + 0.82f * r)
    drawRect(cloth.copy(alpha = a), core.topLeft, core.size); drawRect(Color.Black.copy(alpha = 0.22f * a), core.topLeft, core.size)
    if (full) {
        val gap = 4.2f * dp; var yy = core.top + 3 * dp + (spin * 9 * dp) % gap
        while (yy < core.bottom - 2 * dp) { drawLine(CREAM.copy(alpha = 0.88f * a), Offset(core.left + 2 * dp, yy), Offset(core.right - 2 * dp, yy + 1.5f * dp), 2.8f * dp, StrokeCap.Round); yy += gap }
    } else drawRect(CREAM.copy(alpha = 0.7f * a), core.topLeft, core.size, style = dash2)
    for (q in 0..1) drawRoundRect(CREAM.copy(alpha = a), Offset(x - 1.1f * r, if (q == 0) core.top - 0.24f * r else core.bottom), Size(2.2f * r, 0.24f * r), CornerRadius(0.12f * r))
    drawRoundRect(Color.Black.copy(alpha = 0.12f * a), Offset(x - 1.1f * r, core.bottom + 0.16f * r), Size(2.2f * r, 0.08f * r), CornerRadius(0.04f * r), thin)
}

/** A knot on the thread, as Loom draws it, with the ring's stroke made once. Open: something still waits there. */
private fun DrawScope.tie(at: Offset, color: Color, ground: Color, r: Float, open: Boolean = false, ring: Stroke) {
    drawCircle(ground.copy(alpha = color.alpha), r + ring.width, at)
    if (open) drawCircle(color, r - ring.width / 2, at, style = ring) else drawCircle(color, r, at)
}

private fun cubic(out: FloatArray, from: Int, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
    val n = N / 2
    for (k in 0 until n) {
        val u = k / (n - 1f); val v = 1 - u
        val a = v * v * v; val b = 3 * v * v * u; val c = 3 * v * u * u; val d = u * u * u
        out[2 * (from + k)] = a * x0 + b * x1 + c * x2 + d * x3; out[2 * (from + k) + 1] = a * y0 + b * y1 + c * y2 + d * y3
    }
}

/** The knot of the splash as [N] points at even steps along it: the same overhand knot as the sign. */
private fun knotPoints(cx: Float, cy: Float, s: Float): FloatArray {
    val raw = ArrayList<Offset>(470)
    val y = cy + 3 * s; val from = cx - 3.6f * s; val to = cx + 3.6f * s
    for (i in 0 until 24) raw += Offset(from + (cx - from) * i / 24f, y)
    for (i in 0..420) { val t = PI + 2 * PI * i / 420; raw += Offset((cx + s * (sin(t) + 2 * sin(2 * t))).toFloat(), (cy - s * (cos(t) - 2 * cos(2 * t))).toFloat()) }
    for (i in 1..24) raw += Offset(cx + (to - cx) * i / 24f, y)
    val p = Path().apply { moveTo(raw[0].x, raw[0].y); for (o in raw) lineTo(o.x, o.y) }
    return sample(p)
}

/** The loose loop of the empty list of chats (Parts.Empty), where the thread comes to rest. [top] is the top of its drawing, [high] its height. */
internal fun loopPoints(w: Float, top: Float, high: Float, dp: Float): FloatArray {
    if (high < LOW_LOOP.value * dp) return sample(lowLoop(w, -12 * dp, top, high, dp))
    val k = high / 190
    val p = Path().apply {
        moveTo(-12 * dp, top + 20 * k); cubicTo(w * 0.3f, top + 14 * k, w * 0.52f, top + 52 * k, w * 0.6f, top + 98 * k)
        cubicTo(w * 0.65f, top + 140 * k, w * 0.52f, top + 184 * k, w * 0.44f, top + 166 * k); cubicTo(w * 0.4f, top + 152 * k, w * 0.47f, top + 128 * k, w * 0.55f, top + 138 * k)
    }
    return sample(p)
}

/**
 * A thread on its way into the loop [to]. Point by point it would fold over in sharp corners where it has to turn back: what goes over from the one line to the
 * other is how much it bends at each place, so it curls in. The bend at the
 * picture of the person, which goes its own way now, eases at once, and the tight end of the loop draws together only as it comes to rest. Nothing new is made while it is drawn.
 */
internal class Curl(private val to: FloatArray) {
    private val n = to.size / 2
    private val even = FloatArray(2 * n); private val own = FloatArray(n); private val all = FloatArray(n + 1)
    /** Where each piece of the loop points, turns counted on, and all of them up to each piece added up. */
    private val way = FloatArray(n).also { ways(to, it) }
    private val sum = FloatArray(n + 1).also { added(way, it) }

    /** [line] becomes the line that is [t] of the way. */
    fun bend(line: FloatArray, t: Float) {
        steps(line); ways(even, own); added(own, all)
        val turned = near(way[0] - own[0]) - (way[0] - own[0]) // the shorter way round
        var x = even[0] + (to[0] - even[0]) * t; var y = even[1] + (to[1] - even[1]) * t
        line[0] = x; line[1] = y
        for (i in 1 until n) {
            val from = spread(own, all, i, 14f * (6 * t).coerceAtMost(1f)); val w = from + (spread(way, sum, i, 20f * (1 - t)) + turned - from) * t
            val was = hypot(even[2 * i] - even[2 * i - 2], even[2 * i + 1] - even[2 * i - 1]); val far = was + (hypot(to[2 * i] - to[2 * i - 2], to[2 * i + 1] - to[2 * i - 1]) - was) * t
            x += cos(w) * far; y += sin(w) * far; line[2 * i] = x; line[2 * i + 1] = y
        }
    }

    /** Where the thread points at [i], as the mean of [far] pieces to each side; [sums] holds the pieces before each one added up. */
    private fun spread(ways: FloatArray, sums: FloatArray, i: Int, far: Float): Float {
        val a = (i - far).coerceAtLeast(0f); val b = (i + 1 + far).coerceAtMost(n.toFloat()); val j = a.toInt(); val k = b.toInt().coerceAtMost(n - 1)
        return (sums[k] + ways[k] * (b - k) - sums[j] - ways[j] * (a - j)) / (b - a)
    }
    private fun added(ways: FloatArray, out: FloatArray) { for (i in 0 until n) out[i + 1] = out[i] + ways[i] }

    /** The same line with its points at even steps along it, like those of the loop. */
    private fun steps(p: FloatArray) {
        var total = 0f; for (i in 1 until n) total += hypot(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
        var k = 1; var run = 0f; var piece = hypot(p[2] - p[0], p[3] - p[1])
        for (i in 0 until n) {
            val want = total * i / (n - 1)
            while (k < n - 1 && run + piece < want) { run += piece; k++; piece = hypot(p[2 * k] - p[2 * k - 2], p[2 * k + 1] - p[2 * k - 1]) }
            val f = if (piece > 0f) ((want - run) / piece).coerceIn(0f, 1f) else 0f
            even[2 * i] = p[2 * k - 2] + (p[2 * k] - p[2 * k - 2]) * f; even[2 * i + 1] = p[2 * k - 1] + (p[2 * k + 1] - p[2 * k - 1]) * f
        }
    }

    private fun ways(p: FloatArray, out: FloatArray) {
        for (i in 1 until n) {
            val dx = p[2 * i] - p[2 * i - 2]; val dy = p[2 * i + 1] - p[2 * i - 1]
            out[i] = if (hypot(dx, dy) < 1e-4f) (if (i > 1) out[i - 1] else 0f) else { val w = atan2(dy, dx); if (i == 1) w else out[i - 1] + near(w - out[i - 1]) }
        }
        out[0] = out[1]
    }

    /** The same direction, no more than half a turn away. */
    private fun near(w: Float): Float { val round = (2 * PI).toFloat(); val x = w % round; return if (x > round / 2) x - round else if (x < -round / 2) x + round else x }
}

private fun sample(p: Path): FloatArray {
    val m = PathMeasure(); m.setPath(p, false)
    val out = FloatArray(N * 2); val len = m.length
    for (i in 0 until N) { val o = m.getPosition(len * i / (N - 1)); out[2 * i] = o.x; out[2 * i + 1] = o.y }
    return out
}

// ---- the tag: your mark, drawn on the thread's end

/** A paper tag hanging from the thread. While you make your mark you draw on it; later it is your picture at the top of the page. */
@Composable
internal fun Tag(s: Story, l: Live, onLarge: () -> Unit, onDrawn: (String) -> Unit) {
    val c = Ui.c
    val dye = c.dyes[s.dye]
    val tap = haptics()
    val now = remember { mutableStateListOf<Offset>() }
    val own = remember(s.drawn) { Mark.lines("0|${s.drawn}") }
    val lines = remember(own, s.me) { if (own.isEmpty() && s.me != null) Looks.grown(s.me) else own }
    val drawing = s.chapter == Chapter.MARK
    val change by rememberUpdatedState(onDrawn)
    val have by rememberUpdatedState(own)
    val dp = androidx.compose.ui.platform.LocalDensity.current.density
    // Too small for a finger, beside the keyboard or on a low phone: a touch makes it large first.
    val tiny = drawing && !s.drawing && l.pose.let { it != null && it.gr < FINGER * dp }
    val little by rememberUpdatedState(tiny); val large by rememberUpdatedState(onLarge)
    val paper = if (c.dark) c.surface2 else CREAM
    Box(Modifier.fillMaxSize().hang({ l.gx.value - l.gr.value + l.wagOffset(16 * dp).x }, { l.gy.value + l.gr.value + l.wagOffset(16 * dp).y }, { l.gr.value / (TAG * dp) }, { l.tagA.value })
        .then(if (!drawing) Modifier.clearAndSetSemantics { } else Modifier)) {
        Box(Modifier.size((2 * TAG).dp).then(if (drawing) Modifier.semantics {
            contentDescription = if (own.isEmpty()) "Drawing area. Your picture is drawn for you if you leave it empty." else "Drawing area. Your drawing has ${own.size} ${if (own.size == 1) "line" else "lines"}."
            if (own.isNotEmpty()) customActions = listOf(CustomAccessibilityAction("Clear the drawing") { change(""); true })
            if (tiny) onClick("Draw on it") { large(); true }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown(); first.consume()
                if (little) { tap.play(Tap.PICK); large(); return@awaitEachGesture }
                if (markFull(have)) { tap.play(Tap.ERROR); return@awaitEachGesture }
                now.clear(); now += first.position; tap.play(Tap.PICK)
                do { val e = awaitPointerEvent(); e.changes.first().let { if (it.pressed) { now += it.position; it.consume() } } } while (e.changes.any { it.pressed })
                val room = 190 - have.sumOf { it.size }
                val all = now.map { (it.x / size.width * 100).toInt().coerceIn(2, 98) to (it.y / size.height * 100).toInt().coerceIn(2, 98) }
                val keep = minOf(64, room)
                if (keep >= 2) { val step = maxOf(1f, (all.size - 1f) / (keep - 1)); change((have + listOf((0 until minOf(keep, all.size)).map { all[(it * step).toInt().coerceAtMost(all.lastIndex)] })).joinToString(";") { ln -> ln.joinToString(" ") { "${it.first},${it.second}" } }) }
                now.clear()
            }
        } else Modifier), Alignment.Center) {
            Spacer(Modifier.fillMaxSize().drawWithCache {
                // Everything that is drawn many times is made here once: the sign's paths and the strokes for its widths.
                val r = size.minDimension / 2; val o = Offset(r, r)
                val k2 = size.minDimension / 100f; val sx = 0.12f * r; val sk = (size.minDimension - 2 * sx) / size.minDimension
                val paths = lines.map { l2 -> Path().apply { l2.forEachIndexed { i, (x, y) -> val px = sx + x * k2 * sk; val py = sx + y * k2 * sk; if (i == 0) moveTo(px, py) else { val (a0, b0) = l2[i - 1]; quadraticTo(sx + a0 * k2 * sk, sx + b0 * k2 * sk, (px + sx + a0 * k2 * sk) / 2, (py + sx + b0 * k2 * sk) / 2) } }; l2.last().let { (x, y) -> lineTo(sx + x * k2 * sk + if (l2.size == 1) 0.1f else 0f, sx + y * k2 * sk) } } }
                val pens = Array(12) { j -> Stroke(9 * dp + (0.21f * r - 9 * dp) * j / 11f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
                val eyelet = Stroke(1.5f * dp); val hint = Stroke(3 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 6 * dp)))
                val live = Path(); val pen = Stroke(9 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind {
                    val land = ease(l.land.value)
                    val k = (l.gr.value / (TAG * dp)).coerceIn(0.05f, 1f)
                    translate(0.06f * r, 0.1f * r) { drawCircle(Color.Black.copy(alpha = 0.18f * (1 - land)), r, o) }
                    drawCircle(lerp(paper, dye.tint, land), r, o)
                    if (drawing) {
                        val gap = 22 * dp; var x = gap / 2
                        while (x < size.width) { var y = gap / 2; while (y < size.height) { if ((Offset(x, y) - o).getDistance() < r - 10 * dp) drawCircle(c.lineStrong, 1.2f * dp, Offset(x, y), 0.45f); y += gap }; x += gap }
                        drawCircle(c.bg, 6 * dp, Offset(r, 14 * dp)); drawCircle(c.lineStrong, 6 * dp, Offset(r, 14 * dp), style = eyelet)
                    }
                    // the line keeps a readable width when the tag is small, as an avatar draws it
                    val w = pens[(((1 - k) / 0.95f).coerceIn(0f, 1f) * 11).toInt()]
                    if (paths.isNotEmpty()) for (i in paths.indices) drawPath(paths[i], dye.solid, style = w)
                    else if (!drawing) drawCircle(dye.solid, r * 0.5f, o, style = hint)
                    if (now.size > 1) { live.reset(); live.moveTo(now[0].x, now[0].y); for (i in 1 until now.size) { val a = now[i - 1]; val b = now[i]; live.quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) }; drawPath(live, dye.solid, style = pen) }
                }
            })
            if (drawing && own.isEmpty() && now.isEmpty()) { if (tiny) Glyph(R.drawable.ic_edit, size = 88.dp, tint = c.text2) else Say("Draw here", Type.title, color = c.text2) }
        }
    }
}

// ---- sound: one plucked string, only when the phone may ring

/** The app's pluck, pitched to the colour (C major pentatonic, as the chats are). Silent unless the ringer is on normal. */
internal class Chime(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val id = pool.load(context, R.raw.pluck, 1)
    fun play(dye: Int, loud: Float = 0.3f) { if (audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return; runCatching { pool.play(id, loud, loud, 1, 0, RATE[dye.coerceIn(0, 7)]) } }
    fun close() = pool.release()
    private companion object { val RATE = floatArrayOf(0.794f, 0.891f, 1f, 1.189f, 1.335f, 1.588f, 1.782f, 2f) }
}

@Composable
internal fun rememberChime(): Chime? {
    val context = LocalContext.current
    val chime = remember { runCatching { Chime(context) }.getOrNull() }
    DisposableEffect(chime) { onDispose { chime?.close() } }
    return chime
}
