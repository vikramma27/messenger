package app.relay.core

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A garden under glass: plants, grazers and hunters that live by themselves. It is worked out in equal steps from a small number alone,
 * with nothing but plus, minus, times, divided and the square root, so every phone that begins with the same number sees the same garden,
 * for as long as nobody touches it. A day has [DAY] steps. No step makes an object, except where a being is born or something is written down.
 *
 * Beings stand in fixed places of these tables; [kind] 0 is a free place.
 */
class Garden private constructor(val start: Int, val number: Int, begin: Boolean) {
    constructor(start: Int, number: Int) : this(start, number, true)

    companion object {
        const val DAY = 240; const val SEASON = 10; const val YEAR = 40
        const val PLANTS = 240; const val BEINGS = 128; const val MOST_GRAZERS = 100; const val MOST_HUNTERS = 26
        /** The ground is a square of [WIDE] to each side; water and warmth are kept for [CELLS] times [CELLS] pieces of it. */
        const val WIDE = 1000f; const val CELLS = 10
        const val MEADOW = 0; const val DESERT = 1; const val ISLAND = 2; const val POND = 3; const val STARTS = 4
        const val GRAZER = 1; const val HUNTER = 2
        /** What a being is doing. */
        const val WANDERS = 0; const val EATS = 1; const val CHASES = 2; const val FLEES = 3; const val RESTS = 4; const val STALKS = 5
        /** Why one died. */
        const val AGE = 0; const val HUNGER = 1; const val EATEN = 2
        const val LEAST = 0.5f; const val LARGEST = 1.8f
        const val NUMBERS = 999_999_999
        /** One row of [past]: green, grazers, hunters, then of each kind the mean size, speed, sight and colour. */
        const val ROW = 11
        private const val ROWS = 480
        private const val KIN = 900
        private val SEASONS = floatArrayOf(.58f, .92f, .60f, .16f)
        private val BASE = floatArrayOf(0f, .12f, .03f, 0f)
        private fun sq(v: Float) = v * v
        /** From -1 to 1 and back once for each whole number, softly. */
        private fun wave(at: Float): Float { var v = at - floor(at); v = if (v < .5f) 4 * v - 1 else 3 - 4 * v; return v * (1.5f - .5f * v * v) }
        private fun held(v: Float) = if (v < LEAST) LEAST else if (v > LARGEST) LARGEST else v
        internal fun empty(start: Int, number: Int) = Garden(start, number, false)

        /** Whether somebody can stand there: the glass is all around, the island ends at the sea, and nobody walks on a pond. */
        fun land(start: Int, x: Float, y: Float): Boolean {
            if (x < 20 || y < 20 || x > 980 || y > 980) return false
            return when (start) {
                ISLAND -> sq((x - 500) / 440) + sq((y - 500) / 420) < 1
                POND -> sq((x - 520) / 210) + sq((y - 480) / 170) > 1
                DESERT -> sq((x - 420) / 90) + sq((y - 560) / 60) > 1
                else -> true
            }
        }
        /** How well things grow there, about 0.2 to 1.1. */
        fun fertile(start: Int, x: Float, y: Float): Float = when (start) {
            DESERT -> (1.45f - sqrt(sq(x - 420) + sq((y - 560) * 1.2f)) / 330f).coerceIn(.22f, 1f)
            POND -> (1.5f - sqrt(sq(x - 520) + sq(y - 480)) / 600f).coerceIn(.6f, 1.1f)
            ISLAND -> 1.05f
            else -> (.80f + .36f * wave(x * .0042f + .3f) * wave(y * .0036f + .8f)).coerceIn(.55f, 1.1f)
        }
    }

    internal var luck = 0L
    /** Steps since the beginning. */
    var time = 0; internal set
    val day get() = time / DAY
    /** 0 is midnight, 0.5 noon. */
    val hour get() = (time % DAY) / DAY.toFloat()
    /** 0 spring, 1 summer, 2 autumn, 3 winter. */
    val season get() = day / SEASON and 3

    // ---- plants
    val px = FloatArray(PLANTS); val py = FloatArray(PLANTS); /** How grown it is, 0 to 1. */ val pm = FloatArray(PLANTS); /** 0: nothing grows here; else 1 to 5. */ val pk = IntArray(PLANTS)
    // ---- beings
    val kind = IntArray(BEINGS); val id = IntArray(BEINGS); internal val born = IntArray(BEINGS); internal val life = IntArray(BEINGS); val gen = IntArray(BEINGS)
    internal val rest = IntArray(BEINGS); internal val cool = IntArray(BEINGS); val doing = IntArray(BEINGS); internal val aim = IntArray(BEINGS)
    val x = FloatArray(BEINGS); val y = FloatArray(BEINGS); val dx = FloatArray(BEINGS); val dy = FloatArray(BEINGS); val food = FloatArray(BEINGS)
    val size = FloatArray(BEINGS); val speed = FloatArray(BEINGS); val sight = FloatArray(BEINGS); /** 0 to 1, round the wheel of the dyes. */ val hue = FloatArray(BEINGS); val gait = FloatArray(BEINGS)
    // ---- ground and air
    val water = FloatArray(CELLS * CELLS); val heat = FloatArray(CELLS * CELLS); private val good = FloatArray(CELLS * CELLS)
    var windX = 0f; internal set
    var windY = 0f; internal set
    /** So many steps it still rains. */
    var rain = 0; internal set

