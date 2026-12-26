package app.relay

import android.provider.Settings.Global
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Choice
import app.relay.ui.Fab
import app.relay.ui.Menu
import app.relay.ui.MenuItem
import app.relay.ui.Say
import app.relay.ui.Sewing
import app.relay.ui.Stitched
import app.relay.ui.Strung
import app.relay.ui.StrungPart
import app.relay.ui.Tied
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The small things one takes hold of: the bead on its thread, the piece between two beads, marks, the thread of a progress, the menu. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class HandlesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var theme by mutableStateOf(Theme.LIGHT)
    @Before fun setUp() { Global.putFloat(rule.activity.contentResolver, Global.ANIMATOR_DURATION_SCALE, 0f) }
    private fun page(letters: Float = 1f, content: @Composable () -> Unit) { rule.setContent { AppTheme(theme, letters, false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { content() } } }; rule.waitForIdle() }
    private fun node(name: String) = rule.onAllNodes(hasContentDescription(name)).onLast()
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/handles/$name.png") }
    private fun there(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes(false).isNotEmpty()

    @Test fun theBeadIsPulledTouchedAndSetByAReader() {
        var v by mutableFloatStateOf(0f); var done = 0
        page { Strung(v, { v = it }, "Length", Modifier.padding(20.dp), 0f..100f) { done++ } }
        node("Length").performTouchInput { click(center) }; rule.waitForIdle(); assertEquals("a touch in the middle", 50f, v, 0.5f); assertEquals(1, done)
        node("Length").performTouchInput { down(center); repeat(6) { moveBy(Offset(-15.dp.toPx(), 0f)) } }; rule.waitForIdle(); assertEquals("not done while it is held", 1, done); assertTrue("$v", v in 15f..30f)
        node("Length").performTouchInput { repeat(20) { moveBy(Offset(-15.dp.toPx(), 0f)) }; up() }; rule.waitForIdle(); assertEquals("never below its beginning", 0f, v, 0f); assertEquals(2, done)
        rule.runOnUiThread { node("Length").fetchSemanticsNode().config[SemanticsActions.SetProgress].action!!(400f) }; rule.waitForIdle(); assertEquals("never above its end", 100f, v, 0f); assertEquals(3, done)
    }

    @Test fun withStepsItRestsOnlyOnThem() {
        var v by mutableFloatStateOf(1f); val seen = HashSet<Float>()
        page { Strung(v, { v = it; seen += it }, "Text size", Modifier.padding(20.dp), 0.85f..1.5f, 12, { "${Math.round(it * 100)} percent" }) }
        node("Text size").performTouchInput { down(center - Offset(100.dp.toPx(), 0f)); repeat(40) { moveBy(Offset(5.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertTrue("every value is a step of 5 percent: $seen", seen.size > 4 && seen.all { val k = (it - 0.85f) / 0.05f; kotlin.math.abs(k - Math.round(k)) < 0.01f })
        rule.runOnUiThread { node("Text size").fetchSemanticsNode().config[SemanticsActions.SetProgress].action!!(1.21f) }; rule.waitForIdle()
        assertEquals("120 percent", node("Text size").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun theKeysOfAKeyboardMoveIt() {
        var v by mutableFloatStateOf(0.5f)
        page { Strung(v, { v = it }, "Length", Modifier.padding(20.dp)) }
        node("Length").requestFocus(); node("Length").performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }; rule.waitForIdle(); assertEquals(0.6f, v, 0.001f)
        node("Length").performKeyInput { pressKey(Key.DirectionLeft) }; rule.waitForIdle(); assertEquals(0.55f, v, 0.001f)
    }

    @Test fun theTwoBeadsOfAPieceNeverPassEachOther() {
        var a by mutableFloatStateOf(20f); var b by mutableFloatStateOf(80f)
        page { StrungPart(a, b, { x, y -> a = x; b = y }, "Begins" to "Ends", Modifier.padding(horizontal = 20.dp), 0f..100f, { "$it" }) }
        fun at(name: String) = node(name).fetchSemanticsNode().boundsInRoot.center
        rule.onAllNodes(isRoot()).onLast().performTouchInput { val o = at("Begins"); down(o); repeat(10) { moveBy(Offset(6.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertTrue("the first one is held: $a", a > 30f); assertEquals(80f, b, 0f)
        rule.onAllNodes(isRoot()).onLast().performTouchInput { val o = at("Ends"); down(o); repeat(40) { moveBy(Offset(-10.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertEquals("the last one stops at the first", a, b, 0.001f)
        fun set(name: String, x: Float) { rule.runOnUiThread { node(name).fetchSemanticsNode().config[SemanticsActions.SetProgress].action!!(x) }; rule.waitForIdle() }
        set("Ends", 90f); set("Begins", 95f); assertEquals("a reader cannot pass it either", 90f, a, 0f); set("Begins", 10f); assertEquals(10f, a, 0f); assertEquals(90f, b, 0f)
    }

    @Test fun howTheyLook() {
        page { Column(Modifier.padding(20.dp), Arrangement.spacedBy(10.dp)) {
            Strung(0f, {}, "one"); Strung(0.4f, {}, "two"); Strung(1f, {}, "three"); Strung(1.05f, {}, "four", range = 0.85f..1.5f, steps = 12)
            StrungPart(0.2f, 0.7f, { _, _ -> }, "a" to "b", said = { "" })
            Column(Modifier.background(Color.Black).padding(8.dp)) { Strung(0.4f, {}, "five", ink = Color.White, soft = Color.White.copy(alpha = 0.6f)); StrungPart(0f, 1f, { _, _ -> }, "c" to "d", said = { "" }, ink = Color.White, soft = Color.White.copy(alpha = 0.6f)); Sewing(0.55f, ink = Color.White, soft = Color.White.copy(alpha = 0.55f)) }
            Sewing(0f); Sewing(0.4f); Sewing(1f)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { Stitched(false); Stitched(true); Stitched(false, false); Stitched(true, false); Tied(false); Tied(true); Tied(false, false); Tied(true, false) }
            Choice("Day", "By the light of the sun", true) {}; Choice("Night", null, false) {}; Choice("Cannot be chosen", null, false, false) {}
            Fab(R.drawable.ic_add, "New") {}
        } }
        shot("all-day"); theme = Theme.DARK; shot("all-night"); theme = Theme.BLACK; shot("all-black")
        assertEquals(emptyList<String>(), stumblesIn(rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).filter { SemanticsActions.OnClick in it.config }))
        assertEquals("a reader hears which is chosen", listOf(true, false, false), rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).fetchSemanticsNodes(false).map { it.config[SemanticsProperties.Selected] })
    }

    // ---- the menu

    private var pressed = ""
    @Composable private fun corners() = Box(Modifier.fillMaxSize()) {
        for ((name, at) in listOf("one" to Alignment.TopStart, "two" to Alignment.TopEnd, "three" to Alignment.BottomStart, "four" to Alignment.BottomEnd, "five" to Alignment.CenterEnd))
            Box(Modifier.align(at)) { Menu(listOf(MenuItem("Rename", R.drawable.ic_edit) { pressed = "$name rename" }, MenuItem("Open the chat", R.drawable.ic_open_in_new) { pressed = "$name open" }, MenuItem("Delete for everybody in this group", R.drawable.ic_delete, true) { pressed = "$name delete" }), name) }
    }
    private fun corner(name: String, look: String) {
        node(name).performClick(); rule.waitForIdle(); assertTrue(there("Rename")); shot("menu-$look-$name")
        val all = rule.onAllNodes(hasText("Rename") or hasText("Open the chat") or hasText("Delete for everybody in this group")).fetchSemanticsNodes(false)
        val page = rule.activity.window.decorView
        all.forEach { n -> val b = n.boundsInWindow; val at = n.positionOnScreen
            assertTrue("whole on the page ($name, $look): $b at $at of ${page.width} x ${page.height}", at.x >= 0 && at.y >= 0 && at.x + n.size.width <= page.width && at.y + n.size.height <= page.height && b.height >= n.size.height - 1) }
        assertEquals("$name $look", emptyList<String>(), crookedIn(rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes(false)))
        rule.onNode(hasText("Open the chat")).performClick(); rule.waitForIdle(); assertEquals("$name open", pressed); assertFalse("closed", there("Rename"))
    }

    @Test fun theMenuStandsWholeAtEveryCorner() { page { corners() }; for (n in listOf("one", "two", "three", "four", "five")) corner(n, "day"); theme = Theme.DARK; corner("two", "night") }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
    @Test fun theMenuWithLargeLettersOnASmallPhone() { page { corners() }; for (n in listOf("one", "two", "three", "four", "five")) corner(n, "large") }
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    @Test fun theMenuLyingDown() { page { corners() }; for (n in listOf("one", "two", "three", "four", "five")) corner(n, "lying") }

    @Test fun aTouchElsewhereOrBackClosesTheMenu() {
        page { corners() }; node("two").performClick(); rule.waitForIdle(); assertTrue(there("Rename"))
        rule.onNode(isPopup()).performTouchInput { click(Offset(2f, 2f)) }; rule.waitForIdle(); assertFalse("the air beside the cloth is not the menu", there("Rename")); assertEquals("", pressed)
        node("two").performClick(); rule.waitForIdle(); assertTrue(there("Rename"))
        val window = (rule.onNode(isPopup()).fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view.rootView
        rule.runOnUiThread { for (press in 0..1) window.dispatchKeyEvent(android.view.KeyEvent(press, android.view.KeyEvent.KEYCODE_BACK)) }; rule.waitForIdle(); assertFalse(there("Rename")); assertEquals("", pressed)
    }

    @Test fun theFilm() {
        Global.putFloat(rule.activity.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        var v by mutableFloatStateOf(0.3f); var on by mutableStateOf(false)
        page { corners(); Column(Modifier.align2().padding(20.dp), Arrangement.spacedBy(12.dp)) { Say("Held and let go"); Strung(v, { v = it }, "Length"); Row { Stitched(on); Tied(on) } } }
        rule.mainClock.autoAdvance = false
        node("Length").performTouchInput { down(centerLeft + Offset(110.dp.toPx(), 0f)); repeat(5) { moveBy(Offset(12.dp.toPx(), 0f)) } }; pass(200); shot("film-held")
        node("Length").performTouchInput { up() }; for (t in listOf(48, 112)) { pass(64); shot("film-let-go-$t") }
        on = true; for (t in listOf(64, 128, 256)) { pass(if (t == 256) 128 else 64); shot("film-marks-$t") }
        node("two").performClick(); for (t in listOf(80, 160, 320)) { pass(if (t == 320) 160 else 80); shot("film-menu-$t") }
        rule.mainClock.autoAdvance = true
    }
    private fun Modifier.align2() = this.padding(top = 300.dp)
    private fun pass(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
}
