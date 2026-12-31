package app.relay.work

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import app.relay.core.WakeKind
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** What wakes somebody. Tests put a quiet one in. */
interface Loud {
    /** [round]: 1 begins softly, each later one sooner and louder. [voice]: what the other person has said for this morning. [quiet]: only trembling. [alone]: the voice without bells, as long as it can be played; the last round has them all the same. */
    fun start(kind: Int, round: Int, voice: (() -> MediaDataSource)?, quiet: Boolean, alone: Boolean = false)
    fun stop()
}

/** Bells made by the phone itself, no file: a slow rising tune for a gentle morning, a quicker one for the others. As loud as alarms may be, growing. */
class Bells(private val c: Context) : Loud {
    @Volatile private var on = false
    @Volatile private var under = 1f
    private var talker: MediaPlayer? = null
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val shaker get() = c.getSystemService(Vibrator::class.java)

    override fun start(kind: Int, round: Int, voice: (() -> MediaDataSource)?, quiet: Boolean, alone: Boolean) {
        on = true
        tremble(kind, round)
        if (quiet) return
        fun bells() = thread(name = "bells", isDaemon = true) { runCatching { play(kind, round) }.onFailure { runCatching { spare() } } }
        val only = alone && voice != null && round < app.relay.core.Wakes.ROUNDS
        if (!only) bells()
        // A voice that cannot be played wakes nobody: then the bells do it.
        if (voice != null) thread(name = "voice", isDaemon = true) { runCatching { say(voice, if (only) 0 else 6_000) }.onFailure { if (only && on) bells() } }
    }

    private fun tremble(kind: Int, round: Int) {
        val v = shaker ?: return
        val beat = if (kind == WakeKind.GENTLE && round == 1) longArrayOf(4_000, 120, 2_400) else longArrayOf(1_200, 400, 300, 400, 900)
        val e = VibrationEffect.createWaveform(beat, 1)
        runCatching { if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) else @Suppress("DEPRECATION") v.vibrate(e, how) }
    }

    /** The voice after a few bells, again and again, with the bells softly below it. */
    private fun say(open: () -> MediaDataSource, first: Long) {
        Thread.sleep(first)
        while (on) {
            val done = java.util.concurrent.CountDownLatch(1); var bad = false
            val p = MediaPlayer().apply { setAudioAttributes(how); setDataSource(open()); setOnCompletionListener { done.countDown() }; setOnErrorListener { _, _, _ -> bad = true; done.countDown(); true }; prepare() }
            talker = p
            try { if (!on) return; under = 0.18f; p.start(); done.await(70, java.util.concurrent.TimeUnit.SECONDS) } finally { under = 1f; talker = null; runCatching { p.release() } }
            check(!bad) { "voice" }
            for (i in 0 until if (first == 0L) 15 else 40) if (on) Thread.sleep(100)
        }
    }

    internal fun track(): AudioTrack {
        val size = room(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT))
        return AudioTrack.Builder().setAudioAttributes(how).setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(size).setTransferMode(AudioTrack.MODE_STREAM).build()
    }

    private fun play(kind: Int, round: Int) {
        val t = track()
        try {
            t.play()
            val part = ShortArray(RATE / 10); var at = 0L
            while (on) { fill(part, at, kind, round, under); at += part.size; if (t.write(part, 0, part.size) < 0) break }
        } finally { runCatching { t.pause(); t.flush() }; t.release() }
    }

    /** Should this phone not play the bells, its own alarm sound does it: whatever happens, it does not stay silent. */
    private fun spare() {
        val at = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return
        val p = MediaPlayer()
        try { p.setAudioAttributes(how); p.setDataSource(c, at); p.isLooping = true; p.prepare(); p.start(); while (on) Thread.sleep(100) } finally { runCatching { p.release() } }
    }

    override fun stop() { on = false; runCatching { shaker?.cancel() }; talker?.let { p -> runCatching { p.stop() } } }

    internal companion object {
        const val RATE = 22_050
        /** Half a second in bytes. Android refuses a size that ends in the middle of a sample of two bytes. */
        fun room(least: Int): Int = maxOf(least, RATE).let { it + it % 2 }
        private val SOFT = doubleArrayOf(392.0, 440.0, 523.25, 587.33, 659.25, 587.33, 783.99, 659.25)
        /** Not a kind of wake-up: the tune for somebody who is awake and still lies there. It climbs, and starts again one step higher. */
        const val UP = 100
        private val CLIMB = doubleArrayOf(392.0, 493.88, 587.33, 783.99, 440.0, 554.37, 659.25, 880.0, 493.88, 622.25, 739.99, 987.77, 587.33, 739.99, 880.0, 1174.66)
        private val CLEAR = doubleArrayOf(523.25, 659.25, 783.99, 1046.5, 783.99, 1046.5, 0.0, 0.0)

        /** How loud after so many seconds: the first round needs forty of them, the last begins with all. */
        fun gain(round: Int, seconds: Float) = when (round) { 1 -> 0.08f + 0.92f * min(1f, seconds / 40f).let { it * it }; 2 -> 0.4f + 0.6f * min(1f, seconds / 12f); else -> 1f }

        /** Fills [out] from the sample [at] on. Each note is a bell: a tone, its octave and a high shimmer that dies first. */
        fun fill(out: ShortArray, at: Long, kind: Int, round: Int, under: Float) {
            val calm = kind == WakeKind.GENTLE && round < 3; val notes = if (kind == UP) CLIMB else if (calm) SOFT else CLEAR; val step = if (calm) 0.95 else if (kind == UP) 0.2 else 0.24
            for (i in out.indices) {
                val s = (at + i) / RATE.toDouble(); var x = 0.0; val n = (s / step).toLong()
                for (k in 0..3) { // the notes before go on sounding
                    val j = n - k; if (j < 0) break
                    val f = notes[(j % notes.size).toInt()]; if (f == 0.0) continue
                    val u = s - j * step; val hit = min(1.0, u / 0.006)
                    x += hit * (sin(2 * PI * f * u) * exp(-u * 2.6) + 0.4 * sin(4 * PI * f * u) * exp(-u * 4.2) + 0.16 * sin(2 * PI * f * 5.4 * u) * exp(-u * 11))
                }
                out[i] = (x * 0.34 * gain(round, s.toFloat()) * under * 32_767).coerceIn(-32_767.0, 32_767.0).toInt().toShort()
            }
        }
    }
}
