package app.relay

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What one letter sets going in a chat, and how long the notices at the foot stand. */
@RunWith(RobolectricTestRunner::class)
@OptIn(InternalComposeTracingApi::class)
class TypingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    /** How often each part of the app's own pages was gone through while [on]. */
    private val gone = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var on = false

    @Before fun setUp() {
        relay = Relay(); other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = on
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { if (info.startsWith("app.relay.")) gone.merge(info.substringBefore(" ("), 1, Int::plus) }
            override fun traceEventEnd() = Unit
        })
    }
    @After fun tearDown() { on = false; Composer.setTracer(null); other.close(); bench.phone.close(); relay.close() }

    private fun type(s: String) = s.forEach { rule.onAllNodes(hasSetTextAction() and hasContentDescription("Message")).onLast().performTextInput(it.toString()); rule.waitForIdle() }

    /** A letter belongs to the field. The page with its messages, the key beside it and all else around it stay as they are; so does the page when the draft is written down. */
    @Test fun aLetterTouchesOnlyTheField() {
        rule.work { repeat(30) { e.chats.send(other.id, "Line $it") }; until("there") { e.dao.latest(other.id, 1).firstOrNull()?.message?.body == "Line 29" } }
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("Line 29")
        type("See you ther"); rule.mainClock.advanceTimeBy(6_000); rule.waitForIdle()
        gone.clear(); on = true
        type("e at the corner of the street")
        val quick = gone.toMap(); println("while typing: ${quick.entries.sortedByDescending { it.value }.take(30)}")
        rule.mainClock.advanceTimeBy(1_600)
        rule.work { until("the draft is kept") { e.dao.chat(other.id)!!.draft == "See you there at the corner of the street" } }
        rule.waitForIdle(); on = false
        println("with the draft: ${gone.entries.sortedByDescending { it.value }.take(30)}")
        fun times(all: Map<String, Int>, what: String) = all["app.relay.ui.$what"] ?: 0
        assertTrue("the counter hears nothing at all", quick.isNotEmpty() || gone.isNotEmpty() || run { gone.clear(); on = true; rule.runOnUiThread { nav.back() }; rule.waitForIdle(); gone.isNotEmpty() })
        for (part in listOf("Open", "Composer", "MainButton", "FormBar", "Suggested", "StickerHints")) assertTrue("$part was gone through ${times(quick, part)} times for 29 letters: $quick", times(quick, part) <= 2)
        val more = times(gone, "Open") - times(quick, "Open"); assertEquals("the whole page was gone through again when the draft was written: $gone", 0, more)
    }

    /** What the field sets going is not lost by it: the needle's key, the clock in the place of the camera, a name after "@", and all of it back again. */
    @Test fun whatStandsAroundTheFieldFollowsTheWords() {
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("Record a voice message"); rule.see("Camera")
        type("H"); rule.see("Send later"); assertFalse(rule.words().contains("Record a voice message")); assertFalse(rule.words().contains("Camera"))
        rule.write("Message", ""); rule.see("Record a voice message"); rule.see("Camera")
        val g = rule.work { e.chats.createGroup("Rowing", listOf(other.id)) }; rule.runOnUiThread { nav.home() }; rule.see("Status"); rule.runOnUiThread { nav.talk(g) }; rule.see("Record a voice message")
        type("@Con"); rule.tap("@contact_one"); rule.holds("the name is written") { rule.words().contains("@Contact ") }
        rule.tap("Send"); rule.work { until("it came") { other.text(g).any { it.body == "@Contact" } } }
    }

    /** Whoever leaves the app before the hand has rested finds the last letters again. */
    @Test fun leavingKeepsTheLastLetters() {
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("Message"); type("Half a wor")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.work { until("kept") { e.dao.chat(other.id)!!.draft == "Half a wor" } }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun after(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }

    /** "Deleted" with "Undo" goes by itself, and not before one could answer. */
    @Test fun aNoticeWithAButtonGoesByItself() {
        val me = e.me.value!!.id
        rule.work { e.chats.send(me, "Buy lamp oil") }
        rule.runOnUiThread { nav.talk(me) }; rule.see("Buy lamp oil"); val acts = rule.activity.acts!!
        rule.onAllNodes(hasContentDescription("You: Buy lamp oil", substring = true)).onLast().performTouchInput { longClick() }
        rule.tap("Delete"); rule.see("Delete this note?"); rule.tap("On all your devices"); rule.see("Deleted")
        after(4_500); rule.see("Undo")
        after(5_000); assertFalse("it still stands: ${rule.words()}", rule.words().contains("Undo")); assertEquals(null, acts.note)
        // What work is going on is said until that work is done, and what would be lost with the notice stands longer.
        rule.runOnUiThread { acts.say("Saving. A large file takes a while.", stays = true) }; after(30_000); rule.see("Saving. A large file"); rule.runOnUiThread { acts.clear() }
        rule.runOnUiThread { acts.say("It did not go.", "Try again", rests = 60_000) { } }; after(30_000); rule.see("Try again"); after(31_000); assertFalse(rule.words().contains("Try again"))
    }
}
