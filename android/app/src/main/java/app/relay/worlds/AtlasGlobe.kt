package app.relay.worlds

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import app.relay.core.AtlasMap
import app.relay.ui.Night
import app.relay.ui.Palette
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val RAD = (Math.PI / 180).toFloat()

/**
 * Where a place of the map stands on the screen. Near by the cloth lies flat; from far away it is drawn over a ball, and in between it unrolls: each
 * point goes straight from its place on the ball to its place on the flat map. The middle of the picture is the same in both, and as large.
 */
internal class AtlasBall {
    /** 0 flat, 1 a ball. */
    var round = 0f; private set
    var r = 0f; private set; private var midX = 0f; private var midY = 0f; private var lon0 = 0f; private var y0 = 0f; private var s0 = 0f; private var c0 = 1f; private var scale = 1f
    /** What [put] has found. [front]: 1 on the side that faces us, 0 behind, softly at the rim. */
    var x = 0f; private set
    var y = 0f; private set
    var front = 1f; private set

    fun look(round: Float, lon: Float, my: Float, scale: Float, wide: Float, high: Float) {
        this.round = round; this.scale = scale; midX = wide / 2; midY = high / 2; lon0 = lon; y0 = my; r = scale / RAD; val lat = AtlasMap.lat(my) * RAD; s0 = sin(lat); c0 = cos(lat)
    }
    /** [rim]: what is behind is laid on the edge of the ball, as a cloth's corners need it; else it stays where it is, and [front] says that it is not seen. */
    fun put(lon: Float, my: Float, rim: Boolean = false) {
        val fx = (lon - lon0) * scale + midX; val fy = (my - y0) * scale + midY
        if (round <= 0f) { x = fx; y = fy; front = 1f; return }
        val lat = AtlasMap.lat(my) * RAD; val l = (lon - lon0) * RAD; val s = sin(lat); val c = cos(lat); val cl = cos(l)
        var px = c * sin(l); var py = -(c0 * s - s0 * c * cl); val z = s0 * s + c0 * c * cl
        if (rim && z < 0f) { val far = hypot(px, py); if (far > 1e-4f) { px /= far; py /= far } }
        x = fx + (midX + px * r - fx) * round; y = fy + (midY + py * r - fy) * round
        front = 1f - round * (1f - (z / 0.16f).coerceIn(0f, 1f))
    }
    /** What place of the map stands at this point of the screen; null beside the ball. */
    fun back(px: Float, py: Float): Offset? {
        if (round < 0.5f) return Offset(lon0 + (px - midX) / scale, y0 + (py - midY) / scale)
        val a = (px - midX) / r; val b = -(py - midY) / r; val z2 = 1f - a * a - b * b; if (z2 < 0f) return null; val z = kotlin.math.sqrt(z2)
        val lat = kotlin.math.asin((b * c0 + z * s0).coerceIn(-1f, 1f)); var lon = lon0 + kotlin.math.atan2(a, z * c0 - b * s0) / RAD; if (lon > 180f) lon -= 360f else if (lon < -180f) lon += 360f
        return Offset(lon, AtlasMap.y(lat / RAD))
    }
    fun seen(lon: Float, my: Float): Boolean { put(lon, my); return front > 0.02f }