    var plants = 0; private set
    var grazers = 0; private set
    var hunters = 0; private set
    internal var next = 1

    // ---- what is remembered
    /** Everybody who is remembered, by number: all who live, their mothers' line, whoever has a name, and the youngest of the others. */
    val kin = LinkedHashMap<Int, GardenKin>()
    val names = LinkedHashMap<Int, String>()
    val diary = ArrayList<GardenNote>()
    /** A row for every [stride] days, see [ROW]. */
    var past = ByteArray(64 * ROW); internal set
    var rows = 0; internal set
    var stride = 1; internal set
    /** What the garden looked like at the end of every tenth day, as one number: two gardens with the same number are the same to the last thread. */
    val marks = LinkedHashMap<Int, Int>()
    /** How often a hand reached in. An untouched garden goes its way alone. */
    var touched = 0; internal set
    /** Days in a row with all three kinds alive. */
    var whole = 0; internal set
    var done = 0; internal set
    /** The mean speed of the grazers on the first day. */
    var first = 1f; internal set
    internal var starved = 0
    internal val lately = IntArray(GardenNote.KINDS) { -1000 }
    internal var highest = 0
    internal var old = 25 * DAY

    init {
        for (c in good.indices) good[c] = fertile(start, (c % CELLS + .5f) * 100, (c / CELLS + .5f) * 100)
        if (begin) {
            luck = (number.toLong() * -0x61c8864680b583ebL) xor ((start + 1).toLong() * -0x40a7b892e31b1a47L)
            if (luck == 0L) luck = 88172645463325252L
            repeat(4) { roll() }
            for (c in good.indices) water[c] = .55f * good[c] + (if (start == DESERT) 0f else .1f)
            repeat(when (start) { DESERT -> 70; ISLAND -> 90; else -> 120 }) {
                for (k in 0 until 12) { val a = chance() * WIDE; val b = chance() * WIDE; if (land(a, b) && chance() < fertile(a, b)) { plant(a, b, .3f + .6f * chance()); break } }
            }
            repeat(when (start) { DESERT -> 14; ISLAND -> 16; else -> 24 }) { settle(GRAZER) }
            repeat(when (start) { DESERT, ISLAND -> 3; else -> 5 }) { settle(HUNTER) }
            first = mean(GRAZER, speed); note(GardenNote.BEGUN, grazers, hunters); sample()
        }
    }

    // ---- luck: always the same for the same number

    private fun roll(): Int { luck = luck xor (luck shl 13); luck = luck xor (luck ushr 7); luck = luck xor (luck shl 17); return (luck ushr 32).toInt() }
    private fun chance(): Float = (roll() ushr 8) * (1f / 16777216f)
    /** Mostly near 0, seldom beyond 1. */
    private fun about(): Float = (chance() + chance() + chance() - 1.5f) * 1.15f

    fun land(x: Float, y: Float) = land(start, x, y)
    private fun fertile(x: Float, y: Float) = fertile(start, x, y)
    fun cell(x: Float, y: Float): Int = (y * .01f).toInt().coerceIn(0, 9) * CELLS + (x * .01f).toInt().coerceIn(0, 9)

    private fun plant(a: Float, b: Float, m: Float): Boolean {
        for (i in 0 until PLANTS) if (pk[i] == 0) { px[i] = a; py[i] = b; pm[i] = m; pk[i] = 1 + (roll() ushr 1) % 5; plants++; return true }
        return false
    }
    private fun place(): Int { for (i in 0 until BEINGS) if (kind[i] == 0) return i; return -1 }
    private fun room(k: Int) = if (k == GRAZER) grazers < MOST_GRAZERS else hunters < MOST_HUNTERS

