package app.relay.games

import app.relay.Graph
import app.relay.core.Duel
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Kv
import app.relay.core.Online
import app.relay.core.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import app.relay.core.Room as Table

/** A table that went away while this person sat at it. [out]: the app took them out after three missed turns in a row. */
@Serializable data class Closed(val kind: String, val out: Boolean = false)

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

    fun start(e: Engine) {
        graph.scope.launch { e.events.collect { if (it is Event.Table) keep(it.room) } }
        graph.scope.launch {
            restore(e)
            launch { e.online.collect { now -> if (now == Online.ON) refresh() else whole.value = false } }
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
            val list = net().rooms().rooms
            val ids = list.mapTo(HashSet()) { it.id }
            val before = all.value
            all.update { old -> list.associate { r -> r.id to (old[r.id]?.takeIf { it.rev > r.rev } ?: r) } }
            // A game that was on and is not any more: it was closed while this phone did not listen. Say so once.
            gone.update { m -> m + before.values.filter { it.id !in ids && it.status == "playing" && it.you >= 0 }.associate { it.id to Closed(it.kind) } }
            heard.value = System.currentTimeMillis()
            broke.value = false
            whole.value = true
        } catch (x: CancellationException) {
            throw x
        } catch (_: Exception) {
            broke.value = graph.engine.online.value == Online.ON // offline is not a failure: the next connection asks again
        }
    }

    private fun keep(r: Table) {
        if (r.you < 0) {
            // The service tells a person once more when it took them out of a game: the table is not theirs any more.
            val me = graph.engine.me.value?.id
            if (all.value.containsKey(r.id) || r.seats.orEmpty().any { it.account == me }) {
                gone.update { it + (r.id to Closed(r.kind, out = r.seats.orEmpty().any { it.account == me && it.left && it.played >= 3 })) }
                all.update { it - r.id }
            }
            return
        }
        all.update { m -> if ((m[r.id]?.rev ?: 0) > r.rev) m else m + (r.id to r) }
        heard.value = System.currentTimeMillis()
    }

    /** The person has read that the table is closed. */
    fun forget(id: String) = gone.update { it - id }

    suspend fun load(id: String) = keep(net().room(id))
    suspend fun join(id: String, secret: String) = keep(net().joinRoom(id, secret))
    suspend fun act(id: String, action: JsonObject) = keep(net().play(id, action))
    suspend fun op(id: String, op: String, seat: Int = 0) = keep(net().roomOp(id, op, seat))

    suspend fun twist(id: String, on: Boolean) = keep(net().setRoom(id, on))
    /** The host sets the turn timer (seconds, 0 none); this phone remembers it for the next table it opens. */
    suspend fun clock(id: String, seconds: Int) {
        keep(net().setClock(id, seconds))
        graph.engine.tx { put(Kv(CLOCK, seconds.toString().encodeToByteArray())) }
    }

    /** The timer this person chose last on this phone; none at first. */
    suspend fun lastClock(): Int = graph.engine.tx { kv(CLOCK) }?.decodeToString()?.toIntOrNull()?.takeIf { it == 0 || it in CLOCKS } ?: 0

    /** Without a timer, after a long wait: remind the one the table waits for, or (host) let the app play their turn. */
    suspend fun nudge(id: String) = op(id, "nudge")
    suspend fun playFor(id: String) = op(id, "playFor")

    suspend fun leave(id: String) {
        net().leaveRoom(id)
        all.update { it - id }
        forget(id)
    }

    /** A new table with the timer this person chose last ([clock] when given). */
    suspend fun create(kind: String, clock: Int? = null): Table = net().createRoom(kind, clock ?: lastClock()).also(::keep)

    companion object {
        private const val KEY = "games/tables"
        private const val SCORES = "games/scores"
        private const val CLOCK = "games/clock"
        /** The seconds a turn timer may have. */
        val CLOCKS = listOf(10, 15, 30, 60)

        /** The scores as the service last gave them, kept for a start without a connection. */
        suspend fun lastScores(e: Engine): List<Duel>? = runCatching { e.tx { kv(SCORES) }?.let { json.decodeFromString(ListSerializer(Duel.serializer()), it.decodeToString()) } }.getOrNull()
        suspend fun keepScores(e: Engine, list: List<Duel>) { runCatching { e.tx { put(Kv(SCORES, json.encodeToString(ListSerializer(Duel.serializer()), list).encodeToByteArray())) } } }
    }
}
