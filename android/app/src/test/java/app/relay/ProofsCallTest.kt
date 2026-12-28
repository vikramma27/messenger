package app.relay

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallScreen
import app.relay.calls.Place
import app.relay.calls.Route
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.Day
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** What the page of a running call says: how long it has run, and how good the connection is. */
@RunWith(RobolectricTestRunner::class)
class ProofsCallTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()

    @After fun tearDown() { app.phone.close() }

    private fun show(): Call {
        val c = Call("c1", "x", false, true, "x", "Contact", null, app.phone.e.now(), false)
        c.seats += Seat("x", "Contact", null).also { it.place = Place.ON; it.device = 1 }
        c.stage = Stage.ON
        ShadowSystemClock.advanceBy(Duration.ofSeconds(100)) // the clock of a test starts near nothing
        c.since = SystemClock.elapsedRealtime() - 64_000
        val acts = Acts(app.graph, app.graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(app.phone.e.settings.value.theme, 1f, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { CallScreen(c, false, false, {}, {}, {}) } } } }
        rule.waitForIdle()
        return c
    }

    /** 137: the time of the call, and it runs on. */
    @Test fun theCallShowsHowLongItHasRun() {
        show()
        rule.see("1:04")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        rule.mainClock.advanceTimeBy(1_500)
        rule.see("1:07")
    }

    /** The colour of a round button beside its sign. */
    private fun ground(says: String): Int {
        val at = rule.onNode((hasContentDescription(says) or hasText(says)) and hasClickAction()).fetchSemanticsNode().boundsInRoot; val d = rule.density.density
        val f = "build/shots/call-sound-${says.lowercase().replace(' ', '-')}.png"; captureScreenRoboImage(f)
        return android.graphics.BitmapFactory.decodeFile(f).getPixel((at.center.x - 16 * d).toInt(), (at.top + 14 * d).toInt())
    }

    /** Somebody spoke through Bluetooth, and the button looked switched off. It looks like "Mute" does when that is on, for each way but the phone's own ear piece. */
    @Test fun theSoundButtonIsLitWhileTheSoundGoesElsewhere() {
        show()
        val route = app.graph.calls.route
        val all = listOf(Route.Way("1", "Phone", Route.Kind.EARPIECE), Route.Way("2", "Loudspeaker", Route.Kind.SPEAKER), Route.Way("3", "Headphones", Route.Kind.BLUETOOTH), Route.Way("4", "Wired headset", Route.Kind.WIRED))
        rule.runOnUiThread { route.ways.value = all; route.now.value = all[0] }; rule.waitForIdle()
        val off = ground("Speaker"); assertEquals("not lit, like Mute that is off", ground("Mute"), off)
        for ((i, says) in listOf(1 to "Speaker on", 2 to "Bluetooth on", 3 to "Headset on")) {
            rule.runOnUiThread { route.now.value = all[i] }; rule.waitForIdle()
            val lit = ground(says); assertNotEquals(says, off, lit); assertEquals(says, Day.ink.toArgb(), lit)
        }
        rule.runOnUiThread { route.now.value = all[0] }; rule.waitForIdle()
        assertEquals("out again when the headset is taken off", off, ground("Speaker"))
        rule.runOnUiThread { route.now.value = null; route.ways.value = emptyList() }
    }

    /** 138: the line about the connection follows the connection. */
    @Test fun theCallSaysHowGoodTheConnectionIs() {
        val c = show()
        rule.see("Good connection · Encrypted")
        rule.runOnUiThread { c.seats[0].weak = true }
        rule.see("Weak connection")
        rule.gone("Good connection · Encrypted")
        rule.runOnUiThread { c.seats[0].weak = false; c.held = true }
        rule.see("On hold while another call is active") // the reason stands once, beside the way back
        rule.gone("Good connection"); rule.gone("Another call is active")
    }
}
