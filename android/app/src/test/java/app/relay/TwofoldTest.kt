package app.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.relay.core.Duel
import app.relay.core.GameEvent
import app.relay.core.Seat
import app.relay.core.Theme
import app.relay.core.mono
import app.relay.games.CallRoomUi
import app.relay.games.ClockNow
import app.relay.games.EndScore
import app.relay.games.LocalCallRoom
import app.relay.games.LocalHere
import app.relay.games.LocalRoomCards
import app.relay.games.LocalSigns
import app.relay.games.LocalTell
import app.relay.games.LocalTurnClock
import app.relay.games.SeatChip
import app.relay.games.Sign
import app.relay.games.TableWithRoom
import app.relay.games.TrayGeo
import app.relay.games.TurnNews
import app.relay.games.Twofold
import app.relay.games.bestWords
import app.relay.games.manyOf
import app.relay.games.motifs
import app.relay.games.oneOf
import app.relay.games.outcome
import app.relay.games.paced
import app.relay.games.roomCardsOf
import app.relay.games.score
import app.relay.games.obj
import app.relay.games.twofoldScript
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.LocalHaptics
import app.relay.ui.Say
import app.relay.ui.Tap
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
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
import app.relay.core.Room as Table

/** Twofold's tables as the service sends them to one seat, for its tests: what is under a folded cloth is -1. */
internal object Trays {
    /** What lies at [i] on these trays: two of every pattern, well mixed. */
    fun under(i: Int, n: Int) = ((i * 7 + 3) % n) / 2 * 5 % 24
    /** The place of the same pattern again. */
    fun twin(i: Int, n: Int) = (0 until n).first { it != i && under(it, n) == under(i, n) }
    fun ev(type: String, seat: Int, data: String = "{}") = GameEvent(type, seat, Json.parseToJsonElement(data))
    fun turn(seat: Int, cell: Int, n: Int) = ev("turn", seat, """{"cell":$cell,"card":${under(cell, n)}}""")
    fun pair(seat: Int, cell: Int, n: Int) = ev("pair", seat, """{"cells":[${twin(cell, n)},$cell],"card":${under(cell, n)}}""")
    fun miss(seat: Int, a: Int, b: Int) = ev("miss", seat, """{"cells":[$a,$b]}""")
    fun fold(seat: Int, a: Int, b: Int) = ev("fold", seat, """{"cells":[$a,$b]}""")
    fun draught(a: Int, b: Int) = ev("draught", -1, """{"cells":[$a,$b]}""")

    /** [pairs]: one place of each pair that was found, and who has it, in the order of the finding. */
    fun table(
        rev: Long, n: Int = 20, seats: Int = 2, pairs: List<Pair<Int, Int>> = emptyList(), open: List<Int> = emptyList(), turn: Int = 0, events: List<GameEvent> = emptyList(),
        seen: Set<Int> = emptySet(), tries: List<Int> = emptyList(), misses: Int = 0, out: Set<Int> = emptySet(), you: Int = 0, twist: Boolean = true, settles: Long = 0, got: Long = 0,
        over: Boolean = false, past: String = "wldwlw", kind: String = "pairs", id: String = "tw",
    ): Table {
        val found = IntArray(n) { -1 }
        for ((c, s) in pairs) { found[c] = s; found[twin(c, n)] = s }
        val phase = if (over) "over" else listOf("one", "two", "look")[open.size]
        val cards = (0 until n).map { if (found[it] >= 0 || it in open) under(it, n) else -1 }
        val piles = (0 until seats).map { s -> pairs.filter { it.second == s }.map { under(it.first, n) } }
        val legal = if (over || you != turn || phase == "look") emptyList() else (0 until n).filter { found[it] < 0 && it !in open }
        val best = (0 until seats).filter { it !in out }.maxOfOrNull { piles[it].size } ?: 0
        val top = (0 until seats).filter { it !in out && piles[it].size == best }
        val won = if (seats > 1 && top.size == seats) emptyList() else top
        val ranks = (0 until seats).sortedByDescending { piles[it].size - (if (it in out) 100 else 0) }
        val result = if (over) ""","result":{"winner":${won.firstOrNull() ?: -1},"ranks":$ranks,"scores":${piles.map { it.size }},"places":${(0 until seats).map { s -> 1 + (0 until seats).count { piles[it].size > piles[s].size } }},"winners":$won}""" else ""
        val game = """{"kind":"$kind","turn":${if (over) -1 else turn},"phase":"$phase","seat":$you,"twist":$twist,"size":$n,"cards":$cards,"found":${found.toList()},"open":$open,"seen":${seen.sorted()},
            "misses":$misses,"players":[${(0 until seats).joinToString { s -> """{"seat":$s,"out":${s in out},"pairs":${piles[s].size},"tries":${tries.getOrElse(s) { piles[s].size }},"pile":${piles[s]}}""" }}],
            "legal":[${legal.joinToString { """{"type":"turn","cell":$it}""" }}]$result}"""
        return Table(
            id, kind, "", 0, if (over) "done" else "playing", rev, List(seats) { Seat("a$it", bot = it > 1, online = true) }, you, 1, 6, twist = twist, game = Json.parseToJsonElement(game).jsonObject, events = events,
            duels = if (over && seats == 2) listOf(Duel("a1", kind, past.count { it == 'w' }, past.count { it == 'l' }, past.count { it == 'd' }, past)) else null,
            settlesIn = settles, got = got,
        )
    }

