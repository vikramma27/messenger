package app.relay.games

import kotlin.math.floor
import kotlin.math.sqrt

// The board of Rosewood in motion: the same steps as the service's cloud/src/games/carromsim.ts, line for line, so that both
// come to the same end bit for bit. The service is the referee; here a shot is only worked out again to be shown, and what
// stands at its end is always what the service said. Nothing but + - * / and the square root on 64-bit numbers: no sine, no
// random number, no clock. Whoever changes a number or the order of two lines changes both files (RosewoodSimTest compares
// them by the shots of cloud/test/carrom-shots.json).
//
// Lengths are hundredths of a millimetre from the middle of the board, x to the right and y down as the first seat sees it.
// Discs 0 to 18 are the coins (0 the queen), 19 is the striker.

internal const val ROSE_COINS = 19
internal const val STRIKER = 19
private const val DISCS = 20
/** Half the board: 740 mm from cushion to cushion. */
internal const val HALF = 37000.0
internal const val COIN = 1590.0 // radius: 31.8 mm across
internal const val DISC = 2065.0 // radius of the striker: 41.3 mm across
internal const val POCKET = 2225.0 // radius: 44.5 mm across
/** The middle of a pocket: it touches both cushions of its corner. */
internal const val HOLE = HALF - POCKET
private const val IN_COIN = 1768.3
private const val IN_DISC = 1524.1

/** Steps a second, a power of two so that a step is an exact number. */
internal const val RATE = 512
private const val DT = 1.0 / 512
private const val MOST_STEPS = 6144
private const val DRAG = 0.65
private const val RUB = 36000.0
private const val BOUNCE = 0.94
private const val CUSHION = 0.78
private const val ALONG = 0.97
private const val COIN_SHARE = 1 / 5.5
private const val DISC_SHARE = 1.0 / 15
private const val SLOWEST = 34000.0
private const val FASTER = 2360.0

/** One shot: where the coins lie ([xy], x and y one after the other), which are on the board, and what the hand did. */
internal class RoseShot(val xy: IntArray, val on: BooleanArray, val x: Int, val y: Int, val dx: Int, val dy: Int, val power: Int, val powder: Boolean)

/** How it ended: whole numbers, as the service has them. [fell] in the order in which they fell (19 is the striker). */
internal class RoseEnd(val xy: IntArray, val on: BooleanArray, val fell: List<Int>, val first: Int, val steps: Int)

/** What the eyes and ears need of a shot: every disc's place 128 times a second, when each fell, and each hit with its strength. */
internal class RoseTrack {
    var samples = FloatArray(0)
        private set
    var count = 0
        private set
    /** The step at which a disc fell, or -1. */
    val fellAt = IntArray(DISCS) { -1 }
    val hits = ArrayList<Hit>()

    /** [hard]: how fast the two met, in hundredths of a millimetre a second. [wall]: against a cushion. */
    class Hit(val step: Int, val hard: Float, val wall: Boolean)

    internal fun keep(x: DoubleArray, y: DoubleArray) {
        val at = count * DISCS * 2
        if (samples.size < at + DISCS * 2) samples = samples.copyOf(maxOf(at + DISCS * 2, samples.size * 2, DISCS * 2 * 160))
        for (i in 0 until DISCS) { samples[at + 2 * i] = x[i].toFloat(); samples[at + 2 * i + 1] = y[i].toFloat() }
        count++
    }

    /** Where disc [i] is at [step] (between two samples it goes straight). */
    fun x(i: Int, step: Float) = place(2 * i, step)
    fun y(i: Int, step: Float) = place(2 * i + 1, step)
    private fun place(k: Int, step: Float): Float {
        if (count == 0) return 0f
        val s = (step / EVERY).coerceIn(0f, (count - 1).toFloat())
        val a = s.toInt()
        val b = minOf(a + 1, count - 1)
        val p = samples[a * DISCS * 2 + k]
        return p + (samples[b * DISCS * 2 + k] - p) * (s - a)
    }

    companion object { const val EVERY = 4 }
}

