package app.relay.ui

import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// The large moments: the opening of the app, sunrise and nightfall, the cut seam, two threads that meet. All of them are only drawn over the
// pages and take no touch: whoever is faster than the picture is not held up.

// ---- where the finger was

/** The last touch, so that what follows can begin there. */
@Stable
class Touched { var at = Offset.Zero; var time = 0L; val fresh get() = time != 0L && System.nanoTime() - time < 2_000_000_000L }
val LocalTouch = staticCompositionLocalOf<Touched?> { null }

internal fun Modifier.noting(t: Touched) = pointerInput(t) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) { t.at = e.changes.first().position; t.time = System.nanoTime() } } } }

// ---- opening the app

/** From the icon to the list. [first]: the first time today, with the knot; later only the cloth falls and the rows are woven. */
@Stable
class Dawn(val first: Boolean) {
    private val clock = Animatable(0f)
    /** From here on the rows are woven. */
    val rows = if (first) 0.40f else 0.08f
    fun share() = clock.value
    suspend fun play() = clock.animateTo(1f, tween(if (first) FIRST else AGAIN, easing = LinearEasing))
    companion object { const val FIRST = 700; const val AGAIN = 250 }
}
/** There only while the app opens. */
val LocalDawn = compositionLocalOf<Dawn?> { null }

/** Once in every start of the app; with the knot only once a day. */
internal object Dawns {
    private var seen = false
    fun next(c: Context): Dawn? {
        if (seen) return null
        seen = true
        val p = c.getSharedPreferences("scene", Context.MODE_PRIVATE); val today = java.time.LocalDate.now().toEpochDay()
        return Dawn(p.getLong("day", 0) != today).also { p.edit().putLong("day", today).apply() }
    }
    fun forget(c: Context, day: Boolean) { seen = false; if (day) c.getSharedPreferences("scene", Context.MODE_PRIVATE).edit().clear().apply() }
}

@Composable
internal fun rememberDawn(wanted: Boolean): Dawn? {
    val c = LocalContext.current; val still = Ui.still
    var dawn by remember { mutableStateOf(Dawns.next(c).takeIf { wanted && !still }) }
    LaunchedEffect(Unit) { dawn?.let { it.play(); dawn = null } }
    return dawn
}

private fun part(u: Float, from: Float, to: Float) = ((u - from) / (to - from)).coerceIn(0f, 1f)

/** The mark of the icon is pulled tight, its thread falls to the bar, and the knot runs down on it and becomes the bead. [bead]: where that is, in shares of the width. */
@Composable
internal fun Daybreak(dawn: Dawn, bead: Float) {
    if (!dawn.first) return
    val c = Ui.c; val low = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    Canvas(Modifier.fillMaxSize()) {
        val u = dawn.share(); if (u >= 0.86f) return@Canvas
        val m = Offset(size.width / 2, size.height / 2); val red = c.dyes[0].solid
        val pulled = Film.glide.transform(part(u, 0f, 0.30f)); val s = (19f - 10.5f * pulled).dp.toPx(); val w = (15f - 4f * pulled).dp.toPx()
        val end = Offset(size.width * bead, size.height - low - 70.5.dp.toPx())
        val runs = Film.glide.transform(part(u, 0.10f, 0.42f)); val slides = Film.glide.transform(part(u, 0.42f, 0.80f))
        val foot = m.y - 0.4f * s + 3 * s
        // One line: out of the knot to the right, over in a wide bend, and down to the bar.
        val way = Path().apply { moveTo(m.x, foot); cubicTo(m.x + 150.dp.toPx(), foot + 6.dp.toPx(), size.width * 0.96f, foot + 150.dp.toPx(), size.width * 0.56f, foot + 190.dp.toPx()); cubicTo(size.width * 0.20f, foot + 226.dp.toPx(), end.x, end.y - 120.dp.toPx(), end.x, end.y) }
        val line = PathMeasure().apply { setPath(way, false) }
        val part = Path().also { line.getSegment(line.length * slides, line.length * maxOf(runs, slides), it, true) }
        if (runs > 0f) cord(part, lerp(red, c.ink, slides), w * (1f - 0.55f * slides), false)
        val at = if (slides > 0f) line.getPosition(line.length * slides) else Offset(m.x, foot)
        val k = 1f - 0.72f * slides
        val left = (78f * (1f - 0.7f * pulled)).dp.toPx() * k; val right = left * (1f - runs)
        val knot = Knot.running(at.x, at.y - 2.6f * s * k, s * k, w * k, at.x - left, at.x + right)
        val fade = 1f - part(u, 0.76f, 0.86f)
        knot.whole.forEach { cord(it, red.copy(alpha = fade), w * k, false) }
    }
}

