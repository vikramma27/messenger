package app.relay.calls

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.StandardProtocolFamily
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The [Passage] over plain UDP. [now]: milliseconds of a clock that only runs forward. [own]: the addresses of this phone.
 *
 * What the phones say to each other fits into one packet each, and every packet may be lost. The first byte is the kind. A hello has a version
 * and whether it answers another hello; all others have the name of somebody (its length in a byte, then the name) and then what belongs to the
 * kind. A later version must still understand this one.
 *
 * Whoever looks for somebody asks one phone at a time, the best first, in an order that comes out the same at both ends. A phone passes on once
 * both have asked it. Until then it tells the other one that somebody waits here, so that both meet even when they began at different phones.
 * Everything lives from being asked again: who is no longer heard is forgotten.
 *
 * One thread does all the work and alone touches what is remembered. Calls from outside only leave a note for it, so none of them waits, and
 * the [host] is never spoken to while something is locked.
 */
internal class Passer(private val me: String, private val host: Passage.Host, private val now: () -> Long, private val own: () -> List<InetAddress> = ::ownAddresses) : Passage {
    /** Somebody of the call. [speaks]: their app knows the passage. [told]: how often it was asked, [next]: when it is asked again. */
    private class Person { var speaks = false; var told = 0; var next = 0L }

    private class Arrival(val from: String, val bytes: ByteArray)

    /** Two people this phone passes on for, or would: [heard] says when each of them last asked for the other or sent something. */
    private class Helped {
        val heard = HashMap<String, Long>()
        val gauges = HashMap<String, Gauge>()
        val both get() = heard.size == 2
    }

    /** What still fits through in one direction. Small packets are voices and the words of the connection itself: a part is kept free for them. */
    private class Gauge {
        private var left = ROOM
        private var at: Long? = null
        fun takes(t: Long, n: Int): Boolean {
            left = minOf(ROOM, left + (t - (at ?: t)).coerceAtLeast(0) * RATE / 1_000.0)
            at = t
            if (left - n < if (n > SMALL) KEPT_FREE else 0.0) return false
            left -= n
            return true
        }
    }

