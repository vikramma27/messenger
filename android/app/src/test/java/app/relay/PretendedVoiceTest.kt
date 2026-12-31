package app.relay

import android.media.AudioFormat
import app.relay.calls.Pretended
import app.relay.calls.pretended
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The voice that a test lays in behind the microphone of a virtual phone. */
class PretendedVoiceTest {
    @Test fun aRealPhoneNeverSpeaksFromAFile() {
        val f = java.io.File.createTempFile("speech", ".raw").apply { writeBytes(byteArrayOf(1, 0, 2, 0, 3, 0)) }
        try {
            for (h in listOf("qcom", "tensor", "")) assertNull(h, app.relay.calls.Spoken.of(h, f.path) { true })
            assertNull("nobody asked for it", app.relay.calls.Spoken.of("ranchu", f.path) { false }); assertNull("no file", app.relay.calls.Spoken.of("ranchu", f.path + "x") { true })
            val b = java.nio.ByteBuffer.allocateDirect(10).order(java.nio.ByteOrder.nativeOrder())
            app.relay.calls.Spoken.of("ranchu", f.path) { true }!!.onBuffer(b, android.media.AudioFormat.ENCODING_PCM_16BIT, 1, 48_000, 10, 0)
            assertEquals("again and again", listOf(1, 2, 3, 1, 2), List(5) { b.getShort(it * 2).toInt() })
        } finally { f.delete() }
    }
    @Test fun aRealPhoneNeverSpeaksWithAPretendedVoice() {
        for (h in listOf("qcom", "s5e9945", "mt6989", "exynos2400", "tensor", "", "Ranchu2")) assertNull(h, pretended(h) { true })
        assertNull("nobody asked for it", pretended("ranchu") { false })
        assertEquals(500, pretended("ranchu") { it == "voice500" }); assertEquals(820, pretended("ranchu") { it == "voice820" })
    }

    private fun second(hz: Int, at: Long, channels: Int = 1): List<Int> {
        val x = Pretended(hz) { at }; val all = ArrayList<Int>()
        repeat(100) { val b = ByteBuffer.allocateDirect(480 * 2 * channels).order(ByteOrder.nativeOrder()); assertEquals("the time stays", 7L, x.onBuffer(b, AudioFormat.ENCODING_PCM_16BIT, channels, 48_000, b.capacity(), 7L)); b.clear(); while (b.hasRemaining()) all += b.getShort().toInt() }
        return all
    }

    @Test fun itSpeaksInTurnAndAtItsPitch() {
        val a = second(500, 1_000); assertEquals(48_000, a.size)
        assertTrue("loud enough: ${a.max()}", a.max() in 8_000..20_000); assertEquals("half waves of 500 hertz", 500.0, a.zipWithNext().count { (x, y) -> x < 0 && y >= 0 }.toDouble(), 12.0)
        assertTrue("the other one is silent meanwhile", second(820, 1_000).all { it == 0 }); assertTrue("and speaks then", second(820, 5_000).max() > 8_000); assertTrue(second(500, 5_000).all { it == 0 })
        val two = second(500, 1_000, 2); assertTrue("both sides the same", two.chunked(2).all { it[0] == it[1] })
    }
}
