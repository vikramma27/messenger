package app.relay.record

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.util.Log
import android.view.Surface
import app.relay.BuildConfig
import app.relay.calls.RtcStudio
import app.relay.core.Diary
import org.webrtc.EglBase
import org.webrtc.GlRectDrawer
import org.webrtc.GlTextureFrameBuffer
import org.webrtc.VideoFrame
import org.webrtc.VideoFrameDrawer
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Somebody in the picture of a recording. [picture]: their running video, null while their camera is off: then [face] stands on their [cloth]. */
class Shown(val who: String, val name: String, val own: Boolean, val picture: Any?, val speaks: Boolean, val face: Bitmap, val cloth: Int, val light: Int)

/** Makes the picture of a recording. Tests, which have no encoder, bring their own. */
interface Film {
    /** Who is in the call now. By the main thread. */
    fun show(all: List<Shown>)
    /** Everything that was drawn is with the writer when this returns. Not by the main thread. */
    fun stop()
}

/**
 * Where a recording is drawn. A decoder in software hands over its pictures row by row without a gap; unless told, the graphics part expects each
 * row to begin at a multiple of four, and tears every picture whose width is none, as those of a weak line are.
 */
internal fun easel(): EglBase = EglBase.create(RtcStudio.egl.eglBaseContext, EglBase.CONFIG_RECORDABLE).apply { createDummyPbufferSurface(); makeCurrent(); GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1) }

/**
 * Draws the call once more, for the recording alone, with the graphics part of the phone straight into the video encoder.
 *
 * WebRTC's camera and decoders wait while somebody holds one of their pictures. So a picture is never kept: it is copied at once into a texture
 * of this thread, and when this thread is busy the picture is left out. The call goes before the recording.
 */
class GlFilm private constructor(private val app: Context, private val out: ReelWriter, private val time: () -> Long, private val rests: () -> Boolean, private val plan: Plan, private val failed: () -> Unit) : Film {
    class Plan(val codec: String, val mime: String, val short: Int, val long: Int)

