package app.relay

import app.relay.ai.Tongue
import app.relay.ai.Tongues
import app.relay.calls.CaptionEars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A recogniser without a language file: it takes the sound it is given, and "understands" what the test says. */
class FakeEars : CaptionEars {
    @Volatile override var can = true
    val here: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().also { it += listOf("ta", "en") }
    /** So many numbers of sound came, and the loudest of them. */
    @Volatile var took = 0L
    @Volatile var top = 0f
    @Volatile var begun = 0
    @Volatile var ended = 0
    @Volatile var fails = false
    private var heard: (suspend (String, Boolean) -> Unit)? = null
    override fun has(t: Tongue) = t.code in here
    override suspend fun follow(t: Tongue, sound: Tongues.Sound, heard: suspend (String, Boolean) -> Unit): Boolean {
        begun++; if (fails) return false
        this.heard = heard
        val part = FloatArray(1_600)
        try { withContext(Dispatchers.IO) { while (sound.read(part) > 0) { took += part.size; top = maxOf(top, part.max()) } } } finally { ended++ }
        return true
    }
    suspend fun says(words: String, over: Boolean = true) = heard!!(words, over)
}

/** So many milliseconds of a steady value, as WebRTC brings them. */
fun tone(ms: Int, value: Short = 8_000, rate: Int = 48_000): ByteArray = ByteBuffer.allocate(rate / 1000 * ms * 2).order(ByteOrder.nativeOrder()).also { b -> repeat(rate / 1000 * ms) { b.putShort(value) } }.array()
