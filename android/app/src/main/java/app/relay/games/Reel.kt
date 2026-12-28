package app.relay.games

import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.ui.Tap
import app.relay.ui.Ui
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import app.relay.core.Room as Table
import app.relay.core.mono

// The reel: every answer of the service is one act, and the acts are played one after the other.
// A board draws [Reel.act] and reads [Reel.ms] only while drawing, so that a moving piece repeats
// the drawing and nothing else. When nothing moves, ms is REST and nothing is drawn again.

/** A sound or a touch at a moment of an act. */
class Beat(val at: Long, @RawRes val sound: Int, val rate: Float = 1f, val loud: Float = 0.8f, val tap: Tap? = null)

/** How long the events of a table take on screen, and where their sounds fall. */
class Script(val length: Long, val beats: List<Beat> = emptyList())

private val NONE = Script(0)

/** The script of each game that plays through the reel; the others animate on their own. */
fun scriptOf(t: Table): Script = when (t.kind) {
    "ludo" -> homewardScript(t)
    "vannam" -> shadesScript(t)
    "beads" -> beadfallScript(t)
    "carrom" -> rosewoodScript(t)
    "pairs" -> twofoldScript(t)
    "boxes" -> hemlineScript(t)
    else -> NONE
}

const val REST = Long.MAX_VALUE

/** Somebody else's move stays on screen at least this long, so that it can be seen and understood. */
const val OTHERS = 850L
/** The turn passing from one seat to the next: a light travels, a soft sound. */
const val HANDOVER = 650L
/**
 * However many moves come in a row (computers, extra turns, coming back), the table has shown them all at most this long after
 * the last one came: it plays faster when it is behind. The service gives a turn's time only after this (its CLOCK_ALLOWANCE_MS,
 * 250 ms more for the way): change both together.
 */
const val SHOWN_MAX = 2000L

/** How fast the table plays: never slower than real time, at most four times, so that what waits is shown by [due]. */
class Pacer {
    private var due = -1L
    /** News came at [now] (frame ms) while [left] ms of acts were still to be shown. [most]: a game whose service waits longer than usual for one act says how long. */
    fun arrive(now: Long, left: Long, most: Long = SHOWN_MAX) { due = now + minOf(maxOf(SHOWN_MAX, most), left) }
    fun speed(now: Long, left: Long): Float = when {
        due < 0 || left <= 0 -> 1f
        due <= now -> 4f
        else -> (left.toFloat() / (due - now)).coerceIn(1f, 4f)
    }
}

/** One pace for every game: the act's own script, at least [OTHERS] for another's move, then the handover. */
fun paced(t: Table, before: Table?): Paced {
    val s = scriptOf(t)
    if (s.length <= 0L) return Paced(s, -1L, -1, -1)
    val others = t.events.orEmpty().any { it.seat >= 0 && it.seat != t.you }
    val body = if (others) maxOf(s.length, OTHERS) else s.length
    val from = before?.game?.let { if (it.str("phase") == "over") -1 else it.int("turn", -1) } ?: -1
    val to = t.game?.let { if (it.str("phase") == "over") -1 else it.int("turn", -1) } ?: -1
    if (to < 0 || to == from && t.events.orEmpty().none { it.seat >= 0 && it.seat != to }) return Paced(Script(body, s.beats), -1L, -1, -1)
    val mover = t.events.orEmpty().lastOrNull { it.seat >= 0 }?.seat ?: from
    return Paced(Script(body + HANDOVER, s.beats + Beat(body, app.relay.R.raw.pluck, if (to == t.you) 1.5f else 1.2f, 0.35f, if (to == t.you) Tap.PICK else null)), body, to, if (mover >= 0) mover else from)
}

/** A paced act: its script, and when and to whom the turn is handed over (-1: it is not), and from whom: the light walks from [handFrom] to [handTo]. */
class Paced(val script: Script, val handAt: Long, val handTo: Int, val handFrom: Int)

/** So long before the end of the common opening a game begins to lay itself out under the cloth. */
private fun leadOf(kind: String) = when (kind) { "vannam" -> 1900L; "boxes" -> 1300L; else -> 0L }

@Stable
class Reel internal constructor(first: Table, still: Boolean) {
    /** The table whose events are on screen now. */
    var act by mutableStateOf(first)
        private set
    /** The act before it: where things stood when it began. */
    var before by mutableStateOf<Table?>(null)
        private set
    /** Milliseconds into the act, or [REST]. Read it in a drawing only. */
    var ms by mutableLongStateOf(if (still || scriptOf(first).length == 0L) REST else 0L)
        private set
    /** The pace of the act on screen: its sounds and the handover of the turn. */
    var pace by mutableStateOf(paced(first, null))
        private set
    /** True while an act plays: for what the page decides once per act, never per frame. */
    var playing by mutableStateOf(ms != REST)
        private set
    /** Changes when an act starts or is skipped: sounds follow it. */
    var take by mutableIntStateOf(0)
        private set
    val id: String get() = act.id

