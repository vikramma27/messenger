package app.relay.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import app.relay.core.Diary
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Turns the mixed sound into AAC. Tests, which have no encoder, bring their own. */
interface SoundCoder {
    val track: Track?
    fun put(pcm: ShortArray, out: (ByteArray) -> Unit)
    fun end(out: (ByteArray) -> Unit)
}

/** 32 kbit/s for one track: about 14 MB an hour. Every Android phone has this encoder. */
class AacCoder : SoundCoder {
    private val codec = MediaCodec.createEncoderByType(Mp4.AAC).apply {
        configure(MediaFormat.createAudioFormat(Mp4.AAC, Mixer.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 32_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Mixer.BLOCK * 2)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        start()
    }
    private val info = MediaCodec.BufferInfo()
    private var n = 0L
    override var track: Track? = null; private set

    override fun put(pcm: ShortArray, out: (ByteArray) -> Unit) {
        var i = codec.dequeueInputBuffer(0)
        while (i < 0) { drain(out, 5_000); i = codec.dequeueInputBuffer(5_000) }
        val b = codec.getInputBuffer(i)!!; b.clear(); b.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm)
        codec.queueInputBuffer(i, 0, pcm.size * 2, n * 1_000_000 / Mixer.RATE, 0); n += pcm.size
        drain(out, 0)
    }

    private fun drain(out: (ByteArray) -> Unit, wait: Long): Boolean {
        while (true) {
            val o = codec.dequeueOutputBuffer(info, wait)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val csd = codec.outputFormat.getByteBuffer("csd-0")!!; track = Track(Track.SOUND, Mp4.AAC, listOf(Base64.getEncoder().encodeToString(ByteArray(csd.remaining()).also { csd.duplicate().get(it) }))); continue }
            if (o < 0) return false
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) codec.getOutputBuffer(o)!!.let { b -> b.position(info.offset); out(ByteArray(info.size).also { b.get(it) }) }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    override fun end(out: (ByteArray) -> Unit) {
        try {
            val i = codec.dequeueInputBuffer(100_000)
            if (i >= 0) { codec.queueInputBuffer(i, 0, 0, n * 1_000_000 / Mixer.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM); var tries = 0; while (!drain(out, 20_000) && tries++ < 25) Unit }
        } finally { runCatching { codec.stop() }; codec.release() }
    }
}

/**
 * One recording that runs: the voices come in, are mixed, encoded, sealed and written. Four threads: whoever brings a voice (copies it, no more),
 * the one that mixes, the one that encodes, and the one that writes, so that neither a slow memory nor an encoder that falls behind while the
 * picture takes all of the phone holds up the mix, nor any of them, ever, the call.
 */
