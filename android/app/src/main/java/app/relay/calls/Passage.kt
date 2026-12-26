package app.relay.calls

import kotlinx.coroutines.flow.StateFlow
import java.net.InetSocketAddress
import java.nio.ByteBuffer

/**
 * A way for two phones of a larger call that cannot reach each other: a third phone of the same call, connected to both, passes their
 * packets on. They are the packets of the connection between the two, sealed by WebRTC with keys that only the two have, so whoever
 * passes them on can neither read nor change them.
 *
 * This part knows neither WebRTC nor Android nor the service. It asks and answers over [Host.send] itself, so the call logic needs no new
 * signal for it, and an app that does not know it simply never answers. Everything may be called from any thread and returns at once.
 */
interface Passage {
    /** What it needs from the call around it. */
    interface Host {
        /** Whether a packet can go straight to [who] now, over the connection the two phones already have. */
        fun reaches(who: String): Boolean
        /** Sends [packet] straight to [who]: without order, never repeated. False when it is lost, because the line is full or gone. */
        fun send(who: String, packet: ByteBuffer): Boolean
        /** Whether this phone may pass on for others now: a line without a limit, no low battery, its own line not weak. */
        fun willing(): Boolean
        /**
         * WebRTC reaches [who] at this address on this phone, a UDP port of the passage: it is given to it as one of their addresses, with the
         * lowest rank, so that every other way is taken first. Null: that way is gone.
         */
        fun way(who: String, at: InetSocketAddress?)
    }

    /** The connection with [who] found no way by itself: somebody is looked for who reaches both, and asked. Asking twice changes nothing. */
    fun seek(who: String)
    /** [who] has left, or is reached in a better way now. */
    fun drop(who: String)
    /** A packet that [from] sent straight to this phone with its own [Host.send]. */
    fun arrived(from: String, packet: ByteBuffer)
    /** The connection with [who] is there now, or has gone: also whoever this phone passes on for, or who passes on for it. */
    fun changed(who: String)
    /** The pairs this phone passes on for now; the call page says it. */
    val helping: StateFlow<Set<Pair<String, String>>>
    /** Who passes on for this phone: from whom it wants to reach to who carries it. */
    val carried: StateFlow<Map<String, String>>
    /** The call is over: every port is closed, whoever was helped hears it. */
    fun close()
}