    private fun settle(k: Int) {
        for (n in 0 until 40) { val a = 60 + chance() * 880; val b = 60 + chance() * 880; if (land(a, b)) { grown(k, a, b); return } }
    }
    /** One that comes from outside, no longer young. */
    private fun grown(k: Int, a: Float, b: Float): Int {
        val i = place(); if (i < 0) return -1
        make(i, k, a, b, held(1 + .12f * about()), held(1 + .12f * about()), held(1 + .12f * about()), if (k == GRAZER) .13f + .05f * about() else .62f + .05f * about(), 0, 0, 1)
        born[i] = time - ((if (k == GRAZER) 4 + chance() * 8 else 6 + chance() * 14) * DAY).toInt(); food[i] *= 1.25f; kin.getValue(id[i]).born = born[i]
        return i
    }
    private fun make(i: Int, k: Int, a: Float, b: Float, s: Float, v: Float, e: Float, h: Float, mum: Int, dad: Int, g: Int) {
        kind[i] = k; id[i] = next++; born[i] = time; gen[i] = g; rest[i] = 0; cool[i] = 0; doing[i] = WANDERS; aim[i] = -1
        x[i] = a; y[i] = b; dx[i] = 1f; dy[i] = 0f; size[i] = s; speed[i] = v; sight[i] = e; hue[i] = h - floor(h); food[i] = .55f * belly(i); gait[i] = .4f
        life[i] = ((if (k == GRAZER) 26 + 7 * about() else 44 + 9 * about()) * DAY).toInt()
        if (k == GRAZER) grazers++ else hunters++
        kin[id[i]] = GardenKin(id[i], k, mum, dad, time, g, s, v, e, hue[i])
        if (kin.size > KIN) forget()
    }
    /** How much a being can have eaten. */
    private fun belly(i: Int, k: Int = kind[i]): Float = if (k == GRAZER) size[i] else 2f * size[i]
    /** How well fed it is, 0 to 1. */
    fun fed(i: Int): Float = (food[i] / belly(i, kind[i])).coerceIn(0f, 1f)
    fun age(i: Int): Int = time - born[i]
    fun adult(i: Int): Boolean = age(i) > (if (kind[i] == GRAZER) 3 else 5) * DAY
    /** Where the one with this number stands in the tables, or -1. */
    fun find(who: Int): Int { if (who > 0) for (i in 0 until BEINGS) if (kind[i] != 0 && id[i] == who) return i; return -1 }

    // ---- light and warmth

    /** 0 at night, 1 at noon. */
    val light: Float get() { val u = (hour - .2f) / .6f; return if (u <= 0 || u >= 1) 0f else 4 * u * (1 - u) }
    /** About 0 on a winter night and 1 on a summer day. */
    val warmth: Float get() {
        var q = (time / DAY.toFloat()) / SEASON - .5f; if (q < 0) q += 4
        val a = q.toInt(); val u = q - a; val s = SEASONS[a and 3]
        return s + (SEASONS[(a + 1) and 3] - s) * u * u * (3 - 2 * u) + BASE[start] + .12f * (light - .5f)
    }

    // ---- a step

    fun step() {
        time++; val li = light; val wa = warmth
        if (time % DAY == 0) dawn()
        if (rain > 0) { rain--; for (c in water.indices) water[c] = minOf(1f, water[c] + .0035f) }
        if (time and 7 == 0) for (c in water.indices) {
            val least = when (start) { DESERT -> if (good[c] > .7f) .45f else .05f; POND -> .25f; MEADOW -> .22f; else -> .12f }
            water[c] = maxOf(least, water[c] - (.0014f + .0034f * maxOf(0f, wa) + .02f * heat[c]) * (if (start == DESERT) 1.15f else 1f)); heat[c] *= .965f
        }
        windX *= .985f; windY *= .985f
        var i = time and 7; while (i < PLANTS) { if (pk[i] != 0) grow(i, li, wa); i += 8 }
        for (k in 0 until BEINGS) if (kind[k] != 0) live(k, li, wa)
    }

    private fun dawn() {
        val s = season
        val wet = (when (s) { 0 -> .42f; 1 -> .26f; 2 -> .40f; else -> .22f }) * (when (start) { DESERT -> .55f; ISLAND -> 1.25f; else -> 1f })
        if (chance() < wet) rain = 60 + (chance() * 120).toInt()
        if (chance() < .3f) { windX = 2 * chance() - 1; windY = 2 * chance() - 1 }
        if (plants < 40) for (k in 0 until 4) { val a = chance() * WIDE; val b = chance() * WIDE; if (land(a, b) && chance() < fertile(a, b)) plant(a, b, .1f) }
        remember()
    }

    private fun grow(i: Int, li: Float, wa: Float) {
        val c = cell(px[i], py[i]); val w = water[c]; val wm = wa + .5f * heat[c]
        val fit = if (wm < .1f) 0f else if (wm < .7f) (wm - .1f) / .6f else if (wm < 1.15f) 1f else maxOf(0f, 1f - (wm - 1.15f) * 4f)
        val more = .0165f * good[c] * minOf(1f, w * 1.7f) * fit * (.25f + li) * (.12f + pm[i]) * (1.05f - pm[i]) * 4f
        var less = if (w < .12f) .0035f else 0f
        if (wm > 1.25f) less += .012f * (wm - 1.2f) * 8
        if (wa < .2f && pm[i] > .45f) less += .0012f
        if (pm[i] < .14f) less *= .3f // the root holds out
        pm[i] += more - less; if (pm[i] > 1) pm[i] = 1f
        if (pm[i] < .015f) { pk[i] = 0; plants--; return }
        if (pm[i] > .62f && chance() < .010f * fit) {
            val a = px[i] + about() * 75 + windX * 120; val b = py[i] + about() * 75 + windY * 120
            if (land(a, b) && plants < PLANTS && chance() < good[cell(a, b)] * 1.1f && lonely(a, b, 44f, 2)) plant(a, b, .06f)
        }
    }
    private fun lonely(a: Float, b: Float, far: Float, most: Int): Boolean { var n = 0; for (j in 0 until PLANTS) if (pk[j] != 0 && sq(px[j] - a) + sq(py[j] - b) < far * far) n++; return n < most }

