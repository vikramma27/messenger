package app.relay

import app.relay.calls.Once
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.webrtc.EncodedImage
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoEncoder
import org.webrtc.VideoFrame
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList

/** One encoder for all who get the same picture. The chip is a pretended one: it writes into every picture its own number and the one it builds on. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class OnceTest {
    private class Got(val n: Int, val on: Int, val key: Boolean, val at: Long)

    /** [on] of a key picture is -1: it builds on nothing. */
    private class Chip(private val slow: Long, private val broken: () -> Boolean) : VideoEncoder {
        var to: VideoEncoder.Callback? = null
        var size = 0 to 0
        @Volatile var gone = false
        @Volatile var rate = 0
        private var n = 0
        override fun initEncode(s: VideoEncoder.Settings, c: VideoEncoder.Callback): VideoCodecStatus { if (broken()) return VideoCodecStatus.ERROR; to = c; size = s.width to s.height; return VideoCodecStatus.OK }
        override fun release(): VideoCodecStatus { gone = true; return VideoCodecStatus.OK }
        override fun encode(f: VideoFrame, x: VideoEncoder.EncodeInfo): VideoCodecStatus {
            if (broken()) return VideoCodecStatus.ERROR
            if (slow > 0) Thread.sleep(slow)
            val key = n == 0 || x.frameTypes[0] == EncodedImage.FrameType.VideoFrameKey
            val b = ByteBuffer.allocateDirect(8).putInt(n).putInt(if (key) -1 else n - 1).apply { flip() }
            n++
            val i = EncodedImage.builder().setBuffer(b, null).setCaptureTimeNs(f.timestampNs).setEncodedWidth(size.first).setEncodedHeight(size.second)
                .setFrameType(if (key) EncodedImage.FrameType.VideoFrameKey else EncodedImage.FrameType.VideoFrameDelta).setRotation(f.rotation).createEncodedImage()
            to!!.onEncodedFrame(i, VideoEncoder.CodecSpecificInfo()); i.release()
            return VideoCodecStatus.OK
        }
        override fun setRateAllocation(a: VideoEncoder.BitrateAllocation, fps: Int): VideoCodecStatus { rate = a.sum; return VideoCodecStatus.OK }
        override fun getScalingSettings(): VideoEncoder.ScalingSettings = VideoEncoder.ScalingSettings.OFF
        override fun getImplementationName() = "pretended"
    }

    private val cuts = CopyOnWriteArrayList<List<Int>>()
    private inner class Look(private val w: Int, private val h: Int) : VideoFrame.Buffer {
        override fun getWidth() = w
        override fun getHeight() = h
        override fun toI420(): VideoFrame.I420Buffer? = null
        override fun retain() = Unit
        override fun release() = Unit
        override fun cropAndScale(x: Int, y: Int, cw: Int, ch: Int, sw: Int, sh: Int): VideoFrame.Buffer { cuts += listOf(x, y, cw, ch, sw, sh); return Look(sw, sh) }
    }

    private val chips = CopyOnWriteArrayList<Chip>()
    private var slow = 0L
    @Volatile private var broken = false
    private val once = Once { Chip(slow) { broken }.also { chips += it } }

    /** One connection: what it takes for its encoder, and what it gets from it. */
    private inner class Line(w: Int = 640, h: Int = 360, rate: Int = 500, codec: String = "H264", val slow: () -> Unit = {}) {
        val got = CopyOnWriteArrayList<Got>()
        val e = once.encoder(VideoCodecInfo(codec, emptyMap(), emptyList()))
        private var asks = true
        val began = e.initEncode(VideoEncoder.Settings(1, w, h, rate, 30, 1, false, VideoEncoder.Capabilities(false))) { i, _ ->
            val b = i.buffer.duplicate(); got += Got(b.getInt(0), b.getInt(4), i.frameType == EncodedImage.FrameType.VideoFrameKey, i.captureTimeNs); slow()
        }
        fun lost() { asks = true }
        fun take(f: VideoFrame): VideoCodecStatus = e.encode(f, VideoEncoder.EncodeInfo(arrayOf(if (asks) EncodedImage.FrameType.VideoFrameKey else EncodedImage.FrameType.VideoFrameDelta))).also { asks = false }
        /** Whether the other side can read all it got: it begins with a key picture, and every other one builds on the one before. */
        val whole get() = got.isNotEmpty() && got.first().key && got.zipWithNext().all { (a, b) -> b.key || b.on == a.n }
    }

    private var clock = 1_000_000_000L
    /** The camera gives [n] pictures, 33 ms apart; each connection gets each of them, a little apart from the others. */
    private fun film(lines: List<Line>, n: Int, real: Long = 2, w: Int = 1280, h: Int = 720) = repeat(n) {
        clock += 33_333_333
        lines.forEachIndexed { i, l -> val f = VideoFrame(Look(w, h), 90, clock + i * 1_000); l.take(f); f.release() }
        Thread.sleep(real)
    }
    private fun wait(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { check(System.currentTimeMillis() < end) { "timed out: $what" }; Thread.sleep(5) } }

    @Test fun sevenPeopleOneEncoder() {
        val lines = List(7) { Line() }
        assertTrue(lines.all { it.began == VideoCodecStatus.OK })
        film(lines, 60, 6)
        wait("all have all") { lines.all { it.got.size == 60 } }
        assertEquals("one encoder", 1, chips.size)
        assertEquals("each picture was made once", 60L, once.made.get())
        assertEquals("and handed over seven times", 420L, once.given.get())
        assertTrue(lines.all { it.whole })
        assertEquals("everybody gets the time of their own connection", lines.indices.map { it * 1_000L }, lines.map { it.got[5].at - lines[0].got[5].at })
        assertEquals(640 to 360, chips[0].size)
    }

    @Test fun whoComesLaterBeginsWithAPictureThatCanBeRead() {
        val early = List(3) { Line() }
        film(early, 30, 6)
        val late = Line()
        Thread.sleep(400)
        film(early + late, 30, 6)
        wait("all have theirs") { early.all { it.got.size == 60 } && late.got.isNotEmpty() }
        assertTrue(late.whole && early.all { it.whole })
        assertEquals("still one encoder", 1, chips.size)
    }

    /** When several lines lose something at once, one key picture serves them all; and a line that keeps losing cannot ask for one with every picture. */
    @Test fun whoLostSomethingIsHelpedOnceForAll() {
        val lines = List(5) { Line() }
        film(lines, 10, 6)
        val before = once.keys.get()
        lines.take(4).forEach { it.lost() }
        Thread.sleep(1_100)
        film(lines, 10, 6)
        wait("all have all") { lines.all { it.got.size == 20 } }
        assertEquals("one for all four", 1L, once.keys.get() - before)
        val then = once.keys.get()
        repeat(20) { lines[0].lost(); film(lines, 1, 6) }
        wait("all have all") { lines.all { it.got.size == 40 } }
        assertTrue("${once.keys.get() - then} key pictures in a tenth of a second of asking", once.keys.get() - then <= 1)
        assertTrue(lines.all { it.whole })
    }

    /** The encoder is behind: pictures are left out for everybody, and nobody gets one that builds on a picture they never had. */
    @Test fun aSlowEncoderLeavesPicturesOutForAll() {
        slow = 25
        val lines = List(4) { Line() }
        film(lines, 60, 5)
        Thread.sleep(400)
        assertTrue("some were left out: ${lines.map { it.got.size }}", lines.all { it.got.size in 5..59 })
        assertTrue(lines.all { it.whole })
    }

    @Test fun anotherSizeOrKindHasItsOwnEncoder() {
        val large = List(2) { Line(1280, 720) }; val small = List(3) { Line(320, 180) }; val other = Line(320, 180, codec = "VP8")
        film(large + small + other, 20, 8)
        wait("all have all") { (large + small + other).all { it.got.size == 20 } }
        assertEquals(3, chips.size); assertEquals(3, once.running)
        assertEquals(setOf(1280 to 720, 320 to 180), chips.map { it.size }.toSet())
        assertTrue((large + small + other).all { it.whole })
    }

    /** A picture of 1280 made three times smaller is 427 wide, one and a half times 853: the encoders know even sizes only. One column is cut off, nothing is squeezed, and it is still encoded once for all. */
    @Test fun anOddSizeIsEncodedOnceToo() {
        for ((w, even) in listOf(427 to 426, 853 to 852)) {
            chips.clear(); cuts.clear()
            val h = if (w == 427) 240 else 480
            val lines = List(7) { Line(w, h) }
            assertTrue("it is not refused: ${lines.map { it.began }}", lines.all { it.began == VideoCodecStatus.OK })
            film(lines, 20, 8, w, h)
            wait("all have all") { lines.all { it.got.size == 20 } }
            assertEquals("one encoder", 1, chips.size); assertEquals(even to h, chips[0].size); assertTrue(lines.all { it.whole })
            assertEquals("cut, not squeezed", setOf(listOf(0, 0, even, h, even, h)), cuts.toSet())
            lines.forEach { it.e.release() }
        }
        val both = List(2) { Line(641, 361) }; cuts.clear()
        film(both, 5, 8) // a camera picture of another size is made smaller as a whole
        wait("they have all") { both.all { it.got.size == 5 } }
        assertEquals(setOf(listOf(0, 0, 1280, 720, 640, 360)), cuts.toSet())
    }

    /** One connection stands still while it takes its picture, and others close at that moment: they wait for nobody else. Only its own closing waits until the picture is taken. */
    @Test fun whoLeavesWaitsForNobodyElse() {
        val inside = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        val still = Line(slow = { inside.countDown(); go.await(20, java.util.concurrent.TimeUnit.SECONDS) }); val others = List(3) { Line() }
        film(listOf(still) + others, 1) // who asks first is served by the thread of the encoder
        assertTrue("it stands in its picture", inside.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val left = java.util.concurrent.CountDownLatch(3)
        others.forEach { l -> Thread { l.e.release(); left.countDown() }.start() }
        assertTrue("the others are gone at once", left.await(3, java.util.concurrent.TimeUnit.SECONDS))
        val own = java.util.concurrent.CountDownLatch(1); Thread { still.e.release(); own.countDown() }.start()
        assertFalse("its own closing waits", own.await(300, java.util.concurrent.TimeUnit.MILLISECONDS))
        go.countDown()
        assertTrue("and goes on afterwards", own.await(3, java.util.concurrent.TimeUnit.SECONDS))
        wait("the encoder is given back") { once.running == 0 && chips.all { it.gone } }
    }

    /** Settings change by leaving and coming back at once: the encoder stays. When the last one is gone it is given back. */
    @Test fun theEncoderStaysWhileSomebodyNeedsItAndGoesWithTheLast() {
        val lines = List(2) { Line() }
        film(lines, 5, 6)
        lines[0].e.release()
        film(lines.drop(1), 5, 6)
        lines[1].e.release()
        val again = Line()
        Thread.sleep(400) // a key picture is made at most every 300 ms
        film(listOf(again), 5, 6)
        wait("it goes on") { again.got.size >= 1 && again.whole }
        assertEquals("the same encoder", 1, chips.size); assertFalse(chips[0].gone)
        val n = lines[0].got.size
        again.e.release()
        wait("given back") { chips[0].gone && once.running == 0 }
        assertEquals("whoever left gets nothing more", n, lines[0].got.size)
    }

    /** The chip does not work: every connection is told to use an encoder of its own, and nobody waits for pictures that never come. */
    @Test fun whenItDoesNotWorkEachHasItsOwnAgain() {
        broken = true
        val lines = List(3) { Line() }
        val said = CopyOnWriteArrayList<VideoCodecStatus>()
        repeat(10) { clock += 33_333_333; lines.forEach { l -> val f = VideoFrame(Look(1280, 720), 0, clock); said += l.take(f); f.release() }; Thread.sleep(20) }
        assertEquals("told so", VideoCodecStatus.FALLBACK_SOFTWARE, said.last())
        assertEquals("and a new connection at once too", VideoCodecStatus.FALLBACK_SOFTWARE, Line().began)
    }

    @Test fun theRateFollowsTheSlowerLineButNotBelowHalf() {
        val fast = Line(rate = 1_000); val slowLine = Line(rate = 1_000)
        film(listOf(fast, slowLine), 3, 10)
        fun set(l: Line, bits: Int) = l.e.setRateAllocation(VideoEncoder.BitrateAllocation(arrayOf(intArrayOf(bits))), 30)
        set(fast, 1_000_000); set(slowLine, 700_000)
        wait("the slower one counts") { chips[0].rate == 700_000 }
        set(slowLine, 100_000)
        wait("but not below half of the best") { chips[0].rate == 500_000 }
    }

    /** The camera films on while people come and go from other threads. */
    @Test fun peopleComeAndGoWhileItFilms() {
        val here = CopyOnWriteArrayList<Line>(); val all = CopyOnWriteArrayList<Line>()
        val people = List(5) { t -> Thread { repeat(4) { val l = Line(); all += l; here += l; Thread.sleep(500 + t * 40L); here -= l; l.e.release() } } }
        people.forEach { it.start() }
        while (people.any { it.isAlive }) film(here.toList(), 1, 4)
        assertEquals(20, all.size)
        assertTrue("everybody got pictures: ${all.map { it.got.size }}", all.all { it.got.isNotEmpty() })
        assertTrue("and none that cannot be read", all.all { it.whole })
        assertTrue("one encoder, or a second one after a moment without anybody: ${chips.size}", chips.size <= 2)
    }
}
