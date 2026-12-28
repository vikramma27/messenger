package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallRoom
import app.relay.calls.LocalFilm
import app.relay.calls.Me
import app.relay.calls.Place
import app.relay.calls.RoomActs
import app.relay.core.Theme
import app.relay.games.Beadfall
import app.relay.games.CallRoomUi
import app.relay.games.ClockNow
import app.relay.games.StageSpot
import app.relay.games.Finished
import app.relay.games.FourWords
import app.relay.games.Hemline
import app.relay.games.Homeward
import app.relay.games.Hushword
import app.relay.games.LocalCallRoom
import app.relay.games.LocalReel
import app.relay.games.LocalRoomCards
import app.relay.games.LocalTurnClock
import app.relay.games.LocalTurnMark
import app.relay.games.LocalTurnSeconds
import app.relay.games.Rosewood
import app.relay.games.SeatChip
import app.relay.games.Shades
import app.relay.games.TableWithRoom
import app.relay.games.TurnMark
import app.relay.games.TurnNews
import app.relay.games.Twofold
import app.relay.games.burnsFrom
import app.relay.games.Points
import app.relay.games.Stuff
import app.relay.games.leader
import app.relay.games.places
import app.relay.games.longest
import app.relay.games.rolls
import app.relay.games.wheel
import app.relay.games.aim
import app.relay.games.EndPlan
import app.relay.games.LocalEnding
import app.relay.games.counted
import app.relay.games.endingOf
import app.relay.games.tick
import app.relay.games.woven
import app.relay.games.hangs
import app.relay.games.heart
import app.relay.games.lands
import app.relay.games.rememberReel
import app.relay.games.roomCardsOf
import app.relay.games.rose
import app.relay.games.swing
import app.relay.games.turnScale
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import app.relay.ui.gameName
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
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
import app.relay.core.Duel

