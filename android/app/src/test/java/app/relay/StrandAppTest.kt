package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Writes
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

/** The strand on the real pages: who writes is said once, it runs out by itself, and the thread becomes the message without a jump. */
@RunWith(RobolectricTestRunner::class)
class StrandAppTest {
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

    private fun talk() {
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        rule.work { other.e.chats.hereIAm(listOf(me)); until("both there") { other.e.live.value[me]?.online == true && e.live.value[other.id]?.online == true } }
    }
    /** Writes like a person, key after key, until it is seen here: a single sign may fall into the moment of a new connection. */
    private fun types(seen: String) = try {
        rule.waitUntil(20_000) {
            other.e.chats.typed(me)
            rule.onAllNodes(hasText(seen, substring = true) or hasContentDescription(seen, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
        }
    } catch (x: Throwable) {
        throw AssertionError("not seen: \"$seen\". Here ${e.online.value} ${e.live.value}, on screen ${bench.graph.visible.value}, there ${other.e.online.value} ${other.e.live.value}. There is: ${rule.words()}", x)
    }
    /**
     * The same with movement on. The thread moves for as long as somebody writes: waiting for a screen at rest would wait until they had
     * stopped, and never see it. So the clock goes on by hand from here, one frame after the other.
     */
    private fun typesWhileItMoves(seen: String) {
        rule.mainClock.autoAdvance = false
        val end = System.currentTimeMillis() + 20_000
        while (rule.onAllNodes(hasContentDescription(seen, substring = true)).fetchSemanticsNodes(false).isEmpty()) {
            if (System.currentTimeMillis() > end) throw AssertionError("not seen: \"$seen\". Here ${e.live.value}. There is: ${rule.words()}")
            other.e.chats.typed(me); rule.mainClock.advanceTimeByFrame(); Thread.sleep(10)
        }
    }
    private fun moving() { Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }
    private fun top(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).firstOrNull()?.boundsInRoot

    @Test fun whoWritesIsSaidOnceAndRunsOutByItself() {
        talk()
        types("Contact is typing")
        rule.see("typing…")
        rule.work { other.e.chats.making(me, Writes.VOICE) }
        rule.see("Contact is recording a voice message")
        rule.see("recording a voice message…")
        // Nothing more comes: the phone went away without a word. After the known time it is gone.
        rule.waitUntil(12_000) { rule.onAllNodes(hasContentDescription("Contact is", substring = true)).fetchSemanticsNodes(false).isEmpty() }
    }

    @Test fun theListShowsTheSmallStrand() {
        rule.work { other.e.chats.send(me, "hello there") }
        rule.see("hello there")
        talk(); rule.runOnUiThread { rule.activity.nav!!.back() }; rule.see("Chats")
        types("typing…")
    }

    @Test fun theThreadBecomesTheMessageWithoutAJump() {
        moving()
        rule.work { other.e.chats.send(me, "the first one") }
        talk()
        rule.see("the first one")
        typesWhileItMoves("Contact is typing")
        repeat(40) { rule.mainClock.advanceTimeByFrame() } // the row has grown
        val strand = rule.onAllNodes(hasContentDescription("Contact is typing", substring = true)).fetchSemanticsNodes().last().boundsInRoot
        val before = top("the first one")!!.top
        rule.work { other.e.chats.send(me, "and the second") }
        val tops = ArrayList<Float>()
        var frames = 0
        val end = System.currentTimeMillis() + 30_000
        while (frames < 60) {
            if (System.currentTimeMillis() > end) throw AssertionError("the message is not shown. There is: ${rule.words()}")
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            top("the first one")?.let { tops += it.top }
            if (top("and the second") != null) frames++ else Thread.sleep(10)
        }
        rule.mainClock.autoAdvance = true
        val d = rule.density.density
        val steps = tops.zipWithNext { a, b -> abs(b - a) }
        assertTrue("the message above never jumps: ${steps.max() / d} dp in one frame (from $before)", steps.max() < 14 * d)
        val second = top("and the second")!!
        assertTrue("the new message stands where the thread was: ${second.bottom} against ${strand.bottom}", abs(second.bottom - strand.bottom) < 28 * d)
        rule.gone("Contact is typing")
    }
}
