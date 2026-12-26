package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Room as Table
import app.relay.games.BASE
import app.relay.games.ClockNow
import app.relay.games.WHOLE
import app.relay.games.ints
import app.relay.games.nearestFree
import app.relay.games.objs
import app.relay.games.rose
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlin.math.ceil
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The owner's rule for three, two and one (26 December): the countdown never disturbs the hand and the eye of whoever plays. Nothing of it lies on the
 * board, the cards, the letters, the keys, the dice or the words one needs; no touch is caught, and nothing one can touch moves.
 */
@RunWith(RobolectricTestRunner::class)
class LastSecondsTest {
    @get:Rule val rule = createComposeRule()
    private val on = Moment()

    private fun begin(still: Boolean = false) {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false; on.still = still
        rule.setContent { on.Page() }
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun sit(t: Table) { on.clock = null; on.shown = null; pass(100); on.shown = t; repeat(12) { pass(500) }; on.sent.clear() }
    private fun start(left: Long, mine: Boolean = true) { on.clock = ClockNow(30_000, left, mine, if (mine) "You" else "Contact"); rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
    private fun look(name: String): Bitmap { captureScreenRoboImage("build/shots/last/$name.png"); return BitmapFactory.decodeFile("build/shots/last/$name.png") }
    private fun box(tag: String) = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(false).firstOrNull()?.boundsInRoot
    /** What one needs for a move: the board with all that lies on it, the keys below it, and the words of the table. */
    private fun needed(): Map<String, Rect> = buildMap {
        box("board")?.let { put("the board", it) }; box("controls")?.takeIf { it.height > 0f }?.let { put("the keys", it) }
        rule.onAllNodes(hasAnyAncestor(hasTestTag("status")) and SemanticsMatcher("words") { SemanticsProperties.Text in it.config }, useUnmergedTree = true).fetchSemanticsNodes(false).firstOrNull()?.takeIf { it.boundsInRoot.width > 0f }?.let { put("the words", it.boundsInRoot) }
    }
    private fun targets() = rule.onAllNodes(SemanticsMatcher("can be touched") { it.config.getOrNull(SemanticsActions.OnClick) != null }, useUnmergedTree = true).fetchSemanticsNodes(false).map { (it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text }).joinToString().filter { c -> !c.isDigit() } to it.boundsInRoot }

    private fun games(people: Int): List<Pair<String, Table>> { on.inCall = people > 0; if (people > 0) on.people = people; return Moment.games }

    /** How much of the outline of [r], two points outside it and where the [thread] does not lie, differs strongly between two pictures, from 0 to 1: a light that is cut there stands as a box round the words. */
    private fun cut(r: Rect, thread: Rect, x: IntArray, y: IntArray, w: Int, h: Int): Float {
        fun far(i: Int): Int { val a = x[i]; val b = y[i]; return listOf(16, 8, 0).maxOf { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) } }
        val left = floor(r.left).toInt() - 2; val right = ceil(r.right).toInt() + 1; val top = floor(r.top).toInt() - 2; val foot = ceil(r.bottom).toInt() + 1
        val line = (left..right).flatMap { listOf(it to top, it to foot) } + (top..foot).flatMap { listOf(left to it, right to it) }
        val on = line.filter { (a, b) -> a in 0 until w && b in 0 until h && !thread.contains(Offset(a.toFloat(), b.toFloat())) }
        return on.count { (a, b) -> far(b * w + a) > 40 }.toFloat() / on.size.coerceAtLeast(1)
    }

    /** Before the blow, on it and after it, for three, two and one; the very end too. In ms that are left. */
    private val moments = listOf(2_960L, 2_840L, 2_500L, 1_860L, 1_600L, 1_060L, 890L, 700L, 60L)

