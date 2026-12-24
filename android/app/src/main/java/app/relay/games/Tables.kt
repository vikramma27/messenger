package app.relay.games

import app.relay.Graph
import app.relay.core.Engine
import app.relay.core.Event
import app.relay.core.Online
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import app.relay.core.Room as Table

/** The tables this person sits at, as the server last told them. */
class Tables(private val graph: Graph) {
    private val all = MutableStateFlow<Map<String, Table>>(emptyMap())
    val rooms: StateFlow<Map<String, Table>> = all

    private fun net() = graph.engine.net()

    fun start(e: Engine) {
        graph.scope.launch { e.events.collect { if (it is Event.Table) keep(it.room) } }
        graph.scope.launch {
            e.online.collect { now ->
                if (now != Online.ON) return@collect
                try {
                    val list = net().rooms().rooms
                    all.update { old -> list.associate { r -> r.id to (old[r.id]?.takeIf { it.rev > r.rev } ?: r) } }
                } catch (_: IOException) {
                    // the next connection asks again
                }
            }
        }
    }

    private fun keep(r: Table) = all.update { m -> if ((m[r.id]?.rev ?: 0) > r.rev) m else m + (r.id to r) }

    suspend fun load(id: String) = keep(net().room(id))
    suspend fun join(id: String, secret: String) = keep(net().joinRoom(id, secret))
    suspend fun act(id: String, action: JsonObject) = keep(net().play(id, action))
    suspend fun op(id: String, op: String, seat: Int = 0) = keep(net().roomOp(id, op, seat))

    suspend fun twist(id: String, on: Boolean) = keep(net().setRoom(id, on))

    suspend fun leave(id: String) {
        net().leaveRoom(id)
        all.update { it - id }
    }

    suspend fun create(kind: String, quick: Boolean = false): Table = net().createRoom(kind, quick).also(::keep)
}
