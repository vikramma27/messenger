package app.relay.worlds

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

// What the shapes hear: sixty times a second sixteen bands from low to high, and out of them bass, middle, treble, how loud it is, and the beats.
// Worked out here, off the main thread: Android's own part for this would want a permission.

/** The places in one moment of sound. Each is a byte, 0 to 255: what was heard can be kept, and gives the same picture again. */
internal object ShapeTone {
    const val BANDS = 16
    const val BASS = 16; const val MIDDLE = 17; const val TREBLE = 18; const val LOUD = 19; const val BEAT = 20
    const val SIZE = 21
    /** So many moments has a second. */
    const val STEPS = 60
    /** Two beats are never closer than this: fewer than three a second, so that nothing that follows them can flicker. */
    const val APART = 21
    fun of(b: ByteArray, at: Int): Float = (b[at].toInt() and 255) / 255f
    fun stepOf(millis: Long): Long = millis * STEPS / 1000
    fun millisOf(step: Long): Long = step * 1000 / STEPS
}

/** The fast Fourier transform of [n] numbers, in place; [n] is a power of two. */
internal class ShapeFft(val n: Int) {
    init { require(n >= 2 && n and (n - 1) == 0) }
    private val c = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val s = FloatArray(n / 2) { -sin(2 * PI * it / n).toFloat() }

    fun run(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var half = 1
        while (half < n) {
            val stride = n / (2 * half); var from = 0
            while (from < n) {
                for (k in 0 until half) {
                    val a = from + k; val b = a + half; val wr = c[k * stride]; val wi = s[k * stride]
                    val x = re[b] * wr - im[b] * wi; val y = re[b] * wi + im[b] * wr
                    re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y
                }
                from += 2 * half
            }
            half *= 2
        }
    }
}

/** Takes sound of one channel at [rate] and gives [out] one moment after the other. The array is used again: whoever keeps it copies it. */
internal class ShapeHearing(private val rate: Int, private val out: (ByteArray) -> Unit) {
    private val n = if (rate >= 32_000) 2048 else if (rate >= 16_000) 1024 else 512
    private val fft = ShapeFft(n)
    private val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
    private val re = FloatArray(n); private val im = FloatArray(n); private val last = FloatArray(n)
    private var at = 0; private var total = 0L; private var made = 0L; private var next = rate.toLong() / ShapeTone.STEPS
    private val first = IntArray(ShapeTone.BANDS + 1)
    private val middle = FloatArray(ShapeTone.BANDS)
    private val level = FloatArray(ShapeTone.BANDS); private val before = Array(2) { FloatArray(ShapeTone.BANDS) }
    private var ref = QUIET; private var loudest = QUIET; private var usual = 0f; private var since = ShapeTone.APART
    private val moment = ByteArray(ShapeTone.SIZE)

    init {
        val low = 40.0; val high = minOf(14_000.0, rate * 0.45); val wide = rate.toDouble() / n
        fun edge(i: Int) = low * (high / low).pow(i.toDouble() / ShapeTone.BANDS)
        first[0] = max(1, kotlin.math.ceil(edge(0) / wide).toInt())
        for (i in 1..ShapeTone.BANDS) first[i] = max(first[i - 1] + 1, kotlin.math.ceil(edge(i) / wide).toInt()).coerceAtMost(n / 2)
        for (i in 0 until ShapeTone.BANDS) middle[i] = kotlin.math.sqrt(edge(i) * edge(i + 1)).toFloat()
    }

    /** A moment tells of the middle of what was listened to for it: so many moments earlier than its end. */
    val late: Int = Math.round(n / 2f / (rate.toFloat() / ShapeTone.STEPS))

    fun take(x: FloatArray, count: Int) {
        for (i in 0 until count) {
            last[at] = x[i]; at = (at + 1) and (n - 1); total++
            if (total >= next) { look(); made++; next = (made + 1) * rate / ShapeTone.STEPS }
        }
    }

