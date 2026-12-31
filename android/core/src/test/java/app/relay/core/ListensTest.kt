package app.relay.core

import java.io.File
import java.nio.channels.SeekableByteChannel
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

/** A player without a loudspeaker: it runs by the clock of the computer, [pace] times as fast, and needs [slow] ms to begin or to jump. */
class PlayedVoice(private val pace: Double = 1.0, private val slow: Long = 60, private val broken: Boolean = false) : ListenVoice {
    private var from = 0.0; private var since = 0L; private var x = 1f; var plays = false; var gone = false; var jumps = 0; val speeds = ArrayList<Float>(); var bytes = 0L; var over = false
    private fun t() = System.nanoTime() / 1e6
    override fun open(source: () -> SeekableByteChannel) { source().use { bytes = it.size() } }
    override val ready get() = !broken
    override val failed get() = broken
    override val ended get() = over
    private fun exact() = if (plays) from + maxOf(0.0, t() - since) * x * pace else from
    override val at get() = exact().toLong()
    override fun start() { if (!plays) { plays = true; since = t().toLong() + slow } }
    override fun pause() { from = exact(); plays = false }
    override fun seek(to: Long) { jumps++; from = to.toDouble(); since = t().toLong() + slow }
    override fun speed(x: Float) { from = exact(); since = maxOf(since, t().toLong()); this.x = x; speeds += x }
    override fun release() { gone = true; plays = false }
}

