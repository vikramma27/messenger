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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import app.relay.games.TurnStrip
import app.relay.games.Twofold
import app.relay.games.burnsFrom
import app.relay.games.heart
import app.relay.games.lands
import app.relay.games.rememberReel
import app.relay.games.roomCardsOf
import app.relay.games.rose
import app.relay.games.strikeAlpha
import app.relay.games.strikeScale
import app.relay.ui.AppTheme
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import app.relay.ui.gameName
import com.github.takahirom.roborazzi.captureScreenRoboImage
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

/** The page of a game around hand-written tables, for the great moments: every game, with a clock, in a call, still or moving, on a stopped clock. */
internal class Moment {
    val names = listOf("You", "Contact", "Guest", "Computer 4", "Player 5", "Player 6")
    var shown by mutableStateOf<Table?>(null)
    var dark by mutableStateOf(false)
    var still by mutableStateOf(false)
    var letters by mutableStateOf(1f)
    var inCall by mutableStateOf(false)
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
            val grown = remember { mutableStateOf<String?>(null) }
            val call = remember {
                Call("c", "chat", false, true, "a0", "Contact", null, 0, true).apply {
                    stage = CallStage.ON; camera = true
                    seats += CallSeat("a1", "Contact", null).apply { device = 1; place = Place.ON; camera = true; picture = "a1"; level = 0.5f }
                }
            }
            val ui = if (inCall) CallRoomUi(setOf("a0", "a1"), grown, { cards, wide, m -> CallRoom(call, Me("a0", "Local User", null) { "a0" }, cards, wide, grown, RoomActs(), m) }) { true } else null
            val cards = remember(t.id) { mutableStateOf<List<SeatChip>>(emptyList()) }
            val reel = rememberReel(t)
            CompositionLocalProvider(
                LocalHaptics provides false, LocalTurnClock provides clock, LocalTurnMark provides mark, LocalTurnSeconds provides (if (clock != null) 30 else 0), LocalReel provides reel,
                LocalCallRoom provides ui, LocalFilm provides film, LocalRoomCards provides cards,
            ) {
                val who = names.take(t.seats!!.size)
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar(gameName(t.kind), {})
                    if (t.status == "playing") TurnStrip(t, who, true, false, {}, {}, {}, {})
                    Box(Modifier.weight(1f)) {
                        TableWithRoom(ui, roomCardsOf(t, who, cards.value, reel.playing), t.kind, false) {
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
    private fun shot(name: String) = captureScreenRoboImage("build/shots/moments/$name.png")
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
    private fun said(): List<String> = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false)
        .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text } }

    // ---- A. the last seconds

    /** Starts the clock with [left] ms on it; afterwards [to] waits until so much is left. */
    private var at = 0L
    private fun start(left: Long, mine: Boolean = true, total: Long = 30_000) { on.clock = ClockNow(total, left, mine, if (mine) "You" else "Contact"); rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); at = left }
    private fun to(left: Long) { pass(at - left); at = left }

    private val film = listOf(
        "1-thread" to 7_000L, "2-heart" to 4_940L, "3-falls" to 2_930L, "4-three" to 3_000L - lands(3) - 40, "5-two" to 2_000L - lands(2) - 40, "6-one" to 1_000L - lands(1) - 40,
        "7-breath" to 300L, "8-snap" to -110L, "9-time" to -420L, "a-light" to -1_040L,
    )
    private fun burn(prefix: String, games: List<Pair<String, Table>>, mine: Boolean = true, moments: Set<Char> = "1234567 89a".toSet(), night: (Int) -> Boolean = { it % 2 == 1 }) = games.forEachIndexed { i, (name, t) ->
        on.dark = night(i); sit(t); start(7_400, mine)
        for ((what, left) in film) if (what[0] in moments) { to(left); shot("a-$prefix-$name-$what") }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theLastSecondsOfEveryGame() { begin(); burn("phone", Moment.games) }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun whoWatchesSeesThemSmaller() { begin(); burn("theirs", Moment.games.filter { it.first in setOf("homeward", "rosewood", "shades") }, false, "2459".toSet()) }

    @Test fun theThreadIsLaidInTheLastThird() {
        assertEquals(listOf(6_000L, 6_000L, 10_000L, 20_000L), listOf(10_000L, 15_000L, 30_000L, 60_000L).map { burnsFrom(it) })
    }

    /** The rule of the owner: the game must be seen. A numeral that hides something is gone before half a second is over. */
    @Test fun aNumeralHidesNothingForLong() {
        for (n in 1..3) {
            assertTrue("$n strikes in from above", strikeScale(n, 0, true) > 2f)
            assertEquals("$n stands when it has landed", 1f, strikeScale(n, lands(n) + 200, true), 0.03f)
            assertTrue("$n is seen at all", strikeAlpha(200) == 1f)
            for (f in 450L..1000L step 10) assertTrue("$n is nearly transparent after $f ms", strikeAlpha(f) <= 0.1f)
        }
        assertTrue("each falls faster", lands(1) < lands(2) && lands(2) < lands(3))
        assertEquals("no beat before the last five seconds", 0f, heart(5_001), 0f)
        val peaks = (5 downTo 1).map { n -> (0L..999L).maxOf { heart(n * 1000L - it) } }
        assertEquals("each second beats harder: $peaks", peaks.sorted(), peaks)
    }

    /** What strikes the board never takes a touch: a bead can be dropped while the three stands over it. */
    @Test fun aTouchGoesThroughTheNumeral() {
        begin(); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(3_000 - lands(3) - 60)
        assertTrue("the three stands there", has("strike-3"))
        rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput { down(center); up() }
        pass(50)
        assertTrue("the touch reached the board: ${on.sent}", on.sent.any { "drop" in it })
    }

    /** A move in the last second ends all of it at once, and the new turn inherits nothing. */
    @Test fun aMoveInTheLastSecondEndsItAll() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(600); assertTrue(has("strike-1") && has("room-light"))
        on.mark = TurnMark(2, 0); start(32_000, mine = false)
        assertFalse("no numeral is left", has("strike-1")); assertFalse("and no \"Time!\"", has("time-up"))
        pass(200); assertTrue("the thread mends", has("burning")); shot("a-mends")
        pass(600); assertFalse("then all is quiet", has("burning") || has("room-light"))
    }

    /** The time is up, and the service passes the turn on at once: "Time!" is seen to its end, and the next clock stands full beneath it. */
    @Test fun timeUpIsSeenAlsoWhenTheNextTurnHasBegun() {
        begin(); on.mark = TurnMark(1, 0); sit(Moment.games.toMap().getValue("beadfall")); start(7_400)
        to(-60); on.mark = TurnMark(2, 1); start(32_000, mine = false)
        pass(300); assertTrue("it is stamped", has("time-up")); assertFalse("nothing burns", has("strike-3"))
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

    /** Without movement: one large quiet numeral for each second, a clear "Time!", and nothing shakes. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun stillItIsPlain() {
        begin(still = true); sit(Moment.games.toMap().getValue("homeward")); start(7_400)
        for ((what, left) in listOf("thread" to 6_500L, "three" to 2_500L, "one" to 500L, "time" to -500L)) { to(left); shot("a-still-$what") }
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
}
