package app.relay

import android.app.Application
import android.os.Looper
import app.relay.calls.Place
import app.relay.calls.Stage
import app.relay.calls.TableAsk
import app.relay.calls.openAsk
import app.relay.calls.setTable
import app.relay.calls.startTables
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.mono
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import app.relay.CallTest.Side

/**
 * What a call shows of its game table on the page of the call: "Back to the table" as long as a game runs, a question when somebody waits there,
 * and nothing once the game is over, however this person left it. Real engines over the real service; only the media is played.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TableGoesTest {
    private lateinit var relay: Relay
    private lateinit var a: Side
    private lateinit var b: Side
    private val more = ArrayList<Side>()

    private fun <T> work(block: suspend CoroutineScope.() -> T): T {
        val x = CoroutineScope(Dispatchers.IO).async(block = block)
        val end = System.currentTimeMillis() + 60_000
        while (!x.isCompleted) { tick(5); check(System.currentTimeMillis() < end) { "work takes too long" } }
        return x.getCompleted()
    }
    private fun tick(real: Long) { Thread.sleep(real); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(real)) }
    private fun wait(what: String, seconds: Int = 20, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { tick(5); check(System.currentTimeMillis() < end) { "timed out: $what; " + (listOf(a, b) + more).joinToString { "${it.phone.name}: strip ${it.strip()?.kind}, asked ${it.asked()?.kind}, at ${it.call?.atTable}, tables ${it.graph.tables.rooms.value.values.map { t -> "${t.kind} ${t.status} here ${t.here}" }}" } } }
    }

    private fun side(name: String, user: String) = Side(work { relay.join(name, user) }).also { it.graph.tables.start(it.phone.e); it.graph.startTables() }
    @Before fun setUp() {
        Air.down = false; Air.slow = 0; Air.asked = false; Air.wires.clear()
        relay = Relay()
        a = side("Host", "host_one"); b = side("Guest", "guest_one")
        work { befriend(a.phone, b.phone) }
    }
    @After fun tearDown() { more.forEach { it.phone.close() }; a.phone.close(); b.phone.close(); relay.close() }

    private fun talk() {
        a.graph.scope.launch { a.calls.ring(b.phone.id, true) }
        wait("ringing") { b.call?.stage == Stage.ASKING && a.call?.seats?.first()?.place == Place.RINGING }
        b.calls.answer(true)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
    }

    /** "At the table: ... / Back to the table" on the page of the call; what [CallScreen] goes by. */
    private fun Side.strip(): TableAsk? = call?.let { c -> c.table?.takeIf { openAsk(c) == null && c.atTable == null && (it.mine || c.sat == it.room) } }
    /** The question on the page of the call, with "Not now" and "Join". */
    private fun Side.asked(): TableAsk? = call?.let { openAsk(it) }
    private fun Side.nothing() = strip() == null && asked() == null && call?.table == null
    private fun table(s: Side, room: String) = s.graph.tables.rooms.value[room]
    /** The page of the table comes in front, and goes (back, Home and the call again: the page of the call says the same each time). */
    private fun Side.goes(room: String) { calls.sitAt(room); phone.e.net().at(room) }
    private fun Side.leaves() { calls.sitAt(null); phone.e.net().at("") }
    private fun Side.sits() { val t = asked()!!; work { graph.tables.join(t.room, t.secret) }; goes(t.room) }

    /** [host] asks to a game, the others sit down, and it begins by itself. */
    private fun game(host: Side, kind: String, vararg others: Side): String {
        val room = work { host.graph.setTable(kind) }; host.goes(room)
        for (o in others) wait("${o.phone.name} is asked to $kind") { o.asked()?.room == room }
        others.forEach { it.sits() }
        begins(room, host, *others)
        return room
    }
    private fun begins(room: String, vararg all: Side) = wait("the game begins") { all.all { table(it, room)?.status == "playing" } }
    /** The opening has ended: whoever goes away before that breaks it off, and the table is as before the start. */
    private fun opened(room: String, vararg all: Side) { wait("the opening is over") { all.all { s -> table(s, room)!!.let { it.status == "playing" && it.starts < mono() } } }; tick(200) }
    /** Played to its end: whoever is on turn takes the first move there is. */
    private fun play(room: String, vararg all: Side) {
        val end = System.currentTimeMillis() + 60_000
        while (table(all[0], room)?.status != "done") {
            check(System.currentTimeMillis() < end) { "the game does not end" }
            for (s in all) {
                val move = table(s, room)?.takeIf { it.status == "playing" }?.game?.get("legal")?.jsonArray?.firstOrNull()?.jsonObject ?: continue
                work { runCatching { s.graph.tables.act(room, JsonObject(move)) } }
            }
            tick(2)
        }
        wait("everybody knows that it is over") { all.all { table(it, room)?.status == "done" } }
    }
    private fun gone(what: String, vararg all: Side) {
        wait("$what: the call shows nothing of a table") { all.all { it.nothing() } }
        repeat(60) { tick(10) }
        for (s in all) assertTrue("$what: it came back for ${s.phone.name}: ${s.call?.table?.kind}", s.nothing())
    }

    /** The owner's way: a game, played, once more at the same table, played, then both leave its page. The call is free for another kind, from either of them. */
    @Test fun afterTheLastRoundBothAreFreeForAnotherGame() {
        talk()
        val room = game(a, "beads", b); play(room, a, b)
        for (round in 1..2) { work { a.graph.tables.op(room, "rematch") }; begins(room, a, b); play(room, a, b) }
        a.leaves(); gone("the host left the page", a)
        b.leaves(); gone("both left the page", a, b)
        val next = game(b, "boxes", a); opened(next, a, b) // now the other one asks, to another kind, and the first is asked as at the first time
        a.leaves(); b.leaves()
        wait("it runs: the way back stays on both") { a.strip()?.room == next && b.strip()?.room == next }
        work { a.graph.tables.leave(next) } // resigned
        gone("the game was given up", a, b)
        val third = game(a, "ludo", b)
        assertEquals("playing", table(b, third)!!.status)
    }

    /** The table is removed on both phones instead, first by the one, then by the other. */
    @Test fun removedByTheOneAndByTheOther() {
        talk()
        val room = game(a, "beads", b); play(room, a, b)
        work { a.graph.tables.leave(room) }; a.leaves()
        gone("the host removed it", a)
        work { b.graph.tables.leave(room) }; b.leaves()
        gone("the guest removed it too", a, b)
        val next = game(b, "beads", a)
        assertTrue(next != room)
    }

    /** It ends while nobody looks at it: the strip goes by itself, on both phones. While it runs it stays. */
    @Test fun aRunningGameKeepsTheWayBackUntilItIsOver() {
        talk()
        val room = game(a, "beads", b); opened(room, a, b)
        a.leaves(); b.leaves()
        wait("the way back on both") { a.strip()?.room == room && b.strip()?.room == room }
        repeat(60) { tick(10) }
        assertTrue("it stays while the game runs", a.strip()?.room == room && b.strip()?.room == room)
        play(room, a, b)
        gone("over while both were in the call", a, b)
    }

    /** A game that runs does not stand in the way of a new one: whoever is asked is asked. Once the new one is over, the old one that still runs has its way back again. */
    @Test fun aNewGameWhileOneStillRuns() {
        talk()
        val old = game(a, "boxes", b); opened(old, a, b)
        a.leaves(); b.leaves()
        wait("the way back") { a.strip()?.room == old && b.strip()?.room == old }
        val new = game(b, "beads", a); play(new, a, b)
        a.leaves(); b.leaves()
        wait("the one that still runs") { a.strip()?.room == old && b.strip()?.room == old }
    }

    /** One stays at the finished table and wishes for another round: the other is asked in the call, says "Not now", and it is gone for good. */
    @Test fun theWishForAnotherRoundIsAskedInTheCallAndRefused() {
        talk()
        val room = game(a, "beads", b); play(room, a, b)
        a.leaves(); gone("the host is back in the call", a)
        work { b.graph.tables.op(room, "again") }
        wait("the host is asked") { a.asked()?.room == room }
        assertEquals("Guest", a.asked()!!.by)
        a.calls.notNow()
        gone("refused", a)
        wait("the one who wished learns it") { table(b, room)?.seats?.any { it.left } == true }
        b.leaves()
        gone("then the other goes too", a, b)
    }

    /** The host stays and begins another round: the guest in the call is asked, joins, and the game begins. */
    @Test fun anotherRoundIsJoinedFromTheCall() {
        talk()
        val room = game(a, "beads", b); play(room, a, b)
        b.leaves(); gone("the guest is back in the call", b)
        work { a.graph.tables.op(room, "rematch") }
        wait("the guest is asked") { b.asked()?.room == room }
        b.sits()
        begins(room, a, b)
        play(room, a, b)
        a.leaves(); b.leaves()
        gone("and that round is over as well", a, b)
    }

    /** Whoever wished goes back to the call too: nobody waits any more, and the question goes. */
    @Test fun aWishWhoseOwnerHasGoneIsNoQuestion() {
        talk()
        val room = game(a, "beads", b); play(room, a, b)
        a.leaves(); work { b.graph.tables.op(room, "again") }
        wait("asked") { a.asked()?.room == room }
        b.leaves()
        gone("both are in the call", a, b)
    }

    /** Both go back to the call while the game is only opening: it is broken off, and nobody is at the table. */
    @Test fun bothGoDuringTheOpening() {
        talk()
        val room = game(a, "beads", b)
        a.leaves(); b.leaves()
        wait("no game runs") { table(a, room)?.status == "lobby" && table(b, room)?.status == "lobby" }
        gone("broken off", a, b)
    }

    /** Both sat down, and both go back to the call before the game began: nobody waits there. */
    @Test fun aTableNobodyIsAtBeforeTheGameBegan() {
        talk()
        val room = work { a.graph.setTable("ludo") }; a.goes(room)
        wait("asked") { b.asked()?.room == room }
        a.leaves(); gone("nobody had come", a, b)
        val next = game(a, "beads", b); play(next, a, b)
        work { a.graph.tables.op(next, "rematch") } // another round is made, and both go before it begins
        a.leaves(); b.leaves()
        wait("whatever began meanwhile") { a.nothing() && b.nothing() || table(a, next)?.status == "playing" && a.strip() != null && b.strip() != null }
    }

    /** The line of one phone is gone when the game ends, and the service is started anew: with the next answer of the service the strip goes. */
    @Test fun theLineWasGoneWhenItEnded() {
        talk()
        val room = game(a, "beads", b); opened(room, a, b)
        a.leaves(); b.leaves()
        wait("the way back") { a.strip()?.room == room && b.strip()?.room == room }
        b.phone.e.wanted.value = false
        tick(300)
        work { a.graph.tables.leave(room) }
        gone("the one who gave it up", a)
        relay.down(); relay.up()
        b.phone.e.wanted.value = true
        wait("the line is back", 60) { b.graph.tables.fresh.value }
        gone("the line is back", a, b)
    }

    /** The service has the table no more (too old, removed): nothing leads there. */
    @Test fun theTableIsNotAtTheServiceAnyMore() {
        talk()
        val room = game(a, "beads", b); opened(room, a, b)
        a.leaves(); b.leaves()
        wait("the way back") { a.strip()?.room == room && b.strip()?.room == room }
        // The service of this test still has the table, and what it told of both going may be on its way yet: heard after the list it would rightly bring the table back.
        var still = 0; var last = emptyList<Any?>()
        wait("nothing more comes") { val now = listOf(a, b).map { it.graph.tables.rooms.value[room] }; still = if (now == last) still + 1 else 0; last = now; still > 40 }
        wait("expired") { for (s in listOf(a, b)) s.graph.tables.take(emptyList(), mono()); a.nothing() && b.nothing() }
        gone("expired", a, b)
    }

    /** Three in a call: over is over for all of them, a new game can come from the third, and a wish reaches whoever is back in the call. */
    @Test fun threeInACall() {
        val c = side("Third", "third_one").also { more += it }
        work { befriend(a.phone, c.phone); befriend(b.phone, c.phone) }
        val g = work { a.phone.e.chats.createGroup("Circle", listOf(b.phone.id, c.phone.id)) }
        wait("group everywhere") { listOf(b, c).all { it.phone.e.dao.chat(g) != null } }
        a.graph.scope.launch { a.calls.ring(g, false) }
        wait("two ring") { listOf(b, c).all { it.call?.stage == Stage.ASKING } }
        listOf(b, c).forEach { it.calls.answer(false) }
        wait("all three", 40) { listOf(a, b, c).all { s -> s.call?.stage == Stage.ON && s.call!!.others.count { it.place == Place.ON } == 2 } }
        val room = game(a, "boxes", b, c); play(room, a, b, c)
        a.leaves(); b.leaves()
        gone("two are back in the call", a, b)
        work { c.graph.tables.op(room, "again") }
        wait("both are asked") { a.asked()?.room == room && b.asked()?.room == room }
        b.calls.notNow(); gone("one refused", b)
        assertEquals("the other is still asked", room, a.asked()?.room)
        c.leaves()
        gone("the third went too", a, b, c)
        val next = game(c, "ludo", a, b); opened(next, a, b, c)
        a.leaves(); b.leaves(); c.leaves()
        wait("the way back for all three") { listOf(a, b, c).all { it.strip()?.room == next } }
        assertNull(a.asked())
    }
}
