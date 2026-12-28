package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Reactions to own messages wait until somebody has seen them on this phone: each once, with what it is at last. */
@RunWith(RobolectricTestRunner::class)
class UnseenTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun Phone.waits(chat: String) = e.chats.unseen(chat).first()
    private suspend fun Phone.signs(chat: String) = waits(chat).map { it.emoji }
    private suspend fun Phone.reacts(guid: String, emoji: String?) { until("the message is there") { e.dao.message(guid) != null }; e.chats.react(e.dao.message(guid)!!, emoji) }
    private suspend fun Phone.kept() = e.tx { kvStarting("felt/") }.size

    @Test fun theyWaitInTheirOrderAndAreSeenOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val one = a.e.chats.send(b.id, "One"); val two = a.e.chats.send(b.id, "Two"); val theirs = b.e.chats.send(a.id, "Theirs")
        b.reacts(two, "👍"); until("the first") { a.signs(b.id) == listOf("👍") }
        delay(5); b.reacts(one, "😂"); until("both, in the order in which they came") { a.signs(b.id) == listOf("👍", "😂") }
        a.reacts(theirs, "❤"); until("it is there") { b.signs(a.id) == listOf("❤") }
        assertEquals("one's own is nothing to wait for", listOf("👍", "😂"), a.signs(b.id))
        assertTrue("nobody else's chat", a.waits("somebody").isEmpty())

        val all = a.waits(b.id)
        assertEquals(listOf(two), a.e.chats.seen(all.take(1)).map { it.guid })
        assertEquals("only what was seen is gone", listOf("😂"), a.signs(b.id))
        assertTrue("never again", a.e.chats.seen(all.take(1)).isEmpty())
        a.e.chats.seen(a.waits(b.id)); assertTrue(a.waits(b.id).isEmpty()); assertEquals("nothing is left behind", 0, a.kept())
        assertEquals("the reactions themselves stay", 1, a.e.dao.messageFlow(one).first()!!.reactions.size)
    }

    @Test fun changedTakenBackAndDeleted() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val one = a.e.chats.send(b.id, "One"); val two = a.e.chats.send(b.id, "Two"); val three = a.e.chats.send(b.id, "Three")
        b.reacts(one, "👍"); until("there") { a.signs(b.id) == listOf("👍") }
        val before = a.waits(b.id)
        delay(5); b.reacts(one, "😮"); until("only the last") { a.signs(b.id) == listOf("😮") }
        assertTrue("what was about to be shown has just changed: the new one waits", a.e.chats.seen(before).isEmpty()); assertEquals(listOf("😮"), a.signs(b.id))
        b.reacts(one, null); until("taken back") { a.waits(b.id).isEmpty() }; assertEquals(0, a.kept())

        b.reacts(two, "👍"); b.reacts(three, "🙏"); until("two again") { a.signs(b.id).size == 2 }
        a.e.chats.delete(listOf(a.e.dao.message(two)!!), everywhere = true); until("deleted for everybody") { a.signs(b.id) == listOf("🙏") }
        a.e.chats.delete(listOf(a.e.dao.message(three)!!), everywhere = false)
        val late = Unseen(b.id, three, b.id, "", a.e.tx { kvStarting("felt/") }.single().v.decodeToString().toLong())
        assertTrue("deleted only here, and not gone for good yet: nothing", a.e.chats.seen(listOf(late)).isEmpty())

        val four = a.e.chats.send(b.id, "Four"); b.reacts(four, "👍"); until("one more") { a.signs(b.id) == listOf("👍") }
        a.e.chats.clear(b.id, false); until("the chat was emptied") { a.waits(b.id).isEmpty() }; assertEquals(0, a.kept())
    }

    /** What was seen and is changed afterwards has its moment again; the same sign once more has not. */
    @Test fun anotherSignIsNewAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val one = a.e.chats.send(b.id, "One")
        b.reacts(one, "👍"); until("there") { a.signs(b.id) == listOf("👍") }; a.e.chats.seen(a.waits(b.id))
        b.reacts(one, "👍"); val mark = b.e.chats.send(a.id, "After it"); until("what came after it is here") { a.e.dao.message(mark) != null }
        assertTrue("the same one", a.waits(b.id).isEmpty())
        b.reacts(one, "🎉"); until("another one") { a.signs(b.id) == listOf("🎉") }
    }

    @Test fun severalPeopleInAGroup() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Weavers", listOf(b.id, c.id)); val one = a.e.chats.send(g, "Who comes along?")
        b.reacts(one, "👍"); until("one") { a.waits(g).size == 1 }; delay(5); c.reacts(one, "👍"); until("two people") { a.waits(g).map { it.who } == listOf(b.id, c.id) }
        assertTrue("the chat with one of them has nothing", a.waits(b.id).isEmpty())
        delay(300); assertTrue("the others have nothing to be told", b.waits(g).isEmpty() && c.waits(g).isEmpty())
    }

    /** What one does on one's own other phone is no news; what somebody else does waits on each phone until it was seen there. */
    @Test fun theOwnOtherPhone() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = Phone("Host tablet").also { phones += it }
        coroutineScope { val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }; a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await() }
        until("the other phone is there") { n.e.online.value == Online.ON }
        val one = a.e.chats.send(b.id, "One")
        n.reacts(one, "👍"); until("it is known here") { a.e.dao.messageFlow(one).first()!!.reactions.size == 1 }
        assertTrue("nothing to be shown", a.waits(b.id).isEmpty() && n.waits(b.id).isEmpty())
        b.reacts(one, "😂"); until("on both phones") { a.signs(b.id) == listOf("😂") && n.signs(b.id) == listOf("😂") }
        a.e.chats.seen(a.waits(b.id)); assertEquals("each phone has its own eyes", listOf("😂"), n.signs(b.id))
    }
}