// ---- sunrise and nightfall

/** Day and night change before the eyes: a picture of the page as it was stays over everything, and the new light opens in it from [at]. */
@Stable
class Dusk(private val scope: CoroutineScope) {
    internal var shot by mutableStateOf<ImageBitmap?>(null)
    internal var at = Offset.Zero
    internal var night = false
    internal val u = Animatable(0f)

    fun turn(host: Activity?, from: Offset, toNight: Boolean, still: Boolean, change: () -> Unit) {
        if (host == null || still) return change()
        scope.launch {
            val was = withTimeoutOrNull(300) { photograph(host) }
            if (was != null) { u.snapTo(0f); at = from; night = toNight; shot = was; withFrameNanos { } }
            change()
        }
    }

    private suspend fun photograph(host: Activity): ImageBitmap? = suspendCancellableCoroutine { go ->
        val v = host.window.decorView
        if (v.width == 0 || v.height == 0) { go.resume(null); return@suspendCancellableCoroutine }
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        try { PixelCopy.request(host.window, b, { r -> if (go.isActive) go.resume(if (r == PixelCopy.SUCCESS) b.asImageBitmap() else null) }, Handler(Looper.getMainLooper())) } catch (_: IllegalArgumentException) { go.resume(null) } // the window is just closing
    }
    companion object { const val LONG = 760 }
}
val LocalDusk = staticCompositionLocalOf<Dusk?> { null }

@Composable
internal fun DuskOver(d: Dusk) {
    val was = d.shot ?: return
    val now by rememberUpdatedState(Ui.c.bg)
    LaunchedEffect(was) {
        val before = now
        withTimeoutOrNull(500) { while (now == before) withFrameNanos { } } // the choice goes through the settings first
        d.u.animateTo(1f, tween(Dusk.LONG, easing = LinearEasing)); d.shot = null
    }
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val u = d.u.value; val r = Film.glide.transform(part(u, 0f, 0.86f)) * 1.12f * maxOf(hypot(d.at.x, d.at.y), hypot(size.width - d.at.x, d.at.y), hypot(d.at.x, size.height - d.at.y), hypot(size.width - d.at.x, size.height - d.at.y))
        clipPath(Path().apply { addOval(Rect(d.at, r)) }, ClipOp.Difference) { drawImage(was) }
        val light = if (d.night) Color(0xFF93A5EC) else Color(0xFFF0A93A)
        val rim = 1f - part(u, 0.6f, 0.9f)
        if (r > 1f && rim > 0f) {
            drawCircle(light.copy(alpha = 0.13f * rim), r + 30.dp.toPx(), d.at, style = Stroke(60.dp.toPx())); drawCircle(light.copy(alpha = 0.24f * rim), r + 12.dp.toPx(), d.at, style = Stroke(24.dp.toPx()))
            cord(Path().apply { addOval(Rect(d.at, r)) }, light.copy(alpha = rim), 9.dp.toPx(), false)
            if (!d.night) for (i in 0 until 28) { val a = i * PI.toFloat() / 14 + 0.6f * u; val to = Offset(cos(a), sin(a)); drawLine(light.copy(alpha = 0.9f * rim), d.at + to * (r + 26.dp.toPx()), d.at + to * (r + (if (i % 2 == 0) 78 else 52).dp.toPx()), 6.dp.toPx(), StrokeCap.Round) }
            else for (i in 0 until 46) { val a = i * 2.39996f; val q = d.at + Offset(cos(a), sin(a)) * (r * (0.22f + 0.74f * ((i * 37) % 46) / 46f)); val z = (2f + i % 3).dp.toPx(); val on = Color(0xFFF1EEE7).copy(alpha = rim * 0.9f); drawLine(on, q - Offset(z, 0f), q + Offset(z, 0f), 1.8.dp.toPx(), StrokeCap.Round); drawLine(on, q - Offset(0f, z), q + Offset(0f, z), 1.8.dp.toPx(), StrokeCap.Round) }
        }
        // The sun or the moon itself rises from the finger to the sky.
        val up = Film.enter.transform(part(u, 0f, 0.75f)); val sky = Offset(size.width * 0.5f, size.height * 0.24f)
        val at = Offset(d.at.x + (sky.x - d.at.x) * up + size.width * 0.16f * sin(PI.toFloat() * up), d.at.y + (sky.y - d.at.y) * up)
        val big = (18f + 42f * up).dp.toPx(); val on = (1f - part(u, 0.72f, 1f)) * part(u, 0f, 0.05f)
        if (on > 0f) luminary(at, big, !d.night, light, on, 26f * u)
    }
}

