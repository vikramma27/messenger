package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Linking a second phone when it takes long: many years of chats, a slow network, a code whose time is over, an app that is ended in the middle. */
@RunWith(RobolectricTestRunner::class)
class LinkingEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun phone(name: String) = Phone(name).also { phones += it }
    private fun Phone.count(sql: String) = e.db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    private suspend fun link(a: Phone, n: Phone) = coroutineScope {
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await(); n.online()
    }

    /** The code is good for four seconds here; the copy takes nine. */
    @Test fun aCopyMayTakeLongerThanTheCodeIsGoodFor() = runBlocking {
        relay = Relay(vars = mapOf("PAIR_LIFE_MS" to "4000"))
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "from long ago")
        a.e.account.beforeCopied = { delay(9_000) }
        val n = phone("Tablet"); link(a, n)
        until("the chats are there") { n.e.dao.message(g) != null }
    }

    /** One file may have a megabyte here; the copy has more than two. */
    @Test fun aCopyLargerThanOneFileMayBeGoesInParts() = runBlocking {
        relay = Relay(mb = 1)
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.tx { repeat(300) { add(Message(guid = newId(), chat = b.id, sender = b.id, mine = false, at = it + 1L, body = randomBytes(6_000).b64())) } }
        val n = phone("Tablet"); link(a, n)
        until("all of it", 40) { n.count("SELECT COUNT(*) FROM Message WHERE LENGTH(body)=8000") == 300 }
        until("and nothing of it stays with the service") { relay.count("blobs") == 0 }
        assertTrue("nor on the phones", (a.root.listFiles()!! + n.root.listFiles()!!).none { it.name.endsWith(".tmp") })
    }

    @Test fun aCodeWhoseTimeIsOverIsNamedAsThat() = runBlocking {
        relay = Relay(vars = mapOf("PAIR_LIFE_MS" to "2500"))
        val a = person("Host"); val n = phone("Tablet")
        val old = a.e.account.openLink(); delay(3_000)
        assertEquals("link_over", runCatching { n.e.account.link(old) {} }.exceptionOrNull()?.message)
        // The new phone was in time, but the person looked at the digits for too long.
        val code = a.e.account.openLink()
        coroutineScope {
            val joining = async { runCatching { n.e.account.link(code) {} } }
            val who = a.e.account.awaitNewcomer(code)!!
            delay(3_000)
            assertEquals("link_over", runCatching { a.e.account.admit(code, who, history = true) }.exceptionOrNull()?.message)
            assertEquals("link_late", joining.await().exceptionOrNull()?.message)
        }
        assertNull(n.e.me.value)
        assertEquals("nothing is kept for a phone that never came", 0, a.count("SELECT COUNT(*) FROM Kv WHERE k LIKE 'gap%'"))
        link(a, n)
        assertEquals("a new code works", a.id, n.id)
    }

    /** The network of the new phone is away when the answer comes, and the app on the first phone is ended meanwhile. What happens until the new one is in is not lost. */
    @Test fun whatHappensBeforeASlowNewPhoneIsInReachesIt() = runBlocking {
        relay = Relay()
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet"); val wire = Wire(relay)
        try {
            val code = a.e.account.openLink()
            coroutineScope {
                val joining = async { n.e.account.link(code.copy(server = wire.door())) {} }
                val who = a.e.account.awaitNewcomer(code)!!
                delay(500)
                wire.shut = true
                a.e.account.admit(code, who, history = true)
                val one = b.e.chats.send(a.id, "came meanwhile")
                until("on the first phone") { a.e.dao.message(one) != null }
                a.down(); a.up(); a.online()
                val two = a.e.chats.send(b.id, "written meanwhile")
                until("at the other one") { b.e.dao.message(two) != null }
                wire.shut = false
                joining.await(); n.online()
                until("both reach the new phone", 60) { n.e.dao.message(one) != null && n.e.dao.message(two) != null }
                assertNotNull(n.e.me.value)
            }
            until("and then nothing is kept for it any more", 40) { a.count("SELECT COUNT(*) FROM Kv WHERE k LIKE 'gap%'") == 0 }
        } finally { wire.close() }
    }
}
