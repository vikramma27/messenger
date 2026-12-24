package app.relay

import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallScreen
import app.relay.calls.CallStrip
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.TableAsk
import app.relay.calls.veiled
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The call outside its page: the ask to a table on the line at the top and in the small window; whose call it is over a locked phone; the recent apps picture. */
@RunWith(RobolectricTestRunner::class)
class CallLooksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { app.graph.calls.now.value = null; b.close(); app.phone.close(); relay.close() }

    private fun call(stage: Stage = Stage.ON) = Call("c1", b.id, false, false, b.id, "Host", null, e.now(), false).also {
        it.seats += Seat(b.id, "Host", null); it.stage = stage; if (stage == Stage.ON) it.seats[0].place = Place.ON
    }

    private fun show(theme: Int, scale: Float = 1f, content: @Composable () -> Unit) {
        val acts = Acts(app.graph, app.graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { content() } } } }
        rule.waitForIdle()
    }

    @Test fun theAskOnTheLineAndInTheSmallWindow() {
        val c = call().also { it.table = TableAsk("room", "secret", "ludo", "Host", false, false, b.id) }
        app.graph.calls.now.value = c
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) {
            show(theme, scale) { Column { CallStrip(app.graph) } }
            rule.see("Host wants to play Homeward"); rule.see("Join"); rule.see("Not now")
            rule.shot("call-ask-line-$name")
            show(theme, scale) { Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } }
            rule.see("Asked to play")
            rule.shot("call-ask-small-$name")
        }
        c.table = null
        show(Theme.LIGHT) { Column { CallStrip(app.graph) } }
        rule.see("Host")
        assertFalse("the plain line again", rule.words().contains("wants to play"))
    }

    @Test fun aHiddenChatsCallOverALockedPhone() {
        rule.work { app.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        val c = call()
        assertTrue("a hidden chat over a locked phone", rule.work { app.graph.veiled(c, true) })
        assertFalse("unlocked it says whose", rule.work { app.graph.veiled(c, false) })
        c.veiled = true
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.see("Contact")
        assertFalse("no name on the page: ${rule.words()}", rule.words().contains("Host"))
        rule.shot("call-veiled")
        show(Theme.LIGHT) { Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } }
        assertFalse("no name in the small window: ${rule.words()}", rule.words().contains("Host"))
        c.veiled = false
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.see("Host")

        // an ordinary chat at "Nothing": only while it rings
        rule.work { e.chats.change(b.id) { it.copy(locked = false) }; e.save { it.copy(preview = Preview.NOTHING) } }
        assertTrue("ringing at Nothing", rule.work { app.graph.veiled(call(Stage.ASKING), true) })
        assertFalse("answered, the person knows whom they talk to", rule.work { app.graph.veiled(call(), true) })
    }

    /** A running video hides the buttons after four seconds. What was opened from them stays until the person closes it: it used to go with them. */
    @Test fun aSheetStaysOpenWhileTheVideoRuns() {
        val c = call().also { it.seats[0].device = 1; it.seats[0].camera = true; it.seats[0].picture = "picture of Host" }
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        fun later(ms: Long = 10_000) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
        fun shown(name: String) = rule.onAllNodes(hasText(name)).fetchSemanticsNodes(false).isNotEmpty()
        assertTrue("the video runs: ${rule.words()}", shown("End") && !shown("Waiting for the others"))
        later()
        assertFalse("the buttons step aside: ${rule.words()}", shown("End"))
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(center) }
        rule.tap("More"); rule.see("Play a game together")
        later()
        assertTrue("More is still open: ${rule.words()}", shown("Play a game together"))
        rule.tap("Play a game together"); rule.see("Play over the call")
        later()
        assertTrue("the games are still open: ${rule.words()}", shown("Play over the call"))
        rule.shot("call-games-over-video")
    }

    /** On hold, or asked to a table: the notice stands above who is called, never on it. The name used to lie under it. */
    private fun noticesAndName(look: String) {
        fun box(text: String) = rule.onAllNodes(hasText(text)).onFirst().fetchSemanticsNode().boundsInRoot
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) for (asked in listOf(false, true)) {
            val c = call().also { it.held = true; if (asked) it.table = TableAsk("room", "secret", "ludo", "Host", false, false, b.id) }
            show(theme, scale) { CallScreen(c, false, false, {}, {}) }
            rule.see("Back to this call")
            val at = "$look-$name-${if (asked) "asked" else "held"}"
            rule.shot("call-notice-$at")
            val notices = listOfNotNull("On hold while another call is active", "Back to this call", "Host has set a table: Homeward".takeIf { asked }, "Join".takeIf { asked }).map { it to box(it) }
            for (said in listOf("On hold", "Host", "Another call is active")) {
                val own = box(said)
                assertTrue("$at: \"$said\" is seen: $own", own.width > 0 && own.height > 0)
                for ((what, there) in notices) assertFalse("$at: \"$what\" $there lies on \"$said\" $own", there.overlaps(own))
                assertTrue("$at: \"$said\" $own is above the buttons ${box("End")}", own.bottom <= box("End").top)
            }
            // The cords end in a white disc under the face: without a face they go too, or the name stands white on white.
            fun tagged(tag: String) = rule.onAllNodes(hasTestTag(tag), true).fetchSemanticsNodes(false).firstOrNull()?.boundsInRoot
            val face = tagged("call-face")
            if (face == null) assertTrue("$at: a disc without a face lies under the words", tagged("call-cords") == null)
            else for (said in listOf("On hold", "Host", "Another call is active")) assertFalse("$at: the face $face lies under \"$said\" ${box(said)}", face.overlaps(box(said)))
        }
    }
    @Test fun aNoticeNeverCoversWhoIsCalled() = noticesAndName("tall")
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun aNoticeNeverCoversWhoIsCalledOnASmallPhone() = noticesAndName("small")
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun aNoticeNeverCoversWhoIsCalledLyingDown() = noticesAndName("flat")

    /** Android 8 to 12: with the app lock on, the window is secure while the app is away, and ordinary again on return. */
    @Config(sdk = [32])
    @Test fun theRecentAppsPictureHidesWithTheLock() {
        rule.work { e.save { it.copy(lock = true) } }
        fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        rule.waitForIdle()
        assertFalse("screenshots possible in the app", secure())
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        var away = false
        rule.activityRule.scenario.onActivity { away = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        assertTrue("secure while away", away)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertFalse("ordinary again", secure())
    }
}
