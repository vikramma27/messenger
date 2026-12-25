package app.relay.ui

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.core.Look
import app.relay.core.Mark
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

// ---- who has which colour and sign

/** Colours and hand-drawn signs of everybody this phone knows, by id. Unknown ids get one from their id, the same on every phone. */
@Immutable
class Looks(private val marks: Map<String, String> = emptyMap(), private val own: Map<String, Int> = emptyMap()) {
    fun dye(id: String): Int = own[id] ?: marks[id]?.let(Mark::dye) ?: natural(id)
    fun lines(id: String): List<List<Pair<Int, Int>>> = marks[id]?.let(Mark::lines)?.ifEmpty { null } ?: grown(id)

    /** The same, and [mark] for somebody who is not known yet. */
    fun meeting(id: String, mark: String) = if (mark.isEmpty() || id in marks) this else Looks(marks + (id to mark), own)

    companion object {
        fun of(all: List<Look>) = Looks(all.filter { it.mark.isNotEmpty() }.associate { it.id to it.mark }, all.filter { it.dye >= 0 }.associate { it.id to it.dye })
        fun natural(id: String) = Math.floorMod(id.hashCode() * 31 + 7, 8)

        /** A line that nobody drew: one of eight kinds of handwriting, bent by the id. */
        fun grown(id: String): List<List<Pair<Int, Int>>> {
            val h = id.hashCode() * -1640531527
            fun bit(n: Int, of: Int) = Math.floorMod(h ushr n, of)
            val a = 0.8 + bit(3, 40) / 100.0; val turn = bit(9, 7) / 6.0 * 0.6 - 0.3
            val n = 44
            val p = (0..n).map { i ->
                val u = i / n.toDouble(); val t = u * 2 * PI
                val (x, y) = when (bit(14, 8)) {
                    0 -> (u * 2 - 1) to 0.55 * sin(t * 2) * a * (0.6 + 0.4 * sin(PI * u)) // a wave
                    1 -> { val r = 0.15 + 0.8 * u; r * cos(t * 1.9 + 1) to r * sin(t * 1.9 + 1) } // a spiral
                    2 -> (sin(t) * 0.95) to (sin(t * 2) * 0.55 * a) // a lying eight
                    3 -> (u * 1.9 - 0.95 + 0.42 * sin(t * 2)) to (-0.5 * cos(t * 2) * a) // loops
                    4 -> (if (u < 0.45) -0.55 to 0.9 - u / 0.45 * 1.6 else { val q = (u - 0.45) / 0.55 * 1.5 * PI + PI; -0.05 + 0.5 * cos(q) to -0.35 + 0.5 * sin(q) * a }) // a hook
                    5 -> (0.9 * cos(t) * (0.62 + 0.38 * cos(3 * t))) to (0.9 * sin(t) * (0.62 + 0.38 * cos(3 * t))) // three petals
                    6 -> { val k = u * 4; val s = k.toInt().coerceAtMost(3); val f = k - s; (-0.9 + 0.45 * k) to ((if (s % 2 == 0) 0.7 - 1.4 * f else -0.7 + 1.4 * f) * a * 0.8) } // up and down
                    else -> (0.85 * sin(t * 0.8 + 0.4)) to (-0.9 + 1.8 * u + 0.15 * cos(t * 2)) // a long bend
                }
                val c = cos(turn); val s = sin(turn)
                (50 + 34 * (x * c - y * s)).toInt().coerceIn(6, 94) to (50 + 34 * (x * s + y * c)).toInt().coerceIn(6, 94)
            }
            return listOf(p)
        }
    }
}

val LocalLooks = compositionLocalOf { Looks() }

@Composable fun dyeOf(id: String): Dye = Ui.c.dyes[LocalLooks.current.dye(id)]

/** Everything inside takes the colour of this person or chat. */
@Composable fun Dyed(id: String, content: @Composable () -> Unit) = CompositionLocalProvider(LocalDye provides dyeOf(id), content = content)
@Composable fun Dyed(dye: Dye, content: @Composable () -> Unit) = CompositionLocalProvider(LocalDye provides dye, content = content)

