package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import app.relay.worlds.NoPress
import app.relay.worlds.ShapeFft
import app.relay.worlds.ShapeHearing
import app.relay.worlds.ShapeInput
import app.relay.worlds.ShapeLook
import app.relay.worlds.ShapePaint
import app.relay.worlds.ShapePcm
import app.relay.worlds.ShapePress
import app.relay.worlds.ShapeScore
import app.relay.worlds.ShapeTake
import app.relay.worlds.ShapeTone
import app.relay.worlds.ShapeWorld
import app.relay.worlds.ShapesFilm
import app.relay.worlds.fits
import app.relay.worlds.inPlanes
import app.relay.worlds.pretended
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An encoder that keeps what it is given. [fails]: at which picture it gives up; -1 at the beginning. */
internal class FakePress(override val width: Int, override val height: Int, private val fails: Int = Int.MAX_VALUE, private val gate: CompletableDeferred<Unit>? = null) : ShapePress {
    val times = ArrayList<Long>(); val seen = ArrayList<Bitmap>(); var sound: ShapePcm? = null; var dropped = false; var ended = false; private var file: File? = null
    override fun begin(to: File, sound: ShapePcm?) { file = to; this.sound = sound; to.writeText("begun"); all += this; if (fails < 0) throw IOException("refused") }
    override fun picture(b: Bitmap, micros: Long) { if (times.size == fails) throw IOException("refused"); times += micros; if (times.size % 15 == 0) seen += b.copy(Bitmap.Config.ARGB_8888, false); if (times.size == 5) gate?.let { runBlocking { it.await() } } }
    override fun end() { file!!.writeText("a whole film"); ended = true }
    override fun drop() { dropped = true }
    companion object { val all = java.util.concurrent.CopyOnWriteArrayList<FakePress>() }
}

/** What the shapes hear, how they move, and that nothing in them flashes. */
@RunWith(RobolectricTestRunner::class)
class ShapesTest {
    private val dyes = intArrayOf(5, 1, 7, 3)
    private val looks = ShapeLook.entries.indices

    // ---- hearing

    private fun hear(rate: Int, seconds: Float, x: (Double) -> Double): List<ByteArray> {
        val out = ArrayList<ByteArray>(); val h = ShapeHearing(rate) { out += it.copyOf() }
        val all = FloatArray((rate * seconds).toInt()) { x(it.toDouble() / rate).toFloat() }; var at = 0
        while (at < all.size) { val n = minOf(1_000 + at % 77, all.size - at); h.take(all.copyOfRange(at, at + n), n); at += n } // pieces of any length
        return out
    }
    private fun tone(f: Double, loud: Double = 0.5) = { t: Double -> loud * sin(2 * PI * f * t) }
    private fun ByteArray.at(i: Int) = ShapeTone.of(this, i)

    @Test fun theTransformIsRight() {
        val n = 64; val re = FloatArray(n) { (0.3 + sin(2 * PI * 5 * it / n) + 0.5 * kotlin.math.cos(2 * PI * 9 * it / n)).toFloat() }; val im = FloatArray(n); val want = Array(n) { k -> var a = 0.0; var b = 0.0; for (i in 0 until n) { a += re[i] * kotlin.math.cos(2 * PI * k * i / n); b -= re[i] * sin(2 * PI * k * i / n) }; a to b }
        ShapeFft(n).run(re, im); for (k in 0 until n) { assertEquals("$k", want[k].first, re[k].toDouble(), 1e-3); assertEquals("$k", want[k].second, im[k].toDouble(), 1e-3) }
        assertEquals(-32.0, im[5].toDouble(), 1e-2); assertEquals(16.0, re[9].toDouble(), 1e-2)
    }

