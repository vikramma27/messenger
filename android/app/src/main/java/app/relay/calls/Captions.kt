package app.relay.calls

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.relay.Graph
import app.relay.ai.Received
import app.relay.ai.Tongue
import app.relay.ai.Tongues
import app.relay.ai.follow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

/*
 * Captions in a call between two: what the OTHER person says stands on this phone as words. The sound is what arrived from them, never the microphone of
 * this phone, and it is understood here alone. Before the first word is understood the other phone has said that it shows a sign for it; an older app
 * cannot, and then there are no captions. Nothing about the call itself changes: what is sent stays as it was. The words live in the memory of the
 * running call, a few sentences at most, and go with it.
 */

/** The captions of one call, as the page shows them. */
@Stable
class Written {
    enum class Step { OFF, /** The other phone was told and has not answered yet. */ ASKS, ON }
    var step by mutableStateOf(Step.OFF)
        internal set
    var tongue by mutableStateOf<Tongue?>(null)
        internal set
    /** The last sentences, the newest at the end, and the one that is being said. */
    val lines = mutableStateListOf<String>()
    var open by mutableStateOf("")
        internal set
    /** The sheet about them is open. */
    var sheet by mutableStateOf(false)
    val text get() = (lines + open).filter(String::isNotEmpty).joinToString(" ")
    internal fun clear() { lines.clear(); open = "" }
}

/** Somebody in the call has what this person says written down on their phone. */
val Call.readBy: List<Seat> get() = others.filter { it.reads.isNotEmpty() }

/** What understands the voice; tests put a quiet one in. */
interface CaptionEars {
    val can: Boolean
    fun has(t: Tongue): Boolean
    /** Until [sound] is closed. False: it could not begin. */
    suspend fun follow(t: Tongue, sound: Tongues.Sound, heard: suspend (String, Boolean) -> Unit): Boolean
}

