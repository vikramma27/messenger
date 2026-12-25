package app.relay.games

import app.relay.core.GameEvent
import app.relay.core.Seat
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import app.relay.core.Room as Table

/** A table of Rosewood as the service sent it (cloud/test/carromtables.ts writes them with the service's own code). */
@Serializable internal class RoseSheet(val name: String, val seed: Int, val seats: Int, val you: Int, val done: Boolean, val shown: Long, val before: JsonObject? = null, val view: JsonObject, val events: List<GameEvent> = emptyList()) {
    /** The table with this shot on it. */
    val after: Table get() = room(view, events, 2, if (done) "done" else "playing")
    /** The table before the shot. */
    val first: Table? get() = before?.let { room(it, emptyList(), 1, "playing") }
    private fun room(g: JsonObject, ev: List<GameEvent>, rev: Long, status: String) =
        Table("rose-$name", "carrom", "", 0, status, rev, List(seats) { Seat("a$it", bot = it != you, online = true) }, you, 2, 4, twist = true, game = g, events = ev)
}
internal val roseSheets: List<RoseSheet> by lazy {
    Json { ignoreUnknownKeys = true }.decodeFromString(generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "cloud/test/carrom-tables.json") }.first { it.isFile }.readText())
}
internal fun rose(name: String) = roseSheets.first { it.name == name }

/** What one answer of the service shows, and when, measured on tables the service really sent. */
@RunWith(RobolectricTestRunner::class) // the file of the board makes paths and brushes when it is first used
class RosewoodPlanTest {
    private val shots = roseSheets.filter { s -> s.events.any { it.type == "shot" } }

    /** The next turn's time never begins before this shot has been seen. The service reckons with the slowest phone: a hand that is shown, and the turn that passes on. */
    @Test fun theServiceWaitsAsLongAsThePhoneShows() {
        for (s in shots) {
            val paced = paced(s.after, s.first)
            val end = if (s.done) RosePlan.of(s.after).overAt else paced.script.length
            assertTrue("${s.name}: shown for $end ms, the service waits ${s.shown}", end in s.shown - 2200..s.shown + 60)
            val theirs = s.after.copy(you = (s.you + 1) % s.seats)
            val other = if (s.done) RosePlan.of(theirs).overAt else paced(theirs, s.first).script.length
            assertTrue("${s.name} for somebody else: $other ms, the service waits ${s.shown}", other in s.shown - 2200..s.shown + 60)
        }
    }

    @Test fun everyShotEndsAsTheServiceSays() {
        val o = Spot()
        for (s in shots) {
            val p = RosePlan.of(s.after)
            val now = RoseTable(s.view)
            for (ms in listOf(REST, p.length)) for (i in 0 until ROSE_COINS) {
                p.coin(i, ms, o)
                if (now.on[i]) { assertEquals("${s.name} $i", now.xy[2 * i].toFloat(), o.x, 0f); assertEquals("${s.name} $i", now.xy[2 * i + 1].toFloat(), o.y, 0f) }
                else { assertTrue("${s.name} $i hangs in a net", now.net[i] >= 0 && maxOf(abs(o.x), abs(o.y)) == NET); assertEquals(1f, o.alpha, 0f) }
            }
            // The phone's own shot comes to the places of the service before it takes them over.
            val end = p.track!!
            for (i in 0 until ROSE_COINS) if (now.on[i] && s.events.none { it.type == "back" && it.d.int("coin") == i }) {
                val step = p.step(p.restAt)
                assertTrue("${s.name} $i", abs(end.x(i, step) - now.xy[2 * i]) < 120 && abs(end.y(i, step) - now.xy[2 * i + 1]) < 120)
            }
        }
    }