    @Test fun aKnownToneIsHeardInItsBand() {
        for (rate in listOf(48_000, 44_100, 16_000, 8_000)) {
            var before = -1
            for (f in listOf(70.0, 200.0, 600.0, 1_500.0, 3_300.0)) {
                val m = hear(rate, 1f, tone(f)).last(); val top = (0 until ShapeTone.BANDS).maxByOrNull { m.at(it) }!!
                assertTrue("$rate $f: band $top after $before", top > before); before = top; assertTrue("loud in it", m.at(top) > 0.8f)
                val group = if (f < 250) ShapeTone.BASS else if (f < 2_500) ShapeTone.MIDDLE else ShapeTone.TREBLE
                for (g in ShapeTone.BASS..ShapeTone.TREBLE) if (g == group) assertTrue("$rate $f hears $g: ${m.at(g)}", m.at(g) > 0.45f) else assertTrue("$rate $f does not hear $g: ${m.at(g)}", m.at(g) < m.at(group) * 0.75f)
            }
        }
    }

    @Test fun sixtyMomentsASecondWhateverTheRate() { for (rate in listOf(8_000, 11_025, 22_050, 44_100, 48_000, 96_000)) assertEquals("$rate", 180, hear(rate, 3f, tone(440.0)).size) }

    @Test fun silenceAndTheHissOfARoomAreNothing() {
        assertTrue(hear(48_000, 1f) { 0.0 }.all { m -> m.all { it.toInt() == 0 } }); val r = java.util.Random(3)
        assertTrue("hiss", hear(48_000, 1f) { r.nextGaussian() * 0.0002 }.all { it.at(ShapeTone.LOUD) < 0.1f && it.at(ShapeTone.BEAT) == 0f })
    }

    @Test fun aQuietPieceMovesAsMuchAsALoudOne() {
        val loud = hear(48_000, 8f, tone(440.0, 0.8)).last(); val quiet = hear(48_000, 8f, tone(440.0, 0.03)).last()
        assertTrue("${quiet.at(ShapeTone.MIDDLE)}", quiet.at(ShapeTone.MIDDLE) > loud.at(ShapeTone.MIDDLE) * 0.7f)
    }

    private fun drum(every: Double) = { t: Double -> val x = t % every; 0.7 * sin(2 * PI * 65 * x) * kotlin.math.exp(-x * 14) }
    @Test fun aDrumIsABeatAndNeverMoreThanThreeInASecond() {
        val slow = hear(48_000, 6f, drum(0.5)).mapIndexedNotNull { i, m -> i.takeIf { m.at(ShapeTone.BEAT) > 0f } }
        assertTrue("two a second: $slow", slow.size in 10..13); slow.zipWithNext { a, b -> assertEquals(30f, (b - a).toFloat(), 3f) }
        for (every in listOf(0.05, 0.09, 0.14, 0.2)) { val fast = hear(48_000, 6f, drum(every)).mapIndexedNotNull { i, m -> i.takeIf { m.at(ShapeTone.BEAT) > 0f } }; fast.zipWithNext { a, b -> assertTrue("$every: ${b - a}", b - a >= ShapeTone.APART) } }
    }
    @Test fun aSteadyToneHasNoBeat() = assertTrue(hear(48_000, 4f, tone(90.0)).drop(60).all { it.at(ShapeTone.BEAT) == 0f })

    @Test fun theScoreFollowsThePlaceAndAJump() {
        val s = ShapeScore(); val m = ByteArray(ShapeTone.SIZE); val out = ByteArray(ShapeTone.SIZE); fun fill(from: Long, n: Int) { for (i in 0 until n) { m[0] = ((from + i) % 100).toByte(); s.add(m) } }
        assertFalse(s.get(0, out)); assertEquals("begin", 0L, s.turn()); s.begin(0); assertEquals(ShapeScore.ON, s.turn()); fill(0, 1_199); assertEquals(ShapeScore.ON, s.turn()); assertTrue(s.get(150, out)); assertEquals(50, out[0].toInt())
        assertFalse("far ahead", s.get(9_000, out)); assertEquals("nothing is heard where nothing is", 0, out[0].toInt()); assertEquals("so it begins there", 9_000L, s.turn())
        s.begin(8_990, 9_000); fill(8_990, 6_000); assertTrue(s.get(9_000 + 5_000, out)); assertEquals(0, out[0].toInt())
        assertFalse("what is long past is forgotten", s.get(9_000, out)); assertEquals("and read again", 9_000L, s.turn())
        s.begin(9_000); s.end(); s.close(); assertEquals(ShapeScore.ENOUGH, s.turn())
    }

