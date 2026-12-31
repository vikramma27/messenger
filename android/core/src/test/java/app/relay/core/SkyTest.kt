package app.relay.core

import java.util.Base64
import java.util.Random
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skies: how bodies pull, meet and break, the same on every phone; the text of a sky; and that every task can be done. */
class SkyTest {
    private fun sum(s: Sky, mass: Boolean = false): String { var a = 0L; for (i in 0 until s.n) { for (v in doubleArrayOf(s.x[i], s.y[i], s.vx[i], s.vy[i])) a = a * 31 + v.toRawBits(); if (mass) a = a * 31 + s.mass[i].toRawBits() }; return java.lang.Long.toHexString(a) }
    private fun Sky.run(steps: Int) = apply { repeat(steps) { step() } }
    private fun sky(id: String) = ReadySkies.of(id)!!.begin()
    private fun Sky.sane() { for (i in 0 until n) for (v in doubleArrayOf(x[i], y[i], vx[i], vy[i], mass[i], radius[i])) assertTrue("a number", v.isFinite()); for (g in 0 until dust) for (v in doubleArrayOf(dx[g], dy[g], du[g], dv[g])) assertTrue("a number of dust", v.isFinite()); assertTrue(n <= Sky.MOST && dust <= Sky.DUST) }

    @Test fun theSameOnEveryPhone() {
        // Worked out by another program on another machine, bit for bit.
        assertEquals("f9ed391fa8321dae", sum(sky("solar").run(12_800))); assertEquals("2681ba1e7d310c82", sum(sky("two").run(12_800)))
        assertEquals("b51cb564b6b7cbb5", sum(sky("eight").run(12_800))); assertEquals("26298cf2492f586d", sum(sky("ring").run(12_800)))
        val g = sky("galaxy"); assertEquals(-339.4570007324219, g.dx[7], 0.0); assertEquals(-244.48085021972656, g.dy[7], 0.0); assertEquals(-147.09246826171875, g.du[7], 0.0); assertEquals(121.69244384765625, g.dv[7], 0.0)
    }
    @Test fun whatBreaksBreaksTheSameEverywhere() {
        val t = play("break", listOf(doubleArrayOf(0.0, -36.0, 450.0, 44.0, -73.0))); assertEquals(SkyTry.DONE, t.state); assertEquals(203L, t.sky.steps)
        t.sky.run(1280); assertEquals(5, t.sky.n); assertEquals("3e601983d1cde0a", sum(t.sky, true))
    }
    @Test fun theEnergyStays() {
        for ((id, most) in listOf("solar" to 1e-5, "two" to 1e-5, "eight" to 1e-4, "ring" to 1e-5, "galaxy" to 5e-2)) {
            val s = sky(id); val e = s.energy(); val n = s.n; var worst = 0.0
            repeat(120) { s.run(640); worst = maxOf(worst, abs(s.energy() / e - 1)) }
            assertTrue("$id drifted by $worst", worst < most); assertEquals("$id lost none in ten minutes", n, s.n)
        }
    }
    @Test fun theSkiesThatAreReadyFitIn() { for (r in ReadySkies.ALL) { val s = r.begin(); s.sane(); assertNotNull(r.id, SkyText.read(SkyText.write(s))); assertTrue(r.title.isNotBlank() && r.about.isNotBlank()) }; assertEquals(6, ReadySkies.ALL.map { it.id }.toSet().size); assertNull(ReadySkies.of("nothing")) }

    // ---- meeting

