package app.relay.work

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.core.Cable
import app.relay.core.Cables
import app.relay.core.Straight
import app.relay.graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.ContextUtils
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The lines on which large files go straight from phone to phone: WebRTC as for calls, but with nothing to hear or to see. Both ends
 * prove themselves with keys that went through the encrypted chat. There is no relay in between: a file this large would use up what
 * is free. The parts of WebRTC, and the locks that keep the phone awake, are there only while a file is on its way.
 */
class RtcCables(private val app: Context) : Cables {
    private var factory: PeerConnectionFactory? = null
    @Volatile private var users = 0
    private val moved = java.util.concurrent.atomic.AtomicLong()
    private val awake by lazy { app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "app:straight").apply { setReferenceCounted(false) } }
    @Suppress("DEPRECATION") // what came after it works only while the app is on screen
    private val wifi by lazy { app.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "app:straight").apply { setReferenceCounted(false) } }

    @Synchronized internal fun take(): PeerConnectionFactory {
        val f = factory ?: run {
            // A call may have started it already, and that is done once for the whole app.
            if (ContextUtils.getApplicationContext() == null) PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            PeerConnectionFactory.builder().createPeerConnectionFactory()
        }.also { factory = it }
        users++
        runCatching { awake.acquire(LONGEST); wifi.acquire() }
        return f
    }

    /**
     * Something came through a line, so the phone stays awake for a while longer: two gigabytes may take hours. Never waits for the lock of
     * this class, because the threads of WebRTC call it, and they are waited for when the last line is closed.
     */
    internal fun moves() {
        val t = android.os.SystemClock.elapsedRealtime(); val before = moved.get()
        if (t - before < LONGEST / 10 || !moved.compareAndSet(before, t)) return
        runCatching { awake.acquire(LONGEST); if (users == 0) awake.release() }
    }

    @Synchronized internal fun leave() {
        if (--users > 0) return
        factory?.dispose(); factory = null
        runCatching { if (awake.isHeld) awake.release(); if (wifi.isHeld) wifi.release() }
    }

    override fun cable(): Cable = RtcCable(this)

    private companion object { /** So long at most the phone stays awake after the last byte. */ const val LONGEST = 10 * 60_000L }
}

private class RtcCable(private val home: RtcCables) : Cable {
    override val got = Channel<ByteArray>(Channel.UNLIMITED) // never much in it: the other side waits for word of what was written down
    private val up = CompletableDeferred<Boolean>()
    private val found = CompletableDeferred<Unit>()
    @Volatile private var channel: DataChannel? = null
    private var closed = false
    private val pc: PeerConnection

    init {
        val cfg = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder(FINDER).createIceServer())).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE // after a break a new line is made
        }
        val f = home.take()
        val made = try {
            f.createPeerConnection(cfg, object : PeerConnection.Observer {
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) { if (s == PeerConnection.IceGatheringState.COMPLETE) found.complete(Unit) }
                override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { if (s == PeerConnection.PeerConnectionState.FAILED || s == PeerConnection.PeerConnectionState.CLOSED) lost() }
                override fun onDataChannel(d: DataChannel) = attach(d)
                override fun onIceCandidate(c: IceCandidate) = Unit
                override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) = Unit
                override fun onSignalingChange(s: PeerConnection.SignalingState) = Unit
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) = Unit
                override fun onIceConnectionReceivingChange(b: Boolean) = Unit
                override fun onAddStream(s: MediaStream) = Unit
                override fun onRemoveStream(s: MediaStream) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) = Unit
            })
        } catch (x: Throwable) { home.leave(); throw x }
        pc = made ?: run { home.leave(); error("no connection") }
    }

    private fun lost() { up.complete(false); got.close() }

    private fun attach(d: DataChannel) {
        channel = d
        d.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(before: Long) = Unit
            override fun onStateChange() { when (d.state()) { DataChannel.State.OPEN -> up.complete(true); DataChannel.State.CLOSING, DataChannel.State.CLOSED -> lost(); else -> Unit } }
            override fun onMessage(b: DataChannel.Buffer) { val a = ByteArray(b.data.remaining()); b.data.get(a); got.trySend(a); home.moves() }
        })
        if (d.state() == DataChannel.State.OPEN) up.complete(true)
    }

    private suspend fun make(block: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { k ->
        block(object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription) = k.resume(d); override fun onCreateFailure(s: String?) = k.resumeWithException(IllegalStateException("sdp"))
            override fun onSetSuccess() = Unit; override fun onSetFailure(s: String?) = Unit
        })
    }
    private suspend fun set(block: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { k ->
        block(object : SdpObserver {
            override fun onSetSuccess() = k.resume(Unit); override fun onSetFailure(s: String?) = k.resumeWithException(IllegalStateException("sdp"))
            override fun onCreateSuccess(d: SessionDescription) = Unit; override fun onCreateFailure(s: String?) = Unit
        })
    }

    /** The own half with every way that was found: so one message each way is enough. */
    private suspend fun half(d: SessionDescription): String {
        set { pc.setLocalDescription(it, d) }
        withTimeoutOrNull(GATHERING) { found.await() }
        return pc.localDescription.description
    }

    override suspend fun offer(): String {
        attach(pc.createDataChannel("file", DataChannel.Init().apply { ordered = true }))
        return half(make { pc.createOffer(it, MediaConstraints()) })
    }

    override suspend fun answer(offer: String): String {
        set { pc.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        return half(make { pc.createAnswer(it, MediaConstraints()) })
    }

    override suspend fun accept(answer: String) = set { pc.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }

    override suspend fun open(ms: Long) = withTimeoutOrNull(ms) { up.await() } == true

    @Synchronized override fun send(b: ByteArray): Boolean = !closed && channel?.let { it.state() == DataChannel.State.OPEN && it.send(DataChannel.Buffer(ByteBuffer.wrap(b), true)) } == true

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        lost()
        channel?.let { it.unregisterObserver(); it.close(); it.dispose() }
        pc.dispose()
        home.leave()
    }

    private companion object {
        /** Tells a phone how it looks from outside; it sees nothing of the file. Fixed here, because every question to the service for these addresses counts towards the relay for calls. */
        const val FINDER = "stun:stun.cloudflare.com:3478"
        const val GATHERING = 4_000L
    }
}

/** Large files that wait for a network that costs nothing: when it is there, the app looks again, also when it was closed meanwhile. */
class StraightWork(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        val e = withTimeoutOrNull(20_000) { g.ready() } ?: return Result.retry()
        if (e.me.value == null) return Result.success()
        g.delivery.hold(60_000)
        e.kick(); e.straight.look(true)
        delay(30_000)
        withTimeoutOrNull(TURN) { e.straight.now.first { all -> all.values.none { it.step in Straight.BUSY } } }
        return Result.success()
    }

    companion object {
        private const val TURN = 8 * 60_000L
        fun plan(c: Context, waits: Boolean) {
            val m = WorkManager.getInstance(c)
            if (waits) m.enqueueUniqueWork("straight", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<StraightWork>().setConstraints(Constraints(requiredNetworkType = NetworkType.UNMETERED)).build())
        }
    }
}