/** The sun with its rays, or the crescent of the moon. */
private fun DrawScope.luminary(at: Offset, r: Float, day: Boolean, color: Color, alpha: Float, turned: Float) {
    if (day) {
        drawCircle(color.copy(alpha = alpha), r, at)
        for (i in 0..11) { val a = i * PI.toFloat() / 6 + turned / 57.3f; val to = Offset(cos(a), sin(a)); drawLine(color.copy(alpha = alpha), at + to * (r * 1.32f), at + to * (r * if (i % 2 == 0) 1.86f else 1.64f), r * 0.17f, StrokeCap.Round) }
    } else drawPath(Path().apply { op(Path().apply { addOval(Rect(at, r)) }, Path().apply { addOval(Rect(at + Offset(0.44f * r, -0.28f * r), 0.84f * r)) }, PathOperation.Difference) }, Color(0xFFF1EEE7).copy(alpha = alpha))
}

// ---- a switch is a knot

/** Off: a loose loop on a slack thread. On: the thread is pulled, the loop runs to the other side and closes with weight. */
@Composable
internal fun KnotSwitch(on: Boolean, enabled: Boolean) {
    val c = Ui.c; val still = Ui.still
    val k = animateFloatAsState(if (on) 1f else 0f, if (still) snap() else spring(0.40f, 360f), label = "knot")
    Canvas(Modifier.size(56.dp, 32.dp).graphicsLayer { alpha = if (enabled) 1f else 0.45f }) {
        val v = k.value; val s = v.coerceIn(0f, 1f); val y = center.y; val d = density
        val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(lerp(c.surface2, c.ink, s), cornerRadius = round)
        drawRoundRect(lerp(c.lineStrong, c.ink, s), Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d), round, style = Stroke(2 * d))
        val x = (17f + 22f * v) * d; val line = lerp(c.lineStrong, c.onInk, s); val slack = 7f * d * (1f - v)
        // The thread it runs on, slack or taut.
        drawPath(Path().apply { moveTo(7 * d, y); quadraticTo((7 * d + x) / 2, y + slack * 0.5f, x, y); quadraticTo((x + size.width - 7 * d) / 2, y + slack * 1.6f, size.width - 7 * d, y) }, line, style = Stroke(2.2f * d, cap = StrokeCap.Round))
        val r = (8.5f + 1.5f * s) * d; val push = 1f + 0.9f * abs(v - s)
        withTransform({ scale(push, 1f / push, Offset(x, y)) }) {
            drawCircle(lerp(c.surface2, c.onInk, s), r, Offset(x, y)); if (s < 1f) drawCircle(line.copy(alpha = 1f - s), r - 1.2f * d, Offset(x, y), style = Stroke(2.6f * d))
            if (s > 0f) tick(Offset(x, y), s, c.ink) // closed, its thread lies as a tick
        }
    }
}

// ---- two cloths and a seam

/** Behind a keypad: two heavy cloths, laced together in the middle. [pull]: a wrong code pulls the lace tight, and it shakes. */
@Composable
internal fun Modifier.laced(dye: Dye, pull: () -> Float): Modifier {
    val cloth = rememberCurtain(dye)
    return drawBehind { val p = pull(); curtain(cloth, 0f, size.width, 6f * density * p); lace(dye, 0f, p) }
}

@Composable
private fun rememberCurtain(dye: Dye): Drapery { val light = rememberDaylight(); val night = (LocalPaper.current ?: Ui.c).dark; return remember(dye, light, night) { Drapery(dye, light, ImageBitmap(4, 4), night) } }

private fun DrawScope.curtain(c: Drapery, left: Float, right: Float, sway: Float) = clipRect(left, 0f, right, size.height) {
    with(c) { draw(Hang(this@curtain.size.height + 60.dp.toPx(), 0f, this@curtain.size.width, 0f, sway, 0f, 0f, whole = true)) }
    val m = this@curtain.size.width / 2 // both edges are turned in at the seam
    drawRect(Color.Black.copy(alpha = 0.10f), Offset(m - 13.dp.toPx(), 0f), Size(26.dp.toPx(), this@curtain.size.height)); drawRect(Color.Black.copy(alpha = 0.30f), Offset(m - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), this@curtain.size.height))
}