    private fun look() {
        var all = 0.0
        for (i in 0 until n) { val v = last[(at + i) and (n - 1)]; val x = v * window[i]; re[i] = x; im[i] = 0f; all += x * x }
        fft.run(re, im)
        val share = 32.0 / 3.0 / n / n // a tone as loud as can be counts as 1
        var top = QUIET
        for (b in 0 until ShapeTone.BANDS) {
            var p = 0.0
            for (k in first[b] until first[b + 1]) p += (re[k] * re[k] + im[k] * im[k]).toDouble()
            val db = decibel(p * share)
            level[b] = db; top = max(top, db + TILT * b)
        }
        // The ear gets used to how loud a piece is: what counts is how it stands to the loudest of the last seconds.
        ref = max(ref - 4f / ShapeTone.STEPS, top)
        for (b in 0 until ShapeTone.BANDS) level[b] = (1f + (level[b] + TILT * b - ref) / 34f).coerceIn(0f, 1f) * gate(level[b])
        val db = decibel(all / n * 8 / 3 * 2)
        loudest = max(loudest - 1.5f / ShapeTone.STEPS, db)
        val loud = (1f + (db - loudest) / 30f).coerceIn(0f, 1f) * gate(db)

        // A beat: the low sounds, and a little of all, grow faster than they usually do here.
        var rise = 0f; var lows = 0; var others = 0f; val old = before[(made and 1).toInt()]
        for (b in 0 until ShapeTone.BANDS) { val up = max(0f, level[b] - old[b]); if (middle[b] < LOW) { rise += up; lows++ } else others += up; old[b] = level[b] }
        val flux = rise / max(1, lows) + 0.5f * others / max(1, ShapeTone.BANDS - lows)
        val beat = if (since >= ShapeTone.APART && flux > usual * 1.7f + 0.07f && loud > 0.15f) { since = 0; (0.5f + flux).coerceAtMost(1f) } else { since++; 0f }
        usual += (flux - usual) * 0.03f

        for (b in 0 until ShapeTone.BANDS) put(b, level[b])
        put(ShapeTone.BASS, group(0f, LOW)); put(ShapeTone.MIDDLE, group(LOW, HIGH)); put(ShapeTone.TREBLE, group(HIGH, 1e9f)); put(ShapeTone.LOUD, loud); put(ShapeTone.BEAT, beat)
        out(moment)
    }

    private fun group(from: Float, to: Float): Float {
        var most = 0f; var sum = 0f; var c = 0
        for (b in 0 until ShapeTone.BANDS) if (middle[b] >= from && middle[b] < to) { most = max(most, level[b]); sum += level[b]; c++ }
        return if (c == 0) 0f else 0.6f * most + 0.4f * sum / c
    }
    private fun put(i: Int, v: Float) { moment[i] = (v * 255f + 0.5f).toInt().coerceIn(0, 255).toByte() }
    private fun decibel(p: Double) = if (p < 1e-12) -120f else (10 * log10(p)).toFloat()
    /** The hiss of a quiet room is no music. */
    private fun gate(db: Float) = ((db + 66f) / 14f).coerceIn(0f, 1f)

    private companion object { const val LOW = 250f; const val HIGH = 2_500f; const val QUIET = -34f; /** High sounds are weaker in nearly all music and speech. */ const val TILT = 1.3f }
}

/**
 * The moments around the place that is heard, a little over a minute of them. One thread fills it ([add]), the page reads it ([get]).
 * Whoever fills it asks [turn] what to do: it never runs far ahead, so a long piece costs no more than what is heard of it.
 */
internal class ShapeScore {
    private val lock = ReentrantLock(); private val news = lock.newCondition()
    private val ring = ByteArray(ROOM * ShapeTone.SIZE); private val none = ByteArray(ShapeTone.SIZE)
    private var from = 0L; private var to = 0L; private var head = 0L; private var sought = -1L; private var over = false; private var closed = false

    /** The moments that follow belong to [step] and after; asked for was [want]. What lies between is silence. */
    fun begin(step: Long, want: Long = step) = lock.withLock { from = minOf(step, want); to = from; over = false; sought = want; while (to < step) add(none) }
    fun add(m: ByteArray) = lock.withLock { System.arraycopy(m, 0, ring, (to % ROOM).toInt() * ShapeTone.SIZE, ShapeTone.SIZE); to++; if (to - from > ROOM) from = to - ROOM }
    fun end() = lock.withLock { over = true }
    fun close() = lock.withLock { closed = true; news.signalAll() }

    /** The moment at [step] into [out]; false, and silence, where none is there yet. */
    fun get(step: Long, out: ByteArray): Boolean = lock.withLock {
        head = step; if (step < from || to - step < AHEAD / 2) news.signalAll()
        val there = step in from until to
        if (there) System.arraycopy(ring, (step % ROOM).toInt() * ShapeTone.SIZE, out, 0, ShapeTone.SIZE) else out.fill(0, 0, ShapeTone.SIZE)
        there
    }
    /** The newest one, for what is heard live. */
    val newest: Long get() = lock.withLock { to - 1 }
    val whole: Boolean get() = lock.withLock { over }

