package app.relay

import android.content.Context
import android.media.MediaDataSource
import app.relay.ui.Ear
import app.relay.ui.Mic
import app.relay.ui.Recorder
import app.relay.ui.Rig
import app.relay.ui.Sound
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** A player without a loudspeaker: it is ready at once and ends when the test says so. */
class FakeSound : Sound {
    var ear = false; var playing = false; var released = false
    var position = 0L
    val speeds = ArrayList<Float>()
    lateinit var source: MediaDataSource
    private var done: () -> Unit = {}
    private var failed: () -> Unit = {}
    override val long get() = length
    /** What was playing when it was opened, as the test reads it. */
    var what: Any? = null

    override fun open(source: MediaDataSource, ear: Boolean, ready: () -> Unit, done: () -> Unit, failed: () -> Unit) {
        this.source = source; this.ear = ear; this.done = done; this.failed = failed
        what = seen()
        all += this
        ready() // a phone is ready a moment later; the order of the calls is the same
    }
    override fun start(speed: Float) { playing = true; speeds += speed }
    override fun pause() { playing = false }
    override fun seek(at: Long) { position = at }
    override val at get() = position
    override fun release() { released = true; playing = false }
    /** The end of the sound. */
    fun end() { playing = false; done() }
    /** The player finds nothing it can play in it. */
    fun fail() { playing = false; failed() }

    companion object {
        val all = CopyOnWriteArrayList<FakeSound>()
        var seen: () -> Any? = { null }
        /** How long the player says a sound is; 0: it does not know. */
        var length = 0L
    }
}

/** A proximity sensor moved by the test. */
class FakeEar : Ear {
    var heard: ((Boolean) -> Unit)? = null
    var dark = false
    override fun watch(heard: ((Boolean) -> Unit)?) { this.heard = heard }
    override fun dark(on: Boolean) { dark = on }
}

/** A microphone that hears a steady voice and gives a small file. */
class FakeMic(private val c: Context) : Mic {
    private var since = 0L
    private var before = 0L
    override val millis get() = before + if (since > 0) (System.nanoTime() - since) / 1_000_000 else 0
    override fun start() { since = System.nanoTime(); all += this }
    override fun level() = 0.6f
    override fun pause() { before = millis; since = 0 }
    override fun resume() { since = System.nanoTime() }
    override fun finish(): Triple<File, Long, String> {
        val t = maxOf(millis, 2_500)
        since = 0
        val f = File.createTempFile("voice", ".ogg", c.cacheDir).apply { writeBytes(ByteArray(4_000) { (it % 97).toByte() }) }
        return Triple(f, t, Recorder.wave(listOf(10, 60, 90, 40, 70, 20)))
    }
    override fun cancel() { since = 0 }
    /** What the filter against noise was asked for, in its order; [uncalm]: it does not start. */
    val calms = CopyOnWriteArrayList<Boolean>()
    override fun calm(on: Boolean) { calms += on }
    override val uncalm get() = refuses && calms.lastOrNull() == true

    companion object { val all = CopyOnWriteArrayList<FakeMic>(); @Volatile var refuses = false }
}

/** Puts the quiet parts in before anything plays or records. */
fun quietRig(): FakeEar {
    val ear = FakeEar()
    FakeSound.all.clear(); FakeSound.length = 0; FakeMic.all.clear()
    Rig.sound = { FakeSound() }
    Rig.mic = { FakeMic(it) }
    Rig.ear = { ear }
    Rig.quiet = { false }; FakeMic.refuses = false
    Rig.listen = { null }
    return ear
}

/** Waits for [ok], letting the app's main thread run between the looks: its coroutines and broadcasts wait for that. */
fun Rule.idleUntil(ms: Long = 1_000, ok: () -> Boolean) = waitUntil(ms) { waitForIdle(); ok() }
