package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The silent SOS between real phones: ten seconds to take it back, one message to everybody chosen, the place after it, and "I am safe" (docs/audits/EDGES-SOS.md). */
@RunWith(RobolectricTestRunner::class)
class SosTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    /** Host has chosen Guest and Player. */
    private suspend fun three(wired: Boolean = false, live: Int = 60): Triple<Phone, Phone, Phone> {
        val a = person("Host", wired); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        a.e.sos.prepare { it.copy(people = listOf(b.id, c.id), words = "Please help me", live = live) }
        return Triple(a, b, c)
    }
    private suspend fun Phone.send() = e.sos.due { if (it.test) "TEST. ${it.words}" else "SOS. ${it.words}" }
    private suspend fun Phone.wait() { moved += Soses.WAIT + 500 }
    private suspend fun Phone.sos(test: Boolean = false): SosRun { e.sos.press(test); wait(); return send()!! }
    private suspend fun link(a: Phone, n: Phone) = coroutineScope {
        val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await(); n.online()
    }

    @Test fun itWaitsTenSecondsAndGoesToEverybodyChosen() = runBlocking {
        val (a, b, c) = three(); val (r, began) = a.e.sos.press(false); assertTrue(began); assertEquals(Soses.WAIT, r.due - r.at)
        assertNull("not before its time", a.send()); assertTrue(a.text(b.id).isEmpty())
        a.wait(); val x = a.send()!!; assertTrue(x.out); assertEquals(setOf(b.id, c.id), x.sent.keys); assertNull("only once", a.send())
        for (p in listOf(b, c)) {
            until("heard") { p.e.sos.heard(a.id) != null }; val h = p.e.sos.heard(a.id)!!
            assertEquals(r.id, h.id); assertFalse(h.test); assertEquals(r.at, h.at); assertEquals("SOS. Please help me", h.words); assertEquals(0L, h.safe); assertFalse(h.looked)
            assertEquals(listOf("SOS. Please help me"), p.text(a.id).map { it.body })
        }
        b.e.sos.look(a.id); assertTrue(b.e.sos.heard(a.id)!!.looked)
    }

    @Test fun takenBackInTimeNobodyHearsOfIt() = runBlocking {
        val (a, b, _) = three(); a.e.sos.press(false); assertTrue(a.e.sos.takeBack()); assertNull(a.e.sos.run()); a.wait(); assertNull(a.send())
        a.e.chats.send(b.id, "Mark"); until("came") { b.text(a.id).size == 1 }; assertNull(b.e.sos.heard(a.id))
        a.sos(); assertFalse("too late", a.e.sos.takeBack()); assertTrue(a.e.sos.run()!!.out)
    }

    @Test fun pressedAgainNothingNewBeginsAndNothingIsTakenBack() = runBlocking {
        val (a, _, _) = three(); val first = a.e.sos.press(false).first
        a.e.sos.press(false).let { (r, began) -> assertEquals(first.id, r.id); assertFalse(began) }
        a.wait(); a.send(); a.e.sos.press(false).let { (r, began) -> assertEquals("shortly after", first.id, r.id); assertFalse(began) }
        a.moved += Soses.AGAIN; a.e.sos.press(false).let { (r, began) -> assertNotEquals("later it is a new call for help", first.id, r.id); assertTrue(began) }
    }

    @Test fun aRealOneTakesThePlaceOfATestAndNeverTheOtherWayRound() = runBlocking {
        val (a, b, _) = three(); a.e.sos.press(true); val (r, began) = a.e.sos.press(false); assertTrue(began); assertFalse(r.test)
        assertFalse("a test does not replace it", a.e.sos.press(true).second); a.wait(); a.send(); until("heard") { b.e.sos.heard(a.id) != null }
        assertFalse(a.e.sos.press(true).second); assertFalse(b.e.sos.heard(a.id)!!.test)
    }

    @Test fun aTestSaysSoOnBothPhonesAndEndsWithoutAWord() = runBlocking {
        val (a, b, _) = three(); val r = a.sos(test = true); assertTrue(r.test); assertEquals("a test shares no live place", 0, r.live)
        until("heard") { b.e.sos.heard(a.id) != null }; assertTrue(b.e.sos.heard(a.id)!!.test); assertEquals("TEST. Please help me", b.text(a.id).single().body)
        assertEquals(SosRun.OVER, a.e.sos.safe("I am safe")!!.step); a.e.chats.send(b.id, "Mark"); until("came") { b.text(a.id).size == 2 }; assertEquals("Mark", b.text(a.id).last().body)
    }

    @Test fun iAmSafeEndsItForEverybody() = runBlocking {
        val (a, b, c) = three(); assertNull("nothing runs", a.e.sos.safe("I am safe")); a.sos()
        for (p in listOf(b, c)) until("heard") { p.e.sos.heard(a.id) != null }
        a.e.sos.safe("I am safe"); assertNull("only once", a.e.sos.safe("I am safe"))
        for (p in listOf(b, c)) { until("safe") { p.e.sos.heard(a.id)!!.safe > 0 }; assertEquals("I am safe", p.text(a.id).last().body) }
    }

    @Test fun thePlaceFollowsAndNeverHoldsTheWordsUp() = runBlocking {
        val (a, b, c) = three(live = 0); assertNull("nothing runs", a.e.sos.place(Place(48.0, 16.0, 400f))); val r = a.sos(); until("words first") { b.e.sos.heard(a.id) != null }
        assertNull(b.e.sos.placeFlow(a.id, r.at).first()); assertEquals(2, a.e.sos.place(Place(48.0, 16.0, 400f))!!.places.size); assertNull("once", a.e.sos.place(Place(1.0, 1.0, 4f)))
        for (p in listOf(b, c)) until("the place") { p.e.sos.placeFlow(a.id, r.at).first() != null }
        a.e.sos.closer(48.5, 16.0, 300f); a.e.sos.closer(48.2, 16.1, 10f)
        fun read() = runBlocking { json.decodeFromString(Content.serializer(), b.e.sos.placeFlow(a.id, r.at).first()!!.extra) as Place }
        until("a much better one takes its place") { read().lat == 48.2 }
    }

    @Test fun whoWantsNoPlaceSendsNone() = runBlocking {
        val (a, _, _) = three(); a.e.sos.prepare { it.copy(place = false) }; a.sos(); assertNull(a.e.sos.place(Place(48.0, 16.0, 4f)))
    }

    @Test fun withoutANetworkItIsKeptAndGoesOutByItself() = runBlocking {
        val (a, b, _) = three(wired = true); a.offline(); val r = a.sos(); a.e.sos.place(Place(48.0, 16.0, 5f))
        assertEquals("shown as not yet sent", SendState.WAITING, a.e.dao.message(r.sent.getValue(b.id))!!.state); assertNull(b.e.sos.heard(a.id))
        a.back(); until("it goes out") { b.e.sos.heard(a.id) != null }; assertEquals("when it was pressed", r.at, b.e.sos.heard(a.id)!!.at)
        until("the place too") { b.e.sos.placeFlow(a.id, r.at).first() != null }; until("shown as sent") { a.e.dao.message(r.sent.getValue(b.id))!!.state >= SendState.SENT }
    }

    @Test fun anAppThatWasEndedSendsItAfterItsStart() = runBlocking {
        val (a, b, _) = three(); val r = a.e.sos.press(false).first; a.down(); a.up(); a.online() // the service puts a clock right that was moved, so the ten seconds are waited for
        until("it goes out") { a.send(); a.e.sos.run()!!.out }; assertEquals(r.id, a.e.sos.run()!!.id); until("heard") { b.e.sos.heard(a.id) != null }
    }

    @Test fun aCallForHelpFromTheDayBeforeIsNotSent() = runBlocking {
        val (a, b, _) = three(); a.e.sos.press(false); a.moved += Engine.DAY + 60_000; assertEquals(SosRun.OVER, a.send()!!.step); assertTrue(a.text(b.id).isEmpty())
        assertTrue("and a new one can begin", a.e.sos.press(false).second)
    }

    @Test fun whoIsBlockedOrGoneIsLeftOutAndNamed() = runBlocking {
        val (a, b, c) = three(); a.e.chats.block(b.id, true); val r = a.sos(); assertEquals(setOf(c.id), r.sent.keys); assertEquals(listOf(b.id), r.lost)
        until("the other one hears it") { c.e.sos.heard(a.id) != null }; assertNull(b.e.sos.heard(a.id)); a.e.sos.safe("I am safe")
        a.e.chats.block(c.id, true); assertEquals("sos_nobody", runCatching { a.e.sos.press(false) }.exceptionOrNull()?.message)
    }

    @Test fun whoIsBlockedThereReachesNobody() = runBlocking {
        val (a, b, c) = three(); b.e.chats.block(a.id, true); a.sos(); until("the other one hears it") { c.e.sos.heard(a.id) != null }; assertNull(b.e.sos.heard(a.id))
    }

    @Test fun atMostFivePeopleAndNoEndlessWords() = runBlocking {
        val a = person("Host"); a.e.sos.prepare { SosSetup(List(9) { i -> "p$i" } + "p0", "x".repeat(900), live = 9_999) }
        val s = a.e.sos.setup(); assertEquals(5, s.people.size); assertEquals(Soses.TEXT, s.words.length); assertEquals(Soses.LONGEST, s.live)
    }

    @Test fun aNearlyEmptyBatterySharesForAShorterTime() = runBlocking {
        val (a, _, _) = three(live = 240); assertEquals(Soses.LOW, a.e.sos.press(false, low = true).first.live); a.e.sos.takeBack(); assertEquals(240, a.e.sos.press(false).first.live)
    }

    /** An app that knows nothing of an SOS reads an ordinary message with these words: the sign stands where a list would. */
    @Test fun anOlderAppReadsItAsWords() = runBlocking {
        val (a, b, _) = three(); a.sos(); until("came") { b.text(a.id).size == 1 }; val m = b.text(a.id).single()
        assertEquals(MessageKind.TEXT, m.kind); assertEquals("SOS. Please help me", m.body); assertEquals(Soses.LIST, m.memory()!!.list); assertNotNull(m.memory()!!.sos())
        assertFalse(m.memory()!!.greets()); assertNull(Memory("list-1", "help-abc-${newId()}").sos()); assertNull(Memory(Soses.LIST, "other-abc-${newId()}").sos())
    }

    @Test fun mutingIsForOnePersonAndStays() = runBlocking {
        val (a, b, c) = three(); b.e.sos.mute(a.id, true); assertTrue(b.e.sos.muted(a.id)); assertFalse(b.e.sos.muted(c.id)); assertEquals(setOf(a.id), b.e.sos.mutedFlow().first())
        b.e.sos.mute(a.id, false); assertFalse(b.e.sos.muted(a.id))
    }

    @Test fun aDeletedChatTakesItAlong() = runBlocking {
        val (a, b, _) = three(); a.sos(); until("heard") { b.e.sos.heard(a.id) != null }; b.e.chats.clear(a.id, true); assertNull(b.e.sos.heard(a.id))
    }

    /** Somebody else's phone may send anything: a time that is still to come counts as now, and an older one never covers a newer one. */
    @Test fun aChangedAppCannotPlayWithTheTime() = runBlocking {
        val (a, b, _) = three(); suspend fun say(m: SosMark, t: String) = a.e.tx { with(a.e.chats) { write(b.id, t, m.memory()) } }
        val id = newId(); say(SosMark(SosMark.HELP, a.e.now() + 90 * Engine.DAY, id), "One"); until("came") { b.e.sos.heard(a.id) != null }
        b.e.sos.heard(a.id)!!.let { assertTrue(it.at <= it.came) }
        say(SosMark(SosMark.HELP, a.e.now() - Engine.DAY, newId()), "Two"); say(SosMark(SosMark.TEST, a.e.now(), newId()), "Three"); until("all came") { b.text(a.id).size == 3 }
        assertEquals(id, b.e.sos.heard(a.id)!!.id)
    }

    @Test fun safeThatComesFirstIsNotForgotten() = runBlocking {
        val (a, b, _) = three(); suspend fun say(k: String, at: Long, id: String) = a.e.tx { with(a.e.chats) { write(b.id, k, SosMark(k, at, id).memory()) } }
        val id = newId(); val at = a.e.now() - 5_000; say(SosMark.SAFE, at, id); say(SosMark.HELP, at, id); until("both came") { b.text(a.id).size == 2 }
        b.e.sos.heard(a.id)!!.let { assertEquals(id, it.id); assertTrue(it.safe > 0); assertTrue(it.guid.isNotEmpty()) }
    }

    @Test fun theOtherPhoneOfTheSamePersonKnowsItAndCanEndIt() = runBlocking {
        val (a, b, c) = three(); val n = Phone("Host second"); phones += n; link(a, n)
        assertEquals("prepared for each phone", emptyList<String>(), n.e.sos.setup().people); val r = a.sos()
        until("it is known there") { n.e.sos.run()?.sent?.size == 2 }; n.e.sos.run()!!.let { assertTrue(it.elsewhere); assertEquals(r.id, it.id) }
        assertNull("the place comes from the phone that was pressed", n.e.sos.place(Place(1.0, 1.0, 1f)))
        n.e.sos.safe("I am safe"); for (p in listOf(b, c)) until("safe") { (p.e.sos.heard(a.id)?.safe ?: 0L) > 0L }
        until("and over on the first phone") { a.e.sos.run()!!.step == SosRun.OVER }
    }
}