    private fun Sky.all(): DoubleArray { val a = DoubleArray(3); for (i in 0 until n) { a[0] += mass[i]; a[1] += mass[i] * vx[i]; a[2] += mass[i] * vy[i] }; return a }
    @Test fun nothingIsLostWhenTwoMeet() {
        for (fast in listOf(10.0, 150.0, 900.0)) {
            val s = Sky(); s.add(SkyKind.PLANET, 3e4, 0.0, 0.0, 0.0, 0.0, 1); s.add(SkyKind.PLANET, 2e4, 60.0, 2.0, -fast, 0.0, 2); val a = s.all(); s.run(1500); val b = s.all()
            assertEquals(a[0], b[0], 1e-6); assertEquals(a[1], b[1], 1e-3); assertEquals(a[2], b[2], 1e-3); assertTrue("they met", s.events > 0)
            assertEquals("slow: one; fast: pieces", if (fast < 100) Sky.MERGE else Sky.BREAK, s.what[0])
        }
    }
    @Test fun whoBecomesWhat() {
        fun meet(a: Int, m: Double, b: Int, o: Double): Sky { val s = Sky(); s.add(a, m, 0.0, 0.0, 0.0, 0.0, 0); s.add(b, o, 25.0, 0.0, 0.0, 0.0, 1); return s.run(1) }
        meet(SkyKind.PLANET, 5e5, SkyKind.PLANET, 4e5).let { assertEquals(1, it.n); assertEquals("so heavy that it shines", SkyKind.STAR, it.kind[0]); assertEquals(Sky.TURNS, it.what[1]) }
        assertEquals("a comet is swallowed", SkyKind.STAR, meet(SkyKind.STAR, 4e6, SkyKind.COMET, 20.0).kind[0])
        assertEquals("a hole stays one", SkyKind.HOLE, meet(SkyKind.STAR, 9e6, SkyKind.HOLE, 5e6).kind[0])
        assertEquals("too heavy to shine", SkyKind.HOLE, meet(SkyKind.STAR, 1.3e7, SkyKind.STAR, 1.2e7).kind[0])
        assertEquals("two at the very same place", 1, Sky().apply { add(1, 1e4, 0.0, 0.0, 0.0, 0.0, 0); add(1, 1e4, 0.0, 0.0, 0.0, 0.0, 0) }.run(1).n)
    }
    @Test fun aFullSkyStaysWhole() {
        val r = Random(5)
        repeat(12) { round ->
            val s = Sky(); var k = 0
            while (!s.full && k++ < 500) { val kind = r.nextInt(5); val far = if (round % 2 == 0) 60.0 else 900.0; s.add(kind, SkyKind.MOST[kind] * (if (round > 8) 1.0 else r.nextDouble() + 0.01), r.nextGaussian() * far, r.nextGaussian() * far, r.nextGaussian() * 900, r.nextGaussian() * 900, r.nextInt(8)) }
            while (s.grain(r.nextGaussian() * 300, r.nextGaussian() * 300, 0.0, 0.0, r.nextInt(8))) Unit
            assertEquals(60, s.n); assertEquals(240, s.dust); assertEquals("there is no sixty-first", 0, s.add(1, 1e4, 0.0, 0.0, 0.0, 0.0, 0)); assertFalse(s.grain(0.0, 0.0, 0.0, 0.0, 0))
            repeat(20) { s.run(128); s.sane() }
        }
    }
    @Test fun theHeaviestAndFastestExplodeIntoNothing() {
        val s = Sky(); for (i in 0 until 60) s.add(SkyKind.HOLE, Sky.HEAVIEST, i * 40.0 - 1200, (i % 7) * 60.0, if (i % 2 == 0) Sky.FASTEST else -Sky.FASTEST, 0.0, i); repeat(60) { s.run(64); s.sane() }
    }
    @Test fun nonsenseIsNotPutIn() {
        val s = Sky(); val no = Double.NaN; val far = Double.POSITIVE_INFINITY
        for (m in listOf(no, far, 0.0, -1.0, 2e10)) assertEquals(0, s.add(1, m, 0.0, 0.0, 0.0, 0.0, 0)); for (p in listOf(no, far, 30_000.0)) { assertEquals(0, s.add(1, 1e4, p, 0.0, 0.0, 0.0, 0)); assertEquals(0, s.add(1, 1e4, 0.0, 0.0, 0.0, p, 0)); assertFalse(s.grain(p, 0.0, 0.0, 0.0, 0)) }
        assertEquals(0, s.add(9, 1e4, 0.0, 0.0, 0.0, 0.0, 0)); assertEquals(0, s.add(-1, 1e4, 0.0, 0.0, 0.0, 0.0, 0)); assertEquals(0, s.n)
        s.take(77); s.paint(77, 1); s.run(10); assertEquals("an empty sky goes on", 10L, s.steps); assertEquals(-1, s.heaviest())
    }
    @Test fun whatFliesOutIsLetGo() { val s = Sky(); s.add(1, 1e4, 29_990.0, 0.0, 4_000.0, 0.0, 0); s.run(4); assertEquals(0, s.n); assertEquals(Sky.GONE, s.what[0]) }
    @Test fun lookingAheadIsWhatHappens() {
        val s = sky("two"); val a = Sky(); s.ahead(a); a.add(1, 1e4, 200.0, 90.0, -50.0, 90.0, 2); a.run(1500); assertEquals("the sky itself has not moved", 0L, s.steps)
        s.add(1, 1e4, 200.0, 90.0, -50.0, 90.0, 2); s.run(1500); assertEquals(sum(s), sum(a))
    }
    @Test fun stepsBack() {
        val s = sky("solar"); val p = SkyPast(4); assertFalse("nothing to go back to", p.back(s, 1)); p.mark(s); p.mark(s); assertEquals("the same moment is marked once", 1, p.count)
        val first = sum(s); s.run(64); p.mark(s); s.run(10); assertTrue(p.back(s, 32)); assertEquals("too near is passed over", first, sum(s)); assertEquals(0L, s.steps); s.run(640)
        val t = sky("two"); val q = SkyPast(4); repeat(10) { q.mark(t); t.run(64) }; assertEquals(4, q.count); var n = 0; while (q.back(t, 1)) n++; assertEquals(4, n); assertEquals(384L, t.steps)
        q.mark(t); q.forget(); assertFalse(q.back(t, 1)); val u = sky("two"); val o = SkyPast(4); o.mark(u); val was = u.n; u.add(1, 1e4, 300.0, 0.0, 0.0, 0.0, 0); assertTrue("a throw is taken back, however short ago", o.back(u, 999)); assertEquals(was, u.n)
    }

