package app.relay.worlds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import app.relay.core.Atlas
import app.relay.core.AtlasMap
import app.relay.core.AtlasShape
import app.relay.ui.Palette
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A coast, a lake or a river: longitude and [AtlasMap.y] in turns, and the box it fits in. */
internal class AtlasLine(val kind: Int, val at: FloatArray) {
    val left: Float; val top: Float; val right: Float; val low: Float
    init { var a = 999f; var b = 999f; var c = -999f; var d = -999f; for (i in at.indices step 2) { a = min(a, at[i]); c = max(c, at[i]); b = min(b, at[i + 1]); d = max(d, at[i + 1]) }; left = a; top = b; right = c; low = d }
    companion object { const val LAND = 1; const val LAKE = 2; const val RIVER = 3 }
}

/** The dyed cloth of one realm at one time: a small picture of how strong the dye is, soft at its edges, and where it lies on the map. */
internal class AtlasDyed(val shape: AtlasShape, val image: ImageBitmap, val left: Float, val top: Float, val wide: Float, val high: Float, val midX: Float, val midY: Float, val room: Float)

/** A way, made round between its places. [sum]: how long it is up to each point. */
internal class AtlasWay(val shape: AtlasShape, val at: FloatArray, val sum: FloatArray)

internal class AtlasKept(val atlas: Atlas, val lines: List<AtlasLine>, val realms: List<AtlasDyed>, val ways: List<AtlasWay>)

/** Read once and kept while the app runs: about 0.3 MB in the app, some 4 MB when it is open. */
internal object AtlasStore {
    private val one = Mutex()
    @Volatile var kept: AtlasKept? = null
        private set
    private val worlds = HashMap<Boolean, AtlasSea>()

    suspend fun get(c: Context): AtlasKept = kept ?: one.withLock { kept ?: withContext(Dispatchers.Default) { load(c.applicationContext) }.also { kept = it } }

    /** The whole earth, small: for the first moment, for what lies outside the sharp picture, and for the cards in a chat. */
    suspend fun world(c: Context, p: Palette): AtlasSea { val k = get(c); return one.withLock { worlds[p.dark] ?: withContext(Dispatchers.Default) { AtlasSea.draw(k.lines, AtlasMap.WEST, AtlasMap.NORTH, 360f, AtlasMap.SOUTH - AtlasMap.NORTH, 3.2f, 1f, p) }.also { worlds[p.dark] = it } } }

    @Volatile private var lights: app.relay.core.AtlasFinds? = null
    /** The finds, read when the atlas is opened for the first time: about a tenth of a second and three megabytes. */
    suspend fun finds(c: Context): app.relay.core.AtlasFinds = lights ?: one.withLock { lights ?: withContext(Dispatchers.Default) { app.relay.core.AtlasFinds.read(c.assets.open("atlas/finds.bin").use { it.readBytes() }) }.also { lights = it } }

    private val cut = HashMap<Boolean, AtlasPieces>()
    /** The same sea, finer and in pieces, for the ball. */
    suspend fun pieces(c: Context, p: Palette): AtlasPieces { val k = get(c); return one.withLock { cut[p.dark] ?: withContext(Dispatchers.Default) { AtlasPieces(AtlasSea.draw(k.lines, AtlasMap.WEST, AtlasMap.NORTH, 360f, AtlasMap.SOUTH - AtlasMap.NORTH, 5.6f, 1.6f, p)) }.also { cut.clear(); cut[p.dark] = it } } }

    private fun load(c: Context): AtlasKept {
        fun words(n: String) = c.assets.open("atlas/$n.txt").use { it.readBytes().decodeToString() }
        val there = c.assets.list("atlas").orEmpty(); fun maybe(n: String) = if ("$n.txt" in there) words(n) else ""
        val a = Atlas.read(words("cards"), words("realms"), words("routes"), maybe("journeys"), maybe("lives"))
        return AtlasKept(a, c.assets.open("atlas/land.bin").use { lines(it.readBytes()) }, a.realms.map(::dyed), a.routes.map(::way))
    }

    internal fun lines(all: ByteArray): List<AtlasLine> {
        val b = ByteBuffer.wrap(all); require(b.int == 0x4C414E44) { "atlas_land" }
        val out = ArrayList<AtlasLine>()
        while (b.hasRemaining()) { val kind = b.get().toInt(); val n = b.short.toInt() and 0xFFFF; out += AtlasLine(kind, FloatArray(2 * n) { val v = b.short / 180f; if (it % 2 == 0) v else AtlasMap.y(v) }) }
        return out
    }

