package app.relay

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import android.os.SystemClock
import app.relay.calls.GroupRing
import app.relay.calls.Live
import app.relay.calls.Place
import app.relay.calls.Route
import app.relay.calls.Saver
import app.relay.calls.Stage
import app.relay.calls.UNHEARD
import app.relay.calls.Reach
import app.relay.calls.ON_WIFI
import app.relay.calls.SHARE_ON_WIFI
import app.relay.calls.VOICES_ONLY
import app.relay.calls.WeakLine
import app.relay.calls.callTable
import app.relay.calls.liveLine
import app.relay.calls.setTable
import app.relay.calls.startTables
import app.relay.calls.startWhenAllSit
import app.relay.calls.rates
import app.relay.core.Bond
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.CallSignal
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import app.relay.calls.barsMayHide
import app.relay.calls.tableWords
import app.relay.calls.answerWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Calls between real engines over the real server; only the media is played by [Air]. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CallTest {
    private lateinit var relay: Relay
    private lateinit var a: Side
    private lateinit var b: Side

    class Side(val phone: Phone) {
        val studio = FakeStudio()
        val graph = BenchGraph(ApplicationProvider.getApplicationContext(), phone, studio).also { it.state.value = Graph.State.Open(phone.e); it.calls.start(phone.e) }
        val calls get() = graph.calls
        val call get() = calls.now.value
        val log get() = graph.outside.log
    }

    /** Runs work of the engines while the main thread, where the calls live, keeps turning. */
    private fun <T> work(block: suspend CoroutineScope.() -> T): T {
        val x = CoroutineScope(Dispatchers.IO).async(block = block)
        val end = System.currentTimeMillis() + 60_000
        while (!x.isCompleted) { tick(5); check(System.currentTimeMillis() < end) { "work takes too long" } }
        return x.getCompleted()
    }

    private fun wait(what: String, seconds: Int = 20, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { tick(5); check(System.currentTimeMillis() < end) { "timed out: $what; A ${a.call?.stage} ${a.log}, B ${b.call?.stage} ${b.log}" } }
    }

    /** The main thread's clock stands still in tests, so it is moved along with the real one, or faster. */
    private fun tick(real: Long, moved: Long = real) { Thread.sleep(real); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(moved)) }

    /** Like [wait], with the main thread's clock running fifty times as fast: for the time limits of a call. */
    private fun pass(what: String, most: Int, step: Long = 1000, real: Long = 20, ok: () -> Boolean) { repeat(most) { if (ok()) return; tick(real, step) }; check(ok()) { "not within $most steps: $what; A ${a.call?.stage} ${a.log}, B ${b.call?.stage} ${b.log}" } }

    private fun Side.free() = call.let { it == null || it.stage == Stage.OVER }

    @Before fun setUp() {
        Air.down = false; Air.slow = 0; Air.asked = false; Air.wires.clear()
        relay = Relay()
        a = Side(work { relay.join("Host", "host_one") })
        b = Side(work { relay.join("Guest", "guest_one") })
        work { befriend(a.phone, b.phone) }
    }

    @After fun tearDown() { a.phone.close(); b.phone.close(); relay.close() }

    private fun connect(video: Boolean = false) {
        a.ring(b.phone.id, video)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        assertEquals(video, b.call!!.video)
        b.calls.answer(video)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
    }

    private fun Side.rows() = runBlocking { phone.e.dao.callsFlow(50).first().map { it.call } }
    private fun Side.ring(chat: String, video: Boolean) { graph.scope.launch { calls.ring(chat, video) } }

    @Test fun meetAgainAndAgain() = repeat((System.getenv("MEET_ROUNDS") ?: "0").toInt()) { r ->
        tearDown()
        try { setUp() } catch (x: IllegalStateException) {
            fun Side.tale(o: Side) = "${phone.name} online ${phone.e.online.value} bond ${runBlocking { phone.e.dao.contact(o.phone.id)?.bond }} waiting ${runBlocking { phone.e.dao.outboxFlow().first() }}"
            throw AssertionError("round $r: ${a.tale(b)}\n${b.tale(a)}", x)
        }
    }

    /** Set-up time and delay of the signals between two engines on one computer (studio stood in): the numbers go to build/measurements. */
    @Test fun setUpTimeAndDelayOnOneComputer() {
        val rang = ArrayList<Long>(); val on = ArrayList<Long>()
        repeat(5) {
            val t0 = System.nanoTime()
            a.ring(b.phone.id, false)
            wait("ringing") { b.call?.stage == Stage.ASKING }
            val t1 = System.nanoTime(); rang += (t1 - t0) / 1_000_000
            b.calls.answer(false)
            wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
            on += (System.nanoTime() - t1) / 1_000_000
            a.calls.hangUp()
            wait("both free") { a.free() && b.free() }
            pass("screens closed", 15) { a.call == null && b.call == null }
        }
        val ring = rang.sorted()[2]; val up = on.sorted()[2]
        java.io.File("build/measurements").apply { mkdirs() }.resolve("call.txt").writeText("ring reaches the other engine: median $ring ms of $rang\nanswer to both connected: median $up ms of $on\n")
        assertTrue("the ring takes $ring ms to arrive", ring < 3000)
        assertTrue("connecting takes $up ms after the answer", up < 5000)
    }

    @Test fun callIsAnsweredAndEnded() {
        connect()
        assertTrue(a.studio.mic && b.studio.mic)
        assertFalse(a.studio.camera)
        assertEquals(listOf("outgoing"), a.log.filter { it == "outgoing" })
        assertEquals(listOf("incoming", "answered"), b.log.filter { it != "ended" })
        a.calls.hangUp()
        wait("both free") { a.studio.closed && b.studio.closed && b.call?.stage.let { it == null || it == Stage.OVER } }
        pass("screens closed", 15) { a.call == null && b.call == null }
        wait("history") { a.rows().size == 1 && b.rows().size == 1 }
        assertEquals(CallEnd.DONE, a.rows()[0].end); assertTrue(a.rows()[0].mine)
        assertEquals(CallEnd.DONE, b.rows()[0].end); assertFalse(b.rows()[0].mine)
        assertTrue(a.rows()[0].answeredAt > 0)
    }

    /** The others are heard at the part of the phone's volume that the person chose, from the start and while they move it. */
    @Test fun theVoicesFollowTheControl() {
        work { a.phone.e.save { it.copy(voiceLoud = 50) } }
        connect(); wait("from the start") { a.studio.part == 0.25f }
        assertEquals("only on this phone", 1f, b.studio.part)
        work { a.phone.e.save { it.copy(voiceLoud = 0) } }; wait("silent at 0") { a.studio.part == 0f }
        assertTrue("the microphone has nothing to do with it", a.studio.mic)
        work { a.phone.e.save { it.copy(voiceLoud = 100) } }; wait("and loud again") { a.studio.part == 1f }
    }

    @Test fun videoCallShowsBothPictures() {
        connect(video = true)
        assertTrue(a.studio.camera && b.studio.camera)
        wait("pictures") { a.call!!.seats[0].picture != null && b.call!!.seats[0].picture != null && a.call!!.seats[0].camera }
        b.studio.lost() // another app takes the camera away
        wait("no black picture on the other side") { !a.call!!.seats[0].camera && !b.call!!.camera && "camera stopped" in b.call!!.note }
        b.calls.wake()
        wait("it films again") { a.call!!.seats[0].camera && b.call!!.camera && b.call!!.note.isEmpty() }
        b.calls.camera(false)
        wait("the other side knows") { !a.call!!.seats[0].camera }
        b.calls.mute(true)
        wait("muted is shown") { a.call!!.seats[0].muted }
        assertFalse(b.studio.mic)
    }

    @Test fun whoCannotBeHeardIsToldAndTheCallGoesOn() {
        connect()
        b.studio.unheard(true) // another app holds the microphone
        wait("it is said") { b.call!!.note == UNHEARD }
        assertTrue(a.call!!.stage == Stage.ON && b.call!!.stage == Stage.ON)
        b.studio.unheard(false)
        wait("and taken back when it is there") { b.call!!.note.isEmpty() }
    }

    @Test fun aCallThatCannotBePlayedEndsAndSaysWhy() {
        connect()
        val c = b.call!!
        b.studio.silent()
        wait("over for both") { c.stage == Stage.OVER && a.free() }
        assertTrue(c.note, "could not play the sound" in c.note)
    }

    @Test fun theButtonsStayOnHoldAndForAScreenReader() {
        connect(video = true)
        wait("pictures") { a.call!!.seats[0].picture != null && a.call!!.others.any { it.camera && it.picture != null } }
        assertTrue("a running video lets them step aside", barsMayHide(a.call!!, reader = false))
        assertFalse("never with a screen reader", barsMayHide(a.call!!, reader = true))
        a.calls.hold(true)
        assertFalse("on hold they stay, or the call cannot be ended", barsMayHide(a.call!!, reader = false))
        a.calls.hold(false)
        assertTrue(barsMayHide(a.call!!, reader = false))
    }

    /** The service begins before both hear each other: whoever is shown the call outside the app must hear of the clock, and of a hold. */
    @Test fun theNoteOfTheCallHearsOfItsClockAndOfAHold() {
        connect()
        for (x in listOf(a, b)) wait("its clock began: ${x.graph.outside.said}") { x.graph.outside.said.lastOrNull() == "clock" }
        a.calls.hold(true); assertEquals("held", a.graph.outside.said.last())
        a.calls.hold(false); assertEquals("clock", a.graph.outside.said.last())
    }

    /** Seen on two real phones: one took an ordinary phone call, and the other went on saying "Call in progress". */
    @Test fun aHoldIsSaidAtTheOtherEnd() {
        connect(video = true)
        wait("its clock began") { b.graph.outside.said.lastOrNull() == "clock" }
        a.calls.hold(true)
        wait("the other page says it") { b.call!!.rests }
        assertEquals("the note says it", "waits", b.graph.outside.said.last()); assertFalse("this phone holds nothing itself", b.call!!.held)
        assertTrue("older apps read that nobody speaks", b.call!!.seats[0].muted); assertTrue("who waits is not hung up on", b.call!!.stage == Stage.ON)
        b.calls.hold(true); wait("both wait") { a.call!!.rests }
        a.calls.hold(false); wait("one is back") { !b.call!!.seats[0].held }; assertTrue(b.call!!.held); assertTrue(a.call!!.rests)
        b.calls.hold(false); wait("both talk") { !a.call!!.waits && !b.call!!.waits }
        assertEquals("clock", a.graph.outside.said.last()); assertEquals("clock", b.graph.outside.said.last()); assertTrue(a.studio.mic && b.studio.mic)
    }

    /** The ordinary call takes the network away at the same moment: the word is said again until it is heard, and only while it is true. */
    @Test fun theWordOfAHoldIsSaidUntilItIsHeard() {
        connect()
        var lost = 0
        a.graph.outside.post = { to, s -> if (s.what == "state" && lost < 3) { lost++; throw java.io.IOException("no network") }; a.phone.e.express(to, s) }
        a.calls.hold(true)
        pass("the other end hears it", 60, 500) { b.call!!.rests }
        assertEquals(3, lost)
        a.calls.hold(false); wait("and that it is over") { !b.call!!.rests }
    }

    /** Android said nothing of the ordinary call: the app sees who has the sound. A moment is not enough, and what the person holds by hand stays held. */
    @Test fun anOrdinaryCallThatAndroidDoesNotTellOf() {
        connect(); a.calls.watched = true; tick(20, 3000)
        a.graph.outside.taken = true; tick(20, 600); a.graph.outside.taken = false; repeat(8) { tick(20, 500) }; assertFalse("a moment is none", a.call!!.held)
        a.graph.outside.taken = true
        pass("it waits", 30) { a.call!!.held }; assertFalse("nobody is heard", a.studio.mic)
        wait("the other end knows") { b.call!!.rests }
        a.graph.outside.taken = false
        pass("it goes on by itself", 30) { !a.call!!.held }; assertTrue(a.studio.mic); wait("the other end knows that too") { !b.call!!.rests }
        a.calls.mute(true); a.graph.outside.taken = true; pass("it waits again", 30) { a.call!!.held }
        a.graph.outside.taken = false; pass("and goes on", 30) { !a.call!!.held }; assertFalse("who had muted stays unheard", a.studio.mic); assertTrue(a.call!!.muted)
        a.calls.hold(true); repeat(8) { tick(20, 1000) }; assertTrue("what Android holds, only Android lets go", a.call!!.held)
    }

    @Test fun declinedCall() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.decline()
        wait("caller is told") { a.call?.stage == Stage.OVER || a.call == null }
        wait("history") { a.rows().size == 1 && b.rows().size == 1 }
        assertEquals(CallEnd.DECLINED, a.rows()[0].end)
        assertTrue(a.studio.closed)
    }

    @Test fun nobodyAnswers() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        pass("given up", 60) { a.free() && b.free() }
        wait("history") { a.rows().size == 1 && b.rows().size == 1 }
        assertEquals(CallEnd.MISSED, b.rows()[0].end)
        assertEquals(CallEnd.UNANSWERED, a.rows()[0].end)
        wait("told") { "missed" in b.log }
    }

    @Test fun callerGivesUp() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        a.calls.hangUp()
        wait("missed") { b.rows().size == 1 && b.rows()[0].end == CallEnd.MISSED }
        wait("told") { "missed" in b.log }
    }

    /** The service of the tests has no relay. Who hides the address must then not call at all, in both directions, and be told why. */
    @Test fun aHiddenAddressNeverCallsWithoutARelay() {
        kotlinx.coroutines.runBlocking { a.phone.e.save { it.copy(relayCalls = true) } }
        a.ring(b.phone.id, false)
        wait("told") { a.call?.stage == Stage.OVER && "no relay" in a.call!!.note }
        wait("history") { a.rows().size == 1 }
        assertEquals(CallEnd.FAILED, a.rows()[0].end)
        Thread.sleep(500)
        assertTrue("the other phone never rang", b.call == null && b.rows().isEmpty())
        b.ring(a.phone.id, false)
        wait("ringing") { a.call?.stage == Stage.ASKING }
        a.calls.answer(false)
        wait("told again") { a.call?.stage == Stage.OVER && "no relay" in a.call!!.note }
        wait("the caller does not wait on") { b.call == null || b.call!!.stage == Stage.OVER }
        assertTrue(a.studio.wires.isEmpty() && b.studio.wires.isEmpty())
    }

    /** 137, 138: the clock of the call starts when both hear each other, and a bad connection is noticed. */
    @Test fun aWeakConnectionIsNoticed() {
        connect()
        wait("the clock runs") { a.call!!.since > 0 }
        assertFalse(a.call!!.weak)
        a.studio.wires.single().weak = true
        wait("noticed") { a.call!!.weak }
        a.studio.wires.single().weak = false
        wait("good again") { !a.call!!.weak }
    }

    @Test fun offlineContactHearsAboutItLater() {
        b.phone.e.wanted.value = false
        wait("offline") { b.phone.e.online.value == app.relay.core.Online.OFF }
        a.ring(b.phone.id, false)
        wait("calling") { a.call?.stage == Stage.CALLING }
        pass("given up", 60) { a.free() }
        wait("history") { a.rows().size == 1 }
        assertTrue(a.rows()[0].end != CallEnd.DONE)
        Thread.sleep(300)
        b.phone.e.wanted.value = true
        wait("missed call arrives") { b.rows().any { it.end == CallEnd.MISSED } }
        wait("nothing rings on") { b.free() }
    }

    @Test fun lostConnectionComesBack() {
        connect()
        Air.down = true
        (a.studio.wires + b.studio.wires).forEach { it.cut() }
        wait("noticed") { a.call?.stage == Stage.LOST && b.call?.stage == Stage.LOST }
        Air.down = false
        pass("back again", 25) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        assertTrue(a.studio.wires.sumOf { it.restarts } + b.studio.wires.sumOf { it.restarts } > 0)
    }

    @Test fun lostConnectionEndsAfterAWhile() {
        connect()
        Air.down = true
        (a.studio.wires + b.studio.wires).forEach { it.cut() }
        wait("noticed") { a.call?.stage == Stage.LOST }
        pass("ended", 60) { a.free() && b.free() }
        wait("everything off") { a.studio.closed && b.studio.closed }
    }

    /** [two] has a second phone, which is there. */
    private fun second(two: Side, block: (Side) -> Unit) {
        val tablet = Phone("Tablet")
        try {
            work {
                val code = two.phone.e.account.openLink()
                val joining = async { tablet.e.account.link(code) {} }
                two.phone.e.account.admit(code, two.phone.e.account.awaitNewcomer(code)!!, history = true)
                joining.await()
            }
            wait("the second phone is there") { tablet.e.online.value == app.relay.core.Online.ON }
            block(Side(tablet))
        } finally { tablet.close() }
    }

    /** One person, two phones: both ring, one is answered, the other falls silent and keeps no missed call. The one that was not answered does not end the call either. */
    @Test fun answeredOnOnePhoneTheOtherStopsRinging() {
        val (one, two) = if (a.phone.id < b.phone.id) a to b else b to a // the smaller name makes the offer, and the offer reaches both phones of the other
        second(two) { n ->
            one.ring(two.phone.id, false)
            wait("both phones ring") { two.call?.stage == Stage.ASKING && n.call?.stage == Stage.ASKING }
            n.calls.answer(false)
            wait("the first phone is silent") { two.free() }
            wait("the two talk") { one.call?.stage == Stage.ON && n.call?.stage == Stage.ON }
            repeat(20) { tick(50) }
            assertTrue("they still talk", one.call?.stage == Stage.ON && n.call?.stage == Stage.ON)
            assertEquals("one connection, not two", 1, one.call!!.others.size)
            wait("no missed call where it was not answered") { two.rows().singleOrNull()?.end == CallEnd.ELSEWHERE }
            n.calls.hangUp()
            wait("the phone that is in the call ends it") { one.free() && n.free() }
        }
    }

    /** Declined on one of two phones: the other falls silent too, and whoever calls is told. */
    @Test fun declinedOnOnePhoneItRingsOnNeither() = second(b) { n ->
        a.ring(b.phone.id, false)
        wait("both phones ring") { b.call?.stage == Stage.ASKING && n.call?.stage == Stage.ASKING }
        n.calls.decline()
        wait("whoever calls is told") { a.call?.stage == Stage.OVER && a.call?.note == "Declined" }
        wait("neither phone rings") { b.free() && n.free() }
        wait("declined, not missed, where nobody touched it") { b.rows().singleOrNull()?.end == CallEnd.DECLINED }
    }

    /** Whoever calls hangs up while it rings: both phones of the other fall silent. */
    @Test fun hungUpWhileItRingsBothPhonesFallSilent() = second(b) { n ->
        a.ring(b.phone.id, false)
        wait("both phones ring") { b.call?.stage == Stage.ASKING && n.call?.stage == Stage.ASKING }
        a.calls.hangUp()
        wait("neither phone rings") { b.free() && n.free() }
        for (s in listOf(b, n)) wait("a missed call on each") { s.rows().singleOrNull()?.end == CallEnd.MISSED }
    }

    /** Rung from one phone and again from the other one: the end that the second one says counts. */
    @Test fun theEndCountsFromThePhoneThatRangLast() = second(b) { n ->
        val id = app.relay.core.newId(); val people = listOf(a.phone.id, b.phone.id)
        work { b.phone.e.express(listOf(a.phone.id), CallSignal(id, "ring", people = people)) }
        wait("it rings") { a.call?.stage == Stage.ASKING }
        work { n.phone.e.express(listOf(a.phone.id), CallSignal(id, "again", people = people)); n.phone.e.express(listOf(a.phone.id), CallSignal(id, "hangup")) }
        wait("it rings no more") { a.free() }
    }

    /** The phone in the call loses its line and finds it again: when it hangs up afterwards, the call ends. */
    @Test fun afterALostLineTheEndStillCounts() = second(b) { n ->
        b.ring(a.phone.id, false)
        wait("ringing") { a.call?.stage == Stage.ASKING }
        a.calls.answer(false)
        wait("the two talk") { talking(a, b) }
        Air.down = true
        (a.studio.wires + b.studio.wires).forEach { it.cut() }
        wait("noticed") { a.call?.stage == Stage.LOST && b.call?.stage == Stage.LOST }
        Air.down = false
        pass("back again", 25) { talking(a, b) }
        b.calls.hangUp()
        wait("it ends for both") { a.free() && b.free() && n.free() }
    }

    /** In a group each seat belongs to the phone that sits in it: after a lost line, back on the same phone, or on the other one, that phone can leave; the one left behind ends nothing. */
    @Test fun everySeatOfAGroupKnowsItsPhone() = three { c, g ->
        second(c) { n ->
            fun out() = a.call?.others?.size == 1 && b.call?.others?.size == 1
            wait("the tablet knows the group") { n.phone.e.dao.chat(g) != null }
            a.ring(g, false)
            wait("all ring") { listOf(b, c, n).all { it.call?.stage == Stage.ASKING } }
            b.calls.answer(false); c.calls.answer(false)
            wait("all three, and the tablet is silent", 30) { talking(a, b, c) && n.free() }
            Air.down = true
            (a.studio.wires + b.studio.wires + c.studio.wires).filter { !it.closed }.forEach { it.cut() }
            wait("noticed") { listOf(a, b, c).all { s -> s.call!!.seats.any { it.place == Place.LOST } } }
            Air.down = false
            pass("back again", 100, 250, 50) { talking(a, b, c) } // three connections over the real service: thirty seconds of the call are six real ones here
            c.calls.hangUp()
            wait("C is out") { c.free() && out() }
            c.ring(g, false)
            wait("C is back on the same phone", 30) { talking(a, b, c) }
            c.calls.hangUp()
            wait("and out again") { c.free() && out() }
            wait("the tablet sees the call", 30) { n.calls.fresh(g)?.people?.size == 2 }
            n.ring(g, false)
            wait("C comes in on the tablet", 30) { talking(a, b, n) }
            work { c.phone.e.express(listOf(a.phone.id, b.phone.id), CallSignal(a.call!!.id, "hangup"), g) }
            repeat(20) { tick(50) }
            assertTrue("the phone left behind ends nothing", talking(a, b, n))
            n.calls.hangUp()
            wait("the tablet does") { n.free() && out() }
        }
    }

    /** A call of two sends its pictures as before, whatever is on the screen: nobody waits for one when they come back to the page. */
    @Test fun aCallOfTwoIsNotAskedForLess() {
        a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(true)
        wait("both film") { talking(a, b) && a.call!!.seats[0].camera && a.call!!.seats[0].picture != null }
        a.calls.shows("part", a.call!!.seats[0].picture, 200); tick(20)
        a.calls.shows("part", null, 0)
        repeat(20) { tick(20, 500) }
        assertEquals(WeakLine.FULL, b.studio.wires.single().step); assertTrue("no size was asked for", b.studio.wires.single().fitted <= 0)
        assertTrue(talking(a, b))
    }

    /** Addresses are found in bursts: one that is found while the last ones are just being sent goes out after them, and does not wait for a next one that may never come. */
    @Test fun anAddressFoundWhileOthersAreSentIsToldToo() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("the two talk") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        val here = a.studio.wires.last { !it.closed }; val there = b.studio.wires.last { !it.closed }
        wait("the first ones are told") { there.got.isNotEmpty() }
        repeat(6) { tick(50) }
        val held = java.util.concurrent.CountDownLatch(1) // nothing leaves the phone meanwhile
        CoroutineScope(Dispatchers.IO).launch { a.phone.e.tx { held.await(20, java.util.concurrent.TimeUnit.SECONDS) } }
        Thread.sleep(200)
        here.finds("one"); repeat(6) { tick(50) }
        assertFalse("it is still on its way", "one" in there.got)
        here.finds("two"); repeat(6) { tick(50) }
        held.countDown()
        wait("both are told") { there.got.takeLast(2) == listOf("one", "two") }
    }

    /** An address of the connection before is of no use to the one that took its place, and is not told as one of its own. */
    @Test fun anAddressOfTheLastConnectionIsNotToldAsOneOfTheNext() = three { c, g ->
        a.ring(g, false)
        wait("both ring") { listOf(b, c).all { it.call?.stage == Stage.ASKING } }
        b.calls.answer(false); c.calls.answer(false)
        wait("all three", 30) { talking(a, b, c) }
        val before = a.studio.wires.filter { !it.closed }
        c.calls.hangUp()
        wait("C is out") { c.free() && a.call?.others?.size == 1 && b.call?.others?.size == 1 }
        val old = before.single { it.closed }
        c.ring(g, false)
        wait("C is back", 30) { talking(a, b, c) }
        repeat(6) { tick(50) }
        old.finds("too late"); a.studio.wires.last { !it.closed }.finds("in time")
        wait("the new one is told") { c.studio.wires.any { "in time" in it.got } }
        repeat(10) { tick(50) }
        assertTrue("the old one is not", c.studio.wires.none { "too late" in it.got })
    }

    /** Who calls has a second phone that lies idle: it hears the answer too, and does not end the call. */
    @Test fun whoCallsMayHaveASecondPhone() = second(b) { n ->
        b.ring(a.phone.id, false)
        wait("ringing") { a.call?.stage == Stage.ASKING }
        a.calls.answer(false)
        wait("the two talk") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        repeat(20) { tick(50) }
        assertTrue("they still talk", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
        assertTrue("the second phone has no call", n.free())
        // the same from a phone of version 1.1.0, whose idle second phone does say "hangup"
        work { n.phone.e.express(listOf(a.phone.id), CallSignal(a.call!!.id, "hangup")) }
        repeat(20) { tick(50) }
        assertEquals("it is not the phone in the call", Stage.ON, a.call?.stage)
        b.calls.hangUp()
        wait("the phone that called ends it") { a.free() && b.free() }
    }

    /** "You were called" travels another way than the ring and may be there first: then nothing rings for a call that is over. */
    @Test fun aRingThatComesAfterItsOwnEndRingsNowhere() {
        val id = app.relay.core.newId()
        work { a.phone.e.express(listOf(b.phone.id), app.relay.core.CallSignal(id, "missed", people = listOf(System.currentTimeMillis().toString()))) }
        wait("the missed call is kept") { b.rows().any { it.id == id && it.end == CallEnd.MISSED } }
        work { a.phone.e.express(listOf(b.phone.id), app.relay.core.CallSignal(id, "ring", people = listOf(a.phone.id, b.phone.id))) }
        // the next call comes after it on the same line: once that one rings, the late ring has been read
        a.ring(b.phone.id, false)
        wait("the next call rings") { b.call?.stage == Stage.ASKING }
        assertTrue("it is the new one", b.call!!.id != id)
        assertEquals(1, b.rows().count { it.id == id })
    }

    /** Sound goes from phone to phone: the service may go away meanwhile, and whoever hangs up then does not leave the other one hanging. */
    @Test fun theCallOutlivesTheService() {
        connect()
        relay.down()
        wait("both notice") { a.phone.e.online.value != app.relay.core.Online.ON && b.phone.e.online.value != app.relay.core.Online.ON }
        repeat(60) { tick(5, 1_000) }
        assertTrue("a minute later they still talk", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
        a.calls.hangUp()
        assertTrue(a.free())
        b.studio.wires.single().cut() // what WebRTC says when the other end is gone
        pass("the other phone ends it by itself", 60) { b.free() }
        relay.up()
    }

    /** What was sent arrived, but the word that it did was lost, as when somebody leaves the Wi-Fi at that moment: "no" comes late, and ends nothing that runs. */
    @Test fun aLateNoDoesNotEndACallThatRuns() {
        for ((who, what) in listOf(a to "ring", b to "accept")) {
            var said = false
            who.graph.outside.post = { to, x ->
                who.phone.e.express(to, x, null, 60, null)
                if (x.what == what) { while (a.call?.stage != Stage.ON || b.call?.stage != Stage.ON) kotlinx.coroutines.delay(20); said = true; throw java.io.IOException("the answer of the service was lost") }
            }
            connect()
            wait("$what: the late no") { said }
            repeat(50) { tick(5, 1_000) }
            assertTrue("$what: they still talk; A ${a.call?.stage} ${a.call?.note}, B ${b.call?.stage} ${b.call?.note}", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
            who.graph.outside.post = null
            a.calls.hangUp()
            wait("both free") { a.free() && b.free() }
            assertTrue("$what: it was a call", a.rows().first().let { it.end == CallEnd.DONE && it.answeredAt > 0 })
            pass("screens closed", 15) { a.call == null && b.call == null }
        }
    }

    /** One phone changes its network in the very moment it says something: what it said is lost, or arrives and nobody hears that it did. It is said again, and the call comes about. */
    @Test fun aWordLostWhileTheNetworkChangesIsSaidAgain() {
        for ((who, what) in listOf(b to "accept", b to "accept, arrived", a to "offer", b to "offer", a to "answer", b to "answer")) {
            val word = what.substringBefore(','); val arrives = ',' in what
            var lost = 0
            // Where the answer did arrive, the other phone's next word takes a while: this phone hears "no" first and must not give up.
            if (arrives) a.graph.outside.post = { to, x -> if (x.what == "offer" || x.what == "here") while (lost == 0) kotlinx.coroutines.delay(20); if (x.what == "offer" || x.what == "here") kotlinx.coroutines.delay(500); a.phone.e.express(to, x, null, 60, null) }
            who.graph.outside.post = { to, x ->
                val gone = x.what == word && lost < 2
                if (!gone || arrives) who.phone.e.express(to, x, null, 60, null)
                if (gone) { lost++; throw java.io.IOException("the network is gone") }
            }
            a.ring(b.phone.id, false)
            wait("$what: ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
            b.calls.answer(false)
            pass("$what of ${who.phone.name}: both hear each other", 25, 500) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON || who.call?.stage == Stage.OVER }
            assertTrue("$what of ${who.phone.name}, lost $lost times: A ${a.call?.stage} ${a.call?.note}, B ${b.call?.stage} ${b.call?.note}", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
            a.graph.outside.post = null; b.graph.outside.post = null
            a.calls.hangUp()
            wait("$what: both free") { a.free() && b.free() }
            assertTrue("$what: a call for both", listOf(a, b).all { x -> x.rows().first().let { it.end == CallEnd.DONE && it.answeredAt > 0 } })
            pass("screens closed", 15) { a.call == null && b.call == null }
        }
    }

    /** Whoever can still touch "Answer" is in the call, also in the last seconds and when the word of it takes four seconds: the phone that is called stops ringing before its caller gives up. */
    @Test fun whoeverCanStillAnswerIsInTheCall() {
        val rang = mutableListOf<Int>()
        for (after in listOf(30, 36, 39, 41, 43, 44)) {
            a.ring(b.phone.id, false)
            wait("after $after s: ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
            repeat(after) { tick(20, 1000) }
            if (b.call?.stage == Stage.ASKING) {
                rang += after
                b.graph.outside.post = { to, x -> if (x.what == "accept") kotlinx.coroutines.delay(4_000); b.phone.e.express(to, x, null, 60, null) }
                b.calls.answer(false)
                pass("after $after s: answered", 25, 500) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON || a.call?.stage == Stage.OVER }
                assertTrue("answered after $after s: A ${a.call?.stage} ${a.call?.note}, B ${b.call?.stage} ${b.call?.note}", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
                b.graph.outside.post = null
                a.calls.hangUp()
            } else pass("after $after s: given up", 12) { a.free() }
            wait("after $after s: both free") { a.free() && b.free() }
            pass("screens closed", 15) { a.call == null && b.call == null }
        }
        assertTrue("it rings for long enough: $rang", rang.containsAll(listOf(30, 36)))
        wait("each call once in the history") { a.rows().size == 6 && b.rows().size == 6 }
        assertEquals("who was not reached knows it", 6 - rang.size, b.rows().count { it.end == CallEnd.MISSED })
    }

    /** "I hung up" and "no" are said again too: the other phone does not stay in a call that is over, nor ring somebody who has declined. */
    @Test fun theEndIsSaidAgainWhereItWasLost() {
        fun loses(who: Side, word: String) { var lost = 0; who.graph.outside.post = { to, x -> if (x.what == word && lost++ < 2) throw java.io.IOException("the network is gone"); who.phone.e.express(to, x, null, 60, null) } }
        connect()
        loses(a, "hangup"); a.calls.hangUp()
        assertTrue("silent at once, whoever hears of it", a.free() && a.studio.closed)
        pass("the other one hears it", 16, 500) { b.free() }
        a.graph.outside.post = null
        pass("screens closed", 15) { a.call == null && b.call == null }
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        loses(b, "reject"); b.calls.decline()
        pass("the caller hears no", 16, 500) { a.free() }
        assertEquals("Declined", a.call?.note)
        b.graph.outside.post = null
    }

    /** Without any connection nobody waits for ever: the phone that answered says so. */
    @Test fun anAnswerThatNeverGetsOutSaysSo() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.graph.outside.post = { _, _ -> throw java.io.IOException("the network is gone") }
        b.calls.answer(false)
        tick(5, 500); assertEquals("it does not give up at once", Stage.JOINING, b.call?.stage)
        pass("it gives up", 60, 500) { b.free() }
        assertEquals("No connection to the service", b.call?.note)
        b.graph.outside.post = null
    }

    /** The same while it still rings over there: it goes on ringing, and can be answered. */
    @Test fun aLateNoDoesNotEndACallThatRings() {
        a.graph.outside.post = { to, x ->
            a.phone.e.express(to, x, null, 60, null)
            if (x.what == "ring") { while (a.call?.seats?.first()?.place != Place.RINGING) kotlinx.coroutines.delay(20); throw java.io.IOException("the answer of the service was lost") }
        }
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        repeat(10) { tick(5, 1_000) }
        assertEquals("it still rings", Stage.CALLING, a.call?.stage)
        b.calls.answer(false)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        a.calls.hangUp(); wait("both free") { a.free() && b.free() }
        pass("screens closed", 15) { a.call == null && b.call == null }
        a.ring(b.phone.id, false)
        wait("ringing once more") { b.call?.stage == Stage.ASKING }
        pass("nobody answers: it ends by itself", 60) { a.free() }
        assertEquals("No answer", a.call?.note)
    }

    @Test fun bothCallAtOnce() {
        a.ring(b.phone.id, false); b.ring(a.phone.id, false)
        wait("one call", 30) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        assertEquals(a.call!!.id, b.call!!.id)
    }

    @Test fun busyPhone() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(c.phone, b.phone) }
            // While a call runs, a second one waits (aSecondCallWaits); while one still rings, a second hears "busy" at once.
            a.ring(b.phone.id, false)
            wait("ringing") { b.call?.stage == Stage.ASKING }
            c.ring(b.phone.id, false)
            wait("told") { c.log.contains("ended") && c.call?.note == "On another call" }
            assertEquals(Stage.ASKING, b.call?.stage)
            assertEquals(b.call!!.chat, a.phone.id)
            wait("noted") { b.rows().any { it.chat == c.phone.id && it.end == CallEnd.MISSED } }
        } finally { c.phone.close() }
    }

    @Test fun groupCall() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(a.phone, c.phone); befriend(b.phone, c.phone) }
            val g = work { a.phone.e.chats.createGroup("Circle", listOf(b.phone.id, c.phone.id)) }
            wait("group everywhere") { b.phone.e.dao.chat(g) != null && c.phone.e.dao.chat(g) != null }
            a.ring(g, false)
            wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
            b.calls.answer(false); c.calls.answer(false)
            wait("all hear all", 30) { listOf(a, b, c).all { s -> s.call?.stage == Stage.ON && s.call!!.others.count { it.place == Place.ON } == 2 } }
            b.calls.hangUp()
            wait("two are left") { a.call?.others?.size == 1 && c.call?.others?.size == 1 }
            assertEquals(Stage.ON, a.call!!.stage)
            c.calls.hangUp()
            wait("over") { a.call == null || a.call?.stage == Stage.OVER }
        } finally { c.phone.close() }
    }

    /** Who is blocked rings nowhere, and is not told why: for them it is a call nobody takes. */
    @Test fun aBlockedPersonsCallRingsNowhere() {
        work { b.phone.e.chats.block(a.phone.id, true) }
        a.ring(b.phone.id, false)
        val from = System.nanoTime()
        wait("a few seconds of ringing") { assertTrue("it rings at who blocked", b.free()); System.nanoTime() - from > 4_000_000_000 }
        a.calls.hangUp()
        wait("over") { a.call == null || a.call?.stage == Stage.OVER }
        assertTrue("no missed call is shown either", work { b.phone.e.dao.callsFlow(50).first() }.isEmpty())
        work { b.phone.e.chats.block(a.phone.id, false) }
        wait("free again") { a.free() }
        a.ring(b.phone.id, false)
        wait("after unblocking it rings") { b.call?.stage == Stage.ASKING }
        b.calls.decline()
    }

    // ---- three phones

    /** A third phone, a group of all three made by A, and the test. B and C know each other only when [friends]. */
    private fun three(friends: Boolean = true, block: (Side, String) -> Unit) {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(a.phone, c.phone); if (friends) befriend(b.phone, c.phone) }
            val g = work { a.phone.e.chats.createGroup("Circle", listOf(b.phone.id, c.phone.id)) }
            wait("group everywhere") { b.phone.e.dao.chat(g) != null && c.phone.e.dao.chat(g) != null }
            block(c, g)
        } finally { c.phone.close() }
    }

    private fun talking(vararg all: Side) = all.all { s -> s.call?.stage == Stage.ON && s.call!!.others.count { it.place == Place.ON } == all.size - 1 }

    /** B8: whoever declined, missed, was busy or left is rung again, not only who never had the call. */
    @Test fun ringingAgainReachesWhoDeclinedOrLeft() = three { c, g ->
        a.ring(g, false)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.answer(false); c.calls.decline()
        wait("two talk, one declined") { talking(a, b) && a.call!!.seats.first { it.who == c.phone.id }.place == Place.GONE && c.free() }
        a.calls.ringAgain()
        wait("who declined rings again") { c.call?.stage == Stage.ASKING }
        c.calls.answer(false)
        wait("all three", 30) { talking(a, b, c) }
        b.calls.hangUp()
        wait("who left is out") { b.free() && a.call?.others?.size == 1 }
        a.calls.ringAgain()
        wait("who left rings again") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("all three again", 30) { talking(a, b, c) }
    }

    /** The time of the first ringing ends while somebody is rung a second time: they keep their own whole time. */
    @Test fun whoIsRungAgainKeepsTheirWholeTime() = three { c, g ->
        a.ring(g, false)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.answer(false); c.calls.decline()
        fun place() = a.call!!.seats.first { it.who == c.phone.id }.place
        wait("two talk, one declined") { talking(a, b) && place() == Place.GONE && c.free() }
        repeat(38) { tick(10, 1000) }
        a.calls.ringAgain()
        wait("rings again") { c.call?.stage == Stage.ASKING }
        repeat(12) { tick(10, 1000) } // here the first ringing would have ended
        assertTrue("still waited for: ${place()}", place() != Place.GONE)
        pass("not for ever", 60) { place() == Place.GONE }
    }

    /** An ordinary phone call comes in: whoever is on hold is not filmed, and shows no screen. */
    @Test fun onHoldNobodyIsFilmedAndThePictureComesBack() {
        connect(video = true)
        a.calls.watched = true
        wait("filmed") { a.studio.camera && b.call!!.seats[0].camera }
        a.calls.hold(true)
        assertFalse("the camera is off", a.studio.camera)
        wait("the other side knows") { !b.call!!.seats[0].camera }
        a.calls.camera(true)
        assertFalse("not while on hold", a.studio.camera)
        a.calls.hold(false)
        assertTrue("it films again", a.studio.camera)
        wait("the picture is back") { b.call!!.seats[0].camera }
        a.calls.hold(true); a.calls.camera(false); a.calls.hold(false)
        assertFalse("switched off by hand meanwhile: it stays off", a.studio.camera)
        a.calls.share("yes")
        assertTrue(a.studio.sharing)
        a.calls.hold(true)
        assertFalse("no screen either", a.studio.sharing || a.call!!.sharing)
    }

    /** Somebody is added in the very moment in which a connection is asked how it is: the watch over the call goes on. */
    @Test fun theWatchOverACallSurvivesSomebodyAdded() {
        connect()
        wait("the clock runs") { a.call!!.since > 0 }
        a.calls.watched = true
        Air.slow = 1_000
        wait("a connection is being asked") { Air.asked }
        a.call!!.seats += app.relay.calls.Seat("x", "Third", null)
        Air.slow = 0
        wait("answered") { !Air.asked }
        a.studio.wires.single().weak = true
        wait("still watched") { a.call!!.weak }
    }

    /** The app was ended during a call in a hidden chat: that call is closed at the next start like any other. */
    @Test fun aCallCutOffInAHiddenChatIsClosedToo() {
        val id = "h" + System.nanoTime()
        work { a.phone.e.chats.saveCall(CallRow(id, b.phone.id, a.phone.id, true, false, a.phone.e.now() - 60_000, a.phone.e.now() - 50_000, 0, CallEnd.DONE, true)); a.phone.e.chats.change(b.phone.id) { it.copy(locked = true) } }
        Side(a.phone) // the app starts again
        wait("closed") { runBlocking { a.phone.e.tx { call(id) } }!!.endedAt > 0 }
    }

    /** Chosen by hand, the way of the sound stays, whatever Android says about its devices; the next call begins afresh. */
    @Test fun theWayOfTheSoundThatWasChosenStays() {
        val r = Route()
        r.ways.value = listOf(Route.Kind.EARPIECE, Route.Kind.SPEAKER).map { Route.Way(it.name, it.name, it) }; r.pick = { r.now.value = it }
        r.prefer(true); assertEquals("a video call begins with the loudspeaker", Route.Kind.SPEAKER, r.now.value?.kind)
        r.choose(r.ways.value.first { it.kind == Route.Kind.EARPIECE })
        r.prefer(true); assertEquals("chosen by hand", Route.Kind.EARPIECE, r.now.value?.kind)
        r.fresh(); r.prefer(true); assertEquals("the next call", Route.Kind.SPEAKER, r.now.value?.kind)
    }

    /** B17: the other side turns its camera on in a voice call: this phone goes from the earpiece to the loudspeaker, a headset stays. */
    @Test fun videoInAVoiceCallMovesToTheLoudspeaker() {
        val r = b.graph.outside.route
        fun ways(vararg k: Route.Kind) { r.ways.value = k.map { Route.Way(it.name, it.name, it) }; r.now.value = r.ways.value.first(); r.pick = { r.now.value = it } }
        ways(Route.Kind.EARPIECE, Route.Kind.SPEAKER)
        connect()
        a.calls.camera(true)
        wait("loudspeaker") { r.now.value?.kind == Route.Kind.SPEAKER }
        a.calls.hangUp()
        pass("screens closed", 15) { a.call == null && b.call == null }
        ways(Route.Kind.WIRED, Route.Kind.EARPIECE, Route.Kind.SPEAKER)
        connect()
        a.calls.camera(true)
        wait("the picture is there") { b.call!!.seats[0].camera && b.call!!.video }
        assertEquals(Route.Kind.WIRED, r.now.value?.kind)
    }

    /** M14, F15: a phone that was off at the ring hears of the call, joins it, leaves, and joins again; when all have left, the word goes away. */
    @Test fun aGroupCallCanBeJoinedLaterAndAgain() = three { c, g ->
        c.phone.e.wanted.value = false
        wait("C is off") { c.phone.e.online.value == app.relay.core.Online.OFF }
        a.ring(g, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        c.phone.e.wanted.value = true
        wait("C hears of the call", 30) { c.calls.fresh(g) != null || c.call?.stage == Stage.ASKING }
        if (c.call?.stage == Stage.ASKING) c.calls.decline() // the ring was still kept for it: say no first, then join
        wait("C sees the call", 30) { c.free() && c.calls.fresh(g)?.people?.size == 2 }
        assertEquals("Call going on, 2 people", liveLine(c.calls.fresh(g)!!))
        c.ring(g, false) // what "Join" does
        wait("all three", 30) { talking(a, b, c) }
        c.calls.hangUp()
        wait("C sees it go on without it") { c.free() && c.calls.fresh(g)?.people?.size == 2 && a.call?.others?.size == 1 }
        c.ring(g, false)
        wait("C is back", 30) { talking(a, b, c) }
        b.calls.hangUp()
        wait("B sees the call") { b.free() && b.calls.fresh(g) != null }
        a.calls.hangUp()
        wait("C was the last") { c.free() }
        wait("the call is over everywhere") { b.calls.live.value[g] == null && a.calls.live.value[g] == null }
    }

    /** F15: in a group of more than six only the chosen ones ring; the others can still come in while there is room. */
    @Test fun onlyTheChosenRingAndTheOthersCanJoin() = three { c, g ->
        a.graph.scope.launch { a.calls.ring(g, false, only = listOf(b.phone.id)) }
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        wait("C sees the call") { c.calls.fresh(g) != null }
        assertNull("C was not rung", c.call)
        c.ring(g, false)
        wait("all three", 30) { talking(a, b, c) }
    }

    /** F15: a full call says so, and joining it starts nothing that fails. */
    @Test fun aFullCallIsShownAsFull() {
        val l = Live("x1", "g1", "Circle", null, List(6) { "p$it" }, false, 0, SystemClock.elapsedRealtime() + 60_000)
        assertEquals("Call going on, 6 people · Full", liveLine(l))
        a.calls.live.value = mapOf("g1" to l)
        var why: String? = null
        a.graph.scope.launch { why = a.calls.ring("g1", false) }
        wait("answered") { why != null }
        assertTrue(why!!, "full" in why!!)
        assertNull(a.call)
    }

    /** F15: "Add somebody" turns a call between two into one of three, also when the two others are no contacts of each other. */
    @Test fun somebodyIsAddedToACallBetweenTwo() = three(friends = false) { c, _ ->
        connect()
        assertTrue(work { a.calls.candidates() }.any { it.first == c.phone.id })
        a.calls.add(listOf(c.phone.id))
        wait("C rings") { c.call?.stage == Stage.ASKING }
        c.calls.answer(false)
        wait("all three", 30) { talking(a, b, c) }
    }

    /** M12: a second call rings softly inside the first; declined, the caller hears "busy"; then "End and answer". */
    @Test fun aSecondCallWaits() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(c.phone, b.phone) }
            connect()
            c.ring(b.phone.id, false)
            wait("it waits") { b.calls.waiting.value != null && "waiting" in b.log && c.call?.seats?.first()?.place == Place.RINGING }
            assertEquals(Stage.ON, b.call?.stage)
            assertFalse("no loud ring inside a call", b.log.count { it == "incoming" } > 1)
            b.calls.declineWaiting()
            wait("the caller hears busy") { c.call?.stage == Stage.OVER && c.call!!.note == "On another call" }
            assertEquals(Stage.ON, b.call?.stage)
            c.calls.close()
            c.ring(b.phone.id, false)
            wait("it waits again") { b.calls.waiting.value != null }
            b.calls.endAndAnswer()
            wait("B talks with C", 30) { b.call?.chat == c.phone.id && talking(b, c) }
            wait("A was left") { a.free() }
        } finally { c.phone.close() }
    }

    /** A video call waits while the person talks to somebody else, and Android has never been asked for the camera: they are connected, and the page says why there is no picture. */
    @Test fun aWaitingVideoCallWithoutTheCameraSaysSo() {
        val c = Side(work { relay.join("Third", "third_one") })
        val system = org.robolectric.Shadows.shadowOf(b.graph.app)
        try {
            work { befriend(c.phone, b.phone) }
            connect()
            system.denyPermissions(android.Manifest.permission.CAMERA)
            c.ring(b.phone.id, true)
            wait("it waits") { b.calls.waiting.value != null }
            b.calls.endAndAnswer()
            wait("B talks with C", 30) { b.call?.chat == c.phone.id && talking(b, c) }
            assertEquals("said on the page, with the way to allow it", "camera", b.call!!.denied)
            assertEquals("no picture is promised", false, b.call!!.camera)
        } finally { system.grantPermissions(android.Manifest.permission.CAMERA); c.phone.close() }
    }

    /** M12: not answered, the waiting call tells "busy" before the caller gives up. */
    @Test fun aWaitingCallNotAnsweredIsBusy() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(c.phone, b.phone) }
            connect()
            c.ring(b.phone.id, false)
            wait("it waits") { b.calls.waiting.value != null }
            pass("B gives up first", 60) { b.calls.waiting.value == null }
            wait("the word busy arrives before the caller gives up") { c.call?.stage == Stage.OVER }
            assertEquals("On another call", c.call!!.note)
            assertEquals(Stage.ON, b.call?.stage)
            wait("noted as missed") { b.rows().any { it.chat == c.phone.id && it.end == CallEnd.MISSED } }
        } finally { c.phone.close() }
    }

    /** M12: the running call ends while another waits: that one now rings as usual. */
    @Test fun theWaitingCallRingsWhenTheFirstEnds() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(c.phone, b.phone) }
            connect()
            c.ring(b.phone.id, false)
            wait("it waits") { b.calls.waiting.value != null }
            a.calls.hangUp()
            wait("it rings now") { b.call?.chat == c.phone.id && b.call?.stage == Stage.ASKING && b.calls.waiting.value == null }
            b.calls.answer(false)
            wait("B talks with C", 30) { talking(b, c) }
        } finally { c.phone.close() }
    }

    /** M12: during an ordinary phone call the app rings softly; declined, the caller hears "busy". */
    @Test fun duringAPhoneCallItRingsSoftly() {
        b.graph.outside.sim = true
        a.ring(b.phone.id, false)
        wait("soft") { b.call?.stage == Stage.ASKING && "incoming softly" in b.log }
        b.calls.decline()
        wait("busy") { a.call?.stage == Stage.OVER && a.call!!.note == "On another call" }
    }

    /** F16: a call missed while the phone was locked and not allowed to show it sets the mark for the hint. */
    @Test fun aCallMissedOnTheLockScreenIsMarked() {
        b.graph.outside.hidden = true
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        pass("given up", 60) { a.free() && b.free() }
        wait("marked") { b.phone.e.settings.value.missedLocked }
        assertFalse(a.phone.e.settings.value.missedLocked)
    }

    /** F29: two networks that never meet: both end screens say so and what helps. */
    @Test fun networksThatCannotMeetAreNamed() {
        Air.down = true
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        pass("given up", 60, real = 200) { "ended" in a.log && "ended" in b.log } // slower: the reason has to arrive before the hangup
        for (s in listOf(a, b)) assertEquals("These two networks do not let the phones reach each other. Try Wi-Fi on one side.", s.graph.outside.notes.last())
    }

    /** "Use less data for calls": always, or by itself on mobile data; the rates really go down. */
    @Test fun lessDataLowersTheRates() {
        runBlocking { a.phone.e.save { it.copy(callSaver = Saver.ALWAYS) } }
        connect(video = true)
        wait("A saves") { a.studio.thrift && a.studio.wires.all { it.shared?.second == true } }
        assertFalse(b.studio.thrift)
        runBlocking { b.phone.e.save { it.copy(callSaver = Saver.MOBILE) } }
        b.phone.e.media.metered = { true }
        pass("B saves on mobile data", 15) { b.studio.thrift && b.studio.wires.all { it.shared?.second == true } }
        b.phone.e.media.metered = { false }
        pass("and not on Wi-Fi", 15) { !b.studio.thrift }
        val full = rates(1, false); val less = rates(1, true)
        assertTrue(less.video < full.video / 4 && less.scale > full.scale && less.sound!! < 32_000)
        assertTrue(rates(3, true).video < rates(3, false).video)
    }

    private val bad = Reach(0.5, 0.3, 60_000, 1_800_000)
    private val fine = Reach(0.0, 0.1, 3_000_000, 1_800_000)

    /** The voice goes first: the picture rests, both sides are told, and it comes back by itself. */
    @Test fun onAWeakLineThePictureRestsAndTheVoiceStays() {
        connect(video = true)
        wait("pictures") { a.call!!.seats[0].camera && a.call!!.seats[0].picture != null && b.call!!.seats[0].camera }
        a.studio.wires.single().reach = bad
        pass("A's picture rests", 40, 500) { a.call!!.seats[0].unsent }
        assertEquals(WeakLine.REST, a.studio.wires.single().step)
        assertEquals("Weak connection. Guest hears you, but your picture is paused.", a.call!!.note)
        wait("B is told why") { !b.call!!.seats[0].camera && b.call!!.seats[0].rests }
        assertTrue("the camera and the voice go on", a.studio.camera && a.studio.mic && a.call!!.camera && a.call!!.stage == Stage.ON)
        assertTrue("B's picture is not touched", a.call!!.seats[0].camera && b.studio.wires.single().step == WeakLine.FULL)
        a.calls.mute(true)
        wait("whatever else is told, the picture stays paused") { b.call!!.seats[0].muted }
        assertTrue(!b.call!!.seats[0].camera && b.call!!.seats[0].rests)
        a.studio.wires.single().reach = fine
        pass("it comes back", 80, 500) { !a.call!!.seats[0].unsent }
        wait("B sees it again") { b.call!!.seats[0].camera && !b.call!!.seats[0].rests }
        assertEquals("", a.call!!.note)
        pass("and is whole again", 120, 500) { a.studio.wires.single().step == WeakLine.FULL }
    }

    @Test fun aWeakLineInAVoiceCallChangesNoPicture() {
        connect()
        a.studio.wires.single().reach = bad
        repeat(40) { tick(5, 500) }
        assertEquals(WeakLine.FULL, a.studio.wires.single().step)
        assertFalse(a.call!!.seats[0].unsent)
        a.calls.camera(true)
        wait("the camera is tried all the same") { b.call!!.seats[0].camera }
        pass("and rests then", 40, 500) { a.call!!.seats[0].unsent }
        a.calls.camera(false)
        wait("camera off is camera off") { !b.call!!.seats[0].rests && a.call!!.note.isEmpty() }
    }

    /** In a group only the one with the weak line goes without the picture. */
    @Test fun inAGroupOnlyTheWeakLineRests() = three { c, g ->
        a.ring(g, true)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.answer(true); c.calls.answer(true)
        wait("all see each other") { listOf(a, b, c).all { s -> s.call!!.others.size == 2 && s.call!!.others.all { it.place == Place.ON && it.camera } } }
        val toB = a.studio.wires.first { w -> b.studio.wires.any { it.peer === w } }
        toB.reach = bad
        pass("it rests for B", 40, 500) { a.call!!.seats.first { it.who == b.phone.id }.unsent }
        wait("B is told") { b.call!!.seats.first { it.who == a.phone.id }.rests }
        assertFalse(a.call!!.seats.first { it.who == c.phone.id }.unsent)
        assertTrue(c.call!!.seats.first { it.who == a.phone.id }.camera)
        assertTrue(a.call!!.note, "but your picture is paused" in a.call!!.note)
    }

    /** "Video only on Wi-Fi": on mobile data no picture goes in either direction; back on Wi-Fi both come by themselves. */
    @Test fun videoOnlyOnWifi() {
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        connect(video = true)
        wait("on Wi-Fi everything is as always") { a.call!!.seats[0].camera && b.call!!.seats[0].camera }
        a.calls.watched = true
        a.phone.e.media.metered = { true }
        pass("the camera stops", 30, 500) { !a.studio.camera && !a.call!!.camera }
        assertEquals(ON_WIFI, a.call!!.note)
        wait("nobody sends A a picture") { b.studio.wires.single().step == WeakLine.REST && !b.call!!.seats[0].camera && !a.call!!.seats[0].camera }
        assertTrue("B is told so", "without video now" in b.call!!.note)
        assertTrue(a.studio.mic && b.studio.mic && b.studio.camera && a.call!!.stage == Stage.ON)
        assertFalse(a.calls.mayShare()); assertEquals(SHARE_ON_WIFI, a.call!!.note)
        a.phone.e.media.metered = { false }
        pass("on Wi-Fi it comes back", 30, 500) { a.studio.camera && a.call!!.camera }
        wait("in both directions") { a.call!!.seats[0].camera && b.call!!.seats[0].camera && b.studio.wires.single().step == WeakLine.FULL }
        assertEquals("", a.call!!.note); assertEquals("", b.call!!.note)
    }

    @Test fun aVideoCallBegunOnMobileDataWaitsForWifi() {
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        a.phone.e.media.metered = { true }
        connect(video = true)
        assertFalse(a.studio.camera); assertEquals(ON_WIFI, a.call!!.note)
        wait("B sends nothing") { b.studio.wires.single().step == WeakLine.REST }
        a.calls.camera(true) // a tap while it waits: the camera stays off, also on Wi-Fi
        assertEquals("", a.call!!.note)
        a.phone.e.media.metered = { false }
        pass("B's picture comes", 30, 500) { a.call!!.seats[0].camera }
        repeat(10) { tick(5, 500) }
        assertFalse(a.studio.camera)
    }

    /** Nobody looks at the page when the phone finds its Wi-Fi: the camera does not film a pocket. */
    @Test fun theCameraWaitsUntilSomebodyLooks() {
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        a.phone.e.media.metered = { true }
        connect(video = true)
        a.calls.watched = false
        a.phone.e.media.metered = { false }
        pass("Wi-Fi is noticed", 30, 500) { !a.call!!.offWifi }
        assertFalse(a.studio.camera)
        a.calls.wake()
        assertTrue(a.studio.camera && a.call!!.camera)
    }

    @Test fun theCameraComesBackOnlyAfterTheHoldAndOnWifi() {
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        connect(video = true)
        a.calls.watched = true
        a.phone.e.media.metered = { true }
        pass("the camera stops", 30, 500) { !a.studio.camera }
        a.calls.hold(true)
        a.phone.e.media.metered = { false }
        pass("Wi-Fi is noticed", 30, 500) { !a.call!!.offWifi }
        assertFalse("on hold nobody is filmed", a.studio.camera)
        a.calls.hold(false)
        assertTrue(a.studio.camera && a.call!!.camera)
        a.calls.hold(true)
        a.phone.e.media.metered = { true }
        pass("mobile data is noticed", 30, 500) { a.call!!.offWifi }
        a.calls.hold(false)
        assertFalse(a.studio.camera); assertEquals(ON_WIFI, a.call!!.note)
        a.phone.e.media.metered = { false }
        pass("and on Wi-Fi it is there again", 30, 500) { a.studio.camera }
    }

    private val small = app.relay.core.Turn(listOf("turn:reserve.test:443"), "name", "word", 3600)
    private val none = app.relay.core.Turn(listOf("stun:relay.test"))

    @Test fun aVoiceCallThatFindsNoWayGetsTheSmallRelay() {
        for (s in listOf(a, b)) s.graph.outside.relays = { reserve -> if (reserve) small else none }
        Air.down = true
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        pass("both hear each other", 100, 250, 50) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        for (s in listOf(a, b)) assertTrue("asked once at most, and never before it was needed: ${s.graph.outside.asked}", s.graph.outside.asked.first() == false && s.graph.outside.asked.count { it } <= 1)
        val s = if (a.call!!.reserve) a else b
        assertTrue(s.call!!.reserve)
        s.calls.camera(true)
        assertFalse(s.studio.camera); assertEquals(VOICES_ONLY, s.call!!.note)
        assertFalse(s.calls.mayShare())
        val o = if (s === a) b else a
        wait("the other one sends no picture either") { o.studio.wires.last().step == WeakLine.REST }
    }

    /** A video call that finds no way but the small relay. */
    private fun narrow() {
        for (s in listOf(a, b)) { s.graph.outside.relays = { reserve -> if (reserve) small else none }; s.calls.watched = true }
        Air.down = true
        a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(true)
        pass("both hear each other", 100, 250, 50) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
    }

    /** It goes on with the voices, both are told why, and no picture goes over the small relay. */
    @Test fun aVideoCallWithoutAnotherWayGoesOnWithTheVoices() {
        narrow()
        wait("both cameras rest") { listOf(a, b).all { !it.studio.camera && !it.call!!.camera && it.call!!.note == VOICES_ONLY } }
        assertTrue("it stays a video call that waits", a.call!!.video && a.call!!.reserve && b.call!!.reserve)
        for (s in listOf(a, b)) assertTrue("asked once at most: ${s.graph.outside.asked}", s.graph.outside.asked.count { it } <= 1)
        repeat(20) { tick(5, 500) }
        val all = (a.studio.wires + b.studio.wires).filter { it.small == true }
        assertTrue("no picture over it, on ${all.size} ends", all.isNotEmpty() && all.none { it.filmed || it.films })
        assertTrue(a.studio.mic && b.studio.mic)
        a.calls.camera(true) // touched while it waits: it stays off, also later
        assertEquals("", a.call!!.note)
        assertFalse(a.studio.camera)
    }

    @Test fun thePicturesComeBackOnABetterWay() {
        narrow()
        wait("both cameras rest") { listOf(a, b).all { !it.studio.camera } }
        val tries = { a.studio.wires.sumOf { it.restarts } + b.studio.wires.sumOf { it.restarts } }
        val before = tries()
        pass("a better way is looked for every minute", 150, 500) { tries() > before }
        assertTrue("not before there is one", !a.studio.camera && !b.studio.camera)
        (a.studio.wires + b.studio.wires).forEach { if (it.small == true) it.small = false }
        tick(5, 1_000)
        assertTrue("one moment is not enough", !a.studio.camera && !b.studio.camera)
        pass("both film again", 60, 500) { a.studio.camera && b.studio.camera }
        wait("and see each other") { a.call!!.seats[0].camera && b.call!!.seats[0].camera && (a.studio.wires + b.studio.wires).filter { !it.closed }.all { it.films && it.step == WeakLine.FULL } }
        assertEquals("", a.call!!.note); assertEquals("", b.call!!.note)
        (a.studio.wires + b.studio.wires).forEach { if (it.small == false) it.small = true }
        pass("the better way is gone: the voices again", 20, 500) { !a.studio.camera && !b.studio.camera }
    }

    /** One encoder for all is for calls of more than two; a call of two keeps its own. */
    @Test fun onlyALargerCallSharesOneEncoder() = three { c, g ->
        connect(true)
        assertFalse(a.studio.many); assertFalse(b.studio.many)
        a.calls.hangUp()
        pass("over, and the pages are closed", 30, 500) { a.call == null && b.call == null }
        a.ring(g, true)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.answer(true); c.calls.answer(true)
        wait("all three", 30) { talking(a, b, c) }
        for (s in listOf(a, b, c)) assertTrue(s.studio.many)
    }

    @Test fun aCallThatConnectsNeverAsksForTheSmallRelay() {
        connect()
        repeat(30) { tick(5) ; tick(0, 1_000) }
        assertEquals(listOf(false), a.graph.outside.asked.toList())
    }

    /** "Who may ring you in groups": only contacts. Who is no contact does not ring this phone; who is, does. */
    @Test fun onlyContactsRingInGroups() = three { c, g ->
        runBlocking { c.phone.e.tx { put(contact(b.phone.id)!!.copy(bond = Bond.STRANGER)) } }
        b.ring(g, false)
        wait("all others ring, while everybody may") { a.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.hangUp()
        wait("over") { a.free() && c.free() && b.free() }
        pass("screens closed", 15) { a.call == null && b.call == null && c.call == null }
        runBlocking { c.phone.e.save { it.copy(groupRing = GroupRing.CONTACTS) } }
        b.ring(g, false)
        wait("A rings") { a.call?.stage == Stage.ASKING }
        Thread.sleep(800); tick(5)
        assertNull("C does not ring for somebody who is no contact", c.call)
        b.calls.hangUp()
        pass("screens closed", 15) { a.call == null && b.call == null }
        a.ring(g, false)
        wait("a contact rings C") { c.call?.stage == Stage.ASKING }
    }

    /** Screen sharing: the others get a picture while it runs, and nothing when it ends. */
    @Test fun theScreenIsShared() {
        connect()
        a.calls.share("grant")
        wait("shared") { a.studio.sharing && a.call!!.sharing && b.call!!.seats[0].camera }
        a.calls.share(null)
        wait("stopped") { !a.studio.sharing && !a.call!!.sharing && !b.call!!.seats[0].camera }
    }

    /** Sharing ends with the call: nothing is filmed any more once it is over. */
    @Test fun sharingStopsWhenTheCallEnds() {
        connect()
        a.calls.share("grant")
        wait("shared") { a.studio.sharing && a.call!!.sharing }
        // stopped from Android's own bar: the call says so and the other side sees no picture any more
        a.studio.stopShare()
        wait("stopped from outside") { !a.call!!.sharing && !b.call!!.seats[0].camera }
        a.calls.share("grant")
        wait("shared again") { a.studio.sharing && a.call!!.sharing }
        b.calls.hangUp()
        wait("over") { a.free() && b.free() }
        assertFalse("the screen is no longer filmed", a.studio.sharing)
    }

    /** Somebody added to a video call sees and is seen. */
    @Test fun aThirdPersonJoinsAVideoCall() = three(friends = false) { c, _ ->
        connect(video = true)
        a.calls.add(listOf(c.phone.id))
        wait("C rings, as a video call") { c.call?.stage == Stage.ASKING && c.call!!.video }
        c.calls.answer(true)
        wait("all three", 30) { talking(a, b, c) }
        wait("C sees the others' pictures") { c.call!!.others.count { it.picture != null } == 2 }
    }

    /** The app is killed during a call: the history kept it while it ran, and the next start closes it with a line in the chat. */
    @Test fun aKilledAppKeepsTheCall() {
        connect()
        wait("kept while it runs") { b.rows().any { it.endedAt == 0L && it.answeredAt > 0 } }
        a.calls.hangUp()
        wait("history") { a.rows().all { it.endedAt > 0 } && b.rows().all { it.endedAt > 0 } }
        val id = "k" + System.nanoTime()
        work { a.phone.e.chats.saveCall(CallRow(id, b.phone.id, a.phone.id, true, false, a.phone.e.now() - 60_000, a.phone.e.now() - 50_000, 0, CallEnd.DONE, true)) }
        Side(a.phone) // the app starts again
        wait("closed") { a.rows().any { it.id == id && it.endedAt > 0 } }
        wait("in the chat") { a.phone.e.dao.message("c-$id") != null }
    }

    // ---- the call sits down at a game table

    /** Sets a table from A's call and waits until B is asked to sit down. */
    private fun setTable(kind: String = "ludo", vararg asked: Side = arrayOf(b)): String {
        val room = work { a.graph.setTable(kind) }
        wait("asked to sit down") { asked.all { s -> s.call?.table?.room == room && s.call?.table?.mine == false } }
        assertEquals("Host", b.call!!.table!!.by)
        return room
    }

    private fun Side.sit(room: String) { val t = call!!.table!!; work { graph.tables.join(t.room, t.secret) }; atTable(room) }
    /** The page of the table is in front of this person. */
    private fun Side.atTable(room: String) { calls.sitAt(room); phone.e.net().at(room) }

    /** Call, table, back: the pictures get small at the table and large again, and the connection is never made anew. */
    @Test fun theCallGoesToTheTableAndBack() {
        connect(video = true)
        val wires = a.studio.wires.size to b.studio.wires.size
        val room = setTable()
        a.atTable(room); b.sit(room)
        wait("small pictures both ways") { a.studio.wires.last().fitted == 480 && b.studio.wires.last().fitted == 480 }
        assertTrue("the voices stay whole at the table", a.studio.wires.last().shared?.second != true && b.studio.wires.last().shared?.second != true)
        a.calls.fit(350) // the table measured its pictures: B sends no more than that
        wait("B sends what A shows") { b.studio.wires.last().fitted == 360 }
        assertNull("B sat down: the ask is answered", app.relay.calls.openAsk(b.call!!))
        work { a.graph.tables.load(room); a.graph.startWhenAllSit(room) }
        wait("the table starts by itself when both sit") { work { a.graph.tables.load(room) }; a.graph.tables.rooms.value[room]?.status == "playing" }
        b.calls.sitAt(null) // B leaves the table: the call page again
        wait("B's pictures large again") { a.studio.wires.last().fitted == 0 }
        assertNull("on the call page the game is not asked again", app.relay.calls.openAsk(b.call!!))
        assertEquals("the talk never broke", wires, a.studio.wires.size to b.studio.wires.size)
        assertTrue(a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
        assertTrue(b.call!!.video)
    }

    /** The one who asked has another app in front while the other sits down: no page of theirs is awake, and the game begins all the same. */
    @Test fun theTableStartsWithoutThePageOfWhoSetIt() {
        connect()
        a.graph.tables.start(a.phone.e); a.graph.startTables()
        val room = setTable("pairs")
        assertEquals("one of them sits", "lobby", a.graph.tables.rooms.value[room]?.status)
        b.sit(room)
        wait("it is started by itself, and waits for them") { work { b.graph.tables.load(room) }; b.graph.tables.rooms.value[room]?.gathers == true }
        assertEquals("nobody's turn runs while they are away", "lobby", b.graph.tables.rooms.value[room]?.status)
        a.atTable(room)
        wait("it begins when they are back") { work { b.graph.tables.load(room) }; b.graph.tables.rooms.value[room]?.status == "playing" }
        val theirs = b.graph.tables.rooms.value[room]!!.beginsAt
        wait("the same moment on both phones") { theirs > 0 && a.graph.tables.rooms.value[room]?.beginsAt == theirs }
    }

    /** One person is enough for some games, but a table set from a call waits for who is still rung. */
    @Test fun aTableWaitsForWhoIsStillRung() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        for (kind in listOf("words", "pairs")) {
            val room = work { a.graph.setTable(kind) }
            a.calls.sitAt(room)
            work { a.graph.tables.load(room); a.graph.startWhenAllSit(room); a.graph.tables.load(room) }
            assertEquals("$kind began without them", "lobby", a.graph.tables.rooms.value[room]?.status)
        }
        b.calls.answer(false)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        val room = setTable("pairs")
        a.atTable(room)
        work { a.graph.tables.load(room); a.graph.startWhenAllSit(room); a.graph.tables.load(room) }
        assertEquals("they hear each other, and one of them sits", "lobby", a.graph.tables.rooms.value[room]?.status)
        b.sit(room)
        work { a.graph.tables.load(room); a.graph.startWhenAllSit(room) }
        wait("it starts when both sit") { work { a.graph.tables.load(room) }; a.graph.tables.rooms.value[room]?.status == "playing" }
    }

    /** The call ends at the table: the table stays and goes on. */
    @Test fun theCallEndsAtTheTable() {
        connect()
        val room = setTable()
        a.atTable(room); b.sit(room)
        work { a.graph.tables.load(room); a.graph.startWhenAllSit(room) }
        wait("playing") { work { a.graph.tables.load(room) }; a.graph.tables.rooms.value[room]?.status == "playing" }
        a.calls.hangUp()
        wait("over") { a.free() && b.free() }
        work { b.graph.tables.load(room) }
        assertEquals("the game goes on without the call", "playing", b.graph.tables.rooms.value[room]?.status)
    }

    /** The other one says "Not now": the call goes on, the table waits, nothing starts by itself. */
    @Test fun theSecondPersonDeclinesTheTable() {
        connect()
        val room = setTable("beads")
        b.calls.notNow()
        assertNull(b.call!!.table)
        work { a.graph.tables.load(room); a.graph.startWhenAllSit(room) }
        assertEquals("lobby", a.graph.tables.rooms.value[room]?.status)
        assertTrue(a.call?.stage == Stage.ON && b.call?.stage == Stage.ON && a.call!!.table?.mine == true)
    }

    /** The ask to a table is shown outside the call page as long as it stands, and the one who asked hears both answers. */
    @Test fun theAskIsSeenEverywhereAndAnswered() {
        connect()
        val room = setTable("ludo")
        val asks = b.graph.outside.asks
        wait("the notification asks") { asks.lastOrNull() == room }
        assertEquals("Host wants to play Homeward", tableWords(b.call!!.table!!))
        b.calls.notNow()
        wait("not now: gone on B, heard on A") { asks.last() == "-" && a.call!!.answers.values.singleOrNull() == false }
        assertEquals("Guest: not now", answerWords(a.call!!))
        // asked again: B sits down, A hears that B comes
        val again = setTable("beads")
        wait("asked again") { asks.last() == again }
        a.calls.sitAt(again); b.sit(again)
        wait("coming") { a.call!!.answers.values.singleOrNull() == true && asks.last() == "-" }
        assertEquals("Guest is coming", answerWords(a.call!!))
        assertNull("once the game has begun they are there", answerWords(a.call!!, begun = true))
        // it is news, not a sign for the whole game: the line goes back to the call's time
        wait("said for a moment") { answerWords(a.call!!) == null }
        assertTrue("the answer itself is kept", a.call!!.answers.values.single())
        assertTrue(a.call!!.table?.mine == true && b.call?.stage == Stage.ON)
    }

    /** Both leave the table of the first game: the call knows it no longer, and either of them can ask to another one in the same call. */
    @Test fun anotherGameInTheSameCall() {
        connect()
        val room = setTable("ludo")
        a.calls.sitAt(room); b.sit(room)
        wait("the answer") { a.call!!.answers.values.singleOrNull() == true }
        work { a.graph.tables.leave(room); b.graph.tables.leave(room) }
        a.calls.sitAt(null); b.calls.sitAt(null)
        assertNull("the one who set it", a.call!!.table)
        assertNull("the one who came", b.call!!.table)
        val next = work { b.graph.setTable("beads") }
        wait("now the other one asks") { a.call!!.table?.let { it.room == next && !it.mine } == true }
        assertTrue(a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
    }

    /** Somebody who comes into the call after the ask is asked to the same table. */
    @Test fun whoJoinsLaterIsAskedToTheTableToo() = three(friends = false) { c, _ ->
        connect()
        val room = setTable("ludo")
        a.calls.add(listOf(c.phone.id))
        wait("C rings") { c.call?.stage == Stage.ASKING }
        assertNull("nobody is asked to a table while it rings", c.call!!.table)
        c.calls.answer(false)
        wait("all three", 30) { talking(a, b, c) }
        wait("C is asked too") { c.call?.table?.let { it.room == room && !it.mine } == true }
    }

    /** A newer app may say something this one does not know, and an older one never answers an ask: the call goes on either way. */
    @Test fun wordsOfANewerAppDoNotDisturbTheCall() {
        connect()
        work { a.phone.e.express(listOf(b.phone.id), CallSignal(a.call!!.id, "a word of tomorrow", sdp = "something"), null) }
        a.calls.mute(true)
        wait("what comes after it is heard") { b.call!!.seats[0].muted }
        assertTrue("both still talk", a.call?.stage == Stage.ON && b.call?.stage == Stage.ON)
        // asked to a table, the older app is silent: the asker waits without an answer, and the call can still be ended
        setTable("ludo")
        tick(300)
        assertTrue(a.call!!.answers.isEmpty() && answerWords(a.call!!) == null && a.call?.stage == Stage.ON)
        a.calls.hangUp()
        wait("over") { a.free() && b.free() }
    }

    /** The one who asked leaves the table before anybody came: the ask is taken back on the other phone. The call ending takes it away too. */
    @Test fun anAskTakenBackOrEndedGoes() {
        connect()
        val room = setTable("ludo")
        a.calls.sitAt(room)
        a.calls.sitAt(null)
        wait("taken back") { b.call!!.table == null && b.graph.outside.asks.last() == "-" }
        assertNull(a.call!!.table)
        setTable("beads")
        a.calls.hangUp()
        wait("over") { a.free() && b.free() }
        assertTrue("the call's end takes every notification away", "ended" in b.log)
    }

    /** Both ask at the same moment: both phones end up asked to the same one table. On hold the ask still comes. */
    @Test fun twoAsksThatCrossMeetAtOneTable() {
        connect()
        b.calls.hold(true)
        val ra = work { a.graph.setTable("ludo") }
        val rb = work { b.graph.setTable("beads") }
        val first = minOf(ra, rb)
        wait("both agree") { a.call?.table?.room == first && b.call?.table?.room == first }
        assertTrue("the one whose table stays asked, the other is asked", (a.call!!.table!!.mine) != (b.call!!.table!!.mine))
    }

    /** A group call of four sits down at one table, and it starts when all four are there. */
    @Test fun aGroupCallOfFourSitsDown() {
        val c = Side(work { relay.join("Third", "third_one") })
        val d = Side(work { relay.join("Fourth", "fourth_one") })
        try {
            work { for (x in listOf(c, d)) befriend(a.phone, x.phone); befriend(b.phone, c.phone); befriend(b.phone, d.phone); befriend(c.phone, d.phone) }
            val g = work { a.phone.e.chats.createGroup("Circle", listOf(b.phone.id, c.phone.id, d.phone.id)) }
            wait("group everywhere") { listOf(b, c, d).all { it.phone.e.dao.chat(g) != null } }
            a.ring(g, false)
            wait("three ring") { listOf(b, c, d).all { it.call?.stage == Stage.ASKING } }
            listOf(b, c, d).forEach { it.calls.answer(false) }
            wait("all four", 40) { talking(a, b, c, d) }
            val room = setTable("ludo", b, c, d)
            a.atTable(room)
            listOf(b, c).forEach { it.sit(room) }
            work { a.graph.tables.load(room); a.graph.startWhenAllSit(room) }
            assertEquals("not before the fourth", "lobby", a.graph.tables.rooms.value[room]?.status)
            d.sit(room)
            wait("all four sit, it starts") { work { a.graph.tables.load(room); a.graph.startWhenAllSit(room); a.graph.tables.load(room) }; a.graph.tables.rooms.value[room]?.status == "playing" }
            assertTrue(talking(a, b, c, d))
        } finally { c.phone.close(); d.phone.close() }
    }

    /** Three talk, two sit at the table, and the third goes away from the call instead: nobody waits for them any more. */
    @Test fun theTableStartsWhenWhoDidNotSitLeavesTheCall() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(a.phone, c.phone); befriend(b.phone, c.phone) }
            val g = work { a.phone.e.chats.createGroup("Circle", listOf(b.phone.id, c.phone.id)) }
            wait("group everywhere") { listOf(b, c).all { it.phone.e.dao.chat(g) != null } }
            a.graph.tables.start(a.phone.e); a.graph.startTables()
            a.ring(g, false)
            wait("two ring") { listOf(b, c).all { it.call?.stage == Stage.ASKING } }
            listOf(b, c).forEach { it.calls.answer(false) }
            wait("all three", 40) { talking(a, b, c) }
            val room = setTable("ludo", b, c)
            a.atTable(room); b.sit(room)
            wait("A knows that B sits") { a.graph.tables.rooms.value[room]?.seats?.size == 2 }
            assertEquals("not without the third", "lobby", a.graph.tables.rooms.value[room]?.status)
            c.calls.hangUp()
            wait("it starts with the two") { Snapshot.sendApplyNotifications(); work { b.graph.tables.load(room) }; b.graph.tables.rooms.value[room]?.status == "playing" }
        } finally { c.phone.close() }
    }

    /** From a table without a call: "Call the table" rings the other, and on answering both are in their seats at once. */
    @Test fun theTableCallsItsPeople() {
        val t = work { a.graph.tables.create("beads") }
        work { a.phone.e.chats.inviteToGame(b.phone.id, t); b.graph.tables.join(t.id, t.secret) }
        work { a.graph.tables.load(t.id) }
        assertNull(work { a.graph.callTable(t.id, false) })
        wait("B rings, from the table") { b.call?.stage == Stage.ASKING && b.call?.table?.seated == true && b.call?.table?.room == t.id }
        assertEquals(t.id, a.call?.atTable)
        b.calls.answer(false)
        wait("talking") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
    }

    // ---- who is left alone, and what a call leaves behind

    /** A group call that the third never answered: once the other one hangs up nobody can still come, and the call does not stand open with an open microphone for ever. */
    @Test fun whoIsLeftAloneIsNotKeptInTheCall() = three { c, g ->
        c.phone.e.wanted.value = false
        wait("C is off") { c.phone.e.online.value == app.relay.core.Online.OFF }
        a.ring(g, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        a.calls.hangUp()
        wait("A is gone") { b.free() || b.call?.others?.isEmpty() == true }
        pass("the call of B ends too", 100) { b.free() }
    }

    /** The same for the one who rang: whoever answered has left, the third never came. */
    @Test fun whoRangAndIsLeftAloneIsNotKeptInTheCall() = three { c, g ->
        c.phone.e.wanted.value = false
        wait("C is off") { c.phone.e.online.value == app.relay.core.Online.OFF }
        a.ring(g, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        b.calls.hangUp()
        wait("B is gone") { a.free() || a.call?.others?.isEmpty() == true }
        pass("the call of A ends too", 100) { a.free() }
    }

    /** Whoever was off while the others talked learns afterwards that there was a call, and whose it was. */
    @Test fun whoWasOffDuringAGroupCallHearsWhoRang() = three { c, g ->
        c.phone.e.wanted.value = false
        wait("C is off") { c.phone.e.online.value == app.relay.core.Online.OFF }
        a.ring(g, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        repeat(60) { tick(20, 1000) }
        assertTrue("they still talk", talking(a, b))
        b.calls.hangUp()
        wait("over") { b.free() }
        if (!a.free()) a.calls.hangUp()
        wait("over for A") { a.free() }
        tick(400)
        c.phone.e.wanted.value = true
        wait("C hears of it", 30) { c.rows().any { it.end == CallEnd.MISSED } }
        assertEquals("and who rang", a.phone.id, c.rows().first { it.end == CallEnd.MISSED }.caller)
    }

    /** The same after a minute: the ring has run out on the service, and only what the one who rang leaves behind tells of the call. */
    @Test fun whoseRingRanOutHearsAfterwardsWhoRang() = three { c, g ->
        c.phone.e.wanted.value = false
        wait("C is off") { c.phone.e.online.value == app.relay.core.Online.OFF }
        a.graph.outside.post = { to, x -> a.phone.e.express(if (x.what == "ring") to - c.phone.id else to, x, g, 60, null) }
        a.ring(g, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        repeat(60) { tick(20, 1000) }
        assertTrue("they still talk", talking(a, b))
        a.calls.hangUp()
        wait("over") { a.free() && b.free() }
        tick(400)
        c.phone.e.wanted.value = true
        wait("C hears of it", 30) { c.rows().any { it.end == CallEnd.MISSED } }
        assertEquals("and who rang", a.phone.id, c.rows().first { it.end == CallEnd.MISSED }.caller)
        assertNull("nothing rings", c.call)
    }

    /** Somebody comes in and falls silent before a connection was there (an empty battery): when all others have left, they hold nobody in the call. */
    @Test fun whoNeverConnectsHoldsNobodyInTheCall() = three { c, g ->
        a.ring(g, false)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("two talk") { talking(a, b) }
        c.studio.gate = kotlinx.coroutines.CompletableDeferred() // it says yes, and nothing more comes from it
        c.calls.answer(false)
        wait("C is on the way in") { b.call!!.seats.first { it.who == c.phone.id }.place == Place.JOINING }
        c.graph.scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel(); c.phone.e.stop() // its battery is empty
        a.calls.hangUp()
        wait("A is gone") { b.call?.seats?.first { it.who == a.phone.id }?.place == Place.GONE || b.free() }
        pass("the call of B ends", 150) { b.free() }
    }

    /** The first of a group who answers cannot be reached. The other one still rings, and may well be: the call waits for them. */
    @Test fun whoCannotBeReachedDoesNotEndTheRingingForTheOthers() = three { c, g ->
        a.ring(g, false)
        wait("both ring") { b.call?.stage == Stage.ASKING && c.call?.stage == Stage.ASKING }
        b.studio.gate = kotlinx.coroutines.CompletableDeferred()
        b.calls.answer(false)
        wait("B is on the way in") { a.call!!.seats.first { it.who == b.phone.id }.place == Place.JOINING }
        b.phone.e.wanted.value = false
        repeat(36) { tick(20, 1000) }
        assertTrue("it still rings at C", c.call?.stage == Stage.ASKING)
        c.calls.answer(false)
        wait("A and C talk") { talking(a, c) }
        a.calls.hangUp()
    }

    /** Hung up while this phone was still getting ready, and somebody else rung: the late answer to the first call opens no line in the second. */
    @Test fun aLateAnswerOpensNothingInTheNextCall() = three { c, _ ->
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        a.studio.gate = gate
        a.ring(b.phone.id, false)
        wait("B rings") { b.call?.stage == Stage.ASKING }
        b.calls.answer(false)
        wait("A has heard the answer") { b.call?.stage == Stage.JOINING }
        repeat(20) { tick(50) }
        a.calls.hangUp()
        a.ring(c.phone.id, false)
        wait("C rings") { c.call?.stage == Stage.ASKING && a.call?.chat == c.phone.id }
        gate.complete(Unit)
        repeat(20) { tick(50) }
        assertEquals("no line to B in the call with C", 0, a.studio.wires.size)
        a.calls.hangUp()
    }

    /** An ordinary call comes in while this phone is still getting ready: on hold means that nothing is heard, also then. */
    @Test fun onHoldFromTheFirstMomentNobodyIsHeard() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        a.studio.gate = gate
        a.ring(b.phone.id, false)
        wait("it calls") { a.call != null }
        a.calls.hold(true)
        gate.complete(Unit)
        repeat(20) { tick(50) }
        assertFalse("the microphone rests", a.studio.mic)
        a.calls.hold(false)
        assertTrue("and is there again", a.studio.mic)
        a.calls.hangUp()
    }

    /** The first call after the start of the app needs a moment until sound and camera are there: whoever touches a button before that ends nothing. */
    @Test fun aButtonTouchedBeforeTheCallIsReadyBreaksNothing() {
        val s = app.relay.calls.RtcStudio(a.graph.app)
        s.mic(false); s.sound(false); s.thrift(true)
        assertTrue("nothing to switch off yet", s.camera(false, true))
        assertTrue("it begins with the call", s.camera(true, true))
        assertTrue(s.screen(null) {})
        s.close()
    }

    /** Another app has the camera when a video call begins: it goes on without a picture, and both sides know. */
    @Test fun aCameraThatIsTakenFromTheStartIsSaid() {
        for ((one, two) in listOf(a to b, b to a)) {
            one.studio.hasCamera = false
            a.ring(b.phone.id, true)
            wait("ringing") { b.call?.stage == Stage.ASKING }
            b.calls.answer(true)
            wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
            assertFalse(one.call!!.camera)
            assertEquals("The camera is in use by another app", one.call!!.note)
            wait("the other one waits for no picture") { !two.call!!.seats[0].camera }
            one.studio.hasCamera = true
            a.calls.hangUp()
            wait("over") { a.free() && b.free() }
            a.calls.close(); b.calls.close()
        }
    }

    /** One of two phones is busy with an ordinary call and rings softly; declined there, the other one notes "declined" and not that somebody answered. */
    @Test fun declinedOnABusyPhoneIsDeclinedOnTheOther() = second(b) { n ->
        b.graph.outside.sim = true
        a.ring(b.phone.id, false)
        wait("both phones ring") { b.call?.stage == Stage.ASKING && n.call?.stage == Stage.ASKING }
        b.calls.decline()
        wait("both are silent") { b.free() && n.free() }
        wait("noted") { n.rows().isNotEmpty() }
        assertEquals(CallEnd.DECLINED, n.rows().single().end)
    }

    // ---- nothing is heard or seen that should not be

    /** Every word a call knows, said by somebody who changes the app: before this person has answered none of them opens the microphone, the camera or a line. */
    @Test fun nothingOpensBeforeTheAnswer() {
        a.ring(b.phone.id, false)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        val id = b.call!!.id
        for (what in listOf("accept", "here", "offer", "answer", "ice", "restart", "state", "small", "seen", "filmless", "ringing", "table-yes", "full?", "again", "ring"))
            work { a.phone.e.express(listOf(b.phone.id), CallSignal(id, what, true, "offer x", listOf(app.relay.core.Ice("0", 0, "route")), listOf(b.phone.id), camera = true, can = 1)) }
        repeat(60) { tick(20) }
        assertEquals("it still rings", Stage.ASKING, b.call?.stage)
        assertEquals(0, b.studio.openTimes); assertEquals(emptyList<String>(), b.studio.asks.toList()); assertEquals(0, b.studio.wires.size)
        assertFalse("a voice call stays one while it rings: \"Accept\" must not turn the camera on", b.call!!.video)
        b.calls.answer(b.call!!.video)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        assertFalse(b.studio.camera || a.studio.camera)
        assertEquals(emptyList<String>(), (a.studio.asks + b.studio.asks).filter { it == "camera" || it == "screen" })
    }

    /** In a voice call nobody's camera is ever asked for, whatever happens in it: the other one films, a hold, a lost line, another network, the app left and opened again. */
    @Test fun aVoiceCallNeverTouchesTheCamera() {
        connect()
        a.calls.watched = true
        b.calls.camera(true); wait("B is seen") { a.call!!.seats[0].camera && a.call!!.video }
        a.calls.hold(true); a.calls.hold(false); a.calls.wake()
        a.graph.visible.value = true; repeat(5) { tick(10) }; a.graph.visible.value = false; repeat(5) { tick(10) }; a.graph.visible.value = true; repeat(5) { tick(10) }; a.calls.wake()
        a.studio.wires.single().cut(); wait("the line comes back", 40) { a.call?.stage == Stage.ON && a.studio.wires.single().open }
        a.phone.e.media.metered = { true }; repeat(10) { tick(5, 1_000) }; a.phone.e.media.metered = { false }; repeat(10) { tick(5, 1_000) }
        b.calls.camera(false); a.calls.wake(); repeat(5) { tick(10) }
        assertEquals(emptyList<String>(), a.studio.asks.filter { it == "camera" || it == "screen" })
        assertFalse(a.call!!.camera)
    }

    /** Whoever pressed "Mute" stays silent until they lift it themselves: through a hold, a lost line, the camera on and off, other phones, another network. */
    @Test fun muteOutlivesEverything() {
        connect(video = true)
        a.calls.mute(true); a.studio.asks.clear()
        wait("the other one is told") { b.call!!.seats[0].muted }
        a.calls.hold(true); a.calls.hold(false)
        a.calls.camera(false); a.calls.camera(true); a.calls.flip()
        for (w in listOf(a, b)) { w.studio.wires.single().cut(); wait("the line comes back", 40) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON && a.studio.wires.single().open } }
        a.phone.e.media.metered = { true }; repeat(10) { tick(5, 1_000) }; a.phone.e.media.metered = { false }; repeat(10) { tick(5, 1_000) }
        a.calls.share("yes"); a.calls.share(null)
        a.calls.hold(true); a.calls.mute(false); a.calls.mute(true); a.calls.hold(false)
        assertEquals("the microphone was opened", emptyList<String>(), a.studio.asks.filter { it == "mic on" })
        assertFalse(a.studio.mic); assertTrue(a.call!!.muted && b.call!!.seats[0].muted)
        a.calls.mute(false)
        assertTrue(a.studio.mic)
    }

    /** Both ring each other in the same moment and both have pressed "Mute" meanwhile: one of the two calls gives way, and its "Mute" goes along. */
    @Test fun muteStaysWhenBothRingAtOnce() {
        val go = kotlinx.coroutines.CompletableDeferred<Unit>()
        for (x in listOf(a, b)) x.graph.outside.post = { to, signal -> go.await(); x.phone.e.express(to, signal) }
        a.ring(b.phone.id, false); b.ring(a.phone.id, false)
        wait("both ring") { a.call?.stage == Stage.CALLING && b.call?.stage == Stage.CALLING }
        a.calls.mute(true); b.calls.mute(true)
        go.complete(Unit)
        wait("one call", 30) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        for (x in listOf(a, b)) { assertTrue("the page says so", x.call!!.muted); assertFalse("nobody is heard", x.studio.mic); assertTrue(x.call!!.seats[0].muted) }
    }

    /** The same with an ordinary call of the phone that has put one of them on hold. */
    @Test fun aHoldStaysWhenBothRingAtOnce() {
        val go = kotlinx.coroutines.CompletableDeferred<Unit>()
        for (x in listOf(a, b)) x.graph.outside.post = { to, signal -> go.await(); x.phone.e.express(to, signal) }
        a.ring(b.phone.id, true); b.ring(a.phone.id, true)
        wait("both ring") { a.call?.stage == Stage.CALLING && b.call?.stage == Stage.CALLING }
        a.calls.hold(true); b.calls.hold(true)
        go.complete(Unit)
        wait("one call", 30) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        for (x in listOf(a, b)) { assertTrue("still on hold", x.call!!.held); assertFalse(x.studio.mic || x.studio.camera) }
    }

    /** Hanging up cuts sound and picture before anything else, and also when something breaks while the call is closed. */
    @Test fun whoHangsUpIsSilentAndDarkAtOnce() {
        connect(video = true)
        a.studio.wires.single().breaks = true; b.studio.wires.single().breaks = true
        runCatching { a.calls.hangUp() }
        assertEquals("what still went out when the line closed", emptyList<String>(), a.studio.stillOut.toList())
        assertFalse(a.studio.mic || a.studio.camera)
        assertEquals(Stage.OVER, a.call?.stage)
        wait("closed to the end") { a.studio.closed }
        wait("B hears of it") { b.free() }
        wait("B is closed too") { b.studio.closed && !b.studio.mic && !b.studio.camera }
    }

    /** A video call ended right after it began, at many different moments and by either of the two: nothing of it stays open on any of the phones. */
    @Test fun aCallEndedAtOnceLeavesNothingOpen() {
        for ((n, moment) in listOf(0, 1, 2, 3, 4, 6, 8, 11, 15, 20, 30, 45).withIndex()) {
            val who = if (n % 2 == 0) a else b
            a.studio.stillOut.clear(); b.studio.stillOut.clear()
            a.ring(b.phone.id, true)
            wait("ringing") { b.call?.stage == Stage.ASKING }
            b.calls.answer(true)
            repeat(moment) { tick(4) }
            who.calls.hangUp()
            assertFalse("at $moment", who.studio.mic || who.studio.camera)
            wait("over on both, at $moment") { a.free() && b.free() }
            repeat(10) { tick(5) } // whatever is still under way
            for (x in listOf(a, b)) {
                assertFalse("nothing goes out, at $moment", x.studio.mic || x.studio.camera || x.studio.sharing)
                assertEquals("no line stays, at $moment", 0, x.studio.wires.count { !it.closed })
            }
            assertEquals("cut before the line closed, at $moment", emptyList<String>(), who.studio.stillOut.toList())
            wait("closed, at $moment") { a.studio.closed && b.studio.closed }
            a.calls.close(); b.calls.close(); a.studio.wires.clear(); b.studio.wires.clear()
        }
    }

    /** Android's question for the screen was answered while an ordinary call came in: on hold nothing is shown. */
    @Test fun onHoldNoScreenBegins() {
        connect(video = true)
        a.calls.hold(true)
        assertFalse("not offered either", a.calls.mayShare())
        a.calls.share("yes")
        assertFalse(a.studio.sharing || a.call!!.sharing)
        a.calls.hold(false)
        assertFalse(a.studio.sharing)
    }

    /** The app has left the screen, with its small window: nobody is filmed who does not see the call. The voice goes on, and the camera comes back with the page. */
    @Test fun nobodyIsFilmedWhoDoesNotSeeTheCall() {
        a.graph.visible.value = true
        connect(video = true)
        wait("seen") { a.studio.camera && b.call!!.seats[0].camera }
        a.graph.visible.value = false
        wait("the camera rests") { !a.studio.camera && !a.call!!.camera }
        wait("the other one knows") { !b.call!!.seats[0].camera }
        assertTrue("the voice goes on", a.studio.mic)
        a.graph.visible.value = true; a.calls.watched = true; a.calls.wake()
        assertTrue("back on the page it films again", a.studio.camera && a.call!!.camera)
        a.calls.share("yes"); a.graph.visible.value = false
        repeat(10) { tick(10) }
        assertTrue("a shared screen goes on: other apps are what it is for", a.studio.sharing)
    }

    /** The ordinary call is over and nobody looks at the page yet, as with the phone at the ear: the camera waits. */
    @Test fun afterAHoldTheCameraWaitsForEyes() {
        connect(video = true)
        a.calls.watched = false
        a.calls.hold(true); a.calls.hold(false)
        assertFalse("it does not film a pocket", a.studio.camera)
        assertTrue(a.studio.mic)
        a.calls.wake()
        assertTrue(a.studio.camera && a.call!!.camera)
    }

    /** The other camera cannot be had: then there is no picture, and nobody is told that there is one. */
    @Test fun aCameraThatDoesNotTurnIsSaid() {
        connect(video = true)
        a.studio.hasCamera = false
        a.calls.flip()
        assertFalse(a.call!!.camera)
        wait("the other one knows") { !b.call!!.seats[0].camera }
    }

    /** "Off" is the last word: a camera that waited for Wi-Fi does not come on by itself after it. */
    @Test fun offIsTheLastWord() {
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        connect(video = true)
        a.calls.watched = true
        a.phone.e.media.metered = { true }
        pass("the camera waits", 30, 500) { !a.studio.camera }
        a.calls.camera(false)
        a.phone.e.media.metered = { false }
        pass("Wi-Fi is noticed", 30, 500) { !a.call!!.offWifi }
        repeat(10) { tick(5, 500) }
        assertFalse(a.studio.camera)
    }

    /** Somebody is blocked in the middle of the call with them: they hear and see nothing more. */
    @Test fun whoLeavesBeforeTheAnswerIsNotFilmedEither() {
        a.graph.visible.value = true; a.calls.watched = true
        a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING && a.studio.camera }
        a.graph.visible.value = false
        wait("the camera rests while it rings") { !a.studio.camera && !a.call!!.camera }
        b.calls.answer(false)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        repeat(10) { tick(10) }
        assertFalse("the answer turns no camera on", a.studio.camera || a.call!!.camera)
        a.graph.visible.value = true; a.calls.wake()
        assertTrue("back on the page it films", a.studio.camera && a.call!!.camera)
    }

    /** A question of Android stood longer than the call it was for: the answer to it counts for no other call. */
    @Test fun aLateWordMeansNoOtherCall() {
        a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        b.calls.answer(true, "gone")
        assertEquals("a yes to a call that is over", Stage.ASKING, b.call!!.stage)
        b.calls.answer(false, b.call!!.id)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        b.calls.camera(true, "gone"); b.calls.share("yes", "gone"); b.calls.mute(true, "gone")
        assertFalse("nothing of it reaches this call", b.studio.camera || b.studio.sharing || b.call!!.muted)
        assertTrue(b.studio.mic)
        b.calls.mute(true, b.call!!.id)
        b.calls.mute(false, "gone")
        assertTrue("and nobody is heard by it", b.call!!.muted && !b.studio.mic)
    }

    /** Signed out from another phone in the middle of a call: this phone leaves it, and nothing falls over. */
    @Test fun whoIsSignedOutIsOutOfTheCall() {
        connect(video = true)
        val was = a.phone.e.me.value
        a.phone.e.me.value = null
        wait("over") { a.free() }
        assertFalse(a.studio.mic || a.studio.camera)
        repeat(10) { tick(10) }
        a.phone.e.me.value = was
    }

    @Test fun whoIsBlockedIsOutOfTheCall() {
        connect(video = true)
        work { a.phone.e.chats.block(b.phone.id, true) }
        wait("over") { a.free() }
        assertFalse(a.studio.mic || a.studio.camera)
        wait("for them too") { b.free() }
    }

    /** The same after a third was asked and declined: the call counts as one of several then, and whoever is blocked is out of it all the same. */
    @Test fun whoIsBlockedIsOutAlsoAfterAThirdDeclined() = three { c, _ ->
        connect(video = true)
        a.calls.add(listOf(c.phone.id))
        wait("C rings") { c.call?.stage == Stage.ASKING }
        c.calls.decline()
        wait("C declined, and both know it") { listOf(a, b).all { x -> x.call!!.seats.any { it.who == c.phone.id && it.place == Place.GONE } } }
        work { a.phone.e.chats.block(b.phone.id, true) }
        wait("over") { a.free() }
        assertFalse(a.studio.mic || a.studio.camera)
        wait("for them too, for they know that nobody comes any more") { b.free() }
    }

    /** Blocked in a call of three: only the way to that one closes, nobody rings them again, and the third stays. */
    @Test fun whoIsBlockedLeavesACallOfThree() = three { c, _ ->
        connect(video = true)
        a.calls.add(listOf(c.phone.id))
        wait("C rings") { c.call?.stage == Stage.ASKING }
        c.calls.answer(true)
        wait("all three", 30) { talking(a, b, c) }
        work { a.phone.e.chats.block(b.phone.id, true) }
        wait("the way to B is closed") { a.call!!.seats.first { it.who == b.phone.id }.let { it.place == Place.GONE && it.wire == null } }
        assertEquals("C stays", listOf(c.phone.id), a.call!!.others.map { it.who })
        assertTrue(a.call!!.stage == Stage.ON && a.studio.mic)
        wait("B hears of it") { b.call!!.seats.first { it.who == a.phone.id }.place == Place.GONE }
        a.calls.ringAgain(); repeat(10) { tick(10) }
        assertEquals("not rung again", Place.GONE, a.call!!.seats.first { it.who == b.phone.id }.place)
    }

    /** Blocked while they ring: it stops. */
    @Test fun whoIsBlockedRingsNoMore() {
        a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        work { b.phone.e.chats.block(a.phone.id, true) }
        wait("it is quiet") { b.free() }
        assertFalse(b.studio.mic || b.studio.camera)
    }

    /** The app has left the screen, also from a game table: whatever a camera waited for, it films nobody until somebody looks again. */
    @Test fun whatWaitedFilmsNobodyWhileTheAppIsAway() {
        a.graph.visible.value = true
        runBlocking { a.phone.e.save { it.copy(callWifi = true) } }
        connect(video = true); a.calls.watched = true; a.calls.sitAt("t")
        a.phone.e.media.metered = { true }
        pass("mobile data: the camera rests", 30, 500) { !a.studio.camera }
        a.graph.visible.value = false; repeat(5) { tick(10) }
        a.phone.e.media.metered = { false }
        pass("Wi-Fi is noticed", 30, 500) { !a.call!!.offWifi }
        assertFalse("nobody looks", a.studio.camera || a.call!!.camera)
        a.graph.visible.value = true; repeat(5) { tick(10) }; a.calls.wake()
        assertTrue("back, and it films", a.studio.camera && a.call!!.camera)
        a.calls.hold(true); a.graph.visible.value = false; repeat(5) { tick(10) }; a.calls.hold(false)
        assertFalse("the ordinary call is over, and still nobody looks", a.studio.camera || a.call!!.camera)
        a.graph.visible.value = true; repeat(5) { tick(10) }; a.calls.wake()
        assertTrue(a.studio.camera && a.call!!.camera)
    }

    /** Once a call is gone nobody looks at one: a later one that is answered at a headset is not filmed because of it. */
    @Test fun nobodyLooksAtACallThatIsGone() {
        connect(video = true); a.calls.watched = true
        a.calls.hangUp()
        pass("the page is closed", 30, 500) { a.call == null }
        assertFalse(a.calls.watched)
    }

    /** The other phone says after a long while that pictures go again: that alone turns no camera on, the person does. After a short while it comes back as it went. */
    @Test fun theWordOfTheOtherStartsNoCameraAfterALongWhile() {
        connect(video = true); a.calls.watched = true
        fun says(words: String) = work { b.phone.e.express(listOf(a.phone.id), app.relay.core.CallSignal(a.call!!.id, "filmless", video = true, sdp = words, camera = true, can = app.relay.calls.Calls.CAN)) }
        says("voices"); wait("the camera rests") { !a.studio.camera && a.call!!.filmed }
        says(""); wait("a moment later it goes on") { a.studio.camera && a.call!!.camera }
        says("voices"); wait("it rests again") { !a.studio.camera && a.call!!.filmed }
        repeat(150) { tick(4, 1_000) }
        says(""); wait("the page says that it may") { "Touch" in a.call!!.note }
        assertFalse("nobody is filmed by the word of another", a.studio.camera || a.call!!.camera)
        a.calls.camera(true)
        assertTrue(a.studio.camera); assertEquals("", a.call!!.note)
    }

    /** The camera had stopped, and then the screen was shared: coming back to the page does not end the sharing and film instead. */
    @Test fun whoSharesTheScreenIsNotFilmedInstead() {
        connect(video = true)
        a.studio.lost(); wait("the camera stopped") { !a.call!!.camera }
        a.calls.share("yes"); assertTrue(a.studio.sharing)
        a.calls.wake()
        assertTrue("still shared", a.studio.sharing && a.call!!.sharing)
        assertFalse(a.studio.camera || a.call!!.camera)
    }

    /** Hung up while the service is slow to answer: the camera and the microphone are given back at once, not when it answers. */
    @Test fun aSlowServiceKeepsNothingOpen() {
        val never = kotlinx.coroutines.CompletableDeferred<Unit>()
        a.graph.outside.slowly = { never.await() }
        a.ring(b.phone.id, false)
        wait("it opens") { a.call?.stage == Stage.CALLING && a.graph.outside.asked.isNotEmpty() }
        a.calls.camera(true); assertTrue(a.studio.lens)
        a.calls.hangUp()
        wait("all given back", 5) { a.studio.closed && !a.studio.lens }
        never.complete(Unit)
    }

    /** Two touches on the call button in the same moment ring once. */
    @Test fun twoTouchesRingOnce() {
        a.ring(b.phone.id, true); a.ring(b.phone.id, true)
        wait("ringing") { b.call?.stage == Stage.ASKING }
        repeat(20) { tick(10) }
        assertEquals("opened once", 1, a.studio.openTimes)
        assertEquals("one call", b.call!!.id, a.call!!.id)
        assertEquals(null, b.calls.waiting.value)
        a.calls.hangUp()
        wait("over on both") { a.free() && b.free() }
        assertFalse(a.studio.mic || a.studio.camera || b.studio.mic || b.studio.camera)
        wait("closed") { a.studio.closed }
        assertEquals("the history has it once", 1, a.rows().size)
    }

    /** An old line to somebody that was replaced says that it broke: that is no word about the new one. */
    @Test fun anOldLineSaysNothingOfTheNewOne() {
        connect()
        val old = a.studio.wires.single(); val seat = a.call!!.seats[0]
        seat.wire = null // the other phone answers anew, and this one makes a second line
        old.cut(); repeat(5) { tick(10) }
        assertEquals(Place.ON, seat.place)
    }
}