    // ---- as a text

    @Test fun aSkyComesBackTheSame() {
        val s = sky("solar").run(700); s.paint(s.id[2], 6); val t = SkyText.write(s); assertTrue("$t", t.all { it.isLetterOrDigit() || it in "._-" }); val a = SkyText.read(t)!!; val b = SkyText.read(t)!!
        assertEquals(s.n, a.n); assertEquals(6, a.dye[2]); assertEquals(t, SkyText.write(a)); a.run(5000); b.run(5000); assertEquals("both play on with the same", sum(a), sum(b)); assertEquals(s.dust, SkyText.read(t)!!.dust)
    }
    @Test fun theFullestSkyFitsIntoAMessage() {
        val s = Sky(); for (i in 0 until 60) s.add(i % 5, SkyKind.USUAL[i % 5], i * 90.0, -i * 80.0, i * 1.0, 3.0, i); for (i in 0 until 240) s.grain(i * 3.0, -i * 2.5, 100.0, -90.0, i)
        val t = SkyText.write(s); assertTrue("${t.length}", t.length <= WorldCard.SEED); SkyText.read(t)!!.let { assertEquals(60, it.n); assertEquals(240, it.dust); assertEquals(600.0, it.dx[200], 0.5) }
        val far = Sky(); far.grain(29_000.0, 0.0, 0.0, 0.0, 1); assertEquals("dust too far away stays behind", 0, SkyText.read(SkyText.write(far))!!.dust)
        val heavy = Sky(); for (i in 0..1) heavy.add(SkyKind.HOLE, 1e10, i * 3.0, 0.0, 5000.0, 0.0, 0); heavy.run(1); assertEquals("grown too heavy to be written, it is written as heavy as may be", Sky.HEAVIEST, SkyText.read(SkyText.write(heavy))!!.mass[0], 0.0)
    }
    private fun text(a: ByteArray) = "G1." + Base64.getUrlEncoder().withoutPadding().encodeToString(a) + "." + "%08x".format(CRC32().apply { update(a) }.value)
    private fun bytes(t: String) = Base64.getUrlDecoder().decode(t.split('.')[1])
    @Test fun whatIsNoSkyIsRefused() {
        val t = SkyText.write(sky("two")); assertNotNull(SkyText.read(t)); assertNotNull("made by hand, but well", SkyText.read(text(bytes(t))))
        for (bad in listOf("", "G1", "G1.", "G1..", "G1.%%.00000000", "hello", t.dropLast(1), t.drop(1), t + "0", t.replaceFirst("A", "B"), "G1." + "A".repeat(9_000) + ".00000000", t.uppercase())) assertNull(bad.take(40), SkyText.read(bad))
        val good = bytes(t); fun with(at: Int, vararg v: Int) = text(good.clone().also { a -> v.forEachIndexed { i, b -> a[at + i] = b.toByte() } })
        assertNull("sixty-one bodies", SkyText.read(with(0, 61))); assertNull("fewer than it says", SkyText.read(with(0, 9))); assertNull("a sixth kind", SkyText.read(with(2, 5))); assertNull("kind below nothing", SkyText.read(with(2, 255))); assertNull("a ninth dye", SkyText.read(with(3, 8))); assertNull(SkyText.read(with(4, 120)))
        assertNull("no number", SkyText.read(with(5, 0x7f, 0xc0, 0, 0))); assertNull("without end", SkyText.read(with(5, 0x7f, 0x80, 0, 0))); assertNull("lighter than nothing", SkyText.read(with(5, 0xbf, 0x80, 0, 0))); assertNull("a place that is no number", SkyText.read(with(9, 0x7f, 0xc0, 0, 0))); assertNull("too fast", SkyText.read(with(17, 0x47, 0xc3, 0x50, 0)))
        val r = Random(3); repeat(2_000) { val a = good.clone(); repeat(1 + r.nextInt(6)) { a[r.nextInt(a.size)] = r.nextInt(256).toByte() }; SkyText.read(text(a))?.run(40)?.sane() }
    }
    @Test fun aNewerSkySaysSo() { assertTrue(SkyText.newer("G2.abc.def")); assertTrue(SkyText.newer("G12.x")); for (t in listOf("", "G1.a.b", "G", "G2", "H2.a", "G99999.a", SkyText.write(sky("two")))) assertFalse(t, SkyText.newer(t)) }

