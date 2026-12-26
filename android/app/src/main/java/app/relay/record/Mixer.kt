package app.relay.record

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What one voice brings, between the thread that brings it and ours. The bringing thread (WebRTC's own for the sound) only copies:
 * it never waits, never asks for memory after the first block, and when there is no room the block is left out.
 */
class Intake(private val slots: Int = 256) {
    private var bytes = Array(0) { ByteArray(0) }
    private val size = IntArray(slots); private val rate = IntArray(slots); private val channels = IntArray(slots); private val time = LongArray(slots)
    private val head = AtomicInteger(); private val tail = AtomicInteger()
    @Volatile var dropped = 0; private set

    /** [at]: when the block was there, that is the end of it, in nanoseconds. */
    fun put(x: ByteArray, from: Int, n: Int, r: Int, c: Int, at: Long) {
        if (n <= 0 || r <= 0 || c <= 0) return
        if (bytes.isEmpty()) bytes = Array(slots) { ByteArray(maxOf(n, 1920)) }
        val h = head.get()
        if (h - tail.get() >= slots) { dropped++; return }
        val i = h and slots - 1; val b = bytes[i]; val k = minOf(n, b.size)
        System.arraycopy(x, from, b, 0, k); size[i] = k; rate[i] = r; channels[i] = c; time[i] = at
        head.set(h + 1)
    }

    fun put(x: java.nio.ByteBuffer, n: Int, r: Int, c: Int, at: Long) {
        if (n <= 0 || r <= 0 || c <= 0) return
        if (bytes.isEmpty()) bytes = Array(slots) { ByteArray(maxOf(n, 1920)) }
        val h = head.get()
        if (h - tail.get() >= slots) { dropped++; return }
        val i = h and slots - 1; val b = bytes[i]; val k = minOf(n, b.size)
        val before = x.position(); x.get(b, 0, k); x.position(before); size[i] = k; rate[i] = r; channels[i] = c; time[i] = at
        head.set(h + 1)
    }

    fun take(each: (ByteArray, Int, Int, Int, Long) -> Unit) { while (tail.get() != head.get()) { val i = tail.get() and slots - 1; each(bytes[i], size[i], rate[i], channels[i], time[i]); tail.set(tail.get() + 1) } }
}

/**
 * Puts all voices on one clock and into one track of 48 kHz. Every voice has its own clock in some phone's sound chip, so its blocks come a little
 * too fast or too slow; each lane is stretched by at most half a percent so that it stays where it belongs. A gap is silence.
 * Not for several threads at once. Times are in samples of the recording, from its beginning.
 */
class Mixer {
    class Lane internal constructor(val who: Int, val own: Boolean) {
        internal val ring = FloatArray(SPAN)
        /** The next sample this lane writes, and where between two samples it stands. */
        internal var next = -1L; internal var part = 0.0; internal var last = 0f
        internal var drift = 0.0
        internal var sum = 0.0; internal var gain = 1f
    }

    private val lanes = ArrayList<Lane>()
    /** Everything before this is mixed and given out. */
    var mixed = 0L; private set
    private var filled = 0
    private val sink = FloatArray(BLOCK)

    fun lane(who: Int, own: Boolean): Lane = lanes.firstOrNull { it.who == who } ?: Lane(who, own).also { lanes += it }
    fun gone(who: Int) { lanes.removeAll { it.who == who } }

    /** A block of 16-bit samples that ended at [end]. */
    fun put(l: Lane, x: ByteArray, bytes: Int, rate: Int, channels: Int, end: Long) {
        val n = bytes / 2 / channels; if (n == 0) return
        val long = n.toDouble() * RATE / rate
        val start = end - long.toLong()
        if (l.next < 0 || start - l.next > JUMP) { l.next = maxOf(start, mixed, 0); l.part = 0.0; l.drift = 0.0; l.last = 0f }
        val off = (start - l.next).toDouble()
        if (off < -JUMP) return // far too much came at once: it is left out until the clock has caught up
        l.drift += (off - l.drift) * minOf(1.0, long / RATE / 2) // smoothed over two seconds: a single late block says nothing
        val pull = (l.drift / RATE).coerceIn(-MOST, MOST) // what is off is caught up within a second or so, without being heard
        val step = rate.toDouble() / RATE / (1 + pull)
        fun at(i: Int): Float { var s = 0; for (c in 0 until channels) { val p = (i * channels + c) * 2; s += (x[p].toInt() and 255) or (x[p + 1].toInt() shl 8) }; return s / channels / 32768f }
        var pos = l.part // -1..0 lies between the last sample of the block before and the first of this one
        while (pos <= n - 1) {
            val i = Math.floor(pos).toInt(); val f = (pos - i).toFloat()
            val a = if (i < 0) l.last else at(i); val b = if (i + 1 < n) at(i + 1) else a
            if (l.next >= mixed && l.next < mixed + SPAN) l.ring[(l.next % SPAN).toInt()] = a + (b - a) * f
            l.next++; pos += step
        }
        l.part = pos - n; l.last = at(n - 1)
    }

    /** Mixes everything up to [until]. [out] gets blocks of 1024 samples, [loud] the loudness of everybody once every quarter of a second. */
    fun mix(until: Long, out: (ShortArray) -> Unit, loud: (Map<Int, Byte>) -> Unit) {
        while (mixed + BLOCK <= until) {
            sink.fill(0f)
            var others = 0.0
            for (l in lanes) if (!l.own) others = maxOf(others, power(l))
            for (l in lanes) {
                val p = power(l); l.sum += p * BLOCK
                // On a loudspeaker the own microphone hears the others once more, and before the phone takes that out. While they are much louder, it steps back.
                val want = if (l.own && others > 1e-6 && p < others * 0.06) 0.3f else 1f
                var g = l.gain; val d = (want - g) / BLOCK
                for (i in 0 until BLOCK) { val k = ((mixed + i) % SPAN).toInt(); sink[i] += l.ring[k] * g; g += d; l.ring[k] = 0f }
                l.gain = want
            }
            out(ShortArray(BLOCK) { (soft(sink[it]) * 32767).toInt().toShort() })
            mixed += BLOCK; filled += BLOCK
            if (filled >= QUARTER) { filled -= QUARTER; loud(lanes.associate { l -> l.who to level(sqrt(l.sum / QUARTER)).also { l.sum = 0.0 } }) }
        }
        for (l in lanes) if (l.next in 0 until mixed) { l.next = mixed; l.part = 0.0 }
    }

    private fun power(l: Lane): Double { var s = 0.0; for (i in 0 until BLOCK) { val v = l.ring[((mixed + i) % SPAN).toInt()]; s += v * v }; return s / BLOCK }

    companion object {
        const val RATE = 48_000
        const val BLOCK = 1024
        /** 250 ms, rounded to whole blocks on the way. */
        const val QUARTER = RATE / 4
        /** How long the mix waits for blocks that come late: 300 ms. */
        const val LAG = RATE * 3L / 10
        internal const val SPAN = RATE * 4
        internal const val JUMP = RATE / 8L
        internal const val MOST = 0.005

        /** Two people who speak at once may be louder than a sample can hold: bent softly, never cut off. */
        fun soft(x: Float): Float { val a = abs(x); if (a <= 0.7f) return x; val y = 0.7f + 0.3f * Math.tanh(((a - 0.7f) / 0.3f).toDouble()).toFloat(); return if (x < 0) -y else y }

        /** 0 is silence, 127 as loud as it gets, in between as the ear hears it (60 dB). */
        fun level(rms: Double): Byte = if (rms < 1e-3) 0 else ((1 + Math.log10(rms) / 3) * 127).toInt().coerceIn(0, 127).toByte()
    }
}
