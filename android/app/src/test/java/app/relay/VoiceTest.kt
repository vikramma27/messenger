package app.relay

import app.relay.calls.Meter
import app.relay.calls.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** From the sound to "who speaks": only the loudness leaves the place where the sound arrives. */
@RunWith(RobolectricTestRunner::class)
class VoiceTest {
    private val rate = 48_000

    /** [ms] of a tone this strong (0 to 1), as WebRTC hands it over: 10 ms at a time. */
    private fun sound(m: Meter, ms: Int, strength: Double, channels: Int = 1) {
        val n = rate / 100
        repeat(ms / 10) { r ->
            val b = ByteBuffer.allocateDirect(n * channels * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until n) { val x = (sin((r * n + i) * 2 * PI * 220 / rate) * strength * 32767).toInt().toShort(); repeat(channels) { b.putShort(x) } }
            b.rewind()
            m.onData(b.order(ByteOrder.BIG_ENDIAN), 16, rate, channels, n, 0) // whatever order the buffer comes with
        }
    }

    @Test fun twentyValuesASecondAndAsLoudAsItSounds() {
        for (channels in 1..2) {
            val all = ArrayList<Float>()
            val m = Meter { all += it }
            sound(m, 1_000, 0.5, channels)
            assertEquals(Voice.PACE, all.size)
            assertTrue("loud: $all", all.all { it > 0.9f })
            all.clear(); sound(m, 500, 0.05, channels); assertTrue("quiet speech: $all", all.all { it in 0.4f..0.7f })
            all.clear(); sound(m, 500, 0.001, channels); assertTrue("a quiet room: $all", all.all { it < 0.05f })
            all.clear(); sound(m, 500, 0.0, channels); assertTrue(all.all { it == 0f })
        }
    }

    @Test fun theBytesOfTheOwnMicrophoneCountTheSame() {
        val all = ArrayList<Float>()
        val m = Meter { all += it }
        val n = 480
        repeat(100) { r ->
            val b = ByteArray(n * 2)
            for (i in 0 until n) { val x = (sin((r * n + i) * 2 * PI * 220 / rate) * -0.5 * 32767).toInt(); b[i * 2] = x.toByte(); b[i * 2 + 1] = (x shr 8).toByte() }
            m.bytes(b, rate, 1)
        }
        assertEquals(20, all.size); assertTrue("$all", all.all { it > 0.9f })
    }

    @Test fun soundOfAnotherKindIsLeftAlone() {
        val all = ArrayList<Float>()
        val m = Meter { all += it }
        m.onData(ByteBuffer.allocateDirect(960), 8, rate, 1, 480, 0)
        m.onData(ByteBuffer.allocateDirect(0), 16, 0, 1, 0, 0)
        m.onData(ByteBuffer.allocateDirect(10), 16, rate, 1, 48_000, 0) // says more than it has
        assertTrue("$all", all.size <= 1)
    }

    @Test fun oneKnockIsNobodyAndAPauseBetweenTwoWordsIsStillThem() {
        val v = Voice()
        v.add(0.9f); v.add(0.9f); repeat(5) { v.add(0f) }
        assertFalse("a knock", v.speaks)
        repeat(3) { v.add(0.7f) }
        assertTrue(v.speaks)
        repeat(10) { v.add(0.02f) }; assertTrue("half a second between two words", v.speaks)
        repeat(6) { v.add(0.02f) }; assertFalse("silent", v.speaks)
    }

    @Test fun whoCannotBeHeardDoesNotSpeak() {
        val v = Voice()
        repeat(5) { v.add(0.7f, now = 1_000_000_000L) }
        v.look(1_500_000_000L); assertTrue(v.speaks)
        v.look(2_500_000_000L); assertFalse("nothing came for more than a second", v.speaks)
        repeat(5) { v.add(0.7f) }; assertTrue(v.speaks); v.rest(); assertFalse(v.speaks)
        v.add(0.7f); assertFalse("it begins anew", v.speaks)
    }

    @Test fun anEchoFromTheLoudspeakerIsNotOnesOwnVoice() {
        val v = Voice()
        repeat(20) { v.add(0.5f, Voice.ABOVE_ECHO) }; assertFalse(v.speaks)
        repeat(4) { v.add(0.8f, Voice.ABOVE_ECHO) }; assertTrue(v.speaks)
    }

    @Test fun whatIsDrawnGlidesFromOneValueToTheNext() {
        val v = Voice()
        assertEquals(0f, v.near(0f), 0f)
        v.add(0.2f, now = 0); v.add(0.6f, now = 50_000_000)
        assertEquals(0.6f, v.near(0f), 1e-6f); assertEquals(0.4f, v.near(0.5f), 1e-6f); assertEquals(0.2f, v.near(1f), 1e-6f); assertEquals(0f, v.near(7f), 0f)
        assertEquals(0.5f, v.since(75_000_000), 1e-3f); assertEquals(1f, v.since(900_000_000), 0f)
        repeat(500) { v.add((it % 10) / 10f) } // round and round: never outside
        for (b in 0..200) assertTrue(v.near(b * 0.7f) in 0f..1f)
    }
}