    /**
     * Two times the same game at the same moment of its life: once with these last seconds, once with a long time left. All other movement is the same in both, so
     * whatever differs is the countdown. On what is needed for a move not one point may differ; outside it the countdown has to be seen.
     */
    private fun free(name: String, people: Int, tables: List<Pair<String, Table>>? = null, mine: Boolean = true, turned: Boolean = false) {
        val wrong = ArrayList<String>()
        for ((i, one) in games(people).let { tables ?: it }.withIndex()) {
            val (game, t) = one; on.dark = ((i + people / 2) % 2 == 1) != turned
            fun run(left: Long, part: String): Pair<List<Bitmap>, List<Any>> { sit(t); start(left, mine); var at = left; val places = ArrayList<Any>(); val seen = moments.map { m -> val to = left - 4_000 + m; pass(at - to); at = to; places.add(targets()); look("$name-$game-$part-$m") }; return seen to places }
            val (calm, stood) = run(24_000, "calm"); val zones = needed(); val (last, stand) = run(4_000, "last")
            for ((k, ms) in moments.withIndex()) {
                if (stood[k] != stand[k]) wrong += "$game at $ms: a target has moved: ${(stood[k] as List<*>).zip(stand[k] as List<*>).firstOrNull { it.first != it.second }}"
                val a = calm[k]; val b = last[k]; val w = a.width; val h = a.height
                val x = IntArray(w * h); val y = IntArray(w * h); a.getPixels(x, 0, w, 0, 0, w, h); b.getPixels(y, 0, w, 0, 0, w, h)
                for ((what, r) in zones) {
                    var off = 0; var where = ""
                    for (yy in floor(r.top).toInt().coerceAtLeast(0) until ceil(r.bottom).toInt().coerceAtMost(h)) for (xx in floor(r.left).toInt().coerceAtLeast(0) until ceil(r.right).toInt().coerceAtMost(w)) if (x[yy * w + xx] != y[yy * w + xx]) { if (off++ == 0) where = "$xx, $yy in $r" }
                    if (off > 0) wrong += "$game at $ms: $what: $off points, the first at $where"
                }
                if (ms == 1_060L) for ((what, r) in zones) if (what != "the board") { val part = cut(r, zones.getValue("the board").inflate(12f * rule.density.density), x, y, w, h); if (part > 0.12f) wrong += "$game at $ms: the light is cut round $what: $part" }
                val seen = x.indices.count { x[it] != y[it] }.toFloat() / x.size
                if (seen < 0.004f) wrong += "$game at $ms: hardly anything is seen of it: $seen"
            }
            for (k in moments.indices) { java.io.File("build/shots/last/$name-$game-calm-${moments[k]}.png").delete(); if (moments[k] !in setOf(2_840L, 1_600L, 890L)) java.io.File("build/shots/last/$name-$game-last-${moments[k]}.png").delete() }
        }
        assertEquals("$name, $people in a call", emptyList<String>(), wrong)
    }

    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGame() { begin(); free("phone", 0) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameInACallOfTwo() { begin(); free("call", 2) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameInACallOfFour() { begin(); free("call4", 4) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameInTheOtherLight() { begin(); free("turned", 0, turned = true) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameInACallInTheOtherLight() { begin(); free("turned-call", 2, turned = true) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameOfThreeToSix() { begin(); free("full", 0, Moment.full) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameOfThreeToSixInACall() { begin(); free("full-call3", 3, Moment.full.take(1)); free("full-call4", 4, Moment.full.drop(1).take(1)); free("full-call6", 6, Moment.full.drop(2)) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nothingLiesOnTheGameOfThreeToSixOnTheSmallestPhone() { begin(); free("full-small", 0, Moment.full) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameOfWhoWatches() { begin(); free("theirs", 0, mine = false) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nothingLiesOnTheGameOnTheSmallestPhone() { begin(); free("small", 0) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nothingLiesOnTheGameInACallOnTheSmallestPhone() { begin(); free("small-call", 2) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun nothingLiesOnTheGameLyingDown() { begin(); free("land", 0) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun nothingLiesOnTheGameInACallLyingDown() { begin(); free("land-call", 2) }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun nothingLiesOnTheGameOnATablet() { begin(); free("tablet", 0) }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun nothingLiesOnTheGameInACallOnATablet() { begin(); free("tablet-call", 2) }
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun nothingLiesOnTheGameOnATabletLyingDown() { begin(); free("wide", 0) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameWithTheLargestLetters() { on.letters = 2f; begin(); free("largest", 0) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun nothingLiesOnTheGameInACallWithTheLargestLetters() { on.letters = 2f; begin(); free("largest-call", 2) }

    // ---- the hand

    private fun said(): List<String> = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false)
        .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { x -> x.text } }
        .filter { "seconds" !in it && "Time is up" !in it && !it.startsWith("00:0") }

    /** The same three touches with much time left and in the last three seconds do the same: what is sent, and what stands on the page after each. */
    private fun touches(name: String, people: Int) {
        val wrong = ArrayList<String>()
        for ((game, t) in games(people)) {
            fun hand(left: Long): List<Any> {
                sit(t); start(left + 400); pass(400)
                return listOf(0.5f to 0.5f, 0.3f to 0.34f, 0.7f to 0.66f).map { (x, y) ->
                    rule.onNodeWithTag("board", useUnmergedTree = true).performTouchInput { down(Offset(width * x, height * y)); up() }
                    pass(32); on.sent.toList() to said()
                }
            }
            val calm = hand(10_000)
            for (left in listOf(2_900L, 1_500L, 200L)) { val now = hand(left); if (now != calm) { val k = now.indices.first { now[it] != calm[it] }; wrong += "$game at $left, touch ${k + 1}: ${now[k]} and not ${calm[k]}" } }
        }
        assertEquals("$name, $people in a call", emptyList<String>(), wrong)
    }

    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSeconds() { begin(); touches("phone", 0) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOfACall() { begin(); touches("call", 2) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOnTheSmallestPhone() { begin(); touches("small", 0) }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOfACallOnTheSmallestPhone() { begin(); touches("small-call", 2) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsLyingDown() { begin(); touches("land", 0) }
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOfACallLyingDown() { begin(); touches("land-call", 2) }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOnATablet() { begin(); touches("tablet", 0) }
    @Config(qualifiers = "w800dp-h1280dp-mdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOfACallOnATablet() { begin(); touches("tablet-call", 2) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsWithTheLargestLetters() { on.letters = 2f; begin(); touches("largest", 0) }
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aTouchDoesTheSameInTheLastSecondsOfACallWithTheLargestLetters() { on.letters = 2f; begin(); touches("largest-call", 2) }

    /** Rosewood: the striker is taken at 2.9 seconds, pulled through three, two and one, and let go at 0.2: the shot is the one it would have been with time to spare. */
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun aWholePullThroughTheLastThreeSeconds() {
        begin(); val place = nearestFree(rose("middle").view.objs("legal")[0].ints("free"), 0f)
        for (people in listOf(0, 2)) {
            fun shot(left: Long): String {
                sit(games(people).toMap().getValue("rosewood")); start(left + 100); pass(100)
                val board = rule.onNodeWithTag("rosewood", useUnmergedTree = true)
                board.performTouchInput { val k = width / (2 * WHOLE); down(Offset(width / 2f + place * k, height / 2f + BASE * k)) }
                for (step in 1..9) { pass(300); board.performTouchInput { moveBy(Offset(-2f * density, 11f * density)) } }
                board.performTouchInput { up() }; pass(32)
                return on.sent.single()
            }
            assertEquals("$people in a call", shot(12_900), shot(2_900))
        }
    }

    /** Movement switched off: the number changes in its place and the rim shortens, once a second. Between two seconds nothing at all changes. */
    @Config(qualifiers = "w384dp-h800dp-xhdpi") @Test fun withoutMovementOnlyTheSecondsChange() {
        begin(still = true)
        for ((game, t) in games(0)) {
            sit(t); start(3_990); var at = 3_990L
            fun to(left: Long) { while (at - left > 16) { pass(16); at -= 16 } }
            for (n in 3 downTo 1) {
                to(n * 1000L - 100); val a = look("still-$game-$n"); to(n * 1000L - 850); val b = look("still-$game-$n-b")
                assertTrue("$game: something moves within second $n", a.sameAs(b)); java.io.File("build/shots/last/still-$game-$n-b.png").delete()
            }
        }
    }
}
