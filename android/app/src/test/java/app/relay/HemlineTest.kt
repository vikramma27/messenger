package app.relay

import android.app.Application
import android.graphics.BitmapFactory
import android.provider.Settings.Global
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallRoom
import app.relay.calls.LocalFilm
import app.relay.calls.Me
import app.relay.calls.Place
import app.relay.calls.RoomActs
import app.relay.core.Duel
import app.relay.core.GameEvent
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.games.CallRoomUi
import app.relay.games.ClockNow
import app.relay.games.EndScore
import app.relay.games.HANDOVER
import app.relay.games.HemGeo
import app.relay.games.Hemline
import app.relay.games.LocalCallRoom
import app.relay.games.LocalHere
import app.relay.games.LocalLow
import app.relay.games.LocalRoomCards
import app.relay.games.LocalSigns
import app.relay.games.LocalTell
import app.relay.games.LocalTurnClock
import app.relay.games.OTHERS
import app.relay.games.SHOWN_MAX
import app.relay.games.SeatChip
import app.relay.games.Sign
import app.relay.games.TableWithRoom
import app.relay.games.Clear
import app.relay.games.besideOf
import app.relay.games.betweenCards
import app.relay.games.underBanner
import app.relay.games.about
import app.relay.games.hemlineRules
import app.relay.games.hemlineScript
import app.relay.games.linesOf
import app.relay.games.outcome
import app.relay.games.paced
import app.relay.games.roomCardsOf
import app.relay.games.score
import app.relay.games.sidesOf
import app.relay.games.signNow
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import app.relay.ui.gameName
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.relay.calls.Seat as CallSeat
import app.relay.calls.Stage as CallStage
import app.relay.core.Room as Table

/** A cloth as the service keeps it, small enough for a test: lines go in, and out comes what the service would send. */
internal class Quilt(val seats: Int, val gold: List<Int> = emptyList(), val me: Int = 0, val n: Int = if (seats == 2) 5 else 6) {
    val edges = IntArray(linesOf(n)) { -1 }
    val boxes = IntArray(n * n) { -1 }
    val out = BooleanArray(seats)
    val run = ArrayList<Int>()
    var turn = 0
    var last = -1
    var rev = 1L
    var events = emptyList<GameEvent>()
    val over get() = edges.none { it < 0 } || out.count { !it } < 2
    private fun ev(type: String, seat: Int, data: String) = GameEvent(type, seat, Json.parseToJsonElement(data))
    private fun shut(b: Int) = sidesOf(n, b).count { edges[it] >= 0 }
    private fun beside(line: Int) = boxes.indices.filter { line in sidesOf(n, it) }
    fun points(seat: Int) = boxes.indices.sumOf { if (boxes[it] != seat) 0 else if (it in gold) 3 else 1 }

    fun sew(line: Int): Quilt {
        require(edges[line] < 0 && !over) { "line $line is not open" }
        val seat = turn
        if (last < 0 || edges[last] != seat) run.clear()
        val told = arrayListOf(ev("line", seat, """{"edge":$line}"""))
        edges[line] = seat; last = line; rev++
        val closed = beside(line).filter { shut(it) == 4 }
        for (b in closed) { boxes[b] = seat; run += b; told += ev("close", seat, """{"box":$b,"points":${if (b in gold) 3 else 1},"run":${run.size}}""") }
        if (closed.isEmpty()) { run.clear(); pass() }
        if (over) told += ev("gameOver", -1, """{"ranks":[],"scores":[]}""")
        events = told
        return this
    }
    private fun pass() { do turn = (turn + 1) % seats while (out[turn]) }
    fun leave(seat: Int): Quilt {
        out[seat] = true; rev++; run.clear()
        if (!over && turn == seat) pass()
        events = listOf(ev("forfeit", seat, "{}")) + if (over) listOf(ev("gameOver", -1, """{"ranks":[],"scores":[]}""")) else emptyList()
        return this
    }
    fun safe() = edges.indices.filter { e -> edges[e] < 0 && beside(e).all { shut(it) < 2 } }
    fun ready() = edges.indices.filter { e -> edges[e] < 0 && beside(e).any { shut(it) == 3 } }
    /** Plays by itself in one fixed way: closes what can be closed, then something safe, then what is left. Stops when [until] says so. */
    fun play(salt: Int = 7, until: Quilt.() -> Boolean): Quilt {
        var k = salt
        while (!over && !until()) { k = k * 31 + 11 and 0xffff; val from = ready().ifEmpty { safe() }.ifEmpty { edges.indices.filter { edges[it] < 0 } }; sew(from[k % from.size]) }
        return this
    }

    fun table(id: String = "h", quiet: Boolean = false, done: Boolean = over, bots: Boolean = true, away: Set<Int> = emptySet()): Table {
        val points = (0 until seats).map { points(it) }
        val best = (0 until seats).filter { !out[it] }.maxOfOrNull { points[it] } ?: 0
        val won = (0 until seats).filter { !out[it] && points[it] == best }.let { if (it.size == seats) emptyList() else it }
        val ranks = (0 until seats).sortedByDescending { if (out[it]) -1 else points[it] }
        val places = (0 until seats).map { s -> 1 + (0 until seats).count { points[it] > points[s] } }
        val legal = if (over || turn != me) "" else edges.indices.filter { edges[it] < 0 }.joinToString(",") { e ->
            """{"type":"line","edge":$e,"closes":${beside(e).count { shut(it) == 3 }},"risk":${beside(e).any { shut(it) == 2 }}}"""
        }
        val game = """{"kind":"boxes","turn":${if (over) -1 else turn},"phase":"${if (over) "over" else "play"}","seat":$me,"twist":${gold.isNotEmpty()},"size":$n,
            "edges":[${edges.joinToString(",")}],"boxes":[${boxes.joinToString(",")}],"gold":[${gold.joinToString(",")}],"last":$last,"run":[${run.joinToString(",")}],"left":${edges.count { it < 0 }},
            "players":[${(0 until seats).joinToString(",") { """{"seat":$it,"out":${out[it]},"boxes":${boxes.count { b -> b == it }},"points":${points[it]}}""" }}],"legal":[$legal]
            ${if (over) ""","result":{"winner":${won.firstOrNull() ?: -1},"winners":[${won.joinToString(",")}],"ranks":[${ranks.joinToString(",")}],"scores":[${points.joinToString(",")}],"places":[${places.joinToString(",")}]}""" else ""}}"""
        return Table(id, "boxes", "", 0, if (done) "done" else "playing", rev, List(seats) { Seat("a$it", bot = bots && it > 0, online = it !in away, left = out[it]) }, me, 2, 4, 0,
            game = Json.parseToJsonElement(game).jsonObject, events = if (quiet) emptyList() else events, twist = gold.isNotEmpty(),
            duels = if (done && seats == 2) listOf(Duel("a1", "boxes", 4, 3, 0, "wlwwlwl")) else null)
    }
}

