package app.relay.core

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
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Who sets a reminder or a wake-up hears what became of it on the other phone: opened, wiped away, answered, left lying, or not a word. */
@RunWith(RobolectricTestRunner::class)
class ToldTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    private val scope = CoroutineScope(Dispatchers.Default)
    private val heard = CopyOnWriteArrayList<Event.Nudged>()
    private val zone = ZoneId.systemDefault()
    @Before fun up() { relay = Relay() }
    @After fun down() { scope.cancel(); phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); listen(a); return a to b }
    private fun listen(a: Phone) { scope.launch { a.e.events.collect { if (it is Event.Nudged) heard += it } } }
    private suspend fun Phone.mark(id: String, who: Phone) = e.tx { seenOf(id).find { it.who == who.id } }
    /** [a] reminds [to] two minutes from now; it is on their phone. */
    private suspend fun soon(a: Phone, chat: String, to: List<Phone>, text: String = "Take the tablets"): String {
        val t = ZonedDateTime.now(zone).plusMinutes(2)
        val id = a.e.together.remind(chat, text, to.map { it.id }, listOf(t.hour * 60 + t.minute), Repeat.ONCE, 0, t.toLocalDate().toEpochDay(), 0)
        to.forEach { b -> until("there") { b.e.dao.nudge(id) != null } }; return id
    }
    /** It rings on the phone of [b]: the slot it rang for. */
    private suspend fun ring(b: Phone, id: String): Long {
        b.e.together.plan(System.currentTimeMillis(), zone); val n = b.e.dao.nudge(id)!!; val at = maxOf(n.next, n.snooze)
        val d = b.e.together.due(at, zone).single { it.nudge.id == id }; b.e.together.rung(d, true, at, zone); return d.slot
    }

    @Test fun wipedAwayOpenedAndDoneAreEachTold() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); val slot = ring(b, id)
        until("rang") { a.mark(id, b)?.state == Answer.RANG }; assertTrue("that it rings is no news", heard.isEmpty())
        b.e.together.noticed(id, slot, Answer.WIPED)
        until("wiped away") { heard.any { it.what == Answer.WIPED } }; assertEquals(listOf(b.id), heard.first().who)
        b.e.together.looked(a.id); until("opened later all the same") { heard.any { it.what == Answer.SEEN } }
        b.e.together.noticed(id, slot, Answer.WIPED); b.e.together.answer(id, slot, Answer.DONE); until("done") { heard.any { it.what == Answer.DONE } }
        b.e.together.noticed(id, slot, Answer.WIPED); b.e.together.looked(a.id); Thread.sleep(600)
        assertEquals("each once, and nothing undoes an answer", listOf(Answer.WIPED, Answer.SEEN, Answer.DONE), heard.map { it.what }); assertEquals(Answer.DONE, a.mark(id, b)!!.state)
    }

    /** Opened and wiped away are read receipts of a kind: without them they are neither sent nor shown. An answer always is. */
    @Test fun withoutReadReceiptsOnlyAnAnswerIsTold() = runBlocking {
        val (a, b) = pair(); b.e.save { it.copy(readReceipts = false) }
        val id = soon(a, b.id, listOf(b)); val slot = ring(b, id); until("rang") { a.mark(id, b)?.state == Answer.RANG }
        b.e.together.noticed(id, slot, Answer.WIPED); b.e.together.looked(a.id); Thread.sleep(600); assertEquals(Answer.RANG, a.mark(id, b)!!.state)
        b.e.save { it.copy(readReceipts = true) }; a.e.save { it.copy(readReceipts = false) }
        b.e.together.noticed(id, slot, Answer.WIPED); until("sent") { b.mark(id, b)?.state == Answer.WIPED }; Thread.sleep(600); assertEquals("it goes both ways", Answer.RANG, a.mark(id, b)!!.state); assertTrue(heard.isEmpty())
        b.e.together.answer(id, slot, Answer.DONE); until("the answer") { heard.any { it.what == Answer.DONE } }
    }

    /** It rang and lies there: after a quarter of an hour that is said, once. */
    @Test fun leftLyingIsSaidOnce() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); ring(b, id); until("rang") { a.mark(id, b)?.state == Answer.RANG }
        val rang = a.mark(id, b)!!.stateAt; assertEquals(rang + Together.SILENCE, a.e.together.nextQuiet(rang + 1))
        assertTrue(a.e.together.quiet(rang + Together.SILENCE - 1).isEmpty())
        val x = a.e.together.quiet(rang + Together.SILENCE).single(); assertEquals(Told.QUIET to listOf(b.id), x.what to x.who)
        assertTrue("once", a.e.together.quiet(rang + 2 * Together.SILENCE).isEmpty()); assertNull(a.e.together.nextQuiet(rang + 2 * Together.SILENCE))
    }

    /** Their phone is off: no word comes, and that is said too. When it is on again and rings, the news is put right. */
    @Test fun noWordIsSaidAndPutRight() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); until("their word") { a.mark(id, b) != null }; b.down()
        val n = a.e.dao.nudge(id)!!; val due = Nudges.instant(Nudges.slot(n.start, n.clock.single()), zone)
        assertEquals(due + Together.SILENCE, a.e.together.nextQuiet(a.e.now())); assertEquals(Told.NO_WORD, a.e.together.quiet(due + Together.SILENCE).single().what)
        assertTrue("once", a.e.together.quiet(due + 2 * Together.SILENCE).isEmpty())
        b.up(); ring(b, id); until("it rings after all") { heard.any { it.what == Answer.RANG } }
    }

    /** A day without my own phone: what is long over is not told any more, and of many times only the last one. */
    @Test fun whatIsLongOverIsNotTold() = runBlocking {
        val (a, b) = pair(); val day = ZonedDateTime.now(zone).toLocalDate().plusDays(1).toEpochDay()
        val id = a.e.together.remind(b.id, "Water", listOf(b.id), listOf(8 * 60, 9 * 60, 10 * 60), Repeat.DAILY, 0, day, 0); until("there") { a.mark(id, b) != null }
        fun at(d: Long, h: Int, m: Int = 0) = Nudges.instant(Nudges.slot(d, h * 60 + m), zone)
        assertEquals("one for three times", 1, a.e.together.quiet(at(day, 11)).size); assertEquals(at(day + 1, 8, 15), a.e.together.nextQuiet(at(day, 11)))
        assertTrue("the day after that it is over", a.e.together.quiet(at(day + 1, 20)).isEmpty())
    }

    @Test fun onceMoreRingsAgainButNotForEver() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); assertFalse("nothing has rung", a.e.together.ringAgain(id)); val slot = ring(b, id)
        b.e.together.noticed(id, slot, Answer.WIPED); until("wiped") { a.mark(id, b)?.state == Answer.WIPED }
        assertTrue(a.e.together.ringAgain(id)); assertFalse("not twice in a minute", a.e.together.ringAgain(id)); until("asked") { b.e.dao.nudge(id)!!.snooze > 0 }
        assertEquals("for the same time of day", slot, ring(b, id)); until("rings again") { a.mark(id, b)?.state == Answer.RANG }
        suspend fun ask(s: Long = slot, at: Long = a.e.now()) { a.e.tx { with(a.e) { post(NudgeAgain(id, s, at), listOf(b.id), chat = b.id) } }; a.e.kick(); Thread.sleep(500) }
        ask(at = a.e.now() - 2 * Engine.HOUR); assertEquals("an old wish", 0L, b.e.dao.nudge(id)!!.snooze); ask(s = slot - 1); assertEquals("another time", 0L, b.e.dao.nudge(id)!!.snooze)
        repeat(2) { ask(); until("again") { b.e.dao.nudge(id)!!.snooze > 0 }; ring(b, id) }; ask(); assertEquals("three times are enough", 0L, b.e.dao.nudge(id)!!.snooze)
        b.e.together.answer(id, slot, Answer.DONE); until("done") { a.mark(id, b)?.state == Answer.DONE }; a.e.tx { put(Kv("nudgeTell/$id", "{}".encodeToByteArray())) }; assertFalse("it is done", a.e.together.ringAgain(id))
    }

    @Test fun offMeansOffAndIsTold() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); val slot = ring(b, id); until("rang") { a.mark(id, b)?.state == Answer.RANG }
        b.e.together.turnOff(id, true); until("told") { heard.any { it.what == Told.OFF } }
        assertFalse(a.e.together.ringAgain(id)); a.e.tx { with(a.e) { post(NudgeAgain(id, slot, a.e.now()), listOf(b.id), chat = b.id) } }; a.e.kick(); Thread.sleep(600); assertEquals("a changed app gets no ringing out of it", 0L, b.e.dao.nudge(id)!!.snooze)
        assertNull("nobody waits for an answer", a.e.together.nextQuiet(a.e.now()))
    }

    @Test fun howMuchToHearIsChosen() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); a.e.together.tellMe(id, NudgeTell.OPEN); assertEquals(NudgeTell.OPEN, a.e.together.tellFlow(id).first().mode); val slot = ring(b, id)
        b.e.together.looked(a.id); until("opened") { a.mark(id, b)?.state == Answer.SEEN }; b.e.together.answer(id, slot, Answer.DONE); until("done") { a.mark(id, b)?.state == Answer.DONE }; assertTrue("all is well: not a word", heard.isEmpty())
        val two = soon(a, b.id, listOf(b), "Lock the door"); a.e.together.tellMe(two, NudgeTell.OPEN); val s2 = ring(b, two); until("rang") { a.mark(two, b)?.state == Answer.RANG }; b.e.together.noticed(two, s2, Answer.WIPED); until("but this") { heard.any { it.what == Answer.WIPED } }
        val three = soon(a, b.id, listOf(b), "Call home"); a.e.together.tellMe(three, NudgeTell.NONE); ring(b, three); until("rang") { a.mark(three, b)?.state == Answer.RANG }; assertNull(a.e.tx { nudge(three) }.let { a.e.together.nextQuiet(a.e.now()) })
    }

    /** Somebody else of the chat cannot make it ring, and a reminder of one's own tells nobody. */
    @Test fun onlyTheOneWhoSetItMayAsk() = runBlocking {
        val (a, b) = pair(); val id = soon(a, b.id, listOf(b)); val slot = ring(b, id); until("rang") { a.mark(id, b)?.state == Answer.RANG }
        assertEquals("not_yours", runCatching { b.e.together.ringAgain(id) }.exceptionOrNull()?.message)
        b.e.tx { with(b.e) { post(NudgeAgain(id, slot, b.e.now()), listOf(a.id), chat = a.id) } }; b.e.kick(); Thread.sleep(500); assertEquals(0L, a.e.dao.nudge(id)!!.snooze)
        val own = soon(a, b.id, listOf(a), "Mine"); assertNull("only mine: nobody is waited for", a.e.together.nextQuiet(a.e.now())?.takeIf { it > a.mark(id, b)!!.stateAt + Together.SILENCE }); a.e.together.noticed(own, 0, Answer.WIPED); assertNull(a.mark(own, a))
    }

    /** In a group: two did not answer, and that is one piece of news. */
    @Test fun aGroupIsOnePieceOfNews() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c); val g = a.e.chats.createGroup("Trip", listOf(b.id, c.id)); until("both in it") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        val id = soon(a, g, listOf(b, c)); ring(b, id); ring(c, id); until("rang") { a.mark(id, b)?.state == Answer.RANG && a.mark(id, c)?.state == Answer.RANG }
        val late = maxOf(a.mark(id, b)!!.stateAt, a.mark(id, c)!!.stateAt) + Together.SILENCE; val x = a.e.together.quiet(late).single(); assertEquals(setOf(b.id, c.id), x.who.toSet())
        b.e.together.answer(id, b.mark(id, b)!!.slot, Answer.DONE); until("done") { a.mark(id, b)?.state == Answer.DONE }; assertTrue(a.e.together.ringAgain(id)); until("only who has not answered") { c.e.dao.nudge(id)!!.snooze > 0 }; Thread.sleep(400); assertEquals(0L, b.e.dao.nudge(id)!!.snooze)
    }

    /** A wake-up wiped away goes on ringing, and the one who asked hears each step. */
    @Test fun aWakeUpTellsEachStep() = runBlocking {
        val (a, b) = pair(); val woke = CopyOnWriteArrayList<Int>(); scope.launch { a.e.events.collect { if (it is Event.Woke) woke += a.e.dao.wake(it.id)!!.state } }
        val day = ZonedDateTime.now(zone).toLocalDate().plusDays(1).toEpochDay(); val id = a.e.wakes.ask(b.id, 360, Repeat.ONCE, 0, day); until("asked") { b.e.dao.wake(id) != null }; b.e.wakes.agree(id, true); until("agreed") { a.e.dao.wake(id)?.yes == Yes.YES }
        b.e.wakes.plan(System.currentTimeMillis(), zone); val six = b.e.dao.wake(id)!!.next
        suspend fun hears(s: Int) = until("hears $s") { a.e.dao.wake(id)?.state == s && s in woke }
        b.e.wakes.ringing(id, six); hears(Woken.RINGS); b.e.wakes.noticed(id, Woken.WIPED, six + 5_000); hears(Woken.WIPED); val again = b.e.dao.wake(id)!!.next; assertEquals("it goes on", six + Wakes.RING + Wakes.PAUSE, again)
        b.e.wakes.ringing(id, again); until("rings again") { a.e.dao.wake(id)?.state == Woken.RINGS }; b.e.wakes.noticed(id, Woken.SEEN, again + 1_000); hears(Woken.SEEN); b.e.wakes.noticed(id, Woken.WIPED, again + 2_000); assertEquals("opened stays opened", Woken.SEEN, b.e.dao.wake(id)!!.state)
        b.e.wakes.accepted(id, again + 3_000); hears(Woken.ANSWERED); b.e.wakes.nap(id, 5, again + 9_000); hears(Woken.LATER); b.e.wakes.noticed(id, Woken.WIPED, again + 10_000); assertEquals(Woken.LATER, b.e.dao.wake(id)!!.state)
        b.e.wakes.awake(id, again + 20_000, zone); hears(Woken.AWAKE)
    }

    /** Also without "call if nobody answers": a phone that was off is told of. */
    @Test fun aSilentPhoneIsToldWithoutTheCallToo() = runBlocking {
        val (a, b) = pair(); val day = ZonedDateTime.now(zone).toLocalDate().plusDays(1).toEpochDay(); val id = a.e.wakes.ask(b.id, 360, Repeat.ONCE, 0, day); until("asked") { b.e.dao.wake(id) != null }; b.e.wakes.agree(id, true); until("agreed") { a.e.dao.wake(id)?.yes == Yes.YES }
        val six = Nudges.instant(Nudges.slot(day, 360), zone); assertEquals(six + Wakes.SILENCE, a.e.wakes.nextUnheard()); assertEquals(listOf(id), a.e.wakes.silent(six + Wakes.SILENCE).map { it.id }); assertFalse("but no call is offered", a.e.wakes.callNow(id, six + Wakes.SILENCE))
    }
}
