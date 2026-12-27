package app.relay.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

// The one place where a picture becomes dots in memory. Most pictures come from other phones, and a file of a few kilobytes can
// claim to be 65 000 dots wide: decoded as it says, it takes the whole memory, or Android ends the app when it is drawn (it
// refuses to draw above 100 MB), and does so again at every start, because the chat list shows it. So nothing is decoded before its size was read, and
// nothing becomes larger than its place needs. scripts/checks/one_decoder.py keeps every other file from decoding on its own.

/** Dots a picture in a page may have at most: 16 MB in memory. */
internal const val DOTS = 4_000_000
/** The same for the one picture that is looked at closely: 64 MB, which a long screenshot or a plan needs to stay readable. */
internal const val CLOSE = 16_000_000
/** The same for the tiny copies a message carries. */
private const val TINY = 1_000_000

/**
 * The longest picture this phone draws in one piece. Before Android 9 the graphics chip has to take a picture whole, and leaves out a longer one
 * without a word: the page stays blank. Chips of that time take 4096 dots or more. Since Android 9 the system divides it itself.
 */
internal fun inOnePiece(sdk: Int) = if (sdk < 28) 4096 else Int.MAX_VALUE
/** The same for the phone in the hand; a test sets a small one. */
internal var onePiece: Int = inOnePiece(Build.VERSION.SDK_INT)

/** A picture ready to be drawn: whole, or in pieces where it is longer than this phone draws at once. */
internal fun painted(b: Bitmap, most: Int = onePiece): Painter = if (maxOf(b.width, b.height) <= most) BitmapPainter(b.asImageBitmap()) else Pieces(b, most)

/**
 * A picture in pieces of at most [most] dots. Each reaches [RIM] dots under the next one, which is laid over it, and knows as many dots before its own
 * first one: so nothing shines through where two meet, and the dots there are mixed as in the whole picture, however close or far one looks.
 */
private class Pieces(b: Bitmap, most: Int) : Painter() {
    private class Piece(val picture: ImageBitmap, val from: IntOffset, val at: IntOffset, val size: IntSize)
    private val w = b.width; private val h = b.height
    override val intrinsicSize = Size(w.toFloat(), h.toFloat())
    private val all = (most - 2 * RIM).let { step ->
        (0 until h step step).flatMap { y -> (0 until w step step).map { x ->
            val l = maxOf(0, x - RIM); val t = maxOf(0, y - RIM); val r = minOf(w, x + step + RIM); val low = minOf(h, y + step + RIM)
            Piece(Bitmap.createBitmap(b, l, t, r - l, low - t).asImageBitmap(), IntOffset(x - l, y - t), IntOffset(x, y), IntSize(r - x, low - y))
        } }
    }
    override fun DrawScope.onDraw() = scale(size.width.roundToInt() / w.toFloat(), size.height.roundToInt() / h.toFloat(), Offset.Zero) {
        for (p in all) drawImage(p.picture, p.from, p.size, p.at, p.size)
    }
}
private const val RIM = 32

/** By how much a picture of [w] x [h] is thinned out, in powers of two, so that at most [dots] are left. */
internal fun thinning(w: Int, h: Int, dots: Int): Int {
    var n = 1
    while (maxOf(1, w / n).toLong() * maxOf(1, h / n) > dots) n *= 2
    return n
}

/** The same for a picture that is [long] on its longer side, so that it is drawn in one piece. */
private fun shorter(long: Int): Int { var n = 1; while ((long + n - 1L) / n > onePiece) n *= 2; return n }

/** How large a picture says it is, without reading more than its head; null when it is none. */
internal fun bounds(open: () -> InputStream): Pair<Int, Int>? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, o) }
    return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
}

/**
 * A picture as large as a place needs: its shorter side stays at [side] or above ([longer]: its longer side), and it never has more
 * than [dots] dots, whatever the file says, and is never longer than this phone draws in one piece, unless it is looked at closely ([CLOSE], see [painted]).
 * Null when it is no picture.
 */
internal fun decode(open: () -> InputStream, side: Int, dots: Int = DOTS, longer: Boolean = false): Bitmap? {
    val (w, h) = bounds(open) ?: return null
    val o = BitmapFactory.Options().apply { inSampleSize = maxOf(Integer.highestOneBit(maxOf(1, (if (longer) maxOf(w, h) else minOf(w, h)) / side)), thinning(w, h, dots), if (dots < CLOSE) shorter(maxOf(w, h)) else 1) }
    return open().use { BitmapFactory.decodeStream(it, null, o) }
}

/** Six small pieces of a picture, spread over it, as they look when it is made [w] x [h]; empty where this phone cannot open only a part of it. */
internal fun pieces(open: () -> InputStream, w: Int, h: Int): List<Bitmap> = runCatching {
    @Suppress("DEPRECATION") val d = open().use { if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(it) else BitmapRegionDecoder.newInstance(it, false) } ?: return emptyList()
    try {
        val upright = (d.width > d.height) == (w > h); val k = d.width.toFloat() / if (upright) w else h // the file may lie on its side
        val own = (PIECE * k).toInt(); val o = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(maxOf(1, k.toInt())) }
        (0 until 6).mapNotNull { i ->
            val x = ((d.width - own) * (0.2f + 0.6f * (i % 2))).toInt().coerceAtLeast(0); val y = ((d.height - own) * (0.15f + 0.35f * (i / 2))).toInt().coerceAtLeast(0)
            d.decodeRegion(Rect(x, y, minOf(d.width, x + own), minOf(d.height, y + own)), o)?.let { b -> if (k <= 1f) b else Bitmap.createScaledBitmap(b, minOf(PIECE, b.width), minOf(PIECE, b.height), true) }
        }
    } finally { d.recycle() }
}.getOrDefault(emptyList())
private const val PIECE = 320

/** The same for a picture that is in memory already, as large as it is, up to [dots]. Null when it is none, or no memory is left for it. */
internal fun decode(b: ByteArray?, dots: Int = TINY): Bitmap? = b?.let { runCatching { decode({ it.inputStream() }, Int.MAX_VALUE, dots) }.getOrNull() }

/** The tiny copy that a message, a file or a status carries, ready to be shown. */
internal fun tiny(b: ByteArray?): ImageBitmap? = decode(b)?.asImageBitmap()

/** A picture that may move (GIF, WebP). Each of its frames keeps to [DOTS] as well. */
@RequiresApi(28)
internal fun movingPicture(b: ByteArray): Drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(b))) { d, info, _ ->
    d.setTargetSampleSize(thinning(info.size.width, info.size.height, DOTS))
}
