package app.relay.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.relay.Graph
import app.relay.calls.Route
import app.relay.calls.Stage
import app.relay.core.Bond
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.FileRow
import app.relay.core.ListenBook
import app.relay.core.ListenEar
import app.relay.core.ListenFollow
import app.relay.core.ListenState
import app.relay.core.ListenVoice
import app.relay.ui.explain
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A player whose loudness and way out can be set: beside a call it goes where the call goes. */
interface RoomVoice : ListenVoice {
    fun loud(x: Float)
    /** [call]: as the voices of a call, to the same headphones. */
    fun way(call: Boolean)
}

/** Reads an encrypted file where the player asks, so that nothing readable is written to the storage. */
@OptIn(UnstableApi::class)
private class SealedSource(private val open: () -> SeekableByteChannel) : BaseDataSource(false) {
    private var c: SeekableByteChannel? = null
    private var left = 0L
    private var at: Uri? = null
    override fun open(spec: DataSpec): Long {
        transferInitializing(spec); at = spec.uri
        val x = open().also { c = it }; x.position(spec.position)
        left = if (spec.length != C.LENGTH_UNSET.toLong()) spec.length else (x.size() - spec.position).coerceAtLeast(0)
        transferStarted(spec); return left
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left <= 0) return C.RESULT_END_OF_INPUT
        val n = c!!.read(ByteBuffer.wrap(buffer, offset, minOf(length.toLong(), left).toInt())); if (n < 0) return C.RESULT_END_OF_INPUT
        left -= n; bytesTransferred(n); return n
    }
    override fun getUri() = at
    override fun close() { val x = c ?: return; c = null; at = null; x.close(); transferEnded() }
}

/** Media3 says to some milliseconds what is heard right now, which Android's simple player does not: two phones could not be kept together with that. */
@OptIn(UnstableApi::class)
class DeviceRoomVoice(c: Context) : RoomVoice {
    private val p = ExoPlayer.Builder(c).setSeekParameters(SeekParameters.EXACT).setWakeMode(C.WAKE_MODE_LOCAL).build()
    override var ready = false; private set
    override var failed = false; private set
    override var ended = false; private set
    init {
        way(false)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) ready = true; ended = state == Player.STATE_ENDED }
            override fun onPlayerError(error: PlaybackException) { failed = true }
        })
    }
    override fun open(source: () -> SeekableByteChannel) { p.setMediaSource(ProgressiveMediaSource.Factory(DataSource.Factory { SealedSource(source) }).createMediaSource(MediaItem.fromUri("room://sound"))); p.prepare() }
    override val at get() = p.currentPosition
    override fun start() { p.play() }
    override fun pause() { p.pause() }
    override fun seek(to: Long) { p.seekTo(to) }
    override fun speed(x: Float) { p.playbackParameters = PlaybackParameters(x) }
    override fun loud(x: Float) { p.volume = x }
    private var call: Boolean? = null
    override fun way(call: Boolean) {
        if (this.call == call) return; this.call = call
        // Nothing may take this sound along, no recording of the screen either; the player asks for no attention of its own, see [ListenPlay].
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(if (call) C.USAGE_VOICE_COMMUNICATION else C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_NONE).build(), false)
    }
    override fun release() = p.release()
}

/** How loud the music of a room is on this phone, and why it may be silent. */
enum class Hush { NOT, /** Somebody speaks in the call. */ LOW, /** The call goes over the loudspeaker or the ear piece: the microphone would hear the music. */ NO_HEADPHONES, /** Something else has the sound for a moment. */ OTHER, /** The call is still ringing. */ RINGS }

/**
 * Plays the listening room this phone is in. It goes on while the person moves through the app, with the screen off and outside it.
 *
 * Beside a call of the same two people the music is heard only through headphones that the person has called headphones: from a loudspeaker the
 * microphone would hear it, and the call would send it. The call itself is not touched, and nothing of the music is ever given to it.
 */
class ListenPlay(private val graph: Graph) {
    /** [track]: what is said of the file; [at]: where the sound is; [off]: how far it is from its right place, null while that is not measured. */
    data class Now(val chat: String, val book: ListenBook, val state: ListenState, val file: FileRow? = null, val ear: Int = ListenEar.QUIET, val at: Long = 0, val off: Long? = null, val hush: Hush = Hush.NOT)