    /** Waits until there is something to do: [ON] to read on, [ENOUGH] when it is closed, or the step to begin at anew. */
    fun turn(): Long {
        lock.lock()
        try {
            while (true) {
                if (closed) return ENOUGH
                val h = head
                if (sought < 0 || h < from || !over && h > maxOf(to, sought) + JUMP) { sought = h; from = h; to = h; over = false; return h }
                if (!over && to - h < AHEAD) return ON
                news.await()
            }
        } finally { lock.unlock() }
    }

    companion object { const val ON = -1L; const val ENOUGH = -2L; const val ROOM = 4096; private const val AHEAD = 1200; private const val JUMP = 600 }
}

/** The sound of a file, piece by piece, through the phone's own decoder. */
internal class ShapeDecoder private constructor(private val source: MediaDataSource) : AutoCloseable {
    private val x = MediaExtractor(); private var d: MediaCodec? = null; private val info = MediaCodec.BufferInfo()
    var rate = 0; private set
    var channels = 0; private set
    private var float = false; private var fed = false
    /** The piece that [next] has brought: its samples, of all channels in turns, how many of each, and its place in microseconds. */
    var pcm = ShortArray(0); private set
    var frames = 0; private set
    var at = 0L; private set
    var over = false; private set

    private fun open() {
        x.setDataSource(source)
        val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("no sound")
        x.selectTrack(track); val f = x.getTrackFormat(track); read(f)
        d = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { it.configure(f, null, null, 0); it.start() }
    }
    private fun read(f: MediaFormat) {
        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        if (rate !in 4_000..384_000 || channels !in 1..16) throw IOException("sound of a strange kind")
        float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
    }

    fun seek(millis: Long) { x.seekTo(millis * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); d!!.flush(); fed = false; over = false }

    /** False: nothing came just now, ask again, unless it is [over]. */
    fun next(): Boolean {
        val c = d!!
        if (!fed) { val i = c.dequeueInputBuffer(5_000); if (i >= 0) {
            val size = x.readSampleData(c.getInputBuffer(i)!!, 0)
            if (size < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, size, x.sampleTime.coerceAtLeast(0), 0); x.advance() }
        } }
        val o = c.dequeueOutputBuffer(info, 5_000)
        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { read(c.outputFormat); return false }
        if (o < 0) return false
        try {
            frames = 0; at = info.presentationTimeUs
            if (info.size > 0) { val b = c.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); plain(b) }
        } finally { c.releaseOutputBuffer(o, false) }
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) over = true
        return frames > 0
    }
    private fun plain(b: ByteBuffer) {
        b.order(ByteOrder.nativeOrder())
        if (float) { val s = b.asFloatBuffer(); val n = s.remaining(); if (pcm.size < n) pcm = ShortArray(n); for (i in 0 until n) pcm[i] = (s.get(i) * 32_767f).toInt().coerceIn(-32_768, 32_767).toShort(); frames = n / channels }
        else { val s = b.asShortBuffer(); val n = s.remaining(); if (pcm.size < n) pcm = ShortArray(n); s.get(pcm, 0, n); frames = n / channels }
    }

    override fun close() { d?.let { runCatching { it.stop() }; runCatching { it.release() } }; d = null; runCatching { x.release() }; runCatching { source.close() } }

    companion object { fun open(source: MediaDataSource) = ShapeDecoder(source).also { try { it.open() } catch (t: Throwable) { it.close(); throw t } } }
}

/** All channels as one. */
internal fun oneVoice(pcm: ShortArray, frames: Int, channels: Int, to: FloatArray) {
    var k = 0
    for (i in 0 until frames) { var s = 0; for (c in 0 until channels) s += pcm[k++]; to[i] = s / (32_768f * channels) }
}

