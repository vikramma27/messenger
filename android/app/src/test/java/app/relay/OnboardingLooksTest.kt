package app.relay

import android.provider.Settings.Global
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.Chapter
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.OnboardingView
import app.relay.ui.REASONS
import app.relay.ui.Story
import app.relay.ui.Turns
import app.relay.ui.dotShare
import app.relay.ui.poseOf
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every step of the onboarding, drawn from hand-written states: in the middle of its motion and at its end. Pictures in build/shots/onboarding. */
@RunWith(RobolectricTestRunner::class)
class OnboardingLooksTest {
    @get:Rule val rule = createComposeRule()

    private val drawn = "20,60 26,40 36,30 48,34 52,48 46,62 40,58 44,44 58,36 70,40 76,54 72,70 62,78"
    private val named = Story(Chapter.MARK, name = "Local User", handle = "local_user", dye = 4, drawn = drawn)
    private val reach = named.copy(chapter = Chapter.REACH, me = "local-user-id")

    /** Name, the state it comes from (for the picture in the middle of the move), and the state itself. */
    private val all: List<Triple<String, Story, Story>> = listOf(
        Triple("begin-invited", Story(Chapter.BEGIN), Story(Chapter.BEGIN, who = "Contact")),
        Triple("invite", Story(Chapter.BEGIN), Story(Chapter.INVITE)),
        Triple("paste-bad", Story(Chapter.INVITE), Story(Chapter.PASTE, typed = "https://example.com/", problem = "That is not an invitation. Ask for a new link or code.")),
        Triple("mark-empty", Story(Chapter.BEGIN), Story(Chapter.MARK, dye = 0)),
        Triple("mark-invited", Story(Chapter.BEGIN, who = "Contact"), Story(Chapter.MARK, who = "Contact", dye = 2)),
        Triple("mark-filled", Story(Chapter.MARK, dye = 0), named),
        Triple("mark-taken", named, named.copy(taken = true)),
        Triple("mark-offline", named, named.copy(problem = "No connection to the service. Check your network and try again.")),
        Triple("mark-slow", named, named.copy(busy = true, slow = true)),
        Triple("restore", Story(Chapter.BEGIN), Story(Chapter.RESTORE)),
        Triple("restore-key", Story(Chapter.RESTORE), Story(Chapter.RESTORE, chosen = true, key = "AB12C-DE34F-GH56J")),
        Triple("restore-busy", Story(Chapter.RESTORE, chosen = true, key = "AB12C-DE34F-GH56J"), Story(Chapter.RESTORE, chosen = true, busy = true, key = "AB12C-DE34F-GH56J-KL78M-NP90Q-RS12T")),
        Triple("link", Story(Chapter.BEGIN), Story(Chapter.LINK)),
        Triple("link-check", Story(Chapter.LINK), Story(Chapter.LINK, check = "482913")),
        Triple("reach-notifications", named, reach),
        Triple("reach-refused", reach, reach.copy(refused = true)),
        Triple("reach-calls", reach, reach.copy(station = 1)),
        Triple("reach-calls-allowed", reach.copy(station = 1), reach.copy(station = 1, allowed = listOf(false, true, false, false))),
        Triple("reach-delivery", reach.copy(station = 1), reach.copy(station = 2)),
        Triple("reach-delivery-allowed", reach.copy(station = 2), reach.copy(station = 2, allowed = listOf(false, false, true, false))),
        Triple("reach-times", reach.copy(station = 2), reach.copy(station = 3)),
        Triple("reach-later", reach.copy(station = 3), reach.copy(station = 4, allowed = listOf(true, false, true, false))),
        Triple("land", reach.copy(station = 4), reach.copy(chapter = Chapter.LAND, station = 4)),
    )

    /** On a low phone the thread of the first page ran through the letters of the app's name. */
    @Test fun theThreadNeverRunsThroughTheName() {
        val d = 2f; val ft = 24 * d; val sw = 320 * d
        for (who in listOf(null, "Contact")) for (fs in listOf(1f, 1.3f, 2f)) for (h in 480..1000 step 20) {
            val sh = h * d; val p = poseOf(Story(Chapter.BEGIN, who = who), sw, (sh - 408 * d).coerceAtLeast(sh * 0.22f), ft, sw, sh, d, fs)
            val name = p.ny - minOf(64 * fs, 128f) * d - (if (who != null) minOf(24 * fs, 40f) * d else 0f)
            if (name - ft < 16 * d) continue // the name stands right under the clock: there the thread is only a line at the edge
            val lowest = listOf(p.ay, p.my, p.ty + (if (kotlin.math.abs(p.ta) > 45) 45 else 8) * d).max() // the loose end hangs down where it points down
            assertTrue("$h dp, letters $fs, $who: the thread down to ${lowest / d}, the name from ${name / d}", lowest <= name + 1)
        }
    }

