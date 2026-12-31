package app.relay.worlds

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.relay.Graph
import app.relay.ui.Attach
import app.relay.ui.Rig
import app.relay.ui.Sound
import app.relay.ui.Speaker
import app.relay.ui.Taken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** The parts of the phone the shapes use. Tests put quiet ones in. */
internal object ShapeRig {
    var reader: (() -> MediaDataSource, ShapeScore, () -> Unit) -> AutoCloseable = { open, score, broken -> ShapeReader(open, score, broken) }
    var mic: () -> ShapeLive? = { ShapeMic.open() }
    var sound: (() -> MediaDataSource, Long, Long, () -> Boolean) -> ShapePcm = { open, from, millis, alive -> soundOf(open, from, millis, alive) }
    var presses: (Float, Float) -> List<() -> ShapePress> = { w, h -> ShapesFilm.presses(w, h) }
    /** The one on the screen, for a test that moves it by hand. */
    var last: ShapeShow? = null
}

/** Where the sound comes from. [open] is null for the microphone. */
internal class ShapeFrom(val name: String, val millis: Long = 0, val wave: String = "", val open: (() -> MediaDataSource)? = null)

/** One showing: plays or listens, moves the world, and makes the film. Everything by the main thread, except what it hands to others. */
internal class ShapeShow(private val graph: Graph, private val c: Context, private val scope: CoroutineScope, val from: ShapeFrom, look: Int, dyes: IntArray, calm: Boolean) {
    val live get() = from.open == null
    var playing by mutableStateOf(false); private set
    /** The place in the sound, in milliseconds. */
    var at by mutableLongStateOf(0L); private set
    var long by mutableLongStateOf(from.millis); private set
    var look by mutableIntStateOf(look); private set
    var dyes by mutableStateOf(dyes)
    var calm by mutableStateOf(calm); private set
    /** Changes with every picture: whoever draws reads it. */
    var tick by mutableIntStateOf(0); private set
    /** Nothing sounds, nothing moves: no picture has to be made. */
    var awake by mutableStateOf(true); private set
    /** This sound cannot be shown, and why. */
    var fault by mutableStateOf<String?>(null); private set
    /** How many seconds of a video there are; -1 while none is taken. */
    var taken by mutableIntStateOf(-1); private set
    /** How much of the film is made, from 0 to 1; below 0 while none is. */
    var making by mutableFloatStateOf(-1f); private set
    var made by mutableStateOf<File?>(null); private set
    /** This phone can make no film: the last moment as a picture is offered. */
    var refused by mutableStateOf(false); private set

    var world: ShapeWorld? = null; private set
    private val score = ShapeScoreBox(); private val moment = ByteArray(ShapeInput.SIZE)
    private var sound: Sound? = null; private var ready = false; private var ahead: AutoCloseable? = null; private var mic: ShapeLive? = null
    private var place = 0.0; private var stood = 0L; private var moves = false; private var owed = 0f; private var idle = 0f; private var step = -1L
    private var down = false; private var fx = 0.5f; private var fy = 0.5f
    private var take: ShapeTake? = null; private var takeFrom = 0L; private var job: Job? = null
    @Volatile private var tape: Tape? = null

    /** The sound of the microphone while a video is taken, in memory only. */
    private class Tape(val rate: Int) { val data = ShortArray(rate * ShapeTake.LONGEST); @Volatile var n = 0; fun add(x: ShortArray, k: Int) { val m = minOf(k, data.size - n); System.arraycopy(x, 0, data, n, m); n += m } }
    /** Each opening has a score of its own: what an old thread still brings goes nowhere. */
    private class ShapeScoreBox { var now = ShapeScore() }

