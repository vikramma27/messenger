package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Duel
import app.relay.core.GameEvent
import app.relay.core.Room as Table
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.core.json
import app.relay.games.ClockNow
import app.relay.games.Draft
import app.relay.games.EndScore
import app.relay.games.FourGeo
import app.relay.games.FourWords
import app.relay.games.LocalCallStrip
import app.relay.games.LocalDrafts
import app.relay.games.LocalHere
import app.relay.games.LocalTell
import app.relay.games.LocalTurnClock
import app.relay.games.cloths
import app.relay.games.lettersOf
import app.relay.games.objs
import app.relay.games.rememberHue
import app.relay.games.int
import app.relay.games.score
import app.relay.games.tellOf
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.Day
import app.relay.ui.Dye
import app.relay.ui.LocalHaptics
import app.relay.ui.Night
import app.relay.ui.Say
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Four words, one after the other, as the service would send them, woven here from the hidden words and the rows: a row is "seat:word", or "seat@place" for the lamp. */
internal object Woven {
    val WORDS = listOf("crane", "paper", "bunch", "tooth")

    fun marks(w: String, answer: String): String {
        val m = CharArray(w.length) { '-' }; val left = answer.groupingBy { it }.eachCount().toMutableMap()
        for (i in w.indices) if (w[i] == answer[i]) { m[i] = 'g'; left[w[i]] = left.getValue(w[i]) - 1 }
        for (i in w.indices) if (m[i] != 'g' && (left[w[i]] ?: 0) > 0) { m[i] = 'y'; left[w[i]] = left.getValue(w[i]) - 1 }
        return String(m)
    }

