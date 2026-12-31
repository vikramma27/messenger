package app.relay

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Tongues
import app.relay.calls.Calls
import app.relay.calls.Captions
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.Written
import app.relay.calls.readBy
import app.relay.core.CallSignal
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CopyOnWriteArrayList

/** Captions between two phones: whose voice is written, that the other one knows it first, when they stop, and that nothing else about the call changes. */
@RunWith(RobolectricTestRunner::class)
class CaptionsTest {
    private lateinit var relay: Relay
    private lateinit var a: Side
    private lateinit var b: Side

    class Side(val phone: Phone) {
        val studio = FakeStudio()
        val graph = BenchGraph(ApplicationProvider.getApplicationContext(), phone, studio).also { it.state.value = Graph.State.Open(phone.e) }
        /** What this phone said in the call, in its order. */
        val said = CopyOnWriteArrayList<CallSignal>()
        /** Whether a word of this phone is lost on its way. */
        @Volatile var loses: (CallSignal) -> Boolean = { false }
        init { graph.outside.post = { to, s -> if (loses(s)) throw java.io.IOException("no network"); said += s; phone.e.express(to, s) }; graph.calls.start(phone.e) }
        val calls get() = graph.calls
        val call get() = calls.now.value
        val ears get() = graph.ears
        val step get() = call!!.captions.step
        fun words(what: String) = said.filter { it.what == what }.map { it.sdp }
    }

