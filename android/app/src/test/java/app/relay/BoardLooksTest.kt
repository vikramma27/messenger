package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.GameEvent
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.Beadfall
import app.relay.games.Hushword
import app.relay.games.runs
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import androidx.compose.runtime.CompositionLocalProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.relay.core.Room as Table

/** Hushword and Beadfall drawn from hand-written tables, as the service would send them: pictures in build/shots/boards. */
@RunWith(RobolectricTestRunner::class)
class BoardLooksTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Player 3")

    @Test fun eachWinningLineGetsItsOwnThread() {
        assertEquals(listOf(listOf(0, 1, 2, 3, 4)), runs(listOf(4, 3, 2, 1, 0), 7, 6))
        assertEquals(setOf(listOf(15, 16, 17, 18, 19), listOf(23, 17, 11, 5)), runs(listOf(5, 11, 15, 16, 17, 18, 19, 23), 7, 6).toSet())
        assertEquals("no line runs round the edge", emptyList<List<Int>>(), runs(listOf(5, 6, 7, 8), 7, 6))
    }

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, Json.parseToJsonElement(data))
    private fun table(kind: String, rev: Long, game: String, events: List<GameEvent> = emptyList(), seats: Int = 2, done: Boolean = false) = Table(
        "t$rev", kind, "", 0, if (done) "done" else "playing", rev, List(seats) { Seat("a$it", bot = it > 0, online = true) }, 0, 1, 6, 0, game = json(game), events = events,
    )

    // ---- Hushword

    /** Marks as the service gives them for the answer RHYME: greens first, then yellow while copies of the letter remain. */
    private fun mk(w: String, answer: String = "rhyme"): String {
        val m = CharArray(5) { '-' }; val left = answer.groupingBy { it }.eachCount().toMutableMap()
        for (i in 0 until 5) if (w[i] == answer[i]) { m[i] = 'g'; left[w[i]] = left.getValue(w[i]) - 1 }
        for (i in 0 until 5) if (m[i] != 'g' && (left[w[i]] ?: 0) > 0) { m[i] = 'y'; left[w[i]] = left.getValue(w[i]) - 1 }
        return String(m)
    }
    private fun row(w: String) = """{"word":"$w","marks":"${mk(w)}"}"""
    private fun mark(w: String) = """{"marks":"${mk(w)}"}"""
    private fun words(rows: String, others: String, extra: String = "", legal: String = """[{"type":"guess"},{"type":"lamp"},{"type":"stop"}]""", phase: String = "play", me: String = """"out":false,"done":false,"found":false""") =
        """{"kind":"words","turn":0,"phase":"$phase","seat":0,"twist":true,"tries":8,"par":6,
           "players":[{"seat":0,$me,"used":${rows.count { it == '{' }},"rows":[$rows]}$others],
           "legal":$legal $extra}"""
    private val two = """,{"seat":1,"out":false,"done":false,"found":false,"used":2,"rows":[${mark("salty")},${mark("hello")}]},
                         {"seat":2,"out":false,"done":true,"found":true,"used":3,"rows":[${mark("story")},${mark("rhino")},${mark("rhyme")}]}"""
    private val r3 = listOf(row("crane"), row("merry"), row("hymns")).joinToString(",")

    private fun hush(): List<Pair<String, Table>> = listOf(
        "hush-start" to table("words", 1, words("", "", ""","fit":2315,"lamp":true""")),
        "hush-middle" to table("words", 2, words(r3, two, ""","fit":37,"lamp":true"""), listOf(ev("guess", 0, """{"row":2,"marks":"${mk("hymns")}"}"""), ev("found", 2, """{"used":3}""")), 3),
        "hush-lamp" to table("words", 3, words("$r3,{\"pos\":1,\"letter\":\"h\"}", two, ""","fit":4,"lamp":false""", """[{"type":"guess"},{"type":"stop"}]"""), listOf(ev("lamp", 0, """{"row":3}""")), 3),
        "hush-extra" to table("words", 4, words(listOf(r3, row("rhino"), row("thyme"), row("chyme")).joinToString(","), two, ""","fit":2,"lamp":true"""), seats = 3),
        "hush-found" to table("words", 5, words("$r3,${row("rhyme")}", two, ""","answer":"rhyme"""", "[]", me = """"out":false,"done":true,"found":true"""), listOf(ev("guess", 0, """{"row":3,"marks":"ggggg"}"""), ev("found", 0, """{"used":4}""")), 3),
        "hush-missed" to table("words", 6, words(listOf(r3, row("rhino"), row("thyme"), row("chyme"), row("whine"), row("shine")).joinToString(","), two,
            ""","answer":"rhyme","result":{"winner":2,"ranks":[2,1,0],"places":[3,2,1]}""", "[]", "over", """"out":false,"done":true,"found":false"""), listOf(ev("missed", 0), ev("gameOver", -1)), 3, done = true),
    )

    // ---- Beadfall

    private fun cells(vararg at: Pair<Int, Int>) = IntArray(42) { -1 }.also { a -> at.forEach { (i, s) -> a[i] = s } }.joinToString(",")
    private fun drops(full: Set<Int> = emptySet(), risk: Set<Int> = emptySet(), heights: IntArray) =
        (0 until 7).filter { it !in full }.joinToString(",") { """{"type":"drop","col":$it,"to":${heights[it] * 7 + it},"risk":${it in risk}}""" }
    private fun beads(cells: String, legal: String, extra: String = "", phase: String = "play", turn: Int = 0, pull0: Boolean = true, last: Int = -1) =
        """{"kind":"beads","turn":$turn,"phase":"$phase","seat":0,"twist":true,"cols":7,"rows":6,"cells":[$cells],"last":$last,"count":0,
           "players":[{"seat":0,"out":false,"pull":$pull0},{"seat":1,"out":false,"pull":true}],"line":[],"legal":[$legal] $extra}"""
    private val mid = arrayOf(3 to 0, 10 to 1, 2 to 1, 4 to 0, 17 to 0, 11 to 1, 9 to 0, 1 to 1, 24 to 1, 5 to 0)
    private fun heightsOf(vararg at: Pair<Int, Int>) = IntArray(7).also { h -> at.forEach { (i, _) -> h[i % 7] = maxOf(h[i % 7], i / 7 + 1) } }

    private fun bead(): List<Pair<String, Table>> {
        val h = heightsOf(*mid)
        val pulls = """,{"type":"pull","col":3,"risk":false},{"type":"pull","col":4,"risk":true},{"type":"pull","col":5,"risk":false}"""
        val won = arrayOf(3 to 0, 10 to 0, 17 to 0, 24 to 0, 4 to 1, 11 to 1, 2 to 1, 5 to 1, 9 to 1)
        val full = (0 until 42).map { it to listOf(0, 1, 1, 0, 0, 1)[(it % 7 + it / 7 * 2) % 6] }.toTypedArray()
        return listOf(
            "bead-empty" to table("beads", 11, beads(cells(), drops(heights = IntArray(7)))),
            "bead-middle" to table("beads", 12, beads(cells(*mid), drops(heights = h) + pulls, last = 5), listOf(ev("drop", 1, """{"col":5,"to":5}"""))),
            "bead-second-look" to table("beads", 13, beads(cells(*mid), drops(heights = h, risk = setOf(1)) + pulls, last = 5)),
            "bead-pull" to table("beads", 14, beads(cells(*mid), drops(heights = h) + pulls, last = 5)),
            "bead-won" to table("beads", 15, beads(cells(*won), "", ""","result":{"winner":0,"ranks":[0,1],"places":[1,2]}""", "over", -1, last = 24).replace("\"line\":[]", "\"line\":[3,10,17,24]"), listOf(ev("drop", 0, """{"col":3,"to":24}"""), ev("four", 0, """{"cells":[3,10,17,24]}"""), ev("gameOver", -1)), done = true),
            "bead-draw" to table("beads", 16, beads(cells(*full), "", ""","result":{"winner":-1,"ranks":[0,1],"places":[1,1]}""", "over", -1, false, 41), listOf(ev("full", -1)), done = true),
        )
    }

    // ---- the stage: the page's top bar above the board, and a result card as the page draws it

    private var shown by mutableStateOf<Pair<Table, Boolean>?>(null)
    private var actions: (String) -> Unit = {}

    @Composable
    private fun Stage(still: Boolean) {
        val (t, dark) = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(if (t.kind == "words") "Hushword" else "Beadfall", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val header: @Composable () -> Unit = {
                            if (t.status == "done") Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(16.dp)) {
                                Say("Result card of the page", Type.titleSmall); Say("Drawn by GamePage, not by the board.", Type.bodySmall, color = Ui.c.text2)
                            }
                        }
                        if (t.kind == "words") Hushword(t, names, false, { actions(it.toString()) }, header, hints = true) else Beadfall(t, names, false, { actions(it.toString()) }, header, hints = true)
                    }
                }
            }
        }
    }

    /** What a player touches before the picture: Second look and the pull are local states. */
    private val steps = mapOf("bead-second-look" to listOf("Thread 2"), "bead-pull" to listOf("Pull a bead", "Thread 4"))

    private fun press(name: String) {
        val n = rule.onAllNodes((hasText(name) or hasContentDescription(name)) and SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null }).fetchSemanticsNodes(false)
        assertTrue("nothing to press: $name", n.isNotEmpty())
        rule.runOnUiThread { n.first().config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }

    private fun shoot(name: String, set: List<Pair<String, Table>>, themes: List<Boolean> = listOf(false, true), still: Boolean = true) {
        rule.setContent { Stage(still) }
        for ((state, t) in set) for (dark in themes) {
            shown = null
            rule.waitForIdle()
            shown = t to dark
            rule.waitForIdle()
            steps[state].orEmpty().forEach { press(it) }
            captureScreenRoboImage("build/shots/boards/$name-$state${if (dark) "-dark" else ""}.png")
        }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() {
        shoot("phone", hush() + bead())
        // Every legal move is offered to a screen reader; every key and thread can be found by its name.
        shown = bead()[1].second to false
        rule.waitForIdle()
        val board = rule.onAllNodes(SemanticsMatcher("has moves") { (it.config.getOrNull(SemanticsActions.CustomActions)?.size ?: 0) >= 7 }).fetchSemanticsNodes(false)
        assertTrue("board actions", board.isNotEmpty())
        assertTrue("threads", rule.onAllNodes(hasContentDescription("Thread 7")).fetchSemanticsNodes(false).isNotEmpty())
        shown = hush()[1].second to false
        rule.waitForIdle()
        for (k in listOf("Q", "Z", "Send the guess", "Delete the last letter")) assertTrue("key $k", rule.onAllNodes(hasContentDescription(k)).fetchSemanticsNodes(false).isNotEmpty())
        val sent = ArrayList<String>()
        actions = { sent += it }
        for (k in listOf("R", "H", "Y", "M", "E", "Send the guess")) rule.onAllNodes(hasContentDescription(k)).fetchSemanticsNodes(false).first().let { n -> rule.runOnUiThread { n.config[SemanticsActions.OnClick].action?.invoke() } }
        rule.waitForIdle()
        captureScreenRoboImage("build/shots/boards/phone-hush-typed.png")
        assertTrue("guess sent: $sent", sent.any { it.contains("rhyme") })
        println("BOARD WORDS: " + rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }.take(6))
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = shoot("small", hush() + bead(), listOf(false))

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", hush().filterIndexed { i, _ -> i in setOf(1, 3, 4) } + bead().filterIndexed { i, _ -> i in setOf(1, 4) })

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", hush().filterIndexed { i, _ -> i in setOf(1, 4) } + bead().filterIndexed { i, _ -> i in setOf(2, 3) }, listOf(false))

    /** Moments half way: a row turning, the knot being tied, a bead on its way down. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = bead()[0].second to false // the first frames only load fonts and measure
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        for ((state, t, at) in listOf(Triple("hush-middle", hush()[1].second, 420L), Triple("hush-found", hush()[4].second, 1500L), Triple("bead-middle", bead()[1].second, 230L), Triple("bead-won", bead()[4].second, 1000L))) {
            shown = null
            rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            rule.mainClock.advanceTimeBy(at); rule.waitForIdle()
            captureScreenRoboImage("build/shots/boards/moment-$state.png")
        }
    }
}
