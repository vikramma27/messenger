package app.relay

import android.media.AudioManager
import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.games.Begin
import app.relay.games.Beginning
import app.relay.games.BeginningScene
import app.relay.games.COUNT
import app.relay.games.Starter
import app.relay.games.cuesOf
import app.relay.games.gameKinds
import app.relay.games.gatherWords
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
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

/** The common opening of a game: what is said and heard, and how it looks at any moment. Pictures in build/shots/begin/… */
@RunWith(RobolectricTestRunner::class)
class BeginningTest {
    @get:Rule val rule = createComposeRule()

    private var kind by mutableStateOf("ludo")
    private var ms by mutableLongStateOf(0L)
    private var dark by mutableStateOf(false)
    private var people by mutableStateOf(2)
    private var high by mutableStateOf(0)
    private var total by mutableLongStateOf(6600L)

    /** The tests stand still by themselves; here it moves. */
    @Before fun moves() { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) }

    private fun begin(n: Int = people, long: Long = total) = Begin("t$n/$long", long, long, listOf(
        Starter(0, "You", "a0", null), Starter(1, "Contact", "a1", null), Starter(2, "Guest with a rather long name", "a2", null),
        Starter(3, "Computer 1", null, null), Starter(4, "Player 5", "a4", null), Starter(5, "Player 6", "a5", null),
    ).take(n), "You begin", false) { 0L }

    private fun page(still: Boolean = false) = rule.setContent {
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) { CompositionLocalProvider(LocalHaptics provides false) {
            Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                if (high > 0) Box(Modifier.fillMaxWidth().weight(1f).background(Ui.c.surface3)) // the faces of a call stand here
                Box(if (high > 0) Modifier.fillMaxWidth().height(high.dp) else Modifier.fillMaxSize()) { BeginningScene(begin(), kind) { ms } }
            }
        } }
    }
    private fun words() = rule.onAllNodes(SemanticsMatcher("any") { true }, true).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().map { "($it)" } }.joinToString(" | ")
    private fun at(name: String, vararg moments: Long) { for (m in moments) { ms = m; rule.waitForIdle(); captureScreenRoboImage("build/shots/begin/$name-$m.png") } }

    /** The whole scene of one game, by day. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun theWholeScene() { page(); at("film", 250, 900, 1900, 2400, 2560, 2800, 3500, 3750, 4300, 4550, 5300, 6300, 6800) }

    /** Every game has its own: its dye, its sign and what it is played with. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun everyGame() { page(); for (k in gameKinds) { kind = k; dark = false; at(k, 2700, 5400); dark = true; at("$k-dark", 4300) } }

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
    @Test fun small() { page(); at("small", 2400, 5300); people = 4; at("small-four", 5300); people = 6; dark = true; at("small-six", 5300); high = 260; people = 2; at("small-call", 2400, 5300) }

    /** In a call the faces stand above, and the stage is what is left. */
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun underTheFacesOfACall() { page(); high = 430; at("call", 2400, 5300); people = 6; at("call-six", 5300); high = 300; people = 3; dark = true; at("call-low", 2700, 5300) }

    @Config(qualifiers = "w892dp-h412dp-land-xhdpi")
    @Test fun lying() { page(); at("land", 2400, 5300); people = 4; at("land-four", 5300) }
    @Config(qualifiers = "w900dp-h1280dp-hdpi")
    @Test fun tablet() { page(); people = 5; at("tablet", 2400, 5300) }

    /** Reduced motion: everything stands from the first moment on, and only the number changes. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun withoutMovement() { page(still = true); at("still", 100, 3700, 5700) }

    /** What is said to somebody who does not see it: the game, who plays, who begins, and the seconds. */
    @Test fun itIsSaid() {
        page(); ms = 1000
        assertTrue(words(), "(Homeward. You and Contact. You begin.)" in words())
        people = 3; ms = 5200; rule.waitForIdle()
        assertTrue(words(), "(Homeward. You, Contact and Guest with a rather long name. You begin. The game begins in 2)" in words())
    }

    /** It lies over the board until the first turn may begin: no touch goes through it. From then on the board has every touch, also while the cloth still parts. */
    @Test fun noTouchGoesThroughUntilItIsOver() {
        var now by mutableLongStateOf(0L); var touched = 0
        rule.mainClock.autoAdvance = false
        rule.setContent { AppTheme(Theme.LIGHT, 1f, false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) {
            Box(Modifier.fillMaxSize().clickable { touched++ })
            Beginning(Begin("t", 5000, 5000, begin().people, "You begin", false) { now }, "beads")
        } } }
        fun there() = rule.onAllNodes(hasTestTag("beginning")).fetchSemanticsNodes(false).isNotEmpty()
        fun pass(to: Long) { now = to; repeat(4) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() } }
        pass(1000); assertTrue(there()); rule.onRoot().performTouchInput { click() }; pass(4990); assertEquals("under the cloth", 0, touched)
        pass(5010); assertTrue("the cloth parts", there()); rule.onRoot().performTouchInput { click() }; pass(5100); assertEquals("the board is free", 1, touched)
        pass(5600); assertFalse("nothing is left of it", there())
    }

    /** Somebody who opens the page when it is over sees nothing of it, and in the middle it goes on from there. */
    @Test fun itGoesOnFromTheMomentThatAllShare() {
        assertEquals(4200, Begin("t", 10_000, 6600, emptyList(), "", false) { 7600 }.at())
        rule.setContent { AppTheme(Theme.LIGHT, 1f, false) { Beginning(Begin("t", 10_000, 6600, emptyList(), "", false) { 10_000 }, "beads") } }
        assertTrue(rule.onAllNodes(hasTestTag("beginning")).fetchSemanticsNodes(false).isEmpty())
    }

    /** Three rising notes and a chord at the moment the first turn begins; before another round, and with an older host, less is heard before them. */
    @Test fun whatIsHeard() {
        for (total in listOf(6600L, 4400L, 3000L)) {
            val all = cuesOf(total)
            assertEquals("in order", all.map { it.at }, all.map { it.at }.sorted())
            assertEquals(listOf(total - 3000, total - 2000, total - 1000), all.filter { it.sound == R.raw.count }.map { it.at })
            assertEquals("each higher than the last", all.filter { it.sound == R.raw.count }.map { it.rate }.sorted().distinct(), all.filter { it.sound == R.raw.count }.map { it.rate })
            assertEquals(total to R.raw.begin, all.last().let { it.at to it.sound })
            assertTrue("before the count: $total", all.count { it.at < total - COUNT } == when (total) { 6600L -> 2; 4400L -> 2; else -> 0 })
            assertTrue("nothing of the time that runs out", all.none { it.sound in listOf(R.raw.heart, R.raw.strike, R.raw.snap) })
        }
        assertTrue("shorter than the count: from where it is", cuesOf(1200).map { it.at } == listOf(200L, 1200L))
    }

    @Test fun forWhomTheTableWaits() {
        assertEquals("Waiting for Contact to come to the table. The game begins when everybody is here.", gatherWords(listOf("Contact"), false))
        assertEquals("Waiting for Contact, Guest and Player 5 to come to the table. The game begins when everybody is here.", gatherWords(listOf("Contact", "Guest", "Player 5"), false))
        assertEquals("Contact went away before the game began. Nobody has lost any time. It begins again when everybody is at the table.", gatherWords(listOf("Contact"), true))
        assertEquals("Everybody is here. The game begins.", gatherWords(emptyList(), true))
    }
}