    companion object {
        /** So many degrees over the narrower side: up to [FLAT] the cloth lies flat, from [BALL] on it is a ball. */
        const val FLAT = 92f; const val BALL = 124f; const val FAR = 165f
        fun of(degrees: Float): Float { val t = ((degrees - FLAT) / (BALL - FLAT)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    }
}

/** The sea of the whole earth in small pieces, so that each can be bent by itself and those behind the ball are left out. */
internal class AtlasPieces(sea: AtlasSea) {
    class Piece(val image: Bitmap, val left: Float, val top: Float, val wide: Float, val high: Float)
    val all: List<Piece> = run {
        val map = sea.image.asAndroidBitmap(); val out = ArrayList<Piece>(COLS * ROWS)
        for (j in 0 until ROWS) for (i in 0 until COLS) {
            val x0 = map.width * i / COLS; val x1 = map.width * (i + 1) / COLS; val y0 = map.height * j / ROWS; val y1 = map.height * (j + 1) / ROWS
            out += Piece(Bitmap.createBitmap(map, x0, y0, x1 - x0, y1 - y0), sea.left + x0 / sea.fine, sea.top + y0 / sea.fine, (x1 - x0) / sea.fine, (y1 - y0) / sea.fine)
        }
        out
    }
    private companion object { const val COLS = 16; const val ROWS = 9 }
}

/** Bends pictures over the ball. Keeps what it needs for drawing, so that nothing is made while it turns. */
internal class AtlasBend(p: Palette) {
    private val corners = FloatArray(2 * (CELLS + 1) * (CELLS + 1)); private val pen = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dyes = p.dyes.map { PorterDuffColorFilter(it.solid.toArgb(), PorterDuff.Mode.SRC_IN) }
    fun draw(c: Canvas, b: AtlasBall, image: Bitmap, left: Float, top: Float, wide: Float, high: Float, alpha: Float, dye: Int, w: Float, h: Float) {
        var k = 0; var any = false; var x0 = 1e9f; var y0 = 1e9f; var x1 = -1e9f; var y1 = -1e9f
        for (j in 0..CELLS) for (i in 0..CELLS) { b.put(left + wide * i / CELLS, top + high * j / CELLS, rim = true); if (b.front > 0f) any = true
            corners[k++] = b.x; corners[k++] = b.y; x0 = min(x0, b.x); x1 = max(x1, b.x); y0 = min(y0, b.y); y1 = max(y1, b.y) }
        if (!any || x1 < 0 || y1 < 0 || x0 > w || y0 > h) return
        pen.alpha = (alpha * 255).toInt().coerceIn(0, 255); pen.colorFilter = if (dye >= 0) dyes[dye] else null
        c.drawBitmapMesh(image, CELLS, CELLS, corners, 0, null, 0, pen)
    }
    private companion object { const val CELLS = 6 }
}

/** The night around the ball: it comes as the map rolls up. The stars stand in their places; they turn a little as the earth is turned. */
internal fun DrawScope.night(b: AtlasBall, lon: Float, dp: Float) {
    val a = b.round; if (a <= 0f) return
    drawRect(Night.bg, alpha = a); val c = Night.text; val long = size.width * 1.2f
    for (i in 0 until STARS) {
        val deep = 0.25f + 0.75f * ((i * 31) % 17) / 17f; var x = ((i * 7919) % 1009) / 1009f * long - lon * deep * 0.9f * dp; x = ((x % long) + long) % long - 0.1f * size.width
        drawCircle(c, (0.5f + 0.9f * deep) * dp, Offset(x, ((i * 104729) % 997) / 997f * size.height), alpha = a * (0.22f + 0.6f * deep * deep))
    }
    val far = b.r * 1.16f; val mid = Offset(size.width / 2, size.height / 2)
    if (far > 1f) drawCircle(Brush.radialGradient(0.80f to Night.dyes[4].solid.copy(alpha = 0.55f), 0.90f to Night.dyes[4].solid.copy(alpha = 0.18f), 0.97f to Color.Transparent, 1f to Color.Transparent, center = mid, radius = far), far * 0.98f, mid, alpha = a) // the circle ends where nothing of the light is left: at its very edge some phones draw the first colour again
}
private const val STARS = 150

/** Light from the upper left, dusk at the lower right: what makes a ball of a disc. */
internal fun DrawScope.dusk(b: AtlasBall, c: Palette) {
    val a = b.round; if (a <= 0f || b.r <= 1f) return; val mid = Offset(size.width / 2, size.height / 2)
    drawCircle(Brush.radialGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 0.86f to c.scrim.copy(alpha = 0.30f), 1f to c.scrim.copy(alpha = 0.72f), center = mid + Offset(-b.r * 0.30f, -b.r * 0.32f), radius = b.r * 1.44f), b.r, mid, alpha = a)
}

/** Everything of the cloth, bent: land, the dyed realms, and the sea that the land is cut out of. */
internal fun DrawScope.ball(d: AtlasDesk, b: AtlasBall, sea: AtlasPieces?, bend: AtlasBend, c: Palette, most: Float) {
    val n = drawContext.canvas.nativeCanvas; val mid = Offset(size.width / 2, size.height / 2); val w = size.width; val h = size.height
    if (b.round >= 1f) drawCircle(c.surface, b.r, mid) else {
        // While it unrolls, the land lies under the pieces of the sea only; nothing of it stands beyond the edge of the cloth.
        drawCircle(c.surface, b.r, mid, alpha = b.round); if (b.round < 0.6f) drawRect(c.surface, alpha = 1f - b.round / 0.6f)
    }
    if (sea == null) { drawCircle(c.dyes[4].tint, b.r, mid, alpha = b.round); return }
    val all = d.kept.realms
    for (i in all.indices) { val q = all[i]; val a = strength(d.place, q.shape.from, q.shape.to); if (a <= 0f) continue; b.put(q.midX, q.midY); val s = max(b.front, 0.25f).let { if (away(d.x, q.midX) > 115f) b.front else it }; if (s <= 0.02f) continue
        bend.draw(n, b, q.image.asAndroidBitmap(), q.left, q.top, q.wide, q.high, a * most * s, q.shape.dye, w, h) }
    for (i in sea.all.indices) { val p = sea.all[i]; bend.draw(n, b, p.image, p.left, p.top, p.wide, p.high, 1f, -1, w, h) }
}
/** Degrees between two longitudes, the shorter way round. */
internal fun away(a: Float, b: Float): Float { val d = abs(a - b) % 360f; return if (d > 180f) 360f - d else d }
