package app.relay.games

import app.relay.R
import app.relay.ui.Tap
import kotlinx.serialization.json.JsonObject
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import app.relay.core.Room as Table

// What one answer of the service shows on the board of Rosewood, and when: the hand of the one who shoots, the shot itself
// (worked out again by RosewoodSim from the places the service sent), coins that tip over the rim and are hung in the net of
// whoever has them, coins that come back, the thread that ties itself round the queen, and the lamp at the end. The end of
// every act is the table as the service has it.

/** The board as the service tells it. */
internal class RoseTable(g: JsonObject) {
    val xy = IntArray(2 * ROSE_COINS)
    val on = BooleanArray(ROSE_COINS)
    /** Whose net a coin hangs in, or -1. */
    val net = IntArray(ROSE_COINS) { -1 }
    /** The queen hangs in this seat's net and waits for a coin that covers her; -1: she does not. */
    val cover = g.int("cover")
    val covered: Boolean
    val seats: Int

    init {
        val l = g.ints("lying")
        for (k in 0 until l.size / 3) {
            val i = l[3 * k]
            if (i !in 0 until ROSE_COINS) continue
            on[i] = true
            xy[2 * i] = l[3 * k + 1].coerceIn(-HALF.toInt(), HALF.toInt())
            xy[2 * i + 1] = l[3 * k + 2].coerceIn(-HALF.toInt(), HALF.toInt())
        }
        val players = g.objs("players")
        seats = players.size.coerceIn(2, 4)
        var tied = false
        for (p in players) {
            val s = p.int("seat")
            if (s !in 0 until seats) continue
            for (i in p.ints("coins")) if (i in 1 until ROSE_COINS && !on[i]) net[i] = s
            if (p.flag("queen") && !on[0]) { net[0] = s; tied = true }
        }
        if (cover in 0 until seats && !on[0]) net[0] = cover
        covered = tied
    }

    val lying: Int get() = on.count { it }
}

/** The place of each coin in its net: of two people each has nine places and one for the queen; else the coins stand in one row. */
private fun places(net: IntArray, seats: Int): IntArray {
    val out = IntArray(ROSE_COINS)
    val n = IntArray(4)
    for (i in 1 until ROSE_COINS) if (net[i] >= 0) out[i] = n[net[i]]++
    if (net[0] >= 0) out[0] = if (seats == 2) 9 else n[net[0]]
    return out
}

/** How far to the right a place of a net lies, as its owner sees it, in units of the board. */
internal fun slotAt(seats: Int, slot: Float): Float =
    if (seats == 2) -16_400f + slot * 3500f + if (slot > 8f) (slot - 8f) * 1300f else 0f
    else -30_600f + slot * 3400f

/** The middle of the frame, where the nets are, from the middle of the board. */
internal const val RAIL = 4600f
internal const val NET = 37000f + RAIL / 2

/** Where a coin is drawn: its place on the board as the first seat sees it, its size, how dark it is in the pocket, and whether it is held over the others. */
internal class Spot {
    var x = 0f
    var y = 0f
    var size = 1f
    var dark = 0f
    var alpha = 1f
    var over = false
    fun at(x: Float, y: Float, size: Float = 1f, dark: Float = 0f, alpha: Float = 1f, over: Boolean = false) { this.x = x; this.y = y; this.size = size; this.dark = dark; this.alpha = alpha; this.over = over }
}

private const val HAND = 700L // the others see the hand that shoots: it takes the striker to its place and draws the thread
private const val SNAP = 90L // my own thread is let go already
internal const val DUST = 620L
private const val TIP = 240L
private const val HANG = 460L
private const val BACK = 420L
private const val NEXT = 160L
internal const val QUEEN_TIE = 900L
private const val LAMP = 900L
private const val LATE = 450L
/** How long a run of coins is celebrated, from the moment the last one falls (the service waits a little longer: its RUN). */
internal const val RUN_SHOWN = 1200L

