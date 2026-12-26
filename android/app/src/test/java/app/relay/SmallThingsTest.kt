package app.relay

import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.Poll
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Small things people know from other messengers: a poll that closes by itself and can be passed on, no pictures of hidden chats, a keyboard that learns nothing. */
@RunWith(RobolectricTestRunner::class)
class SmallThingsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Attach") }

    // ---- polls

    @Test fun aPollWithAnEnd() {
        talk(); rule.tap("Attach"); rule.tap("Poll"); rule.write("Question", "Which boat?"); rule.write("Choice 1", "The early one"); rule.write("Choice 2", "The late one")
        rule.see("Closes by itself"); rule.tap("In 1 hour"); rule.shot("poll-end-sheet"); assertEquals(emptyList<String>(), rule.stumbles()); rule.tap("Send")
        val m = rule.work { until("it arrives") { other.e.dao.latest(app.phone.id, 9).any { it.message.kind == MessageKind.POLL } }; other.e.dao.latest(app.phone.id, 9).first { it.message.kind == MessageKind.POLL }.message }
        assertTrue("the end goes along", "\"until\":" in m.extra)
        rule.see("Choose one, until"); rule.shot("poll-end-open")
    }

    /** Looked at while its time comes: it closes, and a touch chooses nothing any more. */
    @Test fun itClosesWhileOneLooks() {
        rule.work { other.e.chats.sendPoll(app.phone.id, Poll("Which boat?", listOf("The early one", "The late one"), until = other.e.now() + 6_000)); until("here") { e.dao.latest(other.id, 9).any { it.message.kind == MessageKind.POLL } } }
        talk(); rule.see("Which boat?"); rule.see("Closed", 40); rule.shot("poll-end-closed"); rule.see("No votes yet")
    }

    @Test fun aPollIsPassedOn() {
        val g = rule.work { val c = e.chats.createGroup("Rope makers", listOf(other.id)); other.e.chats.sendPoll(app.phone.id, Poll("Which boat?", listOf("The early one", "The late one"))); until("here") { e.dao.latest(other.id, 9).any { it.message.kind == MessageKind.POLL } }; c }
        val m = rule.work { e.dao.latest(other.id, 9).first { it.message.kind == MessageKind.POLL }.message }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Forward(listOf(m.guid))) }; rule.see("Forward to"); rule.tap("Rope makers"); rule.tap("Forward")
        rule.work { until("asked anew") { other.e.dao.latest(g, 9).any { it.message.kind == MessageKind.POLL && it.message.body == "Which boat?" } } }
    }

    private fun looks(name: String) {
        rule.work { other.e.chats.sendPoll(app.phone.id, Poll("Which boat?", listOf("The early one", "The late one"), until = other.e.now() + 7 * 24 * 3_600_000L)); until("here") { e.dao.latest(other.id, 9).any { it.message.kind == MessageKind.POLL } } }
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }; rule.runOnUiThread { rule.activity.nav!!.home() }; talk(); rule.see("Choose one, until"); rule.shot("poll-end-$name-$n"); rule.tap("Attach"); rule.tap("Poll"); rule.see("Question"); rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Closes by itself")); rule.see("Closes by itself"); rule.shot("poll-end-sheet-$name-$n")
            assertEquals(emptyList<String>(), rule.stumbles()); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")

    // ---- hidden chats

    private fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    /** In a hidden chat, and in what is opened out of it, Android takes no picture; elsewhere it may. */
    @Test fun nobodyTakesAPictureOfAHiddenChat() {
        val g = rule.work { val g = e.chats.send(other.id, "Between us"); e.chats.change(other.id) { it.copy(locked = true) }; g }
        assertEquals("the list", false, secure())
        talk(); rule.holds("the chat is covered") { secure() }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.MessageInfo(g)) }; rule.see("Details"); rule.holds("what lies over it is covered") { secure() }
        rule.runOnUiThread { rule.activity.nav!!.home() }; rule.holds("the list again") { !secure() }
        rule.work { e.chats.change(other.id) { it.copy(locked = false) } }; talk(); rule.holds("an ordinary chat") { !secure() }
    }

    // ---- the keyboard

    private fun View.writing(): View? = if (onCheckIsTextEditor()) this else (this as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { g.getChildAt(it).writing() } }
    private fun learns(): Boolean { val i = EditorInfo(); rule.runOnUiThread { rule.activity.window.decorView.writing()!!.onCreateInputConnection(i) }; return i.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0 }

    /** Not only in the line of a chat: names, search, everything that is typed. */
    @Test fun noFieldTeachesTheKeyboard() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Profile) }; rule.see("Local User")
        rule.onAllNodes(hasSetTextAction()).onFirst().performClick(); rule.holds("the keyboard is asked for") { rule.activity.window.decorView.writing() != null }
        assertEquals("it learns nothing", false, learns())
        rule.work { e.save { it.copy(privateKeyboard = false) } }; rule.waitForIdle()
        assertEquals("unless the person wants it", true, learns())
    }
}
