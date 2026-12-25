package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Duel
import app.relay.core.Theme
import app.relay.games.FirstMeeting
import app.relay.games.HeadToHeadBody
import app.relay.games.stripWide
import app.relay.games.gameKinds
import app.relay.games.PersonScores
import app.relay.games.Score
import app.relay.games.ScoreCard
import app.relay.games.ScoreLine
import app.relay.games.score
import app.relay.games.spoken
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.Card
import app.relay.ui.LocalHaptics
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The head-to-head scores drawn in every state: pictures in build/shots/duels. Names are roles only. */
@RunWith(RobolectricTestRunner::class)
class DuelLooksTest {
    @get:Rule val rule = createComposeRule()

    // ---- the numbers

    @Test fun theNewestGameIsTakenAway() {
        val s = Duel("a1", "beads", 8, 4, 1, "wlwwdlwww").score()
        val b = s.before()!!
        assertEquals(listOf(7, 4, 1, "wlwwdlww"), listOf(b.won, b.lost, b.drawn, b.past))
        assertEquals('w' to 3, s.run)
        assertTrue("leads lean to your side", s.lean() > 0 && Score(1, 5, 0, "l").lean() < 0)
        assertEquals(0f, Score(3, 3, 2, "wld").lean())
        assertNull("nothing to take away", Score(2, 1, 0, "").before())
        assertNull("counts never go below zero", Score(0, 0, 0, "w").before())
        assertEquals("Beadfall with Contact: you lead 8 to 4 with 1 draw, and you have won the last 3.", spoken("beads", "Contact", s))
        assertEquals("Homeward with Guest: Guest leads 6 to 3, and Guest has won the last 3.", spoken("ludo", "Guest", Score(3, 6, 0, "wllwlll")))
        assertEquals("Hushword with Contact: level at 5 each with 2 draws.", spoken("words", "Contact", Score(5, 5, 2, "wlwdlwdl")))
    }

    // ---- states

    private val lead = Score(8, 4, 1, "wlwwdlwww")
    private val behind = Score(3, 6, 0, "wllwlll")
    private val level = Score(5, 5, 2, "wlwdlwdlwl")
    private val first = Score(1, 0, 0, "w")
    private val long = Score(14, 9, 2, "wwlwdlwwlwlwwdlwlwww")
    private val draw = Score(2, 1, 1, "wlwd")

    private fun ends() = listOf(
        "end-lead" to ("beads" to lead), "end-behind" to ("ludo" to behind), "end-level" to ("words" to level),
        "end-first" to ("vannam" to first), "end-long" to ("ludo" to long), "end-draw" to ("beads" to draw),
    )

    private val contact = mapOf("words" to Score(3, 1, 0, "wlww"), "beads" to lead, "ludo" to behind)
    private val guest = mapOf("vannam" to Score(2, 0, 0, "ww"))

    private var shown by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var dark by mutableStateOf(false)