    private var shown by mutableStateOf<Story?>(null)
    private var dark = false
    private val acts by lazy { ApplicationProvider.getApplicationContext<BenchApp>().graph.let { Acts(it, it.scope) } } // the scanner tells the app lock that a picture is being chosen

    @Composable
    private fun Stage(still: Boolean) {
        val s = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) {
            CompositionLocalProvider(LocalHaptics provides false, LocalActs provides acts) { OnboardingView(s, Turns(draw = { shown = shown?.copy(drawing = it) })) }
        }
    }

    private fun moving() = Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
    private fun shot(dir: String, name: String) = captureScreenRoboImage("build/shots/onboarding/$dir/$name.png")
    private fun pass(ms: Long) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }

    /** The first launch: the knot of the splash comes undone, the cloth floods out of it and the panel rises. */
    private fun opening(dir: String) {
        rule.mainClock.autoAdvance = false
        shown = Story(Chapter.BEGIN)
        rule.setContent { Stage(false) }
        rule.waitForIdle()
        for ((name, at) in listOf("begin-0-splash" to 16L, "begin-1-flood" to 420L, "begin-2-untie" to 500L, "begin-3-rise" to 500L, "begin-4-talk" to 480L, "begin" to 2_600L)) { pass(at); shot(dir, name) }
    }

    /** Each state twice: a quarter of a second after it starts, and when everything has come to rest. */
    private fun walk(dir: String, set: List<Triple<String, Story, Story>>, middle: Boolean = true) {
        for ((name, from, to) in set) {
            shown = from; pass(3_000)
            shown = to; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
            if (middle) { pass(260); shot(dir, "$name-mid") }
            pass(3_200); shot(dir, name)
        }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() { moving(); opening("phone"); walk("phone", all) }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phoneDark() { moving(); dark = true; opening("dark"); walk("dark", all, middle = false) }

    /** The last cloth falls over the app by night: its hem has a light of its own on the black, on the way as well as below. */
    private fun fall(name: String) {
        moving(); dark = true; rule.mainClock.autoAdvance = false; shown = reach.copy(station = 4)
        rule.setContent { Stage(false) }; pass(3_000)
        shown = reach.copy(chapter = Chapter.LAND, station = 4); rule.mainClock.advanceTimeByFrame(); rule.waitForIdle()
        for (i in 1..4) { pass(200); shot("night", "nine-fall-$name$i") }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theFallByNight() = fall("")
    /** On its way into the loop of the empty list the thread bends and never folds: point by point it had corners of a hundred degrees. */
    @Test fun theThreadCurlsIntoItsLoop() {
        fun bent(p: FloatArray): Float { // the sharpest corner between two pieces, in degrees
            var most = 0f; var was = Float.NaN
            for (i in 1 until p.size / 2) { val dx = p[2 * i] - p[2 * i - 2]; val dy = p[2 * i + 1] - p[2 * i - 1]; if (kotlin.math.hypot(dx, dy) < 0.01f) continue; val w = Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()).toFloat(); if (!was.isNaN()) most = maxOf(most, kotlin.math.abs(((w - was) % 360 + 540) % 360 - 180)); was = w }
            return most
        }
        fun arc(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = List(56) { val u = it / 55f; val v = 1 - u; listOf(v * v * v * x0 + 3 * v * v * u * x1 + 3 * v * u * u * x2 + u * u * u * x3, v * v * v * y0 + 3 * v * v * u * y1 + 3 * v * u * u * y2 + u * u * u * y3) }.flatten()
        fun size(w: Float, h: Float, frame: Float, high: Float) = listOf(w, h, frame, high)
        for ((w, h, fw, fh) in listOf(size(412f, 892f, 412f, 484f), size(360f, 740f, 360f, 332f), size(320f, 568f, 320f, 240f), size(892f, 412f, 446f, 412f), size(1_280f, 800f, 640f, 800f), size(800f, 1_280f, 800f, 872f))) for (high in listOf(60f, 128f, 190f)) {
            val p0 = poseOf(reach.copy(chapter = Chapter.LAND, station = 4), fw, fh, 24f, w, h, 1f, 1f); val loop = app.relay.ui.loopPoints(w, 306f, high, 1f); val curl = app.relay.ui.Curl(loop)
            fun x(deg: Float) = kotlin.math.cos(Math.toRadians(deg.toDouble())).toFloat() * 0.38f
            fun y(deg: Float) = kotlin.math.sin(Math.toRadians(deg.toDouble())).toFloat() * 0.38f
            val am = kotlin.math.hypot(p0.mx - p0.ax, p0.my - p0.ay); val mt = kotlin.math.hypot(p0.tx - p0.mx, p0.ty - p0.my)
            val line = (arc(p0.ax, p0.ay, p0.ax + am * 0.42f, p0.ay, p0.mx - x(p0.ma) * am, p0.my - y(p0.ma) * am, p0.mx, p0.my) + arc(p0.mx, p0.my, p0.mx + x(p0.ma) * mt, p0.my + y(p0.ma) * mt, p0.tx - x(p0.ta) * mt, p0.ty - y(p0.ta) * mt, p0.tx, p0.ty)).toFloatArray()
            val folds = (1..19).maxOf { t -> bent(FloatArray(line.size) { line[it] + (loop[it] - line[it]) * t / 20f }) }; assertTrue("$w: point by point it folded, $folds", folds > 60f)
            var was = line.copyOf()
            for (t in 1..100) {
                val p = line.copyOf(); curl.bend(p, t / 100f)
                // The bend at the picture of the person is there from before, 30 degrees at most, and eases within the first sixth of the way.
                val most = if (t < 17) 33f else maxOf(8f, bent(loop) * (if (t <= 60) 0.35f else 1f)) + 3f
                assertTrue("$w x $h, loop $high, $t of a hundred: ${bent(p)} degrees, not more than $most", bent(p) <= most)
                if (t > 1) assertTrue("$w x $h, loop $high, $t of a hundred: it jumps", p.indices.all { kotlin.math.abs(p[it] - was[it]) < w / 8 }); was = p
            }
            assertTrue("it ends in the loop: ${was.indices.maxOf { kotlin.math.abs(was[it] - loop[it]) }}", was.indices.all { kotlin.math.abs(was[it] - loop[it]) < 0.5f })
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theFallByNightOnTheSmallestPhone() = fall("small-")

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun small() { moving(); opening("small"); walk("small", all, middle = false) }

    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun landscape() { moving(); opening("landscape"); walk("landscape", all.filterIndexed { i, _ -> i % 2 == 0 } + all.last(), middle = false) }

    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    @Test fun tablet() { moving(); opening("tablet"); walk("tablet", all.filterIndexed { i, _ -> i % 3 == 0 }, middle = false) }

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tabletWide() { moving(); dark = true; opening("tablet-wide"); walk("tablet-wide", all.filterIndexed { i, _ -> i % 3 == 1 }, middle = false) }

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() { moving(); opening("large"); walk("large", all.filter { it.first in setOf("mark-filled", "mark-slow", "restore-key", "link-check", "reach-notifications", "reach-later") }, middle = false) }

    /** Where there is little height the button of the camera was pushed out of its field: nobody could scan an invitation there. */
    private fun theCameraCanBeAsked(name: String) {
        shown = Story(Chapter.BEGIN); rule.setContent { Stage(true) }; rule.waitForIdle()
        for ((state, chapter) in listOf("invite" to Chapter.INVITE, "link" to Chapter.LINK)) {
            shown = Story(chapter); rule.waitForIdle(); shot("still", "$state-$name")
            val field = rule.onNodeWithTag("camera", useUnmergedTree = true).fetchSemanticsNode()
            val key = rule.onAllNodes(hasText("Use the camera") and hasClickAction()).fetchSemanticsNodes().single()
            val d = rule.density.density
            assertTrue("$name $state: the button is ${key.size.height / d} dp high", key.size.height >= 48 * d - 1)
            assertTrue("$name $state: the button is in its field", key.positionInRoot.y >= field.positionInRoot.y && key.positionInRoot.y + key.size.height <= field.positionInRoot.y + field.size.height)
            read("The camera is used only while this screen is open.", "$name $state")
        }
        shown = reach.copy(chapter = Chapter.LAND, station = 4); rule.waitForIdle(); shot("still", "land-$name"); if (name != "lying") read("Folder", name) // lying down there is only the title
        shown = named; rule.waitForIdle(); shot("still", "mark-$name")
    }
    private fun read(words: String, where: String) {
        val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        rule.onAllNodes(hasText(words, substring = true), useUnmergedTree = true).fetchSemanticsNodes(false).forEach { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid) }
        assertTrue("$where: $words is there", laid.isNotEmpty())
        assertTrue("$where: $words is read to its end", laid.none { l -> l.didOverflowHeight || (0 until l.lineCount).any { l.isLineEllipsized(it) } })
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theCameraCanBeAskedOnTheSmallestPhone() = theCameraCanBeAsked("small")
    @Config(qualifiers = "w360dp-h568dp-xhdpi") @Test fun theCameraCanBeAskedOnALowPhone() = theCameraCanBeAsked("low")
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f) @Test fun theCameraCanBeAskedWithDoubleText() = theCameraCanBeAsked("double")
    @Config(qualifiers = "w780dp-h360dp-xhdpi") @Test fun theCameraCanBeAskedLyingDown() = theCameraCanBeAsked("lying")
    @Test fun theColoursDoNotTouch() { for (w in listOf(320, 360, 412, 800)) { val each = androidx.compose.ui.unit.Dp((w - 48) / 8f); assertTrue("$w dp", (20f + 1.25f) * dotShare(each) <= each.value / 2) } }

    /** On a low phone the step was longer than its place: with a finger in a field its name was cut in two and the tag was as small as a coin. */
    private fun wholeMark(name: String, tag: Float) {
        shown = named
        rule.setContent { Stage(true) }; rule.waitForIdle(); shot("still", "mark-whole-$name")
        val d = rule.density.density; val page = rule.onRoot().fetchSemanticsNode().size
        rule.onAllNodes(hasSetTextAction() and hasText("local_user", substring = true)).onLast().performClick(); rule.waitForIdle(); shot("still", "mark-whole-$name-typing")
        for (w in listOf("Make your mark", "Continue")) {
            val n = rule.onNode(hasText(w)).fetchSemanticsNode()
            assertTrue("$name: $w is whole, ${n.boundsInRoot} of ${n.size}", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.bottom <= page.height)
        }
        assertTrue("$name: the way back is in sight", rule.onNode(hasContentDescription("Back")).fetchSemanticsNode().let { it.boundsInRoot.height >= it.size.height - 1 })
        val drawn = { rule.onNode(hasContentDescription("Drawing area", substring = true)).fetchSemanticsNode().boundsInRoot }
        if (drawn().width < 104 * d) { // too small for a finger: a touch makes it large
            rule.onNode(hasContentDescription("Drawing area", substring = true)).performClick(); rule.waitForIdle(); shot("still", "mark-whole-$name-large")
        }
        assertTrue("$name: there is room to draw, ${drawn().width / d} dp", drawn().width >= tag * d)
    }
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun theMarkIsWholeOnALowPhone() = wholeMark("low", 104f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theMarkIsWholeOnTheSmallestPhone() = wholeMark("small", 150f)
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun theMarkIsWholeWithTheLargestLetters() = wholeMark("large", 150f)

    /** What a step asks for has to be in sight without scrolling, whatever the phone: nobody looks for a button below the edge. */
    private fun actions(name: String) {
        shown = reach
        rule.setContent { Stage(true) }
        for (i in 0..4) for (ok in listOf(false, true)) {
            shown = reach.copy(station = i, allowed = List(4) { ok }); rule.waitForIdle(); shot("actions", "$name-$i-$ok")
            val page = rule.onRoot().fetchSemanticsNode().size
            for (w in if (i == 4) listOf("Start") else if (ok) listOf("Next") else listOf("Allow", "Not now")) {
                val b = rule.onNode(hasText(w) and hasClickAction()).fetchSemanticsNode()
                val r = b.boundsInRoot
                assertTrue("$name, step $i: \"$w\" at $r of $page", r.bottom <= page.height && r.height >= b.size.height - 1 && r.width >= b.size.width - 1 && r.height >= 44 * rule.density.density)
            }
            assertTrue("$name, step $i: the title is in sight", rule.onNode(hasText(if (i == 4) "The rest, when you first need them" else REASONS[i].first)).fetchSemanticsNode().boundsInRoot.height > 10 * rule.density.density)
        }
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theActionIsInSightOnTheSmallestPhone() = actions("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theActionIsInSightWithTheLargestLetters() = actions("small-large")
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi") @Test fun theActionIsInSightLyingDown() = actions("land")
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi", fontScale = 2f) @Test fun theActionIsInSightLyingDownWithTheLargestLetters() = actions("land-large")

    /** Reduced motion: the same content as still pictures, and every word in reading order for a screen reader. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun still() {
        shown = Story(Chapter.BEGIN)
        rule.setContent { Stage(true) }
        rule.waitForIdle(); shot("still", "begin")
        for ((name, _, to) in all) { shown = to; rule.waitForIdle(); shot("still", name) }
        shown = named; rule.waitForIdle()
        val order = rule.onAllNodes(SemanticsMatcher("any") { true }).fetchSemanticsNodes(false).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        println("ONBOARDING READS: $order")
        assertTrue("drawing area is named", rule.onAllNodes(hasContentDescription("Drawing area", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        assertTrue("the panel title is there", rule.onAllNodes(hasText("Make your mark")).fetchSemanticsNodes(false).isNotEmpty())
        shown = reach; rule.waitForIdle()
        for (w in listOf("Notifications", "Allow", "Not now", "Start now")) assertTrue("reach shows $w", rule.onAllNodes(hasText(w)).fetchSemanticsNodes(false).isNotEmpty())
    }
}
