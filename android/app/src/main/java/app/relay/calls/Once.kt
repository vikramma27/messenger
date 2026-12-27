package app.relay.calls

import android.util.Log
import org.webrtc.EncodedImage
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoEncoder
import org.webrtc.VideoFrame
import java.nio.ByteBuffer
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * One picture is encoded once, however many people get it. WebRTC gives every connection an encoder of its own, so a phone in a call of
 * eight would encode the same picture seven times. Here each connection gets a [Share] instead; all shares that want the same size stand
 * around one [Layer] with one real encoder ([chip]), and each hands the same bytes to its own connection. The bytes are sealed after that,
 * for each connection with its own key, so the encryption between the phones is untouched.
 */
internal class Once(private val now: () -> Long = System::nanoTime, private val chip: (VideoCodecInfo) -> VideoEncoder?) {
    private val layers = HashMap<String, Layer>()
    /** For measuring: pictures the real encoders made, key pictures among them, and pictures handed to connections. */
    val made = AtomicLong()
    val keys = AtomicLong()
    val given = AtomicLong()
    /** How many real encoders run now. */
    val running get() = synchronized(layers) { layers.size }

    fun encoder(info: VideoCodecInfo): VideoEncoder = Share(info)

    /** One picture on its way through a layer. [prev]: the picture the encoder made before it, on which this one builds. */
    private class Picture(val n: Int, val at: Long) {
        var lost = false
        var key = false
        var prev = NONE
        var image: EncodedImage? = null
        val askers = ArrayList<Pair<Share, Long>>()
    }

    /** What one connection takes for its encoder. */
    private inner class Share(private val info: VideoCodecInfo) : VideoEncoder {
        private val gate = Any()
        private var to: VideoEncoder.Callback? = null
        @Volatile private var layer: Layer? = null
        @Volatile var rate = 0
        @Volatile var pace = 30
        /** The last picture this connection got; it can only read one that builds on it, or a key picture. Guarded by the layer. */
        var last = NONE
        var needs = true

        override fun initEncode(s: VideoEncoder.Settings, callback: VideoEncoder.Callback): VideoCodecStatus {
            release()
            // The encoders know even sizes only, and a third of 1280 is 427: the last column or row is left out then, which nobody sees.
            val w = s.width and 1.inv(); val h = s.height and 1.inv()
            if (w == 0 || h == 0) return VideoCodecStatus.ERR_SIZE
            synchronized(gate) { to = callback }
            rate = s.startBitrate * 1000; pace = s.maxFramerate
            layer = enter(this, info, w, h) ?: return VideoCodecStatus.FALLBACK_SOFTWARE
            return VideoCodecStatus.OK
        }

        override fun release(): VideoCodecStatus {
            synchronized(gate) { to = null } // whoever hands a picture over right now is waited for: afterwards the connection may be gone
            layer?.leave(this)
            layer = null
            return VideoCodecStatus.OK
        }

        override fun encode(f: VideoFrame, x: VideoEncoder.EncodeInfo): VideoCodecStatus =
            layer?.take(this, f, x.frameTypes.any { it == EncodedImage.FrameType.VideoFrameKey }) ?: VideoCodecStatus.UNINITIALIZED

        override fun setRateAllocation(a: VideoEncoder.BitrateAllocation, fps: Int): VideoCodecStatus {
            rate = a.sum; pace = fps
            layer?.rates()
            return VideoCodecStatus.OK
        }

        /** The sizes are chosen by the call, not by each connection for all. */
        override fun getScalingSettings(): VideoEncoder.ScalingSettings = VideoEncoder.ScalingSettings.OFF
        override fun getImplementationName() = "once"
        override fun getEncoderInfo() = VideoEncoder.EncoderInfo(2, false)

        fun give(p: Picture, at: Long) {
            val i = p.image ?: return
            synchronized(gate) {
                val t = to ?: return
                val mine = EncodedImage.builder().setBuffer(i.buffer, null).setCaptureTimeNs(at).setEncodedWidth(i.encodedWidth).setEncodedHeight(i.encodedHeight)
                    .setFrameType(i.frameType).setRotation(i.rotation).setQp(i.qp).createEncodedImage()
                t.onEncodedFrame(mine, VideoEncoder.CodecSpecificInfo())
                mine.release()
                given.incrementAndGet()
            }
        }
    }

