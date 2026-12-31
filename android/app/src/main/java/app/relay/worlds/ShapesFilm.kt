package app.relay.worlds

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.util.Log
import android.view.Surface
import app.relay.record.Mp4
import app.relay.record.easel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.webrtc.EglBase
import org.webrtc.GlRectDrawer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/** Makes the file of a film out of pictures and sound. Tests, which have no encoder, bring their own. Everything by one thread. */
internal interface ShapePress {
    val width: Int
    val height: Int
    fun begin(to: File, sound: ShapePcm?)
    /** The picture at [micros]. */
    fun picture(b: Bitmap, micros: Long)
    /** The file is whole when this returns. */
    fun end()
    /** Gives everything back, also after a failure. */
    fun drop()
}

/** No encoder of this phone took the film. */
internal class NoPress(cause: Throwable?) : IOException("no encoder", cause)

internal object ShapesFilm {
    const val FPS = 30

    /** How large the film is: its shorter side about [short], in the shape of what was seen, in steps of 16 as encoders like it. */
    fun size(w: Float, h: Float, short: Int): Pair<Int, Int> { val k = short / min(w, h); return even(w * k) to even(h * k) }
    private fun even(x: Float) = (Math.round(x / 16f) * 16).coerceAtLeast(16)

    /**
     * Plays the [take] once more, picture by picture, into [to]. When one way fails, the next one begins from the start; [share] goes from 0 to 1.
     * Stopped or failed it leaves no file.
     */
    suspend fun make(take: ShapeTake, sound: ShapePcm?, to: File, presses: List<() -> ShapePress>, share: (Float) -> Unit): Unit = withContext(Dispatchers.Default) {
        var why: Throwable? = null
        for (one in presses) {
            var p: ShapePress? = null; var done = false
            try {
                p = one(); p.begin(to, sound); val world = take.again(); val paint = ShapePaint(keep = true)
                val b = Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888); val c = Canvas(b); val each = ShapeTone.STEPS / FPS; val all = take.steps / each
                for (i in 0 until all) {
                    if (!isActive) throw CancellationException()
                    for (k in 0 until each) take.step(world, i * each + k)
                    paint.draw(c, p.width, p.height, world, take.dyes)
                    p.picture(b, i * 1_000_000L / FPS); share((i + 1f) / all)
                }
                p.end(); done = true
            } catch (x: CancellationException) { throw x } catch (x: Exception) { Log.w("shapes", "film: ${x.javaClass.simpleName}"); why = x } finally { runCatching { p?.drop() }; if (!done) to.delete() }
            if (done) return@withContext
        }
        throw NoPress(why)
    }

    /** The last moment of [take] as a picture, for a phone that can make no film. */
    suspend fun still(take: ShapeTake, to: File): Unit = withContext(Dispatchers.Default) {
        val w = take.again(); for (i in 0 until take.steps) { if (!isActive) throw CancellationException(); take.step(w, i) }
        val (x, y) = size(w.w, w.h, 1080); val b = Bitmap.createBitmap(x, y, Bitmap.Config.ARGB_8888); ShapePaint().draw(Canvas(b), x, y, w, take.dyes)
        try { to.outputStream().use { if (!b.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IOException("the picture cannot be written") } } catch (t: Throwable) { to.delete(); throw t }
    }

    /** The ways this phone has, the best one first: its own chip, then smaller, then an encoder in software, and at last one that is handed the dots themselves. */
    fun presses(w: Float, h: Float): List<() -> ShapePress> {
        val all = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { x -> x.isEncoder && x.supportedTypes.any { it.equals(Mp4.AVC, true) } } }.getOrDefault(emptyList())
        fun hard(x: MediaCodecInfo) = if (Build.VERSION.SDK_INT >= 29) x.isHardwareAccelerated else !x.name.startsWith("OMX.google.") && !x.name.startsWith("c2.android.")
        val out = ArrayList<() -> ShapePress>()
        for ((hardware, short, dots) in listOf(Triple(true, 720, false), Triple(true, 480, false), Triple(false, 480, false), Triple(true, 480, true), Triple(false, 352, true))) {
            val (x, y) = size(w, h, short)
            val c = all.firstOrNull { hard(it) == hardware && runCatching { it.getCapabilitiesForType(Mp4.AVC).videoCapabilities!!.isSizeSupported(x, y) }.getOrDefault(false) } ?: continue
            out += { CodecPress(c.name, x, y, dots) }
        }
        return out
    }
}