    val now = MutableStateFlow<Now?>(null)
    /** The phone is in a room: the line to the service stays open, or a press of the other one would come late. */
    val busy by lazy { now.map { it != null }.distinctUntilChanged().stateIn(graph.scope, SharingStarted.Eagerly, false) }
    private val app get() = graph.app
    private val scope get() = graph.scope
    private val calls get() = graph.calls
    private lateinit var e: Engine
    private val manager by lazy { app.getSystemService(AudioManager::class.java) }
    private var follow: ListenFollow? = null
    private var holding = false
    private var away = false // another sound has the phone for a moment
    private var pulled = 0L
    private val prefs by lazy { app.getSharedPreferences("room", Context.MODE_PRIVATE) }

    fun start(e: Engine) {
        this.e = e
        scope.launch {
            runCatching { e.listens.restart() }
            var job: Job? = null; var room = ""
            combine(e.listens.allFlow(), e.dao.bondFlow(Bond.BLOCKED)) { all, bad -> all to bad.map { it.id }.toSet() }.collect { (all, bad) ->
                all.keys.filter { it in bad && all.getValue(it).let { b -> b.room.isNotEmpty() && !b.over } }.forEach { e.listens.drop(it) }
                val mine = all.entries.firstOrNull { it.value.inside && it.key !in bad }
                if (mine == null) { if (job != null) { job?.cancel(); job = null; room = ""; close() } }
                else { book = mine.value; if (room != mine.key + mine.value.room) { job?.cancel(); close(); room = mine.key + mine.value.room; book = mine.value; val chat = mine.key; job = scope.launch { run(chat) } } }
            }
        }
        scope.launch { e.events.collect { if (it is Event.Listen) say(it) } }
        scope.launch { calls.now.collect { c -> val n = now.value; if (c != null && n != null && c.stage != Stage.OVER && !beside(n.chat)) { if (n.state.playing) { pause(); graph.words.tryEmit("The music rests while you are on a call.") } } } }
    }

    private suspend fun say(x: Event.Listen) {
        if (x.what !in WORDS) return
        val who = e.tx { contact(x.chat)?.shown } ?: "Your contact"
        if (graph.visible.value && !(x.what == "came" && page == x.chat)) graph.words.tryEmit(WORDS.getValue(x.what).replace("$", who))
    }

    private var book = ListenBook()
    private suspend fun run(chat: String) {
        val f = ListenFollow(e, chat, scope) { graph.roomVoice(app).also { voice = it } }; follow = f
        graph.voice.stop(); now.value = Now(chat, book, e.listens.view(chat, book)); ListenService.follow(app)
        val clocks = scope.launch { var partner = 0; var ear = -1; var n = 0; while (isActive) {
            if (book.partner != partner) { partner = book.partner; if (partner != 0) e.listens.measure(chat); n = 0 }
            else if (partner != 0 && (n >= EVERY || f.ear != ear)) { ear = f.ear; e.listens.ask(chat); n = 0 }
            nap(1_000); n++
        } }
        try {
            while (true) {
                if (!book.open(e.now()) || e.listens.rested(chat, book)) { graph.words.tryEmit("The listening room has closed: nothing was heard or pressed for hours."); e.listens.expire(chat); return }
                e.listens.onward(chat, book); val rest = f.step(book); val s = e.listens.view(chat, book)
                val h = hush(chat); loud(h); hold(s.playing && h != Hush.NO_HEADPHONES && !beside(chat))
                val ear = if (f.ear == ListenEar.PLAYS && (h == Hush.NO_HEADPHONES || h == Hush.OTHER)) ListenEar.MUTE else f.ear
                e.listens.tell(chat, f.off, ear)
                now.value = Now(chat, book, s, f.file, ear, f.open?.takeIf { it.ready }?.at ?: s.placeAt(e.listens.clock(), book.track(s.track)?.millis ?: 0), f.off, h)
                nap(rest)
            }
        } finally { clocks.cancel() }
    }
    private var voice: RoomVoice? = null
    /** By the clock of the phone, not of what is drawn. */
    private suspend fun nap(ms: Long) = withContext(Dispatchers.Default) { delay(ms) }

    private fun close() { follow?.close(); follow = null; voice = null; hold(false); now.value = null; away = false }

    // ---- beside a call

    /** A call of these two alone. */
    private fun beside(chat: String) = calls.now.value?.let { it.stage != Stage.OVER && !it.group && it.chat == chat && it.seats.size <= 1 && !it.held } == true

