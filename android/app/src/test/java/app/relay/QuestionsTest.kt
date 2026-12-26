package app.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Ask
import app.relay.ui.LocalHaptics
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** All questions of the app hang in one frame: what they say is read to its end, on a phone that lies down and on the smallest one with the largest letters, too. */
@RunWith(RobolectricTestRunner::class)
class QuestionsTest {
    @get:Rule val rule = createComposeRule()
    private class Q(val title: String, val body: String, val yes: String, val no: String = "Cancel", val danger: Boolean = true)
    /** The ones that say most, with the longest names and numbers that can stand in them. */
    private val all = listOf(
        Q("Not everybody can come along yet", "A group can have more than 50 people once everybody in it has the newest app. Contact, Guest and 12 others still have an older one. One of your other phones also has an older one: update the app there and open it once.", "Send them the link", "Not now", false),
        Q("Before you record", "Some countries demand that you tell the others before you record a call. This app does not tell them: that is up to you. A recording stays on this phone.", "I have read this", "Not now", false),
        Q("12 files could not be confirmed in your Drive", "Only another phone of the chat can give a file back, while it still has it. Take them off all the same?", "Take off all the same", "Keep"),
        Q("Take 128 files off this phone?", "1.24 GB becomes free. The messages stay. What lies whole in your Google Drive comes back with a tap.", "Take off"),
        Q("The copy in your Google Drive is still there", "Google Drive could not be reached. Check the connection and try again. You can go on and remove it yourself: on Google Drive's page in a browser, open Settings, then Manage apps, and delete the hidden data of this app. Without your code nobody can read it.", "Delete the account anyway"),
        Q("The chats of another account are here", "This phone was signed out of the account they belong to. To keep them, go back and link this phone to that account again. To use another account here, they have to be erased first.", "Erase them"),
        Q("Restore from a backup?", "What cannot be opened is erased and the app closes. Open it again and choose “Restore from a backup”, with your backup file and its recovery key. A vault on this phone stays, behind its PIN.", "Erase and close"),
        Q("Replace the copy that is there?", "This Drive holds the chats of another account of this app. If you go on, they are deleted there for good. To keep them, choose another Google account.", "Replace it"),
        Q("Remove “The phone in the workshop”?", "It is signed out at once. It gets no new messages and does not try to connect any more. The chats on it stay there until they are erased on it, and it can be linked again.", "Remove"),
        Q("Delete 12 chats?", "The messages and files are erased on your devices. The other people keep theirs. Groups stay; leave them from the group's page.", "Delete"),
        Q("Make a new link?", "The old link stops working. Whoever asked already can still be let in.", "New link", danger = false),
    )
    private var now by mutableIntStateOf(0); private var night by mutableStateOf(false)

    private fun sight(n: SemanticsNode) = n.size.height > 0 && n.boundsInRoot.height >= n.size.height - 1
    private fun uncut(text: String): Boolean {
        val l = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n -> ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) } }
        return l.isNotEmpty() && l.all { x -> (0 until x.lineCount).none { x.isLineEllipsized(it) } }
    }

    /** [whole]: everything is in sight at once. Otherwise there is room to read, and the end comes in sight by scrolling. */
    private fun each(name: String, whole: Boolean) {
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { key(now) { all[now].let { q -> Ask(q.title, q.body, q.yes, q.danger, q.no, onNo = { }) { } } } } } } }
        for ((i, q) in all.withIndex()) {
            now = i; night = i % 2 == 1; rule.waitForIdle(); val where = "$name, ${q.title}"; captureScreenRoboImage("build/shots/questions/$name-$i.png")
            assertEquals(where, emptyList<String>(), stumblesIn(rule.onAllNodes(hasClickAction()).fetchSemanticsNodes(false)))
            for (b in listOf(q.yes, q.no)) { assertTrue("$where: the button $b", sight(rule.onNode(hasText(b) and hasClickAction()).fetchSemanticsNode())); assertTrue("$where: the words of $b", uncut(b)) }
            fun words() = rule.onNode(hasText(q.body), useUnmergedTree = true).fetchSemanticsNode()
            if (whole) { assertTrue("$where: all of it is in sight", sight(words())); assertTrue("$where: the title", sight(rule.onNode(hasText(q.title), useUnmergedTree = true).fetchSemanticsNode())) }
            else {
                val room = rule.onNode(hasScrollAction()); assertTrue("$where: there is room to read", room.fetchSemanticsNode().let { it.size.height / it.layoutInfo.density.density } >= 120f)
                room.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }; rule.waitForIdle()
                val n = words(); assertTrue("$where: the end of it comes in sight", n.positionInRoot.y + n.size.height <= n.boundsInRoot.bottom + 1 && n.boundsInRoot.height > 0)
                if (i < 3) captureScreenRoboImage("build/shots/questions/$name-$i-end.png")
            }
            assertTrue("$where: no dots", uncut(q.title) && uncut(q.body))
        }
    }

    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun lyingDown() = each("lying", true)
    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi") fun usual() = each("usual", true)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun onTheSmallestPhoneWithTheLargestLetters() = each("small-large", false)
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi", fontScale = 2f) fun lyingDownWithTheLargestLetters() = each("lying-large", false)

    /** A question that says more than the ones above is tried here, too. */
    @Test fun noQuestionSaysMoreThanTheOnesTriedHere() {
        val most = all.maxOf { it.body.length }; val asks = Regex("""(?<![A-Za-z])(Ask|Hanging)\("""); val text = Regex(""""(?:[^"\\]|\\.)*"""")
        val files = File("src/main/java").walk().filter { it.extension == "kt" }.toList(); var seen = 0
        for (f in files) f.readLines().forEachIndexed { i, l -> if (asks.containsMatchIn(l)) { seen++; text.findAll(l).forEach { assertTrue("${f.name}, line ${i + 1}: ${it.value}", it.value.length - 2 <= most) } } }
        assertTrue("the sources were read: $seen", seen > 30)
    }
}