    /** Nothing jumps: from the table before, through the shot, into the nets and back, each picture stands next to the last. */
    @Test fun nothingJumps() {
        val a = Spot(); val b = Spot()
        for (s in shots) {
            val p = RosePlan.of(s.after)
            val before = RoseTable(s.before!!)
            for (i in 0 until ROSE_COINS) {
                p.coin(i, 0, a)
                if (before.on[i]) { assertEquals("${s.name} $i begins where it lay", before.xy[2 * i].toFloat(), a.x, 0f); assertEquals("${s.name} $i", before.xy[2 * i + 1].toFloat(), a.y, 0f) }
                else assertEquals("${s.name} $i begins in its net", NET, maxOf(abs(a.x), abs(a.y)), 0f)
                var ms = 8L
                while (ms <= p.length + 8) {
                    p.coin(i, ms, b)
                    assertTrue("${s.name}: coin $i jumps ${hypot(b.x - a.x, b.y - a.y)} at $ms of ${p.length}", hypot(b.x - a.x, b.y - a.y) < 5200f)
                    assertTrue("${s.name}: coin $i is gone at $ms", b.alpha > 0f)
                    a.at(b.x, b.y); ms += 8
                }
            }
        }
    }

    @Test fun soundsFollowTheShot() {
        for (s in shots) {
            val p = RosePlan.of(s.after)
            assertTrue("${s.name}: ${p.beats.size} sounds", p.beats.size in 1..60)
            assertTrue(s.name, p.beats.all { it.at in 0..p.length && it.loud in 0f..1f && it.rate in 0.5f..2f })
            assertEquals("${s.name}: every coin that falls is heard", s.events.count { it.type == "pocket" || it.type == "foul" }, p.beats.count { it.sound == app.relay.R.raw.pocket })
            if (s.events.none { e -> e.type == "shot" && e.seat == s.you }) assertTrue("${s.name}: another's shot does not shake this phone", p.beats.none { it.tap != null && it.at < p.restAt })
        }
    }

    /** What a phone must survive: nonsense from the line, or a service that knows more than this app. */
    @Test fun nonsenseDoesNotStopTheTable() {
        val s = rose("covered")
        fun with(change: (JsonObject) -> JsonObject) = s.after.copy(events = s.events.map { if (it.type == "shot") GameEvent(it.type, it.seat, change(it.data.jsonObject)) else it })
        val o = Spot()
        fun plays(t: Table) { val p = RosePlan(t); for (i in 0 until ROSE_COINS) { var ms = 0L; while (ms < p.length + 50) { p.coin(i, ms, o); p.striker(ms, 0f, o); p.drawn(ms); ms += 97 } }; assertTrue(p.length < 60_000) }
        plays(with { JsonObject(emptyMap()) })
        plays(with { JsonObject(it - "from") })
        plays(with { JsonObject(it + ("power" to JsonPrimitive(99999)) + ("dy" to JsonPrimitive(-5)) + ("place" to JsonPrimitive(9_000_000))) })
        plays(with { JsonObject(it + ("from" to Json.parseToJsonElement("[40,1,1,-3,2,2,5]"))) })
        plays(s.after.copy(events = s.events + GameEvent("back", 7, Json.parseToJsonElement("""{"coin":99,"x":1,"y":1}""")) + GameEvent("something new", 0)))
        plays(s.after.copy(events = s.events.filter { it.type != "pocket" }))
        plays(s.after.copy(game = JsonObject(emptyMap())))
        assertEquals("without a table there is nothing to show", 0L, rosewoodScript(s.after.copy(game = null)).length)
        assertEquals("without news there is nothing to show", 0L, rosewoodScript(s.after.copy(events = emptyList())).length)
    }

    @Test fun whoLeavesTakesNothingFromTheBoard() {
        val s = rose("left")
        val p = RosePlan.of(s.after)
        assertTrue(p.quiet)
        assertTrue(p.length <= 1000)
    }

    // ---- the hand

