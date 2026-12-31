package app.relay.core

import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The queue of a listening room: both change it, and both have the same one, whatever happens to the messages in between. */
@RunWith(RobolectricTestRunner::class)
class ListenQueueTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun pair(wired: Boolean = false): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest", wired); befriend(a, b); return a to b }
    private suspend fun Phone.room(x: Phone) = e.listens.of(x.id)
    private suspend fun Phone.keys(x: Phone) = room(x).tracks.map { it.key }
    private suspend fun Phone.song(x: Phone, millis: Long = 180_000): String {
        val f = e.media.prepare(FileKind.AUDIO, "audio/mpeg", "Evening.mp3", 0, 0, millis) { it.write(ByteArray(2_000) { i -> (i % 91).toByte() }) }
        return e.chats.send(x.id, "", listOf(f)).also { g -> until("the file is there") { x.e.tx { files(g) }.size == 1 } }
    }
    private suspend fun both(a: Phone, b: Phone, many: Int, millis: Long = 180_000): List<String> {
        val all = List(many) { a.song(b, millis) }; a.e.listens.start(b.id, all[0]); until("invited") { b.room(a).open(b.e.now()) }; b.e.listens.join(a.id)
        until("both inside") { a.room(b).partner != 0 && b.room(a).partner != 0 }; all.drop(1).forEach { a.e.listens.start(b.id, it, turn = false) }; same(a, b); return all.map { "$it#0" }
    }
    private suspend fun same(a: Phone, b: Phone) = until("the same on both", why = { "${a.room(b)}\n${b.room(a)}" }) { val x = a.room(b); val y = b.room(a); x.queue == y.queue && x.state == y.state }
    private suspend fun edit(p: Phone, x: Phone, change: (ListenBook) -> ListenBook) = p.e.tx { val k = Listens.KEY + x.id; put(Kv(k, json.encodeToString(ListenBook.serializer(), change(json.decodeFromString(ListenBook.serializer(), kv(k)!!.decodeToString()))).encodeToByteArray())) }

    private fun x(k: String, pos: Long, at: Long = 1, by: String = "a/1", on: Boolean = true) = ListenEntry(k, 0, 10_000, by, at, on, pos, at, by)

    @Test fun inWhateverOrderTheChangesComeTheQueueIsTheSame() {
        repeat(200) { seed ->
            val r = Random(seed); val a = "a/1"; val b = "b/1"; var one = List(5) { x("s$it", (it + 1) * 100L) }; var two = one; val said = ArrayList<List<ListenEntry>>()
            repeat(14) { n -> // both go on without hearing of each other
                val mine = r.nextBoolean(); val q = if (mine) one else two; val who = if (mine) a else b; val at = 10L + n / 2; val live = ListenQueue.live(q)
                val d = when (r.nextInt(4)) { 0 -> listOf(x("n$n", ListenQueue.place(q) ?: 0, at, who)); 1 -> live.randomOrNull(r)?.let { listOf(it.copy(on = false, at = at, by = who)) }.orEmpty(); 2 -> ListenQueue.ordered(q, live.map { it.key }.shuffled(r), at, who); else -> live.randomOrNull(r)?.let { ListenQueue.moved(q, it.key, r.nextInt(live.size), at, who) }.orEmpty() }
                if (mine) one = ListenQueue.merged(one, d) else two = ListenQueue.merged(two, d); said += d
            }
            for (d in said.shuffled(r) + said.shuffled(r).take(5)) one = ListenQueue.merged(one, d); for (d in said.shuffled(r)) two = ListenQueue.merged(two, d) // late, twice and mixed up
            assertEquals("seed $seed", one, two); assertEquals(ListenQueue.mark(one, ListenState()), ListenQueue.mark(two, ListenState()))
        }
    }
    @Test fun aSongIsPutAnywhereAlsoAThousandTimesBetweenTheSameTwo() {
        var q = List(4) { x("s$it", (it + 1L) shl 32) }; val r = Random(4)
        repeat(1_000) { n -> val live = ListenQueue.live(q).map { it.key }; val k = live[if (n % 2 == 0) 3 else r.nextInt(4)]; val to = if (n % 2 == 0) 1 else r.nextInt(4); q = ListenQueue.merged(q, ListenQueue.moved(q, k, to, 10L + n, "a/1")); assertEquals((live - k).toMutableList().apply { add(to, k) }, ListenQueue.live(q).map { it.key }) }
        assertTrue(ListenQueue.moved(q, "nothing#0", 1, 1, "a").isEmpty())
    }
    @Test fun theMusicGoesOnRoundAndRoundOrStaysWithOneSong() {
        val q = listOf(x("a", 1), x("b", 2), x("c", 3)); val s = ListenState("a#0", true, 0, 0); val step = 10_000 + Listens.BREATH
        assertEquals("c#0", ListenQueue.settled(s, q, 2 * step + 5).track); val end = ListenQueue.settled(s, q, 9 * step); assertFalse(end.playing); assertEquals("when it ended", 2 * step + 10_000, end.since)
        assertEquals("a#0", ListenQueue.settled(s.copy(loop = ListenLoop.ALL), q, 3 * step + 5).track); val one = ListenQueue.settled(s.copy(loop = ListenLoop.ONE), q, 5 * step + 7); assertEquals("a#0", one.track); assertEquals(7L, one.placeAt(5 * step + 7))
        val out = listOf(q[0], q[1].copy(on = false), q[2]); assertEquals("what was taken out while it played is followed by its neighbour", "c", ListenQueue.after(out, "b#0")?.guid); assertNull(ListenQueue.after(out, "c#0")); assertEquals("a", ListenQueue.after(out, "c#0", true)?.guid); assertEquals("a", ListenQueue.before(out, "c#0")?.guid)
    }

    @Test fun bothAddMoveAndTakeAndItIsSaidWhoAdded() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 3); val g = b.song(a); b.e.listens.start(a.id, g, turn = false); same(a, b); assertEquals(k + "$g#0", a.keys(b)); assertEquals(b.id, a.room(b).queue.last().who); assertEquals(a.id, b.room(a).queue.first().who)
        b.e.listens.move(a.id, "$g#0", 1); same(a, b); assertEquals(listOf(k[0], "$g#0", k[1], k[2]), a.keys(b)); a.e.listens.soon(b.id, k[2]); same(a, b); assertEquals(listOf(k[0], k[2], "$g#0", k[1]), b.keys(a))
        a.e.listens.take(b.id, "$g#0"); same(a, b); assertEquals(listOf(k[0], k[2], k[1]), b.keys(a)); b.e.listens.start(a.id, g, turn = false); same(a, b); assertEquals("taken out and added again", 4, a.keys(b).size)
        a.e.listens.mix(b.id, Random(1)); same(a, b); assertEquals("what is heard stays first", k[0], b.keys(a)[0]); assertFalse(listOf(k[0], k[2], k[1], "$g#0") == b.keys(a))
        b.e.listens.loop(a.id, ListenLoop.ALL); same(a, b); assertEquals(ListenLoop.ALL, a.room(b).state.loop)
    }
    @Test fun changesAtTheSameMomentAndWithoutALineBecomeOneQueue() = runBlocking {
        val (a, b) = pair(true); val k = both(a, b, 4); val g = b.song(a); val h = a.song(b)
        repeat(4) { i -> val x = launch(Dispatchers.IO) { a.e.listens.move(b.id, k[i], 3 - i) }; val y = launch(Dispatchers.IO) { b.e.listens.move(a.id, k[3 - i], 0); b.e.listens.seek(a.id, 1_000L * i) }; x.join(); y.join(); same(a, b) }
        b.offline(); a.e.listens.start(b.id, h, turn = false); a.e.listens.take(b.id, k[1]); b.e.listens.start(a.id, g, turn = false); b.e.listens.move(a.id, k[2], 0); b.back(); same(a, b)
        assertEquals(setOf(k[0], k[2], k[3], "$g#0", "$h#0"), a.keys(b).toSet()); assertEquals(k[2], a.keys(b)[0])
    }
    @Test fun aLostMessageIsNoticedAndMended() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 3)
        // As if two messages had never come: each phone knows something that the other one does not.
        edit(a, b) { it.copy(queue = ListenQueue.merged(it.queue, ListenQueue.moved(it.queue, k[2], 0, a.e.now() + 5, "${a.id}/1"))) }
        edit(b, a) { it.copy(queue = ListenQueue.merged(it.queue, listOf(it.queue.first { x -> x.key == k[1] }.copy(on = false, at = b.e.now() + 6, by = "${b.id}/1")))) }
        assertFalse(a.room(b).queue == b.room(a).queue); a.e.listens.ask(b.id); same(a, b); assertEquals(listOf(k[2], k[0]), a.keys(b))
    }
    @Test fun theSongThatIsHeardIsTakenOutAndTheNextOneBegins() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 2); a.e.listens.play(b.id); same(a, b); b.e.listens.take(a.id, k[0]); same(a, b); assertEquals(k[1], a.room(b).state.track); assertTrue(a.room(b).state.playing)
        a.e.listens.take(b.id, k[1]); same(a, b); assertFalse(b.room(a).state.playing); assertTrue(b.keys(a).isEmpty()); b.e.listens.play(a.id); assertFalse("nothing is there to play", b.room(a).state.playing)
        val g = a.song(b); a.e.listens.start(b.id, g, turn = false); same(a, b); b.e.listens.play(a.id); same(a, b); assertEquals("$g#0", a.room(b).state.track); assertTrue(a.room(b).state.playing)
    }
    @Test fun aChangeOfTheOrderDoesNotTouchWhatIsHeard() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 3, 1_500); a.e.listens.play(b.id); same(a, b); until("the second one by itself") { a.e.listens.view(b.id, a.room(b)).track == k[1] }
        a.e.listens.move(b.id, k[2], 0); same(a, b); assertEquals("said once more, not pressed", 1, b.room(a).state.step); assertEquals(k[1], b.e.listens.view(a.id, b.room(a)).track)
        until("then it is over") { !b.e.listens.view(a.id, b.room(a)).playing }; assertEquals(k[1], a.e.listens.view(b.id, a.room(b)).track); b.e.listens.play(a.id); same(a, b); assertEquals("from the beginning of the queue", k[2], a.room(b).state.track)
    }
    @Test fun backGoesToTheBeginningAndThenToTheSongBefore() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 2); a.e.listens.next(b.id); a.e.listens.seek(b.id, 50_000); same(a, b); b.e.listens.back(a.id); same(a, b); assertEquals(k[1], a.room(b).state.track); assertEquals(0L, a.room(b).state.place); b.e.listens.back(a.id); same(a, b); assertEquals(k[0], a.room(b).state.track)
    }

    @Test fun theQueueOfLastTimeGoesOn() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 3); a.e.listens.next(b.id); a.e.listens.seek(b.id, 42_000); a.e.listens.loop(b.id, ListenLoop.ALL); same(a, b)
        a.e.listens.leave(b.id); until("alone") { b.room(a).partner == 0 }; b.e.listens.leave(a.id); until("closed on both") { a.room(b).over && b.room(a).over }; assertEquals("both can go on", 3, a.room(b).past?.all?.size); assertEquals(3, b.room(a).past?.all?.size)
        b.e.chats.delete(listOf(b.e.tx { message(k[0].substringBefore('#'))!! }), false); b.e.listens.again(a.id); assertEquals("what is no longer here is left out", listOf(k[1], k[2]), b.keys(a)); assertEquals(42_000L, b.room(a).state.place); assertEquals(k[1], b.room(a).state.track); assertEquals(ListenLoop.ALL, b.room(a).state.loop)
        until("invited anew") { a.room(b).open(a.e.now()) && !a.room(b).inside }; a.e.listens.join(b.id); until("both") { a.room(b).partner != 0 && b.room(a).partner != 0 }; same(a, b); assertEquals(listOf(k[1], k[2]), a.keys(b))
    }
    @Test fun aFullQueueSaysSo() = runBlocking {
        val (a, b) = pair(); both(a, b, 1); val g = a.song(b)
        edit(a, b) { r -> r.copy(queue = r.queue + List(ListenQueue.MANY - 1) { x("s$it", (it + 5L) shl 33, by = "${a.id}/1") }) }; assertEquals("queue_full", runCatching { a.e.listens.start(b.id, g, turn = false) }.exceptionOrNull()?.message)
        edit(a, b) { r -> r.copy(wise = false, queue = r.queue.take(Listens.OLD_MANY)) }; assertEquals("an older app keeps fewer", "queue_old", runCatching { a.e.listens.start(b.id, g, turn = false) }.exceptionOrNull()?.message)
    }
    @Test fun playingMusicKeepsTheRoomOpen() = runBlocking {
        val (a, b) = pair(); both(a, b, 1, 1_000); a.e.listens.loop(b.id, ListenLoop.ALL); a.e.listens.play(b.id); val r = a.room(b); val later = a.e.now() + Listens.IDLE + 60_000; assertTrue(r.open(later)); assertFalse("it still plays", a.e.listens.rested(b.id, r, later)); assertFalse(r.open(a.e.now() + Listens.LONG + 60_000))
        a.e.listens.loop(b.id, ListenLoop.NONE); until("over") { !a.e.listens.view(b.id, a.room(b)).playing }; assertTrue("three hours after the end it closes", a.e.listens.rested(b.id, a.room(b), later + 60_000))
    }

    /** What versions 1.9.0 to 1.9.2 know of a room: no queue, no repeat, a list of their own that only grows. */
    @Test fun anOlderAppHearsOneSongAfterTheOther() = runBlocking {
        val (a, b) = pair(); val g = a.song(b, 1_500); val h = a.song(b, 60_000); val k = b.song(a, 60_000); a.e.listens.start(b.id, g); a.e.listens.start(b.id, h, turn = false); val room = a.room(b).room; val got = ArrayList<ListenSign>()
        suspend fun old(what: String, s: ListenState? = null, tracks: List<ListenTrack> = emptyList()) = b.e.tx { with(b.e.chats) { say(chat(a.id)!!, ListenSign(what, room, b.e.now(), tracks, s)) } }
        old("join"); until("in") { a.room(b).partner != 0 }; assertFalse(a.room(b).wise); a.e.listens.play(b.id); until("the second song by itself") { a.e.listens.view(b.id, a.room(b)).track == "$h#0" }
        a.e.listens.onward(b.id, a.room(b)); val r = a.room(b); assertEquals("it is told as a press", "$h#0", r.state.track); assertEquals(0, r.state.step); val was = r.state; a.e.listens.onward(b.id, r); assertEquals("once", was, a.room(b).state)
        a.e.listens.loop(b.id, ListenLoop.ALL); old("state", ListenState("$k#0", true, 0, b.e.listens.clock(), b.e.now() + 50, "${b.id}/1"), listOf(ListenTrack(g, 0, 1_500, 5), ListenTrack(k, 0, 60_000, b.e.now())))
        until("their song counts") { a.room(b).state.track == "$k#0" }; assertEquals("and stands at the end", listOf("$g#0", "$h#0", "$k#0"), a.keys(b)); assertEquals(b.id, a.room(b).queue.last().who); assertEquals("they know no repeat, and do not end it", ListenLoop.ALL, a.room(b).state.loop); assertTrue(got.isEmpty())
    }

    @Test fun signsAndWordsArriveAtTheirMomentAndNobodyFloods() = runBlocking {
        val (a, b) = pair(); both(a, b, 1); a.e.listens.play(b.id); same(a, b)
        val seen = async(Dispatchers.Default) { withTimeoutOrNull(15_000) { b.e.listens.flights.first { !it.mine } } }; delay(200); assertTrue(a.e.listens.cry(b.id, 2)); val f = seen.await()!!; assertEquals(2, f.cry.kind); assertEquals(a.id, f.chat)
        val words = async(Dispatchers.Default) { withTimeoutOrNull(15_000) { a.e.listens.flights.first { !it.mine } } }; delay(200); assertTrue(b.e.listens.cry(a.id, 0, "  this\n part ")); assertEquals("this part", words.await()!!.cry.text)
        val went = (1..40).count { a.e.listens.cry(b.id, 1) }; assertTrue("$went", went in 5..10); assertFalse("no such sign", a.e.listens.cry(b.id, 77)); assertFalse("too long", b.e.listens.cry(a.id, 0, "x".repeat(41))); assertFalse("nothing in it", b.e.listens.cry(a.id, 0, "  "))
        // A changed app that sends without end is heard as little.
        var came = 0; val job = launch(Dispatchers.Default) { a.e.listens.flights.collect { if (!it.mine) came++ } }; delay(5_500); val s = b.room(a); val v = b.e.listens.view(a.id, s)
        repeat(60) { b.e.whisper(listOf(a.id), ListenSign("cry", s.room, v = 2, cry = ListenCry(1, "", v.track, v.placeAt(b.e.listens.clock())))) }; b.e.whisper(listOf(a.id), ListenSign("cry", s.room, v = 2, cry = ListenCry(1, "", v.track, 170_000))); delay(3_000); job.cancel(); assertTrue("$came", came in 1..8)
    }
    @Test fun aDamLetsOnlySoManyThrough() { val d = Dam(3, 1_000); assertEquals(3, (0..9).count { d.lets(it.toLong()) }); assertFalse(d.lets(900)); assertTrue(d.lets(1_001)); assertTrue("a clock that went back stops nobody for ever", Dam(1, 1_000).let { it.lets(5_000); it.lets(10) }) }
    @Test fun strangeEntriesAreLeftOut() = runBlocking {
        val (a, b) = pair(); val k = both(a, b, 1); val r = b.room(a); val t = b.e.now(); val by = "${b.id}/1"
        b.e.tx { with(b.e.chats) { say(chat(a.id)!!, ListenSign("queue", r.room, t, state = r.state.copy(at = t, loop = 9), v = 2, q = listOf(ListenEntry("../x", 0, 1, by, t), ListenEntry("later", 0, 1, by, t + Engine.DAY), ListenEntry("far", 0, 1, by, t, pos = Long.MAX_VALUE), ListenEntry("who", 0, 1, "stranger/1", t), ListenEntry("long", 0, Engine.DAY * 2, by, t)))) } }
        b.e.chats.send(a.id, "Mark"); until("read") { a.text(b.id).any { it.body == "Mark" } }; assertEquals(k, a.keys(b)); assertEquals(1, a.room(b).queue.size); assertEquals(0, a.room(b).state.loop)
    }
    @Test fun aRoomFromTheVersionBeforeIsRead() = runBlocking {
        val (a, b) = pair(); val old = """{"room":"r1","by":"${b.id}","tracks":[{"guid":"one","millis":5,"at":3},{"guid":"two","at":4}],"state":{"track":"one#0","at":4},"pressed":${a.e.now()}}"""
        a.e.tx { put(Kv(Listens.KEY + b.id, old.encodeToByteArray())) }; val r = a.room(b); assertEquals(listOf("one#0", "two#0"), r.tracks.map { it.key }); assertEquals("two#0", r.next()?.key); assertTrue(r.was.isEmpty())
    }
}
