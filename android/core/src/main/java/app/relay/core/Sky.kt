package app.relay.core

import kotlin.math.abs
import kotlin.math.sqrt

/** What a body is. The numbers travel in [SkyText]: they never change their meaning. */
object SkyKind {
    const val STAR = 0; const val PLANET = 1; const val MOON = 2; const val COMET = 3; const val HOLE = 4
    val ALL = STAR..HOLE
    /** The lightest and the heaviest that can be thrown, and what is offered first. A mass is written as the pull it has: its speed on a round path is the root of mass by distance. */
    val LEAST = doubleArrayOf(1e6, 2e3, 40.0, 2.0, 5e6)
    val MOST = doubleArrayOf(9e6, 3e5, 1.8e3, 38.0, 4e7)
    val USUAL = doubleArrayOf(4e6, 1e4, 300.0, 20.0, 1.5e7)
    /** From here on a planet shines, and from there on a star falls in on itself. */
    const val SHINES = 8e5; const val FALLS = 2.4e7

    /** A cube root made of the four plain sums only: every phone comes to the same bits. */
    private fun root3(v: Double): Double { var g = 1.0; while (g * g * g < v) g *= 2; for (i in 0 until 40) g = (2 * g + v / (g * g)) / 3; return g }
    private val SIZE = doubleArrayOf(26 / root3(4e6), 9 / root3(4e4), 4 / root3(500.0), 2.6 / root3(20.0), 15 / root3(2e7))
    fun radius(kind: Int, mass: Double) = SIZE[kind] * root3(mass)
}

/**
 * A sky: bodies that pull at each other, and dust that is only pulled. It moves in fixed steps with nothing but + - * / and the square root on 64-bit
 * numbers, no clock and no random number, so the same sky goes the same way on every phone, bit for bit. A step is kick, drift, kick (leapfrog):
 * such steps keep the energy in bounds however long it runs. Nothing is made anew while it runs.
 *
 * Whoever changes a number or the order of two lines gives every sky that was sent another future: then [SkyText.VERSION] goes up.
 */
class Sky {
    var n = 0; private set
    val x = DoubleArray(MOST); val y = DoubleArray(MOST); val vx = DoubleArray(MOST); val vy = DoubleArray(MOST)
    private val ax = DoubleArray(MOST); private val ay = DoubleArray(MOST)
    val mass = DoubleArray(MOST); val radius = DoubleArray(MOST)
    val kind = IntArray(MOST); val dye = IntArray(MOST); val id = IntArray(MOST)
    /** Steps for which a piece does not touch another piece: they fly apart first. */
    val fresh = IntArray(MOST)
    private var next = 1
    var steps = 0L; private set

    var dust = 0; private set
    val dx = DoubleArray(DUST); val dy = DoubleArray(DUST); val du = DoubleArray(DUST); val dv = DoubleArray(DUST); val dustDye = IntArray(DUST)
    private val da = DoubleArray(DUST); private val db = DoubleArray(DUST)

    /** The heaviest bodies, at most [PULLS] of them, in the order of their places: these alone pull at the dust. */
    private val heavy = IntArray(PULLS); private var heavies = 0; private var stale = true

    // What happened, in a ring: the event number e stands at e % EVENTS. Whoever reads keeps a count of their own.
    var events = 0; private set
    val what = IntArray(EVENTS); val one = IntArray(EVENTS); val other = IntArray(EVENTS); val eventX = DoubleArray(EVENTS); val eventY = DoubleArray(EVENTS); val eventMass = DoubleArray(EVENTS); val eventDye = IntArray(EVENTS)
    private fun tell(w: Int, a: Int, b: Int, px: Double, py: Double, m: Double, d: Int) { val e = events % EVENTS; what[e] = w; one[e] = a; other[e] = b; eventX[e] = px; eventY[e] = py; eventMass[e] = m; eventDye[e] = d; events++ }

    fun at(who: Int): Int { for (i in 0 until n) if (id[i] == who) return i; return -1 }
    val full get() = n >= MOST

