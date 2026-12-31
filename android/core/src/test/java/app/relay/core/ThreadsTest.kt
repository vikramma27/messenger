package app.relay.core

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Countdowns between real phones. A day takes a few seconds here. */
@RunWith(RobolectricTestRunner::class)
class ThreadsTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun pair(wired: Boolean = false): Pair<Phone, Phone> { val a = person("Host", wired); val b = person("Guest", wired); befriend(a, b); return a to b }
    private suspend fun three(): Triple<Phone, Phone, Phone> { val (a, b) = pair(); val c = person("Player"); befriend(a, c); befriend(b, c); return Triple(a, b, c) }
    private suspend fun two(): Triple<Phone, Phone, Phone> = coroutineScope {
        val (a, b) = pair(); a.mark(b.id, b, a.id); val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await(); n.online()
        until("copied") { n.e.dao.contact(b.id)?.bond == Bond.FRIEND }; n.over(relay); a.e.chats.change(b.id) { it.copy(dye = 3) }; until("both know each other") { n.e.dao.chat(b.id)?.dye == 3 }
        Triple(a, b, n)
    }
    private suspend fun Phone.mark(to: String, by: Phone, there: String) { val g = e.chats.send(to, "Mark"); until("the mark is there") { by.e.dao.message(g)?.chat == there } }
    private suspend fun Phone.book(chat: String, id: String) = e.threads.of(chat, id)
    private suspend fun Phone.state(chat: String, id: String, n: Int) = book(chat, id)?.state(n, e.now(), this.id)
    private suspend fun Phone.inside(chat: String, id: String, n: Int) = e.threads.rowsFlow(chat, id).first()[n]?.inside
    private suspend fun Phone.said(chat: String, id: String, n: Int) = e.threads.saidFlow(chat, id).first()[n].orEmpty()
    private suspend fun Phone.raw(chat: String, b: Content, guid: String = newId()) = e.tx { with(e.chats) { say(chat(chat)!!, b, guid) } }
    private fun words(t: String) = KnotInside(KnotInside.WORDS, t)
    private fun question(t: String) = KnotInside(KnotInside.QUESTION, t)
    private fun why(x: suspend () -> Unit) = runBlocking { runCatching { x() }.exceptionOrNull()?.message }
    /** A countdown whose knots open [first] seconds from now and then every [step]. */
    private suspend fun Phone.plan(chat: String, first: Int, step: Int, knots: Int, sealed: Boolean = true, fill: Boolean = false, open: Boolean = false) =
        e.threads.plan(chat, "The big day", 0, (0 until knots).map { e.now() + (first + it * step) * 1000L }, sealed, fill, open)

    @Test fun aSealedKnotOpensOnItsDayAndNotBefore() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 8, 600, 2); a.e.threads.fill(b.id, g, 0, words("Good morning")); a.e.threads.fill(b.id, g, 1, words("Later")); assertNull("nobody has a draft", b.book(a.id, g)); a.e.threads.start(b.id, g)
        until("it came") { b.book(a.id, g)?.knots?.size == 2 && b.text(a.id).any { it.thread() == g } }; val x = b.book(a.id, g)!!
        assertEquals("A countdown: “The big day”", b.text(a.id).last().body); assertEquals("no key ahead of its day", "", x.knots.getValue(0).key); assertNull(b.inside(a.id, g, 0)); assertEquals(KnotIs.SHUT, b.state(a.id, g, 0)); assertEquals("thread_shut", why { b.e.threads.open(a.id, g, 0) })
        until("its day") { b.state(a.id, g, 0) == KnotIs.READY }; assertTrue(b.e.now() >= x.times[0]); b.e.threads.open(a.id, g, 0); assertEquals("Good morning", b.inside(a.id, g, 0)?.text); assertEquals(KnotIs.OPEN, b.state(a.id, g, 0)); assertEquals("", b.book(a.id, g)!!.knots.getValue(1).key)
        until("who tied it hears of it") { a.said(b.id, g, 0).any { it.who == b.id && it.opened > 0 } }; assertTrue("no surprise for oneself", a.book(b.id, g)!!.ready(a.e.now(), a.id).isEmpty())
        b.down(); b.up(); assertEquals("after a restart", "Good morning", b.inside(a.id, g, 0)?.text)
    }
    @Test fun aPhoneThatIsOffKeepsTheKnotShutUntilItIsBack() = runBlocking {
        val (a, b) = pair(wired = true); val g = a.plan(b.id, 7, 600, 2); a.e.threads.fill(b.id, g, 0, words("Here I am")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 1 }
        a.mark(b.id, b, a.id); a.offline(); until("its day") { b.state(a.id, g, 0) == KnotIs.WAITS }; delay(1_500); assertEquals(KnotIs.WAITS, b.state(a.id, g, 0)); a.back(); until("back") { b.state(a.id, g, 0) == KnotIs.READY }
    }
    @Test fun allAtOnceOpensWithoutTheOtherPhone() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 6, 600, 2, sealed = false); a.e.threads.fill(b.id, g, 0, words("On time")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 1 }
        assertTrue(b.book(a.id, g)!!.knots.getValue(0).key.isNotEmpty()); assertEquals(KnotIs.SHUT, b.state(a.id, g, 0)); a.down(); until("its day") { b.state(a.id, g, 0) == KnotIs.READY }; b.e.threads.open(a.id, g, 0); assertEquals("On time", b.inside(a.id, g, 0)?.text); a.up()
    }
    @Test fun aQuestionHoldsTheNextKnot() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 5, 1, 2); a.e.threads.fill(b.id, g, 0, question("Where did we meet?"), lock = true); a.e.threads.fill(b.id, g, 1, words("Yes, there")); a.e.threads.start(b.id, g)
        until("both days") { b.state(a.id, g, 0) == KnotIs.READY && b.state(a.id, g, 1) == KnotIs.LOCKED }; b.e.threads.open(a.id, g, 0); assertEquals("thread_shut", why { b.e.threads.open(a.id, g, 1) }); assertEquals("thread_answer", why { b.e.threads.answer(a.id, g, 0, "  ") })
        b.e.threads.answer(a.id, g, 0, "By the sea"); assertEquals(KnotIs.READY, b.state(a.id, g, 1)); until("the maker reads it") { a.said(b.id, g, 0).any { it.text == "By the sea" } }
        b.e.threads.answer(a.id, g, 0, "By the lake"); until("the last one counts") { a.said(b.id, g, 0).single { it.who == b.id }.text == "By the lake" }
    }
    @Test fun aPictureComesAheadAndShowsWhenItsKnotOpens() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 9, 600, 1); val raw = ByteArray(70_000) { (it * 7).toByte() }
        a.e.threads.fill(b.id, g, 0, KnotInside(KnotInside.PICTURE, "Look"), file = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30) { it.write(raw) }); a.e.threads.start(b.id, g)
        until("fetched ahead") { b.book(a.id, g)?.knots?.get(0)?.let { k -> b.e.tx { files(k.part) }.singleOrNull()?.state == FileState.READY } == true }; val part = b.book(a.id, g)!!.knots.getValue(0).part; b.e.tx { files(part) }.single().let { assertEquals("nobody sees what it is", FileKind.FILE, it.kind); assertEquals("", it.key) }
        until("its day") { b.state(a.id, g, 0) == KnotIs.READY }; b.e.threads.open(a.id, g, 0); val f = b.e.tx { files(part) }.single(); assertEquals(FileKind.IMAGE, f.kind); assertEquals(40, f.width); assertArrayEquals(raw, b.e.files.open(f.path!!, f.key).use { it.readBytes() })
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true); until("all of it is gone") { b.book(a.id, g) == null && b.e.tx { files(part) }.isEmpty() }; assertNull(a.book(b.id, g)); assertTrue(b.e.tx { kvStarting(Threads.KNOT) }.isEmpty())
    }
    @Test fun everybodyInAGroupTiesAndAnswersAndWhoComesLaterGetsIt() = runBlocking {
        val (a, b, c) = three(); val room = a.e.chats.createGroup("Circle", listOf(b.id)); until("the group") { b.e.dao.chat(room) != null }
        val g = a.plan(room, 25, 600, 3, fill = true); a.e.threads.fill(room, g, 0, KnotInside(KnotInside.POLL, "Which cake?", options = listOf("Lemon", "Plum", "Plum"))); a.e.threads.start(room, g); until("it came") { b.book(room, g)?.knots?.size == 1 }
        assertEquals("thread_taken", why { b.e.threads.fill(room, g, 0, words("mine")) }); b.e.threads.fill(room, g, 1, question("What do you wish for?")); until("by the guest") { a.book(room, g)?.knots?.get(1)?.by == b.id }; assertNull("not even the maker looks", a.inside(room, g, 1))
        a.e.chats.addPeople(room, listOf(c.id)); until("the newcomer has all of it") { c.book(room, g)?.knots?.keys == setOf(0, 1) }
        until("its day", 40) { listOf(b, c).all { it.state(room, g, 0) == KnotIs.READY } }; b.e.threads.open(room, g, 0); c.e.threads.open(room, g, 0); assertEquals(listOf("Lemon", "Plum"), c.inside(room, g, 0)?.options); b.e.threads.answer(room, g, 0, picks = listOf(1, 0)); c.e.threads.answer(room, g, 0, picks = listOf(1))
        for (p in listOf(a, b, c)) until("everybody sees the votes") { p.said(room, g, 0).filter { it.picks == listOf(1) }.map { it.who }.toSet() == setOf(b.id, c.id) }
        a.e.threads.empty(room, g, 1); until("the maker may take it out") { b.book(room, g)?.knots?.keys == setOf(0) }; a.e.threads.stop(room, g); until("it ends") { listOf(b, c).all { (it.book(room, g)?.stopped ?: 0) > 0 } }; assertEquals("what was opened stays", KnotIs.OPEN, b.state(room, g, 0)); assertEquals("thread_late", why { b.e.threads.fill(room, g, 2, words("late")) })
    }
    @Test fun onlyWhereTheMakerSaysSoOthersTieAndAnswersAreForTheMaker() = runBlocking {
        val (a, b, c) = three(); val room = a.e.chats.createGroup("Circle", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = a.plan(room, 6, 600, 2); a.e.threads.fill(room, g, 0, question("A secret?")); a.e.threads.start(room, g); until("it came") { listOf(b, c).all { it.book(room, g)?.knots?.size == 1 } }; assertEquals("thread_not_yours", why { b.e.threads.fill(room, g, 1, words("x")) })
        val t = b.e.now(); b.raw(room, ThreadPart(g, 1, t, t, "x".repeat(60))); b.raw(room, ThreadState(g, "Mine now", 1, listOf(t + 9000), false, made = t, at = t + 5, stopped = t)); b.mark(room, c, room); assertNull("a changed app does not either", c.book(room, g)!!.knots[1]); assertEquals(0L, c.book(room, g)!!.stopped)
        until("its day") { b.state(room, g, 0) == KnotIs.READY }; b.e.threads.open(room, g, 0); b.e.threads.answer(room, g, 0, "Yes"); until("the maker reads it") { a.said(room, g, 0).any { it.text == "Yes" } }; b.mark(room, c, room); assertTrue("nobody else", c.said(room, g, 0).isEmpty())
    }
    @Test fun aKnotIsChangedUntilItsDay() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 9, 600, 2); a.e.threads.fill(b.id, g, 0, words("One")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 1 }; a.e.threads.fill(b.id, g, 0, words("Two")); a.e.threads.fill(b.id, g, 1, words("Three")); a.e.threads.empty(b.id, g, 1)
        until("its day") { b.state(a.id, g, 0) == KnotIs.READY }; b.e.threads.open(a.id, g, 0); assertEquals("Two", b.inside(a.id, g, 0)?.text); assertEquals("thread_late", why { a.e.threads.fill(b.id, g, 0, words("Four")) }); until("taken out") { b.book(a.id, g)?.knots?.keys == setOf(0) }
        a.e.chats.edit(a.e.dao.message(g)!!, "Other words"); a.mark(b.id, b, a.id); assertTrue("its message is not edited", b.e.dao.message(g)!!.body.startsWith("A countdown"))
    }
    @Test fun aDraftIsKeptAndRefusesWhatCannotBe() = runBlocking {
        val (a, b) = pair(); assertEquals("thread_past", why { a.plan(b.id, -5, 600, 2) }); assertEquals("thread_title", why { a.e.threads.plan(b.id, " ", 0, listOf(a.e.now() + 9000), true, false, false) }); assertEquals("thread_days", why { a.e.threads.plan(b.id, "x", 0, emptyList(), true, false, false) })
        val g = a.plan(b.id, 3, 600, 3); assertEquals("thread_bare", why { a.e.threads.start(b.id, g) }); assertEquals("thread_empty", why { a.e.threads.fill(b.id, g, 2, words("  ")) }); assertEquals("thread_empty", why { a.e.threads.fill(b.id, g, 2, KnotInside(KnotInside.POLL, "One?", options = listOf("a", "a"))) }); a.e.threads.fill(b.id, g, 2, words("Kept"))
        a.down(); a.up(); assertEquals("Kept", a.inside(b.id, g, 2)?.text); delay(3_000); assertEquals("its first day went by meanwhile", "thread_past", why { a.e.threads.start(b.id, g) })
        a.e.threads.plan(b.id, "Shorter", 1, listOf(a.e.now() + 60_000, a.e.now() + 600_000), true, false, false, g); assertTrue("a knot without a day goes", a.book(b.id, g)!!.knots.isEmpty()); a.e.threads.discard(b.id, g); assertNull(a.book(b.id, g)); assertTrue(b.text(a.id).none { it.thread() != null })
    }
    @Test fun inTheNotesOneSurprisesOneself() = runBlocking {
        val a = person("Host"); val g = a.plan(a.id, 4, 1, 2); a.e.threads.fill(a.id, g, 0, question("Done?"), lock = true); a.e.threads.fill(a.id, g, 1, words("Well done")); a.e.threads.start(a.id, g); until("its days") { a.book(a.id, g)!!.ready(a.e.now(), a.id) == listOf(0) && a.state(a.id, g, 1) == KnotIs.LOCKED }
        a.e.threads.open(a.id, g, 0); a.e.threads.answer(a.id, g, 0, "Yes"); assertEquals(KnotIs.READY, a.state(a.id, g, 1)); a.e.threads.open(a.id, g, 1); assertTrue(a.book(a.id, g)!!.over(a.e.now()))
    }
    @Test fun theOtherPhoneOfAPersonOpensTheDayAndSeesWhatWasOpened() = runBlocking {
        val (a, b, n) = two(); val g = a.plan(b.id, 14, 600, 2); a.e.threads.fill(b.id, g, 0, words("From two phones")); a.e.threads.start(b.id, g); until("on all three") { b.book(a.id, g)?.knots?.size == 1 && n.inside(b.id, g, 0)?.text == "From two phones" }
        a.down(); until("the tablet gives the key", 30) { b.state(a.id, g, 0) == KnotIs.READY }; a.up()
        val h = b.plan(a.id, 9, 600, 1); b.e.threads.fill(a.id, h, 0, words("Back to you")); b.e.threads.start(a.id, h); until("both can", 30) { listOf(a, n).all { it.state(b.id, h, 0) == KnotIs.READY } }; a.e.threads.open(b.id, h, 0); until("opened on one, opened on both") { n.state(b.id, h, 0) == KnotIs.OPEN && n.inside(b.id, h, 0)?.text == "Back to you" }
    }
    @Test fun whoDeletesItForThemselvesEndsItForTheOther() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 600, 600, 2); a.e.threads.fill(b.id, g, 0, words("Never")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 1 }
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), false); until("gone here") { a.book(b.id, g) == null }; until("it ends there") { b.book(a.id, g)?.let { it.stopped > 0 && it.knots.isEmpty() } == true }
        val h = a.plan(b.id, 600, 600, 2); a.e.threads.fill(b.id, h, 0, words("Never")); a.e.threads.start(b.id, h); until("it came") { b.book(a.id, h)?.knots?.size == 1 }; b.e.chats.clear(a.id, true); assertNull("gone with its chat", b.book(a.id, h)); assertTrue(b.e.tx { kvStarting(Threads.KNOT) }.isEmpty())
    }
    /** Nothing more is waited for: no time to a next knot, and it does not run any more. */
    private suspend fun Phone.rests(chat: String, id: String) = book(chat, id)!!.let { it.next(e.now()) == null && !it.runs(e.now(), this.id) && it.over(e.now()) && it.ready(e.now(), this.id).isEmpty() }
    private suspend fun Phone.never(chat: String, id: String, n: Int) = state(chat, id, n)?.name == "NEVER"
    @Test fun aBlockedMakerHoldsNothingUpAndAfterUnblockingItOpens() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 6, 600, 2); a.e.threads.fill(b.id, g, 0, words("Hm")); a.e.threads.fill(b.id, g, 1, words("Hm")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 2 }; assertFalse(b.rests(a.id, g)); b.e.chats.block(a.id, true)
        until("said at once, before its day") { b.never(a.id, g, 0) && b.never(a.id, g, 1) }; assertTrue(b.rests(a.id, g)); assertEquals("the page hears of it by itself", "NEVER", b.e.threads.bookFlow(a.id, g).first()!!.state(0, b.e.now(), b.id).name); delay(7_000); assertTrue("its day changes nothing", b.never(a.id, g, 0)); assertEquals("thread_shut", why { b.e.threads.open(a.id, g, 0) })
        assertEquals("not_connected", why { b.plan(a.id, 60, 60, 1) }); b.e.threads.heal(a.id, g); b.e.chats.block(a.id, false); until("it goes on") { b.state(a.id, g, 1) == KnotIs.SHUT && b.state(a.id, g, 0) == KnotIs.WAITS }; b.moved = 2 * 60_000; b.e.threads.heal(a.id, g); until("the key is asked for") { b.state(a.id, g, 0) == KnotIs.READY }
    }
    @Test fun aRemovedContactIsNotWaitedFor() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 600, 600, 2); a.e.threads.fill(b.id, g, 0, words("Never")); a.e.threads.start(b.id, g); val h = a.plan(b.id, 5, 600, 2, sealed = false); a.e.threads.fill(b.id, h, 0, words("On time")); a.e.threads.start(b.id, h); until("both came") { listOf(g, h).all { b.book(a.id, it)?.knots?.size == 1 } }
        a.e.chats.remove(b.id); until("they hear of it") { b.never(a.id, g, 0) }; assertTrue(b.rests(a.id, g)); assertTrue("for who made it, too", a.rests(b.id, g)); until("a key that is there already still opens") { b.state(a.id, h, 0) == KnotIs.READY }; b.e.threads.open(a.id, h, 0); assertEquals("On time", b.inside(a.id, h, 0)?.text)
    }
    @Test fun theMakerLeavesTheGroupAndTheKnotsOfTheOthersGoOn() = runBlocking {
        val (a, b, c) = three(); val room = a.e.chats.createGroup("Circle", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = a.plan(room, 16, 1, 3, fill = true); a.e.threads.fill(room, g, 0, question("Do you know?"), lock = true); a.e.threads.fill(room, g, 2, words("From me")); a.e.threads.start(room, g); until("it came") { listOf(b, c).all { it.book(room, g)?.knots?.size == 2 } }; b.e.threads.fill(room, g, 1, words("Still here")); until("all three") { listOf(a, c).all { it.book(room, g)?.knots?.size == 3 } }
        a.e.chats.leave(room); until("those of the maker stay shut") { listOf(b, c).all { it.never(room, g, 0) && it.never(room, g, 2) } }; assertEquals("the next one is that of the guest", 1, c.book(room, g)!!.next(c.e.now())); assertTrue(c.book(room, g)!!.runs(c.e.now(), c.id))
        until("a question that never comes holds nothing back", 40) { c.state(room, g, 1) == KnotIs.READY }; c.e.threads.open(room, g, 1); assertEquals("Still here", c.inside(room, g, 1)?.text); delay(2_500); assertTrue(c.never(room, g, 0) && c.never(room, g, 2)); assertTrue("nothing is waited for", c.book(room, g)!!.let { it.next(c.e.now()) == null && it.over(c.e.now()) })
    }
    @Test fun whoIsRemovedFromTheGroupAndComesBack() = runBlocking {
        val (a, b, c) = three(); val room = a.e.chats.createGroup("Circle", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = b.plan(room, 25, 600, 2); b.e.threads.fill(room, g, 0, words("Back again")); b.e.threads.start(room, g); until("it came") { listOf(a, c).all { it.book(room, g)?.knots?.size == 1 } }
        a.e.chats.removePerson(room, b.id); until("it stays shut") { listOf(a, c).all { it.never(room, g, 0) && it.rests(room, g) } }; until("and who was removed is told") { b.e.dao.chat(room)?.left == true }; assertTrue(b.rests(room, g))
        a.e.chats.addPeople(room, listOf(b.id)); until("it goes on") { listOf(a, c).all { it.state(room, g, 0) == KnotIs.SHUT } }; until("and opens", 40) { listOf(a, c).all { it.state(room, g, 0) == KnotIs.READY } }
    }
    @Test fun anAccountThatIsDeletedIsNotWaitedFor() = runBlocking {
        val (a, b, c) = three(); val room = a.e.chats.createGroup("Circle", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = b.plan(room, 6, 1, 2); b.e.threads.fill(room, g, 1, words("Never")); b.e.threads.start(room, g); until("it came") { listOf(a, c).all { it.book(room, g)?.knots?.size == 1 } }; b.e.account.deleteAccount()
        c.e.chats.send(room, "Is everybody here?"); until("the service says so") { c.never(room, g, 1) }; assertTrue(c.rests(room, g))
        until("its day", 40) { a.book(room, g)!!.times.last() < a.e.now() }; a.moved = 5 * 60_000; a.e.upkeep(); until("who writes nothing asks once, and hears it") { a.never(room, g, 1) }
    }
    @Test fun whoLeftTheGroupWaitsForNothing() = runBlocking {
        val (a, b) = pair(); val room = a.e.chats.createGroup("Circle", listOf(b.id)); until("the group") { b.e.dao.chat(room) != null }; val g = a.plan(room, 600, 600, 2); a.e.threads.fill(room, g, 0, words("Never")); a.e.threads.start(room, g); until("it came") { b.book(room, g)?.knots?.size == 1 }
        b.e.chats.leave(room); assertTrue(b.never(room, g, 0) && b.rests(room, g)); assertFalse("the maker goes on", a.rests(room, g))
    }
    @Test fun nonsenseOfAChangedAppChangesNothing() = runBlocking {
        val (a, b) = pair(); val t = b.e.now(); val day = Engine.DAY
        for (l in listOf(emptyList(), listOf(t + 9000, t + 9000), listOf(t + 9000, t + 90 * day), List(61) { t + 9000 + it }, listOf(-5L), listOf(Long.MIN_VALUE, Long.MAX_VALUE), listOf(t + 80 * day))) b.raw(a.id, ThreadState(newId(), "x", 0, l, true, made = t, at = t))
        b.raw(a.id, ThreadState("no", "x", 0, listOf(t + 9000), true, made = t, at = t)); b.raw(a.id, ThreadState(newId(), " ", 0, listOf(t + 9000), true, made = t, at = t)); b.mark(a.id, a, b.id); assertTrue(a.e.threads.booksFlow().first().isEmpty())
        val g = newId(); b.raw(a.id, ThreadState(g, "Real", 99, listOf(t + 4000, t + 900_000), false, fill = true, made = t, at = t)); val key = randomBytes(32).b64(); val part = newId()
        b.raw(a.id, ThreadPart(g, 0, t, t, "not sealed at all", key, lock = true), part); b.raw(a.id, ThreadPart(g, 9, t, t, "x")); b.raw(a.id, ThreadPart(g, -1, t, t, "x")); b.raw(a.id, ThreadPart(g, 1, t, t, "x".repeat(70_000))); b.raw(a.id, ThreadPart(g, 1, t, t, "x", file = FileRef(0, "", -4, "../", "", "h")))
        b.raw(a.id, ThreadKey(g, listOf(KnotKey(7, "x", "y")))); b.raw(a.id, ThreadAnswer(g, 1, "x", "y", at = t)); b.raw(a.id, ThreadMark(g, 3, "x", t)); b.raw(a.id, ThreadAsk(g, true, listOf(-1, 99))); b.mark(a.id, a, b.id)
        val x = a.book(b.id, g)!!; assertEquals(setOf(0), x.knots.keys); assertTrue(x.look in 0 until Threads.LOOKS); assertFalse(x.fill); until("its day") { a.state(b.id, g, 0) == KnotIs.READY }; a.e.threads.open(b.id, g, 0); assertNull("it holds nothing", a.inside(b.id, g, 0)); assertFalse("and nothing back", a.book(b.id, g)!!.knots.getValue(0).lock)
        val card = WorldCard(WorldCard.THREAD, "Not its own", newId()); b.e.tx { with(b.e.chats) { say(chat(a.id)!!, Text("words", world = card), shows = true) } }; until("it came") { a.text(b.id).any { "Not its own" in it.body } }; assertNull(a.text(b.id).last().thread())
    }
    @Test fun aLostKnotIsAskedFor() = runBlocking {
        val (a, b) = pair(); val g = a.plan(b.id, 600, 600, 2); a.e.threads.fill(b.id, g, 1, words("Again")); a.e.threads.start(b.id, g); until("it came") { b.book(a.id, g)?.knots?.size == 1 && b.e.dao.message(g) != null }
        b.e.tx { dropKvStarting(Threads.KEY); dropKvStarting(Threads.KNOT) }; b.e.threads.heal(a.id, g, a.id); until("there once more") { b.book(a.id, g)?.knots?.keys == setOf(1) }
    }

    // ---- without phones

    @Test fun anOlderAppReadsWords() { val p = Packet("x", 1, Text("A countdown", world = WorldCard(WorldCard.THREAD, "Trip", "x")), shows = true); val old = p.toBytes().decodeToString(); assertTrue(old, "newest version of the app" in old) }
    @Test fun theHourStaysTheSameWhenTheClocksChange() {
        val z = ZoneId.of("Europe/Berlin"); val t = Threads.times(LocalDate.of(2027, 3, 26), LocalDate.of(2027, 3, 30), 5, 7 * 60 + 30, z); assertEquals(5, t.size); assertEquals("one day has 23 hours", listOf(24L, 23L, 24L, 24L), t.zipWithNext { a, b -> (b - a) / Engine.HOUR }); assertTrue(Threads.fits(t))
        val gap = Threads.times(LocalDate.of(2027, 3, 27), LocalDate.of(2027, 3, 29), 3, 2 * 60 + 30, z); assertTrue("an hour that does not exist", Threads.fits(gap)); assertTrue(Threads.fits(Threads.times(LocalDate.of(2027, 9, 1), LocalDate.of(2027, 10, 30), 60, 0, z)))
    }
    @Test fun knotsAreSpreadAndTheLastDayAlwaysHasOne() {
        val z = ZoneId.of("UTC"); val a = LocalDate.of(2027, 5, 1)
        for (days in 1..60) for (n in 1..days) { val b = a.plusDays(days - 1L); val t = Threads.times(a, b, n, 540, z); assertEquals("$days $n", n, t.size); assertTrue("$days $n", Threads.fits(t)); assertEquals(b.atTime(9, 0).atZone(z).toInstant().toEpochMilli(), t.last()); if (n > 1) assertEquals(a.atTime(9, 0).atZone(z).toInstant().toEpochMilli(), t.first()) }
    }
    @Test fun aKeyOpensOnlyItsOwnKnot() {
        val k = randomBytes(32); val x = KnotInside(KnotInside.CLUE, "Under the stone"); val s = Threads.seal(x, k, Threads.aad("t", 1, "p")); assertEquals(x, Threads.unseal(s, k.b64(), Threads.aad("t", 1, "p"))); assertNull(Threads.unseal(s, k.b64(), Threads.aad("t", 2, "p"))); assertNull(Threads.unseal(s, randomBytes(32).b64(), Threads.aad("t", 1, "p"))); assertNull(Threads.unseal("??", "??", ByteArray(0)))
        assertEquals("its length tells little", s.length, Threads.seal(KnotInside(KnotInside.CLUE, "x"), k, ByteArray(0)).length)
        assertEquals(listOf(1), Threads.picked(KnotInside(5, "q", options = listOf("a", "b")), listOf(9, 1, 0))); assertEquals(listOf(1, 0), Threads.picked(KnotInside(5, "q", options = listOf("a", "b"), many = true), listOf(1, 1, 0)))
    }
    @Test fun theNextKnotAndTheEnd() {
        fun k(n: Int, open: Long = 0) = n to Knot("p$n", "a", 1, 1, "k", opened = open)
        val b = ThreadBook("i", "c", "a", "t", 0, listOf(100, 200, 300), true, made = 1, at = 1, knots = mapOf(k(0, 150), k(2)))
        assertEquals("the empty one is passed over", 2, b.next(120)); assertNull(b.next(300)); assertEquals(KnotIs.EMPTY, b.state(1, 250, "b")); assertTrue(b.runs(300, "b")); assertFalse("everything is open", b.copy(knots = mapOf(k(0, 1), k(2, 1))).runs(300 + Engine.DAY, "b")); assertTrue(b.over(300)); assertFalse(b.copy(draft = true).over(999)); assertNotNull(b.copy(knots = emptyMap()).next(10)); assertEquals(KnotIs.SHUT, b.copy(stopped = 250).state(2, 400, "b"))
    }
}
