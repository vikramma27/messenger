package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The film of a chat, on the real page with a clock that is moved by hand: pictures at several moments of each movement, by day and by night. */
@RunWith(RobolectricTestRunner::class)
class ChatFilmTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun filled() {
        rule.work {
            other.e.chats.send(me, "Are you coming on Saturday?"); until("first") { e.tx { latest(other.id, 9) }.any { it.message.body.startsWith("Are you") } }
            e.chats.send(other.id, "Yes! I take the early train."); e.chats.send(other.id, "Shall I bring the big tent or the small one?")
            until("mine") { other.e.tx { latest(me, 9) }.count { !it.message.mine } >= 2 }
            other.e.chats.send(me, "The big one. There will be five of us, and it may rain in the night."); until("last") { e.tx { latest(other.id, 9) }.any { it.message.body.startsWith("The big") } }
        }
    }
    private fun open(dark: Boolean, moving: Boolean = true) {
        rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        if (moving) { Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("The big one", 30)
        rule.work { other.e.chats.hereIAm(listOf(me)); until("both there") { other.e.live.value[me]?.online == true && e.live.value[other.id]?.online == true } }
        rule.waitForIdle()
    }
    private fun there(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    /** One frame after the other, with a little real time for what is stored and sent meanwhile. */
    private fun frames(ms: Int, real: Long = 12) { repeat((ms + 8) / 16) { rule.mainClock.advanceTimeByFrame(); Thread.sleep(real); rule.waitForIdle() } }
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError("not so: $what. There is: ${rule.words()}"); frames(16, 20) } }
    /** Pictures of the whole screen at these moments, counted from now. */
    private fun film(name: String, vararg at: Int) { var t = 0; at.forEach { m -> frames(m - t); t = m; captureScreenRoboImage("build/shots/film/$name-${"%04d".format(m)}.png") } }
    private fun side(dark: Boolean) = if (dark) "night" else "day"

    private fun sending(dark: Boolean) {
        filled(); open(dark)
        rule.write("Message", "Then I bring the big one, and the lamp for the evening"); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        captureScreenRoboImage("build/shots/film/1-send-${side(dark)}-before.png")
        rule.onNode(hasContentDescription("Send")).performClick()
        film("1-send-${side(dark)}", 48, 112, 192, 272, 352, 432, 528, 720, 1600)
        assertTrue(there("Then I bring the big one"))
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun sendingByDay() = sending(false)
    @Test fun sendingByNight() = sending(true)

    private fun arriving(dark: Boolean) {
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        rule.work { other.e.chats.send(me, "And bring the lamp, please. The one with the long cable, it is dark there behind the trees.") }
        until("it is there") { there("And bring the lamp") }
        film("2-arrive-${side(dark)}", 32, 112, 192, 272, 352, 480, 640)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun arrivingByDay() = arriving(false)
    @Test fun arrivingByNight() = arriving(true)
}