/** The moments of a game that its pictures and tests are made from. */
internal object HemScenes {
    /** A few lines in the middle of a cloth for two; it is my turn unless [theirs]. */
    fun early(gold: Boolean = true, theirs: Boolean = false) = Quilt(2, if (gold) listOf(6, 13, 22) else emptyList()).play { edges.count { it >= 0 } >= 14 && (turn == 0) != theirs }
    /** Late: every safe line is sewn, both have closed something, and I am in a row. */
    fun row(least: Int = 4, seat: Int = 0): Quilt = (1..900).firstNotNullOf { salt ->
        Quilt(2, listOf(6, 13, 22)).play(salt) { turn == seat && run.size == least && events.size == 2 && ready().isNotEmpty() }.takeIf { !it.over }
    }
    fun four(theirs: Boolean = false) = Quilt(4, listOf(7, 16, 29)).play(5) { boxes.count { it >= 0 } >= 17 && (0..3).all { s -> s in boxes } && (turn == 0) != theirs && ready().isEmpty() }
    fun end(seats: Int, won: Boolean, gold: Boolean = true): Quilt = (1..400).firstNotNullOf { salt ->
        Quilt(seats, if (gold) (if (seats == 2) listOf(6, 13, 22) else listOf(7, 16, 29)) else emptyList()).play(salt) { false }.takeIf { q ->
            val best = (0 until seats).maxOf { q.points(it) }
            (0 until seats).count { q.points(it) == best } == 1 && (q.points(0) == best) == won && (won || q.points(0) > 4)
        }
    }
    /** Three people with the same number of points each: a draw. */
    fun even(): Quilt = Quilt(3).also { q ->
        for (b in q.boxes.indices) q.boxes[b] = b / 2 % 3
        for (e in q.edges.indices) q.edges[e] = e % 3
        q.last = 5; q.rev = 90
        q.events = listOf(GameEvent("line", 2, Json.parseToJsonElement("""{"edge":5}""")), GameEvent("gameOver", -1, Json.parseToJsonElement("{}")))
    }
    /** One line is left between two patches, and it is mine. */
    fun double(): Quilt = Quilt(2, listOf(6, 12, 22)).also { q ->
        val both = sidesOf(5, 12).toSet() + sidesOf(5, 13).toSet()
        val between = sidesOf(5, 12).first { it in sidesOf(5, 13).toSet() }
        for ((k, e) in (both - between).withIndex()) q.edges[e] = k % 2
        for (e in listOf(0, 1, 7, 26, 33, 40, 48, 55)) if (q.edges[e] < 0 && e !in both) q.edges[e] = e % 2
        q.last = 48; q.rev = 20
    }.sewLast()
    private fun Quilt.sewLast(): Quilt { turn = 0; events = emptyList(); return this }
    val between = sidesOf(5, 12).first { it in sidesOf(5, 13).toSet() }
}

/**
 * Hemline on screen, drawn from tables as the service would send them. The pictures are in build/shots/hemline. What is touched is touched
 * with a finger on the cloth, and what the board sends is compared with what the service takes.
 */