    @Test fun theSoundOfAFilmFitsEveryEncoder() {
        val p = fits(ShapePcm(96_000, 6, ShortArray(6 * 960) { (it % 6 * 100).toShort() })); assertEquals(48_000, p.rate); assertEquals(2, p.channels); assertEquals(480, p.frames); assertEquals(0, p.data[0].toInt()); assertEquals(100, p.data[1].toInt())
        val same = ShapePcm(44_100, 1, ShortArray(10)); assertTrue(fits(same) === same)
    }

    // ---- the picture

    private fun moment(b: ByteArray, set: (Int) -> Float, look: Int, down: Boolean = false, x: Float = 0.5f, y: Float = 0.5f): ByteArray { for (i in 0 until ShapeTone.SIZE) b[i] = (set(i) * 255).toInt().toByte(); ShapeInput.write(b, look, down, x, y); return b }
    private fun band(i: Int) = when { i < 5 -> ShapeTone.BASS; i < 11 -> ShapeTone.MIDDLE; else -> ShapeTone.TREBLE }
    private fun paint(w: ShapeWorld, k: Int = 200): Bitmap { val b = Bitmap.createBitmap((w.w * k).toInt(), (w.h * k).toInt(), Bitmap.Config.ARGB_8888); ShapePaint(true).draw(Canvas(b), b.width, b.height, w, dyes); return b }
    private fun Bitmap.dots() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    /** The share of the dots that differ so that one sees it. */
    private fun differ(a: Bitmap, b: Bitmap): Float { val x = a.dots(); val y = b.dots(); return x.indices.count { i -> (0..2).sumOf { abs((x[i] shr 8 * it and 255) - (y[i] shr 8 * it and 255)) } > 60 }.toFloat() / x.size }

    @Test fun everyLookShowsBassMiddleTrebleBeatAndLoudness() {
        val b = ByteArray(ShapeInput.SIZE); val seen = ArrayList<String>()
        for (look in looks) {
            fun after(set: (Int) -> Float): Bitmap { val w = ShapeWorld(1f, 1.8f, false); repeat(90) { step -> w.step(moment(b, { i -> if (i == ShapeTone.BEAT && step != 60) 0f else set(i) }, look)) }; return paint(w) }
            val none = after { 0f }
            for ((name, g) in listOf("bass" to ShapeTone.BASS, "middle" to ShapeTone.MIDDLE, "treble" to ShapeTone.TREBLE)) { val d = differ(none, after { i -> if (i == g || i < 16 && band(i) == g) 1f else 0f }); seen += "$look $name $d"; assertTrue("${ShapeLook.entries[look]} shows the $name: $d", d > 0.004f) }
            val beat = differ(none, after { i -> if (i == ShapeTone.BEAT) 1f else 0f }); assertTrue("${ShapeLook.entries[look]} shows the beat: $beat", beat > 0.002f)
            val loud = differ(after { i -> if (i == ShapeTone.BEAT) 0f else 0.25f }, after { i -> if (i == ShapeTone.BEAT) 0f else 1f }); assertTrue("${ShapeLook.entries[look]} shows how loud it is: $loud", loud > 0.01f)
        }
        println(seen)
    }

