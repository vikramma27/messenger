package app.relay.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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

/** Joining a group with its link: asked, let in by an admin; a new link and switching it off. */
@RunWith(RobolectricTestRunner::class)
class JoinTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }

    /** What a person gets: the link as it is shared, read back by their phone. */
    private fun shared(i: Invite) = requireNotNull(Invite.parse(i.message("Wagtongue").substringAfter(": "), "wagtongue"))

    @Test fun anAdminLetsInWhoAskedWithTheLink() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Family group", listOf(c.id))
        until("the group is there") { c.e.dao.chat(g) != null }
        assertEquals("being added counts like a message", 1, c.e.dao.chat(g)!!.unread)
        val b = person("Guest") // knows nobody in the group

        val i = shared(a.e.joins.make(g))
        assertEquals(g, i.group); assertEquals("Family group", i.title)
        b.e.joins.ask(i, "From the school")
        until("the admin sees who asks") { a.e.joins.asking(g).first().singleOrNull()?.let { it.who == b.id && it.note == "From the school" } == true }
        assertTrue("and is told in the group", a.e.dao.latest(g, 50).any { it.message.kind == MessageKind.NOTICE && "joinAsk" in it.message.extra })
        assertEquals("which counts like a message: somebody waits", 1, a.e.dao.chat(g)!!.unread)
        assertNull("not in before an admin lets them in", b.e.dao.chat(g))

        a.e.joins.approve(g, b.id)
        until("in the group") { b.e.dao.chat(g)?.left == false }
        assertTrue(a.e.joins.asking(g).first().isEmpty())
        b.e.chats.send(g, "hello all")
        until("the others read it") { c.text(g).any { it.body == "hello all" } && a.text(g).any { it.body == "hello all" } }
        assertNull("nothing is waited for any more", b.e.tx { kv(Joins.WAIT + g) })
    }

    @Test fun aGroupLinkOpenedBeforeHavingAnAccountAsksAfterwards() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Family group", listOf(c.id))
        val i = shared(a.e.joins.make(g))
        val b = Phone("Guest phone").also { phones += it; it.e.account.join(i, "guest", "Guest"); it.online() }
        until("the admin sees who asks") { a.e.joins.asking(g).first().singleOrNull()?.who == b.id }
        a.e.joins.approve(g, b.id)
        until("in the group") { b.e.dao.chat(g)?.left == false }
    }

    @Test fun aNewLinkEndsTheOldOneAndALinkCanBeSwitchedOff() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Family group", listOf(c.id))
        val b = person("Guest"); val d = person("Player")

        val old = shared(a.e.joins.make(g))
        val new = shared(a.e.joins.make(g, renew = true))
        assertTrue(old.secret != new.secret)
        b.e.joins.ask(old)
        d.e.joins.ask(new)
        until("the new link works") { a.e.joins.asking(g).first().any { it.who == d.id } }
        delay(1_500)
        assertTrue("the old one does not", a.e.joins.asking(g).first().none { it.who == b.id })

        a.e.joins.decline(g, d.id)
        assertTrue(a.e.joins.asking(g).first().isEmpty())

        a.e.joins.stop(g)
        assertNull("switched off", a.e.joins.link(g).first())
        d.e.joins.ask(new)
        delay(1_500)
        assertTrue("a switched off link lets nobody ask", a.e.joins.asking(g).first().isEmpty())
        assertNull(d.e.dao.chat(g))
        a.e.joins.make(g)
        assertNotNull("a new one can be made", a.e.joins.link(g).first())
    }

    @Test fun onlyAnAdminMakesALink() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Family group", listOf(c.id))
        until("the group is there") { c.e.dao.chat(g) != null }
        val x = runCatching { c.e.joins.make(g) }.exceptionOrNull()
        assertEquals("admin_only", x?.message)
    }
}