    private fun die(i: Int, why: Int) {
        if (kind[i] == GRAZER) grazers-- else hunters--
        kin[id[i]]?.let { it.died = time; it.why = why }
        if (why == HUNGER) starved++
        val n = names[id[i]]
        if (n != null) note(GardenNote.LOST, age(i) / DAY, why, n)
        else if (why == AGE && age(i) > old + 2 * DAY) { old = age(i); note(GardenNote.OLDEST, age(i) / DAY, kind[i]) }
        val k = kind[i]; kind[i] = 0
        if (k == GRAZER && grazers == 0) note(GardenNote.NO_GRAZERS, hunters) else if (k == HUNTER && hunters == 0) note(GardenNote.NO_HUNTERS, grazers)
    }

    private fun live(i: Int, li: Float, wa: Float) {
        val k = kind[i]; val age = time - born[i]
        if (age > life[i]) { die(i, AGE); return }
        val young = (if (k == GRAZER) 3 else 5) * DAY; val adult = age > young; val grown = if (adult) 1f else .5f + .5f * age / young.toFloat()
        val go = gait[i]; val s = size[i]; val cold = if (wa < .25f) (.25f - wa) * 1.2f / s else 0f; val e = sight[i]; val v0 = speed[i]
        var cost = (if (k == GRAZER) .00105f else .00075f) * (.4f + .6f * s) * (.55f + .25f * e * e * .8f + go * go * v0 * v0 * .62f + cold) * (.5f + .5f * grown)
        // The last few get through: a hungry hunter digs for beetles, which feed a few and never many; a few grazers find something everywhere.
        if (k == HUNTER && food[i] < .8f) cost *= maxOf(0f, 1f - 3.2f / hunters)
        if (k == GRAZER && grazers < 8 && food[i] < .5f) cost *= .4f
        if (heat[cell(x[i], y[i])] > .6f) cost += .0012f
        food[i] -= cost; if (food[i] <= 0) { die(i, HUNGER); return }
        if (rest[i] > 0) rest[i]--
        if (cool[i] > 0) cool[i]--
        if (i and 3 == time and 3) { if (k == GRAZER) graze(i, li, adult) else hunt(i, li, adult) }
        var v = (if (k == GRAZER) 1.25f else 1.45f) * speed[i] * gait[i] * (.7f + .3f * grown)
        if (k == GRAZER && doing[i] == EATS) {
            val p = aim[i]
            if (p >= 0 && pk[p] != 0 && sq(px[p] - x[i]) + sq(py[p] - y[i]) < 15 * 15) {
                v = 0f; val b = minOf(.010f, pm[p] - .1f)
                if (b > 0 && food[i] < belly(i, k)) { pm[p] -= b; food[i] = minOf(belly(i, k), food[i] + b * .62f * (.6f + .4f * grown)) } else { aim[i] = -1; doing[i] = WANDERS }
            }
        }
        if (v > 0) walk(i, v)
    }

    private fun walk(i: Int, v: Float) {
        val a = x[i] + dx[i] * v + windX * .15f; val b = y[i] + dy[i] * v + windY * .15f
        if (land(a, b)) { x[i] = a; y[i] = b } else if (land(x[i], b)) { y[i] = b; dx[i] = -dx[i] * .5f; norm(i) } else if (land(a, y[i])) { x[i] = a; dy[i] = -dy[i] * .5f; norm(i) } else {
            var ox = 500 - x[i]; var oy = 500 - y[i]
            if (start == POND || start == DESERT) {
                ox = x[i] - (if (start == POND) 520 else 420); oy = y[i] - (if (start == POND) 480 else 560)
                if (x[i] < 40 || x[i] > 960 || y[i] < 40 || y[i] > 960) { ox = -ox; oy = -oy }
            }
            dx[i] = ox; dy[i] = oy; norm(i)
        }
    }
    private fun norm(i: Int) { val l = sqrt(dx[i] * dx[i] + dy[i] * dy[i]); if (l < 1e-4f) { dx[i] = 1f; dy[i] = 0f } else { dx[i] /= l; dy[i] /= l } }
    private fun wander(i: Int, much: Float) { dx[i] += (chance() - .5f) * much; dy[i] += (chance() - .5f) * much; norm(i) }
    private fun towards(i: Int, a: Float, b: Float) { dx[i] = a - x[i]; dy[i] = b - y[i]; norm(i) }

    /** Nobody stays where the ground is hot from a hand. */
    private fun shuns(i: Int): Boolean {
        val c = cell(x[i], y[i]); if (heat[c] < .45f) return false
        val col = c % CELLS; val row = c / CELLS
        val a = (if (col > 0) heat[c - 1] else 1f) - (if (col < 9) heat[c + 1] else 1f); val b = (if (row > 0) heat[c - CELLS] else 1f) - (if (row < 9) heat[c + CELLS] else 1f)
        if (a == 0f && b == 0f) wander(i, 1f) else { dx[i] = a; dy[i] = b; norm(i) }
        gait[i] = .9f; doing[i] = FLEES; aim[i] = -1; return true
    }

