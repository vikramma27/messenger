package app.relay

import app.relay.ai.Received
import app.relay.ai.Tongues
import app.relay.ai.Understands
import app.relay.ai.follow
import app.relay.ui.Quieter
import app.relay.ui.NoiseFilter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The received voice on its way to the recogniser, somebody who goes on speaking, and the filter of the recorder. */
class FollowTest {
    private fun put(r: Received, x: ByteArray, rate: Int, channels: Int = 1) = r.put(ByteBuffer.wrap(x), x.size, rate, channels)

    @Test fun everyRateBecomesWhatTheRecogniserKnows() {
        for (rate in listOf(8_000, 16_000, 32_000, 44_100, 48_000)) { val r = Received(); put(r, ByteBuffer.allocate(rate * 2).order(ByteOrder.nativeOrder()).also { b -> repeat(rate) { b.putShort(16_384) } }.array(), rate); val out = FloatArray(15_990); assertEquals("$rate", out.size, r.read(out)); assertTrue("$rate", out.all { abs(it - 0.5f) < 0.001f }) }
        val two = Received(); put(two, ByteBuffer.allocate(48_000 * 4).order(ByteOrder.nativeOrder()).also { b -> repeat(48_000) { b.putShort(16_384); b.putShort(0) } }.array(), 48_000, 2); val out = FloatArray(1_600); two.read(out); assertEquals("both sides together", 0.25f, out[800], 0.001f)
    }
    @Test fun aVoiceStaysAVoiceAndHissDoesNotBecomeOne() {
        fun loud(hz: Int): Float { val r = Received(); put(r, ByteBuffer.allocate(96_000).order(ByteOrder.nativeOrder()).also { b -> repeat(48_000) { i -> b.putShort((sin(2 * PI * hz * i / 48_000) * 16_000).toInt().toShort()) } }.array(), 48_000); val o = FloatArray(12_800); r.read(o); return o.max() }
        assertTrue(loud(300) > 0.45f); assertTrue("${loud(15_800)}", loud(15_800) < 0.1f)
    }
    @Test fun whatWaitsTooLongIsLostAndCounted() { val r = Received(1); put(r, tone(1_500), 48_000); assertEquals(8_000L, r.lost); val o = FloatArray(16_000); assertEquals(16_000, r.read(o)); assertEquals("what came before anybody read is not held against the phone", 0L, r.lost); put(r, tone(1_500), 48_000); assertEquals(8_000L, r.lost) }
    @Test fun closingLetsWhoeverWaitsGo() { val r = Received(); var got = -1; val t = Thread { got = r.read(FloatArray(1_600)) }.apply { start() }; Thread.sleep(50); r.close(); t.join(5_000); assertEquals(0, got); put(r, tone(500), 48_000); assertEquals("nothing after it", 0, r.read(FloatArray(100))) }
    @Test fun thePlaceInTheirSoundIsNotMoved() { val r = Received(); val b = ByteBuffer.wrap(tone(10)); r.put(b, b.capacity(), 48_000, 1); assertEquals(0, b.position()); assertEquals(ByteOrder.BIG_ENDIAN, b.order()); r.put(b, 0, 0, 0) }

    /** [parts] of a tenth of a second of silence, and then the end. */
    private class Given(var parts: Int) : Tongues.Sound { override fun read(to: FloatArray): Int = if (parts-- > 0) to.size else 0; override fun close() = Unit }
    private class Script(val at: Map<Int, String>) : Understands {
        var n = 0; var begun = 0; var open = 0
        override fun begin(): Long { begun++; open++; return begun.toLong() }
        override fun push(session: Long, pcm: FloatArray, count: Int) = at[n++]?.encodeToByteArray()
        override fun finish(session: Long): ByteArray? = null
        override fun end(session: Long) { open-- }
    }
    @Test fun sentenceAfterSentence() = runBlocking {
        val s = Script(mapOf(1 to """[{"type":"partial","open":[{"text":"good"}]}]""", 3 to """[{"type":"commit","words":[{"text":"good"},{"text":"evening"}]}]""", 6 to """[{"type":"commit","words":[{"text":"again"}]}]""")); val out = ArrayList<String>()
        assertTrue(follow(s, Given(10)) { x, over -> out += if (over) "$x." else x }); assertEquals(listOf("good", "good evening.", "again."), out); assertEquals("each a recognition of its own", 3, s.begun); assertEquals("none stays open", 0, s.open)
    }
    @Test fun aLongTalkAndALongSilenceBeginAnew() = runBlocking {
        val talk = Script(mapOf(0 to """[{"type":"partial","open":[{"text":"on"}]}]""")); val out = ArrayList<String>(); follow(talk, Given(300)) { x, over -> out += "$x $over" }; assertEquals(listOf("on false", "on true"), out)
        val still = Script(emptyMap()); follow(still, Given(1_300)) { _, _ -> error("nobody spoke") }; assertEquals(3, still.begun); assertEquals(0, still.open)
    }
    @Test fun aRecogniserThatDoesNotBegin() = runBlocking { assertFalse(follow(object : Understands { override fun begin() = 0L; override fun push(session: Long, pcm: FloatArray, count: Int) = null; override fun finish(session: Long) = null; override fun end(session: Long) = error("none") }, Given(5)) { _, _ -> }) }

    private class Net(val works: Boolean = true) : NoiseFilter { val sets = ArrayList<Boolean>(); var gone = 0; override fun set(on: Boolean): Boolean { sets += on; return works }; override fun release() { gone++ } }
    @Test fun theFilterGoesOnOffAndWithTheRecording() {
        val n = Net(); var made = 0; val q = Quieter { made = it; n }; q.look { 7 }; assertEquals("not asked for", 0, made)
        q.want(true); q.look { null }; q.look { 0 }; assertEquals(0, made); q.look { 7 }; q.look { 8 }; assertEquals("once, for this recording", 7, made); q.want(false); q.want(true); assertEquals(listOf(true, false, true), n.sets); q.release(); assertEquals(1, n.gone); assertFalse(q.refused)
    }
    @Test fun aFilterThatDoesNotStartIsKnown() {
        val none = Quieter { null }; none.want(true); none.look { 7 }; assertTrue(none.refused)
        val deaf = Net(false); val q = Quieter { deaf }; q.want(true); q.look { 7 }; assertTrue(q.refused); assertEquals(1, deaf.gone)
        val late = Quieter { Net() }; late.want(true); repeat(Quieter.PATIENCE) { late.look { null } }; assertTrue("no number ever came", late.refused); Quieter { error("full") }.let { it.want(true); it.look { 1 }; assertTrue(it.refused) }
    }
}
