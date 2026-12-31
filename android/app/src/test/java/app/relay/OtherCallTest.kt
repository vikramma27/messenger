package app.relay

import android.media.AudioManager
import android.provider.Settings.Global
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Offers
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.OTHER_CALL
import app.relay.ui.Page
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "On another call": noticed on the one phone without knowing whose call it is, seen on the other wherever that person is seen, and asked before it is turned on. */
@RunWith(RobolectricTestRunner::class)
class OtherCallTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private val audio get() = bench.getSystemService(AudioManager::class.java)
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        quietRig(); relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
        rule.work { other.e.look(true); other.e.save { it.copy(inCall = true) } }
    }
    @After fun tearDown() { audio.mode = AudioManager.MODE_NORMAL; other.close(); bench.phone.close(); relay.close() }

    private fun hears() = (e.live.value[other.id]?.callUntil ?: 0) > e.now()
    private fun theyCall(on: Boolean) { other.e.calling.value = on; rule.work { until(if (on) "heard" else "over") { hears() == on } } }
    private fun gone(text: String) = rule.holds("$text has gone") { rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).isEmpty() }

    private fun everywhere(shots: String) {
        theyCall(true)
        rule.see(OTHER_CALL); rule.shot("other-call/$shots-list")
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        rule.see(OTHER_CALL); rule.shot("other-call/$shots-chat"); assertEquals(emptyList<String>(), rule.crooked())
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Info(other.id)) }; rule.see("on another call"); rule.shot("other-call/$shots-person")
        rule.runOnUiThread { rule.activity.nav!!.back() }; rule.see("Message")
        rule.tap("Voice call"); rule.see("They are on another call right now."); rule.shot("other-call/$shots-before"); rule.tap("Not now")
        theyCall(false); gone(OTHER_CALL)
    }
    @Test fun itStandsWhereverThePersonIsSeen() = everywhere("day")
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi", fontScale = 1.6f)
    @Test fun alsoOnASmallPhoneAtNight() = everywhere("small-night")

    /** The owner's wish: whoever puts our call on hold does it for another call, and that is said wherever they are seen, also while our call runs. */
    @Test fun whoPutsUsOnHoldIsOnAnotherCall() {
        val seat = app.relay.calls.Seat(other.id, "Contact", null).also { it.device = 1; it.place = app.relay.calls.Place.ON }
        val c = app.relay.calls.Call("c1", other.id, false, false, other.id, "Contact", null, e.now(), false).also { it.seats += seat; it.stage = app.relay.calls.Stage.ON }
        try {
            rule.runOnUiThread { bench.graph.calls.now.value = c; rule.activity.nav!!.talk(other.id) }; rule.see("Message"); gone("$OTHER_CALL. ")
            rule.runOnUiThread { seat.held = true }; rule.see("$OTHER_CALL. "); rule.shot("other-call/hold-chat"); assertEquals(emptyList<String>(), rule.crooked())
            rule.runOnUiThread { rule.activity.nav!!.home() }; rule.see(OTHER_CALL); rule.shot("other-call/hold-list")
            rule.runOnUiThread { seat.held = false }; gone(OTHER_CALL)
        } finally { rule.runOnUiThread { bench.graph.calls.now.value = null } }
    }

    /** Nobody said that it is over: the other phone has died. */
    @Test fun itRunsOutByItself() {
        theyCall(true); rule.see(OTHER_CALL)
        other.e.wanted.value = false
        rule.work { until("off") { other.e.online.value == app.relay.core.Online.OFF }; e.inCalls(mapOf(other.id to 1_500L)) }
        rule.see(OTHER_CALL); gone(OTHER_CALL)
    }

    /** The cords wind themselves on and let go again. */
    @Test fun itMoves() {
        Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle()
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        rule.mainClock.autoAdvance = false
        other.e.calling.value = true
        val end = System.currentTimeMillis() + 20_000; while (!hears() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("heard", hears())
        var at = 0
        for (t in listOf(200, 600, 1_100, 1_800, 3_000)) { while (at < t) { rule.mainClock.advanceTimeByFrame(); at += 16 }; captureNow("other-call/move-$t") }
        other.e.calling.value = false; while (hears() && System.currentTimeMillis() < end) Thread.sleep(20)
        repeat(20) { rule.mainClock.advanceTimeByFrame() }; captureNow("other-call/move-lets-go")
        repeat(80) { rule.mainClock.advanceTimeByFrame() }
        assertTrue("it has gone", rule.onAllNodes(hasContentDescription(OTHER_CALL, substring = true)).fetchSemanticsNodes(false).isEmpty())
        rule.mainClock.autoAdvance = true
    }
    private fun captureNow(name: String) = com.github.takahirom.roborazzi.captureScreenRoboImage("build/shots/$name.png")

    /** What Android says of its sound, and what follows from it. A voice message at the ear and a call that only rings are none. */
    @Test fun theOwnPhoneNotices() {
        audio.mode = AudioManager.MODE_IN_CALL
        rule.work { delay(3_000) }; assertFalse("not turned on", e.calling.value)
        rule.work { e.save { it.copy(inCall = true) } }
        rule.holds("an ordinary call") { e.calling.value }
        rule.work { until("the other phone hears it") { (other.e.live.value[me]?.callUntil ?: 0) > other.e.now() } }
        audio.mode = AudioManager.MODE_NORMAL; rule.holds("it is over") { !e.calling.value }
        audio.mode = AudioManager.MODE_RINGTONE; rule.work { delay(10_000) }; assertFalse("it only rings", e.calling.value)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION; rule.holds("the call of another app") { e.calling.value }
        rule.work { e.save { it.copy(presence = false) } }; rule.holds("hidden with the rest") { !e.calling.value }
    }

    /** Asked by itself, not on the first day; "Not now" leaves it off, a yes turns it on, and then nobody asks again. */
    @Test fun itIsAskedFirst() {
        rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle()
        assertTrue("not on the first day", rule.onAllNodes(hasText("Show when you are on a call?")).fetchSemanticsNodes(false).isEmpty())
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("privacy")) }; rule.see("On another call"); rule.shot("other-call/setting")
        rule.work { e.tx { put(app.relay.core.Kv("offers", """{"since":1000}""".encodeToByteArray())) } }
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.see("Show when you are on a call?"); rule.shot("other-call/question"); assertFalse(e.settings.value.inCall)
        rule.tap("Turn on"); rule.holds("on") { e.settings.value.inCall }
        rule.work { assertFalse("never again", e.offers.mayAsk(Offers.CALLS)) }
    }
}