internal object RosewoodSim {
    /** Plays one shot to its end. [track] remembers what is to be seen; [watch] is called after every step (tests). */
    fun play(s: RoseShot, track: RoseTrack? = null, watch: ((DoubleArray, DoubleArray) -> Unit)? = null): RoseEnd {
        val x = DoubleArray(DISCS)
        val y = DoubleArray(DISCS)
        val vx = DoubleArray(DISCS)
        val vy = DoubleArray(DISCS)
        val on = BooleanArray(DISCS)
        val moves = BooleanArray(DISCS)
        val live = IntArray(DISCS)
        var n = 0
        for (i in 0 until ROSE_COINS) {
            if (!s.on[i]) continue
            x[i] = s.xy[2 * i].toDouble()
            y[i] = s.xy[2 * i + 1].toDouble()
            on[i] = true
            live[n++] = i
        }
        x[STRIKER] = s.x.toDouble()
        y[STRIKER] = s.y.toDouble()
        on[STRIKER] = true
        live[n++] = STRIKER
        val ax0 = s.dx.toDouble()
        val ay0 = s.dy.toDouble()
        val speed = (SLOWEST + FASTER * s.power) / sqrt(ax0 * ax0 + ay0 * ay0)
        vx[STRIKER] = ax0 * speed
        vy[STRIKER] = ay0 * speed
        moves[STRIKER] = true
        val keep = 1 - (if (s.powder) DRAG / 3 else DRAG) * DT
        val rub = (if (s.powder) RUB / 3 else RUB) * DT
        val fell = ArrayList<Int>()
        var first = -1
        var steps = 0
        var moving = 1
        track?.keep(x, y)
        while (moving > 0 && steps < MOST_STEPS) {
            steps++
            // Everything that moves goes on for one step, and comes back off the cushions.
            for (a in 0 until n) {
                val i = live[a]
                if (!moves[i]) continue
                val lim = if (i == STRIKER) HALF - DISC else HALF - COIN
                var px = x[i] + vx[i] * DT
                var py = y[i] + vy[i] * DT
                if (px > lim || px < -lim) {
                    track?.hits?.add(RoseTrack.Hit(steps, kotlin.math.abs(vx[i]).toFloat(), true))
                    px = (if (px > lim) 2 * lim else -2 * lim) - px
                    vx[i] = -vx[i] * CUSHION
                    vy[i] = vy[i] * ALONG
                }
                if (py > lim || py < -lim) {
                    track?.hits?.add(RoseTrack.Hit(steps, kotlin.math.abs(vy[i]).toFloat(), true))
                    py = (if (py > lim) 2 * lim else -2 * lim) - py
                    vy[i] = -vy[i] * CUSHION
                    vx[i] = vx[i] * ALONG
                }
                x[i] = px
                y[i] = py
            }
            // Hits: each pair of which at least one moves.
            for (a in 0 until n) {
                val i = live[a]
                for (b in a + 1 until n) {
                    val j = live[b]
                    if (!moves[i] && !moves[j]) continue
                    val reach = if (j == STRIKER) COIN + DISC else COIN + COIN
                    val dx = x[j] - x[i]
                    if (dx >= reach || dx <= -reach) continue
                    val dy = y[j] - y[i]
                    if (dy >= reach || dy <= -reach) continue
                    val far = dx * dx + dy * dy
                    val over = reach * reach - far
                    if (over <= 0) continue
                    val mi = COIN_SHARE // the striker is always the later of the two
                    val mj = if (j == STRIKER) DISC_SHARE else COIN_SHARE
                    val wx = vx[j] - vx[i]
                    val wy = vy[j] - vy[i]
                    val near = dx * wx + dy * wy
                    if (near < 0) {
                        // They meet: back to the moment they touched, the blow, and on again for the rest of the step.
                        val w = wx * wx + wy * wy
                        var t = (near + sqrt(near * near + w * over)) / w
                        if (t > DT) t = DT
                        val nx = dx - wx * t
                        val ny = dy - wy * t
                        val d2 = nx * nx + ny * ny
                        val blow = (-(1 + BOUNCE) * (wx * nx + wy * ny)) / (d2 * (mi + mj))
                        if (blow > 0) {
                            track?.hits?.add(RoseTrack.Hit(steps, (-(wx * nx + wy * ny) / sqrt(d2)).toFloat(), false))
                            val ix = blow * mi * nx
                            val iy = blow * mi * ny
                            val jx = blow * mj * nx
                            val jy = blow * mj * ny
                            vx[i] = vx[i] - ix
                            vy[i] = vy[i] - iy
                            vx[j] = vx[j] + jx
                            vy[j] = vy[j] + jy
                            x[i] = x[i] - ix * t
                            y[i] = y[i] - iy * t
                            x[j] = x[j] + jx * t
                            y[j] = y[j] + jy * t
                            moves[i] = true
                            moves[j] = true
                            if (j == STRIKER && first < 0) first = i
                        }
                    } else {
                        // Still in each other, but parting: only moved apart, each by its share.
                        val d = sqrt(far)
                        val push = (reach - d) / (if (d > 0) d else 1.0)
                        val ux = if (d > 0) dx else 1.0
                        val uy = dy
                        val si = mi / (mi + mj)
                        x[i] = x[i] - ux * push * si
                        y[i] = y[i] - uy * push * si
                        x[j] = x[j] + ux * push * (1 - si)
                        y[j] = y[j] + uy * push * (1 - si)
                    }
                }
            }
            // Pockets, then the board takes some of the speed.
            moving = 0
            var a = 0
            while (a < n) {
                val i = live[a]
                if (!moves[i]) { a++; continue }
                if (falls(x[i], y[i], if (i == STRIKER) IN_DISC else IN_COIN)) {
                    on[i] = false
                    moves[i] = false
                    fell += i
                    track?.let { it.fellAt[i] = steps }
                    n = without(live, n, a)
                    continue
                }
                val ax = vx[i] * keep
                val ay = vy[i] * keep
                val v = sqrt(ax * ax + ay * ay)
                if (v <= rub) {
                    vx[i] = 0.0
                    vy[i] = 0.0
                    moves[i] = false
                } else {
                    val k = (v - rub) / v
                    vx[i] = ax * k
                    vy[i] = ay * k
                    moving++
                }
                a++
            }
            watch?.invoke(x, y)
            if (track != null && (steps % RoseTrack.EVERY == 0 || moving == 0)) track.keep(x, y)
        }
        // The striker is taken off the board; the coins that a blow left a hair's breadth in each other are moved apart.
        for (k in 0 until n) if (live[k] == STRIKER) { n = without(live, n, k); break }
        rest(live, n, x, y)
        var a = 0
        while (a < n) {
            val i = live[a]
            if (falls(x[i], y[i], IN_COIN)) {
                on[i] = false
                fell += i
                track?.let { it.fellAt[i] = steps }
                n = without(live, n, a)
            } else a++
        }
        val xy = IntArray(2 * ROSE_COINS)
        val left = BooleanArray(ROSE_COINS)
        for (k in 0 until n) {
            val i = live[k]
            xy[2 * i] = floor(x[i] + 0.5).toInt()
            xy[2 * i + 1] = floor(y[i] + 0.5).toInt()
            left[i] = true
        }
        return RoseEnd(xy, left, fell, first, steps)
    }

