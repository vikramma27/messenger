package app.relay

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import app.relay.core.until
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** The needle of the key that sends, in the real chat and in movement: it stirs, draws back, shoots out, comes in again, and is the hand of a clock. */
class SendNeedleTest : FilmBench() {
    @Before fun withAScreen() { screen = Screen() }
    @After fun runs() { rule.mainClock.autoAdvance = true }
    private fun key() = rule.onAllNodes(hasContentDescription("Send") and hasClickAction()).onLast()
    private fun taps() { val go = key().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!; rule.runOnUiThread { go() } }
    private fun begins(dark: Boolean = false) { filled(); open(dark); rule.mainClock.autoAdvance = false }
    private fun shows(name: String) = captureScreenRoboImage("build/shots/needle/$name.png")
    private suspend fun kept(text: String) = e.tx { latest(other.id, 20) }.count { it.message.mine && it.message.body == text }

    /** What the lead shows: every state, and the frames of one sending. */
    private fun states(name: String, dark: Boolean) {
        begins(dark); val n = "$name-${side(dark)}"
        shows("$n-1-microphone")
        rule.write("Message", "Then"); frames(130); shows("$n-2-comes"); frames(700); shows("$n-3-oneword")
        rule.write("Message", "Then I bring the big one"); frames(600); shows("$n-4-breathes-a"); frames(1_100); shows("$n-4-breathes-b"); frames(2_400); shows("$n-5-rests")
        key().performTouchInput { down(center) }; frames(240); shows("$n-6-pressed")
        key().performTouchInput { up() }
        var t = 0; for (m in listOf(48, 96, 144, 208, 288, 384, 480, 592, 720, 880, 1_300)) { frames(m - t); t = m; shows("$n-7-sends-${"%04d".format(m)}") }
        assertTrue(there("Then I bring the big one")); assertTrue(there("Record a voice message"))
        rule.write("Message", "One line\nand another\nand a third one\nand a fourth\nand a fifth"); frames(4_000); shows("$n-8-five")
        key().performTouchInput { down(center) }; frames(760); shows("$n-9-clock"); key().performTouchInput { up() }; frames(900)
        assertTrue("the time is asked for", there("In 1 hour"))
    }
    @Test fun byDay() = states("plain", false)
    @Test fun byNight() = states("plain", true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheNarrowestWithTheLargestText() = states("small-large", false)

    /** Nothing waits for the needle: two are sent within a tenth of a second, and each goes once. */
    @Test fun oneAfterTheOtherAtOnce() {
        begins(); rule.write("Message", "The first of two"); frames(32); taps(); frames(64)
        assertFalse("the field is empty at once", there("Send later"))
        rule.write("Message", "The second of two"); frames(32); taps(); frames(1_600)
        rule.work { until("both are messages") { kept("The first of two") == 1 && kept("The second of two") == 1 } }
        rule.write("Message", "A third one"); frames(600); assertTrue("the key is ready", there("Send"))
    }

    private fun picture(): Bitmap = key().fetchSemanticsNode().boundsInRoot.let { r -> Bitmap.createBitmap(look(), r.left.toInt(), r.top.toInt(), r.width.toInt(), r.height.toInt()) }
    /** The thread stirs after the last letter and then lies still: a page that nobody touches costs nothing. */
    @Test fun theThreadComesToRest() {
        begins(); rule.write("Message", "Are you there"); frames(700); val rest = picture(); frames(500); assertTrue("not between two words", rest.sameAs(picture())); frames(1_000); val a = picture(); frames(500)
        assertFalse("it stirs", a.sameAs(picture())); frames(3_600); val b = picture(); frames(500); assertTrue("and lies still", b.sameAs(picture()))
    }

    @Test fun heldItIsAClock() {
        begins(); rule.write("Message", "Good morning"); frames(700)
        val hold = key().fetchSemanticsNode().config[SemanticsActions.OnLongClick]; assertEquals("Send later", hold.label)
        rule.runOnUiThread { hold.action!!() }; frames(260); assertFalse("first the hand goes round", there("In 1 hour"))
        frames(900); assertTrue("then the time is asked for", there("In 1 hour"))
        assertEquals("nothing was sent", 0, rule.work { kept("Good morning") })
    }
}