    /** The UDP port that stands for one person. WebRTC may speak to it from several ports, one for each network it knows. */
    private class Port(val line: DatagramChannel, val at: InetSocketAddress, val born: Long) {
        /** Where what comes for WebRTC goes: the port from which it sends sound and pictures, before that the first one that was heard. */
        var to: InetSocketAddress? = null
        private var spoke = 0L
        /** WebRTC tries its ways with questions; an answer only counts at the port that asked. */
        private val questions = object : LinkedHashMap<Long, InetSocketAddress>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, InetSocketAddress>) = size > 64 }

        fun heard(b: ByteArray, n: Int, from: InetSocketAddress, t: Long) {
            val trying = words(b, 0, n)
            if (trying && b[0].toInt() == 0 && b[1].toInt() == 1) questions[mark(b, 0)] = from
            if (to == null || !trying || t - spoke > QUIET) to = from
            if (from == to) spoke = t
        }

        fun give(b: ByteArray, at: Int, n: Int) {
            val answer = words(b, at, n) && b[at].toInt() == 1
            val a = (if (answer) questions.remove(mark(b, at)) else null) ?: to ?: return
            runCatching { line.send(ByteBuffer.wrap(b, at, n), a) }
        }

        fun shut() { runCatching { line.close() } }

        /** Whether it belongs to the trying of ways (STUN), and not to the sealed sound and pictures. */
        private fun words(b: ByteArray, at: Int, n: Int) = n >= 20 && b[at].toInt() in 0..1 && ByteBuffer.wrap(b).getInt(at + 4) == 0x2112A442
        private fun mark(b: ByteArray, at: Int) = ByteBuffer.wrap(b).getLong(at + 12)
    }

    /** Somebody this phone looks for a way to. */
    private class Sought(val who: String) {
        /** Who is asked now, or passes on. */
        var by: String? = null
        /** Both ends have asked [by]: it passes on. */
        var both = false
        /** When [by] was last heard, since when the other end is waited for there, when it is asked again and how often it was. */
        var heard = 0L
        var since = 0L
        var next = 0L
        var asked = 0
        /** When another phone last said that the other end waits there. */
        var elsewhere: Long? = null
        /** Who said no or fell silent: until when they are left alone, and how often it happened. */
        val barred = HashMap<String, Long>()
        val failed = HashMap<String, Int>()
        val gauge = Gauge()
        var port: Port? = null
        var retry = Long.MIN_VALUE
        /** How often the kind of address was changed because WebRTC was not heard at the port. */
        var turns = 0
        /** What the host was told last. */
        var told = false
        var at: InetSocketAddress? = null
        /** Since when nobody passes on. */
        var alone = 0L
    }

    private val people = HashMap<String, Person>()
    private val sought = LinkedHashMap<String, Sought>()
    private val helped = LinkedHashMap<Pair<String, String>, Helped>()
    private var mine: List<InetAddress> = emptyList()
    private var mineAt: Long? = null
    private var able = false
    private var ableAt: Long? = null
    private var stirred = false
    private var nextLook = Long.MIN_VALUE
    private val space = ByteArray(MOST + 1)
    private val watchers = ArrayList<CountDownLatch>()

    private val helps = MutableStateFlow<Set<Pair<String, String>>>(emptySet())
    private val carries = MutableStateFlow<Map<String, String>>(emptyMap())
    override val helping: StateFlow<Set<Pair<String, String>>> get() = helps
    override val carried: StateFlow<Map<String, String>> get() = carries

    private val selector: Selector? = runCatching { Selector.open() }.getOrNull()
    @Volatile private var closed = selector == null
    private val orders = ConcurrentLinkedQueue<(Long) -> Unit>()
    private val inbox = ArrayBlockingQueue<Arrival>(WAITING)
    private val worker = Thread({ work() }, "passer").apply { isDaemon = true }

    init { if (!closed) worker.start() }

    // From outside, on any thread.

    override fun seek(who: String) = order { t ->
        if (fits(who) && who !in sought) {
            sought[who] = Sought(who)
            people.values.forEach { if (!it.speaks) { it.told = 0; it.next = t } }
        }
    }

    override fun drop(who: String) = order { t ->
        val x = sought.remove(who)
        if (x != null) {
            x.by?.let { say(it, BYE, who) }
            x.port?.shut()
            if (x.at != null) tell(x, null)
            people[who]?.let { it.told = 0; it.next = t }
        }
    }

    override fun changed(who: String) = order { t ->
        if (fits(who)) {
            if (!reaches(who)) people.remove(who)
            // Their line may open a moment after this: the hello is tried for a while.
            people.getOrPut(who) { Person() }.let { it.told = 0; it.next = t }
            sought.values.forEach { it.barred.remove(who); it.failed.remove(who) }
        }
    }

    override fun arrived(from: String, packet: ByteBuffer) {
        if (closed) return
        val b = packet.duplicate()
        if (b.remaining() !in 2..2 + NAME + MOST) return
        if (inbox.offer(Arrival(from, ByteArray(b.remaining()).also { b.get(it) }))) wake()
    }

    /** The goodbyes are sent before this returns, for the lines may be gone right after; a host that does not answer is not waited for long. */
    override fun close() {
        closed = true
        wake()
        if (Thread.currentThread() !== worker) try { worker.join(LAST) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    /** For tests with a clock of their own: everything that is due is done at once, and waited for. */
    internal fun look() {
        val done = CountDownLatch(1)
        order { watchers += done }
        if (!closed) done.await(10, TimeUnit.SECONDS)
    }

    private fun order(what: (Long) -> Unit) { if (!closed) { orders += what; wake() } }
    private fun wake() { runCatching { selector?.wakeup() } }

    // From here on only the one thread.

    private fun work() {
        val s = selector ?: return
        try {
            while (!closed) {
                val pause = pause(now())
                if (inbox.isNotEmpty()) s.selectNow() else if (pause > 0) s.select(pause) else s.select()
                s.selectedKeys().clear()
                try { round(now()) } catch (_: Exception) { } finally { watchers.forEach { it.countDown() }; watchers.clear() }
            }
        } catch (_: Exception) {
        } finally {
            closed = true
            end()
            runCatching { s.close() }
        }
    }

    /** How long it may sleep; 0: until something comes. */
    private fun pause(t: Long): Long {
        if (sought.isNotEmpty() || helped.isNotEmpty()) return TICK
        val first = people.values.filter { !it.speaks }.minOfOrNull { it.next } ?: return 0
        return if (first == Long.MAX_VALUE) 0 else (first - t).coerceIn(TICK, 60_000)
    }

    private fun round(t: Long) {
        while (true) { val o = orders.poll() ?: break; stirred = true; o(t) }
        for (x in sought.values.toList()) read(x, t)
        for (i in 1..WAITING) hear(inbox.poll() ?: break, t)
        if (!stirred && t < nextLook) return
        stirred = false
        nextLook = t + TICK
        greet(t)
        for (key in helped.keys.toList()) tend(key, t)
        if (sought.isNotEmpty() && t - (mineAt ?: (t - ADDRESSES)) >= ADDRESSES) addresses(t)
        for (x in sought.values.toList()) { step(x, t); ports(x, t) }
        show()
    }

    private fun end() {
        for (x in sought.values) { x.by?.let { say(it, BYE, x.who) }; x.port?.shut() }
        for ((a, b) in helped.keys) { say(a, BYE, b); say(b, BYE, a) }
        sought.clear(); helped.clear(); people.clear(); orders.clear(); inbox.clear()
        show()
    }

    private fun show() {
        helps.value = helped.filterValues { it.both }.keys.toSet()
        carries.value = sought.values.filter { it.both && it.port != null }.mapNotNull { x -> x.by?.let { x.who to it } }.toMap()
    }

    // The people of the call.

    private fun fits(who: String) = who != me && who.toByteArray().size in 1..NAME
    private fun reaches(who: String) = runCatching { host.reaches(who) }.getOrDefault(false)
    /** Reached straight. Whoever is sought is not: a connection with them goes through somebody else, and nothing is passed on twice. */
    private fun near(who: String) = people[who]?.speaks == true && who !in sought && reaches(who)
    private fun willing(t: Long): Boolean {
        if (t - (ableAt ?: (t - SECOND)) >= SECOND) { able = runCatching { host.willing() }.getOrDefault(false); ableAt = t }
        return able
    }

    /** Asks whether their app knows the passage, less and less often; an older one never answers and is left alone after about two minutes. */
    private fun greet(t: Long) {
        for ((who, p) in people.toList()) {
            if (p.speaks || t < p.next || who in sought) continue
            val there = reaches(who)
            if (p.told >= HELLOS) { p.next = Long.MAX_VALUE; if (!there) people.remove(who); continue }
            if (there) send(who, byteArrayOf(HELLO, VERSION, ASKS))
            p.next = t + (SECOND shl p.told++)
        }
    }

    private fun hear(a: Arrival, t: Long) {
        val from = a.from; val b = a.bytes
        val p = people[from] ?: return // nobody the call has named
        if (from in sought) return
        if (b[0] == HELLO) {
            if (b.size < 3 || b[1] < VERSION) return
            if (b[2] == ASKS) send(from, byteArrayOf(HELLO, VERSION, ANSWERS))
            if (!p.speaks) { p.speaks = true; stirred = true }
            return
        }
        val n = b[1].toInt() and 255; val rest = 2 + n
        if (b[0] < ASK || b[0] > CARRY || n !in 1..NAME || b.size < rest) return
        val name = String(b, 2, n, Charsets.UTF_8)
        if (name == me || name == from) return
        p.speaks = true
        when (b[0]) {
            ASK -> asked(from, name, t)
            YES -> sought[name]?.let { x ->
                x.barred.remove(from)
                if (x.by != from) x.elsewhere = t else { x.heard = t; both(x, b.size > rest && b[rest] == BOTH, t) }
                step(x, t)
            }
            NO, BYE -> {
                if (b[0] == BYE) parted(from, name)
                sought[name]?.let { x -> if (x.by == from) { leave(x, t, true); step(x, t) } }
            }
            CARRY -> carry(from, name, b, rest, t)
        }
    }

    // Passing on for others.

    private fun asked(from: String, name: String, t: Long) {
        if (!near(from)) return
        val key = pair(from, name)
        if (!willing(t) || !near(name) || (key !in helped && helped.size >= PAIRS)) { say(from, NO, name); return }
        val h = helped.getOrPut(key) { Helped() }
        val before = h.both
        h.heard[from] = t
        val state = if (h.both) BOTH else WAITS
        say(from, YES, name, state)
        if (!before) say(name, YES, from, state)
        show()
    }

    /** [from] asks no more for a way to [name]. */
    private fun parted(from: String, name: String) {
        val key = pair(from, name)
        val h = helped[key] ?: return
        if (h.heard.remove(from) == null) return
        if (h.heard.isEmpty()) helped.remove(key) else say(name, YES, from, WAITS)
        show()
    }

    private fun tend(key: Pair<String, String>, t: Long) {
        val h = helped[key] ?: return
        val (a, b) = key
        if (!willing(t)) { helped.remove(key); say(a, BYE, b); say(b, BYE, a); return }
        if (!near(a)) { helped.remove(key); say(b, NO, a); return }
        if (!near(b)) { helped.remove(key); say(a, NO, b); return }
        for ((who, other) in listOf(a to b, b to a)) if (t - (h.heard[who] ?: t) >= FORGOTTEN) parted(who, other)
    }

    private fun carry(from: String, name: String, b: ByteArray, at: Int, t: Long) {
        val n = b.size - at
        if (n !in 1..MOST) return
        val x = sought[name]
        if (x != null) {
            if (x.by != from) return
            x.heard = t
            both(x, true, t)
            x.port?.give(b, at, n)
            return
        }
        val h = helped[pair(from, name)] ?: return
        if (!h.both) return
        h.heard[from] = t
        if (h.gauges.getOrPut(from) { Gauge() }.takes(t, n)) pass(name, from, b, at, n)
    }

    // Being helped.

    /** One look at the way to [x]: is whoever passes on still there, is there a better one to ask, is it time to ask again. */
    private fun step(x: Sought, t: Long) {
        val h = x.by
        if (h != null) {
            val patience = if (x.elsewhere?.let { t - it <= SOONER } == true) SOONER else IN_VAIN
            if (!near(h)) leave(x, t, false)
            else if (t - x.heard >= SILENT || (!x.both && t - x.since >= patience)) { say(h, BYE, x.who); leave(x, t, true) }
        }
        if (!x.both) {
            val best = people.keys.filter { (x.barred[it] ?: t) <= t && near(it) }.minByOrNull { rank(x.who, it) }
            if (best != x.by) {
                x.by?.let { say(it, BYE, x.who) }
                x.by = best; x.since = t; x.heard = t; x.next = t; x.asked = 0
            }
        }
        val by = x.by ?: return
        if (t < x.next) return
        say(by, ASK, x.who)
        x.next = t + if (x.both || x.asked >= 2) AGAIN else FIRST shl x.asked
        x.asked++
    }

    private fun both(x: Sought, on: Boolean, t: Long) {
        if (on == x.both) return
        x.both = on
        if (on) { x.failed.clear(); ports(x, t) } else { x.since = t; x.alone = t; x.next = t }
        show()
    }

    private fun leave(x: Sought, t: Long, bar: Boolean) {
        val h = x.by ?: return
        if (bar) { val n = x.failed[h] ?: 0; x.failed[h] = n + 1; x.barred[h] = t + minOf(BAR shl minOf(n, 5), LONGEST_BAR) }
        x.by = null
        both(x, false, t)
    }

    /** The place of [by] among all who could pass on between this phone and [who]: the same at both ends, and another one for every two people. */
    private fun rank(who: String, by: String): Long {
        val (a, b) = pair(me, who)
        return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest("$a\n$b\n$by".toByteArray())).getLong(0)
    }

    // The ports for WebRTC.

    private fun addresses(t: Long) { mineAt = t; mine = runCatching { own() }.getOrDefault(mine) }

    /** The port follows the network: when its address is gone it gets a new one. While the next helper is looked for it stays, so WebRTC notices nothing. */
    private fun ports(x: Sought, t: Long) {
        val p = x.port
        if (p != null) {
            // WebRTC tries every address at once. Nothing heard: it has no port of this kind of address, so the other kind is taken.
            val deaf = p.to == null && t - p.born >= (DEAF shl minOf(x.turns, 5)) && mine.any { (it is Inet4Address) != (p.at.address is Inet4Address) }
            if (deaf) x.turns++
            if (deaf || p.at.address !in mine) { p.shut(); x.port = null; x.retry = t }
        }
        if (x.both && x.port == null && t >= x.retry) open(x, t)
        if (!x.both && x.at != null && t - x.alone >= GRACE) { x.port?.shut(); x.port = null; tell(x, null) }
    }

    private fun open(x: Sought, t: Long) {
        x.retry = t + ADDRESSES
        addresses(t)
        for (a in mine.sortedBy { (it is Inet4Address) == (x.turns % 2 == 1) }) { x.port = port(a, t) ?: continue; break }
        tell(x, x.port?.at)
    }

    /** Bound to the one address, never to all: together with the look at the sender nothing from the network gets in. */
    private fun port(a: InetAddress, t: Long): Port? {
        val s = selector ?: return null
        val line = runCatching { DatagramChannel.open(if (a is Inet4Address) StandardProtocolFamily.INET else StandardProtocolFamily.INET6) }.getOrNull() ?: return null
        return try {
            line.configureBlocking(false)
            line.bind(InetSocketAddress(a, 0))
            line.register(s, SelectionKey.OP_READ)
            Port(line, line.localAddress as InetSocketAddress, t)
        } catch (_: Exception) { runCatching { line.close() }; null }
    }

    private fun tell(x: Sought, at: InetSocketAddress?) {
        if (x.told && x.at == at) return
        x.told = true; x.at = at
        runCatching { host.way(x.who, at) }
    }

    private fun read(x: Sought, t: Long) {
        val p = x.port ?: return
        try {
            for (i in 1..AT_ONCE) {
                val b = ByteBuffer.wrap(space)
                val from = p.line.receive(b) as? InetSocketAddress ?: return
                val n = b.position()
                if (n !in 1..MOST || from.address !in mine) continue
                p.heard(space, n, from, t)
                val by = x.by
                if (by != null && x.both && x.gauge.takes(t, n)) pass(by, x.who, space, 0, n)
            }
        } catch (_: Exception) { p.shut(); x.port = null; x.retry = t; stirred = true } // Android ends the ports of a network that is gone
    }

    // Packets.

    private fun pass(to: String, name: String, b: ByteArray, at: Int, n: Int) {
        val w = name.toByteArray()
        val all = ByteArray(2 + w.size + n)
        all[0] = CARRY; all[1] = w.size.toByte()
        w.copyInto(all, 2)
        b.copyInto(all, 2 + w.size, at, at + n)
        send(to, all)
    }

    private fun say(to: String, kind: Byte, name: String, vararg more: Byte) {
        val w = name.toByteArray()
        if (w.size <= NAME) send(to, byteArrayOf(kind, w.size.toByte(), *w, *more))
    }

    private fun send(to: String, b: ByteArray) { runCatching { host.send(to, ByteBuffer.wrap(b)) } }

    private fun pair(a: String, b: String) = if (a < b) a to b else b to a

    companion object {
        const val HELLO: Byte = 1
        const val ASK: Byte = 2
        const val YES: Byte = 3
        const val NO: Byte = 4
        const val BYE: Byte = 5
        const val CARRY: Byte = 6
        const val VERSION: Byte = 1
        private const val ASKS: Byte = 0
        private const val ANSWERS: Byte = 1
        private const val WAITS: Byte = 0
        private const val BOTH: Byte = 1

        /** The largest packet of WebRTC that is passed on, and the longest name, in bytes. */
        const val MOST = 1_400
        private const val NAME = 100
        /** For how many pairs one phone passes on. */
        const val PAIRS = 2
        /** Bytes a second for one pair in one direction (300 kbit/s), how much may come at once, and what of it only small packets get. */
        const val RATE = 37_500
        private const val ROOM = 18_750.0
        private const val KEPT_FREE = 4_500.0
        private const val SMALL = 300
        /** So many packets wait for the thread at most; what comes on top is lost, as on any full line. */
        private const val WAITING = 256
        private const val AT_ONCE = 64

        // Milliseconds.
        private const val SECOND = 1_000L
        private const val TICK = 250L
        private const val LAST = 250L
        private const val HELLOS = 7
        /** The pause after the first question doubles up to [AGAIN]; that often is also asked while it goes on. */
        private const val FIRST = 500L
        private const val AGAIN = 2_000L
        /** After so long without a word whoever passes on counts as gone, and whoever asked as no longer interested. */
        private const val SILENT = 5_000L
        private const val FORGOTTEN = 6_000L
        /** So long the other end is waited for at one phone before the next is tried; less when it is known to wait at another. */
        private const val IN_VAIN = 8_000L
        private const val SOONER = 3_000L
        private const val BAR = 5_000L
        private const val LONGEST_BAR = 60_000L
        /** So long the port stays when nobody passes on. */
        private const val GRACE = 6_000L
        private const val ADDRESSES = 2_000L
        private const val DEAF = 10_000L
        /** WebRTC speaks at least every two and a half seconds on the way it uses. */
        private const val QUIET = 3_000L
    }
}

/**
 * The addresses of this phone at which WebRTC can reach it from its own ports: of every network that is up, the older kind first, since almost every
 * network has it. Not the loopback one, on which WebRTC has no port, and none that is only good for the nearest cable (link-local). A packet to an own
 * address never leaves the phone.
 */
internal fun ownAddresses(): List<InetAddress> =
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { n -> runCatching { n.isUp && !n.isLoopback }.getOrDefault(false) }.flatMap { it.inetAddresses.toList() }
        .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress && !it.isMulticastAddress }.sortedBy { it !is Inet4Address }
