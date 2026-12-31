package app.relay.worlds

import android.graphics.Canvas
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.relay.core.Sky
import app.relay.core.SkyGoal
import app.relay.core.SkyKind
import app.relay.core.SkyPast
import app.relay.core.SkyTry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** How much faster than a second a second of the sky goes by, and what each is called. */
internal val PACES = floatArrayOf(0.25f, 1f, 3f, 8f, 20f)
internal val PACE_WORDS = listOf("Very slow", "Slow", "Quick", "Fast", "Very fast")

/** What the ears and the hand hear of. */
internal enum class SkyBeat { THROW, MERGE, BREAK, FALL, KNOT, GONE, TIE, DONE, LOST }

/**
 * A sky on the screen: where one looks from, the threads that bodies leave behind, the throw that is being aimed, and the drawing of it all. Everything it needs
 * for a picture lies ready from the beginning; [frame] and [draw] make nothing new.
 */
@Stable
internal class SkyStage(private val art: SkyArt, /** Nothing moves by itself: no light that breathes, no flight of the eye. */ var still: Boolean = false) {
    /** Who hears and feels what happens; the number is how large it was, 0 to 1. */
    var beat: (SkyBeat, Float) -> Unit = { _, _ -> }
    var sky = Sky(); private set
    private val dp = art.dp
    val past by lazy(LazyThreadSafetyMode.NONE) { SkyPast() }

    // ---- what the page shows

    /** Goes up with every picture; the drawing reads it. */
    var tick by mutableIntStateOf(0); private set
    /** Goes up when bodies came or went, or a try went on. */
    var news by mutableIntStateOf(0); private set
    var runs by mutableStateOf(false)
    var pace by mutableIntStateOf(1)
    var aiming by mutableStateOf(false); private set
    private var gliding by mutableStateOf(false)
    /** Whether pictures are needed. A sky that rests costs nothing. */
    val awake get() = runs && !aiming || gliding
    var follow by mutableIntStateOf(0); private set
    /** What is thrown. */
    var kind by mutableIntStateOf(SkyKind.PLANET)
    var dye by mutableIntStateOf(4)
    val masses = DoubleArray(5) { SkyKind.USUAL[it] }
    var tried by mutableStateOf<SkyTry?>(null); private set
    /** A body that was thrown at least once here by hand. */
    var thrown by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(0f); private set

    fun open(s: Sky, wide: Double) { sky = s; tried = null; anew(wide) }
    fun open(t: SkyTry) { sky = t.sky; tried = t; anew(t.task.wide); if (t.task.with != 0) { follow = t.task.with; wide = 150f; settle() } }
    private fun anew(far: Double) {
        past.forget(); follow = 0; aiming = false; debt = 0f; last = 0; heard = sky.events; state = tried?.state ?: SkyTry.OPEN; wide = far.toFloat(); samples = 0; done = -1; way = tried?.next ?: 0; after = 0f; slotId.fill(0); slotEnd.fill(NEVER); for (b in burstAge.indices) burstAge[b] = -1f
        camX = 0f; camY = 0f; settle(); sample(); news++; tick++
    }

    // ---- where one looks from

    private var w = 1f; private var h = 1f; private var midX = 0.5f; private var midY = 0.5f; private var roomW = 1f; private var roomH = 1f; private var wide = 430f
    private var camX = 0f; private var camY = 0f; private var scale = 1f; private var own = false; private var pushX = 0f; private var pushY = 0f

    /** The size of the drawing, and what of it is covered: above, below and at the end. */
    fun fit(width: Float, height: Float, top: Float, foot: Float, end: Float) {
        val a = (width - end).coerceAtLeast(1f); val b = (height - top - foot).coerceAtLeast(1f)
        if (width == w && height == h && a == roomW && b == roomH) return
        w = width; h = height; roomW = a; roomH = b; midX = a / 2; midY = top + b / 2; if (!own) settle(); tick++
    }
    private fun whole() = (minOf(roomW, roomH * 0.92f) / 2 / wide).coerceIn(LEAST * dp, MOST * dp)
    private fun settle() { own = false; scale = whole(); pushX = 0f; pushY = 0f; if (follow != 0) sky.at(follow).let { if (it >= 0) { camX = sky.x[it].toFloat(); camY = sky.y[it].toFloat() } } }
    fun toX(x: Double) = midX + (x.toFloat() - camX) * scale
    fun toY(y: Double) = midY + (y.toFloat() - camY) * scale
    fun fromX(x: Float) = (x - midX) / scale + camX.toDouble()
    fun fromY(y: Float) = (y - midY) / scale + camY.toDouble()

