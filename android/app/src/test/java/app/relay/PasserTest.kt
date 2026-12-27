package app.relay

import app.relay.calls.Passage
import app.relay.calls.Passer
import app.relay.calls.ownAddresses
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.random.Random

/** A phone that passes on for two others. The phones and the lines between them are pretended, the ports are real UDP ports of this computer. */
class PasserTest {
    private val clock = AtomicLong(1_000_000)
    private val phones = ConcurrentHashMap<String, Phone>()
    private val lines = ConcurrentHashMap.newKeySet<Pair<String, String>>()
    private val webs = CopyOnWriteArrayList<Web>()
    private val dice = Random(7)
    /** Whether a packet is lost: from whom, to whom, its kind. */
    @Volatile private var loses: (String, String, Byte) -> Boolean = { _, _, _ -> false }

    private class Sent(val to: String, val bytes: ByteArray) {
        val kind get() = bytes[0]
        /** Of a packet that is passed on: whom it names, and how large what is inside is. */
        val name get() = String(bytes, 2, bytes[1].toInt())
        val size get() = bytes.size - 2 - bytes[1]
    }

    private inner class Phone(val name: String, own: () -> List<InetAddress>) : Passage.Host {
        val told = CopyOnWriteArrayList<Pair<String, InetSocketAddress?>>()
        val sent = ConcurrentLinkedQueue<Sent>()
        @Volatile var wants = true
        /** Has an app that does not know the passage, or one that hangs. */
        @Volatile var mute = false
        @Volatile var breaks = false
        override fun reaches(who: String) = pair(name, who) in lines
        override fun send(who: String, packet: ByteBuffer): Boolean {
            if (mute) return false
            check(!breaks) { "the line is gone" }
            val b = ByteArray(packet.remaining()).also { packet.get(it) }
            if (!reaches(who)) return false
            sent += Sent(who, b)
            if (!loses(name, who, b[0])) phones[who]?.let { if (!it.mute) it.passer.arrived(name, ByteBuffer.wrap(b)) }
            return true
        }
        override fun willing() = wants
        override fun way(who: String, at: InetSocketAddress?) { told += who to at; check(!breaks) { "the connection is gone" } }
        fun at(who: String) = told.lastOrNull { it.first == who }?.second
        fun by(who: String) = passer.carried.value[who]
        fun count(to: String, kind: Byte) = sent.count { it.to == to && it.kind == kind }
        fun carriedBytes(to: String) = sent.filter { it.to == to && it.kind == Passer.CARRY }.sumOf { it.size }
        val passer = Passer(name, this, { clock.get() }, own)
    }

    /** What WebRTC is for the passage: a UDP port on the same phone. */
    private inner class Web(at: InetAddress = HOME) {
        private val s = DatagramSocket(0, at)
        var from: InetSocketAddress? = null
        init { webs += this }
        fun send(to: InetSocketAddress?, b: ByteArray) = s.send(DatagramPacket(b, b.size, to!!))
        fun next(wait: Int = 5_000): ByteArray {
            s.soTimeout = wait
            val d = DatagramPacket(ByteArray(3_000), 3_000)
            s.receive(d)
            from = d.socketAddress as InetSocketAddress
            return d.data.copyOf(d.length)
        }
        /** Takes away what is there; gives how much it was. */
        fun empty(): Int { var n = 0; while (more()) n++; return n }
        private fun more() = try { next(30); true } catch (_: SocketTimeoutException) { false }
        fun close() = s.close()
    }

    private fun pair(a: String, b: String) = if (a < b) a to b else b to a
    private fun p(name: String) = phones.getValue(name)
    private fun phone(vararg names: String, own: () -> List<InetAddress> = { listOf(HOME) }) = names.forEach { phones[it] = Phone(it, own) }
    private fun tie(vararg who: Pair<String, String>) = who.forEach { (a, b) -> lines += pair(a, b); p(a).passer.changed(b); p(b).passer.changed(a) }
    private fun cut(a: String, b: String) { lines -= pair(a, b); p(a).passer.changed(b); p(b).passer.changed(a) }
    /** Everything that is on its way arrives; the clock stands. */
    private fun calm(n: Int = 8) = repeat(n) { phones.values.forEach { it.passer.look() } }
    private fun later(ms: Long, step: Long = 250) { repeat((ms / step).toInt()) { clock.addAndGet(step); calm(3) }; calm() }
    /** Two who do not reach each other, and others who reach both. */
    private fun meet(vararg by: String) { phone("Local", "Remote", *by); by.forEach { tie("Local" to it, "Remote" to it) }; calm() }
    private fun seekBoth(a: String = "Local", b: String = "Remote") { p(a).passer.seek(b); p(b).passer.seek(a); calm() }
    private fun bytes(n: Int) = dice.nextBytes(n)
    private fun packet(kind: Byte, name: String, rest: ByteArray = ByteArray(0)): ByteBuffer = ByteBuffer.wrap(byteArrayOf(kind, name.length.toByte(), *name.toByteArray(), *rest))

