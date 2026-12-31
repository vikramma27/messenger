package app.relay.calls

import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import app.relay.core.Ice
import app.relay.core.Turn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.HardwareVideoEncoderFactory
import org.webrtc.PlainEncoders
import org.webrtc.SoftwareVideoEncoderFactory
import org.webrtc.VideoCodecInfo
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoEncoder
import org.webrtc.VideoEncoderFactory
import org.webrtc.VideoEncoderFallback
import org.webrtc.GlRectDrawer
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RendererCommon
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal fun virtual(hardware: String) = hardware == "ranchu" || hardware == "goldfish"

/** The voice a test lays in behind the microphone of a virtual phone (setprop log.tag.voice500 DEBUG), in hertz. A real phone never has one, whatever is asked. */
internal fun pretended(hardware: String, asked: (String) -> Boolean): Int? = if (virtual(hardware)) listOf(500, 820).firstOrNull { asked("voice$it") } else null

/**
 * Speaks instead of the microphone, in syllables and in turn with the other phone, so that the way of a voice through a call and into a recording can
 * be measured: the microphone of a virtual phone hands out silence when its computer is busy.
 */
internal class Pretended(private val hz: Int, private val clock: () -> Long = System::currentTimeMillis) : JavaAudioDeviceModule.AudioBufferCallback {
    private var n = 0L
    override fun onBuffer(buffer: java.nio.ByteBuffer, audioFormat: Int, channelCount: Int, sampleRate: Int, bytesRead: Int, captureTimeNs: Long): Long {
        if (audioFormat != android.media.AudioFormat.ENCODING_PCM_16BIT) return captureTimeNs
        val speaks = (clock() + if (hz == 500) 0 else 4_000) % 8_000 < 3_600
        val out = buffer.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer()
        while (out.remaining() >= channelCount) {
            val t = n++ / sampleRate.toDouble(); val beat = kotlin.math.sin(Math.PI * (t % 0.4) / 0.4)
            val v: Short = if (speaks) (beat * beat * (0.4 * kotlin.math.sin(2 * Math.PI * hz * t) + 0.12 * kotlin.math.sin(4 * Math.PI * hz * t)) * 32_767).toInt().toShort() else 0
            repeat(channelCount) { out.put(v) }
        }
        return captureTimeNs
    }
}

/** Real speech behind the microphone of a virtual phone (setprop log.tag.voicefile DEBUG): the file, 48000 values a second, again and again. For the captions. A real phone never has it. */
internal class Spoken(bytes: ByteArray) : JavaAudioDeviceModule.AudioBufferCallback {
    private val said = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer(); private var n = 0L
    override fun onBuffer(buffer: java.nio.ByteBuffer, audioFormat: Int, channelCount: Int, sampleRate: Int, bytesRead: Int, captureTimeNs: Long): Long {
        if (audioFormat != android.media.AudioFormat.ENCODING_PCM_16BIT || said.limit() == 0) return captureTimeNs
        val out = buffer.duplicate().order(java.nio.ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer()
        while (out.remaining() >= channelCount) { val v = said.get((n++ * 48_000 / sampleRate % said.limit()).toInt()); repeat(channelCount) { out.put(v) } }
        return captureTimeNs
    }
    companion object {
        private const val PLACE = "/data/local/tmp/speech.raw"
        fun of(hardware: String, place: String = PLACE, asked: (String) -> Boolean): Spoken? = if (virtual(hardware) && asked("voicefile")) runCatching { Spoken(java.io.File(place).readBytes()) }.getOrNull() else null
    }
}

/** Sound and pictures through WebRTC. [decoders] and [mouth]: only for measuring, instead of the phone's own decoders and microphone. */
class RtcStudio(private val app: Context, private val decoders: VideoDecoderFactory? = null, private val mouth: JavaAudioDeviceModule.AudioBufferCallback? = null) : Studio {
    private lateinit var factory: PeerConnectionFactory
    private lateinit var voice: AudioTrack
    private lateinit var look: VideoTrack
    private lateinit var film: VideoSource
    private lateinit var module: JavaAudioDeviceModule
    @Volatile private var lens: CameraVideoCapturer? = null
    private var screenCap: VideoCapturer? = null
    private var thrifty = false
    override var lost: () -> Unit = {}
    override var unheard: (Boolean) -> Unit = {}
    override var silent: () -> Unit = {}
    @Volatile override var own: (Float) -> Unit = {}
    @Volatile override var tap: (ByteArray, Int, Int) -> Unit = { _, _, _ -> }
    private val meter = Meter { own(it) }
    private val main = Handler(Looper.getMainLooper())
    private var missing = false
    private val ear = Ear({ gone -> main.post { microphone(gone) } }, { main.post { if (!closed) silent() } })
    /** WebRTC asks for the microphone when a voice starts to be sent, so the voices are stopped and started anew until it is there. */
    private val again = object : Runnable {
        override fun run() {
            if (closed || !missing) return
            wires.forEach { it.speak(false) }
            wires.forEach { it.speak(true) }
            main.postDelayed(this, 3_000)
        }
    }
    private var helper: SurfaceTextureHelper? = null
    private var isFront = true
    private val wires = ArrayList<RtcWire>()
    private var listening = true
    private var closed = false
    /** Sound and camera are there. What is asked for before that is done by whoever opens this. */
    @Volatile private var opened = false
    override var self: Any? = null
        private set
    /** More than two people: every picture is encoded once for all of them ([Once]). A call of two keeps an encoder of its own. */
    @Volatile override var many = false
    private val chips by lazy { HardwareVideoEncoderFactory(egl.eglBaseContext, true, false) }
    internal val once = Once { info -> chips.createEncoder(info) ?: PlainEncoders.make(info, egl.eglBaseContext) }