    /** The list without its entry [at]; how many are left. */
    private fun without(live: IntArray, n: Int, at: Int): Int { for (k in at until n - 1) live[k] = live[k + 1]; return n - 1 }

    private fun falls(x: Double, y: Double, near: Double): Boolean {
        val px = (if (x < 0) -x else x) - HOLE
        val py = (if (y < 0) -y else y) - HOLE
        return px * px + py * py <= near * near
    }

    /** Up to forty times over all pairs: whoever still lies in another is moved out of it, half each, and stays on the board. */
    private fun rest(live: IntArray, n: Int, x: DoubleArray, y: DoubleArray) {
        val reach = COIN + COIN
        val lim = HALF - COIN
        repeat(40) {
            var calm = true
            for (a in 0 until n) {
                val i = live[a]
                for (b in a + 1 until n) {
                    val j = live[b]
                    val dx = x[j] - x[i]
                    val dy = y[j] - y[i]
                    val far = dx * dx + dy * dy
                    if (far >= reach * reach - 3000) continue // half a hundredth of a millimetre
                    calm = false
                    val d = sqrt(far)
                    val push = (reach - d) / (2 * (if (d > 0) d else 1.0))
                    val ux = if (d > 0) dx else 1.0
                    x[i] = inside(x[i] - ux * push, lim)
                    y[i] = inside(y[i] - dy * push, lim)
                    x[j] = inside(x[j] + ux * push, lim)
                    y[j] = inside(y[j] + dy * push, lim)
                }
            }
            if (calm) return
        }
    }

    private fun inside(v: Double, lim: Double) = if (v > lim) lim else if (v < -lim) -lim else v
}

// ---- the sides of the board, as the service has them (carrom.ts): 0 bottom, 1 left, 2 top, 3 right

/** The base line: how far from the middle it runs, and how far the striker may stand to each side of its middle. */
internal const val BASE = 25260
internal const val LINE_REACH = 21900
/** Only forwards: at most this many to the side for one ahead. */
internal const val WIDEST = 3
internal const val LONGEST = 10000

/** Two people sit across from each other. */
internal fun sideOf(seat: Int, seats: Int) = if (seats == 2) seat * 2 else seat.coerceIn(0, 3)
/** A place or a direction as somebody at this side sees it ([right], [ahead]), on the board as the first seat sees it (y down). */
internal fun boardX(side: Int, right: Float, ahead: Float) = when (side) { 0 -> right; 1 -> ahead; 2 -> -right; else -> -ahead }
internal fun boardY(side: Int, right: Float, ahead: Float) = when (side) { 0 -> -ahead; 1 -> right; 2 -> ahead; else -> -right }
/** The other way round: what lies at x, y as somebody at this side sees it. */
internal fun rightOf(side: Int, x: Float, y: Float) = when (side) { 0 -> x; 1 -> y; 2 -> -x; else -> -y }
internal fun aheadOf(side: Int, x: Float, y: Float) = when (side) { 0 -> -y; 1 -> x; 2 -> y; else -> -x }
