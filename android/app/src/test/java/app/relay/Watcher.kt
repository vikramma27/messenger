package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Rect
import android.graphics.RectF
import java.util.IdentityHashMap

/**
 * A canvas that watches what the drawing of the great moments gives to it in one frame. The graphics chip of a phone works out anew whatever shape is new to it: letters with
 * thousands of corners and long dashed lines, given in each frame, stopped a whole phone at the end of a game (26 December), and no picture of a test could show it. So the
 * commands themselves are looked at: no outline of letters, no joined shapes, no dashed line, no layer as large as the stage, and no picture that was not there a frame before.
 */
internal class Watcher(wide: Int, high: Int) : Canvas(Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)) {
    private val whole = wide.toLong() * high
    /** What costs too much, each with the file and the line it comes from. */
    val heavy = LinkedHashSet<String>()
    /** The pictures drawn, and where they come from. */
    val pictures = IdentityHashMap<Bitmap, String>()

    private fun from(): String? {
        val all = Throwable().stackTrace; val i = all.indexOfFirst { it.className.startsWith("app.relay.") && !it.className.startsWith("app.relay.Watcher") }
        return all.getOrNull(i)?.takeIf { it.fileName in FILES }?.let { "${it.fileName}:${it.lineNumber}" }
    }
    private fun dashed(paint: Paint) = paint.pathEffect != null

    override fun drawPath(path: Path, paint: Paint) {
        super.drawPath(path, paint); if (path.isEmpty) return
        val who = from() ?: return
        val corners = path.approximate(0.5f).size / 3; val m = PathMeasure(path, false); var long = 0f; do long += m.length while (m.nextContour())
        if (dashed(paint)) heavy += "$who a dashed path, ${long.toInt()} points long" else if (corners > CORNERS) heavy += "$who a shape of $corners corners"
    }
    override fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) { super.drawLine(x0, y0, x1, y1, paint); if (dashed(paint)) from()?.let { heavy += "$it a dashed line" } }
    override fun saveLayer(bounds: RectF?, paint: Paint?): Int { layer(bounds?.width(), bounds?.height()); return super.saveLayer(bounds, paint) }
    override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int { layer(right - left, bottom - top); return super.saveLayer(left, top, right, bottom, paint) }
    @Deprecated("old") override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?, flags: Int): Int { layer(right - left, bottom - top); @Suppress("DEPRECATION") return super.saveLayer(left, top, right, bottom, paint, flags) }
    private fun layer(w: Float?, h: Float?) {
        // A layer of the toolkit itself is kept by the phone as a layer; only one that my drawing opens is worked out in each frame.
        val near = Throwable().stackTrace.takeWhile { !it.className.startsWith("app.relay.") || it.className.startsWith("app.relay.Watcher") }; if (near.any { "Layer" in it.className && "Canvas" !in it.className }) return
        val who = from() ?: return; if (w == null || h == null || w * h > whole / 3) heavy += "$who a layer of ${w?.toInt()} by ${h?.toInt()}"
    }
    private fun seen(b: Bitmap) { from()?.let { pictures[b] = it } }
    override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) { super.drawBitmap(bitmap, left, top, paint); seen(bitmap) }
    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) { super.drawBitmap(bitmap, src, dst, paint); seen(bitmap) }
    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) { super.drawBitmap(bitmap, src, dst, paint); seen(bitmap) }

    companion object {
        /** The drawing of the great moments. */
        val FILES = setOf("Burn.kt", "Cut.kt", "EndShow.kt", "EndStage.kt", "ScorePlate.kt", "TurnClock.kt", "TableRoom.kt")
        const val CORNERS = 60
    }
}