/** A sign drawn by hand, smooth through the middle of every two points. */
fun DrawScope.sign(lines: List<List<Pair<Int, Int>>>, color: Color, wide: Float) {
    val k = size.minDimension / 100f
    lines.forEach { l ->
        val p = Path()
        l.forEachIndexed { i, (x, y) -> if (i == 0) p.moveTo(x * k, y * k) else { val (a, b) = l[i - 1]; p.quadraticTo(a * k, b * k, (a + x) / 2f * k, (b + y) / 2f * k) } }
        l.last().let { (x, y) -> p.lineTo(x * k + if (l.size == 1) 0.1f else 0f, y * k) }
        drawPath(p, color, style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ---- cords: threads twisted from two plies, for the big moments

/** [w] is the thickness. Dark cords get light plies and the other way round. */
fun DrawScope.cord(path: Path, color: Color, w: Float, shadow: Boolean = true) {
    if (shadow) translate(0.35f * w, 0.6f * w) { drawPath(path, Color.Black.copy(alpha = 0.16f), style = Stroke(1.1f * w, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val ply = if (color.luminance() > 0.35f) Color.Black.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.24f)
    drawPath(path, ply, style = Stroke(0.8f * w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.16f * w, 0.46f * w)), cap = StrokeCap.Butt))
}

/** Pieces of one line, with gaps where it runs below itself, so the ground shows through without seams. */
class Knot(private val runs: List<Pair<Path, Float>>) {
    val length = runs.sumOf { it.second.toDouble() }.toFloat()
    val whole = runs.map { it.first }

    /** The first [share] of the line, for tying it before the eyes. */
    fun upTo(share: Float): List<Path> {
        if (share >= 1f) return whole
        var left = length * share.coerceAtLeast(0f)
        return buildList { for ((p, l) in runs) { if (left <= 0f) break; if (left >= l) add(p) else { val m = PathMeasure(); m.setPath(p, false); add(Path().also { m.getSegment(0f, left, it, true) }) }; left -= l } }
    }

    companion object {
        /** The overhand knot of the sign: three lobes around ([cx], [cy]), and a tail to each side that ends at [from] and [to]. */
        fun running(cx: Float, cy: Float, s: Float, w: Float, from: Float, to: Float): Knot {
            val points = buildList {
                val y = cy + 3 * s
                for (i in 0 until 24) add(Offset(from + (cx - from) * i / 24f, y))
                for (i in 0..420) { val t = PI + 2 * PI * i / 420; add(Offset((cx + s * (sin(t) + 2 * sin(2 * t))).toFloat(), (cy - s * (cos(t) - 2 * cos(2 * t))).toFloat())) }
                for (i in 1..24) add(Offset(cx + (to - cx) * i / 24f, y))
            }
            return woven(points, w)
        }

        /** The same knot without ends, cut into [parts] equal pieces: one for each digit of a PIN. */
        fun closed(cx: Float, cy: Float, s: Float, w: Float, parts: Int): List<List<Path>> {
            val all = (0..480).map { i -> val t = 2 * PI * i / 480; Offset((cx + s * (sin(t) + 2 * sin(2 * t))).toFloat(), (cy - s * (cos(t) - 2 * cos(2 * t))).toFloat()) }
            val hidden = below(all, w)
            return (0 until parts).map { k -> pieces(all, hidden, 480 * k / parts, 480 * (k + 1) / parts).map { it.first } }
        }

        private fun woven(p: List<Offset>, w: Float) = Knot(pieces(p, below(p, w), 0, p.lastIndex))

        /** Walks along the line; at every second crossing it dives under the other part. */
        private fun below(p: List<Offset>, w: Float): BooleanArray {
            class Hit(val i: Int, val at: Offset)
            val hits = ArrayList<Hit>()
            for (i in 0 until p.lastIndex) for (j in i + 3 until p.lastIndex) {
                val a = p[i]; val b = p[i + 1]; val c = p[j]; val d = p[j + 1]
                val r = b - a; val q = d - c; val x = r.x * q.y - r.y * q.x
                if (x == 0f) continue
                val t = ((c.x - a.x) * q.y - (c.y - a.y) * q.x) / x; val u = ((c.x - a.x) * r.y - (c.y - a.y) * r.x) / x
                if (t in 0f..1f && u in 0f..1f) { val at = a + r * t; if (hits.none { (it.at - at).getDistance() < w / 4 && (it.i == i || it.i == j) }) { hits += Hit(i, at); hits += Hit(j, at) } }
            }
            val out = BooleanArray(p.size)
            hits.sortedBy { it.i }.forEachIndexed { n, h ->
                if (n % 2 == 1) for (d in listOf(-1, 1)) { var k = h.i; while (k in p.indices && (p[k] - h.at).getDistance() < 1.2f * w) { out[k] = true; k += d } }
            }
            return out
        }

        private fun pieces(p: List<Offset>, hidden: BooleanArray, from: Int, to: Int): List<Pair<Path, Float>> = buildList {
            var path: Path? = null; var l = 0f
            fun close() { path?.let { if (l > 0) add(it to l) }; path = null; l = 0f }
            for (i in from..to) {
                if (hidden[i]) { close(); continue }
                val q = path
                if (q == null) path = Path().apply { moveTo(p[i].x, p[i].y) } else { q.lineTo(p[i].x, p[i].y); l += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y) }
            }
            close()
        }
    }
}

// ---- the pluck: a thread that was touched

/** One event, one short swing that dies away. Nothing moves before or after it. */
@Stable
class Pluck {
    var t by mutableFloatStateOf(-1f)
        private set
    val still get() = t < 0

    suspend fun go() {
        val start = withFrameNanos { it }
        do { t = (withFrameNanos { it } - start) / 1e9f } while (t < LAST)
        t = -1f
    }

    /** How far the thread is off its line at [u] (0 to 1), in shares of the full swing. */
    fun at(u: Float, waves: Float = 1.5f): Float = if (t < 0) 0f else exp(-7f * t) * sin(PI.toFloat() * u) * sin(2 * PI.toFloat() * 7.5f * t + 0.6f) * cos(2 * PI.toFloat() * waves * (u - 0.5f))

    companion object { const val LAST = 0.62f }
}

@Composable fun rememberPluck() = remember { Pluck() }

/** A thread from [a] to [b]; [swing] is the widest point of its movement. */
fun DrawScope.thread(a: Offset, b: Offset, color: Color, w: Float, pluck: Pluck? = null, swing: Float = 6.dp.toPx(), waves: Float = 1.5f, effect: PathEffect? = null) {
    if (pluck == null || pluck.still) return drawLine(color, a, b, w, StrokeCap.Round, effect)
    val d = b - a; val l = d.getDistance().coerceAtLeast(1f); val n = Offset(-d.y / l, d.x / l)
    val p = Path().apply { moveTo(a.x, a.y); for (i in 1..48) { val u = i / 48f; val o = a + d * u + n * (swing * pluck.at(u, waves)); lineTo(o.x, o.y) } }
    drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
}

fun DrawScope.future() = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()))

