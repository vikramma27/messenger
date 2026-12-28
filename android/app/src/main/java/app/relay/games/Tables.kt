package app.relay.games

import app.relay.Graph
import app.relay.core.Duel
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Kv
import app.relay.core.Online
import app.relay.core.Refused
import app.relay.core.json
import app.relay.core.mono
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import app.relay.core.Room as Table

/** A table that went away while this person sat at it. */
@Serializable data class Closed(val kind: String)

/** A fleeting signal from somebody at a table: [what] ("aim", "shake", "hold", "typing", "cheer"), one small number, when it came ([mono]). Letters on their way are [Tables.drafts]. */
data class Live(val what: String, val value: Int, val at: Long)

/** What the phone keeps of the games, so that they are there without a connection: [at] is when the service last told it. */
@Serializable private class Kept(val at: Long = 0, val rooms: List<Table> = emptyList(), val closed: Map<String, Closed> = emptyMap())

/** The tables this person sits at, as the server last told them, kept on the phone between starts. */
class Tables(private val graph: Graph) {
    private val all = MutableStateFlow<Map<String, Table>>(emptyMap())
    val rooms: StateFlow<Map<String, Table>> = all
    private val gone = MutableStateFlow<Map<String, Closed>>(emptyMap())
    /** Tables that were closed while this person sat at them, until they have seen it. */
    val closed: StateFlow<Map<String, Closed>> = gone
    private val heard = MutableStateFlow(0L)
    /** When the service last told this phone about its tables; 0 when it never has. */
    val asOf: StateFlow<Long> = heard
    private val whole = MutableStateFlow(false)
    /** True once the service has given the whole list since the app started: what is shown is up to date. */
    val fresh: StateFlow<Boolean> = whole
    private val broke = MutableStateFlow(false)
    /** The last time the list was asked for, the service did not answer (while the connection was up). */
    val failed: StateFlow<Boolean> = broke

    private fun net() = graph.engine.net()

    private val signals = MutableStateFlow<Map<String, Map<Int, Live>>>(emptyMap())
    /** Live signals by table and seat, only from the last few seconds: what the others are doing right now. Never stored. */
    val live: StateFlow<Map<String, Map<Int, Live>>> = signals
    private val moving = MutableStateFlow<Map<String, JsonObject>>(emptyMap())
    /** The own move of each table that is on its way to the service: the board shows it at once; at most one at a time. */
    val pending: StateFlow<Map<String, JsonObject>> = moving
    private val letters = MutableStateFlow<Map<String, Map<Int, Int>>>(emptyMap())
    /**
     * What the others at a table of four words are typing right now, by table and seat, as one number (see [Draft]). It is there as long as
     * they have the table open and this phone is connected; never stored.
     */
    val drafts: StateFlow<Map<String, Map<Int, Int>>> = letters
    private val told = HashMap<String, ArrayDeque<Long>>()
    private val shown = MutableStateFlow(true)
    /** The game page is in front ([on]) or the screen went off, another app came in front: the page says it at once. */
    fun shown(on: Boolean) { shown.value = on }
    /** The table that stands on this screen, drawn: not one whose page is only just being made. A game that waits for everybody waits for this too. */
    private val stands = MutableStateFlow("")
    val standing: StateFlow<String> get() = stands
    fun stands(id: String, on: Boolean) { if (on) stands.value = id else stands.compareAndSet(id, "") }

    /**
     * Tells the others at the table what this person is doing right now (see [Live]). Sent only over the open connection, only
     * while somebody else has the table open, at most four a second; anything more is dropped, nothing waits.
     */
    fun tell(id: String, what: String, value: Int = 0) { said(id, what, value) }

