package app.relay

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallActivity
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Leaving the app from a game table during a video call: the other person stays in sight in a small window, as from the call page. */
@RunWith(RobolectricTestRunner::class)
class SmallWindowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val calls get() = app.graph.calls
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var room: String

    @Before fun setUp() {
        relay = Relay()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); other = relay.join("Contact", "contact_one"); befriend(app.phone, other); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        room = rule.work { app.graph.tables.create("beads").id }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Game(room)) }
        rule.see("Start the game")
    }
    @After fun tearDown() { calls.now.value = null; other.close(); app.phone.close(); relay.close() }

    private fun until(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: ${rule.words()}", x) }

    private fun talk(video: Boolean): Call {
        val c = Call("c1", other.id, false, true, e.me.value!!.id, "Contact", null, e.now(), video)
        c.seats += Seat(other.id, "Contact", null).also { it.place = Place.ON; it.device = 1 }
        c.stage = Stage.ON
        c.since = SystemClock.elapsedRealtime()
        rule.runOnUiThread { calls.now.value = c }
        rule.waitForIdle()
        return c
    }

    /** What Android tells the page when its window becomes small, or large again. */
    private fun window(small: Boolean) { rule.runOnUiThread { rule.activity.onPictureInPictureModeChanged(small, Configuration(rule.activity.resources.configuration)) }; rule.waitForIdle() }
    private fun atTheTable() = app.graph.tables.rooms.value.getValue(room).let { it.you in it.here }

    @Test fun theOtherPersonStaysInSightAndTheTableIsLeftMeanwhile() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room && atTheTable() }
        assertNull(rule.activity.cover)
        window(true)
        assertNotNull("the small window shows the other person", rule.activity.cover)
        until("the others see that the table is not in sight") { !atTheTable() }
        assertEquals("the call goes on", c, calls.now.value)
        window(false)
        assertNull("the whole page is back", rule.activity.cover)
        until("and so is this person") { atTheTable() }
        rule.see("Start the game")
        window(true)
        assertNotNull(rule.activity.cover)
        rule.runOnUiThread { calls.now.value = null }
        rule.waitForIdle()
        assertNull("the call is over: nothing is left of the small window", rule.activity.cover)
    }

    /** From the call to its table: the call stays in sight until the table is drawn over it, and is gone then. Else an empty sheet would be seen between the two. */
    @Test fun theCallStaysInSightUntilTheTableCoversIt() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        rule.work { other.e.net().joinRoom(room, app.graph.tables.rooms.value.getValue(room).secret); app.graph.tables.load(room); app.graph.tables.begin(room, together = false) } // a game runs: there is a way back to it
        val ctl = Robolectric.buildActivity(CallActivity::class.java).setup()
        val page = ctl.get()
        until("the call page is in front") { c.atTable == null }
        rule.tap("Back to the table")
        until("on the way") { c.atTable == room }
        assertFalse("the table is not there yet", page.isFinishing)
        rule.runOnUiThread { ctl.pause().stop() }
        assertTrue("covered by the table: it goes", page.isFinishing)
        rule.runOnUiThread { ctl.destroy() }
        rule.waitForIdle()
        assertEquals("the call goes on at the table", room to c, c.atTable to calls.now.value)
    }

    /** On a slow phone the table takes longer than any time one could set: the call closed after four seconds, and black stood there until the table was drawn. */
    @Test fun theCallWaitsForATableThatComesLate() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        rule.work { other.e.net().joinRoom(room, app.graph.tables.rooms.value.getValue(room).secret); app.graph.tables.load(room); app.graph.tables.begin(room, together = false) }
        val ctl = Robolectric.buildActivity(CallActivity::class.java).setup()
        val page = ctl.get(); val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        until("the call page is in front") { c.atTable == null }
        rule.runOnUiThread { app.graph.tables.stands(room, false) } // its page is not drawn yet
        rule.tap("Back to the table")
        until("on the way") { c.atTable == room }
        clock.idleFor(java.time.Duration.ofSeconds(8))
        assertFalse("eight seconds later the table is still not there: the call stays", page.isFinishing)
        rule.runOnUiThread { app.graph.tables.stands(room, true) }
        clock.idleFor(java.time.Duration.ofSeconds(4))
        assertFalse("drawn, but Android does not show it yet", page.isFinishing)
        rule.runOnUiThread { ctl.pause().stop() }
        assertTrue("covered: it goes", page.isFinishing)
        rule.runOnUiThread { ctl.destroy() }
        rule.waitForIdle()
        assertEquals("the call goes on", c, calls.now.value)
    }

    /** On a divided screen nothing covers the page of the call: it goes when the table stands beside it. */
    @Test fun onADividedScreenTheCallGoesWhenTheTableStandsBesideIt() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        rule.work { other.e.net().joinRoom(room, app.graph.tables.rooms.value.getValue(room).secret); app.graph.tables.load(room); app.graph.tables.begin(room, together = false) }
        val ctl = Robolectric.buildActivity(CallActivity::class.java).setup()
        val page = ctl.get(); val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        org.robolectric.Shadows.shadowOf(page).setInMultiWindowMode(true)
        until("the call page is in front") { c.atTable == null }
        rule.runOnUiThread { app.graph.tables.stands(room, false) }
        rule.tap("Back to the table")
        until("on the way") { c.atTable == room }
        clock.idleFor(java.time.Duration.ofSeconds(8))
        assertFalse("not drawn yet", page.isFinishing)
        rule.runOnUiThread { app.graph.tables.stands(room, true) }
        clock.idleFor(java.time.Duration.ofSeconds(2))
        assertTrue(page.isFinishing)
        rule.runOnUiThread { ctl.pause().stop().destroy() }
        rule.waitForIdle()
        assertEquals("the call goes on", c, calls.now.value)
    }

    /** The table never came: the page of the call is an ordinary page again, and is not closed when it goes out of sight for another reason. */
    @Test fun aTableThatDoesNotComeLeavesTheCallWhereItWas() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        rule.work { other.e.net().joinRoom(room, app.graph.tables.rooms.value.getValue(room).secret); app.graph.tables.load(room); app.graph.tables.begin(room, together = false) }
        val ctl = Robolectric.buildActivity(CallActivity::class.java).setup()
        val page = ctl.get(); val clock = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        until("the call page is in front") { c.atTable == null }
        rule.runOnUiThread { app.graph.tables.stands(room, false) }
        rule.tap("Back to the table")
        until("on the way") { c.atTable == room }
        clock.idleFor(java.time.Duration.ofSeconds(40))
        assertFalse(page.isFinishing)
        rule.runOnUiThread { ctl.pause().stop() }
        assertFalse("out of sight, and still there to come back to", page.isFinishing)
        rule.runOnUiThread { ctl.destroy() }
        rule.waitForIdle()
        assertEquals("the call goes on", c, calls.now.value)
    }

    /** The call was made small, and the game is opened behind it: the same face stood in its tile and once more over the board. */
    @Test fun theSmallCallGoesWhenItsTableIsInSight() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        val ctl = Robolectric.buildActivity(CallActivity::class.java).setup()
        val page = ctl.get()
        until("the call page is in front") { c.atTable == null }
        rule.runOnUiThread { page.onPictureInPictureModeChanged(true, Configuration(page.resources.configuration)) }
        rule.waitForIdle()
        assertFalse("over a chat or another app it stays", page.isFinishing)
        rule.runOnUiThread { calls.sitAt(room); calls.watched = true } // what the table does when it comes into sight
        until("the small call is gone, the tile shows the person") { page.isFinishing }
        rule.runOnUiThread { ctl.pause().stop().destroy() }
        rule.waitForIdle()
        assertEquals("the call goes on", c, calls.now.value)
        assertEquals("at the table", room, c.atTable)
        assertTrue("and its voices are still followed for the rings", calls.watched)
    }

    /** At a table where nothing is played yet, or where the winner is told already, no game goes on. */
    @Test fun aCallThatEndsWhileNothingIsPlayedDoesNotPromiseAGame() {
        val c = talk(video = false)
        until("at the table") { c.atTable == room }
        rule.runOnUiThread { c.stage = Stage.OVER }
        until("it is said") { "Call ended" in rule.words() }
        assertFalse("${rule.words()}", "goes on" in rule.words())
    }

    /** The other way round: the table is small, and the call page is opened. */
    @Test fun theSmallTableGoesWhenTheCallPageIsInFront() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room && atTheTable() }
        window(true)
        assertNotNull(rule.activity.cover)
        rule.runOnUiThread { calls.sitAt(null); calls.watched = true } // what the call page does when it comes into sight
        rule.waitForIdle()
        assertNull("the person is seen once, on the call page", rule.activity.cover)
        assertTrue("the call page is still looked at", calls.watched)
        assertFalse("the table is not in sight", atTheTable())
    }

    /** As on the call page: without a picture of somebody else there is nothing to show over other apps. */
    @Test @Config(sdk = [30]) fun noSmallWindowFromTheTableWithoutAPictureOfTheOther() {
        val c = talk(video = true)
        until("at the table") { c.atTable == room }
        assertNull("their camera is off", rule.activity.taken)
        rule.runOnUiThread { c.seats[0].camera = true; c.seats[0].picture = "picture of Contact" }
        rule.waitForIdle()
        assertNotNull("they are seen", rule.activity.taken)
        rule.runOnUiThread { c.seats[0].camera = false }
        rule.waitForIdle()
        assertNull("their camera is off again", rule.activity.taken)
    }
}