/** A knot on a thread. Open: something still waits there. */
fun DrawScope.knot(at: Offset, color: Color, ground: Color, r: Float = 6.dp.toPx(), open: Boolean = false, ring: Float = 2.5.dp.toPx()) {
    drawCircle(ground, r + ring, at)
    if (open) { drawCircle(color, r - ring / 2, at, style = Stroke(ring)) } else drawCircle(color, r, at)
}

// ---- cloth: a whole screen in one colour

private const val WEAVE = """
uniform float2 uSize; layout(color) uniform half4 uDye; uniform float uDensity; uniform float2 uLight; uniform float uRipple; uniform float uPhase; uniform float2 uOrigin;
float hash(float n) { return fract(sin(n) * 43758.5453); }
half4 main(float2 p) {
    float2 d = p - uOrigin; float r = length(d);
    float w = uRipple * sin(r * 0.045 - uPhase) * exp(-r * 0.004);
    float2 dir = r > 0.001 ? d / r : float2(0.0);
    float2 q = p + dir * w * 6.0;
    float2 g = q * uDensity; float2 cell = floor(g); float2 f = fract(g);
    float over = mod(cell.x + cell.y, 2.0);
    float warp = smoothstep(0.0, 0.25, f.x) * (1.0 - smoothstep(0.75, 1.0, f.x));
    float weft = smoothstep(0.0, 0.25, f.y) * (1.0 - smoothstep(0.75, 1.0, f.y));
    float thread = mix(weft, warp, over);
    float slub = (hash(cell.x * 17.0 + cell.y * 3.0) - 0.5) * 0.06;
    float shade = 0.90 + 0.10 * thread + slub;
    float s = 1.0 - distance(q / uSize, uLight);
    shade *= 0.90 + 0.10 * smoothstep(0.0, 1.0, s) + 0.04 * w;
    shade = clamp(shade, 0.80, 1.0);
    return half4(uDye.rgb * half(shade), 1.0);
}
"""