private const val STITCH = 46f

/** The lace over the seam; the first [cut] of it, from the top, is cut and springs away. [pull] draws the stitches short. */
private fun DrawScope.lace(dye: Dye, cut: Float, pull: Float) {
    val m = size.width / 2; val step = STITCH.dp.toPx(); val n = (size.height / step).toInt() + 1; val w = 5.dp.toPx(); val far = 17.dp.toPx()
    for (i in 0 until n) {
        val y = (i + 0.4f) * step; val own = (cut * (n + 3) - i) / 3f; val x = m + 2.5.dp.toPx() * pull * if (i % 2 == 0) 1 else -1
        val half = far * (1f - 0.42f * abs(pull)); val lean = step * (0.26f - 0.2f * abs(pull))
        if (own <= 0f) {
            for (s in listOf(-1f, 1f)) { drawCircle(Color.Black.copy(alpha = 0.35f), 3.4.dp.toPx(), Offset(x + s * half, y + s * lean)); if (abs(pull) > 0.02f) for (q in -1..1) drawLine(Color.Black.copy(alpha = 0.22f * abs(pull)), Offset(x + s * half, y + s * lean + q * 5.dp.toPx()), Offset(x + s * (half + 46.dp.toPx()), y + s * lean + q * 17.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round) }
            cord(Path().apply { moveTo(x - half, y - lean); lineTo(x + half, y + lean) }, dye.onCloth, w)
        } else if (own < 1f) for (s in listOf(-1f, 1f)) { // cut: the two ends curl up and fly
            val o = Offset(x + s * (half + 70.dp.toPx() * own), y + s * lean + 90.dp.toPx() * own * own - 46.dp.toPx() * own)
            rotate(s * 150f * own, o) { cord(Path().apply { moveTo(o.x - s * half, o.y); quadraticTo(o.x - s * half * 0.4f, o.y - 16.dp.toPx() * own, o.x, o.y) }, dye.onCloth.copy(alpha = 1f - own * own), w) }
        }
    }
}

/**
 * The colours of [cast] as a picture one dot high, to be stretched along an edge. For what is drawn while it turns: with a gradient there, the program that draws for the test phone fell each time this
 * curtain parted, and a phone's own is not to be trusted with it either. Not as thin layers on each other, each of which is rounded down until the light of the night is a shadow, and not as strips side
 * by side, whose seams are seen as soon as they turn.
 */
internal fun thrownBy(cast: Array<Pair<Float, Color>>, many: Int = 28): ImageBitmap {
    val b = android.graphics.Bitmap.createBitmap(many, 1, android.graphics.Bitmap.Config.ARGB_8888)
    for (k in 0 until many) {
        val at = (k + 0.5f) / many * (cast.size - 1); val i = at.toInt().coerceAtMost(cast.size - 2); val a = cast[i].second.alpha
        b.setPixel(k, 0, cast[0].second.copy(alpha = a + (cast[i + 1].second.alpha - a) * (at - i)).toArgb())
    }
    return b.asImageBitmap()
}

/** The right code: the lace is cut stitch by stitch, and the two cloths fall to the sides. What they covered can be touched at once. */
@Composable
internal fun Parting(dye: Dye, onDone: () -> Unit) {
    val still = Ui.still; val cloth = rememberCurtain(dye); val u = remember { Animatable(0f) }
    val night = (LocalPaper.current ?: Ui.c).dark; val thrown = remember(dye, night) { thrownBy(if (night) lightOf(dye) else SHADE) }
    LaunchedEffect(Unit) { if (!still) u.animateTo(1f, tween(PARTED, easing = LinearEasing)); onDone() }
    if (still) return
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val v = u.value; val cut = part(v, 0f, 0.42f); val g = part(v, 0.26f, 1f); val fall = g * g * (1.6f - 0.6f * g)
        fun fallen(s: Float, what: DrawScope.() -> Unit) = withTransform({
            translate(s * size.width * 0.62f * fall, size.height * 0.30f * fall * fall); rotate(-s * 15f * fall, Offset(if (s < 0) 0f else size.width, 0f))
        }, what)
        // The open edges throw what a hem throws: by day a shadow on the light of the inside, on a dark page the light of their dye. Both before the cloths, so that neither falls on the other.
        if (g > 0f) for (s in listOf(-1f, 1f)) fallen(s) {
            val m = size.width / 2
            scale(-s, 1f, Offset(m, 0f)) { drawImage(thrown, dstOffset = IntOffset(m.toInt(), 0), dstSize = IntSize(GLOW_FAR.roundToPx(), size.height.roundToInt()), filterQuality = FilterQuality.Low) }
        }
        for (s in listOf(-1f, 1f)) fallen(s) {
            if (s < 0) curtain(cloth, 0f, size.width / 2, -18.dp.toPx() * fall) else curtain(cloth, size.width / 2, size.width, 18.dp.toPx() * fall)
        }
        if (cut < 1f) lace(dye, cut, 0f)
    }
}
internal const val PARTED = 620