class Taping(private val writer: ReelWriter, private val coder: SoundCoder, private val time: () -> Long = System::nanoTime, private val free: () -> Long = { Long.MAX_VALUE },
    /** Says at the end whether the sound is whole. */
    private val says: (String) -> Unit = { android.util.Log.i("record", it) },
    /** It could not go on: "full" or "broken". Called once, by a thread of the recording. */
    private val failed: (String) -> Unit = {}) {

    private class Voice(val who: Int, val own: Boolean) { val intake = Intake() }

    private val voices = ConcurrentHashMap<String, Voice>()
    private val mixer = Mixer()
    private val begun = time()
    @Volatile private var rested = 0L
    @Volatile private var restFrom = 0L
    @Volatile private var going = true
    /** Mixed sound on its way to the encoder: up to three minutes of it, 17 MB, and usually none. */
    private val mixed = ArrayBlockingQueue<ShortArray>(WAITS)
    /** Blocks of sound that went through the encoder. */
    @Volatile private var made = 0L
    private val disk = Executors.newSingleThreadExecutor { Thread(it, "reel disk") }
    private val writing = AtomicBoolean()
    private val told = AtomicBoolean()
    val resting get() = restFrom != 0L
    /** Blocks for which there was no room: a phone that was far too busy. */
    val dropped get() = voices.values.sumOf { it.intake.dropped }

    /** How long the recording is by now, in nanoseconds: the time it rested is not in it. */
    fun long(at: Long = time()): Long { val r = restFrom; return (if (r != 0L) minOf(at, r) else at) - begun - rested }
    private fun sample(at: Long) = long(at) * 48 / 1_000_000

    /** Somebody is in the call; the first one is the person themselves. By the main thread, before their voice comes. */
    fun person(id: String, name: String) {
        if (voices.containsKey(id)) return
        writer.about { it.copy(people = it.people + Who(id, name)) }
        voices[id] = Voice(voices.size, voices.isEmpty())
    }

    fun voice(id: String, x: ByteArray, n: Int, rate: Int, channels: Int) { if (restFrom == 0L) voices[id]?.intake?.put(x, 0, n, rate, channels, time()) }
    fun voice(id: String, x: ByteBuffer, n: Int, rate: Int, channels: Int) { if (restFrom == 0L) voices[id]?.intake?.put(x, n, rate, channels, time()) }

    /** While the call is on hold nothing is recorded, and the recording is not longer for it. */
    fun rest(on: Boolean) {
        if (on == resting) return
        if (on) { restFrom = time(); writer.about { it.copy(rests = it.rests + long() / 1_000_000) } }
        else { rested += time() - restFrom; restFrom = 0L }
    }

    /** The voices go before the picture: these two threads have little to do, and on a phone that is busy to its limits they get their turn all the same. */
    private fun first() { runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) } }

    private val mix = Thread({ first(); try { run() } catch (x: Throwable) { android.util.Log.w("record", "mixing: ${x.javaClass.simpleName}"); Diary.note(Diary.Kind.BACKGROUND_FAILED, x); tell("broken") } finally { give(LAST) } }, "reel mix")
    fun start() { encode.start(); mix.start() }

    /** The encoder has a thread of its own: on a phone that is busy to its limits it may be seconds late, and what is said meanwhile waits here. */
    private val encode = Thread({
        first()
        runCatching { while (true) { val x = mixed.take(); if (x === LAST) break; coder.put(x, ::coded); made++ }; coder.end(::coded) }
            .onFailure { x -> android.util.Log.w("record", "encoding: ${x.javaClass.simpleName}"); Diary.note(Diary.Kind.BACKGROUND_FAILED, x); tell("broken") }
    }, "reel sound")
    /** With three whole minutes in arrears the mix waits, and then the voices are left out where they come in: the time stays right. */
    private fun give(x: ShortArray) { while (encode.isAlive && !mixed.offer(x, 1, TimeUnit.SECONDS)) Unit }

    private fun tell(why: String) { if (told.compareAndSet(false, true)) failed(why) }

    /** What has come so far goes through the mixer. Tests call it themselves. */
    internal fun turn(until: Long, on: (ShortArray) -> Unit = { coder.put(it, ::coded); made++ }) {
        for (v in voices.values) { val l = mixer.lane(v.who, v.own); v.intake.take { x, n, rate, channels, at -> mixer.put(l, x, n, rate, channels, sample(at)) } }
        mixer.mix(until, on, writer::loud)
    }
    private fun coded(x: ByteArray) { coder.track?.let(writer::track); writer.sound(x) }

    private fun run() {
        var last = begun; var n = 0
        while (going) {
            turn(sample(time()) - Mixer.LAG, ::give)
            if (time() - last >= PIECE) { last = time(); n++; write(n) }
            synchronized(this) { if (going) (this as Object).wait(60) }
        }
        // while it rests the late blocks are in already; at the end nobody waits for more
        turn(sample(time()), ::give)
    }

    private fun write(n: Int) {
        if (!writing.compareAndSet(false, true)) return // the memory is slow: the next piece is longer
        disk.execute {
            try { writer.piece(sync = n % 5 == 0); if (n % 2 == 0 && free() < STOP) tell("full") } catch (x: Exception) { android.util.Log.w("record", "writing: ${x.javaClass.simpleName}"); tell(if (free() < STOP) "full" else "broken") } finally { writing.set(false) }
        }
    }

    /** Closes the file. Waits for the threads: not on the main thread. False when nothing was recorded. */
    fun stop(): Boolean {
        synchronized(this) { going = false; (this as Object).notifyAll() }
        // On a phone that is busy to its limits the last seconds are still on their way: they are waited for as long as something arrives.
        var before = -1L
        while (encode.isAlive && made != before) { before = made; encode.join(5_000) }
        says(if (dropped == 0 && !encode.isAlive) "sound: whole" else "sound: $dropped blocks left out" + if (encode.isAlive) ", and the end" else "")
        val done = disk.submit<Boolean> { runCatching { writer.end() }.onFailure { x -> android.util.Log.w("record", "closing: ${x.javaClass.simpleName}") }.getOrDefault(false) }
        disk.shutdown()
        return runCatching { done.get(20, TimeUnit.SECONDS) }.getOrDefault(false)
    }

    companion object {
        const val PIECE = 1_000_000_000L
        private const val WAITS = 180 * Mixer.RATE / Mixer.BLOCK
        private val LAST = ShortArray(0)
        /** Less than this free: no recording begins. */
        const val START = 500_000_000L
        /** Less than this free while it runs: it is closed, and the call goes on. */
        const val STOP = 200_000_000L
    }
}
