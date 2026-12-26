package app.relay.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---- pictures that are made once
//
// Letters, long outlines, dashed lines and soft shadows cost the phone much when they are given to it anew in every frame. So what moves over
// the page is drawn once, before it sets out, and after that only its picture is moved, turned, and bent like cloth or yarn.

/** A picture made once. [box]: which part of its own drawing it shows. */
internal class Flat(val picture: Bitmap, val box: Rect)

private const val MOST = 1_600_000f // pixels of one picture
private const val LONGEST = 4_000f // more is refused by some graphics chips

/** How many were made since the app began. */
internal var flatsMade = 0; private set

/** Draws [box] of [draw] into a picture. [sharp]: how many of its pixels go on one of the page. */
internal fun Density.flat(box: Rect, sharp: Float = 1f, draw: DrawScope.() -> Unit): Flat {
    val w = box.width.coerceAtLeast(1f); val h = box.height.coerceAtLeast(1f)
    val k = minOf(sharp, sqrt(MOST / (w * h)), LONGEST / maxOf(w, h))
    val b = Bitmap.createBitmap(ceil(w * k).toInt(), ceil(h * k).toInt(), Bitmap.Config.ARGB_8888)
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(b.asImageBitmap()), Size(b.width.toFloat(), b.height.toFloat())) { scale(b.width / w, b.height / h, Offset.Zero) { translate(-box.left, -box.top) { draw() } } }
    b.setHasMipMap(true); b.prepareToDraw(); flatsMade++
    return Flat(b, box)
}

private val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
private val room = RectF()
private fun faint(alpha: Float) = pen.also { it.alpha = (alpha * 255).roundToInt().coerceIn(0, 255) }

/** The picture with its own zero at [at]. */
internal fun DrawScope.put(f: Flat, at: Offset = Offset.Zero, alpha: Float = 1f) {
    if (alpha <= 0f) return
    room.set(f.box.left + at.x, f.box.top + at.y, f.box.right + at.x, f.box.bottom + at.y)
    drawContext.canvas.nativeCanvas.drawBitmap(f.picture, null as android.graphics.Rect?, room, faint(alpha))
}
/** The picture drawn out to fill [to]. */
internal fun DrawScope.fill(f: Flat, to: Rect, alpha: Float = 1f) {
    if (alpha <= 0f || to.isEmpty) return
    room.set(to.left, to.top, to.right, to.bottom)
    drawContext.canvas.nativeCanvas.drawBitmap(f.picture, null as android.graphics.Rect?, room, faint(alpha))
}

private val part = android.graphics.Rect(); private val hardEdge = Paint(Paint.FILTER_BITMAP_FLAG)
/** Only [high] of the picture's cloth is unrolled yet: its upper part, and at the end of that its lower edge, [edge] high, as it is. */
internal fun DrawScope.rolled(f: Flat, high: Float, edge: Float) {
    val c = drawContext.canvas.nativeCanvas; val b = f.box; val k = f.picture.height / b.height; val less = (b.height - (high - b.top * 2)).coerceAtLeast(0f) // the box is as much larger below as it is above
    if (less < 0.5f) return put(f)
    val upper = b.height - edge - less
    if (upper <= 0f) return fill(f, Rect(b.left, b.top, b.right, b.bottom - less))
    part.set(0, 0, f.picture.width, (upper * k).toInt()); room.set(b.left, b.top, b.right, b.top + part.bottom / k); c.drawBitmap(f.picture, part, room, hardEdge)
    val at = room.bottom - 1f; part.set(0, f.picture.height - (edge * k).toInt(), f.picture.width, f.picture.height); room.set(b.left, at, b.right, b.bottom - less); c.drawBitmap(f.picture, part, room, hardEdge) // the two lie over each other by one pixel, with hard edges: no line is seen between them
}

/** The soft shadow of [form]: its picture is coarse, since nothing in it is sharp. */
internal fun Density.shadowOf(form: Path, size: Size, soft: Float): Flat = flat(Rect(Offset.Zero, size).inflate(soft * 2.2f), 0.25f) {
    drawContext.canvas.nativeCanvas.drawPath(form.asAndroidPath(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; maskFilter = BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL) })
}

/** Many single strokes of one colour, given to the canvas in one go. */
internal class Strokes(most: Int) {
    private val a = FloatArray(most * 4); private var n = 0
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    fun add(x: Float, y: Float, u: Float, v: Float) { if (n + 4 > a.size) return; a[n] = x; a[n + 1] = y; a[n + 2] = u; a[n + 3] = v; n += 4 }
    fun DrawScope.put(color: Color, wide: Float, alpha: Float = 1f) {
        if (n > 0 && alpha > 0f) { ink.color = color.copy(alpha = color.alpha * alpha.coerceIn(0f, 1f)).toArgb(); ink.strokeWidth = wide; drawContext.canvas.nativeCanvas.drawLines(a, 0, n, ink) }
        n = 0
    }
}

