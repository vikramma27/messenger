package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The service no longer knows an account: a new one with the same identity, and the contacts follow by themselves. */
@RunWith(RobolectricTestRunner::class)
class MovedTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun moved(p: Phone, chat: String) = p.e.dao.latest(chat, 50).any { it.message.kind == MessageKind.NOTICE && "\"moved\"" in it.message.extra }

    @Test fun anAccountTheServiceLostOpensAgainWithItsChatsAndTheContactsFollow() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("the group is there") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        a.e.chats.send(b.id, "before")
        until("arrives") { b.text(a.id).any { it.body == "before" } }
        val old = a.id

        a.e.net().deleteAccount() // as if the service had lost it
        until("signed out", 40) { a.e.signedOut.value > 0 }
        assertEquals(true, a.e.account.accountGone())
        val m = a.e.account.reopen()
        assertTrue("a new account", m.id != old)
        assertEquals("the chats stay", "before", a.text(b.id).single().body)
        assertTrue("and say so", moved(a, b.id))

        until("the contact follows by itself", 40) { b.e.dao.chat(m.id) != null && b.e.dao.chat(old) == null }
        assertEquals("in the old chat", "before", b.text(m.id).single().body)
        assertTrue("with a line that says so", moved(b, m.id))
        b.e.chats.send(m.id, "after")
        until("both ways") { a.text(b.id).any { it.body == "after" } }

        until("the group follows too", 40) { m.id in c.e.tx { members(g) } && old !in c.e.tx { members(g) } }
        a.e.chats.send(g, "still here")
        until("in the group") { c.text(g).any { it.body == "still here" } }
    }

    @Test fun aStrangerCannotTakeAChatOver() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val x = person("Player") // knows the old account's id, not its identity key
        val old = a.id
        a.e.net().deleteAccount()
        until("gone") { !x.e.net().known(old) }
        assertTrue(x.e.meet(b.id, emptyList()))
        val sig = x.e.tx { x.e.crypto.signMove(a.id, x.id) }.b64()
        x.e.tx { with(x.e) { post(Moved(a.id, sig), listOf(b.id)) } }
        delay(2_500)
        assertNotNull("the chat stays where it was", b.e.dao.chat(a.id))
        assertNull(b.e.dao.chat(x.id))
        assertTrue(b.e.tx { kvStarting(Moves.PENDING) }.isEmpty())
    }

    @Test fun aPhoneRemovedFromAnAccountThatStillExistsCannotOpenANewOne() = runBlocking {
        val a = person("Host")
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await()
        n.online()
        a.e.account.removeDevice(n.e.me.value!!.device)
        until("signed out") { n.e.signedOut.value > 0 }
        assertEquals(false, n.e.account.accountGone())
        assertEquals("still_there", runCatching { n.e.account.reopen() }.exceptionOrNull()?.message)
    }
}
