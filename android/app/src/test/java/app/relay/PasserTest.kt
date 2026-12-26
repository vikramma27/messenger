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

    private class Sent(val to: String, val bytes: ByteArray) { val kind get() = bytes[0] }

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
        fun carriedBytes(to: String) = sent.filter { it.to == to && it.kind == Passer.CARRY }.sumOf { it.bytes.size - 3 }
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
    private fun people(vararg names: String, own: () -> List<InetAddress> = { listOf(HOME) }) = names.forEach { phones[it] = Phone(it, own) }
    private fun tie(vararg who: Pair<String, String>) = who.forEach { (a, b) -> lines += pair(a, b); p(a).passer.changed(b); p(b).passer.changed(a) }
    private fun cut(a: String, b: String) { lines -= pair(a, b); p(a).passer.changed(b); p(b).passer.changed(a) }
    /** Everything that is on its way arrives; the clock stands. */
    private fun calm(n: Int = 8) = repeat(n) { phones.values.forEach { it.passer.look() } }
    private fun later(ms: Long, step: Long = 250) { repeat((ms / step).toInt()) { clock.addAndGet(step); calm(3) }; calm() }
    /** A and B, and others who reach both. */
    private fun meet(vararg by: String) { people("A", "B", *by); by.forEach { tie("A" to it, "B" to it) }; calm() }
    private fun seekBoth(a: String = "A", b: String = "B") { p(a).passer.seek(b); p(b).passer.seek(a); calm() }
    private fun bytes(n: Int) = dice.nextBytes(n)
    private fun packet(kind: Byte, name: String, rest: ByteArray = ByteArray(0)): ByteBuffer = ByteBuffer.wrap(byteArrayOf(kind, name.length.toByte(), *name.toByteArray(), *rest))

    /** Both say something, and it arrives as it was. Each port only knows where WebRTC is after WebRTC has spoken to it. */
    private fun exchange(a: Web, b: Web, x: String = "A", y: String = "B", sizes: List<Int> = listOf(1, 160, 1_200)) {
        b.send(p(y).at(x), byteArrayOf(9)); a.send(p(x).at(y), byteArrayOf(8)); calm()
        a.empty(); b.empty()
        for (n in sizes) {
            clock.addAndGet(100)
            val one = bytes(n); a.send(p(x).at(y), one); assertArrayEquals("$x to $y, $n bytes", one, b.next())
            val two = bytes(n); b.send(p(y).at(x), two); assertArrayEquals("$y to $x, $n bytes", two, a.next())
        }
    }

    private fun carriedBy(who: String?) { assertEquals(who, p("A").by("B")); assertEquals(who, p("B").by("A")) }
    private fun threads(n: Int, why: String) {
        fun now() = Thread.getAllStackTraces().keys.count { it.name == "passer" && it.isAlive }
        val end = System.nanoTime() + 5_000_000_000
        while (now() != n && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(why, n, now())
    }
    private fun clear() { phones.values.forEach { it.passer.close() }; phones.clear(); lines.clear(); webs.forEach { it.close() }; webs.clear() }

    @After fun allIsGivenBack() { clear(); threads(0, "no thread is left over") }

    @Test fun whatOneSaysReachesTheOtherByteForByte() {
        meet("H")
        assertTrue("nobody has asked", p("H").passer.helping.value.isEmpty() && p("A").told.isEmpty())
        seekBoth()
        carriedBy("H")
        assertEquals(setOf("A" to "B"), p("H").passer.helping.value)
        val a = Web(); val b = Web()
        exchange(a, b, sizes = List(60) { listOf(1, 20, 160, 1_199, 1_400)[it % 5] })
        assertEquals("it comes from the port that WebRTC was given", p("B").at("A"), b.from)
        assertEquals("one port, told once", 1, p("A").told.size)
        assertTrue("all of it went over the third phone", p("A").sent.none { it.to == "B" } && p("B").sent.none { it.to == "A" })
        assertTrue("it says who it is from", p("H").sent.filter { it.to == "B" && it.kind == Passer.CARRY }.all { it.bytes[2] == 'A'.code.toByte() })
        p("A").passer.seek("B"); calm()
        assertEquals("asking twice changes nothing", 1, p("A").told.size)
    }

    @Test fun lostQuestionsAreAskedAgain() {
        val n = ConcurrentHashMap<String, Int>()
        loses = { a, b, kind -> n.merge("$a $b $kind", 1) { x, y -> x + y }!! <= 2 } // the first two of every kind on every line
        meet("H")
        later(8_000)
        seekBoth()
        carriedBy(null)
        later(5_000)
        carriedBy("H")
        loses = { _, _, _ -> false }
        exchange(Web(), Web())
    }

    @Test fun aLineThatLosesEveryThirdPacketIsEnough() {
        val luck = Random(3)
        meet("H"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        loses = { _, _, _ -> synchronized(luck) { luck.nextInt(3) == 0 } }
        repeat(240) { repeat(3) { a.send(p("A").at("B"), bytes(100)); b.send(p("B").at("A"), bytes(100)) }; later(250) }
        assertEquals("the way stayed for a minute", 1, p("A").told.size)
        assertEquals(1, p("B").told.size)
        carriedBy("H")
    }

    @Test fun withoutAnAnswerItIsAskedLessAndLess() {
        meet("H")
        p("H").mute = true
        seekBoth()
        later(600_000, 500)
        assertTrue(p("A").told.isEmpty())
        val n = p("A").count("H", Passer.ASK)
        assertTrue("$n questions in ten minutes", n in 20..70)
    }

    @Test fun bothSeekAtOnceAndMeetAtTheSamePhone() {
        val all = listOf("H1", "H2", "H3", "H4", "H5"); val used = HashSet<String>()
        for (n in 1..12) {
            val x = "A$n"; val y = "B$n"
            phone(x, y, *all.toTypedArray())
            for (h in all) { val which = if (h == "H${n % 5 + 1}") 0 else dice.nextInt(3); if (which != 1) tie(x to h); if (which != 2) tie(y to h) } // some reach only one of the two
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
        meet("H")
        p("A").passer.seek("B")
        later(20_000)
        assertTrue("nobody is helped against their will", p("A").told.isEmpty() && p("B").told.isEmpty() && p("H").passer.helping.value.isEmpty())
        p("B").passer.seek("A")
        later(500)
        carriedBy("H")
    }

    @Test fun whenWhoPassesOnLeavesTheNextTakesOver() {
        meet("H1", "H2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("A").by("B")!!; val next = if (first == "H1") "H2" else "H1"
        val at = p("A").at("B")
        cut("A", first); cut("B", first); calm()
        carriedBy(next)
        assertTrue(p(first).passer.helping.value.isEmpty())
        exchange(a, b)
        assertEquals("WebRTC keeps its port", 1, p("A").told.size)
        cut("A", next); cut("B", next); calm()
        carriedBy(null)
        assertEquals("somebody else may come", at, p("A").at("B"))
        later(7_000)
        assertNull("nobody came", p("A").at("B"))
        DatagramSocket(at!!.port, HOME).close()
    }

    @Test fun whenWhoPassesOnFallsSilentTheNextTakesOver() {
        meet("H1", "H2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("A").by("B")!!; val next = if (first == "H1") "H2" else "H1"
        loses = { from, to, _ -> from == first || to == first }
        later(6_000)
        carriedBy(next)
        exchange(a, b)
        assertEquals(1, p("A").told.size)
        later(2_000)
        assertTrue("who hears nobody any more helps nobody", p(first).passer.helping.value.isEmpty())
    }

    @Test fun whenOnlyOneOfTheTwoLosesItBothMove() {
        meet("H1", "H2"); seekBoth()
        val first = p("A").by("B")!!; val next = if (first == "H1") "H2" else "H1"
        loses = { from, to, _ -> pair(from, to) == pair("B", first) }
        later(12_000)
        carriedBy(next)
        exchange(Web(), Web())
    }

    @Test fun whoDoesNotWantToIsNotUsed() {
        meet("H")
        p("H").wants = false
        seekBoth(); later(20_000)
        assertTrue(p("A").told.isEmpty() && p("B").told.isEmpty())
        assertEquals(0, p("H").count("B", Passer.YES))
        assertTrue("asked again, but not all the time", p("A").count("H", Passer.ASK) in 2..5)
        p("H").wants = true
        later(70_000)
        carriedBy("H")
    }

    @Test fun whoNoLongerWantsToSaysSoToBoth() {
        meet("H1", "H2"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val first = p("A").by("B")!!; val next = if (first == "H1") "H2" else "H1"
        p(first).wants = false
        later(1_500)
        assertEquals(1, p(first).count("A", Passer.BYE)); assertEquals(1, p(first).count("B", Passer.BYE))
        assertTrue(p(first).passer.helping.value.isEmpty())
        carriedBy(next)
        val before = p(first).count("B", Passer.CARRY)
        exchange(a, b)
        assertEquals("nothing goes through it any more", before, p(first).count("B", Passer.CARRY))
    }

    @Test fun withNobodyWhoReachesBothThereIsNoWay() {
        people("A", "B", "H1", "H2")
        tie("A" to "H1", "B" to "H2", "H1" to "H2")
        calm(); seekBoth(); later(30_000)
        assertTrue(p("A").told.isEmpty() && p("B").told.isEmpty())
        assertTrue("nothing is passed on twice", phones.values.all { it.passer.helping.value.isEmpty() })
        tie("B" to "H1"); later(500)
        carriedBy("H1")
    }

    @Test fun whoIsReachedThroughSomebodyIsNotReached() {
        people("A", "B", "C", "H")
        tie("A" to "H", "B" to "H", "A" to "C")
        calm(); seekBoth(); calm()
        carriedBy("H")
        tie("A" to "B") // their connection stands now, through H
        calm(); seekBoth("C", "B"); later(20_000)
        assertTrue("A passes nothing on to somebody it only reaches through H", p("A").passer.helping.value.isEmpty() && p("C").told.isEmpty())
        assertTrue("and says nothing on that way", p("A").sent.none { it.to == "B" })
        p("A").passer.drop("B"); p("B").passer.drop("A") // now they reach each other by themselves
        later(70_000)
        assertEquals("A", p("C").by("B")); assertEquals("A", p("B").by("C"))
        assertTrue(p("H").passer.helping.value.isEmpty())
    }

    /** Three times as much as fits, for twenty seconds, in both directions at once. */
    @Test fun theLimitHoldsInEachDirection() {
        meet("H"); seekBoth()
        repeat(80) {
            repeat(28) { p("H").passer.arrived("A", packet(Passer.CARRY, "B", ByteArray(1_000))); p("H").passer.arrived("B", packet(Passer.CARRY, "A", ByteArray(1_000))) }
            later(250)
        }
        for (to in listOf("A", "B")) { val n = p("H").carriedBytes(to); assertTrue("$n bytes to $to", n in Passer.RATE * 18..Passer.RATE * 21) }
    }

    @Test fun whenItIsTooMuchTheVoiceGoesFirst() {
        meet("H"); seekBoth()
        repeat(80) {
            repeat(12) { repeat(2) { p("H").passer.arrived("A", packet(Passer.CARRY, "B", ByteArray(1_100))) }; p("H").passer.arrived("A", packet(Passer.CARRY, "B", ByteArray(160))) }
            later(250)
        }
        assertEquals("every packet of the voice", 80 * 12, p("H").sent.count { it.to == "B" && it.bytes.size == 163 })
        assertTrue(p("H").carriedBytes("B") <= Passer.RATE * 21)
    }

    @Test fun onePhoneHelpsTwoPairsAndNotAThird() {
        people("A", "B", "C", "D", "E", "F", "H")
        for (x in listOf("A", "B", "C", "D", "E", "F")) tie(x to "H")
        calm(); seekBoth(); seekBoth("C", "D"); seekBoth("E", "F"); later(3_000)
        assertEquals(setOf("A" to "B", "C" to "D"), p("H").passer.helping.value)
        assertTrue("they are told", p("H").count("E", Passer.NO) > 0 && p("H").count("F", Passer.NO) > 0)
        assertTrue(p("E").told.isEmpty() && p("F").told.isEmpty())
        exchange(Web(), Web()); exchange(Web(), Web(), "C", "D")
        p("A").passer.drop("B"); p("B").passer.drop("A")
        later(30_000)
        assertEquals("the place is free again", setOf("C" to "D", "E" to "F"), p("H").passer.helping.value)
    }

    @Test fun brokenAndForgedPacketsChangeNothing() {
        meet("H"); people("C"); tie("C" to "H", "C" to "B"); calm(); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        repeat(3_000) { i ->
            p("H").passer.arrived(if (i % 2 == 0) "A" else "C", ByteBuffer.wrap(bytes(dice.nextInt(3_000))))
            if (i % 100 == 0) calm(1)
        }
        for (kind in 0..9) for (rest in listOf(byteArrayOf(), byteArrayOf(0), byteArrayOf(1), byteArrayOf(1, 90), byteArrayOf(100, 65), byteArrayOf(-1, 65))) p("B").passer.arrived("H", ByteBuffer.wrap(byteArrayOf(kind.toByte(), *rest)))
        calm()
        carriedBy("H")
        val before = p("H").count("B", Passer.CARRY)
        val junk = bytes(50)
        p("H").passer.arrived("C", packet(Passer.CARRY, "B", junk)) // C and B have asked for nothing
        p("H").passer.arrived("C", packet(Passer.BYE, "B"))
        p("B").passer.arrived("C", packet(Passer.CARRY, "A", junk)) // not from whom B is helped by
        p("B").passer.arrived("C", packet(Passer.BYE, "A"))
        p("B").passer.arrived("C", packet(Passer.YES, "A", byteArrayOf(1)))
        p("B").passer.arrived("H", packet(Passer.CARRY, "A", ByteArray(1_401)))
        calm()
        assertEquals(before, p("H").count("B", Passer.CARRY))
        assertEquals("nothing of it reaches WebRTC", 0, b.empty())
        a.send(p("A").at("B"), ByteArray(1_401)); calm()
        assertEquals("too large", 0, b.empty())
        carriedBy("H")
        exchange(a, b)
    }

    @Test fun whoIsNotInTheCallIsNeverServed() {
        people("A", "H", "X")
        tie("A" to "H")
        lines += pair("H", "X") // H could be reached, but the call has never named X
        p("X").passer.changed("H"); p("X").passer.seek("A"); p("A").passer.seek("X")
        p("H").passer.arrived("X", packet(Passer.ASK, "A"))
        later(20_000)
        assertTrue("X gets no word", p("H").sent.none { it.to == "X" })
        assertTrue("and nobody a way to X", p("H").count("A", Passer.NO) > 0 && p("A").told.isEmpty() && p("X").told.isEmpty())
        assertTrue(p("H").passer.helping.value.isEmpty())
    }

    @Test fun aPacketFromAnotherAddressIsDropped() {
        meet("H"); seekBoth()
        val a = Web(); val b = Web(); val other = Web(STRANGER)
        exchange(a, b)
        val before = p("A").count("H", Passer.CARRY)
        repeat(20) { other.send(p("A").at("B"), bytes(200)) }
        calm()
        assertEquals("nothing of it goes on", before, p("A").count("H", Passer.CARRY))
        assertEquals(0, b.empty())
        exchange(a, b)
        assertEquals("and nothing goes there", 0, other.empty())
    }

    @Test fun anAnswerGoesToThePortThatAsked() {
        people("A") { listOf(HOME, SECOND) }; people("B", "H"); tie("A" to "H", "B" to "H"); calm(); seekBoth()
        val a1 = Web(HOME); val a2 = Web(SECOND); val b = Web()
        fun words(kind: Int, id: Long): ByteArray = ByteBuffer.allocate(20).putShort(kind.toShort()).putShort(0).putInt(0x2112A442).putInt(5).putLong(id).array()
        exchange(a1, b)
        a1.send(p("A").at("B"), words(1, 11)); a2.send(p("A").at("B"), words(1, 22))
        b.next(); b.next()
        b.send(p("B").at("A"), words(0x101, 22)); b.send(p("B").at("A"), words(0x101, 11))
        assertArrayEquals(words(0x101, 11), a1.next()); assertArrayEquals(words(0x101, 22), a2.next())
        a2.send(p("A").at("B"), bytes(100)); b.next() // the sound comes from the second network now
        val back = bytes(100); b.send(p("B").at("A"), back)
        assertArrayEquals(back, a2.next())
        assertEquals("each only got its own", 0, a1.empty())
    }

    @Test fun thePortFollowsTheNetwork() {
        var mine = listOf(HOME)
        people("A") { mine }; people("B", "H"); tie("A" to "H", "B" to "H"); calm(); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val at = p("A").at("B")!!
        mine = listOf(SECOND); later(2_500)
        assertEquals(SECOND, p("A").at("B")!!.address)
        DatagramSocket(at.port, HOME).close() // the old one is given back
        exchange(Web(SECOND), b)
        mine = emptyList(); later(2_500)
        assertNull("no address at all", p("A").at("B")); assertNull(p("A").by("B"))
        mine = listOf(HOME); later(2_500)
        assertEquals(HOME, p("A").at("B")!!.address)
        exchange(a, b)
        assertEquals("the other end noticed nothing", 1, p("B").told.size)
    }

    @Test fun aPhoneWithoutAnAddressSaysSo() {
        var mine: List<InetAddress>? = emptyList()
        people("A") { mine ?: error("Android does not say it") }; people("B", "H"); tie("A" to "H", "B" to "H"); calm(); seekBoth(); later(5_000)
        assertEquals(listOf<Pair<String, InetSocketAddress?>>("B" to null), p("A").told.toList())
        mine = null; later(5_000)
        assertEquals(1, p("A").told.size)
        mine = listOf(HOME); later(2_500)
        assertNotNull(p("A").at("B"))
        exchange(Web(), Web())
    }

    @Test fun theAddressesOfThisComputer() {
        val all = ownAddresses()
        assertTrue("$all", all.none { it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress })
        assertEquals("the older kind first", all.sortedBy { it !is Inet4Address }, all)
        assumeTrue("a computer with a network", all.isNotEmpty())
        people("A", "B", "H") { ownAddresses() }; tie("A" to "H", "B" to "H"); calm(); seekBoth()
        val at = p("A").at("B")!!.address
        assertTrue(at in all)
        exchange(Web(at), Web(at))
    }

    @Test fun whenWebrtcIsNotHeardTheOtherKindOfAddressIsTried() {
        assumeTrue("a computer with both kinds", runCatching { DatagramSocket(0, SIX).close() }.isSuccess)
        people("A") { listOf(HOME, SIX) }; people("B", "H"); tie("A" to "H", "B" to "H"); calm(); seekBoth()
        assertEquals(HOME, p("A").at("B")!!.address)
        later(11_000)
        assertEquals(SIX, p("A").at("B")!!.address)
        exchange(Web(SIX), Web())
        later(60_000)
        assertEquals("heard there it stays", 2, p("A").told.size)
    }

    @Test fun anOlderAppIsNotPestered() {
        people("A", "B", "H"); p("H").mute = true
        tie("A" to "H", "B" to "H")
        later(600_000, 1_000)
        assertTrue("${p("A").sent.size} hellos", p("A").sent.size in 5..7)
        seekBoth(); later(600_000, 1_000)
        assertTrue("it is asked for nothing", p("A").sent.all { it.kind == Passer.HELLO } && p("A").sent.size <= 14)
        assertTrue(p("A").told.isEmpty())
    }

    @Test fun whoIsDroppedCanBeSoughtAgain() {
        meet("H"); seekBoth()
        val a = Web(); val b = Web()
        exchange(a, b)
        val at = p("A").at("B")!!
        p("A").passer.drop("B"); calm()
        assertNull(p("A").at("B")); carriedBy(null)
        assertTrue(p("H").passer.helping.value.isEmpty())
        DatagramSocket(at.port, HOME).close()
        p("A").passer.drop("B"); p("A").passer.seek("B"); later(500)
        carriedBy("H")
        assertNotEquals(null, p("A").at("B"))
        exchange(a, b)
        p("A").passer.drop("B"); p("A").passer.seek("B"); later(500) // in one breath: a new connection needs to be told again
        assertEquals(listOf(true, false, true, false, true), p("A").told.map { it.second != null })
    }

    @Test fun namesThatCannotBeAreIgnored() {
        people("A", "B"); tie("A" to "B"); calm()
        val before = p("A").sent.size
        for (x in listOf("A", "", "x".repeat(101))) { p("A").passer.seek(x); p("A").passer.changed(x); p("A").passer.drop(x) }
        later(5_000)
        assertEquals(before, p("A").sent.size)
        assertTrue(p("A").told.isEmpty())
    }

    @Test fun aLineThatBreaksWhileSendingEndsNothing() {
        meet("H")
        p("A").breaks = true
        seekBoth(); later(4_000)
        carriedBy(null)
        p("A").breaks = false; later(10_000)
        carriedBy("H")
        exchange(Web(), Web())
        p("H").breaks = true; later(2_000); p("H").breaks = false; later(3_000)
        carriedBy("H")
    }

    @Test fun aFloodNeedsNoMoreRoomAndNoMoreThreads() {
        meet("H"); seekBoth()
        val many = List(4) { n -> thread { repeat(50_000) { p("H").passer.arrived(if (n % 2 == 0) "A" else "stranger $n $it", packet(Passer.CARRY, "B", ByteArray(1_400))) } } }
        many.forEach { it.join() }
        calm()
        threads(3, "one for each phone")
        assertTrue("the clock stood still: only what may come at once", p("H").carriedBytes("B") <= 18_750)
        later(3_000)
        carriedBy("H")
        exchange(Web(), Web())
    }

    @Test fun closingGivesEverythingBackAndTellsTheOthers() {
        meet("H"); seekBoth()
        val a = Web()
        exchange(a, Web())
        val at = p("A").at("B")!!
        p("H").passer.close()
        assertEquals(1, p("H").count("A", Passer.BYE)); assertEquals(1, p("H").count("B", Passer.BYE))
        assertTrue(p("H").passer.helping.value.isEmpty())
        calm()
        carriedBy(null)
        threads(2, "only its own thread has ended")
        p("A").passer.close()
        DatagramSocket(at.port, HOME).close()
        threads(1, "and that of A")
        val sent = p("A").sent.size; val told = p("A").told.size
        p("A").passer.run { seek("H"); drop("B"); changed("H"); arrived("H", packet(Passer.ASK, "B")); close(); look() }
        assertEquals(sent, p("A").sent.size); assertEquals(told, p("A").told.size)
    }

    @Test fun callsFromManyThreadsAtOnce() {
        meet("H1", "H2")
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
        assertNotNull(p("A").by("B")); carriedBy(p("A").by("B"))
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