/** The phone's own encoder. [dots]: each picture is handed over in memory, for encoders that take none from the graphics part. */
private class CodecPress(private val name: String, override val width: Int, override val height: Int, private val dots: Boolean) : ShapePress {
    private class Sample(val at: Long, val flags: Int, val data: ByteArray)
    private var codec: MediaCodec? = null; private var input: Surface? = null; private var egl: EglBase? = null; private var brush: GlRectDrawer? = null; private var texture = 0
    private var muxer: MediaMuxer? = null; private var runs = false; private var look = -1; private var ear = -1
    private var voice: MediaFormat? = null; private val sounds = ArrayList<Sample>(); private var said = 0
    private val info = MediaCodec.BufferInfo(); private var pixels = IntArray(0)

    override fun begin(to: File, sound: ShapePcm?) {
        muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        if (sound != null && sound.frames > 0) speak(sound)
        val c = MediaCodec.createByCodecName(name); codec = c
        c.configure(MediaFormat.createVideoFormat(Mp4.AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, if (dots) MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible else MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, if (min(width, height) > 600) 4_500_000 else 2_200_000); setInteger(MediaFormat.KEY_FRAME_RATE, ShapesFilm.FPS); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        if (!dots) input = c.createInputSurface()
        c.start()
        if (!dots) { egl = easel().also { it.releaseSurface(); it.createSurface(input!!); it.makeCurrent() }; brush = GlRectDrawer(); texture = canvas() }
    }

    private fun canvas(): Int {
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_LINEAR)
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        return id[0]
    }

