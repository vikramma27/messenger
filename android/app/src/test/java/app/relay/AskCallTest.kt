package app.relay

import android.Manifest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallBack
import app.relay.calls.Calls
import app.relay.calls.Stage
import app.relay.core.Online
import app.relay.core.Bond
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Member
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

/** Before a call the app asks whether to call: nothing rings and Android is asked for nothing before the yes, whichever way leads to the call. */
@RunWith(RobolectricTestRunner::class)
class AskCallTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val now get() = app.graph.calls.now
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { now.value = null; other.close(); app.phone.close(); relay.close() }

    private fun allowed() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
    private fun asked(words: String) { rule.see(words); rule.waitForIdle(); assertNull("nothing rings before the yes", now.value) }
    private fun there(words: String) = rule.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    private fun rings(chat: String, video: Boolean) = rule.holds("it rings") { now.value?.let { it.chat == chat && it.mine && it.video == video && it.stage != Stage.OVER } == true }
    private fun over() { rule.runOnUiThread { now.value = null }; rule.waitForIdle() }

    @Test fun fromTheChatItRingsOnlyAfterTheYes() {
        allowed(); rule.runOnUiThread { nav.talk(other.id) }
        for (video in listOf(false, true)) {
            val words = "${if (video) "Video" else "Voice"} call to Contact?"
            rule.tap(if (video) "Video call" else "Voice call"); asked(words)
            rule.tap("Not now"); rule.holds("the question is gone") { !there(words) }; assertNull("a no rings nobody", now.value)
            rule.tap(if (video) "Video call" else "Voice call"); asked(words)
            rule.tap("Call"); rings(other.id, video); assertFalse("the question is gone", there(words)); over()
        }
    }

    @Test fun withoutANetworkTheQuestionSaysSo() {
        allowed(); rule.runOnUiThread { nav.talk(other.id) }; rule.tap("Voice call"); rule.see("Voice call to Contact?"); rule.gone("not connected right now"); rule.tap("Not now")
        rule.work { e.wanted.value = false }; rule.holds("the line is closed") { e.online.value == Online.OFF }; rule.tap("Voice call"); rule.see("This phone is not connected right now"); assertNull(now.value)
    }

    /** Android's own question about the microphone comes after the yes, never before. */
    @Test fun androidIsAskedAfterTheYes() {
        rule.runOnUiThread { nav.talk(other.id) }
        rule.tap("Video call"); asked("Video call to Contact?")
        assertNull("no question of Android yet", shadowOf(rule.activity).lastRequestedPermission)
        rule.tap("Call"); rule.waitForIdle()
        rule.holds("now Android asks") { shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions?.toSet() == setOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) }
        assertNull(now.value)
    }

    /** Two quick touches on the button of the bar ask once; two on the yes ring once. */
    @Test fun aDoubleTouchCallsOnce() {
        allowed(); rule.runOnUiThread { nav.talk(other.id) }; rule.see("Voice call")
        val button = rule.onAllNodes((hasText("Voice call") or hasContentDescription("Voice call")) and hasClickAction()).onLast().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { button(); button() }; asked("Voice call to Contact?")
        assertEquals("one question", 1, rule.onAllNodes(hasText("Voice call to Contact?")).fetchSemanticsNodes().size)
        val yes = rule.onAllNodes(hasText("Call") and hasClickAction()).onLast().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { yes(); yes() }; rings(other.id, false)
        val first = now.value
        rule.waitForIdle(); assertEquals("the same call", first, now.value); assertFalse("no second question", there("Voice call to"))
    }

    @Test fun fromTheDetails() {
        allowed(); rule.runOnUiThread { nav.go(Page.Info(other.id)) }
        rule.tap("Call"); asked("Voice call to Contact?"); rule.tap("Not now"); rule.waitForIdle()
        rule.tap("Video"); asked("Video call to Contact?"); rule.tap("Call"); rings(other.id, true)
    }

    @Test fun fromTheCallsAndFromANewOne() {
        allowed(); rule.work { e.chats.saveCall(CallRow("x", other.id, other.id, false, true, e.now() - 60_000, 0, e.now() - 30_000, CallEnd.MISSED, true)) }
        rule.runOnUiThread { nav.tab = Spot.CALLS }
        rule.tap("Call back"); asked("Video call to Contact?"); rule.tap("Not now"); rule.waitForIdle()
        rule.tap("New call"); rule.see("@contact_one"); rule.tap("Voice call"); asked("Voice call to Contact?"); rule.tap("Call"); rings(other.id, false)
    }

    /** The note of a missed call opens the app; it, too, only asks. */
    @Test fun fromTheNoteOfAMissedCall() {
        allowed(); rule.arrives(CallBack.intent(app, other.id, true)); asked("Video call to Contact?")
        rule.tap("Call"); rings(other.id, true)
    }

    /** Somebody rings while the question stands: it goes, so that nobody says yes to a call by mistake while another one rings. */
    @Test fun aCallThatComesInTakesTheQuestionAway() {
        allowed(); rule.runOnUiThread { nav.talk(other.id) }; rule.tap("Voice call"); asked("Voice call to Contact?")
        rule.runOnUiThread { now.value = Call("in", other.id, false, false, other.id, "Contact", null, e.now(), false).also { it.stage = Stage.ASKING } }
        rule.holds("the question is gone") { !there("Voice call to Contact?") }
        assertEquals("in", now.value?.id)
    }

    /** A small group is asked for as one; in one larger than a call the choice of whom to ring is the yes. */
    @Test fun aGroupAndOneLargerThanACall() {
        allowed()
        val g = rule.work { e.chats.createGroup("Rope makers", listOf(other.id)) }
        rule.runOnUiThread { nav.talk(g) }; rule.tap("Voice call"); asked("Voice call to Rope makers?"); rule.see("It rings one person."); rule.tap("Call"); rings(g, false); over()
        rule.work { e.tx {
            put(Chat("big", ChatKind.GROUP, "Circle"))
            (1..Calls.PEOPLE).forEach { put(Contact("g$it", "Guest $it", bond = Bond.FRIEND)); put(Member("big", "g$it", false)) }
        } }
        rule.runOnUiThread { nav.home(); nav.talk("big") }; rule.tap("Voice call"); asked("Whom to ring"); assertFalse("one window, not two", there("Voice call to Circle?"))
        rule.tap("Guest 1"); rule.tap("Ring 1 person"); rings("big", false); assertFalse("the choice was the yes", there("Voice call to"))
    }

    /** From a table, too; its only other person is named. */
    @Test fun fromATable() {
        allowed(); rule.runOnUiThread { nav.go(Page.NewGame("beads", other.id)) }; rule.tap("Open a table")
        rule.holds("the table") { app.graph.tables.rooms.value.isNotEmpty() }
        val t = app.graph.tables.rooms.value.values.first()
        rule.work { other.e.net().joinRoom(t.id, t.secret) }
        rule.tap("Start the game"); rule.tap("Start without waiting"); rule.tap("Call the table"); asked("Voice call to Contact?"); rule.tap("Not now"); rule.waitForIdle()
        rule.tap("Video call the table"); asked("Video call to Contact?"); rule.tap("Call"); rings(other.id, true)
    }

    private fun looks(name: String) {
        allowed()
        val g = rule.work { e.tx { put(contact(other.id)!!.copy(name = "All who want to learn weaving")) }; e.chats.createGroup("Rope makers", listOf(other.id)) }
        for ((n, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) for ((who, video) in listOf(other.id to false, g to true)) {
            rule.work { e.save { it.copy(theme = t) } }
            rule.runOnUiThread { nav.home(); nav.talk(who) }; rule.tap(if (video) "Video call" else "Voice call"); rule.see("call to"); rule.waitForIdle()
            rule.shot("askcall-$name-$n-${if (video) "group" else "one"}")
            assertTrue("read to its end", rule.uncut("call to")); assertTrue(rule.whole("Call")); assertTrue(rule.whole("Not now"))
            assertEquals("nothing is broken by it", emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
            rule.onAllNodes(hasText("Not now") and hasClickAction()).onLast().performClick(); rule.waitForIdle()
        }
    }
    @Test fun looks() = looks("plain")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun withTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")
}
