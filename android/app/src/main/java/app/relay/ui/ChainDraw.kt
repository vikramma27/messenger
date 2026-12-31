package app.relay.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.relay.core.ChainItem
import java.io.ByteArrayOutputStream

/** Where the words lie: from left to right, below that from right to left and so on, so that one thread goes through all of them without a jump. */
internal fun snake(sizes: List<Size>, wide: Float, gap: Float, line: Float): List<Rect> {
    val out = ArrayList<Rect>(sizes.size); var i = 0; var y = 0f; var back = false
    while (i < sizes.size) {
        var n = i; var used = 0f
        while (n < sizes.size && (n == i || used + gap + sizes[n].width <= wide)) { used += (if (n == i) 0f else gap) + sizes[n].width; n++ }
        val high = (i until n).maxOf { sizes[it].height }
        // A full row reaches from edge to edge; the last one ends where its words end.
        val air = if (n < sizes.size && n - i > 1) gap + (wide - used) / (n - i - 1) else gap
        var x = if (back) wide else 0f
        for (k in i until n) { val s = sizes[k]; val left = if (back) x - s.width else x; out += Rect(Offset(left, y + (high - s.height) / 2), s); x = if (back) left - air else left + s.width + air }
        y += high + line; i = n; back = !back
    }
    return out
}

/** The thread through the middles of the words. */
internal fun threadOf(at: List<Rect>): Path = Path().apply {
    at.forEachIndexed { i, r -> val o = r.center
        if (i == 0) moveTo(o.x, o.y) else { val p = at[i - 1].center
            if (kotlin.math.abs(o.y - p.y) < r.height * 0.6f) quadraticTo((p.x + o.x) / 2, p.y + r.height * 0.22f, o.x, o.y) else { val h = (o.y - p.y) * 0.5f; cubicTo(p.x, p.y + h, o.x, o.y - h, o.x, o.y) } }
    }
}

/** [share] of the thread, with a knot at its end while it grows. */
internal fun DrawScope.chainThread(path: Path, share: Float, color: Color, w: Float) {
    if (share >= 1f) return drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val m = PathMeasure().apply { setPath(path, false) }; val part = Path(); m.getSegment(0f, m.length * share, part, true)
    drawPath(part, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)); if (m.length > 0f) drawCircle(color, w * 1.8f, m.getPosition(m.length * share))
}

/** A word is a label of cloth, sewn on. */
internal fun DrawScope.wordLabel(r: Rect, cloth: Color, seam: Color, k: Float) {
    drawRoundRect(cloth, r.topLeft, r.size, CornerRadius(12 * k))
    drawRoundRect(seam.copy(alpha = 0.5f), r.topLeft + Offset(3.5f * k, 3.5f * k), Size(r.width - 7 * k, r.height - 7 * k), CornerRadius(9 * k), Stroke(1.3f * k, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * k, 4 * k))))
}

/** The picture of a finished thread: only the words, no names, so it can be shown to anybody. */
internal object ChainPicture {
    private const val W = 1080f; private const val MOST = 1920f; private const val EDGE = 72f; private const val HEAD = 190f

    private class Laid(val texts: List<TextLayoutResult>, val at: List<Rect>, val k: Float) { val high get() = at.maxOf { it.bottom } }
    private fun lay(words: List<ChainItem>, m: TextMeasurer, style: TextStyle, k: Float): Laid {
        val most = (W - 2 * EDGE - 28 * k).toInt()
        val texts = words.map { m.measure(it.text, style.copy(fontSize = (17 * k).sp, lineHeight = (24 * k).sp).forText(it.text), TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = most), density = Density(1f)) } // the picture has its own measure, whatever the screen's is
        return Laid(texts, snake(texts.map { Size(it.size.width + 28 * k, it.size.height + 18 * k) }, W - 2 * EDGE, 22 * k, 20 * k), k)
    }

    /** As large as fits: a short thread in large letters, a long one in small ones. */
    fun draw(words: List<ChainItem>, m: TextMeasurer, title: TextStyle, style: TextStyle, dye: Dye, other: Dye): ImageBitmap {
        var k = 4f; var l = lay(words, m, style, k); while (l.high > MOST - HEAD - EDGE && k > 0.9f) { k *= 0.88f; l = lay(words, m, style, k) }
        val high = (l.high + HEAD + EDGE).coerceAtLeast(1080f)
        return ImageBitmap(W.toInt(), high.toInt()).also { b -> CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(W, high)) {
            drawRect(dye.cloth)
            drawText(m.measure("A thread of ${words.size} words", title.copy(fontSize = 52.sp, lineHeight = 60.sp, color = dye.onCloth), maxLines = 1, density = Density(1f)), topLeft = Offset(EDGE, 74f))
            drawContext.transform.translate(EDGE, HEAD)
            chainThread(threadOf(l.at), 1f, dye.onCloth.copy(alpha = 0.7f), 3.2f * l.k)
            words.forEachIndexed { i, w -> val d = if (w.mine) dye else other; val r = l.at[i]; wordLabel(r, d.tint, d.solid, l.k); drawText(l.texts[i], Day.text, r.topLeft + Offset(14 * l.k, 9 * l.k)) }
            drawContext.transform.translate(-EDGE, -HEAD)
        } }
    }

    fun jpeg(b: ImageBitmap): ByteArray = ByteArrayOutputStream().also { b.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, 93, it) }.toByteArray()
}
