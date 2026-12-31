package app.relay.core

import java.nio.channels.SeekableByteChannel
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What makes the sound of a listening room. */
interface ListenVoice {
    fun open(source: () -> SeekableByteChannel)
    val ready: Boolean
    val failed: Boolean
    val ended: Boolean
    /** What is heard right now. */
    val at: Long
    fun start()
    fun pause()
    fun seek(to: Long)
    /** Without changing how high it sounds. */
    fun speed(x: Float)
    fun release()
}

/**
 * Keeps one phone's sound where it should be. A little beside it: a little faster or slower, which nobody hears. Far beside it: a jump, which
 * is measured, so that the next one lands better.
 */
class ListenKeeper {
    sealed interface Deed { data class Speed(val x: Float) : Deed; /** To the right place and [ahead] on, for the time the jump itself takes. */ data class Jump(val ahead: Long) : Deed }
    private val last = ArrayDeque<Long>()
    private var speed = 1f
    private var cost = 100L
    private var rests = 0L
    private var row = 0
    private var landed = false
    /** How far ahead (or behind) the sound was lately, in the middle; null: not measured since it began or jumped. */
    val off: Long? get() = if (last.size < 3) null else last.sorted()[last.size / 2]

    /** It begins, or goes somewhere on purpose: a moment passes before it can be measured. */
    fun begun(now: Long) { last.clear(); speed = 1f; rests = now + SETTLE; landed = false; row = 0 }

    /** [off]: the sound's place less the right one. */
    fun look(off: Long, now: Long): Deed? {
        if (now < rests) return null
        last.addLast(off); while (last.size > 9) last.removeFirst()
        if (last.size < 3) return null
        val mid = last.takeLast(3).sorted()[1]
        if (landed) { landed = false; cost = (cost - mid / 2).coerceIn(0, 1_500) }
        if (abs(mid) > FAR) {
            last.clear(); speed = 1f; landed = true; row++
            rests = now + SETTLE * (1L shl (row - 1).coerceAtMost(4)) // a phone that cannot keep up jumps less and less often
            return Deed.Jump(cost)
        }
        if (abs(mid) < CLOSE) row = 0
        val want = if (abs(mid) < (if (speed == 1f) CLOSE else DONE)) 1f else 1f - (mid / 6_000f).coerceIn(-MOST, MOST)
        if (abs(want - speed) < 0.003f && want != 1f || want == speed) return null
        speed = want; return Deed.Speed(want)
    }

    companion object {
        /** From here on a jump is less of a disturbance than minutes of catching up. */
        const val FAR = 350L
        const val CLOSE = 25L
        const val DONE = 8L
        const val MOST = 0.04f
        private const val SETTLE = 900L
    }
}

/**
 * Follows the room of [chat] with one player: gets the file, opens it, begins at the common moment, and keeps to it. For one thread; [step] is called again
 * after the milliseconds it gives back.
 */
class ListenFollow(private val e: Engine, private val chat: String, private val scope: CoroutineScope, private val player: () -> ListenVoice) {
    private val keeper = ListenKeeper()
    private var key = ""
    private var voice: ListenVoice? = null
    private var running = false
    private var from: ListenState? = null
    private var getting: Job? = null
    private var asked = 0L
    private var told = false
    var file: FileRow? = null
        private set
    var ear = ListenEar.QUIET
        private set
    val off: Long? get() = if (running) keeper.off else null
    /** The player that is open now. */
    val open: ListenVoice? get() = voice

    fun step(b: ListenBook): Long {
        val now = e.listens.clock(); val s = e.listens.view(chat, b, now)
        if (s.track != key) { close(); key = s.track }
        ahead(b, s, now)
        val v = voice ?: return get(b, now).let { 100L }
        if (v.failed) { ear = ListenEar.BROKEN; if (running) { running = false; v.pause() }; return 500 }
        if (!v.ready) { ear = ListenEar.COMING; return 50 }
        val long = b.track(key)?.millis ?: 0; val want = s.placeAt(now, long)
        if (!s.playing || now < s.since) {
            if (running) { running = false; v.pause(); v.speed(1f) }
            ear = ListenEar.QUIET
            if (from != s) { from = s; if (abs(v.at - want) > 5) v.seek(want) } // it waits at the right place already, so that it can begin at once
            return if (s.playing) (s.since - now).coerceIn(1, 100) else 100
        }
        ear = ListenEar.PLAYS
        if (v.ended) { if (running && long <= 0 && !told) { told = true; val k = key; scope.launch { runCatching { e.listens.ended(chat, k) } } }; if (want >= v.at) return 100 }
        if (!running || from?.at != s.at || abs(s.since - (from?.since ?: 0)) > AGAIN) { // the last: the same song once more
            // Somebody has moved the place, or it begins; whoever comes in the middle goes there first.
            if (abs(v.at - want) > 40) v.seek(want)
            from = s; told = false; keeper.begun(now); v.speed(1f); if (!running) { running = true; v.start() }
            return 100
        }
        when (val d = keeper.look(v.at - want, now)) {
            is ListenKeeper.Deed.Speed -> v.speed(d.x)
            is ListenKeeper.Deed.Jump -> { v.speed(1f); v.seek(if (long > 0) (want + d.ahead).coerceAtMost(long) else want + d.ahead) }
            null -> Unit
        }
        return 100
    }

    private val sought = HashMap<String, Long>()
    /** The next two songs come while this one is heard, so that the music goes on at once. */
    private fun ahead(b: ListenBook, s: ListenState, now: Long) {
        if (now - looked < 1_000 && looked > 0) return
        looked = now; var x = s
        repeat(2) {
            val t = b.next(x) ?: return; x = x.copy(track = t.key)
            if (t.key == s.track) return
            if (now - (sought[t.key] ?: -LATER) >= LATER) { sought[t.key] = now; scope.launch { val f = e.tx { files(t.guid).getOrNull(t.n) }; if (f != null && f.sounds && f.state != FileState.GONE && (f.path == null || f.state != FileState.READY)) e.scope.launch { runCatching { e.media.fetch(f.id) } } } }
        }
    }
    private var looked = 0L

    private fun get(b: ListenBook, now: Long) {
        val t = b.track(key)
        if (t == null) { ear = ListenEar.QUIET; return }
        if (getting?.isActive == true || now - asked < 1_000 && asked > 0) return
        asked = now
        getting = scope.launch {
            val (m, f) = e.tx { message(t.guid)?.takeIf { it.chat == chat } to files(t.guid).getOrNull(t.n) }
            if (key != t.key || voice != null) return@launch
            file = f
            ear = when {
                m == null || f == null && !m.deleted -> ListenEar.COMING // the message with it is still on its way
                m.deleted || m.away > 0 || f == null || !f.sounds || f.state == FileState.GONE -> ListenEar.GONE
                f.path == null || f.state != FileState.READY -> { e.scope.launch { runCatching { e.media.fetch(f.id) } }; ListenEar.COMING }
                else -> { val v = player(); voice = v; from = null; runCatching { v.open { e.media.seek(f) } }.onFailure { v.release(); voice = null; ear = ListenEar.BROKEN }; if (voice != null) ListenEar.COMING else ListenEar.BROKEN }
            }
        }
    }

    fun close() { getting?.cancel(); getting = null; voice?.release(); voice = null; running = false; from = null; file = null; asked = 0; told = false; ear = ListenEar.QUIET; key = "" }

    private companion object { const val AGAIN = 1_500L; /** A file that did not come is asked for again after this. */ const val LATER = 20_000L }
}
