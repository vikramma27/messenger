package app.relay.ui

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import app.relay.core.b64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * How loud a sound file is along its length, in the same form as the measure that travels with a voice message (one byte for each part, 0 to 100).
 * The phone's own decoder runs through the file once. Of long ones it hears half a second out of every four, so an hour costs no more than minutes.
 */
object Loudness {
    private val PARTS = 24..110
    private const val WHOLE = 8 * 60_000_000L // microseconds that are heard in full
    private const val STRIDE = 4_000_000L
    private const val PIECE = 500_000L
    private const val PATIENCE = 60_000L

    /** Null: this phone cannot read it, or it has no sound. */
    fun of(source: MediaDataSource): String? {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            x.setDataSource(source)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            x.selectTrack(track)
            val format = x.getTrackFormat(track)
            val long = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            if (long <= 0) return null
            val parts = FloatArray((long / 400_000).toInt().coerceIn(PARTS))
            val d = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            d.configure(format, null, null, 0)
            d.start()
            val info = MediaCodec.BufferInfo()
            var fed = false; var float = false; var any = false
            val end = SystemClock.elapsedRealtime() + PATIENCE
            while (SystemClock.elapsedRealtime() < end) {
                if (!fed) {
                    val i = d.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        if (long > WHOLE) while (x.sampleTime >= 0 && x.sampleTime % STRIDE > PIECE) if (!x.advance()) break
                        val size = x.readSampleData(d.getInputBuffer(i)!!, 0)
                        if (size < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { d.queueInputBuffer(i, 0, size, x.sampleTime.coerceAtLeast(0), 0); x.advance() }
                    }
                }
                val o = d.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = d.outputFormat
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val b = d.getOutputBuffer(o)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        val k = (info.presentationTimeUs * parts.size / long).toInt().coerceIn(0, parts.size - 1)
                        parts[k] = maxOf(parts[k], strength(b, float)); any = true
                    }
                    d.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return if (any) shape(parts) else null
        } finally {
            codec?.let { runCatching { it.stop() }; it.release() }
            x.release()
        }
    }

    /** The mean strength of one piece of sound, 0 to 1. Every fourth value is enough for a picture. */
    internal fun strength(b: ByteBuffer, float: Boolean): Float {
        var sum = 0.0; var n = 0
        if (float) { val s = b.order(ByteOrder.nativeOrder()).asFloatBuffer(); var i = 0; while (i < s.limit()) { val v = s.get(i).toDouble(); sum += v * v; n++; i += 4 } }
        else { val s = b.order(ByteOrder.nativeOrder()).asShortBuffer(); var i = 0; while (i < s.limit()) { val v = s.get(i) / 32768.0; sum += v * v; n++; i += 4 } }
        return if (n == 0) 0f else sqrt(sum / n).toFloat()
    }

    /** Music is loud nearly all the time: what is quiet in this sound becomes thin, what is loud in it thick. */
    internal fun shape(parts: FloatArray): String {
        val top = parts.max()
        if (top <= 0f) return ByteArray(parts.size).b64()
        val low = parts.min() * 0.7f
        return ByteArray(parts.size) { i -> (100 * (parts[i] - low) / (top - low)).toInt().coerceIn(0, 100).toByte() }.b64()
    }
}
