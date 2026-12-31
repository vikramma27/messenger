package app.relay.core

/** Something to manage in a sky. [x], [y], [r]: a place in it. */
class SkySpot(val x: Double, val y: Double, val r: Double)

sealed interface SkyGoal {
    /** So many of the thrown bodies go so many rounds around the body [about]; 0: around all that was there. */
    class Rounds(val about: Int, val rounds: Int, val bodies: Int = 1) : SkyGoal
    /** One thrown body goes through these, one after the other. */
    class Knots(val all: List<SkySpot>) : SkyGoal
    /** The body [who] is still there after so many seconds of the sky. */
    class Alive(val who: Int, val seconds: Int) : SkyGoal
    class Broken(val who: Int) : SkyGoal
    class Shines(val who: Int) : SkyGoal
    class Gone(val all: List<Int>) : SkyGoal
}

/**
 * [kind], [mass], [dye]: what is thrown. [home]: the patch from which it is thrown; null: from anywhere. [fastest]: how fast at most. [throws]: how often.
 * [few]: with so few throws the second star is earned, and within [soon] seconds the third; 0: when what was thrown is still there at the end.
 * [with]: throws are meant as seen from this body, for a moon.
 */
class SkyTask(
    val id: String, val title: String, val say: String, val kind: Int, val mass: Double, val dye: Int, val home: SkySpot?, val fastest: Double, val goal: SkyGoal,
    val throws: Int, val few: Int, val soon: Int, val wide: Double, val with: Int = 0, private val make: (Sky) -> Unit,
) {
    fun begin() = Sky().also(make)
    val stars get() = listOf("Do it", if (few == 1) "With one throw" else "With $few throws", if (soon == 0) "What you threw is still there" else "Within $soon seconds")
}

object SkyTasks {
    private fun star(s: Sky, mass: Double = 4e6, x: Double = 0.0, y: Double = 0.0, dye: Int = 1) = ReadySkies.star(s, mass, x, y, dye = dye)
    private fun planet(s: Sky, mass: Double, far: Double, at: Double, dye: Int) = ReadySkies.circle(s, 1, SkyKind.PLANET, mass, far, at, dye)
    private const val P = SkyKind.PLANET; private const val C = SkyKind.COMET

    val ALL = listOf(
        SkyTask("first", "Once around", "Throw a planet so that it goes once around the star.", P, 8e3, 4, null, 500.0, SkyGoal.Rounds(1, 1), 3, 1, 8, 430.0) { star(it) },
        SkyTask("far", "The far knot", "Throw a comet from the patch to the knot behind the star.", C, 20.0, 4, SkySpot(0.0, 430.0, 80.0), 260.0, SkyGoal.Knots(listOf(SkySpot(0.0, -430.0, 45.0))), 5, 1, 8, 540.0) { star(it) },
        SkyTask("ten", "Ten rounds", "Keep your planet alive for ten rounds around the star. Mind the other planet.", P, 8e3, 2, null, 500.0, SkyGoal.Rounds(1, 10), 3, 1, 50, 430.0) { star(it); planet(it, 2e4, 330.0, 200.0, 4) },
        SkyTask("break", "In pieces", "Throw your planet at the other one, so fast that it breaks.", P, 3e4, 0, SkySpot(0.0, 430.0, 90.0), 500.0, SkyGoal.Broken(2), 4, 1, 6, 540.0) { star(it); planet(it, 3e4, 300.0, 45.0, 6) },
        SkyTask("light", "Light a star", "Throw planets into the large one until it is heavy enough to shine.", P, 1.6e5, 1, SkySpot(0.0, 430.0, 90.0), 260.0, SkyGoal.Shines(1), 4, 2, 8, 540.0) { it.add(P, 5e5, 0.0, 0.0, 0.0, 0.0, 5); ReadySkies.circle(it, 1, SkyKind.MOON, 500.0, 240.0, 0.0, 2) },
        SkyTask("pair", "Around two suns", "Send a planet five times around both suns.", P, 3e3, 4, null, 500.0, SkyGoal.Rounds(0, 5), 4, 1, 80, 430.0) { ReadySkies.pair(it) },
        SkyTask("needle", "Through the needle", "Go between the two stars, then on through the knot behind them.", C, 20.0, 3, SkySpot(0.0, 430.0, 80.0), 300.0, SkyGoal.Knots(listOf(SkySpot(0.0, 0.0, 50.0), SkySpot(0.0, -420.0, 60.0))), 5, 1, 6, 540.0) { star(it, 3e6, -170.0, 60.0); star(it, 3e6, 170.0, -60.0, 7) },
        SkyTask("back", "There and back", "Send a comet through the upper knot, and let the star bring it home.", C, 20.0, 6, SkySpot(0.0, 380.0, 60.0), 300.0, SkyGoal.Knots(listOf(SkySpot(0.0, -300.0, 60.0), SkySpot(0.0, 380.0, 60.0))), 5, 1, 24, 480.0) { star(it) },
        SkyTask("hole", "Around the black hole", "Bend the comet's way around the black hole to the knot beside you.", C, 20.0, 1, SkySpot(-330.0, 420.0, 70.0), 420.0, SkyGoal.Knots(listOf(SkySpot(330.0, 420.0, 50.0))), 5, 1, 6, 530.0) { it.add(SkyKind.HOLE, 1.4e7, 0.0, 0.0, 0.0, 0.0, 5) },
        SkyTask("moon", "A moon of its own", "Give the planet a moon that goes around it five times.", SkyKind.MOON, 100.0, 1, null, 500.0, SkyGoal.Rounds(2, 5), 5, 1, 20, 440.0, with = 2) { star(it); planet(it, 1.2e5, 340.0, 60.0, 5) },
        SkyTask("both", "Two at once", "Two planets of yours, five rounds each, and they must not meet.", P, 8e3, 3, null, 500.0, SkyGoal.Rounds(1, 5, 2), 5, 2, 50, 430.0) { star(it) },
        SkyTask("save", "Save the planet", "A stranger is about to hit the small planet. Keep it alive for twenty seconds.", P, 6e4, 3, null, 500.0, SkyGoal.Alive(2, 20), 3, 1, 0, 560.0) { star(it); planet(it, 1e4, 200.0, 90.0, 4); it.add(P, 6e4, -520.0, -300.0, 90.0, 30.0, 0) },
        SkyTask("sweep", "Sweep the moons", "Throw a star past the planet so that all three moons are gone.", SkyKind.STAR, 2e6, 1, SkySpot(0.0, 460.0, 80.0), 300.0, SkyGoal.Gone(listOf(2, 3, 4)), 4, 1, 20, 560.0) { it.add(P, 3e5, 0.0, 0.0, 0.0, 0.0, 3); for (i in 0..2) ReadySkies.circle(it, 1, SkyKind.MOON, 300.0, 150.0 + i * 50, i * 130.0, 2 + i) },
        SkyTask("sling", "Slingshot to the far knot", "Alone, your comet cannot leave the star. Take speed from the heavy planet as it passes.", C, 20.0, 4, SkySpot(0.0, 480.0, 70.0), 115.0, SkyGoal.Knots(listOf(SkySpot(-420.0, -420.0, 90.0))), 6, 1, 14, 570.0) { star(it, 5e6, 0.0, 150.0); planet(it, 7.8e5, 330.0, 150.0, 5) },
    )
    fun of(id: String) = ALL.find { it.id == id }
}