    fun pinch(x: Float, y: Float, zoom: Float, dx: Float, dy: Float) {
        val s = (scale * zoom).coerceIn(LEAST * dp, MOST * dp); own = true
        if (follow == 0) { camX += (x - midX) * (1 / scale - 1 / s) - dx / s; camY += (y - midY) * (1 / scale - 1 / s) - dy / s; camX = camX.coerceIn(-FAR, FAR); camY = camY.coerceIn(-FAR, FAR) }
        scale = s; tick++
    }
    fun slide(dx: Float, dy: Float) { if (follow != 0) leave(); own = true; camX = (camX - dx / scale).coerceIn(-FAR, FAR); camY = (camY - dy / scale).coerceIn(-FAR, FAR); tick++ }
    /** Everything in sight again. */
    fun look() {
        follow = 0; val c = sky.heaviest(); camX = if (c < 0) 0f else sky.x[c].toFloat(); camY = if (c < 0) 0f else sky.y[c].toFloat()
        var far = 120f; for (i in 0 until sky.n) far = maxOf(far, hypot(sky.x[i].toFloat() - camX, sky.y[i].toFloat() - camY) * 1.12f)
        wide = if (sky.n == 0) 420f else far.coerceAtMost(1_600f); settle(); tick++
    }
    fun go(who: Int) { if (sky.at(who) < 0) return; follow = who; val i = sky.at(who); pushX = camX - sky.x[i].toFloat(); pushY = camY - sky.y[i].toFloat(); if (still) { pushX = 0f; pushY = 0f }; ride(); gliding = !still; tick++ }
    fun leave() { follow = 0; pushX = 0f; pushY = 0f }
    private fun ride() { if (follow == 0) return; val i = sky.at(follow); if (i < 0) { leave(); return }; camX = sky.x[i].toFloat() + pushX; camY = sky.y[i].toFloat() + pushY }

    /** The body under the finger, or 0. */
    fun under(x: Float, y: Float): Int { var b = 0; var near = 30 * dp; for (i in 0 until sky.n) { val d = hypot(toX(sky.x[i]) - x, toY(sky.y[i]) - y) - size(i); if (d < near) { near = d; b = sky.id[i] } }; return b }
    fun changed() { news++; tick++ }

    // ---- time

    private var debt = 0f; private var last = 0L; private var clock = 0f; private var done = -1; private var way = 0; private var heard = 0; private var marked = 0f
    private var state = SkyTry.OPEN; private var after = 0f

    fun frame(nanos: Long) {
        val dt = if (last == 0L) 0f else ((nanos - last) / 1e9f).coerceIn(0f, 0.05f); last = nanos
        if (runs && !aiming) {
            if (tried == null) { marked += dt; if (marked > 0.5f) { marked = 0f; past.mark(sky) } }
            if (state != SkyTry.OPEN) { after += dt; if (after > 8f) runs = false } // the end is looked at for a while, not for ever
            debt += dt * PACES[pace] * Sky.RATE; val began = System.nanoTime()
            while (debt >= 1f) { debt -= 1f; one(); if (System.nanoTime() - began > 9_000_000) debt = 0f } // a phone that cannot follow goes slower, it does not stall
        }
        if (!still) { clock += dt; var busy = false; for (b in burstAge.indices) if (burstAge[b] >= 0f) { burstAge[b] += dt * 1.5f; if (burstAge[b] > 1f) burstAge[b] = -1f else busy = true }
            val k = exp(-7f * dt); pushX *= k; pushY *= k; if (abs(pushX) + abs(pushY) > 0.3f) busy = true else { pushX = 0f; pushY = 0f }; gliding = busy } else gliding = false
        ride(); tick++
    }
    /** The next picture does not count the time that lay between. */
    fun rest() { last = 0 }
    /** So many steps at once, without a picture. */
    fun run(steps: Int) { repeat(steps) { one() }; ride(); tick++ }

    private fun one() {
        val t = tried
        if (t != null) { if (t.state != SkyTry.OPEN) { sky.step() } else t.step() } else sky.step()
        if (sky.steps % EVERY == 0L) sample()
        while (heard < sky.events) {
            val e = heard++ % Sky.EVENTS; val big = (sky.eventMass[e] / 4e4).coerceIn(0.05, 1.0).toFloat()
            when (sky.what[e]) {
                Sky.MERGE -> { val into = sky.at(sky.one[e]); val hole = into >= 0 && sky.kind[into] == SkyKind.HOLE; burst(if (hole) SWALLOW else RING, sky.eventX[e], sky.eventY[e], sky.eventDye[e], 26f + 40f * big); beat(if (hole) SkyBeat.FALL else SkyBeat.MERGE, big) }
                Sky.BREAK -> { burst(SPARKS, sky.eventX[e], sky.eventY[e], sky.eventDye[e], 60f + 50f * big); beat(SkyBeat.BREAK, big) }
                Sky.TURNS -> { burst(RING, sky.eventX[e], sky.eventY[e], sky.eventDye[e], 190f); beat(SkyBeat.TIE, 1f) }
                else -> beat(SkyBeat.GONE, big)
            }
            news++
        }
        if (t != null) {
            if (t.task.goal is SkyGoal.Knots) { val n = t.next; if (n > way) { val k = (t.task.goal as SkyGoal.Knots).all[way]; burst(RING, k.x, k.y, 1, 90f); if (t.state == SkyTry.OPEN) beat(SkyBeat.KNOT, 1f) }; way = n }
            if (t.state != state) { state = t.state; news++; if (still) runs = false; if (state == SkyTry.DONE) beat(SkyBeat.DONE, 1f) else if (state == SkyTry.LOST) beat(SkyBeat.LOST, 1f) }
            else if (state == SkyTry.OPEN && sky.steps % 32 == 0L) { val d = t.done; if (d != done) { done = d; news++ } }
        }
    }
    /** One moment back; the time stands still then, so that one sees where one is. */
    fun back(): Boolean { val far = if (runs) (Sky.RATE * PACES[pace] * 0.6f).toInt().coerceAtLeast(8) else 1; runs = false; if (tried != null || !past.back(sky, far)) return false; heard = sky.events; samples = 0; slotId.fill(0); slotEnd.fill(NEVER); if (follow != 0 && sky.at(follow) < 0) leave(); sample(); ride(); changed(); return true }
    fun small() { runs = false; if (tried == null) past.mark(sky); run(16); changed() }

