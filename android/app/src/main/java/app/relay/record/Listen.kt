package app.relay.record

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import app.relay.Graph
import app.relay.core.Recording
import app.relay.ui.DevicePlayback
import app.relay.ui.Playback
import app.relay.work.ReelService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.channels.SeekableByteChannel

/** Who was how loud at every quarter of a second of a recording, for the thread, the faces and for leaving silence out. */
class Loud(val people: List<Who>, private val of: List<ByteArray>, val slots: Int) {
    constructor(x: Reel) : this(x.meta!!.people, x.pieces.maxOfOrNull { it.slot + (it.loud.firstOrNull()?.second?.size ?: 0) } ?: 0, x)
    private constructor(p: List<Who>, n: Int, x: Reel) : this(p, List(p.size) { i -> ByteArray(n).also { to -> x.pieces.forEach { a -> a.loud.firstOrNull { it.first == i }?.second?.copyInto(to, a.slot) } } }, n)

    fun at(who: Int, slot: Int): Int = if (slot in 0 until slots) of.getOrNull(who)?.get(slot)?.toInt() ?: 0 else 0
    /** The loudest of all in this slot, or -1 when nobody spoke. */
    fun leads(slot: Int): Int { var best = -1; var most = SPOKEN - 1; for (i in of.indices) { val v = at(i, slot); if (v > most) { most = v; best = i } }; return best }
    /** Where somebody speaks again after [ms]: only when it is silent for longer than a breath, and a moment before the word begins. Null: go on as it is. */
    fun afterSilence(ms: Long): Long? {
        var s = (ms / SLOT).toInt(); val from = s
        while (s < slots && leads(s) < 0) s++
        return if (s - from < 5) null else if (s >= slots) slots.toLong() * SLOT else (s - 1L) * SLOT
    }

    companion object {
        const val SLOT = 250L
        /** About 42 dB under the loudest: a quiet voice, louder than a quiet room. */
        const val SPOKEN = 38
    }
}

/** Plays one recording; goes on while the person moves through the app, with the screen off and outside it. For the main thread. */
class Listen(private val graph: Graph, private val player: (Context, () -> SeekableByteChannel) -> Playback = { c, open -> DevicePlayback(open, awake = c) }) {
    class Open(val r: Recording, val play: Playback, val loud: Loud, /** Parts of the file were changed or are damaged; they stay silent. */ val damaged: () -> Boolean)

    val now = MutableStateFlow<Open?>(null)
    /** Silence is left out, for this and all later recordings while the app runs. */
    var brisk by mutableStateOf(false)
    private var watch: Job? = null
    /** Counts what was asked for: reading a long recording takes a moment, and meanwhile the person may have gone on to another. */
    private var turn = 0
    private val c get() = graph.app
    private val manager by lazy { c.getSystemService(AudioManager::class.java) }
    private var holding = false
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { x -> val p = now.value?.play ?: return@setOnAudioFocusChangeListener; when (x) {
                AudioManager.AUDIOFOCUS_LOSS -> { p.hushed = false; p.pause() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { p.hushed = p.playing; p.pause() }
                AudioManager.AUDIOFOCUS_GAIN -> { if (p.hushed) p.play(); p.hushed = false }
            } }.build()
    }
    private val noisy = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) now.value?.play?.pause() } }

    /** Opens [r] where it was left. What cannot be opened is said in the words that come back, else null. */
    suspend fun open(r: Recording): String? {
        if (now.value?.r?.id == r.id) return null
        close(); val mine = ++turn
        val reel = try { withContext(Dispatchers.IO) { graph.tape.open(r) } } catch (_: IOException) { graph.tape.gone(r); return "The file is no longer in its folder. It was moved or deleted outside the app." } catch (_: Exception) { return "The file cannot be read at the moment." }
            ?: return "This file cannot be opened. It was changed or is damaged."
        val loud = try { withContext(Dispatchers.Default) { Loud(reel) } } finally { reel.close() }
        if (mine != turn) return null // the one asked for last counts; a player for this one would stay for ever, with nobody to stop it
        val all = java.util.concurrent.CopyOnWriteArrayList<Reel>()
        val p = player(c) { Mp4((graph.tape.open(r) ?: throw IOException("closed")).also { all += it }) } // whoever reads, the player or the small pictures, has a file of its own
        val o = Open(r, p, loud) { all.any { it.damaged > 0 } }
        now.value = o
        if (r.heard in 3_000..(r.millis - 3_000)) p.seek(r.heard)
        watch = graph.scope.launch {
            launch { graph.calls.busy.collect { if (it) p.pause() } } // nothing is played over a call
            launch { snapshotFlow { p.playing }.collect { on -> if (on) begun() else rested(o) } }
            var n = 0
            while (isActive) {
                delay(100)
                if (!p.playing) continue
                if (brisk) loud.afterSilence(p.at)?.let { if (it > p.at + 600) p.seek(minOf(it, p.length)) }
                if (++n % 50 == 0) keep(o)
            }
        }
        return null
    }

    private fun begun() {
        if (graph.calls.busy.value) { now.value?.play?.pause(); graph.words.tryEmit("End the call first. Then you can listen."); return }
        graph.voice.stop()
        if (!holding) { holding = true; manager.requestAudioFocus(focus); ContextCompat.registerReceiver(c, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED) }
        ReelService.follow(c)
    }
    private fun rested(o: Open) { keep(o); if (!o.play.hushed) loose() }
    private fun loose() { if (holding) { holding = false; manager.abandonAudioFocusRequest(focus); runCatching { c.unregisterReceiver(noisy) } } }

    /** Remembers the place. Heard to the end, it begins at the beginning again. */
    private fun keep(o: Open) { val at = if (o.play.ended || o.play.at < 3_000) 0 else o.play.at; if (o.play.ready) graph.scope.launch { runCatching { graph.engine.tx { recording(o.r.id)?.let { if (it.heard != at) put(it.copy(heard = at)) } } } } }

    fun close() { val o = now.value ?: return; watch?.cancel(); watch = null; keep(o); loose(); now.value = null; o.play.release() }
    /** The recording is deleted: whatever plays it stops first. */
    fun stop(id: String) { if (now.value?.r?.id == id) close() }
}
