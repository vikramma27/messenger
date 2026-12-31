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
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.DisconnectCause
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallException
import androidx.core.telecom.CallsManager
import androidx.core.graphics.drawable.IconCompat
import app.relay.Graph
import app.relay.R
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.ChatKind
import app.relay.core.Preview
import app.relay.ui.Day
import app.relay.ui.Looks
import app.relay.ui.gameName
import app.relay.graph
import app.relay.work.Face
import app.relay.work.Heard
import app.relay.work.Notifier
import app.relay.work.Press
import app.relay.work.Tone
import app.relay.work.Voice
import app.relay.work.Volume
import app.relay.work.Woven
import app.relay.work.Sos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Which loudspeaker or headset a call uses. */
class Route {
    enum class Kind { EARPIECE, SPEAKER, WIRED, BLUETOOTH }
    class Way(val id: String, val name: String, val kind: Kind) { override fun equals(other: Any?) = other is Way && other.id == id; override fun hashCode() = id.hashCode() }

    val ways = MutableStateFlow<List<Way>>(emptyList())
    val now = MutableStateFlow<Way?>(null)
    internal var pick: (Way) -> Unit = {}
    /** The person has chosen: the app moves the sound by itself no more in this call. */
    private var chosen = false
    fun choose(w: Way) { chosen = true; pick(w) }
    /** A new call begins. */
    internal fun fresh() { chosen = false }

    /** Holding a phone in front of the face needs the loudspeaker; a headset always stays. */
    fun prefer(video: Boolean) {
        if (chosen || now.value?.kind == Kind.WIRED || now.value?.kind == Kind.BLUETOOTH) return
        ways.value.find { it.kind == if (video) Kind.SPEAKER else Kind.EARPIECE }?.let(pick)
    }
}

/** Whether the sound goes anywhere but to the phone's own ear piece: the button then looks switched on, for a Bluetooth or a wired headset as for the loudspeaker. */
internal val Route.Way?.away get() = this != null && kind != Route.Kind.EARPIECE

/** Android's own list of the calls on this phone. Tests bring one of their own. */
internal fun interface Books {
    /** Returns when the call has ended for Android; [over]: somebody hung up outside the app, or Android itself ended its entry. */
    suspend fun add(c: CallAttributesCompat, taken: suspend (Int) -> Unit, over: suspend (DisconnectCause) -> Unit, runs: suspend () -> Unit, rests: suspend () -> Unit, block: CallControlScope.() -> Unit)

    companion object {
        fun of(app: Context) = Books { c, taken, over, runs, rests, block ->
            check(app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM) || app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
            val m = CallsManager(app)
            m.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING)
            m.addCall(c, taken, over, runs, rests, block)
        }
    }
}

