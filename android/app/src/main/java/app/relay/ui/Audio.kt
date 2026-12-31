package app.relay.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Secrets
import app.relay.core.b64
import app.relay.core.json
import app.relay.core.unb64
import app.relay.graph
import app.relay.work.VoiceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/** Reads an encrypted file where the player asks, so nothing readable is written to the storage. */
class ChannelSource(private val open: () -> SeekableByteChannel) : MediaDataSource() {
    private var c: SeekableByteChannel? = null
    private val length by lazy { channel().size() }
    private fun channel() = c ?: open().also { c = it }
    @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, most: Int): Int {
        if (position >= length) return -1
        val b = ByteBuffer.wrap(buffer, offset, most)
        channel().position(position)
        while (b.hasRemaining()) if (channel().read(b) < 0) break
        return b.position() - offset
    }
    override fun getSize() = length
    @Synchronized override fun close() { c?.close(); c = null }
}

/** A voice draft, held in memory while it is heard. */
class BytesSource(private val b: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= b.size) return -1
        val n = minOf(size.toLong(), b.size - position).toInt()
        System.arraycopy(b, position.toInt(), buffer, offset, n)
        return n
    }
    override fun getSize() = b.size.toLong()
    override fun close() = Unit
}

/** What makes the sound: [Speaker] on a phone, something quiet in tests. */
interface Sound {
    /** [ear]: through the earpiece, as in a call. [ready] comes once it can start, [done] at its end. */
    fun open(source: MediaDataSource, ear: Boolean, ready: () -> Unit, done: () -> Unit, failed: () -> Unit)
    fun start(speed: Float)
    fun pause()
    fun seek(at: Long)
    val at: Long
    /** How long it is, once it can start; 0 when nobody knows. */
    val long: Long get() = 0
    fun release()
}

