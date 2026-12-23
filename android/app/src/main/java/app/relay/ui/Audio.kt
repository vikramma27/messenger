package app.relay.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.b64
import app.relay.core.unb64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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

/** Plays voice messages and audio files. Goes on while the person moves through the app. */
class Voice(private val c: Context, private val scope: CoroutineScope) {
    data class Now(val file: FileRow, val chat: String, val name: String, val playing: Boolean, val at: Long, val speed: Float)

    val now = MutableStateFlow<Now?>(null)
    private var player: MediaPlayer? = null
    private var tick: Job? = null
    private var after: (suspend () -> Triple<FileRow, String, String>?)? = null
    private val places = HashMap<Long, Int>()
    private val manager = c.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(LOOKS).setOnAudioFocusChangeListener { if (it < 0) pause() }.build()

    /** [next] names the voice message that follows, to be played on its own. */
    fun play(e: Engine, f: FileRow, chat: String, name: String, next: suspend () -> Triple<FileRow, String, String>? = { null }) {
        val n = now.value
        if (n?.file?.id == f.id && player != null) { if (n.playing) pause() else resume(); return }
        stop()
        after = next
        val speed = n?.speed ?: 1f
        val p = MediaPlayer()
        player = p
        now.value = Now(f, chat, name, true, 0, speed)
        try {
            p.setAudioAttributes(LOOKS)
            p.setDataSource(ChannelSource { e.media.seek(f) })
            p.setOnPreparedListener { places[f.id]?.let(p::seekTo); manager.requestAudioFocus(focus); p.playbackParams = PlaybackParams().setSpeed(speed); p.start(); follow() }
            p.setOnCompletionListener { places.remove(f.id); stop(); scope.launch { next()?.let { play(e, it.first, it.second, it.third, next) } } }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepareAsync()
        } catch (_: java.io.IOException) { stop() }
    }

    private fun follow() {
        tick?.cancel()
        tick = scope.launch { while (true) { player?.let { p -> now.value = now.value?.copy(at = p.currentPosition.toLong()) }; delay(80) } }
    }

    fun pause() { player?.takeIf { it.isPlaying }?.pause(); tick?.cancel(); now.value = now.value?.copy(playing = false); keep(); manager.abandonAudioFocusRequest(focus) }
    private fun resume() { manager.requestAudioFocus(focus); player?.start(); now.value = now.value?.copy(playing = true); follow() }
    fun seek(share: Float) { val p = player ?: return; p.seekTo((p.duration * share).toInt()); now.value = now.value?.copy(at = (p.duration * share).toLong()) }
    fun faster() {
        val s = when (now.value?.speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        val playing = now.value?.playing == true
        player?.let { runCatching { it.playbackParams = PlaybackParams().setSpeed(s) }; if (!playing) it.pause() }
        now.value = now.value?.copy(speed = s)
    }
    private fun keep() { val n = now.value ?: return; player?.let { places[n.file.id] = it.currentPosition } }
    fun stop() { if (now.value?.playing == true) keep(); tick?.cancel(); player?.release(); player = null; now.value = null; manager.abandonAudioFocusRequest(focus) }

    companion object { private val LOOKS = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
}

/** Records a voice message with Opus, 24 kbit/s, and remembers how loud it was. */
class Recorder(private val c: Context) {
    private val file = File.createTempFile("voice", ".ogg", c.cacheDir)
    private val loud = ArrayList<Int>()
    private var since = 0L
    private var before = 0L
    private var r: MediaRecorder? = null
    val millis get() = before + if (since > 0) SystemClock.elapsedRealtime() - since else 0
    val paused get() = since == 0L

    fun start() {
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

    /** 0..1, asked about 20 times a second while recording. */
    fun level(): Float { if (paused) return 0f; val a = runCatching { r?.maxAmplitude ?: 0 }.getOrDefault(0); loud += a; return kotlin.math.sqrt(a / 32767f) }
    fun pause() { r?.pause(); before = millis; since = 0 }
    fun resume() { r?.resume(); since = SystemClock.elapsedRealtime() }

    /** Null when it was too short to hold anything. */
    fun finish(): Triple<File, Long, String>? {
        val t = millis
        val ok = runCatching { r?.stop() }.isSuccess
        r?.release(); r = null; since = 0
        if (!ok || t < 700) { file.delete(); return null }
        return Triple(file, t, wave(loud))
    }
    fun cancel() { runCatching { r?.stop() }; r?.release(); r = null; since = 0; file.delete() }

    companion object {
        const val BARS = 30
        fun wave(loud: List<Int>): String {
            if (loud.isEmpty()) return ""
            val top = loud.max().coerceAtLeast(1)
            return ByteArray(BARS) { i -> val a = i * loud.size / BARS; val b = maxOf(a + 1, (i + 1) * loud.size / BARS); (loud.subList(a, minOf(b, loud.size)).max() * 100 / top).toByte() }.b64()
        }
        fun bars(wave: String): List<Float> = runCatching { wave.unb64().map { it / 100f } }.getOrDefault(emptyList()).ifEmpty { List(BARS) { 0.3f } }
    }
}