    /** Which encoder a new connection gets. */
    private inner class Encoders : VideoEncoderFactory {
        private val own = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        private val soft = SoftwareVideoEncoderFactory()
        override fun getSupportedCodecs(): Array<VideoCodecInfo> = own.supportedCodecs
        override fun createEncoder(i: VideoCodecInfo): VideoEncoder? {
            if (!many || i.name !in SHARED) return own.createEncoder(i)
            val all = once.encoder(i)
            return soft.createEncoder(i)?.let { VideoEncoderFallback(it, all) } ?: all
        }
    }

    override suspend fun open() = withContext(Dispatchers.Default) {
        synchronized(Companion) { if (!ready) { PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions()); ready = true } }
        module = JavaAudioDeviceModule.builder(app).setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported()).setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            // WebRTC takes only 8000 a second on a virtual phone, and a busy computer then hands out silence. There it gets what real phones have; those keep their own.
            .apply {
                if (virtual(android.os.Build.HARDWARE)) setSampleRate(48_000)
                (mouth ?: Spoken.of(android.os.Build.HARDWARE) { android.util.Log.isLoggable(it, android.util.Log.DEBUG) } ?: pretended(android.os.Build.HARDWARE) { android.util.Log.isLoggable(it, android.util.Log.DEBUG) }?.let { Pretended(it) })?.let { setAudioBufferCallback(it) }
            }
            .setAudioRecordErrorCallback(ear).setAudioRecordStateCallback(ear).setAudioTrackErrorCallback(ear)
            .setSamplesReadyCallback { if (it.audioFormat == android.media.AudioFormat.ENCODING_PCM_16BIT) { meter.bytes(it.data, it.sampleRate, it.channelCount); tap(it.data, it.sampleRate, it.channelCount) } }.createAudioDeviceModule()
        ear.module = module
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(module).setVideoEncoderFactory(Encoders()).setVideoDecoderFactory(decoders ?: DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
        // Both begin shut: a voice goes out when the call says so ([mic]), never because something was forgotten.
        module.setMicrophoneMute(true)
        voice = factory.createAudioTrack("voice", factory.createAudioSource(MediaConstraints())).apply { setEnabled(false) }
        film = factory.createVideoSource(false)
        look = factory.createVideoTrack("look", film).apply { setEnabled(false) }
        opened = true
    }

    override fun wire(turn: Turn?, relayOnly: Boolean, on: Wire.Events): Wire = RtcWire(factory, voice, look, turn, relayOnly, listening, { many }, on) { wires -= it }.also { it.loud(part); wires += it }

    /** For measuring: pictures come from the try-out instead of the camera, and what each connection says about itself. */
    internal fun feed(): org.webrtc.CapturerObserver { look.setEnabled(true); return film.capturerObserver }
    internal suspend fun reports(): List<RTCStatsReport> = wires.toList().mapNotNull { it.report() }

    private fun microphone(gone: Boolean) {
        if (closed || gone == missing) return
        missing = gone
        main.removeCallbacks(again)
        if (gone) main.postDelayed(again, 3_000)
        unheard(gone)
    }

    /** Two locks: what the microphone brings is wiped where it comes in, and its track sends nothing. */
    override fun mic(on: Boolean) {
        if (!opened || closed) return
        val goes = on && !over
        runCatching { module.setMicrophoneMute(!goes) }
        voice.setEnabled(goes)
    }