/** A straight piece of yarn as a picture, bent along any way. The arrays are used again for every piece and every frame. */
internal class Strand(val cells: Int = 72) {
    val v = FloatArray((cells + 1) * 4)

    /**
     * Lays [f] along [way], which answers with the place after so many pixels, up to [long]. [run]: how far the piece is drawn in at its beginning;
     * [big]: how large the yarn is, measured by its picture; [thick]: how much of that it has at a share of its way.
     */
    inline fun lay(f: Flat, long: Float, run: Float = 0f, big: Float = 1f, thick: (Float) -> Float = { 1f }, way: (Float) -> Offset) {
        val all = long.coerceAtLeast(1f); val step = maxOf(f.box.width * big, all + run) / cells; val half = f.box.height / 2 * big
        for (i in 0..cells) {
            val s = (i * step - run).coerceIn(0f, all) // what is over at both ends has no length and is not seen
            val p = way(s); val a = way((s - step).coerceAtLeast(0f)); val b = way((s + step).coerceAtMost(all)) // over a whole piece to both sides: in a narrow bend its edges do not cross
            val dx = b.x - a.x; val dy = b.y - a.y; val h = half * thick(s / all) / hypot(dx, dy).coerceAtLeast(0.001f)
            val k = (cells + 1) * 2 + i * 2
            v[i * 2] = p.x + dy * h; v[i * 2 + 1] = p.y - dx * h; v[k] = p.x - dy * h; v[k + 1] = p.y + dx * h
        }
    }
    private val x = FloatArray(BITS + 1); private val y = FloatArray(BITS + 1); private val l = FloatArray(BITS + 1)
    /** Lays [f] along the bow from [a] over [b] and [c] to [d]. Its length is measured, so that the yarn is nowhere pressed together or drawn out. */
    fun bend(f: Flat, a: Offset, b: Offset, c: Offset, d: Offset, run: Float = 0f, big: Float = 1f, end: Float = 1f) {
        for (i in 0..BITS) { val p = bow(a, b, c, d, i / BITS.toFloat()); x[i] = p.x; y[i] = p.y; l[i] = if (i == 0) 0f else l[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1]) }
        lay(f, l[BITS], run, big, { mid(1f, end, it) }) { s ->
            var i = 0; var o = BITS; while (o - i > 1) { val m = (i + o) / 2; if (l[m] <= s) i = m else o = m }
            val k = if (l[o] > l[i]) ((s - l[i]) / (l[o] - l[i])).coerceIn(0f, 1f) else 0f
            Offset(mid(x[i], x[o], k), mid(y[i], y[o], k))
        }
    }
    /** The same over one point only. */
    fun bend(f: Flat, a: Offset, b: Offset, c: Offset, run: Float = 0f, big: Float = 1f, end: Float = 1f) = bend(f, a, mid(a, b, 2 / 3f), mid(c, b, 2 / 3f), c, run, big, end)
    private companion object { const val BITS = 48 }
    fun DrawScope.put(f: Flat, alpha: Float = 1f) { if (alpha > 0f) drawContext.canvas.nativeCanvas.drawBitmapMesh(f.picture, cells, 1, v, 0, null, 0, faint(alpha)) }
}
internal fun bow(a: Offset, b: Offset, c: Offset, d: Offset, u: Float): Offset { val v = 1 - u; val p = v * v * v; val q = 3 * v * v * u; val r = 3 * v * u * u; val s = u * u * u; return Offset(p * a.x + q * b.x + r * c.x + s * d.x, p * a.y + q * b.y + r * c.y + s * d.y) }