    // ---- the threads they leave behind

    private val trailX = FloatArray(SLOTS * LONG); private val trailY = FloatArray(SLOTS * LONG)
    private val slotId = IntArray(SLOTS); private val slotDye = IntArray(SLOTS); private val slotKind = IntArray(SLOTS); private val slotFrom = IntArray(SLOTS); private val slotEnd = IntArray(SLOTS) { NEVER }
    private val slot = IntArray(Sky.MOST); private var samples = 0
    private val lines = FloatArray(4 * maxOf(LONG, 4_000)); private val twist = FloatArray(4 * maxOf(LONG, 4_000))

    private fun sample() {
        val k = samples++
        for (i in 0 until sky.n) {
            val who = sky.id[i]; var s = slot[i]
            if (slotId[s] != who) { s = -1; for (q in 0 until SLOTS) if (slotId[q] == who) { s = q; break }; if (s < 0) s = free(k); if (slotId[s] != who) { slotId[s] = who; slotFrom[s] = k }; slot[i] = s }
            slotEnd[s] = k; slotDye[s] = sky.dye[i]; slotKind[s] = sky.kind[i]
            val at = s * LONG + k % LONG; trailX[at] = sky.x[i].toFloat(); trailY[at] = sky.y[i].toFloat()
        }
    }
    /** A place whose thread is over, or the one that ended first. */
    private fun free(k: Int): Int { var b = 0; for (q in 0 until SLOTS) { if (slotId[q] == 0 || k - slotEnd[q] > LONG) return q; if (slotEnd[q] < slotEnd[b]) b = q }; return b }
    private fun slotOf(who: Int): Int { for (q in 0 until SLOTS) if (slotId[q] == who) return q; return -1 }

    private fun trails(c: Canvas) {
        val p = art.line; val f = if (follow == 0) -1 else slotOf(follow); val long = if (sky.n > 24) 70 else if (sky.n > 12) 120 else LONG; val top = samples - 1
        val fx = if (f < 0) 0f else camX - pushX; val fy = if (f < 0) 0f else camY - pushY
        for (s in 0 until SLOTS) {
            if (slotId[s] == 0 || s == f) continue
            val end = slotEnd[s]; val alive = end == top; if (end < 0 || top - end >= long) continue
            val from = maxOf(slotFrom[s], top - long + 1, if (f < 0) 0 else slotFrom[f]); val thick = (if (slotKind[s] == SkyKind.STAR || slotKind[s] == SkyKind.HOLE) 2.6f else if (slotKind[s] == SkyKind.PLANET) 2.1f else 1.35f) * dp
            for (band in 0 until BANDS) {
                val a = top - long + 1 + long * band / BANDS; val b = top - long + 1 + long * (band + 1) / BANDS; var n = 0; var m = 0
                for (k in maxOf(from, a)..minOf(end - 1, b - 1)) {
                    val i = s * LONG + k % LONG; val j = s * LONG + (k + 1) % LONG
                    var x0 = trailX[i]; var y0 = trailY[i]; var x1 = trailX[j]; var y1 = trailY[j]
                    if (f >= 0) { val g = f * LONG + k % LONG; val o = f * LONG + (k + 1) % LONG; x0 += fx - trailX[g]; y0 += fy - trailY[g]; x1 += fx - trailX[o]; y1 += fy - trailY[o] }
                    x0 = midX + (x0 - camX) * scale; y0 = midY + (y0 - camY) * scale; x1 = midX + (x1 - camX) * scale; y1 = midY + (y1 - camY) * scale
                    if (maxOf(x0, x1) < -20f || minOf(x0, x1) > w + 20f || maxOf(y0, y1) < -20f || minOf(y0, y1) > h + 20f) continue
                    lines[n] = x0; lines[n + 1] = y0; lines[n + 2] = x1; lines[n + 3] = y1; n += 4
                    if (k % 2 == 0) { twist[m] = x0; twist[m + 1] = y0; twist[m + 2] = x0 + (x1 - x0) * 0.6f; twist[m + 3] = y0 + (y1 - y0) * 0.6f; m += 4 }
                }
                if (n == 0) continue
                val old = (band + 1f) / BANDS; p.strokeWidth = thick * (0.55f + 0.45f * old)
                p.color = art.light[slotDye[s]]; p.alpha = (215 * old * old * (if (alive) 1f else 0.6f)).toInt(); c.drawLines(lines, 0, n, p)
                p.strokeWidth = thick * 0.42f; p.color = art.pale[slotDye[s]]; p.alpha = (190 * old * old).toInt(); c.drawLines(twist, 0, m, p) // the second ply
            }
            if (alive) { // from the last knot of the thread to where the body is now
                val i = s * LONG + top % LONG; val b = sky.at(slotId[s]); if (b < 0) continue
                var x0 = trailX[i]; var y0 = trailY[i]; if (f >= 0) { x0 += fx - trailX[f * LONG + top % LONG]; y0 += fy - trailY[f * LONG + top % LONG] }
                p.strokeWidth = thick; p.color = art.light[slotDye[s]]; p.alpha = 215; c.drawLine(midX + (x0 - camX) * scale, midY + (y0 - camY) * scale, toX(sky.x[b]), toY(sky.y[b]), p)
            }
        }
    }

