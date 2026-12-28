package app.relay

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.relay.calls.Call
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.TableAsk
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Room
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.ui.Page
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** "Join" goes from the call to the table, and nothing lies between: no list of chats, no page of games, no page of the call once more. */
@RunWith(RobolectricTestRunner::class)
class JoinTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val calls get() = app.graph.calls
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var table: Room
    private var scene: ActivityScenario<MainActivity>? = null
    private val page get() = rule.activity

    @Before fun setUp() {
        relay = Relay()
        rule.holds("the engine is there") { e.ready.value }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); other = relay.join("Contact", "contact_one"); befriend(app.phone, other); e.save { it.copy(introDone = true) } }
        table = rule.work { other.e.net().createRoom("beads") }
    }
    @After fun tearDown() { rule.mainClock.autoAdvance = true; calls.now.value = null; scene?.close(); other.close(); app.phone.close(); relay.close() }

    private fun toTheTable() = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("open:game/${table.id}"))

    /** A call with somebody who has asked this person to the table. */
    private fun asked(): Call {
        val c = Call("c1", other.id, false, true, e.me.value!!.id, "Contact", null, e.now(), true)
        c.seats += Seat(other.id, "Contact", null).also { it.place = Place.ON; it.device = 1 }
        c.stage = Stage.ON; c.since = SystemClock.elapsedRealtime()
        c.table = TableAsk(table.id, table.secret, table.kind, "Contact", false, false, other.id)
        app.mainExecutor.execute { calls.now.value = c }
        rule.waitForIdle()
        return c
    }
    private fun sitDown() = rule.work { app.graph.tables.join(table.id, table.secret) }

    /**
     * What is seen after the way to the table was opened: only the table, frame by frame. The window is held meanwhile ([MainActivity.held]), for a
     * few seconds at most: the pages have four pictures to get there, less than a tenth of a second. Here the clock runs ahead while nothing happens, so the
     * end of the holding says nothing.
     */
    private fun straight(what: String, go: () -> Unit) {
        rule.waitForIdle(); rule.mainClock.autoAdvance = false
        var held = false; rule.runOnUiThread { go(); held = page.held }
        for (n in 1..20) {
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            val w = rule.words()
            if (held && n <= 4) continue // the page of the call is still what one sees: the table comes with the second, what stood here goes in the two after it
            assertTrue("$what, picture $n: the table is not there: $w", "Waiting for the host to start." in w)
            assertFalse("$what, picture $n: the page of games: $w", "START A GAME" in w)
            assertFalse("$what, picture $n: the chats: $w", "(New chat)" in w || "Search chats" in w)
        }
        rule.mainClock.autoAdvance = true
        val on = page.nav!!
        assertEquals(table.id, (on.stack.last() as Page.Game).room)
        rule.runOnUiThread { on.back() }; rule.waitForIdle()
        assertEquals("back leads to the page of games, as from a game chosen there", listOf<Any>(Page.Home), on.stack.toList())
        rule.see("START A GAME")
    }
    private fun deliver(i: Intent) { val began = page.intent; InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(page, i); page.intent = began } // see Rule.arrives

    /** From the page of the call: the app stood on the list of chats behind it. */
    @Test fun fromTheCallOverTheListOfChats() { rule.see("Chats"); sitDown(); straight("over the chats") { deliver(toTheTable()) } }

    /** The app stood in a chat. */
    @Test fun fromTheCallOverAChat() {
        rule.see("Chats"); rule.runOnUiThread { page.nav!!.go(Page.Talk(other.id)) }; rule.waitForIdle()
        sitDown(); straight("over a chat") { deliver(toTheTable()) }
    }

    /** The app was not there at all: its first picture is the table. */
    @Test fun withTheAppNotRunning() {
        sitDown(); rule.activityRule.scenario.close(); rule.mainClock.autoAdvance = false; scene = ActivityScenario.launch(toTheTable())
        for (n in 1..14) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); val w = rule.words(); assertFalse("picture $n: $w", "START A GAME" in w || "(New chat)" in w || "Search chats" in w) }
        rule.mainClock.autoAdvance = true
        rule.see("Waiting for the host to start.")
    }

    /** With the lock of the app: first the lock, then the table, and nothing of the table before. */
    @Test fun withTheAppLocked() {
        rule.see("Chats"); sitDown()
        rule.runOnUiThread { app.graph.lock.shown.value = true }; rule.waitForIdle()
        rule.runOnUiThread { deliver(toTheTable()) }; rule.waitForIdle()
        assertFalse("nothing of it over the lock", "Waiting for the host to start." in rule.words())
        straight("after the lock") { app.graph.lock.open() }
    }

    /** "Join" on the line of the call at the top of a page: straight to the table, not by way of the page of the call. */
    @Test fun fromTheLineOfTheCall() {
        rule.see("Chats"); asked()
        rule.see("Contact wants to play Beadfall"); while (shadowOf(app).nextStartedActivity != null) Unit
        rule.tap("Join")
        var i: Intent? = null
        rule.holds("something opens") { i = i ?: shadowOf(app).nextStartedActivity ?: shadowOf(page).nextStartedActivity; i != null }
        assertEquals("not the page of the call", MainActivity::class.java.name, i!!.component!!.className)
        assertTrue("this person sits there", app.graph.tables.rooms.value[table.id]!!.you == 1)
        rule.holds("the call has sat down with them") { calls.now.value!!.atTable == table.id }
        straight("from the line") { deliver(i!!) }
    }

    /** "Join" in the notification: the app sits down itself, and says nothing in the notification that opens the table to others. */
    @Test fun fromTheNotification() {
        rule.see("Chats"); asked()
        rule.runOnUiThread { deliver(toTheTable()) }
        rule.see("Waiting for the host to start.")
        assertEquals(1, app.graph.tables.rooms.value[table.id]!!.you)
        assertEquals("the call is at the table", table.id, calls.now.value!!.atTable)
    }

    /** From an invitation in a chat and from the page of games: the page of the table comes as every page does, and back leads where it was opened. */
    @Test fun fromAChatAndFromThePageOfGames() {
        rule.see("Chats")
        rule.runOnUiThread { page.nav!!.go(Page.Talk(other.id)); page.nav!!.go(Page.Game(table.id, table.secret)) }
        rule.see("Waiting for the host to start."); rule.runOnUiThread { page.nav!!.back() }; rule.waitForIdle()
        assertEquals(Page.Talk(other.id), page.nav!!.stack.last())
        rule.runOnUiThread { page.nav!!.home(); page.nav!!.tab = Spot.PLAY }; rule.see("Beadfall")
        rule.runOnUiThread { page.nav!!.go(Page.Game(table.id)) }; rule.see("Waiting for the host to start.")
        rule.runOnUiThread { page.nav!!.back() }; rule.waitForIdle()
        assertEquals(listOf<Any>(Page.Home) to Spot.PLAY, page.nav!!.stack.toList() to page.nav!!.tab)
    }
}
