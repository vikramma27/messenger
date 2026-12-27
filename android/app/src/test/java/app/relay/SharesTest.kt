package app.relay

import android.content.Intent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.relay.core.Bond
import app.relay.core.Tx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What another app shares is never lost without a word: not when a second one comes meanwhile, not under a quick finger, not when it cannot go. */
class SharesTest : FilmBench() {
    private fun ready() { filled(); open(false); rule.mainClock.autoAdvance = false }
    private fun intent(text: String) = Intent(rule.activity, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    /** The page gets [i] from outside. The rule finds the page by its first intent, so it keeps that one. */
    private fun comes(i: Intent) = rule.runOnUiThread { val first = rule.activity.intent; InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(rule.activity, i); rule.activity.intent = first }
    private fun share(text: String) = comes(intent(text))
    /** Keeps the engine busy until the answer is called: nothing is written so long. [last]: done in the same step, before anything that waits. */
    private fun busy(last: Tx.() -> Unit = {}): () -> Unit {
        val began = CountDownLatch(1); val go = CountDownLatch(1)
        kotlin.concurrent.thread { kotlinx.coroutines.runBlocking { e.tx { began.countDown(); go.await(60, TimeUnit.SECONDS); last() } } }
        assertTrue(began.await(10, TimeUnit.SECONDS)); return { go.countDown() }
    }
    private val row get() = rule.onNode(hasText("Contact") and hasClickAction())
    private val send get() = rule.onNode(hasText("Send") and hasClickAction())
    private fun shown(text: String) = rule.onAllNodes(hasSetTextAction() and hasText(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    private fun page(text: String) = waits("the page for $text") { there("Send to") && shown(text) }
    private fun count(text: String) = rule.work { e.tx { latest(other.id, 40) }.count { it.message.body == text } }
    private fun rests() { rule.mainClock.autoAdvance = true; rule.waitForIdle() }

    @Test fun aSecondTextThatComesWhileTheFirstIsBeingSentKeepsItsPage() {
        ready(); share("the first text"); page("the first text"); frames(500); row.performClick(); frames(64); assertTrue(there("Chosen"))
        val go = busy(); send.performClick(); frames(100)
        share("the second text"); page("the second text"); frames(500); row.performClick(); frames(64); assertTrue(there("Chosen"))
        go(); val end = System.currentTimeMillis() + 10_000; while (count("the first text") == 0 && System.currentTimeMillis() < end) frames(16, 20); frames(800)
        assertEquals("the first one went", 1, count("the first text"))
        assertTrue("the second one still waits for its Send. There is: ${rule.words()}", there("Send to") && shown("the second text") && there("Chosen"))
        send.performClick(); waits("the second one went too") { count("the second text") == 1 }; frames(600); rests()
    }
    /** Another app shares more files than are taken at once: the person is told in the app's own words, over the page that opens. */
    @Test fun sharedFilesAboveTheMostAreNotLeftOutSilently() {
        ready(); val all = ArrayList((1..31).map { android.net.Uri.parse("content://other.app/f$it") })
        comes(Intent(rule.activity, MainActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, all))
        waits("it is told") { there("Only the first 30 of 31 files were taken.") }; rests()
    }
    @Test fun aSecondTextThatComesInTheMomentTheFirstDoorClosesIsNotForgotten() {
        ready(); val go = busy()
        comes(Intent(rule.activity, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse("open:chat/${other.id}")))
        frames(64) // the way to the chat waits for the engine
        share("the second text"); go(); Thread.sleep(400); rule.waitForIdle() // it ends before the page has drawn again
        page("the second text"); rests()
    }
    @Test fun sendPressedTwiceSendsOnce() {
        ready(); share("only once"); page("only once"); frames(500); row.performClick(); frames(64)
        val go = busy(); val b = send; b.performTouchInput { down(center); up() }; b.performTouchInput { down(center); up() }; frames(48); go()
        waits("it went") { count("only once") > 0 }; frames(1_000); assertEquals(1, count("only once")); rests()
    }
    @Test fun aTapWhileThePageStillMovesChooses() {
        ready()
        for (ms in listOf(32, 96, 160, 240, 320)) {
            share("after $ms"); val rows = rule.onAllNodes(hasText("Contact") and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)) // the title of the chat that leaves says "Contact" too
            waits("the row is there") { rows.fetchSemanticsNodes(false).isNotEmpty() }
            frames(ms); rows.onFirst().performTouchInput { down(center); up() }; frames(700)
            assertTrue("touched $ms ms after it came: ${rule.words()}", there("Chosen")); send.performClick(); waits("it went") { count("after $ms") == 1 }; frames(600)
        }
        rests()
    }
    @Test fun aTextThatCannotGoWhileAnotherPageIsOpenIsNotGone() {
        ready(); share("the first text"); page("the first text"); frames(500); row.performClick(); frames(64)
        val go = busy { put(contact(other.id)!!.copy(bond = Bond.STRANGER)) } // the other one ends the connection in this very moment
        send.performClick(); frames(100); share("the second text"); page("the second text"); frames(400); go()
        waits("it is told, with a way back") { there("Open it again") }; assertTrue("the second one keeps its page", shown("the second text")); assertEquals(0, count("the first text"))
        rule.work { e.tx { put(contact(other.id)!!.copy(bond = Bond.FRIEND)) } }; rule.onNode(hasText("Open it again")).performClick()
        page("the first text"); rests()
    }
    // ---- the same for other work that ends late: it leads nowhere when another page is in front by then

    private fun tick() = rule.onAllNodes(hasText("Contact") and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    /** Something is shared while the engine still works; then the work ends. */
    private fun meanwhile(press: () -> Unit, done: () -> Boolean) {
        val go = busy(); press(); frames(100); share("the second text"); page("the second text"); frames(500); go()
        waits("the work is done") { done() }; frames(1_000)
        assertTrue("the page that came meanwhile stays. There is: ${rule.words()}", there("Send to") && shown("the second text")); rests()
    }
    @Test fun forwardingThatEndsLateDoesNotTakeThePageThatCameMeanwhile() {
        ready(); val guid = rule.work { stored("Yes!").guid }; rule.runOnUiThread { rule.activity.nav!!.go(app.relay.ui.Page.Forward(listOf(guid))) }
        waits("the page to forward") { there("Forward to") }; frames(500); tick(); frames(64)
        meanwhile({ rule.onNode(hasText("Forward") and hasClickAction()).performClick() }) { count("Yes! I take the early train.") == 2 }
    }
    @Test fun aGroupThatIsMadeLateDoesNotTakeThePageThatCameMeanwhile() {
        ready(); rule.runOnUiThread { rule.activity.nav!!.go(app.relay.ui.Page.NewGroup()) }
        waits("the page of a new group") { there("New group") }; frames(500); rule.onNode(hasSetTextAction() and hasContentDescription("Name")).performTextReplacement("Weekend"); frames(64) // by its name: the page before it may still be sliding away
        waits("the people are there") { rule.onAllNodes(hasText("Contact") and hasClickAction()).fetchSemanticsNodes(false).isNotEmpty() }; row.performSemanticsAction(SemanticsActions.OnClick); frames(64)
        meanwhile({ rule.onNode(hasText("Create") and hasClickAction()).performClick() }) { rule.work { e.tx { chats() }.any { it.title == "Weekend" } } }
    }
}
