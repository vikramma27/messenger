package app.relay.calls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.opengl.GLES20
import android.os.Process
import android.util.Log
import app.relay.core.Ice
import app.relay.graph
import app.relay.record.easel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.EncodedImage
import org.webrtc.JavaI420Buffer
import org.webrtc.RTCStatsReport
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoCodecStatus
import org.webrtc.VideoDecoder
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoFrame
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.sin

/** At which pitch each of three clients speaks, in hertz. */
private val PITCHES = listOf(500, 820, 1240)

/**
 * Only in the second app for the try-outs: one phone of a call of [people] in this process, with real connections, real encoders and real
 * sealing; the other people are only the far ends of its lines. It measures what one phone has to do in such a call.
 * See scripts/device/trial.py. Nothing of it touches the service.
 */
class Trial : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val g = c.graph
        g.scope.launch(Dispatchers.Default) {
            val said = runCatching { i.getStringExtra("door")?.let { door(c.applicationContext, it) } ?: i.getStringExtra("knot")?.let { knot(c.applicationContext, it == "direct") } ?: i.getStringExtra("help")?.let { help(c.applicationContext) } ?: i.getStringExtra("film")?.let { film(c.applicationContext) } ?: i.getStringExtra("leaks")?.let { leaks(c.applicationContext) } ?: run(c.applicationContext, i) }.getOrElse { JSONObject().put("broken", it.toString()) }
            Log.i(TAG, "result $said")
        }
    }

    /** The far end counts the pictures that arrive; only the first [real] of them are decoded, so that the load of sending is seen alone. */
    private class Far(private val real: Int, soft: Boolean) : VideoDecoderFactory {
        private val own by lazy { if (soft) org.webrtc.SoftwareVideoDecoderFactory() else DefaultVideoDecoderFactory(RtcStudio.egl.eglBaseContext) } // WebRTC has to be loaded before
        private val n = AtomicInteger()
        val got = AtomicLong(); val keys = AtomicLong()
        override fun getSupportedCodecs(): Array<VideoCodecInfo> = own.supportedCodecs
        override fun createDecoder(i: VideoCodecInfo): VideoDecoder? = if (n.getAndIncrement() < real) own.createDecoder(i) else object : VideoDecoder {
            override fun initDecode(s: VideoDecoder.Settings?, back: VideoDecoder.Callback?) = VideoCodecStatus.OK
            override fun release() = VideoCodecStatus.OK
            override fun decode(f: EncodedImage, x: VideoDecoder.DecodeInfo?): VideoCodecStatus { got.incrementAndGet(); if (f.frameType == EncodedImage.FrameType.VideoFrameKey) keys.incrementAndGet(); return VideoCodecStatus.OK }
            override fun getImplementationName() = "count"
        }
    }

    /**
     * Two real clients that never hear each other's addresses. Each is told only a UDP port of this process as the address of the other, and
     * what arrives at one port leaves from the other one, as it will when a third phone passes it on. [at]: an address, or "own" for that of
     * this phone. It says whether WebRTC takes such an address, and what kinds of packets went through.
     */
    private suspend fun door(app: Context, at: String): JSONObject {
        val here: InetAddress = if (at != "own") InetAddress.getByName(at)
            else NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }.first { it is Inet4Address }
        val doors = List(2) { DatagramSocket(InetSocketAddress(here, 0)) }
        val from = AtomicReferenceArray<SocketAddress?>(2) // where the packets of each client come from
        val search = AtomicLong(); val keys = AtomicLong(); val media = AtomicLong(); val other = AtomicLong(); val early = AtomicLong()
        doors.forEachIndexed { n, d ->
            Thread({
                val p = DatagramPacket(ByteArray(2_000), 2_000)
                while (!d.isClosed) runCatching {
                    p.length = 2_000; d.receive(p)
                    from.set(n, p.socketAddress)
                    // The first byte tells the kinds apart (RFC 7983).
                    when (p.data[0].toInt() and 0xff) { in 0..3 -> search; in 20..63 -> keys; in 128..191 -> media; else -> other }.incrementAndGet()
                    val to = from.get(1 - n)
                    if (to == null) early.incrementAndGet() else doors[1 - n].send(DatagramPacket(p.data, p.length, to))
                }
            }, "try-out-door-$n").start()
        }
        val mouth = JavaAudioDeviceModule.AudioBufferCallback { b, _, _, _, bytes, time -> for (k in 0 until bytes / 2) b.putShort(k * 2, if (k / 40 % 2 == 0) 3000 else -3000); time }
        val a = RtcStudio(app, null, mouth); val b = RtcStudio(app, null, mouth)
        try {
            a.open(); b.open(); a.mic(true); b.mic(true)
            val up = AtomicInteger(); val both = CompletableDeferred<Unit>(); val withheld = AtomicInteger()
            class End : Wire.Events {
                private var was = false
                override fun ice(x: Ice) { withheld.incrementAndGet() } // the real addresses stay here
                @Synchronized override fun up() { if (!was) { was = true; if (up.incrementAndGet() == 2) both.complete(Unit) } }
                override fun lost() = Unit
                override fun picture(track: Any?) = Unit
                override fun loud(v: Float) = Unit
            }
            val wa = a.wire(null, false, End()); val wb = b.wire(null, false, End())
            val t0 = System.nanoTime()
            val offer = wa.offer(false)!!; val answer = wb.answer(offer)!!; wa.accept(answer)
            listOf(wa, wb).forEachIndexed { n, w -> w.add(Ice("0", 0, "candidate:1 1 udp 1 ${here.hostAddress} ${doors[n].localPort} typ host")) }
            val joined = withTimeoutOrNull(30_000) { both.await() } != null
            val ms = (System.nanoTime() - t0) / 1_000_000
            if (joined) delay(5_000)
            val ports = JSONArray(); var got = 0L
            for (r in a.reports() + b.reports()) {
                val all = r.statsMap
                val pair = (all.values.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String)?.let { all[it] }
                ports.put(((pair?.members?.get("remoteCandidateId") as? String)?.let { all[it] }?.members?.get("port") as? Number)?.toInt() ?: 0)
                all.values.filter { it.type == "inbound-rtp" && it.members["kind"] == "audio" }.forEach { got += (it.members["packetsReceived"] as? Number)?.toLong() ?: 0L }
            }
            return JSONObject().put("at", at).put("address", if (here.isLoopbackAddress) "loopback" else "own").put("joined", joined).put("ms", ms).put("withheld", withheld.get())
                .put("doors", JSONArray(doors.map { it.localPort })).put("chosen", ports).put("voice_packets", got)
                .put("search", search.get()).put("keys", keys.get()).put("media", media.get()).put("other", other.get()).put("early", early.get())
        } finally { a.close(); b.close(); doors.forEach { it.close() } }
    }

    /**
     * Three real clients. The first two never hear each other's addresses; both reach the third, which passes on, with the part and the data
     * lines the app has. It says how long they took, whether their voices came, and what kinds of packets the third one saw.
     */
    /** What arrives of a voice, measured at the pitches of all three: in tenths of a second, so that they are told apart by far. */
    private class Ear {
        private val part = DoubleArray(4_800); private var n = 0
        private val power = DoubleArray(PITCHES.size); private var loud = 0; private var all = 0
        @Synchronized fun hears(x: ByteBuffer, bytes: Int, rate: Int, channels: Int) {
            val s = x.duplicate().order(java.nio.ByteOrder.nativeOrder()); val from = s.position()
            for (k in 0 until bytes / 2 / channels) { part[n++] = s.getShort(from + k * 2 * channels).toDouble(); if (n == rate / 10) { weigh(rate); n = 0 } }
        }
        private fun weigh(rate: Int) {
            all++
            var sum = 0.0; for (k in 0 until n) sum += part[k] * part[k]
            if (kotlin.math.sqrt(sum / n) < 300) return
            loud++
            PITCHES.forEachIndexed { i, hz ->
                var re = 0.0; var im = 0.0
                for (k in 0 until n) { val w = 0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * k / n); val a = 2 * Math.PI * hz * k / rate; re += part[k] * w * kotlin.math.cos(a); im += part[k] * w * sin(a) }
                power[i] += re * re + im * im
            }
        }
        /** Power at each pitch, as a share of the strongest; how many tenths of a second were loud, of how many that came. */
        @Synchronized fun said(): JSONObject { val top = power.max().coerceAtLeast(1.0); return JSONObject().put("share", JSONArray(power.map { Math.round(it / top * 1e5) / 1e5 })).put("loud", loud).put("of", all) }
    }

    private suspend fun help(app: Context): JSONObject {
        // Each speaks at a pitch of its own, so that what arrives says whose voice it is.
        val names = listOf("Guest", "Player", "Host"); val studios = PITCHES.map { RtcStudio(app, null, Pretended(it)) }
        val ears = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, Ear>()
        class Phone(val n: Int) : Passage.Host {
            val lines = java.util.concurrent.ConcurrentHashMap<String, Wire>(); val up = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val passer = Passer(names[n], this, android.os.SystemClock::elapsedRealtime)
            val ports = AtomicInteger()
            override fun reaches(who: String) = n == 2 && who in up && lines[who]?.beside == true || who == names[2] && who in up && lines[who]?.beside == true
            override fun send(who: String, packet: ByteBuffer): Boolean {
                if (n == 2 && packet.remaining() > 2 && packet.get(packet.position()) == Passer.CARRY) { val at = packet.position() + 2 + packet.get(packet.position() + 1); if (at < packet.limit()) kind(packet.get(at)) }
                return lines[who]?.side(packet) == true
            }
            override fun willing() = n == 2
            override fun way(who: String, at: InetSocketAddress?) { if (at != null) ports.incrementAndGet(); lines[who]?.way(at) }
            val search = AtomicLong(); val keys = AtomicLong(); val media = AtomicLong(); val other = AtomicLong()
            private fun kind(b: Byte) { when (b.toInt() and 0xff) { in 0..3 -> search; in 20..63 -> keys; in 128..191 -> media; else -> other }.incrementAndGet() }
        }
        val phones = names.indices.map { Phone(it) }; val hand = hand()
        try {
            studios.forEach { it.open(); it.mic(true); it.many = true }
            val both = CompletableDeferred<Unit>(); val n = AtomicInteger(); val withheld = AtomicInteger()
            suspend fun tie(a: Int, b: Int, open: Boolean) {
                class End(val me: Int, val who: Int) : Wire.Events {
                    var other: Wire? = null; val early = ArrayList<Ice>(); private var was = false
                    override fun ice(x: Ice) { if (!open) withheld.incrementAndGet() else hand.execute { give(x) } }
                    @Synchronized private fun give(x: Ice) { val o = other; if (o == null) early += x else o.add(x) }
                    @Synchronized fun to(w: Wire) { other = w; early.forEach(w::add); early.clear() }
                    override fun up() { phones[me].up += names[who]; phones[me].passer.changed(names[who]); if (!open && !was) { was = true; if (n.incrementAndGet() == 2) both.complete(Unit) } }
                    override fun lost() { phones[me].up -= names[who]; phones[me].passer.changed(names[who]) }
                    override fun side(packet: ByteBuffer) = phones[me].passer.arrived(names[who], packet)
                    override fun sided() = phones[me].passer.changed(names[who])
                    override fun picture(track: Any?) = Unit
                    override fun loud(v: Float) = Unit
                    override fun sound(x: ByteBuffer, n: Int, rate: Int, channels: Int) { ears.getOrPut(me to who) { Ear() }.hears(x, n, rate, channels) }
                }
                val ea = End(a, b); val eb = End(b, a)
                val wa = studios[a].wire(null, false, ea); val wb = studios[b].wire(null, false, eb)
                phones[a].lines[names[b]] = wa; phones[b].lines[names[a]] = wb
                val offer = wa.offer(false)!!; val answer = wb.answer(offer)!!; wa.accept(answer)
                ea.to(wb); eb.to(wa)
            }
            tie(0, 2, true); tie(1, 2, true); tie(0, 1, false)
            delay(4_000)
            val alone = n.get(); val t0 = System.nanoTime()
            phones[0].passer.seek(names[1]); phones[1].passer.seek(names[0])
            val joined = withTimeoutOrNull(40_000) { both.await() } != null
            val ms = (System.nanoTime() - t0) / 1_000_000
            ears.clear() // from here on, and for two turns of both voices
            delay(17_000)
            val got = JSONArray(); val passed = JSONArray(); val heard = JSONArray()
            ears.entries.sortedBy { it.key.first * 3 + it.key.second }.forEach { (k, ear) -> heard.put(ear.said().put("at", names[k.first]).put("from", names[k.second]).put("pitch", PITCHES[k.second])) }
            for (k in 0..1) { val w = phones[k].lines[names[1 - k]]!!; passed.put(w.health()?.passed) }
            // the voice that came over the line between the first two, at each end: its line is the one without an address of its own
            for (k in 0..1) studios[k].reports().forEach { r -> r.statsMap.values.filter { it.type == "inbound-rtp" && it.members["kind"] == "audio" }.forEach { got.put((it.members["packetsReceived"] as? Number)?.toLong() ?: 0L) } }
            return JSONObject().put("help", true).put("before", alone).put("joined", joined).put("ms", ms).put("withheld", withheld.get()).put("passed", passed).put("voice_packets", got).put("heard", heard)
                .put("ports", phones[0].ports.get() + phones[1].ports.get()).put("helping", phones[2].passer.helping.value.size)
                .put("search", phones[2].search.get()).put("keys", phones[2].keys.get()).put("media", phones[2].media.get()).put("other", phones[2].other.get())
        } finally { rest(hand); phones.forEach { it.passer.close() }; studios.forEach { it.close() } }
    }

    /**
     * Both ends of a line live in this process, each with a thread of WebRTC's own that tells what it found and that every question to that end waits
     * for. If one end hands its address to the other from that thread, and the other does the same at that moment, each waits for the other for ever.
     * So a hand of its own carries them over, as the app does it with everything WebRTC tells.
     */
    private fun hand() = java.util.concurrent.ThreadPoolExecutor(1, 1, 1, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue(), java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())
    private fun rest(x: java.util.concurrent.ThreadPoolExecutor) { x.shutdownNow(); x.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS) }

    /** Forces that moment: both ends stand in their callback before either goes on. [direct]: from there straight to the other end; else by a hand. Then one end is asked how it is, as the clock of a call does it. */
    private suspend fun knot(app: Context, direct: Boolean): JSONObject {
        val a = RtcStudio(app); val b = RtcStudio(app); a.open(); b.open(); a.mic(true); b.mic(true)
        val hand = hand(); val armed = java.util.concurrent.atomic.AtomicBoolean(); val both = java.util.concurrent.CyclicBarrier(2); val met = AtomicInteger(); val given = AtomicInteger()
        class End : Wire.Events {
            @Volatile var other: Wire? = null
            val early = java.util.concurrent.CopyOnWriteArrayList<Ice>(); private val once = java.util.concurrent.atomic.AtomicBoolean()
            override fun ice(x: Ice) {
                val o = other
                if (!armed.get() || o == null) { early += x; return }
                if (!once.compareAndSet(false, true)) return
                if (runCatching { both.await(20, java.util.concurrent.TimeUnit.SECONDS) }.isSuccess) met.incrementAndGet()
                if (direct) { o.add(x); given.incrementAndGet() } else hand.execute { o.add(x); given.incrementAndGet() }
            }
            val on = CompletableDeferred<Unit>()
            override fun up() { on.complete(Unit) }
            override fun lost() = Unit
            override fun picture(track: Any?) = Unit
            override fun loud(v: Float) = Unit
        }
        val ea = End(); val eb = End(); val wa = a.wire(null, false, ea); val wb = b.wire(null, false, eb)
        val offer = wa.offer(false)!!; val answer = wb.answer(offer)!!; wa.accept(answer)
        delay(1_500); ea.early.forEach(wb::add); eb.early.forEach(wa::add)
        val up = withTimeoutOrNull(20_000) { ea.on.await(); eb.on.await() } != null
        ea.other = wb; eb.other = wa; armed.set(true)
        val apart = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO) // what stands stands here, and holds nothing else up
        apart.launch { runCatching { wa.offer(true) } }; apart.launch { runCatching { wb.offer(true) } } // both look for their addresses anew
        val end = System.nanoTime() + 25_000_000_000; while (met.get() < 2 && System.nanoTime() < end) delay(100)
        delay(4_000)
        val stand = JSONArray()
        Thread.getAllStackTraces().filter { (_, s) -> s.any { it.methodName.endsWith("ddIceCandidate") } }.forEach { (t, s) -> stand.put(t.name + ": " + s.take(9).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName }) }
        val asked = CompletableDeferred<String>(); val t0 = System.nanoTime()
        apart.launch { val h = wa.health(); asked.complete((if (h == null) "nothing" else "said") + " after " + (System.nanoTime() - t0) / 1_000_000 + " ms") }
        val said = withTimeoutOrNull(12_000) { asked.await() } ?: "whoever asked stands too"
        if (stand.length() == 0) { rest(hand); a.close(); b.close() }
        return JSONObject().put("knot", if (direct) "direct" else "handed over").put("up", up).put("met", met.get()).put("given", given.get()).put("stand", stand).put("asked", said)
    }

    /**
     * Pictures as a decoder in software hands them over, left dark and right light, at the widths a weak line brings. Drawn where a recording is drawn, and once
     * more without the setting made there: in how many rows does a dark or a light place stand on the wrong side?
     */
    private suspend fun film(app: Context): JSONObject {
        val studio = RtcStudio(app); studio.open() // loads WebRTC
        val egl = easel(); val frames = org.webrtc.VideoFrameDrawer(); val brush = org.webrtc.GlRectDrawer(); val copy = org.webrtc.GlTextureFrameBuffer(GLES20.GL_RGBA)
        val mine = IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_UNPACK_ALIGNMENT, it, 0) }[0] // what the app itself chose
        fun torn(w: Int, h: Int): Int {
            val half = (w + 1) / 2; val low = (h + 1) / 2
            fun plane(wide: Int, high: Int, left: Int, right: Int) = ByteBuffer.allocateDirect((wide + 4) * high).also { for (y in 0 until high) for (x in 0 until wide) it.put(y * wide + x, (if (x < wide / 2) left else right).toByte()) }
            val f = VideoFrame(JavaI420Buffer.wrap(w, h, plane(w, h, 40, 210), w, plane(half, low, 90, 160), half, plane(half, low, 160, 90), half, null), 0, System.nanoTime())
            copy.setSize(w, h); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, copy.frameBufferId); frames.drawFrame(f, brush, null, 0, 0, w, h); f.release()
            val b = ByteBuffer.allocateDirect(w * h * 4); GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            fun green(x: Int, y: Int) = b.get((y * w + x) * 4 + 1).toInt() and 255
            return (0 until h).count { y -> green(w / 4, y) > 90 || green(w * 3 / 4, y) < 160 }
        }
        val said = JSONObject()
        for ((w, h) in listOf(320 to 568, 270 to 480, 202 to 360, 180 to 320, 135 to 240, 90 to 160)) {
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4); val without = torn(w, h)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, mine); said.put("${w}x$h", JSONArray(listOf(torn(w, h), without)))
        }
        frames.release(); brush.release(); copy.release(); egl.release(); studio.close()
        return said
    }

    private suspend fun run(app: Context, i: Intent): JSONObject {
        val people = i.getIntExtra("people", 4); val seconds = i.getIntExtra("seconds", 20)
        val video = i.getBooleanExtra("video", true); val once = i.getBooleanExtra("once", true); val talk = i.getBooleanExtra("talk", true)
        val far = Far(i.getIntExtra("real", 0), i.getBooleanExtra("soft", false))
        val lines = people - 1
        var turn = 0.0
        // A voice of three tones that swells and rests as talking does; with [talk] off the microphone hears nothing.
        val mouth = JavaAudioDeviceModule.AudioBufferCallback { b, _, channels, rate, bytes, at ->
            val s = b.duplicate().order(java.nio.ByteOrder.nativeOrder()); val n = bytes / 2
            for (k in 0 until n) { if (k % channels == 0) turn += 1.0 / rate; s.putShort(k * 2, if (!talk) 0 else ((sin(turn * 1130) + sin(turn * 2890) * 0.6 + sin(turn * 6100) * 0.3) * 6000 * (0.5 + 0.5 * sin(turn * 9))).toInt().toShort()) }
            at
        }
        val quiet = JavaAudioDeviceModule.AudioBufferCallback { b, _, _, _, bytes, at -> for (k in 0 until bytes / 2) b.putShort(k * 2, 0); at }
        val a = RtcStudio(app, null, mouth); val b = RtcStudio(app, far, quiet)
        a.open(); b.open(); a.mic(true); b.mic(true); a.many = once
        val up = AtomicInteger(); val all = CompletableDeferred<Unit>()
        val eye = Eye(); val hand = hand()
        class End(val there: Boolean) : Wire.Events {
            var other: Wire? = null; val early = ArrayList<Ice>()
            override fun ice(x: Ice) = hand.execute { give(x) }
            @Synchronized private fun give(x: Ice) { val o = other; if (o == null) early += x else o.add(x) }
            @Synchronized fun to(w: Wire) { other = w; early.forEach(w::add); early.clear() }
            var was = false
            override fun up() { if (!was) { was = true; if (up.incrementAndGet() == lines * 2) all.complete(Unit) } }
            override fun lost() = Unit
            override fun picture(track: Any?) { if (there && track is org.webrtc.VideoTrack) track.addSink(eye) }
            override fun loud(v: Float) = Unit
        }
        val t0 = System.nanoTime()
        val near = ArrayList<Wire>()
        repeat(lines) {
            val ea = End(false); val eb = End(true)
            val wa = a.wire(null, false, ea); val wb = b.wire(null, false, eb)
            near += wa
            val offer = wa.offer(false)!!; val answer = wb.answer(offer)!!; wa.accept(answer)
            ea.to(wb); eb.to(wa)
        }
        val joined = withTimeoutOrNull(60_000) { all.await() } != null
        val connect = (System.nanoTime() - t0) / 1_000_000
        Log.i(TAG, "connected ${up.get()} after $connect ms")
        near.forEach { it.share(lines, false) }
        val feed = if (video) feed(a) else null
        delay(8_000) // the lines find their speed first
        Log.i(TAG, "measures")
        val before = totals(a.reports()); val got0 = far.got.get(); val keys0 = far.keys.get(); val made0 = a.once.made.get(); val k0 = a.once.keys.get(); val given0 = a.once.given.get()
        val cpu0 = Process.getElapsedCpuTime(); val th0 = threads(); val w0 = System.nanoTime()
        Log.i(TAG, "begin")
        delay(seconds * 1000L)
        val wall = (System.nanoTime() - w0) / 1e9
        val cpu = Process.getElapsedCpuTime() - cpu0; val th = threads()
        Log.i(TAG, "end")
        if (i.getIntExtra("real", 0) > 0) eye.take(File(app.filesDir, "seen.pgm"))
        val after = totals(a.reports()); Log.i(TAG, "counted near"); val end = b.reports(); Log.i(TAG, "counted far")
        val out = JSONObject().put("people", people).put("once", once).put("video", video).put("talk", talk).put("real", i.getIntExtra("real", 0)).put("seconds", wall).put("joined", joined).put("up", up.get()).put("connect_ms", connect)
            .put("cpu_percent", cpu / wall / 10).put("memory_mb", Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_000_000 }).put("native_mb", android.os.Debug.getNativeHeapAllocatedSize() / 1_000_000)
            .put("threads", JSONObject().apply { th.map { (k, v) -> k to v - (th0[k] ?: 0) }.sortedByDescending { it.second }.take(9).forEach { (k, v) -> put(k, Math.round(v * 10 / wall / 10 * 10) / 10.0) } })
            .put("count", Thread.activeCount()).put("fed_fps", feed?.let { (it.first.get()) / (wall + 8) } ?: 0)
            .put("encoded_fps", (after.frames - before.frames) / wall / lines).put("kbit_each", (after.bytes - before.bytes) * 8 / wall / 1000 / lines).put("sound_kbit_each", (after.sound - before.sound) * 8 / wall / 1000 / lines)
            .put("size", after.size).put("by", after.by).put("codec", after.codec).put("limited", after.limited).put("encode_ms", if (after.frames > before.frames) (after.time - before.time) * 1000 / (after.frames - before.frames) else 0)
            .put("asked_keys", after.pli - before.pli)
            .put("got_fps_each", (far.got.get() - got0) / wall / maxOf(1, lines - i.getIntExtra("real", 0))).put("got_keys", far.keys.get() - keys0).put("made", a.once.made.get() - made0).put("made_keys", a.once.keys.get() - k0).put("given", a.once.given.get() - given0).put("encoders", a.once.running)
        val inside = JSONArray()
        end.forEach { r -> r.statsMap.values.filter { it.type == "inbound-rtp" && it.members["kind"] == "video" && ((it.members["framesDecoded"] as? Number)?.toLong() ?: 0) > 0 }.forEach { x -> inside.put(JSONObject().put("decoded", x.members["framesDecoded"]).put("dropped", x.members["framesDropped"]).put("froze", x.members["freezeCount"]).put("w", x.members["frameWidth"]).put("ms", ((x.members["totalDecodeTime"] as? Number)?.toDouble() ?: 0.0) * 1000 / ((x.members["framesDecoded"] as Number).toLong())).put("by", x.members["decoderImplementation"])) } }
        out.put("decoded", inside).put("seen", eye.size)
        feed?.second?.set(1)
        rest(hand); a.close(); Log.i(TAG, "closed near"); b.close(); Log.i(TAG, "closed far")
        return out
    }

    /**
     * What must never leave a phone, measured at the other end of a real connection: nothing of a voice that is muted, no picture in a voice call, and
     * nothing of either once somebody has hung up. This end speaks all the time, so that every gap is heard; what the microphone brings is laid in behind
     * the first of its two locks, so the second one is measured alone. Everything runs on the main thread, as the calls do.
     */
    private suspend fun leaks(app: Context): JSONObject = kotlinx.coroutines.withContext(Dispatchers.Main) {
        var turn = 0.0
        val mouth = JavaAudioDeviceModule.AudioBufferCallback { b, _, channels, rate, bytes, at ->
            val s = b.duplicate().order(java.nio.ByteOrder.nativeOrder())
            for (k in 0 until bytes / 2) { if (k % channels == 0) turn += 1.0 / rate; s.putShort(k * 2, ((sin(turn * 1130) + sin(turn * 2890) * 0.6 + sin(turn * 6100) * 0.3) * 6000 * (0.5 + 0.5 * sin(turn * 9))).toInt().toShort()) }
            at
        }
        val quiet = JavaAudioDeviceModule.AudioBufferCallback { b, _, _, _, bytes, at -> for (k in 0 until bytes / 2) b.putShort(k * 2, 0); at }
        val a = RtcStudio(app, null, mouth); val b = RtcStudio(app, null, quiet); a.open(); b.open()
        val loudest = AtomicInteger(); val parts = AtomicInteger(); val pictures = AtomicInteger(); val bright = AtomicInteger(); val lastLoud = AtomicLong(); val lastBright = AtomicLong()
        // A track that is switched off may still send black pictures; a bright place means that something of the room is seen.
        val eye = org.webrtc.VideoSink { f ->
            val x = f.buffer.toI420() ?: return@VideoSink
            try { pictures.incrementAndGet(); if ((8 until x.height step 24).any { r -> (8 until x.width step 24).any { c -> x.dataY.get(r * x.strideY + c).toInt() and 255 > 48 } }) { bright.incrementAndGet(); lastBright.set(System.nanoTime()) } } finally { x.release() }
        }
        class End(val far: Boolean) : Wire.Events {
            private var other: Wire? = null; private val early = ArrayList<Ice>(); val on = CompletableDeferred<Unit>()
            override fun ice(x: Ice) { app.graph.scope.launch { val o = other; if (o == null) early += x else o.add(x) } }
            fun to(w: Wire) { other = w; early.forEach(w::add); early.clear() }
            override fun up() { on.complete(Unit) }
            override fun lost() = Unit
            override fun picture(track: Any?) { if (far && track is org.webrtc.VideoTrack) track.addSink(eye) }
            override fun loud(v: Float) = Unit
            override fun sound(x: ByteBuffer, n: Int, rate: Int, channels: Int) {
                if (!far || n < 2) return
                val s = x.duplicate().order(java.nio.ByteOrder.nativeOrder()); val from = s.position(); var sum = 0.0
                for (k in 0 until n / 2) { val v = s.getShort(from + k * 2).toDouble(); sum += v * v }
                val rms = kotlin.math.sqrt(sum / (n / 2)).toInt()
                parts.incrementAndGet(); loudest.accumulateAndGet(rms, ::maxOf); if (rms > QUIET) lastLoud.set(System.nanoTime())
            }
        }
        suspend fun tie(): Pair<Wire, Wire> {
            val ea = End(false); val eb = End(true); val wa = a.wire(null, false, ea); val wb = b.wire(null, false, eb)
            val offer = wa.offer(false)!!; val answer = wb.answer(offer)!!; wa.accept(answer); ea.to(wb); eb.to(wa)
            check(withTimeoutOrNull(30_000) { ea.on.await(); eb.on.await() } != null) { "no connection" }
            return wa to wb
        }
        val out = JSONObject()
        /** What the far end hears and sees in [ms], from a second after the switch on: what was under way by then has come in. */
        suspend fun far(name: String, ms: Long = 3_000, after: Long = 1_000) {
            delay(after); loudest.set(0); parts.set(0); pictures.set(0); bright.set(0); delay(ms)
            out.put(name, JSONObject().put("loudest", loudest.get()).put("parts", parts.get()).put("pictures", pictures.get()).put("bright", bright.get())); Log.i(TAG, "$name ${out.get(name)}")
        }
        fun since(t: Long, last: AtomicLong) = maxOf(0L, last.get() - t) / 1_000_000
        suspend fun until(ms: Long, ok: () -> Boolean) = withTimeoutOrNull(ms) { while (!ok()) delay(50) } != null
        var w = tie()
        far("shut") // nobody has opened the microphone yet
        a.mic(true); far("speaks")
        var t = System.nanoTime(); a.mic(false); far("muted"); out.put("mute_ms", since(t, lastLoud))
        a.sound(false); a.thrift(true); w.first.share(1, true); a.sound(true); a.thrift(false); w.first.share(1, false)
        w.second.answer(w.first.offer(true)!!)!!.let { w.first.accept(it) }; far("restart") // the way is looked for anew
        w.first.close(); w.second.close(); w = tie(); far("anew") // the other person comes back with a new connection
        val sent = totals(a.reports() + b.reports()); out.put("frames", sent.frames) // up to here it was a voice call
        a.mic(true); far("again")
        val films = a.camera(true, true); until(20_000) { bright.get() > 0 }; far("filmed"); out.put("films", films)
        t = System.nanoTime(); a.camera(false, true); far("dark"); out.put("dark_ms", since(t, lastBright))
        for (k in 0 until 8) { a.camera(true, k % 2 == 0); delay(k * 90L); a.camera(false, true) } // off again while it is still opening
        far("quick")
        a.camera(true, true); until(20_000) { bright.get() > 5 }; far("both", 1_500)
        t = System.nanoTime(); a.cut(); far("cut"); out.put("cut_sound_ms", since(t, lastLoud)).put("cut_picture_ms", since(t, lastBright)) // the line itself still stands
        a.mic(true); a.camera(true, true); a.screen(Intent()) {}; far("late") // whatever is asked for afterwards
        a.close()
        suspend fun came() = b.reports().sumOf { r -> r.statsMap.values.filter { it.type == "inbound-rtp" }.sumOf { (it.members["packetsReceived"] as? Number)?.toLong() ?: 0L } }
        delay(500); val before = came(); delay(3_000); out.put("packets_after", came() - before)
        b.close()
        // Hung up while both are still agreeing, a moment later each time: nobody waits for ever, and the app does not fall over a connection that is gone.
        val c = RtcStudio(app, null, quiet); val d = RtcStudio(app, null, quiet); c.open(); d.open(); var stood = 0; var agreed = 0
        for (k in 0 until 60) {
            val x = c.wire(null, false, End(false)); val y = d.wire(null, false, End(false))
            val job = app.graph.scope.launch { val o = x.offer(false) ?: return@launch; val n = y.answer(o) ?: return@launch; x.accept(n); if (y.offer(true) != null) agreed++ }
            delay(k * 2L); x.close(); y.close()
            if (withTimeoutOrNull(3_000) { job.join() } == null) { stood++; job.cancel() }
        }
        c.close(); d.close()
        out.put("stood", stood).put("agreed", agreed)
    }

    /** Keeps one picture as the far end shows it, its brightness only, to be laid beside the one that was filmed. */
    private class Eye : org.webrtc.VideoSink {
        @Volatile var size = ""
        @Volatile private var asked: Pair<File, java.util.concurrent.CountDownLatch>? = null
        fun take(f: File) { val done = java.util.concurrent.CountDownLatch(1); asked = f to done; done.await(3, java.util.concurrent.TimeUnit.SECONDS) }
        override fun onFrame(f: VideoFrame) {
            val (to, done) = synchronized(this) { asked.also { asked = null } } ?: return
            val x = f.buffer.toI420() ?: return done.countDown()
            try {
                size = "${x.width}x${x.height}"
                java.io.BufferedOutputStream(to.outputStream()).use { o -> o.write("P5 ${x.width} ${x.height} 255\n".toByteArray()); for (r in 0 until x.height) for (c in 0 until x.width) o.write(x.dataY.get(r * x.strideY + c).toInt()) }
            } finally { x.release(); done.countDown() }
        }
    }

    private class Totals { var frames = 0L; var bytes = 0L; var sound = 0L; var time = 0.0; var pli = 0L; var size = ""; var by = ""; var codec = ""; var limited = "" }
    private fun totals(all: List<RTCStatsReport>) = Totals().apply {
        all.forEach { r ->
            r.statsMap.values.filter { it.type == "outbound-rtp" }.forEach { x ->
                val m = x.members; fun n(k: String) = (m[k] as? Number)?.toDouble() ?: 0.0
                if (m["kind"] == "audio") sound += n("bytesSent").toLong()
                else { frames += n("framesEncoded").toLong(); bytes += n("bytesSent").toLong(); time += n("totalEncodeTime"); pli += n("pliCount").toLong(); size = "${m["frameWidth"]}x${m["frameHeight"]}"; by = "${m["encoderImplementation"]}"; limited = "${m["qualityLimitationReason"]}"; codec = "${r.statsMap[m["codecId"].toString()]?.members?.get("mimeType")}" }
            }
        }
    }

    /** Time of the processor in milliseconds, by the name of the thread without its number. */
    private fun threads(): Map<String, Long> = File("/proc/self/task").listFiles().orEmpty().mapNotNull { t ->
        runCatching { val s = File(t, "stat").readText(); val name = s.substringAfter('(').substringBeforeLast(')').replace(Regex("[0-9]+"), "#"); val f = s.substringAfterLast(") ").split(' '); name to (f[11].toLong() + f[12].toLong()) * 10 }.getOrNull()
    }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }

    /** Thirty pictures a second, 1280 x 720, of a wall with grain and something that moves before it as a head does. */
    private fun feed(a: RtcStudio): Pair<AtomicLong, AtomicInteger> {
        val w = 1280; val h = 720; val n = 24
        val r = java.util.Random(7)
        val films = List(n) { k ->
            val y = ByteBuffer.allocateDirect(w * h); val u = ByteBuffer.allocateDirect(w * h / 4); val v = ByteBuffer.allocateDirect(w * h / 4)
            val cx = 640 + 60 * sin(k * 2 * Math.PI / n); val cy = 340 + 20 * sin(k * 4 * Math.PI / n)
            for (py in 0 until h) for (px in 0 until w) {
                val d = (px - cx) * (px - cx) / 32000 + (py - cy) * (py - cy) / 50000
                val base = if (d < 1) 150 + 40 * sin(px / 9.0 + k * 0.26) * sin(py / 11.0) else 70.0 + px / 16 + 20 * (((px / 80) + (py / 90)) % 2)
                y.put(py * w + px, (base + r.nextInt(5)).toInt().coerceIn(16, 235).toByte())
            }
            for (p in 0 until w * h / 4) { u.put(p, 120); v.put(p, 140.toByte()) }
            Triple(y, u, v)
        }
        val count = AtomicLong(); val stop = AtomicInteger(); val to = a.feed()
        to.onCapturerStarted(true)
        Thread({
            var at = System.nanoTime()
            while (stop.get() == 0) {
                val (y, u, v) = films[(count.get() % n).toInt()]
                val f = VideoFrame(JavaI420Buffer.wrap(w, h, y, w, u, w / 2, v, w / 2, null), 0, System.nanoTime())
                to.onFrameCaptured(f); f.release(); count.incrementAndGet()
                at += 33_333_333; val left = at - System.nanoTime()
                if (left > 0) Thread.sleep(left / 1_000_000, (left % 1_000_000).toInt()) else at = System.nanoTime()
            }
        }, "try-out-film").start()
        return count to stop
    }

    private companion object { const val TAG = "trial"; /** Softer than this, of 32,767, nothing can be told of a voice. */ const val QUIET = 60 }
}