class Speaker(private val c: Context) : Sound {
    private var p: MediaPlayer? = null
    override fun open(source: MediaDataSource, ear: Boolean, ready: () -> Unit, done: () -> Unit, failed: () -> Unit) {
        val m = MediaPlayer()
        p = m
        m.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK) // goes on with the screen off
        m.setAudioAttributes(if (ear) EAR else LOUD)
        m.setDataSource(source)
        m.setOnPreparedListener { ready() }
        m.setOnCompletionListener { done() }
        m.setOnErrorListener { _, _, _ -> failed(); true }
        m.prepareAsync()
    }
    override fun start(speed: Float) { val m = p ?: return; runCatching { m.playbackParams = PlaybackParams().setSpeed(speed) }; if (!m.isPlaying) m.start() }
    override fun pause() { p?.takeIf { it.isPlaying }?.pause() }
    override fun seek(at: Long) { p?.seekTo(at, MediaPlayer.SEEK_CLOSEST) }
    override val at: Long get() = runCatching { p?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
    override val long: Long get() = runCatching { p?.duration?.toLong() ?: 0L }.getOrDefault(0L).coerceAtLeast(0)
    override fun release() { p?.release(); p = null }

    companion object {
        val LOUD: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val EAR: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}

/** Knows when the phone is held to the ear, and keeps the screen dark while it is. */
interface Ear {
    /** [heard] gets true when something is close to the screen, false when not; null stops listening. */
    fun watch(heard: ((Boolean) -> Unit)?)
    fun dark(on: Boolean)
}

class PhoneEar(c: Context) : Ear {
    private val sensors = c.getSystemService(SensorManager::class.java)
    private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val lock = c.getSystemService(PowerManager::class.java)?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "relay:voice")?.apply { setReferenceCounted(false) }
    private var listener: SensorEventListener? = null

    override fun watch(heard: ((Boolean) -> Unit)?) {
        listener?.let { sensors?.unregisterListener(it) }
        listener = null
        val s = sensor ?: return
        if (heard == null) return
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { heard(e.values[0] < minOf(5f, s.maximumRange)) }
            override fun onAccuracyChanged(x: Sensor?, accuracy: Int) = Unit
        }
        listener = l
        sensors?.registerListener(l, s, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun dark(on: Boolean) {
        val l = lock ?: return
        if (on) { if (!l.isHeld) l.acquire(30 * 60_000L) } else if (l.isHeld) l.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }
}

/** Where a recording comes from: [Recorder] on a phone. */
interface Mic {
    val millis: Long
    fun start()
    /** 0..1, asked about 20 times a second while recording. */
    fun level(): Float
    fun pause()
    fun resume()
    /** The file, its length and its loudness; null when it was too short to hold anything. */
    fun finish(): Triple<File, Long, String>?
    fun cancel()
    /** Less noise from here on, or no longer; [uncalm]: this phone's filter does not run after all. */
    fun calm(on: Boolean) {}
    val uncalm: Boolean get() = false
}

/** The parts of the phone that voice messages use. Tests put quiet ones in. */
object Rig {
    var mic: (Context) -> Mic = ::Recorder
    var sound: (Context) -> Sound = ::Speaker
    var ear: (Context) -> Ear = ::PhoneEar
    /** Whether this phone has a filter against noise. */
    var quiet: (Context) -> Boolean = { Quieter.there }
    var listen: (MediaDataSource) -> String? = Loudness::of
}

/** Plays voice messages, audio files and voice drafts. Goes on while the person moves through the app, with the screen off and outside it. */
class Voice(private val c: Context, private val scope: CoroutineScope) {
    /** [ear]: through the earpiece; [more]: another one follows by itself. */
    data class Now(val file: FileRow, val chat: String, val name: String, val playing: Boolean, val at: Long, val speed: Float, val ear: Boolean = false, val more: Boolean = false, /** How often somebody moved the place by hand. */ val jumps: Int = 0)

    /** [gone]: true once the message or its file went, deleted here or by the sender; it stops then. */
    private class Track(val file: FileRow, val chat: String, val name: String, val open: () -> MediaDataSource, val gone: kotlinx.coroutines.flow.Flow<Boolean>? = null, /** Told once, when its sound really begins. */ var heard: (suspend () -> Unit)? = null, val next: suspend (FileRow) -> Track?)

    val now = MutableStateFlow<Now?>(null)
    /** Where a message that is not playing goes on from, by file id: paused there, or dragged there before the first play. */
    val marks = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val drafts by lazy { VoiceDrafts(File(c.filesDir, "voice-drafts"), c.graph.secrets).also { d -> scope.launch { d.load() } } }

    private val prefs = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
    /** Voice messages from before the app knew who has listened are not marked as new: nobody can say whether they are. */
    val since: Long = prefs.getLong("since", -1).takeIf { it >= 0 } ?: runCatching { c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime }.getOrDefault(0L).also { prefs.edit().putLong("since", it).apply() }
    /** Kept for every message after this one, and after the app was closed. */
    var speed = prefs.getFloat("speed", 1f).takeIf { it in SPEEDS } ?: 1f
        private set
    private var track: Track? = null
    private var sound: Sound? = null
    private var ready = false
    private var wanted: Long? = null // a place asked for before the sound could go there
    private var tick: Job? = null
    private var ahead: Job? = null
    private val manager = c.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(Speaker.LOUD).setOnAudioFocusChangeListener { focusChanged(it) }.build()
    private val ear by lazy { Rig.ear(c) }
    private var near = false
    private var away: Job? = null
    private var routed = false // this app put the phone's sound on the earpiece
    private var listening = false
    private val noisy = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause() } }

    /** Plays [f], or pauses it when it plays. [next] names what follows the one that just ended, to be played on its own. */
    fun play(e: Engine, f: FileRow, chat: String, name: String, /** It belongs to a knot of a countdown, not to a message. */ loose: Boolean = false, next: suspend (FileRow) -> Triple<FileRow, String, String>? = { null }) {
        fun track(x: FileRow, ch: String, who: String): Track = Track(x, ch, who, { ChannelSource { e.media.seek(x) } },
            kotlinx.coroutines.flow.combine(e.dao.fileFlow(x.id), e.dao.messageFlow(x.message)) { f, x -> val m = x?.message; f?.path == null || !loose && (m == null || m.deleted || m.away > 0) }, if (x.kind == FileKind.VOICE && !loose) ({ e.chats.heard(x.message) }) else null) { done -> next(done)?.let { (g, h, n) -> track(g, h, n) } }
        go(track(f, chat, name))
    }

    /** Plays a voice draft before it is sent. */
    fun play(d: VoiceDraft) = go(Track(d.file, d.chat, "Voice draft", { BytesSource(d.bytes) }) { null })

    private val measured = HashSet<Long>()
    private val one = kotlinx.coroutines.sync.Mutex()
    /** Hears through a sound file that came without a measure, once and one at a time, so that its yarn is as thick as it is loud. What cannot be read stays an even yarn. */
    fun measure(e: Engine, f: FileRow) {
        if (f.kind != FileKind.AUDIO || f.wave.isNotEmpty() || f.state != FileState.READY || !measured.add(f.id)) return
        scope.launch(Dispatchers.Default) {
            val wave = one.withLock { runCatching { ChannelSource { e.media.seek(f) }.use { Rig.listen(it) } }.getOrNull() } ?: return@launch
            runCatching { e.tx { fileWave(f.id, wave) } } // on a full phone it stays an even yarn
        }
    }

    fun toggle() { if (now.value?.playing == true) pause() else resume() }

    private fun go(t: Track) {
        val n = now.value
        if (n?.file?.id == t.file.id && sound != null) { if (n.playing) pause() else resume(); return }
        if (!inCall()) begin(t)
    }

    /** During a call nothing is played over it: both would be heard at once, and the call would hold itself. */
    private fun inCall(): Boolean = c.graph.calls.busy.value.also { if (it) c.graph.words.tryEmit("End the call first. Then you can listen.") }

    /** The sound is asked for; a phone call or an alarm may not give it. */
    private fun mayPlay(): Boolean = manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
    private fun taken() { pause(); c.graph.words.tryEmit("Another app uses the sound right now, such as a phone call.") }

    private fun broken() { stop(); c.graph.words.tryEmit("This recording cannot be played. It may be damaged.") }

    private fun begin(t: Track) {
        release(true)
        track = t
        val from = marks.value[t.file.id]?.takeIf { t.file.millis <= 0 || it < t.file.millis - 250 } ?: 0L
        marks.value -= t.file.id
        val toEar = near && !headset()
        if (!toEar) { mode(false); ear.dark(false) }
        now.value = Now(t.file, t.chat, t.name, true, from, speed, toEar)
        open(t, from, toEar)
        if (track !== t) return
        listen(true)
        VoiceService.follow(c)
        ahead = scope.launch { val more = runCatching { t.next(t.file) }.getOrNull() != null; if (track === t) now.value = now.value?.copy(more = more) }
        watch?.cancel()
        watch = t.gone?.let { g -> scope.launch { g.first { it }; if (track === t) stop() } }
    }
    private var watch: Job? = null

    private fun open(t: Track, from: Long, toEar: Boolean) {
        val s = Rig.sound(c)
        sound = s; ready = false; wanted = from.takeIf { it > 0 }
        try {
            s.open(t.open(), toEar, ready = { if (sound === s) prepared(s) }, done = { if (sound === s) finished(t) }, failed = { if (sound === s) broken() })
        } catch (_: Exception) { broken() }
    }

    private fun prepared(s: Sound) {
        ready = true
        wanted?.let(s::seek); wanted = null
        // Some sound files come without their length: the player knows it now.
        now.value?.let { n -> if (n.file.millis <= 0 && s.long > 0) now.value = n.copy(file = n.file.copy(millis = s.long)) }
        if (now.value?.playing == true) { if (!mayPlay()) return taken(); s.start(speed); follow() }
    }

    private fun finished(t: Track) {
        tick?.cancel()
        now.value = now.value?.copy(playing = false, at = t.file.millis)
        scope.launch { val n = runCatching { t.next(t.file) }.getOrNull(); if (track === t) { if (n != null) begin(n) else stop() } }
    }

    /** Goes on to what follows at once, as if this one had ended. */
    fun skip() { val t = track ?: return; release(false); finished(t) }

    fun pause() {
        hushed = false // paused on purpose: it does not start again by itself
        val s = sound ?: return
        runCatching { s.pause() }
        tick?.cancel()
        now.value = now.value?.let { it.copy(playing = false, at = if (ready) s.at else it.at) }
        keep()
        manager.abandonAudioFocusRequest(focus)
        listen(false)
        if (now.value?.ear == true) { near = false; route(false) }
    }

    fun resume() {
        val s = sound ?: return
        if (inCall()) return
        now.value = now.value?.copy(playing = true)
        listen(true)
        if (ready) { if (!mayPlay()) return taken(); s.start(speed); follow() }
    }

    /** To this moment of what plays or is paused, as from the bar in Android's media controls. */
    fun to(at: Long) { val f = now.value?.file ?: return; if (f.millis > 0) seek(f, at.toFloat() / f.millis) }

    /** Moves the play position of [f] to [share] of its length, playing or not. */
    fun seek(f: FileRow, share: Float) {
        val long = f.millis.takeIf { it > 0 } ?: now.value?.file?.takeIf { it.id == f.id }?.millis ?: 0
        if (long <= 0) return // nobody knows yet how long it is: better no jump than one to the beginning
        val at = (long * share.coerceIn(0f, 1f)).toLong()
        val s = sound
        if (now.value?.file?.id == f.id && s != null) {
            if (ready) s.seek(at) else wanted = at
            now.value = now.value?.let { it.copy(at = at, jumps = it.jumps + 1) }
        } else marks.value = if (at <= 0) marks.value - f.id else marks.value + (f.id to at)
    }

    fun faster() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
        prefs.edit().putFloat("speed", speed).apply()
        val n = now.value
        if (n?.playing == true && ready) sound?.start(speed)
        now.value = n?.copy(speed = speed)
    }

    fun stop() {
        watch?.cancel(); watch = null
        release(true)
        track = null
        now.value = null
        listen(false)
        near = false
        mode(false)
        ear.dark(false)
    }

    /** Stops [file] if it is the one that plays, as when a draft is sent or thrown away. */
    fun stop(file: FileRow) { if (now.value?.file?.id == file.id) stop(); marks.value -= file.id }

    private fun follow() {
        track?.let { t -> t.heard?.let { told -> t.heard = null; c.graph.scope.launch { runCatching { told() } } } }
        tick?.cancel()
        tick = scope.launch { while (isActive) { val s = sound; if (s != null && ready) now.value = now.value?.copy(at = s.at); delay(80) } }
    }

    private fun keep() {
        val n = now.value ?: return
        val s = sound ?: return
        if (!ready) return
        val at = s.at
        if (at > 0 && (n.file.millis <= 0 || at < n.file.millis - 250)) marks.value += n.file.id to at
    }

    private fun release(mark: Boolean) {
        if (mark) keep()
        tick?.cancel(); ahead?.cancel()
        sound?.release(); sound = null; ready = false; wanted = null
        manager.abandonAudioFocusRequest(focus)
    }

    /** A call or another app took the sound: the phone's sound settings are theirs now. */
    private fun lost() { routed = false; near = false; ear.dark(false); pause() }

    /** A notification sound or a short spoken direction takes the sound for a moment: the message goes on after it. */
    private var hushed = false
    private fun focusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit // Android lowers it by itself
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { val s = sound ?: return; if (now.value?.playing != true) return; hushed = true; runCatching { s.pause() }; tick?.cancel(); now.value = now.value?.copy(playing = false, at = if (ready) s.at else now.value?.at ?: 0) }
            AudioManager.AUDIOFOCUS_GAIN -> if (hushed) { hushed = false; resume() }
            else -> { hushed = false; if (change < 0) lost() }
        }
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) {
            // Only the system sends this; the pulled-out headphones must stop the sound before it reaches the loudspeaker.
            ContextCompat.registerReceiver(c, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
            ear.watch { close -> heard(close) }
        } else {
            runCatching { c.unregisterReceiver(noisy) }
            ear.watch(null)
            away?.cancel(); away = null
        }
    }

    private fun heard(close: Boolean) {
        if (close) { away?.cancel(); away = null; if (!near) { near = true; route(true) } }
        else if (near && away == null) away = scope.launch { delay(1_000); away = null; near = false; route(false) }
    }

    /** Held to the ear: the earpiece, and the screen dark. Away from it: the speaker again. Goes on from the same place. */
    private fun route(toEar: Boolean) {
        val t = track ?: return
        val n = now.value ?: return
        if (toEar && headset()) return
        if (n.ear == toEar) return
        val at = if (ready) sound?.at ?: n.at else n.at
        release(false)
        if (toEar) { mode(true); ear.dark(true) } else { mode(false); ear.dark(false) }
        now.value = n.copy(ear = toEar, at = at)
        open(t, at, toEar)
    }

    private fun mode(earpiece: Boolean) {
        runCatching {
            if (earpiece) {
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
                if (Build.VERSION.SDK_INT >= 31) manager.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }?.let { manager.setCommunicationDevice(it) } else speakerOff()
                routed = true
            } else if (routed) {
                routed = false
                if (Build.VERSION.SDK_INT >= 31) manager.clearCommunicationDevice()
                manager.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    @Suppress("DEPRECATION") private fun speakerOff() { manager.isSpeakerphoneOn = false }

    private fun headset() = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADSETS }

    companion object {
        val SPEEDS = listOf(1f, 1.5f, 2f)
        private val HEADSETS = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* BLE headset, Android 12 */)
    }
}