internal class RosePlan(t: Table) {
    val after = RoseTable(t.game ?: JsonObject(emptyMap()))
    val seats = after.seats
    /** Whose shot it is, or -1. */
    var shooter = -1
        private set
    var side = 0
        private set
    var place = 0f
        private set
    var dx = 0f
        private set
    var dy = 1f
        private set
    var power = 0
        private set
    var powder = false
        private set
    val mine: Boolean
    /** The dust falls from here, the thread is let go here, everything rests here. */
    var dustAt = -1L
        private set
    var goAt = 0L
        private set
    var restAt = 0L
        private set
    var tieAt = -1L
        private set
    var overAt = -1L
        private set
    var length = 0L
        private set
    /** How many shots in a row have earned the next one, from the second on; when that is shown, and in which pocket the last coin fell. */
    var run = 0
        private set
    var runAt = -1L
        private set
    var lastX = 0f
        private set
    var lastY = 0f
        private set
    /** Where and when the striker meets the first coin, and how hard, 0 to 1; [hitAt] -1: it meets none. */
    var hitAt = -1L
        private set
    var hitX = 0f
        private set
    var hitY = 0f
        private set
    var hitForce = 0f
        private set
    val beats = ArrayList<Beat>()
    val track: RoseTrack?
    private val from = IntArray(2 * ROSE_COINS)
    private val was = BooleanArray(ROSE_COINS)
    private val fallAt = LongArray(ROSE_COINS + 1) { -1 }
    private val backAt = LongArray(ROSE_COINS) { -1 }
    private val backXy = IntArray(2 * ROSE_COINS)
    private val net0 = IntArray(ROSE_COINS) { -1 }
    private val slot0: IntArray
    private val slot1 = places(after.net, seats)
    private var slide = -1L
    /** Where the striker could stand before the shot. */
    private val room by lazy(LazyThreadSafetyMode.NONE) { freeOn(side, from, was) }