// ---- two threads meet

/** Somebody new, or a device of one's own: [a] and [b] are ids, whose colours and faces meet. */
class Met(val a: String, val b: String, val nameA: String, val nameB: String, val picA: String? = null, val picB: String? = null)

/** Two threads come in from both sides, run round each other and are pulled into one knot. Over the page, for a good second, and it takes no touch. */
@Composable
internal fun MeetingOver(met: Met, onDone: () -> Unit) {
    val still = Ui.still; val u = remember(met) { Animatable(0f) }; val tap = haptics()
    val one = dyeOf(met.a); val two = dyeOf(met.b)
    // Two of the same dye: one of them is a lighter yarn, or nobody could follow them.
    val first = one.solid; val second = if (two.solid == first) lerp(first, Color.White, 0.42f) else two.solid
    LaunchedEffect(met) { if (still) delay(1) else { launch { delay(560); tap.play(Tap.LOCK) }; u.animateTo(1f, tween(MEETS, easing = LinearEasing)) }; onDone() }
    if (still) return
    val wide = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toFloat()
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        Canvas(Modifier.fillMaxSize()) {
            val v = u.value; val gone = part(v, 0.84f, 1f); val m = Offset(size.width / 2, size.height * 0.42f)
            drawRect(Color.Black.copy(alpha = 0.80f * part(v, 0f, 0.12f) * (1f - gone)))
            val into = Film.glide.transform(part(v, 0.02f, 0.40f)); val twist = Film.glide.transform(part(v, 0.24f, 0.62f)); val tie = part(v, 0.50f, 0.70f); val ring = part(v, 0.62f, 0.92f)
            val w = 17.dp.toPx(); val reach = size.width / 2 + w; val tight = 1f - 0.66f * tie; val turns = 112.dp.toPx() * tight
            fun at(s: Float, q: Float): Pair<Offset, Float> { // q: from its own side (0) to past the middle (1)
                val x = -reach + q * (reach + turns); val near = (1f - abs(x) / turns).coerceIn(0f, 1f); val a = x / (19.dp.toPx() * tight) + if (s > 0f) 0f else PI.toFloat()
                val apart = (abs(x) - turns).coerceAtLeast(0f) * 0.16f; val swing = 24.dp.toPx() * (1f - into) * sin(q * 5f + v * 20f)
                return Offset(m.x + s * x, m.y + 24.dp.toPx() * tight * sin(a) * minOf(1f, near * 3f) * twist + s * (apart + (1f - twist) * 26.dp.toPx()) + swing) to cos(a) * near * twist
            }
            val n = 90; val show = (n * into).toInt()
            for (low in listOf(true, false)) for ((s, d) in listOf(-1f to first, 1f to second)) { val f = if (s < 0f) 1f else -1f
                var path: Path? = null
                fun close() { path?.let { drawPath(it, Color.Black.copy(alpha = 0.35f * (1f - gone)), style = Stroke(w + 5.dp.toPx(), cap = StrokeCap.Butt)); cord(it, d.copy(alpha = 1f - gone), w, false) }; path = null }
                for (i in 0..show) { val (p, z) = at(f, i / n.toFloat()); if ((z < 0f) == low) { val q = path; if (q == null) path = Path().apply { moveTo(p.x, p.y) } else q.lineTo(p.x, p.y) } else { path?.lineTo(p.x, p.y); close() } }
                close()
            }
            // Pulled together: two bights that hold each other. Above, the first lies over the second; below, the second over the first.
            if (tie > 0f) {
                val k = (1f - exp(-5f * tie) * cos(9f * tie)).coerceAtLeast(0.01f); val a = 1f - gone; val rx = 34.dp.toPx() * k; val ry = 19.dp.toPx() * k; val far = 62.dp.toPx() * k; val thick = w * (0.8f + 0.2f * k)
                fun bight(s: Float) = Path().apply { moveTo(m.x - s * far, m.y - ry * 0.55f); cubicTo(m.x - s * rx, m.y - ry, m.x, m.y - ry, m.x + s * rx * 0.35f, m.y - ry); cubicTo(m.x + s * rx * 1.25f, m.y - ry, m.x + s * rx * 1.25f, m.y + ry, m.x + s * rx * 0.35f, m.y + ry); cubicTo(m.x, m.y + ry, m.x - s * rx, m.y + ry, m.x - s * far, m.y + ry * 0.55f) }
                fun put(s: Float, d: Color) { val b = bight(s); drawPath(b, Color.Black.copy(alpha = 0.4f * a), style = Stroke(thick + 6.dp.toPx(), cap = StrokeCap.Round)); cord(b, d.copy(alpha = a), thick, false) }
                put(1f, first); put(-1f, second); clipRect(0f, 0f, size.width, m.y) { put(1f, first) }
            }
            if (ring > 0f && ring < 1f) { val a = (1f - ring) * 0.9f; for ((i, d) in listOf(first, second).withIndex()) drawCircle(d.copy(alpha = a), (40 + 230 * ring + 30 * i).dp.toPx(), m, style = Stroke((16f * (1f - ring) + 1f).dp.toPx())) }
        }
        for (s in listOf(-1f, 1f)) Box(Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.16f)).graphicsLayer {
            val v = u.value; val into = Film.enter.transform(part(v, 0f, 0.36f))
            translationX = s * (260.dp.toPx() + (minOf(134.dp.toPx(), wide / 2 - 56.dp.toPx()) - 260.dp.toPx()) * into); alpha = part(v, 0f, 0.08f) * (1f - part(v, 0.84f, 1f)); rotationZ = -s * 26f * (1f - into)
        }) { if (s < 0f) Avatar(met.a, met.nameA, met.picA, 100.dp) else Avatar(met.b, met.nameB, met.picB, 100.dp) }
    }
}
internal const val MEETS = 1150