    /** Hung up: nothing goes out any more, whatever is still asked for. */
    private var over = false
    override fun cut() { over = true; if (!opened || closed) return; runCatching { mic(false) }; runCatching { dark() } }

    /** No picture leaves this phone from here on. Closing the camera takes a while, longest when it is just opening: that comes after this. */
    private fun dark() { look.setEnabled(false); self = null }
    override fun sound(on: Boolean) { listening = on; wires.forEach { it.sound(on) } }
    private var part = 1f
    override fun loud(part: Float) { this.part = part; wires.forEach { it.loud(part) } }

    override fun camera(on: Boolean, front: Boolean): Boolean {
        if (closed || on && over) return !on
        if (!opened) return true // it begins with the call, or stays off
        if (!on) { dark(); stopLens(); return true }
        if (lens != null && front == isFront) { look.setEnabled(true); self = look; return true }
        dark(); stopLens()
        return try {
            val all = Camera2Enumerator(app)
            val name = all.deviceNames.firstOrNull { all.isFrontFacing(it) == front } ?: all.deviceNames.firstOrNull() ?: return false
            val h = SurfaceTextureHelper.create("camera", egl.eglBaseContext)
            var mine: CameraVideoCapturer? = null
            fun gone() { if (mine != null && mine === lens) lost() }
            val x = all.createCapturer(name, object : CameraVideoCapturer.CameraEventsHandler {
                override fun onCameraError(why: String?) = gone()
                override fun onCameraDisconnected() = gone()
                override fun onCameraFreezed(why: String?) = gone()
                override fun onCameraOpening(name: String?) = Unit
                override fun onFirstFrameAvailable() = Unit
                override fun onCameraClosed() = Unit
            })
            mine = x
            x.initialize(h, app, film.capturerObserver)
            capture(x)
            lens = x; helper = h; isFront = front
            look.setEnabled(true)
            self = look
            true
        } catch (_: Exception) { dark(); stopLens(); false }
    }

    private fun capture(x: VideoCapturer) = if (thrifty) x.startCapture(640, 360, 15) else x.startCapture(1280, 720, 30)

    override fun thrift(on: Boolean) {
        if (thrifty == on) return
        thrifty = on
        if (closed) return
        runCatching { lens?.changeCaptureFormat(if (on) 640 else 1280, if (on) 360 else 720, if (on) 15 else 30) }
        runCatching { screenSize().let { screenCap?.changeCaptureFormat(it[0], it[1], it[2]) } }
        wires.forEach { it.share(it.people, on) }
    }

    /** The screen at most 720 points on its short side, fewer pictures than a camera: text stays sharp, the phone stays cool. */
    private fun screenSize(): IntArray {
        val m = app.resources.displayMetrics
        val short = minOf(m.widthPixels, m.heightPixels).coerceAtLeast(1)
        val k = minOf(1f, (if (thrifty) 480f else 720f) / short)
        return intArrayOf((m.widthPixels * k).toInt() / 2 * 2, (m.heightPixels * k).toInt() / 2 * 2, if (thrifty) 8 else 15)
    }

    override fun screen(grant: Any?, stopped: () -> Unit): Boolean {
        if (closed || over) return grant == null
        if (!opened) return grant == null
        dark(); stopLens()
        if (grant !is Intent) return grant == null
        return try {
            val h = SurfaceTextureHelper.create("screen", egl.eglBaseContext)
            var mine: VideoCapturer? = null
            val x = ScreenCapturerAndroid(grant, object : MediaProjection.Callback() { override fun onStop() { if (mine != null && mine === screenCap) stopped() } })
            mine = x
            x.initialize(h, app, film.capturerObserver)
            val (w, ht, fps) = screenSize().let { Triple(it[0], it[1], it[2]) }
            x.startCapture(w, ht, fps)
            screenCap = x; helper = h
            look.setEnabled(true)
            self = null // the own screen is not shown again inside itself
            true
        } catch (_: Exception) { dark(); stopLens(); false }
    }

    private fun stopLens() {
        val l = lens; lens = null
        if (l != null) { runCatching { l.stopCapture() }; runCatching { l.dispose() } }
        val s = screenCap; screenCap = null
        if (s != null) { runCatching { s.stopCapture() }; runCatching { s.dispose() } }
        val h = helper; helper = null; runCatching { h?.dispose() }
    }