    private fun graze(i: Int, li: Float, adult: Boolean) {
        val see = 95 * sight[i] * (.55f + .45f * minOf(1f, li * 2)); var bx = 0f; var by = 0f; var flees = false
        for (j in 0 until BEINGS) if (kind[j] == HUNTER) {
            val a = x[i] - x[j]; val b = y[i] - y[j]; val d = a * a + b * b; val q = see * (if (gait[j] > .8f) 1.05f else .62f)
            if (d < q * q) { val l = sqrt(d) + 1; bx += a / l / l; by += b / l / l; flees = true }
        }
        if (flees) { dx[i] = bx; dy[i] = by; norm(i); wander(i, .5f); gait[i] = 1.25f; doing[i] = FLEES; aim[i] = -1; return }
        if (shuns(i)) return
        val full = food[i] / belly(i, GRAZER)
        if (adult && full > .74f && cool[i] == 0 && warmth + .4f * heat[cell(x[i], y[i])] > .3f && room(GRAZER) && birth(i)) return
        if (li <= 0 && full > .25f) { gait[i] = 0f; doing[i] = RESTS; aim[i] = -1; return }
        if (doing[i] == EATS && aim[i] >= 0 && pk[aim[i]] != 0 && pm[aim[i]] > .16f) {
            val p = aim[i]; if (sq(px[p] - x[i]) + sq(py[p] - y[i]) > 13 * 13) { towards(i, px[p], py[p]); gait[i] = .55f } else gait[i] = 0f
            return
        }
        if (full < .96f) {
            var best = -1; var most = 0f
            for (p in 0 until PLANTS) if (pk[p] != 0 && pm[p] > .3f) { val d = sq(px[p] - x[i]) + sq(py[p] - y[i]); if (d < see * see * 1.7f) { val g = pm[p] / (30 + sqrt(d)); if (g > most) { most = g; best = p } } }
            if (best >= 0) { aim[i] = best; doing[i] = EATS; gait[i] = .55f; towards(i, px[best], py[best]); return }
        }
        doing[i] = WANDERS; gait[i] = if (full < .5f) .6f else .3f; wander(i, .6f)
    }

    private fun hunt(i: Int, li: Float, adult: Boolean) {
        val full = food[i] / belly(i, HUNTER)
        if (shuns(i)) return
        if (rest[i] > 0) { gait[i] = 0f; doing[i] = RESTS; return }
        if (adult && full > .70f && cool[i] == 0 && room(HUNTER) && grazers > hunters * 4 && birth(i)) return
        if (full > .72f) { gait[i] = .15f; doing[i] = RESTS; wander(i, .4f); return }
        val see = 150 * sight[i] * (.75f + .25f * minOf(1f, li * 2)); var best = -1; var near = see * see; val cover = plants / PLANTS.toFloat()
        for (j in 0 until BEINGS) if (kind[j] == GRAZER) {
            var d = sq(x[j] - x[i]) + sq(y[j] - y[i])
            d *= 1f + cover * (if (gait[j] < .6f) 3.5f else .8f) // who stands still among plants is hardly seen
            if (grazers < 14) d *= 1f + (14 - grazers) * .8f
            if (d < near) { near = d; best = j }
        }
        if (best < 0) { aim[i] = -1; doing[i] = WANDERS; gait[i] = .5f; wander(i, .35f); return }
        val d = sqrt(sq(x[best] - x[i]) + sq(y[best] - y[i]))
        towards(i, x[best] + dx[best] * gait[best] * d * .3f, y[best] + dy[best] * gait[best] * d * .3f); aim[i] = best
        if (d < 17) {
            if (chance() < .42f + .35f * (speed[i] - speed[best]) + .15f * (size[i] - size[best])) { food[i] = minOf(belly(i, HUNTER), food[i] + .35f + .55f * size[best] + .4f * food[best]); die(best, EATEN); rest[i] = 70 } else rest[i] = 45
            aim[i] = -1; return
        }
        if (d < 75 * sight[i]) { gait[i] = 1.35f; doing[i] = CHASES; if (chance() < .022f) rest[i] = 60 } else { gait[i] = .7f; doing[i] = STALKS }
    }

    private fun birth(i: Int): Boolean {
        val k = kind[i]; var near = 0; val own = if (k == GRAZER) 90 * 90f else 230 * 230f
        var m = -1; var best = if (k == GRAZER) 260 * 260f else 900 * 900f
        for (j in 0 until BEINGS) if (j != i && kind[j] == k) { val d = sq(x[j] - x[i]) + sq(y[j] - y[i]); if (d < own) near++; if (d < best && adult(j)) { best = d; m = j } }
        if (near >= (if (k == GRAZER) 5 else 2)) return false // no room for more just here
        if (m < 0 && chance() > .02f) return false // alone it takes long
        val o = if (m < 0) i else m; val young = if (chance() < (if (k == GRAZER) .35f else .25f)) 2 else 1
        for (q in 0 until young) {
            val c = place(); if (c < 0 || !room(k)) break
            var a = x[i] + (chance() - .5f) * 24; var b = y[i] + (chance() - .5f) * 24; if (!land(a, b)) { a = x[i]; b = y[i] }
            val h = if (kotlin.math.abs(hue[i] - hue[o]) > .5f) hue[i] else (hue[i] + hue[o]) * .5f
            make(c, k, a, b, held(mixed(size[i], size[o])), held(mixed(speed[i], speed[o])), held(mixed(sight[i], sight[o])), h + .022f * about(), id[i], if (m < 0) 0 else id[m], maxOf(gen[i], gen[o]) + 1)
            food[i] -= (if (k == GRAZER) .24f else .30f) * belly(i, k)
            kin[id[i]]?.let { it.kids++ }; if (m >= 0) kin[id[m]]?.let { it.kids++ }
            (names[id[i]] ?: if (m >= 0) names[id[m]] else null)?.let { note(GardenNote.CHILD, k, 0, it) }
        }
        cool[i] = ((if (k == GRAZER) 2.6f else 7f) * DAY).toInt()
        return true
    }
    /** What a child has of its parents: more of one of them, and a little that is new. */
    private fun mixed(a: Float, b: Float): Float = (if (chance() < .5f) a else b) * .6f + (a + b) * .2f + .055f * about()

