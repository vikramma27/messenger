package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.GameEvent
import app.relay.core.Room as Table
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.ClockNow
import app.relay.games.Draft
import app.relay.games.FourGeo
import app.relay.games.FourWords
import app.relay.games.LocalDrafts
import app.relay.games.LocalHere
import app.relay.games.LocalTell
import app.relay.games.LocalTurnClock
import app.relay.games.LocalTurnSeconds
import app.relay.games.Lobby
import app.relay.games.myTurn
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Hushword in turns, with nine to eleven rows and words of four to six letters, from hand-written tables. Pictures in build/shots/turns. With the real service: FourWordsTableTest. */
@RunWith(RobolectricTestRunner::class)
class FourTurnsTest {
    @get:Rule val rule = createComposeRule()

    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var drafts by mutableStateOf(emptyMap<Int, Int>())
    private var busy by mutableStateOf(false)
    private var clock by mutableStateOf<ClockNow?>(null)
    private var bars by mutableStateOf(24 to 16)
    private val sent = ArrayList<String>()
    private val told = ArrayList<Pair<String, Int>>()
    private val names = listOf("You", "Contact", "Host", "Guest", "Player 5", "Player 6")

    private fun page(still: Boolean = true) = rule.setContent {
        val t = shown ?: return@setContent
        val n = t.seats.orEmpty().size
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false, LocalDrafts provides drafts, LocalHere provides List(n) { it }, LocalTell provides { a, b -> told += a to b }, LocalTurnClock provides clock, LocalTurnSeconds provides (if (clock != null) 30 else 0)) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(top = bars.first.dp, bottom = bars.second.dp)) {
                    TopBar("Hushword", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) { FourWords(t, names.take(n), busy, { sent += it.toString() }, {}, true) }
                }
            }
        }
    }

    private val mixed = listOf("crane", "silver", "bird", "planet")
    private val done = listOf("0:react", "1:carol", "0:crate", "1:crane")
    /** The word of six letters, after [rows] guesses. */
    private fun six(rows: Int) = listOf(done, listOf("0:garden", "1:sister", "0:simple", "1:liquid", "0:sliver", "1:silent", "0:solver", "1:slider", "0:salver", "1:sister").take(rows), emptyList(), emptyList())
    private fun four(rows: Int) = listOf(done, listOf("0:garden", "1:silver"), listOf("1:band", "0:grid", "1:bend", "0:bold").take(rows), emptyList())
    private fun table(rev: Long, rows: List<List<String>>, turn: Int, nth: Int = 3, people: Int = 2, words: List<String> = mixed, events: List<GameEvent> = emptyList(), id: String = "turns", between: Boolean = false) =
        Woven.table(rev, Woven.game(rows, words, turn = turn, nth = nth, people = people, between = between), events, id = id, people = people)
    private fun show(t: Table, theirs: Pair<Int, Draft>? = null) { drafts = theirs?.let { mapOf(it.first to it.second.digits(6)) } ?: emptyMap(); shown = t; rule.waitForIdle() }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/turns/$name.png") }
    private fun type(word: String) = word.forEach { key(it.uppercase()) }
    private fun key(label: String) {
        val n = rule.onAllNodes(hasContentDescription(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNodes(false).first { it.config[SemanticsProperties.ContentDescription] == listOf(label) }
        rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle()
    }
    private fun loom() = rule.onNodeWithTag("loom").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
    private fun status() = rule.onNodeWithTag("status", true).fetchSemanticsNode().let { n -> n.children.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString(" ") { it.text } }
    private fun moving() { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.mainClock.autoAdvance = false; page(false) }
    private fun pass(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun put(t: Table) { shown = t; rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
    private fun cut() = rule.onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false).filter { it.size.width > 0 && it.size.height > 0 }.mapNotNull { n ->
        val l = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()
        l?.takeIf { it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1) }?.layoutInput?.text?.text
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.wordsHere() = onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.joinToString(" | ")
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.crookedHere() = crookedIn(onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false))
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.stumblesHere() = stumblesIn(onAllNodes(SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }).fetchSemanticsNodes(false))

    // ---- who may type, and what the others see

    @Test fun onlyWhoeverHasTheTurnTypesAndTheKeysOfTheOtherRest() {
        page(); show(table(1, six(2), turn = 1, nth = 5))
        assertTrue(rule.onAllNodes(hasTestTag("keys rest")).fetchSemanticsNodes(false).isNotEmpty())
        type("si")
        assertTrue(status(), "Contact is guessing" in status()); assertFalse(loom(), "You are typing" in loom())
        key("Send the guess"); assertEquals(emptyList<String>(), sent)
        assertTrue("nothing of it is told", told.filter { it.first == "draft" && it.second >= 0 }.all { it.second == Draft(1, "").digits(6) })
        show(table(2, six(2), turn = 0, nth = 6))
        assertTrue(rule.onAllNodes(hasTestTag("keys rest")).fetchSemanticsNodes(false).isEmpty())
        assertTrue(status(), "Your turn" in status())
        type("silver"); assertEquals("draft" to Draft(1, "silver").digits(6), told.last())
        key("Send the guess"); assertEquals(listOf("""{"type":"guess","cloth":1,"word":"silver"}"""), sent)
    }

    /** The turn ends with a counted guess: while it is on its way no second row of mine invites to type. Whoever types all the same (the word may come back) sees the letters. */
    @Test fun whileMyGuessIsOnItsWayNoSecondRowWaitsForMe() {
        page(); show(table(1, six(2), turn = 0, nth = 6)); type("silver"); key("Send the guess"); busy = true; rule.waitForIdle()
        assertTrue(loom(), "On its way: S I L V E R." in loom()); shot("on-its-way"); assertFalse(loom(), "You are typing" in loom())
        type("si"); assertTrue(loom(), "You are typing: S I." in loom())
    }

    @Test fun begunLettersWaitForTheNextTurnAndNobodyElseSeesThem() {
        page(); show(table(1, six(2), turn = 0, nth = 6)); type("sil")
        show(table(2, six(2), turn = 1, nth = 7, events = listOf(GameEvent("passed", 0, Json.parseToJsonElement("""{"to":1}""")))))
        assertEquals("the others see them no longer", "draft" to Draft(1, "").digits(6), told.last())
        assertFalse(loom(), "S I L" in loom()); assertTrue(status(), "Your time is up. Contact is guessing." in status())
        show(table(3, six(3), turn = 0, nth = 8)); assertTrue(loom(), "You are typing: S I L." in loom())
        assertEquals("draft" to Draft(1, "sil").digits(6), told.last())
        type("ver"); key("Send the guess"); assertTrue(sent.single(), "silver" in sent.single())
    }

    @Test fun whoeverWaitsSeesTheLettersOnTheRowWhereTheyWillStand() {
        page(); show(table(1, six(3), turn = 1, nth = 6), 1 to Draft(1, "slo"))
        assertTrue(loom(), "Contact is typing: S L O." in loom())
        show(table(1, six(3), turn = 1, nth = 6)); assertTrue(loom(), "Contact is guessing." in loom())
        // Of three, only the one on turn is seen, whatever another app says.
        show(table(2, six(3), turn = 2, nth = 6, people = 3), 1 to Draft(1, "slo")); assertFalse(loom(), "S L O" in loom())
    }

    @Test fun aWordOfAnotherLengthNeedsItsOwnNumberOfLetters() {
        page(); show(table(1, four(1), turn = 0, nth = 7))
        type("bir"); key("Send the guess"); assertTrue(status(), "Four letters, please" in status())
        type("dx"); assertTrue("a fifth letter is not taken", "You are typing: B I R D." in loom())
        key("Send the guess"); assertEquals("""{"type":"guess","cloth":2,"word":"bird"}""", sent.single())
    }

    @Test fun betweenTwoWordsItIsNobodysTurnAndTheNextLengthIsSaid() {
        page(); val t = table(1, listOf(done, emptyList(), emptyList(), emptyList()), turn = 1, nth = 3, between = true); show(t)
        assertFalse(t.myTurn()); assertFalse(t.copy(you = 1).myTurn())
        assertTrue(rule.onAllNodes(hasContentDescription("Word 2 comes next, with six letters.", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        shot("word-done")
    }

    @Test fun theNumberOfTheLettersHasAPlaceMoreWhereAWordIsLonger() {
        for (d in listOf(Draft(0, ""), Draft(3, "zzzzzz"), Draft(2, "cr"), Draft(1, "bird"))) assertEquals(d, Draft.of(d.digits(6), 6))
        assertEquals("the same number as the service's", 4 * 387420489 - 1, Draft(3, "zzzzzz").digits(6))
        assertNull(Draft.of(4 * 387420489, 6))
        assertEquals(5, Draft.placesOf(listOf(5, 5, 5, 5))); assertEquals(6, Draft.placesOf(listOf(4, 5, 5, 5)))
    }

    // ---- how it looks, on both sides of a turn

    private fun looks(name: String, people: List<Int> = listOf(2), least: Float = 19f, rolls: Int = 7) {
        page()
        for (night in listOf(false, true)) for (n in people) {
            dark = night; val s = "$name-$n${if (night) "-dark" else ""}"
            fun seen(what: String) {
                shot("$s-$what")
                assertEquals("$s-$what", emptyList<String>(), rule.stumblesHere() + cut())
                rule.onAllNodes(hasTestTag("small points"), true).fetchSemanticsNodes(false).forEach { b -> // lying down with six, half of the last one's points was cut away
                    val rows = b.children.map { it.boundsInRoot to it.size }; assertTrue("$s-$what: all points stand whole: $rows", rows.size == n && rows.all { (r, z) -> z.height >= 9 * rule.density.density && r.height >= z.height - 1f && r.bottom <= b.boundsInRoot.bottom + 0.5f } && rows.minOf { it.second.height } * 1.5f > rows.maxOf { it.second.height })
                }
                val keys = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNodes(false).filter { it.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull()?.length == 1 }
                assertEquals("$s-$what: all letters are there", 26, keys.size)
            }
            clock = ClockNow(30_000, 21_000, true, "You")
            show(table(1, six(4), turn = 0, nth = 7, people = n)); type("silv"); seen("mine")
            clock = ClockNow(30_000, 12_000, false, "Contact")
            show(table(2, six(5), turn = 1, nth = 8, people = n), 1 to Draft(1, "sil")); seen("theirs")
            clock = null
            show(table(3, four(2), turn = 1, nth = 9, people = n), 1 to Draft(2, "bi")); seen("four-letters")
            val rows = if (n > 4) 10 else if (n > 2) 9 else 8
            show(table(4, six(rows), turn = 0, nth = 12, people = n)); type("silve"); seen("last-row"); if (n < rolls) whole("$s-last-row", n, least)
        }
    }
    /** Every row of the loom is in sight at once: nothing is rolled up, nothing has to be moved with a finger. */
    private fun whole(what: String, people: Int, least: Float) {
        val board = rule.onNodeWithTag("board").fetchSemanticsNode().size; val loom = rule.onNodeWithTag("loom").fetchSemanticsNode().size; val one = rule.density.density
        val g = listOf(false, true).map { FourGeo(Size(board.width.toFloat(), board.height.toFloat()), rule.density, if (people > 4) 11 else if (people > 2) 10 else 9, 0, it, false, 6, true) }.minBy { kotlin.math.abs(it.loom.height - loom.height) }
        assertEquals("$what: the loom is the one that is measured here", g.loom.height, loom.height.toFloat(), 2f)
        assertFalse("$what: ${g.rows} of ${g.all} rows on a board of ${board.height / one} dp", g.rolls)
        assertTrue("$what: a letter of ${g.r / one} dp", g.r / one >= least)
    }
    @Test fun bothSidesOfATurn() = looks("phone", listOf(2, 4, 6))
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun onASmallPhone() = looks("small", listOf(2, 4, 6))
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun withTheLargestText() = looks("large-text", listOf(2, 6))
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("land", listOf(2, 4, 6), 17f)
    /** The same under the bars of a real phone, which take a quarter of the height: there the eleven rows of six people roll, or their letters could not be read. */
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDownUnderTheBarsOfARealPhone() { bars = 64 to 24; looks("land-real", listOf(2, 4, 6), 15f, rolls = 6) }
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onATablet() = looks("tablet", listOf(2, 6))

    // ---- the turn goes over, and a square is sewn on or taken off

    @Test fun theTurnGoesOverInStagesAndNeverHoldsTheFingersUp() {
        moving(); put(table(1, six(2), turn = 1, nth = 5)); pass(3000)
        put(table(2, six(2), turn = 0, nth = 6))
        for (at in listOf(60L, 200L, 360L)) { pass(if (at == 60L) 60 else 150); shot("over-to-me-$at") }
        type("si"); pass(32); assertTrue("typed while it runs", "You are typing: S I." in loom())
        pass(600); shot("over-to-me-done")
        put(table(3, six(2), turn = 1, nth = 7)); pass(200); shot("over-to-them-200"); pass(700); shot("over-to-them-done")
    }

    /** Seen on two phones: "Time!" lay over the whole board while the next one was typing already. */
    @Test fun theSignOfTheTimeNeverCoversTheBoardOfTheNextOne() {
        fun sign() = rule.onAllNodes(hasTestTag("time-up"), true).fetchSemanticsNodes(false).isNotEmpty()
        clock = ClockNow(30_000, 900, false, "Contact"); moving(); put(table(1, six(2), turn = 1, nth = 5)); pass(1200)
        assertFalse("the time of the other one is up", sign())
        clock = ClockNow(30_000, 30_000, true, "You"); put(table(2, six(2), turn = 0, nth = 6)); pass(120); assertFalse("now it is my turn", sign())
        type("si"); pass(200); assertFalse(sign()); assertTrue(loom(), "You are typing: S I." in loom()); shot("time-was-up-over-to-me")
        clock = ClockNow(30_000, 900, true, "You"); put(table(3, six(3), turn = 0, nth = 8)); pass(1300)
        assertTrue("whose time it was sees it", sign()); shot("time-is-up-mine")
        pass(1500); assertFalse(sign())
    }

    @Test fun withoutMovementTheTurnIsThereAtOnce() {
        page(); show(table(1, six(2), turn = 1, nth = 5)); show(table(2, six(2), turn = 0, nth = 6)); shot("still-over-to-me")
        assertTrue(status(), "Your turn" in status())
    }

    @Test fun aSquareIsSewnOnAndTakenOffBetweenTwoWords() {
        moving(); put(table(1, listOf(done, emptyList(), emptyList(), emptyList()), turn = 1, nth = 3, between = true)); pass(6000)
        put(table(2, listOf(done, emptyList(), emptyList(), emptyList()), turn = 0, nth = 4, events = Woven.next(1)))
        for (k in 1..5) { pass(210); shot("sewn-on-$k") }
        pass(1500); assertTrue(loom(), "It has six letters." in loom())
        put(table(3, listOf(done, listOf("0:garden", "1:silver"), emptyList(), emptyList()), turn = 1, nth = 5, between = true)); pass(6000)
        put(table(4, listOf(done, listOf("0:garden", "1:silver"), emptyList(), emptyList()), turn = 1, nth = 6, events = Woven.next(2)))
        for (k in 1..5) { pass(210); shot("taken-off-$k") }
        pass(1500); assertTrue(loom(), "It has four letters." in loom())
    }

    // ---- what the host chooses

    @Test fun theHostChoosesTheLettersAndTheTimeAndAnOlderAppIsNamed() {
        val picked = ArrayList<String>(); var seats by mutableStateOf(listOf(Seat("a0", four = true, alone = true, turns = true), Seat("a1", four = true, alone = true, turns = true))); var you by mutableStateOf(0)
        rule.setContent { AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.background(Ui.c.bg)) {
            Lobby(Table("l", "words", "", 0, "lobby", 1, seats, you, 1, 6, clock = 30, four = true, letters = 0, twist = true), names.take(2), false, { _, _ -> }, {}, {}, { picked += "four $it" }, { picked += "clock $it" }, {}, {}, false, {}, onLetters = { picked += "letters $it" })
        } } } }
        fun choose(text: String) { val n = rule.onAllNodes(hasText(text) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes(false).single(); rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle() }
        choose("Only 5 letters"); choose("Mixed"); choose("15 s"); choose("No limit")
        assertEquals(listOf("letters 5", "letters 0", "clock 15", "clock 0"), picked)
        assertTrue("nothing is written when the time is up" in rule.wordsHere() || "nothing is written" in rule.wordsHere())
        captureScreenRoboImage("build/shots/turns/lobby.png"); dark = true; rule.waitForIdle(); captureScreenRoboImage("build/shots/turns/lobby-dark.png")
        seats = listOf(seats[0], Seat("a1", four = true, alone = true)); rule.waitForIdle()
        assertTrue("The app of Contact is older" in rule.wordsHere())
        you = 1; seats = seats.map { it.copy(turns = true) }; rule.waitForIdle()
        assertTrue("Words of four, five and six letters" in rule.wordsHere())
    }
}