/** One throw of a try: at which step, from where and how fast. */
@kotlinx.serialization.Serializable data class SkyThrow(val step: Long, val x: Float, val y: Float, val u: Float, val v: Float)

/** Somebody tries a task. The same throws at the same steps always end the same. */
class SkyTry(val task: SkyTask, val sky: Sky = task.begin()) {
    var state = OPEN; private set
    val throws = ArrayList<SkyThrow>()
    private val given = IntArray(sky.n) { sky.id[it] }
    private val ids = IntArray(task.throws); private val quarter = IntArray(task.throws); private val turned = IntArray(task.throws); private val reached = IntArray(task.throws)
    private var heard = sky.events

    val left get() = task.throws - throws.size
    /** The body from which throws are meant, or -1. */
    val base get() = if (task.with == 0) -1 else sky.at(task.with)

    fun allowed(x: Double, y: Double) = state == OPEN && left > 0 && !sky.full && task.home.let { h -> h == null || (x - h.x) * (x - h.x) + (y - h.y) * (y - h.y) <= h.r * h.r }

    /** [u] and [v] as seen from [base]. Gives the number of the body, 0 where it may not be thrown. */
    fun fling(x: Double, y: Double, u: Double, v: Double): Int {
        val fast = kotlin.math.sqrt(u * u + v * v); if (!allowed(x, y) || !(fast < 1e6)) return 0
        val k = if (fast > task.fastest * 1.000001) task.fastest / fast else 1.0; val b = base; val t = SkyThrow(sky.steps, x.toFloat(), y.toFloat(), (u * k).toFloat(), (v * k).toFloat())
        val id = sky.add(task.kind, task.mass, t.x.toDouble(), t.y.toDouble(), t.u + (if (b < 0) 0.0 else sky.vx[b]), t.v + (if (b < 0) 0.0 else sky.vy[b]), task.dye)
        if (id == 0) return 0
        ids[throws.size] = id; quarter[throws.size] = -1; throws += t; return id
    }

    private fun there(i: Int) = sky.at(ids[i])

