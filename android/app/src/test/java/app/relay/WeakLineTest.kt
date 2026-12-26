package app.relay

import app.relay.calls.Reach
import app.relay.calls.WeakLine
import app.relay.calls.fitted
import app.relay.calls.rates
import app.relay.calls.stepped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When this phone's picture gets smaller, rests and comes back. A look every four seconds, as in a call. */
class WeakLineTest {
    private val line = WeakLine()
    private var t = 1_000L
    private val good = Reach(0.0, 0.1, 0, 1_800_000)
    private fun lossy(x: Double) = Reach(x, 0.2, 0, 1_800_000)
    /** Looks for [seconds]; gives the steps it went through. */
    private fun run(seconds: Int, way: () -> Reach): List<Int> { val all = ArrayList<Int>(); repeat(seconds / 4) { t += 4_000; if (line.look(t, way())) all += line.step }; return all }

    @Test fun aGoodLineChangesNothing() {
        assertEquals(emptyList<Int>(), run(600) { good })
        assertEquals("a little loss is ordinary", emptyList<Int>(), run(600) { lossy(0.06) })
        assertEquals("a relay far away is no weak line", emptyList<Int>(), run(600) { Reach(0.01, 0.7, 2_000_000, 1_800_000) })
        assertEquals(WeakLine.FULL, line.step)
    }

    @Test fun oneBadMomentIsNone() {
        var n = 0
        assertEquals(emptyList<Int>(), run(400) { if (n++ % 2 == 0) lossy(0.5) else good })
    }

    @Test fun thePictureGetsSmallerInStepsThenRestsAndComesBack() {
        assertEquals(listOf(1, 2, 3), run(40) { lossy(0.15) })
        assertEquals("it stays at rest, the voice goes on", emptyList<Int>(), run(120) { lossy(0.15) })
        val from = t
        val back = ArrayList<Pair<Int, Long>>()
        repeat(40) { t += 4_000; if (line.look(t, good)) back += line.step to (t - from) / 1000 }
        assertEquals(listOf(2, 1, 0), back.map { it.first })
        assertTrue("not before the line was good for 15 seconds: $back", back[0].second in 16..24)
        assertTrue("whole again within a minute: $back", back[2].second <= 60)
    }

    @Test fun aVeryBadLineRestsAtOnce() {
        assertEquals(listOf(WeakLine.REST), run(8) { lossy(0.45) })
    }

    @Test fun aNarrowLineLeavesRoomForTheVoice() {
        assertEquals(listOf(1), run(20) { Reach(0.0, 0.1, 400_000, if (line.step == 0) 1_800_000 else 810_000) })
        assertEquals(listOf(WeakLine.REST), run(20) { Reach(0.0, 0.1, 50_000, 810_000) })
    }

    @Test fun onALineAtTheEdgeItDoesNotComeAndGoAllTheTime() {
        // Whenever the picture is there, the line cannot carry it; without it the line is good.
        val steps = run(1_200) { if (line.step == WeakLine.REST) good else lossy(0.4) }
        val rises = steps.count { it != WeakLine.REST }
        assertTrue("in twenty minutes it came $rises times", rises in 5..20)
        val again = run(1_200) { if (line.step == WeakLine.REST) good else lossy(0.4) }
        assertTrue("and later at most once a minute: ${again.size / 2}", again.size / 2 <= 18)
    }

    @Test fun whoTurnsTheCameraOnIsTriedAtOnce() {
        run(8) { lossy(0.45) }
        line.again()
        assertEquals(2, line.step)
    }

    @Test fun everyStepIsLessAndTheVoiceIsNeverTouched() {
        for (people in 1..3) for (thrift in listOf(false, true)) for (want in listOf(0, 480, 120)) {
            val short = if (thrift) 360 else 720
            val r = fitted(rates(people, thrift), want, short)
            val all = (WeakLine.FULL until WeakLine.REST).map { stepped(r, it, short) }
            assertEquals(r.video, all[0].video)
            for ((a, b) in all.zipWithNext()) { assertTrue(b.video <= a.video && b.scale >= a.scale); assertEquals(a.sound, b.sound) }
            assertTrue("a picture of ${short / all.last().scale} lines is none", short / all.last().scale >= 143 || all.last().scale == r.scale)
        }
        assertTrue(stepped(rates(1, false), 2, 720).video < 400_000)
        // more people: never more for each, and all together no more than a good mobile line gives
        for (thrift in listOf(false, true)) for (n in 1..31) {
            assertTrue("$n", rates(n + 1, thrift).video <= rates(n, thrift).video && rates(n + 1, thrift).scale >= rates(n, thrift).scale)
            if (n < 8) assertTrue("$n: ${rates(n, thrift).video * n}", rates(n, thrift).video * n <= 1_800_000)
        }
    }
}
