package app.relay.core

import app.relay.core.Pretended.Companion.fetchAll
import app.relay.core.Pretended.Companion.knownTo
import app.relay.core.Pretended.Companion.some
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Groups of more than fifty people, up to a hundred: two or three phones, and pretended members with real keys for the rest. */
@RunWith(RobolectricTestRunner::class)
class LargeGroupTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun people(p: Phone, g: String) = p.e.tx { members(g) }.toSet()
    /** Nothing of [p] waits to be sent any more. */
    private suspend fun sent(p: Phone, seconds: Int = 40) = until("everything is sent", seconds) { p.e.tx { nextOutbox(Long.MAX_VALUE - 1, 0) } == null }
    private suspend fun tooOld(run: suspend () -> Unit): OldApps = runCatching { run() }.exceptionOrNull().let { x -> x as? OldApps ?: throw AssertionError("nobody's app was too old: $x", x) }

    /** Accounts that the service does not know: enough where only the number of people counts. */
    private suspend fun fill(p: Phone, g: String, n: Int) = p.e.tx {
        repeat(n) { i -> "nobody-$i".padEnd(26, 'x').let { w -> if (contact(w) == null) put(Contact(w, "Guest $i", "guest_$i")); put(Member(g, w, false)) } }
    }

    @Test fun aHundredPeopleWriteReadComeAndGo() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val all = Pretended.crowd(relay, 99); all.knownTo(a)
        val extra = all.last(); val crowd = all.dropLast(1)
        val g = a.e.chats.createGroup("Everybody", crowd.map { it.id } + b.id)
        assertEquals("too_many", runCatching { a.e.chats.addPeople(g, listOf(extra.id)) }.exceptionOrNull()?.message)
        until("the group is on the other phone", 60) { b.e.dao.chat(g) != null }
        assertEquals("a hundred", 100, people(b, g).size)
        sent(a)
        // How long the sealing and the way to the service take on this computer, and how large it is.
        var size = 0; var copies = 0
        a.e.beforeSend = { x -> size = x.sumOf { it.body.length }; copies = x.size }
        val t0 = System.nanoTime()
        a.e.chats.send(g, "one"); sent(a)
        println("LARGE one message to $copies phones: ${(System.nanoTime() - t0) / 1_000_000} ms, $size characters")
        a.e.beforeSend = {}
        assertEquals(99, copies)
        a.e.chats.send(g, "two"); sent(a)
        until("both here") { b.text(g).map { it.body } == listOf("one", "two") }
        crowd.fetchAll()
        for (p in crowd) { assertEquals(p.name, listOf("one", "two"), p.texts); assertEquals("all are named", 100, p.news.last().people.size); assertEquals("nothing is lost on ${p.name}", 0, p.unread) }

        // One leaves, one is removed while away, somebody new takes the free place.
        val leaves = crowd[0]; val removed = crowd[1]
        leaves.tell(Leave(), listOf(a, b), g)
        until("gone on both phones") { listOf(a, b).all { leaves.id !in people(it, g) } }
        a.e.chats.removePerson(g, removed.id)
        a.e.chats.send(g, "three"); sent(a)
        a.e.chats.addPeople(g, listOf(extra.id))
        a.e.chats.send(g, "four"); sent(a)
        until("the other phone knows who is in it") { people(b, g) == people(a, g) && people(b, g).size == 99 }
        all.fetchAll()
        assertEquals("who left hears nothing more", listOf("one", "two"), leaves.texts)
        assertEquals("nor who was removed", listOf("one", "two"), removed.texts)
        assertTrue("who is told that they are out", removed.news.last().people.none { it.id == removed.id })
        assertEquals("nothing from before for who is new", listOf("four"), extra.texts)
        for (p in crowd.drop(2)) assertEquals(p.name, listOf("one", "two", "three", "four"), p.texts)

        // Ten of them write ten lines each while the guest's phone is off, and the guest comes back two weeks later.
        b.down()
        crowd.subList(2, 12).some { p -> repeat(10) { i -> p.tell(Text("${p.name} $i"), listOf(a, b), g) } }
        b.moved = 14 * Engine.DAY; b.up(); b.online()
        for (p in listOf(a, b)) {
            until("all hundred lines on ${p.name}", 60) { p.text(g).count { it.sender != a.id } == 100 }
            for (w in crowd.subList(2, 12)) assertEquals("in the order they were written", List(10) { "${w.name} $it" }, p.text(g).filter { it.sender == w.id }.map { it.body })
        }
    }

    @Test fun aGroupGrowsPastFiftyOnlyWhenEverybodysAppIsNewEnough() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val old = Pretended.join(relay, "old_one", older = true)
        val crowd = Pretended.crowd(relay, 50); (crowd + old).knownTo(a)
        assertEquals("a new group with one of them", listOf(old.id), tooOld { a.e.chats.createGroup("Too large", (crowd + old).map { it.id }) }.who)
        val g = a.e.chats.createGroup("Kites", crowd.take(47).map { it.id } + b.id + old.id) // fifty
        sent(a)
        val more = crowd.takeLast(3).map { it.id }
        val x = tooOld { a.e.chats.addPeople(g, more) }
        assertEquals(listOf(old.id), x.who); assertEquals(g, x.group); assertEquals("Kites", x.title)
        assertEquals("nobody came in", 50, people(a, g).size)
        // Everything else goes on as before, also for them.
        a.e.chats.send(g, "still here"); a.e.chats.askToUpdate(x); sent(a)
        old.fetch(older = true)
        assertEquals("still here", old.texts[0])
        assertEquals("@old_one: your app is too old for a group of more than 50 people. Please get the newest one here and open it once: https://${relay.host}", old.texts[1])
        assertEquals("named, so that they notice", listOf(old.id), (old.got.last().body as Text).mentions.map { it.who })
        assertTrue("no news they would leave aside", old.news.all { it.people.size <= 50 })
        // Now they have the newest app.
        old.fetch()
        a.e.chats.addPeople(g, more); sent(a)
        until("fifty-three everywhere") { people(b, g).size == 53 }
        assertEquals(53, old.fetch().news.last().people.size)
    }

    @Test fun whoComesWithTheLinkAndAnOldAppIsToldWhy() = runBlocking {
        val a = person("Host")
        val crowd = Pretended.crowd(relay, 49); crowd.knownTo(a)
        val old = Pretended.join(relay, "old_one", older = true); val new = Pretended.join(relay, "new_one")
        val g = a.e.chats.createGroup("Kites", crowd.map { it.id })
        val secret = a.e.joins.make(g).secret!!
        for (p in listOf(old, new)) p.tell(JoinAsk(ProfileCard(p.name, p.name), g, secret), listOf(a))
        until("both ask") { a.e.joins.asking(g).first().size == 2 }
        assertEquals("one comes in, the other does not", listOf(old.id), a.e.joins.approve(g, listOf(old.id, new.id)).told)
        assertEquals(51, people(a, g).size); assertTrue(new.id in people(a, g)); assertFalse(old.id in people(a, g))
        assertEquals("a second time says it again only to this person", listOf(old.id), a.e.joins.approve(g, old.id).old)
        sent(a)
        old.fetch(older = true)
        val said = old.got.map { it.body }.filterIsInstance<Hello>()
        assertEquals("one answer, as a question to connect, for that is what an app from before shows", 1, said.size)
        assertEquals("Your app is too old for a group of more than 50 people (“Kites”). Please get the newest one here and open it once: https://${relay.host}", said[0].note)
        assertFalse(said[0].accept); assertTrue("no news of the group", old.news.isEmpty())
        assertEquals("not a contact by that", Bond.STRANGER, a.e.dao.contact(old.id)?.bond ?: Bond.STRANGER)
        assertEquals("they still ask", listOf(old.id), a.e.joins.asking(g).first().map { it.who })
        old.fetch()
        assertEquals(emptyList<String>(), a.e.joins.approve(g, old.id).old); sent(a)
        assertEquals(52, old.fetch().news.single().people.size)
    }

    @Test fun manyWhoAskedComeInWithOnePieceOfNews() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Kites", listOf(b.id))
        until("there") { b.e.dao.chat(g) != null }
        val secret = a.e.joins.make(g).secret!!
        val crowd = Pretended.crowd(relay, 70)
        crowd.some { p -> p.tell(JoinAsk(ProfileCard(p.name, p.name), g, secret), listOf(a)) }
        until("all ask", 60) { a.e.joins.asking(g).first().size == 70 }
        assertEquals(emptyList<String>(), a.e.joins.approve(g, crowd.map { it.id }).old)
        a.e.chats.send(g, "welcome"); sent(a)
        until("seventy-two on both phones") { people(a, g).size == 72 && people(b, g) == people(a, g) }
        crowd.fetchAll()
        for (p in crowd) { assertEquals("one piece of news for ${p.name}", 1, p.news.size); assertEquals(72, p.news[0].people.size); assertEquals(listOf("welcome"), p.texts) }
        assertTrue("nobody is asking any more", a.e.joins.asking(g).first().isEmpty())
    }

    @Test fun withoutAConnectionNobodyIsAddedToALargeGroup() = runBlocking {
        val a = person("Host", wired = true); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Kites", listOf(b.id)); sent(a)
        fill(a, g, 48)
        val crowd = Pretended.crowd(relay, 1); crowd.knownTo(a)
        a.offline()
        assertTrue("it cannot be asked now", runCatching { a.e.chats.addPeople(g, crowd.map { it.id }) }.exceptionOrNull() is java.io.IOException)
        assertEquals(50, people(a, g).size)
        a.back()
        a.e.chats.addPeople(g, crowd.map { it.id })
        assertEquals(51, people(a, g).size)
    }

    /** The app can be newer than the service: then nobody can say whose app is old. That is told as what it is, any other refusal stays what it was. */
    @Test fun aServiceFromBeforeIsNotReadyForLargeGroups() {
        assertEquals("small_groups", beforeLarge(Refused(404, "not_found")).code)
        assertEquals("rate_limited", beforeLarge(Refused(429, "rate_limited")).code)
    }

    @Test fun inALargeGroupWhatWasReadIsToldTogether() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Kites", listOf(b.id))
        until("there") { b.e.dao.chat(g) != null }; sent(a)
        fill(b, g, 60)
        val told = ArrayList<Int>()
        b.e.beforeSend = { x -> synchronized(told) { told += x.size } }
        b.e.open.value = g
        val ids = List(12) { i -> a.e.chats.send(g, "line $i").also { until("line $i is there") { b.text(g).size == i + 1 }; delay(500) } }
        until("all of them read", 30) { a.e.tx { ids.all { (receipt(it, b.id)?.read ?: 0) > 0 } } }
        assertTrue("not one answer for each line: $told", told.size <= 3)
        // What waits when the app ends is told the next time.
        val last = a.e.chats.send(g, "the last one")
        until("read here") { b.e.tx { unread(g).isEmpty() && message(last) != null } }
        assertNull("not told yet", a.e.tx { receipt(last, b.id) })
        b.down(); b.up(); b.online()
        until("told after the start") { a.e.tx { (receipt(last, b.id)?.read ?: 0) > 0 } }
    }

    /** Each phone says when a reminder came and when it rang. In a large group that goes to whoever set it, not to everybody. */
    @Test fun inALargeGroupAReminderIsAnsweredOnlyToWhoSetIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Kites", listOf(b.id))
        until("there") { b.e.dao.chat(g) != null }; sent(a); sent(b)
        fill(b, g, 60)
        val told = ArrayList<String>()
        b.e.beforeSend = { x -> synchronized(told) { told += x.map { it.to } } }
        val r = a.e.together.remind(g, "Bring the string", emptyList(), listOf(600), Repeat.DAILY, 0, java.time.LocalDate.now().toEpochDay(), 0)
        until("whoever set it sees that it came") { a.e.tx { seenOf(r).any { it.who == b.id } } }
        sent(b)
        assertTrue("nobody else is told: $told", told.isNotEmpty() && told.all { it == a.id })
    }

    @Test fun inALargeGroupNoPhoneSaysThatSomebodyWrites() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Kites", listOf(b.id))
        until("there") { b.e.dao.chat(g) != null }; sent(a)
        a.e.touch(b.id) { it.copy(online = true) }
        val before = a.e.hints
        a.e.chats.typed(g); until("said in a small one") { a.e.hints > before }
        delay(500); val now = a.e.hints
        fill(a, g, 60)
        a.e.chats.typing(g, false); a.e.chats.typed(g); delay(1_000)
        assertEquals("not in a large one", now, a.e.hints)
    }

    /** What one member's phone gave the service as its keys cannot be used, by a fault or on purpose. That must not silence the phones of all the others. */
    @Test fun oneMemberWithBadKeysHoldsNobodyUp() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact"); befriend(a, b); befriend(a, c)
        val bad = Pretended.join(relay, "bad_one", good = false); listOf(bad).knownTo(a)
        val g = a.e.chats.createGroup("Kites", listOf(b.id, bad.id))
        a.e.chats.send(g, "to all"); a.e.chats.send(bad.id, "to them alone"); a.e.chats.send(c.id, "to somebody else")
        until("the others get theirs") { b.text(g).any { it.body == "to all" } && c.text(a.id).any { it.body == "to somebody else" } }
        assertEquals("and once", 1, b.text(g).size)
    }

    // ---- the rule by itself

    @Test fun twoSmallAdditionsDoNotMakeALargeGroupTogether() {
        fun state(rev: Long, n: IntRange) = GroupState(rev, "Kites", n.map { Person("p%03d".format(it), "", "", "", it == 0) })
        val base = state(1, 0..44)
        val one = base.copy(rev = 2, people = base.people + state(1, 100..104).people); val two = base.copy(rev = 3, people = base.people + state(1, 200..204).people)
        val both = Groups.merge(base, two, one)
        assertEquals("fifty, for nobody has asked whether everybody's app takes more", 50, both.people.size)
        val large = base.copy(rev = 4, people = base.people + state(1, 100..130).people)
        assertEquals("all of them when one of the two was asked for", 45 + 31 + 5, Groups.merge(base, two, large).people.size)
        val full = base.copy(rev = 5, people = base.people + state(1, 100..154).people)
        assertEquals("never more than a hundred", 100, Groups.merge(base, two, full).people.size)
    }
}
