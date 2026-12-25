package app.relay

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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
}
