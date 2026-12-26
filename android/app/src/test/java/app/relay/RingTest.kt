package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Room
import app.relay.core.mono
import app.relay.games.ClockNow
import app.relay.games.LocalStageKind
import app.relay.games.LocalTurnClock
import app.relay.games.LocalTurnSeconds
import app.relay.games.StatusLine
import app.relay.games.clockOf
import app.relay.games.shownSeconds
import app.relay.ui.AppTheme
import app.relay.core.Theme
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The countdown of a game: what the service says becomes seconds in a ring that everybody sees. */
@RunWith(RobolectricTestRunner::class)
class RingTest {
    @get:Rule val rule = createComposeRule()
    private var table by mutableStateOf<Room?>(null)
    private var clock: ClockNow? = null

    private fun told(left: Long, startsIn: Long = 0, seconds: Int = 10) = Room("t", "beads", "s", 0, "playing", 1, null, 0, 2, 4, timeLeft = left, clock = seconds, startsIn = startsIn, got = mono())

    private fun heard(t: Room): ClockNow {
        table = t; rule.waitForIdle()
        return clock!!
    }

    private fun page() = rule.setContent { clock = clockOf(table, true, 10_000) }

    /** The service's time for the first turn has the count-in in it already: adding it once more made the clock three seconds too slow. */
    @Test fun theCountInIsCountedOnce() {
        page()
        val c = heard(told(left = 3_000 + 2_250 + 10_000, startsIn = 3_000))
        assertTrue("${c.left}", c.left in 14_000..15_250)
        assertTrue("${c.opens}", c.opens in 2_000..3_000)
        assertEquals("the start of the game is where the count-in ends", 12_250L, c.left - c.opens)
        val start = c.left - c.opens
        assertEquals("before it the seconds to the start", listOf(3, 1), listOf(shownSeconds(start + 2_900, 10_000, start), shownSeconds(start + 1, 10_000, start)))
        assertEquals("then the full time, then it goes down to nothing", listOf(10, 10, 9, 1, 0, 0), listOf(12_000L, 9_001, 9_000, 1, 0, -500).map { shownSeconds(it, 10_000, start) })
    }

    /** The moment in which the last move is watched belongs to no count-in: the clock stands full. */
    @Test fun theMomentToWatchIsNoCountIn() {
        page()
        val c = heard(told(left = 12_250))
        assertEquals(0L, c.opens)
        assertEquals(10, shownSeconds(c.left, c.total, Long.MAX_VALUE))
    }

    /** Four words begin together without a timer: only the count-in, and nothing after it. */
    @Test fun aCountInWithoutATimer() {
        rule.setContent { clock = clockOf(table, true, 0) }
        val c = heard(told(left = 0, startsIn = 3_000, seconds = 0))
        assertEquals(0L, c.total)
        assertTrue("${c.left} ${c.opens}", c.opens in 2_000..3_000 && c.left == c.opens)
    }

    /** Owner, 26 December: "when i pocket a coin, the timer running should reset again but it continues and ends". */
    private fun fresh(mineNext: Boolean, still: Boolean) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, if (still) 0f else 1f)
        rule.mainClock.autoAdvance = false
        var now by mutableStateOf<ClockNow?>(ClockNow(15_000, 15_000, true, "You"))
        rule.setContent {
            AppTheme(Theme.LIGHT, 1f, false) {
                CompositionLocalProvider(LocalStageKind provides "carrom", LocalTurnSeconds provides 15, LocalTurnClock provides now) { StatusLine("Pull back and let go.") }
            }
        }
        fun shows(n: String, why: String) {
            rule.waitForIdle()
            val all = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), true).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.Text].map { t -> t.text } }
            assertTrue("$why: $n is not among $all", n in all)
        }
        // Frame by frame, as on a phone: in one leap of three seconds the screen hears of all the ticks only at its end.
        fun go(ms: Long) { val end = rule.mainClock.currentTime + ms; while (rule.mainClock.currentTime < end) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() } }
        go(100); shows("15", "the turn begins")
        go(12_400); shows("3", "three seconds are left")
        now = ClockNow(15_000, 15_000 + 6_000, mineNext, if (mineNext) "You" else "Contact") // the shot takes six seconds to be seen, then a whole turn
        rule.mainClock.advanceTimeByFrame()
        go(600); shows("15", "a new turn stands full while the shot is seen")
        go(4_800); shows("15", "it still stands full")
        go(3_000); shows("13", "then its own time runs")
        go(9_800); shows("3", "down to its own end") // 18.2 of the 21 seconds are over
    }
    @Test fun aNewTurnOfMineHasItsWholeTime() = fresh(mineNext = true, still = false)
    @Test fun aNewTurnOfTheOtherHasItsWholeTime() = fresh(mineNext = false, still = false)
    @Test fun aNewTurnHasItsWholeTimeWithoutMovement() = fresh(mineNext = true, still = true)

    private fun rings(name: String, dark: Boolean) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        var now by mutableStateOf<ClockNow?>(null)
        rule.setContent {
            AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, false) {
                CompositionLocalProvider(LocalStageKind provides "beads", LocalTurnSeconds provides 60, LocalTurnClock provides now) {
                    Column(Modifier.fillMaxWidth().background(Ui.c.bg).padding(horizontal = 8.dp, vertical = 14.dp).testTag("room"), Arrangement.Top) { StatusLine("Choose a thread, then let the bead fall.") }
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
        fun look(moment: String) = rule.onNodeWithTag("room").captureRoboImage("build/shots/ring/$name-$moment.png")
        fun says(words: String) = assertNotNull(words, rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription), true).fetchSemanticsNodes().firstOrNull { words in it.config[SemanticsProperties.ContentDescription] })
        val room = rule.onNodeWithTag("status", true).fetchSemanticsNode().boundsInRoot
        look("computer") // a computer moves: the ring is there, full and quiet
        now = ClockNow(60_000, 60_000, true, "You")
        rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); says("Your turn, 60 seconds."); look("start")
        rule.mainClock.advanceTimeBy(34_000); rule.waitForIdle(); look("middle")
        rule.mainClock.advanceTimeBy(21_800); rule.waitForIdle(); says("5 seconds left."); look("close")
        rule.mainClock.advanceTimeBy(4_300); rule.waitForIdle(); says("Time is up."); look("up")
        rule.mainClock.advanceTimeBy(3_000); now = null; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
        assertEquals("the ring moves nothing", room, rule.onNodeWithTag("status", true).fetchSemanticsNode().boundsInRoot)
    }

    @Test fun theRingCountsDownAndStaysWhileAComputerMoves() = rings("light", false)
    @Test fun theRingAtNight() = rings("dark", true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theRingWithTheLargestTextOnASmallPhone() = rings("large", false)
}