    // ---- the throw

    private var startX = 0.0; private var startY = 0.0; private var fingerX = 0f; private var fingerY = 0f; private var goU = 0.0; private var goV = 0.0
    private val seen by lazy(LazyThreadSafetyMode.NONE) { Sky() }; private val dots = FloatArray(2 * DOTS); private var dotted = 0; private var hits by mutableStateOf(false); private var byNumbers = false

    val mass get() = tried?.task?.mass ?: masses[kind]
    val throwKind get() = tried?.task?.kind ?: kind
    val throwDye get() = tried?.task?.dye ?: dye
    val fastest get() = tried?.task?.fastest ?: 1_200.0
    fun mayThrow(x: Double, y: Double) = tried?.allowed(x, y) ?: !sky.full
    private fun base() = tried?.base ?: if (follow == 0) -1 else sky.at(follow)

    /** Somebody pulls back from [x], [y] (on the screen) to [toX], [toY], as with a bow. */
    fun aim(x: Float, y: Float, toX: Float, toY: Float) { if (!aiming) { startX = fromX(x); startY = fromY(y) }; byNumbers = false; fingerX = toX; fingerY = toY; aimAt(startX, startY, (x - toX) / scale.toDouble(), (y - toY) / scale.toDouble()) }
    /** The same in the measures of the sky. */
    fun aimAt(x: Double, y: Double, u: Double, v: Double) {
        startX = x; startY = y; val s = sqrt(u * u + v * v); val k = if (s > fastest) fastest / s else 1.0; goU = u * k; goV = v * k; speed = (s * k).toFloat(); aiming = true; foretell(); tick++
    }
    /** From here no finger is on the cloth: only the arrow is drawn, not the bow. */
    fun withoutFinger() { byNumbers = true; tick++ }
    fun letGo(): Int {
        if (!aiming) return 0
        aiming = false; if (tried == null) past.mark(sky)
        val t = tried; val b = base(); val id = if (t != null) t.fling(startX, startY, goU, goV) else sky.add(kind, masses[kind], startX, startY, goU + (if (b < 0) 0.0 else sky.vx[b]), goV + (if (b < 0) 0.0 else sky.vy[b]), dye)
        if (id != 0) { thrown++; beat(SkyBeat.THROW, (mass / 4e4).coerceIn(0.05, 1.0).toFloat()); if (!still || t != null) runs = true }
        last = 0; changed(); return id
    }
    fun forget() { aiming = false; last = 0; tick++ }

    /** The same sky goes on in the head: what the dots show is what will happen, as long as nothing else is thrown. */
    private fun foretell() {
        val b = base(); sky.ahead(seen); val id = seen.add(throwKind, mass, startX, startY, goU + (if (b < 0) 0.0 else sky.vx[b]), goV + (if (b < 0) 0.0 else sky.vy[b]), 0)
        dotted = 0; hits = false; if (id == 0) return
        val f = if (follow == 0) 0 else follow; val f0 = if (f == 0) -1 else sky.at(f); val pairs = seen.n * (seen.n - 1) / 2 + 4; val steps = (260_000 / pairs).coerceIn(192, 1_536); var k = 0
        while (k < steps) {
            seen.step(); k++
            val i = seen.at(id); if (i < 0) { hits = true; break }
            if (k % GAP != 0 || dotted >= DOTS) continue
            var x = seen.x[i]; var y = seen.y[i]; if (f0 >= 0) { val g = seen.at(f); if (g < 0) break; x += sky.x[f0] - seen.x[g]; y += sky.y[f0] - seen.y[g] }
            dots[2 * dotted] = x.toFloat(); dots[2 * dotted + 1] = y.toFloat(); dotted++
        }
    }
    /** Whether the foretold way ends in another body. */
    val ends get() = aiming && hits

