package app.relay

import app.relay.calls.Call
import app.relay.calls.Calls
import app.relay.calls.Route
import app.relay.calls.Studio
import app.relay.calls.Wire
import app.relay.core.CallRow
import app.relay.core.Ice
import app.relay.core.Turn
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Connects fake wires the way WebRTC would: an offer, its answer, and at least one route on both sides. */
object Air {
    val wires = ConcurrentHashMap<String, FakeWire>()
    private val next = AtomicInteger()
    fun name() = "w${next.incrementAndGet()}"
    /** No packets get through. */
    @Volatile var down = false
    /** How long a connection thinks before it says how it is, and whether it is thinking now. */
    @Volatile var slow = 0L
    @Volatile var asked = false
}

class FakeWire(private val on: Wire.Events, private val closes: () -> Unit = {}) : Wire {
    /** Closing goes wrong, as when the phone has no room left. */
    @Volatile var breaks = false
    val id = Air.name()
    var peer: FakeWire? = null
    var routes = 0
    var open = false
    var closed = false
    /** What the connection says about itself. */
    @Volatile var weak = false
    /** Whether their picture stutters here. */
    @Volatile var poor: Boolean? = null
    var restarts = 0
    /** How the way to the other phone is; the next look takes it. */
    @Volatile var reach: app.relay.calls.Reach? = null
    /** The step the picture was set to, and whether the relay for voices was added. */
    @Volatile var step = 0
    @Volatile var relayed = false
    /** Whether the way goes over the small relay, and whether pictures are allowed at all; [filmed]: they were, while the way was that one. */
    @Volatile var small: Boolean? = null
    @Volatile var films = true
    @Volatile var filmed = false
    /** What the calls asked this connection to send at most: (people, less data). */
    var shared: Pair<Int, Boolean>? = null

    /** The threads from which this connection was asked for anything. */
    val by: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private fun touched() { by += Thread.currentThread().name }
    /** Everything WebRTC tells while a connection holds, on the thread of whoever calls this. */
    fun tells() { on.ice(Ice("0", 0, "another route of $id")); on.up(); on.picture("another picture"); on.turned(); on.sided(); on.loud(0.5f); gets(ByteArray(20)); sound(ByteArray(960)) }

    init { Air.wires[id] = this }

    private fun go() {
        val p = peer ?: return
        if (Air.down && !relayed && !p.relayed || routes == 0 || p.routes == 0 || p.peer !== this || open) return
        open = true; on.up(); on.picture("picture of ${p.id}")
        p.go()
    }

    override suspend fun offer(restart: Boolean): String { touched(); if (restart) { restarts++; open = false }; on.ice(Ice("0", 0, "route of $id")); return "offer $id" }
    override suspend fun answer(offer: String): String { peer = Air.wires[offer.removePrefix("offer ")]; open = false; on.ice(Ice("0", 0, "route of $id")); return "answer $id" }
    override suspend fun accept(answer: String) { peer = Air.wires[answer.removePrefix("answer ")]; go() }
    override fun add(x: Ice) { touched(); got += x.sdp; routes++; go() }
    /** The addresses the other phone told, in their order. */
    val got = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** One more address is found at which this phone can be reached. */
    fun finds(what: String) = on.ice(Ice("0", 0, what))
    /** It never says how it is, like a connection whose answer is lost while it closes. */
    @Volatile var silent = false
    override suspend fun health(): Wire.Health { touched(); if (silent) kotlinx.coroutines.awaitCancellation(); if (Air.slow > 0) { Air.asked = true; kotlinx.coroutines.delay(Air.slow); Air.asked = false }; if (open && small == true && films) filmed = true; return Wire.Health(0.3f, weak, reach, small, passed, poor) }
    override fun share(people: Int, thrift: Boolean) { touched(); shared = people to thrift }
    /** The size the other phone said it shows this one at; -1 until it says. */
    var fitted = -1
    override fun fit(px: Int) { fitted = px }
    override fun step(n: Int) { touched(); step = n }
    override fun relay(t: Turn) { relayed = true; small = true }
    override fun films(on: Boolean) { touched(); films = on }
    /** The port of the passage at which the other one is reached, whether sound goes that way, and what was sent straight. */
    @Volatile var way: java.net.InetSocketAddress? = null
    @Volatile var passed: Boolean? = false
    val aside = java.util.concurrent.CopyOnWriteArrayList<Int>()
    override val beside get() = open
    override fun side(packet: java.nio.ByteBuffer): Boolean { aside += packet.remaining(); return open }
    override fun way(at: java.net.InetSocketAddress?) { touched(); way = at }
    /** The other phone sends a packet beside sound and pictures. */
    fun gets(packet: ByteArray) = on.side(java.nio.ByteBuffer.wrap(packet))
    override fun close() { touched(); closes(); if (breaks) error("it does not close"); closed = true; Air.wires.remove(id) }

