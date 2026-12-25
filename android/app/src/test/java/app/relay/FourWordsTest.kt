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
import app.relay.games.score
import app.relay.games.tellOf
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.LocalHaptics
import app.relay.ui.Say
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Four words as the service would send them, woven here from the hidden words and the rows: a row is "seat:word", or "seat@place" for the lamp. */
internal object Woven {
    val WORDS = listOf("crane", "paper", "bunch", "tooth")

    fun marks(w: String, answer: String): String {
        val m = CharArray(5) { '-' }; val left = answer.groupingBy { it }.eachCount().toMutableMap()
        for (i in 0 until 5) if (w[i] == answer[i]) { m[i] = 'g'; left[w[i]] = left.getValue(w[i]) - 1 }
        for (i in 0 until 5) if (m[i] != 'g' && (left[w[i]] ?: 0) > 0) { m[i] = 'y'; left[w[i]] = left.getValue(w[i]) - 1 }
        return String(m)
    }

    fun game(rows: List<List<String>>, words: List<String> = WORDS, seat: Int = 0, over: Boolean = false, stopped: List<Int> = emptyList(), hints: Boolean = true, out: List<Int> = emptyList()): String {
        val points = IntArray(2); val placed = IntArray(2); val letters = IntArray(2); val found = IntArray(2)
        val cloths = words.mapIndexed { k, word ->
            val at = IntArray(5) { -1 }; val near = ArrayList<Pair<Char, Int>>(); val known = HashMap<Char, Int>(); var by = -1
            val told = rows.getOrElse(k) { emptyList() }.map { r ->
                val who = r.take(1).toInt()
                if (r[1] == '@') { val p = r.drop(2).toInt(); at[p] = -2; known.merge(word[p], 1, ::maxOf); return@map """{"by":$who,"pos":$p,"letter":"${word[p]}"}""" }
                val g = r.drop(2); val m = marks(g, word); val f = CharArray(5) { '-' }; var n = 0
                for (ch in g.toSet()) {
                    val all = (0 until 5).filter { g[it] == ch }; var fresh = all.count { m[it] != '-' } - (known[ch] ?: 0); val shown = all.count { m[it] != '-' }
                    for (i in all) if (m[i] == 'y' && fresh > 0) { fresh--; f[i] = 'n'; n++; letters[who]++ } else if (m[i] == 'g' && at[i] == -1) { at[i] = who; f[i] = 'p'; n += 2; placed[who]++ }
                    known[ch] = maxOf(known[ch] ?: 0, shown, (0 until 5).count { word[it] == ch && at[it] != -1 })
                }
                for (i in 0 until 5) if (f[i] == 'n') near += g[i] to who
                if (g == word) { by = who; n += 5; found[who]++ }
                points[who] += n
                """{"by":$who,"word":"$g","marks":"$m","finds":"${String(f)}","points":$n}"""
            }
            val shut = by >= 0 || told.size >= 7
            val open = known.flatMap { (ch, n) -> val left = n - (0 until 5).count { word[it] == ch && at[it] != -1 }; near.filter { it.first == ch }.takeLast(left.coerceAtLeast(0)) }.sortedBy { near.indexOf(it) }
            """{"state":"${if (by >= 0) "found" else if (shut) "closed" else if (over) "left" else "open"}","by":$by,"rows":[${told.joinToString(",")}],""" +
                """"places":[${(0 until 5).joinToString(",") { """{"letter":"${if (at[it] != -1 || shut || over) word[it] else ""}","by":${at[it]}}""" }}],"near":[${open.joinToString(",") { """{"letter":"${it.first}","by":${it.second}}""" }}]""" +
                (if (shut || over) ""","answer":"$word"""" else if (hints) ""","fit":${maxOf(1, 2300 shr (2 * told.size))},"lamp":${told.none { it.startsWith("""{"by":$seat,"pos"""") }}""" else "") + "}"
        }
        val win = when { out.isNotEmpty() -> listOf(1 - out[0]); points[0] * 10 + found[0] == points[1] * 10 + found[1] -> listOf(0, 1); points[0] * 10 + found[0] > points[1] * 10 + found[1] -> listOf(0); else -> listOf(1) }
        return """{"kind":"words4","turn":${if (over) -1 else seat},"phase":"${if (over) "over" else "play"}","seat":$seat,"twist":$hints,"tries":7,"cloths":[${cloths.joinToString(",")}],
            "players":[${(0..1).joinToString(",") { """{"seat":$it,"out":${it in out},"done":${over || it in stopped},"words":${found[it]},"placed":${placed[it]},"letters":${letters[it]},"points":${points[it]}}""" }}],
            "legal":[${if (over || seat in stopped) "" else """{"type":"stop"}"""}],"result":${if (over) """{"winner":${win[0]},"ranks":[${win[0]},${1 - win[0]}],"scores":[${points[0]},${points[1]}],"places":[${if (0 in win) 1 else 2},${if (1 in win) 1 else 2}],"winners":[${win.joinToString(",")}]}""" else "null"}}"""
    }

    fun table(rev: Long, game: String, events: List<GameEvent> = emptyList(), bot: Boolean = false, id: String = "four$rev", you: Int = 0): Table {
        val over = "\"phase\":\"over\"" in game
        return Table(id, "words4", "", 0, if (over) "done" else "playing", rev, List(2) { Seat("a$it", bot = bot && it > 0, online = true, four = true) }, you, 1, 6, 0, game = Json.parseToJsonElement(game).jsonObject, events = events,
            duels = if (over) listOf(Duel("a1", "words", 4, 2, 1, "wldwlww")) else null, here = listOf(0, 1), four = true)
    }
    fun guess(seat: Int, cloth: Int, row: Int, vararg more: Pair<String, Int>) = listOf(GameEvent("guess", seat, Json.parseToJsonElement("""{"cloth":$cloth,"row":$row}"""))) + more.map { (what, by) -> GameEvent(what, by, Json.parseToJsonElement("""{"cloth":$cloth}""")) }

    val START = listOf<List<String>>(emptyList(), emptyList(), emptyList(), emptyList())
    val MIDDLE = listOf(listOf("0:react", "1:carol", "0:crate"), listOf("1:apple"), listOf("0:lunch", "0:bunch"), listOf("1:motor", "0:about"))
    val LATE = listOf(listOf("0:react", "1:carol", "0:crate", "1:crane"), listOf("1:apple", "0:super", "1:viper", "0:piper", "1:taper", "0:caper"), listOf("0:lunch", "0:bunch"), listOf("1:motor", "0:about", "0@4"))
    val END = listOf(listOf("0:react", "1:carol", "0:crate", "1:crane"), listOf("1:apple", "0:paper"), listOf("0:lunch", "0:bunch"), listOf("1:motor", "0:about", "0@4", "1:youth", "0:booth", "1:forth", "0:month"))
}

/** Hushword for two on the screen, from hand-written tables: how it looks everywhere, what a finger does, what is told to whom. Pictures in build/shots/four. */
@RunWith(RobolectricTestRunner::class)
class FourWordsTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact")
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
            show(Woven.table(2, Woven.game(Woven.MIDDLE)), Draft(1, "su")); type("cran"); shot("middle$s")
            show(Woven.table(3, Woven.game(Woven.MIDDLE)), Draft(0, "crow")); type("cra"); shot("both-on-one$s")
            show(Woven.table(4, Woven.game(Woven.LATE)), Draft(1, "pap")); press("Word 2: "); type("pape"); shot("last-row$s")
            show(Woven.table(5, Woven.game(Woven.END, over = true))); shot("end$s")
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheSmallestPhone() = sizes("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun onTheSmallestPhoneWithTheLargestText() = sizes("small-large-text")
    @Config(qualifiers = "w411dp-h891dp-420dpi", fontScale = 2f) @Test fun withTheLargestText() = sizes("large-text")
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun lyingDown() = sizes("land")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onATablet() = sizes("tablet")
    @Config(qualifiers = "w360dp-h340dp-xhdpi") @Test fun inHalfAScreen() = sizes("half")

    private fun sizes(name: String) {
        page()
        show(Woven.table(11, Woven.game(Woven.MIDDLE)), Draft(1, "su")); type("cran"); shot("$name-middle")
        assertEquals("$name", emptyList<String>(), rule.crookedHere() + rule.stumblesHere() + cut())
        val board = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
        val cells = rule.onAllNodes(hasContentDescription("Word ", substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).fetchSemanticsNodes(false).map { it.boundsInRoot }
        assertEquals("$name: all four words are there", 4, cells.size)
        for (x in cells) assertTrue("$name: $x is inside of $board", x.left >= board.left - 1 && x.right <= board.right + 1 && x.top >= board.top - 1 && x.bottom <= board.bottom + 1)
        assertTrue("$name: the points are there", rule.onAllNodes(hasContentDescription("You, circle, 26 points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        show(Woven.table(13, Woven.game(Woven.LATE)), Draft(1, "pap")); press("Word 2: "); type("pape"); shot("$name-last")
        assertEquals("$name, the last row", emptyList<String>(), rule.crookedHere() + cut())
        rule.onNodeWithTag("loom").performTouchInput { swipeDown() }; rule.waitForIdle(); if (name in listOf("half", "small-large-text")) shot("$name-rolled-back")
        show(Woven.table(12, Woven.game(Woven.END, over = true))); shot("$name-end")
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
            offer = k > 0; clock = now; show(Woven.table(41L + k, Woven.game(Woven.MIDDLE), id = "bars$k"), Draft(1, "su")); val what = "$name-${listOf("alone", "offer", "clock")[k]}"; shot(what)
            assertEquals(what, emptyList<String>(), halfKeys(rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).fetchSemanticsNodes(false), rule.density.density, least))
            assertEquals(what, emptyList<String>(), rule.crookedHere() + rule.stumblesHere() + cut())
            val board = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
            val cells = rule.onAllNodes(hasContentDescription("Word ", substring = true) and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).fetchSemanticsNodes(false).map { it.boundsInRoot }
            assertEquals("$what: all four words are there", 4, cells.size)
            for (x in cells) assertTrue("$what: $x is inside of $board", x.left >= board.left - 1 && x.right <= board.right + 1 && x.top >= board.top - 1 && x.bottom <= board.bottom + 1)
            assertTrue("$what: the points are there", rule.onAllNodes(hasContentDescription("You, circle, 26 points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        }
    }

    /** At no size does one part of the board stand on another, and a letter on the loom never becomes unreadable. */
    @Test fun nothingOverlapsAtAnySize() {
        for (low in listOf(false, true)) for (w in 280..1000 step 20) for (h in if (low) 90..220 step 10 else 150..1100 step 25) for (foot in listOf(34f, 44f)) {
            val g = FourGeo(Size(w.toFloat(), h.toFloat()), Density(1f), 7, foot, low)
            val all = g.cells + g.tools + Rect(g.x(0) - g.r, g.beam, g.right + 1.2f * g.r, g.end)
            for (i in all.indices) for (j in 0 until i) { val o = all[i].intersect(all[j]); assertFalse("$w x $h: $i and $j overlap: ${all[i]} ${all[j]}", o.width > 1f && o.height > 1f) }
            for (x in all) assertTrue("$w x $h: $x is on the board", x.left >= -1 && x.top >= -1 && x.right <= w + 1 && x.bottom <= h + 1)
            if (!low && h >= 250 && w >= 320) assertTrue("$w x $h: a letter is ${g.r} dp", g.r >= 24f)
            if (w >= 320) assertTrue("$w x $h: even there a letter is ${g.r} dp", g.r >= 14f)
            if (low && w >= 300 && h >= 150) assertTrue("$w x $h: on a narrow board that is low a letter is ${g.r} dp", g.r >= 16f)
            // Where the loom rolls, the row somebody is at always ends in sight, and it begins below the beam.
            for (used in 1..8) { g.roll = g.rolled(used); assertTrue("$w x $h: row $used of ${g.rows} in sight", g.y(used - 1) + g.r <= g.end + 0.5f && g.y(used - 1) >= g.beam) }
            assertTrue("$w x $h: the five places stand in their cloth", g.place(0, 0).x >= g.cells[0].left && g.place(0, 4).x + g.small <= g.cells[0].right + 1)
            for (n in 0..4) { val o = g.waiting(0, n); assertTrue("$w x $h: waiting letter $n stands under the places and over the hem, inside its cloth", o.x + g.bead <= g.cells[0].right && o.x - g.bead >= g.numeral(0).x && o.y - g.bead >= g.place(0, 0).y + g.small && o.y + g.bead <= g.cells[0].bottom - g.cells[0].height * 0.055f) }
        }
    }

    // ---- the reveal

    /** Single moments of a reveal: letters turning, their signs, the way to the cloth and to the points, and the scene of a whole word. */
    @Test fun theRevealMomentByMoment() {
        moving()
        fun to(ms: Long) = pass(ms)
        val before = Woven.MIDDLE.toMutableList().also { it[0] = listOf("1:carol") }
        put(Woven.table(20, Woven.game(before), id = "reveal")); repeat(5) { to(500) }
        val after = before.toMutableList().also { it[0] = listOf("1:carol", "0:react") }
        put(Woven.table(21, Woven.game(after), Woven.guess(0, 0, 1), id = "reveal"))
        var at = 0L
        for (ms in listOf(120L, 420L, 640L, 900L, 1250L, 1600L, 1950L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/reveal-$ms.png") }
        assertTrue("on the way the points are not counted yet, or have just arrived", rule.onAllNodes(hasContentDescription("points", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        to(2000); captureScreenRoboImage("build/shots/four/reveal-rest.png")
        val won = after.toMutableList().also { it[0] = it[0] + "0:crane" }
        put(Woven.table(22, Woven.game(won), Woven.guess(0, 0, 2, "word" to 0), id = "reveal"))
        at = 0
        for (ms in listOf(700L, 1750L, 2100L, 2500L, 2900L, 3300L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/word-$ms.png") }
        // The other one finds something elsewhere: their cloth stirs, my loom stays.
        val theirs = won.toMutableList().also { it[3] = it[3] + "1:tooth" }
        to(4000)
        put(Woven.table(23, Woven.game(theirs), Woven.guess(1, 3, 2, "word" to 1), id = "reveal"))
        at = 0
        for (ms in listOf(900L, 1800L, 2500L)) { to(ms - at); at = ms; captureScreenRoboImage("build/shots/four/theirs-$ms.png") }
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
        put(Woven.table(32, Woven.game(listOf(listOf("0:react", "0:crane"), emptyList(), emptyList(), emptyList())), Woven.guess(0, 0, 1, "word" to 0), id = "quick")); pass(400)
        assertEquals("a found word is not told before its letters have turned", "", status())
        pass(1500); assertTrue("then it is: ${status()}", status().startsWith("You found CRANE"))
    }

    /** A second row comes while the first is still shown, on another word: each has its own scene and counts its own points when they arrive. */
    @Test fun twoRevealsAtOnce() {
        moving()
        put(Woven.table(33, Woven.game(Woven.START), id = "twice")); repeat(6) { pass(500) }
        put(Woven.table(34, Woven.game(listOf(listOf("0:react"), emptyList(), emptyList(), emptyList())), Woven.guess(0, 0, 0), id = "twice")); pass(700)
        put(Woven.table(35, Woven.game(listOf(listOf("0:react"), emptyList(), emptyList(), listOf("1:tooth"))), Woven.guess(1, 3, 0, "word" to 1), id = "twice")); pass(500)
        captureScreenRoboImage("build/shots/four/two-at-once.png")
        fun has(s: String) = rule.onAllNodes(hasContentDescription(s, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
        assertTrue("neither has arrived", has("You, circle, 0 points") && has("Contact, square, 0 points"))
        pass(1400)
        assertTrue("mine first", has("You, circle, 5 points")); assertFalse("theirs is still on its way", has("15 points"))
        pass(3000)
        assertTrue("then theirs: a whole word found at once is five places and the word", has("15 points"))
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
        target = Draft(2, "house"); slow = true; seen.clear(); wait(800)
        assertEquals("a computer is seen thinking", listOf("h", "ho", "hou"), seen.filter { it.isNotEmpty() })
        still = true; seen.clear(); wait(64); target = Draft(2, "light"); wait(64)
        assertEquals("light", seen.last())
    }

    // ---- what a finger does

    @Test fun aGuessGoesToTheWordInHandAndTheLettersOfTheOthersStay() {
        page()
        show(Woven.table(40, Woven.game(Woven.START)))
        type("cra"); press("Word 3: "); type("bunch")
        press("Send the guess")
        assertEquals(listOf("""{"type":"guess","cloth":2,"word":"bunch"}"""), sent)
        press("Word 1: ")
        assertTrue("the letters on the first word are still there: ${loom()}", loom().endsWith("You are typing: C R A."))
        rule.onNodeWithTag("loom").performTouchInput { swipeLeft() }; rule.waitForIdle()
        assertTrue("a swipe takes the next word: ${loom()}", loom().startsWith("Word 2 in your hand"))
    }

    @Test fun whatWasTriedThereIsNotSentAgainWhoeverTriedIt() {
        page()
        show(Woven.table(41, Woven.game(Woven.MIDDLE)))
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

    @Test fun aWordThatClosesUnderTheHandGivesWayToTheNext() {
        page()
        show(Woven.table(44, Woven.game(Woven.MIDDLE), id = "shut")); type("cran")
        val rows = Woven.MIDDLE.toMutableList().also { it[0] = it[0] + "1:crane" }
        shown = Woven.table(45, Woven.game(rows), Woven.guess(1, 0, 3, "word" to 1), id = "shut"); rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2500); rule.waitForIdle()
        assertTrue("the next open word: ${loom()}", loom().startsWith("Word 2 in your hand"))
        press("Word 1: ")
        assertTrue("its letters went with it: ${loom()}", loom().endsWith("Found by Contact: CRANE."))
        type("s")
        assertTrue("a letter goes to a word that is open: ${loom()}", loom().startsWith("Word 2 in your hand") && loom().endsWith("You are typing: S."))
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
        show(Woven.table(50, Woven.game(Woven.MIDDLE), id = "hand"), Draft(3, "too"))
        assertTrue(cloth(4), cloth(4).endsWith("Contact is typing here"))
        drafts = mapOf(1 to Draft(3, "tooth").number); rule.waitForIdle()
        val rows = Woven.MIDDLE.toMutableList().also { it[3] = it[3] + "1:tooth" }
        shown = Woven.table(51, Woven.game(rows), Woven.guess(1, 3, 2, "word" to 1), id = "hand"); rule.waitForIdle()
        assertEquals("Word 4: TOOTH, found by Contact", cloth(4))
        drafts = emptyMap(); rule.waitForIdle()
        assertFalse("nobody types there", (1..4).any { "typing" in cloth(it) })
    }

    @Test fun whatITypeIsToldWithItsWordAndAgainWhenSomebodyComes() {
        page()
        show(Woven.table(52, Woven.game(Woven.START)))
        assertEquals("draft" to -1, told.last { it.second < 0 })
        type("cr"); assertEquals("draft" to Draft(0, "cr").number, told.last())
        press("Word 3: "); assertEquals("draft" to Draft(2, "").number, told.last())
        told.clear(); here = listOf(0); rule.waitForIdle(); here = listOf(0, 1); rule.waitForIdle()
        assertTrue("asked again after somebody came back: $told", ("draft" to -1) in told)
        type("light"); press("Send the guess")
        assertEquals("a word on its way stays in sight of the other one until its row is there", "draft" to Draft(2, "light").number, told.last())
    }

    // ---- what is said

    @Test fun everyRowIsToldInOneLine() {
        val w = cloths(Json.parseToJsonElement(Woven.game(Woven.LATE)).jsonObject)
        assertEquals("You: 5 points. A in place, R, E and C in the word", tellOf(w[0].rows[0], w[0], names))
        assertEquals("Contact: 2 points. C in place", tellOf(w[0].rows[1], w[0], names))
        assertEquals("Contact found CRANE: 7 points", tellOf(w[0].rows[3], w[0], names))
        assertEquals("You tried CAPER: nothing new", tellOf(w[1].rows[5], w[1], names))
        assertEquals("You lit the lamp: H is letter 5 of word 4", tellOf(w[3].rows[2], w[3], names))
    }

    @Test fun whoDoesNotSeeTheBoardHearsAllOfIt() {
        page()
        show(Woven.table(60, Woven.game(Woven.MIDDLE)))
        assertEquals("Word 1: row 4 of 7. letter 1 is C, letter 2 is R, letter 3 is A, letter 5 is E", cloth(1))
        assertTrue(cloth(2), cloth(2).startsWith("Word 2: row 2 of 7. letter 3 is P") && "Also in the word: A, P, E" in cloth(2))
        assertEquals("Word 3: BUNCH, found by you", cloth(3))
        assertTrue(loom(), "Row 2: Contact, C right place, A in the word, other place, R in the word, other place, O not in the word, L not in the word, 2 points." in loom())
        assertEquals("nothing without a name, nothing too small", emptyList<String>(), rule.stumblesHere())
    }

    /** Somebody comes to the end of their own game: the board stays, the keys go, and nothing is told of the words that are still open. */
    @Test fun whoStopsSeesTheOtherOneGoOn() {
        page()
        show(Woven.table(61, Woven.game(Woven.MIDDLE, stopped = listOf(0), hints = false)), Draft(1, "supe")); shot("stopped")
        assertTrue(rule.onAllNodes(hasText("You have stopped. Contact goes on; at the end all four words are shown.")).fetchSemanticsNodes(false).isNotEmpty())
        assertTrue(cloth(2), "PAPER" !in cloth(2) && cloth(2).endsWith("Contact is typing here"))
    }

    // ---- which game a table plays

    @Test fun theTableSaysFourWordsAndIsStillHushword() {
        val t = json.decodeFromString(Table.serializer(), """{"id":"x","kind":"words4","secret":"s","host":0,"status":"playing","rev":3,"you":0,"minSeats":1,"maxSeats":6,"four":true,"seats":[{"account":"a","four":true},{"bot":true}]}""")
        assertTrue(t.fourWords && t.kind == "words" && t.four == true && t.seats!![0].four && !t.seats!![1].four)
        assertEquals("kept on the phone as it came", t, json.decodeFromString(Table.serializer(), json.encodeToString(Table.serializer(), t)))
        val old = json.decodeFromString(Table.serializer(), """{"id":"x","kind":"words","secret":"s","host":0,"status":"lobby","rev":3,"you":0,"minSeats":1,"maxSeats":6}""")
        assertTrue("a service that does not know it", !old.fourWords && old.four == null)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.crookedHere() = crookedIn(onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false))
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.stumblesHere() = stumblesIn(onAllNodes(SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }).fetchSemanticsNodes(false))
}

private val theOffer: @Composable () -> Unit = { Say("Talk while you play", Type.caption) }
