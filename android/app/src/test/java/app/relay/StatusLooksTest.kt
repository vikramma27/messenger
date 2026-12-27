package app.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.Making
import app.relay.ui.MyPart
import app.relay.ui.StatusActs
import app.relay.ui.StatusBoard
import app.relay.ui.StatusBoardState
import app.relay.ui.StatusCard
import app.relay.ui.TopBar
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The status place drawn from hand-written cards, at 360 and 412 dp, day and night: pictures in build/shots/status. */
@RunWith(RobolectricTestRunner::class)
class StatusLooksTest {
    @get:Rule val rule = createComposeRule()

    private val hour = 3_600_000L
    private val now = System.currentTimeMillis()
    private fun video(millis: Long) = FileRow(id = 7, message = "", kind = FileKind.VIDEO, mime = "video/mp4", size = 1, key = "", hash = "h", millis = millis)
    private val people = listOf(
        StatusCard("c1", "Contact", null, 3, 2, now - hour, false, "Morning by the river", 2),
        StatusCard("c2", "Guest with a rather long name that does not fit on one line at all", null, 1, 1, now - 2 * hour, false, file = video(75_000)),
        StatusCard("c3", "Host", null, 2, 0, now - 5 * hour, false, "Seen already", 4),
        StatusCard("c4", "Player", null, 1, 1, now - 3 * hour, true, "Muted one", 1),
    )
    private val mine = listOf(MyPart("m1", "Hello", 3, null, 4, 2, false), MyPart("m2", "", 0, video(60_000), 0, 0, true))