/** Listens to a file ahead of what is played, by a thread of its own, until it is closed. [broken] is told, by that thread, when this phone cannot read it. */
internal class ShapeReader(private val open: () -> MediaDataSource, private val score: ShapeScore, private val broken: () -> Unit) : AutoCloseable {
    init { thread(name = "shapes hear", priority = Thread.NORM_PRIORITY - 1) { try { run() } catch (_: Exception) { broken() } } }
    private fun run() {
        ShapeDecoder.open(open()).use { d ->
            var hearing: ShapeHearing? = null; var rate = 0; var want = 0L; var one = FloatArray(0)
            while (true) {
                val t = score.turn()
                if (t == ShapeScore.ENOUGH) return
                if (t >= 0) { want = t; d.seek(ShapeTone.millisOf(t)); hearing = null }
                if (!d.next()) { if (d.over) { if (hearing == null) score.begin(want); score.end() }; continue }
                if (hearing == null || rate != d.rate) { // the first piece of a new place
                    rate = d.rate; val fresh = ShapeHearing(rate) { score.add(it) }
                    if (hearing == null) score.begin((ShapeTone.stepOf(d.at / 1000) - fresh.late).coerceAtLeast(0), want)
                    hearing = fresh
                }
                if (one.size < d.frames) one = FloatArray(d.frames)
                oneVoice(d.pcm, d.frames, d.channels, one); hearing.take(one, d.frames)
                if (d.over) score.end()
            }
        }
    }
    override fun close() = score.close()
}

/** The sound of a film: [data] has all channels in turns. */
internal class ShapePcm(val rate: Int, val channels: Int, val data: ShortArray) { val frames get() = data.size / channels }

/** [millis] of a file from [from] on, at most two channels and 48,000 samples a second, as every encoder takes them. */
internal fun soundOf(open: () -> MediaDataSource, from: Long, millis: Long, alive: () -> Boolean = { true }): ShapePcm = ShapeDecoder.open(open()).use { d ->
    d.seek(from); val parts = ArrayList<ShortArray>(); var rate = 0; var channels = 0; var have = 0L; var need = Long.MAX_VALUE; var first = true
    while (have < need && !d.over && alive()) {
        if (!d.next()) continue
        if (rate == 0) { rate = d.rate; channels = d.channels; need = millis * rate / 1000 }
        if (d.rate != rate || d.channels != channels) break
        var skip = 0
        if (first) { val lead = (d.at / 1000 - from) * rate / 1000; if (lead < 0) { if (-lead >= d.frames) continue; skip = (-lead).toInt() } else if (lead > 0) { val gap = lead.coerceAtMost(need).toInt(); parts += ShortArray(gap * channels); have += gap }; first = false }
        val n = minOf((d.frames - skip).toLong(), need - have).toInt(); if (n <= 0) break
        parts += d.pcm.copyOfRange(skip * channels, (skip + n) * channels); have += n
    }
    if (rate == 0) throw IOException("no sound")
    val all = ShortArray(parts.sumOf { it.size }); var k = 0; for (p in parts) { p.copyInto(all, k); k += p.size }
    fits(ShapePcm(rate, channels, all))
}

/** The same sound in a form every encoder takes. */
internal fun fits(p: ShapePcm): ShapePcm {
    val less = (p.rate + 47_999) / 48_000; val out = minOf(2, p.channels)
    if (less == 1 && out == p.channels) return p
    val n = p.frames / less
    return ShapePcm(p.rate / less, out, ShortArray(n * out) { i -> var s = 0; val f = i / out * less; for (k in 0 until less) s += p.data[(f + k) * p.channels + i % out]; (s / less).toShort() })
}

/** A microphone that is listened to. Nothing of it is written down here. */
internal interface ShapeLive : AutoCloseable {
    val rate: Int
    /** [heard] gets every piece, by a thread of its own; [lost]: another app took the microphone. */
    fun start(heard: (ShortArray, Int) -> Unit, lost: () -> Unit)
}

internal class ShapeMic private constructor(private val r: AudioRecord, override val rate: Int) : ShapeLive {
    @Volatile private var on = true
    override fun start(heard: (ShortArray, Int) -> Unit, lost: () -> Unit) {
        thread(name = "shapes microphone", priority = Thread.MAX_PRIORITY) {
            val part = ShortArray(rate / ShapeTone.STEPS)
            try { while (on) { val n = r.read(part, 0, part.size); if (n <= 0) { if (on) lost(); break }; heard(part, n) } } finally { runCatching { r.stop() }; r.release() }
        }
    }
    /** The thread itself gives the microphone back, a sixtieth of a second later. */
    override fun close() { on = false }

    companion object {
        /** Null: another app has it. */
        @SuppressLint("MissingPermission") // asked for before; without it none begins
        fun open(): ShapeLive? {
            for (rate in intArrayOf(48_000, 44_100, 16_000)) {
                val least = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT); if (least <= 0) continue
                val r = try { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, rate / 5)) } catch (_: Exception) { continue }
                if (r.state == AudioRecord.STATE_INITIALIZED && runCatching { r.startRecording() }.isSuccess && r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return ShapeMic(r, rate)
                r.release()
            }
            return null
        }
    }
}