    /** What comes from one person's video. */
    private inner class Eye(val who: String) : VideoSink {
        var track: VideoTrack? = null
        val copy = lazy { GlTextureFrameBuffer(GLES20.GL_RGBA) }
        @Volatile var waiting = false
        @Volatile var least = 0
        private var last = 0L
        var w = 0; var h = 0; var seen = false
        override fun onFrame(f: VideoFrame) {
            val t = System.nanoTime()
            if (waiting || busy || over || t - last < 900_000_000L / fps) return
            waiting = true; last = t; f.retain()
            if (!hand.post { try { if (!over) take(f) } catch (x: Exception) { broken(x) } finally { f.release(); waiting = false } }) { f.release(); waiting = false }
        }
        private fun take(f: VideoFrame) {
            egl?.makeCurrent() ?: return
            w = f.rotatedWidth; h = f.rotatedHeight
            val k = if (least > 0) (least.toFloat() / minOf(w, h)).coerceAtMost(1f) else 1f
            val b = copy.value; b.setSize((w * k).toInt().coerceAtLeast(2), (h * k).toInt().coerceAtLeast(2))
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, b.frameBufferId)
            frames.drawFrame(f, brush, null, 0, 0, b.width, b.height)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            seen = true; changed = true
        }
    }

    private val thread = HandlerThread("reel picture", 2).apply { start() }
    private val hand = Handler(thread.looper)
    private val eyes = HashMap<String, Eye>() // main thread
    @Volatile private var scene: List<Pair<Shown, Eye>> = emptyList()
    @Volatile private var fps = 24
    @Volatile private var busy = false
    @Volatile private var over = false
    // ---- of the drawing thread
    private var egl: EglBase? = null
    private var codec: MediaCodec? = null
    private var input: Surface? = null
    private lateinit var frames: VideoFrameDrawer
    private lateinit var brush: GlRectDrawer
    private var width = 0; private var height = 0
    private var changed = true
    private val lead = Lead()
    private var begun = 0L; private var lastAt = -1L; private var first = true; private var last = 0L; private var looked = 0L; private var drawn = 0
    private val info = MediaCodec.BufferInfo()
    private val faces = HashMap<Any, IntArray>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun show(all: List<Shown>) {
        if (over) return
        eyes.keys.retainAll { k -> all.any { it.who == k }.also { if (!it) eyes[k]!!.let { e -> runCatching { e.track?.removeSink(e) }; hand.post { if (e.copy.isInitialized()) e.copy.value.release() } } } }
        scene = all.map { s ->
            val e = eyes.getOrPut(s.who) { Eye(s.who) }; val t = s.picture as? VideoTrack
            if (e.track !== t) { runCatching { e.track?.removeSink(e) }; e.track = t; hand.post { e.seen = false }; runCatching { t?.addSink(e) } }
            s to e
        }
        changed = true
    }

    private val turn = object : Runnable {
        override fun run() {
            if (over) return
            val from = System.nanoTime(); busy = true
            try { step(from) } catch (x: Exception) { return broken(x) } finally { busy = false }
            hand.postDelayed(this, (1_000L / fps - (System.nanoTime() - from) / 1_000_000).coerceAtLeast(4))
        }
    }

    private fun start() { begun = System.nanoTime(); hand.post(turn) }

    private fun step(t: Long) {
        if (t - looked > 5_000_000_000L) { looked = t; val p = app.getSystemService(PowerManager::class.java); fps = Layout.frames(if (Build.VERSION.SDK_INT >= 29) p.currentThermalStatus else 0, p.isPowerSaveMode) }
        val all = scene
        if (all.isEmpty() || rests()) return
        // Pictures come in before the encoder is there, and need a place to be copied to.
        if (egl == null) { egl = easel(); frames = VideoFrameDrawer(); brush = GlRectDrawer() }
        if (codec == null) {
            // The first picture says how the recording lies. Nobody is waited for longer than two and a half seconds.
            val other = all.firstOrNull { !it.first.own && it.second.seen }
            if (other == null && all.any { it.first.picture != null } && t - begun < 2_500_000_000L) return
            open(other?.second?.let { it.h >= it.w } ?: (app.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE))
        }
        drain(false)
        // Where nothing moves, one picture a second is enough.
        if (!changed && t - last < 1_000_000_000L) return
        val at = maxOf(time(), 0); val ms = at / 1_000_000
        if (ms <= lastAt) return
        changed = false; last = t; lastAt = ms
        egl!!.makeCurrent()
        // The first picture stands from the beginning: when the camera came later than the voices, it shows the faces.
        draw(all, ms, !first || ms < 4_000); first = false; drawn++
        egl!!.swapBuffers(at)
        drain(false)
    }

    private fun open(upright: Boolean) {
        width = if (upright) plan.short else plan.long; height = if (upright) plan.long else plan.short
        val c = MediaCodec.createByCodecName(plan.codec); codec = c
        c.configure(MediaFormat.createVideoFormat(plan.mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, if (plan.mime == Mp4.HEVC) 560_000 else 600_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 24); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        input = c.createInputSurface(); c.start()
        egl!!.run { releaseSurface(); createSurface(input!!); makeCurrent() }
    }

    private fun draw(all: List<Pair<Shown, Eye>>, ms: Long, live: Boolean) {
        val screens = all.filter { (s, e) -> live && !s.own && s.picture != null && e.seen && Layout.screen(e.w, e.h) }.map { it.first.who }.toSet()
        val big = lead.next(all.filter { !it.first.own }.map { it.first.who }, all.filter { it.first.speaks }.map { it.first.who }.toSet(), screens, ms)
        val order = all.sortedBy { (s, _) -> if (s.who == big) 0 else if (s.own) 2 else 1 }
        val plain = order.none { (s, e) -> live && s.picture != null && e.seen }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); fill(Spot(0, 0, width, height), 0xFF14110E.toInt())
        Layout.plan(width, height, order.size, plain).forEachIndexed { i, spot ->
            val (s, e) = order[i]; val large = i == 0 && !plain; val line = maxOf(2, minOf(width, height) / 180)
            if (!large) { fill(spot, if (s.speaks) s.light else 0xFF14110E.toInt()) }
            val box = if (large) spot else Spot(spot.x + line, spot.y + line, spot.w - 2 * line, spot.h - 2 * line)
            e.least = if (large) minOf(width, height) else minOf(box.w, box.h) * 5 / 4
            fill(box, s.cloth)
            if (live && s.picture != null && e.seen) {
                val b = e.copy.value
                if (large) picture(b.textureId, Layout.fit(box, b.width, b.height), 1f, 1f)
                else { val k = maxOf(box.w.toFloat() / b.width, box.h.toFloat() / b.height); picture(b.textureId, box, box.w / (b.width * k), box.h / (b.height * k)) }
            } else {
                val side = minOf(box.w, box.h) * (if (box.w < width / 2) 62 else 46) / 100; val x = box.x + (box.w - side) / 2; val y = box.y + (box.h - side) / 2 - side / 12
                if (s.speaks) texture("ring/${s.light}") { ring(s.light) }.let { val m = side * 116 / 100; veil(it[0], Spot(x - (m - side) / 2, y - (m - side) / 2, m, m)) }
                veil(texture(s.face) { s.face }[0], Spot(x, y, side, side))
            }
            val tag = texture("name/${s.name}") { tag(s.name) }; val high = (minOf(width, height) / 22).coerceAtMost(box.h / 5); val wide = (high * tag[1] / tag[2])
            if (wide > 0) { val k = minOf(1f, (box.w - 2f * high / 3) / wide); veil(tag[0], Spot(box.x + high / 3, box.y + box.h - (high * k).toInt() - high / 3, (wide * k).toInt(), (high * k).toInt())) }
        }
    }

    private fun fill(s: Spot, argb: Int) { GLES20.glEnable(GLES20.GL_SCISSOR_TEST); GLES20.glScissor(s.x, height - s.y - s.h, s.w, s.h); GLES20.glClearColor((argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glDisable(GLES20.GL_SCISSOR_TEST) }
    /** [u] and [v]: which share of the picture's width and height is shown, from its middle. */
    private fun picture(id: Int, s: Spot, u: Float, v: Float) = brush.drawRgb(id, floatArrayOf(u, 0f, 0f, 0f, 0f, v, 0f, 0f, 0f, 0f, 1f, 0f, (1 - u) / 2, (1 - v) / 2, 0f, 1f), s.w, s.h, s.x, height - s.y - s.h, s.w, s.h)
    /** A drawn picture with holes in it, over what is there. */
    private fun veil(id: Int, s: Spot) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); brush.drawRgb(id, floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f), s.w, s.h, s.x, height - s.y - s.h, s.w, s.h); GLES20.glDisable(GLES20.GL_BLEND) }

    private fun texture(key: Any, make: () -> Bitmap): IntArray = faces.getOrPut(key) {
        val b = make(); val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        for (p in listOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_LINEAR)
        for (p in listOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        intArrayOf(id[0], b.width, b.height)
    }
    private fun ring(c: Int): Bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { paint.color = c; paint.style = Paint.Style.STROKE; paint.strokeWidth = 12f; Canvas(it).drawCircle(128f, 128f, 121f, paint); paint.style = Paint.Style.FILL }
    private fun tag(name: String): Bitmap {
        paint.textSize = 34f; paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val words = android.text.TextUtils.ellipsize(name, android.text.TextPaint(paint), 420f, android.text.TextUtils.TruncateAt.END).toString()
        val w = paint.measureText(words).toInt() + 40
        return Bitmap.createBitmap(w, 56, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); paint.color = 0x99000000.toInt(); c.drawRoundRect(0f, 0f, w.toFloat(), 56f, 28f, 28f, paint); paint.color = -1; c.drawText(words, 20f, 28f - (paint.ascent() + paint.descent()) / 2, paint) }
    }

    /** What the encoder has ready goes to the writer. [all]: until its end. */
    private fun drain(all: Boolean) {
        val c = codec ?: return; val until = System.nanoTime() + 2_000_000_000L
        while (true) {
            val o = c.dequeueOutputBuffer(info, if (all) 20_000 else 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val sets = listOf("csd-0", "csd-1", "csd-2").mapNotNull { c.outputFormat.getByteBuffer(it) }.map { b -> ByteArray(b.remaining()).also { b.duplicate().get(it) } }
                out.track(Track(Track.PICTURE, plan.mime, Mp4.setup(*sets.toTypedArray()), width, height)); continue
            }
            if (o < 0) { if (all && System.nanoTime() < until) continue; return }
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val b = c.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size); val x = ByteArray(info.size).also { b.get(it) }
                out.look(info.presentationTimeUs / 1_000, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, Mp4.sample(x, plan.mime == Mp4.HEVC))
            }
            c.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    private fun broken(x: Exception) {
        if (over) return
        Log.w("record", "picture: ${x.javaClass.simpleName}"); Diary.note(Diary.Kind.BACKGROUND_FAILED, x)
        over = true; release(); failed()
    }

    private fun release() {
        runCatching { codec?.stop() }; runCatching { codec?.release() }; codec = null
        runCatching { if (::frames.isInitialized) { egl?.makeCurrent(); frames.release(); brush.release(); scene.forEach { (_, e) -> if (e.copy.isInitialized()) e.copy.value.release() }; faces.values.forEach { GLES20.glDeleteTextures(1, it, 0) } } }
        runCatching { egl?.release() }; egl = null
        runCatching { input?.release() }; input = null
    }

    override fun stop() {
        val done = CountDownLatch(1)
        Handler(app.mainLooper).post { eyes.values.forEach { e -> runCatching { e.track?.removeSink(e) }; e.track = null }; eyes.clear() }
        val said = hand.post {
            try { if (!over && codec != null) { codec!!.signalEndOfInputStream(); drain(true) } } catch (x: Exception) { Log.w("record", "picture, end: ${x.javaClass.simpleName}") } finally { over = true; release(); done.countDown() }
        }
        if (said) done.await(4, TimeUnit.SECONDS)
        thread.quitSafely()
        Log.i("record", "picture: $drawn drawn, ${width}x$height, ${plan.codec}")
    }

    companion object {
        private val plans by lazy { choose() }

        /** The encoder in the phone's own hardware: H.265 before H.264, 720 lines before 480. A virtual phone has none, there the one in software proves the way. */
        private fun choose(): Plan? {
            val all = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder } }.getOrDefault(emptyList())
            fun hard(x: MediaCodecInfo) = if (Build.VERSION.SDK_INT >= 29) x.isHardwareAccelerated else !x.name.startsWith("OMX.google.") && !x.name.startsWith("c2.android.")
            fun find(mime: String, short: Int, long: Int, hardware: Boolean) = all.firstOrNull { x -> hard(x) == hardware && x.supportedTypes.any { it.equals(mime, true) } && runCatching { x.getCapabilitiesForType(mime).videoCapabilities!!.run { isSizeSupported(short, long) && isSizeSupported(long, short) } }.getOrDefault(false) }?.let { Plan(it.name, mime, short, long) }
            for ((s, l) in listOf(720 to 1280, 480 to 848)) for (m in listOf(Mp4.HEVC, Mp4.AVC)) find(m, s, l, true)?.let { return it }
            return if (BuildConfig.DEBUG) find(Mp4.AVC, 480, 848, false) ?: find(Mp4.AVC, 352, 640, false) else null
        }

        /** Null: this phone has no encoder for a picture beside the call. */
        fun of(app: Context, out: ReelWriter, time: () -> Long, rests: () -> Boolean, failed: () -> Unit): Film? = plans?.let { GlFilm(app, out, time, rests, it, failed).apply { start() } }
    }
}