    private val audio = c.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(if (live) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE else AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(Speaker.LOUD)
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause() }.build()
    private var listens = false
    private val noisy = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && !live) pause() } }

    private fun say(x: String) { graph.words.tryEmit(x) }

    // ---- the picture

    /** The place for the picture is so large. A video that is just being taken ends when its shape changes. */
    fun size(w: Int, h: Int) {
        if (w < 2 || h < 2) return
        val k = minOf(w, h).toFloat(); val x = (w / k).coerceAtMost(3f); val y = (h / k).coerceAtMost(3f); val old = world
        if (old != null && abs(old.w - x) < 0.001f && abs(old.h - y) < 0.001f && old.calm == calm) return
        if (taken >= 0) finish()
        world = ShapeWorld(x, y, calm); wake(); tick++
    }
    fun choose(l: Int) { look = l; wake() }
    fun calm(on: Boolean) { if (on == calm) return; calm = on; world?.let { world = ShapeWorld(it.w, it.h, on) }; wake(); tick++ }
    /** The finger, from 0 to 1 across the picture. */
    fun touch(on: Boolean, x: Float, y: Float) { down = on; fx = x; fy = y; wake() }
    private fun wake() { idle = 0f; awake = true }

    /** [seconds] have gone by. */
    fun frame(seconds: Float) {
        val w = world ?: return
        if (making >= 0f) return
        owed += seconds.coerceIn(0f, 0.1f); follow()
        while (owed >= ShapeWorld.DT) {
            owed -= ShapeWorld.DT
            hear(); ShapeInput.write(moment, look, down, fx, fy); w.step(moment)
            take?.let { if (taken >= 0) { it.add(moment); taken = it.steps / ShapeTone.STEPS; if (it.full) { finish(); return } } }
        }
        val quiet = !playing && !down && w.turn >= 1f && w.force < 0.01f && w.level.all { it < 0.004f }
        idle = if (quiet) idle + seconds else 0f; if (idle > 1.5f) awake = false
        tick++
    }

    private fun hear() {
        if (!playing || !live && !ready) return moment.fill(0, 0, ShapeTone.SIZE)
        if (live) {
            val new = score.now.newest; if (new - step > 8) step = new - 3
            if (step < new) score.now.get(++step, moment) else moment[ShapeTone.BEAT] = 0 // the same moment once more, but not the same beat
        } else { score.now.get((place * ShapeTone.STEPS / 1000).toLong(), moment); if (moves) place += 1000.0 / ShapeTone.STEPS }
    }

    /** Keeps the picture with the sound: the player tells its place only now and then. */
    private fun follow() {
        val s = sound ?: return
        if (!playing || !ready || live) return
        val now = s.at
        if (!moves) { if (now == stood) return; moves = true; place = now.toDouble() } // it takes a moment until something is heard
        else { val off = now - place; if (abs(off) > 200) place = now.toDouble() else place += off * 0.06 }
        at = place.toLong()
    }

    // ---- the sound

    fun toggle() { if (playing) pause() else play() }

    fun play() {
        if (playing || making >= 0f || fault != null) return
        if (graph.calls.busy.value) return say("End the call first. Then sounds can be shown.")
        graph.voice.stop()
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) return say("Another app uses the sound right now, such as a phone call.")
        if (live) { if (!open()) { audio.abandonAudioFocusRequest(focus); return say("The microphone is in use by another app.") }; playing = true }
        else {
            playing = true; hook(true)
            if (sound == null) load() else if (ready) begin()
        }
        wake()
    }

    private fun open(): Boolean {
        val m = ShapeRig.mic() ?: return false; val s = ShapeScore(); score.now = s; s.begin(0); step = -1; mic = m
        val hearing = ShapeHearing(m.rate) { s.add(it) }; var one = FloatArray(0)
        m.start({ x, n -> if (one.size < n) one = FloatArray(n); oneVoice(x, n, 1, one); hearing.take(one, n); tape?.add(x, n) }) { scope.launch { if (mic === m) { pause(); say("Another app took the microphone.") } } }
        return true
    }

    private fun load() {
        val open = from.open!!; val s = Rig.sound(c); sound = s; ready = false
        val mine = ShapeScore(); score.now = mine; mine.get(ShapeTone.stepOf(place.toLong()), ByteArray(ShapeTone.SIZE))
        ahead = ShapeRig.reader(open, mine) { scope.launch { if (score.now === mine && sound != null) broken() } }
        try {
            s.open(open(), false, ready = { if (sound === s) { ready = true; if (s.long > 0) long = s.long; if (place > 0) s.seek(place.toLong()); if (playing) begin() } },
                done = { if (sound === s) over() }, failed = { if (sound === s) broken() })
        } catch (_: Exception) { broken() }
    }
    private fun begin() { stood = sound!!.at; moves = false; sound!!.start(1f) }
    private fun over() { pause(); place = 0.0; at = 0; sound?.seek(0) }
    private fun broken() { rest(); fault = "This phone cannot read this sound. It may be damaged, or of a kind that Android does not know." }

    /** Stops the sound. A video that is being taken is ready then. */
    fun pause() {
        val was = playing; playing = false
        if (live) { mic?.close(); mic = null } else if (was && ready) runCatching { sound?.pause() }
        if (was) audio.abandonAudioFocusRequest(focus); hook(false)
        if (taken >= 0) finish()
    }

    fun seek(share: Float) {
        if (live || taken >= 0 || long <= 0) return
        place = long * share.coerceIn(0f, 1f).toDouble(); at = place.toLong()
        if (ready) sound?.seek(at)
        wake()
    }

    /** The page is left or put away, or a call comes: everything is given back. The place in the sound stays. */
    fun rest() {
        val lost = taken >= 0 || making >= 0f
        taken = -1; take = null; tape = null; job?.cancel(); job = null; making = -1f
        pause(); ahead?.close(); ahead = null; score.now.close(); sound?.release(); sound = null; ready = false; down = false
        if (lost) say("The video was not finished.")
    }
    /** For good. What was made and not passed on goes too. */
    fun close() { rest(); drop() }

    private fun hook(on: Boolean) {
        if (on == listens) return
        listens = on
        if (on) ContextCompat.registerReceiver(c, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED) else runCatching { c.unregisterReceiver(noisy) }
    }

    // ---- the film

    /** From now on, for up to 30 seconds. */
    fun film() {
        val w = world ?: return
        if (taken >= 0 || making >= 0f) return
        if (!playing) play()
        if (!playing) return
        drop(); takeFrom = place.toLong(); mic?.let { tape = Tape(it.rate) }; take = ShapeTake(w, dyes); taken = 0
    }

    fun finish() {
        if (taken < 0) return
        val t = take; taken = -1; val heard = tape; tape = null
        if (playing) pause()
        if (t == null || t.steps < ShapeTone.STEPS) { take = null; return say("That was too short for a video.") }
        make(t, heard)
    }

    private fun make(t: ShapeTake, heard: Tape?) {
        making = 0f
        val mine = scope.launch {
            val to = Taken.fresh(c, video = true, vault = false); val me = coroutineContext[Job]
            try {
                withContext(Dispatchers.IO) { Attach.room(c, 24L shl 20) }
                val pcm = withContext(Dispatchers.IO) { if (heard != null) fits(ShapePcm(heard.rate, 1, heard.data.copyOf(minOf(heard.n.toLong(), t.millis * heard.rate / 1000).toInt()))) else ShapeRig.sound(from.open!!, takeFrom, t.millis) { isActive } }
                val w = t.again(); ShapesFilm.make(t, pcm, to, ShapeRig.presses(w.w, w.h)) { share -> scope.launch { if (job === me) making = share } }
                made = to; take = null
            } catch (x: CancellationException) { to.delete(); throw x }
            catch (_: NoPress) { refused = true }
            catch (x: Exception) { to.delete(); take = null; say(Attach.words(x) ?: "The video could not be made from this sound.") }
        }
        job = mine
        mine.invokeOnCompletion { scope.launch { if (job === mine) { job = null; making = -1f; wake() } } }
    }

    fun cancel() { job?.cancel(); job = null; making = -1f; take = null; wake() }

    /** The last moment as a picture instead of a film, or neither. */
    fun instead(picture: Boolean) {
        refused = false; val t = take; take = null
        if (picture && t != null) scope.launch { val to = Taken.fresh(c, video = false, vault = false); try { ShapesFilm.still(t, to); made = to } catch (x: CancellationException) { throw x } catch (_: Exception) { say("The picture could not be made.") } }
    }

    /** It belongs to somebody else from here on. */
    fun give(): File? = made.also { made = null }
    fun drop() { made?.delete(); made = null }
}