    fun cut() { open = false; on.lost() }

    /** The other person is heard: 16-bit samples as WebRTC brings them. */
    fun sound(x: ByteArray, rate: Int = 48_000) = on.sound(java.nio.ByteBuffer.wrap(x), x.size, rate, 1)
}

class FakeStudio : Studio {
    val wires = ArrayList<FakeWire>()
    var mic = false
    var sound = false
    var camera = false
    var openTimes = 0
    var closed = false
    var hasCamera = true
    var thrift = false
    var sharing = false
    /** The camera or the screen is held open, also while its picture goes nowhere; only turning it off or closing gives it back. */
    var lens = false
    override var many = false
    /** The phone needs a while until it is ready for a call; null: it is at once. */
    @Volatile var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun open() { openTimes++; closed = false; gate?.await() }
    /** What the microphone and the camera were asked for, in its order. */
    val asks = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** What still went out in the moment a line was closed: whoever hangs up is silent and dark before that. */
    val stillOut = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun wire(turn: Turn?, relayOnly: Boolean, on: Wire.Events) = FakeWire(on) { if (mic) stillOut += "voice"; if (camera || sharing) stillOut += "picture" }.also { wires += it }
    override fun mic(on: Boolean) { mic = on; asks += if (on) "mic on" else "mic off" }
    override fun sound(on: Boolean) { sound = on }
    /** How strongly the others are heard. */
    @Volatile var part = 1f
    override fun loud(part: Float) { this.part = part }
    override fun camera(on: Boolean, front: Boolean): Boolean { if (on) asks += "camera"; camera = on && hasCamera; lens = camera; return hasCamera || !on }
    /** As Android's own "stop sharing" in its bar does it. */
    var stopShare: () -> Unit = {}
    override fun screen(grant: Any?, stopped: () -> Unit): Boolean { sharing = grant != null; if (sharing) asks += "screen"; if (sharing) camera = false; lens = sharing; stopShare = { sharing = false; stopped() }; return true }
    override fun thrift(on: Boolean) { thrift = on }
    override val self: Any? = "me"
    override var lost: () -> Unit = {}
    override var unheard: (Boolean) -> Unit = {}
    override var silent: () -> Unit = {}
    override var own: (Float) -> Unit = {}
    override var tap: (ByteArray, Int, Int) -> Unit = { _, _, _ -> }
    override fun cut() { mic = false; camera = false; sharing = false }
    override fun close() { closed = true; mic = false; camera = false; sharing = false; lens = false }
}

class FakeOutside : Calls.Outside {
    /** What the service answers when a call asks for a relay (true: for the small one); null: the service of the tests is asked. */
    @Volatile var relays: ((Boolean) -> Turn)? = null
    val asked = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
    /** The service takes its time with that answer. */
    @Volatile var slowly: (suspend () -> Unit)? = null
    /** Takes the signals of the calls instead of the service: for calls with people who are only pretended. */
    /** The part that passes on between two others, when a test looks at it; and whether this phone's battery has enough for that. */
    @Volatile var passage: ((app.relay.calls.Passage.Host) -> app.relay.calls.Passage)? = null
    @Volatile var strong = true
    override fun strong(): Boolean = strong
    override fun passage(me: String, host: app.relay.calls.Passage.Host): app.relay.calls.Passage? = passage?.invoke(host)
    @Volatile var post: (suspend (List<String>, app.relay.core.CallSignal) -> Unit)? = null
    override val route = Route()
    val log = ArrayList<String>()
    override var sim = false
    override var taken = false
    @Volatile var hot = false
    override fun hot(): Boolean = hot
    override var hidden = false
    override fun incoming(c: Call) { log += if (c.soft) "incoming softly" else "incoming" }
    override fun joined(c: Call) { log += "joined" }
    override fun waiting(c: Call?) { log += if (c == null) "waiting over" else "waiting" }
    override fun resume(c: Call, done: () -> Unit) { log += "resume"; done() }
    override fun outgoing(c: Call) { log += "outgoing" }
    override fun answered(c: Call) { log += "answered" }
    /** What each end screen said. */
    val notes = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** What the notification of the running call would say each time it was told of a change. */
    val said = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun told(c: Call) { said += if (c.held) "held" else if (c.rests) "waits" else if (c.answeredAt > 0) "clock" else "-" }
    override fun ended(c: Call, end: Int) { log += "ended"; notes += c.note }
    override fun missed(row: CallRow, title: String) { log += "missed" }
    /** The asks to a table as the notification would show them: the room, or null when it went. */
    val asks = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun asked(c: Call, t: app.relay.calls.TableAsk?) { asks += t?.room ?: "-" }
}