    /** [turn] from 0: they guess one after the other, and it is that one's turn, the [nth] of the game. */
    fun game(rows: List<List<String>>, words: List<String> = WORDS, seat: Int = 0, over: Boolean = false, stopped: List<Int> = emptyList(), hints: Boolean = true, out: List<Int> = emptyList(), between: Boolean = false, people: Int = 2, turn: Int = -1, nth: Int = 0): String {
        val tries = if (turn >= 0) (if (people > 4) 11 else if (people > 2) 10 else 9) else if (people > 4) 9 else if (people > 2 || people == 1) 8 else 7; val par = if (people == 1) 6 else tries // alone: two rows of extra time
        fun shut(k: Int) = rows.getOrElse(k) { emptyList() }.let { x -> x.size >= tries || x.any { it.drop(2) == words[k] } }
        val done = words.indices.takeWhile { shut(it) }.size; val now = if (over || between) (done - 1).coerceAtLeast(rows.indexOfLast { it.isNotEmpty() }).coerceIn(0, 3) else done.coerceAtMost(3)
        val points = IntArray(people); val placed = IntArray(people); val letters = IntArray(people); val found = IntArray(people)
        val cloths = words.mapIndexed { k, word ->
            val at = IntArray(word.length) { -1 }; val near = ArrayList<Pair<Char, Int>>(); val known = HashMap<Char, Int>(); var by = -1
            val told = rows.getOrElse(k) { emptyList() }.mapIndexed { row, r ->
                val who = r.take(1).toInt()
                if (r[1] == '@') { val p = r.drop(2).toInt(); at[p] = -2; known.merge(word[p], 1, ::maxOf); return@mapIndexed """{"by":$who,"pos":$p,"letter":"${word[p]}"}""" }
                val g = r.drop(2); val m = marks(g, word); val f = CharArray(word.length) { '-' }; var n = 0
                for (ch in g.toSet()) {
                    val all = (word.indices).filter { g[it] == ch }; var fresh = all.count { m[it] != '-' } - (known[ch] ?: 0); val shown = all.count { m[it] != '-' }
                    for (i in all) if (m[i] == 'y' && fresh > 0) { fresh--; f[i] = 'n'; n++; letters[who]++ } else if (m[i] == 'g' && at[i] == -1) { at[i] = who; f[i] = 'p'; n += 2; placed[who]++ }
                    known[ch] = maxOf(known[ch] ?: 0, shown, (word.indices).count { word[it] == ch && at[it] != -1 })
                }
                for (i in word.indices) if (f[i] == 'n') near += g[i] to who
                if (g == word) { by = who; if (row < par) n += 5; found[who]++ }
                points[who] += n
                """{"by":$who,"word":"$g","marks":"$m","finds":"${String(f)}","points":$n}"""
            }
            val shut = by >= 0 || told.size >= tries
            val open = known.flatMap { (ch, n) -> val left = n - (word.indices).count { word[it] == ch && at[it] != -1 }; near.filter { it.first == ch }.takeLast(left.coerceAtLeast(0)) }.sortedBy { near.indexOf(it) }
            """{"state":"${if (by >= 0) "found" else if (shut) "closed" else if (over) "left" else if (k > now) "coming" else "open"}","by":$by,"rows":[${told.joinToString(",")}],""" +
                """"places":[${(word.indices).joinToString(",") { """{"letter":"${if (at[it] != -1 || shut || over) word[it] else ""}","by":${at[it]}}""" }}],"near":[${open.joinToString(",") { """{"letter":"${it.first}","by":${it.second}}""" }}]""" +
                (if (shut || over) ""","answer":"$word"""" else if (hints && k == now) ""","fit":${maxOf(1, 2300 shr (2 * told.size))},"lamp":${told.none { it.startsWith("""{"by":$seat,"pos"""") }}""" else "") + "}"
        }
        val left = (0 until people).filter { it !in out }.ifEmpty { listOf(0) }; val worth = { i: Int -> points[i] * 10 + found[i] }
        val win = if (people == 1) (if (words.indices.all { k -> rows.getOrElse(k) { emptyList() }.let { x -> x.size <= par && x.any { it.drop(2) == words[k] } } }) listOf(0) else emptyList()) else left.filter { worth(it) == left.maxOf(worth) }; val ranks = (left.sortedByDescending(worth) + out).distinct()
        return """{"kind":"words4","turn":${if (over) -1 else if (turn >= 0) turn else seat},${if (turn >= 0) "\"nth\":$nth,\"first\":0," else ""}"letters":[${words.joinToString(",") { "${it.length}" }}],"phase":"${if (over) "over" else if (between) "between" else "play"}","at":$now,"seat":$seat,"twist":$hints,"tries":$tries,${if (people == 1) "\"par\":6," else ""}"cloths":[${cloths.joinToString(",")}],
            "players":[${(0 until people).joinToString(",") { """{"seat":$it,"out":${it in out},"done":${over || it in stopped},"words":${found[it]},"placed":${placed[it]},"letters":${letters[it]},"points":${points[it]}}""" }}],
            "legal":[${if (over || seat in stopped) "" else """{"type":"stop"}"""}],"result":${if (over) """{"winner":${win.firstOrNull() ?: -1},"ranks":[${ranks.joinToString(",")}],"scores":[${points.joinToString(",")}],"places":[${(0 until people).joinToString(",") { i -> "${1 + left.count { worth(it) > worth(i) }}" }}],"winners":[${win.joinToString(",")}]}""" else "null"}}"""
    }

    fun table(rev: Long, game: String, events: List<GameEvent> = emptyList(), bot: Boolean = false, id: String = "four$rev", you: Int = 0, people: Int = 2): Table {
        val over = "\"phase\":\"over\"" in game; val between = "\"phase\":\"between\"" in game
        return Table(id, if (people == 1) "words4alone" else "words4", "", 0, if (over) "done" else "playing", rev, List(people) { Seat("a$it", bot = bot && it > 0, online = true, four = true, alone = people == 1, turns = "\"nth\"" in game) }, you, 1, 6, 0, game = Json.parseToJsonElement(game).jsonObject, events = events,
            duels = if (over && people == 2) listOf(Duel("a1", "words", 4, 2, 1, "wldwlww")) else null, here = List(people) { it }, four = true, settlesIn = if (between) 3000 else 0, got = if (between) app.relay.core.mono() else 0)
    }
    /** The next word begins. */
    fun next(k: Int) = listOf(GameEvent("next", -1, Json.parseToJsonElement("""{"cloth":$k}""")))
    fun guess(seat: Int, cloth: Int, row: Int, vararg more: Pair<String, Int>) = listOf(GameEvent("guess", seat, Json.parseToJsonElement("""{"cloth":$cloth,"row":$row}"""))) + more.map { (what, by) -> GameEvent(what, by, Json.parseToJsonElement("""{"cloth":$cloth}""")) }

    val START = listOf<List<String>>(emptyList(), emptyList(), emptyList(), emptyList())
    val DONE = listOf("0:react", "1:carol", "0:crate", "1:crane")
    /** The first word, with some rows. */
    val FIRST = listOf(DONE.take(3), emptyList(), emptyList(), emptyList())
    /** The second word, after two guesses. */
    val MIDDLE = listOf(DONE, listOf("1:apple", "0:super"), emptyList(), emptyList())
    val LATE = listOf(DONE, listOf("1:apple", "0:super", "1:viper", "0:piper", "1:taper", "0:caper"), emptyList(), emptyList())
    val LAMP = listOf(DONE, listOf("1:apple", "0:paper"), listOf("0:lunch", "0:bunch"), listOf("1:motor", "0:about", "0@4"))
    /** In turns, words of several lengths, in the middle of one of six letters: seat [turn] guesses. */
    fun turns(rev: Long, people: Int = 2, turn: Int = 1) = table(rev, game(listOf(DONE, listOf("1:garden", "0:sister", "1:simple", "0:liquid", "1:sliver").map { "${it[0].digitToInt() % people}${it.drop(1)}" }, emptyList(), emptyList()), listOf(DONE.last().drop(2), "silver", "bird", "planet"), people = people, turn = turn, nth = DONE.size + 5), people = people)
    val END = listOf(DONE, listOf("1:apple", "0:paper"), listOf("0:lunch", "0:bunch"), listOf("1:motor", "0:about", "0@4", "1:youth", "0:booth", "1:forth", "0:month"))
}

/** Hushword together on the screen, from hand-written tables: how it looks everywhere, what a finger does, what is told to whom. Pictures in build/shots/four. */
@RunWith(RobolectricTestRunner::class)
class FourWordsTest {
    @get:Rule val rule = createComposeRule()

    private val all = listOf("You", "Contact", "Host", "Guest", "Player 5", "Player 6")
    private val names get() = all.take(shown?.seats?.size ?: 2)
    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var drafts by mutableStateOf(emptyMap<Int, Int>())
    private var busy by mutableStateOf(false)
    private var here by mutableStateOf<List<Int>?>(listOf(0, 1))
    private val sent = ArrayList<String>()
    private val told = ArrayList<Pair<String, Int>>()

    /** The height that a real phone keeps for itself, in dp: its bar, the line of news above the game, and the bar at the foot. */
    private var bars by mutableStateOf(0 to 0)
    private var offer by mutableStateOf(false)
    private var clock by mutableStateOf<ClockNow?>(null)

    private fun page(still: Boolean = true) = rule.setContent {
        val t = shown ?: return@setContent
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false, LocalDrafts provides drafts, LocalHere provides here, LocalTell provides { a, b -> told += a to b }, LocalTurnClock provides clock, LocalCallStrip provides if (offer) theOffer else null) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(top = bars.first.dp, bottom = bars.second.dp)) {
                    TopBar("Hushword", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        FourWords(t, names, busy, { sent += it.toString() }, { if (t.status == "done") Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(androidx.compose.ui.unit.Dp(8f))) { t.duels?.firstOrNull()?.let { EndScore(t, "Contact", it.score()) }; Button("Play again") {} } }, true)
                    }
                }
            }
        }
    }
    /** Seen on a virtual phone: the computer guessed a second after the time had run out, and the sentence about it was gone before anybody could read it. All guess at the same time here. */
    @Test fun thatTheTimeRanOutStaysUntilItIsRead() {
        fun at(rev: Long, rows: Int, by: Int, mine: Int) = Woven.table(rev, Woven.game(listOf(Woven.DONE.take(rows), emptyList(), emptyList(), emptyList())), Woven.guess(by, 0, rows - 1), id = "late")
            .let { t -> t.copy(clock = 30, seats = t.seats.orEmpty().mapIndexed { i, s -> s.copy(played = if (i == 0) mine else 0) }) }
        rule.mainClock.autoAdvance = false
        var t by mutableStateOf(at(1, 1, 1, 0))
        rule.setContent { AppTheme(Theme.LIGHT, 1f, true) { app.relay.games.TurnNews(t, listOf("You", "Contact"), true, false, {}, {}, {}, {}) { } } }
        fun put(x: Table, ms: Long) { t = x; rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
        fun said() = "Your time ran out. Nothing was written." in rule.wordsHere()
        put(t, 100); assertFalse("nothing has run out", said())
        put(at(2, 2, 0, 1), 300); assertTrue("it is said", said())
        put(at(3, 3, 1, 1), 5_000); assertTrue("the other one guessed at once: it can still be read", said())
        put(t, 5_000); assertFalse("it is no news any more", said())
        put(at(4, 3, 0, 2), 300); assertTrue("once more", said())
        put(at(5, 3, 0, 0), 300); assertFalse("a guess of one's own takes it away at once", said())
    }

    private fun show(t: Table, theirs: Draft? = null) { drafts = theirs?.let { mapOf(1 to it.number) } ?: emptyMap(); shown = t; rule.waitForIdle() }
    /** With movement, on a clock that is moved by hand: the first frames only load fonts and measure. */
    private fun moving() { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.mainClock.autoAdvance = false; page(false) }
    private fun pass(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun put(t: Table) { shown = t; rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
    /** What does not stand there to its end. */
    private fun cut() = rule.onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false).filter { it.size.width > 0 && it.size.height > 0 }.mapNotNull { n ->
        val l = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()
        l?.takeIf { it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1) }?.layoutInput?.text?.text
    }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/four/$name.png") }

    private fun node(text: String) = rule.onAllNodes((hasText(text) or hasContentDescription(text, substring = true)) and SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null }).onLast()
    private fun press(text: String) { val n = node(text).fetchSemanticsNode(); rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle() }
    private fun type(word: String) = word.forEach { ch -> val n = rule.onAllNodes(hasContentDescription(ch.uppercase()) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).fetchSemanticsNodes(false).first { it.config[SemanticsProperties.ContentDescription] == listOf(ch.uppercase()) }; rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle() }
    private fun loom() = rule.onNodeWithTag("loom").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
    private fun cloth(n: Int) = rule.onAllNodes(hasContentDescription("Word $n: ", substring = true)).fetchSemanticsNodes(false).single().config[SemanticsProperties.ContentDescription].single()
    private fun status() = rule.onNodeWithTag("status", true).fetchSemanticsNode().let { n -> n.children.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString(" ") { it.text } }

    // ---- how it looks

    /** The states of a game, by day and by night, and the last word on a phone of the usual size. */
    @Test fun allStatesByDayAndNight() {
        page()
        for (night in listOf(false, true)) {
            dark = night; val s = if (night) "-dark" else ""
            show(Woven.table(1, Woven.game(Woven.START))); shot("start$s")
            show(Woven.table(2, Woven.game(Woven.MIDDLE)), Draft(1, "vip")); type("pap"); shot("middle$s")
            show(Woven.table(6, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList()), between = true), id = "seen")); shot("between$s")
            show(Woven.table(7, Woven.game(Woven.MIDDLE), id = "again"), Draft(1, "vip")); press("Word 1: "); shot("again$s")
            show(Woven.table(4, Woven.game(Woven.LATE)), Draft(1, "pap")); type("pape"); shot("last-row$s")
            show(Woven.table(5, Woven.game(Woven.END, over = true))); shot("end$s")
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheSmallestPhone() = sizes("small")
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun onALowPhone() = sizes("low")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheSmallestPhoneWithTheLargestText() = sizes("small-large-text")
    @Config(qualifiers = "w411dp-h891dp-420dpi", fontScale = 2f) @Test fun withTheLargestText() = sizes("large-text")
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun lyingDown() = sizes("land")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onATablet() = sizes("tablet")
    @Config(qualifiers = "w360dp-h340dp-xhdpi") @Test fun inHalfAScreen() = sizes("half")

    /** Where the four cloths stand: all of them on the board, none on another, and everybody's points there, not one of them cut. */
    private fun standsWhole(what: String, t: Table) {
        assertEquals(what, emptyList<String>(), rule.crookedHere() + cut())
        val board = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
        val cells = rule.onAllNodes(hasContentDescription("Word ", substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).fetchSemanticsNodes(false).map { it.boundsInRoot }
        assertEquals("$what: all four words are there", 4, cells.size)
        for (x in cells) assertTrue("$what: $x is inside of $board", x.left >= board.left - 1 && x.right <= board.right + 1 && x.top >= board.top - 1 && x.bottom <= board.bottom + 1)
        t.game!!.objs("players").forEachIndexed { i, p ->
            val said = "${if (i == 0) "You, circle" else "Contact, square"}, ${p.int("points")} points"
            val n = rule.onAllNodes(hasContentDescription(said, substring = true)).fetchSemanticsNodes(false).firstOrNull() ?: throw AssertionError("$what: not there: $said")
            assertTrue("$what: $said is cut: ${n.boundsInRoot} of ${n.size}", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1)
        }
        // In half a screen the points stand one below the other in a narrow place: each whole in it, with its number.
        rule.onAllNodes(hasTestTag("small points")).fetchSemanticsNodes(false).singleOrNull()?.let { box ->
            val rows = box.children.map { it.positionInRoot.y to it.size.height }
            assertEquals("$what: everybody's points", 2, rows.size)
            for ((y, high) in rows) assertTrue("$what: points at $y, $high high, stand out of their place ${box.positionInRoot.y} + ${box.size.height}", y >= box.positionInRoot.y - 1 && y + high <= box.positionInRoot.y + box.size.height + 1)
            assertTrue("$what: they stand on each other: $rows", rows[1].first >= rows[0].first + rows[0].second - 1)
        }
    }

    /** Several at the table: each has a strip with their points and the letters they are typing, all of them whole and none too small to be read. */
    private fun crowds(name: String, vararg sizes: Int) {
        page()
        val rows = listOf(listOf("0:react", "1:carol", "2:crate", "1:crane"), listOf("1:apple", "2:super"), emptyList(), emptyList())
        for (n in sizes) {
            val t = Woven.table(71L + n, Woven.game(rows, people = n), people = n)
            here = List(n) { it }; show(t); drafts = (1 until n).associateWith { Draft(1, listOf("vip", "gourd", "", "wh", "salty")[it - 1]).number }; rule.waitForIdle()
            type("pap"); shot("$name-$n")
            assertEquals("$name, $n people", emptyList<String>(), rule.crookedHere() + cut() + rule.stumblesHere())
            for (i in 1 until n) {
                val word = listOf("vip", "gourd", "", "wh", "salty")[i - 1]; val said = "${names[i]}, ${app.relay.games.shapeNames[i]}, "
                val node = rule.onAllNodes(hasContentDescription(said, substring = true)).fetchSemanticsNodes(false).single()
                val spoken = node.config[SemanticsProperties.ContentDescription].single()
                assertEquals("$name, $n people: $spoken", word.isNotEmpty(), spoken.endsWith("typing ${word.uppercase().toList().joinToString(" ")}"))
                assertTrue("$name, $n people: ${names[i]} is cut: ${node.boundsInRoot} of ${node.size}", node.boundsInRoot.height >= node.size.height - 1 && node.boundsInRoot.width >= node.size.width - 1)
            }
            // Their letters: each on one line, at least as large as the smallest text of the app where there is room for strips.
            if (rule.onAllNodes(hasTestTag("hands")).fetchSemanticsNodes(false).isNotEmpty()) for (l in letterHeights()) assertTrue("$name, $n people: a letter of ${l / rule.density.density} dp", l >= 9.5f * rule.density.density)
            val board = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
            assertTrue("$name, $n people: the board has room: $board", board.height >= 150 * rule.density.density || rule.onAllNodes(hasTestTag("hands")).fetchSemanticsNodes(false).isEmpty())
        }
        val n = sizes.last(); val end = listOf(rows[0], listOf("1:apple", "2:super", "0:paper"), listOf("0:lunch", "2:bunch"), listOf("1:motor", "0:about", "0@4", "1:youth", "2:tooth"))
        show(Woven.table(81, Woven.game(listOf(rows[0], emptyList(), emptyList(), emptyList()), between = true, people = n), id = "crowd", people = n)); shot("$name-$n-between")
        assertEquals("$name, between", emptyList<String>(), rule.crookedHere() + cut())
        show(Woven.table(82, Woven.game(end, over = true, people = n), people = n)); shot("$name-$n-end")
        assertEquals("$name, the end", emptyList<String>(), rule.crookedHere() + cut())
    }
    /** How large the letters in the strips are. */
    private fun letterHeights() = rule.onNodeWithTag("hands", true).fetchSemanticsNode().let { h ->
        val out = ArrayList<Float>(); fun go(n: androidx.compose.ui.semantics.SemanticsNode) { n.children.forEach { go(it) }; n.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text?.takeIf { it.length == 1 && it[0] in 'A'..'Z' }?.let { ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { l -> n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(l) }.firstOrNull()?.let { l -> out += with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() } } } }
        go(h); out
    }
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun severalPeopleOnAPhone() = crowds("crowd", 3, 4, 6)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun severalPeopleOnTheSmallestPhone() = crowds("crowd-small", 3, 6)
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun severalPeopleWithTheLargestText() = crowds("crowd-large-text", 3, 6)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun severalPeopleLyingDown() = crowds("crowd-land", 3, 6)
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun severalPeopleOnATablet() = crowds("crowd-tablet", 5)
    @Config(qualifiers = "w1200dp-h900dp-land-xhdpi") @Test fun severalPeopleOnATabletLyingDown() = crowds("crowd-tablet-land", 5)
    @Config(qualifiers = "w1200dp-h900dp-land-xhdpi") @Test fun onATabletLyingDown() = sizes("tablet-land")

    /** A service from before four words alone still gives one person one word: before the start nothing else is promised. */
    @Test fun aloneTheLobbyPromisesOnlyWhatTheServiceKnows() {
        var knows by mutableStateOf(false)
        rule.setContent { AppTheme(Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { app.relay.games.Lobby(
            Table("lobby", "words", "", 0, "lobby", 1, listOf(Seat("a0", online = true, four = true, alone = knows)), 0, 1, 6, 0, four = true), listOf("You"), false, { _, _ -> }, {}, {}, {}, {}, {}, {}, false, {},
        ) } } }
        val alone = hasText("One word after the other, with points for each.", substring = true)
        rule.waitForIdle(); shot("lobby-alone-before")
        assertEquals("nothing about one alone", 0, rule.onAllNodes(alone).fetchSemanticsNodes(false).size); rule.onNode(hasText("TWO OR MORE PLAYERS", ignoreCase = true)).assertExists()
        knows = true; rule.waitForIdle(); shot("lobby-alone")
        rule.onNode(alone).assertExists(); assertEquals(0, rule.onAllNodes(hasText("TWO OR MORE PLAYERS", ignoreCase = true)).fetchSemanticsNodes(false).size)
    }

    /** Seen on an upright tablet: the cells were as small as on a phone, and a third of the board stood empty under them. */
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun theLoomFillsAnUprightTablet() = roomy("tablet", 66f)
    @Config(qualifiers = "w1200dp-h900dp-land-xhdpi") @Test fun theLoomFillsATabletLyingDown() = roomy("tablet-land", 60f)

    private fun roomy(name: String, least: Float) {
        page()
        for (n in listOf(2, 5)) {
            here = List(n) { it }; show(Woven.table(90L + n, Woven.game(Woven.MIDDLE, people = n), people = n)); shot("$name-room-$n")
            val board = rule.onNodeWithTag("board").fetchSemanticsNode().size; val loom = rule.onNodeWithTag("loom").fetchSemanticsNode().size
            val g = FourGeo(Size(board.width.toFloat(), board.height.toFloat()), rule.density, if (n == 2) 7 else 9, if (n == 2) 1 else 0, false, n > 2)
            assertEquals("$name, $n people: the loom is the one that is measured here", g.loom.height, loom.height.toFloat(), 2f)
            assertTrue("$name, $n people: a letter of ${g.r / rule.density.density} dp", g.r / rule.density.density >= least)
            assertTrue("$name, $n people: the rows take ${(g.end - g.beam) / board.height} of the height", (g.end - g.beam) / board.height >= 0.78f)
        }
    }

    /** Seen on an upright tablet: the winner's card covered half of the places, and it stood far from the rest of the end with nothing between them. */
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun theEndStandsTogetherOnATablet() = together("tablet")
    @Config(qualifiers = "w1200dp-h900dp-land-xhdpi") @Test fun theEndStandsTogetherOnATabletLyingDown() = together("tablet-land")
    /** Seen on a virtual tablet lying down, with the list of games beside the table: "Play again" lay half under the lower edge. */
    @Config(qualifiers = "w816dp-h752dp-land-xhdpi") @Test fun theEndIsWholeBesideTheListOnATablet() = together("tablet-beside")
    @Test fun theEndStandsTogetherOnAPhone() = together("phone")
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun theEndStandsTogetherOnAPhoneLyingDown() = together("land")

    private fun together(name: String) {
        page()
        val again = hasText("Play again") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        for (n in listOf(2, 5)) {
            show(Woven.table(95L + n, Woven.game(Woven.END, over = true, people = n), people = n)); shot("$name-together-$n"); val what = "$name, $n people"
            for (gone in listOf("You, circle", "Contact, square")) assertEquals("$what: the places have stepped back", 0, rule.onAllNodes(hasContentDescription(gone, substring = true)).fetchSemanticsNodes(false).size)
            val stage = rule.onNodeWithTag("finale").fetchSemanticsNode().boundsInRoot; val won = rule.onNode(hasText("You won")).fetchSemanticsNode().boundsInRoot
            val rest = listOf(rule.onNode(again).fetchSemanticsNode().boundsInRoot, rule.onNodeWithTag("who found what").fetchSemanticsNode().boundsInRoot); val d = rule.density.density
            if (name.startsWith("tablet")) rule.onNode(again).fetchSemanticsNode().let { b -> val under = b.positionInRoot.y + b.size.height - stage.bottom; assertTrue("$what: \"Play again\" lies ${under / d} dp under the edge", under <= 1) }
            if (stage.width > stage.height * 1.3f || rest[1].left >= won.right) assertEquals("$what: the banner hangs in the middle of its half", stage.center.y, won.center.y, 24 * d)
            else {
                val top = rest.minOf { it.top }; val foot = rest.maxOf { it.bottom }
                assertTrue("$what: ${(top - won.bottom) / d} dp between the banner and the rest", top >= won.bottom - 1 && (n == 2 || top - won.bottom <= 24 * d)) // for two the card with the score between them may stand there
                if (name == "tablet") assertEquals("$what: as much room above as below", won.top - stage.top, stage.bottom - foot, 60 * d)
            }
        }
    }

    /** With movement: the banner comes down alone, into the middle; as the result rises it goes up, and the two never stand on each other. */
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun theBannerMakesRoomForTheResult() {
        moving(); put(Woven.table(98, Woven.game(Woven.END, over = true, people = 5), people = 5)); val d = rule.density.density
        fun banner() = rule.onAllNodes(hasText("You won")).fetchSemanticsNodes(false).singleOrNull()
        var last = 0f; var steps = 0
        repeat(60) { k ->
            pass(100); val b = banner() ?: return@repeat; steps++
            if (steps in listOf(2, 5, 9, 12, 16)) shot("tablet-end-moving-$steps")
            val table = rule.onAllNodes(hasTestTag("who found what")).fetchSemanticsNodes(false).singleOrNull()
            if (table != null) assertTrue("frame $k: the banner ends at ${(b.positionInRoot.y + b.size.height) / d}, the result begins at ${table.positionInRoot.y / d}", b.positionInRoot.y + b.size.height <= table.positionInRoot.y + 40 * d)
            last = b.positionInRoot.y
        }
        assertTrue("the banner was there for $steps steps", steps > 15)
        val stage = rule.onNodeWithTag("finale").fetchSemanticsNode().boundsInRoot
        assertTrue("it hangs in the upper half, off the edge: ${last / d}", last > stage.top + 40 * d && last < stage.center.y)
    }

    /** One person alone: the same four words with their own rows, the line before extra time, and one end for all four. */
    private fun solo(name: String) {
        page()
        here = listOf(0)
        val found = listOf("0:react", "0:crate", "0:crane")
        val six = listOf("0:super", "0:viper", "0:piper", "0:taper", "0:caper", "0:apple")
        val shots = listOf("start" to Woven.game(Woven.START, people = 1), "middle" to Woven.game(listOf(found, six.take(2), emptyList(), emptyList()), people = 1), "extra" to Woven.game(listOf(found, six, emptyList(), emptyList()), people = 1),
            "between" to Woven.game(listOf(found, six + "0:paper", emptyList(), emptyList()), between = true, people = 1),
            "end" to Woven.game(listOf(found, six + "0:paper", listOf("0:lunch", "0:bunch"), listOf("0:about", "0@4", "0:youth", "0:booth", "0:forth", "0:month", "0:froth", "0:broth")), over = true, people = 1))
        shots.forEachIndexed { i, (what, g) ->
            show(Woven.table(91L + i, g, people = 1, id = "solo$i")); if (what == "middle" || what == "extra") type("pap"); shot("$name-$what")
            assertEquals("$name, $what", emptyList<String>(), rule.crookedHere() + cut())
            if (what != "end") assertEquals("$name, $what", emptyList<String>(), rule.stumblesHere())
            if (what == "extra") assertTrue("$name: $what: ${loom()}", "2 of 8 rows left" in loom())
        }
        val said = rule.wordsHere()
        assertTrue("one end for all four: $said", "Three of four found" in said && Regex("Row.7, extra.time").containsMatchIn(said) && "Not found" in said)
        assertFalse("nobody else is spoken of: $said", "Nobody" in said || "The other" in said)
        assertTrue("nobody is there to be told: $told", told.none { it.first == "draft" })
    }
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun aloneOnAPhone() = solo("alone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun aloneOnTheSmallestPhoneWithTheLargestText() = solo("alone-small-large-text")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun aloneLyingDown() = solo("alone-land")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun aloneOnATablet() = solo("alone-tablet")

    /** Alone, colour says what a letter is: green, yellow, grey. With another one at the table it says who found it, and none of the three is there. */
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun aloneItIsGreenYellowAndGrey() {
        var hue: ((Char) -> Dye)? = null; var two: Any? = 1
        fun light(c: Color) = c.luminance() + 0.05f
        fun apart(a: Color, b: Color) = maxOf(light(a), light(b)) / minOf(light(a), light(b))
        rule.setContent { AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, true) { hue = rememberHue(true); two = rememberHue(false) } }
        for (night in listOf(false, true)) {
            dark = night; rule.waitForIdle(); assertNull(two); val (g, y, n) = listOf('g', 'y', '-').map { hue!!(it) }
            for (d in listOf(g, y, n)) assertTrue("night $night: a letter can be read on ${d.solid}: ${apart(d.solid, d.onSolid)}", apart(d.solid, d.onSolid) >= 4.5f)
            assertTrue("night $night: also without colours green is darker than yellow", apart(g.solid, y.solid) >= 1.6f); assertTrue("green", g.solid.run { green > red * 1.5f && green > blue * 1.3f }); assertTrue("yellow", y.solid.run { red > blue * 3 && green > blue * 3 }); assertTrue("grey", n.solid.run { maxOf(red, green, blue) - minOf(red, green, blue) < 0.12f })
        }
    }

    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun theBoardOfOneAloneWearsThem() {
        page()
        fun seen(name: String, c: Color): Int { shot(name); val img = ImageIO.read(File("build/shots/four/$name.png")); val want = c.toArgb() and 0xFFFFFF; var n = 0; for (y in 0 until img.height) for (x in 0 until img.width) if (img.getRGB(x, y) and 0xFFFFFF == want) n++; return n }
        val rows = listOf(listOf("0:react", "0:crate"), emptyList(), emptyList(), emptyList())
        show(Woven.table(120, Woven.game(rows, people = 1), people = 1, id = "one"))
        val light = Day.cards; assertTrue("green squares", seen("points-7-day", light.green) > 2_000); assertTrue("yellow squares", seen("points-7-day", light.yellow) > 2_000)
        dark = true; rule.waitForIdle(); val night = Night.cards; assertTrue(seen("points-7-night", night.green) > 2_000 && seen("points-7-night", night.yellow) > 2_000); dark = false
        show(Woven.table(121, Woven.game(rows), id = "both")); assertEquals("with two, colour says who", 0, seen("points-7-two", light.yellow))
    }

    /** Alone, all four within their rows: that is won, and the end says so. */
    @Test fun aloneAllFourWordsAreAWin() {
        page()
        show(Woven.table(99, Woven.game(Woven.WORDS.map { listOf("0:$it") }, over = true, people = 1), people = 1))
        val said = rule.wordsHere()
        assertTrue(said, "All four words found" in said && "in extra time" !in said)
        shot("alone-won")
    }

    private fun sizes(name: String) {
        page()
        val t = Woven.table(11, Woven.game(Woven.MIDDLE))
        show(t, Draft(1, "vip")); type("pap"); shot("$name-middle")
        standsWhole(name, t); assertEquals(name, emptyList<String>(), rule.stumblesHere())
        val b = Woven.table(14, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList()), between = true), id = "seen")
        show(b); shot("$name-between"); standsWhole("$name, between two words", b)
        val card = rule.onNodeWithTag("word done").fetchSemanticsNode(); assertTrue("$name: the card of the word is whole", card.boundsInRoot.height >= card.size.height - 1)
        show(Woven.table(13, Woven.game(Woven.LATE)), Draft(1, "pap")); type("pape"); shot("$name-last")
        assertEquals("$name, the last row", emptyList<String>(), rule.crookedHere() + cut())
        rule.onNodeWithTag("loom").performTouchInput { swipeDown() }; rule.waitForIdle(); if (name in listOf("half", "small-large-text")) shot("$name-rolled-back")
        show(Woven.table(12, Woven.game(Woven.END, over = true))); shot("$name-end")
        // The loom does not look out, half covered, between the cards; and the next round is there without a search.
        assertEquals("$name: the loom has stepped back", 0, rule.onAllNodes(hasTestTag("loom")).fetchSemanticsNodes(false).size)
        if ("large-text" !in name && name != "half") rule.onNode(hasText("Play again") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNode().let { n ->
            assertTrue("$name: Play again stands whole on the screen: ${n.boundsInRoot} of ${n.size}", n.boundsInRoot.height >= n.size.height - 1 && n.size.height >= 44 * rule.density.density)
        }
        assertEquals("$name, at the end", emptyList<String>(), rule.crookedHere() + cut())
    }

    /** Seen on a phone that lies down: under its bars, the title and the line of news the last row of keys was cut in half, with Enter in it. */
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDownUnderTheBarsOfARealPhone() = underBars("real", 34f)
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi") @Test fun lyingDownOnAShortPhone() = underBars("real-short", 34f)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi", fontScale = 2f) @Test fun lyingDownUnderTheBarsWithTheLargestText() = underBars("real-large-text", 27f)

    private fun underBars(name: String, least: Float) {
        bars = 64 to 24
        page()
        for ((k, now) in listOf(null, null, ClockNow(30_000, 12_000, true, "You")).withIndex()) {
            val t = Woven.table(41L + k, Woven.game(Woven.MIDDLE), id = "bars$k")
            offer = k > 0; clock = now; show(t, Draft(1, "vip")); val what = "$name-${listOf("alone", "offer", "clock")[k]}"; shot(what)
            assertEquals(what, emptyList<String>(), halfKeys(rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).fetchSemanticsNodes(false), rule.density.density, least))
            assertEquals(what, emptyList<String>(), rule.stumblesHere())
            standsWhole(what, t)
        }
    }

    /** Hardly any height, and a timer: the line of news is there, and the page is moved with a finger before the board becomes too low to be read. */
    @Config(qualifiers = "w360dp-h300dp-xhdpi") @Test fun inHalfAScreenWithATimer() {
        page()
        clock = ClockNow(30_000, 12_000, true, "You"); show(Woven.table(45, Woven.game(Woven.MIDDLE)), Draft(1, "vip")); shot("half-timer")
        val board = rule.onNodeWithTag("board").fetchSemanticsNode().size.height / rule.density.density
        assertTrue("the board is $board dp high", board >= 110f)
        assertTrue("the line of news is there", rule.onAllNodes(hasTestTag("status"), true).fetchSemanticsNodes(false).isNotEmpty())
    }

    /** At no size does one part of the board stand on another, and a letter on the loom never becomes unreadable. */
    @Test fun nothingOverlapsAtAnySize() {
        // A page lower than the board needs is moved with a finger: no board is ever lower than 110 dp ([inHalfAScreenWithATimer]).
        for (low in listOf(false, true)) for (w in 280..1000 step 20) for (h in if (low) 110..220 step 10 else 150..1100 step 25) for ((tries, under, crowd, size) in listOf(listOf(7, 1, 0, 0), listOf(9, 0, 1, 0), listOf(8, 0, 0, 0), listOf(9, 0, 0, 5), listOf(9, 0, 0, 6), listOf(11, 0, 0, 6))) {
            // [size]: they guess in turns, and the longest word of the game has so many letters
            val turns = size > 0; val n = if (turns) size else 5
            val g = FourGeo(Size(w.toFloat(), h.toFloat()), Density(1f), tries, under, low, crowd == 1, n, turns); val what = "$w x $h, $tries rows${if (low) ", low" else ""}"
            for (at in listOf(0f, 1f, 1.4f, 3f)) {
                val all = List(4) { g.cell(it, at) } + g.tools + Rect(g.x(0, n) - 0.8f * g.r, g.beam, g.right(n) + 0.8f * g.r, g.end)
                for (i in all.indices) for (j in 0 until i) { val o = all[i].intersect(all[j]); assertFalse("$what: $i and $j overlap: ${all[i]} ${all[j]}", o.width > 1f && o.height > 1f) }
                for (x in all) assertTrue("$what: $x is on the board", x.left >= -1 && x.top >= -1 && x.right <= w + 1 && x.bottom <= h + 1)
                val c = g.cell(1, at); val i = g.Inside(c, n)
                assertTrue("$what: the five places stand in their cloth", i.place(0).x >= c.left && i.place(n - 1).x + i.small <= c.right + 1 && i.place(0).y >= c.top)
                assertTrue("$what: the number stands before or under them", i.numeral.x - i.digit * 0.3f >= c.left - 1 && (i.numeral.x + i.digit * 0.3f <= i.place(0).x + 1 || i.numeral.y - i.digit * 0.4f >= i.place(0).y + i.small - 1))
                for (q in 0 until n) { val o = i.waiting(q); assertTrue("$what: waiting letter $q stands under the places and over the hem: $o ${i.bead} in $c", o.x + i.bead <= c.right && o.y - i.bead >= i.place(0).y + i.small - 1 && o.y + i.bead <= c.bottom - c.height * 0.055f + 1) }
            }
            if (!low && h >= 250 && w >= 320) assertTrue("$what: a letter is ${g.r} dp", g.r >= if (!turns) 27f else if (g.rolls) 19f else 15f)
            if (w >= 320) assertTrue("$what: even there a letter is ${g.r} dp", g.r >= 14f)
            if (low && w >= 300 && h >= 150) assertTrue("$what: on a narrow board that is low a letter is ${g.r} dp", g.r >= if (!turns) 22f else if (g.rolls) 19f else 15f)
            // In turns every row is in sight as soon as there is any height for it, also lying down.
            if (turns && w >= 340 && h >= (if (low) 220 else 290)) assertFalse("$what: ${g.rows} of ${g.all} rows", g.rolls)
            // A shorter word has a square less, always in the middle, of the same size.
            if (turns) assertEquals("$what: in the middle", g.x(0, n) + g.right(n), g.x(0, 4) + g.right(4), 0.01f * g.r + 0.1f)
            // Where the loom rolls, the row somebody is at always ends in sight, and it begins below the beam.
            for (used in 1..(tries + under)) { g.roll = g.rolled(used); assertTrue("$what: row $used of ${g.rows} in sight", g.y(used - 1) + g.r <= g.end + 0.5f && g.y(used - 1) >= g.beam) }
        }
    }

    // ---- the reveal

    /** Single moments of a reveal: letters turning, their signs, the way to the cloth and to the points, and the scene of a whole word. */
    @Test fun theRevealMomentByMoment() {
        moving()
        fun to(ms: Long) = pass(ms)
        val before = listOf(listOf("1:carol"), emptyList(), emptyList(), emptyList())
        put(Woven.table(20, Woven.game(before), id = "reveal")); repeat(5) { to(500) }
        val after = before.toMutableList().also { it[0] = listOf("1:carol", "0:react") }
        put(Woven.table(21, Woven.game(after), Woven.guess(0, 0, 1), id = "reveal"))
        var at = 0L
        for (ms in listOf(120L, 420L, 640L, 900L, 1250L, 1600L, 1950L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/reveal-$ms.png") }
        assertTrue("on the way the points are not counted yet, or have just arrived", rule.onAllNodes(hasContentDescription("points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        to(2000); captureScreenRoboImage("build/shots/four/reveal-rest.png")
        val won = after.toMutableList().also { it[0] = it[0] + "0:crane" }
        put(Woven.table(22, Woven.game(won, between = true), Woven.guess(0, 0, 2, "word" to 0), id = "reveal"))
        at = 0
        for (ms in listOf(700L, 1750L, 2100L, 2500L, 2900L, 3300L, 4400L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/word-$ms.png") }
        // The next word: the cloth that is done is folded into its place, and the loom is strung anew.
        put(Woven.table(23, Woven.game(won), Woven.next(1), id = "reveal"))
        at = 0
        for (ms in listOf(150L, 350L, 550L, 750L, 950L, 1300L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/next-$ms.png") }
        assertTrue("the next word is on the loom: ${loom()}", loom().startsWith("Word 2 on the loom"))
        to(5000)
    }

    /** Whoever does not want to wait goes on typing in the middle of the scene, and a touch ends it. */
    @Test fun aRevealNeverHoldsAnybodyUp() {
        moving()
        put(Woven.table(30, Woven.game(Woven.START), id = "quick")); repeat(6) { pass(500) }
        put(Woven.table(31, Woven.game(listOf(listOf("0:react"), emptyList(), emptyList(), emptyList())), Woven.guess(0, 0, 0), id = "quick"))
        pass(400)
        fun key(ch: String) { val n = rule.onAllNodes(hasContentDescription(ch)).fetchSemanticsNodes(false).first { it.config[SemanticsProperties.ContentDescription] == listOf(ch) }; rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.mainClock.advanceTimeByFrame() }
        key("C"); key("R"); pass(32)
        assertTrue("typed while the row turns: ${loom()}", loom().endsWith("You are typing: C R."))
        fun state(ch: String) = rule.onAllNodes(hasContentDescription(ch)).fetchSemanticsNodes(false).first { it.config[SemanticsProperties.ContentDescription] == listOf(ch) }.config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
        assertEquals("a key does not tell what has not turned over yet", "", state("A"))
        assertEquals("nor does the line of what happens", "", status())
        assertTrue("the points are still on their way", rule.onAllNodes(hasContentDescription("You, circle, 0 points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        rule.onNodeWithTag("loom").performTouchInput { click() }
        pass(400) // a tap is one when no second one follows
        assertEquals("right place", state("A"))
        assertTrue("one touch and all of it is there", rule.onAllNodes(hasContentDescription("You, circle, 5 points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        pass(8000)
        put(Woven.table(32, Woven.game(listOf(listOf("0:react", "0:crane"), emptyList(), emptyList(), emptyList()), between = true), Woven.guess(0, 0, 1, "word" to 0), id = "quick")); pass(400)
        assertEquals("a found word is not told before its letters have turned", "", status())
        assertTrue("the keys stay until then", rule.onAllNodes(hasTestTag("word done")).fetchSemanticsNodes(false).isEmpty())
        pass(1500); assertTrue("then it is: ${status()}", status().startsWith("You found CRANE"))
        pass(1200); assertEquals("Word 1 was CRANE. You found it in row 2. You 18 points, Contact 0 points. Word 2 comes next.", card())
        // Nobody waits for the strings either: a letter typed at once stands on the next word at once.
        put(Woven.table(33, Woven.game(listOf(listOf("0:react", "0:crane"), emptyList(), emptyList(), emptyList())), Woven.next(1), id = "quick")); pass(100)
        assertTrue("the keys are back", rule.onAllNodes(hasTestTag("word done")).fetchSemanticsNodes(false).isEmpty())
        key("P"); pass(32); captureScreenRoboImage("build/shots/four/next-typed.png")
        assertTrue(loom(), loom().startsWith("Word 2 on the loom") && loom().endsWith("You are typing: P."))
        pass(5000)
    }
    private fun card() = rule.onNodeWithTag("word done").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** A second row comes while the first is still shown: the first is told at once, and the second has its scene. */
    @Test fun aSecondRowDuringTheFirst() {
        moving()
        put(Woven.table(33, Woven.game(Woven.START), id = "twice")); repeat(6) { pass(500) }
        put(Woven.table(34, Woven.game(listOf(listOf("0:react"), emptyList(), emptyList(), emptyList())), Woven.guess(0, 0, 0), id = "twice")); pass(700)
        fun has(s: String) = rule.onAllNodes(hasContentDescription(s, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
        assertTrue("on its way", has("You, circle, 0 points"))
        put(Woven.table(35, Woven.game(listOf(listOf("0:react", "1:carol"), emptyList(), emptyList(), emptyList())), Woven.guess(1, 0, 1), id = "twice")); pass(500)
        captureScreenRoboImage("build/shots/four/two-at-once.png")
        assertTrue("mine are there", has("You, circle, 5 points")); assertTrue("theirs are on their way", has("Contact, square, 0 points"))
        pass(3000)
        assertTrue("then theirs", has("Contact, square, 2 points"))
    }

    /** Letters that came in one sign appear one after the other, a computer's slowly; without movement at once. */
    @Test fun lettersAppearOneAfterTheOther() {
        val seen = ArrayList<String>(); var last = "" // what changed, one after the other
        var target by mutableStateOf<Draft?>(Draft(0, "")); var slow by mutableStateOf(false); var still by mutableStateOf(false)
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        fun wait(ms: Long) { rule.waitForIdle(); repeat((ms / 16).toInt()) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() } }
        rule.setContent { AppTheme(Theme.LIGHT, 1f, still) { val d = lettersOf(target, slow)?.word; androidx.compose.runtime.SideEffect { if (d != null && last != d) { seen += d; last = d } } } }
        wait(100); seen.clear()
        target = Draft(0, "cra"); wait(600)
        assertEquals(listOf("c", "cr", "cra"), seen)
        target = Draft(0, "cl"); seen.clear(); wait(600)
        assertEquals("taken back and typed anew", listOf("cr", "c", "cl"), seen)
        target = Draft(2, "house"); slow = true; seen.clear(); wait(1100)
        assertEquals("a computer types at the pace of a hand", listOf("h", "ho", "hou"), seen.filter { it.isNotEmpty() })
        still = true; seen.clear(); wait(64); target = Draft(2, "light"); wait(64)
        assertEquals("light", seen.last())
    }

    // ---- what a finger does

    /** Only the word on the loom is guessed; one that is still to come says so, and the letters stay. */
    @Test fun aGuessGoesToTheWordOnTheLoom() {
        page()
        show(Woven.table(40, Woven.game(Woven.START)))
        type("cra"); press("Word 3: ")
        assertEquals("Word 3 comes after word 1", status())
        assertTrue(loom(), loom().startsWith("Word 1 on the loom") && loom().endsWith("You are typing: C R A."))
        type("te"); press("Send the guess")
        assertEquals(listOf("""{"type":"guess","cloth":0,"word":"crate"}"""), sent)
    }

    /** A word that is done can be looked at again, by a touch or a swipe; whoever types is back at once, and so is everybody when the next word begins. */
    @Test fun aWordThatIsDoneCanBeLookedAtAgain() {
        page()
        show(Woven.table(47, Woven.game(Woven.MIDDLE), id = "look")); type("pa")
        press("Word 1: ")
        assertTrue(loom(), loom().startsWith("Word 1 on the loom") && loom().endsWith("Found by Contact: CRANE."))
        assertEquals("Word 1: CRANE, found by Contact", status())
        assertEquals("the other one still sees my letters", "draft" to Draft(1, "pa").number, told.last())
        type("p")
        assertTrue(loom(), loom().startsWith("Word 2 on the loom") && loom().endsWith("You are typing: P A P."))
        rule.onNodeWithTag("loom").performTouchInput { swipeRight() }; rule.waitForIdle()
        assertTrue("a swipe goes back: ${loom()}", loom().startsWith("Word 1 on the loom"))
        rule.onNodeWithTag("loom").performTouchInput { swipeLeft() }; rule.waitForIdle()
        assertTrue("and forth: ${loom()}", loom().startsWith("Word 2 on the loom"))
        rule.onNodeWithTag("loom").performTouchInput { swipeLeft() }; rule.waitForIdle()
        assertTrue("never to one that has not begun: ${loom()}", loom().startsWith("Word 2 on the loom"))
        press("Word 1: ")
        val rows = listOf(Woven.DONE, Woven.MIDDLE[1] + "1:paper", emptyList(), emptyList())
        shown = Woven.table(48, Woven.game(rows), Woven.next(2), id = "look"); rule.waitForIdle()
        assertTrue("the next word: ${loom()}", loom().startsWith("Word 3 on the loom"))
    }

    @Test fun whatWasTriedThereIsNotSentAgainWhoeverTriedIt() {
        page()
        show(Woven.table(41, Woven.game(Woven.FIRST)))
        for ((word, says) in listOf("carol" to "Contact tried CAROL here already", "react" to "You tried REACT here already")) {
            type(word); press("Send the guess"); assertEquals(says, status()); repeat(5) { press("Delete the last letter") }
        }
        type("cra"); press("Send the guess"); assertEquals("Five letters, please", status())
        assertEquals(emptyList<String>(), sent)
    }

    @Test fun aRefusedGuessComesBackAndOneThatWaitedIsSentWhenTheLineIsFree() {
        page()
        val t = Woven.game(Woven.START)
        show(Woven.table(42, t, id = "slow"))
        type("house"); press("Send the guess"); busy = true; rule.waitForIdle()
        type("light"); press("Send the guess") // the first is still on its way
        assertEquals("only one is on its way", 1, sent.size)
        shown = Woven.table(43, Woven.game(listOf(listOf("0:house"), emptyList(), emptyList(), emptyList())), Woven.guess(0, 0, 0), id = "slow"); busy = false; rule.waitForIdle()
        assertEquals("the second followed by itself", """{"type":"guess","cloth":0,"word":"light"}""", sent.last())
        busy = true; rule.waitForIdle(); busy = false; rule.waitForIdle() // the service did not take it
        assertTrue("its letters are back: ${loom()}", loom().endsWith("You are typing: L I G H T."))
    }

    /** Without a connection a guess is kept, said so, and goes when it is back; it is not lost when the page is made anew in the meantime. */
    @Test fun aGuessWithoutAConnectionWaits() {
        page()
        busy = true; show(Woven.table(46, Woven.game(Woven.START), id = "away"))
        type("house"); press("Send the guess")
        assertEquals("Sending as soon as the connection is back", status()); assertEquals(emptyList<String>(), sent)
        assertTrue("on its way: ${loom()}", "On its way: H O U S E." in loom())
        busy = false; rule.waitForIdle()
        assertEquals(listOf("""{"type":"guess","cloth":0,"word":"house"}"""), sent)
    }

    /** Somebody else finds the word while one types: the letters go with it, what it brought is shown in place of the keys, and the next word begins by itself. */
    @Test fun aWordThatIsFoundGivesWayToTheNext() {
        page()
        show(Woven.table(44, Woven.game(Woven.FIRST), id = "shut")); type("cran")
        shown = Woven.table(45, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList()), between = true), Woven.guess(1, 0, 3, "word" to 1), id = "shut"); rule.waitForIdle()
        assertTrue("its letters went with it: ${loom()}", loom().endsWith("Found by Contact: CRANE."))
        assertEquals("Word 1 was CRANE. Contact found it in row 4. You 9 points, Contact 9 points. Word 2 comes next.", card())
        assertEquals("nobody types now", "draft" to Draft(0, "").number, told.last())
        assertTrue("no keys", rule.onAllNodes(hasContentDescription("Send the guess")).fetchSemanticsNodes(false).isEmpty())
        shown = Woven.table(46, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList())), Woven.next(1), id = "shut"); rule.waitForIdle()
        assertTrue("the next word: ${loom()}", loom().startsWith("Word 2 on the loom") && loom().endsWith("You are typing: nothing yet."))
        assertEquals("Word 2 of 4 \u00b7 row 1 of 7", status())
        assertEquals("Word 1: CRANE, found by Contact", cloth(1)); assertEquals("Word 3: still to come", cloth(3))
        type("s"); assertTrue(loom(), loom().endsWith("You are typing: S."))
    }

    /** A guess that waited for the line comes too late for its word: it is said so, and it never counts for the next one. */
    @Test fun aGuessThatWaitedForAWordThatIsDoneIsNotSent() {
        page()
        show(Woven.table(48, Woven.game(Woven.FIRST), id = "late")); busy = true; rule.waitForIdle()
        type("cramp"); press("Send the guess")
        shown = Woven.table(49, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList()), between = true), Woven.guess(1, 0, 3, "word" to 1), id = "late"); busy = false; rule.waitForIdle()
        assertEquals("Word 1 is closed already", status())
        shown = Woven.table(50, Woven.game(listOf(Woven.DONE, emptyList(), emptyList(), emptyList())), Woven.next(1), id = "late"); rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
        assertTrue(loom(), loom().endsWith("You are typing: nothing yet."))
    }

    // ---- the other one's hand

    @Test fun lettersTravelAsOneNumber() {
        for (d in listOf(Draft(0, ""), Draft(3, "zzzzz"), Draft(2, "cr"), Draft(1, "about"))) assertEquals(d, Draft.of(d.number))
        assertEquals("the same number as the service's", 4 * 14348907 - 1, Draft(3, "zzzzz").number)
        assertEquals(2 * 14348907, Draft(2, "").number)
        assertNull(Draft.of(-1)); assertNull(Draft.of(4 * 14348907))
    }

    @Test fun whatTheOtherOneTypesIsThereAndGoesWhenItIsSent() {
        page()
        show(Woven.table(50, Woven.game(Woven.MIDDLE), id = "hand"), Draft(1, "pap"))
        assertTrue(cloth(2), cloth(2).endsWith("Contact is typing"))
        assertTrue(loom(), "Contact is typing: P A P." in loom())
        drafts = mapOf(1 to Draft(1, "paper").number); rule.waitForIdle()
        shown = Woven.table(51, Woven.game(listOf(Woven.DONE, Woven.MIDDLE[1] + "1:paper", emptyList(), emptyList()), between = true), Woven.guess(1, 1, 2, "word" to 1), id = "hand"); rule.waitForIdle()
        assertEquals("Word 2: PAPER, found by Contact", cloth(2))
        assertFalse("nobody types there any more, also while their last sign is still here", "typing" in loom() + cloth(2))
        shown = Woven.table(52, Woven.game(listOf(Woven.DONE, Woven.MIDDLE[1] + "1:paper", emptyList(), emptyList())), Woven.next(2), id = "hand"); rule.waitForIdle()
        assertFalse("letters for the word before are none for this one", (1..4).any { "typing" in cloth(it) } || "Contact is typing" in loom())
        drafts = mapOf(1 to Draft(2, "lu").number); rule.waitForIdle()
        assertTrue(loom(), "Contact is typing: L U." in loom())
    }

    @Test fun whatITypeIsToldWithItsWordAndAgainWhenSomebodyComes() {
        page()
        show(Woven.table(52, Woven.game(Woven.START)))
        assertEquals("draft" to -1, told.last { it.second < 0 })
        type("cr"); assertEquals("draft" to Draft(0, "cr").number, told.last())
        told.clear(); here = listOf(0); rule.waitForIdle(); here = listOf(0, 1); rule.waitForIdle()
        assertTrue("asked again after somebody came back: $told", ("draft" to -1) in told)
        type("ate"); press("Send the guess")
        assertEquals("a word on its way stays in sight of the other one until its row is there", "draft" to Draft(0, "crate").number, told.last())
    }

    // ---- what is said

    @Test fun everyRowIsToldInOneLine() {
        val w = cloths(Json.parseToJsonElement(Woven.game(Woven.LATE)).jsonObject)
        assertEquals("You: 5 points. A in place, R, E and C in the word", tellOf(w[0].rows[0], w[0], names))
        assertEquals("Contact: 2 points. C in place", tellOf(w[0].rows[1], w[0], names))
        assertEquals("Contact found CRANE: 7 points", tellOf(w[0].rows[3], w[0], names))
        assertEquals("You tried CAPER: nothing new", tellOf(w[1].rows[5], w[1], names))
        val x = cloths(Json.parseToJsonElement(Woven.game(Woven.LAMP)).jsonObject)
        assertEquals("You lit the lamp: H is letter 5 of word 4", tellOf(x[3].rows[2], x[3], names))
    }

    @Test fun whoDoesNotSeeTheBoardHearsAllOfIt() {
        page()
        show(Woven.table(60, Woven.game(Woven.FIRST)))
        assertEquals("Word 1: row 4 of 7. letter 1 is C, letter 2 is R, letter 3 is A, letter 5 is E", cloth(1))
        assertEquals("Word 2: still to come", cloth(2))
        assertTrue(loom(), "Row 2: Contact, C right place, A in the word, other place, R in the word, other place, O not in the word, L not in the word, 2 points." in loom())
        show(Woven.table(62, Woven.game(listOf(Woven.DONE, listOf("1:apple"), emptyList(), emptyList()))))
        assertTrue(cloth(2), cloth(2).startsWith("Word 2: row 2 of 7. letter 3 is P") && "Also in the word: A, P, E" in cloth(2))
        assertEquals("Word 1: CRANE, found by Contact", cloth(1))
        assertEquals("nothing without a name, nothing too small", emptyList<String>(), rule.stumblesHere())
    }

    /** Somebody comes to the end of their own game: the board stays, the keys go, and nothing is told of the words that are still open. */
    @Test fun whoStopsSeesTheOtherOneGoOn() {
        page()
        show(Woven.table(61, Woven.game(Woven.MIDDLE, stopped = listOf(0), hints = false)), Draft(1, "vipe")); shot("stopped")
        assertTrue(rule.onAllNodes(hasText("You have stopped. Contact goes on; at the end all four words are shown.")).fetchSemanticsNodes(false).isNotEmpty())
        assertTrue(cloth(2), "PAPER" !in cloth(2) && cloth(2).endsWith("Contact is typing"))
    }

    // ---- which game a table plays

    @Test fun theTableSaysFourWordsAndIsStillHushword() {
        val t = json.decodeFromString(Table.serializer(), """{"id":"x","kind":"words4","secret":"s","host":0,"status":"playing","rev":3,"you":0,"minSeats":1,"maxSeats":6,"four":true,"seats":[{"account":"a","four":true},{"bot":true}]}""")
        assertTrue(t.fourWords && t.kind == "words" && t.four == true && t.seats!![0].four && !t.seats!![1].four)
        assertEquals("kept on the phone as it came", t, json.decodeFromString(Table.serializer(), json.encodeToString(Table.serializer(), t)))
        val old = json.decodeFromString(Table.serializer(), """{"id":"x","kind":"words","secret":"s","host":0,"status":"lobby","rev":3,"you":0,"minSeats":1,"maxSeats":6}""")
        assertTrue("a service that does not know it", !old.fourWords && old.four == null)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.wordsHere() = onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }.joinToString(" | ")
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.crookedHere() = crookedIn(onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false))
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.stumblesHere() = stumblesIn(onAllNodes(SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }).fetchSemanticsNodes(false))
}

private val theOffer: @Composable () -> Unit = { Say("Talk while you play", Type.caption) }