@RunWith(RobolectricTestRunner::class)
class HemlineTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Computer 4")
    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var still by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var hints by mutableStateOf(false)
    private var clock by mutableStateOf<ClockNow?>(null)
    private var signs by mutableStateOf<Map<Int, Sign>>(emptyMap())
    private var here by mutableStateOf<List<Int>?>(null)
    private var inCall by mutableStateOf(false)
    private val sent = ArrayList<String>()
    private val told = ArrayList<Pair<String, Int>>()

    private val film: @Composable (Any?, Boolean, Modifier) -> Unit = { who, _, m ->
        val one = who == "a1"
        Canvas(m) {
            val w = size.width; val h = size.height; val r = minOf(w, h) * 0.22f
            drawRect(Brush.verticalGradient(if (one) listOf(Color(0xFF3E5C6E), Color(0xFF243641)) else listOf(Color(0xFF8C6A4F), Color(0xFF4E3A2C))))
            drawOval(if (one) Color(0xFF2E4A8C) else Color(0xFF7A3B2E), Offset(w / 2 - r * 2.1f, h * 0.46f + r * 1.05f), Size(r * 4.2f, r * 3f))
            drawCircle(if (one) Color(0xFFE0B38F) else Color(0xFFC08A62), r, Offset(w / 2, h * 0.46f))
        }
    }

    @Composable
    private fun Stage() {
        val t = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            val grown = remember { mutableStateOf<String?>(null) }
            val call = remember {
                Call("c", "chat", false, true, "a0", "Contact", null, 0, true).apply {
                    stage = CallStage.ON; camera = true
                    seats += CallSeat("a1", "Contact", null).apply { device = 1; place = Place.ON; camera = true; picture = "a1"; level = 0.5f }
                }
            }
            val ui = if (inCall) CallRoomUi(setOf("a0", "a1"), grown, { cards, wide, m -> CallRoom(call, Me("a0", "Local User", null) { "a0" }, cards, wide, grown, RoomActs(), m) }) { true } else null
            val cards = remember(t.id) { mutableStateOf<List<SeatChip>>(emptyList()) }
            CompositionLocalProvider(LocalHaptics provides false, LocalTurnClock provides clock, LocalSigns provides signs, LocalHere provides here, LocalTell provides { w, v -> told += w to v }, LocalCallRoom provides ui, LocalFilm provides film, LocalRoomCards provides cards) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(gameName("boxes"), {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        TableWithRoom(ui, roomCardsOf(t, names, cards.value, false), "boxes", false) {
                            Hemline(t, names, busy, { sent += it.toString() }, {
                                if (t.status == "done") Column(Modifier.fillMaxWidth().testTag("result"), Arrangement.spacedBy(8.dp)) {
                                    t.duels?.firstOrNull()?.let { val low = LocalLow.current; EndScore(t, "Contact", it.score(), note = if (low) "You: 16 points \u00b7 Contact: 9 points" else ""); if (!low) Spacer(Modifier.height(34.dp)) } // the page has a line with the points there
                                    Button("Play again") {}
                                }
                            }, hints)
                        }
                    }
                }
            }
        }
    }

    private fun moves() = Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
    private fun begin(moving: Boolean = false) {
        moves(); still = !moving
        rule.mainClock.autoAdvance = false
        rule.setContent { Stage() }
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    /** Puts a table on the screen as one that has been there: the act has played and everything rests. */
    private fun sit(t: Table) { shown = null; pass(50); shown = t; repeat(8) { pass(500) }; sent.clear(); told.clear() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/hemline/$name.png")

    private fun words(): List<String> = rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false)
        .flatMap { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }.map { it.replace('\u00A0', ' ') }
    private fun says(part: String) = assertTrue("\"$part\" is not among ${words()}", words().any { part in it })
    private fun quiet(part: String) = assertFalse("\"$part\" is said: ${words()}", words().any { part in it })
    private fun offers(): Map<String, CustomAccessibilityAction> = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions), useUnmergedTree = true).fetchSemanticsNodes(false)
        .flatMap { n -> val at = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull().orEmpty(); if (!at.startsWith("Row ")) emptyList() else n.config[SemanticsActions.CustomActions].map { at.substringBefore(":") + " / " + it.label to it } }.toMap()

    /** How the one text with these [words] in it stands on the screen. */
    private fun laid(words: String): TextLayoutResult {
        val seen = ArrayList<TextLayoutResult>()
        rule.onNode(hasText(words, substring = true), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(seen)
        return seen.single()
    }

    private fun board(): Rect = rule.onNodeWithTag("board", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun geo(n: Int) = HemGeo(board().width, n)
    private fun hand(act: TouchInjectionScope.() -> Unit) { rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput(act); rule.waitForIdle() }
    private fun middle(g: HemGeo, line: Int): Offset = g.ends(line).let { (a, b) -> (g.pin(a) + g.pin(b)) / 2f }
    private fun touch(at: Offset) { hand { down(at) }; pass(32); hand { up() }; pass(32) }
    private fun line(e: Int) = """{"type":"line","edge":$e}"""

    // ---- the cloth as numbers

    @Test fun theLinesOfAPatchAreNumberedAsTheServiceDoes() {
        assertEquals(listOf(0, 31, 5, 30), sidesOf(5, 0).toList())
        assertEquals(listOf(24, 59, 29, 58), sidesOf(5, 24).toList())
        for (n in listOf(5, 6)) {
            val count = IntArray(linesOf(n))
            for (b in 0 until n * n) for ((side, e) in sidesOf(n, b).withIndex()) { count[e]++; val (at, which) = besideOf(n, e); assertEquals("line $e belongs to the patch it is called by", e, sidesOf(n, at)[which]); assertTrue(side in 0..3) }
            assertEquals("each line lies beside one patch or two", setOf(1, 2), count.toSet())
            assertEquals("those at the border beside one", 4 * n, count.count { it == 1 })
        }
    }

    @Test fun twoPinsKnowTheLineBetweenThem() {
        for (n in listOf(5, 6)) {
            val g = HemGeo(1000f, n)
            for (e in 0 until linesOf(n)) { val (a, b) = g.ends(e); assertEquals(e, g.between(a, b)); assertEquals(e, g.between(b, a)); assertEquals("they stand beside each other", g.p, (g.pin(a) - g.pin(b)).getDistance(), 0.01f) }
            assertEquals("not across a corner", -1, g.between(0, n + 2))
            assertEquals("not round the edge of the cloth", -1, g.between(n, n + 1))
            assertEquals("not two pins on", -1, g.between(0, 2))
            assertEquals("not from nowhere", -1, g.between(-1, 0))
        }
    }

    @Test fun aFingerNextToALineMeansThatLine() {
        val g = HemGeo(1000f, 6)
        for (e in 0 until linesOf(6)) {
            val m = middle(g, e)
            assertEquals(e, g.nearest(m) { true })
            val across = if (e < 42) Offset(0f, 0.3f * g.p) else Offset(0.3f * g.p, 0f)
            assertEquals("a third of the way into the patch still means line $e", e, g.nearest(m + across) { true })
            assertEquals(e, g.nearest(m - across) { true })
            assertEquals("where a line is sewn, no other is near enough to be meant instead", -1, g.nearest(m) { it != e })
        }
        assertEquals("right on a pin nobody can say which", -1, g.nearest(g.pin(8)) { true })
        assertEquals("the middle of a patch means none", -1, g.nearest(g.corner(0) + Offset(g.p / 2, g.p / 2)) { true })
        assertEquals("far outside means none", -1, g.nearest(Offset(-200f, -200f)) { true })
    }

    @Test fun drawingReachesOnlyThePinBeside() {
        val g = HemGeo(1000f, 5)
        val at = g.pin(7)
        assertEquals(8, g.next(7, at + Offset(g.p, 0f)))
        assertEquals(6, g.next(7, at - Offset(g.p, 0f)))
        assertEquals(13, g.next(7, at + Offset(0f, g.p)))
        assertEquals(1, g.next(7, at - Offset(0f, g.p)))
        assertEquals("not there yet", -1, g.next(7, at + Offset(0.4f * g.p, 0f)))
        assertEquals("across", -1, g.next(7, at + Offset(g.p, g.p)))
        assertEquals("two pins on", -1, g.next(7, at + Offset(2 * g.p, 0f)))
        assertEquals("out of the cloth to the left", -1, g.next(0, g.pin(0) - Offset(g.p, 0f)))
        assertEquals("out of the cloth at the top", -1, g.next(0, g.pin(0) - Offset(0f, g.p)))
    }

    // ---- the time an act takes

    @Test fun anActIsShortAndARowGrowsQuicker() {
        fun long(q: Quilt) = hemlineScript(q.table()).length
        val one = HemScenes.early(theirs = false)
        assertTrue("another's line can be seen", paced(one.table(), null).script.length >= OTHERS)
        assertTrue("and does not hold anybody up: ${long(one)}", long(one) <= 1000)
        val lengths = (1..6).map { k -> long(HemScenes.row(k, 1)) }
        assertTrue("a row goes faster and faster: $lengths", lengths.drop(1).zipWithNext().all { (a, b) -> b < a } && lengths.all { it < 1400 })
        assertTrue("my own line is only pulled tight: ${long(HemScenes.early(theirs = true))}", long(HemScenes.early(theirs = true)) <= 420)
        val double = HemScenes.double().sew(HemScenes.between)
        assertEquals("one line closes two", 2, double.events.count { it.type == "close" })
        assertTrue("two patches at once: ${long(double)}", long(double) < 1300)
        assertTrue("the finale is not endless: ${long(HemScenes.end(2, true))}", long(HemScenes.end(2, true)) < SHOWN_MAX + 1600)
        assertTrue(HANDOVER > 0)
    }

    @Test fun everySoundFallsIntoItsAct() {
        val all = listOf(Quilt(2), Quilt(4), HemScenes.early(), HemScenes.early(theirs = true), HemScenes.row(6), HemScenes.row(6, 1), HemScenes.double().sew(HemScenes.between), HemScenes.end(2, true), HemScenes.end(4, false), HemScenes.even())
        for (q in all) {
            val s = hemlineScript(q.table())
            assertTrue("something is heard: ${q.events.map { it.type }}", s.beats.isNotEmpty())
            for (b in s.beats) {
                assertTrue("a sound at ${b.at} of ${s.length}", b.at in 0..s.length)
                assertTrue("Android plays from half to double speed: ${b.rate}", b.rate in 0.5f..2f)
            }
        }
        assertTrue("nothing to play: nothing moves", hemlineScript(HemScenes.early().table(quiet = true)).length == 0L)
    }

    @Test fun eventsThisAppDoesNotKnowAreLeftOut() {
        val t = HemScenes.early().table()
        fun with(vararg e: GameEvent) = hemlineScript(t.copy(events = e.toList()))
        fun ev(type: String, seat: Int, data: String) = GameEvent(type, seat, Json.parseToJsonElement(data))
        assertEquals(0L, with(ev("embroider", 1, """{"edge":3}""")).length)
        assertEquals("a line that is not on the cloth", 0L, with(ev("line", 1, """{"edge":900}""")).length)
        assertEquals("a line without a number", 0L, with(ev("line", 1, "{}")).length)
        begin(); shown = t.copy(events = listOf(ev("line", 1, """{"edge":900}"""), ev("close", 1, """{"box":900,"run":3}"""), ev("close", 1, "{}"), ev("close", 1, """{"box":2}"""))); still = false
        repeat(10) { pass(200) }
        says("Row 1, patch 1")
    }

    // ---- pictures

    private fun every(prefix: String, set: List<Pair<String, Table>>, themes: List<Boolean> = listOf(false, true)) {
        begin()
        for ((name, t) in set) for (d in themes) {
            dark = d; hints = name.startsWith("hints"); sit(t)
            shot("$prefix-$name${if (d) "-dark" else ""}")
            val root = rule.onNodeWithTag("stage", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            for (tag in listOf("board", "controls")) {
                val b = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertTrue("$prefix $name: $tag $b inside $root", b.left >= root.left - 1 && b.right <= root.right + 1 && b.bottom <= root.bottom + 1 && b.height > 20)
            }
        }
        dark = false; hints = false
    }
    private fun scenes(): List<Pair<String, Table>> = listOf(
        "start" to Quilt(2, listOf(6, 13, 22)).table(),
        "plain" to HemScenes.early(gold = false).table(),
        "mine" to HemScenes.early().table(),
        "theirs" to HemScenes.early(theirs = true).table(),
        "hints" to HemScenes.early().table(),
        "row" to HemScenes.row(4).table(),
        "four" to HemScenes.four().table(),
        "four-left" to HemScenes.four().leave(2).table(),
        "won" to HemScenes.end(2, true).table(),
        "lost" to HemScenes.end(2, false).table(),
        "draw" to HemScenes.even().table(),
        "four-won" to HemScenes.end(4, true).table(),
        "quilt" to HemScenes.end(2, true).table(done = false),
        "four-quilt" to HemScenes.end(4, true).table(done = false),
    )
    private fun few() = scenes().filter { it.first in setOf("mine", "row", "four", "won") }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() = every("phone", scenes())
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun smallestPhone() = every("small", scenes().filter { it.first in setOf("mine", "row", "four", "four-left", "won", "four-won") })
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun lyingDown() = every("land", few())
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = every("tablet", few())
    /** In the end the quilt is seen whole: no card lies on it, and it stays on the screen. */
    private fun quiltIsFree(prefix: String) {
        fun at(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        begin()
        sit(HemScenes.early().table()); assertEquals("while it is played the cloth is as large as the board", board(), at("cloth"))
        for (won in listOf(true, false)) {
            sit(HemScenes.end(2, won).table())
            if (won) shot("$prefix-free")
            val cloth = at("cloth"); val stage = at("stage")
            val banner = rule.onNodeWithText(if (won) "You won" else "Contact won", substring = true).fetchSemanticsNode().boundsInRoot
            assertFalse("the quilt $cloth lies under the banner $banner", cloth.overlaps(banner))
            assertFalse("the quilt $cloth lies under the result ${at("result")}", cloth.overlaps(at("result")))
            assertTrue("the quilt $cloth is inside $stage", cloth.left >= stage.left && cloth.right <= stage.right && cloth.bottom <= stage.bottom)
            assertTrue("it is still a quilt to look at: $cloth on ${board()}", cloth.height > board().height * 0.5f)
        }
    }
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun lyingDownTheQuiltIsFree() = quiltIsFree("land")
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun onATabletTheQuiltIsFree() = quiltIsFree("tablet")
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun uprightTheQuiltIsFree() = quiltIsFree("phone")
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun onANarrowPhoneTheQuiltIsFree() = quiltIsFree("narrow")

    /** The two cards of the end left only a strip of the quilt on the smallest phone; on a low stage they take their small form. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun onTheSmallestPhoneTheQuiltIsFree() { quiltIsFree("small"); assertEquals("the points stand in the card", 1, rule.onAllNodes(hasContentDescription("Contact: 9 points", substring = true)).fetchSemanticsNodes().size) }
    @Config(qualifiers = "w360dp-h580dp-xhdpi")
    @Test fun onALowPhoneWithBarsTheQuiltIsFree() = quiltIsFree("low")

    @Test fun theQuiltMovesOnlyWhenItMust() {
        assertEquals("free already", null, betweenCards(300.dp, 200.dp, 156.dp, 520.dp))
        assertEquals("no place worth it", null, betweenCards(300.dp, 100.dp, 156.dp, 260.dp))
        assertEquals("it only moves", Clear(1f, 0.dp, 56.dp), betweenCards(300.dp, 100.dp, 156.dp, 520.dp))
        assertEquals("it gets smaller between two cards", Clear(0.5f, 0.dp, (-19).dp), betweenCards(300.dp, 100.dp, 156.dp, 306.dp))
        assertEquals("beside the keys it stands on its foot", (720.dp - 572.dp) / 2, underBanner(1280.dp, 736.dp, 720.dp, 8.dp, 434.dp, 1f)?.y)
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun whoWinsBecauseTheOthersLeftIsToldSo() {
        begin()
        sit(HemScenes.early().leave(1).table()); shot("phone-left-won")
        says("You won"); says("Contact left. The cloth is yours."); quiet("sewn into one quilt"); quiet("The quilt is finished")
        sit(HemScenes.four().leave(1).leave(2).leave(3).table()); says("The others left. The cloth is yours.")
        sit(HemScenes.early().leave(0).table()); says("Well played."); quiet("The quilt is finished")
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = every("large", few(), listOf(false))
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun insideACall() { inCall = true; every("call", listOf("mine" to HemScenes.early().table(bots = false), "row" to HemScenes.row(4).table(bots = false), "four" to HemScenes.four().table(bots = false), "won" to HemScenes.end(2, true).table(bots = false))) }
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun insideACallOnASmallPhone() { inCall = true; every("call-small", listOf("mine" to HemScenes.early().table(bots = false), "four" to HemScenes.four().table(bots = false)), listOf(false)) }

    /** The movement at chosen moments on a stopped clock: opening, a line of mine and of another, a patch, a row, the quilt. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        begin(moving = true)
        shown = HemScenes.early().table(); repeat(3) { pass(500) } // the first frames only load fonts
        fun at(name: String, t: Table, vararg ms: Long, night: Boolean = false) {
            shown = null; pass(100); dark = night; shown = t
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            var now = 0L
            ms.forEachIndexed { i, m -> pass(m - now); now = m; shot("moment-$name-${i + 1}") }
        }
        val gold = listOf(6, 13, 22)
        at("open", Quilt(2, gold).table(), 300, 800, 1250, 1500, 1800)
        at("open-night", Quilt(4, listOf(7, 16, 29)).table(), 800, 1350, 1700, night = true)
        at("theirs", HemScenes.early().table(), 90, 260, 420, 560, 640, 760, 1000)
        at("mine", HemScenes.early(theirs = true).table(), 60, 130, 220)
        at("close", HemScenes.row(1).table(), 230, 300, 380, 470, 600)
        at("close-theirs", HemScenes.row(1, 1).table(), 500, 720, 860, 980, 1150, night = true)
        at("double", HemScenes.double().sew(HemScenes.between).table(), 260, 400, 560, 700)
        at("row", HemScenes.row(6).table(), 180, 300, 420, 560)
        val end = HemScenes.end(2, true).table(); val from = paced(end, null).script.length
        at("quilt", end, from - 1900, from - 1600, from - 1300, from - 950, from - 600, from - 200, from + 500, from + 2100)
        at("quilt-night", end, from - 1300, from - 600, night = true)
    }

    /** The turn clock, and another's hand over the cloth. Neither moves the stage. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun clockAndHands() {
        begin(moving = true)
        fun bounds() = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        for (mine in listOf(true, false)) {
            clock = null; sit(HemScenes.early(theirs = !mine).table())
            val before = bounds()
            clock = ClockNow(30_000, 30_000, mine, "Contact"); rule.mainClock.advanceTimeByFrame()
            var now = 0L
            for ((moment, at) in listOf("third" to 22_000L, "rush" to 27_700L, "up" to 30_250L)) { pass(at - now); now = at; shot("clock-${if (mine) "mine" else "theirs"}-$moment") }
            assertEquals("the clock moves nothing", before, bounds())
            assertEquals("the words stay below the clock's thread", 1, laid(if (mine) "Contact sewed the" else "is looking for a line").lineCount)
        }
        clock = null
        val q = HemScenes.early(theirs = true)
        sit(q.table()); here = listOf(0, 1)
        val before = bounds()
        val open = q.edges.indices.filter { q.edges[it] < 0 }
        signs = mapOf(1 to Sign("needle", open[3], signNow())); pass(80); shot("hand-1"); pass(300); shot("hand-2")
        signs = mapOf(1 to Sign("needle", open[9], signNow())); pass(250); shot("hand-3")
        for (odd in listOf(-1, 83, 999, q.edges.indices.first { q.edges[it] >= 0 })) { signs = mapOf(1 to Sign("needle", odd, signNow())); pass(100) } // nothing there to hold a needle over
        shot("hand-gone")
        signs = emptyMap(); here = listOf(0); pass(200); shot("hand-away")
        assertEquals("a hand moves nothing", before, bounds())
        here = null
    }

    // ---- the hand

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun everyLineCanBeTouched() {
        begin()
        for (seats in listOf(2, 4)) {
            val q = Quilt(seats)
            sit(q.table()); val g = geo(q.n)
            for (e in q.edges.indices) { sent.clear(); touch(middle(g, e)); assertEquals("a touch in the middle of line $e", listOf(line(e)), sent.toList()); pass(400) }
        }
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun everyLineCanBeTouchedOnTheSmallestPhone() {
        begin()
        val q = Quilt(4); sit(q.table()); val g = geo(6)
        assertTrue("two pins stand ${g.p / rule.density.density} dp apart", g.p / rule.density.density > 32f)
        for (e in q.edges.indices) { sent.clear(); touch(middle(g, e) + if (e < 42) Offset(0f, 0.25f * g.p) else Offset(0.25f * g.p, 0f)); assertEquals("a touch beside line $e", listOf(line(e)), sent.toList()); pass(400) }
    }

    @Test fun aLineIsDrawnFromPinToPin() {
        begin()
        val q = HemScenes.early(); sit(q.table()); val g = geo(5)
        val e = q.edges.indices.first { it >= 30 && q.edges[it] < 0 }
        val (a, b) = g.ends(e)
        fun draw(from: Int, to: Offset, shoot: String? = null) {
            sent.clear()
            hand { down(g.pin(from)) }; pass(16)
            for (k in 1..5) { hand { moveTo(g.pin(from) + (to - g.pin(from)) * (k / 5f)) }; pass(16); if (k == 2 && shoot != null) shot("draw-$shoot-1") }
            if (shoot != null) shot("draw-$shoot-2")
            hand { up() }; pass(32)
        }
        draw(a, g.pin(b), "down"); assertEquals(listOf(line(e)), sent.toList()); shot("draw-sent"); pass(400)
        draw(b, g.pin(a)); assertEquals("the other way round too", listOf(line(e)), sent.toList()); pass(400)
        draw(a, g.pin(a) + (g.pin(b) - g.pin(a)) * 0.4f); assertEquals("let go before the next pin", emptyList<String>(), sent.toList())
        draw(a, g.pin(a) + Offset(g.p, g.p)); assertEquals("across a patch there is no line", emptyList<String>(), sent.toList())
        val sewn = q.edges.indices.first { q.edges[it] >= 0 }
        draw(g.ends(sewn).first, g.pin(g.ends(sewn).second)); assertEquals("along a line that is sewn", emptyList<String>(), sent.toList())
        says("Your turn.") // and nothing has happened
    }

    @Test fun aFingerThatSlidesOnMeansWhereItLetsGo() {
        begin()
        sit(Quilt(2).table()); val g = geo(5)
        hand { down(middle(g, 0)) }; pass(16)
        hand { moveTo(middle(g, 1)) }; pass(16)
        assertEquals("nothing is sewn while the finger is down", emptyList<String>(), sent.toList())
        hand { moveTo(middle(g, 7)) }; pass(16); hand { up() }; pass(32)
        assertEquals(listOf(line(7)), sent.toList())
        pass(400); sent.clear()
        hand { down(middle(g, 3)) }; pass(16); hand { moveTo(Offset(g.side / 2, -300f)) }; pass(16); hand { up() }; pass(32)
        assertEquals("slid off the cloth: taken back", emptyList<String>(), sent.toList())
        hand { down(middle(g, 3)) }; pass(16); hand { cancel() }; pass(32)
        assertEquals("the phone takes the finger away", emptyList<String>(), sent.toList())
        hand { down(1, middle(g, 2)); down(2, middle(g, 20)) }; pass(16); hand { up(2) }; pass(16); hand { up(1) }; pass(32)
        assertEquals("a second finger is not a second line", listOf(line(2)), sent.toList())
    }

    @Test fun touchesThatMeanNothingSendNothing() {
        begin()
        val q = HemScenes.early(); sit(q.table()); val g = geo(5)
        touch(g.pin(14)); assertTrue(sent.isEmpty()); says("Touch between two pins, or draw from one pin to the next.")
        sit(HemScenes.early(theirs = true).table()); for (e in 0 until 60 step 7) touch(middle(g, e))
        assertTrue("it is not my turn: $sent", sent.isEmpty()); assertTrue("and nothing is offered", offers().isEmpty())
        sit(HemScenes.end(2, true).table(done = false)); touch(middle(g, 12)); assertTrue("the quilt is finished", sent.isEmpty())
    }

    @Test fun aSewnLineSaysSo() {
        begin()
        val q = Quilt(2).also { for (e in sidesOf(5, 12) + sidesOf(5, 7) + sidesOf(5, 17)) if (it.edges[e] < 0) it.edges[e] = 1 }
        sit(q.table()); val g = geo(5)
        touch(middle(g, sidesOf(5, 12)[0]))
        assertTrue(sent.isEmpty()); says("That line is sewn already.")
    }

    @Test fun oneTouchIsOneLine() {
        begin()
        val q = Quilt(2); sit(q.table()); val g = geo(5)
        touch(middle(g, 4)); touch(middle(g, 4)); touch(middle(g, 9))
        assertEquals("the second and third touch find the first still on its way", listOf(line(4)), sent.toList())
        shot("sent")
        busy = true; pass(2000); touch(middle(g, 9))
        assertEquals("nothing while the service has not answered", 1, sent.size)
        assertTrue("nor is anything offered", offers().isEmpty())
        busy = false; pass(400); touch(middle(g, 9))
        assertEquals("refused or lost: one can sew again", listOf(line(4), line(9)), sent.toList())
    }

    @Test fun aTouchShowsThePresentAndIsNoLineByMistake() {
        begin(moving = true)
        val q = HemScenes.early(theirs = true)
        sit(q.table()); val g = geo(5)
        q.sew(q.safe().first()); shown = q.table(); pass(200) // the other one's line is being sewn before my eyes
        val free = q.safe().first()
        touch(middle(g, free)); assertTrue("the first touch only shows the table as it is", sent.isEmpty())
        pass(40); touch(middle(g, free)); assertEquals("the second is my line", listOf(line(free)), sent.toList())
    }

    @Test fun inMyOwnRowEveryTouchIsTheNextStitch() {
        begin(moving = true)
        val q = HemScenes.row(1).also { require(it.ready().isNotEmpty()) { "the row goes on" } }
        shown = q.table(); pass(120)
        val g = geo(5); val next = q.ready().first()
        touch(middle(g, next))
        assertEquals("the patch is still unfolding, and the next one is sewn already", listOf(line(next)), sent.toList())
    }

    @Test fun whereTheNeedleIsGoesToTheOthers() {
        begin()
        val q = Quilt(2); sit(q.table()); val g = geo(5)
        hand { down(middle(g, 0)) }; pass(32); hand { moveTo(middle(g, 1)) }; pass(32); hand { up() }; pass(32)
        assertEquals(listOf("needle" to 0, "needle" to 1, "needle" to -1), told.toList())
        sit(HemScenes.early(theirs = true).table())
        touch(middle(g, 0)); assertTrue("not when it is not my turn: $told", told.isEmpty())
    }

    // ---- hints

    @Test fun onlyWithHintsSomethingIsSaidAboutARisk() {
        begin()
        val q = HemScenes.early(gold = false).also { while (it.safe().size == it.edges.count { e -> e < 0 }) it.sew(it.safe().first()) }.play { turn == 0 }
        val risky = q.edges.indices.first { e -> q.edges[e] < 0 && e !in q.safe() && e !in q.ready() }
        for (on in listOf(false, true)) {
            hints = on; sit(q.table()); val g = geo(5)
            hand { down(middle(g, risky)) }; pass(32)
            if (on) says("only one side open") else quiet("only one side open")
            shot("risk-${if (on) "hints" else "plain"}")
            hand { cancel() }; pass(32)
            assertEquals("hints $on", on, words().any { "gives it away" in it })
            assertEquals("hints $on", on, offers().keys.any { "leaves a patch" in it })
        }
    }

    // ---- for those who do not see the cloth

    @Test fun aScreenReaderCanSewEverything() {
        begin()
        val q = HemScenes.early(); sit(q.table())
        says("Hemline: a cloth of 5 by 5 patches."); says("lines are open.")
        val places = words().filter { it.startsWith("Row ") }
        assertEquals("one place for every patch", 25, places.size)
        assertTrue("$places", places.any { "Gold, it counts three" in it } && places.any { "top open" in it || "top sewn" in it })
        val all = offers()
        val open = q.edges.indices.filter { q.edges[it] < 0 }
        val meant = open.flatMap { e -> (0 until 25).flatMap { b -> sidesOf(5, b).toList().withIndex().filter { it.value == e }.map { "Row ${b / 5 + 1}, patch ${b % 5 + 1} / Sew ${listOf("top", "right", "bottom", "left")[it.index]}" to e } } }
        assertEquals("every open line is offered at each patch beside it", meant.size, all.size)
        val (name, e) = meant.last()
        val act = all.entries.first { it.key.startsWith(name) }.value
        rule.runOnUiThread { assertTrue(act.action()) }; pass(32)
        assertEquals(listOf(line(e)), sent.toList())
        rule.runOnUiThread { assertFalse("the same once more is refused", act.action()) }
        // a patch that would be closed is announced as such
        val row = HemScenes.row(1); if (row.ready().isNotEmpty()) { sit(row.table()); assertTrue("${offers().keys}", offers().keys.any { "which closes a patch" in it || "which closes two patches" in it }) }
        val double = HemScenes.double(); sit(double.table()); assertTrue("${offers().keys}", offers().keys.any { "which closes two patches" in it })
    }

    @Test fun everythingThatHappensIsSaid() {
        begin()
        val q = HemScenes.early(); sit(q.table()); says("Contact sewed the "); says("Your turn.")
        sit(HemScenes.row(1).table()); says("Sew another line.")
        sit(HemScenes.row(3, 1).table()); says("Contact closed "); says(" in a row. They sew again.")
        sit(HemScenes.double().sew(HemScenes.between).table()); says("You closed 2 in a row. Sew another line.")
        val gold = Quilt(2, listOf(12)).also { g -> for (e in sidesOf(5, 12).drop(1)) g.edges[e] = 1; g.sew(sidesOf(5, 12)[0]) }
        sit(gold.table()); says("Gold: three points. Sew another line."); says("You 3 points, Contact 0 points")
        sit(HemScenes.four().leave(2).table()); says("Guest left. Their patches stay. Your turn.")
        sit(HemScenes.end(2, true).table()); says("You won"); says("sewn into one quilt.")
        sit(HemScenes.end(2, false).table()); says("Contact won"); says("Well played.")
        sit(HemScenes.even().table()); says("A draw")
        sit(Quilt(2).also { it.turn = 1 }.table()); says("Contact is looking for a line.")
        sit(Quilt(2, n = 5).also { z -> for (e in z.edges.indices) if (e != 7) z.edges[e] = e % 2; z.turn = 0 }.table()); says("1 line is open.")
    }

    /** What is told and what is seen belong together: the point counts when the patch lies there, and the words are never about me as if I were another. */
    @Test fun theWordsKeepStepWithTheCloth() {
        begin(moving = true)
        fun open(t: Table) { shown = null; pass(50); shown = t; pass(64) }
        open(HemScenes.row(1).table())
        fun mine() = words().first { it.startsWith("You, circle") } // the number itself is drawn; this is what is read aloud
        assertTrue("the point is there before the patch: ${mine()}", "0 points" in mine())
        pass(3000); assertTrue("the point never came: ${mine()}", "1 point" in mine())
        open(Quilt(2).table()); quiet("is looking for a line"); says("Touch between two pins")
        open(HemScenes.early(theirs = true).table()); says("Contact's turn"); quiet("Your turn")
        open(HemScenes.end(2, true).table()); pass(9000); says("You won")
    }

    /** With very large text one short line has room, and it is whole. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun theWordsAreShortWithLargeText() {
        begin()
        fun whole(words: String) {
            says(words); val laid = laid(words)
            assertFalse("\"$words\" is cut off", laid.isLineEllipsized(laid.lineCount - 1))
        }
        sit(HemScenes.early().table()); whole("Contact sewed a line")
        sit(HemScenes.row(1).table()); whole("Closed. Sew again.")
        sit(HemScenes.row(3).table()); whole("3 in a row")
        sit(HemScenes.row(1, 1).table()); whole("Contact closed one")
        sit(Quilt(2).table()); whole("Tap between two pins")
        sit(Quilt(2).also { it.turn = 1 }.table()); whole("Looking for a line")
    }

    /** Several people can win together; the words name them all, and nobody is called the only winner. */
    @Test fun aSharedPlaceIsNamedSo() {
        val r = Json.parseToJsonElement("""{"winner":0,"winners":[0,2],"ranks":[0,2,1],"scores":[14,8,14],"places":[1,3,1]}""").jsonObject
        assertEquals("You and Guest won", outcome("boxes", r, names))
        begin()
        val t = HemScenes.end(4, true).table()
        val two = JsonObject(t.game!!.toMutableMap().also { it["result"] = r })
        sit(t.copy(game = two)); says("You and Guest won"); shot("shared")
    }

    @Test fun theWordsOfTheGame() {
        assertEquals("Hemline", gameName("boxes"))
        assertEquals("Dots and boxes on cloth. Stitch a line, close a patch, and keep it.", about("boxes"))
        assertEquals("the gold thread is explained only where it is sewn", 1, hemlineRules(true).size - hemlineRules(false).size)
        assertTrue(hemlineRules(true).any { "gold" in it } && hemlineRules(false).none { "gold" in it })
    }

    // ---- the same end by every way

    /** With movement off the new line and its patch lie there from the first moment, not after the time the act would have taken. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun withMovementOffTheEndIsThereAtOnce() {
        begin()
        val q = HemScenes.row(1); val before = HemScenes.row(1).table(quiet = true)
        val old = before.copy(rev = q.rev - 1)
        sit(old); shown = q.table(); pass(32); shot("still-first")
        pass(3000); shot("still-last")
        assertEquals("the cloth is the same at the start of a still act and after it", boardOf("still-first"), boardOf("still-last"))
    }
    /** The colours of a board's picture, where its cloth lies. */
    private fun boardOf(name: String): Int {
        val i = BitmapFactory.decodeFile("build/shots/hemline/$name.png"); val b = board()
        val s = i.width / rule.onNodeWithTag("stage", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
        var sum = 17
        for (y in (b.top * s + b.height * s * 0.1f).toInt() until (b.bottom * s - b.height * s * 0.1f).toInt() step 3) for (x in (b.left * s + b.width * s * 0.1f).toInt() until (b.right * s - b.width * s * 0.1f).toInt() step 3) sum = sum * 31 + i.getPixel(x, y)
        return sum
    }

    /** Killed and opened again, turned, or opened much later: whoever comes later sees the same cloth as whoever watched. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun whoComesLaterSeesTheSameCloth() {
        begin(moving = true)
        for ((name, q) in listOf("row" to HemScenes.row(4), "four" to HemScenes.four(), "quilt" to HemScenes.end(2, true))) {
            sit(q.table(done = false)); shot("later-$name-watched")
            sit(q.table("other", quiet = true, done = false)); shot("later-$name-later")
            assertEquals(name, boardOf("later-$name-watched"), boardOf("later-$name-later"))
        }
    }

    /** Many answers at once, as after a tunnel: the board jumps to the newest and offers what is right for it. */
    @Test fun afterABreakThePresentIsShownAtOnce() {
        begin(moving = true)
        val q = HemScenes.early(); sit(q.table())
        q.sew(q.safe().first()); q.play { edges.count { it >= 0 } >= 26 && turn == 0 }
        shown = q.table(); pass(64)
        assertEquals("offered is what the newest table has", q.edges.count { it < 0 }, offers().keys.size - doubles(q))
        val free = q.safe().ifEmpty { q.ready() }.first(); touch(middle(geo(5), free)); assertEquals(listOf(line(free)), sent.toList())
    }
    private fun doubles(q: Quilt) = q.edges.indices.count { e -> q.edges[e] < 0 && (0 until 25).count { e in sidesOf(5, it) } == 2 }

    /** Another table under the same page: nothing of the first one's hand stays behind. */
    @Test fun anotherTableBeginsAfresh() {
        begin()
        val q = Quilt(2); sit(q.table()); val g = geo(5)
        hand { down(middle(g, 0)) }; pass(32)
        shown = Quilt(4).table("second"); pass(400)
        hand { up() }; assertTrue("the finger was on the other cloth: $sent", sent.isEmpty()); repeat(8) { pass(500) } // the opening
        touch(middle(geo(6), 40)); assertEquals(listOf(line(40)), sent.toList())
    }

    /** A touch in another's turn is no move, and it does not swallow the next one. */
    @Test fun aTouchInTheOthersTurnDoesNotSwallowTheNextOne() {
        begin()
        val q = Quilt(2).also { it.turn = 1 }; sit(q.table()); val g = geo(5)
        touch(middle(g, 12)); assertTrue("not my turn: $sent", sent.isEmpty())
        q.sew(3); shown = q.table(); repeat(8) { pass(500) }
        touch(middle(g, 12)); assertEquals("one touch, one line", listOf(line(12)), sent.toList())
    }

    /** The table can change while the finger is on the cloth: what is let go is judged by the newest one. */
    @Test fun theTurnEndsUnderTheFinger() {
        begin()
        val q = Quilt(2); sit(q.table()); val g = geo(5)
        hand { down(middle(g, 12)) }; pass(32)
        q.sew(3); shown = q.table(); pass(3000) // the time was up, the service has sewn for me
        hand { up() }; pass(100)
        assertTrue("no line in another's turn: $sent", sent.isEmpty())
    }

    /** What is not as it should be is drawn as far as it goes, and never takes the app down. */
    @Test fun aDamagedTableDoesNotCrash() {
        begin(moving = true)
        val t = HemScenes.four().table()
        fun with(vararg p: Pair<String, String>) = t.copy(id = "d${p.joinToString { it.first + it.second }.hashCode()}", game = JsonObject(t.game!!.toMutableMap().also { g -> for ((k, v) in p) g[k] = Json.parseToJsonElement(v) }))
        for (odd in listOf(
            with("edges" to "[]"), with("edges" to "[1,2,3]"), with("boxes" to "[]"), with("size" to "99"), with("size" to "0"), with("size" to "\"x\""), with("gold" to "[-4,900]"),
            with("run" to "[900,-1]"), with("players" to "[]"), with("turn" to "9"), with("turn" to "-1"), with("last" to "4000"), with("legal" to """[{"type":"line","edge":900},{"type":"line"},{"type":"fold","edge":2}]"""),
            with("edges" to "[${List(84) { 7 }.joinToString(",")}]"), with("boxes" to "[${List(36) { 9 }.joinToString(",")}]"), with("phase" to "\"over\""), with("phase" to "\"over\"", "result" to "{}"),
            t.copy(seats = null), t.copy(events = null), t.copy(you = -1),
        )) { shown = null; pass(50); shown = odd; repeat(3) { pass(700) }; touch(Offset(200f, 200f)) }
        shown = t.copy(game = null); pass(700) // nothing to draw yet
        sit(t); says("Hemline: a cloth of 6 by 6 patches.")
    }

    /** Four names and points, and a name that is very long: the seats keep their room and the board its size. */
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun nothingMovesWhileAGameIsPlayed() {
        begin(moving = true)
        var first: List<Rect>? = null
        val q = Quilt(4, listOf(7, 16, 29))
        for (k in 0..60 step 6) {
            q.play(5) { edges.count { it >= 0 } >= k }
            shown = q.table()
            for (ms in listOf(16L, 300L, 1500L)) {
                pass(ms)
                val now = listOf("board", "controls", "status", "tally").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
                if (first == null) first = now else assertEquals("after $k lines, $ms ms", first, now)
            }
        }
    }

    /** A colour never stands alone: the four cloths differ also when all colour is taken from the picture. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun theFourClothsDifferWithoutColour() {
        begin()
        val q = Quilt(4); for (b in q.boxes.indices) { q.boxes[b] = b % 4; for (e in sidesOf(6, b)) q.edges[e] = b % 4 }
        q.last = 0; q.rev = 70
        val t = q.table(quiet = true, done = false)
        for (night in listOf(false, true)) {
            dark = night; sit(t); shot("weaves${if (night) "-dark" else ""}")
            val i = BitmapFactory.decodeFile("build/shots/hemline/weaves${if (night) "-dark" else ""}.png")
            val b = board(); val g = geo(6); val s = i.width / rule.onNodeWithTag("stage", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
            // each patch as light and dark points relative to its own middle grey
            fun sign(box: Int): BooleanArray {
                val o = g.corner(box) + b.topLeft; val m = 24
                val grey = FloatArray(m * m) { k ->
                    val x = o.x + g.p * (0.2f + 0.6f * (k % m) / m); val y = o.y + g.p * (0.2f + 0.6f * (k / m) / m)
                    val c = i.getPixel((x * s).toInt(), (y * s).toInt()); 0.3f * (c shr 16 and 255) + 0.59f * (c shr 8 and 255) + 0.11f * (c and 255)
                }
                val mid = (grey.max() + grey.min()) / 2
                assertTrue("the weave of seat ${box % 4} stands out: ${grey.max() - grey.min()}", grey.max() - grey.min() > 22)
                return BooleanArray(m * m) { grey[it] > mid }
            }
            // Patches 12 to 15 lie in one row, one for each seat.
            val four = (12..15).map { sign(it) }
            for (a in 0..3) for (c in 0 until a) { val other = four[a].indices.count { four[a][it] != four[c][it] }; assertTrue("seats $a and $c differ in only $other of 576 points", other > 90) }
        }
    }
}
