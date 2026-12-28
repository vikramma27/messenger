package app.relay

import android.Manifest
import android.content.Intent
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.CallBack
import app.relay.calls.Stage
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A missed call asks to be called back: in the chat, in the list of calls, and from outside the app. */
@RunWith(RobolectricTestRunner::class)
class CallBackTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var third: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        third = rule.work { relay.join("Guest", "guest_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other); befriend(app.phone, third) }
        rule.see("Chats")
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
    }
    @After fun tearDown() { app.graph.calls.now.value = null; other.close(); third.close(); app.phone.close(); relay.close() }

    private val me get() = e.me.value!!.id
    private fun missed(p: Phone, ago: Long = 3_600_000, video: Boolean = false) = CallRow("m-${p.id}-$ago", p.id, p.id, false, video, e.now() - ago, 0, e.now() - ago + 30_000, CallEnd.MISSED, true)
    private fun buttons(name: String) = rule.onAllNodes((hasText(name) or hasContentDescription(name)) and hasClickAction()).fetchSemanticsNodes(false).size
    /** The app asks first; after the yes it rings. */
    private fun rung(p: Phone, video: Boolean = false) {
        rule.see("${if (video) "Video" else "Voice"} call to"); assertNull("nothing rings before the yes", app.graph.calls.now.value); rule.tap("Call")
        rule.holds("the call goes out") { app.graph.calls.now.value?.let { it.chat == p.id && it.mine && it.video == video && it.stage != Stage.OVER } == true }
        rule.runOnUiThread { app.graph.calls.now.value = null }; rule.waitForIdle()
    }

    @Test fun fromTheChat() {
        rule.work { e.chats.saveCall(missed(other)); e.chats.saveCall(missed(other, 1_800_000).copy(id = "done", mine = true, answeredAt = e.now() - 1_700_000, endedAt = e.now() - 1_600_000, end = CallEnd.DONE)) }
        rule.runOnUiThread { nav.talk(other.id) }
        rule.see("Missed voice call"); rule.see("Call back"); rule.shot("callback-chat")
        assertEquals("only the missed one has the button", 1, rule.onAllNodes(hasText("Call back") and hasClickAction()).fetchSemanticsNodes().size)
        assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles())
        rule.tap("Call back"); rung(other)
    }

    /** Whom one cannot write to any more one cannot call back either. */
    @Test fun notWhereNobodyCanBeCalled() {
        val g = rule.work { e.chats.createGroup("Rope makers", listOf(other.id)).also { g -> e.chats.saveCall(missed(other).copy(id = "in-group", chat = g)) } }
        rule.runOnUiThread { nav.talk(g) }; rule.see("Call back")
        rule.work { e.chats.leave(g) }
        rule.holds("the button is gone with the group") { rule.onAllNodes(hasText("Call back")).fetchSemanticsNodes(false).isEmpty() }
        rule.see("Missed voice call")
    }

    @Test fun fromTheListOfCalls() {
        // Contact was missed and nobody called back; Guest was missed twice and called back in between and after.
        rule.work { e.chats.saveCall(missed(other, video = true)); e.chats.saveCall(missed(third, 9_000_000)); e.chats.saveCall(missed(third, 1_000_000).copy(id = "back", mine = true, caller = me, end = CallEnd.UNANSWERED)) }
        rule.runOnUiThread { nav.tab = Spot.CALLS }
        rule.see("Missed video call"); rule.see("Missed voice call"); rule.shot("callback-list")
        assertEquals("only who is still waited for", 1, buttons("Call back"))
        assertTrue("the others keep the plain sign", buttons("Voice call") >= 1)
        assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles())
        rule.tap("Call back"); rung(other, video = true)
    }

    /** The lines of the missed call that end in the middle of a word. */
    private fun broken(): List<String> = rule.onAllNodes(hasText("Missed", substring = true), useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n ->
        val all = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(all)
        all.flatMap { l -> val s = l.layoutInput.text.text; (0 until l.lineCount - 1).filter { val at = l.getLineEnd(it); s[at - 1].isLetter() && s[at].isLetter() }.map { s.substring(l.getLineStart(it), l.getLineEnd(it)) } }
    }

    private fun looks(name: String) {
        rule.work { e.chats.saveCall(missed(other)); e.chats.saveCall(missed(third, 5_000_000, true)) }
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }
            rule.runOnUiThread { nav.home(); nav.tab = Spot.CALLS }; rule.see("Calls cannot show")
            rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Missed voice call", substring = true)); rule.see("Missed voice call"); rule.shot("callback-list-$name-$n")
            assertTrue("the words are read to their end", rule.uncut("Missed voice call")); assertEquals(emptyList<String>(), rule.stumbles())
            rule.runOnUiThread { nav.talk(other.id) }; rule.see("Call back"); rule.shot("callback-chat-$name-$n"); assertEquals("no word is broken", emptyList<String>(), broken())
            assertTrue("the button is read to its end", rule.uncut("Call back")); assertEquals(emptyList<String>(), rule.stumbles())
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestPhoneWithTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")

    // ---- from outside, such as from the note of a missed call

    @Test fun fromOutside() {
        rule.work { e.chats.saveCall(missed(other)) }
        rule.arrives(CallBack.intent(app, other.id, false)); rung(other)
        rule.holds("the chat is in front") { (nav.stack.last() as? Page.Talk)?.chat == other.id }
    }

    /** Any app on the phone can start the page of the app: a call that opens the microphone is not theirs to begin. */
    @Test fun anotherAppCannotRing() {
        val ours = CallBack.intent(app, other.id, false)
        for (i in listOf(Intent(ours).apply { removeExtra("word") }, Intent(ours).putExtra("word", "guessed"), Intent(ours).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))) {
            assertNull(CallBack.from(app, i))
            rule.arrives(i); rule.waitForIdle()
            assertNull("nobody is rung", app.graph.calls.now.value)
        }
        assertEquals(Door.Call(other.id, false), CallBack.from(app, ours))
    }

    /** A hidden chat is opened first; whoever gives that up rings nobody. */
    @Test fun aHiddenChatIsOpenedFirst() {
        rule.work { app.graph.code.set("2580"); e.chats.change(other.id) { it.copy(locked = true) } }
        rule.arrives(CallBack.intent(app, other.id, false))
        rule.see("Open a hidden chat")
        assertNull("not before it is opened", app.graph.calls.now.value)
        assertFalse("the chat is not in front", nav.stack.any { it is Page.Talk })
    }

    @Test fun aChatThatIsGone() {
        rule.arrives(CallBack.intent(app, "nobody-with-this-number", false))
        rule.see("This chat is no longer on this phone.")
        assertNull(app.graph.calls.now.value)
    }
}