    // ---- the hand

    private fun touch(what: Int) { touched++; if (day != lately[what]) note(what) }
    /** It rains where the finger is, for as long as it stays. */
    fun rainAt(a: Float, b: Float) { near(a, b, 150f) { c, u -> water[c] = minOf(1f, water[c] + .05f * u) }; touch(GardenNote.RAINED) }
    fun warmAt(a: Float, b: Float) { near(a, b, 150f) { c, u -> heat[c] = minOf(1f, heat[c] + .06f * u) }; touch(GardenNote.WARMED) }
    /** The way of the finger, in the measure of the ground. */
    fun blow(a: Float, b: Float) { if (a.isNaN() || b.isNaN()) return; windX = (windX + a / 200f).coerceIn(-2f, 2f); windY = (windY + b / 200f).coerceIn(-2f, 2f); touch(GardenNote.BLEW) }
    /** Also false for what is no number: one such place would spoil the whole garden. */
    private fun inside(a: Float, b: Float) = a >= 0f && a <= WIDE && b >= 0f && b <= WIDE
    /** False: there is no room for a seed there. */
    fun sow(a: Float, b: Float): Boolean = (inside(a, b) && land(a, b) && plants < PLANTS && lonely(a, b, 26f, 1) && plant(a, b, .12f)).also { if (it) touch(GardenNote.SOWN) }
    /** Two of a kind come in. False: the garden is full, or nobody can stand there. */
    fun letIn(k: Int, a: Float, b: Float): Boolean {
        if (k != GRAZER && k != HUNTER || !inside(a, b) || !land(a, b)) return false
        var n = 0; repeat(2) { if (room(k) && grown(k, a, b).also { i -> if (i >= 0 && n == 1 && land(a + 18, b)) x[i] = a + 18 } >= 0) n++ }
        if (n > 0) { touched++; note(GardenNote.LET_IN, k, n) }
        return n > 0
    }
    private inline fun near(a: Float, b: Float, far: Float, act: (Int, Float) -> Unit) { for (c in water.indices) { val d = sqrt(sq((c % CELLS + .5f) * 100 - a) + sq((c / CELLS + .5f) * 100 - b)); if (d < far) act(c, 1 - d / far) } }

    /** Gives a name, or takes it with an empty one. Names are no touch: the garden goes on as it would. */
    fun name(who: Int, text: String) {
        val t = GardenNote.clean(text); val had = names[who]
        if (t.isEmpty()) names.remove(who) else if (who in kin && (had != null || names.size < NAMED)) { names[who] = t; if (had == null && find(who) >= 0) note(GardenNote.NAMED, 0, 0, t) }
    }

    // ---- what is remembered

    /** All the green together, as so many grown plants. */
    val green: Float get() { var g = 0f; for (i in 0 until PLANTS) if (pk[i] != 0) g += pm[i]; return g }
    fun mean(k: Int, of: FloatArray): Float { var s = 0f; var n = 0; for (i in 0 until BEINGS) if (kind[i] == k) { s += of[i]; n++ }; return if (n == 0) 0f else s / n }
    /** Colours lie on a wheel: the mean of 0.95 and 0.05 is 0. */
    private fun meanHue(k: Int): Float { var s = 0f; var n = 0; var h0 = 0f; for (i in 0 until BEINGS) if (kind[i] == k) { if (n == 0) h0 = hue[i]; var d = hue[i] - h0; if (d > .5f) d -= 1f else if (d < -.5f) d += 1f; s += d; n++ }; return if (n == 0) 0f else (h0 + s / n).let { it - floor(it) } }
    val oldestLine: Int get() { var g = 0; for (i in 0 until BEINGS) if (kind[i] != 0 && gen[i] > g) g = gen[i]; return g }