    /** False: the four of this second are used up. */
    private fun said(id: String, what: String, value: Int): Boolean = synchronized(told) {
        val t = all.value[id] ?: return true
        if (what != "pick" && t.here.none { it != t.you }) return true // that one is for the service, not for the others
        val now = mono()
        val q = told.getOrPut(id) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() >= 1000) q.removeFirst()
        if (q.size >= 4) return false
        q.addLast(now)
        runCatching { net().tell(id, what, value) }
        true
    }

    /** What this person types now, by table, and the work that tells it. */
    private val typed = HashMap<String, MutableStateFlow<Int>>()
    private val typing = HashMap<String, Job>()

    /**
     * The letters this person types, for the others at the table: the newest always arrives, those between may be left out. At most
     * three times a second, so that the four a second of [tell] are never used up by it, and once more when the hands rest: a sign
     * that was lost on the way would leave a wrong letter standing on the other phone.
     */
    fun draft(id: String, value: Int): Unit = synchronized(typed) {
        val now = typed.getOrPut(id) { MutableStateFlow(value) }
        now.value = value
        if (typing[id]?.isActive != true) typing[id] = graph.scope.launch {
            while (true) {
                val x = now.value
                if (!said(id, "draft", x)) { delay(BETWEEN); continue }
                delay(BETWEEN)
                if (withTimeoutOrNull(SETTLED) { now.first { it != x } } != null) continue
                said(id, "draft", x)
                now.first { it != x }
            }
        }
    }

    /** This phone has come (back) to the table: it says what is typed here, and asks the others for theirs. */
    fun askDrafts(id: String) { graph.scope.launch { resay(id); surely(id, -1) } }
    private suspend fun resay(id: String) { synchronized(typed) { typed[id] }?.let { surely(id, it.value) } }
    private suspend fun surely(id: String, value: Int) { repeat(5) { if (said(id, "draft", value)) return; delay(BETWEEN) } }

    /** This person types there no longer: the table is left, or its round is over. */
    fun noDrafts(id: String) { synchronized(typed) { typed.remove(id); typing.remove(id)?.cancel() }; letters.update { it - id } }

    fun start(e: Engine) {
        graph.scope.launch { e.events.collect { if (it is Event.Table) keep(it.room, null) else if (it is Event.Signal) heard(it) } }
        // This person is at a table while its page is in front and the app is seen; the service tells the others.
        graph.scope.launch {
            combine(e.open, graph.visible, shown, stands) { open, seen, page, stands -> if (seen && page && open == "game/$stands") stands else "" }
                .distinctUntilChanged().collect { runCatching { net().at(it) } }
        }

        graph.scope.launch {
            restore(e)
            launch { e.online.collect { now -> if (now != Online.ON) { whole.value = false; letters.value = emptyMap() } } } // what they type meanwhile is not heard
            // after every new connection: what was pushed while it was away (who is at a table, moves) is asked for again
            launch { e.connects.collect { if (it > 0) refresh() } }
            // Every change is written down at once (only the newest, when they come fast): a killed app starts with what it last knew.
            combine(all, gone, heard) { a, b, c -> Kept(c, a.values.toList(), b) }.drop(1).conflate().collect { k ->
                runCatching { e.tx { put(Kv(KEY, json.encodeToString(Kept.serializer(), k).encodeToByteArray())) } }
            }
        }
    }

    private suspend fun restore(e: Engine) {
        val k = runCatching { e.tx { kv(KEY) }?.let { json.decodeFromString(Kept.serializer(), it.decodeToString()) } }.getOrNull() ?: return
        val kept = k.rooms.associateBy { it.id }
        all.update { now -> kept + now.filterValues { r -> (kept[r.id]?.rev ?: -1) <= r.rev } } // what arrived meanwhile is newer
        gone.update { k.closed + it }
        heard.update { maxOf(it, k.at) }
    }

    /** Asks the service for the whole list again ("Try again"). */
    suspend fun refresh() {
        try {
            val asked = mono()
            take(net().rooms().rooms, asked)
            broke.value = false
            whole.value = true
        } catch (x: CancellationException) {
            throw x
        } catch (_: Exception) {
            broke.value = graph.engine.online.value == Online.ON // offline is not a failure: the next connection asks again
        }
    }

    /** When each table was last heard of on its own (a join, a move, a push), by [mono]. */
    private val keptAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** When the service last told of each table by itself, by [mono]. */
    private val pushedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** When this person left each table, by [mono]. */
    private val leftAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** What was asked before a table was left, or sent just before and comes now, is about a table that is not this person's any more. */
    private fun late(id: String, asked: Long?) = leftAt[id]?.let { (asked ?: (mono() - STRAY)) <= it } == true

    /**
     * Whether what this phone has of a table stays although an answer says otherwise. Who is at a table changes without a new
     * revision: with the same one, what the service told after the question was asked is newer than the answer that comes late.
     */
    private fun stays(old: Table?, answer: Table, asked: Long?) =
        old != null && (old.rev > answer.rev || asked != null && old.rev == answer.rev && (pushedAt[answer.id] ?: -1L) >= asked)

    /**
     * The whole list as the service gave it to a question asked at [asked]. A table heard of after the question was asked (just
     * opened, joined, or pushed while the answer was on its way) is newer than the list and stays: it is neither dropped nor
     * said to be closed.
     */
    internal fun take(told: List<Table>, asked: Long) {
        val list = told.filter { !late(it.id, asked) }
        val ids = list.mapTo(HashSet()) { it.id }
        val before = all.value
        val newer = { id: String -> (keptAt[id] ?: 0L) >= asked }
        all.update { old -> list.associate { r -> r.id to (old[r.id]?.takeIf { stays(it, r, asked) } ?: r) } + old.filterKeys { it !in ids && newer(it) } }
        // A game that was on and is not any more: it was closed while this phone did not listen. Say so once.
        gone.update { m -> m + before.values.filter { it.id !in ids && !newer(it.id) && it.status == "playing" && it.you >= 0 }.associate { it.id to Closed(it.kind) } }
        heard.value = System.currentTimeMillis()
    }

    private fun heard(x: Event.Signal) {
        if (all.value[x.room]?.you == x.seat) return
        if (x.what == "draft") {
            if (x.value < 0) graph.scope.launch { resay(x.room) } // somebody came (back) and asks
            else letters.update { all -> all + (x.room to (all[x.room].orEmpty() + (x.seat to x.value))) }
            return
        }
        val now = mono()
        // signals are fleeting: what is a few seconds old is gone (whoever draws them also looks at [Live.at])
        signals.update { all -> (all + (x.room to ((all[x.room] ?: emptyMap()) + (x.seat to Live(x.what, x.value, now))))).mapValues { (_, m) -> m.filterValues { now - it.at < OLD } }.filterValues { it.isNotEmpty() } }
    }

    /** What the service told of a table: by itself ([asked] null), or as the answer to a question asked at [asked]. */
    internal fun keep(answer: Table, asked: Long?) {
        val r = if (answer.got > 0) answer else answer.copy(got = mono() - maxOf(runCatching { net().delay }.getOrDefault(0L), lateness(answer)))
        if (r.left) { leftAt[r.id] = mono(); all.update { it - r.id }; forget(r.id); graph.notifier.left(r.id); return } // left on another phone of this person: no news to them
        if (r.you < 0) {
            // The service tells a person once more when it took them out of a game: the table is not theirs any more.
            val me = graph.engine.me.value?.id
            if (all.value.containsKey(r.id) || r.seats.orEmpty().any { it.account == me }) {
                gone.update { it + (r.id to Closed(r.kind)) }
                all.update { it - r.id }
            }
            return
        }
        if (late(r.id, asked)) return
        leftAt.remove(r.id) // sat down there again
        all.update { m -> if (stays(m[r.id], r, asked)) m else m + (r.id to r) }
        // Whoever has closed the table types no longer; computer players are always there.
        all.value[r.id]?.let { t -> letters.update { all -> all[t.id]?.let { d -> all + (t.id to d.filterKeys { s -> t.status == "playing" && (s in t.here || t.seats?.getOrNull(s)?.bot == true) }) } ?: all } }
        val now = mono()
        keptAt[r.id] = now
        if (asked == null) pushedAt[r.id] = now
        heard.value = System.currentTimeMillis()
    }

    /** How long the news of an opening was on its way, where that was longer than usual: by the clock that all phones share, they count to the same moment. */
    private fun lateness(t: Table) = if (t.startsIn <= 0 || t.beginsAt <= 0) 0L else (graph.engine.now() - (t.beginsAt - t.startsIn)).coerceIn(0L, LATE)

    private suspend fun ask(question: suspend () -> Table): Table { val asked = mono(); return question().also { keep(it, asked) } }

    /** The person has read that the table is closed. */
    fun forget(id: String) = gone.update { it - id }

    suspend fun load(id: String) { ask { net().room(id) } }
    suspend fun join(id: String, secret: String) { ask { net().joinRoom(id, secret) } }
    /**
     * Makes a move. It shows at once ([pending]); a second one while it is on its way is not sent. A lost connection does not lose
     * it and cannot make it count twice: it is sent again with the same key when the connection is back, and the service takes it once.
     * If the service refuses it, it goes back and the reason is thrown.
     */
    suspend fun act(id: String, action: JsonObject) {
        val key = java.util.UUID.randomUUID().toString()
        if (moving.getAndUpdate { if (id in it) it else it + (id to action) }.containsKey(id)) return // looked at and taken in one step: two touches at the same moment are one move
        try {
            var tries = 0
            while (true) {
                try { ask { net().play(id, action, key) }; return }
                catch (x: Refused) { throw x }
                catch (x: IOException) {
                    if (++tries >= 3) throw x
                    graph.engine.online.first { it == Online.ON }
                }
            }
        } finally {
            moving.update { it - id }
        }
    }
    suspend fun op(id: String, op: String, seat: Int = 0) { ask { net().roomOp(id, op, seat) } }

    /**
     * The host starts the game. [together]: it begins when everybody who sits there has the table open, with an opening that all see at the
     * same moment ([call]: whoever is not there is called); else at once, whoever is there.
     */
    suspend fun begin(id: String, together: Boolean = true, call: Boolean = false) { if (together) ask { net().startTogether(id, call) } else op(id, "start") }

    /** The tables whose running game this phone has shown: whoever comes back to one finds the board as it is, without an opening. */
    private val shownGames = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun cameBack(id: String) = id in shownGames
    fun showed(id: String, playing: Boolean) { if (playing) shownGames += id else shownGames -= id }

    /** The names seen last, by account: a page that has just come shows them at once, not "Player 2" until the contacts are read. */
    val named = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun twist(id: String, on: Boolean) { ask { net().setRoom(id, on) } }
    /** The host chooses for Hushword with several players: four words one after the other, or one. */
    suspend fun four(id: String, on: Boolean) { ask { net().setFour(id, on) } }
    /** The host sets the turn timer (seconds, 0 none); this phone remembers it for the next table it opens. */
    suspend fun clock(id: String, seconds: Int) {
        ask { net().setClock(id, seconds) }
        keepClock(all.value[id]?.kind.orEmpty(), seconds)
    }
    /** The host chooses for the four words of Hushword: 0, they have four to six letters; 5, each has five. Remembered like the timer. */
    suspend fun letters(id: String, n: Int) { ask { net().setLetters(id, n) }; keepLetters(n) }

    /** The timer this person chose last on this phone, for Hushword one of its own; none at first, there half a minute. */
    suspend fun lastClock(kind: String = ""): Int = graph.engine.tx { kv(clockKey(kind)) }?.decodeToString()?.toIntOrNull()?.takeIf { it in clocksOf(kind) || it == 0 } ?: if (kind == "words") 30 else 0
    suspend fun keepClock(kind: String, seconds: Int) { graph.engine.tx { put(Kv(clockKey(kind), seconds.toString().encodeToByteArray())) } }
    private fun clockKey(kind: String) = if (kind == "words") "$CLOCK/words" else CLOCK
    suspend fun lastLetters(): Int = if (graph.engine.tx { kv(LETTERS) }?.decodeToString() == "5") 5 else 0
    suspend fun keepLetters(n: Int) { graph.engine.tx { put(Kv(LETTERS, n.toString().encodeToByteArray())) } }

    /** Without a timer, after a long wait: remind the one the table waits for, or (host) let the app play their turn. */
    suspend fun nudge(id: String) = op(id, "nudge")
    suspend fun playFor(id: String) = op(id, "playFor")
    /** This person is back at a table where the app played for them: their own time again. Sent once, and only then. */
    suspend fun back(id: String) { if (all.value[id]?.let { t -> t.seats?.getOrNull(t.you)?.auto } == true) op(id, "back") }

    suspend fun leave(id: String) {
        try { net().leaveRoom(id) } catch (x: Refused) { if (x.status != 404) throw x } // not there any more, or left on another phone: that is what was wanted
        leftAt[id] = mono()
        all.update { it - id }
        forget(id)
        graph.notifier.left(id)
        graph.calls.tableLeft(id)
    }

    /** A new table with the timer this person chose last ([clock] when given). */
    suspend fun create(kind: String, clock: Int? = null): Table { val seconds = clock ?: lastClock(kind); val n = if (kind == "words") lastLetters() else 0; return ask { net().createRoom(kind, seconds, n) } }

    /** A new table that somebody else or the app shall sit at. If that fails ([seat] throws), no empty table is left behind. */
    suspend fun open(kind: String, seat: suspend (Table) -> Unit): Table {
        val t = create(kind)
        try { seat(t) } catch (x: Throwable) { withContext(NonCancellable) { runCatching { leave(t.id) } }; throw x }
        return t
    }

    companion object {
        private const val KEY = "games/tables"
        private const val SCORES = "games/scores"
        private const val CLOCK = "games/clock"
        private const val LETTERS = "games/letters"
        private const val OLD = 3_000L
        /** News of an opening that seems later than this: the clocks differ, not the way. */
        private const val LATE = 1_500L
        /** From one sign of the letters to the next while somebody types, and from the last one to its repetition. */
        private const val BETWEEN = 340L
        private const val SETTLED = 500L
        /** So long after a table was left, word of it that the service sent before may still arrive. */
        private const val STRAY = 5_000L
        /** The seconds a turn timer may have. */
        val CLOCKS = listOf(10, 15, 30, 60)
        /** The same for one game: a guess of Hushword needs a quarter of a minute at least, and nobody waits a whole one for it. */
        fun clocksOf(kind: String) = if (kind == "words") listOf(15, 30) else CLOCKS

        /** The scores as the service last gave them, kept for a start without a connection. */
        suspend fun lastScores(e: Engine): List<Duel>? = runCatching { e.tx { kv(SCORES) }?.let { json.decodeFromString(ListSerializer(Duel.serializer()), it.decodeToString()) } }.getOrNull()
        suspend fun keepScores(e: Engine, list: List<Duel>) { runCatching { e.tx { put(Kv(SCORES, json.encodeToString(ListSerializer(Duel.serializer()), list).encodeToByteArray())) } } }
    }
}
