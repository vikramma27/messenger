package app.relay.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** A line to the service that holds back what goes through it, each way on its own, keeping the order. */
private class SlowLine(private val to: Int, val down: Long, val up: Long) : AutoCloseable {
    private val server = ServerSocket(0)
    val port = server.localPort
    private val open = ArrayList<Socket>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val c = runCatching { server.accept() }.getOrNull() ?: break
                val s = Socket("127.0.0.1", to)
                synchronized(open) { open += c; open += s }
                pipe(c.getInputStream(), s.getOutputStream(), up)
                pipe(s.getInputStream(), c.getOutputStream(), down)
            }
        }
    }

    private fun pipe(input: InputStream, out: OutputStream, ms: Long) {
        val q = LinkedBlockingQueue<Pair<Long, ByteArray>>()
        thread(isDaemon = true) {
            val b = ByteArray(16 shl 10)
            try { while (true) { val n = input.read(b); if (n < 0) break; q.put(mono() + ms to b.copyOf(n)) } } catch (_: Exception) {}
            q.put(0L to ByteArray(0))
        }
        thread(isDaemon = true) {
            try {
                while (true) {
                    val (at, d) = q.take()
                    if (d.isEmpty()) break
                    val wait = at - mono()
                    if (wait > 0) Thread.sleep(wait)
                    out.write(d); out.flush()
                }
            } catch (_: Exception) {}
            runCatching { out.close() }
        }
    }

    override fun close() { runCatching { server.close() }; synchronized(open) { open.forEach { runCatching { it.close() } } } }
}

/** Two phones at a timed table see the same second, however slow and uneven the line of one of them is. */
@RunWith(RobolectricTestRunner::class)
class TurnClockTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    private val lines = ArrayList<SlowLine>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; lines.forEach { it.close() }; relay.close() }

    /** Where this phone's clock says the turn ends, by [mono]: when the room came, less the way, plus the time left. */
    private suspend fun Phone.endOfTurn(id: String): Long = withTimeout(20_000) {
        val r = (e.events.first { it is Event.Table && it.room.id == id && it.room.status == "playing" && it.room.timeLeft > 0 } as Event.Table).room
        r.got + r.timeLeft
    }

    @Test fun bothPhonesShowTheSameSecond() = runBlocking {
        val host = relay.join("Host", "host_clock").also { phones += it }
        val port = relay.host.substringAfterLast(':').toInt()
        for ((down, up) in listOf(0L to 0L, 150L to 400L, 400L to 150L, 400L to 400L, 0L to 400L)) {
            val line = SlowLine(port, down, up).also { lines += it }
            val guest = Phone("Guest phone").also { phones += it }
            guest.moved = 3_600_000 // a phone whose clock is an hour wrong: it changes nothing
            guest.e.account.join(relay.door().copy(host = "127.0.0.1:${line.port}"), "guest_${down}_$up", "Guest")
            guest.online()
            // the shortest of a few round trips is measured first
            until("measured") { guest.e.net().delay >= (down + up) / 2 - 60 }
            val t = host.e.net().createRoom("beads", 30)
            guest.e.net().joinRoom(t.id, t.secret)
            val a = async(Dispatchers.IO) { host.endOfTurn(t.id) }
            val b = async(Dispatchers.IO) { guest.endOfTurn(t.id) }
            Thread.sleep(300)
            host.e.net().roomOp(t.id, "start")
            val apart = b.await() - a.await()
            println("line down $down ms, up $up ms: the guest's clock is ${apart} ms off the host's (measured way ${guest.e.net().delay} ms)")
            assertTrue("down $down, up $up: the two clocks are $apart ms apart", kotlin.math.abs(apart) <= 300)
        }
    }
}