    @Test fun aFingerBendsAndStirsEveryLook() {
        val b = ByteArray(ShapeInput.SIZE); val p = ByteArray(ShapeTone.SIZE)
        for (look in looks) {
            fun after(down: Boolean): Pair<ShapeWorld, Bitmap> { val w = ShapeWorld(1f, 1.8f, false); repeat(120) { i -> pretended(i, p); w.step(moment(b, { ShapeTone.of(p, it) }, look, down && i > 60, 0.35f + (i - 60) / 200f, 0.45f)) }; return w to paint(w) }
            val (w, a) = after(true); assertTrue("${ShapeLook.entries[look]}", differ(after(false).second, a) > 0.01f); w.bend(w.fx + 0.05f, w.fy); assertTrue("pushed aside", abs(w.bx - w.fx - 0.05f) + abs(w.by - w.fy) > 0.01f)
            repeat(240) { w.step(moment(b, { 0f }, look)) }; w.bend(0.4f, 0.8f); assertEquals("it lets go", 0.4f, w.bx, 0.001f)
        }
    }

    @Test fun theSameMomentsMakeTheSamePicture() {
        val b = ByteArray(ShapeInput.SIZE); val p = ByteArray(ShapeTone.SIZE); val w = ShapeWorld(1f, 1.8f, false); fun next(i: Int) { pretended(i, p); w.step(moment(b, { ShapeTone.of(p, it) }, i / 70 % looks.count(), i % 50 > 20, i % 90 / 90f, 0.4f)) }
        repeat(200) { next(it) }; val take = ShapeTake(w, dyes); for (i in 200 until 700) { next(i); take.add(b) }
        val again = take.again(); for (i in 0 until take.steps) take.step(again, i); assertTrue("dot by dot", paint(w).sameAs(paint(again)))
        val third = take.again(); for (i in 0 until take.steps - 30) take.step(third, i); assertFalse("and it moves", paint(w).sameAs(paint(third)))
    }

    @Test fun aTakeEndsAfterThirtySeconds() { val t = ShapeTake(ShapeWorld(1f, 2f, false), dyes); val b = ByteArray(ShapeInput.SIZE); repeat(5_000) { t.add(b) }; assertEquals(1_800, t.steps); assertEquals(30_000L, t.millis); assertTrue(t.full) }

    @Test fun strangePlacesAndDyesAreDrawnToo() {
        val b = ByteArray(ShapeInput.SIZE)
        for ((w, h) in listOf(1f to 1f, 3f to 1f, 1f to 3f)) for (look in looks) for (own in listOf(intArrayOf(), intArrayOf(99, -1), intArrayOf(0), IntArray(8) { it })) {
            val x = ShapeWorld(w, h, false); repeat(30) { x.step(moment(b, { 1f }, look, true, 1f, 0f)) }; val p = Bitmap.createBitmap((w * 60).toInt(), (h * 60).toInt(), Bitmap.Config.ARGB_8888); ShapePaint().draw(Canvas(p), p.width, p.height, x, own); assertNotEquals("something is there", 1, p.dots().distinct().size)
        }
    }

    // ---- no flashing