/** The folder of the recordings is a folder of this computer. */
class RecordShelf(val dir: java.io.File) : app.relay.record.Shelf {
    @Volatile var room = Long.MAX_VALUE
    override var lasting = true
    override fun make(name: String): app.relay.record.Shelf.Spot { dir.mkdirs(); val f = java.io.File(dir, name); return app.relay.record.Shelf.Spot(f.path, name, FileDisk(f)) }
    override fun open(uri: String, write: Boolean): app.relay.record.Disk { val f = java.io.File(uri); if (!f.exists()) throw java.io.FileNotFoundException(uri); return FileDisk(f) }
    override fun delete(uri: String) = java.io.File(uri).delete()
    override fun free() = room
    override fun list(folder: String) = (if (folder.isEmpty()) dir else java.io.File(folder)).listFiles().orEmpty().filter { it.name.endsWith(app.relay.record.SEALED) }.map { it.path to it.name }
}

open class FileDisk(val file: java.io.File) : app.relay.record.Disk {
    private val f = java.io.RandomAccessFile(file, "rw")
    override val isOpen get() = f.channel.isOpen
    override fun read(b: java.nio.ByteBuffer, at: Long) = f.channel.read(b, at)
    override fun write(b: java.nio.ByteBuffer, at: Long) = f.channel.write(b, at)
    override fun size() = f.channel.size()
    override fun truncate(n: Long) { f.channel.truncate(n) }
    override fun sync() = f.channel.force(true)
    override fun close() = f.close()
}

/** Instead of AAC: every block becomes its loudness and one sample, so that a test can hear what was recorded. */
class PlainCoder : app.relay.record.SoundCoder {
    override val track = app.relay.record.Track(0, "audio/mp4a-latm", listOf("EYg="))
    override fun put(pcm: ShortArray, out: (ByteArray) -> Unit) = out(java.nio.ByteBuffer.allocate(4).putShort(kotlin.math.sqrt(pcm.sumOf { it.toDouble() * it } / pcm.size).toInt().toShort()).putShort(pcm[0]).array())
    override fun end(out: (ByteArray) -> Unit) = Unit
}

/** Instead of the encoder: remembers who is shown, and writes a picture when the test says so. */
class FakeFilm(private val w: app.relay.record.ReelWriter, private val time: () -> Long, val rests: () -> Boolean, val failed: () -> Unit) : app.relay.record.Film {
    @Volatile var shown = emptyList<app.relay.record.Shown>()
    @Volatile var stopped = false
    fun draw() { w.track(app.relay.record.Track(1, app.relay.record.Mp4.AVC, listOf("Z0IAHw==", "aM48gA=="), 720, 1280)); w.look(time() / 1_000_000, true, ByteArray(40)) }
    override fun show(all: List<app.relay.record.Shown>) { shown = all }
    override fun stop() { stopped = true }
}

/** Plays a recording as far as a test needs it: it knows its length and goes where it is told. */
class ReelPlayback(open: () -> java.nio.channels.SeekableByteChannel) : app.relay.ui.Playback() {
    val seeks = ArrayList<Long>()
    @Volatile var released = false
    init { open().use { x -> check(x.size() > 0) }; ready = true; aspect = 9f / 16; length = 0 }
    fun long(ms: Long) { length = ms }
    fun to(ms: Long) { at = ms }
    override fun play() { playing = true; ended = false }
    override fun pause() { playing = false }
    override fun seek(to: Long) { at = to; seeks += to }
    override fun speed(x: Float) { speed = x }
    override fun loop(on: Boolean) { loop = on }
    override fun mute(on: Boolean) { muted = on }
    override fun surface(s: android.view.Surface?) = Unit
    override fun release() { released = true; playing = false }
}