    @Test fun theStrikerFindsTheNearestFreePlace() {
        val free = listOf(-21900, -5000, 1000, 1000, 6000, 21900)
        assertEquals(-21900f, nearestFree(free, -90000f), 0f)
        assertEquals(-5000f, nearestFree(free, -3000f), 0f)
        assertEquals(1000f, nearestFree(free, 900f), 0f)
        assertEquals(6000f, nearestFree(free, 4000f), 0f)
        assertEquals(7000f, nearestFree(free, 7000f), 0f)
        assertEquals("no list: the place itself", 500f, nearestFree(emptyList(), 500f), 0f)
    }

    /** Whatever the finger does, the service gets whole numbers it accepts. */
    @Test fun everyShotOfTheHandIsAllowed() {
        for (right in listOf(-1f, -0.95f, -0.2f, 0f, 0.0004f, 0.7f, 0.9486833f, 1f)) for (ahead in listOf(0f, 0.0001f, 0.316f, 0.5f, 1f)) for (power in listOf(-3, 0, 1, 57, 100, 180)) {
            val a = shootAction(1234.4f, right, ahead, power, false)
            val dx = a.int("dx"); val dy = a.int("dy")
            assertTrue("$right $ahead: $a", dy in 1..LONGEST && abs(dx) <= WIDEST * dy && a.int("power") in 1..100 && a.int("place") == 1234)
            assertTrue("no powder unless wanted", "powder" !in a)
        }
        assertTrue(shootAction(0f, 0f, 1f, 50, true).flag("powder"))
    }

    @Test fun theLiveAimIsOneSmallNumber() {
        for (place in listOf(-21900f, -8000f, 0f, 21900f)) for ((r, a) in listOf(-0.9f to 0.4f, 0f to 1f, 0.5f to 0.8f)) for (s in listOf(0f, 0.4f, 1f)) {
            val v = flickCode(place, r, a, s)
            assertTrue("$v", v in 0..32767)
            assertEquals(place, flickPlace(v), 400f)
            assertEquals(kotlin.math.atan2(r, a), flickAngle(v), 0.03f)
            assertEquals(s, flickStrength(v), 0.08f)
        }
    }

