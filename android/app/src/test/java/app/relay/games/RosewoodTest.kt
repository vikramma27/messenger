package app.relay.games

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Duel
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Button
import app.relay.ui.LocalHaptics
import app.relay.ui.TopBar
import app.relay.ui.Ui
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import app.relay.core.Room as Table

/** The board of Rosewood: how it looks (pictures in build/shots/boards), and that each touch sends what the hand meant. */
@RunWith(RobolectricTestRunner::class)
class RosewoodTest {
    @get:Rule val rule = createComposeRule()

    private var shown by mutableStateOf<Table?>(null)
    private var dark by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var inCall by mutableStateOf(false)
    private val room = CallRoomUi(emptySet(), mutableStateOf(null), { _, _, _ -> })
    private var hints by mutableStateOf(false)
    private var signs by mutableStateOf<Map<Int, Sign>>(emptyMap())
    private var clock by mutableStateOf<ClockNow?>(null)
    private val sent = ArrayList<JsonObject>()
    private val heard = ArrayList<Pair<Long, Int>>()

    private fun namesOf(t: Table) = List(t.seats?.size ?: 2) { if (it == t.you) "You" else listOf("Host", "Contact", "Guest", "Player")[it] }

    @Composable
    private fun Stage(still: Boolean) {
        val t = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(
                LocalHaptics provides false, LocalSigns provides signs, LocalTurnClock provides clock, LocalCallRoom provides room.takeIf { inCall },
                LocalTell provides { what, v -> if (what == "flick") heard += rule.mainClock.currentTime to v },
            ) {
                Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
                    TopBar("Rosewood", {})
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Rosewood(t, namesOf(t), busy, { sent += it }, {
                            if (t.status == "done") Column(Modifier.fillMaxWidth().testTag("result"), Arrangement.spacedBy(androidx.compose.ui.unit.Dp(8f))) {
                                if (t.seats?.size == 2) EndScore(t, "Contact", Duel("a1", "carrom", 4, 2, 0, "wldwlw").score())
                                Button("Play again") {}
                            }
                        }, hints)
                    }
                }
            }
        }
    }

    private fun moving() { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.mainClock.autoAdvance = false }
    /** What was just changed must be told to the page before time goes on: this clock moves only when it is told to. */
    private fun told() { rule.runOnUiThread { Snapshot.sendApplyNotifications() }; rule.waitForIdle() }
    private fun pass(ms: Long) { told(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    /** Shows a table from its beginning. */
    private fun open(t: Table, isDark: Boolean = false) {
        shown = null; if (rule.mainClock.autoAdvance) rule.waitForIdle() else pass(100)
        dark = isDark; shown = t
        if (rule.mainClock.autoAdvance) rule.waitForIdle() else { told(); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
    }
    private fun picture(name: String) = captureScreenRoboImage("build/shots/boards/rose-$name.png")
    private fun has(m: SemanticsMatcher) = rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
    private fun sees(words: String) = has(hasText(words, substring = true) or hasContentDescription(words, substring = true))
    private fun everything() = rule.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
    private fun press(name: String) {
        val m = SemanticsMatcher("can be pressed") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null } and (hasText(name) or hasContentDescription(name))
        val n = rule.onAllNodes(m).fetchSemanticsNodes(false)
        assertTrue("nothing to press: $name among ${everything()}", n.isNotEmpty())
        rule.runOnUiThread { n.first().config[SemanticsActions.OnClick].action?.invoke() }
        settle()
    }
    private fun settle() { if (rule.mainClock.autoAdvance) rule.waitForIdle() else pass(50) }
    private fun shots() = rule.onNodeWithTag("rosewood").fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    // ---- how it looks

    private fun shoot(prefix: String, list: List<String>, themes: List<Boolean> = listOf(false, true)) {
        rule.setContent { Stage(true) }
        for (n in list) for (d in themes) { open(rose(n).after, d); picture("$prefix-$n${if (d) "-dark" else ""}") }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() = shoot("phone", listOf("start-2", "start-4", "middle", "far-side", "theirs", "foul", "owes", "queen", "covered", "few-shots", "four", "won", "lost", "draw", "four-over", "left"))

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun onASmallPhoneTheFinishedBoardIsFree() {
        shoot("small", listOf("middle", "four", "won"))
        // The two cards of the end lay on the board, and the sentence on the banner ended in dots.
        val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        for (n in rule.onAllNodes(hasText("All nine are in, and the queen is covered."), useUnmergedTree = true).fetchSemanticsNodes(false)) n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
        assertTrue("the sentence is there", laid.isNotEmpty())
        assertTrue("the sentence is whole", laid.none { l -> (0 until l.lineCount).any { l.isLineEllipsized(it) } })
        fun at(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val banner = rule.onAllNodes(hasText("You won", substring = true)).fetchSemanticsNodes().single().boundsInRoot
        assertTrue("the board ${at("lying")} is free of $banner and ${at("result")}", !at("lying").overlaps(at("result")) && !at("lying").overlaps(banner))
    }

    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun lyingDown() = shoot("land", listOf("middle", "four", "lost"))

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = shoot("tablet", listOf("middle", "four-over"))

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = shoot("large", listOf("middle", "owes", "four"), listOf(false))

    /** Every note, sentence and key of every scene is there to its end, also inside a call and while a coin is chosen. */
    private fun nothingIsCut() {
        rule.setContent { Stage(true) }
        val cut = ArrayList<String>()
        fun look(where: String) {
            val texts = rule.onAllNodes(SemanticsMatcher("a text") { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }, useUnmergedTree = true).fetchSemanticsNodes(false)
            val smaller = rule.onAllNodes(hasAnyAncestor(hasTestTag("status")), useUnmergedTree = true).fetchSemanticsNodes(false).map { it.id } // its letters get smaller, down to seven tenths, before a word is cut
            for (n in texts) {
                val laid = mutableListOf<TextLayoutResult>()
                rule.runOnUiThread { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laid) }
                for (full in laid) {
                    val i = full.layoutInput
                    val l = if (n.id !in smaller) full else TextMeasurer(i.fontFamilyResolver, i.density, i.layoutDirection).measure(i.text, i.style.copy(fontSize = i.style.fontSize * 0.7f), i.overflow, i.softWrap, i.maxLines, constraints = i.constraints)
                    if (l.didOverflowHeight || (0 until l.lineCount).any { l.isLineEllipsized(it) }) cut += "$where: ${l.layoutInput.text}"
                }
            }
        }
        for (c in listOf(false, true)) for (n in listOf("start-2", "middle", "theirs", "queen", "covered", "covered-by-other", "foul", "owes", "few-shots", "four", "left", "powder")) {
            inCall = c
            open(rose(n).after)
            val where = "$n${if (c) " in a call" else ""}"
            look(where)
            if (rule.onAllNodes(hasText("Aim at") and SemanticsMatcher("open") { SemanticsProperties.Disabled !in it.config }).fetchSemanticsNodes(false).isNotEmpty()) { press("Aim at"); look("$where, a coin chosen"); if (n == "middle") picture("chosen-${if (c) "call" else "alone"}-${app.resources.configuration.screenWidthDp}-${app.resources.configuration.fontScale}"); press("Cancel") }
            if (n == "queen" && c) picture("words-call-${app.resources.configuration.screenWidthDp}-${app.resources.configuration.fontScale}")
            if (n == "middle") { press("Powder"); look("$where, powdered"); press("Powdered") }
        }
        assertTrue(cut.joinToString("\n"), cut.isEmpty())
    }
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun nothingIsCutOnTheSmallestPhone() = nothingIsCut()
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.3f) @Test fun nothingIsCutWithLargerText() = nothingIsCut()
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun nothingIsCutWithTheLargestText() = nothingIsCut()
    @Config(qualifiers = "w740dp-h360dp-xhdpi") @Test fun nothingIsCutLyingDown() = nothingIsCut()

    /** The hand at work: sliding, pulling softly and hard, with the short line and the long one, aiming with the keys, and the aim of somebody else. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun theHand() {
        moving()
        rule.setContent { Stage(false) }
        for (d in listOf(false, true)) {
            val dir = if (d) "-dark" else ""
            hints = false
            rested("middle", d)
            val board = rule.onNodeWithTag("rosewood")
            board.performTouchInput { down(line(0f)); moveBy(Offset(dp(22f), 0f)); moveBy(Offset(dp(20f), 0f)) }
            pass(50); picture("hand-slide$dir")
            board.performTouchInput { moveBy(Offset(0f, dp(40f))); moveBy(Offset(dp(-8f), dp(30f))) }
            pass(50); picture("hand-pull$dir")
            hints = true
            board.performTouchInput { moveBy(Offset(dp(-22f), dp(70f))) }
            pass(50); picture("hand-pull-hints$dir")
            board.performTouchInput { cancel() }
            pass(100)
            press("Aim at"); picture("aim-at$dir")
            hints = false
            // Somebody else aims.
            rested("theirs", d)
            signs = mapOf(1 to Sign("flick", flickCode(5000f, -0.35f, 0.93f, 0.8f), signNow()))
            pass(700); picture("their-aim$dir")
            signs = emptyMap()
        }
    }
    private fun TouchInjectionScope.dp(v: Float) = v * density
    /** A place on my line, in the board's units from its middle. */
    private fun TouchInjectionScope.line(place: Float, up: Float = 0f) = Offset(width / 2f + place * width / (2 * WHOLE), height / 2f + (BASE - up) * width / (2 * WHOLE))
    /** Opens a table and lets its act play to the end. */
    private fun rested(name: String, d: Boolean = false, change: (Table) -> Table = { it }) { open(change(rose(name).after), d); repeat(16) { pass(500) } }

    /** Moments half way: the opening, a shot at its hardest, coins falling into the net, a coin coming back, the thread round the queen, powder, the lamp. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        moving()
        rule.setContent { Stage(false) }
        open(rose("theirs").after); repeat(3) { pass(500) } // the first frames only load fonts and measure
        fun at(name: String, t: Table, vararg ms: Long, d: Boolean = false) {
            open(t, d); var now = 0L
            ms.forEachIndexed { i, m -> pass(m - now); now = m; picture("moment-$name-${i + 1}") }
        }
        at("opening", rose("start-2").after, 800, 1300, 1700, 2100, 2900)
        at("opening-dark", rose("start-4").after, 1650, 2000, d = true)
        rose("two-in").after.let { t -> val p = RosePlan.of(t); at("two-in", t, 500, p.goAt + 60, p.goAt + 400, (p.goAt + p.restAt) / 2, p.restAt + 300) }
        rose("foul").after.let { t -> val p = RosePlan.of(t); at("foul", t, p.restAt - 100, p.length - 300, p.length + 300) }
        rose("covered").after.let { t -> val p = RosePlan.of(t); at("covered", t, p.goAt + 120, p.tieAt + 350, p.tieAt + 700, p.length + 700) }
        rose("powder").after.let { t -> val p = RosePlan.of(t); at("powder", t, 250, 560, p.goAt + 300, p.goAt + 1200) }
        rose("four").after.let { t -> val p = RosePlan.of(t); at("four", t, 500, p.goAt + 200, d = true) }
        rose("won").after.let { t -> val p = RosePlan.of(t); at("won", t, p.overAt + 450, p.length + 500, p.length + 2400) }
        rose("lost").after.let { t -> val p = RosePlan.of(t); at("lost", t, p.overAt + 600, p.length + 2400, d = true) }
    }

    /** Coins in a row and hard blows, by day and by night, mine and somebody else's, on the smallest phone too. */
    private fun runs(prefix: String, d: Boolean) {
        moving()
        rule.setContent { Stage(false) }
        open(rose("theirs").after); repeat(3) { pass(500) }
        for (name in listOf("run-2", "run-3-by-other", "run-5")) {
            val t = rose(name).after; val p = RosePlan.of(t)
            open(t, d); var now = 0L
            for ((i, m) in listOf(p.goAt - 40, p.hitAt + 90, p.runAt + 130, p.runAt + 420, p.runAt + 760, p.length + 700).withIndex()) { pass(m - now); now = m; picture("$prefix-$name-${i + 1}") }
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun coinsInARow() = runs("row", false)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun coinsInARowOnTheSmallestPhone() = runs("row-small", true)

    /** The bar at half and at full force, where there is hardly any room for it. */
    private fun bars(name: String) = ready {
        val board = rule.onNodeWithTag("rosewood")
        board.performTouchInput { down(line(placeOf())); moveBy(Offset(0f, dp(24f))); moveBy(Offset(0f, dp(24f))) }
        pass(50); picture("bar-$name-half"); assertTrue(forceShows())
        board.performTouchInput { moveBy(Offset(0f, dp(170f))) }
        pass(50); picture("bar-$name-full"); assertTrue(forceShows())
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theBarOnTheSmallestPhone() = bars("small")
    @Config(qualifiers = "w740dp-h360dp-xhdpi") @Test fun theBarLyingDown() = bars("lying")

    private fun forceShows() = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("force"), true).fetchSemanticsNodes(false).isNotEmpty()

    /** The bar goes with the finger, says the number that is sent, and stands on the side the hand is not on. */
    @Test fun theBarSaysWhatIsSent() = ready {
        fun number() = rule.onAllNodes(hasAnyAncestor(hasTestTag("force")), true).fetchSemanticsNodes(false).flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.mapNotNull { it.text.toIntOrNull() }.singleOrNull()
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(20f))); moveBy(Offset(0f, dp(30f))) }
        assertTrue("there", forceShows())
        val soft = number()
        touch { moveBy(Offset(0f, dp(45f))) }
        val hard = number()
        assertTrue("$soft $hard", soft != null && hard != null && soft in 1..60 && hard > soft + 10)
        touch { up() }
        assertEquals("what stood there is what is sent", hard, sent.single().int("power"))
    }

    /** A blow never moves what a finger touches, only the picture; without movement not even that. */
    @Test fun aRunIsToldInWordsAndCanBeSkipped() {
        moving()
        rule.setContent { Stage(false) }
        open(rose("run-5").after); pass(300)
        rule.onNodeWithTag("rosewood").performTouchInput { down(center); up() }
        pass(400)
        assertTrue(everything().filter { it.length > 12 }.toString(), sees("in a row"))
        assertTrue("the hand is free again", has(androidx.compose.ui.test.hasTestTag("striker")))
    }

    /** The rooms of the stage stay where they are while the turn goes round. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun nothingOnTheStageMoves() {
        moving()
        rule.setContent { Stage(false) }
        var first: List<androidx.compose.ui.geometry.Rect>? = null
        for (n in listOf("middle", "theirs", "queen", "owes", "few-shots", "covered")) for (ms in listOf(0L, 400L, 9000L)) {
            if (ms == 0L) open(rose(n).after) else pass(ms)
            val now = listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
            if (first == null) first = now else assertEquals("$n at $ms ms", first, now)
        }
        press("Aim at")
        assertEquals("aiming with the keys", first, listOf("board", "controls", "status").map { rule.onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot })
    }

    // ---- the hand sends what it means

    private fun ready(name: String = "middle", hand: () -> Unit) { moving(); rule.setContent { Stage(false) }; rested(name); sent.clear(); heard.clear(); hand() }
    private fun touch(what: TouchInjectionScope.() -> Unit) { rule.onNodeWithTag("rosewood").performTouchInput(what); pass(50) }
    private fun placeOf(name: String = "middle") = nearestFree(rose(name).view.objs("legal")[0].ints("free"), 0f)

    @Test fun pulledBackAndLetGoTheStrikerIsShot() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(200f))); up() }
        val a = sent.single()
        assertEquals("shoot", a.str("type")); assertEquals(0, a.int("dx")); assertEquals(LONGEST, a.int("dy")); assertEquals("as far as it goes is as hard as it can be", 100, a.int("power"))
        assertEquals(placeOf(), a.int("place").toFloat(), 1f)
        assertFalse("powder" in a)
        assertTrue(sees("The striker is on its way"))
    }

    @Test fun pulledToTheLeftItGoesToTheRight() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(dp(-40f), dp(20f))); up() }
        val a = sent.single()
        assertTrue("$a", a.int("dx") > 0 && a.int("dy") > 0)
        assertEquals("the way it is pulled is the way it goes", 40f / 50f, a.int("dx").toFloat() / a.int("dy"), 0.05f)
        assertTrue("$a", a.int("power") in 1..99)
    }

    @Test fun neverWiderThanTheArrows() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(20f))); moveBy(Offset(dp(120f), dp(0f))); up() }
        val a = sent.single()
        assertTrue("$a", a.int("dx") < 0 && abs(a.int("dx")) <= WIDEST * a.int("dy"))
    }

    @Test fun pulledBackToTheStartIsNoShot() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(40f))); moveBy(Offset(0f, dp(40f))); moveBy(Offset(0f, dp(-75f))); up() }
        assertTrue("$sent", sent.isEmpty())
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(60f))); moveBy(Offset(0f, dp(-120f))); up() }
        assertTrue("forwards it is not pulled: $sent", sent.isEmpty())
        assertTrue(sees("Slide the striker, pull back, let go."))
    }

    @Test fun aTouchTheSystemTakesAwayIsNoShot() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(40f))); moveBy(Offset(0f, dp(60f))) }
        assertTrue(sees("Let go to shoot"))
        touch { cancel() }
        assertTrue("$sent", sent.isEmpty())
        assertFalse(sees("Let go to shoot"))
    }

    /** One shot after the other at one table, as the answers of the service come in: the hand is there for each of them. */
    @Test fun theHandIsThereForEveryShot() = ready {
        for (n in 1..4) {
            touch { down(line(placeOf())); moveBy(Offset(dp(4f), dp(30f))); moveBy(Offset(0f, dp(60f))) }
            assertTrue("$n: ${everything()}", sees("Let go to shoot"))
            touch { up() }
            assertEquals("$n", n, sent.size)
            busy = true; pass(120)
            assertTrue("$n: ${everything()}", sees("The striker is on its way."))
            shown = shown!!.copy(rev = shown!!.rev + 1, events = if (n == 2) rose("again").events else emptyList()); if (n % 2 == 0) pass(16); busy = false
            repeat(16) { pass(500) }
            assertTrue("$n: ${everything()}", sees("Your turn"))
        }
    }

    @Test fun slidingIsNoShotAndTheStrikerStaysThere() = ready {
        touch { down(line(placeOf())); moveBy(Offset(dp(10f), 0f)); moveBy(Offset(dp(30f), 0f)) }
        assertTrue(sees("Slide the striker along the line."))
        touch { up() }
        assertTrue("$sent", sent.isEmpty())
        val at = place()
        assertTrue("it went to the right: $at", at > 0.5f)
        // and from there it is shot, in one more touch
        touch { down(line(at * 2 * LINE_REACH - LINE_REACH)); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))); up() }
        assertEquals(at * 2 * LINE_REACH - LINE_REACH, sent.single().int("place").toFloat(), 30f)
    }

    @Test fun slidAndPulledInOneTouch() = ready {
        touch { down(line(placeOf())); moveBy(Offset(dp(20f), 0f)); moveBy(Offset(dp(20f), 0f)); moveBy(Offset(0f, dp(40f))); moveBy(Offset(0f, dp(60f))); up() }
        val a = sent.single()
        assertTrue("$a", a.int("place") > 3000 && abs(a.int("dx")) < 3000)
    }

    @Test fun aTouchOnTheLineCallsTheStriker() = ready {
        val free = rose("middle").view.objs("legal")[0].ints("free")
        touch { down(line(18000f)); up() }
        assertTrue("$sent", sent.isEmpty())
        assertEquals(nearestFree(free, 18000f), place() * 2 * LINE_REACH - LINE_REACH, 400f)
    }

    @Test fun offTheEndOfTheLineItStops() = ready {
        touch { down(line(placeOf())); moveBy(Offset(dp(30f), 0f)); moveBy(Offset(dp(400f), 0f)); up() }
        val free = rose("middle").view.objs("legal")[0].ints("free")
        assertEquals((free.last() + LINE_REACH).toFloat() / (2 * LINE_REACH), place(), 0.001f)
    }

    private fun place() = rule.onNodeWithTag("striker").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    /** Another touch while the shot is on its way sends nothing more; when the service refuses, the striker is back on the line. */
    @Test fun oneShotForOneTurn() = ready {
        val shot: TouchInjectionScope.() -> Unit = { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))); up() }
        touch(shot)
        busy = true; pass(50)
        touch(shot)
        assertEquals(1, sent.size)
        busy = false; pass(300)
        touch(shot)
        assertEquals("not before the striker is back", 1, sent.size)
        pass(1200)
        touch(shot)
        assertEquals(2, sent.size)
    }

    /** No connection, or a move on its way: nothing is offered and nothing is sent. */
    @Test fun aBusyBoardOffersNothing() = ready {
        assertTrue(shots().isNotEmpty())
        busy = true; pass(50)
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))); up() }
        assertTrue("$sent", sent.isEmpty())
        assertTrue(shots().isEmpty())
        assertTrue(rule.onNodeWithTag("striker").fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().isEmpty())
    }

    @Test fun onAnothersTurnTheBoardOnlyShows() = ready("theirs") {
        touch { down(line(0f)); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))); up() }
        assertTrue("$sent", sent.isEmpty())
        assertTrue(shots().isEmpty())
        assertFalse(has(androidx.compose.ui.test.hasTestTag("striker")))
        assertTrue(heard.isEmpty())
        assertTrue(sees("is choosing a shot") || sees("touched nothing"))
    }

    /** The table went on while the finger was down (the time was up): letting go shoots nothing. */
    @Test fun theTableGoesOnUnderTheFinger() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))) }
        shown = rose("theirs").after.copy(id = shown!!.id, rev = shown!!.rev + 1)
        pass(50)
        touch { up() }
        pass(9000)
        assertTrue("$sent", sent.isEmpty())
    }

    /** News that change nothing on the board (somebody opened the table) leave the striker in the hand. */
    @Test fun freshNamesDoNotTakeTheStrikerAway() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))) }
        shown = shown!!.copy(here = listOf(0, 1), timeLeft = 5000)
        pass(50)
        touch { up() }
        assertEquals(1, sent.size)
    }

    /** A touch while a shot is shown shows its end at once, and shoots nothing. */
    @Test fun aTouchSkipsWhatIsShown() {
        moving(); rule.setContent { Stage(false) }
        open(rose("middle").after); pass(400)
        assertFalse("not my turn before I have seen it", sees("Your turn"))
        touch { down(line(0f)); moveBy(Offset(0f, dp(90f))); up() }
        assertTrue("${everything()}", sees("Your turn"))
        assertTrue("$sent", sent.isEmpty())
    }

    /** What a shot did is not said before it is seen. */
    @Test fun nothingIsToldBeforeItIsSeen() {
        moving(); rule.setContent { Stage(false) }
        open(rose("covered-by-other").first!!); repeat(12) { pass(500) }
        val coins = rose("covered-by-other").before!!.objs("players")[1].ints("coins").size
        shown = rose("covered-by-other").after
        pass(600)
        assertTrue("${everything()}", sees("Contact shoots"))
        assertTrue("${everything()}", everything().any { it == "Dark $coins of 9" } && !sees("covered the queen"))
        repeat(16) { pass(500) }
        assertTrue("${everything()}", sees("Contact covered the queen") && sees(" of 9 · queen"))
    }

    // ---- without a finger on the board

    @Test fun aimAtACoinWithTheKeys() = ready {
        press("Aim at")
        val seen = everything()
        assertTrue("$seen", seen.any { it.startsWith("A pale coin") && it.endsWith("How hard?") })
        assertTrue("$seen", seen.any { Regex("Coin 1 of \\d+").matches(it) })
        press("Right"); press("Left"); press("Hard")
        val a = sent.single()
        assertEquals(88, a.int("power"))
        assertEquals("my own coin is met first", true, firstHit("middle", a) in 1..9)
    }
    private fun firstHit(name: String, a: JsonObject): Int {
        val t = RoseTable(rose(name).view); val side = sideOf(rose(name).you, rose(name).seats)
        return RosewoodSim.play(RoseShot(t.xy, t.on, boardX(side, a.int("place").toFloat(), -BASE.toFloat()).toInt(), boardY(side, a.int("place").toFloat(), -BASE.toFloat()).toInt(), boardX(side, a.int("dx").toFloat(), a.int("dy").toFloat()).toInt(), boardY(side, a.int("dx").toFloat(), a.int("dy").toFloat()).toInt(), a.int("power"), a.flag("powder"))).first
    }

    @Test fun aimingCanBeGivenUp() = ready {
        press("Aim at"); assertTrue(canSee("Soft"))
        press("Cancel"); assertFalse(canSee("Soft"))
        assertTrue("$sent", sent.isEmpty())
    }
    private fun canSee(s: String) = has(hasText(s))

    @Test fun aTouchedCoinIsAimedAt() = ready {
        val t = RoseTable(rose("middle").view)
        val i = roseReach(0, 0, t, placeOf()).first()
        touch { down(Offset(width / 2f + t.xy[2 * i] * width / (2 * WHOLE), height / 2f + t.xy[2 * i + 1] * width / (2 * WHOLE))); up() }
        assertTrue("${everything()}", canSee("Soft"))
        press("Soft")
        assertEquals(i, firstHit("middle", sent.single()))
    }

    /** A screen reader names every coin and where it lies, moves the striker, and shoots with one action. */
    @Test fun withAScreenReader() = ready {
        val n = rule.onNodeWithTag("rosewood").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        val lying = RoseTable(rose("middle").view).lying
        assertEquals(n, lying, Regex("(The queen|A pale coin|A dark coin) (by|on|at|near|upper|lower)").findAll(n).count())
        assertTrue(n, "Pale coins are yours" in n)
        val a = shots()
        assertTrue("${a.map { it.label }}", a.isNotEmpty() && a.all { it.label.startsWith("Shoot at ") && it.label.endsWith(", firm") })
        // the striker can be moved step by step and set anywhere
        val was = place()
        val steps = rule.onNodeWithTag("striker").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Further to the left", "Further to the right"), steps.map { it.label })
        rule.runOnUiThread { steps[1].action() }; pass(50)
        assertTrue("$was, then ${place()}", place() > was)
        rule.onNodeWithTag("striker").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }; pass(50)
        assertTrue("${place()}", place() > 0.9f)
        assertTrue(rule.onNodeWithTag("striker").fetchSemanticsNode().config[SemanticsProperties.StateDescription].contains("to the right of the middle"))
        val now = shots()
        rule.runOnUiThread { now.first().action() }; pass(50)
        assertEquals(52, sent.single().int("power"))
    }

    // ---- powder

    @Test fun powderIsForOneShot() = ready {
        press("Powder")
        assertTrue(sees("Powder: this shot runs much further."))
        press("Powdered"); press("Powder")
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(30f))); moveBy(Offset(0f, dp(60f))); up() }
        assertTrue(sent.single().flag("powder"))
    }

    @Test fun plainRulesHaveNoPowder() {
        moving(); rule.setContent { Stage(false) }
        rested("middle") { it.copy(game = JsonObject(it.game!! + ("twist" to kotlinx.serialization.json.JsonPrimitive(false)))) }
        assertFalse(canSee("Powder"))
        assertTrue(canSee("Aim at"))
    }

    // ---- live

    /** The others hear of my aim at most four times a second, each time one small number; when I let go, no more. */
    @Test fun myAimIsToldLive() = ready {
        touch { down(line(placeOf())); moveBy(Offset(0f, dp(20f))) }
        repeat(20) { rule.onNodeWithTag("rosewood").performTouchInput { moveBy(Offset(dp(if (it % 2 == 0) 6f else -3f), dp(3f))) }; pass(100) }
        assertTrue("${heard.size} in two seconds", heard.size in 4..9)
        assertTrue(heard.zipWithNext().all { (a, b) -> b.first - a.first >= 250 })
        assertTrue("$heard", heard.all { it.second in 0..32767 } && flickStrength(heard.last().second) > 0.3f)
        val n = heard.size
        touch { up() }; busy = true; pass(2000)
        assertTrue("${heard.size} after $n", heard.size <= n + 1)
    }

    // ---- without movement

    /** "Remove animations": no opening, no running discs, the end of a shot at once, and no frame is asked for while nothing happens. */
    @Test fun withoutMovementEverythingStandsAtOnce() {
        rule.setContent { Stage(true) }
        open(rose("start-2").after)
        rule.waitForIdle() // would never be idle if a loop ran
        open(rose("covered").first!!)
        shown = rose("covered").after
        rule.waitForIdle()
        assertTrue("${everything()}", sees("You covered the queen"))
    }

    /** Opened for the first time after everything has happened: the table as it is, in every state there is. */
    @Test fun everyTableCanBeOpened() {
        rule.setContent { Stage(true) }
        for (s in roseSheets) {
            open(s.after)
            assertTrue(s.name, has(androidx.compose.ui.test.hasTestTag("rosewood")))
            if (s.done) assertTrue("${s.name}: ${everything()}", sees("won") || sees("A draw"))
        }
    }

    /** In grey, and each made as light as the next: pale, dark and queen still differ by rim, holes and knot, and the four strikers by the shape on them. */
    @Test fun nothingIsToldByColourAlone() {
        val n = 80
        for (night in listOf(false, true)) {
            val ink = RoseInk(night, List(4) { Color(0xFF888888) }, Color(0xFF888888))
            fun drawn(units: Float, what: DrawScope.() -> Unit): FloatArray {
                val i = ImageBitmap(n, n)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(i), Size(n.toFloat(), n.toFloat())) {
                    drawRect(Color(0xFF7A4A36))
                    withTransform({ translate(n / 2f, n / 2f); scale(n / units, n / units, Offset.Zero) }) { what() }
                }
                val b = i.asAndroidBitmap()
                return FloatArray(n * n) { val c = b.getPixel(it % n, it / n); 0.3f * (c shr 16 and 255) + 0.59f * (c shr 8 and 255) + 0.11f * (c and 255) }
            }
            /** Light and dark points around its own middle grey, so that being lighter as a whole does not count. */
            fun marks(g: FloatArray): BooleanArray { val mid = (g.max() + g.min()) / 2; return BooleanArray(g.size) { g[it] > mid } }
            fun apart(what: String, list: List<FloatArray>, least: Int) { for (a in list.indices) for (b in 0 until a) { val x = marks(list[a]); val y = marks(list[b]); val d = x.indices.count { x[it] != y[it] }; println("$what $a and $b differ in $d of ${n * n} points"); assertTrue("$what $a and $b, night $night: $d", d > least) } }
            val coins = listOf(1, 10, 0).map { i -> drawn(4200f) { coin(ink, i, 0f, 0f) } }
            apart("coin", coins, 160)
            assertTrue("pale is lighter than dark", coins[0].average() > coins[1].average() + 40)
            apart("striker", (0..3).map { s -> drawn(5200f) { striker(ink, s, 0f, 0f) } }, 60)
        }
    }

    @Test fun whatIsSaidOfAShot() {
        rule.setContent { Stage(true) }
        fun says(name: String, words: String) { open(rose(name).after); assertTrue("$name: ${everything().filter { it.length > 20 }}", sees(words)) }
        says("foul", "The striker fell in. One coin goes back.")
        says("owes", "The striker fell in: you owe a coin.")
        says("debt", "The coin that was owed goes back.")
        says("queen", "Cover the queen: pocket a coin of yours.")
        says("covered", "You covered the queen: thirty points.")
        says("uncovered", "The queen was not covered and goes back.")
        says("last", "First the queen: the last coin goes back.")
        says("two-in", "Contact pocketed 2 coins.")
        says("few-shots", "4 more shots without a coin end the game.")
        says("left", "left the game.")
        says("owes", "owes 1")
    }
}