/** The page of a game around hand-written tables, for the great moments: every game, with a clock, in a call, still or moving, on a stopped clock. */
internal class Moment {
    val names = listOf("You", "Contact", "Guest", "Computer 4", "Player 5", "Player 6")
    var shown by mutableStateOf<Table?>(null)
    var dark by mutableStateOf(false)
    var still by mutableStateOf(false)
    var letters by mutableStateOf(1f)
    var inCall by mutableStateOf(false)
    /** How many are in the call, this person among them; with four a strip with the call's buttons stands above the faces. */
    var people by mutableStateOf(2)
    val grown = mutableStateOf<String?>(null)
    var clock by mutableStateOf<ClockNow?>(null)
    var mark by mutableStateOf<TurnMark?>(null)
    val sent = ArrayList<String>()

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
    fun Page() {
        val t = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, letters, still) {
            val call = remember(people) {
                Call("c", "chat", false, true, "a0", "Contact", null, 0, true).apply {
                    stage = CallStage.ON; camera = true
                    seats += CallSeat("a1", "Contact", null).apply { device = 1; place = Place.ON; camera = true; picture = "a1"; level = 0.5f }
                    for (i in 2 until people) seats += CallSeat("a$i", names[i], null).apply { device = 1; place = Place.ON; camera = true; picture = "a$i" }
                }
            }
            val ui = if (inCall) CallRoomUi((0 until people).map { "a$it" }.toSet(), grown, { cards, wide, m -> CallRoom(call, Me("a0", "Local User", null) { "a0" }, cards, wide, grown, RoomActs(route = {}), m) }) { true } else null
            val cards = remember(t.id) { mutableStateOf<List<SeatChip>>(emptyList()) }
            val reel = rememberReel(t)
            CompositionLocalProvider(
                LocalHaptics provides false, LocalTurnClock provides clock, LocalTurnMark provides mark, LocalTurnSeconds provides (if (clock != null) 30 else 0), LocalReel provides reel,
                LocalCallRoom provides ui, LocalFilm provides film, LocalRoomCards provides cards, LocalEnding provides remember(t) { endingOf(t, names) },
            ) {
                val who = names.take(t.seats!!.size)
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(gameName(t.kind), {}, news = if (t.status == "playing") { name -> TurnNews(t, who, true, false, {}, {}, {}, {}, name) } else null)
                    Box(Modifier.weight(1f)) {
                        TableWithRoom(ui, roomCardsOf(t, who, cards.value, reel.playing), t.kind, false, t.status == "done" && !reel.playing) {
                            val end: @Composable () -> Unit = { if (t.status == "done" && !reel.playing) Finished(t, who, false, {}, {}) }
                            val send: (kotlinx.serialization.json.JsonObject) -> Unit = { sent += it.toString() }
                            when (t.kind) {
                                "words" -> if (t.fourWords) FourWords(t, who, false, send, end) else Hushword(t, who, false, send, end)
                                "beads" -> Beadfall(t, who, false, send, end)
                                "ludo" -> Homeward(t, who, false, send, end)
                                "carrom" -> Rosewood(t, who, false, send, end)
                                "boxes" -> Hemline(t, who, false, send, end)
                                "pairs" -> Twofold(t, who, false, send, end) {}
                                else -> Shades(t, who, false, send, end)
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val fx = BoardLooksTest()
        private fun Table.human() = copy(seats = seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", bot = i > 1, online = true) })
        /** One table of every game in the middle of it, with my turn. */
        val games: List<Pair<String, Table>> by lazy {
            listOf(
                "homeward" to fx.homeward().toMap().getValue("ludo-middle"),
                "beadfall" to fx.bead().toMap().getValue("bead-second-look"),
                "rosewood" to rose("middle").after,
                "hemline" to HemScenes.early().table(bots = false),
                "twofold" to Trays.table(4, pairs = listOf(0 to 0, 1 to 1, 5 to 0), tries = listOf(6, 5)),
                "shades" to fx.shadesSet().toMap().getValue("shades-choose"),
                "hushword" to fx.hush()[1].second,
                "fourwords" to Woven.table(71, Woven.game(Woven.MIDDLE)),
            ).map { (n, t) -> n to t.human() }
        }
        /** The games that three to six can play, as full as they can be. */
        val full: List<Pair<String, Table>> by lazy {
            listOf(
                "hemline-three" to Quilt(3).play { edges.count { it >= 0 } >= 24 && turn == 0 }.table(id = "h3", bots = false),
                "rosewood-four" to rose("four").after,
                "twofold-six" to Trays.table(4, seats = 6, n = 24, pairs = listOf(0 to 0, 1 to 1, 2 to 1, 5 to 0)),
                "shades-six" to fx.shadesSix(),
                "fourwords-six" to Woven.table(73, Woven.game(Woven.MIDDLE, people = 6), people = 6),
            ).map { (n, t) -> n to t.copy(seats = t.seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", bot = false, online = true) }) }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class MomentsTest {
    @get:Rule val rule = createComposeRule()
    private val on = Moment()

    private fun begin(still: Boolean = false) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        on.still = still
        rule.setContent { on.Page() }
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun sit(t: Table) { on.clock = null; on.shown = null; pass(100); on.shown = t; repeat(16) { pass(500) } }
    private val taken = ArrayList<String>()
    private fun shot(name: String) { captureScreenRoboImage("build/shots/moments/$name.png"); taken += name }
    /** Five moments side by side, small enough to be sent around: how a scene goes is seen better there than in single pictures. */
    @org.junit.After fun sheets() {
        val lying = rule.density.density > 0f && taken.isNotEmpty() && load(taken[0]).let { it.width > it.height }
        taken.chunked(if (lying) 4 else 5).forEachIndexed { n, five ->
            val all = five.map { load(it) }; val high = if (lying) 560 else 1000
            val each = all.map { android.graphics.Bitmap.createScaledBitmap(it, it.width * high / it.height, high, true) }
            val across = if (lying) 2 else 5
            val sheet = android.graphics.Bitmap.createBitmap((each[0].width + 8) * minOf(across, each.size), (high + 8) * ((each.size + across - 1) / across), android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(sheet).apply { drawColor(android.graphics.Color.MAGENTA); each.forEachIndexed { i, b -> drawBitmap(b, (i % across) * (b.width + 8f), (i / across) * (high + 8f), null) } }
            java.io.File("build/shots/moments/sheets").mkdirs()
            java.io.File("build/shots/moments/sheets/${five[0]}.jpg").outputStream().use { sheet.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }
        }
    }
    private fun box(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun load(name: String) = android.graphics.BitmapFactory.decodeFile("build/shots/moments/$name.png")
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
    private fun said(): List<String> = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false)
        .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text } }

    // ---- A. the last seconds

    /** Starts the clock with [left] ms on it; afterwards [to] waits until so much is left. */
    private var at = 0L
    private fun start(left: Long, mine: Boolean = true, total: Long = 30_000) { on.clock = ClockNow(total, left, mine, if (mine) "You" else "Contact"); rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); at = left }
    /** Without movement the clock ticks by waiting, not by frames: a leap over several seconds would hide the ticks until its end, so it goes step by step, as a phone does. */
    private fun to(left: Long) { if (on.still) while (at - left > 16) { pass(16); at -= 16 }; pass(at - left); at = left }

    private val film = listOf(
        "1-thread" to 7_000L, "2-heart" to 4_940L, "3-falls" to 2_930L, "4-three" to 3_000L - lands(3) - 40, "5-two" to 2_000L - lands(2) - 40, "6-one" to 1_000L - lands(1) - 40,
        "7-breath" to 300L, "8-snap" to -110L, "9-time" to -420L, "a-light" to -1_040L,
    )
    private fun burn(prefix: String, games: List<Pair<String, Table>>, mine: Boolean = true, moments: Set<Char> = "1234567 89a".toSet(), night: (Int) -> Boolean = { it % 2 == 1 }) = games.forEachIndexed { i, (name, t) ->
        on.dark = night(i); sit(t); start(7_400, mine)
        for ((what, left) in film) if (what[0] in moments) { to(left); shot("a-$prefix-$name-$what") }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theLastSecondsOfEveryGame() { begin(); burn("phone", Moment.games) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun whoWatchesSeesItQuieter() { begin(); burn("theirs", Moment.games.filter { it.first in setOf("homeward", "rosewood", "shades") }, false, "2459".toSet()) }

    @Test fun theThreadIsLaidInTheLastThird() {
        assertEquals(listOf(6_000L, 6_000L, 10_000L, 20_000L), listOf(10_000L, 15_000L, 30_000L, 60_000L).map { burnsFrom(it) })
    }

    /** Each number turns over like a coin, strikes, swings and hangs still again before the next one comes. */
    @Test fun thePatchTurnsStrikesAndRests() {
        for (n in 1..3) {
            assertEquals("the number before $n is still seen", -1f, turnScale(n, 0), 0f); assertTrue("then $n", turnScale(n, lands(n) * 2 / 3) > 0f)
            assertTrue("$n strikes", (lands(n)..lands(n) + 60).maxOf { turnScale(n, it) } > 1.08f); assertEquals("and stands", 1f, turnScale(n, 900), 0.001f)
            assertTrue("$n swings", (0L..999L).maxOf { kotlin.math.abs(swing(n, it)) } > 0.4f); assertEquals("and hangs still", 0f, swing(n, 999), 0.12f); assertEquals(0f, swing(n, 0), 0f)
        }
        assertTrue("each falls faster", lands(1) < lands(2) && lands(2) < lands(3))
        assertEquals("no beat before the last five seconds", 0f, heart(5_001), 0f)
        val peaks = (5 downTo 1).map { n -> (0L..999L).maxOf { heart(n * 1000L - it) } }
        assertEquals("each second beats harder: $peaks", peaks.sorted(), peaks)
    }

    /** Where the board stands right above the clock's line, the burning thread and the row of weaving would be one tangle: the row gives way, and only while the thread burns. */
    @Test fun theRowGivesWayToTheThread() {
        val burn = app.relay.games.Burn(); burn.spots[StageSpot.BOARD] = Rect(8f, 100f, 404f, 600f)
        fun time(left: Long, news: Rect): Boolean { burn.spots[StageSpot.NEWS] = news; burn.hear(ClockNow(30_000, left, true, "You"), null); burn.clock.arrive(left, anew = true); burn.clock.tick(0); return burn.rimmed(1f) }
        assertTrue("on the same line", time(5_000, Rect(8f, 606f, 404f, 650f))); assertTrue("not before it burns", !time(20_000, Rect(8f, 606f, 404f, 650f)))
        assertTrue("with room under the board both are seen", !time(5_000, Rect(8f, 640f, 404f, 684f))); assertTrue("beside the board too", !time(5_000, Rect(420f, 606f, 700f, 650f)))
    }

    /** The patch takes the largest free room beside the clock and covers nothing; where there is none it has the size and the place of the clock. */
    @Test fun thePatchHangsWhereThereIsRoom() {
        val stage = Size(412f, 780f); val keys = Rect(8f, 690f, 404f, 776f)
        fun at(board: Rect, words: Rect?, wide: Boolean = false, news: Rect = Rect(8f, 640f, 404f, 684f), most: Float = 148f) = hangs(stage, board, keys, news, words, Rect(news.right - 46f, news.top, news.right, news.bottom), wide, 40f, most, 1f)
        fun Rect.free(x: app.relay.games.Hang) = !overlaps(Rect(x.middle, x.large / 2))
        for (foot in listOf(634f, 600f, 560f, 480f)) for (half in listOf(20f, 60f, 110f, 152f)) {
            val board = Rect(8f, 160f, 404f, foot); val words = Rect(206f - half, 646f, 206f + half, 678f); val x = at(board, words); val what = "board to $foot, words $half to each side"
            assertTrue("$what: on the board", board.free(x)); assertTrue("$what: on the keys", keys.free(x)); assertTrue("$what: on the words", words.free(x)); assertTrue("$what: ${x.large}", x.large in 40f..148f)
            assertTrue("$what: off the page", x.middle.x + x.large / 2 <= stage.width)
        }
        assertEquals("no room: the clock's own size", 40f, at(Rect(8f, 160f, 404f, 634f), Rect(54f, 642f, 358f, 682f)).large, 0f)
        assertTrue("room above the words", at(Rect(8f, 160f, 404f, 480f), Rect(54f, 642f, 358f, 682f)).large > 120f)
        assertTrue("a column beside the board", at(Rect(8f, 160f, 200f, 776f), Rect(220f, 210f, 400f, 240f), true, Rect(210f, 200f, 404f, 244f)).large > 120f)
    }

    /** Owner's rule: in the last three seconds one can still move. A bead dropped in the very frame a number turns, on its blow, and after it is sent, each time. */
    @Test fun aTouchGoesThroughTheLastSeconds() {
        begin(); sit(Moment.games.toMap().getValue("beadfall")); start(7_400); var moves = 0
        for (n in 3 downTo 1) for (f in listOf(20L, lands(n), lands(n) + 300)) {
            to(n * 1000L - f); assertTrue("the $n is there after $f ms", has("patch"))
            rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput { down(center); up() }
            rule.waitForIdle(); moves++
            assertEquals("a move $f ms into $n is sent", moves, on.sent.count { "drop" in it })
        }
    }

    /** A move in the last second ends all of it at once, and the new turn inherits nothing. */
    @Test fun aMoveInTheLastSecondEndsItAll() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(600); assertTrue(has("patch") && has("burning"))
        on.mark = TurnMark(2, 0); start(32_000, mine = false); pass(34)
        assertFalse("no number is left", has("patch")); assertFalse("and no \"Time!\"", has("time-up"))
        pass(200); assertTrue("the thread mends", has("burning")); shot("a-mends")
        pass(600); assertFalse("then all is quiet", has("burning") || has("room-light"))
    }

    /** The time is up, and the service passes the turn on at once: "Time!" is seen to its end, and the next clock stands full beneath it. */
    @Test fun timeUpIsSeenAlsoWhenTheNextTurnHasBegun() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(-60); on.mark = TurnMark(2, 1); start(32_000, mine = false)
        pass(300); assertTrue("it is stamped", has("time-up")); assertFalse("nothing burns", has("patch") || has("burning"))
        pass(1_300); assertFalse("and gone", has("time-up") || has("room-light"))
    }

    /** The word of the service that the time ran out can come a moment before this phone's own clock says so. */
    @Test fun timeUpToldBeforeTheClockEnds() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(120); on.mark = TurnMark(2, 1); on.clock = null; pass(320)
        assertTrue("it is \"Time!\", not a relief", has("time-up"))
        pass(1_300); assertFalse(has("time-up"))
    }

    /** A lost connection takes the clock away: nothing is stamped and nothing mends, as nobody moved. */
    @Test fun aLostConnectionIsNoMove() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(2_500); on.clock = null; pass(60)
        assertFalse(has("burning") || has("time-up") || has("room-light"))
    }

    /** Somebody comes or goes in the last seconds: the same turn is told again, and the burning goes on without a gap. */
    @Test fun theSameTurnToldAgainChangesNothing() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("homeward")); start(7_400)
        to(4_000); on.mark = TurnMark(1, 0); on.clock = ClockNow(30_000, 3_950, true, "You")
        repeat(6) { rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); assertTrue("frame $it", has("burning")) }
        pass(4_600); assertTrue(has("time-up"))
    }

    /** Without movement: the number changes in the clock, the rim shortens, a clear "Time!", and nothing shakes. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun stillItIsPlain() {
        begin(still = true); sit(Moment.games.toMap().getValue("homeward")); start(7_400)
        for ((what, left) in listOf("thread" to 6_500L, "three" to 2_500L, "one" to 500L, "time" to -500L)) { to(left); shot("a-still-$what"); assertFalse(has("patch")) }
        assertTrue(has("time-up")); pass(1_500); assertFalse("it goes", has("time-up"))
    }

    /** The screen reader hears what it heard before, and nothing of the show. */
    @Test fun nothingNewIsSaidAloud() {
        begin(); sit(Moment.games.toMap().getValue("homeward")); start(7_400, mine = false)
        to(2_800); assertTrue("${said()}", "5 seconds left." in said()); val now = said()
        to(-400); assertTrue("Time is up." in said())
        assertFalse("the name on the label is only seen", (now + said()).any { it == "Contact" && now.count { x -> x == "Contact" } > 1 })
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theLastSecondsOnTheSmallestPhone() { begin(); burn("small", Moment.games.filter { it.first in setOf("homeward", "hemline", "fourwords") }, moments = "249".toSet()) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theLastSecondsLyingDown() { begin(); burn("land", Moment.games.filter { it.first in setOf("beadfall", "twofold", "shades") }, moments = "1249a".toSet()) }
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun theLastSecondsOnATablet() { begin(); burn("tablet", Moment.games.filter { it.first in setOf("homeward", "rosewood") }, moments = "249".toSet()) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theLastSecondsInACall() { on.inCall = true; begin(); burn("call", Moment.games.filter { it.first in setOf("homeward", "beadfall") }, moments = "249".toSet()); burn("call-theirs", Moment.games.take(1), false, "49".toSet()) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theLastSecondsWithLargeText() { on.letters = 1.6f; begin(); burn("large", Moment.games.filter { it.first in setOf("homeward", "hushword") }, false, "249".toSet()) }

    // ---- B. the living score

    /** The same table a move later, with other numbers for some seats, and nothing else to be played. */
    private fun Table.told(vararg what: Triple<Int, String, Int>): Table {
        val g = game!!
        val players = JsonArray(g["players"]!!.jsonArray.mapIndexed { i, p -> JsonObject(p.jsonObject + what.filter { it.first == i }.associate { it.second to JsonPrimitive(it.third) }) })
        return copy(rev = rev + 1, events = emptyList(), game = JsonObject(g + ("players" to players)))
    }
    private fun score(name: String, night: Boolean, first: Table, then: Table, back: Table? = null) {
        on.dark = night; sit(first.told()); shot("b-$name-1-rest")
        on.shown = then.copy(rev = first.rev + 2)
        pass(16); pass(270); assertTrue("$name flies", has("flight")); shot("b-$name-2-flies")
        pass(330); shot("b-$name-3-strikes")
        pass(420); shot("b-$name-4-counted")
        pass(1_600); assertFalse("$name: nothing flies any more", has("flight")); shot("b-$name-5-after")
        if (back != null) { on.shown = back.copy(rev = first.rev + 3); pass(16); pass(260); shot("b-$name-6-lost") }
    }
    private val byName get() = Moment.games.toMap()
    private fun homes(vararg n: Int) = byName.getValue("homeward").let { t -> t.told(*n.mapIndexed { i, x -> Triple(i, "home", x) }.toTypedArray()) }
    private fun patches(vararg n: Int) = byName.getValue("hemline").let { t -> t.told(*n.mapIndexed { i, x -> Triple(i, "points", x) }.toTypedArray()) }
    private fun pairs(vararg n: Int) = byName.getValue("twofold").let { t -> t.told(*n.mapIndexed { i, x -> Triple(i, "pairs", x) }.toTypedArray()) }

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun whatIsWonFliesToTheName() {
        begin()
        score("homeward", false, homes(1, 1, 0, 2), homes(3, 1, 0, 2))
        score("hemline", true, patches(9, 8), patches(12, 8), patches(12, 5))
        score("twofold", false, pairs(3, 3), pairs(3, 4))
        fun coins(mine: Int, owes: Int = 0) = byName.getValue("rosewood").let { t -> val g = t.game!!; t.copy(events = emptyList(), game = JsonObject(g + ("players" to JsonArray(g.getValue("players").jsonArray.mapIndexed { i, p -> if (i != 0) p else JsonObject(p.jsonObject + ("coins" to JsonArray(List(mine) { JsonPrimitive(it + 1) })) + ("owes" to JsonPrimitive(owes))) })))) }
        score("rosewood", true, coins(7), coins(8), coins(7, 1))
        score("shades", true, byName.getValue("shades").told(), byName.getValue("shades").told(Triple(1, "count", 1)))
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theScoreOnTheSmallestPhone() { begin(); score("small-homeward", true, homes(1, 1, 0, 2), homes(3, 1, 0, 2)); score("small-hemline", false, patches(9, 8), patches(12, 8)) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theScoreLyingDown() { begin(); score("land-homeward", false, homes(1, 1, 0, 2), homes(3, 1, 0, 2)); score("land-hemline", true, patches(9, 8), patches(12, 8)) }
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun theScoreOnATablet() { begin(); score("tablet-hemline", false, patches(9, 8), patches(12, 8)) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theScoreWithTheLargestText() { on.letters = 2f; begin(); score("large-homeward", false, homes(1, 1, 0, 2), homes(3, 1, 0, 2)); score("large-hemline", true, patches(9, 8), patches(12, 8)) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theScoreInTheRoomOfACall() {
        on.inCall = true; begin(); sit(patches(9, 8)); shot("b-call-1-rest")
        on.shown = patches(12, 8).copy(rev = 900); pass(16); pass(700); shot("b-call-2-strikes"); pass(2_000); shot("b-call-3-after")
        assertTrue("${said()}", said().any { "12 points" in it && "leads" in it })
    }

    /** Without movement the number is simply the new one. */
    @Test fun theScoreStandsStillWhenNothingMayMove() {
        begin(still = true); sit(homes(1, 1, 0, 2)); on.shown = homes(3, 1, 0, 2).copy(rev = 900); pass(50)
        assertFalse(has("flight")); assertTrue("${said()}", said().any { "3 home" in it && "leads" in it })
    }

    /** A rematch, and a table opened in the middle: the numbers are there, nothing flies and nothing is taken away. */
    @Test fun aNewGameBeginsWithoutAShow() {
        begin(); sit(homes(3, 1, 0, 2)); on.shown = homes(0, 0, 0, 0).copy(id = "another", rev = 1); pass(100); assertFalse(has("flight"))
        pass(400); assertFalse(has("flight")); assertFalse("${said()}", said().any { "leads" in it })
    }

    @Test fun whoLeads() {
        fun p(vararg n: Int, less: Boolean = false) = n.mapIndexed { i, x -> i to Points(x, 0, Stuff.COIN, less = less) }
        assertEquals("nobody at the start", -1, leader(p(0, 0, 0))); assertEquals("nobody when two have most", -1, leader(p(4, 4, 1)))
        assertEquals(2, leader(p(4, 3, 5))); assertEquals("fewer cards are better", 1, leader(p(4, 1, 5, less = true))); assertEquals("alone nobody leads", -1, leader(p(4)))
    }

    /** A counter as in an old till: the tens turn only while the ones go from nine to nought. */
    @Test fun theNumberRollsLikeACounter() {
        assertEquals(9 to 0.5f, wheel(9.5f, 0)); assertEquals(0 to 0.5f, wheel(9.5f, 1)); assertEquals(1 to 0f, wheel(12.5f, 1)); assertEquals(3 to 0f, wheel(13f, 0))
        assertTrue("a hundred points take no more than a breath", rolls(100) <= 900 && rolls(-1) < 400)
    }

    @Test fun theLongestLineThatCanStillBecomeFour() {
        fun row(s: String) = List(42) { i -> s.getOrNull(i)?.let { if (it == 'a') 0 else if (it == 'b') 1 else -1 } ?: -1 }
        assertEquals(3, longest(row("aaa"), 7, 6, 0)); assertEquals("a line that is shut does not count", 1, longest(row("baaab"), 7, 6, 0)); assertEquals(2, longest(row("a a"), 7, 6, 0)); assertEquals(0, longest(row(""), 7, 6, 1))
    }

    // ---- C. the end

    /** Seat 1 and this person have played before and so have seat 3 and this person; the others have not. */
    private fun met(t: Table): List<Duel> { val won = t.game!!.getValue("result").jsonObject["winner"]?.toString()?.toInt() ?: -1; return listOf(1 to Duel("a1", t.kind, 4, 2, 0, "wlwwl"), 3 to Duel("a3", t.kind, 1, 3, 0, "lwl")).filter { it.first < t.seats!!.size }.map { (i, d) -> d.copy(past = d.past + if (won == t.you) "w" else if (won == i) "l" else "d", drawn = if (won < 0) 1 else 0) } }
    private val ends by lazy { EndsTest().ends().map { (n, t) -> n to t.copy(seats = t.seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", bot = false, online = true) }, duels = met(t)) } }
    /** The game as it ran a moment before its end. */
    private fun Table.running() = copy(status = "playing", rev = rev - 1, events = emptyList(), game = JsonObject(game!! + ("phase" to JsonPrimitive("play")) - "result"))
    /** Plays the last move and stops at the first picture of the scene. */
    private fun finish(t: Table, sit: Boolean = true) {
        if (sit) sit(t.running()); on.shown = t
        repeat(900) { if (has("end-show")) return; rule.waitForIdle(); rule.mainClock.advanceTimeBy(16) }
        throw AssertionError("${t.id} has no end")
    }
    private val scene = listOf("1-woven" to 1_000L, "2-level" to 2_950L, "3-past" to 3_330L, "4-tied" to 3_800L, "5-told" to 5_100L, "7-settles" to 5_630L, "6-result" to 8_600L)
    private fun end(prefix: String, names: Set<String>, moments: Set<Char> = "1234567".toSet()) = ends.filter { it.first in names }.also { assertEquals(names, it.map { x -> x.first }.toSet()) }.forEachIndexed { i, (name, t) ->
        on.dark = i % 2 == 1; finish(t); var gone = 0L
        for ((what, ms) in scene) { pass(ms - gone); gone = ms; if (what[0] in moments) shot("c-$prefix-$name-$what") }
        assertTrue("$name: the way on is there", said().any { it == "Play again" })
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theEndOfEveryGame() { begin(); end("phone", setOf("boxes-won", "boxes-lost", "boxes-four", "pairs-draw", "four-two", "four-alone")) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theEndOfTheOtherGames() { begin(); val rest = ends.map { it.first }.filter { !it.startsWith("boxes") && !it.startsWith("four") && it != "pairs-draw" }.toSet(); end("phone", rest, "35".toSet()) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theEndOnTheSmallestPhone() { on.letters = 1.6f; begin(); end("small", setOf("boxes-won", "four-five"), "356".toSet()) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theEndLyingDown() { begin(); end("land", setOf("boxes-won", "boxes-four"), "2356".toSet()) }
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun theEndOnATablet() { begin(); end("tablet", setOf("boxes-lost", "four-five"), "356".toSet()) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theEndInACall() { on.inCall = true; begin(); end("call", setOf("boxes-won", "boxes-four"), "2456".toSet()) }

    /** A touch goes to the end of it at once, and the way on is there. */
    @Test fun aTouchEndsTheScene() {
        begin(); finish(ends.toMap().getValue("boxes-won")); pass(700)
        rule.onNodeWithTag("end-show").performTouchInput { down(center); up() }
        pass(100); assertFalse(has("end-show")); assertTrue(has("finale")); pass(1_700); assertTrue(said().any { it == "Play again" })
    }

    // ---- what a phone has to work out in each frame

    private fun watched(): Watcher {
        rule.waitForIdle(); val v = (rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes(false).first().root as androidx.compose.ui.node.RootForTest).let { it as android.view.View }
        return Watcher(v.width, v.height).also { w -> rule.runOnUiThread { v.draw(w) } }
    }
    /** One moment drawn twice, and five frames after it: nothing in them may cost much, and no picture may be made anew for them ([Watcher.madeAnew]). Takes 80 ms. [from]: the files that have to be seen at work. */
    private fun light(what: String, wrong: MutableList<String>, vararg from: String) {
        val once = watched(); val again = watched(); val frames = listOf(again) + List(5) { pass(16); watched() }
        for (h in frames.flatMap { it.heavy }) wrong += "$what: $h"
        for (m in Watcher.madeAnew(once, again, frames)) wrong += "$what: $m"
        for (f in from) if (again.pictures.values.none { it.startsWith(f) }) wrong += "$what: nothing sewn is seen from $f"
    }
    private fun lastSecondsAreLight(games: List<Pair<String, Table>>) {
        val wrong = ArrayList<String>()
        for ((i, one) in games.withIndex()) {
            val (name, t) = one; on.dark = i % 2 == 1; sit(t); start(10_200)
            for (left in listOf(9_800L, 7_000L, 4_900L, 3_500L, 2_700L, 2_300L, 1_600L, 800L, 300L, -100L, -420L, -900L, -1_100L)) { to(left); light("$name at $left", wrong, *(if (left in -900L..9_000L) arrayOf("Burn.kt") else emptyArray())); at -= 80 }
        }
        assertEquals("", wrong.distinct().joinToString("\n"))
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nothingIsWorkedOutAnewInTheLastSeconds() { begin(); lastSecondsAreLight(Moment.games) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nothingIsWorkedOutAnewInTheLastSecondsOfACall() { on.inCall = true; begin(); lastSecondsAreLight(Moment.games) }

    private fun endIsLight(names: Set<String>) {
        val wrong = ArrayList<String>()
        for ((name, t) in ends.filter { it.first in names }.also { assertEquals(names.size, it.size) }) {
            finish(t); var gone = 0L
            for (ms in listOf(200L, 700L, 1_000L, 1_600L, 2_300L, 2_950L, 3_330L, 3_600L, 3_800L, 4_300L, 5_100L, 5_630L, 5_900L, 6_600L)) { pass(ms - gone); light("$name at $ms", wrong, *(when (ms) { in 1_000L..2_300L, in 3_600L..5_000L -> arrayOf("EndShow.kt", "ScorePlate.kt"); in 2_301L..3_599L -> arrayOf("ScorePlate.kt"); else -> emptyArray() })); gone = ms + 80 }
        }
        assertEquals("", wrong.distinct().joinToString("\n"))
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nothingIsWorkedOutAnewAtTheEnd() { begin(); endIsLight(setOf("boxes-won", "boxes-four", "pairs-draw", "four-two") + ends.map { it.first }.filter { it.startsWith("rose") }.take(1)) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nothingIsWorkedOutAnewAtTheEndOfACall() { on.inCall = true; begin(); endIsLight(setOf("boxes-won", "boxes-four")) }

    /** What flies to a name, the number that rolls and is lit, and "+3" lifting off it. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun nothingIsWorkedOutAnewWhenAScoreFlies() {
        begin(); val wrong = ArrayList<String>()
        for ((name, first, then) in listOf(Triple("homeward", homes(1, 1, 0, 2), homes(3, 1, 0, 2)), Triple("hemline", patches(9, 8), patches(12, 8)))) {
            sit(first.told()); on.shown = then.copy(rev = first.rev + 2); pass(16)
            for (k in 1..12) { pass(if (k == 1) 100 else 20); light("$name after ${k}00", wrong, "ScorePlate.kt") }
        }
        assertEquals("", wrong.distinct().joinToString("\n"))
    }

    // ---- the stage that stays

    private val fourHome by lazy {
        val t = homes(4, 2, 1, 3); val g = t.game!!; val at = listOf("56,56,56,56", "56,56,20,-1", "56,44,-1,-1", "56,56,56,51")
        val players = JsonArray(g.getValue("players").jsonArray.mapIndexed { i, p -> JsonObject(p.jsonObject + ("tokens" to JsonArray(at[i].split(",").map { JsonPrimitive(it.toInt()) }))) })
        val done = t.copy(id = "four-home", status = "done", game = JsonObject(g + ("players" to players) + ("turn" to JsonPrimitive(-1)) + ("phase" to JsonPrimitive("over")) + ("legal" to JsonArray(emptyList())) + ("result" to kotlinx.serialization.json.Json.parseToJsonElement("""{"winner":0,"ranks":[0,3,1,2]}"""))))
        done.copy(duels = met(done))
    }
    private val rests by lazy { val e = ends.toMap(); val rose = ends.first { it.first.startsWith("rose") && it.second.seats!!.size == 2 }.second
        listOf("hemline-four" to e.getValue("boxes-four"), "rosewood" to rose, "homeward-four" to fourHome, "words-alone" to e.getValue("four-alone"), "words-two" to e.getValue("four-two"), "draw" to e.getValue("pairs-draw"), "lost" to e.getValue("boxes-lost")) }
    private fun stays(prefix: String) { for (night in listOf(false, true)) { on.dark = night; for ((name, t) in rests) { sit(t); assertTrue(name, has("finale")); shot("d-$prefix-$name-${if (night) "night" else "day"}") } } }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theStageThatStays() { begin(); stays("phone") }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theStageThatStaysOnTheSmallestPhoneWithTheLargestLetters() { on.letters = 2f; begin(); stays("largest") }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theStageThatStaysLyingDown() { begin(); stays("land") }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun theStageThatStaysOnATablet() { begin(); stays("tablet") }

    /** The way on is whole on the page without moving it, in every game, and the ribbons, the title and the finished board are there with it. */
    private fun nodes(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(false)
    /** The finished board is whole and nothing fades over it, and so is the card of the score between two people: all of it, or its one line. Only the smallest phone, in a call or with the largest letters, has no height for the card below the board. */
    private fun clear(what: String, dp: Float, wrong: MutableList<String>) {
        val fade = nodes("more-below").singleOrNull()?.boundsInRoot ?: androidx.compose.ui.geometry.Rect.Zero; val page = box("stage")
        for (tag in listOf("board-small", "end-score")) for (one in nodes(tag)) {
            if (tag == "end-score" && (page.height / dp < 460 || page.height / dp < 560 && on.letters > 1.5f)) continue
            val seen = one.boundsInRoot; val name = if (tag == "end-score") "the card of the score" else "the board"
            if (seen.height < one.size.height - 1 || seen.width < one.size.width - 1) wrong += "$what: of $name ${seen.height / dp} dp are seen, of ${one.size.height / dp}"
            if (fade.height > 0f && fade.top < seen.bottom - 1 && fade.left < seen.right && seen.left < fade.right) wrong += "$what: ${(seen.bottom - fade.top) / dp} dp of $name fade out"
        }
    }
    private fun tiles() = nodes("tile-face").map { one -> generateSequence(one) { it.parent }.first { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { "in the call" in it } } }
    /** At the end the middle of every picture, two fifths of its height, is free of plates and of the call's buttons; only the smallest phone has no room for that. */
    private fun free(what: String, dp: Float, wrong: MutableList<String>) {
        val stage = box("stage"); if (stage.width / dp <= 330) return
        val keys = rule.onAllNodes(hasAnyAncestor(hasTestTag("call-room")), useUnmergedTree = true).fetchSemanticsNodes(false).filter { it.config.getOrNull(SemanticsActions.OnClick)?.label in setOf("Mute", "Stop video", "Sound from the phone", "End the call") }
        for (tile in tiles()) { val t = tile.boundsInRoot; val from = t.top + t.height * 0.3f; val to = t.bottom - t.height * 0.3f
            for (n in nodes("tile-plate") + keys) { val b = n.boundsInRoot; if (b.overlaps(t) && b.top < to - 1 && b.bottom > from + 1) wrong += "$what: on a picture of ${t.height / dp} dp ${n.config.getOrNull(SemanticsActions.OnClick)?.label ?: "a plate"} has ${(b.top - t.top) / dp} to ${(b.bottom - t.top) / dp}" }
        }
    }
    /** Four in a call, in the middle of a game: every name on a picture is whole and can be read, and where there is a number it stands there instead of words. */
    private fun named() {
        on.inCall = true; begin(); val wrong = ArrayList<String>(); val dp = rule.density.density; on.people = 4
        for ((name, play, end) in called(4)) for ((part, t) in listOf("playing" to play, "at the end" to end)) {
            sit(t); val what = "$name $part"; val names = ArrayList<String>()
            for (n in rule.onAllNodes(hasAnyAncestor(hasTestTag("call-room")), useUnmergedTree = true).fetchSemanticsNodes(false).filter { SemanticsActions.GetTextLayoutResult in it.config }) {
                val said = n.config[SemanticsProperties.Text].joinToString { it.text }; val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.first(); names += said
                if ((0 until laid.lineCount).any { laid.isLineEllipsized(it) }) wrong += "$what: \"$said\" is cut"
                for (i in 0 until laid.lineCount - 1) { val at = laid.getLineEnd(i); if (at in 1 until said.length && said[at - 1] != ' ' && said[at] != ' ') wrong += "$what: \"$said\" is broken in the middle of a word" }
                val size = with(laid.layoutInput.density) { laid.layoutInput.style.fontSize.toPx() } / dp; if (size < 10.9f) wrong += "$what: \"$said\" has letters of $size"
                if (Regex("\\d+ (points|home|pairs).*").matches(said)) wrong += "$what: words instead of the number: \"$said\""
            }
            for (tile in tiles()) if (rule.onAllNodes(hasAnyAncestor(hasTestTag("call-room")) and hasTestTag("score"), useUnmergedTree = true).fetchSemanticsNodes(false).none { tile.boundsInRoot.contains(it.boundsInRoot.center) }) wrong += "$what: a picture without a number"
            for (seat in t.seats!!.indices) { val who = if (seat == t.you) "You" else on.names[seat]; if (who !in names) wrong += "$what: $who has no name on the picture, there are $names" }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun fourNamesAreWholeOnTheirPictures() = named()
    @Config(qualifiers = "w360dp-h740dp-xhdpi") @Test fun fourNamesAreWholeOnANarrowPhone() = named()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun fourNamesAreWholeOnTheSmallestPhone() = named()
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun fourNamesAreWholeWithLargeLetters() { on.letters = 1.3f; named() }

    /** The tray of Twofold keeps to the middle of its place on a tablet: its picture at the end was a small tray on a large white sheet. */
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun aTrayFillsItsPicture() {
        begin(); sit(ends.toMap().getValue("pairs-draw")); shot("tray"); val b = box("board-small"); val page = load("tray")
        fun wood(x: Float, y: Float) = page.getPixel((b.left + b.width * x).toInt(), (b.top + b.height * y).toInt()).let { android.graphics.Color.red(it) - android.graphics.Color.blue(it) > 40 }
        for ((x, y) in listOf(0.5f to 0.07f, 0.5f to 0.93f, 0.15f to 0.5f, 0.85f to 0.5f)) assertTrue("no wood at $x, $y of the picture", wood(x, y))
    }

    private fun wayOn() {
        val wrong = ArrayList<String>()
        for ((name, t) in ends + ("homeward-four" to fourHome)) {
            sit(t); val page = rule.onNodeWithTag("stage", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val again = rule.onAllNodes(hasText("Play again"), useUnmergedTree = true).fetchSemanticsNodes(false).singleOrNull()
            if (again == null || again.boundsInRoot.height < again.size.height - 1 || again.boundsInRoot.width < again.size.width - 1 || again.boundsInRoot.bottom > page.bottom + 1) wrong += "$name: the way on is ${again?.boundsInRoot} in $page"
            val ribbons = rule.onNodeWithTag("ribbons-stay", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            if (ribbons.height < 90 * rule.density.density) wrong += "$name: the ribbons have $ribbons"
            val board = rule.onNodeWithTag("board-small", useUnmergedTree = true).fetchSemanticsNode(); clear(name, rule.density.density, wrong)
            if (said().any { it == "First game together" || it == "Head to head" || Regex("\\d\\. .* \u00b7 .*").matches(it) }) wrong += "$name: the plain list is back: ${said()}"
        }
        assertEquals(emptyList<String>(), wrong)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theWayOnIsInSightOnTheSmallestPhoneWithTheLargestLetters() { on.letters = 2f; begin(); wayOn() }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theWayOnIsInSight() { begin(); wayOn() }
    @Config(qualifiers = "w740dp-h360dp-xhdpi") @Test fun theWayOnIsInSightLyingDown() { on.letters = 1.3f; begin(); wayOn() }

    // ---- the end in a call

    /** Every game with [n] people in the call: in the middle of it, and at its end. */
    private fun called(n: Int): List<Triple<String, Table, Table>> {
        val m = Moment.games.toMap(); val e = ends.toMap(); fun roses(seats: Int) = ends.first { it.first.startsWith("rose") && it.second.seats!!.size == seats }.second
        fun all(t: Table) = t.copy(seats = t.seats!!.mapIndexed { i, s -> s.copy(account = "a$i", bot = false, online = true) })
        return if (n == 2) listOf(
            Triple("homeward", all(BoardLooksTest().homeward().toMap().getValue("ludo-start")), ends.first { it.second.kind == "ludo" && it.second.seats!!.size == 2 }.second), Triple("beadfall", m.getValue("beadfall"), ends.first { it.second.kind == "beads" }.second),
            Triple("rosewood", m.getValue("rosewood"), roses(2)), Triple("hemline", m.getValue("hemline"), e.getValue("boxes-won")), Triple("twofold", m.getValue("twofold"), e.getValue("pairs-draw")), Triple("words", m.getValue("fourwords"), e.getValue("four-two")), Triple("words-turns", Woven.turns(74), e.getValue("four-two")),
            Triple("shades", m.getValue("shades"), ends.first { it.second.kind == "vannam" }.second), Triple("hushword", m.getValue("hushword"), ends.first { it.second.kind == "words" && !it.second.fourWords }.second),
        ) else listOf(
            Triple("homeward", m.getValue("homeward"), fourHome), Triple("rosewood", all(rose("four").after), roses(4)), Triple("hemline", Quilt(4).play { edges.count { it >= 0 } >= 34 && turn == 0 }.table(id = "h4", bots = false), e.getValue("boxes-four")),
            Triple("twofold", all(Trays.table(4, seats = 4, n = 24, pairs = listOf(0 to 0, 1 to 1, 5 to 2))), all(Trays.table(12, seats = 4, n = 24, pairs = Trays.shared(24, listOf(0, 1, 0, 2, 3)), over = true)).let { it.copy(duels = met(it)) }),
            Triple("words-turns", all(Woven.turns(75, 4, 2)), all(Woven.table(505, Woven.game(Woven.END, over = true, people = 4), people = 4)).let { it.copy(duels = met(it)) }),
            Triple("words", Woven.table(72, Woven.game(Woven.MIDDLE, people = 4), people = 4), all(Woven.table(504, Woven.game(Woven.END, over = true, people = 4), people = 4)).let { it.copy(duels = met(it)) }),
        )
    }

    /** The owner's rule for the end of a game in a call: one sees the game first, and still sees who one plays with. Measured, not looked at. */
    private fun together() {
        on.inCall = true; begin(); val wrong = ArrayList<String>(); val told = ArrayList<String>(); val dp = rule.density.density; var page = 0f
        for (n in listOf(2, 4)) for ((name, _, t) in called(n)) {
            on.people = n; on.grown.value = null; sit(t); val what = "$n in the call, $name"
            val stage = box("stage"); val faces = box("call-room"); page = stage.right.coerceAtLeast(faces.right); val lying = faces.left >= stage.right - 1
            val board = box("board-small"); val whole = rule.onNodeWithTag("board-small", useUnmergedTree = true).fetchSemanticsNode().size
            told += "$what: board ${whole.width / dp} x ${whole.height / dp} dp, seen ${board.height / dp}; faces ${faces.height / dp} dp; page ${page / dp}"
            if (!lying && whole.width < page * 0.55f) wrong += "$what: the board is ${whole.width / dp} dp wide on a page of ${page / dp}"
            clear(what, dp, wrong)
            free(what, dp, wrong)
            if (!lying) { val all = stage.bottom - faces.top; val most = maxOf(all * 0.18f, 122 * dp); if (faces.height < 95 * dp || faces.height > most + dp) wrong += "$what: the faces have ${faces.height / dp} dp of ${all / dp}" }
            fun touched(label: String) = rule.onAllNodes(SemanticsMatcher(label) { SemanticsActions.OnClick in it.config && (it.config[SemanticsActions.OnClick].label == label || it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)) }).fetchSemanticsNodes(false)
            val keys = listOf("Mute", "Stop video", "Sound from the phone", "End the call").map { l -> touched(l).singleOrNull()?.boundsInRoot.also { if (it == null) wrong += "$what: no $l" } }.filterNotNull()
            for ((i, k) in keys.withIndex()) {
                if (k.width < 30 * dp || k.height < 30 * dp || k.left < faces.left - 1 || k.right > faces.right + 1 || k.top < faces.top - 1 || k.bottom > faces.bottom + 1) wrong += "$what: a button of the call has $k in $faces"
                for (o in keys.drop(i + 1)) if (k.deflate(1f).overlaps(o.deflate(1f))) wrong += "$what: two buttons of the call lie on each other"
            }
            val again = rule.onAllNodes(hasText("Play again"), useUnmergedTree = true).fetchSemanticsNodes(false).singleOrNull()
            if (again == null || again.boundsInRoot.height < again.size.height - 1 || again.boundsInRoot.bottom > stage.bottom + 1) { wrong += "$what: the way on is ${again?.boundsInRoot}"; continue }
            val parts = listOf("the faces" to faces, "the board" to board, "the way on" to box("way-on"))
            for ((i, a) in parts.withIndex()) for (b in parts.drop(i + 1)) if (a.second.deflate(1f).overlaps(b.second.deflate(1f))) wrong += "$what: ${a.first} and ${b.first} lie on each other"
        }
        "${(page / dp).toInt()}-${on.letters}".let { java.io.File("build/shots/moments").mkdirs(); java.io.File("build/shots/moments/TOGETHER-$it.txt").writeText((wrong + told).joinToString("\n")) }; assertTrue((wrong + told).joinToString("\n"), wrong.isEmpty())
    }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun atTheEndTheGameComesFirst() = together()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun atTheEndTheGameComesFirstOnTheSmallestPhone() = together()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun atTheEndTheGameComesFirstOnTheSmallestPhoneWithTheLargestLetters() { on.letters = 2f; together() }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun atTheEndTheGameComesFirstLyingDown() = together()
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun atTheEndTheGameComesFirstOnATablet() = together()

    /** The faces give way once, when the last move has been seen, without a jump; a touched face still grows, and the next game opens the room again. */
    @Config(qualifiers = "w412dp-h915dp-xhdpi") @Test fun theFacesGiveWayAtTheEnd() {
        on.inCall = true; begin(); val t = ends.toMap().getValue("boxes-won"); sit(t.running()); val high = { box("call-room").height / rule.density.density }; val open = high()
        on.shown = t; val seen = ArrayList<Float>(); var shown = 0; for (k in 0..900) { rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); seen += high(); if (!has("end-show")) assertEquals("the last move is still seen", open, high(), 0.6f) else if (++shown > 60) break }
        val low = high(); assertTrue("from $open to $low", low < open * 0.8f && low >= 96f)
        assertTrue("it never opens on the way", seen.zipWithNext().all { (a, b) -> b <= a + 0.6f }); assertTrue("it slides: ${seen.distinct()}", seen.distinct().size > 8)
        repeat(20) { pass(500) }; assertEquals("and stays", low, high(), 0.6f); val board = box("board-small").width
        on.grown.value = "a1"; pass(900); assertTrue("a touched face grows", high() > low * 1.2f); assertTrue("the way on stays", box("way-on").bottom <= box("stage").bottom + 1)
        on.grown.value = null; pass(900); assertEquals(low, high(), 0.6f); assertEquals(board, box("board-small").width, 1f)
        on.shown = t.running().copy(id = "next"); pass(1_500); assertEquals("open for the next game", open, high(), 0.6f)
    }

    private fun faces(prefix: String, n: Int, only: Set<String>? = null) { on.people = n; for ((name, play, end) in called(n)) if (only == null || name in only) { sit(play); shot("e-$prefix-$n-$name-1-play"); sit(end); shot("e-$prefix-$n-$name-2-end") } }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun everyGameInACallOfTwo() { on.inCall = true; begin(); faces("day", 2) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun everyGameInACallOfFour() { on.inCall = true; begin(); faces("day", 4) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun threeGamesInACallByNight() { on.inCall = true; on.dark = true; begin(); faces("night", 2, setOf("homeward", "words", "words-turns")); faces("night", 4, setOf("hemline")) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun aCallLyingDown() { on.inCall = true; begin(); faces("land", 2, setOf("rosewood")); faces("land", 4, setOf("hemline")) }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun aCallOnATablet() { on.inCall = true; begin(); faces("tablet", 2, setOf("rosewood")); faces("tablet", 4, setOf("homeward")) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aCallOnTheSmallestPhone() { on.inCall = true; begin(); faces("small", 2, setOf("homeward", "words", "words-turns")); faces("small", 4, setOf("hemline", "words-turns")) }

    /** Of three and more, only those one has played with before have a line, and there is nothing at all when nobody is. */
    @Test fun onlyWhoeverOneHasPlayedWithBeforeHasALine() {
        begin(); val t = ends.toMap().getValue("boxes-four"); sit(t); val lines = said().filter { "lead" in it && "leads" !in it || "leads you" in it || "level at" in it }
        assertEquals("$lines", 2, lines.size); assertTrue("${said()}", said().none { "Guest" in it && "to" in it.split(' ') && "lead" in it })
        val won = t.game!!.getValue("result").jsonObject["winner"].toString().toInt(); val first = Duel("a1", t.kind, if (won == t.you) 1 else 0, if (won == 1) 1 else 0, 0, if (won == t.you) "w" else "l")
        assertEquals("this game alone is no game before", emptyList<Any>(), app.relay.games.metBefore(t.copy(duels = listOf(first).filter { it.won + it.lost > 0 }), on.names))
        sit(t.copy(id = "first", duels = emptyList())); assertFalse(has("met-before"))
    }

    /** The lamps go the same way whoever wins, until the last moment; then both stand on the winner, and in a draw each on its own. */
    @Test fun theLightFindsTheWinner() {
        for ((name, t) in ends) {
            val end = endingOf(t, on.names.take(t.seats!!.size))!!; val n = end.lanes.size; val won = end.lanes.indices.filter { end.lanes[it].won }
            if (won.size == 1) for (lamp in 0..1) assertEquals("$name, lamp $lamp", (won[0] + 0.5f) / n, aim(end, lamp, EndPlan.WHOLE).x, 0.001f)
            if (won.isEmpty() && n > 1) assertTrue("$name: a draw has two lights", aim(end, 0, EndPlan.WHOLE).x < aim(end, 1, EndPlan.WHOLE).x)
        }
        val a = endingOf(ends.toMap().getValue("boxes-won"), on.names)!!; val b = endingOf(ends.toMap().getValue("pairs-draw"), on.names)!!
        for (ms in 0L..EndPlan.SHOOT step 50) for (lamp in 0..1) assertEquals("nobody can tell at $ms", aim(a, lamp, ms).x, aim(b, lamp, ms).x, 0f)
    }

    /** Of two, this person stands on the left, as in the score between them. */
    @Test fun ofTwoYouStandOnTheLeft() { val t = ends.toMap().getValue("boxes-won"); assertEquals(listOf(1, 0), endingOf(t.copy(you = 1), on.names)!!.lanes.map { it.seat }); assertEquals(listOf(0, 1), endingOf(t, on.names)!!.lanes.map { it.seat }) }

    /** The finished board is taken into the hand and laid back; nothing of the table is touched by it. */
    @Test fun theFinishedBoardIsSeenLarge() {
        begin(); sit(ends.toMap().getValue("boxes-won")); rule.onNodeWithTag("board-small", useUnmergedTree = true).performTouchInput { down(center); up() }; pass(600)
        assertTrue(has("board-large")); shot("d-large-board"); rule.onNodeWithTag("board-large", useUnmergedTree = true).performTouchInput { down(center); up() }; pass(600)
        assertFalse(has("board-large")); assertEquals(emptyList<String>(), on.sent)
    }

    /** Somebody asks for another round while it still plays: it goes on where it was. */
    @Test fun newsDuringTheSceneDoesNotBeginItAgain() {
        begin(); val t = ends.toMap().getValue("boxes-won"); finish(t); pass(4_000); on.shown = t.copy(seats = t.seats!!.mapIndexed { i, s -> if (i == 1) s.copy(again = true) else s })
        pass(16); pass(2_300); assertFalse(has("end-show")); assertTrue(has("finale"))
    }

    /** Coordinator, 26 December: "106 dp cannot be played on". With a clock and without one. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun homewardHasABoardOnTheSmallestPhoneWithTheLargestLetters() {
        on.letters = 2f; begin(); fun high() = rule.onNodeWithTag("board", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height / rule.density.density
        sit(homes(3, 1, 0, 2)); shot("b-largest-homeward-free"); val free = high()
        // The second line on the card of the die was cut at its lower edge.
        for (n in rule.onAllNodes(hasAnyAncestor(hasTestTag("controls")), useUnmergedTree = true).fetchSemanticsNodes(false).filter { SemanticsActions.GetTextLayoutResult in it.config }) {
            val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.first(); val said = n.config[SemanticsProperties.Text].joinToString { it.text }
            if (said == "Move here" || said == "Other piece") continue // the words on a key have their own height
            val size = with(laid.layoutInput.density) { laid.layoutInput.style.fontSize.toPx() } / rule.density.density
            assertTrue("\"$said\" is cut", !laid.didOverflowHeight && laid.multiParagraph.height <= n.size.height + 2 && n.boundsInRoot.height >= n.size.height - 1); assertTrue("\"$said\" has letters of $size dp", size >= 11f)
        }
        start(20_000); shot("b-largest-homeward-clock"); val timed = high()
        assertTrue("the board is $free dp high, with a clock $timed", free >= 170f && timed >= 170f)
    }

    /** A finished table opened later, or a phone that was turned: it lies there as it ended. */
    @Test fun openedLaterThereIsNoScene() {
        begin(); on.shown = ends.toMap().getValue("boxes-won")
        repeat(40) { pass(100); assertFalse(has("end-show")) }; assertTrue(has("finale"))
    }

    @Test fun withoutMovementTheResultIsThereAtOnce() {
        begin(still = true); val t = ends.toMap().getValue("boxes-lost"); sit(t.running()); on.shown = t
        // Without movement the last act stands as long as it would have played, so that it can be read; then the result is there, with nothing between.
        repeat(80) { if (!has("finale")) pass(100); assertFalse(has("end-show")) }; pass(100); assertTrue(said().any { it == "Play again" })
    }

    /** Another round at the same table has its own end again. */
    @Test fun theNextRoundHasItsOwnEnd() {
        begin(); val t = ends.toMap().getValue("boxes-won"); finish(t); pass(8_000); assertFalse(has("end-show"))
        on.shown = t.running().copy(id = "next"); pass(3_000); assertFalse(has("finale")); finish(t.copy(id = "next"), sit = false)
    }

    /** The screen reader hears the whole result with the first word of the scene, and can go on. */
    @Test fun theSceneIsReadAloud() {
        begin(); val t = ends.toMap().getValue("boxes-won"); finish(t); val end = endingOf(t, on.names.take(2))!!
        val heard = said().single { it.startsWith("You won") }
        for (l in end.lanes) assertTrue(heard, l.words in heard); for (f in end.facts) assertTrue(heard, f in heard)
    }

    /** Until the last moment nobody can see who wins: the winner's ribbon is never above the best of the others, and then it passes them all. */
    @Test fun itStaysOpenUntilTheLastMoment() {
        for ((name, t) in ends) {
            val end = endingOf(t, on.names.take(t.seats!!.size))!!
            assertEquals("$name has everybody", t.seats!!.size, end.lanes.size)
            assertTrue("$name: ${end.facts}", end.facts.size <= 3 && end.facts.all { it.endsWith(".") && "-1" !in it })
            for (l in end.lanes) { assertTrue("$name $l", l.share in 0f..1f); assertEquals("$name counts to its number", l.value.toFloat(), counted(l, woven(end, l, EndPlan.WHOLE)), 0.01f) }
            val won = end.lanes.filter { it.won }; val others = end.lanes - won.toSet()
            if (won.isEmpty() || others.isEmpty()) continue
            for (ms in 0L..EndPlan.SHOOT step 50) assertTrue("$name at $ms", won.all { woven(end, it, ms) <= maxOf(0.551f, others.maxOf { o -> o.share } + 0.001f) })
            assertTrue("$name: the winner passes all", won.all { w -> others.all { woven(end, w, EndPlan.KNOT + 200) > woven(end, it, EndPlan.KNOT + 200) } })
        }
        assertEquals("the ticks come slower and slower", (1..13).map { tick(it + 1) - tick(it) }.sorted(), (1..13).map { tick(it + 1) - tick(it) })
    }

    /** The facts are counted from the table and from nothing else. */
    @Test fun theFactsAreTrue() {
        val boxes = ends.toMap().getValue("boxes-won"); val edges = boxes.game!!.getValue("edges").jsonArray.map { it.toString().toInt() }
        assertTrue(endingOf(boxes, on.names)!!.facts.toString(), endingOf(boxes, on.names)!!.facts.any { "You sewed ${edges.count { e -> e == 0 }} lines, Contact ${edges.count { e -> e == 1 }}." == it })
        val hush = ends.toMap().getValue("hush-nobody")
        assertEquals(listOf("not found", "not found"), endingOf(hush, on.names)!!.lanes.map { it.words })
        fun after(used: Int) = endingOf(hush.copy(game = kotlinx.serialization.json.Json.parseToJsonElement(hush.game.toString().replace("\"used\":0", "\"used\":$used")).jsonObject), on.names)!!.facts
        assertEquals("all eight rows were used", listOf("The word was SNOOP."), after(8))
        assertEquals("who gave up reads it", listOf("The word was SNOOP.", "You stopped here."), after(0))
        assertEquals("and how far they had come", listOf("The word was SNOOP.", "You stopped here, after 1 row."), after(1))
        assertEquals("a running game has no end", null, endingOf(boxes.running(), on.names))
    }

    // ---- the edges of all three

    /** Nothing moves for ever: with a leader, a place in gold and nobody touching, the phone draws no frame. */
    private fun rests(why: String) { val before = rule.mainClock.currentTime; rule.mainClock.autoAdvance = true; rule.waitForIdle(); rule.mainClock.autoAdvance = false; assertTrue("$why: frames for ${rule.mainClock.currentTime - before} ms", rule.mainClock.currentTime - before < 200) }
    @Test fun atRestNoFrameIsDrawn() {
        begin(); sit(homes(3, 1, 0, 2)); pass(3_000); rests("a leader and a place in gold")
        val t = ends.toMap().getValue("boxes-won"); finish(t); pass(12_000); rests("after the end")
    }

    /** Two are won in quick succession: the number ends at the newest, and nothing stays in the air. */
    @Test fun twoWinsInARowEndAtTheNewest() {
        begin(); sit(patches(4, 8)); on.shown = patches(6, 8).copy(rev = 900); pass(16); pass(200); on.shown = patches(9, 8).copy(rev = 901); pass(16); pass(150)
        assertTrue(rule.onAllNodes(hasTestTag("flight"), useUnmergedTree = true).fetchSemanticsNodes(false).size <= 1); pass(3_000)
        assertFalse(has("flight")); assertTrue("${said()}", said().any { "9 points" in it && "leads" in it })
    }

    /** The lead is shared: the sign goes, and nobody is called the leader. */
    @Test fun aSharedLeadHasNoSign() {
        begin(); sit(patches(9, 8)); assertTrue(said().any { it.startsWith("You") && "leads" in it }); on.shown = patches(9, 9).copy(rev = 900); pass(16); pass(2_500)
        assertFalse("${said()}", said().any { "leads" in it })
    }

    /** What a seat says beside its score is still written there: that somebody left, or owes one. */
    @Test fun theNoteBesideTheScoreIsKept() {
        val p = Points(3, 9, Stuff.COIN, "Pale 3 of 9")
        assertEquals("owes 1", SeatChip(0, "You", "Pale 3 of 9 \u00b7 owes 1", true, p).rest); assertEquals("Left", SeatChip(0, "You", "Left", false, p).rest); assertEquals("", SeatChip(0, "You", "Pale 3 of 9", true, p).rest)
        assertEquals("a seat without a score says all of it", "Pull left", SeatChip(0, "You", "Pull left", true).rest)
    }

    @Test fun roomForEveryNumber() { assertEquals(1, places(Points(3, 4, Stuff.TOKEN))); assertEquals(2, places(Points(3, 13, Stuff.PATCH))); assertEquals(3, places(Points(120, 0, Stuff.COIN))); assertEquals("a debt has its sign", 3, places(Points(-10, 0, Stuff.COIN))) }

    /** Six at a table, on the smallest phone and with large letters: everybody has a number. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun sixSeatsOnTheSmallestPhone() {
        begin(); val six = Trays.table(4, seats = 6, n = 24, pairs = listOf(0 to 0, 1 to 1, 2 to 1, 5 to 0)); sit(six); shot("b-six-small"); assertEquals(6, rule.onAllNodes(hasTestTag("score"), useUnmergedTree = true).fetchSemanticsNodes(false).size)
        on.letters = 1.6f; pass(500); shot("b-six-small-large")
    }

    /** Coordinator, 26 December: "on 320 x 568 dp with letters at 200 % the line under the names is cut". Nothing in a place is cut there, and every number is whole. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun thePlacesAreWholeOnTheSmallestPhoneWithTheLargestLetters() {
        on.letters = 2f; begin(); val wrong = ArrayList<String>()
        val rosewood = byName.getValue("rosewood"); val g = rosewood.game!!
        val owing = rosewood.copy(game = JsonObject(g + ("players" to JsonArray(g.getValue("players").jsonArray.mapIndexed { i, p -> if (i == 0) p else JsonObject(p.jsonObject + ("owes" to JsonPrimitive(1))) }))))
        for ((name, t) in listOf("rosewood" to rosewood, "rosewood-owes" to owing, "rosewood-four" to rose("four").after.let { it.copy(seats = it.seats.orEmpty().mapIndexed { i, s -> s.copy(account = "a$i", online = true) }) }, "homeward" to homes(3, 1, 0, 2), "fourwords" to byName.getValue("fourwords"), "hemline" to patches(12, 8), "twofold" to pairs(3, 4), "beadfall" to byName.getValue("beadfall"))) {
            sit(t); shot("b-largest-$name"); val room = rule.onNodeWithTag("stage", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            for (n in rule.onAllNodes(hasAnyAncestor(hasTestTag("seats")) and SemanticsMatcher("words") { SemanticsActions.GetTextLayoutResult in it.config }, true).fetchSemanticsNodes(false)) {
                val said = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }; val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull() ?: continue
                if ((0 until laid.lineCount).any { laid.isLineEllipsized(it) }) wrong += "$name: \"$said\" is cut"
            }
            for (n in rule.onAllNodes(hasTestTag("score"), useUnmergedTree = true).fetchSemanticsNodes(false)) if (n.boundsInRoot.width < n.size.width - 1 || n.boundsInRoot.height < n.size.height - 1 || n.boundsInRoot.right > room.right) wrong += "$name: a number is cut: ${n.boundsInRoot} of ${n.size}"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** A second touch during the end, and one long after it: the result stands, and "Play again" is not pressed by it. */
    @Test fun twoTouchesDoNotPressWhatComesAfter() {
        begin(); finish(ends.toMap().getValue("boxes-won")); pass(300)
        repeat(2) { rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput { down(center); up() }; pass(30) }
        assertEquals("nothing was sent", emptyList<String>(), on.sent); assertTrue(has("finale"))
    }

    /** Somebody who left stands in the end with the place the service gave them, and never above the winner. */
    @Test fun whoeverLeftIsNeverAboveTheWinner() {
        val t = ends.toMap().getValue("boxes-four"); val g = t.game!!; val r = g.getValue("result").jsonObject; val won = endingOf(t, on.names)!!.lanes.single { it.won }.seat; val gone = (0..3).first { it != won }
        val scores = JsonArray(List(4) { JsonPrimitive(if (it == gone) 30 else if (it == won) 5 else 1) }); val players = JsonArray(g.getValue("players").jsonArray.mapIndexed { i, p -> JsonObject(p.jsonObject + ("out" to JsonPrimitive(i == gone))) })
        val end = endingOf(t.copy(game = JsonObject(g + ("players" to players) + ("result" to JsonObject(r + ("scores" to scores))))), on.names)!!
        assertTrue(end.lanes[gone].left && end.lanes[gone].share < end.lanes[won].share)
    }

    /** No number stands over somebody who never found the word: their eight rows beside the three of the winner looked like a lead. And where Shades sends no points, the cards in the hands are counted, not three noughts. */
    @Test fun theEndNeverShowsANumberThatMisleads() {
        for ((name, t) in ends) for (l in endingOf(t, on.names.take(t.seats!!.size))!!.lanes) assertEquals("$name ${l.name}", l.words != "not found", l.found)
        assertTrue("somebody never found it in one of them", ends.any { (_, t) -> endingOf(t, on.names)!!.lanes.any { !it.found } })
        val shades = ends.first { it.second.kind == "vannam" }.second; val r = shades.game!!.getValue("result").jsonObject
        val end = endingOf(shades.copy(game = JsonObject(shades.game!! + ("result" to JsonObject(r - "scores")))), on.names)!!
        val held = shades.game!!.getValue("players").jsonArray.map { it.jsonObject.getValue("count").toString().toInt() }
        assertEquals(held, end.lanes.map { it.value }); assertTrue(end.lanes.all { "card" in it.words })
    }

    /** "Guest 7, Computer 4 7": a name that ends in a figure is told apart from the number behind it. */
    @Test fun aNameWithAFigureIsToldApartFromItsNumber() {
        val t = ends.toMap().getValue("rose-four-over"); val said = endingOf(t, on.names)!!.facts
        assertTrue("$said", said.none { Regex("Computer 4 \\d").containsMatchIn(it) } && said.any { "Computer 4: " in it })
    }

    /** Beside the board of a tablet there is height for larger numbers; the board gives nothing for it. */
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun thePlacesAreLargerOnATabletAndTheBoardIsNot() {
        begin(); sit(patches(12, 8)); val seat = rule.onNodeWithTag("seats", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the place is ${seat.height}", seat.height >= 66f)
        val board = rule.onNodeWithTag("board", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot; assertTrue("the board is ${board.height}", board.height >= 600f)
    }

    /** What the scene needs and the table does not say: then there is no scene, and nothing falls over. */
    @Test fun aTableWithoutAResultHasNoScene() {
        val t = ends.toMap().getValue("boxes-won"); assertEquals(null, endingOf(t.copy(game = null), on.names)); assertEquals(null, endingOf(t.copy(game = JsonObject(t.game!! - "result")), on.names)); assertEquals(null, endingOf(t.copy(game = JsonObject(t.game!! - "players")), on.names)); assertEquals(null, endingOf(t.copy(plays = "another"), on.names))
        for ((name, x) in ends) endingOf(x.copy(game = JsonObject(x.game!! - "edges" - "boxes" - "cells" - "cloths" - "gold" - "lying")), on.names).let { assertTrue(name, it != null) }
    }
}
