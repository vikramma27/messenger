package app.relay.record

/** A place in the picture, in points from its upper left corner. */
data class Spot(val x: Int, val y: Int, val w: Int, val h: Int)

/** Who stands where in the picture of a recording. Nothing here knows of Android, so that every shape can be tried in a test. */
object Layout {
    /** The places of [n] people, the one shown large first. [plain]: nobody films, then all are of one size. */
    fun plan(w: Int, h: Int, n: Int, plain: Boolean): List<Spot> {
        if (n <= 0) return emptyList()
        if (n == 1) return listOf(Spot(0, 0, w, h))
        if (plain) return grid(w, h, n)
        if (n == 2) { // the other one large, this person small in the lower corner
            val a = minOf(w, h) * 28 / 100 / 2 * 2; val edge = minOf(w, h) / 40; val (sw, sh) = if (h >= w) a to a * 4 / 3 else a * 4 / 3 to a
            return listOf(Spot(0, 0, w, h), Spot(w - sw - edge, h - sh - edge, sw, sh))
        }
        val m = n - 1
        return if (h >= w) { val s = minOf(h / 5, w / minOf(m, 4) * 4 / 3); val rows = (m + 3) / 4; val each = if (rows == 1) s else s * 3 / 4; listOf(Spot(0, 0, w, h - each * rows)) + (0 until m).map { i -> cell(i, m, 4, w).let { (x, cw) -> Spot(x, h - each * (rows - i / 4), cw, each) } } }
        else { val s = minOf(w / 4, h / minOf(m, 4) * 4 / 3); val rows = (m + 3) / 4; val each = if (rows == 1) s else s * 3 / 4; listOf(Spot(0, 0, w - each * rows, h)) + (0 until m).map { i -> cell(i, m, 4, h).let { (y, ch) -> Spot(w - each * (rows - i / 4), y, each, ch) } } }
    }
    private fun cell(i: Int, n: Int, per: Int, long: Int): Pair<Int, Int> { val row = i / per; val here = minOf(per, n - row * per); val k = i - row * per; val a = long * k / here; return a to long * (k + 1) / here - a }

    private fun grid(w: Int, h: Int, n: Int): List<Spot> {
        val short = if (n <= 3) 1 else 2; val long = (n + short - 1) / short
        return (0 until n).map { i -> val line = i / short; val here = minOf(short, n - line * short); val k = i % short
            if (h >= w) Spot(w * k / here, h * line / long, w / here, h * (line + 1) / long - h * line / long) else Spot(w * line / long, h * k / here, w * (line + 1) / long - w * line / long, h / here) }
    }

    /** The part of a place that a picture fills without losing anything of it. */
    fun fit(s: Spot, w: Int, h: Int): Spot { if (w <= 0 || h <= 0) return s; val k = minOf(s.w.toFloat() / w, s.h.toFloat() / h); val a = (w * k).toInt().coerceIn(1, s.w); val b = (h * k).toInt().coerceIn(1, s.h); return Spot(s.x + (s.w - a) / 2, s.y + (s.h - b) / 2, a, b) }

    /** No camera of a phone films longer than 16 to 9: what is longer is a shared screen. */
    fun screen(w: Int, h: Int) = w > 0 && h > 0 && maxOf(w, h).toFloat() / minOf(w, h) > 1.85f

    /** How many pictures a second. A warm phone and a phone that saves battery get fewer, before anything else is given up. [heat]: Android's own steps, 2 is noticeable. */
    fun frames(heat: Int, saver: Boolean) = when { heat >= 4 -> 2; heat == 3 -> 6; heat == 2 || saver -> 12; else -> 24 }
}

/** Decides who is shown large. A shared screen always is; else whoever speaks, but nobody for less than two seconds, so that the picture does not jump at a cough. */
class Lead {
    private var who: String? = null
    private var since = Long.MIN_VALUE / 2
    /** [others]: all but this person. [ms]: the time of the recording. */
    fun next(others: List<String>, speaking: Set<String>, screens: Set<String>, ms: Long): String? {
        val screen = others.firstOrNull { it in screens }
        val now = when { screen != null -> screen; who == null || who !in others -> others.firstOrNull { it in speaking } ?: others.firstOrNull(); who !in speaking && ms - since >= 2_000 -> others.firstOrNull { it in speaking } ?: who; else -> who }
        if (now != who) { who = now; since = ms }
        return now
    }
}