    /** One place of each pair of a tray, shared out among [seats] in turns; [last] of them are left out. */
    fun shared(n: Int, seats: List<Int>, last: Int = 0) = (0 until n).filter { it < twin(it, n) }.dropLast(last).mapIndexed { k, c -> c to seats[k % seats.size] }
}

/** Twofold on screen: pictures in build/shots/twofold, and what a hand, a screen reader and a slow or broken connection get. */
@RunWith(RobolectricTestRunner::class)
class TwofoldTest {
    @get:Rule val rule = createComposeRule()

    private val names = listOf("You", "Contact", "Guest", "Computer 4", "Computer 5", "Computer 6")
    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var hints by mutableStateOf(false)
    private var best by mutableStateOf(0)
    private var clock by mutableStateOf<ClockNow?>(null)
    private var signs by mutableStateOf<Map<Int, Sign>>(emptyMap())
    private var inCall by mutableStateOf(false)
    private val sent = ArrayList<String>()
    private val told = ArrayList<String>()
    private var asked = 0

    @Composable
    private fun Page(still: Boolean) {
        val t = shown ?: return
        val who = if (t.you < 0) listOf("Host") + names.drop(1) else if (t.seats?.size == 1) names.take(1) else names.take(t.seats!!.size)
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            val ui = if (!inCall) null else CallRoomUi(setOf("a0", "a1"), remember { mutableStateOf(null) }, { cards, wide, m -> Faces(cards.map { it.name to it.note }, wide, m) }) { true }
            val cards = remember(t.id) { mutableStateOf<List<SeatChip>>(emptyList()) }
            CompositionLocalProvider(LocalHaptics provides false, LocalTurnClock provides clock, LocalSigns provides signs, LocalCallRoom provides ui, LocalRoomCards provides cards, LocalHere provides null, LocalTell provides { w, v -> told += "$w $v" }) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar("Twofold", {}, news = if (t.status == "playing") { name -> TurnNews(t, who, true, false, {}, {}, {}, {}, name) } else null)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        TableWithRoom(ui, roomCardsOf(t, who, cards.value, false), "pairs", false) {
                            val header: @Composable () -> Unit = {
                                if (t.status == "done") Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                                    t.duels?.firstOrNull()?.let { EndScore(t, "Contact", it.score()) }
                                    Button("Play again") {}
                                }
                            }
                            Twofold(t, who, busy, { sent += it.toString() }, header, hints, best) { asked++ }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Faces(who: List<Pair<String, String>>, wide: Boolean, m: Modifier) {
        val one: @Composable (Pair<String, String>, Modifier) -> Unit = { p, x -> Box(x.background(if (p.first == "You") Color(0xFF7A5640) else Color(0xFF3E5C6E)), Alignment.BottomStart) { Column { Say(p.first, Type.labelSmall, color = Color.White); Say(p.second, Type.meta, color = Color.White) }; Box(Modifier.align(Alignment.Center).clip(CircleShape)) } }
        if (wide) Column(m, Arrangement.spacedBy(6.dp)) { who.take(2).forEach { one(it, Modifier.weight(1f).fillMaxWidth()) } }
        else androidx.compose.foundation.layout.Row(m, Arrangement.spacedBy(6.dp)) { who.take(2).forEach { one(it, Modifier.weight(1f).fillMaxSize()) } }
    }

    // ---- the tables that are shown

    private val some = listOf(0 to 0, 1 to 1, 5 to 0) // three pairs are found
    private fun rest(n: Int) = (0 until n).filter { c -> some.none { it.first == c || Trays.twin(it.first, n) == c } }
    private fun scenes(): List<Pair<String, Table>> {
        val r = rest(20)
        val a = r[0]; val b = r.first { it != a && it != Trays.twin(a, 20) }
        val n6 = 24
        val r6 = rest(n6); val a6 = r6[0]
        return listOf(
            "start" to Trays.table(1),
            "mine-one" to Trays.table(2, open = listOf(a), pairs = some, events = listOf(Trays.turn(0, a, 20)), seen = setOf(a, 2), tries = listOf(5, 4)),
            "look" to Trays.table(3, open = listOf(a, b), pairs = some, events = listOf(Trays.turn(0, b, 20), Trays.miss(0, a, b)), tries = listOf(6, 4), misses = 2, settles = 1900, got = mono()),
            "theirs" to Trays.table(4, open = listOf(b), pairs = some, turn = 1, events = listOf(Trays.turn(1, b, 20)), tries = listOf(6, 5)),
            "found" to Trays.table(5, pairs = some + (a to 0), events = listOf(Trays.turn(0, a, 20), Trays.pair(0, a, 20)), tries = listOf(7, 5)),
            "draught" to Trays.table(6, pairs = some, events = listOf(Trays.fold(1, a, b), Trays.draught(r[3], r[8])), tries = listOf(7, 6)),
            "won" to Trays.table(7, pairs = Trays.shared(20, listOf(0, 0, 1)), events = listOf(Trays.turn(0, 19, 20), Trays.pair(0, 19, 20), Trays.ev("gameOver", -1)), tries = listOf(12, 9), over = true),
            "lost" to Trays.table(8, pairs = Trays.shared(20, listOf(1, 1, 0)), events = listOf(Trays.turn(1, 19, 20), Trays.pair(1, 19, 20), Trays.ev("gameOver", -1)), tries = listOf(12, 9), over = true, past = "wldwll"),
            "draw" to Trays.table(9, pairs = Trays.shared(20, listOf(1, 0)), events = listOf(Trays.turn(0, 19, 20), Trays.pair(0, 19, 20), Trays.ev("gameOver", -1)), tries = listOf(12, 9), over = true, past = "wldwld"),
            "alone" to Trays.table(10, seats = 1, pairs = some.map { it.first to 0 }, open = listOf(a), events = listOf(Trays.turn(0, a, 20)), tries = listOf(8)),
            "alone-done" to Trays.table(11, seats = 1, pairs = Trays.shared(20, listOf(0)), events = listOf(Trays.turn(0, 19, 20), Trays.pair(0, 19, 20), Trays.ev("gameOver", -1)), tries = listOf(16), over = true),
            "six" to Trays.table(12, n = n6, seats = 6, pairs = some + (r6[4] to 4) + (r6[1] to 0), turn = 3, open = listOf(a6), events = listOf(Trays.turn(3, a6, n6)), tries = listOf(4, 3, 3, 3, 3, 2)),
            "four" to Trays.table(13, n = n6, seats = 4, pairs = some, open = listOf(a6), events = listOf(Trays.turn(0, a6, n6)), tries = listOf(4, 3, 3, 3)),
        )
    }

    private fun show(t: Table, night: Boolean = false) { shown = null; rule.waitForIdle(); dark = night; shown = t; rule.waitForIdle() }

    /** Many pictures, looked at one beside the other: half the size is enough. */
    private val smaller = com.github.takahirom.roborazzi.RoborazziOptions(recordOptions = com.github.takahirom.roborazzi.RoborazziOptions.RecordOptions(resizeScale = 0.6))

    private fun shoot(name: String, which: Set<String>? = null, themes: List<Boolean> = listOf(false, true)) {
        best = 14
        rule.setContent { Page(true) }
        for ((state, t) in scenes()) if (which == null || state in which) for (night in themes) {
            hints = state == "mine-one"
            show(t.copy(got = if (t.settlesIn > 0) mono() else 0), night)
            captureScreenRoboImage("build/shots/twofold/$name-$state${if (night) "-dark" else ""}.png", roborazziOptions = smaller)
            whole("$name $state"); if (!inCall) assertEquals("", cut("$name $state").joinToString("\n"))
        }
    }

    private fun dens() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density
    private fun cloths(): List<Pair<String, Rect>> = rule.onAllNodes(SemanticsMatcher("a cloth") { n -> n.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("cloth ") == true }).fetchSemanticsNodes(false)
        .sortedBy { it.config[SemanticsProperties.TestTag].drop(6).toInt() }
        .map { it.config[SemanticsProperties.ContentDescription].first() to Rect(it.positionInRoot, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }

    /** Every cloth stands whole on the screen, at least 44 dp in both directions, and no two share a place. */
    private fun whole(what: String) {
        val all = cloths()
        assertEquals("$what: cloths", shown!!.game!!.getValue("size").toString().toInt(), all.size)
        val screen = generateSequence(rule.onNodeWithTag("board", useUnmergedTree = true).fetchSemanticsNode()) { it.parent }.last().boundsInRoot
        val least = all.minOf { minOf(it.second.width, it.second.height) } / dens()
        assertTrue("$what: a place is only $least dp", least >= 43.9f)
        for ((n, r) in all) assertTrue("$what: $n at $r is not inside $screen", r.left >= screen.left - 1 && r.top >= screen.top - 1 && r.right <= screen.right + 1 && r.bottom <= screen.bottom + 1)
        assertEquals("$what: names are single", all.size, all.map { it.first.substringBeforeLast(", ").substringBefore(", empty") }.map { it.split(", ").take(2) }.toSet().size)
        println("CLOTHS $what: $least dp")
    }

    private fun lines(n: androidx.compose.ui.semantics.SemanticsNode) = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
    private fun under(n: androidx.compose.ui.semantics.SemanticsNode, what: (androidx.compose.ui.semantics.SemanticsNode) -> Boolean) = generateSequence(n.parent) { it.parent }.firstOrNull(what)
    private fun texts() = rule.onAllNodes(SemanticsMatcher("words") { SemanticsActions.GetTextLayoutResult in it.config }, useUnmergedTree = true).fetchSemanticsNodes(false)

    /** What is cut: the line under the tray (with large letters it broke off after its first line, "You turned a lotus flower. No..."), and the lower line of a seat, whose tails lay on the edge. */
    private fun cut(what: String): List<String> {
        val bad = ArrayList<String>()
        val line = texts().filter { n -> SemanticsProperties.LiveRegion in n.config && under(n) { it.config.getOrNull(SemanticsProperties.TestTag) == "status" } != null }
        if (line.size != 1) bad += "$what: ${line.size} lines are said"
        for (n in line) {
            val l = lines(n); val text = l.layoutInput.text.text
            println("SAID $what: $text (${l.lineCount})")
            if ((0 until l.lineCount).any { l.isLineEllipsized(it) } || text.isNotEmpty() && l.getLineEnd(l.lineCount - 1) != text.length) bad += "$what: \"$text\" is cut"
        }
        val shapes = app.relay.games.shapeNames.map { ", $it" }
        for (n in texts()) {
            val seat = under(n) { x -> x.config.getOrNull(SemanticsProperties.ContentDescription)?.any { d -> shapes.any { it in d } } == true } ?: continue
            val l = lines(n); val tail = n.positionInRoot.y + l.lastBaseline + with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() } * 0.22f
            val room = (seat.positionInRoot.y + seat.size.height - tail) / dens()
            if (room < 2f) bad += "$what: \"${l.layoutInput.text.text}\" is $room dp above the edge of its seat"
        }
        return bad
    }

    /** Every state of the table, and what is said between them. */
    private fun allSaid(name: String) {
        val a = rest(20)[0]; val b = rest(20).first { it != a && it != Trays.twin(a, 20) }; val a6 = rest(24)[0]
        val more = listOf(
            "found by another" to Trays.table(30, pairs = some + (a to 1), turn = 1, events = listOf(Trays.turn(1, a, 20), Trays.pair(1, a, 20)), tries = listOf(7, 5)),
            "folded" to Trays.table(31, pairs = some, events = listOf(Trays.fold(1, a, b)), tries = listOf(5, 5)),
            "folded, theirs" to Trays.table(32, pairs = some, turn = 1, events = listOf(Trays.fold(0, a, b)), misses = 2, tries = listOf(5, 5)),
            "nearly a draught" to Trays.table(33, pairs = some, events = listOf(Trays.fold(1, a, b)), misses = 2, tries = listOf(5, 5)),
            "a draught, theirs" to Trays.table(34, pairs = some, turn = 1, events = listOf(Trays.fold(0, a, b), Trays.draught(rest(20)[3], rest(20)[8])), tries = listOf(7, 6)),
            "one left" to Trays.table(35, seats = 3, n = 24, pairs = some, events = listOf(Trays.ev("forfeit", 2)), out = setOf(2), misses = 2, tries = listOf(5, 5, 1)),
            "alone, folded" to Trays.table(36, seats = 1, pairs = some.map { it.first to 0 }, events = listOf(Trays.fold(0, a, b)), tries = listOf(8)),
            "alone, nearly a draught" to Trays.table(38, seats = 1, pairs = some.map { it.first to 0 }, events = listOf(Trays.fold(0, a, b)), misses = 2, tries = listOf(8)),
            "alone, a draught" to Trays.table(39, seats = 1, pairs = some.map { it.first to 0 }, events = listOf(Trays.fold(0, a, b), Trays.draught(rest(20)[3], rest(20)[8])), tries = listOf(9)),
            "found among six" to Trays.table(37, n = 24, seats = 6, pairs = some + (a6 to 3), turn = 3, events = listOf(Trays.turn(3, a6, 24), Trays.pair(3, a6, 24)), tries = listOf(4, 3, 3, 3, 3, 2)),
        )
        rule.setContent { Page(true) }
        val bad = (scenes() + more).flatMap { (state, t) -> show(t.copy(id = "$name $state", got = if (t.settlesIn > 0) mono() else 0)); cut("$name $state") }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun largeWordsAreWhole() = allSaid("large-narrow")
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 1.3f) @Test fun largerWordsAreWhole() = allSaid("larger")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun wordsOnANarrowPhoneAreWhole() = allSaid("narrow")

    // ---- pictures

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() = shoot("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun narrow() = shoot("narrow", setOf("start", "mine-one", "look", "six", "four", "won", "alone-done"), listOf(false))
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = shoot("small", setOf("mine-one", "six", "won", "alone"), listOf(false))
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun lying() = shoot("land", setOf("mine-one", "six", "won", "alone-done"))
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    @Test fun lyingSmall() = shoot("land-small", setOf("mine-one", "six", "won"), listOf(false))
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", setOf("mine-one", "six", "won"))
    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    @Test fun tabletUpright() = shoot("tablet-up", setOf("mine-one", "won"), listOf(false))
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", setOf("mine-one", "six", "won", "alone"), listOf(false))
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
    @Test fun largeTextNarrow() = shoot("large-narrow", setOf("mine-one", "four"), listOf(false))
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun insideACall() { inCall = true; shoot("call", setOf("mine-one", "found", "four", "won")) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun insideACallLying() { inCall = true; shoot("call-land", setOf("mine-one", "won"), listOf(false)) }

    /** Every pattern open at once, large and at the size of a finger: they must be told apart by their form alone. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun allPatterns() {
        rule.setContent {
            AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, true) {
                val plum = app.relay.games.gameDye("pairs")
                val big = remember(plum) { app.relay.games.Cloths(180, 200, 2f, plum.cloth, plum.onCloth, plum.cloth != plum.solid) }
                val little = remember(plum) { app.relay.games.Cloths(88, 88, 2f, plum.cloth, plum.onCloth, false) }
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize().background(Color(0xFFCB9D66))) {
                    with(big) { for (p in 0 until 24) cloth(Offset(110f + p % 4 * 200f, 120f + p / 4 * 215f), 1f, 0.12f, p) }
                    with(little) { for (p in 0 until 26) cloth(Offset(60f + p % 9 * 88f, 1430f + p / 9 * 96f), 1f, 0.12f, p); cloth(Offset(60f + 8 * 88f, 1430f + 2 * 96f), 0f, 0f, -1) }
                }
            }
        }
        for (d in listOf(false, true)) { dark = d; rule.waitForIdle(); captureScreenRoboImage("build/shots/twofold/patterns${if (d) "-dark" else ""}.png") }
        assertEquals("no two share a name", 24, motifs.map { it.one }.toSet().size)
        assertEquals("no two share a form", 24, motifs.map { it.sewn.toList() }.toSet().size)
    }

    /** Tests run with Android's own switch for movement off; here it is on. */
    private fun moving() { android.provider.Settings.Global.putFloat(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }

    /** On a stopped clock: what was changed is on the screen after the next frame; then [ms] go by. */
    private fun pass(ms: Long = 0) {
        rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
        if (ms > 0) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    }

    private fun film(name: String, t: Table, vararg at: Long, night: Boolean = false, from: Table? = null) {
        shown = null; pass(100)
        assertTrue("the table before is gone", cloths().isEmpty())
        dark = night
        if (from != null) { shown = from; repeat(3) { pass(500) } }
        shown = t
        pass()
        var now = 0L
        for (m in at) { rule.mainClock.advanceTimeBy(m - now); rule.waitForIdle(); now = m; captureScreenRoboImage("build/shots/twofold/film-$name-${"%04d".format(m)}.png", roborazziOptions = smaller) }
    }

    /** Each movement at several moments on a stopped clock. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun movements() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        val s = scenes().toMap()
        shown = s.getValue("theirs"); repeat(3) { pass(500) }
        film("open-mine", s.getValue("mine-one"), 40, 120, 180, 240, 300, 360, 430)
        film("open-theirs", s.getValue("theirs"), 100, 260, 400)
        film("miss", s.getValue("look").copy(got = mono()), 300, 620, 900)
        film("pair", s.getValue("found"), 560, 700, 860, 1010, 1130, 1300, 1420, 1520, 1600)
        film("draught", s.getValue("draught"), 120, 240, 420, 700, 900, 1150, 1400)
        film("fold", s.getValue("draught").copy(id = "f"), 60, 140, 220, 300, 380, from = s.getValue("look").copy(id = "f", events = emptyList(), settlesIn = 60_000, got = mono()))
        film("deal", s.getValue("start"), 300, 900, 1500, 1800, 2100, 2500)
        film("won", s.getValue("won"), 1500, 3300, 4300, 6000)
        film("open-night", s.getValue("mine-one").copy(id = "n"), 180, 300, night = true)
        film("pair-night", s.getValue("found").copy(id = "n"), 1010, 1520, night = true)
    }

    // ---- the hand

    private fun trayAt() = rule.onNodeWithTag("tray", useUnmergedTree = true).fetchSemanticsNode().positionInRoot
    private fun at(cell: Int): Offset = cloths()[cell].second.center - trayAt()
    private fun press(cell: Int) { val p = at(cell); rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { click(p) } }
    private fun act(cell: Int) = """{"type":"turn","cell":$cell}"""

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun aTouchTurnsThatCloth() {
        rule.setContent { Page(true) }
        for (cell in 0 until 20) {
            sent.clear()
            show(Trays.table(100L + cell, id = "c$cell"))
            press(cell)
            rule.waitForIdle()
            assertEquals("one touch, one action", listOf(act(cell)), sent)
        }
    }

    @Test fun slidingChoosesWhereItIsLetGo() {
        rule.setContent { Page(true) }
        show(Trays.table(1))
        val a = at(0); val b = at(6)
        rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { down(a); moveTo((a + b) / 2f); moveTo(b) }
        rule.waitForIdle()
        assertEquals("nothing while the finger is down", emptyList<String>(), sent)
        assertTrue("the others see which cloth is held: $told", told.contains("hold 6"))
        rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf(act(6)), sent)
        // Let go outside the tray: nothing.
        sent.clear(); show(Trays.table(2, id = "b"))
        rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { down(a); moveTo(Offset(-40f, -40f)); up() }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
    }

    /** A touch in another's turn turns nothing, and it does not swallow the next one. */
    @Test fun aTouchInTheOthersTurnDoesNotSwallowTheNextOne() {
        rule.setContent { Page(true) }
        val c = rest(20)[2]
        show(Trays.table(4, pairs = some, turn = 1)); press(c); rule.waitForIdle()
        assertEquals("not my turn", emptyList<String>(), sent)
        shown = Trays.table(5, pairs = some, turn = 0, events = listOf(Trays.fold(1, rest(20)[0], rest(20)[1]))); rule.waitForIdle()
        press(c); rule.waitForIdle()
        assertEquals("one touch, one cloth", listOf(act(c)), sent)
    }

    @Test fun nothingIsTurnedWhileTwoLieOpen() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        val look = scenes().toMap().getValue("look").copy(got = mono())
        shown = look; pass(1600)
        for (c in 0 until 20) press(c)
        pass()
        assertEquals("the lock", emptyList<String>(), sent)
        // Folded back, it is the other's turn, then mine again: the touches from before are forgotten.
        shown = Trays.table(4, pairs = some, turn = 1, events = listOf(Trays.fold(0, rest(20)[0], rest(20)[1]))); pass(1500)
        shown = Trays.table(5, pairs = some, turn = 0, events = listOf(Trays.fold(1, rest(20)[0], rest(20)[1]))); pass(1500)
        assertEquals("nothing was remembered", emptyList<String>(), sent)
        press(rest(20)[2]); pass()
        assertEquals("and the tray is free again", listOf(act(rest(20)[2])), sent)
    }

    /** The two fold back also when no word of it comes: the lock of the screen never outlives its time. */
    @Test fun theLockEndsByItself() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        val a = rest(20)[0]
        shown = scenes().toMap().getValue("look").copy(got = mono())
        pass(1600)
        assertTrue("both lie open: ${cloths()[a].first}", cloths()[a].first.endsWith("turned"))
        pass(2000)
        assertTrue("folded back: ${cloths()[a].first}", cloths()[a].first.endsWith("hidden"))
        assertTrue("the table was asked for", asked >= 1)
        val before = asked
        pass(60_000)
        assertTrue("but not for ever: $asked", asked in before..before + 4)
        shown = Trays.table(4, pairs = some, turn = 0, events = listOf(Trays.fold(1, a, rest(20)[1])))
        pass(1500)
        press(a); pass()
        assertEquals(listOf(act(a)), sent)
    }

    /** The table kept on the phone from before the app was ended: its two that differ are not shown again as if they had just been turned. */
    @Test fun openedAgainLater() {
        moving(); rule.setContent { Page(false) }
        val a = rest(20)[0]
        show(scenes().toMap().getValue("look").copy(got = 0))
        assertTrue(cloths()[a].first, cloths()[a].first.endsWith("hidden"))
        assertTrue("the table was asked for", asked >= 1)
        // Opened while they lie there: seen until their time is over.
        show(scenes().toMap().getValue("look").copy(id = "later", events = emptyList(), got = mono() + 60_000))
        rule.mainClock.advanceTimeBy(300)
        assertFalse("not folded before its time", asked > 40)
    }

    @Test fun withoutMovementTheLockEndsToo() {
        rule.mainClock.autoAdvance = false
        rule.setContent { Page(true) }
        val a = rest(20)[0]
        shown = scenes().toMap().getValue("look").copy(got = mono())
        pass(500)
        assertTrue(cloths()[a].first, cloths()[a].first.endsWith("turned"))
        pass(3500)
        assertTrue(cloths()[a].first, cloths()[a].first.endsWith("hidden"))
    }

    /** Two quick touches: the second waits for the answer to the first and goes then; a third does not. */
    @Test fun aSecondQuickTouchWaitsForTheFirst() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        shown = Trays.table(1, seen = setOf(3), tries = listOf(1, 1)); pass(300)
        press(4); pass()
        busy = true; pass()
        press(4); press(9); press(11); pass()
        assertEquals("only the first is on its way", listOf(act(4)), sent)
        shown = Trays.table(2, open = listOf(4), events = listOf(Trays.turn(0, 4, 20)), tries = listOf(1, 1)); pass()
        busy = false; repeat(3) { pass() }
        assertEquals("then the second", listOf(act(4), act(9)), sent)
    }

    /** The word that the first cloth lies open can come before the answer to the touch itself: a second touch between the two is not lost. */
    @Test fun aTouchBetweenTheWordAndTheAnswerIsNotLost() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        shown = Trays.table(1, seen = setOf(3), tries = listOf(1, 1)); pass(300)
        press(4); pass()
        busy = true; pass()
        shown = Trays.table(2, open = listOf(4), events = listOf(Trays.turn(0, 4, 20)), tries = listOf(1, 1)); pass(900)
        press(9); pass()
        assertEquals("only the first has gone", listOf(act(4)), sent)
        busy = false; repeat(3) { pass() }
        assertEquals("then the second", listOf(act(4), act(9)), sent)
    }

