package app.relay.games

import android.content.Context
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import app.relay.R
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Letters and numerals cut out of cloth, for the great moments: the shape, a border it is sewn on, a running stitch along its edge,
// and a weave one can see. Everything is worked out once for its size and sewn once into a picture; after that the picture is moved.
// The shapes have thousands of corners: given to the graphics chip anew in each frame they stopped a whole phone at the end of a game.

internal val CHALK = Color(0xFFFFF4DF)
private val NIGHT = Color(0xFF1A130D)

/** What is written or sewn on [cloth]: cream on dark cloth, nearly black on light. */
internal fun inkOn(cloth: Color) = if (cloth.luminance() > 0.36f) NIGHT else CHALK

/** [text] as one shape, [high] tall and no wider than [most], with its middle at 0, 0. */
internal fun glyphs(context: Context, text: String, high: Float, most: Float = Float.MAX_VALUE): Path {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.anek_tamil); textSize = 400f; setFontVariationSettings("'wght' 800, 'wdth' 115")
    }
    val p = android.graphics.Path(); paint.getTextPath(text, 0, text.length, 0f, 0f, p)
    p.op(android.graphics.Path(p), android.graphics.Path.Op.UNION) // the letters of a font lie over themselves in places
    val b = android.graphics.RectF(); p.computeBounds(b, true)
    if (b.isEmpty) return Path()
    val k = minOf(high / b.height(), most / b.width())
    p.transform(android.graphics.Matrix().apply { setTranslate(-b.centerX(), -b.centerY()); postScale(k, k) })
    return p.asComposePath()
}

/**
 * Any drawing that stays the same, sewn once into a picture and from then on only moved, turned, stretched and faded: what [sew] draws within [bounds]. [fine] below 1: a soft light,
 * for which a smaller picture is enough. What is given to the phone in each frame may only be such pictures and simple lines, circles and rectangles.
 */
internal class Swatch(bounds: Rect, private val fine: Float = 1f, private val sew: DrawScope.() -> Unit) {
    val area = Rect(floor(bounds.left), floor(bounds.top), ceil(bounds.right), ceil(bounds.bottom))
    private var picture: ImageBitmap? = null
    private fun picture(on: DrawScope): ImageBitmap? = picture ?: run {
        val w = ceil(area.width * fine).toInt(); val h = ceil(area.height * fine).toInt(); if (area.width < 1f || area.height < 1f) return@run null
        ImageBitmap(w, h).also { to ->
            CanvasDrawScope().draw(on, on.layoutDirection, Canvas(to), area.size) { scale(w / area.width, h / area.height, Offset.Zero) { translate(-area.left, -area.top) { sew() } } }
            to.prepareToDraw(); picture = to
        }
    }
    /** All of it, or only the [part] of it that lies in there, to whole points. A [ink] gives a shape that was sewn in white its colour. */
    fun DrawScope.lay(alpha: Float = 1f, ink: ColorFilter? = null, part: Rect? = null) {
        if (alpha <= 0f) return
        val p = picture(this) ?: return; val a = alpha.coerceAtMost(1f)
        if (part == null && fine == 1f) { drawImage(p, area.topLeft, a, colorFilter = ink); return }
        val r = (part ?: area).intersect(area).let { Rect(it.left.roundToInt().toFloat(), it.top.roundToInt().toFloat(), it.right.roundToInt().toFloat(), it.bottom.roundToInt().toFloat()) }
        if (r.width < 1f || r.height < 1f) return
        val kx = p.width / area.width; val ky = p.height / area.height
        drawImage(p, IntOffset(((r.left - area.left) * kx).roundToInt(), ((r.top - area.top) * ky).roundToInt()), IntSize((r.width * kx).roundToInt(), (r.height * ky).roundToInt()), IntOffset(r.left.toInt(), r.top.toInt()), IntSize(r.width.toInt(), r.height.toInt()), a, colorFilter = ink)
    }
}
internal fun DrawScope.lay(it: Swatch, alpha: Float = 1f, ink: ColorFilter? = null, part: Rect? = null) = with(it) { lay(alpha, ink, part) }

/** The bounds of this shape with [by] more on each side: for its outline, its shadow. */
internal fun Path.room(by: Float): Rect = getBounds().inflate(by)

/** A shape cut out of cloth: [face], the [border] it is sewn on, and the line of its [stitches]. */
internal class Cut(val face: Path, val border: Path, val hem: Path, val stitches: Path, val dash: Stroke, val thin: Stroke) {
    private class Sewn(val cloth: Brush, val color: Color, val picture: ImageBitmap?, val at: Offset)
    private var sewn: Sewn? = null