    override fun close() {
        if (closed || !::look.isInitialized) return
        cut()
        closed = true
        main.removeCallbacks(again)
        wires.toList().forEach { w -> runCatching { w.close() } } // one that does not close keeps neither the camera nor the microphone
        stopLens()
        for (last in listOf(look::dispose, film::dispose, voice::dispose, factory::dispose, module::release)) runCatching { last() }
    }

    companion object {
        private var ready = false
        /** The kinds of picture that one encoder makes for all: every phone has a chip for the first, and older apps speak the second. */
        val SHARED = listOf("H264", "VP8")
        val egl: EglBase by lazy { EglBase.create() }
    }
}

/**
 * Hears from WebRTC how the microphone and the loudspeaker are doing. Another app can hold the microphone; before Android 10 only
 * one app gets it. WebRTC then asks a second time and trips over its own mark "called twice", which would end the app. The mark is
 * taken back here, so that every further try is a first one. [gone]: true when the microphone is refused, false when it runs.
 */
internal class Ear(private val gone: (Boolean) -> Unit, private val silent: () -> Unit) : JavaAudioDeviceModule.AudioRecordErrorCallback, JavaAudioDeviceModule.AudioRecordStateCallback, JavaAudioDeviceModule.AudioTrackErrorCallback {
    @Volatile var module: JavaAudioDeviceModule? = null

    private fun unmark(name: String) {
        runCatching {
            val input = JavaAudioDeviceModule::class.java.getField("audioInput").get(module)
            (input.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(input) as AtomicBoolean).set(false)
        }.onFailure { android.util.Log.w("calls", "microphone: ${it.javaClass.simpleName}") }
    }

    override fun onWebRtcAudioRecordInitError(why: String?) { unmark("nativeCalledInitRecording"); gone(true) }
    override fun onWebRtcAudioRecordStartError(code: JavaAudioDeviceModule.AudioRecordStartErrorCode?, why: String?) { unmark("nativeCalledStartRecording"); gone(true) }
    override fun onWebRtcAudioRecordError(why: String?) = gone(true)
    override fun onWebRtcAudioRecordStart() = gone(false)
    override fun onWebRtcAudioRecordStop() = Unit
    override fun onWebRtcAudioTrackInitError(why: String?) = silent()
    override fun onWebRtcAudioTrackStartError(code: JavaAudioDeviceModule.AudioTrackStartErrorCode?, why: String?) = silent()
    override fun onWebRtcAudioTrackError(why: String?) = silent()
}

private const val COUNTS = "calls"