    /** The striker met the coin it was meant to meet; or one that it reaches within the same step of the simulation, too close to call. */
    private fun assertMet(what: String, side: Int, t: RoseTable, place: Float, dx: Float, dy: Float, meant: Int, met: Int) {
        if (meant == met) return
        assertTrue("$what: nothing was met instead of $meant", met >= 0)
        val l = hypot(dx, dy)
        fun way(i: Int): Float {
            val x = rightOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) - place
            val y = aheadOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) + BASE
            val along = (x * dx + y * dy) / l
            val reach = (COIN + DISC).toFloat()
            return along - kotlin.math.sqrt((reach * reach - (x * x + y * y - along * along)).coerceAtLeast(0f))
        }
        assertTrue("$what: $met was met after ${way(met)} instead of $meant after ${way(meant)}", abs(way(met) - way(meant)) < 500)
    }

    /** Somebody else's striker was drawn over a coin that lay in the middle of their line. The phone reckons the free places like the service, coin for coin. */
    @Test fun aWaitingStrikerLiesOnNoCoin() {
        var told = 0; var shut = 0
        for (s in roseSheets.filter { !it.done && it.name != "left" }) {
            val t = RoseTable(s.view); val seat = s.view.int("turn")
            val free = s.view.objs("legal").firstOrNull()?.ints("free") ?: continue
            assertEquals(s.name, free, freeOn(sideOf(seat, s.seats), t.xy, t.on))
            told++
        }
        assertTrue("$told tables with a list", told > 3)
        val touch = COIN + DISC
        for (s in roseSheets) for (side in 0..3) {
            val t = RoseTable(s.view); val free = freeOn(side, t.xy, t.on)
            for (want in -10..10) {
                val p = nearestFree(free, want * 2190f)
                if (p != want * 2190f) shut++
                for (i in 0 until ROSE_COINS) if (t.on[i]) assertTrue("${s.name}, side $side: on coin $i", hypot(rightOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) - p, aheadOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) + BASE) >= touch - 0.01)
            }
        }
        assertTrue("$shut places had a coin", shut > 5)
        // The hand of somebody else, before it takes the striker to its place.
        val o = Spot(); var seen = 0
        for (s in shots) {
            val before = RoseTable(s.first?.game ?: continue)
            val p = RosePlan.of(s.after.copy(you = (s.you + 1) % s.seats))
            if (!p.striker(0, 0f, o)) continue
            for (i in 0 until ROSE_COINS) if (before.on[i]) assertTrue("${s.name}: the hand stands on coin $i", hypot(before.xy[2 * i] - o.x, before.xy[2 * i + 1] - o.y) >= touch - 1)
            seen++
        }
        assertTrue("$seen hands", seen > 3)
    }

    /** "Aim at" keeps its word: the striker, sent there, meets this coin first; and it lists every coin that can be reached. */
    @Test fun aimedAtACoinTheStrikerMeetsIt() {
        var tried = 0
        for (s in roseSheets.filter { !it.done && it.name != "left" }) {
            val t = RoseTable(s.view)
            val seat = s.view.int("turn")
            val side = sideOf(seat, s.seats)
            val free = s.view.objs("legal").firstOrNull()?.ints("free") ?: continue
            for (want in listOf(-18000f, -4000f, 0f, 9000f, 21900f)) {
                val place = nearestFree(free, want)
                for (i in roseReach(side, seat, t, place)) {
                    val x = rightOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) - place
                    val y = aheadOf(side, t.xy[2 * i].toFloat(), t.xy[2 * i + 1].toFloat()) + BASE
                    val a = shootAction(place, x / hypot(x, y), y / hypot(x, y), 60, false)
                    val dx = a.int("dx").toFloat(); val dy = a.int("dy").toFloat(); val p = a.int("place").toFloat()
                    val end = RosewoodSim.play(RoseShot(t.xy, t.on, boardX(side, p, -BASE.toFloat()).toInt(), boardY(side, p, -BASE.toFloat()).toInt(), boardX(side, dx, dy).toInt(), boardY(side, dx, dy).toInt(), 60, false))
                    assertMet("${s.name} from $place", side, t, p, dx, dy, i, end.first)
                    tried++
                }
            }
        }
        assertTrue("$tried coins aimed at", tried > 100)
    }

    /** The line of the hints shows the way the striker really takes, a cushion included. */
    @Test fun theLongLineIsTheTruth() {
        var hits = 0; var cushions = 0
        for (s in roseSheets.filter { !it.done && it.name != "left" }) {
            val t = RoseTable(s.view); val seat = s.view.int("turn"); val side = sideOf(seat, s.seats)
            val free = s.view.objs("legal").firstOrNull()?.ints("free") ?: continue
            val way = RoseWay()
            for (n in -10..10) {
                val place = nearestFree(free, n * 2000f).let { kotlin.math.round(it) }
                val dx = n * 2500f; val dy = 10_000f; val l = hypot(dx, dy)
                way.look(side, t, place, dx / l, dy / l)
                if (way.hit < 0) continue
                val end = RosewoodSim.play(RoseShot(t.xy, t.on, boardX(side, place, -BASE.toFloat()).toInt(), boardY(side, place, -BASE.toFloat()).toInt(), boardX(side, dx, dy).toInt(), boardY(side, dx, dy).toInt(), 100, true))
                if (way.points == 2) { assertMet("${s.name} $n", side, t, place, dx, dy, way.hit, end.first); hits++ }
                else if (STRIKER !in end.fell || end.first >= 0) { cushions++; if (way.hit == end.first) hits++ }
            }
        }
        assertTrue("$hits ways looked at, $cushions over a cushion", hits > 60 && cushions > 5)
    }
}