    private val light = DoubleArray(256) { val c = it / 255.0; if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4) }

    /**
     * The rule of the accessibility guidelines, taken more strictly: they count a flash as a pair of opposing changes of a tenth of the largest brightness over
     * a quarter of a small field, and allow three in a second. Here each of the small tiles of the whole picture has to keep to it by itself.
     */
    private fun mostFlashes(calm: Boolean, look: (Int) -> Int, sound: (Int, Int) -> Float): Float {
        val w = ShapeWorld(1f, 1.75f, calm); val b = ByteArray(ShapeInput.SIZE); val p = ShapePaint(true); val side = 20; val pic = Bitmap.createBitmap(160, 280, Bitmap.Config.ARGB_8888); val c = Canvas(pic); val tiles = 8 * 14
        val low = DoubleArray(tiles) { 9.0 }; val high = DoubleArray(tiles) { -9.0 }; val way = IntArray(tiles); val turns = Array(tiles) { ArrayList<Int>() }; val dots = IntArray(160 * 280)
        val frames = 30 * 6
        for (f in 0 until frames) {
            for (k in 0..1) { val i = f * 2 + k; w.step(moment(b, { sound(i, it) }, look(i))) }
            p.draw(c, 160, 280, w, intArrayOf(1, 7, 2)); pic.getPixels(dots, 0, 160, 0, 0, 160, 280)
            for (t in 0 until tiles) {
                var sum = 0.0; val x0 = t % 8 * side; val y0 = t / 8 * side
                for (y in y0 until y0 + side) for (x in x0 until x0 + side) { val d = dots[y * 160 + x]; sum += 0.2126 * light[d shr 16 and 255] + 0.7152 * light[d shr 8 and 255] + 0.0722 * light[d and 255] }
                val l = sum / side / side
                // A change counts when it goes a tenth back from the last extreme.
                if (way[t] >= 0) { high[t] = maxOf(high[t], l); if (high[t] - l >= 0.1) { way[t] = -1; low[t] = l; turns[t] += f } }
                if (way[t] <= 0) { low[t] = minOf(low[t], l); if (l - low[t] >= 0.1) { way[t] = 1; high[t] = l; turns[t] += f } }
            }
        }
        return turns.maxOf { l -> l.maxOfOrNull { f -> l.count { it in f until f + 30 } } ?: 0 } / 2f
    }

    @Test fun nothingFlashesMoreThanThreeTimesASecond() {
        // The worst that a sound could do: everything at once from nothing to all and back, at every speed, with as many beats as are let through.
        for (calm in listOf(false, true)) for (l in looks) for (half in listOf(2, 4, 6, 10, 15)) {
            val n = mostFlashes(calm, { l }) { i, at -> if (at == ShapeTone.BEAT) (if (i % ShapeTone.APART == 0) 1f else 0f) else if (i / half % 2 == 0) 1f else 0f }
            assertTrue("${ShapeLook.entries[l]}, calm $calm, every $half steps: $n flashes", n <= 3f)
        }
    }
    @Test fun changingTheLookAgainAndAgainDoesNotFlash() { val n = mostFlashes(false, { it / 12 % looks.count() }) { i, at -> if (at == ShapeTone.BEAT) (if (i % ShapeTone.APART == 0) 1f else 0f) else i / 8 % 2f }; assertTrue("$n", n <= 3f) }

    @Test fun brightnessFollowsOnlySoFast() {
        for (calm in listOf(false, true)) {
            val w = ShapeWorld(1f, 1f, calm); val b = ByteArray(ShapeInput.SIZE); var before = w.level.copyOf(); val r = java.util.Random(1)
            repeat(600) { w.step(moment(b, { r.nextInt(2).toFloat() }, 0)); for (i in 0 until ShapeTone.BEAT) assertTrue(w.level[i] - before[i] <= ShapeWorld.RISE / 60 + 1e-4f && before[i] - w.level[i] <= ShapeWorld.FALL / 60 + 1e-4f); before = w.level.copyOf() }
        }
    }
    @Test fun calmIsCalmer() {
        fun moved(calm: Boolean, look: Int): Float { val w = ShapeWorld(1f, 1.8f, calm); val b = ByteArray(ShapeInput.SIZE); val p = ByteArray(ShapeTone.SIZE); var sum = 0f; var last: Bitmap? = null; repeat(240) { i -> pretended(i, p); w.step(moment(b, { ShapeTone.of(p, it) }, look)); if (i % 12 == 0) { val x = paint(w, 100); last?.let { sum += differ(it, x) }; last = x } }; return sum }
        for (l in looks) { val calm = moved(true, l); val usual = moved(false, l); assertTrue("${ShapeLook.entries[l]}: $calm, $usual", calm < usual) }
    }

    // ---- the film

    private fun take(steps: Int = 120): ShapeTake { val w = ShapeWorld(1f, 1.8f, false); val b = ByteArray(ShapeInput.SIZE); val p = ByteArray(ShapeTone.SIZE); val t = ShapeTake(w, dyes); repeat(steps) { pretended(it, p); t.add(moment(b, { i -> ShapeTone.of(p, i) }, 0)) }; return t }
    private val to get() = File(ApplicationProvider.getApplicationContext<BenchApp>().cacheDir, "shapes.mp4")

    @Test fun theFilmShowsWhatWasSeen() = runBlocking {
        val t = take(); val f = FakePress(400, 720); var last = 0f; ShapesFilm.make(t, null, to, listOf({ f })) { assertTrue(it >= last); last = it }
        assertEquals(60, f.times.size); assertEquals(1f, last); f.times.zipWithNext { a, b -> assertTrue(b - a in 33_332L..33_334L) }; assertTrue(f.ended && f.dropped && to.exists())
        val w = t.again(); for (i in 0 until 30) t.step(w, i); val b = Bitmap.createBitmap(400, 720, Bitmap.Config.ARGB_8888); ShapePaint(true).draw(Canvas(b), 400, 720, w, dyes); assertTrue("the picture after half a second", b.sameAs(f.seen.first()))
    }

    @Test fun anEncoderThatRefusesIsFollowedByAnother() = runBlocking {
        val a = FakePress(400, 720, -1); val b = FakePress(272, 480, 7); val c = FakePress(208, 352); ShapesFilm.make(take(), null, to, listOf({ a }, { b }, { throw IllegalStateException("no such") }, { c })) {}
        assertTrue("each is given back", a.dropped && b.dropped && c.dropped); assertEquals("the last one has all", 60, c.times.size); assertEquals("a whole film", to.readText())
        assertTrue(runCatching { ShapesFilm.make(take(), null, to, listOf({ FakePress(400, 720, -1) })) {} }.exceptionOrNull() is NoPress); assertFalse("no half file", to.exists())
        assertTrue(runCatching { ShapesFilm.make(take(), null, to, emptyList()) {} }.exceptionOrNull() is NoPress)
    }

    @Test fun aFilmThatIsStoppedLeavesNothing() = runBlocking {
        val gate = CompletableDeferred<Unit>(); val f = FakePress(400, 720, gate = gate); val began = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { ShapesFilm.make(take(), null, to, listOf({ f })) { began.complete(Unit) } }
        began.await(); job.cancel(); gate.complete(Unit); job.cancelAndJoin(); assertTrue(f.dropped); assertFalse(f.ended); assertFalse(to.exists())
    }

    @Test fun theFilmHasTheShapeOfThePicture() {
        for ((w, h) in listOf(1f to 2.16f, 2.16f to 1f, 1f to 1f, 1f to 1.6f)) for (s in listOf(720, 480, 352)) { val (x, y) = ShapesFilm.size(w, h, s); assertTrue(x % 16 == 0 && y % 16 == 0); assertEquals(w / h, x.toFloat() / y, 0.05f * w / h) }
    }

    @Test fun coloursForAnEncoderThatIsHandedTheDots() {
        val w = 4; val h = 2; val y = ByteBuffer.allocate(12); val uv = ByteBuffer.allocate(8); val v = uv.duplicate().apply { position(1) }.slice()
        inPlanes(IntArray(8) { if (it % 4 < 2) 0xFFFFFFFF.toInt() else 0xFFFF0000.toInt() }, w, h, y, 6, 1, uv, 4, 2, v, 4, 2)
        assertEquals(235, y.get(0).toInt() and 255); assertEquals(82, y.get(2).toInt() and 255); assertEquals("the second row begins after its gap", 235, y.get(6).toInt() and 255); assertEquals(128, uv.get(0).toInt() and 255); assertEquals(128, uv.get(1).toInt() and 255); assertEquals(90, uv.get(2).toInt() and 255); assertEquals(240, uv.get(3).toInt() and 255)
    }
}