    private fun sample() {
        if (rows * ROW == past.size) past = past.copyOf(past.size * 2)
        var o = rows * ROW; fun put(v: Float) { past[o++] = v.toInt().coerceIn(0, 255).toByte() }
        put(green + .5f); put(grazers.toFloat()); put(hunters.toFloat())
        for (k in GRAZER..HUNTER) { put(mean(k, size) * 100 + .5f); put(mean(k, speed) * 100 + .5f); put(mean(k, sight) * 100 + .5f); put(meanHue(k) * 255) }
        rows++
        if (rows >= ROWS) { for (r in 0 until rows / 2) System.arraycopy(past, 2 * r * ROW, past, r * ROW, ROW); rows /= 2; stride *= 2 }
    }
    /** Column [c] of row [r] of [past]. */
    fun was(r: Int, c: Int): Int = past[r * ROW + c].toInt() and 255

    /** The end of a day: what was, is written down. */
    private fun remember() {
        val d = day
        if (d % stride == 0) sample()
        whole = if (plants > 0 && grazers > 0 && hunters > 0) whole + 1 else 0
        if (d % SEASON == 0) note(GardenNote.SEASONS + season, grazers, hunters)
        if (starved >= 8 && d - lately[GardenNote.HUNGRY] > 8) note(GardenNote.HUNGRY, starved)
        starved = 0
        if (grazers in 1..4 && d - lately[GardenNote.FEW_GRAZERS] > 15) note(GardenNote.FEW_GRAZERS, grazers)
        if (hunters in 1..2 && d - lately[GardenNote.FEW_HUNTERS] > 25) note(GardenNote.FEW_HUNTERS, hunters)
        if (grazers >= 50 && grazers / 10 > highest) { highest = grazers / 10; note(GardenNote.MANY, grazers) }
        val g = oldestLine; if (g / 10 > lately[GardenNote.LINE].coerceAtLeast(0)) { note(GardenNote.LINE, g / 10 * 10); lately[GardenNote.LINE] = g / 10 }
        var w = 0f; for (c in water) w += c; if (w < CELLS * CELLS * .24f && start != DESERT && d - lately[GardenNote.DRY] > 20) note(GardenNote.DRY)
        if (d % 10 == 0) { marks[d] = mark(); if (marks.size > 200) marks.remove(marks.keys.first()) }
        for (t in GardenTask.entries) if (done and t.bit == 0 && t.reached(this)) { done = done or t.bit; note(GardenNote.TASK, t.ordinal) }
    }

    /** One number for everything that lives here just now. */
    fun mark(): Int {
        var h = -2128831035
        fun add(v: Int) { h = (h xor v) * 16777619; h = h xor (h ushr 15) }
        add(time); add(plants); add(grazers); add(hunters)
        for (i in 0 until PLANTS) if (pk[i] != 0) { add(px[i].toRawBits()); add(pm[i].toRawBits()) }
        for (i in 0 until BEINGS) if (kind[i] != 0) { add(id[i]); add(x[i].toRawBits()); add(y[i].toRawBits()); add(food[i].toRawBits()) }
        return h
    }

    private fun note(what: Int, a: Int = 0, b: Int = 0, who: String = "") {
        lately[what] = day; diary += GardenNote(day, what, a, b, who)
        if (diary.size > NOTES) { val i = diary.indexOfFirst { it.small }; diary.removeAt(if (i in 0 until NOTES - 20) i else 1) }
    }

    private fun forget() {
        val keep = HashSet<Int>()
        for (i in 0 until BEINGS) if (kind[i] != 0) { var k = kin[id[i]]; k?.let { keep += it.dad }; var up = 0; while (k != null && keep.add(k.id) && up++ < 40) k = kin[k.mum] }
        val young = next - KIN / 3
        kin.entries.removeAll { (n, _) -> n < young && n !in keep && n !in names }
    }

    /** From this one back over its mothers, as far as anybody remembers. */
    fun line(who: Int): List<GardenKin> = generateSequence(kin[who]) { kin[it.mum] }.take(60).toList()
    fun children(who: Int): List<GardenKin> = if (who <= 0) emptyList() else kin.values.filter { it.mum == who || it.dad == who }

    /** Runs whole days at once; [going] hears of each and may stop it. */
    inline fun run(days: Int, going: (Int) -> Boolean = { true }) { for (d in 1..days) { for (k in 0 until DAY) step(); if (!going(d)) return } }

    /** After everything was read back: the counts, from what stands there. */
    internal fun count() { plants = pk.count { it != 0 }; grazers = kind.count { it == GRAZER }; hunters = kind.count { it == HUNTER } }

    private val NAMED get() = 60
    private val NOTES get() = 260
}

/** Somebody who lives or lived here. [died] is -1 while they live. Times are steps. */
class GardenKin(val id: Int, val kind: Int, val mum: Int, val dad: Int, var born: Int, val gen: Int, val size: Float, val speed: Float, val sight: Float, val hue: Float) {
    var died = -1; var why = 0; var kids = 0
}

/** One line of the diary. */
class GardenNote(val day: Int, val what: Int, val a: Int = 0, val b: Int = 0, val who: String = "") {
    /** Given up first when the diary is full. */
    val small get() = what in SEASONS..SEASONS + 3 || what in RAINED..SOWN || what == HUNGRY || what == FEW_GRAZERS || what == FEW_HUNTERS || what == DRY || what == CHILD