    /** The same, but the connection breaks there: what was touched long ago is not turned when it is back. */
    @Test fun aTouchIsNotKeptForLong() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        shown = Trays.table(1, seen = setOf(3), tries = listOf(1, 1)); pass(300)
        press(4); pass()
        busy = true; pass()
        shown = Trays.table(2, open = listOf(4), events = listOf(Trays.turn(0, 4, 20)), tries = listOf(1, 1)); pass(900)
        press(9); pass(3000)
        busy = false; repeat(3) { pass() }
        assertEquals("only the first has gone", listOf(act(4)), sent)
    }

    /** The service refuses, or the connection breaks: the cloth lies down again and can be touched again. */
    @Test fun aRefusedTouchFreezesNothing() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        shown = Trays.table(1, seen = setOf(3), tries = listOf(1, 1)); pass(300)
        press(4); pass()
        busy = true; pass(3000)
        press(5); pass()
        busy = false; pass(700)
        assertEquals("a touch while there was no connection is not made up for", listOf(act(4)), sent)
        press(4); pass()
        assertEquals(listOf(act(4), act(4)), sent)
    }

    @Test fun aBusyTableTakesNothing() {
        rule.setContent { Page(true) }
        busy = true
        show(Trays.table(1)); press(3); rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
        busy = false; rule.waitForIdle(); press(3); rule.waitForIdle()
        assertEquals(listOf(act(3)), sent)
    }

    /** The finger lies on a cloth when the time is up and the turn goes on: lifting it is no move in another's turn. */
    @Test fun theTurnEndsUnderTheFinger() {
        rule.setContent { Page(true) }
        show(Trays.table(1, pairs = some))
        val cell = rest(20)[2]; val p = at(cell)
        rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { down(p) }
        rule.waitForIdle()
        shown = Trays.table(2, pairs = some, turn = 1); rule.waitForIdle()
        rule.onNodeWithTag("tray", useUnmergedTree = true).performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
        assertTrue(cloths()[cell].first, cloths()[cell].first.endsWith("hidden"))
    }

    /** What is found, what is open, what is not mine: a touch there does nothing. */
    @Test fun onlyWhatMayBeTurned() {
        rule.setContent { Page(true) }
        show(scenes().toMap().getValue("mine-one"))
        press(0); press(Trays.twin(0, 20)); press(rest(20)[0]); rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
        press(rest(20)[1]); rule.waitForIdle()
        assertEquals(listOf(act(rest(20)[1])), sent)
        sent.clear(); show(scenes().toMap().getValue("theirs"))
        for (c in 0 until 20) press(c)
        show(Trays.table(50, you = -1)) // somebody who only watches
        for (c in 0 until 20) press(c)
        rule.waitForIdle()
        assertEquals(emptyList<String>(), sent)
    }

    /** After a pair of mine the next cloth can be taken while the pair still flies; the flight ends at once. */
    @Test fun aHandNeedNotWaitForTheFlight() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        val a = rest(20)[0]
        shown = Trays.table(1, pairs = some, tries = listOf(4, 3)); pass(300)
        shown = Trays.table(2, pairs = some + (a to 0), events = listOf(Trays.turn(0, a, 20), Trays.pair(0, a, 20)), tries = listOf(5, 3))
        pass(700)
        val next = rest(20).first { it != a && it != Trays.twin(a, 20) }
        press(next); pass()
        assertEquals("not before the two have risen", emptyList<String>(), sent)
        fun mine() = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("3 pairs", substring = true) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("seats")), useUnmergedTree = true).fetchSemanticsNodes(false).size
        assertEquals("a pair counts when it lies on the pile", 0, mine())
        pass(700)
        press(next); pass()
        assertEquals(listOf(act(next)), sent)
        pass(1500)
        assertEquals(1, mine())
    }

    /** The places of those who have left the table's page are dimmed; a computer player stands beside nobody's page and is there all the time. */
    @Test fun aComputerPlayerIsNeverAway() {
        assertEquals(listOf(0, 2, 3), app.relay.games.atTable(Trays.table(1, n = 24, seats = 4).copy(here = listOf(0))).sorted())
    }

    /** The deal at the start: a touch ends it, and is no turn. */
    @Test fun aTouchEndsTheDeal() {
        rule.mainClock.autoAdvance = false
        moving(); rule.setContent { Page(false) }
        shown = Trays.table(1); pass(1800)
        assertTrue("the cloths are being dealt", rule.onAllNodes(androidx.compose.ui.test.hasTestTag("deal")).fetchSemanticsNodes(false).isNotEmpty())
        press(3); pass(50)
        assertTrue("they lie there at once", rule.onAllNodes(androidx.compose.ui.test.hasTestTag("deal")).fetchSemanticsNodes(false).isEmpty())
        assertEquals(emptyList<String>(), sent)
        rule.mainClock.advanceTimeBy(700); press(3); pass()
        assertEquals(listOf(act(3)), sent)
    }

    // ---- what a screen reader hears

    private fun words(): String = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.distinct().joinToString(" | ")

    private fun status() = rule.onAllNodes(SemanticsMatcher("live") { it.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite }).fetchSemanticsNodes(false).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text } }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun everyClothHasItsName() {
        rule.setContent { Page(true) }
        show(scenes().toMap().getValue("mine-one"))
        val all = cloths().map { it.first }
        val a = rest(20)[0]
        assertEquals("Row ${a / 4 + 1}, card ${a % 4 + 1}, ${oneOf(Trays.under(a, 20))}, turned", all[a])
        assertEquals("Row 1, card 1, empty, the ${manyOf(Trays.under(0, 20))} are with you", all[0])
        assertEquals("Row 1, card 2, empty, the ${manyOf(Trays.under(1, 20))} are with Contact", all[1])
        val hidden = rest(20).filter { it != a }
        for (c in hidden) assertEquals("Row ${c / 4 + 1}, card ${c % 4 + 1}, hidden", all[c])
        // Each folded cloth can be turned without touching the glass exactly there.
        val n = rule.onAllNodes(hasContentDescription("hidden", substring = true)).fetchSemanticsNodes()
        assertEquals(hidden.size, n.size)
        for (x in n) assertEquals("Turn over", x.config[SemanticsActions.OnClick].label)
        rule.runOnUiThread { n[2].config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
        assertEquals(listOf(act(hidden[2])), sent)
        assertTrue("the shelf says who has what", rule.onAllNodes(hasContentDescription("Your pile: ${manyOf(Trays.under(0, 20))}", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun whatIsTurnedIsSaid() {
        rule.setContent { Page(true) }
        val s = scenes().toMap(); val a = rest(20)[0]; val b = rest(20).first { it != a && it != Trays.twin(a, 20) }
        show(s.getValue("mine-one"))
        fun place(c: Int) = cloths()[c].first.substringBeforeLast(", ").let { x -> x.split(", ").take(2).joinToString(", ").replaceFirstChar { it.lowercase() } }
        fun says(t: Table, line: String) { show(t); assertTrue("\"$line\" is said, not ${status()}", status().any { line in it }) }
        says(s.getValue("mine-one"), "You turned ${oneOf(Trays.under(a, 20))}: ${place(a)}. Now find the other one.")
        says(s.getValue("theirs"), "Contact turned ${oneOf(Trays.under(b, 20))}: ${place(b)}.")
        says(s.getValue("look").copy(got = mono()), "Not the same.")
        says(s.getValue("found"), "You found the ${manyOf(Trays.under(a, 20))}. Go on.")
        says(s.getValue("draught"), "A draught: ${place(rest(20)[3])} and ${place(rest(20)[8])} change places. Your turn.")
        says(Trays.table(60, pairs = some, events = listOf(Trays.fold(1, a, b)), misses = 2, tries = listOf(5, 5)), "Both are folded back. One more miss brings a draught. Your turn.")
        says(Trays.table(61, seats = 3, n = 24, turn = 1, pairs = some, events = listOf(Trays.ev("forfeit", 2)), out = setOf(2), tries = listOf(5, 5, 1)), "Guest left the game. Contact's turn.")
    }

    /** Nothing on the screen ever tells what lies under a folded cloth: the board does not know it. */
    @Test fun nothingTellsWhatIsHidden() {
        rule.setContent { Page(true) }
        show(scenes().toMap().getValue("mine-one"))
        val open = shown!!.game!!.getValue("cards").toString().trim('[', ']').split(",").map { it.trim().toInt() }.filter { it >= 0 }.toSet()
        val said = words()
        for (p in 0 until 24) if (p !in open) { assertFalse("$p: $said", oneOf(p) in said); assertFalse("$p: $said", " ${manyOf(p)}" in said) }
    }

    // ---- the rest

    /** Patterns this app does not know yet, more cards than today, a view with holes: it is drawn, and nothing falls over. */
    @Test fun aNewerService() {
        rule.setContent { Page(true) }
        show(Trays.table(1, n = 30, seats = 5, pairs = listOf(0 to 0), tries = List(5) { 1 }))
        assertEquals(30, cloths().size)
        val t = Trays.table(2, open = listOf(4), events = listOf(Trays.ev("turn", 0, """{"cell":4,"card":77}"""), Trays.ev("whirl", 0)), tries = listOf(1, 0))
        show(t.copy(id = "new", game = Json.parseToJsonElement(t.game.toString().replace("\"cards\":[-1,-1,-1,-1,${Trays.under(4, 20)}", "\"cards\":[-1,-1,-1,-1,77")).jsonObject))
        assertTrue(cloths()[4].first, "pattern 78" in cloths()[4].first)
        show(t.copy(id = "bare", game = Json.parseToJsonElement("""{"kind":"pairs","turn":0,"phase":"one","cards":[-1,-1,-1,-1],"players":[{"seat":0}],"legal":[]}""").jsonObject, seats = t.seats!!.take(1)))
        assertEquals(4, cloths().size)
    }

    /** A phone laid down keeps every cloth at its place on the glass. */
    @Test fun thePlacesStayWhenThePhoneIsTurned() {
        for (n in listOf(20, 24)) {
            val up = TrayGeo(800f, 1200f, n, 2f)
            for (rotation in listOf(1, 3)) {
                val flat = TrayGeo(1200f, 800f, n, 2f, rotation)
                assertEquals(up.cols, flat.rows)
                for (i in 0 until n) {
                    val m = up.middle(i)
                    // Turned to the left (1) the phone's top edge is at the left of the glass; to the right (3) at the right.
                    val glass = if (rotation == 1) Offset(m.y, 800f - m.x) else Offset(1200f - m.y, m.x)
                    assertTrue("$n cloths, rotation $rotation, cloth $i: ${flat.middle(i)} is $glass", (flat.middle(i) - glass).getDistance() < 2f)
                }
            }
            assertEquals("the spiral goes through every place once", (0 until n).toSet(), up.spiral.toSet())
            assertEquals(n, up.spiral.size)
            for (i in 0 until n) assertEquals(i, up.at(up.middle(i)))
            assertEquals(-1, up.at(Offset(1f, 1f)))
        }
    }

    @Test fun theTimesFit() {
        val s = scenes().toMap()
        fun beats(n: String) = twofoldScript(s.getValue(n)).beats
        assertEquals("a pair of mine is felt twice", 2, beats("found").count { it.tap == Tap.THRESHOLD })
        assertTrue("and a turn once is heard", beats("mine-one").any { it.sound == R.raw.fold })
        assertTrue("two that differ fold back with a sigh", beats("draught").any { it.sound == R.raw.sigh })
        val mine = paced(s.getValue("mine-one"), Trays.table(1, pairs = some)).script.length
        assertTrue("my own turn is quick: $mine ms", mine <= 600)
        assertTrue("two that differ can be looked at before they fold", twofoldScript(s.getValue("look")).length in 1000..1900)
        for ((name, t) in s) { val x = twofoldScript(t); assertTrue("$name takes ${x.length} ms", x.length <= 2600); assertTrue(name, x.beats.all { it.at in 0..x.length }) }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun howItEnded() {
        val s = scenes().toMap()
        fun r(n: String) = s.getValue(n).game!!.obj("result")!!
        assertEquals("You won", outcome("pairs", r("won"), names.take(2)))
        assertEquals("A draw", outcome("pairs", r("draw"), names.take(2)))
        assertEquals("All pairs found", outcome("pairs", r("alone-done"), names.take(1)))
        assertEquals("16 tries.", bestWords(16, 0))
        assertEquals("16 tries. Your best so far.", bestWords(16, 16))
        assertEquals("14 tries. Your best so far.", bestWords(14, 16))
        assertEquals("16 tries. Your best: 14 tries.", bestWords(16, 14))
        rule.setContent { Page(true) }
        show(s.getValue("won"))
        val mine = Trays.shared(20, listOf(0, 0, 1)).filter { it.second == 0 }.map { manyOf(Trays.under(it.first, 20)) }
        assertTrue("the band names all of the winner's patterns", rule.onAllNodes(hasContentDescription("Found: " + mine.joinToString(", "))).fetchSemanticsNodes(false).isNotEmpty())
        show(s.getValue("alone-done"))
        assertTrue(words(), "16 tries" in words())
    }
}