    private fun bow(c: Canvas) {
        val p = art.line; val x = toX(startX); val y = toY(startY); val d = throwDye; val sp = hypot(goU, goV).toFloat()
        // The thread that is pulled, from the finger through the body, and a little arrow ahead of it.
        p.color = art.pale[d]; if (!byNumbers) { p.alpha = 150; p.strokeWidth = 2.2f * dp; c.drawLine(fingerX, fingerY, x, y, p); p.alpha = 110; art.arc(c, fingerX, fingerY, 19 * dp, 0f, 360f, p) }
        if (sp > 0.5f) { val ux = (goU / sp).toFloat(); val uy = (goV / sp).toFloat(); val s = (speed / fastest.toFloat()); val l = (22 + 46 * sqrt(s)) * dp; val ex = x + ux * l; val ey = y + uy * l; val b = 8 * dp
            p.alpha = 235; p.strokeWidth = 3 * dp; c.drawLine(x, y, ex, ey, p); c.drawLine(ex, ey, ex - ux * b - uy * b * 0.7f, ey - uy * b + ux * b * 0.7f, p); c.drawLine(ex, ey, ex - ux * b + uy * b * 0.7f, ey - uy * b - ux * b * 0.7f, p) }
        for (k in 0 until dotted) {
            val u = k / DOTS.toFloat(); val px = midX + (dots[2 * k] - camX) * scale; val py = midY + (dots[2 * k + 1] - camY) * scale; p.color = art.pale[d]; p.alpha = (240 * (1 - 0.72f * u)).toInt(); p.strokeWidth = (4.2f - 1.8f * u) * dp; c.drawPoint(px, py, p)
        }
        if (hits && dotted > 0) { val px = midX + (dots[2 * dotted - 2] - camX) * scale; val py = midY + (dots[2 * dotted - 1] - camY) * scale; val q = 6 * dp; p.color = art.wrong; p.alpha = 255; p.strokeWidth = 2.8f * dp; c.drawLine(px - q, py - q, px + q, py + q, p); c.drawLine(px - q, py + q, px + q, py - q, p) }
        body(c, throwKind, x, y, drawn(throwKind, SkyKind.radius(throwKind, mass)), d, 0f, 0f, 0f)
    }

    // ---- what happens

    private val burstX = DoubleArray(BURSTS); private val burstY = DoubleArray(BURSTS); private val burstAge = FloatArray(BURSTS) { -1f }; private val burstDye = IntArray(BURSTS); private val burstWhat = IntArray(BURSTS); private val burstBig = FloatArray(BURSTS)
    private fun burst(what: Int, x: Double, y: Double, dye: Int, big: Float) {
        if (still) return
        var b = 0; for (i in burstAge.indices) { if (burstAge[i] < 0f) { b = i; break }; if (burstAge[i] > burstAge[b]) b = i }
        burstX[b] = x; burstY[b] = y; burstAge[b] = 0f; burstDye[b] = dye; burstWhat[b] = what; burstBig[b] = big; gliding = true
    }
    private fun bursts(c: Canvas) {
        val p = art.line
        for (b in burstAge.indices) {
            val t = burstAge[b]; if (t < 0f) continue
            val x = toX(burstX[b]); val y = toY(burstY[b]); val out = 1 - (1 - t) * (1 - t); val r = burstBig[b] * dp * (if (burstWhat[b] == SWALLOW) 1 - out else out); val a = ((1 - t) * 230).toInt(); val rays = if (burstWhat[b] == SPARKS) 18 else 14; var n = 0
            for (k in 0 until rays) {
                val w = k * 6.2831855f / rays + (if (burstWhat[b] == SWALLOW) t * 2.4f else 0f); val far = if (burstWhat[b] == SPARKS) r * (0.55f + 0.45f * ((k * 7) % 5) / 4f) else r; val cw = cos(w); val sw = sin(w); val l = 5 * dp * (1 - t) + dp
                if (burstWhat[b] == SPARKS) { lines[n] = x + cw * far; lines[n + 1] = y + sw * far; lines[n + 2] = x + cw * (far + 2.4f * l); lines[n + 3] = y + sw * (far + 2.4f * l) } else { lines[n] = x + cw * far - sw * l; lines[n + 1] = y + sw * far + cw * l; lines[n + 2] = x + cw * far + sw * l; lines[n + 3] = y + sw * far - cw * l }
                n += 4
            }
            if (t < 0.4f) art.glow(c, x, y, burstBig[b] * dp * 0.9f, burstDye[b], 0.7f * (1 - t / 0.4f))
            p.color = art.pale[burstDye[b]]; p.alpha = a; p.strokeWidth = 2.4f * dp; c.drawLines(lines, 0, n, p)
        }
    }