    val words: String get() {
        fun many(n: Int, one: String) = if (n == 1) "one $one" else "$n ${one}s"
        val kind = if (a == Garden.HUNTER) "hunter" else "grazer"
        return when (what) {
            BEGUN -> "The garden began with ${many(a, "grazer")} and ${many(b, "hunter")}."
            NO_GRAZERS -> "The grazers died out on day $day."
            NO_HUNTERS -> "The hunters died out on day $day."
            SEASONS -> "Spring came. ${many(a, "grazer").cap()} and ${many(b, "hunter")} lived to see it."
            SEASONS + 1 -> "Summer came, with ${many(a, "grazer")} and ${many(b, "hunter")}."
            SEASONS + 2 -> "Autumn came, with ${many(a, "grazer")} and ${many(b, "hunter")}."
            SEASONS + 3 -> "Winter came. Little grows now for ${many(a, "grazer")}."
            HUNGRY -> "A hungry day: $a animals starved."
            FEW_GRAZERS -> if (a == 1) "Only one grazer is left." else "Only $a grazers are left."
            FEW_HUNTERS -> if (a == 1) "Only one hunter is left." else "Only $a hunters are left."
            MANY -> "$a grazers at once, more than ever before."
            LINE -> "The ${a}th generation was born."
            DRY -> "The ground is dry nearly everywhere."
            OLDEST -> "A ${if (b == Garden.HUNTER) "hunter" else "grazer"} died of old age after $a days, the longest life so far."
            RAINED -> "You let it rain."
            WARMED -> "You warmed the ground."
            BLEW -> "You made wind."
            SOWN -> "You sowed seeds."
            LET_IN -> if (b == 1) "You let in one $kind." else "You let in $b ${kind}s."
            NAMED -> "One of them is called $who now."
            LOST -> "$who ${when (b) { Garden.EATEN -> "was caught by a hunter"; Garden.HUNGER -> "died of hunger"; else -> "died of old age" }}, after $a ${if (a == 1) "day" else "days"}."
            CHILD -> "$who has a child."
            TASK -> "Done: ${GardenTask.entries.getOrNull(a)?.title.orEmpty()}."
            else -> ""
        }
    }
    private fun String.cap() = replaceFirstChar { it.uppercaseChar() }

    companion object {
        const val BEGUN = 0; const val NO_GRAZERS = 1; const val NO_HUNTERS = 2; const val SEASONS = 3; const val HUNGRY = 7; const val FEW_GRAZERS = 8; const val FEW_HUNTERS = 9; const val MANY = 10; const val LINE = 11; const val DRY = 12; const val OLDEST = 13
        const val RAINED = 14; const val WARMED = 15; const val BLEW = 16; const val SOWN = 17; const val LET_IN = 18; const val NAMED = 19; const val LOST = 20; const val CHILD = 21; const val TASK = 22
        const val KINDS = 23
        const val NAME = 24
        /** A name as it may stand in one line. */
        fun clean(t: String): String = t.filter { it >= ' ' && it != '\u007f' && it.category != CharCategory.FORMAT }.replace(Regex("\\s+"), " ").trim().let { s -> if (s.length <= NAME) s else s.take(NAME).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trim() }
    }
}

/** Something to try, without a clock and without losing. */
enum class GardenTask(val title: String, val note: String, /** Only in this beginning; -1: in any. */ val start: Int) {
    WHOLE("Three kinds for 100 days", "Plants, grazers and hunters all live, 100 days without a gap.", -1),
    WINTER("Through the winter", "25 grazers are still there when a winter ends.", -1),
    FRIEND("An old friend", "An animal with a name lives for 25 days.", -1),
    LINE("A long line", "Somebody of the 20th generation is born.", -1),
    SWIFT("Quick feet", "The grazers are 15 percent faster than on the first day.", -1),
    OASIS("The desert turns green", "As much green as 100 grown plants, in the desert.", Garden.DESERT),
    ISLAND("Two winters at sea", "All three kinds live on the island for 80 days.", Garden.ISLAND),
    SHORE("Twenty at the pond", "Twenty hunters live around the pond at once.", Garden.POND);

    val bit get() = 1 shl ordinal
    fun fits(g: Garden) = start < 0 || start == g.start

    /** How far it is: what there is, and what it takes. */
    fun far(g: Garden): Pair<Int, Int> = when (this) {
        WHOLE -> g.whole to 100
        WINTER -> g.grazers to 25
        FRIEND -> (g.names.keys.maxOfOrNull { n -> g.find(n).let { if (it < 0) 0 else g.age(it) / Garden.DAY } } ?: 0) to 25
        LINE -> g.oldestLine to 20
        SWIFT -> (if (g.grazers == 0) 0 else ((g.mean(Garden.GRAZER, g.speed) / g.first - 1) * 100).toInt().coerceAtLeast(0)) to 15
        OASIS -> g.green.toInt() to 100
        ISLAND -> g.whole to 80
        SHORE -> g.hunters to 20
    }
    fun reached(g: Garden): Boolean = fits(g) && (this != WINTER || g.day > 0 && g.day % Garden.YEAR == 0) && far(g).let { (a, b) -> a >= b }
}