/** The real phone around a call. */
class PhoneOutside internal constructor(private val graph: Graph, private val books: Books) : Calls.Outside {
    constructor(graph: Graph) : this(graph, Books.of(graph.app))
    private val app get() = graph.app
    private val scope get() = graph.scope
    override val route = Route()
    override fun strong(): Boolean = runCatching {
        val b = app.getSystemService(android.os.BatteryManager::class.java)
        !app.getSystemService(PowerManager::class.java).isPowerSaveMode && (b.isCharging || b.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) > 30)
    }.getOrDefault(false)
    override fun passage(me: String, host: Passage.Host): Passage = Passer(me, host, android.os.SystemClock::elapsedRealtime)
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }
    private var tone: MediaPlayer? = null
    private var buzz: Vibrator? = null
    private var telecom: Job? = null
    private var control: CallControlScope? = null
    private var fallback: Fallback? = null
    private var near: PowerManager.WakeLock? = null
    override fun hot() = android.os.Build.VERSION.SDK_INT >= 29 && runCatching { app.getSystemService(PowerManager::class.java).currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE }.getOrDefault(false)
    private var beep: ToneGenerator? = null

    /** Android is busy with an ordinary call of the SIM: ringing, or talking. */
    override val sim get() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_RINGTONE
    override val taken get() = audio.mode == AudioManager.MODE_IN_CALL
    override val hidden get() = app.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked && Build.VERSION.SDK_INT >= 34 && !app.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    override fun incoming(c: Call) {
        announce(c)
        // On screen there is no notification to tap: the page itself opens.
        if (graph.visible.value) app.startActivity(Calls.intent(app))
        if (c.soft) soft() else {
            ring()
            // After a wake-up nobody answered, agreed to together with this: then this one person's call rings like the alarm did.
            if (tone == null) scope.launch { if (graph.engine.wakes.mayRing(c.chat, System.currentTimeMillis()) && graph.calls.now.value === c && c.stage == Stage.ASKING && tone == null) wake() }
        }
        register(c)
    }

    /**
     * Android's sign of a call that rings. It comes down over whatever is on the screen: over another app that is its purpose, over the page of this very
     * call it hid the name. While that page is looked at the sign stands quietly in the list; whoever leaves the page without an answer gets it back.
     * Not whoever switched the screen off there: a loud sign would light it again.
     */
    internal fun announce(c: Call) = scope.launch {
        fun rings() = graph.calls.now.value === c && c.stage == Stage.ASKING
        if (graph.visible.value) withTimeoutOrNull(2_500) { graph.calls.looked.first { it } } // the page is on its way
        var before = false
        graph.calls.looked.takeWhile { rings() }.collect { seen ->
            if (!seen && before && !app.getSystemService(PowerManager::class.java).isInteractive) return@collect
            before = seen || before
            val note = notification(c, seen)
            if (rings()) put(Notifier.CALL, note)
        }
    }

    override fun joined(c: Call) {
        graph.notifier.cancel("m-${c.chat}") // whoever talks with them now has not missed them any more
        quiet()
        CallService.start(app)
        register(c)
    }

    /** The second call: a soft tone in the call's own sound, and a quiet notification with both answers. */
    override fun waiting(c: Call?) {
        val m = app.getSystemService(NotificationManager::class.java)
        if (c == null) { beep?.release(); beep = null; m.cancel(WAITING); return }
        soft()
        scope.launch {
            val hide = graph.engine.settings.value.preview == Preview.NOTHING || secret(c)
            val n = beside(c, if (hide) "" else c.title, look(c, hide), false)
            if (graph.calls.waiting.value === c) put(WAITING, n)
        }
    }

    /**
     * The quiet note of a call that waits while another one runs. From Android 12 on Android refuses the look of a call for everything that is neither
     * a running service nor able to fill the screen (IllegalArgumentException): without the way to the full page nobody saw this note there. It fills
     * nothing all the same, because its channel is a quiet one.
     */
    internal fun beside(c: Call, name: String, look: Look, public: Boolean): Notification {
        val swap = page(CallActivity.SWAP, c)
        val b = begin(c, Notifier.ONGOING, name, look, public).says("Calling while you are in a call"); b.setGroup("second call")
        b.call(listOf(Press("Decline", tell(CallService.WAIT_DECLINE), Press.Kind.NO, R.drawable.ic_call_end), Press("Answer", swap, Press.Kind.YES, if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill)))
            .setFullScreenIntent(page(""), false).setStyle(incoming(person(name, look), CallService.WAIT_DECLINE, swap))
        if (!public) b.setPublicVersion(beside(c, "", look.nobody ?: Look(), true))
        return b.build()
    }

    /** The tone of a waiting call, through the call's own sound, so that it never drowns the voice. */
    private fun soft() {
        val loud = (60 * part(Heard.VOICES)).toInt()
        if (beep != null || loud == 0) return
        beep = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, loud).apply { startTone(ToneGenerator.TONE_SUP_CALL_WAITING) } }.getOrNull()
    }

    override fun resume(c: Call, done: () -> Unit) {
        val x = control ?: return done()
        scope.launch { if (runCatching { x.setActive() }.getOrNull() is androidx.core.telecom.CallControlResult.Success) done() }
    }

    override fun outgoing(c: Call) {
        graph.notifier.cancel("m-${c.chat}"); graph.notifier.cancel("wc-${c.chat}")
        CallService.start(app)
        register(c)
        play(R.raw.dialing, true, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
    }

    override fun told(c: Call) = CallService.retell(graph, c)
    override fun unmuted() { runCatching { if (audio.isMicrophoneMute) audio.isMicrophoneMute = false } }
    override fun filmsUnseen() = virtual(Build.HARDWARE) && android.util.Log.isLoggable("unseen", android.util.Log.DEBUG)

    /** For the caller: somebody took it. For the receiver: they did. */
    override fun answered(c: Call) {
        graph.notifier.cancel("m-${c.chat}")
        quiet()
        CallService.start(app)
        CallService.refresh(app)
        val x = control
        if (x != null) scope.launch { talks(x, c) } else if (fallback != null) alone(c)
        if (near == null) {
            val p = app.getSystemService(PowerManager::class.java)
            if (p.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) near = p.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "relay:call").apply { setReferenceCounted(false) }
            scope.launch { route.now.collect { w -> val on = w?.kind == Route.Kind.EARPIECE && graph.calls.busy.value; near?.let { if (on && !it.isHeld) it.acquire(4 * 3_600_000L) else if (!on && it.isHeld) it.release() } } }
        }
    }

    override fun asked(c: Call, t: TableAsk?) {
        val m = app.getSystemService(NotificationManager::class.java)
        if (t == null) { m.cancel(TABLE); return }
        if (graph.looked) return // in the app the line at the top asks
        scope.launch {
            val e = graph.engine
            if (!e.settings.value.notify) return@launch
            val hide = e.settings.value.preview == Preview.NOTHING || secret(c)
            val join = graph.notifier.open("game/${t.room}") // the app sits down there itself: what opens the table is not given away with the notification
            val b = graph.notifier.base(Notifier.GAMES, if (hide) "A game in your call" else tableWords(t), if (hide) "" else "In your call", shown = "A game in your call", sign = R.drawable.ic_casino)
            b.setContentIntent(join).addAction(R.drawable.ic_casino, "Join", join).setCategory(NotificationCompat.CATEGORY_SOCIAL)
            // Whoever asks is seen, with the sign of the app, as with a message.
            if (!hide && t.from.isNotEmpty()) with(graph.notifier) { b.like(e, t.from, e.tx { contact(t.from)?.avatar }) }
            if (c.table === t && c.stage != Stage.OVER) try { m.notify(TABLE, b.build()) } catch (_: SecurityException) { }
        }
    }

    override fun ended(c: Call, end: Int) {
        quiet()
        app.getSystemService(NotificationManager::class.java).cancel(Notifier.CALL)
        app.getSystemService(NotificationManager::class.java).cancel(TABLE)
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
            val b = graph.notifier.missed(if (row.video) "Missed video call" else "Missed call", if (hide) "" else title)
            if (!hide) {
                with(graph.notifier) { b.like(e, row.chat, e.tx { contact(row.chat)?.avatar } ?: chat?.avatar, chat?.kind == ChatKind.GROUP) }
                // Only where it is said who called: nobody rings somebody they cannot see.
                b.addAction(R.drawable.ic_call, "Call back", PendingIntent.getActivity(app, 0, CallBack.intent(app, row.chat, row.video), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            graph.notifier.show("m-${row.chat}", b)
        }
    }

    // ---- ringing

    private fun ring() {
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        val m = app.getSystemService(NotificationManager::class.java)
        if (m.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) return // "do not disturb": only the notification, which Android judges itself
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL && !Sos.hushed(app)) sing()
        @Suppress("DEPRECATION") val v = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (v.hasVibrator()) { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 220, 500, 1_800), 0)); buzz = v }
    }

    /** The chosen ringtone. A sound from the phone can be gone or not readable: then the app's own voice rings, for a call must be heard. */
    internal fun sing() {
        val uri = Tone.uri(app, graph.engine.settings.value.ringTone, true) ?: return // silent: it still shakes
        if (part(Heard.RING) == 0f) return
        play(uri, true, AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        if (tone == null) play(Voice.LOOM.ring, true, AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
    }

    /** As loud as alarms: also on a silent phone. */
    private fun wake() {
        play(Voice.LOOM.ring, true, AudioAttributes.USAGE_ALARM)
        @Suppress("DEPRECATION") val v = app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (buzz == null && v.hasVibrator()) { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 220, 500, 1_800), 0), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()); buzz = v }
    }

    /** What the person left of a kind of sound under Volume. */
    private fun part(kind: Heard) = Volume.part(kind.of(graph.engine.settings.value))

    private fun play(res: Int, loop: Boolean, usage: Int) = play(Uri.parse("android.resource://${app.packageName}/$res"), loop, usage)
    private fun play(uri: Uri, loop: Boolean, usage: Int) {
        tone?.release()
        val part = if (usage == AudioAttributes.USAGE_ALARM) 1f else part(if (usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) Heard.RING else Heard.VOICES)
        tone = runCatching { MediaPlayer.create(app, uri, null, AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), audio.generateAudioSessionId())?.apply { isLooping = loop; setVolume(part, part); if (!loop) setOnCompletionListener { it.release(); if (tone === it) tone = null }; start() } }.getOrNull()
    }

    private var small: MediaPlayer? = null
    override fun wrote() {
        small?.release()
        small = runCatching { MediaPlayer.create(app, Uri.parse("android.resource://${app.packageName}/${R.raw.pluck}"), null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), audio.generateAudioSessionId())
            ?.apply { val v = 0.5f * part(Heard.VOICES); setVolume(v, v); start() } }.getOrNull()
    }

    private fun quiet() { small?.release(); small = null; tone?.release(); tone = null; buzz?.cancel(); buzz = null; if (graph.calls.waiting.value == null) { beep?.release(); beep = null } }

    // ---- Android's own call handling: other calls, headset buttons, cars, sound devices

    private fun type(c: Call) = if (c.video) CallAttributesCompat.CALL_TYPE_VIDEO_CALL else CallAttributesCompat.CALL_TYPE_AUDIO_CALL

    private fun register(c: Call) {
        val calls = graph.calls
        // The call that gave way to this one (both rang each other at the same moment) leaves nothing behind.
        val job = telecom
        if (job != null) { val x = control; control = null; scope.launch { if (x != null) runCatching { x.disconnect(DisconnectCause(DisconnectCause.LOCAL)) }; job.cancel() } }
        fallback?.end(); fallback = null
        telecom = scope.launch {
            var lone = false
            try {
                // Android gets a neutral address: the name is only used on this phone, for example by a car.
                books.add(CallAttributesCompat(c.title, Uri.fromParts("relay", "call", null), if (c.mine) CallAttributesCompat.DIRECTION_OUTGOING else CallAttributesCompat.DIRECTION_INCOMING, type(c), CallAttributesCompat.SUPPORTS_SET_INACTIVE),
                    // Said at a headset, a watch or in a car, without the page in sight: heard, and not filmed. A word that comes late means no other call.
                    { if (calls.now.value === c && c.stage == Stage.ASKING) { val sees = calls.looked.value; calls.answer(c.video && sees, c.id); if (c.video && !sees) c.note = "You answered without your camera."
                        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) c.denied = "microphone" } },
                    // Android ends an entry whose state stays the same for five seconds, some versions also while it only rings at the other end: nobody hung up then.
                    { why -> android.util.Log.i("calls", "Android ended its entry: ${why.code}"); if (forgot(c, why.code)) lone = true else if (calls.now.value === c) calls.hangUp() }, { if (calls.now.value === c) calls.hold(false) }, { if (calls.now.value === c) calls.hold(true) }) {
                    control = this
                    launch { availableEndpoints.collect { all -> ends = all; route.ways.value = all.mapNotNull(::way); if (c.video) route.prefer(true) } }
                    launch { currentCallEndpoint.collect { x -> route.now.value = way(x) } }
                    launch { isMuted.collect { calls.hush(c, it) } }
                    route.pick = { w -> ends.find { it.identifier.toString() == w.id }?.let { e -> launch { requestEndpointChange(e) } } }
                    if (c.stage != Stage.ASKING && c.stage != Stage.CALLING) launch { talks(this@add, c) }
                }
            } catch (x: CancellationException) { if (!isActive) throw x } catch (_: Exception) { lone = true }
            if (lone) alone(c)
        }
    }

    /** The call runs without Android's list: the app looks after its sound itself. While it rings here only other sounds are silenced: in the mode of a call a phone would ring in its earpiece. */
    private fun alone(c: Call) {
        val calls = graph.calls
        if (calls.now.value !== c || c.stage == Stage.OVER) return
        control = null
        val f = fallback ?: Fallback(app, audio, route) { held -> if (calls.now.value === c) calls.hold(held) }.also { fallback = it }
        if (c.stage == Stage.ASKING) f.hush() else f.begin(c.video)
    }

    /** Whether Android let go of its entry of a call by itself. Nobody can refuse a call that was answered: then it was Android that missed the answer. */
    private fun forgot(c: Call, code: Int) = code == DisconnectCause.ERROR || code == DisconnectCause.REJECTED && c.stage != Stage.ASKING

    /** Tells Android that both talk. A busy phone misses Android's five seconds for that, so it is told again. When it never takes it, its entry goes and the call stays. */
    private suspend fun talks(x: CallControlScope, c: Call) {
        fun ours() = control === x && c.stage != Stage.OVER && !c.held
        for (n in 1..3) {
            if (!ours()) return
            val r = runCatching { if (c.mine || n > 1) x.setActive() else x.answer(type(c)) }.getOrNull()
            // An ordinary call of the phone that cannot be put on hold has the sound: that is no fault of Android's list.
            if (r is CallControlResult.Success || r is CallControlResult.Error && r.errorCode == CallException.ERROR_CANNOT_HOLD_CURRENT_ACTIVE_CALL) return
            delay(500L * n)
        }
        if (!ours()) return
        runCatching { x.disconnect(DisconnectCause(DisconnectCause.LOCAL)) }
        alone(c)
    }

    private var ends: List<CallEndpointCompat> = emptyList()
    private fun way(x: CallEndpointCompat): Route.Way? = Route.Way(x.identifier.toString(), when (x.type) { CallEndpointCompat.TYPE_EARPIECE -> "Phone"; CallEndpointCompat.TYPE_SPEAKER -> "Loudspeaker"; CallEndpointCompat.TYPE_WIRED_HEADSET -> "Wired headset"; else -> x.name.toString().ifEmpty { "Bluetooth" } },
        when (x.type) { CallEndpointCompat.TYPE_EARPIECE -> Route.Kind.EARPIECE; CallEndpointCompat.TYPE_SPEAKER -> Route.Kind.SPEAKER; CallEndpointCompat.TYPE_WIRED_HEADSET -> Route.Kind.WIRED; CallEndpointCompat.TYPE_BLUETOOTH -> Route.Kind.BLUETOOTH; else -> return null })

    /** Phones and tablets whose Android has no call handling: the sound devices are chosen directly. */
    private class Fallback(private val app: Context, private val audio: AudioManager, private val route: Route, private val hold: (Boolean) -> Unit) {
        // An ordinary call of the phone takes the sound away: this call waits on hold and comes back after it.
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { when (it) { AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS -> hold(true); AudioManager.AUDIOFOCUS_GAIN -> hold(false) } }.build()
        private val watch = object : android.media.AudioDeviceCallback() { override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>) = look(true); override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>) = look(true) }
        private var video = false

        private var begun = false
        fun hush() { audio.requestAudioFocus(focus) }

        fun begin(video: Boolean) {
            if (begun) return
            begun = true; this.video = video
            hush()
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            route.pick = ::use
            look(true)
            audio.registerAudioDeviceCallback(watch, null)
        }

        private fun kind(t: Int) = when (t) { AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Route.Kind.EARPIECE; AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Route.Kind.SPEAKER; AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> Route.Kind.WIRED; AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* BLE headset */ -> Route.Kind.BLUETOOTH; else -> null }
        private fun devices(): List<AudioDeviceInfo> = if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

        private fun look(choose: Boolean) {
            val all = devices().mapNotNull { d -> kind(d.type)?.let { k -> Route.Way(k.name, when (k) { Route.Kind.EARPIECE -> "Phone"; Route.Kind.SPEAKER -> "Loudspeaker"; Route.Kind.WIRED -> "Wired headset"; Route.Kind.BLUETOOTH -> d.productName.toString() }, k) } }.distinct()
            val headset = all.any { it !in route.ways.value && (it.kind == Route.Kind.BLUETOOTH || it.kind == Route.Kind.WIRED) }
            route.ways.value = all
            if (choose && !headset && route.now.value in all) return // the sound stays where it is, above all where the person put it; only a headset that comes takes it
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
            audio.mode = AudioManager.MODE_NORMAL // gives up only what this app asked for; what was before may have been Android's own mode of this very call
            audio.abandonAudioFocusRequest(focus)
        }
    }

    // ---- notification

    internal companion object {
        private const val WAITING = 31; private const val TABLE = 32
        /** Colours and faces as the last note of a call had them: its page opens right after the note and begins with them, not with a stranger's. */
        @Volatile var known = Looks()
    }

    /** Android may refuse a notification: nothing else of the call may stop because of that. */
    private fun put(id: Int, n: Notification) = try { app.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) { } catch (x: IllegalArgumentException) { x.printStackTrace() }

    /** A call in a hidden chat never says outside the app whose it is. */
    private suspend fun secret(c: Call) = graph.engine.tx { chat(c.chat) }?.locked == true

    internal suspend fun notification(c: Call, seen: Boolean = false): Notification {
        val e = graph.engine
        val hide = e.settings.value.preview == Preview.NOTHING && c.stage == Stage.ASKING || secret(c)
        val name = if (hide) "Contact" else c.title
        return build(c, name, look(c, hide), seen = seen)
    }

    /** Colour and picture of a caller; [icon] is for the data that Android reads. [nobody]: the same for a locked screen, where it is not said who calls. */
    internal class Look(val dye: Int = 0, val face: Face? = null, val icon: IconCompat? = null, val nobody: Look? = null)
    private suspend fun look(c: Call, hide: Boolean): Look {
        val e = graph.engine
        return withContext(Dispatchers.IO) {
            val looks = Looks.of(e.dao.looksFlow().first()).also { known = it }
            // From Android 12 on Android draws the call and shows only the icon: nothing is drawn for nothing while a phone should ring.
            suspend fun of(ref: String?, id: String, nobody: Look?) = Look(looks.dye(id), if (Build.VERSION.SDK_INT < 31) graph.notifier.faces(e, ref, id, c.group) else null, if (Build.VERSION.SDK_INT < 31) graph.notifier.face(e, ref, id, c.group) else graph.notifier.caller(e, ref, id, c.group), nobody)
            of(null, "", null).let { if (hide) Look(it.dye, it.face, it.icon, it) else of(c.avatar, c.chat, it) }
        }
    }

    /** [of]: the call the button belongs to. A yes to one call, pressed when it is over, must not answer the next one. */
    private fun page(act: String, of: Call? = null) = PendingIntent.getActivity(app, act.hashCode(), Calls.intent(app, act, of?.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun tell(act: String) = PendingIntent.getService(app, act.hashCode(), Intent(app, CallService::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    /** Without a face (the first note of a call, made before the database answers) it is the app's sign: Android would write a letter of its own. */
    private fun person(name: String, look: Look) = Person.Builder().setName(name.ifBlank { "Contact" }).setIcon(look.icon ?: IconCompat.createWithResource(app, R.mipmap.launcher_round)).setImportant(true).build()

    /** Android's own look of a call, in the colours of the app as far as Android takes them: it is what keeps a call at the top, and from being swiped away. */
    private fun incoming(who: Person, no: String, yes: PendingIntent) = NotificationCompat.CallStyle.forIncomingCall(who, tell(no), yes).setAnswerButtonColorHint(Day.success.toArgb()).setDeclineButtonColorHint(Day.danger.toArgb())

    /** The words of a call's note, also in its data, which a watch or a reader takes: up to Android 11 the library would write "Ongoing call" there, even of a call on hold. */
    private fun Woven.says(words: String): Woven { if (Build.VERSION.SDK_INT < 31) extras.putCharSequence(NotificationCompat.EXTRA_TEXT, words); return setContentText(words) }

    /** What every note of a call has. It names a group of its own: Android 15 folds notes that name none into one line with "Ready to receive", without clock and button. Up to Android 11 the content is the app's own, from Android 12 on Android draws it and takes no other, see [incoming]. */
    private fun begin(c: Call, channel: String, name: String, look: Look, public: Boolean): Woven {
        val b = graph.notifier.plain(channel, name.ifBlank { "Contact" }, if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill).of(look.dye, look.face)
        // The small sign stays the app's own, as on every other note: Android sets it beside the face, and it says whose call this is. That it is a call the words say.
        b.setContentIntent(page("")).setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL).setGroup("call")
            .setVisibility(if (public) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
        return b
    }

    /** The call's notification. On a locked phone that hides private content Android shows its public version, without name or face. [seen]: its page is on the screen. */
    internal fun build(c: Call, name: String, look: Look = Look(), public: Boolean = false, seen: Boolean = false): Notification {
        val who = person(name, look)
        val asking = c.stage == Stage.ASKING; val loud = asking && !seen
        val b = begin(c, if (loud) Notifier.CALLS else Notifier.ONGOING, name, look, public)
            .says(if (asking) (if (c.video) "Incoming video call" else "Incoming voice call") else if (c.held) "On hold" else if (c.rests) "On hold, on another call" else if (c.readBy.isNotEmpty()) "Captions are on: your words are written there" else if (c.sharing) "Sharing your screen" else "Call in progress")
        b.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setPriority(if (loud) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
        if (asking) b.call(listOf(Press("Decline", tell(CallService.DECLINE), Press.Kind.NO, R.drawable.ic_call_end), Press("Answer", page(CallActivity.ANSWER, c), Press.Kind.YES, if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill)))
            .setFullScreenIntent(page(""), loud).setStyle(incoming(who, CallService.DECLINE, page(CallActivity.ANSWER, c)).setIsVideo(c.video))
        else {
            val runs = c.answeredAt > 0 && !c.waits
            // Coloured like the page of the call; Android allows that to the note of a running service only, and puts such a one at the top.
            b.setColorized(true).setStyle(NotificationCompat.CallStyle.forOngoingCall(who, tell(CallService.END)).setDeclineButtonColorHint(Day.danger.toArgb()).setIsVideo(c.video))
            if (runs) b.setUsesChronometer(true).setWhen(c.answeredAt).setShowWhen(true)
            val end = Press("End", tell(CallService.END), Press.Kind.NO, R.drawable.ic_call_end)
            b.call(if (c.sharing) listOf(Press("Stop sharing", tell(CallService.STOP_SHARING)), end) else listOf(end), if (runs) SystemClock.elapsedRealtime() - (System.currentTimeMillis() - c.answeredAt) else null)
            if (c.sharing) b.addAction(R.drawable.ic_close, "Stop sharing", tell(CallService.STOP_SHARING))
        }
        if (!public) b.setPublicVersion(build(c, "", look.nobody ?: Look(), true, seen))
        return b.build()
    }
}

/** Keeps the microphone and the camera working while the person uses other apps during a call. */
class CallService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    /** The last whole notification of this call: shown again at once when the service is started anew, so that name and colour do not blink. Only while it still says the same: an answered call must not be announced once more. */
    private var full: Triple<Call, Stage, Notification>? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val calls = (graph.state.value as? Graph.State.Open)?.let { graph.calls }
        when (i?.action) {
            DECLINE -> { calls?.decline(); if (!running) stopSelf(); return START_NOT_STICKY }
            END -> calls?.hangUp(); MUTE -> calls?.mute(true); UNMUTE -> calls?.mute(false) // each does what it says: a second press of "Mute" opens nothing
            WAIT_DECLINE -> calls?.declineWaiting()
            STOP_SHARING -> calls?.share(null)
        }
        val c = calls?.now?.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING }
        val out = PhoneOutside(graph)
        // Android wants an answer at once: first a plain one, then the one with the picture.
        val plain = full?.takeIf { it.first === c && it.second == c?.stage }?.third ?: if (c != null) out.build(c, "") else graph.notifier.plain(Notifier.ONGOING, "Call", R.drawable.ic_call_fill).build()
        fun front(types: Int) = try { ServiceCompat.startForeground(this, Notifier.CALL, plain, types); true } catch (_: Exception) { false }
        // Answered from outside the app (a headset, a car, the system's own button): the microphone may be named only once the call page is open.
        running = front(types(c)) || Build.VERSION.SDK_INT >= 30 && front(ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        coming = false
        // Android lets the screen be filmed only once this service says so: only then the waiting share may begin.
        val go = shared; shared = null; asked = false
        if (go != null) { if (running && c != null) go() else c?.note = "Your screen cannot be shared at the moment" }
        if (!running) { stopSelf(); return START_NOT_STICKY }
        if (c == null) { stopForeground(STOP_FOREGROUND_REMOVE); running = false; stopSelf(); return START_NOT_STICKY }
        graph.scope.launch { val n = out.notification(c); full = Triple(c, c.stage, n); if (running && c.stage != Stage.OVER) getSystemService(NotificationManager::class.java).notify(Notifier.CALL, n) }
        return START_NOT_STICKY
    }

    private fun types(c: Call?): Int {
        fun may(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT < 30) return 0
        var t = 0
        if (may(android.Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (c?.video == true && may(android.Manifest.permission.CAMERA)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (c != null && (asked || c.sharing)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        return if (t == 0) ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else t or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    companion object {
        const val DECLINE = "decline"; const val END = "end"; const val MUTE = "mute"; const val UNMUTE = "unmute"
        const val WAIT_DECLINE = "wait-decline"; const val STOP_SHARING = "stop-sharing"
        private var running = false
        private var asked = false // Android said yes to filming the screen, and the filming is about to begin
        private var shared: (() -> Unit)? = null
        /** Starts sharing once Android knows that this service films the screen. */
        fun share(c: Context, then: () -> Unit) { asked = true; shared = then; start(c) }
        /** Asked for, but not (or not again) in the foreground yet: stopped now, Android would end the whole app. Without a call it ends by itself. */
        @Volatile private var coming = false
        fun start(c: Context) { coming = true; try { c.startForegroundService(Intent(c, CallService::class.java)) } catch (_: IllegalStateException) { coming = false } }
        /** The camera was turned on: Android has to be told of it. */
        fun refresh(c: Context) { if (running) start(c) }
        /** The words of the notification changed (its clock began, on hold, or back): nothing of the service itself. */
        fun retell(g: Graph, c: Call) { if (running) g.scope.launch { val n = PhoneOutside(g).notification(c); if (running && g.calls.now.value === c) g.app.getSystemService(NotificationManager::class.java).notify(Notifier.CALL, n) } }
        fun stop(c: Context) { if (!coming) c.stopService(Intent(c, CallService::class.java)) }
    }
}
