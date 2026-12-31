package app.relay.core

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The small signs between two people: greetings that both want, support without words, "I answer later", thank-you patches, a time that suits both, and a question asked before. */
@RunWith(RobolectricTestRunner::class)
class NearsTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.now(zone).toEpochDay()
    private fun at(h: Int, m: Int, d: Long = today) = LocalDate.ofEpochDay(d).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private fun Phone.book(x: Phone) = runBlocking { e.nears.of(x.id) }
    private fun Phone.said(x: Phone) = runBlocking { e.tx { latest(x.id, 50).map { it.message }.filter { it.mine && it.kind == MessageKind.TEXT }.reversed().map { it.body } } }
    private suspend fun Phone.due(now: Long) = e.nears.due(now, zone) { if (it) "Good morning" else "Good night" }

    @Test fun aGreetingGoesOutOnlyWhenBothWantIt() = runBlocking {
        val (a, b) = pair(); val d = today + 1
        a.e.nears.greet(b.id, true); until("told") { b.book(a).theirs.greets }; assertNull("one alone is not enough", a.e.nears.next(at(5, 0, d), zone)); a.due(at(7, 0, d)); assertTrue(a.said(b).isEmpty())
        b.e.nears.greet(a.id, true); until("both") { a.book(b).greeting }
        assertEquals(at(7, 0, d), a.e.nears.next(at(5, 0, d), zone)); a.due(at(6, 59, d)); assertTrue("not before its time", a.said(b).isEmpty())
        a.due(at(7, 0, d)); assertEquals(listOf("Good morning"), a.said(b)); a.due(at(7, 1, d)); assertEquals("once a day", 1, a.said(b).size)
        assertEquals("the evening is next", at(22, 0, d), a.e.nears.next(at(7, 1, d), zone)); a.due(at(22, 0, d)); assertEquals(listOf("Good morning", "Good night"), a.said(b))
        b.e.nears.greet(a.id, false); until("ended by the other one") { !a.book(b).greeting }; assertNull(a.e.nears.next(at(5, 0, d + 1), zone))
    }
    @Test fun whoComesTooLateSaysNothing() = runBlocking {
        val (a, b) = pair(); val d = today + 1; a.e.nears.greet(b.id, true); b.e.nears.greet(a.id, true); until("both") { a.book(b).greeting }
        a.due(at(8, 1, d)); assertTrue("the phone was off at seven", a.said(b).isEmpty()); assertEquals(at(22, 0, d), a.e.nears.next(at(8, 1, d), zone))
        a.due(at(22, 59, d)); assertEquals(listOf("Good night"), a.said(b))
    }
    @Test fun whoHasWrittenThisMorningHasSaidIt() = runBlocking {
        val (a, b) = pair(); a.e.nears.greet(b.id, true); b.e.nears.greet(a.id, true); until("both") { a.book(b).greeting }
        val now = System.currentTimeMillis(); val z = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.of("UTC")); val here = ZoneId.ofOffset("", java.time.ZoneOffset.ofTotalSeconds(((7 * 60 + 5) - (z.hour * 60 + z.minute)).let { m -> if (m < -12 * 60) m + 1440 else if (m > 14 * 60) m - 1440 else m } * 60))
        a.e.chats.send(b.id, "Up already?"); a.e.nears.due(now, here) { "Good morning" }; assertEquals("it is five past seven there", listOf("Up already?"), a.said(b))
    }
    @Test fun onlyTheTimesOfAMorningAndAnEveningAreTaken() = runBlocking {
        val (a, b) = pair(); a.e.nears.hours(b.id, 5 * 60 + 30, 23 * 60); assertEquals(5 * 60 + 30, a.book(b).morning)
        assertTrue(runCatching { a.e.nears.hours(b.id, 13 * 60, 23 * 60) }.isFailure); assertTrue(runCatching { a.e.nears.hours(b.id, 6 * 60, 9 * 60) }.isFailure)
    }

    @Test fun supportIsSeenAnsweredAndTakenBack() = runBlocking {
        val (a, b) = pair(); a.e.nears.support(b.id, true); until("seen") { b.book(a).let { it.needs(it.theirs, b.e.now()) } > 0 }
        assertEquals("no message stands for it", 0, a.said(b).size); b.e.nears.here(a.id); until("answered") { a.book(b).let { it.theirs.heard == it.mine.support && it.mine.support > 0 } }
        val x = b.book(a); assertEquals("after a day it has gone", 0L, x.needs(x.theirs, b.e.now() + Engine.DAY + 60_000))
        a.e.nears.support(b.id, false); until("taken back") { b.book(a).theirs.support == 0L }; a.e.nears.support(b.id, true); assertEquals("a new one is not yet answered", 0L, a.book(b).theirs.heard)
    }
    @Test fun anAnswerToAnOlderCallForSupportCountsForNothing() = runBlocking {
        val (a, b) = pair(); a.e.nears.support(b.id, true); until("seen") { b.book(a).theirs.support > 0 }
        b.e.tx { with(b.e.chats) { say(chat(a.id)!!, NearSign(Nears.HERE, b.e.now(), target = "17")) } }; b.e.chats.send(a.id, "Mark"); until("came") { a.e.tx { latest(b.id, 9).any { it.message.body == "Mark" } } }; assertEquals(0L, a.book(b).theirs.heard)
    }

    @Test fun aPromiseStandsUntilTheyWrite() = runBlocking {
        val (a, b) = pair(); val g = a.e.chats.send(b.id, "Shall we take the early train?"); until("came") { b.e.dao.message(g) != null }
        b.e.nears.promise(b.e.dao.message(g)!!, true); until("promised") { g in a.book(b).promised }; assertTrue(g in b.book(a).promised)
        a.e.chats.send(b.id, "No hurry"); assertTrue("the one who waits may write", g in a.book(b).promised)
        b.e.chats.send(a.id, "Yes, the early one"); assertFalse(g in b.book(a).promised); until("answered") { g !in a.book(b).promised }
        b.e.nears.promise(b.e.dao.message(g)!!, true); until("again") { g in a.book(b).promised }; b.e.nears.promise(b.e.dao.message(g)!!, false); until("taken back") { g !in a.book(b).promised }
        a.e.nears.promise(a.e.dao.message(g)!!, true); assertFalse("not for one's own message", g in a.book(b).promised)
    }

    @Test fun aPatchComesOnceAndNotWithoutEnd() = runBlocking {
        val (a, b) = pair(); a.e.nears.thank(b.id, 2, "  For listening  "); until("came") { b.book(a).patches.size == 1 }
        val p = b.book(a).patches.single(); assertEquals("For listening", p.text); assertEquals(2, p.kind); assertFalse(p.mine); assertTrue(a.book(b).patches.single().mine)
        repeat(Nears.A_DAY - 1) { a.e.nears.thank(b.id, 0, "") }; val x = runCatching { a.e.nears.thank(b.id, 0, "") }.exceptionOrNull(); assertEquals("patches_a_day", x?.message); assertTrue(runCatching { a.e.nears.thank(b.id, 9, "") }.isFailure)
        until("all came") { b.book(a).patches.size == Nears.A_DAY }
        a.e.tx { with(a.e.chats) { say(chat(b.id)!!, NearSign(Nears.PATCH, a.e.now(), target = p.id, text = "Another", kind = 1)); say(chat(b.id)!!, NearSign(Nears.PATCH, a.e.now(), target = "../x", kind = 1)); say(chat(b.id)!!, NearSign("something new", a.e.now())) } }
        a.e.chats.send(b.id, "Mark"); until("read") { b.e.tx { latest(a.id, 30).any { it.message.body == "Mark" } } }; assertEquals("a changed app adds none", Nears.A_DAY, b.book(a).patches.size); assertEquals("For listening", b.book(a).patches.first { it.id == p.id }.text)
    }
    /** One number for both, whoever sewed; also when one of them has deleted the chat, and when a changed app says nonsense. */
    @Test fun theThankYousOfBothAreCountedTogether() = runBlocking {
        val (a, b) = pair(); a.e.nears.thank(b.id, 0, ""); a.e.nears.thank(b.id, 1, ""); until("two came") { b.book(a).sewn == 2 }; b.e.nears.thank(a.id, 2, ""); until("three on both") { a.book(b).sewn == 3 && b.book(a).sewn == 3 }
        a.e.tx { put(Kv(Nears.KEY + b.id, json.encodeToString(NearBook.serializer(), NearBook()).encodeToByteArray())) }; assertEquals("the chat was deleted here", 0, a.book(b).sewn)
        b.e.nears.thank(a.id, 3, ""); until("the number comes back") { a.book(b).sewn == 4 }; a.e.nears.thank(b.id, 0, ""); until("and goes on") { b.book(a).sewn == 5 && a.book(b).sewn == 5 }
        a.e.tx { with(a.e.chats) { say(chat(b.id)!!, NearSign(Nears.PATCH, a.e.now(), target = newId(), kind = 1, n = Int.MAX_VALUE)); say(chat(b.id)!!, NearSign(Nears.PATCH, a.e.now(), target = newId(), kind = 1, n = -9)) } }
        until("both came") { b.book(a).patches.size == 7 }; assertEquals("never without end", Nears.MOST, b.book(a).sewn)
    }
    @Test fun oneNoIsEnoughForBoth() = runBlocking {
        val (a, b) = pair(); assertTrue(a.book(b).counting); b.e.nears.count(a.id, false); until("off on both") { !a.book(b).counting && !b.book(a).counting }
        a.e.nears.thank(b.id, 0, ""); until("a patch still comes") { b.book(a).patches.size == 1 }
        b.e.nears.count(a.id, true); until("on again") { a.book(b).counting }; assertEquals("none was lost", 1, a.book(b).sewn)
    }
    /** Two sew at the same moment; and more than the list keeps. */
    @Test fun noneIsForgottenWhenTheListIsFull() = runBlocking {
        val (a, b) = pair(); val old = (1..Nears.MANY).map { Patch("old-%04d".format(it), it % 2 == 0, 0, "", it.toLong()) }
        a.e.tx { put(Kv(Nears.KEY + b.id, json.encodeToString(NearBook.serializer(), NearBook(patches = old)).encodeToByteArray())) }; b.e.tx { put(Kv(Nears.KEY + a.id, json.encodeToString(NearBook.serializer(), NearBook(patches = old)).encodeToByteArray())) }
        assertEquals(Nears.MANY, a.book(b).sewn); a.e.nears.thank(b.id, 0, ""); b.e.nears.thank(a.id, 0, ""); until("both on both") { a.book(b).sewn == Nears.MANY + 2 && b.book(a).sewn == Nears.MANY + 2 }; assertEquals(Nears.MANY, a.book(b).patches.size)
    }

    @Test fun nothingWorksWithoutAConnectionAndNothingIsLeftBehind() = runBlocking {
        val (a, b) = pair(); a.e.nears.support(b.id, true); until("seen") { b.book(a).theirs.support > 0 }
        b.e.chats.block(a.id, true); assertTrue(runCatching { b.e.nears.support(a.id, true) }.isFailure); b.e.chats.block(a.id, false)
        a.e.chats.clear(b.id, true); assertEquals("the chat took it along", NearBook(), a.book(b))
    }

    @Test fun aTimeThatSuitsBothNeedsFourDays() = runBlocking {
        val (a, b) = pair(); a.e.chats.send(b.id, "Hello"); val h = 20 * 2 + 1
        for (d in 3L downTo 1) a.e.tx { with(a.e.nears) { together(b.id, at(20, 40, today - d), zone) } }; assertNull("three days are not enough", Nears.suits(a.book(b), today))
        a.e.tx { with(a.e.nears) { together(b.id, at(20, 59, today), zone); together(b.id, at(9, 0, today), zone) } }; assertEquals(h, Nears.suits(a.book(b), today))
        assertNull("two weeks later nothing of it counts", Nears.suits(a.book(b), today + 14)); assertTrue("and the other one hears nothing of it", b.book(a).mine.days.isEmpty())
        a.e.tx { with(a.e.nears) { together(b.id, at(20, 40, today + 20), zone) } }; assertEquals("old days are thrown away", setOf(today + 20), a.book(b).theirs.days.keys)
    }

    @Test fun aCallCountsForEveryHalfHourItTouched() = runBlocking {
        val (a, b) = pair(); val end = a.e.now(); a.e.chats.saveCall(CallRow("call-1", b.id, b.id, false, false, end - 61 * 60_000, end - 60 * 60_000, end, CallEnd.DONE))
        val n = a.book(b).theirs.days.values.sumOf { java.lang.Long.bitCount(it) }; assertTrue("an hour touches two or three: $n", n in 3..3)
        a.e.chats.saveCall(CallRow("call-2", b.id, b.id, false, false, end, 0, end + 1, CallEnd.MISSED)); assertEquals("nobody spoke", n, a.book(b).theirs.days.values.sumOf { java.lang.Long.bitCount(it) })
    }
    @Test fun aGreetingCarriesItsSignAndDisappearsLikeAnyMessage() = runBlocking {
        val (a, b) = pair(); a.e.nears.greet(b.id, true); b.e.nears.greet(a.id, true); until("both") { a.book(b).greeting }; a.e.nears.words(b.id, " Rise and shine ", "")
        a.e.chats.change(b.id) { it.copy(timer = 3600) }; a.due(at(7, 0, today + 1)); assertEquals(listOf("Rise and shine"), a.said(b))
        until("there") { b.e.tx { latest(a.id, 9).any { it.message.body == "Rise and shine" } } }; val m = b.e.tx { latest(a.id, 9).first { it.message.body == "Rise and shine" }.message }
        assertTrue(m.memory()!!.greets()); assertEquals(3600, m.timer)
    }

    @Test fun theSameQuestionIsFoundAndAnotherOneIsNot() = runBlocking {
        val (a, b) = pair(); val g = a.e.chats.send(b.id, "When does the train to Madurai leave?"); a.e.chats.send(b.id, "The train to Madurai was nice"); a.e.chats.send(b.id, "What is the code of the door?")
        assertNull("that was a moment ago", a.e.nears.asked(b.id, "When does the Madurai train leave?")); a.e.tx { update(message(g)!!.copy(at = a.e.now() - Engine.DAY)) }
        assertEquals(g, a.e.nears.asked(b.id, "when does the Madurai train leave")?.guid); assertNull(a.e.nears.asked(b.id, "When does the bus to Salem leave?")); assertNull("no question", a.e.nears.asked(b.id, "The train to Madurai leaves")); assertNull(a.e.nears.asked(b.id, "When?"))
        assertTrue("Tamil too", Nears.asks("எப்போது ரயில் வரும்") && Nears.alike("எப்போது ரயில் மதுரை வரும்?", "மதுரை ரயில் எப்போது வரும்?") == 1f)
        assertNotNull(g)
    }
}