/** From here connections are asked how they are; a question that stands takes one thread and nothing else. */
private val ASKS = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private class RtcWire(private val factory: PeerConnectionFactory, voice: AudioTrack, look: VideoTrack, turn: Turn?, relayOnly: Boolean, private var listening: Boolean, private val many: () -> Boolean, private val on: Wire.Events, private val onClose: (RtcWire) -> Unit) : Wire {
    private val pc: PeerConnection
    private val waiting = ArrayList<Ice>()
    private var described = false
    @Volatile private var closed = false
    private var lastLost = 0L
    private var lastGot = 0L
    private var lastLook = 0L
    private var weak = false
    private var heard: AudioTrack? = null
    private val meter = Meter(on::loud)
    private val cfg: PeerConnection.RTCConfiguration
    private var step = WeakLine.FULL
    /** How many bits a second the picture may take now. */
    private var most = 0
    private var lastTold = 0.0
    /** The same sound for a recording; when none runs it is left after one look. */
    private val sound = org.webrtc.AudioTrackSink { x, bits, rate, channels, frames, _ -> if (bits == 16) on.sound(x, minOf(frames * channels * 2, x.capacity()), rate, channels) }

    init {
        cfg = PeerConnection.RTCConfiguration(turn?.let { listOf(server(it)) }.orEmpty()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY // finds the way again when Wi-Fi and mobile change
            if (relayOnly) iceTransportsType = PeerConnection.IceTransportsType.RELAY
        }
        pc = factory.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) = on.ice(Ice(c.sdpMid.orEmpty(), c.sdpMLineIndex, c.sdp))
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { when (s) { PeerConnection.PeerConnectionState.CONNECTED -> on.up(); PeerConnection.PeerConnectionState.DISCONNECTED, PeerConnection.PeerConnectionState.FAILED -> on.lost(); else -> Unit } }
            override fun onTrack(t: RtpTransceiver) { val x = t.receiver.track(); if (x is VideoTrack) on.picture(x) else if (x is AudioTrack) { x.setEnabled(listening); x.setVolume(part.toDouble()); if (heard == null) { heard = x; x.addSink(meter); x.addSink(sound) } } }
            override fun onSignalingChange(s: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(b: Boolean) = Unit
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) = Unit
            override fun onAddStream(s: MediaStream) = Unit
            override fun onRemoveStream(s: MediaStream) = Unit
            override fun onDataChannel(d: org.webrtc.DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onSelectedCandidatePairChanged(e: org.webrtc.CandidatePairChangeEvent) = on.turned()
            override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) = Unit
        }) ?: error("no connection")
        // Both kinds from the start, so that turning a camera on later needs no new agreement.
        pc.addTrack(voice, listOf("talk"))
        pc.addTrack(look, listOf("talk"))
    }

    /** In a call of many each connection also has room for packets of two others who cannot reach each other. Both ends open it by its number, so an older app notices nothing. */
    private val gate = Any()
    private val line: org.webrtc.DataChannel? = if (many()) runCatching { pc.createDataChannel("side", org.webrtc.DataChannel.Init().apply { ordered = false; maxRetransmits = 0; negotiated = true; id = 1 }) }.getOrNull() else null
    @Volatile private var flows = false
    init {
        line?.let { l -> l.registerObserver(object : org.webrtc.DataChannel.Observer {
            override fun onBufferedAmountChange(n: Long) = Unit
            override fun onStateChange() { val open = !closed && runCatching { l.state() }.getOrNull() == org.webrtc.DataChannel.State.OPEN; if (open != flows) { flows = open; on.sided() } }
            override fun onMessage(b: org.webrtc.DataChannel.Buffer) { val x = java.nio.ByteBuffer.allocate(b.data.remaining()); x.put(b.data); x.flip(); on.side(x) } // theirs is only good until this returns
        }) }
    }
    override val beside get() = flows
    override fun side(packet: java.nio.ByteBuffer): Boolean {
        val l = line ?: return false
        // What waits is old already when it goes: a full line loses it instead.
        synchronized(gate) { return flows && !closed && runCatching { l.bufferedAmount() < 48_000 && l.send(org.webrtc.DataChannel.Buffer(packet, true)) }.getOrDefault(false) }
    }

    /** The port of the passage that stands for the other phone. It has the lowest rank of all addresses, and is told again after each agreement, which forgets it. */
    private var aside: java.net.InetSocketAddress? = null
    private fun candidate(a: java.net.InetSocketAddress) = IceCandidate("0", 0, "candidate:9 1 udp 1 ${a.address.hostAddress?.substringBefore('%')} ${a.port} typ host")
    override fun way(at: java.net.InetSocketAddress?) {
        if (closed || at == aside) return
        aside?.let { old -> runCatching { pc.removeIceCandidates(arrayOf(candidate(old))) } }
        aside = at
        if (at != null && described) pc.addIceCandidate(candidate(at))
    }
    /** Whether sound goes that way now. */
    private fun passed(all: Collection<org.webrtc.RTCStats>): Boolean? {
        val at = aside ?: return false
        val by = all.associateBy { it.id }
        val pair = (all.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String)?.let { by[it] } ?: return null
        val theirs = (pair.members["remoteCandidateId"] as? String)?.let { by[it] }?.members ?: return null
        return (theirs["port"] as? Number)?.toInt() == at.port && (theirs["ip"] ?: theirs["address"]).let { it == null || it == at.address.hostAddress?.substringBefore('%') }
    }

    private fun server(t: Turn) = PeerConnection.IceServer.builder(t.urls).setUsername(t.username).setPassword(t.credential).createIceServer()

    /** Where the small relay stands; it comes last in the list, so every other way is taken first. */
    private var narrow: Set<String> = emptySet()
    private var films = true
    private fun host(address: String) = address.substringAfter(':').substringBefore('?').substringBeforeLast(':')
    override fun relay(t: Turn) { if (closed) return; narrow = t.urls.map(::host).toSet(); cfg.iceServers = cfg.iceServers + server(t); pc.setConfiguration(cfg) }

    override fun films(on: Boolean) {
        if (closed || on == films) return
        films = on
        pc.transceivers.filter { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }.forEach { it.setDirection(if (on) RtpTransceiver.RtpTransceiverDirection.SEND_RECV else RtpTransceiver.RtpTransceiverDirection.INACTIVE) }
        share(people, thrift)
    }

    /** Whether sound goes over the small relay now. When it does not say which relay it is, it counts as the small one. */
    private fun small(all: Collection<org.webrtc.RTCStats>): Boolean? {
        if (narrow.isEmpty()) return null
        val by = all.associateBy { it.id }
        val pair = (all.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String)?.let { by[it] } ?: return null
        val mine = (pair.members["localCandidateId"] as? String)?.let { by[it] }?.members ?: return null
        return mine["candidateType"] == "relay" && (mine["url"] as? String)?.let { host(it) in narrow } != false
    }

    /**
     * What is being agreed on. Somebody may hang up in the middle of it: a connection that is gone never answers, whoever waited for it would hold up every
     * later call, and one more question to it would end the app. So [close] ends the waiting with null, and nothing more is asked.
     */
    private val waits = java.util.concurrent.ConcurrentHashMap.newKeySet<() -> Unit>()
    private suspend fun <T : Any> agree(block: (kotlinx.coroutines.CompletableDeferred<T?>) -> Unit): T? {
        if (closed) return null
        val d = kotlinx.coroutines.CompletableDeferred<T?>()
        val enough: () -> Unit = { d.complete(null) }
        waits += enough
        try { block(d); return d.await().takeIf { !closed } } finally { waits -= enough }
    }
    private suspend fun make(block: (SdpObserver) -> Unit): SessionDescription? = agree { k ->
        block(object : SdpObserver { override fun onCreateSuccess(d: SessionDescription) { k.complete(d) }; override fun onCreateFailure(s: String?) { k.completeExceptionally(IllegalStateException("sdp")) }; override fun onSetSuccess() = Unit; override fun onSetFailure(s: String?) = Unit })
    }
    private suspend fun set(block: (SdpObserver) -> Unit): Unit? = agree { k ->
        block(object : SdpObserver { override fun onSetSuccess() { k.complete(Unit) }; override fun onSetFailure(s: String?) { k.completeExceptionally(IllegalStateException("sdp")) }; override fun onCreateSuccess(d: SessionDescription) = Unit; override fun onCreateFailure(s: String?) = Unit })
    }

    /** With several people all connections speak the same kind of picture, so that one encoder serves them; the answer follows the offer. */
    private fun prefer() = runCatching {
        val all = factory.getRtpReceiverCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs
        val first = all.filter { it.name.equals(RtcStudio.SHARED.first(), true) }
        if (first.isNotEmpty()) pc.transceivers.filter { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }.forEach { it.setCodecPreferences(first + (all - first.toSet())) }
    }.onFailure { Log.w("calls", "order of pictures: ${it.javaClass.simpleName}") }

    override suspend fun offer(restart: Boolean): String? {
        if (closed) return null
        if (many()) prefer()
        val d = make { pc.createOffer(it, MediaConstraints().apply { if (restart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }) } ?: return null
        set { pc.setLocalDescription(it, d) } ?: return null
        return d.description
    }

    override suspend fun answer(offer: String): String? {
        described = false
        set { pc.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, if (many()) sparse(offer) else offer)) } ?: return null
        flush()
        val d = make { pc.createAnswer(it, MediaConstraints()) } ?: return null
        set { pc.setLocalDescription(it, d) } ?: return null
        return d.description
    }

    override suspend fun accept(answer: String) {
        if (closed || pc.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return
        set { pc.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, if (many()) sparse(answer) else answer)) } ?: return
        flush()
    }

    private fun flush() { described = true; waiting.forEach(::put); waiting.clear(); aside?.let { if (!closed) pc.addIceCandidate(candidate(it)) } }
    private fun put(x: Ice) { if (!closed) pc.addIceCandidate(IceCandidate(x.mid, x.line, x.sdp)) }
    override fun add(x: Ice) { if (described) put(x) else waiting += x }

    /** Stops sending the own voice, or starts it anew. */
    fun speak(on: Boolean) {
        if (closed) return
        pc.senders.filter { it.track()?.kind() == MediaStreamTrack.AUDIO_TRACK_KIND }.forEach { s -> runCatching { val p = s.parameters; p.encodings.forEach { it.active = on }; s.setParameters(p) } }
    }

    fun sound(on: Boolean) { listening = on; if (!closed) pc.receivers.forEach { (it.track() as? AudioTrack)?.setEnabled(on) } }

    @Volatile private var part = 1f
    fun loud(part: Float) { this.part = part; if (!closed) pc.receivers.forEach { (it.track() as? AudioTrack)?.setVolume(part.toDouble()) } }

    var people = 1
        private set

    /** Less for each when there are more: this phone sends its picture to everybody separately. */
    private var thrift = false
    private var want = 0

    override fun fit(px: Int) { if (px == want) return; want = px; share(people, thrift) }

    override fun step(n: Int) { if (n == step) return; step = n; share(people, thrift) }

    override fun share(people: Int, thrift: Boolean) {
        this.people = people
        this.thrift = thrift
        if (closed) return
        val short = if (thrift) 360 else 720
        val r = stepped(fitted(rates(people, thrift), want, short), step, short)
        most = r.video
        pc.senders.forEach { s ->
            val kind = s.track()?.kind() ?: return@forEach
            val p = s.parameters
            if (kind == MediaStreamTrack.VIDEO_TRACK_KIND) p.encodings.forEach { it.active = step < WeakLine.REST && films; it.maxBitrateBps = r.video; it.scaleResolutionDownBy = r.scale }
            else p.encodings.forEach { it.maxBitrateBps = r.sound }
            runCatching { s.setParameters(p) }
        }
    }

    private val asking = Any()
    @Volatile private var askedAt = 0L
    /**
     * Null when nothing comes: a connection that closes meanwhile never answers. The question itself already waits for WebRTC's own thread, so it
     * is put from elsewhere: whoever wants to know goes on after three seconds, whatever stands. While one question stands, no other is put.
     */
    suspend fun report(): RTCStatsReport? {
        if (closed || askedAt.let { it != 0L && android.os.SystemClock.elapsedRealtime() - it > 3_000 }) return null
        return withTimeoutOrNull(3_000) {
            ASKS.async {
                suspendCancellableCoroutine<RTCStatsReport?> { k ->
                    synchronized(asking) {
                        askedAt = android.os.SystemClock.elapsedRealtime()
                        if (closed) k.resume(null) else pc.getStats { if (k.isActive) k.resume(it) }
                        askedAt = 0L
                    }
                }
            }.await()
        }
    }

    override suspend fun health(): Wire.Health? {
        if (closed) return Wire.Health(0f, false)
        val all = report()?.statsMap?.values ?: return null
        val sound = all.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "audio" }?.members
        val t = System.currentTimeMillis()
        var reach: Reach? = null
        if (t - lastLook > 3_000) {
            val lost = (sound?.get("packetsLost") as? Number)?.toLong() ?: 0
            val got = (sound?.get("packetsReceived") as? Number)?.toLong() ?: 0
            val delay = all.firstOrNull { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded" }?.members?.get("currentRoundTripTime") as? Number
            val dl = lost - lastLost; val dg = got - lastGot
            weak = lastLook > 0 && dl + dg > 0 && dl.toDouble() / (dl + dg) > 0.08 || (delay?.toDouble() ?: 0.0) > 0.6
            val before = lastLook; lastLost = lost; lastGot = got; lastLook = t
            reach = measured(all)
            poor = stutters(all, t - before)
            // For measuring on a phone (setprop log.tag.calls DEBUG): how many pictures came and went, and how often they stood still. Nothing about who or what.
            if (Log.isLoggable(COUNTS, Log.DEBUG)) {
                fun of(type: String, name: String) = (all.firstOrNull { it.type == type && it.members["kind"] == "video" }?.members?.get(name) as? Number)?.toLong() ?: 0
                Log.d(COUNTS, "frames {\"ms\":$t,\"got\":${of("inbound-rtp", "framesDecoded")},\"sent\":${of("outbound-rtp", "framesEncoded")},\"stood\":${of("inbound-rtp", "freezeCount")}}")
            }
        }
        return Wire.Health((sound?.get("audioLevel") as? Number)?.toFloat() ?: 0f, weak, reach, small(all), passed(all), poor)
    }

    private var poor: Boolean? = null
    private var came = 0L
    private var decoded = 0L
    private var dropped = 0L
    private var stood = 0.0
    /** Whether a quarter of their pictures of the last [ms] came too late to be shown, or stood still so long. Null when too few came to tell, or packets were lost: then it is the line. */
    private fun stutters(all: Collection<org.webrtc.RTCStats>, ms: Long): Boolean? {
        val m = all.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "video" }?.members ?: return null
        fun n(name: String) = (m[name] as? Number)?.toDouble() ?: 0.0
        val c = n("framesReceived").toLong() - came; val d = n("framesDecoded").toLong() - decoded; val x = n("framesDropped").toLong() - dropped; val s = n("totalFreezesDuration") - stood
        came += c; decoded += d; dropped += x; stood += s
        if (weak || c < 10 || ms > 60_000) return null
        return maxOf(c - d, x) * 4 > c || s * 4_000 > ms
    }

    /** What the other phone last told of what it got from this one: of the voice when that is news, else of the picture. Null while it told nothing new. */
    private fun measured(all: Collection<org.webrtc.RTCStats>): Reach? {
        val told = all.filter { it.type == "remote-inbound-rtp" && it.timestampUs > lastTold && it.members["fractionLost"] is Number }
        val x = told.firstOrNull { it.members["kind"] == "audio" } ?: told.firstOrNull() ?: return null
        lastTold = told.maxOf { it.timestampUs }
        val pair = all.filter { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded" }.mapNotNull { it.members["availableOutgoingBitrate"] as? Number }.maxOfOrNull { it.toDouble() }
        return Reach((x.members["fractionLost"] as Number).toDouble(), (x.members["roundTripTime"] as? Number)?.toDouble() ?: 0.0, pair?.toInt() ?: 0, most)
    }

    override fun close() { if (closed) return; synchronized(asking) { closed = true }; onClose(this); waits.toList().forEach { it() }; runCatching { heard?.removeSink(meter); heard?.removeSink(sound) }; synchronized(gate) { flows = false; runCatching { line?.unregisterObserver(); line?.dispose() } }; pc.dispose() }
}