    // ---- the picture

    private fun drawn(k: Int, r: Double) = maxOf(r.toFloat() * scale, SMALL[k] * dp)
    private fun size(i: Int) = drawn(sky.kind[i], sky.radius[i])

    fun draw(c: Canvas) {
        art.ground(c, w, h); stitches(c); threads(c); trails(c); dust(c); goals(c)
        for (pass in 0..1) for (i in 0 until sky.n) { val star = sky.kind[i] == SkyKind.STAR || sky.kind[i] == SkyKind.HOLE; if (star != (pass == 0)) continue; val x = toX(sky.x[i]); val y = toY(sky.y[i]); val r = size(i); if (x < -r * 5 || x > w + r * 5 || y < -r * 5 || y > h + r * 5) continue
            val s = sun(i); body(c, sky.kind[i], x, y, r, sky.dye[i], if (s < 0) 0f else (toX(sky.x[s]) - x), if (s < 0) 0f else (toY(sky.y[s]) - y), sky.id[i] * 47f + clock * 14f)
            if (sky.id[i] == follow) { art.line.color = art.words; art.line.alpha = 190; art.line.strokeWidth = 1.6f * dp; for (q in 0 until 8) art.arc(c, x, y, (if (sky.kind[i] == SkyKind.STAR) r * 1.9f else if (sky.kind[i] == SkyKind.HOLE) r * 2.5f else r) + 6 * dp, q * 45f, 24f, art.line) } }
        bursts(c); if (aiming) bow(c)
    }

    /** The star that lights this body: the one nearest to it. */
    private fun sun(i: Int): Int { var b = -1; var near = Double.MAX_VALUE; for (j in 0 until sky.n) if (j != i && sky.kind[j] == SkyKind.STAR) { val a = sky.x[j] - sky.x[i]; val d = sky.y[j] - sky.y[i]; val q = a * a + d * d; if (q < near) { near = q; b = j } }; return b }

    /** [sx], [sy]: the way to its light. */
    private fun body(c: Canvas, k: Int, x: Float, y: Float, r: Float, d: Int, sx: Float, sy: Float, turn: Float) {
        val p = art.line
        when (k) {
            SkyKind.STAR -> {
                val breath = 1f + 0.05f * sin(clock * 1.7f + turn); art.glow(c, x, y, r * 6.5f * breath, d, 0.42f); art.glow(c, x, y, r * 2.7f, d, 0.85f)
                var n = 0; for (q in 0 until 14) { val a = q * 0.44879895f + clock * 0.12f; val f = r * 1.34f; val l = r * (if (q % 2 == 0) 0.44f else 0.24f); lines[n] = x + cos(a) * f; lines[n + 1] = y + sin(a) * f; lines[n + 2] = x + cos(a) * (f + l); lines[n + 3] = y + sin(a) * (f + l); n += 4 }
                p.color = art.pale[d]; p.alpha = 215; p.strokeWidth = (r * 0.12f).coerceIn(1.4f * dp, 4 * dp); c.drawLines(lines, 0, n, p); art.ball(c, x, y, r, d, turn * 0.3f, true)
            }
            SkyKind.HOLE -> {
                art.glow(c, x, y, r * 4.4f, d, 0.55f)
                for (ring in 0 until 4) { val f = r * (1.28f + 0.34f * ring); p.color = if (ring % 2 == 0) art.pale[d] else art.light[d]; p.alpha = 225 - 45 * ring; p.strokeWidth = (r * (0.15f - 0.025f * ring)).coerceAtLeast(dp); val a = clock * (150f - 30f * ring) + ring * 77f; art.arc(c, x, y, f, a, 150f, p); art.arc(c, x, y, f, a + 180f, 128f, p) }
                art.disc(c, x, y, r * 1.12f, art.night); art.disc(c, x, y, r, art.black)
            }
            SkyKind.COMET -> {
                val far = hypot(sx, sy); if (far > 1f) { // its tail always points away from the star
                    val ux = -sx / far; val uy = -sy / far; val l = (34 + 60 * exp(-far / (220 * dp))) * dp; p.strokeWidth = 1.3f * dp; p.color = art.pale[d]
                    for (q in -2..2) { val bend = q * 0.11f; val vx = ux - uy * bend; val vy = uy + ux * bend; val s = l * (1f - 0.16f * abs(q)); p.alpha = 190 - 40 * abs(q); c.drawLine(x, y, x + vx * s * 0.5f, y + vy * s * 0.5f, p); p.alpha = 90 - 20 * abs(q); c.drawLine(x + vx * s * 0.5f, y + vy * s * 0.5f, x + vx * s, y + vy * s, p) }
                }
                art.glow(c, x, y, r * 3.4f, d, 0.8f); art.ball(c, x, y, r, d, turn, true)
            }
            else -> { art.glow(c, x, y, r * 2.2f, d, 0.28f); art.ball(c, x, y, r, d, turn, false); if (sx != 0f || sy != 0f) art.dusk(c, x, y, r, atan2(sy, sx) * SkyArt.TURN) }
        }
    }