    private var newest = first
    private var seen = first.rev
    private val queue = ArrayDeque<Table>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val pacer = Pacer()
    @Volatile private var news = false // something came since the pacer last heard
    internal var away = false
    private var calm = still

    /** The newest table: behind it the board may still be playing older acts. */
    val latest: Table get() = newest
    /** The board is showing the newest table. */
    val current: Boolean get() = act.rev == newest.rev

    internal fun feed(t: Table, still: Boolean) {
        if (t.id != newest.id) { queue.clear(); seen = t.rev; newest = t; before = null; act = t; rest(); return }
        if (t.rev <= seen) { // the same table again, with fresher seats or time
            newest = t
            if (act.rev == t.rev) act = t
            return
        }
        // Back after a while, or too many answers at once: the present at once.
        // Reduced motion still waits as long, so there is the same time to read.
        calm = still
        val jump = away || t.rev > seen + 3 || scriptOf(t).length == 0L
        seen = t.rev; newest = t; away = false
        if (jump) { queue.clear(); before = act; act = t; pace = paced(t, before); rest(); return }
        queue.addLast(t)
        while (queue.size > 3) queue.removeFirst()
        news = true
        wake.trySend(Unit)
    }

    private fun waiting(from: Table): Long {
        var b = from
        var sum = 0L
        for (q in queue.toList()) { sum += paced(q, b).script.length; b = q }
        return sum
    }

    /** A tap: everything that waits is shown as it is now. */
    fun skip() {
        if (!playing && queue.isEmpty()) return
        queue.clear()
        if (act.rev != newest.rev) { before = act; act = newest; pace = paced(newest, before) }
        rest()
    }

    private fun rest() { ms = REST; if (playing) playing = false; take++ }

    internal suspend fun run() {
        if (ms != REST) play(act)
        while (true) {
            wake.receive()
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                before = act; act = next
                play(next)
            }
        }
    }

    private suspend fun play(t: Table) {
        pace = paced(t, before)
        val length = pace.script.length
        if (length <= 0) { rest(); return }
        // Everybody watches the opening together: what the board shows at its start is done soon after the cloth parts, not long before it.
        val from = t.starts - leadOf(t.kind)
        while (from > mono() && queue.isEmpty() && act.rev == t.rev) delay(minOf(100L, from - mono()).coerceAtLeast(1L))
        if (act.rev != t.rev) return // the newest is on the screen already
        if (queue.isNotEmpty() && t.starts > mono()) { rest(); return } // it was broken off: the table waits again
        playing = true; take++
        val mine = take
        if (calm) { // no movement: the end of the act stands for as long as it would have played
            // Waited on the frame clock like any animation (a plain delay would not move under a test clock);
            // ms stays REST, so nothing is drawn again while it waits.
            ms = REST
            val from = withFrameMillis { it }
            while (take == mine && withFrameMillis { it } - from < length) Unit
            if (take == mine) rest()
            return
        }
        ms = 0
        var last = withFrameMillis { it }
        var done = 0f
        var behind = waiting(t) // the acts waiting behind this one, measured again only when news comes
        while (take == mine) {
            val now = withFrameMillis { it }
            if (take != mine) return // skipped while this waited for the frame: the end is on the screen already and must stay there
            if (news) behind = waiting(t)
            // what is still to be shown: the rest of this act and those waiting behind it
            val left = (length - done).toLong() + behind
            if (news) { news = false; pacer.arrive(now, left, if (newest.kind == "carrom" || newest.kind == "vannam") paced(newest, t).script.length else 0L) }
            done += (now - last) * pacer.speed(now, left)
            last = now
            ms = done.toLong().coerceAtLeast(0L)
            if (ms >= length) break
        }
        if (take == mine) rest()
    }
}

/** The reel the page keeps for its table; boards outside a page make their own. */
val LocalReel = compositionLocalOf<Reel?> { null }

@Composable
fun rememberReel(t: Table): Reel {
    val still = Ui.still
    val reel = remember(t.id) { Reel(t, still) }
    SideEffect { reel.feed(t, still) }
    LaunchedEffect(reel) { reel.run() }
    val life = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life, reel) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) reel.away = true }
        life.addObserver(watch)
        onDispose { life.removeObserver(watch) }
    }
    return reel
}

@Composable
fun reelFor(t: Table): Reel = LocalReel.current?.takeIf { it.id == t.id } ?: rememberReel(t)

// ---- small helpers for keyframes

/** 0 before [a], 1 after [b], straight between. */
fun span(ms: Long, a: Long, b: Long): Float = if (ms <= a) 0f else if (ms >= b) 1f else (ms - a).toFloat() / (b - a)
fun out3(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
fun inOut(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2
/** Overshoots a little and settles, like the app's tie spring. */
fun settle(x: Float): Float { if (x >= 1f) return 1f; val c = 1.7f; val y = x - 1; return 1 + (c + 1) * y * y * y + c * y * y }
fun mix(a: Float, b: Float, x: Float) = lerp(a, b, x)