@RequiresApi(33)
private class Weave { val shader = RuntimeShader(WEAVE); val brush = ShaderBrush(shader) }

/** Woven cloth. It moves only while [phase] changes, and only darkens the colour, so words on it stay readable. */
@Composable
fun Modifier.cloth(color: Color, ripple: Float = 0f, origin: Offset? = null, phase: () -> Float = { 0f }): Modifier {
    // Some builds of Android refuse the shader; the woven tile below looks nearly the same.
    val weave = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { Weave() }.getOrNull() else null }
    return if (weave != null && Build.VERSION.SDK_INT >= 33) drawWithCache {
        val s = weave.shader
        s.setFloatUniform("uSize", size.width, size.height); s.setColorUniform("uDye", color.toArgb())
        s.setFloatUniform("uDensity", 1f / 3.dp.toPx()); s.setFloatUniform("uLight", 0.3f, 0.2f)
        val o = origin ?: Offset(size.width / 2, size.height / 2); s.setFloatUniform("uOrigin", o.x, o.y)
        onDrawBehind { s.setFloatUniform("uRipple", ripple); s.setFloatUniform("uPhase", phase()); drawRect(weave.brush) }
    } else drawWithCache {
        val brush = ShaderBrush(ImageShader(tile(color, maxOf(1, (1.5.dp.toPx()).toInt())), TileMode.Repeated, TileMode.Repeated))
        val light = Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.14f)), Offset(size.width * 0.3f, size.height * 0.2f), size.maxDimension)
        onDrawBehind { drawRect(brush); drawRect(light) }
    }
}

private fun tile(c: Color, k: Int): ImageBitmap {
    val b = android.graphics.Bitmap.createBitmap(4 * k, 4 * k, android.graphics.Bitmap.Config.ARGB_8888)
    fun shade(f: Float) = Color(c.red * f, c.green * f, c.blue * f).toArgb()
    for (y in 0 until 4 * k) for (x in 0 until 4 * k) { val i = x / (2 * k); val j = y / (2 * k); val along = if ((i + j) % 2 == 0) x % (2 * k) else y % (2 * k); b.setPixel(x, y, shade(if (along == 0) 0.88f else if ((i + j) % 2 == 0) 0.98f else 0.95f)) }
    return b.asImageBitmap()
}

/** The knot of the app, standing still. */
@Composable
fun KnotSign(color: Color, modifier: Modifier, wide: Dp = 6.dp, tails: Boolean = true) = Canvas(modifier) {
    val s = size.minDimension / if (tails) 7.6f else 6.8f; val w = wide.toPx()
    val k = Knot.running(size.width / 2, size.height / 2 - s * 0.4f, s, w, if (tails) 0f else size.width / 2 - s * 0.4f, if (tails) size.width else size.width / 2 + s * 0.4f)
    k.whole.forEach { cord(it, color, w, shadow = false) }
}
