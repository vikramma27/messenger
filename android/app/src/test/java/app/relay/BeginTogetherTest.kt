package app.relay

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Room
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.mono
import app.relay.core.online
import app.relay.core.until
import app.relay.games.action
import app.relay.ui.Page
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A game begins when everybody who sits at the table has it open: the pages of it, with the real service and a second person. */
@RunWith(RobolectricTestRunner::class)
class BeginTogetherTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    private fun world(opening: Long) {
        relay = Relay(vars = mapOf("OPENING_MS" to "$opening", "OPENING_AGAIN_MS" to "900"))
        other = runBlocking { relay.join("Contact", "contact_one") }
        runBlocking {
            until("engine") { e.ready.value }
            e.wanted.value = true
            e.account.join(relay.door(), "local_user", "Local User")
            app.phone.online()
            befriend(app.phone, other)
            e.save { it.copy(introDone = true) }
        }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) =
        try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${app.graph.tables.rooms.value}. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun now(id: String) = app.graph.tables.rooms.value.getValue(id)
    private fun there(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(false).isNotEmpty()
    private fun theirs(id: String) = rule.work { other.e.net().room(id) }
    /** A table where both sit; only this person has it open. */
    private fun table(kind: String = "beads", clock: Int = 10): Room {
        val t = rule.work { app.graph.tables.create(kind, clock).also { other.e.net().joinRoom(it.id, it.secret) } }
        go(Page.Game(t.id)); until("this person is there") { now(t.id).here == listOf(0) }
        return t
    }

    /** The host starts it: nothing runs until the other one has the table open; the page says for whom it waits. */
    @Test fun theHostSeesForWhomTheTableWaits() {
        world(6000)
        val t = table()
        rule.tap("Start the game")
        rule.see("Waiting for Contact to come to the table. The game begins when everybody is here.")
        rule.see("Start without waiting"); rule.see("Call back"); rule.shot("begin/waiting")
        assertTrue("the other phone is told", theirs(t.id).let { it.gathers && it.calledAt > 0 && it.game == null })
        other.e.net().at(t.id)
        until("the opening") { there("beginning") }
        assertTrue("the first turn has its whole time after it", now(t.id).let { it.opens == 6000L && it.timeLeft > 10_000 })
        assertFalse("not the other cloth as well", there("opening"))
        rule.see("Everybody is here. The game is about to begin."); rule.see("Get ready: the game begins in")
        until("the board is free") { !there("beginning") }
        assertFalse(there("opening"))
        assertTrue("not before its time", mono() >= now(t.id).let { if (it.starts > 0) it.starts else 0 })
        rule.see("Your turn, ")
    }

    /** The other side: this person sits there and waits for the host. */
    @Test fun aGuestWaitsForTheHost() {
        world(1200)
        val t = rule.work { other.e.net().createRoom("beads") }
        go(Page.Game(t.id, t.secret)); rule.see("Waiting for the host to start.")
        rule.work { other.e.net().startTogether(t.id, false) }
        rule.see("Waiting for Contact to come to the table."); rule.gone("Start without waiting")
        other.e.net().at(t.id)
        until("it begins") { now(t.id).status == "playing" }
    }

    /** Somebody goes away in the middle of the opening: it stops, the page says so, and it runs anew when they are back. */
    @Test fun anOpeningThatIsBrokenOffSaysWhy() {
        world(4000)
        val t = table(); other.e.net().at(t.id); until("both") { now(t.id).here == listOf(0, 1) }
        rule.tap("Start the game"); until("the opening") { there("beginning") }
        other.e.net().at("")
        rule.see("Contact went away before the game began. Nobody has lost any time."); assertFalse(there("beginning")); rule.shot("begin/stopped")
        other.e.net().at(t.id)
        until("it runs anew") { there("beginning") }
        until("and the game is there") { !there("beginning") && now(t.id).status == "playing" }
    }

    /** Leaving the table during the opening is no lost game, and is not called one. */
    @Test fun leavingDuringTheOpeningIsNoLostGame() {
        world(15_000)
        val t = table(); other.e.net().at(t.id); until("both") { now(t.id).here == listOf(0, 1) }
        rule.tap("Start the game"); until("the opening") { there("beginning") }
        rule.tap("More"); rule.gone("Resign"); rule.tap("Leave table"); rule.see("Leave this table?"); rule.tap("Leave")
        until("left") { t.id !in app.graph.tables.rooms.value }
        theirs(t.id).let { assertEquals("lobby" to "left", it.status to it.stopped); assertTrue("nobody has won", it.duels.orEmpty().all { d -> d.won + d.lost + d.drawn == 0 }) }
    }

    /** On the way out of a table one has left, its page stays as it was: it does not turn into the grey rows of a table that is only being fetched. */
    @Test fun thePageOfALeftTableStaysAsItWasOnTheWayOut() {
        world(900)
        val t = table("beads", 0); rule.tap("More"); rule.tap("Leave table"); rule.see("Leave this table?")
        rule.mainClock.autoAdvance = false
        rule.tap("Leave")
        val end = System.currentTimeMillis() + 20_000; var after = 0
        while (after < 30) {
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); Thread.sleep(5)
            val w = rule.words(); assertFalse("a page without its table: $w", Regex("(^| \\| )Game( \\| |$)") in w)
            if (t.id !in app.graph.tables.rooms.value) after++ else check(System.currentTimeMillis() < end) { "the table is not left" }
        }
        rule.mainClock.autoAdvance = true
    }

    /** Whoever comes back to a game that runs finds the board, without any opening. */
    @Test fun comingBackHasNoOpening() {
        world(900)
        val t = table("carrom", 0); other.e.net().at(t.id); until("both") { now(t.id).here == listOf(0, 1) }
        rule.tap("Start the game"); until("it runs") { now(t.id).let { it.status == "playing" && mono() > it.starts + 600 } && !there("beginning") }
        rule.runOnUiThread { nav.home() }; rule.see("Chats")
        rule.runOnUiThread { nav.go(Page.Game(t.id)) }; rule.mainClock.autoAdvance = false
        repeat(12) { rule.mainClock.advanceTimeByFrame(); assertFalse("no cloth over the board", there("opening") || there("beginning")) }
        rule.mainClock.autoAdvance = true
    }

    /** Another round at the same table begins with a short one. */
    @Test fun anotherRoundHasAShortOpening() {
        world(1300)
        val t = table("words", 0); rule.tap("Four words in a row"); until("one word") { now(t.id).four == false }
        other.e.net().at(t.id); until("both") { now(t.id).here == listOf(0, 1) }
        rule.tap("Start the game"); until("it runs") { now(t.id).let { it.status == "playing" && mono() > it.starts + 200 } }
        assertEquals("the first one", 1300L, now(t.id).opens)
        rule.work { other.e.net().play(t.id, action("stop")); e.net().play(t.id, action("stop")) }
        rule.tap("Play again", 40); rule.tap("Start the game")
        until("again") { now(t.id).let { it.status == "playing" && it.opens == 900L } }
    }

    /** The app is away behind another one while the table waits: the game does not begin without this person. */
    @Test fun itWaitsForAnAppThatIsAway() {
        world(1200)
        val t = table(); rule.tap("Start the game"); rule.see("Waiting for Contact")
        rule.runOnUiThread { app.graph.tables.shown(false) }
        until("not there") { theirs(t.id).here.isEmpty() }
        other.e.net().at(t.id); until("the other one is") { theirs(t.id).here == listOf(1) }
        assertEquals("lobby", theirs(t.id).status)
        rule.runOnUiThread { app.graph.tables.shown(true) }
        until("now both are") { now(t.id).status == "playing" }
    }
}