    /** The picture of it in [cloth], and where its corner lies when its middle is at 0, 0. Null: there is nothing to see. */
    fun picture(cloth: Brush, color: Color, on: DrawScope): Pair<ImageBitmap, Offset>? {
        val s = sewn?.takeIf { it.cloth == cloth && it.color == color } ?: sew(cloth, color, on).also { sewn = it }
        return s.picture?.let { it to s.at }
    }
    private fun sew(cloth: Brush, color: Color, on: DrawScope): Sewn {
        val b = border.getBounds(); val room = ceil(dash.width * 5f) // for the shadow
        if (b.width < 1f || b.height < 1f) return Sewn(cloth, color, null, Offset.Zero)
        val at = Offset(floor(b.left) - room, floor(b.top) - room)
        val w = ceil(b.right + room - at.x); val h = ceil(b.bottom + room - at.y)
        val to = ImageBitmap(w.toInt(), h.toInt())
        CanvasDrawScope().draw(on, on.layoutDirection, Canvas(to), Size(w, h)) { translate(-at.x, -at.y) { sewCloth(this@Cut, cloth, color) } }
        to.prepareToDraw()
        return Sewn(cloth, color, to, at)
    }
}

internal fun cutOut(context: Context, text: String, high: Float, on: CacheDrawScope): Cut {
    val rim = high * 0.032f
    val face = glyphs(context, text, high - 2 * rim)
    /** The line round [face], [wide] to both sides, as a shape. */
    fun line(wide: Float) = android.graphics.Path().also { out ->
        android.graphics.Paint().apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 2 * wide; strokeJoin = android.graphics.Paint.Join.ROUND }.getFillPath(face.asAndroidPath(), out)
    }.asComposePath()
    val border = Path().apply { op(face, line(rim), PathOperation.Union) }
    val stitches = Path().apply { op(face, line(high * 0.04f), PathOperation.Difference) }
    val hem = Path().apply { op(face, stitches, PathOperation.Difference) }
    val w = with(on) { maxOf(high * 0.012f, 1.6f.dp.toPx()) }
    return Cut(face, border, hem, stitches, Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 4f, w * 3.2f))), Stroke(w * 0.5f))
}

/** Draws [cut] with its middle at 0, 0, sewn in the ink that shows on [color]. */
internal fun DrawScope.cutCloth(cut: Cut, cloth: Brush, color: Color, alpha: Float = 1f) { cut.picture(cloth, color, this)?.let { (picture, at) -> drawImage(picture, at, alpha) } }

private fun DrawScope.sewCloth(cut: Cut, cloth: Brush, color: Color) {
    val ink = inkOn(color); val k = cut.dash.width
    translate(k * 1.6f, k * 3.4f) { drawPath(cut.border, Color.Black.copy(alpha = 0.2f)) }
    translate(k * 0.8f, k * 1.8f) { drawPath(cut.border, Color.Black.copy(alpha = 0.34f)) }
    drawPath(cut.border, ink)
    drawPath(cut.face, cloth)
    drawPath(cut.hem, Color.Black.copy(alpha = 0.15f))
    drawPath(cut.stitches, ink, style = cut.dash)
}

/** Woven cloth in [color], coarse enough to be seen from afar. */
internal fun weave(color: Color, on: CacheDrawScope): Brush {
    val k = with(on) { 1.25f.dp.toPx() }.toInt().coerceAtLeast(1)
    val n = 8 * k // two threads by two
    val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
    fun shade(f: Float) = Color((color.red * f).coerceIn(0f, 1f), (color.green * f).coerceIn(0f, 1f), (color.blue * f).coerceIn(0f, 1f)).toArgb()
    for (y in 0 until n) for (x in 0 until n) {
        val over = (x / (4 * k) + y / (4 * k)) % 2 == 0
        val across = (if (over) y else x) % (4 * k) / (4f * k) // 0 to 1 over the thread that lies on top
        val round = 1f - 4f * (across - 0.5f) * (across - 0.5f)
        b.setPixel(x, y, shade((if (over) 0.80f else 0.74f) + 0.28f * round))
    }
    return ShaderBrush(ImageShader(b.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/** A label [a] wide and [b] high round 0, 0, its short sides cut with zigzag scissors of teeth [tooth] deep. */
internal fun zigzag(a: Float, b: Float, tooth: Float): Path = Path().apply {
    val n = (b / (tooth * 1.5f)).toInt().coerceAtLeast(3)
    moveTo(-a / 2, -b / 2); lineTo(a / 2, -b / 2)
    for (i in 0 until n) { lineTo(a / 2 - tooth, -b / 2 + b * (i + 0.5f) / n); lineTo(a / 2, -b / 2 + b * (i + 1f) / n) }
    lineTo(-a / 2, b / 2)
    for (i in 0 until n) { lineTo(-a / 2 + tooth, b / 2 - b * (i + 0.5f) / n); lineTo(-a / 2, b / 2 - b * (i + 1f) / n) }
    close()
}