    init {
        val events = t.events.orEmpty()
        val shot = events.firstOrNull { it.type == "shot" }
        var x = 0L
        after.xy.copyInto(from)
        after.on.copyInto(was)
        after.net.copyInto(net0)
        mine = shot != null && shot.seat == t.you
        if (shot != null) {
            val d = shot.d
            shooter = shot.seat.coerceIn(0, seats - 1)
            side = d.int("side", sideOf(shooter, seats)).coerceIn(0, 3)
            place = d.int("place", 0).coerceIn(-LINE_REACH, LINE_REACH).toFloat()
            dx = d.int("dx", 0).coerceIn(-WIDEST * LONGEST, WIDEST * LONGEST).toFloat()
            dy = d.int("dy", 1).coerceIn(1, LONGEST).toFloat()
            power = d.int("power", 1).coerceIn(1, 100)
            powder = d.flag("powder")
            was.fill(false)
            val l = d.ints("from")
            for (k in 0 until l.size / 3) {
                val i = l[3 * k]
                if (i !in 0 until ROSE_COINS) continue
                was[i] = true
                from[2 * i] = l[3 * k + 1].coerceIn(-HALF.toInt(), HALF.toInt()); from[2 * i + 1] = l[3 * k + 2].coerceIn(-HALF.toInt(), HALF.toInt())
            }
            val tr = RoseTrack()
            val end = RosewoodSim.play(
                RoseShot(from, was, boardX(side, place, -BASE.toFloat()).toInt(), boardY(side, place, -BASE.toFloat()).toInt(), boardX(side, dx, dy).toInt(), boardY(side, dx, dy).toInt(), power, powder), tr,
            )
            track = tr
            if (powder) { dustAt = 0; x = DUST }
            if (mine) x += SNAP else x += HAND
            goAt = x
            beats += Beat(goAt, R.raw.flick, 0.92f + 0.2f * power / 100, 0.3f + 0.6f * power / 100, if (mine) Tap.START else null)
            hits(tr)
            tr.hits.firstOrNull { !it.wall }?.let {
                hitAt = goAt + ms(it.step)
                hitX = tr.x(STRIKER, it.step.toFloat()); hitY = tr.y(STRIKER, it.step.toFloat())
                hitForce = power / 100f * sqrt((it.hard / 200_000f).coerceIn(0f, 1f))
            }
            restAt = goAt + ms(end.steps)
            x = restAt + 120
            for (i in 0..STRIKER) if (tr.fellAt[i] >= 0) {
                fallAt[i] = goAt + ms(tr.fellAt[i])
                beats += Beat(fallAt[i], R.raw.pocket, if (i == STRIKER) 0.8f else 1f, 0.85f, if (!mine) null else if (i == STRIKER) Tap.ERROR else Tap.LOCK)
                x = maxOf(x, fallAt[i] + TIP + 60)
            }
        } else track = null

        // What the referee said of it. Where a coin was before, for those that are told to come back: in the net of the one they are taken from.
        for (e in events) when (e.type) {
            "back" -> {
                val i = e.d.int("coin")
                if (i !in 0 until ROSE_COINS) continue
                if (!was[i]) net0[i] = e.seat.coerceIn(0, seats - 1)
                backAt[i] = x; x += NEXT
                backXy[2 * i] = e.d.int("x", 0).coerceIn(-HALF.toInt(), HALF.toInt()); backXy[2 * i + 1] = e.d.int("y", 0).coerceIn(-HALF.toInt(), HALF.toInt())
                beats += Beat(backAt[i] + BACK - 30, R.raw.bead, 1.15f, 0.45f)
            }
        }
        if (backAt.any { it >= 0 }) x += BACK
        for (i in 0 until ROSE_COINS) if (was[i]) net0[i] = -1
        slot0 = places(net0, seats)
        // Those that stay in a net are hung there.
        for (i in 0 until ROSE_COINS) if (fallAt[i] >= 0 && backAt[i] < 0) {
            val hung = fallAt[i] + TIP + 60 + HANG
            if (slide < 0 || hung - HANG < slide) slide = hung - HANG
            beats += Beat(hung - 40, R.raw.bead, 1.3f, 0.3f)
            x = maxOf(x, hung)
        }
        if (slide < 0) slide = backAt.filter { it >= 0 }.minOrNull() ?: 0L
        events.firstOrNull { it.type == "run" }?.let { e ->
            run = e.d.int("count", 2).coerceIn(2, 999)
            val last = (0 until ROSE_COINS).filter { fallAt[it] >= 0 }.maxByOrNull { fallAt[it] }
            runAt = maxOf(goAt, if (last != null) fallAt[last] else x) + 60
            if (last != null) { val o = Spot(); hole(last, o); lastX = o.x; lastY = o.y }
            for (n in 0 until minOf(run, MOST_CORDS)) beats += Beat(runAt + 70L * n, R.raw.pluck, 1f + 0.17f * n, 0.75f, if (!mine) null else if (n == 0) Tap.THRESHOLD else Tap.PICK)
            beats += Beat(runAt + 170, R.raw.tie, 1.1f, 0.7f, if (mine) Tap.LOCK else null)
            x = maxOf(x, runAt + RUN_SHOWN)
        }
        if (events.any { it.type == "covered" }) {
            tieAt = x; x += QUEEN_TIE
            beats += Beat(tieAt + 100, R.raw.pluck, 1.2f, 0.6f, if (mine) Tap.LOCK else null)
            beats += Beat(tieAt + 420, R.raw.pluck, 1.6f, 0.5f)
        }
        if (events.any { it.type == "time_up" }) x = maxOf(x, LATE) // nobody shot: a moment for the eye, then the turn walks on
        events.firstOrNull { it.type == "gameOver" }?.let {
            overAt = x; x += LAMP
            val won = t.game?.obj("result")?.let { r -> if ("winners" in r) t.you in r.ints("winners") else r.int("winner") == t.you } == true && t.you >= 0
            beats += Beat(overAt + 120, if (won) R.raw.won else R.raw.ended, tap = if (won) Tap.LOCK else null)
        }
        length = x
        beats.sortBy { it.at }
    }

