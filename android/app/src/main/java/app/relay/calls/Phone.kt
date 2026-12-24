package app.relay.calls

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.DisconnectCause
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallsManager
import app.relay.Graph
import app.relay.R
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Preview
import app.relay.graph
import app.relay.work.Notifier
import app.relay.work.Tone
import app.relay.work.Voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which loudspeaker or headset a call uses. */
class Route {
    enum class Kind { EARPIECE, SPEAKER, WIRED, BLUETOOTH }
    class Way(val id: String, val name: String, val kind: Kind) { override fun equals(other: Any?) = other is Way && other.id == id; override fun hashCode() = id.hashCode() }

    val ways = MutableStateFlow<List<Way>>(emptyList())
    val now = MutableStateFlow<Way?>(null)
    internal var pick: (Way) -> Unit = {}
    fun choose(w: Way) = pick(w)

    /** Holding a phone in front of the face needs the loudspeaker; a headset always stays. */
    fun prefer(video: Boolean) {
        if (now.value?.kind == Kind.WIRED || now.value?.kind == Kind.BLUETOOTH) return
        ways.value.find { it.kind == if (video) Kind.SPEAKER else Kind.EARPIECE }?.let(::choose)
    }
}

/** The real phone around a call. */
class PhoneOutside(private val graph: Graph) : Calls.Outside {
    private val app get() = graph.app
    private val scope get() = graph.scope
    override val route = Route()
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }
    private var tone: MediaPlayer? = null
    private var buzz: Vibrator? = null
    private var telecom: Job? = null
    private var control: CallControlScope? = null
    private var fallback: Fallback? = null
    private var near: PowerManager.WakeLock? = null

    override fun incoming(c: Call) {
        scope.launch {
            val note = notification(c)
            if (graph.calls.now.value === c && c.stage == Stage.ASKING) try { app.getSystemService(NotificationManager::class.java).notify(Notifier.CALL, note) } catch (_: SecurityException) { }
        }
        // On screen there is no notification to tap: the page itself opens.
        if (graph.visible.value) app.startActivity(Calls.intent(app))
        ring()
        register(c)
    }

    override fun outgoing(c: Call) {
        CallService.start(app)
        register(c)
        play(R.raw.dialing, true, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
    }

    /** For the caller: somebody took it. For the receiver: they did. */
    override fun answered(c: Call) {
        quiet()
        CallService.start(app)
        CallService.refresh(app)
        val x = control
        if (x != null) scope.launch { if (c.mine) x.setActive() else x.answer(type(c)) }
        if (near == null) {
            val p = app.getSystemService(PowerManager::class.java)
            if (p.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) near = p.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "relay:call").apply { setReferenceCounted(false) }
            scope.launch { route.now.collect { w -> val on = w?.kind == Route.Kind.EARPIECE && graph.calls.busy.value; near?.let { if (on && !it.isHeld) it.acquire(4 * 3_600_000L) else if (!on && it.isHeld) it.release() } } }
        }
    }

    override fun ended(c: Call, end: Int) {
        quiet()
        app.getSystemService(NotificationManager::class.java).cancel(Notifier.CALL)
        CallService.stop(app)
        if (end != CallEnd.MISSED && end != CallEnd.ELSEWHERE && end != CallEnd.DECLINED) play(R.raw.ended, false, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
        val x = control
        val job = telecom
        telecom = null
        control = null
        scope.launch {
            val why = when (end) { CallEnd.MISSED -> DisconnectCause.MISSED; CallEnd.DECLINED -> if (c.mine) DisconnectCause.REMOTE else DisconnectCause.REJECTED; else -> if (c.mine || c.answeredAt > 0) DisconnectCause.LOCAL else DisconnectCause.REMOTE }
            if (x != null) runCatching { x.disconnect(DisconnectCause(why)) }
            job?.cancel()
        }
        fallback?.end(); fallback = null
        near?.let { if (it.isHeld) it.release() }
        route.now.value = null; route.ways.value = emptyList()
    }

    override fun missed(row: CallRow, title: String) {
        val e = graph.engine
        if (!e.settings.value.notify) return
        scope.launch {
            val chat = e.tx { chat(row.chat) }
            if (chat != null && chat.mutedUntil > e.now()) return@launch
            val hide = e.settings.value.preview == Preview.NOTHING || chat?.locked == true
            graph.notifier.show("m-${row.chat}", graph.notifier.base(Notifier.MISSED, if (row.video) "Missed video call" else "Missed call", if (hide) "" else title, open = "calls").setCategory(NotificationCompat.CATEGORY_MISSED_CALL))
        }
    }

    // ---- ringing

    private fun ring() {
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        val m = app.getSystemService(NotificationManager::class.java)
        if (m.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return // "do not disturb": only the notification, which Android judges itself
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) sing()
        @Suppress("DEPRECATION") val v = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (v.hasVibrator()) { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 220, 500, 1_800), 0)); buzz = v }
    }

    /** The chosen ringtone. A sound from the phone can be gone or not readable: then the app's own voice rings, for a call must be heard. */
    private fun sing() {
        val uri = Tone.uri(app, graph.engine.settings.value.ringTone, true) ?: return // silent: it still shakes
        play(uri, true, AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        if (tone == null) play(Voice.LOOM.ring, true, AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
    }

    private fun play(res: Int, loop: Boolean, usage: Int) = play(Uri.parse("android.resource://${app.packageName}/$res"), loop, usage)
    private fun play(uri: Uri, loop: Boolean, usage: Int) {
        tone?.release()
        tone = runCatching { MediaPlayer.create(app, uri, null, AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), audio.generateAudioSessionId())?.apply { isLooping = loop; if (!loop) setOnCompletionListener { it.release(); if (tone === it) tone = null }; start() } }.getOrNull()
    }

    private fun quiet() { tone?.release(); tone = null; buzz?.cancel(); buzz = null }

    // ---- Android's own call handling: other calls, headset buttons, cars, sound devices

    private fun type(c: Call) = if (c.video) CallAttributesCompat.CALL_TYPE_VIDEO_CALL else CallAttributesCompat.CALL_TYPE_AUDIO_CALL

    private fun register(c: Call) {
        val calls = graph.calls
        telecom = scope.launch {
            try {
                check(app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM) || app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
                val m = CallsManager(app)
                m.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING)
                // Android gets a neutral address: the name is only used on this phone, for example by a car.
                m.addCall(CallAttributesCompat(c.title, Uri.fromParts("relay", "call", null), if (c.mine) CallAttributesCompat.DIRECTION_OUTGOING else CallAttributesCompat.DIRECTION_INCOMING, type(c), CallAttributesCompat.SUPPORTS_SET_INACTIVE),
                    { calls.answer(c.video) }, { if (calls.now.value === c) calls.hangUp() }, { calls.hold(false) }, { calls.hold(true) }) {
                    control = this
                    launch { availableEndpoints.collect { all -> ends = all; route.ways.value = all.mapNotNull(::way); if (c.video) route.prefer(true) } }
                    launch { currentCallEndpoint.collect { x -> route.now.value = way(x) } }
                    launch { isMuted.collect { if (it != c.muted && calls.now.value === c && c.since > 0) calls.mute(it) } }
                    route.pick = { w -> ends.find { it.identifier.toString() == w.id }?.let { e -> launch { requestEndpointChange(e) } } }
                    if (c.stage != Stage.ASKING && c.stage != Stage.CALLING) launch { if (c.mine) setActive() else answer(type(c)) }
                }
            } catch (x: CancellationException) { throw x } catch (_: Exception) {
                if (calls.now.value === c && c.stage != Stage.OVER) fallback = Fallback(app, audio, route).also { it.begin(c.video) }
            }
        }
    }

    private var ends: List<CallEndpointCompat> = emptyList()
    private fun way(x: CallEndpointCompat): Route.Way? = Route.Way(x.identifier.toString(), when (x.type) { CallEndpointCompat.TYPE_EARPIECE -> "Phone"; CallEndpointCompat.TYPE_SPEAKER -> "Loudspeaker"; CallEndpointCompat.TYPE_WIRED_HEADSET -> "Wired headset"; else -> x.name.toString().ifEmpty { "Bluetooth" } },
        when (x.type) { CallEndpointCompat.TYPE_EARPIECE -> Route.Kind.EARPIECE; CallEndpointCompat.TYPE_SPEAKER -> Route.Kind.SPEAKER; CallEndpointCompat.TYPE_WIRED_HEADSET -> Route.Kind.WIRED; CallEndpointCompat.TYPE_BLUETOOTH -> Route.Kind.BLUETOOTH; else -> return null })

    /** Phones and tablets whose Android has no call handling: the sound devices are chosen directly. */
    private class Fallback(private val app: Context, private val audio: AudioManager, private val route: Route) {
        private val before = audio.mode
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
        private val watch = object : android.media.AudioDeviceCallback() { override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>) = look(true); override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>) = look(true) }
        private var video = false

        fun begin(video: Boolean) {
            this.video = video
            audio.requestAudioFocus(focus)
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            route.pick = ::use
            look(true)
            audio.registerAudioDeviceCallback(watch, null)
        }

        private fun kind(t: Int) = when (t) { AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Route.Kind.EARPIECE; AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Route.Kind.SPEAKER; AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> Route.Kind.WIRED; AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* BLE headset */ -> Route.Kind.BLUETOOTH; else -> null }
        private fun devices(): List<AudioDeviceInfo> = if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

        private fun look(choose: Boolean) {
            val all = devices().mapNotNull { d -> kind(d.type)?.let { k -> Route.Way(k.name, when (k) { Route.Kind.EARPIECE -> "Phone"; Route.Kind.SPEAKER -> "Loudspeaker"; Route.Kind.WIRED -> "Wired headset"; Route.Kind.BLUETOOTH -> d.productName.toString() }, k) } }.distinct()
            route.ways.value = all
            if (choose) (all.find { it.kind == Route.Kind.BLUETOOTH } ?: all.find { it.kind == Route.Kind.WIRED } ?: all.find { it.kind == if (video) Route.Kind.SPEAKER else Route.Kind.EARPIECE } ?: all.firstOrNull())?.let(::use)
        }

        @Suppress("DEPRECATION")
        private fun use(w: Route.Way) {
            if (Build.VERSION.SDK_INT >= 31) devices().find { kind(it.type) == w.kind }?.let(audio::setCommunicationDevice)
            else { if (w.kind == Route.Kind.BLUETOOTH) { audio.startBluetoothSco(); audio.isBluetoothScoOn = true } else { audio.isBluetoothScoOn = false; audio.stopBluetoothSco() }; audio.isSpeakerphoneOn = w.kind == Route.Kind.SPEAKER }
            route.now.value = w
        }

        @Suppress("DEPRECATION")
        fun end() {
            audio.unregisterAudioDeviceCallback(watch)
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else { audio.isBluetoothScoOn = false; audio.stopBluetoothSco(); audio.isSpeakerphoneOn = false }
            audio.mode = before
            audio.abandonAudioFocusRequest(focus)
        }
    }

    // ---- notification

    internal suspend fun notification(c: Call): Notification {
        val e = graph.engine
        val hide = e.settings.value.preview == Preview.NOTHING && c.stage == Stage.ASKING
        val name = if (hide) "Contact" else c.title
        val face = withContext(Dispatchers.IO) { graph.notifier.face(e, if (hide) null else c.avatar, if (hide) "" else c.chat, c.group) }
        return build(c, name, face)
    }

    internal fun build(c: Call, name: String, face: androidx.core.graphics.drawable.IconCompat?): Notification {
        fun page(act: String) = PendingIntent.getActivity(app, act.hashCode(), Calls.intent(app, act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun tell(act: String) = PendingIntent.getService(app, act.hashCode(), Intent(app, CallService::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val who = Person.Builder().setName(name.ifBlank { "Contact" }).setIcon(face).setImportant(true).build()
        val asking = c.stage == Stage.ASKING
        val b = NotificationCompat.Builder(app, if (asking) Notifier.CALLS else Notifier.ONGOING).setSmallIcon(if (c.video) R.drawable.ic_videocam else R.drawable.ic_call).setColor(Notifier.COLOR)
            .setContentIntent(page("")).setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentText(if (asking) (if (c.video) "Incoming video call" else "Incoming voice call") else "Call in progress").setPriority(if (asking) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
        if (asking) b.setFullScreenIntent(page(""), true).setStyle(NotificationCompat.CallStyle.forIncomingCall(who, tell(CallService.DECLINE), page(CallActivity.ANSWER)).setIsVideo(c.video))
        else { b.setStyle(NotificationCompat.CallStyle.forOngoingCall(who, tell(CallService.END)).setIsVideo(c.video)); if (c.answeredAt > 0) b.setUsesChronometer(true).setWhen(c.answeredAt).setShowWhen(true) }
        return b.build()
    }
}

/** Keeps the microphone and the camera working while the person uses other apps during a call. */
class CallService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val calls = (graph.state.value as? Graph.State.Open)?.let { graph.calls }
        when (i?.action) { DECLINE -> { calls?.decline(); if (!running) stopSelf(); return START_NOT_STICKY }; END -> calls?.hangUp(); MUTE -> calls?.run { now.value?.let { mute(!it.muted) } } }
        val c = calls?.now?.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING }
        val out = PhoneOutside(graph)
        // Android wants an answer at once: first a plain one, then the one with the picture.
        val plain = if (c != null) out.build(c, c.title, null) else NotificationCompat.Builder(this, Notifier.ONGOING).setSmallIcon(R.drawable.ic_call).setContentTitle("Call").build()
        fun front(types: Int) = try { ServiceCompat.startForeground(this, Notifier.CALL, plain, types); true } catch (_: Exception) { false }
        // Answered from outside the app (a headset, a car, the system's own button): the microphone may be named only once the call page is open.
        running = front(types(c)) || Build.VERSION.SDK_INT >= 30 && front(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        if (!running) { stopSelf(); return START_NOT_STICKY }
        if (c == null) { stopForeground(STOP_FOREGROUND_REMOVE); running = false; stopSelf(); return START_NOT_STICKY }
        graph.scope.launch { val n = out.notification(c); if (running && c.stage != Stage.OVER) getSystemService(NotificationManager::class.java).notify(Notifier.CALL, n) }
        return START_NOT_STICKY
    }

    private fun types(c: Call?): Int {
        fun may(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT < 30) return 0
        var t = 0
        if (may(android.Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (c?.video == true && may(android.Manifest.permission.CAMERA)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        return if (t == 0) ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else t or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    companion object {
        const val DECLINE = "decline"; const val END = "end"; const val MUTE = "mute"
        private var running = false
        fun start(c: Context) { try { c.startForegroundService(Intent(c, CallService::class.java)) } catch (_: IllegalStateException) { } }
        /** The camera was turned on, or the clock starts. */
        fun refresh(c: Context) { if (running) start(c) }
        fun stop(c: Context) { c.stopService(Intent(c, CallService::class.java)) }
    }
}