/** Yarn that was knitted and keeps its curls, with its shadow. After [curlLong] it looks the same again. */
internal fun Density.curlyYarn(color: Color): Flat = flat(Rect(0f, -11.dp.toPx(), 800.dp.toPx(), 11.dp.toPx())) {
    val curl = 7.dp.toPx(); val turn = 4.2.dp.toPx(); val p = Path(); val n = 900
    for (i in 0..n) { val x = 800.dp.toPx() * i / n; val px = x + curl * 0.7f * cos(x / turn); val py = curl * sin(x / turn); if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
    drawPath(p, Color.Black, 0.16f, Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(p, color, style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}
internal val Density.curlLong get() = 4.2.dp.toPx() * 2 * PI.toFloat()

/** A straight laid rope, [w] thick, with its plies seen; [shadow]: and the shadow it throws on the page. */
internal fun Density.laidRope(color: Color, w: Float, long: Float = 40 * w, shadow: Boolean = false): Flat = flat(Rect(0f, -w, long, w)) {
    if (shadow) drawLine(Color.Black, Offset(0f, 0.3f * w), Offset(long, 0.3f * w), 1.1f * w, alpha = 0.16f)
    drawLine(color, Offset.Zero, Offset(long, 0f), w)
    drawLine(Color.Black, Offset.Zero, Offset(long, 0f), 0.8f * w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.17f * w, 0.45f * w)), alpha = 0.16f)
}

/** Hanging cloth: [n] strips from left to right, each bent into the place that the edge gives for its upper and lower end. */
internal class Drape(private val n: Int = 22) {
    private val m = android.graphics.Matrix()
    private val src = FloatArray(8); private val dst = FloatArray(8)
    private val pts = FloatArray(4 * (n + 1)); private val ends = FloatArray(4)
    private val v = FloatArray((n + 1) * (ROWS + 1) * 2); private val tint = IntArray((n + 1) * (ROWS + 1))

    /** [edge]: for the place u (0 left, 1 right) writes upper x, y and lower x, y. [least]: how narrow a strip may become. */
    fun lay(least: Float, edge: (Float, FloatArray) -> Unit) {
        for (i in 0..n) { edge(i / n.toFloat(), ends); for (k in 0..3) pts[i * 4 + k] = ends[k] }
        // However hard it is thrown: no strip overtakes the next one and none is turned over. Such a strip would be drawn across the whole page.
        for (i in n - 1 downTo 0) for (k in 0..2 step 2) pts[i * 4 + k] = minOf(pts[i * 4 + k], pts[i * 4 + 4 + k] - least)
        for (i in 0..n) pts[i * 4 + 3] = maxOf(pts[i * 4 + 3], pts[i * 4 + 1] + 2 * least)
    }

    /** Puts the picture [f] of a flat piece of the size [s] on the cloth, moved by [by]. [dim]: how much a fold takes of its light at u; [black]: it is all shade, and is seen only as far as the folds are dark. */
    fun DrawScope.put(f: Flat, s: Size, alpha: Float = 1f, by: Offset = Offset.Zero, black: Boolean = false, dim: ((Float) -> Float)? = null) {
        if (alpha <= 0f || s.width < 1f || s.height < 1f) return
        val wide = pts[n * 4] - pts[0]
        for (c in 0..n) {
            val u = (f.box.left + f.box.width * c / n) / s.width; val at = u.coerceIn(0f, 1f); val more = (u - at) * wide // beside the cloth the picture goes on straight
            val i = (at * n).toInt().coerceIn(0, n - 1); val k = at * n - i; val o = i * 4
            val x0 = mid(pts[o], pts[o + 4], k) + more + by.x; val y0 = mid(pts[o + 1], pts[o + 5], k) + by.y; val x1 = mid(pts[o + 2], pts[o + 6], k) + more + by.x; val y1 = mid(pts[o + 3], pts[o + 7], k) + by.y
            val color = if (dim == null) 0 else dim(at).coerceIn(0f, 0.6f).let { d -> if (black) (d * 255).toInt() shl 24 or 0xFFFFFF else ((1f - d) * 255).toInt().let { android.graphics.Color.rgb(it, it, it) } }
            for (r in 0..ROWS) { val y = (f.box.top + f.box.height * r / ROWS) / s.height; val q = r * (n + 1) + c; v[q * 2] = x0 + (x1 - x0) * y; v[q * 2 + 1] = y0 + (y1 - y0) * y; tint[q] = color }
        }
        drawContext.canvas.nativeCanvas.drawBitmapMesh(f.picture, n, ROWS, v, 0, if (dim == null) null else tint, 0, faint(alpha))
    }

    /** The same for a picture that the graphics chip keeps itself, such as a photo: strip by strip. */
    fun DrawScope.put(l: androidx.compose.ui.graphics.layer.GraphicsLayer, s: Size) {
        if (s.width < 1f || s.height < 1f) return
        val c = drawContext.canvas.nativeCanvas
        for (i in 0 until n) {
            val a = s.width * i / n; val b = s.width * (i + 1) / n
            src[0] = a; src[1] = 0f; src[2] = b; src[3] = 0f; src[4] = b; src[5] = s.height; src[6] = a; src[7] = s.height
            for (k in 0..1) { dst[k] = pts[i * 4 + k]; dst[2 + k] = pts[i * 4 + 4 + k]; dst[4 + k] = pts[i * 4 + 6 + k]; dst[6 + k] = pts[i * 4 + 2 + k] }
            if (!m.setPolyToPoly(src, 0, dst, 0, 4)) continue
            val was = c.save(); c.concat(m); c.clipRect(a - 0.6f, 0f, b + 0.6f, s.height); drawLayer(l); c.restoreToCount(was)
        }
    }
    private companion object { const val ROWS = 3 }
}
