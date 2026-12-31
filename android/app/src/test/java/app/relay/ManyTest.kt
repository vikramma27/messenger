package app.relay

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Calls
import app.relay.calls.Live
import app.relay.calls.Passage
import app.relay.calls.Passer
import app.relay.calls.Place
import app.relay.calls.Stage
import app.relay.calls.WeakLine
import app.relay.calls.Wire
import app.relay.calls.inFront
import app.relay.calls.rates
import app.relay.calls.sparse
import app.relay.core.CallSignal
import app.relay.core.Event
import app.relay.core.Ice
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Calls of many: one real phone, and up to forty others that are pretended. They speak the signals of a call as an app does, of today or of
 * version 1.1.0, and [Air] plays the connections. So the numbers of [Calls] are tried without forty engines.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ManyTest {
    private lateinit var relay: Relay
    private lateinit var phone: Phone
    private lateinit var friend: Phone
    private lateinit var graph: BenchGraph
    private lateinit var group: String
    private val studio = FakeStudio()
    private val id = newId()
    /** What comes in is taken one after another, as from the service. */
    private val line = Channel<Event.Call>(Channel.UNLIMITED)
    private val all = LinkedHashMap<String, Member>()
    /** Everything this phone said, and to whom. */
    private val sent = CopyOnWriteArrayList<Pair<String, CallSignal>>()
    private val call get() = graph.calls.now.value

    /** Somebody else in the call. [can]: 0 for an app of version 1.1.0, which sends the seventh person away by itself. */
    private inner class Member(val who: String, val can: Int) {
        val got = CopyOnWriteArrayList<CallSignal>()
        var wire: FakeWire? = null
        var inside = false
        /** What this phone offers never leads to a connection: the two do not reach each other. */
        var apart = false
        /** How many others are in the call as this one sees it, besides the phone under test. */
        var others = 0
        private val leads get() = "$who/1" < "${phone.id}/${phone.e.me.value!!.device}"
        fun say(what: String, sdp: String = "", ice: List<Ice> = emptyList(), people: List<String> = emptyList(), camera: Boolean = false) {
            line.trySend(Event.Call(who, 1, group, CallSignal(id, what, false, sdp, ice, people, camera = camera, can = can), phone.e.now()))
        }
        private fun connect() = FakeWire(object : Wire.Events {
            override fun ice(x: Ice) { say("ice", ice = listOf(x)) }
            override fun up() = Unit
            override fun lost() = Unit
            override fun picture(track: Any?) = Unit
            override fun loud(v: Float) = Unit
        }).also { wire?.close(); wire = it }
        /** Answers the ring, or comes in later. */
        fun come() { inside = true; say("accept") }
        fun go() { inside = false; wire?.close(); wire = null; say("hangup") }
        suspend fun take(x: CallSignal) {
            got += x
            if (!inside) return
            when (x.what) {
                "accept", "here" -> {
                    if (can < 1 && others + 1 >= Calls.OLD_PEOPLE) return say("full")
                    val w = connect()
                    if (leads) say("offer", w.offer(false)) else if (x.what == "accept") say("here")
                }
                "offer" -> if (!apart) { val w = connect(); say("answer", w.answer(x.sdp)) }
                "answer" -> wire?.accept(x.sdp)
                "ice" -> x.ice.forEach { wire?.add(it) }
                "hangup", "full" -> { inside = false; wire?.close(); wire = null }
            }
        }
    }

    private fun <T> work(block: suspend CoroutineScope.() -> T): T {
        val x = CoroutineScope(Dispatchers.IO).async(block = block)
        val end = System.currentTimeMillis() + 60_000
        while (!x.isCompleted) { tick(5); check(System.currentTimeMillis() < end) { "work takes too long" } }
        return x.getCompleted()
    }
    private fun tick(real: Long, moved: Long = real) { Thread.sleep(real); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(moved)) }
    private fun wait(what: String, seconds: Int = 30, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { tick(5); check(System.currentTimeMillis() < end) { "timed out: $what; ${call?.stage}, in the call ${on()}, ${graph.outside.log}, says \"${call?.note}\"" } }
    }
    private fun on() = call?.others?.count { it.place == Place.ON } ?: 0

    @Before fun setUp() {
        Air.down = false; Air.slow = 0; Air.asked = false; Air.wires.clear()
        relay = Relay()
        phone = work { relay.join("Host", "host_one") }
        friend = work { relay.join("Guest", "guest_one") }
        work { befriend(phone, friend) }
        group = work { phone.e.chats.createGroup("Circle", listOf(friend.id)) }
        graph = BenchGraph(ApplicationProvider.getApplicationContext(), phone, studio)
        graph.state.value = Graph.State.Open(phone.e)
        graph.calls.start(phone.e)
        graph.outside.post = { to, x -> to.forEach { sent += it to x; all[it]?.take(x) } }
        graph.scope.launch { for (x in line) graph.calls.take(x) }
    }

    @After fun tearDown() { line.close(); phone.close(); friend.close(); relay.close() }

    /**
     * [n] others, of whom the last [old] have version 1.1.0; the first one rings all of them and this phone. The smaller name makes the offer
     * and speaks for the call in its group: with '~' before the names of the others that is this phone, with '!' it is them.
     */
    private fun rung(n: Int, old: Int = 0, video: Boolean = false, sign: Char = '~') {
        repeat(n) { k -> val who = "$sign%02d".format(k); all[who] = Member(who, if (k >= n - old) 0 else 1) }
        val first = all.values.first(); first.inside = true
        line.trySend(Event.Call(first.who, 1, group, CallSignal(id, "ring", video, people = all.keys.toList() + phone.id, can = first.can), phone.e.now()))
        wait("it rings") { call?.stage == Stage.ASKING }
    }
    /** This phone answers, and so do the first [n] others. */
    private fun together(n: Int, video: Boolean = false) {
        all.values.take(n).drop(1).forEach { it.come() }
        tick(50)
        graph.calls.answer(video)
        wait("$n others are in the call") { on() == n }
    }

    /** A connection never says how it is, because its answer was lost while it closed: the clock of the call goes on, and with it everything it does for the others. */
    @Test fun aLineThatNeverAnswersHoldsNothingUp() {
        rung(4); together(4)
        fun wire(k: Int) = call!!.seats[k].wire as FakeWire
        wire(0).silent = true
        repeat(10) { tick(10, 500) }
        for (k in 1..3) wire(k).weak = true
        repeat(60) { tick(10, 500) }
        assertTrue("the others are still asked: ${call!!.seats.map { it.weak }}", (1..3).all { call!!.seats[it].weak }); assertFalse(call!!.seats[0].weak)
        Air.down = true; wire(1).cut(); val tries = wire(1).restarts
        repeat(30) { tick(10, 500) }
        assertTrue("a lost line is still mended: ${wire(1).restarts} after $tries", wire(1).restarts > tries + 1)
        assertEquals("nobody else is lost", listOf(Place.ON, Place.LOST, Place.ON, Place.ON), call!!.seats.map { it.place })
        wire(0).weak = true; wire(0).silent = false
        repeat(60) { tick(10, 500) }
        assertTrue("it is asked again later", call!!.seats[0].weak)
    }

    /**
     * WebRTC tells everything from threads of its own, and every question to a connection waits for them. So nothing it tells may wait for the
     * phone there, or ask a connection from there: two such threads could wait for each other for ever. Here the phone is busy meanwhile.
     */
    @Test fun whatWebRtcTellsIsOnlyHandedOver() {
        rung(4); together(4)
        val wires = call!!.seats.map { it.wire as FakeWire }
        fun told(what: (FakeWire) -> Unit) {
            val done = java.util.concurrent.CountDownLatch(wires.size)
            wires.forEachIndexed { k, w -> Thread({ what(w); done.countDown() }, "webrtc $k").start() }
            assertTrue("one of them waits for the phone", done.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals("asked from there", emptyList<String>(), wires.flatMap { it.by }.filter { it.startsWith("webrtc") })
        }
        told { it.tells() }
        wait("it arrived all the same") { wires.all { w -> call!!.seats.any { it.wire === w && it.place == Place.ON && it.picture == "another picture" } } }
        told { it.cut() }
        wait("all are lost, and come back") { wires.all { it.restarts > 0 } && on() == 4 }
        assertEquals("nor afterwards", emptyList<String>(), wires.flatMap { it.by }.filter { it.startsWith("webrtc") })
    }

    @Test fun thirtyTwoPeopleTalk() {
        rung(31); together(31)
        assertEquals("one connection for each", 31, studio.wires.count { !it.closed })
        assertEquals("nobody was sent away", 0, all.values.sumOf { m -> m.got.count { it.what == "full" } })
        assertTrue("every signal says what this app can do", all.values.all { m -> m.got.all { it.can == Calls.CAN } })
        assertTrue("silent ones send almost nothing, so all connections know that they are many", studio.many)
        assertEquals(31 to false, studio.wires.last { !it.closed }.shared)
        assertFalse("the camera stays off with so many", studio.camera)
    }

    @Test fun thirtyTwoPeopleTalkAlsoWhenTheOthersBegin() {
        rung(31, sign = '!'); together(31)
        assertEquals(31, studio.wires.count { !it.closed })
        assertTrue("they made the offers", sent.none { it.second.what == "offer" } && sent.count { it.second.what == "answer" } >= 31)
    }

    /** One more does not get in, hears why, and nobody notices anything. */
    @Test fun theThirtyThirdHearsThatItIsFull() {
        rung(32); together(31)
        val late = all.values.last()
        late.come()
        wait("they are told") { late.got.any { it.what == "full" } }
        tick(100)
        assertEquals(31, on()); assertEquals(Stage.ON, call?.stage)
        all.values.first { it.inside && it !== late }.go()
        wait("one left") { on() == 30 }
        late.come()
        wait("now there is room") { on() == 31 }
    }

    /** An app of version 1.1.0 is in the call: it stays at six people, as that app has it. */
    @Test fun withAnOlderAppItStaysAtSix() {
        rung(9, old = 1)
        val old = all.values.last()
        all.values.drop(1).take(3).forEach { it.come() }; old.come()
        tick(50)
        graph.calls.answer(false)
        wait("four of today and one older") { on() == 5 }
        assertTrue(call!!.old); assertEquals(6, call!!.most)
        val late = all.values.first { !it.inside }
        late.come()
        wait("the seventh is told") { late.got.any { it.what == "full" } }
        tick(100)
        assertEquals(5, on()); assertEquals(Stage.ON, call?.stage)
        old.go()
        wait("without the older app") { on() == 4 }
        late.come()
        wait("there is room again") { on() == 5 }
        assertEquals(32, call!!.most)
    }

    /** An app of version 1.1.0 answers when the call is larger than it can hold: it is sent away, and it cannot send anybody of the others away. */
    @Test fun anOlderAppCannotBreakALargeCall() {
        rung(12, old = 1); together(11)
        val old = all.values.last(); old.others = 11
        old.come()
        wait("it is told") { old.got.any { it.what == "full" } }
        old.say("full")
        tick(200)
        assertEquals("all others are still there", 11, on()); assertEquals(Stage.ON, call?.stage)
        assertFalse(call!!.old)
    }

    /** This phone is the one too many: it says so, and tells whoever began to connect. */
    @Test fun whoComesTooLateHearsIt() {
        rung(3); all.values.forEach { it.inside = false }
        graph.calls.answer(false)
        all.values.first().say("full")
        wait("it is over") { graph.outside.notes.any { it == "The call is full" } }
        wait("whoever was connecting hears it") { all.values.first().got.any { it.what == "hangup" } }
    }

    @Test fun eightPeopleSeeEachOther() {
        rung(7, video = true); together(7, video = true)
        wait("this phone films") { studio.camera && call!!.camera }
        assertFalse(call!!.crowded)
        assertTrue("its picture goes to all", studio.wires.filter { !it.closed }.let { w -> w.size == 7 && w.all { it.step == WeakLine.FULL } })
    }

    /** The ninth person comes: the cameras wait, the voices go on; when somebody leaves the pictures come back by themselves. */
    @Test fun withTheNinthPersonThePicturesWait() {
        graph.calls.watched = true
        rung(9, video = true); together(7, video = true)
        assertFalse("nine were rung, so the camera does not start by itself", studio.camera)
        graph.calls.camera(true)
        wait("it films for seven") { studio.camera }
        val ninth = all.values.first { !it.inside }
        ninth.come()
        wait("the camera waits") { on() == 8 && !studio.camera }
        assertEquals("Video works with up to 8 people. It comes back when there are fewer.", call!!.note)
        assertTrue("the voices go on", studio.mic && call!!.stage == Stage.ON)
        ninth.go()
        wait("it films again") { on() == 7 && studio.camera }
        assertEquals("", call!!.note)
    }

    /** With an older app in the call there are pictures of up to four people, as before. */
    @Test fun withAnOlderAppPicturesStayAtFour() {
        graph.calls.watched = true
        rung(4, old = 1, video = true); together(3, video = true)
        wait("four people of today") { studio.camera }
        all.values.last().come()
        wait("the older one is the fifth") { on() == 4 && !studio.camera }
        assertEquals("Video works with up to 4 people, because somebody here has an older version of the app.", call!!.note)
        all.values.last().go()
        wait("it films again") { studio.camera }
    }

    /** A call in the group is offered to who is not in it only while there is room, and an older app's word means six. */
    @Test fun aCallThatGoesOnSaysHowManyItHolds() {
        fun live(n: Int, can: Int) = Live("x", "g", "Circle", null, List(n) { "p$it" }, false, 0, 1, can)
        assertFalse(live(31, 1).full); assertTrue(live(32, 1).full)
        assertFalse(live(5, 0).full); assertTrue(live(6, 0).full)
        rung(5, old = 1); together(5)
        fun told(people: Int, can: Int) = sent.any { (to, x) -> to == friend.id && x.what == "live" && x.people.size == people && x.can == can }
        wait("who is not in it hears that it holds six") { told(6, 0) }
        all.values.last().go()
        wait("and thirty-two once the older app has left") { told(5, Calls.CAN) }
    }

    /** Whoever does not show this phone's picture gets none, without a word on the page; shown again it goes on, no larger than it is shown. */
    @Test fun aPictureThatIsNotSeenIsNotSent() {
        rung(3, video = true); together(3, video = true)
        wait("it films") { studio.camera }
        val one = all.values.first(); val wire = studio.wires.first { !it.closed && it.peer === one.wire }
        one.say("seen", "0")
        wait("it rests for them") { wire.step == WeakLine.REST }
        assertTrue("and goes on for the others", studio.wires.filter { !it.closed && it !== wire }.all { it.step == WeakLine.FULL })
        assertEquals("nobody needs to know", "", call!!.note); assertFalse(call!!.seats.any { it.unsent })
        one.say("seen", "360")
        wait("it goes on") { wire.step == WeakLine.FULL }
        assertEquals(360, wire.fitted)
        // the table asks for small pictures, the page for large ones: the smaller size counts
        one.say("small", "240"); wait("small") { wire.fitted == 240 }
        one.say("small", ""); wait("as the page says") { wire.fitted == 360 }
    }

    /** This phone asks each of the others for what it shows of them, and for nothing after a while when it shows nothing; an older app is left alone. */
    @Test fun onlyWhatIsShownIsAskedFor() {
        graph.calls.watched = true
        rung(4, old = 1, video = true); together(4, video = false)
        all.values.forEach { it.say("state", camera = true) }
        wait("they film") { call!!.seats.all { it.camera && it.picture != null } }
        fun asked(k: Int) = all.values.toList()[k].got.filter { it.what == "seen" }.map { it.sdp }
        fun track(k: Int) = call!!.seats.first { it.who == all.keys.toList()[k] }.picture
        graph.calls.shows("part 0", track(0), 500); graph.calls.shows("part 3", track(3), 500)
        wait("the first is asked for its size") { asked(0) == listOf("600") }
        assertEquals("a short look away changes nothing", emptyList<String>(), asked(1))
        var n = 0; while (asked(1).isEmpty() || asked(2).isEmpty()) { tick(20, 500); check(++n < 40) { "never told: ${asked(1)} ${asked(2)}" } }
        assertEquals(listOf("0"), asked(1)); assertEquals(listOf("0"), asked(2)); assertEquals(listOf("600"), asked(0))
        assertEquals("an older app knows nothing of it", emptyList<String>(), asked(3))
        graph.calls.shows("part 1", track(1), 100)
        wait("seen again, at once") { asked(1) == listOf("0", "120") }
        graph.calls.shows("part 0", null, 0); graph.calls.shows("large", track(0), 1_100)
        wait("another part shows it larger") { asked(0) == listOf("600", "1200") }
    }

    /** Of many names a few stand on the page. Nobody moves until somebody else speaks, who takes the place of the one who has been silent longest. */
    @Test fun whoSpeaksStandsInFront() {
        val all = List(9) { "p$it" }; val spoke = mapOf("p0" to 50L, "p1" to 10L, "p2" to 90L)
        fun next(front: List<String>, vararg speak: String, who: List<String> = all) = inFront(front, who, speak.toList(), 3) { spoke[it] ?: 0L }
        assertEquals(listOf("p0", "p1", "p2"), next(emptyList()))
        assertEquals(listOf("p0", "p7", "p2"), next(listOf("p0", "p1", "p2"), "p7"))
        assertEquals("they stand there already", listOf("p0", "p1", "p2"), next(listOf("p0", "p1", "p2"), "p2", "p0"))
        assertEquals("all three speak, a fourth waits", listOf("p0", "p1", "p2"), next(listOf("p0", "p1", "p2"), "p0", "p1", "p2", "p5"))
        assertEquals("one left", listOf("p0", "p2", "p3"), next(listOf("p0", "p1", "p2"), who = all - "p1"))
        assertEquals(listOf("p8", "p0", "p1"), next(emptyList(), "p8"))
    }

    /** The part that passes on, as the call speaks to it: what it was told, and what it says. */
    private inner class Between : Passage {
        val told = CopyOnWriteArrayList<String>()
        lateinit var host: Passage.Host
        override val helping = MutableStateFlow<Set<Pair<String, String>>>(emptySet())
        override val carried = MutableStateFlow<Map<String, String>>(emptyMap())
        override fun seek(who: String) { told += "seek $who" }
        override fun drop(who: String) { told += "drop $who" }
        override fun arrived(from: String, packet: ByteBuffer) { told += "arrived $from ${packet.remaining()}" }
        override fun changed(who: String) { told += "changed $who" }
        /** What happens while the goodbyes are said. */
        var closing: () -> Unit = {}
        override fun close() { closing(); told += "close" }
        init { graph.outside.passage = { host = it; this } }
    }
    private fun until(what: String, ok: () -> Boolean) { var n = 0; while (!ok()) { tick(20, 500); check(++n < 80) { "never: $what" } } }

    /** Two that do not reach each other are looked for through the others. While somebody passes on the page says who; reached straight again, that phone is let go. */
    @Test fun whoIsNotReachedIsReachedThroughSomebodyElse() {
        val by = Between(); graph.calls.watched = true
        rung(3); val (near, _, far) = all.values.toList(); far.apart = true
        all.values.drop(1).forEach { it.come() }; tick(50)
        graph.calls.answer(false)
        wait("two of three are reached") { on() == 2 }
        assertTrue("not at once: ${by.told}", by.told.none { it.startsWith("seek") })
        until("looked for") { "seek ${far.who}" in by.told }
        assertTrue("only who is missing", by.told.filter { it.startsWith("seek") }.all { it == "seek ${far.who}" })
        assertTrue(by.host.reaches(near.who)); assertFalse(by.host.reaches(far.who)); assertFalse(by.host.reaches("nobody"))
        assertTrue(by.host.send(near.who, ByteBuffer.wrap(ByteArray(40)))); assertFalse(by.host.send(far.who, ByteBuffer.wrap(ByteArray(40))))
        val line = studio.wires.first { !it.closed && it.peer === near.wire }
        assertEquals(listOf(40), line.aside); line.gets(ByteArray(7)); assertTrue("arrived ${near.who} 7" in by.told)
        // somebody passes on: WebRTC is given the port, and the two find each other there
        val wire = studio.wires.first { !it.closed && it.peer == null }; val port = InetSocketAddress(InetAddress.getLoopbackAddress(), 4_000)
        by.host.way(far.who, port); by.carried.value = mapOf(far.who to near.who); wire.passed = true
        wait("it has the port") { wire.way == port }
        far.apart = false; val offer = far.got.last { it.what == "offer" }; val routes = far.got.filter { it.what == "ice" }; work { far.take(offer); routes.forEach { far.take(it) } }
        wait("all three") { on() == 3 }
        val seat = call!!.seats.first { it.who == far.who }
        until("the page knows it") { seat.through.isNotEmpty() && !by.host.reaches(far.who) }
        assertFalse("nothing is passed on twice", by.host.reaches(far.who))
        // a better way was found
        wire.passed = false
        until("let go") { "drop ${far.who}" in by.told }
        assertTrue("reached straight now", by.host.reaches(far.who))
        graph.calls.hangUp(); until("closed") { "close" in by.told }
    }

    /** Three others, of whom the last is only reached through the first. [known]: what WebRTC says about that way. */
    private fun through(by: Between, known: Boolean?): Pair<Member, Member> {
        graph.calls.watched = true
        rung(3); val (near, _, far) = all.values.toList(); far.apart = true
        all.values.drop(1).forEach { it.come() }; tick(50)
        graph.calls.answer(false)
        until("looked for") { "seek ${far.who}" in by.told }
        val wire = studio.wires.first { !it.closed && it.peer == null }
        wire.passed = known; by.carried.value = mapOf(far.who to near.who)
        by.host.way(far.who, InetSocketAddress(InetAddress.getLoopbackAddress(), 4_000))
        wait("it has the port") { wire.way != null }
        far.apart = false; val offer = far.got.last { it.what == "offer" }; val routes = far.got.filter { it.what == "ice" }; work { far.take(offer); routes.forEach { far.take(it) } }
        wait("all three") { on() == 3 }
        return near to far
    }
    private fun lineTo(m: Member) = studio.wires.first { !it.closed && it.peer === m.wire }

    /** WebRTC does not always say at once which way it took. Until it does, nobody is let go: it could be the only way there is. */
    @Test fun aWayThatIsNotKnownYetCutsNothing() {
        val by = Between(); val (_, far) = through(by, null); val wire = lineTo(far)
        repeat(40) { tick(20, 500) }
        assertTrue("let go though nobody knows: ${by.told}", "drop ${far.who}" !in by.told)
        wire.passed = true; repeat(8) { tick(20, 500) }
        wire.passed = null; repeat(40) { tick(20, 500) }
        assertTrue("let go though it was passed on a moment ago: ${by.told}", "drop ${far.who}" !in by.told)
        wire.passed = false; until("let go") { "drop ${far.who}" in by.told }
        assertEquals(3, on())
    }

    /** And until then nothing goes over that line for others: it would be passed on twice. */
    @Test fun overAWayThatIsNotKnownYetNothingIsPassedOn() {
        val by = Between(); val (_, far) = through(by, null); val wire = lineTo(far)
        assertFalse("just connected", by.host.reaches(far.who))
        repeat(10) { tick(20, 500) }; assertFalse("a while later", by.host.reaches(far.who))
        wire.passed = false; until("it is a straight one") { by.host.reaches(far.who) }
    }

    /** Whoever is reached through somebody else gets a picture that fits through there, beside the voice; everybody else keeps theirs, and so do they afterwards. */
    @Test fun thePictureFitsThroughThePhoneBetween() {
        val by = Between(); val (near, far) = through(by, true)
        until("a picture that fits") { rates(lineTo(far).shared!!.first, false).video + 60_000 <= Passer.RATE * 8 }
        assertEquals("the others lose nothing", 3, lineTo(near).shared!!.first)
        by.carried.value = emptyMap()
        until("as before") { lineTo(far).shared!!.first == 3 }
    }

    /** Whoever hangs up tells the phone between them first, over lines that are still there; the microphone is off from the first moment. */
    @Test fun theGoodbyesAreSaidBeforeTheLinesClose() {
        val by = Between(); val (near, _) = through(by, true); val line = lineTo(near); val lines = studio.wires.filter { !it.closed }
        val said = AtomicBoolean(); val open = AtomicBoolean()
        by.closing = { Thread.sleep(150); said.set(by.host.send(near.who, ByteBuffer.wrap(ByteArray(9)))); open.set(lines.none { it.closed }) }
        val c = call!!
        graph.calls.hangUp(); wait("it is over") { c.stage == Stage.OVER }
        assertFalse("nobody hears this phone any more", studio.mic)
        until("closed") { "close" in by.told && lines.all { it.closed } && studio.closed }
        assertTrue("the goodbye had no line", said.get() && 9 in line.aside); assertTrue("a line was closed before", open.get())
    }

    /** Only a phone that loses nothing by it passes on: no mobile data, enough battery, and not one that hides its address behind the relay. */
    @Test fun onlyAPhoneThatLosesNothingPassesOn() {
        phone.e.media.metered = { false }
        val by = Between(); graph.calls.watched = true
        rung(3); together(3)
        until("it helps") { by.host.willing() }
        by.helping.value = setOf("a" to "b"); wait("the page says it") { call!!.helps == 1 }
        phone.e.media.metered = { true }; until("not on mobile data") { !by.host.willing() }
        phone.e.media.metered = { false }; until("again") { by.host.willing() }
        graph.outside.strong = false; until("not with a low battery") { !by.host.willing() }
        graph.outside.strong = true; until("again") { by.host.willing() }
        work { phone.e.save { it.copy(relayCalls = true) } }; until("not over the relay") { !by.host.willing() }
        assertTrue("everybody was reached, nobody is looked for", by.told.none { it.startsWith("seek") })
    }

    /** A call of two never opens it. */
    @Test fun twoPeopleNeedNobodyBetween() {
        val by = Between(); val one = Member(friend.id, 1); all[one.who] = one; one.inside = true; graph.calls.watched = true
        line.trySend(Event.Call(one.who, 1, one.who, CallSignal(id, "ring", people = listOf(phone.id), can = 1), phone.e.now()))
        wait("it rings") { call?.stage == Stage.ASKING }
        graph.calls.answer(false); wait("both talk") { on() == 1 }
        repeat(30) { tick(5, 500) }
        val c = call!!; graph.calls.hangUp(); wait("it is over") { c.stage == Stage.OVER }
        assertTrue("its line closes at once", studio.wires.all { it.closed })
        assertEquals(emptyList<String>(), by.told)
    }

    /** A phone that does not keep up asks for smaller pictures, then for fewer: whoever speaks is among them. When it keeps up again it asks for all. */
    @Test fun aPhoneThatDoesNotKeepUpAsksForLess() {
        graph.calls.watched = true
        rung(7, video = true); together(7)
        all.values.forEach { it.say("state", camera = true) }
        wait("they film") { call!!.seats.all { it.camera && it.picture != null } }
        val seats = call!!.seats.toList()
        fun asked() = all.values.map { m -> m.got.lastOrNull { it.what == "seen" }?.sdp }
        fun poor(n: Int) = studio.wires.filter { !it.closed }.forEachIndexed { k, w -> w.poor = k < n }
        /** The page draws whoever is shown. */
        fun pass(n: Int, ok: () -> Boolean = { false }): Boolean { repeat(n) { seats.forEach { s -> graph.calls.shows(s.who, if (s.shown) s.picture else null, 960) }; if (ok()) return true; tick(10, 500) }; return ok() }
        assertTrue("all as large as they are shown: ${asked()}", pass(40) { asked().all { it == "960" } })
        poor(1); pass(60); assertEquals("one that stutters is the doing of its sender", List(7) { "960" }, asked())
        poor(7)
        assertTrue("half: ${asked()}", pass(60) { asked().all { it == "480" } })
        assertTrue("a quarter: ${asked()}", pass(60) { asked().all { it == "240" } })
        assertEquals("smaller pictures need no words", "", call!!.note)
        assertTrue("four of them: ${asked()}", pass(60) { asked().count { it == "240" } == 4 && asked().count { it == "0" } == 3 })
        assertEquals("This phone shows 4 pictures at a time, so that the voices stay clear.", call!!.note); assertEquals(4, seats.count { it.shown })
        // whoever begins to speak is seen
        val quiet = seats.first { !it.shown }; val k = seats.indexOf(quiet)
        assertTrue("whoever speaks is seen: ${asked()}", pass(60) { quiet.voice.add(0.7f); quiet.shown && asked()[k] == "240" }); assertEquals(4, seats.count { it.shown })
        assertTrue("the voices of all go on", studio.mic && on() == 7)
        // it keeps up again
        poor(0)
        assertTrue("all again: ${asked()}", pass(300) { asked().all { it == "960" } }); assertEquals("", call!!.note); assertTrue(seats.all { it.shown })
        graph.outside.hot = true
        assertTrue("a hot phone asks for less: ${asked()}", pass(60) { asked().all { it == "480" } })
    }

    /** Whoever is silent sends almost nothing; nothing else of what the other phone says is changed, and an app that says it already is left alone. */
    @Test fun theSilentAreAskedToSendNothing() {
        val sdp = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111 63\r\na=rtpmap:111 opus/48000/2\r\na=rtcp-fb:111 transport-cc\r\na=fmtp:111 minptime=10;useinbandfec=1\r\na=rtpmap:63 red/48000/2\r\na=fmtp:63 111/111\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=rtpmap:96 VP8/90000\r\n"
        val out = sparse(sdp)
        assertEquals(sdp.replace("useinbandfec=1", "useinbandfec=1;usedtx=1"), out)
        assertEquals(out, sparse(out))
        assertEquals("no voice in it", "v=0\r\n", sparse("v=0\r\n"))
    }
}
