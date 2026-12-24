package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** People at the edges: blocking, removing, invitations, a linked phone that loses its connection half way. */
@RunWith(RobolectricTestRunner::class)
class PeopleEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }

    @Test fun aBlockedAdminStillChangesWhoIsInTheGroup() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("the group is there") { c.e.dao.chat(g) != null && c.e.tx { members(g) }.size == 3 }
        c.e.chats.block(a.id, true)
        a.e.chats.removePerson(g, b.id)
        until("who was removed is out, also for who blocked the admin") { b.id !in c.e.tx { members(g) } }
    }

    @Test fun aRemovedContactsChatStaysReadable() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.send(a.id, "hello")
        until("arrives") { a.text(b.id).any { it.body == "hello" } }
        a.e.chats.remove(b.id)
        assertNotNull("the chat stays, as the question promised", a.e.dao.chat(b.id))
        assertTrue(a.text(b.id).any { it.body == "hello" })
        assertEquals(Bond.STRANGER, a.e.dao.contact(b.id)!!.bond)
    }

    @Test fun unblockingAContactKeepsTheFriendship() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.block(a.id, true)
        assertEquals(Bond.BLOCKED, b.e.dao.contact(a.id)!!.bond)
        b.e.chats.block(a.id, false)
        assertEquals(Bond.FRIEND, b.e.dao.contact(a.id)!!.bond)
        a.e.chats.send(b.id, "after")
        until("they can write again") { b.text(a.id).any { it.body == "after" } }
    }

    @Test fun anInvitationConnectsOnePersonOnly() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        val code = a.e.account.friendCode(door = false)
        b.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("the first one is connected") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        c.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("the second one is a request") { a.e.dao.contact(c.id)?.bond == Bond.ASKING }
    }

    @Test fun aLinkedPhoneGetsItsChatsAfterABreak() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.send(a.id, "before")
        until("arrives") { a.text(b.id).any { it.body == "before" } }
        val n = Phone("Tablet").also { phones += it }
        n.e.account.beforeHandOver = { throw java.io.IOException("the connection broke") }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await()
        assertTrue("nothing came yet", n.text(b.id).isEmpty())
        n.down(); n.up() // the app was closed and opened again
        until("the chats come with the next connection") { n.text(b.id).any { it.body == "before" } }
        assertEquals(null, n.e.tx { kv(Accounts.HANDING) })
    }
}