    /** A body by itself, as a sign. */
    fun sign(c: Canvas, k: Int, x: Float, y: Float, r: Float, d: Int) = body(c, k, x, y, r, d, if (k == SkyKind.COMET) r * 20 else 0f, if (k == SkyKind.COMET) -r * 14 else 0f, 20f)

    private fun dust(c: Canvas) {
        if (sky.dust == 0) return
        val p = art.line; p.strokeWidth = (1.9f * (scale / (0.5f * dp)).coerceIn(0.6f, 1.6f)) * dp
        for (d in 0 until Sky.DYES) { var n = 0; for (g in 0 until sky.dust) if (sky.dustDye[g] == d) { val x = toX(sky.dx[g]); val y = toY(sky.dy[g]); if (x < 0 || x > w || y < 0 || y > h) continue; val s = 0.018 * scale; lines[n] = x; lines[n + 1] = y; lines[n + 2] = x - (sky.du[g] * s).toFloat(); lines[n + 3] = y - (sky.dv[g] * s).toFloat(); n += 4 }
            if (n > 0) { p.color = art.pale[d]; p.alpha = 185; c.drawLines(lines, 0, n, p) } }
    }

    /** Small stitches in the cloth, far away: they move less than what is near. */
    private fun stitches(c: Canvas) {
        val p = art.line
        for (layer in 0..1) {
            val f = if (layer == 0) 0.05f else 0.13f; val ox = -camX * scale * f; val oy = -camY * scale * f; var n = 0
            for (k in 0 until (w * h / (dp * dp) / (if (layer == 0) 3_100 else 8_200)).toInt().coerceIn(2, 220)) { val x = wrap(((k * 7919 + layer * 331) % 1000) / 1000f * w + ox, w); val y = wrap(((k * 104729 + layer * 177) % 997) / 997f * h + oy, h); val s = (if (layer == 0) 0.7f else 2.1f) * dp; lines[n] = x - s; lines[n + 1] = y; lines[n + 2] = x + s; lines[n + 3] = y; n += 4; if (layer == 1) { lines[n] = x; lines[n + 1] = y - s; lines[n + 2] = x; lines[n + 3] = y + s; n += 4 } }
            p.color = art.words; p.alpha = if (layer == 0) 110 else 135; p.strokeWidth = (if (layer == 0) 1.3f else 1.0f) * dp; c.drawLines(lines, 0, n, p)
        }
    }
    private fun wrap(v: Float, m: Float): Float { val r = v % m; return if (r < 0) r + m else r }

    // The threads of the cloth, drawn in by what is heavy: here one sees the pull.
    private val pitX = FloatArray(PITS); private val pitY = FloatArray(PITS); private val pitR = FloatArray(PITS); private var pits = 0; private var bentX = 0f; private var bentY = 0f; private var bent = 0f
    private fun bend(x: Float, y: Float) {
        bentX = x; bentY = y; bent = 0f
        for (k in 0 until pits) { val dx = pitX[k] - x; val dy = pitY[k] - y; val r = pitR[k]; val q = dx * dx + dy * dy; if (q > r * r * 40f) continue; val d = sqrt(q); if (d < 0.5f) continue; val pull = minOf(0.8f * d, 0.62f * r / (1 + q / (r * r))) / d; bentX += dx * pull; bentY += dy * pull; bent += pull * d }
    }
    private fun threads(c: Canvas) {
        pits = 0
        for (i in 0 until sky.n) { if (sky.mass[i] < 2_000) continue; val x = toX(sky.x[i]); val y = toY(sky.y[i]); val r = ((sky.mass[i] / 4e6).pow(0.30) * 74 * dp * (scale / (0.42f * dp)).coerceIn(0.35f, 2.2f)).toFloat(); if (x < -4 * r || x > w + 4 * r || y < -4 * r || y > h + 4 * r) continue
            if (pits < PITS) { pitX[pits] = x; pitY[pits] = y; pitR[pits] = r; pits++ } }
        var cell = 32f; while (cell * scale < 27 * dp) cell *= 2; while (cell * scale > 54 * dp) cell /= 2
        val gap = cell * scale; val ox = wrap(midX - camX * scale, gap); val oy = wrap(midY - camY * scale, gap); val part = gap / 3; counts.fill(0)
        for (side in 0..1) {
            var at = (if (side == 0) ox else oy) - gap; val across = if (side == 0) w else h; val along = if (side == 0) h else w
            while (at < across + gap) {
                var s = -gap; if (side == 0) bend(at, s) else bend(s, at); var x0 = bentX; var y0 = bentY; var b0 = bent
                while (s < along + gap) {
                    s += part; if (side == 0) bend(at, s) else bend(s, at)
                    val b = (b0 + bent) / dp; val q = if (b < 3) 0 else if (b < 7) 1 else if (b < 13) 2 else if (b < 22) 3 else 4; val a = levels[q]; var n = counts[q]; if (n + 4 > a.size) { level(c, q); n = 0 }
                    a[n] = x0; a[n + 1] = y0; a[n + 2] = bentX; a[n + 3] = bentY; counts[q] = n + 4
                    x0 = bentX; y0 = bentY; b0 = bent
                }
                at += gap
            }
        }
        for (q in levels.indices) level(c, q)
    }
    /** The more a thread is drawn in, the more light falls on it. */
    private val levels = Array(5) { FloatArray(4 * 800) }; private val counts = IntArray(5)
    private fun level(c: Canvas, q: Int) { val p = art.line; p.strokeWidth = (1f + 0.07f * q) * dp; p.color = art.pale[5]; p.alpha = 34 + 15 * q; c.drawLines(levels[q], 0, counts[q], p); counts[q] = 0 }

