package app.relay

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Place
import app.relay.calls.Stage
import app.relay.core.CallEnd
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
    private fun pass(what: String, most: Int, ok: () -> Boolean) { repeat(most) { if (ok()) return; tick(20, 1000) }; check(ok()) { "not within $most s: $what; A ${a.call?.stage} ${a.log}, B ${b.call?.stage} ${b.log}" } }

    private fun Side.free() = call.let { it == null || it.stage == Stage.OVER }

    @Before fun setUp() {
        Air.down = false; Air.wires.clear()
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

    private fun Side.rows() = runBlocking { phone.e.dao.callsFlow().first().map { it.call } }
    private fun Side.ring(chat: String, video: Boolean) { graph.scope.launch { calls.ring(chat, video) } }

    @Test fun meetAgainAndAgain() = repeat((System.getenv("MEET_ROUNDS") ?: "0").toInt()) { r ->
        tearDown()
        try { setUp() } catch (x: IllegalStateException) {
            fun Side.tale(o: Side) = "${phone.name} online ${phone.e.online.value} bond ${runBlocking { phone.e.dao.contact(o.phone.id)?.bond }} waiting ${runBlocking { phone.e.dao.outboxFlow().first() }}"
            throw AssertionError("round $r: ${a.tale(b)}\n${b.tale(a)}", x)
        }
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

    @Test fun bothCallAtOnce() {
        a.ring(b.phone.id, false); b.ring(a.phone.id, false)
        wait("one call", 30) { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
        assertEquals(a.call!!.id, b.call!!.id)
    }

    @Test fun busyPhone() {
        val c = Side(work { relay.join("Third", "third_one") })
        try {
            work { befriend(c.phone, b.phone) }
            connect()
            c.ring(b.phone.id, false)
            wait("told") { c.log.contains("ended") }
            assertEquals(Stage.ON, b.call?.stage)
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
}