/**
 * What the other phone says of the voice it takes, with one word more: whoever is silent sends almost nothing (Opus calls it "usedtx", one small
 * packet in 400 ms instead of fifty in a second). In a call of many only the few who speak cost anything. Nothing else is touched.
 */
internal fun sparse(sdp: String): String {
    val kind = Regex("a=rtpmap:(\\d+) opus/48000").find(sdp)?.groupValues?.get(1) ?: return sdp
    val line = Regex("a=fmtp:$kind [^\r\n]*").find(sdp) ?: return sdp
    return if ("usedtx=" in line.value) sdp else sdp.replaceRange(line.range, line.value + ";usedtx=1")
}

/** What one connection may send. [sound] null leaves the voice to WebRTC (about 32 kbit/s). */
class Rates(val video: Int, val scale: Double, val sound: Int?)

/** The picture gets less for each person when there are more; "less data" also halves the voice and quarters the picture. */
fun rates(people: Int, thrift: Boolean): Rates = if (!thrift) when (people) { 0, 1 -> Rates(1_800_000, 1.0, null); 2 -> Rates(700_000, 1.5, null); 3 -> Rates(400_000, 2.0, null); 4, 5 -> Rates(250_000, 2.5, null); 6, 7 -> Rates(180_000, 3.0, null); else -> Rates(180_000, 3.0, 16_000) }
    else when (people) { 0, 1 -> Rates(350_000, 2.0, 16_000); 2 -> Rates(200_000, 2.5, 16_000); 3 -> Rates(120_000, 3.0, 12_000); else -> Rates(90_000, 4.0, 12_000) }