    private fun goals(c: Canvas) {
        val t = tried ?: return; val p = art.line
        t.task.home?.let { o -> val x = toX(o.x); val y = toY(o.y); val r = (o.r * scale).toFloat(); if (t.state == SkyTry.OPEN && t.left > 0) { art.glow(c, x, y, r * 1.25f, t.task.dye, 0.30f); p.color = art.pale[t.task.dye]; p.alpha = 210; p.strokeWidth = 2 * dp; for (q in 0 until 18) art.arc(c, x, y, r, q * 20f, 12f, p) } }
        val g = t.task.goal as? SkyGoal.Knots
        if (g != null) { val now = t.next; for (k in g.all.indices) { val o = g.all[k]; val x = toX(o.x); val y = toY(o.y); val r = (o.r * scale).toFloat(); val met = k < now || t.state == SkyTry.DONE; val a = if (k == now) 1f else 0.45f
            if (k == now) art.glow(c, x, y, r * (1.7f + 0.12f * sin(clock * 3f)), 1, 0.45f)
            p.color = art.pale[1]; p.alpha = (240 * a).toInt(); p.strokeWidth = 3.4f * dp; if (met) art.arc(c, x, y, r, 0f, 360f, p) else for (q in 0 until 10) art.arc(c, x, y, r, q * 36f + clock * 10f, 20f, p)
            p.strokeWidth = 2 * dp; val s = r * 0.24f; c.drawLine(x - s, y - s, x + s, y + s, p); c.drawLine(x - s, y + s, x + s, y - s, p) } }
        val who = when (val a = t.task.goal) { is SkyGoal.Alive -> a.who; is SkyGoal.Broken -> a.who; is SkyGoal.Shines -> a.who; else -> 0 }
        if (who != 0) { val i = sky.at(who); if (i >= 0) mark(c, i) } else if (t.task.goal is SkyGoal.Gone) { val all = (t.task.goal as SkyGoal.Gone).all; for (k in all.indices) { val i = sky.at(all[k]); if (i >= 0) mark(c, i) } }
    }
    private fun mark(c: Canvas, i: Int) { val p = art.line; p.color = art.pale[1]; p.alpha = 230; p.strokeWidth = 2.2f * dp; for (q in 0 until 6) art.arc(c, toX(sky.x[i]), toY(sky.y[i]), size(i) + 9 * dp, q * 60f + clock * 12f, 34f, p) }

    companion object {
        private const val SLOTS = 96; private const val LONG = 220; private const val EVERY = 7L; private const val BANDS = 5; private const val NEVER = -100_000
        private const val DOTS = 140; private const val GAP = 11; private const val BURSTS = 20; private const val PITS = 14; private const val FAR = 30_000f
        private const val RING = 0; private const val SPARKS = 1; private const val SWALLOW = 2
        /** Pixels for one length of the sky, in dp: the farthest and the nearest look. */ private const val LEAST = 0.03f; private const val MOST = 6f
        /** So large everything is drawn at least, or nobody would see it. */ private val SMALL = floatArrayOf(10f, 5.4f, 3f, 3f, 8.5f)
    }
}

internal fun kindWord(k: Int) = when (k) { SkyKind.STAR -> "Star"; SkyKind.PLANET -> "Planet"; SkyKind.MOON -> "Moon"; SkyKind.COMET -> "Comet"; else -> "Black hole" }
/** What is in a sky, in words. */
internal fun skyWords(s: Sky): String {
    if (s.n == 0 && s.dust == 0) return "nothing yet"
    val all = SkyKind.ALL.mapNotNull { k -> val n = (0 until s.n).count { s.kind[it] == k }; if (n == 0) null else "$n ${kindWord(k).lowercase()}${if (n == 1) "" else "s"}" } + listOfNotNull("dust".takeIf { s.dust > 0 })
    return if (all.size == 1) all[0] else all.dropLast(1).joinToString() + " and " + all.last()
}