    /** Puts a body in and gives its number, or 0 where there is no more room or a value is nonsense. Values are rounded as they travel. */
    fun add(k: Int, m: Double, px: Double, py: Double, u: Double, v: Double, d: Int, new: Int = 0): Int {
        if (n >= MOST || k !in SkyKind.ALL || !(m > 0 && m <= HEAVIEST) || !(abs(px) < FAR && abs(py) < FAR) || !(abs(u) <= FASTEST && abs(v) <= FASTEST)) return 0
        val i = n++
        kind[i] = k; mass[i] = m.toFloat().toDouble(); x[i] = px.toFloat().toDouble(); y[i] = py.toFloat().toDouble(); vx[i] = u.toFloat().toDouble(); vy[i] = v.toFloat().toDouble()
        radius[i] = SkyKind.radius(k, mass[i]); dye[i] = Math.floorMod(d, DYES); id[i] = next++; fresh[i] = new
        changed(); return id[i]
    }
    fun grain(px: Double, py: Double, u: Double, v: Double, d: Int): Boolean {
        if (dust >= DUST || !(abs(px) < FAR && abs(py) < FAR) || !(abs(u) <= FASTEST && abs(v) <= FASTEST)) return false
        val g = dust++; dx[g] = px.toFloat().toDouble(); dy[g] = py.toFloat().toDouble(); du[g] = u.toFloat().toDouble(); dv[g] = v.toFloat().toDouble(); dustDye[g] = Math.floorMod(d, DYES)
        stale = true; return true
    }
    fun take(who: Int) { val i = at(who); if (i >= 0) { drop(i); changed() } }
    fun paint(who: Int, d: Int) { val i = at(who); if (i >= 0) dye[i] = Math.floorMod(d, DYES) }
    fun clear() { n = 0; dust = 0; steps = 0; stale = true }

    /** Makes [to] the same as this one. */
    fun into(to: Sky) {
        to.n = n; to.next = next; to.steps = steps; to.dust = dust; to.events = events; to.stale = true
        fun d(a: DoubleArray, b: DoubleArray, k: Int) = System.arraycopy(a, 0, b, 0, k)
        fun i(a: IntArray, b: IntArray, k: Int) = System.arraycopy(a, 0, b, 0, k)
        d(x, to.x, n); d(y, to.y, n); d(vx, to.vx, n); d(vy, to.vy, n); d(ax, to.ax, n); d(ay, to.ay, n); d(mass, to.mass, n); d(radius, to.radius, n)
        i(kind, to.kind, n); i(dye, to.dye, n); i(id, to.id, n); i(fresh, to.fresh, n)
        d(dx, to.dx, dust); d(dy, to.dy, dust); d(du, to.du, dust); d(dv, to.dv, dust); i(dustDye, to.dustDye, dust)
    }
    /** For looking ahead: the same without its dust, which pulls at nothing. */
    fun ahead(to: Sky) { val d = dust; dust = 0; into(to); dust = d }

    private fun changed() { stale = true; pull() }

    private fun pull() {
        for (i in 0 until n) { ax[i] = 0.0; ay[i] = 0.0 }
        for (i in 0 until n) for (j in i + 1 until n) {
            val px = x[j] - x[i]; val py = y[j] - y[i]; val q = px * px + py * py + SOFT; val w = 1 / (q * sqrt(q)); val a = mass[j] * w; val b = mass[i] * w
            ax[i] += px * a; ay[i] += py * a; ax[j] -= px * b; ay[j] -= py * b
        }
    }

    private fun weigh() {
        heavies = 0
        for (i in 0 until n) {
            var k = heavies
            if (k == PULLS) { if (mass[i] <= mass[heavy[k - 1]]) continue; k-- } else heavies++
            while (k > 0 && mass[heavy[k - 1]] < mass[i]) { heavy[k] = heavy[k - 1]; k-- }
            heavy[k] = i
        }
        for (a in 1 until heavies) { val v = heavy[a]; var k = a; while (k > 0 && heavy[k - 1] > v) { heavy[k] = heavy[k - 1]; k-- }; heavy[k] = v }
    }
    private fun pullDust() {
        for (g in 0 until dust) {
            var a = 0.0; var b = 0.0
            for (h in 0 until heavies) { val i = heavy[h]; val px = x[i] - dx[g]; val py = y[i] - dy[g]; val q = px * px + py * py + SOFT; val w = mass[i] / (q * sqrt(q)); a += px * w; b += py * w }
            da[g] = a; db[g] = b
        }
    }