    override fun picture(b: Bitmap, micros: Long) {
        if (dots) return handed(b, micros)
        val e = egl!!; e.makeCurrent()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        brush!!.drawRgb(texture, UPRIGHT, width, height, 0, 0, width, height)
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR) throw IOException("graphics")
        e.swapBuffers(micros * 1000); drain(false)
    }

    private fun handed(b: Bitmap, micros: Long) {
        val c = codec!!; var tries = 0; var i = c.dequeueInputBuffer(10_000)
        while (i < 0) { drain(false); if (tries++ > 300) throw IOException("the encoder stands still"); i = c.dequeueInputBuffer(10_000) }
        val image = c.getInputImage(i) ?: throw IOException("no picture to fill"); if (pixels.size < width * height) pixels = IntArray(width * height)
        b.getPixels(pixels, 0, width, 0, 0, width, height); val p = image.planes
        inPlanes(pixels, width, height, p[0].buffer, p[0].rowStride, p[0].pixelStride, p[1].buffer, p[1].rowStride, p[1].pixelStride, p[2].buffer, p[2].rowStride, p[2].pixelStride)
        c.queueInputBuffer(i, 0, width * height * 3 / 2, micros, 0); drain(false)
    }

    /** The whole sound first: half a megabyte at most, and the file wants to know of it before it begins. */
    private fun speak(s: ShapePcm) {
        val c = MediaCodec.createEncoderByType(Mp4.AAC)
        try {
            c.configure(MediaFormat.createAudioFormat(Mp4.AAC, s.rate, s.channels).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, if (s.rate < 24_000) 32_000 * s.channels else 64_000 * s.channels) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start(); var at = 0; var fed = false; val until = System.nanoTime() + 60_000_000_000L
            while (true) {
                if (System.nanoTime() > until) throw IOException("the sound stands still")
                if (!fed) { val i = c.dequeueInputBuffer(5_000); if (i >= 0) {
                    val b = c.getInputBuffer(i)!!; b.clear(); val room = b.order(ByteOrder.nativeOrder()).asShortBuffer(); val n = min(room.remaining() / s.channels, s.frames - at); val t = at * 1_000_000L / s.rate
                    if (n <= 0) { c.queueInputBuffer(i, 0, 0, t, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { room.put(s.data, at * s.channels, n * s.channels); c.queueInputBuffer(i, 0, n * s.channels * 2, t, 0); at += n }
                } }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) voice = c.outputFormat
                if (o < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) sounds += Sample(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv(), taken(c.getOutputBuffer(o)!!))
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally { runCatching { c.stop() }; c.release() }
    }
    private fun taken(b: ByteBuffer): ByteArray { b.position(info.offset); b.limit(info.offset + info.size); return ByteArray(info.size).also { b.get(it) } }

    /** What was said until [micros]: sound and picture lie side by side in the file. */
    private fun sound(micros: Long) { while (ear >= 0 && said < sounds.size && sounds[said].at <= micros) { val s = sounds[said++]; val i = MediaCodec.BufferInfo().apply { set(0, s.data.size, s.at, s.flags) }; muxer!!.writeSampleData(ear, ByteBuffer.wrap(s.data), i) } }

    private fun drain(all: Boolean) {
        val c = codec!!; val until = System.nanoTime() + 5_000_000_000L
        while (true) {
            val o = c.dequeueOutputBuffer(info, if (all) 20_000 else 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { if (!runs) { val m = muxer!!; look = m.addTrack(c.outputFormat); voice?.let { ear = m.addTrack(it) }; m.start(); runs = true }; continue }
            if (o < 0) { if (!all) return; if (System.nanoTime() > until) throw IOException("the encoder does not end"); continue }
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                if (!runs) throw IOException("a picture before its description")
                sound(info.presentationTimeUs); val b = c.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); muxer!!.writeSampleData(look, b, info)
            }
            c.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    override fun end() {
        val c = codec!!
        if (dots) { var i = c.dequeueInputBuffer(100_000); var tries = 0; while (i < 0) { drain(false); if (tries++ > 50) throw IOException("the encoder stands still"); i = c.dequeueInputBuffer(100_000) }; c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
        else c.signalEndOfInputStream()
        drain(true); if (!runs) throw IOException("nothing came"); sound(Long.MAX_VALUE); muxer!!.stop(); runs = false
    }

    override fun drop() {
        runCatching { codec?.stop() }; runCatching { codec?.release() }; codec = null
        runCatching { if (egl != null) { egl!!.makeCurrent(); GLES20.glDeleteTextures(1, intArrayOf(texture), 0); brush?.release() } }; brush = null
        runCatching { egl?.release() }; egl = null; runCatching { input?.release() }; input = null
        if (runs) runCatching { muxer?.stop() }; runs = false; runCatching { muxer?.release() }; muxer = null; sounds.clear()
    }

    private companion object { /** A picture in memory begins at its top, one of the graphics part at its foot. */ val UPRIGHT = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f) }
}

/** Dots in red, green and blue as an encoder wants them: how light each is, and for every four of them how blue and how red. */
internal fun inPlanes(argb: IntArray, w: Int, h: Int, y: ByteBuffer, yRow: Int, yStep: Int, u: ByteBuffer, uRow: Int, uStep: Int, v: ByteBuffer, vRow: Int, vStep: Int) {
    for (j in 0 until h) for (i in 0 until w) {
        val c = argb[j * w + i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        y.put(j * yRow + i * yStep, ((66 * r + 129 * g + 25 * b + 128 shr 8) + 16).toByte())
        if (i and 1 == 0 && j and 1 == 0) {
            u.put(j / 2 * uRow + i / 2 * uStep, ((-38 * r - 74 * g + 112 * b + 128 shr 8) + 128).toByte())
            v.put(j / 2 * vRow + i / 2 * vStep, ((112 * r - 94 * g - 18 * b + 128 shr 8) + 128).toByte())
        }
    }
}