/** Two people in one room: the invitation, who may do what, which press counts, the common clock, and how far the two sounds are apart. */
@RunWith(RobolectricTestRunner::class)
class ListensTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun pair(wired: Boolean = false): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest", wired); befriend(a, b); return a to b }
    private suspend fun Phone.room(x: Phone) = e.listens.of(x.id)
    private suspend fun Phone.song(x: Phone, millis: Long = 180_000, kind: Int = FileKind.AUDIO): String {
        val f = e.media.prepare(kind, "audio/mpeg", "Evening.mp3", 0, 0, millis) { it.write(ByteArray(20_000) { i -> (i % 91).toByte() }) }
        return e.chats.send(x.id, "", listOf(f)).also { g -> until("the file is there") { x.e.tx { files(g) }.singleOrNull()?.state == FileState.READY } }
    }
    private suspend fun both(a: Phone, b: Phone, g: String) {
        a.e.listens.start(b.id, g); until("invited") { b.room(a).open(b.e.now()) }; b.e.listens.join(a.id)
        until("both inside") { a.room(b).partner != 0 && b.room(a).partner != 0 }
    }
    private suspend fun same(a: Phone, b: Phone) = until("the same on both", why = { "${a.room(b)}\n${b.room(a)}" }) { a.room(b).state == b.room(a).state }

    @Test fun anInvitationPlaysNothingUntilItIsTaken() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); until("invited") { b.room(a).open(b.e.now()) }
        assertFalse("not inside by itself", b.room(a).inside); assertEquals(g, b.room(a).tracks.single().guid); assertEquals(180_000L, b.room(a).tracks.single().millis)
        a.e.listens.play(b.id); until("their press is known") { b.room(a).state.playing }; assertFalse(b.room(a).inside)
        val was = b.room(a); b.e.listens.pause(a.id); assertEquals("who is outside presses nothing", was, b.room(a))
        b.e.listens.join(a.id); until("both inside") { a.room(b).partner != 0 && b.room(a).partner != 0 }; same(a, b); assertTrue("it went on meanwhile", b.room(a).state.playing)
        assertEquals("no message stands for it", 0, b.e.dao.latest(a.id, 99).count { it.message.kind == MessageKind.NEWER })
    }
    @Test fun eitherMayPressAndTheLaterPressCounts() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); same(a, b)
        b.e.listens.play(a.id); same(a, b); assertTrue(a.room(b).state.playing); a.e.listens.seek(b.id, 60_000); same(a, b); assertEquals(60_000L, b.room(a).state.place)
        repeat(5) { i -> // both at once
            val x = launch(Dispatchers.IO) { a.e.listens.seek(b.id, 10_000L + i) }; val y = launch(Dispatchers.IO) { b.e.listens.seek(a.id, 90_000L + i) }; x.join(); y.join(); same(a, b)
        }
        b.e.listens.pause(a.id); same(a, b); assertFalse(a.room(b).state.playing)
    }
    @Test fun inTheSameMillisecondTheNameDecides() {
        val x = ListenState("t#0", at = 7, by = "a/1"); val y = ListenState("t#0", place = 5, at = 7, by = "b/1")
        assertTrue(y.beats(x)); assertFalse(x.beats(y)); assertFalse(x.beats(x)); assertTrue(x.copy(at = 8).beats(y))
    }
    @Test fun twoRoomsOpenedAtOnceBecomeOne() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); val h = b.song(a)
        val x = launch(Dispatchers.IO) { a.e.listens.start(b.id, g) }; val y = launch(Dispatchers.IO) { b.e.listens.start(a.id, h) }; x.join(); y.join()
        until("one room", why = { "${a.room(b)}\n${b.room(a)}" }) { a.room(b).room == b.room(a).room }; assertEquals("one opened it, one is invited", 1, listOf(a.room(b), b.room(a)).count { it.inside })
    }
    @Test fun oneTrackFollowsTheOtherAndTheListIsTheSame() = runBlocking {
        val (a, b) = pair(); val g = a.song(b, 5_000); val h = b.song(a, 9_000); both(a, b, g); b.e.listens.start(a.id, h); until("both have two") { a.room(b).tracks.size == 2 && b.room(a).tracks.size == 2 }; assertEquals(a.room(b).tracks, b.room(a).tracks)
        val t = a.room(b).tracks; val q = a.room(b).queue; val first = t[0]; val s = ListenState(first.key, true, 0, 1_000, 1, "x")
        assertEquals(first.key, ListenQueue.settled(s, q, 1_000 + first.millis - 1).track); val n = ListenQueue.settled(s, q, 1_000 + first.millis); assertEquals(t[1].key, n.track); assertEquals(1_000 + first.millis + Listens.BREATH, n.since); assertEquals(0L, n.placeAt(n.since - 5))
        val end = ListenQueue.settled(s, q, 1_000_000); assertFalse("the last one ends in rest", end.playing); assertEquals(t[1].millis, end.place)
        a.e.listens.play(b.id); a.e.listens.next(b.id); same(a, b); assertEquals(t.getOrNull(1)?.key ?: "", b.room(a).state.track)
        b.e.listens.go(a.id, first.key); same(a, b); assertEquals(first.key, a.room(b).state.track); b.e.listens.go(a.id, "nothing#0"); assertEquals(first.key, b.room(a).state.track)
    }
    @Test fun whoLeavesCanComeBackAndTheLastOneClosesIt() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); a.e.listens.play(b.id); same(a, b)
        b.e.listens.leave(a.id); until("seen") { a.room(b).partner == 0 }; assertTrue("it goes on for the other", a.room(b).let { it.inside && it.state.playing })
        b.e.listens.join(a.id); until("back") { a.room(b).partner != 0 && b.room(a).partner != 0 }; same(a, b); assertTrue(b.room(a).state.playing)
        a.e.listens.leave(b.id); until("alone") { b.room(a).partner == 0 }; b.e.listens.leave(a.id); assertTrue(b.room(a).over); until("closed there, too") { a.room(b).over }
        assertTrue("a closed room is not entered", runCatching { a.e.listens.join(b.id) }.isFailure)
    }
    @Test fun aRefusalIsToldAndAskedOnceMore() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); until("invited") { b.room(a).open(b.e.now()) }; b.e.listens.refuse(a.id); assertTrue(b.room(a).over); until("told") { a.room(b).refused }
        a.e.listens.play(b.id); a.e.chats.send(b.id, "Mark"); until("read") { b.text(a.id).any { it.body == "Mark" } }; assertTrue("a press is no new invitation", b.room(a).over)
        a.e.listens.invite(b.id); until("invited again") { b.room(a).open(b.e.now()) }; assertFalse(a.room(b).refused)
    }
    @Test fun aPressRightAfterJoiningCounts() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); until("invited") { b.room(a).open(b.e.now()) }; b.e.listens.join(a.id); b.e.listens.play(a.id)
        until("both inside") { a.room(b).partner != 0 && b.room(a).partner != 0 }; a.e.chats.send(b.id, "Mark"); until("read") { b.text(a.id).any { it.body == "Mark" } }; same(a, b); assertTrue("it plays on both", a.room(b).state.playing)
    }
    @Test fun addingMusicKeepsThePlaceOfARestingRoom() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); val h = a.song(b); both(a, b, g); a.e.listens.seek(b.id, 50_000); a.e.listens.start(b.id, h, turn = false); until("two, there as well") { b.room(a).tracks.size == 2 }; same(a, b)
        assertEquals("$g#0", b.room(a).state.track); assertEquals(50_000L, b.room(a).state.place)
    }
    @Test fun anInvitationTakenBackIsGone() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); until("invited") { b.room(a).open(b.e.now()) }; a.e.listens.leave(b.id); until("gone") { b.room(a).over }
    }
    @Test fun anInvitationWaitsForWhoIsOffline() = runBlocking {
        val (a, b) = pair(true); val g = a.song(b); b.offline(); a.e.listens.start(b.id, g); a.e.listens.play(b.id); a.e.listens.pause(b.id); a.e.listens.seek(b.id, 42_000)
        b.back(); until("all of it") { b.room(a).state.place == 42_000L }; assertFalse(b.room(a).state.playing)
        b.e.listens.join(a.id); until("both") { a.room(b).partner != 0 }; b.offline(); a.e.listens.play(b.id); delay(300) /* more than two phones err about the service's clock */; b.e.listens.seek(a.id, 7_000); b.back(); same(a, b); assertEquals("what was pressed last, also without a network", 7_000L, a.room(b).state.place)
    }
    @Test fun afterThreeHoursWithoutAPressItCloses() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); assertFalse(a.e.listens.expire(b.id)); assertTrue(a.room(b).open(a.e.now() + Listens.IDLE - 60_000)); assertFalse(a.room(b).open(a.e.now() + Listens.IDLE + 60_000))
        for ((x, y) in listOf(a to b, b to a)) x.e.tx { put(Kv(Listens.KEY + y.id, json.encodeToString(ListenBook.serializer(), kv(Listens.KEY + y.id)!!.let { json.decodeFromString(ListenBook.serializer(), it.decodeToString()) }.copy(pressed = x.e.now() - Listens.IDLE)).encodeToByteArray())) }
        assertTrue(a.e.listens.expire(b.id)); assertTrue(b.e.listens.expire(a.id)); assertTrue(a.room(b).over && b.room(a).over)
    }
    @Test fun anEndedAppIsOutOfTheRoomAndCanComeBack() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); a.e.listens.play(b.id); same(a, b)
        b.down(); b.up(); b.online(); b.e.listens.restart(); assertFalse("nothing plays by itself", b.room(a).inside); until("told") { a.room(b).partner == 0 }
        b.e.listens.join(a.id); until("back") { a.room(b).partner != 0 && b.room(a).partner != 0 }
    }
    @Test fun anOlderAppIsNoticed() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); val i = a.room(b).invite; until("their answer") { a.room(b).knows }
        // What an older app makes of it: a line that a newer app is needed, and a confirmation; never "here".
        val old = Packet(i, a.e.now(), ListenSign("open", "r", 1), shows = true).toBytes().toString(Charsets.ISO_8859_1).replace("\"t\":\"listen\"", "\"t\":\"of a later version\"").toByteArray(Charsets.ISO_8859_1)
        assertEquals("an older app says something", Newer, packetOf(old)?.body)
        a.e.tx { put(Kv(Listens.KEY + b.id, json.encodeToString(ListenBook.serializer(), json.decodeFromString(ListenBook.serializer(), kv(Listens.KEY + b.id)!!.decodeToString()).copy(knows = false)).encodeToByteArray())) }
        b.e.tx { with(b.e.chats) { say(chat(a.id)!!, Receipts(false, listOf(i))) } }; until("noticed") { a.room(b).old }; assertFalse(a.room(b).open(a.e.now())); assertFalse(a.room(b).inside)
    }
    @Test fun aNewAppIsNeverTakenForAnOldOne() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); until("answered") { a.room(b).knows }; assertFalse(a.room(b).old); b.e.listens.join(a.id); until("in") { a.room(b).partner != 0 }; assertFalse(a.room(b).old)
    }
    @Test fun strangeSignsChangeNothing() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); same(a, b); val was = a.room(b)
        b.e.tx { with(b.e.chats) { val c = chat(a.id)!!
            say(c, ListenSign("state", was.room, b.e.now() + Engine.DAY, state = ListenState(was.state.track, true, 1, 1, b.e.now() + Engine.DAY, "z")))
            say(c, ListenSign("state", was.room, b.e.now(), state = ListenState("not in the list#0", true, 1, 1, b.e.now() + 50, "z")))
            say(c, ListenSign("state", "another room", b.e.now(), state = was.state.copy(playing = true, at = b.e.now() + 50)))
            say(c, ListenSign("state", was.room, b.e.now(), tracks = listOf(ListenTrack("../x"), ListenTrack("abc", -1)), state = null)); say(c, ListenSign("dance", was.room)) } }
        b.e.chats.send(a.id, "Mark"); until("read") { a.text(b.id).any { it.body == "Mark" } }; assertEquals(was.state, a.room(b).state); assertEquals(was.tracks, a.room(b).tracks)
        assertTrue("no picture", runCatching { a.e.listens.start(b.id, a.song(b, kind = FileKind.FILE)) }.isFailure)
        b.e.chats.block(a.id, true); assertTrue("nothing with somebody blocked", runCatching { b.e.listens.start(a.id, g) }.isFailure)
        a.e.chats.clear(b.id, true); assertEquals("the chat took it along", ListenBook(), a.room(b))
    }

    // ---- the clock and the sound

    /** The numbers go to build/measurements. */
    private fun note(line: String) { println(line); File("build/measurements").apply { mkdirs() }.resolve("room.txt").appendText(line + "\n") }

    @Test fun theOtherClockIsMeasured() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); b.moved = 2_345; val g = a.song(b); both(a, b, g)
        a.e.listens.measure(b.id); b.e.listens.measure(a.id); until("answers") { a.e.listens.link(b.id).trips.size >= 3 && b.e.listens.link(a.id).trips.size >= 3 }
        val real = b.e.listens.clock() - a.e.listens.clock(); val x = a.e.listens.link(b.id); val y = b.e.listens.link(a.id)
        note("clocks: really $real, seen ${x.skew} and ${y.skew}, at most ${x.sure} and ${y.sure} beside it")
        assertTrue("within what it promises: $real, $x", abs(x.skew - real) <= x.sure!! + 5); assertTrue("$real, $y", abs(y.skew + real) <= y.sure!! + 5)
    }

    private fun CoroutineScope.follow(p: Phone, x: Phone, v: PlayedVoice): Job = launch(Dispatchers.Default.limitedParallelism(1)) { val f = ListenFollow(p.e, x.id, this) { v }; try { while (isActive) { val b = p.room(x); if (b.inside) { val rest = f.step(b); p.e.listens.tell(x.id, f.off, f.ear); delay(rest) } else delay(50) } } finally { f.close() } }
    /** How far the two sounds are apart, looked at for some seconds, both at the same moment. */
    private suspend fun apart(a: PlayedVoice, b: PlayedVoice, seconds: Int = 8): List<Long> { val all = ArrayList<Long>(); repeat(seconds * 10) { all += abs(a.at - b.at); delay(100) }; return all.sorted() }
    private fun said(what: String, d: List<Long>) = note("$what: middle ${d[d.size / 2]} ms, 95 of 100 under ${d[d.size * 95 / 100]} ms, most ${d.last()} ms")

    @Test fun twoPhonesPlayTogether() = runBlocking {
        val (a, b) = pair(); b.moved = 800; val g = a.song(b); both(a, b, g); val x = PlayedVoice(1.0002, 40); val y = PlayedVoice(0.9998, 230)
        val jobs = listOf(follow(a, b, x), follow(b, a, y)); a.e.listens.measure(b.id); b.e.listens.measure(a.id); a.e.listens.play(b.id); until("both play") { x.plays && y.plays }; assertEquals("the real file is opened", 20_000L, y.bytes)
        delay(9_000); val d = apart(x, y); said("after the start", d); assertTrue("$d", d[d.size * 95 / 100] < 150); assertTrue("no jump was needed for so little: ${y.jumps}", y.jumps <= 1)
        b.e.listens.seek(a.id, 100_000); delay(9_000); val f = apart(x, y); said("after a jump to another place", f); assertTrue("$f", f[f.size * 95 / 100] < 150); assertTrue(x.at > 100_000)
        a.e.listens.pause(b.id); until("both rest") { !x.plays && !y.plays }; delay(500); assertTrue("at the same place: ${x.at} ${y.at}", abs(x.at - y.at) < 30); jobs.forEach { it.cancelAndJoin() }; assertTrue(x.gone && y.gone)
    }
    @Test fun whoComesLateIsAtTheRightPlace() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); a.e.listens.start(b.id, g); a.e.listens.play(b.id); val x = PlayedVoice(); val y = PlayedVoice(slow = 150); val jobs = listOf(follow(a, b, x), follow(b, a, y)); until("the first one plays") { x.at > 3_000 }
        assertFalse(y.plays); b.e.listens.join(a.id); until("both") { y.plays }; b.e.listens.measure(a.id); a.e.listens.measure(b.id); delay(8_000); val d = apart(x, y); said("who came late", d); assertTrue("$d", d[d.size * 95 / 100] < 150); jobs.forEach { it.cancelAndJoin() }
    }
    @Test fun overASlowLineTheGuessIsWorseAndItSaysSo() = runBlocking {
        val (a, b) = pair(true); val g = a.song(b); both(a, b, g); b.wire!!.lag = 120; val x = PlayedVoice(); val y = PlayedVoice(); val jobs = listOf(follow(a, b, x), follow(b, a, y)); a.e.listens.measure(b.id); b.e.listens.measure(a.id)
        a.e.listens.play(b.id); until("both play") { x.plays && y.plays }; a.e.listens.ask(b.id); b.e.listens.ask(a.id); delay(8_000); val d = apart(x, y); val sure = a.e.listens.link(b.id).sure!!; val other = b.e.listens.link(a.id).sure!!; assertTrue("both promise nearly the same: $sure, $other", abs(sure - other) <= 10); said("120 ms slower one way only, promised within $sure", d); assertTrue("$d", d[d.size * 95 / 100] <= sure + 20); jobs.forEach { it.cancelAndJoin() }
    }
    @Test fun aDamagedFileSaysSoAndTheOtherOneHears() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); val x = PlayedVoice(); val jobs = listOf(follow(a, b, x), follow(b, a, PlayedVoice(broken = true))); a.e.listens.play(b.id); until("told") { b.e.listens.ask(a.id); a.e.listens.link(b.id).ear == ListenEar.BROKEN }; until("the other one hears it") { x.plays }; jobs.forEach { it.cancelAndJoin() }
    }
    @Test fun aFileThatHasNotComeIsWaitedFor() = runBlocking {
        val (a, b) = pair(); val g = a.song(b); both(a, b, g); val was = b.e.tx { files(g) }.single(); b.e.tx { update(was.copy(state = FileState.LOADING, path = null)) }
        val y = PlayedVoice(); val f = ListenFollow(b.e, a.id, this) { y }; f.step(b.room(a)); until("it waits") { f.ear == ListenEar.COMING }; a.e.listens.play(b.id); same(a, b)
        b.e.tx { update(was) }; until("then it plays, at the right place") { f.step(b.room(a)); y.plays && y.at > 200 }
        b.e.tx { put(message(g)!!.let { update(it.copy(deleted = true)); Kv("nothing", byteArrayOf(1)) }) }; f.close(); f.step(b.room(a)); until("taken away") { delay(1_050); f.step(b.room(a)); f.ear == ListenEar.GONE }; f.close()
    }

    @Test fun aLittleBesideItIsMadeUpBySpeedAndMuchByOneJump() {
        for (start in listOf(-300L, -120L, 60L, 200L, 340L)) {
            val k = ListenKeeper(); k.begun(0); var off = start.toDouble(); var x = 1f; var t = 0L; var worst = 0f
            while (t < 30_000) { t += 100; off += 100 * (x - 1f); when (val d = k.look(off.toLong(), t)) { is ListenKeeper.Deed.Speed -> { x = d.x; worst = maxOf(worst, abs(x - 1f)) }; is ListenKeeper.Deed.Jump -> error("a jump for $start"); null -> Unit } }
            assertTrue("$start ends at $off", abs(off) < 25); assertTrue("gently", worst <= ListenKeeper.MOST + 0.001f); assertEquals("and then as it was", 1f, x)
        }
        val k = ListenKeeper(); k.begun(0); var off = -4_000L; var jumps = 0; var t = 0L
        while (t < 30_000) { t += 100; val d = k.look(off, t); if (d is ListenKeeper.Deed.Jump) { jumps++; off = d.ahead - 180 } }
        assertEquals("one jump", 1, jumps)
        val p = ListenKeeper(); p.begun(0); jumps = 0; t = 0; while (t < 60_000) { t += 100; if (p.look(-2_000, t) is ListenKeeper.Deed.Jump) jumps++ }; assertTrue("a phone that cannot keep up is not driven mad: $jumps", jumps in 1..8)
        assertNull("not measured right after the start", ListenKeeper().off); assertNotNull(k.off)
    }
}