    /** One step of [STEP] seconds. */
    fun step() {
        val h = STEP / 2
        if (dust > 0) {
            if (stale) { weigh(); pullDust(); stale = false }
            for (g in 0 until dust) { du[g] += da[g] * h; dv[g] += db[g] * h; dx[g] += du[g] * STEP; dy[g] += dv[g] * STEP }
        }
        for (i in 0 until n) { vx[i] += ax[i] * h; vy[i] += ay[i] * h; x[i] += vx[i] * STEP; y[i] += vy[i] * STEP; if (fresh[i] > 0) fresh[i]-- }
        pull()
        for (i in 0 until n) { vx[i] += ax[i] * h; vy[i] += ay[i] * h }
        if (dust > 0) { pullDust(); for (g in 0 until dust) { du[g] += da[g] * h; dv[g] += db[g] * h } }
        steps++
        meet(); edge()
        if (dust > 0) sweep()
    }

    private fun meet() {
        var any = false; var i = 0
        while (i < n) {
            var j = i + 1
            while (j < n) {
                val px = x[j] - x[i]; val py = y[j] - y[i]; val s = radius[i] + radius[j]
                if (px * px + py * py < s * s && !(fresh[i] > 0 && fresh[j] > 0)) { hit(i, j); any = true; j = i + 1 } else j++
            }
            i++
        }
        if (any) changed()
    }

    private fun drop(i: Int) {
        n--
        for (j in i until n) { x[j] = x[j + 1]; y[j] = y[j + 1]; vx[j] = vx[j + 1]; vy[j] = vy[j + 1]; ax[j] = ax[j + 1]; ay[j] = ay[j + 1]; mass[j] = mass[j + 1]; radius[j] = radius[j + 1]; kind[j] = kind[j + 1]; dye[j] = dye[j + 1]; id[j] = id[j + 1]; fresh[j] = fresh[j + 1] }
        stale = true
    }

    private fun breaks(k: Int) = k == SkyKind.PLANET || k == SkyKind.MOON

    /** Two touch. They become one, or, where two planets or moons meet much faster than they would by falling, they break. Mass and momentum stay. */
    private fun hit(i: Int, j: Int) {
        val h = if (mass[j] > mass[i]) j else i; val l = if (h == i) j else i; val m = mass[i] + mass[j]
        val ux = vx[l] - vx[h]; val uy = vy[l] - vy[h]; val fast = ux * ux + uy * uy; val fall = 2 * m / (radius[i] + radius[j])
        val cx = (x[i] * mass[i] + x[j] * mass[j]) / m; val cy = (y[i] * mass[i] + y[j] * mass[j]) / m; val cu = (vx[i] * mass[i] + vx[j] * mass[j]) / m; val cv = (vy[i] * mass[i] + vy[j] * mass[j]) / m
        val k = if (fast > 4 * fall) 6 else 4; val piece = m * 0.45 / k
        if (breaks(kind[i]) && breaks(kind[j]) && mass[l] > 0.08 * mass[h] && fast > 1.6 * fall && fresh[i] == 0 && fresh[j] == 0 && piece >= 20 && n - 1 + k <= MOST) {
            tell(BREAK, id[h], id[l], cx, cy, m, dye[l])
            val out = sqrt(0.5 * (mass[h] * mass[l] / (m * m)) / 0.45 * fast); val s = sqrt(fast); var ex = ux / s; var ey = uy / s
            val c = if (k == 6) 0.5 else 0.0; val t = if (k == 6) 0.8660254037844386 else 1.0
            put(h, kind[h], m * 0.55, cx, cy, cu, cv); fresh[h] = FRESH
            val small = SkyKind.radius(SkyKind.MOON, piece); val far = (radius[h] + small) * 1.2 + 2; val a = dye[l]; val b = dye[h]
            drop(l)
            for (q in 0 until k) {
                val p = n++; put(p, SkyKind.MOON, piece, cx + ex * far, cy + ey * far, cu + ex * out, cv + ey * out); ax[p] = 0.0; ay[p] = 0.0
                dye[p] = if (q % 2 == 1) b else a; id[p] = next++; fresh[p] = FRESH
                val turned = ex * c - ey * t; ey = ex * t + ey * c; ex = turned
            }
        } else {
            tell(MERGE, id[h], id[l], cx, cy, mass[l], dye[l])
            var k2 = kind[h]
            if (kind[l] == SkyKind.HOLE) k2 = SkyKind.HOLE else if (kind[l] == SkyKind.STAR && k2 != SkyKind.HOLE) k2 = SkyKind.STAR
            if (k2 != SkyKind.STAR && k2 != SkyKind.HOLE) { if (m >= SkyKind.SHINES) k2 = SkyKind.STAR else if (k2 != SkyKind.PLANET && m >= 4000) k2 = SkyKind.PLANET } else if (k2 == SkyKind.STAR && m >= SkyKind.FALLS) k2 = SkyKind.HOLE
            if (k2 != kind[h] && (k2 == SkyKind.STAR || k2 == SkyKind.HOLE)) tell(TURNS, id[h], k2, cx, cy, m, dye[h])
            put(h, k2, m, cx, cy, cu, cv); drop(l)
        }
    }
    private fun put(i: Int, k: Int, m: Double, px: Double, py: Double, u: Double, v: Double) { kind[i] = k; mass[i] = m; radius[i] = SkyKind.radius(k, m); x[i] = px; y[i] = py; vx[i] = u; vy[i] = v }