/** How the phone is: a sentence when it has not enough left for captions. */
fun exhausted(c: Context, begins: Boolean): String? {
    if (runCatching { c.getSystemService(PowerManager::class.java).isPowerSaveMode }.getOrDefault(false)) return "this phone saves its battery."
    val b = c.getSystemService(BatteryManager::class.java)
    val left = runCatching { if (b.isCharging) 100 else b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrDefault(100)
    if (left in 0..LOW) return "the battery is low." // a phone that does not know says a number below 0
    val m = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    return if (m.lowMemory || begins && m.totalMem > 0 && m.availMem < ROOM) "this phone has too little memory left." else null
}
private const val LOW = 15
private const val ROOM = 400_000_000L

class Captions(private val graph: Graph, private val ears: CaptionEars = PhoneEars(graph), private val tired: (Boolean) -> String? = { exhausted(graph.app, it) }) {
    private class Run(val call: Call, val seat: Seat, val device: Int, val token: String) { val sound = Received(); var work: Job? = null; var said = 0L; var looked = 0L; var since = 0L; var before = 0L }
    private val scope: CoroutineScope get() = graph.scope
    /** Read by the thread of the sound: null means nobody's voice is looked at. */
    @Volatile private var run: Run? = null
    @Volatile private var listens = false
    private var count = 0
    /** The call in which the other phone was told anything, so that a new connection repeats what is true now. */
    private var toldIn = ""

    val can get() = ears.can
    fun has(t: Tongue) = ears.has(t)

    /** Why there can be none in [c] now; null when there can. */
    fun why(c: Call): String? {
        val s = c.others.singleOrNull()
        return when {
            c.expected != 1 || s == null -> "Captions work in a call between two. With more people nobody could tell whose words they are."
            c.waits -> "The call is on hold. Captions can start when it goes on."
            c.stage != Stage.ON || s.place != Place.ON -> "Captions can start as soon as you hear each other."
            s.can < SHOWS -> "${c.name} has an older version of the app, which cannot show that captions are on. Nobody is written down without knowing it, so they stay off until ${c.name} has the new version."
            else -> tired(true)?.let { "Captions stay off: $it" }
        }
    }

    /** Tells the other phone, and begins when that has said that it shows it. Returns what to say when it cannot. */
    fun start(c: Call, t: Tongue): String? {
        if (c.captions.step != Written.Step.OFF) return null
        why(c)?.let { return it }
        if (!can || !has(t)) return "The language is not on this phone yet."
        val s = c.others.single(); val r = Run(c, s, s.device, "${t.code} ${++count}")
        run?.let { stop(it.call) }
        run = r; toldIn = c.id
        c.captions.clear(); c.captions.tongue = t; c.captions.step = Written.Step.ASKS
        graph.calls.tells(c, s, "captions", r.token) { run === r }
        r.work = scope.launch {
            delay(ANSWER)
            if (run === r && c.captions.step == Written.Step.ASKS) stop(c, "The phone of ${c.name} did not say that it shows the captions. So they stay off.")
        }
        return null
    }

    /** Their phone shows the sign: from here on, and not before, their voice is understood. */
    fun seen(c: Call, s: Seat, token: String) {
        val r = run ?: return
        if (r.call !== c || r.seat !== s || r.token != token || c.captions.step != Written.Step.ASKS) return
        c.captions.step = Written.Step.ON
        r.work?.cancel(); r.said = SystemClock.elapsedRealtime(); listens = true
        r.work = scope.launch {
            val ok = try {
                ears.follow(c.captions.tongue!!, r.sound) { words, over ->
                    if (run !== r) return@follow
                    r.said = SystemClock.elapsedRealtime()
                    if (over) { c.captions.lines += words; while (c.captions.lines.size > KEEP) c.captions.lines.removeAt(0); c.captions.open = "" } else c.captions.open = words
                }
            } catch (x: CancellationException) { throw x } catch (_: Exception) { false } catch (_: OutOfMemoryError) { false }
            if (run === r) stop(c, if (ok) "Captions have stopped." else "Captions could not start: the language file does not open. Remove it and get it again.")
        }
    }

    /** By the thread that brings their sound. */
    fun other(c: Call, s: Seat, x: ByteBuffer, n: Int, rate: Int, channels: Int) { if (!listens) return; val r = run ?: return; if (r.call === c && r.seat === s) r.sound.put(x, n, rate, channels) }

    /** The call has changed, or some time has gone by. */
    fun look(c: Call) {
        val r = run?.takeIf { it.call === c } ?: return
        val t = SystemClock.elapsedRealtime()
        // Only what was lost lately counts: small gaps of a long call would add up and end the captions of a phone that keeps up well.
        if (t - r.since > LATELY || r.sound.lost < r.before) { r.since = t; r.before = r.sound.lost }
        val why = when {
            c.stage == Stage.OVER -> return end(c)
            c.waits -> "the call is on hold. Turn them on again when it goes on."
            c.expected != 1 || r.seat.place == Place.GONE -> "they only work in a call between two."
            r.seat.device != r.device -> "${c.name} came back with another phone."
            r.sound.lost - r.before > BEHIND -> "this phone does not keep up."
            t - r.looked >= EVERY -> { r.looked = t; tired(false) }
            else -> null
        }
        if (why != null) return stop(c, "Captions have stopped: $why")
        if (c.captions.step == Written.Step.ON && t - r.said > STAYS) c.captions.clear() // read long ago
    }

    /** Ends them; the call goes on. [note]: why, when it was not the person who did it. */
    fun stop(c: Call, note: String = "") {
        val r = run?.takeIf { it.call === c } ?: return
        shut(r)
        graph.calls.tells(c, r.seat, "captions", "") { run?.call !== c }
        if (note.isNotEmpty() && c.stage != Stage.OVER) { c.note = note; scope.launch { delay(READ); if (c.note == note) c.note = "" } }
    }

    /** The call is over: nothing of it stays. */
    fun end(c: Call) { run?.takeIf { it.call === c }?.let(::shut); c.captions.clear(); c.captions.sheet = false; c.seats.forEach { it.reads = "" } }

    private fun shut(r: Run) { listens = false; run = null; r.sound.close(); r.work?.cancel(); r.call.captions.let { it.step = Written.Step.OFF; it.clear() } }

    /** The connection stands anew: a word that was lost with the old one is said again. */
    fun again(c: Call, s: Seat) {
        if (toldIn != c.id) return
        val r = run?.takeIf { it.call === c && it.seat === s }
        graph.calls.tells(c, s, "captions", r?.token.orEmpty()) { run === r }
    }

    companion object {
        /** An app that says at least this of itself ([app.relay.core.CallSignal.can]) shows the sign. */
        const val SHOWS = 2
        /** So long the other phone has to say that it shows it. */
        const val ANSWER = 10_000L
        /** So many sentences are held at a time, and so long they stand after the last word. */
        private const val KEEP = 3
        const val STAYS = 12_000L
        private const val EVERY = 5_000L
        private const val LATELY = 60_000L
        private const val READ = 12_000L
        /** Eight seconds of speech, within a minute, that nobody understood in time. */
        private const val BEHIND = 8L * Tongues.RATE
    }
}

private class PhoneEars(private val graph: Graph) : CaptionEars {
    override val can get() = graph.tongues.can
    override fun has(t: Tongue) = graph.tongues.has(t)
    override suspend fun follow(t: Tongue, sound: Tongues.Sound, heard: suspend (String, Boolean) -> Unit) = graph.tongues.follow(t, sound, heard = heard)
}
