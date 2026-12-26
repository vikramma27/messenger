package app.relay.core

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Two real engines over the real service, one of them asleep with its line closed: the service wakes it through a
 * stand-in for Google, at most once until it comes, and what waited arrives in order once it opens its line.
 */
@RunWith(RobolectricTestRunner::class)
class WakeTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String, handle: String = name.lowercase()) = relay.join(name, handle).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }

    /** As the app does it with Google: tells the service where it can be woken, then closes its line. */
    private suspend fun asleep(p: Phone, address: String) {
        p.e.wakeAt(address)
        p.e.wanted.value = false
        until("the line is closed") { p.e.online.value == Online.OFF }
    }

    /** As the app does it when Google wakes it. */
    private fun woken(p: Phone) { p.e.wanted.value = true; p.e.kick() }

    private fun quietFor(ms: Long) = Thread.sleep(ms)

    @Test fun aMessageWakesASleepingPhoneOnceAndEverythingArrivesInOrder() = runBlocking {
        val (a, b) = pair()
        asleep(b, "address-guest-one")
        for (w in listOf("one", "two", "three")) a.e.chats.send(b.id, w)
        until("woken") { relay.wakes().isNotEmpty() }
        quietFor(1_500)
        assertEquals("one wake-up for three messages", listOf("address-guest-one"), relay.wakes())
        assertTrue("nothing came over a closed line", b.text(a.id).isEmpty())
        woken(b)
        until("all three arrive") { b.text(a.id).map { it.body } == listOf("one", "two", "three") }
        until("caught up") { b.e.caughtUp.value }
        assertEquals("the service says it can wake this phone", true, b.e.wakeKnown.value)
    }

    @Test fun signalsThatShowNothingNeverWake() = runBlocking {
        val (a, b) = pair()
        b.e.chats.send(a.id, "hello")
        until("it arrives") { a.text(b.id).isNotEmpty() }
        until("delivered") { b.e.dao.message(b.text(a.id).single().guid)!!.state == SendState.DELIVERED }
        asleep(b, "address-guest-two")
        a.e.chats.read(b.id) // read marks
        a.e.chats.typing(b.id, true) // typing
        a.e.chats.hereIAm(listOf(b.id), online = false) // status
        quietFor(3_000)
        assertEquals("read marks, typing and status do not wake", emptyList<String>(), relay.wakes())
        a.e.chats.send(b.id, "now a message")
        until("woken for a message") { relay.wakes() == listOf("address-guest-two") }
    }

    @Test fun aCallWakesAndItsEndArrivesWithIt() = runBlocking {
        val (a, b) = pair()
        asleep(b, "address-guest-three")
        a.e.express(listOf(b.id), CallSignal("call-one", "ring"))
        until("woken for the call") { relay.wakes().isNotEmpty() }
        a.e.express(listOf(b.id), CallSignal("call-one", "hangup")) // cancelled before the phone came
        quietFor(1_000)
        assertEquals("no second wake-up for the end of the call", listOf("address-guest-three"), relay.wakes())
        val seen = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(20_000) { b.e.events.filterIsInstance<Event.Call>().map { it.signal.what }.take(2).toList() } }
        woken(b)
        assertEquals("the ring and its end, in order: the app stops ringing", listOf("ring", "hangup"), seen.await())
    }

    @Test fun aGroupMessageWakesEverySleepingMemberOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Table", listOf(b.id, c.id))
        until("both are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        asleep(b, "address-guest-four")
        asleep(c, "address-player-four")
        repeat(3) { a.e.chats.send(g, "group message $it") }
        until("both woken") { relay.wakes().toSet() == setOf("address-guest-four", "address-player-four") }
        quietFor(1_500)
        assertEquals("once each", 2, relay.wakes().size)
        woken(b); woken(c)
        until("it arrives at both") { b.text(g).size == 3 && c.text(g).size == 3 }
    }

    @Test fun anAddressGoogleDoesNotKnowIsRefused() = runBlocking {
        val (_, b) = pair()
        val x = runCatching { b.e.wakeAt("dead-address-five") }.exceptionOrNull()
        assertEquals("refused with a reason", "address", (x as? Refused)?.code)
        b.e.wakeAt("address-guest-five")
        again(b)
        assertEquals("known once it was taken", true, b.e.wakeKnown.value)
        b.e.wakeAt(null) // the person chose "Without Google"
        again(b)
        assertEquals("forgotten on request", false, b.e.wakeKnown.value)
    }

    /**
     * Android froze the app or cut its network: the service has noticed, the phone has not. The wake-up must not be answered with "I am connected".
     * Several times: whether the new line comes in time hung on what the phone was just asking when the old one died.
     */
    @Test fun aWakeUpOverALineThatDiedUnnoticedOpensANewOne() = runBlocking {
        val a = person("Host")
        for (n in 1..4) Wire(relay).use { wire ->
            val b = Phone("Guest phone $n").also { phones += it }
            b.e.account.join(wire.door(), "guest_$n", "Guest"); b.online()
            befriend(a, b)
            b.e.wakeAt("address-guest-wire-$n")
            until("caught up") { b.e.caughtUp.value }
            wire.die()
            a.e.chats.send(b.id, "are you there")
            until("the service has noticed and asks Google") { "address-guest-wire-$n" in relay.wakes() }
            assertEquals("the phone still believes in its line", Online.ON, b.e.online.value)
            b.e.kick() // as the app does it when Google wakes it, when it is opened and when the network changes
            until("it arrives, time $n", 15) { b.text(a.id).any { it.body == "are you there" } }
            b.e.chats.send(a.id, "here I am")
            until("and the answer goes, time $n", 15) { a.text(b.id).any { it.body == "here I am" } }
        }
    }

    /** What the phone was asking when its line died gets no answer any more: it is given up with the line, not forty seconds later. */
    @Test fun whatWasAskedOverADeadConnectionIsGivenUpWithTheLine() = runBlocking {
        Wire(relay).use { wire ->
            val b = Phone("Guest phone").also { phones += it }
            b.e.account.join(wire.door(), "guest", "Guest"); b.online()
            until("caught up") { b.e.caughtUp.value }
            b.e.net().devices() // leaves a connection open that the next question takes
            wire.die()
            val began = mono()
            val asked = async { runCatching { b.e.net().devices() } }
            kotlinx.coroutines.delay(300)
            b.e.kick()
            until("a new line", 15) { b.e.connects.value >= 2 && b.e.online.value == Online.ON }
            withTimeout(15_000) { asked.await() }
            assertTrue("after ${mono() - began} ms", mono() - began < 20_000)
            assertTrue("asked again it is answered", b.e.net().devices().devices.isNotEmpty())
        }
    }

    /** The app was frozen while it was just connecting: that attempt hangs, and would for forty seconds. The next wake-up makes a new one. */
    @Test fun aWakeUpGivesAnAttemptUpThatHangs() = runBlocking {
        Wire(relay).use { wire ->
            val b = Phone("Guest phone").also { phones += it }
            b.e.account.join(wire.door(), "guest", "Guest"); b.online()
            until("caught up") { b.e.caughtUp.value }
            wire.deaf = true
            wire.drop()
            until("it tries again and hangs") { b.e.connects.value == 1 && b.e.online.value == Online.CONNECTING }
            kotlinx.coroutines.delay(2_000)
            assertEquals("still trying", Online.CONNECTING, b.e.online.value)
            b.moved = 60_000 // the phone slept for a minute; the time limits of the attempt did not go on meanwhile
            wire.deaf = false
            b.e.kick()
            until("a new line", 15) { b.e.online.value == Online.ON }
        }
    }

    /** A phone whose line is gone and whose next attempt is a minute away, because many have failed already. */
    private suspend fun longLost(wire: Wire): Phone {
        val b = Phone("Guest phone").also { phones += it }
        b.e.account.join(wire.door(), "guest", "Guest"); b.online()
        until("caught up") { b.e.caughtUp.value }
        wire.shut = true
        until("the line is gone") { b.e.online.value == Online.OFF }
        b.e.wait = 60_000
        return b
    }

    /** The service was away for some minutes: who sat before the open app waited up to a minute and a half longer than needed. */
    @Test fun whoLooksAtTheAppDoesNotWaitAMinuteForTheNextAttempt() = runBlocking {
        Wire(relay).use { wire ->
            val b = longLost(wire)
            b.e.look(true)
            kotlinx.coroutines.delay(3_000) // one more attempt has failed; from here on it is a minute
            wire.shut = false
            until("a new line", 12) { b.e.online.value == Online.ON }
        }
    }

    /** Left for a moment and opened again: the line is asked for at once, not when the minute is over. */
    @Test fun whoComesBackToTheAppDoesNotWait() = runBlocking {
        Wire(relay).use { wire ->
            val b = longLost(wire)
            kotlinx.coroutines.delay(3_000)
            wire.shut = false
            b.e.look(true)
            until("a new line", 6) { b.e.online.value == Online.ON }
        }
    }

    /** The network came back or the app was opened, and the first attempt still failed: from there it goes on quickly, not where it had stopped. */
    @Test fun whoeverAsksForALineBeginsAnew() = runBlocking {
        Wire(relay).use { wire ->
            val b = longLost(wire)
            kotlinx.coroutines.delay(3_000)
            b.e.kick() // the network is said to be back, but for a moment longer nothing gets through
            kotlinx.coroutines.delay(700)
            wire.shut = false
            until("a new line", 12) { b.e.online.value == Online.ON }
        }
    }

    /** An attempt that gets no answer hung for forty seconds, also before somebody's eyes. */
    @Test fun anAttemptThatHangsIsGivenUpWhileSomebodyLooks() = runBlocking {
        Wire(relay).use { wire ->
            val b = Phone("Guest phone").also { phones += it }
            b.e.account.join(wire.door(), "guest", "Guest"); b.online()
            until("caught up") { b.e.caughtUp.value }
            b.e.look(true)
            wire.deaf = true
            wire.drop()
            until("it tries again and hangs") { b.e.connects.value == 1 && b.e.online.value == Online.CONNECTING }
            wire.deaf = false
            until("a new line", 24) { b.e.online.value == Online.ON }
        }
    }

    /** A service that is there and says no is not asked every few seconds, also while somebody looks: that would use up what is left of its day. */
    @Test fun aServiceThatRefusesIsLeftInPeace() = runBlocking {
        Wire(relay).use { wire ->
            val b = Phone("Guest phone").also { phones += it }
            b.e.account.join(wire.door(), "guest", "Guest"); b.online()
            until("caught up") { b.e.caughtUp.value }
            b.e.look(true)
            val turned = java.util.concurrent.atomic.AtomicInteger()
            b.e.beforeDial = { turned.incrementAndGet(); throw Refused(503, "busy") }
            wire.drop()
            until("it was refused") { turned.get() > 0 && b.e.online.value == Online.OFF }
            b.e.wait = 32_000
            kotlinx.coroutines.delay(3_000)
            val asked = turned.get()
            kotlinx.coroutines.delay(15_000)
            assertEquals("not asked again within a quarter of a minute", asked, turned.get())
            b.e.beforeDial = {}
            b.e.kick() // the person touches "Retry"
            until("a new line", 6) { b.e.online.value == Online.ON }
        }
    }

    /** … but a network that only crawls gets the time it needs: each attempt may take longer than the one before. */
    @Test fun aSlowNetworkIsNotGivenUpAgainAndAgain() = runBlocking {
        Wire(relay).use { wire ->
            val b = Phone("Guest phone").also { phones += it }
            b.e.account.join(wire.door(), "guest", "Guest"); b.online()
            until("caught up") { b.e.caughtUp.value }
            b.e.look(true)
            wire.lag = 9_000 // two or three answers are needed until the line is open
            wire.drop()
            until("the line is gone") { b.e.online.value != Online.ON }
            until("a new line", 110) { b.e.online.value == Online.ON }
        }
    }

    /** A woken phone sleeps again as soon as it is up to date. It used to wait out its eight seconds once a message had come over the open line. */
    @Test fun aMessageOnTheOpenLineLeavesThePhoneUpToDate() = runBlocking {
        val (a, b) = pair()
        until("up to date after getting to know each other") { b.e.caughtUp.value }
        repeat(3) { n ->
            a.e.chats.send(b.id, "message $n")
            until("it arrives") { b.text(a.id).any { it.body == "message $n" } }
            until("up to date again", 5) { b.e.caughtUp.value }
        }
        again(b)
        until("and after a new line", 10) { b.e.caughtUp.value }
    }

    @Test fun aLineThatLivesIsLeftAlone() = runBlocking {
        val (_, b) = pair()
        until("caught up") { b.e.caughtUp.value }
        val lines = b.e.connects.value
        repeat(5) { b.e.kick(); quietFor(100) }
        quietFor(7_000)
        assertEquals("no new line for one that answers", lines, b.e.connects.value)
        assertEquals(Online.ON, b.e.online.value)
    }

    /** Closes the line and opens it again: the service says anew whether it can wake this phone. */
    private suspend fun again(p: Phone) {
        p.e.wanted.value = false
        until("closed") { p.e.online.value == Online.OFF }
        p.e.wakeKnown.value = null
        p.e.wanted.value = true
        until("told") { p.e.wakeKnown.value != null }
    }
}