/** A voice message that was recorded and not sent yet. */
class VoiceDraft(val chat: String, val millis: Long, val wave: String, val mime: String, val bytes: ByteArray) {
    val file: FileRow get() = FileRow(id = -1L - (chat.hashCode().toLong() and 0xFFFFFFFFL), message = "", kind = FileKind.VOICE, mime = mime, size = bytes.size.toLong(), millis = millis, wave = wave, key = "", state = FileState.READY)
}

/** The voice drafts of all chats, sealed with this phone's key: nothing readable stays on the storage. */
class VoiceDrafts(private val dir: File, private val secrets: Secrets) {
    @Serializable private class Head(val chat: String, val millis: Long, val wave: String, val mime: String)

    /** The chats that have one. */
    val chats = MutableStateFlow<Set<String>>(emptySet())

    private fun name(chat: String) = java.security.MessageDigest.getInstance("SHA-256").digest(chat.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    private fun head(chat: String) = File(dir, name(chat) + ".head")
    private fun body(chat: String) = File(dir, name(chat) + ".voice")
    private fun read(f: File) = json.decodeFromString(Head.serializer(), secrets.open(f.readBytes()).decodeToString())

    suspend fun load() = io { chats.value = dir.listFiles { f -> f.name.endsWith(".head") }.orEmpty().mapNotNull { f -> runCatching { read(f).chat }.getOrNull() }.toSet() }

    suspend fun get(chat: String): VoiceDraft? = io {
        val h = head(chat); val b = body(chat)
        if (!h.exists() || !b.exists()) return@io null
        try { val x = read(h); VoiceDraft(x.chat, x.millis, x.wave, x.mime, secrets.open(b.readBytes())) }
        catch (_: Exception) { h.delete(); b.delete(); chats.value -= chat; null } // sealed with a key this phone no longer has
    }

    suspend fun put(d: VoiceDraft) = io {
        dir.mkdirs()
        write(body(d.chat), secrets.seal(d.bytes))
        write(head(d.chat), secrets.seal(json.encodeToString(Head.serializer(), Head(d.chat, d.millis, d.wave, d.mime)).encodeToByteArray()))
        chats.value += d.chat
    }

    suspend fun drop(chat: String) = io { head(chat).delete(); body(chat).delete(); chats.value -= chat }

    private fun write(f: File, b: ByteArray) { val t = File(f.path + ".new"); t.writeBytes(b); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) } }
    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}

