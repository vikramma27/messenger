package app.relay.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Leaving a group quietly: everybody's phone knows it, only the admins get a line about it. */
@RunWith(RobolectricTestRunner::class)
class QuietLeaveTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    /** The lines about somebody who left: who, and whether quietly. */
    private fun Phone.lines(g: String) = e.dao.latest(g, 100).map { it.message }.filter { it.kind == MessageKind.NOTICE }.map { json.decodeFromString(Notice.serializer(), it.extra) }.filter { it.what == "left" }.map { it.who.single() to (it.value == Notice.QUIETLY) }

    private suspend fun group(vararg p: Phone): String {
        val a = p.first(); p.drop(1).forEach { befriend(a, it) }
        val g = a.e.chats.createGroup("Rope makers", p.drop(1).map { it.id })
        until("the group is on all") { p.all { it.e.dao.members(g).size == p.size } }
        return g
    }

    @Test fun onlyTheAdminsAreTold() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); val d = person("Contact")
        val g = group(a, b, c, d); a.e.chats.setAdmin(g, d.id, true); until("a second admin") { listOf(a, b, c, d).all { it.e.tx { member(g, d.id)?.admin } == true } }
        b.e.chats.leave(g, quiet = true)
        until("nobody counts them any more") { listOf(a, c, d).all { b.id !in it.e.dao.members(g) } }
        val m = a.e.chats.send(g, "who is here?"); until("the talk goes on") { listOf(c, d).all { it.e.dao.message(m) != null } }
        assertEquals("the admins", listOf(listOf(b.id to true), listOf(b.id to true)), listOf(a, d).map { it.lines(g) })
        assertEquals("nobody else", emptyList<Any>(), c.lines(g))
        assertEquals("the own line stays", listOf(b.id to true), b.lines(g))
        assertTrue(b.e.dao.chat(g)!!.left)
        // Leaving as before is told to everybody.
        c.e.chats.leave(g); until("told") { listOf(a, d).all { x -> x.lines(g).any { it == c.id to false } } }
    }

    /** The only admin goes: whoever keeps the group from then on is told, the others are not. And a phone that was away hears the same later. */
    @Test fun whoeverKeepsTheGroupIsTold() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); val d = person("Contact")
        val g = group(a, b, c, d); val next = listOf(b, c, d).minBy { it.id }; val away = listOf(b, c, d).maxBy { it.id }
        away.e.wanted.value = false; until("away") { away.e.online.value == Online.OFF }
        a.e.chats.leave(g, quiet = true)
        val here = listOf(b, c, d) - away
        until("one of them keeps it") { here.all { it.e.tx { member(g, next.id)?.admin } == true } }
        away.e.wanted.value = true; until("back") { away.e.tx { member(g, next.id)?.admin } == true }
        for (p in listOf(b, c, d)) assertEquals(p.name, if (p === next) listOf(a.id to true) else emptyList<Any>(), p.lines(g))
    }

    /** Somebody blocked leaves quietly: the group stays true, and no line says more than it would for others. */
    @Test fun alsoFromSomebodyBlocked() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player")
        val g = group(a, b, c); befriend(b, c); c.e.chats.block(b.id, true)
        b.e.chats.leave(g, quiet = true)
        until("gone") { listOf(a, c).all { b.id !in it.e.dao.members(g) } }
        assertEquals(emptyList<Any>(), c.lines(g)); assertEquals(listOf(b.id to true), a.lines(g))
    }

    /** What 1.1.0 has in this place: it takes the message for the leaving it knows. */
    @Serializable sealed interface Older
    @Serializable @SerialName("leave") data object OlderLeave : Older

    @Test fun anOlderAppUnderstandsThatSomebodyLeft() {
        assertEquals("as before when it is not quiet", """{"t":"leave"}""", json.encodeToString(Content.serializer(), Leave()))
        val quiet = json.encodeToString(Content.serializer(), Leave(true)); assertEquals("""{"t":"leave","quiet":true}""", quiet)
        assertEquals(OlderLeave, json.decodeFromString(Older.serializer(), quiet))
        assertEquals("and theirs is not quiet", Leave(false), json.decodeFromString(Content.serializer(), """{"t":"leave"}"""))
        assertFalse(Leave().quiet)
    }
}
