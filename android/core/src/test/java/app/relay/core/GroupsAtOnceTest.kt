package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Several admins change one group without knowing of each other: at the same moment, or one of them without a connection. */
@RunWith(RobolectricTestRunner::class)
class GroupsAtOnceTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; wires.values.forEach { it.close() }; relay.close() }

    /** Everybody has a wire of their own: without it a phone sends nothing and hears nothing, as in flight mode. */
    private val wires = HashMap<Phone, Wire>()
    private suspend fun person(name: String): Phone {
        val wire = Wire(relay)
        return Phone(name).also { phones += it; wires[it] = wire; it.e.account.join(wire.door(), name.lowercase(), name); it.online() }
    }
    private suspend fun off(p: Phone) { wires.getValue(p).shut = true; until("no connection") { p.e.online.value != Online.ON } }
    private fun on(p: Phone) { wires.getValue(p).shut = false; p.e.kick() }
    private suspend fun people(p: Phone, g: String) = p.e.tx { members(g).toSet() }
    private suspend fun admin(p: Phone, g: String, who: String) = p.e.tx { member(g, who)?.admin }

    /** What every phone knows of the group: for a failure. */
    private suspend fun told(g: String) = phones.map { p ->
        val c = p.e.dao.chat(g)
        "\n${p.name} ${p.id.take(4)}: left ${c?.left} rev ${c?.rev} in ${people(p, g).map { it.take(4) }} waits ${p.e.dao.outboxFlow().first()} ${p.e.online.value} caught up ${p.e.caughtUp.value}" +
            p.e.tx { with(p.e.chats) { known(g) } }.joinToString("") { "\n    ${it.rev} by ${it.by.take(4)} mine ${it.mine} sent ${it.sent}: ${it.state.people.map { x -> x.id.take(4) + if (x.admin) "!" else "" }}" }
    }.joinToString("")

    /** A group of [all], made by the first one; the second one is admin too. Everybody knows everybody. */
    private suspend fun club(vararg all: Phone): String {
        for (i in all.indices) for (j in i + 1 until all.size) befriend(all[i], all[j])
        val g = all[0].e.chats.createGroup("Club", all.drop(1).map { it.id })
        until("all are in") { all.all { it.e.dao.chat(g) != null } }
        all[0].e.chats.setAdmin(g, all[1].id, true)
        until("two admins") { all.all { admin(it, g, all[1].id) == true } }
        return g
    }

    // ---- the rule by itself

    private fun state(title: String, vararg people: String, about: String = "") = GroupState(1, title, people.map { Person(it.trimEnd('!'), "", "", "", it.endsWith('!')) }, about)
    private fun GroupState.who() = people.map { it.id + if (it.admin) "!" else "" }.toSet()

    @Test fun twoAdminsNeverMakeTheSameRevision() {
        for (now in 1_000L..1_200L) {
            val all = (0 until 64).map { Groups.revision(5, now, it) } // more admins than that in one millisecond are told apart by [Groups.ORDER]
            assertEquals("each place its own at $now", all.size, all.toSet().size)
            assertTrue("later than now, and hardly", all.all { it >= now && it < now + 64 })
        }
        assertEquals("always later than what was there", 8_001L, Groups.revision(8_000, 20, 1))
    }

    /** Each removes the other in the same moment: whoever is first in the list, their two changes have different revisions. */
    @Test fun twoWhoRemoveEachOtherHaveTheirOwnRevisions() {
        for (all in listOf(listOf("a", "b", "c"), listOf("b", "a", "c"), listOf("c", "b", "a"))) for (now in 1_000L..1_070L) {
            val (x, y) = all.drop(1)
            assertNotEquals("$all at $now", Groups.revision(5, now, Groups.place(x, all)), Groups.revision(5, now, Groups.place(y, all)))
        }
        val (x, y) = listOf("b", "a").map { Known(it, state("Club").copy(rev = 7)) }
        assertEquals("the same time after all: the same order everywhere", listOf(y, x), listOf(x, y).sortedWith(Groups.ORDER))
    }

    @Test fun aChangeIsKnownByItsRevisionAndItsWriter() {
        val x = Known("a", state("Club").copy(rev = 7)); fun heard(knows: List<Long>?, whose: List<String>?) = with(Groups) { x.heardBy(state("Club").copy(knows = knows, whose = whose)) }
        assertTrue(heard(listOf(5, 7), listOf("b", "a"))); assertFalse("the same moment, somebody else", heard(listOf(5, 7), listOf("a", "b")))
        assertTrue("an older app says nothing of the writers", heard(listOf(5, 7), null)); assertTrue("nobody is known", heard(listOf(7), listOf("")))
        assertFalse(heard(listOf(5), listOf("a"))); assertFalse(heard(null, null))
    }

    @Test fun whatEachOfTheTwoChangedCounts() {
        val base = state("Club", "a!", "b!", "c", about = "old")
        val m = Groups.merge(base, state("New name", "a!", "b!", "c", about = "old"), state("Club", "a!", "b!", "d", about = "new"))
        assertEquals("New name", m.title); assertEquals("new", m.about); assertEquals(setOf("a!", "b!", "d"), m.who())
        assertEquals("both changed the same: the later one", "Late", Groups.merge(base, base.copy(title = "Late"), base.copy(title = "Early")).title)
        assertEquals("a right given and somebody added", setOf("a!", "b!", "c!", "d"), Groups.merge(base, state("Club", "a!", "b!", "c", "d"), state("Club", "a!", "b!", "c!")).who())
        assertEquals("a right taken away stays taken away", setOf("a!", "b", "c"), Groups.merge(base, base.copy(title = "x"), state("Club", "a!", "b", "c")).who())
        assertEquals("both removed the same person", setOf("a!", "b!"), Groups.merge(base, state("Club", "a!", "b!"), state("Club", "a!", "b!")).who())
    }

    @Test fun aGroupKeepsAnAdminAndItsLimit() {
        val base = state("Club", "a!", "b!", "c")
        assertTrue("both gave up their right at once", Groups.merge(base, state("Club", "a!", "b", "c"), state("Club", "a", "b!", "c")).people.any { it.admin })
        val many = Array(Engine.MAX_GROUP - 1) { if (it == 0) "p0!" else "p$it" }
        val m = Groups.merge(state("Club", *many), state("Club", *many, "late"), state("Club", *many, "early")).who()
        assertEquals(Engine.MAX_GROUP, m.size); assertTrue("late" in m); assertFalse("early" in m)
    }

    @Test fun settingsAnOlderAppDoesNotKnowStay() {
        val base = state("Club", "a!", "b!").copy(dye = 3, quiet = true, everyone = Everyone.ADMINS)
        val m = Groups.merge(base, state("Other", "a!", "b!"), base.copy(about = "new"))
        assertEquals(3, m.dye); assertEquals(true, m.quiet); assertEquals(Everyone.ADMINS, m.everyone); assertEquals("new", m.about)
    }

    // ---- with phones

    @Test fun savingAtTheSameMomentEndsWithOneNameEverywhere() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        repeat(4) { round ->
            listOf(async { a.e.chats.editGroup(g, "From the host $round", "") }, async { b.e.chats.editGroup(g, "From the guest $round", "") }).forEach { it.await() }
            suspend fun names() = listOf(a, b, c).map { it.e.dao.chat(g)!!.title }.toSet()
            until("the same name everywhere") { names().let { it.size == 1 && it.single().endsWith("$round") } }
            delay(700)
            assertEquals("and it stays", 1, names().size)
        }
    }

    @Test fun anAdminWithoutConnectionDoesNotUndoWhatTheOtherChanged() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val d = person("Player")
        val g = club(a, b, c); befriend(a, d)
        off(b)
        a.e.chats.addPeople(g, listOf(d.id)); a.e.chats.editGroup(g, "Club", "Every Friday")
        until("the new one is in") { d.e.dao.chat(g)?.about == "Every Friday" && d.id in people(c, g) }
        b.e.chats.editGroup(g, "Friday club", "")
        on(b)
        val all = listOf(a, b, c, d)
        until("both changes everywhere", why = { told(g) }) {
            all.all { p -> p.e.dao.chat(g)!!.let { it.title == "Friday club" && it.about == "Every Friday" && !it.left } && people(p, g) == all.map { it.id }.toSet() }
        }
        delay(1_000)
        assertTrue("and it stays", all.all { p -> people(p, g).size == 4 && p.e.dao.chat(g)!!.title == "Friday club" })
        d.e.chats.send(g, "hello all")
        until("who was added is heard by everybody") { listOf(a, b, c).all { p -> p.text(g).any { it.body == "hello all" } } }
    }

    /** The last change of [p], which has no connection, gets the revision [rev]: as if it had been made in the same moment as another one. */
    private suspend fun sameMoment(p: Phone, g: String, rev: Long) {
        val end = Long.MAX_VALUE - 1
        fun Tx.news() = generateSequence(nextOutbox(end, 0)) { nextOutbox(end, it.id) }.last { "\"knows\":[" in it.packet }
        until("it was tried without a connection and waits for its next turn") { p.e.tx { news() }.tries > 0 }
        p.e.tx { with(p.e.chats) {
            val own = known(g).last(); assertTrue("it still waits", own.mine && own.sent == 0L)
            if (own.rev == rev) return@tx // it happened by itself
            val row = news(); val words = row.packet.replace("\"rev\":${own.rev}", "\"rev\":$rev")
            assertNotEquals("the news about it", row.packet, words)
            update(row.copy(packet = words)); keep(g, known(g).dropLast(1) + own.copy(state = own.state.copy(rev = rev))); put(chat(g)!!.copy(rev = rev))
        } }
    }

    /**
     * One admin already sees a newcomer, the other one does not: they count their places in different lists and can make the same
     * revision. The second change then passed for the first one, "known already", and was lost on every phone.
     */
    @Test fun twoChangesWithTheSameRevisionBothCount() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val d = person("Player")
        val g = club(a, b, c); befriend(a, d); befriend(b, d)
        // each of the two is once the one without a connection: which of the same two revisions stands first depends on who made it
        for ((x, y) in listOf(a to b, b to a)) {
            val title = "Named by ${y.name}"; val about = "Written by ${x.name}"
            off(y)
            if (d.id in people(x, g)) x.e.chats.removePerson(g, d.id) else x.e.chats.addPeople(g, listOf(d.id))
            val joined = d.id in people(x, g)
            x.e.chats.editGroup(g, x.e.dao.chat(g)!!.title, about)
            until("the others have it") { c.e.dao.chat(g)?.about == about }
            y.e.chats.editGroup(g, title, y.e.dao.chat(g)!!.about)
            sameMoment(y, g, x.e.dao.chat(g)!!.rev)
            on(y)
            val all = if (joined) listOf(a, b, c, d) else listOf(a, b, c)
            suspend fun right() = all.all { p -> p.e.dao.chat(g)!!.let { it.title == title && it.about == about && !it.left } && people(p, g) == all.map { it.id }.toSet() }
            until("both changes everywhere", why = { told(g) }) { right() }
            delay(1_000)
            assertTrue("and it stays: ${told(g)}", right())
        }
    }

    /** Somebody's leaving that is heard twice stays one entry, also when a change of the group has the very same time. */
    @Test fun aLeavingHeardTwiceAtTheTimeOfAChangeIsOneEntry() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        a.e.tx { with(a.e.chats) {
            val s = asItIs(chat(g)!!); val t = s.rev + 1_000
            keep(g, known(g) + Known("0", s.copy(rev = t)) + Known(c.id, s.copy(rev = t)))
            memberLeft(g, c.id, newId(), t)
            assertEquals(1, known(g).count { it.by == c.id })
        } }
    }

    @Test fun whoWasRemovedStaysOutWhenAnAdminDidNotKnowYet() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val d = person("Player"); val g = club(a, b, c, d)
        off(b)
        a.e.chats.removePerson(g, c.id)
        until("out") { c.e.dao.chat(g)!!.left && c.id !in people(d, g) }
        b.e.chats.editGroup(g, "Friday club", "")
        on(b)
        until("the new name, without the one who is out") { listOf(a, b, d).all { p -> p.e.dao.chat(g)!!.title == "Friday club" && c.id !in people(p, g) } }
        delay(1_500)
        assertTrue("they are not brought back", c.e.dao.chat(g)!!.left)
        assertTrue(listOf(a, b, d).all { p -> c.id !in people(p, g) })
        a.e.chats.addPeople(g, listOf(c.id))
        until("a new addition counts") { !c.e.dao.chat(g)!!.left && c.e.dao.chat(g)!!.title == "Friday club" && c.id in people(b, g) }
    }

    @Test fun whoLeftStaysOutWhenAnAdminDidNotKnowYet() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val d = person("Player"); val g = club(a, b, c, d)
        off(b)
        c.e.chats.leave(g)
        until("the others know") { c.id !in people(a, g) && c.id !in people(d, g) }
        b.e.chats.editGroup(g, "Friday club", "")
        on(b)
        until("the new name, without the one who left") { listOf(a, b, d).all { p -> p.e.dao.chat(g)!!.title == "Friday club" && c.id !in people(p, g) } }
        delay(1_500)
        assertTrue("they stay out", c.e.dao.chat(g)!!.left && listOf(a, b, d).all { p -> c.id !in people(p, g) })
        b.e.chats.addPeople(g, listOf(c.id))
        until("a new addition counts") { !c.e.dao.chat(g)!!.left && c.id in people(a, g) }
    }

    /** Leaving in the very moment of a change, whose revision is a little ahead of the clock: news of an older app from just before does not bring this person back. */
    @Test fun whoLeavesInTheMomentOfAChangeIsOut() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        val ahead = c.e.now() + 40
        c.e.tx { put(chat(g)!!.copy(rev = ahead)) }
        c.e.chats.leave(g)
        assertTrue("later than what was there", c.e.dao.chat(g)!!.rev > ahead)
        a.e.tx {
            val people = listOf(a, b, c).map { Person(it.id, it.name, it.name.lowercase(), if (it === a) a.e.crypto.identityKey.b64() else a.e.crypto.identityOf(it.id)!!.b64(), it !== c) }
            with(a.e) { post(GroupState(ahead + 1, "Club", people, creator = a.id), listOf(c.id), newId(), g, g) }
        }
        a.e.chats.send(c.id, "after it")
        until("what came after it is here") { c.text(a.id).any { it.body == "after it" } }
        assertTrue("still out", c.e.dao.chat(g)!!.left)
    }

    @Test fun whatSomebodyChangedAfterLosingTheRightCountsNowhere() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        off(b)
        a.e.chats.setAdmin(g, b.id, false)
        until("known") { admin(c, g, b.id) == false }
        b.e.chats.editGroup(g, "Mine now", "")
        assertEquals("Mine now", b.e.dao.chat(g)!!.title)
        on(b)
        until("everybody sees the same") { listOf(a, b, c).all { p -> p.e.dao.chat(g)!!.title == "Club" && admin(p, g, b.id) == false } }
        delay(1_000)
        assertTrue(listOf(a, b, c).all { p -> p.e.dao.chat(g)!!.title == "Club" })
        a.e.chats.editGroup(g, "Friday club", "")
        until("and the group goes on") { listOf(b, c).all { p -> p.e.dao.chat(g)!!.title == "Friday club" } }
    }

    @Test fun twoAdminsRemoveEachOtherTheFirstOneCounts() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        a.e.chats.setAdmin(g, c.id, true)
        until("three admins") { admin(b, g, c.id) == true && admin(c, g, c.id) == true }
        off(b)
        b.e.chats.removePerson(g, c.id)
        c.e.chats.removePerson(g, b.id)
        until("the host knows") { b.id !in people(a, g) }
        on(b)
        until("who was removed first is out on every phone", why = { told(g) }) { b.e.dao.chat(g)!!.left && listOf(a, c).all { p -> people(p, g) == setOf(a.id, c.id) } }
        delay(1_500)
        assertTrue(b.e.dao.chat(g)!!.left && !c.e.dao.chat(g)!!.left && people(a, g) == setOf(a.id, c.id))
    }

    /** Both have a connection and touch "Remove" in the same moment, often in the same millisecond: everywhere the same one is out. */
    @Test fun twoAdminsRemoveEachOtherAtTheSameMoment() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        repeat(6) { round ->
            val g = club(a, b, c).also { a.e.chats.setAdmin(it, c.id, true) }
            until("three admins") { admin(b, g, c.id) == true && admin(c, g, c.id) == true }
            listOf(async { runCatching { b.e.chats.removePerson(g, c.id) } }, async { runCatching { c.e.chats.removePerson(g, b.id) } }).forEach { it.await() }
            suspend fun out() = listOf(b, c).filter { it.e.dao.chat(g)!!.left }
            until("one of the two is out, on every phone (round $round)", why = { told(g) }) { out().size == 1 && people(a, g) == setOf(a.id, b.id, c.id) - out().single().id && (listOf(b, c) - out().toSet()).all { people(it, g) == people(a, g) } }
            delay(700)
            assertEquals("and it stays", 1, out().size)
        }
    }

    /** The service had it, its answer was lost with the connection: this phone's own change still stands before what came to the service later. */
    @Test fun aLostAnswerDoesNotTurnTheOrderRound() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        wires.getValue(c).let { wire ->
            val g = club(a, b, c)
            a.e.chats.setAdmin(g, c.id, true)
            until("three admins") { admin(b, g, c.id) == true && admin(c, g, c.id) == true }
            until("all is quiet") { listOf(a, b, c).all { it.e.dao.outboxFlow().first() == 0 } }
            off(b)
            b.e.chats.removePerson(g, c.id)
            wire.mute = true
            c.e.chats.removePerson(g, b.id)
            until("the host knows") { b.id !in people(a, g) }
            on(b)
            until("the news of the one who was removed is out") { b.e.dao.outboxFlow().first() == 0 }
            assertTrue("the answer has not come", c.e.dao.outboxFlow().first() > 0)
            wire.drop(); wire.mute = false
            until("the same on every phone", 30, { told(g) }) { b.e.dao.chat(g)!!.left && c.e.dao.outboxFlow().first() == 0 && c.e.caughtUp.value }
            delay(1_500)
            assertTrue("removed second, so not at all", !c.e.dao.chat(g)!!.left && listOf(a, c).all { p -> people(p, g) == setOf(a.id, c.id) })
        }
    }

    @Test fun aChangeOfOlderAppsReplacesEverythingAsBefore() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); val g = club(a, b, c)
        val was = c.e.dao.chat(g)!!.rev
        a.e.tx {
            val people = members(g).map { Person(it, "", "", "", member(g, it)!!.admin) }
            with(a.e) { post(GroupState(a.e.now() + 500, "From an older app", people, creator = a.id), listOf(b.id, c.id), group = g) }
        }
        until("it counts") { listOf(b, c).all { it.e.dao.chat(g)!!.title == "From an older app" } }
        assertNotEquals(was, c.e.dao.chat(g)!!.rev)
    }
}