    private fun draw(s: StatusBoardState, night: Boolean, acts: StatusActs = StatusActs()) {
        rule.setContent {
            AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) {
                CompositionLocalProvider(LocalHaptics provides false) {
                    Box(Modifier.fillMaxSize().background(Ui.c.bg)) { StatusBoard(s, acts, head = { TopBar("Status", line = it) }) }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shoot(name: String, s: StatusBoardState, night: Boolean) { draw(s, night); captureScreenRoboImage("build/shots/status/$name-${if (night) "night" else "day"}.png") }

    private val me = app.relay.ui.PersonFace("me", "Local User", null)
    private val seen = listOf(app.relay.core.Contact("c1", name = "Contact"), app.relay.core.Contact("c3", name = "Host"), app.relay.core.Contact("c5", name = "Guest"), app.relay.core.Contact("c6", name = "Player"), app.relay.core.Contact("c7", name = "Player two"))
    private val ring = app.relay.ui.MyRing(2, now - hour, now + 14 * hour, now, viewers = seen, news = true)
    private val full = StatusBoardState(mine, listOf(Making("k", 0.4f, 2)), people, "All contacts except 1", 0, me, ring)
    private val upNoTrouble = StatusBoardState(listOf(MyPart("m1", "Hello", 3, null, 5, 2, false)), emptyList(), people, "All contacts", 0, me, ring)
    private val nothing = StatusBoardState(emptyList(), emptyList(), people, "All contacts", 0, me, null)

    @Config(qualifiers = "w360dp-h1400dp-xhdpi") @Test fun everythingAt360Day() {
        shoot("360-all", full, false)
        rule.onNode(hasText("NEW")).assertExists(); rule.onNode(hasText("SEEN")).assertExists()
        rule.onNode(hasText("Muted")).assertExists()
        assertTrue("muted people are folded in", rule.onAllNodes(hasContentDescription("Player", substring = true)).fetchSemanticsNodes().isEmpty())
        rule.onNode(hasContentDescription("video 01:15", substring = true)).assertExists()
        rule.onNode(hasText("Sending, 2 parts left")).assertExists()
        rule.onNode(hasContentDescription("not sent", substring = true)).assertExists()
    }
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi") @Test fun everythingAt360Night() = shoot("360-all", full, true)
    @Config(qualifiers = "w412dp-h900dp-xxhdpi") @Test fun everythingAt412Day() = shoot("412-all", full, false)
    @Config(qualifiers = "w412dp-h900dp-night-xxhdpi") @Test fun everythingAt412Night() = shoot("412-all", full, true)
    @Config(qualifiers = "w360dp-h800dp-xhdpi") @Test fun emptyDay() {
        shoot("360-empty", StatusBoardState(emptyList(), emptyList(), emptyList(), "All contacts"), false)
        rule.onNode(hasText("Nothing from your contacts yet")).assertExists()
        rule.onNode(hasText("Add a photo, a video or some words", substring = true)).assertExists()
    }
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi") @Test fun emptyNight() = shoot("360-empty", StatusBoardState(emptyList(), emptyList(), emptyList(), "All contacts"), true)

    /** On the small paper of a part no word is broken in two: "mornin / g" was. */
    @Config(qualifiers = "w360dp-h800dp-xhdpi") @Test fun noWordOfAStatusIsBrokenInTwo() {
        val words = listOf("Good morning by the riverside", "Congratulations everybody", "Hi")
        shoot("360-words", StatusBoardState(words.mapIndexed { i, w -> MyPart("w$i", w, i, null, 0, 0, false) }, emptyList(), words.mapIndexed { i, w -> StatusCard("x$i", "Contact", null, 1, 1, now - hour, false, w, i) }, "All contacts", 0, me, null), false)
        for (w in words) for (n in rule.onAllNodes(hasText(w), useUnmergedTree = true).fetchSemanticsNodes()) {
            val out = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(out); val l = out.single()
            for (i in 0 until l.lineCount - 1) { val end = l.getLineEnd(i); assertTrue("\"$w\" is broken after \"${w.take(end)}\"", end >= w.length || w[end - 1] == ' ' || w[end] == ' ') }
        }
    }

    @Config(qualifiers = "w360dp-h1400dp-xhdpi") @Test fun mutedUnfoldAndActions() {
        var opened = ""; var muted = ""
        draw(full, false, StatusActs(open = { opened = it }, mute = { id, on -> if (on) muted = id }))
        rule.onNode(hasText("Muted")).performClickAction()
        rule.onNode(hasContentDescription("Player", substring = true)).assertExists()
        rule.onNode(hasContentDescription("Contact, 2 new", substring = true)).performClickAction()
        assertEquals("c1", opened)
        rule.onNode(hasContentDescription("Contact, 2 new", substring = true)).performA11yAction("Mute their status")
        assertEquals("c1", muted)
        captureScreenRoboImage("build/shots/status/360-muted-open-day.png")
    }

    @Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f) @Test fun largeText() {
        shoot("360-large-text", full, false)
        // The three ways to add stand in one row, whatever the size of the text, and there is no fourth.
        val tops = listOf("Camera", "Gallery", "Words").map { rule.onNode(hasContentDescription(it) and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNode().boundsInRoot }
        assertEquals("one row", 1, tops.map { it.top }.distinct().size)
        assertTrue("all inside the screen", tops.all { it.right <= rule.onRoot().fetchSemanticsNode().boundsInRoot.right + 0.5f })
        assertTrue(rule.onAllNodes(hasText("Viewers")).fetchSemanticsNodes().isEmpty())
    }

    /** Who saw it belongs to the status itself: "Seen by 5" with the faces, a touch to the list. */
    @Config(qualifiers = "w360dp-h1400dp-xhdpi") @Test fun seenByWithTheFaces() {
        var asked = false
        draw(upNoTrouble, false, StatusActs(seenBy = { asked = true }))
        rule.onNode(hasText("Seen by 5")).assertExists()
        rule.onNode(hasText("2 reactions"), useUnmergedTree = true).assertExists() // without a dot before it: with large letters it stands on a line of its own
        rule.onNode(hasContentDescription("Seen by 5: Contact and Host and 3 more", substring = true)).performClickAction()
        assertTrue(asked)
        captureScreenRoboImage("build/shots/status/360-seen-by-day.png")
    }

    /** Nothing jumps when the first part goes up or the last one ends: my piece keeps its height. */
    @Config(qualifiers = "w360dp-h1400dp-xhdpi") @Test fun myPieceKeepsItsSize() {
        var s by androidx.compose.runtime.mutableStateOf(nothing)
        rule.setContent { AppTheme(Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { StatusBoard(s, StatusActs(), head = { TopBar("Status", line = it) }) } } } }
        val empty = rule.onNode(androidx.compose.ui.test.hasTestTag("my-status")).fetchSemanticsNode().boundsInRoot
        captureScreenRoboImage("build/shots/status/360-mine-empty-day.png")
        s = upNoTrouble; rule.waitForIdle()
        val up = rule.onNode(androidx.compose.ui.test.hasTestTag("my-status")).fetchSemanticsNode().boundsInRoot
        assertEquals("same height with and without a status", empty.height, up.height, 0.5f)
    }

    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun tablet() = shoot("tablet", full, false)
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi", fontScale = 2f) @Test fun largeTextNight() = shoot("360-large-text", full, true)
    @Config(qualifiers = "w800dp-h360dp-xhdpi") @Test fun landscape() = shoot("landscape", full, false)
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.performClickAction() = performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
private fun androidx.compose.ui.test.SemanticsNodeInteraction.performA11yAction(label: String) {
    performCustomAccessibilityActionWithLabel(label)
}
