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
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription as described
import androidx.compose.ui.test.performTouchInput
import app.relay.core.Duel
import app.relay.core.GameEvent
import app.relay.games.ClockNow
import app.relay.games.EndScore
import app.relay.games.LocalTurnClock
import app.relay.games.LocalHere
import app.relay.games.LocalSigns
import app.relay.games.Sign
import app.relay.games.paced
import app.relay.games.score
import app.relay.ui.Button
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.Beadfall
import app.relay.games.Homeward
import app.relay.games.Shades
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.relay.core.Room as Table

/** Hushword and Beadfall drawn from hand-written tables, as the service would send them: pictures in build/shots/boards. */
@RunWith(RobolectricTestRunner::class)
class BoardLooksTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Computer 4")

    @Test fun eachWinningLineGetsItsOwnThread() {
        assertEquals(listOf(listOf(0, 1, 2, 3, 4)), runs(listOf(4, 3, 2, 1, 0), 7, 6))
        assertEquals(setOf(listOf(15, 16, 17, 18, 19), listOf(23, 17, 11, 5)), runs(listOf(5, 11, 15, 16, 17, 18, 19, 23), 7, 6).toSet())
        assertEquals("no line runs round the edge", emptyList<List<Int>>(), runs(listOf(5, 6, 7, 8), 7, 6))
    }

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, Json.parseToJsonElement(data))
    /** A finished table carries the score between the two people, with this game's result already in it ([past] ends with it). */
    private fun table(kind: String, rev: Long, game: String, events: List<GameEvent> = emptyList(), seats: Int = 2, done: Boolean = false, past: String = "wldwlww") = Table(
        "t$rev", kind, "", 0, if (done) "done" else "playing", rev, List(seats) { Seat("a$it", bot = it > 0, online = true) }, 0, 1, 6, 0, game = json(game), events = events,
        duels = if (done) listOf(Duel("a1", kind, past.count { it == 'w' }, past.count { it == 'l' }, past.count { it == 'd' }, past)) else null,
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

    internal fun hush(): List<Pair<String, Table>> = listOf(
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

    internal fun bead(): List<Pair<String, Table>> {
        val h = heightsOf(*mid)
        val pulls = """,{"type":"pull","col":3,"risk":false},{"type":"pull","col":4,"risk":true},{"type":"pull","col":5,"risk":false}"""
        val won = arrayOf(3 to 0, 10 to 0, 17 to 0, 24 to 0, 4 to 1, 11 to 1, 2 to 1, 5 to 1, 9 to 1)
        val lost = arrayOf(4 to 1, 11 to 1, 18 to 1, 25 to 1, 3 to 0, 10 to 0, 2 to 0, 5 to 0, 9 to 1, 1 to 0)
        val full = (0 until 42).map { it to listOf(0, 1, 1, 0, 0, 1)[(it % 7 + it / 7 * 2) % 6] }.toTypedArray()
        return listOf(
            "bead-empty" to table("beads", 11, beads(cells(), drops(heights = IntArray(7)))),
            "bead-middle" to table("beads", 12, beads(cells(*mid), drops(heights = h) + pulls, last = 5), listOf(ev("drop", 1, """{"col":5,"to":5}"""))),
            "bead-second-look" to table("beads", 13, beads(cells(*mid), drops(heights = h, risk = setOf(1)) + pulls, last = 5)),
            "bead-pull" to table("beads", 14, beads(cells(*mid), drops(heights = h) + pulls, last = 5)),
            "bead-won" to table("beads", 15, beads(cells(*won), "", ""","result":{"winner":0,"ranks":[0,1],"places":[1,2]}""", "over", -1, last = 24).replace("\"line\":[]", "\"line\":[3,10,17,24]"), listOf(ev("drop", 0, """{"col":3,"to":24}"""), ev("four", 0, """{"cells":[3,10,17,24]}"""), ev("gameOver", -1)), done = true),
            "bead-lost" to table("beads", 17, beads(cells(*lost), "", ""","result":{"winner":1,"ranks":[1,0],"places":[2,1]}""", "over", -1, last = 25).replace("\"line\":[]", "\"line\":[4,11,18,25]"), listOf(ev("drop", 1, """{"col":4,"to":25}"""), ev("four", 1, """{"cells":[4,11,18,25]}"""), ev("gameOver", -1)), done = true, past = "wldwlwl"),
            "bead-draw" to table("beads", 16, beads(cells(*full), "", ""","result":{"winner":-1,"ranks":[0,1],"places":[1,1]}""", "over", -1, false, 41), listOf(ev("full", -1)), done = true, past = "wldwlwd"),
        )
    }

    // ---- Homeward

    private fun lp(seat: Int, corner: Int, tokens: String, stitches: Int = 0, home: Int = 0, rank: Int = 0) =
        """{"seat":$seat,"corner":$corner,"start":${corner * 13},"tokens":[$tokens],"home":$home,"out":false,"finished":${rank > 0},"rank":$rank,"stitches":$stitches}"""
    private fun ludo(players: String, legal: String = "", turn: Int = 0, phase: String = "roll", dice: Int = 0, extra: String = "", twist: Boolean = true) =
        """{"kind":"ludo","turn":$turn,"phase":"$phase","seat":0,"dice":$dice,"sixes":0,"twist":$twist,"safe":[0,8,13,21,26,34,39,47],"players":[$players],"legal":[$legal]$extra}"""
    private fun mv(token: Int, to: Int, danger: String = "", catches: Int = -1) = """{"type":"move","token":$token,"to":$to,"catches":$catches,"danger":[$danger]}"""
    private val four = listOf(lp(0, 0, "-1,5,5,30"), lp(1, 1, "8,20,-1,56", home = 1), lp(2, 2, "-1,-1,47,51"), lp(3, 3, "3,3,3,-1")).joinToString(",")
    private val two0 = lp(1, 2, "36,-1,-1,-1")

    internal fun homeward(): List<Pair<String, Table>> = listOf(
        "ludo-start" to table("ludo", 31, ludo(lp(0, 0, "-1,-1,-1,-1") + "," + lp(1, 2, "-1,-1,-1,-1"), """{"type":"roll"}""")),
        "ludo-middle" to table("ludo", 32, ludo(four, mv(1, 9, "2,5") + "," + mv(2, 9, "2,5") + "," + mv(3, 34), phase = "move", dice = 4), listOf(ev("roll", 0, """{"dice":4}""")), 4),
        "ludo-capture" to table("ludo", 33, ludo(lp(0, 0, "-1,-1,-1,-1", 1) + "," + two0, """{"type":"roll"}""", dice = 5), listOf(ev("move", 1, """{"token":0,"from":31,"to":36,"ring":10}"""), ev("capture", 1, """{"victim":0,"token":0}"""))),
        "ludo-out" to table("ludo", 34, ludo(lp(0, 0, "12,0,-1,-1") + "," + lp(1, 2, "40,-1,-1,-1"), """{"type":"roll"}""", dice = 6), listOf(ev("move", 0, """{"token":1,"from":-1,"to":0,"ring":0}"""))),
        "ludo-home" to table("ludo", 35, ludo(lp(0, 0, "56,20,-1,-1", home = 1) + "," + lp(1, 2, "44,2,-1,-1"), turn = 1, dice = 3), listOf(ev("move", 0, """{"token":0,"from":53,"to":56,"ring":-1}"""), ev("home", 0, """{"token":0}"""))),
        "ludo-stitch" to table("ludo", 36, ludo(lp(0, 0, "-1,-1,-1,-1", 3) + "," + lp(1, 2, "17,-1,-1,-1"), turn = 1, dice = 3), listOf(ev("roll", 0, """{"dice":3}"""), ev("noMove", 0, """{"dice":3}"""), ev("stitch", 0, """{"count":3}"""))),
        "ludo-choose" to table("ludo", 37, ludo(lp(0, 0, "-1,-1,-1,-1", 3) + "," + lp(1, 2, "22,-1,-1,-1"), """{"type":"roll"},{"type":"choose","dice":6}""", dice = 2)),
        "ludo-triple" to table("ludo", 38, ludo(lp(0, 0, "14,30,-1,-1") + "," + lp(1, 2, "22,-1,-1,-1"), turn = 1, dice = 6), listOf(ev("roll", 0, """{"dice":6}"""), ev("tripleSix", 0))),
        "ludo-won" to table("ludo", 39, ludo(lp(0, 0, "56,56,56,56", home = 4, rank = 1) + "," + lp(1, 2, "48,51,-1,30"), turn = -1, phase = "over", dice = 2, extra = ""","result":{"winner":0,"ranks":[0,1]}"""),
            listOf(ev("move", 0, """{"token":3,"from":54,"to":56,"ring":-1}"""), ev("finish", 0, """{"rank":1}"""), ev("gameOver", 0, """{"ranks":[0,1]}""")), done = true),
    )

    // ---- the stage: the page's top bar above the board, and a result card as the page draws it

    private var shown by mutableStateOf<Pair<Table, Boolean>?>(null)
    private var bars by mutableStateOf(0 to 0) // Android's bars above and below the page, in dp
    private var busy by mutableStateOf(false)
    private var clock by mutableStateOf<ClockNow?>(null)
    private var signs by mutableStateOf<Map<Int, Sign>>(emptyMap())
    private var here by mutableStateOf<List<Int>?>(null)
    private var video by mutableStateOf(false)

    // A stand-in for the live pictures of a video call: a face of its own colour with a letter, the size the table gives it.
    private val fakeFaces: (String, Modifier) -> (@Composable () -> Unit)? = { who, m ->
        {
            val hue = listOf(0xFF8A5A44, 0xFF46677A, 0xFF5F7A46, 0xFF7A4662)[(who.hashCode() and 0x7fffffff) % 4]
            androidx.compose.foundation.layout.Box(m.clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(hue)), androidx.compose.ui.Alignment.Center) {
                app.relay.ui.Say(who.take(1).uppercase().ifEmpty { "Y" }, app.relay.ui.Type.title, color = androidx.compose.ui.graphics.Color.White)
            }
        }
    }
    private var actions: (String) -> Unit = {}

    // ---- Shades: ids 0..107, suit s owns s*25..s*25+24; 100..103 any, 104..107 any4
    private val suits = listOf("neelam", "manjal", "pachai", "kaavi")
    private fun card(id: Int): String {
        if (id >= 100) return """{"id":$id,"suit":"","kind":"${if (id >= 104) "any4" else "any"}","value":0}"""
        val r = id % 25
        val (k, v) = when { r == 0 -> "num" to 0; r <= 18 -> "num" to (1 + (r - 1) / 2); r <= 20 -> "pause" to 0; r <= 22 -> "turn" to 0; else -> "take2" to 0 }
        return """{"id":$id,"suit":"${suits[id / 25]}","kind":"$k","value":$v}"""
    }
    private fun vp(seat: Int, count: Int, catchable: Boolean = false) = """{"seat":$seat,"count":$count,"out":false,"last":${count == 1},"catchable":$catchable}"""
    private fun shades(hand: List<Int>, top: Int, legal: String, players: String, suit: String = suits[top / 25 % 4], turn: Int = 0, dir: Int = 1, phase: String = "play", discard: Int = 12, extra: String = "") =
        """{"kind":"vannam","turn":$turn,"phase":"$phase","seat":0,"dir":$dir,"suit":"$suit","top":${card(top)},"drawCount":54,"discardCount":$discard,
        "hand":[${hand.joinToString(",") { card(it) }}],"drawn":-1,"catch":-1,"players":[$players],"legal":[$legal],"result":null$extra}"""
    private fun plays(vararg ids: Int) = ids.joinToString(",") { """{"type":"play","card":$it,"leavesOne":false${if (it >= 100) ""","suits":["neelam","manjal","pachai","kaavi"]""" else ""}}""" }
    private val hand7 = listOf(3, 12, 27, 33, 47, 60, 101)
    private fun shadesLost() = "shades-lost" to table("vannam", 49, shades(listOf(3, 12, 27), 33, "", vp(0, 3) + "," + vp(1, 0) + "," + vp(2, 5), turn = -1, phase = "over", extra = ""","result":{"winner":1,"ranks":[1,0,2]}""").replace("\"result\":null", "\"r0\":null"),
        listOf(ev("play", 1, """{"card":${card(33)},"suit":"manjal"}"""), ev("gameOver", 1, """{"ranks":[1,0,2],"scores":[22,0,61]}""")), 3, done = true, past = "wlwl")
    /** Shades with six at the table. */
    internal fun shadesSix() = table("vannam", 49, shades(listOf(3, 12, 27, 47, 60, 101), 9, plays(3, 12, 101) + """,{"type":"draw"}""", (0 until 6).joinToString(",") { vp(it, 6 - it % 4) }), seats = 6)
    internal fun shadesSet(): List<Pair<String, Table>> = listOf(
        "shades-deal" to table("vannam", 41, shades(hand7, 5, plays(3, 101) + """,{"type":"draw"}""", vp(0, 7) + "," + vp(1, 7) + "," + vp(2, 7), discard = 1), seats = 3),
        "shades-middle" to table("vannam", 42, shades(listOf(3, 12, 27, 47, 60, 101), 9, plays(3, 12, 101) + """,{"type":"draw"}""", vp(0, 6) + "," + vp(1, 4) + "," + vp(2, 5)),
            listOf(ev("play", 1, """{"card":${card(7)},"suit":"neelam"}"""), ev("play", 2, """{"card":${card(9)},"suit":"neelam"}""")), 3),
        "shades-choose" to table("vannam", 48, shades(listOf(3, 12, 27, 47, 60, 101), 9, plays(3, 12, 101) + """,{"type":"draw"}""", vp(0, 6) + "," + vp(1, 4) + "," + vp(2, 5)), seats = 3),
        "shades-skip" to table("vannam", 43, shades(listOf(3, 12, 27, 47, 60, 101), 20, plays(3, 101) + """,{"type":"draw"}""", vp(0, 6) + "," + vp(1, 3) + "," + vp(2, 5), turn = 0),
            listOf(ev("play", 2, """{"card":${card(20)},"suit":"neelam"}""")), 3),
        "shades-reverse" to table("vannam", 44, shades(listOf(3, 12, 27, 47, 60, 101), 21, plays(3, 101) + """,{"type":"draw"}""", vp(0, 6) + "," + vp(1, 3) + "," + vp(2, 4), dir = -1),
            listOf(ev("play", 1, """{"card":${card(21)},"suit":"neelam"}"""), ev("reverse", 1)), 3),
        "shades-penalty" to table("vannam", 45, shades(listOf(3, 12, 27, 47, 60, 101, 70, 71, 80, 90), 104, plays(101) + """,{"type":"draw"}""", vp(0, 10) + "," + vp(1, 3), suit = "manjal"),
            listOf(ev("play", 1, """{"card":${card(104)},"suit":"manjal"}"""), ev("penalty", 0, """{"count":4,"reason":"any4"}"""))),
        "shades-last" to table("vannam", 46, shades(listOf(3, 12, 27), 30, """{"type":"catch","seat":1}""", vp(0, 3) + "," + vp(1, 1, true) + "," + vp(2, 4), turn = 2, suit = "manjal").replace("\"catch\":-1", "\"catch\":1"),
            listOf(ev("play", 1, """{"card":${card(30)},"suit":"manjal"}""")), 3),
        "shades-won" to table("vannam", 47, shades(emptyList(), 33, "", vp(0, 0) + "," + vp(1, 2) + "," + vp(2, 5), turn = -1, phase = "over", extra = ""","result":{"winner":0,"ranks":[0,1,2]}""").replace("\"result\":null", "\"r0\":null"),
            listOf(ev("play", 0, """{"card":${card(33)},"suit":"manjal"}"""), ev("gameOver", 0, """{"ranks":[0,1,2],"scores":[62,0,0]}""")), 3, done = true),
    )

    @Composable
    private fun Stage(still: Boolean) {
        val (t, dark) = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false, LocalTurnClock provides clock, LocalSigns provides signs, LocalHere provides here, app.relay.games.LocalSeatVideo provides (if (video) fakeFaces else null)) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(top = bars.first.dp, bottom = bars.second.dp)) {
                    TopBar(when (t.kind) { "words" -> "Hushword"; "beads" -> "Beadfall"; "ludo" -> "Homeward"; else -> "Shades" }, {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // The page's result card as people see it: the score between the two, turning over, and Play again.
                        val header: @Composable () -> Unit = {
                            if (t.status == "done") Column(Modifier.fillMaxWidth().testTag("result"), Arrangement.spacedBy(8.dp)) {
                                t.duels?.firstOrNull()?.let { EndScore(t, "Contact", it.score()) }
                                Button("Play again") {}
                            }
                        }
                        val send: (JsonObject) -> Unit = { actions(it.toString()) }
                        when (t.kind) {
                            "words" -> Hushword(t, names, false, send, header, hints = true)
                            "beads" -> Beadfall(t, names, busy, send, header, hints = true)
                            "ludo" -> Homeward(t, names, busy, send, header, hints = true)
                            else -> Shades(t, names, false, send, header)
                        }
                    }
                }
            }
        }
    }

    /** What a player touches before the picture: Second look and the pull are local states. */
    private val steps = mapOf("bead-second-look" to listOf("Thread 2"), "bead-pull" to listOf("Pull a bead", "Thread 4"), "ludo-middle" to listOf("Other piece", "Other piece"), "shades-choose" to listOf("Wild, can be played"))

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
            wholeKeys("$name-$state")
        }
    }

    /** What can be pressed on a board, and who plays, is read to its end: on a narrow phone the name of a colour was "Ma…", with large letters a key was "Draw a …". */
    private fun wholeKeys(where: String) {
        for (w in listOf("Last card!", "Catch", "Catch Contact", "Back", "Lamp", "Costs a guess", "Give up", "Red", "Yellow", "Green", "Blue", "Contact", "Guest", "Row 3", "Found in 3", "Drop it", "Pull it", "Pull a bead", "Cancel"))
            for (n in rule.onAllNodes(androidx.compose.ui.test.hasTextExactly(w), useUnmergedTree = true).fetchSemanticsNodes(false)) {
                val out = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                for (l in out) assertTrue("$where: \"$w\" is whole", (0 until l.lineCount).none { l.isLineEllipsized(it) })
            }
        // The sentence above the buttons, too: with large letters "Contact played Yellow 3. Guest's turn." ended in "G…", though there was room for a second line.
        for (n in rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("status")) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes(false)) {
            val out = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
            for (l in out) assertTrue("$where: \"${l.layoutInput.text}\" is whole", (0 until l.lineCount).none { l.isLineEllipsized(it) })
        }
    }

    /** Whoever touched the board while the other one played found their own next tap dead: the board still held it against the turn before. */
    @Test fun aTouchInTheOthersTurnDoesNotSwallowTheNextOne() {
        val sent = ArrayList<String>(); actions = { sent += it }
        rule.setContent { Stage(true) }
        fun tap() { rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput { down(center); up() }; rule.waitForIdle() }
        val h = IntArray(7); val t = table("beads", 90, beads(cells(), "", turn = 1))
        shown = t to false; rule.waitForIdle()
        tap(); assertEquals("not my turn", emptyList<String>(), sent)
        shown = t.copy(rev = 91, game = json(beads(cells(3 to 1), drops(heights = h.copyOf().also { it[3] = 1 }), last = 3)), events = listOf(ev("drop", 1, """{"col":3,"to":3}"""))) to false; rule.waitForIdle()
        tap(); assertEquals("my turn: one tap, one bead", listOf("""{"type":"drop","col":3}"""), sent)
        // A bead that lets the other finish four asks once more: the first tap shows it, the second one drops it.
        sent.clear(); shown = t.copy(rev = 92, game = json(beads(cells(3 to 1, 10 to 0), "", turn = 1, last = 10))) to false; rule.waitForIdle()
        tap()
        shown = t.copy(rev = 93, game = json(beads(cells(3 to 1, 10 to 0, 17 to 1), drops(risk = setOf(3), heights = h.copyOf().also { it[3] = 3 }), last = 17)), events = listOf(ev("drop", 1, """{"col":3,"to":17}"""))) to false; rule.waitForIdle()
        tap(); assertEquals("held back", emptyList<String>(), sent); assertTrue("and said: ${said()}", said().any { "lets Contact finish four" in it })
        tap(); assertEquals(listOf("""{"type":"drop","col":3}"""), sent)
    }

    /** The ring of the colour in force ran through "Yellow · clockwise", and the cards of the other one's fan stood behind their name. */
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun nothingRunsThroughTheWordsOnTheTableOfShades() {
        rule.setContent { Stage(true) }
        fun look(name: String): android.graphics.Bitmap { rule.waitForIdle(); val f = "build/shots/boards/$name.png"; captureScreenRoboImage(f); return android.graphics.BitmapFactory.decodeFile(f) }
        fun count(b: android.graphics.Bitmap, l: Float, t: Float, r: Float, u: Float, ok: (Int) -> Boolean) = (l.toInt() until r.toInt()).sumOf { x -> (t.toInt() until u.toInt()).count { y -> ok(b.getPixel(x, y)) } }
        val set = shadesSet().toMap()
        shown = set.getValue("shades-penalty") to false
        val a = look("shades-words-ring")
        val at = rule.onNode(hasText("clockwise", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("points of the yellow ring in the words", 0, count(a, at.left, at.top, at.right, at.bottom) { android.graphics.Color.red(it) - android.graphics.Color.blue(it) > 60 })
        shown = null; rule.waitForIdle(); shown = set.getValue("shades-deal") to false
        val b = look("shades-words-fan")
        val seat = rule.onAllNodes(hasContentDescription("7 cards", substring = true)).fetchSemanticsNodes().first().boundsInRoot
        val row = with(rule.density) { 22.dp.toPx() }
        assertEquals("points of cards behind the name", 0, count(b, seat.left, seat.bottom - row, seat.right, seat.bottom) { p -> listOf(android.graphics.Color.red(p) - 0x26, android.graphics.Color.green(p) - 0x25, android.graphics.Color.blue(p) - 0x4A).all { kotlin.math.abs(it) < 10 } })
    }

    /** While the start or a move is on its way the board takes nothing, so it must not offer anything either (a screen reader would say it is done). */
    @Test fun aBusyBoardOffersNothing() {
        fun offers() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes(false)
            .flatMap { it.config[SemanticsActions.CustomActions] }.map { it.label }.filter { it.startsWith("Drop on") || it.startsWith("Pull your") || it.startsWith("Move your") }
        rule.setContent { Stage(true) }
        for (t in listOf(bead()[0].second, bead()[3].second, homeward().toMap().getValue("ludo-middle"))) {
            shown = null; busy = false; rule.waitForIdle()
            shown = t to false; rule.waitForIdle()
            assertTrue("${t.kind}: a free board offers its moves", offers().isNotEmpty())
            busy = true; rule.waitForIdle()
            assertEquals("${t.kind}: a busy one offers none", emptyList<String>(), offers())
        }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() {
        shoot("phone", hush() + bead() + homeward() + shadesSet())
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

    /** On a low phone the two cards of the end lay on the finished board, in Beadfall on the four that won. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun theFinishedBoardIsFreeOnALowPhone() = boardIsFree("low")
    @Config(qualifiers = "w360dp-h720dp-xhdpi") @Test fun theFinishedBoardIsFreeOnAPhoneOfMiddleHeight() = boardIsFree("middle")
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun theFinishedBoardIsFreeOnATablet() = boardIsFree("tablet", wide = true)
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun theFinishedBoardIsFreeOnAnUprightTablet() = boardIsFree("tablet-upright", wide = true)
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theFinishedBoardIsFreeOnAPhoneOnItsSide() = boardIsFree("side", wide = true)
    /** [wide]: the seats stand beside the board, away from the banner, and stay. */
    private fun boardIsFree(name: String, wide: Boolean = false) {
        bars = 24 to if (name == "side") 24 else 48
        rule.setContent { Stage(true) }
        fun seats() = rule.onAllNodes(androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("seats"))).fetchSemanticsNodes(false)
        shown = bead().first { it.second.status == "playing" }.second to false; rule.waitForIdle(); assertFalse("$name: a running game shows its seats", !wide && seats().isEmpty())
        for ((state, t) in (bead() + homeward()).filter { it.first == "bead-won" || it.first == "ludo-won" }) for (dark in listOf(false, true)) {
            shown = null; rule.waitForIdle(); shown = t to dark; rule.waitForIdle()
            val what = "$name-$state-bars${if (dark) "-dark" else ""}"; captureScreenRoboImage("build/shots/boards/$what.png")
            fun at(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val lying = at("lying"); val stage = at("stage"); val result = at("result")
            val banner = rule.onAllNodes(androidx.compose.ui.test.hasText("You won", substring = true)).fetchSemanticsNodes().single().boundsInRoot
            assertFalse("$what: the board $lying lies under the banner $banner", lying.overlaps(banner))
            assertFalse("$what: the board $lying lies under the result $result", lying.overlaps(result))
            assertTrue("$what: no half of a seat looks out above the banner or beside the result", wide && name != "side" || seats().isEmpty()) // what stepped back is still there, but nobody sees or hears it
            assertTrue("$what: the board $lying is inside $stage", lying.left >= stage.left && lying.right <= stage.right)
            assertTrue("$what: it is still a board to look at: $lying of ${at("board")}", lying.height >= at("board").height * 0.4f - 1f)
        }
    }
    @Test fun whichStagesAreLow() {
        for ((w, h) in listOf(320 to 505, 360 to 505, 360 to 633)) assertTrue("$w x $h", app.relay.games.lowStage(w.dp, h.dp))
        for ((w, h) in listOf(412 to 805, 360 to 717, 892 to 349, 1280 to 700)) assertFalse("$w x $h", app.relay.games.lowStage(w.dp, h.dp))
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = shoot("small", hush() + bead() + homeward() + shadesSet(), listOf(false))

    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun landscape() = shoot("land", bead().filterIndexed { i, _ -> i in setOf(1, 4) } + homeward().filterIndexed { i, _ -> i in setOf(1, 8) } + hush().filterIndexed { i, _ -> i in setOf(1) } + shadesSet().filterIndexed { i, _ -> i in setOf(1) })

    /** A big phone at its own sharpness (412 x 892 dp at about 3.5 pixels to the dp). */
    @Config(qualifiers = "w412dp-h892dp-xxxhdpi")
    @Test fun s26() = shoot("s26", bead().filterIndexed { i, _ -> i in setOf(1) } + homeward().filterIndexed { i, _ -> i in setOf(1) } + hush().filterIndexed { i, _ -> i in setOf(1) } + shadesSet().filterIndexed { i, _ -> i in setOf(1) })

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun narrow() = shoot("narrow", homeward().filterIndexed { i, _ -> i in setOf(1, 6, 8) } + shadesSet().filterIndexed { i, _ -> i in setOf(1, 2, 6) }.filterIndexed { i, _ -> i in setOf(1, 6) }, listOf(false, true))

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", hush().filterIndexed { i, _ -> i in setOf(1, 3, 4) } + bead().filterIndexed { i, _ -> i in setOf(1, 4) } + homeward().filterIndexed { i, _ -> i in setOf(1, 8) } + shadesSet().filterIndexed { i, _ -> i in setOf(1, 7) }.filterIndexed { i, _ -> i in setOf(1, 6) })

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", hush().filterIndexed { i, _ -> i in setOf(1, 4) } + bead().filterIndexed { i, _ -> i in setOf(2, 3) } + homeward().filterIndexed { i, _ -> i in setOf(1, 6) } + shadesSet().filterIndexed { i, _ -> i in setOf(1, 6) }.filterIndexed { i, _ -> i in setOf(1, 6) }, listOf(false))

    /** The still stage: board and controls keep their bounds before a roll, while it rolls, after a pass and on another's turn. */
    private fun stays() {
        val h = homeward().toMap()
        val b = bead()
        val sets = listOf(
            "Homeward" to listOf(h.getValue("ludo-start"), h.getValue("ludo-middle"), h.getValue("ludo-stitch"), h.getValue("ludo-capture"), h.getValue("ludo-triple")),
            "Beadfall" to listOf(b[0].second, b[1].second, b[2].second, b[3].second),
        )
        rule.setContent { Stage(false) }
        // The seat room is fixed for a game; four people stand in two rows, so tables are compared with others of their size.
        for ((game, all) in sets) for (list in all.groupBy { it.seats?.size }.values) {
            var first: List<androidx.compose.ui.geometry.Rect>? = null
            for (t in list) for (ms in listOf(0L, 300L, 2500L)) {
                shown = t to false
                rule.mainClock.advanceTimeBy(ms); rule.waitForIdle()
                val now = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
                if (first == null) first = now else assertEquals("$game ${t.rev} at $ms ms", first, now)
            }
        }
    }

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun stageStaysSmall() = stays()

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun stageStaysTall() = stays()

    /** Moments half way: a row turning, the knot being tied, a bead on its way down. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = bead()[0].second to false // the first frames only load fonts and measure
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        val h = homeward().toMap()
        val ludo = listOf(
            Triple("ludo-roll", h.getValue("ludo-middle"), 200L), Triple("ludo-capture-hop", h.getValue("ludo-capture"), 380L), Triple("ludo-capture-flight", h.getValue("ludo-capture"), 1080L),
            Triple("ludo-out", h.getValue("ludo-out"), 170L), Triple("ludo-home", h.getValue("ludo-home"), 560L), Triple("ludo-stitch", h.getValue("ludo-stitch"), 900L),
            Triple("ludo-triple", h.getValue("ludo-triple"), 700L), Triple("ludo-won", h.getValue("ludo-won"), 1000L),
        )
        val v = shadesSet().toMap()
        val more = listOf(
            Triple("shades-deal", v.getValue("shades-deal"), 420L), Triple("shades-play", v.getValue("shades-middle"), 600L), Triple("shades-skip", v.getValue("shades-skip"), 330L),
            Triple("shades-penalty", v.getValue("shades-penalty"), 640L), Triple("shades-reverse", v.getValue("shades-reverse"), 620L), Triple("shades-won", v.getValue("shades-won"), 900L),
        )
        for ((state, t, at) in listOf(Triple("hush-middle", hush()[1].second, 420L), Triple("hush-found", hush()[4].second, 1500L), Triple("bead-middle", bead()[1].second, 950L), Triple("bead-won", bead()[4].second, 1150L)) + ludo + more) {
            shown = null
            rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            rule.mainClock.advanceTimeBy(at); rule.waitForIdle()
            captureScreenRoboImage("build/shots/boards/moment-$state.png")
        }
    }

    /**
     * The cinema, each movement at three moments on a stopped clock: the openings, the light walking to the next seat,
     * a bead travelling and falling, four tied, the finales (won, lost, a draw), the die gathered and thrown, a key going down.
     */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun cinema() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = bead()[3].second to false
        repeat(3) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        val h = homeward().toMap(); val b = bead().toMap(); val v = (shadesSet() + shadesLost()).toMap(); val w = hush().toMap()
        fun end(t: Table) = paced(t, null).script.length
        fun hand(t: Table) = paced(t, null).handAt
        fun at(name: String, t: Table, vararg ms: Long, dark: Boolean = false) {
            shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to dark
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            var now = 0L
            ms.forEachIndexed { i, m ->
                rule.mainClock.advanceTimeBy(m - now); rule.waitForIdle(); now = m
                captureScreenRoboImage("build/shots/boards/cinema-$name-${i + 1}.png")
            }
        }
        at("open-ludo", h.getValue("ludo-start"), 250, 800, 1300)
        at("open-bead", b.getValue("bead-empty"), 250, 800, 1300, dark = true)
        at("open-hush", w.getValue("hush-start"), 800)
        at("open-shades", v.getValue("shades-deal"), 800, 1700, 2600)
        h.getValue("ludo-capture").let { at("hand-ludo", it, hand(it) + 120, hand(it) + 330, hand(it) + 560) }
        b.getValue("bead-middle").let { at("hand-bead", it, hand(it) + 120, hand(it) + 330, hand(it) + 560) }
        at("fall-bead", b.getValue("bead-middle"), 400, 950, 1250)
        at("four-bead", b.getValue("bead-won"), 900, 1150, 1600)
        b.getValue("bead-won").let { at("won-bead", it, end(it) + 300, end(it) + 800, end(it) + 2100) }
        b.getValue("bead-lost").let { at("lost-bead", it, end(it) + 500, end(it) + 1000, end(it) + 2100) }
        b.getValue("bead-draw").let { at("draw-bead", it, end(it) + 400, end(it) + 900, end(it) + 2100, dark = true) }
        h.getValue("ludo-won").let { at("won-ludo", it, end(it) + 600, end(it) + 2100, dark = true) }
        v.getValue("shades-won").let { at("won-shades", it, end(it) - 700, end(it) + 2100) }
        v.getValue("shades-lost").let { at("lost-shades", it, end(it) + 2100) }
        at("won-hush", w.getValue("hush-found"), 1700 + 2100)
        // The die one wants to throw: pressed, gathered, thrown.
        shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
        shown = h.getValue("ludo-choose") to false
        repeat(4) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        val pad = rule.onNode(described("Roll the die"))
        pad.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(32); rule.waitForIdle(); captureScreenRoboImage("build/shots/boards/cinema-throw-1.png")
        rule.mainClock.advanceTimeBy(500); rule.waitForIdle(); captureScreenRoboImage("build/shots/boards/cinema-throw-2.png")
        pad.performTouchInput { moveBy(Offset(120f, 0f)); up() }
        rule.mainClock.advanceTimeBy(110); rule.waitForIdle(); captureScreenRoboImage("build/shots/boards/cinema-throw-3.png")
        // A letter key under the finger goes down onto its lip.
        shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
        shown = w.getValue("hush-middle") to false
        repeat(4) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        val key = rule.onAllNodes(described("R")).onFirst()
        key.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(48); rule.waitForIdle(); captureScreenRoboImage("build/shots/boards/cinema-key-1.png")
        key.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(48); rule.waitForIdle(); captureScreenRoboImage("build/shots/boards/cinema-key-2.png")
    }

    /**
     * The turn clock in each world, on my turn and on the other's: at the start, in the last third (the warp draws tight),
     * in the last seconds (the plucked warp, the pulse) and the moment time is up. The stage must not move for it.
     */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun turnClock() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val h = homeward().toMap(); val b = bead().toMap()
        val set = listOf("ludo" to h.getValue("ludo-choose"), "bead" to b.getValue("bead-middle"), "hush" to hush()[1].second, "shades" to shadesSet()[1].second)
        fun bounds() = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        for ((name, t) in set) for (mine in listOf(true, false)) {
            clock = null; shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to !mine
            repeat(8) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() } // the act and the opening are over
            val before = bounds()
            clock = ClockNow(30_000, 30_000, mine, "Contact")
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            var now = 0L
            for ((moment, at) in listOf("start" to 1_000L, "third" to 22_000L, "rush" to 27_700L, "up" to 30_250L)) {
                rule.mainClock.advanceTimeBy(at - now); rule.waitForIdle(); now = at
                captureScreenRoboImage("build/shots/boards/clock-$name-${if (mine) "mine" else "theirs"}-$moment.png")
            }
            assertEquals("the clock moves nothing on the $name table", before, bounds())
        }
        clock = null
    }

    /** After a time-out the same person can have the same full time once more: the clock starts again and does not stay at "Time". */
    @Test fun theClockStartsAgainWithTheSameTime() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        shown = homeward().toMap().getValue("ludo-choose") to false
        repeat(8) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
        fun says(words: String) {
            val all = rule.onAllNodes(SemanticsMatcher("described") { it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) }, useUnmergedTree = true)
                .fetchSemanticsNodes().flatMap { it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] }
            assertTrue("$words is not among $all", words in all)
        }
        repeat(2) {
            clock = ClockNow(10_000, 10_000, true, "Contact")
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() // the page takes the new time over
            rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle(); says("Your turn, 10 seconds.")
            rule.mainClock.advanceTimeBy(11_000); rule.waitForIdle(); says("Time is up.")
        }
        clock = null
    }

    /** The clock in its last seconds on a small phone, a phone on its side and a tablet. */
    private fun clockRush(dir: String) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        for ((name, t) in listOf("ludo" to homeward().toMap().getValue("ludo-choose"), "shades" to shadesSet()[1].second, "hush" to hush()[1].second)) {
            clock = null; shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            repeat(8) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
            clock = ClockNow(15_000, 3_400, true, "Contact")
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            rule.mainClock.advanceTimeBy(500); rule.waitForIdle()
            captureScreenRoboImage("build/shots/boards/clock-$dir-$name.png")
        }
        clock = null
    }
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun clockSmall() = clockRush("small")
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun clockLand() = clockRush("land")
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun clockTablet() = clockRush("tablet")

    /**
     * Live at the table: the other person here and aiming a bead, shaking the die, holding a card up in the fan, typing
     * blank tiles into their row; the same tables with the other away; a cheer in flight. None of it moves the stage.
     */
    private fun said(): List<String> = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false)
        .flatMap { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text } }

    private fun callAt(prefix: String) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        val tables = listOf(
            "bead" to table("beads", 71, beads(cells(), drops(heights = IntArray(7)), turn = 1)),
            "ludo" to table("ludo", 72, ludo(lp(0, 0, "-1,-1,-1,-1") + "," + lp(1, 2, "-1,-1,-1,-1"), turn = 1)),
            "shades" to table("vannam", 73, shades(listOf(3, 12, 27, 47, 60, 101), 9, "", vp(0, 6) + "," + vp(1, 4), turn = 1)),
            "hush" to hush().toMap().getValue("hush-extra"),
        )
        for ((name, t) in tables) {
            video = true; clock = null; shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            repeat(8) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() }
            clock = ClockNow(15_000, 4_200, false, "Contact")
            rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
            captureScreenRoboImage("build/shots/boards/$prefix-$name.png")
            val (board, controls, status) = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
            assertTrue("the $name board keeps room in a call: $board", board.height > 160f * rule.density.density)
            assertTrue("the $name board stays above the words: $board $status", board.bottom <= status.top + 1f && (name == "shades" || status.bottom <= controls.top + 1f))
        }
        video = false; clock = null
    }

    // A video call at the table: the faces stay large enough to see a reaction, with the clock running, on every game.
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun callFaces() = callAt("call")

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun callFacesSmall() = callAt("call-small")

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun live() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage(false) }
        fun bounds() = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        fun sign(seat: Int, what: String, value: Int) { signs = mapOf(seat to Sign(what, value, app.relay.games.signNow())) }
        fun sit(t: Table) {
            signs = emptyMap(); here = null; shown = null; rule.mainClock.advanceTimeBy(100); rule.waitForIdle()
            shown = t to false
            repeat(8) { rule.mainClock.advanceTimeBy(500); rule.waitForIdle() } // the opening and the act are over
        }
        // waitForIdle first: a sign set just now is taken in before the time runs, else the frames go by without it
        fun shot(name: String, ms: Long = 0) { rule.waitForIdle(); if (ms > 0) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }; captureScreenRoboImage("build/shots/boards/live-$name.png") }
        val bead = table("beads", 61, beads(cells(), drops(heights = IntArray(7)), turn = 1))
        val ludo = table("ludo", 62, ludo(lp(0, 0, "-1,-1,-1,-1") + "," + lp(1, 2, "-1,-1,-1,-1"), turn = 1))
        val cards = table("vannam", 63, shades(listOf(3, 12, 27, 47, 60, 101), 9, "", vp(0, 6) + "," + vp(1, 4) + "," + vp(2, 5), turn = 1), seats = 3)
        val words = hush().toMap().getValue("hush-extra")
        for ((name, t, what) in listOf(Triple("bead", bead, "aim"), Triple("ludo", ludo, "shake"), Triple("shades", cards, "hold"), Triple("hush", words, "typing"))) {
            sit(t)
            val before = bounds()
            here = listOf(0, 1, 2)
            when (what) {
                "aim" -> { sign(1, "aim", 2); shot("$name-aim-1", 120); shot("$name-aim-2", 500); sign(1, "aim", 5); shot("$name-aim-3", 180) }
                "shake" -> { sign(1, "shake", 1); shot("$name-shake-1", 40); shot("$name-shake-2", 100) }
                "hold" -> { sign(1, "hold", 1); shot("$name-hold", 300); assertTrue("their held card is said: ${said()}", said().any { "holding a card up" in it }) }
                else -> { signs = mapOf(1 to Sign("typing", 3, app.relay.games.signNow()), 2 to Sign("typing", 1, app.relay.games.signNow())); shot("$name-typing", 100); assertTrue("their typing is said: ${said()}", said().any { ", typing" in it }) }
            }
            assertEquals("signs move nothing on the $name table", before, bounds())
            // Old signs are dropped: two seconds on, the table is as it was.
            shot("$name-old", 2300)
            here = listOf(0); signs = emptyMap()
            shot("$name-away", 200)
            assertEquals("an away seat moves nothing on the $name table", before, bounds())
        }
        // A cheer flies over the seats, not the board.
        sit(ludo); here = listOf(0, 1)
        sign(1, "cheer", 0); shot("cheer-1", 300); shot("cheer-2", 600)
        signs = emptyMap(); here = null
    }
}
