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
 * commands themselves are looked at, and none is carried out (a canvas in memory cannot paint the cloth of the stage): no outline of letters, no joined shapes, no dashed line, no layer as large as the stage, and no picture that was not there a frame before.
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
        if (path.isEmpty) return
        val who = from() ?: return
        val corners = path.approximate(0.5f).size / 3; val m = PathMeasure(path, false); var long = 0f; do long += m.length while (m.nextContour())
        if (dashed(paint)) heavy += "$who a dashed path, ${long.toInt()} points long" else if (corners > CORNERS) heavy += "$who a shape of $corners corners"
    }
    override fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) { if (dashed(paint)) from()?.let { heavy += "$it a dashed line" } }
    override fun saveLayer(bounds: RectF?, paint: Paint?): Int { layer(bounds?.width(), bounds?.height()); return super.saveLayer(bounds, paint) }
    override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int { layer(right - left, bottom - top); return super.saveLayer(left, top, right, bottom, paint) }
    @Deprecated("old") override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?, flags: Int): Int { layer(right - left, bottom - top); @Suppress("DEPRECATION") return super.saveLayer(left, top, right, bottom, paint, flags) }
    private fun layer(w: Float?, h: Float?) {
        // A layer of the toolkit itself is kept by the phone as a layer; only one that my drawing opens is worked out in each frame.
        val near = Throwable().stackTrace.takeWhile { !it.className.startsWith("app.relay.") || it.className.startsWith("app.relay.Watcher") }; if (near.any { "Layer" in it.className && "Canvas" !in it.className }) return
        val who = from() ?: return; if (w == null || h == null || w * h > whole / 3) heavy += "$who a layer of ${w?.toInt()} by ${h?.toInt()}"
    }
    /** Whose picture it is: not the place that lays every [app.relay.games.Swatch], but the one that asked for it. */
    private fun seen(b: Bitmap) {
        val mine = Throwable().stackTrace.filter { it.className.startsWith("app.relay.") && it.fileName in FILES }; val who = mine.firstOrNull { it.fileName != "Cut.kt" } ?: mine.firstOrNull() ?: return
        pictures[b] = "${who.fileName}:${who.lineNumber}"
    }
    override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) { seen(bitmap) }
    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) { seen(bitmap) }
    override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: RectF, paint: Paint?) { seen(bitmap) }

    override fun drawPaint(paint: Paint) {}
    override fun drawRect(rect: RectF, paint: Paint) {}
    override fun drawRect(r: Rect, paint: Paint) {}
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {}
    override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {}
    override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) {}
    override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {}
    override fun drawOval(oval: RectF, paint: Paint) {}
    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {}
    override fun drawArc(oval: RectF, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) {}
    override fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) {}

    companion object {
        /** The drawing of the great moments. */
        val FILES = setOf("Burn.kt", "Cut.kt", "EndShow.kt", "EndStage.kt", "ScorePlate.kt", "TurnClock.kt", "TableRoom.kt", "ReelDraw.kt", "ReelPage.kt", "Reels.kt", "RecordSign.kt")
        const val CORNERS = 60

        private fun made(now: Watcher, before: Watcher) = now.pictures.filter { (p, _) -> p.width * p.height > 400 && p !in before.pictures }
        /**
         * The places that make pictures again and again. [once] and [again] are the same moment drawn twice: the second time everything has been sewn. [frames] follow each other: a figure
         * that is counted past is sewn when it is first seen, also in two frames running, but a place with a new picture in every single one of them makes it for the frame.
         */
        fun madeAnew(once: Watcher, again: Watcher, frames: List<Watcher>): Set<String> =
            made(again, once).map { (p, who) -> "$who a new picture of ${p.width} by ${p.height} for the same moment" }.toSet() +
                frames.zipWithNext { a, b -> made(b, a).values.toSet() }.reduce { a, b -> a intersect b }.map { "$it a new picture in each frame" }
    }
}
