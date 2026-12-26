package app.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import app.relay.core.GameEvent
import app.relay.core.Room as Table
import app.relay.core.Theme
import app.relay.games.Beadfall
import app.relay.games.FOUR
import app.relay.games.Finished
import app.relay.games.FourWords
import app.relay.games.Hemline
import app.relay.games.Homeward
import app.relay.games.LocalEnding
import app.relay.games.Hushword
import app.relay.games.Rosewood
import app.relay.games.Shades
import app.relay.games.Twofold
import app.relay.games.endingOf
import app.relay.games.outcome
import app.relay.games.roseSheets
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import app.relay.ui.gameName
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The end of every game, with the page's own card: what the banner says is said once. Pictures in build/shots/ends. */
@RunWith(RobolectricTestRunner::class)
class EndsTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Friend", "Partner", "Sixth")
    private var shown by mutableStateOf<Table?>(null)
    private var letters by mutableStateOf(1f)

    @Composable
    private fun Page() {
        val t = shown ?: return; val who = names.take(t.seats.orEmpty().size)
        AppTheme(Theme.LIGHT, letters, true) {
            CompositionLocalProvider(LocalHaptics provides false, LocalEnding provides endingOf(t, who)) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(gameName(t.kind), {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val header: @Composable () -> Unit = { Finished(t, who, false, {}) {} }
                        when (t.kind) {
                            "words" -> if (t.fourWords) FourWords(t, who, false, {}, header) else Hushword(t, who, false, {}, header)
                            "beads" -> Beadfall(t, who, false, {}, header)
                            "ludo" -> Homeward(t, who, false, {}, header)
                            "carrom" -> Rosewood(t, who, false, {}, header)
                            "pairs" -> Twofold(t, who, false, {}, header)
                            "boxes" -> Hemline(t, who, false, {}, header)
                            else -> Shades(t, who, false, {}, header)
                        }
                    }
                }
            }
        }
    }

    /** One word that nobody found, for [people]. */
    private fun nobody(people: Int): Table {
        val players = (0 until people).joinToString(",") { """{"seat":$it,"out":false,"done":true,"found":false,"used":0,"rows":[]}""" }
        val game = """{"kind":"words","turn":0,"phase":"over","seat":0,"twist":true,"tries":8,"par":6,"players":[$players],"legal":[],"answer":"snoop",
            "result":{"winner":-1,"ranks":[${(0 until people).joinToString(",")}],"places":[${List(people) { 1 }.joinToString(",")}]}}"""
        return Table("nobody$people", "words", "", 0, "done", 900L + people, List(people) { app.relay.core.Seat("a$it", online = true) }, 0, 1, 6, 0, game = Json.parseToJsonElement(game).jsonObject, events = listOf(GameEvent("gameOver", -1, Json.parseToJsonElement("{}"))))
    }

    internal fun ends(): List<Pair<String, Table>> {
        val d = BoardLooksTest()
        val all = (d.bead() + d.homeward() + d.shadesSet() + d.hush()).filter { it.second.status == "done" } +
            roseSheets.filter { it.done }.distinctBy { it.seats to it.you }.map { "rose-${it.name}" to it.after } +
            listOf(
                "pairs-won" to Trays.table(7, pairs = Trays.shared(20, listOf(0, 0, 1)), over = true), "pairs-lost" to Trays.table(8, pairs = Trays.shared(20, listOf(1, 1, 0)), over = true),
                "pairs-draw" to Trays.table(9, pairs = Trays.shared(20, listOf(1, 0)), over = true), "pairs-alone" to Trays.table(11, seats = 1, pairs = Trays.shared(20, listOf(0)), tries = listOf(16), over = true),
                "boxes-won" to HemScenes.end(2, true).table(), "boxes-lost" to HemScenes.end(2, false).table(), "boxes-draw" to HemScenes.even().table(), "boxes-four" to HemScenes.end(4, true).table(),
                "hush-nobody" to nobody(2), "hush-alone" to nobody(1),
                "four-two" to Woven.table(501, Woven.game(Woven.END, over = true)), "four-five" to Woven.table(502, Woven.game(Woven.END, over = true, people = 5), people = 5),
                "four-alone" to Woven.table(503, Woven.game(Woven.END.map { r -> r.map { "0" + it.drop(1) } }, over = true, people = 1), people = 1),
            )
        assertEquals("every game is here", setOf("beads", "ludo", "vannam", "words", "carrom", "pairs", "boxes"), all.map { it.second.kind }.toSet())
        return all
    }

    private fun ends(size: String, scale: Float = 1f) {
        letters = scale; rule.setContent { Page() }
        for ((name, t) in ends()) for (people in listOf(true, false)) {
            val others = t.seats.orEmpty().size - 1; if (others == 0 && !people) continue
            val table = t.copy(id = "${t.id}-$people", host = t.you, seats = t.seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", bot = i != t.you && !people, online = true) }, duels = if (people) t.duels.orEmpty() else null) // of people the service always says the score, also when it is their first game
            shown = null; rule.waitForIdle(); shown = table; rule.mainClock.advanceTimeBy(9_000); rule.waitForIdle()
            val what = "$size-$name${if (people) "" else "-computer"}"; captureScreenRoboImage("build/shots/ends/$what.png")
            val said = rule.onAllNodes(hasAnyAncestor(hasTestTag("finale")) and SemanticsMatcher("a text") { SemanticsProperties.Text in it.config }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text } }
            val result = outcome(if (t.fourWords) FOUR else t.kind, t.game!!.getValue("result").jsonObject, names.take(others + 1))
            assertEquals("$what: \"$result\" is said once: $said", if (t.fourWords && others == 0) 0 else 1, said.count { it == result })
            assertEquals("$what: one way on: $said", 1, said.count { it == "Play again" })
            assertTrue("$what: of two, a list of their names says no more than the banner: $said", others != 1 || said.none { Regex("\\d\\. [^\u00b7]+").matches(it) })
            if (size == "land" && others < 2) { // of two, the way on is in sight at once, and so is the word that nobody found
                val again = rule.onAllNodes(androidx.compose.ui.test.hasText("Play again"), useUnmergedTree = true).fetchSemanticsNodes().single(); val high = rule.onRoot().fetchSemanticsNode().size.height
                assertTrue("$what: \"Play again\" is out of sight: ${again.boundsInRoot} of $high", again.boundsInRoot.height >= again.size.height - 1 && again.boundsInRoot.bottom <= high)
                if (t.id == "nobody2") assertTrue("$what: the word is not said beside it: $said", said.any { it == "The word was SNOOP." })
            }
            assertTrue("$what: no row for anybody one has not played with before: $said", "First game together" !in said && "new" !in said && "Head to head" !in said)
        }
    }

    @Config(qualifiers = "w384dp-h832dp-xhdpi") @Test fun theWinnerIsSaidOnce() = ends("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theWinnerIsSaidOnceWithTheLargestLetters() = ends("small", 2f)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun theWinnerIsSaidOnceLyingDown() = ends("land")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun theWinnerIsSaidOnceOnATablet() = ends("tablet")
}
