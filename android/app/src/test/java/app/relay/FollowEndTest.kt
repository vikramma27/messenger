package app.relay

import android.provider.Settings.Global
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Motion
import app.relay.ui.followEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The talk with the assistant lies at its end, one picture after the other: whatever unfolds over it, goes below it or grows in it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w384dp-h832dp-xhdpi")
class FollowEndTest {
    @get:Rule val rule = createComposeRule()
    private val at = LazyListState()
    /** The keyboard below the list, and a row over it that unfolds. */
    private var under by mutableIntStateOf(0)
    private var over by mutableIntStateOf(0)
    private var found by mutableStateOf(false)
    private val sizes = mutableStateListOf(400, 400)

    private fun page() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { AppTheme(Theme.LIGHT, 1f, false) {
            val row by animateDpAsState(over.dp, Motion.soft(), label = "row")
            Column(Modifier.height(600.dp)) {
                Spacer(Modifier.height(row))
                LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("talk").then(followEnd(at, true, sizes.size) { found }), at, PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(sizes.size) { Box(Modifier.fillMaxWidth().height(sizes[it].dp)) }
                }
                Spacer(Modifier.height(under.dp))
            }
        } }
        frames(90); assertEquals("it lies at its end from the beginning", 0, short())
    }
    private fun frames(n: Int, each: () -> Unit = {}) = repeat(n) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); each() }
    /** How much of the end is out of sight, in dp. */
    private fun short(): Int = rule.runOnIdle { at.layoutInfo.let { l -> val end = l.visibleItemsInfo.last(); if (end.index < l.totalItemsCount - 1) 9_999 else (end.offset + end.size + l.afterContentPadding - l.viewportEndOffset) / 2 } }

    /** The row of languages unfolds when the keyboard has gone: the end goes along with it, and is not cut off until the row stands. */
    @Test fun theEndStaysInSightWhileARowUnfoldsOverIt() {
        page(); var worst = 0
        over = 64; frames(60) { worst = maxOf(worst, short()) }
        assertEquals("at its end", 0, short())
        assertTrue("cut off by $worst dp meanwhile", worst <= 14)
        worst = 0; over = 0; frames(60) { worst = maxOf(worst, short()) }; assertEquals(0, worst)
    }

    /** What was found does not fit over the keyboard and is shown from its beginning. With the keyboard gone there is room, and nothing of it is cut off. */
    @Test fun whatWasFoundIsWholeOnceThereIsRoom() {
        page()
        under = 330; sizes += 60; frames(20)
        found = true; sizes[2] = 295; frames(60)
        rule.runOnIdle { assertEquals("from its beginning", 2 to 0, at.firstVisibleItemIndex to at.firstVisibleItemScrollOffset) }
        under = 0; frames(4); over = 64; frames(60)
        assertEquals("all of it", 0, short())
    }

    /** Something over the last answer grows while the page still glides to its end. */
    @Test fun whatGrowsMeanwhileDoesNotLeaveItShort() {
        page()
        sizes += 200; frames(5); sizes[1] = 480; frames(90)
        assertEquals(0, short())
    }

    /** Whoever scrolled up reads in peace, also when the keyboard comes and goes; back at the end the page follows again. */
    @Test fun whoReadsIsLeftInPeace() {
        page()
        rule.onNode(hasTestTag("talk")).performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)) }; up() }
        frames(120)
        val here = rule.runOnIdle { at.firstVisibleItemIndex to at.firstVisibleItemScrollOffset }
        assertTrue("scrolled up: ${short()}", short() > 60)
        under = 300; frames(30); under = 0; frames(30); over = 64; frames(60); sizes[1] = 500; frames(60)
        assertEquals("it stays where it is read", here, rule.runOnIdle { at.firstVisibleItemIndex to at.firstVisibleItemScrollOffset })
        repeat(6) { rule.onNode(hasTestTag("talk")).performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, -40f)) }; up() }; frames(60) }
        assertEquals("back at the end", 0, short())
        sizes[1] = 560; frames(90); assertEquals("and it follows again", 0, short())
    }
}