    fun step() {
        if (state != OPEN) return
        sky.step()
        val g = task.goal
        when (g) {
            is SkyGoal.Rounds -> rounds(g)
            is SkyGoal.Knots -> for (t in 0 until throws.size) { val i = there(t); if (i < 0) continue; val k = g.all[reached[t]]; val px = sky.x[i] - k.x; val py = sky.y[i] - k.y; if (px * px + py * py < k.r * k.r) { reached[t]++; if (reached[t] == g.all.size) { state = DONE; break } } }
            is SkyGoal.Alive -> if (sky.at(g.who) < 0) state = LOST else if (sky.steps >= g.seconds * Sky.RATE) state = DONE
            is SkyGoal.Gone -> { var any = false; for (i in g.all.indices) if (sky.at(g.all[i]) >= 0) any = true; if (!any) state = DONE }
            is SkyGoal.Shines -> { val i = sky.at(g.who); if (i < 0) state = LOST else if (sky.kind[i] == SkyKind.STAR) state = DONE }
            is SkyGoal.Broken -> Unit
        }
        while (heard < sky.events) {
            val e = heard++ % Sky.EVENTS; val mine = when (g) { is SkyGoal.Broken -> g.who; is SkyGoal.Alive -> g.who; else -> continue }
            if (sky.one[e] != mine && sky.other[e] != mine || sky.what[e] == Sky.TURNS) continue
            if (g is SkyGoal.Broken && sky.what[e] == Sky.BREAK) state = DONE else if (g is SkyGoal.Alive) state = LOST
        }
        if (state == OPEN && g is SkyGoal.Broken && sky.at(g.who) < 0) state = LOST
        if (state == OPEN && g !is SkyGoal.Alive && left == 0) { var any = false; for (t in 0 until throws.size) if (there(t) >= 0) any = true; if (!any) state = LOST }
        if (state == OPEN && sky.steps >= LONG * Sky.RATE) state = LOST
    }

    private fun rounds(g: SkyGoal.Rounds) {
        var cx = 0.0; var cy = 0.0
        if (g.about != 0) { val i = sky.at(g.about); if (i < 0) { state = LOST; return }; cx = sky.x[i]; cy = sky.y[i] }
        else { var m = 0.0; for (k in given.indices) { val i = sky.at(given[k]); if (i >= 0) { m += sky.mass[i]; cx += sky.x[i] * sky.mass[i]; cy += sky.y[i] * sky.mass[i] } }; if (m == 0.0) { state = LOST; return }; cx /= m; cy /= m }
        var good = 0
        for (t in 0 until throws.size) {
            val i = there(t); if (i < 0) continue
            val px = sky.x[i] - cx; val py = sky.y[i] - cy; val q = if (px >= 0) (if (py >= 0) 0 else 3) else (if (py >= 0) 1 else 2)
            if (quarter[t] >= 0) when ((q - quarter[t] + 4) % 4) { 1 -> turned[t]++; 3 -> turned[t]-- }
            quarter[t] = q; if (kotlin.math.abs(turned[t]) >= 4 * g.rounds) good++
        }
        if (good >= g.bodies) state = DONE
    }

    /** How far it is, 0 to the number of [of]. */
    val done: Int get() = when (val g = task.goal) {
        is SkyGoal.Rounds -> { val all = IntArray(throws.size) { t -> if (there(t) < 0) 0 else minOf(kotlin.math.abs(turned[t]) / 4, g.rounds) }; all.sortDescending(); all.take(g.bodies).sum() }
        is SkyGoal.Knots -> next
        is SkyGoal.Alive -> (sky.steps / Sky.RATE).toInt().coerceAtMost(g.seconds)
        is SkyGoal.Gone -> g.all.count { sky.at(it) < 0 }
        else -> if (state == DONE) 1 else 0
    }
    val of: Int get() = when (val g = task.goal) { is SkyGoal.Rounds -> g.rounds * g.bodies; is SkyGoal.Knots -> g.all.size; is SkyGoal.Alive -> g.seconds; is SkyGoal.Gone -> g.all.size; else -> 1 }
    /** Which knot is the next one. Asked for every picture. */
    val next: Int get() { var b = 0; for (t in 0 until throws.size) if (there(t) >= 0 && reached[t] > b) b = reached[t]; return b }

    /** The three stars as bits: 1 it is done, 2 with few throws, 4 soon enough. */
    val stars: Int get() {
        if (state != DONE) return 0
        var all = true; for (t in 0 until throws.size) if (there(t) < 0) all = false
        return 1 + (if (throws.size <= task.few) 2 else 0) + (if (if (task.soon == 0) all && throws.isNotEmpty() else sky.steps <= task.soon * Sky.RATE) 4 else 0)
    }

    companion object {
        const val OPEN = 0; const val DONE = 1; const val LOST = 2
        /** Nobody waits longer than so many seconds of a sky. */ const val LONG = 240
        /** The same try again up to the step [to]: after the page was away. Nonsense ends it early. */
        fun again(task: SkyTask, throws: List<SkyThrow>, to: Long): SkyTry {
            val t = SkyTry(task); var k = 0; val end = to.coerceIn(0, LONG.toLong() * Sky.RATE)
            while (true) { while (k < throws.size && throws[k].step <= t.sky.steps) { val b = throws[k++]; t.fling(b.x.toDouble(), b.y.toDouble(), b.u.toDouble(), b.v.toDouble()) }; if (t.sky.steps >= end || t.state != OPEN) return t; t.step() }
        }
    }
}