    private fun ms(steps: Int) = steps * 1000L / RATE

    /** The clicks: two that come together are one to the ear, and after the loudest two dozen nobody hears more. */
    private fun hits(tr: RoseTrack) {
        class Click(val at: Long, var hard: Float, val wall: Boolean)
        val all = ArrayList<Click>()
        for (h in tr.hits) {
            val hard = (h.hard / 200_000f).coerceIn(0f, 1f)
            if (hard < 0.03f) continue
            val at = goAt + ms(h.step)
            val same = all.lastOrNull { it.wall == h.wall && at - it.at < 30 }
            if (same != null) same.hard = maxOf(same.hard, hard) else all += Click(at, hard, h.wall)
        }
        val loud = all.sortedByDescending { it.hard }.take(24)
        val first = all.firstOrNull { !it.wall }
        for ((n, h) in loud.withIndex()) beats += Beat(
            h.at, if (h.wall) R.raw.cushion else R.raw.click, 0.94f + 0.14f * h.hard + 0.02f * (n % 3), (if (h.wall) 0.5f else 0.9f) * sqrt(h.hard),
            if (!mine) null else if (h === first) (if (h.hard > 0.4f) Tap.THRESHOLD else Tap.PICK) else null,
        )
    }

    /** The step of the shot at [ms]; may lie before or behind it. */
    fun step(ms: Long) = (ms - goAt) * RATE / 1000f
    val quiet: Boolean get() = shooter < 0

    fun fell(i: Int) = fallAt[i] >= 0

    private fun hang(o: Spot, seat: Int, slot: Float, over: Boolean = false) {
        val s = sideOf(seat, seats)
        val r = slotAt(seats, slot)
        o.at(boardX(s, r, -NET), boardY(s, r, -NET), over = over)
    }

    /** Where coin [i] is at [ms] of the act. */
    fun coin(i: Int, ms: Long, o: Spot) {
        if (ms == REST || ms >= length) {
            if (after.on[i]) o.at(after.xy[2 * i].toFloat(), after.xy[2 * i + 1].toFloat())
            else if (after.net[i] >= 0) hang(o, after.net[i], slot1[i].toFloat())
            else o.at(0f, 0f, alpha = 0f)
            return
        }
        val back = backAt[i]
        if (back in 0..ms) { // it comes back to the board, in an arc
            val k = inOut(span(ms, back, back + BACK))
            if (fallAt[i] >= 0) hole(i, o) else hang(o, net0[i].coerceAtLeast(0), slot0[i].toFloat())
            o.at(o.x + (backXy[2 * i] - o.x) * k, o.y + (backXy[2 * i + 1] - o.y) * k, o.size + (1f - o.size) * k + 0.3f * sin(PI.toFloat() * k), o.dark * (1 - k), over = k < 1f)
            return
        }
        if (!was[i]) {
            val a = net0[i]
            if (a < 0) return o.at(0f, 0f, alpha = 0f)
            hang(o, a, if (back >= 0 || after.net[i] < 0) slot0[i].toFloat() else mix(slot0[i].toFloat(), slot1[i].toFloat(), inOut(span(ms, slide, slide + 300))))
            return
        }
        val fall = fallAt[i]
        if (fall < 0) {
            if (ms <= goAt) o.at(from[2 * i].toFloat(), from[2 * i + 1].toFloat())
            else if (track == null || ms >= restAt && after.on[i]) o.at(after.xy[2 * i].toFloat(), after.xy[2 * i + 1].toFloat())
            else step(ms).let { s -> o.at(track.x(i, s), track.y(i, s)) }
            return
        }
        if (ms < fall) { val s = step(ms); track!!.let { if (ms <= goAt) o.at(from[2 * i].toFloat(), from[2 * i + 1].toFloat()) else o.at(it.x(i, s), it.y(i, s)) }; return }
        // Over the rim, into the net; then it is lifted out and hung with the others.
        val tip = out3(span(ms, fall, fall + TIP))
        val s = step(fall)
        val ax = track!!.x(i, s); val ay = track.y(i, s)
        hole(i, o)
        val px = o.x; val py = o.y
        o.at(ax + (px - ax) * tip, ay + (py - ay) * tip, 1f - 0.3f * tip, 0.5f * tip)
        val up = fall + TIP + 60
        if (back >= 0 || ms < up || after.net[i] < 0) return
        val k = inOut(span(ms, up, up + HANG))
        hang(o, after.net[i], slot1[i].toFloat())
        o.at(px + (o.x - px) * k, py + (o.y - py) * k, 0.7f + 0.3f * k + 0.35f * sin(PI.toFloat() * k), 0.5f * (1 - k), over = k > 0f && k < 1f)
    }

