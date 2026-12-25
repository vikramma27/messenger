package app.relay.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A line drawn with a finger; with [blur] it hides what lies under it. Points are shares of the original picture, so they survive turning and cutting. */
@Immutable data class PhotoStroke(val color: Int, val points: List<Offset>, val blur: Boolean = false)

/** Words on a picture: [at] is their middle as shares of the original, [size] a share of its longer side, [angle] in degrees, [pill] a background behind. */
@Immutable data class PhotoLabel(val text: String, val at: Offset = Offset(0.5f, 0.5f), val size: Float = 0.07f, val angle: Float = 0f, val color: Int = Color.WHITE, val pill: Boolean = false)

/**
 * Everything a person changed on a photo, kept apart from the picture until it is sent: quarter [turns] and a free [angle], the [crop]
 * as shares of the turned picture, and the layers on top. Turning and cutting never touch what is drawn or written.
 */
@Immutable data class PhotoEdit(val turns: Int = 0, val angle: Float = 0f, val crop: Rect? = null, val strokes: List<PhotoStroke> = emptyList(), val labels: List<PhotoLabel> = emptyList()) {
    val degrees get() = (turns % 4) * 90f + angle
    val plain get() = this == PhotoEdit()
}

object Layers {
    val FULL = Rect(0f, 0f, 1f, 1f)
    const val PEN = 0.012f
    const val BLUR = 0.06f

    /** The turned picture before cutting. */
    fun turned(w: Int, h: Int, degrees: Float): Size {
        val r = Math.toRadians(degrees.toDouble()); val c = abs(cos(r)); val s = abs(sin(r))
        return Size((w * c + h * s).toFloat(), (w * s + h * c).toFloat())
    }

    /** What is sent, in pixels. */
    fun out(w: Int, h: Int, look: PhotoEdit): Size { val t = turned(w, h, look.degrees); val r = look.crop ?: FULL; return Size(t.width * r.width, t.height * r.height) }

    /** From pixels of the original to pixels of what is sent, times [scale]. */
    fun matrix(w: Int, h: Int, look: PhotoEdit, scale: Float = 1f): Matrix {
        val t = turned(w, h, look.degrees); val r = look.crop ?: FULL
        return Matrix().apply { postTranslate(-w / 2f, -h / 2f); postRotate(look.degrees); postTranslate(t.width / 2f, t.height / 2f); postTranslate(-r.left * t.width, -r.top * t.height); postScale(scale, scale) }
    }

    /** The largest cut with the picture's own shape that leaves no empty corners after a free turn. */
    fun inner(w: Int, h: Int, turns: Int, angle: Float): Rect? {
        if (angle == 0f) return null
        val w2 = if (turns % 2 == 0) w.toFloat() else h.toFloat(); val h2 = if (turns % 2 == 0) h.toFloat() else w.toFloat()
        val r = Math.toRadians(angle.toDouble()); val c = abs(cos(r)).toFloat(); val s = abs(sin(r)).toFloat()
        val k = minOf(w2 / (w2 * c + h2 * s), h2 / (w2 * s + h2 * c))
        val t = turned(w, h, (turns % 4) * 90f + angle)
        val sw = (k * w2 / t.width).coerceIn(0.05f, 1f); val sh = (k * h2 / t.height).coerceIn(0.05f, 1f)
        return Rect((1 - sw) / 2, (1 - sh) / 2, (1 + sw) / 2, (1 + sh) / 2)
    }

    /** From a point on screen to shares of the original, for a picture drawn with [m]. */
    fun toPicture(m: Matrix, w: Int, h: Int, x: Float, y: Float): Offset {
        val inv = Matrix(); m.invert(inv)
        val p = floatArrayOf(x, y); inv.mapPoints(p)
        return Offset(p[0] / w, p[1] / h)
    }