    /** Both say something, and it arrives as it was. Each port only knows where WebRTC is after WebRTC has spoken to it. */
    private fun exchange(a: Web, b: Web, x: String = "Local", y: String = "Remote", sizes: List<Int> = listOf(1, 160, 1_200)) {
        b.send(p(y).at(x), byteArrayOf(9)); a.send(p(x).at(y), byteArrayOf(8)); calm()
        a.empty(); b.empty()
        for (n in sizes) {
            clock.addAndGet(100)
            val one = bytes(n); a.send(p(x).at(y), one); assertArrayEquals("$x to $y, $n bytes", one, b.next())
            val two = bytes(n); b.send(p(y).at(x), two); assertArrayEquals("$y to $x, $n bytes", two, a.next())
        }
    }

    private fun carriedBy(who: String?) { assertEquals(who, p("Local").by("Remote")); assertEquals(who, p("Remote").by("Local")) }
    private fun threads(n: Int, why: String) {
        fun now() = Thread.getAllStackTraces().keys.count { it.name == "passer" && it.isAlive }
        val end = System.nanoTime() + 5_000_000_000
        while (now() != n && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(why, n, now())
    }
    private fun clear() { phones.values.forEach { it.passer.close() }; phones.clear(); lines.clear(); webs.forEach { it.close() }; webs.clear() }

    @After fun allIsGivenBack() { clear(); threads(0, "no thread is left over") }

    @Test fun whatOneSaysReachesTheOtherByteForByte() {
        meet("Host")
        assertTrue("nobody has asked", p("Host").passer.helping.value.isEmpty() && p("Local").told.isEmpty())
        seekBoth()
        carriedBy("Host")
        assertEquals(setOf("Local" to "Remote"), p("Host").passer.helping.value)
        val a = Web(); val b = Web()
        exchange(a, b, sizes = List(60) { listOf(1, 20, 160, 1_199, 1_400)[it % 5] })
        assertEquals("it comes from the port that WebRTC was given", p("Remote").at("Local"), b.from)
        assertEquals("one port, told once", 1, p("Local").told.size)
        assertTrue("all of it went over the third phone", p("Local").sent.none { it.to == "Remote" } && p("Remote").sent.none { it.to == "Local" })
        assertTrue("it says who it is from", p("Host").sent.filter { it.to == "Remote" && it.kind == Passer.CARRY }.all { it.name == "Local" })
        p("Local").passer.seek("Remote"); calm()
        assertEquals("asking twice changes nothing", 1, p("Local").told.size)
    }

    @Test fun lostQuestionsAreAskedAgain() {
        val n = ConcurrentHashMap<String, Int>()
        loses = { a, b, kind -> n.merge("$a $b $kind", 1) { x, y -> x + y }!! <= 2 } // the first two of every kind on every line
        meet("Host")
        later(8_000)
        seekBoth()
        carriedBy(null)
        later(5_000)
        carriedBy("Host")
        loses = { _, _, _ -> false }
        exchange(Web(), Web())
    }

    @Test fun aLineThatLosesEveryThirdPacketIsEnough() {
        val luck = Random(3)
        meet("Host"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        loses = { _, _, _ -> synchronized(luck) { luck.nextInt(3) == 0 } }
        repeat(240) { repeat(3) { a.send(p("Local").at("Remote"), bytes(100)); b.send(p("Remote").at("Local"), bytes(100)) }; later(250) }
        assertEquals("the way stayed for a minute", 1, p("Local").told.size)
        assertEquals(1, p("Remote").told.size)
        carriedBy("Host")
    }

    @Test fun withoutAnAnswerItIsAskedLessAndLess() {
        meet("Host")
        p("Host").mute = true
        seekBoth()
        later(600_000, 500)
        assertTrue(p("Local").told.isEmpty())
        val n = p("Local").count("Host", Passer.ASK)
        assertTrue("$n questions in ten minutes", n in 20..70)
    }

    @Test fun bothSeekAtOnceAndMeetAtTheSamePhone() {
        val all = listOf("Host1", "Host2", "Host3", "Host4", "Host5"); val used = HashSet<String>()
        for (n in 1..12) {
            val x = "Local$n"; val y = "Remote$n"
            phone(x, y, *all.toTypedArray())
            for (h in all) { val which = if (h == "Host${n % 5 + 1}") 0 else dice.nextInt(3); if (which != 1) tie(x to h); if (which != 2) tie(y to h) } // some reach only one of the two
            calm()
            val go = CountDownLatch(1)
            listOf(thread { go.await(); p(x).passer.seek(y) }, thread { go.await(); p(y).passer.seek(x) }).also { go.countDown() }.forEach { it.join() }
            later(1_000)
            val by = p(x).by(y)
            assertNotNull("somebody was found", by)
            assertEquals("the same for both", by, p(y).by(x))
            assertEquals("and nobody else", listOf(by), all.filter { p(it).passer.helping.value.isNotEmpty() })
            exchange(Web(), Web(), x, y)
            used += by!!
            clear()
        }
        assertTrue("the work is spread: $used", used.size > 1)
    }

    @Test fun oneWaitsUntilTheOtherSeeksToo() {
        meet("Host")
        p("Local").passer.seek("Remote")
        later(20_000)
        assertTrue("nobody is helped against their will", p("Local").told.isEmpty() && p("Remote").told.isEmpty() && p("Host").passer.helping.value.isEmpty())
        p("Remote").passer.seek("Local")
        later(500)
        carriedBy("Host")
    }

    @Test fun whenWhoPassesOnLeavesTheNextTakesOver() {
        meet("Host1", "Host2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("Local").by("Remote")!!; val next = if (first == "Host1") "Host2" else "Host1"
        val at = p("Local").at("Remote")
        cut("Local", first); cut("Remote", first); calm()
        carriedBy(next)
        assertTrue(p(first).passer.helping.value.isEmpty())
        exchange(a, b)
        assertEquals("WebRTC keeps its port", 1, p("Local").told.size)
        cut("Local", next); cut("Remote", next); calm()
        carriedBy(null)
        assertEquals("somebody else may come", at, p("Local").at("Remote"))
        later(7_000)
        assertNull("nobody came", p("Local").at("Remote"))
        DatagramSocket(at!!.port, HOME).close()
    }

    @Test fun whenWhoPassesOnFallsSilentTheNextTakesOver() {
        meet("Host1", "Host2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("Local").by("Remote")!!; val next = if (first == "Host1") "Host2" else "Host1"
        loses = { from, to, _ -> from == first || to == first }
        later(6_000)
        carriedBy(next)
        exchange(a, b)
        assertEquals(1, p("Local").told.size)
        later(2_000)
        assertTrue("who hears nobody any more helps nobody", p(first).passer.helping.value.isEmpty())
    }

    @Test fun whenOnlyOneOfTheTwoLosesItBothMove() {
        meet("Host1", "Host2"); seekBoth()
        val first = p("Local").by("Remote")!!; val next = if (first == "Host1") "Host2" else "Host1"
        loses = { from, to, _ -> pair(from, to) == pair("Remote", first) }
        later(12_000)
        carriedBy(next)
        exchange(Web(), Web())
    }

    @Test fun whoDoesNotWantToIsNotUsed() {
        meet("Host")
        p("Host").wants = false
        seekBoth(); later(20_000)
        assertTrue(p("Local").told.isEmpty() && p("Remote").told.isEmpty())
        assertEquals(0, p("Host").count("Remote", Passer.YES))
        assertTrue("asked again, but not all the time", p("Local").count("Host", Passer.ASK) in 2..5)
        p("Host").wants = true
        later(70_000)
        carriedBy("Host")
    }

    @Test fun whoNoLongerWantsToSaysSoToBoth() {
        meet("Host1", "Host2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("Local").by("Remote")!!; val next = if (first == "Host1") "Host2" else "Host1"
        p(first).wants = false
        later(1_500)
        assertEquals(1, p(first).count("Local", Passer.BYE)); assertEquals(1, p(first).count("Remote", Passer.BYE))
        assertTrue(p(first).passer.helping.value.isEmpty())
        carriedBy(next)
        val before = p(first).count("Remote", Passer.CARRY)
        exchange(a, b)
        assertEquals("nothing goes through it any more", before, p(first).count("Remote", Passer.CARRY))
    }

    @Test fun withNobodyWhoReachesBothThereIsNoWay() {
        phone("Local", "Remote", "Host1", "Host2")
        tie("Local" to "Host1", "Remote" to "Host2", "Host1" to "Host2")
        calm(); seekBoth(); later(30_000)
        assertTrue(p("Local").told.isEmpty() && p("Remote").told.isEmpty())
        assertTrue("nothing is passed on twice", phones.values.all { it.passer.helping.value.isEmpty() })
        tie("Remote" to "Host1"); later(500)
        carriedBy("Host1")
    }

    @Test fun whoIsReachedThroughSomebodyIsNotReached() {
        phone("Local", "Remote", "Contact", "Host")
        tie("Local" to "Host", "Remote" to "Host", "Local" to "Contact")
        calm(); seekBoth(); calm()
        carriedBy("Host")
        tie("Local" to "Remote") // their connection stands now, through the third phone
        calm(); seekBoth("Contact", "Remote"); later(20_000)
        assertTrue("nothing is passed on to somebody who is only reached through a third phone", p("Local").passer.helping.value.isEmpty() && p("Contact").told.isEmpty())
        assertTrue("and says nothing on that way", p("Local").sent.none { it.to == "Remote" })
        p("Local").passer.drop("Remote"); p("Remote").passer.drop("Local") // now they reach each other by themselves
        later(70_000)
        assertEquals("Local", p("Contact").by("Remote")); assertEquals("Local", p("Remote").by("Contact"))
        assertTrue(p("Host").passer.helping.value.isEmpty())
    }

    /** Three times as much as fits, for twenty seconds, in both directions at once. */
    @Test fun theLimitHoldsInEachDirection() {
        meet("Host"); seekBoth()
        repeat(80) {
            repeat(28) { p("Host").passer.arrived("Local", packet(Passer.CARRY, "Remote", ByteArray(1_000))); p("Host").passer.arrived("Remote", packet(Passer.CARRY, "Local", ByteArray(1_000))) }
            later(250)
        }
        for (to in listOf("Local", "Remote")) { val n = p("Host").carriedBytes(to); assertTrue("$n bytes to $to", n in Passer.RATE * 18..Passer.RATE * 21) }
    }

    @Test fun whenItIsTooMuchTheVoiceGoesFirst() {
        meet("Host"); seekBoth()
        repeat(80) {
            repeat(12) { repeat(2) { p("Host").passer.arrived("Local", packet(Passer.CARRY, "Remote", ByteArray(1_100))) }; p("Host").passer.arrived("Local", packet(Passer.CARRY, "Remote", ByteArray(160))) }
            later(250)
        }
        assertEquals("every packet of the voice", 80 * 12, p("Host").sent.count { it.to == "Remote" && it.kind == Passer.CARRY && it.size == 160 })
        assertTrue(p("Host").carriedBytes("Remote") <= Passer.RATE * 21)
    }

    @Test fun onePhoneHelpsTwoPairsAndNotAThird() {
        phone("Local", "Remote", "Contact", "Guest", "Player", "Sender", "Host")
        for (x in listOf("Local", "Remote", "Contact", "Guest", "Player", "Sender")) tie(x to "Host")
        calm(); seekBoth(); seekBoth("Contact", "Guest"); seekBoth("Player", "Sender"); later(3_000)
        assertEquals(setOf("Local" to "Remote", "Contact" to "Guest"), p("Host").passer.helping.value)
        assertTrue("they are told", p("Host").count("Player", Passer.NO) > 0 && p("Host").count("Sender", Passer.NO) > 0)
        assertTrue(p("Player").told.isEmpty() && p("Sender").told.isEmpty())
        exchange(Web(), Web()); exchange(Web(), Web(), "Contact", "Guest")
        p("Local").passer.drop("Remote"); p("Remote").passer.drop("Local")
        later(30_000)
        assertEquals("the place is free again", setOf("Contact" to "Guest", "Player" to "Sender"), p("Host").passer.helping.value)
    }

    @Test fun brokenAndForgedPacketsChangeNothing() {
        meet("Host"); phone("Contact"); tie("Contact" to "Host", "Contact" to "Remote"); calm(); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        repeat(3_000) { i ->
            p("Host").passer.arrived(if (i % 2 == 0) "Local" else "Contact", ByteBuffer.wrap(bytes(dice.nextInt(3_000))))
            if (i % 100 == 0) calm(1)
        }
        for (kind in 0..9) for (rest in listOf(byteArrayOf(), byteArrayOf(0), byteArrayOf(1), byteArrayOf(1, 90), byteArrayOf(100, 65), byteArrayOf(-1, 65))) p("Remote").passer.arrived("Host", ByteBuffer.wrap(byteArrayOf(kind.toByte(), *rest)))
        calm()
        carriedBy("Host")
        val before = p("Host").count("Remote", Passer.CARRY)
        val junk = bytes(50)
        p("Host").passer.arrived("Contact", packet(Passer.CARRY, "Remote", junk)) // these two have asked for nothing
        p("Host").passer.arrived("Contact", packet(Passer.BYE, "Remote"))
        p("Remote").passer.arrived("Contact", packet(Passer.CARRY, "Local", junk)) // not from the one who helps
        p("Remote").passer.arrived("Contact", packet(Passer.BYE, "Local"))
        p("Remote").passer.arrived("Contact", packet(Passer.YES, "Local", byteArrayOf(1)))
        p("Remote").passer.arrived("Host", packet(Passer.CARRY, "Local", ByteArray(1_401)))
        calm()
        assertEquals(before, p("Host").count("Remote", Passer.CARRY))
        assertEquals("nothing of it reaches WebRTC", 0, b.empty())
        a.send(p("Local").at("Remote"), ByteArray(1_401)); calm()
        assertEquals("too large", 0, b.empty())
        carriedBy("Host")
        exchange(a, b)
    }

    @Test fun whoIsNotInTheCallIsNeverServed() {
        phone("Local", "Host", "Stranger")
        tie("Local" to "Host")
        lines += pair("Host", "Stranger") // could be reached, but the call has never named them
        p("Stranger").passer.changed("Host"); p("Stranger").passer.seek("Local"); p("Local").passer.seek("Stranger")
        p("Host").passer.arrived("Stranger", packet(Passer.ASK, "Local"))
        later(20_000)
        assertTrue("a stranger gets no word", p("Host").sent.none { it.to == "Stranger" })
        assertTrue("and nobody a way to them", p("Host").count("Local", Passer.NO) > 0 && p("Local").told.isEmpty() && p("Stranger").told.isEmpty())
        assertTrue(p("Host").passer.helping.value.isEmpty())
    }

    @Test fun aPacketFromAnotherAddressIsDropped() {
        meet("Host"); seekBoth()
        val a = Web(); val b = Web(); val other = Web(STRANGER)
        exchange(a, b)
        val before = p("Local").count("Host", Passer.CARRY)
        repeat(20) { other.send(p("Local").at("Remote"), bytes(200)) }
        calm()
        assertEquals("nothing of it goes on", before, p("Local").count("Host", Passer.CARRY))
        assertEquals(0, b.empty())
        exchange(a, b)
        assertEquals("and nothing goes there", 0, other.empty())
    }

    @Test fun anAnswerGoesToThePortThatAsked() {
        phone("Local") { listOf(HOME, SECOND) }; phone("Remote", "Host"); tie("Local" to "Host", "Remote" to "Host"); calm(); seekBoth()
        val a1 = Web(HOME); val a2 = Web(SECOND); val b = Web()
        fun words(kind: Int, id: Long): ByteArray = ByteBuffer.allocate(20).putShort(kind.toShort()).putShort(0).putInt(0x2112A442).putInt(5).putLong(id).array()
        exchange(a1, b)
        a1.send(p("Local").at("Remote"), words(1, 11)); a2.send(p("Local").at("Remote"), words(1, 22))
        b.next(); b.next()
        b.send(p("Remote").at("Local"), words(0x101, 22)); b.send(p("Remote").at("Local"), words(0x101, 11))
        assertArrayEquals(words(0x101, 11), a1.next()); assertArrayEquals(words(0x101, 22), a2.next())
        a2.send(p("Local").at("Remote"), bytes(100)); b.next() // the sound comes from the second network now
        val back = bytes(100); b.send(p("Remote").at("Local"), back)
        assertArrayEquals(back, a2.next())
        assertEquals("each only got its own", 0, a1.empty())
    }

    @Test fun thePortFollowsTheNetwork() {
        var mine = listOf(HOME)
        phone("Local") { mine }; phone("Remote", "Host"); tie("Local" to "Host", "Remote" to "Host"); calm(); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val at = p("Local").at("Remote")!!
        mine = listOf(SECOND); later(2_500)
        assertEquals(SECOND, p("Local").at("Remote")!!.address)
        DatagramSocket(at.port, HOME).close() // the old one is given back
        exchange(Web(SECOND), b)
        mine = emptyList(); later(2_500)
        assertNull("no address at all", p("Local").at("Remote")); assertNull(p("Local").by("Remote"))
        mine = listOf(HOME); later(2_500)
        assertEquals(HOME, p("Local").at("Remote")!!.address)
        exchange(a, b)
        assertEquals("the other end noticed nothing", 1, p("Remote").told.size)
    }

    @Test fun aPhoneWithoutAnAddressSaysSo() {
        var mine: List<InetAddress>? = emptyList()
        phone("Local") { mine ?: error("Android does not say it") }; phone("Remote", "Host"); tie("Local" to "Host", "Remote" to "Host"); calm(); seekBoth(); later(5_000)
        assertEquals(listOf<Pair<String, InetSocketAddress?>>("Remote" to null), p("Local").told.toList())
        mine = null; later(5_000)
        assertEquals(1, p("Local").told.size)
        mine = listOf(HOME); later(2_500)
        assertNotNull(p("Local").at("Remote"))
        exchange(Web(), Web())
    }

    @Test fun theAddressesOfThisComputer() {
        val all = ownAddresses()
        assertTrue("$all", all.none { it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress })
        assertEquals("the older kind first", all.sortedBy { it !is Inet4Address }, all)
        assumeTrue("a computer with a network", all.isNotEmpty())
        phone("Local", "Remote", "Host") { ownAddresses() }; tie("Local" to "Host", "Remote" to "Host"); calm(); seekBoth()
        val at = p("Local").at("Remote")!!.address
        assertTrue(at in all)
        exchange(Web(at), Web(at))
    }

    @Test fun whenWebrtcIsNotHeardTheOtherKindOfAddressIsTried() {
        assumeTrue("a computer with both kinds", runCatching { DatagramSocket(0, SIX).close() }.isSuccess)
        phone("Local") { listOf(HOME, SIX) }; phone("Remote", "Host"); tie("Local" to "Host", "Remote" to "Host"); calm(); seekBoth()
        assertEquals(HOME, p("Local").at("Remote")!!.address)
        later(11_000)
        assertEquals(SIX, p("Local").at("Remote")!!.address)
        exchange(Web(SIX), Web())
        later(60_000)
        assertEquals("heard there it stays", 2, p("Local").told.size)
    }

    @Test fun anOlderAppIsNotPestered() {
        phone("Local", "Remote", "Host"); p("Host").mute = true
        tie("Local" to "Host", "Remote" to "Host")
        later(600_000, 1_000)
        assertTrue("${p("Local").sent.size} hellos", p("Local").sent.size in 5..7)
        seekBoth(); later(600_000, 1_000)
        assertTrue("it is asked for nothing", p("Local").sent.all { it.kind == Passer.HELLO } && p("Local").sent.size <= 14)
        assertTrue(p("Local").told.isEmpty())
    }

    @Test fun whoIsDroppedCanBeSoughtAgain() {
        meet("Host"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val at = p("Local").at("Remote")!!
        p("Local").passer.drop("Remote"); calm()
        assertNull(p("Local").at("Remote")); carriedBy(null)
        assertTrue(p("Host").passer.helping.value.isEmpty())
        DatagramSocket(at.port, HOME).close()
        p("Local").passer.drop("Remote"); p("Local").passer.seek("Remote"); later(500)
        carriedBy("Host")
        assertNotEquals(null, p("Local").at("Remote"))
        exchange(a, b)
        p("Local").passer.drop("Remote"); p("Local").passer.seek("Remote"); later(500) // in one breath: a new connection needs to be told again
        assertEquals(listOf(true, false, true, false, true), p("Local").told.map { it.second != null })
    }

    @Test fun namesThatCannotBeAreIgnored() {
        phone("Local", "Remote"); tie("Local" to "Remote"); calm()
        val before = p("Local").sent.size
        for (x in listOf("Local", "", "x".repeat(101))) { p("Local").passer.seek(x); p("Local").passer.changed(x); p("Local").passer.drop(x) }
        later(5_000)
        assertEquals(before, p("Local").sent.size)
        assertTrue(p("Local").told.isEmpty())
    }

    @Test fun aLineThatBreaksWhileSendingEndsNothing() {
        meet("Host")
        p("Local").breaks = true
        seekBoth(); later(4_000)
        carriedBy(null)
        p("Local").breaks = false; later(10_000)
        carriedBy("Host")
        exchange(Web(), Web())
        p("Host").breaks = true; later(2_000); p("Host").breaks = false; later(3_000)
        carriedBy("Host")
    }

    @Test fun aFloodNeedsNoMoreRoomAndNoMoreThreads() {
        meet("Host"); seekBoth()
        val many = List(4) { n -> thread { repeat(50_000) { p("Host").passer.arrived(if (n % 2 == 0) "Local" else "stranger $n $it", packet(Passer.CARRY, "Remote", ByteArray(1_400))) } } }
        many.forEach { it.join() }
        calm()
        threads(3, "one for each phone")
        assertTrue("the clock stood still: only what may come at once", p("Host").carriedBytes("Remote") <= 18_750)
        later(3_000)
        carriedBy("Host")
        exchange(Web(), Web())
    }

    @Test fun closingGivesEverythingBackAndTellsTheOthers() {
        meet("Host"); seekBoth()
        val a = Web()
        exchange(a, Web())
        val at = p("Local").at("Remote")!!
        p("Host").passer.close()
        assertEquals(1, p("Host").count("Local", Passer.BYE)); assertEquals(1, p("Host").count("Remote", Passer.BYE))
        assertTrue(p("Host").passer.helping.value.isEmpty())
        calm()
        carriedBy(null)
        threads(2, "only its own thread has ended")
        p("Local").passer.close()
        DatagramSocket(at.port, HOME).close()
        threads(1, "and another one")
        val sent = p("Local").sent.size; val told = p("Local").told.size
        p("Local").passer.run { seek("Host"); drop("Remote"); changed("Host"); arrived("Host", packet(Passer.ASK, "Remote")); close(); look() }
        assertEquals(sent, p("Local").sent.size); assertEquals(told, p("Local").told.size)
    }

    @Test fun callsFromManyThreadsAtOnce() {
        meet("Host1", "Host2")
        val all = phones.keys.toList()
        List(8) { n -> thread {
            val r = Random(n)
            repeat(600) {
                val x = all[r.nextInt(4)]; val y = all[r.nextInt(4)]; val h = p(x).passer
                when (r.nextInt(5)) { 0 -> h.seek(y); 1 -> h.drop(y); 2 -> h.changed(y); 3 -> h.arrived(y, ByteBuffer.wrap(r.nextBytes(r.nextInt(60)))); else -> h.carried.value.size + h.helping.value.size }
            }
        } }.forEach { it.join() }
        for (x in all) for (y in all) if (x != y) p(x).passer.drop(y)
        calm()
        assertTrue(phones.values.all { x -> x.passer.carried.value.isEmpty() && all.all { x.at(it) == null } })
        seekBoth(); later(5_000)
        assertNotNull(p("Local").by("Remote")); carriedBy(p("Local").by("Remote"))
        exchange(Web(), Web())
        List(4) { thread { phones.values.forEach { it.passer.close() } } }.forEach { it.join() }
        threads(0, "all have ended")
    }

    private companion object {
        // Three addresses of this computer: two of the pretended phone, and one of somebody else.
        val HOME: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val SECOND: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 2))
        val STRANGER: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 3))
        val SIX: InetAddress = InetAddress.getByAddress(ByteArray(16).also { it[15] = 1 })
    }
}
