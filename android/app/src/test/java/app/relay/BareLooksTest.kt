package app.relay

import android.graphics.Bitmap
import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.games.Points
import app.relay.games.ScoreWay
import app.relay.games.Stuff
import app.relay.games.seatColor
import app.relay.games.tallyOf
import app.relay.ui.AppTheme
import app.relay.ui.Avatar
import app.relay.ui.Bare
import app.relay.ui.Bead
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Day
import app.relay.ui.LocalHaptics
import app.relay.ui.Night
import app.relay.ui.Palette
import app.relay.ui.PinPad
import app.relay.ui.Skeleton
import app.relay.ui.Spinner
import app.relay.ui.TopBar
import app.relay.ui.TwoThreads
import app.relay.ui.Ui
import app.relay.ui.bare
import app.relay.ui.dyeOf
import app.relay.ui.endless
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The quiet parts of the app drawn by hand: what stands on an empty page, buttons that wait, titles, a list's knots, the PIN's knot. Pictures in build/shots/bare. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w384dp-h832dp-xhdpi")
class BareLooksTest {
    @get:Rule val rule = createComposeRule()

    private val wide = 768; private val high = 380
    private fun draw(what: Bare, c: Palette, w: Int = wide, left: Int = 0, share: Float = 1f): Bitmap {
        val b = ImageBitmap(w, high)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(b), Size(w.toFloat(), high.toFloat())) { drawRect(c.bg); inset(left.toFloat(), 0f, 0f, 0f) { bare(what, c.dyes[what.ordinal % c.dyes.size].solid, c, share, 0f) } }
        return b.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    }
    private fun dots(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun keep(b: Bitmap, name: String) { File("build/shots/bare").mkdirs(); File("build/shots/bare/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun page(night: Boolean = false, still: Boolean = true, text: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit) =
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, text, still) { CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.fillMaxSize().background(Ui.c.bg)) { content() } } } }
    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/shots/bare/$name.png") }

    /** Before a word is read, one empty page looks different from the other; and every figure is more than a few dots. */
    @Test fun everyEmptyPageHasAFigureOfItsOwn() {
        for ((name, c) in listOf("day" to Day, "night" to Night)) {
            val all = Bare.entries.map { draw(it, c) }
            val sheet = Bitmap.createBitmap(wide * 3, high * ((all.size + 2) / 3), Bitmap.Config.ARGB_8888)
            all.forEachIndexed { i, b -> android.graphics.Canvas(sheet).drawBitmap(b, (i % 3 * wide).toFloat(), (i / 3 * high).toFloat(), null) }
            keep(sheet, "figures-$name")
            val seen = all.map(::dots); val ground = seen[0][high / 2 * wide + wide - 1]
            Bare.entries.forEachIndexed { i, x -> assertTrue("$x is drawn", seen[i].count { it != ground } > 4000) }
            for (i in seen.indices) for (k in 0 until i) assertTrue("${Bare.entries[i]} and ${Bare.entries[k]} differ", seen[i].indices.count { seen[i][it] != seen[k][it] } > 4000)
        }
    }

    /** On a tablet the page with nothing open stands beside the list of chats: its thread begins at its own edge, not over the list. */
    @Test fun aFigureStaysInsideItsPage() {
        for (x in Bare.entries) for (share in listOf(0.4f, 1f)) {
            val b = draw(x, Day, 1600, 500, share); val ground = b.getPixel(0, 0)
            if (share == 1f && x == Bare.LOOP) keep(b, "beside-the-list")
            val beside = IntArray(499 * high).also { b.getPixels(it, 0, 499, 0, 0, 499, high) }
            assertEquals("$x lies over the list", 0, beside.count { it != ground })
        }
    }

    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return maxOf(x, y) / minOf(x, y) }

    /** A button that cannot be used yet says what it will do in words that can be read. */
    @Test @Config(qualifiers = "w384dp-h1100dp-xhdpi") fun aButtonThatWaitsCanBeRead() {
        for (c in listOf(Day, Night)) assertTrue("its words stand out: ${contrast(c.text3, c.surface2)}", contrast(c.text3, c.surface2) >= 4.5f)
        var night by mutableStateOf(false)
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { Column(Modifier.fillMaxSize().background(Ui.c.bg).padding(20.dp), Arrangement.spacedBy(12.dp)) {
            for (on in listOf(true, false)) { Button("Continue", enabled = on) { }; Button("Delete", kind = Btn.DANGER, enabled = on) { }; Button("Scan their invitation", kind = Btn.OUTLINE, enabled = on) { }; Button("Send now", kind = Btn.TONAL, small = true, enabled = on) { }; Button("Create", small = true, enabled = on) { }; Button("Later", kind = Btn.TEXT, enabled = on) { } }
            Button("Making your account", busy = true) { }
            app.relay.ui.Item("Large files", "5 MB or more", R.drawable.ic_storage) { }; app.relay.ui.Item("Forwarded often", "Sent on five times or more", R.drawable.ic_forward, enabled = false) { }
        } } } }
        shot("buttons-day"); night = true; shot("buttons-night")
        assertEquals("only what can be used can be touched", 1, rule.onAllNodes(hasText("Continue") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().size)
    }

    /** The places that are still empty are seen on the coloured plate of whoever has the turn, too: grey on purple they were not. */
    @Test fun theEmptyPlacesOfAScoreAreSeenOnAColouredPlate() {
        var night by mutableStateOf(false)
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { Column(Modifier.fillMaxSize().background(Ui.c.bg)) {
            for (seat in 0..3) { val p = Points(0, 4, Stuff.TOKEN); Box(Modifier.background(seatColor(seat)).padding(8.dp)) { ScoreWay(p, tallyOf(seat, p, Color.White, fly = false), 0, Color.White, Modifier.width(72.dp).height(10.dp)) } }
        } } } }
        for (dark in listOf(false, true)) {
            night = dark; rule.waitForIdle(); val name = "empty-places-${if (dark) "night" else "day"}"; shot(name)
            val b = android.graphics.BitmapFactory.decodeFile("build/shots/bare/$name.png"); val high = with(rule.density) { 26.dp.roundToPx() }; val wide = with(rule.density) { 88.dp.roundToPx() }
            for (seat in 0..3) {
                val ground = Color(b.getPixel(2, seat * high + 2)); val best = (0 until wide).maxOf { x -> contrast(Color(b.getPixel(x, seat * high + high / 2)), ground) }
                assertTrue("seat $seat, ${if (dark) "night" else "day"}: $best", best >= 2f)
            }
        }
    }

    private fun layout(text: String): TextLayoutResult { val out = ArrayList<TextLayoutResult>(); rule.onNode(hasText(text)).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out); return out.single() }

    /** "Temporary group" beside its button used to end in "gro…". */
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun aTitleIsReadToItsEnd() {
        var text by mutableStateOf(1f)
        rule.setContent { AppTheme(Theme.LIGHT, text, true) { Column(Modifier.fillMaxSize().background(Ui.c.bg)) { TopBar("Temporary group", { }) { Button("Create", small = true, enabled = false) { } }; TopBar("Text size and look", { }); TopBar("Chats", { }) } } }
        for (t in listOf(1f, 1.3f)) {
            text = t; shot("titles-${(t * 100).toInt()}")
            for (w in listOf("Temporary group", "Text size and look", "Chats")) layout(w).let { assertFalse("\"$w\" is whole at $t", it.isLineEllipsized(0) || it.hasVisualOverflow); assertEquals(1, it.lineCount) }
        }
    }

    /** Whoever wants no movement has nothing running behind a sign of waiting; for everybody else it runs. */
    @Test fun signsOfWaitingStandStillWithoutMovement() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        var still by mutableStateOf(true); var read: () -> Float = { -1f }
        rule.mainClock.autoAdvance = false
        rule.setContent { AppTheme(Theme.LIGHT, 1f, still) { Column { read = endless(1f, 1000, "test"); Spinner(); Skeleton(2) } } }
        rule.mainClock.advanceTimeBy(300); assertEquals(0f, read(), 0f); rule.mainClock.advanceTimeBy(300); assertEquals(0f, read(), 0f)
        rule.runOnIdle { still = false }; rule.waitForIdle(); repeat(3) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }; rule.mainClock.advanceTimeBy(300); val a = read(); rule.mainClock.advanceTimeBy(200)
        assertTrue("it runs: $a, ${read()}", read() != a)
    }

    /** A list is a thread: open rings are still to do, tied ones are done, and a touch anywhere on the line ties it. */
    @Test fun theLinesOfAListAreKnotsThatAreTied() {
        val done = androidx.compose.runtime.mutableStateListOf(true, true, false, false); var night by mutableStateOf(false)
        val words = listOf("Bread", "Fruit", "A blanket that is large enough for everybody who comes along to the lake", "Cups")
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) { CompositionLocalProvider(LocalHaptics provides false) { app.relay.ui.Dyed("list") { Column(Modifier.fillMaxSize().background(Ui.c.bg)) { words.forEachIndexed { i, w -> Bead(w, done[i], done.getOrNull(i - 1), done.getOrNull(i + 1), "Done", onTurn = { done[i] = !done[i] }) { } } } } } } }
        fun state(w: String) = rule.onNode(hasText(w, substring = true)).fetchSemanticsNode().config
        shot("list-day")
        assertEquals("Done", state("Fruit")[SemanticsProperties.StateDescription]); assertEquals("To do", state("Cups")[SemanticsProperties.StateDescription])
        rule.onNode(hasText("A blanket", substring = true)).performClick(); rule.waitForIdle()
        assertTrue(done[2]); assertEquals("Done", state("A blanket")[SemanticsProperties.StateDescription])
        night = true; shot("list-night")
    }

    /** "Tie the knot with your PIN" stands under a knot, also on a phone of 832 dp, and the line about a forgotten PIN is seen without scrolling. */
    @Test fun theKnotOfThePinHasItsPlaceOnASmallPhone() {
        page { PinPad("Vault", "Tie the knot with your PIN", false, { }, 4, null, "Locks again the moment you leave. Forgot the PIN? The vault cannot be opened without it.") { _, _ -> } }
        rule.waitForIdle()
        val knot = rule.onNode(hasTestTag("knot")).fetchSemanticsNode().boundsInRoot
        assertTrue("the knot is large enough to be one: ${knot.height / 2} dp", knot.height >= 84 * 2)
        assertTrue("it is under no word", knot.bottom <= rule.onNode(hasText("Vault")).fetchSemanticsNode().boundsInRoot.top)
        val end = rule.onNode(hasText("Hidden from recent apps")).fetchSemanticsNode()
        assertEquals("the last line is whole", end.size.height.toFloat(), end.boundsInRoot.height, 1f)
        for (d in listOf("2", "5", "8", "0")) rule.onNode(hasText(d)).performClick()
        shot("pin-half-tied")
        assertTrue(rule.onNode(androidx.compose.ui.test.hasContentDescription("4 digits entered")).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription) != null)
    }

    /** "Hidden from recent apps" was cut off under the button on a phone of 780 dp, less its two bars. */
    @Test @Config(qualifiers = "w360dp-h732dp-xhdpi") fun theLastLineUnderANewPinIsWhole() {
        page { PinPad("Choose a PIN", "6 digits or more are safest.", false, { }, 4) { _, _ -> } }
        rule.waitForIdle()
        val end = rule.onNode(hasText("Hidden from recent apps")).fetchSemanticsNode()
        assertEquals("the last line is whole", end.size.height.toFloat(), end.boundsInRoot.height, 1f)
        assertTrue("the knot is still there", rule.onNode(hasTestTag("knot")).fetchSemanticsNode().boundsInRoot.height >= 84 * 2)
        shot("pin-new")
    }

    /** The sheet of an invitation takes the sign out of the link; whoever is known already keeps the one this phone has. */
    @Test fun whoInvitesIsMetWithTheirOwnSign() {
        val met = app.relay.ui.Looks().meeting("one", "3|10,20 30,40")
        assertEquals(3, met.dye("one")); assertEquals(listOf(listOf(10 to 20, 30 to 40)), met.lines("one"))
        val known = app.relay.ui.Looks(mapOf("one" to "5|1,2 3,4")).meeting("one", "3|10,20 30,40")
        assertEquals(5, known.dye("one")); assertEquals(app.relay.ui.Looks.natural("one"), app.relay.ui.Looks().meeting("one", "").dye("one"))
    }

    /** Beside the tag of the start the handle was drawn at a quarter of its strength. */
    @Test fun theHandleOnTheClothCanBeRead() {
        assertEquals("beside the tag", 1f, app.relay.ui.handleShows(0.6f), 0f); assertEquals("under the large tag", 1f, app.relay.ui.handleShows(1f), 0f)
        assertEquals("not on the later pages", 0f, app.relay.ui.handleShows(0.42f), 0f)
    }

    /** The sheet of somebody who wants to connect: two threads with their ends apart, and one knot when the answer is yes. */
    @Test fun twoThreadsAreTiedWhenYouSayYes() {
        var tied by mutableStateOf(false); var night by mutableStateOf(false)
        rule.setContent { AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, true) { Column(Modifier.fillMaxSize().background(Ui.c.surface).padding(24.dp)) { TwoThreads({ Avatar("one", "Contact", null, 72.dp) }, { Avatar("two", "Local User", null, 72.dp) }, dyeOf("one").solid, dyeOf("two").solid, tied) } } }
        shot("two-apart"); tied = true; shot("two-tied"); night = true; shot("two-tied-night")
        fun load(n: String) = android.graphics.BitmapFactory.decodeFile("build/shots/bare/$n.png")
        val a = load("two-apart"); val b = load("two-tied")
        if (a != null && b != null) assertFalse("something is tied", a.sameAs(b))
    }

    /** On the smallest phone the button of a warning stands below its words; beside them the words were a narrow column of eight lines. */
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun aWarningHasTheWholeWidthOnASmallPhone() {
        rule.setContent { AppTheme(Theme.LIGHT) { Box(Modifier.padding(16.dp)) { app.relay.ui.NoticeCard("Android is not showing notifications of this app. Messages arrive, but silently.", "Open settings") {} } } }
        val words = rule.onNode(hasText("Android is not", substring = true)).fetchSemanticsNode().boundsInRoot
        val button = rule.onNode(hasText("Open settings")).fetchSemanticsNode().boundsInRoot
        assertTrue("words $words, button $button", button.top >= words.bottom)
        assertTrue("the words are ${words.width / 2} dp wide", words.width / 2 >= 200)
    }

    /** A page that is always black has the colours of the night, and the thread and the cursor belong to them: in the dye of the day they were too dark there. */
    @Test fun onBlackTheDyeIsThatOfTheNight() {
        val seen = mutableListOf<Color>()
        page { for (d in Day.dyes) app.relay.ui.Dyed(d) { app.relay.ui.OnBlack { seen += Ui.dye.solid }; app.relay.ui.OnBlack(false) { seen += Ui.dye.solid } } }
        rule.waitForIdle(); assertEquals(Day.dyes.indices.flatMap { listOf(Night.dyes[it].solid, Day.dyes[it].solid) }, seen.take(2 * Day.dyes.size))
    }

    /** On a small phone the loose thread has a low place. Its loop was pressed flat there, and the thread ran together into a blot. */
    @Test fun theLoopStaysOpenInALowPlace() {
        for (wide in listOf(320, 360, 412)) for (high in 40..95 step 5) {
            val at = app.relay.ui.loopPoints(wide.toFloat(), 0f, high.toFloat(), 1f); val b = Bitmap.createBitmap(wide * 2, high * 2, Bitmap.Config.ARGB_8888)
            val pen = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; strokeWidth = 14f; strokeCap = android.graphics.Paint.Cap.ROUND; style = android.graphics.Paint.Style.STROKE }
            android.graphics.Canvas(b).let { c -> for (i in 0 until at.size / 2 - 1) c.drawLine(at[2 * i] * 2, at[2 * i + 1] * 2, at[2 * i + 2] * 2, at[2 * i + 3] * 2, pen) }
            val dots = IntArray(b.width * b.height); b.getPixels(dots, 0, b.width, 0, 0, b.width, b.height); val free = BooleanArray(dots.size) { dots[it] ushr 24 < 128 }
            // What is free and cannot be reached from the edge lies inside the loop.
            val next = ArrayDeque<Int>(); fun reach(i: Int) { if (free[i]) { free[i] = false; next.add(i) } }
            for (x in 0 until b.width) { reach(x); reach(dots.size - 1 - x) }; for (y in 0 until b.height) { reach(y * b.width); reach(y * b.width + b.width - 1) }
            while (next.isNotEmpty()) { val i = next.removeLast(); val x = i % b.width; if (x > 0) reach(i - 1); if (x < b.width - 1) reach(i + 1); if (i >= b.width) reach(i - b.width); if (i + b.width < dots.size) reach(i + b.width) }
            assertTrue("$wide x $high dp: ${free.count { it } / 4} square dp inside the loop", free.count { it } / 4 >= 90)
        }
    }

    /** The sun on the cloth is whole, with its rays, between the edge of the screen and the title, or there is none. */
    @Test fun theSunIsWholeOrNotThere() {
        for (roof in 0..200) { val r = app.relay.ui.sunSize(21f, roof.toFloat()); assertTrue("$roof: $r", r == 0f || r >= 8.4f && roof - r * 2.2f - r * 2.39f >= 0f) }
        assertEquals(21f, app.relay.ui.sunSize(21f, Float.MAX_VALUE), 0f); assertEquals(21f, app.relay.ui.sunSize(21f, 97f), 0f); assertEquals(0f, app.relay.ui.sunSize(21f, 30f), 0f)
    }
}
