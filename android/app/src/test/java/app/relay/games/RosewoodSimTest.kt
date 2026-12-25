package app.relay.games

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * The phone's simulation is the service's: the shots of cloud/test/carrom-shots.json were played by the service's own code
 * (cloud/test/carromshots.ts), and this phone comes to the same places after every step, to the last bit.
 */
class RosewoodSimTest {
    @Serializable private class Line(val name: String, val xy: List<Int>, val on: String, val shot: List<Int>, val end: List<Int>, val left: String, val fell: List<Int>, val first: Int, val steps: Int, val sum: String)

    private val lines = Json.decodeFromString<List<Line>>(generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "cloud/test/carrom-shots.json") }.first { it.isFile }.readText())
    private fun shot(l: Line) = RoseShot(l.xy.toIntArray(), BooleanArray(19) { l.on[it] == '1' }, l.shot[0], l.shot[1], l.shot[2], l.shot[3], l.shot[4], l.shot[5] == 1)

    @Test fun everyShotOfTheServiceEndsTheSameBitForBit() {
        assertTrue("${lines.size}", lines.size >= 60)
        for (l in lines) {
            var h = 0x811c9dc5.toInt()
            fun add(v: Double) {
                val bits = (v + 0.0).toRawBits() // no zero with a sign
                h = (h xor (bits ushr 32).toInt()) * 16777619
                h = (h xor bits.toInt()) * 16777619
            }
            val e = RosewoodSim.play(shot(l), RoseTrack()) { x, y -> for (i in x.indices) { add(x[i]); add(y[i]) } }
            assertEquals(l.name, l.steps, e.steps)
            assertEquals(l.name, l.fell, e.fell)
            assertEquals(l.name, l.first, e.first)
            assertEquals(l.name, l.left, e.on.joinToString("") { if (it) "1" else "0" })
            assertArrayEquals(l.name, l.end.toIntArray(), e.xy)
            assertEquals("${l.name}: some place on the way differs", l.sum, Integer.toHexString(h).padStart(8, '0'))
        }
    }

    @Test fun whatIsRememberedForTheEyesFollowsTheShot() {
        for (l in lines) {
            val t = RoseTrack()
            val s = shot(l)
            val e = RosewoodSim.play(s, t)
            for (i in 0 until ROSE_COINS) if (s.on[i]) {
                assertEquals(l.name, l.xy[2 * i].toFloat(), t.x(i, 0f), 0f)
                assertEquals(l.name, e.on[i], t.fellAt[i] < 0)
                // at its end the picture stands where the service says, to a tenth of a millimetre (two coins are moved apart by less)
                if (e.on[i]) assertTrue("${l.name} $i", abs(t.x(i, e.steps.toFloat()) - e.xy[2 * i]) < 120 && abs(t.y(i, 1e9f) - e.xy[2 * i + 1]) < 120)
            }
            assertTrue(l.name, t.hits.all { it.step in 1..e.steps && it.hard >= 0f })
            assertTrue(l.name, (e.first >= 0) == t.hits.any { !it.wall })
        }
    }

    @Test fun aSideAndBack() {
        for (side in 0..3) for ((r, a) in listOf(0f to 0f, 1200f to -25260f, -33000f to 34000f)) {
            val x = boardX(side, r, a); val y = boardY(side, r, a)
            assertEquals(r, rightOf(side, x, y), 0f); assertEquals(a, aheadOf(side, x, y), 0f)
        }
        assertEquals(listOf(0, 2), listOf(sideOf(0, 2), sideOf(1, 2)))
        assertEquals(25260f, boardY(0, 0f, -25260f), 0f)
        assertEquals(-25260f, boardX(1, 0f, -25260f), 0f)
    }

    @Test fun aShotIsWorkedOutQuicklyEnoughToBeSeenAtOnce() {
        val s = lines.map(::shot)
        repeat(20) { s.forEach { RosewoodSim.play(it, RoseTrack()) } }
        val from = System.nanoTime()
        repeat(5) { s.forEach { RosewoodSim.play(it, RoseTrack()) } }
        val ms = (System.nanoTime() - from) / 1e6 / (5 * s.size)
        println("RosewoodSim: $ms ms a shot")
        assertTrue("$ms ms", ms < 4)
    }
}
