package app.relay.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What understands speech, as [follow] needs it: [TinyEars] on a phone. */
internal interface Understands {
    fun begin(): Long
    fun push(session: Long, pcm: FloatArray, count: Int): ByteArray?
    fun finish(session: Long): ByteArray?
    fun end(session: Long)
}

/**
 * Understands somebody who goes on speaking, sentence after sentence, until the sound ends. [heard] gets the words of the sentence as they grow, and with
 * true once it is over. [whole]: what was said last is finished, too, when the sound ends. Each sentence is a recognition of its own, and a long silence begins a new one too, so that nothing grows with the length of a call.
 */
internal suspend fun follow(ears: Understands, sound: Tongues.Sound, whole: Boolean = false, heard: suspend (String, Boolean) -> Unit): Boolean {
    val part = FloatArray(Tongues.RATE / 10)
    var goes = true
    while (goes) {
        val session = ears.begin(); if (session == 0L) return false
        try {
            val said = Hearsay(); var last = ""; var millis = 0
            while (true) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val n = sound.read(part); if (n <= 0) { goes = false; break }
                millis += n * 1000 / Tongues.RATE
                said.take(ears.push(session, part, n))
                if (said.text != last) { last = said.text; if (!said.ended) heard(last, false) }
                if (said.ended || millis >= if (last.isEmpty()) SILENCE else LONGEST) break
            }
            if (goes || whole) { said.take(ears.finish(session)); if (said.text.isNotEmpty()) heard(said.text, true) }
        } finally { ears.end(session) }
    }
    return true
}

private const val LONGEST = 25_000
private const val SILENCE = 60_000

/** The same with the language file of [t] on this phone. False: it could not be opened, or the phone gave no memory for it. */
internal suspend fun Tongues.follow(t: Tongue, sound: Tongues.Sound, whole: Boolean = false, heard: suspend (String, Boolean) -> Unit): Boolean = withContext(Dispatchers.IO) {
    if (!can || !has(t)) return@withContext false
    val (words, silence) = files(t)
    val models = TinyEars.load(words, silence); if (models == 0L) return@withContext false
    try {
        follow(object : Understands {
            override fun begin() = TinyEars.begin(models, t.code)
            override fun push(session: Long, pcm: FloatArray, count: Int) = TinyEars.push(session, pcm, count)
            override fun finish(session: Long) = TinyEars.finish(session)
            override fun end(session: Long) = TinyEars.end(session)
        }, sound, whole) { x, over -> withContext(Dispatchers.Main) { heard(x, over) } }
    } finally { TinyEars.free(models) }
}

/**
 * The received voice on its way to the recogniser: whatever rate and channels it comes with, 16,000 numbers a second go on. The thread of the sound only
 * lays it down here and never waits; what the recogniser does not take in time is lost, oldest first, and counted. Nothing of it touches the storage.
 */
internal class Received(seconds: Int = 6) : Tongues.Sound {
    private val ring = FloatArray(Tongues.RATE * seconds)
    private var from = 0; private var many = 0
    private var sum = 0f; private var n = 0; private var step = 0; private var last = 0f
    private var shut = false
    private var began = false
    private val lock = Object()
    /** So many numbers were lost since somebody began to read. */
    @Volatile var lost = 0L
        private set

    fun put(x: ByteBuffer, bytes: Int, rate: Int, channels: Int) {
        if (rate <= 0 || channels <= 0) return
        val s = x.duplicate().order(ByteOrder.nativeOrder()) // the place in theirs stays as it was: others read it after this
        val frames = minOf(bytes, x.capacity()) / 2 / channels
        synchronized(lock) {
            if (shut) return
            for (i in 0 until frames) {
                var v = 0f
                for (k in 0 until channels) v += s.getShort((i * channels + k) * 2)
                sum += v / channels / 32_768f; n++; step += Tongues.RATE
                while (step >= rate) { step -= rate; if (n > 0) { last = sum / n; sum = 0f; n = 0 }; add(last) } // the middle of what lies between: high tones do not fold down into the voice
            }
            lock.notifyAll()
        }
    }

    private fun add(v: Float) {
        if (many == ring.size) { from = (from + 1) % ring.size; many--; lost++ }
        ring[(from + many) % ring.size] = v; many++
    }

    /** Waits until [to] is full; 0 once it is closed. */
    override fun read(to: FloatArray): Int = synchronized(lock) {
        if (!began) { began = true; lost = 0 } // what came while the language file was still being opened says nothing about how fast this phone is
        while (!shut && many < to.size) lock.wait()
        if (shut) return 0
        for (i in to.indices) to[i] = ring[(from + i) % ring.size]
        from = (from + to.size) % ring.size; many -= to.size
        to.size
    }

    override fun close() { synchronized(lock) { shut = true; ring.fill(0f); many = 0; lock.notifyAll() } }
}