    /** What has gone too far is let go, and so is what is no number any more. */
    private fun edge() {
        var any = false
        for (i in n - 1 downTo 0) if (!(abs(x[i]) < FAR && abs(y[i]) < FAR && abs(vx[i]) < TOO_FAST && abs(vy[i]) < TOO_FAST)) { tell(GONE, id[i], 0, 0.0, 0.0, mass[i], dye[i]); drop(i); any = true }
        if (any) changed()
    }
    /** Dust that fell into something heavy, or went too far. */
    private fun sweep() {
        if (stale) { weigh(); pullDust(); stale = false }
        var g = dust - 1
        while (g >= 0) {
            var out = !(abs(dx[g]) < FAR && abs(dy[g]) < FAR && abs(du[g]) < TOO_FAST && abs(dv[g]) < TOO_FAST)
            for (h in 0 until heavies) { val i = heavy[h]; val px = x[i] - dx[g]; val py = y[i] - dy[g]; if (px * px + py * py < radius[i] * radius[i]) out = true }
            if (out) { val z = --dust; dx[g] = dx[z]; dy[g] = dy[z]; du[g] = du[z]; dv[g] = dv[z]; da[g] = da[z]; db[g] = db[z]; dustDye[g] = dustDye[z] }
            g--
        }
    }

    /** What is in the movement and in the pull of all bodies together. It stays as it is while none of them touch. */
    fun energy(): Double {
        var e = 0.0
        for (i in 0 until n) { e += 0.5 * mass[i] * (vx[i] * vx[i] + vy[i] * vy[i]); for (j in i + 1 until n) { val px = x[j] - x[i]; val py = y[j] - y[i]; e -= mass[i] * mass[j] / sqrt(px * px + py * py + SOFT) } }
        return e
    }
    /** The heaviest body's place, or -1 in an empty sky. */
    fun heaviest(): Int { var b = -1; for (i in 0 until n) if (b < 0 || mass[i] > mass[b]) b = i; return b }

    companion object {
        /** Steps in a second of the sky, a power of two so that a step is an exact number. */ const val RATE = 128
        const val STEP = 1.0 / RATE
        const val MOST = 60; const val DUST = 240; const val EVENTS = 32; const val DYES = 8
        const val FAR = 30_000.0; const val FASTEST = 5_000.0; const val HEAVIEST = 1e10
        /** Very near, the pull grows no further: so nothing is ever flung away by a division by almost nothing. */ const val SOFT = 9.0
        private const val TOO_FAST = 1e7
        private const val FRESH = 96; private const val PULLS = 8
        /** [one] took in [other]. */ const val MERGE = 1
        /** [one] and [other] broke; the largest piece keeps the number of [one]. */ const val BREAK = 2
        /** [one] went out of the sky. */ const val GONE = 3
        /** [one] became a star or a black hole: [other] is its new kind. */ const val TURNS = 4
    }
}

/** The last moments of a sky, to go back to. */
class SkyPast(size: Int = 60) {
    private val all = Array(size) { Sky() }; private var top = 0; var count = 0; private set
    fun mark(s: Sky) { if (count > 0 && all[(top + all.size - 1) % all.size].let { it.steps == s.steps && it.n == s.n }) return; s.into(all[top]); top = (top + 1) % all.size; if (count < all.size) count++ }
    /** Back to the last mark that is at least [least] steps old. False where there is none. */
    fun back(s: Sky, least: Int): Boolean {
        var found = false
        while (count > 0) { top = (top + all.size - 1) % all.size; count--; val m = all[top]; found = true; if (s.steps - m.steps >= least || m.n != s.n) break }
        if (found) all[top].into(s); return found
    }
    fun forget() { count = 0 }
}
