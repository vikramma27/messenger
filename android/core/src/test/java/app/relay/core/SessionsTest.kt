package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two phones that start encrypted sessions with each other at awkward moments. Which of two sessions wins is as good as chance, so every
 * case is played several times.
 */
@RunWith(RobolectricTestRunner::class)
class SessionsTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    private val faults = AtomicInteger()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { p -> phones += p; p.e.onFault = { faults.incrementAndGet(); println("FAULT on ${p.name}: $it") } }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); quiet(a, b); return a to b }
    private suspend fun quiet(vararg all: Phone) = until("nothing waits") { all.all { it.e.dao.outboxFlow().first() == 0 } }
    private suspend fun Phone.tells(other: Phone, what: String) { e.chats.send(other.id, what); until("$what arrives") { other.text(id).any { it.body == what } } }

    /** The one keeps writing under its own session after the other has started a new one. */
    @Test fun aSessionThatLostIsStillReadable() = runBlocking {
        val (a, b) = pair()
        repeat(6) { i ->
            assertTrue(b.e.meet(a.id, emptyList())); b.tells(a, "b$i")
            assertTrue(a.e.meet(b.id, emptyList())); a.tells(b, "a$i")
            b.tells(a, "again b$i"); a.tells(b, "again a$i")
        }
        assertEquals("nothing had to be sent twice", 0, faults.get())
    }

    @Test fun bothStartAtTheSameMoment() = runBlocking {
        val (a, b) = pair()
        repeat(6) { i ->
            listOf(async { a.e.meet(b.id, emptyList()) }, async { b.e.meet(a.id, emptyList()) }).awaitAll()
            listOf(async { a.tells(b, "a$i") }, async { b.tells(a, "b$i") }).awaitAll()
            a.tells(b, "then a$i"); b.tells(a, "then b$i")
        }
        assertEquals(0, faults.get())
    }

    /** The key that a new session needs is gone on the other phone: the message comes with the second try, whoever's session wins. */
    @Test fun aMessageNobodyCanOpenComesAgainUnderANewSession() = runBlocking {
        val (a, b) = pair()
        repeat(4) { i ->
            b.e.meet(a.id, emptyList())
            a.e.tx { keys(Crypto.Type.KYBER_ONCE).minOf { it.id }.let { dropKey(Crypto.Type.KYBER_ONCE, it) } } // the service gives them out in their order
            b.tells(a, "b$i")
            until("no gap stays") { a.e.dao.latest(b.id, 100).none { it.message.kind == MessageKind.LOST } }
            quiet(a, b)
        }
        assertTrue("the case did happen", faults.get() >= 4)
    }

    /** The library ends a session by itself when two phones keep using different ones. Then the next message starts a new one. */
    @Test fun aSessionTheLibraryEndedDoesNotStopTheSending() = runBlocking {
        val (a, b) = pair()
        val c = person("Contact"); befriend(a, c); quiet(a, c)
        a.e.tx { devices(b.id).forEach { a.e.crypto.renew(b.id, it.device); assertTrue(!a.e.crypto.ready(b.id, it.device)) } }
        a.tells(b, "one"); a.tells(c, "two"); b.tells(a, "three")
        assertEquals(0, faults.get())
    }

    /** The first thing a newly linked phone sends is on the person's other phone too, however quick they are. */
    @Test fun aNewPhoneKnowsTheOthersBeforeItSends() = runBlocking {
        val (a, b) = pair()
        val n = Phone("Tablet").also { phones += it; it.e.wanted.value = false }
        coroutineScope {
            val code = a.e.account.openLink()
            val joining = async { n.e.account.link(code) {} }
            val who = a.e.account.awaitNewcomer(code)!!
            a.e.account.admit(code, who, history = true)
            joining.await()
        }
        n.e.chats.send(b.id, "from the tablet") // before it was ever connected
        n.e.wanted.value = true; n.online()
        until("there") { b.text(a.id).any { it.body == "from the tablet" } }
        until("the other phone files a copy") { a.text(b.id).any { it.body == "from the tablet" && it.mine } }
    }
}