    private fun enter(x: Share, info: VideoCodecInfo, w: Int, h: Int): Layer? = synchronized(layers) {
        val key = "${info.name} ${info.params["profile-level-id"].orEmpty()} $w $h"
        val old = layers[key]
        if (old != null && old.broken && now() - old.brokenAt < REST) return null
        val l = if (old == null || old.broken) Layer(key, info, w, h).also { layers[key] = it } else old
        l.add(x)
        l
    }

    private inner class Layer(private val key: String, private val info: VideoCodecInfo, private val w: Int, private val h: Int) : VideoEncoder.Callback {
        /** WebRTC's encoders want to be spoken to from one thread; the connections come from many. */
        private val hand = ScheduledThreadPoolExecutor(1, { Thread(it, "once-$w") }, ThreadPoolExecutor.DiscardPolicy())
        private val members = LinkedHashSet<Share>()
        /** The newest pictures: a connection that asks a moment later than the others still gets the same one. */
        private val pictures = ArrayDeque<Picture>()
        private val flying = ArrayDeque<Picture>()
        private var real: VideoEncoder? = null // only [hand] touches it
        private var starts = 0
        private var next = 0
        private var made0 = NONE - 1
        private var keyAt = 0L
        private var rate = 0
        private var pace = 30
        @Volatile var broken = false
        var brokenAt = 0L
        private var closed = false

        @Synchronized fun add(x: Share) { x.last = NONE; x.needs = true; members += x; rates() }

        fun leave(x: Share) {
            synchronized(this) { if (!members.remove(x) || members.isNotEmpty() || closed) return }
            // A connection that only changes its settings leaves and comes back at once: the encoder waits a moment for it.
            hand.schedule(Runnable { shut() }, 1_500L, TimeUnit.MILLISECONDS)
        }

        private fun shut() {
            synchronized(layers) { synchronized(this) { if (members.isNotEmpty() || closed) return; closed = true; if (layers[key] === this) layers.remove(key) } }
            runCatching { real?.release() }; real = null
            hand.shutdown()
        }

        fun take(x: Share, f: VideoFrame, key: Boolean): VideoCodecStatus {
            val at = f.timestampNs
            val ready: Picture
            synchronized(this) {
                if (broken || closed) return VideoCodecStatus.FALLBACK_SOFTWARE
                if (key) x.needs = true
                var p = pictures.lastOrNull { abs(it.at - at) < SAME }
                if (p == null) {
                    if (pictures.isNotEmpty() && pictures.last().at > at) return VideoCodecStatus.NO_OUTPUT // older than what the encoder has seen
                    p = Picture(next++, at)
                    pictures += p
                    while (pictures.size > KEPT) pictures.removeFirst()
                    // The encoder is behind: this picture is left out for everybody, so nobody misses one that the others build on.
                    if (flying.size > BEHIND) p.lost = true
                    else {
                        val t = now()
                        val wait = if (members.any { it.needs && it.last == NONE }) SOON else SELDOM
                        if (members.any { it.needs } && (keyAt == 0L || t - keyAt > wait)) { p.key = true; keyAt = t }
                        f.retain()
                        flying += p
                        val mine = p
                        hand.execute { try { submit(mine, f) } finally { f.release() } }
                    }
                }
                if (p.lost) return VideoCodecStatus.NO_OUTPUT
                if (p.image == null) { p.askers += x to at; return VideoCodecStatus.OK }
                ready = p
            }
            pass(x, at, ready)
            return VideoCodecStatus.OK
        }

        private fun start(): VideoEncoder? {
            val (r, f) = synchronized(this) { rate to pace }
            val c = runCatching { chip(info) }.getOrNull() ?: return null
            val s = VideoEncoder.Settings(1, w, h, (r / 1000).coerceAtLeast(50), f.coerceIn(1, 30), 1, false, VideoEncoder.Capabilities(false))
            if (runCatching { c.initEncode(s, this) }.getOrNull() != VideoCodecStatus.OK) { runCatching { c.release() }; return null }
            c.setRateAllocation(VideoEncoder.BitrateAllocation(arrayOf(intArrayOf(r))), f)
            real = c
            return c
        }

        private fun submit(p: Picture, f: VideoFrame) {
            if (broken) return
            val c = real ?: start() ?: return fail()
            val b = f.buffer
            val said = runCatching {
                val x = VideoEncoder.EncodeInfo(arrayOf(if (p.key) EncodedImage.FrameType.VideoFrameKey else EncodedImage.FrameType.VideoFrameDelta))
                if (b.width == w && b.height == h) c.encode(f, x)
                else {
                    val near = b.width - w in 0..1 && b.height - h in 0..1 // cut, not squeezed: that costs nothing
                    val small = VideoFrame(if (near) b.cropAndScale(0, 0, w, h, w, h) else b.cropAndScale(0, 0, b.width, b.height, w, h), f.rotation, p.at)
                    try { c.encode(small, x) } finally { small.release() }
                }
            }.getOrElse { Log.w("calls", "encoder: ${it.javaClass.simpleName}"); VideoCodecStatus.ERROR }
            when (said) {
                VideoCodecStatus.OK -> Unit
                VideoCodecStatus.NO_OUTPUT -> synchronized(this) { p.lost = true; p.askers.clear(); flying.remove(p); if (p.key) keyAt = 0L }
                else -> fail()
            }
        }

        /** Twice it is started anew; after that every connection goes back to an encoder of its own. */
        private fun fail() {
            runCatching { real?.release() }; real = null
            synchronized(this) {
                flying.forEach { it.lost = true; it.askers.clear() }; flying.clear()
                members.forEach { it.needs = true }; keyAt = 0L; made0 = NONE - 1
                if (++starts > 2) { broken = true; brokenAt = now(); Log.w("calls", "one encoder for all did not work: each connection has its own again") }
            }
        }

        override fun onEncodedFrame(i: EncodedImage, info: VideoEncoder.CodecSpecificInfo) {
            // The bytes are copied: the encoder gets its own buffer back at once, however slow one of the connections is.
            val from = i.buffer.duplicate().apply { clear() }
            val bytes = ByteBuffer.allocateDirect(from.capacity()).apply { put(from); rewind() }
            val p: Picture
            val out: List<Pair<Share, Long>>
            synchronized(this) {
                while (flying.isNotEmpty() && flying.first().at < i.captureTimeNs) flying.removeFirst().lost = true
                p = flying.firstOrNull()?.takeIf { it.at == i.captureTimeNs } ?: return
                flying.removeFirst()
                p.key = i.frameType == EncodedImage.FrameType.VideoFrameKey
                p.prev = made0; made0 = p.n
                p.image = EncodedImage.builder().setBuffer(bytes, null).setCaptureTimeNs(p.at).setEncodedWidth(i.encodedWidth).setEncodedHeight(i.encodedHeight)
                    .setFrameType(i.frameType).setRotation(i.rotation).setQp(i.qp).createEncodedImage()
                out = p.askers.toList(); p.askers.clear()
            }
            made.incrementAndGet(); if (p.key) keys.incrementAndGet()
            out.forEach { (x, at) -> pass(x, at, p) }
        }

        /** Handed over only when the other side can read it: a key picture, or one that builds on what it has. Else it waits for the next key picture. */
        private fun pass(x: Share, at: Long, p: Picture) {
            synchronized(this) {
                if (x !in members) return
                if (!p.key && x.last != p.prev) { x.needs = true; return }
                x.last = p.n
                if (p.key) x.needs = false
            }
            x.give(p, at)
        }

        /** What the slowest line can take, but never less than half of the best: a much slower one is given smaller pictures by the call. */
        @Synchronized fun rates() {
            val all = members.map { it.rate }.filter { it > 0 }
            if (all.isEmpty() || closed) return
            val r = maxOf(all.min(), all.max() / 2)
            val f = members.maxOf { it.pace }.coerceIn(1, 30)
            if (abs(r - rate) <= rate / 20 && f == pace) return
            rate = r; pace = f
            hand.execute { runCatching { real?.setRateAllocation(VideoEncoder.BitrateAllocation(arrayOf(intArrayOf(r))), f) } }
        }
    }

    private companion object {
        const val NONE = -1
        /** Two connections speak of the same picture when their times are closer than this. */
        const val SAME = 4_000_000L
        const val KEPT = 8
        const val BEHIND = 3
        /** A key picture is large, and everybody gets it: at once for who has nothing yet, once a second for who lost something. */
        const val SOON = 300_000_000L
        const val SELDOM = 1_000_000_000L
        const val REST = 30_000_000_000L
    }
}