/** Changes between day and night with the sunrise or the nightfall; without either, where the light stays as it is. */
@Composable
internal fun rememberLightChange(): (Int, () -> Unit) -> Unit {
    val dusk = LocalDusk.current; val host = LocalHost.current; val touch = LocalTouch.current; val still = Ui.still; val dark = Ui.c.dark
    val phone = androidx.compose.foundation.isSystemInDarkTheme()
    return { t, change ->
        val night = when (t) { app.relay.core.Theme.LIGHT -> false; app.relay.core.Theme.SYSTEM -> phone; else -> true }
        if (dusk == null || night == dark) change() else dusk.turn(host, touch?.at ?: Offset.Zero, night, still, change)
    }
}

/** Where the threads of what is found hang: in the middle of the faces. */
internal val CORD = 58.dp

/**
 * What is found is pulled out of the cloth: the row comes from under the hem on its own thread, swings and hangs. [n]: its place among the rows,
 * one falls after the other. [fresh]: whether it was found just now; what comes by scrolling hangs there already. Drawn only: the row can be
 * touched where it will hang from the first moment.
 */
@Composable
internal fun Modifier.caught(dye: Color, n: Int, fresh: () -> Boolean): Modifier {
    val falls = !Ui.still && remember { n < 12 && fresh() }
    val u = remember { Animatable(if (falls) 0f else 1f) }; val top = remember { floatArrayOf(0f) }
    LaunchedEffect(Unit) { if (u.value < 1f) u.animateTo(1f, tween(620, 45 * minOf(n, 7), LinearEasing)) }
    return onPlaced { top[0] = it.positionInParent().y }.drawWithContent {
        val v = u.value; val x = CORD.toPx(); val tile = minOf(size.height / 2 - 26.dp.toPx(), 13.dp.toPx()).coerceAtLeast(2f)
        if (v >= 1f) return@drawWithContent drawContent()
        val high = top[0] + size.height + 40.dp.toPx(); val hangs = Offset(x, -minOf(high, 260.dp.toPx())); val slack = part(v, 0.38f, 1f); val far = -high - 60.dp.toPx(); val end = far + (tile - far) * slack * slack
        withTransform({ translate(0f, -high * exp(-5.6f * v) * cos(7.2f * v)); rotate((if (n % 2 == 0) 9f else -9f) * exp(-4.2f * v) * sin(10f * v), hangs) }) {
            // The thread is let go above and follows its row down.
            cord(Path().apply { moveTo(x, end); lineTo(x, tile) }, dye, (4f + 4f * (1f - v)).dp.toPx(), false)
            this@drawWithContent.drawContent()
        }
    }
}