    // ---- the tasks

    private fun play(id: String, throws: List<DoubleArray>, seconds: Int = 240): SkyTry {
        val t = SkyTry(SkyTasks.of(id)!!); var k = 0
        while (t.state == SkyTry.OPEN && t.sky.steps < seconds * Sky.RATE) { while (k < throws.size && throws[k][0] <= t.sky.steps) { val a = throws[k++]; t.fling(a[1], a[2], a[3], a[4]) }; t.step() }
        return t
    }
    /** For each task one way to all of its three stars. */
    private val ways = mapOf(
        "first" to listOf(doubleArrayOf(0.0, -82.0, 26.0, 30.0, -223.0)), "far" to listOf(doubleArrayOf(0.0, -70.0, 430.0, 125.0, -227.0)), "ten" to listOf(doubleArrayOf(0.0, 7.0, -80.0, -197.0, 83.0)),
        "break" to listOf(doubleArrayOf(0.0, -39.0, 469.0, -3.0, -47.0)), "light" to listOf(doubleArrayOf(0.0, 29.0, 413.0, 25.0, -45.0), doubleArrayOf(64.0, 32.0, 358.0, -8.0, -111.0)), "pair" to listOf(doubleArrayOf(0.0, -156.0, 77.0, 110.0, 141.0)),
        "needle" to listOf(doubleArrayOf(0.0, 51.0, 400.0, -20.0, -262.0)), "back" to listOf(doubleArrayOf(0.0, 37.0, 408.0, -87.0, 27.0)), "hole" to listOf(doubleArrayOf(0.0, -285.0, 415.0, 394.0, 60.0)), "moon" to listOf(doubleArrayOf(0.0, 174.0, 270.0, -68.0, -14.0)),
        "both" to listOf(doubleArrayOf(0.0, -29.0, -74.0, 179.0, -29.0), doubleArrayOf(64.0, -104.0, -22.0, -14.0, 217.0)), "save" to listOf(doubleArrayOf(0.0, 90.0, 254.0, -341.0, -21.0)), "sweep" to listOf(doubleArrayOf(0.0, 16.0, 429.0, 21.0, -59.0)), "sling" to listOf(doubleArrayOf(0.0, -50.0, 495.0, 109.0, -27.0)),
    )
    @Test fun everyTaskCanBeDoneWithThreeStars() {
        assertTrue(SkyTasks.ALL.size >= 12); assertEquals(SkyTasks.ALL.map { it.id }.toSet(), ways.keys)
        for (t in SkyTasks.ALL) { val a = play(t.id, ways.getValue(t.id)); assertEquals("${t.id} is done", SkyTry.DONE, a.state); assertEquals("${t.id} with all stars, after ${a.sky.steps} steps", 7, a.stars); assertEquals(a.of, a.done); assertEquals("${t.id} used every throw meant", ways.getValue(t.id).size, a.throws.size) }
    }
    @Test fun aHandNeedNotBeExact() {
        val r = Random(11)
        for (t in SkyTasks.ALL) {
            var good = 0; repeat(30) { val a = play(t.id, ways.getValue(t.id).map { w -> val k = 1 + (r.nextDouble() - 0.5) * 0.06; val turn = (r.nextDouble() - 0.5) * 0.06; doubleArrayOf(w[0], w[1] + r.nextInt(9) - 4, w[2] + r.nextInt(9) - 4, k * (w[3] - w[4] * turn), k * (w[4] + w[3] * turn)) }); if (a.state == SkyTry.DONE) good++ }
            assertTrue("${t.id}: $good of 30 a little beside it", good >= 10)
        }
    }
    @Test fun nothingIsDoneByWaiting() { for (t in SkyTasks.ALL) { val a = play(t.id, emptyList(), 30); assertEquals(t.id, if (t.id == "save") SkyTry.LOST else SkyTry.OPEN, a.state); assertEquals(0, a.stars) } }
    @Test fun theSlingshotNeedsThePlanet() {
        val t = SkyTasks.of("sling")!!; val r = Random(2)
        repeat(1_500) { val s = SkyTry(t); s.sky.take(2); val w = r.nextDouble() * 6.283; val far = r.nextDouble() * 68; val g = r.nextDouble() * 6.283; assertTrue(s.fling(far * kotlin.math.cos(w), 480 + far * kotlin.math.sin(w), 114 * kotlin.math.cos(g), 114 * kotlin.math.sin(g)) != 0); while (s.state == SkyTry.OPEN && s.sky.steps < 2_600) s.step(); assertTrue("without it, no way", s.state != SkyTry.DONE) }
    }
    @Test fun throwsHaveTheirRules() {
        val t = SkyTry(SkyTasks.of("far")!!); assertEquals("outside the patch", 0, t.fling(0.0, 0.0, 10.0, 0.0)); assertEquals("no number", 0, t.fling(0.0, 430.0, Double.NaN, 0.0)); assertEquals(0, t.fling(Double.NaN, 430.0, 0.0, 0.0)); assertEquals(5, t.left)
        val id = t.fling(0.0, 430.0, 3_000.0, 4_000.0); val i = t.sky.at(id); assertEquals("no faster than it may be", 260.0, hypot(t.sky.vx[i], t.sky.vy[i]), 0.01)
        val o = SkyTry(SkyTasks.of("first")!!); repeat(3) { assertTrue(o.fling(300.0 + 40 * it, 0.0, 0.0, 0.0) != 0) }; assertFalse(o.allowed(200.0, 0.0)); assertEquals(0, o.fling(200.0, 0.0, 0.0, 0.0)); while (o.state == SkyTry.OPEN) o.step(); assertEquals("all fell into the star", SkyTry.LOST, o.state); assertEquals(0, o.stars); val at = o.sky.steps; o.step(); assertEquals("over is over", at, o.sky.steps)
    }
    @Test fun nobodyWaitsForever() { val t = SkyTry(SkyTasks.of("first")!!); repeat(SkyTry.LONG * Sky.RATE + 5) { t.step() }; assertEquals(SkyTry.LOST, t.state) }
    @Test fun aTryGoesOnWhereItWas() {
        for (id in listOf("both", "moon", "light")) { val a = play(id, ways.getValue(id), 3); val b = SkyTry.again(a.task, a.throws.toList(), a.sky.steps); assertEquals(id, sum(a.sky), sum(b.sky)); assertEquals(a.done, b.done); assertEquals(a.state, b.state); repeat(4_000) { a.step(); b.step() }; assertEquals(a.state, b.state); assertEquals(sum(a.sky), sum(b.sky)) }
        val t = SkyTasks.of("far")!!; assertEquals("nonsense ends early", 0, SkyTry.again(t, List(9) { SkyThrow(-5, 9e9f, Float.NaN, 0f, 0f) }, Long.MAX_VALUE).throws.size)
    }
    @Test fun everyTaskSaysWhatToDo() { for (t in SkyTasks.ALL) { assertTrue(t.title.isNotBlank() && t.say.endsWith(".")); assertEquals(3, t.stars.toSet().size); assertTrue(t.few <= t.throws) }; assertNull(SkyTasks.of("nothing")) }
}