    private fun way(): String? = calls.route.now.value?.takeIf { it.kind == Route.Kind.WIRED || it.kind == Route.Kind.BLUETOOTH }?.let { "${it.kind}/${it.name}" }
    /** Something is plugged in or connected, and nobody has said yet whether it is headphones: a Bluetooth loudspeaker looks the same to an app. */
    fun asksHeadphones(): Boolean = way()?.let { !prefs.getBoolean(it, false) } == true
    fun headphones() { way()?.let { prefs.edit().putBoolean(it, true).apply() } }

    private fun hush(chat: String): Hush {
        val c = calls.now.value?.takeIf { it.stage != Stage.OVER }
        return when {
            c == null -> if (away) Hush.OTHER else Hush.NOT
            !beside(chat) -> Hush.OTHER
            c.stage == Stage.ASKING || c.stage == Stage.CALLING -> Hush.RINGS
            android.os.SystemClock.elapsedRealtime() - pulled < 2_000 || way()?.let { prefs.getBoolean(it, false) } != true -> Hush.NO_HEADPHONES
            c.voice.speaks || c.seats.any { it.voice.speaks } -> Hush.LOW
            else -> Hush.NOT
        }
    }
    private var was = 1f
    private fun loud(h: Hush) {
        val v = voice ?: return; val call = calls.busy.value; val to = when (h) { Hush.NOT -> if (call) 0.6f else 1f; Hush.LOW -> 0.15f; else -> 0f }
        // Silent at once; back only little by little.
        was = if (to < was) (if (to == 0f) 0f else maxOf(to, was - 0.25f)) else minOf(to, was + 0.08f)
        v.loud(was); v.way(call)
    }

    // ---- the phone's sound

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener { changed(it) }.build()
    }
    private val noisy = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) unplugged() } }
    private var hears = false
    /** The headphones are out: silent before it reaches the loudspeaker, and the music rests for both, as after any press. */
    internal fun unplugged() {
        val n = now.value ?: return
        pulled = android.os.SystemClock.elapsedRealtime(); was = 0f; voice?.loud(0f)
        if (n.state.playing && !calls.busy.value) { pause(); graph.words.tryEmit("The headphones are out, so the music rests for you both.") }
    }
    internal fun changed(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> away = false
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit // Android lowers it by itself
            else -> {
                away = true; was = 0f; voice?.loud(0f)
                // A call of this app takes the sound a moment before it is known here which one it is.
                scope.launch { nap(400); val n = now.value; if (n != null && away) {
                    if (beside(n.chat)) away = false
                    else if (change == AudioManager.AUDIOFOCUS_LOSS || manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_RINGTONE) { if (n.state.playing) pause() }
                } }
            }
        }
    }
    /** Asked for only while something is heard, and never beside a call: the call would lose the sound to its own music. */
    private fun hold(on: Boolean) {
        if (on && !holding) { away = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED; holding = true }
        else if (!on && holding) { holding = false; manager.abandonAudioFocusRequest(focus); away = false }
        val listen = now.value != null && (on || calls.busy.value && follow != null)
        if (listen && !hears) { hears = true; ContextCompat.registerReceiver(app, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED) }
        else if (!listen && hears) { hears = false; runCatching { app.unregisterReceiver(noisy) } }
    }

    // ---- what a person presses, on the page, in the chat, in Android's media controls or on the headphones

    private fun act(block: suspend Engine.(String) -> Unit) { val chat = now.value?.chat ?: return; scope.launch { runCatching { e.block(chat) }.onFailure { graph.words.tryEmit(explain(it)) } } }
    fun play() {
        val n = now.value ?: return
        if (calls.busy.value && !beside(n.chat)) { graph.words.tryEmit("End the call first. Then you can listen."); return }
        // Another app or an ended call took the sound: whoever presses wants it back.
        if (holding && away) hold(false)
        graph.voice.pause(); act { listens.play(it) }
    }
    fun pause() = act { listens.pause(it) }
    fun toggle() { if (now.value?.state?.playing == true) pause() else play() }
    /** The chat whose room is open on the screen: who comes in is seen there, without a note over the buttons. */
    @Volatile var page: String? = null
    fun next() = act { listens.next(it) }
    fun back() = act { listens.back(it) }
    fun seek(to: Long) = act { listens.seek(it, to) }
    fun go(key: String) = act { listens.go(it, key) }
    fun leave() = act { listens.leave(it) }

    companion object {
        /** Seconds between two looks at the other phone's clock. Each is one small message there and one back. */
        const val EVERY = 30
        private val WORDS = mapOf("came" to "$ is in the listening room.", "left" to "$ has left the listening room.", "no" to "$ does not want to listen now.", "closed" to "This listening room is closed already.",
            "old" to "The app of $ is too old for a listening room.")
    }
}