/** Records a voice message with Opus, 24 kbit/s, and remembers how loud it was. */
class Recorder(private val c: Context) : Mic {
    private val file = File.createTempFile("voice", ".ogg", c.cacheDir)
    private val loud = ArrayList<Int>()
    private var since = 0L
    private var before = 0L
    private var r: MediaRecorder? = null
    override val millis get() = before + if (since > 0) SystemClock.elapsedRealtime() - since else 0
    val paused get() = since == 0L
    private val quieter = Quieter()
    override fun calm(on: Boolean) = quieter.want(on)
    override val uncalm get() = quieter.refused
    private fun session() = if (Build.VERSION.SDK_INT >= 29) runCatching { r?.activeRecordingConfiguration?.clientAudioSessionId }.getOrNull() else null

    override fun start() {
        val m = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else @Suppress("DEPRECATION") MediaRecorder()
        r = m
        m.setAudioSource(MediaRecorder.AudioSource.MIC)
        if (Build.VERSION.SDK_INT >= 29) { m.setOutputFormat(MediaRecorder.OutputFormat.OGG); m.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS) } else { m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC) }
        m.setAudioEncodingBitRate(24_000)
        m.setAudioSamplingRate(48_000)
        m.setAudioChannels(1)
        m.setOutputFile(file.path)
        m.prepare()
        m.start()
        since = SystemClock.elapsedRealtime()
    }

    override fun level(): Float { if (paused) return 0f; quieter.look(::session); val a = runCatching { r?.maxAmplitude ?: 0 }.getOrDefault(0); loud += a; return kotlin.math.sqrt(a / 32767f) }
    override fun pause() { r?.pause(); before = millis; since = 0 }
    override fun resume() { r?.resume(); since = SystemClock.elapsedRealtime() }

    override fun finish(): Triple<File, Long, String>? {
        val t = millis
        quieter.release()
        val ok = runCatching { r?.stop() }.isSuccess
        r?.release(); r = null; since = 0
        // A phone that filled up meanwhile cannot end the file, yet what was said until then is in it (this format needs no end).
        val whole = ok || Build.VERSION.SDK_INT >= 29 && file.length() > 2_000
        if (!whole || t < SHORTEST) { file.delete(); return null }
        return Triple(file, t, wave(loud))
    }
    override fun cancel() { quieter.release(); runCatching { r?.stop() }; r?.release(); r = null; since = 0; file.delete() }

    companion object {
        /** A recording that was cut off with the app: nobody can send it any more, and it must not lie there readable. One that runs now is younger. */
        fun sweep(c: Context, now: Long = System.currentTimeMillis()) { c.cacheDir.listFiles { f -> f.name.startsWith("voice") && f.name.endsWith(".ogg") && f.lastModified() < now - 5_000 }?.forEach { it.delete() } }
        /** What is shorter was a slip of the finger. */
        const val SHORTEST = 700L
        /** Two and a half measures for each second, within these bounds: a short word is not a flat line, a long talk still fits into its message. */
        private val BARS = 24..110
        /** What a recording of this format is called. */
        val MIME get() = if (Build.VERSION.SDK_INT >= 29) "audio/ogg" else "audio/mp4"
        fun wave(loud: List<Int>): String {
            if (loud.isEmpty()) return ""
            val top = loud.max().coerceAtLeast(1)
            val n = (loud.size / 8).coerceIn(BARS)
            return ByteArray(n) { i -> val a = i * loud.size / n; val b = maxOf(a + 1, (i + 1) * loud.size / n); (loud.subList(a, minOf(b, loud.size)).max() * 100 / top).toByte() }.b64()
        }
        fun bars(wave: String): List<Float> = runCatching { wave.unb64().map { it / 100f } }.getOrDefault(emptyList())
    }
}