    /** The pocket a coin fell into, with the coin in its net. */
    private fun hole(i: Int, o: Spot) {
        val t = track ?: return o.at(0f, 0f)
        val s = t.fellAt[i].toFloat()
        val h = HOLE.toFloat()
        o.at(if (t.x(i, s) < 0) -h else h, if (t.y(i, s) < 0) -h else h, 0.7f, 0.5f)
    }

    /** Where the striker of this shot is at [ms]; [rest] is where the hand took it from, as the shooter sees it. False: it is not on the board. */
    fun striker(ms: Long, rest: Float, o: Spot): Boolean {
        val t = track ?: return false
        if (ms == REST || ms >= length) return false
        if (ms < goAt) {
            val stood = nearestFree(room, rest)
            val r = if (mine) place else stood + (place - stood) * inOut(span(ms, goAt - HAND, goAt - HAND + 280))
            o.at(boardX(side, r, -BASE.toFloat()), boardY(side, r, -BASE.toFloat()), over = false)
            return true
        }
        val fall = fallAt[STRIKER]
        if (fall in 0..ms) {
            val k = span(ms, fall, fall + TIP + 120)
            if (k >= 1f) return false
            val s = step(fall); val h = HOLE.toFloat()
            val ax = t.x(STRIKER, s); val ay = t.y(STRIKER, s); val e = out3(k)
            o.at(ax + ((if (ax < 0) -h else h) - ax) * e, ay + ((if (ay < 0) -h else h) - ay) * e, 1f - 0.3f * e, 0.6f * e, 1f - span(ms, fall + TIP, fall + TIP + 120))
            return true
        }
        val s = step(ms)
        val gone = span(ms, restAt + 60, restAt + 260) // it is taken off the board
        if (gone >= 1f) return false
        o.at(t.x(STRIKER, s), t.y(STRIKER, s), 1f + 0.12f * gone, 0f, 1f - gone)
        return true
    }

    /** How far the shooter's thread is drawn at [ms], 0 to 1; -1: no hand is there. */
    fun drawn(ms: Long): Float = when {
        track == null || ms == REST || ms > goAt + 260 -> -1f
        ms < goAt -> if (mine) power / 100f else power / 100f * out3(span(ms, goAt - 400, goAt - 60))
        else -> 0f
    }

    companion object {
        private val kept = object : LinkedHashMap<String, RosePlan>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RosePlan>) = size > 6
        }

        /** The reel asks for a script more than once; the shot is worked out only the first time. */
        @Synchronized fun of(t: Table): RosePlan = kept.getOrPut("${t.id}|${t.rev}|${t.you}|${t.events.hashCode()}|${t.game.hashCode()}") { RosePlan(t) }
    }
}

/** Rosewood through the reel. */
internal fun rosewoodScript(t: Table): Script = if (t.events.isNullOrEmpty() || t.game == null) Script(0) else RosePlan.of(t).let { Script(it.length, it.beats) }