/**
 * No more picture than the other phone shows: a picture [want] pixels on its longer side, filled from a camera whose short side
 * is [short], needs the camera's picture made smaller by short / want at most, and fewer bits for the smaller picture.
 * The voice is never touched.
 */
fun fitted(r: Rates, want: Int, short: Int): Rates {
    if (want <= 0 || want >= short) return r
    val k = (short.toDouble() / want).coerceIn(1.0, 4.0)
    if (k <= r.scale) return r
    return Rates(minOf(r.video, maxOf(150_000, (1_800_000 / (k * k)).toInt())), k, r.sound)
}

/** Shows a video track, filling the view. Can be shaped and moved like any other view. */
class VideoView(c: Context) : TextureView(c), VideoSink, TextureView.SurfaceTextureListener, RendererCommon.RendererEvents {
    private val gl = EglRenderer("video")
    private var track: VideoTrack? = null
    private var live = false

    init { surfaceTextureListener = this; isOpaque = false }

    fun show(t: VideoTrack?, mirror: Boolean) {
        gl.setMirror(mirror)
        if (t === track) return
        if (live) runCatching { track?.removeSink(this) }
        track = t
        if (live) runCatching { t?.addSink(this) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); gl.init(RtcStudio.egl.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer()); live = true; runCatching { track?.addSink(this) } }
    override fun onDetachedFromWindow() { runCatching { track?.removeSink(this) }; live = false; gl.release(); super.onDetachedFromWindow() }
    override fun onFrame(f: VideoFrame) = gl.onFrame(f)
    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { gl.setLayoutAspectRatio(w.toFloat() / h); gl.createEglSurface(s) }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) = gl.setLayoutAspectRatio(w.toFloat() / h)
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { val l = java.util.concurrent.CountDownLatch(1); gl.releaseEglSurface { l.countDown() }; l.await(1, java.util.concurrent.TimeUnit.SECONDS); return true }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
    override fun onFirstFrameRendered() = Unit
    override fun onFrameResolutionChanged(w: Int, h: Int, r: Int) = Unit
}