    private fun tick(real: Long, moved: Long = real) { Thread.sleep(real); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(moved)) }
    private fun <T> work(block: suspend CoroutineScope.() -> T): T { val x = CoroutineScope(Dispatchers.IO).async(block = block); val end = System.currentTimeMillis() + 60_000; while (!x.isCompleted) { tick(5); check(System.currentTimeMillis() < end) { "work takes too long" } }; return x.getCompleted() }
    private fun wait(what: String, step: Long = 5, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { tick(5, step); check(System.currentTimeMillis() < end) { "timed out: $what; A ${a.call?.stage} ${a.call?.captions?.step} '${a.call?.note}', B ${b.call?.stage}" } } }

    @Before fun setUp() {
        Air.down = false; Air.slow = 0; Air.asked = false; Air.wires.clear(); relay = Relay()
        a = Side(work { relay.join("Host", "host_one") }); b = Side(work { relay.join("Guest", "guest_one") }); work { befriend(a.phone, b.phone) }
    }
    @After fun tearDown() { a.phone.close(); b.phone.close(); relay.close() }

    private fun connect(video: Boolean = false) {
        a.graph.scope.launch { a.calls.ring(b.phone.id, video) }; wait("ringing") { b.call?.stage == Stage.ASKING }; b.calls.answer(video)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON && a.call!!.seats[0].place == Place.ON && b.call!!.seats[0].place == Place.ON }
    }
    private fun on() { assertNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); wait("captions are on") { a.step == Written.Step.ON && a.ears.begun > 0 } }
    private fun speaks(ms: Int = 500) = a.studio.wires.last().sound(tone(ms))
    private fun says(words: String, over: Boolean = true) = work { kotlinx.coroutines.withContext(Dispatchers.Main) { a.ears.says(words, over) } }

    @Test fun theirWordsStandHereAndTheyKnowIt() {
        connect(); on()
        assertEquals("they see it", 1, b.call!!.readBy.size); assertTrue("nobody is written there", a.call!!.readBy.isEmpty() && b.step == Written.Step.OFF && b.ears.begun == 0)
        speaks(); wait("their voice is taken") { a.ears.took >= 6_400 }; assertEquals("as loud as it came", 8_000 / 32_768f, a.ears.top, 0.001f)
        says("vanakkam", false); assertEquals("vanakkam", a.call!!.captions.text); says("vanakkam nanba"); says("how are you", false); assertEquals("vanakkam nanba how are you", a.call!!.captions.text)
        for (i in 1..9) says("sentence $i"); assertEquals("only the last ones are held", listOf("sentence 7", "sentence 8", "sentence 9"), a.call!!.captions.lines.toList())
        a.graph.captions.stop(a.call!!); assertEquals(Written.Step.OFF, a.step); assertEquals("", a.call!!.captions.text)
        wait("they know that it is over") { b.call!!.readBy.isEmpty() }; wait("nobody listens") { a.ears.ended == a.ears.begun }
        val n = a.ears.took; speaks(); tick(50); assertEquals(n, a.ears.took)
    }

    /** Not one word is understood before the other phone has said that it shows the sign. */
    @Test fun nothingIsHeardBeforeTheyKnow() {
        connect(); b.loses = { it.what == "captions-seen" }
        assertNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); wait("told") { b.call!!.readBy.isNotEmpty() }
        speaks(1_000); repeat(20) { tick(5) }; assertEquals(Written.Step.ASKS, a.step); assertEquals(0, a.ears.begun); assertEquals(0L, a.ears.took)
        b.loses = { false }; wait("said again until it is heard", 500) { a.step == Written.Step.ON }; assertEquals("what came before is not made up for", 0L, a.ears.took)
    }

    @Test fun aPhoneThatNeverAnswersIsNotWritten() {
        connect(); b.loses = { it.what == "captions-seen" }; assertNull(a.graph.captions.start(a.call!!, Tongues.ENGLISH))
        wait("given up", 200) { a.step == Written.Step.OFF }; assertTrue(a.call!!.note, "did not say that it shows" in a.call!!.note); assertEquals(0, a.ears.begun)
        wait("their sign goes, too") { b.call!!.readBy.isEmpty() }
    }

    @Test fun anOlderAppIsNeverWrittenAndItIsSaid() {
        connect(); a.call!!.seats[0].can = 1
        val why = a.graph.captions.start(a.call!!, Tongues.TAMIL)!!; assertTrue(why, "older version" in why && "Guest" in why)
        tick(50); assertEquals(Written.Step.OFF, a.step); assertTrue("not a word was sent", a.words("captions").isEmpty()); assertEquals(0, a.ears.begun)
        assertTrue("today's app says that it shows them", Calls.CAN >= Captions.SHOWS)
    }

    /** What goes out is what was agreed: no microphone, no camera, no new agreement, in a voice call and in a video call, with one muted. */
    @Test fun theySendNothingElseBecauseOfIt() {
        for (video in listOf(false, true)) {
            connect(video); a.calls.mute(true); wait("muted") { b.call!!.seats[0].muted }
            val asks = a.studio.asks.toList() to b.studio.asks.toList(); val wires = a.studio.wires.size to b.studio.wires.size; val deals = a.said.count { it.what in DEALS } + b.said.count { it.what in DEALS }
            fun out() = listOf(a.studio.mic, a.studio.camera, a.studio.sharing, b.studio.mic, b.studio.camera, b.studio.sharing)
            val before = out()
            on(); speaks(); says("hello"); a.studio.tap(tone(300, 30_000), 48_000, 1); wait("their voice") { a.ears.took >= 6_400 }
            assertTrue("one's own voice is never in it: ${a.ears.top}", a.ears.top < 0.3f)
            a.graph.captions.stop(a.call!!); wait("off") { b.call!!.readBy.isEmpty() }
            assertEquals(before, out()); assertEquals("nothing was asked of microphone or camera", asks, a.studio.asks.toList() to b.studio.asks.toList())
            assertEquals(wires, a.studio.wires.size to b.studio.wires.size); assertEquals("nothing was agreed anew", deals, a.said.count { it.what in DEALS } + b.said.count { it.what in DEALS })
            assertFalse(a.studio.mic); a.calls.hangUp(); wait("over", 500) { a.call == null && b.call == null }; a.ears.top = 0f; a.ears.took = 0
        }
    }

    @Test fun aHoldEndsThemOnEitherSide() {
        connect(); on(); a.calls.hold(true); assertEquals(Written.Step.OFF, a.step); assertTrue(a.call!!.note, "on hold" in a.call!!.note); wait("they know") { b.call!!.readBy.isEmpty() }
        assertNotNull("none on hold", a.graph.captions.start(a.call!!, Tongues.TAMIL)); a.calls.hold(false); wait("talking") { !b.call!!.waits }; assertEquals("they do not come back by themselves", Written.Step.OFF, a.step)
        on(); b.calls.hold(true); wait("their hold ends them too") { a.step == Written.Step.OFF }; wait("they know") { b.call!!.readBy.isEmpty() }
    }

    @Test fun aThirdPersonEndsThem() {
        connect(); on(); a.call!!.seats += Seat("guest_two", "Player", null); a.graph.captions.look(a.call!!)
        assertEquals(Written.Step.OFF, a.step); assertTrue(a.call!!.note, "between two" in a.call!!.note); assertTrue("between two" in a.graph.captions.start(a.call!!, Tongues.TAMIL)!!)
    }

    @Test fun littleBatteryOrMemoryEndsThem() {
        connect(); on(); a.graph.tired = "the battery is low."; wait("they stop", 500) { a.step == Written.Step.OFF }; assertTrue(a.call!!.note, "battery is low" in a.call!!.note); assertEquals("the call goes on", Stage.ON, a.call!!.stage)
        wait("they know") { b.call!!.readBy.isEmpty() }; a.graph.tired = "this phone has too little memory left."; assertTrue("too little memory" in a.graph.captions.start(a.call!!, Tongues.TAMIL)!!)
    }

    @Test fun afterTheCallNothingIsLeft() {
        connect(); on(); says("a secret word"); val c = a.call!!; val d = b.call!!; a.calls.hangUp()
        assertEquals("", c.captions.text); assertTrue(c.captions.lines.isEmpty()); assertEquals(Written.Step.OFF, c.captions.step); wait("nobody listens") { a.ears.ended == a.ears.begun }
        wait("over there") { d.stage == Stage.OVER }; assertTrue(d.readBy.isEmpty())
        assertTrue("not in the chat", work { a.phone.e.dao.latest(b.phone.id, 50) }.none { "secret" in it.message.body })
        assertTrue("in no file", a.phone.root.walk().filter { it.isFile && it.length() < 20_000_000 }.none { "a secret word" in it.readBytes().toString(Charsets.ISO_8859_1) })
        wait("gone", 500) { a.call == null && b.call == null }; connect(); assertEquals("off in the next call", Written.Step.OFF, a.step)
    }

    @Test fun theySayingTheEndAlsoEndsThem() { connect(); on(); val c = a.call!!; b.calls.hangUp(); wait("over") { c.stage == Stage.OVER }; wait("nobody listens") { a.ears.ended == a.ears.begun }; assertEquals(Written.Step.OFF, c.captions.step) }

    @Test fun withoutTheLanguageTheyAreNotEvenTold() {
        connect(); a.ears.here.clear(); assertNotNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); tick(50); assertTrue(a.words("captions").isEmpty()); assertTrue(b.call!!.readBy.isEmpty())
    }

    @Test fun aLanguageFileThatDoesNotOpenIsSaid() {
        connect(); a.ears.fails = true; assertNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); wait("off again") { a.step == Written.Step.OFF && a.ears.begun == 1 }; assertTrue(a.call!!.note, "does not open" in a.call!!.note); wait("they know") { b.call!!.readBy.isEmpty() }
    }

    /** "Off" is lost because the network goes: when the line stands again, the other phone hears how it is. */
    @Test fun aLostWordIsSaidAgain() {
        connect(); on(); a.loses = { it.what == "captions" }; a.graph.captions.stop(a.call!!); repeat(20) { tick(5) }; assertEquals("their sign stays rather too long than too short", 1, b.call!!.readBy.size)
        a.loses = { false }; wait("then it goes", 500) { b.call!!.readBy.isEmpty() }
        on(); val n = a.words("captions").size; a.studio.wires.last().cut(); wait("the line stands again", 100) { a.words("captions").size > n && a.call!!.seats[0].place == Place.ON }; assertEquals(Written.Step.ON, a.step); assertEquals(1, b.call!!.readBy.size)
    }

    @Test fun twoTouchesAndBothSidesAtOnce() {
        connect(); assertNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); assertNull(a.graph.captions.start(a.call!!, Tongues.TAMIL)); assertNull(b.graph.captions.start(b.call!!, Tongues.ENGLISH))
        wait("both read") { a.step == Written.Step.ON && b.step == Written.Step.ON }; assertEquals("told once", 1, a.words("captions").size); assertTrue(a.call!!.readBy.size == 1 && b.call!!.readBy.size == 1)
        a.graph.captions.stop(a.call!!); wait("one ends") { b.call!!.readBy.isEmpty() }; assertEquals("the other goes on", Written.Step.ON, b.step)
    }

    @Test fun oldWordsGoAfterAWhile() { connect(); on(); says("read long ago"); wait("gone", 500) { a.call!!.captions.text.isEmpty() }; assertEquals(Written.Step.ON, a.step) }

    @Test fun aPhoneThatDoesNotKeepUpStops() {
        connect();
        on(); wait("it reads") { a.ears.begun == 1 }; repeat(4) { speaks(20_000) } // far more at once than anybody takes
        wait("it stops", 100) { a.step == Written.Step.OFF }; assertTrue(a.call!!.note, "does not keep up" in a.call!!.note)
    }

    /** Two seconds and more are lost now and then, each time more than a minute apart: together far more than eight, and the captions stay. */
    @Test fun smallGapsOfALongCallDoNotAddUp() {
        connect(); on(); wait("it reads") { a.ears.begun == 1 }
        repeat(5) { speaks(9_000); val end = android.os.SystemClock.elapsedRealtime() + 62_000; wait("a minute goes by", 500) { android.os.SystemClock.elapsedRealtime() > end } }
        assertEquals("${a.call?.note}", Written.Step.ON, a.step)
    }

    private companion object { val DEALS = setOf("offer", "answer", "restart", "state") }
}