    /** Fills the corners, then lets the dye run: three times a mean of the neighbours is as good as a true blur. */
    internal fun dyed(s: AtlasShape): AtlasDyed {
        val line = AtlasLine(0, s.points); val w = line.right - line.left; val h = line.low - line.top
        val soft = (sqrt(w * h) * 0.07f).coerceIn(0.18f, 1.6f); val fine = (90f / max(w, h)).coerceIn(2.5f, 16f); val rim = soft * 2.2f
        val left = line.left - rim; val top = line.top - rim; val nx = ceil((w + 2 * rim) * fine).toInt(); val ny = ceil((h + 2 * rim) * fine).toInt()
        var a = FloatArray(nx * ny); val n = s.points.size / 2; val cuts = FloatArray(n)
        var sx = 0f; var sy = 0f; for (i in 0 until n) { sx += s.points[2 * i]; sy += s.points[2 * i + 1] }
        for (y in 0 until ny) {
            val at = top + (y + 0.5f) / fine; var many = 0
            for (i in 0 until n) { val j = (i + 1) % n; val y0 = s.points[2 * i + 1]; val y1 = s.points[2 * j + 1]; if ((y0 <= at) != (y1 <= at)) cuts[many++] = s.points[2 * i] + (at - y0) / (y1 - y0) * (s.points[2 * j] - s.points[2 * i]) }
            java.util.Arrays.sort(cuts, 0, many)
            for (k in 0 until many - 1 step 2) for (x in max(0, ((cuts[k] - left) * fine).roundToInt()) until min(nx, ((cuts[k + 1] - left) * fine).roundToInt())) a[y * nx + x] = 1f
        }
        val r = (soft * fine * 0.62f).roundToInt().coerceAtLeast(1); var b = FloatArray(nx * ny)
        repeat(3) { mean(a, b, nx, ny, r, 1, nx); mean(b, a, ny, nx, r, nx, 1) }
        val argb = IntArray(nx * ny) { ((a[it].coerceIn(0f, 1f) * 255).toInt() shl 24) or 0xFFFFFF }
        return AtlasDyed(s, Bitmap.createBitmap(argb, nx, ny, Bitmap.Config.ARGB_8888).asImageBitmap(), left, top, nx / fine, ny / fine, sx / n, sy / n, w)
    }
    private fun mean(from: FloatArray, to: FloatArray, long: Int, rows: Int, r: Int, step: Int, row: Int) {
        val share = 1f / (2 * r + 1)
        for (y in 0 until rows) { var s = 0f; val o = y * row; for (i in 0..min(r, long - 1)) s += from[o + i * step]
            for (x in 0 until long) { to[o + x * step] = s * share; if (x + r + 1 < long) s += from[o + (x + r + 1) * step]; if (x - r >= 0) s -= from[o + (x - r) * step] } }
    }

    internal fun way(s: AtlasShape): AtlasWay {
        val p = s.points; val n = p.size / 2; val parts = 8; val out = FloatArray(((n - 1) * parts + 1) * 2); var k = 0
        fun at(i: Int, d: Int) = p[i.coerceIn(0, n - 1) * 2 + d]
        for (i in 0 until n - 1) for (j in 0 until parts) { val t = j / parts.toFloat(); for (d in 0..1) { val a = at(i - 1, d); val b = at(i, d); val c = at(i + 1, d); val e = at(i + 2, d); out[k++] = 0.5f * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - e) * t * t + (3 * b - a - 3 * c + e) * t * t * t) } }
        out[k++] = at(n - 1, 0); out[k] = at(n - 1, 1)
        val sum = FloatArray(out.size / 2); for (i in 1 until sum.size) { val dx = out[2 * i] - out[2 * i - 2]; val dy = out[2 * i + 1] - out[2 * i - 1]; sum[i] = sum[i - 1] + sqrt(dx * dx + dy * dy) }
        return AtlasWay(s, out, sum)
    }
}

/**
 * The sea with the land cut out of it. It lies over the dyed realms, so that no dye runs into the water. A finger moves the picture; when it leaves
 * its frame or the size changes much, a new one is drawn beside the main thread.
 */
internal class AtlasSea(val image: ImageBitmap, val left: Float, val top: Float, val wide: Float, val high: Float, /** Points of it for one degree. */ val fine: Float) {
    companion object {
        fun draw(lines: List<AtlasLine>, left: Float, top: Float, wide: Float, high: Float, fine: Float, dp: Float, p: Palette): AtlasSea {
            val w = (wide * fine).toInt().coerceAtLeast(1); val h = (high * fine).toInt().coerceAtLeast(1)
            val map = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(map); val water = p.dyes[4].tint.toArgb(); val shore = p.dyes[4].solid.toArgb()
            c.drawColor(water)
            val land = Path().apply { fillType = Path.FillType.EVEN_ODD }; val lakes = Path(); val rivers = Path()
            for (l in lines) {
                if (l.right < left || l.left > left + wide || l.low < top || l.top > top + high) continue
                if (l.kind != AtlasLine.RIVER && (l.right - l.left) * fine < 1.2f && (l.low - l.top) * fine < 1.2f) continue
                val to = when (l.kind) { AtlasLine.LAND -> land; AtlasLine.LAKE -> lakes; else -> rivers }
                var x0 = 0f; var y0 = 0f
                for (i in l.at.indices step 2) {
                    val x = (l.at[i] - left) * fine; val y = (l.at[i + 1] - top) * fine
                    if (i == 0) to.moveTo(x, y) else { if (i < l.at.size - 2 && abs(x - x0) < 0.9f && abs(y - y0) < 0.9f) continue; to.lineTo(x, y) }
                    x0 = x; y0 = y
                }
                if (l.kind != AtlasLine.RIVER) to.close()
            }
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; color = shore }
            for ((width, alpha) in SHORE) { pen.strokeWidth = width * dp; pen.alpha = alpha; c.drawPath(land, pen) } // the water grows deeper in rings, away from the coast
            val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            c.drawPath(land, cut)
            pen.strokeWidth = 0.9f * dp; pen.alpha = 90; c.drawPath(rivers, pen)
            c.drawPath(lakes, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = water }); pen.strokeWidth = 0.8f * dp; pen.alpha = 120; c.drawPath(lakes, pen)
            pen.strokeWidth = 1.1f * dp; pen.alpha = 210; c.drawPath(land, pen)
            return AtlasSea(map.asImageBitmap().also { it.prepareToDraw() }, left, top, wide, high, fine)
        }
        private val SHORE = listOf(26f to 16, 16f to 22, 8f to 30)
    }
}

@Composable
internal fun rememberAtlas(): AtlasKept? {
    val c = LocalContext.current
    val k by produceState(AtlasStore.kept) { value = AtlasStore.get(c) }
    return k
}