    /**
     * A small soft copy, drawn large under blurred lines: faces and numbers under it cannot be read. Each of its 24 spots along the longer
     * side is the average of all that lay there. (Android's own shrinking counts only a dot here and there: strong lines would stay as spots of black and white.)
     */
    fun blurred(source: Bitmap): Bitmap {
        val k = 24f / maxOf(source.width, source.height)
        var half = source
        while (maxOf(half.width, half.height) >= 2048) half = Bitmap.createScaledBitmap(half, (half.width / 2).coerceAtLeast(1), (half.height / 2).coerceAtLeast(1), true) // to half it is exact, and quick
        val w = half.width; val h = half.height
        val tiny = Bitmap.createBitmap((source.width * k).toInt().coerceAtLeast(1), (source.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        for (y in 0 until tiny.height) for (x in 0 until tiny.width) {
            val l = x * w / tiny.width; val t = y * h / tiny.height
            val a = ((x + 1) * w / tiny.width - l).coerceAtLeast(1); val b = ((y + 1) * h / tiny.height - t).coerceAtLeast(1)
            val all = IntArray(a * b).also { half.getPixels(it, 0, a, l, t, a, b) }
            tiny.setPixel(x, y, Color.rgb(all.sumOf { Color.red(it) } / all.size, all.sumOf { Color.green(it) } / all.size, all.sumOf { Color.blue(it) } / all.size))
        }
        return Bitmap.createScaledBitmap(tiny, (source.width / 8).coerceAtLeast(1), (source.height / 8).coerceAtLeast(1), true)
    }

    /** Draws the picture and its layers through [m]. [live] is the line a finger is drawing now. */
    fun draw(c: Canvas, source: Bitmap, look: PhotoEdit, m: Matrix, blurred: Bitmap? = null, live: PhotoStroke? = null, skip: Int = -1) {
        c.save(); c.concat(m)
        c.drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        marks(c, source.width, source.height, look, blurred, live, skip)
        c.restore()
    }

    /** The drawing and the words alone, in a picture of [w] by [h]. */
    fun marks(c: Canvas, w: Int, h: Int, look: PhotoEdit, blurred: Bitmap? = null, live: PhotoStroke? = null, skip: Int = -1) {
        val long = maxOf(w, h).toFloat()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val soft = blurred?.let { b -> BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(w.toFloat() / b.width, h.toFloat() / b.height) }) } }
        for (s in look.strokes + listOfNotNull(live)) {
            if (s.points.isEmpty()) continue
            pen.shader = if (s.blur) soft else null
            pen.isFilterBitmap = s.blur
            pen.color = if (s.blur) Color.GRAY else s.color
            pen.strokeWidth = long * if (s.blur) BLUR else PEN
            val path = Path(); s.points.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * w, o.y * h) else path.lineTo(o.x * w, o.y * h) }
            if (s.points.size == 1) path.lineTo(s.points[0].x * w + 0.1f, s.points[0].y * h)
            c.drawPath(path, pen)
        }
        look.labels.forEachIndexed { i, l -> if (i != skip) label(c, l, w, h) }
    }

    /** What is drawn and written on a video, clear everywhere else, to lie over its frames. Null when nothing is. */
    fun over(w: Int, h: Int, look: PhotoEdit): Bitmap? {
        if (look.strokes.isEmpty() && look.labels.none { it.text.isNotBlank() }) return null
        val b = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        marks(Canvas(b), w, h, look.copy(strokes = look.strokes.filter { !it.blur }))
        return b
    }

    /** One label, centred on its place, turned by its angle. On a pill the letters take black or white, whichever reads. */
    fun label(c: Canvas, l: PhotoLabel, w: Int, h: Int) {
        if (l.text.isBlank()) return
        val long = maxOf(w, h).toFloat()
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (l.size * long).coerceAtLeast(1f); textAlign = Paint.Align.CENTER; isFakeBoldText = true
            color = if (!l.pill) l.color else if (Color.luminance(l.color) > 0.5f) Color.BLACK else Color.WHITE
            if (!l.pill) setShadowLayer(textSize * 0.08f, 0f, textSize * 0.03f, Color.argb(140, 0, 0, 0))
        }
        val lines = l.text.lines()
        val gap = ink.fontSpacing
        val wide = lines.maxOf { ink.measureText(it) }
        val tall = gap * lines.size
        c.save()
        c.translate(l.at.x * w, l.at.y * h); c.rotate(l.angle)
        if (l.pill) { val pad = ink.textSize * 0.35f; c.drawRoundRect(RectF(-wide / 2 - pad, -tall / 2 - pad / 2, wide / 2 + pad, tall / 2 + pad / 2), ink.textSize * 0.4f, ink.textSize * 0.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = l.color }) }
        lines.forEachIndexed { i, s -> c.drawText(s, 0f, -tall / 2 + gap * i - ink.ascent(), ink) }
        c.restore()
    }

    /** The picture as it is sent. Corners a free turn leaves empty are white. */
    fun render(source: Bitmap, look: PhotoEdit, blurred: Bitmap? = null): Bitmap {
        if (look.plain) return source
        val o = out(source.width, source.height, look)
        val b = Bitmap.createBitmap(o.width.toInt().coerceAtLeast(1), o.height.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.WHITE); draw(this, source, look, matrix(source.width, source.height, look), blurred ?: if (look.strokes.any { it.blur }) blurred(source) else null) }
        return b
    }
}

/** Undo and redo for one picture. A finger that moves changes [now] at once; only when it lifts does the change become a step. */
@Stable
class EditSteps(start: PhotoEdit = PhotoEdit()) {
    var now by mutableStateOf(start)
        private set
    private val back = ArrayList<PhotoEdit>()
    private val ahead = ArrayList<PhotoEdit>()
    private var before: PhotoEdit? = null
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    fun set(next: PhotoEdit) { if (before != null) { now = next; return }; if (next == now) return; back += now; if (back.size > 80) back.removeAt(0); ahead.clear(); now = next; marks() }
    /** A gesture begins: what follows is one step. */
    fun begin() { if (before == null) before = now }
    fun end() { val b = before ?: return; before = null; if (b != now) { back += b; if (back.size > 80) back.removeAt(0); ahead.clear() }; marks() }
    fun undo() { end(); if (back.isEmpty()) return; ahead += now; now = back.removeAt(back.lastIndex); marks() }
    fun redo() { end(); if (ahead.isEmpty()) return; back += now; now = ahead.removeAt(ahead.lastIndex); marks() }
    private fun marks() { canUndo = back.isNotEmpty(); canRedo = ahead.isNotEmpty() }
}
