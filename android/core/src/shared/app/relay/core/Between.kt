package app.relay.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** The room between the phones, where both ends of a line find each other by the words that went through the service. */
class Between : Cables {
    val open = ConcurrentHashMap<String, End>()
    val carried = AtomicLong(); @Volatile var lines = 0
    /** Breaks the line after so many bytes of files, once. */
    @Volatile var breaks = Long.MAX_VALUE
    /** Turns one byte over at this place of all that was carried, once. */
    @Volatile var spoils = -1L
    @Volatile var blocked = false
    /** So many milliseconds each piece takes. */
    @Volatile var slow = 0L
    /** So many bytes at most lay between the phones, sent and not yet taken. */
    @Volatile var most = 0L
    override fun cable(): Cable = End(this)

    class End(private val b: Between) : Cable {
        private val line = Channel<ByteArray>(Channel.UNLIMITED)
        override val got: ReceiveChannel<ByteArray> = object : ReceiveChannel<ByteArray> by line {
            override suspend fun receiveCatching() = line.receiveCatching().also(::taken)
            override fun tryReceive() = line.tryReceive().also(::taken)
        }
        private fun taken(r: ChannelResult<ByteArray>) { r.getOrNull()?.let { waits.addAndGet(-it.size.toLong()) } }
        private val up = CompletableDeferred<Unit>()
        @Volatile private var other: End? = null
        @Volatile private var closed = false
        private val waits = AtomicLong()
        override suspend fun offer() = newId().also { b.open[it] = this }
        override suspend fun answer(offer: String): String { val o = b.open.getValue(offer); other = o; o.other = this; return offer }
        override suspend fun accept(answer: String) { if (!b.blocked) { b.lines++; up.complete(Unit); other?.up?.complete(Unit) } }
        override suspend fun open(ms: Long) = withTimeoutOrNull(ms) { up.await() } != null
        override fun send(b: ByteArray): Boolean {
            val o = other ?: return false
            if (closed || o.closed) return false
            var x = b
            if (b[0] == 1.toByte()) {
                if (this.b.slow > 0) Thread.sleep(this.b.slow)
                val from = this.b.carried.getAndAdd(b.size - 1L)
                if (from >= this.b.breaks) { this.b.breaks = Long.MAX_VALUE; close(); return false }
                if (this.b.spoils in from until from + b.size - 1) { x = b.copyOf(); val i = (this.b.spoils - from).toInt() + 1; x[i] = (x[i] + 1).toByte(); this.b.spoils = -1 }
            }
            this.b.most = maxOf(this.b.most, o.waits.addAndGet(x.size.toLong()))
            return o.line.trySend(x).isSuccess
        }
        override fun close() { if (closed) return; closed = true; line.close(); other?.let { it.closed = true; it.line.close() } }
    }
}