    @Composable
    private fun Stage(still: Boolean) {
        val body = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) { body() }
            }
        }
    }

    /** The end of a game as the page lays it out: the card, Play again, and the board's own result below. */
    @Composable
    private fun End(kind: String, s: Score, fresh: Boolean) {
        TopBar(app.relay.ui.gameName(kind), {})
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                ScoreCard(kind, "Contact", s, fresh = fresh)
                Button("Play again") {}
            }
            Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().height(300.dp).clip(Shape.l).background(Ui.c.surface2), Alignment.Center) { Say("The board and its own win card", Type.bodySmall, color = Ui.c.text2) }
        }
    }

    @Composable
    private fun Lobby() {
        TopBar("Beadfall", {})
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Head to head")
            ScoreCard("beads", "Contact", lead, Modifier.padding(horizontal = 16.dp), onCloth = false)
            Section("Head to head, first meeting")
            FirstMeeting("ludo", "Guest", Modifier.padding(horizontal = 16.dp))
            Section("Head to head, four at the table")
            Card { ScoreLine("ludo", "Contact", behind); ScoreLine("ludo", "Guest", Score.NONE); ScoreLine("ludo", "Host", Score(4, 2, 0, "wwlw")) }
        }
    }

    @Composable
    private fun Play() {
        TopBar("Play")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Head to head")
            Column(Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                PersonScores("contact-1", "Contact", null, contact) {}
                PersonScores("guest-2", "Guest", null, guest) {}
            }
        }
    }

    @Composable
    private fun Person() {
        TopBar("Contact", {}, note = "Head to head")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            HeadToHeadBody("contact-1", "Contact", contact, Modifier.widthIn(max = 640.dp)) {}
        }
    }

    private fun states(): List<Pair<String, @Composable () -> Unit>> =
        ends().map { (name, ks) -> name to @Composable { End(ks.first, ks.second, false) } } +
            listOf("lobby" to @Composable { Lobby() }, "play" to @Composable { Play() }, "person" to @Composable { Person() })

    private fun shoot(prefix: String, set: List<Pair<String, @Composable () -> Unit>>, themes: List<Boolean> = listOf(false, true)) {
        rule.setContent { Stage(true) }
        for ((state, body) in set) for (d in themes) {
            shown = null; rule.waitForIdle()
            dark = d; shown = body; rule.waitForIdle()
            captureScreenRoboImage("build/shots/duels/$prefix-$state${if (d) "-dark" else ""}.png")
        }
    }

    /** The scores name the number of games there are, however many come and go. */
    @Test fun theScoresKnowHowManyGamesThereAre() {
        rule.setContent { Stage(true) }
        shown = { Person() }; rule.waitForIdle()
        val said = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        val played = gameKinds.count { (contact[it]?.games ?: 0) > 0 }
        assertTrue("$said", said.any { it.startsWith("All games with Contact") && it.endsWith("over $played of ${gameKinds.size} games.") })
        assertTrue("no game is counted that is not there", contact.keys.all { it in gameKinds })
    }

    /** A row of seven scores had a hole at its end on a phone 360 dp wide; and each game that was never played took a card as tall as a played one. */
    @Test fun sevenGamesStandEvenly() {
        assertEquals("a usual phone", 7, stripWide(7, 351.dp)); assertEquals("a narrow one", 7, stripWide(7, 300.dp)); assertEquals("the narrowest: two lines", 4, stripWide(7, 260.dp))
        rule.setContent { Stage(true) }
        shown = { Person() }; rule.waitForIdle()
        val new = gameKinds.filter { it !in contact.keys }
        assertEquals("one heading for all of them", 1, rule.onAllNodes(hasText("NOT PLAYED YET")).fetchSemanticsNodes().size)
        val rows = new.map { k -> rule.onAllNodes(hasText(app.relay.ui.gameName(k)) and hasClickAction()).fetchSemanticsNodes().single().boundsInRoot }
        assertEquals("the same edges", 1, rows.map { it.left to it.right }.distinct().size)
        for (r in rows) assertTrue("a row, not a card: $r", r.height / rule.density.density <= 100f)
        shown = { HeadToHeadBody("guest-2", "Guest", emptyMap()) {} }; rule.waitForIdle()
        assertEquals("nothing played: they are all invitations", gameKinds.size, gameKinds.count { k -> rule.onAllNodes(hasText(app.relay.ui.gameName(k)) and hasClickAction()).fetchSemanticsNodes().size == 1 })
        rule.onAllNodes(hasText("PLAY TOGETHER")).fetchSemanticsNodes().single()
    }

    private fun words(t: String) = rule.onAllNodes(hasText(t), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot

    /** The words of the button began 10 dp beside the words above them. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun playAgainStandsInLineWithTheWordsOfItsCard() {
        rule.setContent { Stage(true) }; shown = { Person() }; rule.waitForIdle()
        assertEquals(words("You have won the last 2").left, words("Play again").left, 1.5f * rule.density.density)
    }

    /** On a tablet the big button keeps its width; it stood at the left edge under a card that is wider. */
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun theBigButtonStandsInTheMiddleUnderItsCard() {
        rule.setContent { Stage(true) }; val end = states().first { it.first == "end-lead" }.second; shown = { end() }; rule.waitForIdle()
        val key = rule.onAllNodes(hasText("Play again") and hasClickAction()).fetchSemanticsNodes().single().boundsInRoot
        assertEquals(words("The board and its own win card").center.x, key.center.x, 2f); assertTrue("$key", key.width / rule.density.density <= 480.5f)
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() {
        shoot("phone", states())
        shown = { Play() }; rule.waitForIdle()
        val said = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        println("DUEL WORDS: $said")
        assertTrue("one sentence per person", said.any { it.startsWith("Contact: you lead") })
        shown = { Person() }; rule.waitForIdle()
        println("DUEL PAGE WORDS: " + rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() })
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = shoot("small", states().filter { it.first in setOf("end-long", "play", "person", "lobby") }, listOf(false, true))

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", states().filter { it.first in setOf("end-lead", "play", "person") }, listOf(false, true))

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", states().filter { it.first in setOf("end-lead", "lobby", "play", "person") }, listOf(false))

    /** The moment: the old score, the tug half way, the new bead falling, the end. Reduced motion: the end at once. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = { End("beads", lead, false) } // the first frames only load fonts and measure
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        for ((kind, s, tag) in listOf(Triple("beads", lead, "win"), Triple("ludo", behind, "loss"), Triple("vannam", first, "first"))) {
            shown = null
            rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = { End(kind, s, true) }
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            var at = 0L
            for (t in listOf(16L, 640L, 900L, 1250L, 2500L)) {
                rule.mainClock.advanceTimeBy(t - at); rule.waitForIdle(); at = t
                captureScreenRoboImage("build/shots/duels/moment-$tag-${t}ms.png")
            }
        }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun stillMoment() {
        rule.setContent { Stage(true) }
        shown = { End("beads", lead, true) }; rule.waitForIdle()
        captureScreenRoboImage("build/shots/duels/moment-still.png")
    }
}
